package dev.island;

import android.os.SystemClock;

import java.util.LinkedHashMap;

/** Opt-in and main-thread only. Never receives a title, sender, action, image or notification key. */
public final class Diagnostics {
    public static final String KEY = "diagnostics";
    public enum Reason {
        SHOWN, QUEUED, REPOST, MUTED, QUIET, DND, EXCLUDED, HIDDEN, INELIGIBLE,
        DISABLED, EXPIRED, REDACTED, INVALID, PREVIEW
    }

    public static final class Decision {
        public final Reason reason;
        public final long elapsed;
        Decision(Reason reason) {
            this.reason = reason;
            elapsed = SystemClock.elapsedRealtime();
        }
    }

    private static final LinkedHashMap<String, Decision> last = new LinkedHashMap<>();
    private static boolean enabled;

    private Diagnostics() {}

    public static void setEnabled(boolean on) {
        enabled = on;
        if (!on) clear();
    }

    public static void record(String pkg, Reason reason) {
        if (!enabled || pkg == null) return;
        last.remove(pkg);
        last.put(pkg, new Decision(reason));
        if (last.size() > 64) last.remove(last.keySet().iterator().next());
    }

    public static Decision get(String pkg) { return last.get(pkg); }
    public static java.util.Set<String> packages() { return new java.util.HashSet<>(last.keySet()); }
    public static void clear() { last.clear(); }
}
