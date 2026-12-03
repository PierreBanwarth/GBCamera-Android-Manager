package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

public class TemporalTrailTest {
    @Test
    public void weightedWindowWarmsUpAndSlides() {
        TemporalTrail trail = new TemporalTrail(1);
        int[] output = new int[1];
        trail.add(new int[]{0xff000000}, 0);
        trail.render(output, 100);
        assertEquals(0xff000000, output[0]);
        trail.add(new int[]{0xffffffff}, 200_000);
        trail.render(output, 100);
        assertEquals(0xffb3b3b3, output[0]);
        trail.add(new int[]{0xff000000}, 400_000);
        trail.render(output, 100);
        assertEquals(0xff4d4d4d, output[0]);
        trail.add(new int[]{0xff000000}, 600_000);
        trail.render(output, 100);
        assertEquals(0xff333333, output[0]);
        trail.add(new int[]{0xff000000}, 800_000);
        trail.render(output, 100);
        assertEquals(0xff000000, output[0]);
    }

    @Test
    public void strengthAndLongGapAreHandled() {
        TemporalTrail trail = new TemporalTrail(1);
        int[] output = new int[1];
        trail.add(new int[]{0xffffffff}, 10);
        trail.add(new int[]{0xff000000}, 200_000);
        trail.render(output, 0);
        assertEquals(0xff000000, output[0]);
        trail.render(output, 50);
        assertEquals(0xff262626, output[0]);
        trail.add(new int[]{0xff000000}, 2_200_001);
        trail.render(output, 100);
        assertEquals(0xff000000, output[0]);
        trail.add(new int[]{0xffffffff}, 1);
        trail.render(output, 100);
        assertEquals(0xffffffff, output[0]);
    }

    @Test
    public void worksInPlaceAndUsesIndependentHistory() {
        TemporalTrail trail = new TemporalTrail(1);
        int[] pixels = {0xffff0000};
        trail.add(pixels, 0);
        pixels[0] = 0xff0000ff;
        trail.add(pixels, 1);
        trail.render(pixels, 100);
        assertEquals(0xff4d00b3, pixels[0]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidStrength() {
        TemporalTrail trail = new TemporalTrail(1);
        trail.add(new int[]{0xff000000}, 0);
        trail.render(new int[1], 101);
    }
}
