package dev.island.ui;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Taptic-style feedback mapped to Android 12+ VibratorManager primitives (Spec §6).
 * Capability checks for CLICK/TICK and THUD/LOW_TICK are cached independently so devices that
 * support only a subset of primitives still use the richest available waveform.
 */
final class Haptics {
    private static final AudioAttributes TOUCH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    private final Context context;
    private final Vibrator vibrator;
    private final boolean clickTickSupported;
    private final boolean thudLowTickSupported;
    private final boolean effects;
    private final boolean amplitude;

    Haptics(Context context) {
        this.context = context;
        VibratorManager manager = context.getSystemService(VibratorManager.class);
        Vibrator candidate = manager == null ? null : manager.getDefaultVibrator();
        vibrator = candidate != null && candidate.hasVibrator() ? candidate : null;
        clickTickSupported = vibrator != null && vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK);
        thudLowTickSupported = vibrator != null && vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK);
        effects = vibrator != null && vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_CLICK,
                VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_HEAVY_CLICK)
                == Vibrator.VIBRATION_EFFECT_SUPPORT_YES;
        amplitude = vibrator != null && vibrator.hasAmplitudeControl();
    }

    /** Long-press expand detent (PRIMITIVE_CLICK 0.85f). */
    void expand(View view) {
        play(view, clickTickSupported,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f).compose(),
                VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.createOneShot(14, amplitude ? 220 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.LONG_PRESS);
    }

    /** Auth / action success double-tap rising cadence (TICK 0.6f + CLICK 1.0f @ 65ms). */
    void success(View view) {
        play(view, clickTickSupported,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f, 0)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 65).compose(),
                VibrationEffect.EFFECT_DOUBLE_CLICK,
                VibrationEffect.createWaveform(new long[] {0, 10, 65, 16}, -1),
                HapticFeedbackConstants.CONFIRM);
    }

    /** Low battery / warning cadence (THUD 0.8f + LOW_TICK 0.7f @ 80ms). */
    void warning(View view) {
        play(view, thudLowTickSupported || clickTickSupported,
                () -> thudLowTickSupported
                        ? VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.8f, 0)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.7f, 80).compose()
                        : VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 0)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f, 80).compose(),
                VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.createWaveform(new long[] {0, 18, 80, 10}, -1),
                HapticFeedbackConstants.REJECT);
    }

    /** Transient system event such as charging or ringer toggle (PRIMITIVE_TICK 0.7f). */
    void notice(View view) {
        play(view, clickTickSupported,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.7f).compose(),
                VibrationEffect.EFFECT_TICK,
                VibrationEffect.createOneShot(8, amplitude ? 160 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Switching between stacked activities (PRIMITIVE_TICK 0.8f). */
    void tick(View view) {
        play(view, clickTickSupported,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f).compose(),
                VibrationEffect.EFFECT_TICK,
                VibrationEffect.createOneShot(7, amplitude ? 140 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Swipe dismiss / collapse subtle release tick (PRIMITIVE_LOW_TICK 0.5f). */
    void dismiss(View view) {
        play(view, thudLowTickSupported || clickTickSupported,
                () -> thudLowTickSupported
                        ? VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.5f).compose()
                        : VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f).compose(),
                VibrationEffect.EFFECT_TICK,
                VibrationEffect.createOneShot(6, amplitude ? 110 : VibrationEffect.DEFAULT_AMPLITUDE),
                HapticFeedbackConstants.CONTEXT_CLICK);
    }

    private interface Composed {
        VibrationEffect build();
    }

    private void play(View view, boolean usePrimitives, Composed composed, int effect,
            VibrationEffect pulse, int fallback) {
        if (vibrator == null) {
            if (view != null && view.isAttachedToWindow()) {
                view.performHapticFeedback(fallback);
            }
            return;
        }
        if (Settings.System.getInt(context.getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) {
            return;
        }
        try {
            VibrationEffect pattern;
            if (usePrimitives) {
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
