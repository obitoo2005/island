package dev.island.events;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

import dev.island.R;
import dev.island.ui.IslandItem;
import dev.island.ui.Symbol;
import dev.island.ui.Symbols;

/** Shows the flashlight while it is on, with a button that turns it off. Needs no permission. */
final class Torch {
    private static final int YELLOW = 0xffffd60a;

    private final Context context;
    private final CameraManager cameras;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable changed;
    private String cameraId;
    private boolean on;
    private boolean watching;

    private final CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String id, boolean enabled) {
            if (!id.equals(cameraId) || enabled == on) return;
            on = enabled;
            changed.run();
        }

        @Override
        public void onTorchModeUnavailable(String id) {
            if (id.equals(cameraId) && on) {
                on = false;
                changed.run();
            }
        }
    };

    Torch(Context context, Runnable changed) {
        this.context = context;
        this.cameras = context.getSystemService(CameraManager.class);
        this.changed = changed;
        try {
            if (cameras != null) {
                for (String id : cameras.getCameraIdList()) {
                    Boolean flash = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (Boolean.TRUE.equals(flash)) {
                        cameraId = id;
                        break;
                    }
                }
            }
        } catch (CameraAccessException | RuntimeException unavailable) {
            cameraId = null;
        }
    }

    void setWatching(boolean active) {
        if (active == watching || cameras == null || cameraId == null) return;
        watching = active;
        if (active) {
            cameras.registerTorchCallback(callback, main);
        } else {
            cameras.unregisterTorchCallback(callback);
            on = false;
        }
    }

    IslandItem current() {
        if (!watching || !on) return null;
        IslandItem.Action off = new IslandItem.Action(context.getString(R.string.torch_off),
                IslandItem.Action.CANCEL, null, this::turnOff);
        return new IslandItem.Builder("torch", IslandItem.ACTIVITY)
                .title(context.getString(R.string.torch))
                .subtitle(context.getString(R.string.notice_on))
                .glyph(new Symbol(Symbols.TORCH))
                .accent(YELLOW)
                .open(this::turnOff)
                .action(off)
                .build();
    }

    boolean available() {
        return cameras != null && cameraId != null;
    }

    boolean on() {
        return on;
    }

    void toggle() {
        try {
            cameras.setTorchMode(cameraId, !on);
        } catch (CameraAccessException | RuntimeException ignored) {
            // The camera is busy.
        }
    }

    private void turnOff() {
        try {
            cameras.setTorchMode(cameraId, false);
        } catch (CameraAccessException | RuntimeException ignored) {
            // The camera is busy; the torch is already off then.
        }
    }
}
