package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * JVM tests for the pure carousel page model shared by the community
 * feed's post carousel and the compose dialog's draft strip: Instagram
 * dot rules (no dots for a single media) and position bookkeeping when
 * pages are removed.
 */
public class CarouselPagesTest {

    @Test
    public void dotsAppearOnlyWhenThereIsSomethingToSwipe() {
        assertFalse(CarouselPages.showDots(0));
        assertFalse(CarouselPages.showDots(1));
        assertTrue(CarouselPages.showDots(2));
        assertTrue(CarouselPages.showDots(6));
    }

    @Test
    public void dotCountMatchesThePagesWhenShown() {
        assertEquals(0, CarouselPages.dotCount(0));
        assertEquals(0, CarouselPages.dotCount(1));
        assertEquals(2, CarouselPages.dotCount(2));
        assertEquals(6, CarouselPages.dotCount(6));
    }

    @Test
    public void hasPageAcceptsOnlyExistingPositions() {
        assertFalse(CarouselPages.hasPage(0, 0));
        assertFalse(CarouselPages.hasPage(-1, 3));
        assertFalse(CarouselPages.hasPage(3, 3));
        assertTrue(CarouselPages.hasPage(0, 1));
        assertTrue(CarouselPages.hasPage(2, 3));
    }

    @Test
    public void clampPositionKeepsTheCurrentPageWhenStillValid() {
        assertEquals(0, CarouselPages.clampPosition(0, 0));
        assertEquals(1, CarouselPages.clampPosition(1, 3));
        assertEquals(0, CarouselPages.clampPosition(-3, 3));
        assertEquals(2, CarouselPages.clampPosition(7, 3));
    }

    @Test
    public void removalOfAMiddlePageSelectsItsReplacement() {
        // Pages a b c d, b (index 1) removed: c took the slot.
        assertEquals(1, CarouselPages.positionAfterRemoval(1, 3));
    }

    @Test
    public void removalOfTheLastPageSelectsTheNewLastPage() {
        // Pages a b c, c (index 2) removed: b is the new current page.
        assertEquals(1, CarouselPages.positionAfterRemoval(2, 2));
    }

    @Test
    public void removalOfTheOnlyPageLeavesPositionZero() {
        assertEquals(0, CarouselPages.positionAfterRemoval(0, 0));
    }
}
