package com.mraulio.gbcameramanager.gbxcart;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

/**
 * Converts phone-camera luminance into the raw Game Boy Camera sensor frame
 * format consumed by {@code GBxCartCommands.decodeLiveCameraFrame}: 128x112
 * pixels, 16x14 tiles of 8x8, 2 bits per pixel interleaved as low/high byte
 * pairs (3584 bytes).
 *
 * The 2-bit quantisation replays the M64282FP sensor behaviour: the app sends
 * the real dither threshold registers (48 bytes at 0xA006, 16 dither positions
 * x 3 level boundaries) and the exposure/gain parameter registers (5 bytes at
 * 0xA001), so the dither pattern, contrast and exposure chosen in the live
 * camera UI affect the simulated image exactly as they would the hardware.
 */
@OptIn(markerClass = UnstableApi.class)
public final class GbCameraFrameEncoder {

    public static final int WIDTH = 128;
    public static final int HEIGHT = 112;
    public static final int FRAME_SIZE = 16 * 14 * 16;

    /**
     * How many times more signal the phone back sensor produces than the
     * M64282FP sensor for the same integration time. The phone sensor is far
     * more responsive (modern BSI CMOS, faster lens) than the 1998 Game Boy
     * Camera sensor, so the simulated source integrates
     * {@code requestedUs / SENSOR_SENSITIVITY_RATIO} optically and only the
     * exposure clamp beyond that is compensated with digital gain. This keeps
     * the Game Boy auto exposure controller selecting the long exposures a real
     * GB Camera needs indoors, instead of the 1-4 ms an equal-sensitivity model
     * produces.
     *
     * <p>The M64282FP datasheet publishes no calibrated sensitivity (Mitsubishi
     * only advertises "1 lux" low-light operation), so this value is a
     * hypothesis. Calibration on real hardware: point a real GB Camera (GBFlash
     * live view) and the simulated phone-camera source at the same scene with
     * Auto on, read the settled exposure in both status lines and set the ratio
     * to realAutoExposureUs / simulatedAutoExposureUs.</p>
     */
    public static final float SENSOR_SENSITIVITY_RATIO = 8f;

    private GbCameraFrameEncoder() {
    }

    /**
     * Encodes one frame.
     *
     * @param luma                WIDTH*HEIGHT luminance bytes (row-major, 0-255)
     * @param parameterRegisters  camera registers written at 0xA001 (exposure, gain, ...)
     * @param ditherRegisters     48 dither threshold registers written at 0xA006, or null
     *                            for plain fixed thresholds
     */
    public static byte[] encode(byte[] luma, byte[] parameterRegisters, byte[] ditherRegisters) {
        return encode(luma, parameterRegisters, ditherRegisters, 0);
    }

    /**
     * Encodes one frame with the real sensor exposure of the capture device.
     *
     * @param phoneExposureUs  the exposure time the phone camera actually integrated for
     *                         {@code luma}; 0 when unknown (auto exposure), which falls
     *                         back to the purely digital brightness mapping
     */
    public static byte[] encode(byte[] luma, byte[] parameterRegisters, byte[] ditherRegisters,
                                int phoneExposureUs) {
        return encode(luma, parameterRegisters, ditherRegisters, phoneExposureUs, 1f);
    }

