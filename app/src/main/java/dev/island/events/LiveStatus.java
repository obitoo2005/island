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
    private static final Pattern STEPS = Pattern.compile("\\b([0-9]{1,3}(?:,[0-9]{3})?|[0-9]{4,6}) steps(?: today)?\\b");
    private static final Pattern LEFT = Pattern.compile("\\bturn (?:slightly |sharp )?left\\b|بائیں مڑیں");
    private static final Pattern RIGHT = Pattern.compile("\\bturn (?:slightly |sharp )?right\\b|دائیں مڑیں");

    static int turn(String text) {
        String instruction = text.toLowerCase(Locale.ROOT);
        boolean left = LEFT.matcher(instruction).find();
        boolean right = RIGHT.matcher(instruction).find();
        return left == right ? 0 : left ? -1 : 1;
    }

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

    /** Only ongoing notices from a supported source may enter these optional categories. */
    static LiveStatus supported(String pkg, String title, String body, boolean ongoing) {
        if (!ongoing || pkg == null) return null;
        String text = (title + " " + body).toLowerCase(Locale.ROOT);
        if (END.matcher(text).find()) return null;
        if ("com.discord".equals(pkg) && (text.contains("voice connected") || text.contains("connected to voice")))
            return new LiveStatus("voice", "", 0, 0);
        if (("tv.twitch.android.app".equals(pkg) || "com.google.android.youtube".equals(pkg))
                && (text.contains("you are live") || text.contains("live stream in progress")))
            return new LiveStatus("stream", "", 0, 0);
        if ("com.sec.android.app.shealth".equals(pkg) || "com.google.android.apps.fitness".equals(pkg)) {
            Matcher steps = STEPS.matcher(text);
            if (steps.find()) return new LiveStatus("steps", steps.group(1), 0, 0);
        }
        return null;
    }

    static LiveStatus read(String title, String body, boolean ongoing, boolean trustedSystem, boolean calendar,
                           long when, long posted, long now) {
        String text = (title + " " + body).toLowerCase(Locale.ROOT);
        if (END.matcher(text).find()) return null;
        long since = posted > 0 && posted <= now ? posted : now;
        if (ongoing && trustedSystem) {
            if (text.contains("system update") && (text.contains("installing") || text.contains("downloading")))
                return new LiveStatus("update", "", 0, 0);
            if (text.contains("usb file transfer") || text.contains("usb accessory connected"))
                return new LiveStatus("usb", "", 0, 0);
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
