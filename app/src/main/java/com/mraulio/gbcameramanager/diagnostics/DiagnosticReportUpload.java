package com.mraulio.gbcameramanager.diagnostics;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uploads a diagnostic report JSON to the GBCamera telemetry collector
 * ( gbcamera-telemetry, a sibling repository). The upload happens on a background thread;
 * callbacks run on the main thread.
 */
public final class DiagnosticReportUpload {

    /**
     * Base URL of the deployed collector (see the gbcamera-telemetry
     * repository). Shared
     * with the telemetry upload worker.
     */
    public static final String SERVER_BASE_URL = "https://gbcam.pierrebanwarth.com";

    /**
     * Ingestion bearer token shared with the collector (GBCAM_INGEST_TOKEN
     * on the server). Public by design: the server absorbs abuse with its
     * rate limits and size caps. Shared with the telemetry upload worker.
     */
    public static final String INGEST_TOKEN = "yq9LoVrYByazY_9s3G6NDP7ncDWiYDhVBl6VP5q_k-M";

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;

    public interface Listener {
        void onUploaded();

        void onFailure(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void upload(Context context, String reportJson, Listener listener) {
        EXECUTOR.execute(() -> {
            try {
                doUpload(reportJson);
                MAIN.post(listener::onUploaded);
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                MAIN.post(() -> listener.onFailure(message));
            }
        });
    }

    private static void doUpload(String reportJson) throws IOException {
        byte[] body = reportJson.getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = null;
        try {
            URL url = new URL(SERVER_BASE_URL + "/api/v1/reports");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setFixedLengthStreamingMode(body.length);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + INGEST_TOKEN);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_CREATED && code != HttpURLConnection.HTTP_OK) {
                String detail = readErrorDetail(connection);
                throw new IOException(detail != null
                        ? "HTTP " + code + " — " + detail : "HTTP " + code);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Short human-readable detail from the collector's error response
     * (FastAPI sends {@code {"detail": "..."}}), so the review dialog can
     * show "HTTP 413 — Report exceeds the size limit." instead of a bare
     * status code. Null when the body is absent or unreadable.
     */
    private static String readErrorDetail(HttpURLConnection connection) {
        try (java.io.InputStream errorStream = connection.getErrorStream()) {
            if (errorStream == null) return null;
            byte[] buffer = new byte[1024];
            int read = errorStream.read(buffer);
            if (read <= 0) return null;
            String body = new String(buffer, 0, read, StandardCharsets.UTF_8).trim();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("\"detail\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
            return matcher.find() ? matcher.group(1) : (body.isEmpty() ? null : body);
        } catch (IOException ignored) {
            return null;
        }
    }

    private DiagnosticReportUpload() {
    }
}
