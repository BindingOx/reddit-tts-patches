/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SpeechSettingsTest {
    private static final float DELTA = 0.0001f;

    @Test
    public void clampsValuesToSupportedRange() {
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clamp(-1f), DELTA);
        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.clamp(0.19f), DELTA);
        assertEquals(2.5f, SpeechSettings.clamp(2.5f), DELTA);
        assertEquals(SpeechSettings.MAX_VALUE, SpeechSettings.clamp(4.01f), DELTA);
        assertEquals(SpeechSettings.MAX_VALUE, SpeechSettings.clamp(10f), DELTA);
        assertEquals(SpeechSettings.DEFAULT_VALUE, SpeechSettings.clamp(Float.NaN), DELTA);
    }

    @Test
    public void progressAndValueRoundTripInHundredthSteps() {
        for (int progress = 0; progress <= SpeechSettings.MAX_PROGRESS; progress++) {
            final float value = SpeechSettings.valueForProgress(progress);
            assertEquals(0.2f + progress * 0.01f, value, DELTA);
            assertEquals(progress, SpeechSettings.progressForValue(value));
        }
    }

    @Test
    public void progressClampsOutOfRangeValues() {
        assertEquals(0, SpeechSettings.progressForValue(-5f));
        assertEquals(SpeechSettings.MAX_PROGRESS, SpeechSettings.progressForValue(99f));
        assertEquals(0, SpeechSettings.progressForValue(SpeechSettings.MIN_VALUE));
        assertEquals(SpeechSettings.MAX_PROGRESS, SpeechSettings.progressForValue(SpeechSettings.MAX_VALUE));

        assertEquals(SpeechSettings.MIN_VALUE, SpeechSettings.valueForProgress(-10), DELTA);
        assertEquals(SpeechSettings.MAX_VALUE, SpeechSettings.valueForProgress(999), DELTA);
    }
}
