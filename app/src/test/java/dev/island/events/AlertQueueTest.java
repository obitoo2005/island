package dev.island.events;

public final class AlertQueueTest {
    public static void main(String[] args) {
        assert AlertQueue.eligible(3, 3, true, false, false, false);
        assert !AlertQueue.eligible(1, 3, true, false, false, false);
        assert !AlertQueue.eligible(0, 4, true, false, false, false);
        assert !AlertQueue.eligible(2, 4, false, false, false, false);
        assert !AlertQueue.eligible(3, 4, true, true, false, false);
        assert !AlertQueue.eligible(3, 4, true, false, true, false);
        assert !AlertQueue.eligible(3, 4, true, false, false, true);

        AlertQueue<String> boundary = new AlertQueue<>();
        boundary.offer("a", "thread", "one", false, "first", 12, 800);
        boundary.offer("b", "other", "two", false, "second", 13, 810);
        assert boundary.pendingPosts().size() == 2;
        boundary.dismiss("first");
        assert !boundary.pendingPosts().containsKey("a");
        assert boundary.pendingPosts().get("b") == 810L;
        boundary.clear();
        assert boundary.pendingPosts().isEmpty();
        AlertQueue<String> q = new AlertQueue<>();
        q.offer("a", "chat", "first", false, "one", 0);
        assert q.current(0, 5000).equals("one");
        q.offer("a", "chat", "first", false, "newIntent", 4000);
        assert q.current(4000, 5000).equals("newIntent") && q.deadline() == 5000;
        q.offer("a", "chat", "another", true, "fresh", 4100);
        assert q.current(4100, 5000).equals("fresh") && q.deadline() == 5000;
        q.offer("b", "other", "msg", false, "waiting", 4200);
        assert !q.isWaiting("fresh") && q.isWaiting("waiting") && !q.isWaiting("missing");
        assert q.current(4900, 5000).equals("fresh");
        assert q.current(5000, 5000).equals("waiting");
        assert q.waiting() == 0 && !q.isWaiting("waiting");
        assert q.dismiss("waiting") && q.current(5100, 5000) == null;
        q.offer("b", "other", "msg", false, "repost", 5200);
        assert q.current(5200, 5000) == null;
        q.remove("b");
        q.offer("b", "other", "msg", false, "new", 5300);
        assert q.current(5300, 5000).equals("new");
        q.offer("c", "other", "changed", false, "replacement", 5400);
        assert q.current(5400, 5000).equals("replacement");
        assert !q.dismiss("new");
        for (int i = 0; i < 8; i++) q.offer("k"+i, "q"+i, "s", false, "item"+i, 5500+i);
        assert q.current(6000, 5000).equals("replacement");
        assert q.remove("c") && q.current(6001, 5000).equals("item5");
        assert q.retain(key -> !key.equals("k5"));
        assert q.current(6002, 5000).equals("item6");
        assert q.current(30000, 5000) == null;
        q.remember("old", "old");
        q.offer("old", "old", "new", true, "old", 30001);
        assert q.current(30001, 5000) == null;
        q.clear();
        q.offer("k", "A", "original", false, "original", 0);
        assert q.current(0, 5000).equals("original");
        q.clearCards();
        q.offer("k", "A", "original", false, "settings replay", 1);
        assert q.current(1, 5000) == null;
        q.offer("k", "A", "new", false, "changed", 2);
        assert q.current(2, 5000).equals("changed");
        q.offer("k", "B", "new", false, "retargeted", 3);
        assert q.current(3, 5000) == null;
        q.offer("k", "B", "other", false, "visible", 4);
        assert q.silence("k");
        q.offer("k", "B", "other", false, "repeated", 5);
        assert q.current(5, 5000) == null;
        q.remove("k");
        q.offer("k", "B", "other", false, "legitimate", 6);
        assert q.current(6, 5000).equals("legitimate");
        for (long duration : new long[]{2000, 5000, 10000}) {
            q.clear();
            for (int i = 0; i < 4; i++) q.offer("k"+i, "t"+i, "s", false, "card"+i, 10L*i);
            assert q.waiting() == 3;
            for (int i = 0; i < 4; i++) {
                long now = 30 + i * (duration + 50);
                assert ("card"+i).equals(q.current(now, duration));
                assert q.waiting() == 3 - i;
                assert q.deadline() == now + duration;
            }
            assert q.current(30 + 4 * (duration + 50), duration) == null;
        }
        q.clear();
        q.offer("a","chat","1",false,"first",0);
        assert q.countAfter("a","chat","1",false) == 1;
        assert q.countAfter("a","chat","2",false) == 2;
        q.offer("b","chat","2",false,"second",10);
        assert q.countAfter("b","chat","2",false) == 2;
        assert q.countAfter("b","chat","3",true) == 2;
        assert q.current(100,5000).equals("second");
        assert !q.replace("first", "stale");
        assert q.replace("second", "thumbnail") && q.current(101,5000).equals("thumbnail");
        assert q.deadline() == 5100;
        q.offer("c","other","3",false,"other",200);
        q.offer("b","chat","4",false,"latest",4900);
        assert q.current(5100,5000).equals("other");
        q.clear();
        q.offer("old","old","1",false,"old",0);
        assert q.current(16000,10000) == null;
        System.out.println("Alert policy, grouping, expiry and repost tests passed");
    }
}
