package dev.island;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * The alarm behind the island's timers, and what happens when one ends.
 *
 * <p>The alarm is set on the monotonic clock, so changing the time or the time zone never moves
 * it. Without the optional exact alarm access, Android may hold it for a few minutes while the
 * phone is in deep sleep; the island then shows the timer as done as soon as it runs. With exact
 * alarm access (Advanced build, turned on by the person, and allowed in Android's settings from
 * Android 12) it also requests a precise wakeup, subject to device policy. Alarms end at a reboot; the island's service
 * starts with the phone and sets them again, and a timer that ended while the phone was off shows
 * as done.
 */
public final class TimerAlarm {
    public static final String VIBRATE = "timer_vibrate";
    public static final String SOUND = "timer_sound";
    public static final String NOTIFY = "timer_notify";

    private static final String CHANNEL = "timer_done";
    private static final int NOTIFICATION = 7301;
    private static final int REQUEST = 7302;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Ringtone ringing;
    private static final Runnable stopSound = TimerAlarm::stopSound;

    private TimerAlarm() {}

    /** Sets the alarm for the monotonic time {@code end}, or removes it when {@code end} is negative. */
    static void schedule(Context context, long end) {
        if (context == null) return;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        PendingIntent fire = PendingIntent.getBroadcast(context, REQUEST, new Intent(context, Fire.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent backup = PendingIntent.getBroadcast(context, REQUEST + 1, new Intent(context, Fire.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.cancel(fire);
        alarms.cancel(backup);
        if (end < 0) return;
        boolean exact = Advanced.exactTimers(context);
        try {
            if (exact) {
                // Revoking exact access can kill the process and discard every exact alarm.
                // An independent inexact request survives. takeFinished consumes each timer once.
                if (Build.VERSION.SDK_INT >= 31)
                    alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, backup);
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, fire);
            }
            else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, fire);
        } catch (SecurityException withdrawn) {
            alarms.cancel(backup);
            // Exact alarm access was taken back between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, fire);
        }
    }

    /** True when the alarm can fire on time in deep sleep. */
    public static boolean exact(Context context) {
        return Advanced.exactTimers(context);
    }

    /** Vibrates, plays a sound and posts a notification, each as the person set it. */
    static void finished(Context context, long length, int count) {
        android.content.SharedPreferences prefs = IslandConfig.prefs(context);
        AudioManager audio = context.getSystemService(AudioManager.class);
        int ringer = audio == null ? AudioManager.RINGER_MODE_NORMAL : audio.getRingerMode();
        if (prefs.getBoolean(VIBRATE, true) && ringer != AudioManager.RINGER_MODE_SILENT) vibrate(context);
        if (prefs.getBoolean(SOUND, false) && ringer == AudioManager.RINGER_MODE_NORMAL) sound(context);
        if (prefs.getBoolean(NOTIFY, true)) notify(context, length, count);
    }

    /** Takes down the notification and stops the sound when the finished timer is dismissed. */
    static void clearDone(Context context) {
        stopSound();
        if (context == null) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTIFICATION);
    }

    /** Three short pulses. VIBRATE needs no prompt. */
    private static void vibrate(Context context) {
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        AudioAttributes alarm = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
        vibrator.vibrate(VibrationEffect.createWaveform(new long[] {0, 160, 110, 160, 110, 220}, -1), alarm);
    }

    /** The phone's own notification sound, once, on the alarm stream, stopped after eight seconds. */
    private static void sound(Context context) {
        stopSound();
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null) return;
        try {
            Ringtone tone = RingtoneManager.getRingtone(context, uri);
            if (tone == null) return;
            tone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (Build.VERSION.SDK_INT >= 28) tone.setLooping(false);
            tone.play();
            ringing = tone;
            main.postDelayed(stopSound, 8_000L);
        } catch (RuntimeException unavailable) {
            ringing = null;
        }
    }

    private static void stopSound() {
        main.removeCallbacks(stopSound);
        if (ringing != null) {
            try {
                ringing.stop();
            } catch (RuntimeException gone) {
                // Already stopped.
            }
            ringing = null;
        }
    }

    private static void notify(Context context, long length, int count) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                context.getString(R.string.timer_channel), NotificationManager.IMPORTANCE_HIGH);
        // Sound and vibration follow Andronymic's own timer settings, so the channel stays quiet.
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(context, 12, new Intent(context, SettingsActivity.class)
                        .putExtra("screen", "ACTIVITIES")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String text = count > 1
                ? context.getResources().getQuantityString(R.plurals.countdowns_done, count, count)
                : context.getString(R.string.countdown_length, Stopwatch.format(length));
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_island)
                .setContentTitle(context.getString(R.string.countdown_done))
                .setContentText(text)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .build();
        try {
            manager.notify(NOTIFICATION, notification);
        } catch (SecurityException denied) {
            // Notifications are off for Andronymic; the island still shows the finished timer.
        }
    }

    /** Fires at a timer's end. Not exported: only Android's alarm service, on Andronymic's behalf, sends it. */
    public static final class Fire extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            Tools.alarmFired(context);
        }
    }
}
