package dev.island;

/** All values here are dp. The editor and the overlay share the same limits and defaults. */
public final class IslandWidths {
    public static final class Range {
        public final String key;
        public final int min, max, auto;

        Range(String name, int min, int max, int preferred) {
            key = "shape_width_" + name;
            this.max = max;
            this.min = Math.min(min, max);
            auto = clamp(preferred);
        }

        public int clamp(int width) {
            return Math.max(min, Math.min(max, width));
        }
    }

    public final Range idle, music, compact, banner, player, expanded;

    public IslandWidths(int screen, int hole) {
        int max = Math.max(1, screen - 16);
        // Limit automatic sizes on tablets. Manual widths can use the full safe area.
        idle = new Range("idle", Math.max(56, hole + 20), max, Math.min(104, Math.round(screen * .27f)));
        music = new Range("music", Math.max(96, hole + 92), max, Math.min(166, Math.round(screen * .435f)));
        compact = new Range("compact", Math.max(136, hole + 112), max, Math.min(188, screen / 2));
        banner = new Range("banner", Math.max(176, hole + 144), max, Math.min(264, Math.round(screen * .70f)));
        player = new Range("player", 216, max, Math.min(360, Math.round(screen * .87f)));
        expanded = new Range("expanded", 232, max, Math.min(420, Math.round(screen * .94f)));
    }
}
