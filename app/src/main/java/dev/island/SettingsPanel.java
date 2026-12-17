package dev.island;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Builds the settings sections under the main screen. Rows are made in code because each one is
 * the same three parts, a label, an optional line of help and a control, tied to one preference.
 */
final class SettingsPanel {
    private static final int TEXT = 0xfff8f8f5;
    private static final int HELP = 0xffc0c5c5;
    private static final int ACCENT = 0xffc1ed9d;
    private static final int DIVIDER = 0xff363a3c;

    private final Context context;
    private final SharedPreferences preferences;
    private final float density;

    SettingsPanel(Context context, SharedPreferences preferences) {
        this.context = context;
        this.preferences = preferences;
        density = context.getResources().getDisplayMetrics().density;
    }

    /** Adds every section to {@code root}, which already holds the page above them. */
    void build(LinearLayout root) {
        LinearLayout activities = section(root, R.string.section_activities);
        toggle(activities, Prefs.MESSAGES, R.string.pref_messages, R.string.pref_messages_help);
        toggle(activities, Prefs.MESSAGE_TEXT, R.string.pref_message_text, 0);
        toggle(activities, Prefs.MESSAGE_CLEAR, R.string.pref_message_clear, 0);
        toggle(activities, Prefs.TORCH, R.string.pref_torch, 0);
        toggle(activities, Prefs.ALARM, R.string.pref_alarm, R.string.pref_alarm_help);
        toggle(activities, Prefs.ALARM_SET, R.string.pref_alarm_set, 0);
        toggle(activities, Prefs.RECORDING, R.string.pref_recording, 0);
        toggle(activities, Prefs.NETWORK_SPEED, R.string.pref_network_speed, 0);
        toggle(activities, Prefs.DASHBOARD, R.string.pref_dashboard, R.string.pref_dashboard_help);

        LinearLayout events = section(root, R.string.section_events);
        toggle(events, Prefs.EVENT_CHARGING, R.string.pref_event_charging, 0);
        toggle(events, Prefs.EVENT_LOW_BATTERY, R.string.pref_event_low_battery, 0);
        toggle(events, Prefs.EVENT_RINGER, R.string.pref_event_ringer, 0);
        toggle(events, Prefs.EVENT_HEADPHONES, R.string.pref_event_headphones, 0);
        toggle(events, Prefs.EVENT_WIFI, R.string.pref_event_wifi, 0);
        toggle(events, Prefs.EVENT_AIRPLANE, R.string.pref_event_airplane, 0);
        toggle(events, Prefs.EVENT_DND, R.string.pref_event_dnd, 0);
        toggle(events, Prefs.EVENT_USB, R.string.pref_event_usb, 0);
        toggle(events, Prefs.EVENT_BRIGHTNESS, R.string.pref_event_brightness, 0);
        toggle(events, Prefs.EVENT_UNLOCK, R.string.pref_event_unlock, 0);

        LinearLayout gestures = section(root, R.string.section_gestures);
        String[] actions = {Prefs.ACTION_OPEN, Prefs.ACTION_EXPAND, Prefs.ACTION_PLAY_PAUSE, Prefs.ACTION_NONE};
        int[] actionNames = {R.string.action_open, R.string.action_expand, R.string.action_play_pause,
                R.string.action_none};
        choice(gestures, Prefs.TAP, R.string.pref_tap, actions, actionNames);
        choice(gestures, Prefs.DOUBLE_TAP, R.string.pref_double_tap, actions, actionNames);
        choice(gestures, Prefs.LONG_PRESS, R.string.pref_long_press, actions, actionNames);
        choice(gestures, Prefs.SWIPE, R.string.pref_swipe,
                new String[] {Prefs.SWIPE_SWITCH, Prefs.SWIPE_TRACKS},
                new int[] {R.string.swipe_switch, R.string.swipe_tracks});
        toggle(gestures, Prefs.HAPTICS, R.string.pref_haptics, 0);

        LinearLayout look = section(root, R.string.section_appearance);
        help(look, R.string.appearance_help);
        slider(look, Prefs.OFFSET_X, R.string.pref_offset_x, -400, 400, 0);
        slider(look, Prefs.OFFSET_Y, R.string.pref_offset_y, -200, 300, 0);
        slider(look, Prefs.WIDTH, R.string.pref_width, 70, 150, 100);
        slider(look, Prefs.HEIGHT, R.string.pref_height, 70, 150, 100);
        toggle(look, Prefs.OUTLINE, R.string.pref_outline, 0);
        choice(look, Prefs.MOTION, R.string.pref_motion,
                new String[] {Prefs.MOTION_LIVELY, Prefs.MOTION_SMOOTH, Prefs.MOTION_CALM},
                new int[] {R.string.motion_lively, R.string.motion_smooth, R.string.motion_calm});
        TextView reset = new TextView(context);
        reset.setText(R.string.reset_position);
        reset.setTextColor(ACCENT);
        reset.setTextSize(16f);
        reset.setMinHeight(dp(48));
        reset.setGravity(Gravity.CENTER_VERTICAL);
        reset.setOnClickListener(view -> {
            preferences.edit().remove(Prefs.OFFSET_X).remove(Prefs.OFFSET_Y).remove(Prefs.WIDTH)
                    .remove(Prefs.HEIGHT).apply();
            IslandHub.calibrate(true);
            // Recreating the page puts every slider back at its default.
            if (context instanceof android.app.Activity) {
                ((android.app.Activity) context).recreate();
            }
        });
        look.addView(reset);
    }

