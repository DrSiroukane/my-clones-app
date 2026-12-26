package app.myclones.engine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Adler32;

/**
 * Finds the places where an app's code spells out its own name, and swaps in the clone's name.
 *
 * Text inside a dex file must stay sorted, and moving it would mean rewriting all code. So a
 * replacement always has the same length and must sort into the same slot; {@link Slots} checks that.
 */
final class Dex {
    /** What a piece of text has to look like to count as a mention of a target. */
    enum Kind {
        PACKAGE, AUTHORITY, EXACT
    }

    static final class Target {
        final String text;
        final Kind kind;

        Target(String text, Kind kind) {
            this.text = text;
            this.kind = kind;
        }

        /** Position of the target inside s, or -1 when s doesn't mention it. */
        int find(String s) {
            int n = text.length();
            if (s.length() < n) return -1;
            if (s.length() == n) return s.equals(text) ? 0 : -1;
            if (kind == Kind.EXACT) return -1;
            if (kind == Kind.AUTHORITY) {
                return s.startsWith("content://") && s.startsWith(text, 10)
                        && (s.length() == 10 + n || s.charAt(10 + n) == '/') ? 10 : -1;
            }
            if (s.startsWith("http")) return -1;
            int at = s.indexOf(text);
            while (at >= 0) {
                boolean before = at == 0 || s.charAt(at - 1) == '/' || s.charAt(at - 1) == ':';
                boolean after = at + n == s.length() || s.charAt(at + n) == '/';
                if (before && after) return at;
                at = s.indexOf(text, at + 1);
            }
            return -1;
        }
    }

    private static final class Slot {
        int index, dataOffset, position;
        String text;
        Target target;
    }

    /** All mentions in one dex file, plus the neighbours that limit what they may change into. */
    static final class Slots {
        private final List<Slot> slots = new ArrayList<Slot>();
        private final TreeMap<Integer, String> now = new TreeMap<Integer, String>();

        boolean mentions(Target t) {
            for (Slot s : slots) if (s.target == t) return true;
            return false;
        }

        /** Can every mention of t become `to` without breaking the sort order? */
        boolean fits(Target t, String to) {
            Map<Integer, String> next = new HashMap<Integer, String>();
            for (Slot s : slots) if (s.target == t) next.put(s.index, changed(s, to));
            for (Integer i : next.keySet()) {
                String me = next.get(i);
                String before = next.containsKey(i - 1) ? next.get(i - 1) : now.get(i - 1);
                String after = next.containsKey(i + 1) ? next.get(i + 1) : now.get(i + 1);
                if (before != null && before.compareTo(me) >= 0) return false;
                if (after != null && me.compareTo(after) >= 0) return false;
            }
            return true;
        }

        void commit(Target t, String to) {
            for (Slot s : slots) if (s.target == t) now.put(s.index, changed(s, to));
        }

        private static String changed(Slot s, String to) {
            return s.text.substring(0, s.position) + to + s.text.substring(s.position + s.target.text.length());
        }
    }

    private Dex() {
    }

    static boolean supported(byte[] d) {
        // "dex\n035" to "dex\n040"; 041 puts several files in one container and is left alone.
        return d.length > 112 && d[0] == 'd' && d[1] == 'e' && d[2] == 'x' && d[3] == '\n'
                && d[4] == '0' && (d[5] == '3' || d[5] == '4' && d[6] == '0');
    }

    static Slots scan(byte[] d, List<Target> targets) throws IOException {
        Slots out = new Slots();
        if (!supported(d) || targets.isEmpty()) return out;
        try {
            ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int count = b.getInt(56), ids = b.getInt(60);
            byte[][] needles = new byte[targets.size()][];
            for (int i = 0; i < needles.length; i++) needles[i] = targets.get(i).text.getBytes("US-ASCII");
            for (int i = 0; i < count; i++) {
                int p = b.getInt(ids + i * 4);
                while ((d[p] & 0x80) != 0) p++;
                p++;
                int end = p;
                while (d[end] != 0) end++;
                for (int t = 0; t < needles.length; t++) {
                    if (end - p < needles[t].length || !has(d, p, end, needles[t])) continue;
                    String s = text(d, p, end);
                    if (s == null) break; // not plain ASCII: leave it alone
                    int at = targets.get(t).find(s);
                    if (at < 0) continue;
                    Slot slot = new Slot();
                    slot.index = i;
                    slot.dataOffset = p;
                    slot.position = at;
                    slot.text = s;
                    slot.target = targets.get(t);
                    out.slots.add(slot);
                    break;
                }
            }
            for (Slot s : out.slots) {
                for (int i = s.index - 1; i <= s.index + 1; i++) {
                    if (i >= 0 && i < count && !out.now.containsKey(i)) out.now.put(i, stringAt(d, b.getInt(ids + i * 4)));
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("This app's code could not be read", e);
        }
        return out;
    }

    /** Writes the new names and refreshes the file's two checksums. */
    static boolean apply(byte[] d, Slots slots, Map<Target, String> renames) throws IOException {
        boolean changed = false;
        for (Slot s : slots.slots) {
            String to = renames.get(s.target);
            if (to == null) continue;
            if (to.length() != s.target.text.length()) throw new IOException("Internal error: lengths differ");
            for (int i = 0; i < to.length(); i++) d[s.dataOffset + s.position + i] = (byte) to.charAt(i);
            changed = true;
        }
        if (changed) {
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-1");
                sha.update(d, 32, d.length - 32);
                System.arraycopy(sha.digest(), 0, d, 12, 20);
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
            Adler32 a = new Adler32();
            a.update(d, 12, d.length - 12);
            ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).putInt(8, (int) a.getValue());
        }
        return changed;
    }

    private static boolean has(byte[] d, int from, int to, byte[] needle) {
        int last = to - needle.length;
        outer:
        for (int i = from; i <= last; i++) {
            if (d[i] != needle[0]) continue;
            for (int k = 1; k < needle.length; k++) if (d[i + k] != needle[k]) continue outer;
            return true;
        }
        return false;
    }

    private static String text(byte[] d, int from, int to) {
        char[] c = new char[to - from];
        for (int i = 0; i < c.length; i++) {
            if (d[from + i] < 0) return null;
            c[i] = (char) d[from + i];
        }
        return new String(c);
    }

    /** Decodes dex text (modified UTF-8) into UTF-16 units, which is also the order dex files sort by. */
    private static String stringAt(byte[] d, int p) {
        while ((d[p] & 0x80) != 0) p++;
        p++;
        StringBuilder s = new StringBuilder();
        while (d[p] != 0) {
            int a = d[p++] & 0xff;
            if (a < 0x80) s.append((char) a);
            else if (a < 0xe0) s.append((char) ((a & 0x1f) << 6 | d[p++] & 0x3f));
            else {
                int b = d[p++] & 0x3f, c = d[p++] & 0x3f;
                s.append((char) ((a & 0x0f) << 12 | b << 6 | c));
            }
        }
        return s.toString();
    }
}
