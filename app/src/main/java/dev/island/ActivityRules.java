package dev.island;


/** A disabled global activity or an excluded app always takes precedence. */
public final class ActivityRules {
    public static final String PREFIX = "rule:";
    public static final String TEXT = "recognition";
    public static final String[] KINDS = {"call", "media", "timer", "navigation", "trip", "progress",
            "activity", "calendar", "sports", "travel", "hotspot", "recording", "bluetooth", "voice", "stream", "steps", "update", "usb", TEXT};

    private ActivityRules() {}

    public static String key(String pkg, String kind) { return PREFIX + kind + ":" + pkg; }

    public static boolean defaultOn(String kind) {
        return switch (kind) {
            case "voice", "stream", "steps", "update", "usb" -> false;
            default -> true;
        };
    }

    public static boolean known(String kind) {
        for (String k : KINDS) if (k.equals(kind)) return true;
        return false;
    }

    public static boolean affectsCards(String key) {
        return "excluded".equals(key) || "mode".equals(key) || "previews".equals(key)
                || "quick_replies".equals(key) || key != null && (key.startsWith(AlertStyle.PREFIX)
                || key.startsWith("live_match:") || key.equals("live_progress") || key.equals("live_promoted") || key.equals("live_rules") || key.equals("live_travel") || key.startsWith(PREFIX) || key.startsWith("show_"));
    }
}
