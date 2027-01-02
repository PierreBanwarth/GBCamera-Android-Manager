package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * JVM tests for the pure multipart/form-data writer of the posts
 * endpoint: byte-exact bodies, exact length computation for fixed-length
 * streaming, and boundary-collision safety.
 */
public class MultipartFormWriterTest {

    private static final String B = "----GBCamPostBoundary7MA4YWxkTrZu0jW";

    private static MultipartFormWriter.ByteSource bytes(byte[] bytes) {
        return MultipartFormWriter.bytesSource(bytes);
    }

    @Test
    public void bodyMatchesTheMultipartFormat() throws IOException {
        List<MultipartFormWriter.Field> fields = Arrays.asList(
                new MultipartFormWriter.Field("title", "My post"),
                new MultipartFormWriter.Field("install_id", "install-1"));
        List<MultipartFormWriter.FilePart> parts = Arrays.asList(
                new MultipartFormWriter.FilePart("media", "photo_0.png",
                        "image/png", bytes(new byte[]{1, 2, 3})));

        byte[] body = MultipartFormWriter.buildBody(fields, parts);
        String text = new String(body, StandardCharsets.UTF_8);

        String expected =
                "--" + B + "\r\n"
                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n"
                + "My post\r\n"
                + "--" + B + "\r\n"
                + "Content-Disposition: form-data; name=\"install_id\"\r\n\r\n"
                + "install-1\r\n"
                + "--" + B + "\r\n"
                + "Content-Disposition: form-data; name=\"media\"; filename=\"photo_0.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n"
                + "\u0001\u0002\u0003\r\n"
                + "--" + B + "--\r\n";
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), body);
    }

    @Test
    public void computeLengthMatchesTheWrittenBody() throws IOException {
        List<MultipartFormWriter.Field> fields = Arrays.asList(
                new MultipartFormWriter.Field("palettes", "bw,,dmz"),
                new MultipartFormWriter.Field("theme", ""));
        List<MultipartFormWriter.FilePart> parts = new ArrayList<>();
        parts.add(new MultipartFormWriter.FilePart("media", "photo_0.png",
                "image/png", bytes(new byte[1024])));
        parts.add(new MultipartFormWriter.FilePart("media", "video_1.mp4",
                "video/mp4", bytes(new byte[2048])));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        MultipartFormWriter.writeBody(output, fields, parts);
        assertEquals(output.size(), MultipartFormWriter.computeLength(fields, parts));
    }

    @Test
    public void emptyValueFieldStillHasDelimiters() throws IOException {
        List<MultipartFormWriter.Field> fields = Arrays.asList(
                new MultipartFormWriter.Field("theme", null));
        byte[] body = MultipartFormWriter.buildBody(fields, new ArrayList<>());
        String text = new String(body, StandardCharsets.UTF_8);
        assertTrue(text.contains("name=\"theme\"\r\n\r\n\r\n"));
        assertTrue(text.endsWith("--" + B + "--\r\n"));
    }

    @Test
    public void fieldContainingTheBoundaryIsRejected() throws IOException {
        List<MultipartFormWriter.Field> fields = Arrays.asList(
                new MultipartFormWriter.Field("title", "x" + B + "y"));
        try {
            MultipartFormWriter.buildBody(fields, new ArrayList<>());
            fail("Expected an IOException for a boundary collision");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("boundary"));
        }
    }

    @Test
    public void partNameContainingTheBoundaryIsRejected() throws IOException {
        List<MultipartFormWriter.FilePart> parts = Arrays.asList(
                new MultipartFormWriter.FilePart("media" + B, "photo_0.png",
                        "image/png", bytes(new byte[1])));
        try {
            MultipartFormWriter.buildBody(new ArrayList<>(), parts);
            fail("Expected an IOException for a boundary collision");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("boundary"));
        }
    }

    @Test
    public void byteSourceLengthAndOpenAgree() throws IOException {
        MultipartFormWriter.ByteSource source = bytes(new byte[]{9, 8, 7});
        assertEquals(3, source.length());
        try (InputStream input = source.open()) {
            assertEquals(9, input.read());
            assertEquals(8, input.read());
            assertEquals(7, input.read());
            assertEquals(-1, input.read());
        }
        // A null buffer behaves as empty, not as a crash.
        MultipartFormWriter.ByteSource empty = bytes(null);
        assertEquals(0, empty.length());
        assertEquals(-1, empty.open().read());
    }
}
