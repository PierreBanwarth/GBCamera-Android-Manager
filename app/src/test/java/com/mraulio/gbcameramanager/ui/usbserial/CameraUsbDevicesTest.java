package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CameraUsbDevicesTest {
    @Test
    public void recognizesCameraReaderSerialChips() {
        assertTrue(CameraUsbDevices.isCandidate(0x0403, 0x6001));
        assertTrue(CameraUsbDevices.isCandidate(0x0403, 0x6015));
        assertTrue(CameraUsbDevices.isCandidate(0x1a86, 0x7523));
        assertTrue(CameraUsbDevices.isCandidate(0x1a86, 0x5523));
        assertTrue(CameraUsbDevices.isCandidate(0x1a86, 0x55d4));
        assertTrue(CameraUsbDevices.isCandidate(0x1209, 0xb010));
        assertTrue(CameraUsbDevices.isCandidate(0x0483, 0x5740));
        assertTrue(CameraUsbDevices.isCandidate(0x16c0, 0x27dd));
    }

    @Test
    public void doesNotAutoStartForPicoOrOtherDevices() {
        assertFalse(CameraUsbDevices.isCandidate(0xcafe, 0x4001));
        assertFalse(CameraUsbDevices.isCandidate(0x2341, 0x0043));
        assertFalse(CameraUsbDevices.isCandidate(0x0403, 0x1234));
        assertFalse(CameraUsbDevices.isCandidate(0x1209, 0xb011));
        assertFalse(CameraUsbDevices.isCandidate(0x0483, 0x5741));
        assertFalse(CameraUsbDevices.isCandidate(0x16c0, 0x27de));
    }

    @Test
    public void autoStartRequiresFreshLaunchGalleryAndConnectedReader() {
        assertTrue(CameraUsbDevices.shouldAutoOpen(true, true, true));
        assertFalse(CameraUsbDevices.shouldAutoOpen(false, true, true));
        assertFalse(CameraUsbDevices.shouldAutoOpen(true, false, true));
        assertFalse(CameraUsbDevices.shouldAutoOpen(true, true, false));
    }
}
