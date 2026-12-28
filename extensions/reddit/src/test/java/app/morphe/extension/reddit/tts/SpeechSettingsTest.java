/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpeechSettingsTest {
    private static final float DELTA = 0.0001f;

    @Test
    public void clampsSpeedToSupportedRange() {
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clampSpeed(-1f), DELTA);
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clampSpeed(0.49f), DELTA);
        assertEquals(2.5f, SpeechSettings.clampSpeed(2.5f), DELTA);
        assertEquals(SpeechSettings.MAX_SPEED, SpeechSettings.clampSpeed(4.01f), DELTA);
        assertEquals(SpeechSettings.MAX_SPEED, SpeechSettings.clampSpeed(10f), DELTA);
        assertEquals(SpeechSettings.DEFAULT_VALUE, SpeechSettings.clampSpeed(Float.NaN), DELTA);
    }

    @Test
    public void clampsPitchToSupportedRange() {
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clampPitch(-1f), DELTA);
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clampPitch(0.49f), DELTA);
        assertEquals(1.5f, SpeechSettings.clampPitch(1.5f), DELTA);
        assertEquals(SpeechSettings.MAX_PITCH, SpeechSettings.clampPitch(2.01f), DELTA);
        assertEquals(SpeechSettings.MAX_PITCH, SpeechSettings.clampPitch(10f), DELTA);
        assertEquals(SpeechSettings.DEFAULT_VALUE, SpeechSettings.clampPitch(Float.NaN), DELTA);
    }

    @Test
    public void stepSnapsOffGridValuesToNextMark() {
        assertEquals(1.15f, SpeechSettings.stepSpeed(1.13f, 1), DELTA);
        assertEquals(1.10f, SpeechSettings.stepSpeed(1.13f, -1), DELTA);
        assertEquals(0.85f, SpeechSettings.stepPitch(0.83f, 1), DELTA);
        assertEquals(0.80f, SpeechSettings.stepPitch(0.83f, -1), DELTA);
    }

    @Test
    public void stepMovesBetweenMarks() {
        assertEquals(1.05f, SpeechSettings.stepSpeed(1.0f, 1), DELTA);
        assertEquals(0.95f, SpeechSettings.stepSpeed(1.0f, -1), DELTA);
        assertEquals(1.05f, SpeechSettings.stepPitch(1.0f, 1), DELTA);
        assertEquals(0.95f, SpeechSettings.stepPitch(1.0f, -1), DELTA);
    }

    @Test
    public void stepStaysWithinLimits() {
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.stepSpeed(0.5f, -1), DELTA);
        assertEquals(SpeechSettings.MAX_SPEED, SpeechSettings.stepSpeed(4.0f, 1), DELTA);
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.stepPitch(0.5f, -1), DELTA);
        assertEquals(SpeechSettings.MAX_PITCH, SpeechSettings.stepPitch(2.0f, 1), DELTA);
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.stepSpeed(0.1f, -1), DELTA);
        assertEquals(SpeechSettings.MAX_PITCH, SpeechSettings.stepPitch(9f, 1), DELTA);
    }

    @Test
    public void twentyStepsFromDefaultIsExact() {
        float value = SpeechSettings.DEFAULT_VALUE;
        for (int i = 0; i < 20; i++) {
            value = SpeechSettings.stepSpeed(value, 1);
        }
        assertEquals(2.0f, value, 0f);
        assertEquals(Float.floatToIntBits(2.0f), Float.floatToIntBits(value));
    }

    @Test
    public void isPresetComparesHundredths() {
        assertTrue(SpeechSettings.isPreset(1.0f, 1f));
        assertTrue(SpeechSettings.isPreset(1.001f, 1f));
        assertFalse(SpeechSettings.isPreset(1.01f, 1f));
        for (float preset : SpeechSettings.SPEED_PRESETS) {
            assertTrue(SpeechSettings.isPreset(preset, preset));
        }
        assertTrue(SpeechSettings.isPreset(1.25f, 1.25f));
        assertFalse(SpeechSettings.isPreset(1.24f, 1.25f));
    }
}
