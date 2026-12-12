package dev.island.ui;

/** Extrapolate only a valid position, from a known update time and a finite playback rate. */
final class PlaybackTimeline {
    static long position(long start, long updated, long now, float rate, long duration) {
        if (start < 0) return 0;
        long position = start;
        if (updated > 0 && now > updated && rate != 0 && Float.isFinite(rate)) {
            position = (long) (start + (now - updated) * (double) rate);
        }
        if (duration > 0) position = Math.min(duration, position);
        return Math.max(0, position);
    }
}
