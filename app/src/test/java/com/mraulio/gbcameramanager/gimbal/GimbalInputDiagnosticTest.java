package com.mraulio.gbcameramanager.gimbal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.InputDevice;
import android.view.KeyEvent;

import org.junit.Test;

/**
 * JVM tests of the pure classification logic of the debug-only gimbal input
 * diagnostic. Only constant reads happen here (compile-time inlined), so no
 * Android runtime is needed. The keycodes themselves are candidate hypotheses
 * to verify against the physical Insta360 Flow 2 — these tests only pin the
 * classification behaviour, not the Flow 2 behaviour.
 */
public class GimbalInputDiagnosticTest {

    @Test
    public void candidateShutterKeysAreRecognized() {
        assertTrue(GimbalInputDiagnostic.classifyKey(KeyEvent.KEYCODE_VOLUME_UP)
                .startsWith("CANDIDATE"));
        assertTrue(GimbalInputDiagnostic.classifyKey(KeyEvent.KEYCODE_CAMERA)
                .startsWith("CANDIDATE"));
        assertTrue(GimbalInputDiagnostic.classifyKey(KeyEvent.KEYCODE_ENTER)
                .startsWith("CANDIDATE"));
    }

    @Test
    public void unmappedKeysAreReportedUnknown() {
        assertTrue(GimbalInputDiagnostic.classifyKey(KeyEvent.KEYCODE_A)
                .startsWith("UNKNOWN"));
        assertTrue(GimbalInputDiagnostic.classifyKey(KeyEvent.KEYCODE_9)
                .startsWith("UNKNOWN"));
    }

    @Test
    public void sourceNameDecodesSources() {
        String keyboard = GimbalInputDiagnostic.sourceName(InputDevice.SOURCE_KEYBOARD);
        assertTrue(keyboard.contains("keyboard"));
        assertFalse(keyboard.contains("joystick"));
        String joystick = GimbalInputDiagnostic.sourceName(InputDevice.SOURCE_JOYSTICK);
        assertTrue(joystick.contains("joystick"));
        String both = GimbalInputDiagnostic.sourceName(
                InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_JOYSTICK);
        assertTrue(both.contains("keyboard"));
        assertTrue(both.contains("joystick"));
    }
}
