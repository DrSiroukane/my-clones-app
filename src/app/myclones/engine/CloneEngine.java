package app.myclones.engine;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns an installed app into an independent copy with its own identity.
 *
 * Everything an Android phone requires to be unique is renamed: the package, its content providers,
 * the permissions it defines, and its account type. Nothing is injected into the app, and nothing is
 * faked: checks an app makes on its own signature will still see that this is a copy.
 */
public final class CloneEngine {
    private static final int NAME = 0x01010003, LABEL = 0x01010001, PERMISSION = 0x01010006;
    private static final int READ_PERMISSION = 0x01010007, WRITE_PERMISSION = 0x01010008;
    private static final int MANAGE_SPACE = 0x01010004, SHARED_USER = 0x0101000b, PROCESS = 0x01010011;
    private static final int TASK_AFFINITY = 0x01010012, AUTHORITIES = 0x01010018, TARGET_PACKAGE = 0x01010021;
    private static final int VALUE = 0x01010024, TARGET_ACTIVITY = 0x01010202, SHARED_USER_LABEL = 0x01010261;
    private static final int BACKUP_AGENT = 0x0101027f, ACCOUNT_TYPE = 0x0101028f, CONTENT_AUTHORITY = 0x01010290;
    private static final int SUGGEST_AUTHORITY = 0x010101d6, PARENT_ACTIVITY = 0x010103a7, COMPONENT_FACTORY = 0x0101057a;
    private static final int[] CLASS_ATTRS = {NAME, MANAGE_SPACE, TARGET_ACTIVITY, BACKUP_AGENT, PARENT_ACTIVITY, COMPONENT_FACTORY};

    /** What the engine needs to ask the phone. */
    public interface Env {
        boolean packageExists(String name);

        /** Package that already uses this name, or null when it is free. */
        String authorityOwner(String authority);

        String permissionOwner(String permission);

        String accountTypeOwner(String type);

        /** Text of a string resource of the original app, or null. */
        String resolveString(int resourceId);

        void progress(int percent);
    }

    /** The app itself asks not to be run as a copy. */
    public static final class NotAllowedException extends IOException {
        public NotAllowedException(String message) {
            super(message);
        }
    }

    public static final class Request {
        public List<File> apks;
        public File outputDir;
        public String label;
        /** Name of an existing clone to update, or null to make a new one. */
        public String clonePackage;
        /** Leave the app's code untouched; helps with some apps that crash after a normal clone. */
        public boolean simple;
    }

    public static final class Result {
        public String originalPackage, clonePackage;
        public final List<File> apks = new ArrayList<File>();
        public final List<String> notes = new ArrayList<String>();
    }

    private static final class Part {
        File file;
        Axml manifest;
        final Map<String, Dex.Slots> dex = new LinkedHashMap<String, Dex.Slots>();
        final Map<String, Axml> xml = new HashMap<String, Axml>();
    }

    private final Env env;
    private final Signer signer;

    private Request request;
    private String from, to;
    private final List<Part> parts = new ArrayList<Part>();
    private final Map<Dex.Target, String> codeNames = new HashMap<Dex.Target, String>();
    private final Map<String, String> authorities = new LinkedHashMap<String, String>();
    private final Map<String, String> authorityExact = new HashMap<String, String>();
    private final Map<String, String> permissions = new HashMap<String, String>();
    private final Map<String, String> accountTypes = new HashMap<String, String>();
    private final Map<String, String> resourceText = new HashMap<String, String>();

    private CloneEngine(Env env, Signer signer) {
        this.env = env;
        this.signer = signer;
    }

    public static Result clone(Request request, Env env, Signer signer) throws IOException, GeneralSecurityException {
        CloneEngine e = new CloneEngine(env, signer);
        e.request = request;
        return e.run();
    }

