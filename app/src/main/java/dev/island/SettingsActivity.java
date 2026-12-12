package dev.island;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Framework-only settings. Changes are published immediately to both services. */
public final class SettingsActivity extends Activity {
    private static final int WHITE = 0xfff6f7f4, MUTED = 0xffb8bfbd, MINT = 0xffc1ed9d;
    private SharedPreferences prefs;
    private LinearLayout page, card;
    private TextView widthHeading;
    private Button preview, excluded, styles;
    private Switch privacy;
    private final List<Runnable> resetWidths = new ArrayList<>();
    private final List<Runnable> resetShape = new ArrayList<>();
    private final Runnable updatePreview = () -> preview.setText(
            IslandHub.previewing() ? "Stop preview" : "Preview music");

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = IslandConfig.prefs(this);
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.settings_page);
        scroll.setClipToPadding(false);
        page = column();
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets space = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int width = getWindowManager().getCurrentWindowMetrics().getBounds().width();
            int margin = Math.max(dp(20), (width - space.left - space.right - dp(520)) / 2);
            v.setPadding(space.left + margin, space.top + dp(16), space.right + margin, space.bottom + dp(36));
            return insets;
        });
        setContentView(scroll);
        Button back = action("‹   " + getString(R.string.app_name), this::finish);
        page.addView(back);
        page.addView(text("Customize", 34, WHITE, true));
        page.addView(text("Changes apply as you go.", 15, MUTED, false));
        page.addView(action("Adjust Island widths  ↓", () ->
                scroll.smoothScrollTo(0, widthHeading.getTop())));

        section("Notifications");
        TextView hint = text("", 14, MUTED, false);
        String[] modes = {"Off", "Important", "Smart", "All"};
        String[] hints = {"Keep live activities and turn off message cards.",
                "Only high-importance alerts open a card.",
                "High-importance alerts open a card. Regular alerts stay compact.",
                "Show a card for every eligible alert. Silent channels and Do Not Disturb stay quiet."};
        RadioGroup choice = new RadioGroup(this);
        choice.setOrientation(LinearLayout.VERTICAL);
        int selected = prefs.getInt("mode", 3);
        for (int i = 0; i < modes.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(View.generateViewId());
            b.setText(modes[i]);
            b.setTextSize(16);
            b.setTextColor(WHITE);
            b.setMinHeight(dp(48));
            choice.addView(b);
            if (selected == i) choice.check(b.getId());
        }
        hint.setText(hints[selected]);
        choice.setOnCheckedChangeListener((group, id) -> {
            int index = group.indexOfChild(group.findViewById(id));
            if (index < 0) return;
            prefs.edit().putInt("mode", index).apply();
            hint.setText(hints[index]);
        });
        card.addView(choice);
        card.addView(hint);
        divider();
        toggle("Show sender and message", "previews", true);
        note("Screenshots and recordings include the Island. Turn this off to hide message previews.");
        slider("Card duration", "hold", 2, 10, 5, false);
        styles = action("Notification styles by app  ›", () -> chooseApps(true));
        card.addView(styles);
        note("Override the card style for individual apps. Global filters still apply.");
        toggle("Quick replies", "quick_replies", true);
        note("Reply from an expanded message when the app supports it. Only Send submits your text.");
        excluded = action("", () -> chooseApps(false));
        updateExcluded();
        card.addView(excluded);
        note("Excluded apps stay out of alerts, media and live activities.");

        section("Privacy");
        privacy = toggle("Privacy mode", IslandConfig.PRIVACY, false);
        note(getString(R.string.privacy_help));
        divider();
        toggle("Microphone and camera indicators", "privacy_dots", true);
        note(getString(R.string.indicators_help));
        toggle("Use a square for the microphone", "mic_square", false);
        note("These indicators depend on your phone. Use Android’s own privacy indicators to confirm sensor use.");
        divider();
        toggle("Show pill on lock screen", "lockscreen", false);
        note("Only the empty pill appears while locked. Messages, artwork and actions wait for unlock. The pill is hidden when the screen is off.");

        widthHeading = section("Island widths");
        note("Auto fits the Island to this phone. Each width goes from 1% (smallest) to 100% (widest). Tap a width value to restore Auto.");
        card.addView(action("Auto-fit all sizes and positions", () -> resetGeometry(false)));
        preview = action("", this::togglePreview);
        card.addView(preview);
        IslandWidths widths = IslandConfig.widths(this, IslandConfig.cameraCutout(this));
        widthSlider(card, "Idle pill", widths.idle);
        widthSlider(card, "Music and video", widths.music);
        widthSlider(card, "Expanded player", widths.player);
        slider("Player content size", IslandConfig.PLAYER_SIZE, -1, 1, 0, true);
        note("50% is Auto. Slide left for a shorter player with smaller artwork, text and controls. Width stays the same.");
        divider();
        LinearLayout manualCards = column();
        Switch custom = toggle("Custom card sizes", IslandConfig.CUSTOM_CARDS, false, manualCards);
        note("Leave off for classic notification and activity sizes. Turn on to use your saved widths, height and corners. Music keeps its own sizes.");
        card.addView(manualCards);
        widthSlider(manualCards, "Messages, calls and activities", widths.compact);
        widthSlider(manualCards, "Charging and headphones", widths.banner);
        widthSlider(manualCards, "Expanded cards", widths.expanded);
        resetShape.add(() -> custom.setChecked(false));
        card.addView(action("Reset all widths", () -> resetGeometry(true)));

        section("Size and position");
        note("50% is Auto. Position applies everywhere. Height and corners only change notification and activity cards when Custom card sizes is on.");
        slider("Height", "shape_h", -8, 14, 0, true);
        slider("Left / right", "shape_x", -48, 48, 0, true);
        slider("Up / down", "shape_y", -16, 32, 0, true);
        slider("Expanded corners", "shape_r", -18, 12, 0, true);

        section("Live activities");
        toggle("Calls", "show_call", true);
        toggle("Music and video", "show_media", true);
        toggle("Timers and alarms", "show_timer", true);
        toggle("Navigation", "show_navigation", true);
        toggle("Deliveries and rides", "show_trip", true);
        note("Show status, arrival estimates and progress supplied by supported apps.");
        toggle("Downloads and progress", "show_progress", true);
        toggle("Other ongoing activities", "show_activity", true);
        section("System events");
        toggle("Charging", "show_charging", true);
        toggle("Ringer changes", "show_ringer", true);
        toggle("Headphones", "show_headphones", true);
        section("Interaction");
        Switch feedback = toggle("Haptic feedback", "haptics", true);
        Switch events = toggle("Vibrate for charging and ringer changes", "event_haptics", true);
        events.setEnabled(feedback.isChecked());
        Button test = new Button(this, null, 0, R.style.AccessButton);
        test.setText(R.string.test_haptics);
        test.setOnClickListener(view -> {
            if (!dev.island.ui.Haptics.preview(view)) {
                Toast.makeText(this, "Check touch vibration in Android settings", Toast.LENGTH_SHORT).show();
            }
        });
        test.setEnabled(feedback.isChecked());
        feedback.setOnCheckedChangeListener((button, on) -> {
            prefs.edit().putBoolean("haptics", on).apply();
            events.setEnabled(on);
            test.setEnabled(on);
        });
        card.addView(test);
        note("Feel a firm tap when expanding and a light tick for controls and swipes. Privacy indicators stay silent.");
        slider("Auto-collapse", "auto_close", 0, 20, 8, false);
        note("Set to Off to keep manually expanded panels open. Drag the music timeline to seek when your player supports it.");
    }

    @Override protected void onResume() {
        super.onResume();
        updatePreview.run();
        syncPrivacy();
        prefs.registerOnSharedPreferenceChangeListener(privacyChange);
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener privacyChange = (p, key) -> {
        if (IslandConfig.PRIVACY.equals(key)) syncPrivacy();
    };

    private void syncPrivacy() {
        boolean hidden = IslandConfig.privateSharing(this);
        privacy.setChecked(hidden);
        preview.setEnabled(!hidden);
    }

    @Override protected void onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(privacyChange);
        super.onPause();
    }

    @Override protected void onDestroy() {
        preview.removeCallbacks(updatePreview);
        super.onDestroy();
    }

    private void togglePreview() {
        preview.removeCallbacks(updatePreview);
        if (IslandHub.previewing()) Samples.stop();
        else if (prefs.getBoolean("enabled", false) && IslandHub.connected()) {
            Samples.startMusic(this);
            preview.postDelayed(updatePreview, 120_100);
        } else Toast.makeText(this, R.string.preview_setup, Toast.LENGTH_SHORT).show();
        updatePreview.run();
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
        for (Runnable reset : resetWidths) reset.run();
        if (!widthsOnly) for (Runnable reset : resetShape) reset.run();
    }

    private void widthSlider(LinearLayout group, String name, IslandWidths.Range range) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(name, 16, WHITE, false), new LinearLayout.LayoutParams(0, -2, 1));
        Button value = new Button(this, null, 0, R.style.AccessButton);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setTextSize(14);
        value.setPadding(dp(8), 0, 0, 0);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        group.addView(row);
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription(name + " width");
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
            value.setContentDescription("Reset " + name + " width to Auto, " + range.percentOf(range.auto) + "%");
            seek.setStateDescription((automatic ? "Auto, " : "") + percent + "%");
        };
        refresh.run();
        resetWidths.add(refresh);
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
                bar.setStateDescription(percent + "%");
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
            String display = shape ? (n == 50 ? "Auto · 50%" : n + "%")
                    : n == 0 ? "Off" : n + " s";
            value.setText(display);
            seek.setStateDescription(display);
        };
        int initial = shape ? IslandFit.position(prefs.getInt(key, def), min, max) : def;
        seek.setProgress(prefs.getInt(stored, initial));
        refresh.run();
        if (shape) resetShape.add(() -> seek.setProgress(50));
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

    private Set<String> blocked() {
        return new HashSet<>(prefs.getStringSet("excluded", Collections.emptySet()));
    }

    private void updateExcluded() {
        excluded.setText(getString(R.string.excluded_count, blocked().size()));
    }

    private void chooseApps(boolean editStyles) {
        Button launch = editStyles ? styles : excluded;
        launch.setEnabled(false);
        Set<String> selected = blocked();
        if (editStyles) {
            for (String key : prefs.getAll().keySet()) {
                if (key.startsWith(AlertStyle.PREFIX)) selected.add(key.substring(AlertStyle.PREFIX.length()));
            }
        }
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Map<String,String> labels = new HashMap<>();
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            try {
                for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                    String pkg = info.activityInfo.packageName;
                    if (!pkg.equals(getPackageName())) labels.put(pkg, info.loadLabel(pm).toString());
                }
            } catch (RuntimeException unavailable) { /* retain any previously excluded packages */ }
            for (String pkg : selected) labels.putIfAbsent(pkg, pkg);
            List<String> packages = new ArrayList<>(labels.keySet());
            Collator order = Collator.getInstance();
            packages.sort((a, b) -> order.compare(labels.get(a), labels.get(b)));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                launch.setEnabled(true);
                showApps(packages, labels, selected, editStyles);
            });
        }, "app-list").start();
    }

    private void showApps(List<String> packages, Map<String,String> labels, Set<String> selected, boolean editStyles) {
        LinearLayout holder = column();
        holder.setPadding(dp(16), dp(8), dp(16), 0);
        EditText search = new EditText(this);
        search.setSingleLine();
        search.setHint("Search apps");
        holder.addView(search);
        ListView list = new ListView(this);
        List<String> visible = new ArrayList<>(packages);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                editStyles ? android.R.layout.simple_list_item_1 : android.R.layout.simple_list_item_multiple_choice, visible) {
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                String pkg = getItem(i);
                if (editStyles) {
                    LinearLayout row = recycled == null ? column() : (LinearLayout) recycled;
                    if (recycled == null) {
                        row.setPadding(dp(8), dp(10), dp(8), dp(10));
                        row.addView(text("", 16, WHITE, true));
                        row.addView(text("", 14, MINT, false));
                    }
                    ((TextView) row.getChildAt(0)).setText(labels.get(pkg));
                    ((TextView) row.getChildAt(1)).setText(IslandConfig.blocked(prefs, pkg)
                            ? getString(R.string.excluded_label) : IslandConfig.style(prefs, pkg).label);
                    return row;
                }
                CheckedTextView row = (CheckedTextView) super.getView(i, recycled, parent);
                row.setText(labels.get(pkg));
                row.setChecked(selected.contains(pkg));
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, index, id) -> {
            String pkg = visible.get(index);
            if (editStyles) {
                if (IslandConfig.blocked(prefs, pkg)) {
                    Toast.makeText(this, "Remove this app from Excluded apps first", Toast.LENGTH_SHORT).show();
                    return;
                }
                AlertStyle[] values = AlertStyle.values();
                String[] options = new String[values.length];
                for (int i = 0; i < values.length; i++) options[i] = values[i].label;
                new AlertDialog.Builder(this).setTitle(labels.get(pkg))
                        .setSingleChoiceItems(options, IslandConfig.style(prefs, pkg).ordinal(), (dialog, which) -> {
                            String key = AlertStyle.PREFIX + pkg;
                            if (values[which] == AlertStyle.DEFAULT) prefs.edit().remove(key).apply();
                            else prefs.edit().putString(key, values[which].name()).apply();
                            adapter.notifyDataSetChanged();
                            dialog.dismiss();
                        }).setNegativeButton("Cancel", null).show();
                return;
            }
            if (!selected.add(pkg)) selected.remove(pkg);
            adapter.notifyDataSetChanged();
        });
        holder.addView(list, new LinearLayout.LayoutParams(-1, dp(320)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable input) {
                String query = input.toString().trim().toLowerCase(Locale.ROOT);
                visible.clear();
                for (String pkg : packages) {
                    if ((labels.get(pkg) + " " + pkg).toLowerCase(Locale.ROOT).contains(query)) visible.add(pkg);
                }
                adapter.notifyDataSetChanged();
            }
        });
        if (editStyles) {
            new AlertDialog.Builder(this).setTitle("Notification styles").setView(holder)
                    .setPositiveButton("Done", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.exclude_title).setView(holder)
                .setPositiveButton("Save", (dialog, button) -> {
                    prefs.edit().putStringSet("excluded", selected).apply();
                    updateExcluded();
                }).setNegativeButton("Cancel", null).show();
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

    private TextView section(String title) {
        TextView heading = text(title, 20, WHITE, true);
        heading.setAccessibilityHeading(true);
        heading.setPadding(dp(2), dp(24), 0, dp(10));
        page.addView(heading);
        card = column();
        card.setBackgroundResource(R.drawable.card);
        card.setPadding(dp(18), dp(10), dp(18), dp(14));
        page.addView(card);
        return heading;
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
