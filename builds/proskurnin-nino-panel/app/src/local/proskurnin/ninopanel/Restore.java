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
    private static PanelLease current;
    private static PanelLease lease(Context c) {
        if (current == null) current = new PanelLease(c.getFilesDir());
        return current;
    }
    static boolean hold(Context c, boolean begin) {
        long now = SystemClock.elapsedRealtime();
        if (!supported() || !c.getSystemService(PowerManager.class).isInteractive()
                || panel(c) != (begin ? 1 : 0)) return false;
        PanelLease owner = lease(c);
        long next = now + 30000;
        if (begin) {
            if (owner.owned() || prefs(c).getLong("until", 0) != 0) return false;
            // Install the independent watchdog before taking ownership. No
            // synchronous SharedPreferences flush on the display transition.
            arm(c, next);
            if (!owner.begin(next)) return false;
            if (SystemClock.elapsedRealtime() - now >= 5000 || panel(c) != 1
                    || !c.getSystemService(PowerManager.class).isInteractive()
                    || c.getSystemService(android.media.AudioManager.class).isMusicActive()) return false;
            boolean ok = Settings.Global.putInt(c.getContentResolver(), KEY, 0);
            android.util.Log.i("NinoPanel", "Panel request ms=" + (SystemClock.elapsedRealtime()-now));
            return ok;
        }
        if (!owner.renew(now, next)) return false;
        arm(c, next);
        return true;
    }
    static void release(Context c) {
        PanelLease owner = lease(c);
        boolean legacy = prefs(c).getLong("until", 0) != 0;
        if (!owner.owned() && !legacy) return;
        try {
            if (panel(c) == 0) Settings.Global.putInt(c.getContentResolver(), KEY, 1);
            if (panel(c) == 1 && owner.clear()) {
                if (legacy) prefs(c).edit().remove("until").apply();
                return;
            }
        } catch (RuntimeException ignored) {}
        arm(c, SystemClock.elapsedRealtime() + 30000);
    }
    @Override public void onReceive(Context c, Intent i) {
        // A restarted process has no live owner. Its first alarm must restore
        // the picture even if the previous process died during the transition.
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())
                || lease(c).expired(SystemClock.elapsedRealtime())) release(c);
    }
}
