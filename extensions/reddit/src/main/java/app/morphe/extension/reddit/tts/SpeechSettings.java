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
    public static final float MIN_VALUE = 0.2f;
    public static final float MAX_VALUE = 4.0f;
    public static final float DEFAULT_VALUE = 1.0f;

    private static final int MIN_HUNDREDTHS = 20;
    private static final int MAX_HUNDREDTHS = 400;
    public static final int MAX_PROGRESS = MAX_HUNDREDTHS - MIN_HUNDREDTHS;

    private SpeechSettings() {
    }

    public static float clamp(float value) {
        if (Float.isNaN(value)) return DEFAULT_VALUE;
        if (value < MIN_VALUE) return MIN_VALUE;
        if (value > MAX_VALUE) return MAX_VALUE;
        return value;
    }

    /**
     * Converts a setting value to a seek bar position, in 0.01 steps.
     */
    public static int progressForValue(float value) {
        final float clamped = clamp(value);
        return Math.round(clamped * 100f) - MIN_HUNDREDTHS;
    }

    /**
     * Converts a seek bar position to a setting value, in 0.01 steps.
     */
    public static float valueForProgress(int progress) {
        final int clamped = Math.max(0, Math.min(MAX_PROGRESS, progress));
        return (MIN_HUNDREDTHS + clamped) / 100f;
    }
}
