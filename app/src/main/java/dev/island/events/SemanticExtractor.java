package dev.island.events;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts concise ETA, distance, percentage, or live-score tokens from notification strings so
 * ongoing Live Activities on Android 12–15 surface rich compact indicators alongside progress bars.
 */
public final class SemanticExtractor {
    private static final Pattern ETA_MIN = Pattern.compile("\\b(\\d{1,3})\\s*(?:minutes?|mins?|m)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ETA_HOUR_MIN = Pattern.compile("\\b(\\d{1,2})\\s*h\\s*(\\d{1,2})\\s*m\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DISTANCE = Pattern.compile("\\b(\\d+(?:\\.\\d+)?)\\s*(km|mi|m|ft|yd)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PERCENT = Pattern.compile("\\b(\\d{1,3})\\s*%");
    private static final Pattern SCORE = Pattern.compile("\\b(\\d{1,3}\\s*[-:]\\s*\\d{1,3})\\b");

    private SemanticExtractor() {}

    /**
     * Returns a compact trailing chip (e.g., "4 min", "1h 12m", "0.4 mi", "68%") or empty string.
     */
    public static String extractBadge(String title, String text, String subText) {
        String combined = join(title, text, subText);
        if (combined.isEmpty()) {
            return "";
        }
        Matcher hm = ETA_HOUR_MIN.matcher(combined);
        if (hm.find()) {
            return hm.group(1) + "h " + hm.group(2) + "m";
        }
        Matcher min = ETA_MIN.matcher(combined);
        if (min.find()) {
            return min.group(1) + " min";
        }
        Matcher pct = PERCENT.matcher(combined);
        if (pct.find()) {
            int p = parseInt(pct.group(1), -1);
            if (p >= 0 && p <= 100) {
                return p + "%";
            }
        }
        Matcher dist = DISTANCE.matcher(combined);
        if (dist.find()) {
            return dist.group(1) + " " + dist.group(2).toLowerCase(Locale.ROOT);
        }
        Matcher score = SCORE.matcher(combined);
        if (score.find()) {
            return score.group(1).replace(" ", "");
        }
        return "";
    }

    /** Extracts a 0..100 percentage from notification text when no explicit progress extra exists. */
    public static int extractPercent(String title, String text, String subText) {
        String combined = join(title, text, subText);
        if (combined.isEmpty()) {
            return -1;
        }
        Matcher pct = PERCENT.matcher(combined);
        if (pct.find()) {
            int val = parseInt(pct.group(1), -1);
            if (val >= 0 && val <= 100) {
                return val;
            }
        }
        return -1;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String join(String a, String b, String c) {
        StringBuilder sb = new StringBuilder();
        if (a != null && !a.isEmpty()) sb.append(a);
        if (b != null && !b.isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(b);
        }
        if (c != null && !c.isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(c);
        }
        return sb.toString();
    }
}
