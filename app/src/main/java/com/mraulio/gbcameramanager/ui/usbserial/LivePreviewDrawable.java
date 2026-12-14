package com.mraulio.gbcameramanager.ui.usbserial;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Continues an interrupted fade from the image actually displayed. */
final class LivePreviewDrawable extends Drawable {
    interface Clock {
        long uptimeMillis();
    }

    private static final long FADE_MS = 200;
    private static final long FRAME_INTERVAL_MS = 16;
    private final Paint paint = new Paint();
    private final Clock clock;
    private final Runnable nextFrame = this::invalidateSelf;
    private Bitmap previous;
    private Bitmap target;
    private Bitmap bufferA;
    private Bitmap bufferB;
    private Canvas canvasA;
    private Canvas canvasB;
    private long startedMs;
    private boolean fading;
    private int rotationDegrees;

    LivePreviewDrawable() {
        this(SystemClock::uptimeMillis);
    }

    LivePreviewDrawable(Clock clock) {
        this.clock = clock;
        paint.setFilterBitmap(false);
    }

    /** Viewfinder rotation in degrees (multiple of 90, clockwise on screen). */
    void setRotationDegrees(int degrees) {
        int normalized = ((degrees % 360) + 360) % 360;
        if (normalized == rotationDegrees) return;
        rotationDegrees = normalized;
        invalidateSelf();
    }

    /**
     * Scale fitting the (rotated) frame inside a view of the given size: the
     * frame swaps its dimensions for quarter-turn rotations.
     */
    static float fitScale(int viewWidth, int viewHeight, int frameWidth, int frameHeight, int rotationDegrees) {
        float width = rotationDegrees % 180 == 0 ? frameWidth : frameHeight;
        float height = rotationDegrees % 180 == 0 ? frameHeight : frameWidth;
        return Math.min(viewWidth / width, viewHeight / height);
    }

    void setFrame(@NonNull Bitmap frame, boolean blend) {
        long now = clock.uptimeMillis();
        unscheduleSelf(nextFrame);
        if (!blend || target == null || target.getWidth() != frame.getWidth()
                || target.getHeight() != frame.getHeight()) {
            previous = null;
            target = frame;
            fading = false;
        } else {
            if (fading && now - startedMs < FADE_MS) {
                Bitmap snapshot = snapshotBuffer(frame.getWidth(), frame.getHeight());
                drawFrames(snapshot == bufferA ? canvasA : canvasB, now);
                previous = snapshot;
            } else {
                previous = target;
            }
            target = frame;
            startedMs = now;
            fading = true;
        }
        invalidateSelf();
    }

    private Bitmap snapshotBuffer(int width, int height) {
        if (bufferA == null || bufferA.getWidth() != width || bufferA.getHeight() != height) {
            bufferA = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bufferB = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvasA = new Canvas(bufferA);
            canvasB = new Canvas(bufferB);
        }
        return previous == bufferA ? bufferB : bufferA;
    }

    private int alpha(long now) {
        return (int) (Math.max(0, Math.min(FADE_MS, now - startedMs)) * 255 / FADE_MS);
    }

    private void drawFrames(Canvas canvas, long now) {
        paint.setAlpha(255);
        canvas.drawBitmap(previous, 0, 0, paint);
        paint.setAlpha(alpha(now));
        canvas.drawBitmap(target, 0, 0, paint);
        paint.setAlpha(255);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (target == null) return;
        long now = clock.uptimeMillis();
        canvas.save();
        float scale = fitScale(getBounds().width(), getBounds().height(),
                target.getWidth(), target.getHeight(), rotationDegrees);
        float centerX = getBounds().exactCenterX();
        float centerY = getBounds().exactCenterY();
        canvas.rotate(rotationDegrees, centerX, centerY);
        canvas.translate(centerX - target.getWidth() * scale / 2f,
                centerY - target.getHeight() * scale / 2f);
        canvas.scale(scale, scale);
        if (fading && now - startedMs < FADE_MS) {
            drawFrames(canvas, now);
            scheduleSelf(nextFrame, now + FRAME_INTERVAL_MS);
        } else {
            fading = false;
            previous = null;
            paint.setAlpha(255);
            canvas.drawBitmap(target, 0, 0, paint);
        }
        canvas.restore();
    }

    @Override
    public int getIntrinsicWidth() {
        int width = target == null ? 128 : target.getWidth();
        return rotationDegrees % 180 == 0 ? width : (target == null ? 112 : target.getHeight());
    }

    @Override
    public int getIntrinsicHeight() {
        int height = target == null ? 112 : target.getHeight();
        return rotationDegrees % 180 == 0 ? height : (target == null ? 128 : target.getWidth());
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(@Nullable ColorFilter colorFilter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
