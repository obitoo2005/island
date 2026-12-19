package dev.island.events;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import java.io.PrintWriter;

import dev.island.IslandConfig;
import dev.island.IslandHub;

/**
 * Catches the moment the keyguard finishes going away.
 *
 * <p>Android sends SCREEN_ON and USER_PRESENT around an unlock, but {@code KeyguardManager} can
 * keep reporting the keyguard as locked for a short while afterwards, notably on Android 12 while
 * its exit animation runs. A check made inside that window used to pause the island, and with no
 * later broadcast nothing resumed it until the next screen change. Android offers ordinary apps
 * no callback for the keyguard state, so while the screen is on and the keyguard still reports
 * locked, this re-checks a few times with growing gaps and then stops. A real lock screen that
 * stays up costs at most {@link #STEPS} checks; the next screen or unlock broadcast arms it again.
 */
public final class KeyguardSettle {
    /** Gaps between checks, in milliseconds. About 6.3 seconds in all. */
    static final long[] STEPS = {50, 100, 200, 400, 800, 1600, 3200};

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Context app;
    private static int step = -1;
    // Only a delivered USER_PRESENT justifies a short high-resolution settle window.
    private static boolean confirming;
    private static long deadline;
    private static int armed;
    private static int settled;
    private static int expired;

    private static final Runnable check = KeyguardSettle::check;

    private KeyguardSettle() {}

    /** Called when the island may not present. Arms the re-checks only when the lock looks transitional. */
    public static void awaitUnlock(Context context) {
        if (!awakeAndLocked(context)) return;
        app = context.getApplicationContext();
        if (step >= 0) return;
        confirming = false;
        armed++;
        step = 0;
        LifecycleTrace.note(context, "settle: armed", false);
        main.postDelayed(check, STEPS[0]);
    }

    /** A real unlock supersedes any long backoff left over from SCREEN_ON. */
    public static void userPresent(Context context) {
        if (!awakeAndLocked(context)) {
            cancel();
            return;
        }
        if (step >= 0 && confirming) return;
        cancel();
        app = context.getApplicationContext();
        confirming = true;
        deadline = android.os.SystemClock.uptimeMillis() + 6350;
        armed++;
        step = 0;
        main.postDelayed(check, 16);
    }

    private static void check() {
        Context context = app;
        if (context == null || step < 0) return;
        if (IslandConfig.unlocked(context)) {
            step = -1;
            settled++;
            LifecycleTrace.note(context, "settle: unlocked, resuming", false);
            IslandHub.refresh();
            IslandListener.refreshIfConnected();
            return;
        }
        step++;
        long remaining = deadline - android.os.SystemClock.uptimeMillis();
        if (!awakeAndLocked(context) || (confirming ? remaining <= 0 : step >= STEPS.length)) {
            step = -1;
            expired++;
            LifecycleTrace.note(context, "settle: stopped", false);
            return;
        }
        long gap = step < 8 ? 16 : step < 30 ? 32 : 128;
        main.postDelayed(check, confirming ? Math.min(gap, remaining) : STEPS[step]);
    }

    static boolean awakeAndLocked(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        return power != null && power.isInteractive() && !IslandConfig.unlocked(context);
    }

    /** Stops pending checks, for example when the listener goes away. */
    public static void cancel() {
        main.removeCallbacks(check);
        step = -1;
    }

    public static void dump(PrintWriter out) {
        out.println("Keyguard settle: armed " + armed + ", resumed " + settled + ", stopped " + expired
                + (step >= 0 ? ", checking (step " + step + ")" : ""));
    }
}
