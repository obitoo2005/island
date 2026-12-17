package dev.island.ui;

import java.util.ArrayList;
import java.util.List;

/** Time-synced lyrics for one track, parsed from the common LRC format. Immutable. */
public final class LyricLines {
    private final long[] times;
    private final String[] lines;

    private LyricLines(long[] times, String[] lines) {
        this.times = times;
        this.lines = lines;
    }

    /** Parses lines such as {@code [01:23.45] Some words}. Returns null when nothing is timed. */
    public static LyricLines parse(String lrc) {
        if (lrc == null || lrc.isEmpty()) {
            return null;
        }
        List<long[]> stamps = new ArrayList<>();
        List<String> words = new ArrayList<>();
        for (String raw : lrc.split("\\n")) {
            String line = raw.trim();
            List<Long> at = new ArrayList<>(2);
            // A line can carry several time tags when the same words repeat.
            while (line.startsWith("[")) {
                int close = line.indexOf(']');
                if (close < 0) {
                    break;
                }
                long time = stamp(line.substring(1, close));
                if (time < 0) {
                    break;
                }
                at.add(time);
                line = line.substring(close + 1).trim();
            }
            for (long time : at) {
                stamps.add(new long[] {time, words.size()});
                words.add(line);
            }
        }
        if (stamps.isEmpty()) {
            return null;
        }
        stamps.sort((a, b) -> Long.compare(a[0], b[0]));
        long[] times = new long[stamps.size()];
        String[] lines = new String[stamps.size()];
        for (int i = 0; i < times.length; i++) {
            times[i] = stamps.get(i)[0];
            lines[i] = words.get((int) stamps.get(i)[1]);
        }
        return new LyricLines(times, lines);
    }

    private static long stamp(String tag) {
        int colon = tag.indexOf(':');
        if (colon <= 0) {
            return -1;
        }
        try {
            long minutes = Long.parseLong(tag.substring(0, colon));
            double seconds = Double.parseDouble(tag.substring(colon + 1));
            return minutes * 60_000L + Math.round(seconds * 1000.0);
        } catch (NumberFormatException notTime) {
            return -1;
        }
    }

    /** The line being sung at {@code positionMs}, or an empty string between lines. */
    public String at(long positionMs) {
        int low = 0;
        int high = times.length - 1;
        int found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (times[mid] <= positionMs) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found < 0 ? "" : lines[found];
    }
}
