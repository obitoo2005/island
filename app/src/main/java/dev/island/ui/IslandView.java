package dev.island.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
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
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Draws the Dynamic Island using closed-form springs on Choreographer vsync.
 * Features:
 * - Pure #000000 OLED surface with 1dp #1F1F24 (40% alpha) hairline border
 * - Spec §4.1 spring constants and RenderEffect metaball liquid split/merge
 * - Spec §4.2 vertical rolling numeric digits for timers/chronometers and blur-crossfade transitions
 * - Spec §7.2.5 camera (green) / mic (orange) privacy indicator dots
 * - Interactive media scrubber, ProgressStyle segments, CallStyle cards, and Notification Drop alerts
 */
@SuppressLint("ViewConstructor")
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
    public static final class Metrics {
        public float s;
        public float cx;
        public float expandedCx;
        public float top;
        public float h;
        public boolean hasCutout;
        public float cutoutLeft;
        public float cutoutRight;
        public float cutoutBottom;
        public float density;
        public int screenWidth;
        public float idleW;
        public float compactW;
        public float activityW;
        public float wideW;
        public float expandedW;
        public float expandedRadius;
        public float gap;
    }

    static final class Hit {
        static final int PLAIN = 0;
        static final int CIRCLE = 1;
        static final int PILL = 2;
        static final int ROUTE = 3;

        final RectF rect;
        final IslandItem.Action action;
        final int style;
        final int glyph;
        final int background;
        final int foreground;
        String label = "";

        Hit(RectF rect, IslandItem.Action action, int style, int glyph, int background, int foreground) {
            this.rect = rect;
            this.action = action;
            this.style = style;
            this.glyph = glyph;
            this.background = background;
            this.foreground = foreground;
        }
    }

    private static final class Layer {
        IslandItem item;
        final int mode;
        final RectF frame = new RectF();
        final long born;
        final long delay;
        final long fadeIn;
        long dying = -1;
        float alphaAtDeath = 1f;
        RenderNode node;
        String title = "";
        String subtitle = "";
        /** Second line of wrapped alert/activity text. */
        String detail = "";
        String trailing = "";
        final ArrayList<Hit> hits = new ArrayList<>(5);
        final RectF mediaTrackRect = new RectF();
        final RectF torchTrackRect = new RectF();
        float wave;
        Bitmap shaderSource;
        BitmapShader shader;
        long clockSecond = Long.MIN_VALUE;
        String clockText = "";
        String prevClockText = "";
        long clockRollStart = -1L;
        long mediaSecond = -1;
        long mediaRemainingSecond = -1;
        String mediaTime = "";
        String mediaRemaining = "--:--";

        Layer(IslandItem item, int mode, RectF frame, long born, long delay, long fadeIn) {
            this.item = item;
            this.mode = mode;
            this.frame.set(frame);
            this.born = born;
            this.delay = delay;
            this.fadeIn = fadeIn;
            wave = isWaveActive(item) ? 1f : 0f;
        }
    }

    private static final int ORANGE = 0xffff9f0a;
    private static final int GREEN = 0xff30d158;
    private static final int RED = 0xffff453a;
    private static final int BLUE = 0xff0a84ff;
    private static final int PINK = 0xffff375f;
    private static final int WHITE = 0xffffffff;
    private static final int SECONDARY = 0x99ebebf5;
    private static final int BORDER_COLOR = 0x661f1f24; // #1F1F24 @ 40% alpha (Spec §3.2 & §9.2)
    private static final int BUTTON = 0xff2c2c2e;
    private static final int CLOSE_BUTTON = 0xff3a3a3c;
    private static final int TRACK = 0x3debebf5;
    private static final float ACTIVITY_TEXT_SIZE = 12.5f;
    private static final long FADE_IN = 330;
    private static final long CONTENT_SWAP_MS = 180;
    private static final long FADE_OUT = 150;
    private static final long ROLL_MS = 180;
    private static final long BURN_IN_INTERVAL_MS = 60_000L;

    /** Alpha-threshold matrix for RenderEffect metaball liquid split/merge (Spec §4.1). */
    private static final ColorMatrixColorFilter METABALL_FILTER = new ColorMatrixColorFilter(
            new ColorMatrix(new float[] {
                    1f, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f,
                    0f, 0f, 0f, 22f, -255f * 10.5f
            }));

    private final Callbacks callbacks;
    private final Glyphs glyphs = new Glyphs();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint label = text(600, false);
    private final TextPaint body = text(400, false);
    private final TextPaint digits = text(600, true);
    private final TextPaint large = text(500, true);
    private final TextPaint mini = text(600, true);
    private final Path clip = new Path();
    private final RenderNode contentNode = new RenderNode("island");
    private final RenderNode metaballNode = new RenderNode("island-metaball");
    private final Outline outline = new Outline();
    private final Path goo = new Path();
    private final RectF shape = new RectF();
    private final RectF box = new RectF();
    private final RectF digitClip = new RectF();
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
    private final Spring centerX = new Spring(0f, 0.2f);
    private final Spring opacity = new Spring(0f, 0.002f);
    private final Spring press = new Spring(1f, 0.0004f);
    private final Spring stretchX = new Spring(0f, 0.2f);
    private final Spring stretchY = new Spring(0f, 0.2f);
    private final Spring bubbleX = new Spring(0f, 0.2f);
    private final Spring bubbleD = new Spring(0f, 0.2f);
    private final Spring bubblePress = new Spring(1f, 0.0004f);
    private final Spring[] springs = {width, height, centerX, opacity, press, stretchX, stretchY,
            bubbleX, bubbleD, bubblePress};

    private final ArrayList<Layer> layers = new ArrayList<>(3);
    private final RectF targetIsland = new RectF();
    private final RectF targetBubble = new RectF();
    private Metrics m;
    private Layer bubbleLayer;
    private boolean bubbleOnLeft;
    private IslandItem primary;
    private IslandItem secondary;
    private int totalItems;
    private int mode = HIDDEN;
    private long lastFrame;
    private boolean settled = true;
    private float durationScale = 1f;
    private IslandItem.Action pressedAction;
    private boolean cameraActive;
    private boolean micActive;
    private boolean interactive = true;
    private float scrubFraction = -1f;
    private float torchFraction = -1f;
    private int burnPhase;
    private long lastBurnShift;

    IslandView(Context context, Callbacks callbacks) {
        super(context);
        this.callbacks = callbacks;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        border.setStyle(Paint.Style.STROKE);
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

    void setPrivacy(boolean camera, boolean mic) {
        if (cameraActive == camera && micActive == mic) {
            return;
        }
        cameraActive = camera;
        micActive = mic;
        Layer top = liveLayer();
        if (top != null && top.mode == COMPACT) {
            prepare(top);
        }
        invalidate();
    }

    void setInteractive(boolean isInteractive) {
        if (interactive == isInteractive) {
            return;
        }
        interactive = isInteractive;
        if (!interactive) {
            removeCallbacks(refresh);
        } else {
            scheduleRefresh();
        }
        invalidate();
    }

    /** Installs new geometry and jumps straight to the current scene without animating. */
    void setMetrics(Metrics metrics) {
        m = metrics;
        IslandItem p = primary;
        IslandItem sec = secondary;
        int current = mode;
        int count = totalItems;
        primary = null;
        secondary = null;
        mode = HIDDEN;
        layers.clear();
        bubbleLayer = null;
        setScene(p, current, sec, count);
        snapAll();
    }

    void setScene(IslandItem nextPrimary, int nextMode, IslandItem nextSecondary, int itemCount) {
        boolean countChanged = totalItems != itemCount;
        totalItems = itemCount;
        if (m == null) {
            primary = nextPrimary;
            secondary = nextSecondary;
            mode = nextMode;
            return;
        }
        boolean unchanged = nextMode != HIDDEN && mode == nextMode
                && primary == nextPrimary && secondary == nextSecondary;
        if (unchanged) {
            if (countChanged) {
                invalidate();
            }
            return;
        }
        Layer top = liveLayer();
        if (mode == COMPACT && nextMode == COMPACT && secondary == nextSecondary && top != null
                && sameCompactActivity(top.item, nextPrimary)) {
            top.item = nextPrimary;
            primary = nextPrimary;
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
            centerX.snap(centerFor(nextMode, widthFor(nextMode, nextPrimary)));
            stretchX.snap(0f);
            stretchY.snap(0f);
        }
        float tw = widthFor(nextMode, nextPrimary);
        float tcx = centerFor(nextMode, tw);
        width.target = tw;
        height.target = heightFor(nextMode, nextPrimary);
        centerX.target = tcx;
        opacity.target = nextMode == HIDDEN ? 0f : 1f;
        targetIsland.set(tcx - tw / 2f, m.top, tcx + tw / 2f, m.top + height.target);

        boolean showsContent = nextPrimary != null && nextMode != HIDDEN && nextMode != IDLE;
        if (top != null && showsContent && top.mode == nextMode
                && IslandItem.same(top.item, nextPrimary)
                && !shouldCrossfade(top.item, nextPrimary, nextMode)) {
            top.item = nextPrimary;
            top.frame.set(targetIsland);
            prepare(top);
        } else {
            boolean contentSwap = top != null && showsContent && top.mode == nextMode
                    && IslandItem.same(top.item, nextPrimary);
            for (Layer layer : layers) {
                if (layer.dying < 0) {
                    layer.alphaAtDeath = entrance(layer, now);
                    layer.dying = now;
                }
            }
            if (showsContent) {
                long delay;
                long fadeIn = contentSwap ? CONTENT_SWAP_MS : FADE_IN;
                if (contentSwap) {
                    delay = 0;
                } else if (appearing) {
                    delay = 110;
                } else if (nextMode == EXPANDED) {
                    delay = 55;
                } else if (from == EXPANDED) {
                    delay = 120;
                } else {
                    delay = 70;
                }
                Layer layer = new Layer(nextPrimary, nextMode, targetIsland, now, delay, fadeIn);
                prepare(layer);
                layers.add(layer);
            }
        }
        primary = nextPrimary;
        mode = nextMode;

        boolean showBubble = nextSecondary != null && (nextMode == COMPACT || nextMode == WIDE);
        if (showBubble) {
            float edgeMargin = 4f * m.density;
            float rightCenter = tcx + tw / 2f + m.gap + m.h / 2f;
            float leftCenter = tcx - tw / 2f - m.gap - m.h / 2f;
            boolean useLeft = (rightCenter + m.h / 2f > m.screenWidth - edgeMargin)
                    && (leftCenter - m.h / 2f >= edgeMargin);
            bubbleOnLeft = useLeft;
            float center = useLeft ? leftCenter
                    : Math.min(m.screenWidth - m.h / 2f - edgeMargin, rightCenter);
            if (bubbleD.value < 0.5f) {
                float anchor = useLeft ? (tcx - width.value / 2f + m.h / 2f)
                        : (tcx + width.value / 2f - m.h / 2f);
                bubbleX.snap(anchor);
                bubbleD.snap(m.h * 0.45f);
            }
            bubbleX.target = center;
            bubbleD.target = m.h;
            targetBubble.set(center - m.h / 2f, m.top, center + m.h / 2f, m.top + m.h);
            if (bubbleLayer == null || !IslandItem.same(bubbleLayer.item, nextSecondary)) {
                bubbleLayer = new Layer(nextSecondary, MINIMAL, targetBubble, now, 0, FADE_IN);
            } else {
                bubbleLayer.item = nextSecondary;
            }
        } else {
            bubbleX.target = bubbleOnLeft ? (tcx - tw / 2f + m.h / 2f) : (tcx + tw / 2f - m.h / 2f);
            bubbleD.target = 0f;
            targetBubble.setEmpty();
        }
        secondary = showBubble ? nextSecondary : null;
        if (durationScale <= 0f || !interactive) {
            snapAll();
        }
        settled = false;
        kick();
        callbacks.onTargetsChanged();
    }

    private void configureSprings(int from, int to) {
        if (to == EXPANDED) {
            // Spec §4.1 Expansion: stiffness = 380f, dampingRatio = 0.72f (~280-340ms)
            width.configureStiffness(380f, 0.72f);
            height.configureStiffness(380f, 0.75f);
            centerX.configureStiffness(380f, 0.78f);
        } else if (from == EXPANDED) {
            // Spec §4.1 Collapse: stiffness = 480f, dampingRatio = 0.85f (~200-250ms)
            width.configureStiffness(480f, 0.85f);
            height.configureStiffness(480f, 0.88f);
            centerX.configureStiffness(480f, 0.88f);
        } else if (to == HIDDEN) {
            width.configure(0.36f, 1f);
            height.configure(0.36f, 1f);
            centerX.configure(0.36f, 1f);
        } else if (from == HIDDEN) {
            width.configure(0.45f, 0.72f);
            height.configure(0.45f, 0.74f);
            centerX.configure(0.45f, 0.76f);
        } else {
            width.configure(0.42f, 0.74f);
            height.configure(0.42f, 0.78f);
            centerX.configure(0.42f, 0.78f);
        }
        opacity.configure(to == HIDDEN ? 0.3f : 0.2f, 1f);
    }

    private static boolean shouldCrossfade(IslandItem oldItem, IslandItem newItem, int layerMode) {
        if (oldItem == null || newItem == null) {
            return false;
        }
        if (!oldItem.kind.equals(newItem.kind) || oldItem.incoming != newItem.incoming
                || oldItem.artwork != newItem.artwork || !oldItem.title.equals(newItem.title)) {
            return true;
        }
        return layerMode == EXPANDED && !IslandItem.TIMER.equals(newItem.kind)
                && !oldItem.subtitle.equals(newItem.subtitle);
    }

    private float centerFor(int target, float w) {
        if (target == EXPANDED) {
            return m.expandedCx;
        }
        float margin = 4f * m.density;
        float minCx = margin + w / 2f;
        float maxCx = m.screenWidth - margin - w / 2f;
        if (maxCx < minCx) {
            return m.screenWidth / 2f;
        }
        return Math.max(minCx, Math.min(maxCx, m.cx));
    }

    private float widthFor(int target, IslandItem item) {
        switch (target) {
            case IDLE:
                float extraDot = (cameraActive && micActive) ? 24f * m.s
                        : (cameraActive || micActive) ? 14f * m.s : 0f;
                return Math.min(m.compactW, m.idleW + extraDot);
            case COMPACT:
                return item != null && isActivity(item) && !item.hasClock() ? m.activityW : m.compactW;
            case WIDE:
                return m.wideW;
            case EXPANDED:
                return m.expandedW;
            default:
                return m.idleW * 0.5f;
        }
    }

    private float expandedHeaderTopOffset() {
        if (!m.hasCutout) {
            return 0f;
        }
        float safeTop = m.cutoutBottom + 4f * m.density;
        float defaultContentTop = m.top + 18f * m.s;
        if (safeTop <= defaultContentTop) {
            return 0f;
        }
        // Only offset downward if the cutout sits inside the central text column.
        float textLeft = m.expandedCx - m.expandedW / 2f + 74f * m.s;
        float textRight = m.expandedCx + m.expandedW / 2f - 48f * m.s;
        if (m.cutoutRight > textLeft && m.cutoutLeft < textRight) {
            return Math.min(28f * m.s, safeTop - defaultContentTop);
        }
        return 0f;
    }

    private float heightFor(int target, IslandItem item) {
        if (target == HIDDEN) {
            return m.h * 0.7f;
        }
        if (target != EXPANDED || item == null) {
            return m.h;
        }
        float s = m.s;
        float topExtra = expandedHeaderTopOffset() / s;
        if (IslandItem.MEDIA.equals(item.kind)) {
            return Math.min(184f, 168f + topExtra * 0.5f) * s;
        }
        if (IslandItem.TIMER.equals(item.kind)) {
            return (102f + topExtra * 0.6f) * s;
        }
        if (IslandItem.ALERT.equals(item.kind)) {
            body.setTextSize(15f * s);
            boolean twoLines = !twoLines(item.subtitle, body,
                    m.expandedW - (18f + 18f + 46f + 12f) * s)[1].isEmpty();
            return ((twoLines ? 18f + 66f + 16f : 18f + 46f + 18f) + topExtra * 0.75f) * s;
        }
        if (IslandItem.FLASHLIGHT.equals(item.kind)) {
            float height = item.torchMaxLevel > 1 ? 132f : 104f;
            return Math.min(184f, height + topExtra * 0.6f) * s;
        }
        float h = 18f + topExtra + activityHeaderHeight(activityLines(item, m.expandedW)[1]) + 18f;
        if (item.progress >= 0 || item.indeterminate || !item.segments.isEmpty() || !item.points.isEmpty()) {
            h += 18f;
        }
        if (!item.actions.isEmpty()) {
            h += 14f + 42f;
        }
        float cap = topExtra > 0f ? Math.min(184f, 168f + topExtra) : 168f;
        return Math.min(cap, h) * s;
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

    boolean isMediaScrubberHit(float x, float y) {
        Layer layer = liveLayer();
        if (layer == null || layer.mode != EXPANDED || layer.item == null
                || !IslandItem.MEDIA.equals(layer.item.kind) || layer.item.seekListener == null
                || layer.item.duration <= 0 || layer.mediaTrackRect.isEmpty()) {
            return false;
        }
        float padY = 14f * m.s;
        return x >= layer.mediaTrackRect.left - 8f * m.s && x <= layer.mediaTrackRect.right + 8f * m.s
                && y >= layer.mediaTrackRect.top - padY && y <= layer.mediaTrackRect.bottom + padY;
    }

    long scrubTo(float x, boolean commit) {
        Layer layer = liveLayer();
        if (layer == null || layer.mediaTrackRect.isEmpty() || layer.item == null
                || layer.item.duration <= 0) {
            scrubFraction = -1f;
            return -1L;
        }
        float f = clamp((x - layer.mediaTrackRect.left) / Math.max(1f, layer.mediaTrackRect.width()));
        long targetMs = Math.round(f * layer.item.duration);
        if (commit) {
            scrubFraction = -1f;
            invalidate();
        } else {
            scrubFraction = f;
            invalidate();
        }
        return targetMs;
    }

    void cancelScrub() {
        if (scrubFraction >= 0f) {
            scrubFraction = -1f;
            invalidate();
        }
    }

    boolean isTorchScrubberHit(float x, float y) {
        Layer layer = liveLayer();
        if (layer == null || layer.mode != EXPANDED || layer.item == null
                || !IslandItem.FLASHLIGHT.equals(layer.item.kind)
                || layer.item.torchMaxLevel <= 1 || layer.torchTrackRect.isEmpty()) {
            return false;
        }
        return x >= layer.torchTrackRect.left - 8f * m.s
                && x <= layer.torchTrackRect.right + 8f * m.s
                && y >= layer.torchTrackRect.top && y <= layer.torchTrackRect.bottom;
    }

    /** Returns the 1-based torch level under {@code x}, or -1 when no slider is visible. */
    int torchScrubTo(float x, boolean commit) {
        Layer layer = liveLayer();
        if (layer == null || layer.torchTrackRect.isEmpty() || layer.item == null
                || layer.item.torchMaxLevel <= 1) {
            torchFraction = -1f;
            return -1;
        }
        float f = clamp((x - layer.torchTrackRect.left)
                / Math.max(1f, layer.torchTrackRect.width()));
        int level = TorchLevel.levelAt(f, layer.item.torchMaxLevel);
        if (commit) {
            torchFraction = -1f;
        } else {
            torchFraction = f;
        }
        invalidate();
        return level;
    }

    void cancelTorchScrub() {
        if (torchFraction >= 0f) {
            torchFraction = -1f;
            invalidate();
        }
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

    int maximumHeight() {
        if (m == null) {
            return 1;
        }
        return (int) Math.ceil(m.top + 190f * m.s * 1.1f + 20f * m.s);
    }

    // ---------------------------------------------------------------- frame loop

    private void kick() {
        removeCallbacks(refresh);
        nextFrame();
    }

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
        if (interactive) {
            for (Spring spring : springs) {
                moving |= spring.step(dt);
            }
            moving |= advanceLayers(now, (float) dt);
        }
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
            } else if (now - layer.born - layer.delay < layer.fadeIn) {
                busy = true;
            }
            busy |= smoothWave(layer, dt);
            if (layer.dying < 0 && layer.item != null && layer.item.hasClock()
                    && (layer.mode == COMPACT || layer.mode == EXPANDED)) {
                clock(layer, now);
            }
            if (layer.clockRollStart >= 0 && now - layer.clockRollStart < ROLL_MS) {
                busy = true;
            }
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

    private static boolean isWaveActive(IslandItem item) {
        return item != null && (item.playing
                || (IslandItem.CALL.equals(item.kind) && !item.incoming && !item.hasClock()));
    }

    private static boolean smoothWave(Layer layer, float dt) {
        float target = isWaveActive(layer.item) ? 1f : 0f;
        if (Math.abs(target - layer.wave) < 0.01f) {
            layer.wave = target;
            return false;
        }
        layer.wave += (target - layer.wave) * Math.min(1f, dt * 9f);
        return true;
    }

    private void scheduleRefresh() {
        removeCallbacks(refresh);
        if (!isAttachedToWindow() || mode == HIDDEN || !interactive) {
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
        if (mode == IDLE) {
            if (elapsed - lastBurnShift >= BURN_IN_INTERVAL_MS) {
                lastBurnShift = elapsed;
                burnPhase = (burnPhase + 1) & 3;
            }
            delay = Math.min(delay, BURN_IN_INTERVAL_MS);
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
        if (isWaveActive(item) && layerMode != WIDE) {
            delay = 33L;
        }
        if (item.hasClock() && (layerMode == COMPACT || layerMode == EXPANDED)) {
            long ms = item.countDown ? item.clockBase - elapsed : elapsed - item.clockBase;
            if (item.countDown && ms <= 0) return delay;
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
        float cx = centerX.value;
        float shiftX = 0f;
        float shiftY = 0f;
        if (mode == IDLE) {
            // Subtle 1.5dp OLED burn-in pixel shift across 4 corners.
            float step = 1.2f * m.density;
            shiftX = (burnPhase == 1 || burnPhase == 2) ? step : -step;
            shiftY = (burnPhase == 2 || burnPhase == 3) ? step * 0.6f : -step * 0.6f;
        }
        float left = cx - w / 2f + Math.min(0f, stretchX.value) + shiftX;
        float right = cx + w / 2f + Math.max(0f, stretchX.value) + shiftX;
        float top = m.top + shiftY;
        float bottom = top + Math.max(1f, height.value + stretchY.value);
        shape.set(left, top, right, bottom);
        float radius = Math.min(shape.height() / 2f, m.expandedRadius);
        if (alpha <= 0.002f) {
            return;
        }

        boolean hasBubble = bubbleLayer != null && bubbleD.value > 0.5f;
        float bd = hasBubble ? bubbleD.value * bubblePress.value : 0f;
        float bcx = bubbleX.value;
        float bcy = top + m.h / 2f;
        boolean onLeft = hasBubble && bcx < shape.centerX();
        float bubbleGap = !hasBubble ? Float.MAX_VALUE
                : (onLeft ? left - (bcx + bd / 2f) : (bcx - bd / 2f) - right);
        boolean merging = hasBubble && mode != EXPANDED && bubbleGap < m.gap * 0.88f;

        if (merging && canvas.isHardwareAccelerated()) {
            drawMetaballSilhouette(canvas, radius, bcx, bcy, bd, bubbleGap, onLeft, alpha);
        } else {
            if (hasBubble) {
                drawBubbleShape(canvas, alpha, onLeft ? left : right, bcx, bcy, bd, onLeft, !merging);
            }
            drawIslandShape(canvas, radius, alpha);
        }

        if (hasBubble) {
            float contentAlpha = clamp((bubbleD.value / m.h - 0.55f) / 0.45f) * alpha;
            if (contentAlpha > 0.003f) {
                drawMinimal(canvas, bubbleLayer, bcx, bcy, bd, contentAlpha, now);
                if (totalItems > 2 && mode != EXPANDED) {
                    drawStackBadge(canvas, bcx + bd * 0.34f, bcy + bd * 0.34f, contentAlpha);
                }
            }
        }

        int save = canvas.save();
        float scale = press.value;
        if (scale != 1f) {
            canvas.scale(scale, scale, shape.centerX(), shape.centerY());
        }
        if (!layers.isEmpty()) {
            if (canvas.isHardwareAccelerated()) {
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
        if ((cameraActive || micActive) && (mode == IDLE || mode == COMPACT || mode == WIDE)) {
            drawPrivacyDots(canvas, shape, alpha);
        }
        canvas.restoreToCount(save);
    }

    private void drawIslandShape(Canvas canvas, float radius, float alpha) {
        int save = canvas.save();
        float scale = press.value;
        if (scale != 1f) {
            canvas.scale(scale, scale, shape.centerX(), shape.centerY());
        }
        fill.setColor(Color.BLACK);
        fill.setAlpha(Math.round(255f * alpha));
        canvas.drawRoundRect(shape, radius, radius, fill);
        drawBorderRoundRect(canvas, shape, radius, alpha);
        canvas.restoreToCount(save);
    }

    private void drawBubbleShape(Canvas canvas, float alpha, float islandEdge, float cx, float cy,
            float d, boolean onLeft, boolean drawBorder) {
        fill.setColor(Color.BLACK);
        fill.setAlpha(Math.round(255f * alpha));
        canvas.drawCircle(cx, cy, d / 2f, fill);

        float gap = onLeft ? islandEdge - (cx + d / 2f) : (cx - d / 2f) - islandEdge;
        float reach = m.gap * 0.9f;
        if (mode != EXPANDED && gap < reach && d > m.h * 0.3f) {
            float k = 1f - Math.max(0f, gap) / reach;
            float neck = (m.h / 2f) * 0.92f * k * k;
            float x1 = onLeft ? islandEdge + m.h * 0.3f : islandEdge - m.h * 0.3f;
            float x2 = onLeft ? cx + d * 0.18f : cx - d * 0.18f;
            if (neck > 0.6f && Math.abs(x1 - x2) > 0.5f) {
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
        if (drawBorder) {
            drawBorderCircle(canvas, cx, cy, d / 2f, alpha);
        }
    }

    /** Hardware-accelerated metaball blur + alpha-threshold liquid mercury silhouette (Spec §4.1). */
    private void drawMetaballSilhouette(Canvas canvas, float radius, float bcx, float bcy, float bd,
            float bubbleGap, boolean onLeft, float alpha) {
        float blurR = Math.max(2f, 4.2f * m.s);
        float pad = blurR * 2.5f + 4f;
        int nLeft = (int) Math.floor(Math.min(shape.left, bcx - bd / 2f) - pad);
        int nTop = (int) Math.floor(Math.min(shape.top, bcy - bd / 2f) - pad);
        int nRight = (int) Math.ceil(Math.max(shape.right, bcx + bd / 2f) + pad);
        int nBottom = (int) Math.ceil(Math.max(shape.bottom, bcy + bd / 2f) + pad);
        if (nRight <= nLeft || nBottom <= nTop) {
            return;
        }
        metaballNode.setPosition(nLeft, nTop, nRight, nBottom);
        RecordingCanvas recording = metaballNode.beginRecording();
        try {
            recording.translate(-nLeft, -nTop);
            fill.setColor(Color.BLACK);
            fill.setAlpha(255);
            int recSave = recording.save();
            float scale = press.value;
            if (scale != 1f) {
                recording.scale(scale, scale, shape.centerX(), shape.centerY());
            }
            recording.drawRoundRect(shape, radius, radius, fill);
            recording.restoreToCount(recSave);
            recording.drawCircle(bcx, bcy, bd / 2f, fill);
            float k = clamp(1f - Math.max(0f, bubbleGap) / (m.gap * 0.88f));
            float neckHalf = Math.min(height.value, bd) * 0.36f * k;
            float x1 = onLeft ? bcx + bd * 0.1f : shape.right - m.h * 0.25f;
            float x2 = onLeft ? shape.left + m.h * 0.25f : bcx - bd * 0.1f;
            if (neckHalf > 1f && x2 > x1) {
                box.set(x1, bcy - neckHalf, x2, bcy + neckHalf);
                recording.drawRect(box, fill);
            }
        } finally {
            metaballNode.endRecording();
        }
        metaballNode.setAlpha(alpha);
        metaballNode.setRenderEffect(RenderEffect.createChainEffect(
                RenderEffect.createColorFilterEffect(METABALL_FILTER),
                RenderEffect.createBlurEffect(blurR, blurR, Shader.TileMode.DECAL)));
        canvas.drawRenderNode(metaballNode);
    }

    private void drawBorderRoundRect(Canvas canvas, RectF rect, float radius, float alpha) {
        float stroke = Math.max(1f, 1f * m.density);
        float inset = stroke * 0.5f;
        box.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset);
        border.setStrokeWidth(stroke);
        paint(border, BORDER_COLOR, alpha);
        canvas.drawRoundRect(box, Math.max(0f, radius - inset), Math.max(0f, radius - inset), border);
    }

    private void drawBorderCircle(Canvas canvas, float cx, float cy, float r, float alpha) {
        float stroke = Math.max(1f, 1f * m.density);
        border.setStrokeWidth(stroke);
        paint(border, BORDER_COLOR, alpha);
        canvas.drawCircle(cx, cy, Math.max(0.5f, r - stroke * 0.5f), border);
    }

    private void drawPrivacyDots(Canvas canvas, RectF frame, float alpha) {
        float dotR = 3f * m.density;
        float rightEdge = frame.right - Math.max(8f * m.s, frame.height() * 0.28f);
        float cy = frame.centerY();
        if (cameraActive && micActive) {
            paint(fill, GREEN, alpha);
            canvas.drawCircle(rightEdge - dotR * 2.6f, cy, dotR, fill);
            paint(fill, ORANGE, alpha);
            canvas.drawCircle(rightEdge, cy, dotR, fill);
        } else if (cameraActive) {
            paint(fill, GREEN, alpha);
            canvas.drawCircle(rightEdge, cy, dotR, fill);
        } else if (micActive) {
            paint(fill, ORANGE, alpha);
            canvas.drawCircle(rightEdge, cy, dotR, fill);
        }
    }

    private void drawStackBadge(Canvas canvas, float cx, float cy, float alpha) {
        float r = 7.5f * m.s;
        paint(fill, BUTTON, alpha);
        canvas.drawCircle(cx, cy, r, fill);
        drawBorderCircle(canvas, cx, cy, r, alpha);
        mini.setTextSize(9f * m.s);
        paint(mini, WHITE, alpha);
        mini.setTextAlign(Paint.Align.CENTER);
        float base = cy - (mini.ascent() + mini.descent()) / 2f;
        canvas.drawText("+" + (totalItems - 2), cx, base, mini);
    }

    /** Opacity of a layer's entrance at {@code now}. */
    private static float entrance(Layer layer, long now) {
        float p = clamp((now - layer.born - layer.delay) / (float) Math.max(1L, layer.fadeIn));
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
                    drawExpandedTimer(canvas, layer, a, now);
                } else if (IslandItem.ALERT.equals(kind)) {
                    drawExpandedAlert(canvas, layer, a);
                } else if (IslandItem.FLASHLIGHT.equals(kind)) {
                    drawExpandedFlashlight(canvas, layer, a);
                } else {
                    drawExpandedActivity(canvas, layer, a, now);
                }
                for (Hit hit : layer.hits) {
                    drawHit(canvas, hit, a);
                }
                break;
            default:
                break;
        }
    }

    private float compactPrivacyReserve() {
        if (cameraActive && micActive) return 18f * m.density;
        if (cameraActive || micActive) return 11f * m.density;
        return 0f;
    }

    private void drawCompact(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float cy = f.centerY();
        float size = 23f * s;
        float inset = (f.height() - size) / 2f + 2.5f * s;
        float x = f.left + inset;
        if (m.hasCutout && x < m.cutoutRight && x + size > m.cutoutLeft
                && m.cutoutRight + 6f * s + size < f.centerX()) {
            x = m.cutoutRight + 6f * s;
        }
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
                glyphs.draw(canvas, Glyphs.PHONE, x, y, size, accent, a);
                break;
            case IslandItem.RINGER:
                drawBell(canvas, layer, x, y, size, accent, a, now);
                break;
            case IslandItem.FLASHLIGHT:
                glyphs.draw(canvas, Glyphs.FLASHLIGHT, x, y, size, accent, a);
                break;
            case IslandItem.LOW_BATTERY:
                glyphs.draw(canvas, Glyphs.WARNING, x, y, size, accent, a);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }

        float right = f.right - inset - compactPrivacyReserve();
        boolean activity = isActivity(item);
        label.setTextSize((activity && !item.hasClock() ? ACTIVITY_TEXT_SIZE : 15f) * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (IslandItem.MEDIA.equals(item.kind)) {
            wave(canvas, layer, right - 12f * s, cy, 24f * s, 15f * s, 5, accent, a, now);
        } else if (IslandItem.CALL.equals(item.kind) && !item.incoming && !item.hasClock()) {
            wave(canvas, layer, right - 12f * s, cy, 24f * s, 15f * s, 5, accent, a, now);
        } else if (item.hasClock()) {
            digits.setTextSize(15f * s);
            paint(digits, accent, a);
            drawRollingClock(canvas, layer, right, cy, digits, Paint.Align.RIGHT, accent, a, now);
        } else if (IslandItem.PROGRESS.equals(item.kind) && (item.progress >= 0 || item.indeterminate)) {
            ring(canvas, right - 10f * s, cy, 8.5f * s,
                    item.indeterminate ? 0.3f : item.progress / 100f, accent, a);
        }
        if (activity && !item.hasClock() && !layer.trailing.isEmpty()) {
            label.setTextAlign(Paint.Align.LEFT);
            float textX = compactActivityTitleLeft(f);
            float offset = layer.detail.isEmpty() ? 0f : 7.5f * s;
            paint(label, WHITE, a);
            canvas.drawText(layer.trailing, textX, base - offset, label);
            if (!layer.detail.isEmpty()) {
                paint(label, SECONDARY, a);
                canvas.drawText(layer.detail, textX, base + offset, label);
            }
        } else if (!activity && !layer.trailing.isEmpty()
                && !IslandItem.MEDIA.equals(item.kind)
                && !(IslandItem.CALL.equals(item.kind) && !item.incoming)
                && !item.hasClock()) {
            paint(label, accent, a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.trailing, right, base, label);
        }
    }

    private static boolean isActivity(IslandItem item) {
        return IslandItem.ACTIVITY.equals(item.kind) || IslandItem.PROGRESS.equals(item.kind);
    }

    private static boolean sameCompactActivity(IslandItem current, IslandItem next) {
        return next != null && isActivity(current) && IslandItem.same(current, next)
                && current.kind.equals(next.kind) && current.title.equals(next.title)
                && current.icon == next.icon && current.glyph == next.glyph && current.accent == next.accent
                && current.progress == next.progress && current.indeterminate == next.indeterminate
                && current.clockBase == next.clockBase && current.countDown == next.countDown;
    }

    private float compactActivityTitleLeft(RectF frame) {
        return Math.max(frame.left + (frame.height() + 23f * m.s) / 2f + 8f * m.s,
                m.cutoutRight > 0 ? m.cutoutRight + 7f * m.s : 0f);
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
        float inset = 16f * s + compactPrivacyReserve();
        label.setTextSize(15f * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (IslandItem.CHARGING.equals(item.kind) || IslandItem.LOW_BATTERY.equals(item.kind)) {
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(layer.title, f.left + 16f * s, base, label);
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
        if (item.glyph == null && item.icon == null) {
            glyphs.draw(canvas, IslandItem.HEADPHONES.equals(item.kind) ? Glyphs.HEADPHONES : Glyphs.DOT,
                    x, cy - size / 2f, size, WHITE, a);
        } else {
            symbol(canvas, item, x, cy - size / 2f, size, WHITE, a);
        }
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
        float ax = f.left + p;
        float ay = f.top + p + expandedHeaderTopOffset() * 0.45f;
        float size = 52f * s;
        artwork(canvas, layer, ax, ay, size, 12f * s, a);
        float tx = ax + size + 12f * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, ay + 22f * s, label);
        body.setTextSize(16f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, ay + 43f * s, body);
        wave(canvas, layer, f.right - p - 12f * s, ay + size / 2f, 24f * s, 22f * s, 6, accent(item), a, now);

        float py = ay + size + 24f * s;
        long duration = item.duration;
        long position = scrubFraction >= 0f && duration > 0
                ? Math.round(scrubFraction * duration) : position(item);
        long second = position / 1000L;
        long remainingSecond = duration > 0 ? (duration - position + 999L) / 1000L : -1L;
        if (layer.mediaSecond != second) {
            layer.mediaSecond = second;
            layer.mediaTime = format(second);
        }
        if (layer.mediaRemainingSecond != remainingSecond) {
            layer.mediaRemainingSecond = remainingSecond;
            layer.mediaRemaining = remainingSecond < 0 ? "--:--" : "-" + format(remainingSecond);
        }
        digits.setTextSize(12f * s);
        paint(digits, SECONDARY, a);
        float tb = py + 4.2f * s;
        digits.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.mediaTime, f.left + p, tb, digits);
        digits.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(layer.mediaRemaining, f.right - p, tb, digits);
        float trackLeft = f.left + p + 44f * s;
        float trackRight = f.right - p - 44f * s;
        layer.mediaTrackRect.set(trackLeft, py - 8f * s, trackRight, py + 8f * s);
        float progress = scrubFraction >= 0f ? scrubFraction
                : (duration > 0 ? position / (float) duration : 0f);
        float thickness = scrubFraction >= 0f ? 9f * s : 6f * s;
        track(canvas, trackLeft, trackRight, py, thickness, progress, 0xe6ffffff, a);
        if (scrubFraction >= 0f && trackRight > trackLeft) {
            float knobX = trackLeft + (trackRight - trackLeft) * clamp(progress);
            paint(fill, WHITE, a);
            canvas.drawCircle(knobX, py, 7f * s, fill);
        }
    }

    private void drawExpandedTimer(Canvas canvas, Layer layer, float a, long now) {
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
        label.setTextSize(15f * s);
        paint(label, accent, a);
        label.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(layer.title, f.right - p, f.top + p + 13f * s, label);
        if (item.hasClock()) {
            large.setTextSize(42f * s);
            float cy = f.bottom - p + 1f * s + (large.ascent() + large.descent()) / 2f;
            drawRollingClock(canvas, layer, f.right - p, cy, large, Paint.Align.RIGHT, accent, a, now);
        } else {
            body.setTextSize(17f * s);
            paint(body, WHITE, a);
            body.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.subtitle, f.right - p, f.bottom - p - 4f * s, body);
        }
    }

    private void drawExpandedActivity(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p + expandedHeaderTopOffset();
        int accent = accent(item);
        if (item.artwork != null) {
            artwork(canvas, layer, ix, iy, size, IslandItem.CALL.equals(item.kind) ? size / 2f : 12f * s, a);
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
        body.setTextSize(14f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, iy + 40f * s, body);
        if (!layer.detail.isEmpty()) {
            canvas.drawText(layer.detail, tx, iy + 55f * s, body);
        }
        if (item.hasClock()) {
            digits.setTextSize(18f * s);
            float cy = iy + 20f * s + (digits.ascent() + digits.descent()) / 2f;
            drawRollingClock(canvas, layer, f.right - p, cy, digits, Paint.Align.RIGHT, accent, a, now);
        } else if ((IslandItem.CHARGING.equals(item.kind) || IslandItem.LOW_BATTERY.equals(item.kind))
                && item.level >= 0) {
            float bw = 26f * s;
            float bh = 12.5f * s;
            battery(canvas, f.right - p - bw - 2.5f * s, iy + 14f * s - bh / 2f, bw, bh, item.level, accent, a);
        }
        if (item.progress >= 0 || item.indeterminate || !item.segments.isEmpty() || !item.points.isEmpty()) {
            float y = iy + (activityHeaderHeight(layer.detail) + 15f) * s;
            if (!item.segments.isEmpty()) {
                segmentedTrack(canvas, f.left + p, f.right - p, y, 6f * s, item, accent, a);
            } else {
                track(canvas, f.left + p, f.right - p, y, 6f * s,
                        item.indeterminate ? 0.3f : item.progress / 100f, accent, a);
                drawProgressPoints(canvas, f.left + p, (f.right - p) - (f.left + p), y, 6f * s,
                        item, accent, a);
            }
        }
    }

    /** Notification Drop card: sender avatar with app badge, title, and two lines. */
    private void drawExpandedAlert(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p + expandedHeaderTopOffset() * 0.75f;
        if (item.artwork != null) {
            artwork(canvas, layer, ix, iy, size, size / 2f, a);
            if (item.icon != null) {
                float badge = 19f * s;
                float bx = ix + size - badge + 3f * s;
                float by = iy + size - badge + 3f * s;
                paint(fill, 0xff000000, a);
                canvas.drawCircle(bx + badge / 2f, by + badge / 2f, badge / 2f + 2f * s, fill);
                drawable(canvas, item.icon, bx, by, badge, a, 0);
            }
        } else if (item.icon != null) {
            drawable(canvas, item.icon, ix, iy, size, a, 0);
        } else {
            int accent = accent(item);
            box.set(ix, iy, ix + size, iy + size);
            paint(fill, (accent & 0x00ffffff) | 0x38000000, a);
            canvas.drawRoundRect(box, 13f * s, 13f * s, fill);
            float g = size * 0.56f;
            symbol(canvas, item, ix + (size - g) / 2f, iy + (size - g) / 2f, g, accent, a);
        }
        boolean two = !layer.detail.isEmpty();
        float tx = ix + size + 12f * s;
        float base = iy + (two ? 17f : 20f) * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, base, label);
        body.setTextSize(15f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, base + 20f * s, body);
        if (two) {
            canvas.drawText(layer.detail, tx, base + 39f * s, body);
        }
    }

    /** Flashlight card: power target, live brightness percentage, and a draggable slider. */
    private void drawExpandedFlashlight(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p + expandedHeaderTopOffset() * 0.6f;
        int accent = accent(item);
        float tx = ix + size + 12f * s;
        label.setTextSize(16f * s);
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.title, tx, iy + 20f * s, label);
        body.setTextSize(14f * s);
        paint(body, SECONDARY, a);
        body.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(layer.subtitle, tx, iy + 39f * s, body);
        if (item.torchMaxLevel <= 1) {
            // Android 12–12L torches only have on/off; still render a tidy full beam track.
            box.set(ix, iy + size + 22f * s, f.right - p, iy + size + 26f * s);
            paint(fill, (accent & 0x00ffffff) | 0x33000000, a);
            canvas.drawRoundRect(box, 2f * s, 2f * s, fill);
        } else {
            float fraction = torchFraction >= 0f ? torchFraction
                    : TorchLevel.fraction(item.torchLevel, item.torchMaxLevel);
            float sliderY = iy + size + 24f * s;
            body.setTextSize(12f * s);
            paint(body, SECONDARY, a);
            body.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("Brightness", f.left + p, sliderY - 12f * s, body);
            digits.setTextSize(12f * s);
            paint(digits, accent, a);
            digits.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(Math.round(fraction * 100f) + "%", f.right - p, sliderY - 12f * s, digits);
            track(canvas, f.left + p, f.right - p, sliderY, 7f * s, fraction, accent, a);
            float knobX = f.left + p + (f.right - f.left - 2f * p) * clamp(fraction);
            paint(fill, WHITE, a);
            canvas.drawCircle(knobX, sliderY, 8f * s, fill);
            paint(fill, accent, a);
            canvas.drawCircle(knobX, sliderY, 4.4f * s, fill);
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
                    wave(canvas, layer, cx, cy, size * 0.82f, size * 0.7f, 5, accent, a, now);
                } else {
                    artwork(canvas, layer, x, y, size, size / 2f, a);
                }
                break;
            case IslandItem.TIMER:
                glyphs.draw(canvas, Glyphs.TIMER, x, y, size, accent, a);
                break;
            case IslandItem.CALL:
                glyphs.draw(canvas, Glyphs.PHONE, x, y, size, accent, a);
                break;
            case IslandItem.FLASHLIGHT:
                glyphs.draw(canvas, Glyphs.FLASHLIGHT, x, y, size, accent, a);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }
    }

    private void drawHit(Canvas canvas, Hit hit, float a) {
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
                glyphs.draw(canvas, hit.glyph, r.centerX() - g / 2f, r.centerY() - g / 2f, g,
                        hit.foreground, alpha);
                break;
            }
            case Hit.PILL: {
                paint(fill, hit.background, alpha);
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
                label.setTextSize(15f * m.s);
                paint(label, hit.foreground, alpha);
                label.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(hit.label, r.centerX(),
                        r.centerY() - (label.ascent() + label.descent()) / 2f, label);
                break;
            }
            case Hit.ROUTE: {
                paint(fill, hit.background, alpha);
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
                float g = r.height() * 0.56f;
                float gx = r.left + 9f * m.s;
                glyphs.draw(canvas, hit.glyph, gx, r.centerY() - g / 2f, g, hit.foreground, alpha);
                label.setTextSize(11.5f * m.s);
                paint(label, hit.foreground, alpha);
                label.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(hit.label, gx + g + 5f * m.s,
                        r.centerY() - (label.ascent() + label.descent()) / 2f, label);
                break;
            }
            default: {
                float g = Math.min(r.width(), r.height()) * 0.62f;
                glyphs.draw(canvas, hit.glyph, r.centerX() - g / 2f, r.centerY() - g / 2f, g,
                        hit.foreground, alpha);
                break;
            }
        }
        canvas.restoreToCount(save);
    }

    // ---------------------------------------------------------------- rolling numeric digits (Spec §4.2)

    private void drawRollingClock(Canvas canvas, Layer layer, float anchorX, float cy, TextPaint tp,
            Paint.Align align, int color, float a, long now) {
        String curr = clock(layer, now);
        if (curr.isEmpty()) {
            return;
        }
        float lineH = tp.descent() - tp.ascent();
        float baseOffset = -(tp.ascent() + tp.descent()) / 2f;
        float progress = 1f;
        if (layer.clockRollStart >= 0 && !layer.prevClockText.isEmpty()
                && layer.prevClockText.length() == curr.length()) {
            float raw = clamp((now - layer.clockRollStart) / (float) ROLL_MS);
            progress = 1f - (1f - raw) * (1f - raw) * (1f - raw);
        }
        if (progress >= 0.999f || layer.prevClockText.length() != curr.length()) {
            tp.setTextAlign(align);
            paint(tp, color, a);
            canvas.drawText(curr, anchorX, cy + baseOffset, tp);
            return;
        }

        float totalW = tp.measureText(curr);
        float startX = align == Paint.Align.RIGHT ? anchorX - totalW
                : (align == Paint.Align.CENTER ? anchorX - totalW / 2f : anchorX);
        int save = canvas.save();
        digitClip.set(startX - 2f, cy - lineH * 0.62f, startX + totalW + 2f, cy + lineH * 0.62f);
        canvas.clipRect(digitClip);

        float shift = lineH * 0.68f;
        float dir = layer.item.countDown ? -1f : 1f;
        float cursorX = startX;
        tp.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < curr.length(); i++) {
            String nextCh = curr.substring(i, i + 1);
            String prevCh = layer.prevClockText.substring(i, i + 1);
            float charW = tp.measureText(nextCh);
            if (nextCh.equals(prevCh)) {
                paint(tp, color, a);
                canvas.drawText(nextCh, cursorX, cy + baseOffset, tp);
            } else {
                float oldAlpha = a * (1f - progress);
                float newAlpha = a * progress;
                if (oldAlpha > 0.02f) {
                    paint(tp, color, oldAlpha);
                    canvas.drawText(prevCh, cursorX, cy + baseOffset + dir * shift * progress, tp);
                }
                if (newAlpha > 0.02f) {
                    paint(tp, color, newAlpha);
                    canvas.drawText(nextCh, cursorX, cy + baseOffset - dir * shift * (1f - progress), tp);
                }
            }
            cursorX += charW;
        }
        canvas.restoreToCount(save);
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
                if (isActivity(item) && !item.hasClock()) {
                    label.setTextSize(ACTIVITY_TEXT_SIZE * s);
                    float endPadding = (item.progress >= 0 || item.indeterminate ? 38f : 10f) * s
                            + compactPrivacyReserve();
                    float available = f.right - endPadding - compactActivityTitleLeft(f);
                    String[] lines = twoLines(item.title, label, available);
                    layer.trailing = lines[0];
                    layer.detail = lines[1];
                } else {
                    label.setTextSize(15f * s);
                    float trailingDp = IslandItem.FLASHLIGHT.equals(item.kind) ? 78f : 64f;
                    float maxRight = Math.max(24f * s,
                            trailingDp * s - compactPrivacyReserve());
                    float rightEdge = f.right - ((f.height() - 23f * s) / 2f + 2.5f * s)
                            - compactPrivacyReserve();
                    if (m.hasCutout && m.cutoutRight > f.left && m.cutoutRight < rightEdge - 16f * s) {
                        maxRight = Math.min(maxRight, rightEdge - m.cutoutRight - 6f * s);
                    }
                    String compactText = IslandItem.NAVIGATION.equals(item.kind) && !item.badge.isEmpty()
                            ? item.badge : item.title;
                    layer.trailing = fit(compactText, label, maxRight);
                    layer.detail = "";
                }
                break;
            case WIDE:
                label.setTextSize(15f * s);
                float wideLeftLimit = m.hasCutout && m.cutoutLeft > f.left + 60f * s
                        && m.cutoutRight < f.right - 60f * s
                        ? Math.max(40f * s, m.cutoutLeft - (f.left + 16f * s) - 6f * s)
                        : f.width() * 0.5f;
                float wideRightLimit = m.hasCutout && m.cutoutRight < f.right - 40f * s
                        ? Math.max(36f * s, f.right - (16f * s + compactPrivacyReserve()) - m.cutoutRight - 6f * s)
                        : f.width() * 0.34f - compactPrivacyReserve();
                if (IslandItem.CHARGING.equals(item.kind) || IslandItem.LOW_BATTERY.equals(item.kind)) {
                    layer.title = fit(item.title, label, wideLeftLimit);
                    layer.trailing = item.level >= 0 ? item.level + "%" : "";
                } else {
                    float titleStart = (f.height() - 23f * s) / 2f + 2.5f * s + 23f * s + 9f * s;
                    float symLeftLimit = m.hasCutout && m.cutoutLeft > f.left + titleStart + 20f * s
                            && m.cutoutRight < f.right - 60f * s
                            ? m.cutoutLeft - (f.left + titleStart) - 6f * s
                            : f.width() * 0.52f - 40f * s;
                    layer.title = fit(item.title, label, symLeftLimit);
                    body.setTextSize(15f * s);
                    layer.trailing = fit(item.subtitle, body, wideRightLimit);
                }
                break;
            case EXPANDED:
                if (IslandItem.MEDIA.equals(item.kind)) {
                    prepareMedia(layer);
                } else if (IslandItem.TIMER.equals(item.kind)) {
                    prepareTimer(layer);
                } else if (IslandItem.ALERT.equals(item.kind)) {
                    prepareAlert(layer);
                } else if (IslandItem.FLASHLIGHT.equals(item.kind)) {
                    prepareFlashlight(layer);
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
        float ay = f.top + p + expandedHeaderTopOffset() * 0.45f;
        float tx = f.left + p + 52f * s + 12f * s;
        float tr = f.right - p - 24f * s - 14f * s;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, tr - tx);
        body.setTextSize(16f * s);
        layer.subtitle = fit(item.subtitle, body, tr - tx);
        float cy = ay + 52f * s + 24f * s + 42f * s;
        float cx = f.centerX();
        float half = 26f * s;
        layer.hits.add(new Hit(new RectF(cx - 88f * s - half, cy - half, cx - 88f * s + half, cy + half),
                item.previous, Hit.PLAIN, Glyphs.PREVIOUS, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx - half, cy - half, cx + half, cy + half), item.toggle,
                Hit.PLAIN, item.playing ? Glyphs.PAUSE : Glyphs.PLAY, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx + 88f * s - half, cy - half, cx + 88f * s + half, cy + half),
                item.next, Hit.PLAIN, Glyphs.NEXT, 0, WHITE));

        if (!item.audioOutput.isEmpty() && item.audioOutputAction != null) {
            label.setTextSize(11.5f * s);
            String outLabel = fit(item.audioOutput, label, 82f * s);
            float pillH = 26f * s;
            float pillW = Math.min(116f * s, 28f * s + label.measureText(outLabel));
            float rx = f.right - p;
            float lx = Math.max(cx + 88f * s + half + 6f * s, rx - pillW);
            if (rx - lx >= 44f * s) {
                Hit route = new Hit(new RectF(lx, cy - pillH / 2f, rx, cy + pillH / 2f),
                        new IslandItem.Action(outLabel, IslandItem.Action.DEFAULT, null, item.audioOutputAction),
                        Hit.ROUTE, Glyphs.SPEAKER, BUTTON, SECONDARY);
                route.label = outLabel;
                layer.hits.add(route);
            }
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

    private void prepareAlert(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float tx = f.left + p + 46f * s + 12f * s;
        float width = f.right - p - tx;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, width);
        body.setTextSize(15f * s);
        String[] lines = twoLines(item.subtitle, body, width);
        layer.subtitle = lines[0];
        layer.detail = lines[1];
    }

    private void prepareFlashlight(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float iy = f.top + p + expandedHeaderTopOffset() * 0.6f;
        float tx = f.left + p + size + 12f * s;
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, f.right - p - tx);
        body.setTextSize(14f * s);
        layer.subtitle = fit(item.subtitle, body, f.right - p - tx);
        if (item.torchMaxLevel > 1) {
            float sliderY = iy + size + 24f * s;
            // Generous vertical padding so the track is easy to grab without stealing card taps.
            layer.torchTrackRect.set(f.left + p, sliderY - 14f * s,
                    f.right - p, sliderY + 14f * s);
        } else {
            layer.torchTrackRect.setEmpty();
        }
        IslandItem.Action power = item.toggle != null ? item.toggle : item.action(IslandItem.Action.CANCEL);
        if (power != null) {
            int accent = accent(item);
            layer.hits.add(new Hit(new RectF(f.left + p, iy, f.left + p + size, iy + size), power,
                    Hit.CIRCLE, Glyphs.FLASHLIGHT, (accent & 0x00ffffff) | 0x40000000, accent));
        }
    }

    private static String[] twoLines(String text, TextPaint paint, float width) {
        String[] lines = {"", ""};
        if (text == null || width <= 0f) {
            return lines;
        }
        String flat = text.replace('\n', ' ').trim();
        if (flat.isEmpty()) {
            return lines;
        }
        int count = paint.breakText(flat, true, width, null);
        if (count >= flat.length()) {
            lines[0] = flat;
            return lines;
        }
        int cut = flat.lastIndexOf(' ', count);
        if (cut < count / 2) {
            cut = count;
        }
        lines[0] = flat.substring(0, cut).trim();
        lines[1] = fit(flat.substring(cut).trim(), paint, width);
        return lines;
    }

    private void prepareActivity(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.s;
        float p = 18f * s;
        float size = 46f * s;
        float iy = f.top + p + expandedHeaderTopOffset();
        float tx = f.left + p + size + 12f * s;
        float clockWidth = 0f;
        if (item.hasClock()) {
            digits.setTextSize(18f * s);
            clockWidth = digits.measureText("00:00:00") + 10f * s;
        } else if (IslandItem.CHARGING.equals(item.kind) || IslandItem.LOW_BATTERY.equals(item.kind)) {
            clockWidth = 40f * s;
        }
        label.setTextSize(16f * s);
        layer.title = fit(item.title, label, f.right - p - clockWidth - tx);
        String[] lines = activityLines(item, f.width());
        layer.subtitle = lines[0];
        layer.detail = lines[1];
        int count = Math.min(3, item.actions.size());
        if (count == 0) {
            return;
        }
        float y = iy + (activityHeaderHeight(layer.detail) + 14f) * s;
        if (item.progress >= 0 || item.indeterminate || !item.segments.isEmpty() || !item.points.isEmpty()) {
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

    private String[] activityLines(IslandItem item, float width) {
        body.setTextSize(14f * m.s);
        float textWidth = width - (18f + 46f + 12f + 18f) * m.s;
        int separator = item.subtitle.indexOf(" · ");
        if (separator > 0 && body.measureText(item.subtitle) > textWidth) {
            String first = item.subtitle.substring(0, separator);
            if (body.measureText(first) <= textWidth) {
                return new String[]{first, fit(item.subtitle.substring(separator + 3), body, textWidth)};
            }
        }
        return twoLines(item.subtitle, body, textWidth);
    }

    private static float activityHeaderHeight(String secondLine) {
        return secondLine.isEmpty() ? 46f : 58f;
    }

    // ---------------------------------------------------------------- pieces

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
        if (item.icon != null && isActivity(item)) {
            drawable(canvas, item.icon, x, y, size, a, 0);
        } else if (item.glyph != null) {
            drawable(canvas, item.glyph, x, y, size, a, color);
        } else if (item.icon != null) {
            drawable(canvas, item.icon, x, y, size, a, 0);
        } else {
            int glyph;
            switch (item.kind) {
                case IslandItem.NAVIGATION: glyph = Glyphs.ARROW; break;
                case IslandItem.CHARGING: glyph = Glyphs.BOLT; break;
                case IslandItem.LOW_BATTERY: glyph = Glyphs.WARNING; break;
                case IslandItem.HEADPHONES: glyph = Glyphs.HEADPHONES; break;
                case IslandItem.TIMER: glyph = Glyphs.TIMER; break;
                case IslandItem.CALL: glyph = Glyphs.PHONE; break;
                case IslandItem.MEDIA: glyph = Glyphs.NOTE; break;
                case IslandItem.FLASHLIGHT: glyph = Glyphs.FLASHLIGHT; break;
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
        if (layer.wave <= 0.02f) {
            // Paused: flat 4.dp dots instead of a frozen waveform (Spec §4.2).
            float dot = Math.max(1.4f * m.s, barWidth * 0.44f);
            paint(fill, color, a * 0.9f);
            for (int i = 0; i < bars; i++) {
                canvas.drawCircle(start + i * step, cy, dot, fill);
            }
            return;
        }
        line.setStrokeWidth(barWidth);
        paint(line, color, a);
        for (int i = 0; i < bars; i++) {
            // Three detuned sines at different speeds read as organic audio without ever opening
            // the microphone (no Visualizer / RECORD_AUDIO, so no orange privacy dot).
            double motion = 0.52 + 0.24 * Math.sin(t * 5.3 + i * 1.9)
                    + 0.16 * Math.sin(t * 8.9 + i * 2.7 + 1.1)
                    + 0.08 * Math.sin(t * 13.7 + i * 4.3 + 2.2);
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

    private void segmentedTrack(Canvas canvas, float left, float right, float cy, float thickness,
            IslandItem item, int fallbackColor, float a) {
        if (right <= left) {
            return;
        }
        int totalLen = 0;
        for (IslandItem.ProgressSegment seg : item.segments) {
            totalLen += seg.length;
        }
        if (totalLen <= 0) {
            track(canvas, left, right, cy, thickness, item.progress / 100f, fallbackColor, a);
            return;
        }
        float totalW = right - left;
        float gap = 3f * m.s;
        float usableW = Math.max(1f, totalW - gap * Math.max(0, item.segments.size() - 1));
        float fillUntil = item.progress >= 0 ? left + totalW * clamp(item.progress / 100f) : left;
        float cursor = left;
        for (IslandItem.ProgressSegment seg : item.segments) {
            float segW = usableW * (seg.length / (float) totalLen);
            float segRight = cursor + segW;
            box.set(cursor, cy - thickness / 2f, segRight, cy + thickness / 2f);
            int segColor = seg.color != 0 ? (seg.color | 0xff000000) : fallbackColor;
            paint(fill, TRACK, a);
            canvas.drawRoundRect(box, thickness / 2f, thickness / 2f, fill);
            if (fillUntil > cursor + 0.5f) {
                float filledEnd = Math.min(segRight, fillUntil);
                box.set(cursor, cy - thickness / 2f, Math.max(filledEnd, cursor + Math.min(segW, thickness)),
                        cy + thickness / 2f);
                paint(fill, segColor, a);
                canvas.drawRoundRect(box, thickness / 2f, thickness / 2f, fill);
            }
            cursor = segRight + gap;
        }
        drawProgressPoints(canvas, left, totalW, cy, thickness, item, fallbackColor, a);
    }

    private void drawProgressPoints(Canvas canvas, float left, float totalW, float cy, float thickness,
            IslandItem item, int fallbackColor, float a) {
        if (item.points.isEmpty()) {
            return;
        }
        float outerR = thickness * 0.85f;
        float innerR = thickness * 0.48f;
        for (IslandItem.ProgressPoint pt : item.points) {
            float px = left + totalW * clamp(pt.position / 100f);
            paint(fill, Color.BLACK, a);
            canvas.drawCircle(px, cy, outerR, fill);
            int ptColor = pt.color != 0 ? (pt.color | 0xff000000) : fallbackColor;
            paint(fill, ptColor, a);
            canvas.drawCircle(px, cy, innerR, fill);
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

    private String clock(Layer layer, long now) {
        IslandItem item = layer.item;
        long elapsed = SystemClock.elapsedRealtime();
        long ms = item.countDown ? item.clockBase - elapsed : elapsed - item.clockBase;
        long seconds = item.countDown ? (Math.max(0L, ms) + 999L) / 1000L : Math.max(0L, ms) / 1000L;
        if (seconds != layer.clockSecond) {
            if (!layer.clockText.isEmpty() && layer.clockSecond != Long.MIN_VALUE) {
                layer.prevClockText = layer.clockText;
                layer.clockRollStart = now;
            }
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
        if (item.accent != 0) {
            return item.accent;
        }
        switch (item.kind) {
            case IslandItem.TIMER: return ORANGE;
            case IslandItem.CALL:
            case IslandItem.CHARGING: return GREEN;
            case IslandItem.LOW_BATTERY: return RED;
            case IslandItem.NAVIGATION:
            case IslandItem.PROGRESS: return BLUE;
            case IslandItem.MEDIA: return PINK;
            case IslandItem.FLASHLIGHT: return 0xffffd60a;
            case IslandItem.RINGER: return item.level == 0 ? RED : WHITE;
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
