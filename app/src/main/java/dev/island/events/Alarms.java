package dev.island.events;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Handler;
import android.text.format.DateFormat;

import java.util.Date;

import dev.island.R;
import dev.island.ui.IslandItem;
import dev.island.ui.Symbol;
import dev.island.ui.Symbols;

/**
 * The next alarm. Twelve hours before it rings, the island shows a moon and the wake-up time;
 * when an alarm is set, a short banner says how much sleep that leaves.
 */
final class Alarms {
    static final long WINDOW = 12L * 3_600_000L;
    private static final long BANNER = 2_500L;
    private static final int MOON_BLUE = 0xff8e8cfa;

    private final Context context;
    private final AlarmManager alarms;
    private final Handler handler;
    private final Runnable changed;
    private final Runnable clearBanner = this::clearBanner;
    private AlarmManager.AlarmClockInfo next;
    private IslandItem banner;
    private boolean known;

    Alarms(Context context, Handler handler, Runnable changed) {
        this.context = context;
        this.alarms = context.getSystemService(AlarmManager.class);
        this.handler = handler;
        this.changed = changed;
    }

    /** Reads the next alarm. Shows the banner only when it moved to a new time. */
    void refresh(boolean announce) {
        AlarmManager.AlarmClockInfo info;
        try {
            info = alarms == null ? null : alarms.getNextAlarmClock();
        } catch (RuntimeException unavailable) {
            info = null;
        }
        long before = next == null ? -1L : next.getTriggerTime();
        next = info;
        long after = info == null ? -1L : info.getTriggerTime();
        handler.removeCallbacks(changed);
        if (after > 0) {
            long untilWindow = after - WINDOW - System.currentTimeMillis();
            if (untilWindow > 0) handler.postDelayed(changed, untilWindow + 500L);
        }
        if (announce && known && after > System.currentTimeMillis() && after != before) {
            banner = new IslandItem.Builder("alarm-set:" + after, IslandItem.NOTICE)
                    .title(context.getString(R.string.alarm_wake, time(after)))
                    .subtitle(sleep(after - System.currentTimeMillis()))
                    .glyph(new Symbol(Symbols.MOON))
                    .accent(MOON_BLUE)
                    .open(info.getShowIntent())
                    .build();
            handler.removeCallbacks(clearBanner);
            handler.postDelayed(clearBanner, BANNER);
        }
        known = true;
    }

    void stop() {
        handler.removeCallbacks(clearBanner);
        handler.removeCallbacks(changed);
        banner = null;
        known = false;
    }

    IslandItem banner() {
        return banner;
    }

    /** The upcoming alarm while it is less than twelve hours away, or null. */
    IslandItem upcoming() {
        if (next == null) return null;
        long at = next.getTriggerTime();
        long left = at - System.currentTimeMillis();
        if (left <= 0 || left > WINDOW) return null;
        return new IslandItem.Builder("alarm:" + at, IslandItem.ACTIVITY)
                .title(time(at))
                .subtitle(context.getString(R.string.alarm_sleep, sleep(left)))
                .glyph(new Symbol(Symbols.MOON))
                .accent(MOON_BLUE)
                .open(next.getShowIntent())
                .build();
    }

    /** "Alarm 7:30" for the dashboard when it rings within a day, or an empty string. */
    String summary() {
        if (next == null) return "";
        long left = next.getTriggerTime() - System.currentTimeMillis();
        if (left <= 0 || left >= 24L * 3_600_000L) return "";
        return context.getString(R.string.dash_alarm, time(next.getTriggerTime()));
    }

    private void clearBanner() {
        handler.removeCallbacks(clearBanner);
        if (banner == null) return;
        banner = null;
        changed.run();
    }

    private String time(long at) {
        return DateFormat.getTimeFormat(context).format(new Date(at));
    }

    static String sleep(long ms) {
        long minutes = Math.max(0L, ms / 60_000L);
        long hours = minutes / 60L;
        minutes %= 60L;
        if (hours == 0) return minutes + " min";
        return minutes == 0 ? hours + " h" : hours + " h " + minutes + " min";
    }
}
