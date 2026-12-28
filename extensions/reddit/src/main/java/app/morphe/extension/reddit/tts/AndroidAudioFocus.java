/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Requests audio focus for reading, so other media and calls pause it.
 */
public final class AndroidAudioFocus implements SpeechAudioFocus.Access {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AudioFocusRequest focusRequest;
    @Nullable
    private SpeechAudioFocus speechAudioFocus;

    public AndroidAudioFocus() {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(this::onAudioFocusChange, mainHandler)
                .build();
    }

    public void setSpeechAudioFocus(SpeechAudioFocus speechAudioFocus) {
        this.speechAudioFocus = speechAudioFocus;
    }

    private void onAudioFocusChange(int focusChange) {
        try {
            SpeechAudioFocus focus = speechAudioFocus;
            if (focus == null) return;
            switch (focusChange) {
                case AudioManager.AUDIOFOCUS_LOSS:
                    focus.onLoss();
                    break;
                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                    focus.onTransientLoss();
                    break;
                case AudioManager.AUDIOFOCUS_GAIN:
                    focus.onGain();
                    break;
                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                    // Notification sounds can duck briefly; reading continues.
                    break;
                default:
                    break;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Audio focus change failure", ex);
        }
    }

    @Override
    public boolean request() {
        try {
            AudioManager manager = Utils.getContext().getSystemService(AudioManager.class);
            if (manager == null) return false;
            return manager.requestAudioFocus(focusRequest)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Exception ex) {
            Logger.printException(() -> "Audio focus request failure", ex);
            return false;
        }
    }

    @Override
    public void abandon() {
        try {
            AudioManager manager = Utils.getContext().getSystemService(AudioManager.class);
            if (manager != null) {
                manager.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Audio focus abandon failure", ex);
        }
    }
}
