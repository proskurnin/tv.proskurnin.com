package local.proskurnin.preview;

import android.content.*;
import android.media.*;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;
import static local.proskurnin.preview.DynamicsPolicy.*;

/** Optional output mix on the verified Sber firmware. No capture and no stream volume writes. */
final class SberDynamics extends BroadcastReceiver {
    private static final String PREF="sber_dynamics_v1", TAG="ProskurninDynamics";
    private static final String TRIAL="local.proskurnin.preview.DYNAMICS_TRIAL";
    private final HomeKeyService home;
    private final AudioManager audio;
    private final HandlerThread thread=new HandlerThread("speaker-dynamics");
    private final Handler work;
    private final SharedPreferences prefs;
    private boolean trial, closed, watching;
    private volatile String status="выкл";
    private DynamicsProcessing effect; // owned only by work
    private final Runnable expire=()->{
        if (trial) select(false,false);
    };

    static boolean supported(Context c) {
        return allowed(PanelSleep.supported(c),Build.VERSION.SDK_INT,Build.VERSION.INCREMENTAL);
    }
    static String state() {
        HomeKeyService service=HomeKeyService.current;
        return service==null || service.dynamics==null ? "нужна служба Home" : service.dynamics.status;
    }

    SberDynamics(HomeKeyService service) {
        home=service;
        prefs=home.getSharedPreferences("preview",0);
        audio=home.getSystemService(AudioManager.class);
        thread.start();
        work=new Handler(thread.getLooper());
        // Only the authorized diagnostic shell can request a fixed, nonpersistent trial.
        home.registerReceiver(this,new IntentFilter(TRIAL),"android.permission.DUMP",home.handler);
        if (prefs.getBoolean(PREF,false)) select(true,false);
    }

    private final AudioDeviceCallback routes=new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { refresh(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { refresh(); }
    };
    private final BroadcastReceiver power=new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Override public void onReceive(Context c, Intent i) {
        if (TRIAL.equals(i.getAction()) && !closed && !watching && audio!=null && audio.isMusicActive()
                && AppVolume.speakers(home,audio) && panelOn()) {
            select(true,true);
            setResultCode(1);
        }
    }

    private boolean panelOn() {
        return Settings.Global.getInt(home.getContentResolver(),PanelSleep.PANEL,-1)==1;
    }
    private final android.database.ContentObserver panel=new android.database.ContentObserver(null) {
        @Override public void onChange(boolean self) { home.handler.post(SberDynamics.this::refresh); }
    };

    void select(boolean enable, boolean temporary) {
        if (closed) return;
        home.handler.removeCallbacks(expire);
        trial=enable && temporary;
        prefs.edit().putBoolean(PREF,enable && !temporary).apply();
        if (enable && !watching) {
            try {
                IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_OFF);
                f.addAction(Intent.ACTION_SCREEN_ON);
                home.registerReceiver(power,f);
                home.getContentResolver().registerContentObserver(Settings.Global.getUriFor(PanelSleep.PANEL),false,panel);
                audio.registerAudioDeviceCallback(routes,home.handler);
                watching=true;
            } catch (RuntimeException unavailable) {
                unwatch();
                failed("observer");
                return;
            }
        }
        if (!enable && watching) unwatch();
        if (trial) home.handler.postDelayed(expire,TRIAL_MS);
        refresh();
    }

    private void unwatch() {
        watching=false;
        try { home.unregisterReceiver(power); } catch (RuntimeException ignored) {}
        try { home.getContentResolver().unregisterContentObserver(panel); } catch (RuntimeException ignored) {}
        try { audio.unregisterAudioDeviceCallback(routes); } catch (RuntimeException ignored) {}
    }
    private volatile int revision;
    private void refresh() {
        if (closed) return;
        int request=++revision;
        boolean selected=watching, timed=trial;
        status=selected ? "проверка" : "выкл";
        work.post(()->{
            if (request!=revision) return;
            try {
                if (!selected || !ready()) {
                    release();
                    if (request==revision) status=selected ? "ожидание динамиков" : "выкл";
                    return;
                }
                if (effect==null) attach(request);
                if (request!=revision) return;
                if (effect==null || !effect.hasControl() || !effect.getEnabled())
                    throw new IllegalStateException("not active");
                status=timed ? "проба 30 с" : "вкл";
            } catch (RuntimeException | LinkageError e) {
                release();
                home.handler.post(()->{ if (request==revision) failed(e.getClass().getSimpleName()); });
            }
        });
    }
    private boolean ready() {
        return run(true,home.getSystemService(PowerManager.class).isInteractive(),panelOn(),
                AppVolume.speakers(home,audio));
    }

    private void attach(int request) {
        DynamicsProcessing.Mbc mbc=new DynamicsProcessing.Mbc(true,true,1);
        mbc.setBand(0,new DynamicsProcessing.MbcBand(true,22000f,ATTACK,RELEASE,RATIO,
                THRESHOLD,KNEE,-90f,1f,0f,GAIN));
        DynamicsProcessing.Limiter limiter=new DynamicsProcessing.Limiter(true,true,0,2f,110f,10f,PEAK,0f);
        DynamicsProcessing.Config config=new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,2,false,0,true,1,false,0,true)
                .setPreferredFrameDuration(10f).setInputGainAllChannelsTo(0f)
                .setMbcAllChannelsTo(mbc).setLimiterAllChannelsTo(limiter).build();
        // Output mix (session 0) is a legacy path. Do not take control from another client.
        effect=new DynamicsProcessing(-1,0,config);
        if (!effect.hasControl() || effect.getChannelCount()!=2)
            throw new IllegalStateException("control");
        for (int channel=0; channel<2; channel++) {
            DynamicsProcessing.MbcBand b=effect.getMbcBandByChannelIndex(channel,0);
            DynamicsProcessing.Limiter l=effect.getLimiterByChannelIndex(channel);
            if (!b.isEnabled() || b.getThreshold()!=THRESHOLD || b.getRatio()!=RATIO
                    || b.getPostGain()!=GAIN || !l.isEnabled() || l.getThreshold()!=PEAK)
                throw new IllegalStateException("readback");
        }
        effect.setControlStatusListener((owner,control)->{
            if (!control && owner==effect) lost(owner);
        });
        effect.setEnableStatusListener((owner,enabled)->{
            if (!enabled && owner==effect) lost(owner);
        });
        if (request!=revision || !ready()) { release(); return; }
        if (effect.setEnabled(true)!=AudioEffect.SUCCESS || !effect.getEnabled())
            throw new IllegalStateException("enable");
        Log.i(TAG,"active stereo, compression and limiter verified");
    }
    private void lost(AudioEffect owner) {
        int request=revision;
        release();
        home.handler.post(()->{ if (request==revision) failed("control"); });
    }
    private void failed(String reason) {
        if (closed) return;
        select(false,false);
        Log.w(TAG,"unavailable: "+reason);
        Toast.makeText(home,"Обработка звука недоступна. Режим выключен.",Toast.LENGTH_LONG).show();
    }
    private void release() {
        DynamicsProcessing old=effect;
        effect=null;
        if (old==null) return;
        try { if (old.hasControl()) old.setEnabled(false); } catch (RuntimeException ignored) {}
        try { old.release(); } catch (RuntimeException ignored) {}
        Log.i(TAG,"released");
    }
    void close() {
        closed=true;
        revision++;
        home.handler.removeCallbacks(expire);
        if (watching) unwatch();
        home.unregisterReceiver(this);
        work.post(this::release);
        thread.quitSafely();
    }
}
