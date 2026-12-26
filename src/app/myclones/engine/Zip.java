package app.myclones.engine;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Minimal ZIP reader/writer. Unchanged entries are copied without recompressing them. */
final class Zip {
    static final int STORED = 0;
    static final int DEFLATED = 8;

    static final class Entry {
        byte[] rawName;
        String name;
        int flags, method, time, date;
        long crc, csize, usize, headerOffset;
        int externalAttrs;
    }

    static final class Reader implements Closeable {
        final RandomAccessFile file;
        final List<Entry> entries = new ArrayList<Entry>();

        Reader(File f) throws IOException {
            file = new RandomAccessFile(f, "r");
            try {
                readDirectory();
            } catch (IOException e) {
                file.close();
                throw e;
            } catch (RuntimeException e) {
                file.close();
                throw new IOException("Damaged APK: " + f.getName(), e);
            }
        }

        private void readDirectory() throws IOException {
            long len = file.length();
            int tail = (int) Math.min(len, 65535 + 22);
            byte[] buf = new byte[tail];
            file.seek(len - tail);
            file.readFully(buf);
            ByteBuffer b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
            int at = -1;
            for (int i = tail - 22; i >= 0; i--) {
                if (b.getInt(i) == 0x06054b50 && i + 22 + (b.getShort(i + 20) & 0xffff) == tail) {
                    at = i;
                    break;
                }
            }
            if (at < 0) throw new IOException("Not an APK (no directory found)");
            int count = b.getShort(at + 10) & 0xffff;
            long cdSize = b.getInt(at + 12) & 0xffffffffL;
            long cdOffset = b.getInt(at + 16) & 0xffffffffL;
            if (cdOffset + cdSize > len || cdSize > Integer.MAX_VALUE) throw new IOException("Damaged APK directory");
            byte[] cd = new byte[(int) cdSize];
            file.seek(cdOffset);
            file.readFully(cd);
            ByteBuffer c = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN);
            int p = 0;
            for (int i = 0; i < count; i++) {
                if (c.getInt(p) != 0x02014b50) throw new IOException("Damaged APK directory entry");
                Entry e = new Entry();
                e.flags = c.getShort(p + 8) & 0xffff;
                e.method = c.getShort(p + 10) & 0xffff;
                e.time = c.getShort(p + 12) & 0xffff;
                e.date = c.getShort(p + 14) & 0xffff;
                e.crc = c.getInt(p + 16) & 0xffffffffL;
                e.csize = c.getInt(p + 20) & 0xffffffffL;
                e.usize = c.getInt(p + 24) & 0xffffffffL;
                int nl = c.getShort(p + 28) & 0xffff;
                int xl = c.getShort(p + 30) & 0xffff;
                int cl = c.getShort(p + 32) & 0xffff;
                e.externalAttrs = c.getInt(p + 38);
                e.headerOffset = c.getInt(p + 42) & 0xffffffffL;
                e.rawName = new byte[nl];
                System.arraycopy(cd, p + 46, e.rawName, 0, nl);
                e.name = new String(e.rawName, "UTF-8");
                entries.add(e);
                p += 46 + nl + xl + cl;
            }
        }

        long dataOffset(Entry e) throws IOException {
            byte[] h = new byte[30];
            file.seek(e.headerOffset);
            file.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            if (b.getInt(0) != 0x04034b50) throw new IOException("Damaged APK entry " + e.name);
            return e.headerOffset + 30 + (b.getShort(26) & 0xffff) + (b.getShort(28) & 0xffff);
        }

        Entry find(String name) {
            for (Entry e : entries) if (e.name.equals(name)) return e;
            return null;
        }

        byte[] read(Entry e) throws IOException {
            if (e.usize > 512L * 1024 * 1024 || e.csize > 512L * 1024 * 1024) throw new IOException("Entry too large: " + e.name);
            byte[] raw = new byte[(int) e.csize];
            file.seek(dataOffset(e));
            file.readFully(raw);
            if (e.method == STORED) return raw;
            if (e.method != DEFLATED) throw new IOException("Unknown compression in " + e.name);
            byte[] out = new byte[(int) e.usize];
            Inflater inf = new Inflater(true);
            try {
                inf.setInput(raw);
                int n = 0;
                while (n < out.length) {
                    int r = inf.inflate(out, n, out.length - n);
                    if (r <= 0) throw new EOFException("Damaged entry " + e.name);
                    n += r;
                }
            } catch (DataFormatException x) {
                throw new IOException("Damaged entry " + e.name, x);
            } finally {
                inf.end();
            }
            return out;
        }

