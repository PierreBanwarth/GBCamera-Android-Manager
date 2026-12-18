package com.mraulio.gbcameramanager.presetlab;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * JVM tests of the candidate scoring: score coherence (a balanced 4-tone
 * image must beat a crushed one), clipping and out-of-bounds penalties, edge
 * invariance of the simulator, and the runtime bound of one photo's full
 * sweep.
 */
public class CandidateScorerTest {

    private static final PresetCandidate CANDIDATE = new PresetCandidate(1, 8, true, 0);

    private static byte[] uniformGrid(int value) {
        byte[] luma = new byte[LumaGrid.WIDTH * LumaGrid.HEIGHT];
        java.util.Arrays.fill(luma, (byte) value);
        return luma;
    }

    /** Four 64x56 quadrants of distinct luma, aligned with the 8x8 tile grid. */
    private static byte[] quadrantGrid(int topLeft, int topRight, int bottomLeft, int bottomRight) {
        byte[] luma = new byte[LumaGrid.WIDTH * LumaGrid.HEIGHT];
        for (int y = 0; y < LumaGrid.HEIGHT; y++) {
            for (int x = 0; x < LumaGrid.WIDTH; x++) {
                int value;
                if (y < LumaGrid.HEIGHT / 2) {
                    value = x < LumaGrid.WIDTH / 2 ? topLeft : topRight;
                } else {
                    value = x < LumaGrid.WIDTH / 2 ? bottomLeft : bottomRight;
                }
                luma[y * LumaGrid.WIDTH + x] = (byte) value;
            }
        }
        return luma;
    }

    /**
     * Four interleaved luma values in 4x4 blocks: every 8x8 tile carries the
     * four tones (no clipping) and the sweep finds a high-entropy exposure.
     */
    private static byte[] interleavedFourToneGrid(int base, int step) {
        byte[] luma = new byte[LumaGrid.WIDTH * LumaGrid.HEIGHT];
        for (int y = 0; y < LumaGrid.HEIGHT; y++) {
            for (int x = 0; x < LumaGrid.WIDTH; x++) {
                int value = ((x >> 2) + 2 * (y >> 2)) & 3;
                luma[y * LumaGrid.WIDTH + x] = (byte) (base + value * step);
            }
        }
        return luma;
    }

    /** Deterministic noisy gradient, closer to a real photo than flat areas. */
    private static byte[] syntheticPhoto() {
        byte[] luma = new byte[LumaGrid.WIDTH * LumaGrid.HEIGHT];
        long seed = 12345;
        for (int y = 0; y < LumaGrid.HEIGHT; y++) {
            for (int x = 0; x < LumaGrid.WIDTH; x++) {
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                int noise = (int) ((seed >>> 33) & 0x1F) - 16;
                int gradient = (x * 160 + y * 160) / Math.max(LumaGrid.WIDTH, LumaGrid.HEIGHT);
                int value = Math.max(0, Math.min(255, 48 + gradient + noise));
                luma[y * LumaGrid.WIDTH + x] = (byte) value;
            }
        }
        return luma;
    }

    @Test
    public void balancedImageScoresAboveCrushedImage() {
        CandidateScorer scorer = new CandidateScorer();
        // 100/150/200/250 interleaved: a balanced 4-tone subject, no flat tile
        CandidateScorer.SweepResult balanced =
                scorer.sweep(interleavedFourToneGrid(100, 50), CANDIDATE);
        // uniform 8: a crushed image; dithering can still spread it over two
        // tones, but never over a balanced histogram
        CandidateScorer.SweepResult crushed = scorer.sweep(uniformGrid(8), CANDIDATE);
        assertTrue("balanced entropy " + balanced.bestEntropy, balanced.bestEntropy > 0.7);
        assertTrue("balanced " + balanced.bestScore + " must beat crushed " + crushed.bestScore,
                balanced.bestScore > crushed.bestScore);
        assertTrue("balanced entropy " + balanced.bestEntropy + " must beat crushed entropy "
                        + crushed.bestEntropy,
                balanced.bestEntropy > crushed.bestEntropy);
        assertEquals(0, balanced.bestClippedHighTiles + balanced.bestClippedLowTiles);
        assertTrue(ExposureSweep.withinRegisterBounds(balanced.bestExposureUs));
    }

