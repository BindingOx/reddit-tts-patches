/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.KeyEvent;

import androidx.annotation.Nullable;

import java.util.function.Consumer;

import app.morphe.extension.reddit.patches.TextToSpeechPatch;
import app.morphe.extension.reddit.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

/**
 * Foreground service that keeps text to speech reading with the screen off and
 * shows media controls in the notification.
 * Declared in the manifest during patching.
 */
@SuppressWarnings("unused")
public final class SpeechService extends Service {

    private static final String ACTION_PREVIOUS_COMMENT =
            "app.morphe.TEXT_TO_SPEECH_PREVIOUS_COMMENT";
    private static final String ACTION_PREVIOUS_SENTENCE =
            "app.morphe.TEXT_TO_SPEECH_PREVIOUS_SENTENCE";
    private static final String ACTION_TOGGLE_PLAY_PAUSE =
            "app.morphe.TEXT_TO_SPEECH_TOGGLE_PLAY_PAUSE";
    private static final String ACTION_NEXT_SENTENCE =
            "app.morphe.TEXT_TO_SPEECH_NEXT_SENTENCE";
    private static final String ACTION_NEXT_COMMENT =
            "app.morphe.TEXT_TO_SPEECH_NEXT_COMMENT";
    private static final String ACTION_DISMISS = "app.morphe.TEXT_TO_SPEECH_DISMISS";

    private static final String CHANNEL_ID = "morphe_text_to_speech";
    private static final int NOTIFICATION_ID = 0x4D545453;
    private static final String MEDIA_SESSION_TAG = "morphe_text_to_speech";
    private static final String WAKE_LOCK_TAG = "morphe:text_to_speech";

    private static final int REQUEST_PREVIOUS_COMMENT = 0;
    private static final int REQUEST_PREVIOUS_SENTENCE = 1;
    private static final int REQUEST_TOGGLE_PLAY_PAUSE = 2;
    private static final int REQUEST_NEXT_SENTENCE = 3;
    private static final int REQUEST_NEXT_COMMENT = 4;
    private static final int REQUEST_DISMISS = 5;

    private static final int SMALL_ICON_ID = getDrawableId(
            "exo_notification_small_icon", android.R.drawable.ic_media_play);
    private static final int PREVIOUS_COMMENT_ICON_ID = getDrawableId(
            "exo_notification_previous", android.R.drawable.ic_media_previous);
    private static final int NEXT_COMMENT_ICON_ID = getDrawableId(
            "exo_notification_next", android.R.drawable.ic_media_next);
    private static final int PREVIOUS_SENTENCE_ICON_ID = getDrawableId(
            "icon_chevron_left", android.R.drawable.ic_media_rew);
    private static final int NEXT_SENTENCE_ICON_ID = getDrawableId(
            "icon_chevron_right", android.R.drawable.ic_media_ff);
    private static final int PLAY_ICON_ID = getDrawableId(
            "icon_play_fill", android.R.drawable.ic_media_play);
    private static final int PAUSE_ICON_ID = getDrawableId(
            "icon_pause_fill", android.R.drawable.ic_media_pause);

    /**
     * Service that is in the foreground, or null if there is none.
     */
    @Nullable
    private static SpeechService foregroundService;

    @Nullable
    private MediaSession mediaSession;
    @Nullable
    private PowerManager.WakeLock wakeLock;
    private boolean wakeLockHeld;

