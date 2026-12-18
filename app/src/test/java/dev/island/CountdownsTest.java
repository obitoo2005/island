package dev.island;

import java.util.List;

/** Several countdowns at once: slots, finishing order, storage and migration. Run without Android. */
public final class CountdownsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Countdowns set = new Countdowns();
        check(set.isEmpty() && set.nextEnd() == -1, "empty set");
        int a = set.start(300_000, 0, 1_000_000, 1);
        int b = set.start(60_000, 0, 1_000_000, 1);
        int c = set.start(600_000, 0, 1_000_000, 1);
        check(a != b && b != c && set.full(), "three distinct timers");
        check(set.nextEnd() == 60_000, "earliest end first");
        int d = set.start(120_000, 10_000, 1_010_000, 1);
        check(set.find(b) == null && set.find(d) != null && set.entries().size() == 3,
                "a fourth replaces the one closest to its end");
        set.find(a).timer.pause(20_000);
        check(set.nextEnd() == 130_000, "a paused timer has no end");

        // Storage across process death, and a reboot through the wall clock.
        String saved = set.save();
        Countdowns back = Countdowns.load(saved, null, 30_000, 1_030_000, 1);
        check(back.entries().size() == 3 && back.find(a) != null && !back.find(a).timer.running(), "restored");
        check(back.find(c).timer.remaining(30_000) == 570_000, "same boot keeps the monotonic end");
        Countdowns rebooted = Countdowns.load(saved, null, 500, 1_030_000, 2);
        check(rebooted.find(c).timer.remaining(500) == 570_000, "reboot uses the wall clock");
        back.cancel(a);
        int e = back.start(1_000, 30_000, 1_030_000, 1);
        check(e > Math.max(a, Math.max(c, d)), "ids keep counting up after a reload");

        // Finishing.
        List<Countdowns.Entry> done = back.takeFinished(131_000);
        check(done.size() == 2 && back.find(d) == null && back.find(e) == null, "both due timers finish together");
        check(back.entries().size() == 1 && back.find(c) != null, "the other keeps running");
        back.cancel(999);
        check(back.entries().size() == 1, "unknown ids are ignored");
        back.cancel(c);
        check(back.isEmpty(), "cancel removes it");

        // Migration from the single countdown of 7.2.
        Countdown old = new Countdown();
        old.start(90_000, 0, 5_000, 3);
        Countdowns migrated = Countdowns.load(null, old.save(), 10_000, 15_000, 3);
        check(migrated.entries().size() == 1 && migrated.entries().get(0).timer.remaining(10_000) == 80_000,
                "the 7.2 countdown is taken over");

        // Bad values never throw and never give more than three.
        for (String bad : new String[] {"", "x", "1;", "1;a:b", "2;1:0,0,0,0,0,0", "5;1:x;1:y;0:z",
                "3;1:1,0,0,5,5,1;1:1,0,0,5,5,1"}) {
            Countdowns s = Countdowns.load(bad, null, 0, 0, 1);
            check(s.entries().size() <= 1, "bad value is safe: " + bad);
        }
        StringBuilder many = new StringBuilder("1");
        for (int i = 1; i <= 8; i++) many.append(';').append(i).append(":0,0,0,5000,5000,1");
        check(Countdowns.load(many.toString(), null, 0, 0, 1).entries().size() == Countdowns.MAX, "at most three");
        check(Countdowns.load(";;", null, 0, 0, 1).isEmpty(), "empty fields");
        Countdowns wrap = Countdowns.load("9999;1:0,0,0,2000,2000,1;9999:0,0,0,5000,5000,1", null, 0, 0, 1);
        check(wrap.start(5000, 0, 0, 1) == 2, "wrapped ids skip active entries");
        Countdown jump = new Countdown();
        jump.start(50_000, 100, 30_000, 2);
        jump.rebase(10_100, 3_600_000);
        check(jump.remaining(10_100) == 40_000, "time change preserves elapsed deadline");
        check(Countdown.load(jump.save(), 10, 3_610_000, 3).remaining(10) == 30_000, "reboot after clock edit");
        jump.start(60_000, 10_100, 3_600_000, 2);
        check(jump.remaining(10_100) == 60_000, "restart while running");
        check(back.takeFinished(Long.MAX_VALUE).isEmpty(), "late alarm after cancellation");
        check(wrap.takeFinished(5000).size() == 1 && wrap.takeFinished(5000).isEmpty(), "duplicate alarm");
        System.out.println("Countdowns checks passed: " + checks);
    }
}
