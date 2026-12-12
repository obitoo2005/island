package dev.island.ui;

/** Coordinates in physical pixels. Clamp the drawing and touch windows to the same rectangle. */
final class PillBounds {
    static float center(float anchor, float width, float screen, float edge) {
        float min = width / 2 + edge;
        if (min * 2 >= screen) return screen / 2;
        return Math.max(min, Math.min(screen - min, anchor));
    }

    /** Place an edge icon in the nearest free space, including on a corner-camera phone.
     * If the preferred side is narrow, shift toward that edge before crossing the cutout. */
    static float iconStart(float preferred, float size, float left, float right, float holeLeft,
                           float holeRight, float gap, boolean start) {
        if (right - left < size) return Float.NaN;
        float x = Math.max(left, Math.min(preferred, right - size));
        if (holeRight <= holeLeft || x + size <= holeLeft - gap || x >= holeRight + gap) return x;
        float before = holeLeft - gap - size;
        float after = holeRight + gap;
        if (start && before >= left) return before;
        if (after + size <= right) return after;
        return before >= left ? before : Float.NaN;
    }

    /** No space on either side means show just the primary. Swipe still cycles activities. */
    static float bubble(float cx, float width, float diameter, float gap, float screen, float edge) {
        float dx = width / 2 + gap + diameter / 2;
        if (cx + dx + diameter / 2 <= screen - edge) return cx + dx;
        if (cx - dx - diameter / 2 >= edge) return cx - dx;
        return Float.NaN;
    }
}
