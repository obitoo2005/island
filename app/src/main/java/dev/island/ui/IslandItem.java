package dev.island.ui;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** An immutable snapshot of one live activity. Reuse the id when the same activity updates. */
public final class IslandItem {
    public static final String MEDIA = "media";
    public static final String TIMER = "timer";
    public static final String CALL = "call";
    public static final String TRIP = "trip";
    public static final String NAVIGATION = "navigation";
    public static final String PROGRESS = "progress";
    public static final String CHARGING = "charging";
    public static final String HEADPHONES = "headphones";
    /** A short system notice such as Wi-Fi, Do Not Disturb or a payment, shown wide for a moment. */
    public static final String NOTICE = "notice";
    public static final String RINGER = "ringer";
    public static final String ACTIVITY = "activity";
    /** A new notification from any app, shown briefly as an expanded card. */
    public static final String ALERT = "alert";

    /** Marks an item without a running clock. */
    public static final long NO_CLOCK = Long.MIN_VALUE;

    public final String id;
    public final String kind;
    public final String title;
    public final String subtitle;
    public final String output;
    public final String packageName;
    public final Object source;
    /** Full-color launcher or app icon. */
    public final Drawable icon;
    /** Monochrome symbol, such as a notification's small icon. Tinted with the accent. */
    public final Drawable glyph;
    public final Bitmap artwork;
    /** Media: time-synced lyrics for the track, or null. */
    public final LyricLines lyrics;
    /** Zero means the default accent for the kind. */
    public final int accent;
    public final PendingIntent openIntent;
    /** Runs after {@link #openIntent} is sent, or alone when there is no intent. */
    public final Runnable openAction;
    /** Runs when the user dismisses a transient item, such as by swiping it away. */
    public final Runnable dismiss;
    public final List<Action> actions;
    /** In {@link android.os.SystemClock#elapsedRealtime()} time. */
    public final long clockBase;
    public final boolean countDown;
    /** 0 to 100, or -1 without determinate progress. */
    public final int progress;
    public final boolean indeterminate;
    public final String compactTitle;
    final int[] milestones;
    public final long expiresAt;
    public final boolean compactAlert;
    public interface Reply {
        boolean send(String text);
    }
    public final Reply reply;
    public final java.util.function.LongConsumer seek;
    public final boolean playing;
    public final long duration;
    public final long position;
    public final long positionTime;
    public final float speed;
    public final Action previous;
    public final Action toggle;
    public final Action next;
    /** Battery percentage, ringer mode, or -1. */
    public final int level;

