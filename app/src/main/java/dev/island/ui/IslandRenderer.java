package dev.island.ui;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import dev.island.IslandHub;

/**
 * Owns the island's two accessibility overlay windows. Accessibility overlays sit above the status
 * bar, so the island can live where the iPhone's does.
 *
 * <p>The canvas window spans the top of the screen and never takes touches. It only changes size
 * when an animation starts or settles, never during one. A second, invisible window follows the
 * island's resting shape and receives touches, so the rest of the status bar stays usable.
 */
public final class IslandRenderer implements IslandHub.Renderer, IslandView.Callbacks {
    private static final String TAG = "Island";
    private static final int WINDOW_TYPE = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
    private static final long LONG_PRESS_MS = 380L;

    private final Context context;
    private final WindowManager windows;
    private final DisplayManager displays;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Haptics haptics;
    private final IslandView canvas;
    private final Touch touch;
    /** The touch window lives on its own thread: its resizes block that thread, not drawing. */
    private final HandlerThread touchThread;
    private final Handler touchHandler;
    private final WindowManager.LayoutParams canvasParams;
    /** Owned by the touch thread after construction. */
    private final WindowManager.LayoutParams touchParams;
    private int touchX = Integer.MIN_VALUE;
    private int touchWidth;
    private int touchHeight;
    private final float density;
    private final int slop;
    private final HashSet<String> known = new HashSet<>();
    private final Runnable longPress = this::onLongPress;

    private IslandView.Metrics metrics;
    private boolean portrait = true;
    private boolean hasCutout;
    /** Where the expanded island's touch window may reach, clear of system gesture edges. */
    private final Rect shield = new Rect();
    private boolean canvasAttached;
    private boolean touchAttached;
    private boolean closed;
    private List<IslandItem> items = Collections.emptyList();
    private boolean present;
    private String selectedId;
    private boolean expanded;
    private int mode = IslandView.HIDDEN;

    private boolean tracking;
    private boolean swiping;
    private boolean longFired;
    private boolean onBubble;
    private float downX;
    private float downY;

    public IslandRenderer(Context service) {
        context = service;
        windows = service.getSystemService(WindowManager.class);
        displays = service.getSystemService(DisplayManager.class);
        preferences = service.getSharedPreferences("island", Context.MODE_PRIVATE);
        density = service.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(service).getScaledTouchSlop();
        haptics = new Haptics(service);
        canvas = new IslandView(service, this);
        touch = new Touch(service);
        touchThread = new HandlerThread("island-touch", Process.THREAD_PRIORITY_DISPLAY);
        touchThread.start();
        touchHandler = new Handler(touchThread.getLooper());

        canvasParams = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, 1,
                WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        configure(canvasParams, "Island");

        touchParams = new WindowManager.LayoutParams(1, 1, WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        configure(touchParams, "Island touch");

        measure();
    }

    private static void configure(WindowManager.LayoutParams params, String title) {
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 0;
        params.y = 0;
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        params.setTitle(title);
    }

    // ---------------------------------------------------------------- inputs

    @Override
    public void render(List<IslandItem> next, boolean isPresent) {
        if (closed) {
            return;
        }
        present = isPresent;
        items = next == null ? Collections.emptyList() : next;
        String arrived = null;
        HashSet<String> ids = new HashSet<>();
        for (IslandItem item : items) {
            ids.add(item.id);
            if (arrived == null && !known.contains(item.id)) {
                arrived = item.id;
            }
        }
        known.clear();
        known.addAll(ids);
        if (arrived != null) {
            int at = indexOf(arrived);
            int selected = indexOf(selectedId);
            if (selected < 0 || at < selected) {
                if (expanded && selected >= 0) {
                    expanded = false;
                }
                selectedId = arrived;
            }
            String kind = items.get(at).kind;
            if (IslandItem.CHARGING.equals(kind) || IslandItem.RINGER.equals(kind)) {
                main.post(() -> haptics.notice(touch));
            }
        }
        if (indexOf(selectedId) < 0) {
            selectedId = items.isEmpty() ? null : items.get(0).id;
            expanded = false;
        }
        update();
    }

    /** Display size, rotation or density changed. */
    public void refreshConfiguration() {
        if (closed) {
            return;
        }
        measure();
        if (metrics != null) {
            canvas.setMetrics(metrics);
        }
        update();
    }

    public void close() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        removeWindows();
        touchThread.quitSafely();
    }

