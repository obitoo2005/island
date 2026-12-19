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
import dev.island.events.IslandListener;
import dev.island.events.KeyguardSettle;
import dev.island.events.LifecycleTrace;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.os.PowerManager;

/**
 * Hosts the island's windows. Android only lets accessibility overlays draw and take touches above
 * the status bar. The service subscribes to no accessibility events and never reads the screen.
 */
public final class IslandService extends AccessibilityService {
    private IslandRenderer renderer;
    private AutoProfiles automatic;
    private static IslandService bound;
    public static void playbackChanged() {
        if (bound != null && bound.automatic != null && IslandConfig.prefs(bound).contains("trigger_8"))
            bound.automatic.check();
    }
    public static boolean quickSettings() {
        return bound != null && IslandConfig.unlocked(bound) && bound.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
    }
    /** Notices the other build's island being turned on or off, so only one draws. */
    private final android.database.ContentObserver services =
            new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            Editions.invalidate();
            IslandHub.refresh();
            dev.island.events.IslandListener.refreshIfConnected();
        }
    };
    // The default display can turn on before SCREEN_ON reaches either service.
    // Display changes are hints only. Never infer an unlock from display state.
    private int displayState;
    private final DisplayManager.DisplayListener display = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (id != Display.DEFAULT_DISPLAY || renderer == null) return;
            Display current = getSystemService(DisplayManager.class).getDisplay(id);
            if (current == null || current.getState() == displayState) return;
            displayState = current.getState();
            if (displayState == Display.STATE_ON && getSystemService(PowerManager.class).isInteractive()) {
                wake(IslandService.this, false);
                IslandListener.refreshIfConnected();
            } else if (!getSystemService(PowerManager.class).isInteractive()) {
                sleep();
                IslandListener.refreshIfConnected();
            }
        }
    };

    private void sleep() {
        KeyguardSettle.cancel();
        IslandHub.stopPreview();
        if (renderer != null) renderer.screenOff();
        Advanced.screenOff();
    }

    // Whichever receiver runs first selects the safe scene before reading rankings,
    // evaluating profiles or contacting optional services.
    public static void wake(Context c, boolean unlocking) {
        LifecycleTrace.signal(unlocking);
        if (unlocking && bound != null && bound.renderer != null) bound.renderer.userPresent();
        if (IslandHub.previewing() && (!IslandConfig.unlocked(c) || IslandConfig.privateSharing(c))) Samples.stop();
        // Arm before the render. If Android clears the flags between the two
        // samples, the render itself observes dismissal and consumes it once.
        if (unlocking) KeyguardSettle.userPresent(c);
        else KeyguardSettle.awaitUnlock(c);
        IslandHub.refresh();
    }

    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                if (c.getSystemService(PowerManager.class).isInteractive()) {
                    LifecycleTrace.note(c, "service: late screen off", false);
                    if (!IslandConfig.unlocked(c)) wake(c, false);
                } else sleep();
                return;
            }
            if (Intent.ACTION_USER_PRESENT.equals(action) || Intent.ACTION_SCREEN_ON.equals(action)) {
                boolean unlocking = Intent.ACTION_USER_PRESENT.equals(action);
                wake(c, unlocking);
                LifecycleTrace.note(c, unlocking ? "service: user present" : "service: screen on", false);
                IslandListener.refreshIfConnected();
                if (automatic != null) automatic.check();
                if (unlocking) Advanced.userPresent();
                else if (c.getSystemService(PowerManager.class).isInteractive()) Advanced.screenOn(c);
                if (!IslandListener.connected()) IslandListener.reconnect(c);
                return;
            }
            if (automatic != null) automatic.check();
            if (android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(intent.getAction())) {
                if (renderer != null) renderer.refreshConfiguration();
                if (IslandListener.connected()) IslandListener.refreshIfConnected();
                else IslandListener.reconnect(c);
                return;
            }
            if (Intent.ACTION_TIME_CHANGED.equals(intent.getAction())) Tools.wallClockChanged(c);
            if (android.os.Build.VERSION.SDK_INT >= 31
                    && android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(intent.getAction())) {
                Tools.rescheduleTimers(c);
                return;
            }
            if (Intent.ACTION_TIME_TICK.equals(intent.getAction())
                    && !IslandConfig.prefs(c).getBoolean(PrivacySchedule.ENABLED, false)) {
                // The at-a-glance card shows the time, so it follows the minute while it is open.
                if (Tools.cardShowing()) IslandHub.refresh();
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
        bound = this;
        if (renderer == null) {
            renderer = new IslandRenderer(this);
            automatic = new AutoProfiles(this);
            android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            if (Advanced.BUILD && android.os.Build.VERSION.SDK_INT >= 31)
                filter.addAction(android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED);
            filter.addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            filter.addAction(android.os.BatteryManager.ACTION_CHARGING);
            filter.addAction(android.os.BatteryManager.ACTION_DISCHARGING);
            filter.addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            } else registerReceiver(screen, filter);
            if (!Advanced.BUILD) {
                getContentResolver().registerContentObserver(android.provider.Settings.Secure.getUriFor(
                        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, services);
                Editions.invalidate();
            }
            Tools.attach(this);
            IslandHub.attach(renderer);
            getSystemService(DisplayManager.class).registerDisplayListener(display, null);
            Advanced.attach(this);
            if (getSystemService(PowerManager.class).isInteractive()) {
                KeyguardSettle.awaitUnlock(this);
                Advanced.screenOn(this);
            }
            dev.island.events.IslandListener.reconnect(this);
            Recovery.clear(this);
        } else IslandHub.refresh();
        IslandListener.refreshIfConnected();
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
        if (automatic != null) automatic.check();
        if (renderer != null) {
            renderer.refreshConfiguration();
        }
    }

    @Override
    protected void dump(java.io.FileDescriptor fd, java.io.PrintWriter out, String[] args) {
        dev.island.events.LifecycleTrace.dump(out);
        dev.island.events.KeyguardSettle.dump(out);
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
        if (automatic != null) { automatic.close(); automatic = null; }
        if (bound == this) bound = null;
        if (renderer != null) {
            getSystemService(DisplayManager.class).unregisterDisplayListener(display);
            Advanced.detach();
            if (!Advanced.BUILD) getContentResolver().unregisterContentObserver(services);
            unregisterReceiver(screen);
            IslandHub.detach(renderer);
            renderer.close();
            renderer = null;
        }
    }
}
