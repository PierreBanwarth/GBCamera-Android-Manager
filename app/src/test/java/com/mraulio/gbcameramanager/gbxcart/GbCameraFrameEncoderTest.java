package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * JVM tests of {@link GbCameraFrameEncoder}: the produced byte frame must
 * match the tile layout decoded by GBxCartCommands.decodeLiveCameraFrame
 * (16x14 tiles of 8x8, 2bpp low/high interleaved) and react to the camera
 * registers the app stages in the simulated cartridge SRAM.
 */
public class GbCameraFrameEncoderTest {

    private static byte[] uniformLuma(int value) {
        byte[] luma = new byte[GbCameraFrameEncoder.WIDTH * GbCameraFrameEncoder.HEIGHT];
        java.util.Arrays.fill(luma, (byte) value);
        return luma;
    }

    /**
     * toParameterRegisters layout: [gain|edge, exposureHi, exposureLo, ref, out].
     * exposureRegister 256 maps to brightness factor 1.0.
     */
    private static byte[] parameterRegisters(int exposureRegister, int gainRegister) {
        return new byte[] {
                (byte) gainRegister,
                (byte) ((exposureRegister >> 8) & 0xFF),
                (byte) (exposureRegister & 0xFF),
                0, 0
        };
    }

    @Test
    public void frameHasTheExactSensorSize() {
        byte[] frame = GbCameraFrameEncoder.encode(uniformLuma(128), parameterRegisters(256, 0x04), null);
        assertEquals(3584, frame.length);
    }

    @Test(expected = IllegalArgumentException.class)
    public void wrongLumaSizeIsRejected() {
        GbCameraFrameEncoder.encode(new byte[10], parameterRegisters(256, 0x04), null);
    }

    @Test
    public void blackLumaProducesAnAllZeroFrame() {
        byte[] frame = GbCameraFrameEncoder.encode(uniformLuma(0), parameterRegisters(256, 0x04), null);
        for (byte b : frame) assertEquals(0, b);
    }

    @Test
    public void saturatedLumaProducesAnAllOnesFrame() {
        // factor 1.0 (register 256): luma 255 is above every fixed threshold -> tone 3
        byte[] frame = GbCameraFrameEncoder.encode(uniformLuma((byte) 255),
                parameterRegisters(256, 0x04), null);
        for (byte b : frame) assertEquals((byte) 0xFF, b);
    }

    @Test
    public void tileLayoutMatchesTheHardwareDecoderOrder() {
        // one bright pixel at (9, 15): tile 1 (x 8-15), row 7 of tile row 1, bit 6
        byte[] luma = new byte[GbCameraFrameEncoder.WIDTH * GbCameraFrameEncoder.HEIGHT];
        luma[15 * GbCameraFrameEncoder.WIDTH + 9] = (byte) 255;
        byte[] frame = GbCameraFrameEncoder.encode(luma, parameterRegisters(256, 0x04), null);
        int index = 17 * 16 + (15 % 8) * 2;
        assertEquals((byte) (1 << (7 - (9 % 8))), frame[index]);
        assertEquals((byte) (1 << (7 - (9 % 8))), frame[index + 1]);
        // everything else stays dark
        int lit = 0;
        for (byte b : frame) lit += Integer.bitCount(b & 0xFF);
        assertEquals(2, lit);
    }

    @Test
    public void exposureRegisterDrivesBrightness() {
        // register 16 (256 us) is very dark for mid grey; a long exposure lifts it
        byte[] dark = GbCameraFrameEncoder.encode(uniformLuma(40),
                parameterRegisters(16, 0), null);
        byte[] bright = GbCameraFrameEncoder.encode(uniformLuma(40),
                parameterRegisters(1024, 0), null);
        assertTrue(averageTone(dark) < averageTone(bright));
    }

    @Test
    public void brightnessFactorDividesByTheCapturedPhoneExposure() {
        // register 250 = 4000 us: with the phone sensor driven at 4000 us the
        // factor is neutral; a frame captured at 2000 us needs 2x digital gain,
        // and an unknown captured exposure falls back to the digital-only
        // mapping (register / 256). Ratio 1: equal sensor sensitivity.
        byte[] regs = parameterRegisters(250, 0x04);
        assertEquals(1f, GbCameraFrameEncoder.brightnessFactor(regs, 4000), 1e-6f);
        assertEquals(2f, GbCameraFrameEncoder.brightnessFactor(regs, 2000), 1e-6f);
        assertEquals(0.5f, GbCameraFrameEncoder.brightnessFactor(regs, 8000), 1e-6f);
        assertEquals(250f / 256f, GbCameraFrameEncoder.brightnessFactor(regs, 0), 1e-6f);
    }

