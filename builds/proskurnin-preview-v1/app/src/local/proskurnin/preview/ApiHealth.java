package local.proskurnin.preview;
import java.util.*;
import java.util.regex.Pattern;

/** Last result of each launcher API group in this process, for the presence report (16.12.2026). Plain Java for tests. */
final class ApiHealth {
 static final class Entry { final boolean ok; final String code; final long at; final int ms;
  Entry(boolean ok,String code,long at,int ms){this.ok=ok;this.code=code;this.at=at;this.ms=ms;} }
 private static final Map<String,Entry> last=new HashMap<>();
 private static final Pattern SAFE=Pattern.compile("[A-Za-z0-9_ ]{1,24}");
 private ApiHealth(){}
 static String group(String endpoint){
  if(endpoint==null)return null;
  if(endpoint.startsWith("youtube/"))return "youtube";
  if(endpoint.equals("ai/cinema"))return "cinema";
  if(endpoint.equals("ai/speech"))return "speech";
  if(endpoint.startsWith("ai/"))return "ai";
  if(endpoint.startsWith("tmdb/"))return "tmdb";
  if(endpoint.startsWith("dream/"))return "dream";
  return null;
 }
 /** Error token without host names or other free text: known short codes pass, the rest becomes the exception class. */
 static String code(Exception e){String m=e.getMessage();if(m!=null&&SAFE.matcher(m).matches())return m;String n=e.getClass().getSimpleName();return n.length()>24?n.substring(0,24):n;}
 /** Code for a stale (cached after provider failure) answer: the server's short error token or «stale». */
 static String staleCode(String error){return error!=null&&SAFE.matcher(error).matches()?error:"stale";}
 static synchronized void record(String group,boolean ok,String code,long nowMs,long tookMs){
  if(group==null)return;
  last.put(group,new Entry(ok,code==null?"":code,nowMs,(int)Math.max(0,Math.min(tookMs,1000000))));
 }
 static synchronized Map<String,Entry> snapshot(){return new HashMap<>(last);}
 static synchronized void clear(){last.clear();}
}
