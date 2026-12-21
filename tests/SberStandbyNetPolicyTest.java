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
  long t=10000, delay=SberStandbyNetPolicy.PROBE_MS, end=t+delay;
  check(delay==120000,"two minutes");
  check(SberStandbyNetPolicy.validSession(6,6,t,end),"same boot");
  check(!SberStandbyNetPolicy.validSession(7,6,t,end),"different boot");
  check(!SberStandbyNetPolicy.validSession(-1,-1,t,end),"unknown boot");
  check(!SberStandbyNetPolicy.validSession(6,6,t,t-1),"clock rollback");
  check(!SberStandbyNetPolicy.validSession(6,6,t,t+SberStandbyNetPolicy.MAX_HOLD_MS),"no expired restart");
  check(!SberStandbyNetPolicy.due(true,false,1,1,t,end-1,delay),"early");
  check(SberStandbyNetPolicy.due(true,false,1,1,t,end,delay),"due");
  check(!SberStandbyNetPolicy.due(false,false,1,1,t,end,delay),"disabled");
  check(!SberStandbyNetPolicy.due(true,true,1,1,t,end,delay),"already awake");
  check(!SberStandbyNetPolicy.due(true,false,2,1,t,end,delay),"new session");
  check(!SberStandbyNetPolicy.due(true,false,0,0,t,end,delay),"no session");
  check(!SberStandbyNetPolicy.due(true,false,1,1,t,end,0),"never");
  check(SberStandbyNetPolicy.due(true,false,1,1,t,end+119999,delay),"within tolerance");
  check(!SberStandbyNetPolicy.due(true,false,1,1,t,end+120000,delay),"late after STR");
  check(SberStandbyNetPolicy.suspended(300000,1200)==298800,"deep sleep measured");
  check(SberStandbyNetPolicy.suspended(100,101)==0,"sample skew");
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
