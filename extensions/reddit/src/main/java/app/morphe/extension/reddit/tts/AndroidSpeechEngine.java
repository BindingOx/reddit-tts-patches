/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static app.morphe.extension.shared.StringRef.str;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.annotation.Nullable;

import app.morphe.extension.reddit.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Reads text with the default text to speech engine of Android.
 */
public final class AndroidSpeechEngine implements SpeechReader.Engine {
    private static final long DELIMITER_DURATION_MS = 400L;
    private static final long WAITING_TOAST_DELAY_MS = 600L;
    private static final int DELIMITER_BEEP_VOLUME = 40;
    private static final int DELIMITER_BEEP_DURATION_MS = 100;
    private static final long DELIMITER_BEEP_RELEASE_DELAY_MS = 150L;
    private static final long WATCHDOG_INTERVAL_MS = 1000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final UtteranceWatchdog watchdog = new UtteranceWatchdog();

    @Nullable
    private TextToSpeech textToSpeech;
    /**
     * Identifies the current TextToSpeech instance, so callbacks of an old instance are ignored.
     */
    private int instanceGeneration;
    private boolean ready;
    @Nullable
    private String pendingText;
    @Nullable
    private String pendingUtteranceId;
    @Nullable
    private String pendingDelimiterUtteranceId;
    @Nullable
    private SpeechReader reader;
    private boolean waitingToastPending;
    private int waitingToastToken;

    public AndroidSpeechEngine() {
    }

    public void setReader(SpeechReader reader) {
        this.reader = reader;
    }

    private void ensureTextToSpeech() {
        if (textToSpeech != null) return;
        final int generation = ++instanceGeneration;
        textToSpeech = new TextToSpeech(Utils.getContext(),
                status -> mainHandler.post(() -> onInit(generation, status)));
    }

