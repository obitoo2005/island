package dev.island;

import java.util.Collections;
import java.util.List;

import dev.island.ui.IslandItem;

/**
 * Connects the notification listener, which finds activities, to the accessibility service, which
 * draws them. Both run in this process and either can start first. Main thread only.
 */
public final class IslandHub {
    public interface Renderer {
        /**
         * {@code present} is false while the screen is off, locked, or Island is turned off.
         * {@code dashboard} is what the idle island opens into, or null when that is turned off.
         */
        void render(List<IslandItem> items, boolean present, IslandItem dashboard);

        /** Shows the island in red at its resting place, while its position is being adjusted. */
        void calibrate(boolean on);
    }

    private static Renderer renderer;
    private static List<IslandItem> live = Collections.emptyList();
    private static boolean livePresent;
    private static IslandItem dashboard;
    private static List<IslandItem> preview;
    private static Runnable sources;
    private static Runnable scroller;

    private IslandHub() {}

    public static void publish(List<IslandItem> items, boolean present, IslandItem idlePanel) {
        live = items;
        livePresent = present;
        dashboard = idlePanel;
        push();
    }

    /** The notification listener registers here so the island can ask for fresh state. */
    public static void setSources(Runnable refresh) {
        sources = refresh;
    }

    /** Asks the activity sources to republish, for example before the dashboard opens. */
    public static void requestFresh() {
        if (sources != null) {
            sources.run();
        }
    }

    /** The accessibility service registers here to offer the Scroll to top gesture. */
    public static void setScroller(Runnable scroll) {
        scroller = scroll;
    }

    public static void scrollToTop() {
        if (scroller != null) {
            scroller.run();
        }
    }

    public static void calibrate(boolean on) {
        if (renderer != null) {
            renderer.calibrate(on);
        }
    }

    /** Shows sample activities instead of live ones. Pass null to return to live activities. */
    public static void preview(List<IslandItem> items) {
        preview = items;
        push();
    }

    public static boolean previewing() {
        return preview != null;
    }

    public static void attach(Renderer next) {
        renderer = next;
        push();
    }

    public static void detach(Renderer old) {
        if (renderer == old) {
            renderer = null;
        }
    }

    public static boolean connected() {
        return renderer != null;
    }

    public static void refresh() {
        push();
    }

    private static void push() {
        if (renderer == null) {
            return;
        }
        if (preview != null) {
            renderer.render(preview, true, dashboard);
        } else {
            renderer.render(live, livePresent, dashboard);
        }
    }
}
