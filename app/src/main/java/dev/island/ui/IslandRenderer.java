package dev.island.ui;

import android.annotation.SuppressLint;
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
import android.view.Surface;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.island.IslandHub;

/**
 * Owns the island's two accessibility overlay windows and coordinates state transitions, gestures,
 * interactive media scrubbing, cutout calibration, and haptics.
 */
public final class IslandRenderer implements IslandHub.Renderer, IslandView.Callbacks {
    private static final String TAG = "Island";
    private static final int WINDOW_TYPE = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
    private static final long LONG_PRESS_MS = 350L;

    private final Context context;
    private final WindowManager windows;
    private final DisplayManager displays;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Haptics haptics;
    private final IslandView canvas;
    private final Touch touch;
    private final IslandStateController controller = new IslandStateController();
    /** The touch window lives on its own thread: its resizes block that thread, not drawing. */
    private final HandlerThread touchThread;
    private final Handler touchHandler;
    private final WindowManager.LayoutParams canvasParams;
    /** Owned by the touch thread after construction. */
    private final WindowManager.LayoutParams touchParams;
    private int touchX = Integer.MIN_VALUE;
    private int touchWidth;
    private int touchHeight;
    private boolean touchWatchOutside = true;
    private final float density;
    private final int slop;
    private final Runnable longPress = this::onLongPress;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (prefs, key) -> main.post(this::refreshConfiguration);

