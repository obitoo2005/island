package dev.island.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * One of the island's own symbols as a Drawable, for items built outside the view. The view tints
 * a glyph Drawable with the item's color, so this draws in white and lets the tint recolor it.
 */
public final class Symbol extends Drawable {
    private static final Symbols SYMBOLS = new Symbols();
    private final int glyph;
    private int color = 0xffffffff;
    private int alpha = 255;

    public Symbol(int glyph) {
        this.glyph = glyph;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        SYMBOLS.draw(canvas, glyph, b.exactCenterX() - size / 2f, b.exactCenterY() - size / 2f, size, color,
                alpha / 255f);
    }

    @Override
    public void setTint(int tint) {
        color = tint;
        invalidateSelf();
    }

    @Override
    public void setAlpha(int value) {
        alpha = value;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        // Tinting is handled by setTint.
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return 48;
    }

    @Override
    public int getIntrinsicHeight() {
        return 48;
    }
}
