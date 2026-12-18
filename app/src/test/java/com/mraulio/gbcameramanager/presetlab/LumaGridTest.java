package com.mraulio.gbcameramanager.presetlab;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * JVM tests of the photo-to-luma-grid conversion on small synthetic pixel
 * grids (no real folder or photo is read).
 */
public class LumaGridTest {

    private static int[] uniform(int width, int height, int rgb) {
        int[] pixels = new int[width * height];
        java.util.Arrays.fill(pixels, 0xFF000000 | rgb);
        return pixels;
    }

    @Test
    public void uniformWhiteAndBlackImagesFillTheGrid() {
        byte[] white = LumaGrid.fromPixels(uniform(64, 56, 0xFFFFFF), 64, 56);
        byte[] black = LumaGrid.fromPixels(uniform(64, 56, 0x000000), 64, 56);
        assertEquals(LumaGrid.WIDTH * LumaGrid.HEIGHT, white.length);
        for (byte value : white) assertEquals((byte) 255, value);
        for (byte value : black) assertEquals((byte) 0, value);
    }

    @Test
    public void rec601IntegerLumaOfPurePrimaries() {
        // (299*R + 587*G + 114*B) / 1000 with 8-bit components
        assertEquals(76, LumaGrid.luma(0xFFFF0000));
        assertEquals(149, LumaGrid.luma(0xFF00FF00));
        assertEquals(29, LumaGrid.luma(0xFF0000FF));
        assertEquals(255, LumaGrid.luma(0xFFFFFFFF));
        assertEquals(0, LumaGrid.luma(0xFF000000));
    }

    @Test
    public void centerCropIgnoresPixelsOutsideThe8To7Area() {
        // 16x10 image: the 8:7 center crop is 11x10 at x = 2..12, so the
        // black columns 0-1 and 13-15 must not reach the grid
        int[] pixels = uniform(16, 10, 0xFFFFFF);
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 2; x++) pixels[y * 16 + x] = 0xFF000000;
            for (int x = 13; x < 16; x++) pixels[y * 16 + x] = 0xFF000000;
        }
        byte[] grid = LumaGrid.fromPixels(pixels, 16, 10);
        for (byte value : grid) assertEquals((byte) 255, value);
    }

    @Test
    public void downscaleBoxAveragesSourceBlocks() {
        // 256x224 halves: each target cell averages 2x2 source pixels of one
        // half, so the grid keeps a clean left/right split
        int[] pixels = uniform(256, 224, 0x000000);
        for (int y = 0; y < 224; y++) {
            for (int x = 128; x < 256; x++) pixels[y * 256 + x] = 0xFF000000 | 0xFFFFFF;
        }
        byte[] grid = LumaGrid.fromPixels(pixels, 256, 224);
        assertEquals(LumaGrid.WIDTH * LumaGrid.HEIGHT, grid.length);
        for (int y = 0; y < LumaGrid.HEIGHT; y++) {
            for (int x = 0; x < LumaGrid.WIDTH; x++) {
                assertEquals("x=" + x, (byte) (x < 64 ? 0 : 255), grid[y * LumaGrid.WIDTH + x]);
            }
        }
    }

    @Test
    public void sameSizeImagePassesPixelValuesThrough() {
        int width = LumaGrid.WIDTH;
        int height = LumaGrid.HEIGHT;
        int[] pixels = uniform(width, height, 0x000000);
        pixels[20 * width + 10] = 0xFF000000 | 0x646464; // gray 100
        byte[] grid = LumaGrid.fromPixels(pixels, width, height);
        assertEquals(100, grid[20 * LumaGrid.WIDTH + 10] & 0xFF);
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidPixelGridIsRejected() {
        LumaGrid.fromPixels(new int[10], 64, 56);
    }
}
