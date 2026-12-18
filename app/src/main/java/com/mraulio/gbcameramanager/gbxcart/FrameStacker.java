package com.mraulio.gbcameramanager.gbxcart;

/**
 * Integer frame accumulator for multi-frame stacking (simulated long exposure
 * / noise reduction). One instance holds one stack in progress.
 *
 * <p>Pure JVM class: no Android dependency, so it is unit-testable on the JVM
 * and reusable from any capture loop.</p>
 *
 * <p>Frame format (verified in {@code GBxCartCommands.decodeLiveCameraFrame}):
 * 3584 bytes, 16x14 tiles of 8x8 pixels, each tile 16 bytes (8 rows of 2
 * bytes: low bit-plane first, high bit-plane second), MSB = leftmost pixel of
 * the row. Pixel tone is 0..3 with 0 the darkest and 3 the lightest.</p>
 *
 * <p>Thread-safety: all public methods are synchronized on this instance, so
 * a capture thread and a UI thread may share one stack safely. Accumulation
 * is an integer per-pixel sum over the 14336 decompressed pixels, so ordering
 * of {@link #addFrame} calls does not affect the result.</p>
 *
 * <p>Overflow policy: frames added once the stack is full are silently
 * ignored and {@link #addFrame} returns {@code false}; nothing is thrown, the
 * stack keeps its first {@code capacity} frames.</p>
 */
public final class FrameStacker {

    /** Size of one live camera frame in bytes (16x14 tiles x 16 bytes). */
    public static final int FRAME_SIZE = 16 * 14 * 16;
    /** Frame width in pixels. */
    public static final int FRAME_WIDTH = 128;
    /** Frame height in pixels. */
    public static final int FRAME_HEIGHT = 112;
    /** Number of decompressed pixels per frame (128x112). */
    public static final int PIXEL_COUNT = FRAME_WIDTH * FRAME_HEIGHT;

    /**
     * Standard ordered 4x4 Bayer matrix, values 0..15, indexed by
     * {@code (x and 3) + (y and 3) * 4}. Fixed and position-based, so
     * requantization is fully deterministic.
     */
    private static final int[] BAYER_4X4 = {
             0,  8,  2, 10,
            12,  4, 14,  6,
             3, 11,  1,  9,
            15,  7, 13,  5,
    };

    private final int capacity;
    /** Integer sum of the pixel tones (0..3 per frame) of all added frames. */
    private final int[] sums = new int[PIXEL_COUNT];
    private int frameCount;

    /**
     * Creates an empty stack that accepts at most {@code capacity} frames.
     *
     * @param capacity maximum number of frames to accumulate, must be >= 1
     * @throws IllegalArgumentException if capacity is below 1
     */
    public FrameStacker(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1, got " + capacity);
        }
        this.capacity = capacity;
    }

    /**
     * Accumulates one frame into the per-pixel integer sums.
     *
     * @param frame live camera frame, exactly {@link #FRAME_SIZE} bytes
     * @return true if the frame was accumulated, false if the stack was
     *         already full (frame silently ignored)
     * @throws IllegalArgumentException if frame is null or of incorrect size
     */
    public synchronized boolean addFrame(byte[] frame) {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        if (frame.length != FRAME_SIZE) {
            throw new IllegalArgumentException(
                    "Invalid frame size: expected " + FRAME_SIZE + " bytes, got " + frame.length);
        }
        if (frameCount >= capacity) {
            return false;
        }
        for (int tile = 0; tile < 16 * 14; tile++) {
            int base = tile * 16;
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            for (int y = 0; y < 8; y++) {
                int low = frame[base + y * 2] & 255;
                int high = frame[base + y * 2 + 1] & 255;
                int offset = (tileY + y) * FRAME_WIDTH + tileX;
                for (int x = 0; x < 8; x++) {
                    int bit = 7 - x;
                    sums[offset + x] += ((high >> bit & 1) << 1) | (low >> bit & 1);
                }
            }
        }
        frameCount++;
        return true;
    }

    /** Number of frames accumulated so far. */
    public synchronized int getFrameCount() {
        return frameCount;
    }

    /** True once {@code capacity} frames have been accumulated. */
    public synchronized boolean isComplete() {
        return frameCount >= capacity;
    }

    /**
     * Produces a 3584-byte 2bpp frame in the live camera format by
     * requantizing the per-pixel mean (sum / frameCount) onto the 4 tones.
     *
     * <p>Quantization uses fixed ordered Bayer 4x4 dithering, thresholded per
     * pixel: the mean is scaled to 16ths ({@code sum * 16 / count}) and the
     * pixel's Bayer value (0..15) is added before dividing by 16. Exact
     * integer means are therefore preserved (a uniform frame stays uniform)
     * and the output is deterministic (depends only on pixel position).</p>
     *
     * <p>Special case {@code frameCount == 1}: the accumulated tones are
     * re-encoded without any dithering, which is bit-exact with the single
     * added frame (2bpp decode/encode is lossless).</p>
     *
     * <p>On an empty stack, returns a frame with every pixel at tone 0.</p>
     *
     * @return a new 3584-byte frame, never the internal buffers
     */
    public synchronized byte[] requantize() {
        byte[] output = new byte[FRAME_SIZE];
        for (int tile = 0; tile < 16 * 14; tile++) {
            int base = tile * 16;
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            for (int y = 0; y < 8; y++) {
                int low = 0;
                int high = 0;
                int offset = (tileY + y) * FRAME_WIDTH + tileX;
                for (int x = 0; x < 8; x++) {
                    int sum = sums[offset + x];
                    int tone;
                    if (frameCount == 1) {
                        tone = sum;
                    } else if (frameCount > 0) {
                        int scaled = sum * 16 / frameCount;
                        int bayer = BAYER_4X4[(x & 3) + (y & 3) * 4];
                        tone = Math.min(3, (scaled + bayer) / 16);
                    } else {
                        tone = 0;
                    }
                    int bit = 7 - x;
                    if ((tone & 1) != 0) low |= 1 << bit;
                    if ((tone & 2) != 0) high |= 1 << bit;
                }
                output[base + y * 2] = (byte) low;
                output[base + y * 2 + 1] = (byte) high;
            }
        }
        return output;
    }
}
