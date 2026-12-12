package dev.island.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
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
            TimerActivity.clear(getContext());
            await("notification removal to clear the island", () -> island(TimerActivity.TITLE) == null);

            TimerActivity.progress(getContext(), true);
            await("unknown progress without a guessed percentage",
                    () -> island("Fixture download, in progress") != null);
            TimerActivity.progress(getContext(), false);
            await("real percentage after unknown progress", () -> island("Fixture download, 72%") != null);
            TimerActivity.clear(getContext());
            await("progress removal", () -> island("Fixture download") == null);
            if (virtualSensors) {
                verifyJourney();
                verifyPlayer();
            }
            shell("input keyevent KEYCODE_HOME");
            verifyMessage();
            if (virtualSensors) {
                verifyReply();
                verifyAccessibilityAndSleep();
            }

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
                    + (virtualSensors ? " Virtual mic and camera passed. Media, pinning, replies, journey updates, accessibility action and sleep/wake passed." : "") + "\n");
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

    /** A foreground test session supplies a controllable timeline without playing any audio. */
    private void verifyPlayer() throws Exception {
        MediaSession session = new MediaSession(getContext(), "Astra check");
        AtomicBoolean paused = new AtomicBoolean();
        AtomicLong seek = new AtomicLong(-1);
        try {
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Test song")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, 180000).build());
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPause() { paused.set(true); }
                @Override public void onSeekTo(long pos) { seek.set(pos); }
            }, new Handler(Looper.getMainLooper()));
            session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 30000, 1f)
                    .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SEEK_TO).build());
            session.setActive(true);
            await("a media session", () -> island("Test song") != null);
            Rect pill = new Rect();
            island("Test song").getBoundsInScreen(pill);
            int x = pill.centerX(), y = pill.centerY();
            shell("input swipe " + x + " " + y + " " + x + " " + y + " 650");
            await("the player to expand", () -> island("Test song, expanded") != null);
            SystemClock.sleep(900);

            // Locate the panel on the fixture's light background, independent of camera position.
            Bitmap screen = ui.takeScreenshot();
            if (screen == null) throw new AssertionError("No player screenshot");
            if (screen.getConfig() == Bitmap.Config.HARDWARE) {
                Bitmap readable = screen.copy(Bitmap.Config.ARGB_8888, false);
                screen.recycle();
                screen = readable;
            }
            float dp = getContext().getResources().getDisplayMetrics().density;
            int bottom = -1, center = -1;
            for (int line = screen.getHeight() / 2; line > 0; line--) {
                int first = screen.getWidth(), last = -1, count = 0;
                for (int col = 0; col < screen.getWidth(); col += 4) {
                    if ((screen.getPixel(col, line) & 0xf8f8f8) == 0) {
                        first = Math.min(first, col);
                        last = col;
                        count++;
                    }
                }
                if (count * 4 >= screen.getWidth() * 0.35f) {
                    bottom = line;
                    center = (first + last) / 2;
                    break;
                }
            }
            screen.recycle();
            if (bottom < 0) throw new AssertionError("Expanded panel unavailable");
            // The expanded controls retain full size on a Pixel 5 even with a shorter pill.
            float scale = dp;
            int panelBottom = bottom - Math.round(54 * scale);
            int buttons = panelBottom - Math.round(30 * scale);
            shell("input tap " + (center - Math.round(88 * scale)) + " " + buttons);
            SystemClock.sleep(350);
            if (island("Test song, expanded") == null) throw new AssertionError("Disabled previous closed the panel");
            shell("input tap " + center + " " + buttons);
            await("the pause callback", paused::get);
            shell("input tap " + center + " " + (panelBottom - Math.round(72 * scale)));
            await("seek to the middle", () -> Math.abs(seek.get() - 90000) < 6000);
            shell("input tap " + center + " " + (bottom - Math.round(32 * scale)));
            await("Pin to collapse the player", () -> island("Test song, expanded") == null);
            TimerActivity.message(getContext(), "Beside pinned song", false);
            await("a message beside pinned music", () -> island("Test song. Also Island test") != null);
            TimerActivity.clearMessage(getContext());
            await("the message to clear", () -> island("Also Island test") == null);
            shell("input swipe " + x + " " + y + " " + x + " " + y + " 650");
            await("Unpin control", () -> island("Unpin available") != null);
            extra("Unpin");
            await("Unpin to collapse", () -> island("Test song, expanded") == null);
        } finally {
            session.release();
        }
        await("session release", () -> island("Test song") == null);
    }

    private void extra(String label) {
        AccessibilityNodeInfo node = island(label + " available");
        if (node != null) for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            if (label.equals(String.valueOf(action.getLabel())) && node.performAction(action.getId())) return;
        }
        throw new AssertionError("Missing action " + label);
    }

    private void verifyJourney() {
        TimerActivity.journey(getContext(), "Order confirmed", "Preparing your order", 20);
        await("order progress", () -> island("Order confirmed, Preparing your order, 20%") != null);
        TimerActivity.journey(getContext(), "Your driver is arriving", "3 min away", 80);
        await("updated ETA and progress", () -> island("Your driver is arriving, 3 min away, 80%") != null);
        TimerActivity.clear(getContext());
        await("journey removal", () -> island("Your driver is arriving") == null);
    }

    private void verifyReply() throws Exception {
        TimerActivity.ReplySink.received = null;
        TimerActivity.message(getContext(), "Local reply check", false);
        await("the fixture reply button", () -> island("Reply available") != null);
        extra("Reply");
        await("an open reply editor", () -> find("Write a reply") != null);
        SystemClock.sleep(400);
        shell("input text LocalOnly");
        await("text in the editor", () -> find("LocalOnly") != null);
        if (TimerActivity.ReplySink.received != null) throw new AssertionError("Sent before confirmation");
        if (!find("Send").performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            throw new AssertionError("Send unavailable");
        }
        await("the local fixture to receive the reply",
                () -> "LocalOnly".equals(TimerActivity.ReplySink.received));
        TimerActivity.clearMessage(getContext());
    }

    private void verifyAccessibilityAndSleep() throws Exception {
        TimerActivity.message(getContext(), "Accessible message", false);
        await("an accessible message card", () -> island("Accessible message") != null);
        if (!island("Accessible message").performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            throw new AssertionError("Accessibility click failed");
        }
        await("accessibility click to open the message", () -> find("Opened from Island") != null);
        await("opened message removal", () -> !TimerActivity.hasMessage(getContext()));
        TimerActivity.post(getContext());
        await("timer before sleep", () -> island(TimerActivity.TITLE) != null);
        TimerActivity.message(getContext(), "Before sleep", false);
        await("a message before sleep", () -> island("Before sleep") != null);
        try {
            shell("input keyevent KEYCODE_SLEEP");
            SystemClock.sleep(900);
            await("overlay removal during sleep", () -> island("Before sleep") == null && island(TimerActivity.TITLE) == null);
        } finally {
            shell("input keyevent KEYCODE_WAKEUP");
            shell("wm dismiss-keyguard");
        }
        await("timer restored on wake", () -> island(TimerActivity.TITLE) != null);
        if (island("Before sleep") != null) throw new AssertionError("Old message replayed on wake");
        TimerActivity.clearMessage(getContext());
        TimerActivity.clear(getContext());
        shell("input keyevent KEYCODE_HOME");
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
