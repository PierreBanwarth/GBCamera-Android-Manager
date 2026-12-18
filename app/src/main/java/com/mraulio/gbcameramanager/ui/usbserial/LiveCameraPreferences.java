package com.mraulio.gbcameramanager.ui.usbserial;

import androidx.media3.common.util.UnstableApi;

import android.content.SharedPreferences;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.LiveEffect;

@UnstableApi
final class LiveCameraPreferences {
    private final SharedPreferences preferences;

    LiveCameraPreferences(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    GBxCartCommands.LiveCameraSettings loadSensor() {
        GBxCartCommands.LiveCameraSettings d = GBxCartCommands.LiveCameraSettings.defaultSettings();
        return new GBxCartCommands.LiveCameraSettings(
                preferences.getInt("exposure", d.exposureMicroseconds),
                preferences.getInt("gain", d.gainIndex),
                preferences.getInt("voltage", d.voltageOutMillivolts),
                preferences.getInt("edge", d.edgeOperation), d.edgeExclusive, d.edgeRatioIndex,
                d.voltageReferenceIndex, d.zeroPointIndex, d.invertOutput,
                preferences.getInt("contrast", d.contrastLevel),
                preferences.getInt("dither", d.ditherPattern),
                preferences.getBoolean("dither_high", d.ditherHighLight)).constrain();
    }

    void saveSensor(GBxCartCommands.LiveCameraSettings settings) {
        writeSensor(preferences.edit(), settings).apply();
    }

    GBxCartCommands.LiveCameraSettings applyDefaultSensorPreset() {
        GBxCartCommands.LiveCameraSettings settings = GBxCartCommands.LiveCameraSettings.defaultSettings();
        writeSensor(preferences.edit().putBoolean("auto", false), settings).apply();
        return settings;
    }

    private SharedPreferences.Editor writeSensor(SharedPreferences.Editor editor, GBxCartCommands.LiveCameraSettings settings) {
        GBxCartCommands.LiveCameraSettings s = settings.constrain();
        return editor.putInt("exposure", s.exposureMicroseconds).putInt("gain", s.gainIndex)
                .putInt("voltage", s.voltageOutMillivolts).putInt("edge", s.edgeOperation)
                .putInt("contrast", s.contrastLevel).putInt("dither", s.ditherPattern)
                .putBoolean("dither_high", s.ditherHighLight);
    }

    SharedPreferences values() {
        return preferences;
    }

    /**
     * Persisted self-timer duration in seconds for the live camera shutter,
     * {@link SelfTimerState#OFF} when the self-timer is disabled. A stored
     * value that is neither OFF nor a supported duration falls back to OFF.
     */
    int loadSelfTimerSeconds() {
        int seconds = preferences.getInt("self_timer_seconds", SelfTimerState.OFF);
        if (seconds != SelfTimerState.OFF && !SelfTimerState.isSupportedDuration(seconds)) {
            return SelfTimerState.OFF;
        }
        return seconds;
    }

    void saveSelfTimerSeconds(int seconds) {
        preferences.edit().putInt("self_timer_seconds", seconds).apply();
    }

    LiveEffect loadEffect() {
        String mode = preferences.getString("effect", LiveEffect.Mode.NONE.name());
        LiveEffect.Mode value = LiveEffect.Mode.FADE.name().equals(mode) ? LiveEffect.Mode.FADE
                : LiveEffect.Mode.TRAIL.name().equals(mode) ? LiveEffect.Mode.TRAIL
                : LiveEffect.Mode.LUMA.name().equals(mode) ? LiveEffect.Mode.LUMA : LiveEffect.Mode.NONE;
        return new LiveEffect(value, Math.max(0, Math.min(100, preferences.getInt("strength", 50))));
    }
}
