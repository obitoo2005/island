package dev.island.ui;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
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

import dev.island.Compat;
import dev.island.IslandHub;
import dev.island.IslandFit;
import dev.island.IslandWidths;
import dev.island.IslandConfig;
import dev.island.ActivityRules;
import dev.island.PrivacySchedule;
import dev.island.R;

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
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Haptics haptics;
    private final SensorIndicators sensors;
    private android.animation.ValueAnimator welcome;
    private final IslandView canvas;
    private final Touch touch;
    /** The touch window lives on its own thread: its resizes block that thread, not drawing. */
    private final HandlerThread touchThread;
    private final Handler touchHandler;
    private final WindowManager.LayoutParams canvasParams;
    /** Owned by the touch thread after construction. */
    private final WindowManager.LayoutParams touchParams;
    private final Rect placedTouch = new Rect();
    private final Rect requestedTouch = new Rect();
    private int placement;
    /** Owned only by the touch thread, independent of pending UI requests. */
    private boolean windowAdded;
    private final Runnable retryWindow = this::update;
    private int retries;
    private float density;
    private int slop;
    private final HashSet<String> known = new HashSet<>();
    private final Runnable longPress = this::onLongPress;

    private IslandView.Metrics metrics;
    private boolean orientationAllowed = true;
    private boolean hasCutout;
    private boolean fullscreen;
    private boolean watchingInsets;
    /** Where the expanded island's touch window may reach, clear of system gesture edges. */
    private final Rect shield = new Rect();
    private boolean canvasAttached;
    private boolean parked;
    /** Where Android really put the overlay windows. Read on the touch thread too. */
    private final OverlayOrigin origin = new OverlayOrigin();
    private boolean touchAttached;
    private boolean closed;
    private List<IslandItem> items = Collections.emptyList();
    private boolean present;
    private String selectedId;
    private String pinnedId;
    private StackControls stack;
    private int waitingAlerts;
    private IslandItem pendingTap;
    private final Runnable singleTap = this::fireSingleTap;

    private void fireSingleTap() {
        IslandItem expected = pendingTap;
        pendingTap = null;
        if (expected != null && expected.sameOpen(primary())) gesture(primary(), preferences.getInt("tap", 0));
    }
    private boolean expanded;
    private int mode = IslandView.HIDDEN;

    private ReplyComposer composer;
    private final FocusHistory focus = new FocusHistory();
    private final Runnable closePanel = this::collapse;
    private boolean privateMode;
    private final LockMotif lock = new LockMotif();
    private List<IslandItem> lastNext = Collections.emptyList();
    private boolean lastPresent;
    private int lastWaiting;
    private final Runnable endUnlock = () -> render(lastNext, lastPresent, lastWaiting);
    /** Settings for the padlock on the lock screen and the unlock motif. */
    public static final String LOCK_PADLOCK = "lock_padlock";
    public static final String UNLOCK_MOTIF = "unlock_motif";
    public static final String UNLOCK_LENGTH = "unlock_length";
    /** Short, standard and long unlock motifs, in milliseconds. */
    static final int[] UNLOCK_LENGTHS = {600, 900, 1400};
    private boolean scrubbing;
    private boolean tracking;
    private IslandItem downItem;
    private IslandView.Hit downHit;
    private int downMode;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = this::settingsChanged;

    private void settingsChanged(SharedPreferences prefs, String key) {
        if (PrivacySchedule.affects(key)) {
            if (IslandConfig.privateSharing(context)) IslandHub.stopPreview();
            IslandHub.refresh();
        } else if (ActivityRules.affectsCards(key)) {
            if (composer != null) composer.close();
            if ("previews".equals(key)) IslandHub.refreshSamples();
        } else if ("output".equals(key) || "media_actions".equals(key)) {
            refreshConfiguration();
            IslandHub.refreshSamples();
        } else if (IslandConfig.geometry(key) || IslandConfig.lockGeometry(key)
                || "landscape".equals(key) || "fullscreen".equals(key)
                || key != null && key.startsWith("look_")) refreshConfiguration();
        else if ("auto_close".equals(key)) scheduleClose();
        else if ("privacy_dots".equals(key) || "mic_square".equals(key) || "stack".equals(key) || "activity_switcher".equals(key)
                || "lockscreen".equals(key) || "enabled".equals(key) || "idle".equals(key)) IslandHub.refresh();
        else if (dev.island.Tools.IDLE.equals(key) || "tap".equals(key)) syncTouch();
    }
    private boolean swiping;
    private boolean longFired;
    private boolean onBubble;
    private float downX;
    private float downY;

    public IslandRenderer(Context service) {
        context = service;
        windows = service.getSystemService(WindowManager.class);
        preferences = service.getSharedPreferences("island", Context.MODE_PRIVATE);
        density = service.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(service).getScaledTouchSlop();
        haptics = new Haptics(service);
        sensors = new SensorIndicators(service, main, IslandHub::refresh);
        canvas = new IslandView(service, this);
        canvas.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> main.post(this::checkOrigin));
        if (Compat.WINDOW_METRICS) {
            canvas.setOnApplyWindowInsetsListener((v, insets) -> {
                boolean hiddenBars = !insets.isVisible(WindowInsets.Type.statusBars());
                if (hiddenBars != fullscreen) {
                    fullscreen = hiddenBars;
                    main.post(this::update);
                }
                return insets;
            });
        } else {
            // Android 10 reports the status bar state of the app in front to every window.
            canvas.setOnSystemUiVisibilityChangeListener(visibility -> {
                boolean hiddenBars = (visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
                if (hiddenBars != fullscreen) {
                    fullscreen = hiddenBars;
                    main.post(this::update);
                }
            });
        }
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
        // The canvas spans the screen. Protecting this entire translucent surface
        // would black out the underlying app in screenshots and screen recordings.
        configure(canvasParams, context.getString(R.string.app_name));

        touchParams = new WindowManager.LayoutParams(1, 1, WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        configure(touchParams, context.getString(R.string.touch_window));

        measure();
        preferences.registerOnSharedPreferenceChangeListener(changes);
    }

    // Overlay coordinates, camera bounds and MotionEvent.getRawX() are all relative
    // to the physical left edge, including when app text reads right to left.
    @android.annotation.SuppressLint("RtlHardcoded")
    private static void configure(WindowManager.LayoutParams params, String title) {
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 0;
        params.y = 0;
        Compat.coverCutout(params, false);
        params.setTitle(title);
    }

    // ---------------------------------------------------------------- inputs

    @Override
    public void render(List<IslandItem> next, boolean isPresent, int waiting) {
        if (closed) {
            return;
        }
        // With both builds on, only the Advanced build draws, so one island shows.
        boolean enabled = preferences.getBoolean("enabled", false) && !dev.island.Editions.yielding(context);
        boolean awake = context.getSystemService(android.os.PowerManager.class).isInteractive();
        android.app.KeyguardManager guard = context.getSystemService(android.app.KeyguardManager.class);
        boolean keyguard = guard != null && guard.isKeyguardLocked();
        boolean locked = guard == null || keyguard || guard.isDeviceLocked();
        lastNext = next == null ? Collections.emptyList() : next;
        lastPresent = isPresent;
        lastWaiting = waiting;
        // Listener updates and the screen receiver run in either order. Sample power
        // once per render so a delayed OFF cannot cancel a newer wake or unlock.
        parked = !awake && canvasAttached && enabled && preferences.getBoolean("lockscreen", false)
                && !IslandConfig.privateSharing(context);
        if (!awake) {
            dev.island.events.LifecycleTrace.sleep();
            lock.screenOff(keyguard);
            main.removeCallbacks(endUnlock);
        } else {
            lock.observe(true, keyguard);
            if (lock.readyToUnlock(true, locked)) beginUnlock();
        }
        boolean showedUnlocked = present && !privateMode && mode != IslandView.HIDDEN;
        boolean wasPrivate = privateMode;
        boolean anonymous = enabled && awake && locked && preferences.getBoolean("lockscreen", false);
        // Accessibility alone can show the idle pill and sensor status.
        boolean wasPresent = present;
        present = enabled && awake && (anonymous || !locked) && !IslandConfig.privateSharing(context);
        if (present != wasPresent) dev.island.events.LifecycleTrace.present(
                present ? "renderer: shown" : "renderer: hidden", present);
        boolean leavingLock = wasPrivate || items.size() == 1 && IslandItem.LOCK.equals(items.get(0).kind);
        if (!present || anonymous != privateMode || (!isPresent && !items.isEmpty() && !leavingLock)) {
            cancelGesture();
            main.removeCallbacks(closePanel);
            focus.reset();
            known.clear();
            selectedId = null;
            pinnedId = null;
            cancelPendingTap();
            expanded = false;
            if (!present) {
                // A real screen-off, opt-out or privacy pause still clears immediately.
                if (canvasAttached || wasPresent) canvas.blank();
                if (parked) {
                    removeTouch();
                    canvas.setVisibility(android.view.View.INVISIBLE);
                } else removeWindows();
            } else if (anonymous || !leavingLock) {
                // Drop private layers synchronously, without detaching the safe background
                // or taking the opacity spring through HIDDEN on the way to the padlock.
                removeTouch();
                canvas.clearContent();
            }
        }
        privateMode = anonymous;
        if ((!present || privateMode || !isPresent) && composer != null) composer.close();
        IslandItem old = primary();
        items = next == null || privateMode || !present || !isPresent ? Collections.emptyList() : next;
        if (privateMode && !wasPrivate) {
            main.removeCallbacks(endUnlock);
            dev.island.events.LifecycleTrace.expect(false);
            lock.enterLocked(showedUnlocked, android.os.SystemClock.uptimeMillis());
        }
        items = withLockMotif(items);
        waitingAlerts = items.isEmpty() ? 0 : waiting;
        String arrived = null;
        String playing = null;
        HashSet<String> ids = new HashSet<>();
        for (IslandItem item : items) {
            ids.add(item.id);
            if (playing == null && item.playing) playing = item.id;
            if (arrived == null && !known.contains(item.id)) {
                arrived = item.id;
            }
        }
        known.clear();
        known.addAll(ids);
        if (indexOf(pinnedId) < 0) pinnedId = null;
        boolean calling = !items.isEmpty() && IslandItem.CALL.equals(items.get(0).kind);
        if (composer != null && calling) composer.close();
        int at = indexOf(arrived);
        int selected = indexOf(selectedId);
        if (selected < 0 && indexOf(focus.previous()) >= 0
                && !items.isEmpty() && !temporary(items.get(0)) && !IslandItem.CALL.equals(items.get(0).kind)) {
            selectedId = focus.previous();
            expanded = focus.wasExpanded();
            focus.clear();
            selected = indexOf(selectedId);
            scheduleClose();
        }
        if (at >= 0 && (selected < 0 || at < selected) && (pinnedId == null
                || temporary(items.get(at)) || IslandItem.CALL.equals(items.get(at).kind))) {
            IslandItem incoming = items.get(at);
            if (temporary(incoming) && old != null && !temporary(old)) {
                focus.interrupt(old.id, expanded);
            } else if (!temporary(incoming)) {
                focus.clear();
            }
            selectedId = arrived;
            expanded = false;
            if (IslandItem.CHARGING.equals(incoming.kind) || IslandItem.RINGER.equals(incoming.kind)) {
                if (orientationAllowed) haptics.notice(canvas);
            }
        }
        if (indexOf(selectedId) < 0) {
            selectedId = items.isEmpty() ? null : items.get(0).id;
            expanded = false;
            if (items.isEmpty() || !temporary(items.get(0))) focus.clear();
        }
        if (calling && !IslandItem.CALL.equals(primary().kind)) {
            if (old != null && !temporary(old)) focus.interrupt(old.id, expanded);
            selectedId = items.get(0).id;
            expanded = false;
        } else if (!calling && pinnedId != null && old != null
                && (temporary(old) || IslandItem.CALL.equals(old.kind))
                && !items.isEmpty() && !temporary(items.get(0))) {
            selectedId = pinnedId;
            focus.clear();
        }
        IslandItem current = primary();
        if (!calling && (current == null || !temporary(current))) {
            boolean follow = focus.followPlayback(playing, old != null && old.playing,
                    current != null && current.playing, pinnedId != null);
            if (follow && current != null && IslandItem.MEDIA.equals(current.kind)) {
                selectedId = playing;
                focus.clear();
            }
        }
        if (primary() != null && primary().startExpanded && (old == null || !old.id.equals(primary().id))) expanded = true;
        if (pendingTap != null && !pendingTap.sameOpen(primary())) cancelPendingTap();
        if (!expanded) main.removeCallbacks(closePanel);
        if (tracking && !sameTouchTarget()) {
            cancelGesture();
            scheduleClose();
        }
        update();
    }

    private static boolean temporary(IslandItem item) {
        return IslandItem.ALERT.equals(item.kind) || IslandItem.RINGER.equals(item.kind)
                || IslandItem.CHARGING.equals(item.kind) || IslandItem.HEADPHONES.equals(item.kind)
                || IslandItem.SYSTEM.equals(item.kind) || IslandItem.LOCK.equals(item.kind);
    }

    // ---------------------------------------------------------------- lock and unlock

    private boolean keyguardLocked() {
        android.app.KeyguardManager guard = context.getSystemService(android.app.KeyguardManager.class);
        return guard != null && guard.isKeyguardLocked();
    }

    /**
     * Android reported that the user is present, which it sends once the keyguard has gone. Only
     * then may the island show that the device unlocked.
     */
    public boolean userPresent() {
        if (closed) return false;
        lock.observe(context.getSystemService(android.os.PowerManager.class).isInteractive(), keyguardLocked());
        return lock.requestUnlock();
    }

    private void beginUnlock() {
        long now = android.os.SystemClock.uptimeMillis();
        boolean enabled = preferences.getBoolean("enabled", false) && !dev.island.Editions.yielding(context)
                && preferences.getBoolean(UNLOCK_MOTIF, true) && !IslandConfig.privateSharing(context);
        int length = preferences.getInt(UNLOCK_LENGTH, 1);
        int duration = UNLOCK_LENGTHS[Math.max(0, Math.min(UNLOCK_LENGTHS.length - 1, length))];
        int method = enabled ? UnlockMethod.take(context, now) : 0;
        if (lock.userPresent(now, duration, enabled, method)) {
            dev.island.events.LifecycleTrace.expect(true);
            main.removeCallbacks(endUnlock);
            main.postAtTime(endUnlock, lock.unlockUntil());
        }
    }

    /** Puts the padlock or the unlock motif in front of the live items, when either is due. */
    private List<IslandItem> withLockMotif(List<IslandItem> live) {
        long now = android.os.SystemClock.uptimeMillis();
        int state = present ? lock.state(privateMode, preferences.getBoolean(LOCK_PADLOCK, true), now)
                : LockMotif.NONE;
        if (state == LockMotif.LOCKED) {
            return Collections.singletonList(new IslandItem.Builder("lock:padlock", IslandItem.LOCK)
                    .title(context.getString(R.string.lock_locked))
                    .compactTitle("")
                    .level(IslandView.LOCK_CLOSING)
                    .symbol(Glyphs.LOCK, lock.lockedSince(now))
                    .build());
        }
        if (state != LockMotif.UNLOCKING) return live;
        if (!live.isEmpty() && IslandItem.CALL.equals(live.get(0).kind) || hasAlert(live)) {
            // A call needs the island at once. Alerts are never replayed on unlock, so any
            // alert here arrived during the motif and should not wait behind it.
            lock.cancelUnlock();
            main.removeCallbacks(endUnlock);
            return live;
        }
        int method = lock.method();
        java.util.ArrayList<IslandItem> shown = new java.util.ArrayList<>(live.size() + 1);
        shown.add(new IslandItem.Builder("lock:unlock", IslandItem.LOCK)
                .title(context.getString(R.string.lock_unlocked))
                .compactTitle("")
                .level(IslandView.LOCK_OPENING)
                .symbol(method == 0 ? Glyphs.LOCK : method, lock.unlockSince())
                .build());
        shown.addAll(live);
        return shown;
    }

    private static boolean hasAlert(List<IslandItem> live) {
        for (IslandItem item : live) if (IslandItem.ALERT.equals(item.kind)) return true;
        return false;
    }

    private boolean sameTouchTarget() {
        IslandItem current = onBubble ? secondaryFor(primary()) : primary();
        if (downItem == null && current == null) {
            // The idle pill, which takes touches only for its tools card.
            return downMode == IslandView.IDLE && mode == IslandView.IDLE && idleTools();
        }
        if (downItem == null || !downItem.sameTarget(current)) return false;
        if (longFired) return true;
        if (downMode != mode) return false;
        if (scrubbing) return downItem.sameSeek(current) && canvas.onSeekBar(downX, downY);
        if (swiping) return true;
        return IslandView.Hit.same(downHit, canvas.hitTest(downX, downY))
                && (downHit != null || downItem.sameOpen(current));
    }

    private void cancelGesture() {
        tracking = false;
        downItem = null;
        downHit = null;
        main.removeCallbacks(longPress);
        scrubbing = false;
        canvas.cancelScrub();
        canvas.setPressedPart(IslandView.PART_NONE);
        canvas.setPressedAction(null);
        canvas.releaseDrag();
    }

    private void scheduleClose() {
        main.removeCallbacks(closePanel);
        int seconds = preferences.getInt("auto_close", 8);
        if (expanded && seconds > 0) main.postDelayed(closePanel, 1000L * seconds);
    }

    /** Display size, rotation or density changed. */
    public void refreshConfiguration() {
        if (closed) {
            return;
        }
        if (tracking) cancelGesture();
        measure();
        if ((!orientationAllowed || fullscreen && preferences.getInt("fullscreen", 0) == 2)
                && composer != null) composer.close();
        update();
    }

    /** Clear the editor even if the phone woke before the off event was dispatched. */
    public void screenOff() {
        if (composer != null) composer.close();
        render(Collections.emptyList(), false, 0);
    }

    public void close() {
        closed = true;
        if (composer != null) composer.close();
        sensors.setWatching(false);
        if (welcome != null) welcome.cancel();
        preferences.unregisterOnSharedPreferenceChangeListener(changes);
        main.removeCallbacksAndMessages(null);
        removeWindows();
        touchThread.quitSafely();
    }

    // ---------------------------------------------------------------- scene

    @Override public void welcome() {
        if (closed || welcome != null || !items.isEmpty() || !orientationAllowed || !IslandConfig.unlocked(context)
                || preferences.getInt("look_speed", 1) == 3 || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        welcome = android.animation.ValueAnimator.ofFloat(0f, 1f, 0f);
        welcome.setDuration(1500);
        welcome.addUpdateListener(a -> canvas.welcome((float) a.getAnimatedValue()));
        welcome.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                welcome = null;
                canvas.welcome(0);
                if (!closed) update();
            }
        });
        welcome.start();
        update();
    }

    private void update() {
        if (closed) return;
        // Keyguard hides the status bar transiently as notifications change.
        // Fullscreen app policy must not detach an opted-in anonymous lock surface.
        IslandItem primary = primary();
        boolean lockSurface = privateMode || primary != null && IslandItem.LOCK.equals(primary.kind);
        int behavior = fullscreen && !lockSurface ? preferences.getInt("fullscreen", 0) : 0;
        watchingInsets = present && orientationAllowed && !privateMode && behavior != 0;
        if (composer != null && (behavior == 2 || !orientationAllowed)) composer.close();
        if (composer != null) return;
        boolean visible = present && orientationAllowed && !privateMode && behavior != 2;
        sensors.setWatching(visible && preferences.getBoolean("privacy_dots", true));
        int dot = sensors.current();
        boolean square = preferences.getBoolean("mic_square", false);
        // Only a timed call has room for both dots. Keep camera priority elsewhere,
        // including in the spoken description of the visible indicator.
        if ((dot & PrivacyDot.CAMERA) != 0 && (primary == null
                || !IslandItem.CALL.equals(primary.kind) || !primary.hasClock())) {
            dot = PrivacyDot.CAMERA;
        }
        canvas.setIndicator(dot, square);
        if (welcome != null && (!visible || primary != null)) {
            welcome.cancel();
            return;
        }
        IslandItem secondary = secondaryFor(primary);
        int next;
        if (!present || !orientationAllowed || metrics == null || behavior == 2) {
            next = IslandView.HIDDEN;
        } else if (primary == null) {
            next = (privateMode || dot != PrivacyDot.NONE || welcome != null || behavior == 0 && idleEnabled()) ? IslandView.IDLE : IslandView.HIDDEN;
        } else if (expanded || (IslandItem.ALERT.equals(primary.kind) && !primary.compactAlert)) {
            // A new notification shows as an expanded card, like a banner in the island.
            next = IslandView.EXPANDED;
        } else if (IslandItem.CHARGING.equals(primary.kind) || IslandItem.HEADPHONES.equals(primary.kind)
                || IslandItem.SYSTEM.equals(primary.kind)) {
            next = IslandView.WIDE;
        } else {
            next = IslandView.COMPACT;
        }
        if (next != IslandView.EXPANDED) {
            expanded = false;
        }
        mode = next;
        stack = stackFor(primary);
        canvas.setStack(stack);
        canvas.setWaitingAlerts(primary != null && IslandItem.ALERT.equals(primary.kind) ? waitingAlerts : 0);
        String extra = next == IslandView.EXPANDED && canReply(primary) ? context.getString(R.string.reply) : null;
        canvas.setReply(extra, this::startReply);
        touch.describe(primary, secondary, next, dot, extra);

        if (next == IslandView.HIDDEN && watchingInsets && canvasAttached) {
            // Keep a transparent, non-touchable surface to receive the status bar's return.
            cancelPendingTap();
            canvas.blank();
            removeTouch();
            return;
        }
        if (next == IslandView.HIDDEN && !present) {
            // render() already scrubbed the scene and removed the touch window.
            return;
        }
        if (next == IslandView.HIDDEN && !canvasAttached) {
            canvas.setScene(null, IslandView.HIDDEN, null);
            removeWindows();
            return;
        }
        canvas.setLockedIdle(privateMode && next == IslandView.IDLE);
        canvas.setScene(primary, next, next == IslandView.EXPANDED ? null : secondary);
        if (next != IslandView.HIDDEN) canvas.setVisibility(android.view.View.VISIBLE);
        if (!canvasAttached && next != IslandView.HIDDEN) {
            canvasParams.height = Math.max(canvas.maximumHeight(), canvas.requiredHeight());
            try {
                windows.addView(canvas, canvasParams);
                canvasAttached = true;
            } catch (RuntimeException failure) {
                Log.w(TAG, "Island window unavailable", failure);
                if (canvas.isAttachedToWindow()) {
                    canvasAttached = true;
                } else {
                    retryPlacement();
                    return;
                }
            }
        }
        syncTouch();
    }

    private IslandItem primary() {
        int index = indexOf(selectedId);
        return index < 0 ? null : items.get(index);
    }

    private StackControls stackFor(IslandItem item) {
        if (item == null || IslandItem.CALL.equals(item.kind)) return null;
        int at = indexOf(item.id), count = items.size();
        String prev = items.get(Math.floorMod(at - 1, count)).id;
        String next = items.get((at + 1) % count).id;
        return new StackControls(context, count, at + 1, item.id.equals(pinnedId), prev, next,
                preferences.getBoolean("stack", true), preferences.getBoolean("activity_switcher", false),
                count < 2 ? null : () -> switchBy(-1),
                temporary(item) ? null : () -> togglePin(primary()),
                count < 2 ? null : () -> switchBy(1));
    }

    private void switchBy(int direction) {
        int at = indexOf(selectedId);
        if (at < 0 || items.size() < 2 || IslandItem.CALL.equals(items.get(0).kind)) return;
        focus.clear();
        selectedId = items.get(Math.floorMod(at + direction, items.size())).id;
        canvas.slide(direction);
        scheduleClose();
        update();
    }

    private void togglePin(IslandItem item) {
        if (item == null || temporary(item) || IslandItem.CALL.equals(item.kind)) return;
        pinnedId = item.id.equals(pinnedId) ? null : item.id;
        selectedId = item.id;
        focus.clear();
        android.widget.Toast.makeText(context, context.getString(
                pinnedId == null ? R.string.unpinned : R.string.pinned, item.title),
                android.widget.Toast.LENGTH_SHORT).show();
        update();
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
        if (parked) return;
        if (canvas.mode() == IslandView.HIDDEN && !watchingInsets) {
            removeWindows();
            return;
        }
        checkOrigin();
    }

    /**
     * Both windows ask for the top left corner of the display. A few vendor builds still move
     * overlays below the status bar, which made the pill unreachable from the camera however far
     * it was moved up. Measure where the canvas really is, ask once more with the difference
     * undone, and draw around anything that remains, so the drawing and the touch target keep
     * sharing screen coordinates.
     */
    private void checkOrigin() {
        if (closed || !canvasAttached || !canvas.isAttachedToWindow()) return;
        int[] at = new int[2];
        canvas.getLocationOnScreen(at);
        boolean again;
        synchronized (origin) {
            again = origin.observe(at[1], canvasParams.y);
            if (again) canvasParams.y = origin.request(0);
        }
        if (again) {
            relayout(canvas, canvasParams);
            requestedTouch.setEmpty();
            placedTouch.setEmpty();
            syncTouch();
            return;
        }
        canvas.setOrigin(origin.residual());
    }

    private void syncTouch() {
        IslandItem shown = primary();
        if (privateMode || mode == IslandView.HIDDEN || !canvasAttached
                || shown != null && IslandItem.LOCK.equals(shown.kind)
                || mode == IslandView.IDLE && !idleTools()) {
            removeTouch();
            return;
        }
        int left;
        int top;
        int width;
        int height;
        if (mode == IslandView.EXPANDED && expanded) {
            // Cover the screen so the touch that dismisses the expanded island goes no further,
            // but leave the edges free: Home and Back gestures start there, often in windows
            // that sit below this one. A touch there still collapses the island through
            // ACTION_OUTSIDE.
            left = shield.left;
            top = 0;
            width = Math.max(1, shield.width());
            height = Math.max(1, shield.bottom);
        } else {
            RectF area = new RectF(canvas.targetIsland());
            if (!canvas.targetBubble().isEmpty()) {
                area.union(canvas.targetBubble());
            }
            left = (int) Math.floor(area.left);
            width = Math.max(1, (int) Math.ceil(area.right) - left);
            // Don't cover the status bar above a pill placed below a notch.
            // Keep the invisible touch area usable when Auto shrinks the drawing.
            float padding = PillBounds.touchPadding(area.height(), density);
            top = Math.max(0, (int) Math.floor(area.top - padding));
            height = Math.max(1, (int) Math.ceil(area.bottom + padding) - top);
        }
        Rect target = new Rect(left, top, left + width, top + height);
        if (!requestedTouch.isEmpty() ? requestedTouch.equals(target)
                : touchAttached && placedTouch.equals(target)) return;
        int request = ++placement;
        requestedTouch.set(target);
        touchHandler.post(() -> placeTouch(request, target));
    }

    /** Runs on the touch thread. */
    private void placeTouch(int request, Rect target) {
        touchParams.x = target.left;
        synchronized (origin) {
            touchParams.y = origin.request(target.top);
        }
        touchParams.width = target.width();
        touchParams.height = target.height();
        try {
            if (windowAdded) windows.updateViewLayout(touch, touchParams);
            else windows.addView(touch, touchParams);
            windowAdded = true;
        } catch (RuntimeException failure) {
            Log.w(TAG, "Island touch window unavailable", failure);
            dropTouchWindow();
        }
        boolean success = windowAdded;
        main.post(() -> {
            if (closed || request != placement) return;
            requestedTouch.setEmpty();
            touchAttached = success;
            if (!success) {
                if (tracking) cancelGesture();
                retryPlacement();
                return;
            }
            placedTouch.set(target);
            retries = 0;
            main.removeCallbacks(retryWindow);
        });
    }

    private void dropTouchWindow() {
        try {
            if (windowAdded || touch.isAttachedToWindow()) windows.removeViewImmediate(touch);
        } catch (RuntimeException ignored) { /* removed by the system */ }
        windowAdded = false;
    }

    private void retryPlacement() {
        if (!closed && present && retries < 5 && !main.hasCallbacks(retryWindow)) {
            main.postDelayed(retryWindow, 100L << retries++);
        }
    }

    private void relayout(View view, WindowManager.LayoutParams params) {
        try {
            windows.updateViewLayout(view, params);
        } catch (RuntimeException failure) {
            Log.w(TAG, "Island window relayout failed", failure);
            removeWindows();
            retryPlacement();
        }
    }

    private void removeTouch() {
        if (tracking) cancelGesture();
        main.removeCallbacks(longPress);
        tracking = false;
        if (touchAttached || !requestedTouch.isEmpty()) {
            placement++;
            requestedTouch.setEmpty();
            touchAttached = false;
            placedTouch.setEmpty();
            touchHandler.post(this::dropTouchWindow);
        }
    }

    private void removeWindows() {
        main.removeCallbacks(retryWindow);
        if (!present || closed || mode == IslandView.HIDDEN) retries = 0;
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
        density = resources.getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        synchronized (origin) {
            origin.remeasure();
        }
        Rect bounds = Compat.maximumBounds(windows);
        int screenWidth = bounds.width();
        orientationAllowed = bounds.height() >= screenWidth || preferences.getBoolean("landscape", false);
        if (!canvasAttached) fullscreen = false;

        int status = 0;
        Insets edges = Insets.NONE;
        if (Compat.WINDOW_METRICS) {
            WindowMetrics maximum = windows.getMaximumWindowMetrics();
            try {
                status = maximum.getWindowInsets()
                        .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            } catch (RuntimeException ignored) {
                // Some builds do not report insets for maximum metrics.
            }
            try {
                WindowInsets insets = maximum.getWindowInsets();
                edges = Insets.max(insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()),
                        Insets.max(insets.getInsets(WindowInsets.Type.systemGestures()),
                                insets.getInsets(WindowInsets.Type.mandatorySystemGestures())));
            } catch (RuntimeException ignored) {
                // Fall back to the minimum margins below.
            }
        } else {
            try {
                status = Compat.legacyStatusBar(context, windows);
                edges = Compat.legacyNavigation(context, windows);
            } catch (RuntimeException ignored) {
                // Fall back to the minimum margins below.
            }
        }
        int reserve = Math.round(24f * density);
        shield.set(Math.max(reserve, edges.left), 0, screenWidth - Math.max(reserve, edges.right),
                bounds.height() - Math.max(reserve, edges.bottom));

        if (status <= 0) {
            status = Math.round(24f * density);
        }

        Rect hole = IslandConfig.cameraCutout(context);
        hasCutout = hole != null;

        IslandWidths widths = IslandConfig.widths(context, hole);
        metrics = measureLayout(screenWidth, status, hole, widths, false);
        // Saved manual widths are retained for opt-in use. Keep music and idle settings independent.
        IslandView.Metrics cards = preferences.getBoolean(IslandConfig.CUSTOM_CARDS, false)
                ? metrics : measureLayout(screenWidth, status, hole, widths, true);
        canvas.setMetrics(metrics, cards);
    }

    private IslandView.Metrics measureLayout(int screenWidth, int status, Rect hole,
                                            IslandWidths widths, boolean classic) {
        Rect bounds = Compat.maximumBounds(windows);
        float shortSide = (float) Math.floor(Math.min(screenWidth, bounds.height()) / density);
        IslandFit fit = new IslandFit(shortSide, status / density,
                hole == null ? 0 : hole.width() / density, hole == null ? 0 : hole.top / density,
                hole == null ? 0 : hole.height() / density,
                classic ? 0 : IslandConfig.offset(preferences, "shape_h", -8, 14),
                IslandConfig.position(preferences, "shape_y", -16, 32), preferences.getInt(IslandConfig.PRESET, 0),
                hole == null ? .5f : hole.exactCenterX() / screenWidth,
                preferences.getInt(IslandConfig.CAMERA, IslandFit.CAMERA_AUTO));
        if (fit.below) hole = null;
        float h = fit.height * density;
        // Both windows share this top edge, so the touch target follows every manual offset.
        float top = fit.top * density;
        float limit = IslandFit.horizontalLimit(shortSide);
        float cx = (hole == null ? screenWidth / 2f : hole.exactCenterX())
                + Math.max(-limit, Math.min(limit, IslandConfig.position(preferences, "shape_x", -48, 48))) * density;
        // A smaller idle pill must not shrink text and touch targets in the expanded player.
        float s = Math.min(density, Math.min(screenWidth, bounds.height()) / 320f);
        IslandView.Metrics next = new IslandView.Metrics();
        next.screenWidth = screenWidth;
        next.edge = 4f * density;
        next.headerInset = hole == null ? 0f : Math.max(0f,
                Math.min(28f * density, hole.bottom + 4f * density - top - 18f * s));
        next.s = s;
        next.density = density;
        next.cardScale = PillBounds.cardScale(s);
        next.typeScale = PillBounds.typeScale(context.getResources().getConfiguration().fontScale);
        next.speed = preferences.getInt("look_speed", 1);
        next.bounce = preferences.getInt("look_bounce", 2);
        next.reduced = preferences.getBoolean(dev.island.MotionStyle.REDUCE, false);
        next.material = Math.max(0, Math.min(Material.COUNT - 1, preferences.getInt(Material.KEY, Material.OLED)));
        next.glow = preferences.getBoolean("look_glow", false);
        next.shadow = preferences.getBoolean("look_shadow", false);
        next.tint = preferences.getBoolean("look_tint", true);
        next.rounding = preferences.getInt("look_corners", 2);
        next.playerStyle = preferences.getInt("look_player", 0);
        next.waveStyle = preferences.getInt("look_wave", 0);
        next.lyricOffset = preferences.getInt("look_lyric_offset", 0);
        next.artFade = preferences.getBoolean("look_art_fade", false);
        next.looks = dev.island.events.LiveLook.load(preferences);
        next.vinyl = preferences.getBoolean("look_vinyl", false);
        next.lyricsFolder = dev.island.events.LyricsStore.folder(preferences);
        next.economy = preferences.getBoolean("look_economy", false)
                || context.getSystemService(android.os.PowerManager.class).isPowerSaveMode();
        next.networkRate = dev.island.Advanced.BUILD && !next.economy
                && preferences.getBoolean("look_network_rate", false);
        next.compactScale = Math.min(s, h / 33f);
        next.cx = cx;
        next.top = top;
        next.availableHeight = shield.bottom - top;
        next.h = h;
        next.cutoutLeft = hole == null ? 0f : hole.left;
        next.cutoutRight = hole == null ? 0f : hole.right;
        next.idleW = density * IslandConfig.width(preferences, widths.idle);
        next.musicW = density * IslandConfig.activityWidth(preferences, widths.music);
        next.compactW = density * (classic ? widths.compact.auto : IslandConfig.width(preferences, widths.compact));
        next.lockWidthSet = preferences.contains(IslandConfig.LOCK_WIDTH + IslandConfig.FINE);
        next.lockW = density * IslandConfig.lockDimension(preferences, IslandConfig.LOCK_WIDTH,
                next.compactW / density, Math.max(64, widths.idle.min), widths.compact.max);
        next.lockH = density * IslandConfig.lockDimension(preferences, IslandConfig.LOCK_HEIGHT,
                h / density, 22, 64);
        next.wideW = density * (classic ? widths.banner.auto : IslandConfig.width(preferences, widths.banner));
        // Compute lock defaults above from the original, percentage-based card size.
        // Music keeps its own width even when the manual card controls are disabled.
        boolean manual = preferences.getBoolean(IslandConfig.CUSTOM_CARDS, false);
        next.activityH = manual && preferences.contains(IslandConfig.COMPACT_HEIGHT + IslandConfig.FINE) ? density * IslandConfig.activityHeight(preferences,
                IslandConfig.COMPACT_HEIGHT, h / density) : h;
        next.bannerH = manual && preferences.contains(IslandConfig.BANNER_HEIGHT + IslandConfig.FINE) ? density * IslandConfig.activityHeight(preferences,
                IslandConfig.BANNER_HEIGHT, h / density) : h;
        if (manual) {
            next.compactW = density * IslandConfig.activityWidth(preferences, widths.compact);
            next.wideW = density * IslandConfig.activityWidth(preferences, widths.banner);
        }
        next.customCompact = manual && (next.activityH != h
                || preferences.getInt(widths.compact.key + IslandConfig.FINE, 0) > 0);
        next.customBanner = manual && (next.bannerH != h
                || preferences.getInt(widths.banner.key + IslandConfig.FINE, 0) > 0);
        next.customMusic = next.activityH != h || preferences.getInt(widths.music.key + IslandConfig.FINE, 0) > 0;
        if (hole != null) {
            float shift = IslandConfig.position(preferences, "shape_y", -16, 32) * density;
            next.lensCenter = hole.exactCenterY();
            next.verticalShift = shift;
        }
        next.playerW = density * IslandConfig.width(preferences, widths.player);
        next.player = new PlayerLayout(shortSide, s, next.playerW,
                hole == null ? 0f : hole.bottom + 4f * density - top,
                IslandConfig.offset(preferences, IslandConfig.PLAYER_SIZE, -1, 1),
                preferences.getBoolean("output", false));
        next.expandedW = density * (classic ? widths.expanded.auto : IslandConfig.width(preferences, widths.expanded));
        float radiusChange = classic ? 0f : IslandConfig.offset(preferences, "shape_r", -18, 12);
        next.expandedRadius = Math.max(16f * density, 44f * s + radiusChange * density);
        next.gap = 7f * s;
        return next;
    }

    // ---------------------------------------------------------------- gestures

    private boolean onTouch(MotionEvent event) {
        if (privateMode || composer != null || !present || mode == IslandView.HIDDEN) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !IslandConfig.unlocked(context)) return false;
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
                main.removeCallbacks(closePanel);
                tracking = true;
                swiping = false;
                longFired = false;
                downX = x;
                downY = y;
                onBubble = mode != IslandView.EXPANDED && canvas.bubbleContains(x, y);
                downItem = onBubble ? secondaryFor(primary()) : primary();
                downMode = mode;
                downHit = canvas.hitTest(x, y);
                scrubbing = canvas.onSeekBar(x, y);
                if (scrubbing) {
                    canvas.scrub(x);
                    return true;
                }
                if (mode == IslandView.EXPANDED) {
                    canvas.setPressedAction(downHit == null ? null : downHit.action);
                } else {
                    canvas.setPressedPart(onBubble ? IslandView.PART_BUBBLE : IslandView.PART_ISLAND);
                }
                if (mode == IslandView.COMPACT || mode == IslandView.WIDE) {
                    main.postAtTime(longPress, event.getDownTime() + LONG_PRESS_MS);
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!tracking) {
                    return true;
                }
                if (scrubbing) {
                    canvas.scrub(x);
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
                if (!sameTouchTarget() || !IslandConfig.unlocked(context) || IslandConfig.privateSharing(context)
                        || !longFired && !swiping && !scrubbing && (!IslandView.Hit.same(downHit, canvas.hitTest(x, y))
                        || onBubble != (mode != IslandView.EXPANDED && canvas.bubbleContains(x, y)))) {
                    cancelGesture();
                    scheduleClose();
                    return true;
                }
                // Both events can reach the main thread together on a busy phone.
                // Classify a stationary hold by its input timestamps in that case.
                if (!longFired && !swiping && !scrubbing
                        && (mode == IslandView.COMPACT || mode == IslandView.WIDE)
                        && event.getEventTime() - event.getDownTime() >= LONG_PRESS_MS
                        && Math.hypot(x - downX, y - downY) <= slop) {
                    onLongPress();
                }
                scheduleClose();
                if (scrubbing) {
                    long position = canvas.scrub(x);
                    IslandItem target = primary();
                    cancelGesture();
                    if (target != null && target.seek != null) {
                        try { target.seek.accept(position); haptics.tick(canvas); }
                        catch (RuntimeException ignored) { /* session ended */ }
                    }
                    return true;
                }
                tracking = false;
                downItem = null;
                downHit = null;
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
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cancelGesture();
                scheduleClose();
                return true;
            default:
                return true;
        }
    }

    private void onLongPress() {
        if (!tracking || swiping || closed || !sameTouchTarget() || !IslandConfig.unlocked(context)) {
            return;
        }
        longFired = true;
        canvas.setPressedPart(IslandView.PART_NONE);
        IslandItem target = onBubble ? secondaryFor(primary()) : primary();
        if (target != null) {
            cancelPendingTap();
            gesture(target, preferences.getInt("hold_action", 1));
        }
    }

    /** The idle pill takes touches only when the user turned on its tools card. */
    private boolean idleTools() {
        return (preferences.getBoolean(dev.island.Tools.IDLE, false) || preferences.getInt("tap",0)>=5) && present && !privateMode
                && IslandConfig.unlocked(context) && !IslandConfig.privateSharing(context);
    }

    private void tap(float x, float y) {
        if (mode == IslandView.IDLE) {
            if (!idleTools() || !items.isEmpty()) return;
            if (panel(preferences.getInt("tap",0))) return;
            dev.island.Tools.showCard(context);
            int at = indexOf(dev.island.Tools.CARD_ID);
            if (at >= 0) expand(items.get(at));
            return;
        }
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
            if (items.size() > 2 && preferences.getBoolean("stack", true)) {
                switchBy(1);
                return;
            }
            IslandItem item = secondaryFor(primary());
            if (item != null) {
                open(item);
            }
            return;
        }
        if (mode != IslandView.IDLE) {
            IslandItem item = primary();
            int twice = preferences.getInt("double_tap", 0);
            if (twice == 0 || item == null) {
                gesture(item, preferences.getInt("tap", 0));
            } else if (pendingTap != null && pendingTap.sameOpen(item)
                    && Math.hypot(x - lastTapX, y - lastTapY) < 36f * density) {
                cancelPendingTap();
                gesture(item, twice == 5 ? 0 : twice);
            } else {
                cancelPendingTap();
                pendingTap = item;
                lastTapX = x;
                lastTapY = y;
                main.postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout());
            }
        }
    }

    private float lastTapX, lastTapY;

    private void cancelPendingTap() {
        pendingTap = null;
        main.removeCallbacks(singleTap);
    }

    private boolean panel(int action) {
        String screen = switch (action) {
            case 5 -> dev.island.events.LivePanel.HOME;
            case 6 -> dev.island.events.LivePanel.CENTER;
            case 7 -> dev.island.events.LivePanel.TOOLS;
            case 8 -> dev.island.events.LivePanel.MEDIA;
            case 9 -> dev.island.events.LivePanel.BATTERY;
            default -> null;
        };
        if (screen == null) return false;
        if (expanded) collapse();
        dev.island.events.LivePanel.open(context,screen);
        return true;
    }

    private void gesture(IslandItem item, int action) {
        if (item == null || !interactive() || panel(action)) return;
        switch (action) {
            case 1 -> expand(item);
            case 2 -> {
                if (items.size() > 1 && !IslandItem.CALL.equals(item.kind)) switchBy(1);
                else expand(item);
            }
            case 3 -> {
                if (temporary(item) || IslandItem.CALL.equals(item.kind)) expand(item);
                else togglePin(item);
            }
            case 4 -> {
                if (item.toggle != null) run(item.toggle);
                else expand(item);
            }
            default -> open(item);
        }
    }

    private boolean interactive() {
        return !closed && present && !privateMode && composer == null && mode != IslandView.HIDDEN
                && IslandConfig.unlocked(context) && !IslandConfig.privateSharing(context);
    }

    private void clickPrimary() {
        // TalkBack activation should open the same content as a tap on the card body.
        if (closed || !present || privateMode || composer != null || mode == IslandView.HIDDEN) return;
        IslandItem item = primary();
        if (item != null) {
            open(item);
        }
    }

    private void togglePrimary() {
        if (closed || !present || privateMode || mode == IslandView.HIDDEN || !IslandConfig.unlocked(context)) return;
        IslandItem item = primary();
        if (mode == IslandView.EXPANDED) {
            collapse();
        } else if (item != null) {
            expand(item);
        }
    }

    private void swipe(float dx, float dy) {
        cancelPendingTap();
        float threshold = 24f * density;
        if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) && items.size() > 1) {
            int direction = dx < 0 ? 1 : -1;
            switchBy(preferences.getBoolean("reverse_swipe", false) ? -direction : direction);
            haptics.tick(canvas);
            return;
        }
        if (mode == IslandView.EXPANDED) {
            if (dy < -threshold && -dy > Math.abs(dx)) {
                haptics.tick(canvas);
                collapse();
            }
            return;
        }
        IslandItem item = onBubble ? secondaryFor(primary()) : primary();
        if (item == null) {
            if (mode == IslandView.IDLE && dy > threshold && dy > Math.abs(dx)) tap(downX, downY);
            return;
        }
        if (IslandItem.ALERT.equals(item.kind) && dy <= -PillBounds.dismissDistance(downY, density)
                && -dy > Math.abs(dx)) {
            if (item.dismiss != null) {
                haptics.tick(canvas);
                item.dismiss.run();
            }
        } else if (dy > threshold && dy > Math.abs(dx)) {
            expand(item);
        }
    }

    private void expand(IslandItem item) {
        if (privateMode || !IslandConfig.unlocked(context)) return;
        if (!temporary(item)) focus.clear();
        selectedId = item.id;
        expanded = true;
        scheduleClose();
        haptics.expand(canvas);
        update();
    }

    private void collapse() {
        main.removeCallbacks(closePanel);
        IslandItem item = primary();
        if (item != null && dev.island.Tools.CARD_ID.equals(item.id)) {
            expanded = false;
            dev.island.Tools.hideCard();
            return;
        }
        if (item != null && IslandItem.ALERT.equals(item.kind)) {
            expanded = false;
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

    private boolean canReply(IslandItem item) {
        return item != null && item.reply != null && preferences.getBoolean("quick_replies", true);
    }

    @Override public int replySampleClearance() {
        return canvasAttached && mode != IslandView.HIDDEN ? (int) Math.ceil(canvas.targetIsland().bottom) : 0;
    }

    private void startReply() {
        IslandItem item = primary();
        if (closed || !present || privateMode || mode != IslandView.EXPANDED || composer != null
                || !IslandConfig.unlocked(context) || IslandConfig.privateSharing(context) || !canReply(item)) return;
        if (IslandConfig.blocked(preferences, item.packageName)
                || !IslandConfig.style(preferences, item.packageName).previews(preferences.getBoolean("previews", true))) return;
        ReplyComposer editor;
        try {
            editor = new ReplyComposer(context, item, () -> {
                composer = null;
                if (!closed) main.post(IslandHub::refresh);
            });
        } catch (RuntimeException unavailable) {
            android.widget.Toast.makeText(context, R.string.open_to_reply, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (!editor.showEditor(canvas.targetIsland())) {
            android.widget.Toast.makeText(context, R.string.open_to_reply, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        composer = editor;
        expanded = false;
        main.removeCallbacks(closePanel);
        // Stop accepting card gestures now, but keep the card in place until the
        // secure reply window has a frame ready. Never remove a newer scene.
        removeTouch();
        editor.onFirstFrame(() -> {
            if (composer != editor || closed) return;
            canvas.blank();
            removeWindows();
        });
        if (item.dismiss != null) item.dismiss.run();
    }

    private void open(IslandItem item) {
        if (privateMode || !present || !IslandConfig.unlocked(context) || IslandConfig.privateSharing(context)) return;
        RectF from = new RectF(canvas.targetIsland());
        if (expanded) {
            expanded = false;
            update();
        }
        boolean launched = item.openIntent != null && send(item.openIntent, from);
        if (!launched && IslandItem.MEDIA.equals(item.kind)
                && item.source instanceof android.media.session.MediaSession.Token) {
            // Some controllers (including Spotify) have no session activity. Resolve the
            // selected session's own launcher at tap time, never a notification or URL.
            try {
                Intent app = context.getPackageManager().getLaunchIntentForPackage(item.packageName);
                if (app != null && app.getComponent() != null
                        && item.packageName.equals(app.getComponent().getPackageName())) {
                    context.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), launchOptions(from).toBundle());
                    return;
                }
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // The source app can disappear after the last playback callback.
            }
            android.widget.Toast.makeText(context, R.string.player_unavailable, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (item.openIntent != null && !launched) return;
        if (item.openAction != null) {
            item.openAction.run();
        }
    }

    private void run(IslandItem.Action action) {
        if (action == null || closed || !present || privateMode || !IslandConfig.unlocked(context)
                || IslandConfig.privateSharing(context)) {
            return;
        }
        if (action.intent != null) {
            if (action.guard != null && !action.guard.getAsBoolean()) return;
            if (send(action.intent, null)) haptics.tick(canvas);
        } else if (action.run != null) {
            try {
                action.run.run();
                haptics.tick(canvas);
            } catch (RuntimeException failure) {
                Log.w(TAG, "Activity action failed", failure);
            }
        }
    }

    private ActivityOptions launchOptions(RectF from) {
        if (from == null || !canvasAttached || from.isEmpty()) return ActivityOptions.makeBasic();
        return ActivityOptions.makeScaleUpAnimation(canvas, Math.round(from.left),
                Math.round(from.top), Math.max(1, Math.round(from.width())),
                Math.max(1, Math.round(from.height())));
    }

    private boolean send(PendingIntent intent, RectF from) {
        Bundle options = null;
        if (!Compat.INTENT_DETAILS) {
            // Android 10 and 11 cannot tell whether a PendingIntent starts an activity. Taps on
            // the island usually open one, so keep the launch animation for those only.
            if (from != null) options = launchOptions(from).toBundle();
        } else if (intent.isActivity()) {
            ActivityOptions launch = launchOptions(from);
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
        // Published on this window's thread. Retain IDs only for identical targets, so
        // a delayed accessibility request cannot pick up a replacement action.
        private IslandItem describedItem;
        private int describedState;
        private int nextId = 0x03000000;
        private final android.util.SparseArray<IslandItem.Action> commands = new android.util.SparseArray<>();

        Touch(Context context) {
            super(context);
            setWillNotDraw(true);
            setSoundEffectsEnabled(false);
            setHapticFeedbackEnabled(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setClickable(true);
            setLongClickable(true);
        }

        void describe(IslandItem primary, IslandItem secondary, int state, int dot, String extra) {
            StringBuilder text = new StringBuilder();
            java.util.ArrayList<IslandItem.Action> options = new java.util.ArrayList<>();
            if (primary == null) {
                text.append(context.getString(R.string.app_name));
            } else {
                text.append(primary.title);
                if (!primary.subtitle.isEmpty()) text.append(", ").append(primary.subtitle);
                if (!primary.output.isEmpty()) text.append(", ").append(primary.output);
                if (IslandItem.TRIP.equals(primary.kind) && text.indexOf(primary.compactTitle) < 0) {
                    text.append(", ").append(primary.compactTitle);
                }
                if (primary.indeterminate) text.append(", ").append(context.getString(R.string.a11y_progress));
                else if (primary.progress >= 0 && text.indexOf(primary.progress + "%") < 0)
                    text.append(", ").append(primary.progress).append('%');
                if (state == IslandView.EXPANDED) text.append(", ").append(context.getString(R.string.a11y_expanded));
                if (secondary != null && state != IslandView.EXPANDED)
                    text.append(". ").append(context.getString(R.string.a11y_also, secondary.title));
                if (extra != null) text.append(". ").append(context.getString(R.string.a11y_reply));
                if (waitingAlerts > 0 && IslandItem.ALERT.equals(primary.kind)) {
                    text.append(". ").append(context.getResources().getQuantityString(
                            R.plurals.waiting_alerts, waitingAlerts, waitingAlerts));
                }
                if (stack != null && stack.count > 1)
                    text.append(". ").append(context.getString(R.string.stack_position, stack.position, stack.count));
                options.addAll(primary.supported());
                if (primary.seek != null && primary.duration > 0) {
                    options.add(local(R.string.seek_back, "seekBack", () -> seekBy(-10000)));
                    options.add(local(R.string.seek_forward, "seekForward", () -> seekBy(10000)));
                }
                if (extra != null) options.add(local(R.string.reply, "reply", IslandRenderer.this::startReply));
                if (primary.dismiss != null) options.add(local(R.string.dismiss, "dismiss", primary.dismiss));
                if (stack != null) options.addAll(stack.actions());
            }
            if ((dot & PrivacyDot.MIC) != 0) text.append(". ").append(context.getString(R.string.a11y_microphone));
            if ((dot & PrivacyDot.CAMERA) != 0) text.append(". ").append(context.getString(R.string.a11y_camera));
            String description = text.toString();
            touchHandler.post(() -> {
                boolean same = describedItem != null && describedItem.sameTarget(primary)
                        && describedState == state && commands.size() == options.size();
                for (int i = 0; same && i < options.size(); i++) {
                    same = IslandItem.Action.same(commands.valueAt(i), options.get(i));
                }
                describedItem = primary;
                describedState = state;
                if (!same) commands.clear();
                for (int i = 0; i < options.size(); i++) {
                    if (same) commands.setValueAt(i, options.get(i));
                    else commands.put(++nextId, options.get(i));
                }
                if (!description.contentEquals(getContentDescription() == null ? "" : getContentDescription())) {
                    setContentDescription(description);
                } else if (!same && isAttachedToWindow()) {
                    sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
                }
            });
        }

        private IslandItem.Action local(int name, String id, Runnable task) {
            return new IslandItem.Action(context.getString(name), 0, null, task, "island:" + id);
        }

        private void seekBy(long offset) {
            IslandItem current = primary();
            if (current == null || current.seek == null) return;
            long at = PlaybackTimeline.position(current.position, current.positionTime,
                    android.os.SystemClock.elapsedRealtime(), current.playing ? current.speed : 0f, current.duration);
            current.seek.accept(Math.max(0, Math.min(current.duration, at + offset)));
        }

        // Raw touch is resolved against the visible sub-control on the main thread.
        // Accessibility clicks instead use performClick and the named actions below.
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            MotionEvent copy = MotionEvent.obtain(event);
            main.post(() -> {
                try {
                    if (!closed) onTouch(copy);
                } finally {
                    copy.recycle();
                }
            });
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            IslandItem expected = describedItem;
            main.post(() -> {
                if (interactive() && expected != null && expected.sameOpen(primary())) clickPrimary();
            });
            return true;
        }

        @Override
        public boolean performLongClick() {
            IslandItem expected = describedItem;
            main.post(() -> {
                if (interactive() && expected != null && expected.sameTarget(primary())) togglePrimary();
            });
            return true;
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle args) {
            IslandItem.Action selected = commands.get(action);
            if (selected == null) return super.performAccessibilityAction(action, args);
            IslandItem expected = describedItem;
            int expectedState = describedState;
            main.post(() -> {
                IslandItem current = primary();
                if (!interactive() || expected == null || !expected.sameTarget(current) || expectedState != mode) return;
                if ("island:reply".equals(selected.command)) {
                    if (expected.reply == current.reply) startReply();
                } else if ("island:dismiss".equals(selected.command)) {
                    if (expected.dismiss == current.dismiss) run(selected);
                } else if ("island:seekBack".equals(selected.command) || "island:seekForward".equals(selected.command)) {
                    if (expected.sameSeek(current)) run(selected);
                } else {
                    java.util.ArrayList<IslandItem.Action> valid = new java.util.ArrayList<>(current.supported());
                    if (stack != null) valid.addAll(stack.actions());
                    for (IslandItem.Action option : valid) {
                        if (IslandItem.Action.same(selected, option)) {
                            run(option);
                            break;
                        }
                    }
                }
            });
            return true;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
            for (int i = 0; i < commands.size(); i++) {
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        commands.keyAt(i), commands.valueAt(i).label));
            }
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(
                    describedState == IslandView.EXPANDED ? R.string.collapse : R.string.show_details)));
        }
    }
}
