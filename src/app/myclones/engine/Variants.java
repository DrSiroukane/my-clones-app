package app.myclones.engine;

import java.util.Iterator;
import java.util.NoSuchElementException;

/** Names of the same length as the original that differ only in the last one to three characters. */
final class Variants implements Iterable<String> {
    private static final String LETTERS = "zyxwvutsrqponmlkjihgfedcbaZYXWVUTSRQPONMLKJIHGFEDCBA";
    private static final String ALL = LETTERS + "9876543210";

    private final String original;
    private final boolean packageName;

    Variants(String original, boolean packageName) {
        this.original = original;
        this.packageName = packageName;
    }

    @Override public Iterator<String> iterator() {
        return new Iterator<String>() {
            private int width = 1;
            private long n;
            private String next = advance();

            private String advance() {
                while (width <= 3 && width < original.length()) {
                    long size = 1;
                    for (int i = 0; i < width; i++) size *= ALL.length();
                    while (n < size) {
                        String s = make(n++);
                        if (s != null) return s;
                    }
                    n = 0;
                    width++;
                }
                return null;
            }

            private String make(long k) {
                char[] c = original.toCharArray();
                int first = c.length - width;
                for (int i = c.length - 1; i >= first; i--) {
                    if (c[i] == '.' || c[i] == '/') return null; // never touch the structure of the name
                    // Start near the original letter so the result still looks like it.
                    int base = Math.max(0, ALL.indexOf(original.charAt(i)));
                    c[i] = ALL.charAt((int) ((base + (width == 1 ? 1 : 0) + k % ALL.length()) % ALL.length()));
                    k /= ALL.length();
                    boolean starts = i == 0 || original.charAt(i - 1) == '.';
                    if (packageName && starts && LETTERS.indexOf(c[i]) < 0) return null;
                }
                if (c[first] == original.charAt(first)) return null; // a narrower width covers this one
                return new String(c);
            }

            @Override public boolean hasNext() {
                return next != null;
            }

            @Override public String next() {
                if (next == null) throw new NoSuchElementException();
                String s = next;
                next = advance();
                return s;
            }

            @Override public void remove() {
                throw new UnsupportedOperationException();
            }
        };
    }
}
