package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;

/**
 * Gesture layer of the live preview. Two gestures:
 * <ul>
 * <li>A fixed-size spot-metering circle, centered until dragged with a
 * thumb. While it has not been moved the auto exposure keeps its
 * whole-frame default lighting; once moved, the tone balance meters the
 * zone under the circle so that zone keeps its detail.</li>
 * <li>A pinch anywhere zooms the phone camera; a zoom badge shows the
 * current ratio while pinching. A double-tap on the circle recentres it
 * (default lighting); a double-tap elsewhere resets the zoom to 1x.</li>
 * </ul>
 * The layer consumes every touch: the preview has no other touch
 * consumers, and the settings sheet sits above it in the z-order, so its
 * controls keep receiving their taps.
 */
public final class LiveMeteringCircleView extends View {
    /** Circle radius, fixed on every device and independent of the preview size. */
    private static final int RADIUS_DP = 40;
    /** Extra grab distance around the circle, so a thumb does not have to land inside it. */
    private static final int GRAB_SLOP_DP = 18;
    private static final long DOUBLE_TAP_MS = 350;
    /** How long the zoom badge stays visible after the last pinch frame. */
    private static final long ZOOM_BADGE_MS = 900;
    /** Largest zoom the gesture accepts even when the sensor allows more. */
    private static final float MAX_GESTURE_ZOOM = 12f;

    public interface OnMeteringListener {
        /** Called after a drag ended or a double-tap reset the circle. */
        void onMeteringChanged(boolean active);
    }

    public interface OnZoomListener {
        /** Called on every pinch frame with the freshly clamped ratio. */
        void onZoomChanged(float ratio);

        /** Called once when the pinch ends; persist and report here. */
        void onZoomFinished(float ratio);
    }

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius = dp(RADIUS_DP);
    private final float grabSlop = dp(GRAB_SLOP_DP);
    /** Circle centre in view coordinates; recentred at every layout until moved. */
    private volatile float circleX = Float.NaN;
    private volatile float circleY = Float.NaN;
    /** True once the user has dragged the circle away from the centre. */
    private volatile boolean active;
    private boolean dragging;
    private boolean dragMoved;
    /** Current zoom ratio shown by the badge and reported to the camera. */
    private volatile float zoomRatio = 1f;
    /** Largest ratio the pinch may request, from the camera sensor. */
    private volatile float maxZoom = MAX_GESTURE_ZOOM;
    private long showZoomBadgeUntilMs;
    private float lastTapX;
    private float lastTapY;
    private long lastTapUpMs;
    private boolean lastTapOnCircle;
    private OnMeteringListener meteringListener;
    private OnZoomListener zoomListener;
    private final ScaleGestureDetector scaleDetector;

