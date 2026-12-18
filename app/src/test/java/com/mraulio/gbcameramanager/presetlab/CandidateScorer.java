package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands.LiveCameraSettings;
import com.mraulio.gbcameramanager.gbxcart.GbCameraFrameEncoder;
import com.mraulio.gbcameramanager.gbxcart.LiveExposureAnalysis;

import java.util.ArrayList;
import java.util.List;

/**
 * Scores one preset candidate over the exposure sweep for one photo.
 *
 * <p>For each sweep factor the luma grid is scaled (the digital stand-in for
 * the optical exposure, the same mapping {@code GbCameraFrameEncoder} applies
 * through the exposure/gain registers), quantized by the real
 * {@link GbCameraFrameEncoder#encode} with the candidate's real
 * {@link LiveCameraSettings} registers, and analyzed with the real
 * {@link LiveExposureAnalysis} (the encoder emits the Game Boy convention,
 * tone 0 = white, so the bright tone index is 0).
 *
 * <p>Score of one (candidate, factor) point:
 * <ul>
 * <li>tone entropy of the 4-tone histogram, normalized 0..1 — the same
 * Shannon semantics as {@code LiveAutoExposure.toneEntropy}, invariant under
 * tone renaming, so the sweep finds the exposure a live auto exposure would
 * settle on (maximum entropy);</li>
 * <li>minus a clipping penalty proportional to the fraction of clipped tiles
 * ({@link LiveExposureAnalysis#TILE_BRIGHT_CLIPPED_MIN} /
 * {@link LiveExposureAnalysis#TILE_DARK_CLIPPED_MAX} thresholds);</li>
 * <li>minus a flat penalty when the factor's equivalent exposure falls outside
 * the physical register bounds
 * ({@link ExposureSweep#MIN_PHYSICAL_EXPOSURE_US}..
 * {@link ExposureSweep#MAX_PHYSICAL_EXPOSURE_US}): the ideal exposure is then
 * not realizable on the hardware, so a realizable candidate wins instead and
 * the result is flagged.</li>
 * </ul>
 *
 * <p>The edge operation is NOT observable by the simulator
 * ({@code GbCameraFrameEncoder} only reads the gain bits of register 0), so
 * candidates that differ only by edge operation produce identical frames and
 * identical scores; the harness sweeps all four edges and breaks ties with
 * {@link PresetCandidate#edgePreference(int)}.
 */
public final class CandidateScorer {

    /** Clip penalty weight per clipped-tile fraction (entropy is 0..1). */
    public static final double CLIPPING_PENALTY_PER_FRACTION = 0.5;
    /** Flat penalty applied when the factor's equivalent exposure leaves the physical register bounds. */
    public static final double OUT_OF_BOUNDS_PENALTY = 1.5;
    /** Encoder output tone that means "bright" (Game Boy convention: 0 = white). */
    public static final int BRIGHT_TONE_INDEX = 0;

    private final float[] factors;

    public CandidateScorer() {
        this(ExposureSweep.ladderFactors());
    }

    /** @param factors ascending multiplicative exposure factors to sweep */
    public CandidateScorer(float[] factors) {
        this.factors = factors.clone();
    }

    /** Ladder in use (defensive copy). */
    public float[] factors() {
        return factors.clone();
    }

    /** Result of sweeping one candidate over the exposure ladder for one photo. */
    public static final class SweepResult {
        /** Best reachable-or-not factor by final (penalized) score. */
        public final float bestFactor;
        /** Equivalent exposure of {@link #bestFactor} in microseconds. */
        public final int bestExposureUs;
        /** Final penalized score at {@link #bestFactor}. */
        public final double bestScore;
        /** Tone entropy at {@link #bestFactor}, 0..1. */
        public final double bestEntropy;
        /** Bright-clipped tiles at {@link #bestFactor} (tile sum >= 176, FrameAnalysis semantics). */
        public final int bestClippedHighTiles;
        /** Dark-clipped tiles at {@link #bestFactor} (tile sum <= 16). */
        public final int bestClippedLowTiles;
        /** Best factor by raw (unpenalized) score, the ideal calibration point; ties resolve to the earliest (darkest) ladder step. */
        public final float idealFactor;
        /** Equivalent exposure of {@link #idealFactor} in microseconds. */
        public final int idealExposureUs;
        /** False when the ideal exposure leaves the physical register bounds: the preset is not realizable as calibrated. */
        public final boolean idealExposureWithinBounds;

        SweepResult(float bestFactor, int bestExposureUs, double bestScore, double bestEntropy,
                    int bestClippedHighTiles, int bestClippedLowTiles,
                    float idealFactor, int idealExposureUs, boolean idealExposureWithinBounds) {
            this.bestFactor = bestFactor;
            this.bestExposureUs = bestExposureUs;
            this.bestScore = bestScore;
            this.bestEntropy = bestEntropy;
            this.bestClippedHighTiles = bestClippedHighTiles;
            this.bestClippedLowTiles = bestClippedLowTiles;
            this.idealFactor = idealFactor;
            this.idealExposureUs = idealExposureUs;
            this.idealExposureWithinBounds = idealExposureWithinBounds;
        }
    }

    /** One scored ladder point (for CSV reporting). */
    static final class SweepPoint {
        final float factor;
        /** Final score: entropy minus clipping and out-of-bounds penalties. */
        final double score;
        /** Score before the out-of-bounds penalty: the ideal calibration quality. */
        final double rawScore;
        final double entropy;
        final int clippedHighTiles;
        final int clippedLowTiles;

