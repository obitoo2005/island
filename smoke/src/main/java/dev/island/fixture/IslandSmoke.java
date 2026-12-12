package dev.island.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.util.concurrent.CompletableFuture;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * End-to-end test on an unlocked device where Island is turned on with both permissions. It runs in
 * the test APK's own process and touches only public behavior, so it works against any build.
 */
public final class IslandSmoke extends Instrumentation {
    private UiAutomation ui;
    private AudioManager audio;
    private int ringerMode = -1;
    private boolean virtualSensors;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        virtualSensors = arguments != null && "true".equals(arguments.getString("virtualSensors"))
                && ("ranchu".equals(android.os.Build.HARDWARE) || "goldfish".equals(android.os.Build.HARDWARE));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            // Keep Island's own accessibility service running while the test drives the device.
            ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            shell("input keyevent KEYCODE_HOME");

            TimerActivity.post(getContext());
            await("the timer to reach the island", () -> island(TimerActivity.TITLE) != null);
            Rect bounds = new Rect();
            island(TimerActivity.TITLE).getBoundsInScreen(bounds);
            int x = bounds.centerX();
            int y = bounds.centerY();
            shell("input swipe " + x + " " + y + " " + x + " " + y + " 700");
            await("touch and hold to expand the timer", () -> island("expanded") != null);
            shell("input swipe " + x + " " + (y + 120) + " " + x + " " + (y - 60) + " 120");
            await("a swipe up to collapse the island", () -> island("expanded") == null);
            shell("input tap " + x + " " + y);
            await("the tap to open the posting app", () -> find("Opened from Island") != null);
            if (virtualSensors) checkIndicators();
            shell("input keyevent KEYCODE_HOME");
            TimerActivity.clear(getContext());
            await("notification removal to clear the island", () -> island(TimerActivity.TITLE) == null);

            verifyMessage();

            // Switch between ring and vibrate, then put the user's mode back.
            audio = getContext().getSystemService(AudioManager.class);
            ringerMode = audio.getRingerMode();
            boolean ringing = ringerMode == AudioManager.RINGER_MODE_NORMAL;
            audio.setRingerMode(ringing ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
            await("the ringer change to reach the island", () -> island(ringing ? "Vibrate" : "Ring") != null);
            restoreRinger();
            String restored = ringing ? "Ring"
                    : ringerMode == AudioManager.RINGER_MODE_SILENT ? "Silent" : "Vibrate";
            await("the restored ringer mode to reach the island", () -> island(restored) != null);
            result.putString("stream", "\nPASS · timer controls, message swipe and tap, and ringer changes."
                    + (virtualSensors ? " Virtual mic and camera passed." : "") + "\n");
            code = Activity.RESULT_OK;
        } catch (Throwable failure) {
            result.putString("stream", "\nFAIL · " + android.util.Log.getStackTraceString(failure) + "\n");
        } finally {
            TimerActivity.clear(getContext());
            TimerActivity.clearMessage(getContext());
            restoreRinger();
            finish(code, result);
        }
    }

    // The emulator fixture never reads audio, starts a camera stream or writes media.
    private void checkIndicators() throws Exception {
        AudioRecord mic = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(16000)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).build();
        try {
            mic.startRecording();
            await("the orange indicator", () -> island("Microphone active") != null);
            CameraManager cameras = getContext().getSystemService(CameraManager.class);
            CompletableFuture<CameraDevice> opened = new CompletableFuture<>();
            cameras.openCamera(cameras.getCameraIdList()[0], getContext().getMainExecutor(),
                    new CameraDevice.StateCallback() {
                        @Override public void onOpened(CameraDevice c) { opened.complete(c); }
                        @Override public void onDisconnected(CameraDevice c) { c.close(); }
                        @Override public void onError(CameraDevice c, int error) {
                            c.close();
                            opened.completeExceptionally(new AssertionError("Camera error " + error));
                        }
                    });
            try (CameraDevice camera = opened.get(10, TimeUnit.SECONDS)) {
                await("camera priority", () -> island("Camera busy") != null && island("Microphone active") == null);
            }
            await("microphone after camera close", () -> island("Microphone active") != null);
        } finally {
            mic.release();
        }
        await("the timer without sensor status", () -> island(TimerActivity.TITLE) != null
                && island("Microphone active") == null && island("Camera busy") == null);
    }

    private void verifyMessage() throws Exception {
        TimerActivity.clearMessage(getContext());
        TimerActivity.message(getContext(), TimerActivity.MESSAGE, false);
        Rect bounds = messageBounds();
        int x = bounds.centerX();
        shell("input swipe " + x + " " + bounds.centerY() + " " + x + " " + bounds.top + " 120");
        await("a swipe up to dismiss the message card", 1_500,
                () -> island(TimerActivity.MESSAGE) == null);
        if (!TimerActivity.hasMessage(getContext())) {
            throw new AssertionError("Dismissing the message card removed the notification");
        }

        TimerActivity.message(getContext(), TimerActivity.MESSAGE, false);
        SystemClock.sleep(650);
        if (island(TimerActivity.MESSAGE) != null) {
            throw new AssertionError("An identical repost reopened the dismissed card");
        }
        TimerActivity.message(getContext(), TimerActivity.MESSAGE + " Updated", false);
        bounds = messageBounds();
        shell("input tap " + bounds.centerX() + " " + bounds.centerY());
        await("the message tap to open the posting app", () -> find("Opened from Island") != null);
        await("the opened message notification to clear", () -> !TimerActivity.hasMessage(getContext()));
        shell("input keyevent KEYCODE_HOME");
    }

    private Rect messageBounds() {
        await("the message to reach the island", () -> island(TimerActivity.MESSAGE) != null);
        Rect bounds = new Rect();
        island(TimerActivity.MESSAGE).getBoundsInScreen(bounds);
        return bounds;
    }

    private void restoreRinger() {
        if (audio != null && ringerMode >= 0 && audio.getRingerMode() != ringerMode) {
            audio.setRingerMode(ringerMode);
        }
    }

    private void shell(String command) throws Exception {
        try (InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command))) {
            byte[] buffer = new byte[1024];
            while (stream.read(buffer) != -1) { /* wait for the shell command */ }
        }
    }

    /** The island's touch window describes the current activity in its content description. */
    private AccessibilityNodeInfo island(String text) {
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null) continue;
            CharSequence description = root.getContentDescription();
            if (description != null && description.toString().contains(text)) return root;
        }
        return null;
    }

    private AccessibilityNodeInfo find(String text) {
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null) continue;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(text)) {
                if (node.isVisibleToUser()) return node;
            }
        }
        return null;
    }

    private static void await(String step, BooleanSupplier complete) {
        await(step, TimeUnit.SECONDS.toMillis(10), complete);
    }

    private static void await(String step, long timeoutMs, BooleanSupplier complete) {
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        while (!complete.getAsBoolean()) {
            if (SystemClock.elapsedRealtime() >= end) throw new AssertionError("Timed out waiting for " + step);
            SystemClock.sleep(100);
        }
    }
}
