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
    final long expected;
    private final long[] weights=new long[5], durations=new long[5];
    private long changed, totalWeight;
    int stage=START;
    boolean eligible, done;
    NetBringupPolicy(long start,long[][] history) {
        this.start=changed=start;
        int n=Math.min(5,history.length);
        long[] sums=new long[n];
        for(int i=0;i<5;i++){
            long[] sample=new long[n];
            for(int j=0;j<n;j++){
                sample[j]=history[history.length-n+j][i];
                sums[j]+=sample[j];
            }
            weights[i]=n==0?DEFAULT[i]:median(sample);
            totalWeight+=weights[i];
        }
        expected=n==0?12000:median(sums);
        if(totalWeight==0) {
            Arrays.fill(weights,1);
            totalWeight=5;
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
    void update(long now,int next,boolean allowed){
        if(done)return;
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
        if(elapsed>2*expected)return "Дольше обычного…";
        return LABELS[stage]+" ≈ "+Math.max(1,(expected-elapsed+999)/1000)+" с";
    }
    float progress(long now){
        if(done)return 1;
        long passed=0;
        for(int i=0;i<stage;i++)passed+=weights[i];
        passed+=Math.min(weights[stage],Math.max(0,now-changed));
        return Math.min(.98f,(float)passed/totalWeight);
    }
}
