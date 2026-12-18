package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pure JVM tests for the LiveCameraProfile value object: encode/decode
 * round trip on every field (including bound extremes), defaults coherent
 * with GBxCartCommands.LiveCameraSettings.defaultSettings(), and rejection
 * of invalid encodings.
 */
public class LiveCameraProfileTest {

    private static LiveCameraProfile profile(String name, String paletteId) {
        return new LiveCameraProfile(name,
                512, 2, 320, 1, false, 3, 5, 2, true, 12, 4, false,
                paletteId, 2, 60, true, true);
    }

    @Test
    public void roundTripRestoresEveryField() {
        LiveCameraProfile original = profile("Studio", "palette-42");
        LiveCameraProfile decoded = LiveCameraProfile.decode(original.encode());
        assertEquals(original, decoded);
        assertEquals("Studio", decoded.name);
        assertEquals(512, decoded.exposureMicroseconds);
        assertEquals(2, decoded.gainIndex);
        assertEquals(320, decoded.voltageOutMillivolts);
        assertEquals(1, decoded.edgeOperation);
        assertEquals(false, decoded.edgeExclusive);
        assertEquals(3, decoded.edgeRatioIndex);
        assertEquals(5, decoded.voltageReferenceIndex);
        assertEquals(2, decoded.zeroPointIndex);
        assertEquals(true, decoded.invertOutput);
        assertEquals(12, decoded.contrastLevel);
        assertEquals(4, decoded.ditherPattern);
        assertEquals(false, decoded.ditherHighLight);
        assertEquals("palette-42", decoded.paletteId);
        assertEquals(2, decoded.effectModeOrdinal);
        assertEquals(60, decoded.effectStrength);
        assertEquals(true, decoded.autoEnabled);
        assertEquals(true, decoded.snap);
    }

    @Test
    public void roundTripAtBoundExtremes() {
        LiveCameraProfile extreme = new LiveCameraProfile("extreme",
                LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS, 0,
                LiveCameraProfile.MIN_VOLTAGE_OUT_MILLIVOLTS, 0, false, 0, 0, 0,
                false, LiveCameraProfile.MIN_CONTRAST_LEVEL, 0, false,
                "p", 0, 0, false, false);
        assertEquals(extreme, LiveCameraProfile.decode(extreme.encode()));

        LiveCameraProfile otherExtreme = new LiveCameraProfile("extreme2",
                LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, LiveCameraProfile.MAX_GAIN_INDEX,
                LiveCameraProfile.MAX_VOLTAGE_OUT_MILLIVOLTS,
                LiveCameraProfile.MAX_EDGE_OPERATION_INDEX, true,
                LiveCameraProfile.MAX_EDGE_RATIO_INDEX, LiveCameraProfile.MAX_VOLTAGE_REFERENCE_INDEX,
                LiveCameraProfile.MAX_ZERO_POINT_INDEX, true,
                LiveCameraProfile.MAX_CONTRAST_LEVEL, LiveCameraProfile.MAX_DITHER_PATTERN_INDEX,
                true, "p", LiveCameraProfile.MAX_EFFECT_MODE_ORDINAL,
                LiveCameraProfile.MAX_EFFECT_STRENGTH, true, true);
        assertEquals(otherExtreme, LiveCameraProfile.decode(otherExtreme.encode()));
    }

    @Test
    public void roundTripEscapesTextDelimiters() {
        LiveCameraProfile tricky = profile("a|b\\c|d", "x|y\\z");
        LiveCameraProfile decoded = LiveCameraProfile.decode(tricky.encode());
        assertEquals(tricky, decoded);
        assertEquals("a|b\\c|d", decoded.name);
        assertEquals("x|y\\z", decoded.paletteId);
    }

    @Test
    public void defaultProfileMatchesLiveCameraSettingsDefaults() {
        // Values copied from GBxCartCommands.LiveCameraSettings.defaultSettings():
        // (0x10000, GAIN_CALIBRATION_INDEX=4, 192, 0, true, 0, 3, 1, false, 8, 1, true).
        LiveCameraProfile d = LiveCameraProfile.defaultProfile("Default", "dm-green");
        assertEquals("Default", d.name);
        assertEquals(0x10000, d.exposureMicroseconds);
        assertEquals(4, d.gainIndex);
        assertEquals(192, d.voltageOutMillivolts);
        assertEquals(0, d.edgeOperation);
        assertEquals(true, d.edgeExclusive);
        assertEquals(0, d.edgeRatioIndex);
        assertEquals(3, d.voltageReferenceIndex);
        assertEquals(1, d.zeroPointIndex);
        assertEquals(false, d.invertOutput);
        assertEquals(8, d.contrastLevel);
        assertEquals(1, d.ditherPattern);
        assertEquals(true, d.ditherHighLight);
        assertEquals(0, d.effectModeOrdinal);
        assertEquals(0, d.effectStrength);
        assertEquals(true, d.autoEnabled);
        assertEquals(false, d.snap);
        // The default profile must survive its own round trip.
        assertEquals(d, LiveCameraProfile.decode(d.encode()));
    }

