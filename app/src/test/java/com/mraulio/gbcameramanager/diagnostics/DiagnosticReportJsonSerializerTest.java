package com.mraulio.gbcameramanager.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;

public class DiagnosticReportJsonSerializerTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void serializesUsbDeviceIdentifiersAndNullableFieldsWithoutSecretOrSerialFields() {
        DiagnosticReport report = new DiagnosticReport();
        report.generated_at = "2026-12-05T12:00:00.000Z";
        report.connection = new DiagnosticReport.Connection();
        report.connection.usb_status = "not connected";
        report.connection.camera_status = "failed";
        report.connection.camera_stage = "frame_sram_read";
        report.reader_firmware = new DiagnosticReport.ReaderFirmware();
        report.reader_firmware.version = 16;
        report.reader_firmware.signature = "L";
        report.reader_firmware.pcb_version = 6;
        report.reader_firmware.device_name = "GBxCart RW";
        report.reader_firmware.camera_profile = "GBXCART_RW_L16";
        report.reader_firmware.power_control_supported = true;
        report.reader_firmware.bootloader_reset_status = "unknown";
        report.reader_firmware.probe_baud_rate = 1000000;
        report.reader_firmware.active_baud_rate = 1500000;
        DiagnosticReport.CameraFrame cameraFrame = new DiagnosticReport.CameraFrame();
        cameraFrame.capture_number = 7;
        cameraFrame.read_attempt = 2;
        cameraFrame.captured_at_epoch_ms = 1796720000000L;
        cameraFrame.complete = false;
        cameraFrame.expected_bytes = 3584;
        cameraFrame.received_bytes = 3;
        cameraFrame.exposure_microseconds = 512;
        cameraFrame.gain_index = 4;
        cameraFrame.voltage_out_millivolts = 160;
        cameraFrame.crc32 = "A1B2C3D4";
        cameraFrame.unique_byte_values = 3;
        cameraFrame.zero_bytes = 1;
        cameraFrame.data_hex = "00FF7E";
        cameraFrame.read = new DiagnosticReport.CameraRead();
        cameraFrame.read.frame_address = 0xA100;
        cameraFrame.read.camera_status = 0x02;
        cameraFrame.read.status_read_count = 1;
        cameraFrame.read.clock_toggles = 33726;
        cameraFrame.read.clock_frequency_mhz = 1;
        cameraFrame.read.duration_ms = 24;
        cameraFrame.read.configured_transfer_size = 4096;
        cameraFrame.read.transfer_command_sizes = java.util.Arrays.asList(3584);
        cameraFrame.read.usb_read_chunk_sizes = java.util.Arrays.asList(1024, 1024, 1024, 512);
        report.camera_frames = Collections.singletonList(cameraFrame);
        report.usb_reader = new DiagnosticReport.UsbReader();
        report.usb_reader.manufacturer = null;
        DiagnosticReport.UsbDeviceInfo usbDevice = new DiagnosticReport.UsbDeviceInfo();
        usbDevice.vid = "0x1A86";
        usbDevice.pid = "0x7523";
        usbDevice.device_class = 0;
        usbDevice.device_subclass = 0;
        DiagnosticReport.UsbInterfaceInfo usbInterface = new DiagnosticReport.UsbInterfaceInfo();
        usbInterface.interface_id = 1;
        usbInterface.class_code = 2;
        usbInterface.subclass = 2;
        usbInterface.protocol = 1;
        usbDevice.interfaces = Collections.singletonList(usbInterface);
        report.usb_devices = Collections.singletonList(usbDevice);
        report.enumerated_usb_devices = Collections.singletonList("VID=0x1A86 PID=0x55D4 class=239 candidate=true permission=false");
        report.application_logs = Collections.singletonList("USB: api_key=<redacted>");
        report.relevant_exceptions = Collections.emptyList();

        JsonObject json = JsonParser.parseString(new DiagnosticReportJsonSerializer().serialize(report)
                ).getAsJsonObject();