    private Result run() throws IOException, GeneralSecurityException {
        Result result = new Result();
        for (File f : request.apks) {
            Part p = new Part();
            p.file = f;
            Zip.Reader z = new Zip.Reader(f);
            try {
                Zip.Entry m = z.find("AndroidManifest.xml");
                if (m == null) throw new IOException("This isn't a complete app: " + f.getName());
                p.manifest = new Axml(z.read(m));
            } finally {
                z.close();
            }
            parts.add(p);
        }
        from = packageOf(parts.get(0).manifest);
        checkAllowed();
        env.progress(3);

        Set<String> declared = new LinkedHashSet<String>();
        Set<String> declaredPermissions = new LinkedHashSet<String>();
        Set<String> declaredAccounts = new LinkedHashSet<String>();
        collectNames(declared, declaredPermissions);
        collectXml(declaredAccounts);
        env.progress(8);

        chooseNames(declared, declaredPermissions, declaredAccounts, result);
        env.progress(20);

        long total = 1, done = 0;
        for (Part p : parts) total += p.file.length();
        if (!request.outputDir.isDirectory() && !request.outputDir.mkdirs()) throw new IOException("No room for temporary files");
        int n = 0;
        for (Part p : parts) {
            File out = new File(request.outputDir, n++ + ".apk");
            write(p, out, done, total);
            done += p.file.length();
            result.apks.add(out);
        }
        env.progress(100);
        result.originalPackage = from;
        result.clonePackage = to;
        return result;
    }

    private static String packageOf(Axml manifest) throws IOException {
        int i = manifest.root.findPlain("package");
        String name = i < 0 ? null : manifest.root.text(i);
        if (name == null || name.length() == 0) throw new IOException("This app has no package name");
        return name;
    }

    private void checkAllowed() throws IOException {
        for (Part p : parts) {
            String user = p.manifest.root.get(SHARED_USER);
            if (user != null && user.startsWith("android.uid.")) {
                throw new NotAllowedException("This is part of the phone's system, so a copy of it can't run.");
            }
            for (Axml.Element e : p.manifest.elements) {
                if (!e.name.equals("property") || !"REQUIRE_SECURE_ENV".equals(e.get(NAME))) continue;
                int v = e.find(VALUE);
                boolean off = v >= 0 && (e.type(v) == Axml.TYPE_STRING
                        ? "false".equals(e.text(v)) || "0".equals(e.text(v)) : e.type(v) != Axml.TYPE_REFERENCE && e.data(v) == 0);
                if (!off) throw new NotAllowedException("This app's developer has asked for it not to be cloned.");
            }
        }
    }

    private String textOf(Axml.Element e, int i) {
        if (i < 0) return null;
        if (e.type(i) == Axml.TYPE_REFERENCE) return env.resolveString(e.data(i));
        return e.text(i);
    }

    private static boolean declaresPermission(Axml.Element e) {
        return e.name.equals("permission") || e.name.equals("permission-tree");
    }

    private static boolean installed(Axml.Element provider) {
        return provider.name.equals("provider") && provider.parent != null && provider.parent.name.equals("application");
    }

    private void collectNames(Set<String> authorities, Set<String> permissions) {
        for (Part p : parts) {
            for (Axml.Element e : p.manifest.elements) {
                if (installed(e)) {
                    int i = e.find(AUTHORITIES);
                    String all = textOf(e, i);
                    if (all == null) continue;
                    boolean fromResources = e.type(i) == Axml.TYPE_REFERENCE;
                    for (String a : all.split(";")) {
                        if (a.length() == 0) continue;
                        authorities.add(a);
                        if (fromResources) resourceText.put(a, a);
                    }
                } else if (declaresPermission(e)) {
                    String s = e.get(NAME);
                    if (s != null) permissions.add(s);
                }
            }
        }
    }

    /** Small resource files that also spell out the package or account type (accounts, sync, shortcuts). */
    private void collectXml(Set<String> accounts) throws IOException {
        byte[][] marks = {
                "account-authenticator".getBytes("UTF-8"), "account-authenticator".getBytes("UTF-16LE"),
                "sync-adapter".getBytes("UTF-8"), "sync-adapter".getBytes("UTF-16LE"),
                "searchable".getBytes("UTF-8"), "searchable".getBytes("UTF-16LE"),
                from.getBytes("UTF-8"), from.getBytes("UTF-16LE")};
        for (Part p : parts) {
            Zip.Reader z = new Zip.Reader(p.file);
            try {
                for (Zip.Entry e : z.entries) {
                    if (!e.name.startsWith("res/") || e.usize > 65536 || e.usize < 32) continue;
                    if (!e.name.endsWith(".xml")) continue;
                    byte[] d = z.read(e);
                    if (d[0] != 3 || d[1] != 0 || !containsAny(d, marks)) continue;
                    Axml x;
                    try {
                        x = new Axml(d);
                    } catch (IOException unusual) {
                        continue;
                    }
                    boolean relevant = false;
                    for (Axml.Element el : x.elements) {
                        int i = el.find(ACCOUNT_TYPE);
                        if (i >= 0 && el.name.equals("account-authenticator")) {
                            String type = textOf(el, i);
                            if (type != null) {
                                accounts.add(type);
                                if (el.type(i) == Axml.TYPE_REFERENCE) resourceText.put(type, type);
                            }
                        }
                        relevant |= i >= 0 || el.find(CONTENT_AUTHORITY) >= 0 || el.find(SUGGEST_AUTHORITY) >= 0 || el.find(TARGET_PACKAGE) >= 0;
                    }
                    if (relevant) p.xml.put(e.name, x);
                }
            } finally {
                z.close();
            }
        }
    }

