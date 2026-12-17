package dev.island.ui;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

import dev.island.Prefs;

/**
 * Taptic-style feedback. Phones with haptic primitives (Pixel and other premium actuators) get
 * composed clicks, the closest Android gets to the Taptic Engine. Phones with tuned predefined
 * effects use those. Everything else gets very short single pulses, which read as a tap rather
 * than a buzz on both linear and rotating motors.
 */
final class Haptics {
    private static final AudioAttributes TOUCH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    private final Context context;
    private final Vibrator vibrator;
    private final boolean primitives;
    private final boolean effects;
    private final boolean amplitude;

    Haptics(Context context) {
        this.context = context;
        VibratorManager manager = context.getSystemService(VibratorManager.class);
        Vibrator candidate = manager == null ? null : manager.getDefaultVibrator();
        vibrator = candidate != null && candidate.hasVibrator() ? candidate : null;
        primitives = vibrator != null && vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK);
        effects = vibrator != null && vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_CLICK,
                VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_HEAVY_CLICK)
                == Vibrator.VIBRATION_EFFECT_SUPPORT_YES;
        amplitude = vibrator != null && vibrator.hasAmplitudeControl();
    }

    /** Touch and hold opens the island, like Apple's medium impact. */
    void expand(View view) {
        play(view, () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f).compose(),
                VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.createOneShot(14, amplitude ? 230 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.LONG_PRESS);
    }

    /** Switching activities with a swipe. */
    void tick(View view) {
        play(view, () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f).compose(),
                VibrationEffect.EFFECT_TICK,
                VibrationEffect.createOneShot(7, amplitude ? 140 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.CLOCK_TICK);
    }

    /** System events that arrive on their own, such as power or the ringer switch. */
    void notice(View view) {
        play(view, () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.7f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 70).compose(),
                VibrationEffect.EFFECT_DOUBLE_CLICK,
                VibrationEffect.createWaveform(new long[] {0, 12, 70, 16}, -1),
                HapticFeedbackConstants.CONFIRM);
    }

    private interface Composed {
        VibrationEffect build();
    }

    private void play(View view, Composed composed, int effect, VibrationEffect pulse, int fallback) {
        if (vibrator == null) {
            if (view != null && view.isAttachedToWindow()) {
                view.performHapticFeedback(fallback);
            }
            return;
        }
        if (Settings.System.getInt(context.getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0
                || !Prefs.on(Prefs.of(context), Prefs.HAPTICS)) {
            return;
        }
        try {
            VibrationEffect pattern;
            if (primitives) {
                pattern = composed.build();
            } else if (effects) {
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
