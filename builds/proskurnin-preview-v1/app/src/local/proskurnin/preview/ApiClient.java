package local.proskurnin.preview;
import android.content.Context;import java.io.*;import java.net.*;import org.json.*;
final class ApiClient {
 static final class LegacyStatusException extends IOException {}
 static JSONObject privateJson(Context context,String name)throws Exception{
  if((PreviewProfile.enabled(context)||UniversalProfile.enabled(context))&&"api-client.json".equals(name))return privateJson(context,PreviewApiConfigProvider.FILE).getJSONObject("api");
  File file=new File(context.getFilesDir(),name);if(file.length()>16384)throw new IOException("CONFIG");
  ByteArrayOutputStream b=new ByteArrayOutputStream();try(InputStream in=PreviewApiConfigProvider.FILE.equals(name)?new android.util.AtomicFile(file).openRead():new FileInputStream(file)){byte[] buf=new byte[1024];int n;while((n=in.read(buf))!=-1){if(b.size()+n>16384)throw new IOException("CONFIG");b.write(buf,0,n);}}
  return new JSONObject(b.toString("UTF-8"));
 }
 static JSONObject request(Context context,String endpoint,JSONObject body)throws Exception{return request(context,endpoint,body,null);}
 static JSONObject request(Context context,String endpoint,JSONObject body,android.os.CancellationSignal cancel)throws Exception{
  // 16.12.2026: remember the last result per API group for the presence report (TvPresence); the report itself is not counted.
  if(!"device/status".equals(endpoint))NetBringup.await(()->cancel==null||!cancel.isCanceled());
  String group=ApiHealth.group(endpoint);
  boolean reportable=group!=null&&NetBringup.healthy();
  long started=System.currentTimeMillis();
  try{JSONObject result=send(context,endpoint,body,cancel);
   // A cached answer served because the provider failed (stale=true, as MainActivity shows it) is not healthy.
   boolean stale=result.optBoolean("stale",false);
   if(!stale||reportable&&NetBringup.healthy())ApiHealth.record(group,!stale,stale?ApiHealth.staleCode(result.optString("error","")):"",System.currentTimeMillis(),System.currentTimeMillis()-started);return result;}
  catch(Exception e){if(reportable&&(cancel==null||!cancel.isCanceled())&&NetBringup.healthy())ApiHealth.record(group,false,ApiHealth.code(e),System.currentTimeMillis(),System.currentTimeMillis()-started);throw e;}
 }
 private static JSONObject send(Context context,String endpoint,JSONObject body,android.os.CancellationSignal cancel)throws Exception{
  boolean rates=body==null&&CurrencyConfig.rateEndpoint(endpoint);
  if(!rates&&!endpoint.equals("device/status")&&!endpoint.startsWith("youtube/channel?interval=")&&!endpoint.equals("ai/movies")&&!endpoint.equals("ai/cinema")&&!endpoint.equals("ai/chat")&&!endpoint.equals("ai/speech")&&!endpoint.startsWith("tmdb/")&&!endpoint.equals("dream/catalog"))throw new IOException("API");
  JSONObject config=privateJson(context,"api-client.json");String base=config.getString("base_url");
  ApiEndpoint.validate(base);
  HttpURLConnection c=(HttpURLConnection)new URL(base+endpoint).openConnection();
  try{if(cancel!=null){cancel.throwIfCanceled();cancel.setOnCancelListener(()->{
    if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())new Thread(c::disconnect,"api-disconnect").start();
    else c.disconnect();
   });}
   if(endpoint.startsWith("youtube/channel?")&&context.getSharedPreferences("preview",0).getBoolean("sub_enabled",true))
    c.setRequestProperty("X-TV-Subscribers","1");
   c.setConnectTimeout(rates?2000:5000);c.setReadTimeout(rates||"device/status".equals(endpoint)?5000:body==null?18000:45000);c.setInstanceFollowRedirects(false);c.setRequestProperty("Authorization","Bearer "+config.getString("token"));
   if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes("UTF-8"));}}
   int status=c.getResponseCode();InputStream source=status==200?c.getInputStream():c.getErrorStream();ByteArrayOutputStream b=new ByteArrayOutputStream();
   if(source!=null)try(InputStream in=source){byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))!=-1){if(b.size()+n>(endpoint.equals("ai/speech")?1500000:262144))throw new IOException("LIMIT");b.write(bytes,0,n);}}
   JSONObject result=b.size()>0?new JSONObject(b.toString("UTF-8")):new JSONObject();
   if(status==400&&"device/status".equals(endpoint)&&"invalid_parameters".equals(result.optString("error")))throw new LegacyStatusException();
   if(status!=200)throw new IOException(status==401?"AUTH":status==429?"RATE":safeError(result.optString("error","NETWORK")));
   return result;
  }finally{if(cancel!=null)cancel.setOnCancelListener(null);c.disconnect();}
 }
 static String safeError(String value){for(String known:new String[]{"daily_limit","rate_limit","quota_or_rate_limit","provider_auth","provider_unavailable","us_worker_unavailable","tmdb_unavailable","speech_unavailable","speech_expired","web_search_unavailable"})if(known.equals(value))return known;return "NETWORK";}
 static String message(Exception e){String m=e.getMessage();if("CONFIG".equals(m)||e instanceof FileNotFoundException)return "Подключение API ещё не настроено для этого телевизора";if("web_search_unavailable".equals(m))return "Веб-поиск недоступен. Повторите запрос позже";if("TMDB".equals(m)||"tmdb_unavailable".equals(m))return "Не удалось загрузить данные фильмов TMDB. Повторите позже";if("AUTH".equals(m))return "Нет доступа к API — требуется настройка подключения";if("daily_limit".equals(m))return "Достигнут дневной лимит AI-запросов";if("RATE".equals(m)||"rate_limit".equals(m))return "Подождите немного перед следующим запросом";if("quota_or_rate_limit".equals(m)||"provider_auth".equals(m))return "Проверьте ключ и лимиты API";return "Сервис недоступен. Проверьте сеть и повторите позже";}
}
