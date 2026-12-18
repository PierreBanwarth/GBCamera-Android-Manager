package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.*;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;

import org.junit.Test;

public class LiveMeteringCircleViewTest {

    @Test
    public void centreCircleCoversTheCentralTiles() {
        // View exactly the frame aspect: 320x280 at scale 2.5, no letterbox.
        GBxCartCommands.LiveMeteringWindow window =
                LiveMeteringCircleView.windowFor(320, 280, 160, 140, 80);
        assertNotNull(window);
        // Frame centre (64, 56), frame radius 32: tiles 4..12 x 3..11.
        assertEquals(4, window.firstColumn);
        assertEquals(12, window.lastColumn);
        assertEquals(3, window.firstRow);
        assertEquals(11, window.lastRow);
    }

    @Test
    public void letterboxedViewMapsThroughTheContentOffset() {
        // 640 wide view with 320px of content: the centre is at x=320, and a
        // circle there must still map to the frame centre.
        GBxCartCommands.LiveMeteringWindow window =
                LiveMeteringCircleView.windowFor(640, 280, 320, 140, 80);
        assertNotNull(window);
        assertEquals(4, window.firstColumn);
        assertEquals(12, window.lastColumn);
        // The same circle near the left content edge lands on the frame's
        // left tiles: content starts at x=160, frame x=0 there.
        GBxCartCommands.LiveMeteringWindow left =
                LiveMeteringCircleView.windowFor(640, 280, 180, 140, 25);
        assertNotNull(left);
        assertEquals(0, left.firstColumn);
    }

    @Test
    public void circleOverTheFrameEdgeKeepsTheCentreTile() {
        GBxCartCommands.LiveMeteringWindow window =
                LiveMeteringCircleView.windowFor(320, 280, 4, 4, 12);
        assertNotNull(window);
        // The whole circle sits in the first frame tiles; the window never
        // comes back empty.
        assertTrue(window.lastColumn >= window.firstColumn);
        assertTrue(window.lastRow >= window.firstRow);
        assertEquals(0, window.firstColumn);
        assertEquals(0, window.firstRow);
    }

    @Test
    public void degenerateDimensionsReturnNoWindow() {
        assertNull(LiveMeteringCircleView.windowFor(0, 280, 160, 140, 80));
        assertNull(LiveMeteringCircleView.windowFor(320, 280, 160, 140, 0));
        assertNull(LiveMeteringCircleView.windowFor(320, 0, 160, 140, 80));
    }
}
