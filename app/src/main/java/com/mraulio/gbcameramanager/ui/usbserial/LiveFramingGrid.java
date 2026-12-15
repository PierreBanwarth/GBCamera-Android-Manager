package com.mraulio.gbcameramanager.ui.usbserial;

import androidx.media3.common.util.UnstableApi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;

@UnstableApi
public final class LiveFramingGrid extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean gridLinesVisible = true;

    public LiveFramingGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setColor(0x99ffffff);
        paint.setStrokeWidth(getResources().getDisplayMetrics().density);
        markerPaint.setColor(0xE6FFFFFF);
        markerPaint.setStyle(Paint.Style.FILL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * Toggles the rule-of-thirds lines. The top-edge marker always stays:
     * a screenshot shows which way the incoming content points.
     */
    public void setGridLinesVisible(boolean visible) {
        if (visible == gridLinesVisible) return;
        gridLinesVisible = visible;
        invalidate();
    }

    public boolean isGridLinesVisible() {
        return gridLinesVisible;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float frameWidth = GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH;
        float frameHeight = GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT;
        float scale = LivePreviewDrawable.fitScale(getWidth(), getHeight(),
                GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH, GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT);
        canvas.save();
        float width = frameWidth * scale;
        float height = frameHeight * scale;
        float left = (getWidth() - width) / 2f;
        float top = (getHeight() - height) / 2f;
        if (gridLinesVisible) {
            for (int i = 1; i < 3; i++) {
                float x = left + width * i / 3;
                float y = top + height * i / 3;
                canvas.drawLine(x, top, x, top + height, paint);
                canvas.drawLine(left, y, left + width, y, paint);
            }
        }
        float markerSize = Math.max(6f, height / 24f);
        float centerX = left + width / 2f;
        Path marker = new Path();
        marker.moveTo(centerX, top + markerSize);
        marker.lineTo(centerX - markerSize, top + markerSize * 2.5f);
        marker.lineTo(centerX + markerSize, top + markerSize * 2.5f);
        marker.close();
        canvas.drawPath(marker, markerPaint);
        canvas.restore();
    }
}
