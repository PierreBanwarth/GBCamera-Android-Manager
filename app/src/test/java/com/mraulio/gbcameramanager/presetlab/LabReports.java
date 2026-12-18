package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GbCameraFrameEncoder;
import com.mraulio.gbcameramanager.gbxcart.LiveExposureAnalysis;
import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Output rendering of the Preset Lab: CSV lines, preview PNGs of the
 * quantized frames and ready-to-paste {@link LiveCameraProfile} lines.
 */
public final class LabReports {

    /**
     * Palette placeholder of the generated profile lines: the profile format
     * carries a palette ID, but the palette is a UI/app concern the harness
     * cannot calibrate, so the owner picks it in the app.
     */
    public static final String DEFAULT_PALETTE_ID = "default";

    private LabReports() {
    }

    /** One RFC-4180-style CSV line: fields with separators or quotes are quoted. */
    public static String csvLine(String... fields) {
        StringBuilder line = new StringBuilder();
        for (int index = 0; index < fields.length; index++) {
            if (index > 0) line.append(',');
            String field = fields[index] == null ? "" : fields[index];
            if (field.indexOf(',') >= 0 || field.indexOf('"') >= 0 || field.indexOf('\n') >= 0) {
                line.append('"').append(field.replace("\"", "\"\"")).append('"');
            } else {
                line.append(field);
            }
        }
        return line.toString();
    }

    /**
     * Renders a quantized live frame as a 4-level grayscale PNG, nearest
     * neighbor upscaled by {@code scale} (x4 in the harness: 512x448). The
     * frame is 3584 bytes (16x14 tiles of 8x8, 2bpp low/high interleaved).
     *
     * @param frame raw sensor frame (GbCameraFrameEncoder output)
     */
    public static void writePreviewPng(byte[] frame, int scale, Path file) throws IOException {
        if (frame == null || frame.length != LiveExposureAnalysis.FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live frame size: "
                    + (frame == null ? "null" : frame.length));
        }
        if (scale < 1) {
            throw new IllegalArgumentException("Preview scale must be >= 1: " + scale);
        }
        int width = GbCameraFrameEncoder.WIDTH * scale;
        int height = GbCameraFrameEncoder.HEIGHT * scale;
        byte[] gray = new byte[width * height];
        int[] grayByTone = {255, 170, 85, 0}; // Game Boy convention: tone 0 = white
        for (int y = 0; y < GbCameraFrameEncoder.HEIGHT; y++) {
            for (int x = 0; x < GbCameraFrameEncoder.WIDTH; x++) {
                int tone = frameTone(frame, x, y);
                int value = grayByTone[tone];
                for (int dy = 0; dy < scale; dy++) {
                    int row = (y * scale + dy) * width;
                    for (int dx = 0; dx < scale; dx++) {
                        gray[row + x * scale + dx] = (byte) value;
                    }
                }
            }
        }
        GrayPng.write(gray, width, height, file);
    }

    /** Decodes the 2bpp tone of one pixel (tile layout of LiveExposureAnalysis). */
    private static int frameTone(byte[] frame, int x, int y) {
        int tile = (y >> 3) * 16 + (x >> 3);
        int base = tile * 16 + (y & 7) * 2;
        int low = frame[base] & 0xFF;
        int high = frame[base + 1] & 0xFF;
        int bit = 7 - (x & 7);
        return ((high >> bit & 1) << 1) | (low >> bit & 1);
    }

    /**
     * Builds the ready-to-paste encoded {@link LiveCameraProfile} line
     * (decode() accepts it verbatim) for one scene winner: manual preset
     * (auto off, no snap), calibration gain, default voltage/reference
     * fields, no temporal effect.
     *
     * @param exposureUs exposure clamped into the physical register bounds
     */
    public static String profileLine(String name, PresetCandidate candidate, int exposureUs) {
        int clampedExposure = Math.max(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                Math.min(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, exposureUs));
        LiveCameraProfile profile = new LiveCameraProfile(name,
                clampedExposure,
                PresetCandidate.CALIBRATION_GAIN_INDEX,
                192,
                candidate.edgeOperation,
                true,
                0,
                3,
                1,
                false,
                candidate.contrastLevel,
                candidate.ditherPattern,
                candidate.ditherHighLight,
                DEFAULT_PALETTE_ID,
                0, 0, false, false);
        return profile.encode();
    }

    /** Writes a text file in UTF-8, creating the parent directory. */
    public static void writeText(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }
}
