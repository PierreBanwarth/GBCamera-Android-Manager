package com.mraulio.gbcameramanager.ui.usbserial;

/**
 * Immutable, pure-JVM value object describing a reusable live-camera "photo
 * profile" (sensor settings + palette + temporal effect + capture flags).
 *
 * The sensor field names, semantics and bounds mirror
 * {@code GBxCartCommands.LiveCameraSettings} (copied definitions, no code
 * dependency on that Android-facing class). Bounds are validated eagerly in
 * the constructor so that any encoded profile decodes back exactly.
 *
 * Serialization is flat and JSON-free: a versioned header followed by
 * pipe-separated fields. The two free-text fields (name, paletteId) are
 * escaped so they may safely contain the delimiter.
 */
public final class LiveCameraProfile {

    // Sensor bounds, copied from GBxCartCommands (verified in source).
    public static final int MIN_EXPOSURE_MICROSECONDS = 256;
    public static final int MAX_EXPOSURE_MICROSECONDS = 1048560;
    public static final int MAX_GAIN_INDEX = 20;
    public static final int MIN_VOLTAGE_OUT_MILLIVOLTS = -992;
    public static final int MAX_VOLTAGE_OUT_MILLIVOLTS = 992;
    public static final int VOLTAGE_OUT_STEP_MILLIVOLTS = 32;
    public static final int MAX_EDGE_OPERATION_INDEX = 3;
    public static final int MAX_EDGE_RATIO_INDEX = 7;
    public static final int MAX_VOLTAGE_REFERENCE_INDEX = 7;
    public static final int MAX_ZERO_POINT_INDEX = 2;
    public static final int MIN_CONTRAST_LEVEL = 1;
    public static final int MAX_CONTRAST_LEVEL = 16;
    public static final int MAX_DITHER_PATTERN_INDEX = 9;

    // Temporal effect bounds, copied from LiveEffect (Mode NONE..LUMA, 0..100).
    public static final int MAX_EFFECT_MODE_ORDINAL = 3;
    public static final int MAX_EFFECT_STRENGTH = 100;

    /** Encode/decode format tag, protects against parsing foreign formats. */
    private static final String FORMAT_HEADER = "GBCP1";
    private static final char FIELD_SEPARATOR = '|';
    private static final char ESCAPE_CHAR = '\\';
    private static final String ESCAPED_SEPARATOR = "\\p";
    private static final String ESCAPED_ESCAPE = "\\\\";
    /** Total parts once split: header + 18 fields. */
    private static final int PART_COUNT = 19;

    public final String name;
    public final int exposureMicroseconds;
    public final int gainIndex;
    public final int voltageOutMillivolts;
    public final int edgeOperation;
    public final boolean edgeExclusive;
    public final int edgeRatioIndex;
    public final int voltageReferenceIndex;
    public final int zeroPointIndex;
    public final boolean invertOutput;
    public final int contrastLevel;
    public final int ditherPattern;
    public final boolean ditherHighLight;
    public final String paletteId;
    public final int effectModeOrdinal;
    public final int effectStrength;
    public final boolean autoEnabled;
    public final boolean snap;

    public LiveCameraProfile(String name,
                            int exposureMicroseconds,
                            int gainIndex,
                            int voltageOutMillivolts,
                            int edgeOperation,
                            boolean edgeExclusive,
                            int edgeRatioIndex,
                            int voltageReferenceIndex,
                            int zeroPointIndex,
                            boolean invertOutput,
                            int contrastLevel,
                            int ditherPattern,
                            boolean ditherHighLight,
                            String paletteId,
                            int effectModeOrdinal,
                            int effectStrength,
                            boolean autoEnabled,
                            boolean snap) {
        if (name == null) {
            throw new IllegalArgumentException("Profile name must not be null");
        }
        if (paletteId == null) {
            throw new IllegalArgumentException("Profile paletteId must not be null");
        }
        this.name = name;
        this.exposureMicroseconds = requireRange("exposureMicroseconds",
                exposureMicroseconds, MIN_EXPOSURE_MICROSECONDS, MAX_EXPOSURE_MICROSECONDS);
        this.gainIndex = requireRange("gainIndex", gainIndex, 0, MAX_GAIN_INDEX);
        this.voltageOutMillivolts = requireRange("voltageOutMillivolts",
                voltageOutMillivolts, MIN_VOLTAGE_OUT_MILLIVOLTS, MAX_VOLTAGE_OUT_MILLIVOLTS);
        if (voltageOutMillivolts % VOLTAGE_OUT_STEP_MILLIVOLTS != 0) {
            throw new IllegalArgumentException("voltageOutMillivolts must be a multiple of "
                    + VOLTAGE_OUT_STEP_MILLIVOLTS + ": " + voltageOutMillivolts);
        }
        this.edgeOperation = requireRange("edgeOperation", edgeOperation, 0, MAX_EDGE_OPERATION_INDEX);
        this.edgeExclusive = edgeExclusive;
        this.edgeRatioIndex = requireRange("edgeRatioIndex", edgeRatioIndex, 0, MAX_EDGE_RATIO_INDEX);
        this.voltageReferenceIndex = requireRange("voltageReferenceIndex",
                voltageReferenceIndex, 0, MAX_VOLTAGE_REFERENCE_INDEX);
        this.zeroPointIndex = requireRange("zeroPointIndex", zeroPointIndex, 0, MAX_ZERO_POINT_INDEX);
        this.invertOutput = invertOutput;
        this.contrastLevel = requireRange("contrastLevel", contrastLevel,
                MIN_CONTRAST_LEVEL, MAX_CONTRAST_LEVEL);
        this.ditherPattern = requireRange("ditherPattern", ditherPattern, 0, MAX_DITHER_PATTERN_INDEX);
        this.ditherHighLight = ditherHighLight;
        this.paletteId = paletteId;
        this.effectModeOrdinal = requireRange("effectModeOrdinal",
                effectModeOrdinal, 0, MAX_EFFECT_MODE_ORDINAL);
        this.effectStrength = requireRange("effectStrength", effectStrength, 0, MAX_EFFECT_STRENGTH);
        this.autoEnabled = autoEnabled;
        this.snap = snap;
    }

