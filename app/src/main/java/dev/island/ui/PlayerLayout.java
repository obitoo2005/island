package dev.island.ui;

/** Geometry shared by the expanded player's drawing, hit testing and seeking. All distances are pixels. */
final class PlayerLayout {
    final float scale, headerInset, height, iconSize;
    final float seekY, seekInset, seekHalfHeight;
    final float buttonY, buttonHalfSize, spacing;

    PlayerLayout(float screenDp, float unit, float width, float cameraClearance, float adjustment) {
        // Use the older screen-width proportions without coupling playback controls to the idle pill.
        float auto = Math.max(.85f, Math.min(.90f, .94f * screenDp / 393f));
        float fraction = auto + adjustment * (adjustment < 0 ? auto - .80f : 1f - auto);
        scale = unit * fraction;
        headerInset = Math.max(0f, cameraClearance - 18f * scale);
        seekY = 96f * scale;
        seekInset = 64f * scale;
        seekHalfHeight = 15f * unit;

        // Keep all three touch targets full-sized, even at the smallest visual setting.
        buttonHalfSize = 26f * unit;
        iconSize = 52f * .62f * scale;
        spacing = Math.min(88f * scale, width / 2f - buttonHalfSize - 16f * scale);
        buttonY = seekY + seekHalfHeight + unit + buttonHalfSize;
        height = buttonY + Math.max(buttonHalfSize + unit, 30f * scale);
    }

    float seekSpan(float width) {
        return Math.max(1f, width - 2f * seekInset);
    }
}