    private IslandItem(Builder b) {
        id = b.id;
        kind = b.kind;
        title = b.title == null ? "" : b.title;
        subtitle = b.subtitle == null ? "" : b.subtitle;
        output = b.output == null ? "" : b.output;
        packageName = b.packageName;
        source = b.source;
        icon = b.icon;
        glyph = b.glyph;
        artwork = b.artwork;
        lyrics = b.lyrics;
        accent = b.accent;
        openIntent = b.openIntent;
        openAction = b.openAction;
        dismiss = b.dismiss;
        actions = b.actions.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(b.actions));
        clockBase = b.clockBase;
        countDown = b.countDown;
        progress = b.progress;
        indeterminate = b.indeterminate;
        compactTitle = b.compactTitle == null ? title : b.compactTitle;
        milestones = b.milestones;
        expiresAt = b.expiresAt;
        compactAlert = b.compactAlert;
        reply = b.reply;
        seek = b.seek;
        playing = b.playing;
        duration = b.duration;
        position = b.position;
        positionTime = b.positionTime;
        speed = b.speed;
        previous = b.previous;
        toggle = b.toggle;
        next = b.next;
        level = b.level;
    }

    private IslandItem(IslandItem o, String newSubtitle) {
        id = o.id;
        kind = o.kind;
        title = o.title;
        subtitle = newSubtitle;
        output = o.output;
        packageName = o.packageName;
        source = o.source;
        icon = o.icon;
        glyph = o.glyph;
        artwork = o.artwork;
        lyrics = o.lyrics;
        accent = o.accent;
        openIntent = o.openIntent;
        openAction = o.openAction;
        dismiss = o.dismiss;
        actions = o.actions;
        clockBase = o.clockBase;
        countDown = o.countDown;
        progress = o.progress;
        indeterminate = o.indeterminate;
        compactTitle = o.compactTitle;
        milestones = o.milestones;
        expiresAt = o.expiresAt;
        compactAlert = o.compactAlert;
        reply = o.reply;
        seek = o.seek;
        playing = o.playing;
        duration = o.duration;
        position = o.position;
        positionTime = o.positionTime;
        speed = o.speed;
        previous = o.previous;
        toggle = o.toggle;
        next = o.next;
        level = o.level;
    }

    /** The same item with another second line, such as a download with its speed. */
    public IslandItem withSubtitle(String value) {
        return new IslandItem(this, value == null ? "" : value);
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

    /** Controls exposed by the source. Disabled transport slots are omitted from TalkBack. */
    List<Action> supported() {
        if (!MEDIA.equals(kind)) return actions;
        List<Action> supported = new ArrayList<>(6);
        if (previous != null) supported.add(previous);
        if (toggle != null) supported.add(toggle);
        if (next != null) supported.add(next);
        supported.addAll(actions);
        return supported;
    }

    static boolean same(IslandItem first, IslandItem second) {
        return first == second || first != null && second != null && first.id.equals(second.id);
    }

    /** A position tick or image delivery may rebuild the snapshot during a press. */
    boolean sameTarget(IslandItem next) {
        return same(this, next) && kind.equals(next.kind) && Objects.equals(source, next.source)
                && Objects.equals(packageName, next.packageName)
                && (!ALERT.equals(kind) || openAction == next.openAction);
    }

    boolean sameOpen(IslandItem next) {
        return sameTarget(next) && Objects.equals(openIntent, next.openIntent) && openAction == next.openAction;
    }

    boolean sameSeek(IslandItem next) {
        return sameTarget(next) && seek != null && next.seek != null && duration == next.duration
                && title.equals(next.title) && subtitle.equals(next.subtitle);
    }

    /** Reposted ongoing notifications often have exactly the same content and actions. */
    public boolean matchesOngoingNotification(IslandItem previous) {
        if (previous == null || !id.equals(previous.id) || !kind.equals(previous.kind)
                || !title.equals(previous.title) || !subtitle.equals(previous.subtitle)
                || icon != previous.icon || glyph != previous.glyph || accent != previous.accent
                || !Objects.equals(openIntent, previous.openIntent)
                || clockBase != previous.clockBase || countDown != previous.countDown
                || !compactTitle.equals(previous.compactTitle) || expiresAt != previous.expiresAt
                || !java.util.Arrays.equals(milestones, previous.milestones)
                || progress != previous.progress || indeterminate != previous.indeterminate
                || actions.size() != previous.actions.size()) {
            return false;
        }
        for (int i = 0; i < actions.size(); i++) {
            Action action = actions.get(i);
            Action old = previous.actions.get(i);
            if (action.role != old.role || !action.label.equals(old.label)
                    || !Objects.equals(action.intent, old.intent)) return false;
        }
        return true;
    }

    public static final class Action {
        public static final int DEFAULT = 0;
        public static final int CANCEL = 1;
        public static final int PAUSE = 2;
        public static final int RESUME = 3;
        public static final int END_CALL = 4;
        public static final int ANSWER = 5;

        public final String label;
        public final int role;
        public final PendingIntent intent;
        public final Runnable run;
        final String command;

        public Action(String label, int role, PendingIntent intent, Runnable run) {
            this(label, role, intent, run, null);
        }

        public Action(String label, int role, PendingIntent intent, Runnable run, String command) {
            this.label = label == null ? "" : label;
            this.role = role;
            this.intent = intent;
            this.run = run;
            this.command = command;
        }

        static boolean same(Action first, Action next) {
            if (first == next) return true;
            if (first == null || next == null) return false;
            return first.role == next.role && first.label.equals(next.label)
                    && Objects.equals(first.intent, next.intent)
                    && (first.run == next.run || first.command != null && first.command.equals(next.command));
        }
    }

    public static final class Builder {
        private final String id;
        private final String kind;
        private String title;
        private String subtitle;
        private String output;
        private String packageName;
        private Object source;
        private Drawable icon;
        private Drawable glyph;
        private Bitmap artwork;
        private LyricLines lyrics;
        private int accent;
        private PendingIntent openIntent;
        private Runnable openAction;
        private Runnable dismiss;
        private final List<Action> actions = new ArrayList<>(3);
        private long clockBase = NO_CLOCK;
        private boolean countDown;
        private int progress = -1;
        private boolean indeterminate;
        private String compactTitle;
        private int[] milestones;
        private long expiresAt;
        private boolean compactAlert;
        private Reply reply;
        private java.util.function.LongConsumer seek;
        private boolean playing;
        private long duration;
        private long position;
        private long positionTime;
        private float speed = 1f;
        private Action previous;
        private Action toggle;
        private Action next;
        private int level = -1;

        public Builder(String id, String kind) {
            this.id = id;
            this.kind = kind;
        }

        public Builder title(String value) { title = value; return this; }
        public Builder compactTitle(String value) { compactTitle = value; return this; }
        public Builder subtitle(String value) { subtitle = value; return this; }
        public Builder output(String value) { output = value; return this; }
        public Builder packageName(String value) { packageName = value; return this; }
        public Builder source(Object value) { source = value; return this; }
        public Builder icon(Drawable value) { icon = value; return this; }
        public Builder glyph(Drawable value) { glyph = value; return this; }
        public Builder artwork(Bitmap value) { artwork = value; return this; }
        public Builder lyrics(LyricLines value) { lyrics = value; return this; }
        public Builder accent(int value) { accent = value; return this; }
        public Builder open(PendingIntent value) { openIntent = value; return this; }
        public Builder open(Runnable value) { openAction = value; return this; }
        public Builder reply(Reply value) { reply = value; return this; }
        public Builder compactAlert(boolean compact) { compactAlert = compact; return this; }
        public Builder seek(java.util.function.LongConsumer value) { seek = value; return this; }
        public Builder level(int value) { level = value; return this; }
        public Builder dismiss(Runnable value) { dismiss = value; return this; }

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

        public Builder trip(String title, long expiry) {
            compactTitle = title;
            expiresAt = expiry;
            return this;
        }

        public Builder milestones(int[] values) {
            milestones = values;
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
