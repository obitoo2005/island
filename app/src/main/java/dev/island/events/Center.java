package dev.island.events;

import android.app.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.text.*;
import android.widget.*;

import dev.island.*;

import java.util.*;

/** No archive. Only the visible screen owns rows, and every operation reads its source again. */
final class Center {
    private final LivePanel p;
    private EditText query;
    private LinearLayout rows;
    private boolean cleared;
    private String expanded;
    private int filter;
    private final Runnable update = this::refresh;

    Center(LivePanel panel) {
        p = panel;
    }

    void show() {
        query = p.input("Search active notifications", "");
        String[] choices = {"All notifications", "Messages", "Other notifications", "Ongoing"};
        filterButton =
                p.button(
                        choices[0],
                        () ->
                                p.choose(
                                        "Show",
                                        choices,
                                        i -> {
                                            filter = i;
                                            filterButton.setText(choices[i]);
                                            refresh();
                                        }));

        rows = p.column();
        p.page.addView(rows);
        query.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

                    public void onTextChanged(CharSequence s, int a, int b, int c) {}

                    public void afterTextChanged(Editable s) {
                        refresh();
                    }
                });
        refresh();
    }

    private Button filterButton;

    void clear() {
        cleared = true;
        rows.removeCallbacks(update);
        rows.removeAllViews();
        expanded = null;
        query.getText().clear();
        rows.removeAllViews();
    }

    void changed() {
        rows.removeCallbacks(update);
        rows.postOnAnimation(update);
    }

    private List<StatusBarNotification> snapshot(IslandListener l, String key) {
        List<StatusBarNotification> result = new ArrayList<>();
        if (l == null || l != IslandListener.available()) return result;
        try {
            var posts =
                    key == null
                            ? l.getActiveNotifications()
                            : l.getActiveNotifications(new String[] {key});
            if (posts != null) for (var s : posts) if (s != null && l.allowed(s)) result.add(s);
        } catch (RuntimeException unavailable) {
            result.clear();
        }
        return result;
    }

    void refresh() {
        rows.removeAllViews();
        if (cleared || !p.safe()) return;
        LinearLayout page = p.page;
        p.page = rows;
        try {
            IslandListener l = IslandListener.available();
            if (l == null) {
                p.note("Enable Andronymic and grant notification access to view current posts.");
                return;
            }
            String search = query.getText().toString().trim().toLowerCase(Locale.ROOT);
            Map<String, List<Row>> groups = new TreeMap<>();
            List<Row> clearable = new ArrayList<>();
            for (var s : snapshot(l, null)) {
                try {
                    Row r = new Row(l, s);
                    if (filter == 1 && !r.message
                            || filter == 2 && r.message
                            || filter == 3 && !s.isOngoing()) continue;
                    if (!(r.app + " " + r.title + " " + r.body)
                            .toLowerCase(Locale.ROOT)
                            .contains(search)) continue;
                    groups.computeIfAbsent(
                                    r.app + "\n" + s.getPackageName(), k -> new ArrayList<>())
                            .add(r);
                    if (s.isClearable() && !s.isOngoing()) clearable.add(r);
                } catch (RuntimeException malformed) {
                    /* Ignore a malformed parcel. */
                }
            }
            if (groups.isEmpty()) p.note("No matching active notifications");
            if (!clearable.isEmpty())
                p.button(
                        "Clear visible dismissible posts (" + clearable.size() + ")",
                        () ->
                                p.present(
                                        new AlertDialog.Builder(p)
                                                .setMessage(
                                                        "Dismiss these notifications in Android"
                                                            + " too?")
                                                .setPositiveButton(
                                                        "Dismiss",
                                                        (d, w) -> {
                                                            for (Row r : clearable) r.dismiss();
                                                            changed();
                                                        })));
            for (var group : groups.values()) {
                group.sort(
                        Comparator.comparing((Row r) -> r.thread).thenComparingLong(r -> -r.time));
                Row first = group.get(0);
                TextView app = p.note(first.app + " · " + group.size());
                app.setAccessibilityHeading(true);
                var icon = l.appIcon(first.pkg);
                if (icon != null) {
                    if (icon.getConstantState() != null)
                        icon = icon.getConstantState().newDrawable().mutate();
                    icon.setBounds(0, 0, p.dp(28), p.dp(28));
                    app.setCompoundDrawablesRelative(icon, null, null, null);
                    app.setCompoundDrawablePadding(p.dp(10));
                }
                String last = "";
                for (Row row : group) {
                    if (!last.equals(row.thread) && !row.thread.isEmpty()) p.note(row.thread);
                    last = row.thread;
                    row.draw(l);
                }
            }
        } finally {
            p.page = page;
        }
    }

    private final class Row {
        final String key, pkg, app, thread, title, body;
        final boolean message, preview;
        final long time;
        final StatusBarNotification post;

        Row(IslandListener l, StatusBarNotification s) {
            post = s;
            key = s.getKey();
            pkg = s.getPackageName();
            time = s.getPostTime();
            app = l.appLabel(pkg);
            Notification n = s.getNotification();
            message = l.isMessage(s);
            preview = l.visibleText(pkg);
            String[] words = preview ? l.words(n) : new String[] {"Notification hidden", ""};
            title = l.hideSensitive(pkg, words[0]);
            body = l.hideSensitive(pkg, words[1]);
            thread =
                    message && preview
                            ? l.hideSensitive(
                                    pkg,
                                    Objects.toString(
                                            n.extras.getCharSequence(
                                                    Notification.EXTRA_CONVERSATION_TITLE),
                                            title))
                            : "";
        }

        StatusBarNotification fresh() {
            IslandListener l = IslandListener.available();
            for (var s : snapshot(l, key))
                if (s.getPostTime() == time
                        && key.equals(s.getKey())
                        && pkg.equals(s.getPackageName())
                        && l.signature(s.getNotification())
                                .equals(l.signature(post.getNotification()))
                        && preview == l.visibleText(pkg)) return s;
            return null;
        }

        void dismiss() {
            var s = fresh();
            if (s != null && s.isClearable() && !s.isOngoing()) {
                try {
                    IslandListener.available().cancelNotification(key);
                } catch (RuntimeException ignored) {
                }
            }
        }

        void draw(IslandListener l) {
            Notification n = post.getNotification();
            boolean open = key.equals(expanded);
            String timestamp =
                    android.text.format.DateUtils.getRelativeTimeSpanString(
                                    time, System.currentTimeMillis(), 60000)
                            .toString();
            p.button(
                    (open ? "Collapse · " : "Expand · ")
                            + (title.isEmpty() ? app : title)
                            + " · "
                            + timestamp,
                    () -> {
                        expanded = open ? null : key;
                        refresh();
                    });
            if (!open) return;
            if (!body.isEmpty()) p.note(body);
            if (preview) {
                String big =
                        Objects.toString(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT), "");
                if (!big.isEmpty() && !big.equals(body) && !message)
                    p.note(l.hideSensitive(pkg, big.substring(0, Math.min(3000, big.length()))));
            }
            if (n.contentIntent != null
                    || p.getPackageManager().getLaunchIntentForPackage(pkg) != null)
                p.button(
                        "Open " + app,
                        () -> {
                            var s = fresh();
                            if (s == null) {
                                changed();
                                return;
                            }
                            try {
                                PendingIntent target = s.getNotification().contentIntent;
                                if (target != null
                                        && pkg.equals(target.getCreatorPackage())
                                        && s.getUser().equals(target.getCreatorUserHandle())
                                        && target.equals(n.contentIntent)) target.send();
                                else
                                    p.startActivity(
                                            p.getPackageManager().getLaunchIntentForPackage(pkg));
                            } catch (Exception e) {
                                p.toast("App unavailable");
                            }
                        });
            if (message && preview && p.prefs.getBoolean("quick_replies", true)) {
                var reply = l.replyFor(post, l.signature(n));
                if (reply != null)
                    p.button(
                            "Reply",
                            () -> {
                                EditText text = new EditText(p);
                                text.setHint("Reply");
                                text.setSaveEnabled(false);
                                text.setImportantForAutofill(
                                        android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
                                text.setImeOptions(
                                        android.view.inputmethod.EditorInfo
                                                .IME_FLAG_NO_PERSONALIZED_LEARNING);
                                p.present(
                                        new AlertDialog.Builder(p)
                                                .setTitle("Reply to " + title)
                                                .setView(text)
                                                .setPositiveButton(
                                                        "Send",
                                                        (d, i) -> {
                                                            boolean ok =
                                                                    fresh() != null
                                                                            && reply.send(
                                                                                    text.getText()
                                                                                            .toString());
                                                            text.getText().clear();
                                                            p.toast(
                                                                    ok
                                                                            ? "Reply sent"
                                                                            : "Reply unavailable");
                                                        }));
                            });
            }
            if (preview && p.prefs.getBoolean("live_actions", false) && n.actions != null) {
                for (var a : n.actions)
                    if (valid(a)) {
                        String label = l.hideSensitive(pkg, a.title.toString());
                        p.button(
                                label,
                                () ->
                                        p.present(
                                                new AlertDialog.Builder(p)
                                                        .setTitle(app)
                                                        .setMessage(label + "?")
                                                        .setPositiveButton(
                                                                "Run", (d, i) -> execute(a))));
                    }
            }
            if (post.isClearable() && !post.isOngoing())
                p.button(
                        "Dismiss",
                        () -> {
                            dismiss();
                            changed();
                        });
        }

        boolean valid(Notification.Action a) {
            return a != null
                    && a.actionIntent != null
                    && a.title != null
                    && a.title.length() > 0
                    && a.getRemoteInputs() == null
                    && post.getUser().equals(a.actionIntent.getCreatorUserHandle())
                    && pkg.equals(a.actionIntent.getCreatorPackage())
                    && (!Compat.INTENT_DETAILS || !a.isAuthenticationRequired());
        }

        void execute(Notification.Action selected) {
            var s = fresh();
            if (s != null
                    && p.prefs.getBoolean("live_actions", false)
                    && s.getNotification().actions != null)
                for (var a : s.getNotification().actions)
                    if (valid(a)
                            && selected.actionIntent.equals(a.actionIntent)
                            && TextUtils.equals(selected.title, a.title)
                            && selected.getSemanticAction() == a.getSemanticAction()) {
                        try {
                            a.actionIntent.send();
                            return;
                        } catch (Exception ignored) {
                            break;
                        }
                    }
            p.toast("Action no longer available");
            changed();
        }
    }
}
