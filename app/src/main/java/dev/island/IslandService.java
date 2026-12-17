package dev.island;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;

import dev.island.ui.IslandRenderer;

/**
 * Hosts the island's windows. Android only lets accessibility overlays draw and take touches above
 * the status bar. The service subscribes to no accessibility events and never reads the screen.
 */
public final class IslandService extends AccessibilityService {
    private IslandRenderer renderer;
    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(intent.getAction())) {
                if (renderer != null) renderer.refreshConfiguration();
                return;
            }
            if (Intent.ACTION_TIME_TICK.equals(intent.getAction())
                    && !IslandConfig.prefs(c).getBoolean(PrivacySchedule.ENABLED, false)) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                IslandHub.stopPreview();
                if (renderer != null) renderer.screenOff();
                return;
            }
            if ((!IslandConfig.unlocked(c) || IslandConfig.privateSharing(c)) && IslandHub.previewing()) Samples.stop();
            dev.island.events.IslandListener.refreshIfConnected();
            IslandHub.refresh();
        }
    };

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
            android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            } else registerReceiver(screen, filter);
            IslandHub.attach(renderer);
            dev.island.events.IslandListener.reconnect(this);
            Recovery.clear(this);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No events are requested.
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
            unregisterReceiver(screen);
            IslandHub.detach(renderer);
            renderer.close();
            renderer = null;
        }
    }

    private final android.os.Handler scroller = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * Scroll to top: finds the largest scrollable list in the app on screen and pages it back to
     * the start. It reads the window only at that moment, and keeps nothing.
     */
    public void scrollToTop() {
        android.view.accessibility.AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (RuntimeException unavailable) {
            return;
        }
        if (root == null || getPackageName().equals(String.valueOf(root.getPackageName()))) return;
        android.view.accessibility.AccessibilityNodeInfo list = largestScrollable(root, 0);
        if (list == null) return;
        scroller.removeCallbacksAndMessages(null);
        page(list, 0);
    }

    private void page(android.view.accessibility.AccessibilityNodeInfo list, int count) {
        boolean moved;
        try {
            moved = list.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        } catch (RuntimeException gone) {
            moved = false;
        }
        if (moved && count < 40) scroller.postDelayed(() -> page(list, count + 1), 60L);
    }

    private static android.view.accessibility.AccessibilityNodeInfo largestScrollable(
            android.view.accessibility.AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 40) return null;
        android.view.accessibility.AccessibilityNodeInfo best = null;
        long bestArea = 0;
        if (node.isScrollable() && node.isVisibleToUser()) {
            android.graphics.Rect r = new android.graphics.Rect();
            node.getBoundsInScreen(r);
            best = node;
            bestArea = (long) r.width() * r.height();
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo found = largestScrollable(node.getChild(i), depth + 1);
            if (found == null) continue;
            android.graphics.Rect r = new android.graphics.Rect();
            found.getBoundsInScreen(r);
            long area = (long) r.width() * r.height();
            if (area > bestArea) {
                best = found;
                bestArea = area;
            }
        }
        return best;
    }

}
