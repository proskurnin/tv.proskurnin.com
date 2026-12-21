package local.proskurnin.preview;

import android.app.Activity;
import android.database.ContentObserver;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.TextView;

/** Visible only during a supervised Sber diagnostic. No settings write privilege.
 * The bounded shell-side trial restores the panel even if this process dies. */
public final class SberPanelTrialActivity extends Activity {
    private static final String SETTING = "power_picture_off";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable done = this::finish;
    private boolean registered, dark;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { updatePanel(); }
    };

    private int panel() {
        return Settings.Global.getInt(getContentResolver(), SETTING, -1);
    }

    private void updatePanel() {
        int value = panel();
        if (value == 0) dark = true;
        else if (dark || value != 1) finish();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null || !SberWakePolicy.supported(UniversalProfile.enabled(this),
                Build.MODEL, Build.DEVICE) || !getSystemService(PowerManager.class).isInteractive()
                || panel() != 1) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setBackgroundColor(0xff142434);
        message.setTextColor(Color.WHITE);
        message.setTextSize(25);
        message.setText("Проверка сетевого ожидания\n\nЭкран включится автоматически. Для выхода нажмите «Назад».");
        setContentView(message);
        getContentResolver().registerContentObserver(Settings.Global.getUriFor(SETTING), false, observer);
        registered = true;
        main.postDelayed(() -> { if (!dark) finish(); }, 15000);
        main.postDelayed(done, 320000);
        updatePanel();
    }

    @Override public boolean onKeyDown(int key, KeyEvent event) {
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER) {
            finish();
            return true;
        }
        return super.onKeyDown(key, event);
    }

    @Override protected void onPause() {
        super.onPause();
        finish();
    }

    @Override protected void onDestroy() {
        if (registered) getContentResolver().unregisterContentObserver(observer);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