    private void onInit(final int generation, int status) {
        if (generation != instanceGeneration) return;
        if (status != TextToSpeech.SUCCESS) {
            handleInitFailure();
            return;
        }

        final TextToSpeech tts = textToSpeech;
        if (tts == null) {
            handleInitFailure();
            return;
        }
        ready = true;
        cancelWaitingToast();

        tts.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());

        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
            }

            @Override
            public void onDone(String utteranceId) {
                notifyUtteranceDone(generation, utteranceId);
            }

            @Override
            public void onError(String utteranceId) {
                notifyUtteranceDone(generation, utteranceId);
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                notifyUtteranceDone(generation, utteranceId);
            }

            @Override
            public void onStop(String utteranceId, boolean interrupted) {
            }
        });

        String text = pendingText;
        String utteranceId = pendingUtteranceId;
        String delimiterId = pendingDelimiterUtteranceId;
        pendingText = null;
        pendingUtteranceId = null;
        pendingDelimiterUtteranceId = null;

        if (text != null && utteranceId != null) {
            speakNow(tts, text, utteranceId, generation);
        } else if (delimiterId != null) {
            playDelimiterNow(tts, delimiterId, generation);
        }
    }

    private void handleInitFailure() {
        cancelWaitingToast();
        watchdog.clear();
        ready = false;
        pendingText = null;
        pendingUtteranceId = null;
        pendingDelimiterUtteranceId = null;
        TextToSpeech tts = textToSpeech;
        textToSpeech = null;
        instanceGeneration++;
        if (tts != null) {
            tts.shutdown();
        }

        Utils.showToastShort(str("morphe_text_to_speech_init_failed"));

        SpeechReader currentReader = reader;
        if (currentReader != null) {
            currentReader.stop();
        }
    }

    @Override
    public void speak(String text, String utteranceId) {
        ensureTextToSpeech();
        if (ready) {
            TextToSpeech tts = textToSpeech;
            if (tts != null) {
                speakNow(tts, text, utteranceId, instanceGeneration);
            }
            return;
        }

        pendingText = text;
        pendingUtteranceId = utteranceId;
        pendingDelimiterUtteranceId = null;
        scheduleWaitingToast();
    }

    private void scheduleWaitingToast() {
        if (waitingToastPending) return;
        waitingToastPending = true;
        final int token = ++waitingToastToken;
        mainHandler.postDelayed(() -> {
            if (!waitingToastPending || token != waitingToastToken) return;
            waitingToastPending = false;
            if (!ready && textToSpeech != null) {
                Utils.showToastShort(str("morphe_text_to_speech_initializing"));
            }
        }, WAITING_TOAST_DELAY_MS);
    }

    private void cancelWaitingToast() {
        waitingToastPending = false;
        waitingToastToken++;
    }

    private void speakNow(TextToSpeech tts, String text, String utteranceId, int generation) {
        tts.setPitch(SpeechSettings.clampPitch(Settings.TEXT_TO_SPEECH_PITCH.get()));
        tts.setSpeechRate(SpeechSettings.clampSpeed(Settings.TEXT_TO_SPEECH_SPEED.get()));
        int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
        if (result == TextToSpeech.ERROR) {
            if (watchdog.canRetry(utteranceId)) {
                Logger.printDebug(() -> "Speech failed, retrying " + utteranceId);
                shutdown();
                speak(text, utteranceId);
            } else {
                notifyUtteranceDone(generation, utteranceId);
            }
            return;
        }
        watchdog.begin(utteranceId);
        scheduleWatchdogCheck(tts, text, utteranceId, generation, false);
    }

    @Override
    public void playDelimiter(String utteranceId) {
        ensureTextToSpeech();
        if (ready) {
            TextToSpeech tts = textToSpeech;
            if (tts != null) {
                playDelimiterNow(tts, utteranceId, instanceGeneration);
            }
            return;
        }

        pendingText = null;
        pendingUtteranceId = null;
        pendingDelimiterUtteranceId = utteranceId;
    }

    private void playDelimiterNow(TextToSpeech tts, String utteranceId, int generation) {
        playDelimiterBeep();
        int result = tts.playSilentUtterance(
                DELIMITER_DURATION_MS, TextToSpeech.QUEUE_FLUSH, utteranceId);
        if (result == TextToSpeech.ERROR) {
            notifyUtteranceDone(generation, utteranceId);
            return;
        }
        watchdog.begin(utteranceId);
        scheduleWatchdogCheck(tts, null, utteranceId, generation, true);
    }

    private void scheduleWatchdogCheck(final TextToSpeech tts, @Nullable final String text,
                                       final String utteranceId, final int generation,
                                       final boolean delimiter) {
        mainHandler.postDelayed(() -> {
            if (generation != instanceGeneration || !watchdog.isActive(utteranceId)) return;
            if (watchdog.isStalled(tts.isSpeaking())) {
                if (delimiter) {
                    notifyUtteranceDone(generation, utteranceId);
                } else if (watchdog.canRetry(utteranceId)) {
                    Logger.printDebug(() -> "Speech stalled, retrying " + utteranceId);
                    shutdown();
                    speak(text, utteranceId);
                } else {
                    notifyUtteranceDone(generation, utteranceId);
                }
                return;
            }
            scheduleWatchdogCheck(tts, text, utteranceId, generation, delimiter);
        }, WATCHDOG_INTERVAL_MS);
    }

    private void playDelimiterBeep() {
        ToneGenerator toneGenerator = null;
        try {
            toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, DELIMITER_BEEP_VOLUME);
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, DELIMITER_BEEP_DURATION_MS);
            final ToneGenerator releaseTarget = toneGenerator;
            mainHandler.postDelayed(() -> {
                try {
                    releaseTarget.release();
                } catch (Exception ex) {
                    Logger.printException(() -> "Failed to release delimiter tone", ex);
                }
            }, DELIMITER_BEEP_RELEASE_DELAY_MS);
        } catch (Exception ex) {
            Logger.printException(() -> "Failed to play delimiter tone", ex);
            if (toneGenerator != null) {
                try {
                    toneGenerator.release();
                } catch (Exception releaseEx) {
                    Logger.printException(() -> "Failed to release delimiter tone", releaseEx);
                }
            }
        }
    }

    @Override
    public void stop() {
        cancelWaitingToast();
        watchdog.clear();
        pendingText = null;
        pendingUtteranceId = null;
        pendingDelimiterUtteranceId = null;
        TextToSpeech tts = textToSpeech;
        if (tts != null && ready) {
            tts.stop();
        }
    }

    /**
     * Releases the current TextToSpeech instance, so it is created again on the next speak.
     */
    public void shutdown() {
        cancelWaitingToast();
        watchdog.clear();
        pendingText = null;
        pendingUtteranceId = null;
        pendingDelimiterUtteranceId = null;
        ready = false;
        TextToSpeech tts = textToSpeech;
        textToSpeech = null;
        instanceGeneration++;
        if (tts != null) {
            tts.shutdown();
        }
    }

    private void notifyUtteranceDone(final int generation, final String utteranceId) {
        mainHandler.post(() -> {
            if (generation != instanceGeneration) return;
            if (watchdog.isActive(utteranceId)) {
                watchdog.clear();
            }
            SpeechReader currentReader = reader;
            if (currentReader != null) {
                currentReader.onUtteranceDone(utteranceId);
            }
        });
    }
}
