package dev.island.ui;

import java.util.List;

/**
 * Pure geometry calculations for the Dynamic Island pill, bubble, and expanded card across
 * portrait, landscape, foldables, off-center punch-hole cutouts, and manual user calibration.
 */
public final class CutoutGeometry {
    /** User calibration offsets in dp (all default to 0). */
    public static final class Calibration {
        public final float offsetXDp;
        public final float offsetYDp;
        public final float widthDeltaDp;
        public final float radiusDeltaDp;

        public Calibration(float offsetXDp, float offsetYDp, float widthDeltaDp, float radiusDeltaDp) {
            this.offsetXDp = offsetXDp;
            this.offsetYDp = offsetYDp;
            this.widthDeltaDp = widthDeltaDp;
            this.radiusDeltaDp = radiusDeltaDp;
        }

        public static Calibration none() {
            return new Calibration(0f, 0f, 0f, 0f);
        }
    }

    /** Simple integer rectangle to keep geometry calculations testable without Android framework stubs. */
    public static final class RectBox {
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;

        public RectBox(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        public int width() {
            return Math.max(0, right - left);
        }

        public int height() {
            return Math.max(0, bottom - top);
        }

        public boolean isEmpty() {
            return right <= left || bottom <= top;
        }

        public float exactCenterX() {
            return (left + right) / 2f;
        }

        public float exactCenterY() {
            return (top + bottom) / 2f;
        }
    }

    private CutoutGeometry() {}

    /**
     * Chooses the top-edge cutout rectangle (for centered or off-center cameras) from the list of
     * display cutout bounding rects. Returns null when no cutout sits along the top edge.
     */
    public static RectBox selectTopCutout(RectBox topBoundingRect, List<RectBox> allBoundingRects,
            int screenWidth, int statusHeight) {
        int maxTopY = Math.max(statusHeight * 2, 120);
        // A landscape-rotated phone can report its camera cutout as a tall rect on the left or
        // right edge starting at y=0. Treating that as a top cutout would compute an island as
        // tall as the display, so only accept short rects that sit within the status bar.
        int maxCutoutHeight = Math.max(statusHeight * 2, 160);
        if (topBoundingRect != null && !topBoundingRect.isEmpty()
                && topBoundingRect.top <= maxTopY && topBoundingRect.height() <= maxCutoutHeight) {
            return topBoundingRect;
        }
        if (allBoundingRects == null || allBoundingRects.isEmpty()) {
            return null;
        }
        RectBox best = null;
        for (RectBox r : allBoundingRects) {
            if (r == null || r.isEmpty()) {
                continue;
            }
            if (r.top <= maxTopY && r.height() <= maxCutoutHeight
                    && r.width() < screenWidth * 0.7f) {
                if (best == null || r.top < best.top) {
                    best = r;
                }
            }
        }
        return best;
    }

    public static IslandView.Metrics compute(int screenWidth, int screenHeight, int statusHeight,
            float density, RectBox topCutout, Calibration calibration) {
        Calibration cal = calibration == null ? Calibration.none() : calibration;
        float shortEdge = Math.min(screenWidth, screenHeight);
        // Scale Apple's 393 pt reference against the short edge (capped for unfolded foldables/tablets).
        float widthScale = Math.min(460f * density, shortEdge) / 393f;
        float appleHeight = 37.33f * widthScale;

        boolean hasCutout = topCutout != null && !topCutout.isEmpty();
        float h;
        float top;
        float cx;
        if (hasCutout) {
            cx = topCutout.exactCenterX();
            h = Math.max(appleHeight * 0.94f, topCutout.height() + 8f * density);
            top = Math.max(2f * density, topCutout.exactCenterY() - h / 2f);
        } else {
            cx = screenWidth / 2f;
            h = Math.max(28f * density, Math.min(appleHeight, statusHeight - 6f * density));
            top = Math.max(3f * density, statusHeight / 2f - h / 2f);
        }

        // Apply user calibration safely within display bounds.
        top = Math.max(1f * density, top + (1f + cal.offsetYDp) * density);
        cx = Math.max(48f * density, Math.min(screenWidth - 48f * density, cx + cal.offsetXDp * density));
        h = Math.max(24f * density, h);

        float s = h / 37.33f;
        float margin = Math.max(8f * density, 11f * widthScale);
        float maxExpandedW = Math.min(screenWidth - 2f * margin, 404f * density);

        IslandView.Metrics m = new IslandView.Metrics();
        m.s = s;
        m.cx = cx;
        m.top = top;
        m.h = h;
        m.hasCutout = hasCutout;
        m.cutoutLeft = hasCutout ? topCutout.left : 0f;
        m.cutoutRight = hasCutout ? topCutout.right : 0f;
        m.cutoutBottom = hasCutout ? topCutout.bottom : 0f;
        m.density = density;
        m.screenWidth = screenWidth;

        float baseIdle = Math.max(112f * s, hasCutout ? topCutout.width() + h * 0.8f : 108f * s);
        m.idleW = Math.max(64f * density, Math.min(maxExpandedW, baseIdle + cal.widthDeltaDp * density));
        m.compactW = Math.min(maxExpandedW, Math.max(232f * s, m.idleW + 2f * 46f * s));

        // Leave status bar icons exposed while accommodating off-center/wide cutouts.
        float cutoutContentWidth = hasCutout ? topCutout.width() + 132f * s : 0f;
        float activityWidth = Math.max(shortEdge * 0.34f, Math.max(m.idleW + 52f * s, cutoutContentWidth));
        m.activityW = Math.min(m.compactW, activityWidth);

        m.expandedW = maxExpandedW;
        m.wideW = Math.min(m.expandedW, Math.max(m.compactW, 330f * s));
        m.expandedRadius = Math.max(20f * density, 44f * s + cal.radiusDeltaDp * density);
        m.gap = 7f * s;

        // Clamp horizontal center so expanded card stays inside screen margins when cutout is off-center.
        m.expandedCx = Math.max(margin + m.expandedW / 2f,
                Math.min(screenWidth - margin - m.expandedW / 2f, cx));
        return m;
    }
}
