package dev.island;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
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
    private final Runnable refreshState = this::refresh;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.activity_main);
        View page = findViewById(R.id.page);
        page.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            int maxWidth = Math.round(560 * getResources().getDisplayMetrics().density);
            int available = getWindowManager().getCurrentWindowMetrics().getBounds().width()
                    - insets.left - insets.right;
            int margin = Math.max(0, (available - maxWidth) / 2);
            view.setPadding(insets.left + margin, insets.top, insets.right + margin, insets.bottom);
            return windowInsets;
        });

        listener = new ComponentName(this, IslandListener.class);
        preferences = getSharedPreferences("island", MODE_PRIVATE);
        enabled = findViewById(R.id.enabled);
        idle = findViewById(R.id.idle);
        islandAccess = findViewById(R.id.island_access);
        notificationAccess = findViewById(R.id.listener_access);
        state = findViewById(R.id.state);

        enabled.setChecked(preferences.getBoolean("enabled", false));
        enabled.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean("enabled", checked).apply();
            if (checked && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                // Only used to say when Android has paused Island.
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            if (!checked) Samples.stop();
            refresh();
        });
        idle.setChecked(preferences.getBoolean("idle", hasCameraCutout()));
        idle.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean("idle", checked).apply();
            IslandHub.refresh();
        });
        islandAccess.setOnClickListener(view -> openSettings(
                new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                        .putExtra(Intent.EXTRA_COMPONENT_NAME,
                                new ComponentName(this, IslandService.class).flattenToString()),
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        notificationAccess.setOnClickListener(view -> openSettings(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()),
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        findViewById(R.id.sample).setOnClickListener(view -> startPreview());
        findViewById(R.id.customize).setOnClickListener(view ->
                startActivity(new Intent(this, SettingsActivity.class)));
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

    private boolean hasCameraCutout() {
        WindowInsets insets = getWindowManager().getCurrentWindowMetrics().getWindowInsets();
        DisplayCutout cutout = insets.getDisplayCutout();
        return cutout != null && !cutout.getBoundingRectTop().isEmpty();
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
        refresh();
        state.postDelayed(refreshState, 1800);
    }

    @Override protected void onPause() {
        state.removeCallbacks(refreshState);
        super.onPause();
    }

    private void refresh() {
        boolean canDraw = IslandService.isEnabled(this);
        boolean canRead = getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(listener);
        islandAccess.setText(canDraw ? R.string.island_manage : R.string.island_grant);
        notificationAccess.setText(canRead ? R.string.listener_manage : R.string.listener_grant);
        int message = R.string.state_off;
        if (enabled.isChecked()) {
            message = canDraw && canRead ? R.string.state_ready : R.string.state_access;
            if (canRead && !IslandListener.connected()) IslandListener.reconnect(this);
            if (canRead && canDraw && (!IslandHub.connected() || !IslandListener.connected())) {
                message = R.string.state_connecting;
            }
        }
        state.setText(message);
        IslandListener.refreshIfConnected();
    }

    private void startPreview() {
        if (!enabled.isChecked()) {
            Toast.makeText(this, "Enable Astra to use the preview", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!IslandService.isEnabled(this) || !IslandHub.connected()) {
            Toast.makeText(this, R.string.island_required, Toast.LENGTH_LONG).show();
            islandAccess.performClick();
            return;
        }
        Samples.start(this);
        Toast.makeText(this, R.string.sample_started, Toast.LENGTH_SHORT).show();
    }
}
