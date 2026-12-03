package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.ToneGenerator;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;

import androidx.core.content.ContextCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.utils.StaticValues;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class LiveAudioRecordingInstrumentedTest {
    @Test
    public void microphoneProducesSynchronizedAudioAndVideoTracks() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals(PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO));
        SharedPreferences original = StaticValues.sharedPreferences;
        SharedPreferences prefs = context.getSharedPreferences("live-audio-test", Context.MODE_PRIVATE);
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        Uri exported = null;
        try (ActivityScenario<MainActivity> ignored = ActivityScenario.launch(MainActivity.class)) {
            StaticValues.sharedPreferences = prefs;
            prefs.edit().clear().commit();
            CountDownLatch finished = new CountDownLatch(1);
            AtomicReference<String> location = new AtomicReference<>();
            AtomicReference<Exception> error = new AtomicReference<>();
            LiveCameraRecording recording = new LiveCameraRecording(context, (source, result, failure) -> {
                location.set(result);
                error.set(failure);
                finished.countDown();
            });
            assertTrue(recording.start(new LiveEffect(LiveEffect.Mode.NONE, 50), true));
            frame.eraseColor(Color.BLACK);
            recording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            SystemClock.sleep(700);
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
            try {
                assertTrue(tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 400));
                SystemClock.sleep(600);
            } finally {
                tone.release();
            }
            SystemClock.sleep(200);
            frame.eraseColor(Color.WHITE);
            recording.onFrame(frame, SystemClock.elapsedRealtimeNanos() / 1000);
            SystemClock.sleep(700);
            assertTrue(recording.stop());
            assertTrue(finished.await(30, TimeUnit.SECONDS));
            if (error.get() != null) throw new AssertionError("Recording failed", error.get());
            String name = location.get().split("\n", 2)[0];
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DISPLAY_NAME + "=?", new String[]{name}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                exported = ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(context, exported, null);
                assertEquals(2, extractor.getTrackCount());
                int audio = -1;
                int video = -1;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    String mime = format.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")) audio = i;
                    if (mime != null && mime.startsWith("video/")) video = i;
                }
                assertTrue(audio >= 0);
                assertTrue(video >= 0);
                extractor.selectTrack(audio);
                long firstAudioUs = extractor.getSampleTime();
                assertTrue("Unexpected audio start " + firstAudioUs, firstAudioUs >= 0 && firstAudioUs < 1_000_000);
                int samples = 0;
                long previousUs = -1;
                do {
                    long timeUs = extractor.getSampleTime();
                    assertTrue(timeUs > previousUs);
                    previousUs = timeUs;
                    samples++;
                } while (extractor.advance());
                assertTrue("Too few audio samples: " + samples, samples > 30);
                assertTrue("Unexpected audio end " + previousUs, previousUs > 1_400_000 && previousUs < 2_500_000);
                assertTrue("Microphone recording is silent", peakDecodedAudio(context, exported, audio) > 200);
                extractor.unselectTrack(audio);
                extractor.selectTrack(video);
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                assertEquals(0, extractor.getSampleTime());
            } finally {
                extractor.release();
            }
        } finally {
            if (exported != null) context.getContentResolver().delete(exported, null, null);
            prefs.edit().clear().commit();
            StaticValues.sharedPreferences = original;
            frame.recycle();
        }
    }

    private static int peakDecodedAudio(Context context, Uri uri, int track) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            extractor.setDataSource(context, uri, null);
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();
            boolean inputEnded = false;
            boolean outputEnded = false;
            long deadline = SystemClock.elapsedRealtime() + 10_000;
            int peak = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!outputEnded && SystemClock.elapsedRealtime() < deadline) {
                if (!inputEnded) {
                    int input = decoder.dequeueInputBuffer(10_000);
                    if (input >= 0) {
                        ByteBuffer buffer = decoder.getInputBuffer(input);
                        assertNotNull(buffer);
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEnded = true;
                        } else {
                            decoder.queueInputBuffer(input, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int output = decoder.dequeueOutputBuffer(info, 10_000);
                if (output >= 0) {
                    ByteBuffer buffer = decoder.getOutputBuffer(output);
                    assertNotNull(buffer);
                    buffer.order(ByteOrder.nativeOrder());
                    for (int i = info.offset; i + 1 < info.offset + info.size; i += 2) {
                        peak = Math.max(peak, Math.abs((int) buffer.getShort(i)));
                    }
                    outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(output, false);
                }
            }
            assertTrue("AAC decoder did not finish", outputEnded);
            return peak;
        } finally {
            extractor.release();
            if (decoder != null) {
                decoder.stop();
                decoder.release();
            }
        }
    }
}
