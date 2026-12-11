package dev.island.events;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.os.UserHandle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import dev.island.ui.IslandItem;

/**
 * Extracts Live Activities, CallStyle calls, Android 16+ ProgressStyle updates, Android 12–15
 * offscreen RemoteViews progress/ETAs, and optional Notification Drop cards.
 */
final class NotificationExtractor {
    interface IconProvider {
        String appLabel(String pkg, UserHandle user);
        Drawable appIcon(String pkg, UserHandle user);
        Drawable smallIcon(StatusBarNotification sbn);
    }

    static final class RemoteInfo {
        String title = "";
        String detail = "";
        int progress = -1;
        boolean indeterminate;
        long clockBase = IslandItem.NO_CLOCK;
        boolean countDown;
    }

    private final Context context;
    private final IconProvider icons;
    private final NotificationListenerService.Ranking ranking = new NotificationListenerService.Ranking();

    NotificationExtractor(Context context, IconProvider icons) {
        this.context = context;
        this.icons = icons;
    }

    // CallStyle extras (android.callType, CALL_TYPE_*) exist on API 31+ CallStyle notifications
    // internally and were exposed as public SDK constants in API 34.
    @SuppressLint("InlinedApi")
    IslandItem extractOngoing(StatusBarNotification sbn, NotificationListenerService.RankingMap rankings,
            IslandItem previous, long firstSeenElapsed, boolean keyguardLocked) {
        if (sbn == null) {
            return null;
        }
        Notification n = sbn.getNotification();
        if (n == null || n.visibility == Notification.VISIBILITY_SECRET
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !sbn.isOngoing()) {
            return null;
        }
        Bundle e = n.extras != null ? n.extras : Bundle.EMPTY;
        String template = e.getString(Notification.EXTRA_TEMPLATE, "");
        boolean isCall = Notification.CATEGORY_CALL.equals(n.category)
                || "android.app.Notification$CallStyle".equals(template)
                || e.containsKey(Notification.EXTRA_CALL_TYPE);
        boolean chronometer = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
        boolean isProgressStyle = Build.VERSION.SDK_INT >= 36
                && "android.app.Notification$ProgressStyle".equals(template);

        String kind;
        if (isCall) {
            kind = IslandItem.CALL;
        } else if (Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_STOPWATCH.equals(n.category)) {
            kind = IslandItem.TIMER;
        } else if (Notification.CATEGORY_NAVIGATION.equals(n.category)) {
            kind = IslandItem.NAVIGATION;
        } else if (isProgressStyle || e.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) {
            kind = IslandItem.PROGRESS;
        } else if (chronometer && !Notification.CATEGORY_TRANSPORT.equals(n.category)) {
            kind = IslandItem.TIMER;
        } else if (isLiveActivity(sbn, n, rankings)) {
            kind = Notification.CATEGORY_PROGRESS.equals(n.category) ? IslandItem.PROGRESS : IslandItem.ACTIVITY;
        } else {
            return null;
        }

        String pkg = sbn.getPackageName();
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        CharSequence bodySeq = e.getCharSequence(Notification.EXTRA_TEXT);
        if (bodySeq == null || bodySeq.length() == 0) {
            bodySeq = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        }
        String detail = text(bodySeq, "");
        String subText = text(e.getCharSequence(Notification.EXTRA_SUB_TEXT), "");

        int max = e.getInt(Notification.EXTRA_PROGRESS_MAX);
        int prog = e.getInt(Notification.EXTRA_PROGRESS);
        boolean indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
        long remoteClockBase = IslandItem.NO_CLOCK;
        boolean remoteCountDown = false;

        // Offscreen RemoteViews fallback for rideshare/delivery/navigation apps on Android 12–15.
        boolean needsRemote = !isCall && ((title.isEmpty() && detail.isEmpty())
                || (max <= 0 && !indeterminate && !isProgressStyle && shouldInspectRemote(n, kind)));
        if (needsRemote) {
            RemoteInfo remote = inspectRemoteViews(pkg, n);
            if (title.isEmpty() && !remote.title.isEmpty()) {
                title = remote.title;
            }
            if (detail.isEmpty()) {
                if (!remote.detail.isEmpty()) {
                    detail = remote.detail;
                } else if (!remote.title.isEmpty() && !remote.title.equals(title)) {
                    detail = remote.title;
                }
            }
            if (max <= 0 && !indeterminate && (remote.progress >= 0 || remote.indeterminate)) {
                prog = remote.progress;
                max = 100;
                indeterminate = remote.indeterminate;
                if (IslandItem.ACTIVITY.equals(kind)) {
                    kind = IslandItem.PROGRESS;
                }
            }
            if (remote.clockBase != IslandItem.NO_CLOCK) {
                remoteClockBase = remote.clockBase;
                remoteCountDown = remote.countDown;
            }
        }

        // CallStyle extraction (incoming vs active call + caller person avatar + call actions).
        boolean incoming = false;
        Bitmap artwork = null;
        if (isCall) {
            int callType = e.getInt(Notification.EXTRA_CALL_TYPE, -1);
            Person caller = parcelable(e, Notification.EXTRA_CALL_PERSON, Person.class);
            if (caller != null) {
                if (caller.getName() != null && caller.getName().length() > 0 && title.isEmpty()) {
                    title = caller.getName().toString();
                }
                artwork = avatar(caller.getIcon());
            }
            if (artwork == null) {
                artwork = avatar(n.getLargeIcon());
            }
            PendingIntent answer = parcelable(e, Notification.EXTRA_ANSWER_INTENT, PendingIntent.class);
            incoming = callType == Notification.CallStyle.CALL_TYPE_INCOMING
                    || callType == Notification.CallStyle.CALL_TYPE_SCREENING
                    || answer != null;
            if (detail.isEmpty()) {
                boolean video = e.getBoolean(Notification.EXTRA_CALL_IS_VIDEO);
                detail = incoming ? (video ? "Incoming video call" : "Incoming call")
                        : (video ? "Video call" : "Ongoing call");
            }
        } else if (n.getLargeIcon() != null && (IslandItem.PROGRESS.equals(kind)
                || IslandItem.NAVIGATION.equals(kind) || IslandItem.ACTIVITY.equals(kind))) {
            artwork = avatar(n.getLargeIcon());
        }

        if (detail.isEmpty() && !subText.isEmpty()) {
            detail = subText;
        }
        boolean redacted = keyguardLocked && n.visibility == Notification.VISIBILITY_PRIVATE
                && !IslandItem.TIMER.equals(kind);
        String finalTitle = redacted ? icons.appLabel(pkg, sbn.getUser()) : (title.isEmpty() ? icons.appLabel(pkg, sbn.getUser()) : title);
        String finalDetail = redacted ? "Active activity" : detail;
        if (finalTitle.isEmpty()) {
            finalTitle = pkg;
        }

        int relevance = defaultRelevance(kind, incoming, n);
        IslandItem.Builder item = new IslandItem.Builder(sbn.getKey(), kind)
                .relevance(relevance)
                .title(finalTitle)
                .subtitle(finalDetail)
                .packageName(pkg)
                .icon(icons.appIcon(pkg, sbn.getUser()))
                .glyph(icons.smallIcon(sbn))
                .artwork(redacted ? null : artwork)
                .accent(accent(n.color))
                .open(n.contentIntent)
                .incoming(incoming)
                .redacted(redacted)
                .firstSeen(firstSeenElapsed);

        // Clock / chronometer extraction (snap minor monotonic drift to avoid redundant redraws).
        long now = System.currentTimeMillis();
        if (chronometer && n.when > 0 && !incoming) {
            boolean down = e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
            long base = SystemClock.elapsedRealtime() + (n.when - now);
            if (previous != null && previous.hasClock() && previous.countDown == down
                    && Math.abs(previous.clockBase - base) < 500L) {
                base = previous.clockBase;
            }
            item.clock(base, down);
        } else if (remoteClockBase != IslandItem.NO_CLOCK) {
            item.clock(remoteClockBase, remoteCountDown);
        } else if (IslandItem.TIMER.equals(kind) && n.when > now + 1_500L) {
            long base = SystemClock.elapsedRealtime() + (n.when - now);
            if (previous != null && previous.hasClock() && previous.countDown
                    && Math.abs(previous.clockBase - base) < 500L) {
                base = previous.clockBase;
            }
            item.clock(base, true);
        } else if (IslandItem.TIMER.equals(kind)) {
            long remaining = Durations.parse(title + " " + detail + " " + subText);
            if (remaining >= 0) {
                long base = SystemClock.elapsedRealtime() + remaining;
                if (previous != null && previous.hasClock() && previous.countDown
                        && Math.abs(previous.clockBase - base) < 1_500L) {
                    base = previous.clockBase;
                }
                item.clock(base, true);
            }
        }

        // Progress extraction: Android 16+ ProgressStyle first, then standard extras / semantic fallback.
        boolean progressApplied = false;
        if (Build.VERSION.SDK_INT >= 36 && isProgressStyle) {
            progressApplied = extractProgressStyle36(n, item);
        }
        if (!progressApplied) {
            if (max > 0 || indeterminate) {
                int percent = max > 0 ? (int) Math.max(0L, Math.min(100L, 100L * prog / max)) : -1;
                item.progress(percent, indeterminate && max <= 0);
            } else if (!redacted && (IslandItem.PROGRESS.equals(kind)
                    || IslandItem.NAVIGATION.equals(kind) || IslandItem.ACTIVITY.equals(kind))) {
                int inferredPct = SemanticExtractor.extractPercent(title, detail, subText);
                if (inferredPct >= 0) {
                    item.progress(inferredPct, false);
                }
            }
        }

        // Compact badge hint for navigation/delivery/activity when no clock is running.
        if (!redacted && !isCall && !IslandItem.TIMER.equals(kind)) {
            String badge = SemanticExtractor.extractBadge(title, detail, subText);
            if (!badge.isEmpty()) {
                item.badge(badge);
                if (finalDetail.isEmpty()) {
                    item.subtitle(badge);
                }
            }
        }

        // Actions: prioritize CallStyle intents cleanly, then standard notification actions.
        int added = 0;
        boolean hasAnswer = false;
        boolean hasEnd = false;
        if (isCall) {
            PendingIntent answer = parcelable(e, Notification.EXTRA_ANSWER_INTENT, PendingIntent.class);
            PendingIntent decline = parcelable(e, Notification.EXTRA_DECLINE_INTENT, PendingIntent.class);
            PendingIntent hangUp = parcelable(e, Notification.EXTRA_HANG_UP_INTENT, PendingIntent.class);
            if (answer != null) {
                item.action(new IslandItem.Action("Answer", IslandItem.Action.ANSWER, answer, null));
                hasAnswer = true;
                added++;
            }
            if (decline != null) {
                item.action(new IslandItem.Action("Decline", IslandItem.Action.END_CALL, decline, null));
                hasEnd = true;
                added++;
            } else if (hangUp != null) {
                item.action(new IslandItem.Action("End", IslandItem.Action.END_CALL, hangUp, null));
                hasEnd = true;
                added++;
            }
        }
        if (n.actions != null) {
            for (Notification.Action action : n.actions) {
                if (added >= 3) {
                    break;
                }
                if (action == null || action.actionIntent == null || action.getRemoteInputs() != null
                        || action.isAuthenticationRequired()) {
                    continue;
                }
                String label = text(action.title, "");
                if (label.isEmpty()) {
                    continue;
                }
                int actionRole = role(label);
                if ((actionRole == IslandItem.Action.ANSWER && hasAnswer)
                        || (actionRole == IslandItem.Action.END_CALL && hasEnd)) {
                    continue;
                }
                item.action(new IslandItem.Action(label, actionRole, action.actionIntent, null));
                added++;
            }
        }
        return item.build();
    }