    public LiveMeteringCircleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        ring.setColor(0xCCFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * density);
        outline.setColor(0x66000000);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(4 * density);
        badgeBackground.setColor(0xAA000000);
        badgeText.setColor(0xFFFFFFFF);
        badgeText.setTextSize(13 * density);
        badgeText.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(true);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                applyZoomRatio(zoomRatio * detector.getScaleFactor());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                // The pinch ended: report the final ratio for persistence and telemetry.
                notifyZoomFinished();
            }
        });
    }

    public void setOnMeteringListener(OnMeteringListener listener) {
        this.meteringListener = listener;
    }

    public void setOnZoomListener(OnZoomListener listener) {
        this.zoomListener = listener;
    }

    /** Largest ratio the pinch may request; the fragment passes the sensor's maximum. */
    public void setMaxZoom(float maxZoom) {
        this.maxZoom = Math.max(1f, Math.min(MAX_GESTURE_ZOOM, maxZoom));
    }

    /** Restores a zoom ratio (e.g. the persisted one) without firing the listeners. */
    public void setZoomRatio(float ratio) {
        zoomRatio = clampZoom(ratio);
    }

    public float getZoomRatio() {
        return zoomRatio;
    }

    /** Recentres the circle and returns to the default whole-frame lighting. */
    public void reset() {
        active = false;
        circleX = Float.NaN;
        circleY = Float.NaN;
        invalidate();
    }

    /** Resets the zoom to 1x and hides the badge; does not fire the listeners. */
    public void resetZoom() {
        zoomRatio = 1f;
        showZoomBadgeUntilMs = 0;
        invalidate();
    }

    /**
     * Tile window the auto exposure meters, or null while the circle has
     * not been moved (default lighting). Read from the live camera thread,
     * so it only touches the volatile position fields.
     */
    public GBxCartCommands.LiveMeteringWindow getMeteringWindow() {
        if (!active) return null;
        float x = circleX;
        float y = circleY;
        if (Float.isNaN(x) || Float.isNaN(y)) return null;
        return windowFor(getWidth(), getHeight(), x, y, radius);
    }

    /**
     * Tile window covered by a circle at the given position, in frame
     * coordinates through the same fit as the preview. Static and pure so
     * the mapping is unit-testable without a device.
     */
    static GBxCartCommands.LiveMeteringWindow windowFor(int viewWidth, int viewHeight,
                                                        float circleX, float circleY, float radiusPx) {
        if (viewWidth <= 0 || viewHeight <= 0 || radiusPx <= 0f) return null;
        float scale = LivePreviewDrawable.fitScale(viewWidth, viewHeight,
                GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH, GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT);
        if (scale <= 0f) return null;
        float left = (viewWidth - GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH * scale) / 2f;
        float top = (viewHeight - GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT * scale) / 2f;
        float frameX = (circleX - left) / scale;
        float frameY = (circleY - top) / scale;
        float frameRadius = radiusPx / scale;
        int firstColumn = clampTile((int) Math.floor((frameX - frameRadius) / 8f), 15);
        int lastColumn = clampTile((int) Math.floor((frameX + frameRadius) / 8f), 15);
        int firstRow = clampTile((int) Math.floor((frameY - frameRadius) / 8f), 13);
        int lastRow = clampTile((int) Math.floor((frameY + frameRadius) / 8f), 13);
        // The circle can hang over the frame edge after a drag: keep at least
        // the tile under the centre.
        int centreColumn = clampTile((int) (frameX / 8f), 15);
        int centreRow = clampTile((int) (frameY / 8f), 13);
        if (lastColumn < firstColumn) firstColumn = lastColumn = centreColumn;
        if (lastRow < firstRow) firstRow = lastRow = centreRow;
        return new GBxCartCommands.LiveMeteringWindow(firstColumn, lastColumn, firstRow, lastRow);
    }

    private static int clampTile(int tile, int max) {
        return Math.max(0, Math.min(max, tile));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (Float.isNaN(circleX) || Float.isNaN(circleY)) {
            circleX = getWidth() / 2f;
            circleY = getHeight() / 2f;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // The pinch runs first: a second finger landing mid-drag switches from
        // moving the circle to zooming, and the drag is abandoned.
        scaleDetector.onTouchEvent(event);
        if (scaleDetector.isInProgress()) {
            dragging = false;
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = isWithinGrab(event.getX(), event.getY());
                dragMoved = false;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return true;
                float half = radius;
                circleX = Math.max(half, Math.min(getWidth() - half, event.getX()));
                circleY = Math.max(half, Math.min(getHeight() - half, event.getY()));
                active = true;
                dragMoved = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean wasDragging = dragging;
                boolean moved = dragMoved;
                dragging = false;
                dragMoved = false;
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (wasDragging && !moved && handleTap(event.getX(), event.getY())) {
                        return true;
                    }
                    if (wasDragging && moved) notifyMeteringChanged();
                }
                return true;
            default:
                return true;
        }
    }

    /**
     * Double-tap dispatch: on the circle it recentres the metering (default
     * lighting); anywhere else it resets the zoom to 1x.
     */
    private boolean handleTap(float x, float y) {
        boolean onCircle = isWithinGrab(x, y);
        boolean doubleTap = onCircle == lastTapOnCircle
                && System.currentTimeMillis() - lastTapUpMs <= DOUBLE_TAP_MS
                && Math.abs(x - lastTapX) < grabSlop && Math.abs(y - lastTapY) < grabSlop;
        lastTapX = x;
        lastTapY = y;
        lastTapUpMs = System.currentTimeMillis();
        lastTapOnCircle = onCircle;
        if (!doubleTap) return false;
        if (onCircle) {
            reset();
            notifyMeteringChanged();
        } else {
            applyZoomRatio(1f);
            notifyZoomFinished();
        }
        return true;
    }

    private void applyZoomRatio(float ratio) {
        float clamped = clampZoom(ratio);
        if (Math.abs(clamped - zoomRatio) < 0.01f) return;
        zoomRatio = clamped;
        showZoomBadgeUntilMs = System.currentTimeMillis() + ZOOM_BADGE_MS;
        if (zoomListener != null) zoomListener.onZoomChanged(zoomRatio);
        invalidate();
    }

    private float clampZoom(float ratio) {
        return Math.max(1f, Math.min(maxZoom, ratio));
    }

    private boolean isWithinGrab(float x, float y) {
        float dx = x - circleX;
        float dy = y - circleY;
        float reach = radius + grabSlop;
        return dx * dx + dy * dy <= reach * reach;
    }

    private void notifyMeteringChanged() {
        if (meteringListener != null) meteringListener.onMeteringChanged(active);
    }

    private void notifyZoomFinished() {
        if (zoomListener != null) zoomListener.onZoomFinished(zoomRatio);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = circleX;
        float y = circleY;
        if (!Float.isNaN(x) && !Float.isNaN(y)) {
            ring.setAlpha(active ? 204 : 110);
            canvas.drawCircle(x, y, radius, outline);
            canvas.drawCircle(x, y, radius, ring);
        }
        long remaining = showZoomBadgeUntilMs - System.currentTimeMillis();
        if (remaining > 0 && zoomRatio > 1.001f) {
            String label = String.format(java.util.Locale.ROOT, "%.1fx", zoomRatio);
            Rect textBounds = new Rect();
            badgeText.getTextBounds(label, 0, label.length(), textBounds);
            float pad = 6 * getResources().getDisplayMetrics().density;
            float textWidth = Math.max(textBounds.width(), badgeText.measureText(label));
            float badgeWidth = textWidth + 2 * pad;
            float badgeHeight = textBounds.height() + 2 * pad;
            float badgeLeft = (getWidth() - badgeWidth) / 2f;
            float badgeTop = Math.max(0, getHeight() / 8f);
            int alpha = remaining > 300 ? 255 : (int) (remaining * 255 / 300);
            badgeBackground.setAlpha(alpha * 170 / 255);
            badgeText.setAlpha(alpha);
            canvas.drawRoundRect(badgeLeft, badgeTop, badgeLeft + badgeWidth, badgeTop + badgeHeight,
                    badgeHeight / 2f, badgeHeight / 2f, badgeBackground);
            canvas.drawText(label, getWidth() / 2f,
                    badgeTop + badgeHeight / 2f + textBounds.height() / 2f, badgeText);
            if (remaining > 0) {
                postInvalidateOnAnimation();
            }
        }
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
