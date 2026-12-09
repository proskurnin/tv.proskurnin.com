package local.proskurnin.preview;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;

final class TaskSwitcher {
    private static final String RECENT = "recent_launcher_packages";
    private static final int LIMIT = 12;

    private static ArrayList<String> recent(SharedPreferences prefs) {
        String saved = prefs.getString(RECENT, "");
        return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
    }

    static void record(SharedPreferences prefs, String pkg) {
        ArrayList<String> packages = recent(prefs);
        packages.remove(pkg);
        packages.add(0, pkg);
        if (packages.size() > LIMIT) packages.subList(LIMIT, packages.size()).clear();
        prefs.edit().putString(RECENT, TextUtils.join(",", packages)).apply();
    }

    static void show(MainActivity home) {
        ArrayList<String> packages = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        labels.add("Недавние задачи Android");
        labels.add("Все приложения в настройках ТВ");
        for (String pkg : recent(home.prefs)) {
            try {
                labels.add(home.getPackageManager().getApplicationInfo(pkg, 0)
                        .loadLabel(home.getPackageManager()).toString());
                packages.add(pkg);
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                // An app may have been removed since the last launch.
            }
        }
        new LauncherDialogs.Builder(home).setTitle("Диспетчер задач")
                .setItems(labels.toArray(new String[0]), (dialog, index) -> {
                    if (index == 0) {
                        AccessibilityService service = VoiceKeyService.current;
                        if (service == null) service = HomeKeyService.current;
                        if (service == null || !service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)) {
                            Toast.makeText(home, "Системный список недоступен. Выберите приложение ниже или откройте настройки ТВ.", Toast.LENGTH_LONG).show();
                            show(home);
                        }
                    } else if (index == 1) {
                        home.openIntent(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
                    } else {
                        String pkg = packages.get(index - 2);
                        new LauncherDialogs.Builder(home).setTitle(labels.get(index))
                                .setMessage("Недавно открывалось из лаунчера. Для остановки выберите «Остановить» в настройках Android.")
                                .setPositiveButton("Переключиться", (d, n) -> home.launchPackage(pkg))
                                .setNeutralButton("Остановка…", (d, n) -> home.openIntent(new Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))))
                                .setNegativeButton("Назад", (d, n) -> show(home)).show();
                    }
                }).setNegativeButton("Закрыть", null).show();
    }
}
