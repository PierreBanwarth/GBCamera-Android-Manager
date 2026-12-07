package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import com.mraulio.gbcameramanager.utils.Utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;

final class LiveVideoFrameExporter {
    private LiveVideoFrameExporter() {}

    static String export(Context context, Uri video, long timeUs) throws IOException {
        if (timeUs < 0) throw new IllegalArgumentException("Invalid video timestamp");
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        Bitmap frame;
        try {
            retriever.setDataSource(context, video);
            frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST);
        } finally {
            retriever.release();
        }
        if (frame == null) throw new IOException("Video frame is unavailable");
        try {
            return savePngCopy(context, frame, "GBCamera_Frame_");
        } finally {
            frame.recycle();
        }
    }

    static String savePngCopy(Context context, Bitmap bitmap, String prefix) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) {
            throw new IOException("Could not encode image as PNG");
        }
        String name = prefix + UUID.randomUUID() + ".png";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Utils.saveLiveFrameToDeviceGallery(context, new ByteArrayInputStream(bytes.toByteArray()), name);
            return Environment.DIRECTORY_PICTURES + "/GBCamera Manager/" + name;
        }
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Picture directory is unavailable");
        }
        File output = new File(directory, name);
        try (FileOutputStream stream = new FileOutputStream(output)) {
            bytes.writeTo(stream);
        } catch (IOException e) {
            if (output.exists() && !output.delete()) {
                e.addSuppressed(new IOException("Could not remove incomplete image " + output));
            }
            throw e;
        }
        return output.getAbsolutePath();
    }
}
