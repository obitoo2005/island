package dev.island;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.service.notification.NotificationListenerService;

import dev.island.events.IslandListener;

/** Requests NotificationListenerService rebind after device reboot when Island is enabled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("enabled", false)) {
            return;
        }
        try {
            NotificationListenerService.requestRebind(new ComponentName(context, IslandListener.class));
        } catch (RuntimeException ignored) {
            // Notification access not yet granted.
        }
        if (!IslandHub.connected() && IslandService.isEnabled(context)) {
            Recovery.check(context);
        }
    }
}
