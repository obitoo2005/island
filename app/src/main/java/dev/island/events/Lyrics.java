package dev.island.events;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Lyrics for one track: time-synced lines from an LRC file, plain lines spread across the song
 * when only unsynced text exists, or a single instrumental marker. Local files never reach the
 * network; the Advanced build may also find them online when the person turns that on.
 */
public final class Lyrics {
    /** Larger files are not lyrics, so they are skipped rather than parsed. */
    public static final int MAX_BYTES = 256 * 1024;

    /** The most plain lines spread across a song; longer texts are cut rather than crowded. */
    static final int MAX_PLAIN_LINES = 200;

    private final long[] times;
    private final String[] lines;
    private final boolean synced;

    private Lyrics(long[] times, String[] lines, boolean synced) {
        this.times = times;
        this.lines = lines;
        this.synced = synced;
    }

    /** False for plain lyrics spread evenly across the song, which may run ahead or behind. */
    public boolean synced() {
        return synced;
    }

    /** One line shown from the start for a track marked instrumental. */
    public static Lyrics instrumental(String label) {
        return new Lyrics(new long[]{0L}, new String[]{label}, true);
    }

    /**
     * Plain, untimed lyrics spread evenly between 5% and 95% of the song. Returns null for empty
     * text or an unknown length, since lines cannot be placed without one.
     */
    public static Lyrics plain(String text, long durationMs) {
        if (text == null || durationMs <= 0) return null;
        List<String> kept = new ArrayList<>();
        for (String raw : text.split("\r\n|\r|\n")) {
            String line = clean(raw);
            if (!line.isEmpty()) kept.add(line);
            if (kept.size() == MAX_PLAIN_LINES) break;
        }
        if (kept.isEmpty()) return null;
        long start = durationMs / 20, span = durationMs * 9 / 10;
        long[] times = new long[kept.size()];
        for (int i = 0; i < times.length; i++) times[i] = start + span * i / times.length;
        return new Lyrics(times, kept.toArray(new String[0]), false);
    }

    public int size() {
        return times.length;
    }

    public long time(int index) {
        return times[index];
    }

    public String text(int index) {
        return lines[index];
    }

    /** The line showing at this playback position, or -1 before the first line. */
    public int lineAt(long position) {
        int low = 0, high = times.length - 1, found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (times[mid] <= position) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found;
    }

    /** Parses LRC text, or returns null when it holds no timed line. */
    public static Lyrics parse(String text) {
        if (text == null) return null;
        long offset = 0;
        List<long[]> order = new ArrayList<>();
        List<String> words = new ArrayList<>();
        for (String raw : text.split("\r\n|\r|\n")) {
            String line = raw.strip();
            if (line.startsWith("\ufeff")) line = line.substring(1);
            List<Long> stamps = new ArrayList<>();
            int at = 0;
            while (at < line.length() && line.charAt(at) == '[') {
                int close = line.indexOf(']', at);
                if (close < 0) break;
                String tag = line.substring(at + 1, close).strip();
                long stamp = stamp(tag);
                if (stamp >= 0) {
                    stamps.add(stamp);
                } else if (tag.toLowerCase(Locale.ROOT).startsWith("offset:")) {
                    try {
                        offset = Long.parseLong(tag.substring(7).strip().replace("+", ""));
                    } catch (NumberFormatException ignored) {
                        // A malformed offset is ignored, as players do.
                    }
                }
                at = close + 1;
            }
            if (stamps.isEmpty()) continue;
            String words1 = clean(line.substring(at));
            for (long stamp : stamps) {
                order.add(new long[]{stamp, words.size()});
                words.add(words1);
            }
        }
        if (order.isEmpty()) return null;
        // A stable sort keeps lines with the same time in file order.
        order.sort((a, b) -> Long.compare(a[0], b[0]));
        long[] times = new long[order.size()];
        String[] lines = new String[order.size()];
        for (int i = 0; i < times.length; i++) {
            // A positive offset shows lines earlier, as the LRC format defines it.
            times[i] = Math.max(0L, order.get(i)[0] - offset);
            lines[i] = words.get((int) order.get(i)[1]);
        }
        return new Lyrics(times, lines, true);
    }

