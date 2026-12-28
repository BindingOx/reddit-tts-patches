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
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.ColorInt;

import java.util.Locale;

import app.morphe.extension.reddit.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ui.Dim;

/**
 * Voice panel of the text to speech player bar.
 */
final class SpeechVoicePanel extends LinearLayout {
    private static final float RIPPLE_ALPHA = 0.25f;
    private static final float FILL_ALPHA = 0.1f;
    private static final float DISABLED_ALPHA = 0.4f;

    private static final long HOLD_START_DELAY_MS = 400L;
    private static final long HOLD_REPEAT_DELAY_MS = 90L;
    private static final long RESTART_DELAY_MS = 400L;

    private static final int DARK_ACCENT_COLOR = 0xFFFF7A47;
    private static final int DARK_ON_ACCENT_COLOR = 0xFF1A0800;
    private static final int LIGHT_ACCENT_COLOR = 0xFFC83600;
    private static final int LIGHT_ON_ACCENT_COLOR = Color.WHITE;

    private final Activity activity;
    private final AudioManager audioManager;
    private final Runnable onVoiceChanged;
    private final Runnable onChangeVoice;
    private final int textColor;
    private final int fillColor;
    private final int accentColor;
    private final int onAccentColor;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView speedValue;
    private final Button speedMinusButton;
    private final Button speedPlusButton;
    private final Button[] speedPresetButtons = new Button[SpeechSettings.SPEED_PRESETS.length];
    private final TextView pitchValue;
    private final Button pitchMinusButton;
    private final Button pitchPlusButton;
    private final SeekBar volumeSeekBar;

    private float speed = SpeechSettings.DEFAULT_VALUE;
    private float pitch = SpeechSettings.DEFAULT_VALUE;

    private Button holdButton;
    private Runnable holdAction;
    private boolean holdTriggered;

