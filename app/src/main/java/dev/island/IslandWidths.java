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
        int max = Math.max(1, screen - 16);
        // Limit automatic sizes on tablets. Manual widths can use the full safe area.
        idle = new Range("idle", Math.max(50, hole + 16), max,
                Math.max(hole + 30, Math.min(90, Math.round(screen * .215f))));
        music = new Range("music", Math.max(88, hole + 60), max, Math.min(152, Math.round(screen * .40f)));
        compact = new Range("compact", Math.max(136, hole + 112), max, Math.min(172, Math.round(screen * .46f)));
        banner = new Range("banner", Math.max(176, hole + 144), max, Math.min(264, Math.round(screen * .70f)));
        player = new Range("player", 216, max, Math.min(360, Math.round(screen * .87f)));
        expanded = new Range("expanded", 232, max, Math.min(382, Math.round(screen * .91f)));
    }
}
