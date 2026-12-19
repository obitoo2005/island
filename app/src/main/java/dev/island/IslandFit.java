package dev.island;

/** Screen, cutout and status bar dimensions in density-independent units. */
public final class IslandFit {
    /** Camera alignment: follow the cutout heuristics, sit beside the lens, or clear the status bar. */
    public static final int CAMERA_AUTO = 0, CAMERA_BESIDE = 1, CAMERA_BELOW = 2;
    /** Furthest a manual offset may move the pill down from Auto, in dp. */
    public static final float MAX_DOWN = 160f;

    public final float height, top;
    /** Where Auto places the top edge before any manual vertical offset, in dp. */
    public final float autoTop;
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
        this(screen, status, holeWidth, holeTop, holeHeight, heightChange, verticalShift, preset,
                centerFraction, CAMERA_AUTO);
    }

    /**
     * Auto keeps the 7.0.2 and 7.0.3 geometry exactly. {@link #CAMERA_BESIDE} overrides the
     * clearance heuristic for displays that report an oversized or off-centre cutout, and
     * {@link #CAMERA_BELOW} always clears the status bar. The manual vertical shift can reach
     * the top edge of the display in every mode.
     */
    public IslandFit(float screen, float status, float holeWidth, float holeTop, float holeHeight,
                     float heightChange, float verticalShift, int preset, float centerFraction,
                     int cameraMode) {
        boolean camera = holeWidth > 0 && holeHeight > 0;
        boolean clearance = camera && needsClearance(screen, holeWidth, holeHeight, centerFraction);
        below = cameraMode == CAMERA_BELOW || cameraMode != CAMERA_BESIDE && clearance;
        // Screen is the short side in dp. Neither rotation nor a tall status inset should
        // enlarge the pill. Only the actual lens can raise the floor in Auto.
        float preferred = clamp(screen * .068f, 24f, 26f) + 2f * clamp(preset, -1f, 1f);
        if (camera && !below) {
            // A forced alignment may face a cutout that covers the whole status bar. Wrap a
            // real lens, but never grow taller than a generous pill because of a reported margin.
            preferred = Math.max(preferred, clearance ? Math.min(holeHeight + 2f, 32f) : holeHeight + 2f);
        } else if (!camera && !below) {
            preferred = Math.min(preferred, Math.max(24f, status - 4f));
        }
        height = clamp(preferred + heightChange, 22f, 48f);
        float y;
        if (below) y = Math.max(status, camera ? holeTop + holeHeight + 2f : 0f);
        else if (camera) y = Math.max(0, holeTop + (holeHeight - height) / 2f);
        else y = clamp((status - height) / 2f, 2f, 8f);
        autoTop = y;
        top = Math.max(0f, y + clamp(verticalShift, -y, MAX_DOWN));
    }

    /** The highest manual shift still reaches the display edge; lower values add nothing. */
    public float minimumShift() {
        return -autoTop;
    }

    /** How far the pill's centre may move sideways and still leave a reachable pill on screen. */
    public static float horizontalLimit(float screen) {
        return Math.max(48f, screen / 2f - 16f);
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
