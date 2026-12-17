package local.proskurnin.preview;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** A separate transient task keeps the app beneath it available to Back, even on cold start. */
public final class TaskSwitcherActivity extends Activity {
    private TaskSwitcher screen;

    static void open(Context c, boolean fromHome) {
        c.startActivity(new Intent(c, TaskSwitcherActivity.class)
                .putExtra("from_home", fromHome).putExtra("opened_at", System.currentTimeMillis())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent request = getIntent();
        screen = new TaskSwitcher(this, request.getBooleanExtra("from_home", false), false,
                request.getLongExtra("opened_at", System.currentTimeMillis()), () -> {}, this::finish);
    }

    @Override protected void onStop() {
        if (screen != null) screen.dismiss();
        super.onStop();
    }
}