    @Test
    public void sensitivityRatioScalesTheGameBoyEquivalentExposure() {
        // ratio 8 (the phone sensor gathers 8x the signal per unit time): a
        // frame captured at 500 us is the Game Boy equivalent of 4000 us, so
        // register 250 (4000 us) maps to a neutral factor there; the unknown-
        // exposure digital fallback is scaled by the same ratio.
        byte[] regs = parameterRegisters(250, 0x04);
        assertEquals(1f, GbCameraFrameEncoder.brightnessFactor(regs, 500, 8f), 1e-6f);
        assertEquals(2f, GbCameraFrameEncoder.brightnessFactor(regs, 250, 8f), 1e-6f);
        assertEquals(0.5f, GbCameraFrameEncoder.brightnessFactor(regs, 1000, 8f), 1e-6f);
        assertEquals(250f / 2048f, GbCameraFrameEncoder.brightnessFactor(regs, 0, 8f), 1e-6f);
        // a ratio <= 0 is treated as 1
        assertEquals(1f, GbCameraFrameEncoder.brightnessFactor(regs, 4000, 0f), 1e-6f);
    }

    @Test
    public void ditherRegistersAreAppliedPerPosition() {
        // sensor dither registers: 16 positions x 3 thresholds; position (0,0)
        // gets low thresholds, position (1,0) high ones -> same luma, different tones
        byte[] dither = new byte[48];
        for (int position = 0; position < 16; position++) {
            dither[position * 3] = (byte) (position == 0 ? 0 : 250);
            dither[position * 3 + 1] = (byte) (position == 0 ? 64 : 250);
            dither[position * 3 + 2] = (byte) (position == 0 ? 128 : 250);
        }
        byte[] luma = uniformLuma(96);
        byte[] frame = GbCameraFrameEncoder.encode(luma, parameterRegisters(256, 0x04), dither);
        // pixel (0,0): position 0, 96 > 0 and 96 > 64, not > 128 -> tone 2 = high plane only
        assertTrue((frame[1] & 0x80) != 0);
        // pixel (1,0): position 1, thresholds 250 -> tone 0
        assertTrue((frame[1] & 0x40) == 0);
        // no low plane anywhere in tile 0 row 0: tone 2 pixels have tone&1 == 0,
        // the rest are tone 0
        assertEquals(0, frame[0]);
        assertNotNull(frame);
    }

    private static double averageTone(byte[] frame) {
        long total = 0;
        for (byte b : frame) total += Integer.bitCount(b & 0xFF);
        return total / (double) frame.length;
    }

    @Test
    public void gainRegisterFollowsTheM64282FdGainTable() {
        // The calibration gain (index 4, register 0x04, 20 dB) is neutral; the
        // true dB table scales the signal around it (x2 at 26 dB, x75 at 57.5 dB).
        byte[] neutral = parameterRegisters(250, 0x04);
        assertEquals(1f, GbCameraFrameEncoder.brightnessFactor(neutral, 4000), 1e-4f);
        byte[] low = parameterRegisters(250, 0x08); // index 8, 26 dB
        assertEquals(2f, GbCameraFrameEncoder.brightnessFactor(low, 4000), 0.01f);
        byte[] high = parameterRegisters(250, 0x1F); // index 20, 57.5 dB
        assertEquals(74.99f, GbCameraFrameEncoder.brightnessFactor(high, 4000), 0.01f);
        byte[] belowCalibration = parameterRegisters(250, 0x00); // index 0, 14 dB
        assertEquals(0.5f, GbCameraFrameEncoder.brightnessFactor(belowCalibration, 4000), 0.01f);
        // an unknown gain register value falls back to the calibration gain
        byte[] unknown = parameterRegisters(250, 0x11);
        assertEquals(1f, GbCameraFrameEncoder.brightnessFactor(unknown, 4000), 1e-4f);
    }

    @Test
    public void decodeRoundTripMatchesTiles() {
        // build a striped luma, encode, then decode with the same 2-bit packing
        // the app uses for hardware frames and check known pixels
        byte[] luma = new byte[GbCameraFrameEncoder.WIDTH * GbCameraFrameEncoder.HEIGHT];
        for (int y = 0; y < GbCameraFrameEncoder.HEIGHT; y++) {
            for (int x = 0; x < GbCameraFrameEncoder.WIDTH; x++) {
                luma[y * GbCameraFrameEncoder.WIDTH + x] = (byte) ((x + y) % 2 == 0 ? 255 : 0);
            }
        }
        byte[] frame = GbCameraFrameEncoder.encode(luma, parameterRegisters(256, 0x04), null);
        int index = 53 * 16 + 2 * 2; // tile (5, 3), row 2 (y=26): x even -> bright
        assertEquals((byte) 0xAA, frame[index]);
        assertEquals((byte) 0xAA, frame[index + 1]);
        // pixel (40, 27), row 3, bit 7: (x+y) odd -> dark in both planes
        assertEquals(0, frame[53 * 16 + 3 * 2] & (1 << 7));
        assertEquals(0, frame[53 * 16 + 3 * 2 + 1] & (1 << 7));
        assertArrayEquals(frame, GbCameraFrameEncoder.encode(luma, parameterRegisters(256, 0x04), null));
    }
}
