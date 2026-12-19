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
        void welcome();
        int replySampleClearance();
        /** {@code present} is false while the screen is off, locked, or Island is turned off. */
        void render(List<IslandItem> items, boolean present, int waiting);
    }

    private static Renderer renderer;
    private static List<IslandItem> live = Collections.emptyList();
    private static boolean livePresent;
    private static int waiting;
    private static List<IslandItem> preview;
    private static final java.util.Set<Runnable> previewObservers = new java.util.HashSet<>();

    private IslandHub() {}

    public static void publish(List<IslandItem> items, boolean present) {
        publish(items, present, 0);
    }

    public static void publish(List<IslandItem> items, boolean present, int queuedAlerts) {
        live = items;
        livePresent = present;
        waiting = queuedAlerts;
        if (preview != null && calling()) {
            Samples.stop();
            return;
        }
        push();
    }

    /** Shows sample activities instead of live ones. Pass null to return to live activities. */
    public static void preview(List<IslandItem> items) {
        if (items != null && calling()) {
            Samples.stop();
            return;
        }
        preview = items;
        push();
        for (Runnable observer : new java.util.ArrayList<>(previewObservers)) observer.run();
    }

    public static boolean calling() {
        return livePresent && !live.isEmpty() && IslandItem.CALL.equals(live.get(0).kind);
    }

    static void observePreview(Runnable observer, boolean on) {
        if (on) previewObservers.add(observer);
        else previewObservers.remove(observer);
    }

    public static void stopPreview() {
        if (preview != null) Samples.stop();
    }

    public static void refreshSamples() {
        if (preview != null) Samples.refresh();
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

    /** The Settings reply sample lives below the overlay and never controls a live activity. */
    public static int replySampleClearance() {
        return renderer == null ? 0 : renderer.replySampleClearance();
    }

    public static void welcome() {
        if (renderer != null) renderer.welcome();
    }

    public static void refresh() {
        push();
    }

    private static void push() {
        if (renderer == null) {
            return;
        }
        if (preview != null) {
            renderer.render(preview, true, 0);
        } else {
            List<IslandItem> tools = Tools.items(livePresent && !live.isEmpty());
            if (tools.isEmpty()) {
                renderer.render(live, livePresent, waiting);
            } else {
                List<IslandItem> all = new java.util.ArrayList<>(live.size() + tools.size());
                all.addAll(live);
                // Each tool goes after every live item of the same or higher priority, so a call or
                // an alert stays in front and the stopwatch stays ahead of music.
                for (IslandItem tool : tools) {
                    int rank = IslandItem.priority(tool.kind);
                    int at = all.size();
                    while (at > 0 && IslandItem.priority(all.get(at - 1).kind) > rank) at--;
                    all.add(at, tool);
                }
                renderer.render(all, true, waiting);
            }
        }
    }
}
