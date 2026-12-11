package dev.island.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Rounded, symbol-style glyphs drawn on a 24-unit grid. */
final class Glyphs {
    static final int TIMER = 1;
    static final int PLAY = 2;
    static final int PAUSE = 3;
    static final int PREVIOUS = 4;
    static final int NEXT = 5;
    static final int CLOSE = 6;
    static final int BELL = 7;
    static final int BELL_SLASH = 8;
    static final int HEADPHONES = 9;
    static final int BOLT = 10;
    static final int PHONE = 11;
    static final int NOTE = 12;
    static final int ARROW = 13;
    static final int DOT = 14;
    static final int WARNING = 15;
    static final int SPEAKER = 16;
    static final int FLASHLIGHT = 17;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    Glyphs() {
        fill.setStyle(Paint.Style.FILL);
        solid.setStyle(Paint.Style.FILL_AND_STROKE);
        solid.setStrokeJoin(Paint.Join.ROUND);
        solid.setStrokeWidth(1.8f);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Draws a glyph into the square at (x, y) with the given side length. */
    void draw(Canvas canvas, int glyph, float x, float y, float size, int color, float alpha) {
        int a = Math.round(Color.alpha(color) * Math.max(0f, Math.min(1f, alpha)));
        if (a <= 0) {
            return;
        }
        fill.setColor(color);
        fill.setAlpha(a);
        solid.setColor(color);
        solid.setAlpha(a);
        stroke.setColor(color);
        stroke.setAlpha(a);
        int save = canvas.save();
        canvas.translate(x, y);
        float scale = size / 24f;
        canvas.scale(scale, scale);
        switch (glyph) {
            case TIMER:
                stroke.setStrokeWidth(2.1f);
                canvas.drawCircle(12f, 13.4f, 7.4f, stroke);
                canvas.drawLine(12f, 13.4f, 12f, 9.4f, stroke);
                canvas.drawLine(9.6f, 2.9f, 14.4f, 2.9f, stroke);
                canvas.drawLine(12f, 3.1f, 12f, 5.8f, stroke);
                canvas.drawLine(17.7f, 6.3f, 19.1f, 4.9f, stroke);
                break;
            case PLAY:
                triangle(7.6f, 4.8f, 19.4f, 12f, 7.6f, 19.2f);
                canvas.drawPath(path, solid);
                break;
            case PAUSE:
                oval.set(6.2f, 4.6f, 10.2f, 19.4f);
                canvas.drawRoundRect(oval, 1.6f, 1.6f, fill);
                oval.set(13.8f, 4.6f, 17.8f, 19.4f);
                canvas.drawRoundRect(oval, 1.6f, 1.6f, fill);
                break;
            case NEXT:
                triangle(2.6f, 6.4f, 11.6f, 12f, 2.6f, 17.6f);
                canvas.drawPath(path, solid);
                triangle(12.4f, 6.4f, 21.4f, 12f, 12.4f, 17.6f);
                canvas.drawPath(path, solid);
                break;
            case PREVIOUS:
                triangle(21.4f, 6.4f, 12.4f, 12f, 21.4f, 17.6f);
                canvas.drawPath(path, solid);
                triangle(11.6f, 6.4f, 2.6f, 12f, 11.6f, 17.6f);
                canvas.drawPath(path, solid);
                break;
            case CLOSE:
                stroke.setStrokeWidth(2.5f);
                canvas.drawLine(7.2f, 7.2f, 16.8f, 16.8f, stroke);
                canvas.drawLine(16.8f, 7.2f, 7.2f, 16.8f, stroke);
                break;
            case BELL:
            case BELL_SLASH:
                path.rewind();
                path.moveTo(4.8f, 17.4f);
                path.lineTo(6.6f, 15.1f);
                path.lineTo(6.6f, 10.9f);
                oval.set(6.6f, 5.5f, 17.4f, 16.3f);
                path.arcTo(oval, 180f, 180f, false);
                path.lineTo(17.4f, 15.1f);
                path.lineTo(19.2f, 17.4f);
                path.close();
                canvas.drawPath(path, solid);
                canvas.drawCircle(12f, 19.6f, 1.9f, fill);
                canvas.drawCircle(12f, 4.6f, 1.3f, fill);
                if (glyph == BELL_SLASH) {
                    int keep = stroke.getColor();
                    stroke.setColor(Color.BLACK);
                    stroke.setStrokeWidth(4.6f);
                    canvas.drawLine(3.6f, 3.2f, 20.4f, 20.8f, stroke);
                    stroke.setColor(keep);
                    stroke.setAlpha(a);
                    stroke.setStrokeWidth(2.1f);
                    canvas.drawLine(3.6f, 3.2f, 20.4f, 20.8f, stroke);
                }
                break;
            case HEADPHONES:
                stroke.setStrokeWidth(2.2f);
                oval.set(4f, 4.4f, 20f, 20.4f);
                canvas.drawArc(oval, 180f, 180f, false, stroke);
                canvas.drawLine(4f, 12.4f, 4f, 14.6f, stroke);
                canvas.drawLine(20f, 12.4f, 20f, 14.6f, stroke);
                oval.set(2.9f, 13.2f, 8.3f, 20.8f);
                canvas.drawRoundRect(oval, 2.3f, 2.3f, fill);
                oval.set(15.7f, 13.2f, 21.1f, 20.8f);
                canvas.drawRoundRect(oval, 2.3f, 2.3f, fill);
                break;
            case BOLT:
                path.rewind();
                path.moveTo(13.6f, 2f);
                path.lineTo(5f, 13.6f);
                path.lineTo(11.4f, 13.6f);
                path.lineTo(10.4f, 22f);
                path.lineTo(19f, 10.2f);
                path.lineTo(12.6f, 10.2f);
                path.close();
                canvas.drawPath(path, solid);
                break;
            case PHONE:
                stroke.setStrokeWidth(4.6f);
                oval.set(6f, -7f, 31f, 18f);
                canvas.drawArc(oval, 100f, 70f, false, stroke);
                break;
            case NOTE:
                canvas.drawCircle(8.6f, 17.4f, 3.3f, fill);
                stroke.setStrokeWidth(2.2f);
                canvas.drawLine(11.8f, 17.4f, 11.8f, 4.2f, stroke);
                canvas.drawLine(11.8f, 4.2f, 17.6f, 6.4f, stroke);
                break;
            case ARROW:
                path.rewind();
                path.moveTo(12f, 2.8f);
                path.lineTo(19.2f, 20.2f);
                path.lineTo(12f, 16.4f);
                path.lineTo(4.8f, 20.2f);
                path.close();
                canvas.drawPath(path, solid);
                break;
            case WARNING:
                stroke.setStrokeWidth(2.1f);
                path.rewind();
                path.moveTo(12f, 3.6f);
                path.lineTo(20.6f, 19.2f);
                path.lineTo(3.4f, 19.2f);
                path.close();
                canvas.drawPath(path, stroke);
                canvas.drawLine(12f, 9.5f, 12f, 13.8f, stroke);
                canvas.drawCircle(12f, 16.6f, 1.1f, fill);
                break;
            case SPEAKER:
                path.rewind();
                path.moveTo(4f, 9.5f);
                path.lineTo(8.2f, 9.5f);
                path.lineTo(13.2f, 5.2f);
                path.lineTo(13.2f, 18.8f);
                path.lineTo(8.2f, 14.5f);
                path.lineTo(4f, 14.5f);
                path.close();
                canvas.drawPath(path, solid);
                stroke.setStrokeWidth(1.9f);
                oval.set(14.5f, 8.6f, 18.2f, 15.4f);
                canvas.drawArc(oval, -52f, 104f, false, stroke);
                oval.set(16.2f, 6.1f, 21.4f, 17.9f);
                canvas.drawArc(oval, -52f, 104f, false, stroke);
                break;
            case FLASHLIGHT:
                // Side-on torch with a widening beam, readable at 18–20 dp.
                oval.set(2.4f, 9.2f, 9.4f, 14.8f);
                canvas.drawRoundRect(oval, 1.8f, 1.8f, fill);
                path.rewind();
                path.moveTo(9.4f, 7.4f);
                path.lineTo(14.2f, 5.8f);
                path.lineTo(14.2f, 18.2f);
                path.lineTo(9.4f, 16.6f);
                path.close();
                canvas.drawPath(path, fill);
                stroke.setStrokeWidth(2f);
                canvas.drawLine(16.6f, 9.2f, 20.6f, 7.2f, stroke);
                canvas.drawLine(17.4f, 12f, 21.8f, 12f, stroke);
                canvas.drawLine(16.6f, 14.8f, 20.6f, 16.8f, stroke);
                break;
            default:
                canvas.drawCircle(12f, 12f, 4.2f, fill);
                break;
        }
        canvas.restoreToCount(save);
    }

    private void triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.rewind();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
    }
}
