/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UtteranceWatchdogTest {

    @Test
    public void beginAndClearControlActiveUtterance() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();

        assertFalse(watchdog.isActive("utterance-1"));

        watchdog.begin("utterance-1");
        assertTrue(watchdog.isActive("utterance-1"));
        assertFalse(watchdog.isActive("utterance-2"));

        watchdog.clear();
        assertFalse(watchdog.isActive("utterance-1"));

        watchdog.begin("utterance-1");
        watchdog.begin("utterance-2");
        assertFalse(watchdog.isActive("utterance-1"));
        assertTrue(watchdog.isActive("utterance-2"));
    }

    @Test
    public void stalledAfterTwoNonSpeakingChecksInARow() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();
        watchdog.begin("utterance-1");

        assertFalse(watchdog.isStalled(false));
        assertTrue(watchdog.isStalled(false));
        assertTrue(watchdog.isStalled(false));
    }

    @Test
    public void speakingResetsIdleChecks() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();
        watchdog.begin("utterance-1");

        assertFalse(watchdog.isStalled(false));
        assertFalse(watchdog.isStalled(true));
        assertFalse(watchdog.isStalled(false));
        assertTrue(watchdog.isStalled(false));
    }

    @Test
    public void beginResetsIdleChecks() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();
        watchdog.begin("utterance-1");

        assertFalse(watchdog.isStalled(false));
        watchdog.begin("utterance-1");
        assertFalse(watchdog.isStalled(false));
        assertTrue(watchdog.isStalled(false));
    }

    @Test
    public void nothingActiveIsNeverStalled() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();

        assertFalse(watchdog.isStalled(false));
        assertFalse(watchdog.isStalled(false));
        assertFalse(watchdog.isStalled(true));

        watchdog.begin("utterance-1");
        watchdog.clear();
        assertFalse(watchdog.isStalled(false));
        assertFalse(watchdog.isStalled(false));
    }

    @Test
    public void canRetryOnlyOncePerUtteranceId() {
        UtteranceWatchdog watchdog = new UtteranceWatchdog();

        assertTrue(watchdog.canRetry("utterance-1"));
        assertFalse(watchdog.canRetry("utterance-1"));
        assertTrue(watchdog.canRetry("utterance-2"));

        watchdog.begin("utterance-3");
        assertTrue(watchdog.canRetry("utterance-3"));
        watchdog.clear();
        assertFalse(watchdog.canRetry("utterance-3"));
    }
}
