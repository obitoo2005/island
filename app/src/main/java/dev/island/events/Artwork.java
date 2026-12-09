package dev.island.events;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Small artwork copies and the tint Apple-style waveforms take from them. */
final class Artwork {
    private Artwork() {}

    static Bitmap thumbnail(Bitmap source, int max) {
        try {
            Bitmap readable = source.getConfig() == Bitmap.Config.HARDWARE
                    ? source.copy(Bitmap.Config.ARGB_8888, false) : source;
            if (readable == null) {
                return null;
            }
            int w = readable.getWidth();
            int h = readable.getHeight();
            if (w <= 0 || h <= 0) {
                return null;
            }
            float scale = Math.min(1f, max / (float) Math.max(w, h));
            if (scale == 1f && readable != source) {
                return readable;
            }
            return Bitmap.createScaledBitmap(readable, Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), true);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /** A bright, saturated color from the artwork, weighted toward its most colorful pixels. */
    static int accent(Bitmap bitmap) {
        try {
            Bitmap tiny = Bitmap.createScaledBitmap(bitmap, 12, 12, true);
            float[] hsv = new float[3];
            double r = 0;
            double g = 0;
            double b = 0;
            double total = 0;
            for (int y = 0; y < 12; y++) {
                for (int x = 0; x < 12; x++) {
                    int pixel = tiny.getPixel(x, y);
                    Color.colorToHSV(pixel, hsv);
                    double weight = 0.05 + hsv[1] * hsv[2] * hsv[2];
                    r += Color.red(pixel) * weight;
                    g += Color.green(pixel) * weight;
                    b += Color.blue(pixel) * weight;
                    total += weight;
                }
            }
            if (tiny != bitmap) {
                tiny.recycle();
            }
            int average = Color.rgb((int) (r / total), (int) (g / total), (int) (b / total));
            Color.colorToHSV(average, hsv);
            if (hsv[1] < 0.12f) {
                return 0xffebebf5;
            }
            hsv[1] = Math.max(0.4f, Math.min(1f, hsv[1] * 1.25f));
            hsv[2] = Math.max(0.88f, hsv[2]);
            return Color.HSVToColor(hsv);
        } catch (RuntimeException unreadable) {
            return 0;
        }
    }
}
