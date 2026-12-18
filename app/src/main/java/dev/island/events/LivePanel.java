package dev.island.events;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;

import dev.island.*;

import java.util.*;

/** Private, unlocked surface for controls too numerous for a three-button island. */
public final class LivePanel extends Activity {
    public static final String HOME = "Activity panels",
            CENTER = "Notification center",
            TOOLS = "Quick controls",
            MEDIA = "Media sessions",
            BATTERY = "Battery and accessories",
            RULES = "Activity rules",
            STYLE = "Activity appearance",
            AUTO = "Automatic profiles";
    SharedPreferences prefs;
    LinearLayout page;
    String screen;
    private Center center;

    private void profiles() {
        toggle("Enable automatic switching", "auto_enabled");
        note(
                "Save profiles under Profiles first. The first active trigger wins. Only checked"
                    + " settings change. Applying a profile manually stops automatic switching.");
        String[] names =
                new TreeSet<>(getSharedPreferences("profiles", 0).getAll().keySet())
                        .toArray(new String[0]);
        for (int i = 0; i < AutoProfiles.LABELS.length; i++) {
            String title = AutoProfiles.LABELS[i], key = "trigger_" + i;
            button(
                    title + " · " + prefs.getString(key, "Off"),
                    () -> {
                        String[] options = Arrays.copyOf(names, names.length + 1);
                        options[names.length] = "Off";
                        choose(
                                title,
                                options,
                                index -> {
                                    if (index == names.length) {
                                        prefs.edit().remove(key).remove(key + "_keys").apply();
                                        show();
                                        return;
                                    }
                                    String name = names[index];
                                    String[] fields =
                                            AutoProfiles.values(this, name)
                                                    .keySet()
                                                    .toArray(new String[0]);
                                    if (fields.length == 0) {
                                        toast(
                                                "Save a profile with explicit customization"
                                                    + " settings first");
                                        return;
                                    }
                                    Set<String> selected =
                                            new HashSet<>(
                                                    prefs.getStringSet(
                                                            key + "_keys", Collections.emptySet()));
                                    selected.retainAll(Arrays.asList(fields));
                                    boolean[] checks = new boolean[fields.length];
                                    String[] labels = new String[fields.length];
                                    for (int n = 0; n < fields.length; n++) {
                                        checks[n] = selected.contains(fields[n]);
                                        labels[n] = fields[n].replace('_', ' ');
                                    }
                                    present(
                                            new AlertDialog.Builder(this)
                                                    .setTitle("Settings from " + name)
                                                    .setMultiChoiceItems(
                                                            labels,
                                                            checks,
                                                            (d, n, on) -> {
                                                                if (on) selected.add(fields[n]);
                                                                else selected.remove(fields[n]);
                                                            })
                                                    .setPositiveButton(
                                                            "Save",
                                                            (d, n) -> {
                                                                if (selected.isEmpty()) {
                                                                    toast(
                                                                            "Select at least one"
                                                                                + " setting");
                                                                    return;
                                                                }
                                                                prefs.edit()
                                                                        .putString(key, name)
                                                                        .putStringSet(
                                                                                key + "_keys",
                                                                                selected)
                                                                        .apply();
                                                                show();
                                                            }));
                                });
                    });
        }
        button(
                "Playback app · " + prefs.getString("trigger_app", "Choose an app"),
                () ->
                        apps(
                                pkg -> {
                                    prefs.edit().putString("trigger_app", pkg).apply();
                                    show();
                                }));
        note(
                "Playback uses authorized media sessions only. Equal start and end times disable"
                    + " the time window.");
        for (String key : new String[] {"trigger_start", "trigger_end"}) {
            int minute = prefs.getInt(key, key.endsWith("start") ? 1320 : 420);
            button(
                    String.format(
                            Locale.getDefault(),
                            "%s %02d:%02d",
                            key.endsWith("start") ? "From" : "Until",
                            minute / 60,
                            minute % 60),
                    () ->
                            new TimePickerDialog(
                                            this,
                                            (v, h, m) -> {
                                                prefs.edit().putInt(key, h * 60 + m).apply();
                                                show();
                                            },
                                            minute / 60,
                                            minute % 60,
                                            true)
                                    .show());
        }
    }