    /**
     * Defaults coherent with LiveCameraSettings.defaultSettings():
     * 65.5 ms exposure, calibration gain (index 4), 192 mV, no edge operation,
     * edge exclusive, edge ratio 0, voltage reference 3, zero point 1,
     * no inversion, contrast 8, dither pattern 1, dither high light.
     * The effect starts disabled (Mode NONE, strength 0) and automatic
     * adjustment is on, matching the live-view start behaviour.
     */
    public static LiveCameraProfile defaultProfile(String name, String paletteId) {
        return new LiveCameraProfile(name,
                0x10000, 4, 192, 0, true, 0, 3, 1, false, 8, 1, true,
                paletteId, 0, 0, true, false);
    }

    /**
     * Flat serialization: {@code GBCP1|name|exposure|gain|voltage|edge|
     * edgeExclusive|edgeRatio|voltageRef|zeroPoint|invert|contrast|dither|
     * ditherHighLight|paletteId|effectMode|effectStrength|auto|snap}.
     * Booleans are encoded as 0/1. Text fields escape the separator and the
     * escape character, so the round trip through decode() is exact.
     */
    public String encode() {
        return FORMAT_HEADER
                + FIELD_SEPARATOR + escapeText(name)
                + FIELD_SEPARATOR + exposureMicroseconds
                + FIELD_SEPARATOR + gainIndex
                + FIELD_SEPARATOR + voltageOutMillivolts
                + FIELD_SEPARATOR + edgeOperation
                + FIELD_SEPARATOR + (edgeExclusive ? 1 : 0)
                + FIELD_SEPARATOR + edgeRatioIndex
                + FIELD_SEPARATOR + voltageReferenceIndex
                + FIELD_SEPARATOR + zeroPointIndex
                + FIELD_SEPARATOR + (invertOutput ? 1 : 0)
                + FIELD_SEPARATOR + contrastLevel
                + FIELD_SEPARATOR + ditherPattern
                + FIELD_SEPARATOR + (ditherHighLight ? 1 : 0)
                + FIELD_SEPARATOR + escapeText(paletteId)
                + FIELD_SEPARATOR + effectModeOrdinal
                + FIELD_SEPARATOR + effectStrength
                + FIELD_SEPARATOR + (autoEnabled ? 1 : 0)
                + FIELD_SEPARATOR + (snap ? 1 : 0);
    }

