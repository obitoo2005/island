package dev.island;

import android.content.Context;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks active camera and microphone usage via CameraManager.AvailabilityCallback and
 * AudioManager.AudioRecordingCallback to drive the island's green/orange privacy dots (Spec §7.2.5).
 */
public final class PrivacyMonitor {
    private final CameraManager cameras;
    private final AudioManager audio;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> activeCameras = new HashSet<>();
    private boolean watching;
    private boolean micActive;
    private String torchCameraId;

    private final CameraManager.AvailabilityCallback cameraCallback =
            new CameraManager.AvailabilityCallback() {
                @Override
                public void onCameraAvailable(String cameraId) {
                    if (!watching) {
                        return;
                    }
                    if (activeCameras.remove(cameraId)) {
                        changed.run();
                    }
                }

                @Override
                public void onCameraUnavailable(String cameraId) {
                    if (!watching) {
                        return;
                    }
                    if (activeCameras.add(cameraId)) {
                        changed.run();
                    }
                }
            };

    private final AudioManager.AudioRecordingCallback audioCallback =
            new AudioManager.AudioRecordingCallback() {
                @Override
                public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                    if (!watching) {
                        return;
                    }
                    boolean next = configs != null && !configs.isEmpty();
                    if (next != micActive) {
                        micActive = next;
                        changed.run();
                    }
                }
            };

    public PrivacyMonitor(Context context, Runnable changed) {
        cameras = context.getSystemService(CameraManager.class);
        audio = context.getSystemService(AudioManager.class);
        this.changed = changed;
    }

    public boolean cameraActive() {
        if (!watching) {
            return false;
        }
        for (String id : activeCameras) {
            if (!id.equals(torchCameraId)) {
                return true;
            }
        }
        return false;
    }

    /** The torch holds the camera open without capturing; exclude its id from the green dot. */
    public void setTorchCamera(String cameraId) {
        if (cameraId == null ? torchCameraId == null : cameraId.equals(torchCameraId)) {
            return;
        }
        boolean before = cameraActive();
        torchCameraId = cameraId;
        if (cameraActive() != before) {
            changed.run();
        }
    }

    public boolean micActive() {
        return watching && micActive;
    }

    public void setWatching(boolean active) {
        if (watching == active) {
            return;
        }
        watching = active;
        if (!active) {
            activeCameras.clear();
            micActive = false;
            if (cameras != null) {
                try {
                    cameras.unregisterAvailabilityCallback(cameraCallback);
                } catch (RuntimeException ignored) {
                    // Camera service unavailable during teardown.
                }
            }
            if (audio != null) {
                try {
                    audio.unregisterAudioRecordingCallback(audioCallback);
                } catch (RuntimeException ignored) {
                    // Audio service unavailable during teardown.
                }
            }
            return;
        }
        if (cameras != null) {
            try {
                cameras.registerAvailabilityCallback(cameraCallback, main);
            } catch (RuntimeException ignored) {
                // Device without camera service.
            }
        }
        if (audio != null) {
            try {
                List<AudioRecordingConfiguration> initial = audio.getActiveRecordingConfigurations();
                micActive = initial != null && !initial.isEmpty();
                audio.registerAudioRecordingCallback(audioCallback, main);
            } catch (RuntimeException ignored) {
                // Audio recording query unavailable.
            }
        }
    }
}
