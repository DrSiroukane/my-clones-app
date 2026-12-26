package app.myclones.engine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;

/** Holds this phone's own signing key and applies the standard APK Signature Scheme v2. */
public final class Signer {
    private static final int CHUNK = 1 << 20;
    private static final int RSA_PKCS1_SHA256 = 0x0103;

    private final PrivateKey key;
    private final byte[] certificate;
    private final byte[] publicKey;

    private Signer(byte[] pkcs8, byte[] certificate) throws GeneralSecurityException {
        this.key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        this.certificate = certificate;
        X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(certificate));
        this.publicKey = c.getPublicKey().getEncoded();
    }

    /** Loads the key, or makes one the first time. Clones can only be updated with the same key. */
    public static synchronized Signer loadOrCreate(File store) throws IOException, GeneralSecurityException {
        if (!store.exists()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair pair = g.generateKeyPair();
            byte[] cert = selfSigned(pair);
            File tmp = new File(store.getPath() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            DataOutputStream out = new DataOutputStream(fo);
            byte[] pk = pair.getPrivate().getEncoded();
            out.writeInt(pk.length);
            out.write(pk);
            out.writeInt(cert.length);
            out.write(cert);
            out.flush();
            fo.getFD().sync();
            out.close();
            if (!tmp.renameTo(store)) throw new IOException("Could not save the signing key");
        }
        DataInputStream in = new DataInputStream(new FileInputStream(store));
        try {
            byte[] pk = new byte[in.readInt()];
            in.readFully(pk);
            byte[] cert = new byte[in.readInt()];
            in.readFully(cert);
            return new Signer(pk, cert);
        } finally {
            in.close();
        }
    }

    /** Signs a file that so far holds only the ZIP entries (no directory yet). */
    void finish(File f, Zip.Writer zip) throws IOException, GeneralSecurityException {
        long entriesEnd = zip.offset();
        byte[] directory = zip.directory();
        byte[] endForDigest = zip.end(entriesEnd);

        RandomAccessFile file = new RandomAccessFile(f, "rw");
        try {
            if (file.length() != entriesEnd) throw new IOException("Clone was not written completely");
            byte[] digest = contentDigest(file, entriesEnd, directory, endForDigest);
            byte[] block = signingBlock(digest);
            file.seek(entriesEnd);
            file.write(block);
            file.write(directory);
            file.write(zip.end(entriesEnd + block.length));
        } finally {
            file.close();
        }
    }

    private static byte[] contentDigest(RandomAccessFile f, long entriesEnd, byte[] cd, byte[] end)
            throws IOException, GeneralSecurityException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        int count = 0;
        byte[] buf = new byte[CHUNK];
        f.seek(0);
        long left = entriesEnd;
        while (left > 0) {
            int n = (int) Math.min(CHUNK, left);
            f.readFully(buf, 0, n);
            chunks.write(chunk(md, buf, 0, n));
            left -= n;
            count++;
        }
        byte[][] rest = {cd, end};
        for (byte[] part : rest) {
            for (int p = 0; p < part.length; p += CHUNK) {
                chunks.write(chunk(md, part, p, Math.min(CHUNK, part.length - p)));
                count++;
            }
        }
        md.update((byte) 0x5a);
        md.update(le32(count));
        return md.digest(chunks.toByteArray());
    }

    private static byte[] chunk(MessageDigest md, byte[] b, int off, int len) {
        md.update((byte) 0xa5);
        md.update(le32(len));
        md.update(b, off, len);
        return md.digest();
    }

    private byte[] signingBlock(byte[] digest) throws GeneralSecurityException {
        byte[] digests = prefixed(prefixed(join(le32(RSA_PKCS1_SHA256), prefixed(digest))));
        byte[] certs = prefixed(prefixed(certificate));
        byte[] signed = join(digests, certs, prefixed(new byte[0]));

        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(signed);
        byte[] signatures = prefixed(prefixed(join(le32(RSA_PKCS1_SHA256), prefixed(s.sign()))));

        byte[] signer = join(prefixed(signed), signatures, prefixed(publicKey));
        byte[] v2 = prefixed(prefixed(signer));

        int pair = 4 + v2.length;
        long size = 8L + pair + 8 + 16;
        ByteBuffer b = ByteBuffer.allocate((int) size + 8).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(size);
        b.putLong(pair).putInt(0x7109871a).put(v2);
        b.putLong(size);
        b.put(new byte[]{'A', 'P', 'K', ' ', 'S', 'i', 'g', ' ', 'B', 'l', 'o', 'c', 'k', ' ', '4', '2'});
        return b.array();
    }

    private static byte[] le32(int v) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
    }

    private static byte[] prefixed(byte[] b) {
        return join(le32(b.length), b);
    }

    private static byte[] join(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        n = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, n, p.length);
            n += p.length;
        }
        return out;
    }

    // ---- a small self-signed certificate, written by hand so no extra library is needed ----

    private static byte[] selfSigned(KeyPair pair) throws GeneralSecurityException {
        byte[] algorithm = der(0x30, new byte[]{0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b, 0x05, 0x00});
        byte[] cn;
        try {
            cn = der(0x0c, "My Clones".getBytes("US-ASCII"));
        } catch (IOException e) {
            throw new GeneralSecurityException(e);
        }
        byte[] name = der(0x30, der(0x31, der(0x30, join(new byte[]{0x06, 0x03, 0x55, 0x04, 0x03}, cn))));
        byte[] validity;
        try {
            validity = der(0x30, join(der(0x17, "240101000000Z".getBytes("US-ASCII")), der(0x18, "20740101000000Z".getBytes("US-ASCII"))));
        } catch (IOException e) {
            throw new GeneralSecurityException(e);
        }
        byte[] serial = der(0x02, new BigInteger(63, new SecureRandom()).add(BigInteger.ONE).toByteArray());
        byte[] tbs = der(0x30, join(serial, algorithm, name, validity, name, pair.getPublic().getEncoded()));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(pair.getPrivate());
        s.update(tbs);
        return der(0x30, join(tbs, algorithm, der(0x03, join(new byte[]{0}, s.sign()))));
    }

    private static byte[] der(int tag, byte[] body) {
        int n = body.length;
        byte[] head;
        if (n < 128) head = new byte[]{(byte) tag, (byte) n};
        else if (n < 256) head = new byte[]{(byte) tag, (byte) 0x81, (byte) n};
        else head = new byte[]{(byte) tag, (byte) 0x82, (byte) (n >> 8), (byte) n};
        return join(head, body);
    }
}
