package app.myclones.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads and edits Android's compiled XML (used for the manifest and a few small resource files). */
final class Axml {
    static final int TYPE_REFERENCE = 0x01;
    static final int TYPE_STRING = 0x03;

    /** One opening tag. Attributes stay in their 20-byte form so nothing else is disturbed. */
    final class Element {
        byte[] chunk;
        String name;
        Element parent;
        final List<Element> children = new ArrayList<Element>();

        private ByteBuffer buf() {
            return ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN);
        }

        int count() {
            return buf().getShort(28) & 0xffff;
        }

        private int at(int i) {
            ByteBuffer b = buf();
            return 16 + (b.getShort(24) & 0xffff) + i * (b.getShort(26) & 0xffff);
        }

        int attrId(int i) {
            int n = buf().getInt(at(i) + 4);
            return n >= 0 && n < resourceIds.length ? resourceIds[n] : 0;
        }

        String attrName(int i) {
            return string(buf().getInt(at(i) + 4));
        }

        int type(int i) {
            return buf().get(at(i) + 15) & 0xff;
        }

        int data(int i) {
            return buf().getInt(at(i) + 16);
        }

        String text(int i) {
            return type(i) == TYPE_STRING ? string(data(i)) : null;
        }

        void setText(int i, String value) {
            int index = add(value);
            int p = at(i);
            ByteBuffer b = buf();
            b.putInt(p + 8, index);
            b.putShort(p + 12, (short) 8);
            b.put(p + 14, (byte) 0);
            b.put(p + 15, (byte) TYPE_STRING);
            b.putInt(p + 16, index);
        }

        int find(int id) {
            for (int i = 0, n = count(); i < n; i++) if (attrId(i) == id) return i;
            return -1;
        }

        int findPlain(String attr) {
            for (int i = 0, n = count(); i < n; i++) if (attrId(i) == 0 && attr.equals(attrName(i))) return i;
            return -1;
        }

        String get(int id) {
            int i = find(id);
            return i < 0 ? null : text(i);
        }

