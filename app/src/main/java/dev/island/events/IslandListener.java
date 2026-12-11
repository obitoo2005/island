package dev.island.events;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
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
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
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
import java.util.Map;

import dev.island.HeadphoneConnections;
import dev.island.IslandHub;
import dev.island.PrivacyMonitor;
import dev.island.Recovery;
import dev.island.TorchController;
import dev.island.ui.IslandItem;
import dev.island.ui.IslandStateController;

/** Finds live activities in ongoing notifications, media sessions, privacy monitors, and system events. */
public final class IslandListener extends NotificationListenerService
        implements NotificationExtractor.IconProvider, NotificationExtractor.AlertCallbacks {
    private static final long PAUSED_LINGER = 180_000L;
    private static final long TRANSIENT_MS = 2_200L;
    private static final long ALERT_TIME_MS = 3_000L;
    private static final int LOW_BATTERY_THRESHOLD = 20;
    private static final int LOW_BATTERY_REARM = 25;
    private static IslandListener connected;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, IslandItem> notifications = new LinkedHashMap<>();
    private final Map<String, Long> firstSeenByKey = new HashMap<>();
    private final Map<MediaSession.Token, Session> players = new LinkedHashMap<>();
    private final LruCache<String, Drawable> appIcons = new LruCache<>(16);
    private final LruCache<String, Drawable> smallIcons = new LruCache<>(24);
    private final LinkedHashSet<String> alertedKeys = new LinkedHashSet<>();
    private final Runnable render = this::renderNow;
    // Separate from render: scheduleRender skips posting while render is queued, so a pending
    // expiry must never look like a pending render.
    private final Runnable expire = this::renderNow;
    private final Runnable checkRenderer = this::checkRenderer;
    private final Runnable clearCharge = () -> { charge = null; scheduleRender(); };
    private final Runnable clearLowBattery = () -> { lowBattery = null; scheduleRender(); };
    private final Runnable clearRinger = () -> { ringer = null; scheduleRender(); };
    private final Runnable clearAlert = this::clearAlert;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesChanged =
            (preferences, key) -> refreshIfConnected();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::updatePlayers;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                lowBatteryNotified = false;
                clearLowBattery.run();
                if (active) showCharge();
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                clearCharge.run();
            } else if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                if (!isInitialStickyBroadcast()) {
                    handleBatteryChanged(intent);
                }
            } else if (Intent.ACTION_BATTERY_LOW.equals(action)) {
                if (active && !lowBatteryNotified) {
                    int lvl = getSystemService(BatteryManager.class)
                            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    showLowBattery(lvl >= 0 && lvl <= 100 ? lvl : 15);
                }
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
    private PrivacyMonitor privacy;
    private NotificationExtractor extractor;
    private LauncherApps launcherApps;
    private TorchController torch;
    private IslandItem charge;
    private IslandItem lowBattery;
    private IslandItem ringer;
    private IslandItem alert;
    private IslandItem flashlight;
    private String alertKey;
    private SharedPreferences preferences;
    private boolean active;
    private boolean observingSessions;
    private boolean lowBatteryNotified;

    public static void refreshIfConnected() {
        if (connected != null) {
            connected.refresh();
        }
    }

    /** Asks Android to rebind the NotificationListenerService when permission is granted but disconnected. */
    public static void ensureBound(Context context) {
        if (connected != null) {
            return;
        }
        try {
            requestRebind(new ComponentName(context, IslandListener.class));
        } catch (RuntimeException ignored) {
            // Permission may not be granted yet.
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
        privacy = new PrivacyMonitor(this, this::onPrivacyChanged);
        extractor = new NotificationExtractor(this, this);
        launcherApps = getSystemService(LauncherApps.class);
        torch = new TorchController(this, this::onTorchChanged);

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_BATTERY_LOW);
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
        refresh();
    }

    private boolean canPresent() {
        if (connected != this || !preferences.getBoolean("enabled", false)) {
            return false;
        }
        PowerManager power = getSystemService(PowerManager.class);
        if (power == null || !power.isInteractive()) {
            return false;
        }
        if (preferences.getBoolean("lockscreen", false)) {
            return true;
        }
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        return keyguard == null || !keyguard.isKeyguardLocked();
    }

    private boolean isKeyguardLocked() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked();
    }

    private void refresh() {
        PowerManager power = getSystemService(PowerManager.class);
        IslandHub.setInteractive(power != null && power.isInteractive());

        boolean wanted = canPresent();
        if (wanted == active) {
            if (active) {
                syncPrivacyWatcher();
                recomputeNotificationsForLockState();
                scheduleRender();
            }
            return;
        }
        active = wanted;
        main.removeCallbacks(checkRenderer);
        if (!active) {
            stopSources();
            return;
        }
        main.postDelayed(checkRenderer, 6_000L);
        try {
            StatusBarNotification[] snapshot = getActiveNotifications();
            if (snapshot != null) {
                for (StatusBarNotification notification : snapshot) {
                    updateNotification(notification, getCurrentRanking());
                    rememberAlerted(notification.getKey());
                }
            }
            ComponentName listener = new ComponentName(this, IslandListener.class);
            media.addOnActiveSessionsChangedListener(sessionsChanged, listener, main);
            observingSessions = true;
            updatePlayers(media.getActiveSessions(listener));
        } catch (SecurityException disconnected) {
            // Notification access revoked concurrently.
        }
        headphones.setWatching(true);
        syncPrivacyWatcher();
        syncTorchWatcher();
        scheduleRender();
    }

    private void syncTorchWatcher() {
        if (torch != null) {
            torch.setWatching(active);
        }
    }

    private void syncPrivacyWatcher() {
        if (privacy == null) return;
        boolean watch = active && preferences.getBoolean("privacy_dots", true);
        privacy.setWatching(watch);
        IslandHub.setPrivacy(watch && privacy.cameraActive(), watch && privacy.micActive());
    }

    private void onPrivacyChanged() {
        boolean watch = active && preferences.getBoolean("privacy_dots", true);
        IslandHub.setPrivacy(watch && privacy.cameraActive(), watch && privacy.micActive());
    }

    private void onTorchChanged(boolean available, boolean on, int level, int maxLevel) {
        if (privacy != null) {
            // The torch keeps the camera device busy, but that is not camera capture; never let it
            // light the green privacy dot.
            privacy.setTorchCamera(on && torch != null ? torch.cameraId() : null);
        }
        if (!on) {
            if (flashlight != null) {
                flashlight = null;
                scheduleRender();
            }
            return;
        }
        boolean bright = maxLevel > 1;
        flashlight = new IslandItem.Builder("flashlight", IslandItem.FLASHLIGHT)
                .relevance(IslandItem.PRIORITY_MEDIA + 50)
                .title("Flashlight")
                .subtitle(bright ? "Brightness" : "On")
                .accent(0xffffd60a)
                .torch(true, level, maxLevel, this::onTorchLevel)
                .action(new IslandItem.Action("Turn off", IslandItem.Action.CANCEL, null,
                        () -> { if (torch != null) torch.setEnabled(false); }))
                .controls(null, new IslandItem.Action("Power", IslandItem.Action.DEFAULT, null,
                        () -> { if (torch != null) torch.toggle(); }), null)
                .build();
        scheduleRender();
    }

    private void onTorchLevel(int level, boolean commit) {
        if (torch != null) {
            torch.setLevel(level);
        }
    }

    private void recomputeNotificationsForLockState() {
        try {
            StatusBarNotification[] snapshot = getActiveNotifications();
            if (snapshot != null) {
                RankingMap map = getCurrentRanking();
                for (StatusBarNotification sbn : snapshot) {
                    updateNotification(sbn, map);
                }
            }
        } catch (SecurityException ignored) {
            // Listener disconnected.
        }
    }

    private void stopSources() {
        main.removeCallbacks(render);
        main.removeCallbacks(expire);
        main.removeCallbacks(clearCharge);
        main.removeCallbacks(clearLowBattery);
        main.removeCallbacks(clearRinger);
        main.removeCallbacks(clearAlert);
        charge = null;
        lowBattery = null;
        ringer = null;
        alert = null;
        alertKey = null;
        flashlight = null;
        if (torch != null) torch.setWatching(false);
        if (headphones != null) headphones.setWatching(false);
        if (privacy != null) {
            privacy.setWatching(false);
            privacy.setTorchCamera(null);
        }
        IslandHub.setPrivacy(false, false);
        if (observingSessions) {
            media.removeOnActiveSessionsChangedListener(sessionsChanged);
            observingSessions = false;
        }
        for (Session player : players.values()) {
            player.controller.unregisterCallback(player);
        }
        players.clear();
        notifications.clear();
        IslandHub.publish(Collections.emptyList(), false);
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void onNotificationPosted(StatusBarNotification notification, RankingMap rankings) {
        if (!active || notification == null) {
            return;
        }
        boolean changed = updateNotification(notification, rankings);
        if (preferences.getBoolean("notification_drop", false)) {
            IslandItem nextAlert = extractor.extractAlert(notification, rankings, alertedKeys,
                    isKeyguardLocked(), this);
            if (nextAlert != null) {
                alert = nextAlert;
                alertKey = notification.getKey();
                rememberAlerted(alertKey);
                main.removeCallbacks(clearAlert);
                main.postDelayed(clearAlert, ALERT_TIME_MS);
                changed = true;
            }
        }
        if (changed) {
            scheduleRender();
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        removeNotification(notification);
    }

    /**
     * Android 14+ reports why a notification left the shade. Only evict the island activity for
     * real dismissals (swipe, clear-all, app cancel, timeout) so unrelated transient reasons such
     * as a click or package suspend do not tear down a still-valid live card.
     */
    @Override
    public void onNotificationRemoved(StatusBarNotification notification, RankingMap rankings,
            int reason) {
        if (NotificationRemoval.shouldEvict(reason)) {
            removeNotification(notification);
        }
    }

    private void removeNotification(StatusBarNotification notification) {
        if (notification == null) {
            return;
        }
        String key = notification.getKey();
        alertedKeys.remove(key);
        firstSeenByKey.remove(key);
        boolean changed = notifications.remove(key) != null;
        if (key.equals(alertKey)) {
            main.removeCallbacks(clearAlert);
            alert = null;
            alertKey = null;
            changed = true;
        }
        if (changed) {
            scheduleRender();
        }
    }

    private boolean updateNotification(StatusBarNotification sbn, RankingMap rankings) {
        if (sbn == null) {
            return false;
        }
        String key = sbn.getKey();
        IslandItem previous = notifications.get(key);
        long nowElapsed = SystemClock.elapsedRealtime();
        long firstSeen = firstSeenByKey.containsKey(key) ? firstSeenByKey.get(key) : nowElapsed;

        IslandItem next = extractor.extractOngoing(sbn, rankings, previous, firstSeen, isKeyguardLocked());
        if (next == null) {
            firstSeenByKey.remove(key);
            return notifications.remove(key) != null;
        }
        if (IslandStateController.isExpired(next, nowElapsed)) {
            return notifications.remove(key) != null;
        }
        firstSeenByKey.put(key, firstSeen);
        if (next.matchesOngoingNotification(previous)) {
            return false;
        }
        if (previous != null) {
            notifications.remove(key);
        }
        if (previous == null && notifications.size() >= 24) {
            String evicted = notifications.keySet().iterator().next();
            notifications.remove(evicted);
            firstSeenByKey.remove(evicted);
        }
        notifications.put(key, next);
        return true;
    }

    @Override
    public void onOpenAlert(String alertId, String notificationKey, boolean autoCancel) {
        if (autoCancel) {
            try {
                cancelNotification(notificationKey);
            } catch (SecurityException ignored) {
                // Listener access changed.
            }
        }
        onDismissAlert(alertId);
    }

    @Override
    public void onDismissAlert(String alertId) {
        if (alert != null && alert.id.equals(alertId)) {
            clearAlert();
        }
    }

    private void clearAlert() {
        main.removeCallbacks(clearAlert);
        if (alert == null) {
            return;
        }
        alert = null;
        alertKey = null;
        scheduleRender();
    }

    private void rememberAlerted(String key) {
        alertedKeys.remove(key);
        alertedKeys.add(key);
        if (alertedKeys.size() > 64) {
            Iterator<String> oldest = alertedKeys.iterator();
            oldest.next();
            oldest.remove();
        }
    }

    @Override
    public String appLabel(String pkg, UserHandle user) {
        if (pkg == null) {
            return "";
        }
        if (user == null) {
            user = Process.myUserHandle();
        }
        PackageManager pm = getPackageManager();
        try {
            ApplicationInfo info = launcherApps == null
                    ? pm.getApplicationInfo(pkg, 0) : launcherApps.getApplicationInfo(pkg, 0, user);
            return info == null ? "" : info.loadLabel(pm).toString();
        } catch (PackageManager.NameNotFoundException missing) {
            return "";
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    @Override
    public Drawable appIcon(String pkg, UserHandle user) {
        if (pkg == null) {
            return null;
        }
        if (user == null) {
            user = Process.myUserHandle();
        }
        String key = pkg + "@" + user.hashCode();
        Drawable icon = appIcons.get(key);
        if (icon == null) {
            try {
                PackageManager pm = getPackageManager();
                if (launcherApps != null) {
                    // LauncherApps resolves the correct icon for the notification's profile,
                    // including work profile apps whose personal twin has different artwork.
                    ApplicationInfo info = launcherApps.getApplicationInfo(pkg, 0, user);
                    icon = info == null ? null : info.loadIcon(pm);
                } else {
                    Intent launcher = new Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
                    ResolveInfo resolved = pm.resolveActivity(launcher, 0);
                    icon = resolved != null && resolved.activityInfo != null
                            && pkg.equals(resolved.activityInfo.packageName)
                            ? resolved.loadIcon(pm) : pm.getApplicationIcon(pkg);
                }
                if (icon != null) {
                    appIcons.put(key, icon);
                }
            } catch (PackageManager.NameNotFoundException missing) {
                return null;
            } catch (RuntimeException unavailable) {
                return null;
            }
        }
        return icon;
    }

    @Override
    public Drawable smallIcon(StatusBarNotification sbn) {
        Icon icon = sbn.getNotification().getSmallIcon();
        if (icon == null) {
            return null;
        }
        UserHandle user = sbn.getUser();
        String key = (icon.getType() == Icon.TYPE_RESOURCE
                ? sbn.getPackageName() + ":" + icon.getResId() : sbn.getKey())
                + "@" + (user == null ? 0 : user.hashCode());
        Drawable drawable = smallIcons.get(key);
        if (drawable == null) {
            try {
                Drawable loaded = icon.loadDrawable(this);
                if (loaded == null) {
                    return null;
                }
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
        for (Session entry : stale.values()) {
            entry.controller.unregisterCallback(entry);
        }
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

    private void openOutputSwitcher() {
        Intent panel = new Intent(Settings.Panel.ACTION_VOLUME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(panel);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // Fallback silently on restricted OEM builds.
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
            if (playing(state) && !playing(next)) {
                pausedAt = SystemClock.elapsedRealtime();
            }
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

        long lingers() {
            if (state == null || playing(state) || state.getState() != PlaybackState.STATE_PAUSED) return -1L;
            return PAUSED_LINGER - (SystemClock.elapsedRealtime() - pausedAt);
        }

        IslandItem item() {
            if (state == null) return null;
            boolean isPlaying = playing(state);
            if (!isPlaying && lingers() <= 0) return null;
            String title = metadata == null ? ""
                    : NotificationExtractor.text(metadata.getText(MediaMetadata.METADATA_KEY_TITLE), "");
            String artist = "";
            if (metadata != null) {
                artist = NotificationExtractor.text(metadata.getText(MediaMetadata.METADATA_KEY_ARTIST), "");
                if (artist.isEmpty()) {
                    artist = NotificationExtractor.text(metadata.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), "");
                }
                if (artist.isEmpty()) {
                    artist = NotificationExtractor.text(metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), "");
                }
            }
            String pkg = controller.getPackageName();
            if (title.isEmpty()) title = appLabel(pkg, Process.myUserHandle());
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
            IslandItem.SeekListener seek = (actions & PlaybackState.ACTION_SEEK_TO) != 0 && duration > 0
                    ? controls::seekTo : null;
            PendingIntent open = controller.getSessionActivity();
            return new IslandItem.Builder("media:" + pkg + ":" + controller.getSessionToken().hashCode(),
                    IslandItem.MEDIA)
                    .relevance(IslandItem.PRIORITY_MEDIA)
                    .title(title)
                    .subtitle(artist)
                    .packageName(pkg)
                    .icon(appIcon(pkg, Process.myUserHandle()))
                    .artwork(art)
                    .accent(tint)
                    .open(open)
                    .media(isPlaying, duration, state.getPosition(), state.getLastPositionUpdateTime(),
                            state.getPlaybackSpeed() == 0f ? 1f : state.getPlaybackSpeed())
                    .controls(back, toggle, forward)
                    .seek(seek)
                    .audioOutput(headphones.activeRouteLabel(), IslandListener.this::openOutputSwitcher)
                    .build();
        }
    }

    // ---------------------------------------------------------------- system events

    private void handleBatteryChanged(Intent intent) {
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        boolean charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING;
        int raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (raw < 0 || scale <= 0) return;
        int pct = Math.max(0, Math.min(100, raw * 100 / scale));
        if (charging || pct >= LOW_BATTERY_REARM) {
            lowBatteryNotified = false;
            clearLowBattery.run();
            return;
        }
        if (active && pct < LOW_BATTERY_THRESHOLD && !lowBatteryNotified) {
            showLowBattery(pct);
        }
    }

    private void showCharge() {
        int level = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        charge = new IslandItem.Builder("charging", IslandItem.CHARGING)
                .relevance(IslandItem.PRIORITY_TRANSIENT)
                .title("Charging")
                .subtitle(level >= 0 && level <= 100 ? level + "%" : "")
                .level(level >= 0 && level <= 100 ? level : -1)
                .build();
        main.removeCallbacks(clearCharge);
        main.postDelayed(clearCharge, TRANSIENT_MS);
        scheduleRender();
    }

    private void showLowBattery(int level) {
        lowBatteryNotified = true;
        lowBattery = new IslandItem.Builder("low_battery", IslandItem.LOW_BATTERY)
                .relevance(IslandItem.PRIORITY_TRANSIENT + 10)
                .title("Low Battery")
                .subtitle(level + "% remaining")
                .level(level)
                .accent(0xffff453a)
                .build();
        main.removeCallbacks(clearLowBattery);
        main.postDelayed(clearLowBattery, TRANSIENT_MS);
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
        ringer = new IslandItem.Builder("ringer:" + SystemClock.elapsedRealtime(), IslandItem.RINGER)
                .relevance(IslandItem.PRIORITY_TRANSIENT)
                .title(title)
                .accent(color)
                .level(mode)
                .build();
        main.removeCallbacks(clearRinger);
        main.postDelayed(clearRinger, TRANSIENT_MS);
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
        long nowElapsed = SystemClock.elapsedRealtime();
        List<IslandItem> items = new ArrayList<>(notifications.size() + players.size() + 4);
        Iterator<Map.Entry<String, IslandItem>> notifIt = notifications.entrySet().iterator();
        while (notifIt.hasNext()) {
            Map.Entry<String, IslandItem> entry = notifIt.next();
            if (IslandStateController.isExpired(entry.getValue(), nowElapsed)) {
                notifIt.remove();
                firstSeenByKey.remove(entry.getKey());
            } else {
                items.add(entry.getValue());
            }
        }
        if (alert != null) items.add(alert);
        if (lowBattery != null) items.add(lowBattery);
        if (charge != null) items.add(charge);
        if (ringer != null) items.add(ringer);
        if (flashlight != null) items.add(flashlight);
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
        for (IslandItem item : items) {
            if (!IslandItem.MEDIA.equals(item.kind) && !item.isTransient() && item.firstSeenElapsed > 0) {
                long capLeft = IslandStateController.MAX_LIVE_AGE_MS - Math.max(0L, nowElapsed - item.firstSeenElapsed);
                if (capLeft > 0) expiry = Math.min(expiry, capLeft);
            }
        }
        items.sort((a, b) -> Integer.compare(b.relevanceScore, a.relevanceScore));
        IslandHub.publish(items, true);
        main.removeCallbacks(expire);
        if (expiry != Long.MAX_VALUE) main.postDelayed(expire, expiry + 50L);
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
