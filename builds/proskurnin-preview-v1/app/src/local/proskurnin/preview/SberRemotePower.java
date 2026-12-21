package local.proskurnin.preview;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.widget.Toast;

/** Opt-in adapter for a verified remote layout. Never handles Android KEYCODE_POWER. */
final class SberRemotePower {
    private static final String SOURCE = "proskurnin_power_source";
    private final HomeKeyService service;
    private final SberPowerGesture gesture = new SberPowerGesture();
    private final Handler timer = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private long suppressUntil;

    private void cancelTimer() {
        if (pending != null) timer.removeCallbacks(pending);
        pending = null;
    }

    // Accessibility may deliver only DOWN and UP for this remote.
    private void arm(int id, long down) {
        cancelTimer();
        pending = () -> {
            pending = null;
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || !matches(service, device)
                    || !service.getSystemService(PowerManager.class).isInteractive()) {
                reset();
                return;
            }
            apply(gesture.hold(id, down, SystemClock.uptimeMillis()));
        };
        timer.postAtTime(pending, down + SberPowerGesture.HOLD_MS);
    }
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            reset();
            // Ignore the release and repeats of the button that woke Android from STR.
            suppressUntil = SystemClock.uptimeMillis() + 1500;
        }
    };

    SberRemotePower(HomeKeyService service) {
        this.service = service;
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        service.registerReceiver(screen, filter);
    }

    static boolean configured(Context context) {
        String source = Settings.Global.getString(context.getContentResolver(), SOURCE);
        return "bluetooth".equals(source) || "infrared".equals(source);
    }

    static boolean mapped(Context context, KeyEvent key) {
        if (key.getKeyCode() != KeyEvent.KEYCODE_F7 || key.getScanCode() != 116
                || !PanelSleep.supported(context)) return false;
        return matches(context, key.getDevice());
    }

    private static boolean matches(Context context, InputDevice device) {
        if (device == null || device.isVirtual()) return false;
        String source = Settings.Global.getString(context.getContentResolver(), SOURCE);
        return SberPowerGesture.source(source, device.getName(), device.getVendorId(),
                device.getProductId(), 116);
    }

    boolean handle(KeyEvent key) {
        if (!mapped(service, key)) return false;
        if (!service.getSystemService(PowerManager.class).isInteractive()
                || key.getDownTime() < suppressUntil || key.isCanceled()
                || SystemClock.uptimeMillis() - key.getEventTime() > 1500) {
            reset();
            return true;
        }
        int action = key.getAction();
        int id = key.getDeviceId();
        long down = key.getDownTime();
        SberPowerGesture.Action result;
        if (action == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) {
            boolean dark = Settings.Global.getInt(service.getContentResolver(), PanelSleep.PANEL, 1) == 0;
            result = gesture.down(id, down, SberPanelActivity.present() || dark);
            arm(id, down);
        } else if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) {
            result = gesture.finish(id, down, key.getEventTime(), action == KeyEvent.ACTION_UP,
                    key.isCanceled(), action == KeyEvent.ACTION_UP && PanelSleep.enabled(service));
            if (!gesture.waiting()) cancelTimer();
        } else return true;
        apply(result);
        return true;
    }

    private void apply(SberPowerGesture.Action result) {
        try {
            switch (result) {
                case WAKE:
                    PanelUpdateReceiver.signal(service, "EXIT_UPDATE");
                    SberPanelActivity.restorePicture();
                    break;
                case STANDBY:
                    if (SberPanelActivity.present()) SberPanelActivity.restorePicture();
                    else service.startActivity(new Intent(service, SberPanelActivity.class)
                            .putExtra(SberPanelActivity.FROM_REMOTE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    break;
                case SYSTEM_SLEEP:
                    // A missing panel helper is not consent to put a watching TV to sleep.
                    if (PanelSleep.prefs(service).getBoolean(PanelSleep.KEEP, true)
                            && Settings.Global.getInt(service.getContentResolver(),
                                    SberStandbyNetPolicy.GLOBAL_KEY, 1) == 1) {
                        failed();
                        break;
                    }
                    if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN))
                        failed();
                    break;
                case MENU:
                    // Reuse the existing SystemUI -> VoiceKeyService menu preference.
                    if (!PowerMenuActivity.visible &&
                            !service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG))
                        failed();
                    break;
                default: break;
            }
        } catch (RuntimeException unavailable) {
            reset();
            failed();
        }
    }
    private void failed() {
        Toast.makeText(service, "Действие питания недоступно", Toast.LENGTH_SHORT).show();
    }
    void reset() { cancelTimer(); gesture.clear(); }
    void close() { reset(); service.unregisterReceiver(screen); }
}