    @Test
    public void decodeRejectsEmptyAndNull() {
        try {
            LiveCameraProfile.decode("");
            throw new AssertionError("Expected IllegalArgumentException for empty string");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("null or empty"));
        }
        try {
            LiveCameraProfile.decode(null);
            throw new AssertionError("Expected IllegalArgumentException for null");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("null or empty"));
        }
    }

    @Test
    public void decodeRejectsUnknownHeader() {
        LiveCameraProfile p = profile("a", "b");
        String encoded = p.encode().replace("GBCP1", "XXXXX");
        try {
            LiveCameraProfile.decode(encoded);
            throw new AssertionError("Expected IllegalArgumentException for bad header");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("header"));
        }
    }

    @Test
    public void decodeRejectsMissingAndExtraFields() {
        LiveCameraProfile p = profile("a", "b");
        String encoded = p.encode();
        String[] parts = encoded.split("\\|", -1);
        // Missing field: drop one part and rebuild without the last one.
        StringBuilder missing = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length - 1; i++) {
            missing.append('|').append(parts[i]);
        }
        try {
            LiveCameraProfile.decode(missing.toString());
            throw new AssertionError("Expected IllegalArgumentException for missing field");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("parts"));
        }
        // Extra field: append one more.
        try {
            LiveCameraProfile.decode(encoded + "|9");
            throw new AssertionError("Expected IllegalArgumentException for extra field");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("parts"));
        }
    }

    @Test
    public void decodeRejectsNonNumericAndBadBooleans() {
        LiveCameraProfile p = profile("a", "b");
        String[] parts = p.encode().split("\\|", -1);
        parts[2] = "not-a-number"; // exposureMicroseconds
        try {
            LiveCameraProfile.decode(String.join("|", parts));
            throw new AssertionError("Expected IllegalArgumentException for non-numeric int");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("exposureMicroseconds"));
        }

        parts = p.encode().split("\\|", -1);
        parts[6] = "yes"; // edgeExclusive
        try {
            LiveCameraProfile.decode(String.join("|", parts));
            throw new AssertionError("Expected IllegalArgumentException for bad boolean");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("edgeExclusive"));
        }
    }

    /**
     * Design decision: decode() is strict — out-of-bounds values are rejected
     * with IllegalArgumentException, never silently constrained. This keeps
     * the encode/decode round trip exact and surfaces corrupted profiles.
     */
    @Test
    public void decodeRejectsOutOfRangeValues() {
        assertDecodeRejectsOutOfRange("exposureMicroseconds", 2, 255);
        assertDecodeRejectsOutOfRange("exposureMicroseconds", 2, 1048561);
        assertDecodeRejectsOutOfRange("gainIndex", 3, 21);
        assertDecodeRejectsOutOfRange("voltageOutMillivolts", 4, -1024);
        assertDecodeRejectsOutOfRange("voltageOutMillivolts", 4, 993);
        assertDecodeRejectsOutOfRange("voltageOutMillivolts", 4, 200); // not a multiple of 32
        assertDecodeRejectsOutOfRange("edgeOperation", 5, 4);
        assertDecodeRejectsOutOfRange("edgeRatioIndex", 7, 8);
        assertDecodeRejectsOutOfRange("voltageReferenceIndex", 8, 8);
        assertDecodeRejectsOutOfRange("zeroPointIndex", 9, 3);
        assertDecodeRejectsOutOfRange("contrastLevel", 11, 0);
        assertDecodeRejectsOutOfRange("contrastLevel", 11, 17);
        assertDecodeRejectsOutOfRange("ditherPattern", 12, 10);
        assertDecodeRejectsOutOfRange("effectModeOrdinal", 15, 4);
        assertDecodeRejectsOutOfRange("effectStrength", 16, 101);
        assertDecodeRejectsOutOfRange("effectStrength", 16, -1);
    }

    private static void assertDecodeRejectsOutOfRange(String field, int partIndex, int badValue) {
        LiveCameraProfile p = profile("a", "b");
        String[] parts = p.encode().split("\\|", -1);
        parts[partIndex] = String.valueOf(badValue);
        try {
            LiveCameraProfile.decode(String.join("|", parts));
            throw new AssertionError("Expected IllegalArgumentException for " + field
                    + "=" + badValue);
        } catch (IllegalArgumentException expected) {
            assertTrue("Message should name " + field + ": " + expected.getMessage(),
                    expected.getMessage().contains(field));
        }
    }

    @Test
    public void decodeRejectsInvalidEscapeSequences() {
        LiveCameraProfile p = profile("a", "b");
        String[] parts = p.encode().split("\\|", -1);
        parts[1] = "bad\\q";
        try {
            LiveCameraProfile.decode(String.join("|", parts));
            throw new AssertionError("Expected IllegalArgumentException for invalid escape");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("escape"));
        }
    }

    @Test
    public void constructorRejectsNullTextsAndOutOfRangeValues() {
        try {
            profile(null, "b");
            throw new AssertionError("Expected IllegalArgumentException for null name");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("name"));
        }
        try {
            profile("a", null);
            throw new AssertionError("Expected IllegalArgumentException for null paletteId");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("paletteId"));
        }
        try {
            new LiveCameraProfile("a", 100, 0, 0, 0, false, 0, 0, 0, false, 1, 0, false,
                    "b", 0, 0, false, false);
            throw new AssertionError("Expected IllegalArgumentException for low exposure");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("exposureMicroseconds"));
        }
    }

    @Test
    public void equalsHashCodeAndToString() {
        LiveCameraProfile a = profile("same", "p1");
        LiveCameraProfile b = profile("same", "p1");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(a.toString(), b.toString());

        LiveCameraProfile differentName = profile("other", "p1");
        assertNotEquals(a, differentName);
        LiveCameraProfile differentPalette = profile("same", "p2");
        assertNotEquals(a, differentPalette);
        LiveCameraProfile differentExposure = new LiveCameraProfile("same",
                513, 2, 320, 1, false, 3, 5, 2, true, 12, 4, false,
                "p1", 2, 60, true, true);
        assertNotEquals(a, differentExposure);
        assertNotEquals(a, null);
        assertNotEquals(a, new Object());

        String text = a.toString();
        assertTrue(text.contains("name='same'"));
        assertTrue(text.contains("exposureMicroseconds=512"));
        assertTrue(text.contains("paletteId='p1'"));
    }
}
