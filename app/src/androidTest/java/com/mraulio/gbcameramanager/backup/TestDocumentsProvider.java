package com.mraulio.gbcameramanager.backup;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class TestDocumentsProvider extends DocumentsProvider {
    private static final String[] COLUMNS = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS
    };

    @Override public boolean onCreate() { return true; }

    @Override public boolean isChildDocument(String parent, String document) {
        return "root".equals(parent) && ("nested".equals(document) || "file".equals(document)
                || "excluded".equals(document) || "excluded-file".equals(document));
    }

    @Override public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(projection == null ? new String[0] : projection);
    }

    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection == null ? COLUMNS : projection);
        add(cursor, id);
        return cursor;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder)
            throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection == null ? COLUMNS : projection);
        if ("root".equals(parent)) {
            add(cursor, "nested");
            add(cursor, "excluded");
        } else if ("nested".equals(parent)) {
            add(cursor, "file");
        } else if ("excluded".equals(parent)) {
            add(cursor, "excluded-file");
        } else {
            throw new FileNotFoundException(parent);
        }
        return cursor;
    }

    private void add(MatrixCursor cursor, String id) throws FileNotFoundException {
        boolean directory = "root".equals(id) || "nested".equals(id) || "excluded".equals(id);
        String name;
        switch (id) {
            case "root": name = "Test exports"; break;
            case "nested": name = "nested"; break;
            case "excluded": name = "DB Backup"; break;
            case "file": name = "probe.txt"; break;
            case "excluded-file": name = "excluded.txt"; break;
            default: throw new FileNotFoundException(id);
        }
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : cursor.getColumnNames()) {
            if (DocumentsContract.Document.COLUMN_DOCUMENT_ID.equals(column)) row.add(id);
            else if (DocumentsContract.Document.COLUMN_DISPLAY_NAME.equals(column)) row.add(name);
            else if (DocumentsContract.Document.COLUMN_MIME_TYPE.equals(column))
                row.add(directory ? DocumentsContract.Document.MIME_TYPE_DIR : "text/plain");
            else if (DocumentsContract.Document.COLUMN_FLAGS.equals(column)) row.add(0);
            else row.add(null);
        }
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (!"file".equals(id)) throw new FileNotFoundException(id);
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            try (ParcelFileDescriptor.AutoCloseOutputStream output =
                         new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                output.write("document-probe".getBytes(StandardCharsets.UTF_8));
            }
            return pipe[0];
        } catch (IOException error) {
            FileNotFoundException exception = new FileNotFoundException(id);
            exception.initCause(error);
            throw exception;
        }
    }
}
