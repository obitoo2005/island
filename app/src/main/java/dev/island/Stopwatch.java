package dev.island;

/**
 * A stopwatch that stays exact across lock, rotation and process death. It is measured on the
 * monotonic clock (elapsedRealtime) while the phone stays up. After a reboot that clock restarts,
 * so the stored wall-clock start carries a running stopwatch over; a paused one keeps its total.
 * Pure Java so the regression tests run without Android.
 */
public final class Stopwatch {
    private boolean running;
    /** Monotonic time at which a running stopwatch read zero. */
    private long base;
    /** Wall-clock time at which a running stopwatch read zero, for reboots. */
    private long wallBase;
    /** Total of a paused stopwatch. */
    private long total;
    private int boot;

    public boolean running() { return running; }

    /** True once it has been started and not reset. */
    public boolean active() { return running || total > 0; }

    public long elapsed(long now) {
        return running ? Math.max(0L, now - base) : total;
    }

    /** Monotonic time at which the clock read zero, for a count-up display. */
    public long base(long now) {
        return running ? base : now - total;
    }

    public void start(long now, long wall, int bootCount) {
        if (running) return;
        base = now - total;
        wallBase = wall - total;
        boot = bootCount;
        running = true;
    }

    public void pause(long now) {
        if (!running) return;
        total = Math.max(0L, now - base);
        running = false;
    }

    public void toggle(long now, long wall, int bootCount) {
        if (running) pause(now); else start(now, wall, bootCount);
    }

    public void reset() {
        running = false;
        total = base = wallBase = 0L;
    }

    /** Stored form: running, monotonic base, wall base, paused total, boot count. */
    public String save() {
        return (running ? 1 : 0) + "," + base + "," + wallBase + "," + total + "," + boot;
    }

    /**
     * Reads a stored stopwatch. A running one from an earlier boot, or one whose monotonic start is
     * in the future, is rebuilt from the wall clock; an unreadable value gives a reset stopwatch.
     */
    public static Stopwatch load(String value, long now, long wall, int bootCount) {
        Stopwatch s = new Stopwatch();
        if (value == null || value.isEmpty()) return s;
        String[] parts = value.split(",");
        if (parts.length != 5) return s;
        try {
            boolean running = "1".equals(parts[0]);
            long base = Long.parseLong(parts[1]);
            long wallBase = Long.parseLong(parts[2]);
            long total = Long.parseLong(parts[3]);
            int boot = Integer.parseInt(parts[4]);
            if (total < 0) return s;
            s.total = total;
            s.boot = boot;
            if (running) {
                boolean rebooted = boot != bootCount || base > now;
                long carried = rebooted ? wall - wallBase : now - base;
                if (carried < 0) carried = 0;
                s.base = now - carried;
                s.wallBase = wall - carried;
                s.boot = bootCount;
                s.running = true;
            }
        } catch (NumberFormatException e) {
            return new Stopwatch();
        }
        return s;
    }

    /** "1:02:03" or "2:03", the same shape the island uses for clocks. */
    public static String format(long ms) {
        long seconds = Math.max(0L, ms) / 1000L;
        long h = seconds / 3600L, m = seconds / 60L % 60L, sec = seconds % 60L;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, sec);
    }
}
