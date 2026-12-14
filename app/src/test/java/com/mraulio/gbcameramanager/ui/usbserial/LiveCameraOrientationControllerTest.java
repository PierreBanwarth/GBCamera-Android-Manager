package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LiveCameraOrientationControllerTest {
    @Test
    public void contentRotationCancelsTheDisplayRotation() {
        // The frames are device-referenced (the scene turns inside them); the
        // drawable rotation only cancels the UI's own rotation so the picture
        // stays bolted to the device on a rotated display.
        assertEquals(0, LiveCameraOrientationController.previewRotation(0));
        assertEquals(90, LiveCameraOrientationController.previewRotation(1));
        assertEquals(180, LiveCameraOrientationController.previewRotation(2));
        assertEquals(270, LiveCameraOrientationController.previewRotation(3));
    }

    @Test
    public void rotationLockNeedsNoAdjustment() {
        // With the system rotation lock on the display never rotates, so the
        // viewfinder stays bolted to the panel as-is.
        assertEquals(0, LiveCameraOrientationController.previewRotation(0));
    }
}