    /**
     * Inverse of {@link #encode()}. Throws a descriptive
     * {@link IllegalArgumentException} on: null or empty input, unknown format
     * header, wrong field count, non-numeric integers, non-0/1 booleans,
     * dangling escape sequences, and any value outside its bounds (decode is
     * strict: out-of-range values are rejected, never silently constrained).
     */
    public static LiveCameraProfile decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            throw new IllegalArgumentException("Encoded profile is null or empty");
        }
        String[] parts = encoded.split("\\" + FIELD_SEPARATOR, -1);
        if (parts.length != PART_COUNT) {
            throw new IllegalArgumentException("Encoded profile must have " + PART_COUNT
                    + " parts but has " + parts.length + ": " + encoded);
        }
        if (!FORMAT_HEADER.equals(parts[0])) {
            throw new IllegalArgumentException("Unknown profile format header: " + parts[0]);
        }
        return new LiveCameraProfile(
                unescapeText(parts[1], "name"),
                parseInt(parts[2], "exposureMicroseconds"),
                parseInt(parts[3], "gainIndex"),
                parseInt(parts[4], "voltageOutMillivolts"),
                parseInt(parts[5], "edgeOperation"),
                parseBoolean(parts[6], "edgeExclusive"),
                parseInt(parts[7], "edgeRatioIndex"),
                parseInt(parts[8], "voltageReferenceIndex"),
                parseInt(parts[9], "zeroPointIndex"),
                parseBoolean(parts[10], "invertOutput"),
                parseInt(parts[11], "contrastLevel"),
                parseInt(parts[12], "ditherPattern"),
                parseBoolean(parts[13], "ditherHighLight"),
                unescapeText(parts[14], "paletteId"),
                parseInt(parts[15], "effectModeOrdinal"),
                parseInt(parts[16], "effectStrength"),
                parseBoolean(parts[17], "autoEnabled"),
                parseBoolean(parts[18], "snap"));
    }

    private static int requireRange(String field, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(field + " out of range [" + min + ", " + max
                    + "]: " + value);
        }
        return value;
    }

    private static String escapeText(String raw) {
        return raw.replace(String.valueOf(ESCAPE_CHAR), ESCAPED_ESCAPE)
                .replace(String.valueOf(FIELD_SEPARATOR), ESCAPED_SEPARATOR);
    }

    private static String unescapeText(String escaped, String field) {
        StringBuilder out = new StringBuilder(escaped.length());
        for (int i = 0; i < escaped.length(); i++) {
            char c = escaped.charAt(i);
            if (c == ESCAPE_CHAR) {
                if (i + 1 >= escaped.length()) {
                    throw new IllegalArgumentException("Dangling escape in " + field);
                }
                char next = escaped.charAt(++i);
                if (next == ESCAPE_CHAR) {
                    out.append(ESCAPE_CHAR);
                } else if (next == 'p') {
                    out.append(FIELD_SEPARATOR);
                } else {
                    throw new IllegalArgumentException("Invalid escape sequence '\\" + next
                            + "' in " + field);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static int parseInt(String raw, String field) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Field " + field + " is not an integer: " + raw, e);
        }
    }

    private static boolean parseBoolean(String raw, String field) {
        if ("1".equals(raw)) {
            return true;
        }
        if ("0".equals(raw)) {
            return false;
        }
        throw new IllegalArgumentException("Field " + field + " is not 0 or 1: " + raw);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LiveCameraProfile)) {
            return false;
        }
        LiveCameraProfile that = (LiveCameraProfile) o;
        return exposureMicroseconds == that.exposureMicroseconds
                && gainIndex == that.gainIndex
                && voltageOutMillivolts == that.voltageOutMillivolts
                && edgeOperation == that.edgeOperation
                && edgeExclusive == that.edgeExclusive
                && edgeRatioIndex == that.edgeRatioIndex
                && voltageReferenceIndex == that.voltageReferenceIndex
                && zeroPointIndex == that.zeroPointIndex
                && invertOutput == that.invertOutput
                && contrastLevel == that.contrastLevel
                && ditherPattern == that.ditherPattern
                && ditherHighLight == that.ditherHighLight
                && effectModeOrdinal == that.effectModeOrdinal
                && effectStrength == that.effectStrength
                && autoEnabled == that.autoEnabled
                && snap == that.snap
                && name.equals(that.name)
                && paletteId.equals(that.paletteId);
    }

    @Override
    public int hashCode() {
        int result = name.hashCode();
        result = 31 * result + exposureMicroseconds;
        result = 31 * result + gainIndex;
        result = 31 * result + voltageOutMillivolts;
        result = 31 * result + edgeOperation;
        result = 31 * result + (edgeExclusive ? 1 : 0);
        result = 31 * result + edgeRatioIndex;
        result = 31 * result + voltageReferenceIndex;
        result = 31 * result + zeroPointIndex;
        result = 31 * result + (invertOutput ? 1 : 0);
        result = 31 * result + contrastLevel;
        result = 31 * result + ditherPattern;
        result = 31 * result + (ditherHighLight ? 1 : 0);
        result = 31 * result + paletteId.hashCode();
        result = 31 * result + effectModeOrdinal;
        result = 31 * result + effectStrength;
        result = 31 * result + (autoEnabled ? 1 : 0);
        result = 31 * result + (snap ? 1 : 0);
        return result;
    }

    @Override
    public String toString() {
        return "LiveCameraProfile{name='" + name + "', paletteId='" + paletteId
                + "', exposureMicroseconds=" + exposureMicroseconds
                + ", gainIndex=" + gainIndex
                + ", voltageOutMillivolts=" + voltageOutMillivolts
                + ", edgeOperation=" + edgeOperation
                + ", edgeExclusive=" + edgeExclusive
                + ", edgeRatioIndex=" + edgeRatioIndex
                + ", voltageReferenceIndex=" + voltageReferenceIndex
                + ", zeroPointIndex=" + zeroPointIndex
                + ", invertOutput=" + invertOutput
                + ", contrastLevel=" + contrastLevel
                + ", ditherPattern=" + ditherPattern
                + ", ditherHighLight=" + ditherHighLight
                + ", effectModeOrdinal=" + effectModeOrdinal
                + ", effectStrength=" + effectStrength
                + ", autoEnabled=" + autoEnabled
                + ", snap=" + snap
                + '}';
    }
}
