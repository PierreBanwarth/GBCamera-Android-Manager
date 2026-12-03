package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaExtractor;
import android.net.Uri;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.gbxcart.LiveVideoEncoder;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class LiveVideoLibraryInstrumentedTest {
    @Test
    public void oldRecordingIsCopiedOnceAndOriginalIsKept() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences originalPreferences = StaticValues.sharedPreferences;
        StaticValues.sharedPreferences = context.getSharedPreferences("live-library-test", Context.MODE_PRIVATE);
        File source = File.createTempFile("live-library-test", ".mp4", context.getCacheDir());
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        Uri original = null;
        Uri copy = null;
        String name = "GBCamera_Live_test_" + UUID.randomUUID() + ".mp4";
        try {
            try (LiveVideoEncoder encoder = new LiveVideoEncoder(source, 128, 112)) {
                encoder.addFrame(frame, 0);
                encoder.finish();
            }
            original = Utils.saveExportToConfiguredLocation(context, source, name, "video/mp4", false).getUri();
            for (LiveVideoLibrary.Video video : LiveVideoLibrary.load(context)) {
                if (name.equals(video.name)) copy = video.uri;
            }
            assertNotNull(copy);
            assertNotEquals(original, copy);
            try (android.os.ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(original, "r")) {
                assertNotNull(fd);
            }
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(context, copy, null);
                assertEquals(1, extractor.getTrackCount());
            } finally {
                extractor.release();
            }
            int matches = 0;
            for (LiveVideoLibrary.Video video : LiveVideoLibrary.load(context)) {
                if (name.equals(video.name)) {
                    matches++;
                    assertEquals(ContentUris.parseId(copy), ContentUris.parseId(video.uri));
                }
            }
            assertEquals(1, matches);
        } finally {
            if (copy != null) context.getContentResolver().delete(copy, null, null);
            if (original != null) {
                context.getContentResolver().delete(original, null, null);
                SharedPreferences preferences = context.getSharedPreferences("live_video_library", Context.MODE_PRIVATE);
                Set<String> migrated = new HashSet<>(preferences.getStringSet("migrated", Collections.emptySet()));
                migrated.remove(original.toString());
                preferences.edit().putStringSet("migrated", migrated).commit();
            }
            assertTrue(source.delete());
            frame.recycle();
            StaticValues.sharedPreferences = originalPreferences;
        }
    }
}
