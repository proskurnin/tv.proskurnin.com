package local.proskurnin.preview;

import android.content.*;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;

/** One bounded check inside the ordered screen-off broadcast on nino 5925. */
final class NinoPower {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static NinoPower pending;
    private final long started=SystemClock.elapsedRealtime(), wall=System.currentTimeMillis();
    private final Context app;
    private final Runnable fallback;
    private BroadcastReceiver.PendingResult broadcast;
    private long wokeAt, screenOnAt, firmwareAt;
    private boolean observing;
    // Timing hint only. This broadcast cannot start sleep or authorize a wake.
    private final BroadcastReceiver firmware=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(pending==NinoPower.this && launching && firmwareAt==0 && !isInitialStickyBroadcast()
                    && "com.mediatek.poweron.action".equals(intent.getAction())){
                firmwareAt=SystemClock.elapsedRealtime();
                android.util.Log.i("NinoPower","Firmware ready ms="+(firmwareAt-wokeAt));
            }
        }
    };
    private final Runnable openWindow=this::openAfterWake;
    private final Runnable timeout=()->finish(false);
    private PowerManager.WakeLock transition;
    private boolean launching, accepted;

    private NinoPower(Context c, BroadcastReceiver.PendingResult result,Runnable off){
        app=c; broadcast=result; fallback=off;
    }
    private static boolean eligible(Context c, boolean interactive){
        return NinoPanelActivity.enabled(c)
            && Settings.Global.getInt(c.getContentResolver(),PanelSleep.PANEL,-1)==1
            && c.getSystemService(PowerManager.class).isInteractive()==interactive;
    }
    static boolean playing(Context c){return c.getSystemService(AudioManager.class).isMusicActive();}
    static boolean pause(Context c){
        try{
            AudioManager audio=c.getSystemService(AudioManager.class);
            for(int action:new int[]{android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP})
                audio.dispatchMediaKeyEvent(new android.view.KeyEvent(action,android.view.KeyEvent.KEYCODE_MEDIA_PAUSE));
            return true;
        }catch(RuntimeException denied){return false;}
    }
    private long pauseAt=-1;
    private boolean quiet(Runnable retry){
        long now=SystemClock.elapsedRealtime();
        if(!playing(app)){pauseAt=-1;return true;}
        if(pauseAt<0){
            pauseAt=now;
            if(!pause(app)){finish(false);return false;}
        }
        if(PanelSleepPolicy.waitForPause(now-pauseAt))MAIN.postDelayed(retry,100);
        else finish(false);
        return false;
    }
    static boolean begin(Context c,BroadcastReceiver receiver,Runnable off){
        if(!NinoPanelActivity.supported(c))return false;
        if(pending!=null){pending.finish(true);return false;}
        if(!eligible(c,false))return false;
        NinoPower check=new NinoPower(c,receiver.goAsync(),off);
        pending=check;
        MAIN.postDelayed(check.timeout,PanelSleepPolicy.REASON_TIMEOUT_MS);
        new Thread(check::read,"nino-reason").start();
        return true;
    }
    private void read(){
        long time=0;
        try{
            Bundle b=app.getContentResolver().call(Uri.parse("content://local.proskurnin.ninopanel.status"),
                    "powerTime",null,null);
            if(b!=null)time=b.getLong("time",0);
        }catch(RuntimeException unavailable){}
        final long stamp=time;
        android.util.Log.i("NinoPower","Power check ms="+(SystemClock.elapsedRealtime()-started)
                +" matched="+(stamp>0));
        MAIN.post(()->launch(stamp));
    }
    private void launch(long stamp){
        if(pending!=this)return;
        if(!PanelSleepPolicy.powerSleep(stamp,wall,SystemClock.elapsedRealtime()-started) || !eligible(app,false)){
            finish(false); return;
        }
        if(!quiet(()->launch(stamp)))return;
        launching=true;
        try{
            // On 5925 the task is paused before onCreate if launched while asleep.
            // Wake first, then hand off to the focused FLAG_KEEP_SCREEN_ON window.
            PowerManager pm=app.getSystemService(PowerManager.class);
            transition=pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK |
                    PowerManager.ACQUIRE_CAUSES_WAKEUP,"Proskurnin:NinoPower");
            transition.setReferenceCounted(false);
            app.registerReceiver(firmware,new IntentFilter("com.mediatek.poweron.action"));
            observing=true;
            wokeAt=SystemClock.elapsedRealtime();
            transition.acquire(3500);
            MAIN.removeCallbacks(timeout);
            MAIN.postDelayed(timeout,3500);
            if(!eligible(app,true)){
                android.util.Log.w("NinoPower","Wake unavailable");
                finish(false);
                return;
            }
            // SCREEN_ON is queued behind the ordered SCREEN_OFF. Let firmware
            // restore its picture setting before requesting panel-only sleep.
            releaseBroadcast();
            android.util.Log.i("NinoPower","Power sleep confirmed");
        }catch(RuntimeException denied){finish(false);}
    }
    // On a cold boot BootHelperEmptyActivity can take focus after wake.
    // Do not create the panel window until SCREEN_ON has settled.
    private void openAfterWake(){
        if(pending!=this)return;
        long delay=PanelSleepPolicy.panelDelay(wokeAt,screenOnAt,SystemClock.elapsedRealtime());
        if(delay<0 || !eligible(app,true)){finish(false);return;}
        if(!quiet(openWindow))return;
        if(delay>0){MAIN.postDelayed(openWindow,delay);return;}
        try{
            app.startActivity(new Intent(app,NinoPanelActivity.class)
                    .putExtra("powerStart",wokeAt).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        }catch(RuntimeException denied){finish(false);}
    }
    static boolean accept(long token){
        NinoPower p=pending;
        if(p==null || !p.launching || p.screenOnAt==0 || !PanelSleepPolicy.powerWindow(token,p.wokeAt,
                SystemClock.elapsedRealtime(),p.accepted) || !eligible(p.app,true) || playing(p.app))return false;
        p.accepted=true;
        // The focused black window now holds FLAG_KEEP_SCREEN_ON. Only extend
        // the handoff deadline, never the wake lock or token acceptance window.
        MAIN.removeCallbacks(p.timeout);
        MAIN.postDelayed(p.timeout,Math.max(1,6000-(SystemClock.elapsedRealtime()-p.wokeAt)));
        return true;
    }
    static void entered(long token){
        if(pending!=null && pending.accepted && pending.wokeAt==token)pending.finish(true);
    }
    static boolean screenOn(){
        if(pending==null)return false;
        if(pending.launching){
            if(pending.screenOnAt==0){
                pending.screenOnAt=SystemClock.elapsedRealtime();
                MAIN.post(pending.openWindow);
            }
            return true;
        }
        pending.finish(true);
        return false;
    }
    static long panelDelay(long token){
        NinoPower p=pending;
        if(p==null || !p.accepted || p.wokeAt!=token)return -1;
        return PanelSleepPolicy.firmwareDelay(p.wokeAt,p.firmwareAt,SystemClock.elapsedRealtime());
    }
    private void releaseBroadcast(){
        BroadcastReceiver.PendingResult result=broadcast;
        broadcast=null;
        if(result!=null)result.finish();
    }
    private void finish(boolean success){
        if(pending!=this)return;
        pending=null;
        MAIN.removeCallbacks(timeout);
        MAIN.removeCallbacks(openWindow);
        if(observing){observing=false;app.unregisterReceiver(firmware);}
        try{
            if(transition!=null && transition.isHeld())transition.release();
            if(!success)fallback.run();
        }
        finally{releaseBroadcast();}
    }
}
