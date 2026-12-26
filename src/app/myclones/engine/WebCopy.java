package app.myclones.engine;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;

/** Fills in the web copy template: its own package, name, address and icon. */
public final class WebCopy {
    /** Same as versionCode in web/AndroidManifest.xml; copies made with an older one can be updated. */
    public static final int VERSION = 1;
    public static final String PREFIX = "app.myclones.web.";
    private static final String TEMPLATE = PREFIX + "template";
    private static final int LABEL = 0x01010001, NAME = 0x01010003, VALUE = 0x01010024;

    private WebCopy() {
    }

    public static void make(File template, File out, String pkg, String label, String home, byte[] iconBack, byte[] iconFront, Signer signer)
            throws IOException, GeneralSecurityException {
        Zip.Reader in = new Zip.Reader(template);
        try {
            BufferedOutputStream bo = new BufferedOutputStream(new FileOutputStream(out));
            Zip.Writer zip = new Zip.Writer(bo);
            int filled = 0;
            try {
                for (Zip.Entry e : in.entries) {
                    if (e.name.equals("AndroidManifest.xml")) {
                        Axml m = new Axml(in.read(e));
                        m.root.setText(m.root.findPlain("package"), pkg);
                        for (Axml.Element x : m.elements) {
                            if (x.name.equals("application")) {
                                x.setText(x.find(LABEL), label);
                                filled++;
                            } else if (x.name.equals("meta-data") && "home".equals(x.get(NAME))) {
                                x.setText(x.find(VALUE), home);
                                filled++;
                            }
                        }
                        zip.replace(e, m.toBytes());
                    } else if (e.name.equals("resources.arsc")) {
                        byte[] d = in.read(e);
                        if (Arsc.renamePackage(d, TEMPLATE, pkg)) filled++;
                        zip.replace(e, d);
                    } else if (e.name.endsWith("/icon_back.png")) {
                        zip.replace(e, iconBack);
                        filled++;
                    } else if (e.name.endsWith("/icon_front.png")) {
                        zip.replace(e, iconFront);
                        filled++;
                    } else {
                        zip.copy(in, e);
                    }
                }
            } finally {
                bo.close();
            }
            if (filled != 5) throw new IOException("Internal error: the web copy template is incomplete");
            signer.finish(out, zip);
        } finally {
            in.close();
        }
    }
}