    private final Runnable holdStartRunnable = () -> {
        try {
            final Button button = holdButton;
            final Runnable action = holdAction;
            if (button != null && action != null && !holdTriggered
                    && button.isPressed() && button.isEnabled()) {
                startHold(button, action);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Speech voice panel hold start failure", ex);
        }
    };

    private final Runnable repeatRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                final Button button = holdButton;
                final Runnable action = holdAction;
                if (button == null || action == null || !button.isEnabled()) {
                    stopHold();
                    return;
                }
                action.run();
                if (holdButton == button && button.isEnabled()) {
                    handler.postDelayed(this, HOLD_REPEAT_DELAY_MS);
                } else {
                    stopHold();
                }
            } catch (Exception ex) {
                stopHold();
                Logger.printException(() -> "Speech voice panel hold repeat failure", ex);
            }
        }
    };

    private final Runnable restartRunnable;

    SpeechVoicePanel(Activity activity, @ColorInt int textColor, @ColorInt int backgroundColor,
                     Runnable onVoiceChanged, Runnable onChangeVoice) {
        super(activity);
        this.activity = activity;
        this.audioManager = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        this.onVoiceChanged = onVoiceChanged;
        this.onChangeVoice = onChangeVoice;
        this.textColor = textColor;
        this.restartRunnable = () -> {
            try {
                this.onVoiceChanged.run();
            } catch (Exception ex) {
                Logger.printException(() -> "Speech voice panel restart failure", ex);
            }
        };
        fillColor = scaleAlpha(textColor, FILL_ALPHA);

        final boolean darkBackground = Color.luminance(backgroundColor) < 0.5f;
        accentColor = darkBackground ? DARK_ACCENT_COLOR : LIGHT_ACCENT_COLOR;
        onAccentColor = darkBackground ? DARK_ON_ACCENT_COLOR : LIGHT_ON_ACCENT_COLOR;

        setOrientation(VERTICAL);
        setPadding(Dim.dp16, Dim.dp8, Dim.dp16, Dim.dp8);

        speedValue = createValueText();
        speedMinusButton = createStepButton("\u2212", "morphe_text_to_speech_slower",
                () -> changeSpeed(SpeechSettings.stepSpeed(speed, -1)));
        speedPlusButton = createStepButton("+", "morphe_text_to_speech_faster",
                () -> changeSpeed(SpeechSettings.stepSpeed(speed, 1)));
        addRow(createValueRow("morphe_text_to_speech_speed_label",
                speedValue, speedMinusButton, speedPlusButton));

        addRow(createPresetsRow());

        pitchValue = createValueText();
        pitchMinusButton = createStepButton("\u2212", "morphe_text_to_speech_lower_pitch",
                () -> changePitch(SpeechSettings.stepPitch(pitch, -1)));
        pitchPlusButton = createStepButton("+", "morphe_text_to_speech_higher_pitch",
                () -> changePitch(SpeechSettings.stepPitch(pitch, 1)));
        addRow(createValueRow("morphe_text_to_speech_pitch_label",
                pitchValue, pitchMinusButton, pitchPlusButton));

        volumeSeekBar = new SeekBar(activity);
        volumeSeekBar.setProgressTintList(ColorStateList.valueOf(accentColor));
        volumeSeekBar.setThumbTintList(ColorStateList.valueOf(accentColor));
        volumeSeekBar.setProgressBackgroundTintList(ColorStateList.valueOf(textColor));
        volumeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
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
        addRow(createVolumeRow());

        addRow(createActionRow());

        updateSpeedUi();
        updatePitchUi();
    }

    private void addRow(View row) {
        final LayoutParams params = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (getChildCount() > 0) {
            params.topMargin = Dim.dp(12);
        }
        addView(row, params);
    }

    private TextView createLabel(String textKey) {
        TextView label = new TextView(activity);
        label.setText(str(textKey));
        label.setTextColor(textColor);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private TextView createValueText() {
        TextView value = new TextView(activity);
        value.setTextColor(textColor);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setGravity(Gravity.CENTER);
        value.setMinWidth(Dim.dp(76));
        value.setFontFeatureSettings("tnum");
        value.setSingleLine(true);
        return value;
    }

    private LinearLayout createValueRow(String labelKey, TextView value, Button minusButton, Button plusButton) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = createLabel(labelKey);
        row.addView(label, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout pill = new LinearLayout(activity);
        pill.setOrientation(HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pillBackground = new GradientDrawable();
        pillBackground.setShape(GradientDrawable.RECTANGLE);
        pillBackground.setCornerRadius(Dim.dp(24));
        pillBackground.setColor(fillColor);
        pill.setBackground(pillBackground);

        pill.addView(minusButton, new LayoutParams(Dim.dp(52), Dim.dp(48)));
        pill.addView(value, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Dim.dp(48)));
        pill.addView(plusButton, new LayoutParams(Dim.dp(52), Dim.dp(48)));

        row.addView(pill, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout createPresetsRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);

        for (int i = 0; i < SpeechSettings.SPEED_PRESETS.length; i++) {
            final float preset = SpeechSettings.SPEED_PRESETS[i];
            final Button chip = createPanelButton();
            chip.setText(formatPreset(preset));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            setAction(chip, () -> selectSpeedPreset(preset), "Speech voice panel preset failure");

            final LayoutParams params = new LayoutParams(0, Dim.dp(44), 1f);
            if (i > 0) {
                params.leftMargin = Dim.dp(8);
            }
            row.addView(chip, params);
            speedPresetButtons[i] = chip;
        }
        return row;
    }

    private LinearLayout createVolumeRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = createLabel("morphe_text_to_speech_volume_label");
        final LayoutParams labelParams = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.rightMargin = Dim.dp(12);
        row.addView(label, labelParams);
        row.addView(volumeSeekBar, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout createActionRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);

        final Button resetButton = createPanelButton();
        resetButton.setText(str("morphe_text_to_speech_reset"));
        resetButton.setTextColor(textColor);
        resetButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        resetButton.setBackground(createRoundedRipple(fillColor, Dim.dp(22), textColor));
        setAction(resetButton, this::resetPitchAndSpeed, "Speech voice panel reset failure");

        final Button changeVoiceButton = createPanelButton();
        changeVoiceButton.setText(str("morphe_text_to_speech_change_voice"));
        changeVoiceButton.setTextColor(textColor);
        changeVoiceButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        changeVoiceButton.setBackground(createRoundedRipple(fillColor, Dim.dp(22), textColor));
        setAction(changeVoiceButton, onChangeVoice, "Speech voice panel change voice failure");

        final LayoutParams resetParams = new LayoutParams(0, Dim.dp(44), 1f);
        resetParams.rightMargin = Dim.dp(8);
        row.addView(resetButton, resetParams);
        row.addView(changeVoiceButton, new LayoutParams(0, Dim.dp(44), 1f));
        return row;
    }

    private Button createPanelButton() {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setGravity(Gravity.CENTER);
        button.setElevation(0f);
        button.setStateListAnimator(null);
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setMinimumHeight(0);
        button.setMinHeight(0);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private Button createStepButton(String sign, String descriptionKey, Runnable stepAction) {
        final Button button = createPanelButton();
        button.setText(sign);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        button.setTextColor(textColor);
        button.setBackground(createRoundedRipple(Color.TRANSPARENT, Dim.dp(24), textColor));
        button.setContentDescription(str(descriptionKey));
        button.setOnClickListener(v -> {
            try {
                if (button.isEnabled()) {
                    stepAction.run();
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Speech voice panel step failure", ex);
            }
        });
        button.setOnTouchListener((v, event) -> {
            try {
                return handleStepTouch(button, stepAction, event);
            } catch (Exception ex) {
                Logger.printException(() -> "Speech voice panel touch failure", ex);
                return false;
            }
        });
        return button;
    }

    private void setAction(Button button, Runnable action, String failureMessage) {
        button.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Exception ex) {
                Logger.printException(() -> failureMessage, ex);
            }
        });
    }

    private RippleDrawable createRoundedRipple(int backgroundColor, int cornerRadius, int rippleBaseColor) {
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.RECTANGLE);
        content.setCornerRadius(cornerRadius);
        content.setColor(backgroundColor);

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(cornerRadius);
        mask.setColor(Color.WHITE);

        return new RippleDrawable(
                ColorStateList.valueOf(scaleAlpha(rippleBaseColor, RIPPLE_ALPHA)),
                content, mask);
    }

    private boolean handleStepTouch(Button button, Runnable action, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!button.isEnabled()) return false;
                stopHold();
                holdButton = button;
                holdAction = action;
                handler.postDelayed(holdStartRunnable, HOLD_START_DELAY_MS);
                return false;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(holdStartRunnable);
                final boolean consumed = holdTriggered;
                stopHold();
                if (consumed) {
                    button.setPressed(false);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(holdStartRunnable);
                stopHold();
                return false;
            default:
                return false;
        }
    }

    private void startHold(Button button, Runnable action) {
        if (holdTriggered || holdButton != button) return;
        holdAction = action;
        holdTriggered = true;
        handler.removeCallbacks(repeatRunnable);
        repeatRunnable.run();
    }

    private void stopHold() {
        handler.removeCallbacks(holdStartRunnable);
        handler.removeCallbacks(repeatRunnable);
        holdButton = null;
        holdAction = null;
        holdTriggered = false;
    }

    private void selectSpeedPreset(float preset) {
        if (SpeechSettings.isPreset(speed, preset)) return;
        changeSpeed(preset);
    }

    private void changeSpeed(float newValue) {
        final float clamped = SpeechSettings.clampSpeed(newValue);
        if (clamped == speed) return;
        speed = clamped;
        Settings.TEXT_TO_SPEECH_SPEED.save(speed);
        updateSpeedUi();
        scheduleRestart();
    }

    private void changePitch(float newValue) {
        final float clamped = SpeechSettings.clampPitch(newValue);
        if (clamped == pitch) return;
        pitch = clamped;
        Settings.TEXT_TO_SPEECH_PITCH.save(pitch);
        updatePitchUi();
        scheduleRestart();
    }

    private void resetPitchAndSpeed() {
        speed = SpeechSettings.DEFAULT_VALUE;
        pitch = SpeechSettings.DEFAULT_VALUE;
        Settings.TEXT_TO_SPEECH_SPEED.save(speed);
        Settings.TEXT_TO_SPEECH_PITCH.save(pitch);
        updateSpeedUi();
        updatePitchUi();
        scheduleRestart();
    }

    private void scheduleRestart() {
        handler.removeCallbacks(restartRunnable);
        handler.postDelayed(restartRunnable, RESTART_DELAY_MS);
    }

    private void setStepEnabled(Button button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : DISABLED_ALPHA);
    }

    private void updateSpeedUi() {
        speedValue.setText(formatValue(speed));
        setStepEnabled(speedMinusButton, speed > SpeechSettings.MIN_VALUE);
        setStepEnabled(speedPlusButton, speed < SpeechSettings.MAX_SPEED);
        for (int i = 0; i < speedPresetButtons.length; i++) {
            final Button chip = speedPresetButtons[i];
            final boolean selected = SpeechSettings.isPreset(speed, SpeechSettings.SPEED_PRESETS[i]);
            chip.setTextColor(selected ? onAccentColor : textColor);
            chip.setBackground(createRoundedRipple(
                    selected ? accentColor : fillColor,
                    Dim.dp(22),
                    selected ? onAccentColor : textColor));
        }
    }

    private void updatePitchUi() {
        pitchValue.setText(formatValue(pitch));
        setStepEnabled(pitchMinusButton, pitch > SpeechSettings.MIN_VALUE);
        setStepEnabled(pitchPlusButton, pitch < SpeechSettings.MAX_PITCH);
    }

    void refresh() {
        try {
            speed = SpeechSettings.clampSpeed(Settings.TEXT_TO_SPEECH_SPEED.get());
            pitch = SpeechSettings.clampPitch(Settings.TEXT_TO_SPEECH_PITCH.get());
            updateSpeedUi();
            updatePitchUi();

            final int maxVolume = Math.max(0, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            volumeSeekBar.setMax(maxVolume);
            final int currentVolume = Math.max(0, Math.min(maxVolume,
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)));
            volumeSeekBar.setProgress(currentVolume);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech voice panel refresh failure", ex);
        }
    }

    private static String formatValue(float value) {
        return String.format(Locale.getDefault(), "%.2f\u00D7", value);
    }

    private static String formatPreset(float value) {
        final int hundredths = Math.round(value * 100f);
        final String number;
        if (hundredths % 100 == 0) {
            number = String.format(Locale.getDefault(), "%d", hundredths / 100);
        } else if (hundredths % 10 == 0) {
            number = String.format(Locale.getDefault(), "%.1f", hundredths / 100f);
        } else {
            number = String.format(Locale.getDefault(), "%.2f", hundredths / 100f);
        }
        return number + "\u00D7";
    }

    @Override
    protected void onDetachedFromWindow() {
        try {
            stopHold();
            handler.removeCallbacks(restartRunnable);
        } catch (Exception ex) {
            Logger.printException(() -> "Speech voice panel detach failure", ex);
        }
        super.onDetachedFromWindow();
    }
}
