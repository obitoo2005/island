package dev.island.events;

import android.content.*;
import android.graphics.Color;
import android.widget.*;

import dev.island.*;
import dev.island.ui.IslandItem;

import org.json.*;

import java.util.*;

final class LiveRules {
    static final String PREFIX = "live_match:";
    static final String[] ICONS = {
        "App icon", "Transfer", "Clock", "Battery", "Check mark", "Wi-Fi", "Moon"
    };
    static final int[] SYMBOLS = {
        0,
        IslandItem.SYMBOL_TRANSFER,
        1,
        IslandItem.SYMBOL_BATTERY,
        IslandItem.SYMBOL_CHECK,
        IslandItem.SYMBOL_WIFI,
        IslandItem.SYMBOL_MOON
    };
    static final String[] COLORS = {
        "App color", "Mint", "Amber", "Blue", "Rose", "Lavender", "White"
    };
    static final int[] TINTS = {
        0, 0xff73ebbf, 0xffffc65e, 0xff79bcff, 0xffff8498, 0xffceb1ff, Color.WHITE
    };
    static final String[] TRI = {"Either", "Required", "Excluded"};
    static final String[] DURATIONS = {
        "While active", "5 seconds", "15 seconds", "30 seconds", "1 minute", "5 minutes"
    };
    static final int[] SECONDS = {0, 5, 15, 30, 60, 300};
    String category = "", channel = "", words = "", name = "";
    int ongoing, progress, icon, color, duration, priority, expanded;

    LiveRules() {}

    LiveRules(JSONObject j) {
        category = j.optString("category");
        channel = j.optString("channel");
        words = j.optString("words");
        name = j.optString("name");
        ongoing = j.optInt("ongoing");
        progress = j.optInt("progress");
        icon = j.optInt("icon");
        color = j.optInt("color");
        duration = j.optInt("duration");
        priority = j.optInt("priority");
        expanded = j.optInt("expanded");
    }

    boolean matches(String cat, String ch, String text, boolean active, boolean bar) {
        return ProgressSignal.test(
                category, channel, words, ongoing, progress, cat, ch, text, active, bar);
    }

    static LiveRules match(
            SharedPreferences prefs,
            String pkg,
            String cat,
            String ch,
            String text,
            boolean active,
            boolean bar) {
        if (!prefs.getBoolean("live_rules", false)) return null;
        String saved = prefs.getString(PREFIX + pkg, null);
        if (saved == null) return null;
        try {
            JSONArray array = new JSONArray(saved);
            for (int i = 0; i < array.length(); i++) {
                LiveRules r = new LiveRules(array.getJSONObject(i));
                if (r.matches(cat, ch, text, active, bar)) return r;
            }
        } catch (JSONException ignored) {
        }
        return null;
    }

    void apply(IslandItem.Builder b, long posted) {
        if (!name.isEmpty()) b.title(name).compactTitle(name);
        if (icon > 0) b.icon(null).glyph(null).symbol(SYMBOLS[icon]);
        if (color > 0) b.accent(TINTS[color]);
        b.presentation(
                expanded == 1,
                new int[] {-1, 2, 7}[priority],
                duration == 0 ? 0 : posted + 1000L * SECONDS[duration]);
    }

    static void editor(LivePanel p) {
        p.toggle("Use custom activity rules", "live_rules");
        p.note(
                "First matching rule wins. App exclusions, privacy settings and activity switches"
                    + " take precedence. Messages, banking apps, calls and media sessions are"
                    + " excluded.");
        p.button(
                "Create rule",
                () ->
                        p.apps(
                                pkg -> {
                                    if (Redaction.paymentApp(pkg)) {
                                        p.toast("Protected app");
                                        return;
                                    }
                                    edit(p, pkg, load(p, pkg), -1);
                                }));
        for (String k : new TreeSet<>(p.prefs.getAll().keySet()))
            if (k.startsWith(PREFIX)) {
                String pkg = k.substring(PREFIX.length());
                JSONArray rules = load(p, pkg);
                for (int n = 0; n < rules.length(); n++) {
                    int index = n;
                    JSONObject j = rules.optJSONObject(n);
                    p.button(
                            pkg + " · " + (n + 1) + " " + j.optString("name"),
                            () -> edit(p, pkg, rules, index));
                }
            }
        p.button("Stop simulated preview", IslandHub::stopPreview);
    }

