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
    public static final String RINGER = "ringer";
    public static final String ACTIVITY = "activity";
    /** A new notification from any app, shown briefly as an expanded card. */
    public static final String ALERT = "alert";
    /** A short system state change, such as Do Not Disturb or low battery, shown as a banner. */
    public static final String SYSTEM = "system";
    /** The lock-screen padlock and its unlock motif. Never carries private content. */
    public static final String LOCK = "lock";

    /** {@link #LOCK} levels: the padlock closing or shown closed, and the unlock motif. */
    public static final int LOCK_CLOSING = 0;
    public static final int LOCK_OPENING = 1;

    /** Symbols that system items can ask for. They match the island's own drawn glyphs. */
    public static final int SYMBOL_NONE = 0;
    public static final int SYMBOL_MOON = 16;
    public static final int SYMBOL_LOCK = 17;
    public static final int SYMBOL_FLASHLIGHT = 18;
    public static final int SYMBOL_AIRPLANE = 19;
    public static final int SYMBOL_NFC = 20;
    public static final int SYMBOL_WIFI = 21;
    public static final int SYMBOL_BATTERY = 22;
    public static final int SYMBOL_CHECK = 23;
    public static final int SYMBOL_FACE = 24;
    public static final int SYMBOL_FINGERPRINT = 25;
    public static final int SYMBOL_PHONE_DOWN = 26;
    public static final int SYMBOL_TRANSFER = 27;
    public static final int SYMBOL_CARD = 28;
    /** Payment cards with a state badge: done, failed, waiting and money in. */
    public static final int SYMBOL_CARD_DONE = 29;
    public static final int SYMBOL_CARD_FAILED = 30;
    public static final int SYMBOL_CARD_PENDING = 31;
    public static final int SYMBOL_LEFT = 36, SYMBOL_RIGHT = 37, SYMBOL_SUN = 38,
            SYMBOL_CLOUD = 39, SYMBOL_RAIN = 40, SYMBOL_SNOW = 41, SYMBOL_STORM = 42;
    public static final int SYMBOL_CARD_BUSY = 33;
    public static final int SYMBOL_CARD_CANCEL = 34;
    public static final int SYMBOL_CARD_ACTION = 35;
    public static final int SYMBOL_CARD_IN = 32;
    public static final int SYMBOL_BELL = 7;
    public static final int SYMBOL_HEADPHONES = 9;
    public static final int SYMBOL_BOLT = 10;
    public static final int SYMBOL_PHONE = 11;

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
    public final boolean startExpanded;
    public final int customRank;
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
    /** One of the SYMBOL constants, drawn in place of the kind's default glyph. */
    public final int symbol;
    /** In uptimeMillis: when the symbol's own motion, such as a padlock opening, began. */
    public final long symbolSince;
    /** The full length of a countdown, for its progress ring, or 0 when it is not known. */
    public final long span;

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
        startExpanded = b.startExpanded;
        customRank = b.customRank;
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
        symbol = b.symbol;
        symbolSince = b.symbolSince;
        span = b.span;
    }

    /** Lower comes first. Calls lead, short banners next, then trips, timers, media and the rest. */
    public static int priority(String kind) {
        switch (kind) {
            case CALL: return 0;
            case ALERT:
            case RINGER:
            case CHARGING:
            case SYSTEM:
            case LOCK:
            case HEADPHONES: return 1;
            case TRIP:
            case "calendar":
            case "travel":
            case NAVIGATION: return 2;
            case TIMER: return 3;
            case MEDIA: return 4;
            case PROGRESS: return 5;
            default: return 6;
        }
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
                || artwork != previous.artwork || symbol != previous.symbol || level != previous.level
                || icon != previous.icon || glyph != previous.glyph || accent != previous.accent
                || !Objects.equals(openIntent, previous.openIntent)
                || clockBase != previous.clockBase || countDown != previous.countDown || span != previous.span
                || !compactTitle.equals(previous.compactTitle) || expiresAt != previous.expiresAt
                || startExpanded != previous.startExpanded || customRank != previous.customRank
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
        public static final int READ = 6;

        public final String label;
        public final int role;
        public final PendingIntent intent;
        public final Runnable run;
        final String command;
        final java.util.function.BooleanSupplier guard;

        public Action(String label, int role, PendingIntent intent, Runnable run) {
            this(label, role, intent, run, null);
        }

        public Action(String label, int role, PendingIntent intent, Runnable run, String command) {
            this(label,role,intent,run,command,null);
        }

        public Action(String label,int role,PendingIntent intent,Runnable run,String command,
                      java.util.function.BooleanSupplier guard) {
            this.guard=guard;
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
        private boolean startExpanded;
        private int customRank = -1;
        public Builder presentation(boolean expanded, int rank, long expiry) {
            startExpanded = expanded; customRank = rank; expiresAt = expiry; return this;
        }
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
        private int symbol;
        private long symbolSince;
        private long span;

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
        public Builder accent(int value) { accent = value; return this; }
        public Builder open(PendingIntent value) { openIntent = value; return this; }
        public Builder open(Runnable value) { openAction = value; return this; }
        public Builder reply(Reply value) { reply = value; return this; }
        public Builder compactAlert(boolean compact) { compactAlert = compact; return this; }
        public Builder seek(java.util.function.LongConsumer value) { seek = value; return this; }
        public Builder level(int value) { level = value; return this; }
        public Builder dismiss(Runnable value) { dismiss = value; return this; }
        public Builder symbol(int value) { symbol = value; return this; }
        public Builder span(long value) { span = Math.max(0L, value); return this; }

        public Builder symbol(int value, long since) {
            symbol = value;
            symbolSince = since;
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
