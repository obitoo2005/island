package dev.island;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;

/** Framework-only settings. Changes are published immediately to both services. */
public final class SettingsActivity extends Activity {
    private static final int WHITE = 0xfff6f7f4, MUTED = 0xffb8bfbd, MINT = 0xffc1ed9d;
    private SharedPreferences prefs;
    private LinearLayout page, card;
    private Button preview, excluded, stop, reset, sampleChoice;
    private TextView previewState, overlayState, listenerState, mediaState, scheduleState;
    private Switch privacy;
    private final Runnable updatePreview = this::updateSample;
    private final Runnable updateStatus = this::updateStatus;
    private ProfileManager profiles;

    private enum Screen {
        HOME, NOTIFICATIONS, SIZING, ACTIVITIES, PRIVACY, CONTROLS, PILL, PLAYER, CARDS, STUDIO,
        DIAGNOSTICS, APPEARANCE, PROFILES, REPLIES
    }

    private String title(Screen screen) { return getResources().getStringArray(R.array.screen_titles)[screen.ordinal()]; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = IslandConfig.prefs(this);
        Compat.edgeToEdge(getWindow());
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.settings_page);
        scroll.setClipToPadding(false);
        page = column();
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets space = Compat.barsAndCutout(insets);
            int width = Compat.currentBounds(this).width();
            int margin = Math.max(dp(20), (width - space.left - space.right - dp(520)) / 2);
            v.setPadding(space.left + margin, space.top + dp(16), space.right + margin, space.bottom + dp(36));
            return insets;
        });
        setContentView(scroll);
        String target = getIntent().getStringExtra("screen");
        Screen screen = Screen.HOME;
        for (Screen candidate : Screen.values()) {
            if (candidate.name().equals(target)) screen = candidate;
        }
        setTitle(title(screen));
        Button back = action(getString(R.string.back), this::finish);
        back.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_back, 0, 0, 0);
        back.setCompoundDrawablePadding(dp(4));
        page.addView(back);
        TextView title = text(title(screen), 30, WHITE, true);
        title.setAccessibilityHeading(true);
        title.setPadding(0, dp(6), 0, dp(20));
        page.addView(title);
        newCard();
        switch (screen) {
            case HOME:
                link(Screen.NOTIFICATIONS, R.drawable.ic_messages);
                link(Screen.REPLIES, R.drawable.ic_reply);
                link(Screen.SIZING, R.drawable.ic_size);
                link(Screen.ACTIVITIES, R.drawable.ic_activity);
                link(Screen.PRIVACY, R.drawable.ic_privacy);
                link(Screen.CONTROLS, R.drawable.ic_controls);
                section(getString(R.string.configuration));
                link(Screen.APPEARANCE, R.drawable.ic_size);
                link(Screen.PROFILES, R.drawable.ic_controls);
                section(getString(R.string.tools));
                link(Screen.STUDIO, R.drawable.ic_activity);
                link(Screen.DIAGNOSTICS, R.drawable.ic_privacy);
                break;
            case NOTIFICATIONS: notifications(); break;
            case REPLIES: replyControls(); break;
            case SIZING: sizeMenu(); break;
            case ACTIVITIES: activities(); break;
            case PRIVACY: privacyOptions(); break;
            case CONTROLS: controls(); break;
            case PILL: pillOptions(); break;
            case PLAYER: playerOptions(); break;
            case CARDS: cardOptions(); break;
            case STUDIO: studio(); break;
            case DIAGNOSTICS: diagnostics(); break;
            case APPEARANCE: appearance(); break;
            case PROFILES:
                profiles = new ProfileManager(this, card, prefs);
                profiles.show();
                break;
        }
    }

    private void link(Screen target, int icon) {
        String detail = getResources().getStringArray(R.array.screen_details)[target.ordinal()];
        if (card.getChildCount() != 0) {
            View rule = new View(this);
            rule.setBackgroundColor(0xff303436);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
            lp.setMarginStart(dp(42));
            card.addView(rule, lp);
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(0, dp(15), 0, dp(15));
        row.setMinimumHeight(dp(72));
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);
        row.setFocusable(true);
        row.setContentDescription(title(target) + ", " + detail);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(v, info);
                info.setClassName(Button.class.getName());
            }
        });
        row.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)
                .putExtra("screen", target.name())));
        ImageView mark = new ImageView(this);
        mark.setImageResource(icon);
        mark.setColorFilter(MINT);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout labels = column();
        labels.setPaddingRelative(dp(16), 0, dp(8), 0);
        labels.addView(text(title(target), 17, WHITE, true));
        labels.addView(text(detail, 14, MUTED, false));
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_back);
        arrow.setColorFilter(MUTED);
        arrow.setRotation(180);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(18), dp(18)));
        card.addView(row);
    }

    private void notifications() {
        String[] modes = getResources().getStringArray(R.array.notification_modes);
        String[] hints = getResources().getStringArray(R.array.notification_hints);
        Button mode = new Button(this, null, 0, R.style.AccessButton);
        card.addView(mode);
        TextView hint = text("", 14, MUTED, false);
        card.addView(hint);
        Runnable refresh = () -> {
            int selected = IslandConfig.mode(prefs);
            mode.setText(getString(R.string.choice_label, getString(R.string.notification_mode), modes[selected]));
            hint.setText(hints[selected]);
        };
        refresh.run();
        mode.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.notification_mode)
                .setSingleChoiceItems(modes, IslandConfig.mode(prefs), (dialog, index) -> {
                    prefs.edit().putInt("mode", index).apply();
                    refresh.run();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show());
        divider();
        toggle(getString(R.string.sender_visible), "previews", true);
        note(getString(R.string.sender_visible_help));
        slider(getString(R.string.card_duration), "hold", 2, 10, 5, false);
        toggle(getString(R.string.group_count), "group_count", true);
        note(getString(R.string.group_help));
        card.addView(action(getString(R.string.style_title), () -> apps(AppPicker.Mode.STYLE)));
        note(getString(R.string.styles_help));
        toggle(getString(R.string.quick_reply), "quick_replies", true);
        note(getString(R.string.quick_reply_help));
        excluded = action("", () -> apps(AppPicker.Mode.EXCLUDE));
        updateExcluded();
        card.addView(excluded);
        note(getString(R.string.exclude_help));
    }

    private void replyControls() {
        Switch replies = toggle(getString(R.string.quick_reply), "quick_replies", true);
        note(getString(R.string.quick_reply_help));
        Button example = action(getString(R.string.try_reply), () -> dev.island.ui.ReplyComposer.preview(this));
        example.setEnabled(replies.isChecked());
        replies.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("quick_replies", on).apply();
            example.setEnabled(on);
        });
        card.addView(example);
        divider();
        toggle(getString(R.string.switcher), "activity_switcher", false);
        note(getString(R.string.switcher_help));
        card.addView(action(getString(R.string.try_switcher), () -> Samples.start(this)));
    }

    private void privacyOptions() {
        privacy = toggle(getString(R.string.private_mode), IslandConfig.PRIVACY, false);
        note(getString(R.string.privacy_help));
        scheduleState = text("", 15, MINT, true);
        card.addView(scheduleState);
        toggle(getString(R.string.schedule_label), PrivacySchedule.ENABLED, false);
        timeButton(R.string.from, PrivacySchedule.START, PrivacySchedule.NIGHT);
        timeButton(R.string.until, PrivacySchedule.END, PrivacySchedule.MORNING);
        note(getString(R.string.schedule_help));
        divider();
        toggle(getString(R.string.indicators), "privacy_dots", true);
        note(getString(R.string.indicators_help));
        toggle(getString(R.string.mic_square), "mic_square", false);
        note(getString(R.string.sensor_help));
        divider();
        toggle(getString(R.string.lockscreen), "lockscreen", false);
        note(getString(R.string.lockscreen_help));
    }

    private void sizeMenu() {
        link(Screen.PILL, R.drawable.ic_size);
        link(Screen.PLAYER, R.drawable.ic_music);
        link(Screen.CARDS, R.drawable.ic_messages);
        link(Screen.APPEARANCE, R.drawable.ic_size);
        link(Screen.STUDIO, R.drawable.ic_activity);
        section(getString(R.string.reset));
        card.addView(action(getString(R.string.reset_widths), () -> resetGeometry(true)));
        card.addView(action(getString(R.string.reset_geometry), () -> resetGeometry(false)));
    }

    private void pillOptions() {
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        widthSlider(card, getString(R.string.idle_width), widths.idle);
        slider(getString(R.string.height), "shape_h", -8, 14, 0, true);
        slider(getString(R.string.horizontal), "shape_x", -48, 48, 0, true);
        slider(getString(R.string.vertical), "shape_y", -16, 32, 0, true);
        slider(getString(R.string.card_corners), "shape_r", -18, 12, 0, true);
        note(getString(R.string.pill_hint));
    }

    private void playerOptions() {
        preview = action("", this::togglePreview);
        card.addView(preview);
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        widthSlider(card, getString(R.string.media_width), widths.music);
        widthSlider(card, getString(R.string.expanded_player), widths.player);
        slider(getString(R.string.player_size), IslandConfig.PLAYER_SIZE, -1, 1, 0, true);
        note(getString(R.string.player_hint));
        section(getString(R.string.playback));
        choice(R.string.linger, "linger", R.array.linger_options, 3, 0);
        toggle(getString(R.string.media_actions), "media_actions", true);
        note(getString(R.string.media_help));
        toggle(getString(R.string.output), "output", false);
        note(getString(R.string.output_hint));
        toggle(getString(R.string.economy), "look_economy", false);
        note(getString(R.string.economy_help));
        toggle(getString(R.string.music_tint), "look_tint", true);
        choice(R.string.rounding, "look_corners", R.array.corners, 2, 0);
    }

    private void cardOptions() {
        LinearLayout manualCards = column();
        toggle(getString(R.string.custom_cards), IslandConfig.CUSTOM_CARDS, false, manualCards);
        note(getString(R.string.custom_hint));
        card.addView(manualCards);
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        widthSlider(manualCards, getString(R.string.activity_width), widths.compact);
        widthSlider(manualCards, getString(R.string.charging_width), widths.banner);
        widthSlider(manualCards, getString(R.string.expanded_width), widths.expanded);
    }

    private void activities() {
        toggle(getString(R.string.stack), "stack", true);
        note(getString(R.string.stack_help));
        card.addView(action(getString(R.string.per_app), () -> apps(AppPicker.Mode.RULES)));
        note(getString(R.string.rule_detail));
        divider();
        String[] names = getResources().getStringArray(R.array.kinds);
        for (int i = 0; i < ActivityRules.KINDS.length; i++) {
            if (i == 7) {
                section(getString(R.string.live_updates));
                note(getString(R.string.event_hint));
            }
            toggle(names[i], "show_" + ActivityRules.KINDS[i], true);
        }
        note(getString(R.string.rule_footnote));
        section(getString(R.string.system_events));
        toggle(getString(R.string.charging), "show_charging", true);
        toggle(getString(R.string.charge_estimate), "charge_estimate", true);
        note(getString(R.string.charge_hint));
        toggle(getString(R.string.ringer_changes), "show_ringer", true);
        toggle(getString(R.string.headphones), "show_headphones", true);
        section(getString(R.string.kira_section));
        toggle(getString(R.string.kira_wifi), "notice_wifi", true);
        toggle(getString(R.string.kira_airplane), "notice_airplane", true);
        toggle(getString(R.string.kira_usb), "notice_usb", true);
        toggle(getString(R.string.kira_hotspot), "notice_hotspot", true);
        toggle(getString(R.string.kira_brightness), "notice_brightness", true);
        toggle(getString(R.string.kira_low_battery), "notice_low_battery", true);
        toggle(getString(R.string.kira_dnd), "notice_dnd", true);
        toggle(getString(R.string.kira_pay), "notice_pay", true);
        toggle(getString(R.string.kira_torch), "notice_torch", true);
        toggle(getString(R.string.kira_alarm), "notice_alarm", true);
        toggle(getString(R.string.kira_alarm_set), "notice_alarm_set", true);
        toggle(getString(R.string.kira_unlock), "notice_unlock", false);
        toggle(getString(R.string.kira_face), "face_unlock", true);
        toggle(getString(R.string.kira_lyrics), "lyrics", false);
        Switch alive = toggle(getString(R.string.kira_keep_alive), "keep_alive", false);
        alive.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("keep_alive", on).apply();
            if (on) KeepAlive.start(this);
            else KeepAlive.stop(this);
        });
        card.addView(action(getString(R.string.kira_updates), () -> Updates.check(this)));
        section(getString(R.string.dash_section));
        toggle(getString(R.string.dash_enable), "dashboard", true);
        note(getString(R.string.dash_hint));
        Switch sky = toggle(getString(R.string.dash_weather), "weather", false);
        sky.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("weather", on).apply();
            if (on && prefs.getString("weather_city", "").isEmpty()
                    && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION}, 41);
            }
        });
        Button city = action("", () -> {});
        Runnable showCity = () -> {
            String saved = prefs.getString("weather_city", "");
            city.setText(getString(R.string.dash_city, saved.isEmpty() ? getString(R.string.dash_city_auto) : saved));
        };
        showCity.run();
        city.setOnClickListener(v -> {
            android.widget.EditText field = new android.widget.EditText(this);
            field.setSingleLine(true);
            field.setText(prefs.getString("weather_city", ""));
            new AlertDialog.Builder(this).setTitle(R.string.dash_city_title).setView(field)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        prefs.edit().putString("weather_city", field.getText().toString().trim()).apply();
                        showCity.run();
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        card.addView(city);
        toggle(getString(R.string.dash_fahrenheit), "weather_f", false);
        Switch walk = toggle(getString(R.string.dash_steps_toggle), "steps", false);
        walk.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("steps", on).apply();
            if (on && android.os.Build.VERSION.SDK_INT >= 29
                    && checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.ACTIVITY_RECOGNITION}, 42);
            }
            dev.island.events.IslandListener.refreshIfConnected();
        });
        card.addView(action(getString(R.string.dash_pinned), this::pickPinned));
        toggle(getString(R.string.scroll_top), "scroll_top", false);
        note(getString(R.string.scroll_top_hint));
        toggle(getString(R.string.network_speed), "network_speed", true);
        toggle(getString(R.string.history), "history", true);
        card.addView(action(getString(R.string.history_show), this::showHistory));
    }

    private void pickPinned() {
        android.content.pm.PackageManager pm = getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> found = pm.queryIntentActivities(home, 0);
        java.util.TreeMap<String, String> apps = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (android.content.pm.ResolveInfo info : found) {
            String pkg = info.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            apps.put(String.valueOf(info.loadLabel(pm)) + "\u0000" + pkg, pkg);
        }
        String[] labels = new String[apps.size()];
        String[] packages = new String[apps.size()];
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>();
        for (String pkg : prefs.getString("pinned_apps", "").split(",")) if (!pkg.isEmpty()) chosen.add(pkg);
        boolean[] checked = new boolean[apps.size()];
        int i = 0;
        for (java.util.Map.Entry<String, String> e : apps.entrySet()) {
            labels[i] = e.getKey().substring(0, e.getKey().indexOf('\u0000'));
            packages[i] = e.getValue();
            checked[i] = chosen.contains(packages[i]);
            i++;
        }
        new AlertDialog.Builder(this).setTitle(R.string.dash_pinned)
                .setMultiChoiceItems(labels, checked, (d, which, on) -> {
                    if (on) chosen.add(packages[which]);
                    else chosen.remove(packages[which]);
                })
                .setPositiveButton(android.R.string.ok, (d, w) ->
                        prefs.edit().putString("pinned_apps", String.join(",", chosen)).apply())
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showHistory() {
        java.util.List<dev.island.events.History.Entry> entries = dev.island.events.History.entries();
        StringBuilder text = new StringBuilder();
        java.text.DateFormat clock = android.text.format.DateFormat.getTimeFormat(this);
        for (dev.island.events.History.Entry e : entries) {
            if (text.length() > 0) text.append("\n\n");
            text.append(clock.format(new java.util.Date(e.time))).append("  ").append(e.app).append('\n')
                    .append(e.title);
            if (!e.text.isEmpty()) text.append(" · ").append(e.text);
        }
        new AlertDialog.Builder(this).setTitle(R.string.history_show)
                .setMessage(text.length() == 0 ? getString(R.string.history_empty) : text)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.history_clear, (d, w) -> dev.island.events.History.clear())
                .show();
    }

    private void appearance() {
        choice(R.string.presets, IslandConfig.PRESET, R.array.preset_names, 0, -1);
        note(getString(R.string.preset_help));
        link(Screen.STUDIO, R.drawable.ic_activity);
        section(getString(R.string.motion));
        choice(R.string.speed, "look_speed", R.array.speed_names, 1, 0);
        choice(R.string.bounce, "look_bounce", R.array.bounce_names, 2, 0);
        toggle(getString(R.string.kira_motion), "look_soft", true);
        toggle(getString(R.string.kira_size), "look_kira_size", true);
        section(getString(R.string.effects));
        toggle(getString(R.string.glow), "look_glow", false);
        toggle(getString(R.string.kira_glass), "look_glass", false);
        toggle(getString(R.string.vinyl), "look_vinyl", false);
        choice(R.string.island_color, "look_color", R.array.island_colors, 0, 0);
        toggle(getString(R.string.shadow), "look_shadow", false);
        toggle(getString(R.string.music_tint), "look_tint", true);
        choice(R.string.rounding, "look_corners", R.array.corners, 2, 0);
    }

    private void choice(int label, String key, int options, int fallback, int offset) {
        Button button = action("", () -> {});
        String[] labels = getResources().getStringArray(options);
        Runnable update = () -> button.setText(getString(R.string.choice_label, getString(label),
                labels[prefs.getInt(key, fallback) - offset]));
        button.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(label)
                .setSingleChoiceItems(labels, prefs.getInt(key, fallback) - offset, (dialog, i) -> {
                    prefs.edit().putInt(key, i + offset).apply();
                    update.run();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show());
        update.run();
        card.addView(button);
    }

    private void timeButton(int title, String key, int fallback) {
        Button button = action("", () -> {});
        Runnable update = () -> {
            int minute = prefs.getInt(key, fallback);
            java.util.Calendar clock = java.util.Calendar.getInstance();
            clock.set(java.util.Calendar.HOUR_OF_DAY, minute / 60);
            clock.set(java.util.Calendar.MINUTE, minute % 60);
            button.setText(getString(R.string.time_choice, getString(title),
                    android.text.format.DateFormat.getTimeFormat(this).format(clock.getTime())));
        };
        update.run();
        button.setOnClickListener(v -> {
            int minute = prefs.getInt(key, fallback);
            new android.app.TimePickerDialog(this, (picker, hour, min) -> {
                boolean start = PrivacySchedule.START.equals(key);
                int other = prefs.getInt(start ? PrivacySchedule.END : PrivacySchedule.START,
                        start ? PrivacySchedule.MORNING : PrivacySchedule.NIGHT);
                if (hour * 60 + min == other) {
                    Toast.makeText(this, R.string.time_invalid, Toast.LENGTH_SHORT).show();
                    return;
                }
                prefs.edit().putInt(key, hour * 60 + min).apply();
                update.run();
            }, minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(this)).show();
        });
        card.addView(button);
    }

    private void controls() {
        Switch feedback = toggle(getString(R.string.haptic), "haptics", true);
        Switch events = toggle(getString(R.string.vibrate_events), "event_haptics", true);
        events.setEnabled(feedback.isChecked());
        Button test = new Button(this, null, 0, R.style.AccessButton);
        test.setText(R.string.test_haptics);
        test.setOnClickListener(view -> {
            if (!dev.island.ui.Haptics.preview(view)) {
                Toast.makeText(this, getString(R.string.haptic_system), Toast.LENGTH_SHORT).show();
            }
        });
        test.setEnabled(feedback.isChecked());
        feedback.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("haptics", on).apply();
            events.setEnabled(on);
            test.setEnabled(on);
        });
        card.addView(test);
        note(getString(R.string.haptic_help));
        slider(getString(R.string.collapse_timer), "auto_close", 0, 20, 8, false);
        note(getString(R.string.collapse_help));
        section(getString(R.string.gesture_title));
        choice(R.string.gesture_tap, "tap", R.array.gesture_options, 0, 0);
        choice(R.string.gesture_hold, "hold_action", R.array.gesture_options, 1, 0);
        choice(R.string.gesture_double, "double_tap", R.array.double_options, 0, 0);
        toggle(getString(R.string.reverse), "reverse_swipe", false);
        note(getString(R.string.gesture_help));
        section(getString(R.string.display));
        toggle(getString(R.string.landscape), "landscape", false);
        choice(R.string.fullscreen, "fullscreen", R.array.fullscreen_modes, 0, 0);
        note(getString(R.string.fullscreen_help));
        toggle(getString(R.string.game_mode), "game_mode", false);
        note(getString(R.string.game_help));
    }

    private void studio() {
        previewState = text("", 18, WHITE, true);
        previewState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(previewState);
        note(getString(R.string.studio_hint));
        String[] names = getResources().getStringArray(R.array.preview_names);
        sampleChoice = action(getString(R.string.preview_none), () -> new AlertDialog.Builder(this)
                .setTitle(R.string.studio).setSingleChoiceItems(names,
                        Samples.current() == null ? -1 : Samples.current().ordinal(), (dialog, index) -> {
                            dialog.dismiss();
                            Samples.start(this, Samples.Kind.values()[index]);
                        }).setNegativeButton(android.R.string.cancel, null).show());
        card.addView(sampleChoice);
        reset = action(getString(R.string.reset_preview), () -> {
            if (Samples.current() != null) {
                Samples.Kind sample = Samples.current();
                Samples.stop();
                Samples.start(this, sample);
            }
        });
        stop = action(getString(R.string.stop_preview), Samples::stop);
        card.addView(reset);
        card.addView(stop);
        note(getString(R.string.sample_no_close));
        section(getString(R.string.studio_fit));
        link(Screen.PILL, R.drawable.ic_size);
        link(Screen.CARDS, R.drawable.ic_messages);
        link(Screen.PLAYER, R.drawable.ic_music);
        link(Screen.APPEARANCE, R.drawable.ic_controls);
        link(Screen.NOTIFICATIONS, R.drawable.ic_messages);
    }

    private void updateSample() {
        if (preview != null) preview.setText(IslandHub.previewing() ? R.string.stop_preview : R.string.preview_music);
        if (previewState == null) return;
        Samples.Kind sample = Samples.current();
        reset.setEnabled(sample != null);
        stop.setEnabled(sample != null);
        if (IslandConfig.privateSharing(this)) {
            previewState.setText(R.string.preview_private);
        } else if (sample == null) {
            previewState.setText(IslandHub.calling() ? R.string.preview_call : R.string.studio);
        } else {
            previewState.setText(getString(R.string.preview_active,
                    getResources().getStringArray(R.array.preview_names)[sample.ordinal()]));
        }
    }

    private void diagnostics() {
        overlayState = text("", 16, WHITE, true);
        listenerState = text("", 16, WHITE, true);
        mediaState = text("", 16, WHITE, true);
        card.addView(overlayState);
        card.addView(listenerState);
        card.addView(mediaState);
        card.addView(action(getString(R.string.fix_access), () -> {
            String destination = !IslandService.isEnabled(this) || !IslandHub.connected()
                    ? android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
                    : android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS;
            try { startActivity(new Intent(destination)); }
            catch (RuntimeException unavailable) {
                Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_SHORT).show();
            }
        }));
        card.addView(action(getString(R.string.retry_connection),
                () -> {
                    dev.island.events.IslandListener.retryConnections(this);
                    updateStatus();
                }));
        section(getString(R.string.why));
        toggle(getString(R.string.decisions), Diagnostics.KEY, false);
        note(getString(R.string.diagnostic_help));
        card.addView(action(getString(R.string.choose_app), () -> apps(AppPicker.Mode.DIAGNOSE)));
        card.addView(action(getString(R.string.clear_decisions), () -> {
            Diagnostics.clear();
            Toast.makeText(this, R.string.cleared, Toast.LENGTH_SHORT).show();
        }));
        link(Screen.NOTIFICATIONS, R.drawable.ic_messages);
        link(Screen.ACTIVITIES, R.drawable.ic_activity);
        link(Screen.PRIVACY, R.drawable.ic_privacy);
    }

    private void updateStatus() {
        if (overlayState != null) {
            boolean listenerGranted = getSystemService(android.app.NotificationManager.class)
                    .isNotificationListenerAccessGranted(new android.content.ComponentName(this,
                            dev.island.events.IslandListener.class));
            displayStatus(overlayState, R.string.overlay_status, IslandService.isEnabled(this), IslandHub.connected());
            displayStatus(listenerState, R.string.listener_status, listenerGranted, dev.island.events.IslandListener.connected());
            if (prefs.getBoolean("enabled", false) && !IslandConfig.privateSharing(this)) {
                displayStatus(mediaState, R.string.media_status, listenerGranted,
                        dev.island.events.IslandListener.mediaConnected());
            } else {
                mediaState.setText(getString(R.string.diagnostic_status, getString(R.string.media_status),
                        getString(R.string.paused)));
                mediaState.setTextColor(MUTED);
            }
        }
        syncPrivacy();
        if (overlayState != null || scheduleState != null || previewState != null) {
            page.removeCallbacks(updateStatus);
            page.postDelayed(updateStatus, 2000L);
        }
    }

    private void displayStatus(TextView view, int label, boolean granted, boolean connected) {
        view.setText(getString(R.string.diagnostic_status, getString(label),
                getString(connected ? R.string.service_ready : granted ? R.string.service_waiting : R.string.service_missing)));
        view.setTextColor(connected ? MINT : WHITE);
    }

    @Override protected void onResume() {
        super.onResume();
        IslandHub.observePreview(updatePreview, true);
        updateStatus();
        prefs.registerOnSharedPreferenceChangeListener(privacyChange);
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener privacyChange = (p, key) -> {
        if (PrivacySchedule.affects(key)) syncPrivacy();
        if (Diagnostics.KEY.equals(key)) Diagnostics.setEnabled(p.getBoolean(key, false));
    };

    private void syncPrivacy() {
        boolean hidden = IslandConfig.privateSharing(this);
        if (privacy != null) privacy.setChecked(prefs.getBoolean(IslandConfig.PRIVACY, false));
        if (scheduleState != null) {
            scheduleState.setVisibility(IslandConfig.scheduled(prefs) ? View.VISIBLE : View.GONE);
            scheduleState.setText(R.string.active_schedule);
        }
        if (preview != null) preview.setEnabled(!hidden);
        if (sampleChoice != null) sampleChoice.setEnabled(!hidden);
        updateSample();
    }

    @Override protected void onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(privacyChange);
        IslandHub.observePreview(updatePreview, false);
        page.removeCallbacks(updateStatus);
        super.onPause();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (profiles != null && result == RESULT_OK && data != null && data.getData() != null) {
            profiles.transfer(request, data.getData());
        }
    }

    private void togglePreview() {
        if (IslandHub.previewing()) Samples.stop();
        else Samples.startMusic(this);
        updateSample();
    }

    private Switch toggle(String title, String key, boolean def) {
        return toggle(title, key, def, null);
    }

    private Switch toggle(String title, String key, boolean def, View details) {
        Switch v = new Switch(this);
        v.setText(title);
        v.setTextColor(WHITE);
        v.setSwitchPadding(dp(12));
        v.setTextSize(16);
        v.setMinHeight(dp(52));
        v.setChecked(prefs.getBoolean(key, def));
        if (details != null) details.setVisibility(v.isChecked() ? View.VISIBLE : View.GONE);
        v.setOnCheckedChangeListener((button, on) -> {
            if (details != null) details.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on == def && IslandConfig.CUSTOM_CARDS.equals(key)) prefs.edit().remove(key).apply();
            else prefs.edit().putBoolean(key, on).apply();
        });
        card.addView(v);
        return v;
    }

    private void resetGeometry(boolean widthsOnly) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (IslandConfig.geometry(key) && (!widthsOnly || key.startsWith("shape_width_") || key.equals("shape_w"))) {
                editor.remove(key);
            }
        }
        editor.apply();
        Toast.makeText(this, widthsOnly ? R.string.widths_reset : R.string.geometry_reset, Toast.LENGTH_SHORT).show();
    }

    private void widthSlider(LinearLayout group, String name, IslandWidths.Range range) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(name, 16, WHITE, false), new LinearLayout.LayoutParams(0, -2, 1));
        Button value = new Button(this, null, 0, R.style.AccessButton);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setTextSize(14);
        value.setPaddingRelative(dp(8), 0, 0, 0);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        group.addView(row);
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription(getString(R.string.width_description, name));
        seek.setMax(100);
        seek.setMin(1);
        seek.setKeyProgressIncrement(1);
        seek.setEnabled(range.min < range.max);
        Runnable refresh = () -> {
            int width = IslandConfig.width(prefs, range);
            int percent = IslandFit.percent(prefs.getInt(range.percentKey, range.percentOf(width)));
            boolean automatic = !prefs.contains(range.percentKey) && !prefs.contains(range.key)
                    && width == range.auto;
            seek.setProgress(percent);
            value.setText(getString(automatic ? R.string.width_auto : R.string.width_manual, percent));
            value.setContentDescription(getString(R.string.width_reset, name, range.percentOf(range.auto)));
            Compat.stateDescription(seek, getString(automatic ? R.string.auto_percent : R.string.plain_percent, percent));
        };
        refresh.run();
        value.setOnClickListener(v -> {
            SharedPreferences.Editor edit = prefs.edit().remove(range.key).remove(range.percentKey);
            if ("shape_width_idle".equals(range.key)) edit.remove("shape_w");
            edit.apply();
            refresh.run();
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int percent, boolean user) {
                if (!user) return;
                prefs.edit().putInt(range.percentKey, percent).apply();
                value.setText(getString(R.string.width_manual, percent));
                Compat.stateDescription(bar, getString(R.string.plain_percent, percent));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        group.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void slider(String name, String key, int min, int max, int def, boolean shape) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);
        row.addView(text(name, 16, WHITE, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text("", 15, MINT, true);
        row.addView(value);
        card.addView(row);
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription(name);
        String stored = shape ? key + "_percent" : key;
        seek.setMax(shape ? 100 : max);
        seek.setMin(shape ? 1 : min);
        seek.setKeyProgressIncrement(1);
        Runnable refresh = () -> {
            int n = seek.getProgress();
            String display = shape ? getString(n == 50 ? R.string.width_auto : R.string.plain_percent, n)
                    : n == 0 ? getString(R.string.privacy_off) : getString(R.string.seconds, n);
            value.setText(display);
            Compat.stateDescription(seek, display);
        };
        int initial = shape ? IslandFit.position(prefs.getInt(key, def), min, max) : def;
        seek.setProgress(prefs.getInt(stored, initial));
        refresh.run();
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean user) {
                refresh.run();
                if (!user) return;
                if (shape && p == 50) prefs.edit().remove(key).remove(stored).apply();
                else prefs.edit().putInt(stored, p).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        card.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void apps(AppPicker.Mode mode) {
        new AppPicker(this, prefs, this::updateExcluded).open(mode);
    }

    private void updateExcluded() {
        if (excluded != null) excluded.setText(getString(R.string.excluded_count,
                prefs.getStringSet("excluded", Collections.emptySet()).size()));
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private TextView text(String label, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(2), 1f);
        if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private void section(String title) {
        TextView heading = text(title, 20, WHITE, true);
        heading.setAccessibilityHeading(true);
        heading.setPaddingRelative(dp(2), dp(24), 0, dp(10));
        page.addView(heading);
        newCard();
    }

    private void newCard() {
        card = column();
        card.setBackgroundResource(R.drawable.card);
        card.setPadding(dp(18), dp(10), dp(18), dp(14));
        page.addView(card);
    }

    private void note(String value) {
        TextView note = text(value, 14, MUTED, false);
        note.setPadding(0, dp(4), 0, dp(6));
        card.addView(note);
    }

    private void divider() {
        View rule = new View(this);
        rule.setBackgroundColor(0xff353938);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.setMargins(0, dp(14), 0, dp(8));
        card.addView(rule, lp);
    }

    private Button action(String title, Runnable run) {
        Button button = new Button(this, null, 0, R.style.AccessButton);
        button.setText(title);
        button.setOnClickListener(v -> run.run());
        return button;
    }
}
