package app.myclones.engine;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Makes a tiny app that answers the same links as one original app and passes them to My Clones.
 * Android decides per installed app which links it may open, so this has to be an app of its own.
 */
public final class LinkHelper {
    private static final int NAME = 0x01010003, LABEL = 0x01010001, THEME = 0x01010000, HAS_CODE = 0x0101000c;
    private static final int ENABLED = 0x0101000e, EXPORTED = 0x01010010, TASK_AFFINITY = 0x01010012;
    private static final int EXCLUDE_FROM_RECENTS = 0x01010017, MIME_TYPE = 0x01010026, SCHEME = 0x01010027;
    private static final int MIN_SDK = 0x0101020c, VERSION_CODE = 0x0101021b, VERSION_NAME = 0x0101021c, TARGET_SDK = 0x01010270;
    private static final int THEME_NO_DISPLAY = 0x01030055;

    private LinkHelper() {
    }

    /** Name of the helper for an app; the same app always gets the same one. */
    public static String nameFor(String original) {
        return "app.myclones.links.x" + Integer.toHexString(original.hashCode());
    }

    /** Returns how many groups of links the helper answers; with none, no file is written. */
    public static int make(List<File> apks, byte[] code, String original, String label, int version, File out,
            CloneEngine.Env env, Signer signer) throws IOException, GeneralSecurityException {
        XmlBuilder.Node manifest = new XmlBuilder.Node("manifest").text(0, "package", nameFor(original))
                .number(VERSION_CODE, "versionCode", version).text(VERSION_NAME, "versionName", "1");
        manifest.child("uses-sdk").number(MIN_SDK, "minSdkVersion", 29).number(TARGET_SDK, "targetSdkVersion", 34);
        manifest.child("queries").child("package").text(NAME, "name", "app.myclones");
        XmlBuilder.Node app = manifest.child("application").text(LABEL, "label", label).flag(HAS_CODE, "hasCode", true);
        XmlBuilder.Node screen = app.child("activity").text(NAME, "name", "app.myclones.link.LinkActivity").text(LABEL, "label", label)
                .flag(EXPORTED, "exported", true).flag(EXCLUDE_FROM_RECENTS, "excludeFromRecents", true)
                .text(TASK_AFFINITY, "taskAffinity", "").reference(THEME, "theme", THEME_NO_DISPLAY);

        int filters = 0;
        Set<String> seen = new HashSet<String>();
        for (File f : apks) {
            Zip.Reader z = new Zip.Reader(f);
            Axml m;
            try {
                Zip.Entry e = z.find("AndroidManifest.xml");
                if (e == null) continue;
                m = new Axml(z.read(e));
            } finally {
                z.close();
            }
            for (Axml.Element e : m.elements) {
                if (!e.name.equals("intent-filter") || !opensLinks(e) || off(e.parent)) continue;
                XmlBuilder.Node copy = new XmlBuilder.Node("intent-filter");
                StringBuilder key = new StringBuilder();
                boolean usable = true, standard = false;
                for (Axml.Element c : e.children) {
                    usable &= copy(c, copy, env, key);
                    standard |= c.name.equals("category") && "android.intent.category.DEFAULT".equals(c.get(NAME));
                }
                if (!usable || !seen.add(key.toString())) continue;
                if (!standard) copy.child("category").text(NAME, "name", "android.intent.category.DEFAULT");
                screen.children.add(copy);
                filters++;
            }
        }
        if (filters == 0) return 0;

        FileOutputStream fo = new FileOutputStream(out);
        BufferedOutputStream bo = new BufferedOutputStream(fo);
        Zip.Writer zip = new Zip.Writer(bo);
        try {
            zip.replace(entry("AndroidManifest.xml"), XmlBuilder.build(manifest));
            zip.replace(entry("classes.dex"), code);
        } finally {
            bo.close();
        }
        signer.finish(out, zip);
        return filters;
    }

    private static Zip.Entry entry(String name) throws IOException {
        Zip.Entry e = new Zip.Entry();
        e.name = name;
        e.rawName = name.getBytes("UTF-8");
        e.method = Zip.DEFLATED;
        e.date = 0x21; // 1 January 1980
        return e;
    }

    private static boolean off(Axml.Element component) {
        if (component == null || !component.name.startsWith("activity")) return true;
        int i = component.find(ENABLED);
        return i >= 0 && component.type(i) == 0x12 && component.data(i) == 0;
    }

    private static boolean opensLinks(Axml.Element filter) {
        boolean view = false, browsable = false, scheme = false;
        for (Axml.Element c : filter.children) {
            String name = c.get(NAME);
            view |= c.name.equals("action") && "android.intent.action.VIEW".equals(name);
            browsable |= c.name.equals("category") && "android.intent.category.BROWSABLE".equals(name);
            if (c.name.equals("data")) {
                if (c.find(MIME_TYPE) >= 0) return false; // files, not links
                scheme |= c.find(SCHEME) >= 0;
            }
        }
        return view && browsable && scheme;
    }

    private static boolean copy(Axml.Element from, XmlBuilder.Node into, CloneEngine.Env env, StringBuilder key) {
        XmlBuilder.Node n = into.child(from.name);
        key.append('<').append(from.name);
        for (int i = 0, count = from.count(); i < count; i++) {
            int id = from.attrId(i), type = from.type(i), data = from.data(i);
            if (id == 0) continue;
            String name = from.attrName(i), text = from.text(i);
            if (name.length() == 0) name = "a" + Integer.toHexString(id);
            if (type == Axml.TYPE_REFERENCE) { // the text lives in the original app, so write it out here
                text = env.resolveString(data);
                if (text == null) return false;
                type = Axml.TYPE_STRING;
            }
            n.add(id, name, type, data, text);
            key.append(' ').append(id).append('=').append(text == null ? String.valueOf(data) : text);
        }
        for (Axml.Element c : from.children) if (!copy(c, n, env, key)) return false;
        key.append('>');
        return true;
    }
}
