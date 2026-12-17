package dev.island;

import android.content.Context;
import android.content.SharedPreferences;

/** Every setting Island stores, with its default. All of them live in one preferences file. */
public final class Prefs {
    public static final String FILE = "island";

    public static final String ENABLED = "enabled";
    public static final String IDLE = "idle";

    // Activities
    public static final String MESSAGES = "messages";
    public static final String MESSAGE_TEXT = "message_text";
    public static final String MESSAGE_CLEAR = "message_clear";
    public static final String TORCH = "torch";
    public static final String ALARM = "alarm";
    public static final String ALARM_SET = "alarm_set";
    public static final String RECORDING = "recording";
    public static final String NETWORK_SPEED = "network_speed";
    public static final String DASHBOARD = "dashboard";
    public static final String LYRICS = "lyrics";
    public static final String WEATHER = "weather";
    public static final String WEATHER_CITY = "weather_city";
    public static final String WEATHER_FAHRENHEIT = "weather_fahrenheit";
    public static final String STEPS = "steps";
    public static final String PINNED = "pinned_apps";
    public static final String HIDDEN_APPS = "hidden_apps";
    public static final String HISTORY = "history";
    public static final String CONTACT_PHOTOS = "contact_photos";
    public static final String KEEP_ALIVE = "keep_alive";

    // Events
    public static final String EVENT_CHARGING = "event_charging";
    public static final String EVENT_LOW_BATTERY = "event_low_battery";
    public static final String EVENT_RINGER = "event_ringer";
    public static final String EVENT_HEADPHONES = "event_headphones";
    public static final String EVENT_WIFI = "event_wifi";
    public static final String EVENT_AIRPLANE = "event_airplane";
    public static final String EVENT_DND = "event_dnd";
    public static final String EVENT_USB = "event_usb";
    public static final String EVENT_BRIGHTNESS = "event_brightness";
    public static final String EVENT_UNLOCK = "event_unlock";
    public static final String EVENT_HOTSPOT = "event_hotspot";
    public static final String EVENT_PAY = "event_pay";
    public static final String FACE_UNLOCK = "face_unlock";
    public static final String HEADSET_BATTERY = "headset_battery";

    // Gestures
    public static final String TAP = "gesture_tap";
    public static final String LONG_PRESS = "gesture_long_press";
    public static final String DOUBLE_TAP = "gesture_double_tap";
    public static final String SWIPE = "gesture_swipe";
    public static final String HAPTICS = "haptics";

    public static final String ACTION_OPEN = "open";
    public static final String ACTION_EXPAND = "expand";
    public static final String ACTION_PLAY_PAUSE = "play_pause";
    public static final String ACTION_NONE = "none";
    /** Scrolls the app on screen back to its top, like tapping an iPhone's status bar. */
    public static final String ACTION_SCROLL_TOP = "scroll_top";
    public static final String SWIPE_SWITCH = "switch";
    public static final String SWIPE_TRACKS = "tracks";

    // Appearance
    public static final String OFFSET_X = "offset_x";
    public static final String OFFSET_Y = "offset_y";
    public static final String WIDTH = "width_percent";
    public static final String HEIGHT = "height_percent";
    public static final String OUTLINE = "outline";
    public static final String MOTION = "motion";
    public static final String COLOR = "capsule_color";
    public static final String SHADOW = "shadow";
    public static final String PLAYER_STYLE = "player_style";

    public static final String COLOR_BLACK = "black";
    public static final String COLOR_GRAPHITE = "graphite";
    public static final String COLOR_MIDNIGHT = "midnight";
    public static final String COLOR_PLUM = "plum";
    public static final String COLOR_FOREST = "forest";
    /** A see-through tinted capsule with a light sheen and edge. */
    public static final String COLOR_GLASS = "glass";
    public static final String PLAYER_ARTWORK = "artwork";
    public static final String PLAYER_VINYL = "vinyl";

    public static final String MOTION_LIVELY = "lively";
    public static final String MOTION_SMOOTH = "smooth";
    public static final String MOTION_CALM = "calm";
    /** Kira's timing and pill size. */
    public static final String MOTION_KIRA = "kira";

    private Prefs() {}

    public static SharedPreferences of(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Default for a switch. Everything is on except the extras that some people find busy. */
    public static boolean defaultOn(String key) {
        switch (key) {
            case ENABLED:
            case MESSAGE_CLEAR:
            case NETWORK_SPEED:
            case EVENT_UNLOCK:
            case FACE_UNLOCK:
            case OUTLINE:
            case CONTACT_PHOTOS:
            case KEEP_ALIVE:
            case SHADOW:
                return false;
            case WEATHER_FAHRENHEIT: {
                String country = java.util.Locale.getDefault().getCountry();
                return "US".equals(country) || "LR".equals(country) || "MM".equals(country);
            }
            default:
                return true;
        }
    }

    public static boolean on(SharedPreferences preferences, String key) {
        return preferences.getBoolean(key, defaultOn(key));
    }

    public static String choice(SharedPreferences preferences, String key) {
        String fallback;
        switch (key) {
            case LONG_PRESS: fallback = ACTION_EXPAND; break;
            case DOUBLE_TAP: fallback = ACTION_NONE; break;
            case SWIPE: fallback = SWIPE_SWITCH; break;
            case MOTION: fallback = MOTION_KIRA; break;
            case COLOR: fallback = COLOR_BLACK; break;
            case PLAYER_STYLE: fallback = PLAYER_ARTWORK; break;
            default: fallback = ACTION_OPEN; break;
        }
        String value = preferences.getString(key, fallback);
        return value == null ? fallback : value;
    }

    /** Package names stored under {@code key}, such as pinned or hidden apps. */
    public static java.util.Set<String> apps(SharedPreferences preferences, String key) {
        java.util.Set<String> stored = preferences.getStringSet(key, null);
        return stored == null ? java.util.Collections.emptySet() : new java.util.LinkedHashSet<>(stored);
    }

    /** The capsule's fill for a {@link #COLOR} choice. */
    public static int capsule(String choice) {
        switch (choice) {
            case COLOR_GRAPHITE: return 0xff1c1c1e;
            case COLOR_MIDNIGHT: return 0xff0b1a33;
            case COLOR_PLUM: return 0xff2a0f2e;
            case COLOR_FOREST: return 0xff0c2418;
            case COLOR_GLASS: return 0xa61c1d24;
            default: return 0xff000000;
        }
    }

    public static int number(SharedPreferences preferences, String key) {
        int fallback = WIDTH.equals(key) || HEIGHT.equals(key) ? 100 : 0;
        return preferences.getInt(key, fallback);
    }
}
