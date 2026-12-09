package dev.island.events;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
    private static IslandListener connected;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, IslandItem> notifications = new LinkedHashMap<>();
    private final Map<MediaSession.Token, Session> players = new LinkedHashMap<>();
    private final LruCache<String, Drawable> appIcons = new LruCache<>(16);
    private final LruCache<String, Drawable> smallIcons = new LruCache<>(24);
    private final Runnable render = this::renderNow;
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
                for (StatusBarNotification notification : snapshot) updateNotification(notification);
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
    public void onNotificationPosted(StatusBarNotification notification) {
        if (active && updateNotification(notification)) scheduleRender();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        if (notification != null && notifications.remove(notification.getKey()) != null) scheduleRender();
    }

    private boolean updateNotification(StatusBarNotification sbn) {
        if (sbn == null) return false;
        IslandItem previous = notifications.remove(sbn.getKey());
        Notification n = sbn.getNotification();
        if (n == null || n.visibility == Notification.VISIBILITY_SECRET
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !sbn.isOngoing()) {
            return previous != null;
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
        else return previous != null;

        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        String detail = text(e.getCharSequence(Notification.EXTRA_TEXT), "");
        String pkg = sbn.getPackageName();
        IslandItem.Builder item = new IslandItem.Builder(sbn.getKey(), kind)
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
        if (notifications.size() >= 24) notifications.remove(notifications.keySet().iterator().next());
        notifications.put(sbn.getKey(), item.build());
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
                icon = getPackageManager().getApplicationIcon(pkg);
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
            case IslandItem.RINGER:
            case IslandItem.CHARGING:
            case IslandItem.HEADPHONES: return 1;
            case IslandItem.NAVIGATION: return 2;
            case IslandItem.TIMER: return 3;
            case IslandItem.MEDIA: return 4;
            default: return 5;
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
