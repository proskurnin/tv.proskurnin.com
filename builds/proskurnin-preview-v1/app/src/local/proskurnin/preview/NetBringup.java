package local.proskurnin.preview;

import android.content.*;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Process-wide observation owned by TvPresence; never retains an Activity. */
final class NetBringup extends BroadcastReceiver {
    static volatile NetBringup current;
    final Handler main=new Handler(Looper.getMainLooper());
    final Context prefsContext;
    final WifiManager wifi;
    final ConnectivityManager cm;
    final SharedPreferences prefs;
    private volatile NetBringupPolicy plan;
    private volatile boolean ready;
    private String state="";
    private boolean saved, lastWifi;
    private long nextLookup;
    private long[] result;
    private final Runnable poll=()->sample(null);
    private final java.util.concurrent.ExecutorService lookup=java.util.concurrent.Executors.newSingleThreadExecutor();

    NetBringup(Context app){
        prefsContext=app;
        wifi=app.getSystemService(WifiManager.class);
        cm=app.getSystemService(ConnectivityManager.class);
        prefs=app.getSharedPreferences("net_bringup",0);
        lastWifi=prefs.getBoolean("last_wifi",false);
        IntentFilter f=new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
        try{app.registerReceiver(this,f);}catch(RuntimeException unavailable){/* poll still works */}
        current=this;
    }

    private long[][] history(boolean lan){
        try{
            JSONArray rows=new JSONArray(prefs.getString(lan?"lan_times":"times","[]"));
            long[][] data=new long[Math.min(rows.length(),5)][5];
            for(int i=0;i<data.length;i++)for(int j=0;j<5;j++)
                data[i][j]=Math.max(0,Math.min(86400000L,rows.getJSONArray(i).getLong(j)));
            return data;
        }catch(Exception ignored){return new long[0][5];}
    }
    private void remember(boolean lan){
        try{
            JSONArray rows=new JSONArray(prefs.getString(lan?"lan_times":"times","[]"));
            while(rows.length()>=5)rows.remove(0);
            rows.put(new JSONArray(result));
            prefs.edit().putString(lan?"lan_times":"times",rows.toString()).apply();
        }catch(Exception ignored){}
    }

