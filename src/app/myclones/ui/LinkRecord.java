package app.myclones.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;

/** Remembers which app each link helper stands for and which copy was opened last from the grid. */
final class LinkRecord {
    private LinkRecord() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("links", Context.MODE_PRIVATE);
    }

    static void made(Context c, String helper, String original) {
        prefs(c).edit().putString(helper, original).commit();
    }

    static String original(Context c, String helper) {
        return prefs(c).getString(helper, null);
    }

    static void opened(Context c, String clone) {
        prefs(c).edit().putString("last", clone).putLong("when", System.currentTimeMillis()).apply();
    }

    static String lastOpened(Context c, Set<String> family) {
        String last = prefs(c).getString("last", null);
        long age = System.currentTimeMillis() - prefs(c).getLong("when", 0);
        return last != null && family.contains(last) && age >= 0 && age < RouteActivity.RECENT ? last : null;
    }
}
