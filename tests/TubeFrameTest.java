package local.proskurnin.preview;
public class TubeFrameTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        TubeFrame f=new TubeFrame();
        float w=1,h=1;
        for(int i=0;i<240;i++){
            check(f.update(i,false,false));
            check(f.width<=w && f.height<=h && (f.width==1||f.height==0));
            w=f.width;h=f.height;
        }
        check(w<.02 && h==0 && !f.update(240,false,false));
        check(f.update(0,true,false)&&f.width==0&&f.height==0);
        check(f.update(90,true,false)&&f.light==1&&f.height==0);
        check(f.update(449,true,false)&&f.height>.99&&!f.update(450,true,false));
        TubeFrame reversed=new TubeFrame();
        for(int i=1;i<720;i++){
            check(f.update(i,true,true)&&reversed.update(720-i,false,true));
            check(Math.abs(f.width-reversed.width)+Math.abs(f.height-reversed.height)<.0001);
        }
        System.out.println("TubeFrame passed");
    }
}
