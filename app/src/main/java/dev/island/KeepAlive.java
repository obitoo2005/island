package dev.island;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * An optional quiet notification that keeps Island's process in the foreground, for phones whose
 * battery savers close apps in the background and take the island with them.
 */
public final class KeepAlive extends Service {
    private static final String CHANNEL = "keep_alive";

    public static void start(Context context) {
        try {
            context.startForegroundService(new Intent(context, KeepAlive.class));
        } catch (RuntimeException notAllowed) {
            // Android refuses foreground starts from the background on some versions; the next
            // time Island's screen opens it tries again.
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, KeepAlive.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.keep_alive_channel),
                NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_island)
                .setContentTitle(getString(R.string.keep_alive_title))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, notification);
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
