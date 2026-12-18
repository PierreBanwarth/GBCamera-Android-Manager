package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

public class LiveExposureAnalysisTest {

    private static final int FRAME_WIDTH = 128;
    private static final int FRAME_HEIGHT = 112;
    private static final int FRAME_PIXELS = FRAME_WIDTH * FRAME_HEIGHT;
    private static final int TILES = 16 * 14;
    private static final int TILE_PIXELS = 64;

    /** Bright tone index of the real GB Camera reader (raw 0 = white). */
    private static final int READER = 0;
    /** Bright tone index of the simulated phone camera source (raw 3 = bright). */
    private static final int SIMULATED = 3;

    /** Sets one pixel of the 2bpp frame: tile layout, 2 bytes per row, MSB first. */
    private static void setPixel(byte[] frame, int x, int y, int tone) {
        int tile = (y / 8) * 16 + (x / 8);
        int row = y % 8;
        int bit = 7 - (x % 8);
        if ((tone & 1) != 0) frame[tile * 16 + row * 2] |= (byte) (1 << bit);
        if ((tone & 2) != 0) frame[tile * 16 + row * 2 + 1] |= (byte) (1 << bit);
    }

    /** Fills one whole tile with a uniform raw tone. */
    private static void setTile(byte[] frame, int column, int row, int tone) {
        int tileOffset = (row * 16 + column) * 16;
        for (int line = 0; line < 8; line++) {
            frame[tileOffset + line * 2] = (byte) ((tone & 1) != 0 ? 0xff : 0);
            frame[tileOffset + line * 2 + 1] = (byte) ((tone & 2) != 0 ? 0xff : 0);
        }
    }

    /** Zeroes one whole tile, so setPixel can then OR bits into it from scratch. */
    private static void clearTile(byte[] frame, int column, int row) {
        int tileOffset = (row * 16 + column) * 16;
        java.util.Arrays.fill(frame, tileOffset, tileOffset + 16, (byte) 0);
    }

