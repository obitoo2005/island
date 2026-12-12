package dev.island.ui;

public final class LayoutTest {
    public static void main(String[] args) {
        for (int screen : new int[]{320, 360, 393, 432, 800}) {
            for (int anchor : new int[]{0, 23, screen / 2, screen - 23, screen}) {
                for (int width : new int[]{108, 232, 310, screen - 16}) {
                    float x = PillBounds.center(anchor, width, screen, 4);
                    assert x - width / 2f >= 4 && x + width / 2f <= screen - 4;
                    float bubble = PillBounds.bubble(x, width, 36, 7, screen, 4);
                    if (!Float.isNaN(bubble)) {
                        assert bubble >= 22 && bubble <= screen - 22;
                        assert Math.abs(bubble - x) >= width / 2f + 25;
                    }
                }
            }
        }
        assert Float.isNaN(PillBounds.bubble(180, 318, 36, 7, 360, 4));
        assert PillBounds.bubble(275, 116, 36, 7, 360, 4) < 275;
        FocusHistory h = new FocusHistory();
        h.interrupt("music", true);
        h.interrupt("alert", false);
        assert h.previous().equals("music") && h.wasExpanded();
        h.clear();
        assert h.previous() == null && !h.wasExpanded();
        System.out.println("Cutout, bubble and focus tests passed");
    }
}
