package local.proskurnin.preview;

import android.app.Activity;
import android.content.*;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.util.Arrays;

final class PanelSleep {
    static final String PANEL = "power_picture_off", HELPER = "local.proskurnin.panel";
    static final String TIMER = "standby_poweroff_min", KEEP = "standby_keep_wifi";
    private static final String[] LABELS = {"никогда","2 мин (тест)","5 мин (тест)","30 мин",
            "1 час","1 день","3 дня","7 дней"};
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("preview", 0); }
    static boolean supported(Context c) {
        return SberWakePolicy.supported(UniversalProfile.enabled(c), Build.MODEL, Build.DEVICE);
    }
    static boolean available(Context c) {
        return supported(c) && Settings.Global.getInt(c.getContentResolver(),
                SberStandbyNetPolicy.GLOBAL_KEY, 1) == 1
                && c.getPackageManager().checkSignatures(c.getPackageName(), HELPER) == 0
                && c.getPackageManager().checkPermission("android.permission.WRITE_SECURE_SETTINGS",
                        HELPER) == 0;
    }
    static boolean enabled(Context c) {
        return available(c) && prefs(c).getBoolean(KEEP, true);
    }
    static String[] settings(Context c, String[] items) {
        if (!supported(c)) return items;
        String[] result = Arrays.copyOf(items, items.length + 1);
        result[items.length] = "Сон и питание";
        return result;
    }
    static void enter(Activity a) {
        if (enabled(a)) a.startActivity(new Intent(a, SberPanelActivity.class));
        else Toast.makeText(a, "Сетевое ожидание недоступно", Toast.LENGTH_LONG).show();
    }
    static void menu(MainActivity a) {
        final int generation = a.homeDialogs.generation();
        new Thread(() -> {
            boolean ready = "READY".equals(PowerControl.request("PING"));
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || generation != a.homeDialogs.generation()) return;
                SharedPreferences p = prefs(a);
                boolean enabled = enabled(a);
                String period = LABELS[PanelSleepPolicy.index(p.getInt(TIMER, 0))];
                String[] rows = {enabled ? "Сон с сетью сейчас" : "Сон с сетью недоступен",
                        available(a) ? "Wi-Fi в режиме «Сон с сетью» — " + (enabled ? "вкл" : "выкл")
                                : "Проверьте помощник панели и разрешение режима",
                        ready ? "Полностью выключать через — " + period : "Помощник питания не установлен"};
                new LauncherDialogs.Builder(a).setTitle("Сон и питание · долгий Power\nПроцессор не засыпает, расход энергии выше")
                        .setItems(rows, (d, n) -> {
                            if (n == 0 && enabled) enter(a);
                            if (n == 1 && available(a)) {
                                p.edit().putBoolean(KEEP, !enabled).apply();
                                menu(a);
                            }
                            if (n == 2 && ready) choose(a, p);
                        }).setNegativeButton("Назад", null).show();
            });
        }, "power-check").start();
    }
    private static void choose(MainActivity a, SharedPreferences p) {
        new LauncherDialogs.Builder(a).setTitle("Полное выключение в режиме «Сон с сетью»")
                .setItems(LABELS, (d, i) -> {
                    if (i == 0) {
                        p.edit().putInt(TIMER, 0).apply();
                        menu(a);
                        return;
                    }
                    new LauncherDialogs.Builder(a).setTitle("Выключение через " + LABELS[i])
                            .setMessage("ТВ выключится полностью. Включение кнопкой питания на пульте, загрузка около минуты. Выход из сна отменит отсчёт.")
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Включить таймер", (dialog, which) -> {
                                p.edit().putInt(TIMER, PanelSleepPolicy.MINUTES[i]).apply();
                                menu(a);
                            }).show();
                }).setNegativeButton("Отмена", null).show();
    }
}