    private static boolean containsAny(byte[] d, byte[][] marks) {
        for (byte[] m : marks) {
            outer:
            for (int i = 0; i <= d.length - m.length; i++) {
                for (int k = 0; k < m.length; k++) if (d[i + k] != m[k]) continue outer;
                return true;
            }
        }
        return false;
    }

    private void chooseNames(Set<String> declared, Set<String> declaredPermissions, Set<String> accounts, Result result)
            throws IOException {
        Dex.Target self = new Dex.Target(from, Dex.Kind.PACKAGE);
        Map<String, Dex.Target> targets = new LinkedHashMap<String, Dex.Target>();
        targets.put(from, self);
        if (!request.simple) {
            for (String s : declared) if (!targets.containsKey(s)) targets.put(s, new Dex.Target(s, Dex.Kind.AUTHORITY));
            for (String s : accounts) if (!targets.containsKey(s)) targets.put(s, new Dex.Target(s, Dex.Kind.EXACT));
            for (String s : declaredPermissions) if (!targets.containsKey(s)) targets.put(s, new Dex.Target(s, Dex.Kind.EXACT));
            List<Dex.Target> list = new ArrayList<Dex.Target>(targets.values());
            for (Part p : parts) {
                Zip.Reader z = new Zip.Reader(p.file);
                try {
                    for (Zip.Entry e : z.entries) {
                        if (!isDex(e.name)) continue;
                        byte[] d = z.read(e);
                        if (!Dex.supported(d)) {
                            result.notes.add("Newer code format left unchanged");
                            continue;
                        }
                        p.dex.put(e.name, Dex.scan(d, list));
                    }
                } finally {
                    z.close();
                }
            }
        }

        // 1. The clone's own package name.
        boolean codeFollows = true;
        if (request.clonePackage != null) {
            to = request.clonePackage;
            codeFollows = to.length() == from.length() && fits(self, to);
        } else {
            for (String c : new Variants(from, true)) {
                if (fits(self, c) && !env.packageExists(c)) {
                    to = c;
                    break;
                }
            }
            if (to == null) {
                codeFollows = false;
                for (String c : new Variants(from, true)) {
                    if (!env.packageExists(c)) {
                        to = c;
                        break;
                    }
                }
            }
            if (to == null) throw new IOException("No free name left for another copy of this app");
        }
        if (codeFollows) {
            commit(self, to);
            if (!request.simple && to.length() == from.length()) resourceText.put(from, to);
        } else {
            result.notes.add("Some mentions of the app's own name in its code could not be changed");
        }

        // 2. Content providers. One provider may answer to several names, so the clone gets the name
        //    computed from its package and, if the code spells the old one out, a matching replacement.
        for (String s : declared) {
            if (s.equals(from)) {
                authorities.put(s, to);
                authorityExact.put(s, to);
                continue;
            }
            String computed = s.startsWith(from + ".") ? to + s.substring(from.length()) : null;
            String exact = null;
            Dex.Target t = targets.get(s);
            if (!request.simple && t != null && (resourceText.containsKey(s) || mentioned(t))) {
                for (String c : new Variants(s, false)) {
                    if (!fits(t, c) || authorities.containsKey(c) || authorityExact.containsValue(c)) continue;
                    String owner = env.authorityOwner(c);
                    if (owner == null || owner.equals(to)) {
                        exact = c;
                        break;
                    }
                }
                if (exact != null) {
                    commit(t, exact);
                    if (resourceText.containsKey(s)) resourceText.put(s, exact);
                } else {
                    result.notes.add("One shared-data name could not be changed in the code");
                    resourceText.remove(s);
                }
            }
            if (computed == null && exact == null) computed = s + "." + to;
            authorities.put(s, computed == null ? exact : exact == null ? computed : computed + ";" + exact);
            authorityExact.put(s, exact != null ? exact : computed);
        }

        // 3. Permissions the app defines for itself.
        for (String s : declaredPermissions) {
            String next = null;
            Dex.Target t = targets.get(s);
            if (s.equals(from)) next = to;
            else if (!request.simple && t != null && t.kind == Dex.Kind.EXACT && mentioned(t)) {
                for (String c : new Variants(s, false)) {
                    if (!fits(t, c) || permissions.containsValue(c)) continue;
                    String owner = env.permissionOwner(c);
                    if (owner == null || owner.equals(to)) {
                        next = c;
                        commit(t, c);
                        break;
                    }
                }
            }
            if (next == null) next = s.startsWith(from + ".") ? to + s.substring(from.length()) : s + "." + to;
            permissions.put(s, next);
        }

        // 4. The type under which the app adds itself to the phone's accounts list.
        for (String s : accounts) {
            if (s.equals(from)) {
                accountTypes.put(s, to);
                continue;
            }
            Dex.Target t = targets.get(s);
            String next = null;
            if (!request.simple && t != null && t.kind == Dex.Kind.EXACT) {
                for (String c : new Variants(s, false)) {
                    if (!fits(t, c)) continue;
                    String owner = env.accountTypeOwner(c);
                    if (owner == null || owner.equals(to)) {
                        next = c;
                        break;
                    }
                }
            }
            if (next != null) {
                commit(t, next);
                accountTypes.put(s, next);
                if (resourceText.containsKey(s)) resourceText.put(s, next);
            } else {
                resourceText.remove(s);
            }
        }
        // Anything still mapped to itself was not renamed.
        for (String s : new ArrayList<String>(resourceText.keySet())) {
            if (s.equals(resourceText.get(s)) || s.length() != resourceText.get(s).length()) resourceText.remove(s);
        }
    }

