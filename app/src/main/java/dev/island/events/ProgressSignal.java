package dev.island.events;

import java.util.Locale;
import java.util.regex.Pattern;

/** Text describes state, never a numerical estimate. Structured progress is authoritative. */
final class ProgressSignal {
    private static final Pattern WORK =
            Pattern.compile(
                    "\\b(download(?:ing|s)?|upload(?:ing|s)?|transfer(?:ring|s)?|install(?:ation|ing)?|updat(?:e|ing)|sync(?:ing|hroni[sz]ing)?|export(?:ing)?|render(?:ing)?|splitting|extracting|unpacking|compressing|zipping|backup|backing"
                        + " up|restor(?:e|ing)|workout|training session|countdown)\\b");
    private static final Pattern TRAVEL =
            Pattern.compile(
                    "\\b(bus|train|flight|tram|metro|driver|ride|taxi|parking|delivery|parcel|courier|order|boarding|journey)\\b");
    private static final Pattern STAGE =
            Pattern.compile(
                    "\\b(arriv(?:es|ing|al|ed)|approaching|boarding|gate|platform|delay(?:ed)?|depart(?:s|ing|ure)?|out"
                        + " for delivery|delivered|in transit|preparing|on the way|pickup|picked"
                        + " up|expires|remaining|eta)\\b");
    private static final Pattern STATE =
            Pattern.compile(
                    "\\b(failed|failure|error|cancelled|canceled|paused|waiting|completed|complete|finished|succeeded)\\b");

    static boolean travel(String value) {
        String s = value.toLowerCase(Locale.ROOT);
        return TRAVEL.matcher(s).find() && STAGE.matcher(s).find();
    }

    static boolean work(String value) {
        return WORK.matcher(value.toLowerCase(Locale.ROOT)).find();
    }

    static String state(String value) {
        var match = STATE.matcher(value.toLowerCase(Locale.ROOT));
        if (!match.find()) return "";
        return switch (match.group()) {
            case "failure", "failed", "error" -> "Failed";
            case "canceled", "cancelled" -> "Cancelled";
            case "paused" -> "Paused";
            case "waiting" -> "Waiting";
            default -> "Complete";
        };
    }

    static int percent(int value, int max, boolean indefinite) {
        return indefinite || value < 0 || max <= 0 ? -1 : (int) Math.min(100, 100L * value / max);
    }

    static boolean matches(String wanted, String actual) {
        return wanted.isEmpty() || wanted.equalsIgnoreCase(actual);
    }

    static boolean test(
            String category,
            String channel,
            String words,
            int persistent,
            int progress,
            String actualCategory,
            String actualChannel,
            String actualText,
            boolean ongoing,
            boolean hasProgress) {
        if (!matches(category, actualCategory)
                || !matches(channel, actualChannel)
                || persistent != 0 && (persistent == 1) != ongoing
                || progress != 0 && (progress == 1) != hasProgress) return false;
        String lower = actualText.toLowerCase(Locale.ROOT);
        for (String term : words.toLowerCase(Locale.ROOT).split(","))
            if (!lower.contains(term.trim())) return false;
        return true;
    }
}
