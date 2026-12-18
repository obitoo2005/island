package dev.island;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.island.ui.IslandItem;

/**
 * Offline tools that live in the island itself: a stopwatch, a countdown timer and an at-a-glance
 * card. They use no permission and no network, and nothing runs in the background: the stopwatch
 * and the countdown are drawn from their start and end times, so they stay exact while the screen
 * is off or the process is gone. The countdown's end is noticed while the island is running; when
 * the phone sleeps through it, the island shows it as soon as the screen comes back on, which is
 * why settings offer the Clock app's timers for anything that must ring on time.
 */
public final class Tools {
    public static final String STOPWATCH = "tool_stopwatch";
    /** Shows the tools card when the idle pill is tapped. Off by default. */
    public static final String IDLE = "idle_tools";
    public static final String STOPWATCH_ID = "tool:stopwatch";
    public static final String CARD_ID = "tool:card";
    /** The single countdown of 7.2, read once and moved to {@link #COUNTDOWNS}. */
    public static final String COUNTDOWN = "tool_countdown";
    public static final String COUNTDOWNS = "tool_countdowns";
    public static final String COUNTDOWN_ID = "tool:countdown";
    public static final String DONE_ID = "tool:countdown:done";
    /** Lengths offered in settings, in minutes. */
    public static final int[] COUNTDOWN_MINUTES = {1, 3, 5, 10, 15, 25, 30, 45, 60};
    /** How long the finished timer stays in the island unless it is dismissed. */
    static final long DONE_SHOWN = 60_000L;

    private static Context app;
    private static Stopwatch stopwatch;
    private static IslandItem card;
    private static PendingIntent openApp;
    private static Countdowns countdowns;
    private static IslandItem done;
    private static long doneLength;
    private static int doneCount;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable finish = IslandHub::refresh;
    private static final Runnable hideDone = Tools::dismissDone;

    private Tools() {}

    /** Called when the island's service connects, so a running stopwatch shows again. */
    static void attach(Context context) {
        app = context.getApplicationContext();
        // Alarms do not survive a reboot. The service starts with the phone, so set them again here.
        schedule(app);
        countdowns(app);
    }

    /** Items the island shows after live activities, in a fixed order. */
    static List<IslandItem> items(boolean liveShown) {
        Context context = app;
        if (context == null) return Collections.emptyList();
        // The card answers a tap on the empty pill; anything live replaces it.
        if (liveShown) card = null;
        // While it shows, the card is built again so its time, battery and alarm stay current.
        else if (card != null) card = buildCard(context);
        Stopwatch watch = stopwatch(context);
        Countdowns timers = countdowns(context);
        finishDue(context);
        if (!watch.active() && timers.isEmpty() && done == null && card == null) return Collections.emptyList();
        List<IslandItem> list = new ArrayList<>(6);
        if (done != null) list.add(done);
        boolean numbered = timers.entries().size() > 1;
        for (Countdowns.Entry e : timers.entries()) list.add(countdownItem(context, e, numbered));
        if (watch.active()) list.add(stopwatchItem(context, watch));
        if (card != null) list.add(card);
        return list;
    }

    /** True while the at-a-glance card is showing, so the minute tick keeps it current. */
    public static boolean cardShowing() {
        return card != null;
    }

    public static boolean countdownActive(Context context) {
        return !countdowns(context).isEmpty();
    }

    public static boolean countdownRunning(Context context) {
        return countdowns(context).anyRunning();
    }

    /** The running and paused timers, for the settings page. */
    public static List<Countdowns.Entry> timers(Context context) {
        return countdowns(context).entries();
    }

    /** Starts another timer. With three already set, the one closest to its end is replaced. */
    public static void startCountdown(Context context, long length) {
        Context app = context.getApplicationContext();
        dismissDone();
        countdowns(app).start(length, SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(app));
        saveCountdowns(app);
    }

    public static void restartCountdown(Context context, int id) {
        Context app = context.getApplicationContext();
        Countdowns.Entry entry = countdowns(app).find(id);
        if (entry == null) return;
        entry.timer.start(entry.timer.span(), SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(app));
        saveCountdowns(app);
    }