    private IslandView.Metrics metrics;
    private int measuredScreenW;
    private int measuredScreenH;
    private int measuredRotation = -1;
    private CutoutGeometry.RectBox measuredCutout;
    private boolean portrait = true;
    private boolean hasCutout;
    private final Rect shield = new Rect();
    private boolean canvasAttached;
    private boolean touchAttached;
    private boolean closed;
    private List<IslandItem> rawItems = Collections.emptyList();
    private boolean present;
    private IslandHub.Status envStatus = new IslandHub.Status(false, false, false, false, true);
    private int mode = IslandView.HIDDEN;

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) {}
        @Override public void onDisplayRemoved(int displayId) {}
        @Override public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                refreshConfigurationIfGeometryChanged();
            }
        }
    };
    private boolean tracking;
    private boolean swiping;
    private boolean scrubbing;
    private boolean torchScrubbing;
    private boolean longFired;
    private boolean onBubble;
    private float downX;
    private float downY;

    public IslandRenderer(Context service) {
        context = service;
        windows = service.getSystemService(WindowManager.class);
        displays = service.getSystemService(DisplayManager.class);
        preferences = service.getSharedPreferences("island", Context.MODE_PRIVATE);
        preferences.registerOnSharedPreferenceChangeListener(prefListener);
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
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        configure(touchParams, "Island touch");

        measure();
        if (displays != null) {
            displays.registerDisplayListener(displayListener, main);
        }
    }

    /** Pixel-exact DisplayCutout coordinates require absolute LEFT gravity even in RTL locales. */
    @SuppressLint("RtlHardcoded")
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
    public void render(List<IslandItem> next, boolean isPresent, IslandHub.Status status) {
        if (closed) {
            return;
        }
        present = isPresent;
        rawItems = next == null ? Collections.emptyList() : next;
        if (status != null) {
            envStatus = status;
        }
        canvas.setPrivacy(envStatus.cameraActive, envStatus.micActive);
        canvas.setInteractive(envStatus.interactive);
        update();
    }

    /** Display size, rotation, density, or cutout calibration changed. */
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

    private void refreshConfigurationIfGeometryChanged() {
        if (closed) {
            return;
        }
        WindowMetrics maximum = windows.getMaximumWindowMetrics();
        Rect bounds = maximum.getBounds();
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        int rotation = display == null ? -1 : display.getRotation();
        // Landscape rotations commonly move the cutout to a side edge or hide the status bar.
        // Always rebuild the geometry so DisplayCutout.getBoundingRects() is queried fresh instead
        // of keeping a stale portrait anchor (Spec §9.3, "Dynamic Cutout Re-Query").
        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            refreshConfiguration();
            return;
        }
        CutoutGeometry.RectBox hole = resolveTopCutout(maximum, bounds.width(), resolveStatusHeight(maximum));
        boolean cutoutChanged = !sameBox(measuredCutout, hole);
        if (bounds.width() != measuredScreenW || bounds.height() != measuredScreenH
                || rotation != measuredRotation || cutoutChanged) {
            refreshConfiguration();
        }
    }

    public void close() {
        closed = true;
        if (displays != null) {
            displays.unregisterDisplayListener(displayListener);
        }
        preferences.unregisterOnSharedPreferenceChangeListener(prefListener);
        main.removeCallbacksAndMessages(null);
        removeWindows();
        touchThread.quitSafely();
    }

    // ---------------------------------------------------------------- scene

    private void update() {
        long nowElapsed = android.os.SystemClock.elapsedRealtime();
        IslandStateController.UpdateResult state = controller.update(rawItems, nowElapsed);
        if (state.newlyArrivedKind != null) {
            if (IslandItem.LOW_BATTERY.equals(state.newlyArrivedKind)) {
                main.post(() -> haptics.warning(touch));
            } else if (IslandItem.CHARGING.equals(state.newlyArrivedKind)
                    || IslandItem.RINGER.equals(state.newlyArrivedKind)
                    || IslandItem.FLASHLIGHT.equals(state.newlyArrivedKind)
                    || IslandItem.HEADPHONES.equals(state.newlyArrivedKind)) {
                main.post(() -> haptics.notice(touch));
            } else if (state.autoExpanded) {
                main.post(() -> haptics.expand(touch));
            }
        }

        IslandItem primary = state.primary;
        IslandItem secondary = state.secondary;
        boolean hasCritical = primary != null && primary.relevanceScore >= IslandItem.PRIORITY_CRITICAL;
        boolean hideForShade = envStatus.shadeOpen
                && preferences.getBoolean("hide_in_shade", preferences.getBoolean("hide_in_fullscreen", true));
        // The overlay window itself reports status-bar insets as not visible even while the bar is
        // on screen, so only the accessibility service's window-level check is trustworthy here.
        boolean inFullscreen = envStatus.fullscreen;
        boolean hideForFullscreen = inFullscreen
                && preferences.getBoolean("hide_in_fullscreen", true) && !hasCritical;

        int next;
        if (!present || metrics == null || hideForShade || hideForFullscreen) {
            next = IslandView.HIDDEN;
        } else if (primary == null) {
            boolean showPrivacyIdle = envStatus.cameraActive || envStatus.micActive;
            next = (idleEnabled() || showPrivacyIdle) ? IslandView.IDLE : IslandView.HIDDEN;
        } else if (state.expanded || IslandItem.ALERT.equals(primary.kind)) {
            next = IslandView.EXPANDED;
        } else if (IslandItem.CHARGING.equals(primary.kind)
                || IslandItem.LOW_BATTERY.equals(primary.kind)
                || IslandItem.HEADPHONES.equals(primary.kind)) {
            next = IslandView.WIDE;
        } else {
            next = IslandView.COMPACT;
        }
        if (next != IslandView.EXPANDED) {
            controller.collapse();
        }
        mode = next;
        touch.describe(primary, secondary, next);

        if (next == IslandView.HIDDEN && (!present || !canvasAttached)) {
            canvas.setScene(null, IslandView.HIDDEN, null, 0);
            removeWindows();
            return;
        }
        canvas.setScene(primary, next, next == IslandView.EXPANDED ? null : secondary,
                state.visibleItems.size());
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
        if (mode == IslandView.HIDDEN || mode == IslandView.IDLE || !canvasAttached) {
            removeTouch();
            return;
        }
        int left;
        int width;
        int height;
        final boolean watchOutside;
        if (mode == IslandView.EXPANDED && controller.isExpanded()) {
            left = shield.left;
            width = Math.max(1, shield.width());
            height = Math.max(1, shield.bottom);
            watchOutside = true;
        } else {
            RectF area = new RectF(canvas.targetIsland());
            if (!canvas.targetBubble().isEmpty()) {
                area.union(canvas.targetBubble());
            }
            // Spec §5: pad clickable overlay around cutout so partial hits on camera glass register.
            float pad = 8f * density;
            left = Math.max(0, (int) Math.floor(area.left - pad));
            width = Math.max(1, (int) Math.ceil(area.right + pad) - left);
            height = Math.max(1, (int) Math.ceil(area.bottom + 4f * density));
            watchOutside = false;
        }
        if (touchAttached && left == touchX && width == touchWidth && height == touchHeight
                && watchOutside == touchWatchOutside) {
            return;
        }
        boolean add = !touchAttached;
        touchAttached = true;
        touchX = left;
        touchWidth = width;
        touchHeight = height;
        touchWatchOutside = watchOutside;
        touchHandler.post(() -> placeTouch(add, left, width, height, watchOutside));
    }

    /** Runs on the touch thread. */
    private void placeTouch(boolean add, int x, int width, int height, boolean watchOutside) {
        touchParams.x = x;
        touchParams.y = 0;
        touchParams.width = width;
        touchParams.height = height;
        if (watchOutside) {
            touchParams.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        } else {
            touchParams.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        }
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
        scrubbing = false;
        torchScrubbing = false;
        canvas.cancelScrub();
        canvas.cancelTorchScrub();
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
        WindowMetrics maximum = windows.getMaximumWindowMetrics();
        Rect bounds = maximum.getBounds();
        int screenWidth = bounds.width();
        int screenHeight = bounds.height();
        portrait = screenHeight >= screenWidth;

        Insets edges = Insets.NONE;
        try {
            WindowInsets insets = maximum.getWindowInsets();
            edges = Insets.max(insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()),
                    Insets.max(insets.getInsets(WindowInsets.Type.systemGestures()),
                            insets.getInsets(WindowInsets.Type.mandatorySystemGestures())));
        } catch (RuntimeException ignored) {
            // Fall back to system dimen and display cutout below.
        }
        int reserve = Math.round(24f * density);
        shield.set(Math.max(reserve, edges.left), 0, screenWidth - Math.max(reserve, edges.right),
                screenHeight - Math.max(reserve, edges.bottom));

        int status = resolveStatusHeight(maximum);
        CutoutGeometry.RectBox hole = resolveTopCutout(maximum, screenWidth, status);
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        measuredScreenW = screenWidth;
        measuredScreenH = screenHeight;
        measuredRotation = display == null ? -1 : display.getRotation();
        measuredCutout = hole;
        hasCutout = hole != null;

        CutoutGeometry.Calibration cal = new CutoutGeometry.Calibration(
                preferences.getFloat("cal_offset_x", 0f),
                preferences.getFloat("cal_offset_y", 0f),
                preferences.getFloat("cal_width", 0f),
                preferences.getFloat("cal_radius", 0f));

        IslandView.Metrics next = CutoutGeometry.compute(screenWidth, screenHeight, status, density, hole, cal);
        boolean first = metrics == null;
        metrics = next;
        if (first) {
            canvas.setMetrics(metrics);
        }
    }

    @SuppressLint("InternalInsetResource")
    private int resolveStatusHeight(WindowMetrics maximum) {
        int status = 0;
        try {
            status = maximum.getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        } catch (RuntimeException ignored) {
            // Fall back to internal status_bar_height below only when WindowInsets is unavailable.
        }
        if (status <= 0) {
            Resources resources = context.getResources();
            int id = resources.getIdentifier("status_bar_height", "dimen", "android");
            if (id != 0) {
                status = resources.getDimensionPixelSize(id);
            }
        }
        return status > 0 ? status : Math.round(24f * density);
    }

    private CutoutGeometry.RectBox resolveTopCutout(WindowMetrics maximum, int screenWidth, int status) {
        DisplayCutout insetsCutout = null;
        try {
            insetsCutout = maximum.getWindowInsets().getDisplayCutout();
        } catch (RuntimeException ignored) {
            // Fall back to Display.getCutout() below.
        }
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayCutout cutout = insetsCutout != null ? insetsCutout
                : (display == null ? null : display.getCutout());
        CutoutGeometry.RectBox topRect = null;
        List<CutoutGeometry.RectBox> allRects = null;
        if (cutout != null) {
            Rect top = cutout.getBoundingRectTop();
            if (!top.isEmpty()) {
                topRect = new CutoutGeometry.RectBox(top.left, top.top, top.right, top.bottom);
            }
            List<Rect> rawRects = cutout.getBoundingRects();
            if (rawRects != null && !rawRects.isEmpty()) {
                allRects = new ArrayList<>(rawRects.size());
                for (Rect r : rawRects) {
                    if (r != null && !r.isEmpty()) {
                        allRects.add(new CutoutGeometry.RectBox(r.left, r.top, r.right, r.bottom));
                    }
                }
            }
        }
        return CutoutGeometry.selectTopCutout(topRect, allRects, screenWidth, status);
    }

    private static boolean sameBox(CutoutGeometry.RectBox a, CutoutGeometry.RectBox b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom;
    }

    // ---------------------------------------------------------------- gestures

    private boolean onTouch(MotionEvent event) {
        float x = event.getRawX();
        float y = event.getRawY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE:
                if (controller.isExpanded()) {
                    collapse(false);
                }
                return false;
            case MotionEvent.ACTION_DOWN:
                if (mode == IslandView.EXPANDED && controller.isExpanded()
                        && !canvas.targetIsland().contains(x, y)) {
                    tracking = false;
                    collapse(false);
                    return true;
                }
                tracking = true;
                swiping = false;
                scrubbing = false;
                torchScrubbing = false;
                longFired = false;
                downX = x;
                downY = y;
                onBubble = mode != IslandView.EXPANDED && canvas.bubbleContains(x, y);
                if (mode == IslandView.EXPANDED) {
                    if (canvas.isTorchScrubberHit(x, y)) {
                        torchScrubbing = true;
                        torchScrub(x, false);
                        return true;
                    }
                    if (canvas.isMediaScrubberHit(x, y)) {
                        scrubbing = true;
                        canvas.scrubTo(x, false);
                        return true;
                    }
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
                if (torchScrubbing) {
                    torchScrub(x, false);
                    return true;
                }
                if (scrubbing) {
                    canvas.scrubTo(x, false);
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
                if (torchScrubbing) {
                    torchScrubbing = false;
                    torchScrub(x, true);
                    return true;
                }
                if (scrubbing) {
                    scrubbing = false;
                    long pos = canvas.scrubTo(x, true);
                    IslandItem primary = controller.primary();
                    if (pos >= 0 && primary != null && primary.seekListener != null) {
                        haptics.tick(touch);
                        primary.seekListener.onSeek(pos);
                    }
                    return true;
                }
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
                scrubbing = false;
                torchScrubbing = false;
                canvas.cancelScrub();
                canvas.cancelTorchScrub();
                main.removeCallbacks(longPress);
                canvas.setPressedPart(IslandView.PART_NONE);
                canvas.setPressedAction(null);
                canvas.releaseDrag();
                return true;
            default:
                return true;
        }
    }

    private void torchScrub(float x, boolean commit) {
        int level = canvas.torchScrubTo(x, commit);
        IslandItem primary = controller.primary();
        if (level > 0 && primary != null && primary.torchLevelListener != null) {
            primary.torchLevelListener.onLevel(level, commit);
        }
        if (commit) {
            haptics.tick(touch);
        }
    }

    private void onLongPress() {
        if (!tracking || swiping || scrubbing || torchScrubbing || closed) {
            return;
        }
        longFired = true;
        canvas.setPressedPart(IslandView.PART_NONE);
        IslandItem primary = controller.primary();
        IslandItem target = onBubble ? controller.secondaryFor(primary) : primary;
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
            IslandItem item = controller.primary();
            if (item != null) {
                open(item);
            }
            return;
        }
        if (onBubble) {
            IslandItem item = controller.secondaryFor(controller.primary());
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
        if (mode == IslandView.EXPANDED && controller.isExpanded()) {
            collapse(false);
            return;
        }
        IslandItem item = controller.primary();
        if (item != null) {
            open(item);
        }
    }

    private void togglePrimary() {
        IslandItem item = controller.primary();
        if (mode == IslandView.EXPANDED && controller.isExpanded()) {
            collapse(false);
        } else if (item != null) {
            expand(item);
        }
    }

    private void swipe(float dx, float dy) {
        float threshold = 24f * density;
        if (mode == IslandView.EXPANDED) {
            if (dy < -threshold && -dy > Math.abs(dx)) {
                collapse(true);
            }
            return;
        }
        IslandItem primary = controller.primary();
        IslandItem item = onBubble ? controller.secondaryFor(primary) : primary;
        if (item == null) {
            return;
        }
        if (dy > threshold && dy > Math.abs(dx)) {
            expand(item);
        } else if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy)) {
            if (controller.count() > 1) {
                if (controller.cycle(dx < 0 ? 1 : -1)) {
                    haptics.tick(touch);
                    update();
                }
            } else {
                // Spec §5: horizontal swipe on single activity hides/mutes from island without cancelling source.
                if (item.dismiss != null) {
                    item.dismiss.run();
                } else {
                    controller.mute(item);
                }
                haptics.dismiss(touch);
                update();
            }
        }
    }

    private void expand(IslandItem item) {
        controller.expand(item.id);
        haptics.expand(touch);
        update();
    }

    private void collapse(boolean haptic) {
        IslandItem item = controller.primary();
        if (!controller.isExpanded() && item != null && IslandItem.ALERT.equals(item.kind)) {
            if (item.dismiss != null) {
                item.dismiss.run();
            }
            if (haptic) haptics.dismiss(touch);
            return;
        }
        if (controller.isExpanded()) {
            controller.collapse();
            if (haptic) haptics.dismiss(touch);
            update();
        }
    }

    private void open(IslandItem item) {
        RectF from = new RectF(canvas.targetIsland());
        if (controller.isExpanded()) {
            controller.collapse();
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
        if (action.role == IslandItem.Action.ANSWER) {
            haptics.success(touch);
        } else if (action.role == IslandItem.Action.END_CALL || action.role == IslandItem.Action.CANCEL) {
            haptics.dismiss(touch);
        } else {
            haptics.tick(touch);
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
            // Spec §9.3: Do not trap TalkBack focus on the empty inert cutout pill.
            boolean activeContent = primary != null && state != IslandView.HIDDEN && state != IslandView.IDLE;
            String text;
            if (!activeContent) {
                text = "";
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
                touchHandler.post(() -> {
                    setImportantForAccessibility(activeContent
                            ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
                    setContentDescription(text.isEmpty() ? null : text);
                });
            }
        }

        @SuppressLint("ClickableViewAccessibility")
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
