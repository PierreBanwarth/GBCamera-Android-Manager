package com.mraulio.gbcameramanager.gbxcart;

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
public final class GbCameraFrameEncoder {

    public static final int WIDTH = 128;
    public static final int HEIGHT = 112;
    public static final int FRAME_SIZE = 16 * 14 * 16;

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
     *                         back to the purely digital brightness mapping.
     */
    public static byte[] encode(byte[] luma, byte[] parameterRegisters, byte[] ditherRegisters,
                                int phoneExposureUs) {
        if (luma == null || luma.length != WIDTH * HEIGHT) {
            throw new IllegalArgumentException("Luma input must be " + WIDTH * HEIGHT + " bytes");
        }
        float brightness = brightnessFactor(parameterRegisters, phoneExposureUs);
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
        return brightnessFactor(parameterRegisters, 0);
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
        if (parameterRegisters == null || parameterRegisters.length < 3) return 1f;
        int gainRegister = parameterRegisters[0] & 0x0F;
        float factor;
        if (phoneExposureUs > 0) {
            factor = (float) exposureRegisterMicroseconds(parameterRegisters) / phoneExposureUs;
        } else {
            int exposureRegister = ((parameterRegisters[1] & 0xFF) << 8) | (parameterRegisters[2] & 0xFF);
            factor = exposureRegister / 256f;
        }
        factor *= 1f + gainRegister * 0.03f;
        if (factor < 0.02f) factor = 0.02f;
        if (factor > 16f) factor = 16f;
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
