package dev.island;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Up to {@link #MAX} countdowns at once, each with a stable number for its island card. Stored as
 * one string, so it survives process death and, through each countdown's wall-clock end, a reboot.
 * Pure Java, so the regression tests run without Android.
 */
public final class Countdowns {
    public static final int MAX = 3;

    /** One countdown and the number that names it while it lives. */
    public static final class Entry {
        public final int id;
        public final Countdown timer;

        Entry(int id, Countdown timer) {
            this.id = id;
            this.timer = timer;
        }
    }

    private final List<Entry> entries = new ArrayList<>(MAX);
    private int next = 1;

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public boolean full() {
        return entries.size() >= MAX;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public boolean anyRunning() {
        for (Entry e : entries) if (e.timer.running()) return true;
        return false;
    }

    public Entry find(int id) {
        for (Entry e : entries) if (e.id == id) return e;
        return null;
    }

    /**
     * Starts a new countdown. When all slots are taken, the one closest to its end is replaced, so a
     * new timer is never silently refused. Returns its id.
     */
    public int start(long length, long now, long wall, int boot) {
        if (full()) {
            Entry soonest = entries.get(0);
            for (Entry e : entries) if (e.timer.remaining(now) < soonest.timer.remaining(now)) soonest = e;
            entries.remove(soonest);
        }
        Countdown c = new Countdown();
        c.start(length, now, wall, boot);
        int id;
        do {
            id = next;
            next = next == 9_999 ? 1 : next + 1;
        } while (find(id) != null);
        entries.add(new Entry(id, c));
        return id;
    }

    public void cancel(int id) {
        Entry e = find(id);
        if (e != null) entries.remove(e);
    }

    public void cancelAll() {
        entries.clear();
    }

    /** Removes and returns every countdown that has reached zero. */
    public List<Entry> takeFinished(long now) {
        List<Entry> done = new ArrayList<>(1);
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.timer.finished(now)) {
                done.add(0, e);
                entries.remove(i);
            }
        }
        return done;
    }

    /** Monotonic time of the earliest running end, or -1 when nothing runs. */
    public long nextEnd() {
        long end = -1;
        for (Entry e : entries) {
            if (!e.timer.running()) continue;
            if (end < 0 || e.timer.end() < end) end = e.timer.end();
        }
        return end;
    }

    /** Stored form: the next id, then each entry as id:countdown, separated by semicolons. */
    public String save() {
        StringBuilder out = new StringBuilder().append(next);
        for (Entry e : entries) out.append(';').append(e.id).append(':').append(e.timer.save());
        return out.toString();
    }

    /** Reads a stored set, skipping unreadable entries. A single older countdown is taken over. */
    public static Countdowns load(String value, String legacy, long now, long wall, int boot) {
        Countdowns set = new Countdowns();
        if (value != null && !value.isEmpty()) {
            String[] parts = value.split(";", -1);
            try {
                set.next = Math.max(1, Math.min(9_999, Integer.parseInt(parts[0])));
            } catch (NumberFormatException e) {
                set.next = 1;
            }
            for (int i = 1; i < parts.length && set.entries.size() < MAX; i++) {
                int colon = parts[i].indexOf(':');
                if (colon <= 0) continue;
                int id;
                try {
                    id = Integer.parseInt(parts[i].substring(0, colon));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (id <= 0 || id > 9_999 || set.find(id) != null) continue;
                Countdown c = Countdown.load(parts[i].substring(colon + 1), now, wall, boot);
                if (!c.active()) continue;
                set.entries.add(new Entry(id, c));
                if (id >= set.next && id < 9_999) set.next = id + 1;
            }
        } else if (legacy != null) {
            Countdown c = Countdown.load(legacy, now, wall, boot);
            if (c.active()) set.entries.add(new Entry(set.next++, c));
        }
        return set;
    }
}
