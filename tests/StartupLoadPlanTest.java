package local.proskurnin.preview;
public class StartupLoadPlanTest {
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
 public static void main(String[] args){
  long[] early=StartupLoadPlan.delays(1000);
  check(early[0]==0&&early[1]==25000&&early[2]==40000&&early[3]==55000,"artwork is immediate, network tasks stay staggered");
  long[] boundary=StartupLoadPlan.delays(179999);
  check(boundary[0]<boundary[1]&&boundary[1]<boundary[2]&&boundary[2]<boundary[3],"stagger remains before end of boot window");
  long[] normal=StartupLoadPlan.delays(180000);
  check(normal[1]==6000&&normal[2]==14000&&normal[3]==22000,"warm schedule");
  StartupLoadPlan plan=new StartupLoadPlan();
  check(!plan.due(1,900000),"offline");
  check(plan.change("wifi",900000)&&!plan.change("wifi",905000),"duplicate callbacks");
  check(!plan.due(1,905999)&&plan.due(1,906000)&&!plan.due(2,906000),"tick cannot bypass");
  check(plan.finish(1,false,907000)&&plan.waitMs(1,907000)==13000,"first retry");
  check(plan.finish(1,false,920000)&&plan.waitMs(1,920000)==36000,"second retry");
  check(!plan.finish(1,false,956000)&&!plan.retrying(1),"retry bound");
  plan.change("",960000);
  check(!plan.due(3,999999)&&!plan.finish(2,false,970000),"paused");
  plan.change("wifi",1000000);
  check(!plan.due(2,1013999)&&plan.due(2,1014000),"wake resets schedule");
  check(!plan.finish(2,true,1014000)&&!plan.retrying(2),"success");
  StartupLoadPlan wake=new StartupLoadPlan();
  Runnable unexpected=()->{throw new AssertionError("premature refresh");};
  check(!wake.confirmDue(3,2000000,unexpected),"wake before DNS");
  wake.change("wifi1",2007000);
  check(!wake.confirmDue(3,2028999,unexpected),"wait after validation");
  check(!wake.confirmDue(3,2029000,()->wake.change("",2029000)),"lost before callback");
  wake.change("wifi1",2030000);
  check(!wake.confirmDue(3,2052000,()->wake.change("wifi2",2052000)),"new network re-arms timers");
  for(int i=1;i<=3;i++){
   long at=2052000+StartupLoadPlan.delays(2052000)[i];
   check(!wake.confirmDue(i,at-1,unexpected),"stagger");
   check(wake.confirmDue(i,at,()->wake.change("wifi2",at)),"same validated network");
  }
  System.out.println("StartupLoadPlan: passed");
 }
}
