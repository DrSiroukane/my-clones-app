package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.List;

import app.myclones.R;
import app.myclones.engine.LinkHelper;

/** One-time setup that makes browser sign-ins come back to the copy that started them. */
public final class SignInActivity extends Activity {
    private String clone, original, label, app, helper, helperName;
    private int number, left;
    private final JobDialog job = new JobDialog(this, new Runnable() {
        @Override public void run() {
            fill();
        }
    });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        clone = getIntent().getStringExtra("clone");
        original = getIntent().getStringExtra("original");
        label = getIntent().getStringExtra("label");
        if (clone == null || original == null || label == null) {
            finish();
            return;
        }
        app = label;
        try {
            app = String.valueOf(getPackageManager().getApplicationInfo(original, 0).loadLabel(getPackageManager()));
        } catch (PackageManager.NameNotFoundException removed) {
            // keep the copy's name
        }
        helper = LinkHelper.nameFor(original);
        helperName = app + " links";
        setContentView(R.layout.signin);
        ((TextView) findViewById(R.id.title)).setText("Sign-in links for " + app);
        ((TextView) findViewById(R.id.why)).setText("Set this up once. After a browser sign-in, you'll come back to the copy you were using, "
                + "however many copies you have.");
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        fill();
        Cloner.get(this).attach(job);
    }

    @Override protected void onPause() {
        Cloner.get(this).detach(job);
        super.onPause();
    }

    @Override protected void onDestroy() {
        job.close();
        super.onDestroy();
    }

    private void fill() {
        ViewGroup steps = (ViewGroup) findViewById(R.id.steps);
        steps.removeAllViews();
        number = 1;
        left = 0;
        final boolean ready = Clones.installed(getPackageManager(), helper) != null;
        // After My Clones was uninstalled its key is gone, and Android won't let a new helper replace the old one.
        if (ready && LinkRecord.original(this, helper) == null) {
            step(steps, true, "Remove the old " + helperName, "It belongs to an earlier install of My Clones and no longer works. "
                    + "Remove it, then come back here to install a new one.", "the old one is still installed", "Remove",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            open(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + helper)));
                        }
                    });
            left = 4;
            summary();
            return;
        }
        step(steps, true, "Install " + helperName, "A tiny app that receives " + app + "'s links and passes them to My Clones.",
                ready ? "Done" : null, ready ? "Install again" : "Install", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Clones.Item i = new Clones.Item();
                        i.clone = helper;
                        i.original = original;
                        i.label = helperName;
                        i.helper = true;
                        Cloner.get(SignInActivity.this).add(i);
                    }
                });
        if (!ready) {
            left = 3;
            summary();
            return;
        }

        linksOff(steps, original, "the original " + app, true);
        for (Clones.Item i : Clones.all(this)) if (i.original.equals(original)) linksOff(steps, i.clone, i.label, false);

        Links.State mine = Links.read(this, helper);
        List<String> missing = Links.missing(Links.read(this, original), mine);
        step(steps, true, "Turn on links in " + helperName, mine != null && mine.addresses == 0
                        ? "Nothing to switch on here. When Android asks which app to open, choose " + helperName + " and Always."
                        : "Turn on Open supported links, then tap Supported web addresses (some phones say Add link) and turn on "
                        + (missing.isEmpty() ? "the web address. " : join(missing) + ". ")
                        + "If Android ever asks which app to open, choose " + helperName + " and Always.",
                mine == null || mine.addresses == 0 ? null : !mine.allowed ? "the main switch is off"
                        : mine.active == 0 ? "no address is on yet" : missing.isEmpty() ? "Done" : join(missing) + " is still off",
                "Open setting", settings(helper));

        summary();
        boolean watching = RouteActivity.mayWatch(this);
        step(steps, true, "Let it pick the copy for you", "Optional. With usage access, My Clones sees which app you used last and picks the right copy. "
                        + "Without it, it goes by the copy you last opened from its grid, or asks. This stays on your phone: My Clones can't use the internet.",
                watching ? "Done" : null, watching ? null : "Open setting", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                    }
                });
        if (!watching) {
            step(steps, false, "Is that switch blocked?", "Try the switch once first. Then open App info, tap the three dots at the top, "
                    + "choose Allow restricted settings, and try again.", null, "App info", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    open(details(getPackageName()));
                }
            });
        }
        step(steps, true, "Sign in", "Start the sign-in again from the beginning.", null, "Open " + label, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage(clone);
                if (i == null) return;
                startActivity(i);
                LinkRecord.opened(SignInActivity.this, clone);
            }
        });
        step(steps, false, "Did you get a sign-in link by email?", "If it opens in the wrong place, touch and hold the link, copy it, and paste it here.",
                null, "Paste link into " + label, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        paste();
                    }
                });
    }

    private static String join(List<String> names) {
        StringBuilder b = new StringBuilder();
        for (String s : names) b.append(b.length() == 0 ? "" : ", ").append(s);
        return b.toString();
    }

    /** Says at the top whether a sign-in will already come back to the right place. */
    private void summary() {
        TextView v = (TextView) findViewById(R.id.summary);
        v.setText(left == 0 ? "Ready. You can sign in now."
                : left == 1 ? "1 step left. Until it's done, sign-ins go to the original " + app + "."
                : left + " steps left. Until they're done, sign-ins go to the original " + app + ".");
        v.setTextColor(getColor(left == 0 ? R.color.accent : R.color.todo));
    }

    /** A copy only gets a step when it is actually in the way; the original always does. */
    private void linksOff(ViewGroup steps, String pkg, String name, boolean always) {
        if (Clones.installed(getPackageManager(), pkg) == null) return;
        Links.State s = Links.read(this, pkg);
        boolean on = s != null && s.takesLinks();
        if (!always && !on) return;
        step(steps, true, "Turn off links in " + name, "Turn off Open supported links, and leave it off.",
                s == null ? null : on ? "it's still on" : "Done", "Open setting", settings(pkg));
    }

    private void step(ViewGroup into, boolean numbered, String name, String text, String state, String button, View.OnClickListener action) {
        View v = getLayoutInflater().inflate(R.layout.step, into, false);
        ((TextView) v.findViewById(R.id.name)).setText(numbered ? number++ + ". " + name : name);
        ((TextView) v.findViewById(R.id.text)).setText(text);
        TextView s = (TextView) v.findViewById(R.id.state), b = (TextView) v.findViewById(R.id.button);
        s.setVisibility(state == null ? View.GONE : View.VISIBLE);
        boolean done = "Done".equals(state);
        s.setText(state == null ? "" : done ? "\u2713 Done" : "To do: " + state);
        s.setTextColor(getColor(done ? R.color.accent : R.color.todo));
        if (state != null && !done) left++;
        b.setVisibility(button == null ? View.GONE : View.VISIBLE);
        b.setText(button == null ? "" : button);
        b.setOnClickListener(action);
        into.addView(v);
    }

    private static Intent details(String pkg) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
    }

    private View.OnClickListener settings(final String pkg) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!open(new Intent("android.settings.APP_OPEN_BY_DEFAULT_SETTINGS", Uri.parse("package:" + pkg)))) open(details(pkg));
            }
        };
    }

    private boolean open(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException missing) {
            return false;
        }
    }

    private void paste() {
        ClipData clip = ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        String link = clip == null || clip.getItemCount() == 0 ? null : Links.find(clip.getItemAt(0).coerceToText(this));
        if (link == null) {
            say("No link copied", "Copy the whole sign-in link first, then try again.");
        } else if (!Links.open(this, clone, link)) {
            say("That link doesn't open here", label + " has no screen for this link. Email links often hide the real address: "
                    + "open it in the browser, then copy the address you end up on.");
        }
    }

    private void say(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }
}
