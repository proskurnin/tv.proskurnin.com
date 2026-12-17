package local.proskurnin.cpurecovery;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;

/** Only a privileged local setup request can initiate the system confirmation dialog. */
public final class PairActivity extends Activity {
    private TextView status;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!LocalStats.supported()) { finish(); return; }
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setTextSize(20);
        status.setText("Proskurnin TV · CPU\nПроверка подключения к Xiaomi…");
        setContentView(status);
        new Thread(() -> {
            try {
                TvKey key = new TvKey(true);
                String id = key.fingerprint();
                runOnUiThread(() -> {
                    status.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    status.setPadding(0, 45, 0, 0);
                    status.setText("Proskurnin TV · CPU   /   Ключ телевизора\n" + id);
                });
                boolean ok = LocalStats.check(this, key, true);
                if (ok) ok = getSharedPreferences("setup", 0).edit().putBoolean("enabled", true).commit()
                        && RecoveryJob.schedule(this);
                done(ok);
            } catch (Exception ex) {
                Log.w("ProskurninCpu", "setup " + ex.getClass().getSimpleName());
                done(false);
            }
        }, "cpu-pair").start();
    }

    private void done(boolean success) {
        Log.i("ProskurninCpu", success ? "setup ready" : "setup incomplete");
        runOnUiThread(() -> {
            status.setText(success ? "CPU · Автозапуск настроен" : "CPU · Не удалось подтвердить подключение");
            status.postDelayed(this::finish, success ? 1800 : 4500);
        });
    }
}
