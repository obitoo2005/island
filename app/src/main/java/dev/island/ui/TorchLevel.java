package dev.island.ui;

/**
 * Pure math for the flashlight strength slider. Android exposes torch brightness as an integer
 * range of 1..{@code FLASH_INFO_STRENGTH_MAXIMUM_LEVEL}; these helpers keep rendering, hit-testing,
 * and CameraManager calls on the same scale and are unit tested on the JVM.
 */
public final class TorchLevel {
    private TorchLevel() {}

    public static int clamp(int level, int maxLevel) {
        if (maxLevel <= 1) {
            return 1;
        }
        return Math.max(1, Math.min(maxLevel, level));
    }

    /** 0..1 fill fraction for a level, used by the expanded slider. */
    public static float fraction(int level, int maxLevel) {
        if (maxLevel <= 1) {
            return 1f;
        }
        return clamp(level, maxLevel) / (float) maxLevel;
    }

    /** Converts a 0..1 drag fraction into a valid 1-based torch level. */
    public static int levelAt(float fraction, int maxLevel) {
        if (maxLevel <= 1) {
            return 1;
        }
        float clamped = Math.max(0f, Math.min(1f, fraction));
        return Math.max(1, Math.min(maxLevel, Math.round(clamped * maxLevel)));
    }
}
