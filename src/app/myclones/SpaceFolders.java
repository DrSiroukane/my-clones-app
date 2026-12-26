package app.myclones;

/** Recognizes the folders Android's web view makes for a copy, such as app_webview_c18f3a. */
final class SpaceFolders {
    /** Every id starts with this letter and continues in hexadecimal. */
    static final String PREFIX = "c";

    private SpaceFolders() {
    }

    static String newId(long now) {
        return PREFIX + Long.toHexString(now);
    }

    /** The copy a folder belongs to, or null when it isn't a copy's folder. */
    static String owner(String folder) {
        for (String start : new String[]{"app_webview_", "WebView_", "webview_"}) {
            if (folder.startsWith(start + PREFIX)) {
                String id = folder.substring(start.length());
                for (int i = 1; i < id.length(); i++) if (Character.digit(id.charAt(i), 16) < 0) return null;
                return id.length() > 6 ? id : null;
            }
        }
        return null;
    }
}
