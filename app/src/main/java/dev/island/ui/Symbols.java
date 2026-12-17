package dev.island.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Rounded, symbol-style glyphs drawn on a 24-unit grid. The ids are public so that activity
 * sources can name a symbol in {@link IslandItem#symbol}.
 */
public final class Symbols {
    public static final int TIMER = 1;
    public static final int PLAY = 2;
    public static final int PAUSE = 3;
    public static final int PREVIOUS = 4;
    public static final int NEXT = 5;
    public static final int CLOSE = 6;
    public static final int BELL = 7;
    public static final int BELL_SLASH = 8;
    public static final int HEADPHONES = 9;
    public static final int BOLT = 10;
    public static final int PHONE = 11;
    public static final int NOTE = 12;
    public static final int ARROW = 13;
    public static final int DOT = 14;
    public static final int TORCH = 15;
    public static final int MOON = 16;
    public static final int WIFI = 17;
    public static final int WIFI_OFF = 18;
    public static final int AIRPLANE = 19;
    public static final int USB = 20;
    public static final int LOCK_OPEN = 21;
    public static final int REPLY = 22;
    public static final int CHECK = 23;
    public static final int SPEAKER = 24;
    public static final int BRIGHTNESS = 25;
    public static final int STOPWATCH = 26;
    public static final int PLUS = 27;
    public static final int MINUS = 28;
    public static final int RECORD = 29;
    public static final int HEART = 30;
    public static final int BATTERY = 31;
    public static final int SUN = 32;
    public static final int CLOUD = 33;
    public static final int RAIN = 34;
    public static final int SNOW = 35;
    public static final int STORM = 36;
    public static final int HOTSPOT = 37;
    public static final int CARD = 38;
    public static final int STEPS = 39;
    public static final int FACE = 40;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    Symbols() {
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
        float clamped = Math.max(0f, Math.min(1f, alpha));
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
            case TORCH:
                // A flashlight pointing up: a flared head over a slim body with a switch.
                path.rewind();
                path.moveTo(6.4f, 3f);
                path.lineTo(17.6f, 3f);
                path.lineTo(17.6f, 5.4f);
                path.lineTo(15f, 9.6f);
                path.lineTo(15f, 20f);
                oval.set(9f, 18.4f, 15f, 21.6f);
                path.arcTo(oval, 0f, 180f, false);
                path.lineTo(9f, 9.6f);
                path.lineTo(6.4f, 5.4f);
                path.close();
                canvas.drawPath(path, solid);
                cutout(canvas, 12f, 13.4f, 1.3f, clamped);
                break;
            case MOON:
                path.rewind();
                path.addCircle(11f, 12.5f, 8.2f, Path.Direction.CW);
                Path bite = new Path();
                bite.addCircle(16.4f, 8.4f, 7f, Path.Direction.CW);
                path.op(bite, Path.Op.DIFFERENCE);
                canvas.drawPath(path, fill);
                break;
            case WIFI:
            case WIFI_OFF:
                stroke.setStrokeWidth(2.3f);
                oval.set(2.6f, 6.6f, 21.4f, 25.4f);
                canvas.drawArc(oval, 225f, 90f, false, stroke);
                oval.set(6.6f, 10.6f, 17.4f, 21.4f);
                canvas.drawArc(oval, 225f, 90f, false, stroke);
                canvas.drawCircle(12f, 17.6f, 1.9f, fill);
                if (glyph == WIFI_OFF) {
                    stroke.setStrokeWidth(2.1f);
                    canvas.drawLine(4f, 4f, 20f, 20f, stroke);
                }
                break;
            case AIRPLANE:
                path.rewind();
                path.moveTo(12f, 2.2f);
                path.cubicTo(13.2f, 2.2f, 13.6f, 3.6f, 13.6f, 5f);
                path.lineTo(13.6f, 9.4f);
                path.lineTo(21.4f, 14f);
                path.lineTo(21.4f, 16f);
                path.lineTo(13.6f, 13.6f);
                path.lineTo(13.6f, 18.2f);
                path.lineTo(16.2f, 20.2f);
                path.lineTo(16.2f, 21.8f);
                path.lineTo(12f, 20.6f);
                path.lineTo(7.8f, 21.8f);
                path.lineTo(7.8f, 20.2f);
                path.lineTo(10.4f, 18.2f);
                path.lineTo(10.4f, 13.6f);
                path.lineTo(2.6f, 16f);
                path.lineTo(2.6f, 14f);
                path.lineTo(10.4f, 9.4f);
                path.lineTo(10.4f, 5f);
                path.cubicTo(10.4f, 3.6f, 10.8f, 2.2f, 12f, 2.2f);
                path.close();
                canvas.drawPath(path, solid);
                break;
            case USB:
                stroke.setStrokeWidth(2f);
                canvas.drawLine(12f, 4.6f, 12f, 19f, stroke);
                canvas.drawLine(12f, 15.2f, 7f, 11.8f, stroke);
                canvas.drawLine(7f, 11.8f, 7f, 9.4f, stroke);
                canvas.drawLine(12f, 13.4f, 17f, 10.4f, stroke);
                canvas.drawLine(17f, 10.4f, 17f, 8.6f, stroke);
                triangle(12f, 1.8f, 14.6f, 5.6f, 9.4f, 5.6f);
                canvas.drawPath(path, solid);
                canvas.drawCircle(7f, 8.6f, 1.7f, fill);
                oval.set(15.4f, 6f, 18.6f, 9.2f);
                canvas.drawRect(oval, fill);
                canvas.drawCircle(12f, 19.6f, 2.3f, fill);
                break;
            case LOCK_OPEN:
                stroke.setStrokeWidth(2.3f);
                oval.set(12.2f, 2.6f, 20.6f, 11f);
                canvas.drawArc(oval, 180f, 180f, false, stroke);
                canvas.drawLine(20.6f, 6.8f, 20.6f, 9f, stroke);
                oval.set(3.4f, 10.4f, 15.4f, 21.4f);
                canvas.drawRoundRect(oval, 2.6f, 2.6f, fill);
                canvas.drawLine(12.2f, 6.8f, 12.2f, 10.6f, stroke);
                break;
            case REPLY:
                stroke.setStrokeWidth(2.3f);
                path.rewind();
                path.moveTo(9.6f, 5.6f);
                path.lineTo(3.8f, 11.2f);
                path.lineTo(9.6f, 16.8f);
                canvas.drawPath(path, stroke);
                path.rewind();
                path.moveTo(4.2f, 11.2f);
                path.lineTo(13.6f, 11.2f);
                path.cubicTo(17.6f, 11.2f, 20.2f, 13.6f, 20.2f, 18.8f);
                canvas.drawPath(path, stroke);
                break;
            case CHECK:
                stroke.setStrokeWidth(2.6f);
                path.rewind();
                path.moveTo(4.6f, 12.6f);
                path.lineTo(9.6f, 17.4f);
                path.lineTo(19.4f, 6.8f);
                canvas.drawPath(path, stroke);
                break;
            case SPEAKER:
                // A speaker with a sound wave, for picking where audio plays.
                path.rewind();
                path.moveTo(3.4f, 9f);
                path.lineTo(7.4f, 9f);
                path.lineTo(12.4f, 4.6f);
                path.lineTo(12.4f, 19.4f);
                path.lineTo(7.4f, 15f);
                path.lineTo(3.4f, 15f);
                path.close();
                canvas.drawPath(path, solid);
                stroke.setStrokeWidth(2.1f);
                oval.set(10.6f, 7.6f, 18.6f, 16.4f);
                canvas.drawArc(oval, -50f, 100f, false, stroke);
                oval.set(10f, 3.8f, 22.4f, 20.2f);
                canvas.drawArc(oval, -50f, 100f, false, stroke);
                break;
            case BRIGHTNESS:
                canvas.drawCircle(12f, 12f, 4.6f, fill);
                stroke.setStrokeWidth(2.1f);
                for (int i = 0; i < 8; i++) {
                    double angle = Math.PI / 4.0 * i;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    canvas.drawLine(12f + cos * 7.6f, 12f + sin * 7.6f, 12f + cos * 9.8f, 12f + sin * 9.8f,
                            stroke);
                }
                break;
            case STOPWATCH:
                stroke.setStrokeWidth(2.1f);
                canvas.drawCircle(12f, 13.6f, 7.6f, stroke);
                canvas.drawLine(12f, 13.6f, 15f, 10.6f, stroke);
                canvas.drawLine(9.8f, 2.8f, 14.2f, 2.8f, stroke);
                canvas.drawLine(12f, 3f, 12f, 6f, stroke);
                break;
            case PLUS:
                stroke.setStrokeWidth(2.6f);
                canvas.drawLine(12f, 5.6f, 12f, 18.4f, stroke);
                canvas.drawLine(5.6f, 12f, 18.4f, 12f, stroke);
                break;
            case MINUS:
                stroke.setStrokeWidth(2.6f);
                canvas.drawLine(5.6f, 12f, 18.4f, 12f, stroke);
                break;
            case RECORD:
                canvas.drawCircle(12f, 12f, 5.4f, fill);
                stroke.setStrokeWidth(1.8f);
                canvas.drawCircle(12f, 12f, 9f, stroke);
                break;
            case HEART:
                path.rewind();
                path.moveTo(12f, 20.4f);
                path.cubicTo(5.4f, 15.6f, 2.6f, 12.4f, 2.6f, 8.8f);
                path.cubicTo(2.6f, 6f, 4.8f, 3.8f, 7.6f, 3.8f);
                path.cubicTo(9.4f, 3.8f, 11f, 4.8f, 12f, 6.4f);
                path.cubicTo(13f, 4.8f, 14.6f, 3.8f, 16.4f, 3.8f);
                path.cubicTo(19.2f, 3.8f, 21.4f, 6f, 21.4f, 8.8f);
                path.cubicTo(21.4f, 12.4f, 18.6f, 15.6f, 12f, 20.4f);
                path.close();
                canvas.drawPath(path, solid);
                break;
            case BATTERY:
                stroke.setStrokeWidth(1.6f);
                oval.set(2.4f, 7.2f, 19.2f, 16.8f);
                canvas.drawRoundRect(oval, 2.8f, 2.8f, stroke);
                oval.set(20.2f, 10.2f, 21.8f, 13.8f);
                canvas.drawRoundRect(oval, 0.8f, 0.8f, fill);
                oval.set(4.4f, 9.2f, 7.6f, 14.8f);
                canvas.drawRoundRect(oval, 1.2f, 1.2f, fill);
                break;
            case SUN:
                canvas.drawCircle(12f, 12f, 4.6f, fill);
                stroke.setStrokeWidth(2f);
                for (int i = 0; i < 8; i++) {
                    double angle = Math.PI / 4.0 * i;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    canvas.drawLine(12f + cos * 7.4f, 12f + sin * 7.4f, 12f + cos * 9.8f, 12f + sin * 9.8f, stroke);
                }
                break;
            case CLOUD:
            case RAIN:
            case SNOW:
            case STORM: {
                float lift = glyph == CLOUD ? 0f : -3.2f;
                path.rewind();
                path.addCircle(8.6f, 13.6f + lift, 4.4f, Path.Direction.CW);
                path.addCircle(13.4f, 10.6f + lift, 5.6f, Path.Direction.CW);
                path.addCircle(17.4f, 14.2f + lift, 3.8f, Path.Direction.CW);
                oval.set(4.2f, 13.6f + lift, 21.2f, 18f + lift);
                path.addRoundRect(oval, 2.2f, 2.2f, Path.Direction.CW);
                canvas.drawPath(path, fill);
                stroke.setStrokeWidth(1.9f);
                if (glyph == RAIN) {
                    canvas.drawLine(8.4f, 18.2f, 7.2f, 21.4f, stroke);
                    canvas.drawLine(12.6f, 18.2f, 11.4f, 21.4f, stroke);
                    canvas.drawLine(16.8f, 18.2f, 15.6f, 21.4f, stroke);
                } else if (glyph == SNOW) {
                    canvas.drawCircle(8f, 19.6f, 1.3f, fill);
                    canvas.drawCircle(12.2f, 21.2f, 1.3f, fill);
                    canvas.drawCircle(16.4f, 19.6f, 1.3f, fill);
                } else if (glyph == STORM) {
                    triangle(13.2f, 16.4f, 9.6f, 21.8f, 12.6f, 21f);
                    canvas.drawPath(path, solid);
                    triangle(12.6f, 21f, 11.8f, 23.6f, 15.2f, 19.2f);
                    canvas.drawPath(path, solid);
                }
                break;
            }
            case HOTSPOT:
                stroke.setStrokeWidth(2.1f);
                canvas.drawCircle(12f, 12f, 2.2f, fill);
                oval.set(6.6f, 6.6f, 17.4f, 17.4f);
                canvas.drawArc(oval, 140f, 80f, false, stroke);
                canvas.drawArc(oval, -40f, 80f, false, stroke);
                oval.set(2.6f, 2.6f, 21.4f, 21.4f);
                canvas.drawArc(oval, 140f, 80f, false, stroke);
                canvas.drawArc(oval, -40f, 80f, false, stroke);
                break;
            case CARD:
                oval.set(2.6f, 5.4f, 21.4f, 18.6f);
                canvas.drawRoundRect(oval, 2.6f, 2.6f, fill);
                {
                    int keep = fill.getColor();
                    fill.setColor(Color.BLACK);
                    fill.setAlpha(Math.round(255f * clamped));
                    oval.set(2.6f, 8.4f, 21.4f, 10.8f);
                    canvas.drawRect(oval, fill);
                    oval.set(5f, 14f, 10f, 15.6f);
                    canvas.drawRoundRect(oval, 0.8f, 0.8f, fill);
                    fill.setColor(keep);
                    fill.setAlpha(a);
                }
                break;
            case STEPS:
                oval.set(5.4f, 3.2f, 10.6f, 12.8f);
                canvas.drawOval(oval, fill);
                oval.set(6.2f, 13.8f, 10f, 17.4f);
                canvas.drawOval(oval, fill);
                oval.set(13.4f, 7.2f, 18.6f, 16.8f);
                canvas.drawOval(oval, fill);
                oval.set(14.2f, 17.8f, 18f, 21.4f);
                canvas.drawOval(oval, fill);
                break;
            case FACE:
                // Face ID: four corner brackets around eyes, a nose and a smile.
                stroke.setStrokeWidth(2f);
                path.rewind();
                path.moveTo(2.6f, 8f); path.lineTo(2.6f, 5f); path.quadTo(2.6f, 2.6f, 5f, 2.6f); path.lineTo(8f, 2.6f);
                path.moveTo(16f, 2.6f); path.lineTo(19f, 2.6f); path.quadTo(21.4f, 2.6f, 21.4f, 5f); path.lineTo(21.4f, 8f);
                path.moveTo(21.4f, 16f); path.lineTo(21.4f, 19f); path.quadTo(21.4f, 21.4f, 19f, 21.4f); path.lineTo(16f, 21.4f);
                path.moveTo(8f, 21.4f); path.lineTo(5f, 21.4f); path.quadTo(2.6f, 21.4f, 2.6f, 19f); path.lineTo(2.6f, 16f);
                canvas.drawPath(path, stroke);
                canvas.drawLine(8.4f, 8.4f, 8.4f, 10.4f, stroke);
                canvas.drawLine(15.6f, 8.4f, 15.6f, 10.4f, stroke);
                path.rewind();
                path.moveTo(12f, 8.6f); path.lineTo(12f, 13f); path.lineTo(10.8f, 13f);
                canvas.drawPath(path, stroke);
                path.rewind();
                path.moveTo(8.6f, 16f); path.quadTo(12f, 18.4f, 15.4f, 16f);
                canvas.drawPath(path, stroke);
                break;
            default:
                canvas.drawCircle(12f, 12f, 4.2f, fill);
                break;
        }
        canvas.restoreToCount(save);
    }

    /** Punches a small black hole, such as the torch's switch, into a filled glyph. */
    private void cutout(Canvas canvas, float cx, float cy, float r, float a) {
        int keep = fill.getColor();
        fill.setColor(Color.BLACK);
        fill.setAlpha(Math.round(255f * a));
        canvas.drawCircle(cx, cy, r, fill);
        fill.setColor(keep);
    }

    private void triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.rewind();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
    }
}
