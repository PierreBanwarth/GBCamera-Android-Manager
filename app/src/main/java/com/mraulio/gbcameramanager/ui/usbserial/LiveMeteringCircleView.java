package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;

/**
 * Spot-metering circle of the live preview: a fixed-size circle, centered
 * until the user drags it with a thumb. While it has not been moved the
 * auto exposure keeps its whole-frame default lighting; once moved, the
 * tone balance meters the zone under the circle so that zone keeps its
 * detail. A double-tap recentres the circle and returns to the default
 * lighting.
 */
public final class LiveMeteringCircleView extends View {
    /** Circle radius, fixed on every device and independent of the preview size. */
    private static final int RADIUS_DP = 40;
    /** Extra grab distance around the circle, so a thumb does not have to land inside it. */
    private static final int GRAB_SLOP_DP = 18;
    private static final long DOUBLE_TAP_MS = 350;

    public interface OnMeteringListener {
        /** Called after a drag ended or a double-tap reset the circle. */
        void onMeteringChanged(boolean active);
    }

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius = dp(RADIUS_DP);
    private final float grabSlop = dp(GRAB_SLOP_DP);
    /** Circle centre in view coordinates; recentred at every layout until moved. */
    private volatile float circleX = Float.NaN;
    private volatile float circleY = Float.NaN;
    /** True once the user has dragged the circle away from the centre. */
    private volatile boolean active;
    private boolean dragging;
    private float lastDownX;
    private float lastDownY;
    private long lastDownUpMs;
    private OnMeteringListener listener;

    public LiveMeteringCircleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        ring.setColor(0xCCFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * density);
        outline.setColor(0x66000000);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(4 * density);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(true);
    }

    public void setOnMeteringListener(OnMeteringListener listener) {
        this.listener = listener;
    }

    /** Recentres the circle and returns to the default whole-frame lighting. */
    public void reset() {
        active = false;
        circleX = Float.NaN;
        circleY = Float.NaN;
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
        float scale = LivePreviewDrawable.fitScale(getWidth(), getHeight(),
                GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH, GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT);
        if (scale <= 0f) return null;
        float contentWidth = GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH * scale;
        float contentHeight = GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT * scale;
        float left = (getWidth() - contentWidth) / 2f;
        float top = (getHeight() - contentHeight) / 2f;
        float frameX = (x - left) / scale;
        float frameY = (y - top) / scale;
        float frameRadius = radius / scale;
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
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastDownX = event.getX();
                lastDownY = event.getY();
                dragging = isWithinGrab(lastDownX, lastDownY);
                if (dragging) {
                    // Only claimed once the touch lands on the circle, so taps
                    // on the preview and the settings sheet pass through.
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return dragging;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                float half = radius;
                circleX = Math.max(half, Math.min(getWidth() - half, event.getX()));
                circleY = Math.max(half, Math.min(getHeight() - half, event.getY()));
                active = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                if (event.getActionMasked() == MotionEvent.ACTION_UP
                        && isWithinGrab(event.getX(), event.getY())
                        && System.currentTimeMillis() - lastDownUpMs <= DOUBLE_TAP_MS) {
                    // Double-tap on the circle: back to centre and default lighting.
                    reset();
                    notifyChanged();
                } else {
                    notifyChanged();
                }
                lastDownUpMs = System.currentTimeMillis();
                return true;
            default:
                return false;
        }
    }

    private boolean isWithinGrab(float x, float y) {
        float dx = x - circleX;
        float dy = y - circleY;
        float reach = radius + grabSlop;
        return dx * dx + dy * dy <= reach * reach;
    }

    private void notifyChanged() {
        if (listener != null) listener.onMeteringChanged(active);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = circleX;
        float y = circleY;
        if (Float.isNaN(x) || Float.isNaN(y)) return;
        ring.setAlpha(active ? 204 : 110);
        canvas.drawCircle(x, y, radius, outline);
        canvas.drawCircle(x, y, radius, ring);
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
