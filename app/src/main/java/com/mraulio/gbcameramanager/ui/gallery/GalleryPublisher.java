package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.telemetry.Telemetry;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publishes a gallery photo to the community gallery on the collector
 * ({@code POST /api/gallery/photos}, see the gbcamera-telemetry sibling
 * repository). Anonymous by contract: the server stores only the image,
 * the optional title, and a salted hash of the install id for rate
 * limiting — never an account or a username.
 */
public final class GalleryPublisher {

    /** PNG export size used for published photos (4x = 640x576 for a standard shot). */
    public static final int PUBLISH_EXPORT_SIZE = 4;

    private static final int MAX_TITLE_CHARS = 60;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_ERROR_BYTES = 1024;

    // Lazily created so the pure helpers (buildPublishUrl, normalizeTitle)
    // stay callable from JVM unit tests, where Looper does not exist.
    private static ExecutorService executor;
    private static Handler main;

    private static void ensureRuntime() {
        synchronized (GalleryPublisher.class) {
            if (executor == null) {
                executor = Executors.newSingleThreadExecutor();
                main = new Handler(Looper.getMainLooper());
            }
        }
    }

    private static void postBackground(Runnable task) {
        ensureRuntime();
        executor.execute(task);
    }

    private static void postMain(Runnable task) {
        ensureRuntime();
        main.post(task);
    }

    public interface Listener {
        void onPublished(String photoId);

        void onFailure(String message);
    }

    private GalleryPublisher() {
    }

    /**
     * Builds the publish endpoint URL with the title and install id as
     * query parameters. Pure and JVM-testable.
     */
    public static String buildPublishUrl(String baseUrl, String title, String installId) {
        StringBuilder url = new StringBuilder(baseUrl);
        if (url.length() > 0 && url.charAt(url.length() - 1) == '/') {
            url.deleteCharAt(url.length() - 1);
        }
        url.append("/api/gallery/photos?title=").append(encodeQueryValue(title));
        String install = installId == null ? "" : installId.trim();
        if (!install.isEmpty()) {
            url.append("&install_id=").append(encodeQueryValue(install));
        }
        return url.toString();
    }

    /**
     * Client-side mirror of the server's title rule: trimmed, control
     * characters dropped, capped at {@link #MAX_TITLE_CHARS}.
     */
    public static String normalizeTitle(String raw) {
        if (raw == null) return "";
        StringBuilder cleaned = new StringBuilder();
        for (int i = 0; i < raw.length() && cleaned.length() < MAX_TITLE_CHARS; i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) continue;
            cleaned.append(c);
        }
        return cleaned.toString().trim();
    }

    private static String encodeQueryValue(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            return "";
        }
    }

    public static void publish(Context context, GbcImage image, String rawTitle, Listener listener) {
        String title = normalizeTitle(rawTitle);
        String installId = Telemetry.installIdOrNull(context);
        postBackground(() -> {
            try {
                byte[] png = GalleryUtils.renderPngBytes(image,
                        new GalleryUtils.ExportOptions(true, PUBLISH_EXPORT_SIZE, false, false));
                String photoId = doPublish(png, title, installId);
                recordResult(true, png.length, title.length() > 0, null);
                postMain(() -> listener.onPublished(photoId));
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                recordResult(false, 0, title.length() > 0, message);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    private static String doPublish(byte[] png, String title, String installId) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(buildPublishUrl(DiagnosticReportUpload.SERVER_BASE_URL, title, installId));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setFixedLengthStreamingMode(png.length);
            connection.setRequestProperty("Content-Type", "image/png");
            connection.setRequestProperty("Authorization", "Bearer " + DiagnosticReportUpload.INGEST_TOKEN);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(png);
            }
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_CREATED) {
                throw new IOException("HTTP " + code + (code == 429 || code == 413 || code == 400
                        ? " — " + readErrorDetail(connection) : ""));
            }
            return parsePhotoId(readInputStream(connection));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void recordResult(boolean success, int bytes, boolean hasTitle, String message) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("success", success);
            if (success) {
                payload.put("bytes", bytes);
                payload.put("has_title", hasTitle);
                payload.put("export_size", PUBLISH_EXPORT_SIZE);
            } else if (message != null) {
                payload.put("reason", message.length() > 120 ? message.substring(0, 120) : message);
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_photo_published", payload);
    }

    private static String readInputStream(HttpURLConnection connection) throws IOException {
        try (InputStream input = connection.getInputStream();
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[1024];
            int read;
            while ((read = input.read(chunk)) > 0 && buffer.size() < MAX_ERROR_BYTES * 8) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toString("UTF-8");
        }
    }

    private static String readErrorDetail(HttpURLConnection connection) {
        try (InputStream errorStream = connection.getErrorStream()) {
            if (errorStream == null) return "";
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[MAX_ERROR_BYTES];
            int read = errorStream.read(chunk);
            if (read <= 0) return "";
            buffer.write(chunk, 0, read);
            String body = buffer.toString("UTF-8").trim();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("\"detail\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
            return matcher.find() ? matcher.group(1) : body;
        } catch (IOException ignored) {
            return "";
        }
    }

    private static String parsePhotoId(String responseBody) throws IOException {
        try {
            JSONObject json = new JSONObject(responseBody);
            String id = json.optString("id", "");
            if (id.isEmpty()) {
                throw new IOException("Collector response has no photo id");
            }
            return id;
        } catch (JSONException e) {
            throw new IOException("Invalid collector response");
        }
    }
}
