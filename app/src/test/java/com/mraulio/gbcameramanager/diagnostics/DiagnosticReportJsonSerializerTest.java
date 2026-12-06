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
    public void serializesVersionAndNullableFieldsWithoutSecretOrSerialFields() {
        DiagnosticReport report = new DiagnosticReport();
        report.generated_at = "2026-12-05T12:00:00.000Z";
        report.connection = new DiagnosticReport.Connection();
        report.connection.usb_status = "not connected";
        report.connection.camera_status = "failed";
        report.connection.camera_stage = "frame_sram_read";
        report.usb_reader = new DiagnosticReport.UsbReader();
        report.usb_reader.manufacturer = null;
        report.application_logs = Collections.singletonList("USB: api_key=<redacted>");
        report.relevant_exceptions = Collections.emptyList();

        JsonObject json = JsonParser.parseString(new DiagnosticReportJsonSerializer().serialize(report)
                ).getAsJsonObject();

        assertEquals(2, json.get("report_version").getAsInt());
        assertEquals("2026-12-05T12:00:00.000Z", json.get("generated_at").getAsString());
        assertEquals("failed", json.getAsJsonObject("connection").get("camera_status").getAsString());
        assertEquals("frame_sram_read", json.getAsJsonObject("connection").get("camera_stage").getAsString());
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
}