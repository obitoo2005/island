package dev.island.events;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads remaining time from timer notification text such as "3 minutes 16 seconds" or "03:16". */
public final class Durations {
    private static final Pattern HOURS = Pattern.compile("(\\d{1,3})\\s*(?:hours?|hrs?|h)\\b");
    private static final Pattern MINUTES = Pattern.compile("(\\d{1,3})\\s*(?:minutes?|mins?|m)\\b");
    private static final Pattern SECONDS = Pattern.compile("(\\d{1,3})\\s*(?:seconds?|secs?|s)\\b");
    private static final Pattern CLOCK =
            Pattern.compile("(?<![\\d:])(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?![\\d:])(?!\\s*[ap]\\.?m)");
    /** An alarm's "7:00" is a time of day, not a countdown. */
    private static final Pattern ALARM = Pattern.compile("\\b(alarm|wake|snooze)");
    private static final Pattern PAUSED = Pattern.compile("\\b(paused|pause|stopped)\\b");

    private Durations() {}

    /** Milliseconds remaining, or -1 when the text holds no running duration. */
    public static long parse(String text) {
        if (text == null || text.isEmpty()) {
            return -1L;
        }
        String value = text.toLowerCase(Locale.ROOT);
        if (PAUSED.matcher(value).find()) {
            return -1L;
        }
        long hours = first(HOURS, value);
        long minutes = first(MINUTES, value);
        long seconds = first(SECONDS, value);
        if (hours >= 0 || minutes >= 0 || seconds >= 0) {
            return (Math.max(0, hours) * 3600L + Math.max(0, minutes) * 60L + Math.max(0, seconds)) * 1000L;
        }
        Matcher clock = CLOCK.matcher(value);
        if (!ALARM.matcher(value).find() && clock.find()) {
            long h = clock.group(1) == null ? 0 : Long.parseLong(clock.group(1));
            return (h * 3600L + Long.parseLong(clock.group(2)) * 60L + Long.parseLong(clock.group(3))) * 1000L;
        }
        return -1L;
    }

    private static long first(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : -1L;
    }
}