    static void wallClockChanged(Context context) {
        Countdowns set = countdowns(context);
        if (!set.anyRunning()) return;
        long now = SystemClock.elapsedRealtime();
        long wall = System.currentTimeMillis();
        for (Countdowns.Entry entry : set.entries()) entry.timer.rebase(now, wall);
        saveCountdowns(context);
    }

    public static void toggleCountdown(Context context, int id) {
        Context app = context.getApplicationContext();
        Countdowns.Entry e = countdowns(app).find(id);
        if (e == null) return;
        e.timer.toggle(SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(app));
        saveCountdowns(app);
    }

    public static void cancelCountdown(Context context, int id) {
        Context app = context.getApplicationContext();
        countdowns(app).cancel(id);
        saveCountdowns(app);
    }

    /** Pauses or resumes every timer together, as the settings page's single button does. */
    public static void toggleCountdown(Context context) {
        Context app = context.getApplicationContext();
        Countdowns set = countdowns(app);
        boolean pause = set.anyRunning();
        long now = SystemClock.elapsedRealtime();
        for (Countdowns.Entry e : set.entries()) {
            if (pause) e.timer.pause(now);
            else e.timer.resume(now, System.currentTimeMillis(), boot(app));
        }
        saveCountdowns(app);
    }

    public static void cancelCountdown(Context context) {
        Context app = context.getApplicationContext();
        countdowns(app).cancelAll();
        saveCountdowns(app);
    }

    static void dismissDone() {
        main.removeCallbacks(hideDone);
        TimerAlarm.clearDone(app);
        if (done == null) return;
        done = null;
        IslandHub.refresh();
    }

    private static Countdowns countdowns(Context context) {
        if (countdowns == null) {
            SharedPreferences prefs = IslandConfig.prefs(context);
            countdowns = Countdowns.load(prefs.getString(COUNTDOWNS, null), prefs.getString(COUNTDOWN, null),
                    SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot(context));
            if (prefs.contains(COUNTDOWN)) {
                prefs.edit().remove(COUNTDOWN).putString(COUNTDOWNS, countdowns.save()).apply();
            }
            schedule(context);
        }
        return countdowns;
    }

    private static void saveCountdowns(Context context) {
        SharedPreferences.Editor edit = IslandConfig.prefs(context).edit();
        if (!countdowns.isEmpty()) edit.putString(COUNTDOWNS, countdowns.save());
        else edit.remove(COUNTDOWNS);
        edit.apply();
        schedule(context);
        IslandHub.refresh();
    }

    /**
     * Wakes the island at the earliest end. While the process runs a handler does it; an alarm
     * covers sleep and process death, exact when the person allowed exact alarms, else best effort.
     */
    private static void schedule(Context context) {
        main.removeCallbacks(finish);
        long end = countdowns == null ? -1 : countdowns.nextEnd();
        TimerAlarm.schedule(context, end);
        if (end < 0) return;
        long left = Math.max(0L, end - SystemClock.elapsedRealtime());
        main.postAtTime(finish, SystemClock.uptimeMillis() + left + 20L);
    }

    /** Sets the alarm again after exact alarm access changes. */
    public static void rescheduleTimers(Context context) {
        Context appContext = context.getApplicationContext();
        countdowns(appContext);
        schedule(appContext);
    }

    /** Called by the alarm: finishes due timers even when the island's service is not running. */
    static void alarmFired(Context context) {
        Context appContext = context.getApplicationContext();
        if (app == null) app = appContext;
        if (finishDue(appContext)) IslandHub.refresh();
        else schedule(appContext);
    }

    private static boolean finishDue(Context context) {
        List<Countdowns.Entry> finished = countdowns(context).takeFinished(SystemClock.elapsedRealtime());
        if (finished.isEmpty()) return false;
        Countdowns.Entry last = finished.get(finished.size() - 1);
        doneLength = last.timer.span();
        doneCount = finished.size();
        saveCountdowns(context);
        done = doneItem(context);
        main.removeCallbacks(hideDone);
        main.postDelayed(hideDone, DONE_SHOWN);
        TimerAlarm.finished(context, doneLength, doneCount);
        return true;
    }

