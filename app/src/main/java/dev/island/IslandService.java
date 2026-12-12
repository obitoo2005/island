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
            if (!IslandConfig.unlocked(c) && IslandHub.previewing()) Samples.stop();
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
}
