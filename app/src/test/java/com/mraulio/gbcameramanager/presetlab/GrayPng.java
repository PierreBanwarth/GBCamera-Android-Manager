package com.mraulio.gbcameramanager.presetlab;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Minimal PNG writer for 8-bit grayscale images, pure {@code java.base}
 * (zlib CRC32 + Deflater). The Preset Lab needs it because AGP compiles the
 * unit-test sources against {@code java.base} only, so {@code javax.imageio}
 * cannot be used here (see {@link LumaGrid}); the encoder stays deliberately
 * tiny: no filters (filter byte 0), no interlace, one IDAT chunk.
 */
public final class GrayPng {

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, (byte) 0x1A, 0x0A};

    private GrayPng() {
    }

    /**
     * @param gray   row-major 8-bit gray values, 0 = black, 255 = white
     * @param width  image width in pixels
     * @param height image height in pixels
     * @return the encoded PNG file content
     */
    public static byte[] encode(byte[] gray, int width, int height) {
        if (gray == null || gray.length != width * height || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid gray grid: "
                    + (gray == null ? "null" : gray.length + " values, " + width + "x" + height));
        }
        // scanlines: one filter byte 0 per row, then the raw gray values
        byte[] raw = new byte[height * (width + 1)];
        for (int y = 0; y < height; y++) {
            raw[y * (width + 1)] = 0;
            System.arraycopy(gray, y * width, raw, y * (width + 1) + 1, width);
        }
        Deflater deflater = new Deflater();
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            while (!deflater.finished()) {
                int count = deflater.deflate(buffer);
                compressed.write(buffer, 0, count);
            }
            return assemble(width, height, compressed.toByteArray());
        } finally {
            deflater.end();
        }
    }

    /** Writes the PNG, creating the parent directory. */
    public static void write(byte[] gray, int width, int height, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, encode(gray, width, height));
    }

    private static byte[] assemble(int width, int height, byte[] idat) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
        byte[] ihdr = ByteBuffer.allocate(13)
                .putInt(width)
                .putInt(height)
                .put((byte) 8)   // bit depth
                .put((byte) 0)   // color type: grayscale
                .put((byte) 0)   // compression: deflate
                .put((byte) 0)   // filter: adaptive
                .put((byte) 0)   // interlace: none
                .array();
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", idat);
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        ByteBuffer header = ByteBuffer.allocate(8);
        header.putInt(data.length);
        header.put(type.getBytes(StandardCharsets.US_ASCII));
        out.write(header.array(), 0, 8);
        out.write(data, 0, data.length);
        CRC32 crc = new CRC32();
        crc.update(type.getBytes(StandardCharsets.US_ASCII));
        crc.update(data, 0, data.length);
        ByteBuffer tail = ByteBuffer.allocate(4);
        tail.putInt((int) crc.getValue());
        out.write(tail.array(), 0, 4);
    }
}
