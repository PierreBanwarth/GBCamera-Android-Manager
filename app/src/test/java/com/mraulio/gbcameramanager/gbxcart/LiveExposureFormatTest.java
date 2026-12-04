package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LiveExposureFormatTest {
    @Test
    public void usesMicrosecondsBelowOneMillisecond() {
        assertEquals("256 \u00b5s", LiveExposureFormat.format(256));
        assertEquals("992 \u00b5s", LiveExposureFormat.format(992));
    }

    @Test
    public void usesMillisecondsWithAdaptivePrecision() {
        assertEquals("1.01 ms", LiveExposureFormat.format(1008));
        assertEquals("2.5 ms", LiveExposureFormat.format(2500));
        assertEquals("12.5 ms", LiveExposureFormat.format(12512));
        assertEquals("165 ms", LiveExposureFormat.format(165461));
        assertEquals("100 ms", LiveExposureFormat.format(100000));
    }

    @Test
    public void usesSecondsFromOneSecond() {
        assertEquals("1 s", LiveExposureFormat.format(1_000_000));
        assertEquals("1.05 s", LiveExposureFormat.format(1_048_560));
    }
}
