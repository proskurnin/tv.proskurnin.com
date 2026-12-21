package local.proskurnin.preview;
public class VolumePolicyTest {
    static void check(boolean ok){if(!ok) throw new AssertionError();}
    public static void main(String[] args){
        check(VolumePolicy.supported("mobi.zona") && VolumePolicy.supported("tv.okko.androidtv"));
        check(VolumePolicy.supported("com.google.android.youtube.tv"));
        check(!VolumePolicy.supported("com.android.systemui")&&!VolumePolicy.supported(null));
        check(VolumePolicy.next(55,55,20,100,false)==20);
        for(int n=20;n<55;n++)check(VolumePolicy.next(n,n,55,100,false)==n+1);
        check(VolumePolicy.next(21,22,55,100,false)==21);
        check(VolumePolicy.next(20,20,55,100,true)==20);
        check(VolumePolicy.next(0,0,55,100,false)==0);
        check(VolumePolicy.next(5,5,12,15,false)==5);
        for(int invalid:new int[]{-1,0,101})check(VolumePolicy.next(55,55,invalid,100,false)==55);
        for(int h=0;h<24;h++){
            check(VolumePolicy.night(h,23,8)==(h>=23 || h<8));
            check(VolumePolicy.night(h,1,7)==(h>=1 && h<7));
            check(!VolumePolicy.night(h,8,8));
        }
        check(VolumePolicy.limit(0,0,0,true,true)==100);
        check(VolumePolicy.limit(30,12,9,true,true)==9);
        check(VolumePolicy.limit(30,12,9,true,false)==12);
        check(VolumePolicy.limit(30,12,9,false,false)==30);
        check(VolumePolicy.limit(10,15,18,true,true)==10);
        check(VolumePolicy.limit(109,-1,0,true,true)==100);
        for(int n=0;n<=100;n++) {
            check(VolumePolicy.reduced(n,12,false)==Math.min(n,12));
            check(VolumePolicy.reduced(n,12,true)==n);
            check(VolumePolicy.reduced(n,0,false)==n);
        }
        check(!VolumePolicy.remember(12,12,false));
        check(!VolumePolicy.remember(15,12,false));
        check(!VolumePolicy.remember(0,12,false));
        check(!VolumePolicy.remember(9,12,true));
        check(VolumePolicy.remember(11,12,false));
        check(VolumePolicy.remember(100,100,false));
        System.out.println("VolumePolicy: passed");
    }
}