    private boolean mentioned(Dex.Target t) {
        for (Part p : parts) for (Dex.Slots s : p.dex.values()) if (s.mentions(t)) return true;
        return false;
    }

    private boolean fits(Dex.Target t, String name) {
        for (Part p : parts) for (Dex.Slots s : p.dex.values()) if (!s.fits(t, name)) return false;
        return true;
    }

    private void commit(Dex.Target t, String name) {
        for (Part p : parts) for (Dex.Slots s : p.dex.values()) s.commit(t, name);
        codeNames.put(t, name);
    }

    private static boolean isDex(String name) {
        return name.startsWith("classes") && name.endsWith(".dex") && name.indexOf('/') < 0;
    }

    private void editManifest(Axml m) throws IOException {
        int pkg = m.root.findPlain("package");
        if (!from.equals(m.root.text(pkg))) throw new IOException("These files belong to different apps");
        m.root.setText(pkg, to);
        for (int id : new int[]{SHARED_USER, SHARED_USER_LABEL}) {
            int i = m.root.find(id);
            if (i >= 0) m.root.remove(i);
        }
        for (Axml.Element e : m.elements) {
            boolean component = e.name.equals("application") || e.name.equals("activity") || e.name.equals("activity-alias")
                    || e.name.equals("service") || e.name.equals("receiver") || e.name.equals("provider")
                    || e.name.equals("instrumentation");
            if (component) {
                for (int id : CLASS_ATTRS) {
                    int i = e.find(id);
                    String s = i < 0 ? null : e.text(i);
                    if (s == null || s.length() == 0) continue;
                    if (s.charAt(0) == '.') e.setText(i, from + s);
                    else if (s.indexOf('.') < 0) e.setText(i, from + "." + s);
                }
                swapPrefix(e, PROCESS, false);
                swapPrefix(e, TASK_AFFINITY, true);
            }
            if (e.name.equals("application") || launches(e)) {
                int i = e.find(LABEL);
                if (i >= 0) e.setText(i, request.label);
            }
            if (installed(e)) {
                int i = e.find(AUTHORITIES);
                String all = textOf(e, i);
                if (all != null) {
                    LinkedHashSet<String> names = new LinkedHashSet<String>();
                    for (String a : all.split(";")) {
                        String next = authorities.get(a);
                        if (next != null) for (String s : next.split(";")) names.add(s);
                    }
                    StringBuilder b = new StringBuilder();
                    for (String s : names) b.append(b.length() == 0 ? "" : ";").append(s);
                    e.setText(i, b.toString());
                }
            }
            if (declaresPermission(e) || e.name.startsWith("uses-permission")) rename(e, NAME, permissions);
            rename(e, PERMISSION, permissions);
            rename(e, READ_PERMISSION, permissions);
            rename(e, WRITE_PERMISSION, permissions);
            if (e.name.equals("instrumentation") || e.name.equals("overlay")) renameSelf(e, TARGET_PACKAGE);
            if (e.name.equals("meta-data")) rename(e, VALUE, authorityExact);
        }
    }

