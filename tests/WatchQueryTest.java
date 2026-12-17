package local.proskurnin.preview;
public class WatchQueryTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        WatchQuery q=new WatchQuery("Что я смотрел на прошлой неделе?");
        check(q.terms.isEmpty()&&q.service.isEmpty());
        q=new WatchQuery("Что я смотрела вчера в Кинопоиске про космос?");
        check(q.service.equals("Кинопоиск")&&q.terms.equals("космос"));
        check(q.matches("Полёт","Экспедиция в космос")&&!q.matches("Море","Океан"));
        q=new WatchQuery("Что мы смотрели на Okko за последние семь дней?");
        check(q.terms.isEmpty()&&q.service.equals("Okko"));
        for(long position:new long[]{-1,0,120})
            check(PlaybackSample.capture("Фильм",position,100,500,800,5000)==null);
        check(PlaybackSample.capture("",20,100,500,800,5000)==null);
        check(PlaybackSample.capture("Фильм",20,100,900,800,5000)==null);
        check(PlaybackSample.capture("Фильм",20,100,500,800,5000).reported==4700);
        System.out.println("WatchQuery passed");
    }
}
