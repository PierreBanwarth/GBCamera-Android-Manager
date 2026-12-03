package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TemporalBlendTest {
    @Test
    public void crossFadeClampsAndBlendsRgbWithoutAllocating() {
        int[] from = {0xff000000, 0xffff0000};
        int[] to = {0xffffffff, 0xff0000ff};
        int[] out = new int[2];
        TemporalBlend.blend(from, to, out, -1, true);
        assertArrayEquals(from, out);
        TemporalBlend.blend(from, to, out, 100_000, true);
        assertArrayEquals(new int[]{0xff7f7f7f, 0xff7f007f}, out);
        TemporalBlend.blend(from, to, out, 500_000, true);
        assertArrayEquals(to, out);
        TemporalBlend.blend(from, to, out, 0, false);
        assertArrayEquals(to, out);
    }

    @Test
    public void timestampsDoNotAccumulateRoundingDrift() {
        assertEquals(66_666, TemporalBlend.timestamp(0, 1, 15));
        assertEquals(133_333, TemporalBlend.timestamp(0, 2, 15));
        assertEquals(1_000_000, TemporalBlend.timestamp(0, 15, 15));
        assertEquals(3_600_000_000L, TemporalBlend.timestamp(0, 54_000, 15));
        assertEquals(1_000_000, TemporalBlend.timestamp(0, 24, 24));
    }

    @Test
    public void aNewCaptureDuringFadeCanStartFromCurrentAppearance() {
        int[] from = {0xff000000};
        int[] to = {0xffffffff};
        int[] current = new int[1];
        TemporalBlend.blend(from, to, current, 100_000, true);
        TemporalBlend.blend(current, new int[]{0xffff0000}, current, 0, true);
        assertEquals(0xff7f7f7f, current[0]);
    }
}
