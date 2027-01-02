package com.mraulio.gbcameramanager.ui.gallery;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import com.mraulio.gbcameramanager.R;

/**
 * Renders and updates the Instagram-style page dots of a swipeable media
 * strip (the community feed's post carousel and the compose dialog's
 * draft strip): small translucent dots, the current page's dot an
 * elongated bright pill. Hidden entirely for single-media content —
 * the rules live in the pure {@link CarouselPages} model.
 */
public final class CarouselDots {

    private final LinearLayout container;
    private final int densityDp;

    public CarouselDots(LinearLayout container) {
        this.container = container;
        this.densityDp = Math.round(container.getResources()
                .getDisplayMetrics().density);
    }

    /**
     * Shows, hides and re-styles the dots for {@code itemCount} pages
     * with {@code selectedPosition} currently shown.
     */
    public void update(int itemCount, int selectedPosition) {
        int dotCount = CarouselPages.dotCount(itemCount);
        container.setVisibility(dotCount > 0 ? View.VISIBLE : View.GONE);
        while (container.getChildCount() > dotCount) {
            container.removeViewAt(container.getChildCount() - 1);
        }
        while (container.getChildCount() < dotCount) {
            container.addView(createDot());
        }
        for (int index = 0; index < dotCount; index++) {
            View dot = container.getChildAt(index);
            boolean active = index == selectedPosition;
            dot.setBackgroundResource(active
                    ? R.drawable.bg_carousel_dot_active : R.drawable.bg_carousel_dot);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) dot.getLayoutParams();
            params.width = active ? 16 * densityDp : 5 * densityDp;
            dot.setLayoutParams(params);
        }
    }

    private View createDot() {
        View dot = new View(container.getContext());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                5 * densityDp, 5 * densityDp);
        params.gravity = Gravity.CENTER_VERTICAL;
        params.setMargins(3 * densityDp, 0, 3 * densityDp, 0);
        dot.setLayoutParams(params);
        return dot;
    }
}
