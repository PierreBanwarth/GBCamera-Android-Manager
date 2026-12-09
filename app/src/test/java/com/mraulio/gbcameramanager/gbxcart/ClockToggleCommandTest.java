package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import org.junit.Test;

import java.lang.reflect.Proxy;

public class ClockToggleCommandTest {
    @Test
    public void gbxRwAckTransportEscapesEveryFFByte() {
        assertArrayEquals(new byte[] {0x12, (byte) 0xFF, (byte) 0xFF, 0x34,
                        (byte) 0xFF, (byte) 0xFF},
                GBxCartCommands.escapeGbxRwAckPayload(
                        new byte[] {0x12, (byte) 0xFF, 0x34, (byte) 0xFF}));
    }

    @Test
    public void gbxRwAckWindowAdvancesEvery64ReceivedBytes() throws Exception {
        GBxCartCommands.GbxRwAckState state = new GBxCartCommands.GbxRwAckState();
        state.setEnabled(true);
        assertEquals(64, state.readLimit(4096));
        assertEquals(-1, state.recordRead(63));
        assertEquals(1, state.readLimit(64));
        assertEquals(0, state.recordRead(1));
        assertEquals(64, state.readLimit(64));
        assertEquals(1, state.recordRead(64));
    }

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
    public void firmware16SupportsFlashGbxDefaultOneMhzClock() {
        assertArrayEquals(new byte[] {(byte) 0xa9, 0, 0, 0, 50, 1},
                GBxCartCommands.createClockToggleCommand(16, 50, 1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void olderFirmwareCannotSelectClockFrequency() {
        GBxCartCommands.createClockToggleCommand(15, 50, 1);
    }

    @Test
    public void liveCameraClockCountUsesExposureRegisterAndVerticalSharpening() {
        assertEquals(33726, GBxCartCommands.cameraCaptureClockCount(
                GBxCartCommands.LiveCameraSettings.defaultSettings()));

        GBxCartCommands.LiveCameraSettings horizontal = new GBxCartCommands.LiveCameraSettings(
                256, 0, 192, 1, true, 0, 3, 1, false, 8, 1, true);
        assertEquals(34238, GBxCartCommands.cameraCaptureClockCount(horizontal));
    }

        @Test
        public void liveCameraExposureRegisterIsSerializedBigEndian() {
                byte[] parameters = GBxCartCommands.LiveCameraSettings.defaultSettings()
                                .withExposure(512).toParameterRegisters();

                assertEquals(0x00, parameters[1] & 0xFF);
                assertEquals(0x20, parameters[2] & 0xFF);
        }

        @Test
        public void automaticCameraStartsWithFlashGbxReferenceRegisters() {
                byte[] parameters = GBxCartCommands.initialAutomaticCameraSettings().toParameterRegisters();

                assertArrayEquals(new byte[] {
                        (byte) 0xE4, 0x10, 0x00, 0x03, (byte) 0xA0
                }, parameters);
                byte[] dither = GBxCartCommands.initialAutomaticCameraSettings()
                        .createDitherPatternRegisters();
                assertEquals(0x8C, dither[0] & 0xFF);
                assertEquals(0x98, dither[1] & 0xFF);
                assertEquals(0xAC, dither[2] & 0xFF);
        }

        @Test
        public void onlyGameBoyCameraCartridgeTypeIsAccepted() {
                assertTrue(GBxCartCommands.isGameBoyCameraCartridgeType(0xFC));
                assertFalse(GBxCartCommands.isGameBoyCameraCartridgeType(0x10));
        }

        @Test
        public void extractsCameraTypeFromFullFlashGbxHeader() {
                byte[] header = new byte[0x150];
                header[0x147] = (byte) 0xFC;
                assertEquals(0xFC, GBxCartCommands.cameraCartridgeType(header));
        }

    @Test
    public void liveCameraRequiresL16AndAClkCapableGbxCartRevision() {
        assertTrue(GBxCartCommands.liveCameraCompatibilityIssue(15, 'L', "Game Bub",
        0, 0x1209, 0xb010) != null);
        assertTrue(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "GBxCart RW",
        4, 0x1a86, 0x7523) != null);
        assertEquals(null, GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "GBxCart RW",
        5, 0x1a86, 0x7523));
        assertEquals(null, GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "Game Bub",
        0, 0x1209, 0xb010));
    }

    @Test
    public void selectsGbFlashV13aAndUsesReferenceRegisterWrites() {
        assertEquals(GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY,
                GBxCartCommands.resolveCameraClockProfile("GBFlash", 13, 0x1a86, 0x7523, null));
        assertEquals(GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY,
                GBxCartCommands.resolveCameraClockProfile("", -1, 0x16c0, 0x27dd, "GBFlash v1.3a"));
        assertEquals(null, GBxCartCommands.liveCameraCompatibilityIssue(12, 'L', "GBFlash",
        13, 0x1a86, 0x7523));
        assertEquals(GBxCartCommands.CameraClockProfile.UNSUPPORTED,
                GBxCartCommands.resolveCameraClockProfile("GBxCart RW", 4, 0x1a86, 0x7523, null));
        assertEquals(48, GBxCartCommands.cameraRegisterWriteChunkSize(
                GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY, 48));
        assertEquals(48, GBxCartCommands.cameraRegisterWriteChunkSize(
                GBxCartCommands.CameraClockProfile.GBXCART_RW_L16, 48));
    }