        SweepPoint(float factor, double score, double rawScore, double entropy,
                   int clippedHighTiles, int clippedLowTiles) {
            this.factor = factor;
            this.score = score;
            this.rawScore = rawScore;
            this.entropy = entropy;
            this.clippedHighTiles = clippedHighTiles;
            this.clippedLowTiles = clippedLowTiles;
        }
    }

    /**
     * Sweeps one candidate over the exposure ladder.
     *
     * @param luma      128x112 luma grid of the photo (GbCameraFrameEncoder input)
     * @param candidate preset candidate; only its tone dimensions matter (see class doc)
     */
    public SweepResult sweep(byte[] luma, PresetCandidate candidate) {
        SweepPoint best = null;   // best final (penalized) score
        SweepPoint ideal = null;  // best raw score, the ideal calibration point
        for (float factor : factors) {
            SweepPoint point = scorePoint(luma, candidate, factor);
            if (best == null || point.score > best.score) best = point;
            if (ideal == null || point.rawScore > ideal.rawScore) ideal = point;
        }
        int bestExposureUs = ExposureSweep.equivalentExposureUs(best.factor);
        int idealExposureUs = ExposureSweep.equivalentExposureUs(ideal.factor);
        return new SweepResult(best.factor, bestExposureUs, best.score, best.entropy,
                best.clippedHighTiles, best.clippedLowTiles, ideal.factor, idealExposureUs,
                ExposureSweep.withinRegisterBounds(idealExposureUs));
    }

    /** Scores every ladder point (used for CSV reporting and tests). */
    List<SweepPoint> sweepAll(byte[] luma, PresetCandidate candidate) {
        List<SweepPoint> points = new ArrayList<>(factors.length);
        for (float factor : factors) {
            points.add(scorePoint(luma, candidate, factor));
        }
        return points;
    }

    private SweepPoint scorePoint(byte[] luma, PresetCandidate candidate, float factor) {
        byte[] frame = encodeFrame(luma, candidate, factor);
        LiveExposureAnalysis.Result analysis = LiveExposureAnalysis.analyze(frame, BRIGHT_TONE_INDEX);
        double entropy = toneEntropy(analysis.toneHistogram);
        double clipFraction = analysis.totalTiles > 0
                ? (analysis.clippedHighTiles + analysis.clippedLowTiles) / (double) analysis.totalTiles : 0.0;
        double rawScore = entropy - CLIPPING_PENALTY_PER_FRACTION * clipFraction;
        double score = penalizedScore(entropy, analysis.clippedHighTiles,
                analysis.clippedLowTiles, analysis.totalTiles, factor);
        return new SweepPoint(factor, score, rawScore, entropy,
                analysis.clippedHighTiles, analysis.clippedLowTiles);
    }

    /**
     * Quantizes the photo at the given candidate and sweep factor, through
     * the real register path: the settings are built at
     * {@link ExposureSweep#FACTOR_ONE_EXPOSURE_US} (digital factor 1.0 at the
     * calibration gain) and the sweep factor is applied to the luma. The
     * encoder is called with the simulator's sensor sensitivity ratio (the
     * same unknown-phone-exposure digital mapping PhoneCameraSimulator falls
     * back to), so a factor of 1.0 really maps to
     * {@link ExposureSweep#FACTOR_ONE_EXPOSURE_US}.
     */
    public byte[] encodeFrame(byte[] luma, PresetCandidate candidate, float factor) {
        LiveCameraSettings settings = candidate.toLiveCameraSettings(ExposureSweep.FACTOR_ONE_EXPOSURE_US);
        byte[] parameterRegisters = settings.toParameterRegisters();
        byte[] ditherRegisters = settings.createDitherPatternRegisters();
        return GbCameraFrameEncoder.encode(scaledLuma(luma, factor), parameterRegisters,
                ditherRegisters, 0, GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO);
    }

    /**
     * Final penalized score: entropy minus the clipping penalty, minus the
     * out-of-bounds penalty when the equivalent exposure is not realizable.
     */
    static double penalizedScore(double entropy, int clippedHighTiles, int clippedLowTiles,
                                 int totalTiles, float factor) {
        double clipFraction = totalTiles > 0
                ? (clippedHighTiles + clippedLowTiles) / (double) totalTiles : 0.0;
        double score = entropy - CLIPPING_PENALTY_PER_FRACTION * clipFraction;
        if (!ExposureSweep.factorReachable(factor)) {
            score -= OUT_OF_BOUNDS_PENALTY;
        }
        return score;
    }

    /**
     * Scales the luma grid by the sweep factor, mirroring the encoder's own
     * brightness multiply and 255 clamp (GbCameraFrameEncoder.encode).
     */
    static byte[] scaledLuma(byte[] luma, float factor) {
        byte[] output = new byte[luma.length];
        for (int i = 0; i < luma.length; i++) {
            float value = (luma[i] & 0xFF) * factor;
            if (value > 255f) value = 255f;
            output[i] = (byte) value;
        }
        return output;
    }

    /**
     * Normalized Shannon entropy of a 4-tone histogram, 0 = one tone,
     * 1 = a quarter of each. Same semantics as
     * {@code LiveAutoExposure.toneEntropy} (package-private there, restated
     * here with its normalization).
     */
    static double toneEntropy(int[] histogram) {
        double entropy = 0;
        int total = 0;
        for (int count : histogram) total += count;
        if (total == 0) return 0;
        for (int count : histogram) {
            if (count == 0) continue;
            double probability = (double) count / total;
            entropy -= probability * (Math.log(probability) / Math.log(2));
        }
        return entropy / 2;
    }
}
