package dev.island.ui;

import android.content.Context;
import android.graphics.Bitmap;
import dev.island.events.LiveLook;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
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
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Draws the island. Its window never moves or resizes while it animates: every shape change is a
 * spring evaluated on the display's own frame clock, and content cross-fades through a blur.
 */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic overlay with required runtime callbacks.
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
    static final class Metrics {
        float s, density, lockW, lockH;
        boolean lockWidthSet;
        float compactScale;
        float activityH, bannerH, lensCenter, verticalShift;
        boolean customCompact, customBanner, customMusic;
        float cardScale;
        float typeScale;
        float cx;
        float top;
        float h;
        float idleW;
        float compactW;
        float musicW;
        float playerW;
        PlayerLayout player;
        float cutoutLeft;
        float cutoutRight;
        float wideW;
        float expandedW;
        float expandedRadius;
        float screenWidth;
        float edge;
        float headerInset;
        float gap;
        float availableHeight;
        int speed, bounce, rounding;
        /** Expanded card material, one of the Material constants. */
        int material;
        int lyricOffset;
        boolean artFade;
        java.util.Map<String,LiveLook> looks=java.util.Collections.emptyMap();
        /** Reduce motion: cross-fades only, no overshoot, blur, scale, slide or stretch. */
        boolean reduced;
        boolean glow, shadow, tint, economy;
        /** Draw music artwork as a spinning record. */
        int playerStyle, waveStyle;
        boolean networkRate;
        boolean vinyl;
        /** The lyrics folder the user picked, or null when lyrics are off. */
        String lyricsFolder;
    }

    static final class Hit {
        static final int PLAIN = 0;
        static final int CIRCLE = 1;
        static final int PILL = 2;
        static final int TEXT = 3;
        static final int COUNTER = 4;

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

        static boolean same(Hit first, Hit next) {
            return first == next || first != null && next != null && first.rect.equals(next.rect)
                    && first.style == next.style && first.glyph == next.glyph
                    && IslandItem.Action.same(first.action, next.action);
        }
    }

    private static final class Layer {
        IslandItem item;
        final int mode;
        final RectF frame = new RectF();
        long born;
        final long delay;
        long dying = -1;
        float alphaAtDeath = 1f;
        RenderNode node;
        /** Android 12 blur for this layer, reused while its quantised radius stays the same. Kept as
         * Object so Android 10 and 11 never resolve the RenderEffect class. */
        Object blurEffect;
        float blurRadius = -1f;
        String title = "";
        String subtitle = "";
        String output = "";
        /** Second line of a live activity. */
        String detail = "";
        String trailing = "";
        final ArrayList<Hit> hits = new ArrayList<>(4);
        int contentHits;
        float footer;
        int slide;
        float wave;
        float unit, bannerStart;
        boolean adjusted;
        long rateAt, bytes;
        String rate = "";
        PillBounds.Music music;
        PillBounds.Alert alert;
        PillBounds.Banner banner;
        StaticLayout headline;
        StaticLayout message;
        long artStart;
        Bitmap shaderSource;
        BitmapShader shader;
        long clockSecond = Long.MIN_VALUE;
        String clockText = "";
        float callTitleWidth = -1f;
        long mediaSecond = -1;
        long mediaRemainingSecond = -1;
        String mediaTime = "";
        String mediaRemaining = "--:--";
        dev.island.events.Lyrics lyrics;
        String lyricsTitle, lyricsArtist;
        int lyricIndex = -2;
        String lyric = "";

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

    private final Spring centerX = new Spring(0f, 0.2f);
    private final Spring width = new Spring(0f, 0.2f);
    private final Spring height = new Spring(0f, 0.2f);
    private final Spring opacity = new Spring(0f, 0.002f);
    private final Spring press = new Spring(1f, 0.0004f);
    private final Spring stretchX = new Spring(0f, 0.2f);
    private final Spring stretchY = new Spring(0f, 0.2f);
    private final Spring bubbleX = new Spring(0f, 0.2f);
    private final Spring bubbleD = new Spring(0f, 0.2f);
    private final Spring bubblePress = new Spring(1f, 0.0004f);
    private final Spring callExpansion = new Spring(0f, .001f);
    private float compactDotX, compactDotScale, expandedTimerRight;
    private float bubbleHeight;
    private final Spring lensOffset = new Spring(0f, .2f);
    private final Spring[] springs = {lensOffset, callExpansion, centerX, width, height, opacity, press, stretchX, stretchY, bubbleX,
            bubbleD, bubblePress};

    private final ArrayList<Layer> layers = new ArrayList<>(3);
    private final RectF targetIsland = new RectF();
    private final RectF targetBubble = new RectF();
    private Metrics m, pillMetrics, cardMetrics;
    private Layer bubbleLayer;
    private IslandItem primary;
    private IslandItem secondary;
    private int mode = HIDDEN;
    private IslandItem.Action replyAction;
    private boolean controlsChanged;
    private int waitingAlerts;
    private StackControls stack;
    private int switchDirection;

    void setStack(StackControls next) {
        if (stack == next || stack != null && stack.same(next)) return;
        stack = next;
        controlsChanged = true;
    }

    void setWaitingAlerts(int count) {
        if (waitingAlerts == count) return;
        waitingAlerts = count;
        controlsChanged = true;
    }

    private String alertTitle(IslandItem item) {
        return waitingAlerts > 0 && IslandItem.ALERT.equals(item.kind)
                ? getContext().getString(dev.island.R.string.queued_title, waitingAlerts, item.title)
                : item.compactTitle;
    }

    void slide(int direction) { switchDirection = direction; }

    void setReply(String label, Runnable onClick) {
        if (java.util.Objects.equals(label, replyAction == null ? null : replyAction.label)) return;
        replyAction = label == null ? null : new IslandItem.Action(label, IslandItem.Action.DEFAULT, null, onClick);
        controlsChanged = true;
    }
    private long lastFrame;
    private boolean settled = true;
    private final android.graphics.LinearGradient frost = new android.graphics.LinearGradient(0, 0, 0, 1,
            new int[] {0x1fffffff, 0x08ffffff, 0x00ffffff}, new float[] {0f, .35f, 1f}, Shader.TileMode.CLAMP);
    private final android.graphics.Matrix frostMatrix = new android.graphics.Matrix();
    private final Paint frostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Screen offset of this window's top edge that Android would not let the renderer undo. */
    private int originY;
    private float durationScale = 1f;
    private IslandItem.Action pressedAction;
    private boolean leftBubble;
    private long scrubPosition = -1;

    private float greeting;
    private int indicator;
    private boolean squareMic;

    void welcome(float amount) {
        greeting = amount;
        invalidate();
    }

    void setIndicator(int next, boolean square) {
        if (next == indicator && square == squareMic) return;
        boolean spaceChanged = (indicator == PrivacyDot.NONE) != (next == PrivacyDot.NONE);
        indicator = next;
        squareMic = square;
        Layer layer = liveLayer();
        if (spaceChanged && layer != null && layer.adjusted && (layer.banner != null || layer.music != null)) {
            prepare(layer);
        }
        invalidate();
    }

    void blank() {
        setScene(null, HIDDEN, null);
        clearContent();
        snapAll();
    }

    /** Remove old pixels, including fading layers, before presenting a privacy-safe scene. */
    void clearContent() {
        primary = secondary = null;
        controlsChanged = true;
        layers.clear();
        bubbleD.snap(0f);
        bubbleLayer = null;
        pressedAction = null;
        scrubPosition = -1;
        press.snap(1f);
        bubblePress.snap(1f);
        stretchX.snap(0f);
        stretchY.snap(0f);
        contentNode.discardDisplayList();
    }

    boolean onSeekBar(float x, float y) {
        if (mode != EXPANDED || primary == null || primary.seek == null || primary.duration <= 0) return false;
        float center = targetIsland.top + m.player.headerInset + m.player.seekY;
        float inset = m.player.seekInset - 8f * m.s;
        return Math.abs(y - center) <= m.player.seekHalfHeight
                && x >= targetIsland.left + inset && x <= targetIsland.right - inset;
    }

    long scrub(float x) {
        float left = targetIsland.left + m.player.seekInset;
        float span = m.player.seekSpan(targetIsland.width());
        scrubPosition = (long) (clamp((x - left) / span) * primary.duration);
        invalidate();
        return scrubPosition;
    }

    void cancelScrub() {
        scrubPosition = -1;
        invalidate();
    }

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
    void setMetrics(Metrics metrics, Metrics cards) {
        pillMetrics = metrics;
        cardMetrics = cards;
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
        // Dragging a width slider must not restart the content fade on every frame.
        Layer layer = liveLayer();
        if (layer != null) layer.born = SystemClock.uptimeMillis() - layer.delay - FADE_IN;
        snapAll();
    }

    // Notification and broadcast snapshots rebuild the same anonymous item. Only a
    // genuine phase, method or timestamp change should retarget its springs.
    private static boolean sameLockMotif(IslandItem current, IslandItem next) {
        return current != null && next != null && IslandItem.LOCK.equals(current.kind)
                && IslandItem.LOCK.equals(next.kind) && IslandItem.same(current, next)
                && current.symbolSince == next.symbolSince && current.level == next.level
                && current.symbol == next.symbol && current.title.equals(next.title);
    }

    private boolean lockedIdle;

    void setLockedIdle(boolean locked) {
        if (lockedIdle != locked) controlsChanged = true;
        lockedIdle = locked;
    }

    void setScene(IslandItem nextPrimary, int nextMode, IslandItem nextSecondary) {
        if (m == null) {
            primary = nextPrimary;
            secondary = nextSecondary;
            mode = nextMode;
            return;
        }
        if (!controlsChanged && nextMode != HIDDEN && mode == nextMode && secondary == nextSecondary
                && (primary == nextPrimary || sameLockMotif(primary, nextPrimary))) {
            return;
        }
        controlsChanged = false;
        if (nextMode != HIDDEN) {
            m = nextPrimary == null || IslandItem.MEDIA.equals(nextPrimary.kind) ? pillMetrics : cardMetrics;
        }
        Layer top = liveLayer();
        if (mode == COMPACT && nextMode == COMPACT && secondary == nextSecondary && top != null
                && sameCompactActivity(top.item, nextPrimary)) {
            // Text that only appears when expanded can update without redrawing the compact pill.
            top.item = nextPrimary;
            primary = nextPrimary;
            return;
        }
        durationScale = Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) * switch (m.speed) {
                    case 0 -> 1.30f;
                    case 2 -> .70f;
                    case 3 -> 0f;
                    default -> 1f;
                };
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
        width.target = widthFor(nextMode, nextPrimary);
        StaticLayout message = nextMode == EXPANDED && nextPrimary != null
                && IslandItem.ALERT.equals(nextPrimary.kind) && !nextPrimary.subtitle.isEmpty()
                ? alertText(nextPrimary.subtitle, messageWidth(nextPrimary), 15f * m.cardScale * m.typeScale, 2) : null;
        float header = 0;
        if (nextMode == EXPANDED) {
            header = nextPrimary != null && IslandItem.MEDIA.equals(nextPrimary.kind)
                    ? m.player.headerInset : m.headerInset;
        }
        height.target = heightFor(nextMode, nextPrimary, message) + header;
        float footer = nextMode == EXPANDED && stack != null && stack.hasRow()
                && height.target + 48f * m.s <= m.availableHeight ? 48f * m.s : 0;
        height.target += footer;
        opacity.target = nextMode == HIDDEN ? 0f : 1f;
        float tw = width.target;
        float cx = PillBounds.center(m.cx, tw, m.screenWidth, m.edge);
        centerX.target = cx;
        if (appearing || centerX.value == 0f) centerX.snap(cx);
        float capsuleTop = m.top;
        boolean capsule = nextMode == WIDE || nextMode == COMPACT && nextPrimary != null
                && !IslandItem.LOCK.equals(nextPrimary.kind);
        if (capsule && m.lensCenter > 0 && height.target != m.h) {
            capsuleTop = Math.max(0, Math.max(0, m.lensCenter - height.target / 2f) + m.verticalShift);
        }
        lensOffset.target = capsuleTop - m.top;
        if (appearing) lensOffset.snap(lensOffset.target);
        targetIsland.set(cx - tw / 2f, capsuleTop, cx + tw / 2f, capsuleTop + height.target);

        boolean showsContent = nextPrimary != null && nextMode != HIDDEN && nextMode != IDLE;
        boolean lockScene = showsContent && IslandItem.LOCK.equals(nextPrimary.kind);
        // Reuse the closed padlock layer when the shackle starts opening. A notification
        // refresh can rebuild the item but must not create another entrance animation.
        if (top != null && showsContent && top.mode == nextMode
                && (IslandItem.same(top.item, nextPrimary)
                    || lockScene && IslandItem.LOCK.equals(top.item.kind))) {
            if (m.artFade && IslandItem.MEDIA.equals(nextPrimary.kind) && nextPrimary.artwork != null
                    && top.item.artwork != nextPrimary.artwork && !m.reduced && !m.economy && durationScale > 0)
                top.artStart = now;
            top.item = nextPrimary;
            top.frame.set(targetIsland);
            top.frame.top += header;
            top.footer = footer;
            top.frame.bottom -= footer;
            top.message = message;
            prepare(top);
        } else {
            for (Layer layer : layers) {
                if (layer.dying < 0) {
                    layer.alphaAtDeath = entrance(layer, now);
                    layer.slide = switchDirection;
                    layer.dying = now;
                }
            }
            if (showsContent) {
                long delay;
                if (lockScene) {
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
                Layer layer = new Layer(nextPrimary, nextMode, targetIsland, now, delay);
                if (durationScale <= 0f) layer.born = now - delay - 1_200L;
                layer.slide = switchDirection;
                layer.footer = footer;
                layer.frame.bottom -= footer;
                layer.frame.top += header;
                layer.message = message;
                prepare(layer);
                layers.add(layer);
            }
        }
        if (timedCall(nextPrimary)) {
            float target = nextMode == EXPANDED ? 1f : 0f;
            if (!timedCall(primary) || m.reduced) callExpansion.snap(target);
            else callExpansion.target = target;
            if (nextMode == EXPANDED) expandedTimerRight = targetIsland.right - 18f * m.cardScale;
            else if (nextMode == COMPACT) {
                compactDotX = liveLayer().alert.dotX;
                compactDotScale = liveLayer().unit;
            }
        } else callExpansion.snap(0f);
        primary = nextPrimary;
        mode = nextMode;
        switchDirection = 0;

        bubbleHeight = capsule ? height.target : m.h;
        boolean showBubble = nextSecondary != null && (nextMode == COMPACT || nextMode == WIDE);
        float center = PillBounds.bubble(cx, tw, bubbleHeight, m.gap, m.screenWidth, m.edge);
        showBubble &= !Float.isNaN(center);
        if (showBubble) {
            boolean wasLeft = leftBubble;
            leftBubble = center < cx;
            if (wasLeft != leftBubble) bubbleD.snap(0f);
            if (bubbleD.value < 0.5f) {
                bubbleX.snap(cx + (leftBubble ? -1 : 1) * (width.value - bubbleHeight) / 2f);
                bubbleD.snap(bubbleHeight * 0.45f);
            }
            bubbleX.target = center;
            bubbleD.target = bubbleHeight;
            targetBubble.set(center - bubbleHeight / 2f, capsuleTop, center + bubbleHeight / 2f, capsuleTop + bubbleHeight);
            if (bubbleLayer == null || !IslandItem.same(bubbleLayer.item, nextSecondary)) {
                bubbleLayer = new Layer(nextSecondary, MINIMAL, targetBubble, now, 0);
            } else {
                bubbleLayer.item = nextSecondary;
            }
        } else {
            bubbleX.target = cx + (leftBubble ? -1 : 1) * (tw - bubbleHeight) / 2f;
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
        int bounce = m == null ? 2 : m.bounce;
        boolean reduced = m != null && m.reduced;
        if (to != HIDDEN || reduced) {
            damping = dev.island.MotionStyle.damping(bounce, reduced, damping);
        }
        centerX.configure(response, damping);
        width.configure(response, damping);
        callExpansion.configure(response, damping);
        height.configure(response, Math.min(1f, damping + 0.04f));
        lensOffset.configure(response, Math.min(1f, damping + 0.04f));
        opacity.configure(to == HIDDEN ? 0.3f : 0.2f, 1f);
    }

    private float widthFor(int target, IslandItem item) {
        boolean music = item != null && IslandItem.MEDIA.equals(item.kind);
        switch (target) {
            case IDLE: return lockedIdle && m.lockWidthSet ? m.lockW : m.idleW;
            case COMPACT:
                if (item != null && IslandItem.LOCK.equals(item.kind)) return m.lockW;
                return music ? m.musicW : m.compactW;
            case WIDE: return m.wideW;
            case EXPANDED: return music ? m.playerW : m.expandedW;
            default: return m.idleW * 0.5f;
        }
    }

    private float heightFor(int target, IslandItem item, StaticLayout message) {
        if (target == HIDDEN) {
            return m.h * 0.7f;
        }
        if (target == IDLE && lockedIdle) return m.lockH;
        if (target == COMPACT && item != null && IslandItem.LOCK.equals(item.kind)) return m.lockH;
        if (target == COMPACT && m.activityH > 0) return m.activityH;
        if (target == WIDE && m.bannerH > 0) return m.bannerH;
        if (target != EXPANDED || item == null) {
            return m.h;
        }
        float s = m.cardScale;
        if (IslandItem.MEDIA.equals(item.kind)) {
            return m.player.height + (hasMediaOptions(item) ? 48f * m.s : 0);
        }
        if (IslandItem.TIMER.equals(item.kind)) {
            return 88f * s;
        }
        if (IslandItem.ALERT.equals(item.kind)) {
            return PillBounds.messageHeight(s, message == null ? 0 : message.getHeight());
        }
        float h = 18f + activityHeaderHeight(activityLines(item, m.expandedW)[1]) + 18f;
        if (item.progress >= 0 || item.indeterminate) {
            h += 18f;
        }
        if (!item.actions.isEmpty()) {
            h += 14f + 42f;
        }
        return h * s;
    }

    private boolean hasMediaOptions(IslandItem item) {
        return !item.actions.isEmpty() && m.player.height + m.player.headerInset + 48f * m.s <= m.availableHeight;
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
        press.target = island && (m == null || !m.reduced) ? (mode == IDLE ? 1.07f : 1.045f) : 1f;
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
        float limit = m.reduced ? 0f : 15f * m.s;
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
        float damping = m.reduced || m.bounce == 0 ? 1f : m.bounce == 1 ? .88f : m.bounce == 3 ? .46f : .60f;
        stretchX.configure(0.42f, damping);
        stretchY.configure(0.42f, damping);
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
            // A disabled control still owns its space. Never fall through to opening the app.
            if (hit.rect.contains(x, y)) return hit;
            // Preserve the thumb targets when a timer or activity button is drawn smaller.
            if (hit.style == Hit.CIRCLE || hit.style == Hit.PILL) {
                boolean timer = IslandItem.TIMER.equals(layer.item.kind);
                RectF r = hit.rect;
                if (Math.abs(x - r.centerX()) < PillBounds.hitHalf(r.width(), m.s, timer)
                        && Math.abs(y - r.centerY()) < PillBounds.hitHalf(r.height(), m.s, timer)) {
                    return hit;
                }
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
        return (int) Math.ceil(m.top + Math.max(lensOffset.value, lensOffset.target) + h * 1.1f + 20f * m.s) - originY;
    }

    /**
     * Window height that fits the tallest expanded layout. Resizing a window costs tens of
     * milliseconds, so the island's window is sized once when it appears and then left alone.
     */
    int maximumHeight() {
        if (m == null) {
            return 1;
        }
        float max = Math.max(168f * m.s + m.headerInset, m.player.height + m.player.headerInset);
        return (int) Math.ceil(m.top + max * 1.1f + 20f * m.s) - originY;
    }

    /**
     * Draw in screen coordinates even if this window starts lower than requested. The touch
     * window and the island rectangles stay in screen coordinates either way.
     */
    void setOrigin(int y) {
        if (y == originY) return;
        originY = y;
        invalidate();
    }

    // ---------------------------------------------------------------- frame loop

    private void kick() {
        removeCallbacks(refresh);
        if (durationScale <= 0f && m != null) snapAll();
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

        if (originY != 0) {
            int restore = canvas.save();
            canvas.translate(0, -originY);
            drawScene(canvas, now);
            canvas.restoreToCount(restore);
        } else {
            drawScene(canvas, now);
        }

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
            if (layer.artStart > 0 && now - layer.artStart < FADE_IN) busy = true;
            if (pulse(layer, now)) busy = true;
            if (layer.item != null && IslandItem.RINGER.equals(layer.item.kind)
                    && now - layer.born < 1100) {
                busy = true;
            }
            if (layer.item != null && moving(layer, now)) busy = true;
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

    private long refreshDelay(IslandItem item, int layerMode, long elapsed) {
        if (item == null) {
            return Long.MAX_VALUE;
        }
        long delay = Long.MAX_VALUE;
        if (IslandItem.MEDIA.equals(item.kind) && item.playing && layerMode != WIDE) {
            if (!m.economy && !m.reduced && durationScale > 0f) delay = 50L;
            else if (layerMode == EXPANDED && item.duration > 0) delay = 1_000L;
        }
        if (rateVisible(item, layerMode)) delay = 1_000L;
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
        float cx = PillBounds.center(centerX.value, w, m.screenWidth, m.edge);
        float left = cx - w / 2f + Math.min(0f, stretchX.value);
        float right = cx + w / 2f + Math.max(0f, stretchX.value);
        float top = Math.max(0, m.top + lensOffset.value);
        float bottom = top + Math.max(1f, height.value + stretchY.value);
        shape.set(left, top, right, bottom);
        float corner = m.expandedRadius;
        if (mode == EXPANDED && primary != null) {
            corner *= (IslandItem.MEDIA.equals(primary.kind) ? m.player.scale : m.cardScale) / m.s;
        }
        float radius = Math.min(shape.height() / 2f, corner);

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
        int hue = primary == null ? 0xffc1ed9d : accent(primary);
        LiveLook style = primary == null ? null : m.looks.get(primary.kind);
        int material = style != null && style.material >= 0 ? style.material : m.material;
        boolean glow = m.glow || style != null && style.glow;
        if (m.shadow || glow) {
            // A few translucent contours avoid a full-width software blur layer.
            for (int i = 5; i > 0; i--) {
                float outset = i * 1.4f * m.s;
                box.set(shape);
                box.inset(-outset, -outset);
                if (m.shadow) {
                    box.offset(0, 3f * m.s);
                    paint(fill, Color.BLACK, .09f * alpha);
                    canvas.drawRoundRect(box, radius + outset, radius + outset, fill);
                    box.offset(0, -3f * m.s);
                }
                if (glow) {
                    paint(fill, hue, .055f * alpha);
                    canvas.drawRoundRect(box, radius + outset, radius + outset, fill);
                }
            }
        }
        boolean tinted = m.tint && mode == EXPANDED && primary != null
                && IslandItem.MEDIA.equals(primary.kind) && primary.artwork != null;
        int surface = Material.surface(material, hue, mode == EXPANDED && primary != null, tinted);
        fill.setColor(surface);
        fill.setAlpha(Math.round(Color.alpha(surface) * alpha));
        canvas.drawRoundRect(shape, radius, radius, fill);
        if (mode == EXPANDED && Material.frosted(material)) {
            // Simulated frost: a soft top highlight and a hairline edge. Nothing behind the
            // island is sampled or blurred.
            frostMatrix.setScale(1f, Math.max(1f, shape.height()));
            frostMatrix.postTranslate(0, shape.top);
            frost.setLocalMatrix(frostMatrix);
            frostPaint.setShader(frost);
            frostPaint.setAlpha(Math.round(255f * alpha));
            canvas.drawRoundRect(shape, radius, radius, frostPaint);
            paint(line, 0x2effffff, alpha);
            line.setStrokeWidth(Math.max(1f, .75f * m.s));
            box.set(shape);
            box.inset(line.getStrokeWidth() / 2f, line.getStrokeWidth() / 2f);
            canvas.drawRoundRect(box, radius, radius, line);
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
        if (mode == IDLE && greeting > 0) {
            paint(line, 0xffc1ed9d, alpha * greeting);
            line.setStrokeWidth(2f * m.s);
            box.set(shape);
            box.inset(m.s, m.s);
            canvas.drawRoundRect(box, radius, radius, line);
        }
        if (style != null && mode != HIDDEN) drawTrim(canvas,style,hue,radius,alpha,now);
        if (mode != HIDDEN && indicator != PrivacyDot.NONE) drawIndicator(canvas, alpha);
        canvas.restoreToCount(save);
    }

    private static boolean timedCall(IslandItem item) {
        return item != null && IslandItem.CALL.equals(item.kind) && item.hasClock();
    }

    private final Path contour = new Path(), segment = new Path();
    private final android.graphics.PathMeasure measure = new android.graphics.PathMeasure();

    private boolean pulse(Layer layer, long now) {
        if (layer == null || layer.item == null || m.reduced || m.economy || durationScale <= 0
                || now - layer.born >= 650 || layer.dying >= 0) return false;
        LiveLook look = m.looks.get(layer.item.kind);
        return look != null && look.pulse;
    }

    private void drawTrim(Canvas canvas, LiveLook style, int hue, float radius, float alpha, long now) {
        Layer live = liveLayer();
        boolean pulse = pulse(live,now);
        float fraction = -1;
        if (style.ring && primary.progress >= 0) fraction = primary.progress / 100f;
        else if (style.ring && primary.duration > 0 && IslandItem.MEDIA.equals(primary.kind))
            fraction = clamp(position(primary) / (float) primary.duration);
        if (!pulse && style.outline == 0 && style.gradient == null && fraction < 0) return;
        float stroke = (style.outline == 2 ? 2 : 1) * m.s;
        line.setStrokeWidth(stroke);
        box.set(shape);
        box.inset(stroke / 2f, stroke / 2f);
        float r = Math.max(0,radius - stroke / 2f);
        if (style.gradient != null) {
            matrix.setScale(Math.max(1,box.width()),1);
            matrix.postTranslate(box.left,0);
            style.gradient.setLocalMatrix(matrix);
            line.setShader(style.gradient);
        }
        float opacity = pulse ? (float) (1 - (now-live.born)/650f) : 0;
        if (style.outline != 0 || style.gradient != null) opacity = Math.max(opacity,fraction < 0 ? .82f : .25f);
        paint(line,hue,alpha * opacity);
        canvas.drawRoundRect(box,r,r,line);
        if (fraction > 0) {
            contour.rewind();segment.rewind();
            contour.addRoundRect(box,r,r,Path.Direction.CW);
            measure.setPath(contour,true);
            measure.getSegment(0,measure.getLength()*fraction,segment,true);
            paint(line,hue,alpha);canvas.drawPath(segment,line);
        }
        line.setShader(null);
    }

    private void drawIndicator(Canvas canvas, float alpha) {
        Layer layer = liveLayer();
        float s = layer != null && layer.adjusted ? layer.unit : m.compactScale;
        if (timedCall(primary) && (mode == COMPACT || mode == EXPANDED)) {
            float t = clamp(callExpansion.value);
            s = compactDotScale + (m.compactScale - compactDotScale) * t;
            float r = 3.4f * s;
            digits.setTextSize(18f * m.cardScale);
            float timerLeft = expandedTimerRight - digits.measureText(clock(layer));
            float endX = PrivacyDot.timerAnchor(timerLeft, r, m.density);
            float endY = m.headerInset + 38f * m.cardScale + (digits.ascent() + digits.descent()) / 2f;
            float x = compactDotX + (endX - compactDotX) * t;
            float y = PrivacyDot.travelY((m.activityH > 0 ? m.activityH : m.h) / 2f, endY, t, 7f * s);
            boolean both = indicator == (PrivacyDot.CAMERA | PrivacyDot.MIC);
            // Orbit the second dot below the first as the pair changes sides.
            float dx = both ? 11f * s * (float) Math.cos(Math.PI * t) : 0f;
            float dy = both ? 11f * s * (float) Math.sin(Math.PI * t) : 0f;
            float pad = 5f * s;
            x = Math.max(shape.left + pad - Math.min(0, dx),
                    Math.min(shape.right - pad - Math.max(0, dx), x));
            y = shape.top + Math.max(pad, Math.min(shape.height() - pad - dy, y));
            if (both) drawDot(canvas, x + dx, y + dy, r, alpha, true);
            drawDot(canvas, x, y, r, alpha, indicator == PrivacyDot.CAMERA);
            return;
        }
        float r = 3.4f * s;
        // Keep expanded headings, compact titles and the camera glass clear.
        boolean centered = mode == IDLE || (mode == COMPACT && primary != null && !isActivity(primary));
        float y = shape.top + Math.min(shape.height() / 2f, centered ? m.h / 2f : 6.4f * s);
        float inset = Math.min(shape.width() * 0.42f, (mode == IDLE ? 12f : 38f) * s);
        if (mode == IDLE) {
            float side = (shape.width() - (m.cutoutRight - m.cutoutLeft)) / 2f;
            inset = Math.min(inset, Math.max(5f * s, side - 7.6f * s));
        }
        float left = shape.left + inset;
        float right = shape.right - inset;
        if (mode == COMPACT || mode == WIDE) {
            left = Math.max(left, shape.centerX() - 38f * s);
            right = Math.min(right, shape.centerX() + 38f * s);
        }
        float x = PrivacyDot.position(left, right, m.cutoutLeft, m.cutoutRight, 7.5f * s);
        if (Float.isNaN(x) && mode != IDLE) {
            x = PrivacyDot.position(shape.left + inset, shape.right - inset, m.cutoutLeft, m.cutoutRight, 7.5f * s);
        }
        if (mode == COMPACT && primary != null && !IslandItem.MEDIA.equals(primary.kind)) {
            if (layer != null && layer.alert != null) {
                x = layer.alert.dotX;
                y = shape.top + Math.min(shape.height(), layer.adjusted ? layer.frame.height() : m.h) / 2f;
            }
        } else if (layer != null && layer.adjusted) {
            x = layer.banner != null ? layer.banner.left + 5f * s : layer.music.dotX;
            y = shape.top + Math.min(shape.height(), layer.frame.height()) / 2f;
        }
        if (Float.isNaN(x) || shape.height() < 3f * r) return;
        drawDot(canvas, x, y, r, alpha, (indicator & PrivacyDot.CAMERA) != 0);
    }

    private void drawDot(Canvas canvas, float x, float y, float r, float alpha, boolean camera) {
        float s = r / 3.4f;
        paint(fill, Color.BLACK, alpha);
        canvas.drawCircle(x, y, r + 1.3f * s, fill);
        paint(fill, camera ? GREEN : ORANGE, alpha);
        if (!camera && squareMic) {
            canvas.drawRoundRect(x - r, y - r, x + r, y + r, 0.7f * s, 0.7f * s, fill);
        } else canvas.drawCircle(x, y, r, fill);
    }

    private void drawBubble(Canvas canvas, long now, float alpha, float islandRight) {
        float d = bubbleD.value * bubblePress.value;
        float cx = bubbleX.value;
        float cy = shape.top + bubbleHeight / 2f;
        fill.setColor(Color.BLACK);
        fill.setAlpha(Math.round(255f * alpha));
        canvas.drawCircle(cx, cy, d / 2f, fill);

        // The liquid neck that stretches and snaps as the bubble separates from the island.
        float gap = (cx - d / 2f) - islandRight;
        // The neck snaps just before the bubble reaches its resting gap, as on iPhone.
        float reach = m.gap * 0.9f;
        if (!leftBubble && mode != EXPANDED && gap < reach && d > bubbleHeight * 0.3f) {
            float k = 1f - Math.max(0f, gap) / reach;
            float neck = (bubbleHeight / 2f) * 0.92f * k * k;
            float x1 = islandRight - bubbleHeight * 0.3f;
            float x2 = cx - d * 0.18f;
            if (neck > 0.6f && x2 > x1) {
                float a1 = Math.min(height.value, bubbleHeight) / 2f * 0.95f;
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
        float contentAlpha = clamp((bubbleD.value / bubbleHeight - 0.55f) / 0.45f) * alpha;
        if (contentAlpha > 0.003f && stack != null && !stack.badge.isEmpty()) {
            digits.setTextSize(d * (stack.count > 10 ? .36f : .45f));
            digits.setTextAlign(Paint.Align.CENTER);
            paint(digits, WHITE, contentAlpha);
            canvas.drawText(stack.badge, cx, cy - (digits.ascent() + digits.descent()) / 2f, digits);
        } else if (contentAlpha > 0.003f) {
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
        if (m.reduced) {
            blur = 0f;
            scale = 1f;
        }
        a *= alpha;
        if (a <= 0.003f) {
            return;
        }
        RectF f = layer.frame;
        float pivotY = f.top + Math.min(f.height(), m.h) / 2f;
        int motion = canvas.save();
        if (layer.slide != 0 && !m.reduced) {
            float travel = layer.dying >= 0 ? -clamp((now - layer.dying) / (float) FADE_OUT)
                    : 1f - entrance(layer, now);
            canvas.translate(travel * layer.slide * Math.min(42f * m.s, f.width() / 4f), 0);
        }
        if (blur > 0.6f && dev.island.Compat.BLUR && canvas.isHardwareAccelerated()) {
            if (layer.node == null) {
                layer.node = new RenderNode("island-content");
            }
            RenderNode node = layer.node;
            // Blur only the island's own bounds, not the whole window: far less GPU work per frame.
            float pad = blur * 2f + 2f;
            int left = (int) Math.floor(f.left - pad);
            int top = (int) Math.floor(f.top - pad);
            node.setPosition(left, top, (int) Math.ceil(f.right + pad), (int) Math.ceil(f.bottom + layer.footer + pad));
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
            // Quantise the radius so a cross-fade allocates a handful of effects, not one per frame.
            float radius = Math.round(blur * 2f) / 2f;
            if (layer.blurEffect == null || layer.blurRadius != radius) {
                layer.blurEffect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL);
                layer.blurRadius = radius;
                node.setRenderEffect((RenderEffect) layer.blurEffect);
            }
            canvas.drawRenderNode(node);
        } else {
            if (layer.node != null) {
                layer.node.discardDisplayList();
                layer.node = null;
                layer.blurEffect = null;
                layer.blurRadius = -1f;
            }
            int save = canvas.save();
            if (scale != 1f) {
                canvas.scale(scale, scale, f.centerX(), pivotY);
            }
            drawContent(canvas, layer, a, now);
            canvas.restoreToCount(save);
        }
        canvas.restoreToCount(motion);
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
                drawWide(canvas, layer, a, now);
                break;
            case EXPANDED:
                String kind = layer.item.kind;
                if (IslandItem.MEDIA.equals(kind)) {
                    drawExpandedMedia(canvas, layer, a, now);
                } else if (IslandItem.TIMER.equals(kind)) {
                    drawExpandedTimer(canvas, layer, a);
                } else if (IslandItem.ALERT.equals(kind)) {
                    drawExpandedAlert(canvas, layer, a);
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
        float s = layer.unit;
        float cy = f.centerY();
        float size = 23f * s;
        float inset = (f.height() - size) / 2f + 2.5f * s;
        float x = layer.alert == null ? f.left + inset : layer.alert.iconX;
        float y = cy - size / 2f;
        int accent = accent(item);
        switch (item.kind) {
            case IslandItem.TRIP:
            case IslandItem.ALERT: {
                PillBounds.Alert alert = layer.alert;
                if (IslandItem.TRIP.equals(item.kind) && item.progress >= 0) {
                    ring(canvas, alert.iconX + size / 2f, cy, 10.5f * s, item.progress / 100f, accent, a);
                    symbol(canvas, item, alert.iconX + 4f * s, y + 4f * s, size - 8f * s, accent, a);
                } else if (item.artwork != null) artwork(canvas, layer, alert.iconX, y, size, size / 2f, a);
                else if (item.icon != null) drawable(canvas, item.icon, alert.iconX, y, size, a, 0);
                else symbol(canvas, item, alert.iconX, y, size, accent, a);
                drawTextBlock(canvas, layer.headline, alert.titleLeft,
                        cy - layer.headline.getHeight() / 2f, WHITE, a);
                return;
            }
            case IslandItem.MEDIA: {
                PillBounds.Music music = layer.music;
                if (!Float.isNaN(music.artX)) {
                    artwork(canvas, layer, music.artX, cy - music.artSize / 2f, music.artSize, 6.5f * s, a);
                }
                if (!Float.isNaN(music.waveX)) {
                    wave(canvas, layer, music.waveX + music.waveWidth / 2f, cy, music.waveWidth,
                            music.waveWidth * .75f, 5, accent, a, now);
                }
                return;
            }
            case IslandItem.TIMER: {
                float left = countdownLeft(item);
                if (left >= 0f) {
                    ring(canvas, x + size / 2f, cy, 10.5f * s, left, accent, a);
                    glyphs.draw(canvas, Glyphs.TIMER, x + 5f * s, y + 5f * s, size - 10f * s, accent, a);
                } else glyphs.draw(canvas, Glyphs.TIMER, x, y, size, accent, a);
                break;
            }
            case IslandItem.CALL:
                if (item.artwork != null) callerPhoto(canvas, layer, x, y, size, accent, a);
                else glyphs.draw(canvas, Glyphs.PHONE, x, y, size, accent, a);
                break;
            case IslandItem.RINGER:
                drawBell(canvas, layer, x, y, size, accent, a, now);
                break;
            case IslandItem.LOCK:
                drawLock(canvas, item, x, y, size, a, now);
                if (a > 0 && item == primary) dev.island.events.LifecycleTrace.drawn(item.level == LOCK_OPENING);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }

        float right = layer.alert.titleRight;
        boolean activity = isActivity(item);
        label.setTextSize(15f * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (item.hasClock()) {
            digits.setTextSize(15f * s);
            float available = right - layer.alert.titleLeft;
            if (timedCall(item) && indicator == (PrivacyDot.MIC | PrivacyDot.CAMERA)) available -= 11f * s;
            float measured = digits.measureText(clock(layer));
            if (measured > available) digits.setTextSize(15f * s * Math.max(1f, available) / measured);
            paint(digits, accent, a);
            digits.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock(layer), right, base, digits);
        } else if (activity && (item.progress >= 0 || item.indeterminate)) {
            if (item.indeterminate) pending(canvas, right - 10f * s, cy, accent, a, s);
            else ring(canvas, right - 10f * s, cy, 8.5f * s, item.progress / 100f, accent, a);
        }
        if (activity && !item.hasClock() && !layer.trailing.isEmpty()) {
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(layer.trailing, layer.alert.titleLeft, base, label);
        } else if (!activity && !layer.trailing.isEmpty()
                && !IslandItem.MEDIA.equals(item.kind) && !item.hasClock()) {
            paint(label, accent, a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.trailing, right, base, label);
        }
    }

    /** Charging and battery states draw the battery itself with its level. */
    static boolean showsBattery(IslandItem item) {
        return IslandItem.CHARGING.equals(item.kind)
                || IslandItem.SYSTEM.equals(item.kind) && item.level >= 0 && item.symbol == Glyphs.BATTERY;
    }

    private static boolean isActivity(IslandItem item) {
        return IslandItem.ACTIVITY.equals(item.kind) || IslandItem.PROGRESS.equals(item.kind)
                || IslandItem.TRIP.equals(item.kind);
    }

    private static boolean sameCompactActivity(IslandItem current, IslandItem next) {
        return next != null && isActivity(current) && IslandItem.same(current, next)
                && current.kind.equals(next.kind) && current.title.equals(next.title)
                && current.compactTitle.equals(next.compactTitle)
                && current.icon == next.icon && current.glyph == next.glyph && current.accent == next.accent
                && current.progress == next.progress && current.indeterminate == next.indeterminate
                && current.clockBase == next.clockBase && current.countDown == next.countDown;
    }

    private void drawBell(Canvas canvas, Layer layer, float x, float y, float size, int color, float a,
            long now) {
        float t = (now - layer.born) / 1000f;
        float angle = 0f;
        if (!m.reduced && durationScale > 0f && layer.item.level != 0 && t >= 0f && t < 1.1f) {
            angle = (float) (22.0 * Math.exp(-t * 4.5) * Math.sin(t * 2.0 * Math.PI * 5.5));
        }
        int save = canvas.save();
        if (layer.item.level == 0) {
            paint(fill, RED, a);
            canvas.drawRoundRect(x, y + size * .08f, x + size, y + size * .92f, size * .36f, size * .36f, fill);
            x += size * .15f;
            y += size * .15f;
            size *= .70f;
            color = WHITE;
        }
        canvas.rotate(angle, x + size / 2f, y + size * 0.18f);
        glyphs.draw(canvas, layer.item.level == 0 ? Glyphs.BELL_SLASH : Glyphs.BELL, x, y, size, color, a);
        canvas.restoreToCount(save);
    }

    /** True while a symbol's own motion or the charging fill is still moving. */
    private boolean moving(Layer layer, long now) {
        IslandItem item = layer.item;
        if (durationScale <= 0f || m != null && m.reduced) return false;
        if (IslandItem.LOCK.equals(item.kind)) return now - item.symbolSince < LOCK_MOTION + 200L;
        return IslandItem.CHARGING.equals(item.kind) && now - layer.born < CHARGE_FILL + FADE_IN;
    }

    static final long LOCK_MOTION = 420L;
    static final long CHARGE_FILL = 900L;

    /** How far the padlock is open, from 0 to 1, at uptime {@code now}. */
    static float lockOpening(IslandItem item, long now, boolean instant) {
        boolean opening = item.level == LOCK_OPENING;
        if (instant) return opening ? 1f : 0f;
        float t = (now - item.symbolSince) / (float) LOCK_MOTION;
        float eased = easeOut(Math.max(0f, Math.min(1f, t)));
        return opening ? eased : 1f - eased;
    }

    static float easeOut(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    static final int LOCK_CLOSING = IslandItem.LOCK_CLOSING;
    static final int LOCK_OPENING = IslandItem.LOCK_OPENING;

    private void drawLock(Canvas canvas, IslandItem item, float x, float y, float size, float a, long now) {
        boolean instant = durationScale <= 0f || m.reduced;
        if (item.symbol == Glyphs.LOCK || item.symbol == 0) {
            float open = lockOpening(item, now, instant);
            // The padlock turns green only once it has opened, after Android reported the unlock.
            float confirmation = item.level == LOCK_OPENING ? clamp((open - .8f) * 5f) : 0f;
            int color = Material.mix(WHITE, GREEN, .65f * confirmation);
            glyphs.draw(canvas, Glyphs.LOCK, x, y, size, color, a, open);
            return;
        }
        // A method-specific confirmation: the face or fingerprint symbol settles in green.
        float t = instant ? 1f : Math.max(0f, Math.min(1f, (now - item.symbolSince) / (float) LOCK_MOTION));
        float scale = 0.82f + 0.18f * easeOut(t);
        float inset = size * (1f - scale) / 2f;
        glyphs.draw(canvas, item.symbol, x + inset, y + inset, size * scale, GREEN, a * (0.4f + 0.6f * t));
    }

    private void drawWide(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = layer.unit;
        float cy = f.centerY();
        PillBounds.Banner banner = layer.banner;
        label.setTextSize(15f * s);
        float base = cy - (label.ascent() + label.descent()) / 2f;
        if (showsBattery(item)) {
            paint(label, WHITE, a);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(layer.title, layer.bannerStart, base, label);
            float bw = 26f * s;
            float bh = 12.5f * s;
            float bx = banner.right - bw - 2.5f * s;
            int shown = item.level;
            if (IslandItem.CHARGING.equals(item.kind) && moving(layer, now)) {
                // The charge level fills in as the banner arrives.
                float t = Math.max(0f, (now - layer.born - FADE_IN) / (float) CHARGE_FILL);
                shown = Math.round(item.level * easeOut(Math.min(1f, t)));
            }
            battery(canvas, bx, cy - bh / 2f, bw, bh, shown, accent(item), a);
            if (IslandItem.CHARGING.equals(item.kind)) {
                glyphs.draw(canvas, Glyphs.BOLT, bx + bw / 2f - 6f * s, cy - 6f * s, 12f * s,
                        shown >= 60 ? 0xff102819 : WHITE, a);
            }
            paint(label, accent(item), a);
            label.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(layer.trailing, bx - 6f * s, base, label);
            return;
        }
        float size = 23f * s;
        float x = layer.bannerStart;
        if (IslandItem.SYSTEM.equals(item.kind) && item.symbol != 0) {
            glyphs.draw(canvas, item.symbol, x, cy - size / 2f, size, accent(item), a);
        } else if (item.glyph == null && item.icon == null) {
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
        canvas.drawText(layer.trailing, banner.right, base, body);
    }

    // The sample carries its own style. It never writes the real player preferences.
    private int playerStyle(IslandItem item) {
        return item.id.startsWith("sample:") && item.level >= 0 ? item.level : m.playerStyle;
    }

    private static float headerOffset(int style) {
        return switch (style) {
            case 1, 2 -> 0f;
            case 3 -> 54f;
            case 4 -> 48f;
            default -> 64f;
        };
    }

    private void drawExpandedMedia(Canvas canvas, Layer layer, float a, long now) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        PlayerLayout player = m.player;
        float s = player.scale;
        float p = 20f * s;
        float size = 52f * s;
        float ax = f.left + p;
        float ay = f.top + p;
        int style = playerStyle(item);
        if (style == 3) {
            artwork(canvas, layer, ax, ay + 5f * s, 42f * s, 21f * s, a);
        } else if (style == 4) {
            paint(fill, accent(item), a);
            canvas.drawRoundRect(ax, ay, ax + 36f * s, ay + size, 4f * s, 4f * s, fill);
            artwork(canvas, layer, ax + 4f * s, ay + 2f * s, 30f * s, 2f * s, a);
            paint(fill, 0x99000000, a);
            canvas.drawRect(ax + 5f * s, ay + 36f * s, ax + 29f * s, ay + 39f * s, fill);
            canvas.drawRect(ax + 5f * s, ay + 42f * s, ax + 21f * s, ay + 45f * s, fill);
        } else if (style == 0) artwork(canvas, layer, ax, ay, size, 12f * s, a);
        float tx = ax + headerOffset(style) * s;
        label.setTextSize(16f * s * Math.min(1.18f, m.typeScale));
        paint(label, WHITE, a);
        label.setTextAlign(Paint.Align.LEFT);
        long position = scrubPosition >= 0 && item == primary ? scrubPosition : position(item);
        body.setTextSize(label.getTextSize());
        String lyric = style == 0 || style == 2 ? lyric(layer, position, f.right - p - 38f * s - tx) : "";
        boolean lead = style == 2 && !lyric.isEmpty();
        if (lead) paint(label, accent(item), a);
        canvas.drawText(lead ? lyric : layer.title, tx, ay + 22f * s, label);
        body.setTextSize(16f * s * Math.min(1.18f, m.typeScale));
        body.setTextAlign(Paint.Align.LEFT);
        paint(body, lead || lyric.isEmpty() ? SECONDARY : WHITE, a);
        canvas.drawText(lead ? layer.title : lyric.isEmpty() ? layer.subtitle : lyric, tx, ay + 43f * s, body);
        if (!layer.output.isEmpty()) {
            body.setTextSize(13f * s * m.typeScale);
            paint(body, accent(item), a);
            canvas.drawText(layer.output, tx, ay + 62f * s, body);
        }
        wave(canvas, layer, f.right - p - 12f * s, ay + size / 2f, 24f * s, 22f * s, 5, accent(item), a, now);

        float py = f.top + player.seekY;
        long duration = item.duration;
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
        float start = f.left + player.seekInset;
        track(canvas, start, f.right - player.seekInset, py, 6f * s,
                duration > 0 ? position / (float) duration : 0f, m.tint ? accent(item) : 0xe6ffffff, a);
        if (item.seek != null && duration > 0) {
            paint(fill, WHITE, a);
            canvas.drawCircle(start + player.seekSpan(f.width()) * position / duration, py,
                    (scrubPosition < 0 ? 4f : 7f) * s, fill);
        }
    }

    /** The lyric line at this position, fitted to the width, or "" when there is none to show. */
    private String lyric(Layer layer, long position, float width) {
        IslandItem item = layer.item;
        if (item.id.startsWith("sample:")) {
            if (playerStyle(item) != 2) return "";
            if (layer.lyric.isEmpty()) layer.lyric = fit(getContext().getString(dev.island.R.string.demo_line), label, width);
            return layer.lyric;
        }
        if (m.lyricsFolder == null) {
            layer.lyrics = null;
            return "";
        }
        if (!item.title.equals(layer.lyricsTitle) || !item.subtitle.equals(layer.lyricsArtist)) {
            layer.lyricsTitle = item.title;
            layer.lyricsArtist = item.subtitle;
            layer.lyrics = null;
        }
        if (layer.lyrics == null) {
            layer.lyrics = dev.island.events.LyricsStore.find(getContext(), m.lyricsFolder, item.title, item.subtitle,
                    item.duration);
            layer.lyricIndex = -2;
            if (layer.lyrics == null) return "";
        }
        int index = layer.lyrics.lineAt(Math.max(0,position + m.lyricOffset));
        if (index != layer.lyricIndex) {
            layer.lyricIndex = index;
            // Plain lyrics are only spread across the song, so they carry a mark that says so.
            layer.lyric = index < 0 ? "" : fit((layer.lyrics.synced() ? "" : "\u2248 ")
                    + layer.lyrics.text(index), body, width);
        }
        return layer.lyric;
    }

    private void drawExpandedTimer(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.cardScale;
        float p = 20f * s;
        int accent = accent(item);
        if (layer.contentHits > 0 && countdownLeft(item) >= 0f) {
            ring(canvas, f.left + p + 25f * s, f.centerY(), 27f * s, countdownLeft(item), accent, a);
        }
        if (layer.contentHits == 0) {
            float d = 50f * s;
            box.set(f.left + p, f.centerY() - d / 2f, f.left + p + d, f.centerY() + d / 2f);
            paint(fill, (accent & 0x00ffffff) | 0x40000000, a);
            canvas.drawOval(box, fill);
            float left = countdownLeft(item);
            if (left >= 0f) ring(canvas, box.centerX(), box.centerY(), d / 2f - 2f * s, left, accent, a);
            float g = d * 0.55f;
            glyphs.draw(canvas, Glyphs.TIMER, box.centerX() - g / 2f, box.centerY() - g / 2f, g, accent, a);
        }
        label.setTextSize(15f * s);
        paint(label, accent, a);
        label.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(layer.title, f.right - p, f.top + p + 13f * s, label);
        if (item.hasClock()) {
            large.setTextSize(42f * s);
            float available = f.width() - (40f + 62f * Math.max(1, layer.contentHits)) * s;
            float measured = large.measureText(clock(layer));
            if (measured > available) large.setTextSize(large.getTextSize() * Math.max(1f, available) / measured);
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

    private boolean rateVisible(IslandItem item, int state) {
        return m.networkRate && state == EXPANDED && IslandItem.PROGRESS.equals(item.kind)
                && !item.hasClock() && !item.id.startsWith("sample:");
    }

    // Sample only an already-visible progress card. The counters cover the entire device.
    private void drawRate(Canvas canvas, Layer layer, float right, float base, float s, float a) {
        long now = SystemClock.elapsedRealtime();
        if (now - layer.rateAt >= 1_000L) {
            long bytes = android.net.TrafficStats.getTotalRxBytes();
            long elapsed = now - layer.rateAt;
            layer.rate = layer.rateAt > 0 && elapsed < 5_000L && layer.bytes >= 0 && bytes >= layer.bytes
                    ? android.text.format.Formatter.formatShortFileSize(getContext(),
                            (long) ((bytes - layer.bytes) * (1000d / elapsed))) + "/s" : "";
            layer.bytes = bytes;
            layer.rateAt = now;
        }
        digits.setTextSize(12f * s);
        float width = digits.measureText(layer.rate);
        if (width > 72f * s) digits.setTextSize(12f * s * 72f * s / width);
        digits.setTextAlign(Paint.Align.RIGHT);
        paint(digits, accent(layer.item), a);
        canvas.drawText(layer.rate, right, base, digits);
    }

    private void drawExpandedActivity(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.cardScale;
        float p = 18f * s;
        float size = 46f * s;
        float ix = f.left + p;
        float iy = f.top + p;
        int accent = accent(item);
        if (IslandItem.CALL.equals(item.kind) && item.artwork != null) {
            callerPhoto(canvas, layer, ix, iy, size, accent, a);
        } else if (IslandItem.PROGRESS.equals(item.kind) && item.progress >= 0) {
            ring(canvas, ix + size / 2f, iy + size / 2f, size * .46f, item.progress / 100f, accent, a);
            symbol(canvas, item, ix + size * .2f, iy + size * .2f, size * .6f, accent, a);
        } else if ("recording".equals(item.kind)) {
            paint(fill, RED, a * .18f);
            canvas.drawCircle(ix + size / 2f, iy + size / 2f, size / 2f, fill);
            paint(fill, RED, a);
            canvas.drawCircle(ix + size / 2f, iy + size / 2f, size * .23f, fill);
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
        if (timedCall(item)) {
            digits.setTextSize(18f * s);
            float room = f.right - p - tx - digits.measureText(clock(layer)) - 10f * s;
            if (indicator != PrivacyDot.NONE) {
                room -= 5f * m.density + 6.8f * m.compactScale;
                if (indicator == (PrivacyDot.MIC | PrivacyDot.CAMERA)) room -= 11f * m.compactScale;
            }
            // Refit only when the timer gains a digit or a sensor changes.
            if (room != layer.callTitleWidth) {
                layer.callTitleWidth = room;
                layer.title = fit(item.title, label, room);
            }
        }
        // Keep the name clear of the moving dots even if the spring reverses mid-fade.
        float nameAlpha = timedCall(item) && timedCall(primary) && indicator != PrivacyDot.NONE
                ? clamp((callExpansion.value - .92f) / .08f) : 1f;
        paint(label, WHITE, a * nameAlpha);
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
            paint(digits, accent, a);
            digits.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock(layer), f.right - p, iy + 20f * s, digits);
        } else if (rateVisible(item, EXPANDED)) {
            drawRate(canvas, layer, f.right - p, iy + 20f * s, s, a);
        } else if (showsBattery(item) && item.level >= 0) {
            float bw = 26f * s;
            float bh = 12.5f * s;
            battery(canvas, f.right - p - bw - 2.5f * s, iy + 14f * s - bh / 2f, bw, bh, item.level, accent, a);
        }
        if (item.progress >= 0 || item.indeterminate) {
            float y = iy + (activityHeaderHeight(layer.detail) + 15f) * s;
            if (item.indeterminate) pending(canvas, f.centerX(), y, accent, a, s);
            else {
                track(canvas, f.left + p, f.right - p, y, 6f * s, item.progress / 100f, accent, a);
                if (item.milestones != null) {
                    for (int point : item.milestones) {
                        float x = f.left + p + (f.width() - 2f * p) * point / 100f;
                        paint(fill, Color.BLACK, a);
                        canvas.drawCircle(x, y, 5f * s, fill);
                        paint(fill, point <= item.progress ? accent : SECONDARY, a);
                        canvas.drawCircle(x, y, 3f * s, fill);
                    }
                }
            }
        }
    }

    /** A notification card: the sender's picture with an app badge, a title and two lines. */
    private void drawExpandedAlert(Canvas canvas, Layer layer, float a) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.cardScale;
        float p = 18f * s;
        float size = 42f * s;
        float ix = f.left + p;
        float iy = f.centerY() - size / 2f;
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
        float tx = ix + size + 12f * s;
        float textHeight = layer.headline.getHeight()
                + (layer.message == null ? 0 : 3f * s + layer.message.getHeight());
        float top = f.centerY() - textHeight / 2f;
        drawTextBlock(canvas, layer.headline, tx, top, WHITE, a);
        if (layer.message != null) {
            drawTextBlock(canvas, layer.message, tx, top + layer.headline.getHeight() + 3f * s, 0xffc4c4ca, a);
        }
    }

    private static void drawTextBlock(Canvas canvas, StaticLayout layout, float x, float y, int color, float a) {
        int save = canvas.save();
        canvas.translate(x, y);
        paint(layout.getPaint(), color, a);
        layout.draw(canvas);
        canvas.restoreToCount(save);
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
            case IslandItem.TIMER: {
                float left = countdownLeft(item);
                if (left >= 0f) {
                    ring(canvas, cx, cy, d / 2f - 3f * m.compactScale, left, accent, a);
                    float inner = size * 0.7f;
                    glyphs.draw(canvas, Glyphs.TIMER, cx - inner / 2f, cy - inner / 2f, inner, accent, a);
                } else glyphs.draw(canvas, Glyphs.TIMER, x, y, size, accent, a);
                break;
            }
            case IslandItem.CALL:
                if (item.artwork != null) callerPhoto(canvas, layer, x, y, size, accent, a);
                else glyphs.draw(canvas, Glyphs.PHONE, x, y, size, accent, a);
                break;
            default:
                symbol(canvas, item, x, y, size, accent, a);
                break;
        }
    }

    /** The caller's photo in a circle, with a small phone badge in the call's colour. */
    private void callerPhoto(Canvas canvas, Layer layer, float x, float y, float size, int accent, float a) {
        artwork(canvas, layer, x, y, size, size / 2f, a);
        float badge = size * 0.46f;
        float bx = x + size - badge * 0.8f;
        float by = y + size - badge * 0.8f;
        paint(fill, 0xff000000, a);
        canvas.drawCircle(bx + badge / 2f, by + badge / 2f, badge / 2f + size * 0.05f, fill);
        paint(fill, accent, a);
        canvas.drawCircle(bx + badge / 2f, by + badge / 2f, badge / 2f, fill);
        float inner = badge * 0.7f;
        glyphs.draw(canvas, Glyphs.PHONE, bx + (badge - inner) / 2f, by + (badge - inner) / 2f, inner, 0xff000000, a);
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
            case Hit.COUNTER: {
                digits.setTextSize(13f * m.s);
                paint(digits, SECONDARY, a);
                digits.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(hit.label, r.centerX(), r.centerY() - (digits.ascent() + digits.descent()) / 2f, digits);
                break;
            }
            case Hit.TEXT: {
                float s = m.s;
                box.set(r);
                box.inset(3f * s, 7f * s);
                paint(fill, hit.background, alpha);
                canvas.drawRoundRect(box, 17f * s, 17f * s, fill);
                label.setTextSize((hit.glyph == 0 ? 13f : 23f) * s);
                paint(label, hit.foreground, alpha);
                label.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(hit.label, r.centerX(), r.centerY() - (label.ascent() + label.descent()) / 2f, label);
                break;
            }
            case Hit.CIRCLE: {
                paint(fill, hit.background, alpha);
                if (hit.glyph == Glyphs.REPLY) {
                    canvas.drawCircle(r.centerX(), r.centerY(), 18f * m.cardScale, fill);
                } else {
                    canvas.drawOval(r, fill);
                }
                float g = r.width() * 0.46f;
                glyphs.draw(canvas, hit.glyph, r.centerX() - g / 2f, r.centerY() - g / 2f, g,
                        hit.foreground, alpha);
                break;
            }
            case Hit.PILL: {
                paint(fill, hit.background, alpha);
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
                label.setTextSize(15f * m.cardScale);
                paint(label, hit.foreground, alpha);
                label.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(hit.label, r.centerX(),
                        r.centerY() - (label.ascent() + label.descent()) / 2f, label);
                break;
            }
            default: {
                float g = m.player.iconSize;
                glyphs.draw(canvas, hit.glyph, r.centerX() - g / 2f, r.centerY() - g / 2f, g,
                        hit.foreground, alpha);
                break;
            }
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
        float s = m.compactScale;
        if (layer.mode == COMPACT || layer.mode == WIDE) {
            boolean music = IslandItem.MEDIA.equals(item.kind);
            layer.adjusted = layer.mode == WIDE ? m.customBanner : music ? m.customMusic
                    : m.customCompact && !IslandItem.LOCK.equals(item.kind);
            s = Math.min(m.s, f.height() / 33f);
            if (layer.adjusted) {
                s = PillBounds.activityScale(s, f.left, f.right, m.cutoutLeft, m.cutoutRight,
                        layer.mode == WIDE, music);
            }
            layer.unit = s;
        }
        switch (layer.mode) {
            case COMPACT:
                if (!IslandItem.MEDIA.equals(item.kind)) {
                    layer.alert = new PillBounds.Alert(f.left, f.right, s, m.cutoutLeft, m.cutoutRight);
                }
                if (IslandItem.ALERT.equals(item.kind) || IslandItem.TRIP.equals(item.kind)) {
                    layer.headline = alertText(alertTitle(item), layer.alert.titleRight - layer.alert.titleLeft,
                            14f * s * m.typeScale, 1);
                    break;
                }
                if (IslandItem.MEDIA.equals(item.kind)) {
                    layer.music = new PillBounds.Music(f.left, f.right, f.height(), s, m.cutoutLeft, m.cutoutRight,
                            layer.adjusted && indicator != PrivacyDot.NONE);
                    break;
                }
                label.setTextSize(15f * s);
                float endPadding = isActivity(item) && (item.progress >= 0 || item.indeterminate) ? 26f * s : 0;
                layer.trailing = fit(item.compactTitle, label,
                        layer.alert.titleRight - endPadding - layer.alert.titleLeft);
                break;
            case WIDE:
                label.setTextSize(15f * s);
                if (showsBattery(item)) {
                    float battery = 34.5f * s + label.measureText(item.level + "%");
                    layer.banner = new PillBounds.Banner(f.left, f.right, s, m.cutoutLeft, m.cutoutRight, battery);
                    layer.bannerStart = layer.banner.left + (layer.adjusted && indicator != PrivacyDot.NONE ? 13f * s : 0);
                    layer.title = fit(item.compactTitle, label, layer.banner.split - layer.bannerStart);
                    layer.trailing = item.level >= 0 ? item.level + "%" : "";
                } else {
                    body.setTextSize(15f * s);
                    layer.trailing = fit(item.subtitle, body, Math.min(58f * s, f.width() * .28f));
                    layer.banner = new PillBounds.Banner(f.left, f.right, s, m.cutoutLeft, m.cutoutRight,
                            body.measureText(layer.trailing));
                    layer.bannerStart = layer.banner.left + (layer.adjusted && indicator != PrivacyDot.NONE ? 13f * s : 0);
                    layer.title = fit(item.title, label, layer.banner.split - layer.bannerStart - 32f * s);
                }
                break;
            case EXPANDED:
                if (IslandItem.MEDIA.equals(item.kind)) {
                    prepareMedia(layer);
                } else if (IslandItem.TIMER.equals(item.kind)) {
                    prepareTimer(layer);
                } else if (IslandItem.ALERT.equals(item.kind)) {
                    prepareAlert(layer);
                } else {
                    prepareActivity(layer);
                }
                layer.contentHits = layer.hits.size();
                if (layer.footer > 0 && stack != null) {
                    float edge = 14f * m.s, step = 48f * m.s;
                    float left = f.left + edge, right = f.right - edge;
                    addTextHit(layer, stack.back, "‹", left, left + step, f.bottom, true);
                    // Reserve the counter's space so a tap here cannot open or pin the app.
                    Hit counter = new Hit(new RectF(left + step, f.bottom, right - step, f.bottom + layer.footer),
                            null, Hit.COUNTER, 0, 0, SECONDARY);
                    counter.label = stack.label;
                    layer.hits.add(counter);
                    addTextHit(layer, stack.forward, "›", right - step, right, f.bottom, true);
                }
                break;
            default:
                break;
        }
    }

    private void addTextHit(Layer layer, IslandItem.Action action, String text, float left, float right,
                            float top, boolean arrow) {
        Hit hit = new Hit(new RectF(left, top, right, top + 48f * m.s), action, Hit.TEXT, arrow ? 1 : 0,
                arrow ? 0 : BUTTON, arrow ? WHITE : 0xffc1ed9d);
        label.setTextSize((arrow ? 23f : 13f) * m.s);
        hit.label = fit(text, label, right - left - 14f * m.s);
        layer.hits.add(hit);
    }

    private void prepareMedia(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        PlayerLayout player = m.player;
        float s = player.scale;
        float p = 20f * s;
        float tx = f.left + p + headerOffset(playerStyle(item)) * s;
        float tr = f.right - p - 24f * s - 14f * s;
        label.setTextSize(16f * s * Math.min(1.18f, m.typeScale));
        layer.title = fit(item.title, label, tr - tx);
        body.setTextSize(16f * s * Math.min(1.18f, m.typeScale));
        layer.subtitle = fit(item.subtitle, body, tr - tx);
        body.setTextSize(13f * s * m.typeScale);
        layer.output = fit(item.output, body, f.right - p - tx);
        float cy = f.top + player.buttonY;
        float cx = f.centerX();
        float half = player.buttonHalfSize;
        float spacing = player.spacing;
        layer.hits.add(new Hit(new RectF(cx - spacing - half, cy - half, cx - spacing + half, cy + half),
                item.previous, Hit.PLAIN, Glyphs.PREVIOUS, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx - half, cy - half, cx + half, cy + half), item.toggle,
                Hit.PLAIN, item.playing ? Glyphs.PAUSE : Glyphs.PLAY, 0, WHITE));
        layer.hits.add(new Hit(new RectF(cx + spacing - half, cy - half, cx + spacing + half, cy + half),
                item.next, Hit.PLAIN, Glyphs.NEXT, 0, WHITE));
        if (hasMediaOptions(item)) {
            int count = Math.min(3, item.actions.size());
            float edge = 12f * m.s;
            float step = (f.width() - 2 * edge) / count;
            for (int i = 0; i < count; i++) {
                IslandItem.Action action = item.actions.get(i);
                float left = f.left + edge + i * step;
                addTextHit(layer, action, action.label, left, left + step, f.top + player.height, false);
            }
        }
    }

    private void prepareTimer(Layer layer) {
        IslandItem item = layer.item;
        RectF f = layer.frame;
        float s = m.cardScale;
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
        layer.title = fit(item.title.isEmpty() ? getContext().getString(dev.island.R.string.timer) : item.title,
                label, f.right - p - x);
        body.setTextSize(17f * s);
        layer.subtitle = fit(item.subtitle, body, f.right - p - x);
    }

    private boolean showRead(IslandItem item) {
        return item.action(IslandItem.Action.READ) != null && (replyAction == null
                || PillBounds.messageWidth(m.expandedW, m.s, true) >= 134f * m.s);
    }

    private float messageWidth(IslandItem item) {
        boolean read = showRead(item);
        return PillBounds.messageWidth(m.expandedW, m.s, replyAction != null || read)
                - (read && replyAction != null ? 54f * m.s : 0f);
    }

    private void prepareAlert(Layer layer) {
        layer.headline = alertText(alertTitle(layer.item), messageWidth(layer.item), 16f * m.cardScale * m.typeScale, 1);
        RectF f = layer.frame;
        float cx = f.right - PillBounds.REPLY_INSET * m.s, cy = f.centerY();
        float half = PillBounds.REPLY_HALF * m.s;
        if (showRead(layer.item)) {
            float read = replyAction == null ? cx : cx - 54f * m.s;
            RectF button = new RectF(read - half, cy - half, read + half, cy + half);
            layer.hits.add(new Hit(button, layer.item.action(IslandItem.Action.READ), Hit.CIRCLE,
                    Glyphs.CHECK, 0xff172f48, 0xff8ecaff));
        }
        if (replyAction == null) return;
        RectF target = new RectF(cx - half, cy - half, cx + half, cy + half);
        layer.hits.add(new Hit(target, replyAction, Hit.CIRCLE, Glyphs.REPLY, 0xff23311f, 0xffc1ed9d));
    }

    /** Delegate wrapping, emoji clusters and bidirectional text to Android once per layout. */
    private static StaticLayout alertText(String text, float width, float size, int lines) {
        String flat = text.replace('\n', ' ').replace('\r', ' ').trim();
        TextPaint paint = text(lines == 1 ? 600 : 400, false);
        paint.setTextSize(size);
        return StaticLayout.Builder.obtain(flat, 0, flat.length(), paint, Math.max(1, (int) width))
                .setIncludePad(false).setUseLineSpacingFromFallbacks(true)
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build();
    }

    /** Wraps text onto at most two lines at a word boundary, ellipsizing the second. */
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
        float s = m.cardScale;
        float p = 18f * s;
        float size = 46f * s;
        float tx = f.left + p + size + 12f * s;
        float clockWidth = 0f;
        if (item.hasClock()) {
            digits.setTextSize(18f * s);
            clockWidth = digits.measureText("00:00:00") + 10f * s;
            layer.callTitleWidth = -1f;
        } else if (rateVisible(item, EXPANDED)) {
            clockWidth = 80f * s;
        } else if (showsBattery(item)) {
            clockWidth = 40f * s;
        }
        label.setTextSize(16f * s);
        if (!timedCall(item)) layer.title = fit(item.title, label, f.right - p - clockWidth - tx);
        String[] lines = activityLines(item, f.width());
        layer.subtitle = lines[0];
        layer.detail = lines[1];
        int count = Math.min(3, item.actions.size());
        if (count == 0) {
            return;
        }
        float y = f.top + p + (activityHeaderHeight(layer.detail) + 14f) * s;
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

    private String[] activityLines(IslandItem item, float width) {
        body.setTextSize(14f * m.cardScale);
        float textWidth = width - (18f + 46f + 12f + 18f) * m.cardScale;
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
        if (IslandItem.MEDIA.equals(item.kind)) {
            radius = switch (m.rounding) {
                case 0 -> 0f;
                case 1 -> size * .12f;
                case 3 -> size / 2f;
                default -> radius;
            };
        }
        if (layer.artStart > 0 && m.artFade && !m.reduced && !m.economy && durationScale > 0)
            a *= .25f + .75f * clamp((SystemClock.uptimeMillis() - layer.artStart) / (float) FADE_IN);
        Bitmap bitmap = item.artwork;
        if ((m.vinyl || item.id.equals("sample:VINYL")) && IslandItem.MEDIA.equals(item.kind) && bitmap != null && !bitmap.isRecycled()) {
            vinyl(canvas, layer, bitmap, x, y, size, a);
            return;
        }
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

    /**
     * Artwork as the label of a record. It turns with playback (one turn every four seconds of
     * music), so it stops when the music pauses and adds no drawing of its own: the player already
     * redraws while music plays. Reduced motion and battery saving keep it still.
     */
    private void vinyl(Canvas canvas, Layer layer, Bitmap bitmap, float x, float y, float size, float a) {
        float cx = x + size / 2f, cy = y + size / 2f, r = size / 2f;
        paint(fill, 0xff0d0d0f, a);
        canvas.drawCircle(cx, cy, r, fill);
        line.setStrokeWidth(Math.max(.6f, size * .012f));
        paint(line, 0x2effffff, a);
        for (float groove = .9f; groove > .66f; groove -= .08f) canvas.drawCircle(cx, cy, r * groove, line);
        float label = r * .62f;
        float turn = m.reduced || m.economy ? 0f : (position(layer.item) % 4_000L) * (360f / 4_000f);
        if (layer.shaderSource != bitmap) {
            layer.shaderSource = bitmap;
            layer.shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        }
        float scale = 2f * label / Math.min(bitmap.getWidth(), bitmap.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(cx - bitmap.getWidth() * scale / 2f, cy - bitmap.getHeight() * scale / 2f);
        matrix.postRotate(turn, cx, cy);
        layer.shader.setLocalMatrix(matrix);
        art.setShader(layer.shader);
        art.setAlpha(Math.round(255f * a));
        canvas.drawCircle(cx, cy, label, art);
        art.setShader(null);
        // A light rim on the disc and the spindle hole, drawn last so they stay still.
        paint(line, 0x44ffffff, a);
        canvas.drawCircle(cx, cy, r - line.getStrokeWidth() / 2f, line);
        paint(fill, 0xff0d0d0f, a);
        canvas.drawCircle(cx, cy, Math.max(1f, r * .07f), fill);
    }

    private void symbol(Canvas canvas, IslandItem item, float x, float y, float size, int color, float a) {
        LiveLook look=m.looks.get(item.kind);
        if(look!=null && look.symbol!=0){
            glyphs.draw(canvas,look.symbol,x,y,size,color,a);
            return;
        }
        // A motif that the island chose itself, such as a file transfer, wins over the app's icon.
        if ("recording".equals(item.kind)) {
            paint(fill, RED, a);
            canvas.drawCircle(x + size / 2f, y + size / 2f, size * .26f, fill);
        } else if (item.symbol != 0) {
            glyphs.draw(canvas, item.symbol, x, y, size, color, a);
        } else if (item.icon != null && isActivity(item)) {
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
        if (m.waveStyle == 2) bars += 4;
        float barWidth = w / (bars * 1.9f - 0.9f);
        float step = barWidth * 1.9f;
        float start = cx - w / 2f + barWidth / 2f;
        double t = m.economy || m.reduced || durationScale <= 0f ? 0 : now / 1000.0;
        line.setStrokeWidth(barWidth);
        paint(line, color, a);
        for (int i = 0; i < bars; i++) {
            double motion = 0.55 + 0.27 * Math.sin(t * 5.3 + i * 1.9) + 0.18 * Math.sin(t * 8.9 + i * 2.7 + 1.1);
            if (m.waveStyle == 3) motion = .25 + .75 * Math.abs(Math.sin(t * 3 + i * .6)) * Math.sin(Math.PI * (i+1)/(bars+1));
            if (m.waveStyle == 4) motion = .5 + .4 * Math.cos(t*4 + Math.abs(i-bars/2)*1.8);
            float level = (float) Math.max(0.12, Math.min(1.0, motion)) * layer.wave;
            float half = Math.max(0f, (maxH - barWidth) * level / 2f);
            float x = start + i * step;
            if (m.waveStyle == 1) {
                paint(fill, color, a);
                canvas.drawCircle(x, cy + (i % 2 == 0 ? half : -half) * .65f, barWidth * .55f, fill);
            } else canvas.drawLine(x, cy - half, x, cy + half, line);
        }
    }

    /** Unknown progress has no numeric fraction. Avoid a continuous redraw for a background task. */
    private void pending(Canvas canvas, float cx, float cy, int color, float a, float scale) {
        paint(fill, color, a);
        for (int i = -1; i <= 1; i++) canvas.drawCircle(cx + i * 6f * scale, cy, 2f * scale, fill);
    }

    /**
     * The part of a countdown that is left, from 1 down to 0, or -1 for a timer without a known
     * length. A running countdown is worked out from its end time on every frame the clock redraws;
     * a paused one carries the part left as its progress.
     */
    static float countdownLeft(IslandItem item) {
        if (!IslandItem.TIMER.equals(item.kind) || item.span <= 0) return -1f;
        if (item.hasClock() && item.countDown) {
            return clamp((item.clockBase - SystemClock.elapsedRealtime()) / (float) item.span);
        }
        return item.progress >= 0 ? clamp(item.progress / 100f) : -1f;
    }

    private void ring(Canvas canvas, float cx, float cy, float r, float progress, int color, float a) {
        line.setStrokeWidth(2.6f * m.compactScale);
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
        return PlaybackTimeline.position(item.position, item.positionTime, SystemClock.elapsedRealtime(),
                item.playing ? item.speed : 0f, item.duration);
    }

    private int accentIn, accentMaterial = -1, accentOut;
    private boolean accentCall;

    /** The item's colour, lifted where needed so it reads on every card material. */
    private int accent(IslandItem item) {
        LiveLook look = m == null ? null : m.looks.get(item.kind);
        int base = look != null && look.accent != 0 ? look.accent : baseAccent(item);
        int material = look != null && look.material >= 0 ? look.material : m == null ? Material.OLED : m.material;
        boolean call = IslandItem.CALL.equals(item.kind);
        if (base != accentIn || material != accentMaterial || call != accentCall) {
            accentIn = base;
            accentMaterial = material;
            accentCall = call;
            accentOut = Material.readable(base,
                    Material.surface(material, base, true, m != null && m.tint), material, call);
        }
        return accentOut;
    }

    private static int baseAccent(IslandItem item) {
        if (IslandItem.CALL.equals(item.kind)) return GREEN;
        if (item.accent != 0) {
            return item.accent;
        }
        switch (item.kind) {
            case IslandItem.TIMER: return ORANGE;
            case IslandItem.TRIP:
            case IslandItem.CHARGING: return GREEN;
            case IslandItem.NAVIGATION:
            case IslandItem.PROGRESS: return BLUE;
            case IslandItem.MEDIA: return PINK;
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
