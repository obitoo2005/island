package dev.island.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.WindowManager;
import android.view.WindowMetrics;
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

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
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
            shell("input keyevent KEYCODE_HOME");
            TimerActivity.clear(getContext());
            await("notification removal to clear the island", () -> island(TimerActivity.TITLE) == null);

            verifyActivity();

            audio = getContext().getSystemService(AudioManager.class);
            ringerMode = audio.getRingerMode();
            boolean ringing = ringerMode == AudioManager.RINGER_MODE_NORMAL;
            audio.setRingerMode(ringing ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
            await("the ringer change to reach the island", () -> island(ringing ? "Vibrate" : "Ring") != null);
            restoreRinger();
            String restored = ringing ? "Ring"
                    : ringerMode == AudioManager.RINGER_MODE_SILENT ? "Silent" : "Vibrate";
            await("the restored ringer mode to reach the island", () -> island(restored) != null);
            result.putString("stream", "\nPASS · timer controls, compact activity swipe-mute, and ringer changes.\n");
            code = Activity.RESULT_OK;
        } catch (Throwable failure) {
            result.putString("stream", "\nFAIL · " + android.util.Log.getStackTraceString(failure) + "\n");
        } finally {
            TimerActivity.clear(getContext());
            TimerActivity.clearActivity(getContext());
            restoreRinger();
            finish(code, result);
        }
    }

    private void verifyActivity() throws Exception {
        TimerActivity.postActivity(getContext());
        await("the ongoing activity to reach the island", () -> island(TimerActivity.ACTIVITY_TITLE) != null);
        AccessibilityNodeInfo node = island(TimerActivity.ACTIVITY_TITLE);
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        WindowMetrics metrics = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics();
        if (metrics.getWindowInsets().getDisplayCutout() == null
                && !node.getContentDescription().toString().contains(". Also ")
                && bounds.width() * 2 >= metrics.getBounds().width()) {
            throw new AssertionError("The compact activity takes up half the screen width or more: " + bounds);
        }
        int x = bounds.centerX();
        int y = bounds.centerY();
        shell("input swipe " + x + " " + y + " " + x + " " + y + " 700");
        await("long press to expand the ongoing activity", () -> island(TimerActivity.ACTIVITY_TITLE) != null
                && island("expanded") != null);
        shell("input swipe " + x + " " + (y + 120) + " " + x + " " + (y - 60) + " 120");
        await("swipe up to collapse the ongoing activity", () -> island("expanded") == null);
        shell("input swipe " + (x + 80) + " " + y + " " + (x - 80) + " " + y + " 120");
        await("horizontal swipe to hide single activity without cancelling notification",
                () -> island(TimerActivity.ACTIVITY_TITLE) == null);
        if (!TimerActivity.hasActivity(getContext())) {
            throw new AssertionError("Muting the single activity removed the underlying notification");
        }
        TimerActivity.clearActivity(getContext());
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
        long end = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(10);
        while (!complete.getAsBoolean()) {
            if (SystemClock.elapsedRealtime() >= end) throw new AssertionError("Timed out waiting for " + step);
            SystemClock.sleep(100);
        }
    }
}
