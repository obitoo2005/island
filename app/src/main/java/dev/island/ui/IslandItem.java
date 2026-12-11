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
    public static final String NAVIGATION = "navigation";
    public static final String PROGRESS = "progress";
    public static final String CHARGING = "charging";
    public static final String LOW_BATTERY = "low_battery";
    public static final String HEADPHONES = "headphones";
    public static final String RINGER = "ringer";
    public static final String ACTIVITY = "activity";
    /** A new notification shown briefly as an expanded card when Notification Drop is enabled. */
    public static final String ALERT = "alert";
    /** The hardware torch, shown while it is on with an interactive brightness slider. */
    public static final String FLASHLIGHT = "flashlight";

    /** Spec §8.1 priority tiers (higher score wins). */
    public static final int PRIORITY_CRITICAL = 1000;
    public static final int PRIORITY_HIGH = 800;
    public static final int PRIORITY_LIVE = 600;
    public static final int PRIORITY_MEDIA = 400;
    public static final int PRIORITY_TRANSIENT = 200;

    /** Marks an item without a running clock. */
    public static final long NO_CLOCK = Long.MIN_VALUE;

    public interface SeekListener {
        void onSeek(long positionMs);
    }

    /** Called while the user drags the flashlight brightness slider. */
    public interface TorchLevelListener {
        void onLevel(int level, boolean commit);
    }

    public static final class ProgressSegment {
        public final int length;
        public final int color;

        public ProgressSegment(int length, int color) {
            this.length = Math.max(0, length);
            this.color = color;
        }
    }

    public static final class ProgressPoint {
        public final int position;
        public final int color;

        public ProgressPoint(int position, int color) {
            this.position = Math.max(0, Math.min(100, position));
            this.color = color;
        }
    }

    public final String id;
    public final String kind;
    public final int relevanceScore;
    public final String title;
    public final String subtitle;
    public final String badge;
    public final String packageName;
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
    public final List<ProgressSegment> segments;
    public final List<ProgressPoint> points;
    public final boolean playing;
    public final long duration;
    public final long position;
    public final long positionTime;
    public final float speed;
    public final Action previous;
    public final Action toggle;
    public final Action next;
    public final SeekListener seekListener;
    public final String audioOutput;
    public final Runnable audioOutputAction;
    /** True while the hardware torch is on. */
    public final boolean torchOn;
    /** Current torch strength level (1-based) and the device's maximum level. */
    public final int torchLevel;
    public final int torchMaxLevel;
    public final TorchLevelListener torchLevelListener;
    /** Battery percentage, ringer mode, or -1. */
    public final int level;
    /** True for incoming/screening calls that should auto-expand. */
    public final boolean incoming;
    /** True when sensitive text was redacted on the lock screen. */
    public final boolean redacted;
    /** Monotonic timestamp (elapsedRealtime) when an ongoing activity was first observed. */
    public final long firstSeenElapsed;
    /** Stable signature of the item's content, used to un-mute when an activity updates. */
    public final String contentSignature;

    private IslandItem(Builder b) {
        id = b.id;
        kind = b.kind;
        relevanceScore = b.relevanceScore > 0 ? b.relevanceScore : defaultScore(b.kind, b.incoming);
        title = b.title == null ? "" : b.title;
        subtitle = b.subtitle == null ? "" : b.subtitle;
        badge = b.badge == null ? "" : b.badge;
        packageName = b.packageName;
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
        segments = b.segments.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(b.segments));
        points = b.points.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(b.points));
        playing = b.playing;
        duration = b.duration;
        position = b.position;
        positionTime = b.positionTime;
        speed = b.speed;
        previous = b.previous;
        toggle = b.toggle;
        next = b.next;
        seekListener = b.seekListener;
        audioOutput = b.audioOutput == null ? "" : b.audioOutput;
        audioOutputAction = b.audioOutputAction;
        torchOn = b.torchOn;
        torchLevel = b.torchLevel;
        torchMaxLevel = b.torchMaxLevel;
        torchLevelListener = b.torchLevelListener;
        level = b.level;
        incoming = b.incoming;
        redacted = b.redacted;
        firstSeenElapsed = b.firstSeenElapsed;
        contentSignature = b.contentSignature != null ? b.contentSignature
                : kind + "|" + title + "|" + subtitle + "|" + progress + "|" + indeterminate
                + "|" + clockBase + "|" + countDown + "|" + playing + "|" + incoming + "|" + level
                + "|" + torchOn + "|" + torchLevel;
    }

    private static int defaultScore(String kind, boolean incoming) {
        if (CALL.equals(kind)) {
            return incoming ? PRIORITY_CRITICAL : PRIORITY_HIGH;
        }
        if (ALERT.equals(kind)) {
            return PRIORITY_CRITICAL - 50;
        }
        if (NAVIGATION.equals(kind)) {
            return PRIORITY_HIGH;
        }
        if (TIMER.equals(kind) || PROGRESS.equals(kind) || ACTIVITY.equals(kind)) {
            return PRIORITY_LIVE;
        }
        if (FLASHLIGHT.equals(kind)) {
            // Above media so the brightness control is immediately reachable, below live timers.
            return PRIORITY_MEDIA + 50;
        }
        if (MEDIA.equals(kind)) {
            return PRIORITY_MEDIA;
        }
        return PRIORITY_TRANSIENT;
    }

    public boolean hasClock() {
        return clockBase != NO_CLOCK;
    }

    public boolean canOpen() {
        return openIntent != null || openAction != null;
    }

    public boolean isTransient() {
        return ALERT.equals(kind) || CHARGING.equals(kind) || LOW_BATTERY.equals(kind)
                || HEADPHONES.equals(kind) || RINGER.equals(kind);
    }

    public Action action(int role) {
        for (Action action : actions) {
            if (action.role == role) {
                return action;
            }
        }
        return null;
    }

    public static boolean same(IslandItem first, IslandItem second) {
        return first == second || first != null && second != null && first.id.equals(second.id);
    }

    /** Reposted ongoing notifications often have identical content and actions. */
    public boolean matchesOngoingNotification(IslandItem previous) {
        if (previous == null || !id.equals(previous.id) || !kind.equals(previous.kind)
                || relevanceScore != previous.relevanceScore || incoming != previous.incoming
                || redacted != previous.redacted
                || !title.equals(previous.title) || !subtitle.equals(previous.subtitle)
                || !badge.equals(previous.badge)
                || icon != previous.icon || glyph != previous.glyph || accent != previous.accent
                || !Objects.equals(openIntent, previous.openIntent)
                || clockBase != previous.clockBase || countDown != previous.countDown
                || progress != previous.progress || indeterminate != previous.indeterminate
                || torchOn != previous.torchOn || torchLevel != previous.torchLevel
                || torchMaxLevel != previous.torchMaxLevel
                || segments.size() != previous.segments.size()
                || points.size() != previous.points.size()
                || actions.size() != previous.actions.size()) {
            return false;
        }
        for (int i = 0; i < segments.size(); i++) {
            ProgressSegment seg = segments.get(i);
            ProgressSegment old = previous.segments.get(i);
            if (seg.length != old.length || seg.color != old.color) {
                return false;
            }
        }
        for (int i = 0; i < points.size(); i++) {
            ProgressPoint pt = points.get(i);
            ProgressPoint old = previous.points.get(i);
            if (pt.position != old.position || pt.color != old.color) {
                return false;
            }
        }
        for (int i = 0; i < actions.size(); i++) {
            Action action = actions.get(i);
            Action old = previous.actions.get(i);
            if (action.role != old.role || !action.label.equals(old.label)
                    || !Objects.equals(action.intent, old.intent)) {
                return false;
            }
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

        public Action(String label, int role, PendingIntent intent, Runnable run) {
            this.label = label == null ? "" : label;
            this.role = role;
            this.intent = intent;
            this.run = run;
        }
    }

    public static final class Builder {
        private final String id;
        private final String kind;
        private int relevanceScore;
        private String title;
        private String subtitle;
        private String badge;
        private String packageName;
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
        private final List<ProgressSegment> segments = new ArrayList<>(4);
        private final List<ProgressPoint> points = new ArrayList<>(4);
        private boolean playing;
        private long duration;
        private long position;
        private long positionTime;
        private float speed = 1f;
        private Action previous;
        private Action toggle;
        private Action next;
        private SeekListener seekListener;
        private String audioOutput;
        private Runnable audioOutputAction;
        private boolean torchOn;
        private int torchLevel = 1;
        private int torchMaxLevel = 1;
        private TorchLevelListener torchLevelListener;
        private int level = -1;
        private boolean incoming;
        private boolean redacted;
        private long firstSeenElapsed;
        private String contentSignature;

        public Builder(String id, String kind) {
            this.id = id;
            this.kind = kind;
        }

        public Builder relevance(int score) { relevanceScore = score; return this; }
        public Builder title(String value) { title = value; return this; }
        public Builder subtitle(String value) { subtitle = value; return this; }
        public Builder badge(String value) { badge = value; return this; }
        public Builder packageName(String value) { packageName = value; return this; }
        public Builder icon(Drawable value) { icon = value; return this; }
        public Builder glyph(Drawable value) { glyph = value; return this; }
        public Builder artwork(Bitmap value) { artwork = value; return this; }
        public Builder accent(int value) { accent = value; return this; }
        public Builder open(PendingIntent value) { openIntent = value; return this; }
        public Builder open(Runnable value) { openAction = value; return this; }
        public Builder dismiss(Runnable value) { dismiss = value; return this; }
        public Builder level(int value) { level = value; return this; }
        public Builder incoming(boolean value) { incoming = value; return this; }
        public Builder redacted(boolean value) { redacted = value; return this; }
        public Builder firstSeen(long elapsedRealtime) { firstSeenElapsed = elapsedRealtime; return this; }
        public Builder signature(String value) { contentSignature = value; return this; }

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

        public Builder segment(int length, int color) {
            if (length > 0) {
                segments.add(new ProgressSegment(length, color));
            }
            return this;
        }

        public Builder point(int positionPercent, int color) {
            points.add(new ProgressPoint(positionPercent, color));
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

        public Builder seek(SeekListener listener) {
            seekListener = listener;
            return this;
        }

        public Builder audioOutput(String name, Runnable action) {
            audioOutput = name;
            audioOutputAction = action;
            return this;
        }

        public Builder torch(boolean on, int level, int maxLevel, TorchLevelListener listener) {
            torchOn = on;
            torchLevel = Math.max(1, level);
            torchMaxLevel = Math.max(1, maxLevel);
            torchLevelListener = listener;
            return this;
        }

        public IslandItem build() {
            return new IslandItem(this);
        }
    }
}
