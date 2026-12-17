package local.proskurnin.preview;

import android.content.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.service.notification.NotificationListenerService;
import java.util.*;
import org.json.*;

/** Optional MediaSession access. No notification data is requested, inspected or stored. */
public final class WatchSessionService extends NotificationListenerService {
    static final String OPT="watch_sessions_enabled", KEY="watch_sessions_v1";
    private final HandlerThread thread=new HandlerThread("cinema-sessions");
    private Handler worker;
    private SharedPreferences prefs;
    private MediaSessionManager manager;
    private volatile boolean connected;
    private boolean subscribed;
    private final Map<MediaSession.Token,Observer> observers=new HashMap<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions=this::sync;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(p,k)->{
        if(OPT.equals(k))worker.post(this::configure);
    };
    @Override public void onCreate(){
        super.onCreate();thread.start();worker=new Handler(thread.getLooper());
        prefs=getSharedPreferences("preview",0);manager=getSystemService(MediaSessionManager.class);
        prefs.registerOnSharedPreferenceChangeListener(changed);
    }
    @Override public void onListenerConnected(){connected=true;worker.post(this::configure);}
    @Override public void onListenerDisconnected(){connected=false;worker.post(this::detach);}
    @Override public void onDestroy(){
        connected=false;prefs.unregisterOnSharedPreferenceChangeListener(changed);
        worker.post(this::detach);thread.quitSafely();super.onDestroy();
    }
    private boolean enabled(){return connected&&prefs.getBoolean(OPT,false);}
    private void configure(){
        detach();
        if(!enabled()||manager==null)return;
        ComponentName component=new ComponentName(this,WatchSessionService.class);
        try{
            manager.addOnActiveSessionsChangedListener(sessions,component,worker);
            subscribed=true;
            sync(manager.getActiveSessions(component));
        }catch(RuntimeException denied){detach();}
    }
    private void detach(){
        if(subscribed)try{manager.removeOnActiveSessionsChangedListener(sessions);}catch(RuntimeException ignored){}
        subscribed=false;
        for(Observer o:observers.values())o.close();
        observers.clear();
    }
    private void sync(List<MediaController> active){
        if(!enabled()||!subscribed)return;
        Set<MediaSession.Token> live=new HashSet<>();
        if(active!=null)for(MediaController c:active){
            if(!CinemaPackages.known(c.getPackageName()))continue;
            MediaSession.Token token=c.getSessionToken();live.add(token);
            if(observers.containsKey(token))continue;
            Observer observer=new Observer(c);observers.put(token,observer);
            try{c.registerCallback(observer,worker);observer.read();}catch(RuntimeException ignored){observer.close();}
        }
        Iterator<Map.Entry<MediaSession.Token,Observer>> it=observers.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<MediaSession.Token,Observer> e=it.next();
            if(!live.contains(e.getKey())){e.getValue().close();it.remove();}
        }
    }
    private final class Observer extends MediaController.Callback {
        final MediaController controller;
        boolean closed;
        String playing="";
        long lastUpdate=-1,lastWrite;
        final Runnable poll=this::read;
        Observer(MediaController c){controller=c;}
        void close(){closed=true;worker.removeCallbacks(poll);try{controller.unregisterCallback(this);}catch(RuntimeException ignored){}}
        @Override public void onSessionDestroyed(){close();}
        @Override public void onPlaybackStateChanged(PlaybackState state){read();}
        @Override public void onMetadataChanged(MediaMetadata data){read();}
        void read(){
            worker.removeCallbacks(poll);
            if(closed||!enabled())return;
            try{
                PlaybackState state=controller.getPlaybackState();
                MediaMetadata meta=controller.getMetadata();
                if(state==null||meta==null)return;
                String title=meta.getString(MediaMetadata.METADATA_KEY_TITLE);
                if(title==null)title=meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                if(title==null||title.trim().isEmpty())return;
                boolean active=state.getState()==PlaybackState.STATE_PLAYING && state.getPlaybackSpeed()>0;
                boolean finishing=title.equals(playing)&&(state.getState()==PlaybackState.STATE_PAUSED||
                        state.getState()==PlaybackState.STATE_STOPPED);
                long now=SystemClock.elapsedRealtime(),update=state.getLastPositionUpdateTime();
                if(active)worker.postDelayed(poll,30000);
                if(!active&&!finishing){playing="";return;}
                if(active&&title.equals(playing)&&now-lastWrite<15000)return;
                if(!playing.isEmpty()&&!playing.equals(title)&&update==lastUpdate)return;
                playing=active?title:"";
                PlaybackSample sample=PlaybackSample.capture(title,state.getPosition(),
                    meta.getLong(MediaMetadata.METADATA_KEY_DURATION),update,now,System.currentTimeMillis());
                if(sample==null||update==lastUpdate)return;
                save(controller.getPackageName(),sample);
                lastUpdate=update;lastWrite=now;
            }catch(RuntimeException|JSONException ignored){/* An unavailable session has no evidence. */}
        }
    }
    private void save(String pkg,PlaybackSample s)throws JSONException{
        JSONObject item=new JSONObject().put("package",pkg).put("title",s.title).put("source","session")
            .put("position",s.position).put("duration",s.duration).put("reported_at",s.reported)
            .put("certainty","reported_playback");
        String day=LocalWatchStore.date(item);
        if(day.isEmpty())return;
        item.put("day",day);
        JSONArray old=new JSONArray(prefs.getString(KEY,"[]")),fresh=new JSONArray();
        for(int i=Math.max(0,old.length()-999);i<old.length();i++){
            JSONObject r=old.optJSONObject(i);
            if(r==null)continue;
            if(day.equals(r.optString("day"))&&pkg.equals(r.optString("package"))&&s.title.equals(r.optString("title"))
                    && s.duration==r.optLong("duration")){
                if(r.optLong("reported_at")>s.reported)return;
                continue;
            }
            fresh.put(r);
        }
        String serialized=fresh.put(item).toString();
        synchronized(LocalWatchStore.WRITE_LOCK){
            if(enabled())prefs.edit().putString(KEY,serialized).apply();
        }
    }
}