    // ---------------------------------------------------------------- scene

    private void update() {
        IslandItem primary = primary();
        IslandItem secondary = secondaryFor(primary);
        int next;
        if (!present || !portrait || metrics == null) {
            next = IslandView.HIDDEN;
        } else if (primary == null) {
            next = idleEnabled() ? IslandView.IDLE : IslandView.HIDDEN;
        } else if (expanded || IslandItem.ALERT.equals(primary.kind)) {
            // A new notification shows as an expanded card, like a banner in the island.
            next = IslandView.EXPANDED;
        } else if (IslandItem.CHARGING.equals(primary.kind) || IslandItem.HEADPHONES.equals(primary.kind)) {
            next = IslandView.WIDE;
        } else {
            next = IslandView.COMPACT;
        }
        if (next != IslandView.EXPANDED) {
            expanded = false;
        }
        mode = next;
        touch.describe(primary, secondary, next);

        if (next == IslandView.HIDDEN && (!present || !canvasAttached)) {
            // Screen off or locked: no one is watching, so drop the windows immediately.
            canvas.setScene(null, IslandView.HIDDEN, null);
            removeWindows();
            return;
        }
        canvas.setScene(primary, next, next == IslandView.EXPANDED ? null : secondary);
        if (!canvasAttached && next != IslandView.HIDDEN) {
            canvasParams.height = Math.max(canvas.maximumHeight(), canvas.requiredHeight());
            try {
                windows.addView(canvas, canvasParams);
                canvasAttached = true;
            } catch (RuntimeException failure) {
                Log.w(TAG, "Island window unavailable", failure);
                return;
            }
        }
        syncTouch();
    }

    private IslandItem primary() {
        int index = indexOf(selectedId);
        return index < 0 ? null : items.get(index);
    }

    private IslandItem secondaryFor(IslandItem primary) {
        if (primary == null) {
            return null;
        }
        for (IslandItem item : items) {
            if (!IslandItem.same(item, primary)) {
                return item;
            }
        }
        return null;
    }

