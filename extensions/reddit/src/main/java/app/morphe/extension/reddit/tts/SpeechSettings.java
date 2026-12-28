/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

/**
 * Pure math helpers for the text to speech pitch and speed settings.
 */
public final class SpeechSettings {
    public static final float MIN_VALUE = 0.5f;
    public static final float MAX_SPEED = 4.0f;
    public static final float MAX_PITCH = 2.0f;
    public static final float DEFAULT_VALUE = 1.0f;
    public static final float STEP = 0.05f;
    public static final float[] SPEED_PRESETS = {0.8f, 1f, 1.25f, 1.5f, 2f};

    private static final int MIN_HUNDREDTHS = 50;
    private static final int MAX_SPEED_HUNDREDTHS = 400;
    private static final int MAX_PITCH_HUNDREDTHS = 200;
    private static final int STEP_HUNDREDTHS = 5;

    private SpeechSettings() {
    }

    public static float clampSpeed(float value) {
        return clamp(value, MIN_VALUE, MAX_SPEED);
    }

    public static float clampPitch(float value) {
        return clamp(value, MIN_VALUE, MAX_PITCH);
    }

    public static float stepSpeed(float value, int direction) {
        return step(value, direction, MAX_SPEED);
    }

    public static float stepPitch(float value, int direction) {
        return step(value, direction, MAX_PITCH);
    }

    /**
     * True when the two values are equal after rounding to hundredths.
     */
    public static boolean isPreset(float value, float preset) {
        return Math.round(value * 100f) == Math.round(preset * 100f);
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) return DEFAULT_VALUE;
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private static float step(float value, int direction, float maxValue) {
        final int clamped = Math.max(MIN_HUNDREDTHS, Math.min(
                Math.round(maxValue * 100f), Math.round(clamp(value, MIN_VALUE, maxValue) * 100f)));
        final int stepped;
        if (direction > 0) {
            stepped = (clamped / STEP_HUNDREDTHS + 1) * STEP_HUNDREDTHS;
        } else if (direction < 0) {
            stepped = ((clamped - 1) / STEP_HUNDREDTHS) * STEP_HUNDREDTHS;
        } else {
            stepped = clamped;
        }
        final int maxHundredths = Math.round(maxValue * 100f);
        return Math.max(MIN_HUNDREDTHS, Math.min(maxHundredths, stepped)) / 100f;
    }
}
