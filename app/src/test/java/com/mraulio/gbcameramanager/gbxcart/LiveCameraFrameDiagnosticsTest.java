package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LiveCameraFrameDiagnosticsTest {
    @Test
    public void reportsFrameSizeAndUniformDataWithoutIncludingImageBytes() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];

        String diagnostics = GBxCartCommands.cameraFrameDiagnostics(frame);

        assertTrue(diagnostics.contains("bytes=3584"));
        assertTrue(diagnostics.contains("uniqueByteValues=1"));
        assertTrue(diagnostics.contains("zeroBytes=3584"));
        assertTrue(diagnostics.contains("bandCrc32="));
    }

    @Test
    public void reportsChangesAcrossFrameBands() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        frame[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE / 2] = 1;

        String diagnostics = GBxCartCommands.cameraFrameDiagnostics(frame);

        assertTrue(diagnostics.contains("uniqueByteValues=2"));
        assertTrue(diagnostics.contains("zeroBytes=3583"));
    }

    @Test
    public void detectsOnlyNonemptyAllFFFrames() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        java.util.Arrays.fill(frame, (byte) 0xFF);
        assertTrue(GBxCartCommands.isAllFF(frame));
        frame[frame.length - 1] = 0;
        assertFalse(GBxCartCommands.isAllFF(frame));
        assertFalse(GBxCartCommands.isAllFF(new byte[0]));
    }

    @Test
    public void decodesGameBoyTileBitplanesInReferenceOrder() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        frame[0] = (byte) 0xA0;
        frame[1] = (byte) 0x60;
        int[] pixels = new int[GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH
                * GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT];
        GBxCartCommands.decodeLiveCameraFrame(frame,
                new GBxCartCommands.LivePalette("test", new int[] {10, 11, 12, 13}), pixels);
        assertEquals(11, pixels[0]);
        assertEquals(12, pixels[1]);
        assertEquals(13, pixels[2]);
        assertEquals(10, pixels[3]);
    }
}
