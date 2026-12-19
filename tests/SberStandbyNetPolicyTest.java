package local.proskurnin.preview;
public class SberStandbyNetPolicyTest {
 static void check(boolean b,String name){if(!b)throw new AssertionError(name);}
 public static void main(String[] args){
  check(SberStandbyNetPolicy.enabled(true,1),"explicit opt-in");
  check(!SberStandbyNetPolicy.enabled(true,SberStandbyNetPolicy.DEFAULT),"absent -> off");
  check(!SberStandbyNetPolicy.enabled(true,-1)&&!SberStandbyNetPolicy.enabled(true,2),"invalid -> off");
  check(!SberStandbyNetPolicy.enabled(true,0),"kill switch 0 -> off");
  check(!SberStandbyNetPolicy.enabled(false,1),"Xiaomi/Universal never");
  check(SberStandbyNetPolicy.MAX_HOLD_MS==18L*3600*1000,"bounded hold");
  SberStandbyNetPolicy p=new SberStandbyNetPolicy();
  check(!p.screenOn(),"screen on without hold releases nothing");
  check(p.screenOff(true),"screen off acquires");
  check(!p.screenOff(true),"second screen off does not double-acquire");
  check(p.screenOn(),"screen on releases");
  check(!p.screenOn(),"release once");
  check(!p.screenOff(false),"disabled -> no hold");
  check(!p.screenOn(),"nothing to release when disabled");
  System.out.println("SberStandbyNetPolicyTest OK");
 }
}
