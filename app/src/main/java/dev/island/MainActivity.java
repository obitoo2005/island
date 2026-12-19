package dev.island;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.widget.ScrollView;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import dev.island.events.IslandListener;

public final class MainActivity extends Activity {
    /** Starts the sample activities, for example from {@code adb shell am start --ez preview true}. */
    public static final String EXTRA_PREVIEW = "preview";

    private SharedPreferences preferences;
    private ComponentName listener;
    private Switch enabled;
    private Switch idle;
    private Button islandAccess;
    private Button notificationAccess;
    private TextView state;
    private ScrollView page;
    private View guide;
    private Button nextAccess;
    private SilkPreview preview;
    private int lastStep = -1;
    private int retries;
    private ValueAnimator pulse;
    private final Runnable refreshState = this::refresh;
    private final Runnable previewState = () -> ((Button) findViewById(R.id.sample))
            .setText(IslandHub.previewing() ? R.string.stop_preview : R.string.try_sample);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Compat.edgeToEdge(getWindow());
        page = (ScrollView) getLayoutInflater().inflate(R.layout.activity_main, new android.widget.LinearLayout(this), false);
        Silk.mount(this, page, 0);
        preview = SilkPreview.home(this, findViewById(R.id.hero));

        listener = new ComponentName(this, IslandListener.class);
        preferences = getSharedPreferences("island", MODE_PRIVATE);
        // Keep the previous default for existing users who never touched notification settings.
        if (!preferences.contains("mode") && !preferences.getBoolean("welcomed", false)) {
            preferences.edit().putInt("mode", 2).apply();
        }
        enabled = findViewById(R.id.enabled);
        idle = findViewById(R.id.idle);
        islandAccess = findViewById(R.id.island_access);
        notificationAccess = findViewById(R.id.listener_access);
        state = findViewById(R.id.state);

