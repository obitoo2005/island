package dev.island.events;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.PrintWriter;

/**
 * A small in-memory record of screen, lock and listener transitions, for diagnosing a stuck island.
 *
 * <p>It keeps only event names, times and yes or no states. It never holds notification content,
 * package names, titles or people, it is never written to disk or to the system log, and it is
 * read only through {@code adb shell dumpsys}, which needs a connected computer.
 */
public final class LifecycleTrace {
    private static final int SIZE = 96;
    private static final long[] times = new long[SIZE];
    private static final String[] events = new String[SIZE];
    private static final int[] states = new int[SIZE];
    private static int next;
    private static int count;

    static final int INTERACTIVE = 1;
    static final int KEYGUARD = 2;
    static final int DEVICE_LOCKED = 4;
    static final int ACTIVE = 8;
    static final int PRESENT = 16;

    private LifecycleTrace() {}

    /** Records an event with the current screen and lock state. {@code event} must be a fixed name. */
    public static void note(Context context, String event, boolean active) {
        int state = active ? ACTIVE : 0;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            KeyguardManager guard = context.getSystemService(KeyguardManager.class);
            if (power != null && power.isInteractive()) state |= INTERACTIVE;
            if (guard != null && guard.isKeyguardLocked()) state |= KEYGUARD;
            if (guard != null && guard.isDeviceLocked()) state |= DEVICE_LOCKED;
        } catch (RuntimeException ignored) {
            // A dying process can lose its system services; the event name still helps.
        }
        add(event, state);
    }

    /** Records a renderer decision, which knows whether the island may show. */
    public static void present(String event, boolean present) {
        add(event, present ? PRESENT : 0);
    }

    static synchronized void add(String event, int state) {
        times[next] = SystemClock.elapsedRealtime();
        events[next] = event;
        states[next] = state;
        next = (next + 1) % SIZE;
        if (count < SIZE) count++;
    }

    public static synchronized void dump(PrintWriter out) {
        long now = SystemClock.elapsedRealtime();
        out.println("Andronymic lifecycle trace, newest last (" + count + " events)");
        int start = (next - count + SIZE) % SIZE;
        for (int i = 0; i < count; i++) {
            int at = (start + i) % SIZE;
            out.println(String.format(java.util.Locale.ROOT, "%8d ms ago  %-28s %s",
                    now - times[at], events[at], describe(states[at])));
        }
    }

    static String describe(int state) {
        StringBuilder text = new StringBuilder();
        flag(text, state, INTERACTIVE, "awake");
        flag(text, state, KEYGUARD, "keyguard");
        flag(text, state, DEVICE_LOCKED, "locked");
        flag(text, state, ACTIVE, "listening");
        flag(text, state, PRESENT, "present");
        return text.toString().trim();
    }

    private static void flag(StringBuilder text, int state, int bit, String name) {
        if ((state & bit) != 0) text.append(name).append(' ');
    }

    static synchronized void clearForTest() {
        next = 0;
        count = 0;
    }
}
