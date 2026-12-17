package dev.island.ui;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.LongConsumer;

/** An immutable snapshot of one live activity. Reuse the id when the same activity updates. */
public final class IslandItem {
    public static final String MEDIA = "media";
    public static final String TIMER = "timer";
    public static final String CALL = "call";
    public static final String NAVIGATION = "navigation";
    public static final String PROGRESS = "progress";
    public static final String CHARGING = "charging";
    public static final String HEADPHONES = "headphones";
    public static final String RINGER = "ringer";
    public static final String ACTIVITY = "activity";
    /** A new message, shown as a banner with reply buttons. */
    public static final String MESSAGE = "message";
    public static final String TORCH = "torch";
    /** The next alarm, and the banner shown when one is set. */
    public static final String ALARM = "alarm";
    /** Screen, voice or camera recording. */
    public static final String RECORDING = "recording";
    /** A short system notice such as Wi-Fi, airplane mode or Do Not Disturb. */
    public static final String EVENT = "event";
    /** The clock, battery and shortcuts shown when the idle island is opened. */
    public static final String DASHBOARD = "dashboard";

    /** Marks an item without a running clock. */
    public static final long NO_CLOCK = Long.MIN_VALUE;

    public final String id;
    public final String kind;
    public final String title;
    public final String subtitle;
    public final String packageName;
    /** Full-color app icon, used in expanded layouts. */
    public final Drawable icon;
    /** Monochrome symbol, such as a notification's small icon. Tinted with the accent. */
    public final Drawable glyph;
    public final Bitmap artwork;
    /** Zero means the default accent for the kind. */
    public final int accent;
    public final PendingIntent openIntent;
    public final Runnable openAction;
    public final List<Action> actions;
    /** In {@link android.os.SystemClock#elapsedRealtime()} time. */
    public final long clockBase;
    public final boolean countDown;
    /** 0 to 100, or -1 without determinate progress. */
    public final int progress;
    public final boolean indeterminate;
    public final boolean playing;
    public final long duration;
    public final long position;
    public final long positionTime;
    public final float speed;
    public final Action previous;
    public final Action toggle;
    public final Action next;
    /** Battery percentage, ringer mode, torch strength, or -1. */
    public final int level;
    /** Highest torch strength, or the full length of a countdown in milliseconds; 0 if unknown. */
    public final long total;
    /** A person's picture, drawn in a circle. */
    public final Drawable avatar;
    /** One of the island's own symbols, used when the item has no glyph or icon. 0 for none. */
    public final int symbol;
    /** Shown expanded as soon as it arrives, without covering the rest of the screen. */
    public final boolean banner;
    /** Uses the wide capsule, for short notices with a label on each side. */
    public final boolean wide;
    /** Media: a button the player adds, such as Like or Save, drawn left of the controls. */
    public final Action extra;
    /** Media: picks the speaker or headphones that play. */
    public final Action output;
    /** Media: moves playback to a position in milliseconds. Null when the player can't seek. */
    public final LongConsumer seek;
    /** Removes the activity at the user's request, for example a swiped-away message. */
    public final Runnable dismiss;
    /** Media: time-synced lyrics for the track, or null. */
    public final LyricLines lyrics;
    /** A short extra fact, such as the weather on the dashboard. Empty when there is none. */
    public final String note;
    /** One of the island's own symbols drawn before {@link #note}; 0 for none. */
    public final int noteSymbol;
    /** Apps pinned to the dashboard, each opened by its action. */
    public final List<Action> shortcuts;

