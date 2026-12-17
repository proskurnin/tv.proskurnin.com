package local.proskurnin.cpurecovery;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class Boot extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if ((Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) ||
                Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction()))
                && LocalStats.supported() && c.getSharedPreferences("setup", 0).getBoolean("enabled", false)) {
            RecoveryJob.schedule(c);
        }
    }
}
