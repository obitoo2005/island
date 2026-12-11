package dev.island;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import dev.island.events.IslandListener;

public final class MainActivity extends Activity {
    /** Starts the sample activities, for example from {@code adb shell am start --ez preview true}. */
    public static final String EXTRA_PREVIEW = "preview";
    private static final int REQ_POST_NOTIFICATIONS = 1;
    private static final int REQ_BLUETOOTH_CONNECT = 2;

    private SharedPreferences preferences;
    private ComponentName listener;
    private Switch enabled;
    private Switch idle;
    private Switch privacyDots;
    private Switch hideFullscreen;
    private Switch notificationDrop;
    private Switch lockscreen;
    private Button islandAccess;
    private Button notificationAccess;
    private Button bluetoothAccess;
    private Button batteryAccess;
    private Button flashlight;
    private LinearLayout xiaomiCard;
    private Button xiaomiPopups;
    private Button overlayAccess;
    private TextView oemNotice;
    private TextView state;

    private SeekBar calXSeek;
    private SeekBar calYSeek;
    private SeekBar calWSeek;
    private SeekBar calRSeek;
    private TextView calXLabel;
    private TextView calYLabel;
    private TextView calWLabel;
    private TextView calRLabel;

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
        privacyDots = findViewById(R.id.privacy_dots);
        hideFullscreen = findViewById(R.id.hide_fullscreen);
        notificationDrop = findViewById(R.id.notification_drop);
        lockscreen = findViewById(R.id.lockscreen);
        islandAccess = findViewById(R.id.island_access);
        notificationAccess = findViewById(R.id.listener_access);
        bluetoothAccess = findViewById(R.id.bluetooth_access);
        batteryAccess = findViewById(R.id.battery_access);
        flashlight = findViewById(R.id.flashlight_toggle);
        xiaomiCard = findViewById(R.id.xiaomi_card);
        xiaomiPopups = findViewById(R.id.xiaomi_popups);
        overlayAccess = findViewById(R.id.overlay_access);
        oemNotice = findViewById(R.id.oem_notice);
        state = findViewById(R.id.state);

