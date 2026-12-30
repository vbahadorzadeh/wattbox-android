package app.wattbox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores the always-on connection after a restart or an app update. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) StationService.startIfWanted(c);
    }
}
