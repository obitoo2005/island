package dev.island;

/** Stopwatch accuracy across pause, process death, clock changes and reboots. Run without Android. */
public final class StopwatchTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Stopwatch s = new Stopwatch();
        check(!s.active() && s.elapsed(5_000) == 0, "new stopwatch is reset");
        s.start(10_000, 1_000_000, 3);
        check(s.running() && s.elapsed(12_500) == 2_500, "running elapsed");
        check(s.base(12_500) == 10_000, "count-up base");
        s.pause(14_000);
        check(!s.running() && s.elapsed(99_000) == 4_000, "paused total is frozen");
        check(s.base(20_000) == 16_000, "paused base shows total");
        s.start(20_000, 1_010_000, 3);
        check(s.elapsed(21_000) == 5_000, "resume continues the total");
        s.start(25_000, 0, 3);
        check(s.elapsed(26_000) == 10_000, "second start is ignored");

        // Process death: the stored form comes back the same on the same boot.
        String saved = s.save();
        Stopwatch back = Stopwatch.load(saved, 30_000, 1_020_000, 3);
        check(back.running() && back.elapsed(30_000) == s.elapsed(30_000), "restored on the same boot");
        // The wall clock moving does not change a stopwatch on the same boot.
        back = Stopwatch.load(saved, 30_000, 5_000_000, 3);
        check(back.elapsed(30_000) == 14_000, "wall clock change ignored on the same boot");
        // Reboot: monotonic time restarts, the wall clock carries it over.
        back = Stopwatch.load(saved, 2_000, 1_020_000 + 60_000, 4);
        check(back.running() && back.elapsed(2_000) == 14_000 + 60_000, "carried across a reboot");
        // An unknown boot count but a monotonic start in the future also means a reboot.
        back = Stopwatch.load(saved, 1_000, 1_030_000, -1);
        check(back.elapsed(1_000) == 24_000, "future base treated as reboot");
        // A wall clock set backwards across a reboot never gives a negative time.
        back = Stopwatch.load(saved, 1_000, 0, 9);
        check(back.elapsed(1_000) == 0, "never negative");

        s.pause(40_000);
        String paused = s.save();
        back = Stopwatch.load(paused, 500, 9, 7);
        check(!back.running() && back.elapsed(1_000_000) == 24_000, "paused total survives a reboot");
        back.toggle(1_000, 2_000, 7);
        check(back.running() && back.elapsed(2_000) == 25_000, "resume after a reboot");

        s.reset();
        check(!s.active() && s.elapsed(50_000) == 0, "reset");
        for (String bad : new String[] {null, "", "x", "1,2,3", "1,a,3,4,5", "0,0,0,-5,1"}) {
            check(!Stopwatch.load(bad, 1, 1, 1).active(), "bad value " + bad);
        }
        check(Stopwatch.format(0).equals("0:00"), "format zero");
        check(Stopwatch.format(65_999).equals("1:05"), "format minutes");
        check(Stopwatch.format(3_725_000).equals("1:02:05"), "format hours");
        check(Stopwatch.format(-5).equals("0:00"), "format negative");

        // Ten thousand random pause/resume sequences add up exactly.
        java.util.Random r = new java.util.Random(7);
        for (int run = 0; run < 10_000; run++) {
            Stopwatch w = new Stopwatch();
            long now = r.nextInt(1_000_000), expected = 0;
            for (int step = 0; step < 20; step++) {
                long gap = r.nextInt(100_000);
                if (w.running()) expected += gap;
                now += gap;
                if (r.nextInt(5) == 0) w = Stopwatch.load(w.save(), now, now + 9_000_000, 1);
                w.toggle(now, now + 9_000_000, 1);
            }
            check(w.elapsed(now) == expected, "random sequence " + run);
        }
        System.out.println(checks + " stopwatch checks passed");
    }
}
