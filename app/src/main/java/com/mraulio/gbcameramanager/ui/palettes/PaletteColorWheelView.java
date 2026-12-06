package com.mraulio.gbcameramanager.ui.palettes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public final class PaletteColorWheelView extends View {
    public interface OnSectorClickListener {
        void onSectorClick(int index);
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint separatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF swatchBounds = new RectF();
    private final RectF selectedBounds = new RectF();
    private final int[] colors = {Color.BLACK, Color.DKGRAY, Color.LTGRAY, Color.WHITE};
    private OnSectorClickListener listener;
    private int selectedIndex = -1;
    private float centerX;
    private float centerY;

    public PaletteColorWheelView(Context context) {
        this(context, null);
    }

    public PaletteColorWheelView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PaletteColorWheelView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        separatorPaint.setColor(Color.WHITE);
        separatorPaint.setStrokeWidth(dp(2));
        separatorPaint.setStyle(Paint.Style.STROKE);
        selectionPaint.setColor(Color.WHITE);
        selectionPaint.setStrokeWidth(dp(4));
        selectionPaint.setStyle(Paint.Style.STROKE);
        setClickable(true);
    }

    public void setPaletteColors(int[] paletteColors) {
        if (paletteColors == null || paletteColors.length < 4) return;
        System.arraycopy(paletteColors, 0, colors, 0, 4);
        invalidate();
    }

    public void setOnSectorClickListener(OnSectorClickListener listener) {
        this.listener = listener;
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.max(0, Math.min(getWidth(), getHeight()) - dp(4));
        float left = (getWidth() - size) / 2f;
        float top = (getHeight() - size) / 2f;
        float half = size / 2f;
        centerX = left + half;
        centerY = top + half;
        swatchBounds.set(left, top, left + size, top + size);

        for (int index = 0; index < 4; index++) {
            float cellLeft = left + (index % 2) * half;
            float cellTop = top + (index / 2) * half;
            fillPaint.setColor(colors[index]);
            canvas.drawRect(cellLeft, cellTop, cellLeft + half, cellTop + half, fillPaint);
        }

        canvas.drawRect(swatchBounds, separatorPaint);
        canvas.drawLine(centerX, top, centerX, top + size, separatorPaint);
        canvas.drawLine(left, centerY, left + size, centerY, separatorPaint);

        if (selectedIndex >= 0) {
            float inset = dp(4);
            float cellLeft = left + (selectedIndex % 2) * half;
            float cellTop = top + (selectedIndex / 2) * half;
            selectedBounds.set(cellLeft + inset, cellTop + inset,
                    cellLeft + half - inset, cellTop + half - inset);
            canvas.drawRect(selectedBounds, selectionPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
                if (!swatchBounds.contains(event.getX(), event.getY())) return false;
                selectedIndex = (event.getY() >= centerY ? 2 : 0)
                    + (event.getX() >= centerX ? 1 : 0);
            invalidate();
            return performClick();
        }
        return event.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (listener != null && selectedIndex >= 0) {
            listener.onSectorClick(selectedIndex);
        }
        return true;
    }
}