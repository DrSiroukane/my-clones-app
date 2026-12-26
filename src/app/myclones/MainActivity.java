package app.myclones;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The grid of copies. */
public final class MainActivity extends Activity {
    private final Tiles tiles = new Tiles();
    private List<Space> list = new ArrayList<Space>();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        ((GridView) findViewById(R.id.grid)).setAdapter(tiles);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        list = Spaces.all(this);
        findViewById(R.id.empty).setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        tiles.notifyDataSetChanged();
    }

    // ---- adding ----

    /** Offers Claude and every site that already has a copy, then any other website. */
    private void add() {
        if (SpaceList.freeSlot(list) == 0) {
            say("That's the limit", "My Clones can hold " + SpaceList.MAX + " copies. Remove one to make room.");
            return;
        }
        final List<String> urls = new ArrayList<String>(), names = new ArrayList<String>();
        urls.add("https://claude.ai/");
        names.add("Claude");
        for (Space s : list) {
            String host = WebAddress.host(s.url);
            boolean known = false;
            for (String u : urls) known |= WebAddress.host(u).equals(host);
            if (known) continue;
            urls.add(s.url);
            names.add(host);
        }
        List<String> rows = new ArrayList<String>(names);
        rows.add("Another website");
        new AlertDialog.Builder(this).setTitle("Add a copy of")
                .setItems(rows.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == urls.size()) details(null, "");
                        else details(urls.get(which), names.get(which));
                    }
                }).show();
    }

    private void details(final String url, String site) {
        final EditText name = field("Name", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText address = field("Address, such as example.com", InputType.TYPE_TEXT_VARIATION_URI);
        if (url != null) name.setText(site + " " + SpaceList.nextNumber(list, WebAddress.host(url)));
        name.setSelection(name.getText().length());
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        if (url == null) fields.addView(address);
        fields.addView(name);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(url == null ? "Copy a website" : "New copy")
                .setView(padded(fields)).setPositiveButton("Add", null).setNegativeButton("Cancel", null).show();
        // Set here so that a mistake keeps the dialog open.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String to = url != null ? url : WebAddress.clean(address.getText().toString());
                if (to == null) {
                    address.setError("Enter an address like example.com");
                    return;
                }
                if (WebAddress.google(WebAddress.host(to))) {
                    address.setError("Google doesn't allow signing in to its sites this way");
                    return;
                }
                Space s = new Space();
                s.id = SpaceFolders.newId(System.currentTimeMillis());
                s.slot = SpaceList.freeSlot(list);
                s.number = SpaceList.nextNumber(list, WebAddress.host(to));
                s.url = to;
                s.name = name.getText().toString().trim();
                if (s.name.length() == 0) s.name = WebAddress.host(to);
                list.add(s);
                Spaces.save(MainActivity.this, list);
                dialog.dismiss();
                refresh();
                Spaces.open(MainActivity.this, s, null);
            }
        });
    }

    // ---- one copy ----

    private void menu(final Space s) {
        new AlertDialog.Builder(this).setTitle(s.name)
                .setItems(new String[]{"Open", "Paste a sign-in link", "Rename", "Remove"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) Spaces.open(MainActivity.this, s, null);
                        else if (which == 1) paste(s);
                        else if (which == 2) rename(s);
                        else remove(s);
                    }
                }).show();
    }

    private void paste(Space s) {
        ClipData clip = ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        String link = clip == null || clip.getItemCount() == 0 ? null : WebAddress.find(clip.getItemAt(0).coerceToText(this));
        if (link == null) {
            say("No link copied", "In the email, touch and hold the sign-in button and choose Copy link. Then try again.");
        } else {
            Spaces.open(this, s, link);
        }
    }

    private void rename(final Space s) {
        final EditText name = field("Name", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setText(s.name);
        name.setSelection(s.name.length());
        new AlertDialog.Builder(this).setTitle("Rename copy").setView(padded(name))
                .setPositiveButton("Rename", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String to = name.getText().toString().trim();
                        if (to.length() == 0) return;
                        s.name = to;
                        Spaces.save(MainActivity.this, list);
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void remove(final Space s) {
        new AlertDialog.Builder(this).setTitle("Remove " + s.name + "?")
                .setMessage("This signs it out and deletes what it stored on this phone. The online account isn't affected.")
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Spaces.remove(MainActivity.this, s);
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- small helpers ----

    private void say(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    private EditText field(String hint, int kind) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | kind);
        e.setHint(hint);
        return e;
    }

    private View padded(View v) {
        FrameLayout f = new FrameLayout(this);
        int side = (int) (20 * getResources().getDisplayMetrics().density);
        f.setPadding(side, side / 3, side, 0);
        f.addView(v);
        return f;
    }

    private final class Tiles extends BaseAdapter {
        @Override public int getCount() {
            return list.size() + 1;
        }

        @Override public Object getItem(int p) {
            return p < list.size() ? list.get(p) : null;
        }

        @Override public long getItemId(int p) {
            return p;
        }

        @Override public View getView(int p, View old, ViewGroup parent) {
            View v = old != null ? old : getLayoutInflater().inflate(R.layout.tile, parent, false);
            ImageView icon = (ImageView) v.findViewById(R.id.icon);
            TextView number = (TextView) v.findViewById(R.id.number), name = (TextView) v.findViewById(R.id.name);
            if (p == list.size()) {
                icon.setImageResource(R.drawable.plus);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                icon.setBackgroundResource(R.drawable.add_tile);
                number.setVisibility(View.GONE);
                name.setText(R.string.add);
                v.setContentDescription(getString(R.string.add));
                v.setOnLongClickListener(null);
                v.setLongClickable(false);
                v.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View x) {
                        add();
                    }
                });
                return v;
            }
            final Space s = list.get(p);
            icon.setBackground(null);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImageBitmap(Icons.draw(MainActivity.this, s, false));
            number.setVisibility(View.VISIBLE);
            number.setText(String.valueOf(s.number));
            name.setText(s.name);
            v.setContentDescription(s.name);
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) {
                    Spaces.open(MainActivity.this, s, null);
                }
            });
            v.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View x) {
                    menu(s);
                    return true;
                }
            });
            return v;
        }
    }
}
