package dev.island;

import java.util.Set;
import java.util.regex.Pattern;

/** Only customization data can cross the document or named-profile boundary. */
final class ProfileSchema {
    private static final Set<String> FLAGS = Set.of("idle", "previews", "quick_replies", "group_count",
            "privacy_dots", "mic_square", "lockscreen", "schedule", "shape_custom_cards", "media_actions",
            "output", "look_economy", "look_tint", "look_vinyl", "stack", "charge_estimate", "show_charging",
            "show_ringer", "show_headphones", "look_glow", "look_shadow", "haptics", "event_haptics",
            "reverse_swipe", "landscape", "activity_switcher", "look_reduce", "idle_tools",
            "show_system", "event_dnd", "event_battery_low", "event_battery_full", "event_unplugged",
            "event_saver", "event_flashlight", "event_airplane", "event_nfc", "lock_padlock", "unlock_motif",
            "event_call_ended", "event_recording_stopped", "event_payments");
    // payment_amounts and hide_codes stay out: a shared profile must never reveal amounts or codes.
    private static final Pattern PACKAGE = Pattern.compile("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)*");
    private static final Pattern WIDTH = Pattern.compile("shape_width_(?:idle|music|compact|banner|player|expanded)");
    private static final Pattern PERCENT = Pattern.compile(
            "shape_(?:h|x|y|r|player_size|width_(?:idle|music|compact|banner|player|expanded))_percent");

    private ProfileSchema() {}

    static boolean validPackage(String value) {
        return value.length() <= 255 && PACKAGE.matcher(value).matches();
    }

    static boolean allowed(String key, Object value) {
        if (FLAGS.contains(key)) return value instanceof Boolean;
        if (key.startsWith("show_") && ActivityRules.known(key.substring(5))) return value instanceof Boolean;
        if (key.startsWith(ActivityRules.PREFIX)) {
            int colon = key.lastIndexOf(':');
            return colon > ActivityRules.PREFIX.length() && value instanceof Boolean
                    && ActivityRules.known(key.substring(ActivityRules.PREFIX.length(), colon))
                    && validPackage(key.substring(colon + 1));
        }
        if (key.startsWith(AlertStyle.PREFIX)) {
            return validPackage(key.substring(AlertStyle.PREFIX.length())) && value instanceof String
                    && AlertStyle.from((String) value).name().equals(value);
        }
        if (key.equals("excluded")) {
            if (!(value instanceof Set<?> apps) || apps.size() > 4096) return false;
            for (Object pkg : apps) if (!(pkg instanceof String) || !validPackage((String) pkg)) return false;
            return true;
        }
        if (!(value instanceof Integer)) return false;
        int n = (Integer) value;
        if (WIDTH.matcher(key).matches()) return n > 0 && n <= 4096;
        if (PERCENT.matcher(key).matches()) return n >= 1 && n <= 100;
        return switch (key) {
            case "mode", "look_corners", "look_speed", "look_bounce" -> n >= 0 && n <= 3;
            case "tap", "hold_action" -> n >= 0 && n <= 4;
            case "double_tap" -> n >= 0 && n <= 5;
            case "linger" -> n >= 0 && n <= 6;
            case "look_player", "look_wave" -> n >= 0 && n <= (key.equals("look_player") ? 4 : 2);
            case "fullscreen", "unlock_length" -> n >= 0 && n <= 2;
            case "auto_close" -> n >= 0 && n <= 20;
            case "hold" -> n >= 2 && n <= 10;
            case "schedule_start", "schedule_end" -> n >= 0 && n < 1440;
            case "shape_preset", "shape_player_size" -> n >= -1 && n <= 1;
            case "shape_width_compact_tenths", "shape_width_banner_tenths", "shape_width_music_tenths"
                    -> n == 0 || n >= 1 && n <= 40960;
            case "shape_height_compact_tenths", "shape_height_banner_tenths" -> n >= 200 && n <= 520;
            case "lock_width_tenths" -> n >= 640 && n <= 40960;
            case "lock_height_tenths" -> n >= 220 && n <= 640;
            case "shape_h" -> n >= -8 && n <= 14;
            case "shape_x" -> n >= -48 && n <= 48;
            case "shape_y" -> n >= -16 && n <= 32;
            case "shape_r" -> n >= -18 && n <= 12;
            case "shape_camera" -> n >= 0 && n <= 2;
            case "look_material" -> n >= 0 && n <= 4;
            case "shape_x_tenths" -> n >= -4096 && n <= 4096;
            case "shape_y_tenths" -> n >= -1200 && n <= 1200;
            case "shape_w" -> n >= -512 && n <= 512;
            default -> false;
        };
    }
}
