package dev.island;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Android leaves an accessibility service off after its process dies, for example when a task
 * killer stops Island. The notification listener is rebound on its own, so it notices and offers
 * the one-tap way back.
 */
public final class Recovery {
    private static final String CHANNEL = "island-status";
    private static final int ID = 0x1a1a;

    private Recovery() {}

    /** Shows the prompt when Island should be on screen but cannot draw. */
    public static void check(Context context) {
        if (IslandHub.connected()) {
            clear(context);
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                context.getString(R.string.recovery_channel), NotificationManager.IMPORTANCE_DEFAULT));
        boolean enabled = IslandService.isEnabled(context);
        Intent settings = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(context, 0, settings,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_island)
                .setContentTitle(context.getString(R.string.recovery_title))
                .setContentText(context.getString(enabled ? R.string.recovery_restart : R.string.recovery_enable))
                .setStyle(new Notification.BigTextStyle().bigText(
                        context.getString(enabled ? R.string.recovery_restart : R.string.recovery_enable)))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build();
        try {
            manager.notify(ID, notification);
        } catch (SecurityException denied) {
            // Notifications are off for Island; the settings screen still shows the state.
        }
    }

    public static void clear(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(ID);
        }
    }
}
