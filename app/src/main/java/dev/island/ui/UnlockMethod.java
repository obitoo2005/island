package dev.island.ui;

import android.content.Context;

/**
 * Holds the most recent authoritative report of how the device was unlocked. Only the optional
 * Shizuku integration reports one, and only for a successful face or fingerprint check that it read
 * from a narrowly filtered system signal. The report alone never shows anything: the unlock motif
 * plays only after Android says the user is present, and a report that is stale or missing
 * leaves the generic padlock in place.
 */
public final class UnlockMethod {
    public static final String KEY = "unlock_method_motif";
    private static int symbol;
    private static long at = Long.MIN_VALUE;

    private UnlockMethod() {}

    /**
     * Records a confirmed face or fingerprint match.
     *
     * @param method {@link IslandItem#SYMBOL_FACE} or {@link IslandItem#SYMBOL_FINGERPRINT}
     * @param uptime {@link android.os.SystemClock#uptimeMillis()} when the system logged it
     */
    public static synchronized void report(int method, long uptime) {
        if (method != IslandItem.SYMBOL_FACE && method != IslandItem.SYMBOL_FINGERPRINT) return;
        symbol = method;
        at = uptime;
    }

    public static synchronized void clear() {
        symbol = 0;
        at = Long.MIN_VALUE;
    }

    /** Returns the method symbol for an unlock at {@code now}, or 0 for the generic padlock. */
    static synchronized int take(Context context, long now) {
        int result = LockMotif.pickMethod(symbol, at, now,
                context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(KEY, false));
        symbol = 0;
        at = Long.MIN_VALUE;
        return result;
    }
}
