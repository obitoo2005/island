package dev.island.ui;

import dev.island.IslandWidths;
import dev.island.IslandFit;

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
                    assert range.widthAt(1) == range.min && range.widthAt(100) == range.max;
                    for (int percent = 1; percent <= 100; percent++) {
                        int size = range.widthAt(percent);
                        assert size >= range.min && size <= range.max;
                        assert size >= range.widthAt(percent - 1);
                        if (range.max - range.min >= 99) assert range.percentOf(size) == percent;
                    }
                    for (int size = range.min; size <= range.max; size++) assert range.clamp(size) == size;
                }
                if (cutout <= 42) {
                    assert w.music.auto < 174 && w.music.auto <= screen * .45f;
                    assert w.music.min >= cutout + 60;
                    assert w.music.max > w.music.auto && w.music.min < w.music.auto;
                    assert w.expanded.auto < w.player.auto;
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
        checkActivitySizes();
        checkAutoFit();
        for (float density : new float[]{1, 1.5f, 2.75f, 4}) {
            for (int h : new int[]{22, 24, 26, 28, 48, 95}) {
                float pad = PillBounds.touchPadding(h * density, density);
                assert h * density + 2 * pad >= 48 * density;
                assert pad >= 4 * density && pad <= 13 * density;
            }
        }
        checkPhoneMatrix();
        checkPlayer();
        checkMessageCards();
        checkAlerts();
        checkMusicLayout(false);
        checkMusicLayout(true);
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
        // The second session may already exist when it starts playing.
        assert !h.followPlayback("a", false, true, false);
        assert !h.followPlayback(null, true, false, false);
        assert h.followPlayback("b", false, false, false);
        assert !h.followPlayback("b", false, false, false); // Manual swipe back to paused A.
        assert !h.followPlayback("a", true, true, false);  // A started before B paused.
        assert h.followPlayback("a", true, false, false);
        assert !h.followPlayback("b", false, false, true);
        h.reset();
        assert h.followPlayback("b", false, false, false);
        for (boolean mic : new boolean[] {false, true}) {
            for (boolean phone : new boolean[] {false, true}) {
                for (boolean mute : new boolean[] {false, true}) {
                    int expected = !mute && (mic || phone) ? PrivacyDot.MIC : PrivacyDot.NONE;
                    assert PrivacyDot.choose(mic, phone, mute, true) == (PrivacyDot.CAMERA | expected);
                    assert PrivacyDot.choose(mic, phone, mute, false) == expected;
                }
            }
        }
        for (float density : new float[] {1f, 1.5f, 2.75f, 4f}) {
            float r = 3.4f * density;
            float x = PrivacyDot.timerAnchor(200f, r, density);
            assert Math.abs(200f - x - r - 5f * density) < .001f;
        }
        assert PrivacyDot.travelY(16, 33, 0, 7) == 16;
        assert PrivacyDot.travelY(16, 33, .5f, 7) == 7;
        assert PrivacyDot.travelY(16, 33, 1, 7) == 33;
        assert PrivacyDot.position(110, 180, 0, 0, 7) == 145;
        assert PrivacyDot.position(110, 180, 135, 155, 7) == 162;
        assert PrivacyDot.position(110, 180, 150, 178, 7) == 143;
        assert PrivacyDot.position(110, 180, 5, 32, 7) == 145;
        assert Float.isNaN(PrivacyDot.position(110, 180, 100, 190, 7));
        assert PlaybackTimeline.position(2000, 100, 1100, 0, 5000) == 2000;
        assert PlaybackTimeline.position(2000, 100, 1100, 1.5f, 5000) == 3500;
        assert PlaybackTimeline.position(2000, 100, 1100, -1, 5000) == 1000;
        assert PlaybackTimeline.position(2000, 100, 4100, -1, 5000) == 0;
        assert PlaybackTimeline.position(2000, 100, 4100, 1, 5000) == 5000;
        assert PlaybackTimeline.position(-1, 100, 4100, 1, 5000) == 0;
        assert PlaybackTimeline.position(2000, 100, 4100, Float.NaN, 5000) == 2000;
        assert PlaybackTimeline.position(2000, 5000, 4100, 1, 5000) == 2000;
        for (int hz : new int[] {60, 90, 120, 144, 165}) {
            for (float damping : new float[] {0.68f, 0.9f, 1f, 1.15f}) {
                Spring spring = new Spring(100f, .01f);
                spring.configure(.45f, damping);
                spring.target = 350;
                for (int i = 0; i < 3 * hz; i++) {
                    if (i == hz / 5) spring.target = 160;
                    spring.step(1.0 / hz);
                    assert Float.isFinite(spring.value);
                }
                assert !spring.moving() && spring.value == 160;
            }
        }
        System.out.println("Widths, cutouts, bubbles, focus, indicators, playback and spring tests passed");
    }

    private static void checkAutoFit() {
        // 720 x 1600 at 360 dpi. The 24 dp lens itself fits, but a pill around
        // that corner would erase the first digit of the clock in the status bar.
        for (float position : new float[]{.075f, .925f}) {
            IslandFit corner = new IslandFit(320, 41, 24, 11, 24, 0, 0, 0, position);
            assert corner.below && corner.top == 41 && corner.height == 24;
        }
        IslandFit middle = new IslandFit(320, 41, 24, 11, 24, 0, 0, 0, .5f);
        assert !middle.below && middle.top == 10 && middle.height == 26;
        for (int[] limits : new int[][]{{-8, 14}, {-48, 48}, {-16, 32}, {-18, 12}}) {
            int min = limits[0], max = limits[1];
            assert IslandFit.offset(1, min, max) == min;
            assert IslandFit.offset(50, min, max) == 0;
            assert IslandFit.offset(100, min, max) == max;
            for (int i = min; i <= max; i++) {
                int position = IslandFit.position(i, min, max);
                assert Math.round(IslandFit.offset(position, min, max)) == i;
            }
        }
        for (int screen : new int[]{280, 320, 360, 393, 432, 600, 800}) {
            for (int hole : new int[]{0, 18, 25, 44, 72, 125, 240}) {
                for (int h : new int[]{14, 20, 28, 35, 42, 57}) {
                    IslandFit fit = new IslandFit(screen, 36, hole, 4, h, 0, 0);
                    assert fit.height >= 24 && fit.height <= 28 && fit.top >= 0;
                    if (hole == 0) assert !fit.below;
                    else if (fit.below) assert fit.top >= h + 4;
                    else assert fit.top <= 4 && fit.top + fit.height >= 4 + h;
                    int width = new IslandWidths(screen, fit.below ? 0 : hole).idle.auto;
                    assert width <= Math.min(68, screen * .23f);
                }
            }
        }
        System.out.println("Auto-fit, manual offsets, legacy positions and percentage limits passed");
    }

    private static void checkPhoneMatrix() {
        int cases = 0;
        for (int px : new int[]{540, 720, 828, 1080, 1170, 1220, 1440, 1536, 1800, 2160, 2560}) {
            for (int dpi = 120; dpi <= 720; dpi += 10) {
                int screen = (int) Math.floor(px * 160.0 / dpi);
                if (screen < 240) continue;
                for (int lens : new int[]{0, 12, 20, 26, 34, 44, 65, 130, 220}) {
                    for (int height : new int[]{10, 19, 26, 32, 55, 82}) {
                        for (int preset = -1; preset <= 1; preset++) {
                            IslandFit fit = new IslandFit(screen, 24, lens, 4, height, 0, 0, preset);
                            int hole = fit.below ? 0 : lens;
                            IslandWidths w = new IslandWidths(screen, hole, preset);
                            assert fit.top >= 0 && fit.height <= 28;
                            assert !fit.below || fit.top >= height + 4;
                            assert w.idle.auto >= hole + 16;
                            assert w.expanded.auto <= screen - 16 && w.player.auto <= screen - 16;
                            if (preset == 0) {
                                assert w.idle.auto <= 68 && w.music.auto <= 124;
                                assert w.compact.auto <= 156 && w.banner.auto <= 210;
                                assert w.expanded.auto <= 288 && w.player.auto <= 300;
                                if (screen >= 320) {
                                    assert w.expanded.auto <= .74f * screen;
                                    assert w.player.auto <= .77f * screen;
                                }
                            }
                            for (float pos : new float[]{0, .13f, .48f, .5f, .87f, 1}) {
                                IslandFit aligned = new IslandFit(screen, 40, lens, 4, height, 0, 0, preset, pos);
                                if (lens > 0 && (pos < .25f || pos > .75f)) {
                                    assert aligned.below && aligned.top >= 40 && aligned.top >= 4 + height;
                                }
                                if (lens == 0 || pos == .5f) assert aligned.below == fit.below;
                                float hl = (screen - hole) * pos, hr = hl + hole;
                                float center = PillBounds.center((hl + hr) / 2f, w.banner.auto, screen, 4);
                                float half = w.banner.auto / 2f;
                                float scale = fit.height / 33f;
                                PillBounds.Banner b = new PillBounds.Banner(center - half, center + half,
                                        scale, hl, hr, 72f * scale);
                                assert b.left >= center - half && b.right <= center + half;
                                assert b.split >= b.left && b.split <= b.right;
                                assert hole == 0 || b.split <= hl || b.left >= hr;
                                assert hole == 0 || b.right - 72f * scale >= hr - .001f || b.right <= hl;
                            }
                            cases++;
                        }
                    }
                }
            }
        }
        assert PillBounds.typeScale(.8f) == 1 && PillBounds.typeScale(2f) == 1.24f;
        System.out.println(cases + " phone, density, cutout and preset combinations passed");
    }

    private static void checkPlayer() {
        int cases = 0;
        for (int screen : new int[]{280, 320, 360, 393, 432, 600, 800}) {
            IslandWidths.Range range = new IslandWidths(screen, 0).player;
            for (float density : new float[]{1, 1.5f, 2, 2.75f, 3.5f, 4}) {
                float unit = Math.min(density, screen * density / 320f);
                for (int width : new int[]{range.min, range.auto, range.max}) {
                    for (int clearance : new int[]{0, 18, 32, 46}) {
                        checkPlayerRange(screen, unit, width * density, clearance * density);
                        cases += 100;
                    }
                }
            }
        }
        System.out.println(cases + " expanded player layouts, touch targets and seek ranges passed");
    }

    private static void checkPlayerRange(int screen, float unit, float width, float clearance) {
        final float eps = .001f;
        float lastScale = 0, lastHeight = 0;
        for (int pct = 1; pct <= 100; pct++) {
            PlayerLayout p = new PlayerLayout(screen, unit, width, clearance, IslandFit.offset(pct, -1, 1));
            assert p.scale > lastScale && p.height + p.headerInset > lastHeight;
            assert p.headerInset >= 0 && p.headerInset + 18 * p.scale >= clearance - eps;
            assert p.seekY + p.seekHalfHeight < p.buttonY - p.buttonHalfSize;
            assert p.buttonY + p.buttonHalfSize <= p.height;
            assert 2 * p.buttonHalfSize == 52 * unit && p.iconSize < 2 * p.buttonHalfSize;
            assert p.spacing >= 2 * p.buttonHalfSize && p.spacing + p.buttonHalfSize <= width / 2;
            assert p.seekSpan(width) > 1;
            assert Math.abs(p.seekInset + p.seekSpan(width) / 2 - width / 2) < eps;
            assert Math.abs(p.seekInset + p.seekSpan(width) - (width - p.seekInset)) < eps;
            if (pct == 1) assert Math.abs(p.scale - .8f * unit) < eps;
            if (pct == 50) {
                assert p.height < 156 * unit && p.scale < .95f * unit;
                if (screen == 360) assert Math.abs(p.scale - .84f * unit) < eps;
            }
            if (pct == 100) {
                assert Math.abs(p.scale - unit) < eps && Math.abs(p.height - 168 * unit) < eps;
            }
            lastScale = p.scale;
            lastHeight = p.height + p.headerInset;
        }
    }

    private static void checkMessageCards() {
        int checks = 0;
        for (int screen : new int[]{280, 320, 360, 393, 432, 600, 800}) {
            IslandWidths widths = new IslandWidths(screen, 0);
            assert widths.expanded.auto == Math.max(232, Math.min(288, Math.round(screen * .73f)));
            assert widths.player.auto == Math.max(240, Math.min(300, Math.round(screen * .76f)));
            for (float density : new float[]{1, 1.5f, 2, 2.75f, 3.5f, 4}) {
                float unit = Math.min(density, screen * density / 320f);
                float s = PillBounds.cardScale(unit);
                assert s == .92f * unit;
                for (int pct = 0; pct <= 100; pct++) {
                    float width = (pct == 0 ? widths.expanded.auto : widths.expanded.widthAt(pct)) * density;
                    float text = PillBounds.messageWidth(width, unit, true);
                    float left = width - (PillBounds.REPLY_INSET + PillBounds.REPLY_HALF) * unit;
                    assert text >= 96 * s && 72 * s + text < left;
                    assert left + 2 * PillBounds.REPLY_HALF * unit <= width;
                    assert Math.abs(PillBounds.messageWidth(width, unit, false) - (width - 90 * s)) < .001f;
                    float timer = PillBounds.hitHalf(50 * s, unit, true);
                    assert timer >= 25 * unit && 2 * timer < 62 * s;
                    float buttonWidth = (width - 56 * s) / 3;
                    assert PillBounds.hitHalf(42 * s, unit, false) >= 24 * unit;
                    assert 2 * PillBounds.hitHalf(buttonWidth, unit, false) < buttonWidth + 10 * s;
                    for (int body : new int[]{0, 17, 19, 24, 35, 42, 50}) {
                        float height = PillBounds.messageHeight(s, body * s);
                        assert Math.abs(height - (34 + Math.max(42, 23 + body)) * s) < .001f;
                        assert height < PillBounds.messageHeight(unit, body * unit);
                        assert height > 2 * PillBounds.REPLY_HALF * unit;
                        checks++;
                    }
                }
            }
        }
        System.out.println(checks + " smaller card layouts, button spacing and reply bounds passed");
    }

    private static void checkAlerts() {
        java.util.Random random = new java.util.Random(60304);
        for (int i = 0; i < 50_000; i++) {
            int screen = 280 + random.nextInt(470), hole = random.nextInt(73);
            float anchor = hole / 2f + random.nextFloat() * (screen - hole);
            float s = Math.min(1, (24 + random.nextInt(31)) / 33f);
            IslandWidths.Range range = new IslandWidths(screen, hole).compact;
            float width = i % 2 == 0 ? range.min : range.widthAt(1 + random.nextInt(100));
            float center = PillBounds.center(anchor + random.nextInt(97) - 48, width, screen, 4);
            float left = center - width / 2, right = center + width / 2;
            float hl = anchor - hole / 2f, hr = hl + hole;
            PillBounds.Alert a = new PillBounds.Alert(left, right, s, hl, hr);
            assert a.iconX >= left && a.iconX + 23 * s < a.dotX - 4 * s;
            assert a.dotX + 4 * s < a.titleLeft && a.titleLeft + 12 * s <= a.titleRight;
            assert a.titleRight <= right;
            assert hole == 0 || (a.iconX + 23 * s <= hl || a.iconX >= hr);
            assert hole == 0 || (a.titleRight <= hl || a.titleLeft >= hr);
            assert hole == 0 || (a.dotX + 4 * s <= hl || a.dotX - 4 * s >= hr);
        }
        for (float scale : new float[]{1, 1.5f, 2.75f, 3.5f, 4}) {
            for (int y = 12; y <= 90; y++) {
                float threshold = PillBounds.dismissDistance(y * scale, scale);
                assert threshold < y * scale && threshold >= 9 * scale && threshold <= 24 * scale;
            }
        }
        System.out.println("50,000 compact alert layouts and swipe thresholds passed");
    }

    private static void checkMusicLayout(boolean shifted) {
        java.util.Random random = new java.util.Random(60303);
        for (int i = 0; i < 50000; i++) {
            int screen = 300 + random.nextInt(400), hole = random.nextInt(90);
            float anchor = i % 3 == 0 ? screen / 2f : i % 3 == 1 ? hole / 2f : screen - hole / 2f;
            if (shifted) anchor = hole / 2f + random.nextFloat() * (screen - hole);
            float h = 24 + random.nextInt(31), scale = Math.min(1, h / 33f);
            IslandWidths.Range range = new IslandWidths(screen, hole).music;
            float width = i % 2 == 0 ? range.min : range.auto;
            float offset = shifted ? random.nextInt(97) - 48 : 0;
            float center = PillBounds.center(anchor + offset, width, screen, 4);
            float left = center - width / 2, right = center + width / 2;
            float hl = anchor - hole / 2f, hr = hl + hole;
            PillBounds.Music m = new PillBounds.Music(left, right, h, scale, hl, hr);
            assert m.artSize >= 13 * scale && m.waveWidth >= 11 * scale;
            assert m.artX >= left && m.waveX + m.waveWidth <= right;
            assert m.artX + m.artSize < m.waveX;
            assert hole == 0 || (m.artX + m.artSize <= hl || m.artX >= hr);
            assert hole == 0 || (m.waveX + m.waveWidth <= hl || m.waveX >= hr);
        }
        System.out.println("50,000 compact music layouts passed, shifted = " + shifted);
    }

    private static void checkActivitySizes() {
        for (int hole : new int[]{0, 12, 24, 36, 50, 80, 106}) {
            IslandWidths w = new IslandWidths(360, hole);
            for (IslandWidths.Range range : new IslandWidths.Range[]{w.compact, w.banner, w.music}) {
                assert range.adjusted(-1, range.widthAt(1)) == range.min;
                assert range.adjusted(0, range.min) == range.auto;
                assert range.adjusted(1, range.auto) == range.fineMin;
                assert range.adjusted(9999, range.auto) == range.max;
                if (range != w.music || hole == 0) assert range.fineMin < range.min;
                for (float width : new float[]{range.fineMin, range.auto, range.max}) {
                    for (float height : new float[]{20, 26, 33, 52}) {
                        for (int start = -hole; start <= width; start++) {
                            float end = start + hole;
                            float s = PillBounds.activityScale(Math.min(1, height / 33), 0, width,
                                    start, end, range == w.banner, range == w.music);
                            assert s > 0 && s <= 1;
                            if (range == w.music) {
                                PillBounds.Music m = new PillBounds.Music(0, width, height, s, start, end, true);
                                assert Float.isFinite(m.dotX + m.waveX + m.artX);
                            } else if (range == w.compact) {
                                PillBounds.Alert a = new PillBounds.Alert(0, width, s, start, end);
                                assert a.titleRight - a.titleLeft >= 23 * s;
                                assert a.dotX + 16 * s <= a.titleRight && a.iconX + 23 * s <= width;
                            } else {
                                PillBounds.Banner b = new PillBounds.Banner(0, width, s, start, end, 75 * s);
                                assert b.right - b.left >= 88 * s;
                                assert hole == 0 || b.right - 75 * s >= end || b.right <= start;
                            }
                        }
                    }
                }
            }
        }
    }
}
