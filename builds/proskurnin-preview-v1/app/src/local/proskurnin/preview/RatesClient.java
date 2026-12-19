package local.proskurnin.preview;
import org.json.JSONObject;import java.io.*;import java.net.*;import java.util.*;import org.xmlpull.v1.*;
final class RatesClient {
 static double positive(double v)throws IOException{if(Double.isNaN(v)||Double.isInfinite(v)||v<=0)throw new IOException("Invalid rate");return v;}
 private final MainActivity activity;
 private boolean direct;
 long fiatAge, pairAge;
 private final android.os.CancellationSignal session;
 RatesClient(MainActivity activity,android.os.CancellationSignal session){this.activity=activity;this.session=session;}
 private void active()throws IOException{
  if(session.isCanceled()||!CurrencyWidget.running(activity)||Thread.currentThread().isInterrupted())throw new IOException("Stopped");
 }
 private JSONObject query(String path,String provider,boolean historical)throws Exception{
  active();
  JSONObject reply=ApiClient.request(activity,path,null,session);
  JSONObject meta=reply.getJSONObject("_proskurnin");
  if(!provider.equals(reply.getString("source")))throw new IOException("Source");
  long age=CurrencyConfig.ageMillis(meta.getString("provider"),provider,meta.getBoolean("stale"),
    meta.getLong("age_seconds"),historical);
  if(!historical){if(provider.equals("CBR"))fiatAge=age;else pairAge=age;}
  return reply;
 }
 String[] central(String day)throws Exception{
  if(!direct)try{
   JSONObject reply=query(day.isEmpty()?"rates":"rates?date="+day,"CBR",!day.isEmpty());
   JSONObject r=reply.getJSONObject("rates");
   String date=reply.getString("date");
   if(!date.matches("[0-9]{2}[.][0-9]{2}[.][0-9]{4}"))throw new IOException("Date");
   return new String[]{String.valueOf(positive(r.getDouble("USD"))),String.valueOf(positive(r.getDouble("EUR"))),
    String.valueOf(positive(r.getDouble("CNY"))),date};
  }catch(Exception e){direct=true;if(day.isEmpty())fiatAge=0;}
  active();
  if(day.isEmpty())return cbr("");
  String[] d=day.split("-");
  return cbr("?date_req="+d[2]+"/"+d[1]+"/"+d[0]);
 }
 double pair(String base,String quote,String day)throws Exception{
  boolean history=!day.isEmpty();
  if(!history)pairAge=0;
  if(!direct)try{
   JSONObject r=query("rates?base="+base+"&quote="+quote+(history?"&date="+day:""),"Coinbase",history);
   return amount(r,base,quote);
  }catch(Exception e){direct=true;if(!history)pairAge=0;}
  active();
  if(history)return amount(WeatherClient.json("https://api.coinbase.com/v2/prices/"+base+"-"+quote+"/spot?date="+day).getJSONObject("data"),base,quote);
  JSONObject r=WeatherClient.json("https://api.coinbase.com/v2/exchange-rates?currency="+base).getJSONObject("data");
  if(!base.equals(r.getString("currency")))throw new IOException("Wrong base");
  return positive(r.getJSONObject("rates").getDouble(quote));
 }
 private static double amount(JSONObject r,String base,String quote)throws Exception{
  if(!base.equals(r.getString("base"))||!quote.equals(r.getString("currency")))throw new IOException("Wrong pair");
  return positive(r.getDouble("amount"));
 }
 static String[] cbr(String suffix)throws Exception{NetBringup.awaitIo();HttpURLConnection c=(HttpURLConnection)new URL("https://www.cbr.ru/scripts/XML_daily.asp"+suffix).openConnection();try{c.setConnectTimeout(4500);c.setReadTimeout(4500);if(c.getResponseCode()!=200)throw new IOException("HTTP");ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[2048];int n;long end=System.nanoTime()+6000000000L;while((n=in.read(b))!=-1){if(out.size()+n>131072||System.nanoTime()>end)throw new IOException("Limit");out.write(b,0,n);}}return parse(out.toByteArray());}finally{c.disconnect();}}
 String[] fiat()throws Exception{try{String[] r=central("");return new String[]{r[0],r[1],r[2],"ЦБ · "+r[3]};}catch(Exception unavailable){active();org.json.JSONObject r=WeatherClient.json("https://api.coinbase.com/v2/exchange-rates?currency=RUB").getJSONObject("data").getJSONObject("rates");return new String[]{String.valueOf(1/positive(r.getDouble("USD"))),String.valueOf(1/positive(r.getDouble("EUR"))),String.valueOf(1/positive(r.getDouble("CNY"))),"Coinbase · справочно"};}}
 static String[] parse(byte[] xml)throws Exception{XmlPullParser p=android.util.Xml.newPullParser();p.setInput(new ByteArrayInputStream(xml),null);String[] result=new String[4];String code="",value="",nominal="";for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT;event=p.next()){if(event==XmlPullParser.START_TAG){String tag=p.getName();if(tag.equals("ValCurs"))result[3]=p.getAttributeValue(null,"Date");else if(tag.equals("Valute")){code=value=nominal="";}else if(tag.equals("CharCode"))code=p.nextText();else if(tag.equals("Value"))value=p.nextText();else if(tag.equals("Nominal"))nominal=p.nextText();}else if(event==XmlPullParser.END_TAG&&p.getName().equals("Valute")){int idx=Arrays.asList("USD","EUR","CNY").indexOf(code);if(idx>=0)result[idx]=String.valueOf(positive(Double.parseDouble(value.replace(',','.')))/positive(Double.parseDouble(nominal)));}}for(String v:result)if(v==null)throw new IOException("Missing rate");return result;}
}