    /**
     * Encodes one frame with the real sensor exposure of the capture device and a
     * sensor sensitivity ratio (see {@link #SENSOR_SENSITIVITY_RATIO}).
     *
     * @param phoneExposureUs  the exposure time the phone camera actually integrated for
     *                         {@code luma}; 0 when unknown (auto exposure), which falls
     *                         back to the purely digital brightness mapping
     * @param sensitivityRatio  how many times more signal the phone sensor produces than
     *                          the Game Boy sensor for the same integration time; the
     *                          Game Boy-equivalent exposure of {@code luma} is then
     *                          {@code phoneExposureUs * sensitivityRatio}
     */
    public static byte[] encode(byte[] luma, byte[] parameterRegisters, byte[] ditherRegisters,
                                int phoneExposureUs, float sensitivityRatio) {
        if (luma == null || luma.length != WIDTH * HEIGHT) {
            throw new IllegalArgumentException("Luma input must be " + WIDTH * HEIGHT + " bytes");
        }
        float brightness = brightnessFactor(parameterRegisters, phoneExposureUs, sensitivityRatio);
        int[] thresholds = ditherThresholds(ditherRegisters);
        byte[] frame = new byte[FRAME_SIZE];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                float value = (luma[y * WIDTH + x] & 0xFF) * brightness;
                if (value > 255f) value = 255f;
                int position = (y & 3) * 4 + (x & 3);
                int tone;
                if (thresholds == null) {
                    tone = (int) (value / 64f);
                } else {
                    tone = 0;
                    if (value > thresholds[position * 3]) tone = 1;
                    if (value > thresholds[position * 3 + 1]) tone = 2;
                    if (value > thresholds[position * 3 + 2]) tone = 3;
                }
                if (tone < 0) tone = 0;
                if (tone > 3) tone = 3;
                // Game Boy convention: tone 0 is the brightest pixel (white with
                // the stock palettes). The quantisation above counts brightness
                // steps, so the emitted tone is inverted to match the frames the
                // real sensor produces — every consumer (live preview, gallery
                // decode, video) treats tone 0 as white.
                tone = 3 - tone;
                int tile = (y >> 3) * 16 + (x >> 3);
                int bit = 7 - (x & 7);
                int index = tile * 16 + (y & 7) * 2;
                if ((tone & 1) != 0) frame[index] |= (byte) (1 << bit);
                if ((tone & 2) != 0) frame[index + 1] |= (byte) (1 << bit);
            }
        }
        return frame;
    }

    /**
     * The exposure the camera registers ask for, in microseconds: the exposure
     * register is exposureMicroseconds >> 4 (M64282FP register 0).
     */
    static int exposureRegisterMicroseconds(byte[] parameterRegisters) {
        if (parameterRegisters == null || parameterRegisters.length < 3) return 0;
        int exposureRegister = ((parameterRegisters[1] & 0xFF) << 8) | (parameterRegisters[2] & 0xFF);
        return exposureRegister * 16;
    }

    /** Maps the app's exposure/gain registers to a purely digital brightness multiplier. */
    static float brightnessFactor(byte[] parameterRegisters) {
        return brightnessFactor(parameterRegisters, 0, 1f);
    }

    /**
     * Maps the app's exposure/gain registers to a brightness multiplier over a luma
     * frame the phone camera captured with {@code phoneExposureUs} integration time.
     * With a known phone exposure the multiplier only compensates the difference
     * between the requested Game Boy exposure and the real optical exposure (the
     * phone camera is driven to integrate the requested time whenever it can, so
     * the factor stays 1.0 in the optical range and takes over digitally beyond the
     * phone sensor limits), keeping the feedback loop of the auto exposure identical
     * to real hardware. A phone exposure of 0 means unknown and falls back to the
     * historical digital-only mapping.
     */
    static float brightnessFactor(byte[] parameterRegisters, int phoneExposureUs) {
        return brightnessFactor(parameterRegisters, phoneExposureUs, 1f);
    }

    /**
     * {@code brightnessFactor} with a sensor sensitivity ratio: the luma frame was
     * captured by a sensor {@code sensitivityRatio} times more responsive than the
     * Game Boy sensor, so the Game Boy-equivalent exposure of the capture is
     * {@code phoneExposureUs * sensitivityRatio} and the multiplier divides the
     * requested Game Boy exposure by that product. A phone exposure of 0 (unknown,
     * phone auto exposure) falls back to the digital-only mapping scaled by the
     * same ratio.
     */
    static float brightnessFactor(byte[] parameterRegisters, int phoneExposureUs,
                                  float sensitivityRatio) {
        if (parameterRegisters == null || parameterRegisters.length < 3) return 1f;
        float ratio = sensitivityRatio > 0f ? sensitivityRatio : 1f;
        float factor;
        if (phoneExposureUs > 0) {
            factor = (float) exposureRegisterMicroseconds(parameterRegisters)
                    / (phoneExposureUs * ratio);
        } else {
            int exposureRegister = ((parameterRegisters[1] & 0xFF) << 8) | (parameterRegisters[2] & 0xFF);
            factor = exposureRegister / (256f * ratio);
        }
        // The simulated sensor carries the M64282FP gain table: the phone frames are
        // captured at the calibration gain's sensitivity, so the requested gain is
        // applied as the true dB ratio to it (neutral at index 4, x75 at index 20).
        factor *= GBxCartCommands.gainRelativeScale(
                GBxCartCommands.gainIndexFromParameterRegister(parameterRegisters[0]));
        if (factor < 0.02f) factor = 0.02f;
        if (factor > 256f) factor = 256f;
        return factor;
    }

    /**
     * Decodes the 48 dither registers into 16 positions x 3 thresholds. Each
     * register byte at 0xA006 + position*3 + level is the base value the sensor
     * compares the pixel against; a pixel above the threshold takes the higher
     * output level. The 16 positions are the 4x4 dither matrix in row-major
     * order, matching createDitherPatternRegisters().
     */
    static int[] ditherThresholds(byte[] ditherRegisters) {
        if (ditherRegisters == null || ditherRegisters.length != 48) return null;
        int[] thresholds = new int[48];
        for (int i = 0; i < 48; i++) thresholds[i] = ditherRegisters[i] & 0xFF;
        return thresholds;
    }
}
