package dev.island;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

import dev.island.events.IslandListener;
import dev.island.ui.IslandRenderer;

/**
 * Hosts the island's windows and watches only window-level bounds/types (never node content)
 * so the island hides cleanly when the Notification Shade opens or a video enters fullscreen.
 */
public final class IslandService extends AccessibilityService {
    private IslandRenderer renderer;
    private final Rect winBounds = new Rect();

    public static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) {
            return false;
        }
        ComponentName self = new ComponentName(context, IslandService.class);
        for (String entry : enabled.split(":")) {
            if (self.equals(ComponentName.unflattenFromString(entry))) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (renderer == null) {
            renderer = new IslandRenderer(this);
            IslandHub.attach(renderer);
            Recovery.clear(this);
            IslandListener.ensureBound(this);
            inspectEnvironment();
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            inspectEnvironment();
        }
    }

    private void inspectEnvironment() {
        WindowManager wm = getSystemService(WindowManager.class);
        if (wm == null) {
            return;
        }
        WindowMetrics max = wm.getMaximumWindowMetrics();
        Rect screen = max.getBounds();
        int screenW = screen.width();
        int screenH = screen.height();
        int statusH = max.getWindowInsets()
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        // If the service context cannot resolve status-bar insets (top == 0), fail open rather than
        // treating every screen as a fullscreen video.
        boolean statusVisible = statusH <= 0
                || max.getWindowInsets().isVisible(WindowInsets.Type.statusBars());

        boolean shadeOpen = false;
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo win : windows) {
                    if (win == null) {
                        continue;
                    }
                    if (win.getType() == AccessibilityWindowInfo.TYPE_SYSTEM) {
                        win.getBoundsInScreen(winBounds);
                        // A tall system overlay anchored at the top bar is Notification Shade / QS.
                        if (winBounds.top <= statusH + 16
                                && winBounds.height() >= screenH * 0.35f
                                && winBounds.width() >= screenW * 0.55f) {
                            shadeOpen = true;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Window list may be temporarily unavailable during rotation/transition.
        }
        IslandHub.setEnvironment(shadeOpen, !statusVisible);
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt.
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (renderer != null) {
            renderer.refreshConfiguration();
            inspectEnvironment();
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (renderer != null) {
            IslandHub.detach(renderer);
            renderer.close();
            renderer = null;
        }
    }
}
