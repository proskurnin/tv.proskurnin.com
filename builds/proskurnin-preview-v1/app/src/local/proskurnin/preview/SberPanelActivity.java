package local.proskurnin.preview;

import android.app.Activity;
import android.content.*;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Picture off with Android awake. Leaving this window always revokes the panel lease. */
public final class SberPanelActivity extends Activity implements ServiceConnection {
    static final String FROM_REMOTE = "local.proskurnin.preview.REMOTE_POWER";
    // Main looper only. Revoking the lease on DOWN cancels even a near-due timer.
    private static SberPanelActivity current;
    static boolean present() { return current != null; }
    static void restorePicture() { if (current != null) current.leave(null); }

    // Scope filtering to this session. Do not trap remotes without a Power mapping.
    private boolean powerOnly;
    static boolean blocks(KeyEvent key) {
        SberPanelActivity panel = current;
        return panel != null && PanelSleepPolicy.blockKey(panel.powerOnly,
                key.getKeyCode() == KeyEvent.KEYCODE_POWER, SberRemotePower.mapped(panel, key));
    }

    private boolean bound, registered, entered, started, preparing;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
        if (msg.what != 3 && (!preparing || msg.what == 0)) acknowledge(msg);
        return true;
    }));
    private Messenger helper;
    private String ticket;
    private final BroadcastReceiver prepare = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            int target = intent.getIntExtra("target", 0);
            if (preparing || !entered || !safe() || !hasWindowFocus() || now()-lastAck >= 30000
                    || !PanelSleepPolicy.transferable(start, minutes, deadline, now())) return;
            try {
                if (getPackageManager().getPackageInfo(PanelSleep.HELPER,0).versionCode < 2
                        || target <= getPackageManager().getPackageInfo(getPackageName(),0).versionCode)
                    return;
                Message msg = Message.obtain(null, 3);
                msg.replyTo = replies;
                Bundle data = msg.getData();
                data.putLong("start", start);
                data.putLong("deadline", deadline);
                data.putInt("minutes", minutes);
                data.putInt("target", target);
                preparing = true;
                main.removeCallbacksAndMessages(null);
                main.postDelayed(timeout, 8000);
                helper.send(msg);
                setResultCode(122);
            } catch (Exception e) { if (preparing) leave(null); }
        }
    };
    private volatile boolean active;
    private volatile long lastAck, deadline;
    private long start;
    private int minutes;
    private static long now() { return SystemClock.elapsedRealtime(); }
    private final Runnable timeout = () -> leave("Нет ответа от помощника панели");
    private final BroadcastReceiver exit = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (preparing || ticket != null) PanelUpdateReceiver.signal(c, "EXIT_UPDATE");
            leave(null);
        }
    };
    private final ContentObserver change = new ContentObserver(main) {
        @Override public void onChange(boolean self) { if (entered && !safe()) leave(null); }
    };
    private boolean dark() { return Settings.Global.getInt(getContentResolver(), PanelSleep.PANEL, -1) == 0; }
    private boolean interactive() { return getSystemService(PowerManager.class).isInteractive(); }
    private boolean playing() { return getSystemService(AudioManager.class).isMusicActive(); }
    private boolean safe() { return active && interactive() && dark() && PanelSleep.enabled(this) && !playing(); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean resume = getIntent().getComponent() != null && getIntent().getComponent()
                .getClassName().equals(getPackageName() + ".PanelResume");
        if (resume) ticket = getIntent().getStringExtra("ticket");
        if (saved != null || current != null || !PanelSleep.enabled(this) || !interactive()
                || (resume && (ticket == null || ticket.isEmpty()))
                || Settings.Global.getInt(getContentResolver(), PanelSleep.PANEL, -1) != (resume ? 0 : 1)) {
            finish();
            return;
        }
        powerOnly = SberRemotePower.configured(this);
        current = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView hint = new TextView(this);
        hint.setText(powerOnly ? "Сон с сетью\n\nЧтобы вернуть изображение, нажмите Power"
                : "Сон с сетью\n\nOK или «Назад» вернут изображение");
        hint.setGravity(Gravity.CENTER);
        hint.setTextSize(25);
        setContentView(hint);
        IntentFilter f = new IntentFilter("local.proskurnin.preview.WAKE_PANEL");
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(exit, f, "local.proskurnin.permission.REMOTE_AI", main);
        for (String key : new String[]{PanelSleep.PANEL, SberStandbyNetPolicy.GLOBAL_KEY})
            getContentResolver().registerContentObserver(Settings.Global.getUriFor(key), false, change);
        registerReceiver(prepare, new IntentFilter("local.proskurnin.preview.PREPARE_UPDATE"),
                "android.permission.DUMP", main);
        registered = true;
        main.postDelayed(timeout, 8000);
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (isFinishing() || !registered) return;
        if (!focus) { leave(null); return; }
        if (started) return;
        started = true;
        active = true;
        if (ticket == null && playing() && getIntent().getBooleanExtra(FROM_REMOTE, false)) {
            // PAUSE is idempotent. Never toggle a paused player back into playback.
            AudioManager audio = getSystemService(AudioManager.class);
            try {
                audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
                audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
            } catch (RuntimeException unavailable) {
                leave("Не удалось поставить видео на паузу");
                return;
            }
            long limit = now() + 2000;
            main.postDelayed(() -> awaitSilence(limit), 150);
        } else awaitSilence(0);
    }
    private void awaitSilence(long limit) {
        if (!active || !hasWindowFocus() || !interactive() || !PanelSleep.enabled(this)) {
            leave(null);
            return;
        }
        if (playing()) {
            if (now() >= limit) leave("Сначала поставьте воспроизведение на паузу");
            else main.postDelayed(() -> awaitSilence(limit), 150);
            return;
        }
        Intent i = new Intent().setClassName(PanelSleep.HELPER, PanelSleep.HELPER + ".PanelService");
        try { bound = bindService(i, this, BIND_AUTO_CREATE); }
        catch (SecurityException ignored) {}
        if (!bound) leave("Не удалось подключить помощник панели");
    }
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (!active || entered) { leave(null); return; }
        helper = new Messenger(binder);
        request();
    }
    private void request() {
        if (!active || (entered && !safe())) { leave(null); return; }
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 7000);
        Message m = Message.obtain(null, entered ? 2 : ticket == null ? 1 : 4);
        if (ticket != null) m.getData().putString("ticket", ticket);
        m.replyTo = replies;
        try { helper.send(m); } catch (RemoteException e) { leave(null); }
    }
    private void acknowledge(Message reply) {
        if (!active) return;
        main.removeCallbacks(timeout);
        if (reply.what != 1 || !safe()) { leave("Сетевое ожидание остановлено"); return; }
        lastAck = now();
        if (!entered) {
            minutes = PanelSleep.prefs(this).getInt(PanelSleep.TIMER, 0);
            if (ticket != null) {
                Bundle data = reply.getData();
                start = data.getLong("start");
                deadline = data.getLong("deadline");
                if (data.getInt("minutes", -1) != minutes
                        || !PanelSleepPolicy.resumable(start, minutes, deadline, lastAck)) {
                    leave(null);
                    return;
                }
                ticket = null;
            } else {
                start = lastAck;
                deadline = PanelSleepPolicy.deadline(start, minutes);
            }
            entered = true;
            TvPresence.panelStart(this, start, minutes);
            if (deadline != 0) main.postDelayed(this::prepareOff, deadline - lastAck);
        }
        main.postDelayed(this::request, 20000);
    }
    private boolean due() {
        return active && PanelSleep.enabled(this) && PanelSleep.prefs(this).getInt(PanelSleep.TIMER, 0) == minutes
                && PanelSleepPolicy.due(now(), deadline, lastAck, active, dark(), interactive(), playing());
    }
    private void prepareOff() {
        if (!hasWindowFocus() || !due()) { leave(null); return; }
        new Thread(() -> {
            if ("READY".equals(PowerControl.request("PING")) && due()) {
                TvPresence.panelOff();
                main.post(() -> {
                    if (!hasWindowFocus() || !due()) { leave(null); return; }
                    new Thread(() -> {
                        String result = PowerControl.request("OFF", this::due);
                        if (!"QUEUED".equals(result)) main.post(this::failed);
                    }, "panel-off").start();
                });
            } else main.post(this::failed);
        }, "panel-check").start();
    }
    private void failed() {
        if (!active) return;
        if (!safe()) { leave(null); return; }
        TvPresence.panelFailed();
        deadline = now() + 3600000L;
        main.postDelayed(this::prepareOff, 3600000L);
    }
    @Override public void onServiceDisconnected(ComponentName n) { leave(null); }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_POWER) return super.dispatchKeyEvent(e);
        // Fallback if HomeKeyService is not connected and F7 reaches the window.
        if (blocks(e)) return true;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && !e.isCanceled()) {
            if (preparing || ticket != null) PanelUpdateReceiver.signal(this, "EXIT_UPDATE");
            leave(null);
        }
        return true;
    }
    private void leave(String warning) {
        active = false;
        if (current == this) current = null;
        main.removeCallbacksAndMessages(null);
        if (registered) {
            registered = false;
            unregisterReceiver(prepare);
            unregisterReceiver(exit);
            getContentResolver().unregisterContentObserver(change);
        }
        if (bound) { bound = false; unbindService(this); }
        if (entered) {
            entered = false;
            if (preparing) TvPresence.panelUpdating();
            else { TvPresence.panelEnd(); HomeKeyService.panelAwake(); }
        }
        if (warning != null) Toast.makeText(this, warning, Toast.LENGTH_LONG).show();
        if (!isFinishing()) finish();
    }
    @Override protected void onPause() { leave(null); super.onPause(); }
    @Override protected void onDestroy() { leave(null); super.onDestroy(); }
}
