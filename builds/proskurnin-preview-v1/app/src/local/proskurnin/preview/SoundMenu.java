package local.proskurnin.preview;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.provider.Settings;
import android.widget.Toast;
import java.util.Locale;

final class SoundMenu {
    private static final String[] KEYS = {AppVolume.MAX, AppVolume.NIGHT, AppVolume.START,
            AppVolume.END, AppVolume.WAKE};
    private static final String[] TITLES = {"Максимум громкости", "Ночной максимум",
            "Начало ночи", "Конец ночи", "Максимум при пробуждении"};

    private static String hour(int h) { return String.format(Locale.ROOT, "%02d:00", h); }
    private static String level(int value) { return value == 0 ? "выкл" : String.valueOf(value); }
    private static int value(SharedPreferences p, int index) {
        return p.getInt(KEYS[index], index==2 ? 23 : index==3 ? 8 : 0);
    }

    static void show(MainActivity a) { show(a, 0); }
    private static void show(MainActivity a, int focus) {
        SharedPreferences p=a.prefs;
        AudioManager audio=a.getSystemService(AudioManager.class);
        String status="Внешний или неопределённый выход";
        try {
            if (AppVolume.speakers(a,audio)) {
                int cap=AppVolume.limit(p,false);
                status="Динамики ТВ · " + (audio.isStreamMute(AudioManager.STREAM_MUSIC)
                        ? "без звука" : audio.getStreamVolume(AudioManager.STREAM_MUSIC)+"/100");
                if (cap<100 && HomeKeyService.current!=null) status+=" · предел "+cap;
            }
        } catch (RuntimeException ignored) { }
        if (HomeKeyService.current==null) status="Для ограничений нужна служба Home";
        boolean dynamics=SberDynamics.supported(a);
        String[] rows=new String[dynamics ? 9 : 8];
        rows[0]="Память громкости приложений · "+(p.getBoolean(AppVolume.ENABLED,false)?"вкл":"выкл");
        for (int i=0;i<KEYS.length;i++) {
            int v=value(p,i);
            rows[i+1]=TITLES[i]+" · "+(i==2 || i==3 ? hour(v) : level(v));
        }
        if (dynamics) rows[6]="Динамика фильма · "+SberDynamics.state();
        rows[rows.length-2]="Речь и перепады громкости";
        rows[rows.length-1]="Настройки звука телевизора";
        AlertDialog menu=new LauncherDialogs.Builder(a).setTitle("Звук\n"+status)
                .setItems(rows,(dialog,index)->{
                    if (index==0) AppVolume.menu(a);
                    else if (index<=5) choose(a,index-1);
                    else if (dynamics && index==6) dynamics(a);
                    else if (index==rows.length-2) speech(a);
                    else system(a);
                }).setNegativeButton("Закрыть",null).show();
        menu.getListView().setSelection(focus);
    }

    private static void choose(MainActivity a, int index) {
        boolean clock=index==2 || index==3;
        int selected=value(a.prefs,index);
        String[] labels=new String[clock ? 24 : 100];
        for (int n=0;n<labels.length;n++) labels[n]=clock ? hour(n) : n==0 ? "Выключено" : n+" из 100";
        String note=clock ? "По местному времени ТВ" : index==4 ? "Только снижение при пробуждении"
                : index==1 ? "Действует в часы ночи. Утром звук не повышается." : "Для динамиков ТВ. Громкость может сразу снизиться.";
        new LauncherDialogs.Builder(a).setTitle(TITLES[index]+"\n"+note)
                .setSingleChoiceItems(labels,selected,(dialog,n)->{
                    if (clock && value(a.prefs,5-index)==n) {
                        Toast.makeText(a,"Начало и конец должны отличаться",Toast.LENGTH_SHORT).show();
                        ((AlertDialog)dialog).getListView().setItemChecked(selected,true);
                        return;
                    }
                    HomeKeyService home=HomeKeyService.current;
                    if (!clock && n>0 && home==null) {
                        Toast.makeText(a,"Сначала включите службу кнопки Home",Toast.LENGTH_LONG).show();
                        ((AlertDialog)dialog).getListView().setItemChecked(selected,true);
                        return;
                    }
                    a.prefs.edit().putInt(KEYS[index],n).apply();
                    if (home!=null) home.configureVolume();
                    dialog.dismiss();
                    show(a,index+1);
                }).setNegativeButton("Отмена",(d,n)->show(a,index+1)).show();
    }

    private static void system(MainActivity a) {
        a.openIntent(new Intent(Settings.ACTION_SOUND_SETTINGS));
    }

    private static void dynamics(MainActivity a) {
        HomeKeyService home=HomeKeyService.current;
        if (home==null || home.dynamics==null) {
            Toast.makeText(a,"Нужна служба кнопки Home",Toast.LENGTH_LONG).show();
            return;
        }
        new LauncherDialogs.Builder(a).setTitle("Динамика фильма · "+SberDynamics.state())
                .setMessage("Смягчает громкие сцены и немного поднимает тихие звуки. Влияет на общий звук динамиков, включая музыку. Некоторые плееры могут обходить обработку. Проба отключится через 30 секунд.")
                .setPositiveButton("Включить",(d,n)->select(a,true,false))
                .setNeutralButton("Проба 30 с",(d,n)->select(a,true,true))
                .setNegativeButton("Выключить",(d,n)->select(a,false,false)).show();
    }

    private static void select(MainActivity a,boolean on,boolean trial) {
        HomeKeyService home=HomeKeyService.current;
        if (home!=null && home.dynamics!=null) home.dynamics.select(on,trial);
        else if (!on) a.prefs.edit().remove("sber_dynamics_v1").apply();
        else Toast.makeText(a,"Служба Home отключена",Toast.LENGTH_SHORT).show();
    }

    private static void speech(MainActivity a) {
        String message="Лимит ограничивает уровень динамиков. Громкие и тихие сцены внутри фильма зависят от обработки звука в телевизоре.";
        if (PanelSleep.supported(a)) {
            try {
                int avl=Settings.Global.getInt(a.getContentResolver(),"sound_auto_volume_control",-1);
                if (avl==0 || avl==1) message+="\n\nАвтогромкость Sber · "+(avl==1?"вкл":"выкл");
            } catch (RuntimeException ignored) { }
            message+="\n\nСравните один отрывок с автогромкостью и без неё. Для проверки речи в эквалайзере попробуйте поднять 1500 Гц на один шаг. Запомните исходное значение.";
        } else message+="\n\nПроверьте, есть ли в настройках ТВ выравнивание громкости или режим речи.";
        new LauncherDialogs.Builder(a).setTitle("Речь и перепады громкости").setMessage(message)
                .setPositiveButton("К настройкам ТВ",(d,n)->system(a))
                .setNegativeButton("Назад",(d,n)->show(a,SberDynamics.supported(a)?7:6)).show();
    }
}
