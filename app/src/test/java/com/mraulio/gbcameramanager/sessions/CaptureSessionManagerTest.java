package com.mraulio.gbcameramanager.sessions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Collections;
import java.util.Arrays;

public class CaptureSessionManagerTest {
    @Test
    public void validatesAndNormalizesSessionTitleAndPrefix() {
        assertEquals("Concert samedi", CaptureSessionManager.validateTitle(" Concert samedi "));
        assertEquals("Concert_Salle_A", CaptureSessionManager.validatePrefix("Concert / Salle A",
                Collections.emptyList()));
    }

    @Test
    public void rejectsDuplicatePrefixAndBlankTitle() {
        CaptureSessionManager.CaptureSession existing = new CaptureSessionManager.CaptureSession(
                "id", "One", "same", 0);
        try {
            CaptureSessionManager.validatePrefix("SAME", Collections.singletonList(existing));
            fail("Expected duplicate prefix rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("already used"));
        }
        try {
            CaptureSessionManager.validateTitle(" ");
            fail("Expected missing title rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("title"));
        }
    }

    @Test
    public void sessionTitleIsAlwaysIncludedInDeduplicatedTags() {
        assertEquals(Arrays.asList("Concert", "Voyage", "Nuit"),
                CaptureSessionManager.buildTags("Concert", "Voyage, Concert, Nuit"));
    }
}