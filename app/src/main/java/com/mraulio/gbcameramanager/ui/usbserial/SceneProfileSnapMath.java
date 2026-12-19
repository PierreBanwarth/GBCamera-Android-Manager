package com.mraulio.gbcameramanager.ui.usbserial;

/**
 * Pure geometry of the scene-profile carousel's magnetic snap, kept free of
 * any Android dependency so the JVM unit tests cover it exactly.
 *
 * The carousel lays its items out on a fixed step ({@code itemStep}) after a
 * leading spacer ({@code leadingInset}); a matching trailing spacer lets the
 * last item reach the center too. An item is "centered" when the middle of
 * the viewport lines up with the middle of the item.
 *
 * The strip holds {@code itemCount} profile items plus one trailing edit
 * item of the same width (the trailing spacer follows it directly, so the
 * edit item sits on the same step grid). Index {@code itemCount} is the
 * edit item: it is a valid resting position, but it never resolves to a
 * profile.
 */
public final class SceneProfileSnapMath {
    private SceneProfileSnapMath() {}

    /**
     * Index of the strip cell whose center is nearest to the viewport center
     * for the given horizontal scroll position, clamped to the strip range
     * (0 .. itemCount, where itemCount is the edit item).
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
        return Math.max(0, Math.min(itemCount, rounded));
    }

    /**
     * Scroll position that puts the item exactly at the viewport center,
     * clamped to the scrollable range (0 .. stripWidth - viewport).
     */
    public static int snapPosition(int index, int viewportWidth, int leadingInset,
                                   int itemWidth, int itemStep, int itemCount) {
        if (itemCount <= 0 || index < 0 || index > itemCount || viewportWidth <= 0) {
            return 0;
        }
        int position = Math.round(leadingInset + index * (float) itemStep
                + itemWidth / 2f - viewportWidth / 2f);
        // Profiles plus the trailing edit item (same width as a profile).
        int stripWidth = 2 * leadingInset + itemCount * itemStep + itemWidth;
        int maxScroll = Math.max(0, stripWidth - viewportWidth);
        return Math.max(0, Math.min(maxScroll, position));
    }
}
