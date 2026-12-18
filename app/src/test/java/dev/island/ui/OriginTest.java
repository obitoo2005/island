package dev.island.ui;

/** Overlay windows that a build moves below the status bar are pulled back to the top edge. */
public final class OriginTest {
    interface Display { int place(int requested); }

    private static int[] settle(Display display) {
        OverlayOrigin origin = new OverlayOrigin();
        int requested = 0, requests = 1;
        for (int layout = 0; layout < 20; layout++) {
            int top = display.place(requested);
            if (origin.observe(top, requested)) {
                requested = origin.request(0);
                requests++;
            }
        }
        return new int[] {origin.residual(), requests, origin.request(100)};
    }

    public static void main(String[] args) {
        // Normal builds: nothing moves and nothing is requested again.
        int[] normal = settle(y -> y);
        assert normal[0] == 0 && normal[1] == 1 && normal[2] == 100;
        for (int bar = 1; bar <= 160; bar++) {
            int shift = bar;
            // A build that adds the status bar to every overlay but honours negative positions.
            int[] moved = settle(y -> y + shift);
            assert moved[0] == 0 : "Canvas still below the top edge";
            assert moved[2] == 100 - shift : "Touch window not moved with the canvas";
            assert moved[1] == 2;
            // A build that never lets an overlay above the status bar: draw around what remains.
            int[] clamped = settle(y -> Math.max(shift, y + shift));
            assert clamped[0] == shift : "Drawing offset does not match the window";
            assert clamped[1] <= 1 + OverlayOrigin.ATTEMPTS : "Window requests do not stop";
        }
        OverlayOrigin rotated = new OverlayOrigin();
        assert rotated.observe(24, 0) && rotated.request(0) == -24;
        assert !rotated.observe(0, -24);
        rotated.remeasure();
        assert rotated.observe(0, 0) && rotated.request(0) == 0 : "A rotation must be measured again";
        System.out.println("Overlay origin corrections passed");
    }
}