    private static JSONArray load(LivePanel p, String pkg) {
        try {
            return new JSONArray(p.prefs.getString(PREFIX + pkg, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    static Spinner pick(LivePanel p, String title, String[] items, int pos) {
        TextView label = p.note(title);
        Spinner spinner = new Spinner(p);
        spinner.setId(android.view.View.generateViewId());
        label.setLabelFor(spinner.getId());
        spinner.setAdapter(
                new ArrayAdapter<>(p, android.R.layout.simple_spinner_dropdown_item, items));
        spinner.setSelection(pos);
        spinner.setMinimumHeight(p.dp(48));
        p.page.addView(spinner, -1, -2);
        return spinner;
    }

    private static void edit(LivePanel p, String pkg, JSONArray rules, int index) {
        p.page.removeAllViews();
        p.note(pkg);
        JSONObject j = index < 0 ? new JSONObject() : rules.optJSONObject(index);
        String[] fields = {"name", "category", "channel", "words"};
        String[] labels = {
            "Activity name",
            "Category ID (optional)",
            "Channel ID (optional)",
            "Keywords, separated by commas (all must match)"
        };
        EditText[] edits = new EditText[4];
        for (int i = 0; i < 4; i++) edits[i] = p.input(labels[i], j.optString(fields[i]));
        String[] keys = {
            "ongoing", "progress", "icon", "color", "duration", "priority", "expanded"
        };
        String[] names = {
            "Ongoing",
            "Structured progress",
            "Icon",
            "Accent",
            "Duration",
            "Priority",
            "Presentation"
        };
        String[][] choices = {
            TRI, TRI, ICONS, COLORS, DURATIONS, {"Normal", "High", "Low"}, {"Compact", "Expanded"}
        };
        Spinner[] picks = new Spinner[keys.length];
        for (int i = 0; i < keys.length; i++)
            picks[i] = pick(p, names[i], choices[i], j.optInt(keys[i]));
        Runnable read =
                () -> {
                    try {
                        for (int i = 0; i < edits.length; i++)
                            j.put(fields[i], edits[i].getText().toString().trim());
                        for (int i = 0; i < keys.length; i++)
                            j.put(keys[i], picks[i].getSelectedItemPosition());
                    } catch (JSONException e) {
                        throw new IllegalArgumentException(e);
                    }
                };
        p.button(
                "Save rule",
                () -> {
                    read.run();
                    if (index < 0) rules.put(j);
                    p.prefs.edit().putString(PREFIX + pkg, rules.toString()).apply();
                    p.show();
                });
        if (index >= 0)
            p.button(
                    "Delete rule",
                    () -> {
                        rules.remove(index);
                        p.prefs.edit().putString(PREFIX + pkg, rules.toString()).apply();
                        p.show();
                    });
        p.button("Cancel editing", p::show);
        p.note("Test with simulated inputs");
        EditText text = p.input("Sample text", "Exporting video"),
                cat = p.input("Sample category", "progress"),
                ch = p.input("Sample channel", "export");
        Spinner active = pick(p, "Sample ongoing", new String[] {"Yes", "No"}, 0),
                bar = pick(p, "Sample progress", new String[] {"Yes", "No"}, 0);
        p.button(
                "Test and preview",
                () -> {
                    read.run();
                    LiveRules rule = new LiveRules(j);
                    boolean has = bar.getSelectedItemPosition() == 0;
                    String sample = text.getText().toString();
                    if (!rule.matches(
                            cat.getText().toString(),
                            ch.getText().toString(),
                            sample,
                            active.getSelectedItemPosition() == 0,
                            has)) {
                        IslandHub.stopPreview();
                        p.toast("No match");
                        return;
                    }
                    var b =
                            new IslandItem.Builder(
                                            "sample:rule:"
                                                    + android.os.SystemClock.elapsedRealtime(),
                                            has ? IslandItem.PROGRESS : IslandItem.ACTIVITY)
                                    .title("Simulation")
                                    .subtitle(sample)
                                    .packageName(pkg)
                                    .accent(TINTS[1]);
                    try {
                        b.icon(p.getPackageManager().getApplicationIcon(pkg));
                    } catch (Exception ignored) {
                    }
                    if (has) b.progress(45, false);
                    rule.apply(b, System.currentTimeMillis());
                    IslandHub.preview(Collections.singletonList(b.build()));
                    p.toast("Matched · simulated preview");
                });
        p.button("Stop preview", IslandHub::stopPreview);
    }
}
