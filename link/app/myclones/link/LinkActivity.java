package app.myclones.link;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** The whole link helper: passes a link on to My Clones, which knows the copies. */
public final class LinkActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        if (in != null && in.getData() != null) {
            Intent out = new Intent("app.myclones.ROUTE", in.getData());
            out.setClassName("app.myclones", "app.myclones.ui.RouteActivity");
            out.putExtra("helper", getPackageName());
            out.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            try {
                startActivity(out);
            } catch (RuntimeException removed) {
                android.widget.Toast.makeText(this, "Install My Clones again, or remove this link helper.", android.widget.Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }
}
