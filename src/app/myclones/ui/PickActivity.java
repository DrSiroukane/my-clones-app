package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.myclones.R;

/** Lists the phone's apps so one can be chosen. */
public final class PickActivity extends Activity {
    /** name is null for the row that asks for any website. */
    private static final class App {
        String name, label;
    }

    private final List<App> all = new ArrayList<App>();
    private final List<App> shown = new ArrayList<App>();
    private final LruCache<String, Drawable> icons = new LruCache<String, Drawable>(80);
    private final Rows rows = new Rows();
    private boolean loaded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.pick);
        ListView list = (ListView) findViewById(R.id.list);
        list.setAdapter(rows);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int at, long id) {
                App a = shown.get(at);
                if (a.name == null) askWeb(a);
                else ask(a);
            }
        });
        ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override public void afterTextChanged(Editable s) {
                filter();
            }
        });
        new Thread(new Runnable() {
            @Override public void run() {
                final List<App> found = load();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        all.addAll(found);
                        loaded = true;
                        findViewById(R.id.loading).setVisibility(View.GONE);
                        filter();
                    }
                });
            }
        }, "apps").start();
    }

    private List<App> load() {
        PackageManager pm = getPackageManager();
        Set<String> skip = new HashSet<String>();
        skip.add(getPackageName());
        for (Clones.Item i : Clones.all(this)) skip.add(i.clone);
        List<App> out = new ArrayList<App>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (!skip.add(r.activityInfo.packageName)) continue;
            App a = new App();
            a.name = r.activityInfo.packageName;
            a.label = String.valueOf(r.activityInfo.applicationInfo.loadLabel(pm));
            out.add(a);
        }
        final Collator order = Collator.getInstance();
        Collections.sort(out, new Comparator<App>() {
            @Override public int compare(App a, App b) {
                return order.compare(a.label, b.label);
            }
        });
        App website = new App();
        website.label = "A website";
        out.add(0, website);
        return out;
    }

    private void filter() {
        String q = ((EditText) findViewById(R.id.search)).getText().toString().trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (App a : all) if (a.label.toLowerCase(Locale.getDefault()).contains(q)) shown.add(a);
        findViewById(R.id.none).setVisibility(loaded && shown.isEmpty() ? View.VISIBLE : View.GONE);
        rows.notifyDataSetChanged();
    }

    private void ask(final App a) {
        String text = "The copy starts empty, so you sign in again. Signing in with Google often fails in copies; "
                + "use an email or phone login where you can. If a browser sign-in jumps to the original app, "
                + "touch and hold the copy and choose Sign-in help.";
        if (a.name.equals("com.whatsapp") || a.name.equals("com.whatsapp.w4b")) {
            text = "WhatsApp can suspend accounts used in changed copies of its app. "
                    + "Samsung's Dual Messenger, in Settings, is the safer way to run a second WhatsApp.";
        }
        if (a.name.equals("com.anthropic.claude")) {
            text = "Claude checks with Google Play when you sign in with email or Google, and a copy of the app doesn't pass. "
                    + "A company sign-in can still work. For a Gmail or other personal account, choose Web copy.";
        }
        final EditText field = nameField(this, a.label + " " + Clones.nextNumber(this, a.name));
        new AlertDialog.Builder(this).setTitle("Copy " + a.label).setMessage(text).setView(padded(this, field))
                .setPositiveButton("Make copy", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String s = field.getText().toString().trim();
                        done(a.name, s.length() == 0 ? a.label : s, null);
                    }
                })
                .setNeutralButton("Web copy", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        askWeb(a);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void done(String original, String label, String url) {
        setResult(RESULT_OK, new Intent().putExtra("original", original).putExtra("label", label).putExtra("url", url));
        finish();
    }

    /** A web copy: the website instead of the app, in a small app of its own. */
    private void askWeb(final App a) {
        String site = a.name == null ? null : Links.website(this, a.name);
        final EditText name = nameField(this, a.name == null ? "" : a.label + " " + Clones.nextNumber(this, a.name));
        name.setHint("Name");
        final EditText address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("Address, such as example.com");
        address.setContentDescription("Web address");
        address.setText(site == null ? "" : site);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.addView(name);
        fields.addView(address);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(a.name == null ? "Copy a website" : "Web copy of " + a.label)
                .setMessage("Opens the website full screen with its own login. You can make as many as you like. "
                        + "There are no notifications, and Google sign-in buttons don't work, so sign in with an email address.")
                .setView(padded(this, fields))
                .setPositiveButton("Make copy", null)
                .setNegativeButton("Cancel", null).show();
        // Set here so that a mistake keeps the dialog open.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String url = WebAddress.clean(address.getText().toString());
                if (url == null) {
                    address.setError("Enter an address like example.com");
                    return;
                }
                String host = WebAddress.host(url);
                if (WebAddress.google(host)) {
                    address.setError("Google doesn't allow signing in to its sites this way");
                    return;
                }
                String s = name.getText().toString().trim();
                dialog.dismiss();
                done(a.name == null ? "site:" + host : a.name, s.length() == 0 ? host : s, url);
            }
        });
    }

    static EditText nameField(Context c, String text) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(text);
        e.setSelection(text.length());
        e.setContentDescription("Name of the copy");
        return e;
    }

    static View padded(Context c, View v) {
        FrameLayout f = new FrameLayout(c);
        int side = (int) (20 * c.getResources().getDisplayMetrics().density);
        f.setPadding(side, side / 3, side, 0);
        f.addView(v);
        return f;
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() {
            return shown.size();
        }

        @Override public Object getItem(int p) {
            return shown.get(p);
        }

        @Override public long getItemId(int p) {
            return p;
        }

        @Override public View getView(int p, View old, ViewGroup parent) {
            View v = old != null ? old : getLayoutInflater().inflate(R.layout.row, parent, false);
            App a = shown.get(p);
            ((TextView) v.findViewById(R.id.name)).setText(a.label);
            ImageView icon = (ImageView) v.findViewById(R.id.icon);
            if (a.name == null) {
                icon.setImageResource(R.drawable.globe);
                return v;
            }
            Drawable d = icons.get(a.name);
            if (d == null) {
                try {
                    d = getPackageManager().getApplicationIcon(a.name);
                } catch (PackageManager.NameNotFoundException e) {
                    d = getPackageManager().getDefaultActivityIcon();
                }
                icons.put(a.name, d);
            }
            icon.setImageDrawable(d);
            return v;
        }
    }
}
