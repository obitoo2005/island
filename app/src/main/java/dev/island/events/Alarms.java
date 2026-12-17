package dev.island.events;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Handler;
import android.text.format.DateFormat;

import java.util.Date;

import dev.island.ui.Glyphs;
import dev.island.ui.IslandItem;

/**
 * The next alarm. Twelve hours before it rings, the island shows a moon and the wake-up time;
 * when an alarm is set, a short banner says how much sleep that leaves.
 */
final class Alarms {
    static final long WINDOW = 12L * 3_600_000L;
    private static final long BANNER = 4_000L;
    private static final int MOON_BLUE = 0xff8e8cfa;

    private final Context context;
    private final AlarmManager alarms;
    private final Handler handler;
    private final Runnable changed;
    private final Runnable clearBanner = this::clearBanner;
    private final Runnable enterWindow;
    private AlarmManager.AlarmClockInfo next;
    private IslandItem banner;
    private boolean known;

    Alarms(Context context, Handler handler, Runnable changed) {
        this.context = context;
        this.alarms = context.getSystemService(AlarmManager.class);
        this.handler = handler;
        this.changed = changed;
        this.enterWindow = changed;
    }

    /** Reads the next alarm. Shows the banner only when it moved to a new time. */
    void refresh(boolean announce) {
        AlarmManager.AlarmClockInfo info = alarms == null ? null : alarms.getNextAlarmClock();
        long before = next == null ? -1L : next.getTriggerTime();
        next = info;
        long after = info == null ? -1L : info.getTriggerTime();
        handler.removeCallbacks(enterWindow);
        if (after > 0) {
            long untilWindow = after - WINDOW - System.currentTimeMillis();
            if (untilWindow > 0) handler.postDelayed(enterWindow, untilWindow + 500L);
        }
        if (announce && known && after > System.currentTimeMillis() && after != before) {
            banner = new IslandItem.Builder("alarm-set:" + after, IslandItem.ALARM)
                    .title("Wake up " + time(after))
                    .subtitle(sleep(after - System.currentTimeMillis()))
                    .symbol(Glyphs.MOON)
                    .accent(MOON_BLUE)
                    .wide(true)
                    .open(info.getShowIntent())
                    .build();
            handler.removeCallbacks(clearBanner);
            handler.postDelayed(clearBanner, BANNER);
        }
        known = true;
    }

    void stop() {
        handler.removeCallbacks(clearBanner);
        handler.removeCallbacks(enterWindow);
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
        return new IslandItem.Builder("alarm:" + at, IslandItem.ALARM)
                .title(time(at))
                .subtitle(sleep(left))
                .symbol(Glyphs.MOON)
                .accent(MOON_BLUE)
                // The dial measures from now to the alarm in wall-clock time.
                .total(at)
                .open(next.getShowIntent())
                .build();
    }

    /** "Alarm 7:30" for the dashboard, or an empty string. */
    String summary() {
        if (next == null) return "";
        long left = next.getTriggerTime() - System.currentTimeMillis();
        if (left <= 0) return "";
        return left < 24L * 3_600_000L ? "Alarm " + time(next.getTriggerTime()) : "";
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
