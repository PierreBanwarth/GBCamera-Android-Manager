package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LiveVideoPagingTest {
    @Test
    public void countsPagesAcrossTheTwelveVideoBoundary() {
        assertEquals(0, LiveVideoPaging.pageCount(0));
        assertEquals(1, LiveVideoPaging.pageCount(1));
        assertEquals(1, LiveVideoPaging.pageCount(12));
        assertEquals(2, LiveVideoPaging.pageCount(13));
        assertEquals(2, LiveVideoPaging.pageCount(24));
        assertEquals(3, LiveVideoPaging.pageCount(25));
    }

    @Test
    public void clampsPageAfterVideosAreRemoved() {
        assertEquals(0, LiveVideoPaging.clampPage(5, 0));
        assertEquals(0, LiveVideoPaging.clampPage(-1, 13));
        assertEquals(1, LiveVideoPaging.clampPage(4, 13));
        assertEquals(0, LiveVideoPaging.clampPage(1, 12));
    }
}
