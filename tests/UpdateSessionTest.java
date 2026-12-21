package local.proskurnin.panel;

public final class UpdateSessionTest {
    static void require(boolean ok) { if (!ok) throw new AssertionError(); }
    static UpdateSession session() { return new UpdateSession(122,123,1000,5,301000,9000); }
    public static void main(String[] args) {
        UpdateSession s = session();
        require(!s.claim(123, 10000));
        require(!s.offer(122, 10000));
        require(!s.offer(124, 10000));
        require(s.offer(123, 20000));
        require(!s.offer(123, 21000));
        require(!s.claim(124, 22000));
        require(s.claim(123, 23000));
        require(s.deadline - 23000 == 278000 && s.start == 1000);
        require(!s.claim(123, 24000));
        s = session();
        require(s.offer(123, 40000));
        s.cancel();
        require(!s.claim(123, 40001));
        require(!session().offer(123, 69000));
        require(!session().offer(123, 8999));
        require(!new UpdateSession(122,123,1000,2,121000,2000).valid(2500));
        require(!new UpdateSession(122,123,1000,5,302000,2000).valid(2500));
        require(!new UpdateSession(122,122,1000,0,0,2000).valid(2500));
        require(new UpdateSession(122,123,1000,0,0,2000).valid(2500));
        System.out.println("UpdateSession OK");
    }
}
