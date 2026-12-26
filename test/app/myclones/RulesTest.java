package app.myclones;

import java.util.ArrayList;
import java.util.List;

/** Checks the rules that don't need a phone. Run with the app's classes and org.json on the class path. */
public class RulesTest {
    private static int bad;

    private static void is(String what, Object got, Object want) {
        if (got == null ? want == null : got.equals(want)) return;
        bad++;
        System.out.println("BAD " + what + ": got " + got + ", want " + want);
    }

    private static Space space(String id, int slot, int number, String url) {
        Space s = new Space();
        s.id = id; s.slot = slot; s.number = number; s.name = "N\u00e9 \"" + id + "\" \u0643\u0644\u0648\u062f"; s.url = url;
        return s;
    }

    public static void main(String[] a) throws Exception {
        is("plain", WebAddress.clean("claude.ai"), "https://claude.ai/");
        is("spaces", WebAddress.clean(" https://claude.ai/new "), "https://claude.ai/new");
        is("http", WebAddress.clean("http://example.com"), "https://example.com/");
        for (String s : new String[]{"", "claude", "file:///etc/x", "javascript://a.b/x", "intent://a.b", "a b.com", "https://user:pw@evil.com/", "https://.com"})
            is(s, WebAddress.clean(s), null);

        is("host", WebAddress.host("https://www.Example.com:443/x?y=https://claude.ai"), "example.com");
        is("host trick 1", WebAddress.host("https://claude.ai@evil.com/"), "evil.com");
        is("host trick 2", WebAddress.host("https://evil.com\\@claude.ai/"), "evil.com");
        is("host trick 3", WebAddress.host("https://evil.com#claude.ai"), "evil.com");
        is("no host", WebAddress.host("about:blank"), "");
        is("within", WebAddress.within("https://claude.ai/login", "claude.ai"), true);
        is("within sub", WebAddress.within("https://api.claude.ai/", "claude.ai"), true);
        is("within other", WebAddress.within("https://notclaude.ai/", "claude.ai"), false);
        is("within none", WebAddress.within("about:blank", ""), false);

        is("find", WebAddress.find("Sign in: https://claude.ai/magic-link#abc:def== now"), "https://claude.ai/magic-link#abc:def==");
        is("find none", WebAddress.find("http://claude.ai"), null);
        is("find null", WebAddress.find(null), null);

        is("google oauth", WebAddress.googleButton("https://accounts.google.com/o/oauth2/v2/auth?x"), true);
        is("google gsi", WebAddress.googleButton("https://accounts.google.com/gsi/select?x"), true);
        is("google company", WebAddress.googleButton("https://accounts.google.com/o/saml2/idp?idpid=1"), false);
        is("not google", WebAddress.googleButton("https://evil.com/o/oauth2"), false);
        is("google root", WebAddress.googleButton("https://accounts.google.com"), false);
        is("google site", WebAddress.google("mail.google.com"), true);
        is("not google site", WebAddress.google("notgoogle.com"), false);

        List<Space> list = new ArrayList<Space>();
        is("first slot", SpaceList.freeSlot(list), 1);
        is("first number", SpaceList.nextNumber(list, "claude.ai"), 1);
        list.add(space("c1", 1, 1, "https://claude.ai/"));
        list.add(space("c3", 3, 2, "https://www.claude.ai/new"));
        list.add(space("c4", 2, 1, "https://example.com/"));
        is("next slot", SpaceList.freeSlot(list), 4);
        is("next number", SpaceList.nextNumber(list, "claude.ai"), 3);
        list.remove(0);
        is("gap slot", SpaceList.freeSlot(list), 1);
        is("gap number", SpaceList.nextNumber(list, "claude.ai"), 1);
        List<Space> back = SpaceList.read(SpaceList.write(list));
        is("count", back.size(), 2);
        is("id", back.get(0).id, "c3"); is("slot", back.get(0).slot, 3); is("number", back.get(0).number, 2);
        is("name", back.get(0).name, list.get(0).name); is("url", back.get(0).url, "https://www.claude.ai/new");
        list.clear();
        for (int i = 1; i <= SpaceList.MAX; i++) list.add(space("c" + i, i, i, "https://claude.ai/"));
        is("full", SpaceList.freeSlot(list), 0);
        for (int i = 1; i <= SpaceList.MAX; i++) {
            Class<?> k = Class.forName("app.myclones.Slots$S" + i, false, RulesTest.class.getClassLoader());
            is("slot class " + i, k.getName().substring(k.getName().lastIndexOf("$S") + 2), String.valueOf(i));
        }

        String id = SpaceFolders.newId(1798308504171L);
        is("own folder", SpaceFolders.owner("app_webview_" + id), id);
        is("own cache", SpaceFolders.owner("WebView_" + id), id);
        for (String s : new String[]{"files", "cache", "shared_prefs", "app_webview", "app_webview_", "app_webview_custom", "code_cache", "databases", "WebView", "app_webview_c1"})
            is("not a copy: " + s, SpaceFolders.owner(s), null);
        System.out.println(bad == 0 ? "ALL RULES OK" : "FAILED " + bad);
    }
}
