package dev.island.events;

import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative English fallback for apps without structured progress. Never invent an ETA or %. */
final class Journey {
    static final long MAX_AGE = 2 * 60 * 60_000L;
    private static final Pattern END = Pattern.compile(
            "\\b(delivered|completed|cancel+ed|refunded|failed|trip ended|ride ended|dropped off|rate your|receipt)\\b");
    private static final Pattern ORDER = Pattern.compile(
            "\\b(order|food|parcel|package|shipment|delivery|courier|rider)\\b");
    private static final Pattern RIDE = Pattern.compile("\\b(ride|driver|cab|taxi|trip|pickup)\\b");
    private static final Pattern UNRELATED = Pattern.compile(
            "\\b(drivers? (?:update|installation|software|download|license)|(?:update|install|download) (?:your )?drivers?"
            + "|software|firmware|graphics|printer|package manager|tracking pixel|promo code|coupon|discount)\\b");
    private static final Pattern HERE = Pattern.compile(
            "\\b(?:driver|ride|taxi|cab|courier|rider|delivery) (?:is here|has arrived|arrived)\\b(?! in\\b)");
    private static final Pattern WAY = Pattern.compile(
            "\\b(on (its|the|his|her|their|your) way|en route|in transit|out for delivery|picked up)\\b");
    private static final Pattern NEAR = Pattern.compile(
            "\\b(arriving|arrives|arrived|approaching|nearby|almost here|is here|minutes? away|min away|at the pickup)\\b");
    private static final Pattern TIME = Pattern.compile(
            "(?i)\\b(?:\\d{1,3}(?:\\s*[-–]\\s*\\d{1,3})?\\s*(?:mins?|minutes?)|(?:[01]?\\d|2[0-3]):[0-5]\\d(?:\\s*[ap]\\.?m\\.?)?|(?:0?[1-9]|1[0-2])\\s*[ap]\\.?m)\\b");

    final String stage, estimate;
    private Journey(String stage, String estimate) {
        this.stage = stage;
        this.estimate = estimate;
    }

    static Journey read(String title, String body) {
        String text = (title + " " + body).toLowerCase(Locale.ROOT);
        if (END.matcher(text).find() || UNRELATED.matcher(text).find()) return null;
        String stage = null;
        if (ORDER.matcher(text).find()) {
            if (text.contains("ready for pickup") || text.contains("ready to collect")) stage = "Ready";
            else if (HERE.matcher(text).find() || text.contains("arrived")) stage = "Arrived";
            else if (NEAR.matcher(text).find()) stage = "Arriving";
            else if (WAY.matcher(text).find()) stage = "On the way";
            else if (text.contains("preparing") || text.contains("being prepared")
                    || text.contains("being packed")) stage = "Preparing";
            else if (text.contains("order confirmed") || text.contains("order accepted")) stage = "Confirmed";
        }
        if (stage == null && RIDE.matcher(text).find()) {
            if (text.contains("trip in progress") || text.contains("ride in progress")
                    || text.contains("on your trip")) stage = "In transit";
            else if (HERE.matcher(text).find()) stage = "Arrived";
            else if (text.contains("is here") && !text.contains("is here in ")) return null;
            else if (NEAR.matcher(text).find()) stage = "Arriving";
            else if (WAY.matcher(text).find() || text.contains("driver assigned")) stage = "On the way";
            else if (text.contains("finding a driver") || text.contains("looking for a driver")) stage = "Finding ride";
        }
        if (stage == null) return null;
        Matcher time = TIME.matcher(text);
        String eta = "";
        while (time.find()) {
            String before = text.substring(Math.max(0, time.start() - 26), time.start());
            String after = text.substring(time.end()).trim();
            if (before.matches(".*(eta|arrival|arriv(?:es|ing)|expected|delivery by|drop.off|pickup|away|in|by)[: ]*$")
                    || after.startsWith("away") || after.startsWith("remaining")) {
                eta = time.group().replaceAll("(?i)minutes?", "min");
                if (eta.endsWith("am") || eta.endsWith("pm")) eta = eta.toUpperCase(Locale.ROOT);
                break;
            }
        }
        return new Journey(stage, eta);
    }

    static int[] milestones(int max, int[] points, int[] lengths) {
        if (max <= 0) return new int[0];
        TreeSet<Integer> result = new TreeSet<>();
        long cursor = 0;
        for (int length : lengths) {
            if (length <= 0) continue;
            cursor += length;
            if (cursor >= max) break;
            result.add(Math.round(100f * cursor / max));
        }
        for (int point : points) {
            if (point > 0 && point < max) result.add(Math.round(100f * point / max));
        }
        result.remove(0);
        result.remove(100);
        // Dense overlapping markers are less useful than the app's unmodified progress.
        if (result.size() > 10) return new int[0];
        return result.stream().mapToInt(Integer::intValue).toArray();
    }
}
