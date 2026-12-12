package com.mraulio.gbcameramanager.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DiagnosticSessionUsbDevicesTest {

    @Test
    public void recordUsbDeviceKeepsEnumeratedDevicesInSnapshot() {
        DiagnosticSession.recordUsbDevice("VID=0x1A86 PID=0x55D4 class=239 candidate=true permission=false");
        DiagnosticSession.recordUsbDevice("VID=0x0403 PID=0x6001 class=2 candidate=true permission=true");

        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();

        assertTrue(snapshot.usbDevices.contains("VID=0x1A86 PID=0x55D4 class=239 candidate=true permission=false"));
        assertTrue(snapshot.usbDevices.contains("VID=0x0403 PID=0x6001 class=2 candidate=true permission=true"));
    }

    @Test
    public void recordUsbDeviceIsBoundedAndSanitized() {
        for (int i = 0; i < 100; i++) {
            DiagnosticSession.recordUsbDevice("device " + i + " token=secret123");
        }

        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();

        assertTrue(snapshot.usbDevices.size() <= 32);
        for (String entry : snapshot.usbDevices) {
            assertTrue("secret must be redacted: " + entry, !entry.contains("secret123"));
        }
        assertEquals("device 99 token=<redacted>", snapshot.usbDevices.get(snapshot.usbDevices.size() - 1));
    }
}
