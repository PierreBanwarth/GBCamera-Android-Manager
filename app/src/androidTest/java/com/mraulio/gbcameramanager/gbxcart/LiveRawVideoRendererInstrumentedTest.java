package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;

@RunWith(AndroidJUnit4.class)
public class LiveRawVideoRendererInstrumentedTest {
    @Test
    public void rendersSameRawFramesWithDifferentPalettes() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File archive = File.createTempFile("raw-test-", ".gbraw", context.getCacheDir());
        File video = File.createTempFile("raw-render-test-", ".mp4", context.getCacheDir());
        try {
            byte[] raw = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
            try (LiveRawArchive.Writer writer = new LiveRawArchive.Writer(new FileOutputStream(archive),
                    new LiveEffect(LiveEffect.Mode.NONE, 50))) {
                writer.addFrame(0, raw);
                writer.finish(200_000);
            }
            for (int color : new int[]{Color.RED, Color.GREEN}) {
                int[] palette = {color, color, color, color};
                LiveRawVideoRenderer.render(archive, video, new GBxCartCommands.LivePalette("test", palette));
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(video.getAbsolutePath());
                    Bitmap frame = retriever.getFrameAtTime(0);
                    assertNotNull(frame);
                    int pixel = frame.getPixel(64, 56);
                    if (color == Color.RED) {
                        assertTrue(Color.red(pixel) > 180);
                        assertTrue(Color.green(pixel) < 70);
                    } else {
                        assertTrue(Color.green(pixel) > 180);
                        assertTrue(Color.red(pixel) < 70);
                    }
                    frame.recycle();
                } finally {
                    retriever.release();
                }
            }
        } finally {
            assertTrue(archive.delete());
            assertTrue(video.delete());
        }
    }
}
