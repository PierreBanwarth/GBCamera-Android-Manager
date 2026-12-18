package com.mraulio.gbcameramanager.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdateCheckerTest {

    @Test
    public void newerPatchIsNewer() {
        assertTrue(UpdateChecker.isNewer("1.9.2", "1.9.3"));
    }

    @Test
    public void sameVersionIsNotNewer() {
        assertFalse(UpdateChecker.isNewer("1.9.2", "1.9.2"));
    }

    @Test
    public void olderVersionIsNotNewer() {
        assertFalse(UpdateChecker.isNewer("1.9.2", "1.9.1"));
    }

    @Test
    public void numericCompareBeatsLexicographic() {
        // "1.10.0" < "1.9.9" lexicographically; it must be newer numerically.
        assertTrue(UpdateChecker.isNewer("1.9.9", "1.10.0"));
    }

    @Test
    public void majorBumpIsNewer() {
        assertTrue(UpdateChecker.isNewer("1.9.2", "2.0.0"));
    }

    @Test
    public void missingPartsCountAsZero() {
        assertTrue(UpdateChecker.isNewer("1.9", "1.9.1"));
        assertFalse(UpdateChecker.isNewer("1.9.1", "1.9"));
    }

    @Test
    public void hotfixSegmentIsCompared() {
        assertTrue(UpdateChecker.isNewer("1.9.3", "1.9.3.1"));
        assertFalse(UpdateChecker.isNewer("1.9.3.1", "1.9.3"));
        assertFalse(UpdateChecker.isNewer("1.9.3.1", "1.9.3.1"));
        assertTrue(UpdateChecker.isNewer("1.9.3.1", "1.9.4"));
    }

    @Test
    public void suffixIsIgnored() {
        assertTrue(UpdateChecker.isNewer("1.9.2-rc1", "1.9.3"));
        assertFalse(UpdateChecker.isNewer("1.9.3", "1.9.3-beta"));
    }

    @Test
    public void malformedIsNeverNewer() {
        assertFalse(UpdateChecker.isNewer("1.9.2", ""));
        assertFalse(UpdateChecker.isNewer("1.9.2", null));
        assertFalse(UpdateChecker.isNewer("1.9.2", "latest"));
    }
}
