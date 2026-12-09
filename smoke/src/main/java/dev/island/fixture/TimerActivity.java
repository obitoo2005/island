package dev.island.fixture;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** The source app for the smoke test. It lives in the test APK, so opening it crosses a package boundary. */
public final class TimerActivity extends Activity {
    static final String TITLE = "Pasta timer";
    private static final int ID = 42;

    /** Posts an ongoing seven-minute countdown that the island should pick up. */
    static void post(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("timer", "Timer",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(context, 1,
                new Intent(context, TimerActivity.class).putExtra("command", "open"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent cancel = PendingIntent.getActivity(context, 2,
                new Intent(context, TimerActivity.class).putExtra("command", "clear")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(ID, new Notification.Builder(context, "timer")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(TITLE)
                .setContentText("Seven minutes")
                .setWhen(System.currentTimeMillis() + 7 * 60_000L)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Cancel", cancel).build())
                .build());
    }

    static void clear(Context context) {
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if ("clear".equals(getIntent().getStringExtra("command"))) {
            clear(this);
            finish();
            return;
        }
        TextView text = new TextView(this);
        text.setText("Opened from Island");
        setContentView(text);
    }
}
