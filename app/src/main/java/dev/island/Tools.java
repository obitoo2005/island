package dev.island;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.island.ui.IslandItem;

/**
 * Offline tools that live in the island itself: a stopwatch and an at-a-glance card. They use
 * no permission and no network, and nothing runs in the background: the stopwatch is drawn from
 * its start time, so it stays exact while the screen is off or the process is gone.
 */
public final class Tools {
    public static final String STOPWATCH = "tool_stopwatch";
    /** Shows the tools card when the idle pill is tapped. Off by default. */
    public static final String IDLE = "idle_tools";
    public static final String STOPWATCH_ID = "tool:stopwatch";
    public static final String CARD_ID = "tool:card";

    private static Context app;
    private static Stopwatch stopwatch;
    private static IslandItem card;
    private static PendingIntent openApp;

    private Tools() {}

    /** Called when the island's service connects, so a running stopwatch shows again. */
    static void attach(Context context) {
        app = context.getApplicationContext();
    }

    /** Items the island shows after live activities, in a fixed order. */
    static List<IslandItem> items(boolean liveShown) {
        Context context = app;
        if (context == null) return Collections.emptyList();
        // The card answers a tap on the empty pill; anything live replaces it.
        if (liveShown) card = null;
        Stopwatch watch = stopwatch(context);
        if (!watch.active() && card == null) return Collections.emptyList();
        List<IslandItem> list = new ArrayList<>(2);
        if (watch.active()) list.add(stopwatchItem(context, watch));
        if (card != null) list.add(card);
        return list;
    }

    public static boolean stopwatchActive(Context context) {
        return stopwatch(context).active();
    }

    public static boolean stopwatchRunning(Context context) {
        return stopwatch(context).running();
    }

    public static void toggleStopwatch(Context context) {
        Context app = context.getApplicationContext();
        stopwatch(app).toggle(SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(app));
        save(app);
    }

    public static void resetStopwatch(Context context) {
        Context app = context.getApplicationContext();
        stopwatch(app).reset();
        save(app);
    }

    /** Shows the tools card; the renderer expands it and hides it again on collapse. */
    public static void showCard(Context context) {
        Context app = context.getApplicationContext();
        card = buildCard(app);
        IslandHub.refresh();
    }

    public static void hideCard() {
        if (card == null) return;
        card = null;
        IslandHub.refresh();
    }

    private static Stopwatch stopwatch(Context context) {
        if (stopwatch == null) {
            stopwatch = Stopwatch.load(IslandConfig.prefs(context).getString(STOPWATCH, null),
                    SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(context));
        }
        return stopwatch;
    }

    private static void save(Context context) {
        SharedPreferences.Editor edit = IslandConfig.prefs(context).edit();
        if (stopwatch.active()) edit.putString(STOPWATCH, stopwatch.save());
        else edit.remove(STOPWATCH);
        edit.apply();
        IslandHub.refresh();
    }

    private static int boot(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    private static PendingIntent openApp(Context context) {
        if (openApp == null) {
            openApp = PendingIntent.getActivity(context, 11, new Intent(context, SettingsActivity.class)
                            .putExtra("screen", "ACTIVITIES")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        }
        return openApp;
    }

    private static IslandItem stopwatchItem(Context context, Stopwatch watch) {
        long now = SystemClock.elapsedRealtime();
        IslandItem.Builder b = new IslandItem.Builder(STOPWATCH_ID, IslandItem.TIMER)
                .title(context.getString(R.string.stopwatch))
                .packageName(context.getPackageName())
                .open(openApp(context))
                .action(new IslandItem.Action(context.getString(watch.running() ? R.string.pause : R.string.resume),
                        watch.running() ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null,
                        () -> toggleStopwatch(context), STOPWATCH_ID + ":toggle"))
                .action(new IslandItem.Action(context.getString(R.string.reset), IslandItem.Action.CANCEL, null,
                        () -> resetStopwatch(context), STOPWATCH_ID + ":reset"));
        if (watch.running()) b.clock(watch.base(now), false);
        else b.subtitle(context.getString(R.string.stopwatch_paused, Stopwatch.format(watch.elapsed(now))));
        return b.build();
    }

    private static IslandItem buildCard(Context context) {
        java.util.Date date = new java.util.Date();
        String day = DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEMMMd"),
                date).toString();
        String time = DateFormat.getTimeFormat(context).format(date);
        List<String> details = new ArrayList<>(2);
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        int level = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (level >= 0 && level <= 100) {
            details.add(context.getString(battery.isCharging() ? R.string.tools_charging : R.string.tools_battery, level));
        }
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo next = alarms == null ? null : alarms.getNextAlarmClock();
        if (next != null) {
            details.add(context.getString(R.string.tools_alarm,
                    DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),
                            DateFormat.is24HourFormat(context) ? "EEEHHmm" : "EEEhmma"), next.getTriggerTime())));
        }
        IslandItem.Builder b = new IslandItem.Builder(CARD_ID, IslandItem.ACTIVITY)
                .title(time + " · " + day)
                .subtitle(String.join(" · ", details))
                .packageName(context.getPackageName())
                .open(openApp(context))
                .dismiss(Tools::hideCard);
        Stopwatch watch = stopwatch(context);
        b.action(new IslandItem.Action(context.getString(watch.running() ? R.string.pause_stopwatch
                : watch.active() ? R.string.resume_stopwatch : R.string.start_stopwatch),
                IslandItem.Action.DEFAULT, null, () -> {
                    // The card gives way to the stopwatch itself.
                    card = null;
                    toggleStopwatch(context);
                }, CARD_ID + ":stopwatch"));
        PendingIntent timers = clockApp(context, AlarmClock.ACTION_SHOW_TIMERS, 12);
        if (timers != null) b.action(new IslandItem.Action(context.getString(R.string.tools_timers),
                IslandItem.Action.DEFAULT, timers, null));
        PendingIntent alarmApp = next != null && next.getShowIntent() != null ? next.getShowIntent()
                : clockApp(context, AlarmClock.ACTION_SHOW_ALARMS, 13);
        if (alarmApp != null) b.action(new IslandItem.Action(context.getString(R.string.tools_alarms),
                IslandItem.Action.DEFAULT, alarmApp, null));
        return b.build();
    }

    /** A clock app's screen, or null when no app on the phone offers it. */
    private static PendingIntent clockApp(Context context, String action, int request) {
        Intent intent = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(context.getPackageManager()) == null) return null;
        return PendingIntent.getActivity(context, request, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
