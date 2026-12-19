package dev.island;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputFilter;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Named profiles and user-selected documents share a strict, bounded and versioned format. */
final class ProfileManager {
    private static final int EXPORT = 700, IMPORT = 701;
    private static final int MAX_BYTES = 256 * 1024;
    private final Activity activity;
    private final LinearLayout card;
    private final SharedPreferences prefs, profiles;

    ProfileManager(Activity activity, LinearLayout card, SharedPreferences prefs) {
        this.activity = activity;
        this.card = card;
        this.prefs = prefs;
        profiles = activity.getSharedPreferences("profiles", Activity.MODE_PRIVATE);
    }

    void show() {
        card.removeAllViews();
        note(R.string.profiles_hint);
        button(activity.getString(R.string.profile_save), this::saveAs);
        heading(R.string.profiles_local);
        Set<String> names = new TreeSet<>(profiles.getAll().keySet());
        if (names.isEmpty()) note(R.string.profiles_empty);
        for (String name : names) button(name, () -> manage(name));
        heading(R.string.profile_transfer);
        note(R.string.profile_help);
        button(activity.getString(R.string.profile_export), () -> select(EXPORT));
        button(activity.getString(R.string.profile_import), () -> select(IMPORT));
    }

    private void select(int action) {
        Intent intent = new Intent(action == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
        if (action == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "Andronymic-settings.json");
        try { activity.startActivityForResult(intent, action); }
        catch (RuntimeException unavailable) { toast(R.string.profile_error); }
    }

    private void saveAs() {
        EditText field = new EditText(activity);
        field.setSingleLine();
        field.setHint(R.string.profile_name);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        Silk.sheet(activity).setTitle(R.string.profile_save).setView(field)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.save, (d, i) -> {
                    String name = field.getText().toString().trim();
                    if (name.isEmpty() || profiles.contains(name) || profiles.getAll().size() >= 20) {
                        toast(R.string.profile_limit);
                        return;
                    }
                    save(name);
                }).show();
    }

    private void save(String name) {
        try {
            String json = encode();
            if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IOException();
            profiles.edit().putString(name, json).apply();
            show();
            toast(R.string.profile_saved);
        } catch (IOException | RuntimeException failed) { toast(R.string.profile_error); }
    }

    private void manage(String name) {
        Silk.sheet(activity).setTitle(name).setItems(R.array.profile_actions, (dialog, index) -> {
            if (index == 0) {
                try { confirm(decode(profiles.getString(name, ""))); }
                catch (IOException | RuntimeException invalid) { toast(R.string.profile_invalid); }
                return;
            }
            boolean delete = index == 2;
            Silk.sheet(activity)
                    .setMessage(activity.getString(delete ? R.string.profile_delete_prompt : R.string.profile_overwrite, name))
                    .setPositiveButton(delete ? R.string.profile_delete : R.string.profile_replace, (d, i) -> {
                        if (delete) {
                            profiles.edit().remove(name).apply();
                            show();
                        } else save(name);
                    }).setNegativeButton(android.R.string.cancel, null).show();
        }).show();
    }