    private static IslandItem countdownItem(Context context, Countdowns.Entry entry, boolean numbered) {
        Countdown timer = entry.timer;
        long now = SystemClock.elapsedRealtime();
        String id = COUNTDOWN_ID + (entry.id == 0 ? "" : ":" + entry.id);
        int number = entry.id;
        IslandItem.Builder b = new IslandItem.Builder(id, IslandItem.TIMER)
                .title(numbered ? context.getString(R.string.countdown_length, Stopwatch.format(timer.span()))
                        : context.getString(R.string.countdown))
                .packageName(context.getPackageName())
                .open(openApp(context))
                .span(timer.span())
                .action(new IslandItem.Action(context.getString(timer.running() ? R.string.pause : R.string.resume),
                        timer.running() ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null,
                        () -> toggleCountdown(context, number), id + ":toggle"))
                .action(new IslandItem.Action(context.getString(R.string.countdown_cancel), IslandItem.Action.CANCEL,
                        null, () -> cancelCountdown(context, number), id + ":cancel"));
        if (timer.running()) b.clock(now + timer.remaining(now), true);
        else {
            b.subtitle(context.getString(R.string.countdown_paused, Stopwatch.format(timer.remaining(now) + 999L)));
            b.progress(Math.round(100f * timer.fraction(now)), false);
        }
        return b.build();
    }

    private static IslandItem doneItem(Context context) {
        long length = doneLength;
        String subtitle = context.getString(R.string.countdown_length, Stopwatch.format(length));
        if (doneCount > 1) subtitle = context.getResources().getQuantityString(R.plurals.countdowns_done,
                doneCount, doneCount);
        return new IslandItem.Builder(DONE_ID, IslandItem.SYSTEM)
                .title(context.getString(R.string.countdown_done))
                .subtitle(subtitle)
                .packageName(context.getPackageName())
                .accent(0xFFFF9F0A)
                .symbol(IslandItem.SYMBOL_BELL, SystemClock.uptimeMillis())
                .dismiss(Tools::dismissDone)
                .action(new IslandItem.Action(context.getString(R.string.countdown_restart), IslandItem.Action.DEFAULT,
                        null, () -> startCountdown(context, length), DONE_ID + ":restart"))
                .action(new IslandItem.Action(context.getString(R.string.countdown_dismiss), IslandItem.Action.CANCEL,
                        null, Tools::dismissDone, DONE_ID + ":dismiss"))
                .build();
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
        List<String> details = new ArrayList<>(3);
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        int level = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (level >= 0 && level <= 100) {
            details.add(context.getString(battery.isCharging() ? R.string.tools_charging : R.string.tools_battery, level));
        }
        // Weather comes first when the Advanced build has it on and a recent reading.
        String weather = Advanced.weather(context);
        if (weather != null) details.add(0, weather);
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
        if (weather != null) {
            int icon = IslandConfig.prefs(context).getInt("weather_symbol", IslandItem.SYMBOL_CLOUD);
            b.symbol(icon).accent(icon == IslandItem.SYMBOL_SUN ? 0xffffd560 : 0xff8bcdff);
        }
        Stopwatch watch = stopwatch(context);
        b.action(new IslandItem.Action(context.getString(watch.running() ? R.string.pause_stopwatch
                : watch.active() ? R.string.resume_stopwatch : R.string.start_stopwatch),
                IslandItem.Action.DEFAULT, null, () -> {
                    // The card gives way to the stopwatch itself.
                    card = null;
                    toggleStopwatch(context);
                }, CARD_ID + ":stopwatch"));
        if (IslandConfig.prefs(context).getBoolean("live_tools",false))
            b.action(new IslandItem.Action("Controls",IslandItem.Action.DEFAULT,null,
                    () -> dev.island.events.LivePanel.open(context,dev.island.events.LivePanel.TOOLS),CARD_ID+":panel"));
        if (IslandConfig.prefs(context).getBoolean("live_battery",false))
            b.action(new IslandItem.Action("Battery",IslandItem.Action.DEFAULT,null,
                    () -> dev.island.events.LivePanel.open(context,dev.island.events.LivePanel.BATTERY),CARD_ID+":battery"));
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
