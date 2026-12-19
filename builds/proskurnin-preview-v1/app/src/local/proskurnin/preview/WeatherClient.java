package local.proskurnin.preview;
import java.net.*;import java.io.*;import java.util.*;import org.json.*;
final class WeatherClient {
 interface Alive { boolean get(); }
 interface Source { Result fetch() throws Exception; }
 static final class Result {final String text,source;final int kind;final boolean night;final double wind;long observedAt,receivedAt=System.currentTimeMillis();boolean stale;
 Result(double temp,String description,String source)throws IOException{this(temp,description,source,WeatherState.legacy(description),false,Double.NaN);}
 Result(double temp,String description,String source,int kind,boolean night,double wind)throws IOException{if(Double.isNaN(temp)||Double.isInfinite(temp)||temp < -90||temp>65)throw new IOException("Invalid temperature");this.source=source;this.text="Москва · "+Math.round(temp)+"°\n"+description+"\n"+source;this.kind=kind;this.night=night;this.wind=Double.isFinite(wind)&&wind>=0&&wind<=150?wind:Double.NaN;}}

 static Result first(List<Source> sources,Alive alive)throws Exception{for(Source s:sources){if(!alive.get())throw new InterruptedException();try{return s.fetch();}catch(InterruptedException e){throw e;}catch(Exception e){android.util.Log.w("ProskurninWeather","Provider unavailable: "+e.getClass().getSimpleName());}}throw new IOException("All providers unavailable");}
 static Result fetch(File configFile,boolean serverEnabled,Alive alive)throws Exception{
  ArrayList<Source> sources=new ArrayList<>();
  if(!serverEnabled){sources.add(()->openMeteo());sources.add(()->wttr());return recorded(sources,alive);}
  if(configFile.length()>16384)throw new IOException("Routing file too large");
  ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=PreviewApiConfigProvider.FILE.equals(configFile.getName())?new android.util.AtomicFile(configFile).openRead():new FileInputStream(configFile)){byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1){if(out.size()+n>16384)throw new IOException("Routing file too large");out.write(b,0,n);}}
  JSONObject parsed=new JSONObject(out.toString("UTF-8"));
  final JSONObject config=parsed.has("weather")?parsed.getJSONObject("weather"):parsed;
  JSONArray providers=config.getJSONArray("providers");
  if(providers.length()<1||providers.length()>2)throw new IOException("Invalid providers");
  for(int i=0;i<providers.length();i++){
   final String provider=providers.getString(i);if(!provider.equals("open_meteo")&&!provider.equals("wttr"))throw new IOException("Unknown provider");
   final String route=config.getJSONObject("routes").getString(provider);
   sources.add(()->routed(provider,route,config));
   final String fallback=config.getJSONObject("fallback_routes").optString(provider,"");
   if(!fallback.isEmpty()&&!fallback.equals(route))sources.add(()->routed(provider,fallback,config));
  }
  return recorded(sources,alive);
 }
 /** 16.12.2026: last weather result (server or direct providers) for the presence report. */
 static Result recorded(List<Source> sources,Alive alive)throws Exception{
  NetBringup.await(alive::get);
  boolean reportable=NetBringup.healthy();
  long started=System.currentTimeMillis();
  try{Result r=first(sources,alive);ApiHealth.record("weather",true,"",System.currentTimeMillis(),System.currentTimeMillis()-started);return r;}
  catch(InterruptedException e){throw e;}
  catch(Exception e){if(reportable&&NetBringup.healthy())ApiHealth.record("weather",false,ApiHealth.code(e),System.currentTimeMillis(),System.currentTimeMillis()-started);throw e;}
 }
 static Result routed(String provider,String route,JSONObject config)throws Exception{
  Result result;
  if(route.equals("direct"))result=provider.equals("open_meteo")?openMeteo():wttr();
  else if(route.equals("ru")){
   String base=config.getString("base_url");
   ApiEndpoint.validateWeather(base);
   String token=config.getString("token");if(token.length()<32)throw new IOException("Missing device credential");
   JSONObject payload=json(base+provider,token);
   result=provider.equals("open_meteo")?parseOpenMeteo(payload):parseWttr(payload);
  }else throw new IOException("Unsupported API route");
  android.util.Log.i("ProskurninWeather","API "+provider+" route="+route+" OK");return result;
 }
 static JSONObject json(String url)throws Exception{return json(url,null);}
 static JSONObject json(String url,String bearer)throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();try{c.setConnectTimeout(4500);c.setReadTimeout(bearer==null?4500:8000);c.setInstanceFollowRedirects(false);c.setRequestProperty("User-Agent","ProskurninTV/1.14");if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());ByteArrayOutputStream b=new ByteArrayOutputStream();long deadline=System.nanoTime()+8000000000L;try(InputStream in=c.getInputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(b.size()+n>262144||System.nanoTime()>deadline)throw new IOException("Response limit");b.write(buf,0,n);}}return new JSONObject(b.toString("UTF-8"));}finally{c.disconnect();}}
 static void fresh(long seconds)throws IOException{long age=System.currentTimeMillis()-seconds*1000;if(age< -3600000||age>21600000)throw new IOException("Stale weather");}
 static Result timed(Result result,JSONObject root,long observed){result.observedAt=observed;JSONObject meta=root.optJSONObject("_proskurnin");if(meta!=null){result.stale=meta.optBoolean("stale",false);long age=Math.max(0,meta.optLong("age_seconds",0));result.receivedAt=age<=604800?System.currentTimeMillis()-age*1000:0;}return result;}
 static Result openMeteo()throws Exception{return parseOpenMeteo(json("https://api.open-meteo.com/v1/forecast?latitude=55.75&longitude=37.62&current=temperature_2m,weather_code,is_day,wind_speed_10m&wind_speed_unit=ms&timeformat=unixtime"));}
 static Result parseOpenMeteo(JSONObject root)throws Exception{JSONObject j=root.getJSONObject("current");fresh(j.getLong("time"));int c=j.getInt("weather_code");return timed(new Result(j.getDouble("temperature_2m"),WeatherState.description(c),"Open-Meteo",WeatherState.wmo(c),j.optInt("is_day",1)==0,j.optDouble("wind_speed_10m",Double.NaN)),root,j.getLong("time")*1000);}
 static Result wttr()throws Exception{return parseWttr(json("https://wttr.in/55.75,37.62?format=j1&lang=ru"));}
 static Result parseWttr(JSONObject root)throws Exception{JSONObject j=root.getJSONArray("current_condition").getJSONObject(0);JSONArray d=j.optJSONArray("lang_ru");if(d==null)d=j.getJSONArray("weatherDesc");String description=d.getJSONObject(0).getString("value").trim();int code=WeatherState.wttr(j.optInt("weatherCode",-1));return timed(new Result(j.getDouble("temp_C"),description,"wttr.in",code==WeatherState.UNKNOWN?WeatherState.legacy(description):code,false,j.optDouble("windspeedKmph",Double.NaN)/3.6),root,WeatherTimestamp.wttr(j.optString("localObsDateTime")));}
}
