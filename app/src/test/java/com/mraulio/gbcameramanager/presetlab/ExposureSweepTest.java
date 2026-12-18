package com.mraulio.gbcameramanager.presetlab;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands.LiveCameraSettings;
import com.mraulio.gbcameramanager.gbxcart.GbCameraFrameEncoder;

import org.junit.Test;

/**
 * JVM tests of the exposure sweep: the factor ladder must cover and exceed
 * the physical register bounds, and the factor-to-exposure correspondence
 * must match the encoder's own register brightness mapping.
 */
public class ExposureSweepTest {

    @Test
    public void microsecondsPerFactorMatchesTheEncoderMapping() {
        // factor = exposureRegister / (256 * RATIO), register = us / 16
        // -> us = factor * 4096 * RATIO; RATIO = 8 (GbCameraFrameEncoder)
        assertEquals(32768.0, ExposureSweep.MICROSECONDS_PER_FACTOR, 1e-9);
        assertEquals(32768, ExposureSweep.FACTOR_ONE_EXPOSURE_US);
        assertEquals(ExposureSweep.equivalentExposureUs(1.0), ExposureSweep.FACTOR_ONE_EXPOSURE_US);
    }

    @Test
    public void ladderIsAscendingAndCoversBothSidesOfTheRegisterBounds() {
        float[] factors = ExposureSweep.ladderFactors();
        assertTrue("ladder must stay small, was " + factors.length, factors.length >= 16 && factors.length <= 40);
        // starts below the minimum physical exposure, ends above the maximum,
        // so an unreachable ideal exposure is detectable on both sides
        assertTrue(ExposureSweep.equivalentExposureUs(factors[0]) < ExposureSweep.MIN_PHYSICAL_EXPOSURE_US);
        assertTrue(ExposureSweep.equivalentExposureUs(factors[factors.length - 1])
                > ExposureSweep.MAX_PHYSICAL_EXPOSURE_US);
        for (int index = 1; index < factors.length; index++) {
            assertTrue("ladder must be ascending", factors[index] > factors[index - 1]);
            double step = factors[index] / factors[index - 1];
            assertEquals("half-stop steps", Math.pow(2.0, ExposureSweep.LADDER_STEP_LOG2), step, 0.01);
        }
    }

    @Test
    public void registerBoundsAreTheHardwareOnes() {
        assertEquals(256, ExposureSweep.MIN_PHYSICAL_EXPOSURE_US);
        assertEquals(1048560, ExposureSweep.MAX_PHYSICAL_EXPOSURE_US);
        assertTrue(ExposureSweep.withinRegisterBounds(256));
        assertTrue(ExposureSweep.withinRegisterBounds(1048560));
        assertFalse(ExposureSweep.withinRegisterBounds(255));
        assertFalse(ExposureSweep.withinRegisterBounds(1048561));
    }

    /**
     * End-to-end validation of the correspondence: quantizing the raw luma
     * with the registers of a 65.536 ms exposure (digital factor 2.0 at the
     * calibration gain) must equal quantizing the luma pre-scaled by 2.0 with
     * the factor-1.0 registers. This is exactly how the harness simulates the
     * exposure sweep while still building every register through
     * LiveCameraSettings.
     */
    @Test
    public void lumaScalingMatchesTheEncoderRegisterBrightness() {
        byte[] luma = new byte[GbCameraFrameEncoder.WIDTH * GbCameraFrameEncoder.HEIGHT];
        for (int i = 0; i < luma.length; i++) {
            luma[i] = (byte) ((i * 37) & 0xFF);
        }
        PresetCandidate candidate = new PresetCandidate(1, 8, true, 0);
        LiveCameraSettings exposureSettings = candidate.toLiveCameraSettings(65536);
        byte[] viaRegisters = GbCameraFrameEncoder.encode(luma,
                exposureSettings.toParameterRegisters(),
                exposureSettings.createDitherPatternRegisters(),
                0, GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO);
        CandidateScorer scorer = new CandidateScorer(new float[] {2.0f});
        byte[] viaScaling = scorer.encodeFrame(luma, candidate, 2.0f);
        assertArrayEquals(viaRegisters, viaScaling);
        // and the factor 2.0 really is the 65.536 ms point of the mapping
        assertEquals(65536, ExposureSweep.equivalentExposureUs(2.0));
    }
}
