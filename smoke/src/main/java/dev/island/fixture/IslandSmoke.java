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
import android.view.InputDevice;
import android.view.MotionEvent;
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
    private int recoveryCycles;
    private String islandPackage = "dev.island.astra";
    /** When set, only list accessibility windows for this text, then finish. */
    private String windowText;
    private boolean recoveryOnly;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        virtualSensors = arguments != null && "true".equals(arguments.getString("virtualSensors"))
                && ("ranchu".equals(android.os.Build.HARDWARE) || "goldfish".equals(android.os.Build.HARDWARE));
        try {
            recoveryCycles = arguments == null ? 0 : Integer.parseInt(arguments.getString("recoveryCycles", "0"));
        } catch (NumberFormatException ignored) {
            recoveryCycles = 0;
        }
        if (arguments != null && "true".equals(arguments.getString("preview"))) {
            islandPackage = "dev.island.andronymic.preview";
        }
        if (arguments != null) windowText = arguments.getString("windowText");
        recoveryOnly = virtualSensors && recoveryCycles == 10 && "true".equals(arguments.getString("recoveryOnly"));
        start();
    }

    @Override public void onStart() {
        if (windowText != null) {
            Bundle listing = new Bundle();
            listing.putString(Instrumentation.REPORT_KEY_STREAMRESULT, WindowText.list(
                    getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES), windowText));
            finish(Activity.RESULT_OK, listing);
            return;
        }
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            // Keep Island's own accessibility service running while the test drives the device.
            ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            shell("input keyevent KEYCODE_HOME");

            if (recoveryOnly) {
                verifyWakeRecovery(recoveryCycles);
                result.putString("stream", "\nPASS · 10 wake cycles\n");
                code = Activity.RESULT_OK;
                return;
            }
            TimerActivity.post(getContext());
            await("the timer to reach the island", () -> island(TimerActivity.TITLE) != null);
            Rect bounds = settled(TimerActivity.TITLE);
            int x = bounds.centerX();
            int y = bounds.centerY();
            shell("input swipe " + x + " " + y + " " + x + " " + y + " 700");
            await("touch and hold to expand the timer", () -> island("expanded") != null);
            shell("input swipe " + x + " " + (y + 120) + " " + x + " " + (y - 60) + " 120");
            await("a swipe up to collapse the island", () -> island("expanded") == null);
            Rect compact = settled(TimerActivity.TITLE);
            shell("input tap " + compact.centerX() + " " + compact.centerY());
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
                verifyChangingControls();
                verifyPlayer();
                verifyPreviewAndPrivacy();
                verifyQueue();
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    TimerActivity.ReplySink.action = null;
                    TimerActivity.message(getContext(), "Read test", false);
                    await("source read command", () -> action("Read test", "Mark as read", false));
                    if (!action("Read test", "Mark as read", true)) throw new AssertionError("Read command unavailable");
                    await("read command delivery", () -> "Read".equals(TimerActivity.ReplySink.action)
                            && island("Read test") == null);
                    TimerActivity.clearMessage(getContext());
                    await("read notice removal", () -> !TimerActivity.hasMessage(getContext()));
                }
            }
            shell("input keyevent KEYCODE_HOME");
            verifyMessage();
            if (virtualSensors) {
                verifyReply();
                verifyAccessibilityAndSleep();
                verifyListenerRecovery();
                verifyWakeRecovery(recoveryCycles);
            }

            // Switch between ring and vibrate, then put the user's mode back. Without a vibrator,
            // Android turns Vibrate into Silent and Do Not Disturb, which a test app cannot undo.
            android.os.Vibrator vibrator = getContext().getSystemService(android.os.Vibrator.class);
            boolean ringerTest = vibrator != null && vibrator.hasVibrator();
            if (ringerTest) {
                audio = getContext().getSystemService(AudioManager.class);
                ringerMode = audio.getRingerMode();
                boolean ringing = ringerMode == AudioManager.RINGER_MODE_NORMAL;
                audio.setRingerMode(ringing ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
                await("the ringer change to reach the island", () -> island(ringing ? "Vibrate" : "Ring") != null);
                restoreRinger();
                String restored = ringing ? "Ring"
                        : ringerMode == AudioManager.RINGER_MODE_SILENT ? "Silent" : "Vibrate";
                await("the restored ringer mode to reach the island", () -> island(restored) != null);
            }
            result.putString("stream", "\nPASS · timer controls, message swipe and tap"
                    + (ringerTest ? ", and ringer changes." : ". Ringer check skipped: this device has no vibrator.")
                    + (virtualSensors ? " Virtual mic and camera passed. Changed taps, two-player switching, media recovery, preview interruption, privacy, replies, journeys, queue counts, accessibility, sleep/wake and listener recovery passed." : "") + "\n");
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
        MediaSession session = new MediaSession(getContext(), "Andronymic check");
        AtomicBoolean paused = new AtomicBoolean();
        AtomicBoolean shuffled = new AtomicBoolean();
        AtomicBoolean heart = new AtomicBoolean();
        AtomicLong seek = new AtomicLong(-1);
        try {
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Test song")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, 180000).build());
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPause() { paused.set(true); }
                @Override public void onSeekTo(long pos) { seek.set(pos); }
                @Override public void onCustomAction(String action, Bundle extras) {
                    shuffled.set("fixture.shuffle".equals(action));
                }
                @Override public void onSetRating(android.media.Rating rating) { heart.set(rating.hasHeart()); }
            }, new Handler(Looper.getMainLooper()));
            session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 30000, 1f)
                    .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SEEK_TO).build());
            session.setActive(true);
            Rect pill = new Rect();
            // The preceding expanded timer covered the display. Android may
            // publish the new label one traversal before resizing its window.
            await("the compact media session", () -> {
                AccessibilityNodeInfo node = island("Test song");
                if (node == null) return false;
                node.getBoundsInScreen(pill);
                return !pill.isEmpty() && pill.height() < getContext().getResources()
                        .getDisplayMetrics().heightPixels / 4;
            });
            // This player deliberately has no MediaSession activity, just like some music apps.
            shell("input keyevent KEYCODE_HOME");
            await("the launcher before tapping music", () -> find("Opened from Island") == null);
            // The first bounds can be taken while the pill is still growing into place. Tap where
            // it has settled, as a person would, instead of where it was first seen.
            Rect steady = settled("Test song");
            if (!steady.isEmpty()) pill.set(steady);
            int x = pill.centerX(), y = pill.centerY();
            shell("input tap " + x + " " + y);
            await("the music app to open without a session activity", () -> find("Opened from Island") != null);
            shell("input swipe " + x + " " + y + " " + x + " " + y + " 650");
            await("the player to expand", () -> island("Test song, expanded") != null);
            SystemClock.sleep(900);
            float dp = getContext().getResources().getDisplayMetrics().density;
            // A new accessibility label can precede the expanded frame. Touch only after
            // the actual white pause bars have been drawn inside a full-size black card.
            Rect panel = new Rect();
            await("the expanded player controls to be drawn", 3500, () -> playerFrame(panel, dp));
            int bottom = panel.bottom, center = panel.centerX();
            int buttons = bottom - Math.round(27 * dp);
            // Keep the original outside-edge Previous hit test and single taps.
            fingerTap(center - Math.round(96 * dp), buttons);
            SystemClock.sleep(350);
            await("expanded player to remain after disabled Previous", 700,
                    () -> island("Test song, expanded") != null);
            fingerTap(center, buttons);
            await("the pause callback at " + center + "," + buttons, paused::get);
            fingerTap(center, bottom - Math.round(69 * dp));
            await("seek to the middle", () -> Math.abs(seek.get() - 90000) < 6000);
            session.setRatingType(android.media.Rating.RATING_HEART);
            session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 90000, 1f)
                    .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_SET_RATING)
                    .addCustomAction("fixture.shuffle", "Shuffle", android.R.drawable.ic_menu_rotate)
                    .addCustomAction("fixture.dislike", "Dislike", android.R.drawable.ic_menu_delete).build());
            await("supported media controls", () -> action("Test song", "Shuffle", false)
                    && action("Test song", "Favorite", false));
            if (action("Test song", "Dislike", false) || action("Test song", "Next", false))
                throw new AssertionError("Unsupported media action exposed");
            if (!action("Test song", "Shuffle", true)) throw new AssertionError("Shuffle unavailable");
            await("the custom action", shuffled::get);
            if (!action("Test song", "Favorite", true)) throw new AssertionError("Favorite unavailable");
            await("the rating action", heart::get);
            TimerActivity.message(getContext(), "Player interruption", false);
            await("the incoming card above music", () -> island("Player interruption") != null);
            TimerActivity.clearMessage(getContext());
            await("the expanded player to return", () -> island("Test song, expanded") != null);
            verifyPlayerSwitching(session, center, bottom, dp);
        } finally {
            session.release();
        }
        await("both sessions to clear", () -> island("First song") == null && island("Second song") == null);
    }

    private static void playback(MediaSession session, boolean playing) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        30000, playing ? 1f : 0f)
                .setActions(playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY).build());
    }

    // Compact descriptions include the second title too. Only the leading title is selected.
    private boolean primaryPlayer(String title, String control) {
        AccessibilityNodeInfo node = island(title);
        return node != null && node.getContentDescription().toString().startsWith(title)
                && action(node, control, false);
    }

    private void verifyPlayerSwitching(MediaSession first, int center, int bottom, float dp) throws Exception {
        MediaSession second = new MediaSession(getContext(), "Second player");
        try {
            playback(first, true); // Return to the original layout without extra buttons.
            second.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Second song").build());
            playback(second, false);
            second.setActive(true);
            await("two players with the playing one first", () -> primaryPlayer("Test song", "Pause")
                    && island("1 of 2") != null && !action("Test song", "Shuffle", false));
            if (!action("Test song", "Next activity", true)) throw new AssertionError("No player switcher");
            await("manually selected paused player", () -> primaryPlayer("Second song", "Play"));
            first.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "First song").build());
            SystemClock.sleep(300);
            if (!primaryPlayer("Second song", "Play")) throw new AssertionError("Metadata stole focus");
            if (!action("Second song", "Previous activity", true)) throw new AssertionError("No reverse switch");
            await("return to first player", () -> primaryPlayer("First song", "Pause"));

            // Different music apps deliver pause and play in either order.
            playback(first, false);
            await("first player paused", () -> primaryPlayer("First song", "Play"));
            playback(second, true);
            await("second player taking over", () -> primaryPlayer("Second song", "Pause"));
            playback(first, true);
            SystemClock.sleep(300);
            playback(second, false);
            await("first player taking over again", () -> primaryPlayer("First song", "Pause"));

            // Off by default. A tap where the old footer used to be must land outside the card.
            SystemClock.sleep(700);
            if (island("First song, expanded") == null) throw new AssertionError("Player collapsed early");
            shell("input tap " + center + " " + (bottom + Math.round(24 * dp)));
            await("no empty space for a hidden switcher", () -> island("First song, expanded") == null);

            TimerActivity.message(getContext(), "Switch during alert", false);
            await("an interruption with two players", () -> island("Switch during alert") != null);
            playback(first, false);
            playback(second, true);
            SystemClock.sleep(300);
            if (island("Switch during alert") == null) throw new AssertionError("Music displaced the alert");
            TimerActivity.clearMessage(getContext());
            await("active music after the alert", () -> primaryPlayer("Second song", "Pause"));

            // Both sessions outlive the listener. Restore from the current snapshot, then
            // verify it is subscribed to subsequent changes as well.
            String component = islandPackage + "/dev.island.events.IslandListener";
            try {
                shell("cmd notification disallow_listener " + component);
                await("music removal on disconnect", () -> island("First song") == null
                        && island("Second song") == null);
                playback(second, false);
                playback(first, true);
            } finally {
                shell("cmd notification allow_listener " + component);
            }
            await("playing session on reconnect", 20000, () -> primaryPlayer("First song", "Pause"));
            playback(first, false);
            playback(second, true);
            await("live playback after reconnect", () -> primaryPlayer("Second song", "Pause"));
        } finally {
            second.release();
        }
    }

    private void extra(String label) {
        AccessibilityNodeInfo node = island(label + " available");
        if (node != null) for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            if (label.equals(String.valueOf(action.getLabel())) && node.performAction(action.getId())) return;
        }
        throw new AssertionError("Missing action " + label);
    }

    private boolean action(String title, String name, boolean execute) {
        return action(island(title), name, execute);
    }

    private boolean action(AccessibilityNodeInfo node, String name, boolean execute) {
        if (node != null) for (AccessibilityNodeInfo.AccessibilityAction option : node.getActionList()) {
            if (name.equals(String.valueOf(option.getLabel()))) return !execute || node.performAction(option.getId());
        }
        return false;
    }

    private void fingerTap(int x, int y) {
        long down = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, down, x, y);
        SystemClock.sleep(65);
        touch(MotionEvent.ACTION_UP, down, x, y);
    }

    private boolean playerFrame(Rect panel, float dp) {
        Bitmap screen = ui.takeScreenshot();
        if (screen == null) return false;
        if (screen.getConfig() == Bitmap.Config.HARDWARE) {
            Bitmap readable = screen.copy(Bitmap.Config.ARGB_8888, false);
            screen.recycle();
            screen = readable;
        }
        try {
            int w = screen.getWidth();
            int[] pixels = new int[w];
            for (int line = screen.getHeight() / 2; line > 130 * dp; line -= 2) {
                screen.getPixels(pixels, 0, w, 0, line, w, 1);
                int first = w, last = -1, count = 0;
                for (int col = 0; col < w; col += 4) {
                    if ((pixels[col] & 0xf8f8f8) == 0) {
                        first = Math.min(first, col);
                        last = col;
                        count++;
                    }
                }
                if (count * 4 < w * .35f) continue;
                int cx = (first + last) / 2, y = line - Math.round(27 * dp);
                screen.getPixels(pixels, 0, w, 0, y, w, 1);
                int bars = 0;
                boolean bright = false;
                for (int col = cx - Math.round(16 * dp); col <= cx + Math.round(16 * dp); col++) {
                    boolean white = (pixels[col] & 0xc0c0c0) == 0xc0c0c0;
                    if (white && !bright) bars++;
                    bright = white;
                }
                if (bars != 2) return false;
                panel.set(first, 0, last, line);
                return true;
            }
            return false;
        } finally {
            screen.recycle();
        }
    }

    private void touch(int action, long down, int x, int y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!ui.injectInputEvent(event, true)) throw new AssertionError("Touch injection failed at " + x + "," + y + " action " + action + overlays());
        } finally { event.recycle(); }
    }

    /** Replace the leading button between DOWN and UP. A fresh tap must still work. */
    private void verifyChangingControls() throws Exception {
        String title = "Changing controls";
        TimerActivity.controls(getContext(), true);
        await("the pause command", () -> action(title, "Pause", false));
        island(title).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
        await("the changing timer to expand", () -> island("expanded") != null);
        Rect panel = settled(title);
        if (panel.isEmpty() || island("expanded") == null) throw new AssertionError("Timer lost before touch");
        // Bounds are published before the compositor necessarily presents the glyphs.
        // Wait for the original visual criterion before injecting a single DOWN / UP pair.
        float dp = getContext().getResources().getDisplayMetrics().density;
        Rect bars = new Rect();
        await("distinct pause glyph in expanded timer", 1800, () -> {
            bars.set(pauseGlyph(panel, dp));
            return bars.width() >= 4 * dp && bars.width() <= 32 * dp
                    && bars.height() >= 6 * dp && bars.height() <= 32 * dp;
        });
        int x = bars.centerX(), y = bars.centerY();
        if (!panel.contains(x, y)) throw new AssertionError("Control outside touch window " + panel);
        TimerActivity.ReplySink.action = null;
        long down = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, down, x, y);
        try {
            TimerActivity.controls(getContext(), false);
            await("Cancel to move into the Pause slot",
                    () -> action(title, "Cancel", false) && !action(title, "Pause", false));
        } finally { touch(MotionEvent.ACTION_UP, down, x, y); }
        SystemClock.sleep(300);
        if (TimerActivity.ReplySink.action != null) throw new AssertionError("Changed control triggered");
        shell("input tap " + x + " " + y);
        await("a fresh tap on Cancel", () -> "Cancel".equals(TimerActivity.ReplySink.action));
        TimerActivity.clear(getContext());
        await("the changed timer to clear", () -> island(title) == null);
    }

    private Rect pauseGlyph(Rect panel, float dp) {
        Bitmap raw = ui.takeScreenshot();
        if (raw == null) throw new AssertionError("No timer screenshot");
        Bitmap image = raw.copy(Bitmap.Config.ARGB_8888, false);
        raw.recycle();
        // Find the actual amber pause bars. A dark wallpaper can extend the
        // apparent bottom edge of a black panel well past the touch target.
        int side = Math.round(14 * dp);
        Rect bars = new Rect();
        for (int row = Math.max(0, panel.top); row < Math.min(panel.bottom, image.getHeight() / 3); row++) {
            for (int col = Math.max(side, panel.left); col < image.getWidth() / 2; col++) {
                int pixel = image.getPixel(col, row);
                int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
                if (r > 175 && g > 80 && g < r && b < 75
                        && (image.getPixel(col - side, row) & 0x808080) == 0
                        && (image.getPixel(col + side, row) & 0x808080) == 0)
                    bars.union(col, row, col + 1, row + 1);
            }
        }
        image.recycle();
        return bars;
    }

    private void click(String label) {
        await("the setting " + label, () -> find(label) != null);
        AccessibilityNodeInfo button = find(label);
        while (button != null && !button.isClickable()) button = button.getParent();
        if (button == null || !button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            throw new AssertionError("Could not click " + label);
        SystemClock.sleep(300);
    }

    private void verifyPreviewAndPrivacy() throws Exception {
        String home = "am start -W --activity-clear-top -n " + islandPackage + "/dev.island.MainActivity";
        shell(home + " --ez preview true");
        await("sample timer and music", () -> action("Tea", "Pin", false));
        if (!action("Tea", "Pin", true)) throw new AssertionError("Missing pin");
        await("the selected pin", () -> action("Tea", "Unpin", false));
        if (!action("Tea", "Next activity", true)) throw new AssertionError("Missing switcher");
        await("sample music", () -> island("Evening Walk") != null
                && action("Evening Walk", "Shuffle", false));
        TimerActivity.call(getContext());
        await("a real call to interrupt the preview", () -> island("Fixture call") != null);
        TimerActivity.clear(getContext());
        await("no replay after a real call", () -> island("Fixture call") == null && island("Evening Walk") == null);
        click("Customize Andronymic");
        click("Notifications, Message style");
        click("Show sender and message");
        try {
            TimerActivity.message(getContext(), "ONGOING_PRIVATE_700", false, true);
            await("a redacted ongoing conversation", () -> island("New notification") != null);
            if (island("ONGOING_PRIVATE_700") != null || island("Island test,") != null
                    || island("Reply available") != null) throw new AssertionError("Exposed hidden preview");
            TimerActivity.clearMessage(getContext());
            await("redacted message removal", () -> island("New notification") == null);
        } finally { click("Show sender and message"); }
        shell(home);
    }

    private void verifyJourney() {
        TimerActivity.journey(getContext(), "Order confirmed", "Preparing your order", 20);
        await("order progress", () -> island("Order confirmed, Preparing your order, 20%") != null);
        TimerActivity.journey(getContext(), "Your driver is arriving", "3 min away", 80);
        await("updated ETA and progress", () -> island("Your driver is arriving, 3 min away, 80%") != null);
        TimerActivity.clear(getContext());
        await("journey removal", () -> island("Your driver is arriving") == null);
    }

    private void verifyQueue() {
        TimerActivity.message(getContext(), "First conversation", false);
        await("first conversation", () -> action("First conversation", "Dismiss", false));
        TimerActivity.queueMessage(getContext());
        await("one waiting conversation", () -> island("1 more conversation waiting") != null);
        if (!action("First conversation", "Dismiss", true)) throw new AssertionError("First card unavailable");
        await("the queued card to take its turn", () -> island("Second conversation") != null
                && island("conversation waiting") == null);
        TimerActivity.clearMessage(getContext());
        await("both conversations to clear", () -> island("Second conversation") == null);
    }

    // Only called on a disposable emulator, after both grants have been verified.
    private void verifyListenerRecovery() throws Exception {
        String component = islandPackage + "/dev.island.events.IslandListener";
        TimerActivity.post(getContext());
        await("a timer before revoking access", () -> island(TimerActivity.TITLE) != null);
        try {
            shell("cmd notification disallow_listener " + component);
            await("removal when access is revoked", () -> island(TimerActivity.TITLE) == null);
            TimerActivity.message(getContext(), "While disconnected", false);
            await("offline notification", () -> TimerActivity.hasMessage(getContext()));
        } finally {
            shell("cmd notification allow_listener " + component);
        }
        await("timer after restoring notification access", 20000, () -> island(TimerActivity.TITLE) != null);
        if (island("While disconnected") != null) throw new AssertionError("Replayed an offline message");
        TimerActivity.message(getContext(), "After reconnecting", false);
        await("a new message after reconnection", () -> island("After reconnecting") != null);
        TimerActivity.clearMessage(getContext());
        TimerActivity.clear(getContext());
        await("card removal after reconnecting", () -> island(TimerActivity.TITLE) == null
                && island("After reconnecting") == null);
    }

    private void verifyReply() throws Exception {
        TimerActivity.ReplySink.received = null;
        shell("am start -W --activity-clear-top -n " + islandPackage + "/dev.island.MainActivity");
        click("Customize Andronymic");
        click("Replies and switcher, Quick replies");
        await("reply settings to open", () -> find("Activity switcher") != null && find("Quick replies") != null);
        if (find("Activity switcher").isChecked()) throw new AssertionError("Unexpected switcher default");
        click("Quick replies");
        try {
            await("the sample reply to be disabled", () -> {
                AccessibilityNodeInfo sample = find("Try a sample reply");
                return sample != null && !sample.isEnabled();
            });
            TimerActivity.message(getContext(), "Replies disabled", false);
            expandMessage("Replies disabled");
            await("expanded message with replies off", () -> island("Replies disabled, expanded") != null);
            if (island("Reply available") != null || action("Replies disabled", "Reply", false))
                throw new AssertionError("Disabled reply action remained available");
        } finally {
            TimerActivity.clearMessage(getContext());
            click("Quick replies");
        }
        await("the sample reply to be available", () -> {
            AccessibilityNodeInfo sample = find("Try a sample reply");
            return sample != null && sample.isEnabled();
        });
        shell("input keyevent KEYCODE_HOME");
        TimerActivity.message(getContext(), "Cancel reply", false);
        expandMessage("Cancel reply");
        await("the cancel test reply button", () -> island("Reply available") != null);
        extra("Reply");
        await("a focused reply input", () -> {
            AccessibilityNodeInfo field = replyEditor();
            return field != null && field.isFocused();
        });
        shell("input text CancelMe");
        await("draft before cancelling", () -> hasDraft("CancelMe"));
        shell("input keyevent KEYCODE_ENTER");
        await("a newline without sending", () -> hasDraft("CancelMe\n"));
        pressReplyButton("Cancel");
        await("the cancelled reply to close", () -> replyEditor() == null);
        if (TimerActivity.ReplySink.received != null) throw new AssertionError("Cancelled reply was sent");
        TimerActivity.clearMessage(getContext());
        TimerActivity.message(getContext(), "Local reply check", false);
        expandMessage("Local reply check");
        await("the fixture reply button", () -> island("Reply available") != null);
        extra("Reply");
        await("an open reply editor", () -> replyEditor() != null);
        SystemClock.sleep(400);
        AccessibilityNodeInfo send = replyButton("Send");
        if (hasDraft("CancelMe\n") || send == null || send.isEnabled())
            throw new AssertionError("Empty reply can be submitted");
        shell("input text LocalOnly");
        await("text in the editor", () -> hasDraft("LocalOnly"));
        if (TimerActivity.ReplySink.received != null) throw new AssertionError("Sent before confirmation");
        pressReplyButton("Send");
        await("the local fixture to receive the reply",
                () -> "LocalOnly".equals(TimerActivity.ReplySink.received));
        TimerActivity.clearMessage(getContext());
        await("the sent reply to close", () -> replyEditor() == null);
        TimerActivity.ReplySink.received = null;
        TimerActivity.message(getContext(), "Discard draft", false);
        expandMessage("Discard draft");
        await("the second reply button", () -> island("Reply available") != null);
        extra("Reply");
        await("the second editor", () -> replyEditor() != null);
        SystemClock.sleep(400);
        shell("input text DiscardMe");
        await("draft text", () -> hasDraft("DiscardMe"));
        // An ongoing activity can return on wake. Its reappearance tells us the
        // listener is active again, so we can check that no draft returned with it.
        TimerActivity.post(getContext());
        try {
            shell("input keyevent KEYCODE_SLEEP");
            await("the display to switch off", this::displayOff);
            await("the editor to disappear during sleep", () -> replyEditor() == null);
        } finally {
            shell("input keyevent KEYCODE_WAKEUP");
            shell("wm dismiss-keyguard");
        }
        await("the island after locking during a reply", () -> island(TimerActivity.TITLE) != null);
        if (replyEditor() != null || TimerActivity.ReplySink.received != null || island("Discard draft") != null)
            throw new AssertionError("A reply survived screen lock");
        TimerActivity.clearMessage(getContext());
        TimerActivity.clear(getContext());
        await("the reply test to clear", () -> island(TimerActivity.TITLE) == null && !TimerActivity.hasMessage(getContext()));
    }

    // The sender, text, draft and even the keyboard can also contain "Cancel" or "Send".
    private AccessibilityNodeInfo replyButton(String label) {
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || !islandPackage.equals(String.valueOf(root.getPackageName()))) continue;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                if (node.isVisibleToUser() && node.isClickable()
                        && label.equals(String.valueOf(node.getContentDescription()))) return node;
            }
        }
        return null;
    }

    private void pressReplyButton(String label) {
        AccessibilityNodeInfo button = replyButton(label);
        if (button == null || !button.isEnabled() || !button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            throw new AssertionError("Reply button unavailable: " + label);
    }

    private boolean displayOff() {
        android.view.Display display = getContext().getSystemService(android.hardware.display.DisplayManager.class)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY);
        return display != null && display.getState() == android.view.Display.STATE_OFF;
    }

    // A hint isn't searchable text on every Android version. Check the actual
    // editable node, including when it contains a draft and the hint is hidden.
    private AccessibilityNodeInfo replyEditor() {
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            AccessibilityNodeInfo field = editable(window.getRoot());
            if (field != null) return field;
        }
        return null;
    }

    private AccessibilityNodeInfo editable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isVisibleToUser()
                && islandPackage.equals(String.valueOf(node.getPackageName()))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo field = editable(node.getChild(i));
            if (field != null) return field;
        }
        return null;
    }

    private boolean hasDraft(String text) {
        AccessibilityNodeInfo field = replyEditor();
        return field != null && text.equals(String.valueOf(field.getText()));
    }

    private void expandMessage(String title) {
        await("a message to reply to", () -> island(title) != null);
        if (island("expanded") == null) island(title).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
    }

    private void verifyAccessibilityAndSleep() throws Exception {
        TimerActivity.message(getContext(), "Accessible message", false);
        // Use the observed node instead of racing a second window enumeration.
        AccessibilityNodeInfo[] message = new AccessibilityNodeInfo[1];
        await("an accessible message card", () -> (message[0] = island("Accessible message")) != null);
        if (!message[0].performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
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
            await("the display to switch off", this::displayOff);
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
        shell("input swipe " + x + " " + bounds.centerY() + " " + x + " 0 120");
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

    // Repeats the sleep, wake and unlock path that stalled on Android 12, and checks that a
    // message posted right after each unlock reaches the island, then leaves it.
    private void verifyWakeRecovery(int cycles) throws Exception {
        for (int cycle = 1; cycle <= cycles; cycle++) {
            String text = "Wake check " + cycle;
            try {
                shell("input keyevent KEYCODE_SLEEP");
                await("the display to switch off (cycle " + cycle + ")", this::displayOff);
            } finally {
                shell("input keyevent KEYCODE_WAKEUP");
                shell("wm dismiss-keyguard");
            }
            // wm dismiss-keyguard returns before the transition on some 12L images.
            // Post on the first unlocked observation, without waiting for the broadcast or app.
            android.app.KeyguardManager guard = getContext().getSystemService(android.app.KeyguardManager.class);
            android.os.PowerManager power = getContext().getSystemService(android.os.PowerManager.class);
            await("interactive unlock (cycle " + cycle + ")", () -> power.isInteractive()
                    && !guard.isKeyguardLocked() && !guard.isDeviceLocked());
            TimerActivity.message(getContext(), text, false);
            await("a message after unlock (cycle " + cycle + ")", () -> island(text) != null);
            TimerActivity.clearMessage(getContext());
            await("the message to clear (cycle " + cycle + ")",
                    () -> island(text) == null && !TimerActivity.hasMessage(getContext()));
        }
    }

    private Rect messageBounds() {
        await("the message to reach the island", () -> island(TimerActivity.MESSAGE) != null);
        return settled(TimerActivity.MESSAGE);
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

    private void await(String step, BooleanSupplier complete) {
        await(step, TimeUnit.SECONDS.toMillis(10), complete);
    }

    private void await(String step, long timeoutMs, BooleanSupplier complete) {
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        while (!complete.getAsBoolean()) {
            if (SystemClock.elapsedRealtime() >= end) {
                throw new AssertionError("Timed out waiting for " + step + "; island showed " + overlays());
            }
            SystemClock.sleep(100);
        }
    }

    // The island grows into place when an activity arrives. On a slow device a press
    // aimed at its first bounds can land where it no longer is, so wait for it to stop.
    private Rect settled(String title) {
        Rect last = new Rect();
        Rect now = new Rect();
        int steady = 0;
        long end = SystemClock.elapsedRealtime() + 3_000L;
        while (steady < 3 && SystemClock.elapsedRealtime() < end) {
            AccessibilityNodeInfo node = island(title);
            if (node != null) node.getBoundsInScreen(now);
            steady = node != null && now.equals(last) && !now.isEmpty() ? steady + 1 : 0;
            last.set(now);
            SystemClock.sleep(100);
        }
        if (steady < 3) throw new AssertionError("Unstable bounds for " + title);
        return last;
    }

    // What the island's overlay windows said at the moment a wait ran out.
    private String overlays() {
        StringBuilder shown = new StringBuilder("[");
        try {
            for (AccessibilityWindowInfo window : ui.getWindows()) {
                if (window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (shown.length() > 1) shown.append(" | ");
                shown.append(root == null ? "(no root)" : String.valueOf(root.getContentDescription()));
            }
        } catch (RuntimeException e) {
            shown.append("unavailable: ").append(e);
        }
        shown.append(']');
        android.app.KeyguardManager guard = getContext().getSystemService(android.app.KeyguardManager.class);
        android.os.PowerManager power = getContext().getSystemService(android.os.PowerManager.class);
        shown.append(" keyguardLocked=").append(guard != null && guard.isKeyguardLocked())
                .append(" deviceLocked=").append(guard != null && guard.isDeviceLocked())
                .append(" interactive=").append(power != null && power.isInteractive())
                .append(" messagePosted=").append(TimerActivity.hasMessage(getContext()));
        return shown.toString();
    }
}
