package com.mraulio.gbcameramanager.samba;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.room.Room;

import com.mraulio.gbcameramanager.db.AppDatabase;
import com.mraulio.gbcameramanager.gameboycameralib.codecs.ImageCodec;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.model.ImageData;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;
import com.mraulio.gbcameramanager.ui.gallery.LiveVideoLibrary;
import com.mraulio.gbcameramanager.utils.Utils;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbException;
import jcifs.smb.SmbFile;
import jcifs.smb.SmbFileOutputStream;

final class SambaSyncEngine {
    interface Progress {
        void onProgress(int uploaded, int skipped, String fileName);
    }

    static final class Result {
        final int uploaded;
        final int skipped;

        Result(int uploaded, int skipped) {
            this.uploaded = uploaded;
            this.skipped = skipped;
        }
    }

    static Result sync(Context context, SambaConfigStore.Config config, Progress progress) throws Exception {
        if (config.server.isEmpty() || config.share.isEmpty()) {
            throw new IllegalArgumentException("Configure a Samba server and share first");
        }
        CIFSContext base = new BaseContext(new PropertyConfiguration(smbProperties()));
        CIFSContext authenticated = base.withCredentials(new NtlmPasswordAuthenticator(
                config.domain, config.username, config.password));
        SmbFile remoteDirectory = new SmbFile(config.rootUrl(), authenticated);
        if (!remoteDirectory.exists()) remoteDirectory.mkdirs();
        if (!remoteDirectory.isDirectory()) throw new IOException("The Samba target is not a directory");

        Set<String> existing = existingNames(remoteDirectory);
        int uploaded = 0;
        int skipped = 0;
        AppDatabase shared = StaticValues.db;
        AppDatabase database = shared != null && shared.isOpen() ? shared
                : Room.databaseBuilder(context.getApplicationContext(), AppDatabase.class, "Database")
                .addMigrations(AppDatabase.MIGRATION_9_10)
                .build();
        boolean ownDatabase = database != shared;
        try {
            Map<String, GbcPalette> palettes = new HashMap<>();
            for (GbcPalette palette : database.paletteDao().getAll()) palettes.put(palette.getPaletteId(), palette);
            Map<String, byte[]> imageData = new HashMap<>();
            for (ImageData data : database.imageDataDao().getAll()) imageData.put(data.getImageId(), data.getData());
            for (GbcImage image : database.imageDao().getAll()) {
                byte[] raw = imageData.get(image.getHashCode());
                if (raw == null || raw.length == 0) continue;
                String name = imageFileName(context, image);
                if (existing.contains(name.toLowerCase(Locale.ROOT))) {
                    skipped++;
                    progress.onProgress(uploaded, skipped, name);
                    continue;
                }
                byte[] png = renderImagePng(image, raw, palettes);
                upload(remoteDirectory, name, new ByteArrayInputStream(png));
                existing.add(name.toLowerCase(Locale.ROOT));
                uploaded++;
                progress.onProgress(uploaded, skipped, name);
            }
        } finally {
            if (ownDatabase) database.close();
        }

        ContentResolver resolver = context.getContentResolver();
        for (LiveVideoLibrary.Video video : LiveVideoLibrary.load(context)) {
            String name = sanitizeFileName(video.name);
            if (existing.contains(name.toLowerCase(Locale.ROOT))) {
                skipped++;
                progress.onProgress(uploaded, skipped, name);
                continue;
            }
            try (InputStream input = resolver.openInputStream(video.uri)) {
                if (input == null) throw new IOException("Could not open video " + name);
                upload(remoteDirectory, name, input);
            }
            existing.add(name.toLowerCase(Locale.ROOT));
            uploaded++;
            progress.onProgress(uploaded, skipped, name);
        }
        return new Result(uploaded, skipped);
    }

    private static Properties smbProperties() {
        Properties properties = new Properties();
        properties.setProperty("jcifs.smb.client.minVersion", "SMB210");
        properties.setProperty("jcifs.smb.client.maxVersion", "SMB210");
        properties.setProperty("jcifs.smb.client.responseTimeout", "30000");
        properties.setProperty("jcifs.smb.client.connTimeout", "10000");
        return properties;
    }

    private static Set<String> existingNames(SmbFile directory) throws SmbException {
        Set<String> names = new HashSet<>();
        for (SmbFile file : directory.listFiles()) names.add(file.getName().toLowerCase(Locale.ROOT));
        return names;
    }

    private static byte[] renderImagePng(GbcImage image, byte[] raw, Map<String, GbcPalette> palettes)
            throws IOException {
        GbcPalette palette = palettes.get(image.getPaletteId());
        if (palette == null || palette.getPaletteColorsInt() == null) {
            palette = palettes.get("bw");
        }
        if (palette == null || palette.getPaletteColorsInt() == null) {
            throw new IOException("No palette available for photo " + image.getHashCode());
        }
        byte[] normalized = Utils.scaleBorderlessGbcImageToFullFrame(raw);
        int height = Utils.getGbcImageHeight(normalized);
        ImageCodec decoder = new ImageCodec(Utils.GB_CAMERA_IMAGE_WIDTH, height);
        Bitmap decoded = decoder.decodeWithPalette(palette.getPaletteColorsInt(), normalized, image.isInvertPalette());
        Bitmap bitmap = Utils.rotateBitmap(decoded, image);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Could not encode photo " + image.getHashCode());
            }
            return output.toByteArray();
        } finally {
            bitmap.recycle();
            if (bitmap != decoded) decoded.recycle();
            output.close();
        }
    }

    private static String imageFileName(Context context, GbcImage image) {
        CaptureSession session = CaptureSessionManager.forMediaName(context, image.getName());
        String prefix = session == null ? "GBCamera" : session.prefix;
        long timestamp = image.getCreationDate() == null ? System.currentTimeMillis() : image.getCreationDate().getTime();
        String date = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date(timestamp));
        String hash = image.getHashCode() == null ? "image" : image.getHashCode();
        if (hash.length() > 10) hash = hash.substring(0, 10);
        return sanitizeFileName(prefix + "_" + date + "_" + hash + ".png");
    }

    private static String sanitizeFileName(String fileName) {
        String safe = fileName == null ? "media" : fileName.replaceAll("[\\\\/:*?\"<>|]", "_")
            .replaceAll("\\p{Cntrl}", "_").trim();
        while (safe.startsWith(".")) safe = safe.substring(1);
        return safe.isEmpty() ? "media" : safe;
    }

    private static void upload(SmbFile directory, String fileName, InputStream input) throws IOException {
        SmbFile target;
        try {
            target = new SmbFile(directory, encodeFileName(fileName));
        } catch (MalformedURLException e) {
            throw new IOException("Invalid Samba destination name", e);
        }
        try (InputStream source = input; OutputStream output = new SmbFileOutputStream(target)) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = source.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }

    private static String encodeFileName(String name) {
        StringBuilder encoded = new StringBuilder();
        for (byte value : name.getBytes(StandardCharsets.UTF_8)) {
            int unsigned = value & 0xFF;
            if ((unsigned >= 'a' && unsigned <= 'z') || (unsigned >= 'A' && unsigned <= 'Z')
                    || (unsigned >= '0' && unsigned <= '9') || "-_.()".indexOf(unsigned) >= 0) {
                encoded.append((char) unsigned);
            } else {
                encoded.append('%').append(String.format(Locale.ROOT, "%02X", unsigned));
            }
        }
        return encoded.toString();
    }

    private SambaSyncEngine() {
    }
}