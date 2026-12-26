package app.myclones.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import app.myclones.engine.WebCopy;

/** The list of copies made on this phone. */
final class Clones {
    static final class Item {
        String clone, original, label;
        int number;
        boolean simple;
        /** Address of a web copy; null for a copy of an app. */
        String url;
        /** Not a copy but a link helper being installed; never saved in the list. */
        boolean helper;

        JSONObject json() throws JSONException {
            return new JSONObject().put("clone", clone).put("original", original).put("label", label)
                    .put("number", number).put("simple", simple).putOpt("url", url);
        }

        static Item from(JSONObject o) throws JSONException {
            Item i = new Item();
            i.clone = o.getString("clone");
            i.original = o.getString("original");
            i.label = o.getString("label");
            i.number = o.getInt("number");
            i.simple = o.optBoolean("simple");
            i.url = o.has("url") ? o.getString("url") : null;
            return i;
        }
    }

    private Clones() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("clones", Context.MODE_PRIVATE);
    }

    /** Copies that are really installed. One that was being installed when the app closed is picked up too. */
    static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<Item>();
        PackageManager pm = c.getPackageManager();
        for (Item i : read(c, "items")) if (installed(pm, i.clone) != null) out.add(i);
        for (Item p : read(c, "pending")) {
            if (installed(pm, p.clone) == null) continue;
            boolean known = false;
            for (Item i : out) known |= i.clone.equals(p.clone);
            if (!known) out.add(p);
        }
        return out;
    }

    static synchronized void starting(Context c, Item item) {
        write(c, "items", all(c)); // keep a copy whose success message never reached us
        List<Item> one = new ArrayList<Item>();
        one.add(item);
        write(c, "pending", one);
    }

    static synchronized void finished(Context c, Item item) {
        List<Item> items = read(c, "items");
        boolean replaced = false;
        for (int k = 0; k < items.size(); k++) {
            if (items.get(k).clone.equals(item.clone)) {
                items.set(k, item);
                replaced = true;
            }
        }
        if (!replaced) items.add(item);
        // Forget copies that were uninstalled in the meantime.
        List<Item> kept = new ArrayList<Item>();
        for (Item i : items) if (i.clone.equals(item.clone) || installed(c.getPackageManager(), i.clone) != null) kept.add(i);
        write(c, "items", kept);
        write(c, "pending", new ArrayList<Item>());
    }

    static int nextNumber(Context c, String original) {
        int n = 2;
        boolean taken = true;
        List<Item> items = all(c);
        while (taken) {
            taken = false;
            for (Item i : items) if (i.original.equals(original) && i.number == n) taken = true;
            if (taken) n++;
        }
        return n;
    }

    static boolean needsUpdate(Context c, Item i) {
        if (i.url != null) {
            PackageInfo web = installed(c.getPackageManager(), i.clone);
            return web != null && web.versionCode < WebCopy.VERSION;
        }
        PackageInfo copy = installed(c.getPackageManager(), i.clone), source = installed(c.getPackageManager(), i.original);
        return copy != null && source != null && source.versionCode > copy.versionCode;
    }

    static PackageInfo installed(PackageManager pm, String name) {
        try {
            return pm.getPackageInfo(name, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static List<Item> read(Context c, String key) {
        List<Item> out = new ArrayList<Item>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Item.from(a.getJSONObject(i)));
        } catch (JSONException damaged) {
            return out;
        }
        return out;
    }

    private static void write(Context c, String key, List<Item> items) {
        JSONArray a = new JSONArray();
        try {
            for (Item i : items) a.put(i.json());
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        prefs(c).edit().putString(key, a.toString()).commit();
    }
}
