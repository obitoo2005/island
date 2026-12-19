package dev.island;

/**
 * Named motion presets. Each one only writes the existing speed and bounce settings, plus the
 * reduce motion switch, so profiles and earlier releases keep reading the same keys.
 */
public final class MotionStyle {
    public static final String SPEED = "look_speed", BOUNCE = "look_bounce", REDUCE = "look_reduce";
    public static final int NATIVE = 0, FLUID = 1, ELASTIC = 2, MINIMAL = 3, REDUCED = 4, CUSTOM = 5;
    /** Speed (0 relaxed, 1 normal, 2 quick, 3 instant) and bounce (0 none to 3 lively). */
    private static final int[][] VALUES = {{1, 2}, {0, 1}, {1, 3}, {2, 0}, {1, 0}};

    private MotionStyle() {}

    public static int of(int speed, int bounce, boolean reduce) {
        if (reduce) return REDUCED;
        for (int style = NATIVE; style <= MINIMAL; style++) {
            if (VALUES[style][0] == speed && VALUES[style][1] == bounce) return style;
        }
        return CUSTOM;
    }

    public static int speed(int style) {
        return VALUES[style][0];
    }

    public static int bounce(int style) {
        return VALUES[style][1];
    }

    public static boolean reduce(int style) {
        return style == REDUCED;
    }

    /** Spring damping for a transition: presets lower the base value, Reduced removes overshoot. */
    public static float damping(int bounce, boolean reduce, float base) {
        if (reduce) return 1f;
        switch (bounce) {
            case 0: return 1f;
            case 1: return .92f;
            case 3: return .64f;
            default: return base;
        }
    }
}
