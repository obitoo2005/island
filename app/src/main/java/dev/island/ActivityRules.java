package dev.island;

import android.content.SharedPreferences;

/** A disabled global activity or an excluded app always takes precedence. */
public final class ActivityRules {
    public static final String PREFIX = "rule:";
    public static final String TEXT = "recognition";
    public static final String[] KINDS = {"call", "media", "timer", "navigation", "trip", "progress",
            "activity", "calendar", "sports", "travel", "hotspot", "recording", "bluetooth", TEXT};

    private ActivityRules() {}

    public static String key(String pkg, String kind) { return PREFIX + kind + ":" + pkg; }

    public static boolean enabled(SharedPreferences prefs, String pkg, String kind) {
        return prefs.getBoolean("show_" + kind, true)
                && (pkg == null || !IslandConfig.blocked(prefs, pkg) && prefs.getBoolean(key(pkg, kind), true));
    }

    public static boolean affectsCards(String key) {
        return "excluded".equals(key) || "mode".equals(key) || "previews".equals(key)
                || "quick_replies".equals(key) || key != null && (key.startsWith(AlertStyle.PREFIX)
                || key.startsWith(PREFIX) || key.startsWith("show_"));
    }
}
