package local.proskurnin.preview;
import android.content.*;
import android.content.pm.*;
import android.widget.*;
import android.text.InputType;
import org.json.*;
import java.util.*;

/** Portable application profile. Firmware adapters are never selected automatically. */
final class UniversalProfile {
 static boolean enabled(Context c){try{return c.getPackageManager().getApplicationInfo(c.getPackageName(),PackageManager.GET_META_DATA).metaData.getBoolean("proskurnin.universal",false);}catch(Exception e){return false;}}
 static void initialize(MainActivity a){if(!enabled(a))return;
  SharedPreferences.Editor e=a.prefs.edit().putBoolean("boot_home",false).putBoolean("power_menu",false);
  if(!a.prefs.getBoolean("universal_initialized",false))e.putBoolean("voice_key_enabled",false).putBoolean("universal_initialized",true);
  if(!PreviewProfile.configured(a))e.putBoolean("weather_server",false);
  if(!a.prefs.contains("app_arrangement_v1")&&!a.prefs.contains("favorites")){
   JSONArray selected=new JSONArray();String[][] choices={{"ru.more.play","tv.okko.androidtv"},{"ru.kinopoisk.tv"},{"ru.ivi.client"},{"org.smarttube.stable","com.liskovsoft.smarttubetv.beta","com.google.android.youtube.tv"},{"mobi.zona"},{"com.lazycatsoftware.lmd"}};
   for(String[] slot:choices)for(String pkg:slot)if(a.getPackageManager().getLeanbackLaunchIntentForPackage(pkg)!=null||a.getPackageManager().getLaunchIntentForPackage(pkg)!=null){selected.put(pkg);break;}
   e.putString("favorites",selected.toString());
  }
  e.apply();
 }
 static ResolveInfo alternativeHome(Context c){ResolveInfo chosen=null;
  for(ResolveInfo r:c.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0))
   if(r.activityInfo.enabled&&r.activityInfo.applicationInfo.enabled&&HomeRoutePolicy.alternative(c.getPackageName(),r.activityInfo.packageName,r.activityInfo.name,r.priority)&&(chosen==null||r.priority>chosen.priority))chosen=r;
  return chosen;
 }
 static void resumedHome(Context c){if(enabled(c))c.getSharedPreferences("preview",0).edit().putBoolean("stock_home_session",false).apply();}
 static void otherHome(Context c){ResolveInfo r=alternativeHome(c);
  if(r!=null){try{c.getSharedPreferences("preview",0).edit().putBoolean("stock_home_session",true).apply();c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(new ComponentName(r.activityInfo.packageName,r.activityInfo.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}catch(Exception ignored){c.getSharedPreferences("preview",0).edit().putBoolean("stock_home_session",false).apply();}}
  try{c.startActivity(new Intent("android.settings.HOME_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){Toast.makeText(c,"Откройте выбор главного экрана в настройках ТВ",1).show();}
 }
 static void extras(MainActivity a){
  new LauncherDialogs.Builder(a).setTitle("Дополнительно · Universal").menu(()->new String[]{
   "Подключение API","Возможности телевизора","Выбор главного экрана Android","Открыть другой Home",
   "Службы кнопок (по желанию)","Что посмотрим?","Фон лаунчера"},(d,n)->{
    switch(n){
     case 0:configure(a);break;
     case 1:capabilities(a);break;
     case 2:a.openIntent(new Intent("android.settings.HOME_SETTINGS"));break;
     case 3:otherHome(a);break;
     case 4:a.openIntent(new Intent("android.settings.ACCESSIBILITY_SETTINGS"));break;
     case 5:a.startActivity(new Intent(a,MovieActivity.class));break;
     case 6:a.backgroundSettings();break;
    }
   }).setNegativeButton("Назад",null).show();
 }
 static void powerDialog(MainActivity a){
  HomeKeyService service=HomeKeyService.current;
  if(service!=null && service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG))return;
  Toast.makeText(a,"Меню Android недоступно. Используйте Power на пульте.",Toast.LENGTH_LONG).show();
 }
 static void sleep(MainActivity a){
  if(NinoPanelActivity.supported(a)){NinoPanelActivity.menu(a);return;}
  new LauncherDialogs.Builder(a).setTitle("Сон и питание")
   .setMessage("Сон с сетью недоступен на этой модели. Обычным сном и таймерами управляет телевизор.")
   .setPositiveButton("Настройки телевизора",(d,n)->a.openIntent(new Intent("android.settings.SETTINGS")))
   .setNegativeButton("Назад",null).show();
 }
 static void capabilities(MainActivity a){StringBuilder s=new StringBuilder("Android "+android.os.Build.VERSION.RELEASE+" · API "+android.os.Build.VERSION.SDK_INT+"\nRoot для лаунчера не требуется.\n");
  s.append("CPU: ").append(android.os.Build.HARDWARE).append(" · доступно ядер: ").append(Runtime.getRuntime().availableProcessors()).append("\nABI: ").append(android.text.TextUtils.join(", ",android.os.Build.SUPPORTED_ABIS)).append("\n");
  s.append(a.stats.cpuPercent>=0?"Общая загрузка CPU: "+a.stats.cpuPercent+"%":"Прошивка не предоставляет общую загрузку CPU приложению.").append("\n");
  s.append("Распознавание речи: ").append(android.speech.SpeechRecognizer.isRecognitionAvailable(a)?"служба найдена (микрофон проверяется отдельно)":"нет доступной службы").append("\n");
  try{s.append("TV Input: ").append(((android.media.tv.TvInputManager)a.getSystemService(Context.TV_INPUT_SERVICE)).getTvInputList().size()).append("\n");}catch(Exception e){s.append("TV Input недоступен\n");}
  s.append("Системная заставка: ").append(new Intent("android.settings.DREAM_SETTINGS").resolveActivity(a.getPackageManager())!=null?"настройки доступны":"используйте настройки производителя").append("\n");
  s.append("API: ").append(PreviewProfile.configured(a)?"настроен; сеть проверяется запросом":"не настроен").append("\n\nАппаратный Home/голос, сон и 4K зависят от прошивки. Службы доступности включаются вручную. Питание остаётся системным. VPN: открытие приложения и фактический индикатор, без универсальной команды переключения.");
  new LauncherDialogs.Builder(a).setTitle("Возможности").setMessage(s.toString()).setPositiveButton("Закрыть",null).show();
 }
 static void configure(MainActivity a){LinearLayout box=new LinearLayout(a);box.setOrientation(1);box.setPadding(24,12,24,12);EditText url=new EditText(a),api=new EditText(a),weather=new EditText(a);url.setHint("https://ваш-сервер/tv-api/v1/");url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);api.setHint("Токен устройства · API");weather.setHint("Токен устройства · погода");for(EditText v:new EditText[]{url,api,weather}){v.setSingleLine(true);box.addView(v);}api.setInputType(129);weather.setInputType(129);
  try{url.setText(ApiClient.privateJson(a,"api-client.json").getString("base_url"));}catch(Exception ignored){}
  new android.app.AlertDialog.Builder(a).setTitle("Подключение сервисов").setMessage("Здесь только адрес и отдельные токены ТВ. Ключи OpenAI / YouTube / TMDB остаются на сервере. Можно также импортировать через авторизованный ADB без root.").setView(box).setPositiveButton("Сохранить",(d,n)->{try{PreviewApiConfigProvider.configure(a,new JSONObject().put("version",1).put("base_url",url.getText().toString().trim()).put("api_token",api.getText().toString()).put("weather_token",weather.getText().toString()).toString());a.weatherGeneration++;a.weatherAt=-1;Toast.makeText(a,"Подключение сохранено",0).show();}catch(Exception e){Toast.makeText(a,"Нужны HTTPS-адрес /tv-api/v1/ и два токена устройства",1).show();}}).setNegativeButton("Отмена",null).show();
 }
}
