package dev.island.ui;

/** Every material keeps text readable and keeps the pill over the camera opaque black. */
public final class MaterialTest {
    public static void main(String[] args) {
        int checked = 0;
        java.util.Random random = new java.util.Random(7);
        int[] fixed = {0xffff9f0a, 0xff30d158, 0xffff453a, 0xff0a84ff, 0xffff375f, 0xffffffff, 0xff0000e0,
                0xff202020, 0xff7f00ff, 0xff004400, 0xffebebf5};
        for (int i = 0; i < 20_000; i++) {
            int accent = i < fixed.length ? fixed[i] : 0xff000000 | random.nextInt(0x1000000);
            for (int material = 0; material < Material.COUNT; material++) {
                for (boolean tint : new boolean[] {false, true}) {
                    assert Material.surface(material, accent, false, tint) == 0xff000000
                            : "Pill over the camera must stay opaque black";
                    int surface = Material.surface(material, accent, true, tint);
                    for (boolean call : new boolean[] {false, true}) {
                        int color = Material.readable(accent, surface, material, call);
                        for (int behind : new int[] {0xff000000, 0xffffffff, 0xff808080}) {
                            double ratio = Material.contrast(color, Material.composite(surface, behind));
                            assert ratio >= Material.MINIMUM_CONTRAST - 1e-9
                                    : String.format("Contrast %.2f for %08x on material %d", ratio, accent, material);
                            // White text keeps at least AA on every card.
                            assert Material.contrast(0xffffffff, Material.composite(surface, behind)) >= 4.5;
                            checked++;
                        }
                        if (material == Material.MONOCHROME && !call) {
                            int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
                            assert Math.abs(r - b) < 8 && Math.abs(g - b) < 8 : "Monochrome shows colour";
                        }
                    }
                }
            }
        }
        // The default OLED material keeps 7.0.3's colours where they already read well.
        for (int c : new int[] {0xffff9f0a, 0xff30d158, 0xffff453a, 0xff0a84ff, 0xffff375f, 0xffffffff}) {
            assert Material.readable(c, 0xff000000, Material.OLED, false) == c : "Default accent changed";
        }
        assert Material.dim(0xffff9f0a) == (0xff000000 | (255 / 7) << 16 | (0x9f / 7) << 8 | (0x0a / 7));
        System.out.println(checked + " material, accent and backdrop contrasts passed");
    }
}
