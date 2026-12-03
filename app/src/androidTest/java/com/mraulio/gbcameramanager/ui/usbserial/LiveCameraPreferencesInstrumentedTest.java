package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.LiveEffect;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LiveCameraPreferencesInstrumentedTest {
    @Test
    public void defaultPresetRestoresSensorAndLeavesOtherOptionsAlone() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences values = context.getSharedPreferences("test-live-camera-default-preset", Context.MODE_PRIVATE);
        values.edit().clear().commit();
        try {
            LiveCameraPreferences preferences = new LiveCameraPreferences(values);
            GBxCartCommands.LiveCameraSettings defaults = preferences.loadSensor();
            assertEquals(256, defaults.exposureMicroseconds);
            assertEquals(0, defaults.gainIndex);
            assertEquals(192, defaults.voltageOutMillivolts);
            assertEquals(0, defaults.edgeOperation);
            assertTrue(defaults.edgeExclusive);
            assertEquals(0, defaults.edgeRatioIndex);
            assertEquals(3, defaults.voltageReferenceIndex);
            assertEquals(1, defaults.zeroPointIndex);
            assertFalse(defaults.invertOutput);
            assertEquals(8, defaults.contrastLevel);
            assertEquals(1, defaults.ditherPattern);
            assertTrue(defaults.ditherHighLight);

            preferences.saveSensor(new GBxCartCommands.LiveCameraSettings(
                    20000, 2, 0, 1, true, 0, 3, 1, false, 5, 2, false));
            values.edit().putBoolean("auto", true).putString("palette", "custom")
                    .putString("effect", "TRAIL").putBoolean("microphone", true).commit();
            assertEquals(20000, preferences.loadSensor().exposureMicroseconds);
            preferences.applyDefaultSensorPreset();
            GBxCartCommands.LiveCameraSettings restored = new LiveCameraPreferences(values).loadSensor();
            assertEquals(defaults.exposureMicroseconds, restored.exposureMicroseconds);
            assertEquals(defaults.gainIndex, restored.gainIndex);
            assertEquals(defaults.voltageOutMillivolts, restored.voltageOutMillivolts);
            assertEquals(defaults.edgeOperation, restored.edgeOperation);
            assertEquals(defaults.contrastLevel, restored.contrastLevel);
            assertEquals(defaults.ditherPattern, restored.ditherPattern);
            assertEquals(defaults.ditherHighLight, restored.ditherHighLight);
            assertFalse(values.getBoolean("auto", true));
            assertEquals("custom", values.getString("palette", null));
            assertEquals("TRAIL", values.getString("effect", null));
            assertTrue(values.getBoolean("microphone", false));
        } finally {
            values.edit().clear().commit();
        }
    }

    @Test
    public void sensorAndEffectsSurviveReload() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences values = context.getSharedPreferences("test-live-camera-preferences", Context.MODE_PRIVATE);
        values.edit().clear().commit();
        try {
            LiveCameraPreferences first = new LiveCameraPreferences(values);
            assertEquals(LiveEffect.Mode.NONE, first.loadEffect().mode);
            assertFalse(values.getBoolean("microphone", false));
            assertFalse(values.getBoolean("flash", false));
            GBxCartCommands.LiveCameraSettings sensor = new GBxCartCommands.LiveCameraSettings(
                    20000, 2, 192, 1, true, 0, 3, 1, false, 5, 2, false).constrain();
            first.saveSensor(sensor);
            values.edit().putString("effect", "TRAIL").putInt("strength", 73)
                    .putBoolean("microphone", true).putBoolean("flash", true)
                    .putBoolean("auto", true).putBoolean("snap", false)
                    .putString("palette", "custom-palette").commit();
            LiveCameraPreferences restored = new LiveCameraPreferences(context.getSharedPreferences(
                    "test-live-camera-preferences", Context.MODE_PRIVATE));
            GBxCartCommands.LiveCameraSettings actual = restored.loadSensor();
            assertEquals(sensor.exposureMicroseconds, actual.exposureMicroseconds);
            assertEquals(sensor.gainIndex, actual.gainIndex);
            assertEquals(sensor.voltageOutMillivolts, actual.voltageOutMillivolts);
            assertEquals(sensor.edgeOperation, actual.edgeOperation);
            assertEquals(sensor.contrastLevel, actual.contrastLevel);
            assertEquals(sensor.ditherPattern, actual.ditherPattern);
            assertEquals(sensor.ditherHighLight, actual.ditherHighLight);
            assertEquals(LiveEffect.Mode.TRAIL, restored.loadEffect().mode);
            assertEquals(73, restored.loadEffect().strength);
            assertTrue(values.getBoolean("microphone", false));
            assertTrue(values.getBoolean("flash", false));
            assertTrue(values.getBoolean("auto", false));
            assertFalse(values.getBoolean("snap", true));
            assertEquals("custom-palette", values.getString("palette", null));
            GBxCartCommands.LiveCameraSettings choice = actual.withDitherPattern(9).withEdgeOperation(3);
            restored.saveSensor(choice);
            GBxCartCommands.LiveCameraSettings selected = first.loadSensor();
            assertEquals(9, selected.ditherPattern);
            assertEquals(3, selected.edgeOperation);
            assertEquals(sensor.exposureMicroseconds, selected.exposureMicroseconds);
            assertEquals(sensor.gainIndex, selected.gainIndex);
            assertEquals(sensor.ditherHighLight, selected.ditherHighLight);
        } finally {
            values.edit().clear().commit();
        }
    }
}
