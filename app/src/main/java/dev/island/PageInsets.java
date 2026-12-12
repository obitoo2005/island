package dev.island;

import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;

final class PageInsets {
    private PageInsets() {}

    static void apply(View page) {
        page.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            int maxWidth = Math.round(560 * view.getResources().getDisplayMetrics().density);
            int available = view.getContext().getSystemService(android.view.WindowManager.class)
                    .getCurrentWindowMetrics().getBounds().width() - insets.left - insets.right;
            int margin = Math.max(0, (available - maxWidth) / 2);
            view.setPadding(insets.left + margin, insets.top, insets.right + margin, insets.bottom);
            return windowInsets;
        });
    }
}
