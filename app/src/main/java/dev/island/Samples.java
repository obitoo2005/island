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

/** Synthetic activities. No sample ever forwards a control or a message to another app. */
final class Samples {
    enum Kind {
        COMPACT, EXPANDED, CALL, TIMER, MUSIC, NAVIGATION, DELIVERY, DOWNLOAD, CHARGING,
        HEADPHONES, RINGER, CALENDAR, SCORE, FLIGHT, TRAIN, BATTERY, HOTSPOT, RECORDING, TWO, STACK,
        DND, LOW_BATTERY, FLASHLIGHT, AIRPLANE, LOCKED, UNLOCK, FACE_UNLOCK, FINGERPRINT_UNLOCK,
        PAYMENT, CALL_ENDED, TRANSFER, TIMER_DONE, PAYMENT_PENDING, PAYMENT_FAILED, REFUND,
        SILENT, RING, FULL, WIFI, NFC, WEATHER, MISSED, CAPTURE_END,
        PAID, PROCESSING, CANCELLED, ACTION, READY, TAP, PASS, KEY, OPEN, VINYL, MINIMAL, LYRICS, PODCAST, BOOK
    }

    private static Kind kind;
    private static android.app.Application app;
    private static boolean answered, shuffle, repeat, favorite;
    private static long sampleStart;
    private static long lockStart;
    private static final int[][] COLORS = {
            {0xffff7a59, 0xff7b2ff7, 0xffffb38a},
            {0xfff9d423, 0xffff4e50, 0xfffff0a0},
            {0xff00c6ff, 0xff0072ff, 0xff9be7ff},
    };
    private static final long DURATION = 204_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable END = Samples::stop;

    private static PendingIntent openApp;
    private static final Bitmap[] ARTWORK = new Bitmap[COLORS.length];
    private static int track;
    private static boolean playing;
    private static long position;
    private static long positionTime;
    private static boolean timerVisible;
    private static boolean timerRunning;
    private static long timerBase;
    private static long timerLeft;
    private static final long SAMPLE_TIMER = 180_000L;

    private Samples() {}

    static void start(Context context) { start(context, Kind.TWO); }

    static void startMusic(Context context) { start(context, Kind.MUSIC); }

    static Kind current() { return kind; }

