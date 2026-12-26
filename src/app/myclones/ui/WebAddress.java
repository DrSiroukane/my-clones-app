package app.myclones.ui;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Checks an address someone typed. Plain Java, so it can be tested on a computer. */
final class WebAddress {
    private WebAddress() {
    }

    /** The full https address, or null when it isn't a usable one. */
    static String clean(String typed) {
        String s = typed.trim();
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://")) s = "https://" + s.substring(7);
        else if (!lower.startsWith("https://")) {
            if (s.contains("://")) return null;
            s = "https://" + s;
        }
        try {
            URI u = new URI(s);
            String h = u.getHost();
            if (h == null || h.indexOf('.') <= 0 || h.endsWith(".") || u.getUserInfo() != null) return null;
            return u.getRawPath() == null || u.getRawPath().length() == 0 ? s + (u.getRawQuery() == null ? "/" : "") : s;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static String host(String url) {
        String h = URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    static boolean google(String host) {
        for (String s : new String[]{"google.com", "gmail.com", "youtube.com"}) if (host.equals(s) || host.endsWith("." + s)) return true;
        return false;
    }
}
