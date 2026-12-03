package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

@RunWith(AndroidJUnit4.class)
public class LiveVideoEncoderInstrumentedTest {
    @Test
    public void preservesEveryFrameAndCaptureTiming() throws Exception {
        File file = File.createTempFile("live-video-test", ".mp4",
                InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        try {
            try (LiveVideoEncoder encoder = new LiveVideoEncoder(file, 128, 112)) {
                frame.eraseColor(Color.BLACK);
                encoder.addFrame(frame, 2_000_000);
                frame.eraseColor(Color.WHITE);
                encoder.addFrame(frame, 2_500_000);
                frame.eraseColor(Color.GRAY);
                encoder.addFrame(frame, 3_300_000);
                encoder.finish();
                assertEquals(3, encoder.getFrameCount());
            }
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(file.getAbsolutePath());
                assertEquals(1, extractor.getTrackCount());
                assertTrue(extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME).startsWith("video/"));
                extractor.selectTrack(0);
                assertEquals(0, extractor.getSampleTime());
                assertTrue(extractor.advance());
                assertEquals(500_000, extractor.getSampleTime());
                assertTrue(extractor.advance());
                assertEquals(1_300_000, extractor.getSampleTime());
                assertTrue(!extractor.advance());
            } finally {
                extractor.release();
            }
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(file.getAbsolutePath());
                Bitmap first = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST);
                Bitmap second = retriever.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST);
                assertTrue(first != null && second != null);
                assertTrue(Color.red(first.getPixel(64, 56)) < 40);
                assertTrue(Color.red(second.getPixel(64, 56)) > 210);
                first.recycle();
                second.recycle();
            } finally {
                retriever.release();
            }
        } finally {
            frame.recycle();
            assertTrue(file.delete());
        }
    }
}
