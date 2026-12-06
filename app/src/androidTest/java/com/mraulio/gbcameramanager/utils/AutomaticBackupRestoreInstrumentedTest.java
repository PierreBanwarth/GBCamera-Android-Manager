package com.mraulio.gbcameramanager.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.provider.MediaStore;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class AutomaticBackupRestoreInstrumentedTest {
    @Test
    public void restoresDatabaseAndCaptureSessions() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.mraulio.gbcameramanager.backuptest", context.getPackageName());
        assertTrue(context.getSharedPreferences("capture_sessions", Context.MODE_PRIVATE).edit().clear().commit());
        assertTrue(context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                .edit().putInt("backup_test_setting", 17).commit());
        String root = "Download/GBCamera Backup Test/" + UUID.randomUUID() + "/";
        File file = context.getDatabasePath("Database");
        assertTrue(file.getParentFile().exists() || file.getParentFile().mkdirs());
        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String videoName = "GBCamera_Live_test_" + UUID.randomUUID() + ".mp4";
        Uri video = Utils.saveLiveVideoToDeviceGallery(context,
                new ByteArrayInputStream("video-probe".getBytes(StandardCharsets.UTF_8)), videoName).getUri();
        File privateFile = new File(context.getFilesDir(), "backup-probe.txt");
        File existingFile = new File(context.getFilesDir(), "backup-existing-probe.txt");
        try {
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
                db.enableWriteAheadLogging();
                db.execSQL("DROP TABLE IF EXISTS restore_probe");
                db.execSQL("CREATE TABLE restore_probe (value INTEGER)");
                db.execSQL("INSERT INTO restore_probe VALUES (42)");
                db.setVersion(7);
                CaptureSessionManager.create(context, "Original", "original");
                try (FileOutputStream output = new FileOutputStream(privateFile)) {
                    output.write("private-probe".getBytes(StandardCharsets.UTF_8));
                }
                try (FileOutputStream output = new FileOutputStream(existingFile)) {
                    output.write("old".getBytes(StandardCharsets.UTF_8));
                }
                Utils.createAutomaticDatabaseBackup(context, root, true);
                try (FileOutputStream output = new FileOutputStream(existingFile)) {
                    output.write("new".getBytes(StandardCharsets.UTF_8));
                }
                db.execSQL("UPDATE restore_probe SET value = 99");
                CaptureSessionManager.create(context, "Later", "later");
                assertTrue(context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                        .edit().putInt("backup_test_setting", 99).commit());
            }
            assertEquals(1, context.getContentResolver().delete(video, null, null));
            video = null;
            assertTrue(privateFile.delete());
            String path;
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns.RELATIVE_PATH},
                    MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ? AND "
                            + MediaStore.Files.FileColumns.DISPLAY_NAME + "=?",
                    new String[]{root + "%", "Database"}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                path = cursor.getString(0);
            }
            Utils.restoreDatabaseFiles(context, new Utils.DatabaseBackupEntry(
                    "test_v7", 7, null, path, null));
            try (SQLiteDatabase restored = SQLiteDatabase.openDatabase(file.getPath(), null,
                    SQLiteDatabase.OPEN_READONLY);
                 Cursor cursor = restored.rawQuery("SELECT value FROM restore_probe", null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(42, cursor.getInt(0));
            }
            assertEquals(1, CaptureSessionManager.sessions(context).size());
            assertEquals("Original", CaptureSessionManager.active(context).title);
            assertEquals(17, context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                    .getInt("backup_test_setting", 0));
            assertTrue(privateFile.isFile());
            try (InputStream input = new java.io.FileInputStream(existingFile)) {
                byte[] content = new byte[3];
                assertEquals(3, input.read(content));
                assertEquals("new", new String(content, StandardCharsets.UTF_8));
            }
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.RELATIVE_PATH + "=? AND "
                            + MediaStore.Files.FileColumns.DISPLAY_NAME + "=?",
                    new String[]{"Movies/GBCamera Manager/", videoName}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                video = android.content.ContentUris.withAppendedId(collection, cursor.getLong(0));
                try (InputStream input = context.getContentResolver().openInputStream(video)) {
                    assertNotNull(input);
                    byte[] content = new byte[11];
                    assertEquals(11, input.read(content));
                    assertEquals("video-probe", new String(content, StandardCharsets.UTF_8));
                }
            }
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                    SQLiteDatabase.OPEN_READWRITE)) {
                db.execSQL("UPDATE restore_probe SET value = 77");
            }
            CaptureSessionManager.create(context, "Current session", "current");
            assertTrue(context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                    .edit().putInt("backup_test_setting", 66).commit());
            Uri settings;
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.RELATIVE_PATH + "=? AND "
                            + MediaStore.Files.FileColumns.DISPLAY_NAME + "=?",
                    new String[]{path, "settings.json"}, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                settings = android.content.ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
            try (OutputStream output = context.getContentResolver().openOutputStream(settings, "wt")) {
                assertNotNull(output);
                output.write("invalid settings".getBytes(StandardCharsets.UTF_8));
            }
            try {
                Utils.restoreDatabaseFiles(context, new Utils.DatabaseBackupEntry(
                        "test_v7", 7, null, path, null));
                throw new AssertionError("Corrupt settings must fail restoration");
            } catch (IOException | RuntimeException expected) {
                // Verify the live state is rolled back below.
            }
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                    SQLiteDatabase.OPEN_READONLY);
                 Cursor cursor = db.rawQuery("SELECT value FROM restore_probe", null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(77, cursor.getInt(0));
            }
            assertEquals("Current session", CaptureSessionManager.active(context).title);
            assertEquals(66, context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                    .getInt("backup_test_setting", 0));
        } finally {
            if (video != null) context.getContentResolver().delete(video, null, null);
            if (privateFile.exists()) assertTrue(privateFile.delete());
            if (existingFile.exists()) assertTrue(existingFile.delete());
            context.getContentResolver().delete(collection,
                    MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?", new String[]{root + "%"});
        }
    }
}
