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
    /** Camera alignment override, one of the IslandFit.CAMERA_ values. Absent means Auto. */
    public static final String CAMERA = "shape_camera";
    /** Suffix of fine position offsets, stored in tenths of a dp relative to Auto. */
    public static final String FINE = "_tenths";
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
        return prefs.getBoolean("show_" + kind, ActivityRules.defaultOn(kind))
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
        int camera = prefs(context).getInt(CAMERA, IslandFit.CAMERA_AUTO);
        boolean clear = camera == IslandFit.CAMERA_BELOW || camera != IslandFit.CAMERA_BESIDE
                && hole != null && IslandFit.needsClearance(portrait, hole.width() / density,
                hole.height() / density, hole.exactCenterX() / bounds.width());
        // Beside a reported cutout wider than a lens, wrap at most a third of the short side.
        int width = hole == null || clear ? 0
                : (int) Math.ceil(Math.min(hole.width() / density, portrait / 3f));
        return new IslandWidths(portrait, width, prefs(context).getInt(PRESET, 0));
    }

    public static final String COMPACT_HEIGHT = "shape_height_compact";
    public static final String BANNER_HEIGHT = "shape_height_banner";
    public static final int MIN_ACTIVITY_HEIGHT = 20, MAX_ACTIVITY_HEIGHT = 52;

    // Keep legacy values intact. The lock capsule can still inherit the old card width.
    public static float activityWidth(SharedPreferences prefs, IslandWidths.Range range) {
        return range.adjusted(prefs.getInt(range.key + FINE, -1), width(prefs, range));
    }

    public static float activityHeight(SharedPreferences prefs, String key, float fallback) {
        if (!prefs.contains(key + FINE)) return fallback;
        return Math.max(MIN_ACTIVITY_HEIGHT, Math.min(MAX_ACTIVITY_HEIGHT,
                prefs.getInt(key + FINE, 0) / 10f));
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

    /**
     * A manual position offset in dp. Fine offsets saved since 7.1 win. Older sliders stored a
     * percentage or a whole dp inside a fixed range, and keep their exact meaning.
     */
    public static float position(SharedPreferences prefs, String key, int legacyMin, int legacyMax) {
        if (prefs.contains(key + FINE)) return prefs.getInt(key + FINE, 0) / 10f;
        return offset(prefs, key, legacyMin, legacyMax);
    }

    /**
     * The status bar height in pixels whether or not it is showing, for Auto placement. It is
     * never shorter than the camera cutout it surrounds.
     */
    public static int statusBar(Context context, WindowManager windows) {
        int status = 0;
        try {
            if (Compat.WINDOW_METRICS) {
                status = windows.getMaximumWindowMetrics().getWindowInsets()
                        .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()).top;
            } else {
                status = Compat.legacyStatusBar(context, windows);
            }
        } catch (RuntimeException ignored) {
            // Some builds do not report insets for maximum metrics.
        }
        return status > 0 ? status : Math.round(24f * context.getResources().getDisplayMetrics().density);
    }

    /** The Auto fit for the current display and saved shape, without any manual vertical shift. */
    public static IslandFit fit(Context context) {
        return fit(context, false);
    }

    static IslandFit fit(Context context, boolean classic) {
        WindowManager windows = context.getSystemService(WindowManager.class);
        float density = context.getResources().getDisplayMetrics().density;
        Rect bounds = Compat.maximumBounds(windows);
        Rect hole = cameraCutout(context);
        SharedPreferences p = prefs(context);
        return new IslandFit((float) Math.floor(Math.min(bounds.width(), bounds.height()) / density),
                statusBar(context, windows) / density,
                hole == null ? 0 : hole.width() / density, hole == null ? 0 : hole.top / density,
                hole == null ? 0 : hole.height() / density, classic ? 0 : offset(p, "shape_h", -8, 14), 0,
                p.getInt(PRESET, 0), hole == null ? .5f : hole.exactCenterX() / bounds.width(),
                p.getInt(CAMERA, IslandFit.CAMERA_AUTO));
    }

    public static final String LOCK_WIDTH = "lock_width", LOCK_HEIGHT = "lock_height";

    public static boolean lockGeometry(String key) {
        return (LOCK_WIDTH + FINE).equals(key) || (LOCK_HEIGHT + FINE).equals(key);
    }

    public static float lockDimension(SharedPreferences prefs, String key, float auto, float min, float max) {
        if (!prefs.contains(key + FINE)) return auto;
        return Math.min(max, Math.max(min, prefs.getInt(key + FINE, 0) / 10f));
    }

    public static boolean geometry(String key) {
        return key != null && key.startsWith("shape_");
    }
}
