package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.GbCameraFrameEncoder;

/**
 * Multiplicative luminance sweep that simulates the exposure search, and the
 * mapping between the sweep's brightness factor and the camera exposure
 * register in microseconds.
 *
 * <p>Correspondence (verified against
 * {@code GbCameraFrameEncoder.brightnessFactor} with an unknown phone
 * exposure, i.e. the purely digital mapping used by the harness): the digital
 * brightness factor of a parameter-register set is
 * {@code exposureRegister / (256 * SENSOR_SENSITIVITY_RATIO)} with
 * {@code exposureRegister = exposureMicroseconds / 16}
 * ({@code GbCameraFrameEncoder.exposureRegisterMicroseconds}), and the gain
 * scale is 1.0 at the calibration gain index 4. Solving for the exposure:
 * {@code exposureMicroseconds = factor * 4096 * SENSOR_SENSITIVITY_RATIO}.
 * The sweep therefore scales the photo luma by a factor {@code f} and reports
 * the equivalent exposure {@code f * MICROSECONDS_PER_FACTOR}.
 *
 * <p>The ladder deliberately extends beyond the physical register bounds on
 * both sides (below {@link GBxCartCommands#MIN_EXPOSURE_MICROSECONDS} and
 * above {@link GBxCartCommands#MAX_EXPOSURE_MICROSECONDS}) so the harness can
 * detect that a photo's ideal exposure is unreachable on the hardware.
 */
public final class ExposureSweep {

    /** Microseconds of exposure per unit of digital brightness factor at the calibration gain (index 4). */
    public static final double MICROSECONDS_PER_FACTOR =
            4096.0 * GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO;

    /**
     * Exposure whose registers give a digital brightness factor of exactly 1.0
     * at the calibration gain: {@code 256 * SENSOR_SENSITIVITY_RATIO * 16} us.
     * All harness candidates build their registers at this exposure, so the
     * only brightness variation comes from the sweep factor.
     */
    public static final int FACTOR_ONE_EXPOSURE_US =
            (int) (256 * GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO * 16);

    public static final int MIN_PHYSICAL_EXPOSURE_US = GBxCartCommands.MIN_EXPOSURE_MICROSECONDS;
    public static final int MAX_PHYSICAL_EXPOSURE_US = GBxCartCommands.MAX_EXPOSURE_MICROSECONDS;

    /** Ladder covers equivalent exposures [LADDER_MIN_EXPOSURE_US, LADDER_MAX_EXPOSURE_US]. */
    static final int LADDER_MIN_EXPOSURE_US = MIN_PHYSICAL_EXPOSURE_US / 4;
    static final int LADDER_MAX_EXPOSURE_US = MAX_PHYSICAL_EXPOSURE_US * 2;
    /** Ladder step in stops (log2): half a stop, the same order as the auto exposure's gradient steps. */
    static final double LADDER_STEP_LOG2 = 0.5;

    private ExposureSweep() {
    }

    /**
     * @return the ascending multiplicative factor ladder, geometric with a
     * half-stop step, extending beyond the physical register bounds on both
     * sides (31 factors)
     */
    public static float[] ladderFactors() {
        double first = LADDER_MIN_EXPOSURE_US / MICROSECONDS_PER_FACTOR;
        double last = LADDER_MAX_EXPOSURE_US / MICROSECONDS_PER_FACTOR;
        int count = (int) Math.floor(Math.log(last / first) / Math.log(2) / LADDER_STEP_LOG2) + 1;
        float[] factors = new float[count];
        for (int index = 0; index < count; index++) {
            factors[index] = (float) (first * Math.pow(2.0, index * LADDER_STEP_LOG2));
        }
        return factors;
    }

    /**
     * @param factor digital brightness factor of the sweep
     * @return the equivalent camera exposure in microseconds at the calibration gain
     */
    public static int equivalentExposureUs(double factor) {
        return (int) Math.round(factor * MICROSECONDS_PER_FACTOR);
    }

    /** True when the exposure fits the physical exposure register bounds. */
    public static boolean withinRegisterBounds(int exposureUs) {
        return exposureUs >= MIN_PHYSICAL_EXPOSURE_US && exposureUs <= MAX_PHYSICAL_EXPOSURE_US;
    }

    /** True when the factor's equivalent exposure fits the physical register bounds. */
    public static boolean factorReachable(double factor) {
        return withinRegisterBounds(equivalentExposureUs(factor));
    }
}