    @Test
    public void penaltiesOrdering() {
        // same entropy: clipping costs, and an out-of-bounds exposure costs more
        double clean = CandidateScorer.penalizedScore(0.9, 0, 0, 224, 1.0f);
        double clipped = CandidateScorer.penalizedScore(0.9, 60, 0, 224, 1.0f);
        double outOfBounds = CandidateScorer.penalizedScore(0.9, 0, 0, 224, 64.0f);
        assertEquals(0.9, clean, 1e-9);
        assertTrue(clipped < clean);
        assertEquals(CandidateScorer.OUT_OF_BOUNDS_PENALTY, clean - outOfBounds, 1e-9);
        assertTrue(outOfBounds < clipped);
        assertTrue(CandidateScorer.penalizedScore(0.9, 0, 0, 224, 64.0f)
                < CandidateScorer.penalizedScore(0.3, 0, 0, 224, 1.0f));
    }

    @Test
    public void halfWhiteHalfBlackImageClipsBothWaysAtFactorOne() {
        CandidateScorer scorer = new CandidateScorer();
        List<CandidateScorer.SweepPoint> points =
                scorer.sweepAll(quadrantGrid(255, 255, 0, 0), CANDIDATE);
        CandidateScorer.SweepPoint factorOne = null;
        for (CandidateScorer.SweepPoint point : points) {
            if (point.factor == 1.0f) factorOne = point;
        }
        assertEquals("ladder must contain factor 1.0", 1.0f, factorOne == null ? -1f : factorOne.factor, 0f);
        assertEquals(112, factorOne.clippedHighTiles);
        assertEquals(112, factorOne.clippedLowTiles);
        assertTrue("clipping must be penalized", factorOne.score < factorOne.entropy);
    }

    /**
     * The simulator cannot observe the edge operation (GbCameraFrameEncoder
     * reads only the gain bits of register 0), which justifies the harness's
     * tone-level dedup and the edge tie-break ranking.
     */
    @Test
    public void edgeOperationIsInvisibleToTheSimulator() {
        CandidateScorer scorer = new CandidateScorer();
        byte[] luma = syntheticPhoto();
        byte[] reference = null;
        for (int edge : PresetCandidate.ALL_EDGE_OPERATIONS) {
            PresetCandidate candidate = CANDIDATE.withEdgeOperation(edge);
            byte[] frame = scorer.encodeFrame(luma, candidate, 1.0f);
            if (reference == null) {
                reference = frame;
            } else {
                assertArrayEquals("edge " + edge + " must not change the frame", reference, frame);
            }
        }
    }

    @Test
    public void darkPhotoIdealExposureIsFlaggedUnrealizable() {
        // luma 4 everywhere: reaching any dither threshold needs an exposure
        // beyond the register maximum, so the ideal point is out of bounds.
        // Custom two-step ladder so the test does not depend on where the
        // full ladder's half-stop steps land inside the narrow tone band.
        CandidateScorer scorer = new CandidateScorer(new float[] {1.0f, 40.0f});
        CandidateScorer.SweepResult result = scorer.sweep(uniformGrid(4), CANDIDATE);
        assertFalse(result.idealExposureWithinBounds);
        assertEquals(40.0f, result.idealFactor, 1e-6f);
        assertTrue(ExposureSweep.equivalentExposureUs(result.idealFactor)
                > ExposureSweep.MAX_PHYSICAL_EXPOSURE_US);
        // the penalized winner still lands inside the physical bounds
        assertEquals(1.0f, result.bestFactor, 1e-6f);
        assertTrue(ExposureSweep.withinRegisterBounds(result.bestExposureUs));
    }

    @Test
    public void fullToneGridSweepOfOnePhotoStaysInteractive() {
        // One photo's full sweep: 320 tone combinations x the exposure ladder.
        // Printed for the report; bounded to catch an order-of-magnitude slowdown.
        CandidateScorer scorer = new CandidateScorer();
        byte[] luma = syntheticPhoto();
        List<PresetCandidate> representatives = PresetLab.toneRepresentatives();
        long started = System.currentTimeMillis();
        for (PresetCandidate representative : representatives) {
            scorer.sweep(luma, representative);
        }
        long elapsed = System.currentTimeMillis() - started;
        System.out.println("PresetLab: full tone grid sweep of one photo: "
                + representatives.size() + " combinations in " + elapsed + " ms");
        assertTrue("one photo sweep took " + elapsed + " ms", elapsed < 15_000);
    }
}
