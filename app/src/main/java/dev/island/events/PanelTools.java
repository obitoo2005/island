package dev.island.events;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.provider.*;
import android.widget.EditText;

import dev.island.*;

import java.util.*;
import java.util.regex.*;

final class PanelTools {
    private static final String ORDER = "panel_order";
    private static final String[] NAMES = {
        "Flashlight · Quick Settings",
        "Brightness",
        "Media volume",
        "Ringer mode",
        "Do Not Disturb",
        "Wi-Fi",
        "Bluetooth",
        "Battery saver",
        "Screen rotation",
        "Stopwatch",
        "Timers",
        "Alarms",
        LivePanel.CENTER,
        LivePanel.MEDIA,
        LivePanel.BATTERY
    };
    private static final String[] SYSTEM = {
        "",
        Settings.ACTION_DISPLAY_SETTINGS,
        Settings.Panel.ACTION_VOLUME,
        Settings.ACTION_SOUND_SETTINGS,
        "android.settings.ZEN_MODE_SETTINGS",
        Settings.Panel.ACTION_WIFI,
        Settings.ACTION_BLUETOOTH_SETTINGS,
        Settings.ACTION_BATTERY_SAVER_SETTINGS,
        Settings.ACTION_DISPLAY_SETTINGS,
        "",
        AlarmClock.ACTION_SHOW_TIMERS,
        AlarmClock.ACTION_SHOW_ALARMS
    };