    void transfer(int action, Uri uri) {
        if ((action != EXPORT && action != IMPORT) || !"content".equals(uri.getScheme())) return;
        new Thread(() -> {
            try {
                if (action == EXPORT) {
                    byte[] bytes = encode().getBytes(StandardCharsets.UTF_8);
                    if (bytes.length > MAX_BYTES) throw new IOException();
                    try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException();
                        out.write(bytes);
                    }
                    activity.runOnUiThread(() -> toast(R.string.profile_exported));
                } else {
                    ByteArrayOutputStream data = new ByteArrayOutputStream();
                    try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        byte[] chunk = new byte[8192];
                        for (int n; (n = in.read(chunk)) > 0;) {
                            if (data.size() + n > MAX_BYTES) throw new IOException();
                            data.write(chunk, 0, n);
                        }
                    }
                    Map<String,Object> values = decode(data.toString("UTF-8"));
                    activity.runOnUiThread(() -> confirm(values));
                }
            } catch (IOException | RuntimeException error) {
                activity.runOnUiThread(() -> toast(action == IMPORT ? R.string.profile_invalid : R.string.profile_error));
            }
        }, "island-profile").start();
    }

    private String encode() throws IOException {
        Map<String,Object> data = new TreeMap<>(prefs.getAll());
        data.put("mode", IslandConfig.mode(prefs));
        StringWriter output = new StringWriter();
        try (JsonWriter json = new JsonWriter(output)) {
            json.setIndent("  ");
            json.beginObject().name("format").value("andronymic-1").name("settings").beginObject();
            for (Map.Entry<String,Object> entry : data.entrySet()) {
                Object value = entry.getValue();
                if (!ProfileSchema.allowed(entry.getKey(), value)) continue;
                json.name(entry.getKey());
                if (value instanceof Integer n) json.value(n);
                else if (value instanceof Boolean flag) json.value(flag);
                else if (value instanceof String text) json.value(text);
                else if (value instanceof Set<?> names) {
                    json.beginArray();
                    for (Object name : names) json.value((String) name);
                    json.endArray();
                }
            }
            json.endObject().endObject();
        }
        return output.toString();
    }

    static Map<String,Object> decode(String text) throws IOException {
        Map<String,Object> values = new TreeMap<>();
        boolean format = false, settings = false;
        try (JsonReader json = new JsonReader(new StringReader(text))) {
            json.beginObject();
            while (json.hasNext()) {
                String field = json.nextName();
                if ("format".equals(field) && !format && "andronymic-1".equals(json.nextString())) {
                    format = true;
                } else if ("settings".equals(field) && !settings) {
                    settings = true;
                    json.beginObject();
                    while (json.hasNext()) {
                        String key = json.nextName();
                        if (values.containsKey(key)) throw new IOException();
                        Object value = switch (json.peek()) {
                            case BOOLEAN -> json.nextBoolean();
                            case NUMBER -> Integer.parseInt(json.nextString());
                            case STRING -> json.nextString();
                            case BEGIN_ARRAY -> {
                                Set<String> apps = new HashSet<>();
                                json.beginArray();
                                while (json.hasNext()) {
                                    if (json.peek() != JsonToken.STRING) throw new IOException();
                                    apps.add(json.nextString());
                                }
                                json.endArray();
                                yield apps;
                            }
                            default -> throw new IOException();
                        };
                        if (!ProfileSchema.allowed(key, value)) throw new IOException();
                        values.put(key, value);
                    }
                    json.endObject();
                } else throw new IOException();
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT || !format || !settings || !values.containsKey("mode")
                    || values.getOrDefault(PrivacySchedule.START, PrivacySchedule.NIGHT)
                    .equals(values.getOrDefault(PrivacySchedule.END, PrivacySchedule.MORNING))) throw new IOException();
        }
        return values;
    }

    @SuppressWarnings("unchecked")
    private void confirm(Map<String,Object> values) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Silk.sheet(activity).setTitle(R.string.profile_apply).setMessage(R.string.profile_confirm)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.profile_apply_action, (d, i) -> {
                    Samples.stop();
                    prefs.edit().putBoolean("auto_enabled",false).apply();
                    SharedPreferences.Editor edit = prefs.edit();
                    prefs.getAll().forEach((k, v) -> {
                        if (ProfileSchema.allowed(k, v)) edit.remove(k);
                    });
                    values.forEach((key, value) -> {
                        if (value instanceof Integer n) edit.putInt(key, n);
                        else if (value instanceof String text) edit.putString(key, text);
                        else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
                        else if (value instanceof Set<?>) edit.putStringSet(key, (Set<String>) value);
                    });
                    edit.apply();
                    toast(R.string.profile_loaded);
                }).show();
    }

    private void note(int text) {
        TextView view = new TextView(activity, null, 0, R.style.Body);
        view.setText(text);
        card.addView(view);
        if (text == R.string.profiles_empty) Silk.enter(view);
    }

    private void heading(int text) {
        TextView view = new TextView(activity, null, 0, R.style.SectionTitle);
        view.setText(text);
        view.setAccessibilityHeading(true);
        view.setTextColor(Silk.LINK);
        card.addView(view);
    }

    private void button(String label, Runnable action) {
        Button button = new Button(activity, null, 0, R.style.AccessButton);
        button.setText(label);
        Silk.press(button);
        button.setOnClickListener(v -> action.run());
        card.addView(button);
    }

    private void toast(int message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
