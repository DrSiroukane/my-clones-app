package app.myclones;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The list of copies as text, and the rules for adding one. No Android screens or files here. */
final class SpaceList {
    /** One entry in Slots and in the manifest for each. */
    static final int MAX = 30;

    private SpaceList() {
    }

    static List<Space> read(String text) throws JSONException {
        List<Space> out = new ArrayList<Space>();
        JSONArray a = new JSONArray(text);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Space s = new Space();
            s.id = o.getString("id");
            s.slot = o.getInt("slot");
            s.number = o.getInt("number");
            s.name = o.getString("name");
            s.url = o.getString("url");
            out.add(s);
        }
        return out;
    }

    static String write(List<Space> list) throws JSONException {
        JSONArray a = new JSONArray();
        for (Space s : list) {
            a.put(new JSONObject().put("id", s.id).put("slot", s.slot).put("number", s.number).put("name", s.name).put("url", s.url));
        }
        return a.toString();
    }

    /** The lowest free slot, or 0 when all are taken. */
    static int freeSlot(List<Space> list) {
        for (int slot = 1; slot <= MAX; slot++) {
            boolean used = false;
            for (Space s : list) used |= s.slot == slot;
            if (!used) return slot;
        }
        return 0;
    }

    static int nextNumber(List<Space> list, String host) {
        for (int n = 1; ; n++) {
            boolean used = false;
            for (Space s : list) used |= s.number == n && WebAddress.host(s.url).equals(host);
            if (!used) return n;
        }
    }
}
