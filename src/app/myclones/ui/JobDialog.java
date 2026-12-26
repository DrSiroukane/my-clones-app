package app.myclones.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ProgressBar;
import android.widget.TextView;

import app.myclones.R;

/** Shows running work on top of a screen. */
final class JobDialog implements Cloner.Screen {
    private final Activity activity;
    private final Runnable changed;
    private AlertDialog dialog;
    private TextView step;
    private ProgressBar bar;

    /** changed runs when work ends, so the screen can refresh. */
    JobDialog(Activity activity, Runnable changed) {
        this.activity = activity;
        this.changed = changed;
    }

    void close() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    @Override public void show(String what, int percent) {
        if (activity.isFinishing()) return;
        if (what == null) {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (dialog != null) {
                close();
                changed.run();
            }
            return;
        }
        if (dialog == null) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            View v = activity.getLayoutInflater().inflate(R.layout.progress, null);
            step = (TextView) v.findViewById(R.id.step);
            bar = (ProgressBar) v.findViewById(R.id.bar);
            dialog = new AlertDialog.Builder(activity).setView(v).setCancelable(false)
                    .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            dialog = null;
                            Cloner.get(activity).cancelWaiting();
                            changed.run();
                        }
                    }).create();
            dialog.show();
        }
        step.setText(what);
        bar.setIndeterminate(percent >= 100);
        bar.setProgress(percent);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setVisibility(percent >= 100 ? View.VISIBLE : View.INVISIBLE);
    }

    @Override public void message(String title, String text) {
        if (activity.isFinishing()) return;
        new AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    @Override public void confirm(Intent systemDialog) {
        activity.startActivity(systemDialog);
    }
}
