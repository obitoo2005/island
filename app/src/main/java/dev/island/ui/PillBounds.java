package dev.island.ui;

/** Coordinates in physical pixels. Clamp the drawing and touch windows to the same rectangle. */
final class PillBounds {
    static float center(float anchor, float width, float screen, float edge) {
        float min = width / 2 + edge;
        if (min * 2 >= screen) return screen / 2;
        return Math.max(min, Math.min(screen - min, anchor));
    }

    /** No space on either side means show just the primary. Swipe still cycles activities. */
    static float bubble(float cx, float width, float diameter, float gap, float screen, float edge) {
        float dx = width / 2 + gap + diameter / 2;
        if (cx + dx + diameter / 2 <= screen - edge) return cx + dx;
        if (cx - dx - diameter / 2 >= edge) return cx - dx;
        return Float.NaN;
    }
}
