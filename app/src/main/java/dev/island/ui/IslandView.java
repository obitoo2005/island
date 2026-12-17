package dev.island.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.Locale;

import dev.island.Prefs;

/**
 * Draws the island. Its window never moves or resizes while it animates: every shape change is a
 * spring evaluated on the display's own frame clock, and content cross-fades through a blur.
 */
final class IslandView extends View {
    static final int HIDDEN = 0;
    static final int IDLE = 1;
    static final int COMPACT = 2;
    static final int WIDE = 3;
    static final int EXPANDED = 4;
    private static final int MINIMAL = 5;

    static final int PART_NONE = 0;
    static final int PART_ISLAND = 1;
    static final int PART_BUBBLE = 2;

    interface Callbacks {
        /** Targets changed: the window may need to grow and the touch region must follow. */
        void onTargetsChanged();

        /** Every spring and transition has come to rest. */
        void onSettled();
    }

    /** Island geometry in pixels. {@code s} converts Apple points into pixels for this phone. */
    /** Extra height of the expanded player when the track has synced lyrics. */
    private static final float LYRIC_ROW = 28f;
    /** Kira's default expansion time: 160 ms plus 35 percent of 600 ms. */
    private static final float KIRA_SECONDS = 0.37f;

    /** Turn of the vinyl-style artwork, in degrees. */
    private float vinylAngle;
    private long vinylLast;

    static final class Metrics {
        float s;
        float cx;
        float top;
        float h;
        float idleW;
        float compactW;
        float wideW;
        float expandedW;
        float expandedRadius;
        float gap;
        /** A thin light edge, so the island stays visible on dark wallpapers. */
        boolean outline;
        /** One of {@link Prefs#MOTION_LIVELY}, {@link Prefs#MOTION_SMOOTH} or {@link Prefs#MOTION_CALM}. */
        String motion = Prefs.MOTION_LIVELY;
        /** The capsule's fill. */
        int color = 0xff000000;
        /** A soft shadow under the capsule. */
        boolean shadow;
        /** Round, spinning artwork in the expanded player. */
        boolean vinyl;
        /** Liquid Glass: a see-through capsule with a sheen and a light edge. */
        boolean glass;
    }

    static final class Hit {
        static final int PLAIN = 0;
        static final int CIRCLE = 1;
        static final int PILL = 2;
        /** The playback bar: dragging along it seeks. */
        static final int SEEK = 3;

        final RectF rect;
        final IslandItem.Action action;
        final int style;
        final int glyph;
        final int background;
        final int foreground;
        String label = "";
        /** The app's own picture for the button, drawn instead of {@link #glyph}. */
        Drawable icon;
        /** Color of a pill's words when it differs from its symbol's; 0 to use {@link #foreground}. */
        int labelColor;

        Hit(RectF rect, IslandItem.Action action, int style, int glyph, int background, int foreground) {
            this.rect = rect;
            this.action = action;
            this.style = style;
            this.glyph = glyph;
            this.background = background;
            this.foreground = foreground;
        }

        /** Where {@code x} falls along the hit, from 0 at its left edge to 1 at its right. */
        float fraction(float x) {
            return rect.width() <= 0f ? 0f : clamp((x - rect.left) / rect.width());
        }
    }

    private static final class Layer {
        IslandItem item;
        final int mode;
        final RectF frame = new RectF();
        final long born;
        final long delay;
        long dying = -1;
        float alphaAtDeath = 1f;
        RenderNode node;
        String title = "";
        String subtitle = "";
        String trailing = "";
        final ArrayList<Hit> hits = new ArrayList<>(4);
        float wave;
        Bitmap shaderSource;
        BitmapShader shader;
        long clockSecond = Long.MIN_VALUE;
        String clockText = "";

        Layer(IslandItem item, int mode, RectF frame, long born, long delay) {
            this.item = item;
            this.mode = mode;
            this.frame.set(frame);
            this.born = born;
            this.delay = delay;
            wave = item != null && item.playing ? 1f : 0f;
        }
    }

    private static final int ORANGE = 0xffff9f0a;
    private static final int GREEN = 0xff30d158;
    private static final int RED = 0xffff453a;
    private static final int BLUE = 0xff0a84ff;
    private static final int PINK = 0xffff375f;
    private static final int WHITE = 0xffffffff;
    private static final int SECONDARY = 0x99ebebf5;
    private static final int BUTTON = 0xff2c2c2e;
    private static final int CLOSE_BUTTON = 0xff3a3a3c;
    private static final int TRACK = 0x3debebf5;
    private static final int YELLOW = 0xffffd60a;
    private static final int CALIBRATION = 0xffff3b30;
    private static final int EDGE = 0x47ffffff;
    private static final IslandItem.Action SEEKING =
            new IslandItem.Action("Seek", IslandItem.Action.DEFAULT, null, null);
    private static final long FADE_IN = 330;
    private static final long FADE_OUT = 150;

    private final Callbacks callbacks;
    private final Glyphs glyphs = new Glyphs();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint label = text(600, false);
    private final TextPaint body = text(400, false);
    private final TextPaint digits = text(600, true);
    private final TextPaint large = text(500, true);
    private final Path clip = new Path();
    private final Path round = new Path();
    private final RenderNode contentNode = new RenderNode("island");
    private final Outline outline = new Outline();
    private final Path goo = new Path();
    private final RectF shape = new RectF();
    private final RectF box = new RectF();
    private final Matrix matrix = new Matrix();
    private final Runnable refresh = this::invalidate;
    private final Choreographer.FrameCallback tick = frameTimeNanos -> {
        frameQueued = false;
        vsync = frameTimeNanos;
        invalidate();
    };
    private boolean frameQueued;
    private long vsync;
    private final Runnable settle = this::notifySettled;

    private final Spring width = new Spring(0f, 0.2f);
    private final Spring height = new Spring(0f, 0.2f);
    private final Spring opacity = new Spring(0f, 0.002f);
    private final Spring press = new Spring(1f, 0.0004f);
    private final Spring stretchX = new Spring(0f, 0.2f);
    private final Spring stretchY = new Spring(0f, 0.2f);
    private final Spring bubbleX = new Spring(0f, 0.2f);
    private final Spring bubbleD = new Spring(0f, 0.2f);
    private final Spring bubblePress = new Spring(1f, 0.0004f);
    private final Spring[] springs = {width, height, opacity, press, stretchX, stretchY, bubbleX,
            bubbleD, bubblePress};

    private final ArrayList<Layer> layers = new ArrayList<>(3);
    private final RectF targetIsland = new RectF();
    private final RectF targetBubble = new RectF();
    private Metrics m;
    private Layer bubbleLayer;
    private IslandItem primary;
    private IslandItem secondary;
    private int mode = HIDDEN;
    private long lastFrame;
    private boolean settled = true;
    private float durationScale = 1f;
    private IslandItem.Action pressedAction;
    private boolean calibrating;
    private float scrub = -1f;

    IslandView(Context context, Callbacks callbacks) {
        super(context);
        this.callbacks = callbacks;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        configureSprings(HIDDEN, COMPACT);
        stretchX.configure(0.4f, 0.55f);
        stretchY.configure(0.4f, 0.55f);
        bubbleX.configure(0.52f, 0.7f);
        bubbleD.configure(0.52f, 0.74f);
    }