    private LinearLayout section(LinearLayout root, int title) {
        TextView heading = new TextView(context, null, 0, R.style.SectionTitle);
        heading.setText(title);
        root.addView(heading, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) heading.getLayoutParams();
        params.topMargin = dp(24);
        params.bottomMargin = dp(8);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(10), dp(18), dp(10));
        card.setBackgroundResource(R.drawable.card);
        root.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private void divider(LinearLayout card) {
        if (card.getChildCount() == 0) {
            return;
        }
        View line = new View(context);
        line.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        params.topMargin = dp(6);
        params.bottomMargin = dp(6);
        card.addView(line, params);
    }

    private void toggle(LinearLayout card, String key, int label, int helpText) {
        divider(card);
        Switch toggle = new Switch(context);
        toggle.setText(label);
        toggle.setTextColor(TEXT);
        toggle.setTextSize(16f);
        toggle.setMinHeight(dp(48));
        toggle.setSwitchPadding(dp(12));
        toggle.setChecked(Prefs.on(preferences, key));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(key, checked).apply();
            IslandHub.refresh();
        });
        card.addView(toggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (helpText != 0) {
            help(card, helpText);
        }
    }

    private void help(LinearLayout card, int text) {
        TextView help = new TextView(context);
        help.setText(text);
        help.setTextColor(HELP);
        help.setTextSize(14f);
        help.setLineSpacing(dp(2), 1f);
        help.setPadding(0, 0, 0, dp(6));
        card.addView(help, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void choice(LinearLayout card, String key, int label, String[] values, int[] names) {
        divider(card);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(TEXT);
        name.setTextSize(16f);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = new TextView(context);
        value.setTextColor(ACCENT);
        value.setTextSize(16f);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
        value.setText(names[indexOf(values, Prefs.choice(preferences, key))]);
        row.addView(value);
        CharSequence[] labels = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = context.getString(names[i]);
        }
        row.setOnClickListener(view -> new AlertDialog.Builder(context,
                android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(label)
                .setSingleChoiceItems(labels, indexOf(values, Prefs.choice(preferences, key)), (dialog, which) -> {
                    preferences.edit().putString(key, values[which]).apply();
                    value.setText(names[which]);
                    IslandHub.refresh();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                return i;
            }
        }
        return 0;
    }

    /** A slider for one number. The island turns red while it moves, so its outline is easy to see. */
    private void slider(LinearLayout card, String key, int label, int min, int max, int fallback) {
        divider(card);
        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(TEXT);
        name.setTextSize(16f);
        name.setPadding(0, dp(8), 0, 0);
        card.addView(name);
        SeekBar bar = new SeekBar(context);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(Math.max(min, Math.min(max, preferences.getInt(key, fallback))));
        bar.setContentDescription(context.getString(label));
        bar.setMinimumHeight(dp(48));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    preferences.edit().putInt(key, progress).apply();
                    IslandHub.calibrate(true);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                IslandHub.calibrate(true);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                IslandHub.calibrate(true);
            }
        });
        card.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