    private AlertDialog dialog;
    private static java.lang.ref.WeakReference<LivePanel> current =
            new java.lang.ref.WeakReference<>(null);
    private final SharedPreferences.OnSharedPreferenceChangeListener changes =
            (p, k) -> {
                if (!safe()) closePrivate();
                else if (center != null) center.refresh();
            };
    private final BroadcastReceiver privacy =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    if (Intent.ACTION_SCREEN_OFF.equals(i.getAction()) || !safe()) closePrivate();
                }
            };

    public static void open(Context c, String screen) {
        if (!IslandConfig.unlocked(c) || IslandConfig.privateSharing(c)) return;
        try {
            Intent i = new Intent(c, LivePanel.class).putExtra("page", screen);
            if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (RuntimeException denied) {
            Toast.makeText(c, "Open Activity panels in settings", Toast.LENGTH_SHORT).show();
        }
    }

    static void invalidatePosts(boolean clear) {
        LivePanel p = current.get();
        if (p == null) return;
        if (clear && (p.center != null || MEDIA.equals(p.screen) || BATTERY.equals(p.screen)))
            p.closePrivate();
        else if (p.center != null) p.center.changed();
    }

    boolean safe() {
        return !isFinishing() && IslandConfig.unlocked(this) && !IslandConfig.privateSharing(this);
    }

    private void closePrivate() {
        if (dialog != null) dialog.dismiss();
        if (center != null) center.clear();
        if (page != null) page.removeAllViews();
        finish();
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs = IslandConfig.prefs(this);
        screen = getIntent().getStringExtra("page");
        if (screen == null) screen = HOME;
        Compat.edgeToEdge(getWindow());
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Silk.PAPER);
        scroll.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        page = column();
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener(
                (v, i) -> {
                    var bars = Compat.barsAndCutout(i);
                    v.setPadding(
                            bars.left + dp(18),
                            bars.top + dp(18),
                            bars.right + dp(18),
                            bars.bottom + dp(20));
                    return i;
                });
    }

    @Override
    protected void onStart() {
        super.onStart();
        current = new java.lang.ref.WeakReference<>(this);
        prefs.registerOnSharedPreferenceChangeListener(changes);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(privacy, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(privacy, f);
        show();
        Silk.enter(page);
    }

    @Override
    protected void onStop() {
        if (current.get() == this) current.clear();
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        unregisterReceiver(privacy);
        if (dialog != null) dialog.dismiss();
        if (RULES.equals(screen) && IslandHub.previewing()) IslandHub.stopPreview();
        if (center != null) center.clear();
        center = null;
        page.removeAllViews();
        super.onStop();
    }

    void show() {
        if (!safe()) {
            closePrivate();
            return;
        }
        page.removeAllViews();
        TextView heading = note(screen);
        heading.setTextSize(30);
        heading.setTextColor(Silk.INK);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setAccessibilityHeading(true);
        button("Back", this::finish);
        switch (screen) {
            case CENTER -> {
                center = new Center(this);
                center.show();
            }
            case TOOLS -> PanelTools.controls(this);
            case BATTERY -> PanelTools.battery(this);
            case MEDIA -> PanelTools.media(this);
            case RULES -> LiveRules.editor(this);
            case AUTO -> profiles();
            case STYLE -> LiveLook.editor(this);
            default -> {
                note(
                        "Assign these panels to a tap, double tap or hold under Controls and"
                            + " haptics. You can also open them here.");
                for (String name : new String[] {CENTER, TOOLS, MEDIA, BATTERY, RULES, AUTO, STYLE})
                    button(name, () -> open(this, name));
                toggle("Live progress from other apps", "live_progress");
                note(
                        "Include non-ongoing progress posts and recognize English status changes."
                            + " Only reported values are shown.");
                toggle("Travel and delivery details", "live_travel");
                toggle("Use custom activity rules", "live_rules");
                toggle("Quick controls in the idle tools card", "live_tools");
                toggle("Battery dashboard in the idle tools card", "live_battery");
                toggle("Notification actions in the center", "live_actions");
                toggle("Prefer promoted Live Updates on Android 16", "live_promoted");
            }
        }
    }

    int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    TextView note(String s) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(17);
        v.setTextColor(Silk.BODY);
        v.setPadding(0, dp(12), 0, dp(10));
        page.addView(v);
        return v;
    }

    Button button(String s, Runnable go) {
        Button b = new Button(this, null, 0, R.style.AccessButton);
        b.setText(s);
        b.setMinHeight(dp(48));
        b.setTextColor(Silk.LINK);
        Silk.press(b);
        b.setAllCaps(false);
        b.setSingleLine(false);
        b.setOnClickListener(
                v -> {
                    if (safe()) go.run();
                    else closePrivate();
                });
        page.addView(b, -1, -2);
        return b;
    }

    void toggle(String s, String key) {
        Switch b = new Switch(this);
        Silk.toggle(b, false);
        b.setText(s);
        b.setTextColor(Silk.INK);
        b.setMinHeight(dp(48));
        b.setChecked(prefs.getBoolean(key, false));
        b.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
        page.addView(b, -1, -2);
    }

    EditText input(String hint, String initial) {
        TextView label = note(hint);
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        label.setLabelFor(e.getId());
        e.setText(initial);
        e.setTextColor(Silk.INK);
        e.setMinHeight(dp(48));
        e.setSingleLine();
        e.setSaveEnabled(false);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setFilters(
                new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(160)});
        page.addView(e);
        return e;
    }

    void choose(String title, String[] list, java.util.function.IntConsumer onSelect) {
        present(
                new AlertDialog.Builder(this)
                        .setTitle(title)
                        .setItems(
                                list,
                                (d, i) -> {
                                    if (safe()) onSelect.accept(i);
                                }));
    }

    void present(AlertDialog.Builder builder) {
        dialog = builder.setNegativeButton(android.R.string.cancel, null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(
                d -> {
                    if (dialog == d) dialog = null;
                });
        dialog.show();
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void apps(java.util.function.Consumer<String> use) {
        var pm = getPackageManager();
        var apps = new TreeMap<String, String>();
        for (var r :
                pm.queryIntentActivities(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String pkg = r.activityInfo.packageName;
            apps.put(r.loadLabel(pm) + " · " + pkg, pkg);
        }
        String[] names = apps.keySet().toArray(new String[0]);
        choose("Select application", names, i -> use.accept(apps.get(names[i])));
    }
}
