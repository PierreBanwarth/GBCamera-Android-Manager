package com.mraulio.gbcameramanager.ui.community;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP client for the community gallery on the collector
 * ({@code https://gbcam.pierrebanwarth.com}, see the gbcamera-telemetry
 * sibling repository): the public feed (list), this install's photos
 * (/mine), likes and deletes. Same pattern as
 * {@link com.mraulio.gbcameramanager.ui.gallery.GalleryPublisher}:
 * HttpURLConnection on a background executor with results posted back on
 * the main thread, and every pure logic part (URL building, encoding,
 * relative image URL resolution, created_at parsing/formatting) kept free
 * of org.json so it stays JVM-testable (org.json is not mocked in local
 * unit tests).
 */
public final class CommunityGalleryClient {

    public static final String SORT_RECENT = "recent";
    public static final String SORT_LIKES = "likes";
    public static final String SORT_FEATURED = "featured";

    public static final int MIN_LIMIT = 1;
    public static final int MAX_LIMIT = 120;
    public static final int DEFAULT_LIMIT = 60;

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_ERROR_BYTES = 1024;

    /** created_at format of the collector: "YYYY-MM-DDTHH:MM:SSZ" in UTC. */
    private static final String CREATED_AT_FORMAT = "yyyy-MM-dd'T'HH:mm:ss'Z'";

    // Lazily created so the pure helpers (build*Url, resolveImageUrl,
    // parseCreatedAtMs, formatCreatedAt) stay callable from JVM unit tests,
    // where Looper does not exist.
    private static ExecutorService executor;
    private static Handler main;

    private static void ensureRuntime() {
        synchronized (CommunityGalleryClient.class) {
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

    private CommunityGalleryClient() {
    }

    // ------------------------------------------------------------------
    // Pure helpers (JVM-testable, no org.json, no android.graphics)
    // ------------------------------------------------------------------

    /**
     * Builds the public feed URL:
     * {@code {base}/api/gallery/photos?limit=<1..120>&offset=<n>&sort=<sort>}.
     * The limit is clamped to the collector's 1..120 range, a negative
     * offset becomes 0 and an unknown sort falls back to "recent".
     * Pure and JVM-testable.
     */
    public static String buildListUrl(String baseUrl, String sort, int limit, int offset) {
        return trimTrailingSlash(baseUrl) + "/api/gallery/photos"
                + "?limit=" + clampLimit(limit)
                + "&offset=" + Math.max(0, offset)
                + "&sort=" + encodeQueryValue(normalizeSort(sort));
    }

    /**
     * Builds the /mine URL with the install id as query parameter. A
     * missing install id keeps the bare endpoint (the server answers with
     * an error the caller can show). Pure and JVM-testable.
     */
    public static String buildMineUrl(String baseUrl, String installId) {
        String url = trimTrailingSlash(baseUrl) + "/api/gallery/mine";
        String install = installId == null ? "" : installId.trim();
        if (!install.isEmpty()) {
            url += "?install_id=" + encodeQueryValue(install);
        }
        return url;
    }

    /** Builds the like endpoint URL. Pure and JVM-testable. */
    public static String buildLikeUrl(String baseUrl, String photoId) {
        return trimTrailingSlash(baseUrl) + "/api/gallery/photos/"
                + encodePathSegment(photoId) + "/like";
    }

    /** Builds the delete endpoint URL. Pure and JVM-testable. */
    public static String buildDeleteUrl(String baseUrl, String photoId) {
        return trimTrailingSlash(baseUrl) + "/api/gallery/photos/"
                + encodePathSegment(photoId);
    }

    /**
     * Resolves the collector's RELATIVE image_url
     * ({@code "/api/gallery/photos/<id>/image"}) against the server base.
     * Absolute URLs are returned unchanged, anything else is appended to
     * the base. Pure and JVM-testable.
     */
    public static String resolveImageUrl(String baseUrl, String imageUrl) {
        if (imageUrl == null) return "";
        String image = imageUrl.trim();
        if (image.isEmpty()) return "";
        if (image.startsWith("http://") || image.startsWith("https://")) {
            return image;
        }
        String base = trimTrailingSlash(baseUrl);
        if (base.isEmpty()) return "";
        if (image.startsWith("/")) {
            return base + image;
        }
        return base + "/" + image;
    }

    /**
     * Parses the collector's created_at ("YYYY-MM-DDTHH:MM:SSZ", UTC)
     * into epoch milliseconds. Null, empty or malformed input returns 0.
     * Pure and JVM-testable.
     */
    public static long parseCreatedAtMs(String createdAt) {
        if (createdAt == null || createdAt.trim().isEmpty()) {
            return 0;
        }
        SimpleDateFormat parser = new SimpleDateFormat(CREATED_AT_FORMAT, Locale.US);
        parser.setTimeZone(TimeZone.getTimeZone("UTC"));
        parser.setLenient(false);
        try {
            Date date = parser.parse(createdAt.trim());
            return date == null ? 0 : date.getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    /**
     * Formats the collector's created_at as a localized medium date for
     * display; invalid input gives an empty string. Pure and
     * JVM-testable.
     */
    public static String formatCreatedAt(String createdAt, Locale locale) {
        long ms = parseCreatedAtMs(createdAt);
        if (ms == 0) {
            return "";
        }
        return DateFormat.getDateInstance(DateFormat.MEDIUM, locale == null ? Locale.getDefault() : locale)
                .format(new Date(ms));
    }

    /** Collector limit range: 1..120. */
    static int clampLimit(int limit) {
        if (limit < MIN_LIMIT) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    static String normalizeSort(String sort) {
        if (SORT_LIKES.equals(sort)) return SORT_LIKES;
        if (SORT_FEATURED.equals(sort)) return SORT_FEATURED;
        return SORT_RECENT;
    }

    private static String trimTrailingSlash(String baseUrl) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static String encodeQueryValue(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            return "";
        }
    }

    private static String encodePathSegment(String value) {
        return encodeQueryValue(value).replace("+", "%20");
    }

    // ------------------------------------------------------------------
    // Runtime models (org.json allowed: device only)
    // ------------------------------------------------------------------

    /** One community photo as returned by the collector. */
    public static final class Photo {
        public final String id;
        public final String title;
        public final String displayName;
        public final String palette;
        public final String theme;
        public final String imageUrl;
        public final String createdAt;
        public final boolean featured;
        /** Server like count at fetch time; updated locally after a like. */
        public int likes;
        /** Only /mine: 1 when the photo is moderated/hidden. */
        public final int hidden;

        Photo(String id, String title, String displayName, String palette, String theme,
              String imageUrl, String createdAt, boolean featured, int likes, int hidden) {
            this.id = id;
            this.title = title;
            this.displayName = displayName;
            this.palette = palette;
            this.theme = theme;
            this.imageUrl = imageUrl;
            this.createdAt = createdAt;
            this.featured = featured;
            this.likes = likes;
            this.hidden = hidden;
        }

        static Photo fromJson(JSONObject object) throws JSONException {
            return new Photo(
                    object.optString("id", ""),
                    object.optString("title", ""),
                    object.optString("display_name", ""),
                    object.optString("palette", ""),
                    object.optString("theme", ""),
                    object.optString("image_url", ""),
                    object.optString("created_at", ""),
                    object.optBoolean("featured", false),
                    object.optInt("likes", 0),
                    object.optInt("hidden", 0));
        }
    }

    /** One page of the public feed. */
    public static final class ListPage {
        public final int total;
        public final List<Photo> photos;

        ListPage(int total, List<Photo> photos) {
            this.total = total;
            this.photos = photos;
        }
    }

    /** Result of a like call (already_liked true = not counted again). */
    public static final class LikeResult {
        public final int likes;
        public final boolean alreadyLiked;

        LikeResult(int likes, boolean alreadyLiked) {
            this.likes = likes;
            this.alreadyLiked = alreadyLiked;
        }
    }

    // ------------------------------------------------------------------
    // Async operations
    // ------------------------------------------------------------------

    public interface Listener<T> {
        void onSuccess(T result);

        void onFailure(String message);
    }

    /** Delete outcomes: 200 deleted, 404 unknown, 403 bad token, other = failure. */
    public interface DeleteListener {
        void onDeleted();

        void onNotFound();

        void onForbidden();

        void onFailure(String message);
    }

    public static void listPhotos(String sort, int limit, int offset, Listener<ListPage> listener) {
        final String url = buildListUrl(DiagnosticReportUpload.SERVER_BASE_URL, sort, limit, offset);
        postBackground(() -> {
            try {
                String body = get(url);
                ListPage page = parseListPage(body);
                postMain(() -> listener.onSuccess(page));
            } catch (IOException | RuntimeException e) {
                String message = errorMessage(e);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    public static void myPhotos(String installId, Listener<List<Photo>> listener) {
        final String url = buildMineUrl(DiagnosticReportUpload.SERVER_BASE_URL, installId);
        postBackground(() -> {
            try {
                String body = get(url);
                List<Photo> photos = parsePhotoList(body);
                postMain(() -> listener.onSuccess(photos));
            } catch (IOException | RuntimeException e) {
                String message = errorMessage(e);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    public static void like(String photoId, String installId, Listener<LikeResult> listener) {
        final String url = buildLikeUrl(DiagnosticReportUpload.SERVER_BASE_URL, photoId);
        postBackground(() -> {
            try {
                String body = post(url, "X-Like-Client", installId);
                LikeResult result = parseLikeResponse(body);
                postMain(() -> listener.onSuccess(result));
            } catch (IOException | RuntimeException e) {
                String message = errorMessage(e);
                postMain(() -> listener.onFailure(message));
            }
        });
    }

    public static void delete(String photoId, String deleteToken, DeleteListener listener) {
        final String url = buildDeleteUrl(DiagnosticReportUpload.SERVER_BASE_URL, photoId);
        postBackground(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setRequestMethod("DELETE");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                if (deleteToken != null && !deleteToken.isEmpty()) {
                    connection.setRequestProperty("X-Delete-Token", deleteToken);
                }
                int code = connection.getResponseCode();
                if (code == HttpURLConnection.HTTP_OK) {
                    postMain(listener::onDeleted);
                } else if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    postMain(listener::onNotFound);
                } else if (code == HttpURLConnection.HTTP_FORBIDDEN) {
                    postMain(listener::onForbidden);
                } else {
                    String message = "HTTP " + code;
                    postMain(() -> listener.onFailure(message));
                }
            } catch (IOException | RuntimeException e) {
                String message = errorMessage(e);
                postMain(() -> listener.onFailure(message));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /**
     * Downloads one community image, downscaled with BitmapFactory to
     * about {@code targetPx} on its larger side (the collector's PNGs are
     * 640x576; thumbnails ask for 256). The listener runs on the main
     * thread; a failure keeps a null bitmap out of the callback.
     */
    public static void downloadImage(String absoluteUrl, int targetPx, Listener<Bitmap> listener) {
        if (absoluteUrl == null || absoluteUrl.isEmpty()) {
            postMain(() -> listener.onFailure("No image URL"));
            return;
        }
        postBackground(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(absoluteUrl).openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP " + code);
                }
                Bitmap bitmap = decodeScaled(connection.getInputStream(), targetPx);
                if (bitmap == null) {
                    throw new IOException("Could not decode the image");
                }
                Bitmap result = bitmap;
                postMain(() -> listener.onSuccess(result));
            } catch (IOException | RuntimeException e) {
                String message = errorMessage(e);
                postMain(() -> listener.onFailure(message));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Parsing (org.json, device only)
    // ------------------------------------------------------------------

    static ListPage parseListPage(String responseBody) throws IOException {
        try {
            JSONObject body = new JSONObject(responseBody == null ? "{}" : responseBody);
            JSONArray array = body.optJSONArray("photos");
            List<Photo> photos = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    photos.add(Photo.fromJson(array.getJSONObject(i)));
                }
            }
            return new ListPage(body.optInt("total", photos.size()), photos);
        } catch (JSONException e) {
            throw new IOException("Invalid collector response");
        }
    }

    static List<Photo> parsePhotoList(String responseBody) throws IOException {
        try {
            JSONObject body = new JSONObject(responseBody == null ? "{}" : responseBody);
            JSONArray array = body.optJSONArray("photos");
            List<Photo> photos = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    photos.add(Photo.fromJson(array.getJSONObject(i)));
                }
            }
            return photos;
        } catch (JSONException e) {
            throw new IOException("Invalid collector response");
        }
    }

    static LikeResult parseLikeResponse(String responseBody) throws IOException {
        try {
            JSONObject body = new JSONObject(responseBody == null ? "{}" : responseBody);
            return new LikeResult(body.optInt("likes", 0), body.optBoolean("already_liked", false));
        } catch (JSONException e) {
            throw new IOException("Invalid collector response");
        }
    }

    // ------------------------------------------------------------------
    // HTTP plumbing
    // ------------------------------------------------------------------

    private static String get(String url) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code
                        + (code >= 400 ? " — " + readErrorDetail(connection) : ""));
            }
            return readInputStream(connection);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String post(String url, String headerName, String headerValue) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            if (headerValue != null && !headerValue.isEmpty()) {
                connection.setRequestProperty(headerName, headerValue);
            }
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code
                        + (code >= 400 ? " — " + readErrorDetail(connection) : ""));
            }
            return readInputStream(connection);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static Bitmap decodeScaled(InputStream input, int targetPx) throws IOException {
        byte[] bytes = readBytes(input);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetPx);
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    /** Largest power-of-two sample size that keeps the image >= targetPx (pure, JVM-testable). */
    static int computeInSampleSize(int width, int height, int targetPx) {
        if (width <= 0 || height <= 0 || targetPx <= 0) {
            return 1;
        }
        int sample = 1;
        int largest = Math.max(width, height);
        while (largest / (sample * 2) >= targetPx) {
            sample *= 2;
        }
        return sample;
    }

    private static byte[] readBytes(InputStream input) throws IOException {
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    private static String readInputStream(HttpURLConnection connection) throws IOException {
        try (InputStream input = connection.getInputStream()) {
            return new String(readBytes(input), "UTF-8");
        }
    }

    private static String readErrorDetail(HttpURLConnection connection) {
        try (InputStream errorStream = connection.getErrorStream()) {
            if (errorStream == null) return "";
            byte[] buffer = new byte[MAX_ERROR_BYTES];
            int read = errorStream.read(buffer);
            if (read <= 0) return "";
            String body = new String(buffer, 0, read, "UTF-8").trim();
            try {
                JSONObject parsed = new JSONObject(body);
                return parsed.optString("detail", body);
            } catch (JSONException e) {
                return body;
            }
        } catch (IOException ignored) {
            return "";
        }
    }

    private static String errorMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
