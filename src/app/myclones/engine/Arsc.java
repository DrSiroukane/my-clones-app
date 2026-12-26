package app.myclones.engine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

/** In-place edits of resources.arsc: sizes never change, so no offsets have to be recalculated. */
final class Arsc {
    private Arsc() {
    }

    /** Renames the resource package, so an app that looks resources up by its own name still finds them. */
    static boolean renamePackage(byte[] d, String from, String to) throws IOException {
        boolean changed = false;
        try {
            ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            if (d.length < 12 || (b.getShort(0) & 0xffff) != 0x0002) return false;
            int p = b.getShort(2) & 0xffff;
            while (p + 8 <= d.length) {
                int type = b.getShort(p) & 0xffff;
                int size = b.getInt(p + 4);
                if (size < 8) break;
                if (type == 0x0200) {
                    StringBuilder name = new StringBuilder();
                    for (int i = 0; i < 128; i++) {
                        char c = b.getChar(p + 12 + i * 2);
                        if (c == 0) break;
                        name.append(c);
                    }
                    if (name.toString().equals(from) && to.length() < 128) {
                        for (int i = 0; i < 128; i++) b.putChar(p + 12 + i * 2, i < to.length() ? to.charAt(i) : 0);
                        changed = true;
                    }
                }
                p += size;
            }
        } catch (RuntimeException e) {
            throw new IOException("This app's resources could not be read", e);
        }
        return changed;
    }

    /** Swaps whole strings for others of the same length. */
    static boolean replaceStrings(byte[] d, Map<String, String> sameLength) throws IOException {
        if (sameLength.isEmpty()) return false;
        boolean changed = false;
        try {
            ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            if (d.length < 12 || (b.getShort(0) & 0xffff) != 0x0002) return false;
            int p = b.getShort(2) & 0xffff;
            if (p + 28 > d.length || (b.getShort(p) & 0xffff) != 0x0001) return false;
            int head = b.getShort(p + 2) & 0xffff;
            int count = b.getInt(p + 8);
            boolean utf8 = (b.getInt(p + 16) & 0x100) != 0;
            int start = p + b.getInt(p + 20);
            String charset = utf8 ? "UTF-8" : "UTF-16LE";
            byte[][] from = new byte[sameLength.size()][], to = new byte[sameLength.size()][];
            int n = 0;
            for (Map.Entry<String, String> e : sameLength.entrySet()) {
                from[n] = e.getKey().getBytes(charset);
                to[n] = e.getValue().getBytes(charset);
                if (from[n].length != to[n].length) throw new IOException("Internal error: lengths differ");
                n++;
            }
            for (int i = 0; i < count; i++) {
                int[] s = Axml.Pool.span(b, start + b.getInt(p + head + i * 4), utf8);
                for (int k = 0; k < n; k++) {
                    if (s[1] != from[k].length) continue;
                    int j = 0;
                    while (j < s[1] && d[s[0] + j] == from[k][j]) j++;
                    if (j == s[1]) {
                        System.arraycopy(to[k], 0, d, s[0], s[1]);
                        changed = true;
                        break;
                    }
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("This app's resources could not be read", e);
        }
        return changed;
    }

    /** True when any whole string in the table equals the given one. */
    static boolean contains(byte[] d, String s) throws IOException {
        java.util.HashMap<String, String> same = new java.util.HashMap<String, String>();
        same.put(s, s);
        return replaceStrings(d, same);
    }
}
