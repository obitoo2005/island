package dev.island;

import android.content.Context;
import android.content.SharedPreferences;
import android.app.KeyguardManager;
import android.os.PowerManager;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.WindowManager;

import java.util.Collections;

/** Shared preferences and display gates used by both services. */
public final class Astra {
    private Astra() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("island", Context.MODE_PRIVATE);
    }

    public static boolean unlocked(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        KeyguardManager guard = c.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && guard != null
                && !guard.isKeyguardLocked() && !guard.isDeviceLocked();
    }

    public static boolean blocked(SharedPreferences prefs, String pkg) {
        return prefs.getStringSet("excluded", Collections.emptySet()).contains(pkg);
    }

    public static Rect cameraCutout(Context context) {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayCutout cutout = display == null ? null : display.getCutout();
        Rect hole = cutout == null ? null : cutout.getBoundingRectTop();
        return hole == null || hole.isEmpty() ? null : hole;
    }

    public static IslandWidths widths(Context context, Rect hole) {
        float density = context.getResources().getDisplayMetrics().density;
        Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        int portrait = (int) Math.floor(Math.min(bounds.width(), bounds.height()) / density);
        return new IslandWidths(portrait, hole == null ? 0 : (int) Math.ceil(hole.width() / density));
    }

    public static int width(SharedPreferences prefs, IslandWidths.Range range) {
        // Previous releases stored a single relative offset for the idle shape.
        int legacy = "shape_width_idle".equals(range.key) ? prefs.getInt("shape_w", 0) : 0;
        return range.clamp(prefs.getInt(range.key, range.auto + legacy));
    }

    public static boolean geometry(String key) {
        return key != null && key.startsWith("shape_");
    }
}
