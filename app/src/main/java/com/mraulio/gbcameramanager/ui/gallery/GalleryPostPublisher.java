package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Publishes multi-media posts to the community gallery on the collector
 * ({@code POST /api/gallery/posts}, multipart/form-data): 1..6 media per
 * post (PNG photos and/or mp4/webm videos), shared credit fields (title,
 * voluntary pseudo, theme) and one palette per media, aligned with the
 * media parts through a CSV field. Same anonymous-by-contract rules as
 * {@link GalleryPublisher}; the server returns the post id and a one-time
 * delete token (persisted via {@link PublishedPhotosStore}, never logged).
 *
 * <p>Pure helpers (URL building, palette CSV, response parsing, guards)
 * stay JVM-testable; HTTP runs on a background executor like the existing
 * publishers. A 404 from the endpoint is reported through
 * {@link Listener#onUnsupported} so callers can fall back to the legacy
 * single-photo API ({@code POST /api/gallery/photos}) for older
 * collectors.</p>
 */
public final class GalleryPostPublisher {

    /** Contract limits (server-side defaults mirrored client-side). */
    public static final int MAX_POST_ITEMS = 6;
    public static final long MAX_PHOTO_BYTES = 2L * 1024 * 1024;
    public static final long MAX_VIDEO_BYTES = 64L * 1024 * 1024;
    public static final long MAX_POST_BYTES = 96L * 1024 * 1024;

    public static final String KIND_PHOTO = "photo";
    public static final String KIND_VIDEO = "video";

    private static final int CONNECT_TIMEOUT_MS = 15000;
    /** Larger than the photo publisher: video bodies take longer to drain. */
    private static final int READ_TIMEOUT_MS = 120000;
    private static final int MAX_ERROR_BYTES = 1024;

    private static final Pattern JSON_STRING_FIELD = Pattern
            .compile("\"([A-Za-z_]+)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern JSON_DETAIL_FIELD = Pattern
            .compile("\"detail\"\\s*:\\s*\"([^\"]*)\"");

    // Lazily created so the pure helpers stay callable from JVM unit tests.
    private static ExecutorService executor;
    private static Handler main;

    /** One media of a post: rendered PNG bytes or a video stream. */
    public static final class Media {
        public final String kind;
        /** Palette credit of this media (photos only; empty for videos). */
        public final String palette;
        public final String filename;
        public final String contentType;
        public final MultipartFormWriter.ByteSource source;

        Media(String kind, String palette, String filename, String contentType,
              MultipartFormWriter.ByteSource source) {
            this.kind = kind;
            this.palette = palette == null ? "" : palette;
            this.filename = filename;
            this.contentType = contentType;
            this.source = source;
        }

        public static Media photo(int index, String palette, byte[] png) {
            return new Media(KIND_PHOTO, palette, "photo_" + index + ".png",
                    "image/png", MultipartFormWriter.bytesSource(png));
        }

        /**
         * Video media over a content-resolver URI: streamed during the
         * upload, never fully buffered in memory. Live recordings are mp4;
         * a .webm extension is honored if it ever appears.
         */
        public static Media video(Context context, int index, Uri uri, String filename) {
            String lower = filename == null ? "" : filename.toLowerCase();
            boolean webm = lower.endsWith(".webm");
            String extension = webm ? ".webm" : ".mp4";
            String contentType = webm ? "video/webm" : "video/mp4";
            return new Media(KIND_VIDEO, "", "video_" + index + extension,
                    contentType, new UriByteSource(context, uri));
        }
    }

    /** Streams a content-resolver URI; the length comes from the resolver. */
    private static final class UriByteSource implements MultipartFormWriter.ByteSource {
        private final Context applicationContext;
        private final Uri uri;

        UriByteSource(Context context, Uri uri) {
            this.applicationContext = context.getApplicationContext();
            this.uri = uri;
        }

        @Override
        public long length() {
            return uriSizeBytes(applicationContext, uri);
        }

        @Override
        public InputStream open() throws IOException {
            InputStream input = applicationContext.getContentResolver().openInputStream(uri);
            if (input == null) {
                throw new IOException("Unable to read the video");
            }
            return input;
        }
    }

    /** Post id and one-time delete token parsed from the collector's 201 response. */
    public static final class PublishResult {
        public final String postId;
        public final String deleteToken;

        PublishResult(String postId, String deleteToken) {
            this.postId = postId;
            this.deleteToken = deleteToken;
        }
    }

    public interface Listener {
        void onPublished(String postId, String deleteToken);

        /**
         * The collector answered 404 on /api/gallery/posts: it predates the
         * posts endpoint, the caller should fall back to the legacy
         * single-photo API.
         */
        void onUnsupported();

        void onFailure(String message);
    }

    private GalleryPostPublisher() {
    }

    private static void ensureRuntime() {
        synchronized (GalleryPostPublisher.class) {
            if (executor == null) {
                executor = Executors.newSingleThreadExecutor();
                main = new Handler(Looper.getMainLooper());
            }
        }
    }

    /** Posts endpoint URL. Pure and JVM-testable. */
    public static String buildPostsUrl(String baseUrl) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/api/gallery/posts";
    }

    /** Public share page for one post (OG preview + redirect to the gallery site). */
    public static String postPageUrl(String postId) {
        return DiagnosticReportUpload.SERVER_BASE_URL + "/gallery/post/" + postId;
    }

    /**
     * The palettes form field: one palette per media, CSV, aligned with the
     * media parts (empty entry for videos). Pure and JVM-testable.
     */
    public static String buildPalettesCsv(List<Media> media) {
        if (media == null || media.isEmpty()) return "";
        StringBuilder csv = new StringBuilder();
        for (int i = 0; i < media.size(); i++) {
            if (i > 0) csv.append(',');
            csv.append(media.get(i).palette == null ? "" : media.get(i).palette);
        }
        return csv.toString();
    }

    /**
     * Client-side guards mirroring the server's post limits. Returns null
     * when the post is acceptable, or a clear English error message.
     * Pure and JVM-testable.
     */
    public static String validatePost(List<Media> media) {
        if (media == null || media.isEmpty()) {
            return "Empty post";
        }
        if (media.size() > MAX_POST_ITEMS) {
            return "A post can hold at most " + MAX_POST_ITEMS + " media ("
                    + media.size() + " selected)";
        }
        long total = 0;
        for (Media item : media) {
            long length = item.source.length();
            if (KIND_VIDEO.equals(item.kind)) {
                if (length > MAX_VIDEO_BYTES) {
                    return "Video " + item.filename + " is too large ("
                            + length + " bytes, max " + MAX_VIDEO_BYTES + ")";
                }
            } else {
                if (length > MAX_PHOTO_BYTES) {
                    return "Photo " + item.filename + " is too large ("
                            + length + " bytes, max " + MAX_PHOTO_BYTES + ")";
                }
            }
            total += length;
            if (total > MAX_POST_BYTES) {
                return "The post is too large (max " + MAX_POST_BYTES + " bytes)";
            }
        }
        return null;
    }

    /**
     * Size of a content-resolver URI in bytes: AssetFileDescriptor first
     * (MediaStore and document URIs), SIZE column as a fallback.
     */
    public static long uriSizeBytes(Context context, Uri uri) {
        if (context == null || uri == null) return -1;
        try (android.content.res.AssetFileDescriptor descriptor =
                     context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (descriptor != null) {
                long length = descriptor.getLength();
                if (length >= 0) return length;
            }
        } catch (Exception ignored) {
            // fall through to the SIZE column
        }
        try (android.database.Cursor cursor = context.getContentResolver().query(uri, null,
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE);
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    return cursor.getLong(sizeIndex);
                }
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** Asynchronous publish of one post; callbacks on the main thread. */
    public static void publish(Context context, String title, String installId,
                               String displayName, String theme, List<Media> media,
                               Listener listener) {
        ensureRuntime();
        final Context appContext = context.getApplicationContext();
        executor.execute(() -> {
            try {
                PublishResult result = publishSync(appContext, title, installId,
                        displayName, theme, media);
                main.post(() -> listener.onPublished(result.postId, result.deleteToken));
            } catch (PostsUnsupportedException unsupported) {
                main.post(listener::onUnsupported);
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> listener.onFailure(message));
            }
        });
    }

    /** Synchronous publish; runs on the caller's executor/thread. */
    static PublishResult publishSync(Context context, String title, String installId,
                                     String displayName, String theme, List<Media> media)
            throws IOException {
        String guardError = validatePost(media);
        if (guardError != null) {
            throw new IOException(guardError);
        }
        List<MultipartFormWriter.Field> fields = new ArrayList<>();
        fields.add(new MultipartFormWriter.Field("title", title == null ? "" : title));
        fields.add(new MultipartFormWriter.Field("install_id", installId == null ? "" : installId));
        fields.add(new MultipartFormWriter.Field("display_name", displayName == null ? "" : displayName));
        fields.add(new MultipartFormWriter.Field("theme", theme == null ? "" : theme));
        fields.add(new MultipartFormWriter.Field("palettes", buildPalettesCsv(media)));
        List<MultipartFormWriter.FilePart> parts = new ArrayList<>();
        for (Media item : media) {
            parts.add(new MultipartFormWriter.FilePart("media", item.filename,
                    item.contentType, item.source));
        }

        HttpURLConnection connection = null;
        try {
            URL url = new URL(buildPostsUrl(DiagnosticReportUpload.SERVER_BASE_URL));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Authorization", "Bearer " + DiagnosticReportUpload.INGEST_TOKEN);
            connection.setRequestProperty("Content-Type",
                    "multipart/form-data; boundary=" + MultipartFormWriter.BOUNDARY);
            long bodyLength = MultipartFormWriter.computeLength(fields, parts);
            connection.setFixedLengthStreamingMode(bodyLength);
            try (OutputStream output = connection.getOutputStream()) {
                MultipartFormWriter.writeBody(output, fields, parts);
            }
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw new PostsUnsupportedException();
            }
            if (code != HttpURLConnection.HTTP_CREATED) {
                throw new IOException("HTTP " + code + (code >= 400
                        ? " — " + readErrorDetail(connection) : ""));
            }
            return parsePostPublishResponse(readInputStream(connection));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Thrown when the collector has no /api/gallery/posts (older server). */
    static final class PostsUnsupportedException extends IOException {
        PostsUnsupportedException() {
            super("The collector does not support posts");
        }
    }

    /**
     * Extracts the post id and the one-time delete token from the
     * collector's publish response
     * ({@code {"status":"published","post":{...,"items":[...],"delete_token":...}}});
     * the id is searched between the "post" marker and the "items" array so
     * item ids never win. Pure and JVM-testable.
     */
    public static PublishResult parsePostPublishResponse(String responseBody) throws IOException {
        if (responseBody == null) {
            throw new IOException("Invalid collector response");
        }
        int postStart = responseBody.indexOf("\"post\"");
        if (postStart < 0) {
            throw new IOException("Collector response has no post");
        }
        int itemsStart = responseBody.indexOf("\"items\"", postStart);
        String postRegion = itemsStart > postStart
                ? responseBody.substring(postStart, itemsStart)
                : responseBody.substring(postStart);
        String id = null;
        Matcher matcher = JSON_STRING_FIELD.matcher(postRegion);
        while (matcher.find()) {
            if ("id".equals(matcher.group(1))) {
                id = matcher.group(2);
                break;
            }
        }
        String deleteToken = null;
        Matcher tokenSearch = Pattern
                .compile("\"delete_token\"\\s*:\\s*\"([^\"]*)\"").matcher(responseBody);
        if (tokenSearch.find()) {
            deleteToken = tokenSearch.group(1);
        }
        if (id == null || id.isEmpty()) {
            throw new IOException("Collector response has no post id");
        }
        return new PublishResult(id, deleteToken == null || deleteToken.isEmpty() ? null : deleteToken);
    }

    private static String readInputStream(HttpURLConnection connection) throws IOException {
        try (InputStream input = connection.getInputStream();
             java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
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
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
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
