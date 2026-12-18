package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GbCameraFrameEncoder;

/**
 * Converts a photo into the 128x112 luma grid the simulated GB Camera sensor
 * consumes (the {@code byte[WIDTH*HEIGHT]} input of
 * {@code GbCameraFrameEncoder.encode}).
 *
 * <p>The conversion mirrors the phone-simulator path: center-crop to the
 * sensor aspect ratio (8:7) then box-average down to the sensor grid, the same
 * two steps as {@code PhoneCameraSimulator.cropAndDownscale} (not accessible
 * from this package, so the algorithm is restated here). Luma is ITU-R
 * Rec. 601 integer luma, the Y of the YUV family the phone simulator reads
 * directly: {@code (299*R + 587*G + 114*B) / 1000}, 0..255.
 *
 * <p>The input is a plain ARGB pixel array (the bulk layout of
 * {@code BufferedImage.getRGB}), not an {@code java.awt} type: AGP compiles
 * the unit-test sources against {@code java.base} only (android.jar patched
 * into the module), so {@code java.awt} types cannot appear in this source
 * set. {@code PresetLab.readPhoto} bridges the gap at runtime.
 */
public final class LumaGrid {

    public static final int WIDTH = GbCameraFrameEncoder.WIDTH;
    public static final int HEIGHT = GbCameraFrameEncoder.HEIGHT;

    private LumaGrid() {
    }

    /**
     * @param argb   row-major packed ARGB pixels ({@code 0xFF000000 | r<<16 | g<<8 | b})
     * @param width  source width
     * @param height source height; the center 8:7 area is used
     * @return row-major 128x112 luma bytes (0 = black, 255 = white)
     */
    public static byte[] fromPixels(int[] argb, int width, int height) {
        if (argb == null || width <= 0 || height <= 0 || argb.length < width * height) {
            throw new IllegalArgumentException("Invalid pixel grid: "
                    + (argb == null ? "null" : argb.length + " pixels, " + width + "x" + height));
        }
        // Center-crop to 8:7 (WIDTH:HEIGHT), the GB Camera sensor aspect.
        int cropWidth = Math.min(width, (int) ((long) height * WIDTH / HEIGHT));
        int cropHeight = Math.min(height, (int) ((long) width * HEIGHT / WIDTH));
        int cropX = (width - cropWidth) / 2;
        int cropY = (height - cropHeight) / 2;
        byte[] output = new byte[WIDTH * HEIGHT];
        for (int ty = 0; ty < HEIGHT; ty++) {
            int srcY0 = cropY + ty * cropHeight / HEIGHT;
            int srcY1 = cropY + (ty + 1) * cropHeight / HEIGHT;
            if (srcY1 <= srcY0) srcY1 = srcY0 + 1;
            for (int tx = 0; tx < WIDTH; tx++) {
                int srcX0 = cropX + tx * cropWidth / WIDTH;
                int srcX1 = cropX + (tx + 1) * cropWidth / WIDTH;
                if (srcX1 <= srcX0) srcX1 = srcX0 + 1;
                int sum = 0;
                int count = 0;
                for (int sy = srcY0; sy < srcY1 && sy < height; sy++) {
                    int row = sy * width;
                    for (int sx = srcX0; sx < srcX1 && sx < width; sx++) {
                        sum += luma(argb[row + sx]);
                        count++;
                    }
                }
                output[ty * WIDTH + tx] = (byte) (count > 0 ? sum / count : 0);
            }
        }
        return output;
    }

    /** Rec. 601 integer luma of an ARGB pixel, 0..255. */
    static int luma(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (299 * r + 587 * g + 114 * b) / 1000;
    }
}
