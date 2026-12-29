package com.mraulio.gbcameramanager.gimbal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 * JVM tests of the pure keycode / device-name logic of the gimbal mapper.
 * The keycodes are the ones verified on the physical Flow 2 on 2026-12-29
 * (docs/knowledge/GIMBAL_FLOW2.md): shutter = KEYCODE_VOLUME_DOWN, zoom
 * wheel = KEYCODE_ZOOM_IN / KEYCODE_ZOOM_OUT.
 */
public class GimbalInputMapperTest {

    @Test
    public void mapsTheVerifiedFlow2Keys() {
        assertTrue(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_VOLUME_DOWN));
        assertTrue(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_ZOOM_IN));
        assertTrue(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_ZOOM_OUT));
    }

    @Test
    public void ignoresEveryOtherKey() {
        assertFalse(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_VOLUME_UP));
        assertFalse(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_CAMERA));
        assertFalse(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_UNKNOWN));
        assertFalse(GimbalInputMapper.isMappedKey(KeyEvent.KEYCODE_BACK));
    }

    @Test
    public void recognizesTheGimbalDeviceNameOnly() {
        assertTrue(GimbalInputMapper.isGimbalDeviceName("Flow 2 3Y89NB"));
        assertTrue(GimbalInputMapper.isGimbalDeviceName("Flow Pro 16NKAC"));
        assertFalse(GimbalInputMapper.isGimbalDeviceName("gpio-keys"));
        assertFalse(GimbalInputMapper.isGimbalDeviceName("virtual"));
        assertFalse(GimbalInputMapper.isGimbalDeviceName(null));
        assertFalse(GimbalInputMapper.isGimbalDeviceName(""));
    }

    @Test
    public void identifiesTheUnmappedButtonByItsVerifiedScanCode() {
        assertTrue(GimbalInputMapper.isModeToggleEvent(KeyEvent.KEYCODE_UNKNOWN, 241));
        // Any other unknown-key event stays out until verified on hardware.
        assertFalse(GimbalInputMapper.isModeToggleEvent(KeyEvent.KEYCODE_UNKNOWN, 240));
        assertFalse(GimbalInputMapper.isModeToggleEvent(KeyEvent.KEYCODE_UNKNOWN, 0));
        assertFalse(GimbalInputMapper.isModeToggleEvent(KeyEvent.KEYCODE_VOLUME_DOWN, 241));
    }
}
