package com.mraulio.gbcameramanager.telemetry;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class TelemetryBatchTest {

    @Test
    public void escapeJsonEscapesSpecialCharacters() {
        assertEquals("a\\\"b\\\\c\\nd", TelemetryWorker.escapeJson("a\"b\\c\nd"));
        assertEquals("tab\\there", TelemetryWorker.escapeJson("tab\there"));
        assertEquals("", TelemetryWorker.escapeJson(""));
    }

    @Test
    public void buildBatchBodyJoinsEventLines() {
        String body = TelemetryWorker.buildBatchBody("install-123", "1.8.1",
                Arrays.asList("{\"i\":0}", "{\"i\":1}"));
        assertEquals("{\"install_id\":\"install-123\",\"app_version\":\"1.8.1\","
                + "\"events\":[{\"i\":0},{\"i\":1}]}", body);
    }

    @Test
    public void buildBatchBodyHandlesEmptyBatch() {
        String body = TelemetryWorker.buildBatchBody("id", "v",
                Collections.emptyList());
        assertEquals("{\"install_id\":\"id\",\"app_version\":\"v\",\"events\":[]}", body);
    }

    @Test
    public void buildBatchBodyEscapesIdentifiers() {
        String body = TelemetryWorker.buildBatchBody("we\"ird", "v\"1",
                Collections.singletonList("{\"i\":0}"));
        assertEquals("{\"install_id\":\"we\\\"ird\",\"app_version\":\"v\\\"1\","
                + "\"events\":[{\"i\":0}]}", body);
    }
}