    private static TextPaint text(int weight, boolean tabular) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        if (tabular) {
            paint.setFontFeatureSettings("tnum");
        }
        return paint;
    }

    // ---------------------------------------------------------------- scene

    int mode() {
        return mode;
    }

    RectF targetIsland() {
        return targetIsland;
    }

    RectF targetBubble() {
        return targetBubble;
    }

    /** Installs new geometry and jumps straight to the current scene without animating. */
    void setMetrics(Metrics metrics) {
        m = metrics;
        IslandItem p = primary;
        IslandItem sec = secondary;
        int current = mode;
        primary = null;
        secondary = null;
        mode = HIDDEN;
        layers.clear();
        bubbleLayer = null;
        setScene(p, current, sec);
        snapAll();
    }

    void setScene(IslandItem nextPrimary, int nextMode, IslandItem nextSecondary) {
        if (m == null) {
            primary = nextPrimary;
            secondary = nextSecondary;
            mode = nextMode;
            return;
        }
        durationScale = Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        long now = SystemClock.uptimeMillis();
        int from = mode;
        boolean appearing = opacity.value < 0.05f && nextMode != HIDDEN;
        configureSprings(from, nextMode);
        if (appearing) {
            width.snap(m.idleW * 0.5f);
            height.snap(m.h * 0.7f);
            stretchX.snap(0f);
            stretchY.snap(0f);
        }
        width.target = widthFor(nextMode);
        height.target = heightFor(nextMode, nextPrimary);
        opacity.target = nextMode == HIDDEN ? 0f : 1f;
        float tw = width.target;
        targetIsland.set(m.cx - tw / 2f, m.top, m.cx + tw / 2f, m.top + height.target);

        Layer top = liveLayer();
        boolean showsContent = nextPrimary != null && nextMode != HIDDEN && nextMode != IDLE;
        if (top != null && showsContent && top.mode == nextMode
                && IslandItem.same(top.item, nextPrimary)) {
            top.item = nextPrimary;
            top.frame.set(targetIsland);
            prepare(top);
        } else {
            for (Layer layer : layers) {
                if (layer.dying < 0) {
                    layer.alphaAtDeath = entrance(layer, now);
                    layer.dying = now;
                }
            }
            if (showsContent) {
                long delay;
                if (appearing) {
                    delay = 110;
                } else if (nextMode == EXPANDED) {
                    delay = 55;
                } else if (from == EXPANDED) {
                    delay = 120;
                } else {
                    delay = 70;
                }
                Layer layer = new Layer(nextPrimary, nextMode, targetIsland, now, delay);
                prepare(layer);
                layers.add(layer);
            }
        }
        primary = nextPrimary;
        mode = nextMode;

        boolean showBubble = nextSecondary != null && (nextMode == COMPACT || nextMode == WIDE);
        if (showBubble) {
            float center = m.cx + tw / 2f + m.gap + m.h / 2f;
            if (bubbleD.value < 0.5f) {
                bubbleX.snap(m.cx + width.value / 2f - m.h / 2f);
                bubbleD.snap(m.h * 0.45f);
            }
            bubbleX.target = center;
            bubbleD.target = m.h;
            targetBubble.set(center - m.h / 2f, m.top, center + m.h / 2f, m.top + m.h);
            if (bubbleLayer == null || !IslandItem.same(bubbleLayer.item, nextSecondary)) {
                bubbleLayer = new Layer(nextSecondary, MINIMAL, targetBubble, now, 0);
            } else {
                bubbleLayer.item = nextSecondary;
            }
        } else {
            bubbleX.target = m.cx + tw / 2f - m.h / 2f;
            bubbleD.target = 0f;
            targetBubble.setEmpty();
        }
        secondary = showBubble ? nextSecondary : null;
        if (durationScale <= 0f) {
            snapAll();
        }
        settled = false;
        kick();
        callbacks.onTargetsChanged();
    }

    private void configureSprings(int from, int to) {
        float response;
        float damping;
        if (to == EXPANDED) {
            response = 0.5f;
            damping = 0.72f;
        } else if (from == EXPANDED) {
            response = 0.45f;
            damping = 0.84f;
        } else if (to == HIDDEN) {
            response = 0.36f;
            damping = 1f;
        } else if (from == HIDDEN) {
            response = 0.52f;
            damping = 0.68f;
        } else {
            response = 0.48f;
            damping = 0.74f;
        }
        String motion = m == null ? Prefs.MOTION_LIVELY : m.motion;
        if (Prefs.MOTION_SMOOTH.equals(motion)) {
            // Less overshoot, same speed.
            damping = Math.min(1f, damping + 0.14f);
        } else if (Prefs.MOTION_CALM.equals(motion)) {
            // No bounce at all, and a little slower.
            damping = 1f;
            response *= 1.15f;
        }
        if (Prefs.MOTION_KIRA.equals(motion)) {
            // Kira's timing: a 370 ms ease on cubic-bezier(0.18, 0, 0.22, 1), with no spring.
            width.tween(KIRA_SECONDS, 0.18f, 0f, 0.22f, 1f);
            height.tween(KIRA_SECONDS, 0.18f, 0f, 0.22f, 1f);
            opacity.configure(to == HIDDEN ? 0.3f : 0.2f, 1f);
            return;
        }
        width.configure(response, damping);
        height.configure(response, Math.min(1f, damping + 0.04f));
        opacity.configure(to == HIDDEN ? 0.3f : 0.2f, 1f);
    }

    private float widthFor(int target) {
        switch (target) {
            case IDLE: return m.idleW;
            case COMPACT: return m.compactW;
            case WIDE: return m.wideW;
            case EXPANDED: return m.expandedW;
            default: return m.idleW * 0.5f;
        }
    }

    private float heightFor(int target, IslandItem item) {
        if (target == HIDDEN) {
            return m.h * 0.7f;
        }
        if (target != EXPANDED || item == null) {
            return m.h;
        }
        float s = m.s;
        if (IslandItem.MEDIA.equals(item.kind)) {
            return (item.lyrics != null ? 168f + LYRIC_ROW : 168f) * s;
        }
        if (IslandItem.TIMER.equals(item.kind)) {
            return 88f * s;
        }
        if (IslandItem.DASHBOARD.equals(item.kind)) {
            return (20f + 80f + (item.actions.isEmpty() ? 0f : 54f) + (item.shortcuts.isEmpty() ? 0f : 48f) + 8f) * s;
        }
        if (IslandItem.TORCH.equals(item.kind)) {
            return (18f + 56f + 18f) * s;
        }
        if (IslandItem.ALARM.equals(item.kind) && item.total > 0) {
            return (20f + 92f + 20f) * s;
        }
        if (IslandItem.MESSAGE.equals(item.kind)) {
            return (18f + 66f + 18f + (item.actions.isEmpty() ? 0f : 14f + 42f)) * s;
        }
        float h = 18f + 46f + 18f;
        if (item.progress >= 0 || item.indeterminate) {
            h += 18f;
        }
        if (!item.actions.isEmpty()) {
            h += 14f + 42f;
        }
        return h * s;
    }

    private void snapAll() {
        for (Spring spring : springs) {
            spring.snap(spring.target);
        }
        for (int i = layers.size() - 1; i >= 0; i--) {
            if (layers.get(i).dying >= 0) {
                layers.remove(i);
            }
        }
        if (bubbleD.target == 0f) {
            bubbleLayer = null;
        }
        lastFrame = 0;
        invalidate();
    }

    private Layer liveLayer() {
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer layer = layers.get(i);
            if (layer.dying < 0) {
                return layer;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- input feedback

    void setPressedPart(int part) {
        boolean island = part == PART_ISLAND && mode != EXPANDED && mode != HIDDEN;
        boolean bubble = part == PART_BUBBLE;
        press.configure(island ? 0.2f : 0.38f, island ? 0.7f : 0.5f);
        press.target = island ? (mode == IDLE ? 1.07f : 1.045f) : 1f;
        bubblePress.configure(bubble ? 0.2f : 0.38f, bubble ? 0.7f : 0.5f);
        bubblePress.target = bubble ? 1.1f : 1f;
        kick();
    }

    void setPressedAction(IslandItem.Action action) {
        if (pressedAction != action) {
            pressedAction = action;
            invalidate();
        }
    }

    /** Paints the island red while its position and size are being adjusted. */
    void setCalibrating(boolean on) {
        if (calibrating != on) {
            calibrating = on;
            invalidate();
        }
    }

    /** Shows where playback would move to while a finger drags along the bar; -1 for none. */
    void setScrub(float fraction) {
        if (scrub != fraction) {
            scrub = fraction;
            invalidate();
        }
    }

    /** Rubber-bands the island toward the finger, like dragging it on an iPhone. */
    void setDrag(float dx, float dy) {
        if (m == null) {
            return;
        }
        float limit = 15f * m.s;
        stretchX.configure(0.1f, 1f);
        stretchY.configure(0.1f, 1f);
        if (mode == EXPANDED) {
            stretchX.target = rubber(dx, limit * 0.4f);
            stretchY.target = dy < 0 ? rubber(dy, limit * 1.6f) : rubber(dy, limit * 0.3f);
        } else {
            stretchX.target = rubber(dx, limit);
            stretchY.target = dy > 0 ? rubber(dy, limit) : rubber(dy, limit * 0.25f);
        }
        kick();
    }

    void releaseDrag() {
        stretchX.configure(0.42f, 0.5f);
        stretchY.configure(0.42f, 0.55f);
        stretchX.target = 0f;
        stretchY.target = 0f;
        kick();
    }

    private static float rubber(float distance, float limit) {
        float magnitude = Math.abs(distance);
        float result = limit * (1f - 1f / (magnitude / limit * 0.55f + 1f));
        return Math.signum(distance) * result;
    }

    Hit hitTest(float x, float y) {
        Layer layer = liveLayer();
        if (layer == null || layer.mode != EXPANDED) {
            return null;
        }
        for (Hit hit : layer.hits) {
            if (hit.action != null && hit.rect.contains(x, y)) {
                return hit;
            }
        }
        return null;
    }

    boolean bubbleContains(float x, float y) {
        if (targetBubble.isEmpty()) {
            return false;
        }
        return x >= targetBubble.left - m.gap / 2f && x <= targetBubble.right + m.gap
                && y <= targetBubble.bottom + m.gap;
    }

    /** Window height that holds the island through its current motion. */
    int requiredHeight() {
        if (m == null) {
            return 1;
        }
        float h = Math.max(height.value + Math.max(0f, stretchY.value), height.target);
        return (int) Math.ceil(m.top + h * 1.1f + 20f * m.s);
    }

    /**
     * Window height that fits the tallest expanded layout. Resizing a window costs tens of
     * milliseconds, so the island's window is sized once when it appears and then left alone.
     */
    int maximumHeight() {
        if (m == null) {
            return 1;
        }
        float tallest = Math.max(168f + LYRIC_ROW, 20f + 80f + 54f + 48f + 8f);
        return (int) Math.ceil(m.top + tallest * m.s * 1.1f + 20f * m.s);
    }

    // ---------------------------------------------------------------- frame loop

    private void kick() {
        removeCallbacks(refresh);
        nextFrame();
    }

    /** Draws on the next vsync and records its timestamp, exactly as Android's animators do. */
    private void nextFrame() {
        if (!frameQueued) {
            frameQueued = true;
            Choreographer.getInstance().postFrameCallback(tick);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(refresh);
        Choreographer.getInstance().removeFrameCallback(tick);
        frameQueued = false;
        lastFrame = 0;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (m == null) {
            return;
        }
        long frame = vsync != 0 ? vsync : System.nanoTime();
        vsync = 0;
        double dt = lastFrame == 0 ? 1.0 / 120.0
                : Math.max(0.0, Math.min(0.05, (frame - lastFrame) / 1e9));
        lastFrame = frame;
        if (durationScale > 0f) {
            dt /= durationScale;
        }
        long now = frame / 1_000_000L;
        boolean moving = false;
        for (Spring spring : springs) {
            moving |= spring.step(dt);
        }
        moving |= advanceLayers(now, (float) dt);
        if (bubbleLayer != null && bubbleD.target == 0f && bubbleD.value < 0.5f) {
            bubbleLayer = null;
        }

        drawScene(canvas, now);

        if (moving) {
            nextFrame();
        } else {
            lastFrame = 0;
            if (!settled) {
                settled = true;
                // Window changes must not happen inside this window's own draw pass.
                post(settle);
            }
            scheduleRefresh();
        }
    }

    private void notifySettled() {
        if (settled) {
            callbacks.onSettled();
        }
    }

    private boolean advanceLayers(long now, float dt) {
        boolean busy = false;
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer layer = layers.get(i);
            if (layer.dying >= 0) {
                if (now - layer.dying >= FADE_OUT) {
                    layers.remove(i);
                    continue;
                }
                busy = true;
            } else if (now - layer.born - layer.delay < FADE_IN) {
                busy = true;
            }
            busy |= smoothWave(layer, dt);
            if (layer.item != null && IslandItem.RINGER.equals(layer.item.kind)
                    && now - layer.born < 1100) {
                busy = true;
            }
        }
        if (bubbleLayer != null) {
            busy |= smoothWave(bubbleLayer, dt);
        }
        return busy;
    }

    private static boolean smoothWave(Layer layer, float dt) {
        float target = layer.item != null && layer.item.playing ? 1f : 0f;
        if (Math.abs(target - layer.wave) < 0.01f) {
            layer.wave = target;
            return false;
        }
        layer.wave += (target - layer.wave) * Math.min(1f, dt * 9f);
        return true;
    }

    private void scheduleRefresh() {
        removeCallbacks(refresh);
        if (!isAttachedToWindow() || mode == HIDDEN) {
            return;
        }
        long elapsed = SystemClock.elapsedRealtime();
        long delay = Long.MAX_VALUE;
        for (Layer layer : layers) {
            delay = Math.min(delay, refreshDelay(layer.item, layer.mode, elapsed));
        }
        if (bubbleLayer != null && bubbleD.target > 0f) {
            delay = Math.min(delay, refreshDelay(bubbleLayer.item, MINIMAL, elapsed));
        }
        if (delay != Long.MAX_VALUE) {
            postDelayed(refresh, Math.max(16L, delay));
        }
    }

    private static long refreshDelay(IslandItem item, int layerMode, long elapsed) {
        if (item == null) {
            return Long.MAX_VALUE;
        }
        long delay = Long.MAX_VALUE;
        if (IslandItem.MEDIA.equals(item.kind) && item.playing && layerMode != WIDE) {
            delay = 33L;
        }
        if (IslandItem.RECORDING.equals(item.kind) && layerMode != WIDE) {
            // The red dot breathes.
            delay = 50L;
        }
        if (IslandItem.DASHBOARD.equals(item.kind)) {
            long wall = System.currentTimeMillis();
            delay = Math.min(delay, 60_000L - wall % 60_000L + 20L);
        }
        if (IslandItem.ALARM.equals(item.kind) && layerMode == EXPANDED && item.total > 0) {
            delay = Math.min(delay, 30_000L);
        }
        if (item.hasClock() && (layerMode == COMPACT || layerMode == EXPANDED)) {
            long ms = item.countDown ? item.clockBase - elapsed : elapsed - item.clockBase;
            long within = Math.floorMod(ms, 1000L);
            long next = item.countDown ? (within == 0 ? 1000L : within) : 1000L - within;
            delay = Math.min(delay, next + 4L);
        }
        return delay;
    }

    // ---------------------------------------------------------------- drawing

    private void drawScene(Canvas canvas, long now) {
        float alpha = clamp(opacity.value);
        float w = Math.max(0f, width.value);
        float left = m.cx - w / 2f + Math.min(0f, stretchX.value);
        float right = m.cx + w / 2f + Math.max(0f, stretchX.value);
        float bottom = m.top + Math.max(1f, height.value + stretchY.value);
        shape.set(left, m.top, right, bottom);
        float radius = Math.min(shape.height() / 2f, m.expandedRadius);

        if (bubbleLayer != null && bubbleD.value > 0.5f && alpha > 0.002f) {
            drawBubble(canvas, now, alpha, right);
        }
        if (alpha <= 0.002f) {
            return;
        }
        int save = canvas.save();
        float scale = press.value;
        if (scale != 1f) {
            canvas.scale(scale, scale, shape.centerX(), shape.centerY());
        }
        fill.setColor(calibrating ? CALIBRATION : m.color);
        fill.setAlpha(Math.round((calibrating ? 255f : Color.alpha(m.color)) * alpha));
        if (m.shadow && !calibrating) {
            fill.setShadowLayer(10f * m.s, 0f, 3f * m.s, Math.round(110f * alpha) << 24);
        }
        canvas.drawRoundRect(shape, radius, radius, fill);
        fill.clearShadowLayer();
        if (m.glass && !calibrating) {
            glassSheen(canvas, shape, radius, alpha);
        }
        if (!layers.isEmpty()) {
            if (canvas.isHardwareAccelerated()) {
                // A rounded-rect outline clip is a GPU fast path; an arbitrary clip path is not.
                int nodeLeft = (int) Math.floor(shape.left);
                int nodeTop = (int) Math.floor(shape.top);
                int nodeRight = (int) Math.ceil(shape.right);
                int nodeBottom = (int) Math.ceil(shape.bottom);
                contentNode.setPosition(nodeLeft, nodeTop, nodeRight, nodeBottom);
                outline.setRoundRect(0, 0, nodeRight - nodeLeft, nodeBottom - nodeTop, radius);
                contentNode.setOutline(outline);
                contentNode.setClipToOutline(true);
                RecordingCanvas recording = contentNode.beginRecording();
                try {
                    recording.translate(-nodeLeft, -nodeTop);
                    for (int i = 0; i < layers.size(); i++) {
                        drawLayer(recording, layers.get(i), now, alpha);
                    }
                } finally {
                    contentNode.endRecording();
                }
                canvas.drawRenderNode(contentNode);
            } else {
                clip.rewind();
                clip.addRoundRect(shape, radius, radius, Path.Direction.CW);
                canvas.clipPath(clip);
                for (int i = 0; i < layers.size(); i++) {
                    drawLayer(canvas, layers.get(i), now, alpha);
                }
            }
        }
        canvas.restoreToCount(save);
        if (m.outline) {
            save = canvas.save();
            if (scale != 1f) {
                canvas.scale(scale, scale, shape.centerX(), shape.centerY());
            }
            float half = 0.5f * m.s;
            box.set(shape.left + half, shape.top + half, shape.right - half, shape.bottom - half);
            line.setStrokeWidth(1f * m.s);
            paint(line, EDGE, alpha);
            canvas.drawRoundRect(box, radius - half, radius - half, line);
            canvas.restoreToCount(save);
        }
    }

    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float sheenTop = Float.NaN;
    private float sheenBottom = Float.NaN;

    /** Liquid Glass: light falling from the top of the capsule, and a bright rim. */
    private void glassSheen(Canvas canvas, RectF shape, float radius, float alpha) {
        if (shape.top != sheenTop || shape.bottom != sheenBottom) {
            sheenTop = shape.top;
            sheenBottom = shape.bottom;
            sheen.setShader(new LinearGradient(0f, shape.top, 0f, shape.top + Math.min(shape.height(), 36f * m.s),
                    0x40ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        }
        sheen.setAlpha(Math.round(255f * alpha));
        canvas.drawRoundRect(shape, radius, radius, sheen);
        float half = 0.5f * m.s;
        box.set(shape.left + half, shape.top + half, shape.right - half, shape.bottom - half);
        line.setStrokeWidth(1f * m.s);
        paint(line, 0x52ffffff, alpha);
        canvas.drawRoundRect(box, radius - half, radius - half, line);
    }

    private void drawBubble(Canvas canvas, long now, float alpha, float islandRight) {
        float d = bubbleD.value * bubblePress.value;
        float cx = bubbleX.value;
        float cy = m.top + m.h / 2f;
        fill.setColor(m.color);
        fill.setAlpha(Math.round(Color.alpha(m.color) * alpha));
        canvas.drawCircle(cx, cy, d / 2f, fill);
        if (m.outline) {
            line.setStrokeWidth(1f * m.s);
            paint(line, EDGE, alpha * clamp(bubbleD.value / m.h));
            canvas.drawCircle(cx, cy, d / 2f - 0.5f * m.s, line);
            fill.setColor(m.color);
            fill.setAlpha(Math.round(Color.alpha(m.color) * alpha));
            fill.setAlpha(Math.round(255f * alpha));
        }

        // The liquid neck that stretches and snaps as the bubble separates from the island.
        float gap = (cx - d / 2f) - islandRight;
        // The neck snaps just before the bubble reaches its resting gap, as on iPhone.
        float reach = m.gap * 0.9f;
        if (mode != EXPANDED && gap < reach && d > m.h * 0.3f) {
            float k = 1f - Math.max(0f, gap) / reach;
            float neck = (m.h / 2f) * 0.92f * k * k;
            float x1 = islandRight - m.h * 0.3f;
            float x2 = cx - d * 0.18f;
            if (neck > 0.6f && x2 > x1) {
                float a1 = Math.min(height.value, m.h) / 2f * 0.95f;
                float a2 = d / 2f * 0.95f;
                float mid = (x1 + x2) / 2f;
                goo.rewind();
                goo.moveTo(x1, cy - a1);
                goo.quadTo(mid, cy - neck, x2, cy - a2);
                goo.lineTo(x2, cy + a2);
                goo.quadTo(mid, cy + neck, x1, cy + a1);
                goo.close();
                canvas.drawPath(goo, fill);
            }
        }
        float contentAlpha = clamp((bubbleD.value / m.h - 0.55f) / 0.45f) * alpha;
        if (contentAlpha > 0.003f) {
            drawMinimal(canvas, bubbleLayer, cx, cy, d, contentAlpha, now);
        }
    }

    /** Opacity of a layer's entrance at {@code now}. */
    private static float entrance(Layer layer, long now) {
        float p = clamp((now - layer.born - layer.delay) / (float) FADE_IN);
        return 1f - (1f - p) * (1f - p) * (1f - p);
    }

    private void drawLayer(Canvas canvas, Layer layer, long now, float alpha) {
        float a;
        float blur;
        float scale;
        if (layer.dying >= 0) {
            float p = clamp((now - layer.dying) / (float) FADE_OUT);
            a = (1f - p) * layer.alphaAtDeath;
            blur = p * 8f * m.s;
            scale = 1f - 0.05f * p;
        } else {
            float e = entrance(layer, now);
            a = e;
            blur = (1f - e) * 9f * m.s;
            scale = 0.92f + 0.08f * e;
        }
        a *= alpha;
        if (a <= 0.003f) {
            return;
        }
        RectF f = layer.frame;
        float pivotY = f.top + Math.min(f.height(), m.h) / 2f;
        if (blur > 0.6f && canvas.isHardwareAccelerated()) {
            if (layer.node == null) {
                layer.node = new RenderNode("island-content");
            }
            RenderNode node = layer.node;
            // Blur only the island's own bounds, not the whole window: far less GPU work per frame.
            float pad = blur * 2f + 2f;
            int left = (int) Math.floor(f.left - pad);
            int top = (int) Math.floor(f.top - pad);
            node.setPosition(left, top, (int) Math.ceil(f.right + pad), (int) Math.ceil(f.bottom + pad));
            RecordingCanvas recording = node.beginRecording();
            try {
                recording.translate(-left, -top);
                drawContent(recording, layer, 1f, now);
            } finally {
                node.endRecording();
            }
            node.setAlpha(a);
            node.setPivotX(f.centerX() - left);
            node.setPivotY(pivotY - top);
            node.setScaleX(scale);
            node.setScaleY(scale);
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL));
            canvas.drawRenderNode(node);
        } else {
            if (layer.node != null) {
                layer.node.discardDisplayList();
                layer.node = null;
            }
            int save = canvas.save();
            if (scale != 1f) {
                canvas.scale(scale, scale, f.centerX(), pivotY);
            }
            drawContent(canvas, layer, a, now);
            canvas.restoreToCount(save);
        }
    }

    private void drawContent(Canvas canvas, Layer layer, float a, long now) {
        if (layer.item == null) {
            return;
        }
        switch (layer.mode) {
            case COMPACT:
                drawCompact(canvas, layer, a, now);
                break;
            case WIDE:
                drawWide(canvas, layer, a);
                break;
            case EXPANDED:
                String kind = layer.item.kind;
                if (IslandItem.MEDIA.equals(kind)) {
                    drawExpandedMedia(canvas, layer, a, now);
                } else if (IslandItem.TIMER.equals(kind)) {
                    drawExpandedTimer(canvas, layer, a);
                } else if (IslandItem.MESSAGE.equals(kind)) {
                    drawExpandedMessage(canvas, layer, a);
                } else if (IslandItem.TORCH.equals(kind)) {
                    drawExpandedTorch(canvas, layer, a);
                } else if (IslandItem.DASHBOARD.equals(kind)) {
                    drawExpandedDashboard(canvas, layer, a);
                } else if (IslandItem.ALARM.equals(kind) && layer.item.total > 0) {
                    drawExpandedAlarm(canvas, layer, a);
                } else {
                    drawExpandedActivity(canvas, layer, a);
                }
                for (Hit hit : layer.hits) {
                    drawHit(canvas, hit, a);
                }
                break;
            default:
                break;
        }
    }

    private void drawCompact(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float cy = f.centerY();
        float size = 23f * s;
        float inset = (f.height() - size) / 2f + 2.5f * s;
        float x = f.left + inset;
        float y = cy - size / 2f;
        int accent = accent(item);
        switch (item.kind) {
            case IslandItem.MEDIA:
                artwork(canvas, layer, x, y, size, 6.5f * s, a);
                break;
            case IslandItem.TIMER:
                glyphs.draw(canvas, Glyphs.TIMER, x, y, size, accent, a);
                break;
            case IslandItem.CALL:
            case IslandItem.MESSAGE:
                person(canvas, item, x, y, size, accent, a);
                break;
            case IslandItem.RINGER:
                drawBell(canvas, layer, x, y, size, accent, a, now);
                break;
            case IslandItem.RECORDING:
                recordingDot(canvas, x + size / 2f, cy, size * 0.32f, a, now);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }

        float right = f.right - inset;
        label.setTextSize(15f * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (IslandItem.MEDIA.equals(item.kind)) {
            wave(canvas, layer, right - 10f * s, cy, 20f * s, 15f * s, 5, accent, a, now);
        } else if (item.hasClock()) {
            digits.setTextSize(15f * s);
            paint(digits, accent, a);
            digits.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock(layer), right, base, digits);
        } else if (IslandItem.PROGRESS.equals(item.kind) && (item.progress >= 0 || item.indeterminate)) {
            ring(canvas, right - 10f * s, cy, 8.5f * s, item.indeterminate ? 0.3f : item.progress / 100f,
                    accent, a);
        } else if (!layer.trailing.isEmpty()) {
            paint(label, accent, a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.trailing, right, base, label);
        }
    }

    private void drawBell(Canvas canvas, Layer layer, float x, float y, float size, int color, float a,
            long now) {
        float t = (now - layer.born) / 1000f;
        float angle = 0f;
        if (layer.item.level != 0 && t >= 0f && t < 1.1f) {
            angle = (float) (22.0 * Math.exp(-t * 4.5) * Math.sin(t * 2.0 * Math.PI * 5.5));
        }
        int save = canvas.save();
        canvas.rotate(angle, x + size / 2f, y + size * 0.18f);
        glyphs.draw(canvas, layer.item.level == 0 ? Glyphs.BELL_SLASH : Glyphs.BELL, x, y, size, color, a);
        canvas.restoreToCount(save);
    }

    private void drawWide(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float cy = f.centerY();
        float inset = 16f * s;
        label.setTextSize(15f * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (IslandItem.CHARGING.equals(item.kind)) {
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(layer.title, f.left + inset, base, label);
            if (!layer.subtitle.isEmpty()) {
                body.setTextSize(15f * s);
                paint(body, SECONDARY, a);
                body.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(layer.subtitle, f.left + inset + label.measureText(layer.title) + 8f * s, base,
                        body);
            }
            float bw = 26f * s;
            float bh = 12.5f * s;
            float bx = f.right - inset - bw - 2.5f * s;
            battery(canvas, bx, cy - bh / 2f, bw, bh, item.level, accent(item), a);
            paint(label, accent(item), a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.trailing, bx - 6f * s, base, label);
            return;
        }
        float size = 23f * s;
        float x = f.left + (f.height() - size) / 2f + 2.5f * s;
        symbol(canvas, item, x, cy - size / 2f, size, item.symbol != 0 ? accent(item) : WHITE, a);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, x + size + 9f * s, base, label);
        body.setTextSize(15f * s);
        paint(body, accent(item) == WHITE ? SECONDARY : accent(item), a);
        body.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(layer.trailing, f.right - inset, base, body);
    }

    private void drawExpandedMedia(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        float size = 52f * s;
        float ax = f.left + p;
        float ay = f.top + p;
        if (m.vinyl) {
            if (item.playing && vinylLast != 0) {
                vinylAngle = (vinylAngle + (now - vinylLast) / 1000f * 40f) % 360f;
            }
            vinylLast = now;
            int turn = canvas.save();
            canvas.rotate(vinylAngle, ax + size / 2f, ay + size / 2f);
            artwork(canvas, layer, ax, ay, size, size / 2f, a);
            canvas.restoreToCount(turn);
            paint(fill, m.color, a);
            canvas.drawCircle(ax + size / 2f, ay + size / 2f, size * 0.09f, fill);
            line.setStrokeWidth(1f * s);
            paint(line, 0x33ffffff, a);
            canvas.drawCircle(ax + size / 2f, ay + size / 2f, size * 0.3f, line);
        } else {
            artwork(canvas, layer, ax, ay, size, 12f * s, a);
        }
        float tx = ax + size + 12f * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, ay + 22f * s, label);
        body.setTextSize(16f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, ay + 43f * s, body);
        wave(canvas, layer, f.right - p - 12f * s, ay + size / 2f, 24f * s, 22f * s, 5, accent(item), a, now);

        float py = ay + size + 24f * s;
        long duration = item.duration;
        boolean scrubbing = scrub >= 0f && layer.dying < 0 && duration > 0;
        long position = scrubbing ? (long) (scrub * duration) : position(item);
        digits.setTextSize(12f * s);
        paint(digits, SECONDARY, a);
        float tb = py + 4.2f * s;
        digits.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(format(position / 1000L), f.left + p, tb, digits);
        digits.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(duration > 0 ? "-" + format((duration - position + 999L) / 1000L) : "--:--",
                f.right - p, tb, digits);
        track(canvas, f.left + p + 44f * s, f.right - p - 44f * s, py, (scrubbing ? 10f : 6f) * s,
                duration > 0 ? position / (float) duration : 0f, scrubbing ? WHITE : 0xe6ffffff, a);
        if (item.lyrics != null) {
            String words = item.lyrics.at(position);
            if (words != null && !words.isEmpty()) {
                label.setTextSize(15f * s);
                paint(label, accent(item), a);
                label.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(fit(words, label, f.width() - 2f * p), f.centerX(), f.top + (168f + 14f) * s,
                        label);
            }
        }
    }

    private void drawExpandedTimer(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        int accent = accent(item);
        if (layer.hits.isEmpty()) {
            float d = 50f * s;
            box.set(f.left + p, f.centerY() - d / 2f, f.left + p + d, f.centerY() + d / 2f);
            paint(fill, (accent & 0x00ffffff) | 0x40000000, a);
            canvas.drawOval(box, fill);
            float g = d * 0.55f;
            glyphs.draw(canvas, Glyphs.TIMER, box.centerX() - g / 2f, box.centerY() - g / 2f, g, accent, a);
        }
        if (item.total > 0 && item.countDown && item.hasClock() && !layer.hits.isEmpty()) {
            // How much of the timer is left, as a ring around its pause button.
            RectF button = layer.hits.get(0).rect;
            long left = item.clockBase - SystemClock.elapsedRealtime();
            float r = button.width() / 2f + 4f * s;
            line.setStrokeWidth(3f * s);
            paint(line, TRACK, a);
            canvas.drawCircle(button.centerX(), button.centerY(), r, line);
            paint(line, accent, a);
            box.set(button.centerX() - r, button.centerY() - r, button.centerX() + r, button.centerY() + r);
            canvas.drawArc(box, -90f, 360f * clamp(left / (float) item.total), false, line);
        }
        label.setTextSize(15f * s);
        paint(label, accent, a);
        label.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(layer.title, f.right - p, f.top + p + 13f * s, label);
        if (item.hasClock()) {
            large.setTextSize(42f * s);
            paint(large, accent, a);
            large.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock(layer), f.right - p, f.bottom - p + 1f * s, large);
        } else {
            body.setTextSize(17f * s);
            paint(body, WHITE, a);
            body.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.subtitle, f.right - p, f.bottom - p - 4f * s, body);
        }
    }

    private void drawExpandedActivity(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p;
        int accent = accent(item);
        if (item.avatar != null) {
            person(canvas, item, ix, iy, size, accent, a);
        } else if (item.icon != null) {
            drawable(canvas, item.icon, ix, iy, size, a, 0);
        } else {
            box.set(ix, iy, ix + size, iy + size);
            paint(fill, (accent & 0x00ffffff) | 0x38000000, a);
            canvas.drawRoundRect(box, 13f * s, 13f * s, fill);
            float g = size * 0.56f;
            symbol(canvas, item, ix + (size - g) / 2f, iy + (size - g) / 2f, g, accent, a);
        }
        float tx = ix + size + 12f * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, iy + 20f * s, label);
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, iy + 40f * s, body);
        if (item.hasClock()) {
            digits.setTextSize(18f * s);
            paint(digits, accent, a);
            digits.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock(layer), f.right - p, iy + 20f * s, digits);
        } else if (IslandItem.CHARGING.equals(item.kind) && item.level >= 0) {
            float bw = 26f * s;
            float bh = 12.5f * s;
            battery(canvas, f.right - p - bw - 2.5f * s, iy + 14f * s - bh / 2f, bw, bh, item.level, accent, a);
        }
        if (item.progress >= 0 || item.indeterminate) {
            float y = iy + size + 18f * s - 3f * s;
            track(canvas, f.left + p, f.right - p, y, 6f * s,
                    item.indeterminate ? 0.3f : item.progress / 100f, accent, a);
        }
    }

    private void drawMinimal(Canvas canvas, Layer layer, float cx, float cy, float d, float a, long now) {
        IslandItem item = layer.item;
        if (item == null) {
            return;
        }
        float size = d * 0.6f;
        float x = cx - size / 2f;
        float y = cy - size / 2f;
        int accent = accent(item);
        switch (item.kind) {
            case IslandItem.MEDIA:
                if (layer.wave > 0.02f || item.artwork == null) {
                    wave(canvas, layer, cx, cy, size * 0.82f, size * 0.7f, 4, accent, a, now);
                } else {
                    artwork(canvas, layer, x, y, size, size / 2f, a);
                }
                break;
            case IslandItem.TIMER:
                glyphs.draw(canvas, Glyphs.TIMER, x, y, size, accent, a);
                break;
            case IslandItem.CALL:
            case IslandItem.MESSAGE:
                person(canvas, item, x, y, size, accent, a);
                break;
            case IslandItem.RECORDING:
                recordingDot(canvas, cx, cy, size * 0.36f, a, now);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }
    }

    private void drawHit(Canvas canvas, Hit hit, float a) {
        if (hit.style == Hit.SEEK) {
            return;
        }
        boolean pressed = hit.action != null && hit.action == pressedAction;
        float alpha = hit.action == null ? a * 0.3f : pressed ? a * 0.5f : a;
        RectF r = hit.rect;
        int save = canvas.save();
        if (pressed) {
            canvas.scale(0.92f, 0.92f, r.centerX(), r.centerY());
        }
        switch (hit.style) {
            case Hit.CIRCLE: {
                paint(fill, hit.background, alpha);
                canvas.drawOval(r, fill);
                float g = r.width() * 0.46f;
                mark(canvas, hit, r.centerX() - g / 2f, r.centerY() - g / 2f, g, alpha);
                break;
            }
            case Hit.PILL: {
                paint(fill, hit.background, alpha);
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
                label.setTextSize(15f * m.s);
                paint(label, hit.labelColor != 0 ? hit.labelColor : hit.foreground, alpha);
                float baseline = r.centerY() - (label.ascent() + label.descent()) / 2f;
                if (hit.glyph != 0 || hit.icon != null) {
                    float g = 17f * m.s;
                    float gap = 6f * m.s;
                    float start = r.centerX() - (g + gap + label.measureText(hit.label)) / 2f;
                    mark(canvas, hit, start, r.centerY() - g / 2f, g, alpha);
                    label.setTextAlign(Paint.Align.LEFT);
                    canvas.drawText(hit.label, start + g + gap, baseline, label);
                } else {
                    label.setTextAlign(Paint.Align.CENTER);
                    canvas.drawText(hit.label, r.centerX(), baseline, label);
                }
                break;
            }
            default: {
                float g = Math.min(r.width(), r.height()) * 0.62f;
                mark(canvas, hit, r.centerX() - g / 2f, r.centerY() - g / 2f, g, alpha);
                break;
            }
        }
        canvas.restoreToCount(save);
    }

    private void mark(Canvas canvas, Hit hit, float x, float y, float size, float a) {
        if (hit.icon != null) {
            drawable(canvas, hit.icon, x, y, size, a, hit.foreground);
        } else if (hit.glyph != 0) {
            glyphs.draw(canvas, hit.glyph, x, y, size, hit.foreground, a);
        }
    }

    // ---------------------------------------------------------------- layout of each layer

    private void prepare(Layer layer) {
        layer.hits.clear();
        IslandItem item = layer.item;
        if (item == null) {
            return;
        }
        RectF f = layer.frame;
        float s = m.s;
        switch (layer.mode) {
            case COMPACT:
                label.setTextSize(15f * s);
                layer.trailing = fit(IslandItem.TORCH.equals(item.kind) ? item.subtitle : item.title, label,
                        64f * s);
                break;
            case WIDE:
                label.setTextSize(15f * s);
                if (IslandItem.CHARGING.equals(item.kind)) {
                    layer.title = fit(item.title, label, f.width() * 0.5f);
                    layer.trailing = item.level >= 0 ? item.level + "%" : "";
                    // The subtitle reads "80% · Full in 40 min"; the percentage is already shown.
                    String rest = item.subtitle;
                    int dot = rest.indexOf(" · ");
                    rest = dot >= 0 ? rest.substring(dot + 3) : rest.endsWith("%") ? "" : rest;
                    body.setTextSize(15f * s);
                    float used = label.measureText(layer.title) + 8f * s;
                    layer.subtitle = fit(rest, body, f.width() - 2f * 16f * s - used - 70f * s);
                } else {
                    layer.title = fit(item.title, label, f.width() * 0.52f - 40f * s);
                    body.setTextSize(15f * s);
                    layer.trailing = fit(item.subtitle, body, f.width() * 0.34f);
                }
                break;
            case EXPANDED:
                if (IslandItem.MEDIA.equals(item.kind)) {
                    prepareMedia(layer);
                } else if (IslandItem.TIMER.equals(item.kind)) {
                    prepareTimer(layer);
                } else if (IslandItem.MESSAGE.equals(item.kind)) {
                    prepareMessage(layer);
                } else if (IslandItem.TORCH.equals(item.kind)) {
                    prepareTorch(layer);
                } else if (IslandItem.DASHBOARD.equals(item.kind)) {
                    prepareDashboard(layer);
                } else if (IslandItem.ALARM.equals(item.kind) && item.total > 0) {
                    prepareAlarm(layer);
                } else {
                    prepareActivity(layer);
                }
                break;
            default:
                break;
        }
    }

    private void prepareMedia(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        float tx = f.left + p + 52f * s + 12f * s;
        float tr = f.right - p - 24f * s - 14f * s;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, tr - tx);
        body.setTextSize(16f * s);
        layer.subtitle = fit(item.subtitle, body, tr - tx);
        float cy = f.top + p + 52f * s + 24f * s + 42f * s;
        float cx = f.centerX();
        float half = 26f * s;
        layer.hits.add(new Hit(new RectF(cx - 88f * s - half, cy - half, cx - 88f * s + half, cy + half),
                item.previous, Hit.PLAIN, Glyphs.PREVIOUS, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx - half, cy - half, cx + half, cy + half), item.toggle,
                Hit.PLAIN, item.playing ? Glyphs.PAUSE : Glyphs.PLAY, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx + 88f * s - half, cy - half, cx + 88f * s + half, cy + half),
                item.next, Hit.PLAIN, Glyphs.NEXT, 0, WHITE));
        float small = 16f * s;
        if (item.extra != null) {
            float ex = f.left + p + small;
            Hit hit = new Hit(new RectF(ex - small, cy - small, ex + small, cy + small), item.extra, Hit.PLAIN,
                    Glyphs.HEART, 0, SECONDARY);
            hit.icon = item.extra.icon;
            layer.hits.add(hit);
        }
        if (item.output != null) {
            float ox = f.right - p - small;
            layer.hits.add(new Hit(new RectF(ox - small, cy - small, ox + small, cy + small), item.output,
                    Hit.PLAIN, Glyphs.SPEAKER, 0, SECONDARY));
        }
        if (item.seek != null && item.duration > 0) {
            float py = f.top + p + 52f * s + 24f * s;
            layer.hits.add(new Hit(new RectF(f.left + p + 44f * s, py - 14f * s, f.right - p - 44f * s,
                    py + 14f * s), SEEKING, Hit.SEEK, 0, 0, 0));
        }
    }

    private void prepareTimer(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        float d = 50f * s;
        float x = f.left + p;
        float cy = f.centerY();
        int accent = accent(item);
        IslandItem.Action pause = item.action(IslandItem.Action.PAUSE);
        IslandItem.Action resume = item.action(IslandItem.Action.RESUME);
        IslandItem.Action toggle = pause != null ? pause : resume;
        if (toggle != null) {
            layer.hits.add(new Hit(new RectF(x, cy - d / 2f, x + d, cy + d / 2f), toggle, Hit.CIRCLE,
                    toggle == pause ? Glyphs.PAUSE : Glyphs.PLAY, (accent & 0x00ffffff) | 0x40000000, accent));
            x += d + 12f * s;
        }
        IslandItem.Action cancel = item.action(IslandItem.Action.CANCEL);
        if (cancel != null) {
            layer.hits.add(new Hit(new RectF(x, cy - d / 2f, x + d, cy + d / 2f), cancel, Hit.CIRCLE,
                    Glyphs.CLOSE, CLOSE_BUTTON, WHITE));
            x += d + 12f * s;
        }
        if (layer.hits.isEmpty()) {
            x += d + 12f * s;
        }
        label.setTextSize(15f * s);
        layer.title = fit(item.title.isEmpty() ? "Timer" : item.title, label, f.right - p - x);
        body.setTextSize(17f * s);
        layer.subtitle = fit(item.subtitle, body, f.right - p - x);
    }

    private void prepareActivity(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float tx = f.left + p + size + 12f * s;
        float clockWidth = 0f;
        if (item.hasClock()) {
            digits.setTextSize(18f * s);
            clockWidth = digits.measureText("00:00:00") + 10f * s;
        } else if (IslandItem.CHARGING.equals(item.kind)) {
            clockWidth = 40f * s;
        }
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, f.right - p - clockWidth - tx);
        body.setTextSize(15f * s);
        layer.subtitle = fit(item.subtitle, body, f.right - p - tx);
        int count = Math.min(3, item.actions.size());
        if (count == 0) {
            return;
        }
        float y = f.top + p + size + 14f * s;
        if (item.progress >= 0 || item.indeterminate) {
            y += 18f * s;
        }
        float gap = 10f * s;
        float pill = (f.width() - 2f * p - gap * (count - 1)) / count;
        label.setTextSize(15f * s);
        for (int i = 0; i < count; i++) {
            IslandItem.Action action = item.actions.get(i);
            float left = f.left + p + i * (pill + gap);
            int background = BUTTON;
            if (action.role == IslandItem.Action.END_CALL) {
                background = RED;
            } else if (action.role == IslandItem.Action.ANSWER) {
                background = GREEN;
            }
            Hit hit = new Hit(new RectF(left, y, left + pill, y + 42f * s), action, Hit.PILL, 0,
                    background, WHITE);
            hit.label = fit(action.label, label, pill - 20f * s);
            layer.hits.add(hit);
        }
    }

    private void prepareMessage(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float tx = f.left + p + 46f * s + 12f * s;
        float width = f.right - p - tx;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, width);
        body.setTextSize(15f * s);
        // Two lines of the message, broken at a space where one is near.
        String text = item.subtitle.replace('\n', ' ').trim();
        int count = body.breakText(text, true, width, null);
        if (count >= text.length()) {
            layer.subtitle = text;
            layer.trailing = "";
        } else {
            int cut = text.lastIndexOf(' ', count);
            if (cut < count / 2) {
                cut = count;
            }
            layer.subtitle = text.substring(0, cut).trim();
            layer.trailing = fit(text.substring(cut).trim(), body, width);
        }
        int actions = Math.min(2, item.actions.size());
        if (actions == 0) {
            return;
        }
        float y = f.top + p + 66f * s + 14f * s;
        float gap = 10f * s;
        float pill = (f.width() - 2f * p - gap * (actions - 1)) / actions;
        label.setTextSize(15f * s);
        for (int i = 0; i < actions; i++) {
            IslandItem.Action action = item.actions.get(i);
            float left = f.left + p + i * (pill + gap);
            int glyph = action.role == IslandItem.Action.REPLY ? Glyphs.REPLY
                    : action.role == IslandItem.Action.MARK_READ ? Glyphs.CHECK : 0;
            Hit hit = new Hit(new RectF(left, y, left + pill, y + 42f * s), action, Hit.PILL, glyph,
                    BUTTON, WHITE);
            hit.label = fit(action.label, label, pill - 50f * s);
            layer.hits.add(hit);
        }
    }

    private void drawExpandedMessage(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p;
        person(canvas, item, ix, iy, size, accent(item), a);
        if (item.avatar != null && item.icon != null) {
            // Which app it came from, as a small badge on the sender's picture.
            float badge = 19f * s;
            float bx = ix + size - badge + 3f * s;
            float by = iy + size - badge + 3f * s;
            paint(fill, Color.BLACK, a);
            canvas.drawCircle(bx + badge / 2f, by + badge / 2f, badge / 2f + 2f * s, fill);
            drawable(canvas, item.icon, bx, by, badge, a, 0);
        }
        float tx = ix + size + 12f * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, iy + 17f * s, label);
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, iy + 39f * s, body);
        canvas.drawText(layer.trailing, tx, iy + 59f * s, body);
    }

    private void prepareTorch(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float d = 56f * s;
        float cy = f.centerY();
        IslandItem.Action off = item.action(IslandItem.Action.TORCH);
        layer.hits.add(new Hit(new RectF(f.left + p, cy - d / 2f, f.left + p + d, cy + d / 2f), off, Hit.CIRCLE,
                Glyphs.TORCH, YELLOW, Color.BLACK));
        float small = 44f * s;
        float right = f.right - p;
        IslandItem.Action brighter = item.action(IslandItem.Action.BRIGHTER);
        IslandItem.Action dimmer = item.action(IslandItem.Action.DIMMER);
        if (brighter != null || dimmer != null) {
            layer.hits.add(new Hit(new RectF(right - small, cy - small / 2f, right, cy + small / 2f), brighter,
                    Hit.CIRCLE, Glyphs.PLUS, BUTTON, WHITE));
            right -= small + 10f * s;
            layer.hits.add(new Hit(new RectF(right - small, cy - small / 2f, right, cy + small / 2f), dimmer,
                    Hit.CIRCLE, Glyphs.MINUS, BUTTON, WHITE));
            right -= small;
        }
        float tx = f.left + p + d + 14f * s;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, right - 12f * s - tx);
        body.setTextSize(15f * s);
        layer.subtitle = fit(item.subtitle, body, right - 12f * s - tx);
    }

    private void drawExpandedTorch(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float tx = f.left + p + 56f * s + 14f * s;
        float cy = f.centerY();
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, cy - 6f * s, label);
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, cy + 15f * s, body);
        if (item.total > 1 && layer.hits.size() > 1) {
            float right = layer.hits.get(layer.hits.size() - 1).rect.left - 14f * s;
            track(canvas, tx, right, cy + 25f * s, 4f * s, item.level / (float) item.total, YELLOW, a);
        }
    }

    private void prepareAlarm(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float tx = f.left + 20f * s + 92f * s + 18f * s;
        large.setTextSize(38f * s);
        layer.title = fit(item.title, large, f.right - 20f * s - tx);
    }

    /** A twelve-hour dial with the stretch from now until the alarm drawn on it. */
    private void drawExpandedAlarm(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        float d = 92f * s;
        float cx = f.left + p + d / 2f;
        float cy = f.top + p + d / 2f;
        float r = d / 2f - 5f * s;
        int accent = accent(item);
        long now = System.currentTimeMillis();
        long left = Math.max(0L, item.total - now);
        line.setStrokeWidth(8f * s);
        paint(line, TRACK, a);
        canvas.drawCircle(cx, cy, r, line);
        float start = dialAngle(now);
        float sweep = Math.min(360f, left / 43_200_000f * 360f);
        box.set(cx - r, cy - r, cx + r, cy + r);
        paint(line, accent, a);
        canvas.drawArc(box, start, Math.max(sweep, 0.5f), false, line);
        float g = 30f * s;
        glyphs.draw(canvas, Glyphs.MOON, cx - g / 2f, cy - g / 2f, g, accent, a);

        float tx = f.left + p + d + 18f * s;
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("Alarm", tx, f.top + p + 22f * s, body);
        large.setTextSize(38f * s);
        paint(large, WHITE, a);
        large.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, f.top + p + 62f * s, large);
        paint(body, accent, a);
        canvas.drawText("In " + span(left), tx, f.top + p + 86f * s, body);
    }

    /** Where a wall-clock time falls on a twelve-hour dial, in degrees as drawArc counts them. */
    private static float dialAngle(long wall) {
        java.util.Calendar calendar = java.util.Calendar.getInstance();
        calendar.setTimeInMillis(wall);
        float hours = calendar.get(java.util.Calendar.HOUR) + calendar.get(java.util.Calendar.MINUTE) / 60f;
        return hours / 12f * 360f - 90f;
    }

    private static String span(long ms) {
        long minutes = Math.max(1L, (ms + 59_999L) / 60_000L);
        long hours = minutes / 60L;
        minutes %= 60L;
        if (hours == 0) {
            return minutes + " min";
        }
        return minutes == 0 ? hours + " h" : hours + " h " + minutes + " min";
    }

    private void prepareDashboard(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        body.setTextSize(15f * s);
        layer.title = fit(item.title, body, f.width() * 0.55f - p);
        layer.subtitle = fit(item.subtitle, body, f.width() * 0.4f - p - 20f * s);
        if (!item.shortcuts.isEmpty()) {
            float row = f.top + p + 80f * s + (item.actions.isEmpty() ? 0f : 54f * s);
            int apps = Math.min(4, item.shortcuts.size());
            float d = 44f * s;
            float spread = (f.width() - 2f * p) / apps;
            for (int i = 0; i < apps; i++) {
                IslandItem.Action action = item.shortcuts.get(i);
                float cx = f.left + p + spread * (i + 0.5f);
                Hit hit = new Hit(new RectF(cx - d / 2f, row, cx + d / 2f, row + d), action, Hit.PLAIN,
                        0, 0, 0);
                hit.icon = action.icon;
                layer.hits.add(hit);
            }
        }
        int count = Math.min(3, item.actions.size());
        if (count == 0) {
            return;
        }
        float y = f.top + p + 80f * s;
        float gap = 10f * s;
        float pill = (f.width() - 2f * p - gap * (count - 1)) / count;
        label.setTextSize(15f * s);
        for (int i = 0; i < count; i++) {
            IslandItem.Action action = item.actions.get(i);
            float left = f.left + p + i * (pill + gap);
            boolean torch = action.role == IslandItem.Action.TORCH;
            Hit hit = new Hit(new RectF(left, y, left + pill, y + 42f * s), action, Hit.PILL,
                    torch ? Glyphs.TORCH : Glyphs.TIMER, BUTTON, torch ? YELLOW : ORANGE);
            hit.label = fit(action.label, label, pill - 44f * s);
            hit.labelColor = WHITE;
            layer.hits.add(hit);
        }
    }

    private void drawExpandedDashboard(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 20f * s;
        long minute = System.currentTimeMillis() / 60_000L;
        if (layer.clockSecond != minute) {
            layer.clockSecond = minute;
            boolean twentyFour = DateFormat.is24HourFormat(getContext());
            layer.clockText = DateFormat.format(twentyFour ? "H:mm" : "h:mm", minute * 60_000L).toString();
        }
        large.setTextSize(46f * s);
        paint(large, WHITE, a);
        large.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.clockText, f.left + p, f.top + p + 42f * s, large);
        if (!item.note.isEmpty()) {
            // The weather, beside the clock.
            float nx = f.left + p + large.measureText(layer.clockText) + 12f * s;
            float g = 18f * s;
            if (item.noteSymbol != 0) {
                glyphs.draw(canvas, item.noteSymbol, nx, f.top + p + 42f * s - g - 1f * s, g, WHITE, a);
                nx += g + 5f * s;
            }
            label.setTextSize(17f * s);
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(item.note, nx, f.top + p + 41f * s, label);
        }
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, f.left + p, f.top + p + 66f * s, body);

        float right = f.right - p;
        if (item.level >= 0) {
            float bw = 26f * s;
            float bh = 12.5f * s;
            float bx = right - bw - 2.5f * s;
            float by = f.top + p + 26f * s - bh / 2f;
            int color = item.accent != 0 ? item.accent : item.level <= 20 ? RED : WHITE;
            battery(canvas, bx, by, bw, bh, item.level, color, a);
            label.setTextSize(15f * s);
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(item.level + "%", bx - 6f * s, f.top + p + 26f * s
                    - (label.ascent() + label.descent()) / 2f, label);
        }
        if (!layer.subtitle.isEmpty()) {
            paint(body, SECONDARY, a);
            body.setTextAlign(Paint.Align.RIGHT);
            float baseline = f.top + p + 66f * s;
            canvas.drawText(layer.subtitle, right, baseline, body);
            float g = 15f * s;
            float gx = right - body.measureText(layer.subtitle) - 5f * s - g;
            glyphs.draw(canvas, Glyphs.MOON, gx, baseline - g + 2f * s, g, SECONDARY, a);
        }
    }

    // ---------------------------------------------------------------- pieces

    /** A person's picture in a circle; the app icon or a symbol when there is none. */
    private void person(Canvas canvas, IslandItem item, float x, float y, float size, int accent, float a) {
        Drawable picture = item.avatar;
        if (picture == null) {
            if (IslandItem.CALL.equals(item.kind)) {
                glyphs.draw(canvas, Glyphs.PHONE, x, y, size, accent, a);
                return;
            }
            if (item.icon != null) {
                drawable(canvas, item.icon, x, y, size, a, 0);
                return;
            }
            symbol(canvas, item, x, y, size, accent, a);
            return;
        }
        int save = canvas.save();
        round.rewind();
        round.addCircle(x + size / 2f, y + size / 2f, size / 2f, Path.Direction.CW);
        canvas.clipPath(round);
        drawable(canvas, picture, x, y, size, a, 0);
        canvas.restoreToCount(save);
    }

    private void recordingDot(Canvas canvas, float cx, float cy, float r, float a, long now) {
        float breath = 0.5f + 0.5f * (float) Math.cos(now / 1000.0 * Math.PI * 1.4);
        paint(fill, RED, a * (0.25f + 0.2f * breath));
        canvas.drawCircle(cx, cy, r * (1.25f + 0.25f * breath), fill);
        paint(fill, RED, a);
        canvas.drawCircle(cx, cy, r, fill);
    }

    private void artwork(Canvas canvas, Layer layer, float x, float y, float size, float radius, float a) {
        IslandItem item = layer.item;
        Bitmap bitmap = item.artwork;
        if (bitmap != null && !bitmap.isRecycled()) {
            if (layer.shaderSource != bitmap) {
                layer.shaderSource = bitmap;
                layer.shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            float scale = size / Math.min(bitmap.getWidth(), bitmap.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(x - (bitmap.getWidth() * scale - size) / 2f,
                    y - (bitmap.getHeight() * scale - size) / 2f);
            layer.shader.setLocalMatrix(matrix);
            art.setShader(layer.shader);
            art.setAlpha(Math.round(255f * a));
            box.set(x, y, x + size, y + size);
            canvas.drawRoundRect(box, radius, radius, art);
            art.setShader(null);
        } else if (item.icon != null) {
            drawable(canvas, item.icon, x, y, size, a, 0);
        } else {
            box.set(x, y, x + size, y + size);
            paint(fill, BUTTON, a);
            canvas.drawRoundRect(box, radius, radius, fill);
            float g = size * 0.62f;
            glyphs.draw(canvas, Glyphs.NOTE, x + (size - g) / 2f, y + (size - g) / 2f, g, accent(item), a);
        }
    }

    private void symbol(Canvas canvas, IslandItem item, float x, float y, float size, int color, float a) {
        if (item.glyph != null) {
            drawable(canvas, item.glyph, x, y, size, a, color);
        } else if (item.icon != null) {
            drawable(canvas, item.icon, x, y, size, a, 0);
        } else {
            int glyph = item.symbol;
            if (glyph == 0) switch (item.kind) {
                case IslandItem.NAVIGATION: glyph = Glyphs.ARROW; break;
                case IslandItem.TORCH: glyph = Glyphs.TORCH; break;
                case IslandItem.ALARM: glyph = Glyphs.MOON; break;
                case IslandItem.RECORDING: glyph = Glyphs.RECORD; break;
                case IslandItem.MESSAGE: glyph = Glyphs.REPLY; break;
                case IslandItem.DASHBOARD: glyph = Glyphs.BATTERY; break;
                case IslandItem.CHARGING: glyph = Glyphs.BOLT; break;
                case IslandItem.HEADPHONES: glyph = Glyphs.HEADPHONES; break;
                case IslandItem.TIMER: glyph = Glyphs.TIMER; break;
                case IslandItem.CALL: glyph = Glyphs.PHONE; break;
                case IslandItem.MEDIA: glyph = Glyphs.NOTE; break;
                default: glyph = Glyphs.DOT; break;
            }
            glyphs.draw(canvas, glyph, x, y, size, color, a);
        }
    }

    private static void drawable(Canvas canvas, Drawable drawable, float x, float y, float size, float a,
            int tint) {
        drawable.setBounds(Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size));
        if (tint != 0) {
            drawable.setTint(tint);
        }
        drawable.setAlpha(Math.round(255f * a));
        drawable.draw(canvas);
    }

    private void wave(Canvas canvas, Layer layer, float cx, float cy, float w, float maxH, int bars,
            int color, float a, long now) {
        float barWidth = w / (bars * 1.9f - 0.9f);
        float step = barWidth * 1.9f;
        float start = cx - w / 2f + barWidth / 2f;
        double t = now / 1000.0;
        line.setStrokeWidth(barWidth);
        paint(line, color, a);
        for (int i = 0; i < bars; i++) {
            double motion = 0.55 + 0.27 * Math.sin(t * 5.3 + i * 1.9) + 0.18 * Math.sin(t * 8.9 + i * 2.7 + 1.1);
            float level = (float) Math.max(0.12, Math.min(1.0, motion)) * layer.wave;
            float half = Math.max(0f, (maxH - barWidth) * level / 2f);
            float x = start + i * step;
            canvas.drawLine(x, cy - half, x, cy + half, line);
        }
    }

    private void ring(Canvas canvas, float cx, float cy, float r, float progress, int color, float a) {
        line.setStrokeWidth(2.6f * m.s);
        paint(line, TRACK, a);
        canvas.drawCircle(cx, cy, r, line);
        paint(line, color, a);
        box.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(box, -90f, 360f * clamp(progress), false, line);
    }

    private void track(Canvas canvas, float left, float right, float cy, float thickness, float progress,
            int color, float a) {
        if (right <= left) {
            return;
        }
        box.set(left, cy - thickness / 2f, right, cy + thickness / 2f);
        paint(fill, TRACK, a);
        canvas.drawRoundRect(box, thickness / 2f, thickness / 2f, fill);
        float end = left + (right - left) * clamp(progress);
        if (end - left > 0.5f) {
            box.set(left, cy - thickness / 2f, Math.max(end, left + thickness), cy + thickness / 2f);
            paint(fill, color, a);
            canvas.drawRoundRect(box, thickness / 2f, thickness / 2f, fill);
        }
    }

    private void battery(Canvas canvas, float x, float y, float w, float h, int level, int color, float a) {
        float s = m.s;
        line.setStrokeWidth(1.1f * s);
        paint(line, 0x80ebebf5, a);
        box.set(x, y, x + w, y + h);
        canvas.drawRoundRect(box, 3.6f * s, 3.6f * s, line);
        float inset = 2f * s;
        float filled = (w - 2f * inset) * clamp(level / 100f);
        if (filled > 0.5f) {
            box.set(x + inset, y + inset, x + inset + filled, y + h - inset);
            paint(fill, color, a);
            canvas.drawRoundRect(box, 2f * s, 2f * s, fill);
        }
        box.set(x + w + 1f * s, y + h * 0.33f, x + w + 2.6f * s, y + h * 0.67f);
        paint(fill, 0x80ebebf5, a);
        canvas.drawRoundRect(box, 1f * s, 1f * s, fill);
    }

    private String clock(Layer layer) {
        IslandItem item = layer.item;
        long elapsed = SystemClock.elapsedRealtime();
        long ms = item.countDown ? item.clockBase - elapsed : elapsed - item.clockBase;
        long seconds = item.countDown ? (Math.max(0L, ms) + 999L) / 1000L : Math.max(0L, ms) / 1000L;
        if (seconds != layer.clockSecond) {
            layer.clockSecond = seconds;
            layer.clockText = format(seconds);
        }
        return layer.clockText;
    }

    private static String format(long seconds) {
        long h = seconds / 3600L;
        long minutes = seconds % 3600L / 60L;
        long secs = seconds % 60L;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, minutes, secs)
                : String.format(Locale.ROOT, "%d:%02d", minutes, secs);
    }

    private static long position(IslandItem item) {
        long position = item.position;
        if (item.playing && item.positionTime > 0) {
            position += (long) ((SystemClock.elapsedRealtime() - item.positionTime) * item.speed);
        }
        if (item.duration > 0) {
            position = Math.min(item.duration, position);
        }
        return Math.max(0L, position);
    }

    private static int accent(IslandItem item) {
        if (IslandItem.TIMER.equals(item.kind) && item.countDown && item.hasClock()
                && item.clockBase - SystemClock.elapsedRealtime() <= 10_000L) {
            // The last ten seconds of a timer turn red.
            return RED;
        }
        if (item.accent != 0) {
            return item.accent;
        }
        switch (item.kind) {
            case IslandItem.TIMER: return ORANGE;
            case IslandItem.CALL:
            case IslandItem.CHARGING: return GREEN;
            case IslandItem.NAVIGATION:
            case IslandItem.PROGRESS: return BLUE;
            case IslandItem.MEDIA: return PINK;
            case IslandItem.RINGER: return item.level == 0 ? RED : WHITE;
            case IslandItem.RECORDING: return RED;
            case IslandItem.TORCH: return YELLOW;
            case IslandItem.MESSAGE: return GREEN;
            default: return WHITE;
        }
    }

    private static String fit(String value, TextPaint paint, float available) {
        if (value == null || value.isEmpty() || available <= 0f) {
            return "";
        }
        return TextUtils.ellipsize(value, paint, available, TextUtils.TruncateAt.END).toString();
    }

    private static void paint(Paint paint, int color, float alpha) {
        paint.setColor(color);
        paint.setAlpha(Math.round(Color.alpha(color) * clamp(alpha)));
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
