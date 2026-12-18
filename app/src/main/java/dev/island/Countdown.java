package dev.island;

/**
 * A countdown timer kept as its end time, so it stays exact across lock, rotation and process
 * death. It runs on the monotonic clock (elapsedRealtime) while the phone stays up; after a reboot
 * the stored wall-clock end carries it over. Pure Java so the regression tests run without Android.
 *
 * <p>Andronymic draws the countdown and reports when it ends, but it is not an alarm clock: with
 * the screen off, Android may hold the island's completion until the phone wakes. Timers set in the
 * Clock app ring on time and still show in the island.
 */
public final class Countdown {
    /** The longest countdown the island offers. */
    public static final long MAX = 24L * 60L * 60L * 1000L;

    private boolean running;
    /** Monotonic time at which a running countdown reaches zero. */
    private long end;
    /** Wall-clock time at which a running countdown reaches zero, for reboots. */
    private long wallEnd;
    /** What is left on a paused countdown. */
    private long left;
    /** The length it was started with, for the progress ring. */
    private long span;
    private int boot;

    public boolean running() { return running; }

    /** Started and neither cancelled nor finished and dismissed. */
    public boolean active() { return span > 0; }

    public long span() { return span; }

    public long remaining(long now) {
        if (!active()) return 0L;
        return running ? Math.max(0L, end - now) : left;
    }

    public boolean finished(long now) {
        return active() && remaining(now) == 0L;
    }

    /** Monotonic time at which a running countdown reaches zero. */
    public long end() { return end; }

    /** Fraction of the countdown still to go, from 1 at the start to 0 at the end. */
    public float fraction(long now) {
        return span <= 0 ? 0f : Math.max(0f, Math.min(1f, remaining(now) / (float) span));
    }

    public void start(long length, long now, long wall, int bootCount) {
        cancel();
        long clamped = Math.max(1_000L, Math.min(MAX, length));
        span = clamped;
        left = clamped;
        resume(now, wall, bootCount);
    }

    public void pause(long now) {
        if (!running) return;
        left = Math.max(0L, end - now);
        running = false;
    }

    public void resume(long now, long wall, int bootCount) {
        if (running || !active() || left <= 0) return;
        end = now + left;
        wallEnd = wall + left;
        boot = bootCount;
        running = true;
    }

    public void toggle(long now, long wall, int bootCount) {
        if (running) pause(now); else resume(now, wall, bootCount);
    }

    /** A time edit must not move the elapsed deadline, even across the next reboot. */
    void rebase(long now, long wall) {
        if (running) wallEnd = wall + remaining(now);
    }

    public void cancel() {
        running = false;
        end = wallEnd = left = span = 0L;
        boot = 0;
    }

    /** Stored form: running, monotonic end, wall end, paused remainder, span, boot count. */
    public String save() {
        return (running ? 1 : 0) + "," + end + "," + wallEnd + "," + left + "," + span + "," + boot;
    }

    /**
     * Reads a stored countdown. A running one from an earlier boot, or one whose monotonic end is
     * further away than its own length, is rebuilt from the wall clock. An unreadable value gives an
     * inactive countdown.
     */
    public static Countdown load(String value, long now, long wall, int bootCount) {
        Countdown c = new Countdown();
        if (value == null || value.isEmpty()) return c;
        String[] parts = value.split(",");
        if (parts.length != 6) return c;
        try {
            if (!"1".equals(parts[0]) && !"0".equals(parts[0])) return c;
            boolean running = "1".equals(parts[0]);
            long end = Long.parseLong(parts[1]);
            long wallEnd = Long.parseLong(parts[2]);
            long left = Long.parseLong(parts[3]);
            long span = Long.parseLong(parts[4]);
            int boot = Integer.parseInt(parts[5]);
            if (end < 0 || wallEnd < 0 || span <= 0 || span > MAX || left < 0 || left > span) return c;
            c.span = span;
            c.left = left;
            c.boot = boot;
            if (running) {
                boolean rebooted = boot != bootCount || end - now > span;
                long remaining = rebooted ? wallEnd - wall : end - now;
                remaining = Math.max(0L, Math.min(span, remaining));
                c.end = now + remaining;
                c.wallEnd = wall + remaining;
                c.boot = bootCount;
                c.running = true;
            }
        } catch (NumberFormatException e) {
            return new Countdown();
        }
        return c;
    }
}
