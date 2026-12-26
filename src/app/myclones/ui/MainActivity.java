package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.myclones.R;

/** The grid of copies. */
public final class MainActivity extends Activity {
    private static final int PICK = 1, ALLOW = 2;

    private final Tiles tiles = new Tiles();
    private List<Clones.Item> items = new ArrayList<Clones.Item>();
    /** Work that waits until the person has allowed this app to install apps. */
    private final List<Clones.Item> afterPermission = new ArrayList<Clones.Item>();
    private final JobDialog job = new JobDialog(this, new Runnable() {
        @Override public void run() {
            refresh();
        }
    });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        GridView grid = (GridView) findViewById(R.id.grid);
        grid.setAdapter(tiles);
        findViewById(R.id.update_all).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                List<Clones.Item> old = new ArrayList<Clones.Item>();
                for (Clones.Item i : items) if (Clones.needsUpdate(MainActivity.this, i)) old.add(i);
                start(old);
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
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

    private void refresh() {
        items = Clones.all(this);
        boolean old = false;
        for (Clones.Item i : items) old |= Clones.needsUpdate(this, i);
        findViewById(R.id.update_all).setVisibility(old ? View.VISIBLE : View.GONE);
        findViewById(R.id.empty).setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        tiles.notifyDataSetChanged();
    }

    // ---- starting work ----

