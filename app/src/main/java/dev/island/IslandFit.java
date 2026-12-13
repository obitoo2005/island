package dev.island;

/** Screen, cutout and status bar dimensions in density-independent units. */
public final class IslandFit {
    public final float height, top;
    public final boolean below;

    /** Outside the middle half, a lens shares its row with the clock or system icons.
     * Use the same clearance for every card so expanding never jumps between anchors. */
    public static boolean needsClearance(float screen, float width, float height, float centerFraction) {
        return width > Math.min(44f, screen * .14f) || height > 26f
                || centerFraction < .25f || centerFraction > .75f;
    }

    public IslandFit(float screen, float status, float holeWidth, float holeTop, float holeHeight,
                     float heightChange, float verticalShift) {
        this(screen, status, holeWidth, holeTop, holeHeight, heightChange, verticalShift, 0);
    }

    public IslandFit(float screen, float status, float holeWidth, float holeTop, float holeHeight,
                     float heightChange, float verticalShift, int preset) {
        this(screen, status, holeWidth, holeTop, holeHeight, heightChange, verticalShift, preset, .5f);
    }

    public IslandFit(float screen, float status, float holeWidth, float holeTop, float holeHeight,
                     float heightChange, float verticalShift, int preset, float centerFraction) {
        boolean camera = holeWidth > 0 && holeHeight > 0;
        below = camera && needsClearance(screen, holeWidth, holeHeight, centerFraction);
        // Screen is the short side in dp. Neither rotation nor a tall status inset should
        // enlarge the pill. Only the actual lens can raise the floor in Auto.
        float preferred = clamp(screen * .068f, 24f, 26f) + 2f * clamp(preset, -1f, 1f);
        if (camera && !below) preferred = Math.max(preferred, holeHeight + 2f);
        else if (!camera) preferred = Math.min(preferred, Math.max(24f, status - 4f));
        height = clamp(preferred + heightChange, 22f, 48f);
        float y;
        if (below) y = Math.max(status, holeTop + holeHeight + 2f);
        else if (camera) y = Math.max(0, holeTop + (holeHeight - height) / 2f);
        else y = clamp((status - height) / 2f, 2f, 8f);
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