        assertEquals(6, json.get("report_version").getAsInt());
        assertEquals("VID=0x1A86 PID=0x55D4 class=239 candidate=true permission=false",
                json.getAsJsonArray("enumerated_usb_devices").get(0).getAsString());
        assertEquals("2026-12-05T12:00:00.000Z", json.get("generated_at").getAsString());
        JsonObject usbDeviceJson = json.getAsJsonArray("usb_devices").get(0).getAsJsonObject();
        assertEquals("0x1A86", usbDeviceJson.get("vid").getAsString());
        assertEquals("0x7523", usbDeviceJson.get("pid").getAsString());
        assertEquals(1, usbDeviceJson.getAsJsonArray("interfaces").get(0)
                .getAsJsonObject().get("interface_id").getAsInt());
        assertEquals("failed", json.getAsJsonObject("connection").get("camera_status").getAsString());
        assertEquals("frame_sram_read", json.getAsJsonObject("connection").get("camera_stage").getAsString());
        JsonObject firmwareJson = json.getAsJsonObject("reader_firmware");
        assertEquals("GBXCART_RW_L16", firmwareJson.get("camera_profile").getAsString());
        assertEquals(6, firmwareJson.get("pcb_version").getAsInt());
        assertEquals(1000000, firmwareJson.get("probe_baud_rate").getAsInt());
        assertEquals(1500000, firmwareJson.get("active_baud_rate").getAsInt());
        JsonObject frameJson = json.getAsJsonArray("camera_frames").get(0).getAsJsonObject();
        assertEquals(false, frameJson.get("complete").getAsBoolean());
        assertEquals(3584, frameJson.get("expected_bytes").getAsInt());
        assertEquals(3, frameJson.get("received_bytes").getAsInt());
        assertEquals(512, frameJson.get("exposure_microseconds").getAsInt());
        assertEquals(4, frameJson.get("gain_index").getAsInt());
        assertEquals(160, frameJson.get("voltage_out_millivolts").getAsInt());
        assertEquals("00FF7E", frameJson.get("data_hex").getAsString());
        JsonObject frameReadJson = frameJson.getAsJsonObject("read");
        assertEquals(0xA100, frameReadJson.get("frame_address").getAsInt());
        assertEquals(0x02, frameReadJson.get("camera_status").getAsInt());
        assertEquals(33726, frameReadJson.get("clock_toggles").getAsInt());
        assertEquals(4096, frameReadJson.get("configured_transfer_size").getAsInt());
        assertEquals(3584, frameReadJson.getAsJsonArray("transfer_command_sizes")
            .get(0).getAsInt());
        assertEquals(4, frameReadJson.getAsJsonArray("usb_read_chunk_sizes").size());
        assertTrue(json.getAsJsonObject("usb_reader").get("manufacturer").isJsonNull());
        assertFalse(json.has("device_serial"));
        assertFalse(json.has("password"));
        assertTrue(json.getAsJsonArray("application_logs").get(0).getAsString().contains("<redacted>"));
    }

    @Test
    public void cleanupOnlyRemovesExpiredReportDirectories() throws Exception {
        File root = temporaryFolder.newFolder("diagnostics");
        File expired = new File(root, "report_expired");
        File recent = new File(root, "report_recent");
        File unrelated = new File(root, "keep_me");
        assertTrue(expired.mkdir());
        assertTrue(recent.mkdir());
        assertTrue(unrelated.mkdir());
        long now = System.currentTimeMillis();
        long sevenDays = 7L * 24 * 60 * 60 * 1000;
        assertTrue(expired.setLastModified(now - sevenDays - 1000));
        assertTrue(recent.setLastModified(now));

        DiagnosticReportGenerator.cleanupOldReports(root, now);

        assertFalse(expired.exists());
        assertTrue(recent.exists());
        assertTrue(unrelated.exists());
    }

    @Test
    public void diagnosticBufferRedactsTokensAndPrivatePaths() {
        DiagnosticSession.recordLog("USB", "api_key=secret /data/user/0/private/files/save.sav");
        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();
        String latest = snapshot.logs.get(snapshot.logs.size() - 1);

        assertTrue(latest.contains("api_key=<redacted>"));
        assertFalse(latest.contains("secret"));
        assertFalse(latest.contains("save.sav"));
    }

    @Test
    public void diagnosticSessionRetainsOnlyTheFiveMostRecentCameraFrames() {
        DiagnosticSession.resetCameraFrames();
        for (int captureNumber = 1; captureNumber <= 6; captureNumber++) {
            DiagnosticSession.recordCameraFrame(captureNumber, 1, 1,
                    new byte[] {(byte) captureNumber}, true);
        }

        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();

        assertEquals(5, snapshot.cameraFrames.size());
        assertEquals(2, snapshot.cameraFrames.get(0).captureNumber);
        assertEquals(6, snapshot.cameraFrames.get(4).captureNumber);
        assertEquals("06", snapshot.cameraFrames.get(4).dataHex);
        DiagnosticSession.resetCameraFrames();
        assertTrue(DiagnosticSession.snapshot().cameraFrames.isEmpty());
    }

    @Test
    public void retainsLatestPartialReadAlongsideRecentCompleteFrames() {
        DiagnosticSession.resetCameraFrames();
        DiagnosticSession.recordCameraFrame(1, 1, 2, new byte[] {1}, false);
        for (int captureNumber = 2; captureNumber <= 8; captureNumber++) {
            DiagnosticSession.recordCameraFrame(captureNumber, 1, 2, new byte[] {2, 3}, true);
        }
        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();
        assertEquals(5, snapshot.cameraFrames.size());
        assertFalse(snapshot.cameraFrames.get(0).complete);
        assertEquals(1, snapshot.cameraFrames.get(0).captureNumber);
        assertEquals(5, snapshot.cameraFrames.get(1).captureNumber);
        assertEquals(8, snapshot.cameraFrames.get(4).captureNumber);

        DiagnosticSession.recordCameraFrame(9, 1, 2, new byte[] {4}, false);
        snapshot = DiagnosticSession.snapshot();
        assertEquals(5, snapshot.cameraFrames.size());
        assertEquals(9, snapshot.cameraFrames.get(4).captureNumber);
        assertFalse(snapshot.cameraFrames.get(4).complete);
        DiagnosticSession.resetCameraFrames();
    }
}