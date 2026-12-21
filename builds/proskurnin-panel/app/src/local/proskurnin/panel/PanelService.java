package local.proskurnin.panel;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.*;

/** One signed launcher binding. No setting name, arbitrary values or durations from IPC. */
public final class PanelService extends Service {
    private int generation;
    private boolean held;
    private boolean authorized(int uid) {
        try {
            PackageManager pm = getPackageManager();
            return Restore.supported() && uid == pm.getApplicationInfo("local.proskurnin.preview", 0).uid
                    && pm.checkSignatures(uid, android.os.Process.myUid()) == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }
    @Override public IBinder onBind(Intent i) {
        int current = ++generation;
        return new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            if (current != generation || !authorized(msg.sendingUid) || msg.replyTo == null) return true;
            try {
                if (msg.what == 3 && held) {
                    boolean prepared = UpdateActivity.prepare(this, msg.getData());
                    if (prepared) held = false;
                    msg.replyTo.send(Message.obtain(null, prepared ? 3 : 0));
                    return true;
                }
                Message reply = Message.obtain();
                if (msg.what == 4 && !held) {
                    Bundle saved = UpdateActivity.take(this, msg.getData().getString("ticket"));
                    held = saved != null && Restore.hold(this, false);
                    if (held) reply.setData(saved);
                } else {
                    held = !UpdateActivity.pending()
                            && ((msg.what == 1 && !held) || (msg.what == 2 && held))
                            && Restore.hold(this, !held);
                }
                reply.what = held ? 1 : 0;
                msg.replyTo.send(reply);
            } catch (RuntimeException | RemoteException e) { held = false; }
            if (!held) { UpdateActivity.abort(this); Restore.release(this); }
            return true;
        })).getBinder();
    }
    @Override public boolean onUnbind(Intent i) {
        generation++;
        if (held) Restore.release(this);
        held = false;
        return false;
    }
    @Override public void onDestroy() {
        if (held) Restore.release(this);
        super.onDestroy();
    }
}
