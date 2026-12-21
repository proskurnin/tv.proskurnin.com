package local.proskurnin.panel;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.TextView;
import java.util.UUID;

/** Foreground cover while Android replaces Home. No permission or code to power off. */
public final class UpdateActivity extends Activity {
    static final String HOME = "local.proskurnin.preview";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static UpdateSession session;
    private static String ticket;
    private static UpdateActivity window;
    private boolean leaving, focused, ready, registered;
    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if ("local.proskurnin.panel.REPLACED".equals(i.getAction())) ready = true;
            else abort(c);
        }
    };

    static boolean pending() { return session != null; }
    private static long now() { return SystemClock.elapsedRealtime(); }
    private static int version(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            if (pm.checkSignatures(HOME, c.getPackageName()) != PackageManager.SIGNATURE_MATCH) return -1;
            return pm.getPackageInfo(HOME, 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) { return -1; }
    }
    private static boolean safe(Context c) {
        return Restore.supported() && Restore.panel(c) == 0
                && c.getSystemService(PowerManager.class).isInteractive()
                && !c.getSystemService(AudioManager.class).isMusicActive()
                && Settings.Global.getInt(c.getContentResolver(), "proskurnin_standby_keep_wifi", 1) == 1;
    }
    static boolean prepare(Context c, Bundle b) {
        if (pending() || !safe(c)) return false;
        UpdateSession next = new UpdateSession(version(c), b.getInt("target"),
                b.getLong("start"), b.getInt("minutes", -1), b.getLong("deadline"), now());
        if (!next.valid(now()) || !Restore.hold(c, false)) return false;
        session = next;
        ticket = UUID.randomUUID().toString();
        Context app = c.getApplicationContext();
        // The independent Restore alarm is still armed if this process dies.
        MAIN.postDelayed(() -> { if (session == next) abort(app); }, UpdateSession.WINDOW);
        try {
            c.startActivity(new Intent(c, UpdateActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) { abort(c); return false; }
    }

    static Bundle take(Context c, String proof) {
        if (window == null || !window.leaving || !pending() || !ticket.equals(proof)
                || !safe(c) || !session.claim(version(c), now())) return null;
        Bundle b = new Bundle();
        b.putLong("start", session.start);
        b.putLong("deadline", session.deadline);
        b.putInt("minutes", session.minutes);
        clear();
        return b;
    }

    static void abort(Context c) {
        if (!pending()) return;
        session.cancel();
        clear();
        Restore.release(c);
    }
    private static void clear() {
        session = null;
        ticket = null;
        if (window != null) window.finish();
        window = null;
        MAIN.removeCallbacksAndMessages(null);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!pending() || state != null || window != null) { finish(); return; }
        window = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setText("Обновление Home · для выхода нажмите «Назад»");
        setContentView(message);
        IntentFilter filter = new IntentFilter("local.proskurnin.panel.EXIT_UPDATE");
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction("local.proskurnin.panel.REPLACED");
        registerReceiver(wake, filter, "local.proskurnin.permission.REMOTE_AI", MAIN); registered = true;
        MAIN.post(this::poll);
    }
    private void poll() {
        if (window != this || !pending()) return;
        if (!session.valid(now()) || !safe(this)) { abort(this); return; }
        if (ready && focused && !leaving && session.offer(version(this), now())) {
            leaving = true;
            try {
                startActivity(new Intent().setClassName(HOME, HOME + ".PanelResume")
                        .putExtra("ticket", ticket).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) { abort(this); return; }
            MAIN.postDelayed(() -> { if (window == this) abort(this); }, 8000);
        }
        MAIN.postDelayed(this::poll, 400);
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (window == this && focused && !focus && !leaving) abort(this);
        focused = focus;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && window == this) abort(this);
        return true;
    }
    @Override protected void onPause() {
        if (window == this && !leaving) abort(this);
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (window == this) abort(this);
        if (registered) unregisterReceiver(wake);
        super.onDestroy();
    }
}
