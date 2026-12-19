package dev.island.ui;

/** Keep both sensor flags so calls can show them together. */
final class PrivacyDot {
    static final int NONE = 0, MIC = 1, CAMERA = 2;

    static int choose(boolean recording, boolean cellularCall, boolean muted, boolean camera) {
        return (camera ? CAMERA : NONE) | ((recording || cellularCall) && !muted ? MIC : NONE);
    }

    static float timerAnchor(float timerLeft, float radius, float density) {
        return timerLeft - 5f * density - radius;
    }

    // Move across the clear strip above the caller name. The spring can reverse at any point.
    static float travelY(float compact, float expanded, float t, float clearance) {
        float lift = 4f * t * (1f - t);
        return (compact + (expanded - compact) * t) * (1f - lift) + clearance * lift;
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
