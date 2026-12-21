package local.proskurnin.preview;
import android.accessibilityservice.AccessibilityService;import android.view.accessibility.AccessibilityEvent;import android.view.KeyEvent;import android.content.*;import android.os.*;import android.widget.Toast;
public class HomeKeyService extends AccessibilityService {
 static HomeKeyService current;
 private SberRemotePower remotePower;
 private void closePower() {
  if (remotePower != null) { remotePower.close(); remotePower = null; }
 }
 final Handler handler=new Handler(); final HomeGesture homeGesture = new HomeGesture();
 final Runnable homeTimeout = () -> dispatchHome(homeGesture.timeout(SystemClock.uptimeMillis()));
 // Return the consumed key to Android before a potentially slow activity launch.
 private final Runnable openHome = () -> launch(false);
 private final Runnable openGoogle = () -> launch(true);
 private final Runnable openSwitcher = () -> {
  try {
   TaskSwitcherActivity.open(this, MainActivity.homeResumed);
   android.util.Log.i("ProskurninHomeKeys", "double HOME -> task switcher");
  } catch (ActivityNotFoundException | SecurityException unavailable) {
   Toast.makeText(this, "Не удалось открыть диспетчер задач", Toast.LENGTH_SHORT).show();
  }
 };
 private void dispatchHome(HomeGesture.Action action) {
  handler.removeCallbacks(homeTimeout);
  if (action == HomeGesture.Action.HOME) handler.post(openHome);
  if (action == HomeGesture.Action.GOOGLE) handler.post(openGoogle);
  if (action == HomeGesture.Action.SWITCHER) handler.post(openSwitcher);
  long next = homeGesture.singleAt;
  if (next >= 0) handler.postAtTime(homeTimeout, next + 1);
 }
 final MiPressGesture miGesture=new MiPressGesture();int miDevice=-1;long miDownTime;
 boolean pendingMiShort;
 final Runnable miSingle=()->{pendingMiShort=false;launchAi(false,"short");};
 String stockPackage,stockActivity;long lastRedirect=-1000;
 void launch(boolean google){if(google&&UniversalProfile.enabled(this)){android.util.Log.i("ProskurninHomeKeys","long HOME -> configured stock home");UniversalProfile.otherHome(this);return;}try{Intent intent=google?new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName("com.google.android.tvlauncher","com.google.android.tvlauncher.MainActivity")):new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);startActivity(intent);android.util.Log.i("ProskurninHomeKeys",google?"long HOME -> Google":"short HOME -> Proskurnin");}catch(Exception e){Toast.makeText(this,"Не удалось открыть главный экран",Toast.LENGTH_SHORT).show();}}
 @Override protected boolean onKeyEvent(KeyEvent e){
  if(SberPanelActivity.blocks(e))return true;
  if(remotePower!=null && remotePower.handle(e))return true;
  if(volume!=null)volume.key(e.getKeyCode());if(e.getKeyCode()==KeyEvent.KEYCODE_POWER){if(e.getRepeatCount()==0||e.isLongPress())android.util.Log.i("ProskurninHomeKeys","POWER pass-through action="+e.getAction()+" repeat="+e.getRepeatCount());return false;}if(isMiButton(e))return miButton(e);if(e.getKeyCode()!=KeyEvent.KEYCODE_HOME)return false;int interval = TaskSwitcher.interval(this);
  if (e.getRepeatCount() == 0 && (e.getAction() == KeyEvent.ACTION_DOWN || e.getAction() == KeyEvent.ACTION_UP)) {
   android.util.Log.i("ProskurninHomeKeys", "HOME " + (e.getAction() == KeyEvent.ACTION_DOWN ? "DOWN" : "UP")
           + " heldMs=" + (e.getEventTime() - e.getDownTime()) + " canceled=" + e.isCanceled());
  }
  if (e.getAction() == KeyEvent.ACTION_DOWN) {
   HomeGesture.Action action = e.getRepeatCount() > 0 || e.isLongPress()
           ? homeGesture.repeat(e.getDeviceId(), e.getDownTime(), e.getEventTime())
           : homeGesture.down(e.getDeviceId(), e.getDownTime());
   dispatchHome(action);
  } else if (e.getAction() == KeyEvent.ACTION_UP) {
   dispatchHome(homeGesture.up(e.getDeviceId(), e.getDownTime(), e.getEventTime(), e.isCanceled(), interval));
  }
  return true;}
 boolean isMiButton(KeyEvent e){android.view.InputDevice d=e.getDevice();return UniversalProfile.enabled(this)&&"nino".equals(android.os.Build.DEVICE)&&"MiTV-MSSP1".equals(android.os.Build.MODEL)&&d!=null&&d.getVendorId()==0x2717&&d.getProductId()==0x32b9&&e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_4&&e.getScanCode()==400;}
 boolean miButton(KeyEvent e){int id=e.getDeviceId();long time=e.getDownTime();if(e.getAction()==KeyEvent.ACTION_DOWN){if(miGesture.down(id,time,e.getRepeatCount())){miDevice=id;miDownTime=time;}return true;}if(e.getAction()==KeyEvent.ACTION_UP){long duration=e.getEventTime()-miDownTime;int action=miGesture.up(id,time,e.isCanceled());if(duration<700&&action==MiPressGesture.SHORT){if(pendingMiShort){handler.removeCallbacks(miSingle);pendingMiShort=false;launchAi(true,"double");}else{pendingMiShort=true;handler.postDelayed(miSingle,420);}}miDevice=-1;miDownTime=0;}return true;}
 void launchAi(boolean dialog,String trigger){try{startActivity(new Intent(this,dialog?AssistantActivity.class:MovieActivity.class).putExtra("auto_voice",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));android.util.Log.i("ProskurninHomeKeys","Mi "+trigger+" -> "+(dialog?"AI dialog":"AI movies"));}catch(Exception e){android.util.Log.w("ProskurninHomeKeys","Mi AI launch failed");}}
 SberDynamics dynamics;
 private void closeDynamics() {
  if(dynamics!=null){dynamics.close();dynamics=null;}
 }
 private AppVolume volume;
 static void panelAwake(){
  HomeKeyService home=current;
  if(home!=null && home.volume!=null)home.volume.wake();
 }
 void configureVolume(){
  SharedPreferences settings=getSharedPreferences("preview",0);
  boolean enabled=settings.getBoolean(AppVolume.ENABLED,false);
  if(volume==null)volume=new AppVolume(this);
  volume.enable(AppVolume.active(settings));
  if(UniversalProfile.enabled(this)){
   android.accessibilityservice.AccessibilityServiceInfo info=getServiceInfo();
   if(info!=null){info.packageNames=enabled||stockPackage==null?null:new String[]{stockPackage};setServiceInfo(info);}
  }
 }
 @Override protected void onServiceConnected(){
  super.onServiceConnected();current=this;reset();
  closePower();
  closeDynamics();
  if (SberDynamics.supported(this)) {
   try { dynamics=new SberDynamics(this); }
   catch(RuntimeException unavailable){android.util.Log.w("ProskurninDynamics","service unavailable");}
  }
  if (PanelSleep.supported(this)) remotePower = new SberRemotePower(this);
  TvPresence.start(this);
  ResourceCare.schedule(this);
  if(!UniversalProfile.enabled(this)){configureVolume();return;}
  android.content.pm.ResolveInfo home=UniversalProfile.alternativeHome(this);
  if(home!=null){stockPackage=home.activityInfo.packageName;stockActivity=home.activityInfo.name;
  }
  configureVolume();
  SharedPreferences prefs=getSharedPreferences("preview",0);
  int boot=android.provider.Settings.Global.getInt(getContentResolver(),"boot_count",-1);
  boolean start=HomeRoutePolicy.startOnConnection(prefs.getBoolean("home_route_initialized",false),prefs.getInt("home_route_boot",-1),boot);
  prefs.edit().putBoolean("home_route_initialized",true).putInt("home_route_boot",boot).apply();
  // One start on explicit activation or a new boot; service reconnection must not interrupt a film.
  if(start){prefs.edit().putBoolean("stock_home_session",false).apply();launch(false);}
 }
 @Override public void onAccessibilityEvent(AccessibilityEvent event){
  if(event.getEventType()!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)return;
  if(volume!=null)volume.window(event.getPackageName());
  if(!UniversalProfile.enabled(this))return;
  if(HomeRoutePolicy.redirect(getSharedPreferences("preview",0).getBoolean("stock_home_session",false),stockPackage,stockActivity,event.getPackageName(),event.getClassName())){
   long now=SystemClock.elapsedRealtime();if(now-lastRedirect>=1000){lastRedirect=now;launch(false);}
  }
 }
 @Override public void onInterrupt(){if(volume!=null)volume.clear();reset();}
 void reset(){if(remotePower!=null)remotePower.reset();handler.removeCallbacks(openHome);handler.removeCallbacks(openGoogle);handler.removeCallbacks(openSwitcher);handler.removeCallbacks(homeTimeout);homeGesture.reset();handler.removeCallbacks(miSingle);miGesture.reset();miDevice=-1;miDownTime=0;pendingMiShort=false;}
 @Override public boolean onUnbind(Intent intent){closeDynamics();closePower();if(volume!=null)volume.enable(false);if(current==this)current=null;reset();return super.onUnbind(intent);}
 @Override public void onDestroy(){closeDynamics();closePower();if(volume!=null)volume.enable(false);if(current==this)current=null;reset();super.onDestroy();}
}
