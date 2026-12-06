package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.GridView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class GallerySessionLayoutInstrumentedTest {
    @Test
    public void sessionRowsDoNotOverlapBeforeOrAfterScrolling() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            for (boolean showInfo : new boolean[]{false, true}) {
                for (int firstSessionPhotos = 1; firstSessionPhotos <= 2; firstSessionPhotos++) {
                    verifyLayout(showInfo, firstSessionPhotos, 0, true);
                    verifyLayout(showInfo, firstSessionPhotos, 1, true);
                    verifyLayout(showInfo, firstSessionPhotos, 1, false);
                }
                verifyLayout(showInfo, 1, 2, false);
            }
        });
    }

    @Test
    public void photoLetterboxingMatchesTheGalleryBackground() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    R.style.Theme_GBCameraManager);
            GbcImage image = photo("photo", 1700000000000L);
            List<GbcImage> photos = Collections.singletonList(image);
            List<GalleryTimeline.Item> items = GalleryTimeline.merge(photos, Collections.emptyList());
            CustomGridViewAdapterImage photosAdapter = new CustomGridViewAdapterImage(context,
                    R.layout.row_items, photos, new ArrayList<>(Collections.singletonList(null)),
                    false, false, false, null);
            UnifiedGalleryAdapter adapter = new UnifiedGalleryAdapter(context, items, photosAdapter,
                    new UnifiedGalleryAdapter.Listener() {
                        @Override public void onVideoClick(LiveVideoLibrary.Video video) { }
                        @Override public void onThumbnailNeeded(GalleryTimeline.Item item, int position) { }
                    });
            GridView grid = new GridView(context);
            grid.setNumColumns(3);
            grid.setAdapter(adapter);
            layout(grid, 900, 600);
            View imageView = grid.getChildAt(0).findViewById(R.id.imageView);
            assertEquals(context.getColor(R.color.primary_color),
                    ((ColorDrawable) imageView.getBackground()).getColor());
        });
    }

    private static void verifyLayout(boolean showInfo, int firstSessionPhotos, int firstSessionVideos,
                                     boolean photosFirst) {
        Context context = new ContextThemeWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                R.style.Theme_GBCameraManager);
        List<GbcImage> photos = new ArrayList<>();
        for (int i = 0; i < firstSessionPhotos; i++) {
            photos.add(photo("one_" + i, (photosFirst ? 1800000000000L : 1750000000000L) - i));
        }
        photos.add(photo("two_0", 1700000000000L));
        List<LiveVideoLibrary.Video> videos = new ArrayList<>();
        for (int i = 0; i < firstSessionVideos; i++) {
            videos.add(new LiveVideoLibrary.Video(
                    "one_GBCamera_Live_20261204_12000" + i + "_test.mp4", null));
        }
        List<GalleryTimeline.Item> items = GalleryTimeline.merge(photos, videos, Arrays.asList(
                new CaptureSession("one", "First", "one", 0),
                new CaptureSession("two", "Second", "two", 0)));
        List<Bitmap> bitmaps = new ArrayList<>(Collections.nCopies(photos.size(), null));
        CustomGridViewAdapterImage photoAdapter = new CustomGridViewAdapterImage(
                context, R.layout.row_items, photos, bitmaps, false, showInfo, false, null);
        UnifiedGalleryAdapter adapter = new UnifiedGalleryAdapter(context, items, photoAdapter,
                new UnifiedGalleryAdapter.Listener() {
                    @Override
                    public void onVideoClick(LiveVideoLibrary.Video video) { }

                    @Override
                    public void onThumbnailNeeded(GalleryTimeline.Item item, int position) { }
                });
        GridView grid = new GridView(context);
        grid.setNumColumns(3);
        grid.setVerticalSpacing(Math.round(2 * context.getResources().getDisplayMetrics().density));
        grid.setAdapter(adapter);
        int width = Math.round(360 * context.getResources().getDisplayMetrics().density);
        int height = Math.round(200 * context.getResources().getDisplayMetrics().density);
        layout(grid, width, height);
        assertRowsDoNotOverlap(grid, items, showInfo);
        grid.setSelection(items.size() - 1);
        layout(grid, width, height);
        assertTrue(grid.getFirstVisiblePosition() > 0);
        assertRowsDoNotOverlap(grid, items, showInfo);
        grid.setSelection(0);
        layout(grid, width, height);
        assertEquals(0, grid.getFirstVisiblePosition());
        assertRowsDoNotOverlap(grid, items, showInfo);
    }

    private static void assertRowsDoNotOverlap(GridView grid, List<GalleryTimeline.Item> items,
                                               boolean showInfo) {
        int first = grid.getFirstVisiblePosition();
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            int position = first + i;
            if (i > 0 && position % 3 != 0) {
                View previous = grid.getChildAt(i - 1);
                assertEquals(previous.getTop(), child.getTop());
                assertEquals(previous.getBottom(), child.getBottom());
            }
            if (i >= 3) {
                assertTrue(grid.getChildAt(i - 3).getBottom() <= child.getTop());
            }
            if (showInfo && items.get(position).image != null) {
                int contentHeight = child.findViewById(R.id.imageView).getHeight()
                        + child.findViewById(R.id.tvName).getHeight()
                        + child.findViewById(R.id.tv_tags).getHeight()
                        + child.findViewById(R.id.tv_date).getHeight();
                assertTrue(child.getHeight() >= contentHeight);
            }
        }
    }

    private static void layout(GridView grid, int width, int height) {
        grid.forceLayout();
        grid.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, width, height);
    }

    private static GbcImage photo(String name, long timestamp) {
        GbcImage image = new GbcImage();
        image.setName(name);
        image.setHashCode(name);
        image.setCreationDate(new Date(timestamp));
        return image;
    }
}