    @Test
    public void selectsKnownClockProfilesByUsbIdentityAndBoardRevision() {
        GBxCartCommands.CameraClockProfile gameBub = GBxCartCommands.resolveCameraClockProfile(
                "Game Bub", 0, 0x1209, 0xb010, null);
        GBxCartCommands.CameraClockProfile joeyJr = GBxCartCommands.resolveCameraClockProfile(
                "Joey Jr", 0, 0x0483, 0x5740, null);
        GBxCartCommands.CameraClockProfile gbFlash = GBxCartCommands.resolveCameraClockProfile(
                "GBFlash", 12, 0x16c0, 0x27dd, null);
        GBxCartCommands.CameraClockProfile gbxCart = GBxCartCommands.resolveCameraClockProfile(
                "GBxCart RW", 5, 0x1a86, 0x7523, null);
        GBxCartCommands.CameraClockProfile generic = GBxCartCommands.resolveCameraClockProfile(
                "LK reader", 0, 0x0403, 0x6001, null);

        assertEquals(GBxCartCommands.CameraClockProfile.GAME_BUB_L16, gameBub);
        assertEquals(GBxCartCommands.CameraClockProfile.JOEY_JR_L16, joeyJr);
        assertEquals(GBxCartCommands.CameraClockProfile.GBFLASH_L16, gbFlash);
        assertEquals(GBxCartCommands.CameraClockProfile.GBXCART_RW_L16, gbxCart);
        assertEquals(GBxCartCommands.CameraClockProfile.GENERIC_LK_L16, generic);
        assertEquals(GBxCartConstants.GBXCART_RW_FAST_BAUDRATE, gbxCart.serialBaudRate);
        assertEquals(64, gbxCart.sramReadChunkSize);
        assertEquals(1024, gameBub.sramReadChunkSize);
        assertEquals(0x2000, joeyJr.sramReadChunkSize);
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE, gameBub.serialBaudRate);
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE, joeyJr.serialBaudRate);
        assertEquals(GBxCartConstants.BAUDRATE, gbFlash.serialBaudRate);
        assertEquals(64, gbFlash.sramReadChunkSize);
        for (GBxCartCommands.CameraClockProfile profile :
                new GBxCartCommands.CameraClockProfile[] {gameBub, joeyJr, gbFlash, gbxCart, generic}) {
            assertEquals(0x03, profile.triggerValue);
            assertEquals(1, profile.clockFrequencyMhz);
            assertEquals(0, profile.clockTogglesPerPoll);
        }
        assertEquals(0x03, GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY.triggerValue);
        assertEquals(1, GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY.clockFrequencyMhz);
        assertEquals(0, GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY.clockTogglesPerPoll);
    }

    @Test
    public void selectsReferenceProbeBaudForGameBubAndJoeyJr() {
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE,
                GBxCartCommands.firmwareProbeBaudRate(0x1209, 0xB010));
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE,
                GBxCartCommands.firmwareProbeBaudRate(0x0483, 0x5740));
        assertEquals(GBxCartConstants.BAUDRATE,
                GBxCartCommands.firmwareProbeBaudRate(0x16C0, 0x27DD));
        assertEquals(GBxCartConstants.BAUDRATE,
                GBxCartCommands.firmwareProbeBaudRate(0x1A86, 0x7523));
    }

    @Test
    public void firmwareSessionsRemainIsolatedPerUsbPort() throws Exception {
        UsbSerialPort legacyPort = createPortProxy();
        UsbSerialPort unsupportedPort = createPortProxy();
        String unsupportedIssue = "This reader revision is not supported";
        GBxCartCommands.rememberDeviceSession(legacyPort, new GBxCartCommands.DeviceSession(
                12, 'L', 13, "GBFlash", true, false,
                GBxCartCommands.CameraClockProfile.GBFLASH_V13A_LEGACY, null));
        GBxCartCommands.rememberDeviceSession(unsupportedPort, new GBxCartCommands.DeviceSession(
                16, 'L', 4, "GBxCart RW", true, false,
                GBxCartCommands.CameraClockProfile.UNSUPPORTED, unsupportedIssue));

        try {
            assertEquals("GBFlash", GBxCartCommands.deviceName(legacyPort));
            assertEquals("GBxCart RW", GBxCartCommands.deviceName(unsupportedPort));
            assertEquals(null, GBxCartCommands.liveCameraCompatibilityIssue(legacyPort));
            assertEquals(unsupportedIssue,
                    GBxCartCommands.liveCameraCompatibilityIssue(unsupportedPort));

            GBxCartCommands.forgetDeviceSession(legacyPort);
            assertTrue(GBxCartCommands.liveCameraCompatibilityIssue(legacyPort).contains("not been identified"));
            assertEquals(unsupportedIssue,
                    GBxCartCommands.liveCameraCompatibilityIssue(unsupportedPort));
        } finally {
            GBxCartCommands.forgetDeviceSession(legacyPort);
            GBxCartCommands.forgetDeviceSession(unsupportedPort);
        }
    }

    private static UsbSerialPort createPortProxy() {
        return (UsbSerialPort) Proxy.newProxyInstance(UsbSerialPort.class.getClassLoader(),
                new Class<?>[] {UsbSerialPort.class}, (proxy, method, args) -> {
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == args[0];
                    return null;
                });
    }
}