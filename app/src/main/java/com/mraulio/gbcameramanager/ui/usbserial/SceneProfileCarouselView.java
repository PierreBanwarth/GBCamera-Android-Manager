package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact magnetic scene-profile selector for the top of the live view
 * (owner's request: the profile name is the only information shown, so the
 * strip stays a fine, glanceable row). Pattern follows
 * {@link com.mraulio.gbcameramanager.ui.palettes.PaletteCarouselView}
 * (HorizontalScrollView + programmatic strip), with a magnetic snap added:
 *
 * <ul>
 * <li>the centered item is the selected one (scale + alpha + accent color);
 * <li>a fixed small marker under the strip points at it;
 * <li>nothing happens while the strip moves — the listener fires only when
 *     the scroll has settled on a snap position ("settle"), which debounces
 *     the profile application away from the fling;
 * <li>a tap on an off-center item recentres it (the settle then applies);
 * <li>the watcher parks itself once the strip has settled (no idle polling)
 *     and restarts on touch or programmatic moves;
 * <li>the last item is a small edit button that opens the profile manager
 *     page through {@link OnSceneProfileListener#onEditRequested()}; it is a
 *     valid resting position but applies no profile.
 * </ul>
 *
 * The settle geometry lives in {@link SceneProfileSnapMath} (pure, JVM-tested).
 */
public final class SceneProfileCarouselView extends HorizontalScrollView {

    /** One selectable strip entry: profile id, display name, built-in flag. */
    public static final class SceneItem {
        public final String id;
        public final String name;
        public final boolean builtin;

        public SceneItem(String id, String name, boolean builtin) {
            this.id = id;
            this.name = name;
            this.builtin = builtin;
        }
    }

    /** Settle and edit callbacks; both run on the UI thread. */
    public interface OnSceneProfileListener {
        /** Fired once when the strip settles on a newly centered item. */
        void onProfileSettled(String profileId);

        /** Fired when the trailing edit item is tapped. */
        void onEditRequested();
    }

    private static final int ITEM_WIDTH_DP = 92;
    private static final int ITEM_SPACING_DP = 8;
    private static final int FRAME_DELAY_MS = 32;

    private final LinearLayout strip = new LinearLayout(getContext());
    private final Space leadingSpacer = new Space(getContext());
    private final Space trailingSpacer = new Space(getContext());
    private final List<TextView> itemViews = new ArrayList<>();
    private final List<SceneItem> items = new ArrayList<>();
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Not final: assigned in initialize(), which every constructor calls.
    private int itemWidth;
    private int itemStep;
    private OnSceneProfileListener listener;
    private boolean touching;
    private int lastObservedScroll = -1;
    private int lastSettledIndex = -1;
    private int centeredIndex = -1;
    private int selectedAccentColor;
    private int idleTextColor;

    /** Watches the scroll and ends every movement on a snap position. */
    private final Runnable settleWatcher = new Runnable() {
        @Override
        public void run() {
            if (!isAttachedToWindow() || items.isEmpty()) {
                // Detached or empty strip: nothing to watch; stay parked.
                return;
            }
            if (touching) {
                // Finger down: follow the drag live, never settle or apply.
                lastObservedScroll = -1;
                updateHighlight(getScrollX());
                postDelayed(this, FRAME_DELAY_MS);
                return;
            }
            int scrollX = getScrollX();
            if (scrollX != lastObservedScroll) {
                // Still gliding (drag release, fling or snap animation).
                lastObservedScroll = scrollX;
                updateHighlight(scrollX);
                postDelayed(this, FRAME_DELAY_MS);
                return;
            }
            int index = SceneProfileSnapMath.nearestIndex(scrollX, getWidth(),
                    leadingSpacerWidth(), itemWidth, itemStep, items.size());
            int target = SceneProfileSnapMath.snapPosition(index, getWidth(),
                    leadingSpacerWidth(), itemWidth, itemStep, items.size());
            if (scrollX != target) {
                // Magnetic snap: end the glide on the nearest item center.
                smoothScrollTo(target, 0);
                lastObservedScroll = -1;
                postDelayed(this, FRAME_DELAY_MS);
                return;
            }
            // Settled: refresh the highlight, report a newly centered
            // profile (the edit item applies nothing), then park until
            // the next touch or programmatic move restarts the watcher.
            updateHighlight(scrollX);
            if (index != lastSettledIndex) {
                lastSettledIndex = index;
                if (listener != null && index < items.size()) {
                    listener.onProfileSettled(items.get(index).id);
                }
            }
        }
    };

    /**
     * (Re)starts the settle watcher: on attachment, on touch-down and before
     * every programmatic move. The watcher parks itself once the strip has
     * settled, so an idle strip costs no handler wake-ups.
     */
    private void startSettleWatcher() {
        removeCallbacks(settleWatcher);
        post(settleWatcher);
    }

    public SceneProfileCarouselView(Context context) {
        super(context);
        initialize();
    }

    public SceneProfileCarouselView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public SceneProfileCarouselView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        itemWidth = dp(ITEM_WIDTH_DP);
        itemStep = itemWidth + dp(ITEM_SPACING_DP);
        selectedAccentColor = getContext().getColor(R.color.selection_teal);
        idleTextColor = 0xFFFFFFFF;
        markerPaint.setColor(selectedAccentColor);
        setFillViewport(false);
        setClipToPadding(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        addView(strip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Both spacers grow to half the viewport so the first and last items
        // can reach the center; sized in onSizeChanged.
        strip.addView(leadingSpacer, new LinearLayout.LayoutParams(0, 1));
        strip.addView(trailingSpacer, new LinearLayout.LayoutParams(0, 1));
    }

    /**
     * Rebuilds the strip: built-ins then customs in the given order, then the
     * trailing edit item. The item matching {@code selectedId} starts centered
     * (first item when null); its settle is NOT reported — the caller already
     * has that profile applied.
     */
    public void setProfiles(List<SceneItem> newItems, String selectedId,
                            OnSceneProfileListener sceneListener) {
        this.listener = sceneListener;
        items.clear();
        itemViews.clear();
        strip.removeAllViews();
        strip.addView(leadingSpacer, new LinearLayout.LayoutParams(0, 1));
        if (newItems != null) {
            for (SceneItem item : newItems) {
                items.add(item);
                strip.addView(createNameItem(item), new LinearLayout.LayoutParams(
                        itemWidth, ViewGroup.LayoutParams.MATCH_PARENT));
                // Spacing between items: the step is width + margin.
                LinearLayout.LayoutParams params =
                        (LinearLayout.LayoutParams) strip.getChildAt(strip.getChildCount() - 1).getLayoutParams();
                params.setMarginEnd(dp(ITEM_SPACING_DP));
            }
        }
        strip.addView(createEditItem(), new LinearLayout.LayoutParams(
                itemWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        strip.addView(trailingSpacer, new LinearLayout.LayoutParams(0, 1));

        int unresolvedIndex = indexFor(selectedId);
        final int initialIndex = unresolvedIndex < 0 ? 0 : unresolvedIndex;
        lastSettledIndex = initialIndex;
        centeredIndex = initialIndex;
        post(() -> {
            if (getWidth() > 0 && !items.isEmpty()) {
                sizeSpacers();
                scrollTo(SceneProfileSnapMath.snapPosition(initialIndex, getWidth(),
                        leadingSpacerWidth(), itemWidth, itemStep, items.size()), 0);
                updateHighlight(getScrollX());
            }
        });
    }

    /** Recentres the profile programmatically (tests, restore paths). */
    public void selectProfile(String profileId) {
        int index = indexFor(profileId);
        if (index < 0 || getWidth() <= 0) {
            return;
        }
        startSettleWatcher();
        smoothScrollTo(SceneProfileSnapMath.snapPosition(index, getWidth(),
                leadingSpacerWidth(), itemWidth, itemStep, items.size()), 0);
    }

    /** The currently centered profile id, or null when the strip is empty. */
    public String getCenteredProfileId() {
        return centeredIndex >= 0 && centeredIndex < items.size()
                ? items.get(centeredIndex).id : null;
    }

    private int indexFor(String profileId) {
        if (profileId == null) {
            return -1;
        }
        for (int index = 0; index < items.size(); index++) {
            if (profileId.equals(items.get(index).id)) {
                return index;
            }
        }
        return -1;
    }

    /** Name-only item (owner's request: no summary, no badges). */
    private TextView createNameItem(SceneItem item) {
        TextView text = new TextView(getContext());
        text.setText(item.name);
        text.setMaxLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setGravity(Gravity.CENTER);
        text.setTextColor(idleTextColor);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
        text.setPadding(dp(4), 0, dp(4), 0);
        text.setClickable(true);
        text.setContentDescription(item.name);
        text.setOnClickListener(view -> {
            int index = indexFor(item.id);
            int centered = SceneProfileSnapMath.nearestIndex(getScrollX(), getWidth(),
                    leadingSpacerWidth(), itemWidth, itemStep, items.size());
            if (index >= 0 && index != centered) {
                // A tap on an off-center item just recentres it; the settle
                // applies the profile through the normal path.
                startSettleWatcher();
                smoothScrollTo(SceneProfileSnapMath.snapPosition(index, getWidth(),
                        leadingSpacerWidth(), itemWidth, itemStep, items.size()), 0);
            }
        });
        itemViews.add(text);
        return text;
    }

    /** Trailing edit item: a small button that opens the manager page. */
    private View createEditItem() {
        ImageView edit = new ImageView(getContext());
        Drawable icon = getContext().getDrawable(R.drawable.ic_edit);
        edit.setImageDrawable(icon);
        edit.setPadding(dp(24), dp(12), dp(24), dp(12));
        edit.setScaleType(ImageView.ScaleType.FIT_CENTER);
        edit.setAlpha(0.75f);
        edit.setClickable(true);
        edit.setContentDescription(getContext().getString(R.string.live_camera_profile_manage));
        edit.setOnClickListener(view -> {
            if (listener != null) {
                listener.onEditRequested();
            }
        });
        return edit;
    }

    private void sizeSpacers() {
        int half = Math.max(0, getWidth() / 2);
        leadingSpacer.setLayoutParams(new LinearLayout.LayoutParams(half, 1));
        trailingSpacer.setLayoutParams(new LinearLayout.LayoutParams(half, 1));
    }

    private int leadingSpacerWidth() {
        return Math.max(0, leadingSpacer.getLayoutParams().width);
    }

    /** Continuous feedback: the item nearest the center grows and colors up. */
    private void updateHighlight(int scrollX) {
        int count = items.size();
        if (count == 0) {
            return;
        }
        float viewportCenter = scrollX + getWidth() / 2f;
        float firstCenter = leadingSpacerWidth() + itemWidth / 2f;
        float exactIndex = (viewportCenter - firstCenter) / itemStep;
        centeredIndex = Math.max(0, Math.min(count - 1, Math.round(exactIndex)));
        for (int index = 0; index < itemViews.size(); index++) {
            TextView view = itemViews.get(index);
            float distance = Math.min(1f, Math.abs(exactIndex - index));
            float focus = 1f - distance;
            view.setScaleX(1f + 0.10f * focus);
            view.setScaleY(1f + 0.10f * focus);
            view.setAlpha(0.55f + 0.45f * focus);
            view.setTextColor(distance < 0.5f ? selectedAccentColor : idleTextColor);
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width > 0 && !items.isEmpty()) {
            // Rotation/reflow: keep the centered item centered. The spacers
            // change with the viewport, so the snap positions shift; jumping
            // straight to the equivalent position avoids a settle report.
            int keepIndex = centeredIndex >= 0 ? centeredIndex : 0;
            sizeSpacers();
            scrollTo(SceneProfileSnapMath.snapPosition(keepIndex, width,
                    leadingSpacerWidth(), itemWidth, itemStep, items.size()), 0);
            updateHighlight(getScrollX());
            lastObservedScroll = -1;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startSettleWatcher();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(settleWatcher);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (isAttachedToWindow() && !items.isEmpty()) {
            // Every movement source restarts the parked watcher: a drag that
            // starts on a child view never reaches onTouchEvent, but every
            // drag, fling and programmatic scroll passes through here. The
            // watcher parks itself again once the strip settles.
            startSettleWatcher();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        boolean intercepted = super.onInterceptTouchEvent(event);
        // A touch that starts on an item or the edit button is consumed by
        // the child: the strip then steals the stream mid-drag and
        // onTouchEvent never sees that ACTION_DOWN. onInterceptTouchEvent is
        // called for every event of every stream, so the touching flag is
        // tracked here to stay accurate for child-started drags too.
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                lastObservedScroll = -1;
                break;
            default:
                break;
        }
        return intercepted;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                startSettleWatcher();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                lastObservedScroll = -1;
                break;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    /** Fixed central marker (a small line) under the active item. */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        float markerWidth = dp(22);
        float markerHeight = dp(3);
        float left = getWidth() / 2f - markerWidth / 2f;
        float top = getHeight() - markerHeight - dp(3);
        canvas.drawRoundRect(left, top, left + markerWidth, top + markerHeight,
                markerHeight / 2f, markerHeight / 2f, markerPaint);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
