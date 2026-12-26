package app.myclones.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.myclones.engine.WebCopy;

/** Which app opens which web link, and a way to hand one link to one copy. */
final class Links {
    /** What Android reports about one app's web links; null from read() means it couldn't be read. */
    static final class State {
        boolean allowed;   // the "Open supported links" switch
        int addresses;     // web addresses the app knows
        int active;        // addresses that open in the app right now
        final Map<String, Integer> hosts = new TreeMap<String, Integer>(); // 0 none, 1 chosen by the person, 2 verified by the website

        boolean takesLinks() {
            return allowed && active > 0;
        }
    }

    private static final Pattern WEB = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

    private Links() {
    }

    static State read(Context c, String app) {
        if (Build.VERSION.SDK_INT < 31) return null;
        try { // public since Android 12
            Class<?> type = Class.forName("android.content.pm.verify.domain.DomainVerificationManager");
            Object manager = Context.class.getMethod("getSystemService", Class.class).invoke(c, type);
            Object user = type.getMethod("getDomainVerificationUserState", String.class).invoke(manager, app);
            State s = new State();
            if (user == null) return s;
            s.allowed = (Boolean) user.getClass().getMethod("isLinkHandlingAllowed").invoke(user);
            Map<?, ?> hosts = (Map<?, ?>) user.getClass().getMethod("getHostToStateMap").invoke(user);
            for (Map.Entry<?, ?> e : hosts.entrySet()) {
                s.hosts.put((String) e.getKey(), (Integer) e.getValue());
                s.addresses++;
                if ((Integer) e.getValue() != 0) s.active++;
            }
            return s;
        } catch (Exception e) {
            Log.i("MyClones", "link state not available", e);
            return null;
        }
    }

    /** Addresses the original app's website vouches for but the link helper doesn't open yet. */
    static List<String> missing(State original, State helper) {
        List<String> out = new ArrayList<String>();
        if (original == null || helper == null) return out;
        for (Map.Entry<String, Integer> e : original.hosts.entrySet()) {
            Integer mine = helper.hosts.get(e.getKey());
            if (e.getValue() == 2 && mine != null && mine == 0) out.add(e.getKey());
        }
        return out;
    }

    /** The website that belongs to an app, going by its links; null when unknown. */
    static String website(Context c, String app) {
        State s = read(c, app);
        String best = null;
        int score = -1;
        if (s != null) for (Map.Entry<String, Integer> e : s.hosts.entrySet()) {
            String h = e.getKey();
            if (h.startsWith("*") || h.indexOf('.') < 0) continue;
            int points = e.getValue() * 1000 + 200 - Math.min(200, h.length()); // verified first, then the shortest
            if (points > score) {
                score = points;
                best = h;
            }
        }
        return best;
    }

    static String find(CharSequence text) {
        if (text == null) return null;
        Matcher m = WEB.matcher(text);
        return m.find() ? m.group() : null;
    }

    /** Opens a link in exactly this copy. False when the copy has no screen for it. */
    static boolean open(Context c, String clone, String link) {
        if (clone.startsWith(WebCopy.PREFIX)) {
            if (!link.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) return false;
            Intent web = new Intent("app.myclones.web.OPEN", Uri.parse(link)).setClassName(clone, "app.myclones.web.WebActivity");
            try {
                c.startActivity(web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                Log.w("MyClones", "web copy", e);
                return false;
            }
        }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(clone);
        List<ResolveInfo> found = c.getPackageManager().queryIntentActivities(i, 0x00020000 /* MATCH_ALL */);
        for (ResolveInfo r : found) {
            if (!r.activityInfo.exported) continue;
            i.setClassName(clone, r.activityInfo.name);
            try {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                Log.w("MyClones", "link", e);
            }
        }
        return false;
    }
}
