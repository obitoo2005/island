package dev.island;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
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

/** Search launcher apps plus packages already known to local rules or opt-in diagnostics. */
final class AppPicker {
    enum Mode { EXCLUDE, STYLE, RULES, DIAGNOSE }
    private final Activity activity;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final Map<String, String> labels = new HashMap<>();
    private final Set<String> selected;
    private final String[] styles;

    AppPicker(Activity activity, SharedPreferences prefs, Runnable changed) {
        this.activity = activity;
        this.prefs = prefs;
        this.changed = changed;
        selected = new HashSet<>(prefs.getStringSet("excluded", Collections.emptySet()));
        styles = activity.getResources().getStringArray(R.array.style_options);
    }

    void open(Mode mode) {
        Set<String> known = new HashSet<>(selected);
        if (prefs.getBoolean(Diagnostics.KEY, false)) known.addAll(Diagnostics.packages());
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(AlertStyle.PREFIX) || key.startsWith(ActivityRules.PREFIX)) {
                known.add(key.substring(key.lastIndexOf(':') + 1));
            }
        }
        View root = activity.getWindow().getDecorView();
        TextView status = Silk.label(activity, "Loading apps…", 16, Silk.INK, true);
        status.setPadding(dp(22), dp(18), dp(22), dp(18));
        AlertDialog loading = Silk.sheet(activity).setView(status).create();
        Runnable indicate = () -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                loading.show();
                Silk.enter(status);
            }
        };
        root.postDelayed(indicate, 180);
        new Thread(() -> {
            PackageManager pm = activity.getPackageManager();
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            try {
                for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                    String pkg = info.activityInfo.packageName;
                    if (!pkg.equals(activity.getPackageName())) labels.put(pkg, info.loadLabel(pm).toString());
                }
            } catch (RuntimeException unavailable) { /* keep existing package entries */ }
            for (String pkg : known) labels.putIfAbsent(pkg, pkg);
            List<String> packages = new ArrayList<>(labels.keySet());
            Collator order = Collator.getInstance();
            packages.sort((a, b) -> order.compare(labels.get(a), labels.get(b)));
            activity.runOnUiThread(() -> {
                root.removeCallbacks(indicate);
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (status.isLaidOut() && !loading.isShowing()) return;
                loading.dismiss();
                show(packages, mode);
            });
        }, "app-list").start();
    }

    private String summary(String pkg, Mode mode) {
        if (IslandConfig.blocked(prefs, pkg)) return activity.getString(R.string.excluded_label);
        if (mode == Mode.STYLE) return styles[IslandConfig.style(prefs, pkg).ordinal()];
        if (mode == Mode.DIAGNOSE) return decision(pkg);
        int hidden = 0;
        for (String kind : ActivityRules.KINDS) if (!prefs.getBoolean(ActivityRules.key(pkg, kind), true)) hidden++;
        return hidden == 0 ? activity.getString(R.string.follow_global) : activity.getString(R.string.rule_count, hidden);
    }

    private void show(List<String> packages, Mode mode) {
        LinearLayout holder = new LinearLayout(activity);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPaddingRelative(dp(16), dp(8), dp(16), 0);
        EditText search = new EditText(activity);
        search.setSingleLine();
        search.setBackground(Silk.shape(activity, 0xffefeeeb, 32));
        search.setPadding(dp(14), dp(9), dp(14), dp(9));
        search.setCompoundDrawablesRelative(Silk.icon(activity, R.drawable.silk_search, Silk.BODY, 21), null, null, null);
        search.setCompoundDrawablePadding(dp(8));
        search.setHint(R.string.search);
        holder.addView(search);
        ListView list = new ListView(activity);
        List<String> visible = new ArrayList<>(packages);
        boolean exclude = mode == Mode.EXCLUDE;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity,
                exclude ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1, visible) {
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                String pkg = getItem(i);
                if (exclude) {
                    CheckedTextView row = (CheckedTextView) super.getView(i, recycled, parent);
                    row.setText(labels.get(pkg));
                    row.setChecked(selected.contains(pkg));
                    return row;
                }
                LinearLayout row = recycled == null ? new LinearLayout(activity) : (LinearLayout) recycled;
                if (recycled == null) {
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPaddingRelative(dp(8), dp(10), dp(8), dp(10));
                    TextView label = new TextView(activity);
                    label.setTypeface(Typeface.DEFAULT_BOLD);
                    label.setTextSize(16);
                    label.setTextColor(Silk.INK);
                    row.addView(label);
                    TextView detail = new TextView(activity);
                    detail.setTextColor(Silk.LINK);
                    row.addView(detail);
                }
                ((TextView) row.getChildAt(0)).setText(labels.get(pkg));
                ((TextView) row.getChildAt(1)).setText(summary(pkg, mode));
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, index, id) -> {
            String pkg = visible.get(index);
            if (mode == Mode.DIAGNOSE) { explain(pkg, adapter); return; }
            if (exclude) {
                if (!selected.add(pkg)) selected.remove(pkg);
                adapter.notifyDataSetChanged();
            } else if (IslandConfig.blocked(prefs, pkg)) {
                Toast.makeText(activity, R.string.exclude_first, Toast.LENGTH_SHORT).show();
            } else if (mode == Mode.RULES) {
                rules(pkg, adapter);
            } else {
                Silk.sheet(activity).setTitle(labels.get(pkg))
                        .setSingleChoiceItems(styles, IslandConfig.style(prefs, pkg).ordinal(), (dialog, which) -> {
                            String key = AlertStyle.PREFIX + pkg;
                            AlertStyle style = AlertStyle.values()[which];
                            if (style == AlertStyle.DEFAULT) prefs.edit().remove(key).apply();
                            else prefs.edit().putString(key, style.name()).apply();
                            adapter.notifyDataSetChanged();
                            dialog.dismiss();
                        }).setNegativeButton(android.R.string.cancel, null).show();
            }
        });
        holder.addView(list, new LinearLayout.LayoutParams(-1, dp(320)));
        TextView empty = Silk.label(activity, activity.getString(R.string.search_none), 15, Silk.BODY, false);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        holder.addView(empty, new LinearLayout.LayoutParams(-1, dp(120)));
        list.setEmptyView(empty);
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
                if (visible.isEmpty()) Silk.enter(empty);
            }
        });
        int title = switch (mode) {
            case RULES -> R.string.per_app;
            case STYLE -> R.string.style_title;
            case DIAGNOSE -> R.string.why;
            case EXCLUDE -> R.string.exclude_title;
        };
        AlertDialog.Builder dialog = Silk.sheet(activity).setTitle(title).setView(holder);
        if (exclude) {
            dialog.setPositiveButton(R.string.save, (d, button) -> {
                prefs.edit().putStringSet("excluded", new HashSet<>(selected)).apply();
                changed.run();
            }).setNegativeButton(android.R.string.cancel, null);
        } else dialog.setPositiveButton(R.string.done, null);
        dialog.show();
    }

    private void rules(String pkg, ArrayAdapter<String> adapter) {
        String[] kinds = ActivityRules.KINDS;
        String[] names = activity.getResources().getStringArray(R.array.kinds);
        boolean[] allowed = new boolean[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            allowed[i] = prefs.getBoolean(ActivityRules.key(pkg, kinds[i]), true);
            if (!prefs.getBoolean("show_" + kinds[i], ActivityRules.defaultOn(kinds[i]))) names[i] = activity.getString(R.string.global_off, names[i]);
        }
        Silk.sheet(activity).setTitle(labels.get(pkg))
                .setMultiChoiceItems(names, allowed, (d, which, value) -> allowed[which] = value)
                .setPositiveButton(R.string.save, (d, which) -> {
                    SharedPreferences.Editor edit = prefs.edit();
                    for (int i = 0; i < kinds.length; i++) {
                        String key = ActivityRules.key(pkg, kinds[i]);
                        if (allowed[i]) edit.remove(key);
                        else edit.putBoolean(key, false);
                    }
                    edit.apply();
                    adapter.notifyDataSetChanged();
                }).setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.reset, (d, which) -> {
                    SharedPreferences.Editor edit = prefs.edit();
                    for (String kind : kinds) edit.remove(ActivityRules.key(pkg, kind));
                    edit.apply();
                    adapter.notifyDataSetChanged();
                }).show();
    }

    private String decision(String pkg) {
        if (!prefs.getBoolean("enabled", false)) return activity.getString(R.string.why_disabled);
        if (prefs.getBoolean("game_mode", false)) return activity.getString(R.string.why_game);
        if (IslandConfig.privateSharing(activity)) return activity.getString(R.string.sharing_private);
        if (IslandConfig.blocked(prefs, pkg)) return activity.getString(R.string.excluded_label);
        if (IslandHub.previewing()) return activity.getString(R.string.why_preview);
        if (!prefs.getBoolean(Diagnostics.KEY, false)) return activity.getString(R.string.why_off);
        Diagnostics.Decision result = Diagnostics.get(pkg);
        if (result == null) return activity.getString(R.string.diagnostic_none);
        return activity.getResources().getStringArray(R.array.diagnostics_reasons)[result.reason.ordinal()];
    }

    private void explain(String pkg, ArrayAdapter<String> adapter) {
        Diagnostics.Decision result = Diagnostics.get(pkg);
        String reason = decision(pkg);
        if (result != null) {
            long age = Math.max(0, SystemClock.elapsedRealtime() - result.elapsed);
            reason = activity.getString(R.string.diagnostic_age, reason,
                    android.text.format.DateUtils.getRelativeTimeSpanString(System.currentTimeMillis() - age));
        }
        boolean excluded = IslandConfig.blocked(prefs, pkg);
        String screen = IslandConfig.privateSharing(activity)
                ? prefs.getBoolean("game_mode", false) ? "CONTROLS" : "PRIVACY"
                : result != null && result.reason == Diagnostics.Reason.DISABLED ? "ACTIVITIES" : "NOTIFICATIONS";
        AlertDialog.Builder dialog = Silk.sheet(activity).setTitle(labels.get(pkg)).setMessage(reason)
                .setPositiveButton(R.string.review_settings, (d, i) -> activity.startActivity(
                        new Intent(activity, SettingsActivity.class).putExtra("screen", screen)))
                .setNegativeButton(R.string.done, null);
        if (!excluded) dialog.setNeutralButton(R.string.settings_for_app, (d, i) -> rules(pkg, adapter));
        dialog.show();
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
