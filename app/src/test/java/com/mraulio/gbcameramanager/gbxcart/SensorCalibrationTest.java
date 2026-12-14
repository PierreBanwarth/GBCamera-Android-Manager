package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Tests for the pure sensor metrics used by the {@link SensorCalibration}
 * calibration CSV (the Camera2 pipeline itself is device-only).
 */
public class SensorCalibrationTest {

    private static final int WIDTH = GbCameraFrameEncoder.WIDTH;
    private static final int HEIGHT = GbCameraFrameEncoder.HEIGHT;

    private static byte[] lumaFrame(int value) {
        byte[] luma = new byte[WIDTH * HEIGHT];
        java.util.Arrays.fill(luma, (byte) value);
        return luma;
    }

    @Test
    public void meanLumaComputesTheUnsignedAverage() {
        byte[] luma = lumaFrame(200); // (byte) 200 is negative as signed
        assertEquals(200.0, SensorCalibration.meanLuma(luma), 0.001);
    }

    @Test
    public void meanLumaOfMixedValuesIsTheAverage() {
        byte[] luma = new byte[WIDTH * HEIGHT];
        for (int i = 0; i < luma.length; i++) {
            luma[i] = i % 2 == 0 ? 0 : (byte) 255;
        }
        assertEquals(127.5, SensorCalibration.meanLuma(luma), 0.001);
    }

    @Test
    public void centerLumaOnlyAveragesTheCentralHalf() {
        byte[] luma = lumaFrame(0);
        // Paint the central half (x 32..96, y 28..84) with 255.
        for (int y = 28; y < 84; y++) {
            for (int x = 32; x < 96; x++) {
                luma[y * WIDTH + x] = (byte) 255;
            }
        }
        double center = SensorCalibration.centerLuma(luma);
        assertEquals(255.0, center, 0.001);
        // The full-frame mean keeps the dark border.
        long centralPixels = (96L - 32) * (84L - 28);
        double expectedMean = 255.0 * centralPixels / (WIDTH * HEIGHT);
        assertEquals(expectedMean, SensorCalibration.meanLuma(luma), 0.01);
    }

    /** Encodes one tone (0-3) into the raw 2-bit frame layout. */
    private static byte[] gbFrameWithTone(int tone) {
        byte[] frame = new byte[GbCameraFrameEncoder.FRAME_SIZE];
        for (int tile = 0; tile < 16 * 14; tile++) {
            for (int row = 0; row < 8; row++) {
                int index = tile * 16 + row * 2;
                if ((tone & 1) != 0) frame[index] = (byte) 0xFF;
                if ((tone & 2) != 0) frame[index + 1] = (byte) 0xFF;
            }
        }
        return frame;
    }

    @Test
    public void gbToneMeanMapsTheFourTonesToTheLumaScale() {
        assertEquals(0.0, SensorCalibration.gbToneMean(gbFrameWithTone(0)), 0.001);
        assertEquals(85.0, SensorCalibration.gbToneMean(gbFrameWithTone(1)), 0.001);
        assertEquals(170.0, SensorCalibration.gbToneMean(gbFrameWithTone(2)), 0.001);
        assertEquals(255.0, SensorCalibration.gbToneMean(gbFrameWithTone(3)), 0.001);
    }

    @Test
    public void gbCenterToneMeanIgnoresTheBorder() {
        byte[] frame = gbFrameWithTone(0);
        // Paint the central half with tone 3 (both bit planes set).
        for (int tile = 0; tile < 16 * 14; tile++) {
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            for (int row = 0; row < 8; row++) {
                for (int x = 0; x < 8; x++) {
                    int pixelX = tileX + x;
                    int pixelY = tileY + row;
                    if (pixelX < 32 || pixelX >= 96 || pixelY < 28 || pixelY >= 84) continue;
                    int bit = 7 - x;
                    int index = tile * 16 + row * 2;
                    frame[index] |= (byte) (1 << bit);
                    frame[index + 1] |= (byte) (1 << bit);
                }
            }
        }
        assertEquals(255.0, SensorCalibration.gbCenterToneMean(frame), 0.001);
        // The central half is a quarter of the frame, so the full-frame mean is 255/4.
        assertEquals(63.75, SensorCalibration.gbToneMean(frame), 0.001);
    }
}
