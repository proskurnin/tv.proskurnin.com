package local.proskurnin.preview;
public class SubscriberHistoryTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static String id(int i){return String.format("%064x",i);}
    public static void main(String[] args) {
        SubscriberHistory h=new SubscriberHistory(0,"");
        check(!h.accept(id(1),95,100));
        check(h.finish(100)==100);
        check(!h.accept(id(1),95,200));
        check(h.accept(id(2),105,200));
        check(h.accept(id(3),105,200));
        check(!h.accept(id(2),105,200));
        h=new SubscriberHistory(h.finish(200),h.ids());
        check(!h.accept(id(3),105,201));
        check(!h.accept(id(4),106,100000));
        check(!h.accept(id(5),202,201));
        check(!h.accept("malformed",107,201));
        for(int i=10;i<310;i++)h.accept(id(i),210,300);
        check(h.ids().split(",").length==256);
        System.out.println("SubscriberHistory passed");
    }
}
