package dev.island;

import android.app.NotificationManager;
import android.content.*;
import android.content.res.Configuration;
import android.media.*;
import android.os.*;

import java.util.*;

/**
 * Applies a selected subset of a saved profile only at trigger boundaries. Undo records live in the
 * same preference transaction so they survive process death.
 */
public final class AutoProfiles extends AudioDeviceCallback
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    public static final String[] LABELS = {
        "Game mode",
        "Battery saver",
        "Charging",
        "Bluetooth audio",
        "Headphones",
        "Landscape",
        "Do Not Disturb",
        "Time window",
        "Selected app playing media"
    };
    private final Context context;
    private final SharedPreferences prefs, profiles;
    private final AudioManager audio;
    private boolean watching;
    private static final String CURRENT = "auto_current", UNDO = "auto_undo:", SET = "auto_set:";

    AutoProfiles(Context c) {
        context = c;
        prefs = IslandConfig.prefs(c);
        profiles = c.getSharedPreferences("profiles", 0);
        audio = c.getSystemService(AudioManager.class);
        prefs.registerOnSharedPreferenceChangeListener(this);
        profiles.registerOnSharedPreferenceChangeListener(this);
        check();
    }

    void close() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        profiles.unregisterOnSharedPreferenceChangeListener(this);
        if (watching) audio.unregisterAudioDeviceCallback(this);
        restore(prefs);
    }

    public static boolean selectable(String key) {
        return key.startsWith("look_")
                || key.startsWith("shape_")
                || key.startsWith("show_")
                || Set.of(
                                "idle",
                                "stack",
                                "haptics",
                                "event_haptics",
                                "media_actions",
                                "output",
                                "reverse_swipe",
                                "landscape",
                                "activity_switcher",
                                "idle_tools",
                                "tap",
                                "double_tap",
                                "hold_action",
                                "hold",
                                "auto_close",
                                "linger")
                        .contains(key);
    }

    public static Map<String, Object> values(Context c, String profile) {
        try {
            Map<String, Object> map =
                    ProfileManager.decode(
                            c.getSharedPreferences("profiles", 0).getString(profile, ""));
            map.keySet().removeIf(k -> !selectable(k));
            return map;
        } catch (Exception absent) {
            return Collections.emptyMap();
        }
    }

    @Override
    public void onAudioDevicesAdded(AudioDeviceInfo[] d) {
        check();
    }

    @Override
    public void onAudioDevicesRemoved(AudioDeviceInfo[] d) {
        check();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String k) {
        if (p == profiles
                || k == null
                || k.equals("game_mode")
                || k.equals("enabled")
                || k.equals("auto_enabled")
                || k.startsWith("trigger_")) check();
    }

    static boolean within(int minute, int start, int end) {
        return start == end
                ? false
                : start < end ? minute >= start && minute < end : minute >= start || minute < end;
    }

    void check() {
        boolean enabled =
                prefs.getBoolean("auto_enabled", false) && prefs.getBoolean("enabled", false);
        boolean need = enabled && (prefs.contains("trigger_3") || prefs.contains("trigger_4"));
        if (need != watching) {
            watching = need;
            if (need) audio.registerAudioDeviceCallback(this, new Handler(Looper.getMainLooper()));
            else audio.unregisterAudioDeviceCallback(this);
        }
        if (!enabled) {
            restore(prefs);
            return;
        }
        boolean bt = false, phones = false;
        if (need)
            for (var d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                bt |=
                        t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                                || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                                || t == AudioDeviceInfo.TYPE_BLE_SPEAKER
                                || t == AudioDeviceInfo.TYPE_HEARING_AID;
                phones |=
                        t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                                || t == AudioDeviceInfo.TYPE_USB_HEADSET
                                || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES;
            }
        for (int i = 0; i < LABELS.length; i++) {
            String key = "trigger_" + i, name = prefs.getString(key, null);
            if (name == null || !profiles.contains(name)) continue;
            boolean match =
                    switch (i) {
                        case 0 -> prefs.getBoolean("game_mode", false);
                        case 1 -> context.getSystemService(PowerManager.class).isPowerSaveMode();
                        case 2 -> context.getSystemService(BatteryManager.class).isCharging();
                        case 3 -> bt;
                        case 4 -> phones;
                        case 5 ->
                                context.getResources().getConfiguration().orientation
                                        == Configuration.ORIENTATION_LANDSCAPE;
                        case 6 ->
                                context.getSystemService(NotificationManager.class)
                                                .getCurrentInterruptionFilter()
                                        > 1;
                        case 8 ->
                                dev.island.events.IslandListener.mediaPlaying(
                                        prefs.getString("trigger_app", null));
                        default -> {
                            Calendar c = Calendar.getInstance();
                            yield within(
                                    c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE),
                                    prefs.getInt("trigger_start", 1320),
                                    prefs.getInt("trigger_end", 420));
                        }
                    };
            if (!match) continue;
            String token =
                    key
                            + "/"
                            + name
                            + "/"
                            + profiles.getString(name, "").hashCode()
                            + "/"
                            + prefs.getStringSet(key + "_keys", Collections.emptySet()).hashCode();
            if (token.equals(prefs.getString(CURRENT, null))) return;
            Map<String, Object> selected = new TreeMap<>(values(context, name));
            selected.keySet().retainAll(prefs.getStringSet(key + "_keys", Collections.emptySet()));
            if (!selected.isEmpty()) {
                transition(prefs, token, selected);
                return;
            }
        }
        restore(prefs);
    }

    private static void put(SharedPreferences.Editor e, String k, Object v) {
        if (v instanceof Boolean b) e.putBoolean(k, b);
        else if (v instanceof Integer i) e.putInt(k, i);
        else e.remove(k);
    }

    static void restore(SharedPreferences p) {
        if (p.contains(CURRENT)) transition(p, null, Collections.emptyMap());
    }

    static void transition(SharedPreferences p, String token, Map<String, Object> selected) {
        Map<String, ?> old = p.getAll();
        SharedPreferences.Editor e = p.edit();
        Map<String, Object> base = new HashMap<>(old);
        for (String k : old.keySet())
            if (k.startsWith(SET)) {
                String key = k.substring(SET.length());
                if (Objects.equals(old.get(key), old.get(k))) {
                    base.put(key, old.get(UNDO + key));
                    put(e, key, base.get(key));
                }
                e.remove(UNDO + key).remove(k);
            }
        for (var entry : selected.entrySet()) {
            String key = entry.getKey();
            if (!selectable(key) || !ProfileSchema.allowed(key, entry.getValue())) continue;
            put(e, UNDO + key, base.get(key));
            put(e, SET + key, entry.getValue());
            put(e, key, entry.getValue());
        }
        e.putString(CURRENT, token).apply();
    }
}
