package app.myclones;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/** "Open in a copy" in the share menu. It always asks which copy, so no other app can open a link in one by itself. */
public final class SendLinkActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        final String link = Intent.ACTION_SEND.equals(getIntent().getAction())
                ? WebAddress.find(getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT)) : null;
        final List<Space> list = Spaces.all(this);
        if (link == null || list.isEmpty()) {
            Toast.makeText(this, link == null ? "There's no web link in that." : "You have no copies yet.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        new AlertDialog.Builder(this).setTitle("Open link in")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Spaces.open(SendLinkActivity.this, list.get(which), link);
                    }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface d) {
                        finish();
                    }
                }).show();
    }
}
