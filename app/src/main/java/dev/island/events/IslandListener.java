package dev.island.events;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.island.HeadphoneConnections;
import dev.island.IslandHub;
import dev.island.Recovery;
import dev.island.ui.IslandItem;

/** Finds live activities in ongoing notifications, media sessions and system events. */
public final class IslandListener extends NotificationListenerService {
    private static final long PAUSED_LINGER = 180_000L;
    private static final long TRANSIENT = 3_000L;
    /** How long a new notification stays on the island, like an iPhone banner. */
    private static final long ALERT_TIME = 5_000L;
    private static IslandListener connected;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, IslandItem> notifications = new LinkedHashMap<>();
    private final Map<MediaSession.Token, Session> players = new LinkedHashMap<>();
    private final LruCache<String, Drawable> appIcons = new LruCache<>(16);
    private final LruCache<String, Drawable> smallIcons = new LruCache<>(24);
    private final Runnable render = this::renderNow;
    private final Runnable clearAlert = this::clearAlert;
    private final Ranking ranking = new Ranking();
    /** Keys that already alerted, so updates marked "only alert once" stay quiet. */
    private final LinkedHashSet<String> alerted = new LinkedHashSet<>();
    private IslandItem alert;
    private String alertKey;
    // Separate from render: scheduleRender skips posting while render is queued, so a pending
    // expiry must never look like a pending render.
    private final Runnable expire = this::renderNow;
    private final Runnable checkRenderer = this::checkRenderer;
    private final Runnable clearCharge = () -> { charge = null; scheduleRender(); };
    private final Runnable clearRinger = () -> { ringer = null; scheduleRender(); };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesChanged =
            (preferences, key) -> refreshIfConnected();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::updatePlayers;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                if (active) showCharge();
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                clearCharge.run();
            } else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(action)) {
                if (active && !isInitialStickyBroadcast()) {
                    showRinger(intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1));
                }
            } else {
                refresh();
            }
        }
    };

    private MediaSessionManager media;
    private HeadphoneConnections headphones;
    private IslandItem charge;
    private IslandItem ringer;
    private SharedPreferences preferences;
    private boolean active;
    private boolean observingSessions;

    public static void refreshIfConnected() {
        if (connected != null) {
            connected.refresh();
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        if (connected == this) {
            refresh();
            return;
        }
        connected = this;
        preferences = getSharedPreferences("island", MODE_PRIVATE);
        preferences.registerOnSharedPreferenceChangeListener(preferencesChanged);
        media = getSystemService(MediaSessionManager.class);
        headphones = new HeadphoneConnections(this, this::scheduleRender);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
        refresh();
    }

    private boolean canPresent() {
        return connected == this && preferences.getBoolean("enabled", false)
                && getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private void refresh() {
        boolean wanted = canPresent();
        if (wanted == active) {
            if (active) scheduleRender();
            return;
        }
        active = wanted;
        main.removeCallbacks(checkRenderer);
        if (!active) {
            stopSources();
            return;
        }
        // Give a restarting accessibility service a moment to reconnect before prompting.
        main.postDelayed(checkRenderer, 6_000L);
        try {
            StatusBarNotification[] snapshot = getActiveNotifications();
            if (snapshot != null) {
                for (StatusBarNotification notification : snapshot) {
                    updateNotification(notification);
                    // Already on screen: their later "alert once" updates should stay quiet.
                    remember(notification.getKey());
                }
            }
            ComponentName listener = new ComponentName(this, IslandListener.class);
            media.addOnActiveSessionsChangedListener(sessionsChanged, listener, main);
            observingSessions = true;
            updatePlayers(media.getActiveSessions(listener));
        } catch (SecurityException disconnected) {
            // The notification grant can change while the system is delivering a callback.
        }
        headphones.setWatching(true);
        scheduleRender();
    }

    private void stopSources() {
        main.removeCallbacks(render);
        main.removeCallbacks(expire);
        main.removeCallbacks(clearAlert);
        alert = null;
        alertKey = null;
        main.removeCallbacks(clearCharge);
        main.removeCallbacks(clearRinger);
        charge = null;
        ringer = null;
        headphones.setWatching(false);
        if (observingSessions) {
            media.removeOnActiveSessionsChangedListener(sessionsChanged);
            observingSessions = false;
        }
        for (Session player : players.values()) player.controller.unregisterCallback(player);
        players.clear();
        notifications.clear();
        IslandHub.publish(Collections.emptyList(), false);
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void onNotificationPosted(StatusBarNotification notification, RankingMap rankings) {
        if (!active || notification == null) return;
        boolean changed = updateNotification(notification);
        if (showAlert(notification, rankings)) changed = true;
        if (changed) scheduleRender();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        if (notification == null) return;
        String key = notification.getKey();
        alerted.remove(key);
        boolean changed = notifications.remove(key) != null;
        if (key.equals(alertKey)) {
            main.removeCallbacks(clearAlert);
            alert = null;
            alertKey = null;
            changed = true;
        }
        if (changed) scheduleRender();
    }

    // ---------------------------------------------------------------- alerts from any app

    /** Shows a new notification that would alert the user as a card on the island. */
    private boolean showAlert(StatusBarNotification sbn, RankingMap rankings) {
        Notification n = sbn.getNotification();
        String pkg = sbn.getPackageName();
        if (n == null || sbn.isOngoing() || getPackageName().equals(pkg)) return false;
        String key = sbn.getKey();
        // Android alerts for either a group's summary or its children, never both.
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        int behavior = n.getGroupAlertBehavior();
        if (summary ? behavior != Notification.GROUP_ALERT_SUMMARY
                : n.getGroup() != null && behavior == Notification.GROUP_ALERT_SUMMARY) return false;
        if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || Notification.CATEGORY_TRANSPORT.equals(n.category)
                || Notification.CATEGORY_SERVICE.equals(n.category)) return false;
        if ((n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0 && alerted.contains(key)) return false;
        if (rankings == null || !rankings.getRanking(key, ranking)
                || ranking.getImportance() < NotificationManager.IMPORTANCE_DEFAULT
                || !ranking.matchesInterruptionFilter() || ranking.isSuspended()) return false;

        Bundle e = n.extras;
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        CharSequence body = e.getCharSequence(Notification.EXTRA_TEXT);
        if (body == null || body.length() == 0) body = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String detail = text(body, "");
        if (title.isEmpty() && detail.isEmpty()) return false;
        if (title.isEmpty()) title = appLabel(pkg);

        String id = "alert:" + key + ":" + sbn.getPostTime();
        PendingIntent open = n.contentIntent;
        boolean autoCancel = open != null && (n.flags & Notification.FLAG_AUTO_CANCEL) != 0;
        Runnable dismiss = () -> {
            if (alert != null && alert.id.equals(id)) clearAlert();
        };
        alert = new IslandItem.Builder(id, IslandItem.ALERT)
                .title(title)
                .subtitle(detail)
                .packageName(pkg)
                .icon(appIcon(pkg))
                .glyph(smallIcon(sbn))
                .artwork(alertArtwork(n))
                .accent(accent(n.color))
                .open(open)
                .open(() -> {
                    // Opening from the island counts as reading it, as it does in the shade.
                    if (autoCancel) cancelNotification(key);
                    dismiss.run();
                })
                .dismiss(dismiss)
                .build();
        alertKey = key;
        remember(key);
        main.removeCallbacks(clearAlert);
        main.postDelayed(clearAlert, ALERT_TIME);
        return true;
    }

    private void clearAlert() {
        main.removeCallbacks(clearAlert);
        if (alert == null) return;
        alert = null;
        alertKey = null;
        scheduleRender();
    }

    private void remember(String key) {
        alerted.remove(key);
        alerted.add(key);
        if (alerted.size() > 64) {
            Iterator<String> oldest = alerted.iterator();
            oldest.next();
            oldest.remove();
        }
    }

    @SuppressWarnings("deprecation") // Android 12 uses the original Bundle overload.
    private Bitmap alertArtwork(Notification notification) {
        Bitmap artwork = avatar(notification.getLargeIcon());
        if (artwork != null) return artwork;

        try {
            Parcelable[] entries = notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (entries == null) return null;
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

    /** A sender's picture or other large icon, scaled down once. */
    private Bitmap avatar(Icon icon) {
        if (icon == null) return null;
        try {
            Drawable drawable = icon.loadDrawable(this);
            if (drawable == null) return null;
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

    /**
     * Whether an ongoing notification outside the known categories is a live activity. Apps mark
     * quiet background services with low importance, so those stay off the island.
     */
    private boolean live(StatusBarNotification sbn, Notification n) {
        String pkg = sbn.getPackageName();
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg) || getPackageName().equals(pkg)) {
            return false;
        }
        String category = n.category;
        if (Notification.CATEGORY_TRANSPORT.equals(category) || Notification.CATEGORY_SERVICE.equals(category)
                || Notification.CATEGORY_SYSTEM.equals(category) || Notification.CATEGORY_STATUS.equals(category)
                || n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 36 && (n.flags & Notification.FLAG_PROMOTED_ONGOING) != 0) return true;
        if (Notification.CATEGORY_PROGRESS.equals(category) || Notification.CATEGORY_WORKOUT.equals(category)
                || Notification.CATEGORY_LOCATION_SHARING.equals(category)) {
            return true;
        }
        RankingMap rankings = getCurrentRanking();
        return rankings != null && rankings.getRanking(sbn.getKey(), ranking)
                && ranking.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT;
    }

    private boolean updateNotification(StatusBarNotification sbn) {
        if (sbn == null) return false;
        String key = sbn.getKey();
        IslandItem previous = notifications.get(key);
        Notification n = sbn.getNotification();
        if (n == null || n.visibility == Notification.VISIBILITY_SECRET
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !sbn.isOngoing()) {
            return notifications.remove(key) != null;
        }
        Bundle e = n.extras;
        boolean chronometer = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
        String kind;
        if (Notification.CATEGORY_CALL.equals(n.category)) kind = IslandItem.CALL;
        else if (Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_STOPWATCH.equals(n.category)) kind = IslandItem.TIMER;
        else if (Notification.CATEGORY_NAVIGATION.equals(n.category)) kind = IslandItem.NAVIGATION;
        else if (e.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) kind = IslandItem.PROGRESS;
        else if (chronometer && !Notification.CATEGORY_TRANSPORT.equals(n.category)) kind = IslandItem.TIMER;
        else if (live(sbn, n)) kind = Notification.CATEGORY_PROGRESS.equals(n.category)
                ? IslandItem.PROGRESS : IslandItem.ACTIVITY;
        else return notifications.remove(key) != null;

        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        String detail = text(e.getCharSequence(Notification.EXTRA_TEXT), "");
        String pkg = sbn.getPackageName();
        IslandItem.Builder item = new IslandItem.Builder(key, kind)
                .title(title.isEmpty() ? appLabel(pkg) : title)
                .subtitle(detail)
                .packageName(pkg)
                .icon(appIcon(pkg))
                .glyph(smallIcon(sbn))
                .accent(accent(n.color))
                .open(n.contentIntent);

        long now = System.currentTimeMillis();
        if (chronometer && n.when > 0) {
            item.clock(SystemClock.elapsedRealtime() + (n.when - now),
                    e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        } else if (IslandItem.TIMER.equals(kind) && n.when > now + 1_500L) {
            // Clock apps that redraw their own text often put the end time in "when".
            item.clock(SystemClock.elapsedRealtime() + (n.when - now), true);
        } else if (IslandItem.TIMER.equals(kind)) {
            // Others only rewrite "3 minutes 16 seconds" once a second. Read it, and keep the
            // previous end time when it agrees so the countdown never jitters between reposts.
            long remaining = Durations.parse(title + " " + detail);
            if (remaining >= 0) {
                long base = SystemClock.elapsedRealtime() + remaining;
                if (previous != null && previous.hasClock() && previous.countDown
                        && Math.abs(previous.clockBase - base) < 1_500L) {
                    base = previous.clockBase;
                }
                item.clock(base, true);
            }
        }
        int max = e.getInt(Notification.EXTRA_PROGRESS_MAX);
        boolean indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
        if (max > 0 || indeterminate) {
            int percent = max > 0 ? (int) Math.max(0L, Math.min(100L,
                    100L * e.getInt(Notification.EXTRA_PROGRESS) / max)) : -1;
            item.progress(percent, indeterminate && max <= 0);
        }
        if (n.actions != null) {
            int added = 0;
            for (Notification.Action action : n.actions) {
                if (added == 3) break;
                if (action == null || action.actionIntent == null || action.getRemoteInputs() != null
                        || action.isAuthenticationRequired()) continue;
                String label = text(action.title, "");
                if (label.isEmpty()) continue;
                item.action(new IslandItem.Action(label, role(label), action.actionIntent, null));
                added++;
            }
        }
        IslandItem next = item.build();
        if (next.matchesOngoingNotification(previous)) return false;
        if (previous != null) notifications.remove(key);
        if (previous == null && notifications.size() >= 24) {
            notifications.remove(notifications.keySet().iterator().next());
        }
        notifications.put(key, next);
        return true;
    }

    private static int role(String label) {
        String value = label.toLowerCase(Locale.ROOT);
        if (value.matches(".*\\b(hang ?up|end call|end|decline|reject)\\b.*")) return IslandItem.Action.END_CALL;
        if (value.matches(".*\\b(answer|accept)\\b.*")) return IslandItem.Action.ANSWER;
        if (value.matches(".*\\b(cancel|dismiss|stop|delete|reset|clear)\\b.*")) return IslandItem.Action.CANCEL;
        if (value.matches(".*\\bpause\\b.*")) return IslandItem.Action.PAUSE;
        if (value.matches(".*\\b(resume|start|continue|play)\\b.*")) return IslandItem.Action.RESUME;
        return IslandItem.Action.DEFAULT;
    }

    /** Keeps the app's color only when it reads well on black. */
    private static int accent(int color) {
        if (color == Notification.COLOR_DEFAULT || Color.alpha(color) < 200) return 0;
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] < 0.25f || hsv[2] < 0.55f) return 0;
        return color | 0xff000000;
    }

    private static String text(CharSequence value, String fallback) {
        return value == null || value.length() == 0 ? fallback
                : value.subSequence(0, Math.min(180, value.length())).toString();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException missing) {
            return "";
        }
    }

    private Drawable appIcon(String pkg) {
        if (pkg == null) return null;
        Drawable icon = appIcons.get(pkg);
        if (icon == null) {
            try {
                PackageManager pm = getPackageManager();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setPackage(pkg);
                ResolveInfo activity = pm.resolveActivity(launcher, 0);
                icon = activity != null && activity.activityInfo != null && pkg.equals(activity.activityInfo.packageName)
                        ? activity.loadIcon(pm) : pm.getApplicationIcon(pkg);
                appIcons.put(pkg, icon);
            } catch (PackageManager.NameNotFoundException missing) {
                return null;
            }
        }
        return icon;
    }

    private Drawable smallIcon(StatusBarNotification sbn) {
        Icon icon = sbn.getNotification().getSmallIcon();
        if (icon == null) return null;
        String key = icon.getType() == Icon.TYPE_RESOURCE
                ? sbn.getPackageName() + ":" + icon.getResId() : sbn.getKey();
        Drawable drawable = smallIcons.get(key);
        if (drawable == null) {
            try {
                Drawable loaded = icon.loadDrawable(this);
                if (loaded == null) return null;
                drawable = loaded.mutate();
                smallIcons.put(key, drawable);
            } catch (RuntimeException unavailable) {
                return null;
            }
        }
        return drawable;
    }

    // ---------------------------------------------------------------- media

    private void updatePlayers(List<MediaController> controllers) {
        if (!active) return;
        Map<MediaSession.Token, Session> stale = new HashMap<>(players);
        players.clear();
        if (controllers != null) {
            for (MediaController controller : controllers) {
                if (players.size() >= 6) break;
                MediaSession.Token token = controller.getSessionToken();
                Session entry = stale.remove(token);
                if (entry == null) {
                    entry = new Session(controller);
                    controller.registerCallback(entry, main);
                }
                players.put(token, entry);
            }
        }
        for (Session entry : stale.values()) entry.controller.unregisterCallback(entry);
        scheduleRender();
    }

    private static boolean playing(PlaybackState state) {
        if (state == null) return false;
        switch (state.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM:
                return true;
            default:
                return false;
        }
    }

    private final class Session extends MediaController.Callback {
        final MediaController controller;
        MediaMetadata metadata;
        PlaybackState state;
        Bitmap art;
        int tint;
        long pausedAt;

        Session(MediaController controller) {
            this.controller = controller;
            metadata = controller.getMetadata();
            state = controller.getPlaybackState();
            long updated = state == null ? 0L : state.getLastPositionUpdateTime();
            pausedAt = playing(state) ? SystemClock.elapsedRealtime()
                    : updated > 0 ? updated : Long.MIN_VALUE / 2;
            loadArt();
        }

        @Override
        public void onMetadataChanged(MediaMetadata next) {
            metadata = next;
            loadArt();
            scheduleRender();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState next) {
            if (playing(state) && !playing(next)) pausedAt = SystemClock.elapsedRealtime();
            state = next;
            scheduleRender();
        }

        @Override
        public void onSessionDestroyed() {
            players.remove(controller.getSessionToken(), this);
            controller.unregisterCallback(this);
            scheduleRender();
        }

        private void loadArt() {
            Bitmap source = null;
            if (metadata != null) {
                source = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (source == null) source = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (source == null) source = metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
            art = source == null ? null : Artwork.thumbnail(source, 160);
            tint = art == null ? 0 : Artwork.accent(art);
        }

        /** Milliseconds until a paused session leaves the island, or -1. */
        long lingers() {
            if (state == null || playing(state) || state.getState() != PlaybackState.STATE_PAUSED) return -1L;
            return PAUSED_LINGER - (SystemClock.elapsedRealtime() - pausedAt);
        }

        IslandItem item() {
            if (state == null) return null;
            boolean isPlaying = playing(state);
            if (!isPlaying && lingers() <= 0) return null;
            String title = metadata == null ? "" : text(metadata.getText(MediaMetadata.METADATA_KEY_TITLE), "");
            String artist = "";
            if (metadata != null) {
                artist = text(metadata.getText(MediaMetadata.METADATA_KEY_ARTIST), "");
                if (artist.isEmpty()) artist = text(metadata.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), "");
                if (artist.isEmpty()) artist = text(metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), "");
            }
            String pkg = controller.getPackageName();
            if (title.isEmpty()) title = appLabel(pkg);
            long duration = metadata == null ? 0L : Math.max(0L, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
            long actions = state.getActions();
            MediaController.TransportControls controls = controller.getTransportControls();
            IslandItem.Action toggle = new IslandItem.Action(isPlaying ? "Pause" : "Play",
                    isPlaying ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null, () -> {
                        if (isPlaying) controls.pause();
                        else controls.play();
                    });
            IslandItem.Action back = (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) == 0 ? null
                    : new IslandItem.Action("Previous", IslandItem.Action.DEFAULT, null, controls::skipToPrevious);
            IslandItem.Action forward = (actions & PlaybackState.ACTION_SKIP_TO_NEXT) == 0 ? null
                    : new IslandItem.Action("Next", IslandItem.Action.DEFAULT, null, controls::skipToNext);
            PendingIntent open = controller.getSessionActivity();
            return new IslandItem.Builder("media:" + pkg + ":" + controller.getSessionToken().hashCode(),
                    IslandItem.MEDIA)
                    .title(title)
                    .subtitle(artist)
                    .packageName(pkg)
                    .icon(appIcon(pkg))
                    .artwork(art)
                    .accent(tint)
                    .open(open)
                    .media(isPlaying, duration, state.getPosition(), state.getLastPositionUpdateTime(),
                            state.getPlaybackSpeed() == 0f ? 1f : state.getPlaybackSpeed())
                    .controls(back, toggle, forward)
                    .build();
        }
    }

    // ---------------------------------------------------------------- system events

    private void showCharge() {
        int level = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        charge = new IslandItem.Builder("charging", IslandItem.CHARGING)
                .title("Charging")
                .subtitle(level >= 0 && level <= 100 ? level + "%" : "")
                .level(level >= 0 && level <= 100 ? level : -1)
                .build();
        main.removeCallbacks(clearCharge);
        main.postDelayed(clearCharge, TRANSIENT);
        scheduleRender();
    }

    private void showRinger(int mode) {
        String title;
        int color;
        if (mode == AudioManager.RINGER_MODE_SILENT) {
            title = "Silent";
            color = 0xffff453a;
        } else if (mode == AudioManager.RINGER_MODE_VIBRATE) {
            title = "Vibrate";
            color = 0xffff9f0a;
        } else if (mode == AudioManager.RINGER_MODE_NORMAL) {
            title = "Ring";
            color = 0xffffffff;
        } else {
            return;
        }
        // A new id each time replays the bell animation.
        ringer = new IslandItem.Builder("ringer:" + SystemClock.elapsedRealtime(), IslandItem.RINGER)
                .title(title)
                .accent(color)
                .level(mode)
                .build();
        main.removeCallbacks(clearRinger);
        main.postDelayed(clearRinger, TRANSIENT);
        scheduleRender();
    }

    // ---------------------------------------------------------------- publishing

    private void checkRenderer() {
        if (active) Recovery.check(this);
    }

    private void scheduleRender() {
        if (active && !main.hasCallbacks(render)) main.post(render);
    }

    private void renderNow() {
        if (!canPresent()) {
            refresh();
            return;
        }
        List<IslandItem> items = new ArrayList<>(notifications.values());
        if (alert != null) items.add(alert);
        if (charge != null) items.add(charge);
        if (ringer != null) items.add(ringer);
        IslandItem headphone = headphones.current();
        if (headphone != null) items.add(headphone);
        long expiry = Long.MAX_VALUE;
        for (Session session : players.values()) {
            IslandItem item = session.item();
            if (item == null) continue;
            items.add(item);
            long lingers = session.lingers();
            if (lingers > 0) expiry = Math.min(expiry, lingers);
        }
        items.sort((a, b) -> Integer.compare(priority(a.kind), priority(b.kind)));
        IslandHub.publish(items, true);
        main.removeCallbacks(expire);
        if (expiry != Long.MAX_VALUE) main.postDelayed(expire, expiry + 50L);
    }

    private static int priority(String kind) {
        switch (kind) {
            case IslandItem.CALL: return 0;
            case IslandItem.ALERT:
            case IslandItem.RINGER:
            case IslandItem.CHARGING:
            case IslandItem.HEADPHONES: return 1;
            case IslandItem.NAVIGATION: return 2;
            case IslandItem.TIMER: return 3;
            case IslandItem.MEDIA: return 4;
            case IslandItem.PROGRESS: return 5;
            default: return 6;
        }
    }

    private void detach() {
        if (connected != this) return;
        connected = null;
        active = false;
        stopSources();
        preferences.unregisterOnSharedPreferenceChangeListener(preferencesChanged);
        unregisterReceiver(receiver);
    }

    @Override
    public void onListenerDisconnected() {
        detach();
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        detach();
        super.onDestroy();
    }
}
