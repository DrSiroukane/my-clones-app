package app.myclones.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Android's installer reports here. Not exported, so no other app can send it anything. */
public final class InstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Cloner.get(context).installerSaid(intent);
    }
}
