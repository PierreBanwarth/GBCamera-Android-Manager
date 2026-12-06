package com.mraulio.gbcameramanager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;
import com.mraulio.gbcameramanager.utils.Utils;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class AutomaticBackupInstrumentedTest {
    @Test
    public void preservesSnapshotsAndRotatesOnlyAutomaticBackups() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.mraulio.gbcameramanager.backuptest", context.getPackageName());
        assertTrue(context.getSharedPreferences("capture_sessions", Context.MODE_PRIVATE).edit().clear().commit());
        String root = "Download/GBCamera Backup Test/" + UUID.randomUUID() + "/";
        File databaseFile = context.getDatabasePath("Database");
        assertTrue(databaseFile.getParentFile().exists() || databaseFile.getParentFile().mkdirs());
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(databaseFile, null)) {
            db.enableWriteAheadLogging();
            db.execSQL("DROP TABLE IF EXISTS probe");
            db.execSQL("CREATE TABLE probe (value INTEGER)");
            db.setVersion(7);
            CaptureSessionManager.create(context, "Test session", "test");
            try {
                Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                ContentValues manual = new ContentValues();
                manual.put(MediaStore.Files.FileColumns.RELATIVE_PATH, root + "manual_v7/");
                manual.put(MediaStore.Files.FileColumns.DISPLAY_NAME, "Database");
                manual.put(MediaStore.Files.FileColumns.MIME_TYPE, "application/octet-stream");
                Uri manualBackup = context.getContentResolver().insert(collection, manual);
                assertNotNull(manualBackup);
                ContentValues incomplete = new ContentValues();
                incomplete.put(MediaStore.Files.FileColumns.RELATIVE_PATH, root + "auto_20000101_000000_000_12345678_v7/");
                incomplete.put(MediaStore.Files.FileColumns.DISPLAY_NAME, "media.zip");
                incomplete.put(MediaStore.Files.FileColumns.MIME_TYPE, "application/zip");
                Uri incompleteBackup = context.getContentResolver().insert(collection, incomplete);
                assertNotNull(incompleteBackup);
                for (int i = 0; i < 8; i++) {
                    db.execSQL("INSERT INTO probe VALUES (" + i + ")");
                    Utils.createAutomaticDatabaseBackup(context, root);
                    Thread.sleep(5);
                }
                java.util.Map<String, Uri> databases = new java.util.HashMap<>();
                java.util.Map<String, Uri> wals = new java.util.HashMap<>();
                List<Uri> sessions = new ArrayList<>();
                try (Cursor cursor = context.getContentResolver().query(collection,
                        new String[]{MediaStore.Files.FileColumns._ID,
                                MediaStore.Files.FileColumns.DISPLAY_NAME,
                                MediaStore.Files.FileColumns.RELATIVE_PATH},
                        MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?",
                        new String[]{root + "%"}, null)) {
                    assertNotNull(cursor);
                    while (cursor.moveToNext()) {
                        Uri uri = ContentUris.withAppendedId(collection, cursor.getLong(0));
                        if ("Database".equals(cursor.getString(1))
                                && !cursor.getString(2).equals(root + "manual_v7/")) databases.put(cursor.getString(2), uri);
                        if ("Database-wal".equals(cursor.getString(1))) wals.put(cursor.getString(2), uri);
                        if ("capture_sessions.json".equals(cursor.getString(1))) sessions.add(uri);
                    }
                }
                assertEquals(7, databases.size());
                assertEquals(7, sessions.size());
                try (Cursor cursor = context.getContentResolver().query(manualBackup, null, null, null, null)) {
                    assertNotNull(cursor);
                    assertTrue(cursor.moveToFirst());
                }
                try (Cursor cursor = context.getContentResolver().query(incompleteBackup, null, null, null, null)) {
                    assertNotNull(cursor);
                    assertTrue(cursor.moveToFirst());
                }
                java.util.Set<Integer> counts = new java.util.HashSet<>();
                for (String path : databases.keySet()) {
                    File copy = File.createTempFile("backup-test", ".db", context.getCacheDir());
                    File wal = new File(copy.getPath() + "-wal");
                    File shm = new File(copy.getPath() + "-shm");
                    try {
                        copyUri(context, databases.get(path), copy);
                        if (wals.containsKey(path)) copyUri(context, wals.get(path), wal);
                        try (SQLiteDatabase restored = SQLiteDatabase.openDatabase(copy.getPath(), null,
                                SQLiteDatabase.OPEN_READWRITE);
                             Cursor cursor = restored.rawQuery("SELECT count(*) FROM probe", null)) {
                            assertTrue(cursor.moveToFirst());
                            counts.add(cursor.getInt(0));
                        }
                    } finally {
                        assertTrue(copy.delete());
                        if (wal.exists()) assertTrue(wal.delete());
                        if (shm.exists()) assertTrue(shm.delete());
                    }

                }
                assertEquals(new java.util.HashSet<>(java.util.Arrays.asList(2, 3, 4, 5, 6, 7, 8)), counts);
                String exported = CaptureSessionManager.exportBackup(context);
                CaptureSessionManager.create(context, "Another session", "another");
                CaptureSessionManager.restoreBackup(context, exported);
                assertEquals(1, CaptureSessionManager.sessions(context).size());
                assertEquals("Test session", CaptureSessionManager.active(context).title);
            } finally {
                Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                context.getContentResolver().delete(collection,
                        MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?", new String[]{root + "%"});
            }
        }

    }

    private static void copyUri(Context context, Uri uri, File file) throws Exception {
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(file)) {
            assertNotNull(input);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }
}
