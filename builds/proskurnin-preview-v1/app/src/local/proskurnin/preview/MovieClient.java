package local.proskurnin.preview;
import android.os.CancellationSignal;import java.util.concurrent.*;import android.content.Context;import android.graphics.*;import java.io.*;import java.net.*;import java.util.*;import org.json.*;
final class MovieClient {
 interface Alive{boolean get();}
 /** Stage text for the screen; called from worker threads. */
 interface Progress{void step(String text);}
 static String encode(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
 static JSONObject tmdb(Context context,String path,String query,CancellationSignal signal)throws Exception{
  if(!path.matches("/(search/movie|discover/movie|collection/[0-9]+|movie/[0-9]+)"))throw new IOException("API");
  try{return ApiClient.request(context,"tmdb"+path+"?language=ru-RU"+(query.isEmpty()?"":"&"+query),null,signal);}
  catch(Exception e){throw new IOException("TMDB");}
 }
 /** Returns exact title matches only; null means the query did not resolve to a title. */
 static JSONArray exactTitle(Context context,String raw,CancellationSignal signal)throws Exception{
  MovieQuery query=new MovieQuery(raw==null?"":raw);
  if(query.title.length()<2||query.title.length()>160||recommendationIntent(raw==null?"":raw))return null;
  String params="include_adult=false&query="+encode(query.lookupTitle());
  if(!query.year.isEmpty())params+="&year="+query.year;
  JSONArray hits=tmdb(context,"/search/movie",params,signal).getJSONArray("results");
  List<JSONObject> entries=MovieSeries.find(query,hits,new MovieSeries.Catalog(){
   public JSONObject detail(int id)throws Exception{
    signal.throwIfCanceled();
    return tmdb(context,"/movie/"+id,"",signal);
   }
   public JSONObject collection(int id)throws Exception{
    signal.throwIfCanceled();
    return tmdb(context,"/collection/"+id,"",signal);
   }
  });
  signal.throwIfCanceled();
  JSONArray exact=new JSONArray();
  for(JSONObject entry:entries)exact.put(compact(entry,"По названию"));
  return exact.length()==0?null:exact;
 }
 static boolean recommendationIntent(String query){
  String q=MovieIdentity.normalize(query);
  String[] hints={"похожийна","похожиена","каквфильме","похожена","посоветуй","порекомендуй","подбери","чтопосмотреть","напоминает","вдухе","вроде","фильмпро","фильмыпро","мультфильмыпро","подборка"};
  for(String hint:hints)if(q.contains(MovieIdentity.normalize(hint)))return true;
  return false;
 }
 static String ids(JSONArray a)throws Exception{StringBuilder b=new StringBuilder();for(int i=0;i<a.length();i++){if(i>0)b.append(',');b.append(a.getInt(i));}return b.toString();}
 static boolean fits(JSONObject detail,JSONObject filters)throws Exception{
  if(detail.optBoolean("adult",false))return false;
  if("Canceled".equals(detail.optString("status"))||"Planned".equals(detail.optString("status")))return false;
  int runtime=detail.optInt("runtime",0);if(!filters.isNull("max_runtime_minutes")&&(runtime<=0||runtime>filters.getInt("max_runtime_minutes")))return false;
  HashSet<Integer> genres=new HashSet<>();JSONArray g=detail.getJSONArray("genres");for(int i=0;i<g.length();i++)genres.add(g.getJSONObject(i).getInt("id"));
  JSONArray excluded=filters.getJSONArray("excluded_genre_ids"),required=filters.getJSONArray("required_genre_ids"),languages=filters.getJSONArray("original_languages");
  for(int i=0;i<excluded.length();i++)if(genres.contains(excluded.getInt(i)))return false;
  for(int i=0;i<required.length();i++)if(!genres.contains(required.getInt(i)))return false;
  if(languages.length()>0){boolean found=false;for(int i=0;i<languages.length();i++)if(languages.getString(i).equals(detail.optString("original_language")))found=true;if(!found)return false;}
  return true;
 }
 static JSONObject compact(JSONObject detail,String reason)throws Exception{
  boolean animation=false;JSONArray genres=detail.optJSONArray("genres");if(genres!=null)for(int i=0;i<genres.length();i++)if(genres.getJSONObject(i).optInt("id")==16)animation=true;
  return new JSONObject().put("animation",animation).put("id",detail.getInt("id")).put("title",detail.getString("title")).put("original_title",detail.optString("original_title",detail.getString("title"))).put("year",detail.optString("release_date","").split("-")[0]).put("runtime",detail.optInt("runtime",0)).put("rating",detail.optDouble("vote_average",0)).put("overview",shortText(detail.optString("overview"),1800)).put("poster_path",detail.optString("poster_path","")).put("reason",reason);
 }
 static List<JSONObject[]> checkPick(Context context,JSONObject proposal,JSONObject pick,CancellationSignal signal)throws Exception{
  List<JSONObject[]> out=new ArrayList<>();String title=pick.getString("title"),original=pick.optString("original_title",title);HashSet<Integer> local=new HashSet<>();
  JSONArray matches=tmdb(context,"/search/movie","include_adult=false&query="+encode(original.isEmpty()?title:original)+"&year="+pick.getInt("year"),signal).getJSONArray("results");
  if(matches.length()==0&&!original.isEmpty()&&!MovieIdentity.normalize(original).equals(MovieIdentity.normalize(title))){
   signal.throwIfCanceled();
   matches=tmdb(context,"/search/movie","include_adult=false&query="+encode(title)+"&year="+pick.getInt("year"),signal).getJSONArray("results");
  }
  for(int j=0;j<Math.min(5,matches.length());j++){
   JSONObject match=matches.getJSONObject(j);int id=match.getInt("id");
   if(!MovieIdentity.matches(title,original,match.optString("title"),match.optString("original_title"))||!local.add(id))continue;
   JSONObject detail=tmdb(context,"/movie/"+id,"append_to_response=keywords",signal);
   if(!detail.optString("release_date").startsWith(String.valueOf(pick.getInt("year")))||!fits(detail,proposal))continue;
   if(!MovieIdentity.matches(title,original,detail.optString("title"),detail.optString("original_title")))continue;
   out.add(new JSONObject[]{detail,candidate(id,detail)});
  }
  return out;
 }

 static JSONArray enrich(Context context,JSONObject proposal,String query,String typeOverride,CancellationSignal signal,Progress progress)throws Exception{
  long deadline=android.os.SystemClock.elapsedRealtime()+90000;
  JSONArray picks=proposal.getJSONArray("picks"),candidates=new JSONArray();
  HashMap<Integer,JSONObject> details=new HashMap<>();
  HashSet<Integer> seen=new HashSet<>();
  int total=Math.min(picks.length(),12);
  ExecutorService pool=Executors.newFixedThreadPool(4);
  List<CancellationSignal> children=new ArrayList<>();
  List<Future<List<JSONObject[]>>> futures=new ArrayList<>();
  for(int i=0;i<total;i++)children.add(new CancellationSignal());
  signal.setOnCancelListener(()->{for(CancellationSignal child:children)child.cancel();});
  IOException firstError=null;
  try{
   progress.step("Проверяю фильмы в TMDB: 0 из "+total);
   for(int i=0;i<total;i++){
    signal.throwIfCanceled();
    final JSONObject pick=picks.getJSONObject(i);
    CancellationSignal child=children.get(i);
    futures.add(pool.submit(()->checkPick(context,proposal,pick,child)));
   }
   for(int i=0;i<total;i++){
    signal.throwIfCanceled();
    long left=deadline-android.os.SystemClock.elapsedRealtime();
    if(left<=0)break;
    try{
     for(JSONObject[] pair:futures.get(i).get(left,TimeUnit.MILLISECONDS)){
      int id=pair[0].getInt("id");
      if(seen.add(id)){details.put(id,pair[0]);candidates.put(pair[1]);break;}
     }
    }catch(ExecutionException e){
     if(!(e.getCause() instanceof IOException))throw e;
     if(firstError==null)firstError=(IOException)e.getCause();
    }catch(TimeoutException e){break;}
    progress.step("Проверяю фильмы в TMDB: "+(i+1)+" из "+total);
   }
  }finally{
   signal.setOnCancelListener(null);
   for(CancellationSignal child:children)child.cancel();
   for(Future<?> f:futures)f.cancel(true);
   pool.shutdownNow();
  }
  signal.throwIfCanceled();
  if(candidates.length()==0&&firstError!=null)throw firstError;
  JSONArray result=new JSONArray();
  if(candidates.length()==0)return result;
  progress.step("Сверяю найденное с вашим запросом…");
  JSONObject verified=ApiClient.request(context,"ai/movies",new JSONObject().put("query",query).put("requested_type",proposal.optString("requested_type","any")).put("type_override",typeOverride).put("candidates",candidates),signal);
  if(verified.optInt("verification_version")!=2)throw new IOException("VERIFY");
  JSONArray accepted=verified.getJSONArray("matches");seen.clear();
  for(int i=0;i<Math.min(12,accepted.length());i++){JSONObject item=accepted.getJSONObject(i);int id=item.getInt("id");if(details.containsKey(id)&&seen.add(id))result.put(compact(details.get(id),item.getString("reason")));}
  signal.throwIfCanceled();return result;
 }
 static JSONObject candidate(int id,JSONObject detail)throws Exception{
  JSONArray keywords=new JSONArray(),genres=new JSONArray();JSONObject kw=detail.optJSONObject("keywords");JSONArray list=kw==null?null:kw.optJSONArray("keywords");
  if(list!=null)for(int k=0;k<Math.min(20,list.length());k++)keywords.put(shortText(list.getJSONObject(k).optString("name"),80));
  list=detail.getJSONArray("genres");for(int k=0;k<Math.min(10,list.length());k++)genres.put(shortText(list.getJSONObject(k).optString("name"),50));
  return new JSONObject().put("id",id).put("title",shortText(detail.optString("title"),160)).put("original_title",shortText(detail.optString("original_title"),160)).put("year",detail.optString("release_date","").split("-")[0]).put("runtime",detail.optInt("runtime",0)).put("original_language",detail.optString("original_language","")).put("overview",shortText(detail.optString("overview"),1600)).put("keywords",keywords).put("genres",genres).put("rating",detail.optDouble("vote_average",0)).put("popularity",detail.optDouble("popularity",0));
 }
 static String shortText(String s,int limit){return s.length()<=limit?s:s.substring(0,limit);}
 private static Bitmap decodePoster(File file,byte[] bytes,CancellationSignal signal){
  BitmapFactory.Options options=new BitmapFactory.Options();
  options.inJustDecodeBounds=true;
  if(file!=null)BitmapFactory.decodeFile(file.getPath(),options);
  else BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
  int sample=ResourcePolicy.posterSample(options.outWidth,options.outHeight);
  if(sample==0)return null;
  signal.throwIfCanceled();
  options.inJustDecodeBounds=false;
  options.inSampleSize=sample;
  options.inPreferredConfig=Bitmap.Config.RGB_565;
  return file!=null?BitmapFactory.decodeFile(file.getPath(),options)
                   :BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
 }
 static Bitmap poster(Context context,String path,android.os.CancellationSignal signal)throws Exception{
  if(!path.matches("/[A-Za-z0-9_-]+\\.jpg"))return null;
  signal.throwIfCanceled();File dir=new File(context.getCacheDir(),"movie-posters");dir.mkdirs();File file=new File(dir,path.substring(1));
  if(file.isFile()&&file.length()<=1048576){Bitmap saved=decodePoster(file,null,signal);if(saved!=null){file.setLastModified(System.currentTimeMillis());return saved;}file.delete();}
  NetBringup.await(()->!signal.isCanceled());
  HttpURLConnection c=(HttpURLConnection)new URL(ApiEndpoint.validate(ApiClient.privateJson(context,"api-client.json").getString("base_url"))+"tmdb/poster"+path).openConnection();
  signal.setOnCancelListener(()->c.disconnect());
  try{signal.throwIfCanceled();c.setRequestProperty("Authorization","Bearer "+ApiClient.privateJson(context,"api-client.json").getString("token"));c.setConnectTimeout(4000);c.setReadTimeout(16000);c.setInstanceFollowRedirects(false);if(c.getResponseCode()!=200)return null;
   ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){signal.throwIfCanceled();if(out.size()+n>1048576)return null;out.write(b,0,n);}}
   byte[] bytes=out.toByteArray();Bitmap image=decodePoster(null,bytes,signal);signal.throwIfCanceled();
   if(image!=null)synchronized(MovieClient.class){
    signal.throwIfCanceled();
    long free=dir.getUsableSpace();
    if(ResourcePolicy.posterLimit(free-bytes.length)>0){
     File temp=File.createTempFile("poster-",".tmp",dir);
     try{
      try(FileOutputStream stream=new FileOutputStream(temp)){stream.write(bytes);}
      temp.renameTo(file);
     }finally{temp.delete();}
    }
    ResourcePolicy.trimPosters(dir,free-bytes.length,System.currentTimeMillis());
   }
   return image;
  }finally{signal.setOnCancelListener(null);c.disconnect();}
 }
}
