package dev.island.ui;

/**
 * A damped harmonic spring solved in closed form. The motion is exact for any frame interval, so a
 * 60, 90, 120 or 165 Hz display all trace the same curve. Retargeting keeps the current velocity,
 * which is what makes interrupted gestures feel continuous.
 */
final class Spring {
    float value;
    float target;
    float velocity;
    private final float precision;
    private double omega;
    private double zeta;
    /** When above zero, the value follows a timed cubic Bézier ease instead of a spring. */
    private double tweenSeconds;
    private float x1, y1, x2, y2;
    private float from;
    private float lastTarget = Float.NaN;
    private double elapsed;

    Spring(float initial, float precision) {
        value = initial;
        target = initial;
        this.precision = precision;
        configure(0.45f, 0.8f);
    }

    /** Uses SwiftUI's parameters: response is the period in seconds, damping 1 means no bounce. */
    void configure(float response, float dampingFraction) {
        omega = 2.0 * Math.PI / Math.max(0.02f, response);
        zeta = Math.max(0.05f, dampingFraction);
        tweenSeconds = 0;
    }

    /** Moves to each new target over {@code seconds}, eased by the cubic Bézier (x1, y1, x2, y2). */
    void tween(float seconds, float x1, float y1, float x2, float y2) {
        tweenSeconds = Math.max(0.01f, seconds);
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
        from = value;
        lastTarget = Float.NaN;
        elapsed = 0;
    }

    private static float bezier(float t, float a, float b) {
        float u = 1f - t;
        return 3f * u * u * t * a + 3f * u * t * t * b + t * t * t;
    }

    /** The eased progress at linear progress {@code p}, as CSS and Compose cubic Béziers define it. */
    private float ease(float p) {
        if (p <= 0f) return 0f;
        if (p >= 1f) return 1f;
        float t = p;
        for (int i = 0; i < 8; i++) {
            float x = bezier(t, x1, x2) - p;
            float u = 1f - t;
            float slope = 3f * u * u * x1 + 6f * u * t * (x2 - x1) + 3f * t * t * (1f - x2);
            if (Math.abs(x) < 1e-5f || slope == 0f) break;
            t = Math.max(0f, Math.min(1f, t - x / slope));
        }
        return bezier(t, y1, y2);
    }

    void snap(float to) {
        value = to;
        target = to;
        velocity = 0f;
        lastTarget = to;
        elapsed = 0;
    }

    boolean moving() {
        return value != target || velocity != 0f;
    }

    /** Advances by {@code dt} seconds. Returns true while the spring is still moving. */
    boolean step(double dt) {
        if (!moving()) {
            return false;
        }
        if (tweenSeconds > 0) {
            if (target != lastTarget) {
                from = value;
                lastTarget = target;
                elapsed = 0;
            }
            elapsed += dt;
            float p = (float) Math.min(1.0, elapsed / tweenSeconds);
            if (p >= 1f) {
                snap(target);
                return false;
            }
            float before = value;
            value = from + (target - from) * ease(p);
            velocity = dt > 0 ? (float) ((value - before) / dt) : 0f;
            if (velocity == 0f) {
                velocity = Float.MIN_VALUE;
            }
            return true;
        }
        double x0 = value - target;
        double v0 = velocity;
        double x;
        double v;
        if (zeta < 1.0) {
            double decay = zeta * omega;
            double wd = omega * Math.sqrt(1.0 - zeta * zeta);
            double b = (v0 + decay * x0) / wd;
            double e = Math.exp(-decay * dt);
            double cos = Math.cos(wd * dt);
            double sin = Math.sin(wd * dt);
            x = e * (x0 * cos + b * sin);
            v = e * ((b * wd - decay * x0) * cos - (x0 * wd + decay * b) * sin);
        } else if (zeta == 1.0) {
            double b = v0 + omega * x0;
            double e = Math.exp(-omega * dt);
            x = e * (x0 + b * dt);
            v = e * (b - omega * (x0 + b * dt));
        } else {
            double root = omega * Math.sqrt(zeta * zeta - 1.0);
            double r1 = -zeta * omega + root;
            double r2 = -zeta * omega - root;
            double c2 = (v0 - r1 * x0) / (r2 - r1);
            double c1 = x0 - c2;
            double e1 = Math.exp(r1 * dt);
            double e2 = Math.exp(r2 * dt);
            x = c1 * e1 + c2 * e2;
            v = c1 * r1 * e1 + c2 * r2 * e2;
        }
        if (Math.abs(x) < precision && Math.abs(v) < precision * 12.0) {
            snap(target);
            return false;
        }
        value = (float) (target + x);
        velocity = (float) v;
        return true;
    }
}
