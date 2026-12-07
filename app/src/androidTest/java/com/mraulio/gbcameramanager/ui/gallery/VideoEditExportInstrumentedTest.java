package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.gbxcart.LiveVideoEncoder;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@UnstableApi
@RunWith(AndroidJUnit4.class)
public class VideoEditExportInstrumentedTest {
    @Test
    public void trimsAndSpeedsUpVideo2x() throws Exception {
        assertTrimAndSpeed(2f, 500);
    }

    @Test
    public void trimsAndSpeedsUpVideo5x() throws Exception {
        assertTrimAndSpeed(5f, 200);
    }

    @Test
    public void trimsAndSpeedsUpVideo10x() throws Exception {
        assertTrimAndSpeed(10f, 100);
    }

    private void assertTrimAndSpeed(float speed, long expectedDurationMs) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = File.createTempFile("video-edit-input-", ".mp4", context.getCacheDir());
        File output = File.createTempFile("video-edit-output-", ".mp4", context.getCacheDir());
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        try {
            try (LiveVideoEncoder encoder = new LiveVideoEncoder(input, 128, 112)) {
                for (int i = 0; i < 30; i++) {
                    frame.eraseColor(i < 10 ? Color.RED : i < 20 ? Color.GREEN : Color.BLUE);
                    encoder.addFrame(frame, i * 100_000L);
                }
                encoder.finish();
            }
            CountDownLatch finished = new CountDownLatch(1);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                Transformer transformer = new Transformer.Builder(context).addListener(new Transformer.Listener() {
                    @Override public void onCompleted(Composition composition, ExportResult result) {
                        finished.countDown();
                    }
                    @Override public void onError(Composition composition, ExportResult result, ExportException error) {
                        failure.set(error);
                        finished.countDown();
                    }
                }).build();
                transformer.start(VideoEditExport.buildEditedItem(Uri.fromFile(input),
                        1000, 2000, speed, true), output.getAbsolutePath());
            });
            assertTrue("Export timed out", finished.await(90, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError("Export failed", failure.get());
            MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            try {
                metadata.setDataSource(output.getAbsolutePath());
                String value = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                assertNotNull(value);
                long durationMs = Long.parseLong(value);
                assertTrue("Expected approximately " + expectedDurationMs + "ms, got " + durationMs,
                        durationMs >= expectedDurationMs * 0.7 && durationMs <= expectedDurationMs * 1.3);
                Bitmap result = metadata.getFrameAtTime(expectedDurationMs * 500);
                assertNotNull(result);
                int color = result.getPixel(64, 56);
                assertTrue("Trim did not retain the middle segment",
                        Color.green(color) > 160 && Color.red(color) < 100 && Color.blue(color) < 100);
                result.recycle();
            } finally {
                metadata.release();
            }
        } finally {
            frame.recycle();
            if (input.exists()) assertTrue(input.delete());
            if (output.exists()) assertTrue(output.delete());
        }
    }
}