    private void start(List<Clones.Item> work) {
        if (work.isEmpty()) return;
        if (!mayInstall()) {
            afterPermission.clear();
            afterPermission.addAll(work);
            new AlertDialog.Builder(this)
                    .setTitle("Let My Clones install apps")
                    .setMessage("Each copy is installed as its own app, so Android needs your permission first. "
                            + "Turn on the switch on the next screen, then come back.")
                    .setPositiveButton("Open settings", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            startActivityForResult(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                                    Uri.parse("package:" + getPackageName())), ALLOW);
                        }
                    })
                    .setNegativeButton("Not now", null)
                    .show();
            return;
        }
        for (Clones.Item i : work) Cloner.get(this).add(i);
    }

    private void start(Clones.Item one) {
        List<Clones.Item> work = new ArrayList<Clones.Item>();
        work.add(one);
        start(work);
    }

    private boolean mayInstall() {
        try {
            return (Boolean) PackageManager.class.getMethod("canRequestPackageInstalls").invoke(getPackageManager());
        } catch (Exception e) {
            return true; // the installer will ask by itself
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null) {
            Clones.Item i = new Clones.Item();
            i.original = data.getStringExtra("original");
            i.label = data.getStringExtra("label");
            i.url = data.getStringExtra("url");
            i.number = Clones.nextNumber(this, i.original);
            start(i);
        } else if (request == ALLOW && mayInstall()) {
            List<Clones.Item> work = new ArrayList<Clones.Item>(afterPermission);
            afterPermission.clear();
            start(work);
        }
    }

    // ---- one copy ----

    private void open(Clones.Item i) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(i.clone);
        if (launch == null) {
            job.message("Can't open " + i.label, "This copy was removed or turned off.");
            refresh();
            return;
        }
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            LinkRecord.opened(this, i.clone);
        } catch (ActivityNotFoundException e) {
            job.message("Can't open " + i.label, "The copy didn't answer.");
        }
    }

    private static Clones.Item changed(Clones.Item i, String label, boolean simple) {
        Clones.Item c = new Clones.Item();
        c.clone = i.clone;
        c.original = i.original;
        c.number = i.number;
        c.label = label;
        c.simple = simple;
        c.url = i.url;
        return c;
    }

    private void menu(final Clones.Item i) {
        final boolean hasApp = Clones.installed(getPackageManager(), i.original) != null, source = hasApp || i.url != null;
        final List<String> names = new ArrayList<String>();
        final List<Runnable> actions = new ArrayList<Runnable>();
        if (hasApp) {
            names.add("Sign-in help");
            actions.add(new Runnable() {
                @Override public void run() {
                    startActivity(new Intent(MainActivity.this, SignInActivity.class).putExtra("clone", i.clone)
                            .putExtra("original", i.original).putExtra("label", i.label));
                }
            });
        }
        if (source) {
            names.add(Clones.needsUpdate(this, i) ? "Update" : "Rebuild");
            actions.add(new Runnable() {
                @Override public void run() {
                    start(changed(i, i.label, i.simple));
                }
            });
            names.add("Rename");
            actions.add(new Runnable() {
                @Override public void run() {
                    rename(i);
                }
            });
            if (i.url == null) {
                names.add(i.simple ? "Use normal mode" : "Try simple mode");
                actions.add(new Runnable() {
                    @Override public void run() {
                        simple(i);
                    }
                });
            }
        }
        names.add("App info");
        actions.add(new Runnable() {
            @Override public void run() {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + i.clone)));
            }
        });
        names.add("Remove");
        actions.add(new Runnable() {
            @Override public void run() {
                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + i.clone)));
            }
        });
        new AlertDialog.Builder(this).setTitle(i.label)
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        actions.get(which).run();
                    }
                }).show();
    }

    private void rename(final Clones.Item i) {
        final EditText field = PickActivity.nameField(this, i.label);
        new AlertDialog.Builder(this).setTitle("Rename copy")
                .setMessage("The copy is rebuilt with the new name. Its login and data stay.")
                .setView(PickActivity.padded(this, field))
                .setPositiveButton("Rename", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String s = field.getText().toString().trim();
                        if (s.length() > 0 && !s.equals(i.label)) start(changed(i, s, i.simple));
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void simple(final Clones.Item i) {
        new AlertDialog.Builder(this)
                .setTitle(i.simple ? "Use normal mode?" : "Try simple mode?")
                .setMessage(i.simple ? "The copy is rebuilt the usual way. Its login and data stay."
                        : "Use this if the copy crashes. It is rebuilt without touching the app's code. Its login and data stay.")
                .setPositiveButton("Rebuild", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        start(changed(i, i.label, !i.simple));
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- tiles ----

    private final class Tiles extends BaseAdapter {
        @Override public int getCount() {
            return items.size() + 1;
        }

        @Override public Object getItem(int p) {
            return p < items.size() ? items.get(p) : null;
        }

        @Override public long getItemId(int p) {
            return p;
        }

        @Override public View getView(int p, View old, ViewGroup parent) {
            final View v = old != null ? old : getLayoutInflater().inflate(R.layout.tile, parent, false);
            ImageView icon = (ImageView) v.findViewById(R.id.icon);
            TextView number = (TextView) v.findViewById(R.id.number);
            TextView name = (TextView) v.findViewById(R.id.name);
            if (p == items.size()) {
                icon.setImageResource(R.drawable.plus);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                icon.setBackgroundResource(R.drawable.add_tile);
                number.setVisibility(View.GONE);
                name.setText(R.string.add_app);
                v.setContentDescription(getString(R.string.add_app));
                v.setOnLongClickListener(null);
                v.setLongClickable(false);
                v.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View x) {
                        startActivityForResult(new Intent(MainActivity.this, PickActivity.class), PICK);
                    }
                });
                return v;
            }
            final Clones.Item i = items.get(p);
            icon.setBackground(null);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            try {
                icon.setImageDrawable(getPackageManager().getApplicationIcon(i.clone));
            } catch (PackageManager.NameNotFoundException e) {
                icon.setImageDrawable(getPackageManager().getDefaultActivityIcon());
            }
            boolean update = Clones.needsUpdate(MainActivity.this, i);
            number.setVisibility(i.url == null ? View.VISIBLE : View.GONE); // a web copy's icon already shows its number
            number.setText(String.valueOf(i.number));
            name.setText(i.label);
            v.setContentDescription(i.label + (update ? ", update available" : ""));
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) {
                    open(i);
                }
            });
            v.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View x) {
                    menu(i);
                    return true;
                }
            });
            return v;
        }
    }
}
