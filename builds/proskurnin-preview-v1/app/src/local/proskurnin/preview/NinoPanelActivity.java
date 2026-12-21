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
    private static final String KEEP="nino_keep_wifi";
    static boolean supported(Context c) {
        return UniversalProfile.enabled(c) && "MiTV-MSSP1".equals(Build.MODEL)
                && "nino".equals(Build.DEVICE) && "5925".equals(Build.VERSION.INCREMENTAL);
    }
    static boolean available(Context c) {
        PackageManager pm=c.getPackageManager();
        return supported(c) && pm.checkSignatures(c.getPackageName(),HELPER)==PackageManager.SIGNATURE_MATCH
                && pm.checkPermission("android.permission.WRITE_SECURE_SETTINGS",HELPER)==PackageManager.PERMISSION_GRANTED;
    }
    private static boolean enabled(Context c) {
        return available(c) && PanelSleep.prefs(c).getBoolean(KEEP,false);
    }
    private static final String TIMER="nino_poweroff_minutes";
    private static boolean ready(Context c){
        try{
            if(!available(c))return false;
            Bundle result=c.getContentResolver().call(android.net.Uri.parse("content://"+HELPER+".status"),"ready",null,null);
            return result!=null && result.getBoolean("ready",false);
        }catch(RuntimeException missing){return false;}
    }
    static void menu(MainActivity a) {
        final Boolean[] power={null};
        android.app.AlertDialog menu=new LauncherDialogs.Builder(a).setTitle("Сон и питание · Xiaomi")
                .menu(()->new String[]{
                    enabled(a)?"Сон с сетью сейчас":"Сон с сетью · как включить",
                    available(a)?"Wi-Fi в режиме «Сон с сетью» — "+(enabled(a)?"вкл":"выкл")
                            :"Для сна с Wi-Fi нужен помощник Xiaomi",
                    power[0]==null?"Полное выключение · проверка…":power[0]?
                        "Полностью выключать через — "+PanelSleep.period(a.prefs.getInt(TIMER,0)):
                        "Полное выключение · помощник недоступен",
                    "Заставка и сон телевизора"},(d,n)->{
                    if(n==2){
                        if(Boolean.TRUE.equals(power[0]))PanelSleep.choose(a,a.prefs,TIMER);
                        else Toast.makeText(a,"Проверьте подключение помощника питания Xiaomi",Toast.LENGTH_LONG).show();
                    }else if(n==3){
                        a.openIntent(new Intent().setClassName("com.android.tv.settings",
                                "com.android.tv.settings.device.display.daydream.DaydreamActivity"));
                    }else if(n==1 && available(a)){
                        a.prefs.edit().putBoolean(KEEP,!enabled(a)).apply();
                    }else if(n==0 && enabled(a)){
                        int duration=a.prefs.getInt(TIMER,0);
                        if(duration!=0 && !Boolean.TRUE.equals(power[0])){
                            Toast.makeText(a,"Таймер недоступен. Проверьте помощник питания.",Toast.LENGTH_LONG).show();
                            return;
                        }
                        new LauncherDialogs.Builder(a).setTitle("Сон с сетью")
                                .setMessage("Экран погаснет, Android и Wi-Fi продолжат работать. Расход энергии выше. Для выхода нажмите OK или «Назад». Power включает обычный режим сна.\nПолное выключение — "+PanelSleep.period(duration))
                                .setNegativeButton("Отмена",null)
                                .setPositiveButton("Погасить экран",(dialog,which)->{
                                    a.closeMenus();
                                    a.startActivity(new Intent(a,NinoPanelActivity.class));
                                }).show();
                    }else{
                        new LauncherDialogs.Builder(a).setTitle("Сон с сетью")
                                .setMessage(available(a)?"Включите Wi-Fi в этом разделе, затем выберите «Сон с сетью сейчас». Кнопка Power работает как обычно."
                                    :"Для отключения подсветки нужен отдельный помощник панели Xiaomi с системным разрешением. Обычный сон телевизора может отключить Wi-Fi.")
                                .setNegativeButton("Назад",null).show();
                    }
                }).setNegativeButton("Назад",null).show();
        new Thread(()->{
            boolean ok=ready(a);
            a.runOnUiThread(()->{
                if(menu.isShowing() && !a.isDestroyed()){
                    power[0]=ok;
                    LauncherDialogs.refresh(menu);
                }
            });
        },"nino-power-check").start();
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
    private final ContentObserver observer=new ContentObserver(main){
        @Override public void onChange(boolean self){if(entered && picture()!=0)leave(null);}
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
            if(minutes==2 || minutes==5)PanelSleep.prefs(this).edit().remove(TIMER).apply();
            TvPresence.panelStart(this,lastAck,minutes);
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
        minutes=PanelSleep.prefs(this).getInt(TIMER,0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView hint=new TextView(this);
        hint.setGravity(Gravity.CENTER);
        hint.setText("Сон с сетью · OK или «Назад» вернут изображение");
        setContentView(hint);
        getContentResolver().registerContentObserver(Settings.Global.getUriFor(PanelSleep.PANEL),false,observer);
        registered=true;
        main.postDelayed(timeout,8000);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!registered || isFinishing())return;
        if(!focus){leave(null);return;}
        if(bound)return;
        if(!safe()){leave("Поставьте воспроизведение на паузу");return;}
        try{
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
        if(registered){registered=false;getContentResolver().unregisterContentObserver(observer);}
        if(bound){bound=false;unbindService(this);}
        if(entered){entered=false;TvPresence.panelEnd();HomeKeyService.panelAwake();}
        if(warning!=null)Toast.makeText(this,warning,Toast.LENGTH_LONG).show();
        if(!isFinishing())finish();
    }
    @Override protected void onPause(){leave(null);super.onPause();}
    @Override protected void onDestroy(){leave(null);super.onDestroy();}
}
