package com.mraulio.gbcameramanager.ui.gallery;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import androidx.core.content.FileProvider;
import androidx.documentfile.provider.DocumentFile;

import com.mraulio.gbcameramanager.utils.Utils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class LiveVideoLibrary {
    private static final String PREFIX = "GBCamera_Live_";
    private static final String MOVIES_PATH = Environment.DIRECTORY_MOVIES + "/GBCamera Manager/";
    private static final String LEGACY_PATH = Environment.DIRECTORY_DOWNLOADS + "/GBCamera Manager/Images/";
    private static final String MIGRATED = "migrated";
    private static final String DELETED = "deleted_names";
    private static final String RAW_SUFFIX = ".gbcamraw";

    public static final class Video {
        public final String name;
        public final Uri uri;

        public Video(String name, Uri uri) {
            this.name = name;
            this.uri = uri;
        }
    }

    public static synchronized List<Video> load(Context context) throws IOException {
        Map<String, Video> videos = new TreeMap<>(Collections.reverseOrder());
        List<Video> oldVideos = new ArrayList<>();
        Set<String> deleted = context.getSharedPreferences("live_video_library", Context.MODE_PRIVATE)
                .getStringSet(DELETED, Collections.emptySet());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String[] columns = {MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.RELATIVE_PATH};
            String selection = MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? AND ("
                    + MediaStore.Files.FileColumns.RELATIVE_PATH + "=? OR "
                    + MediaStore.Files.FileColumns.RELATIVE_PATH + "=?) AND "
                    + MediaStore.Files.FileColumns.IS_PENDING + "=0";
            try (Cursor cursor = context.getContentResolver().query(collection, columns, selection,
                    new String[]{"%" + PREFIX + "%.mp4", MOVIES_PATH, LEGACY_PATH}, null)) {
                if (cursor == null) throw new IOException("Unable to query videos");
                while (cursor.moveToNext()) {
                    String name = cursor.getString(1);
                    if (!isLiveVideo(name) || deleted.contains(name)) continue;
                    Video video = new Video(name, ContentUris.withAppendedId(collection, cursor.getLong(0)));
                    if (MOVIES_PATH.equals(cursor.getString(2))) videos.put(name, video);
                    else oldVideos.add(video);
                }
            }
        } else {
            File directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            File[] files = directory == null ? null : directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (isLiveVideo(file.getName()) && !deleted.contains(file.getName())) {
                        videos.put(file.getName(), new Video(file.getName(), FileProvider.getUriForFile(
                                context, context.getPackageName() + ".fileprovider", file)));
                    }
                }
            }
        }

        Uri treeUri = Utils.getStoredExportTreeUri();
        if (treeUri != null) {
            DocumentFile directory = DocumentFile.fromTreeUri(context, treeUri);
            if (directory == null || !directory.isDirectory() || !directory.canRead()) {
                throw new IOException("Unable to read configured export folder");
            }
            for (DocumentFile file : directory.listFiles()) {
                String name = file.getName();
                if (file.isFile() && isLiveVideo(name) && !deleted.contains(name)) {
                    oldVideos.add(new Video(name, file.getUri()));
                }
            }
        }

        SharedPreferences preferences = context.getSharedPreferences("live_video_library", Context.MODE_PRIVATE);
        Set<String> migrated = new HashSet<>(preferences.getStringSet(MIGRATED, Collections.emptySet()));
        for (Video old : oldVideos) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !migrated.contains(old.uri.toString())) {
                if (!videos.containsKey(old.name)) {
                    try (InputStream input = context.getContentResolver().openInputStream(old.uri)) {
                        if (input == null) throw new IOException("Unable to read video " + old.name);
                        Utils.SavedExportEntry copy = Utils.saveLiveVideoToDeviceGallery(context, input, old.name);
                        videos.put(old.name, new Video(old.name, copy.getUri()));
                    }
                }
                migrated.add(old.uri.toString());
                if (!preferences.edit().putStringSet(MIGRATED, migrated).commit()) {
                    throw new IOException("Unable to save video migration state");
                }
            }
            if (!videos.containsKey(old.name)) videos.put(old.name, old);
        }
        return new ArrayList<>(videos.values());
    }

    private static boolean isLiveVideo(String name) {
        return name != null && name.contains(PREFIX) && name.endsWith(".mp4");
    }

    /** Sidecar file name holding the raw 2-bit captures of a saved live video, or null. */
    static String rawArchiveNameFor(String videoName) {
        if (videoName == null || !videoName.endsWith(".mp4")) return null;
        return videoName.substring(0, videoName.length() - 4) + RAW_SUFFIX;
    }

    /** Finds the raw archive of a live video in the primary Movies folder, or null. */
    public static synchronized Uri findRawArchive(Context context, String videoName) {
        String name = rawArchiveNameFor(videoName);
        if (name == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String selection = MediaStore.Files.FileColumns.DISPLAY_NAME + "=? AND "
                    + MediaStore.Files.FileColumns.RELATIVE_PATH + "=? AND "
                    + MediaStore.Files.FileColumns.IS_PENDING + "=0";
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID}, selection,
                    new String[]{name, MOVIES_PATH}, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    return ContentUris.withAppendedId(collection, cursor.getLong(0));
                }
            } catch (RuntimeException error) {
                return null;
            }
            return null;
        }
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        File file = directory == null ? null : new File(directory, name);
        if (file != null && file.isFile()) {
            return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
        }
        return null;
    }

    private static void deleteRawArchive(Context context, String videoName) {
        Uri rawArchive = findRawArchive(context, videoName);
        if (rawArchive == null) return;
        try {
            context.getContentResolver().delete(rawArchive, null, null);
        } catch (RuntimeException error) {
            Log.w("LiveVideoLibrary", "Could not delete the raw archive of " + videoName, error);
        }
    }

    static synchronized void setDeleted(Context context, String name, boolean deleted) throws IOException {
        SharedPreferences preferences = context.getSharedPreferences("live_video_library", Context.MODE_PRIVATE);
        Set<String> names = new HashSet<>(preferences.getStringSet(DELETED, Collections.emptySet()));
        if (deleted) names.add(name);
        else names.remove(name);
        if (!preferences.edit().putStringSet(DELETED, names).commit()) {
            throw new IOException("Unable to save deleted video state");
        }
    }

    static synchronized void deleteDisplayedVideo(Context context, Video video) throws IOException {
        setDeleted(context, video.name, true);
        try {
            if (context.getContentResolver().delete(video.uri, null, null) != 1) {
                throw new IOException("Video file was not deleted");
            }
        } catch (RuntimeException | IOException error) {
            try {
                setDeleted(context, video.name, false);
            } catch (IOException rollback) {
                error.addSuppressed(rollback);
            }
            throw error;
        }
        deleteRawArchive(context, video.name);
    }
}