    static void start(Context context, Kind selected) {
        int error = IslandHub.calling() ? R.string.preview_call
                : IslandConfig.privateSharing(context) ? R.string.preview_private
                : !IslandConfig.prefs(context).getBoolean("enabled", false)
                || !IslandHub.connected() || !IslandConfig.unlocked(context) ? R.string.preview_setup : 0;
        if (error != 0) {
            android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        app = (android.app.Application) context.getApplicationContext();
        kind = selected;
        answered = shuffle = repeat = favorite = false;
        sampleStart = SystemClock.elapsedRealtime();
        lockStart = SystemClock.uptimeMillis();
        openApp = PendingIntent.getActivity(app, 7, new Intent(app, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        track = 0;
        playing = true;
        position = 41_000L;
        positionTime = SystemClock.elapsedRealtime();
        timerVisible = kind == Kind.TIMER || kind == Kind.TWO || kind == Kind.STACK;
        timerRunning = true;
        timerBase = SystemClock.elapsedRealtime() + SAMPLE_TIMER;
        MAIN.removeCallbacks(END);
        MAIN.postDelayed(END, 120_000L);
        publish();
    }

    static void stop() {
        MAIN.removeCallbacks(END);
        kind = null;
        IslandHub.preview(null);
    }

    static void refresh() {
        if (kind != null) publish();
    }

    private static String string(int id) { return app.getString(id); }

    private static IslandItem.Action command(int label, int role, Runnable run) {
        return new IslandItem.Action(string(label), role, null, run, "sample:" + label);
    }

    private static IslandItem.Builder sample(Kind type, String category) {
        String title = app.getResources().getStringArray(R.array.sample_titles)[type.ordinal()];
        String detail = app.getResources().getStringArray(R.array.sample_bodies)[type.ordinal()];
        return new IslandItem.Builder("sample:" + type, category).title(title).subtitle(detail)
                .open(openApp).packageName(app.getPackageName());
    }

    private static IslandItem card(Kind type) {
        return switch (type) {
            case COMPACT, EXPANDED -> {
                IslandItem.Builder alert = sample(type, IslandItem.ALERT).compactAlert(type == Kind.COMPACT)
                        .dismiss(Samples::stop);
                if (IslandConfig.prefs(app).getBoolean("previews", true)) alert.artwork(artwork(1));
                else alert.title(string(R.string.app_name)).subtitle(string(R.string.new_notification));
                yield alert.build();
            }
            case CALL -> {
                IslandItem.Builder call = sample(type, IslandItem.CALL);
                if (answered) {
                    call.clock(sampleStart, false).subtitle(string(R.string.sample_call))
                            .action(command(R.string.end_call, IslandItem.Action.END_CALL, Samples::stop));
                } else {
                    call.action(command(R.string.decline, IslandItem.Action.END_CALL, Samples::stop))
                            .action(command(R.string.answer, IslandItem.Action.ANSWER, () -> {
                                answered = true;
                                sampleStart = SystemClock.elapsedRealtime();
                                publish();
                            }));
                }
                yield call.build();
            }
            case NAVIGATION -> sample(type, IslandItem.NAVIGATION).symbol(IslandItem.SYMBOL_RIGHT).accent(0xff74c6ff).build();
            case DELIVERY -> sample(type, IslandItem.TRIP).trip(string(R.string.sample_minutes), 0)
                    .progress(65, false).milestones(new int[]{20, 50, 80}).build();
            case DOWNLOAD -> sample(type, IslandItem.PROGRESS).progress(42, false).build();
            case CHARGING -> sample(type, IslandItem.CHARGING).level(64).build();
            case HEADPHONES -> sample(type, IslandItem.HEADPHONES).build();
            case RINGER -> sample(type, IslandItem.RINGER).level(1).accent(0xffff9f0a).build();
            case CALENDAR -> sample(type, "calendar").clock(sampleStart + 900_000L, true).build();
            case SCORE -> sample(type, "sports").compactTitle("2–1").build();
            case FLIGHT, TRAIN -> sample(type, "travel").build();
            case BATTERY -> sample(type, "bluetooth").compactTitle("76%").build();
            case HOTSPOT -> sample(type, "hotspot").build();
            case RECORDING -> sample(type, "recording").clock(sampleStart, false).accent(0xffff5757).build();
            case DND -> sample(type, IslandItem.SYSTEM).accent(0xff5e5ce6).symbol(IslandItem.SYMBOL_MOON).build();
            case LOW_BATTERY -> sample(type, IslandItem.SYSTEM).level(20).accent(0xffff453a)
                    .symbol(IslandItem.SYMBOL_BATTERY).build();
            case FLASHLIGHT -> sample(type, IslandItem.SYSTEM).accent(0xffffd60a)
                    .symbol(IslandItem.SYMBOL_FLASHLIGHT).build();
            case AIRPLANE -> sample(type, IslandItem.SYSTEM).accent(0xffff9f0a)
                    .symbol(IslandItem.SYMBOL_AIRPLANE).build();
            case LOCKED, UNLOCK, FACE_UNLOCK, FINGERPRINT_UNLOCK -> {
                // The padlock closes, or the unlock motif plays, each time the sample starts.
                int symbol = type == Kind.FACE_UNLOCK ? IslandItem.SYMBOL_FACE
                        : type == Kind.FINGERPRINT_UNLOCK ? IslandItem.SYMBOL_FINGERPRINT : IslandItem.SYMBOL_LOCK;
                yield sample(type, IslandItem.LOCK).compactTitle("")
                        .level(type == Kind.LOCKED ? IslandItem.LOCK_CLOSING : IslandItem.LOCK_OPENING)
                        .symbol(symbol, lockStart).build();
            }
            // A sample payment. Its amount reads as dots, as real payments do by default.
            case PAYMENT -> sample(type, IslandItem.ALERT).accent(0xff30d158)
                    .symbol(IslandItem.SYMBOL_CARD_IN).dismiss(Samples::stop).build();
            // Wallet states each have their own colour and badge, so a glance tells them apart.
            case PAYMENT_PENDING -> sample(type, IslandItem.ALERT).accent(0xffff9f0a)
                    .symbol(IslandItem.SYMBOL_CARD_PENDING).dismiss(Samples::stop).build();
            case PAYMENT_FAILED -> sample(type, IslandItem.ALERT).accent(0xffff453a)
                    .symbol(IslandItem.SYMBOL_CARD_FAILED).dismiss(Samples::stop).build();
            case REFUND -> sample(type, IslandItem.ALERT).accent(0xff0a84ff)
                    .symbol(IslandItem.SYMBOL_CARD_IN).dismiss(Samples::stop).build();
            case CALL_ENDED -> sample(type, IslandItem.SYSTEM).accent(0xffff453a)
                    .symbol(IslandItem.SYMBOL_PHONE_DOWN).build();
            case TRANSFER -> sample(type, IslandItem.PROGRESS).accent(0xff0a84ff)
                    .symbol(IslandItem.SYMBOL_TRANSFER).progress(60, false).build();
            case TIMER_DONE -> sample(type, IslandItem.SYSTEM).accent(0xffff9f0a)
                    .symbol(IslandItem.SYMBOL_BELL, lockStart).build();
            case SILENT -> sample(type, IslandItem.RINGER).accent(0xffff534c)
                    .symbol(IslandItem.SYMBOL_BELL).level(0).build();
            case RING -> sample(type, IslandItem.RINGER).accent(0xffffffff)
                    .symbol(IslandItem.SYMBOL_BELL).level(2).build();
            case FULL -> sample(type, IslandItem.SYSTEM).accent(0xff51e889)
                    .symbol(IslandItem.SYMBOL_BATTERY).level(100).build();
            case WIFI -> sample(type, IslandItem.SYSTEM).accent(0xff71caff)
                    .symbol(IslandItem.SYMBOL_WIFI).build();
            case NFC -> sample(type, IslandItem.SYSTEM).accent(0xff77bdff)
                    .symbol(IslandItem.SYMBOL_NFC).build();
            case WEATHER -> sample(type, IslandItem.ACTIVITY).accent(0xffffe264)
                    .symbol(IslandItem.SYMBOL_SUN).build();
            case MISSED -> sample(type, IslandItem.SYSTEM).accent(0xffff534c)
                    .symbol(IslandItem.SYMBOL_PHONE_DOWN).build();
            case CAPTURE_END -> sample(type, IslandItem.SYSTEM).accent(0xffff534c)
                    .symbol(IslandItem.SYMBOL_NONE).build();
            case PAID -> sample(type, IslandItem.ALERT).accent(0xff30d158)
                    .symbol(IslandItem.SYMBOL_CARD_DONE).dismiss(Samples::stop).build();
            case PROCESSING -> sample(type, IslandItem.ALERT).accent(0xff459cff)
                    .symbol(IslandItem.SYMBOL_CARD_BUSY).dismiss(Samples::stop).build();
            case CANCELLED -> sample(type, IslandItem.ALERT).accent(0xffb9bbc5)
                    .symbol(IslandItem.SYMBOL_CARD_CANCEL).dismiss(Samples::stop).build();
            case ACTION -> sample(type, IslandItem.ALERT).accent(0xffffffff)
                    .symbol(IslandItem.SYMBOL_CARD_ACTION).dismiss(Samples::stop).build();
            case READY -> sample(type, IslandItem.ALERT).accent(0xff70caff)
                    .symbol(IslandItem.SYMBOL_NFC).dismiss(Samples::stop).build();
            case TAP -> sample(type, IslandItem.ALERT).accent(0xff30d158)
                    .symbol(IslandItem.SYMBOL_NFC).dismiss(Samples::stop).build();
            case PASS -> sample(type, IslandItem.ALERT).accent(0xffc3a2ff)
                    .symbol(IslandItem.SYMBOL_CARD).dismiss(Samples::stop).build();
            case KEY -> sample(type, IslandItem.ALERT).accent(0xffc3a2ff)
                    .symbol(IslandItem.SYMBOL_LOCK).dismiss(Samples::stop).build();
            case OPEN -> sample(type, IslandItem.ALERT).accent(0xffffffff)
                    .symbol(IslandItem.SYMBOL_CARD).dismiss(Samples::stop).build();
            default -> throw new IllegalArgumentException(type.name());
        };
    }

    private static void publish() {
        if (kind == null) return;
        if (IslandHub.calling() || IslandConfig.privateSharing(app) || !IslandConfig.unlocked(app)) {
            stop();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        List<IslandItem> items = new ArrayList<>(3);
        if (timerVisible) {
            IslandItem.Builder timer = sample(Kind.TIMER, IslandItem.TIMER)
                    .action(command(timerRunning ? R.string.pause : R.string.resume,
                            timerRunning ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, Samples::toggleTimer))
                    .action(command(R.string.cancel, IslandItem.Action.CANCEL, Samples::cancelTimer));
            // A sample three-minute countdown, so the ring shows the part that is left.
            timer.span(SAMPLE_TIMER);
            if (timerRunning) timer.clock(timerBase, true);
            else timer.subtitle(string(R.string.paused)).progress(Math.round(100f * timerLeft / SAMPLE_TIMER), false);
            items.add(timer.build());
        }
        int style = switch (kind) {
            case VINYL -> 0;
            case MINIMAL -> 1;
            case LYRICS -> 2;
            case PODCAST -> 3;
            case BOOK -> 4;
            default -> -1;
        };
        if (style >= 0 || kind == Kind.MUSIC || kind == Kind.TWO || kind == Kind.STACK) {
            long at = playing ? position + (now - positionTime) : position;
            IslandItem.Builder player = sample(style < 0 ? Kind.MUSIC : kind, IslandItem.MEDIA)
                    .level(style)
                    .artwork(artwork(track)).accent(COLORS[track][2])
                    .seek(ms -> {
                        position = ms;
                        positionTime = SystemClock.elapsedRealtime();
                        publish();
                    })
                    .media(playing, DURATION, Math.min(DURATION, at), now, 1f)
                    .controls(command(R.string.skip_previous, 0, () -> skip(-1)),
                            command(playing ? R.string.pause : R.string.play,
                                    playing ? IslandItem.Action.PAUSE : IslandItem.Action.RESUME, Samples::togglePlay),
                            command(R.string.skip_next, 0, () -> skip(1)));
            if (style < 3 || track != 0) player.title(app.getResources().getStringArray(R.array.sample_tracks)[track]);
            if (IslandConfig.prefs(app).getBoolean("media_actions", true)) {
                player.action(option(R.string.shuffle, shuffle, () -> shuffle = !shuffle))
                        .action(option(R.string.repeat, repeat, () -> repeat = !repeat))
                        .action(option(R.string.favorite, favorite, () -> favorite = !favorite));
            }
            if (IslandConfig.prefs(app).getBoolean("output", false)) player.output(string(R.string.sample_earbuds));
            items.add(player.build());
            position = Math.min(DURATION, at);
            positionTime = now;
        }
        if (kind == Kind.STACK) items.add(card(Kind.NAVIGATION));
        if (items.isEmpty()) {
            if (kind == Kind.TIMER) { stop(); return; }
            items.add(card(kind));
        }
        IslandHub.preview(items);
    }

    private static IslandItem.Action option(int label, boolean selected, Runnable toggle) {
        return new IslandItem.Action((selected ? "✓ " : "") + string(label), 0, null, () -> {
            toggle.run();
            publish();
        }, "sample:" + label);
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

    private static void skip(int direction) {
        track = Math.floorMod(track + direction, COLORS.length);
        position = 0L;
        positionTime = SystemClock.elapsedRealtime();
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
