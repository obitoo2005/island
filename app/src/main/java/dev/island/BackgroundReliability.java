package dev.island;

import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import dev.island.events.IslandListener;

/** Silk settings page. Read system state on resume and explicit refresh only. */
final class BackgroundReliability {
    private final SettingsActivity screen;
    private final TextView battery, connections;

    BackgroundReliability(SettingsActivity screen) {
        this.screen = screen;
        battery = status();
        screen.note("Exemption is optional and can increase battery use. If updates stop while asleep, "
                + "choose All apps in Battery optimization, select this edition of Andronymic and choose Don’t optimize.");
        button("Battery optimization", new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        button("App info · Battery", new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", screen.getPackageName(), null)));
        screen.note("In App info, open Battery or App battery usage. Allow background use if restricted.");
        screen.section("Connections");
        connections = status();
        screen.card.addView(screen.action("Retry and refresh", () -> {
            IslandListener.retryConnections(screen);
            IslandHub.refresh();
            refresh();
        }));
        screen.note("After a restart, unlock once and check that the island is enabled. "
                + "If a service stays disconnected, turn its access off and back on, then return here.");
        button("Accessibility", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        button("Notification access", new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        if (Advanced.BUILD) screen.note("If Shizuku stopped, start it again and check access under Privacy. "
                + "The padlock still works without it.");
        screen.section("On this phone");
        screen.note(guidance(Build.MANUFACTURER + " " + Build.BRAND));
        screen.note("Menu names vary. Search Settings for automatic startup or background activity "
                + "and allow Andronymic where available. Try turning Battery Saver off briefly to check for delays.");
    }

    private TextView status() {
        TextView text = screen.text("", 16, Silk.INK, true);
        screen.card.addView(text);
        return text;
    }

    private void button(String title, Intent intent) {
        screen.card.addView(screen.action(title, () -> {
            try {
                screen.startActivity(intent);
            } catch (RuntimeException unavailable) {
                Toast.makeText(screen, R.string.settings_unavailable, Toast.LENGTH_LONG).show();
            }
        }));
    }

    void refresh() {
        PowerManager power = screen.getSystemService(PowerManager.class);
        boolean exempt = power.isIgnoringBatteryOptimizations(screen.getPackageName());
        boolean restricted = screen.getSystemService(ActivityManager.class).isBackgroundRestricted();
        battery.setText((exempt ? "Battery optimization off · exempt" : "Battery optimization on")
                + (restricted ? "\nBackground activity restricted" : "\nNo Android background restriction detected")
                + (power.isPowerSaveMode() ? "\nBattery Saver on · updates may be delayed" : "\nBattery Saver off"));
        boolean granted = screen.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                new ComponentName(screen, IslandListener.class));
        String report = "Accessibility · " + state(IslandService.isEnabled(screen), IslandHub.connected())
                + "\nNotification listener · " + state(granted, IslandListener.connected());
        if (Advanced.BUILD) report += "\nShizuku · " + screen.getString(Advanced.connectionStatus(screen));
        connections.setText(report);
    }

    private static String state(boolean granted, boolean connected) {
        return !granted ? "Access off" : connected ? "Connected" : "Access on, disconnected";
    }

    static String guidance(String device) {
        String name = device.toLowerCase(java.util.Locale.ROOT);
        if (name.contains("samsung")) return "One UI · Under Battery, open Background usage limits. "
                + "Remove Andronymic from Sleeping and Deep sleeping apps. Add it to Never sleeping apps if available.";
        if (name.contains("xiaomi") || name.contains("redmi") || name.contains("poco"))
            return "HyperOS and MIUI · Under Apps, check Permissions for Background autostart. "
                    + "In App battery saver, choose No restrictions for Andronymic.";
        if (name.contains("oppo") || name.contains("realme") || name.contains("oneplus"))
            return "ColorOS, Realme UI and OxygenOS · In App battery management, allow background activity. "
                    + "Check Apps for Auto launch and enable Andronymic.";
        if (name.contains("vivo") || name.contains("iqoo"))
            return "Funtouch OS · Check Background power consumption management under Battery. "
                    + "Allow Andronymic and check Autostart in iManager.";
        if (name.contains("huawei") || name.contains("honor"))
            return "EMUI · Under Battery, open App launch. Manage Andronymic manually and allow "
                    + "auto-launch, secondary launch and running in the background.";
        return "Under Battery, check whether Andronymic is restricted or listed among sleeping apps. "
                + "Allow background use if updates stop.";
    }
}
