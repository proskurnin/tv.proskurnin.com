package local.proskurnin.homerouter;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

/** A permission-free system HOME entry. No window, background service or key filtering. */
public class HomeActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        long requestTime = SystemClock.uptimeMillis();
        super.onCreate(state);
        try {
            if (Intent.ACTION_ALL_APPS.equals(getIntent().getAction())) {
                open("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity", requestTime);
            } else {
                open("local.proskurnin.preview", "local.proskurnin.preview.MainActivity", requestTime);
            }
        } catch (RuntimeException unavailable) {
            Log.w("ProskurninHomeRouter", "Custom Home unavailable; opening Google", unavailable);
            try {
                open("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity", requestTime);
            } catch (RuntimeException fallbackUnavailable) {
                Log.e("ProskurninHomeRouter", "Fallback unavailable", fallbackUnavailable);
            }
        } finally {
            finish();
        }
    }

    private void open(String pkg, String activity, long requestTime) {
        Intent destination = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(new ComponentName(pkg, activity))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if ("local.proskurnin.preview".equals(pkg)) {
            destination.putExtra("local.proskurnin.homerouter.sent_uptime", requestTime);
        }
        startActivity(destination);
        Log.i("ProskurninHomeRouter", "HOME -> " + pkg);
    }
}
