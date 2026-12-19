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
        System.out.println("VolumePolicy: passed");
    }
}
