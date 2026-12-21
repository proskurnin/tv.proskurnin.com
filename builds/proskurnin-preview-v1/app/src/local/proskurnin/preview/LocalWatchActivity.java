package local.proskurnin.preview;

import android.app.NotificationManager;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class LocalWatchActivity extends VoiceActivity {
    private SharedPreferences prefs;
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private LocalWatchStore.Job job;
    private ListView list;
    private Button dates,services;
    private WatchPeriod period;
    private WatchQuery query;
    private String provider;
    private volatile int generation;
    private boolean visible;
    private String sourceSummary="";
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm");
    void submit(){}
    void phoneQuery(){}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("preview",0);
        String raw=getIntent().getStringExtra("recall");
        query=new WatchQuery(raw==null?"":raw);
        provider=query.service;
        if(getIntent().hasExtra("from"))period=new WatchPeriod(LocalDate.parse(getIntent().getStringExtra("from")),
            LocalDate.parse(getIntent().getStringExtra("to")));
        LinearLayout root=base("История просмотров","КИНО · ТОЛЬКО НА ЭТОМ ТВ");
        LinearLayout actions=new LinearLayout(this);root.addView(actions);
        dates=button("");services=button("");
        Button search=button("По описанию"),sources=button("Источники"),back=button("Назад");
        for(Button b:new Button[]{dates,services,search,sources,back}){
            b.setTextSize(14);b.setPadding(dp(5),0,dp(5),0);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(40),1);
            if(b!=dates)lp.leftMargin=dp(6);
            actions.addView(b,lp);
        }
        dates.setOnClickListener(v->chooseDate());
        services.setOnClickListener(v->chooseService());
        sources.setOnClickListener(v->sources());
        back.setOnClickListener(v->finish());
        search.setOnClickListener(v->description());
        status=label("Читаю историю…",14);status.setPadding(0,dp(7),0,dp(5));root.addView(status);
        list=new ListView(this);list.setDividerHeight(dp(4));list.setSelector(focusBackground());
        LauncherDialogs.separateScrollbar(list,0,0,0);
        list.setDrawSelectorOnTop(false);
        list.setOnItemClickListener((parent,v,i,id)->details((WatchTimeline.Row)parent.getItemAtPosition(i)));
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(label("Данные приложений могут быть неполными. Отметки вручную показаны отдельно.",12));
        dates.requestFocus();
    }

    private void chooseDate(){
        String[] choices={"Всё время","Сегодня","Вчера","На этой неделе","На прошлой неделе","Последние 7 дней","В этом месяце","В прошлом месяце"};
        new LauncherDialogs.Builder(this).setTitle("Когда смотрели?").setItems(choices,(d,i)->{
            period=i==0?null:WatchPeriod.parse("смотрел "+choices[i],LocalDate.now());render();
        }).setNegativeButton("Назад",null).show();
    }
    private void chooseService(){
        String[] choices={"Все сервисы","Кинопоиск","Иви","Okko","PREMIER","KION","Wink","Zona","LazyMedia"};
        new LauncherDialogs.Builder(this).setTitle("Кинотеатр").setItems(choices,(d,i)->{
            provider=i==0?"":choices[i];render();
        }).setNegativeButton("Назад",null).show();
    }
    private void description(){
        Intent intent=new Intent(this,MovieActivity.class);
        if(query.terms.length()<3){startActivity(intent.putExtra("prompt_description",true));return;}
        new LauncherDialogs.Builder(this).setTitle("Искать по описанию?")
            .setMessage("В поиск уйдёт только описание «"+query.terms+"». История останется на ТВ. Совпадение по сюжету не подтверждает просмотр.")
            .setPositiveButton("Искать",(d,n)->startActivity(intent.putExtra("phone_query","Помоги вспомнить фильм про "+query.terms)
                .putExtra("description_search",true))).setNegativeButton("Назад",null).show();
    }
    private void details(WatchTimeline.Row row){
        new LauncherDialogs.Builder(this).setTitle(row.title).setMessage(summary(row)+
            "\n\nПоиск отправит название фильма. Даты и прогресс останутся на ТВ.")
            .setPositiveButton("Найти по названию",(d,n)->startActivity(new Intent(this,MovieActivity.class)
                .putExtra("phone_query",row.title).putExtra("description_search",true)))
            .setNegativeButton("Назад",null).show();
    }
    private String summary(WatchTimeline.Row r){
        String when=r.date.isEmpty()?"Без даты":DAY.format(LocalDate.parse(r.date));
        if(r.at>0)when+=" "+TIME.format(Instant.ofEpochMilli(r.at).atZone(ZoneId.systemDefault()));
        return when+" · "+r.service+" · "+r.origin+(r.position>0?" · "+r.progress():"");
    }

    private boolean access(){
        try{return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
            new ComponentName(this,WatchSessionService.class));}catch(RuntimeException e){return false;}
    }
    private void systemAccess(){
        try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(ActivityNotFoundException|SecurityException unavailable){
            Toast.makeText(this,"На этом ТВ нет доступного меню доступа к уведомлениям",Toast.LENGTH_LONG).show();
        }
    }
    private void sessions(){
        if(prefs.getBoolean(WatchSessionService.OPT,false)){
            prefs.edit().putBoolean(WatchSessionService.OPT,false).apply();render();return;
        }
        new LauncherDialogs.Builder(this).setTitle("Записывать воспроизведение?")
            .setMessage("Android требует широкий доступ к уведомлениям. Лаунчер не читает их содержимое. На этом ТВ сохранятся названия, сервисы, время и позиции из медиасессий восьми кинотеатров. Записи появятся только для новых просмотров, если плеер передаёт данные. Доступ можно отозвать в настройках Android.")
            .setPositiveButton("Включить",(d,n)->{
                prefs.edit().putBoolean(WatchSessionService.OPT,true).apply();
                if(!access())systemAccess();render();
            }).setNegativeButton("Отмена",null).show();
    }
    private void sources(){
        boolean on=prefs.getBoolean(WatchSessionService.OPT,false);
        ArrayList<String> choices=new ArrayList<>(Arrays.asList("Обновить","Медиасессии: "+(!on?"выкл":access()?"вкл":"нужен доступ"),
            "Доступ к уведомлениям Android","Состояние источников","Очистить историю приложений"));
        if(LocalWatchStore.supported())choices.add("Помощник Sber: "+(LocalWatchStore.enabled(this)?"вкл":"выкл"));
        new LauncherDialogs.Builder(this).setTitle("Источники истории").setItems(choices.toArray(new String[0]),(d,i)->{
            if(i==0)refresh();
            if(i==1)sessions();
            if(i==2)systemAccess();
            if(i==3)new LauncherDialogs.Builder(this).setTitle("Источники").setMessage(
                "Медиасессии · "+(!on?"выключены":access()?"доступ разрешён":"нет доступа")+
                "\nКинопоиск, Иви, Okko, PREMIER, KION, Wink, Zona, LazyMedia. Доступность зависит от плеера.\n\n"+sourceSummary)
                .setPositiveButton("Закрыть",null).show();
            if(i==4)clearHistory();
            if(i==5){prefs.edit().putBoolean("local_watch_enabled",!LocalWatchStore.enabled(this)).apply();refresh();}
        }).setNegativeButton("Назад",null).show();
    }
    private void clearHistory(){
        new LauncherDialogs.Builder(this).setTitle("Остановить сбор и очистить историю приложений?")
            .setMessage("Ручные отметки и данные кинотеатров сохранятся. Системный доступ можно отозвать в разделе «Источники».")
            .setPositiveButton("Очистить",(d,n)->{
                if(job!=null)job.cancel();
                synchronized(LocalWatchStore.WRITE_LOCK){
                    prefs.edit().putBoolean("local_watch_enabled",false).putBoolean(WatchSessionService.OPT,false)
                        .remove(WatchSessionService.KEY).remove(LocalWatchStore.KEY).remove("local_watch_error").apply();
                }
                render();
            }).setNegativeButton("Отмена",null).show();
    }
    private void refresh(){
        if(job!=null)job.cancel();
        render();
        if(LocalWatchStore.enabled(this))job=LocalWatchStore.refresh(this,this::render);
    }
    private void render(){
        if(!visible)return;
        int token=++generation;
        dates.setText(period==null?"Всё время":"Период");
        services.setText(provider.isEmpty()?"Все сервисы":provider);
        WatchTimeline timeline=new WatchTimeline(period,query,provider);
        reader.execute(()->{
            if(token!=generation)return;
            JSONObject data=LocalWatchStore.saved(this);
            JSONArray sessions=null;
            try{sessions=new JSONArray(prefs.getString(WatchSessionService.KEY,"[]"));}catch(JSONException ignored){}
            timeline.collect(data.optJSONArray("items"),sessions,new MovieHistory(prefs).entries());
            JSONArray sources=data.optJSONArray("sources");
            StringBuilder summary=new StringBuilder();
            if(sources!=null)for(int i=0;i<sources.length();i++){
                JSONObject s=sources.optJSONObject(i);
                if(s!=null)summary.append(LocalWatchStore.name(s.optString("package"))).append(" · ")
                    .append(LocalWatchStore.state(s.optString("status"))).append(" · ").append(s.optInt("count")).append("\n");
            }
            handler.post(()->{
                if(token!=generation||!visible)return;
                sourceSummary=summary.length()==0?"Нет сохранённых данных помощника Sber.":summary.toString();
                String range=period==null?"Всё время":DAY.format(period.from)+" — "+DAY.format(period.to);
                String message=range+" · записей "+timeline.rows.size();
                if(!query.terms.isEmpty())message+=timeline.hits==0?" · нет совпадений по описанию":" · по описанию "+timeline.hits+" (в начале списка)";
                if(timeline.rows.isEmpty())message+="\nНет записей. Проверьте источники или поищите фильм по описанию.";
                else if(LocalWatchStore.enabled(this)&&!prefs.getString("local_watch_error","").isEmpty())message+="\n"+prefs.getString("local_watch_error","");
                status.setText(message.trim());
                list.setAdapter(new ArrayAdapter<WatchTimeline.Row>(this,android.R.layout.simple_list_item_1,timeline.rows){
                    @Override public View getView(int position,View old,ViewGroup parent){
                        TextView text=(TextView)super.getView(position,old,parent);
                        WatchTimeline.Row row=getItem(position);
                        text.setHeight(dp(66));text.setSingleLine(false);text.setMaxLines(2);text.setTextSize(15);
                        text.setTextColor(row.manual?0xffc2ccdd:0xfff2f6ff);
                        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        String title=android.text.TextUtils.ellipsize(row.title,text.getPaint(),Math.max(dp(180),parent.getWidth()-dp(70)),android.text.TextUtils.TruncateAt.END).toString();
                        text.setText((position<timeline.hits?"★  ":"")+title+"\n"+summary(row));
                        return text;
                    }
                });
            });
        });
    }
    @Override protected void onResume(){super.onResume();visible=true;refresh();}
    @Override protected void onPause(){visible=false;generation++;if(job!=null)job.cancel();super.onPause();}
    @Override protected void onDestroy(){reader.shutdownNow();super.onDestroy();}
}