        @Override public void close() throws IOException {
            file.close();
        }
    }

    /** Writes entries with the alignment Android needs; hands the directory back so it can be signed. */
    static final class Writer {
        private final OutputStream out;
        private final ByteArrayOutputStream directory = new ByteArrayOutputStream();
        private long offset;
        private int count;
        private final byte[] buf = new byte[1 << 18];

        Writer(OutputStream out) {
            this.out = out;
        }

        long offset() {
            return offset;
        }

        void copy(Reader in, Entry e) throws IOException {
            long data = in.dataOffset(e);
            header(e, e.method, e.crc, e.csize, e.usize);
            in.file.seek(data);
            long left = e.csize;
            while (left > 0) {
                int n = in.file.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new EOFException("Damaged entry " + e.name);
                out.write(buf, 0, n);
                left -= n;
            }
            offset += e.csize;
        }

        void replace(Entry e, byte[] content) throws IOException {
            CRC32 crc = new CRC32();
            crc.update(content);
            byte[] body = content;
            if (e.method == DEFLATED) {
                Deflater d = new Deflater(6, true);
                d.setInput(content);
                d.finish();
                ByteArrayOutputStream bo = new ByteArrayOutputStream(content.length / 2 + 64);
                while (!d.finished()) {
                    int n = d.deflate(buf);
                    bo.write(buf, 0, n);
                }
                d.end();
                body = bo.toByteArray();
            }
            header(e, e.method, crc.getValue(), body.length, content.length);
            out.write(body);
            offset += body.length;
        }

        private void header(Entry e, int method, long crc, long csize, long usize) throws IOException {
            if (offset + csize > 0xfffffff0L) throw new IOException("App is too large to clone");
            int align = method != STORED ? 1 : e.name.endsWith(".so") ? 16384 : 4;
            int extra = 0;
            if (align > 1) {
                long base = offset + 30 + e.rawName.length;
                if (base % align != 0) {
                    extra = 6;
                    extra += (int) ((align - (base + 6) % align) % align);
                }
            }
            int flags = e.flags & ~0x0009; // sizes go in the header, never after the data
            ByteBuffer b = ByteBuffer.allocate(30 + e.rawName.length + extra).order(ByteOrder.LITTLE_ENDIAN);
            b.putInt(0x04034b50).putShort((short) 20).putShort((short) flags).putShort((short) method);
            b.putShort((short) e.time).putShort((short) e.date);
            b.putInt((int) crc).putInt((int) csize).putInt((int) usize);
            b.putShort((short) e.rawName.length).putShort((short) extra).put(e.rawName);
            if (extra > 0) b.putShort((short) 0xd935).putShort((short) (extra - 4)).putShort((short) align);

            ByteBuffer c = ByteBuffer.allocate(46 + e.rawName.length).order(ByteOrder.LITTLE_ENDIAN);
            c.putInt(0x02014b50).putShort((short) 20).putShort((short) 20).putShort((short) flags).putShort((short) method);
            c.putShort((short) e.time).putShort((short) e.date);
            c.putInt((int) crc).putInt((int) csize).putInt((int) usize);
            c.putShort((short) e.rawName.length).putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
            c.putInt(e.externalAttrs).putInt((int) offset).put(e.rawName);
            directory.write(c.array());

            out.write(b.array());
            offset += b.capacity();
            count++;
        }

        byte[] directory() {
            return directory.toByteArray();
        }

        /** End record that points at the given directory offset. */
        byte[] end(long directoryOffset) {
            ByteBuffer b = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
            b.putInt(0x06054b50).putShort((short) 0).putShort((short) 0);
            b.putShort((short) count).putShort((short) count);
            b.putInt(directory.size()).putInt((int) directoryOffset).putShort((short) 0);
            return b.array();
        }
    }
}
