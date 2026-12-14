package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PreviewLumaGainTest {
    private static final int FRAME_BYTES = 16 * 14 * 16;

    private GBxCartCommands.LivePalette palette() {
        return new GBxCartCommands.LivePalette("test",
                new int[]{0xffffffff, 0xffaaaaaa, 0xff555555, 0xff000000});
    }

    /** A frame where every pixel has the given tone index (0..3). */
    private byte[] flatFrame(int tone) {
        byte[] frame = new byte[FRAME_BYTES];
        if ((tone & 1) != 0) java.util.Arrays.fill(frame, 0, FRAME_BYTES, (byte) 0xff);
        // Odd tones need the low plane at 0xff and the high plane for tone 2/3;
        // the loop below rewrites both planes per byte pair.
        for (int tile = 0; tile < FRAME_BYTES / 16; tile++) {
            for (int y = 0; y < 8; y++) {
                frame[tile * 16 + y * 2] = (byte) ((tone & 1) != 0 ? 0xff : 0x00);
                frame[tile * 16 + y * 2 + 1] = (byte) ((tone & 2) != 0 ? 0xff : 0x00);
            }
        }
        return frame;
    }

    @Test
    public void meanLevelHonorsPolarity() {
        // Real sensor: tone 0 is white, so an all-white frame reads 1.0.
        assertEquals(1f, PreviewLumaGain.meanLevel(flatFrame(0), 0), 1e-6f);
        assertEquals(0f, PreviewLumaGain.meanLevel(flatFrame(3), 0), 1e-6f);
        // Simulated source: tone 3 is the bright one.
        assertEquals(1f, PreviewLumaGain.meanLevel(flatFrame(3), 3), 1e-6f);
        assertEquals(0f, PreviewLumaGain.meanLevel(flatFrame(0), 3), 1e-6f);
    }

    @Test
    public void firstFrameIsDisplayedUnscaled() {
        PreviewLumaGain servo = new PreviewLumaGain();
        int[] colors = servo.apply(palette(), flatFrame(0), 0, 0);
        assertEquals(0xffffffff, colors[0]);
        assertEquals(1f, servo.gain(), 1e-6f);
    }

    @Test
    public void brighterFrameDimsSmoothlyTowardTheReference() {
        PreviewLumaGain servo = new PreviewLumaGain();
        servo.apply(palette(), flatFrame(0), 0, 0); // mean 1.0 is the reference
        // The next frame is all mid-dark (real-polarity mean 0.33): darker
        // than the reference, so the gain brightens it back toward 1.0.
        int[] colors = servo.apply(palette(), flatFrame(2), 0, 200_000);
        // Gain is slew-limited: one step of at most 3%.
        assertTrue(servo.gain() > 1f && servo.gain() <= 1.03f);
        // Mid-gray brightens toward white with a 3% gain.
        int gray = colors[2] & 255;
        assertTrue(gray > 0x55 && gray <= 0x5c);
    }

    @Test
    public void darkFramesHoldTheServo() {
        PreviewLumaGain servo = new PreviewLumaGain();
        servo.apply(palette(), flatFrame(0), 0, 0);
        servo.apply(palette(), flatFrame(3), 0, 200_000); // mean 0: no signal
        assertEquals(1f, servo.gain(), 1e-6f);
    }

    @Test
    public void scaleColorsKeepsBlackAndWhiteExact() {
        int[] colors = {0xffffffff, 0xff000000, 0xff808080};
        int[] dimmed = PreviewLumaGain.scaleColors(colors, 0.5f);
        assertEquals(0xff808080, dimmed[0]);
        assertEquals(0xff000000, dimmed[1]);
        assertEquals(0xff404040, dimmed[2]);
        int[] brightened = PreviewLumaGain.scaleColors(colors, 2f);
        assertEquals(0xffffffff, brightened[0]);
        assertEquals(0xff000000, brightened[1]);
        // 128 * 2 = 256, clamped to 255
        assertEquals(0xffffffff, brightened[2]);
    }

    @Test
    public void gainIsClamped() {
        PreviewLumaGain servo = new PreviewLumaGain();
        servo.apply(palette(), flatFrame(0), 0, 0);
        // Run many frames at mean 0.33: the wanted gain 3 is clamped to 1.6.
        long time = 200_000;
        for (int i = 0; i < 200; i++) {
            servo.apply(palette(), flatFrame(2), 0, time);
            time += 66_000;
        }
        assertTrue(servo.gain() <= PreviewLumaGain.MAX_GAIN + 1e-6f);
    }
}
