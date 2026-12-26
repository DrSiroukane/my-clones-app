package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.myclones.engine.LinkHelper;

/** Receives a link from a link helper and decides which copy it belongs to. */
public final class RouteActivity extends Activity {
    /** How long after using a copy a returning link is still likely to be meant for it. */
    static final long RECENT = 15 * 60 * 1000;

    /** Screens that appear in the middle of a sign-in without being a place the person chose to go. */
    private static final Set<String> IN_BETWEEN = new HashSet<String>(Arrays.asList("android", "com.android.systemui",
            "com.android.intentresolver", "com.google.android.gms", "com.android.credentialmanager",
            "com.google.android.webview", "com.samsung.android.samsungpass", "com.samsung.android.samsungpassautofill",
            "com.azure.authenticator", "com.google.android.apps.authenticator2", "com.okta.android.auth",
            "com.duosecurity.duomobile", "com.authy.authy"));

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri link = getIntent().getData();
        String helper = getIntent().getStringExtra("helper");
        String scheme = link == null ? null : link.getScheme();
        if (helper == null || scheme == null || scheme.equalsIgnoreCase("file") || scheme.equalsIgnoreCase("content")
                || scheme.equalsIgnoreCase("javascript") || scheme.equalsIgnoreCase("data")) {
            finish();
            return;
        }
        List<Clones.Item> copies = new ArrayList<Clones.Item>();
        String original = null;
        for (Clones.Item i : Clones.all(this)) {
            if (!LinkHelper.nameFor(i.original).equals(helper)) continue;
            copies.add(i);
            original = i.original;
        }
        if (original == null) original = LinkRecord.original(this, helper); // all copies were removed
        if (original == null) {
            browse(link);
            finish();
            return;
        }
        boolean mainThere = Clones.installed(getPackageManager(), original) != null;
        if (copies.isEmpty() && mainThere) {
            send(original, null, link);
            return;
        }

        Set<String> family = new HashSet<String>();
        if (mainThere) family.add(original);
        for (Clones.Item i : copies) family.add(i.clone);

        String target, likely = null;
        if (mayWatch(this)) {
            List<String> path = recentApps();
            target = RouteChoice.decide(path, family, original, mainThere);
            likely = RouteChoice.suggest(path, family);
        } else {
            // Without usage access, a copy opened from the grid a moment ago is the best clue.
            target = LinkRecord.lastOpened(this, family);
        }
        if (target != null) send(target, nameOf(target, copies), link);
        else ask(original, mainThere, copies, likely, link);
    }

    static boolean mayWatch(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private List<String> recentApps() {
        Set<String> skip = new HashSet<String>(IN_BETWEEN);
        skip.addAll(browsers());
        skip.add(getPackageName());
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo r : getPackageManager().queryIntentActivities(home, 0)) {
            if (!r.activityInfo.packageName.equals("com.android.settings")) skip.add(r.activityInfo.packageName);
        }
        List<String> path = new ArrayList<String>();
        long now = System.currentTimeMillis();
        UsageEvents events = ((UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE)).queryEvents(now - RECENT, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
            String p = e.getPackageName();
            if (p == null || skip.contains(p) || p.startsWith("app.myclones.links.")) continue;
            if (path.isEmpty() || !path.get(path.size() - 1).equals(p)) path.add(p);
        }
        return path;
    }

    private Set<String> browsers() {
        Set<String> out = new HashSet<String>();
        Intent any = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
        for (ResolveInfo r : getPackageManager().queryIntentActivities(any, 0x00020000 /* MATCH_ALL */)) out.add(r.activityInfo.packageName);
        return out;
    }

    private static String nameOf(String app, List<Clones.Item> copies) {
        for (Clones.Item i : copies) if (i.clone.equals(app)) return i.label;
        return null;
    }

    private void send(String app, String name, Uri link) {
        if (Links.open(this, app, link.toString())) {
            if (name != null) Toast.makeText(this, "Opened in " + name, Toast.LENGTH_SHORT).show();
        } else {
            browse(link);
        }
        finish();
    }

    /** Opens the link in a real browser, by name, so it can't come straight back here. */
    private void browse(Uri link) {
        String scheme = link.getScheme();
        Intent i = new Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
            Intent any = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"));
            ResolveInfo standard = getPackageManager().resolveActivity(any, PackageManager.MATCH_DEFAULT_ONLY);
            Set<String> all = browsers();
            String browser = standard != null && all.contains(standard.activityInfo.packageName) ? standard.activityInfo.packageName
                    : all.isEmpty() ? null : all.iterator().next();
            if (browser != null) {
                try {
                    startActivity(i.setPackage(browser));
                    return;
                } catch (RuntimeException e) {
                    android.util.Log.w("MyClones", "browser", e);
                }
            }
        }
        Toast.makeText(this, "No app could open that link.", Toast.LENGTH_LONG).show();
    }

    private void ask(String original, boolean mainThere, List<Clones.Item> copies, String likely, final Uri link) {
        final List<String> apps = new ArrayList<String>(), names = new ArrayList<String>();
        if (mainThere) {
            String label = "Original app";
            try {
                ApplicationInfo a = getPackageManager().getApplicationInfo(original, 0);
                label = a.loadLabel(getPackageManager()) + " (original)";
            } catch (PackageManager.NameNotFoundException removed) {
                // the general name will do
            }
            apps.add(original);
            names.add(label);
        }
        for (Clones.Item i : copies) {
            int at = i.clone.equals(likely) ? 0 : apps.size(); // the best guess goes first
            apps.add(at, i.clone);
            names.add(at, i.label);
        }
        new AlertDialog.Builder(this).setTitle("Open link in")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        send(apps.get(which), null, link);
                    }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface d) {
                        finish();
                    }
                }).show();
    }
}
