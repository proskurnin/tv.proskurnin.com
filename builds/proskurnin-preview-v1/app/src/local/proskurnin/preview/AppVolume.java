package local.proskurnin.preview;

import android.content.*;
import android.media.AudioDeviceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.widget.Toast;

/** Optional, local speaker presets. No microphone, content or playback history. */
final class AppVolume extends BroadcastReceiver {
    static final String ENABLED="app_volume_enabled";
    static final String MAX="sound_limit", NIGHT="sound_night", WAKE="sound_wake";
    static final String START="sound_start_hour", END="sound_end_hour";
    static boolean active(SharedPreferences p) {
        return p.getBoolean(ENABLED,false) || p.getInt(MAX,0)>0 || p.getInt(NIGHT,0)>0 || p.getInt(WAKE,0)>0;
    }
    static int limit(SharedPreferences p, boolean waking) {
        boolean night=VolumePolicy.night(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
                p.getInt(START,23),p.getInt(END,8));
        return VolumePolicy.limit(p.getInt(MAX,0),p.getInt(NIGHT,0),p.getInt(WAKE,0),night,waking);
    }
    private final SharedPreferences prefs;
    private static final String CHANGED="android.media.VOLUME_CHANGED_ACTION";
    private static final int MUSIC=AudioManager.STREAM_MUSIC;
    private final HomeKeyService service;
    private final SharedPreferences levels;
    private final AudioManager audio;
    private String app;
    private int expected, target;
    private boolean listening;
    private final Runnable step=this::restore;
    private final AudioDeviceCallback routes=new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) {
            if (!listening) return;
            try { if (!speakers()) clear(); } catch (RuntimeException unavailable) { clear(); }
        }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
            if (!listening) return;
            clear();
            enforce(false);
        }
    };

    AppVolume(HomeKeyService service) {
        this.service=service;
        prefs=service.getSharedPreferences("preview",0);
        levels=service.getSharedPreferences("speaker_levels",0);
        audio=service.getSystemService(AudioManager.class);
    }

    void enable(boolean enabled) {
        clear();
        if (enabled==listening) {
            if (enabled) enforce(false);
            return;
        }
        if (enabled) {
            IntentFilter filter=new IntentFilter(CHANGED);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
            filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            service.registerReceiver(this,filter);
            if (audio!=null) audio.registerAudioDeviceCallback(routes,service.handler);
        } else {
            service.unregisterReceiver(this);
            if (audio!=null) audio.unregisterAudioDeviceCallback(routes);
        }
        listening=enabled;
        if (enabled) enforce(false);
    }

    void clear() {
        service.handler.removeCallbacks(step);
        app=null;
    }

    private boolean speakers() {
        return speakers(service,audio);
    }
    static boolean speakers(Context service, AudioManager audio) {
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

    // Cap changes never raise the level or overwrite the remembered daytime preset.
    private boolean enforce(boolean waking) {
        int cap=limit(prefs,waking);
        if (cap>=100) return false;
        try {
            if (!speakers()) return false;
            int now=audio.getStreamVolume(MUSIC);
            int next=VolumePolicy.reduced(now,cap,audio.isStreamMute(MUSIC));
            if (next==now) return false;
            service.handler.removeCallbacks(step);
            expected=next;
            audio.setStreamVolume(MUSIC,next,0);
            return true;
        } catch (RuntimeException unavailable) { clear(); return false; }
    }

    void wake() {
        if (!listening) return;
        clear();
        enforce(true);
    }

    void window(CharSequence pkg) {
        if (!listening || !prefs.getBoolean(ENABLED,false)) return;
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
            int goal=Math.min(target,limit(prefs,false));
            int next=VolumePolicy.next(now,expected,goal,audio.getStreamMaxVolume(MUSIC),audio.isStreamMute(MUSIC));
            if (next==now) return;
            expected=next;
            audio.setStreamVolume(MUSIC,next,0);
            if (next!=goal) service.handler.postDelayed(step,110);
        } catch (RuntimeException unavailable) { clear(); }
    }

    @Override public void onReceive(Context context,Intent event) {
        String action=event.getAction();
        if (Intent.ACTION_SCREEN_OFF.equals(action) || AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
            clear();
            return;
        }
        if (Intent.ACTION_TIME_TICK.equals(action) && prefs.getInt(NIGHT,0)==0) return;
        if (Intent.ACTION_SCREEN_ON.equals(action)) {
            wake();
            return;
        }
        if (enforce(false) || !CHANGED.equals(action)) return;
        if (app==null || event.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",-1)!=MUSIC) return;
        try {
            int value=audio.getStreamVolume(MUSIC);
            if (value==expected || value!=event.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE",-1)) return;
            service.handler.removeCallbacks(step);
            expected=value;
            if (!speakers()) { clear(); return; }
            if (VolumePolicy.remember(value,limit(prefs,false),audio.isStreamMute(MUSIC))) levels.edit().putInt(app,value).apply();
        } catch (RuntimeException unavailable) { clear(); }
    }

    static void menu(MainActivity a) {
        android.app.AlertDialog dialog=new LauncherDialogs.Builder(a).setTitle("Громкость приложений")
            .setMessage("Для динамиков ТВ. Уровень на границе ограничения не запоминается. Служба Home определяет приложение по имени пакета без чтения экрана. Настройте громкость в YouTube и каждом кинотеатре. При возврате звук станет тише сразу, громче — постепенно. Уровни хранятся на этом ТВ.")
            .setPositiveButton(a.prefs.getBoolean(ENABLED,false)?"Выключить":"Включить",null)
            .setNeutralButton("Забыть уровни",null)
            .setNegativeButton("Назад",null).show();
        android.widget.Button toggle=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        toggle.setOnClickListener(v->{
            boolean enabled=a.prefs.getBoolean(ENABLED,false);
            HomeKeyService home=HomeKeyService.current;
            if (!enabled && home==null) {
                Toast.makeText(a,"Сначала включите службу кнопки Home",Toast.LENGTH_LONG).show();
                return;
            }
            a.prefs.edit().putBoolean(ENABLED,!enabled).apply();
            if (home!=null) home.configureVolume();
            toggle.setText(enabled?"Включить":"Выключить");
        });
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v->
            new LauncherDialogs.Builder(a).setTitle("Удалить сохранённые уровни громкости?")
                .setPositiveButton("Удалить",(d,which)->a.getSharedPreferences("speaker_levels",0).edit().clear().apply())
                .setNegativeButton("Отмена",null).show());
    }
}
