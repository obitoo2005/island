package dev.island.ui;

import dev.island.IslandWidths;

public final class LayoutTest {
    public static void main(String[] args) {
        for (int screen : new int[]{320, 360, 393, 432, 800}) {
            for (int cutout : new int[] {0, 18, 42, 96, 220}) {
                IslandWidths w = new IslandWidths(screen, cutout);
                java.util.Set<String> keys = new java.util.HashSet<>();
                for (IslandWidths.Range range : new IslandWidths.Range[] {
                        w.idle, w.music, w.compact, w.banner, w.player, w.expanded}) {
                    assert keys.add(range.key);
                    assert range.min <= range.auto && range.auto <= range.max;
                    assert range.clamp(-1) == range.min && range.clamp(10000) == screen - 16;
                    for (int size = range.min; size <= range.max; size++) assert range.clamp(size) == size;
                }
                if (cutout <= 42) {
                    assert w.music.auto < 174 && w.music.auto <= screen * .45f;
                    assert w.music.min >= cutout + 60;
                    assert w.music.max > w.music.auto && w.music.min < w.music.auto;
                    assert w.player.auto < w.expanded.auto;
                }
            }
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
        assert PillBounds.iconStart(18, 23, 5, 161, 0, 63, 3, true) == 66;
        assert PillBounds.iconStart(128, 20, 5, 161, 103, 166, 3, false) == 80;
        assert PillBounds.iconStart(12, 22, 5, 83, 30, 58, 3, true) == 5;
        assert PillBounds.iconStart(52, 20, 5, 83, 30, 58, 3, false) == 61;
        assert Float.isNaN(PillBounds.bubble(180, 318, 36, 7, 360, 4));
        assert PillBounds.bubble(275, 116, 36, 7, 360, 4) < 275;
        FocusHistory h = new FocusHistory();
        h.interrupt("music", true);
        h.interrupt("alert", false);
        assert h.previous().equals("music") && h.wasExpanded();
        h.clear();
        assert h.previous() == null && !h.wasExpanded();
        for (boolean mic : new boolean[] {false, true}) {
            for (boolean phone : new boolean[] {false, true}) {
                for (boolean mute : new boolean[] {false, true}) {
                    assert PrivacyDot.choose(mic, phone, mute, true) == PrivacyDot.CAMERA;
                    int expected = !mute && (mic || phone) ? PrivacyDot.MIC : PrivacyDot.NONE;
                    assert PrivacyDot.choose(mic, phone, mute, false) == expected;
                }
            }
        }
        assert PrivacyDot.position(110, 180, 0, 0, 7) == 145;
        assert PrivacyDot.position(110, 180, 135, 155, 7) == 162;
        assert PrivacyDot.position(110, 180, 150, 178, 7) == 143;
        assert PrivacyDot.position(110, 180, 5, 32, 7) == 145;
        assert Float.isNaN(PrivacyDot.position(110, 180, 100, 190, 7));
        System.out.println("Width, cutout, bubble, focus and sensor indicator tests passed");
    }
}
