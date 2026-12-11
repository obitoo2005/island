package dev.island.ui;

/**
 * A damped harmonic spring solved in closed form. The motion is exact for any frame interval, so a
 * 60, 90, 120 or 165 Hz display all trace the same curve. Retargeting keeps the current velocity,
 * which is what makes interrupted gestures feel continuous.
 */
public final class Spring {
    public float value;
    public float target;
    public float velocity;
    private final float precision;
    private double omega;
    private double zeta;

    public Spring(float initial, float precision) {
        value = initial;
        target = initial;
        this.precision = precision;
        configure(0.45f, 0.8f);
    }

    /** Uses SwiftUI's parameters: response is the period in seconds, damping 1 means no bounce. */
    public void configure(float response, float dampingFraction) {
        omega = 2.0 * Math.PI / Math.max(0.02f, response);
        zeta = Math.max(0.05f, dampingFraction);
    }

    /** Configures the spring from stiffness (k) and damping ratio (zeta), matching Compose spring(). */
    public void configureStiffness(float stiffness, float dampingRatio) {
        omega = Math.sqrt(Math.max(1.0f, stiffness));
        zeta = Math.max(0.05f, dampingRatio);
    }

    public void snap(float to) {
        value = to;
        target = to;
        velocity = 0f;
    }

    public boolean moving() {
        return value != target || velocity != 0f;
    }

    /** Advances by {@code dt} seconds. Returns true while the spring is still moving. */
    public boolean step(double dt) {
        if (!moving()) {
            return false;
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
