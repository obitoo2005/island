package dev.island.events;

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
import android.media.MediaRouter;
import android.media.Rating;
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
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.island.Compat;
import dev.island.IslandConfig;
import dev.island.PrivacySchedule;
import dev.island.ActivityRules;
import dev.island.Diagnostics;
import dev.island.Diagnostics.Reason;
import dev.island.R;
import dev.island.AlertStyle;
import dev.island.HeadphoneConnections;
import dev.island.IslandHub;
import dev.island.Recovery;
import dev.island.ui.IslandItem;

/** Finds live activities in ongoing notifications, media sessions and system events. */
public final class IslandListener extends NotificationListenerService {
    private static final long TRANSIENT = 3_000L;
    private static IslandListener connected;
    static IslandListener available() {
        IslandListener l=connected;
        if(l==null||!l.active||!l.canPresent())return null;
        return l.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                new android.content.ComponentName(l,IslandListener.class))?l:null;
    }
    boolean allowed(StatusBarNotification s){
        String pkg=s.getPackageName();
        Notification n=s.getNotification();
        int rank=rankOf(s.getKey(),getCurrentRanking());
        return n!=null && rank>=0 && (rank&1)==0 && (rank>>4)>0
                && n.visibility!=Notification.VISIBILITY_SECRET && (n.flags&Notification.FLAG_GROUP_SUMMARY)==0
                && !pkg.equals(getPackageName()) && !IslandConfig.blocked(preferences,pkg)
                && IslandConfig.style(preferences,pkg)!=AlertStyle.OFF && IslandConfig.mode(preferences)!=0;
    }
    boolean isMessage(StatusBarNotification s){return message(s.getNotification(),rankOf(s.getKey(),getCurrentRanking()));}
    boolean visibleText(String pkg){
        return !Redaction.paymentApp(pkg)&&IslandConfig.style(preferences,pkg).previews(preferences.getBoolean("previews",true));
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArtworkLoader images = new ArtworkLoader(main);
    private final Map<String, IslandItem> notifications = new LinkedHashMap<>();
    private final Map<MediaSession.Token, Session> players = new LinkedHashMap<>();
    private long sessionNumber;
    public static boolean mediaPlaying(String pkg) {
        IslandListener l=connected;
        if(l==null || !l.active || pkg==null || IslandConfig.blocked(l.preferences,pkg))return false;
        for(Session s:l.players.values())
            if(pkg.equals(s.controller.getPackageName()) && playing(s.state))return true;
        return false;
    }
    private MediaSession.Token preferredPlayer;
    List<MediaController> controllers(){
        List<MediaController> result=new ArrayList<>();
        for(Session session:players.values())if(IslandConfig.activityEnabled(preferences,session.controller.getPackageName(),IslandItem.MEDIA))result.add(session.controller);
        return result;
    }
    void choosePlayer(MediaController controller){
        preferredPlayer=controller==null?null:controller.getSessionToken();scheduleRender();
    }
    private final LruCache<String, Drawable> appIcons = new LruCache<>(16);
    private final LruCache<String, Drawable> smallIcons = new LruCache<>(24);
    private final Runnable render = this::renderNow;
    private final Ranking ranking = new Ranking();
    private final Map<String, Integer> lastRanks = new HashMap<>();
    private final HashSet<String> dirtyRanks = new HashSet<>();
    private final AlertQueue<IslandItem> alerts = new AlertQueue<>();
    private final Runnable alertExpiry = this::renderNow;
    // Separate from render: scheduleRender skips posting while render is queued, so a pending
    // expiry must never look like a pending render.
    private final Runnable expire = this::renderNow;
    private final Runnable checkRenderer = this::checkRenderer;
    private final Runnable clearCharge = () -> { charge = null; scheduleRender(); };
    private final Runnable clearRinger = () -> { ringer = null; scheduleRender(); };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesChanged =
            (prefs, key) -> {
                if (IslandConfig.geometry(key) || IslandConfig.lockGeometry(key)) return;
                if (Diagnostics.KEY.equals(key)) Diagnostics.setEnabled(prefs.getBoolean(key, false));
                if ("media_actions".equals(key) || "output".equals(key) || ActivityRules.affectsCards(key)) {
                    for (Session session : players.values()) session.invalidate();
                }
                if (ActivityRules.affectsCards(key)) {
                    // Dismiss visible cards without forgetting which posts were already seen.
                    alerts.clearCards();
                    main.removeCallbacks(alertExpiry);
                    notifications.clear();
                    if (this.active && canPresent()) {
                        // Drop content immediately. Rebuild once even when a profile changes many keys.
                        IslandHub.publish(Collections.emptyList(), false);
                        main.removeCallbacks(this.reloadRules);
                        main.post(this.reloadRules);
                    }
                }
                refresh();
            };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            controllers -> updatePlayers(controllers, false);
    private final Runnable retryMedia = this::syncMedia;
    private final Runnable mediaHint = this::syncMedia;
    private final MediaWatch mediaWatch = new MediaWatch(new MediaWatch.Source() {
        @Override public void subscribe() {
            media.addOnActiveSessionsChangedListener(sessionsChanged, listenerName, main);
        }
        @Override public void read() {
            updatePlayers(media.getActiveSessions(listenerName), true);
        }
        @Override public void unsubscribe() {
            media.removeOnActiveSessionsChangedListener(sessionsChanged);
        }
    });
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            long receivedAt = System.currentTimeMillis();
            String action = intent.getAction();
            if (Intent.ACTION_TIME_TICK.equals(action) && !preferences.getBoolean(PrivacySchedule.ENABLED, false)) return;
            if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                dev.island.IslandService.wake(context, Intent.ACTION_USER_PRESENT.equals(action));
            }
            if (Intent.ACTION_SCREEN_OFF.equals(action)) LifecycleTrace.note(context, "listener: screen off", active);
            else if (Intent.ACTION_SCREEN_ON.equals(action)) LifecycleTrace.note(context, "listener: screen on", active);
            else if (Intent.ACTION_USER_PRESENT.equals(action)) LifecycleTrace.note(context, "listener: user present", active);
            if (Intent.ACTION_TIME_CHANGED.equals(action)) {
                // StatusBarNotification.getPostTime() follows the wall clock.
                alertStart = System.currentTimeMillis();
                refresh();
            } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                // A delayed OFF must not tear down the newer unlocked session.
                // Keep the Android 12 recovery path below if power changes mid-pause.
                if (canPresent()) {
                    if (!active) refresh();
                    return;
                }
                if (active) {
                    long since = alertStart;
                    Map<String, Long> pending = alerts.pendingPosts();
                    active = false;
                    main.removeCallbacks(checkRenderer);
                    pause(receivedAt);
                    stopSources();
                    if (canPresent()) {
                        // Android 12 can deliver SCREEN_OFF seconds late, after the device has
                        // already woken and been unlocked again. The content is still dropped
                        // above. Resume now and restore what was posted since that unlock,
                        // at most ten seconds back, because the user was present for it.
                        LifecycleTrace.note(context, "listener: late screen off", false);
                        long cutoff = System.currentTimeMillis() - 10_000L;
                        pausedAt = Math.max(since, cutoff);
                        // An alert delivered immediately after unlock can predate alertStart
                        // when resume raced its delivery. Preserve only the exact queued posts.
                        pending.values().removeIf(time -> time < cutoff);
                        latePending.putAll(pending);
                        refresh();
                    }
                }
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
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
    private SystemEvents system;
    private IslandItem charge;
    private IslandItem ringer;
    private SharedPreferences preferences;
    private boolean active;
    private long alertStart;
    /** A post that itself resumed a paused listener, so it is new rather than in flight. */
    private String freshKey;
    /**
     * When the listener last paused for the lock, or -1 after a fresh connection. Posts made
     * since then that were not delivered while the phone was locked reached Android after the
     * unlock, even when the unlock broadcast reaches the listener later, so they are new.
     */
    private long pausedAt = -1;
    /** Posts delivered while paused and locked, by key, with their post times: the user was away. */
    private final Map<String, Long> latePending = new java.util.HashMap<>();
    private final Map<String, Long> awayPosts = new java.util.HashMap<>();
    /** Posts shown from the resume snapshot, so their own delivery does not show them twice. */
    private final Map<String, Long> resumeShown = new java.util.HashMap<>();
    private ComponentName listenerName;

    public static void refreshIfConnected() {
        if (connected != null) {
            connected.refresh();
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        LifecycleTrace.note(this, "listener: connected", active);
        if (connected == this) {
            refresh();
            return;
        }
        connected = this;
        preferences = getSharedPreferences("island", MODE_PRIVATE);
        Diagnostics.setEnabled(preferences.getBoolean(Diagnostics.KEY, false));
        preferences.registerOnSharedPreferenceChangeListener(preferencesChanged);
        media = getSystemService(MediaSessionManager.class);
        listenerName = new ComponentName(this, IslandListener.class);
        system = new SystemEvents(this, preferences, main, this::scheduleRender);
        headphones = new HeadphoneConnections(this, () -> {
            if (preferences.getBoolean("output", false)) {
                for (Session session : players.values()) session.invalidate();
            }
            scheduleRender();
        });
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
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

    public static boolean connected() { return connected != null; }

    public static boolean mediaConnected() {
        return connected != null && connected.mediaWatch.ready();
    }

    public static void retryConnections(Context context) {
        if (connected == null) {
            reconnect(context);
        } else if (connected.active && connected.canPresent()) {
            connected.mediaWatch.stop();
            connected.syncMedia();
        } else {
            connected.refresh();
        }
    }

    public static void reconnect(Context c) {
        ComponentName name = new ComponentName(c, IslandListener.class);
        try {
            if (connected == null && IslandConfig.prefs(c).getBoolean("enabled", false)
                    && c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(name)) {
                requestRebind(name);
            }
        } catch (RuntimeException ignored) {
            // A grant may be revoked while the service disconnects.
        }
    }

    private boolean canPresent() {
        return connected == this && preferences.getBoolean("enabled", false)
                && !dev.island.Editions.yielding(this)
                && !IslandConfig.privateSharing(this) && IslandConfig.unlocked(this);
    }

    private void refresh() {
        // Android 12 may already be interactive again by the time we finish
        // unsubscribing. A post during that work belongs to the next session.
        long checkedAt = System.currentTimeMillis();
        boolean wanted = canPresent();
        // SCREEN_ON and USER_PRESENT explicitly arm settling. Repeated time ticks
        // on a stationary lock screen must not start another transition window.
        if (!wanted && active && connected == this) KeyguardSettle.awaitUnlock(this);
        if (wanted == active) {
            if (active) scheduleRender();
            return;
        }
        LifecycleTrace.note(this, wanted ? "listener: resumed" : "listener: paused", wanted);
        active = wanted;
        main.removeCallbacks(checkRenderer);
        if (!active) {
            pause(checkedAt);
            stopSources();
            // No broadcast is guaranteed to follow a rapid power reversal.
            if (canPresent()) main.post(IslandListener::refreshIfConnected);
            return;
        }
        alertStart = System.currentTimeMillis();
        resumeShown.clear();
        // Give a restarting accessibility service a moment to reconnect before prompting.
        main.postDelayed(checkRenderer, 6_000L);
        try {
            reconcile(getCurrentRanking(), true);
        } catch (SecurityException disconnected) {
            // Ranking access and media access can become available independently.
        }
        syncMedia();
        headphones.setWatching(true);
        system.setWatching(true);
        dev.island.Advanced.watch(true, this::scheduleRender);
        scheduleRender();
    }

    /** Starts a pause for the lock: from now, posts delivered while locked are the user's to miss. */
    private void pause(long boundary) {
        pausedAt = boundary;
        awayPosts.clear();
        latePending.clear();
        resumeShown.clear();
    }

    /** True for a post the user was not present for: delivered while locked, or made before the pause. */
    private boolean postedWhileAway(StatusBarNotification sbn) {
        long time = sbn.getPostTime();
        if (pausedAt < 0) return time < alertStart;
        Long pending = latePending.get(sbn.getKey());
        if (pending != null && pending == time) return false;
        Long away = awayPosts.get(sbn.getKey());
        return time < pausedAt || away != null && away == time;
    }

    private void stopSources() {
        LivePanel.invalidatePosts(true);
        dev.island.IslandService.playbackChanged();
        main.removeCallbacks(render);
        main.removeCallbacks(expire);
        main.removeCallbacks(alertExpiry);
        main.removeCallbacks(reconcileRanking);
        main.removeCallbacks(reloadRules);
        lastRanks.clear();
        dirtyRanks.clear();
        Diagnostics.clear();
        images.clear();
        smallIcons.evictAll();
        alerts.clear();
        main.removeCallbacks(clearCharge);
        main.removeCallbacks(clearRinger);
        charge = null;
        ringer = null;
        headphones.setWatching(false);
        system.setWatching(false);
        dev.island.Advanced.watch(false, null);
        main.removeCallbacks(retryMedia);
        main.removeCallbacks(mediaHint);
        mediaWatch.stop();
        for (Session player : players.values()) player.detach();
        players.clear();
        preferredPlayer=null;
        notifications.clear();
        IslandHub.publish(Collections.emptyList(), false);
    }

    // ---------------------------------------------------------------- notifications

    private final Runnable reloadRules = () -> {
        if (active && canPresent()) reconcile(getCurrentRanking(), false);
    };

    // Ranking callbacks can be frequent. Re-read only posts whose eligibility changed.
    private final Runnable reconcileRanking = () -> {
        if (!active || !canPresent() || dirtyRanks.isEmpty()) return;
        String[] keys = dirtyRanks.toArray(new String[0]);
        dirtyRanks.clear();
        try {
            RankingMap map = getCurrentRanking();
            StatusBarNotification[] changed = getActiveNotifications(keys);
            if (changed == null) return;
            for (StatusBarNotification sbn : changed) {
                if (sbn != null) updateSafely(sbn, map, false, false);
            }
        } catch (SecurityException disconnected) {
            alerts.clear();
            notifications.clear();
            scheduleRender();
        }
    };

    private int rankOf(String key, RankingMap map) {
        if (map == null || !map.getRanking(key, ranking)) return -1;
        return (ranking.getImportance() << 4) | (ranking.isSuspended() ? 1 : 0)
                | (ranking.matchesInterruptionFilter() ? 2 : 0)
                | (Compat.INTENT_DETAILS && ranking.isConversation() ? 4 : 0)
                | ((ranking.getSuppressedVisualEffects() & NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) != 0 ? 8 : 0);
    }

    private void reconcile(RankingMap map, boolean initial) {
        try {
            StatusBarNotification[] snapshot = getActiveNotifications();
            if (snapshot == null) return;
            java.util.HashSet<String> keys = new java.util.HashSet<>();
            for (StatusBarNotification sbn : snapshot) {
                if (sbn == null) continue;
                keys.add(sbn.getKey());
                if (initial && !postedWhileAway(sbn) && (map == null || !map.getRanking(sbn.getKey(), ranking))) {
                    // Android lists a post before its ranking reaches this listener. Its own
                    // delivery is still queued behind this resume and carries the ranking, so
                    // leave it to that delivery, which treats it as new.
                    LifecycleTrace.note(this, "listener: post awaiting delivery", true);
                    continue;
                }
                if (initial && !postedWhileAway(sbn)) {
                    // Posted after the unlock but before the listener heard of it: new to the user.
                    LifecycleTrace.note(this, "listener: post since unlock", true);
                    resumeShown.put(sbn.getKey(), sbn.getPostTime());
                    alerts.remove(sbn.getKey());
                    freshKey = sbn.getKey();
                    try {
                        updateSafely(sbn, map, false, true);
                    } finally {
                        freshKey = null;
                    }
                } else {
                    updateSafely(sbn, map, initial, false);
                }
            }
            notifications.keySet().retainAll(keys);
            lastRanks.keySet().retainAll(keys);
            alerts.retain(key -> keys.contains(key) && ranked(key, map, false));
            scheduleRender();
        } catch (SecurityException disconnected) {
            alerts.clear();
            notifications.clear();
            scheduleRender();
        }
    }

    @Override public void onNotificationRankingUpdate(RankingMap map) {
        LivePanel.invalidatePosts(false);
        if (!active) return;
        if (alerts.retain(key -> ranked(key, map, false))) scheduleRender();
        for (Map.Entry<String, Integer> entry : lastRanks.entrySet()) {
            String key = entry.getKey();
            int next = rankOf(key, map);
            if (next == entry.getValue()) continue;
            // Hide a changed target before fetching its new snapshot.
            if (notifications.remove(key) != null) scheduleRender();
            dirtyRanks.add(key);
        }
        if (!dirtyRanks.isEmpty() && !main.hasCallbacks(reconcileRanking)) main.postDelayed(reconcileRanking, 180);
    }

    @Override public void onInterruptionFilterChanged(int filter) {
        if (active) onNotificationRankingUpdate(getCurrentRanking());
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankings) {
        LivePanel.invalidatePosts(false);
        if (sbn == null) return;
        if (!active) {
            // Posts are ignored while paused. Note it, so a pause that outlives the lock shows up.
            LifecycleTrace.note(this, "listener: post while paused", false);
            if (!canPresent()) {
                if (awayPosts.size() < 500) awayPosts.put(sbn.getKey(), sbn.getPostTime());
            } else {
                // The lock has already gone, so this post is new and should show. Resume, then
                // treat it as fresh: the resume snapshot would otherwise file it as in flight.
                refresh();
                if (active) {
                    alerts.remove(sbn.getKey());
                    freshKey = sbn.getKey();
                    try {
                        updateSafely(sbn, rankings, false, true);
                    } finally {
                        freshKey = null;
                    }
                }
            }
            return;
        }
        if (!canPresent()) {
            refresh();
            if (!active && awayPosts.size() < 500) awayPosts.put(sbn.getKey(), sbn.getPostTime());
            return;
        }
        Long shown = resumeShown.remove(sbn.getKey());
        if (shown != null && shown == sbn.getPostTime()) return;
        updateSafely(sbn, rankings, false, true);
    }

    private void updateSafely(StatusBarNotification sbn, RankingMap map, boolean initial, boolean posted) {
        String key = sbn.getKey();
        String pkg = sbn.getPackageName();
        try {
            Notification n = sbn.getNotification();
            int status = rankOf(key, map);
            lastRanks.put(key, status);
            dirtyRanks.remove(key);
            boolean suspended = status != -1 && (status & 1) != 0;
            boolean blocked = IslandConfig.blocked(preferences, pkg);
            if (n == null || n.visibility == Notification.VISIBILITY_SECRET || suspended || blocked
                    || getPackageName().equals(pkg)) {
                if (posted) Diagnostics.record(pkg, blocked ? Reason.EXCLUDED : Reason.HIDDEN);
                remove(key);
                return;
            }
            // Messaging posts, including ongoing conversations with progress or a clock,
            // must pass through the alert policy before any content reaches drawing or TalkBack.
            boolean message = message(n, status);
            if (posted && !message && (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                    || Notification.CATEGORY_TRANSPORT.equals(n.category))) {
                checkMediaPost(pkg);
            }
            boolean changed = message ? notifications.remove(key) != null : updateNotification(sbn, map);
            if (notifications.containsKey(key) || sbn.isOngoing() && !message) {
                changed |= alerts.remove(key);
                if (posted) {
                    IslandItem item = notifications.get(key);
                    Diagnostics.record(pkg, item == null ? Reason.INELIGIBLE :
                            !IslandConfig.activityEnabled(preferences, pkg, item.kind) ? Reason.DISABLED :
                            IslandHub.previewing() ? Reason.PREVIEW : Reason.SHOWN);
                }
            } else if (initial || posted && !key.equals(freshKey) && postedWhileAway(sbn)) {
                // A post can be in flight during unlock or a listener rebind. Android may
                // deliver it after the initial snapshot even though the user was away for it.
                // Only persistent activities should be restored.
                if (posted) LifecycleTrace.note(this, "listener: post filed as earlier", true);
                alerts.remember(key, signature(n));
                if (posted) Diagnostics.record(pkg, Reason.EXPIRED);
            } else if (posted) {
                if (!showAlert(sbn, map)) {
                    alerts.silence(key);
                    Reason why = rejection(sbn, status);
                    Diagnostics.record(pkg, why);
                    // Only the reason is traced, never the app or the content.
                    LifecycleTrace.note(this, "listener: alert not shown, " + why.name().toLowerCase(java.util.Locale.ROOT), true);
                }
                changed = true;
            }
            if (changed) scheduleRender();
        } catch (RuntimeException malformed) {
            // A third-party parcel or resource should never take down the listener.
            if (posted) Diagnostics.record(pkg, Reason.INVALID);
            remove(key);
        }
    }

    private static boolean message(Notification n, int rank) {
        if (Notification.CATEGORY_CALL.equals(n.category) || Notification.CATEGORY_NAVIGATION.equals(n.category)
                || "android.app.Notification$CallStyle".equals(n.extras.getString(Notification.EXTRA_TEMPLATE))) return false;
        return Notification.CATEGORY_MESSAGE.equals(n.category) || Notification.CATEGORY_EMAIL.equals(n.category)
                || Notification.CATEGORY_SOCIAL.equals(n.category) || Notification.CATEGORY_MISSED_CALL.equals(n.category)
                || n.extras.containsKey(Notification.EXTRA_MESSAGES)
                || "android.app.Notification$MessagingStyle".equals(n.extras.getString(Notification.EXTRA_TEMPLATE))
                || rank != -1 && (rank & 4) != 0;
    }

    private Reason rejection(StatusBarNotification sbn, int status) {
        int mode = IslandConfig.mode(preferences);
        if (mode == 0 || IslandConfig.style(preferences, sbn.getPackageName()) == AlertStyle.OFF) return Reason.MUTED;
        if (status == -1) return Reason.INELIGIBLE;
        if ((status & 2) == 0 || (status & 8) != 0) return Reason.DND;
        if ((status >> 4) < (mode == 1 ? 4 : 3)) return Reason.QUIET;
        return Reason.INELIGIBLE;
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        LivePanel.invalidatePosts(false);
        if (sbn == null) return;
        // An unlock snapshot can overtake the removal of an earlier notification
        // with the same key. Keep the replacement only if Android still lists it.
        Long restored = resumeShown.get(sbn.getKey());
        if (restored != null && restored != sbn.getPostTime()) {
            try {
                StatusBarNotification[] current = getActiveNotifications(new String[]{sbn.getKey()});
                if (current != null) for (StatusBarNotification post : current) {
                    if (post != null && restored == post.getPostTime() && sbn.getKey().equals(post.getKey())) {
                        LifecycleTrace.note(this, "listener: stale removal", active);
                        return;
                    }
                }
            } catch (SecurityException disconnected) { /* Clear on lost access. */ }
        }
        resumeShown.remove(sbn.getKey());
        latePending.remove(sbn.getKey());
        lastRanks.remove(sbn.getKey());
        dirtyRanks.remove(sbn.getKey());
        remove(sbn.getKey());
    }

    private void remove(String key) {
        IslandItem gone = notifications.get(key);
        if (gone != null && system != null) system.ended(gone);
        images.cancel(key);
        boolean changed = alerts.remove(key);
        if (notifications.remove(key) != null || changed) scheduleRender();
    }

    private boolean ranked(String key, RankingMap rankings, boolean secret) {
        return rankings != null && rankings.getRanking(key, ranking)
                && AlertQueue.eligible(IslandConfig.mode(preferences), ranking.getImportance(),
                        ranking.matchesInterruptionFilter(), ranking.isSuspended(), secret, false)
                && (ranking.getSuppressedVisualEffects() & NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) == 0;
    }

    @SuppressWarnings("deprecation")
    private Notification.MessagingStyle.Message latest(Bundle e) {
        Parcelable[] raw = e.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (raw == null) return null;
        List<Notification.MessagingStyle.Message> messages = Build.VERSION.SDK_INT >= 30
                ? Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw) : legacyMessages(raw);
        for (int i = messages.size() - 1; i >= 0; i--) {
            Notification.MessagingStyle.Message m = messages.get(i);
            if (m.getSenderPerson() != null) return m;
        }
        return null;
    }

    /**
     * Android 10 keeps Message.getMessagesFromBundleArray private. Read the same public bundle
     * keys it uses: the text, timestamp and sender, with the sender's name as a fallback.
     */
    private static List<Notification.MessagingStyle.Message> legacyMessages(Parcelable[] raw) {
        List<Notification.MessagingStyle.Message> messages = new ArrayList<>(raw.length);
        for (Parcelable entry : raw) {
            if (!(entry instanceof Bundle)) continue;
            Bundle bundle = (Bundle) entry;
            try {
                if (!bundle.containsKey("text") || !bundle.containsKey("time")) continue;
                Person sender = bundle.getParcelable("sender_person");
                if (sender == null) {
                    CharSequence name = bundle.getCharSequence("sender");
                    if (name != null) sender = new Person.Builder().setName(name).build();
                }
                messages.add(new Notification.MessagingStyle.Message(
                        bundle.getCharSequence("text"), bundle.getLong("time"), sender));
            } catch (RuntimeException malformed) {
                // Android skips a malformed message in the same way.
            }
        }
        return messages;
    }

    String[] words(Notification n) {
        Bundle e = n.extras;
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        String body = text(e.getCharSequence(Notification.EXTRA_TEXT), "");
        if (body.isEmpty()) body = text(e.getCharSequence(Notification.EXTRA_BIG_TEXT), "");
        Notification.MessagingStyle.Message m = latest(e);
        if (m != null) {
            String sender = text(m.getSenderPerson().getName(), title);
            String group = text(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE), "");
            title = group.isEmpty() || group.equals(sender) ? sender : sender + " · " + group;
            body = text(m.getText(), body);
        }
        return new String[]{title, body};
    }

    String signature(Notification n) {
        String[] words = words(n);
        return signature(words[0], words[1]);
    }

    /**
     * A fingerprint of a notification's text, used only to tell a repeat from a new message. The
     * text itself is not kept, so amounts and codes never stay in memory after the alert closes.
     */
    static String signature(String title, String text) {
        String whole = title + "\n" + text;
        return Integer.toHexString(whole.hashCode()) + ":" + whole.length() + ":"
                + Integer.toHexString(new StringBuilder(whole).reverse().toString().hashCode());
    }

    private static int walletSymbol(int state) {
        switch (state) {
            case WalletState.PROCESSING: return IslandItem.SYMBOL_CARD_BUSY;
            case WalletState.CANCELLED: return IslandItem.SYMBOL_CARD_CANCEL;
            case WalletState.ACTION: return IslandItem.SYMBOL_CARD_ACTION;
            case WalletState.CONTACTLESS: return IslandItem.SYMBOL_NFC;
            case WalletState.READY: return IslandItem.SYMBOL_NFC;
            case WalletState.KEY: return IslandItem.SYMBOL_LOCK;
            case WalletState.TRANSIT: return IslandItem.SYMBOL_CARD;
            case WalletState.DONE: return IslandItem.SYMBOL_CARD_DONE;
            case WalletState.FAILED: return IslandItem.SYMBOL_CARD_FAILED;
            case WalletState.PENDING: return IslandItem.SYMBOL_CARD_PENDING;
            case WalletState.RECEIVED:
            case WalletState.REFUNDED: return IslandItem.SYMBOL_CARD_IN;
            default: return IslandItem.SYMBOL_CARD;
        }
    }

    /** Green only for a confirmed payment or money in; a request to act stays neutral. */
    private static int walletAccent(int state) {
        switch (state) {
            case WalletState.PROCESSING: return SystemEvents.BLUE;
            case WalletState.CANCELLED: return 0xffb9bbc5;
            case WalletState.READY: return 0xff70caff;
            case WalletState.KEY:
            case WalletState.TRANSIT: return 0xffc3a2ff;
            case WalletState.CONTACTLESS:
            case WalletState.DONE:
            case WalletState.RECEIVED: return SystemEvents.GREEN;
            case WalletState.FAILED: return SystemEvents.RED;
            case WalletState.PENDING: return SystemEvents.ORANGE;
            case WalletState.REFUNDED: return SystemEvents.BLUE;
            case WalletState.ACTION: return SystemEvents.WHITE;
            default: return SystemEvents.INDIGO;
        }
    }

    private boolean showAlert(StatusBarNotification sbn, RankingMap rankings) {
        Notification n = sbn.getNotification();
        String key = sbn.getKey();
        String pkg = sbn.getPackageName();
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        int behavior = n.getGroupAlertBehavior();
        if (summary ? behavior != Notification.GROUP_ALERT_SUMMARY
                : n.getGroup() != null && behavior == Notification.GROUP_ALERT_SUMMARY) return false;
        if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || Notification.CATEGORY_TRANSPORT.equals(n.category)
                || Notification.CATEGORY_SERVICE.equals(n.category)
                || !ranked(key, rankings, n.visibility == Notification.VISIBILITY_SECRET)) return false;
        String[] words = words(n);
        if (words[0].isEmpty() && words[1].isEmpty()) return false;
        AlertStyle style = IslandConfig.style(preferences, pkg);
        if (style == AlertStyle.OFF) return false;
        boolean preview = style.previews(preferences.getBoolean("previews", true));
        boolean compact = style.compact(IslandConfig.mode(preferences) == 2,
                ranking.getImportance() >= NotificationManager.IMPORTANCE_HIGH);
        String title = !preview || words[0].isEmpty() ? appLabel(pkg) : words[0];
        String detail = preview ? words[1] : getString(R.string.new_notification);
        boolean payment = Redaction.paymentApp(pkg);
        boolean protectedWallet = payment && Redaction.protectedMessage(words[0], words[1]);
        if (protectedWallet) {
            preview = false;
            title = appLabel(pkg);
            detail = getString(R.string.new_notification);
        }
        boolean paymentMotif = payment && preferences.getBoolean(Redaction.PAYMENTS, true);
        // A missed call gets its own motif. The dialer marks it with Android's category, so
        // nothing is guessed from its text.
        boolean missed = Notification.CATEGORY_MISSED_CALL.equals(n.category);
        // A payment's state comes from the app's own words; success only when it says so plainly.
        int wallet = preview && paymentMotif ? WalletState.classify(words[0], words[1], sbn.isOngoing()) : WalletState.GENERIC;
        if (preview) {
            title = hideSensitive(pkg, title);
            detail = hideSensitive(pkg, detail);
        }
        String thread = n.getShortcutId() == null || !message(n, rankOf(key, rankings))
                ? key : sbn.getUser().hashCode() + ":" + pkg + ":" + n.getShortcutId();
        String signature = signature(words[0], words[1]);
        boolean once = (n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0;
        int count = alerts.countAfter(key, thread, signature, once);
        if (count > 1 && preferences.getBoolean("group_count", true)) {
            title = getString(R.string.grouped_title, count, title);
        }
        PendingIntent open = n.contentIntent;
        boolean autoCancel = open != null && (n.flags & Notification.FLAG_AUTO_CANCEL) != 0;
        IslandItem[] slot = new IslandItem[1];
        Runnable dismiss = () -> {
            if (alerts.dismiss(slot[0])) scheduleRender();
        };
        IslandItem.Builder card = new IslandItem.Builder("alert:" + thread, IslandItem.ALERT)
                .title(title).subtitle(detail).compactAlert(compact)
                .reply(preview && !payment && preferences.getBoolean("quick_replies", true)
                        ? replyFor(sbn, signature) : null)
                .packageName(pkg).icon(paymentMotif ? null : appIcon(pkg))
                .glyph(preview && !paymentMotif ? smallIcon(sbn) : null)
                .accent(paymentMotif ? walletAccent(wallet) : missed ? SystemEvents.RED : accent(n.color))
                .symbol(paymentMotif ? walletSymbol(wallet) : missed ? IslandItem.SYMBOL_PHONE_DOWN : IslandItem.SYMBOL_NONE)
                .open(open).open(() -> {
                    if (autoCancel && alerts.contains(slot[0])) {
                        try { cancelNotification(key); } catch (SecurityException ignored) {}
                    }
                    dismiss.run();
                }).dismiss(dismiss);
        if (preview && !payment && message(n, rankOf(key, rankings))) {
            PendingIntent read = readTarget(sbn);
            if (read != null) card.action(readAction(sbn, signature, read, dismiss));
        }
        slot[0] = card.build();
        alerts.offer(key, thread, signature, once, slot[0], SystemClock.elapsedRealtime(), sbn.getPostTime());
        if (preview && !paymentMotif && alerts.contains(slot[0])
                && (n.getLargeIcon() != null || n.extras.containsKey(Notification.EXTRA_MESSAGES))) {
            images.load(key, () -> alertArtwork(n), false, (image, ignored) -> {
                if (!active || image == null || !alerts.contains(slot[0])) return;
                IslandItem next = card.artwork(image).build();
                if (alerts.replace(slot[0], next)) {
                    slot[0] = next;
                    scheduleRender();
                }
            });
        }
        Diagnostics.record(pkg, !alerts.contains(slot[0]) ? Reason.REPOST :
                !preview ? Reason.REDACTED : IslandHub.previewing() ? Reason.PREVIEW :
                alerts.isWaiting(slot[0]) ? Reason.QUEUED : Reason.SHOWN);
        return true;
    }

    private static PendingIntent readTarget(StatusBarNotification post) {
        Notification.Action[] actions = post.getNotification().actions;
        if (actions != null) for (Notification.Action action : actions) {
            if (action == null || action.getSemanticAction() != Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                    || action.getRemoteInputs() != null || action.actionIntent == null
                    || Build.VERSION.SDK_INT >= 31 && action.isAuthenticationRequired()) continue;
            PendingIntent target = action.actionIntent;
            if (post.getPackageName().equals(target.getCreatorPackage())
                    && post.getUser().equals(target.getCreatorUserHandle()) && Build.VERSION.SDK_INT >= 31 && target.isBroadcast()) return target;
        }
        return null;
    }

    private IslandItem.Action readAction(StatusBarNotification post, String signature,
                                          PendingIntent target, Runnable dismiss) {
        String key = post.getKey(), pkg = post.getPackageName();
        ReplyGuard guard = new ReplyGuard(key, pkg, post.getNotification().getShortcutId(),
                signature, post.getPostTime());
        return new IslandItem.Action(getString(R.string.mark_read), IslandItem.Action.READ, null, () -> {
            try {
                if (!active || !canPresent() || IslandConfig.blocked(preferences, pkg)
                        || !IslandConfig.style(preferences, pkg).previews(preferences.getBoolean("previews", true))) return;
                StatusBarNotification[] live = getActiveNotifications(new String[]{key});
                if (live == null || live.length != 1 || live[0] == null) return;
                StatusBarNotification current = live[0];
                Notification n = current.getNotification();
                RankingMap map = getCurrentRanking();
                boolean allowed = message(n, rankOf(key, map))
                        && ranked(key, map, n.visibility == Notification.VISIBILITY_SECRET);
                if (!guard.claimAction(current.getKey(), current.getPackageName(), n.getShortcutId(),
                        signature(n), current.getPostTime(), allowed, target.equals(readTarget(current)))) return;
                target.send();
                dismiss.run();
            } catch (PendingIntent.CanceledException | RuntimeException gone) { /* Source withdrew the action. */ }
        });
    }

    IslandItem.Reply replyFor(StatusBarNotification post, String signature) {
        DirectReply target;
        try {
            target = DirectReply.find(post);
        } catch (RuntimeException malformedAction) {
            return null; // Keep the card usable when an app supplies a broken action.
        }
        if (target == null) return null;
        String key = post.getKey(), pkg = post.getPackageName();
        ReplyGuard guard = new ReplyGuard(key, pkg, post.getNotification().getShortcutId(),
                signature, post.getPostTime());
        return message -> {
            try {
                if (!active || !canPresent() || !preferences.getBoolean("quick_replies", true)
                        || !IslandConfig.style(preferences, pkg).previews(preferences.getBoolean("previews", true))
                        || IslandConfig.blocked(preferences, pkg)) return false;
                StatusBarNotification[] live = getActiveNotifications(new String[]{key});
                if (live == null || live.length != 1 || live[0] == null) return false;
                StatusBarNotification current = live[0];
                Notification n = current.getNotification();
                RankingMap map = getCurrentRanking();
                boolean allowed = (!current.isOngoing() || message(n, rankOf(key, map)))
                        && ranked(key, map, n.visibility == Notification.VISIBILITY_SECRET);
                if (!guard.claim(current.getKey(), current.getPackageName(), n.getShortcutId(),
                        signature(n), current.getPostTime(), allowed, target.matches(DirectReply.find(current)),
                        message)) return false;
                target.send(this, message);
                return true;
            } catch (PendingIntent.CanceledException | RuntimeException unavailable) {
                return false;
            }
        };
    }

    private Bitmap alertArtwork(Notification notification) {
        // A group icon or attachment should not replace the author of the latest message.
        Notification.MessagingStyle.Message message = latest(notification.extras);
        if (message != null) {
            Bitmap sender = avatar(message.getSenderPerson().getIcon());
            if (sender != null) return sender;
        }
        return avatar(notification.getLargeIcon());
    }

    /**
     * The caller's own photo from the call's notification, and in the Advanced build, when the
     * person turned it on, the saved contact name and photo for the number the call names.
     */
    @SuppressWarnings("deprecation")
    private void callerDetails(IslandItem.Builder item, Bundle e, String title) {
        Person person = null;
        try {
            person = e.getParcelable("android.callPerson");
            if (person == null) {
                java.util.ArrayList<Person> people = e.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST);
                if (people != null && !people.isEmpty()) person = people.get(0);
            }
        } catch (RuntimeException malformed) {
            person = null;
        }
        Bitmap photo = person == null ? null : avatar(person.getIcon());
        CallerInfo who = dev.island.Advanced.caller(this, person == null ? null : person.getUri(), title);
        if (who != null) {
            if (who.name != null && (title.isEmpty() || CallerInfo.looksLikeNumber(title))) item.title(who.name);
            if (photo == null) photo = who.photo;
        }
        if (photo != null) item.artwork(photo);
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

    private Journey journey(StatusBarNotification sbn, Notification n, RankingMap map) {
        if (n.extras.containsKey(Notification.EXTRA_MESSAGES)
                || n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || n.category != null && !Notification.CATEGORY_PROGRESS.equals(n.category)
                && !Notification.CATEGORY_STATUS.equals(n.category) && !Notification.CATEGORY_SERVICE.equals(n.category)
                && !Notification.CATEGORY_EVENT.equals(n.category) && !Notification.CATEGORY_NAVIGATION.equals(n.category)) {
            return null;
        }
        if (!IslandConfig.activityEnabled(preferences, sbn.getPackageName(), ActivityRules.TEXT)) return null;
        if (!sbn.isOngoing() && (n.getGroup() != null
                && n.getGroupAlertBehavior() == Notification.GROUP_ALERT_SUMMARY
                || System.currentTimeMillis() - sbn.getPostTime() >= Journey.MAX_AGE
                || !ranked(sbn.getKey(), map, false))) return null;
        return Journey.read(text(n.extras.getCharSequence(Notification.EXTRA_TITLE), ""),
                text(n.extras.getCharSequence(Notification.EXTRA_TEXT),
                        text(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT), "")));
    }

    private boolean updateNotification(StatusBarNotification sbn, RankingMap map) {
        if (sbn == null) return false;
        String key = sbn.getKey();
        IslandItem previous = notifications.get(key);
        Notification n = sbn.getNotification();
        String pkg = sbn.getPackageName();
        AlertStyle style = IslandConfig.style(preferences, pkg);
        boolean preview = style.previews(preferences.getBoolean("previews", true));
        boolean call = "android.app.Notification$CallStyle".equals(n.extras.getString(Notification.EXTRA_TEMPLATE))
                || (sbn.isOngoing() && Notification.CATEGORY_CALL.equals(n.category));
        Bundle e = n.extras;
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        String detail = text(e.getCharSequence(Notification.EXTRA_TEXT), "");
        if (detail.isEmpty()) detail = text(e.getCharSequence(Notification.EXTRA_BIG_TEXT), "");
        long now = System.currentTimeMillis();
        boolean calendar = Notification.CATEGORY_EVENT.equals(n.category)
                || Notification.CATEGORY_REMINDER.equals(n.category);
        boolean source = "android".equals(pkg) || "com.android.systemui".equals(pkg)
                || "com.android.settings".equals(pkg) || "com.android.networkstack.tethering".equals(pkg);
        boolean structuredProgress = e.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
                || "android.app.Notification$ProgressStyle".equals(e.getString(Notification.EXTRA_TEMPLATE));
        boolean eligible = !call && preview && !Redaction.paymentApp(pkg)
                && IslandConfig.mode(preferences) != 0 && style != AlertStyle.OFF
                && !e.containsKey(Notification.EXTRA_MEDIA_SESSION)
                && !Notification.CATEGORY_TRANSPORT.equals(n.category)
                && !Notification.CATEGORY_PROMO.equals(n.category)
                && !Notification.CATEGORY_RECOMMENDATION.equals(n.category)
                && (sbn.isOngoing() || ranked(key,map,false));
        boolean interpret = eligible && IslandConfig.activityEnabled(preferences,pkg,ActivityRules.TEXT);
        String combined = title + " " + detail;
        LiveRules rule = eligible ? LiveRules.match(preferences,pkg,n.category,n.getChannelId(),combined,
                sbn.isOngoing(),structuredProgress) : null;
        boolean promoted = eligible && Build.VERSION.SDK_INT >= 36
                && preferences.getBoolean("live_promoted",false)
                && (n.flags & Notification.FLAG_PROMOTED_ONGOING) != 0;
        boolean progressOn = eligible && preferences.getBoolean("live_progress",false);
        boolean travelOn = interpret && preferences.getBoolean("live_travel",false);
        boolean route = travelOn && ProgressSignal.travel(combined);
        String phase = progressOn && interpret ? ProgressSignal.state(combined) : "";
        boolean work = progressOn && (structuredProgress || Notification.CATEGORY_PROGRESS.equals(n.category)
                || interpret && ProgressSignal.work(combined) && (sbn.isOngoing() || !phase.isEmpty()
                || previous != null && IslandItem.PROGRESS.equals(previous.kind)));
        boolean candidate = rule == null && !structuredProgress && !call && !Redaction.paymentApp(pkg)
                && !e.containsKey(Notification.EXTRA_MESSAGES) && !Notification.CATEGORY_MESSAGE.equals(n.category) && !e.containsKey(Notification.EXTRA_MEDIA_SESSION)
                && !Notification.CATEGORY_TRANSPORT.equals(n.category) && !Notification.CATEGORY_ALARM.equals(n.category)
                && !Notification.CATEGORY_STOPWATCH.equals(n.category) && !Notification.CATEGORY_NAVIGATION.equals(n.category)
                && !Notification.CATEGORY_PROMO.equals(n.category) && !Notification.CATEGORY_RECOMMENDATION.equals(n.category)
                && IslandConfig.activityEnabled(preferences, pkg, ActivityRules.TEXT);
        LiveStatus status = !candidate ? null : LiveStatus.read(title, detail, sbn.isOngoing(), source, calendar,
                n.when, sbn.getPostTime(), now);
        if (status == null && candidate) status = LiveStatus.supported(pkg, title, detail, sbn.isOngoing());
        if (status != null && (!preview || !IslandConfig.activityEnabled(preferences, pkg, status.kind)
                || !sbn.isOngoing() && (style != AlertStyle.DEFAULT || !ranked(key, map, false)
                || n.getGroup() != null && n.getGroupAlertBehavior() == Notification.GROUP_ALERT_SUMMARY))) {
            return notifications.remove(key) != null;
        }
        Journey trip = rule != null || call || status != null || Redaction.paymentApp(pkg) ? null : journey(sbn, n, map);
        if (trip != null && (!IslandConfig.activityEnabled(preferences, pkg, IslandItem.TRIP)
                || !preview || !sbn.isOngoing() && style != AlertStyle.DEFAULT)) {
            // Classify first, so a hidden trip never reappears as an unredacted progress card.
            return notifications.remove(key) != null;
        }
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0
                || (!sbn.isOngoing() && !call && trip == null && status == null
                && rule == null && !work && !route && !promoted)) {
            return notifications.remove(key) != null;
        }
        boolean chronometer = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
        String kind;
        if (call) kind = IslandItem.CALL;
        else if (rule != null) kind = structuredProgress ? IslandItem.PROGRESS : IslandItem.ACTIVITY;
        else if (status != null) kind = status.kind;
        else if (trip != null) kind = IslandItem.TRIP;
        else if (Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_STOPWATCH.equals(n.category)) kind = IslandItem.TIMER;
        else if (Notification.CATEGORY_NAVIGATION.equals(n.category)) kind = IslandItem.NAVIGATION;
        else if ((Build.VERSION.SDK_INT >= 36 && "android.app.Notification$ProgressStyle".equals(
                e.getString(Notification.EXTRA_TEMPLATE))) || e.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) kind = IslandItem.PROGRESS;
        else if (chronometer && !Notification.CATEGORY_TRANSPORT.equals(n.category)) kind = IslandItem.TIMER;
        else if (route) kind = "travel";
        else if (work) kind = IslandItem.PROGRESS;
        else if (promoted) kind = IslandItem.ACTIVITY;
        else if (live(sbn, n)) kind = Notification.CATEGORY_PROGRESS.equals(n.category)
                ? IslandItem.PROGRESS : IslandItem.ACTIVITY;
        else return notifications.remove(key) != null;

        // Some apps post uncategorized foreground services with chat text. Keep real
        // calls, navigation and timers independent while protecting ambiguous payloads.
        boolean ambiguous = IslandItem.ACTIVITY.equals(kind)
                || IslandItem.PROGRESS.equals(kind) && n.category == null;
        boolean redact = Redaction.paymentApp(pkg) && (!preview || Redaction.protectedMessage(title, detail))
                || (call && !preview) || ambiguous && (!preview || IslandConfig.mode(preferences) == 0);
        if (redact) {
            title = appLabel(pkg);
            detail = getString(R.string.new_notification);
        } else {
            title = hideSensitive(pkg, title);
            detail = hideSensitive(pkg, detail);
        }
        boolean travel = travelOn && (route || trip != null || IslandItem.NAVIGATION.equals(kind) || "travel".equals(kind));
        if (travel && !redact) {
            for (String field : new String[]{Notification.EXTRA_SUB_TEXT, Notification.EXTRA_INFO_TEXT, Notification.EXTRA_BIG_TEXT}) {
                String part = hideSensitive(pkg,text(e.getCharSequence(field),""));
                if (!part.isEmpty() && !title.contains(part) && !detail.contains(part) && detail.length() < 250)
                    detail = detail.isEmpty() ? part : detail + " · " + part;
            }
        }
        IslandItem.Builder item = new IslandItem.Builder(key, kind)
                .title(title.isEmpty() ? appLabel(pkg) : title)
                .subtitle(detail)
                .packageName(pkg)
                .icon(appIcon(pkg))
                .glyph(redact ? null : smallIcon(sbn))
                .accent(accent(n.color))
                .open(n.contentIntent);
        if (IslandItem.PROGRESS.equals(kind) && Redaction.transfer(pkg, n.getChannelId())) {
            item.symbol(IslandItem.SYMBOL_TRANSFER);
        }
        if (IslandItem.NAVIGATION.equals(kind) && preview
                && IslandConfig.activityEnabled(preferences, pkg, ActivityRules.TEXT)) {
            int direction = LiveStatus.turn(title + " " + detail);
            if (direction != 0) item.icon(null).symbol(direction < 0 ? IslandItem.SYMBOL_LEFT : IslandItem.SYMBOL_RIGHT);
        }
        if (call && !redact) callerDetails(item, e, title);

        String critical = preview && !redact && !Redaction.paymentApp(pkg) && Build.VERSION.SDK_INT >= 36
                ? hideSensitive(pkg, text(n.getShortCriticalText(), "")) : "";
        if (Redaction.paymentApp(pkg) && !redact && preview && preferences.getBoolean(Redaction.PAYMENTS, true)) {
            int state = WalletState.classify(title, detail, sbn.isOngoing());
            item.icon(null).glyph(null).symbol(walletSymbol(state)).accent(walletAccent(state));
        }
        if (status != null && "recording".equals(status.kind)) item.accent(0xffff453a);
        if (status != null) {
            String compact = status.compact.isEmpty() ? (title.isEmpty() ? appLabel(pkg) : title) : status.compact;
            item.trip(critical.isEmpty() ? compact : critical, status.expires);
            if (status.deadline > 0) item.clock(SystemClock.elapsedRealtime() + status.deadline - now, true);
        } else if (trip != null) {
            String concise = trip.estimate.isEmpty() ? trip.stage : trip.estimate;
            item.trip(critical.isEmpty() ? concise : critical,
                    sbn.isOngoing() ? 0 : sbn.getPostTime() + Journey.MAX_AGE);
        } else if (IslandItem.PROGRESS.equals(kind) && !critical.isEmpty()) {
            item.trip(critical, 0);
        }
        String timing = title + " " + detail;
        boolean pausedTimer = IslandItem.TIMER.equals(kind) && Durations.paused(timing);
        if (!pausedTimer && trip == null && (status == null || status.deadline == 0) && chronometer && n.when > 0) {
            item.clock(SystemClock.elapsedRealtime() + (n.when - now),
                    e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        } else if (IslandItem.TIMER.equals(kind) && !pausedTimer) {
            long posted = sbn.getPostTime();
            long reference = posted > 0 && posted <= now ? posted : now;
            boolean future = n.when > reference + 1_500L;
            boolean down = future || !Durations.countsUp(timing, Notification.CATEGORY_STOPWATCH.equals(n.category));
            long value = future ? n.when - reference : Durations.parse(timing);
            if (value >= 0) {
                long elapsed = SystemClock.elapsedRealtime();
                long base = down ? Durations.deadline(elapsed, now, reference, value)
                        : Durations.elapsedBase(elapsed, now, reference, value);
                if (previous != null && previous.hasClock() && previous.countDown == down
                        && Math.abs(previous.clockBase - base) < 1_500L) {
                    base = previous.clockBase;
                }
                item.clock(base, down);
            }
        }
        int max = e.getInt(Notification.EXTRA_PROGRESS_MAX);
        boolean indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
        if (max > 0 || indeterminate) {
            int percent = ProgressSignal.percent(e.getInt(Notification.EXTRA_PROGRESS,-1),max,indeterminate);
            item.progress(percent, indeterminate);
        }
        if (Build.VERSION.SDK_INT >= 36
                && "android.app.Notification$ProgressStyle".equals(e.getString(Notification.EXTRA_TEMPLATE))) {
            try {
                Notification.Style nativeStyle = Notification.Builder.recoverBuilder(this, n).getStyle();
                if (nativeStyle instanceof Notification.ProgressStyle ps) {
                    int total = ps.getProgressMax();
                    if (ps.isProgressIndeterminate()) item.progress(-1, true);
                    else if (total > 0) {
                        item.progress((int) Math.max(0, Math.min(100, 100L * ps.getProgress() / total)), false);
                        item.milestones(Journey.milestones(total,
                                ps.getProgressPoints().stream().mapToInt(Notification.ProgressStyle.Point::getPosition).toArray(),
                                ps.getProgressSegments().stream().mapToInt(Notification.ProgressStyle.Segment::getLength).toArray()));
                    }
                }
            } catch (RuntimeException ignored) { /* standard progress extras remain usable */ }
        }
        boolean terminal = phase.equals("Failed") || phase.equals("Complete") || phase.equals("Cancelled");
        if (work && IslandItem.PROGRESS.equals(kind) && !redact) {
            if (!phase.isEmpty()) {
                item.compactTitle(phase);
                if (terminal || indeterminate) item.progress(-1,false);
            } else if (!structuredProgress && !chronometer && sbn.isOngoing()) item.progress(-1,true);
        }
        if (rule != null) rule.apply(item,sbn.getPostTime());
        else if (promoted || (work || route) && trip == null && status == null && (!sbn.isOngoing() || terminal)) {
            long expiry = terminal ? sbn.getPostTime()+8000L : sbn.isOngoing()?0:sbn.getPostTime()+(route?Journey.MAX_AGE:300000L);
            item.presentation(false,promoted?2:-1,expiry);
            if (promoted && !critical.isEmpty()) item.compactTitle(critical);
        }
        if (!redact && !Redaction.paymentApp(pkg) && n.actions != null && (sbn.isOngoing() || call)) {
            int added = 0;
            for (Notification.Action action : n.actions) {
                if (added == 3) break;
                if (action == null || action.actionIntent == null || !pkg.equals(action.actionIntent.getCreatorPackage())
                        || !sbn.getUser().equals(action.actionIntent.getCreatorUserHandle()) || action.getRemoteInputs() != null
                        || Compat.INTENT_DETAILS && action.isAuthenticationRequired()) continue;
                String label = text(action.title, "");
                if (label.isEmpty()) continue;
                PendingIntent target=action.actionIntent;
                item.action(new IslandItem.Action(label, role(label), target,null,null,
                        () -> stillOffered(key,pkg,label,target)));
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

    /** Hides amounts in payment apps unless the person chose to see them, and codes everywhere. */
    private boolean stillOffered(String key,String pkg,String label,PendingIntent target) {
        try {
            if(available()!=this || !notifications.containsKey(key) || IslandConfig.blocked(preferences,pkg))return false;
            var current=getActiveNotifications(new String[]{key});
            if(current==null||current.length!=1||current[0]==null||!pkg.equals(current[0].getPackageName())
                    || !current[0].getUser().equals(target.getCreatorUserHandle()))return false;
            Notification n=current[0].getNotification();
            int rank=rankOf(key,getCurrentRanking());
            if(n.actions==null||rank<0||(rank&1)!=0||n.visibility==Notification.VISIBILITY_SECRET||message(n,rank))return false;
            for(var a:n.actions)if(a!=null&&target.equals(a.actionIntent)&&a.getRemoteInputs()==null
                    &&label.equals(text(a.title,""))&&(!Compat.INTENT_DETAILS||!a.isAuthenticationRequired()))return true;
        }catch(RuntimeException stale){return false;}
        return false;
    }

    String hideSensitive(String pkg, String text) {
        if (Redaction.paymentApp(pkg) && !preferences.getBoolean(Redaction.AMOUNTS, false)) {
            text = Redaction.amounts(text);
        }
        if (Redaction.paymentApp(pkg) || preferences.getBoolean(Redaction.CODES, true)) {
            text = Redaction.codes(text);
        }
        return text;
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
        if (value == null || value.length() == 0) return fallback;
        int limit = Math.min(180, value.length());
        if (Character.isHighSurrogate(value.charAt(limit - 1))) limit--;
        String trimmed = value.subSequence(0, limit).toString().trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException missing) {
            return "";
        }
    }

    Drawable appIcon(String pkg) {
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
                if (icon != null) appIcons.put(pkg, icon);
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

    private void syncMedia() {
        main.removeCallbacks(retryMedia);
        main.removeCallbacks(mediaHint);
        if (!active || media == null || !canPresent()) return;
        long retry = mediaWatch.sync(SystemClock.elapsedRealtime());
        if (retry >= 0) main.postDelayed(retryMedia, retry);
    }

    private void checkMediaPost(String pkg) {
        if (main.hasCallbacks(mediaHint) || !IslandConfig.activityEnabled(preferences, pkg, IslandItem.MEDIA)) return;
        if (mediaWatch.ready()) {
            for (Session player : players.values()) {
                if (pkg.equals(player.controller.getPackageName()) && playing(player.state)) return;
            }
        }
        // An OEM can miss the active-session callback. Use the post only as a wakeup,
        // never as a source of transport controls, sender text or a second card.
        main.postDelayed(mediaHint, mediaWatch.hintDelay(SystemClock.elapsedRealtime()));
    }

    private void updatePlayers(List<MediaController> controllers, boolean refreshExisting) {
        if (!active || !canPresent()) return;
        Map<MediaSession.Token, Session> stale = new HashMap<>(players);
        players.clear();
        preferredPlayer=null;
        if (controllers != null) {
            for (MediaController controller : controllers) {
                if (players.size() >= 6) break;
                if (controller == null) continue;
                MediaSession.Token token = controller.getSessionToken();
                if (players.containsKey(token)) continue;
                Session entry = stale.remove(token);
                try {
                    if (entry == null) {
                        entry = new Session(controller);
                        controller.registerCallback(entry, main);
                        entry.read();
                    } else if (refreshExisting || entry.state == null) {
                        entry.read();
                    }
                    players.put(token, entry);
                } catch (RuntimeException unavailable) {
                    // A session can disappear during registration. Keep the other players.
                    if (entry != null) entry.detach();
                }
            }
        }
        for (Session entry : stale.values()) entry.detach();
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
        final long number = ++sessionNumber;
        MediaMetadata metadata;
        PlaybackState state;
        Bitmap art;
        Bitmap sourceArt;
        int artGeneration;
        IslandItem cached;
        int tint;
        long pausedAt;

        Session(MediaController controller) {
            this.controller = controller;
        }

        void read() {
            // Register first: state may change between discovery and this read.
            PlaybackState previous = state;
            metadata = controller.getMetadata();
            state = controller.getPlaybackState();
            if (previous == null || playing(previous)) {
                long updated = state == null ? 0L : state.getLastPositionUpdateTime();
                pausedAt = playing(state) || playing(previous) ? SystemClock.elapsedRealtime()
                        : updated > 0 ? updated : Long.MIN_VALUE / 2;
            }
            invalidate();
        }

        void detach() {
            images.cancel(this);
            try { controller.unregisterCallback(this); }
            catch (RuntimeException unavailable) { /* Session already gone. */ }
        }

        private void invalidate() {
            cached = null;
            if (!IslandConfig.activityEnabled(preferences, controller.getPackageName(), IslandItem.MEDIA)) {
                images.cancel(this);
                art = sourceArt = null;
                tint = 0;
            }
        }

        @Override
        public void onMetadataChanged(MediaMetadata next) {
            metadata = next;
            invalidate();
            scheduleRender();
        }

        @Override public void onAudioInfoChanged(MediaController.PlaybackInfo info) {
            if (!preferences.getBoolean("output", false)) return;
            invalidate();
            scheduleRender();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState next) {
            if (playing(state) && !playing(next)) pausedAt = SystemClock.elapsedRealtime();
            state = next;
            invalidate();
            scheduleRender();
        }

        @Override
        public void onSessionDestroyed() {
            players.remove(controller.getSessionToken(), this);
            detach();
            scheduleRender();
        }

        private void loadArt() {
            Bitmap source = null;
            if (metadata != null) {
                source = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (source == null) source = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (source == null) source = metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
            int gen = source == null ? 0 : source.getGenerationId();
            if (sourceArt == source && artGeneration == gen) return;
            sourceArt = source;
            artGeneration = gen;
            art = null;
            tint = 0;
            images.cancel(this);
            if (source == null) return;
            Bitmap expected = source;
            images.load(this, () -> Artwork.thumbnail(expected, 160), true, (result, color) -> {
                if (sourceArt != expected || artGeneration != gen || !active
                        || players.get(controller.getSessionToken()) != this) return;
                art = result;
                tint = color;
                cached = null;
                scheduleRender();
            });
        }

        /** Milliseconds until a paused session leaves the island, or -1. */
        long lingers() {
            if (state == null || playing(state) || state.getState() != PlaybackState.STATE_PAUSED) return -1L;
            return MediaOptions.lingerMillis(preferences.getInt("linger", 3))
                    - Math.max(0, SystemClock.elapsedRealtime() - pausedAt);
        }

        IslandItem item() {
            if (state == null || !IslandConfig.activityEnabled(preferences, controller.getPackageName(), IslandItem.MEDIA)) {
                return null;
            }
            boolean isPlaying = playing(state);
            if (!isPlaying && lingers() <= 0 && !controller.getSessionToken().equals(preferredPlayer)) return null;
            if (cached != null) return cached;
            loadArt();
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
            long toggleMask = PlaybackState.ACTION_PLAY_PAUSE
                    | (isPlaying ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY);
            IslandItem.Action toggle = (actions & toggleMask) == 0 ? null
                    : new IslandItem.Action(getString(isPlaying ? R.string.pause : R.string.play),
                    isPlaying ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null, () -> {
                        if (isPlaying) controls.pause();
                        else controls.play();
                    }, isPlaying ? "pause" : "play");
            IslandItem.Action back = (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) == 0 ? null
                    : new IslandItem.Action(getString(R.string.skip_previous), IslandItem.Action.DEFAULT, null, controls::skipToPrevious, "previous");
            IslandItem.Action forward = (actions & PlaybackState.ACTION_SKIP_TO_NEXT) == 0 ? null
                    : new IslandItem.Action(getString(R.string.skip_next), IslandItem.Action.DEFAULT, null, controls::skipToNext, "next");
            float rate = switch (state.getState()) {
                case PlaybackState.STATE_PLAYING, PlaybackState.STATE_FAST_FORWARDING,
                        PlaybackState.STATE_REWINDING -> state.getPlaybackSpeed();
                default -> 0f;
            };
            PendingIntent open = controller.getSessionActivity();
            IslandItem.Builder item = new IslandItem.Builder("media:" + pkg + ":" + number,
                    IslandItem.MEDIA)
                    .source(controller.getSessionToken())
                    .title(title)
                    .subtitle(artist)
                    .packageName(pkg)
                    .icon(appIcon(pkg))
                    .artwork(art)
                    .accent(tint)
                    .open(open)
                    .seek((actions & PlaybackState.ACTION_SEEK_TO) != 0 && duration > 0 ? controls::seekTo : null)
                    .media(isPlaying, duration, state.getPosition(), state.getLastPositionUpdateTime(), rate)
                    .controls(back, toggle, forward);
            if (preferences.getBoolean("output", false)) item.output(route());
            if (preferences.getBoolean("media_actions", true)) {
                try { extras(item, controls, title); }
                catch (RuntimeException unavailable) { /* Keep the basic transport controls. */ }
            }
            cached = item.build();
            return cached;
        }

        private String route() {
            try {
                MediaController.PlaybackInfo info = controller.getPlaybackInfo();
                if (info != null && info.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
                    return getString(R.string.remote_output);
                }
                MediaRouter router = getSystemService(MediaRouter.class);
                if (router != null) {
                    MediaRouter.RouteInfo route = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
                    if (route != null) return text(route.getName(), getString(R.string.local_output));
                }
            } catch (RuntimeException ignored) { /* Local route names are optional. */ }
            return getString(R.string.local_output);
        }

        private void extras(IslandItem.Builder builder, MediaController.TransportControls controls, String title) {
            HashSet<String> supported = new HashSet<>();
            String track = metadata == null ? title : text(metadata.getText(MediaMetadata.METADATA_KEY_MEDIA_ID), title);
            for (PlaybackState.CustomAction action : state.getCustomActions()) {
                if (action == null) continue;
                String label = text(action.getName(), "");
                String type = MediaOptions.type(action.getAction(), label);
                if (type.isEmpty() || label.isEmpty() || !supported.add(type)) continue;
                builder.action(new IslandItem.Action(label, 0, null,
                        () -> controls.sendCustomAction(action, action.getExtras()), "custom:" + action.getAction() + ":" + track));
            }
            if (supported.contains("favorite") || (state.getActions() & PlaybackState.ACTION_SET_RATING) == 0) return;
            int type = controller.getRatingType();
            if (type != Rating.RATING_HEART && type != Rating.RATING_THUMB_UP_DOWN) return;
            Rating current = metadata == null ? null : metadata.getRating(MediaMetadata.METADATA_KEY_USER_RATING);
            boolean heart = type == Rating.RATING_HEART;
            boolean activeRating = current != null && (heart ? current.hasHeart() : current.isThumbUp());
            Rating next = activeRating ? Rating.newUnratedRating(type)
                    : heart ? Rating.newHeartRating(true) : Rating.newThumbRating(true);
            int name = heart ? activeRating ? R.string.unfavorite : R.string.favorite
                    : activeRating ? R.string.unlike : R.string.like;
            builder.action(new IslandItem.Action(getString(name), 0, null, () -> controls.setRating(next),
                    "rate:" + type + ":" + activeRating + ":" + track));
        }
    }

    // ---------------------------------------------------------------- system events

    private void showCharge() {
        BatteryManager battery = getSystemService(BatteryManager.class);
        int level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        long left = -1;
        if (preferences.getBoolean("charge_estimate", true)) {
            try { left = battery.computeChargeTimeRemaining(); }
            catch (RuntimeException ignored) { /* OEM may not provide an estimate */ }
        }
        String estimate = left > 0 && left <= 86_400_000L ? getString(R.string.charge_eta,
                android.text.format.DateFormat.getTimeFormat(this).format(
                        new java.util.Date(System.currentTimeMillis() + left))) : "";
        String title = getString(SystemEvents.chargingTitle(this));
        charge = new IslandItem.Builder("charging", IslandItem.CHARGING)
                .title(title)
                .compactTitle(estimate.isEmpty() ? title : estimate)
                .subtitle(estimate.isEmpty() && level >= 0 && level <= 100 ? level + "%" : estimate)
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
            title = getString(R.string.silent);
            color = 0xffff453a;
        } else if (mode == AudioManager.RINGER_MODE_VIBRATE) {
            title = getString(R.string.vibrate);
            color = 0xffff9f0a;
        } else if (mode == AudioManager.RINGER_MODE_NORMAL) {
            title = getString(R.string.ring);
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
        if (preferences.contains("trigger_8")) dev.island.IslandService.playbackChanged();
        List<IslandItem> items = new ArrayList<>(notifications.values());
        main.removeCallbacks(alertExpiry);
        long now = SystemClock.elapsedRealtime();
        IslandItem alert = alerts.current(now, 1000L * preferences.getInt("hold", 5));
        if (alert != null) {
            items.add(alert);
            main.postDelayed(alertExpiry, Math.max(1, alerts.deadline() - now));
        }
        if (charge != null) items.add(charge);
        if (ringer != null) items.add(ringer);
        IslandItem headphone = headphones.current();
        if (headphone != null) items.add(headphone);
        IslandItem event = system.current();
        if (event != null) items.add(event);
        IslandItem optional = dev.island.Advanced.current();
        // Prefer the system recorder's controls over the local capture visibility fallback.
        if (optional != null && (event == null || !event.id.equals(optional.id))
                && (!"recording".equals(optional.kind)
                || items.stream().noneMatch(i -> "recording".equals(i.kind)))) items.add(optional);
        long expiry = Long.MAX_VALUE;
        if(preferredPlayer!=null){
            Session selected=players.get(preferredPlayer);
            if(selected==null||selected.state==null||!IslandConfig.activityEnabled(preferences,
                    selected.controller.getPackageName(),IslandItem.MEDIA))preferredPlayer=null;
        }
        for (Session session : players.values()) {
            IslandItem item;
            if(preferredPlayer!=null&&!preferredPlayer.equals(session.controller.getSessionToken()))continue;
            try { item = session.item(); }
            catch (RuntimeException unavailable) { continue; }
            if (item == null) continue;
            items.add(item);
            long lingers = session.lingers();
            if (lingers > 0) expiry = Math.min(expiry, lingers);
        }
        long wall = System.currentTimeMillis();
        for (IslandItem item : items) {
            if (item.expiresAt > wall) expiry = Math.min(expiry, item.expiresAt - wall);
        }
        items.removeIf(item -> item.expiresAt > 0 && item.expiresAt <= wall
                || !IslandConfig.activityEnabled(preferences, item.packageName, item.kind));
        items.sort((a, b) -> {
            int order = Integer.compare(a.customRank < 0 ? priority(a.kind) : a.customRank,
                    b.customRank < 0 ? priority(b.kind) : b.customRank);
            return order != 0 ? order : Boolean.compare(b.playing, a.playing);
        });
        IslandHub.publish(items, true, alerts.waiting());
        main.removeCallbacks(expire);
        if (expiry != Long.MAX_VALUE) main.postDelayed(expire, expiry + 50L);
    }

    private static int priority(String kind) {
        return IslandItem.priority(kind);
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
        LifecycleTrace.note(this, "listener: disconnected", active);
        // Posts made while disconnected are never delivered, so a reconnect cannot tell which
        // the user saw. Fall back to treating everything before the reconnect as earlier.
        pausedAt = -1;
        detach();
        super.onListenerDisconnected();
        reconnect(this);
    }

    @Override
    protected void dump(java.io.FileDescriptor fd, java.io.PrintWriter out, String[] args) {
        LifecycleTrace.dump(out);
        KeyguardSettle.dump(out);
    }

    @Override
    public void onDestroy() {
        detach();
        images.close();
        super.onDestroy();
    }
}
