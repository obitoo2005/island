package dev.island.events;

import android.app.AlarmManager;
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
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.hardware.camera2.CameraManager;
import android.media.MediaRouter2;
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
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.database.Cursor;
import android.net.Uri;
import android.Manifest;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.format.DateUtils;
import android.util.Log;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.island.HeadphoneConnections;
import dev.island.IslandHub;
import dev.island.Prefs;
import dev.island.Recovery;
import dev.island.ui.Glyphs;
import dev.island.ui.IslandItem;

/**
 * Finds live activities in ongoing notifications, media sessions and system events, and turns
 * new messages into banners.
 */
public final class IslandListener extends NotificationListenerService {
    private static final String TAG = "Island";
    private static final long PAUSED_LINGER = 180_000L;
    private static final long TRANSIENT = 3_000L;
    private static final long MESSAGE_SHOWN = 6_000L;
    /** Voice and screen recorders whose ongoing notification means "recording now". */
    /** Wallet apps whose notifications after a tap-to-pay become a "Paid" notice. */
    private static final Set<String> WALLETS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
            "com.samsung.android.samsungpay.gear", "com.paypal.android.p2pmobile"));
    private static final Set<String> RECORDERS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.recorder", "com.sec.android.app.voicenote", "com.android.soundrecorder",
            "com.miui.screenrecorder", "com.coloros.soundrecorder", "com.oplus.soundrecorder",
            "com.oneplus.soundrecorder", "com.huawei.soundrecorder", "com.samsung.android.app.smartcapture"));
    private static IslandListener connected;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, IslandItem> notifications = new LinkedHashMap<>();
    private final Map<MediaSession.Token, Session> players = new LinkedHashMap<>();
    private final LruCache<String, Drawable> appIcons = new LruCache<>(16);
    private final LruCache<String, Drawable> smallIcons = new LruCache<>(24);
    /** Message banners on screen, newest last, and when each one leaves. */
    private final Map<String, IslandItem> messages = new LinkedHashMap<>();
    private final Map<String, Long> messageExpiry = new HashMap<>();
    /** The last message text shown per notification, so a repost doesn't show it again. */
    private final Map<String, String> messageSeen = new LinkedHashMap<>();
    /** The longest time left each countdown has shown, which is the length it was set for. */
    private final Map<String, Long> timerTotals = new HashMap<>();
    private final Runnable expireMessages = this::expireMessages;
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
                if (active && on(Prefs.EVENT_CHARGING)) showCharge();
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                clearCharge.run();
                if (active) events.unplugged(batteryLevel());
            } else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(action)) {
                if (active && !isInitialStickyBroadcast() && on(Prefs.EVENT_RINGER)) {
                    showRinger(intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1));
                }
            } else if (AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED.equals(action)) {
                if (active) {
                    alarms.refresh(on(Prefs.ALARM_SET));
                    scheduleRender();
                }
            } else {
                boolean wasActive = active;
                refresh();
                if (Intent.ACTION_USER_PRESENT.equals(action) && active && !wasActive) events.unlocked();
            }
        }
    };

    private MediaSessionManager media;
    private HeadphoneConnections headphones;
    private Torch torch;
    private Alarms alarms;
    private SystemEvents events;
    private NetworkRate rate;
    private Lyrics lyrics;
    private Weather weather;
    private Steps steps;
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
        headphones = new HeadphoneConnections(this, preferences, this::scheduleRender);
        torch = new Torch(getSystemService(CameraManager.class), main, this::scheduleRender);
        alarms = new Alarms(this, main, this::scheduleRender);
        events = new SystemEvents(this, main, preferences, this::scheduleRender);
        rate = new NetworkRate(main, this::scheduleRender);
        lyrics = new Lyrics(this::scheduleRender);
        weather = new Weather(this, preferences, this::scheduleRender);
        steps = new Steps(this, preferences);
        if (Prefs.on(preferences, Prefs.KEEP_ALIVE)) dev.island.KeepAlive.start(this);
        IslandHub.setSources(this::scheduleRender);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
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
                // Notifications already in the shade are activities, never new message banners.
                for (StatusBarNotification notification : snapshot) updateNotification(notification, false);
            }
            ComponentName listener = new ComponentName(this, IslandListener.class);
            media.addOnActiveSessionsChangedListener(sessionsChanged, listener, main);
            observingSessions = true;
            updatePlayers(media.getActiveSessions(listener));
        } catch (SecurityException disconnected) {
            // The notification grant can change while the system is delivering a callback.
        }
        headphones.setWatching(true);
        torch.setWatching(true);
        events.setWatching(true);
        steps.setWatching(true);
        alarms.refresh(false);
        scheduleRender();
    }

    private void stopSources() {
        main.removeCallbacks(render);
        main.removeCallbacks(expire);
        main.removeCallbacks(clearCharge);
        main.removeCallbacks(clearRinger);
        main.removeCallbacks(expireMessages);
        charge = null;
        ringer = null;
        headphones.setWatching(false);
        torch.setWatching(false);
        events.setWatching(false);
        steps.setWatching(false);
        alarms.stop();
        rate.setRunning(false);
        messages.clear();
        messageExpiry.clear();
        timerTotals.clear();
        if (observingSessions) {
            media.removeOnActiveSessionsChangedListener(sessionsChanged);
            observingSessions = false;
        }
        for (Session player : players.values()) player.controller.unregisterCallback(player);
        players.clear();
        notifications.clear();
        IslandHub.publish(Collections.emptyList(), false, null);
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void onNotificationPosted(StatusBarNotification notification) {
        if (active && updateNotification(notification, true)) scheduleRender();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        if (notification == null) return;
        String key = notification.getKey();
        timerTotals.remove(key);
        messageSeen.remove(key);
        boolean changed = notifications.remove(key) != null;
        changed |= messages.remove("message:" + key) != null;
        if (changed) scheduleRender();
    }

    @Override
    public void onInterruptionFilterChanged(int interruptionFilter) {
        if (active) events.doNotDisturb(interruptionFilter);
    }

    /** {@code fresh} is true for a notification that was just posted, rather than found later. */
    private boolean updateNotification(StatusBarNotification sbn, boolean fresh) {
        if (sbn == null) return false;
        IslandItem previous = notifications.remove(sbn.getKey());
        Notification n = sbn.getNotification();
        if (n == null || n.visibility == Notification.VISIBILITY_SECRET
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || hidden(sbn.getPackageName())) {
            return previous != null;
        }
        if (fresh && !sbn.isOngoing()) remember(sbn, n);
        if (!sbn.isOngoing()) {
            boolean shown = fresh && updateMessage(sbn);
            return previous != null || shown;
        }
        Bundle e = n.extras;
        boolean chronometer = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE), "");
        String detail = text(e.getCharSequence(Notification.EXTRA_TEXT), "");
        String kind;
        if (Notification.CATEGORY_CALL.equals(n.category)) kind = IslandItem.CALL;
        else if (isRecording(sbn.getPackageName(), title, detail, chronometer)) {
            if (!on(Prefs.RECORDING)) return previous != null;
            kind = IslandItem.RECORDING;
        }
        else if (Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_STOPWATCH.equals(n.category)) kind = IslandItem.TIMER;
        else if (Notification.CATEGORY_NAVIGATION.equals(n.category)) kind = IslandItem.NAVIGATION;
        else if (e.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) kind = IslandItem.PROGRESS;
        else if (chronometer && !Notification.CATEGORY_TRANSPORT.equals(n.category)) kind = IslandItem.TIMER;
        else return previous != null;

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
        if (IslandItem.CALL.equals(kind)) {
            describeCall(item, n, chronometer);
        } else if (IslandItem.RECORDING.equals(kind)) {
            item.title(title.isEmpty() || title.equals(appLabel(pkg)) ? "Recording" : title)
                    .glyph(null)
                    .symbol(Glyphs.RECORD)
                    .accent(0xffff453a);
            if (!chronometer && n.when > 0 && n.when <= now) {
                item.clock(SystemClock.elapsedRealtime() - (now - n.when), false);
            }
        } else if (IslandItem.NAVIGATION.equals(kind)) {
            // Maps apps draw the next turn as the large icon.
            Drawable turn = load(n.getLargeIcon());
            if (turn != null) item.glyph(null).icon(turn);
        }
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
        if (IslandItem.TIMER.equals(kind)) {
            IslandItem draft = item.build();
            if (draft.hasClock() && draft.countDown) {
                long left = draft.clockBase - SystemClock.elapsedRealtime();
                Long known = timerTotals.get(sbn.getKey());
                long length = known == null ? left : Math.max(known, left);
                timerTotals.put(sbn.getKey(), length);
                item.total(length);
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

    private boolean hidden(String pkg) {
        return Prefs.apps(preferences, Prefs.HIDDEN_APPS).contains(pkg);
    }

    /** Keeps a short in-memory history, and turns wallet receipts into a "Paid" notice. */
    private void remember(StatusBarNotification sbn, Notification n) {
        String pkg = sbn.getPackageName();
        if (getPackageName().equals(pkg)) return;
        String title = text(n.extras.getCharSequence(Notification.EXTRA_TITLE), "");
        String body = text(n.extras.getCharSequence(Notification.EXTRA_TEXT), "");
        if (title.isEmpty() && body.isEmpty()) return;
        if (on(Prefs.HISTORY)) History.add(sbn.getPostTime(), appLabel(pkg), title, body);
        if (WALLETS.contains(pkg) && !Notification.CATEGORY_MESSAGE.equals(n.category)) {
            String amount = Messages.amount(title + " " + body);
            if (amount != null) events.paid(amount);
        }
    }

    private void describeCall(IslandItem.Builder item, Notification n, boolean chronometer) {
        Bundle e = n.extras;
        Person caller = null;
        try {
            caller = Build.VERSION.SDK_INT >= 33
                    ? e.getParcelable(Notification.EXTRA_CALL_PERSON, Person.class)
                    : e.getParcelable(Notification.EXTRA_CALL_PERSON);
        } catch (RuntimeException unreadable) {
            caller = null;
        }
        Drawable avatar = load(caller != null && caller.getIcon() != null ? caller.getIcon() : n.getLargeIcon());
        if (avatar == null && caller != null) avatar = contactPhoto(caller.getUri());
        if (avatar != null) item.avatar(avatar);
        if (caller != null && caller.getName() != null && caller.getName().length() > 0) {
            item.title(caller.getName().toString());
        }
        // CallStyle marks the call type; older dialers only give a full-screen intent while ringing.
        int type = e.getInt("android.callType", 0);
        boolean ringing = type == 1 || type == 0 && n.fullScreenIntent != null && !chronometer;
        item.banner(ringing);
    }

    /** The caller's picture from Contacts, when that is turned on and allowed. */
    private Drawable contactPhoto(String uri) {
        if (uri == null || !on(Prefs.CONTACT_PHOTOS)
                || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        Uri lookup;
        if (uri.startsWith("tel:")) {
            lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(uri.substring(4)));
        } else if (uri.startsWith("content://com.android.contacts")) {
            lookup = Uri.parse(uri);
        } else {
            return null;
        }
        String[] columns = {ContactsContract.Contacts.PHOTO_URI};
        try (Cursor cursor = getContentResolver().query(lookup, columns, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            String photo = cursor.getString(0);
            return photo == null ? null : load(Icon.createWithContentUri(photo));
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static boolean isRecording(String pkg, String title, String detail, boolean chronometer) {
        if (RECORDERS.contains(pkg)) return true;
        String words = (title + " " + detail).toLowerCase(Locale.ROOT);
        boolean says = words.contains("recording") || words.contains("screen record");
        return says && (chronometer || "com.android.systemui".equals(pkg) || pkg.contains("record"));
    }

    private Drawable load(Icon icon) {
        if (icon == null) return null;
        try {
            return icon.loadDrawable(this);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    // ---------------------------------------------------------------- messages

    private boolean updateMessage(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (!on(Prefs.MESSAGES) || getPackageName().equals(sbn.getPackageName()) || !Messages.isMessage(n)) {
            return false;
        }
        Ranking ranking = new Ranking();
        RankingMap map = getCurrentRanking();
        if (map != null && map.getRanking(sbn.getKey(), ranking)
                && (ranking.getImportance() < NotificationManager.IMPORTANCE_DEFAULT
                || !ranking.matchesInterruptionFilter() || ranking.isSuspended())) {
            // Silent, filtered by Do Not Disturb, or from a paused app: the shade doesn't pop it up either.
            return false;
        }
        String key = sbn.getKey();
        String fingerprint = Messages.fingerprint(n);
        if (fingerprint.equals(messageSeen.get(key))) return false;
        messageSeen.remove(key);
        if (messageSeen.size() >= 64) messageSeen.remove(messageSeen.keySet().iterator().next());
        messageSeen.put(key, fingerprint);
        String pkg = sbn.getPackageName();
        IslandItem item = Messages.build(this, sbn, appLabel(pkg), appIcon(pkg), on(Prefs.MESSAGE_TEXT),
                () -> dismissMessage(key));
        messages.remove(item.id);
        while (messages.size() >= 3) {
            String oldest = messages.keySet().iterator().next();
            messages.remove(oldest);
            messageExpiry.remove(oldest);
        }
        messages.put(item.id, item);
        messageExpiry.put(item.id, SystemClock.uptimeMillis() + MESSAGE_SHOWN);
        scheduleMessageExpiry();
        return true;
    }

    private void dismissMessage(String key) {
        boolean removed = messages.remove("message:" + key) != null;
        messageExpiry.remove("message:" + key);
        if (on(Prefs.MESSAGE_CLEAR)) {
            try {
                cancelNotification(key);
            } catch (RuntimeException disconnected) {
                Log.w(TAG, "Could not clear message", disconnected);
            }
        }
        if (removed) scheduleRender();
    }

    private void expireMessages() {
        long now = SystemClock.uptimeMillis();
        boolean changed = false;
        for (Map.Entry<String, Long> entry : new ArrayList<>(messageExpiry.entrySet())) {
            if (entry.getValue() <= now) {
                messageExpiry.remove(entry.getKey());
                changed |= messages.remove(entry.getKey()) != null;
            }
        }
        scheduleMessageExpiry();
        if (changed) scheduleRender();
    }

    private void scheduleMessageExpiry() {
        main.removeCallbacks(expireMessages);
        long next = Long.MAX_VALUE;
        for (long at : messageExpiry.values()) next = Math.min(next, at);
        if (next != Long.MAX_VALUE) main.postAtTime(expireMessages, next + 20L);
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
            if (hidden(pkg)) return null;
            String album = metadata == null ? "" : text(metadata.getText(MediaMetadata.METADATA_KEY_ALBUM), "");
            dev.island.ui.LyricLines words = on(Prefs.LYRICS) && !title.isEmpty()
                    ? lyrics.lookup(title, artist, album, metadata == null ? 0L
                            : Math.max(0L, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)))
                    : null;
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
            IslandItem.Action extra = null;
            List<PlaybackState.CustomAction> custom = state.getCustomActions();
            if (custom != null && !custom.isEmpty()) {
                PlaybackState.CustomAction first = custom.get(0);
                extra = new IslandItem.Action(text(first.getName(), "More"), IslandItem.Action.DEFAULT, null,
                        () -> controls.sendCustomAction(first, null), customIcon(pkg, first.getIcon()));
            }
            IslandItem.Action route = new IslandItem.Action("Audio output", IslandItem.Action.DEFAULT, null,
                    () -> showOutputs(pkg));
            boolean seekable = (actions & PlaybackState.ACTION_SEEK_TO) != 0 && duration > 0;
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
                    .extras(extra, route)
                    .seek(seekable ? controls::seekTo : null)
                    .lyrics(words)
                    .build();
        }
    }

    private final LruCache<String, Drawable> customIcons = new LruCache<>(12);

    /** A player's custom button keeps its picture in the player's own resources. */
    private Drawable customIcon(String pkg, int resource) {
        if (resource == 0) return null;
        String key = pkg + ":" + resource;
        Drawable icon = customIcons.get(key);
        if (icon == null) {
            try {
                icon = getPackageManager().getResourcesForApplication(pkg).getDrawable(resource, null);
                if (icon == null) return null;
                icon = icon.mutate();
                customIcons.put(key, icon);
            } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
                return null;
            }
        }
        return icon;
    }

    /** Opens Android's own picker for the speaker or headphones that play this app's audio. */
    private void showOutputs(String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(this).showSystemOutputSwitcher()) {
                return;
            }
        } catch (RuntimeException unavailable) {
            // Fall back to the Settings panel below.
        }
        try {
            startActivity(new Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                    .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException unavailable) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException missing) {
                Log.w(TAG, "No audio output picker", missing);
            }
        }
    }

    // ---------------------------------------------------------------- system events

    private boolean on(String key) {
        return Prefs.on(preferences, key);
    }

    private int batteryLevel() {
        BatteryManager battery = getSystemService(BatteryManager.class);
        int level = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return level >= 0 && level <= 100 ? level : -1;
    }

    private void showCharge() {
        int level = batteryLevel();
        long untilFull = getSystemService(BatteryManager.class).computeChargeTimeRemaining();
        String detail = level >= 0 ? level + "%" : "";
        if (untilFull > 60_000L) {
            detail = (detail.isEmpty() ? "" : detail + " · ") + "Full in " + Alarms.sleep(untilFull);
        }
        charge = new IslandItem.Builder("charging", IslandItem.CHARGING)
                .title("Charging")
                .subtitle(detail)
                .level(level)
                .wide(true)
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
        List<IslandItem> newest = new ArrayList<>(messages.values());
        Collections.reverse(newest);
        items.addAll(newest);
        if (charge != null) items.add(charge);
        if (ringer != null) items.add(ringer);
        IslandItem headphone = headphones.current();
        if (headphone != null) items.add(headphone);
        IslandItem notice = events.current();
        if (notice != null) items.add(notice);
        IslandItem hotspot = events.hotspot();
        if (hotspot != null) items.add(hotspot);
        if (on(Prefs.TORCH)) {
            IslandItem light = torch.item();
            if (light != null) items.add(light);
        }
        IslandItem alarmBanner = alarms.banner();
        if (alarmBanner != null) items.add(alarmBanner);
        if (on(Prefs.ALARM)) {
            IslandItem upcoming = alarms.upcoming();
            if (upcoming != null) items.add(upcoming);
        }
        showRates(items);
        long expiry = Long.MAX_VALUE;
        for (Session session : players.values()) {
            IslandItem item = session.item();
            if (item == null) continue;
            items.add(item);
            long lingers = session.lingers();
            if (lingers > 0) expiry = Math.min(expiry, lingers);
        }
        items.sort((a, b) -> Integer.compare(priority(a), priority(b)));
        IslandHub.publish(items, true, on(Prefs.DASHBOARD) ? dashboard() : null);
        main.removeCallbacks(expire);
        if (expiry != Long.MAX_VALUE) main.postDelayed(expire, expiry + 50L);
    }

    private static int priority(IslandItem item) {
        switch (item.kind) {
            case IslandItem.CALL: return 0;
            case IslandItem.MESSAGE:
            case IslandItem.RINGER:
            case IslandItem.CHARGING:
            case IslandItem.HEADPHONES:
            case IslandItem.EVENT: return 1;
            case IslandItem.ALARM: return item.wide ? 1 : 6;
            case IslandItem.RECORDING:
            case IslandItem.NAVIGATION: return 2;
            case IslandItem.TIMER: return 3;
            case IslandItem.MEDIA: return 4;
            default: return 5;
        }
    }

    /** Adds the phone's download and upload speed to downloads, when that is turned on. */
    private void showRates(List<IslandItem> items) {
        boolean downloading = false;
        if (on(Prefs.NETWORK_SPEED)) {
            for (IslandItem item : items) downloading |= IslandItem.PROGRESS.equals(item.kind);
        }
        rate.setRunning(downloading);
        String speed = rate.text();
        if (!downloading || speed.isEmpty()) return;
        for (int i = 0; i < items.size(); i++) {
            IslandItem item = items.get(i);
            if (!IslandItem.PROGRESS.equals(item.kind)) continue;
            items.set(i, new IslandItem.Builder(item)
                    .subtitle(item.subtitle.isEmpty() ? speed : item.subtitle + " · " + speed)
                    .build());
        }
    }

    /** What the idle island opens into: the date, battery, next alarm and a few shortcuts. */
    private IslandItem dashboard() {
        long now = System.currentTimeMillis();
        BatteryManager battery = getSystemService(BatteryManager.class);
        String date = DateUtils.formatDateTime(this, now, DateUtils.FORMAT_SHOW_WEEKDAY
                | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_NO_YEAR | DateUtils.FORMAT_ABBREV_WEEKDAY);
        int walked = steps.today();
        if (walked >= 0) {
            date += " · " + java.text.NumberFormat.getIntegerInstance().format(walked) + " steps";
        }
        IslandItem.Builder panel = new IslandItem.Builder("dashboard", IslandItem.DASHBOARD)
                .title(date)
                .note(weather.summary(), weather.symbol())
                .subtitle(alarms.summary())
                .level(batteryLevel())
                .accent(battery != null && battery.isCharging() ? 0xff30d158 : 0)
                .open(activity(1, new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        if (torch.available()) {
            panel.action(new IslandItem.Action(torch.on() ? "Light off" : "Flashlight", IslandItem.Action.TORCH,
                    null, torch::toggle));
        }
        panel.action(new IslandItem.Action("5 min", IslandItem.Action.DEFAULT, timer(5), null));
        panel.action(new IslandItem.Action("15 min", IslandItem.Action.DEFAULT, timer(15), null));
        int code = 200;
        for (String pkg : Prefs.apps(preferences, Prefs.PINNED)) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) continue;
            panel.shortcut(new IslandItem.Action(appLabel(pkg), IslandItem.Action.DEFAULT,
                    activity(code++, launch), null, appIcon(pkg)));
            if (code == 204) break;
        }
        return panel.build();
    }

    private PendingIntent timer(int minutes) {
        return activity(100 + minutes, new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
    }

    private PendingIntent activity(int code, Intent intent) {
        return PendingIntent.getActivity(this, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void detach() {
        if (connected != this) return;
        connected = null;
        IslandHub.setSources(null);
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
