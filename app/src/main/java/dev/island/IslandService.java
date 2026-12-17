package dev.island;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;

import dev.island.ui.IslandRenderer;

/**
 * Hosts the island's windows. Android only lets accessibility overlays draw and take touches above
 * the status bar. The service subscribes to no accessibility events. It reads the window under the
 * island only when you use the Scroll to top gesture, to find the list to scroll.
 */
public final class IslandService extends AccessibilityService {
    private IslandRenderer renderer;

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
            IslandHub.setScroller(this::scrollToTop);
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

    /** Scrolls the biggest scrolling list on screen back to its start. */
    private void scrollToTop() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return;
        }
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        android.graphics.Rect bounds = new android.graphics.Rect();
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 2000) {
            AccessibilityNodeInfo node = queue.poll();
            if (node.isScrollable() && node.isVisibleToUser()) {
                node.getBoundsInScreen(bounds);
                long area = (long) bounds.width() * bounds.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = node;
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
        }
        if (best == null) {
            return;
        }
        android.os.Bundle position = new android.os.Bundle();
        position.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT, 0);
        position.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, 0);
        if (best.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.getId(), position)) {
            return;
        }
        // Lists without positions scroll back a page at a time, as far as they go.
        for (int page = 0; page < 40; page++) {
            if (!best.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                break;
            }
        }
    }

    private void shutdown() {
        IslandHub.setScroller(null);
        if (renderer != null) {
            IslandHub.detach(renderer);
            renderer.close();
            renderer = null;
        }
    }
}
