package dev.island.ui;

/** Coordinates in physical pixels. Clamp the drawing and touch windows to the same rectangle. */
final class PillBounds {
    static float center(float anchor, float width, float screen, float edge) {
        float min = width / 2 + edge;
        if (min * 2 >= screen) return screen / 2;
        return Math.max(min, Math.min(screen - min, anchor));
    }

    /** Place an edge icon in the nearest free space, including on a corner-camera phone.
     * If the preferred side is narrow, shift toward that edge before crossing the cutout. */
    static float iconStart(float preferred, float size, float left, float right, float holeLeft,
                           float holeRight, float gap, boolean start) {
        if (right - left < size) return Float.NaN;
        float x = Math.max(left, Math.min(preferred, right - size));
        if (holeRight <= holeLeft || x + size <= holeLeft - gap || x >= holeRight + gap) return x;
        float before = holeLeft - gap - size;
        float after = holeRight + gap;
        if (start && before >= left) return before;
        if (after + size <= right) return after;
        return before >= left ? before : Float.NaN;
    }

    /** Leave room for a clock with both sensors, or a battery and its percentage.
     * A camera can split the capsule into two usable segments. */
    static float activityScale(float unit, float left, float right, float holeLeft, float holeRight,
                               boolean banner, boolean music) {
        float width = right - left;
        float budget = banner ? 136f : music ? 70f : 100f;
        if (holeRight <= holeLeft || holeLeft >= right || holeRight <= left) {
            return Math.min(unit, width / budget);
        }
        float before = Math.max(0, holeLeft - left), after = Math.max(0, right - holeRight);
        float oneSide = Math.max(before, after) / (budget + 6f);
        float split = banner ? Math.min(before / 66f, after / 98f)
                : music ? Math.min(before / 36f, after / 42f)
                : Math.min(before / 38f, after / 65f);
        return Math.min(unit, Math.max(oneSide, split));
    }

    /** Compute once per layer layout, so a narrow pill can fit both icons on one side. */
    static final class Music {
        final float artX, artSize, waveX, waveWidth, dotX;

        Music(float left, float right, float height, float scale, float holeLeft, float holeRight) {
            this(left, right, height, scale, holeLeft, holeRight, false);
        }

        Music(float left, float right, float height, float scale, float holeLeft, float holeRight,
              boolean reserveDot) {
            float dot = Float.NaN;
            float edge = 5f * scale, gap = 3f * scale;
            float inset = (height - 23f * scale) / 2f + 2.5f * scale;
            float art = Float.NaN, bars = Float.NaN, size = 0, wave = 0;
            // Try regular padding first. An off-centre lens can split otherwise usable space.
            // Tighten the padding, then shrink both symbols together only as much as necessary.
            for (int step = 0; step <= 9; step++) {
                float padding = step == 0 ? inset : edge;
                float shrink = Math.max(0, step - 1) * .05f;
                size = 23f * scale * (1 - shrink);
                wave = 20f * scale * (1 - shrink);
                art = iconStart(left + padding, size, left + edge, right - edge,
                        holeLeft, holeRight, gap, true);
                if (Float.isNaN(art)) continue;
                bars = iconStart(right - padding - wave, wave, art + size + gap, right - edge,
                        holeLeft, holeRight, gap, false);
                if (Float.isNaN(bars)) continue;
                if (!reserveDot) break;
                dot = PrivacyDot.position(art + size + 6f * scale, bars - 6f * scale,
                        holeLeft, holeRight, 6f * scale);
                if (!Float.isNaN(dot)) break;
            }
            dotX = dot;
            artX = art;
            artSize = size;
            waveX = bars;
            waveWidth = wave;
        }
    }

    static float touchPadding(float height, float density) {
        return Math.max(4f * density, (48f * density - height) / 2f);
    }

    /** A short island can start closer to the screen edge than a normal swipe distance. */
    static float dismissDistance(float downY, float density) {
        return Math.min(24f * density, Math.max(9f * density, downY * .55f));
    }

    // Expanded messages keep the original avatar and type sizes, with an optional inline reply.
    static final float REPLY_INSET = 36f, REPLY_HALF = 24f;

    /** Expanded non-media cards use the same unit for drawing and text measurement. */
    static float cardScale(float unit) {
        return .92f * unit;
    }

    // Let larger fonts wrap without expanding compact controls or changing hit rectangles.
    static float typeScale(float fontScale) {
        return Math.max(1f, Math.min(1.24f, fontScale));
    }

    static float messageWidth(float width, float unit, boolean canReply) {
        float s = cardScale(unit);
        float trailing = canReply ? (REPLY_INSET + REPLY_HALF) * unit + 4f * s : 18f * s;
        return Math.max(1f, width - 72f * s - trailing);
    }

    static float hitHalf(float size, float unit, boolean timer) {
        return Math.max(size * .5f, (timer ? 25f : 24f) * unit);
    }

    static float messageHeight(float s, float bodyHeight) {
        return 34f * s + Math.max(42f * s, 23f * s + bodyHeight);
    }

    /** Reserve space between the avatar and title for the optional privacy indicator. */
    static final class Alert {
        final float iconX, titleLeft, titleRight, dotX;
        Alert(float left, float right, float s, float holeLeft, float holeRight) {
            float start = left + 9 * s, end = right - 11 * s;
            float before = end, after = end;
            if (holeLeft < holeRight && holeRight > start - 4 * s && holeLeft < end + 4 * s) {
                before = Math.max(start, holeLeft - 4 * s);
                after = Math.min(end, holeRight + 4 * s);
            }
            float leading = before - start, trailing = end - after;
            float icon = 23 * s;
            if (leading >= icon && trailing >= leading - icon) {
                // Center camera. Put one element on either side of the lens.
                iconX = start;
                dotX = after + 5 * s;
                titleRight = end;
            } else {
                // Corner camera or no cutout. Keep both elements in the larger free segment.
                boolean useLeft = leading >= trailing;
                iconX = useLeft ? start : after;
                dotX = iconX + icon + 7 * s;
                titleRight = useLeft ? before : end;
            }
            titleLeft = dotX + 7 * s;
        }
    }

    /** Split wide labels at the lens, or put both in the larger unobstructed segment. */
    static final class Banner {
        final float left, split, right;
        Banner(float start, float end, float s, float holeLeft, float holeRight, float tail) {
            float lo = start + 12f * s, hi = end - 12f * s;
            float a = Math.max(lo, Math.min(hi, holeLeft - 5f * s));
            float b = Math.max(lo, Math.min(hi, holeRight + 5f * s));
            if (holeLeft < holeRight && b > lo && a < hi) {
                if (a - lo >= 42f * s && hi - b >= tail) {
                    left = lo;
                    split = a;
                    right = hi;
                    return;
                }
                if (hi - b >= a - lo) lo = b;
                else hi = a;
            }
            left = lo;
            split = Math.max(lo, hi - tail - 6f * s);
            right = hi;
        }
    }

    /** No space on either side means show just the primary. Swipe still cycles activities. */
    static float bubble(float cx, float width, float diameter, float gap, float screen, float edge) {
        float dx = width / 2 + gap + diameter / 2;
        if (cx + dx + diameter / 2 <= screen - edge) return cx + dx;
        if (cx - dx - diameter / 2 >= edge) return cx - dx;
        return Float.NaN;
    }
}
