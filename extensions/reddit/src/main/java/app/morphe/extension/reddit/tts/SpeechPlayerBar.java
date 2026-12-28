/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.reddit.tts;

import static app.morphe.extension.shared.StringRef.str;
import static app.morphe.extension.shared.ui.ColorAlpha.scaleAlpha;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Locale;

import app.morphe.extension.reddit.patches.TextToSpeechPatch;
import app.morphe.extension.reddit.settings.RedditActivityHook;
import app.morphe.extension.reddit.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.Dim;

/**
 * Bottom bar with the playback buttons and the voice panel of the text to speech patch.
 */
public final class SpeechPlayerBar extends LinearLayout {
    private static final int ACTION_BAR_ROOT_ID =
            ResourceUtils.getIdentifier(ResourceType.ID, "action_bar_root");
    private static final int ICON_STOP =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_stop_fill");
    private static final int ICON_CARET_UP =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_caret_up");
    private static final int ICON_CARET_LEFT =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_caret_left");
    private static final int ICON_PLAY =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_play_fill");
    private static final int ICON_PAUSE =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_pause_fill");
    private static final int ICON_CARET_RIGHT =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_caret_right");
    private static final int ICON_CARET_DOWN =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_caret_down");
    private static final int ICON_SETTINGS =
            ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "icon_settings");

    private static final float RIPPLE_ALPHA = 0.25f;
    private static final float DIVIDER_ALPHA = 0.2f;
    private static final float DISABLED_COMMENT_ALPHA = 0.4f;
    private static final int IME_MIN_HEIGHT_DP = 80;

    private static final int BUTTON_ROW_HEIGHT_DP = 36;
    private static final int BUTTON_ROW_BOTTOM_SPACE_DP = 8;
    private static final int STOP_ICON_DP = 22;
    private static final int PLAY_PAUSE_ICON_DP = 24;
    private static final int ARROW_ICON_DP = 32;
    private static final int SETTINGS_ICON_DP = 35;

    private static WeakReference<SpeechPlayerBar> barRef = new WeakReference<>(null);

    private final Activity activity;
    private final SpeechReader reader;
    private final FrameLayout content;
    @Nullable
    private final View appRoot;
    @Nullable
    private final ViewGroup.MarginLayoutParams appRootLayoutParams;
    private final int originalBottomMargin;
    private final AudioManager audioManager;
    private int appliedBottomMargin;

    private final int iconColor;
    private final int rippleColor;
    private final int dividerColor;

    private LinearLayout panel;
    private TextView pitchLabel;
    private TextView speedLabel;
    private TextView volumeLabel;
    private SeekBar pitchSeekBar;
    private SeekBar speedSeekBar;
    private SeekBar volumeSeekBar;
    private ImageButton previousCommentButton;
    private ImageButton nextCommentButton;
    private ImageButton playPauseButton;

    private SpeechReader.State state = SpeechReader.State.STOPPED;
    private boolean imeVisible;
    private boolean attached;
    private boolean listenersAdded;

    private final View.OnLayoutChangeListener layoutChangeListener = (v, left, top, right, bottom,
                                                                   oldLeft, oldTop, oldRight, oldBottom) -> {
        try {
            updateRootMargin();
        } catch (Exception ex) {
            Logger.printException(() -> "Bar layout change failure", ex);
        }
    };

    private final ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener = () -> {
        try {
            updateWindowMetrics();
        } catch (Exception ex) {
            Logger.printException(() -> "Bar global layout failure", ex);
        }
    };

    private SpeechPlayerBar(Activity activity, FrameLayout content, SpeechReader reader) {
        super(activity);
        this.activity = activity;
        this.reader = reader;
        this.content = content;
        this.audioManager = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);

        final int backgroundColor = getThemeColor(activity, android.R.attr.colorBackground, Color.BLACK);
        iconColor = getThemeColor(activity, android.R.attr.textColorPrimary, Color.WHITE);
        rippleColor = scaleAlpha(iconColor, RIPPLE_ALPHA);
        dividerColor = scaleAlpha(iconColor, DIVIDER_ALPHA);

        setOrientation(VERTICAL);
        setBackgroundColor(backgroundColor);

        View foundRoot = null;
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (ACTION_BAR_ROOT_ID != 0 && child.getId() == ACTION_BAR_ROOT_ID) {
                foundRoot = child;
                break;
            }
        }
        if (foundRoot == null && content.getChildCount() > 0) {
            foundRoot = content.getChildAt(0);
        }
        appRoot = foundRoot;
        ViewGroup.MarginLayoutParams rootParams = null;
        int bottomMargin = 0;
        if (appRoot != null) {
            ViewGroup.LayoutParams params = appRoot.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams) {
                rootParams = (ViewGroup.MarginLayoutParams) params;
                bottomMargin = rootParams.bottomMargin;
            }
        }
        appRootLayoutParams = rootParams;
        originalBottomMargin = bottomMargin;
        appliedBottomMargin = bottomMargin;

        View divider = new View(activity);
        divider.setBackgroundColor(dividerColor);
        addView(divider, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Dim.dp1));

        panel = createVoicePanel();
        panel.setVisibility(GONE);
        addView(panel, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(createButtonRow(), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setOnApplyWindowInsetsListener((v, insets) -> {
            try {
                applyWindowMetrics(insets);
            } catch (Exception ex) {
                Logger.printException(() -> "Bar window insets failure", ex);
            }
            return insets;
        });

        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        attached = true;
        content.addView(this, barParams);
        post(this::updateWindowMetrics);
    }

    private LinearLayout createVoicePanel() {
        LinearLayout voicePanel = new LinearLayout(activity);
        voicePanel.setOrientation(VERTICAL);
        voicePanel.setPadding(Dim.dp16, Dim.dp8, Dim.dp16, Dim.dp8);

        pitchLabel = createValueLabel();
        pitchSeekBar = createSlider();
        pitchSeekBar.setMax(SpeechSettings.MAX_PROGRESS);
        pitchSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                pitchLabel.setText(formatFloatLabel(
                        "morphe_text_to_speech_pitch_label",
                        SpeechSettings.valueForProgress(progress)));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                Settings.TEXT_TO_SPEECH_PITCH.save(
                        SpeechSettings.valueForProgress(seekBar.getProgress()));
                restartCurrentSentenceIfPlaying();
            }
        });
        voicePanel.addView(pitchLabel);
        voicePanel.addView(pitchSeekBar);

        speedLabel = createValueLabel();
        speedSeekBar = createSlider();
        speedSeekBar.setMax(SpeechSettings.MAX_PROGRESS);
        speedSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedLabel.setText(formatFloatLabel(
                        "morphe_text_to_speech_speed_label",
                        SpeechSettings.valueForProgress(progress)));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                Settings.TEXT_TO_SPEECH_SPEED.save(
                        SpeechSettings.valueForProgress(seekBar.getProgress()));
                restartCurrentSentenceIfPlaying();
            }
        });
        voicePanel.addView(speedLabel);
        voicePanel.addView(speedSeekBar);

        volumeLabel = createValueLabel();
        volumeSeekBar = createSlider();
        volumeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                volumeLabel.setText(formatIntLabel(
                        "morphe_text_to_speech_volume_label", progress));
                if (fromUser) {
                    try {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
                    } catch (Exception ex) {
                        Logger.printException(() -> "Failed to set volume", ex);
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        voicePanel.addView(volumeLabel);
        voicePanel.addView(volumeSeekBar);

        LinearLayout voiceButtons = new LinearLayout(activity);
        voiceButtons.setOrientation(HORIZONTAL);

        Button resetButton = createTextButton("morphe_text_to_speech_reset", this::resetPitchAndSpeed);
        voiceButtons.addView(resetButton, new LayoutParams(0, Dim.dp48, 1f));

        Button changeVoiceButton = createTextButton(
                "morphe_text_to_speech_change_voice", this::changeVoice);
        voiceButtons.addView(changeVoiceButton, new LayoutParams(0, Dim.dp48, 1f));

        voicePanel.addView(voiceButtons, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return voicePanel;
    }

    private LinearLayout createButtonRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setPadding(0, 0, 0, Dim.dp(BUTTON_ROW_BOTTOM_SPACE_DP));

        row.addView(createIconButton(ICON_STOP, STOP_ICON_DP,
                "morphe_text_to_speech_stop", () -> reader.stop()), equalButtonParams());

        previousCommentButton = createIconButton(ICON_CARET_UP, ARROW_ICON_DP,
                "morphe_text_to_speech_previous_comment", () -> reader.previousItem());
        row.addView(previousCommentButton, equalButtonParams());

        row.addView(createIconButton(ICON_CARET_LEFT, ARROW_ICON_DP,
                "morphe_text_to_speech_previous_sentence", () -> reader.previousSentence()), equalButtonParams());

        playPauseButton = createIconButton(ICON_PLAY, PLAY_PAUSE_ICON_DP,
                "morphe_text_to_speech_play", () -> reader.togglePlayPause());
        row.addView(playPauseButton, equalButtonParams());

        row.addView(createIconButton(ICON_CARET_RIGHT, ARROW_ICON_DP,
                "morphe_text_to_speech_next_sentence", () -> reader.nextSentence()), equalButtonParams());

        nextCommentButton = createIconButton(ICON_CARET_DOWN, ARROW_ICON_DP,
                "morphe_text_to_speech_next_comment", () -> reader.nextItem());
        row.addView(nextCommentButton, equalButtonParams());

        row.addView(createIconButton(ICON_SETTINGS, SETTINGS_ICON_DP,
                "morphe_text_to_speech_voice_settings", this::toggleVoicePanel), equalButtonParams());

        return row;
    }

    private LayoutParams equalButtonParams() {
        return new LayoutParams(0, Dim.dp(BUTTON_ROW_HEIGHT_DP), 1f);
    }

    private TextView createValueLabel() {
        TextView label = new TextView(activity);
        label.setTextColor(iconColor);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        return label;
    }

    private SeekBar createSlider() {
        return new SeekBar(activity);
    }

    private ImageButton createIconButton(int icon, int iconSizeDp, String descriptionKey,
                                         Runnable action) {
        ImageButton button = new ImageButton(activity);
        final int buttonHeight = Dim.dp(BUTTON_ROW_HEIGHT_DP);
        final int iconHeight = Dim.dp(iconSizeDp);
        final int topPadding = Math.max(0, (buttonHeight - iconHeight) / 2);
        final int bottomPadding = Math.max(0, buttonHeight - iconHeight - topPadding);
        button.setPadding(0, topPadding, 0, bottomPadding);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setImageResource(icon);
        button.setColorFilter(iconColor);
        button.setBackground(createRippleBackground());
        button.setContentDescription(str(descriptionKey));
        button.setMinimumHeight(buttonHeight);
        button.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Exception ex) {
                Logger.printException(() -> "Speech bar button failure", ex);
            }
        });
        return button;
    }

    private Button createTextButton(String textKey, Runnable action) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(str(textKey));
        button.setTextColor(iconColor);
        button.setBackground(createRippleBackground());
        button.setMinimumHeight(Dim.dp48);
        button.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Exception ex) {
                Logger.printException(() -> "Speech bar button failure", ex);
            }
        });
        return button;
    }

    private RippleDrawable createRippleBackground() {
        ColorDrawable contentDrawable = new ColorDrawable(Color.TRANSPARENT);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), contentDrawable, null);
    }

    @ColorInt
    private static int getThemeColor(Context context, int attribute, @ColorInt int defaultColor) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(attribute, value, true)) {
            return defaultColor;
        }
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }
        return value.resourceId != 0
                ? context.getColor(value.resourceId)
                : defaultColor;
    }

    private static String formatFloatLabel(String key, float value) {
        return str(key, String.format(Locale.getDefault(), "%.2f", value));
    }

    private static String formatIntLabel(String key, int value) {
        return str(key, String.format(Locale.getDefault(), "%d", value));
    }

    public static void onStateChanged(SpeechReader.State state, @Nullable SpeechReader reader) {
        try {
            if (state == SpeechReader.State.STOPPED || reader == null) {
                removeBar();
                return;
            }

            final Activity activity = RedditActivityHook.getFrontActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                removeBar();
                return;
            }

            showOrUpdate(activity, state, reader);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech bar state change failure", ex);
        }
    }

    public static void onMainActivityResumed(Activity activity, SpeechReader reader, SpeechReader.State state) {
        try {
            if (state == SpeechReader.State.STOPPED) {
                removeBar();
                return;
            }
            showOrUpdate(activity, state, reader);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech bar resume failure", ex);
        }
    }

    private static void showOrUpdate(Activity activity, SpeechReader.State state, SpeechReader reader) {
        if (!Settings.TEXT_TO_SPEECH.get()
                || activity.isFinishing()
                || activity.isDestroyed()) {
            removeBar();
            return;
        }

        SpeechPlayerBar bar = barRef.get();
        if (bar != null && (bar.activity != activity || !bar.isAttachedToWindow())) {
            bar.detach();
            bar = null;
        }

        if (bar == null) {
            View contentView = activity.findViewById(android.R.id.content);
            if (!(contentView instanceof FrameLayout)) return;
            bar = new SpeechPlayerBar(activity, (FrameLayout) contentView, reader);
            barRef = new WeakReference<>(bar);
        }

        bar.setState(state);
        bar.updateWindowMetrics();
    }

    private static void removeBar() {
        SpeechPlayerBar bar = barRef.get();
        barRef = new WeakReference<>(null);
        if (bar != null) {
            bar.detach();
        }
    }

    private void setState(SpeechReader.State newState) {
        state = newState;
        final boolean playing = newState == SpeechReader.State.PLAYING;

        playPauseButton.setImageResource(playing ? ICON_PAUSE : ICON_PLAY);
        playPauseButton.setContentDescription(str(
                playing ? "morphe_text_to_speech_pause" : "morphe_text_to_speech_play"));

        setCommentButtonEnabled(previousCommentButton, playing);
        setCommentButtonEnabled(nextCommentButton, playing);

        updateBarVisibility();
        updateRootMargin();
    }

    private void setCommentButtonEnabled(ImageButton button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : DISABLED_COMMENT_ALPHA);
    }

    private void toggleVoicePanel() {
        if (panel.getVisibility() == VISIBLE) {
            panel.setVisibility(GONE);
        } else {
            openVoicePanel();
        }
        updateRootMargin();
    }

    private void openVoicePanel() {
        setPitchSlider(SpeechSettings.clamp(Settings.TEXT_TO_SPEECH_PITCH.get()));
        setSpeedSlider(SpeechSettings.clamp(Settings.TEXT_TO_SPEECH_SPEED.get()));

        final int maxVolume = Math.max(0, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volumeSeekBar.setMax(maxVolume);
        final int currentVolume = Math.max(0, Math.min(maxVolume,
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)));
        volumeSeekBar.setProgress(currentVolume);
        volumeLabel.setText(formatIntLabel("morphe_text_to_speech_volume_label", currentVolume));

        panel.setVisibility(VISIBLE);
    }

    private void setPitchSlider(float value) {
        final int progress = SpeechSettings.progressForValue(value);
        pitchSeekBar.setProgress(progress);
        pitchLabel.setText(formatFloatLabel(
                "morphe_text_to_speech_pitch_label", SpeechSettings.valueForProgress(progress)));
    }

    private void setSpeedSlider(float value) {
        final int progress = SpeechSettings.progressForValue(value);
        speedSeekBar.setProgress(progress);
        speedLabel.setText(formatFloatLabel(
                "morphe_text_to_speech_speed_label", SpeechSettings.valueForProgress(progress)));
    }

    private void resetPitchAndSpeed() {
        Settings.TEXT_TO_SPEECH_PITCH.save(SpeechSettings.DEFAULT_VALUE);
        Settings.TEXT_TO_SPEECH_SPEED.save(SpeechSettings.DEFAULT_VALUE);
        setPitchSlider(SpeechSettings.DEFAULT_VALUE);
        setSpeedSlider(SpeechSettings.DEFAULT_VALUE);
        restartCurrentSentenceIfPlaying();
    }

    private void restartCurrentSentenceIfPlaying() {
        if (reader.getState() == SpeechReader.State.PLAYING) {
            reader.pause();
            reader.resume();
        }
    }

    private void changeVoice() {
        reader.pause();
        TextToSpeechPatch.shutdownSpeechEngine();
        try {
            Intent intent = new Intent("com.android.settings.TTS_SETTINGS");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (ActivityNotFoundException ex) {
            Logger.printException(() -> "Failed to open text to speech settings", ex);
            Utils.showToastShort(str("morphe_text_to_speech_voice_settings_failed"));
        } catch (Exception ex) {
            Logger.printException(() -> "Failed to open text to speech settings", ex);
            Utils.showToastShort(str("morphe_text_to_speech_voice_settings_failed"));
        }
    }

    @SuppressWarnings("deprecation")
    private void updateWindowMetrics() {
        if (!attached) return;
        applyWindowMetrics(getRootWindowInsets());
    }

    @SuppressWarnings("deprecation")
    private void applyWindowMetrics(@Nullable WindowInsets insets) {
        int rawNavInset = 0;
        boolean ime = false;
        if (insets != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets navBars = insets.getInsets(WindowInsets.Type.navigationBars());
                rawNavInset = navBars.bottom;
                ime = insets.isVisible(WindowInsets.Type.ime());
            } else {
                rawNavInset = insets.getStableInsetBottom();
                ime = isImeVisibleLegacy(rawNavInset);
            }
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            ime = isImeVisibleLegacy(rawNavInset);
        }

        final int bottomPadding = computeBarBottomPadding(rawNavInset);
        if (getPaddingBottom() != bottomPadding) {
            setPadding(0, 0, 0, bottomPadding);
        }

        imeVisible = ime;
        updateBarVisibility();
        updateRootMargin();
    }

    private int computeBarBottomPadding(int rawNavInset) {
        if (rawNavInset <= 0) return 0;
        final View decor = activity.getWindow().getDecorView();
        final int[] decorLocation = new int[2];
        final int[] contentLocation = new int[2];
        decor.getLocationOnScreen(decorLocation);
        content.getLocationOnScreen(contentLocation);
        final int decorBottom = decorLocation[1] + decor.getHeight();
        final int contentBottom = contentLocation[1] + content.getHeight();
        return decorBottom - contentBottom >= rawNavInset ? 0 : rawNavInset;
    }

    private boolean isImeVisibleLegacy(int rawNavInset) {
        final View decor = activity.getWindow().getDecorView();
        final Rect visibleFrame = new Rect();
        decor.getWindowVisibleDisplayFrame(visibleFrame);
        final int[] decorLocation = new int[2];
        decor.getLocationOnScreen(decorLocation);
        final int decorBottom = decorLocation[1] + decor.getHeight();
        final int hiddenHeight = decorBottom - visibleFrame.bottom;
        final int threshold = Math.max(rawNavInset, Dim.dp(IME_MIN_HEIGHT_DP));
        return hiddenHeight > threshold;
    }

    private void updateBarVisibility() {
        final boolean visible = attached
                && state != SpeechReader.State.STOPPED
                && !imeVisible;
        setVisibility(visible ? VISIBLE : GONE);
    }

    private void updateRootMargin() {
        if (!attached || appRoot == null || appRootLayoutParams == null) return;

        int targetMargin = originalBottomMargin;
        if (state != SpeechReader.State.STOPPED
                && !imeVisible
                && getVisibility() == VISIBLE) {
            final int barHeightWithoutNavInset = getHeight() - getPaddingBottom();
            if (barHeightWithoutNavInset > 0) {
                targetMargin = originalBottomMargin + barHeightWithoutNavInset;
            }
        }

        if (appliedBottomMargin != targetMargin) {
            appliedBottomMargin = targetMargin;
            appRootLayoutParams.bottomMargin = targetMargin;
            appRoot.setLayoutParams(appRootLayoutParams);
        }
    }

    private void restoreRootMargin() {
        if (appRoot == null || appRootLayoutParams == null
                || appliedBottomMargin == originalBottomMargin) {
            return;
        }
        appliedBottomMargin = originalBottomMargin;
        appRootLayoutParams.bottomMargin = originalBottomMargin;
        appRoot.setLayoutParams(appRootLayoutParams);
    }

    private void addListeners() {
        if (listenersAdded) return;
        listenersAdded = true;
        addOnLayoutChangeListener(layoutChangeListener);
        getViewTreeObserver().addOnGlobalLayoutListener(globalLayoutListener);
    }

    private void removeListeners() {
        if (!listenersAdded) return;
        listenersAdded = false;
        removeOnLayoutChangeListener(layoutChangeListener);
        final ViewTreeObserver observer = getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnGlobalLayoutListener(globalLayoutListener);
        }
    }

    private void detach() {
        if (!attached) return;
        attached = false;
        restoreRootMargin();
        removeListeners();
        content.removeView(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            addListeners();
            updateWindowMetrics();
        } catch (Exception ex) {
            Logger.printException(() -> "Speech bar attach failure", ex);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        try {
            restoreRootMargin();
            removeListeners();
        } catch (Exception ex) {
            Logger.printException(() -> "Speech bar detach failure", ex);
        }
        super.onDetachedFromWindow();
    }
}
