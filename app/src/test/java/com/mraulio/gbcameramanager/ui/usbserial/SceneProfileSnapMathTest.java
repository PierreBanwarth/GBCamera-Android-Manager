package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Pure JVM tests for the magnetic-snap geometry of
 * {@link SceneProfileCarouselView}: nearest item at a scroll position, snap
 * position of an item, clamping at both ends and on empty input.
 */
public class SceneProfileSnapMathTest {

    // Strip metrics used by the view: 92dp items, 8dp spacing -> 100dp step,
    // leading spacer = half the viewport (both ends can reach the center).
    private static final int ITEM_WIDTH = 92;
    private static final int ITEM_STEP = 100;
    private static final int VIEWPORT = 400;
    private static final int LEADING = VIEWPORT / 2;

    @Test
    public void snapPositionCentersTheItem() {
        for (int index = 0; index < 6; index++) {
            int position = SceneProfileSnapMath.snapPosition(
                    index, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            int nearest = SceneProfileSnapMath.nearestIndex(
                    position, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            assertEquals(index, nearest);
        }
    }

    @Test
    public void snapPositionRoundsBackToTheSameIndex() {
        // Every scroll position snaps, then resolves to its own item.
        for (int scroll = 0; scroll <= 6 * ITEM_STEP; scroll += 7) {
            int index = SceneProfileSnapMath.nearestIndex(
                    scroll, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            int snap = SceneProfileSnapMath.snapPosition(
                    index, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            assertEquals(index, SceneProfileSnapMath.nearestIndex(
                    snap, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        }
    }

    @Test
    public void nearestIndexClampsToTheItemRange() {
        assertEquals(0, SceneProfileSnapMath.nearestIndex(
                -500, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(5, SceneProfileSnapMath.nearestIndex(
                100000, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        // The trailing spacer lets the last item sit at the center.
        assertEquals(5, SceneProfileSnapMath.nearestIndex(
                SceneProfileSnapMath.snapPosition(
                        5, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6),
                VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }

    @Test
    public void snapPositionClampsToTheScrollRange() {
        // With half-viewport spacers every item centers inside the range:
        // item 5 sits at 200 + 5*100 + 46 - 200 = 546.
        assertEquals(546, SceneProfileSnapMath.snapPosition(
                5, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        // A degenerate strip (no spacers, strip wider than the viewport)
        // clamps: the first item cannot reach the center, the last one
        // stops at the scroll max (strip 600 - viewport 400).
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                0, VIEWPORT, 0, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(200, SceneProfileSnapMath.snapPosition(
                5, VIEWPORT, 0, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                -1, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }

    @Test
    public void emptyStripIsDegenerateButSafe() {
        assertEquals(-1, SceneProfileSnapMath.nearestIndex(
                0, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 0));
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                0, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 0));
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                2, 0, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                -1, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }

    @Test
    public void halfStepScrollIsNearestNeighbour() {
        // Exactly between two items resolves to the closer one (round half up).
        int first = SceneProfileSnapMath.snapPosition(
                0, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
        assertEquals(1, SceneProfileSnapMath.nearestIndex(
                first + ITEM_STEP / 2, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(0, SceneProfileSnapMath.nearestIndex(
                first + ITEM_STEP / 2 - 1, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }
}
