package dev.island;

/**
 * Camera alignment and manual positioning. Auto must keep the exact 7.0.2 and 7.0.3 geometry,
 * while manual offsets and the camera override must always be able to reach the camera.
 */
public final class PositionTest {
    /** IslandFit as shipped in 7.0.2 and 7.0.3, kept here as the approved sizing reference. */
    private static float[] reference(float screen, float status, float holeWidth, float holeTop,
                                     float holeHeight, float heightChange, float verticalShift,
                                     int preset, float centerFraction) {
        boolean camera = holeWidth > 0 && holeHeight > 0;
        boolean below = camera && IslandFit.needsClearance(screen, holeWidth, holeHeight, centerFraction);
        float preferred = clamp(screen * .068f, 24f, 26f) + 2f * clamp(preset, -1f, 1f);
        if (camera && !below) preferred = Math.max(preferred, holeHeight + 2f);
        else if (!camera) preferred = Math.min(preferred, Math.max(24f, status - 4f));
        float height = clamp(preferred + heightChange, 22f, 48f);
        float y;
        if (below) y = Math.max(status, holeTop + holeHeight + 2f);
        else if (camera) y = Math.max(0, holeTop + (holeHeight - height) / 2f);
        else y = clamp((status - height) / 2f, 2f, 8f);
        return new float[] {height, Math.max(0f, y + verticalShift), below ? 1 : 0};
    }

    /** The 7.0.3 percentage slider mapping, so saved positions keep their meaning. */
    private static float legacyOffset(int value, int min, int max) {
        int p = Math.min(100, Math.max(1, value));
        return p <= 50 ? min * ((50 - p) / 49f) : max * ((p - 50) / 50f);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public static void main(String[] args) {
        int cases = 0, raised = 0;
        float[] screens = {320, 360, 393, 412, 480, 600, 840};
        float[] statuses = {0, 20, 24, 28, 32, 38, 44, 52};
        float[][] holes = {
                {0, 0, 0, .5f},          // no cutout
                {18, 8, 18, .5f},        // centred punch hole
                {24, 0, 26, .5f},        // punch hole reported with its margin
                {30, 0, 36, .5f},        // Android 10/11 bounds covering the status bar
                {48, 0, 30, .5f},        // waterdrop notch
                {160, 0, 34, .5f},       // wide notch
                {16, 6, 16, .12f},       // left corner camera
                {20, 4, 20, .88f},       // right corner camera
                {44, 0, 52, .5f},        // tall status bar reported as the cutout
        };
        float[] shifts = {-16, -8, 0, 12, 32};
        for (float screen : screens) for (float status : statuses) for (float[] h : holes)
            for (int preset = -1; preset <= 1; preset++) for (float change = -8; change <= 14; change += 11)
                for (float shift : shifts) {
                    float[] old = reference(screen, status, h[0], h[1], h[2], change, shift, preset, h[3]);
                    IslandFit auto = new IslandFit(screen, status, h[0], h[1], h[2], change, shift, preset, h[3]);
                    assert auto.height == old[0] : "Auto height changed";
                    assert auto.top == old[1] : "Auto top changed";
                    assert auto.below == (old[2] == 1) : "Auto placement changed";
                    IslandFit explicit = new IslandFit(screen, status, h[0], h[1], h[2], change, shift, preset,
                            h[3], IslandFit.CAMERA_AUTO);
                    assert explicit.height == auto.height && explicit.top == auto.top;

                    for (int mode = 0; mode <= 2; mode++) {
                        IslandFit base = new IslandFit(screen, status, h[0], h[1], h[2], change, 0, preset, h[3], mode);
                        // The lowest offset the settings offer reaches the display's top edge.
                        IslandFit top = new IslandFit(screen, status, h[0], h[1], h[2], change,
                                base.minimumShift(), preset, h[3], mode);
                        assert top.top == 0f : "Manual offset cannot reach the top edge";
                        assert top.height == base.height : "Moving must never resize the pill";
                        // Offsets beyond the range are held inside it.
                        IslandFit far = new IslandFit(screen, status, h[0], h[1], h[2], change, 10_000, preset, h[3], mode);
                        assert far.top == base.autoTop + IslandFit.MAX_DOWN;
                        IslandFit up = new IslandFit(screen, status, h[0], h[1], h[2], change, -10_000, preset, h[3], mode);
                        assert up.top == 0f;
                        assert base.height >= 22f && base.height <= 48f;
                        cases += 4;
                    }

                    boolean camera = h[0] > 0 && h[2] > 0;
                    if (camera && old[2] == 1) {
                        // Auto clears the status bar here. Beside the camera must sit on the lens.
                        IslandFit beside = new IslandFit(screen, status, h[0], h[1], h[2], change, 0, preset,
                                h[3], IslandFit.CAMERA_BESIDE);
                        assert !beside.below;
                        assert beside.top <= h[1] + h[2] : "Beside the camera stayed below it";
                        assert beside.height <= Math.max(clamp(32f + change, 22f, 48f),
                                clamp(clamp(screen * .068f, 24f, 26f) + 2f * preset + change, 22f, 48f));
                        // 7.0.3 could only move up by 16 dp. The new range reaches the camera row.
                        float oldHighest = reference(screen, status, h[0], h[1], h[2], change, -16, preset, h[3])[1];
                        IslandFit highest = new IslandFit(screen, status, h[0], h[1], h[2], change, -10_000, preset, h[3]);
                        assert highest.top < oldHighest || oldHighest == 0f;
                        if (oldHighest > h[1] + h[2]) raised++;
                    }
                    IslandFit forced = new IslandFit(screen, status, h[0], h[1], h[2], change, 0, preset, h[3],
                            IslandFit.CAMERA_BELOW);
                    assert forced.below && forced.top >= status : "Below the status bar overlaps it";
                }

        for (int p = 1; p <= 100; p++) {
            for (int[] range : new int[][] {{-16, 32}, {-48, 48}, {-8, 14}, {-18, 12}}) {
                assert IslandFit.offset(p, range[0], range[1]) == legacyOffset(p, range[0], range[1])
                        : "Saved slider percentages changed meaning";
            }
        }
        assert IslandFit.offset(50, -16, 32) == 0f;
        assert IslandFit.horizontalLimit(320) == 144f && IslandFit.horizontalLimit(412) == 190f;
        assert IslandFit.horizontalLimit(60) == 48f : "The 7.0.3 range must stay available";

        System.out.println(cases + " position combinations passed; " + raised
                + " camera layouts that 7.0.3 could not reach are now reachable");
    }
}
