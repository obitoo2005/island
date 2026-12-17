package dev.island;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import dev.island.ui.IslandItem;

/** Sample music, timer and message activities, so the island can be tried without a real one. */
final class Samples {
    private static final String[][] TRACKS = {
            {"Evening Walk", "Island Sample"},
            {"Golden Hour", "Island Sample"},
            {"Night Drive", "Island Sample"},
    };
    private static final int[][] COLORS = {
            {0xffff7a59, 0xff7b2ff7, 0xffffb38a},
            {0xfff9d423, 0xffff4e50, 0xfffff0a0},
            {0xff00c6ff, 0xff0072ff, 0xff9be7ff},
    };
    private static final long DURATION = 204_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable END = Samples::stop;
    private static final Runnable MESSAGE_IN = () -> showMessage(true);
    private static final Runnable MESSAGE_OUT = () -> showMessage(false);

    private static Context app;
    private static PendingIntent openApp;
    private static final Bitmap[] ARTWORK = new Bitmap[TRACKS.length];
    private static int track;
    private static boolean playing;
    private static long position;
    private static long positionTime;
    private static boolean timerVisible;
    private static boolean timerRunning;
    private static long timerBase;
    private static long timerLeft;
    private static boolean messageVisible;

    private Samples() {}

    static void start(Context context) {
        app = context.getApplicationContext();
        openApp = PendingIntent.getActivity(app, 7, new Intent(app, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        track = 0;
        playing = true;
        position = 41_000L;
        positionTime = SystemClock.elapsedRealtime();
        timerVisible = true;
        timerRunning = true;
        timerBase = SystemClock.elapsedRealtime() + 180_000L;
        messageVisible = false;
        MAIN.removeCallbacks(END);
        MAIN.removeCallbacks(MESSAGE_IN);
        MAIN.removeCallbacks(MESSAGE_OUT);
        MAIN.postDelayed(END, 120_000L);
        MAIN.postDelayed(MESSAGE_IN, 4_000L);
        publish();
    }

    static void stop() {
        MAIN.removeCallbacks(END);
        MAIN.removeCallbacks(MESSAGE_IN);
        MAIN.removeCallbacks(MESSAGE_OUT);
        IslandHub.preview(null);
    }

    private static void publish() {
        long now = SystemClock.elapsedRealtime();
        List<IslandItem> items = new ArrayList<>(3);
        if (messageVisible) {
            Runnable done = () -> showMessage(false);
            items.add(new IslandItem.Builder("sample:message", IslandItem.MESSAGE)
                    .title("Sam")
                    .subtitle("Are we still on for dinner at 7? I booked the table by the window.")
                    .open(openApp)
                    .banner(true)
                    .dismiss(done)
                    .action(new IslandItem.Action("Reply", IslandItem.Action.REPLY, null, done))
                    .action(new IslandItem.Action("Mark as read", IslandItem.Action.MARK_READ, null, done))
                    .build());
        }
        if (timerVisible) {
            IslandItem.Builder timer = new IslandItem.Builder("sample:timer", IslandItem.TIMER)
                    .title("Tea")
                    .subtitle(timerRunning ? "3 min" : "Paused")
                    .total(180_000L)
                    .open(openApp)
                    .action(new IslandItem.Action(timerRunning ? "Pause" : "Resume",
                            timerRunning ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null,
                            Samples::toggleTimer))
                    .action(new IslandItem.Action("Cancel", IslandItem.Action.CANCEL, null,
                            Samples::cancelTimer));
            if (timerRunning) {
                timer.clock(timerBase, true);
            }
            items.add(timer.build());
        }
        long at = playing ? position + (now - positionTime) : position;
        items.add(new IslandItem.Builder("sample:music", IslandItem.MEDIA)
                .title(TRACKS[track][0])
                .subtitle(TRACKS[track][1])
                .artwork(artwork(track))
                .accent(COLORS[track][2])
                .open(openApp)
                .media(playing, DURATION, Math.min(DURATION, at), now, 1f)
                .seek(Samples::seekTo)
                .controls(new IslandItem.Action("Previous", IslandItem.Action.DEFAULT, null, () -> skip(-1)),
                        new IslandItem.Action(playing ? "Pause" : "Play", playing
                                ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, null, Samples::togglePlay),
                        new IslandItem.Action("Next", IslandItem.Action.DEFAULT, null, () -> skip(1)))
                .build());
        position = Math.min(DURATION, at);
        positionTime = now;
        IslandHub.preview(items);
    }

    private static void togglePlay() {
        long now = SystemClock.elapsedRealtime();
        if (playing) {
            position = Math.min(DURATION, position + (now - positionTime));
        }
        positionTime = now;
        playing = !playing;
        publish();
    }

    private static void seekTo(long to) {
        position = Math.max(0L, Math.min(DURATION, to));
        positionTime = SystemClock.elapsedRealtime();
        publish();
    }

    private static void showMessage(boolean show) {
        if (messageVisible == show) {
            return;
        }
        messageVisible = show;
        MAIN.removeCallbacks(MESSAGE_OUT);
        if (show) {
            MAIN.postDelayed(MESSAGE_OUT, 6_000L);
        }
        if (IslandHub.previewing()) {
            publish();
        }
    }

    private static void skip(int direction) {
        track = Math.floorMod(track + direction, TRACKS.length);
        position = 0L;
        playing = true;
        publish();
    }

    private static void toggleTimer() {
        long now = SystemClock.elapsedRealtime();
        if (timerRunning) {
            timerLeft = Math.max(0L, timerBase - now);
        } else {
            timerBase = now + timerLeft;
        }
        timerRunning = !timerRunning;
        publish();
    }

    private static void cancelTimer() {
        timerVisible = false;
        publish();
    }

    private static Bitmap artwork(int index) {
        if (ARTWORK[index] == null) {
            int size = 160;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            int[] colors = COLORS[index];
            paint.setShader(new LinearGradient(0, 0, size, size, colors[0], colors[1], Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, size, size, paint);
            paint.setShader(new RadialGradient(size * 0.7f, size * 0.3f, size * 0.55f, 0xaaffffff, 0x00ffffff,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(size * 0.7f, size * 0.3f, size * 0.55f, paint);
            ARTWORK[index] = bitmap;
        }
        return ARTWORK[index];
    }
}
