package dev.island.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Observes public status signals only. No capture sessions, device opens or polling.
 * Callbacks and state transitions run on the main thread. Discard late events after teardown.
 */
final class SensorIndicators {
    private final Context context;
    private final Handler main;
    private final Runnable changed;
    private final CameraManager cameras;
    private final AudioManager audio;
    private final Set<String> busy = new HashSet<>();
    private Watch watch;
    private int current;

    SensorIndicators(Context context, Handler main, Runnable changed) {
        this.context = context;
        this.main = main;
        this.changed = changed;
        cameras = context.getSystemService(CameraManager.class);
        audio = context.getSystemService(AudioManager.class);
    }

    int current() { return current; }

    void setWatching(boolean active) {
        if (active == (watch != null)) return;
        if (active) {
            watch = new Watch();
            watch.start();
        } else {
            Watch old = watch;
            watch = null;
            old.stop();
            current = PrivacyDot.NONE;
            busy.clear();
        }
    }

    private final class Watch extends CameraManager.AvailabilityCallback {
        private boolean recording, cellular, muted;
        private boolean cameraRegistered, audioRegistered, modeRegistered, receiverRegistered;

        private final AudioManager.AudioRecordingCallback recordings = new AudioManager.AudioRecordingCallback() {
            @Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                if (watch != Watch.this) return;
                recording = microphoneSource(configs);
                update();
            }
        };
        // Android 12 audio mode listener. Created only where the interface exists.
        private AudioManager.OnModeChangedListener mode;
        // Android 10 and 11 report call state instead. Uses no permission for the state alone.
        private PhoneStateListener calls;
        private final BroadcastReceiver mute = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                if (watch == Watch.this) update();
            }
        };

        void start() {
            if (cameras != null) {
                try {
                    cameras.registerAvailabilityCallback(this, main);
                    cameraRegistered = true;
                } catch (RuntimeException ignored) { /* Optional on restricted devices. */ }
            }
            if (audio == null) return;
            try {
                audio.registerAudioRecordingCallback(recordings, main);
                audioRegistered = true;
                recording = microphoneSource(audio.getActiveRecordingConfigurations());
            } catch (RuntimeException ignored) { /* Recording state can be restricted. */ }
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    mode = value -> {
                        if (watch != this) return;
                        cellular = value == AudioManager.MODE_IN_CALL;
                        update();
                    };
                    audio.addOnModeChangedListener(context.getMainExecutor(), mode);
                    modeRegistered = true;
                    cellular = audio.getMode() == AudioManager.MODE_IN_CALL;
                } catch (RuntimeException ignored) { /* Keep the public recording callback. */ }
            } else {
                watchCalls();
            }
            try {
                IntentFilter filter = new IntentFilter(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED);
                if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(mute, filter, Context.RECEIVER_NOT_EXPORTED);
                else context.registerReceiver(mute, filter);
                receiverRegistered = true;
            } catch (RuntimeException ignored) { /* Recheck mute on the next audio event. */ }
            update();
        }

        @SuppressWarnings("deprecation")
        private void watchCalls() {
            TelephonyManager phone = context.getSystemService(TelephonyManager.class);
            if (phone == null) return;
            try {
                calls = new PhoneStateListener(context.getMainExecutor()) {
                    @Override public void onCallStateChanged(int state, String number) {
                        if (watch != Watch.this) return;
                        // Off hook covers dialing, active and held phone calls. Android 12 reports
                        // the same calls through the in-call audio mode. Exclude VoIP audio.
                        cellular = state == TelephonyManager.CALL_STATE_OFFHOOK
                                && audio.getMode() != AudioManager.MODE_IN_COMMUNICATION;
                        update();
                    }
                };
                // Android sends the current state first.
                phone.listen(calls, PhoneStateListener.LISTEN_CALL_STATE);
            } catch (RuntimeException ignored) {
                calls = null; // Keep the public recording callback.
            }
        }

        @Override public void onCameraUnavailable(String id) {
            if (watch != this) return;
            // Availability is a proxy. Ignore unplugged USB devices and unknown camera IDs.
            try {
                Integer lens = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (lens != null && (lens == CameraCharacteristics.LENS_FACING_FRONT
                        || lens == CameraCharacteristics.LENS_FACING_BACK) && busy.add(id)) update();
            } catch (RuntimeException | CameraAccessException ignored) {
                if (busy.remove(id)) update();
            }
        }

        @Override public void onCameraAvailable(String id) {
            if (watch == this && busy.remove(id)) update();
        }

        private void update() {
            try { muted = audio != null && audio.isMicrophoneMute(); }
            catch (RuntimeException unavailable) { muted = true; }
            int next = PrivacyDot.choose(recording, cellular, muted, !busy.isEmpty());
            if (next == current) return;
            current = next;
            main.removeCallbacks(changed);
            main.post(changed);
        }

        void stop() {
            main.removeCallbacks(changed);
            // Teardown each source independently, even if an OEM service is restarting.
            try { if (cameraRegistered) cameras.unregisterAvailabilityCallback(this); }
            catch (RuntimeException ignored) {}
            try { if (audioRegistered) audio.unregisterAudioRecordingCallback(recordings); }
            catch (RuntimeException ignored) {}
            try { if (modeRegistered && android.os.Build.VERSION.SDK_INT >= 31) audio.removeOnModeChangedListener(mode); }
            catch (RuntimeException ignored) {}
            try {
                if (calls != null) {
                    context.getSystemService(TelephonyManager.class).listen(calls, PhoneStateListener.LISTEN_NONE);
                }
            } catch (RuntimeException ignored) {}
            try { if (receiverRegistered) context.unregisterReceiver(mute); }
            catch (RuntimeException ignored) {}
        }
    }

    private static boolean microphoneSource(List<AudioRecordingConfiguration> configs) {
        for (AudioRecordingConfiguration config : configs) {
            if (config.isClientSilenced()) continue;
            switch (config.getClientAudioSource()) {
                case MediaRecorder.AudioSource.DEFAULT:
                case MediaRecorder.AudioSource.MIC:
                case MediaRecorder.AudioSource.CAMCORDER:
                case MediaRecorder.AudioSource.VOICE_RECOGNITION:
                case MediaRecorder.AudioSource.VOICE_COMMUNICATION:
                case MediaRecorder.AudioSource.VOICE_PERFORMANCE:
                case MediaRecorder.AudioSource.UNPROCESSED:
                    return true;
                default: // Ignore playback capture, remote submix and voice downlink.
            }
        }
        return false;
    }
}
