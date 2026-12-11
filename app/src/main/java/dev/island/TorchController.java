package dev.island;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import dev.island.ui.TorchLevel;

/**
 * Owns the hardware torch state and publishes it to the island (Spec §4.2, iOS 27 beam dots).
 *
 * <p>API 33+ devices that report {@code FLASH_INFO_STRENGTH_MAXIMUM_LEVEL > 1} use
 * {@link CameraManager#turnOnTorchWithStrengthLevel(String, int)} and receive live level updates
 * through {@link CameraManager.TorchCallback#onTorchStrengthLevelChanged}. Android 12–12L fall back
 * to plain {@link CameraManager#setTorchMode(String, boolean)} on/off. No CAMERA permission is
 * requested or needed for torch mode; OEM security exceptions are swallowed so the rest of the
 * island keeps working.</p>
 */
public final class TorchController {
    public interface Listener {
        void onTorchChanged(boolean available, boolean on, int level, int maxLevel);
    }

    /** Process-wide cache shared with the settings flashlight button. */
    private static volatile String sCameraId;
    private static volatile int sMaxLevel = 1;
    private static volatile int sDefaultLevel = 1;
    private static volatile int sLevel = 1;
    private static volatile boolean sOn;

    private final CameraManager cameras;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String cameraId, boolean enabled) {
            if (!watching || !matches(cameraId)) {
                return;
            }
            on = enabled;
            if (enabled && Build.VERSION.SDK_INT >= 33) {
                try {
                    level = TorchLevel.clamp(cameras.getTorchStrengthLevel(cameraId), maxLevel);
                } catch (CameraAccessException | RuntimeException ignored) {
                    // Keep the last known level.
                }
            }
            publish();
        }

        @Override
        public void onTorchModeUnavailable(String cameraId) {
            if (!watching || !matches(cameraId)) {
                return;
            }
            on = false;
            publish();
        }

        @Override
        public void onTorchStrengthLevelChanged(String cameraId, int newStrengthLevel) {
            if (!watching || !matches(cameraId)) {
                return;
            }
            level = TorchLevel.clamp(newStrengthLevel, maxLevel);
            on = true;
            publish();
        }
    };

    private boolean watching;
    private String cameraId;
    private int maxLevel = 1;
    private int defaultLevel = 1;
    private int level = 1;
    private boolean on;

    public TorchController(Context context, Listener listener) {
        this.cameras = context.getSystemService(CameraManager.class);
        this.listener = listener;
    }

    public void setWatching(boolean active) {
        if (watching == active) {
            return;
        }
        watching = active;
        if (!active) {
            if (cameras != null && cameraId != null) {
                try {
                    cameras.unregisterTorchCallback(callback);
                } catch (RuntimeException ignored) {
                    // Camera service unavailable during teardown.
                }
            }
            return;
        }
        resolveCamera();
        if (cameraId == null) {
            listener.onTorchChanged(false, false, 1, 1);
            return;
        }
        // Another part of the app (the settings button) may already know the state.
        on = sOn && cameraId.equals(sCameraId);
        if (on) {
            level = TorchLevel.clamp(sLevel, maxLevel);
        } else {
            level = defaultLevel;
        }
        if (cameras != null) {
            try {
                cameras.registerTorchCallback(callback, main);
            } catch (RuntimeException ignored) {
                // Camera service unavailable; keep the last known state.
            }
        }
        publish();
    }

    public String cameraId() {
        return cameraId;
    }

    public void toggle() {
        setEnabled(!on);
    }

    public void setEnabled(boolean enabled) {
        if (cameraId == null) {
            return;
        }
        try {
            if (!enabled) {
                cameras.setTorchMode(cameraId, false);
            } else if (Build.VERSION.SDK_INT >= 33 && maxLevel > 1) {
                cameras.turnOnTorchWithStrengthLevel(cameraId, TorchLevel.clamp(level, maxLevel));
            } else {
                cameras.setTorchMode(cameraId, true);
            }
            on = enabled;
            if (enabled) {
                level = TorchLevel.clamp(level, maxLevel);
            }
            publish();
        } catch (CameraAccessException | RuntimeException ignored) {
            // Some OEM camera stacks reject torch mode without CAMERA permission.
        }
    }

    /** Called live while the expanded slider is dragged and once more on release. */
    public void setLevel(int requested) {
        if (cameraId == null) {
            return;
        }
        int next = TorchLevel.clamp(requested, maxLevel);
        if (on && next == level) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 33 && maxLevel > 1) {
                cameras.turnOnTorchWithStrengthLevel(cameraId, next);
            } else if (!on) {
                cameras.setTorchMode(cameraId, true);
            }
            level = next;
            on = true;
            publish();
        } catch (CameraAccessException | RuntimeException ignored) {
            // Leave the last known state intact.
        }
    }

    private boolean matches(String id) {
        return cameraId != null && cameraId.equals(id);
    }

    private void publish() {
        sCameraId = cameraId;
        sMaxLevel = maxLevel;
        sDefaultLevel = defaultLevel;
        sLevel = level;
        sOn = on;
        listener.onTorchChanged(cameraId != null, on, level, maxLevel);
    }

    private void resolveCamera() {
        if (cameraId != null || cameras == null) {
            return;
        }
        try {
            String fallback = null;
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics characteristics = cameras.getCameraCharacteristics(id);
                Boolean flash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash == null || !flash) {
                    continue;
                }
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    adopt(id, characteristics);
                    return;
                }
                if (fallback == null) {
                    fallback = id;
                }
            }
            if (fallback != null) {
                adopt(fallback, cameras.getCameraCharacteristics(fallback));
            }
        } catch (CameraAccessException | RuntimeException ignored) {
            cameraId = null;
        }
    }

    private void adopt(String id, CameraCharacteristics characteristics) {
        cameraId = id;
        Integer maximum = Build.VERSION.SDK_INT >= 33
                ? characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) : null;
        maxLevel = maximum == null ? 1 : Math.max(1, maximum);
        Integer fallback = Build.VERSION.SDK_INT >= 33
                ? characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) : null;
        defaultLevel = fallback == null ? Math.max(1, maxLevel / 2)
                : TorchLevel.clamp(fallback, maxLevel);
        level = defaultLevel;
        sCameraId = id;
        sMaxLevel = maxLevel;
        sDefaultLevel = defaultLevel;
    }

    /** Settings entry point: toggles the rear torch without needing the listener to be bound. */
    public static void toggle(Context context) {
        CameraManager manager = context.getSystemService(CameraManager.class);
        if (manager == null) {
            return;
        }
        String id = sCameraId;
        int maximum = sMaxLevel;
        int defaultLevel = sDefaultLevel;
        int level = sLevel;
        if (id == null) {
            try {
                for (String candidate : manager.getCameraIdList()) {
                    CameraCharacteristics characteristics = manager.getCameraCharacteristics(candidate);
                    Boolean flash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                    if (flash != null && flash && facing != null
                            && facing == CameraCharacteristics.LENS_FACING_BACK) {
                        id = candidate;
                        Integer max = Build.VERSION.SDK_INT >= 33
                                ? characteristics.get(
                                        CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) : null;
                        Integer def = Build.VERSION.SDK_INT >= 33
                                ? characteristics.get(
                                        CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) : null;
                        maximum = max == null ? 1 : Math.max(1, max);
                        defaultLevel = def == null ? Math.max(1, maximum / 2)
                                : TorchLevel.clamp(def, maximum);
                        break;
                    }
                }
            } catch (CameraAccessException | RuntimeException ignored) {
                return;
            }
        }
        if (id == null) {
            return;
        }
        boolean enable = !(sOn && id.equals(sCameraId));
        try {
            if (!enable) {
                manager.setTorchMode(id, false);
            } else if (Build.VERSION.SDK_INT >= 33 && maximum > 1) {
                manager.turnOnTorchWithStrengthLevel(id,
                        TorchLevel.clamp(level <= 0 ? defaultLevel : level, maximum));
            } else {
                manager.setTorchMode(id, true);
            }
            sCameraId = id;
            sMaxLevel = maximum;
            sDefaultLevel = defaultLevel;
            sLevel = level <= 0 ? defaultLevel : level;
            sOn = enable;
        } catch (CameraAccessException | RuntimeException ignored) {
            // Ignore unavailable torch hardware.
        }
    }

    public static boolean isOn() {
        return sOn;
    }
}