    public static void onStateChanged(SpeechReader.State state, @Nullable SpeechReader reader) {
        try {
            if (!Settings.TEXT_TO_SPEECH.get()
                    || state == SpeechReader.State.STOPPED
                    || reader == null) {
                stop();
                return;
            }

            SpeechService current = foregroundService;
            if (current != null) {
                current.applyState(reader, state);
                return;
            }

            if (state == SpeechReader.State.PLAYING) {
                try {
                    final Context context = Utils.getContext();
                    context.startForegroundService(new Intent(context, SpeechService.class));
                } catch (Exception ex) {
                    Logger.printException(() -> "Speech service start failure", ex);
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service state change failure", ex);
        }
    }

    public static void onSentence() {
        try {
            SpeechService current = foregroundService;
            if (current == null) return;
            SpeechReader currentReader = TextToSpeechPatch.getCurrentReader();
            SpeechReader.State state = getEffectiveState(currentReader);
            if (state == SpeechReader.State.STOPPED) return;

            NotificationManager manager = current.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.notify(NOTIFICATION_ID,
                        current.buildNotification(currentReader, state));
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service sentence update failure", ex);
        }
    }

    /**
     * Stopping a service that was started but is not yet in the foreground crashes the app.
     * Such a service instead stops itself once it is in the foreground.
     */
    static void stop() {
        try {
            SpeechService current = foregroundService;
            if (current != null) {
                foregroundService = null;
                current.releaseWakeLock();
                current.stopSelf();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service stop failure", ex);
        }
    }

    private static int getDrawableId(String name, int fallback) {
        final int id = ResourceUtils.getDrawableIdentifier(name);
        return id != 0 ? id : fallback;
    }

    private static SpeechReader.State getEffectiveState(@Nullable SpeechReader reader) {
        if (reader == null || !Settings.TEXT_TO_SPEECH.get()) {
            return SpeechReader.State.STOPPED;
        }
        return reader.getState();
    }

    private static void runReaderAction(Consumer<SpeechReader> action, String failureMessage) {
        try {
            Utils.runOnMainThread(() -> {
                try {
                    SpeechReader currentReader = TextToSpeechPatch.getCurrentReader();
                    if (currentReader != null) {
                        action.accept(currentReader);
                    }
                } catch (Exception ex) {
                    Logger.printException(() -> failureMessage, ex);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> failureMessage, ex);
        }
    }

    @Override
    public void onCreate() {
        try {
            super.onCreate();
            MediaSession session = new MediaSession(this, MEDIA_SESSION_TAG);
            mediaSession = session;
            session.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    runReaderAction(SpeechReader::resume, "Media session play failure");
                }

                @Override
                public void onPause() {
                    runReaderAction(SpeechReader::pause, "Media session pause failure");
                }

                @Override
                public void onStop() {
                    runReaderAction(SpeechReader::stop, "Media session stop failure");
                }

                @Override
                public void onSkipToNext() {
                    runReaderAction(SpeechReader::nextItem, "Media session skip next failure");
                }

                @Override
                public void onSkipToPrevious() {
                    runReaderAction(SpeechReader::previousItem,
                            "Media session skip previous failure");
                }

                @Override
                public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                    try {
                        if (!Settings.TEXT_TO_SPEECH.get()
                                || !Settings.TEXT_TO_SPEECH_HEADSET_BUTTON.get()) {
                            return false;
                        }
                        final KeyEvent event = getMediaButtonKeyEvent(mediaButtonIntent);
                        if (event != null) {
                            final int keyCode = event.getKeyCode();
                            if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK
                                    || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                                if (event.getAction() == KeyEvent.ACTION_DOWN
                                        && event.getRepeatCount() == 0) {
                                    if (TextToSpeechPatch.isDuplicateHeadsetButton(event)) {
                                        return true;
                                    }
                                    TextToSpeechPatch.markHeadsetButtonHandled(event);
                                }
                            }
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent);
                    } catch (Exception ex) {
                        Logger.printException(() -> "Media session button failure", ex);
                        return false;
                    }
                }
            });
            session.setActive(true);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service create failure", ex);
        }
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        try {
            SpeechReader currentReader = TextToSpeechPatch.getCurrentReader();
            SpeechReader.State state = getEffectiveState(currentReader);
            Notification notification = buildNotification(currentReader, state);
            try {
                startForegroundCompat(notification);
            } catch (Exception ex) {
                Logger.printException(() -> "Speech service foreground failure", ex);
                stopSelf();
                return START_NOT_STICKY;
            }

            foregroundService = this;
            handleIntent(intent);

            currentReader = TextToSpeechPatch.getCurrentReader();
            state = getEffectiveState(currentReader);
            if (state == SpeechReader.State.STOPPED) {
                releaseWakeLock();
                stopForeground(STOP_FOREGROUND_REMOVE);
                cancelNotification();
                stopSelf();
            } else {
                applyState(currentReader, state);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service start command failure", ex);
            stopForeground(STOP_FOREGROUND_REMOVE);
            cancelNotification();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        try {
            SpeechReader currentReader = TextToSpeechPatch.getCurrentReader();
            if (currentReader != null) {
                currentReader.stop();
            }
            stop();
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service task removed failure", ex);
            stop();
        }
    }

    @Override
    public void onDestroy() {
        try {
            if (foregroundService == this) {
                foregroundService = null;
            }
            releaseWakeLock();
            MediaSession session = mediaSession;
            mediaSession = null;
            if (session != null) {
                session.setActive(false);
                session.release();
            }
            // Android stops the service if it is paused in the background for a while.
            // Keep the notification then, as its buttons start the service again.
            if (getEffectiveState(TextToSpeechPatch.getCurrentReader()) != SpeechReader.State.PAUSED) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                cancelNotification();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service destroy failure", ex);
        } finally {
            super.onDestroy();
        }
    }

    @Nullable
    @Override
    public IBinder onBind(@Nullable Intent intent) {
        return null;
    }

    private void handleIntent(@Nullable Intent intent) {
        if (intent == null) return;
        final String action = intent.getAction();
        if (action == null) return;
        try {
            SpeechReader currentReader = TextToSpeechPatch.getCurrentReader();
            if (currentReader == null) return;
            switch (action) {
                case ACTION_PREVIOUS_COMMENT:
                    currentReader.previousItem();
                    break;
                case ACTION_PREVIOUS_SENTENCE:
                    currentReader.previousSentence();
                    break;
                case ACTION_TOGGLE_PLAY_PAUSE:
                    currentReader.togglePlayPause();
                    break;
                case ACTION_NEXT_SENTENCE:
                    currentReader.nextSentence();
                    break;
                case ACTION_NEXT_COMMENT:
                    currentReader.nextItem();
                    break;
                case ACTION_DISMISS:
                    currentReader.stop();
                    break;
                default:
                    break;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service notification action failure", ex);
        }
    }

    private void applyState(@Nullable SpeechReader reader, SpeechReader.State state) {
        try {
            if (state == SpeechReader.State.STOPPED
                    || reader == null
                    || !Settings.TEXT_TO_SPEECH.get()) {
                releaseWakeLock();
                stopForeground(STOP_FOREGROUND_REMOVE);
                cancelNotification();
                stopSelf();
                return;
            }

            final boolean playing = state == SpeechReader.State.PLAYING;
            Notification notification = buildNotification(reader, state);
            if (playing) {
                acquireWakeLock();
                try {
                    startForegroundCompat(notification);
                } catch (Exception ex) {
                    Logger.printException(() -> "Speech service foreground failure", ex);
                }
            } else {
                releaseWakeLock();
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) {
                    manager.notify(NOTIFICATION_ID, notification);
                }
                stopForeground(STOP_FOREGROUND_DETACH);
            }
            updateMediaSession(state);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service apply state failure", ex);
        }
    }

    private Notification buildNotification(@Nullable SpeechReader reader,
                                           SpeechReader.State state) {
        ensureChannel();
        final boolean playing = state == SpeechReader.State.PLAYING;
        String title = null;
        String text = "";
        if (reader != null) {
            title = TextToSpeechPatch.getItemAuthor(reader.getItemId());
            String sentence = reader.getSentence();
            if (sentence != null) {
                text = sentence;
            }
        }
        if (title == null || title.isEmpty()) {
            title = str("morphe_text_to_speech_title");
        }

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(SMALL_ICON_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColorized(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(playing);

        builder.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, PREVIOUS_COMMENT_ICON_ID),
                str("morphe_text_to_speech_previous_comment"),
                createActionIntent(ACTION_PREVIOUS_COMMENT, REQUEST_PREVIOUS_COMMENT)
        ).build());
        builder.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, PREVIOUS_SENTENCE_ICON_ID),
                str("morphe_text_to_speech_previous_sentence"),
                createActionIntent(ACTION_PREVIOUS_SENTENCE, REQUEST_PREVIOUS_SENTENCE)
        ).build());
        builder.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, playing ? PAUSE_ICON_ID : PLAY_ICON_ID),
                str(playing ? "morphe_text_to_speech_pause" : "morphe_text_to_speech_play"),
                createActionIntent(ACTION_TOGGLE_PLAY_PAUSE, REQUEST_TOGGLE_PLAY_PAUSE)
        ).build());
        builder.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, NEXT_SENTENCE_ICON_ID),
                str("morphe_text_to_speech_next_sentence"),
                createActionIntent(ACTION_NEXT_SENTENCE, REQUEST_NEXT_SENTENCE)
        ).build());
        builder.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, NEXT_COMMENT_ICON_ID),
                str("morphe_text_to_speech_next_comment"),
                createActionIntent(ACTION_NEXT_COMMENT, REQUEST_NEXT_COMMENT)
        ).build());

        MediaSession session = mediaSession;
        if (session != null) {
            builder.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 2, 4));
        }

        builder.setDeleteIntent(createActionIntent(ACTION_DISMISS, REQUEST_DISMISS));

        // Launching the app brings its task, with the reader, back to the front.
        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launchIntent != null) {
            builder.setContentIntent(PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }

        return builder.build();
    }

    private PendingIntent createActionIntent(String action, int requestCode) {
        return PendingIntent.getService(
                this,
                requestCode,
                new Intent(this, SpeechService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void ensureChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID,
                    str("morphe_text_to_speech_channel"),
                    NotificationManager.IMPORTANCE_LOW));
        }
    }

    private void cancelNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(NOTIFICATION_ID);
        }
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void updateMediaSession(SpeechReader.State state) {
        MediaSession session = mediaSession;
        if (session == null) return;
        final int playbackState = state == SpeechReader.State.PLAYING
                ? PlaybackState.STATE_PLAYING
                : PlaybackState.STATE_PAUSED;
        final long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_STOP;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(playbackState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                .build());
    }

    private void acquireWakeLock() {
        if (wakeLockHeld) return;
        if (wakeLock == null) {
            PowerManager manager = getSystemService(PowerManager.class);
            if (manager == null) return;
            wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
            wakeLock.setReferenceCounted(false);
        }
        wakeLock.acquire();
        wakeLockHeld = true;
    }

    private void releaseWakeLock() {
        if (wakeLock == null || !wakeLockHeld) return;
        try {
            wakeLock.release();
        } catch (Exception ex) {
            Logger.printException(() -> "Speech service wake lock release failure", ex);
        } finally {
            wakeLockHeld = false;
        }
    }

    @SuppressWarnings("deprecation")
    @Nullable
    private static KeyEvent getMediaButtonKeyEvent(@Nullable Intent intent) {
        if (intent == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
        }
        return intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
    }
}
