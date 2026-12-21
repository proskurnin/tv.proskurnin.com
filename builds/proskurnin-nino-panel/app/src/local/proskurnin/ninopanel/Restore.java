package local.proskurnin.ninopanel;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.*;
import android.os.*;
import android.provider.Settings;

/** All calls serialized on the helper main looper. An unowned panel is never touched. */
public final class Restore extends BroadcastReceiver {
    private static final String KEY = "power_picture_off";
    static boolean supported() {
        return "MiTV-MSSP1".equals(Build.MODEL) && "nino".equals(Build.DEVICE)
                && "5925".equals(Build.VERSION.INCREMENTAL);
    }
    static int panel(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), KEY, -1);
    }
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("panel", 0);
    }
    static void arm(Context c, long deadline) {
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(c, Restore.class),
                PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(AlarmManager.class).setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                deadline, alarm);
    }
    static boolean hold(Context c, boolean begin) {
        long now = SystemClock.elapsedRealtime();
        long until = prefs(c).getLong("until", 0);
        if (!supported() || !c.getSystemService(PowerManager.class).isInteractive()
                || (begin ? until != 0 || panel(c) != 1 : until <= now || panel(c) != 0)) return false;
        long next = now + 30000;
        arm(c, next);
        if (!prefs(c).edit().putLong("until", next).commit()) return false;
        return !begin || Settings.Global.putInt(c.getContentResolver(), KEY, 0);
    }
    static void release(Context c) {
        if (prefs(c).getLong("until", 0) == 0) return;
        try {
            if (panel(c) == 0) Settings.Global.putInt(c.getContentResolver(), KEY, 1);
            if (panel(c) == 1) {
                prefs(c).edit().remove("until").commit();
                return;
            }
        } catch (RuntimeException ignored) {}
        arm(c, SystemClock.elapsedRealtime() + 30000);
    }
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())
                || SystemClock.elapsedRealtime() >= prefs(c).getLong("until", 0)) release(c);
    }
}
