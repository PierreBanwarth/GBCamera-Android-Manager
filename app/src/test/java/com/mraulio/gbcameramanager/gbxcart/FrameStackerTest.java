package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class FrameStackerTest {

    /** Builds a frame with every pixel at the given tone (0..3). */
    private static byte[] uniformFrame(int tone) {
        int low = (tone & 1) != 0 ? 0xFF : 0x00;
        int high = (tone & 2) != 0 ? 0xFF : 0x00;
        byte[] frame = new byte[FrameStacker.FRAME_SIZE];
        for (int tile = 0; tile < 16 * 14; tile++) {
            for (int y = 0; y < 8; y++) {
                frame[tile * 16 + y * 2] = (byte) low;
                frame[tile * 16 + y * 2 + 1] = (byte) high;
            }
        }
        return frame;
    }

    /** Builds a deterministic pseudo-random frame (fixed LCG, no seed variance). */
    private static byte[] variedFrame(int seed) {
        byte[] frame = new byte[FrameStacker.FRAME_SIZE];
        int state = seed;
        for (int i = 0; i < frame.length; i++) {
            state = state * 1103515245 + 12345;
            frame[i] = (byte) ((state >>> 16) & 0xFF);
        }
        return frame;
    }

    /** Counts how many pixels of a frame use each tone (0..3). */
    private static int[] toneHistogram(byte[] frame) {
        int[] histogram = new int[4];
        for (int tile = 0; tile < 16 * 14; tile++) {
            for (int y = 0; y < 8; y++) {
                int low = frame[tile * 16 + y * 2] & 255;
                int high = frame[tile * 16 + y * 2 + 1] & 255;
                for (int x = 0; x < 8; x++) {
                    int bit = 7 - x;
                    histogram[((high >> bit & 1) << 1) | (low >> bit & 1)]++;
                }
            }
        }
        return histogram;
    }

    @Test
    public void singleFrameIsRequantizedBitExact() {
        FrameStacker stacker = new FrameStacker(4);
        byte[] frame = variedFrame(1);
        assertTrue(stacker.addFrame(frame));
        assertEquals(1, stacker.getFrameCount());
        assertArrayEquals(frame, stacker.requantize());
    }

    @Test
    public void uniformTone0StaysTone0() {
        FrameStacker stacker = new FrameStacker(3);
        stacker.addFrame(uniformFrame(0));
        stacker.addFrame(uniformFrame(0));
        stacker.addFrame(uniformFrame(0));
        assertTrue(stacker.isComplete());
        assertArrayEquals(uniformFrame(0), stacker.requantize());
    }

    @Test
    public void uniformTone3StaysTone3() {
        FrameStacker stacker = new FrameStacker(2);
        stacker.addFrame(uniformFrame(3));
        stacker.addFrame(uniformFrame(3));
        int[] histogram = toneHistogram(stacker.requantize());
        assertEquals(FrameStacker.PIXEL_COUNT, histogram[3]);
        assertEquals(0, histogram[0] + histogram[1] + histogram[2]);
    }

    @Test
    public void intermediateTonesAppearWhenStackingDifferentTones() {
        FrameStacker stacker = new FrameStacker(2);
        stacker.addFrame(uniformFrame(0));
        stacker.addFrame(uniformFrame(3));
        int[] histogram = toneHistogram(stacker.requantize());
        // Mean is 1.5 everywhere: the Bayer dither splits the pixels between
        // the two intermediate tones 1 and 2, never 0 or 3.
        assertTrue("tone 1 must appear", histogram[1] > 0);
        assertTrue("tone 2 must appear", histogram[2] > 0);
        assertEquals(0, histogram[0]);
        assertEquals(0, histogram[3]);
        assertEquals(FrameStacker.PIXEL_COUNT, histogram[1] + histogram[2]);
    }

    @Test
    public void capacityIsRespectedAndExtraFramesAreIgnored() {
        FrameStacker stacker = new FrameStacker(2);
        byte[] first = variedFrame(1);
        byte[] second = variedFrame(2);
        byte[] third = variedFrame(3);
        assertTrue(stacker.addFrame(first));
        assertTrue(stacker.addFrame(second));
        assertTrue(stacker.isComplete());
        assertFalse("frame beyond capacity must be refused", stacker.addFrame(third));
        assertEquals(2, stacker.getFrameCount());
        // The ignored frame must not change the result.
        FrameStacker reference = new FrameStacker(2);
        reference.addFrame(first);
        reference.addFrame(second);
        assertArrayEquals(reference.requantize(), stacker.requantize());
    }

    @Test
    public void invalidInputIsRejected() {
        FrameStacker stacker = new FrameStacker(2);
        try {
            stacker.addFrame(new byte[FrameStacker.FRAME_SIZE - 1]);
            fail("short frame must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            stacker.addFrame(new byte[FrameStacker.FRAME_SIZE + 1]);
            fail("long frame must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            stacker.addFrame(null);
            fail("null frame must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            new FrameStacker(0);
            fail("capacity 0 must throw");
        } catch (IllegalArgumentException expected) {
        }
        assertEquals(0, stacker.getFrameCount());
        assertFalse(stacker.isComplete());
    }

    @Test
    public void requantizeIsDeterministic() {
        FrameStacker first = new FrameStacker(4);
        FrameStacker second = new FrameStacker(4);
        for (int i = 1; i <= 5; i++) {
            byte[] frame = variedFrame(i);
            first.addFrame(frame);
            second.addFrame(frame);
        }
        assertTrue(first.isComplete());
        assertArrayEquals(first.requantize(), second.requantize());
        // Two calls on the same stack give the same output too.
        assertArrayEquals(first.requantize(), first.requantize());
    }
}
