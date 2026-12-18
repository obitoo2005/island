package dev.island.ui;

/**
 * Card surfaces. The pill over the camera stays opaque black in every material; only expanded
 * cards change. Translucent and Frosted are drawn over whatever is behind the island and never
 * sample or blur the screen, so they cannot read other apps' content. Frosted is a simulated
 * look: a lighter tint, a soft top highlight and a hairline edge.
 */
public final class Material {
    public static final String KEY = "look_material";
    public static final int OLED = 0, TINTED = 1, TRANSLUCENT = 2, FROSTED = 3, MONOCHROME = 4;
    public static final int COUNT = 5;
    /** WCAG AA for normal text. Accents are lifted toward white until they reach it. */
    public static final double MINIMUM_CONTRAST = 4.5;
    private static final int BLACK = 0xff000000, WHITE = 0xffffffff, NEUTRAL = 0xffe6e6eb;

    private Material() {}

    /**
     * The fill behind a card. {@code musicTint} is the existing music tint switch, which keeps
     * tinting music cards in the OLED material exactly as before.
     */
    public static int surface(int material, int accent, boolean expanded, boolean musicTint) {
        if (!expanded) return BLACK;
        switch (material) {
            case TINTED: return dim(accent);
            case TRANSLUCENT: return 0xe0000000;
            case FROSTED: return 0xeb1e2124;
            case MONOCHROME: return BLACK;
            default: return musicTint ? dim(accent) : BLACK;
        }
    }

    /** The 7.0.3 music tint: the accent at one seventh of its brightness. */
    public static int dim(int color) {
        return 0xff000000 | (((color >> 16) & 0xff) / 7) << 16 | (((color >> 8) & 0xff) / 7) << 8 | (color & 0xff) / 7;
    }

    /** Whether the material draws a highlight and hairline edge. */
    public static boolean frosted(int material) {
        return material == FROSTED;
    }

    /**
     * A foreground accent that reads on the given surface, whatever is behind a translucent one.
     * Monochrome keeps call colours, which tell answer from decline, and greys everything else.
     */
    public static int readable(int color, int surface, int material, boolean call) {
        if (material == MONOCHROME && !call) color = NEUTRAL;
        int opaque = color | 0xff000000;
        int alpha = color >>> 24;
        double worst = Math.min(contrast(opaque, composite(surface, BLACK)), contrast(opaque, composite(surface, WHITE)));
        for (int step = 1; worst < MINIMUM_CONTRAST && step <= 20; step++) {
            opaque = mix(color | 0xff000000, WHITE, step / 20f);
            worst = Math.min(contrast(opaque, composite(surface, BLACK)), contrast(opaque, composite(surface, WHITE)));
        }
        return (alpha << 24) | (opaque & 0xffffff);
    }

    static int composite(int over, int under) {
        float a = (over >>> 24) / 255f;
        int r = Math.round(((over >> 16) & 0xff) * a + ((under >> 16) & 0xff) * (1 - a));
        int g = Math.round(((over >> 8) & 0xff) * a + ((under >> 8) & 0xff) * (1 - a));
        int b = Math.round((over & 0xff) * a + (under & 0xff) * (1 - a));
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    static int mix(int from, int to, float amount) {
        int r = Math.round(((from >> 16) & 0xff) + (((to >> 16) & 0xff) - ((from >> 16) & 0xff)) * amount);
        int g = Math.round(((from >> 8) & 0xff) + (((to >> 8) & 0xff) - ((from >> 8) & 0xff)) * amount);
        int b = Math.round((from & 0xff) + ((to & 0xff) - (from & 0xff)) * amount);
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + .05) / (Math.min(la, lb) + .05);
    }

    private static double luminance(int color) {
        return .2126 * channel((color >> 16) & 0xff) + .7152 * channel((color >> 8) & 0xff) + .0722 * channel(color & 0xff);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }
}
