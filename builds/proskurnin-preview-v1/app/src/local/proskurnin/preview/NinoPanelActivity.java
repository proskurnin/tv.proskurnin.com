package local.proskurnin.preview;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Xiaomi panel only. Never intercept Power or request system sleep. */
public final class NinoPanelActivity extends Activity implements ServiceConnection {
    private static final String HELPER="local.proskurnin.ninopanel";
    static final String KEEP="nino_keep_wifi";
    static boolean supported(Context c) {
        return UniversalProfile.enabled(c) && "MiTV-MSSP1".equals(Build.MODEL)
                && "nino".equals(Build.DEVICE) && "5925".equals(Build.VERSION.INCREMENTAL);
    }
    static boolean available(Context c) {
        PackageManager pm=c.getPackageManager();
        return supported(c) && pm.checkSignatures(c.getPackageName(),HELPER)==PackageManager.SIGNATURE_MATCH
                && pm.checkPermission("android.permission.WRITE_SECURE_SETTINGS",HELPER)==PackageManager.PERMISSION_GRANTED;
    }
    static boolean enabled(Context c) {
        return available(c) && PanelSleep.prefs(c).getBoolean(KEEP,false);
    }
    static final String TIMER="nino_poweroff_minutes";
    private static final String TEST="nino_next_sleep_test";
    static int period(SharedPreferences prefs){
        return PanelSleepPolicy.ninoPeriod(prefs.getInt(TIMER,0),prefs.getInt(TEST,0));
    }
    static void select(SharedPreferences prefs,int minutes){
        SharedPreferences.Editor edit=prefs.edit();
        if(PanelSleepPolicy.testPeriod(minutes))edit.putInt(TEST,minutes);
        else edit.remove(TEST).putInt(TIMER,minutes);
        edit.apply();
    }
    static boolean ready(Context c){
        try{
            if(!available(c))return false;
            Bundle result=c.getContentResolver().call(android.net.Uri.parse("content://"+HELPER+".status"),"ready",null,null);
            return result!=null && result.getBoolean("ready",false);
        }catch(RuntimeException missing){return false;}
    }
    private int minutes;
    private long deadline,lastAck;
    private boolean bound, registered, entered;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable timeout=()->leave("Помощник панели не ответил");
    private Messenger helper;
    private int picture(){return Settings.Global.getInt(getContentResolver(),PanelSleep.PANEL,-1);}
    private boolean safe(){
        return !isFinishing() && hasWindowFocus() && enabled(this)
                && getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(AudioManager.class).isMusicActive();
    }
    private boolean listening, pausing;
    private final AudioManager.AudioPlaybackCallback audioChanges=new AudioManager.AudioPlaybackCallback(){
        @Override public void onPlaybackConfigChanged(java.util.List<android.media.AudioPlaybackConfiguration> configs){
            if(!listening || !bound || pausing || !hasWindowFocus() || picture()!=0 || !NinoPower.playing(NinoPanelActivity.this))return;
            pausing=true;
            if(!NinoPower.pause(NinoPanelActivity.this)){leave(null);return;}
            main.postDelayed(()->{
                pausing=false;
                if(bound && NinoPower.playing(NinoPanelActivity.this))leave("Не удалось поставить на паузу");
            },800);
        }
    };
    private final ContentObserver observer=new ContentObserver(main){
        @Override public void onChange(boolean self){if(entered && picture()!=0){
            if(picture()==1 && hasWindowFocus() && getIntent().hasExtra("powerStart")){
                try{startActivity(new Intent(NinoPanelActivity.this,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));}
                catch(RuntimeException unavailable){}
            }
            leave(null);
        }}
    };
    private final Messenger replies=new Messenger(new Handler(Looper.getMainLooper(),msg->{
        if(!bound)return true;
        if(msg.what==4){TvPresence.panelFailed();leave("Не удалось полностью выключить ТВ");return true;}
        main.removeCallbacks(timeout);
        if(msg.what!=1 || !safe() || picture()!=0){leave("Сон с сетью остановлен");return true;}
        lastAck=SystemClock.elapsedRealtime();
        if(!entered){
            entered=true;
            deadline=PanelSleepPolicy.deadline(lastAck,minutes);
            if(PanelSleepPolicy.testPeriod(minutes))PanelSleep.prefs(this).edit().remove(TEST).apply();
            TvPresence.panelStart(this,lastAck,minutes);
            NinoPower.entered(getIntent().getLongExtra("powerStart",-1));
            if(deadline>0)main.postDelayed(this::prepareOff,deadline-lastAck);
        }
        main.postDelayed(this::request,10000);
        return true;
    }));

