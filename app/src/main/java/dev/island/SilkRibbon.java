package dev.island;

import android.content.Context;
import android.graphics.*;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

/**
 * Project a pleated strip between two spline rails. Far end first, so the near fold occludes the
 * return. The pre-lit UV map is shared by the previews and swatches.
 */
final class SilkRibbon extends View {
    static final String MATERIAL = "silk_material";
    static final String[] NAMES = {"Silk", "Pearl", "Cobalt", "Onyx"};
    private static final int U = 117, V = 6;
    private static final int[][] RAILS = {
        {-390, 360, -380, 980}, {-184, 470, -203, 950}, {0, 563, 0, 895}, {141, 520, 190, 786},
        {295, 350, 384, 662}, {441, 249, 525, 430}, {543, 281, 662, 339}, {561, 373, 723, 422},
        {493, 459, 678, 526}, {453, 577, 581, 653}, {440, 702, 565, 798}, {510, 760, 654, 850},
        {630, 693, 756, 804}, {784, 557, 867, 757}, {985, 487, 998, 764}, {1200, 559, 1200, 810}
    };
    private static Bitmap texture;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float[] mesh = new float[2 * (U + 1) * (V + 1)];
    private final Rect visible = new Rect();
    private final boolean corner;
    private boolean running;
    private long start;
    private float phase, initialPhase;
    private int mode;

    SilkRibbon(Context c, boolean corner) {
        super(c);
        this.corner = corner;
        if (texture == null)
            texture = BitmapFactory.decodeResource(getResources(), R.drawable.silk_weave);
        material(IslandConfig.prefs(c).getInt(MATERIAL, 0));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void material(int index) {
        float[] matrix = null;
        if (index == 1)
            matrix = new float[] {.52f, .22f, 0, 99, .52f, .22f, 0, 99, .52f, .22f, 0, 99};
        if (index == 2) matrix = new float[] {.01f, .6f, 0, 0, .14f, .62f, 0, 0, .84f, .42f, 0, 3};
        if (index == 3)
            matrix = new float[] {.13f, .48f, 0, -11, .13f, .48f, 0, -11, .13f, .48f, 0, -10};
        if (matrix == null) paint.setColorFilter(null);
        else {
            float[] m = new float[20];
            for (int i = 0; i < 3; i++) {
                System.arraycopy(matrix, i * 4, m, i * 5, 3);
                m[i * 5 + 4] = matrix[i * 4 + 3];
            }
            m[18] = 1;
            paint.setColorFilter(new ColorMatrixColorFilter(m));
        }
        invalidate();
    }

    void play(int kind) {
        initialPhase = phase;
        mode = kind;
        start = SystemClock.uptimeMillis();
        running =
                kind >= 0
                        && Silk.motion(getContext())
                        && !getContext().getSystemService(PowerManager.class).isPowerSaveMode();
        invalidate();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) play(mode);
        else running = false;
    }

    private static float spline(float s, int axis) {
        int k = Math.min((int) s, 13);
        float t = s - k;
        int a = RAILS[k - 1][axis],
                b = RAILS[k][axis],
                c = RAILS[k + 1][axis],
                d = RAILS[k + 2][axis];
        return b
                + .5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * b - 3 * c + d - a)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float elapsed = (SystemClock.uptimeMillis() - start) * .001f;
        float limit = corner ? 1.5f : 15f;
        if (running) phase = initialPhase + Math.min(elapsed, limit) * 1.36f;
        float ph = phase;
        if (corner) {
            canvas.translate(-1.52f * getWidth(), -1.35f * getHeight());
            canvas.scale(3.05f, 2.43f);
        }
        float sx = getWidth() / 852f, sy = getHeight() / 748f;
        for (int i = 0; i <= U; i++) {
            float s = 14f - i / 9f;
            float a = (float) Math.sin(ph - s * .65), b = (float) Math.cos(ph * .71 + s * .53);
            float beat = (float) Math.sin(elapsed * 6.283 - s * .53);
            float pulse = running && mode == 3 ? 12 * beat : 0;
            float x = spline(s, 0), y = spline(s, 1);
            float dx = spline(s, 2) - x, dy = spline(s, 3) - y;
            // Keep the inner curl connected through the turn.
            float overlap = Math.max(0, 1 - Math.abs(7 - s) / 2.5f);
            x -= 32 * overlap;
            dx += 32 * overlap;
            for (int j = 0; j <= V; j++) {
                float f = (float) j / V, curve = 4 * f * (1 - f);
                int p = 2 * (j * (U + 1) + i);
                mesh[p] = (x + f * dx + 21 * a + 14 * b + curve * 16 * b + pulse) * sx;
                float h =
                        y + f * dy + 19 * a + 12 * b + curve * 12 * a + (f - .5f) * 24 * b + pulse;
                mesh[p + 1] = (h - 188) * sy;
            }
        }
        canvas.drawBitmapMesh(texture, U, V, mesh, 0, null, 0, paint);
        if (running && elapsed < limit && getLocalVisibleRect(visible)) postInvalidateOnAnimation();
    }
}
