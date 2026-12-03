package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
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
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class LiveCameraRecordingInstrumentedTest {
    @Test
    public void fullCaptureQueueReportsFailure() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Exception> error = new AtomicReference<>();
        LiveCameraRecording recording = new LiveCameraRecording(context, (source, location, failure) -> {
            error.set(failure);
            finished.countDown();
        });
        byte[] raw = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test",
                new int[]{Color.BLACK, Color.RED, Color.GREEN, Color.WHITE});
        assertTrue(recording.start());
        long futureUs = SystemClock.elapsedRealtimeNanos() / 1000 + TimeUnit.SECONDS.toMicros(60);
        for (int i = 0; i < 17; i++) recording.onFrame(raw, palette, futureUs + i);
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertNotNull(error.get());
        assertTrue(error.get().getMessage().contains("cannot keep up"));
    }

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
    public void liveStopProducesConstantRateAndExportFailureKeepsVideo() throws Exception {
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
            long firstUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(frame, firstUs);
            SystemClock.sleep(300);
            frame.eraseColor(Color.WHITE);
            recording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            SystemClock.sleep(300);
            long stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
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
                long durationUs = extractor.getTrackFormat(0).getLong(MediaFormat.KEY_DURATION);
                assertTrue("Unexpected duration: " + durationUs,
                        Math.abs(durationUs - (stopUs - firstUs)) < 100_000);
                extractor.selectTrack(0);
                int count = 0;
                do {
                    assertEquals(count * 1_000_000L / 15, extractor.getSampleTime());
                    count++;
                } while (extractor.advance());
                assertTrue("A 600 ms recording should contain fixed-rate samples", count >= 9);
                assertTrue("Recording should not include an unbounded tail", count <= 20);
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

    @Test
    public void trailRecordingUsesThreeFrameWindow() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences original = StaticValues.sharedPreferences;
        SharedPreferences prefs = context.getSharedPreferences("live-trail-test", Context.MODE_PRIVATE);
        StaticValues.sharedPreferences = prefs;
        byte[] black = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        byte[] white = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        Arrays.fill(white, (byte) 0xff);
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test",
                new int[]{Color.BLACK, Color.RED, Color.GREEN, Color.WHITE});
        Uri exported = null;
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
            assertTrue(recording.start(new LiveEffect(LiveEffect.Mode.TRAIL, 100)));
            long firstUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(white, palette, firstUs);
            SystemClock.sleep(300);
            long secondUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(black, palette, secondUs);
            SystemClock.sleep(300);
            long thirdUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(black, palette, thirdUs);
            SystemClock.sleep(300);
            assertTrue(recording.stop());
            assertTrue(finished.await(20, TimeUnit.SECONDS));
            assertNull(error.get());
            String name = location.get().split("\n", 2)[0];
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DISPLAY_NAME + "=?", new String[]{name}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                exported = ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(context, exported);
                Bitmap first = retriever.getFrameAtTime(100_000, MediaMetadataRetriever.OPTION_CLOSEST);
                Bitmap second = retriever.getFrameAtTime(secondUs - firstUs + 120_000, MediaMetadataRetriever.OPTION_CLOSEST);
                Bitmap third = retriever.getFrameAtTime(thirdUs - firstUs + 120_000, MediaMetadataRetriever.OPTION_CLOSEST);
                assertNotNull(first);
                assertNotNull(second);
                assertNotNull(third);
                assertTrue(Color.red(first.getPixel(64, 56)) > 210);
                int secondLevel = Color.red(second.getPixel(64, 56));
                int thirdLevel = Color.red(third.getPixel(64, 56));
                assertTrue("Second frame should retain about 30%: " + secondLevel, secondLevel > 55 && secondLevel < 100);
                assertTrue("Third frame should retain about 20%: " + thirdLevel, thirdLevel > 30 && thirdLevel < 70);
                first.recycle();
                second.recycle();
                third.recycle();
            } finally {
                retriever.release();
            }
        } finally {
            if (exported != null) context.getContentResolver().delete(exported, null, null);
            prefs.edit().clear().commit();
            StaticValues.sharedPreferences = original;
        }
    }

    @Test
    public void blendTransitionsBetweenCapturesAndHoldsWhenCaptureStalls() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences original = StaticValues.sharedPreferences;
        SharedPreferences prefs = context.getSharedPreferences("live-blend-test", Context.MODE_PRIVATE);
        StaticValues.sharedPreferences = prefs;
        byte[] black = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        byte[] white = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        Arrays.fill(white, (byte) 0xff);
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test",
                new int[]{Color.BLACK, Color.RED, Color.GREEN, Color.WHITE});
        Uri exported = null;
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
            assertTrue(recording.start(true));
            long firstUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(black, palette, firstUs);
            SystemClock.sleep(300);
            long secondUs = SystemClock.elapsedRealtimeNanos() / 1000;
            recording.onFrame(white, palette, secondUs);
            SystemClock.sleep(400);
            assertTrue(recording.stop());
            assertTrue(finished.await(20, TimeUnit.SECONDS));
            assertNull(error.get());
            String name = location.get().split("\n", 2)[0];
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DISPLAY_NAME + "=?", new String[]{name}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                exported = ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(context, exported);
                Bitmap before = retriever.getFrameAtTime(100_000, MediaMetadataRetriever.OPTION_CLOSEST);
                Bitmap during = retriever.getFrameAtTime(secondUs - firstUs + 100_000, MediaMetadataRetriever.OPTION_CLOSEST);
                Bitmap after = retriever.getFrameAtTime(secondUs - firstUs + 300_000, MediaMetadataRetriever.OPTION_CLOSEST);
                assertNotNull(before);
                assertNotNull(during);
                assertNotNull(after);
                assertTrue(Color.red(before.getPixel(64, 56)) < 40);
                int intermediate = Color.red(during.getPixel(64, 56));
                assertTrue("Expected a visible intermediate shade: " + intermediate, intermediate > 30 && intermediate < 220);
                assertTrue(Color.red(after.getPixel(64, 56)) > 210);
                before.recycle();
                during.recycle();
                after.recycle();
            } finally {
                retriever.release();
            }
        } finally {
            if (exported != null) context.getContentResolver().delete(exported, null, null);
            prefs.edit().clear().commit();
            StaticValues.sharedPreferences = original;
        }
    }
}
