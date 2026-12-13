package com.mraulio.gbcameramanager.utils;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.core.content.FileProvider;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Persists the last uncaught exception in internal storage so a crash that
 * happens at launch can still be reported: on the next start MainActivity
 * offers to share the saved trace (no adb access needed).
 */
public final class CrashReportStore {
    private static final String FILE_NAME = "last-crash.txt";
    private static final int MAX_REPORT_CHARS = 64 * 1024;
    private static final int DIALOG_CHARS = 4000;
    private static final int LOG_TAIL_LINES = 200;
    private static final String LOG_FILE_NAME = "logs/gbcamera-log.txt";

    private CrashReportStore() {
    }

    /** Saves the crash, replacing any previous one. Best effort: never throws. */
    public static void save(Context context, String threadName, Throwable ex) {
        try {
            StringBuilder sb = new StringBuilder();
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
            sb.append("Date: ").append(sdf.format(new Date())).append('\n');
            sb.append("Thread: ").append(threadName).append('\n');
            sb.append("OS version: ").append(System.getProperty("os.version")).append('\n');
            sb.append("API level: ").append(Build.VERSION.SDK_INT).append('\n');
            sb.append("Manufacturer: ").append(Build.MANUFACTURER).append('\n');
            sb.append("Device: ").append(Build.DEVICE).append('\n');
            sb.append("Model: ").append(Build.MODEL).append('\n');
            sb.append("Product: ").append(Build.PRODUCT).append('\n');
            sb.append("Stack trace:\n").append(Log.getStackTraceString(ex)).append('\n');
            try (FileWriter writer = new FileWriter(file(context), false)) {
                writer.write(truncate(sb.toString(), MAX_REPORT_CHARS));
            }
        } catch (RuntimeException | IOException ignored) {
        }
    }

    /** Returns the saved report, or null when there is none. */
    public static String pending(Context context) {
        try {
            File file = file(context);
            if (!file.isFile()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8))) {
                char[] buffer = new char[8192];
                int count;
                while ((count = reader.read(buffer)) != -1) sb.append(buffer, 0, count);
            }
            String report = sb.toString().trim();
            return report.isEmpty() ? null : report;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Deletes the saved report once it has been shared or dismissed. */
    public static void clear(Context context) {
        file(context).delete();
    }

    /** Shortens a report so it fits an AlertDialog message. */
    public static String forDialog(String report) {
        return truncate(report, DIALOG_CHARS);
    }

    /**
     * Builds a text/plain ACTION_SEND intent carrying the trace and the app log tail,
     * with the full application log (rotated and current capture) attached when available.
     */
    public static Intent shareIntent(Context context, String report, File logExport) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "[GBCamera] Crash report");
        String text = report + "\n\n" + appLogTail(context);
        if (logExport != null && logExport.isFile()) {
            text += "\nFull application log attached: " + logExport.getName() + "\n";
            Uri logUri = FileProvider.getUriForFile(context,
                    context.getPackageName() + ".fileprovider", logExport);
            send.putExtra(Intent.EXTRA_STREAM, logUri);
            send.setClipData(ClipData.newUri(context.getContentResolver(), logExport.getName(), logUri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        send.putExtra(Intent.EXTRA_TEXT, text);
        return send;
    }

    private static String appLogTail(Context context) {
        File logFile = new File(context.getFilesDir(), LOG_FILE_NAME);
        if (!logFile.isFile()) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(logFile), StandardCharsets.UTF_8))) {
            java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>(LOG_TAIL_LINES);
            String line;
            while ((line = reader.readLine()) != null) {
                if (tail.size() == LOG_TAIL_LINES) tail.pollFirst();
                tail.addLast(line);
            }
            if (tail.isEmpty()) return "";
            StringBuilder sb = new StringBuilder("Application log (last ").append(tail.size()).append(" lines):\n");
            for (String kept : tail) sb.append(kept).append('\n');
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    private static String truncate(String text, int maxChars) {
        if (text.length() <= maxChars) return text;
        return text.substring(0, maxChars) + "\n... (truncated)";
    }
}