        void remove(int i) {
            int p = at(i), size = buf().getShort(26) & 0xffff;
            byte[] c = new byte[chunk.length - size];
            System.arraycopy(chunk, 0, c, 0, p);
            System.arraycopy(chunk, p + size, c, p, chunk.length - p - size);
            chunk = c;
            ByteBuffer b = buf();
            b.putInt(4, c.length);
            b.putShort(28, (short) ((b.getShort(28) & 0xffff) - 1));
            for (int o = 30; o <= 34; o += 2) { // id / class / style positions are 1-based
                int v = b.getShort(o) & 0xffff;
                if (v == i + 1) b.putShort(o, (short) 0);
                else if (v > i + 1) b.putShort(o, (short) (v - 1));
            }
        }
    }

    private final List<String> strings = new ArrayList<String>();
    private final Map<String, Integer> added = new HashMap<String, Integer>();
    private int[] resourceIds = new int[0];
    private final List<Object> body = new ArrayList<Object>(); // byte[] or Element, in file order
    final List<Element> elements = new ArrayList<Element>();
    Element root;

    Axml(byte[] data) throws IOException {
        try {
            parse(data);
        } catch (RuntimeException e) {
            throw new IOException("This app's settings file could not be read", e);
        }
    }

    private void parse(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if ((b.getShort(0) & 0xffff) != 0x0003) throw new IOException("Not a compiled XML file");
        int p = b.getShort(2) & 0xffff;
        int end = Math.min(data.length, b.getInt(4));
        Element open = null;
        while (p + 8 <= end) {
            int type = b.getShort(p) & 0xffff;
            int head = b.getShort(p + 2) & 0xffff;
            int size = b.getInt(p + 4);
            if (size < 8 || p + size > data.length) throw new IOException("Damaged XML");
            if (type == 0x0001) {
                Pool.read(data, p, strings);
            } else if (type == 0x0180) {
                resourceIds = new int[(size - head) / 4];
                for (int i = 0; i < resourceIds.length; i++) resourceIds[i] = b.getInt(p + head + i * 4);
            } else {
                byte[] c = new byte[size];
                System.arraycopy(data, p, c, 0, size);
                if (type == 0x0102) {
                    Element e = new Element();
                    e.chunk = c;
                    e.name = string(b.getInt(p + 20));
                    e.parent = open;
                    if (open != null) open.children.add(e);
                    else if (root == null) root = e;
                    open = e;
                    elements.add(e);
                    body.add(e);
                } else {
                    if (type == 0x0103 && open != null) open = open.parent;
                    body.add(c);
                }
            }
            p += size;
        }
        if (root == null) throw new IOException("Empty XML");
    }

    String string(int i) {
        return i < 0 || i >= strings.size() ? "" : strings.get(i);
    }

    /** New text always goes at the end: earlier strings may be shared or tied to attribute ids. */
    private int add(String s) {
        Integer i = added.get(s);
        if (i == null) {
            i = strings.size();
            strings.add(s);
            added.put(s, i);
        }
        return i;
    }

    byte[] toBytes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] pool = Pool.write(strings);
        out.write(pool, 0, pool.length);
        if (resourceIds.length > 0) {
            ByteBuffer r = ByteBuffer.allocate(8 + resourceIds.length * 4).order(ByteOrder.LITTLE_ENDIAN);
            r.putShort((short) 0x0180).putShort((short) 8).putInt(r.capacity());
            for (int id : resourceIds) r.putInt(id);
            out.write(r.array(), 0, r.capacity());
        }
        for (Object o : body) {
            byte[] c = o instanceof Element ? ((Element) o).chunk : (byte[]) o;
            out.write(c, 0, c.length);
        }
        byte[] rest = out.toByteArray();
        ByteBuffer f = ByteBuffer.allocate(8 + rest.length).order(ByteOrder.LITTLE_ENDIAN);
        f.putShort((short) 0x0003).putShort((short) 8).putInt(f.capacity()).put(rest);
        return f.array();
    }

    /** Android's string pool, shared by compiled XML and resource tables. */
    static final class Pool {
        static void read(byte[] d, int p, List<String> into) throws IOException {
            ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int head = b.getShort(p + 2) & 0xffff;
            int count = b.getInt(p + 8);
            boolean utf8 = (b.getInt(p + 16) & 0x100) != 0;
            int start = p + b.getInt(p + 20);
            for (int i = 0; i < count; i++) {
                int[] span = span(b, start + b.getInt(p + head + i * 4), utf8);
                into.add(new String(d, span[0], span[1], utf8 ? "UTF-8" : "UTF-16LE"));
            }
        }

        /** Position and byte length of the characters of one string. */
        static int[] span(ByteBuffer b, int q, boolean utf8) {
            if (utf8) {
                q += (b.get(q) & 0x80) != 0 ? 2 : 1; // character count, not needed
                int n = b.get(q) & 0xff;
                q++;
                if ((n & 0x80) != 0) n = (n & 0x7f) << 8 | (b.get(q++) & 0xff);
                return new int[]{q, n};
            }
            int n = b.getShort(q) & 0xffff;
            q += 2;
            if ((n & 0x8000) != 0) {
                n = (n & 0x7fff) << 16 | (b.getShort(q) & 0xffff);
                q += 2;
            }
            return new int[]{q, n * 2};
        }

        static byte[] write(List<String> strings) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            int[] offsets = new int[strings.size()];
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = text.size();
                String s = strings.get(i);
                int n = s.length();
                if (n > 0x7fff) {
                    int hi = n >>> 16 | 0x8000;
                    text.write(hi);
                    text.write(hi >> 8);
                }
                text.write(n);
                text.write(n >> 8);
                for (int k = 0; k < n; k++) {
                    char c = s.charAt(k);
                    text.write(c);
                    text.write(c >> 8);
                }
                text.write(0);
                text.write(0);
            }
            while (text.size() % 4 != 0) text.write(0);
            int start = 28 + offsets.length * 4;
            ByteBuffer b = ByteBuffer.allocate(start + text.size()).order(ByteOrder.LITTLE_ENDIAN);
            b.putShort((short) 0x0001).putShort((short) 28).putInt(b.capacity());
            b.putInt(offsets.length).putInt(0).putInt(0).putInt(start).putInt(0);
            for (int o : offsets) b.putInt(o);
            b.put(text.toByteArray());
            return b.array();
        }
    }
}
