package dev.island;

/** All values here are dp. The editor and the overlay share the same limits and defaults. */
public final class IslandWidths {
    public static final class Range {
        public final String key, percentKey;
        public final int min, max, auto;

        Range(String name, int min, int max, int preferred) {
            key = "shape_width_" + name;
            percentKey = key + "_percent";
            this.max = max;
            this.min = Math.min(min, max);
            auto = clamp(preferred);
        }

        public int widthAt(int percent) {
            return min + Math.round((max - min) * ((IslandFit.percent(percent) - 1) / 99f));
        }

        public int percentOf(int width) {
            return max == min ? 1 : 1 + Math.round((clamp(width) - min) * 99f / (max - min));
        }

        public int clamp(int width) {
            return Math.max(min, Math.min(max, width));
        }
    }

    public final Range idle, music, compact, banner, player, expanded;

    public IslandWidths(int screen, int hole) {
        this(screen, hole, 0);
    }

    /** Presets adjust automatic values only. Manual percentages use identical endpoints. */
    public IslandWidths(int screen, int hole, int preset) {
        int max = Math.max(1, screen - 16);
        // Caller passes zero when the pill is placed below a notch.
        float scale = 1f + .08f * Math.max(-1, Math.min(1, preset));
        idle = new Range("idle", Math.max(50, hole + 16), max,
                Math.round(Math.min(68f, screen * .17f) * scale));
        music = new Range("music", Math.max(88, hole + 60), max,
                Math.max(hole + 64, Math.round(Math.min(124f, screen * .32f) * scale)));
        compact = new Range("compact", Math.max(136, hole + 112), max,
                Math.round(Math.min(154f, screen * .40f) * scale));
        banner = new Range("banner", Math.max(176, hole + 144), max,
                Math.round(Math.min(210f, screen * .55f) * scale));
        player = new Range("player", 216, max,
                Math.max(240, Math.round(Math.min(300f, screen * .76f) * scale)));
        expanded = new Range("expanded", 232, max,
                Math.round(Math.min(288f, screen * .73f) * scale));
    }
}
