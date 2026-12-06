package com.mraulio.gbcameramanager.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class MediaBackupDocumentInstrumentedTest {
    @Test
    public void includesNestedDocumentsButExcludesBackupDirectories() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context test = InstrumentationRegistry.getInstrumentation().getContext();
        assertEquals("com.mraulio.gbcameramanager.backuptest", context.getPackageName());
        Uri tree = DocumentsContract.buildTreeDocumentUri(
                test.getPackageName() + ".backupprovider", "root");
        updateGrant(context, test, "grant");
        assertTrue(context.getSharedPreferences("Preferences", Context.MODE_PRIVATE).edit()
                .putString("export_tree_uri", tree.toString()).commit());
        File archive = File.createTempFile("document-backup-test", ".zip", context.getCacheDir());
        try {
            MediaBackup.create(context, archive, false);
            try (ZipFile zip = new ZipFile(archive)) {
                ZipEntry entry = zip.getEntry("custom/nested/probe.txt");
                assertNotNull(entry);
                assertNull(zip.getEntry("custom/DB Backup/excluded.txt"));
                try (InputStream input = zip.getInputStream(entry)) {
                    ByteArrayOutputStream data = new ByteArrayOutputStream();
                    byte[] buffer = new byte[32];
                    int count;
                    while ((count = input.read(buffer)) != -1) data.write(buffer, 0, count);
                    assertEquals("document-probe", new String(data.toByteArray(), StandardCharsets.UTF_8));
                }
            }
        } finally {
            assertTrue(context.getSharedPreferences("Preferences", Context.MODE_PRIVATE).edit()
                    .remove("export_tree_uri").commit());
            updateGrant(context, test, "revoke");
            assertTrue(archive.delete());
        }
    }

    private static void updateGrant(Context context, Context test, String action) throws InterruptedException {
        CountDownLatch completed = new CountDownLatch(1);
        Intent intent = new Intent(action).setClassName(test.getPackageName(), TestGrantReceiver.class.getName());
        context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context receiverContext, Intent result) { completed.countDown(); }
        }, new Handler(Looper.getMainLooper()), 0, null, null);
        assertTrue("Test permission broadcast timed out", completed.await(10, TimeUnit.SECONDS));
    }
}
