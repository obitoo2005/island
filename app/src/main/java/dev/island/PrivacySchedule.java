package dev.island;

/** Minutes in local wall-clock time. The start is inclusive and the end exclusive. */
public final class PrivacySchedule {
    public static final String ENABLED = "schedule";
    public static final String START = "schedule_start";
    public static final String END = "schedule_end";
    public static final int NIGHT = 22 * 60;
    public static final int MORNING = 7 * 60;

    private PrivacySchedule() {}

    public static boolean active(int from, int until, int minute) {
        if (from == until) return false;
        return from < until ? minute >= from && minute < until : minute >= from || minute < until;
    }

    public static boolean affects(String key) {
        return key != null && (key.equals("privacy_mode") || key.equals("game_mode") || key.startsWith("schedule"));
    }
}
