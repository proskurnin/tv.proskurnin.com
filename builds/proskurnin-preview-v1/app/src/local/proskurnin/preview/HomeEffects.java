package local.proskurnin.preview;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;
import java.util.concurrent.*;
import org.json.*;

/** Everything is drawn inside Home. No overlay permission, power command or key consumption. */
final class HomeEffects extends FrameLayout {
    private final MainActivity home;
    private final SharedPreferences prefs;
    private final HomeSounds sounds=new HomeSounds();
    private final SubscriberCard card;
    private final ArrayDeque<SubscriberCard.Event> queue=new ArrayDeque<>();
    private final ExecutorService codes=Executors.newSingleThreadExecutor();
    private final Runnable advance=this::advance;
    private final Runnable pump=this::pump;
    private int epoch;
    private boolean showing,awake;
    private final BroadcastReceiver display=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_ON.equals(i.getAction())){
                awake=true;
                home.displayChanged(true);
                focus();
            }else{
                awake=false;
                home.displayChanged(false);
                pause();
            }
        }
    };

    HomeEffects(MainActivity a){
        super(a);home=a;prefs=a.prefs;
        addView(a.screen);
        card=new SubscriberCard(a);addView(card);
        awake=a.getSystemService(PowerManager.class).isInteractive();
        IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);
        a.registerReceiver(display,f);
    }
    private boolean ready(){return home.active && awake && hasWindowFocus() && isShown();}
    void focus(){
        if(!ready()){pause();return;}
        pump();
    }
    void pause(){
        epoch++;
        removeCallbacks(advance);removeCallbacks(pump);
        if(showing&&!queue.isEmpty())queue.removeFirst();
        showing=false;card.hide();sounds.stop();
    }
    void close(){
        pause();queue.clear();codes.shutdownNow();sounds.close();
        home.unregisterReceiver(display);
    }
    void input(){
        if(showing){
            pause();
            postDelayed(pump,1200);
        }
    }
    void navigation(){if(ready()&&prefs.getBoolean("nav_sound",true))sounds.play(false);}
    private String state(String key){return prefs.getBoolean(key,true)?"вкл":"выкл";}
    void settings(){
        new LauncherDialogs.Builder(home).setTitle("Эффекты и звуки").setItems(new String[]{
            "Звуки навигации: "+state("nav_sound"),"Новый подписчик YouTube"},(dialog,n)->{
            if(n==1){subscriberSettings();return;}
            String key="nav_sound";
            prefs.edit().putBoolean(key,!prefs.getBoolean(key,true)).apply();
            if(prefs.getBoolean(key,true))sounds.play(false);
            settings();
        }).setNegativeButton("Назад",null).show();
    }
    private void reset(){
        pause();queue.clear();
        prefs.edit().remove("sub_since").remove("sub_ids").remove("youtube_attempt").apply();
    }
    void counterChanged(){reset();}
    void subscriberSettings(){
        new LauncherDialogs.Builder(home).setTitle("Новый подписчик YouTube").setItems(new String[]{
            "Публичные подписки: "+state("sub_enabled"),"Звук поздравления: "+state("sub_sound"),
            "Показать демо","Очистить историю уведомлений", "Как это работает"},(d,n)->{
            if(n<2){
                String key=n==0?"sub_enabled":"sub_sound";
                prefs.edit().putBoolean(key,!prefs.getBoolean(key,true)).apply();
                if(n==0){reset();home.fetchYoutube();}
                subscriberSettings();
            }else if(n==2){
                queue.addFirst(new SubscriberCard.Event("Алексей • Демо","",true));
                postDelayed(pump,220);
            }else if(n==3){
                new LauncherDialogs.Builder(home).setTitle("Очистить историю уведомлений?")
                    .setMessage("Следующая проверка станет начальной. Счётчик подписчиков не изменится.")
                    .setPositiveButton("Очистить",(a,b)->{reset();home.fetchYoutube();})
                    .setNegativeButton("Отмена",null).show();
            }else new LauncherDialogs.Builder(home).setTitle("Публичные подписки")
                .setMessage("Нужны включённый счётчик и доступ к YouTube на сервере. Проверка идёт вместе со счётчиком. Первый список сохраняется без поздравлений. QR открывает канал подписчика, а если адрес неизвестен — @ProskurninLife.")
                .setPositiveButton("Закрыть",null).show();
        }).setNegativeButton("Назад",null).show();
    }

    boolean enabled(){return prefs.getBoolean("youtube_enabled",true)&&prefs.getBoolean("sub_enabled",true);}
    void accept(JSONObject feed){
        if(feed==null||!enabled()||home.isDestroyed())return;
        long now=feed.optLong("as_of");
        JSONArray events=feed.optJSONArray("events");
        if(now<=0||events==null)return;
        SubscriberHistory history=new SubscriberHistory(prefs.getLong("sub_since",0),prefs.getString("sub_ids",""));
        for(int i=0;i<Math.min(events.length(),50);i++){
            JSONObject event=events.optJSONObject(i);
            if(event==null||!history.accept(event.optString("id"),event.optLong("at"),now))continue;
            if(queue.size()<50)queue.addLast(new SubscriberCard.Event(event.optString("name"),event.optString("channel"),false));
        }
        prefs.edit().putLong("sub_since",history.finish(now)).putString("sub_ids",history.ids()).apply();
        pump();
    }
    private void pump(){
        if(showing||!ready()||queue.isEmpty()||codes.isShutdown())return;
        SubscriberCard.Event event=queue.peekFirst();
        if(!event.demo&&!enabled()){queue.clear();return;}
        showing=true;
        int token=++epoch;
        codes.execute(()->{
            Bitmap image=SubscriberCard.code(event);
            home.h.post(()->{
                if(token!=epoch)return;
                if(!ready()){showing=false;return;}
                card.show(event,image);
                if(prefs.getBoolean("sub_sound",true))sounds.play(true);
                postDelayed(advance,SubscriberCard.DURATION);
            });
        });
    }
    private void advance(){
        card.hide();queue.pollFirst();showing=false;
        postDelayed(pump,400);
    }
}