        enabled.setChecked(preferences.getBoolean("enabled", false));
        enabled.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean("enabled", checked).apply();
            if (checked && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS},
                        REQ_POST_NOTIFICATIONS);
            }
            refresh();
        });

        bindToggle(idle, "idle", hasCameraCutout(), true);
        bindToggle(privacyDots, "privacy_dots", true, false);
        bindToggle(hideFullscreen, "hide_in_fullscreen", true, true);
        bindToggle(notificationDrop, "notification_drop", false, false);
        bindToggle(lockscreen, "lockscreen", false, false);

        islandAccess.setOnClickListener(view -> openSettings(
                new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                        .putExtra(Intent.EXTRA_COMPONENT_NAME,
                                new ComponentName(this, IslandService.class).flattenToString()),
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        notificationAccess.setOnClickListener(view -> openSettings(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()),
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        bluetoothAccess.setOnClickListener(view -> requestBluetoothAccess());
        batteryAccess.setOnClickListener(view -> requestBatteryExemption());
        flashlight.setOnClickListener(view -> {
            TorchController.toggle(this);
            refresh();
        });
        xiaomiPopups.setOnClickListener(view -> openXiaomiPopupSettings());
        overlayAccess.setOnClickListener(view -> openSettings(
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.fromParts("package", getPackageName(), null)),
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)));
        if (isXiaomi()) {
            xiaomiCard.setVisibility(View.VISIBLE);
        }

        if (hasNativeOemPill()) {
            oemNotice.setVisibility(View.VISIBLE);
        }

        setupCalibration();
        findViewById(R.id.sample).setOnClickListener(view -> startPreview());
        handle(getIntent());
    }

    private void bindToggle(Switch toggle, String key, boolean def, boolean refreshHub) {
        toggle.setChecked(preferences.getBoolean(key, def));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(key, checked).apply();
            if (refreshHub) {
                IslandHub.refresh();
            }
            IslandListener.refreshIfConnected();
        });
    }

    private void setupCalibration() {
        calXSeek = findViewById(R.id.cal_x_seek);
        calYSeek = findViewById(R.id.cal_y_seek);
        calWSeek = findViewById(R.id.cal_w_seek);
        calRSeek = findViewById(R.id.cal_r_seek);
        calXLabel = findViewById(R.id.cal_x_label);
        calYLabel = findViewById(R.id.cal_y_label);
        calWLabel = findViewById(R.id.cal_w_label);
        calRLabel = findViewById(R.id.cal_r_label);

        bindSlider(calXSeek, calXLabel, R.string.cal_x, "cal_offset_x", 40);
        bindSlider(calYSeek, calYLabel, R.string.cal_y, "cal_offset_y", 20);
        bindSlider(calWSeek, calWLabel, R.string.cal_w, "cal_width", 30);
        bindSlider(calRSeek, calRLabel, R.string.cal_r, "cal_radius", 8);

        findViewById(R.id.cal_reset).setOnClickListener(v -> {
            preferences.edit()
                    .putFloat("cal_offset_x", 0f)
                    .putFloat("cal_offset_y", 0f)
                    .putFloat("cal_width", 0f)
                    .putFloat("cal_radius", 0f)
                    .apply();
            syncSlidersFromPrefs();
        });
        syncSlidersFromPrefs();
    }

    private void bindSlider(SeekBar bar, TextView label, int titleRes, String key, int zeroProgress) {
        String title = getString(titleRes);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int dp = progress - zeroProgress;
                label.setText(String.format(Locale.ROOT, "%s: %+d dp", title, dp));
                if (fromUser) {
                    preferences.edit().putFloat(key, dp).apply();
                }
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private void syncSlidersFromPrefs() {
        setSlider(calXSeek, calXLabel, R.string.cal_x, "cal_offset_x", 40);
        setSlider(calYSeek, calYLabel, R.string.cal_y, "cal_offset_y", 20);
        setSlider(calWSeek, calWLabel, R.string.cal_w, "cal_width", 30);
        setSlider(calRSeek, calRLabel, R.string.cal_r, "cal_radius", 8);
    }

    private void setSlider(SeekBar bar, TextView label, int titleRes, String key, int zeroProgress) {
        int dp = Math.round(preferences.getFloat(key, 0f));
        int progress = Math.max(0, Math.min(bar.getMax(), dp + zeroProgress));
        bar.setProgress(progress);
        label.setText(String.format(Locale.ROOT, "%s: %+d dp", getString(titleRes), progress - zeroProgress));
    }

    private static boolean hasNativeOemPill() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")
                || m.contains("oppo") || m.contains("oneplus") || m.contains("realme")
                || m.contains("vivo") || m.contains("iqoo");
    }

    /** HyperOS / MIUI need an extra background pop-up grant before overlays appear reliably. */
    private static boolean isXiaomi() {
        return "xiaomi".equalsIgnoreCase(Build.MANUFACTURER) || "xiaomi".equalsIgnoreCase(Build.BRAND)
                || "redmi".equalsIgnoreCase(Build.BRAND) || "poco".equalsIgnoreCase(Build.BRAND);
    }

    private void openXiaomiPopupSettings() {
        Intent modern = new Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter",
                        "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", getPackageName());
        try {
            startActivity(modern);
            return;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // Older MIUI builds use a different editor activity.
        }
        Intent legacy = new Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter",
                        "com.miui.permcenter.permissions.AppPermissionsEditorActivity")
                .putExtra("extra_pkgname", getPackageName());
        try {
            startActivity(legacy);
            return;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // Fall through to the standard app info page.
        }
        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)),
                new Intent(Settings.ACTION_SETTINGS));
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
        return cutout != null && !cutout.getBoundingRects().isEmpty();
    }

    private void requestBluetoothAccess() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                    new Intent(Settings.ACTION_SETTINGS));
            return;
        }
        requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, REQ_BLUETOOTH_CONNECT);
    }

    @SuppressLint("BatteryLife")
    private void requestBatteryExemption() {
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null && power.isIgnoringBatteryOptimizations(getPackageName())) {
            openSettings(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        openSettings(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.fromParts("package", getPackageName(), null)),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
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
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean canDraw = IslandService.isEnabled(this);
        boolean canRead = getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(listener);
        if (canRead) {
            IslandListener.ensureBound(this);
        }
        boolean canBt = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
        PowerManager power = getSystemService(PowerManager.class);
        boolean unrestricted = power != null && power.isIgnoringBatteryOptimizations(getPackageName());

        islandAccess.setText(canDraw ? R.string.island_manage : R.string.island_grant);
        notificationAccess.setText(canRead ? R.string.listener_manage : R.string.listener_grant);
        bluetoothAccess.setText(canBt ? R.string.bluetooth_manage : R.string.bluetooth_grant);
        batteryAccess.setText(unrestricted ? R.string.battery_manage : R.string.battery_grant);
        flashlight.setText(TorchController.isOn() ? R.string.flashlight_off : R.string.flashlight_on);
        if (xiaomiCard.getVisibility() == View.VISIBLE) {
            overlayAccess.setText(Settings.canDrawOverlays(this)
                    ? R.string.overlay_manage : R.string.overlay_grant);
        }

        int message = R.string.state_off;
        if (enabled.isChecked()) {
            message = canDraw && canRead ? R.string.state_ready : R.string.state_access;
        }
        state.setText(message);
        IslandListener.refreshIfConnected();
    }

    private void startPreview() {
        if (!IslandService.isEnabled(this) || !IslandHub.connected()) {
            Toast.makeText(this, R.string.island_required, Toast.LENGTH_LONG).show();
            islandAccess.performClick();
            return;
        }
        Samples.start(this);
        Toast.makeText(this, R.string.sample_started, Toast.LENGTH_SHORT).show();
    }
}
