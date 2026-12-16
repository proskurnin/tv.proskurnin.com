package local.proskurnin.preview;
import java.util.*;
import org.json.*;

/** Synthetic fixtures for Android's org.json and MediaDataSource. */
public class MovieSeriesAndroidTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception {
        String title="Назад в будущее";
        JSONArray hits=new JSONArray();
        JSONObject[] movies=new JSONObject[6];
        for(int i=1;i<=5;i++){
            movies[i]=new JSONObject().put("id",i).put("title",title+(i==1||i==5?"":" "+i))
                .put("release_date",new int[]{0,1985,1989,1990,1995,2000}[i]+"-01-01")
                .put("belongs_to_collection",new JSONObject().put("id",i<=3?7:8).put("name",title+" (Коллекция)"));
        }
        for(int id:new int[]{3,1,4,2,5})hits.put(movies[id]);
        MovieSeries.Catalog catalog=new MovieSeries.Catalog(){
            public JSONObject detail(int id){return movies[id];}
            public JSONObject collection(int id)throws Exception{
                check(id==7);
                return new JSONObject().put("id",7).put("parts",new JSONArray()
                    .put(movies[3]).put(new JSONObject().put("id",2).put("title",title+" 2").put("release_date","1989-01-01")).put(movies[1]).put(movies[2]));
            }
        };
        for(boolean support:new boolean[]{false,true}){
            movies[1].put("collection_lookup",support);
            List<JSONObject> found=MovieSeries.find(new MovieQuery(title),support?new JSONArray().put(movies[1]):hits,catalog);
            check(found.size()==3 && found.get(1).has("belongs_to_collection"));
            for(int i=0;i<3;i++)check(MovieClient.compact(found.get(i),"").getInt("id")==i+1);
        }
        check(MovieSeries.find(new MovieQuery(title+" II"),hits,catalog).get(0).getInt("id")==2);
        check(MovieSeries.find(new MovieQuery(title+" 1985"),hits,catalog).size()==1);
        check(MovieClient.recommendationIntent("посоветуй фильмы про путешествия во времени"));
        check(VoiceActivity.firstPhrase(new ArrayList<>(Arrays.asList("", "<unk>", "Тест"))).equals("Тест"));
        SpeechPlayback.Clip clip=new SpeechPlayback.Clip(new byte[]{1,2,3});
        byte[] out=new byte[4];
        check(clip.readAt(1,out,1,3)==2 && out[2]==3 && clip.readAt(3,out,0,1)==-1);
        System.out.println("MovieSeriesAndroidTest passed");
    }
}
