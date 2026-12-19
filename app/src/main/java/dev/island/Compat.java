package dev.island;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

/**
 * Android 10 and 11 fallbacks. Android 12 and later keep calling the original platform APIs, so
 * every method here returns exactly what the caller used before on those versions.
 */
public final class Compat {
    private Compat() {}

    /** Android 11 window metrics, inset types and layout parameters. */
    public static final boolean WINDOW_METRICS = Build.VERSION.SDK_INT >= 30;
    /** Android 12 RenderEffect blur. Older versions keep the same fade and scale without blur. */
    public static final boolean BLUR = Build.VERSION.SDK_INT >= 31;
    /**
     * Android 12 PendingIntent, notification action and ranking details. Older versions cannot
     * report whether an intent starts an activity, is immutable or needs an unlock.
     */
    public static final boolean INTENT_DETAILS = Build.VERSION.SDK_INT >= 31;
    /** Android 12 camera cutout outline. Older versions report its bounds only. */
    public static final boolean CUTOUT_PATH = Build.VERSION.SDK_INT >= 31;

    /** The display bounds a window can occupy, in the current rotation. */
    public static Rect maximumBounds(WindowManager windows) {
        if (WINDOW_METRICS) return windows.getMaximumWindowMetrics().getBounds();
        Point size = new Point();
        windows.getDefaultDisplay().getRealSize(size);
        return new Rect(0, 0, size.x, size.y);
    }

    /** The bounds of the window that belongs to this context, including system bar areas. */
    public static Rect currentBounds(Context context) {
        WindowManager windows = context.getSystemService(WindowManager.class);
        if (WINDOW_METRICS) return windows.getCurrentWindowMetrics().getBounds();
        if (context instanceof Activity && ((Activity) context).isInMultiWindowMode()) {
            // A split-screen window is smaller than the display. The resources describe it.
            android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            return new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
        }
        return maximumBounds(windows);
    }

    /** Draw behind the system bars, as Window.setDecorFitsSystemWindows(false) does. */
    @SuppressWarnings("deprecation")
    public static void edgeToEdge(Window window) {
        if (WINDOW_METRICS) {
            window.setDecorFitsSystemWindows(false);
            return;
        }
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /** System bar and display cutout insets for page padding. */
    @SuppressWarnings("deprecation")
    public static Insets barsAndCutout(WindowInsets insets) {
        if (WINDOW_METRICS) {
            return insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        }
        DisplayCutout cutout = insets.getDisplayCutout();
        Insets camera = cutout == null ? Insets.NONE : Insets.of(cutout.getSafeInsetLeft(),
                cutout.getSafeInsetTop(), cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
        return Insets.max(insets.getSystemWindowInsets(), camera);
    }

    /**
     * Android 10 status bar height, whether or not it is currently visible. It is never shorter
     * than the camera cutout it surrounds.
     */
    public static int legacyStatusBar(Context context, WindowManager windows) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        int height = id == 0 ? 0 : context.getResources().getDimensionPixelSize(id);
        DisplayCutout cutout = windows.getDefaultDisplay().getCutout();
        return cutout == null ? height : Math.max(height, cutout.getSafeInsetTop());
    }

    /**
     * Android 10 navigation bar insets, whether or not the bar is currently visible. Android
     * excludes the navigation bar and the camera cutout from the application display size.
     */
    public static Insets legacyNavigation(Context context, WindowManager windows) {
        Display display = windows.getDefaultDisplay();
        Point real = new Point();
        Point app = new Point();
        display.getRealSize(real);
        display.getSize(app);
        DisplayCutout cutout = display.getCutout();
        int cutoutHeight = cutout == null ? 0 : cutout.getSafeInsetTop() + cutout.getSafeInsetBottom();
        int cutoutWidth = cutout == null ? 0 : cutout.getSafeInsetLeft() + cutout.getSafeInsetRight();
        int bottom = Math.max(0, real.y - app.y - cutoutHeight);
        int side = Math.max(0, real.x - app.x - cutoutWidth);
        if (side > 0 && bottom == 0) {
            // In landscape the bar sits on the right, or on the left in reverse landscape.
            return display.getRotation() == Surface.ROTATION_270
                    ? Insets.of(side, 0, 0, 0) : Insets.of(0, 0, side, 0);
        }
        if (bottom > 0) {
            // Gesture navigation insets apps by a thin handle, but its window, which receives the
            // Home swipe, keeps the full frame height. Keep that whole window free.
            int id = context.getResources().getIdentifier("navigation_bar_frame_height", "dimen", "android");
            if (id != 0) bottom = Math.max(bottom, context.getResources().getDimensionPixelSize(id));
        }
        return Insets.of(0, 0, 0, bottom);
    }

    /** TalkBack state text for sliders. Android 10 reads the slider's own percentage instead. */
    public static void stateDescription(View view, CharSequence description) {
        if (WINDOW_METRICS) view.setStateDescription(description);
    }

    /**
     * Let an overlay window cover the camera cutout and the system bars, optionally keeping it
     * clear of the navigation bar.
     */
    public static void coverCutout(WindowManager.LayoutParams params, boolean avoidNavigation) {
        if (WINDOW_METRICS) {
            params.setFitInsetsTypes(avoidNavigation ? WindowInsets.Type.navigationBars() : 0);
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else {
            // Android 10 places camera cutouts on the short edges of phones in every rotation.
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
    }
}