    /**
     * A frame whose every tile holds the four raw tones in a 24/16/16/8 split
     * (tile rows 0-2 = tone 0, 3-4 = tone 1, 5-6 = tone 2, 7 = tone 3), so
     * every tile stays mid-range and the histogram is the only thing tested.
     */
    private static byte[] quarteredFrame() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        for (int tileY = 0; tileY < 14; tileY++) {
            for (int tileX = 0; tileX < 16; tileX++) {
                for (int y = 0; y < 8; y++) {
                    int tone = y < 3 ? 0 : y < 5 ? 1 : y < 7 ? 2 : 3;
                    for (int x = 0; x < 8; x++) {
                        setPixel(frame, tileX * 8 + x, tileY * 8 + y, tone);
                    }
                }
            }
        }
        return frame;
    }

    @Test
    public void frameSizeMatchesTheLiveCameraFrame() {
        // The constant is repeated locally to keep the class pure JVM: guard
        // it against drifting away from the protocol definition.
        assertEquals(GBxCartCommands.CAMERA_LIVE_FRAME_SIZE, LiveExposureAnalysis.FRAME_SIZE);
        assertEquals(3584, LiveExposureAnalysis.FRAME_SIZE);
        assertEquals(TILES, LiveExposureAnalysis.TILE_COUNT);
    }

    @Test
    public void histogramCountsTheFourTonesSimulatedPolarity() {
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(quarteredFrame(), SIMULATED);
        // 224 tiles x 24/16/16/8 pixels per tone, oriented like the raw tones.
        assertArrayEquals(new int[]{224 * 24, 224 * 16, 224 * 16, 224 * 8}, result.toneHistogram);
        assertEquals(FRAME_PIXELS, result.toneHistogram[0] + result.toneHistogram[1]
                + result.toneHistogram[2] + result.toneHistogram[3]);
        assertEquals(TILES, result.totalTiles);
        assertEquals(0, result.clippedHighTiles);
        assertEquals(0, result.clippedLowTiles);
    }

    @Test
    public void histogramCountsTheFourTonesReaderPolarity() {
        // Same frame, opposite polarity: the raw tone histogram is mirrored
        // into the oriented space (24 pixels of raw tone 0 become luma 3).
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(quarteredFrame(), READER);
        assertArrayEquals(new int[]{224 * 8, 224 * 16, 224 * 16, 224 * 24}, result.toneHistogram);
        assertEquals(FRAME_PIXELS, result.toneHistogram[0] + result.toneHistogram[1]
                + result.toneHistogram[2] + result.toneHistogram[3]);
        assertEquals(TILES, result.totalTiles);
        assertEquals(0, result.clippedHighTiles);
        assertEquals(0, result.clippedLowTiles);
    }

    @Test
    public void evenToneSplitIsBalancedInBothPolarities() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) setPixel(frame, x, y, (x + y) % 4);
        }
        int[] expected = {3584, 3584, 3584, 3584};
        assertArrayEquals(expected, LiveExposureAnalysis.analyze(frame, SIMULATED).toneHistogram);
        assertArrayEquals(expected, LiveExposureAnalysis.analyze(frame, READER).toneHistogram);
        // Each tile holds 16 pixels of every tone: sum 96, never clipped.
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, SIMULATED);
        assertEquals(0, result.clippedHighTiles);
        assertEquals(0, result.clippedLowTiles);
    }

    @Test
    public void clippedTilesAreDetectedSimulatedPolarity() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        for (int row = 0; row < 14; row++) {
            for (int column = 0; column < 16; column++) setTile(frame, column, row, 1);
        }
        // 5 white tiles (raw tone 3 = bright) and 3 black tiles (raw tone 0).
        for (int column = 0; column < 5; column++) setTile(frame, column, 0, 3);
        for (int column = 5; column < 8; column++) setTile(frame, column, 0, 0);

        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, SIMULATED);
        assertEquals(5, result.clippedHighTiles);
        assertEquals(3, result.clippedLowTiles);
        assertEquals(TILES, result.totalTiles);
        assertArrayEquals(new int[]{3 * TILE_PIXELS, 216 * TILE_PIXELS, 0, 5 * TILE_PIXELS},
                result.toneHistogram);
    }

    @Test
    public void clippedTilesAreDetectedReaderPolarity() {
        // Same construction, but raw tone 0 is the bright one on the reader:
        // the bright and dark clipping counts swap.
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        for (int row = 0; row < 14; row++) {
            for (int column = 0; column < 16; column++) setTile(frame, column, row, 1);
        }
        for (int column = 0; column < 5; column++) setTile(frame, column, 0, 3);
        for (int column = 5; column < 8; column++) setTile(frame, column, 0, 0);

        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, READER);
        assertEquals(3, result.clippedHighTiles);
        assertEquals(5, result.clippedLowTiles);
        assertEquals(TILES, result.totalTiles);
        assertArrayEquals(new int[]{5 * TILE_PIXELS, 0, 216 * TILE_PIXELS, 3 * TILE_PIXELS},
                result.toneHistogram);
    }

    @Test
    public void clipThresholdsAreInclusiveAtTheirExactValues() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        for (int row = 0; row < 14; row++) {
            for (int column = 0; column < 16; column++) setTile(frame, column, row, 2);
        }
        for (int column = 0; column < 4; column++) clearTile(frame, column, 0);
        // Tile 0: 48 pixels of luma 3 + 16 of luma 2 = 176, bright-clipped.
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) setPixel(frame, x, y, y < 6 ? 3 : 2);
        }
        // Tile 1: 47 x luma 3 + 17 x luma 2 = 175, one short of the threshold.
        for (int y = 0; y < 8; y++) {
            for (int x = 8; x < 16; x++) {
                setPixel(frame, x, y, y < 5 || (y == 5 && x < 15) ? 3 : 2);
            }
        }
        // Tile 2: 16 pixels of luma 1 + 48 of luma 0 = 16, dark-clipped.
        for (int y = 0; y < 8; y++) {
            for (int x = 16; x < 24; x++) setPixel(frame, x, y, y >= 6 ? 1 : 0);
        }
        // Tile 3: 17 pixels of luma 1 + 47 of luma 0 = 17, one short.
        for (int y = 0; y < 8; y++) {
            for (int x = 24; x < 32; x++) {
                setPixel(frame, x, y, (y >= 6 || (y == 5 && x == 24)) ? 1 : 0);
            }
        }

        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, SIMULATED);
        assertEquals(1, result.clippedHighTiles);
        assertEquals(1, result.clippedLowTiles);
        assertEquals(TILES, result.totalTiles);
    }

    @Test
    public void allWhiteBytesClipBrightForTheSimulatedSource() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        java.util.Arrays.fill(frame, (byte) 0xFF);
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, SIMULATED);
        assertArrayEquals(new int[]{0, 0, 0, FRAME_PIXELS}, result.toneHistogram);
        assertEquals(TILES, result.clippedHighTiles);
        assertEquals(0, result.clippedLowTiles);
    }

    @Test
    public void allWhiteBytesClipDarkForTheReader() {
        // The same bytes on the reader polarity: raw 3 is black there.
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        java.util.Arrays.fill(frame, (byte) 0xFF);
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, READER);
        assertArrayEquals(new int[]{FRAME_PIXELS, 0, 0, 0}, result.toneHistogram);
        assertEquals(0, result.clippedHighTiles);
        assertEquals(TILES, result.clippedLowTiles);
    }

    @Test
    public void allZeroBytesClipBrightForTheReader() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, READER);
        assertArrayEquals(new int[]{0, 0, 0, FRAME_PIXELS}, result.toneHistogram);
        assertEquals(TILES, result.clippedHighTiles);
        assertEquals(0, result.clippedLowTiles);
    }

    @Test
    public void allZeroBytesClipDarkForTheSimulatedSource() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        LiveExposureAnalysis.Result result = LiveExposureAnalysis.analyze(frame, SIMULATED);
        assertArrayEquals(new int[]{FRAME_PIXELS, 0, 0, 0}, result.toneHistogram);
        assertEquals(0, result.clippedHighTiles);
        assertEquals(TILES, result.clippedLowTiles);
    }

    @Test
    public void invalidFrameSizesAreRejected() {
        int size = LiveExposureAnalysis.FRAME_SIZE;
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(null, SIMULATED));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(new byte[0], SIMULATED));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(new byte[size - 1], SIMULATED));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(new byte[size + 1], SIMULATED));
    }

    @Test
    public void invalidBrightToneIndexesAreRejected() {
        byte[] frame = new byte[LiveExposureAnalysis.FRAME_SIZE];
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(frame, 1));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(frame, 2));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(frame, -1));
        assertThrows(IllegalArgumentException.class,
                () -> LiveExposureAnalysis.analyze(frame, 4));
    }
}