    private int indexOf(String id) {
        if (id != null) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id.equals(id)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private boolean idleEnabled() {
        return preferences.getBoolean("idle", hasCutout);
    }

    @Override
    public void onTargetsChanged() {
        if (!canvasAttached) {
            return;
        }
        int needed = canvas.requiredHeight();
        if (needed > canvasParams.height) {
            canvasParams.height = needed;
            relayout(canvas, canvasParams);
        }
    }

    @Override
    public void onSettled() {
        if (canvas.mode() == IslandView.HIDDEN) {
            removeWindows();
        }
    }

    private void syncTouch() {
        if (mode == IslandView.HIDDEN || !canvasAttached) {
            removeTouch();
            return;
        }
        int left;
        int width;
        int height;
        if (mode == IslandView.EXPANDED && expanded) {
            // Cover the screen so the touch that dismisses the expanded island goes no further,
            // but leave the edges free: Home and Back gestures start there, often in windows
            // that sit below this one. A touch there still collapses the island through
            // ACTION_OUTSIDE.
            left = shield.left;
            width = Math.max(1, shield.width());
            height = Math.max(1, shield.bottom);
        } else {
            RectF area = new RectF(canvas.targetIsland());
            if (!canvas.targetBubble().isEmpty()) {
                area.union(canvas.targetBubble());
            }
            left = (int) Math.floor(area.left);
            width = Math.max(1, (int) Math.ceil(area.right) - left);
            height = Math.max(1, (int) Math.ceil(area.bottom + 4f * density));
        }
        if (touchAttached && left == touchX && width == touchWidth && height == touchHeight) {
            return;
        }
        boolean add = !touchAttached;
        touchAttached = true;
        touchX = left;
        touchWidth = width;
        touchHeight = height;
        touchHandler.post(() -> placeTouch(add, left, width, height));
    }

    /** Runs on the touch thread. */
    private void placeTouch(boolean add, int x, int width, int height) {
        touchParams.x = x;
        touchParams.y = 0;
        touchParams.width = width;
        touchParams.height = height;
        try {
            if (add) {
                windows.addView(touch, touchParams);
            } else {
                windows.updateViewLayout(touch, touchParams);
            }
        } catch (RuntimeException failure) {
            Log.w(TAG, "Island touch window unavailable", failure);
        }
    }

    private void relayout(View view, WindowManager.LayoutParams params) {
        try {
            windows.updateViewLayout(view, params);
        } catch (RuntimeException failure) {
            Log.w(TAG, "Island window relayout failed", failure);
        }
    }

    private void removeTouch() {
        main.removeCallbacks(longPress);
        tracking = false;
        if (touchAttached) {
            touchAttached = false;
            touchX = Integer.MIN_VALUE;
            touchHandler.post(() -> {
                try {
                    windows.removeViewImmediate(touch);
                } catch (RuntimeException ignored) {
                    // Already gone with the service connection.
                }
            });
        }
    }

    private void removeWindows() {
        removeTouch();
        if (canvasAttached) {
            try {
                windows.removeViewImmediate(canvas);
            } catch (RuntimeException ignored) {
                // Already gone with the service connection.
            }
            canvasAttached = false;
        }
    }

    // ---------------------------------------------------------------- geometry

    private void measure() {
        Resources resources = context.getResources();
        WindowMetrics maximum = windows.getMaximumWindowMetrics();
        Rect bounds = maximum.getBounds();
        int screenWidth = bounds.width();
        portrait = bounds.height() >= screenWidth;

        int status = 0;
        try {
            status = maximum.getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        } catch (RuntimeException ignored) {
            // Some builds do not report insets for maximum metrics.
        }
        Insets edges = Insets.NONE;
        try {
            WindowInsets insets = maximum.getWindowInsets();
            edges = Insets.max(insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()),
                    Insets.max(insets.getInsets(WindowInsets.Type.systemGestures()),
                            insets.getInsets(WindowInsets.Type.mandatorySystemGestures())));
        } catch (RuntimeException ignored) {
            // Fall back to the minimum margins below.
        }
        int reserve = Math.round(24f * density);
        shield.set(Math.max(reserve, edges.left), 0, screenWidth - Math.max(reserve, edges.right),
                bounds.height() - Math.max(reserve, edges.bottom));

        int id = resources.getIdentifier("status_bar_height", "dimen", "android");
        if (id != 0) {
            status = Math.max(status, resources.getDimensionPixelSize(id));
        }
        if (status <= 0) {
            status = Math.round(24f * density);
        }

        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayCutout cutout = display == null ? null : display.getCutout();
        Rect hole = cutout == null ? null : cutout.getBoundingRectTop();
        if (hole != null && hole.isEmpty()) {
            hole = null;
        }
        hasCutout = hole != null;

        // Apple's island is 126 x 37.33 pt, 11.33 pt from the top of a 393 pt wide screen.
        float widthScale = screenWidth / 393f;
        float appleHeight = 37.33f * widthScale;
        float h;
        float top;
        float cx;
        if (hole != null) {
            cx = hole.exactCenterX();
            h = Math.max(appleHeight * 0.94f, hole.height() + 8f * density);
            top = Math.max(2f * density, hole.exactCenterY() - h / 2f);
        } else {
            cx = screenWidth / 2f;
            h = Math.max(28f * density, Math.min(appleHeight, status - 6f * density));
            top = Math.max(3f * density, status / 2f - h / 2f);
        }
        float s = h / 37.33f;
        float margin = Math.max(8f * density, 11f * widthScale);
        IslandView.Metrics next = new IslandView.Metrics();
        next.s = s;
        next.cx = cx;
        next.top = top;
        next.h = h;
        next.cutoutRight = hole == null ? 0f : hole.right;
        next.idleW = Math.max(126f * s, hole == null ? 0f : hole.width() + h * 0.8f);
        next.compactW = Math.min(screenWidth - 2f * margin, Math.max(232f * s, next.idleW + 2f * 46f * s));
        next.expandedW = screenWidth - 2f * margin;
        next.wideW = Math.min(next.expandedW, Math.max(next.compactW, 330f * s));
        next.expandedRadius = 44f * s;
        next.gap = 7f * s;
        boolean first = metrics == null;
        metrics = next;
        if (first) {
            canvas.setMetrics(metrics);
        }
    }

