package dev.island;

/** Screen, cutout and status bar dimensions in density-independent units. */
public final class IslandFit {
    public final float height, top;
    public final boolean below;

    /** A broad notch or implausibly tall exclusion must not stretch the whole island. */
    public static boolean needsClearance(float screen, float width, float height) {
        return width > Math.min(72f, screen * .20f) || height > 36f;
    }

    public IslandFit(float screen, float status, float holeWidth, float holeTop, float holeHeight,
                     float heightChange, float verticalShift) {
        boolean camera = holeWidth > 0 && holeHeight > 0;
        below = camera && needsClearance(screen, holeWidth, holeHeight);
        float preferred = clamp(screen * .076f, 26f, 31f);
        if (camera && !below) preferred = Math.max(preferred, Math.min(36f, holeHeight + 4f));
        else if (!camera) preferred = Math.max(26f, Math.min(preferred, status - 4f));
        height = clamp(preferred + heightChange, 24f, 54f);
        float y;
        if (below) y = Math.min(80f, holeTop + holeHeight) + 2f;
        else if (camera) y = Math.max(Math.min(2f, holeTop), holeTop + (holeHeight - height) / 2f);
        else y = clamp((status - height) / 2f, 3f, 10f);
        top = Math.max(0f, y + verticalShift);
    }

    public static int percent(int value) {
        return Math.min(100, Math.max(1, value));
    }

    /** Place the automatic position at the midpoint even for asymmetric legacy ranges. */
    public static float offset(int value, int min, int max) {
        int p = percent(value);
        return p <= 50 ? min * ((50 - p) / 49f) : max * ((p - 50) / 50f);
    }

    public static int position(int delta, int min, int max) {
        return percent(Math.round(50 + (delta < 0 ? -49f * delta / min : 50f * delta / max)));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
