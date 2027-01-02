package com.mraulio.gbcameramanager.ui.gallery;

/**
 * Pure page/dot model shared by the swipeable media strips (Instagram
 * style): the community feed's post carousel and the compose dialog's
 * draft strip. Only arithmetic over counts and positions — JVM-testable
 * with no Android dependency.
 */
public final class CarouselPages {

    private CarouselPages() {
    }

    /**
     * Instagram rule: the page dots appear only when there is something
     * to swipe — never on a single-media post.
     */
    public static boolean showDots(int itemCount) {
        return itemCount > 1;
    }

    /** How many dots to render (0 when the dots stay hidden). */
    public static int dotCount(int itemCount) {
        return showDots(itemCount) ? itemCount : 0;
    }

    /** True when the position points at an existing page. */
    public static boolean hasPage(int position, int count) {
        return count > 0 && position >= 0 && position < count;
    }

    /** Clamps a position into the valid page range (0 when there is none). */
    public static int clampPosition(int position, int count) {
        if (count <= 0) return 0;
        return Math.max(0, Math.min(position, count - 1));
    }

    /**
     * Page to show after removing the page at {@code removedIndex} from a
     * strip now holding {@code countAfter} pages: the media that took the
     * removed slot when one follows it, otherwise the new last page
     * (0 when the strip became empty).
     */
    public static int positionAfterRemoval(int removedIndex, int countAfter) {
        if (countAfter <= 0) return 0;
        return clampPosition(removedIndex, countAfter);
    }
}
