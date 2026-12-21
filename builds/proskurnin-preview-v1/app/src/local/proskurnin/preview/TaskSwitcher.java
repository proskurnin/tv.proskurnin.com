package local.proskurnin.preview;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.Arrays;

final class TaskSwitcher {
    private static final String RECENT = "recent_launcher_packages";
    static final String INTERVAL = "double_home_interval_ms";

    static int interval(Context c) {
        int value = c.getSharedPreferences("preview", 0).getInt(INTERVAL, HomeGesture.DEFAULT_INTERVAL);
        return Math.max(250, Math.min(500, value));
    }

    static ArrayList<String> localHistory(SharedPreferences prefs) {
        String saved = prefs.getString(RECENT, "");
        return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
    }

    static void record(SharedPreferences prefs, String pkg) {
        ArrayList<String> packages = localHistory(prefs);
        packages.remove(pkg);
        packages.add(0, pkg);
        if (packages.size() > TaskHistory.LIMIT) packages.subList(TaskHistory.LIMIT, packages.size()).clear();
        prefs.edit().putString(RECENT, TextUtils.join(",", packages)).apply();
    }

    private final Activity host;
    private final LinearLayout content;
    private final AlertDialog dialog;
    private final boolean fromHome;
    private Thread reader;
    private String selected;
    private View selectedTile;
    private Button stopButton;

    TaskSwitcher(Activity host, boolean fromHome, boolean routed, long end,
                 Runnable onBack, Runnable onDismiss) {
        this.host = host;
        this.fromHome = fromHome;
        content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(host);
        content.setPaddingRelative(dp(16), 0, Math.max(dp(16), LauncherDialogs.scrollGutter(scroll)), dp(12));
        scroll.addView(content);
        text("Загрузка недавних приложений…");
        Context theme = new android.view.ContextThemeWrapper(host, android.R.style.Theme_Material_Dialog_Alert);
        dialog = new LauncherDialogs.Builder(theme).setTitle("Диспетчер задач").setView(scroll).create();
        dialog.setOnCancelListener(d -> onBack.run());
        dialog.setOnDismissListener(d -> {
            if (reader != null) reader.interrupt();
            onDismiss.run();
        });
        dialog.show();
        Context app = host.getApplicationContext();
        reader = new Thread(() -> {
            TaskHistory history = TaskHistory.load(app, end, routed);
            if (!Thread.currentThread().isInterrupted()) host.runOnUiThread(() -> {
                if (dialog.isShowing() && !host.isFinishing()) render(history);
            });
        }, "task-switcher-history");
        reader.start();
    }

    void dismiss() {
        dialog.dismiss();
    }

    private int dp(int value) { return LauncherDialogs.dp(host, value); }

    private void text(String value) {
        TextView label = new TextView(host);
        label.setText(value);
        label.setTextColor(0xffe1e8f1);
        label.setPadding(dp(8), dp(5), dp(8), dp(5));
        content.addView(label);
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(host);
        button.setText(label);
        button.setAllCaps(false);
        button.setBackground(LauncherDialogs.focus(host));
        button.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{0xff8392a2, 0xffedf2f8}));
        button.setMinHeight(dp(46));
        button.setOnClickListener(v -> action.run());
        content.addView(button);
        return button;
    }

    private void render(TaskHistory history) {
        content.removeAllViews();
        text("Недавно открытые");
        if (!history.system) text("Доступ к статистике не предоставлен. Показана история запусков из Proskurnin.");
        HorizontalScrollView strip = new HorizontalScrollView(host);
        strip.setFocusable(false);
        LinearLayout tiles = new LinearLayout(host);
        // Reserve space inside the scrolling content, not below the scrollbar itself.
        int gutter = LauncherDialogs.scrollGutter(strip);
        tiles.setPadding(0, 0, 0, gutter);
        strip.addView(tiles);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (!history.apps.isEmpty()) row.setMargins(0, dp(4), 0, Math.max(dp(6), dp(16) - gutter));
        content.addView(strip, row);
        if (history.apps.isEmpty()) text("Здесь появятся недавно открытые приложения");
        stopButton = button("Остановить…", () -> stop(selected));
        stopButton.setId(View.generateViewId());
        stopButton.setEnabled(!history.apps.isEmpty());
        stopButton.setSingleLine();
        stopButton.setEllipsize(TextUtils.TruncateAt.END);
        String first = history.apps.isEmpty() ? null : history.apps.get(0).pkg;
        int initial = TaskFocus.initial(fromHome, history.sourcePackage, first, history.apps.size());
        View focus = null;
        for (TaskHistory.Entry entry : history.apps) {
            View tile = tile(entry);
            tile.setNextFocusDownId(stopButton.getId());
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(
                    dp(152), LinearLayout.LayoutParams.WRAP_CONTENT);
            if (tiles.getChildCount() > 0) cell.setMarginStart(dp(8));
            tiles.addView(tile, cell);
            if (tiles.getChildCount() == initial + 1) focus = tile;
        }
        Button recents = button("Недавние задачи Android", this::recents);
        button("Все приложения в настройках ТВ", () -> open(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)));
        if (focus == null) focus = recents;
        // Home can arrive while Android is still in touch mode. The first OK
        // must open the selected task, not just switch to directional focus.
        focus.setFocusedByDefault(true);
        focus.requestFocusFromTouch();
    }

    private View tile(TaskHistory.Entry entry) {
        LinearLayout tile = new LinearLayout(host);
        tile.setId(View.generateViewId());
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setFocusable(true);
        tile.setPadding(dp(4), dp(4), dp(4), dp(4));
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_selected, -android.R.attr.state_focused,
                -android.R.attr.state_pressed}, LauncherDialogs.shape(host, 0xff25374a, 0xff6989a8, 12));
        background.addState(new int[]{}, LauncherDialogs.focus(host));
        tile.setBackground(background);
        ImageView image = new ImageView(host);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (entry.artwork != null) image.setImageBitmap(entry.artwork.bitmap);
        tile.addView(image, dp(144), dp(81));
        TextView label = new TextView(host);
        label.setText(entry.label);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(0xffffffff);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(label);
        tile.setContentDescription(entry.label);
        tile.setOnFocusChangeListener((view, focused) -> {
            if (!focused) return;
            if (selectedTile != null) selectedTile.setSelected(false);
            selectedTile = view;
            view.setSelected(true);
            selected = entry.pkg;
            stopButton.setText("Остановить «" + entry.label + "»…");
            stopButton.setNextFocusUpId(view.getId());
        });
        tile.setOnClickListener(v -> {
            if (open(TaskHistory.launchIntent(host, entry.pkg))) record(host.getSharedPreferences("preview", 0), entry.pkg);
        });
        tile.setOnLongClickListener(v -> { stop(entry.pkg); return true; });
        return tile;
    }

    private void stop(String pkg) {
        if (pkg != null) open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private boolean open(Intent intent) {
        if (intent != null) {
            try {
                host.startActivity(intent);
                dismiss();
                return true;
            } catch (android.content.ActivityNotFoundException | SecurityException ignored) { }
        }
        Toast.makeText(host, "Не удалось открыть выбранное приложение или настройки", Toast.LENGTH_SHORT).show();
        return false;
    }

    private void recents() {
        AccessibilityService service = VoiceKeyService.current;
        if (service == null) service = HomeKeyService.current;
        if (service != null && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)) dismiss();
        else Toast.makeText(host, "Системный список недоступен", Toast.LENGTH_SHORT).show();
    }
}
