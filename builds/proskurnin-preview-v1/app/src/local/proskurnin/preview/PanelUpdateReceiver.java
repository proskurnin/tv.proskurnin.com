package local.proskurnin.preview;

import android.content.*;
import android.provider.Settings;

/** Package replacement alone never starts an activity or schedules a power action. */
public final class PanelUpdateReceiver extends BroadcastReceiver {
    static void signal(Context c, String action) {
        c.sendBroadcast(new Intent("local.proskurnin.panel." + action).setPackage(PanelSleep.HELPER),
                "local.proskurnin.permission.REMOTE_AI");
    }
    @Override public void onReceive(Context c, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()) && PanelSleep.enabled(c)
                && Settings.Global.getInt(c.getContentResolver(), PanelSleep.PANEL, 1) == 0)
            signal(c, "REPLACED");
    }
}