    void begin(long now){
        result=null;
        ready=false;
        saved=lastWifi;
        state="";
        plan=new NetBringupPolicy(now,history(false));
        nextLookup=0;
        sample(null);
    }
    void stop(){
        main.removeCallbacks(poll);
        plan=null;
        ready=false;
        result=null;
    }
    private void checkSaved(){
        NetBringupPolicy session=plan;
        if(session==null||session.done||wifi==null)return;
        nextLookup=SystemClock.elapsedRealtime()+5000;
        lookup.execute(()->{
            try{
                List<WifiConfiguration> list=wifi.getConfiguredNetworks();
                if(list==null)return;
                boolean any=!list.isEmpty();
                main.post(()->{
                    if(plan!=session||session.done)return;
                    saved=any;
                    sample(null);
                });
            }catch(RuntimeException ignored){} // restricted firmware: rely on last transport
        });
    }
    @Override public void onReceive(Context context,Intent i){
        if(plan==null||plan.done)return;
        String action=i.getAction();
        if(WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)&&
                i.getIntExtra(WifiManager.EXTRA_WIFI_STATE,-1)==WifiManager.WIFI_STATE_ENABLED)checkSaved();
        sample(i);
    }
    private NetworkCapabilities caps(){
        try{return cm.getNetworkCapabilities(cm.getActiveNetwork());}
        catch(RuntimeException unavailable){return null;}
    }
    private boolean validated(NetworkCapabilities c){
        return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    private boolean hasAddress(Network network){
        LinkProperties link=network==null?null:cm.getLinkProperties(network);
        if(link!=null)for(LinkAddress address:link.getLinkAddresses()){
            java.net.InetAddress ip=address.getAddress();
            if(!ip.isAnyLocalAddress()&&!ip.isLoopbackAddress()&&!ip.isLinkLocalAddress())return true;
        }
        return false;
    }
    private int ethernetStage(NetworkCapabilities active){
        NetworkInfo info=null;
        try{info=cm.getNetworkInfo(ConnectivityManager.TYPE_ETHERNET);}
        catch(RuntimeException unavailable){/* Wi-Fi only firmware */}
        boolean ethernet=active!=null&&active.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        if(!ethernet&&(info==null||!info.isConnectedOrConnecting())){
            // Before DHCP, Ethernet may have a live link but no Android default network.
            if(active==null)try{
                java.net.NetworkInterface port=java.net.NetworkInterface.getByName("eth0");
                if(port!=null&&port.isUp())return NetBringupPolicy.START;
            }catch(java.net.SocketException ignored){}
            return -1;
        }
        boolean addressed=ethernet&&hasAddress(cm.getActiveNetwork());
        if(!ethernet){
            for(Network net:cm.getAllNetworks()){
                NetworkCapabilities c=cm.getNetworkCapabilities(net);
                if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)&&hasAddress(net)){
                    addressed=true;
                    break;
                }
            }
        }
        return NetBringupPolicy.wiredStage(addressed,info==null?"":info.getDetailedState().name());
    }
    boolean sample(Intent event){
        NetworkCapabilities c=caps();
        boolean valid=validated(c);
        NetBringupPolicy p=plan;
        if(p==null||p.done)return valid;
        main.removeCallbacks(poll);
        long now=SystemClock.elapsedRealtime();
        boolean wireless=c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        if(valid){
            if(!c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){
                lastWifi=wireless;
                prefs.edit().putBoolean("last_wifi",lastWifi).apply();
            }
            boolean record=p.eligible&&now>p.start&&(p.lan?
                    c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET):wireless);
            result=p.finish(now);
            android.util.Log.i("ProskurninNet","net_ready_ms="+(now-p.start));
            ready=true;
            if(record)remember(p.lan);
            return true;
        }
        try{
            int wired=ethernetStage(c);
            if(p.lan!=(wired>=0))p.transport(wired>=0,history(wired>=0));
            if(wired>=0){
                if(!p.eligible||wired!=p.stage)android.util.Log.i("ProskurninNet","LAN stage "+wired+" at "+(now-p.start)+"ms");
                p.update(now,wired,true);
            }else sampleWifi(p,now,c,wireless,event);
        }catch(Exception ignored){p.update(now,p.stage,false);}
        if(now-p.start<NetBringupPolicy.TIMEOUT)main.postDelayed(poll,p.eligible?500:1000);
        return false;
    }
    private void sampleWifi(NetBringupPolicy p,long now,NetworkCapabilities c,boolean wireless,Intent event)throws Exception{
        if(now>=nextLookup&&now-p.start<NetBringupPolicy.TIMEOUT)checkSaved();
        int mode=wifi.getWifiState();
        boolean enabled=mode==WifiManager.WIFI_STATE_ENABLED;
        boolean enabling=mode==WifiManager.WIFI_STATE_ENABLING;
        // The adapter may be temporarily absent during resume even with Wi-Fi selected.
        if(mode==WifiManager.WIFI_STATE_DISABLED)
            enabling=android.provider.Settings.Global.getInt(prefsContext.getContentResolver(),
                    android.provider.Settings.Global.WIFI_ON,0)==1;
        NetworkInfo info=event==null?null:event.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO);
        SupplicantState supp=event==null?null:event.getParcelableExtra(WifiManager.EXTRA_NEW_STATE);
        if(info!=null)state=info.getDetailedState().name();
        else if(supp!=null)state=supp.name();
        else if(state.isEmpty()||event!=null){
            NetworkInfo n=cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
            state=n==null?"":n.getDetailedState().name();
        }
        boolean linked=wireless&&cm.getLinkProperties(cm.getActiveNetwork())!=null;
        boolean starting=enabling||(!linked&&enabled&&java.net.NetworkInterface.getByName("wlan0")==null);
        boolean allowed=(enabled||enabling)&&(saved||wireless||"CONNECTED".equals(state))
                &&(c==null||!c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        int next=NetBringupPolicy.classify(starting,linked,state);
        if(allowed&&(!p.eligible||next!=p.stage))
            android.util.Log.i("ProskurninNet",NetBringupPolicy.FIELDS[next]+" at "+(now-p.start)+"ms");
        p.update(now,next,allowed);
    }
    static NetBringupPolicy view(){
        NetBringup n=current;
        return n==null?null:n.plan;
    }
    static boolean healthy(){
        NetBringup n=current;
        return n==null||n.validated(n.caps());
    }
    static void await(BooleanSupplier alive)throws InterruptedException{
        NetBringup n=current;
        if(n==null)return;
        NetBringupPolicy session=n.plan;
        if(session==null||n.ready||!session.waiting(SystemClock.elapsedRealtime()))return;
        while(!n.ready&&n.plan==session){
            if(!alive.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedException();
            long left=session.start+NetBringupPolicy.WAIT-SystemClock.elapsedRealtime();
            if(left<=0||n.validated(n.caps()))break;
            if(Looper.myLooper()==Looper.getMainLooper())throw new InterruptedException();
            Thread.sleep(Math.min(200,left));
        }
        if(n.plan!=session||!alive.getAsBoolean())throw new InterruptedException();
    }
    static void awaitIo()throws java.io.IOException{
        try{await(()->true);}
        catch(InterruptedException canceled){throw new java.io.InterruptedIOException();}
    }
    long[] report(){return result==null?null:result.clone();}
    static void attach(JSONObject h,long[] times)throws JSONException{
        if(times==null)return;
        long total=0;
        for(int i=0;i<times.length;i++){
            total+=times[i];
            h.put(NetBringupPolicy.FIELDS[i],times[i]);
        }
        h.put("net_ready_ms",total);
    }
}
