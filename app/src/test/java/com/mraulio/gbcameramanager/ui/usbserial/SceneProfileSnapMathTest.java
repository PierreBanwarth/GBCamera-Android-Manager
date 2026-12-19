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
        // Index 6 is the trailing edit item: it centers like a profile.
        for (int index = 0; index <= 6; index++) {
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
        for (int scroll = 0; scroll <= 6 * ITEM_STEP + ITEM_WIDTH; scroll += 7) {
            int index = SceneProfileSnapMath.nearestIndex(
                    scroll, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            int snap = SceneProfileSnapMath.snapPosition(
                    index, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6);
            assertEquals(index, SceneProfileSnapMath.nearestIndex(
                    snap, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        }
    }

    @Test
    public void nearestIndexClampsToTheStripRange() {
        assertEquals(0, SceneProfileSnapMath.nearestIndex(
                -500, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        // Far right clamps to the edit item (index 6), a valid resting
        // position that applies nothing.
        assertEquals(6, SceneProfileSnapMath.nearestIndex(
                100000, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        // The trailing spacer lets the last item sit at the center.
        assertEquals(5, SceneProfileSnapMath.nearestIndex(
                SceneProfileSnapMath.snapPosition(
                        5, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6),
                VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }

    @Test
    public void editItemIsARestingPosition() {
        // The strip holds 6 profiles plus the edit item: it centers at
        // 200 + 6*100 + 46 - 200 = 646, inside the scroll range
        // (strip 400 + 600 + 92 = 1092, max scroll 692).
        assertEquals(646, SceneProfileSnapMath.snapPosition(
                6, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(6, SceneProfileSnapMath.nearestIndex(
                646, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
    }

    @Test
    public void snapPositionClampsToTheScrollRange() {
        // With half-viewport spacers every item centers inside the range:
        // item 5 sits at 200 + 5*100 + 46 - 200 = 546.
        assertEquals(546, SceneProfileSnapMath.snapPosition(
                5, VIEWPORT, LEADING, ITEM_WIDTH, ITEM_STEP, 6));
        // A degenerate strip (no spacers, strip wider than the viewport)
        // clamps: the first item cannot reach the center, the last one
        // stops at the scroll max (strip 600 + 92 edit - viewport 400).
        assertEquals(0, SceneProfileSnapMath.snapPosition(
                0, VIEWPORT, 0, ITEM_WIDTH, ITEM_STEP, 6));
        assertEquals(292, SceneProfileSnapMath.snapPosition(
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
