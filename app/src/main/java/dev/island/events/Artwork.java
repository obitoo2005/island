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

    /**
     * Dominant vibrant accent extracted via 12-hue bucketing so complementary colors in album art
     * do not cancel out into grey. Falls back to white/blue when monochrome.
     */
    static int accent(Bitmap bitmap) {
        try {
            Bitmap tiny = Bitmap.createScaledBitmap(bitmap, 12, 12, true);
            float[] hsv = new float[3];
            double[] bucketWeight = new double[12];
            double[] bucketR = new double[12];
            double[] bucketG = new double[12];
            double[] bucketB = new double[12];
            double grayScore = 0;

            for (int y = 0; y < 12; y++) {
                for (int x = 0; x < 12; x++) {
                    int pixel = tiny.getPixel(x, y);
                    if (Color.alpha(pixel) < 128) {
                        continue;
                    }
                    Color.colorToHSV(pixel, hsv);
                    if (hsv[1] < 0.16f || hsv[2] < 0.14f) {
                        grayScore += 0.05;
                        continue;
                    }
                    int bucket = Math.min(11, Math.max(0, (int) (hsv[0] / 30f)));
                    double weight = hsv[1] * hsv[1] * hsv[2];
                    bucketWeight[bucket] += weight;
                    bucketR[bucket] += Color.red(pixel) * weight;
                    bucketG[bucket] += Color.green(pixel) * weight;
                    bucketB[bucket] += Color.blue(pixel) * weight;
                }
            }
            if (tiny != bitmap) {
                tiny.recycle();
            }

            int best = -1;
            double bestWeight = 0.05;
            for (int i = 0; i < 12; i++) {
                if (bucketWeight[i] > bestWeight) {
                    bestWeight = bucketWeight[i];
                    best = i;
                }
            }
            if (best < 0) {
                return grayScore > 0 ? 0xff0a84ff : 0xffebebf5;
            }
            int average = Color.rgb((int) (bucketR[best] / bestWeight),
                    (int) (bucketG[best] / bestWeight), (int) (bucketB[best] / bestWeight));
            Color.colorToHSV(average, hsv);
            hsv[1] = Math.max(0.45f, Math.min(1f, hsv[1] * 1.2f));
            hsv[2] = Math.max(0.88f, hsv[2]);
            return Color.HSVToColor(hsv);
        } catch (RuntimeException unreadable) {
            return 0;
        }
    }
}
