package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.utils.StaticValues;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class LiveCameraRecordingInstrumentedTest {
    @Test
    public void stopWithoutFramesReportsFailureAndAllowsAnotherRecording() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Exception> error = new AtomicReference<>();
        LiveCameraRecording recording = new LiveCameraRecording(context, (source, location, failure) -> {
            error.set(failure);
            finished.countDown();
        });
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        try {
            assertTrue(recording.start());
            assertFalse(recording.start());
            recording.onFrame(frame, 0);
            assertTrue(recording.stop());
            assertFalse(recording.stop());
            recording.onFrame(frame, Long.MAX_VALUE);
            assertTrue(finished.await(20, TimeUnit.SECONDS));
            assertNotNull(error.get());
            assertTrue(recording.start());
            recording.finish();
        } finally {
            frame.recycle();
        }
    }

    @Test
    public void liveStopFinalizesAllCapturedFramesAndExportFailureKeepsVideo() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences original = StaticValues.sharedPreferences;
        SharedPreferences prefs = context.getSharedPreferences("live-recording-test", Context.MODE_PRIVATE);
        StaticValues.sharedPreferences = prefs;
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        Uri exported = null;
        File retained = null;
        try {
            prefs.edit().clear().commit();
            CountDownLatch finished = new CountDownLatch(1);
            AtomicReference<String> location = new AtomicReference<>();
            AtomicReference<Exception> error = new AtomicReference<>();
            LiveCameraRecording recording = new LiveCameraRecording(context, (source, result, failure) -> {
                location.set(result);
                error.set(failure);
                finished.countDown();
            });
            assertTrue(recording.start());
            frame.eraseColor(Color.BLACK);
            recording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            frame.eraseColor(Color.WHITE);
            recording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            recording.finish();
            assertTrue(finished.await(20, TimeUnit.SECONDS));
            assertNull(error.get());
            assertNotNull(location.get());
            String name = location.get().split("\n", 2)[0];
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DISPLAY_NAME + "=?", new String[]{name}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                exported = ContentUris.withAppendedId(collection, cursor.getLong(0));
                assertFalse(cursor.moveToNext());
            }
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(context, exported, null);
                assertEquals(1, extractor.getTrackCount());
                extractor.selectTrack(0);
                assertTrue(extractor.getSampleTime() >= 0);
                assertTrue(extractor.advance());
                assertFalse(extractor.advance());
            } finally {
                extractor.release();
            }

            prefs.edit().putString("export_tree_uri", "content://invalid.example/tree/missing").commit();
            CountDownLatch failed = new CountDownLatch(1);
            AtomicReference<Exception> exportError = new AtomicReference<>();
            LiveCameraRecording failedRecording = new LiveCameraRecording(context, (source, result, failure) -> {
                exportError.set(failure);
                failed.countDown();
            });
            assertTrue(failedRecording.start());
            failedRecording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            failedRecording.finish();
            assertTrue(failed.await(20, TimeUnit.SECONDS));
            assertNotNull(exportError.get());
            String prefix = "Could not export video; temporary copy: ";
            assertTrue(exportError.get().getMessage().startsWith(prefix));
            retained = new File(exportError.get().getMessage().substring(prefix.length()).split("\n", 2)[0]);
            assertTrue(retained.isFile());
            MediaExtractor retainedExtractor = new MediaExtractor();
            try {
                retainedExtractor.setDataSource(retained.getAbsolutePath());
                assertEquals(1, retainedExtractor.getTrackCount());
            } finally {
                retainedExtractor.release();
            }
        } finally {
            if (exported != null) context.getContentResolver().delete(exported, null, null);
            if (retained != null) assertTrue(retained.delete());
            prefs.edit().clear().commit();
            StaticValues.sharedPreferences = original;
            frame.recycle();
        }
    }
}
