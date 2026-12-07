package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

public final class GallerySwipeFrameLayout extends FrameLayout {
    interface OnSwipeListener {
        void onSwipeLeft();
        void onSwipeRight();
        default void onSwipeMove(float deltaX) { }
        default void onSwipeCancel() { }
    }

    private final int touchSlop;
    private final float swipeThreshold;
    private float downX;
    private float downY;
    private boolean swiping;
    private boolean swipeEnabled = true;
    private OnSwipeListener onSwipeListener;

    public GallerySwipeFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        swipeThreshold = 72f * context.getResources().getDisplayMetrics().density;
    }

    void setOnSwipeListener(OnSwipeListener listener) {
        onSwipeListener = listener;
    }

    void setSwipeEnabled(boolean enabled) {
        if (!enabled && swiping && onSwipeListener != null) onSwipeListener.onSwipeCancel();
        swipeEnabled = enabled;
        swiping = false;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (!swipeEnabled) return false;
        if (swiping) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                swiping = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float deltaX = event.getX() - downX;
                float deltaY = event.getY() - downY;
                if (Math.abs(deltaX) > touchSlop && Math.abs(deltaX) > Math.abs(deltaY)) {
                    swiping = true;
                    return true;
                }
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!swipeEnabled) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                swiping = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float moveX = event.getX() - downX;
                float moveY = event.getY() - downY;
                if (Math.abs(moveX) > touchSlop && Math.abs(moveX) > Math.abs(moveY)) {
                    swiping = true;
                }
                if (swiping && onSwipeListener != null) onSwipeListener.onSwipeMove(moveX);
                break;
            case MotionEvent.ACTION_UP:
                float deltaX = event.getX() - downX;
                if (swiping && Math.abs(deltaX) >= swipeThreshold && onSwipeListener != null) {
                    if (deltaX < 0) onSwipeListener.onSwipeLeft();
                    else onSwipeListener.onSwipeRight();
                } else if (swiping && onSwipeListener != null) {
                    onSwipeListener.onSwipeCancel();
                }
                swiping = false;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (swiping && onSwipeListener != null) onSwipeListener.onSwipeCancel();
                swiping = false;
                break;
        }
        return true;
    }
}
