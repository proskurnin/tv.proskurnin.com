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
        check(NetBringupPolicy.usesHintArea(false,-1));
        for(int a=0;a<=6;a++)check(NetBringupPolicy.usesHintArea(true,a)==(a==1));
        NetBringupPolicy wifi=new NetBringupPolicy(0,new long[0][]);
        wifi.update(0,0,true);
        for(int i=1;i<=8;i++){
            wifi.update(i*500,0,true);
            check(Math.abs(wifi.progress(i*500)-i*500f/12000)<.001);
        }
        wifi.update(4100,3,true);
        float high=wifi.progress(4150);
        wifi.update(4200,1,true);
        check(wifi.progress(4250)>=high);
        float before=wifi.animatedProgress(4250);
        wifi.update(4300,4,true);
        for(long now=5100;now<=9000;now+=32){
            float after=wifi.animatedProgress(now);
            check(after>=before&&after-before<=.061f&&after<1);
            before=after;
        }
        check(before>.95f);
        NetBringupPolicy lan=new NetBringupPolicy(0,new long[0][]);
        lan.transport(true,new long[][]{{500,0,500,2000,1000}});
        check(lan.expected==4000);
        check(NetBringupPolicy.wiredStage(false,"DISCONNECTED")==0);
        check(NetBringupPolicy.wiredStage(false,"CONNECTING")==2);
        check(NetBringupPolicy.wiredStage(false,"OBTAINING_IPADDR")==3);
        check(NetBringupPolicy.wiredStage(true,"CONNECTED")==4);
        lan.update(0,0,true);
        check(lan.label(300).startsWith("Запуск LAN"));
        lan.update(500,2,true);
        lan.update(1000,3,true);
        check(lan.label(1500).contains("LAN")&&Math.abs(lan.progress(1500)-.375f)<.001);
        lan.update(3000,4,true);
        check(java.util.Arrays.equals(lan.finish(4000),new long[]{500,0,500,2000,1000}));
        System.out.println("NetBringupPolicy: passed");
    }
}
