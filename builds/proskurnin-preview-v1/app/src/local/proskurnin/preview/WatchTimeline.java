package local.proskurnin.preview;

import java.util.*;
import org.json.*;

/** One chronological view. Evidence remains separate from manual marks and undated cards. */
final class WatchTimeline {
    static final class Row {
        final String title,service,date,origin,description;
        final long at,position,duration;
        final boolean manual;
        Row(String title,String service,String day,String origin,long at,long position,long duration,String description,boolean manual){
            this.title=title;this.service=service;date=day;this.origin=origin;this.at=at;
            this.position=position;this.duration=duration;this.description=description;this.manual=manual;
        }
        int percent(){return position>0&&duration>0?(int)Math.min(100,100d*position/duration):-1;}
        String progress(){
            if(position<=0)return "";
            String time=position<60000?position/1000+" с":position/60000+" мин";
            return duration<=0?time:time+" из "+(duration<60000?duration/1000+" с":duration/60000+" мин")+" · "+percent()+"%";
        }
    }
    final List<Row> rows=new ArrayList<>();
    final WatchPeriod period;
    final WatchQuery query;
    final String service;
    int hits;
    WatchTimeline(WatchPeriod period,WatchQuery query,String service){
        this.period=period;this.query=query;this.service=service;
    }
    private boolean relevant(String date,String provider){
        return (period==null||period.contains(date))&&(service.isEmpty()||service.equalsIgnoreCase(provider));
    }
    void collect(JSONArray imported,JSONArray sessions,JSONArray marks){
        Map<String,Row> byEvent=new LinkedHashMap<>();
        for(JSONArray source:new JSONArray[]{imported,sessions}){
            if(source==null)continue;
            for(int i=0;i<source.length();i++){
                JSONObject r=source.optJSONObject(i);
                if(r==null||!CinemaPackages.known(r.optString("package")))continue;
                String title=r.optString("title").trim(),provider=LocalWatchStore.name(r.optString("package"));
                String date=LocalWatchStore.date(r);
                if(title.isEmpty()||!relevant(date,provider))continue;
                boolean dated=!date.isEmpty();
                String origin=dated?(source==sessions?"Медиасессия":"По данным приложения"):LocalWatchStore.evidence(r);
                Row row=new Row(title,provider,date,origin,dated?r.optLong("reported_at"):0,
                        dated?r.optLong("position"):0,r.optLong("duration"),"",false);
                String id=provider+"|"+date+"|"+title+"|"+row.duration;
                if(!dated){rows.add(row);continue;}
                Row old=byEvent.get(id);
                // Match two feeds for the same playback, never collapse two distinct episode IDs.
                if(old!=null && (source!=sessions || Math.abs(old.at-row.at)>600000L)){
                    rows.add(old);
                    byEvent.put(id,row);
                }else if(old==null||row.at>old.at)byEvent.put(id,row);
            }
        }
        rows.addAll(byEvent.values());
        if(marks!=null)for(int i=0;i<marks.length();i++){
            JSONObject movie=marks.optJSONObject(i);
            if(movie==null)continue;
            JSONArray views=movie.optJSONArray("views");
            if(views==null)continue;
            for(int j=0;j<views.length();j++){
                JSONObject view=views.optJSONObject(j);
                if(view==null)continue;
                String day=view.optString("date"),provider=view.optString("service");
                if(!relevant(day,provider))continue;
                if(provider.equals("Не указывать"))provider="Вручную";
                String title=movie.optString("title");
                if(movie.optString("year").matches("[0-9]{4}"))title+=" ("+movie.optString("year")+")";
                rows.add(new Row(title,provider,day,"Ваша отметка",0,0,0,movie.optString("overview"),true));
            }
        }
        rows.sort((a,b)->{
            int cmp=b.date.compareTo(a.date);
            return cmp!=0?cmp:Long.compare(b.at,a.at);
        });
        if(!query.terms.isEmpty()){
            ArrayList<Row> other=new ArrayList<>();
            for(Iterator<Row> it=rows.iterator();it.hasNext();){
                Row row=it.next();
                if(!query.matches(row.title,row.description)){other.add(row);it.remove();}
            }
            hits=rows.size();
            rows.addAll(other);
        }
    }
}
