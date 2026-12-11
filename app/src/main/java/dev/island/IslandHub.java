package dev.island;

import java.util.Collections;
import java.util.List;

import dev.island.ui.IslandItem;

/**
 * Connects event ingestion (notifications, media, system monitors, privacy dots) and system UI
 * state (shade open, fullscreen) to the accessibility overlay renderer. Main thread only.
 */
public final class IslandHub {
    public static final class Status {
        public final boolean cameraActive;
        public final boolean micActive;
        public final boolean shadeOpen;
        public final boolean fullscreen;
        public final boolean interactive;

        public Status(boolean cameraActive, boolean micActive, boolean shadeOpen,
                boolean fullscreen, boolean interactive) {
            this.cameraActive = cameraActive;
            this.micActive = micActive;
            this.shadeOpen = shadeOpen;
            this.fullscreen = fullscreen;
            this.interactive = interactive;
        }
    }

    public interface Renderer {
        /** {@code present} is false while the screen is off, locked (when disallowed), or Island is off. */
        void render(List<IslandItem> items, boolean present, Status status);
    }

    private static Renderer renderer;
    private static List<IslandItem> live = Collections.emptyList();
    private static boolean livePresent;
    private static List<IslandItem> preview;
    private static boolean cameraActive;
    private static boolean micActive;
    private static boolean shadeOpen;
    private static boolean fullscreen;
    private static boolean interactive = true;

    private IslandHub() {}

    public static void publish(List<IslandItem> items, boolean present) {
        live = items == null ? Collections.emptyList() : items;
        livePresent = present;
        push();
    }

    public static void setPrivacy(boolean camera, boolean mic) {
        if (cameraActive == camera && micActive == mic) {
            return;
        }
        cameraActive = camera;
        micActive = mic;
        push();
    }

    public static void setEnvironment(boolean shade, boolean isFullscreen) {
        if (shadeOpen == shade && fullscreen == isFullscreen) {
            return;
        }
        shadeOpen = shade;
        fullscreen = isFullscreen;
        push();
    }

    public static void setInteractive(boolean isInteractive) {
        if (interactive == isInteractive) {
            return;
        }
        interactive = isInteractive;
        push();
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
        Status status = new Status(cameraActive, micActive, shadeOpen, fullscreen, interactive);
        if (preview != null) {
            renderer.render(preview, true, status);
        } else {
            renderer.render(live, livePresent, status);
        }
    }
}