    /** Optional Notification Drop card for newly posted non-ongoing notifications. */
    IslandItem extractAlert(StatusBarNotification sbn, NotificationListenerService.RankingMap rankings,
            Set<String> alreadyAlerted, boolean keyguardLocked, AlertCallbacks callbacks) {
        Notification n = sbn.getNotification();
        String pkg = sbn.getPackageName();
        if (n == null || sbn.isOngoing() || context.getPackageName().equals(pkg)) {
            return null;
        }
        if (n.visibility == Notification.VISIBILITY_SECRET) {
            return null;
        }
        String key = sbn.getKey();
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        int behavior = n.getGroupAlertBehavior();
        if (summary ? behavior != Notification.GROUP_ALERT_SUMMARY
                : n.getGroup() != null && behavior == Notification.GROUP_ALERT_SUMMARY) {
            return null;
        }
        if (n.extras != null && n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || Notification.CATEGORY_TRANSPORT.equals(n.category)
                || Notification.CATEGORY_SERVICE.equals(n.category)) {
            return null;
        }
        if ((n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0 && alreadyAlerted.contains(key)) {
            return null;
        }
        if (rankings == null || !rankings.getRanking(key, ranking)
                || ranking.getImportance() < NotificationManager.IMPORTANCE_DEFAULT
                || !ranking.matchesInterruptionFilter() || ranking.isSuspended()) {
            return null;
        }

        Bundle e = n.extras != null ? n.extras : Bundle.EMPTY;
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        CharSequence body = e.getCharSequence(Notification.EXTRA_TEXT);
        if (body == null || body.length() == 0) {
            body = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        }
        String detail = text(body, "");
        if (title.isEmpty() && detail.isEmpty()) {
            return null;
        }
        if (title.isEmpty()) {
            title = icons.appLabel(pkg, sbn.getUser());
        }

        boolean redacted = keyguardLocked && n.visibility != Notification.VISIBILITY_PUBLIC;
        String finalTitle = redacted ? icons.appLabel(pkg, sbn.getUser()) : title;
        String finalDetail = redacted ? "Notification · Unlock to read" : detail;
        String id = "alert:" + key + ":" + sbn.getPostTime();
        PendingIntent open = n.contentIntent;
        boolean autoCancel = open != null && (n.flags & Notification.FLAG_AUTO_CANCEL) != 0;

        return new IslandItem.Builder(id, IslandItem.ALERT)
                .relevance(IslandItem.PRIORITY_CRITICAL - 50)
                .title(finalTitle)
                .subtitle(finalDetail)
                .packageName(pkg)
                .icon(icons.appIcon(pkg, sbn.getUser()))
                .glyph(icons.smallIcon(sbn))
                .artwork(redacted ? null : alertArtwork(n))
                .accent(accent(n.color))
                .open(open)
                .open(() -> callbacks.onOpenAlert(id, key, autoCancel))
                .dismiss(() -> callbacks.onDismissAlert(id))
                .redacted(redacted)
                .build();
    }

    interface AlertCallbacks {
        void onOpenAlert(String alertId, String notificationKey, boolean autoCancel);
        void onDismissAlert(String alertId);
    }

    private boolean isLiveActivity(StatusBarNotification sbn, Notification n,
            NotificationListenerService.RankingMap rankings) {
        String pkg = sbn.getPackageName();
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg) || context.getPackageName().equals(pkg)) {
            return false;
        }
        String category = n.category;
        if (Notification.CATEGORY_TRANSPORT.equals(category) || Notification.CATEGORY_SERVICE.equals(category)
                || Notification.CATEGORY_SYSTEM.equals(category) || Notification.CATEGORY_STATUS.equals(category)
                || (n.extras != null && n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION))) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 36 && (n.flags & Notification.FLAG_PROMOTED_ONGOING) != 0) {
            return true;
        }
        if (Notification.CATEGORY_PROGRESS.equals(category) || Notification.CATEGORY_WORKOUT.equals(category)
                || Notification.CATEGORY_LOCATION_SHARING.equals(category)) {
            return true;
        }
        return rankings != null && rankings.getRanking(sbn.getKey(), ranking)
                && ranking.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT;
    }

    private static int defaultRelevance(String kind, boolean incoming, Notification n) {
        int base;
        if (IslandItem.CALL.equals(kind)) {
            base = incoming ? IslandItem.PRIORITY_CRITICAL : IslandItem.PRIORITY_HIGH;
        } else if (IslandItem.NAVIGATION.equals(kind)) {
            base = IslandItem.PRIORITY_HIGH;
        } else if (IslandItem.TIMER.equals(kind) || IslandItem.PROGRESS.equals(kind)
                || IslandItem.ACTIVITY.equals(kind)) {
            base = IslandItem.PRIORITY_LIVE;
        } else {
            base = IslandItem.PRIORITY_TRANSIENT;
        }
        if (Build.VERSION.SDK_INT >= 36 && (n.flags & Notification.FLAG_PROMOTED_ONGOING) != 0) {
            base += 50;
        }
        return base;
    }

    private boolean extractProgressStyle36(Notification n, IslandItem.Builder item) {
        if (Build.VERSION.SDK_INT < 36) {
            return false;
        }
        try {
            Notification.Style style = Notification.Builder.recoverBuilder(context, n).getStyle();
            if (!(style instanceof Notification.ProgressStyle)) {
                return false;
            }
            Notification.ProgressStyle ps = (Notification.ProgressStyle) style;
            int max = ps.getProgressMax();
            int prog = ps.getProgress();
            boolean ind = ps.isProgressIndeterminate();
            if (max > 0 || ind) {
                int percent = max > 0 ? (int) Math.max(0L, Math.min(100L, 100L * prog / max)) : -1;
                item.progress(percent, ind && max <= 0);
            }
            List<Notification.ProgressStyle.Segment> segs = ps.getProgressSegments();
            if (segs != null) {
                for (Notification.ProgressStyle.Segment seg : segs) {
                    if (seg != null && seg.getLength() > 0) {
                        item.segment(seg.getLength(), seg.getColor());
                    }
                }
            }
            List<Notification.ProgressStyle.Point> pts = ps.getProgressPoints();
            if (pts != null && max > 0) {
                for (Notification.ProgressStyle.Point pt : pts) {
                    if (pt != null) {
                        int posPct = (int) Math.max(0L, Math.min(100L, 100L * pt.getPosition() / max));
                        item.point(posPct, pt.getColor());
                    }
                }
            }
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean shouldInspectRemote(Notification n, String kind) {
        return (n.contentView != null || n.bigContentView != null)
                && (IslandItem.PROGRESS.equals(kind) || IslandItem.NAVIGATION.equals(kind)
                || IslandItem.ACTIVITY.equals(kind) || IslandItem.TIMER.equals(kind));
    }

    /** Inflates custom RemoteViews offscreen to read ProgressBar / Chronometer / TextView values on API 31–35. */
    @SuppressWarnings("deprecation")
    private RemoteInfo inspectRemoteViews(String pkg, Notification n) {
        RemoteInfo info = new RemoteInfo();
        RemoteViews rv = n.bigContentView != null ? n.bigContentView : n.contentView;
        if (rv == null) {
            return info;
        }
        try {
            Context pkgCtx = context.createPackageContext(pkg, Context.CONTEXT_RESTRICTED);
            FrameLayout host = new FrameLayout(pkgCtx);
            View root = rv.apply(pkgCtx, host);
            List<String> texts = new ArrayList<>(4);
            walkViews(root, 0, info, texts);
            if (!texts.isEmpty()) {
                info.title = texts.get(0);
            }
            if (texts.size() > 1) {
                info.detail = texts.get(1);
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            // Custom OEM/remote views may fail to inflate cross-process; fall back silently.
        }
        return info;
    }

    private static void walkViews(View view, int depth, RemoteInfo info, List<String> texts) {
        if (view == null || depth > 14 || texts.size() >= 6) {
            return;
        }
        if (view.getVisibility() != View.VISIBLE) {
            return;
        }
        if (view instanceof Chronometer) {
            Chronometer ch = (Chronometer) view;
            if (info.clockBase == IslandItem.NO_CLOCK && ch.getBase() > 0) {
                info.clockBase = ch.getBase();
                info.countDown = ch.isCountDown();
            }
            return;
        }
        if (view instanceof ProgressBar) {
            ProgressBar pb = (ProgressBar) view;
            if (info.progress < 0 && !info.indeterminate) {
                if (pb.isIndeterminate()) {
                    info.indeterminate = true;
                } else if (pb.getMax() > 0) {
                    info.progress = (int) Math.max(0L, Math.min(100L, 100L * pb.getProgress() / pb.getMax()));
                }
            }
            return;
        }
        if (view instanceof TextView) {
            CharSequence cs = ((TextView) view).getText();
            String value = text(cs, "").trim();
            if (!value.isEmpty() && !texts.contains(value)) {
                texts.add(value);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = Math.min(group.getChildCount(), 32);
            for (int i = 0; i < count; i++) {
                walkViews(group.getChildAt(i), depth + 1, info, texts);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private Bitmap alertArtwork(Notification notification) {
        Bitmap artwork = avatar(notification.getLargeIcon());
        if (artwork != null) {
            return artwork;
        }
        try {
            Parcelable[] entries = notification.extras == null ? null
                    : notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (entries == null) {
                return null;
            }
            List<Notification.MessagingStyle.Message> messages =
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(entries);
            for (int i = messages.size() - 1; i >= 0; i--) {
                Person sender = messages.get(i).getSenderPerson();
                if (sender != null && sender.getName() != null && sender.getName().length() > 0) {
                    return avatar(sender.getIcon());
                }
            }
        } catch (RuntimeException unavailable) {
            return null;
        }
        return null;
    }

    private Bitmap avatar(Icon icon) {
        if (icon == null) {
            return null;
        }
        try {
            Drawable drawable = icon.loadDrawable(context);
            if (drawable == null) {
                return null;
            }
            if (drawable instanceof BitmapDrawable) {
                Bitmap source = ((BitmapDrawable) drawable).getBitmap();
                return source == null ? null : Artwork.thumbnail(source, 160);
            }
            int w = drawable.getIntrinsicWidth() > 0 ? Math.min(160, drawable.getIntrinsicWidth()) : 160;
            int h = drawable.getIntrinsicHeight() > 0 ? Math.min(160, drawable.getIntrinsicHeight()) : 160;
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, w, h);
            drawable.draw(new Canvas(bitmap));
            return bitmap;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static <T extends Parcelable> T parcelable(Bundle bundle, String key, Class<T> type) {
        if (bundle == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return bundle.getParcelable(key, type);
        }
        Parcelable raw = bundle.getParcelable(key);
        return type.isInstance(raw) ? type.cast(raw) : null;
    }

    static int role(String label) {
        String value = label.toLowerCase(Locale.ROOT);
        if (value.matches(".*\\b(hang ?up|end call|end|decline|reject)\\b.*")) return IslandItem.Action.END_CALL;
        if (value.matches(".*\\b(answer|accept)\\b.*")) return IslandItem.Action.ANSWER;
        if (value.matches(".*\\b(cancel|dismiss|stop|delete|reset|clear)\\b.*")) return IslandItem.Action.CANCEL;
        if (value.matches(".*\\bpause\\b.*")) return IslandItem.Action.PAUSE;
        if (value.matches(".*\\b(resume|start|continue|play)\\b.*")) return IslandItem.Action.RESUME;
        return IslandItem.Action.DEFAULT;
    }

    /** Keeps the app's color only when it reads well on black. */
    static int accent(int color) {
        if (color == Notification.COLOR_DEFAULT || Color.alpha(color) < 200) {
            return 0;
        }
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] < 0.25f || hsv[2] < 0.55f) {
            return 0;
        }
        return color | 0xff000000;
    }

    static String text(CharSequence value, String fallback) {
        return value == null || value.length() == 0 ? fallback
                : value.subSequence(0, Math.min(180, value.length())).toString();
    }
}
