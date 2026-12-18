package dev.island.fixture;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.widget.TextView;

/** The source app for the smoke test. It lives in the test APK, so opening it crosses a package boundary. */
public final class TimerActivity extends Activity {
    static final String TITLE = "Pasta timer";
    static final String MESSAGE = "This is a test message from the Island test app.";
    private static final int ID = 42;
    private static final int MESSAGE_ID = 43;
    private static final int QUEUED_ID = 44;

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

    static void progress(Context context, boolean pending) {
        // A number can be present even though the posting app explicitly marks it unknown.
        context.getSystemService(NotificationManager.class).notify(ID,
                new Notification.Builder(context, "timer")
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle("Fixture download")
                        .setCategory(Notification.CATEGORY_PROGRESS)
                        .setProgress(100, pending ? 30 : 72, pending)
                        .setOngoing(true).build());
    }

    static void clear(Context context) {
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    /** Test-only local destination. Never sends a message to a real account. */
    public static final class ReplySink extends BroadcastReceiver {
        static volatile String received;
        static volatile String action;
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getAction() != null) {
                action = intent.getAction();
                return;
            }
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            if (results != null) received = String.valueOf(results.getCharSequence("reply"));
        }
    }

    static void controls(Context context, boolean pause) {
        Notification.Builder timer = new Notification.Builder(context, "timer")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Changing controls")
                .setContentText("Time left 02:15 of 10 minutes").setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true);
        if (pause) timer.addAction(button(context, "Pause", 10));
        timer.addAction(button(context, "Cancel", 11));
        context.getSystemService(NotificationManager.class).notify(ID, timer.build());
    }

    private static Notification.Action button(Context context, String name, int id) {
        PendingIntent target = PendingIntent.getBroadcast(context, id,
                new Intent(context, ReplySink.class).setAction(name), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, name, target).build();
    }

    static void call(Context context) {
        context.getSystemService(NotificationManager.class).notify(ID, new Notification.Builder(context, "timer")
                .setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("Fixture call")
                .setCategory(Notification.CATEGORY_CALL).setOngoing(true).build());
    }

    static void journey(Context context, String title, String detail, int percent) {
        context.getSystemService(NotificationManager.class).notify(ID,
                new Notification.Builder(context, "timer")
                        .setSmallIcon(android.R.drawable.ic_menu_compass)
                        .setContentTitle(title).setContentText(detail)
                        .setCategory(Notification.CATEGORY_STATUS)
                        .setProgress(100, percent, false).setOngoing(true).build());
    }

    /** Posts a chat message with a sender picture, like a messaging app. */
    static void message(Context context, String text, boolean headsUp) {
        message(context, text, headsUp, false);
    }

    static void message(Context context, String text, boolean headsUp, boolean ongoing) {
        message(context, text, headsUp, ongoing, MESSAGE_ID);
    }

    static void queueMessage(Context context) {
        message(context, "Second conversation", false, false, QUEUED_ID);
    }

    private static void message(Context context, String text, boolean headsUp, boolean ongoing, int id) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        String channel = headsUp ? "chat" : "chat_smoke";
        manager.createNotificationChannel(new NotificationChannel(channel, "Chat",
                headsUp ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_DEFAULT));
        Bitmap face = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(face);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff5e5ce6);
        canvas.drawCircle(48, 48, 48, paint);
        paint.setColor(0xffffffff);
        paint.setTextSize(44);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("IT", 48, 63, paint);
        Person sender = new Person.Builder().setName("Island test").setIcon(Icon.createWithBitmap(face)).build();
        PendingIntent open = PendingIntent.getActivity(context, 3,
                new Intent(context, TimerActivity.class).putExtra("command", "open"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent receiver = PendingIntent.getBroadcast(context, 8, new Intent(context, ReplySink.class),
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Action reply = new Notification.Action.Builder(null, "Reply", receiver)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .addRemoteInput(new RemoteInput.Builder("reply").build()).build();
        Notification.Builder chat = new Notification.Builder(context, channel).addAction(reply);
        if ("Read test".equals(text)) {
            chat.addAction(new Notification.Action.Builder(null, "Read", button(context, "Read", 12).actionIntent)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build());
        }
        manager.notify(id, chat
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setOngoing(ongoing)
                .setStyle(new Notification.MessagingStyle(new Person.Builder().setName("Me").build())
                        .addMessage(text, System.currentTimeMillis(), sender))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }

    static boolean hasMessage(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (var notification : manager.getActiveNotifications()) {
            if (notification.getId() == MESSAGE_ID) return true;
        }
        return false;
    }

    static void clearMessage(Context context) {
        context.getSystemService(NotificationManager.class).cancel(MESSAGE_ID);
        context.getSystemService(NotificationManager.class).cancel(QUEUED_ID);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String command = getIntent().getStringExtra("command");
        if ("clear".equals(command)) {
            clear(this);
            finish();
            return;
        }
        if ("message".equals(command)) {
            String text = getIntent().getStringExtra("text");
            message(this, text == null ? MESSAGE : text, true);
            finish();
            return;
        }
        if ("clear_message".equals(command)) {
            clearMessage(this);
            finish();
            return;
        }
        TextView text = new TextView(this);
        text.setBackgroundColor(android.graphics.Color.WHITE);
        text.setTextColor(android.graphics.Color.BLACK);
        text.setText("Opened from Island");
        setContentView(text);
    }
}
