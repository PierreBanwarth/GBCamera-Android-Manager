package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.*;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.gbxcart.LiveVideoEncoder;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InputStream;

@RunWith(AndroidJUnit4.class)
public class LiveVideoFrameExporterInstrumentedTest {
    @Test
    public void exportsSelectedFrameAsPng() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File video = File.createTempFile("frame-export-test", ".mp4", context.getCacheDir());
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        Uri exported = null;
        try {
            try (LiveVideoEncoder encoder = new LiveVideoEncoder(video, 128, 112)) {
                frame.eraseColor(Color.BLACK);
                encoder.addFrame(frame, 0);
                frame.eraseColor(Color.WHITE);
                encoder.addFrame(frame, 500_000);
                encoder.finish();
            }
            Uri source = Uri.fromFile(video);
            String location = LiveVideoFrameExporter.export(context, source, 500_000);
            String name = location.substring(location.lastIndexOf('/') + 1);
            Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Images.Media._ID}, MediaStore.Images.Media.DISPLAY_NAME + "=?",
                    new String[]{name}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                exported = ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
            try (InputStream input = context.getContentResolver().openInputStream(exported)) {
                Bitmap result = BitmapFactory.decodeStream(input);
                assertNotNull(result);
                assertEquals(128, result.getWidth());
                assertEquals(112, result.getHeight());
                assertTrue(Color.red(result.getPixel(64, 56)) > 200);
                result.recycle();
            }
        } finally {
            if (exported != null) context.getContentResolver().delete(exported, null, null);
            assertTrue(video.delete());
            frame.recycle();
        }
    }
}
