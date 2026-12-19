package dev.island.events;

import android.content.SharedPreferences;
import android.graphics.*;

import java.util.*;

public final class LiveLook {
    private static final String[] KINDS = {
        "alert",
        "progress",
        "activity",
        "media",
        "navigation",
        "trip",
        "travel",
        "timer",
        "charging",
        "headphones",
        "system",
        "ringer",
        "bluetooth",
        "sports",
        "calendar",
        "update",
        "usb",
        "steps",
        "voice",
        "stream"
    };
    private static final String[] NAMES = {
        "Accent",
        "Outline",
        "Gradient end",
        "Expanded material",
        "System icon",
        "Soft glow",
        "Progress outline",
        "Event pulse"
    };
    private static final String[] ON = {"Off", "On"};
    private static final String[][] OPTIONS = {
        LiveRules.COLORS,
        {"Default", "Thin", "Bold"},
        LiveRules.COLORS,
        {"Default", "OLED", "Tinted", "Translucent", "Frosted", "Monochrome"},
        LiveRules.ICONS,
        ON,
        ON,
        ON
    };
    public final int accent, outline, material, symbol;
    public final boolean glow, ring, pulse;
    public final LinearGradient gradient;

    private LiveLook(int[] v) {
        accent = LiveRules.TINTS[v[0]];
        outline = v[1];
        material = v[3] - 1;
        symbol = LiveRules.SYMBOLS[v[4]];
        glow = v[5] > 0;
        ring = v[6] > 0;
        pulse = v[7] > 0;
        gradient =
                v[2] == 0
                        ? null
                        : new LinearGradient(
                                0,
                                0,
                                1,
                                0,
                                accent == 0 ? Color.WHITE : accent,
                                LiveRules.TINTS[v[2]],
                                Shader.TileMode.CLAMP);
    }

    private static int[] read(SharedPreferences prefs, String kind) {
        String raw = prefs.getString("look_custom_" + kind, "");
        int[] v = new int[NAMES.length];
        for (int i = 0; i < v.length && i < raw.length(); i++) {
            int n = raw.charAt(i) - '0';
            if (n >= 0 && n < OPTIONS[i].length) v[i] = n;
        }
        return v;
    }

    public static Map<String, LiveLook> load(SharedPreferences prefs) {
        Map<String, LiveLook> result = new HashMap<>();
        for (String kind : KINDS)
            if (prefs.contains("look_custom_" + kind))
                result.put(kind, new LiveLook(read(prefs, kind)));
        return result;
    }

    static void editor(LivePanel p) {
        p.toggle("Fade in new album artwork", "look_art_fade");
        p.note(
                "Select an activity. A gradient adds an outline. Custom icons apply to symbol slots"
                    + " only. Event pulses respect reduced motion.");
        for (String kind : KINDS)
            p.button(
                    kind,
                    () -> {
                        int[] values = read(p.prefs, kind);
                        p.page.removeAllViews();
                        p.note(kind);
                        var picks = new android.widget.Spinner[values.length];
                        for (int i = 0; i < values.length; i++) {
                            if (i == 4
                                    && List.of(
                                                    "media",
                                                    "alert",
                                                    "ringer",
                                                    "timer",
                                                    "charging",
                                                    "headphones")
                                            .contains(kind)) continue;
                            if (i == 6
                                    && !List.of(
                                                    "progress",
                                                    "activity",
                                                    "media",
                                                    "trip",
                                                    "navigation",
                                                    "travel")
                                            .contains(kind)) continue;
                            if (i == 7
                                    && !List.of("system", "charging", "headphones", "ringer")
                                            .contains(kind)) continue;
                            picks[i] = LiveRules.pick(p, NAMES[i], OPTIONS[i], values[i]);
                        }
                        String key = "look_custom_" + kind;
                        p.button(
                                "Save appearance",
                                () -> {
                                    StringBuilder out = new StringBuilder();
                                    for (var spinner : picks)
                                        out.append(
                                                spinner == null
                                                        ? 0
                                                        : spinner.getSelectedItemPosition());
                                    p.prefs.edit().putString(key, out.toString()).apply();
                                    p.show();
                                });
                        p.button(
                                "Reset this activity",
                                () -> {
                                    p.prefs.edit().remove(key).apply();
                                    p.show();
                                });
                        p.button("Cancel", p::show);
                    });
    }
}
