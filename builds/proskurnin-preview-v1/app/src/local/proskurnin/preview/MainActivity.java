package local.proskurnin.preview;
import android.content.pm.*;import android.net.*;import android.text.TextUtils;import android.app.*;import android.os.*;import android.content.*;import android.graphics.*;import android.graphics.drawable.*;import android.view.*;import android.widget.*;import java.util.*;import java.text.*;import java.net.*;import java.io.*;import org.json.*;
public class MainActivity extends Activity {
 LocalWatchStore.Job localWatchJob;
 static final int CAPTION_SIZE=17;
 static final int REQUEST_UNINSTALL=42;
 // One translucent surface for toolbar buttons and currency cards, including focused buttons.
 static final int PANEL_BACKGROUND=0x207f97b0;
 String[] names={"ОККО","Кинопоиск","Иви","YouTube","Zona","LazyMedia Deluxe"};
 String[] pkgs={"tv.okko.androidtv","ru.kinopoisk.tv","ru.ivi.client","com.google.android.youtube.tv","mobi.zona","com.lazycatsoftware.lmd"};
 final int[] colors={0xff701beb,0xffff651a,0xffee1754,0xffde202b,0xff2f83cd,0xff4267af};
 Handler h=new Handler(); SharedPreferences prefs; Screen screen; Bitmap bg; AppArtwork[] icons=new AppArtwork[6]; boolean[] installed=new boolean[6]; int selected=0; volatile int generation=0; boolean top=false,drawer=false; volatile boolean active=false; boolean weatherBusy=false; int weatherGeneration=0; int topIndex=0,extraIndex=0; String network="Сеть",wifiSsid=""; int networkState=0,networkTransport=0,wifiLevel=-1; boolean vpnActive=false,vpnKnown=false; final VpnToggleState vpnToggle=new VpnToggleState(); boolean ratesBusy=false; long ratesAttempt=-1; ConnectivityManager.NetworkCallback networkCallback; ArrayList<Entry> extras=new ArrayList<>(),allApps=new ArrayList<>(); boolean loadingApps=false; String weather="Москва · погода загружается",period=""; long weatherAt=-1; long weatherInterval=300000; String clock="",date=""; boolean longPress=false, confirmDown=false;
 final java.util.concurrent.ExecutorService backgroundWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
 HomeEffects effects; boolean youtubeBusy=false; NetworkSpeedProbe speed; Bitmap previousBg;long backgroundFade;boolean timeReceiverRegistered;
 final BroadcastReceiver timeReceiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(active){weatherAt=-1;updateTime();loadBackground();fetchWeather();h.removeCallbacks(tick);h.post(tick);}}};
 boolean weatherCached=true;
 String cachedWeather(){String value=prefs.getString("weather_value","");if(value.isEmpty())return "Москва · погода недоступна";return value.replace(" · сохранённые данные","").replaceAll(" · сохранено .*","");}
 String weatherStamp(){return WeatherTimestamp.label(prefs.getLong("weather_observed_at",0),prefs.getLong("weather_received_at",prefs.getLong("weather_time",0)),weatherCached);}
 DeviceStats statsReader;DeviceStats.Snapshot stats=new DeviceStats.Snapshot();boolean statsBusy=false;
 final StartupLoadPlan startup=new StartupLoadPlan();
 final Handler widgets=new Handler(Looper.getMainLooper());
 volatile CancellationSignal widgetSession;
 CancellationSignal ratesSession;
 final Runnable[] refreshSlots={null,()->refreshSlot(1),()->refreshSlot(2),()->refreshSlot(3)};
 void refreshSlot(int slot){
  if(!active||widgetSession==null)return;
  if(!startup.due(slot,SystemClock.elapsedRealtime())){scheduleWidget(slot);return;}
  CancellationSignal scheduled=widgetSession;
  if(slot==1)fetchWeather();else if(slot==2)fetchRates();else fetchYoutube();
  if(scheduled==widgetSession)widgets.postDelayed(refreshSlots[slot],60000);
 }
 // Network callbacks can arrive after a queued refresh, especially on wake.
 boolean startupWorkDue(int slot){
  return widgetSession!=null&&startup.confirmDue(slot,SystemClock.elapsedRealtime(),this::refreshNetwork);
 }
 final Runnable wakeNetworkCheck=()->{if(active&&widgetSession==null)refreshNetwork();};
 void scheduleWidget(int slot){
  widgets.removeCallbacks(refreshSlots[slot]);
  widgets.postDelayed(refreshSlots[slot],startup.waitMs(slot,SystemClock.elapsedRealtime()));
 }
 void widgetNetwork(String validated){
  if(!startup.change(validated,SystemClock.elapsedRealtime()))return;
  widgets.removeCallbacksAndMessages(null);
  CancellationSignal old=widgetSession;
  widgetSession=null;
  if(old!=null)old.cancel();
  if(ratesSession!=null)ratesSession.cancel();
  if(validated.isEmpty())return;
  widgetSession=new CancellationSignal();
  ratesSession=new CancellationSignal();
  for(int i=1;i<=3;i++)scheduleWidget(i);
 }
 void widgetFinished(int slot,boolean success){
  if(startup.finish(slot,success,SystemClock.elapsedRealtime()))scheduleWidget(slot);
  if(active)screen.invalidate();
 }
 boolean artworkReady;
 final Runnable showArtwork=()->{if(active){artworkReady=true;loadBackground();}};
 final java.util.concurrent.ExecutorService statsWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
 final Runnable statsTick=new Runnable(){public void run(){if(!active)return;if(!statsBusy){statsBusy=true;final DeviceStats reader=statsReader;statsWorker.execute(()->{final DeviceStats.Snapshot value=reader.read();h.post(()->{statsBusy=false;if(active&&reader==statsReader){stats=value;screen.invalidate();}});});}h.postDelayed(this,5000);}};

 static final String OTHER = "@other";
 AppArrangement arrangement = new AppArrangement(), beforeMove;
 boolean inOther=false, moving=false, arrangementLoaded=false;
 int folderReturnIndex=0, moveStart=0;
 static final AppArtwork.Loader artworkLoader=new AppArtwork.Loader();
 static class Entry {String name,pkg;AppArtwork icon;Entry(String n,String p,AppArtwork b){name=n;pkg=p;icon=b;}}
 AppArtwork appIcon(String pkg){return artworkLoader.peek(pkg);}
 volatile int appsGeneration;
 final java.util.concurrent.ExecutorService appsWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
 void publishArtwork(int token,String pkg,AppArtwork artwork){h.post(()->{
  if(!active||token!=appsGeneration)return;
  for(Entry e:allApps)if(e.pkg.equals(pkg))e.icon=artwork;
  for(Entry e:extras)if(e.pkg.equals(pkg))e.icon=artwork;
  for(int i=0;i<pkgs.length;i++)if(pkgs[i].equals(pkg))icons[i]=artwork;
  screen.invalidate();
 });}
 void refreshApps(){if(loadingApps||!active)return;loadingApps=true;final int token=++appsGeneration;final long artworkStarted=SystemClock.elapsedRealtime();
  final LinkedHashSet<String> saved=new LinkedHashSet<>();saved.addAll(arrangement.home);saved.addAll(arrangement.apps);saved.addAll(arrangement.other);
  appsWorker.execute(()->{try{
   // Show every saved tile before asking PackageManager to discover or rasterize anything.
   for(String pkg:saved){if(!active||token!=appsGeneration)return;AppArtwork art=artworkLoader.restore(this,pkg);if(art!=null)publishArtwork(token,pkg,art);}
   h.post(()->{if(active&&token==appsGeneration)android.util.Log.i("ProskurninArtwork","cached tiles applied in "+(SystemClock.elapsedRealtime()-artworkStarted)+" ms");});
   ArrayList<Entry> result=new ArrayList<>();ArrayList<ActivityInfo> activities=new ArrayList<>();HashSet<String> seen=new HashSet<>();seen.add(getPackageName());
   for(String cat:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER})for(ResolveInfo r:getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat),0)){
    if(!active||token!=appsGeneration)return;
    String pkg=r.activityInfo.packageName;if(r.activityInfo.enabled&&r.activityInfo.applicationInfo.enabled&&seen.add(pkg)){result.add(new Entry(r.loadLabel(getPackageManager()).toString(),pkg,artworkLoader.peek(pkg)));activities.add(r.activityInfo);}
   }
   result.sort((a,b)->java.text.Collator.getInstance(new Locale("ru")).compare(a.name,b.name));
   h.post(()->{if(!active||token!=appsGeneration)return;allApps=result;if(!moving){ArrayList<String> available=new ArrayList<>();for(Entry e:allApps)available.add(e.pkg);arrangement.reconcile(available);saveArrangement();}else rebuildExtras();screen.invalidate();});
   for(ActivityInfo activity:activities){if(!active||token!=appsGeneration)return;AppArtwork before=artworkLoader.peek(activity.packageName);AppArtwork art=artworkLoader.load(this,activity);if(art!=before||!saved.contains(activity.packageName))publishArtwork(token,activity.packageName,art);}
   if(active&&token==appsGeneration)artworkLoader.retain(this,seen);
  }catch(RuntimeException ignored){}finally{h.post(()->{if(token==appsGeneration)loadingApps=false;});}});
 }
 Entry entry(String pkg){for(Entry e:allApps)if(e.pkg.equals(pkg))return e;String label=prefs.getString("favorite_label_"+pkg,pkg);return new Entry(label,pkg,appIcon(pkg));}
 ArrayList<String> readPackages(JSONArray array){ArrayList<String> result=new ArrayList<>();if(array!=null)for(int i=0;i<array.length();i++){String pkg=array.optString(i,"");if(!pkg.isEmpty()&&!pkg.equals(getPackageName())&&!result.contains(pkg))result.add(pkg);}return result;}
 void loadFavorites(){
  if(!arrangementLoaded){
   boolean loaded=false;try{JSONObject data=new JSONObject(prefs.getString("app_arrangement_v1",""));arrangement.home.addAll(readPackages(data.getJSONArray("home")));arrangement.apps.addAll(readPackages(data.getJSONArray("apps")));arrangement.other.addAll(readPackages(data.getJSONArray("other")));loaded=true;}catch(Exception ignored){arrangement=new AppArrangement();}
   if(!loaded){ArrayList<String> initial=new ArrayList<>(Arrays.asList(pkgs));initial.set(3,prefs.getBoolean("smarttube",true)?"org.smarttube.stable":"com.google.android.youtube.tv");try{initial=readPackages(new JSONArray(prefs.getString("favorites","")));}catch(Exception ignored){}arrangement.home.addAll(initial.subList(0,Math.min(6,initial.size())));if(!prefs.contains("favorites_before_arrangement"))prefs.edit().putString("favorites_before_arrangement",prefs.getString("favorites",new JSONArray(initial).toString())).apply();}
   arrangementLoaded=true;
  }
  refreshFavoriteVisuals();
 }
 void rebuildExtras(){extras=new ArrayList<>();for(String pkg:inOther?arrangement.other:arrangement.apps)extras.add(entry(pkg));if(!inOther)extras.add(new Entry("Прочее",OTHER,null));extraIndex=Math.max(0,Math.min(extraIndex,extras.size()-1));}
 void refreshFavoriteVisuals(){pkgs=arrangement.home.toArray(new String[0]);names=new String[pkgs.length];icons=new AppArtwork[pkgs.length];installed=new boolean[pkgs.length];for(int i=0;i<pkgs.length;i++){Entry e=entry(pkgs[i]);names[i]=e.name;icons[i]=e.icon;installed[i]=e.icon!=null;for(Entry app:allApps)if(app.pkg.equals(pkgs[i]))installed[i]=true;}selected=Math.max(0,Math.min(selected,pkgs.length-1));rebuildExtras();}
 void saveArrangement(){
  refreshFavoriteVisuals();try{JSONObject data=new JSONObject();data.put("home",new JSONArray(arrangement.home));data.put("apps",new JSONArray(arrangement.apps));data.put("other",new JSONArray(arrangement.other));SharedPreferences.Editor edit=prefs.edit().putString("app_arrangement_v1",data.toString());for(Entry e:allApps)edit.putString("favorite_label_"+e.pkg,e.name);edit.apply();}catch(JSONException ignored){}screen.invalidate();
 }
 Intent launchIntent(String pkg){Intent intent=getPackageManager().getLeanbackLaunchIntentForPackage(pkg);return intent!=null?intent:getPackageManager().getLaunchIntentForPackage(pkg);}
 boolean readyApps(){if(loadingApps){Toast.makeText(this,"Список приложений обновляется — повторите через секунду",0).show();return false;}return true;}
 void chooseFavoriteSlot(){new LauncherDialogs.Builder(this).setTitle("Приложения главного экрана").menu(()->{ArrayList<String> labels=new ArrayList<>();for(int i=0;i<pkgs.length;i++)labels.add((i+1)+". "+names[i]);if(pkgs.length<6)labels.add("Добавить приложение");return labels.toArray(new String[0]);},(d,n)->{drawer=false;inOther=false;top=false;if(n<pkgs.length){selected=n;appMenu(pkgs[n]);}else pickFavorite(n);screen.invalidate();}).setNegativeButton("Закрыть",null).show();}
 void pickFavorite(int slot){pickFavorite(slot,null);}
 void pickFavorite(final int slot,DialogInterface parent){if(!readyApps())return;final ArrayList<Entry> choices=new ArrayList<>(allApps);String[] labels=new String[choices.size()];for(int i=0;i<choices.size();i++){Entry e=choices.get(i);int n=arrangement.home.indexOf(e.pkg);labels[i]=e.name+(n>=0?" · место "+(n+1):arrangement.other.contains(e.pkg)?" · Прочее":"");}new LauncherDialogs.Builder(this).setTitle("Приложение для места "+(slot+1)).setItems(labels,(d,n)->{String pkg=choices.get(n).pkg;if(arrangement.home.contains(pkg)&&slot==arrangement.home.size()){Toast.makeText(this,"Уже на главном экране",0).show();return;}if(arrangement.pin(pkg,slot)){selected=slot;saveArrangement();if(parent!=null)parent.dismiss();}}).setNegativeButton("Отмена",null).show();}
 String focusedPackage(){if(drawer)return extras.isEmpty()?null:extras.get(extraIndex).pkg;return pkgs.length==0?null:pkgs[selected];}
 void appMenu(final String pkg){
  if(pkg==null){chooseFavoriteSlot();return;}if(OTHER.equals(pkg)){closeMenus();openOther();return;}if(!readyApps())return;
  boolean favorite=arrangement.home.contains(pkg),hidden=arrangement.other.contains(pkg);
  ArrayList<String> labels=new ArrayList<>(Arrays.asList("Переместить",favorite?"Заменить приложение":"На главный экран",hidden?"Вернуть в список приложений":"В папку «Прочее»"));if(favorite)labels.add("Убрать с главного экрана");
  final int removeIndex=canUninstallFromMenu(pkg)?labels.size():-1;if(removeIndex>=0)labels.add("Удалить приложение…");
  new LauncherDialogs.Builder(this).setTitle(entry(pkg).name).menu(()->labels.toArray(new String[0]),(d,n)->{
   if(n==0){closeMenus();beginMove(pkg);}
   else if(n==1){
    if(favorite)pickFavorite(arrangement.home.indexOf(pkg),d);
    else {d.dismiss();pinApp(pkg);}
   }else if(n==2){
    if(hidden){arrangement.restore(pkg);saveArrangement();d.dismiss();}
    else hideApp(pkg,d);
   }else if(favorite&&n==3){arrangement.unpin(pkg);saveArrangement();d.dismiss();}
   else if(n==removeIndex)confirmUninstall(pkg,d);
  }).setNegativeButton("Отмена",null).show();
 }
 boolean canUninstallFromMenu(String pkg){
  if(pkg==null||pkg.equals(getPackageName())||"local.proskurnin.remote".equals(pkg)||"com.neilturner.aerialviews".equals(pkg))return false;
  try{ApplicationInfo info=getPackageManager().getApplicationInfo(pkg,0);return (info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0;}catch(Exception ignored){return false;}
 }
 void confirmUninstall(final String pkg,DialogInterface parent){
  if(!canUninstallFromMenu(pkg)){Toast.makeText(this,"Это системное или защищённое приложение",0).show();return;}
  String label=entry(pkg).name;
  new LauncherDialogs.Builder(this).setTitle("Удалить приложение?").setMessage("«"+label+"» и его данные будут удалены с телевизора. Далее откроется системное подтверждение Android.").setPositiveButton("Продолжить",(d,n)->{
   try{Intent intent=new Intent(Intent.ACTION_UNINSTALL_PACKAGE,Uri.fromParts("package",pkg,null));intent.putExtra(Intent.EXTRA_RETURN_RESULT,true);startActivityForResult(intent,REQUEST_UNINSTALL);parent.dismiss();}
   catch(Exception e){Toast.makeText(this,"Не удалось открыть системное удаление",0).show();}
  }).setNegativeButton("Отмена",null).show();
 }
 void pinApp(final String pkg){if(arrangement.home.size()<6){arrangement.pin(pkg,-1);saveArrangement();return;}String[] labels=new String[names.length];for(int i=0;i<names.length;i++)labels[i]=(i+1)+". "+names[i];new LauncherDialogs.Builder(this).setTitle("Шесть мест заняты · кого заменить?").setItems(labels,(d,n)->{arrangement.pin(pkg,n);saveArrangement();}).setNegativeButton("Отмена",null).show();}
 void hideApp(final String pkg,DialogInterface parent){
  if(!arrangement.home.contains(pkg)){arrangement.hide(pkg,null);saveArrangement();parent.dismiss();return;}
  final ArrayList<String> choices=new ArrayList<>(arrangement.apps);String[] labels=new String[choices.size()+1];labels[0]="Без замены · сократить главный ряд";for(int i=0;i<choices.size();i++)labels[i+1]=entry(choices.get(i)).name;
  new LauncherDialogs.Builder(this).setTitle("В «Прочее» · что поставить вместо?").setItems(labels,(d,n)->{arrangement.hide(pkg,n==0?null:choices.get(n-1));saveArrangement();parent.dismiss();}).setNegativeButton("Отмена",null).show();
 }
 void openOther(){folderReturnIndex=extraIndex;inOther=true;drawer=true;extraIndex=0;rebuildExtras();screen.invalidate();}
 void beginMove(String pkg){confirmDown=false;longPress=false;beforeMove=arrangement.copy();moving=true;top=false;if(arrangement.home.contains(pkg)){drawer=false;inOther=false;selected=arrangement.home.indexOf(pkg);moveStart=selected;}else{drawer=true;inOther=arrangement.other.contains(pkg);rebuildExtras();extraIndex=(inOther?arrangement.other:arrangement.apps).indexOf(pkg);moveStart=extraIndex;}screen.requestFocus();screen.invalidate();}
 void finishMove(boolean save){if(!moving)return;moving=false;if(!save){arrangement=beforeMove;if(drawer)extraIndex=moveStart;else selected=moveStart;}beforeMove=null;if(save)saveArrangement();else{refreshFavoriteVisuals();screen.invalidate();}}
 void backToApps(){if(moving){finishMove(false);return;}if(inOther){inOther=false;extraIndex=folderReturnIndex;rebuildExtras();}else if(drawer){drawer=false;}else top=false;updateSpeedFocus();screen.invalidate();}
 void refreshWifiSignal(){wifiLevel=-1;wifiSsid="";if(networkTransport!=2)return;try{android.net.wifi.WifiManager wm=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);android.net.wifi.WifiInfo info=wm.getConnectionInfo();if(info!=null&&info.getSupplicantState()==android.net.wifi.SupplicantState.COMPLETED){wifiLevel=WifiSignal.level(info.getRssi());wifiSsid=WifiName.clean(info.getSSID());}}catch(SecurityException ignored){}
  if(wifiSsid.isEmpty())try{NetworkInfo info=((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).getNetworkInfo(ConnectivityManager.TYPE_WIFI);if(info!=null&&info.isConnected())wifiSsid=WifiName.clean(info.getExtraInfo());}catch(SecurityException ignored){}
 }
 final BroadcastReceiver wifiSignalReceiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(active){refreshWifiSignal();screen.invalidate();}}};boolean wifiReceiverRegistered=false;
 void refreshNetwork(){
  String connection="";
  try{
   ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
   Network activeNetwork=cm.getActiveNetwork();
   NetworkCapabilities n=cm.getNetworkCapabilities(activeNetwork);
   TreeSet<String> links=new TreeSet<>();
   vpnActive=false;
   int physical=0;
   for(Network candidate:cm.getAllNetworks()){
    NetworkCapabilities caps=cm.getNetworkCapabilities(candidate);
    if(caps==null)continue;
    if(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){vpnActive=true;continue;}
    links.add(candidate.toString());
    if(caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))physical|=1;
    if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))physical|=2;
   }
   vpnKnown=true;
   networkState=n==null?0:n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?2:1;
   networkTransport=n==null?0:n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?1:n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?2:3;
   if(n!=null){
    connection=activeNetwork.toString();
    // A VPN can keep its network ID while the underlying Wi-Fi or LAN changes.
    if(n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){
     connection+=":"+links;
     if(networkTransport==3&&(physical==1||physical==2))networkTransport=physical;
    }
    connection+=":"+networkTransport+":"+vpnActive;
   }
   network=networkTransport==0?"Нет сети":networkTransport==1?"LAN":networkTransport==2?"Wi-Fi":"Сеть · тип неизвестен";
  }catch(Exception e){
   vpnKnown=false;network="Неизвестно";networkState=1;networkTransport=3;
  }
  NetBringupPolicy bringup=NetBringup.view();
  boolean graceOver=bringup!=null&&!bringup.done&&!bringup.waiting(SystemClock.elapsedRealtime());
  widgetNetwork(active&&(networkState==2||networkState==1&&graceOver)?connection:"");
  refreshWifiSignal();
  if(networkState==1)network+=" · интернет не подтверждён";
  if(speed!=null){speed.networkChanged(connection);updateSpeedFocus();}
 }
 void updateSpeedFocus(){
  if(speed!=null)speed.focus(active&&top&&!drawer&&hasWindowFocus()&&quickAction(topIndex)==1&&networkState==2);
 }
 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);if(effects!=null)effects.focus();
  updateSpeedFocus();
 }
 void openIntent(Intent i){try{if(i.resolveActivity(getPackageManager())!=null)startActivity(i);else Toast.makeText(this,"Экран недоступен на этой прошивке",0).show();}catch(Exception e){Toast.makeText(this,"Не удалось открыть экран",0).show();}}
 void profile(){String name=prefs.getString("google_account","");if(!name.isEmpty()){openAccount(name);return;}try{startActivityForResult(android.accounts.AccountManager.newChooseAccountIntent(null,null,new String[]{"com.google"},null,null,null,null),41);}catch(Exception e){openIntent(new Intent("android.settings.SETTINGS"));}}
 void openAccount(String name){openIntent(new Intent("android.settings.ACCOUNT_SYNC_SETTINGS").setPackage("com.android.tv.settings").putExtra("account_name",name));}
 protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==REQUEST_UNINSTALL){h.postDelayed(()->{if(active)refreshApps();},500);if(result==RESULT_OK)Toast.makeText(this,"Список приложений обновлён",0).show();return;}if(request==41&&result==RESULT_OK&&data!=null){String name=data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME);if(name!=null&&!name.isEmpty()){prefs.edit().putString("google_account",name).apply();openAccount(name);}}}
 void dreamSettings(){openIntent(new Intent().setComponent(new ComponentName("com.android.tv.settings","com.android.tv.settings.device.display.daydream.DaydreamActivity")));}
 void startChosenDream(){if(UniversalProfile.enabled(this)){dreamSettings();return;}String chosen=android.provider.Settings.Secure.getString(getContentResolver(),"screensaver_components");boolean valid=false;if(chosen!=null)for(String item:chosen.split(",")){try{ComponentName component=ComponentName.unflattenFromString(item.trim());if(component==null)continue;android.content.pm.ServiceInfo info=getPackageManager().getServiceInfo(component,0);if(info.enabled&&info.applicationInfo.enabled&&"android.permission.BIND_DREAM_SERVICE".equals(info.permission)){valid=true;break;}}catch(Exception ignored){}}if(!valid){Toast.makeText(this,"Выбранная заставка недоступна. Выберите установленную.",Toast.LENGTH_LONG).show();dreamSettings();return;}openIntent(new Intent().setComponent(new ComponentName("com.android.systemui","com.android.systemui.Somnambulator")));}
 void dreamMenu(){new LauncherDialogs.Builder(this).setTitle("Заставка").menu(()->new String[]{"Предпросмотр заставки","Выбрать заставку и таймер","Кэш видео · 5 роликов / 300 МБ"},(d,n)->{if(n==0)startChosenDream();else if(n==1)dreamSettings();else startActivity(new Intent(this,DreamCacheActivity.class));}).setNegativeButton("Закрыть",null).show();}
 void sources(){if(PreviewProfile.enabled(this)||UniversalProfile.enabled(this)){PreviewProfile.sources(this);return;}Intent i=new Intent("com.android.tv.action.VIEW_INPUTS").setPackage("com.mediatek.wwtv.tvcenter");if(i.resolveActivity(getPackageManager())==null)i.setPackage(null);openIntent(i);}
 void weatherSettings(){new LauncherDialogs.Builder(this).setTitle("Погода · Москва").menu(()->new String[]{"Обновить сейчас","Сервер погоды: "+(prefs.getBoolean("weather_server",true)?"вкл":"выкл"),"Источники и обновление"},(d,n)->{if(n==0){weatherAt=-1;fetchWeather();}else if(n==1){prefs.edit().putBoolean("weather_server",!prefs.getBoolean("weather_server",true)).apply();weatherGeneration++;weatherAt=-1;if(!weatherBusy)fetchWeather();}else new LauncherDialogs.Builder(this).setTitle("Источники погоды").setMessage("Open-Meteo → wttr.in\nОбновление каждые 30 минут. При сбое показываются сохранённые данные с пометкой.\n\nСервер помогает получить данные, если источник недоступен напрямую. При выключении остаются только прямые запросы.\n\nopen-meteo.com · wttr.in").setPositiveButton("Закрыть",null).show();}).setNegativeButton("Закрыть",null).show();}
 boolean showConnecting(){
  NetBringupPolicy plan=NetBringup.view();
  if(plan==null||plan.done||!plan.eligible)return false;
  String label=plan.label(SystemClock.elapsedRealtime());
  Toast.makeText(this,label.isEmpty()?"Сеть подключается…":label,Toast.LENGTH_SHORT).show();
  return true;
 }
 void toggleVpn(){if(showConnecting())return;if(vpnToggle.pending)return;refreshNetwork();if(!vpnKnown){Toast.makeText(this,"Не удалось определить состояние VPN",Toast.LENGTH_LONG).show();return;}vpnToggle.begin(vpnActive,SystemClock.elapsedRealtime());String action=vpnToggle.target?"connect_without_ui":"disconnect_without_ui";Intent i=null;for(String pkg:new String[]{"com.happproxy","su.happ.proxyutility"}){Intent candidate=new Intent(Intent.ACTION_VIEW,Uri.parse("happ://"+action)).setPackage(pkg);if(candidate.resolveActivity(getPackageManager())!=null){i=candidate;break;}}try{if(i==null)throw new ActivityNotFoundException();startActivity(i);h.removeCallbacks(vpnCheck);h.postDelayed(vpnCheck,500);}catch(Exception e){vpnToggle.cancel();Toast.makeText(this,"Команда VPN недоступна в установленном Happ",Toast.LENGTH_LONG).show();}screen.invalidate();}
 final Runnable vpnCheck=new Runnable(){public void run(){if(!active)return;refreshNetwork();int result=vpnToggle.poll(vpnActive,vpnKnown,SystemClock.elapsedRealtime());screen.invalidate();if(result<0)Toast.makeText(MainActivity.this,"VPN не подтвердил переключение",Toast.LENGTH_LONG).show();else if(vpnToggle.pending)h.postDelayed(this,500);}};
 int quickCount(){return (prefs.getBoolean("vpn_button",true)?5:4)+(prefs.getBoolean("ai_enabled",true)?1:0);}
 int quickAction(int slot){boolean ai=prefs.getBoolean("ai_enabled",true);if(ai&&slot==0)return 5;int index=slot-(ai?1:0);return prefs.getBoolean("vpn_button",true)?new int[]{0,1,4,6,2}[index]:new int[]{0,1,6,2}[index];}
 String youtubeUpdated(){try{JSONObject data=new JSONObject(prefs.getString("youtube_data",""));return "\n\nПоследний замер: "+new SimpleDateFormat("dd.MM HH:mm",new Locale("ru")).format(new Date(data.getLong("fetched_at")*1000))+(prefs.getBoolean("youtube_error",false)?" · обновление пока недоступно":"");}catch(Exception e){return "\n\nЗамеров пока нет";}}
 void youtubeSettings(){new LauncherDialogs.Builder(this).setTitle("YouTube · @ProskurninLife").menu(()->new String[]{"Счётчик: "+(prefs.getBoolean("youtube_enabled",true)?"вкл":"выкл"),"Интервал: "+prefs.getInt("youtube_minutes",5)+" мин","О счётчике","Новый подписчик"},(d,n)->{if(n==3){effects.subscriberSettings();return;}if(n==0){prefs.edit().putBoolean("youtube_enabled",!prefs.getBoolean("youtube_enabled",true)).apply();effects.counterChanged();fetchYoutube();screen.invalidate();}else if(n==1){final int[] choices={5,10,15,30,60};new LauncherDialogs.Builder(this).setTitle("Обновлять не чаще чем раз в…").setItems(new String[]{"5 минут","10 минут","15 минут","30 минут","60 минут"},(dd,k)->{prefs.edit().putInt("youtube_minutes",choices[k]).apply();fetchYoutube();}).setNegativeButton("Отмена",null).show();}else new LauncherDialogs.Builder(this).setTitle("Публичный счётчик").setMessage("YouTube округляет публичное число подписчиков. Динамика — разница с последним сохранённым замером за вчера (UTC), а не история из API. Если замера нет, динамика скрыта.  Обновление зависит от YouTube. При отсутствии сети показываем последнее значение до суток. Время последнего обновления показано ниже. Недельный прирост отключён.\n\nДля отзыва ключа: Google Cloud → APIs & Services → Credentials. Для отключения достаточно выключить счётчик здесь."+youtubeUpdated()).setPositiveButton("Закрыть",null).show();}).setNegativeButton("Закрыть",null).show();}
 void fetchYoutube(){if(!active||!startupWorkDue(3)||youtubeBusy||!prefs.getBoolean("youtube_enabled",true))return;int minutes=prefs.getInt("youtube_minutes",5);long interval=Math.max(300000L,minutes*60000L),now=System.currentTimeMillis(),last=prefs.getLong("youtube_attempt",0);if(!startup.retrying(3)&&now>=last&&now-last<interval)return;youtubeBusy=true;CancellationSignal session=widgetSession;prefs.edit().putLong("youtube_attempt",now).apply();new Thread(()->{boolean ok=false;try{JSONObject result=ApiClient.request(this,"youtube/channel?interval="+(interval/1000),null,session);session.throwIfCanceled();ok=!result.optBoolean("stale");JSONObject feed=result.optJSONObject("subscribers");
  result.remove("subscribers");
  if(feed!=null&&!result.optBoolean("stale"))h.post(()->{if(session==widgetSession)effects.accept(feed);});
  prefs.edit().putString("youtube_data",result.toString()).putBoolean("youtube_error",result.optBoolean("stale",false)).apply();android.util.Log.i("ProskurninAPI","YouTube counter updated via RU -> US");}catch(Exception ignored){if(!session.isCanceled())prefs.edit().putBoolean("youtube_error",true).apply();}finally{final boolean success=ok;h.post(()->{youtubeBusy=false;widgetFinished(3,success);});}},"youtube-counter").start();}
 void quick(){int action=quickAction(topIndex);if(action==6){showTaskSwitcher(true, false, System.currentTimeMillis());return;}if(PreviewProfile.enabled(this)&&action==2){PreviewProfile.settings(this);return;}if(action==0)sources();else if(action==1){
  NetBringupPolicy status=NetBringup.view();
  if(status!=null&&status.lan&&!status.done)openIntent(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));
  else if(status!=null&&status.expired(SystemClock.elapsedRealtime()))openIntent(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
  else WifiAccess.open(this);
 }else if(action==3)profile();else if(action==4)toggleVpn();else if(action==5)startActivity(new Intent(this,MovieActivity.class));else rootSettings();}
 void rootSettings(){
  final boolean universal=UniversalProfile.enabled(this);
  new LauncherDialogs.Builder(this).setCustomTitle(versionTitle("Настройки"))
   .menu(()->{
    return new String[]{
     "Настройки телевизора","Оформление экрана","Погода и поставщики",
     "Кнопка VPN: "+settingState("vpn_button",true),"Приложения главного экрана","Счётчик YouTube",
     "AI-подбор: "+settingState("ai_enabled",true),"Кнопка помощника: "+settingState("voice_key_enabled",!universal),
     "Диалог с AI","Заставка","Пульт с телефона","Кнопки приложений на пульте",
     "Меню питания","Звук","Сон и питание","Дополнительно"};
   },(d,n)->{
    switch(n){
     case 0:openIntent(new Intent("android.settings.SETTINGS"));break;
     case 1:appearance();break;
     case 2:weatherSettings();break;
     case 3:case 6:
      String key=n==3?"vpn_button":"ai_enabled";
      prefs.edit().putBoolean(key,!prefs.getBoolean(key,true)).apply();
      topIndex=Math.min(topIndex,quickCount()-1);screen.invalidate();break;
     case 4:chooseFavoriteSlot();break;
     case 5:youtubeSettings();break;
     case 7:prefs.edit().putBoolean("voice_key_enabled",!prefs.getBoolean("voice_key_enabled",!universal)).apply();break;
     case 8:startActivity(new Intent(this,AssistantActivity.class));break;
     case 9:dreamMenu();break;
     case 10:openIntent(new Intent().setClassName("local.proskurnin.remote","local.proskurnin.remote.RemoteActivity"));break;
     case 11:startActivity(new Intent(this,AppKeySettingsActivity.class));break;
     case 12:powerSettings();break;
     case 13:SoundMenu.show(this);break;
     case 14:PanelSleep.menu(this);break;
     case 15:extraSettings();break;
    }
   }).setNegativeButton("Закрыть",null).show();
 }
 String settingState(String key,boolean fallback){return prefs.getBoolean(key,fallback)?"вкл":"выкл";}
 void powerSettings(){
  boolean universal=UniversalProfile.enabled(this);
  new LauncherDialogs.Builder(this).setTitle("Меню питания")
   .menu(()->new String[]{"Открыть меню питания",
    "Удержание Power · "+(universal?"меню телевизора":prefs.getBoolean("power_menu",false)?"Proskurnin":"меню телевизора")},
    (d,n)->{
     if(n==0){
      if(!universal && prefs.getBoolean("power_menu",false))startActivity(new Intent(this,PowerMenuActivity.class));
      else UniversalProfile.powerDialog(this);
     }else if(!universal)togglePowerMenu(d);
     else new LauncherDialogs.Builder(this).setTitle("Удержание Power")
      .setMessage("Кнопкой Power управляет телевизор. Для сна с Wi-Fi откройте «Сон и питание» в настройках лаунчера.")
      .setNegativeButton("Назад",null).show();
    }).setNegativeButton("Назад",null).show();
 }
 void previousHome(){
  if(UniversalProfile.enabled(this))UniversalProfile.otherHome(this);
  else openIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    .setComponent(new ComponentName("com.google.android.tvlauncher","com.google.android.tvlauncher.MainActivity"))
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
 }
 void extraSettings(){
  boolean universal=UniversalProfile.enabled(this);
  boolean manualBoot=!universal&&!nativeHome();
  new LauncherDialogs.Builder(this).setTitle("Дополнительно").menu(()->{
   ArrayList<String> items=new ArrayList<>(Arrays.asList("Подключение API","Возможности телевизора",
     "Выбор главного экрана Android","Открыть прежний главный экран","Службы кнопок",
     "Что посмотрим?","Фон лаунчера"));
   items.add("Резервный автозапуск · "+(manualBoot?settingState("boot_home",true):"управляет ТВ"));
   return items.toArray(new String[0]);
  },(d,n)->{
   switch(n){
    case 0:if(universal)UniversalProfile.configure(this);
     else new LauncherDialogs.Builder(this).setTitle("Подключение API")
      .setMessage("В этой сборке подключение настраивается при установке. Статус — "+UniversalProfile.apiStatus(this)+".")
      .setNegativeButton("Назад",null).show();
     break;
    case 1:UniversalProfile.capabilities(this);break;
    case 2:openIntent(new Intent("android.settings.HOME_SETTINGS"));break;
    case 3:previousHome();break;
    case 4:openIntent(new Intent("android.settings.ACCESSIBILITY_SETTINGS"));break;
    case 5:startActivity(new Intent(this,MovieActivity.class));break;
    case 6:backgroundSettings();break;
    case 7:
     if(manualBoot)prefs.edit().putBoolean("boot_home",!prefs.getBoolean("boot_home",true)).apply();
     else new LauncherDialogs.Builder(this).setTitle("Резервный автозапуск")
      .setMessage(universal?"На этом ТВ запуском главного экрана управляют Android и служба Home.":"Главный экран запускается через HomeRouter. Отдельный автозапуск не требуется.")
      .setNegativeButton("Назад",null).show();
     break;
   }
  }).setNegativeButton("Назад",null).show();
 }
 void togglePowerMenu(DialogInterface d){
  if(prefs.getBoolean("power_menu",false)){prefs.edit().putBoolean("power_menu",false).apply();}else new Thread(()->{boolean ready="READY".equals(PowerControl.request("PING"));h.post(()->{if(!((AlertDialog)d).isShowing())return;if(ready)prefs.edit().putBoolean("power_menu",true).apply();LauncherDialogs.refresh(d);Toast.makeText(this,ready?"Меню питания включено":"Помощник питания не установлен или недоступен",1).show();});}).start();
 }

 final Runnable tick=new Runnable(){public void run(){if(!active)return; updateTime(); refreshNetwork();  loadBackground();screen.invalidate();h.postDelayed(this,60000-System.currentTimeMillis()%60000);}};
 static boolean homeResumed;
 private boolean homeStarted;
 private TaskSwitcher switcher;
 private long firstRouterWallTime;
 private final SberHomeRequests routerRequests = new SberHomeRequests();

 private void showTaskSwitcher(boolean fromHome, boolean routed, long historyEnd) {
  if (switcher != null) return;
  switcher = new TaskSwitcher(this, fromHome, routed, historyEnd,
          () -> { if (routed && !fromHome) moveTaskToBack(true); }, () -> switcher = null);
 }

 private void routerHome(Intent intent) {
  if (!Intent.ACTION_MAIN.equals(intent.getAction()) || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
  if (!SberWakePolicy.supported(UniversalProfile.enabled(this), Build.MODEL, Build.DEVICE)) return;
  android.net.Uri sender = getReferrer();
  if (sender == null || !"local.proskurnin.homerouter".equals(sender.getHost())) return;
  long delivery = SystemClock.uptimeMillis();
  long now = SberHomeRequests.requestTime(intent.getLongExtra("local.proskurnin.homerouter.sent_uptime", -1), delivery);
  boolean serviceConnected = HomeKeyService.current != null;
  if (routerRequests.accept(now, TaskSwitcher.interval(this), homeStarted, serviceConnected)) {
   showTaskSwitcher(routerRequests.fromHome, true, firstRouterWallTime);
  } else if (!serviceConnected && !routerRequests.suppressing(now)) {
   firstRouterWallTime = System.currentTimeMillis() - (delivery - now);
   if (switcher != null) switcher.dismiss();
  }
 }

 @Override protected void onStop() {
  homeStarted = false;
  if (switcher != null) switcher.dismiss();
  super.onStop();
 }

 public void onCreate(Bundle b){super.onCreate(b);TvPresence.start(this);getWindow().setBackgroundDrawable(new ColorDrawable(0xff10141d));getWindow().getDecorView().setSystemUiVisibility(5894);prefs=getSharedPreferences("preview",0);PreviewProfile.initialize(this);UniversalProfile.initialize(this);speed=new NetworkSpeedProbe(this,()->{if(active)screen.invalidate();});if(prefs.contains("yandex_key"))prefs.edit().remove("yandex_key").apply();if(prefs.contains("weather_value"))weather=cachedWeather();screen=new Screen();effects=new HomeEffects(this);setContentView(effects);if(b==null)routerHome(getIntent());}

 void closeMenus(){homeDialogs.close(d->{if(d.isShowing())d.dismiss();});}
 final HomeDialogs<AlertDialog> homeDialogs = new HomeDialogs<>();
 @Override protected void onNewIntent(Intent intent) {
  super.onNewIntent(intent);
  setIntent(intent);
  if (intent.hasCategory(Intent.CATEGORY_HOME)) {
   homeDialogs.close(d -> { if (d.isShowing()) d.dismiss(); });
   if (backgroundMenu != null) backgroundMenu.stopTransfer();
   confirmDown = false;
   finishMove(false);
   drawer = inOther = top = false;
   updateSpeedFocus();
   screen.invalidate();
  }
  // A second Home can open the switcher. Do not dismiss that new window.
  routerHome(intent);
 }
 public void onBackPressed(){backToApps();}
 private boolean resumed;
 private final Runnable releaseArtwork=()->{
  if(active)return;
  artworkLoader.releaseMemory();
  Arrays.fill(icons,null);
  for(Entry entry:allApps)entry.icon=null;
  for(Entry entry:extras)entry.icon=null;
 };

 @Override public void onTrimMemory(int level){
  super.onTrimMemory(level);
  if(level>=TRIM_MEMORY_RUNNING_LOW){
   previousBg=null;
   if(!active){h.removeCallbacks(releaseArtwork);releaseArtwork.run();}
   else if(level==TRIM_MEMORY_RUNNING_CRITICAL)artworkLoader.releaseMemory();
  }
 }

 @Override protected void onResume(){
  super.onResume();
  resumed=homeResumed=homeStarted=true;
  UniversalProfile.resumedHome(this);
  registerReceiver(phoneKeys,new IntentFilter("local.proskurnin.REMOTE_NAV"),"local.proskurnin.permission.REMOTE_AI",null);
  displayChanged(getSystemService(PowerManager.class).isInteractive());
 }

 // Some firmware keeps a resumed Home while the panel is asleep.
 void displayChanged(boolean awake){
  boolean visible=resumed&&awake;
  if(visible==active)return;
  active=visible;
  if(visible){
   h.removeCallbacks(releaseArtwork);
   ResourceCare.schedule(this);
   localWatchJob=LocalWatchStore.refresh(this,null);
   effects.focus();
   IntentFilter tf=new IntentFilter(Intent.ACTION_TIME_CHANGED);
   tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
   registerReceiver(timeReceiver,tf);
   timeReceiverRegistered=true;
   statsReader=new DeviceStats(this);
   h.post(statsTick);
   loadFavorites();
   watchNetwork();
   h.postDelayed(wakeNetworkCheck,17000);
   h.postDelayed(wakeNetworkCheck,NetBringupPolicy.WAIT+250);
   registerReceiver(wifiSignalReceiver,new IntentFilter(android.net.wifi.WifiManager.RSSI_CHANGED_ACTION));
   wifiReceiverRegistered=true;
   if(vpnToggle.pending)h.post(vpnCheck);
   refreshApps();
   h.postDelayed(showArtwork,400);
   h.post(tick);
  }else{
   if(backgroundMenu!=null)backgroundMenu.stopTransfer();
   if(localWatchJob!=null)localWatchJob.cancel();
   appsGeneration++;
   loadingApps=false;
   screen.stopShine();
   if(timeReceiverRegistered){unregisterReceiver(timeReceiver);timeReceiverRegistered=false;}
   if(wifiReceiverRegistered){unregisterReceiver(wifiSignalReceiver);wifiReceiverRegistered=false;}
   updateSpeedFocus();
   h.removeCallbacks(statsTick);
   h.removeCallbacks(wakeNetworkCheck);
   unwatchNetwork();
   widgetNetwork("");
   h.removeCallbacks(showArtwork);artworkReady=false;
   h.removeCallbacks(vpnCheck);
   generation++;
   h.removeCallbacks(tick);
   bg=null;previousBg=null;period="";
   h.postDelayed(releaseArtwork,30000);
  }
 }

 @Override protected void onPause(){
  effects.pause();
  resumed=homeResumed=false;
  unregisterReceiver(phoneKeys);
  confirmDown=false;
  finishMove(false);
  displayChanged(false);
  super.onPause();
 }
 final BroadcastReceiver phoneKeys=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(!active||!getWindow().getDecorView().hasWindowFocus())return;String command=i.getStringExtra("command");int key="UP".equals(command)?19:"DOWN".equals(command)?20:"LEFT".equals(command)?21:"RIGHT".equals(command)?22:"OK".equals(command)?23:"BACK".equals(command)?4:0;if(key==0)return;dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,key));dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,key));setResultCode(android.app.Activity.RESULT_OK);}};
 protected void onDestroy(){h.removeCallbacks(releaseArtwork);effects.close();h.removeCallbacks(statsTick);appsWorker.shutdownNow();statsWorker.shutdownNow();backgroundWorker.shutdownNow();super.onDestroy();}
 void watchNetwork(){if(networkCallback!=null)return;networkCallback=new ConnectivityManager.NetworkCallback(){void changed(){h.post(()->{if(active){refreshNetwork();screen.invalidate();}});}public void onAvailable(Network n){changed();}public void onLost(Network n){changed();}public void onCapabilitiesChanged(Network n,NetworkCapabilities cap){changed();}};try{((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(networkCallback);}catch(Exception e){networkCallback=null;}}
 void unwatchNetwork(){if(networkCallback!=null){try{((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}networkCallback=null;}}
 void fetchRates(){long now=SystemClock.elapsedRealtime();if(!active||!startupWorkDue(2)||!prefs.getBoolean("currency_enabled",true)||ratesBusy||!startup.retrying(2)&&!ClockEstimate.due(now,ratesAttempt,300000))return;ratesAttempt=now;ratesBusy=true;
  CancellationSignal session=ratesSession;
  new Thread(()->{
   boolean ok=false;
   try{ok=CurrencyWidget.fetch(this,session);}finally{
    final boolean success=ok;
    h.post(()->{ratesBusy=false;widgetFinished(2,success);});
   }
  },"rates").start();}
 void updateTime(){Date now=new Date(System.currentTimeMillis());SimpleDateFormat f=new SimpleDateFormat(prefs.getBoolean("clock24",true)?"HH:mm":"h:mm a",new Locale("ru"));clock=f.format(now);date=new SimpleDateFormat("EEEE, d MMMM",new Locale("ru")).format(now);}
 void loadBackground(){
  if(!active||!artworkReady)return;
  if(!prefs.getBoolean("background",true)||!prefs.getBoolean("design",true)){generation++;bg=null;previousBg=null;period="";return;}
  if(!prefs.getBoolean("background_fade",true))previousBg=null;
  String phase=BackgroundConfig.period(Calendar.getInstance().get(Calendar.HOUR_OF_DAY),prefs.getString("background_mode","auto"),BackgroundSettings.hours(prefs));
  final String path="twohour".equals(prefs.getString("background_pack","classic"))?
   BackgroundConfig.localFramePath(prefs.getString("background_series","big-sur"),Calendar.getInstance().get(Calendar.HOUR_OF_DAY)):
   BackgroundConfig.asset(prefs.getString("background_pack","classic"),phase);
  if(path.equals(period))return;period=path;final int token=++generation;
  backgroundWorker.execute(()->{
   if(!active||token!=generation)return;
   Bitmap result=decodeBackground(path);
   if(result==null&&!path.equals("backgrounds/"+phase+".jpg"))result=decodeBackground("backgrounds/"+phase+".jpg");
   final Bitmap ready=result;
   h.post(()->{if(!active||token!=generation)return;
    if(ready!=null){previousBg=prefs.getBoolean("background_fade",true)?bg:null;backgroundFade=SystemClock.elapsedRealtime();bg=ready;}
    else period=""; // retain the current static image; retry on the next minute tick
    screen.invalidate();
   });
  });
 }
 Bitmap decodeBackground(String path){
  try{BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
   try(InputStream in=LocalBackground.open(this,path)){BitmapFactory.decodeStream(in,null,o);}
   if(o.outWidth<=0||o.outHeight<=0)return null;
   o.inSampleSize=1;while(o.outWidth/o.inSampleSize>1920||o.outHeight/o.inSampleSize>1440)o.inSampleSize*=2;
   o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.ARGB_8888;
   try(InputStream in=LocalBackground.open(this,path)){return BitmapFactory.decodeStream(in,null,o);}
  }catch(Exception|OutOfMemoryError e){return null;}
 }
 BackgroundSettings backgroundMenu;
 void backgroundSettings(){if(backgroundMenu==null)backgroundMenu=new BackgroundSettings(this,prefs,()->{period="";loadBackground();screen.invalidate();});backgroundMenu.show();}
 void fetchWeather(){if(!active||!startupWorkDue(1)||weatherBusy||!startup.retrying(1)&&!ClockEstimate.due(SystemClock.elapsedRealtime(),weatherAt,weatherInterval))return;weatherBusy=true;weatherAt=SystemClock.elapsedRealtime();final int token=weatherGeneration;CancellationSignal session=widgetSession;new Thread(()->{WeatherClient.Result result=null;try{result=WeatherClient.fetch(new File(getFilesDir(),(PreviewProfile.enabled(this)||UniversalProfile.enabled(this))?PreviewApiConfigProvider.FILE:"weather-routing.json"),prefs.getBoolean("weather_server",true),()->active&&!session.isCanceled());}catch(Exception ignored){}final WeatherClient.Result ready=result;h.post(()->{weatherBusy=false;if(token!=weatherGeneration){weatherAt=-1;if(active)fetchWeather();return;}if(ready!=null){weatherCached=ready.stale;prefs.edit().putString("weather_value",ready.text).putInt("weather_kind",ready.kind).putBoolean("weather_night",ready.night).putString("weather_wind",String.valueOf(ready.wind)).putLong("weather_time",System.currentTimeMillis()).putLong("weather_observed_at",ready.observedAt).putLong("weather_received_at",ready.receivedAt).apply();weather=ready.text;weatherInterval=1800000;android.util.Log.i("ProskurninWeather","Updated via "+ready.source);}else{weatherCached=true;weatherInterval=300000;weather=cachedWeather();if(!active)weatherAt=-1;}widgetFinished(1,ready!=null&&!ready.stale);});},"weather").start();}
 boolean available(int i){return installed[i];}
 void launch(){String pkg=focusedPackage();if(pkg==null)return;if(OTHER.equals(pkg)){closeMenus();openOther();return;}launchPackage(pkg);}
 void launchPackage(String pkg){Intent i=getPackageManager().getLeanbackLaunchIntentForPackage(pkg);if(i==null)i=getPackageManager().getLaunchIntentForPackage(pkg);if(i==null){Toast.makeText(this,"Приложение ещё не установлено",Toast.LENGTH_SHORT).show();return;}try{startActivity(i);TaskSwitcher.record(prefs,pkg);}catch(Exception e){Toast.makeText(this,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show();}}
 boolean nativeHome(){ResolveInfo r=getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0);return r!=null&&"local.proskurnin.homerouter".equals(r.activityInfo.packageName);}
 android.view.View versionTitle(String title){
  android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);float density=getResources().getDisplayMetrics().density;int pad=Math.round(24*density);box.setPadding(pad,pad,pad,Math.round(10*density));
  android.widget.TextView heading=new android.widget.TextView(this);heading.setText(title);heading.setTextSize(22);box.addView(heading);
  TextView version=new TextView(this);
  version.setTextSize(15);
  version.setTextColor(0xffbcd8f5);
  version.setBackground(LauncherDialogs.focus(this));
  version.setPadding(LauncherDialogs.dp(this,10),LauncherDialogs.dp(this,6),
                     LauncherDialogs.dp(this,10),LauncherDialogs.dp(this,6));
  try{
   PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
   String installed=new SimpleDateFormat("dd.MM.yyyy HH:mm",new Locale("ru")).format(new Date(info.lastUpdateTime));
   version.setText("Proskurnin TV · "+info.versionName+"   ›   История изменений\nУстановлена "+installed);
  }catch(PackageManager.NameNotFoundException e){
   version.setText("История изменений");
  }
  version.setFocusable(true);
  version.setOnClickListener(v->ReleaseNotes.show(this));
  box.addView(version);
  return box;
 }
 void settings(){
  if(PreviewProfile.enabled(this)){PreviewProfile.settings(this);return;}
  rootSettings();
 }
 void appearance(){
  final int chartIndex=4;
  final int tintIndex=chartIndex+1,shineIndex=chartIndex+2,effectsIndex=chartIndex+3,currencyIndex=chartIndex+4;
  new LauncherDialogs.Builder(this).setCustomTitle(versionTitle("Оформление экрана")).menu(()->{
  ArrayList<String> items=new ArrayList<>(Arrays.asList("Новое оформление: "+(prefs.getBoolean("design",true)?"вкл":"выкл"),"Фон лаунчера: "+(prefs.getBoolean("background",true)?BackgroundSettings.packName(prefs):"однотонный"),"Часы: "+(prefs.getBoolean("clock24",true)?"24 часа":"12 часов"),"Открыть прежний главный экран"));
  items.add("Графики валют за 7 дней: "+(prefs.getBoolean("rates_chart",true)?"вкл":"выкл"));
  items.add("Цветные подложки приложений: "+(prefs.getBoolean("app_tints",true)?"вкл":"выкл"));
  items.add("Блик на баннерах: "+(prefs.getBoolean("banner_shine",true)?"вкл":"выкл"));
  items.add("Эффекты и звуки");
  items.add("Виджет валют");
  return items.toArray(new String[0]);
  },(d,n)->{
   if(n==1){backgroundSettings();return;}
   if(n==effectsIndex){effects.settings();return;}
   if(n==currencyIndex){CurrencyWidget.menu(this);return;}
   if(n==shineIndex){prefs.edit().putBoolean("banner_shine",!prefs.getBoolean("banner_shine",true)).apply();screen.stopShine();screen.invalidate();return;}
   if(n==tintIndex){prefs.edit().putBoolean("app_tints",!prefs.getBoolean("app_tints",true)).apply();screen.invalidate();return;}
   if(n==chartIndex){prefs.edit().putBoolean("rates_chart",!prefs.getBoolean("rates_chart",true)).apply();ratesAttempt=-1;fetchRates();screen.invalidate();return;}
   if(n==3){previousHome();return;}
   String key=n==0?"design":n==1?"background":"clock24";prefs.edit().putBoolean(key,!prefs.getBoolean(key,true)).apply();generation++;period="";updateTime();loadBackground();screen.invalidate();
  }).setNegativeButton("Закрыть",null).show();
 }

 public void onRequestPermissionsResult(int code,String[] permissions,int[] result){super.onRequestPermissionsResult(code,permissions,result);if(code==WifiAccess.REQUEST)WifiAccess.result(this);}
 int focusSlot(){return drawer?10000+extraIndex:top?5000+topIndex:selected;}
 public boolean onKeyDown(int code,KeyEvent e){
  if(code>=19&&code<=23||code==66||code==4)effects.input();
  if(code==KeyEvent.KEYCODE_MENU){if(e.getRepeatCount()==0&&!moving)settings();return true;}
  if(code==23||code==66){if(e.getRepeatCount()==0){longPress=false;confirmDown=true;e.startTracking();}return true;}
  if(code==4&&(drawer||moving)){backToApps();return true;}
  if(code>=19&&code<=22){
   int before=focusSlot();
   if(moving){ArrayList<String> list=drawer?(inOther?arrangement.other:arrangement.apps):arrangement.home;int index=drawer?extraIndex:selected;int moved=AppArrangement.reorder(list,index,code);if(drawer)extraIndex=moved;else selected=moved;refreshFavoriteVisuals();}
   else if(drawer){if(code==19&&extraIndex<6){backToApps();}else extraIndex=AppArrangement.next(extraIndex,extras.size(),code,6);}
   else if(top){if(code==21)topIndex=Math.max(0,topIndex-1);if(code==22)topIndex=Math.min(quickCount()-1,topIndex+1);if(code==20)top=false;}
   else{if(code==21)selected=Math.max(0,selected-1);if(code==22)selected=Math.max(0,Math.min(pkgs.length-1,selected+1));if(code==19){top=true;topIndex=Math.min(quickCount()-1,selected*quickCount()/Math.max(1,pkgs.length));}if(code==20){drawer=true;inOther=false;rebuildExtras();extraIndex=Math.max(0,Math.min(selected,extras.size()-1));}}
   if(before!=focusSlot())effects.navigation();
   updateSpeedFocus();screen.invalidate();return true;
  }
  return super.onKeyDown(code,e);
 }
 public boolean onKeyLongPress(int code,KeyEvent e){if(code==23||code==66){longPress=true;confirmDown=false;if(moving)return true;if(!top||drawer)appMenu(focusedPackage());else if(quickAction(topIndex)==1){
   refreshNetwork();
   if(showConnecting())return true;
   if(networkTransport==0||!vpnKnown)Toast.makeText(this,"Сеть недоступна",Toast.LENGTH_SHORT).show();
   else speed.force();
  }else if(quickAction(topIndex)==5)startActivity(new Intent(this,AssistantActivity.class));else settings();return true;}return super.onKeyLongPress(code,e);}
 public boolean onKeyUp(int code,KeyEvent e){if(code==23||code==66){boolean startedHere=confirmDown;confirmDown=false;if(startedHere&&!longPress&&!e.isCanceled()){if(moving)finishMove(true);else if(top&&!drawer)quick();else launch();}return true;}return super.onKeyUp(code,e);}
 class Screen extends View {Paint p=new Paint(3);RectF r=new RectF();Typeface light=Typeface.create("sans-serif-light",0),medium=Typeface.create("sans-serif-medium",0);Screen(){super(MainActivity.this);setFocusable(true);setFocusableInTouchMode(true);requestFocus();setContentDescription("Предпросмотр Proskurnin TV");}
 final BannerShineState shineState=new BannerShineState();final BannerShine shine=new BannerShine();float shineProgress=-1;
 final Runnable shineFrame=()->{if(active&&hasWindowFocus()&&isShown())invalidate();else stopShine();};
 void stopShine(){removeCallbacks(shineFrame);shineState.reset();shineProgress=-1;}
 @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus)stopShine();else invalidate();}
 @Override protected void onDetachedFromWindow(){stopShine();super.onDetachedFromWindow();}
 void updateShine(boolean fancy){
  String pkg=drawer?(extraIndex>=0&&extraIndex<extras.size()?extras.get(extraIndex).pkg:null):(!top&&selected>=0&&selected<pkgs.length?pkgs[selected]:null);
  String key=pkg==null||OTHER.equals(pkg)?null:(drawer?(inOther?"other:":"apps:"):"home:")+pkg;
  shineProgress=shineState.update(key,SystemClock.elapsedRealtime(),active&&hasWindowFocus()&&!moving&&fancy&&prefs.getBoolean("banner_shine",true));
  removeCallbacks(shineFrame);if(shineProgress>=0)postDelayed(shineFrame,BannerShineState.FRAME_MS);
 }
 void text(Canvas c,String s,float x,float y,int size,int color,Typeface font){p.setColor(color);p.setTextSize(size);p.setTypeface(font);c.drawText(s,x,y,p);}
 void card(Canvas c,String name,AppArtwork artwork,float x,float y,boolean focus,boolean fancy){
  float width=AppArtwork.TILE_WIDTH,height=AppArtwork.TILE_HEIGHT;
  r.set(x,y,x+width,y+height);p.setStyle(Paint.Style.FILL);
  p.setColor(prefs.getBoolean("app_tints",true)&&artwork!=null?artwork.tint:AppArtwork.NEUTRAL);
  c.drawRoundRect(r,22,22,p);
  if(artwork!=null){
   p.setAlpha(255);
   RectF target=artwork.banner?new RectF(x,y,x+width,y+height):new RectF(x+70,y+(height-120)/2,x+190,y+(height+120)/2);
   c.drawBitmap(artwork.bitmap,null,target,p);
  }else if(name.equals("Прочее")){
   float cy=y+height/2;p.setColor(0xffbdcce1);
   c.drawRoundRect(new RectF(x+78,cy-33,x+118,cy-13),6,6,p);
   c.drawRoundRect(new RectF(x+78,cy-22,x+182,cy+42),9,9,p);
   p.setColor(AppArtwork.NEUTRAL);c.drawRoundRect(new RectF(x+88,cy-10,x+172,cy+32),5,5,p);
  }else{text(c,name.isEmpty()?"?":name.substring(0,1),x+110,y+height/2+20,60,0xffbdcce1,medium);}
  if(focus&&artwork!=null)shine.draw(c,x,y,width,height,shineProgress);
  // Subtle permanent edge keeps dark banners distinct from the wallpaper.
  // Draw inside the tile; the separate outer ring still denotes keyboard focus.
  p.setColor(0x30dce6ef);p.setStrokeWidth(2);p.setStyle(Paint.Style.STROKE);
  r.set(x+1,y+1,x+width-1,y+height-1);c.drawRoundRect(r,21,21,p);
  p.setStyle(Paint.Style.FILL);p.setAlpha(255);
  if(focus){
   p.setColor(moving?0xffb5ddab:0xffc3dcff);p.setStrokeWidth(5);p.setStyle(Paint.Style.STROKE);
   r.set(x-7,y-7,x+width+7,y+height+7);c.drawRoundRect(r,27,27,p);p.setStyle(Paint.Style.FILL);
  }
  p.setTextAlign(Paint.Align.CENTER);p.setTextSize(27);p.setTypeface(medium);
  String label=TextUtils.ellipsize(name,new android.text.TextPaint(p),267,TextUtils.TruncateAt.END).toString();
  text(c,label,x+width/2,y+height+43,27,focus?Color.WHITE:0xffb8c3d4,medium);p.setTextAlign(Paint.Align.LEFT);
 }
 void drawQuickIcon(Canvas c,int i,float x,float y){c.save();c.translate(x,y);p.setStrokeWidth(3.5f);p.setStrokeCap(Paint.Cap.ROUND);if(i==0){c.drawRoundRect(new RectF(-24,-19,24,19),5,5,p);c.drawLine(-32,0,7,0,p);c.drawLine(0,-8,8,0,p);c.drawLine(0,8,8,0,p);c.drawLine(-9,27,9,27,p);c.drawLine(0,20,0,27,p);}else if(i==1){if(networkTransport==2){int signalColor=p.getColor();for(int arc=4;arc>=1;arc--){float radius=arc*8;p.setColor(WifiSignal.lit(wifiLevel,arc)?signalColor:0xff506072);c.drawArc(new RectF(-radius,13-radius,radius,13+radius),222,96,false,p);}p.setColor(wifiLevel>=0?signalColor:0xff506072);p.setStyle(Paint.Style.FILL);c.drawCircle(0,18,3.5f,p);p.setStyle(Paint.Style.STROKE);p.setColor(signalColor);}else if(networkTransport==1){c.drawRoundRect(new RectF(-19,-24,19,9),4,4,p);for(int k=-10;k<=10;k+=10)c.drawLine(k,-18,k,-10,p);c.drawLine(0,10,0,25,p);c.drawLine(-23,25,23,25,p);c.drawCircle(-23,25,3,p);c.drawCircle(23,25,3,p);}else{c.drawCircle(0,0,24,p);c.drawOval(new RectF(-11,-24,11,24),p);c.drawLine(-24,0,24,0,p);}}else if(i==6){c.drawRoundRect(new RectF(-24,-18,8,12),4,4,p);c.drawRoundRect(new RectF(-7,-8,25,22),4,4,p);}else if(i==2){Path gear=new Path();for(int k=0;k<64;k++){double a=k*Math.PI/32;float radius=(k%8>=2&&k%8<=5)?27:20;float gx=(float)Math.cos(a)*radius,gy=(float)Math.sin(a)*radius;if(k==0)gear.moveTo(gx,gy);else gear.lineTo(gx,gy);}gear.close();c.drawPath(gear,p);c.drawCircle(0,0,8,p);}else if(i==4){p.setColor(vpnToggle.pending?0xffffce83:vpnActive?0xff9cdeb5:!vpnKnown?0xffffce83:Color.WHITE);Path shield=new Path();shield.moveTo(0,-27);shield.lineTo(23,-17);shield.lineTo(21,10);shield.quadTo(16,23,0,30);shield.quadTo(-16,23,-21,10);shield.lineTo(-23,-17);shield.close();c.drawPath(shield,p);if(vpnToggle.pending){c.drawCircle(0,0,10,p);c.drawLine(0,-7,0,0,p);c.drawLine(0,0,6,4,p);}else if(!vpnKnown){c.drawLine(0,-10,0,4,p);c.drawCircle(0,13,1,p);}else if(vpnActive){c.drawLine(-10,0,-2,9,p);c.drawLine(-2,9,12,-9,p);}else{c.drawLine(-8,-8,8,8,p);c.drawLine(-8,8,8,-8,p);}}else if(i==5){Path star=new Path();star.moveTo(0,-27);star.lineTo(8,-8);star.lineTo(27,0);star.lineTo(8,8);star.lineTo(0,27);star.lineTo(-8,8);star.lineTo(-27,0);star.lineTo(-8,-8);star.close();c.drawPath(star,p);}else{c.drawCircle(0,0,28,p);c.drawCircle(0,-9,8,p);c.drawArc(new RectF(-17,4,17,32),190,160,false,p);}if(i==1&&networkState!=2&&(NetBringup.view()==null||!NetBringup.view().eligible)){p.setColor(networkState==0?0xffff8992:0xffffce83);if(networkState==0){c.drawLine(-28,30,28,-30,p);}else{c.drawLine(28,-16,28,6,p);c.drawCircle(28,16,1,p);}}p.setStrokeCap(Paint.Cap.BUTT);c.restore();}
 void rates(Canvas c){CurrencyWidget.draw(MainActivity.this,c);}
 void drawStats(Canvas c){text(c,stats.cpu,1650,81,18,stats.cpuPercent>=90?0xffffce83:0xffb8c3d4,light);text(c,stats.ram,1650,111,18,stats.ramPercent>=90?0xffffce83:0xffb8c3d4,light);text(c,stats.disk,1650,141,16,stats.diskPercent>=90?0xffffce83:0xffb8c3d4,light);}
 private final Runnable redrawConnection=()->{if(active&&!drawer)invalidate();};
 boolean drawBringup(Canvas c){
  removeCallbacks(redrawConnection);
  NetBringupPolicy status=NetBringup.view();
  if(status==null||status.done||!active||!NetBringupPolicy.usesHintArea(top,top?quickAction(topIndex):-1))return false;
  long now=SystemClock.elapsedRealtime(),elapsed=now-status.start;
  if(elapsed<NetBringupPolicy.TIMEOUT){
   long delay=elapsed<300?300-elapsed:status.eligible?32:300;
   postDelayed(redrawConnection,Math.min(delay,NetBringupPolicy.TIMEOUT-elapsed));
  }
  if(!status.visible(now))return status.eligible;
  // Same baseline and right edge as quick-menu hints, independent of label width.
  final float right=1616, width=508, left=right-width;
  p.setStyle(Paint.Style.FILL);
  p.setTextAlign(Paint.Align.RIGHT);
  boolean failed=status.expired(now);
  String label=status.label(now);
  if(failed)label+=status.lan?" · Настройки сети":" · Настройки Wi-Fi";
  text(c,label,right,196,27,Color.WHITE,medium);
  p.setTextAlign(Paint.Align.LEFT);
  if(!failed){
   float filled=width*status.animatedProgress(now);
   p.setColor(0x55ffffff);
   c.drawRoundRect(left,210,right,216,3,3,p);
   p.setColor(0xff90dcff);
   if(filled>0)c.drawRoundRect(left,210,left+filled,216,3,3,p);
  }
  return true;
 }
 void drawYoutube(Canvas c){
  if(!prefs.getBoolean("youtube_enabled",true))return;
  String label="@ProskurninLife · подписчики —",trend="";boolean cached=false;int trendColor=0xffa8b5c8;
  try{JSONObject data=new JSONObject(prefs.getString("youtube_data",""));long now=System.currentTimeMillis()/1000,age=now-data.getLong("fetched_at");
   if(age>=0&&age<86400){if(data.optBoolean("hidden",false))label="@ProskurninLife · число скрыто";else label="@ProskurninLife · ≈ "+new DecimalFormat("#,##0",DecimalFormatSymbols.getInstance(new Locale("ru"))).format(data.getLong("subscriber_count"))+" подписчиков";
    cached=prefs.getBoolean("youtube_error",false)||age>prefs.getInt("youtube_minutes",5)*60L+120;
    java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US);day.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
    if(!data.isNull("subscriber_delta")&&day.format(new java.util.Date()).equals(data.optString("delta_day"))){long delta=data.getLong("subscriber_delta");trend=delta==0?"—":(delta>0?"▲ +":"▼ −")+new DecimalFormat("#,##0",DecimalFormatSymbols.getInstance(new Locale("ru"))).format(Math.abs(delta));trendColor=delta==0?0xffa8b5c8:delta>0?0xff9cdeb5:0xffff929c;}
   }
  }catch(Exception ignored){}
  p.setColor(0xffff0033);c.drawRoundRect(new RectF(84,88,124,116),7,7,p);p.setColor(Color.WHITE);Path play=new Path();play.moveTo(100,95);play.lineTo(100,109);play.lineTo(111,102);play.close();c.drawPath(play,p);
  p.setTypeface(light);p.setTextSize(16);float trendWidth=p.measureText(trend);p.setTextSize(27);String shown=TextUtils.ellipsize(label,new android.text.TextPaint(p),900-trendWidth-24,TextUtils.TruncateAt.END).toString();float width=p.measureText(shown);text(c,shown,146,111,27,0xffdce4ef,light);text(c,trend,146+width+24,111,16,trendColor,light);
 }
 void drawBackground(Canvas c,Bitmap bitmap){
  int w=bitmap.getWidth(),h=bitmap.getHeight();int cropW=w,cropH=h;
  if(w*1080L>h*1920L)cropW=(int)(h*1920L/1080L);else cropH=(int)(w*1080L/1920L);
  Rect src=new Rect((w-cropW)/2,(h-cropH)/2,(w+cropW)/2,(h+cropH)/2);
  p.setFilterBitmap(true);c.drawBitmap(bitmap,src,new RectF(0,0,1920,1080),p);
 }
 protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/1920f,getHeight()/1080f);boolean fancy=prefs.getBoolean("design",true);updateShine(fancy);c.drawColor(0xff10141d);if(bg!=null&&fancy){float fade=Math.min(1f,(SystemClock.elapsedRealtime()-backgroundFade)/1200f);p.setAlpha(255);if(previousBg!=null)drawBackground(c,previousBg);p.setAlpha(previousBg==null?255:Math.round(255*fade));drawBackground(c,bg);p.setAlpha(255);c.drawColor(Color.argb(Math.round(255*BackgroundConfig.dim(prefs.getInt("background_dim",69))/100f),16,20,29));if(previousBg!=null&&fade<1&&active)postInvalidateDelayed(34);else previousBg=null;}
 if(drawer){text(c,inOther?"Прочее":"Все приложения",112,105,48,Color.WHITE,medium);text(c,inOther?"← Все приложения":"↑ Основной экран",1470,102,28,0xffbec8d9,light);int row=extraIndex/6;int first=Math.max(0,row-2)*6;for(int i=first;i<Math.min(extras.size(),first+18);i++){Entry entry=extras.get(i);card(c,entry.name,entry.icon,112+(i%6)*285,190+((i-first)/6)*270,i==extraIndex,fancy);}if(extras.isEmpty())text(c,loadingApps?"Загрузка приложений…":"Папка пуста",112,300,36,0xffbec8d9,light);text(c,moving?"Перемещение: стрелки · OK — сохранить · Back — отмена":"Удерживайте OK — переместить или убрать в «Прочее»",112,1030,23,0xffbec8d9,light);text(c,(extras.isEmpty()?"0":(extraIndex+1)+"")+" / "+extras.size(),1690,1030,24,0xffbec8d9,light);
 }else{String[] quickNames={"Источники","Сеть · "+network+(networkTransport==2&&!wifiSsid.isEmpty()?" · "+wifiSsid:"")+(networkTransport==2?wifiLevel>=0?" · сигнал "+wifiLevel+"/4":" · сигнал неизвестен":"")+(speed==null?"":speed.label()),"Настройки","Google · профиль",vpnToggle.pending?(vpnToggle.target?"VPN · подключение…":"VPN · отключение…"):!vpnKnown?"VPN · состояние неизвестно":vpnActive?"VPN включён · нажмите для отключения":"VPN выключен · нажмите для подключения","AI · подобрать фильм","Диспетчер задач"};for(int i=0;i<quickCount();i++){float x=1632-quickCount()*112+i*112;boolean focused=top&&topIndex==i;r.set(x,55,x+96,151);p.setStyle(Paint.Style.FILL);p.setColor(PANEL_BACKGROUND);c.drawRoundRect(r,28,28,p);p.setColor(focused?0xffc3dcff:0xffe1e6ef);p.setStrokeWidth(focused?3:2);p.setStyle(Paint.Style.STROKE);if(focused)c.drawRoundRect(r,28,28,p);drawQuickIcon(c,quickAction(i),x+48,103);p.setStyle(Paint.Style.FILL);}if(!drawBringup(c)&&top){p.setTextAlign(Paint.Align.RIGHT);String hint=quickNames[quickAction(topIndex)];
  p.setTextSize(27);p.setTypeface(medium);
  int size=quickAction(topIndex)==1?Math.min(27,(int)(1500f*27/Math.max(1,p.measureText(hint)))):27;
  text(c,hint,1616,196,size,Color.WHITE,medium);p.setTextAlign(Paint.Align.LEFT);}

 text(c,clock,64,410,280,Color.WHITE,light);text(c,date,84,470,32,0xffced6e0,light);String[] w=weather.split("\n");for(int k=0;k<w.length;k++){if(k==1){int kind=prefs.getInt("weather_kind",WeatherState.legacy(w[k]));text(c,w[k],134,606,27,0xffe1e6ef,light);WeatherIcon.inline(c,kind,prefs.getBoolean("weather_night",false),84,606,38,0xffe1e6ef,p,w[k]);try{double wind=Double.parseDouble(prefs.getString("weather_wind","NaN"));if(wind>=10){float wx=146+p.measureText(w[k]);String windText=String.format(new Locale("ru"),"%.0f м/с",wind);text(c,windText,wx+46,606,23,0xffe1e6ef,light);WeatherIcon.inline(c,WeatherState.WIND,false,wx,606,36,0xffe1e6ef,p,windText);}}catch(Exception ignored){}}else text(c,k==2?w[k]+" · "+weatherStamp():w[k],84,566+k*40,k==0?36:CAPTION_SIZE,k==0?0xffe1e6ef:0x80e1e6ef,light);}
 drawYoutube(c);drawStats(c);rates(c);for(int i=0;i<pkgs.length;i++)card(c,names[i],icons[i],AppArrangement.homeLeft(pkgs.length)+i*285,716,i==selected&&!top,fancy);if(pkgs.length==0)text(c,"↓ Выберите приложения в нижнем списке",580,825,32,0xffbec8d9,light);text(c,moving?"Перемещение: ← → · OK — сохранить · Back — отмена":"↓ Все приложения   ·   Долгий ОК — Вспомогательное меню",480,1030,23,0xffbec8d9,light);}
 c.restore();}
 }
}
