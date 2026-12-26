package app.myclones;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rules for web addresses. Plain Java, so they can be tested on a computer. */
final class WebAddress {
    private static final Pattern LINK = Pattern.compile("https://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

    private WebAddress() {
    }

    /** The full https address for something typed, or null when it isn't a usable one. */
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

    /** Host without "www.", or "" when there is none. */
    static String host(String url) {
        int from = url.indexOf("://");
        if (from < 0) return "";
        String h = url.substring(from + 3);
        for (int i = 0; i < h.length(); i++) {
            if ("/?#\\".indexOf(h.charAt(i)) >= 0) {
                h = h.substring(0, i);
                break;
            }
        }
        h = h.substring(h.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        int port = h.indexOf(':');
        if (port >= 0) h = h.substring(0, port);
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    /** Is this page part of the site, counting its subdomains? */
    static boolean within(String url, String site) {
        String h = host(url);
        return site.length() > 0 && (h.equals(site) || h.endsWith("." + site));
    }

    /** The first https link in some text, or null. */
    static String find(CharSequence text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? m.group() : null;
    }

    /** Google's "sign in with Google" pages, which refuse to work inside another app. */
    static boolean googleButton(String url) {
        String path = url.substring(Math.min(url.length(), url.indexOf("://") + 3));
        path = path.indexOf('/') < 0 ? "/" : path.substring(path.indexOf('/'));
        return host(url).equals("accounts.google.com") && (path.startsWith("/o/oauth2") || path.startsWith("/gsi/")
                || path.startsWith("/signin/oauth"));
    }

    static boolean google(String host) {
        for (String s : new String[]{"google.com", "gmail.com", "youtube.com"}) if (host.equals(s) || host.endsWith("." + s)) return true;
        return false;
    }
}
