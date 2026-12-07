package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.R;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class GallerySwipeFrameLayoutTest {
    @Test
    public void videoIsCenteredInViewer() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    R.style.Theme_GBCameraManager_NoActionBar);
            View viewer = LayoutInflater.from(context).inflate(R.layout.gallery_media_viewer, null);
            VideoView video = viewer.findViewById(R.id.galleryViewerVideo);
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) video.getLayoutParams();
            assertEquals(Gravity.CENTER, params.gravity);
            assertEquals(View.VISIBLE, viewer.findViewById(R.id.btnGalleryViewerGrid).getVisibility());
            assertEquals(View.GONE, viewer.findViewById(R.id.tvGalleryViewerTitle).getVisibility());
        });
    }

    @Test
    public void swipesWorkWithClickableAndNonClickableMedia() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            GallerySwipeFrameLayout container = new GallerySwipeFrameLayout(context, null);
            ImageView image = new ImageView(context);
            int size = Math.round(400 * context.getResources().getDisplayMetrics().density);
            container.addView(image, new FrameLayout.LayoutParams(size, size));
            container.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(size, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(size, android.view.View.MeasureSpec.EXACTLY));
            container.layout(0, 0, size, size);
            int[] swipes = new int[2];
            float[] movement = new float[1];
            int[] cancellations = new int[1];
            container.setOnSwipeListener(new GallerySwipeFrameLayout.OnSwipeListener() {
                @Override public void onSwipeLeft() { swipes[0]++; }
                @Override public void onSwipeRight() { swipes[1]++; }
                @Override public void onSwipeMove(float deltaX) { movement[0] = deltaX; }
                @Override public void onSwipeCancel() { cancellations[0]++; }
            });
            float distance = 100 * context.getResources().getDisplayMetrics().density;
            swipe(container, size * 0.75f, size * 0.75f - distance);
            assertEquals(-distance / 2, movement[0], 0.01f);
            image.setOnClickListener(v -> { });
            swipe(container, size * 0.25f, size * 0.25f + distance);
            assertEquals(1, swipes[0]);
            assertEquals(1, swipes[1]);
            container.setSwipeEnabled(false);
            swipe(container, size * 0.75f, size * 0.75f - distance);
            assertEquals(1, swipes[0]);
            container.setSwipeEnabled(true);
            swipe(container, size * 0.75f, size * 0.75f - distance);
            assertEquals(2, swipes[0]);
            swipe(container, size * 0.75f, size * 0.75f - 30 * context.getResources().getDisplayMetrics().density);
            assertEquals(1, cancellations[0]);
        });
    }

    private static void swipe(GallerySwipeFrameLayout container, float startX, float endX) {
        long start = SystemClock.uptimeMillis();
        send(container, start, start, MotionEvent.ACTION_DOWN, startX);
        send(container, start, start + 50, MotionEvent.ACTION_MOVE, (startX + endX) / 2);
        send(container, start, start + 100, MotionEvent.ACTION_UP, endX);
    }

    private static void send(GallerySwipeFrameLayout container, long down, long time, int action, float x) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, 100, 0);
        try {
            container.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
