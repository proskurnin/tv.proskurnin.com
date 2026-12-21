package local.proskurnin.preview;

import java.util.Arrays;

/** Elapsed realtime only. A skipped stage costs zero; a reconnect can revisit a stage. */
final class NetBringupPolicy {
    static final int START=0, SEARCH=1, JOIN=2, IP=3, CHECK=4;
    static final String[] FIELDS={"net_wifi_start_ms","net_search_ms","net_connect_ms","net_ip_ms","net_validate_ms"};
    static final String[] LABELS={"Запуск Wi-Fi…","Поиск сети…","Подключение…","Получение адреса…","Проверка интернета…"};
    static final long WAIT=30000, TIMEOUT=60000;
    private static final int[] DEFAULT={5000,4000,1000,1000,1000};
    final long start;
    private static final int[] LAN_DEFAULT={2000,0,1000,6000,3000};
    long expected;
    boolean lan;
    private float highWater, displayed;
    private long lastFrame=-1;
    private final long[] weights=new long[5], durations=new long[5];
    private long changed, totalWeight;
    int stage=START;
    boolean eligible, done;
    NetBringupPolicy(long start,long[][] history) {
        this.start=changed=start;
        transport(false,history);
    }
    void transport(boolean ethernet,long[][] history){
        lan=ethernet;
        totalWeight=0;
        int n=Math.min(5,history.length);
        long[] sums=new long[n];
        for(int i=0;i<5;i++){
            long[] sample=new long[n];
            for(int j=0;j<n;j++){
                sample[j]=history[history.length-n+j][i];
                sums[j]+=sample[j];
            }
            weights[i]=lan&&i==SEARCH?0:n==0?(lan?LAN_DEFAULT:DEFAULT)[i]:median(sample);
            totalWeight+=weights[i];
        }
        expected=n==0?12000:median(sums);
        if(totalWeight==0) {
            Arrays.fill(weights,1);
            if(lan)weights[SEARCH]=0;
            totalWeight=lan?4:5;
        }
    }
    private static long median(long[] a){
        Arrays.sort(a);
        return (a[a.length/2]+a[(a.length-1)/2])/2;
    }
    static int classify(boolean starting,boolean connected,String state){
        if(connected)return CHECK;
        if(starting)return START;
        switch(state){
            case "SCANNING": return SEARCH;
            case "ASSOCIATING": case "ASSOCIATED": case "AUTHENTICATING": case "CONNECTING":
            case "FOUR_WAY_HANDSHAKE": case "GROUP_HANDSHAKE": return JOIN;
            case "COMPLETED": case "OBTAINING_IPADDR": return IP;
            case "CONNECTED": case "VERIFYING_POOR_LINK": case "CAPTIVE_PORTAL_CHECK": return CHECK;
            default:return SEARCH;
        }
    }
    static int wiredStage(boolean hasAddress,String state){
        if(hasAddress)return CHECK;
        switch(state){
            case "CONNECTED": case "OBTAINING_IPADDR": case "VERIFYING_POOR_LINK":
            case "CAPTIVE_PORTAL_CHECK":return IP;
            case "CONNECTING": case "AUTHENTICATING":return JOIN;
            default:return START;
        }
    }
    static boolean usesHintArea(boolean top,int action){
        return !top||action==1;
    }
    void update(long now,int next,boolean allowed){
        if(done)return;
        if(eligible)progress(now);
        eligible=allowed;
        durations[stage]+=Math.max(0,now-changed);
        changed=now;
        stage=next;
    }
    long[] finish(long now){
        update(now,stage,false);
        done=true;
        return durations.clone();
    }
    boolean waiting(long now){return !done&&now-start<WAIT;}
    boolean visible(long now){return eligible&&!done&&now-start>=300;}
    boolean expired(long now){return eligible&&!done&&now-start>=TIMEOUT;}
    String label(long now){
        if(!visible(now))return "";
        if(expired(now))return "Сеть не подключилась";
        long elapsed=now-start;
        String prefix=lan?"LAN · ":"";
        if(elapsed>2*expected)return prefix+"Дольше обычного…";
        String text=lan&&stage==START?"Запуск LAN…":prefix+LABELS[stage];
        return text+" ≈ "+Math.max(1,(expected-elapsed+999)/1000)+" с";
    }
    float progress(long now){
        if(done)return 1;
        long passed=0;
        for(int i=0;i<stage;i++)passed+=weights[i];
        // Repeated broadcasts and polling contribute to the same stage.
        passed+=Math.min(weights[stage],durations[stage]+Math.max(0,now-changed));
        highWater=Math.max(highWater,Math.min(.98f,(float)passed/totalWeight));
        return highWater;
    }
    float animatedProgress(long now){
        if(done)return 1;
        // Cap catch-up after a dropped frame or a hint temporarily covering the bar.
        long dt=lastFrame<0?32:Math.max(0,Math.min(50,now-lastFrame));
        lastFrame=now;
        float gap=progress(now)-displayed;
        displayed+=Math.min(gap,Math.min(dt*.0012f,dt*(.0001f+gap*.007f)));
        return displayed;
    }
}
