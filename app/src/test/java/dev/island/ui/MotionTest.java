package dev.island.ui;

import dev.island.MotionStyle;

/** Motion presets map onto the saved speed and bounce values and keep their promises. */
public final class MotionTest {
    public static void main(String[] args) {
        // Default preferences (speed 1, bounce 2) are the Native style that earlier releases used.
        assert MotionStyle.of(1, 2, false) == MotionStyle.NATIVE;
        for (int style = MotionStyle.NATIVE; style < MotionStyle.CUSTOM; style++) {
            assert MotionStyle.of(MotionStyle.speed(style), MotionStyle.bounce(style), MotionStyle.reduce(style)) == style
                    : "Preset does not round-trip " + style;
        }
        assert MotionStyle.of(3, 3, false) == MotionStyle.CUSTOM;
        assert MotionStyle.of(2, 3, true) == MotionStyle.REDUCED;
        // Native keeps each transition's own damping; no preset changes it unasked.
        assert MotionStyle.damping(2, false, .72f) == .72f;
        float[] overshoot = new float[4];
        for (int bounce = 0; bounce <= 3; bounce++) overshoot[bounce] = peak(MotionStyle.damping(bounce, false, .72f));
        assert overshoot[0] == 0f && overshoot[1] < overshoot[2] && overshoot[2] < overshoot[3]
                : "Bounce levels must increase overshoot";
        for (int bounce = 0; bounce <= 3; bounce++) {
            assert peak(MotionStyle.damping(bounce, true, .6f)) == 0f : "Reduced motion overshoots";
        }
        // Springs settle at the same place at 60, 90, 120 and 144 Hz.
        for (double hz : new double[] {60, 90, 120, 144}) {
            Spring s = new Spring(0f, .001f);
            s.configure(.5f, .72f);
            s.target = 100f;
            int frames = 0;
            while (s.step(1 / hz) && frames < 10_000) frames++;
            assert s.value == 100f && frames / hz < 2.0 : "Spring did not settle at " + hz + " Hz";
        }
        System.out.println("Motion styles, bounce ordering and reduced motion passed");
    }

    /** Overshoot past the target, as a share of the distance travelled. */
    private static float peak(float damping) {
        Spring s = new Spring(0f, .0001f);
        s.configure(.5f, damping);
        s.target = 1f;
        float max = 0f;
        for (int i = 0; i < 2000 && s.step(1 / 120.0); i++) max = Math.max(max, s.value);
        return Math.max(0f, max - 1f);
    }
}
