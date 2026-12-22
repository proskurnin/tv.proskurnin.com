package local.proskurnin.ninopanel;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Read-only, signature-protected readiness check. Never prompts or powers down. */
public final class PowerStatus extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String arg,Bundle extras){
        Context c=getContext();
        c.enforceCallingPermission("local.proskurnin.permission.REMOTE_AI","Signed launcher only");
        Bundle b=new Bundle();
        if(("ready".equals(method)||"powerTime".equals(method)) && "local.proskurnin.preview".equals(getCallingPackage())
                && c.getSharedPreferences("setup",0).getBoolean("enabled",false)){
            long id=android.os.Binder.clearCallingIdentity();
            try { if("powerTime".equals(method))b.putLong("time",LocalPower.powerTime(c));
                  else b.putBoolean("ready",LocalPower.check(c,new TvKey(false),false)); }
            catch(Exception ignored){} finally {android.os.Binder.restoreCallingIdentity(id);}
        }
        return b;
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){return 0;}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){return 0;}
}
