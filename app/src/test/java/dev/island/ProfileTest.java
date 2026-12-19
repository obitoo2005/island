package dev.island;

import java.util.Set;

public final class ProfileTest {
    public static void main(String[] args) {
        for (String reserved : new String[]{"enabled","welcomed","privacy_mode","diagnostics","game_mode","credentials",
                "show_made_up","rule:call:","rule:new:org.example","rule:progress:invalid/package"}) {
            assert !ProfileSchema.allowed(reserved, true) : reserved;
        }
        for (String kind : ActivityRules.KINDS) {
            assert ProfileSchema.allowed("show_" + kind, true);
            assert ProfileSchema.allowed(ActivityRules.key("org.example", kind), false);
        }
        for (String group : new String[]{"compact", "banner"}) {
            assert ProfileSchema.allowed("shape_width_" + group + "_tenths", 0);
            assert ProfileSchema.allowed("shape_width_" + group + "_tenths", 1125);
            assert ProfileSchema.allowed("shape_height_" + group + "_tenths", 200);
            assert ProfileSchema.allowed("shape_height_" + group + "_tenths", 520);
            assert !ProfileSchema.allowed("shape_height_" + group + "_tenths", 521);
        }
        assert ProfileSchema.allowed("lock_width_tenths", 1965);
        assert !ProfileSchema.allowed("lock_width_tenths", 639);
        assert ProfileSchema.allowed("lock_height_tenths", 521);
        assert !ProfileSchema.allowed("lock_height_tenths", 641);
        assert ProfileSchema.allowed("schedule_start", 1439);
        assert !ProfileSchema.allowed("schedule_start", 1440);
        assert !ProfileSchema.allowed("hold", 0);
        for (String k : new String[]{"voice", "stream", "steps", "update", "usb"}) {
            assert !ActivityRules.defaultOn(k);
            assert ActivityRules.known(k);
        }
        assert ProfileSchema.allowed("look_player", 4);
        for (int i = 0; i < 4; i++) assert ProfileSchema.allowed("silk_material", i);
        assert !ProfileSchema.allowed("silk_material", -1);
        assert !ProfileSchema.allowed("silk_material", 4);
        assert !ProfileSchema.allowed("silk_material", "1");
        assert !ProfileSchema.allowed("look_player", 5);
        assert !ProfileSchema.allowed("look_wave", -1);
        assert ProfileSchema.allowed("look_wave", 2);
        assert !ProfileSchema.allowed("look_corners", 4);
        assert !ProfileSchema.allowed("shape_x_percent", 0);
        assert ProfileSchema.allowed("shape_width_music_percent", 100);
        assert !ProfileSchema.allowed("shape_width_music_percent", 101);
        assert !ProfileSchema.allowed("mode", "2");
        assert !ProfileSchema.allowed("previews", 1);
        for (String option : new String[]{"quick_replies", "activity_switcher", "stack"}) {
            assert ProfileSchema.allowed(option, false) && ProfileSchema.allowed(option, true);
            assert !ProfileSchema.allowed(option, "true");
        }
        assert ProfileSchema.allowed("excluded", Set.of("org.test", "android"));
        assert !ProfileSchema.allowed("excluded", Set.of("org.test", 10));
        assert ProfileSchema.allowed("alert_style:org.test", "PRIVATE");
        assert !ProfileSchema.allowed("alert_style:org.test", "OTHER");
        System.out.println("Profile allowlist, ranges, per-app rules and protected preferences passed");
    }
}
