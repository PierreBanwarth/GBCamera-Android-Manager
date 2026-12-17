package com.mraulio.gbcameramanager.gbxcart;

import androidx.media3.common.util.UnstableApi;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.mraulio.gbcameramanager.utils.Utils;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Queue;
import java.util.UUID;

@UnstableApi
public final class LiveCameraRecording {
    public static final String ACTION_VIDEO_SAVED = "com.mraulio.gbcameramanager.LIVE_VIDEO_SAVED";
    public interface Listener {
        void onFinished(LiveCameraRecording recording, String location, Exception error);
    }

    private static final String TAG = "LiveCameraRecording";
    private static final int FRAME_QUEUE_CAPACITY = 16;
    private final Context context;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Session session;

    private static final class Session {
        final long startUs = SystemClock.elapsedRealtimeNanos() / 1000;
        final Queue<Frame> frames = new ArrayDeque<>();
        volatile long stopUs = Long.MAX_VALUE;
        volatile Exception failure;
        LiveVideoEncoder encoder;
        File temporaryFile;
        File audioFile;
        LiveAudioRecorder audio;
        Thread audioThread;
        long firstFrameUs;
        final boolean microphone;
        final boolean archiveRaw;
        LiveRawArchive.Writer archive;
        File archiveFile;
        volatile double measuredFpsHint;

        Session(boolean microphone, boolean archiveRaw) {
            this.microphone = microphone;
            this.archiveRaw = archiveRaw;
        }
    }

    /** Feeds the encoder the capture frame rate so its keyframe interval matches real time. */
    public synchronized void setMeasuredFpsHint(double fps) {
        Session current = session;
        if (current != null) current.measuredFpsHint = fps;
    }

    private static final class Frame {
        final Bitmap bitmap;
        final byte[] raw;
        final GBxCartCommands.LivePalette palette;
        final long captureTimeUs;

        Frame(Bitmap bitmap, byte[] raw, GBxCartCommands.LivePalette palette, long captureTimeUs) {
            this.bitmap = bitmap;
            this.raw = raw;
            this.palette = palette;
            this.captureTimeUs = captureTimeUs;
        }
    }