    /** Reads [mm:ss], [mm:ss.x], [mm:ss.xx], [mm:ss.xxx] or [mm:ss:xx]; returns -1 for any other tag. */
    static long stamp(String tag) {
        int colon = tag.indexOf(':');
        if (colon <= 0 || colon > 3) return -1;
        String minutes = tag.substring(0, colon);
        String rest = tag.substring(colon + 1);
        if (!digits(minutes) || rest.length() < 2) return -1;
        String seconds = rest.substring(0, 2);
        if (!digits(seconds)) return -1;
        long ms = Long.parseLong(minutes) * 60_000L + Long.parseLong(seconds) * 1000L;
        if (Long.parseLong(seconds) > 59) return -1;
        if (rest.length() == 2) return ms;
        char separator = rest.charAt(2);
        String fraction = rest.substring(3);
        if ((separator != '.' && separator != ':') || fraction.isEmpty() || fraction.length() > 3 || !digits(fraction)) {
            return -1;
        }
        long value = Long.parseLong(fraction);
        return ms + (fraction.length() == 1 ? value * 100 : fraction.length() == 2 ? value * 10 : value);
    }

    /** Drops enhanced-LRC word timings such as <00:12.30> and collapses spaces. */
    static String clean(String words) {
        StringBuilder out = new StringBuilder(words.length());
        int i = 0;
        while (i < words.length()) {
            char c = words.charAt(i);
            if (c == '<') {
                int close = words.indexOf('>', i);
                if (close > i && stamp(words.substring(i + 1, close)) >= 0) {
                    i = close + 1;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString().replaceAll("\\s+", " ").strip();
    }

    private static boolean digits(String value) {
        if (value.isEmpty()) return false;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') return false;
        }
        return true;
    }

    /** Lower case letters and digits only, so "AC/DC - T.N.T." matches "acdc - tnt.lrc". */
    public static String key(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); ) {
            int code = value.codePointAt(i);
            if (Character.isLetterOrDigit(code)) out.appendCodePoint(Character.toLowerCase(code));
            i += Character.charCount(code);
        }
        return out.toString();
    }

    /**
     * Picks the file for a track from a folder's file names: "Artist - Title.lrc" first, then
     * "Title - Artist.lrc", then "Title.lrc". Returns its index, or -1.
     */
    public static int match(String title, String artist, List<String> names) {
        String t = key(title);
        if (t.isEmpty()) return -1;
        String a = key(artist);
        String[] wanted = a.isEmpty() ? new String[]{t} : new String[]{a + t, t + a, t};
        for (String want : wanted) {
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".lrc")) continue;
                if (key(name.substring(0, name.length() - 4)).equals(want)) return i;
            }
        }
        return -1;
    }

    /**
     * How well an online result fits the playing track: -1 when it does not (another title or
     * artist, a length more than three seconds away, or no lyrics at all), otherwise higher for
     * timed lyrics, then instrumental tracks, then plain text.
     */
    public static int fit(String title, String artist, long durationMs, String resultTrack, String resultArtist,
                          double resultSeconds, boolean instrumental, boolean timed, boolean plain) {
        if (key(title).isEmpty() || !key(resultTrack).equals(key(title))) return -1;
        String a = key(artist);
        if (!a.isEmpty() && !key(resultArtist).equals(a)) return -1;
        if (durationMs > 0 && resultSeconds > 0 && Math.abs(resultSeconds * 1000 - durationMs) > 3000) return -1;
        if (!instrumental && !timed && !plain) return -1;
        return (timed ? 4 : 0) + (instrumental ? 2 : 0) + (plain ? 1 : 0);
    }

    @Override public String toString() {
        return "Lyrics" + Arrays.toString(times);
    }
}