    // ---------------------------------------------------------------- gestures

    private boolean onTouch(MotionEvent event) {
        float x = event.getRawX();
        float y = event.getRawY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE:
                if (expanded) {
                    collapse();
                }
                return false;
            case MotionEvent.ACTION_DOWN:
                if (mode == IslandView.EXPANDED && expanded && !canvas.targetIsland().contains(x, y)) {
                    // Outside the expanded island: collapse and swallow the rest of the gesture.
                    tracking = false;
                    collapse();
                    return true;
                }
                tracking = true;
                swiping = false;
                longFired = false;
                downX = x;
                downY = y;
                onBubble = mode != IslandView.EXPANDED && canvas.bubbleContains(x, y);
                if (mode == IslandView.EXPANDED) {
                    IslandView.Hit hit = canvas.hitTest(x, y);
                    canvas.setPressedAction(hit == null ? null : hit.action);
                } else {
                    canvas.setPressedPart(onBubble ? IslandView.PART_BUBBLE : IslandView.PART_ISLAND);
                }
                if (mode == IslandView.COMPACT || mode == IslandView.WIDE) {
                    main.postDelayed(longPress, LONG_PRESS_MS);
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!tracking) {
                    return true;
                }
                float dx = x - downX;
                float dy = y - downY;
                if (!swiping && !longFired && Math.hypot(dx, dy) > slop) {
                    swiping = true;
                    main.removeCallbacks(longPress);
                    canvas.setPressedPart(IslandView.PART_NONE);
                    canvas.setPressedAction(null);
                }
                if (swiping) {
                    canvas.setDrag(dx, dy);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (!tracking) {
                    return true;
                }
                tracking = false;
                main.removeCallbacks(longPress);
                canvas.setPressedPart(IslandView.PART_NONE);
                canvas.setPressedAction(null);
                canvas.releaseDrag();
                if (longFired) {
                    return true;
                }
                if (swiping) {
                    swipe(x - downX, y - downY);
                } else {
                    tap(x, y);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                main.removeCallbacks(longPress);
                canvas.setPressedPart(IslandView.PART_NONE);
                canvas.setPressedAction(null);
                canvas.releaseDrag();
                return true;
            default:
                return true;
        }
    }

    private void onLongPress() {
        if (!tracking || swiping || closed) {
            return;
        }
        longFired = true;
        canvas.setPressedPart(IslandView.PART_NONE);
        IslandItem target = onBubble ? secondaryFor(primary()) : primary();
        if (target != null) {
            expand(target);
        }
    }

    private void tap(float x, float y) {
        if (mode == IslandView.EXPANDED) {
            IslandView.Hit hit = canvas.hitTest(x, y);
            if (hit != null) {
                run(hit.action);
                return;
            }
            IslandItem item = primary();
            if (item != null) {
                open(item);
            }
            return;
        }
        if (onBubble) {
            IslandItem item = secondaryFor(primary());
            if (item != null) {
                open(item);
            }
            return;
        }
        if (mode != IslandView.IDLE) {
            clickPrimary();
        }
    }

    private void clickPrimary() {
        if (mode == IslandView.EXPANDED) {
            collapse();
            return;
        }
        IslandItem item = primary();
        if (item != null) {
            open(item);
        }
    }

    private void togglePrimary() {
        IslandItem item = primary();
        if (mode == IslandView.EXPANDED) {
            collapse();
        } else if (item != null) {
            expand(item);
        }
    }

    private void swipe(float dx, float dy) {
        float threshold = 24f * density;
        if (mode == IslandView.EXPANDED) {
            if (dy < -threshold && -dy > Math.abs(dx)) {
                collapse();
            }
            return;
        }
        IslandItem item = onBubble ? secondaryFor(primary()) : primary();
        if (item == null) {
            return;
        }
        if (dy > threshold && dy > Math.abs(dx)) {
            expand(item);
        } else if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) && items.size() > 1) {
            int index = indexOf(selectedId);
            if (index >= 0) {
                selectedId = items.get(Math.floorMod(index + (dx < 0 ? 1 : -1), items.size())).id;
                haptics.tick(touch);
                update();
            }
        }
    }

    private void expand(IslandItem item) {
        selectedId = item.id;
        expanded = true;
        haptics.expand(touch);
        update();
    }

    private void collapse() {
        IslandItem item = primary();
        if (!expanded && item != null && IslandItem.ALERT.equals(item.kind)) {
            if (item.dismiss != null) {
                item.dismiss.run();
            }
            return;
        }
        if (expanded) {
            expanded = false;
            update();
        }
    }

    private void open(IslandItem item) {
        RectF from = new RectF(canvas.targetIsland());
        if (expanded) {
            expanded = false;
            update();
        }
        if (item.openIntent != null && !send(item.openIntent, from)) {
            return;
        }
        if (item.openAction != null) {
            item.openAction.run();
        }
    }

    private void run(IslandItem.Action action) {
        if (action == null) {
            return;
        }
        if (action.intent != null) {
            send(action.intent, null);
        } else if (action.run != null) {
            try {
                action.run.run();
            } catch (RuntimeException failure) {
                Log.w(TAG, "Activity action failed", failure);
            }
        }
    }

    private boolean send(PendingIntent intent, RectF from) {
        Bundle options = null;
        if (intent.isActivity()) {
            ActivityOptions launch;
            if (from != null && canvasAttached && !from.isEmpty()) {
                // The app grows out of the island, like an iPhone opening a Live Activity. The
                // canvas window sits at the screen origin, so island coordinates need no offset.
                launch = ActivityOptions.makeScaleUpAnimation(canvas, Math.round(from.left),
                        Math.round(from.top), Math.max(1, Math.round(from.width())),
                        Math.max(1, Math.round(from.height())));
            } else {
                launch = ActivityOptions.makeBasic();
            }
            if (Build.VERSION.SDK_INT >= 34) {
                launch.setPendingIntentBackgroundActivityStartMode(Build.VERSION.SDK_INT >= 36
                        ? ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                        : ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            options = launch.toBundle();
        }
        try {
            intent.send(context, 0, null, null, null, null, options);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException failure) {
            Log.w(TAG, "Activity target is gone", failure);
            return false;
        }
    }

    /**
     * The invisible window that receives the island's touches and describes it to TalkBack. It
     * runs on the touch thread and hands every event to the main thread.
     */
    private final class Touch extends View {
        private String described = "";

        Touch(Context context) {
            super(context);
            setWillNotDraw(true);
            setSoundEffectsEnabled(false);
            setHapticFeedbackEnabled(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setClickable(true);
            setLongClickable(true);
        }

        void describe(IslandItem primary, IslandItem secondary, int state) {
            String text;
            if (primary == null) {
                text = "Island";
            } else {
                StringBuilder builder = new StringBuilder(primary.title);
                if (!primary.subtitle.isEmpty()) {
                    builder.append(", ").append(primary.subtitle);
                }
                if (state == IslandView.EXPANDED) {
                    builder.append(", expanded");
                }
                if (secondary != null && state != IslandView.EXPANDED) {
                    builder.append(". Also ").append(secondary.title);
                }
                text = builder.toString();
            }
            if (!text.equals(described)) {
                described = text;
                touchHandler.post(() -> setContentDescription(text));
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            MotionEvent copy = MotionEvent.obtain(event);
            main.post(() -> {
                if (!closed) {
                    onTouch(copy);
                }
                copy.recycle();
            });
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            main.post(IslandRenderer.this::clickPrimary);
            return true;
        }

        @Override
        public boolean performLongClick() {
            main.post(IslandRenderer.this::togglePrimary);
            return true;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK,
                    mode == IslandView.EXPANDED ? "Collapse" : "Show details"));
        }
    }
}
