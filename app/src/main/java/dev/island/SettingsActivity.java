package dev.island;

import android.app.Activity;
import dev.island.events.LivePanel;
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
    private static final int LYRICS_FOLDER = 6107;
    private static final int INK = Silk.INK, MUTED = Silk.BODY, ACCENT = Silk.LINK;
    private SilkDesign design;
    private boolean home;
    private SharedPreferences prefs;
    LinearLayout page, card;
    private Button preview, excluded, stop, reset, sampleChoice;
    private TextView previewState, overlayState, listenerState, mediaState, scheduleState;
    private Switch privacy;
    private final Runnable updatePreview = this::updateSample;
    private final Runnable updateStatus = this::updateStatus;
    private ProfileManager profiles;

    private enum Screen {
        HOME, NOTIFICATIONS, SIZING, ACTIVITIES, PRIVACY, CONTROLS, PILL, PLAYER, CARDS, STUDIO,
        DIAGNOSTICS, APPEARANCE, PROFILES, REPLIES, RELIABILITY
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

        String target = getIntent().getStringExtra("screen");
        Screen screen = Screen.HOME;
        for (Screen candidate : Screen.values()) {
            if (candidate.name().equals(target)) screen = candidate;
        }
        if ("DESIGN".equals(target)) {
            scroll.setOnApplyWindowInsetsListener(null);
            design = new SilkDesign(this, scroll, page, state);
            return;
        }
        home = screen == Screen.HOME;
        setTitle(home ? "Settings" : title(screen));
        if (home) {
            scroll.setOnApplyWindowInsetsListener(null);
            page.setPadding(dp(18), 0, dp(18), dp(16));
            Silk.mount(this, scroll, 2);
            LinearLayout header = Silk.row(this);
            TextView title = Silk.label(this, "Settings", 39, Silk.INK, true);
            title.setLetterSpacing(-.045f);
            title.setAccessibilityHeading(true);
            header.addView(title, Silk.share());
            header.addView(new SilkRibbon(this, true), dp(105), dp(82));
            page.addView(header);
        } else {
            setContentView(scroll);
            Button back = action(getString(R.string.back), this::finish);
            back.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_back, 0, 0, 0);
            back.setCompoundDrawablePadding(dp(4));
            page.addView(back);
            TextView title = Silk.label(this, title(screen), 30, Silk.INK, true);
            title.setAccessibilityHeading(true);
            title.setPadding(0, dp(6), 0, dp(20));
            page.addView(title);
            Silk.enter(page);
        }
        newCard();
        switch (screen) {
            case HOME:
                search();
                category("Activities");
                link(Screen.NOTIFICATIONS, R.drawable.silk_bell);
                link(Screen.REPLIES, R.drawable.ic_reply);
                link(Screen.ACTIVITIES, R.drawable.ic_activity);
                link(Screen.PRIVACY, R.drawable.silk_shield);
                link(Screen.CONTROLS, R.drawable.ic_controls);
                category("System");
                link(Screen.PROFILES, R.drawable.silk_transfer);
                link(Screen.RELIABILITY, R.drawable.silk_health);
                link(Screen.DIAGNOSTICS, R.drawable.silk_health);
                menu("About Andronymic", "", R.drawable.silk_info,
                        () -> startActivity(new Intent(this, AboutActivity.class)));
                category("Design and tools");
                link(Screen.SIZING, R.drawable.ic_size);
                link(Screen.APPEARANCE, R.drawable.silk_motion);
                link(Screen.STUDIO, R.drawable.ic_activity);
                menu(LivePanel.HOME, "Rules, sessions and quick controls", R.drawable.silk_transfer,
                        () -> LivePanel.open(this, LivePanel.HOME));
                if (Advanced.BUILD) menu("Advanced", "Shizuku and optional permissions", R.drawable.silk_gear,
                        () -> locate(Screen.PRIVACY, getString(R.string.optional_section)));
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
            case RELIABILITY: reliability(); break;
            case DIAGNOSTICS: diagnostics(); break;
            case APPEARANCE: appearance(); break;
            case PROFILES:
                profiles = new ProfileManager(this, card, prefs);
                profiles.show();
                break;
        }
        String find = getIntent().getStringExtra("find");
        if (find != null) page.post(() -> reveal(scroll, find));
    }

    /** A search box on the home page that finds any setting by its name or its page's name. */
    private void search() {
        android.widget.EditText box = new android.widget.EditText(this);
        box.setId(R.id.settings_search);
        box.setSingleLine();
        box.setHint(R.string.search_settings);
        box.setTextColor(INK);
        box.setHintTextColor(MUTED);
        box.setMinHeight(dp(48));
        box.setBackground(Silk.shape(this, 0xffebe9e7, 30));
        box.setCompoundDrawablesRelative(Silk.icon(this, R.drawable.silk_search, MUTED, 22), null, null, null);
        box.setPaddingRelative(dp(14), dp(5), dp(14), dp(5));
        box.setTextSize(17);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.setCompoundDrawablePadding(dp(10));
        page.addView(box, page.indexOfChild(card));
        LinearLayout results = column();
        results.setBackgroundResource(R.drawable.card);
        results.setPadding(dp(18), dp(10), dp(18), dp(14));
        results.setVisibility(View.GONE);
        page.addView(results, page.indexOfChild(card));
        int first = page.indexOfChild(card);
        box.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable text) {
                String query = text.toString().trim().toLowerCase(java.util.Locale.getDefault());
                boolean searching = !query.isEmpty();
                results.setVisibility(searching ? View.VISIBLE : View.GONE);
                for (int i = first; i < page.getChildCount(); i++) page.getChildAt(i).setVisibility(searching ? View.GONE : View.VISIBLE);
                results.removeAllViews();
                if (!searching) return;
                java.util.Set<String> shown = new java.util.HashSet<>();
                java.util.List<Object[]> entries = new java.util.ArrayList<>(java.util.Arrays.asList(SettingsIndex.ENTRIES));
                entries.addAll(java.util.Arrays.asList(AdvancedIndex.ENTRIES));
                for (Object[] entry : entries) {
                    String label = getString((Integer) entry[0]);
                    Screen screen = Screen.valueOf((String) entry[1]);
                    String where = title(screen);
                    if (label.contains("%") || !shown.add(label + '\n' + where)) continue;
                    String lower = label.toLowerCase(java.util.Locale.getDefault());
                    if (!lower.contains(query) && !where.toLowerCase(java.util.Locale.getDefault()).contains(query)) continue;
                    Button row = action(getString(R.string.search_result, label, where), () -> startActivity(
                            new Intent(SettingsActivity.this, SettingsActivity.class)
                                    .putExtra("screen", screen.name()).putExtra("find", label)));
                    results.addView(row);

                }
                extraResults(results, query, shown);
                if (results.getChildCount() == 0) {
                    TextView empty = text(getString(R.string.search_none), 15, MUTED, false);
                    results.addView(empty);
                    Silk.enter(empty);
                }
            }
        });
    }

    private void locate(Screen screen, String label) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra("screen", screen.name()).putExtra("find", label));
    }

    private void extraResults(LinearLayout results, String query, java.util.Set<String> shown) {
        java.util.function.BiConsumer<String, Runnable> add = (name, run) -> {
            if (name.toLowerCase(java.util.Locale.getDefault()).contains(query) && shown.add(name))
                results.addView(action(name, run));
        };
        for (Screen screen : Screen.values()) if (screen != Screen.HOME)
            add.accept(title(screen), () -> Silk.open(this, screen.name()));
        for (String panel : new String[]{LivePanel.HOME, LivePanel.CENTER, LivePanel.TOOLS, LivePanel.MEDIA,
                LivePanel.BATTERY, LivePanel.RULES, LivePanel.STYLE, LivePanel.AUTO})
            add.accept(panel, () -> LivePanel.open(this, panel));
        add.accept("Design · Width, height, offset and material", () -> Silk.open(this, "DESIGN"));
        add.accept("Lock screen preview", this::lockPreview);
        add.accept("About Andronymic", () -> startActivity(new Intent(this, AboutActivity.class)));
        if (Advanced.BUILD) add.accept("Advanced · Shizuku and optional permissions",
                () -> locate(Screen.PRIVACY, getString(R.string.optional_section)));
        for (String kind : getResources().getStringArray(R.array.kinds))
            add.accept(kind + " · Live activities", () -> locate(Screen.ACTIVITIES, kind));
        for (int id : new int[]{R.string.notification_mode, R.string.motion_style, R.string.media_width,
                R.string.activity_width, R.string.activity_height, R.string.charging_width, R.string.charging_height,
                R.string.vertical, R.string.horizontal, R.string.idle_width, R.string.expanded_player, R.string.expanded_width}) {
            Screen owner = id == R.string.notification_mode ? Screen.NOTIFICATIONS : id == R.string.motion_style
                    ? Screen.APPEARANCE : id == R.string.media_width || id == R.string.expanded_player ? Screen.PLAYER
                    : id == R.string.vertical || id == R.string.horizontal || id == R.string.idle_width ? Screen.PILL : Screen.CARDS;
            String name = getString(id);
            if (!shown.contains(name + '\n' + title(owner)))
                add.accept(name + " · " + title(owner), () -> locate(owner, name));
        }
    }

    private void lockPreview() {
        SilkPreview.lockScreen(this, prefs.getInt(SilkRibbon.MATERIAL, 0));
    }

    /** Scrolls to the setting a search opened, and marks it briefly. */
    private void reveal(ScrollView scroll, String label) {
        View match = find(page, label);
        if (match == null) return;
        // A search may point into a manual group that is currently disabled.
        // Reveal the controlling switch without changing the user's preferences.
        for (View node = match; node != page; node = (View) node.getParent()) {
            if (node.getVisibility() != View.GONE) continue;
            android.view.ViewGroup group = (android.view.ViewGroup) node.getParent();
            for (int i = group.indexOfChild(node) - 1; i >= 0; i--) {
                if (group.getChildAt(i) instanceof Switch) {
                    match = group.getChildAt(i);
                    break;
                }
            }
        }
        View highlighted = match;
        int top = 0;
        for (View v = match; v != null && v != page; v = (View) v.getParent()) top += v.getTop();
        int y = Math.max(0, top - dp(96));
        if (Silk.motion(this)) scroll.smoothScrollTo(0, y);
        else scroll.scrollTo(0, y);
        android.graphics.drawable.Drawable before = match.getBackground();
        match.setBackgroundColor(Silk.BLUSH);
        match.postDelayed(() -> highlighted.setBackground(before), 1600);
        match.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
    }

    private static View find(View view, String label) {
        if (view instanceof TextView && ((TextView) view).getText().toString().startsWith(label)) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void link(Screen target, int icon) {
        String detail = getResources().getStringArray(R.array.screen_details)[target.ordinal()];
        menu(title(target), home && (target == Screen.PROFILES || target == Screen.DIAGNOSTICS) ? "" : detail,
                icon, () -> Silk.open(this, target.name()));
    }

    private void category(String name) {
        if (card.getChildCount() != 0) newCard();
        TextView section = Silk.label(this, name.toUpperCase(java.util.Locale.ROOT), 13, Silk.LINK, true);
        section.setLetterSpacing(.14f);
        section.setAccessibilityHeading(true);
        section.setPadding(0, dp(21), 0, dp(7));
        card.addView(section);
    }

    private void menu(String name, String detail, int icon, Runnable open) {
        if (card.getChildCount() > (home ? 1 : 0)) {
            View rule = new View(this);
            rule.setBackgroundColor(Silk.RULE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
            lp.setMarginStart(0);
            card.addView(rule, lp);
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(4), dp(7), 0, dp(7));
        row.setMinimumHeight(dp(detail.isEmpty() ? 49 : 58));
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);
        row.setFocusable(true);
        row.setContentDescription(detail.isEmpty() ? name : name + ", " + detail);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(v, info);
                info.setClassName(Button.class.getName());
            }
        });
        row.setOnClickListener(v -> open.run());
        Silk.press(row);
        ImageView mark = new ImageView(this);
        mark.setImageResource(icon);
        mark.setColorFilter(INK);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout labels = column();
        labels.setPaddingRelative(dp(16), 0, dp(8), 0);
        labels.addView(Silk.label(this, name, 17, INK, true));
        if (!detail.isEmpty()) labels.addView(Silk.label(this, detail, 13, MUTED, false));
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
        mode.setOnClickListener(v -> Silk.sheet(this)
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
        scheduleState = text("", 15, ACCENT, true);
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
        section(getString(R.string.lock_motifs));
        toggle(getString(R.string.lock_padlock), dev.island.ui.IslandRenderer.LOCK_PADLOCK, true);
        note(getString(R.string.lock_padlock_help));
        toggle(getString(R.string.unlock_motif), dev.island.ui.IslandRenderer.UNLOCK_MOTIF, true);
        choice(R.string.unlock_length, dev.island.ui.IslandRenderer.UNLOCK_LENGTH, R.array.unlock_lengths, 1, 0);
        note(getString(R.string.unlock_motif_help));
        lockDimensions();
        card.addView(action(getString(R.string.catalogue), this::catalogue));
        Advanced.settings(this);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        Advanced.permissionResult(this);
        recreate();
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
        slider(getString(R.string.card_corners), "shape_r", -18, 12, 0, true);
        note(getString(R.string.pill_hint));
        section(getString(R.string.position));
        choice(R.string.camera_alignment, IslandConfig.CAMERA, R.array.camera_modes, IslandFit.CAMERA_AUTO, 0);
        note(getString(R.string.camera_alignment_help));
        card.addView(action(getString(R.string.align_compact), () -> Samples.start(this, Samples.Kind.COMPACT)));
        card.addView(action(getString(R.string.align_expanded), () -> Samples.start(this, Samples.Kind.EXPANDED)));
        card.addView(action(getString(R.string.stop_preview), Samples::stop));
        IslandFit fit = IslandConfig.fit(this);
        float side = IslandFit.horizontalLimit((float) Math.floor(Math.min(Compat.maximumBounds(
                getSystemService(android.view.WindowManager.class)).width(), Compat.maximumBounds(
                getSystemService(android.view.WindowManager.class)).height()) / getResources().getDisplayMetrics().density));
        positionControl(getString(R.string.vertical), "shape_y", -16, 32,
                (float) Math.floor(fit.minimumShift() * 10f) / 10f, IslandFit.MAX_DOWN, true);
        positionControl(getString(R.string.horizontal), "shape_x", -48, 48, -side, side, false);
        note(getString(R.string.position_hint));
        card.addView(action(getString(R.string.reset_position), () -> {
            prefs.edit().remove("shape_x").remove("shape_x_percent").remove("shape_x" + IslandConfig.FINE)
                    .remove("shape_y").remove("shape_y_percent").remove("shape_y" + IslandConfig.FINE)
                    .remove(IslandConfig.CAMERA).apply();
            Toast.makeText(this, R.string.position_reset, Toast.LENGTH_SHORT).show();
            recreate();
        }));
    }

    private void lockDimensions() {
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        boolean classic = !prefs.getBoolean(IslandConfig.CUSTOM_CARDS, false);
        float width = classic ? widths.compact.auto : IslandConfig.width(prefs, widths.compact);
        note(getString(R.string.lock_size_help));
        Runnable refreshWidth = fineControl(getString(R.string.lock_width), IslandConfig.LOCK_WIDTH,
                0, 0, Math.max(64, widths.idle.min), widths.compact.max, false, width);
        Runnable refreshHeight = fineControl(getString(R.string.lock_height), IslandConfig.LOCK_HEIGHT,
                0, 0, 22, 64, true, IslandConfig.fit(this, classic).height);
        card.addView(action(getString(R.string.preview_locked), () -> Samples.start(this, Samples.Kind.LOCKED)));
        card.addView(action(getString(R.string.preview_unlocked), () -> Samples.start(this, Samples.Kind.UNLOCK)));
        card.addView(action(getString(R.string.stop_preview), Samples::stop));
        card.addView(action(getString(R.string.reset_lock_size), () -> {
            prefs.edit().remove(IslandConfig.LOCK_WIDTH + IslandConfig.FINE)
                    .remove(IslandConfig.LOCK_HEIGHT + IslandConfig.FINE).apply();
            refreshWidth.run();
            refreshHeight.run();
        }));
    }

    /**
     * A position offset from Auto with 0.1 dp steps, buttons and typed input. The range comes
     * from this display, so the pill can reach the top edge whatever Auto picked. Offsets saved
     * by the earlier percentage slider are shown unchanged until the user moves them.
     */
    private void positionControl(String name, String key, int legacyMin, int legacyMax,
                                 float min, float max, boolean vertical) {
        fineControl(name, key, legacyMin, legacyMax, min, max, vertical, Float.NaN);
    }

    private Runnable fineControl(String name, String key, int legacyMin, int legacyMax,
                                 float min, float max, boolean vertical, float autoSize) {
        return fineControl(name, key, legacyMin, legacyMax, min, max, vertical, autoSize, card, null);
    }

    private Runnable fineControl(String name, String key, int legacyMin, int legacyMax,
                                 float min, float max, boolean vertical, float autoSize,
                                 LinearLayout group, IslandWidths.Range width) {
        boolean dimension = !Float.isNaN(autoSize);
        boolean activity = width != null || key.equals(IslandConfig.COMPACT_HEIGHT)
                || key.equals(IslandConfig.BANNER_HEIGHT);
        String fine = key + IslandConfig.FINE;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);
        String label = width != null ? (group == card ? getString(R.string.media_width)
                : getString(R.string.activity_axis_width)) : activity ? getString(R.string.height) : name;
        row.addView(text(label, 16, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        Button value = new Button(this, null, 0, R.style.AccessButton);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setTextSize(14);
        value.setTextColor(ACCENT);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        group.addView(row);
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription(name);
        int steps = Math.round((max - min) * 10f);
        seek.setMax(steps);
        seek.setKeyProgressIncrement(1);
        float[] current = new float[1];
        Runnable refresh = () -> {
            boolean automatic = !prefs.contains(fine) && !prefs.contains(key) && !prefs.contains(key + "_percent");
            if (width != null && prefs.getInt(fine, -1) == 0) automatic = true;
            current[0] = width != null ? IslandConfig.activityWidth(prefs, width)
                    : activity ? IslandConfig.activityHeight(prefs, key, autoSize)
                    : dimension ? IslandConfig.lockDimension(prefs, key, autoSize, min, max)
                    : Math.max(min, Math.min(max, IslandConfig.position(prefs, key, legacyMin, legacyMax)));
            seek.setProgress(Math.round((current[0] - min) * 10f));
            String shown = automatic ? getString(R.string.width_auto_action)
                    : getString(R.string.offset_dp, String.format(java.util.Locale.getDefault(), dimension ? "%.1f" : "%+.1f", current[0]));
            value.setText(shown);
            value.setContentDescription(getString(R.string.offset_edit, width != null && group == card ? label : name, shown));
            Compat.stateDescription(seek, shown);
        };
        java.util.function.Consumer<Float> store = dp -> {
            int tenths = Math.round(Math.max(min, Math.min(max, dp)) * 10f);
            SharedPreferences.Editor edit = prefs.edit();
            if (width == null) edit.remove(key).remove(key + "_percent");
            edit.putInt(fine, tenths).apply();
            refresh.run();
        };
        refresh.run();
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean user) {
                if (user) store.accept(min + p / 10f);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { Silk.slide(value, true); }
            @Override public void onStopTrackingTouch(SeekBar bar) { Silk.slide(value, false); }
        });
        group.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout nudges = new LinearLayout(this);
        int[] labels = vertical
                ? new int[] {R.string.nudge_up_more, R.string.nudge_up, R.string.nudge_down, R.string.nudge_down_more}
                : new int[] {R.string.nudge_left_more, R.string.nudge_left, R.string.nudge_right, R.string.nudge_right_more};
        float[] deltas = {-1f, -.1f, .1f, 1f};
        for (int i = 0; i < 4; i++) {
            float delta = deltas[i];
            String step = dimension ? String.format(java.util.Locale.getDefault(), "%+.1f", delta)
                    : getString(labels[i]);
            Button nudge = action(step, () -> store.accept(current[0] + delta));
            nudge.setGravity(Gravity.CENTER);
            nudge.setContentDescription(step + ", " + name);
            nudges.addView(nudge, new LinearLayout.LayoutParams(0, -2, 1));
        }
        group.addView(nudges);
        Runnable resetSize = () -> {
            SharedPreferences.Editor edit = prefs.edit();
            if (width != null && (prefs.contains(key) || prefs.contains(width.percentKey))) {
                edit.putInt(fine, 0);
            } else {
                edit.remove(key).remove(key + "_percent").remove(fine);
            }
            edit.apply();
            refresh.run();
        };
        if (activity) {
            Button reset = action(getString(R.string.reset_activity_axis, label), resetSize);
            reset.setContentDescription(getString(R.string.reset_activity_axis, name));
            group.addView(reset);
        }
        value.setOnClickListener(v -> {
            android.widget.EditText input = new android.widget.EditText(this);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            input.setText(String.format(java.util.Locale.ROOT, "%.1f", current[0]));
            input.setSelectAllOnFocus(true);
            Silk.sheet(this).setTitle(name)
                    .setMessage(getString(dimension ? R.string.lock_range : R.string.offset_range, String.format(java.util.Locale.getDefault(), "%.1f", min),
                            String.format(java.util.Locale.getDefault(), "%.1f", max)))
                    .setView(input)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        try {
                            store.accept(Float.parseFloat(input.getText().toString().trim().replace(',', '.')));
                        } catch (NumberFormatException ignored) {
                            Toast.makeText(this, R.string.offset_invalid, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNeutralButton(R.string.width_auto_action, (d, w) -> resetSize.run())
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        return refresh;
    }

    private void playerOptions() {
        preview = action("", this::togglePreview);
        card.addView(preview);
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        activityWidth(card, R.string.media_width, widths.music);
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
        choice(R.string.player_design, "look_player", R.array.player_designs, 0, 0);
        choice(R.string.wave_design, "look_wave", R.array.wave_designs, 0, 0);
        toggle(getString(R.string.vinyl), "look_vinyl", false);
        note(getString(R.string.vinyl_help));
        lyricsOptions();
    }

    /** Local lyrics: one folder the user picks, read through Android's picker with no storage permission. */
    private void lyricsOptions() {
        Switch lyrics = toggle(getString(R.string.lyrics), dev.island.events.LyricsStore.ENABLED, false);
        lyrics.setOnCheckedChangeListener((button, on) -> {
            if (on && prefs.getString(dev.island.events.LyricsStore.FOLDER, null) == null) {
                button.setChecked(false);
                chooseLyricsFolder();
                return;
            }
            prefs.edit().putBoolean(dev.island.events.LyricsStore.ENABLED, on).apply();
            if (!on) dev.island.events.LyricsStore.forget();
        });
        String folder = prefs.getString(dev.island.events.LyricsStore.FOLDER, null);
        note(folder == null ? getString(R.string.lyrics_help)
                : getString(R.string.lyrics_folder_now, android.net.Uri.decode(android.net.Uri.parse(folder).getLastPathSegment())));
        card.addView(action(getString(R.string.lyrics_choose), this::chooseLyricsFolder));
        if (folder != null) card.addView(action(getString(R.string.lyrics_stop), this::stopLyrics));
        Advanced.lyricsSettings(this);
    }

    private void chooseLyricsFolder() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(pick, LYRICS_FOLDER); }
        catch (RuntimeException unavailable) { Toast.makeText(this, R.string.lyrics_unavailable, Toast.LENGTH_LONG).show(); }
    }

    private void stopLyrics() {
        String folder = prefs.getString(dev.island.events.LyricsStore.FOLDER, null);
        if (folder != null) {
            try {
                getContentResolver().releasePersistableUriPermission(android.net.Uri.parse(folder),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (RuntimeException alreadyGone) {
                // The folder was removed or its access revoked already.
            }
        }
        prefs.edit().remove(dev.island.events.LyricsStore.FOLDER).putBoolean(dev.island.events.LyricsStore.ENABLED, false).apply();
        dev.island.events.LyricsStore.forget();
        recreate();
    }

    private void cardOptions() {
        LinearLayout manualCards = column();
        toggle(getString(R.string.custom_cards), IslandConfig.CUSTOM_CARDS, false, manualCards);
        note(getString(R.string.custom_hint));
        card.addView(manualCards);
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        widthSlider(manualCards, getString(R.string.expanded_width), widths.expanded);
        float autoHeight = IslandConfig.fit(this).height;
        manualCards.addView(text(getString(R.string.activity_width), 18, INK, true));
        previewRow(manualCards, action(getString(R.string.preview_messages), () -> Samples.start(this, Samples.Kind.COMPACT)),
                action(getString(R.string.preview_call_size), () -> Samples.start(this, Samples.Kind.CALL)));
        previewRow(manualCards, action(getString(R.string.preview_music), () -> Samples.start(this, Samples.Kind.MUSIC)),
                action(getString(R.string.stop_preview), Samples::stop));
        activityWidth(manualCards, R.string.activity_width, widths.compact);
        activityHeight(manualCards, R.string.activity_height, IslandConfig.COMPACT_HEIGHT, autoHeight);
        manualCards.addView(text(getString(R.string.charging_width), 18, INK, true));
        previewRow(manualCards, action(getString(R.string.preview_charging), () -> Samples.start(this, Samples.Kind.CHARGING)),
                action(getString(R.string.preview_headphones), () -> Samples.start(this, Samples.Kind.HEADPHONES)));
        manualCards.addView(action(getString(R.string.stop_preview), Samples::stop));
        activityWidth(manualCards, R.string.charging_width, widths.banner);
        activityHeight(manualCards, R.string.charging_height, IslandConfig.BANNER_HEIGHT, autoHeight);
    }

    private void previewRow(LinearLayout group, Button first, Button second) {
        LinearLayout row = new LinearLayout(this);
        row.addView(first, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(second, new LinearLayout.LayoutParams(0, -2, 1));
        group.addView(row);
    }

    private void activityWidth(LinearLayout group, int title, IslandWidths.Range width) {
        fineControl(getString(R.string.width_description, getString(title)), width.key, 0, 0,
                width.fineMin, width.max, false, width.auto, group, width);
    }

    private void activityHeight(LinearLayout group, int title, String key, float auto) {
        fineControl(getString(title), key, 0, 0, IslandConfig.MIN_ACTIVITY_HEIGHT,
                IslandConfig.MAX_ACTIVITY_HEIGHT, true, auto, group, null);
    }

    private void activities() {
        stopwatchControls();
        toggle(getString(R.string.idle_tools), Tools.IDLE, false);
        note(getString(R.string.idle_tools_help));
        divider();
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
            toggle(names[i], "show_" + ActivityRules.KINDS[i], ActivityRules.defaultOn(ActivityRules.KINDS[i]));
        }
        note(getString(R.string.rule_footnote));
        section(getString(R.string.system_events));
        toggle(getString(R.string.charging), "show_charging", true);
        toggle(getString(R.string.charge_estimate), "charge_estimate", true);
        note(getString(R.string.charge_hint));
        toggle(getString(R.string.ringer_changes), "show_ringer", true);
        toggle(getString(R.string.headphones), "show_headphones", true);
        toggle(getString(R.string.event_dnd), dev.island.events.SystemEvents.DND, true);
        toggle(getString(R.string.event_setting_battery_low), dev.island.events.SystemEvents.BATTERY_LOW, true);
        toggle(getString(R.string.event_battery_full), dev.island.events.SystemEvents.BATTERY_FULL, true);
        toggle(getString(R.string.event_unplugged), dev.island.events.SystemEvents.UNPLUGGED, true);
        toggle(getString(R.string.event_setting_saver), dev.island.events.SystemEvents.SAVER, true);
        toggle(getString(R.string.event_flashlight), dev.island.events.SystemEvents.FLASHLIGHT, true);
        toggle(getString(R.string.event_airplane), dev.island.events.SystemEvents.AIRPLANE, true);
        toggle(getString(R.string.event_nfc), dev.island.events.SystemEvents.NFC, false);
        toggle(getString(R.string.event_setting_call_ended), dev.island.events.SystemEvents.CALL_ENDED, true);
        toggle(getString(R.string.event_setting_recording), dev.island.events.SystemEvents.RECORDING_STOPPED, true);
        toggle(getString(R.string.event_installs), dev.island.events.SystemEvents.INSTALLS, false);
        note(getString(R.string.event_installs_help));
        toggle(getString(R.string.event_displays), dev.island.events.SystemEvents.DISPLAYS, false);
        note(getString(R.string.event_displays_help));
        note(getString(R.string.system_events_help));
        section(getString(R.string.payments_section));
        toggle(getString(R.string.payments_motif), dev.island.events.Redaction.PAYMENTS, true);
        toggle(getString(R.string.payment_amounts), dev.island.events.Redaction.AMOUNTS, false);
        toggle(getString(R.string.hide_codes), dev.island.events.Redaction.CODES, true);
        note(getString(R.string.payments_help));
    }

    /** Start, pause and reset the island's stopwatch from settings. */
    private void stopwatchControls() {
        section(getString(R.string.built_in_tools));
        boolean active = Tools.stopwatchActive(this);
        boolean running = Tools.stopwatchRunning(this);
        card.addView(action(getString(running ? R.string.pause_stopwatch
                : active ? R.string.resume_stopwatch : R.string.start_stopwatch), () -> {
            Tools.toggleStopwatch(this);
            recreate();
        }));
        if (active) card.addView(action(getString(R.string.reset_stopwatch), () -> {
            Tools.resetStopwatch(this);
            recreate();
        }));
        note(getString(R.string.stopwatch_help));
        countdownControls();
    }

    /** Start a countdown from a short list of lengths, or pause and cancel the one running. */
    private void countdownControls() {
        boolean active = Tools.countdownActive(this);
        boolean running = Tools.countdownRunning(this);
        int[] minutes = Tools.COUNTDOWN_MINUTES;
        String[] labels = new String[minutes.length];
        for (int i = 0; i < minutes.length; i++) {
            labels[i] = getResources().getQuantityString(R.plurals.countdown_minutes, minutes[i], minutes[i]);
        }
        card.addView(action(getString(R.string.start_countdown), () -> Silk.sheet(this)
                .setTitle(R.string.start_countdown)
                .setItems(labels, (dialog, i) -> {
                    Tools.startCountdown(this, minutes[i] * 60_000L);
                    recreate();
                }).setNegativeButton(android.R.string.cancel, null).show()));
        if (active) {
            card.addView(action(getString(running ? R.string.pause_countdown : R.string.resume_countdown), () -> {
                Tools.toggleCountdown(this);
                recreate();
            }));
            card.addView(action(getString(R.string.countdown_cancel), () -> {
                Tools.cancelCountdown(this);
                recreate();
            }));
        }
        for (Countdowns.Entry entry : Tools.timers(this)) {
            String title = getString(R.string.timer_entry, entry.id, Stopwatch.format(entry.timer.span()));
            card.addView(action(title, () -> {
                int toggle = entry.timer.running() ? R.string.pause : R.string.resume;
                String[] choices = {getString(toggle), getString(R.string.countdown_restart),
                        getString(R.string.countdown_cancel)};
                Silk.sheet(this).setTitle(title).setItems(choices, (dialog, which) -> {
                    if (which == 0) Tools.toggleCountdown(this, entry.id);
                    else if (which == 1) Tools.restartCountdown(this, entry.id);
                    else Tools.cancelCountdown(this, entry.id);
                    recreate();
                }).setNegativeButton(android.R.string.cancel, null).show();
            }));
        }
        android.content.Intent timers = new android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS);
        if (timers.resolveActivity(getPackageManager()) != null) {
            card.addView(action(getString(R.string.open_clock_timers), () -> {
                try {
                    startActivity(timers);
                } catch (RuntimeException unavailable) {
                    Toast.makeText(this, R.string.open_clock_timers_failed, Toast.LENGTH_SHORT).show();
                }
            }));
        }
        note(getString(R.string.countdown_help));
        if (active) note(getString(R.string.countdown_count, Tools.timers(this).size()));
        toggle(getString(R.string.timer_vibrate), TimerAlarm.VIBRATE, true);
        toggle(getString(R.string.timer_sound), TimerAlarm.SOUND, false);
        toggle(getString(R.string.timer_notify), TimerAlarm.NOTIFY, true);
        note(getString(TimerAlarm.exact(this) ? R.string.timer_exact_on : R.string.timer_exact_off));
        Advanced.timerSettings(this);
    }

    private void appearance() {
        choice(R.string.presets, IslandConfig.PRESET, R.array.preset_names, 0, -1);
        note(getString(R.string.preset_help));
        link(Screen.STUDIO, R.drawable.ic_activity);
        section(getString(R.string.motion));
        motionStyle();
        note(getString(R.string.motion_style_help));
        choice(R.string.speed, MotionStyle.SPEED, R.array.speed_names, 1, 0);
        choice(R.string.bounce, MotionStyle.BOUNCE, R.array.bounce_names, 2, 0);
        toggle(getString(R.string.reduce_motion), MotionStyle.REDUCE, false);
        note(getString(R.string.reduce_motion_help));
        section(getString(R.string.effects));
        choice(R.string.material, dev.island.ui.Material.KEY, R.array.materials, dev.island.ui.Material.OLED, 0);
        note(getString(R.string.material_help));
        toggle(getString(R.string.glow), "look_glow", false);
        toggle(getString(R.string.shadow), "look_shadow", false);
        toggle(getString(R.string.music_tint), "look_tint", true);
        choice(R.string.rounding, "look_corners", R.array.corners, 2, 0);
    }

    /** A preset that writes speed, bounce and reduce motion together. */
    private void motionStyle() {
        String[] labels = getResources().getStringArray(R.array.motion_styles);
        int current = MotionStyle.of(prefs.getInt(MotionStyle.SPEED, 1), prefs.getInt(MotionStyle.BOUNCE, 2),
                prefs.getBoolean(MotionStyle.REDUCE, false));
        Button button = action(getString(R.string.choice_label, getString(R.string.motion_style), labels[current]), () -> {});
        String[] presets = java.util.Arrays.copyOf(labels, MotionStyle.CUSTOM);
        button.setOnClickListener(v -> Silk.sheet(this).setTitle(R.string.motion_style)
                .setSingleChoiceItems(presets, current < MotionStyle.CUSTOM ? current : -1, (dialog, style) -> {
                    prefs.edit().putInt(MotionStyle.SPEED, MotionStyle.speed(style))
                            .putInt(MotionStyle.BOUNCE, MotionStyle.bounce(style))
                            .putBoolean(MotionStyle.REDUCE, MotionStyle.reduce(style)).apply();
                    dialog.dismiss();
                    recreate();
                }).setNegativeButton(android.R.string.cancel, null).show());
        card.addView(button);
    }

    private void choice(int label, String key, int options, int fallback, int offset) {
        Button button = action("", () -> {});
        String[] labels = getResources().getStringArray(options);
        Runnable update = () -> button.setText(getString(R.string.choice_label, getString(label),
                labels[Math.max(0, Math.min(labels.length - 1, prefs.getInt(key, fallback) - offset))]));
        button.setOnClickListener(v -> Silk.sheet(this).setTitle(label)
                .setSingleChoiceItems(labels, prefs.getInt(key, fallback) - offset, (dialog, i) -> {
                    prefs.edit().putInt(key, i + offset).apply();
                    update.run();
                    dialog.dismiss();
                    // Changing camera mode changes the legal upward range on tall notches.
                    if (IslandConfig.CAMERA.equals(key)) recreate();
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
        card.addView(action("Lock screen preview", this::lockPreview));
        previewState = text("", 18, INK, true);
        previewState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(previewState);
        note(getString(R.string.studio_hint));
        String[] names = getResources().getStringArray(R.array.preview_names);
        sampleChoice = action(getString(R.string.preview_none), () -> Silk.sheet(this)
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
        card.addView(action(getString(R.string.catalogue), this::catalogue));
        section(getString(R.string.studio_fit));
        link(Screen.PILL, R.drawable.ic_size);
        link(Screen.CARDS, R.drawable.ic_messages);
        link(Screen.PLAYER, R.drawable.ic_music);
        link(Screen.APPEARANCE, R.drawable.ic_controls);
        link(Screen.NOTIFICATIONS, R.drawable.ic_messages);
    }

    private void catalogue() {
        String[] labels = getResources().getStringArray(R.array.preview_names);
        String[] groups = getResources().getStringArray(R.array.studio_groups);
        Samples.Kind[][] pages = {
                {Samples.Kind.LOCKED, Samples.Kind.UNLOCK, Samples.Kind.FACE_UNLOCK, Samples.Kind.FINGERPRINT_UNLOCK},
                {Samples.Kind.MUSIC, Samples.Kind.VINYL, Samples.Kind.MINIMAL, Samples.Kind.LYRICS, Samples.Kind.PODCAST, Samples.Kind.BOOK},
                {Samples.Kind.OPEN, Samples.Kind.READY, Samples.Kind.PROCESSING, Samples.Kind.PAID, Samples.Kind.PAYMENT, Samples.Kind.REFUND, Samples.Kind.PAYMENT_PENDING, Samples.Kind.PAYMENT_FAILED, Samples.Kind.CANCELLED, Samples.Kind.ACTION, Samples.Kind.TAP, Samples.Kind.PASS, Samples.Kind.KEY},
                {Samples.Kind.COMPACT, Samples.Kind.EXPANDED, Samples.Kind.CALL, Samples.Kind.MISSED, Samples.Kind.CALL_ENDED},
                {Samples.Kind.SILENT, Samples.Kind.RINGER, Samples.Kind.RING, Samples.Kind.DND, Samples.Kind.CHARGING, Samples.Kind.LOW_BATTERY, Samples.Kind.FULL, Samples.Kind.FLASHLIGHT},
                {Samples.Kind.WIFI, Samples.Kind.AIRPLANE, Samples.Kind.HOTSPOT, Samples.Kind.NFC, Samples.Kind.HEADPHONES, Samples.Kind.BATTERY, Samples.Kind.RECORDING, Samples.Kind.CAPTURE_END},
                {Samples.Kind.NAVIGATION, Samples.Kind.DELIVERY, Samples.Kind.DOWNLOAD, Samples.Kind.TRANSFER, Samples.Kind.CALENDAR, Samples.Kind.SCORE, Samples.Kind.FLIGHT, Samples.Kind.TRAIN, Samples.Kind.WEATHER},
                {Samples.Kind.TIMER, Samples.Kind.TIMER_DONE, Samples.Kind.TWO, Samples.Kind.STACK},
        };
        Silk.sheet(this).setTitle(R.string.catalogue).setItems(groups, (menu, page) -> {
            Samples.Kind[] entries = pages[page];
            String[] names = new String[entries.length];
            for (int i = 0; i < names.length; i++) names[i] = labels[entries[i].ordinal()];
            Silk.sheet(this).setTitle(groups[page])
                    .setItems(names, (dialog, index) -> Samples.start(this, entries[index]))
                    .setNegativeButton(R.string.catalogue, (dialog, which) -> catalogue()).show();
        }).show();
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

    private BackgroundReliability reliability;

    private void reliability() {
        reliability = new BackgroundReliability(this);
    }

    private void diagnostics() {
        overlayState = text("", 16, INK, true);
        listenerState = text("", 16, INK, true);
        mediaState = text("", 16, INK, true);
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
        view.setTextColor(connected ? ACCENT : INK);
    }

    @Override protected void onResume() {
        super.onResume();
        if (reliability != null) reliability.refresh();
        if (design != null) design.resume();
        if (Advanced.BUILD && prefs.getBoolean("timer_exact", false)) Tools.rescheduleTimers(this);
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

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (design != null) design.save(out);
    }

    @Override protected void onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(privacyChange);
        IslandHub.observePreview(updatePreview, false);
        page.removeCallbacks(updateStatus);
        super.onPause();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (Advanced.activityResult(this, request, result, data)) return;
        if (request == LYRICS_FOLDER) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                try {
                    getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    prefs.edit().putString(dev.island.events.LyricsStore.FOLDER, data.getData().toString())
                            .putBoolean(dev.island.events.LyricsStore.ENABLED, true).apply();
                    dev.island.events.LyricsStore.forget();
                    recreate();
                } catch (RuntimeException refused) {
                    Toast.makeText(this, R.string.lyrics_unavailable, Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        if (profiles != null && result == RESULT_OK && data != null && data.getData() != null) {
            profiles.transfer(request, data.getData());
        }
    }

    private void togglePreview() {
        if (IslandHub.previewing()) Samples.stop();
        else Samples.startMusic(this);
        updateSample();
    }

    Switch toggle(String title, String key, boolean def) {
        return toggle(title, key, def, null);
    }

    private Switch toggle(String title, String key, boolean def, View details) {
        Switch v = new Switch(this);
        Silk.toggle(v, false);
        v.setText(title);
        v.setTextColor(INK);
        v.setSwitchPadding(dp(12));
        v.setTextSize(16);
        v.setMinHeight(dp(52));
        v.setChecked(prefs.getBoolean(key, def));
        if (details != null) details.setVisibility(v.isChecked() ? View.VISIBLE : View.GONE);
        v.setOnCheckedChangeListener((button, on) -> {
            if (details != null) Silk.disclose(details, on);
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
        row.addView(text(name, 16, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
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
            @Override public void onStartTrackingTouch(SeekBar bar) { Silk.slide(value, true); }
            @Override public void onStopTrackingTouch(SeekBar bar) { Silk.slide(value, false); }
        });
        group.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void slider(String name, String key, int min, int max, int def, boolean shape) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);
        row.addView(text(name, 16, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text("", 15, ACCENT, true);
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
            @Override public void onStartTrackingTouch(SeekBar bar) { Silk.slide(value, true); }
            @Override public void onStopTrackingTouch(SeekBar bar) { Silk.slide(value, false); }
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

    TextView text(String label, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(2), 1f);
        if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    void section(String title) {
        TextView heading = Silk.label(this, title, 18, ACCENT, true);
        heading.setAccessibilityHeading(true);
        heading.setPaddingRelative(dp(2), dp(24), 0, dp(10));
        page.addView(heading);
        newCard();
    }

    private void newCard() {
        card = column();
        if (!home) card.setBackgroundResource(R.drawable.card);
        if (!home) card.setPadding(dp(17), dp(10), dp(17), dp(14));
        page.addView(card);
    }

    void note(String value) {
        TextView note = text(value, 14, MUTED, false);
        note.setPadding(0, dp(4), 0, dp(6));
        card.addView(note);
    }

    private void divider() {
        View rule = new View(this);
        rule.setBackgroundColor(Silk.RULE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.setMargins(0, dp(14), 0, dp(8));
        card.addView(rule, lp);
    }

    Button action(String title, Runnable run) {
        Button button = new Button(this, null, 0, R.style.AccessButton);
        button.setText(title);
        Silk.press(button);
        button.setOnClickListener(v -> run.run());
        return button;
    }
}
