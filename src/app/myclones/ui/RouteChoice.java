package app.myclones.ui;

import java.util.List;
import java.util.Set;

/** Works out which copy a returning link is meant for. Plain Java, so it can be tested on a computer. */
final class RouteChoice {
    private RouteChoice() {
    }

    /**
     * path holds the apps used lately, oldest first, without browsers, home screens and sign-in helpers.
     * family holds the original app and its copies. Returns null when it's better to ask.
     */
    static String decide(List<String> path, Set<String> family, String original, boolean mainThere) {
        String last = path.isEmpty() ? null : path.get(path.size() - 1);
        if (last != null && family.contains(last)) return last;
        String recent = suggest(path, family);
        if (recent != null && !recent.equals(original)) return null; // a copy was in use, then something else
        return mainThere ? original : null;
    }

    /** The member of the family used most recently, or null. */
    static String suggest(List<String> path, Set<String> family) {
        for (int i = path.size() - 1; i >= 0; i--) if (family.contains(path.get(i))) return path.get(i);
        return null;
    }
}
