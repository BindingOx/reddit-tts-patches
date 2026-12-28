/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

/**
 * Pauses reading when other media starts or a call comes in, and resumes it when the call ends.
 * No Android code.
 */
public final class SpeechAudioFocus {
    public interface Access {
        boolean request();

        void abandon();
    }

    private final Access access;
    private final Runnable pause;
    private final Runnable resume;
    private boolean held;
    private boolean resumeOnGain;
    private SpeechReader.State lastState = SpeechReader.State.STOPPED;

    public SpeechAudioFocus(Access access, Runnable pause, Runnable resume) {
        this.access = access;
        this.pause = pause;
        this.resume = resume;
    }

    public void onStateChanged(SpeechReader.State state) {
        lastState = state;
        switch (state) {
            case PLAYING:
                resumeOnGain = false;
                if (!held) {
                    held = access.request();
                }
                break;
            case PAUSED:
                // During a call keep the request so we are told when it ends.
                if (!resumeOnGain) {
                    abandonIfHeld();
                }
                break;
            case STOPPED:
                resumeOnGain = false;
                abandonIfHeld();
                break;
        }
    }

    public void onLoss() {
        resumeOnGain = false;
        abandonIfHeld();
        pause.run();
    }

    public void onTransientLoss() {
        if (lastState != SpeechReader.State.PLAYING) return;
        resumeOnGain = true;
        pause.run();
    }

    public void onGain() {
        if (!resumeOnGain) return;
        resumeOnGain = false;
        resume.run();
    }

    private void abandonIfHeld() {
        if (!held) return;
        held = false;
        access.abandon();
    }
}
