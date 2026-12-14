package com.mraulio.gbcameramanager.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/**
 * Tests for the borderless-to-full-frame scaling used by the gallery display
 * path: a 128x112 sensor capture is stretched (nearest neighbour) to the
 * 160x144 frame instead of being padded with a black border.
 */
public class GbcImageScalingTest {

    private static final int CORE_WIDTH = 128;
    private static final int CORE_HEIGHT = 112;
    private static final int FULL_WIDTH = 160;
    private static final int FULL_HEIGHT = 144;
    private static final int BORDERLESS_BYTES = 3584;
    private static final int FULL_BYTES = 5760;

    /** Reads the 2-bit tone of a pixel in a 2BPP image, as TileCodec does. */
    private static int tone(byte[] data, int tileColumns, int x, int y) {
        int tileOffset = ((y / 8) * tileColumns + (x / 8)) * 16;
        int rowOffset = tileOffset + (y % 8) * 2;
        int bitMask = 1 << (7 - (x % 8));
        int lowBit = (data[rowOffset] & bitMask) == 0 ? 0 : 1;
        int highBit = (data[rowOffset + 1] & bitMask) == 0 ? 0 : 1;
        return (highBit << 1) | lowBit;
    }

    private static void setTone(byte[] data, int tileColumns, int x, int y, int tone) {
        int tileOffset = ((y / 8) * tileColumns + (x / 8)) * 16;
        int rowOffset = tileOffset + (y % 8) * 2;
        int bitMask = 1 << (7 - (x % 8));
        if ((tone & 1) != 0) data[rowOffset] |= bitMask;
        else data[rowOffset] &= ~bitMask;
        if ((tone & 2) != 0) data[rowOffset + 1] |= bitMask;
        else data[rowOffset + 1] &= ~bitMask;
    }

    @Test
    public void nonBorderlessBytesAreReturnedUnchanged() {
        byte[] framed = new byte[FULL_BYTES];
        framed[100] = 0x55;
        assertSame(framed, Utils.scaleBorderlessGbcImageToFullFrame(framed));
        assertSame(null, Utils.scaleBorderlessGbcImageToFullFrame(null));
    }

    @Test
    public void solidWhiteAndBlackFillTheWholeFrame() {
        byte[] white = new byte[BORDERLESS_BYTES];
        assertArrayEquals(new byte[FULL_BYTES], Utils.scaleBorderlessGbcImageToFullFrame(white));

        byte[] black = new byte[BORDERLESS_BYTES];
        java.util.Arrays.fill(black, (byte) 0xFF);
        byte[] scaledBlack = Utils.scaleBorderlessGbcImageToFullFrame(black);
        byte[] expectedBlack = new byte[FULL_BYTES];
        java.util.Arrays.fill(expectedBlack, (byte) 0xFF);
        assertArrayEquals(expectedBlack, scaledBlack);
    }

    @Test
    public void everyScaledPixelComesFromItsNearestSourcePixel() {
        byte[] source = new byte[BORDERLESS_BYTES];
        // Encode the source coordinates into the tones: high bit from x, low bit from y.
        for (int y = 0; y < CORE_HEIGHT; y++) {
            for (int x = 0; x < CORE_WIDTH; x++) {
                int tone = ((x % 64) < 32 ? 2 : 0) | ((y % 64) < 32 ? 1 : 0);
                setTone(source, 16, x, y, tone);
            }
        }
        byte[] scaled = Utils.scaleBorderlessGbcImageToFullFrame(source);
        assertEquals(FULL_BYTES, scaled.length);

        for (int y = 0; y < FULL_HEIGHT; y++) {
            for (int x = 0; x < FULL_WIDTH; x++) {
                int sourceX = x * CORE_WIDTH / FULL_WIDTH;
                int sourceY = y * CORE_HEIGHT / FULL_HEIGHT;
                int expectedTone = ((sourceX % 64) < 32 ? 2 : 0) | ((sourceY % 64) < 32 ? 1 : 0);
                assertEquals("tone at " + x + "," + y, expectedTone, tone(scaled, 20, x, y));
            }
        }
    }

    @Test
    public void cornersAndCenterMapToTheExpectedSourcePixels() {
        byte[] source = new byte[BORDERLESS_BYTES];
        // tone index = pixel value; mark four source pixels with distinct tones.
        setTone(source, 16, 0, 0, 1);
        setTone(source, 16, CORE_WIDTH - 1, 0, 2);
        setTone(source, 16, 0, CORE_HEIGHT - 1, 3);
        setTone(source, 16, 64, 56, 0);
        byte[] scaled = Utils.scaleBorderlessGbcImageToFullFrame(source);

        assertEquals(1, tone(scaled, 20, 0, 0));
        assertEquals(2, tone(scaled, 20, FULL_WIDTH - 1, 0));
        assertEquals(3, tone(scaled, 20, 0, FULL_HEIGHT - 1));
        assertEquals(0, tone(scaled, 20, 80, 72));
    }
}
