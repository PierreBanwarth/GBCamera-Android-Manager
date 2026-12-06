package com.mraulio.gbcameramanager.backup;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.DocumentsContract;
import android.webkit.MimeTypeMap;
import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.util.zip.CRC32;

public final class MediaBackup {
    public static final String FILE_NAME = "media.zip";
    public static final String DOWNLOAD_TREE = "download_tree_uri";
    private static final String[] SHARED_ROOTS = {
            "Movies/GBCamera Manager/", "Pictures/GBCamera Manager/"
    };

    public static void create(Context context, File destination, boolean requireDownloadFolder) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(destination))) {
            zip.setLevel(0);
            Set<String> names = new HashSet<>();
            ContentResolver resolver = context.getContentResolver();
            Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String[] projection = {MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.DISPLAY_NAME};
            for (String root : SHARED_ROOTS) {
                String selection = MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ? AND "
                        + MediaStore.Files.FileColumns.IS_PENDING + "=0";
                try (Cursor cursor = resolver.query(collection, projection, selection,
                        new String[]{root + "%"}, null)) {
                    if (cursor == null) throw new IOException("Unable to list media in " + root);
                    while (cursor.moveToNext()) {
                        String path = cursor.getString(1);
                        String name = cursor.getString(2);
                        if (path == null || !path.startsWith(root) || name == null) continue;
                        if (path.startsWith("Download/GBCamera Manager/DB Backup/")) continue;
                        String entry = "shared/" + path + name;
                        requireSafe(entry);
                        if (!names.add(entry)) throw new IOException("Duplicate media name: " + entry);
                        Uri uri = ContentUris.withAppendedId(collection, cursor.getLong(0));
                        try (InputStream input = resolver.openInputStream(uri)) {
                            if (input == null) throw new IOException("Cannot read media: " + entry);
                            add(zip, entry, input);
                        }
                    }
                }
            }
            addDirectory(zip, context.getFilesDir(), "private/", names);
            File external = context.getExternalFilesDir(null);
            if (external == null) throw new IOException("App external storage is unavailable");
            addDirectory(zip, external, "external/", names);
            String downloads = AutomaticBackupScheduler.preferences(context).getString(DOWNLOAD_TREE, "");
            if (downloads == null || downloads.isEmpty()) {
                if (requireDownloadFolder) throw new IOException("Select the GBCamera Manager downloads folder in Settings");
            } else {
                DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(downloads));
                if (directory == null || !directory.isDirectory() || !directory.canRead()
                        || !"GBCamera Manager".equals(directory.getName()))
                    throw new IOException("Cannot access the GBCamera Manager downloads folder");
                addDocuments(context, zip, directory, "shared/Download/GBCamera Manager/", names);
            }
            String tree = context.getSharedPreferences("Preferences", Context.MODE_PRIVATE)
                    .getString("export_tree_uri", "");
            if (tree != null && !tree.isEmpty()) {
                DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(tree));
                if (directory == null || !directory.isDirectory() || !directory.canRead())
                    throw new IOException("Cannot access the configured export folder");
                addDocuments(context, zip, directory, "custom/", names);
            }
        }
        verify(destination);
    }

    public static void verify(File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            byte[] buffer = new byte[8192];
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                CRC32 checksum = new CRC32();
                long size = 0;
                try (InputStream input = zip.getInputStream(entry)) {
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        checksum.update(buffer, 0, count);
                        size += count;
                    }
                }
                if (size != entry.getSize() || checksum.getValue() != entry.getCrc())
                    throw new IOException("Media archive integrity check failed: " + entry.getName());
            }
        }
    }

    private static void addDocuments(Context context, ZipOutputStream zip, DocumentFile directory,
                                     String prefix, Set<String> names) throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(directory.getUri(),
                DocumentsContract.getDocumentId(directory.getUri()));
        String[] projection = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor cursor = context.getContentResolver().query(children, projection, null, null, null)) {
            if (cursor == null) throw new IOException("Cannot list export folder: " + prefix);
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                if (id == null || name == null || name.isEmpty() || mime == null)
                    throw new IOException("Export file has missing metadata: " + prefix);
                boolean isDirectory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if (isDirectory && "DB Backup".equals(name)) continue;
                String entry = prefix + name;
                requireSafe(entry);
                Uri childUri = DocumentsContract.buildDocumentUriUsingTree(directory.getUri(), id);
                if (isDirectory) {
                    DocumentFile child = DocumentFile.fromSingleUri(context, childUri);
                    if (child == null) throw new IOException("Cannot read export folder: " + entry);
                    addDocuments(context, zip, child, entry + "/", names);
                } else {
                    if (!names.add(entry)) throw new IOException("Duplicate export file: " + entry);
                    try (InputStream input = context.getContentResolver().openInputStream(childUri)) {
                        if (input == null) throw new IOException("Cannot read export file: " + entry);
                        add(zip, entry, input);
                    }
                }
            }
        }
    }

    private static void addDirectory(ZipOutputStream zip, File directory, String prefix,
                                     Set<String> names) throws IOException {
        File[] children = directory.listFiles();
        if (children == null) throw new IOException("Cannot list " + directory);
        for (File child : children) {
            String entry = prefix + child.getName();
            requireSafe(entry);
            if (child.isDirectory()) {
                addDirectory(zip, child, entry + "/", names);
            } else if (child.isFile()) {
                if (!names.add(entry)) throw new IOException("Duplicate file: " + entry);
                try (InputStream input = new FileInputStream(child)) {
                    add(zip, entry, input);
                }
            } else {
                throw new IOException("Cannot back up file: " + child);
            }
        }
    }

    private static void add(ZipOutputStream zip, String name, InputStream input) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        byte[] buffer = new byte[65536];
        int read;
        while ((read = input.read(buffer)) != -1) zip.write(buffer, 0, read);
        zip.closeEntry();
    }

    public static void restore(Context context, InputStream source) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(source)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                requireSafe(name);
                if (entry.isDirectory()) throw new IOException("Unexpected directory entry: " + name);
                if (name.startsWith("shared/")) {
                    restoreShared(context, name.substring(7), zip);
                } else if (name.startsWith("custom/")) {
                    restoreShared(context, "Download/GBCamera Manager/Recovered exports/" + name.substring(7), zip);
                } else if (name.startsWith("private/") || name.startsWith("external/")) {
                    boolean external = name.startsWith("external/");
                    File base = external ? context.getExternalFilesDir(null) : context.getFilesDir();
                    if (base == null) throw new IOException("App external storage is unavailable");
                    restoreFile(base, name.substring(external ? 9 : 8), zip);
                } else {
                    throw new IOException("Unknown backup entry: " + name);
                }
                zip.closeEntry();
            }
        }
    }

    private static void restoreShared(Context context, String name, InputStream input) throws IOException {
        boolean allowed = false;
        for (String root : SHARED_ROOTS) {
            if (name.startsWith(root) && !name.startsWith("Download/GBCamera Manager/DB Backup/")) allowed = true;
        }
        if (name.startsWith("Download/GBCamera Manager/")
                && !name.startsWith("Download/GBCamera Manager/DB Backup/")) allowed = true;
        if (!allowed) throw new IOException("Invalid media path: " + name);
        int separator = name.lastIndexOf('/');
        String path = name.substring(0, separator + 1);
        String display = name.substring(separator + 1);
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try (Cursor cursor = resolver.query(collection, new String[]{MediaStore.Files.FileColumns._ID},
                MediaStore.Files.FileColumns.RELATIVE_PATH + "=? AND "
                        + MediaStore.Files.FileColumns.DISPLAY_NAME + "=?",
                new String[]{path, display}, null)) {
            if (cursor == null) throw new IOException("Cannot check existing media: " + name);
            if (cursor.moveToFirst()) return;
        }
        String extension = MimeTypeMap.getFileExtensionFromUrl(display);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(java.util.Locale.ROOT));
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.RELATIVE_PATH, path);
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, display);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, mime == null ? "application/octet-stream" : mime);
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 1);
        Uri destinationCollection = path.startsWith("Movies/")
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : path.startsWith("Pictures/")
                ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) : collection;
        Uri uri = resolver.insert(destinationCollection, values);
        if (uri == null) throw new IOException("Cannot create restored media: " + name);
        try {
            try (OutputStream output = resolver.openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Cannot write restored media: " + name);
                copy(input, output);
            }
            ContentValues published = new ContentValues();
            published.put(MediaStore.Files.FileColumns.IS_PENDING, 0);
            if (resolver.update(uri, published, null, null) != 1) throw new IOException("Cannot publish " + name);
        } catch (IOException | RuntimeException error) {
            if (resolver.delete(uri, null, null) != 1) error.addSuppressed(new IOException("Cannot clean up " + name));
            throw error;
        }
    }

    private static void restoreFile(File base, String relative, InputStream input) throws IOException {
        File destination = new File(base, relative);
        if (!destination.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator))
            throw new IOException("Invalid file path: " + relative);
        if (destination.exists()) return;
        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        try (OutputStream output = new FileOutputStream(destination)) {
            copy(input, output);
        } catch (IOException error) {
            if (!destination.delete()) error.addSuppressed(new IOException("Cannot clean up " + destination));
            throw error;
        }
    }

    private static void requireSafe(String name) throws IOException {
        if (name.startsWith("/") || name.contains("\\") || name.contains("//")
                || name.equals("..") || name.startsWith("../") || name.contains("/../")
                || name.endsWith("/..") || name.contains("/./")) throw new IOException("Invalid backup path: " + name);
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[65536];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }

    private MediaBackup() { }
}
