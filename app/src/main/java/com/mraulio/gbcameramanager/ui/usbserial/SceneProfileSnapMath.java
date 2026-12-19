package com.mraulio.gbcameramanager.ui.usbserial;

/**
 * Pure geometry of the scene-profile carousel's magnetic snap, kept free of
 * any Android dependency so the JVM unit tests cover it exactly.
 *
 * The carousel lays its items out on a fixed step ({@code itemStep}) after a
 * leading spacer ({@code leadingInset}); a matching trailing spacer lets the
 * last item reach the center too. An item is "centered" when the middle of
 * the viewport lines up with the middle of the item.
 */
public final class SceneProfileSnapMath {
    private SceneProfileSnapMath() {}

    /**
     * Index of the item whose center is nearest to the viewport center for
     * the given horizontal scroll position, clamped to the item range.
     */
    public static int nearestIndex(int scrollX, int viewportWidth, int leadingInset,
                                   int itemWidth, int itemStep, int itemCount) {
        if (itemCount <= 0 || itemStep <= 0) {
            return -1;
        }
        // Center of the viewport in strip coordinates.
        float viewportCenter = scrollX + viewportWidth / 2f;
        // Center of item i in strip coordinates.
        float firstCenter = leadingInset + itemWidth / 2f;
        float index = (viewportCenter - firstCenter) / itemStep;
        int rounded = Math.round(index);
        return Math.max(0, Math.min(itemCount - 1, rounded));
    }

    /**
     * Scroll position that puts the item exactly at the viewport center,
     * clamped to the scrollable range (0 .. stripWidth - viewport).
     */
    public static int snapPosition(int index, int viewportWidth, int leadingInset,
                                   int itemWidth, int itemStep, int itemCount) {
        if (itemCount <= 0 || index < 0 || index >= itemCount || viewportWidth <= 0) {
            return 0;
        }
        int position = Math.round(leadingInset + index * (float) itemStep
                + itemWidth / 2f - viewportWidth / 2f);
        int stripWidth = 2 * leadingInset + itemCount * itemStep;
        int maxScroll = Math.max(0, stripWidth - viewportWidth);
        return Math.max(0, Math.min(maxScroll, position));
    }
}
