package dev.island;

import android.graphics.Insets;
import android.view.View;

final class PageInsets {
    private PageInsets() {}

    static void apply(View page) {
        page.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = Compat.barsAndCutout(windowInsets);
            int maxWidth = Math.round(560 * view.getResources().getDisplayMetrics().density);
            int available = Compat.currentBounds(view.getContext()).width() - insets.left - insets.right;
            int margin = Math.max(0, (available - maxWidth) / 2);
            view.setPadding(insets.left + margin, insets.top, insets.right + margin, insets.bottom);
            return windowInsets;
        });
    }
}
