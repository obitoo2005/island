package dev.island.events;

import java.util.Locale;
import java.util.Random;

/** A fixed seed makes a failing sequence reproducible in CI. */
public final class StressTest {
    public static void main(String[] args) {
        Random random = new Random(60303);
        for (int i = 0; i < 10_000; i++) {
            int h = random.nextInt(100), m = random.nextInt(60), s = random.nextInt(60);
            String clock = String.format(Locale.US, "%02d:%02d:%02d", h, m, s);
            String units = h + "h" + m + "m" + s + "s";
            long expected = 1000L * (h * 3600L + m * 60L + s);
            assert Durations.parse(clock) == expected : clock;
            assert Durations.parse(units) == expected : units;
            long wall = 1760000000000L, uptime = 1230000L;
            long delta = (long) (random.nextDouble() * expected);
            assert Durations.deadline(uptime, wall, wall, expected)
                    == Durations.deadline(uptime + delta, wall + delta, wall, expected);
        }
        System.out.println("10,000 timer cases passed (clock, compact units, refresh)");
        for (int i = 0; i < 1_000; i++) checkQueue(random);
        System.out.println("100,000 mixed notification operations passed");
    }

    private static void checkQueue(Random random) {
        AlertQueue<Object> queue = new AlertQueue<>();
        long now = 0;
        for (int k = 0; k < 100; k++) {
            String key = "key" + random.nextInt(10), group = "chat" + random.nextInt(8);
            now += random.nextInt(2200);
            Object old = queue.current(now, 5000);
            switch (random.nextInt(10)) {
                case 0 -> queue.remove(key);
                case 1 -> queue.silence(key);
                case 2 -> {
                    if (old != null) assert queue.dismiss(old);
                }
                case 3 -> queue.clearCards();
                default -> {
                    String signature = "message" + random.nextInt(5);
                    boolean once = random.nextBoolean();
                    Object post = new Object();
                    queue.offer(key, group, signature, once, post, now);
                    Object item = queue.current(now, 5000);
                    long end = queue.deadline();
                    queue.offer(key, group, signature, once, post, now);
                    assert queue.current(now, 5000) == item;
                    assert queue.deadline() == end;
                }
            }
            Object next = queue.current(now, 5000);
            if (next != null) {
                assert queue.contains(next);
                assert queue.deadline() > now;
            }
        }
        int count = 0;
        Object item;
        while ((item = queue.current(now, 5000)) != null) {
            if (!queue.dismiss(item)) throw new AssertionError("Visible card cannot be dismissed");
            count++;
        }
        assert count <= 4 : count;
    }
}
