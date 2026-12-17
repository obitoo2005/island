package dev.island.events;

import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Handler;
import android.util.Log;

import dev.island.ui.Glyphs;
import dev.island.ui.IslandItem;

/**
 * Follows the flashlight and switches it. Turning the torch on and off needs no camera permission;
 * Android only asks for one to open the camera itself.
 */
final class Torch {
    private static final String TAG = "Island";

    private final CameraManager cameras;
    private final Handler handler;
    private final Runnable changed;
    private String cameraId;
    private int maxLevel = 1;
    private boolean on;
    private int level = 1;
    private boolean watching;

    private final CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String id, boolean enabled) {
            if (!id.equals(cameraId) || enabled == on) return;
            on = enabled;
            if (enabled) level = readLevel();
            changed.run();
        }

        @Override
        public void onTorchModeUnavailable(String id) {
            if (id.equals(cameraId) && on) {
                // Another app opened the camera, which turns the torch off.
                on = false;
                changed.run();
            }
        }

        @Override
        public void onTorchStrengthLevelChanged(String id, int newLevel) {
            if (id.equals(cameraId) && newLevel != level) {
                level = newLevel;
                changed.run();
            }
        }
    };

    Torch(CameraManager cameras, Handler handler, Runnable changed) {
        this.cameras = cameras;
        this.handler = handler;
        this.changed = changed;
        findCamera();
    }

    private void findCamera() {
        if (cameras == null) return;
        try {
            String fallback = null;
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics traits = cameras.getCameraCharacteristics(id);
                Boolean flash = traits.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash == null || !flash) continue;
                Integer facing = traits.get(CameraCharacteristics.LENS_FACING);
                if (fallback == null) fallback = id;
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    fallback = id;
                    break;
                }
            }
            cameraId = fallback;
            if (cameraId != null && Build.VERSION.SDK_INT >= 33) {
                Integer max = cameras.getCameraCharacteristics(cameraId)
                        .get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL);
                maxLevel = max == null ? 1 : Math.max(1, max);
            }
        } catch (CameraAccessException | RuntimeException unavailable) {
            cameraId = null;
        }
    }

    boolean available() {
        return cameraId != null;
    }

    boolean on() {
        return on;
    }

    void setWatching(boolean active) {
        if (cameras == null || cameraId == null || active == watching) return;
        watching = active;
        if (active) {
            cameras.registerTorchCallback(callback, handler);
        } else {
            cameras.unregisterTorchCallback(callback);
            on = false;
        }
    }

    void toggle() {
        set(!on);
    }

    void set(boolean enabled) {
        if (cameraId == null) return;
        try {
            cameras.setTorchMode(cameraId, enabled);
        } catch (CameraAccessException | RuntimeException busy) {
            Log.w(TAG, "Flashlight unavailable", busy);
        }
    }

    /** Steps the torch's strength up or down on phones that support it, Android 13 and later. */
    void step(int direction) {
        if (cameraId == null || maxLevel <= 1 || Build.VERSION.SDK_INT < 33) return;
        int stepSize = Math.max(1, maxLevel / 5);
        int next = Math.max(1, Math.min(maxLevel, level + direction * stepSize));
        if (next == level && on) return;
        try {
            cameras.turnOnTorchWithStrengthLevel(cameraId, next);
            level = next;
        } catch (CameraAccessException | RuntimeException busy) {
            Log.w(TAG, "Flashlight strength unavailable", busy);
        }
    }

    private int readLevel() {
        if (Build.VERSION.SDK_INT < 33 || maxLevel <= 1) return 1;
        try {
            return cameras.getTorchStrengthLevel(cameraId);
        } catch (CameraAccessException | RuntimeException unavailable) {
            return level;
        }
    }

    /** The live activity while the torch is on, or null. */
    IslandItem item() {
        if (!on) return null;
        boolean adjustable = maxLevel > 1 && Build.VERSION.SDK_INT >= 33;
        IslandItem.Builder item = new IslandItem.Builder("torch", IslandItem.TORCH)
                .title("Flashlight")
                .subtitle(adjustable ? Math.round(100f * level / maxLevel) + "%" : "On")
                .symbol(Glyphs.TORCH)
                .accent(0xffffd60a)
                .level(level)
                .total(adjustable ? maxLevel : 0)
                .open(this::toggle);
        item.action(new IslandItem.Action("Turn off", IslandItem.Action.TORCH, null, () -> set(false)));
        if (adjustable) {
            item.action(new IslandItem.Action("Dimmer", IslandItem.Action.DIMMER, null, () -> step(-1)));
            item.action(new IslandItem.Action("Brighter", IslandItem.Action.BRIGHTER, null, () -> step(1)));
        }
        return item.build();
    }
}
