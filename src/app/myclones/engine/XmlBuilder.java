package app.myclones.engine;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

/** Writes a small compiled manifest from scratch. */
final class XmlBuilder {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    static final class Node {
        final String name;
        final List<Attr> attrs = new ArrayList<Attr>();
        final List<Node> children = new ArrayList<Node>();

        Node(String name) {
            this.name = name;
        }

        Node child(String name) {
            Node n = new Node(name);
            children.add(n);
            return n;
        }

        Node text(int id, String attr, String value) {
            return add(id, attr, Axml.TYPE_STRING, 0, value);
        }

        Node number(int id, String attr, int value) {
            return add(id, attr, 0x10, value, null);
        }

        Node flag(int id, String attr, boolean value) {
            return add(id, attr, 0x12, value ? -1 : 0, null);
        }

        Node reference(int id, String attr, int value) {
            return add(id, attr, Axml.TYPE_REFERENCE, value, null);
        }

        Node add(int id, String attr, int type, int data, String text) {
            Attr a = new Attr();
            a.id = id;
            a.name = attr;
            a.type = type;
            a.data = data;
            a.text = text;
            attrs.add(a);
            return this;
        }
    }

    private static final class Attr {
        int id, type, data;
        String name, text;
    }

    private final List<String> strings = new ArrayList<String>();
    private final TreeMap<Integer, Integer> nameOf = new TreeMap<Integer, Integer>();
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();

    static byte[] build(Node root) {
        return new XmlBuilder().run(root);
    }

    private byte[] run(Node root) {
        // Attribute names come first and line up with the table of attribute ids.
        TreeMap<Integer, String> ids = new TreeMap<Integer, String>();
        collect(root, ids);
        for (Integer id : ids.keySet()) {
            nameOf.put(id, strings.size());
            strings.add(ids.get(id));
        }
        int uri = plain(ANDROID), prefix = plain("android");
        put(0x0100, prefix, uri);
        write(root, uri);
        put(0x0101, prefix, uri);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] pool = Axml.Pool.write(strings);
        out.write(pool, 0, pool.length);
        ByteBuffer r = le(8 + ids.size() * 4);
        r.putShort((short) 0x0180).putShort((short) 8).putInt(r.capacity());
        for (Integer id : ids.keySet()) r.putInt(id);
        out.write(r.array(), 0, r.capacity());
        out.write(body.toByteArray(), 0, body.size());
        byte[] rest = out.toByteArray();
        ByteBuffer f = le(8 + rest.length);
        f.putShort((short) 0x0003).putShort((short) 8).putInt(f.capacity()).put(rest);
        return f.array();
    }

    private static void collect(Node n, TreeMap<Integer, String> ids) {
        for (Attr a : n.attrs) if (a.id != 0) ids.put(a.id, a.name);
        for (Node c : n.children) collect(c, ids);
    }

    /** Index of a string that isn't an attribute name with an id. */
    private int plain(String s) {
        for (int i = nameOf.size(); i < strings.size(); i++) if (strings.get(i).equals(s)) return i;
        strings.add(s);
        return strings.size() - 1;
    }

    private void write(Node n, int uri) {
        List<Attr> attrs = new ArrayList<Attr>(n.attrs);
        Collections.sort(attrs, new Comparator<Attr>() { // Android expects them in id order
            @Override public int compare(Attr a, Attr b) {
                return a.id < b.id ? -1 : a.id == b.id ? 0 : 1;
            }
        });
        int name = plain(n.name);
        ByteBuffer b = le(36 + attrs.size() * 20);
        b.putShort((short) 0x0102).putShort((short) 16).putInt(b.capacity()).putInt(1).putInt(-1);
        b.putInt(-1).putInt(name).putShort((short) 20).putShort((short) 20).putShort((short) attrs.size());
        b.putShort((short) 0).putShort((short) 0).putShort((short) 0);
        for (Attr a : attrs) {
            int text = a.type == Axml.TYPE_STRING ? plain(a.text) : -1;
            b.putInt(a.id == 0 ? -1 : uri).putInt(a.id == 0 ? plain(a.name) : nameOf.get(a.id)).putInt(text);
            b.putShort((short) 8).put((byte) 0).put((byte) a.type).putInt(text >= 0 ? text : a.data);
        }
        body.write(b.array(), 0, b.capacity());
        for (Node c : n.children) write(c, uri);
        put(0x0103, -1, name);
    }

    private void put(int type, int first, int second) {
        ByteBuffer b = le(24);
        b.putShort((short) type).putShort((short) 16).putInt(24).putInt(1).putInt(-1).putInt(first).putInt(second);
        body.write(b.array(), 0, 24);
    }

    private static ByteBuffer le(int n) {
        return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
    }
}
