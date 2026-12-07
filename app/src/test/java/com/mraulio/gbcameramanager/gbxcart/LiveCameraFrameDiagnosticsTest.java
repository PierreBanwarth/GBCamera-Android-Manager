package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertTrue;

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
}
