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
                ask(shown.get(at));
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
        final EditText field = nameField(this, a.label + " " + Clones.nextNumber(this, a.name));
        new AlertDialog.Builder(this).setTitle("Copy " + a.label).setMessage(text).setView(padded(this, field))
                .setPositiveButton("Make copy", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String s = field.getText().toString().trim();
                        setResult(RESULT_OK, new Intent().putExtra("original", a.name).putExtra("label", s.length() == 0 ? a.label : s));
                        finish();
                    }
                })
                .setNegativeButton("Cancel", null).show();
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
            Drawable d = icons.get(a.name);
            if (d == null) {
                try {
                    d = getPackageManager().getApplicationIcon(a.name);
                } catch (PackageManager.NameNotFoundException e) {
                    d = getPackageManager().getDefaultActivityIcon();
                }
                icons.put(a.name, d);
            }
            ((ImageView) v.findViewById(R.id.icon)).setImageDrawable(d);
            return v;
        }
    }
}
