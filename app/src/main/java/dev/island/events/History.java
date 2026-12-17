package dev.island.events;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The most recent notifications Island saw, newest first, kept in memory only. Nothing is written
 * to storage, so the list empties when the phone restarts or Island is stopped.
 */
public final class History {
    private static final int SIZE = 50;
    private static final ArrayDeque<Entry> ENTRIES = new ArrayDeque<>(SIZE);

    public static final class Entry {
        public final long time;
        public final String app;
        public final String title;
        public final String text;

        Entry(long time, String app, String title, String text) {
            this.time = time;
            this.app = app;
            this.title = title;
            this.text = text;
        }
    }

    private History() {}

    static synchronized void add(long time, String app, String title, String text) {
        Entry newest = ENTRIES.peekFirst();
        if (newest != null && newest.app.equals(app) && newest.title.equals(title) && newest.text.equals(text)) {
            return;
        }
        if (ENTRIES.size() == SIZE) {
            ENTRIES.removeLast();
        }
        ENTRIES.addFirst(new Entry(time, app, title, text));
    }

    public static synchronized List<Entry> entries() {
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized void clear() {
        ENTRIES.clear();
    }
}
