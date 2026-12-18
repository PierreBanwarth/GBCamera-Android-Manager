package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands.LiveCameraSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * One candidate preset of the sweep grid: dither pattern x contrast level x
 * dither high/low-light table x edge operation. The exposure dimension is
 * handled separately by {@link CandidateScorer}.
 *
 * <p>Registers are always built through the real
 * {@link LiveCameraSettings}: {@link #toLiveCameraSettings(int)} returns a
 * settings object at the requested exposure, and the harness quantizes with
 * {@code toParameterRegisters()} / {@code createDitherPatternRegisters()}.
 * The non-swept fields keep the defaults of
 * {@code LiveCameraSettings.defaultSettings()} (calibration gain index 4,
 * voltage 192 mV, edge ratio 0, voltage reference 3, zero point 1, no
 * inversion), except the edge operation which is swept.
 */
public final class PresetCandidate {

    /** All valid dither pattern indices (GBxCartCommands.MAX_DITHER_PATTERN_INDEX). */
    public static final int[] ALL_DITHER_PATTERNS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
    /** All valid contrast levels (GBxCartCommands.MIN/MAX_CONTRAST_LEVEL). */
    public static final int[] ALL_CONTRAST_LEVELS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    /** Both dither threshold tables: high light and low light. */
    public static final boolean[] DITHER_HIGH_LIGHT_MODES = {true, false};
    /**
     * All edge operations: 0 = 2D, 1 = Horizontal, 2 = Vertical, 3 = None
     * (GBxCartCommands.EDGE_LABELS). Horizontal stays in the sweep for
     * completeness but is known broken on the tested hardware
     * (docs/data/known_issues.json,
     * "edge-modes-horizontal-and-none-return-white-frames"); the simulator
     * scores all edge modes identically because GbCameraFrameEncoder does not
     * model the edge filtering.
     */
    public static final int[] ALL_EDGE_OPERATIONS = {0, 1, 2, 3};

    /** Calibration gain index the exposure correspondence is defined against (gain scale 1.0). */
    public static final int CALIBRATION_GAIN_INDEX = 4;

    public final int ditherPattern;
    public final int contrastLevel;
    public final boolean ditherHighLight;
    public final int edgeOperation;

    public PresetCandidate(int ditherPattern, int contrastLevel, boolean ditherHighLight, int edgeOperation) {
        if (ditherPattern < 0 || ditherPattern > GBxCartCommands.MAX_DITHER_PATTERN_INDEX) {
            throw new IllegalArgumentException("Dither pattern out of range: " + ditherPattern);
        }
        if (contrastLevel < GBxCartCommands.MIN_CONTRAST_LEVEL || contrastLevel > GBxCartCommands.MAX_CONTRAST_LEVEL) {
            throw new IllegalArgumentException("Contrast level out of range: " + contrastLevel);
        }
        if (edgeOperation < 0 || edgeOperation > GBxCartCommands.MAX_EDGE_OPERATION_INDEX) {
            throw new IllegalArgumentException("Edge operation out of range: " + edgeOperation);
        }
        this.ditherPattern = ditherPattern;
        this.contrastLevel = contrastLevel;
        this.ditherHighLight = ditherHighLight;
        this.edgeOperation = edgeOperation;
    }

    /** Settings at the given exposure, all other fields at the default preset values. */
    public LiveCameraSettings toLiveCameraSettings(int exposureMicroseconds) {
        return new LiveCameraSettings(exposureMicroseconds, CALIBRATION_GAIN_INDEX,
                192, edgeOperation, true, 0, 3, 1, false, contrastLevel, ditherPattern, ditherHighLight);
    }

    /** Stable identifier, e.g. {@code d1_c8_hi_e2}. */
    public String id() {
        return "d" + ditherPattern + "_c" + contrastLevel + (ditherHighLight ? "_hi" : "_lo") + "_e" + edgeOperation;
    }

    /** Human-readable summary, e.g. {@code dither Default, contrast 8, high-light, edge 2D}. */
    public String describe() {
        return "dither " + GBxCartCommands.getDitherLabel(ditherPattern)
                + ", contrast " + contrastLevel
                + (ditherHighLight ? ", high-light" : ", low-light")
                + ", edge " + GBxCartCommands.getEdgeLabel(edgeOperation);
    }

    /**
     * Ranking preference between edge modes with identical scores (the
     * simulator cannot separate them): 2D first, then Vertical, then None;
     * Horizontal last because it is broken on the tested hardware.
     */
    public static int edgePreference(int edgeOperation) {
        switch (edgeOperation) {
            case 0: return 0; // 2D
            case 2: return 1; // Vertical
            case 3: return 2; // None
            default: return 3; // Horizontal
        }
    }

    /** True when two candidates share every dimension the simulator can observe. */
    public boolean sameTone(PresetCandidate other) {
        return ditherPattern == other.ditherPattern && contrastLevel == other.contrastLevel
                && ditherHighLight == other.ditherHighLight;
    }

    /** The same tone dimensions with the given edge operation. */
    public PresetCandidate withEdgeOperation(int edge) {
        return new PresetCandidate(ditherPattern, contrastLevel, ditherHighLight, edge);
    }

    /** The full sweep grid: 10 dither x 16 contrast x 2 light modes x 4 edges = 1280 candidates. */
    public static List<PresetCandidate> fullGrid() {
        List<PresetCandidate> candidates = new ArrayList<>();
        for (int dither : ALL_DITHER_PATTERNS) {
            for (int contrast : ALL_CONTRAST_LEVELS) {
                for (boolean highLight : DITHER_HIGH_LIGHT_MODES) {
                    for (int edge : ALL_EDGE_OPERATIONS) {
                        candidates.add(new PresetCandidate(dither, contrast, highLight, edge));
                    }
                }
            }
        }
        return candidates;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PresetCandidate)) return false;
        PresetCandidate that = (PresetCandidate) o;
        return ditherPattern == that.ditherPattern && contrastLevel == that.contrastLevel
                && ditherHighLight == that.ditherHighLight && edgeOperation == that.edgeOperation;
    }

    @Override
    public int hashCode() {
        int result = ditherPattern;
        result = 31 * result + contrastLevel;
        result = 31 * result + (ditherHighLight ? 1 : 0);
        result = 31 * result + edgeOperation;
        return result;
    }

    @Override
    public String toString() {
        return id();
    }
}
