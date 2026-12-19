package dev.island.ui;

/**
 * Tracks how far Android moved the overlay windows from the origin they asked for. Both windows
 * ask for the top left corner. If a build moves them down, the next request asks for the same
 * distance above it, and whatever cannot be undone is drawn around, so the island, its drawing
 * and its touch target keep sharing screen coordinates.
 */
final class OverlayOrigin {
    static final int ATTEMPTS = 3;
    private int shift, attempts, residual;

    /** Forget earlier corrections, for example after a rotation. Keeps the current shift. */
    void remeasure() {
        attempts = 0;
    }

    /**
     * @param screenTop where the canvas window's top edge really is on screen
     * @param requested the window y that was requested for it
     * @return true if the windows should be requested again at {@link #request()}
     */
    boolean observe(int screenTop, int requested) {
        int moved = screenTop - requested;
        if (moved != shift && attempts < ATTEMPTS) {
            attempts++;
            shift = moved;
            return true;
        }
        residual = screenTop;
        return false;
    }

    /** The y to request for a window whose top edge should sit at screen y. */
    int request(int y) {
        return y - shift;
    }

    /** Screen offset of the canvas that could not be undone. Drawing subtracts it. */
    int residual() {
        return residual;
    }
}
