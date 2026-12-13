package com.mraulio.gbcameramanager.utils;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import androidx.core.content.FileProvider;

import com.mraulio.gbcameramanager.R;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Captures this app's full logcat output into rotating files so the owner can
 * share complete application logs after a shooting session. Only this app's
 * own process output is read (no READ_LOGS permission needed): every logcat
 * line whose PID field matches the app is appended to
 * {@code files/logs/gbcamera-log.txt}, rotated at 4 MB to {@code .1}.
 */
public final class AppFileLogger {
    private static final String TAG = "AppFileLogger";
    private static final long MAX_LOG_BYTES = 4L * 1024 * 1024;
    private static final int FLUSH_LINES = 32;

    private static final Object LOCK = new Object();
    private static Process logcatProcess;
    private static volatile boolean running;
    private static File logFile;

    private AppFileLogger() {
    }

    /** Starts capturing logcat; a no-op when already running. */
    public static void start(Context context) {
        synchronized (LOCK) {
            if (running) return;
            File directory = new File(context.getFilesDir(), "logs");
            if (!directory.isDirectory() && !directory.mkdirs()) {
                Log.w(TAG, "Could not create the log directory");
                return;
            }
            logFile = new File(directory, "gbcamera-log.txt");
            running = true;
            Thread readerThread = new Thread(() -> readLogcatLoop(context.getApplicationContext()),
                    "gbcamera-logcat-capture");
            readerThread.setDaemon(true);
            readerThread.start();
        }
    }

    public static void stop() {
        synchronized (LOCK) {
            running = false;
            if (logcatProcess != null) {
                logcatProcess.destroy();
                logcatProcess = null;
            }
        }
    }

    private static void readLogcatLoop(Context context) {
        Writer writer = null;
        try {
            synchronized (LOCK) {
                logcatProcess = new ProcessBuilder("logcat", "-v", "threadtime")
                        .redirectErrorStream(true).start();
            }
            String pid = Integer.toString(android.os.Process.myPid());
            long writtenBytes = logFile.exists() ? logFile.length() : 0;
            int pendingLines = 0;
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(logcatProcess.getInputStream(), StandardCharsets.UTF_8));
            writer = openWriter();
            String line;
            while (running && (line = reader.readLine()) != null) {
                if (!isOwnProcess(line, pid)) continue;
                writer.write(line);
                writer.write('\n');
                writtenBytes += line.length() + 1;
                if (++pendingLines >= FLUSH_LINES) {
                    writer.flush();
                    pendingLines = 0;
                }
                if (writtenBytes > MAX_LOG_BYTES) {
                    writer.close();
                    rotateLog();
                    writer = openWriter();
                    writtenBytes = 0;
                    pendingLines = 0;
                }
            }
            writer.close();
        } catch (IOException e) {
            Log.w(TAG, "Logcat capture stopped", e);
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static Writer openWriter() throws IOException {
        return new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(logFile, true), StandardCharsets.UTF_8));
    }

    private static boolean isOwnProcess(String line, String pid) {
        // threadtime format: "MM-DD HH:MM:SS.mmm PID TID LEVEL TAG: message"
        int dateEnd = line.indexOf(' ');
        if (dateEnd < 0) return false;
        int timeEnd = line.indexOf(' ', dateEnd + 1);
        if (timeEnd < 0) return false;
        int pidEnd = line.indexOf(' ', timeEnd + 1);
        if (pidEnd < 0) return false;
        return pid.equals(line.substring(timeEnd + 1, pidEnd));
    }

    /** Renames the current log to .1 and starts an empty one. */
    private static void rotateLog() {
        File previous = new File(logFile.getParentFile(), "gbcamera-log.txt.1");
        if (previous.exists() && !previous.delete()) {
            Log.w(TAG, "Could not delete the previous log rotation");
        }
        if (logFile.exists() && !logFile.renameTo(previous)) {
            Log.w(TAG, "Could not rotate the application log");
        }
    }

    /**
     * Concatenates the rotated and current log into a single shareable file and
     * returns it, or {@code null} when nothing was captured yet.
     */
    public static File exportForSharing(Context context) throws IOException {
        synchronized (LOCK) {
            if (logFile == null) return null;
            File exportDirectory = new File(context.getCacheDir(), "logs");
            if (!exportDirectory.isDirectory() && !exportDirectory.mkdirs()) {
                throw new IOException("Could not create the export directory");
            }
            String name = "gbcamera-logs-"
                    + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".log";
            File exportFile = new File(exportDirectory, name);
            try (OutputStream output = new FileOutputStream(exportFile)) {
                File previous = new File(logFile.getParentFile(), "gbcamera-log.txt.1");
                if (previous.isFile()) copy(previous, output);
                if (logFile.isFile()) copy(logFile, output);
            }
            if (exportFile.length() == 0) {
                exportFile.delete();
                return null;
            }
            return exportFile;
        }
    }

    /** Shares the exported log through the system chooser (email, drive, ...). */
    public static void share(Context context, File logExport) throws IOException {
        Uri logUri = FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", logExport);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "[GBCamera] Application logs");
        send.putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_logs_email_body));
        send.putExtra(Intent.EXTRA_STREAM, logUri);
        send.setClipData(ClipData.newUri(context.getContentResolver(), logExport.getName(), logUri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_logs_chooser)));
    }

    private static void copy(File source, OutputStream output) throws IOException {
        try (InputStream input = new FileInputStream(source)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }
}
