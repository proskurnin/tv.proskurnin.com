package local.proskurnin.preview;
import java.time.*;
import org.json.*;
public class WatchTimelineAndroidTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static JSONObject movie(String pkg,String title,long at,long pos)throws Exception{
        return new JSONObject().put("title",title).put("package",pkg).put("certainty","reported_playback")
            .put("reported_at",at).put("position",pos).put("duration",7200000);
    }
    public static void main(String[] args)throws Exception{
        WatchPeriod period=WatchPeriod.parse("Что я смотрел на прошлой неделе?",LocalDate.of(2025,1,1));
        long time=period.from.atTime(12,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        JSONArray helper=new JSONArray().put(movie("ru.ivi.client","Космос",time,1800000))
            .put(movie("ru.kinopoisk.tv","Море",time+40000,600000))
            .put(movie("ru.ivi.client","Список",time,0))
            .put(movie("mobi.zona","Архив",time,2000).put("certainty","undated_history"))
            .put(movie("unknown","Недоступно",time,2000));
        JSONArray sessions=new JSONArray().put(movie("ru.ivi.client","Космос",time+10000,3600000));
        JSONArray manual=new JSONArray().put(new JSONObject().put("title","Ручная запись").put("views",
            new JSONArray().put(new JSONObject().put("date",period.to.toString()).put("service","Иви"))));
        WatchTimeline t=new WatchTimeline(period,new WatchQuery("Что я смотрел на прошлой неделе про космос?"),"");
        t.collect(helper,sessions,manual);
        check(t.rows.size()==3 && t.hits==1 && t.rows.get(0).percent()==50);
        check(t.rows.get(1).manual && t.rows.get(2).service.equals("Кинопоиск"));
        t=new WatchTimeline(period,new WatchQuery(""),"Иви");
        t.collect(helper,sessions,manual);
        check(t.rows.size()==2 && t.rows.get(0).manual);
        t=new WatchTimeline(null,new WatchQuery(""),"");
        t.collect(helper,sessions,manual);
        check(t.rows.size()==5 && t.rows.get(4).date.isEmpty());
        System.out.println("WatchTimelineAndroidTest passed");
    }
}
