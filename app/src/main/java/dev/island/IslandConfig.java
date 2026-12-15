package dev.island;

import android.content.Context;
import android.content.SharedPreferences;
import android.app.KeyguardManager;
import android.os.PowerManager;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.WindowManager;

import java.util.Collections;

/** Shared preferences and display gates used by both services. */
public final class IslandConfig {
    public static final String CUSTOM_CARDS = "shape_custom_cards";
    public static final String PLAYER_SIZE = "shape_player_size";
    public static final String PRIVACY = "privacy_mode";
    public static final String PRESET = "shape_preset";
    private IslandConfig() {}

    public static int mode(SharedPreferences prefs) {
        // Upgrades that predate Smart keep their original All setting.
        return prefs.getInt("mode", prefs.getBoolean("welcomed", false) ? 3 : 2);
    }

    public static boolean privateSharing(Context context) {
        SharedPreferences p = prefs(context);
        return p.getBoolean(PRIVACY, false) || p.getBoolean("game_mode", false) || scheduled(p);
    }

    public static boolean scheduled(SharedPreferences p) {
        if (!p.getBoolean(PrivacySchedule.ENABLED, false)) return false;
        java.time.LocalTime now = java.time.LocalTime.now();
        return PrivacySchedule.active(p.getInt(PrivacySchedule.START, PrivacySchedule.NIGHT),
                p.getInt(PrivacySchedule.END, PrivacySchedule.MORNING), now.getHour() * 60 + now.getMinute());
    }

    public static AlertStyle style(SharedPreferences prefs, String pkg) {
        return AlertStyle.from(prefs.getString(AlertStyle.PREFIX + pkg, null));
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("island", Context.MODE_PRIVATE);
    }

    public static boolean unlocked(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        KeyguardManager guard = c.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && guard != null
                && !guard.isKeyguardLocked() && !guard.isDeviceLocked();
    }

    public static boolean activityEnabled(SharedPreferences prefs, String pkg, String kind) {
        return prefs.getBoolean("show_" + kind, true)
                && (pkg == null || !IslandConfig.blocked(prefs, pkg) && prefs.getBoolean(ActivityRules.key(pkg, kind), true));
    }

    public static boolean blocked(SharedPreferences prefs, String pkg) {
        return prefs.getStringSet("excluded", Collections.emptySet()).contains(pkg);
    }

    public static Rect cameraCutout(Context context) {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayCutout cutout = display == null ? null : display.getCutout();
        Rect hole = cutout == null ? null : cutout.getBoundingRectTop();
        if (hole == null || hole.isEmpty()) return null;
        // Framework bounds can contain a large safety margin. Prefer the physical top contour
        // when available. Never modify the Path owned by Android. Android 10 and 11 expose
        // only the bounds.
        if (!Compat.CUTOUT_PATH) return hole;
        try {
            Path path = cutout.getCutoutPath();
            if (path != null && !path.isEmpty()) {
                Path top = new Path();
                top.addRect(new RectF(hole), Path.Direction.CW);
                if (top.op(path, Path.Op.INTERSECT) && !top.isEmpty()) {
                    RectF box = new RectF();
                    top.computeBounds(box, true);
                    Rect actual = new Rect();
                    box.roundOut(actual);
                    if (!actual.isEmpty() && actual.intersect(hole)) return actual;
                }
            }
        } catch (RuntimeException ignored) { /* Some displays expose bounds alone. */ }
        return hole;
    }

    public static IslandWidths widths(Context context, Rect hole) {
        float density = context.getResources().getDisplayMetrics().density;
        Rect bounds = Compat.maximumBounds(context.getSystemService(WindowManager.class));
        int portrait = (int) Math.floor(Math.min(bounds.width(), bounds.height()) / density);
        int width = hole == null || IslandFit.needsClearance(portrait, hole.width() / density,
                hole.height() / density, hole.exactCenterX() / bounds.width())
                ? 0 : (int) Math.ceil(hole.width() / density);
        return new IslandWidths(portrait, width, prefs(context).getInt(PRESET, 0));
    }

    public static int width(SharedPreferences prefs, IslandWidths.Range range) {
        if (prefs.contains(range.percentKey)) return range.widthAt(prefs.getInt(range.percentKey, 1));
        // Previous releases stored a single relative offset for the idle shape.
        int legacy = "shape_width_idle".equals(range.key) ? prefs.getInt("shape_w", 0) : 0;
        return range.clamp(prefs.getInt(range.key, range.auto + legacy));
    }

    public static float offset(SharedPreferences prefs, String key, int min, int max) {
        if (prefs.contains(key + "_percent")) {
            return IslandFit.offset(prefs.getInt(key + "_percent", 50), min, max);
        }
        return Math.max(min, Math.min(max, prefs.getInt(key, 0)));
    }

    public static boolean geometry(String key) {
        return key != null && key.startsWith("shape_");
    }
}
