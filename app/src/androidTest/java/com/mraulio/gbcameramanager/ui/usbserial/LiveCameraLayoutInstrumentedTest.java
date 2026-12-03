package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.RadioGroup;
import android.widget.SeekBar;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.R;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LiveCameraLayoutInstrumentedTest {
    @Test
    public void previewAndActionsFitWithSettingsClosedOrOpen() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    R.style.Theme_GBCameraManager);
            View root = LayoutInflater.from(context).inflate(R.layout.fragment_usb_serial, null);
            root.findViewById(R.id.layoutUsbActions).setVisibility(View.GONE);
            root.findViewById(R.id.textV).setVisibility(View.GONE);
            root.findViewById(R.id.gridView).setVisibility(View.GONE);
            root.findViewById(R.id.layoutGbxCartLiveCameraControls).setVisibility(View.VISIBLE);
            float density = context.getResources().getDisplayMetrics().density;
            int width = Math.round(360 * density);
            int height = Math.round(640 * density);
            measure(root, width, height);
            View preview = root.findViewById(R.id.ivGbxCartLiveCameraPreview);
            assertEquals(width, preview.getWidth());
            assertTrue(preview.getHeight() >= Math.round(200 * density));
            assertInside(root, root.findViewById(R.id.btnSaveGbxCartLiveCameraFrame));
            assertInside(root, root.findViewById(R.id.btnRecordGbxCartLiveCamera));
            assertInside(root, root.findViewById(R.id.btnGbxCartLiveGallery));
            int previewHeight = preview.getHeight();
            HorizontalScrollView topControls = root.findViewById(R.id.liveCameraTopControls);
            assertInside(root, topControls);
            assertTrue(topControls.getBottom() <= ((View) preview.getParent()).getTop());
            assertInside(root, root.findViewById(R.id.btnLiveFramingGrid));
            assertInside(root, root.findViewById(R.id.spLiveCameraDither));
            assertInside(root, root.findViewById(R.id.spLiveCameraEdge));
            assertNotNull(root.findViewById(R.id.iconLiveCameraDither));
            assertNotNull(root.findViewById(R.id.iconLiveCameraEdge));
            assertEquals(context.getString(R.string.live_camera_dither),
                    root.findViewById(R.id.spLiveCameraDither).getContentDescription());
            assertEquals(context.getString(R.string.live_camera_edge),
                    root.findViewById(R.id.spLiveCameraEdge).getContentDescription());
            HorizontalScrollView controls = root.findViewById(R.id.liveCameraQuickControls);
            assertInside(root, root.findViewById(R.id.btnGbxCartLivePalette));
            assertInside(root, root.findViewById(R.id.btnGbxCartLiveSettings));
            controls.scrollTo(controls.getChildAt(0).getWidth(), 0);
            assertInside(root, root.findViewById(R.id.btnGbxCartLiveStop));
            assertInside(root, root.findViewById(R.id.btnGbxCartLiveFlash));
            View settings = root.findViewById(R.id.layoutGbxCartLiveSettings);
            settings.setVisibility(View.VISIBLE);
            measure(root, width, height);
            assertEquals(previewHeight, preview.getHeight());
            assertTrue(settings.getHeight() > 0);
            assertInside(root, settings);
        });
    }

    @Test
    public void quickChoiceListsCoverAllSensorModes() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals(com.mraulio.gbcameramanager.gbxcart.GBxCartCommands.MAX_DITHER_PATTERN_INDEX + 1,
                context.getResources().getStringArray(R.array.live_camera_dither_options).length);
        assertEquals(com.mraulio.gbcameramanager.gbxcart.GBxCartCommands.MAX_EDGE_OPERATION_INDEX + 1,
                context.getResources().getStringArray(R.array.live_camera_edge_options).length);
    }

    @Test
    public void framingGridFitsImageAndDoesNotCoverLetterboxing() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            LiveFramingGrid grid = new LiveFramingGrid(context, null);
            measure(grid, 384, 500);
            Bitmap bitmap = Bitmap.createBitmap(384, 500, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.BLACK);
            grid.draw(new Canvas(bitmap));
            assertEquals(Color.BLACK, bitmap.getPixel(128, 40));
            assertNotEquals(Color.BLACK, bitmap.getPixel(128, 100));
            assertNotEquals(Color.BLACK, bitmap.getPixel(30, 194));
            assertEquals(Color.BLACK, bitmap.getPixel(30, 40));
            bitmap.recycle();
        });
    }

    @Test
    public void effectModesDefaultToRawWithAdjustableTrail() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    R.style.Theme_GBCameraManager);
            View root = LayoutInflater.from(context).inflate(R.layout.live_camera_settings, null);
            assertNotNull(root.findViewById(R.id.btnLiveCameraDefaultPreset));
            RadioGroup modes = root.findViewById(R.id.liveEffectMode);
            assertEquals(R.id.liveEffectNone, modes.getCheckedRadioButtonId());
            modes.check(R.id.liveEffectFade);
            assertEquals(R.id.liveEffectFade, modes.getCheckedRadioButtonId());
            modes.check(R.id.liveEffectTrail);
            assertEquals(R.id.liveEffectTrail, modes.getCheckedRadioButtonId());
            SeekBar strength = root.findViewById(R.id.liveEffectStrength);
            assertEquals(50, strength.getProgress());
            assertEquals(100, strength.getMax());
        });
    }

    @Test
    public void shutterDrawablesShowDistinctPhotoVideoAndStopStates() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertShutter(context, R.drawable.live_shutter_photo, Color.WHITE);
        assertShutter(context, R.drawable.live_shutter_video, Color.rgb(232, 71, 71));
        assertShutter(context, R.drawable.live_shutter_video_stop, Color.rgb(232, 71, 71));
    }

    private static void assertShutter(Context context, int resource, int centerColor) {
        Drawable drawable = context.getDrawable(resource);
        assertNotNull(drawable);
        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.round(100 * density);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(new Canvas(bitmap));
        assertEquals(centerColor, bitmap.getPixel(size / 2, size / 2));
        assertEquals(Color.WHITE, bitmap.getPixel(size / 2, Math.round(2 * density)));
        assertEquals(Color.rgb(23, 23, 23), bitmap.getPixel(size / 2, Math.round(6 * density)));
        bitmap.recycle();
    }

    private static void measure(View root, int width, int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static void assertInside(View root, View child) {
        Rect bounds = new Rect();
        child.getDrawingRect(bounds);
        ((android.view.ViewGroup) root).offsetDescendantRectToMyCoords(child, bounds);
        assertTrue(bounds.left >= 0);
        assertTrue(bounds.top >= 0);
        assertTrue(bounds.right <= root.getWidth());
        assertTrue(bounds.bottom <= root.getHeight());
        assertTrue(bounds.width() > 0);
        assertTrue(bounds.height() > 0);
    }
}
