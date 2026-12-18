package dev.island.events;

import java.util.Random;

/** Battery banners show once per crossing, never in a flood. */
public final class BatteryWatchTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static BatteryWatch.Reading r(int level, boolean full, boolean plugged) {
        return new BatteryWatch.Reading(level, full, plugged, false);
    }

    public static void main(String[] args) {
        BatteryWatch b = new BatteryWatch();
        b.prime(r(50, false, false));
        check(b.update(r(49, false, false)) == BatteryWatch.NONE, "ordinary drain is quiet");
        check(b.low(), "Android's low broadcast shows once");
        check(!b.low(), "and not again");
        check(b.update(r(5, false, false)) == BatteryWatch.CRITICAL, "critical at 5%");
        check(b.update(r(4, false, false)) == BatteryWatch.NONE, "critical shows once");
        check(b.update(r(6, false, false)) == BatteryWatch.NONE, "hovering does not repeat");
        check(b.update(r(5, false, false)) == BatteryWatch.NONE, "hovering back does not repeat");
        check(b.update(r(9, false, false)) == BatteryWatch.NONE, "climbing past the reset");
        check(b.update(r(5, false, false)) == BatteryWatch.CRITICAL, "a new crossing shows again");

        // Plugging in clears low and critical; full shows once per plug.
        check(b.update(r(5, false, true)) == BatteryWatch.NONE, "plugged");
        check(!b.low(), "no low banner while plugged");
        check(b.update(r(100, true, true)) == BatteryWatch.FULL, "full once");
        check(b.update(r(100, true, true)) == BatteryWatch.NONE, "full is not repeated");
        b.unplugged();
        check(b.update(r(100, false, false)) == BatteryWatch.NONE, "unplugged at full");
        check(b.update(r(100, true, true)) == BatteryWatch.FULL, "full again after a new plug");

        // A sticky broadcast primes without showing anything.
        BatteryWatch p = new BatteryWatch();
        p.prime(r(3, false, false));
        check(p.update(r(3, false, false)) == BatteryWatch.NONE, "already critical when the island started");
        BatteryWatch q = new BatteryWatch();
        q.prime(r(100, true, true));
        check(q.update(r(100, true, true)) == BatteryWatch.NONE, "already full when the island started");
        BatteryWatch unknown = new BatteryWatch();
        unknown.prime(r(-1, false, false));
        check(unknown.update(r(-1, false, false)) == BatteryWatch.NONE, "unknown level is quiet");

        // A long random walk never shows more banners than real crossings.
        Random random = new Random(7);
        for (int run = 0; run < 500; run++) {
            BatteryWatch w = new BatteryWatch();
            int level = 1 + random.nextInt(100);
            boolean plugged = random.nextBoolean();
            w.prime(r(level, level == 100 && plugged, plugged));
            int shown = 0;
            int crossings = 0;
            boolean armed = !(level <= 5 && !plugged);
            for (int step = 0; step < 2_000; step++) {
                if (random.nextInt(200) == 0) plugged = !plugged;
                level = Math.max(0, Math.min(100, level + (plugged ? 1 : -1) * random.nextInt(2)
                        + (random.nextInt(10) == 0 ? (random.nextBoolean() ? 1 : -1) : 0)));
                if (!plugged) w.unplugged();
                int event = w.update(r(level, plugged && level == 100, plugged));
                if (event == BatteryWatch.CRITICAL) {
                    shown++;
                    check(!plugged && level <= BatteryWatch.CRITICAL_LEVEL, "critical only when it is");
                }
                if (!plugged && level <= 5 && armed) {
                    crossings++;
                    armed = false;
                }
                if (plugged || level > BatteryWatch.CRITICAL_RESET) armed = true;
            }
            check(shown == crossings, "one critical banner per crossing");
        }
        System.out.println(checks + " battery event checks passed");
    }
}
