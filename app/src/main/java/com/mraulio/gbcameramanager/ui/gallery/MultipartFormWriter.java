package com.mraulio.gbcameramanager.ui.gallery;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.List;

/**
 * Minimal multipart/form-data body writer for the community post endpoint
 * ({@code POST /api/gallery/posts}). Pure Java (no Android, no HTTP) so the
 * body building is exercised by JVM unit tests: the publisher computes the
 * exact body length for
 * {@link java.net.HttpURLConnection#setFixedLengthStreamingMode}, then
 * streams the same bytes to the connection. Media parts are exposed as a
 * {@link ByteSource} so large videos stream straight from the content
 * resolver instead of transiting through memory.
 */
public final class MultipartFormWriter {

    /**
     * Fixed boundary: deterministic (JVM-testable byte-exact bodies) and
     * collision-safe — field values that would contain it are rejected
     * instead of silently corrupting the body.
     */
    public static final String BOUNDARY = "----GBCamPostBoundary7MA4YWxkTrZu0jW";

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final String CRLF = "\r\n";

    /** One plain form field (name/value), e.g. title, display_name, palettes. */
    public static final class Field {
        public final String name;
        public final String value;

        public Field(String name, String value) {
            this.name = name == null ? "" : name;
            this.value = value == null ? "" : value;
        }
    }

    /** One media file part ("media" in the posts contract). */
    public static final class FilePart {
        public final String name;
        public final String filename;
        public final String contentType;
        public final ByteSource source;

        public FilePart(String name, String filename, String contentType, ByteSource source) {
            this.name = name == null ? "" : name;
            this.filename = filename == null ? "" : filename;
            this.contentType = contentType == null ? "application/octet-stream" : contentType;
            this.source = source;
        }
    }

    /** A media payload: known length, streamed on demand. */
    public interface ByteSource {
        long length();

        /** Opens a fresh stream over the same bytes (called once per write). */
        InputStream open() throws IOException;
    }

    /** ByteSource over an in-memory buffer (published PNGs). */
    public static ByteSource bytesSource(byte[] bytes) {
        return new ByteSource() {
            @Override
            public long length() {
                return bytes == null ? 0 : bytes.length;
            }

            @Override
            public InputStream open() {
                return new ByteArrayInputStream(bytes == null ? new byte[0] : bytes);
            }
        };
    }

    private MultipartFormWriter() {
    }

    /** Exact byte length of the body {@link #writeBody} produces. */
    public static long computeLength(List<Field> fields, List<FilePart> parts) {
        long total = 0;
        byte[] boundaryLine = ascii("--" + BOUNDARY + CRLF);
        for (Field field : fields) {
            total += boundaryLine.length;
            total += ascii(fieldHeader(field.name)).length;
            total += ascii(field.value).length + 2; // value + CRLF
        }
        for (FilePart part : parts) {
            total += boundaryLine.length;
            total += ascii(fileHeader(part.name, part.filename, part.contentType)).length;
            total += part.source.length() + 2; // bytes + CRLF
        }
        // closing boundary
        total += ascii("--" + BOUNDARY + "--" + CRLF).length;
        return total;
    }

    /** Writes the full multipart body; the byte count matches {@link #computeLength}. */
    public static void writeBody(OutputStream output, List<Field> fields,
                                 List<FilePart> parts) throws IOException {
        byte[] boundaryLine = ascii("--" + BOUNDARY + CRLF);
        byte[] crlf = ascii(CRLF);
        for (Field field : fields) {
            if (field.name.contains(BOUNDARY) || field.value.contains(BOUNDARY)) {
                throw new IOException("Form field contains the multipart boundary");
            }
            output.write(boundaryLine);
            output.write(ascii(fieldHeader(field.name)));
            output.write(ascii(field.value));
            output.write(crlf);
        }
        byte[] chunk = new byte[64 * 1024];
        for (FilePart part : parts) {
            if (part.name.contains(BOUNDARY) || part.filename.contains(BOUNDARY)) {
                throw new IOException("Form part contains the multipart boundary");
            }
            output.write(boundaryLine);
            output.write(ascii(fileHeader(part.name, part.filename, part.contentType)));
            try (InputStream input = part.source.open()) {
                int read;
                while ((read = input.read(chunk)) > 0) {
                    output.write(chunk, 0, read);
                }
            }
            output.write(crlf);
        }
        output.write(ascii("--" + BOUNDARY + "--" + CRLF));
    }

    /** Convenience for tests and callers needing the whole body in memory. */
    public static byte[] buildBody(List<Field> fields, List<FilePart> parts) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        writeBody(buffer, fields, parts);
        return buffer.toByteArray();
    }

    private static String fieldHeader(String name) {
        return "Content-Disposition: form-data; name=\"" + name + "\"" + CRLF + CRLF;
    }

    private static String fileHeader(String name, String filename, String contentType) {
        return "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\""
                + CRLF
                + "Content-Type: " + contentType + CRLF
                + CRLF;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(ASCII);
    }
}
