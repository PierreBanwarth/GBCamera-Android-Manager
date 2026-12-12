package com.mraulio.gbcameramanager.ui.usbserial;

import androidx.media3.common.util.UnstableApi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;

@UnstableApi
public final class LiveFramingGrid extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public LiveFramingGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setColor(0x99ffffff);
        paint.setStrokeWidth(getResources().getDisplayMetrics().density);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH;
        float height = GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT;
        float scale = Math.min(getWidth() / width, getHeight() / height);
        width *= scale;
        height *= scale;
        float left = (getWidth() - width) / 2;
        float top = (getHeight() - height) / 2;
        for (int i = 1; i < 3; i++) {
            float x = left + width * i / 3;
            float y = top + height * i / 3;
            canvas.drawLine(x, top, x, top + height, paint);
            canvas.drawLine(left, y, left + width, y, paint);
        }
    }
}
