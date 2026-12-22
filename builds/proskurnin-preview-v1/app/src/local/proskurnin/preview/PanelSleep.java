package local.proskurnin.preview;

import android.app.Activity;
import android.content.*;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;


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
    static void enter(Activity a) {
        if (enabled(a)) a.startActivity(new Intent(a, SberPanelActivity.class));
        else Toast.makeText(a, "Сетевое ожидание недоступно", Toast.LENGTH_LONG).show();
    }
    static void menu(MainActivity a) {
        boolean nino=NinoPanelActivity.supported(a);
        if(!nino && !supported(a)){UniversalProfile.sleepUnavailable(a);return;}
        SharedPreferences p=prefs(a);
        String timer=nino?NinoPanelActivity.TIMER:TIMER;
        String keep=nino?NinoPanelActivity.KEEP:KEEP;
        final Boolean[] ready={null};
        android.app.AlertDialog menu=new LauncherDialogs.Builder(a).setTitle("Сон и питание")
            .menu(()->{
                boolean on=nino?NinoPanelActivity.enabled(a):enabled(a);
                boolean installed=nino?NinoPanelActivity.available(a):available(a);
                String duration=ready[0]==null?"проверка…":ready[0]?period(nino?NinoPanelActivity.period(p):p.getInt(timer,0)):"помощник недоступен";
                return new String[]{
                    on?"Сон с сетью сейчас":"Сон с сетью · как включить",
                    "Wi-Fi в режиме «Сон с сетью» — "+(!installed?"нужен помощник":on?"вкл":"выкл"),
                    "Полностью выключать через — "+duration,
                    "Заставка и сон телевизора"};
            },(d,n)->{
                if(n==3){a.dreamSettings();return;}
                if(n==2){
                    if(Boolean.TRUE.equals(ready[0]))choose(a,p,timer);
                    else Toast.makeText(a,ready[0]==null?"Идёт проверка таймера":"Проверьте подключение помощника питания",Toast.LENGTH_LONG).show();
                    return;
                }
                boolean installed=nino?NinoPanelActivity.available(a):available(a);
                boolean on=nino?NinoPanelActivity.enabled(a):enabled(a);
                if(n==1 && installed){p.edit().putBoolean(keep,!on).apply();return;}
                if(!on){
                    new LauncherDialogs.Builder(a).setTitle("Сон с сетью")
                        .setMessage(installed?"Включите Wi-Fi в этом разделе, затем выберите «Сон с сетью сейчас»."
                                :"Для отключения подсветки проверьте помощник панели и разрешение режима на этом ТВ.")
                        .setNegativeButton("Назад",null).show();
                    return;
                }
                int minutes=nino?NinoPanelActivity.period(p):p.getInt(timer,0);
                if(minutes!=0 && !Boolean.TRUE.equals(ready[0])){
                    Toast.makeText(a,"Проверьте доступность таймера перед входом в сон",Toast.LENGTH_LONG).show();
                    return;
                }
                String wake=nino || SberRemotePower.configured(a)?"Для выхода нажмите Power.":"Для выхода нажмите OK или «Назад».";
                new LauncherDialogs.Builder(a).setTitle("Сон с сетью")
                    .setMessage("Экран погаснет, Android и Wi-Fi продолжат работать. Расход энергии выше. "+wake+"\nПолное выключение — "+period(minutes))
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Погасить экран",(dialog,which)->{
                        a.closeMenus();
                        if(nino)a.startActivity(new Intent(a,NinoPanelActivity.class));
                        else enter(a);
                    }).show();
            }).setNegativeButton("Назад",null).show();
        new Thread(()->{
            boolean ok=nino?NinoPanelActivity.ready(a):"READY".equals(PowerControl.request("PING"));
            a.runOnUiThread(()->{
                if(!menu.isShowing() || a.isFinishing() || a.isDestroyed())return;
                ready[0]=ok;
                LauncherDialogs.refresh(menu);
            });
        },"power-check").start();
    }
    static String period(int minutes) {return LABELS[PanelSleepPolicy.index(minutes)];}
    static void choose(MainActivity a, SharedPreferences p,String key) {
        boolean nino=NinoPanelActivity.TIMER.equals(key);
        new LauncherDialogs.Builder(a).setTitle("Полное выключение в режиме «Сон с сетью»")
                .menu(()->LABELS, (d, i) -> {
                    if (i == 0) {
                        if(nino)NinoPanelActivity.select(p,0);else p.edit().putInt(key, 0).apply();
                        d.dismiss();
                        return;
                    }
                    new LauncherDialogs.Builder(a).setTitle("Выключение через " + LABELS[i])
                            .setMessage(nino && PanelSleepPolicy.testPeriod(PanelSleepPolicy.MINUTES[i])
                                    ?"Для теста коротко нажмите Power. Таймер действует один раз. Повторное нажатие до конца срока отменит выключение. После выключения нажмите Power для загрузки."
                                    :"Срок считается от начала непрерывного сна с сетью. Пробуждение отменяет отсчёт. После полного выключения нажмите Power для загрузки с нуля.")
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Включить таймер", (dialog, which) -> {
                                if(nino)NinoPanelActivity.select(p,PanelSleepPolicy.MINUTES[i]);
                                else p.edit().putInt(key, PanelSleepPolicy.MINUTES[i]).apply();
                                d.dismiss();
                            }).show();
                }).setNegativeButton("Отмена", null).show();
    }
}
