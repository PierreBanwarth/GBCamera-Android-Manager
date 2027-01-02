package com.mraulio.gbcameramanager.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * JVM tests for the pure helpers of the phone-gallery mirror (no Android).
 */
public class PhoneGallerySyncTest {

    private static final long TS = 1704067200000L; // 2024-01-01 00:00:00 UTC

    @Test
    public void displayNameContainsTimestampAndHashPrefix() {
        // The timestamp is rendered in the device timezone, so only its
        // shape is asserted here; the hash part is exact.
        assertTrue(PhoneGallerySync.buildPhotoDisplayName("abcdef1234567890", TS)
                .matches("GBCamera_\\d{8}_\\d{6}_abcdef12\\.png"));
    }

    @Test
    public void displayNameKeepsShortHashesAsIs() {
        assertTrue(PhoneGallerySync.buildPhotoDisplayName("ab12", TS)
                .matches("GBCamera_\\d{8}_\\d{6}_ab12\\.png"));
    }

    @Test
    public void displayNameToleratesNullHash() {
        assertTrue(PhoneGallerySync.buildPhotoDisplayName(null, TS)
                .matches("GBCamera_\\d{8}_\\d{6}_\\.png"));
    }

    @Test
    public void mirrorNameMatchesSameHash() {
        String name = PhoneGallerySync.buildPhotoDisplayName("abcdef1234567890", TS);
        assertTrue(PhoneGallerySync.isMirrorName(name, "abcdef1234567890"));
    }

    @Test
    public void mirrorNameRejectsDifferentHashAndNulls() {
        String name = PhoneGallerySync.buildPhotoDisplayName("abcdef1234567890", TS);
        assertFalse(PhoneGallerySync.isMirrorName(name, "1111"));
        assertFalse(PhoneGallerySync.isMirrorName(name, null));
        assertFalse(PhoneGallerySync.isMirrorName(null, "abcdef1234567890"));
        assertFalse(PhoneGallerySync.isMirrorName("", "abcdef1234567890"));
    }
}
