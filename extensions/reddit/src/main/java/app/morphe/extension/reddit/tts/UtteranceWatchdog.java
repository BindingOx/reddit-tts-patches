/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import java.util.HashSet;
import java.util.Set;

/**
 * Decides when an active utterance has stalled and whether it may be retried.
 */
final class UtteranceWatchdog {
    private static final int STALLED_CHECKS = 2;

    private final Set<String> retriedIds = new HashSet<>();
    private String activeUtteranceId;
    private int idleChecks;

    void begin(String utteranceId) {
        activeUtteranceId = utteranceId;
        idleChecks = 0;
    }

    void clear() {
        activeUtteranceId = null;
        idleChecks = 0;
    }

    boolean isActive(String utteranceId) {
        return activeUtteranceId != null && activeUtteranceId.equals(utteranceId);
    }

    boolean isStalled(boolean speaking) {
        if (activeUtteranceId == null) return false;
        if (speaking) {
            idleChecks = 0;
            return false;
        }
        return ++idleChecks >= STALLED_CHECKS;
    }

    boolean canRetry(String utteranceId) {
        return retriedIds.add(utteranceId);
    }
}
