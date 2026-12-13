package dev.island.events;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Optional English notification recognizers. No polling, location or calendar access. */
final class LiveStatus {
    private static final Pattern END = Pattern.compile(
            "\\b(cancel+ed|expired|ended|final score|full[ -]?time|landed|disconnected|turned off|stopped|saved)\\b");
    private static final Pattern TRANSPORT = Pattern.compile("\\b(flight|train|railway|boarding pass)\\b");
    private static final Pattern TRANSIT = Pattern.compile(
            "\\b(gate|platform|boarding|now departing|depart(?:ure|s|ing)?|delayed|arriv(?:al|es|ing)|check[ -]?in)\\b");
    private static final Pattern SCORE = Pattern.compile("\\b\\d{1,3}\\s*[-–:]\\s*\\d{1,3}\\b|\\b\\d{1,3}/\\d{1,2}\\b");
    private static final Pattern SPORT = Pattern.compile(
            "\\b(live score|live match|kick[ -]?off|half[ -]?time|quarter|innings?|overs?|wickets?|goals?|nba|nfl|mlb|nhl|cricket|football|soccer)\\b");
    private static final Pattern RECORD = Pattern.compile(
            "\\b(recording (?:your |the )?screen|screen (?:recording|recorder)(?: in progress| is running| active)?)\\b");
    private static final Pattern HOTSPOT = Pattern.compile("\\b(hotspot|wi-fi tethering|wifi tethering|mobile tethering)\\b");
    private static final Pattern ACCESSORY = Pattern.compile(
            "\\b(bluetooth|earbuds?|headphones?|headset|earphones?|buds|airpods)\\b");
    private static final Pattern BATTERY = Pattern.compile("(?<![\\d.])(100|[1-9]?\\d)\\s*%");
    private static final Pattern STARTS = Pattern.compile("\\b(?:starts?|begins?|starting) in (\\d{1,3}) (min(?:ute)?s?|hours?|hrs?)\\b");
    private static final long HOUR = 3_600_000L;

    final String kind;
    final String compact;
    final long deadline, expires;

    private LiveStatus(String kind, String compact, long deadline, long expires) {
        this.kind = kind;
        this.compact = compact;
        this.deadline = deadline;
        this.expires = expires;
    }

    static LiveStatus read(String title, String body, boolean ongoing, boolean trustedSystem, boolean calendar,
                           long when, long posted, long now) {
        String text = (title + " " + body).toLowerCase(Locale.ROOT);
        if (END.matcher(text).find()) return null;
        long since = posted > 0 && posted <= now ? posted : now;
        if (ongoing && trustedSystem) {
            if (RECORD.matcher(text).find()) return new LiveStatus("recording", "", 0, 0);
            if (HOTSPOT.matcher(text).find()) return new LiveStatus("hotspot", "", 0, 0);
        }
        if (ACCESSORY.matcher(text).find() && text.contains("battery")) {
            Matcher battery = BATTERY.matcher(text);
            if (battery.find() && (ongoing || now - since < 60_000)) {
                return new LiveStatus("bluetooth", battery.group(1) + "%", 0, ongoing ? 0 : since + 60_000);
            }
        }
        if (TRANSPORT.matcher(text).find() && TRANSIT.matcher(text).find()) {
            return ongoing || now - since < 3 * HOUR
                    ? new LiveStatus("travel", "", 0, ongoing ? 0 : since + 3 * HOUR) : null;
        }
        if (SPORT.matcher(text).find()) {
            Matcher score = SCORE.matcher(text);
            if (score.find() && (ongoing || now - since < HOUR)) {
                return new LiveStatus("sports", score.group(), 0, ongoing ? 0 : since + HOUR);
            }
        }
        if (calendar) {
            long start = when;
            Matcher starts = STARTS.matcher(text);
            if (start <= since && starts.find()) {
                long minutes = Long.parseLong(starts.group(1)) * (starts.group(2).startsWith("h") ? 60 : 1);
                start = since + minutes * 60_000L;
            }
            if (start > now && start <= now + 12 * HOUR) {
                return new LiveStatus("calendar", "", start, start);
            }
        }
        return null;
    }
}
