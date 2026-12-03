package com.mraulio.gbcameramanager.gbxcart;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.mraulio.gbcameramanager.utils.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public final class LiveCameraRecording {
    public interface Listener {
        void onFinished(LiveCameraRecording recording, String location, Exception error);
    }

    private static final String TAG = "LiveCameraRecording";
    private final Context context;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Session session;

    private static final class Session {
        final long startUs = SystemClock.elapsedRealtimeNanos() / 1000;
        volatile long stopUs = Long.MAX_VALUE;
        LiveVideoEncoder encoder;
        File temporaryFile;
    }

    public LiveCameraRecording(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public synchronized boolean start() {
        if (session != null) return false;
        session = new Session();
        return true;
    }

    public synchronized boolean stop() {
        if (session == null || session.stopUs != Long.MAX_VALUE) return false;
        session.stopUs = SystemClock.elapsedRealtimeNanos() / 1000;
        return true;
    }

    public void onFrame(Bitmap bitmap, long captureTimeUs) {
        Session current;
        synchronized (this) {
            current = session;
        }
        if (current == null) return;
        try {
            if (captureTimeUs >= current.startUs && captureTimeUs < current.stopUs) {
                if (current.encoder == null) {
                    current.temporaryFile = File.createTempFile("gbcamera-live-", ".mp4", context.getCacheDir());
                    current.encoder = new LiveVideoEncoder(current.temporaryFile, bitmap.getWidth(), bitmap.getHeight());
                }
                current.encoder.addFrame(bitmap, captureTimeUs);
            }
            if (current.stopUs != Long.MAX_VALUE) complete(current, null);
        } catch (Exception e) {
            complete(current, e);
        }
    }

    public void finish() {
        Session current;
        synchronized (this) {
            current = session;
        }
        if (current != null) complete(current, null);
    }

    private void complete(Session current, Exception failure) {
        String location = null;
        boolean encoded = false;
        try {
            if (failure != null) throw failure;
            if (current.encoder == null) throw new IOException("No frames were captured");
            try (LiveVideoEncoder encoder = current.encoder) {
                current.encoder = null;
                encoder.finish();
            }
            encoded = true;
            String name = "GBCamera_Live_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date())
                    + "_" + UUID.randomUUID().toString().substring(0, 8) + ".mp4";
            location = saveVideo(current.temporaryFile, name);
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
            synchronized (this) {
                if (session == current) session = null;
            }
        }
        final String result = location;
        final Exception error = failure;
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
}