    private boolean due(){
        return bound && entered && safe() && PanelSleepPolicy.due(SystemClock.elapsedRealtime(),
                deadline,lastAck,entered,picture()==0,true,false);
    }
    private void prepareOff(){
        if(!due()){leave(null);return;}
        new Thread(()->{
            TvPresence.panelOff();
            main.post(()->{
                if(!due()){leave(null);return;}
                Message off=Message.obtain(null,3);
                off.replyTo=replies;
                try{helper.send(off);}catch(RemoteException lost){TvPresence.panelFailed();leave(null);}
            });
        },"nino-prepare").start();
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null || !enabled(this) || picture()!=1){finish();return;}
        boolean fromPower=getIntent().hasExtra("powerStart");
        if(fromPower){
            if(!NinoPower.accept(getIntent().getLongExtra("powerStart",-1))){finish();return;}
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK));
        }
        minutes=period(PanelSleep.prefs(this));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView hint=new TextView(this);
        hint.setGravity(Gravity.CENTER);
        hint.setText("Сон с сетью · OK или «Назад» вернут изображение");
        if(fromPower)hint.setText("");
        setContentView(hint);
        getContentResolver().registerContentObserver(Settings.Global.getUriFor(PanelSleep.PANEL),false,observer);
        registered=true;
        main.postDelayed(timeout,8000);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!registered || isFinishing())return;
        if(!focus){leave(null);return;}
        bindWhenReady();
    }
    private void bindWhenReady(){
        if(bound || !registered || isFinishing())return;
        if(getIntent().hasExtra("powerStart")){
            long delay=NinoPower.panelDelay(getIntent().getLongExtra("powerStart",-1));
            if(delay<0){leave(null);return;}
            if(delay>0){main.postDelayed(this::bindWhenReady,delay);return;}
        }
        if(!safe()){leave("Поставьте воспроизведение на паузу");return;}
        try{
            getSystemService(AudioManager.class).registerAudioPlaybackCallback(audioChanges,main);
            listening=true;
            bound=bindService(new Intent().setClassName(HELPER,HELPER+".PanelService"),this,BIND_AUTO_CREATE);
        }catch(SecurityException denied){bound=false;}
        if(!bound)leave("Помощник панели недоступен");
    }
    @Override public void onServiceConnected(ComponentName name,IBinder binder){
        if(!bound || entered){leave(null);return;}
        helper=new Messenger(binder);
        request();
    }
    private void request(){
        if(!bound || !safe() || picture()!=(entered?0:1)){leave(null);return;}
        main.removeCallbacks(timeout);
        main.postDelayed(timeout,6000);
        Message message=Message.obtain(null,entered?2:1);
        message.arg1=minutes;
        message.replyTo=replies;
        try{helper.send(message);}catch(RemoteException e){leave(null);}
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0)leave(null);
        return event.getKeyCode()!=KeyEvent.KEYCODE_POWER || super.dispatchKeyEvent(event);
    }
    @Override public void onServiceDisconnected(ComponentName name){leave(null);}
    private void leave(String warning){
        main.removeCallbacksAndMessages(null);
        if(listening){
            listening=false;
            getSystemService(AudioManager.class).unregisterAudioPlaybackCallback(audioChanges);
        }
        if(registered){registered=false;getContentResolver().unregisterContentObserver(observer);}
        if(bound){bound=false;unbindService(this);}
        if(entered){entered=false;TvPresence.panelEnd();HomeKeyService.panelAwake();}
        if(warning!=null)Toast.makeText(this,warning,Toast.LENGTH_LONG).show();
        if(!isFinishing())finish();
    }
    @Override protected void onPause(){leave(null);super.onPause();}
    @Override protected void onDestroy(){leave(null);super.onDestroy();}
}
