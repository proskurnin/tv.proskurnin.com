package local.proskurnin.preview;

public class NetBringupPolicyTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(NetBringupPolicy.classify(true,false,"SCANNING")==0);
        check(NetBringupPolicy.classify(false,false,"SCANNING")==1);
        for(String s:new String[]{"CONNECTING","AUTHENTICATING","ASSOCIATING"})
            check(NetBringupPolicy.classify(false,false,s)==2);
        check(NetBringupPolicy.classify(false,false,"OBTAINING_IPADDR")==3);
        check(NetBringupPolicy.classify(false,true,"SCANNING")==4);
        NetBringupPolicy p=new NetBringupPolicy(100,new long[0][]);
        check(p.expected==12000&&!p.visible(60100));
        p.update(100,0,true);
        check(p.waiting(30099)&&!p.waiting(30100));
        check(p.label(399).isEmpty()&&p.visible(400));
        p.update(5100,1,true);
        check(p.label(6100).equals("Поиск сети… ≈ 6 с"));
        check(Math.abs(p.progress(6100)-.5f)<.001);
        p.update(9100,2,true);
        p.update(10100,3,true);
        p.update(11100,4,true);
        check(p.progress(24100)<1&&!p.label(24100).startsWith("Дольше"));
        check(p.label(24101).startsWith("Дольше")&&!p.expired(60099)&&p.expired(60100));
        check(java.util.Arrays.equals(p.finish(61100),new long[]{5000,4000,1000,1000,50000}));
        check(!p.visible(61200)&&p.progress(61200)==1);
        long[][] h={{100,1,1,1,1},{500,0,0,0,1500},{900,100,0,0,0},{4000,20,0,0,0},{400,100,0,0,0},{5000,0,0,0,0}};
        NetBringupPolicy median=new NetBringupPolicy(0,h);
        check(median.expected==2000);
        median.update(0,0,true);
        check(Math.abs(median.progress(450)-450f/920)<.001);
        median.update(500,1,false);
        check(!median.visible(54000)&&!median.expired(90000));
        NetBringupPolicy fast=new NetBringupPolicy(0,new long[][]{{0,0,0,0,0},{1000,0,0,0,0}});
        fast.update(0,1,true);
        check(fast.expected==500&&fast.progress(50)<1);
        fast.finish(290);
        check(!fast.visible(300));
        System.out.println("NetBringupPolicy: passed");
    }
}
