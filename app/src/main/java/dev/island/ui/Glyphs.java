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
    static final int REPLY = 15;
    static final int MOON = IslandItem.SYMBOL_MOON;
    static final int LOCK = IslandItem.SYMBOL_LOCK;
    static final int FLASHLIGHT = IslandItem.SYMBOL_FLASHLIGHT;
    static final int AIRPLANE = IslandItem.SYMBOL_AIRPLANE;
    static final int NFC = IslandItem.SYMBOL_NFC;
    static final int WIFI = IslandItem.SYMBOL_WIFI;
    static final int BATTERY = IslandItem.SYMBOL_BATTERY;
    static final int CHECK = IslandItem.SYMBOL_CHECK;
    static final int FACE = IslandItem.SYMBOL_FACE;
    static final int FINGERPRINT = IslandItem.SYMBOL_FINGERPRINT;
    static final int PHONE_DOWN = IslandItem.SYMBOL_PHONE_DOWN;
    static final int TRANSFER = IslandItem.SYMBOL_TRANSFER;
    static final int CARD = IslandItem.SYMBOL_CARD;
    static final int CARD_DONE = IslandItem.SYMBOL_CARD_DONE;
    static final int CARD_FAILED = IslandItem.SYMBOL_CARD_FAILED;
    static final int CARD_PENDING = IslandItem.SYMBOL_CARD_PENDING;
    static final int CARD_IN = IslandItem.SYMBOL_CARD_IN;
    /** The highest glyph id, for tests that walk every glyph. */
    static final int LAST = IslandItem.SYMBOL_STORM;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path cut = new Path();
    private final RectF oval = new RectF();
    private final Paint punch = new Paint(Paint.ANTI_ALIAS_FLAG);

    Glyphs() {
        punch.setStyle(Paint.Style.STROKE);
        punch.setStrokeWidth(1.9f);
        punch.setStrokeCap(Paint.Cap.ROUND);
        punch.setStrokeJoin(Paint.Join.ROUND);
        punch.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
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
        draw(canvas, glyph, x, y, size, color, alpha, 0f);
    }

    /**
     * Draws a glyph with its own motion. For {@link #LOCK}, {@code motion} is how far the shackle has
     * opened, from 0 to 1. Other glyphs ignore it.
     */
    void draw(Canvas canvas, int glyph, float x, float y, float size, int color, float alpha, float motion) {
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
            case REPLY:
                path.rewind();
                path.moveTo(10f, 4f);
                path.lineTo(2.5f, 11f);
                path.lineTo(10f, 18f);
                path.lineTo(10f, 13.5f);
                path.cubicTo(16f, 13.5f, 19f, 15f, 22f, 20f);
                path.cubicTo(21.5f, 12f, 18f, 8.5f, 10f, 8.5f);
                path.close();
                canvas.drawPath(path, fill);
                break;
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
            case IslandItem.SYMBOL_LEFT:
            case IslandItem.SYMBOL_RIGHT:
                if (glyph == IslandItem.SYMBOL_LEFT) canvas.scale(-1f, 1f, 12f, 12f);
                stroke.setStrokeWidth(2.8f);
                path.rewind();
                path.moveTo(5f, 21f);
                path.lineTo(5f, 13f);
                path.quadTo(5f, 8f, 10f, 8f);
                path.lineTo(20f, 8f);
                path.moveTo(15f, 3f);
                path.lineTo(20f, 8f);
                path.lineTo(15f, 13f);
                canvas.drawPath(path, stroke);
                break;
            case IslandItem.SYMBOL_SUN:
                canvas.drawCircle(12f, 12f, 5.2f, fill);
                stroke.setStrokeWidth(1.8f);
                for (int i = 0; i < 8; i++) {
                    canvas.drawLine(12f, 1.4f, 12f, 4f, stroke);
                    canvas.rotate(45f, 12f, 12f);
                }
                break;
            case IslandItem.SYMBOL_CLOUD:
            case IslandItem.SYMBOL_RAIN:
            case IslandItem.SYMBOL_SNOW:
            case IslandItem.SYMBOL_STORM:
                if (glyph == IslandItem.SYMBOL_CLOUD) canvas.translate(0f, 2f);
                canvas.drawCircle(6f, 11.4f, 4.5f, fill);
                canvas.drawCircle(12f, 8.5f, 6f, fill);
                canvas.drawCircle(18f, 11.4f, 4.5f, fill);
                canvas.drawRect(6f, 10f, 18f, 15.9f, fill);
                stroke.setStrokeWidth(1.8f);
                if (glyph == IslandItem.SYMBOL_STORM) {
                    path.rewind();
                    path.moveTo(13f, 15f);
                    path.lineTo(10f, 18.7f);
                    path.lineTo(14f, 18.7f);
                    path.lineTo(11f, 22f);
                    canvas.drawPath(path, stroke);
                } else for (int i = 7; i <= 17; i += 5) {
                    if (glyph == IslandItem.SYMBOL_RAIN) canvas.drawLine(i, 18.5f, i - 1.4f, 21.5f, stroke);
                    if (glyph == IslandItem.SYMBOL_SNOW) canvas.drawCircle(i, i == 12 ? 21f : 19f, 1.4f, fill);
                }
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
            case MOON:
                path.rewind();
                path.addCircle(11.4f, 12.6f, 8.4f, Path.Direction.CW);
                cut.rewind();
                cut.addCircle(16.6f, 8.2f, 7.2f, Path.Direction.CW);
                path.op(cut, Path.Op.DIFFERENCE);
                canvas.drawPath(path, fill);
                break;
            case LOCK: {
                float open = Math.max(0f, Math.min(1f, motion));
                stroke.setStrokeWidth(2.3f);
                int keep = canvas.save();
                // The shackle lifts and swings on its left leg, as a padlock does.
                canvas.translate(0f, -2.6f * open);
                canvas.rotate(-24f * open, 8.4f, 9.6f);
                path.rewind();
                path.moveTo(8.4f, 11.6f);
                path.lineTo(8.4f, 8.2f);
                oval.set(8.4f, 4.6f, 15.6f, 11.8f);
                path.arcTo(oval, 180f, 180f, false);
                path.lineTo(15.6f, 11.6f);
                canvas.drawPath(path, stroke);
                canvas.restoreToCount(keep);
                oval.set(5.4f, 10.6f, 18.6f, 21f);
                canvas.drawRoundRect(oval, 2.6f, 2.6f, fill);
                break;
            }
            case FLASHLIGHT:
                path.rewind();
                path.moveTo(6.6f, 2.8f);
                path.lineTo(17.4f, 2.8f);
                path.lineTo(17.4f, 5f);
                path.lineTo(15.2f, 9.4f);
                path.lineTo(8.8f, 9.4f);
                path.lineTo(6.6f, 5f);
                path.close();
                canvas.drawPath(path, solid);
                oval.set(8.8f, 10.4f, 15.2f, 21.4f);
                canvas.drawRoundRect(oval, 1.8f, 1.8f, fill);
                break;
            case AIRPLANE:
                path.rewind();
                path.moveTo(12f, 2.4f);
                path.cubicTo(12.9f, 2.4f, 13.5f, 3.3f, 13.5f, 4.4f);
                path.lineTo(13.5f, 9.3f);
                path.lineTo(21.2f, 13.7f);
                path.lineTo(21.2f, 15.8f);
                path.lineTo(13.5f, 13.5f);
                path.lineTo(13.5f, 18.1f);
                path.lineTo(15.9f, 19.9f);
                path.lineTo(15.9f, 21.5f);
                path.lineTo(12f, 20.4f);
                path.lineTo(8.1f, 21.5f);
                path.lineTo(8.1f, 19.9f);
                path.lineTo(10.5f, 18.1f);
                path.lineTo(10.5f, 13.5f);
                path.lineTo(2.8f, 15.8f);
                path.lineTo(2.8f, 13.7f);
                path.lineTo(10.5f, 9.3f);
                path.lineTo(10.5f, 4.4f);
                path.cubicTo(10.5f, 3.3f, 11.1f, 2.4f, 12f, 2.4f);
                path.close();
                canvas.drawPath(path, fill);
                break;
            case NFC:
                stroke.setStrokeWidth(2.1f);
                for (int i = 1; i <= 3; i++) {
                    float r = 4.6f * i;
                    oval.set(3.4f - r, 12f - r, 3.4f + r, 12f + r);
                    canvas.drawArc(oval, -42f, 84f, false, stroke);
                }
                break;
            case WIFI:
                stroke.setStrokeWidth(2.2f);
                for (int i = 1; i <= 3; i++) {
                    float r = 4.7f * i;
                    oval.set(12f - r, 19.4f - r, 12f + r, 19.4f + r);
                    canvas.drawArc(oval, 225f, 90f, false, stroke);
                }
                canvas.drawCircle(12f, 19.4f, 1.8f, fill);
                break;
            case BATTERY:
                stroke.setStrokeWidth(1.8f);
                oval.set(2.4f, 7f, 19.4f, 17f);
                canvas.drawRoundRect(oval, 3f, 3f, stroke);
                oval.set(20.4f, 10.2f, 22.2f, 13.8f);
                canvas.drawRoundRect(oval, 0.9f, 0.9f, fill);
                oval.set(4.6f, 9.2f, 11.4f, 14.8f);
                canvas.drawRoundRect(oval, 1.4f, 1.4f, fill);
                break;
            case CHECK:
                stroke.setStrokeWidth(2.8f);
                path.rewind();
                path.moveTo(5f, 12.6f);
                path.lineTo(9.9f, 17.4f);
                path.lineTo(19.2f, 7.2f);
                canvas.drawPath(path, stroke);
                break;
            case FACE:
                // An original outline: four corner brackets around two eyes and a smile.
                stroke.setStrokeWidth(2f);
                drawCorner(canvas, 3f, 3f, 1f, 1f);
                drawCorner(canvas, 21f, 3f, -1f, 1f);
                drawCorner(canvas, 3f, 21f, 1f, -1f);
                drawCorner(canvas, 21f, 21f, -1f, -1f);
                canvas.drawLine(9f, 9.2f, 9f, 10.8f, stroke);
                canvas.drawLine(15f, 9.2f, 15f, 10.8f, stroke);
                oval.set(8.4f, 10.4f, 15.6f, 16.6f);
                canvas.drawArc(oval, 30f, 120f, false, stroke);
                break;
            case FINGERPRINT:
                stroke.setStrokeWidth(1.7f);
                for (int i = 1; i <= 4; i++) {
                    float r = 2.2f * i;
                    oval.set(12f - r, 13.4f - r, 12f + r, 13.4f + r);
                    canvas.drawArc(oval, 150f + i * 4f, 240f - i * 8f, false, stroke);
                }
                canvas.drawLine(12f, 12.6f, 12f, 18.2f, stroke);
                break;
            case PHONE_DOWN: {
                int keep = canvas.save();
                canvas.rotate(135f, 12f, 12f);
                stroke.setStrokeWidth(4.6f);
                oval.set(6f, -7f, 31f, 18f);
                canvas.drawArc(oval, 100f, 70f, false, stroke);
                canvas.restoreToCount(keep);
                break;
            }
            case TRANSFER:
                stroke.setStrokeWidth(2.1f);
                canvas.drawCircle(12f, 12f, 9f, stroke);
                canvas.drawLine(12f, 7.2f, 12f, 16.2f, stroke);
                path.rewind();
                path.moveTo(8.2f, 12.6f);
                path.lineTo(12f, 16.4f);
                path.lineTo(15.8f, 12.6f);
                canvas.drawPath(path, stroke);
                break;
            case CARD:
                stroke.setStrokeWidth(1.9f);
                oval.set(2.6f, 5.4f, 21.4f, 18.6f);
                canvas.drawRoundRect(oval, 2.6f, 2.6f, stroke);
                stroke.setStrokeWidth(2.6f);
                canvas.drawLine(3.4f, 9.6f, 20.6f, 9.6f, stroke);
                stroke.setStrokeWidth(1.9f);
                canvas.drawLine(5.8f, 14.8f, 10.2f, 14.8f, stroke);
                break;
            case IslandItem.SYMBOL_CARD_BUSY:
            case IslandItem.SYMBOL_CARD_CANCEL:
            case IslandItem.SYMBOL_CARD_ACTION:
            case CARD_DONE:
            case CARD_FAILED:
            case CARD_PENDING:
            case CARD_IN:
                // The card, smaller and to the upper left, with a round badge that says the state.
                stroke.setStrokeWidth(1.8f);
                oval.set(1.6f, 3.6f, 17.6f, 14.8f);
                canvas.drawRoundRect(oval, 2.2f, 2.2f, stroke);
                stroke.setStrokeWidth(2.2f);
                canvas.drawLine(2.3f, 7.2f, 16.9f, 7.2f, stroke);
                // Punch the badge's mark out of the fill so it reads on any background.
                int mark = canvas.saveLayer(10f, 10f, 24f, 24f, null);
                canvas.drawCircle(17.2f, 17.2f, 6.2f, fill);
                path.rewind();
                if (glyph == IslandItem.SYMBOL_CARD_BUSY) {
                    oval.set(14f, 14f, 20.4f, 20.4f);
                    path.arcTo(oval, -65f, 265f);
                } else if (glyph == IslandItem.SYMBOL_CARD_CANCEL) {
                    path.moveTo(14f, 17.2f);
                    path.lineTo(20.4f, 17.2f);
                } else if (glyph == IslandItem.SYMBOL_CARD_ACTION) {
                    path.moveTo(17.2f, 14f);
                    path.lineTo(17.2f, 17.4f);
                    path.moveTo(17.2f, 20f);
                    path.lineTo(17.2f, 20.2f);
                } else if (glyph == CARD_DONE) {
                    path.moveTo(14.4f, 17.4f);
                    path.lineTo(16.4f, 19.4f);
                    path.lineTo(20.2f, 15.2f);
                } else if (glyph == CARD_FAILED) {
                    path.moveTo(14.9f, 14.9f);
                    path.lineTo(19.5f, 19.5f);
                    path.moveTo(19.5f, 14.9f);
                    path.lineTo(14.9f, 19.5f);
                } else if (glyph == CARD_PENDING) {
                    path.moveTo(17.2f, 14.2f);
                    path.lineTo(17.2f, 17.4f);
                    path.lineTo(19.4f, 18.6f);
                } else {
                    path.moveTo(17.2f, 13.9f);
                    path.lineTo(17.2f, 20.2f);
                    path.moveTo(14.6f, 17.7f);
                    path.lineTo(17.2f, 20.3f);
                    path.lineTo(19.8f, 17.7f);
                }
                canvas.drawPath(path, punch);
                canvas.restoreToCount(mark);
                break;
            default:
                canvas.drawCircle(12f, 12f, 4.2f, fill);
                break;
        }
        canvas.restoreToCount(save);
    }

    private void drawCorner(Canvas canvas, float x, float y, float dx, float dy) {
        path.rewind();
        path.moveTo(x, y + 5f * dy);
        path.lineTo(x, y + 2f * dy);
        path.quadTo(x, y, x + 2f * dx, y);
        path.lineTo(x + 5f * dx, y);
        canvas.drawPath(path, stroke);
    }

    private void triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.rewind();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
    }
}
