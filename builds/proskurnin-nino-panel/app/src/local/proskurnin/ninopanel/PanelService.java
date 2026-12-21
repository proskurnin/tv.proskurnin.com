package local.proskurnin.ninopanel;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.*;
import local.proskurnin.preview.PanelSleepPolicy;

/** Only a signed launcher can begin or renew a 30-second picture lease. */
public final class PanelService extends Service {
    private volatile int generation;
    private volatile boolean held;
    private volatile long deadline, lastSeen;
    private boolean attempted;

    private boolean due(int session){
        long now=SystemClock.elapsedRealtime();
        return generation==session && held && now-lastSeen<30000
                && getSharedPreferences("setup",0).getBoolean("enabled",false)
                && PanelSleepPolicy.due(now,deadline,lastSeen,held,Restore.panel(this)==0,
                    getSystemService(PowerManager.class).isInteractive(),
                    getSystemService(AudioManager.class).isMusicActive());
    }

    private void submit(int session, Messenger reply){
        if(attempted || !due(session))return;
        attempted=true;
        new Thread(()->{
            try{
                LocalPower.powerOff(this,()->due(session));
            }catch(Exception ignored){}
            // A successful shutdown ends the process. Report failure only if still awake.
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                if(session!=generation || !held)return;
                android.util.Log.w("NinoPower","shutdown not completed");
                try{reply.send(Message.obtain(null,4));}catch(RemoteException ignored){}
            },15000);
        },"nino-shutdown").start();
    }

    private boolean authorized(int uid) {
        try {
            PackageManager pm = getPackageManager();
            return Restore.supported() && uid == pm.getApplicationInfo("local.proskurnin.preview", 0).uid
                    && pm.checkSignatures(uid, android.os.Process.myUid()) == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    @Override public IBinder onBind(Intent intent) {
        final int session = ++generation;
        return new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            if (session != generation || msg.replyTo == null || !authorized(msg.sendingUid)) return true;
            if(msg.what==3){
                submit(session,msg.replyTo);
                return true;
            }
            try {
                held = msg.what == (held ? 2 : 1) && !getSystemService(AudioManager.class).isMusicActive()
                        && Restore.hold(this, !held);
                if(held){
                    lastSeen=SystemClock.elapsedRealtime();
                    if(msg.what==1){
                        deadline=PanelSleepPolicy.deadline(lastSeen,msg.arg1);
                        attempted=false;
                    }
                }
                msg.replyTo.send(Message.obtain(null, held ? 1 : 0));
            } catch (RuntimeException | RemoteException e) { held = false; }
            if (!held) Restore.release(this);
            return true;
        })).getBinder();
    }

    @Override public boolean onUnbind(Intent intent) {
        generation++;
        held = false;
        Restore.release(this);
        return false;
    }
    @Override public void onDestroy() {
        Restore.release(this);
        super.onDestroy();
    }
}
