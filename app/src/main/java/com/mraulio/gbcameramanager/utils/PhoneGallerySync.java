package com.mraulio.gbcameramanager.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import com.mraulio.gbcameramanager.telemetry.Telemetry;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Inserts newly captured or imported gallery photos into the phone's media
 * store (MediaStore.Images) so they appear in Google Photos and the system
 * gallery without opening the app. The in-app photo (Room) stays the single
 * source of truth; this is a one-way, best-effort mirror.
 *
 * <ul>
 * <li>Android 10+ (scoped storage): MediaStore.Images insert with
 * RELATIVE_PATH "Pictures/GBCamera Manager/", no storage permission needed.</li>
 * <li>Android 6-9 (legacy): the app holds no WRITE_EXTERNAL_STORAGE, so the
 * PNG is written to the app-specific external Pictures folder and announced
 * to the media scanner; gallery apps index it from there.</li>
 * </ul>
 *
 * <p>Never throws: a failed insertion is logged and telemetry-recorded, and
 * the in-app save (Room) continues unaffected. A photo whose hash already
 * has a mirrored file is skipped instead of duplicated.</p>
 */
public final class PhoneGallerySync {

    private static final String TAG = "PhoneGallerySync";
    private static final String MAIN_FOLDER_NAME = "GBCamera Manager";
    private static final String PNG_MIME = "image/png";

    private PhoneGallerySync() {
    }

    /**
     * Display name of one mirrored photo. Deterministic per (hash, second):
     * "GBCamera_yyyyMMdd_HHmmss_<hash8>.png". Pure and JVM-testable.
     */
    public static String buildPhotoDisplayName(String imageHashCode, long timestampMs) {
        String hash = imageHashCode == null ? "" : imageHashCode.trim();
        String shortHash = hash.length() > 8 ? hash.substring(0, 8) : hash;
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
                .format(new Date(timestampMs));
        return "GBCamera_" + stamp + "_" + shortHash + ".png";
    }

    /**
     * True when the phone gallery already holds a mirror of this photo
     * (any file of our folder whose name ends with this hash). Pure.
     */
    public static boolean isMirrorName(String displayName, String imageHashCode) {
        String hash = imageHashCode == null ? "" : imageHashCode.trim();
        String shortHash = hash.length() > 8 ? hash.substring(0, 8) : hash;
        if (shortHash.isEmpty()) return false;
        return displayName != null && displayName.endsWith("_" + shortHash + ".png");
    }

    /**
     * Inserts one rendered photo into the phone gallery. Best-effort and
     * failure-tolerant: returns false instead of throwing when the bitmap
     * is unusable or the media store rejects the file.
     */
    public static boolean insertPhoto(Context context, Bitmap bitmap, String imageHashCode) {
        if (context == null || bitmap == null || bitmap.isRecycled()) return false;
        Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        String displayName = buildPhotoDisplayName(imageHashCode, System.currentTimeMillis());
        boolean inserted;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            inserted = insertScoped(appContext, bitmap, displayName, imageHashCode);
        } else {
            inserted = insertLegacy(appContext, bitmap, displayName);
        }
        recordResult(inserted);
        return inserted;
    }

    private static boolean insertScoped(Context context, Bitmap bitmap,
                                        String displayName, String imageHashCode) {
        String relativePath = android.os.Environment.DIRECTORY_PICTURES + "/" + MAIN_FOLDER_NAME + "/";
        if (findMirrorUri(context, relativePath, imageHashCode) != null) {
            return false; // already mirrored, do not duplicate
        }
        byte[] png = encodePng(bitmap);
        try (InputStream input = new ByteArrayInputStream(png)) {
            Utils.saveLiveFrameToDeviceGallery(context, input, displayName);
        } catch (IOException error) {
            Log.w(TAG, "Could not add photo " + displayName + " to the phone gallery", error);
            return false;
        }
        return true;
    }

    private static boolean insertLegacy(Context context, Bitmap bitmap, String displayName) {
        // No WRITE_EXTERNAL_STORAGE (scoped-storage project): mirror into the
        // app-specific external Pictures folder and let the media scanner index
        // it, which is what gallery apps read on Android 6-9.
        File directory = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
        if (directory == null) return false;
        File folder = new File(directory, MAIN_FOLDER_NAME);
        if (!folder.isDirectory() && !folder.mkdirs()) return false;
        File destination = new File(folder, displayName);
        if (destination.exists()) return false; // already mirrored
        try (FileOutputStream out = new FileOutputStream(destination)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
        } catch (IOException error) {
            Log.w(TAG, "Could not add photo " + displayName + " to the phone gallery", error);
            return false;
        }
        MediaScannerConnection.scanFile(context, new String[]{destination.getAbsolutePath()},
                new String[]{PNG_MIME}, null);
        return true;
    }

    /** Existing media-store mirror of this photo hash, or null. Q+ only. */
    private static Uri findMirrorUri(Context context, String relativePath, String imageHashCode) {
        String hash = imageHashCode == null ? "" : imageHashCode.trim();
        String shortHash = hash.length() > 8 ? hash.substring(0, 8) : hash;
        if (shortHash.isEmpty()) return null;
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String selection = MediaStore.Images.Media.RELATIVE_PATH + "=? AND "
                + MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?";
        String[] args = new String[]{relativePath, "%\\_" + shortHash + ".png"};
        try (android.database.Cursor cursor = context.getContentResolver()
                .query(collection, new String[]{MediaStore.Images.Media._ID},
                        selection, args, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                return Uri.withAppendedPath(collection, String.valueOf(id));
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not query the phone gallery for hash " + shortHash, error);
        }
        return null;
    }

    private static byte[] encodePng(Bitmap bitmap) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer);
        return buffer.toByteArray();
    }

    private static void recordResult(boolean success) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("success", success);
        } catch (JSONException ignored) {
        }
        Telemetry.record("phone_gallery_photo_added", payload);
    }
}