    private static void launch(LivePanel p, Intent i) {
        try {
            p.startActivity(i);
        } catch (RuntimeException unavailable) {
            try {
                p.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (RuntimeException ignored) {
                p.toast("Shortcut unavailable");
            }
        }
    }

    static void controls(LivePanel p) {
        String raw = p.prefs.getString(ORDER, "2,5,6,9,10,11,14");
        List<String> ids = new ArrayList<>();
        if (!raw.isEmpty()) Collections.addAll(ids, raw.split(","));
        p.button("Edit controls", () -> order(p, ids));
        for (String id : ids) {
            if (id.startsWith("app:")) {
                String pkg = id.substring(4);
                String label = pkg;
                try {
                    var pm = p.getPackageManager();
                    label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                } catch (Exception ignored) {
                }
                p.button(
                        label,
                        () -> {
                            Intent i = p.getPackageManager().getLaunchIntentForPackage(pkg);
                            if (i != null) launch(p, i);
                            else p.toast("App unavailable");
                        });
                continue;
            }
            int i = Integer.parseInt(id);
            if (i == 9) {
                p.button(
                        Tools.stopwatchRunning(p)
                                ? "Pause stopwatch"
                                : Tools.stopwatchActive(p) ? "Resume stopwatch" : "Start stopwatch",
                        () -> {
                            Tools.toggleStopwatch(p);
                            p.show();
                        });
                if (Tools.stopwatchActive(p))
                    p.button(
                            "Reset stopwatch",
                            () -> {
                                Tools.resetStopwatch(p);
                                p.show();
                            });
            } else if (i == 0)
                p.button(
                        NAMES[i],
                        () -> {
                            if (!IslandService.quickSettings())
                                p.toast("Swipe down to open Quick Settings and tap Flashlight");
                        });
            else if (i >= 12) p.button(NAMES[i], () -> LivePanel.open(p, NAMES[i]));
            else p.button(NAMES[i], () -> launch(p, new Intent(SYSTEM[i])));
        }
    }

    private static void order(LivePanel p, List<String> ids) {
        p.page.removeAllViews();
        p.note("Controls appear in this order");
        p.button(
                "Save controls",
                () -> {
                    p.prefs.edit().putString(ORDER, String.join(",", ids)).apply();
                    p.show();
                });
        p.button(
                "Add system control",
                () ->
                        p.choose(
                                "Add",
                                NAMES,
                                i -> {
                                    if (!ids.contains("" + i)) ids.add("" + i);
                                    order(p, ids);
                                }));
        p.button(
                "Add favorite app",
                () ->
                        p.apps(
                                pkg -> {
                                    if (!ids.contains("app:" + pkg)) ids.add("app:" + pkg);
                                    order(p, ids);
                                }));
        p.button("Cancel", p::show);
        for (String id : ids) {
            String name = id.startsWith("app:") ? id.substring(4) : NAMES[Integer.parseInt(id)];
            p.button(
                    name,
                    () ->
                            p.choose(
                                    name,
                                    new String[] {"Move up", "Move down", "Remove"},
                                    i -> {
                                        int pos = ids.indexOf(id);
                                        if (i == 2) ids.remove(pos);
                                        else
                                            Collections.swap(
                                                    ids,
                                                    pos,
                                                    Math.max(
                                                            0,
                                                            Math.min(
                                                                    ids.size() - 1,
                                                                    pos + (i == 0 ? -1 : 1))));
                                        order(p, ids);
                                    }));
        }
    }

    static void outputs(LivePanel p) {
        AudioManager a = p.getSystemService(AudioManager.class);
        Set<String> devices = new LinkedHashSet<>();
        for (AudioDeviceInfo d : a.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                    || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                    || t == AudioDeviceInfo.TYPE_USB_HEADSET
                    || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                    || t == AudioDeviceInfo.TYPE_HEARING_AID
                    || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || t == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                devices.add(d.getProductName().toString());
        }
        for (String name : devices) p.note("Connected audio · " + name);
    }

    private static final Pattern LEVEL =
            Pattern.compile(
                    "(?i)\\b(left|right|case|earbuds?|headset|headphones?|airpods?|buds|bluetooth)\\b[^%\\d]{0,22}(100|[1-9]?\\d)\\s*%");

    static void battery(LivePanel p) {
        p.button("Refresh battery information", p::show);
        Intent i = p.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i != null) {
            int pct =
                    ProgressSignal.percent(
                            i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                            i.getIntExtra(BatteryManager.EXTRA_SCALE, 0),
                            false);
            int plug = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            String status =
                    switch (i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
                        case BatteryManager.BATTERY_STATUS_CHARGING -> "Charging";
                        case BatteryManager.BATTERY_STATUS_FULL -> "Full";
                        case BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging";
                        case BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging";
                        default -> "Phone";
                    };
            p.note(status + (pct >= 0 ? " · " + pct + "%" : ""));
            if (plug != 0)
                p.note(
                        "Power · "
                                + switch (plug) {
                                    case 1 -> "AC";
                                    case 2 -> "USB";
                                    case 4 -> "Wireless";
                                    case 8 -> "Dock";
                                    default -> "External";
                                });
            if (i.hasExtra(BatteryManager.EXTRA_TEMPERATURE))
                p.note(
                        "Battery temperature · "
                                + i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
                                + " °C");
            BatteryManager bm = p.getSystemService(BatteryManager.class);
            long left = bm.isCharging() ? bm.computeChargeTimeRemaining() : -1;
            if (left > 0)
                p.note(
                        "Android estimate · full at "
                                + android.text.format.DateFormat.getTimeFormat(p)
                                        .format(new Date(System.currentTimeMillis() + left)));
        }
        outputs(p);
        for (String level : Advanced.accessoryLevels()) p.note(level);
        IslandListener l = IslandListener.available();
        if (l != null)
            try {
                for (var s : l.getActiveNotifications()) {
                    String pkg = s.getPackageName();
                    if (!l.allowed(s)
                            || l.isMessage(s)
                            || !l.visibleText(pkg)
                            || !s.isOngoing()
                            || !IslandConfig.activityEnabled(p.prefs, pkg, "bluetooth")) continue;
                    String text = String.join(" ", l.words(s.getNotification()));
                    if (!text.toLowerCase(Locale.ROOT)
                            .matches(
                                    ".*(battery|earbud|airpod|bluetooth|headphone|headset|buds).*"))
                        continue;
                    Matcher m = LEVEL.matcher(text);
                    while (m.find())
                        p.note(l.appLabel(pkg) + " · " + m.group(1) + " " + m.group(2) + "%");
                }
            } catch (RuntimeException ignored) {
            }
        p.button(
                "Bluetooth settings",
                () -> launch(p, new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
    }

    static void media(LivePanel p) {
        p.button("Refresh sessions", p::show);
        outputs(p);
        IslandListener l = IslandListener.available();
        if (l == null) p.note("Enable notification access to use media sessions.");
        else {
            p.button("Follow active playback", () -> l.choosePlayer(null));
            for (MediaController c : l.controllers())
                try {
                    session(p, l, c);
                } catch (RuntimeException ended) {
                }
        }
        EditText sync =
                p.input(
                        "Lyrics offset in ms · positive advances lyrics (±10000)",
                        Integer.toString(p.prefs.getInt("look_lyric_offset", 0)));
        sync.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER
                        | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        p.button(
                "Apply lyrics offset",
                () -> {
                    try {
                        int value = Integer.parseInt(sync.getText().toString());
                        if (value >= -10000 && value <= 10000) {
                            p.prefs.edit().putInt("look_lyric_offset", value).apply();
                            p.toast("Lyrics offset saved");
                            return;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                    p.toast("Enter a value from −10000 to 10000");
                });
    }

    private static void session(LivePanel p, IslandListener l, MediaController c) {
        var state = c.getPlaybackState();
        if (state == null) return;
        var metadata = c.getMetadata();
        String pkg = c.getPackageName();
        p.note(
                l.appLabel(pkg)
                        + (metadata == null
                                ? ""
                                : " · "
                                        + Objects.toString(
                                                metadata.getDescription().getTitle(), "")));
        p.button(
                "Show this session",
                () -> {
                    if (IslandListener.available() == l) l.choosePlayer(c);
                });
        var controls = c.getTransportControls();
        long flags = state.getActions();
        class Command {
            void run(long flag, Runnable action) {
                try {
                    if (IslandListener.available() == l
                            && l.controllers().contains(c)
                            && c.getPlaybackState() != null
                            && (c.getPlaybackState().getActions() & flag) != 0) {
                        action.run();
                        return;
                    }
                } catch (RuntimeException ignored) {
                }
                p.toast("Session action unavailable");
            }

            void add(String label, long flag, Runnable action) {
                if ((flags & flag) != 0) p.button(label, () -> run(flag, action));
            }
        }
        Command command = new Command();
        command.add("Play", PlaybackState.ACTION_PLAY, controls::play);
        command.add("Pause", PlaybackState.ACTION_PAUSE, controls::pause);
        command.add("Rewind", PlaybackState.ACTION_REWIND, controls::rewind);
        command.add("Fast forward", PlaybackState.ACTION_FAST_FORWARD, controls::fastForward);
        command.add("Previous", PlaybackState.ACTION_SKIP_TO_PREVIOUS, controls::skipToPrevious);
        command.add("Next", PlaybackState.ACTION_SKIP_TO_NEXT, controls::skipToNext);
        if ((flags & PlaybackState.ACTION_SEEK_TO) != 0 && state.getPosition() >= 0)
            for (int delta : new int[] {-15, 30})
                command.add(
                        delta < 0 ? "Back 15 seconds" : "Forward 30 seconds",
                        PlaybackState.ACTION_SEEK_TO,
                        () -> {
                            var current = c.getPlaybackState();
                            long pos = current.getPosition();
                            if (pos < 0) return;
                            if (current.getState() == PlaybackState.STATE_PLAYING
                                    && current.getLastPositionUpdateTime() > 0)
                                pos +=
                                        (long)
                                                ((SystemClock.elapsedRealtime()
                                                                - current
                                                                        .getLastPositionUpdateTime())
                                                        * current.getPlaybackSpeed());
                            long duration =
                                    metadata == null
                                            ? 0
                                            : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
                            controls.seekTo(
                                    Math.max(
                                            0,
                                            Math.min(
                                                    duration > 0 ? duration : Long.MAX_VALUE,
                                                    pos + delta * 1000L)));
                        });
        if (Build.VERSION.SDK_INT >= 29 && (flags & PlaybackState.ACTION_SET_PLAYBACK_SPEED) != 0) {
            p.button(
                    "Playback speed",
                    () ->
                            p.choose(
                                    "Speed",
                                    new String[] {"0.75×", "1×", "1.25×", "1.5×", "1.75×", "2×"},
                                    i ->
                                            command.run(
                                                    PlaybackState.ACTION_SET_PLAYBACK_SPEED,
                                                    () ->
                                                            controls.setPlaybackSpeed(
                                                                    .75f + .25f * i))));
        }
        if ((flags & PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM) != 0 && c.getQueue() != null)
            for (var q : c.getQueue())
                if (q.getQueueId() != MediaSession.QueueItem.UNKNOWN_ID)
                    command.add(
                            "Jump to " + q.getDescription().getTitle(),
                            PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM,
                            () -> {
                                var queue = c.getQueue();
                                if (queue != null
                                        && queue.stream()
                                                .anyMatch(x -> x.getQueueId() == q.getQueueId()))
                                    controls.skipToQueueItem(q.getQueueId());
                            });
    }
}
