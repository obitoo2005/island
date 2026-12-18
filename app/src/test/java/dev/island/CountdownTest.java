package dev.island;

import java.util.Random;

/** Countdown accuracy across pause, process death, clock changes and reboots. Run without Android. */
public final class CountdownTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Countdown c = new Countdown();
        check(!c.active() && c.remaining(5) == 0 && !c.finished(5), "new countdown is inactive");
        c.start(300_000, 10_000, 1_000_000, 4);
        check(c.running() && c.remaining(10_000) == 300_000, "starts full");
        check(c.end() == 310_000, "end on the monotonic clock");
        check(c.remaining(160_000) == 150_000 && Math.abs(c.fraction(160_000) - 0.5f) < 1e-6, "halfway");
        c.pause(160_000);
        check(!c.running() && c.remaining(999_999) == 150_000, "paused remainder is frozen");
        c.resume(200_000, 2_000_000, 4);
        check(c.remaining(200_000) == 150_000 && c.end() == 350_000, "resume keeps the remainder");
        check(c.finished(350_000) && c.remaining(400_000) == 0, "finishes at zero and stays there");
        c.cancel();
        check(!c.active() && c.save().equals("0,0,0,0,0,0"), "cancel clears everything");

        // Limits.
        c.start(10, 0, 0, 1);
        check(c.span() == 1_000, "at least one second");
        c.start(Long.MAX_VALUE, 0, 0, 1);
        check(c.span() == Countdown.MAX, "at most a day");

        // Process death on the same boot keeps the monotonic end.
        Countdown a = new Countdown();
        a.start(600_000, 50_000, 5_000_000, 9);
        Countdown back = Countdown.load(a.save(), 80_000, 9_999_999, 9);
        check(back.running() && back.remaining(80_000) == 570_000, "restored on the same boot, wall clock ignored");
        // A reboot restarts the monotonic clock: the wall clock carries it over.
        Countdown rebooted = Countdown.load(a.save(), 1_000, 5_030_000, 10);
        check(rebooted.remaining(1_000) == 570_000, "carried over a reboot");
        // The wall clock moved back across a reboot: never more than the span.
        Countdown back2 = Countdown.load(a.save(), 1_000, 4_000_000, 10);
        check(back2.remaining(1_000) == 600_000, "clamped to the span");
        // Finished during a long reboot.
        Countdown late = Countdown.load(a.save(), 1_000, 9_000_000, 10);
        check(late.finished(1_000), "finished while off");
        // Monotonic end too far ahead means a reboot the count missed.
        Countdown far = Countdown.load("1,99999999,5600000,600000,600000,9", 1_000, 5_030_000, 9);
        check(far.remaining(1_000) == 570_000, "impossible monotonic end uses the wall clock");
        // A paused one keeps its remainder across anything.
        a.pause(110_000);
        Countdown paused = Countdown.load(a.save(), 3, 1, 77);
        check(!paused.running() && paused.remaining(3) == 540_000, "paused survives a reboot");

        // Bad stored values.
        for (String bad : new String[] {null, "", "x", "1,2,3", "1,a,b,c,d,e", "1,0,0,5,4,1", "0,0,0,-1,5,1",
                "1,0,0,0,0,1", "1,0,0,0," + (Countdown.MAX + 1) + ",1"}) {
            check(!Countdown.load(bad, 0, 0, 1).active(), "unreadable value is inactive: " + bad);
        }

        // Random round trips never gain time or exceed the span.
        Random random = new Random(3);
        for (int i = 0; i < 10_000; i++) {
            Countdown r = new Countdown();
            long now = random.nextInt(1_000_000);
            long wall = 1_700_000_000_000L + random.nextInt(1_000_000);
            r.start(1_000 + random.nextInt(3_600_000), now, wall, 1);
            long step = random.nextInt(4_000_000);
            if (random.nextBoolean()) r.pause(now + step / 2);
            Countdown loaded = Countdown.load(r.save(), now + step, wall + step, random.nextBoolean() ? 1 : 2);
            check(loaded.remaining(now + step) <= loaded.span(), "never above the span");
            check(loaded.remaining(now + step) <= r.remaining(now + step / 2 + (r.running() ? step / 2 : 0))
                    || !r.running(), "never gains time");
            check(loaded.fraction(now + step) >= 0f && loaded.fraction(now + step) <= 1f, "fraction in range");
        }
        System.out.println(checks + " countdown checks passed");
    }
}
