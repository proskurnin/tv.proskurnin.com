package local.proskurnin.preview;

import android.content.*;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.widget.Toast;

/** Optional, local speaker presets. No microphone, content or playback history. */
final class AppVolume extends BroadcastReceiver {
    static final String ENABLED="app_volume_enabled";
    private static final String CHANGED="android.media.VOLUME_CHANGED_ACTION";
    private static final int MUSIC=AudioManager.STREAM_MUSIC;
    private final HomeKeyService service;
    private final SharedPreferences levels;
    private final AudioManager audio;
    private String app;
    private int expected, target;
    private boolean listening;
    private final Runnable step=this::restore;

    AppVolume(HomeKeyService service) {
        this.service=service;
        levels=service.getSharedPreferences("speaker_levels",0);
        audio=service.getSystemService(AudioManager.class);
    }

    void enable(boolean enabled) {
        clear();
        if (enabled==listening) return;
        if (enabled) {
            IntentFilter filter=new IntentFilter(CHANGED);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            service.registerReceiver(this,filter);
        } else service.unregisterReceiver(this);
        listening=enabled;
    }

    void clear() {
        service.handler.removeCallbacks(step);
        app=null;
    }

    private boolean speakers() {
        if (audio==null || audio.isVolumeFixed() || audio.getStreamMaxVolume(MUSIC)!=100
                || !service.getSystemService(PowerManager.class).isInteractive()) return false;
        boolean speaker=false;
        for (AudioDeviceInfo device:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch(device.getType()) {
                case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: speaker=true; break;
                case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
                case AudioDeviceInfo.TYPE_TELEPHONY: break;
                default: return false; // cannot guarantee speaker routing
            }
        }
        return speaker;
    }

    void window(CharSequence pkg) {
        if (!listening) return;
        String name=pkg==null?"":pkg.toString();
        if (name.equals(app)) return;
        clear();
        if (!VolumePolicy.supported(name)) return;
        try {
            if (!speakers()) return;
            app=name;
            expected=audio.getStreamVolume(MUSIC);
            target=levels.getInt(app,-1);
            if (target>expected) service.handler.postDelayed(step,600);
            else if (target>0) restore();
        } catch (RuntimeException unavailable) { clear(); }
    }

    void key(int code) {
        if (code==KeyEvent.KEYCODE_VOLUME_DOWN || code==KeyEvent.KEYCODE_VOLUME_UP
                || code==KeyEvent.KEYCODE_VOLUME_MUTE) service.handler.removeCallbacks(step);
    }

    private void restore() {
        if (app==null) return;
        try {
            if (!speakers()) { clear(); return; }
            int now=audio.getStreamVolume(MUSIC);
            int next=VolumePolicy.next(now,expected,target,audio.getStreamMaxVolume(MUSIC),audio.isStreamMute(MUSIC));
            if (next==now) return;
            expected=next;
            audio.setStreamVolume(MUSIC,next,0);
            if (next!=target) service.handler.postDelayed(step,110);
        } catch (RuntimeException unavailable) { clear(); }
    }

    @Override public void onReceive(Context context,Intent event) {
        if (!CHANGED.equals(event.getAction())) { clear(); return; }
        if (app==null || event.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",-1)!=MUSIC) return;
        try {
            int value=audio.getStreamVolume(MUSIC);
            if (value==expected || value!=event.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE",-1)) return;
            service.handler.removeCallbacks(step);
            expected=value;
            if (!speakers()) { clear(); return; }
            if (value>0 && !audio.isStreamMute(MUSIC)) levels.edit().putInt(app,value).apply();
        } catch (RuntimeException unavailable) { clear(); }
    }

    static void menu(MainActivity a) {
        boolean enabled=a.prefs.getBoolean(ENABLED,false);
        new LauncherDialogs.Builder(a).setTitle("Громкость приложений")
            .setMessage("Для динамиков ТВ. Служба Home определяет приложение по имени пакета без чтения экрана. Настройте громкость в YouTube и каждом кинотеатре. При возврате звук станет тише сразу, громче — постепенно. Уровни хранятся на этом ТВ.")
            .setPositiveButton(enabled?"Выключить":"Включить",(d,n)->{
                HomeKeyService home=HomeKeyService.current;
                if (!enabled && home==null) {
                    Toast.makeText(a,"Сначала включите службу кнопки Home",Toast.LENGTH_LONG).show();
                    return;
                }
                a.prefs.edit().putBoolean(ENABLED,!enabled).apply();
                if (home!=null) home.configureVolume();
            })
            .setNeutralButton("Забыть уровни",(d,n)->new LauncherDialogs.Builder(a)
                .setTitle("Удалить сохранённые уровни громкости?")
                .setPositiveButton("Удалить",(dialog,which)->a.getSharedPreferences("speaker_levels",0).edit().clear().apply())
                .setNegativeButton("Отмена",null).show())
            .setNegativeButton("Закрыть",null).show();
    }
}
