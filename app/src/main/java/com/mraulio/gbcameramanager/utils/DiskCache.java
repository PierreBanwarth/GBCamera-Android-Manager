package com.mraulio.gbcameramanager.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Class to manage the images cache.
 *
 * Keys are hashed (SHA-256) before being used as file names so a key can never
 * escape the cache directory, and the cache is bounded: oldest entries are
 * evicted once MAX_CACHE_BYTES is exceeded.
 */
public class DiskCache {

    private static final String TAG = "DiskCache";

    public static final String CACHE_DIR_NAME = "images_cache";
    private static final long MAX_CACHE_BYTES = 64L * 1024 * 1024;

    private final File cacheDir;

    public DiskCache(Context context) {
        cacheDir = new File(context.getCacheDir(), CACHE_DIR_NAME);
        if (!cacheDir.exists()) {
            cacheDir.mkdirs();
        }
    }

    public void put(String key, Bitmap bitmap) {
        if (key == null || bitmap == null || bitmap.isRecycled()) return;
        File file = new File(cacheDir, hashedKey(key));
        try (FileOutputStream outputStream = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
            evictIfNeeded();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not write cache entry", e);
        }
    }

    public Bitmap get(String key) {
        if (key == null) return null;
        File file = new File(cacheDir, hashedKey(key));
        if (!file.isFile()) {
            return null;
        }
        file.setLastModified(System.currentTimeMillis());
        try (FileInputStream inputStream = new FileInputStream(file)) {
            return BitmapFactory.decodeStream(inputStream);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not read cache entry", e);
            return null;
        }
    }

    public boolean remove(String key) {
        if (key == null) return false;
        File file = new File(cacheDir, hashedKey(key));
        return !file.exists() || file.delete();
    }

    private void evictIfNeeded() {
        File[] files = cacheDir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File file : files) total += file.length();
        if (total <= MAX_CACHE_BYTES) return;
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                return Long.compare(left.lastModified(), right.lastModified());
            }
        });
        for (File file : files) {
            if (total <= MAX_CACHE_BYTES) break;
            long length = file.length();
            if (file.delete()) total -= length;
        }
    }

    private static String hashedKey(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is always available on Android; keep a filesystem-safe fallback anyway.
            return "k" + Integer.toHexString(key.hashCode());
        }
    }
}
