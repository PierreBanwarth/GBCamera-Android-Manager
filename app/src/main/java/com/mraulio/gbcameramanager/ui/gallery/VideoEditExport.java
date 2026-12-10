package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.util.Log;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;

import com.mraulio.gbcameramanager.gbxcart.LiveCameraRecording;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

@UnstableApi
final class VideoEditExport {
    interface Listener {
        void onSaved(String location);
        void onError(Throwable error);
    }

    private static final String TAG = "VideoEditExport";
    private final Context context;
    private final Listener listener;
    private Transformer transformer;
    private File temporary;
    private volatile boolean publishing;

    VideoEditExport(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start(Uri uri, long startMs, long endMs, float speed, boolean removeAudio) throws IOException {
        if (startMs < 0 || endMs <= startMs || speed <= 0) {
            throw new IllegalArgumentException("Invalid video edit range or speed");
        }
        cancel();
        temporary = File.createTempFile("gbcamera-edit-", ".mp4", context.getCacheDir());
        try {
            EditedMediaItem edited = buildEditedItem(uri, startMs, endMs, speed, removeAudio);
            transformer = new Transformer.Builder(context).addListener(new Transformer.Listener() {
                @Override
                public void onCompleted(Composition composition, ExportResult result) {
                    transformer = null;
                    publish();
                }

                @Override
                public void onError(Composition composition, ExportResult result, ExportException error) {
                    transformer = null;
                    discardTemporary();
                    listener.onError(error);
                }
            }).build();
            transformer.start(edited, temporary.getAbsolutePath());
        } catch (RuntimeException error) {
            transformer = null;
            discardTemporary();
            throw error;
        }
    }

    static EditedMediaItem buildEditedItem(Uri uri, long startMs, long endMs, float speed, boolean removeAudio) {
        MediaItem media = new MediaItem.Builder().setUri(uri)
                .setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs).setEndPositionMs(endMs).build())
                .build();
        SpeedProvider speedProvider = new SpeedProvider() {
            @Override public float getSpeed(long timeUs) { return speed; }
            @Override public long getNextSpeedChangeTimeUs(long timeUs) { return C.TIME_UNSET; }
        };
        return new EditedMediaItem.Builder(media)
                .setSpeed(speedProvider).setRemoveAudio(removeAudio).build();
    }

    void cancel() {
        Transformer current = transformer;
        transformer = null;
        if (current != null) {
            current.cancel();
        }
        discardTemporary();
    }

    private void publish() {
        publishing = true;
        File source = temporary;
        new AppTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                String name = "GBCamera_Live_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
                        .format(new Date()) + "_edit_" + UUID.randomUUID() + ".mp4";
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        try (FileInputStream input = new FileInputStream(source)) {
                            Utils.saveLiveVideoToDeviceGallery(context, input, name);
                        }
                        return Environment.DIRECTORY_MOVIES + "/GBCamera Manager/" + name;
                    }
                    File directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                    if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
                        throw new IOException("Video directory is unavailable");
                    }
                    File destination = new File(directory, name);
                    try (FileInputStream input = new FileInputStream(source);
                         FileOutputStream output = new FileOutputStream(destination)) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    } catch (IOException error) {
                        if (destination.exists() && !destination.delete()) {
                            error.addSuppressed(new IOException("Could not remove incomplete video"));
                        }
                        throw error;
                    }
                    return destination.getAbsolutePath();
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }

            @Override
            protected void onPostExecute(String location) {
                publishing = false;
                discardTemporary();
                context.sendBroadcast(new Intent(LiveCameraRecording.ACTION_VIDEO_SAVED)
                        .setPackage(context.getPackageName()));
                listener.onSaved(location);
            }

            @Override
            protected void onError(Throwable error) {
                publishing = false;
                Log.e(TAG, "Could not publish video; temporary copy retained: " + source, error);
                listener.onError(new IOException("Temporary copy: " + source.getAbsolutePath(), error));
            }
        }.execute();
    }

    private void discardTemporary() {
        if (!publishing && temporary != null && temporary.exists() && !temporary.delete()) {
            Log.w(TAG, "Could not delete temporary video " + temporary);
        }
        if (!publishing) temporary = null;
    }
}
