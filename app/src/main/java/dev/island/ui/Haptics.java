package dev.island.ui;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import dev.island.IslandConfig;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Taptic-style feedback. Phones with haptic primitives (Pixel and other premium actuators) get
 * composed clicks, the closest Android gets to the Taptic Engine. Phones with tuned predefined
 * effects use those. Everything else gets very short single pulses, which read as a tap rather
 * than a buzz on both linear and rotating motors.
 */
public final class Haptics {
    private static final AudioAttributes TOUCH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    private final Context context;
    private final Vibrator vibrator;
    private final boolean primitives;
    private long lastNotice = -1000;
    private final boolean amplitude;

    Haptics(Context context) {
        this.context = context;
        Vibrator candidate;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager = context.getSystemService(VibratorManager.class);
            candidate = manager == null ? null : manager.getDefaultVibrator();
        } else {
            candidate = context.getSystemService(Vibrator.class);
        }
        vibrator = candidate != null && candidate.hasVibrator() ? candidate : null;
        // Android 10 cannot report haptic primitives. Use the support check from Android 11.
        primitives = vibrator != null && Build.VERSION.SDK_INT >= 30 && vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK);
        amplitude = vibrator != null && vibrator.hasAmplitudeControl();
    }

    /** Play the same effect as a long press, using the phone's supported actuator. */
    public static boolean preview(View button) {
        Haptics feedback = new Haptics(button.getContext());
        if (feedback.vibrator == null || !feedback.enabled()) return false;
        feedback.expand(button);
        return true;
    }

    /** Touch and hold opens the island, like Apple's medium impact. */
    void expand(View view) {
        play(view, EXPAND, VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.createOneShot(14, amplitude ? 230 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.LONG_PRESS);
    }

    /** Switching activities with a swipe. */
    void tick(View view) {
        play(view, TICK, VibrationEffect.EFFECT_TICK,
                VibrationEffect.createOneShot(7, amplitude ? 140 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.CLOCK_TICK);
    }

    /** System events that arrive on their own, such as power or the ringer switch. */
    void notice(View view) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotice < 650 || !IslandConfig.prefs(context).getBoolean("event_haptics", true)) return;
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (notifications == null || audio == null ||
                notifications.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL
                || audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT) return;
        lastNotice = now;
        play(view, NOTICE, VibrationEffect.EFFECT_DOUBLE_CLICK,
                VibrationEffect.createWaveform(new long[] {0, 12, 70, 16}, -1),
                // Android 10 has no Confirm feedback constant and would play nothing.
                Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private static final int EXPAND = 0, TICK = 1, NOTICE = 2;

    /** Haptic primitives exist from Android 11, and only run where the vibrator supports them. */
    @android.annotation.TargetApi(30)
    private static VibrationEffect composed(int kind) {
        switch (kind) {
            case EXPAND:
                return VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f).compose();
            case TICK:
                return VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f).compose();
            default:
                return VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.7f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 70).compose();
        }
    }

    private boolean enabled() {
        return IslandConfig.prefs(context).getBoolean("haptics", true) && IslandConfig.unlocked(context)
                && Settings.System.getInt(context.getContentResolver(),
                        Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0;
    }

    private void play(View view, int kind, int effect, VibrationEffect pulse, int fallback) {
        if (!enabled()) return;
        if (vibrator == null) {
            if (view != null && view.isAttachedToWindow()) {
                view.performHapticFeedback(fallback);
            }
            return;
        }
        try {
            VibrationEffect pattern;
            if (primitives && Build.VERSION.SDK_INT >= 30) {
                pattern = composed(kind);
            } else if (Build.VERSION.SDK_INT >= 30
                    && vibrator.areAllEffectsSupported(effect) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES) {
                // Android 10 cannot confirm support either, which the short pulse below covers.
                pattern = VibrationEffect.createPredefined(effect);
            } else {
                pattern = pulse;
            }
            vibrator.vibrate(pattern, TOUCH);
        } catch (RuntimeException unsupported) {
            if (view != null && view.isAttachedToWindow()) {
                view.performHapticFeedback(fallback);
            }
        }
    }
}
