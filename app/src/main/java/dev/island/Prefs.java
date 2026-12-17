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
    public static final String SWIPE_SWITCH = "switch";
    public static final String SWIPE_TRACKS = "tracks";

    // Appearance
    public static final String OFFSET_X = "offset_x";
    public static final String OFFSET_Y = "offset_y";
    public static final String WIDTH = "width_percent";
    public static final String HEIGHT = "height_percent";
    public static final String OUTLINE = "outline";
    public static final String MOTION = "motion";

    public static final String MOTION_LIVELY = "lively";
    public static final String MOTION_SMOOTH = "smooth";
    public static final String MOTION_CALM = "calm";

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
            case OUTLINE:
                return false;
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
            case MOTION: fallback = MOTION_LIVELY; break;
            default: fallback = ACTION_OPEN; break;
        }
        String value = preferences.getString(key, fallback);
        return value == null ? fallback : value;
    }

    public static int number(SharedPreferences preferences, String key) {
        int fallback = WIDTH.equals(key) || HEIGHT.equals(key) ? 100 : 0;
        return preferences.getInt(key, fallback);
    }
}
