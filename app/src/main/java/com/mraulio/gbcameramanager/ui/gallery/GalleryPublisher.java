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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Publishes a gallery photo to the community gallery on the collector
 * ({@code POST /api/gallery/photos}, see the gbcamera-telemetry sibling
 * repository). Anonymous by contract: the server stores only the image,
 * the optional title, the optional voluntary pseudo, the palette credit,
 * and a salted hash of the install id for rate limiting — never an
 * account or a username. The server returns the photo id and a
 * delete token (shown once) that lets this install delete its photo
 * later; the token is only persisted via
 * {@link PublishedPhotosStore#add}, never logged.
 */
public final class GalleryPublisher {

    /** PNG export size used for published photos (4x = 640x576 for a standard shot). */
    public static final int PUBLISH_EXPORT_SIZE = 4;

    private static final int MAX_TITLE_CHARS = 60;
    private static final int MAX_DISPLAY_NAME_CHARS = 24;
    private static final int MAX_PALETTE_CHARS = 32;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_ERROR_BYTES = 1024;

    /**
     * Flat machine-generated collector responses, extracted with regexes so
     * the parsing stays JVM-testable (org.json is not mocked in local unit
     * tests). Same pattern as {@link #readErrorDetail}.
     */
    private static final Pattern JSON_STRING_FIELD = Pattern
            .compile("\"([A-Za-z_]+)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern JSON_DETAIL_FIELD = Pattern
            .compile("\"detail\"\\s*:\\s*\"([^\"]*)\"");

    // Lazily created so the pure helpers (buildPublishUrl, normalizeTitle,
    // parsePublishResponse) stay callable from JVM unit tests, where Looper
    // does not exist.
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
        void onPublished(String photoId, String deleteToken);

        /**
         * Publish result with the target endpoint: a multi-media post id
         * (posts endpoint) or a legacy photo id (older collector fallback).
         */
        default void onPublished(String id, String deleteToken, boolean isPost) {
            onPublished(id, deleteToken);
        }

        void onFailure(String message);
    }

    /** Photo id and one-time delete token parsed from the collector's 201 response. */
    public static final class PublishResult {
        public final String photoId;
        public final String deleteToken;

        PublishResult(String photoId, String deleteToken) {
            this.photoId = photoId;
            this.deleteToken = deleteToken;
        }
    }

    private GalleryPublisher() {
    }

    /**
     * Builds the publish endpoint URL with the title, install id, optional
     * display name and optional palette credit as query parameters. Pure and
     * JVM-testable.
     */
    public static String buildPublishUrl(String baseUrl, String title, String installId,
                                          String displayName, String palette) {
        StringBuilder url = new StringBuilder(baseUrl);
        if (url.length() > 0 && url.charAt(url.length() - 1) == '/') {
            url.deleteCharAt(url.length() - 1);
        }
        url.append("/api/gallery/photos?title=").append(encodeQueryValue(title));
        String install = installId == null ? "" : installId.trim();
        if (!install.isEmpty()) {
            url.append("&install_id=").append(encodeQueryValue(install));
        }
        if (displayName != null && !displayName.isEmpty()) {
            url.append("&display_name=").append(encodeQueryValue(displayName));
        }
        if (palette != null && !palette.isEmpty()) {
            url.append("&palette=").append(encodeQueryValue(palette));
        }
        return url.toString();
    }

    /** Public share page for one photo (OG preview + redirect to the gallery site). */
    public static String photoPageUrl(String photoId) {
        return DiagnosticReportUpload.SERVER_BASE_URL + "/gallery/photo/" + photoId;
    }

    /**
     * Client-side mirror of the server's title rule: trimmed, control
     * characters dropped, capped at {@link #MAX_TITLE_CHARS}.
     */
    public static String normalizeTitle(String raw) {
        return stripControlChars(raw, MAX_TITLE_CHARS);
    }

    /**
     * Client-side mirror of the server's display_name rule: trimmed,
     * control characters dropped, capped at {@link #MAX_DISPLAY_NAME_CHARS}.
     * Empty means anonymous.
     */
    public static String normalizeDisplayName(String raw) {
        return stripControlChars(raw, MAX_DISPLAY_NAME_CHARS);
    }

    /**
     * Client-side mirror of the server's palette rule: trimmed, control
     * characters dropped, capped at {@link #MAX_PALETTE_CHARS}.
     */
    public static String normalizePalette(String raw) {
        return stripControlChars(raw, MAX_PALETTE_CHARS);
    }

    private static String stripControlChars(String raw, int maxChars) {
        if (raw == null) return "";
        StringBuilder cleaned = new StringBuilder();
        for (int i = 0; i < raw.length() && cleaned.length() < maxChars; i++) {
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

    public static void publish(Context context, GbcImage image, String rawTitle,
                               String rawDisplayName, Listener listener) {
        String title = normalizeTitle(rawTitle);
        String displayName = normalizeDisplayName(rawDisplayName);
        String palette = normalizePalette(image == null ? null : image.getPaletteId());
        String installId = Telemetry.installIdOrNull(context);
        postBackground(() -> {
            try {
                byte[] png = GalleryUtils.renderPngBytes(image,
                        new GalleryUtils.ExportOptions(true, PUBLISH_EXPORT_SIZE, false, false));
                // Posts endpoint first: one photo is a one-item post. An
                // older collector answers 404 there and the publish falls
                // back to the legacy single-photo endpoint below.
                List<GalleryPostPublisher.Media> media = new ArrayList<>();
                media.add(GalleryPostPublisher.Media.photo(0, palette, png));
                GalleryPostPublisher.publish(context, title, installId, displayName,
                        "", media, new GalleryPostPublisher.Listener() {
                            @Override
                            public void onPublished(String postId, String deleteToken) {
                                PublishedPhotosStore.add(context, new PublishedPhotosStore.Entry(
                                        postId, title, displayName, deleteToken,
                                        PublishedPhotosStore.Entry.KIND_POST,
                                        System.currentTimeMillis()));
                                recordResult(true, png.length, title.length() > 0,
                                        displayName.length() > 0, null);
                                postMain(() -> listener.onPublished(postId, deleteToken, true));
                            }

                            @Override
                            public void onUnsupported() {
                                publishLegacy(context, png, title, installId, displayName,
                                        palette, listener);
                            }

                            @Override
                            public void onFailure(String message) {
                                recordResult(false, 0, title.length() > 0,
                                        displayName.length() > 0, message);
                                postMain(() -> listener.onFailure(message));
                            }
                        });
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                recordResult(false, 0, title.length() > 0, displayName.length() > 0, message);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    /**
     * Legacy fallback: the collector predates the posts endpoint, publish
     * the already rendered PNG through the original single-photo API.
     */
    private static void publishLegacy(Context context, byte[] png, String title, String installId,
                                      String displayName, String palette, Listener listener) {
        postBackground(() -> {
            try {
                PublishResult result = doPublish(png, title, installId, displayName, palette);
                PublishedPhotosStore.add(context, new PublishedPhotosStore.Entry(
                        result.photoId, title, displayName, result.deleteToken,
                        PublishedPhotosStore.Entry.KIND_PHOTO, System.currentTimeMillis()));
                recordResult(true, png.length, title.length() > 0, displayName.length() > 0, null);
                postMain(() -> listener.onPublished(result.photoId, result.deleteToken, false));
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                recordResult(false, 0, title.length() > 0, displayName.length() > 0, message);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    private static PublishResult doPublish(byte[] png, String title, String installId,
                                           String displayName, String palette) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(buildPublishUrl(DiagnosticReportUpload.SERVER_BASE_URL,
                    title, installId, displayName, palette));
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
            return parsePublishResponse(readInputStream(connection));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Extracts the photo id and the one-time delete token from the
     * collector's publish response. Pure and JVM-testable; a missing
     * delete token (older collector) is tolerated, a missing id is not.
     */
    public static PublishResult parsePublishResponse(String responseBody) throws IOException {
        if (responseBody == null) {
            throw new IOException("Invalid collector response");
        }
        String id = null;
        String deleteToken = null;
        Matcher matcher = JSON_STRING_FIELD.matcher(responseBody);
        while (matcher.find()) {
            String field = matcher.group(1);
            if ("id".equals(field)) {
                id = matcher.group(2);
            } else if ("delete_token".equals(field)) {
                deleteToken = matcher.group(2);
            }
        }
        if (id == null || id.isEmpty()) {
            throw new IOException("Collector response has no photo id");
        }
        return new PublishResult(id, deleteToken == null || deleteToken.isEmpty() ? null : deleteToken);
    }

    private static void recordResult(boolean success, int bytes, boolean hasTitle,
                                     boolean hasDisplayName, String message) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("success", success);
            if (success) {
                payload.put("bytes", bytes);
                payload.put("has_title", hasTitle);
                payload.put("has_display_name", hasDisplayName);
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
            Matcher matcher = JSON_DETAIL_FIELD.matcher(body);
            return matcher.find() ? matcher.group(1) : body;
        } catch (IOException ignored) {
            return "";
        }
    }
}
