package com.mraulio.gbcameramanager.gbxcart;

/**
 * Pure-JVM exposure analysis of one raw live camera frame, for the future
 * zebra and histogram overlay: reports the polarity-normalized 4-tone
 * histogram and the count of clipped (saturated) tiles, with no Android,
 * org.json or media3 dependency so the overlay logic stays unit-testable.
 *
 * <p>Frame layout (verified in {@code FrameAnalysis} and
 * {@code LiveAutoExposure.toneHistogram}): 3584 bytes = 16x14 tiles of
 * 8x8 pixels, 16 bytes per tile; each tile row is 2 bytes, 4 pixels per
 * byte, MSB first: pixel tone = ((high >> bit &amp; 1) &lt;&lt; 1) |
 * (low >> bit &amp; 1) with bit = 7 - x.</p>
 *
 * <p>Polarity: the raw 2-bit tone that means "bright" differs by source —
 * 0 for the real GB Camera sensor (0 = white, 3 = black), 3 for the
 * simulated phone camera (see {@code LiveAutoExposure.Session.toneBrightBin}
 * and {@code FrameAnalysis.analyze(frame, brightHigh)}). Every reported
 * value uses oriented luma — 0 = darkest, 3 = brightest — so the overlay
 * is source-independent.</p>
 *
 * <p>Clipping semantics are those of {@code FrameAnalysis}: a tile whose 64
 * oriented luma values sum to at least 176 counts as bright-clipped, a tile
 * whose sum is at most 16 counts as dark-clipped.</p>
 */
public final class LiveExposureAnalysis {

    /**
     * Live frame size in bytes: 16x14 tiles of 16 bytes. Same value as
     * {@code GBxCartCommands.CAMERA_LIVE_FRAME_SIZE}, repeated locally to
     * keep this class free of any Android dependency.
     */
    public static final int FRAME_SIZE = 16 * 14 * 16;
    /** Tiles per frame: 16 columns x 14 rows of 8x8 pixels. */
    public static final int TILE_COUNT = 16 * 14;
    /** Pixels per tile. */
    public static final int TILE_PIXELS = 64;
    /** 64-pixel oriented tile sum at or above which a tile counts as bright-clipped (see FrameAnalysis). */
    public static final int TILE_BRIGHT_CLIPPED_MIN = 176;
    /** 64-pixel oriented tile sum at or below which a tile counts as dark-clipped (see FrameAnalysis). */
    public static final int TILE_DARK_CLIPPED_MAX = 16;

    private static final int FRAME_TONES = 4;
    /** Raw tone that means bright on the real GB Camera reader (0 = white). */
    private static final int TONE_BRIGHT_READER = 0;
    /** Raw tone that means bright on the simulated phone camera source. */
    private static final int TONE_BRIGHT_SIMULATED = 3;

    private LiveExposureAnalysis() {}

    /**
     * Immutable result of one frame analysis.
     */
    public static final class Result {
        /** Pixel count per oriented tone: index 0 = darkest, 3 = brightest. */
        public final int[] toneHistogram;
        /** Tiles whose 64-pixel oriented luma sum reached the bright clip threshold. */
        public final int clippedHighTiles;
        /** Tiles whose 64-pixel oriented luma sum fell to the dark clip threshold. */
        public final int clippedLowTiles;
        /** Total tiles analyzed: always 224 for a valid frame. */
        public final int totalTiles;

        Result(int[] toneHistogram, int clippedHighTiles, int clippedLowTiles, int totalTiles) {
            this.toneHistogram = toneHistogram.clone();
            this.clippedHighTiles = clippedHighTiles;
            this.clippedLowTiles = clippedLowTiles;
            this.totalTiles = totalTiles;
        }
    }

    /**
     * Analyzes one raw 2bpp live camera frame.
     *
     * @param frame           raw frame, exactly 3584 bytes
     * @param brightToneIndex raw tone that means bright for the frame source:
     *                         0 for the real GB Camera reader, 3 for the
     *                         simulated phone camera
     * @return histogram and tile-clipping counts of the frame
     * @throws IllegalArgumentException on a null or wrongly sized frame, or a
     *                                  bright tone index other than 0 or 3
     */
    public static Result analyze(byte[] frame, int brightToneIndex) {
        if (frame == null || frame.length != FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size: "
                    + (frame == null ? "null" : frame.length));
        }
        if (brightToneIndex != TONE_BRIGHT_READER && brightToneIndex != TONE_BRIGHT_SIMULATED) {
            throw new IllegalArgumentException("Invalid bright tone index: " + brightToneIndex);
        }
        boolean inverted = brightToneIndex == TONE_BRIGHT_READER;
        int[] histogram = new int[FRAME_TONES];
        int clippedHigh = 0;
        int clippedLow = 0;
        for (int tile = 0; tile < TILE_COUNT; tile++) {
            int base = tile * 16;
            int tileLuma = 0;
            for (int row = 0; row < 8; row++) {
                int low = frame[base + row * 2] & 0xFF;
                int high = frame[base + row * 2 + 1] & 0xFF;
                for (int bit = 7; bit >= 0; bit--) {
                    int tone = ((high >> bit & 1) << 1) | (low >> bit & 1);
                    int luma = inverted ? 3 - tone : tone;
                    histogram[luma]++;
                    tileLuma += luma;
                }
            }
            if (tileLuma >= TILE_BRIGHT_CLIPPED_MIN) clippedHigh++;
            else if (tileLuma <= TILE_DARK_CLIPPED_MAX) clippedLow++;
        }
        return new Result(histogram, clippedHigh, clippedLow, TILE_COUNT);
    }
}
