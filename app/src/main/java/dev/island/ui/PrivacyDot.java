package dev.island.ui;

/** The pill carries only one indicator. Camera takes priority while both sensors are busy. */
final class PrivacyDot {
    static final int NONE = 0, MIC = 1, CAMERA = 2;

    static int choose(boolean recording, boolean cellularCall, boolean muted, boolean camera) {
        if (camera) return CAMERA;
        return (recording || cellularCall) && !muted ? MIC : NONE;
    }

    /** Stay in the safe band, beside the physical hole even with a manually shifted pill. */
    static float position(float left, float right, float holeLeft, float holeRight, float clearance) {
        if (right < left) return Float.NaN;
        float mid = (left + right) / 2f;
        if (holeRight <= holeLeft || holeRight + clearance < left || holeLeft - clearance > right) {
            return mid;
        }
        float after = holeRight + clearance;
        float before = holeLeft - clearance;
        if (after <= right) return after;
        if (before >= left) return before;
        return Float.NaN;
    }
}