    private IslandItem(Builder b) {
        id = b.id;
        kind = b.kind;
        title = b.title == null ? "" : b.title;
        subtitle = b.subtitle == null ? "" : b.subtitle;
        packageName = b.packageName;
        icon = b.icon;
        glyph = b.glyph;
        artwork = b.artwork;
        accent = b.accent;
        openIntent = b.openIntent;
        openAction = b.openAction;
        actions = b.actions.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(b.actions));
        clockBase = b.clockBase;
        countDown = b.countDown;
        progress = b.progress;
        indeterminate = b.indeterminate;
        playing = b.playing;
        duration = b.duration;
        position = b.position;
        positionTime = b.positionTime;
        speed = b.speed;
        previous = b.previous;
        toggle = b.toggle;
        next = b.next;
        level = b.level;
        total = b.total;
        avatar = b.avatar;
        symbol = b.symbol;
        banner = b.banner;
        wide = b.wide;
        extra = b.extra;
        output = b.output;
        seek = b.seek;
        dismiss = b.dismiss;
        lyrics = b.lyrics;
        note = b.note == null ? "" : b.note;
        noteSymbol = b.noteSymbol;
        shortcuts = b.shortcuts.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(b.shortcuts));
    }

    public boolean hasClock() {
        return clockBase != NO_CLOCK;
    }

    public boolean canOpen() {
        return openIntent != null || openAction != null;
    }

    public Action action(int role) {
        for (Action action : actions) {
            if (action.role == role) {
                return action;
            }
        }
        return null;
    }

    static boolean same(IslandItem first, IslandItem second) {
        return first == second || first != null && second != null && first.id.equals(second.id);
    }

    public static final class Action {
        public static final int DEFAULT = 0;
        public static final int CANCEL = 1;
        public static final int PAUSE = 2;
        public static final int RESUME = 3;
        public static final int END_CALL = 4;
        public static final int ANSWER = 5;
        public static final int REPLY = 6;
        public static final int MARK_READ = 7;
        public static final int TORCH = 8;
        public static final int BRIGHTER = 9;
        public static final int DIMMER = 10;

        public final String label;
        public final int role;
        public final PendingIntent intent;
        public final Runnable run;
        /** The app's own picture for the button, such as a player's heart. May be null. */
        public final Drawable icon;

        public Action(String label, int role, PendingIntent intent, Runnable run) {
            this(label, role, intent, run, null);
        }

        public Action(String label, int role, PendingIntent intent, Runnable run, Drawable icon) {
            this.label = label == null ? "" : label;
            this.role = role;
            this.intent = intent;
            this.run = run;
            this.icon = icon;
        }
    }

    public static final class Builder {
        private final String id;
        private final String kind;
        private String title;
        private String subtitle;
        private String packageName;
        private Drawable icon;
        private Drawable glyph;
        private Bitmap artwork;
        private int accent;
        private PendingIntent openIntent;
        private Runnable openAction;
        private final List<Action> actions = new ArrayList<>(3);
        private long clockBase = NO_CLOCK;
        private boolean countDown;
        private int progress = -1;
        private boolean indeterminate;
        private boolean playing;
        private long duration;
        private long position;
        private long positionTime;
        private float speed = 1f;
        private Action previous;
        private Action toggle;
        private Action next;
        private int level = -1;
        private long total;
        private Drawable avatar;
        private int symbol;
        private boolean banner;
        private boolean wide;
        private Action extra;
        private Action output;
        private LongConsumer seek;
        private Runnable dismiss;
        private LyricLines lyrics;
        private String note;
        private int noteSymbol;
        private final List<Action> shortcuts = new ArrayList<>(4);

        public Builder(String id, String kind) {
            this.id = id;
            this.kind = kind;
        }

        /** Starts from an existing item, keeping its id, so the island updates it in place. */
        public Builder(IslandItem item) {
            id = item.id;
            kind = item.kind;
            title = item.title;
            subtitle = item.subtitle;
            packageName = item.packageName;
            icon = item.icon;
            glyph = item.glyph;
            artwork = item.artwork;
            accent = item.accent;
            openIntent = item.openIntent;
            openAction = item.openAction;
            actions.addAll(item.actions);
            clockBase = item.clockBase;
            countDown = item.countDown;
            progress = item.progress;
            indeterminate = item.indeterminate;
            playing = item.playing;
            duration = item.duration;
            position = item.position;
            positionTime = item.positionTime;
            speed = item.speed;
            previous = item.previous;
            toggle = item.toggle;
            next = item.next;
            level = item.level;
            total = item.total;
            avatar = item.avatar;
            symbol = item.symbol;
            banner = item.banner;
            wide = item.wide;
            extra = item.extra;
            output = item.output;
            seek = item.seek;
            dismiss = item.dismiss;
            lyrics = item.lyrics;
            note = item.note;
            noteSymbol = item.noteSymbol;
            shortcuts.addAll(item.shortcuts);
        }

        public Builder title(String value) { title = value; return this; }
        public Builder subtitle(String value) { subtitle = value; return this; }
        public Builder packageName(String value) { packageName = value; return this; }
        public Builder icon(Drawable value) { icon = value; return this; }
        public Builder glyph(Drawable value) { glyph = value; return this; }
        public Builder artwork(Bitmap value) { artwork = value; return this; }
        public Builder accent(int value) { accent = value; return this; }
        public Builder open(PendingIntent value) { openIntent = value; return this; }
        public Builder open(Runnable value) { openAction = value; return this; }
        public Builder level(int value) { level = value; return this; }
        public Builder total(long value) { total = value; return this; }
        public Builder avatar(Drawable value) { avatar = value; return this; }
        public Builder symbol(int value) { symbol = value; return this; }
        public Builder banner(boolean value) { banner = value; return this; }
        public Builder wide(boolean value) { wide = value; return this; }
        public Builder seek(LongConsumer value) { seek = value; return this; }
        public Builder dismiss(Runnable value) { dismiss = value; return this; }
        public Builder lyrics(LyricLines value) { lyrics = value; return this; }

        public Builder note(String text, int symbolId) {
            note = text;
            noteSymbol = symbolId;
            return this;
        }

        public Builder shortcut(Action value) {
            if (value != null) {
                shortcuts.add(value);
            }
            return this;
        }

        public Builder extras(Action playerAction, Action route) {
            extra = playerAction;
            output = route;
            return this;
        }

        public Builder action(Action value) {
            if (value != null) {
                actions.add(value);
            }
            return this;
        }

        public Builder clock(long base, boolean down) {
            clockBase = base;
            countDown = down;
            return this;
        }

        public Builder progress(int percent, boolean isIndeterminate) {
            progress = percent;
            indeterminate = isIndeterminate;
            return this;
        }

        public Builder media(boolean isPlaying, long length, long at, long atTime, float rate) {
            playing = isPlaying;
            duration = length;
            position = at;
            positionTime = atTime;
            speed = rate;
            return this;
        }

        public Builder controls(Action back, Action playPause, Action forward) {
            previous = back;
            toggle = playPause;
            next = forward;
            return this;
        }

        public IslandItem build() {
            return new IslandItem(this);
        }
    }
}
