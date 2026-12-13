package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CameraCompatibilityTest {

    @Test
    public void lkReaderFirmwareTooOldIsCategorized() {
        String issue = "Live camera requires LK firmware L16 or newer; detected L14";
        assertEquals(CameraCompatibility.Kind.FIRMWARE_TOO_OLD, CameraCompatibility.kindOf(issue));
        assertEquals("L14", CameraCompatibility.detailOf(issue));
    }

    @Test
    public void unknownFirmwareSignatureIsSplitFromTheVersion() {
        String issue = "Live camera requires LK firmware L16 or newer; detected unknown14";
        assertEquals(CameraCompatibility.Kind.FIRMWARE_TOO_OLD, CameraCompatibility.kindOf(issue));
        assertEquals("unknown (version 14)", CameraCompatibility.detailOf(issue));
    }

    @Test
    public void gameBubFirmwareTooOldIsCategorized() {
        String issue = "Live camera requires firmware L16 or newer; detected E12";
        assertEquals(CameraCompatibility.Kind.FIRMWARE_TOO_OLD, CameraCompatibility.kindOf(issue));
        assertEquals("E12", CameraCompatibility.detailOf(issue));
    }

    @Test
    public void operatorFirmwareTooOldTrimsTheUpdateSentence() {
        String issue = "GB Operator live camera requires firmware 10.1.0 or newer (SDK commands); "
                + "detected firmware 10.0.3. Update the reader with the Epilogue Playback app.";
        assertEquals(CameraCompatibility.Kind.FIRMWARE_TOO_OLD, CameraCompatibility.kindOf(issue));
        assertEquals("firmware 10.0.3", CameraCompatibility.detailOf(issue));
    }

    @Test
    public void missingOperatorCameraCommandsAreCategorized() {
        String issue = "Operator firmware does not expose the SDK camera commands (capabilities 0x00000100)";
        assertEquals(CameraCompatibility.Kind.CAMERA_COMMANDS_MISSING, CameraCompatibility.kindOf(issue));
        assertEquals("0x00000100", CameraCompatibility.detailOf(issue));
    }

    @Test
    public void missingClkPinIsCategorizedWithReaderAndPcb() {
        String issue = "This gbxcart-rw board revision does not expose a connected CLK pin (PCB version 8)";
        assertEquals(CameraCompatibility.Kind.CLK_PIN_MISSING, CameraCompatibility.kindOf(issue));
        assertEquals("PCB 8", CameraCompatibility.detailOf(issue));
        assertEquals("gbxcart-rw", CameraCompatibility.readerIdOf(issue));
    }

    @Test
    public void nullEmptyAndUnknownIssuesAreNotCategorized() {
        assertEquals(CameraCompatibility.Kind.NONE, CameraCompatibility.kindOf(null));
        assertEquals(CameraCompatibility.Kind.NONE, CameraCompatibility.kindOf(""));
        assertEquals(CameraCompatibility.Kind.NONE,
                CameraCompatibility.kindOf("Reader firmware has not been identified and configured"));
        assertEquals("", CameraCompatibility.detailOf(null));
        assertEquals("", CameraCompatibility.readerIdOf("no reader id here"));
    }
}