        // A wide camera cutout can put the approved idle pill below the status bar.
        // Move only the app heading, borrowing space from the decorative artwork.
        int artworkHeight = preview.getLayoutParams().height;
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            int clearance = 0;
            if (enabled.isChecked() && idle.isChecked() && IslandService.isEnabled(this)) {
                IslandFit fit = IslandConfig.fit(this);
                float shift = IslandConfig.position(preferences, "shape_y", -16, 32);
                float density = getResources().getDisplayMetrics().density;
                int bottom = Math.round((Math.max(0, fit.top + shift) + fit.height) * density);
                clearance = Math.max(0, bottom - Compat.barsAndCutout(insets).top);
            }
            if (view.getPaddingTop() != clearance) {
                view.setPadding(0, clearance, 0, 0);
                android.view.ViewGroup.LayoutParams layout = preview.getLayoutParams();
                layout.height = Math.max(Silk.dp(this, 235), artworkHeight - clearance);
                preview.setLayoutParams(layout);
            }
            return insets;
        });

        guide = findViewById(R.id.guide);
        nextAccess = findViewById(R.id.next_access);
        Silk.toggle(enabled, true);
        Silk.toggle(idle, false);
        Button manage = findViewById(R.id.manage);
        findViewById(R.id.access_status).setOnClickListener(v -> manage.performClick());
        View permissions = findViewById(R.id.permissions);
        manage.setOnClickListener(v -> {
            boolean open = permissions.getVisibility() != View.VISIBLE;
            manage.setText(open ? R.string.hide_access : R.string.manage_access);
            Silk.disclose(permissions, open);
            if (open) reveal(permissions, notificationAccess);
        });
        findViewById(R.id.alert_access).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        });

        enabled.setChecked(preferences.getBoolean("enabled", false));
        enabled.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean("enabled", checked).apply();
            retries = 0;
            if (!checked) Samples.stop();
            refresh();
        });
        idle.setChecked(preferences.getBoolean("idle", IslandConfig.cameraCutout(this) != null));
        idle.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean("idle", checked).apply();
            IslandHub.refresh();
            refresh();
        });
        View.OnClickListener openDrawing = view -> openSettings(
                new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                        .putExtra(Intent.EXTRA_COMPONENT_NAME,
                                new ComponentName(this, IslandService.class).flattenToString()),
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        islandAccess.setOnClickListener(openDrawing);
        View.OnClickListener openListener = view -> openSettings(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()),
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        notificationAccess.setOnClickListener(openListener);
        nextAccess.setOnClickListener(view -> {
            if (lastStep == 2) openDrawing.onClick(view);
            else if (lastStep == 3) openListener.onClick(view);
        });
        findViewById(R.id.sample).setOnClickListener(view -> {
            if (IslandHub.previewing()) Samples.stop();
            else startActivity(new Intent(this, SettingsActivity.class).putExtra("screen", "STUDIO"));
        });
        findViewById(R.id.about).setOnClickListener(view ->
                startActivity(new Intent(this, AboutActivity.class)));
        Silk.press(nextAccess);
        Silk.press(findViewById(R.id.about));
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        if (intent != null && intent.hasExtra(EXTRA_PREVIEW)) {
            boolean start = intent.getBooleanExtra(EXTRA_PREVIEW, false);
            intent.removeExtra(EXTRA_PREVIEW);
            if (start) {
                startPreview();
            } else {
                Samples.stop();
            }
        }
    }

    private void openSettings(Intent detail, Intent list) {
        try {
            startActivity(detail);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            try {
                startActivity(list);
            } catch (ActivityNotFoundException | SecurityException missing) {
                Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        preview.refresh();
        retries = 0;
        IslandHub.observePreview(previewState, true);
        previewState.run();
        preferences.registerOnSharedPreferenceChangeListener(privacyChange);
        // A listener bound before Android grants media access can use up its retries, for
        // example after a reinstall on Android 10. Coming back from Settings retries music.
        if (IslandListener.connected() && !IslandListener.mediaConnected()) {
            IslandListener.retryConnections(this);
        }
        refresh();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener privacyChange = (prefs, key) -> {
        if (PrivacySchedule.affects(key)) refresh();
    };

    @Override protected void onPause() {
        IslandHub.observePreview(previewState, false);
        preferences.unregisterOnSharedPreferenceChangeListener(privacyChange);
        state.removeCallbacks(refreshState);
        if (pulse != null) pulse.cancel();
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        refresh();
    }

    private void refresh() {
        state.removeCallbacks(refreshState);
        Editions.invalidate();
        boolean on = enabled.isChecked();
        boolean canDraw = IslandService.isEnabled(this);
        page.requestApplyInsets();
        boolean canRead = getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(listener);
        islandAccess.setText(canDraw ? R.string.island_manage : R.string.island_grant);
        notificationAccess.setText(canRead ? R.string.listener_manage : R.string.listener_grant);
        boolean needsAlerts = Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        findViewById(R.id.alerts).setVisibility(needsAlerts ? View.VISIBLE : View.GONE);

        boolean ready = on && canDraw && canRead && IslandHub.connected() && IslandListener.connected();
        int step = !on ? 1 : !canDraw ? 2 : !canRead ? 3 : 0;
        boolean guiding = step == 2 || step == 3;
        int message = R.string.state_off;
        if (on) {
            if (canRead && !IslandListener.connected() && retries == 0) IslandListener.reconnect(this);
            if (step == 2) message = R.string.state_draw;
            else if (step == 3) message = R.string.state_listen;
            else if (ready && Editions.yielding(this)) message = R.string.state_yielding;
            else if (ready && preferences.getBoolean("game_mode", false)) message = R.string.why_game;
            else if (ready && IslandConfig.scheduled(preferences)) message = R.string.active_schedule;
            else if (ready && IslandConfig.privateSharing(this)) message = R.string.sharing_private;
            else if (ready) message = idle.isChecked() ? R.string.state_ready : R.string.state_hidden;
            else message = retries < 12 ? R.string.state_connecting : R.string.state_paused;
        }
        if (!state.getText().toString().equals(getString(message))) state.setText(message);
        enabled.setText(on ? "Island active" : "Enable island");
        ((TextView) findViewById(R.id.access_status)).setText(canRead && canDraw ? "All set" :
                canRead || canDraw ? "1 of 2" : "0 of 2");
        ((Button) findViewById(R.id.manage)).setText(findViewById(R.id.permissions).isShown()
                ? R.string.hide_access : R.string.manage_access);
        state.setVisibility(message == R.string.state_ready || message == R.string.state_hidden
                ? View.GONE : View.VISIBLE);
        findViewById(R.id.sample).setVisibility(ready ? View.VISIBLE : View.GONE);
        if (lastStep != step) {
            lastStep = step;
            Silk.disclose(guide, guiding);
            if (guiding) showStep(step == 2);
            else if (on && Silk.motion(this)) page.smoothScrollTo(0, 0);
            else if (on) page.scrollTo(0, 0);
        }
        if (ready && !preferences.getBoolean("welcomed", false)) {
            preferences.edit().putBoolean("welcomed", true).apply();
            IslandHub.welcome();
        }
        if (on && step == 0 && !ready && retries++ < 12) {
            state.postDelayed(refreshState, 500);
        }
        if (retries <= 1) IslandListener.refreshIfConnected();
    }

    private void showStep(boolean draw) {
        ((TextView) findViewById(R.id.step)).setText(draw ? R.string.step_draw : R.string.step_listen);
        ((TextView) findViewById(R.id.guide_title)).setText(draw ? R.string.title_draw : R.string.title_listen);
        ((TextView) findViewById(R.id.guide_hint)).setText(draw ? R.string.hint_draw : R.string.hint_listen);
        ((TextView) findViewById(R.id.guide_detail)).setText(draw ? R.string.action_draw : R.string.action_listen);
        nextAccess.setText(draw ? R.string.island_grant : R.string.listener_grant);
        reveal(guide, nextAccess);
        if (pulse != null) pulse.cancel();
        if (!Silk.motion(this)) return;
        GradientDrawable background = (GradientDrawable) guide.getBackground().mutate();
        int stroke = Math.max(1, Math.round(getResources().getDisplayMetrics().density));
        pulse = ValueAnimator.ofArgb(Silk.BLUSH, Silk.RED, Silk.BLUSH);
        pulse.setDuration(1100);
        pulse.setRepeatCount(1);
        pulse.addUpdateListener(v -> background.setStroke(stroke, (int) v.getAnimatedValue()));
        pulse.start();
    }

    // Scroll only far enough to reveal the next action, even with a large system font.
    private void reveal(View card, View action) {
        page.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                page.getViewTreeObserver().removeOnPreDrawListener(this);
                if (!card.isShown()) return true;
                Rect area = new Rect();
                card.getDrawingRect(area);
                page.offsetDescendantRectToMyCoords(card, area);
                int height = page.getHeight() - page.getPaddingBottom() - page.getPaddingTop();
                if (area.height() > height) {
                    action.getDrawingRect(area);
                    page.offsetDescendantRectToMyCoords(action, area);
                }
                int top = page.getScrollY() + page.getPaddingTop();
                int delta = area.top < top ? area.top - top : Math.max(0, area.bottom - top - height);
                if (delta != 0) {
                    if (Silk.motion(MainActivity.this)) page.smoothScrollBy(0, delta);
                    else page.scrollBy(0, delta);
                }
                return true;
            }
        });
    }

    private void startPreview() {
        if (IslandConfig.privateSharing(this)) {
            Toast.makeText(this, R.string.preview_private, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!enabled.isChecked()) {
            Toast.makeText(this, R.string.preview_disabled, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!IslandService.isEnabled(this) || !IslandHub.connected()) {
            Toast.makeText(this, R.string.use_access, Toast.LENGTH_LONG).show();
            islandAccess.performClick();
            return;
        }
        Samples.start(this);
        if (IslandHub.previewing()) Toast.makeText(this, R.string.sample_started, Toast.LENGTH_SHORT).show();
    }
}
