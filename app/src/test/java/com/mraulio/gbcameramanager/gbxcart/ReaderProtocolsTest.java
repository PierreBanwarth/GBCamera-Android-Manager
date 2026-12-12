package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Covers the per-device wire protocols of the reference program in
 * context/FlashGBX-master (hw_GBFlash.py, hw_GBxCartRW.py, hw_GameBub.py, hw_JoeyJr.py).
 */
public class ReaderProtocolsTest {

    @Test
    public void probeBaudRateFollowsDeviceFamily() {
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE,
                ReaderProtocols.probeBaudRateFor(0x1209, 0xB010));
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE,
                ReaderProtocols.probeBaudRateFor(0x0483, 0x5740));
        assertEquals(GBxCartConstants.BAUDRATE,
                ReaderProtocols.probeBaudRateFor(0x1A86, 0x7523));
        assertEquals(GBxCartConstants.BAUDRATE,
                ReaderProtocols.probeBaudRateFor(0x16C0, 0x27DD));
        assertEquals(GBxCartConstants.BAUDRATE,
                ReaderProtocols.probeBaudRateFor(0x0403, 0x6001));
    }

    @Test
    public void ch340ReadersShareOneUsbIdButResolveByFirmwareName() {
        assertEquals("gbxcart-rw",
                ReaderProtocols.resolve(0x1A86, 0x7523, null, "GBxCart RW").id());
        assertEquals("gbflash-ch340",
                ReaderProtocols.resolve(0x1A86, 0x7523, null, "GBFlash").id());
        assertEquals("gbflash-cdc",
                ReaderProtocols.resolve(0x16C0, 0x27DD, null, "GBFlash").id());
        assertEquals("game-bub",
                ReaderProtocols.resolve(0x1209, 0xB010, null, "Game Bub").id());
        assertEquals("joey-jr",
                ReaderProtocols.resolve(0x0483, 0x5740, null, "Joey Jr").id());
        assertEquals("generic-lk",
                ReaderProtocols.resolve(0x0403, 0x6001, null, "GBxCart RW").id());
    }

    @Test
    public void gbxCartRwUsesAckWindowOnlyOnPcb5And6WithL16() {
        ReaderProtocol rw = ReaderProtocols.resolve(0x1A86, 0x7523, null, "GBxCart RW");
        assertTrue(rw.supportsAckTransport(16, 'L', 5));
        assertTrue(rw.supportsAckTransport(16, 'L', 6));
        assertFalse(rw.supportsAckTransport(16, 'L', 101));
        assertFalse(rw.supportsAckTransport(15, 'L', 5));
        assertFalse(rw.supportsAckTransport(16, 'E', 5));
        assertEquals(GBxCartConstants.GBXCART_RW_FAST_BAUDRATE, rw.fastBaudRate());
        assertEquals(64, rw.sramReadChunkSize());
        assertEquals(64, rw.cameraHeaderChunkSize());
        assertTrue(rw.resetRomRegisterBeforeCartTypeRead());
        assertNull(rw.liveCameraIssue(16, 'L', 6, CameraClockProfile.GBXCART_RW_L16));
        assertTrue(rw.liveCameraIssue(16, 'L', 4, CameraClockProfile.UNSUPPORTED) != null);
        assertEquals(CameraClockProfile.GBXCART_RW_L16,
                rw.clockProfile("GBxCart RW", 6, 0x1A86, 0x7523, null));
        assertEquals(CameraClockProfile.UNSUPPORTED,
                rw.clockProfile("GBxCart RW", 4, 0x1A86, 0x7523, null));
    }

    @Test
    public void gbFlashNeverNegotiatesAckTransportAndKeepsLegacyProfileOnPcb13() {
        ReaderProtocol cdc = ReaderProtocols.resolve(0x16C0, 0x27DD, null, "GBFlash");
        assertFalse(cdc.supportsAckTransport(16, 'L', 13));
        assertEquals(GBxCartConstants.LK_CDC_FAST_BAUDRATE, cdc.fastBaudRate()); // hw_GBFlash runs at 2 Mbaud
        assertEquals(CameraClockProfile.GBFLASH_V13A_LEGACY,
                cdc.clockProfile("GBFlash", 13, 0x16C0, 0x27DD, null));
        assertEquals(CameraClockProfile.GBFLASH_L16,
                cdc.clockProfile("GBFlash", 12, 0x16C0, 0x27DD, null));
        assertEquals(CameraClockProfile.GBFLASH_V13A_LEGACY,
                cdc.clockProfile("", -1, 0x16C0, 0x27DD, "GBFlash v1.3a"));
        assertNull(cdc.liveCameraIssue(12, 'L', 13, CameraClockProfile.GBFLASH_V13A_LEGACY));
        assertNull(cdc.liveCameraIssue(16, 'L', 12, CameraClockProfile.GBFLASH_L16));
        assertTrue(cdc.liveCameraIssue(15, 'L', 12, CameraClockProfile.GBFLASH_L16) != null);
    }

    @Test
    public void gameBubSplits64ByteAlignedWritesAndAcceptsEFirmware() {
        ReaderProtocol gameBub = ReaderProtocols.resolve(0x1209, 0xB010, null, "Game Bub");
        assertTrue(gameBub.splitWritesAt64ByteBoundary());
        assertFalse(gameBub.supportsAckTransport(16, 'L', 0));
        assertEquals(1024, gameBub.sramReadChunkSize());
        assertEquals(CameraClockProfile.GAME_BUB_L16,
                gameBub.clockProfile("Game Bub", 0, 0x1209, 0xB010, null));
        assertNull(gameBub.liveCameraIssue(16, 'L', 0, CameraClockProfile.GAME_BUB_L16));
        assertNull(gameBub.liveCameraIssue(16, 'E', 0, CameraClockProfile.GAME_BUB_L16));
        assertTrue(gameBub.liveCameraIssue(15, 'L', 0, CameraClockProfile.GAME_BUB_L16) != null);
    }

    @Test
    public void joeyJrNeedsHandshakeAndReadsLargeChunks() {
        ReaderProtocol joey = ReaderProtocols.resolve(0x0483, 0x5740, null, "Joey Jr");
        assertTrue(joey.needsJoeyHandshake());
        assertEquals(0x2000, joey.sramReadChunkSize());
        assertEquals(CameraClockProfile.JOEY_JR_L16,
                joey.clockProfile("Joey Jr", 0, 0x0483, 0x5740, null));
        assertNull(joey.liveCameraIssue(16, 'L', 0, CameraClockProfile.JOEY_JR_L16));
        assertTrue(joey.liveCameraIssue(15, 'L', 0, CameraClockProfile.JOEY_JR_L16) != null);
    }

    @Test
    public void genericFallbackIsConservative() {
        ReaderProtocol generic = ReaderProtocols.generic();
        assertEquals(GBxCartConstants.BAUDRATE, generic.probeBaudRate());
        assertEquals(64, generic.sramReadChunkSize());
        assertEquals(CameraClockProfile.GENERIC_LK_L16,
                generic.clockProfile("Test reader", 0, -1, -1, null));
        assertNull(generic.liveCameraIssue(16, 'L', 0, CameraClockProfile.GENERIC_LK_L16));
        assertTrue(generic.liveCameraIssue(12, 'L', 0, CameraClockProfile.GENERIC_LK_L16) != null);
    }

    @Test
    public void liveCameraCompatibilityIsResolvedPerProtocol() {
        assertNull(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "GBxCart RW",
                5, 0x1A86, 0x7523));
        assertTrue(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "GBxCart RW",
                4, 0x1A86, 0x7523) != null);
        assertNull(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "Game Bub",
                0, 0x1209, 0xB010));
        assertNull(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "Joey Jr",
                0, 0x0483, 0x5740));
        assertNull(GBxCartCommands.liveCameraCompatibilityIssue(16, 'L', "GBFlash",
                12, 0x16C0, 0x27DD));
        assertNull(GBxCartCommands.liveCameraCompatibilityIssue(12, 'L', "GBFlash",
                13, 0x1A86, 0x7523));
    }
}
