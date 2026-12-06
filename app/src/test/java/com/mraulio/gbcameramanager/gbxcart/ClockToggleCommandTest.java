package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClockToggleCommandTest {
    @Test
    public void legacyFirmwareGetsAlternatingHighLowPulses() {
        assertArrayEquals(new byte[] {(byte) 0xa9, (byte) 0xaa, (byte) 0xa9, (byte) 0xaa},
                GBxCartCommands.createLegacyClockToggleCommand(2));
    }

    @Test
    public void firmware15UsesLegacyClockTogglePacket() {
        assertArrayEquals(new byte[] {(byte) 0xa9, 0, 0, 0, 50},
                GBxCartCommands.createClockToggleCommand(15, 50));
    }

    @Test
    public void firmware16AddsDefaultFrequencyByte() {
        assertArrayEquals(new byte[] {(byte) 0xa9, 0, 0, 0, 50, 0},
                GBxCartCommands.createClockToggleCommand(16, 50));
    }

    @Test
    public void liveCameraClockCountUsesExposureRegisterAndVerticalSharpening() {
        assertEquals(33726, GBxCartCommands.cameraCaptureClockCount(
                GBxCartCommands.LiveCameraSettings.defaultSettings()));

        GBxCartCommands.LiveCameraSettings horizontal = new GBxCartCommands.LiveCameraSettings(
                256, 0, 192, 1, true, 0, 3, 1, false, 8, 1, true);
        assertEquals(34238, GBxCartCommands.cameraCaptureClockCount(horizontal));
    }
}