    /** Is this the entry that puts an icon on the home screen? */
    private static boolean launches(Axml.Element e) {
        if (!e.name.equals("activity") && !e.name.equals("activity-alias")) return false;
        for (Axml.Element filter : e.children) {
            for (Axml.Element c : filter.children) {
                if (!c.name.equals("category")) continue;
                String s = c.get(NAME);
                if ("android.intent.category.LAUNCHER".equals(s) || "android.intent.category.LEANBACK_LAUNCHER".equals(s)) return true;
            }
        }
        return false;
    }

    private void swapPrefix(Axml.Element e, int id, boolean separateOthers) {
        int i = e.find(id);
        String s = i < 0 ? null : e.text(i);
        if (s == null || s.length() == 0 || s.charAt(0) == ':') return;
        if (s.equals(from) || s.startsWith(from + ".") || s.startsWith(from + ":")) e.setText(i, to + s.substring(from.length()));
        else if (separateOthers) e.setText(i, s + "." + to);
    }

    private static void rename(Axml.Element e, int id, Map<String, String> names) {
        int i = e.find(id);
        String s = i < 0 ? null : e.text(i);
        String next = s == null ? null : names.get(s);
        if (next != null) e.setText(i, next);
    }

    private void renameSelf(Axml.Element e, int id) {
        int i = e.find(id);
        if (i >= 0 && from.equals(e.text(i))) e.setText(i, to);
    }

    private void write(Part p, File out, long doneBefore, long total) throws IOException, GeneralSecurityException {
        editManifest(p.manifest);
        for (Axml x : p.xml.values()) {
            for (Axml.Element e : x.elements) {
                renameSelf(e, TARGET_PACKAGE);
                rename(e, ACCOUNT_TYPE, accountTypes);
                rename(e, CONTENT_AUTHORITY, authorityExact);
                rename(e, SUGGEST_AUTHORITY, authorityExact);
            }
        }
        Zip.Reader in = new Zip.Reader(p.file);
        try {
            FileOutputStream fo = new FileOutputStream(out);
            BufferedOutputStream bo = new BufferedOutputStream(fo, 1 << 18);
            Zip.Writer zip = new Zip.Writer(bo);
            try {
                int last = -1;
                Set<String> seen = new java.util.HashSet<String>();
                for (Zip.Entry e : in.entries) {
                    if (oldSignature(e.name) || !seen.add(e.name)) continue;
                    if (e.name.equals("AndroidManifest.xml")) {
                        zip.replace(e, p.manifest.toBytes());
                    } else if (p.xml.containsKey(e.name)) {
                        zip.replace(e, p.xml.get(e.name).toBytes());
                    } else if (e.name.equals("resources.arsc")) {
                        byte[] d = in.read(e);
                        boolean changed = Arsc.renamePackage(d, from, to);
                        changed |= Arsc.replaceStrings(d, resourceText);
                        if (changed) zip.replace(e, d);
                        else zip.copy(in, e);
                    } else if (p.dex.containsKey(e.name)) {
                        byte[] d = in.read(e);
                        if (Dex.apply(d, p.dex.get(e.name), codeNames)) zip.replace(e, d);
                        else zip.copy(in, e);
                    } else {
                        zip.copy(in, e);
                    }
                    int percent = 20 + (int) (70 * (doneBefore + zip.offset()) / total);
                    if (percent != last) env.progress(Math.min(90, last = percent));
                }
            } finally {
                bo.close();
            }
            signer.finish(out, zip);
        } finally {
            in.close();
        }
    }

    private static boolean oldSignature(String name) {
        if (name.equals("stamp-cert-sha256")) return true;
        if (!name.startsWith("META-INF/") || name.indexOf('/', 9) >= 0) return false;
        return name.equals("META-INF/MANIFEST.MF") || name.endsWith(".SF") || name.endsWith(".RSA")
                || name.endsWith(".DSA") || name.endsWith(".EC");
    }
}