    public LiveCameraRecording(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public synchronized boolean start() {
        return start(false, false);
    }

    public synchronized boolean start(boolean microphone) {
        return start(microphone, false);
    }

    public synchronized boolean start(boolean microphone, boolean archiveRaw) {
        if (session != null) return false;
        Session current = new Session(microphone, archiveRaw);
        session = current;
        new Thread(() -> runEncoder(current), "gbcamera-video-encoder").start();
        return true;
    }

    public synchronized boolean stop() {
        if (session == null || session.stopUs != Long.MAX_VALUE) return false;
        session.stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
        notifyAll();
        return true;
    }

    /** True while a recording session is open (it stays true until the encoder drains). */
    public synchronized boolean isActive() {
        return session != null;
    }

    public synchronized void onFrame(Bitmap bitmap, long captureTimeUs) {
        Session current = session;
        if (current == null) return;
        if (captureTimeUs >= current.startUs && captureTimeUs < current.stopUs) {
            try {
                Bitmap snapshot = bitmap.isMutable() ? bitmap.copy(Bitmap.Config.ARGB_8888, false) : bitmap;
                if (snapshot == null) {
                    fail(current, new IOException("Could not copy the video frame"));
                } else {
                    offer(current, new Frame(snapshot, null, null, captureTimeUs));
                }
            } catch (IllegalArgumentException | IllegalStateException e) {
                fail(current, new IOException("Could not copy the video frame", e));
            }
        }
    }

    public synchronized void onFrame(byte[] frame, GBxCartCommands.LivePalette palette, long captureTimeUs) {
        Session current = session;
        if (current != null && captureTimeUs >= current.startUs && captureTimeUs < current.stopUs) {
            // captureLiveCameraFrame returns a new array which is never modified afterwards.
            offer(current, new Frame(null, frame, palette, captureTimeUs));
        }
    }

    public synchronized void finish() {
        if (session != null && session.stopUs == Long.MAX_VALUE) {
            session.stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
            notifyAll();
        }
    }

    private void offer(Session current, Frame frame) {
        if (current.failure != null) return;
        if (current.frames.size() >= FRAME_QUEUE_CAPACITY) {
            Frame dropped = current.frames.poll();
            if (dropped != null && dropped.bitmap != null && dropped.bitmap.isMutable()) {
                // onFrame(Bitmap) stores a private copy when the source is mutable, so it is safe to recycle.
                dropped.bitmap.recycle();
            }
            Log.w(TAG, "Video encoder cannot keep up; dropped the oldest queued frame");
        }
        current.frames.add(frame);
        notifyAll();
    }

    private void fail(Session current, Exception failure) {
        current.failure = failure;
        notifyAll();
    }

    private void runEncoder(Session current) {
        Exception failure = null;
        try {
            Frame first;
            synchronized (this) {
                while (current.frames.isEmpty() && current.stopUs == Long.MAX_VALUE && current.failure == null) wait();
                if (current.failure != null) throw current.failure;
                first = current.frames.peek();
                if (first == null) throw new IOException("No frames were captured");
            }
            long firstUs = first.captureTimeUs;
            current.firstFrameUs = firstUs;
            if (current.microphone) startAudio(current);
            // Videos carry exactly the captured pixels: the live-view effects
            // (fade / trail) stay on the preview and are never baked into the file.
            encodeEveryFrame(current, firstUs);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            failure = e;
        } finally {
            if (failure != null) {
                synchronized (this) {
                    if (current.failure == null) current.failure = failure;
                    if (current.stopUs == Long.MAX_VALUE) current.stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
                    notifyAll();
                }
            }
            if (current.audioThread != null) {
                boolean interrupted = Thread.interrupted();
                while (current.audioThread.isAlive()) {
                    try {
                        current.audioThread.join();
                    } catch (InterruptedException e) {
                        interrupted = true;
                        if (failure == null) failure = e;
                        synchronized (this) {
                            if (current.failure == null) current.failure = e;
                            if (current.stopUs == Long.MAX_VALUE) current.stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
                        }
                    }
                }
                if (interrupted) Thread.currentThread().interrupt();
            }
            if (failure == null) failure = current.failure;
            complete(current, failure);
        }
    }

    /** Encodes each captured frame once, at its capture time, so none is dropped, duplicated or blended. */
    private void encodeEveryFrame(Session current, long firstUs) throws Exception {
        Bitmap output = null;
        int[] pixels = null;
        try {
            while (true) {
                Frame next;
                synchronized (this) {
                    while (current.failure == null && current.frames.isEmpty()
                            && current.stopUs == Long.MAX_VALUE) {
                        wait();
                    }
                    if (current.failure != null) throw current.failure;
                    next = current.frames.poll();
                }
                if (next == null) break;
                if (current.archiveRaw && next.raw != null) {
                    archiveFrame(current, next, next.captureTimeUs - firstUs);
                }
                int width = next.bitmap != null ? next.bitmap.getWidth() : GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH;
                int height = next.bitmap != null ? next.bitmap.getHeight() : GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT;
                if (output == null) {
                    output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    pixels = new int[width * height];
                    current.temporaryFile = File.createTempFile("gbcamera-live-", ".mp4", context.getCacheDir());
                    current.encoder = new LiveVideoEncoder(current.temporaryFile, width, height,
                            current.measuredFpsHint);
                } else if (width != output.getWidth() || height != output.getHeight()) {
                    throw new IOException("Live camera frame size changed during recording");
                }
                readPixels(next, pixels, width, height);
                output.setPixels(pixels, 0, width, 0, 0, width, height);
                current.encoder.addFrame(output, next.captureTimeUs);
            }
            if (output == null) throw new IOException("No frames were captured");
            // Hold the last frame until the stop time so video and audio have the same length.
            if (current.stopUs > firstUs && current.stopUs != Long.MAX_VALUE) {
                current.encoder.addFrame(output, current.stopUs);
            }
        } finally {
            if (output != null) output.recycle();
        }
    }

    /** Archives the raw 2-bit captures next to the recording so it can be re-encoded with another palette. */
    private void archiveFrame(Session current, Frame frame, long relativeTimeUs) {
        try {
            if (current.archive == null) {
                current.archiveFile = File.createTempFile("gbcamera-live-", ".gbcamraw", context.getCacheDir());
                // Recordings never bake the live-view effects in, so the archive re-renders without them.
                current.archive = new LiveRawArchive.Writer(new FileOutputStream(current.archiveFile),
                        new LiveEffect(LiveEffect.Mode.NONE, 0));
            }
            current.archive.addFrame(relativeTimeUs, frame.raw);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not archive raw frames for recoloring", e);
            closeArchive(current);
            if (current.archiveFile != null && !current.archiveFile.delete()) {
                Log.w(TAG, "Could not delete incomplete raw archive " + current.archiveFile);
            }
            current.archiveFile = null;
        }
    }

    private void closeArchive(Session current) {
        if (current.archive == null) return;
        try {
            current.archive.close();
        } catch (IOException e) {
            Log.w(TAG, "Could not close the raw frame archive", e);
        }
        current.archive = null;
    }

    private void startAudio(Session current) throws IOException {
        current.audioFile = File.createTempFile("gbcamera-audio-", ".mp4", context.getCacheDir());
        current.audio = new LiveAudioRecorder(current.audioFile,
                () -> current.failure == null ? current.stopUs : 0);
        current.audioThread = new Thread(() -> {
            try {
                current.audio.record();
            } catch (IOException | RuntimeException | InterruptedException e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                synchronized (this) {
                    if (current.failure == null) fail(current, new IOException("Microphone recording failed: " + e.getMessage(), e));
                }
            }
        }, "gbcamera-microphone");
        current.audioThread.start();
    }

    private static void readPixels(Frame frame, int[] pixels, int width, int height) {
        if (frame.raw != null) GBxCartCommands.decodeLiveCameraFrame(frame.raw, frame.palette, pixels);
        else frame.bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
    }

    private void complete(Session current, Exception failure) {
        String location = null;
        boolean encoded = false;
        try {
            if (failure != null) throw failure;
            if (current.encoder == null) throw new IOException("No frames were captured");
            if (current.archive != null) {
                try {
                    if (current.stopUs != Long.MAX_VALUE) {
                        current.archive.finish(current.stopUs - current.firstFrameUs);
                    }
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Could not finish the raw frame archive", e);
                } finally {
                    closeArchive(current);
                }
            }
            try (LiveVideoEncoder encoder = current.encoder) {
                current.encoder = null;
                encoder.finish();
            }
            if (current.microphone) {
                File combined = File.createTempFile("gbcamera-av-", ".mp4", context.getCacheDir());
                try {
                    LiveAudioVideoMuxer.merge(current.temporaryFile, current.audioFile, combined,
                            current.audio.getFirstSampleUs() - current.firstFrameUs,
                            current.stopUs - current.firstFrameUs);
                } catch (IOException | RuntimeException e) {
                    if (!combined.delete()) Log.w(TAG, "Could not delete incomplete video " + combined);
                    throw e;
                }
                if (!current.temporaryFile.delete()) Log.w(TAG, "Could not delete video-only temporary file");
                current.temporaryFile = combined;
            }
            encoded = true;
                String name = "GBCamera_Live_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date())
                    + "_" + UUID.randomUUID().toString().substring(0, 8) + ".mp4";
                name = CaptureSessionManager.prefixActiveFileName(context, name);
            location = saveVideo(current.temporaryFile, name);
            if (current.archiveFile != null && current.archiveFile.isFile() && name.endsWith(".mp4")) {
                try {
                    saveRawArchive(current.archiveFile, name.substring(0, name.length() - 4) + ".gbcamraw");
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Could not save the raw frame archive; the video is kept", e);
                }
            }
        } catch (Exception e) {
            failure = encoded ? new IOException("Could not export video; temporary copy: "
                    + current.temporaryFile.getAbsolutePath() + "\n" + e.getMessage(), e) : e;
            Log.e(TAG, "Could not save live recording", failure);
        } finally {
            if (current.encoder != null) {
                try {
                    current.encoder.close();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Could not release video encoder", e);
                    if (failure == null) failure = e;
                }
                current.encoder = null;
            }
            if ((!encoded || failure == null) && current.temporaryFile != null && current.temporaryFile.exists()
                    && !current.temporaryFile.delete()) {
                Log.w(TAG, "Could not delete temporary video " + current.temporaryFile);
            }
            if (current.audioFile != null && current.audioFile.exists() && !current.audioFile.delete()) {
                Log.w(TAG, "Could not delete temporary microphone recording " + current.audioFile);
            }
            closeArchive(current);
            if (current.archiveFile != null && current.archiveFile.exists() && !current.archiveFile.delete()) {
                Log.w(TAG, "Could not delete temporary raw archive " + current.archiveFile);
            }
            current.archiveFile = null;
            synchronized (this) {
                if (session == current) session = null;
            }
        }
        final String result = location;
        final Exception error = failure;
        if (error == null) {
            context.sendBroadcast(new Intent(ACTION_VIDEO_SAVED).setPackage(context.getPackageName()));
        }
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("duration_ms", (int) ((current.stopUs - current.firstFrameUs) / 1000));
            telemetryPayload.put("microphone", current.microphone);
            telemetryPayload.put("archive_raw", current.archiveRaw);
            telemetryPayload.put("success", error == null);
            if (error != null) {
                String errorMessage = error.getMessage() == null ? error.toString() : error.getMessage();
                telemetryPayload.put("error", errorMessage.length() > 300
                        ? errorMessage.substring(0, 300) : errorMessage);
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record("video_recording_finished", telemetryPayload);
        mainHandler.post(() -> listener.onFinished(this, result, error));
    }

    private String saveVideo(File source, String name) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            String location = "Movies/GBCamera Manager";
            if (Utils.getStoredExportTreeUri() != null) {
                Utils.saveExportToConfiguredLocation(context, source, name, "video/mp4", false);
                location += "\n" + Utils.getExportLocationSummary(context);
            }
            try (FileInputStream input = new FileInputStream(source)) {
                Utils.saveLiveVideoToDeviceGallery(context, input, name);
            } catch (IOException | RuntimeException e) {
                throw new IOException("Could not save the copy in the phone gallery", e);
            }
            return name + "\n" + location;
        }
        if (Utils.getStoredExportTreeUri() != null) {
            Utils.saveExportToConfiguredLocation(context, source, name, "video/mp4", false);
            return name + "\n" + Utils.getExportLocationSummary(context);
        }
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Could not access video export directory");
        }
        File destination = new File(directory, name);
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException | RuntimeException e) {
            if (destination.exists() && !destination.delete()) {
                Log.w(TAG, "Could not delete incomplete video " + destination);
            }
            throw e;
        }
        return destination.getAbsolutePath();
    }

    /** Best-effort sidecar holding the raw 2-bit captures of the recording just saved. */
    private void saveRawArchive(File source, String name) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try (FileInputStream input = new FileInputStream(source)) {
                Utils.saveLiveRawArchiveToDeviceGallery(context, input, name);
            }
            return;
        }
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Could not access video export directory");
        }
        File destination = new File(directory, name);
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException | RuntimeException e) {
            if (destination.exists() && !destination.delete()) {
                Log.w(TAG, "Could not delete incomplete raw archive " + destination);
            }
            throw e;
        }
    }
}
