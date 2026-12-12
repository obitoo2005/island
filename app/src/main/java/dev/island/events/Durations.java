package dev.island.events;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses elapsed-time labels without interpreting a wall-clock alarm as a countdown. */
final class Durations {
    private static final Pattern UNITS = Pattern.compile(
            "(?<![0-9.,])([0-9]{1,6}(?:\\.[0-9]{1,3})?)\\s*"
            + "(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)(?=\\b|[0-9])");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<![0-9:])(?:([0-9]{1,3}):)?([0-9]{1,3}):([0-5][0-9])(?![0-9:])(?!\\s*[ap]\\.?m)");
    private static final Pattern ALARM = Pattern.compile("\\b(alarm|wake|snooze)");
    private static final Pattern PAUSED = Pattern.compile("\\b(paused|pause|stopped)\\b", Pattern.CASE_INSENSITIVE);

    private Durations() {}

    static boolean paused(String label) {
        return label != null && PAUSED.matcher(label).find();
    }

    /** Text and relative times describe the original post, even when a ranking update re-reads it. */
    static long deadline(long elapsed, long wall, long posted, long duration) {
        long age = posted > 0 && posted <= wall ? wall - posted : 0;
        // Keep the original deadline even after expiry. The view clamps the display at zero.
        return Math.max(0L, elapsed + duration - age);
    }

    /** Milliseconds remaining, or -1 when the text holds no running duration. */
    static long parse(String text) {
        if (text == null || text.isEmpty() || paused(text)) return -1L;
        StringBuilder normal = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int digit = Character.digit(c, 10);
            normal.append(digit >= 0 ? (char) ('0' + digit) : Character.isSpaceChar(c) ? ' ' : c);
        }
        String value = normal.toString().toLowerCase(Locale.ROOT);
        Matcher units = UNITS.matcher(value);
        int seen = 0;
        long total = 0;
        while (units.find()) {
            char unit = units.group(2).charAt(0);
            int bit = unit == 'h' ? 4 : unit == 'm' ? 2 : 1;
            // Timer apps may duplicate the same duration in the title and body.
            if ((seen & bit) != 0) continue;
            seen |= bit;
            long multiplier = unit == 'h' ? 3600000L : unit == 'm' ? 60000L : 1000L;
            total += Math.round(Double.parseDouble(units.group(1)) * multiplier);
        }
        if (seen != 0) return total;
        Matcher clock = CLOCK.matcher(value);
        if (ALARM.matcher(value).find() || !clock.find()) return -1L;
        long hours = clock.group(1) == null ? 0 : Long.parseLong(clock.group(1));
        long minutes = Long.parseLong(clock.group(2));
        if (clock.group(1) != null && minutes >= 60) return -1L;
        return (hours * 3600L + minutes * 60L + Long.parseLong(clock.group(3))) * 1000L;
    }
}
