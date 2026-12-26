package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/** "Open in a copy" in the share menu. Always asks which copy, so no other app can open a link there by itself. */
public final class SendLinkActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        final String link = Intent.ACTION_SEND.equals(getIntent().getAction())
                ? Links.find(getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT)) : null;
        final List<Clones.Item> items = Clones.all(this);
        if (link == null || items.isEmpty()) {
            Toast.makeText(this, link == null ? "There's no web link in that." : "You have no copies yet.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String[] names = new String[items.size()];
        for (int i = 0; i < names.length; i++) names[i] = items.get(i).label;
        new AlertDialog.Builder(this).setTitle("Open link in")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Clones.Item i = items.get(which);
                        if (!Links.open(SendLinkActivity.this, i.clone, link)) {
                            Toast.makeText(SendLinkActivity.this, i.label + " can't open this link.", Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface d) {
                        finish();
                    }
                }).show();
    }
}
