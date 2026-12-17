package com.mraulio.gbcameramanager.gbxcart;

import androidx.media3.common.util.UnstableApi;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Content statistics of a captured live camera frame, for the telemetry
 * pipeline: reports the distribution of the 2-bit pixel values and derived
 * metrics without ever sending the image itself.
 *
 * <p>The raw 2-bit pixel values differ by source: for the reader sensor 0 is
 * white and 3 is black, while the simulated phone camera encodes bright luma
 * as 3. Pass {@code brightHigh=true} for simulated frames so every derived
 * metric shares one convention: 0 = black, 255 = bright. The {@code vals}
 * histogram always reports the raw sensor distribution.</p>
 *
 * <p>Fields of the returned object, all small integers:</p>
 * <ul>
 * <li>{@code vals} — pixel count of each raw 2-bit value [0..3];</li>
 * <li>{@code mean}, {@code std} — mean and standard deviation, 0-255;</li>
 * <li>{@code bands} — mean of 7 horizontal bands of 16 pixel rows, 0-255
 * each, revealing uneven lighting or exposure banding;</li>
 * <li>{@code h_trans}, {@code v_trans} — count of adjacent pixel pairs that
 * differ, horizontally and vertically: the amount of detail and dithering
 * activity;</li>
 * <li>{@code tiles_bright}, {@code tiles_dark} — tiles whose 64 pixels sum
 * to the clipped thresholds of {@code LiveAutoExposure} (all-white or
 * all-black tiles, saturated areas of the frame);</li>
 * <li>{@code entropy} — normalized Shannon entropy of the value
 * distribution, 0 = single tone, 1 = quarter of each (the convention of
 * {@code LiveAutoExposure.toneEntropy}).</li>
 * </ul>
 */
@UnstableApi
public final class FrameAnalysis {

    /** 64-pixel tile sum threshold for an all-white tile (see LiveAutoExposure). */
    private static final int TILE_BRIGHT_CLIPPED_MIN = 176;
    /** 64-pixel tile sum threshold for an all-black tile (see LiveAutoExposure). */
    private static final int TILE_DARK_CLIPPED_MAX = 16;

    private static final int FRAME_WIDTH = GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH;
    private static final int FRAME_HEIGHT = GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT;
    private static final int FRAME_PIXELS = FRAME_WIDTH * FRAME_HEIGHT;
    private static final int BAND_ROWS = 16;
    private static final int BAND_COUNT = FRAME_HEIGHT / BAND_ROWS;

    private FrameAnalysis() {}

    /**
     * Computes the statistics of one raw live camera frame. Returns null
     * (no telemetry noise) when the frame is absent or has an unexpected
     * size.
     */
    public static JSONObject analyze(byte[] frame, boolean brightHigh) throws JSONException {
        if (frame == null || frame.length != GBxCartCommands.CAMERA_LIVE_FRAME_SIZE) {
            return null;
        }
        int[] pixels = new int[FRAME_PIXELS];
        int[] counts = new int[4];
        long lumaSum = 0;
        long lumaSquareSum = 0;
        long[] bandSums = new long[BAND_COUNT];
        int hTransitions = 0;
        int vTransitions = 0;
        int tilesBright = 0;
        int tilesDark = 0;

        for (int tile = 0; tile < 16 * 14; tile++) {
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            int tileLuma = 0;
            for (int y = 0; y < 8; y++) {
                int low = frame[tile * 16 + y * 2] & 255;
                int high = frame[tile * 16 + y * 2 + 1] & 255;
                int offset = (tileY + y) * FRAME_WIDTH + tileX;
                for (int x = 0; x < 8; x++) {
                    int bit = 7 - x;
                    int value = ((high >> bit & 1) << 1) | (low >> bit & 1);
                    pixels[offset + x] = value;
                    counts[value]++;
                    int luma = brightHigh ? value : 3 - value;
                    tileLuma += luma;
                    lumaSum += luma;
                    lumaSquareSum += (long) luma * luma;
                    bandSums[(tileY + y) / BAND_ROWS] += luma;
                }
            }
            if (tileLuma >= TILE_BRIGHT_CLIPPED_MIN) tilesBright++;
            else if (tileLuma <= TILE_DARK_CLIPPED_MAX) tilesDark++;
        }
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            int rowOffset = y * FRAME_WIDTH;
            for (int x = 1; x < FRAME_WIDTH; x++) {
                if (pixels[rowOffset + x] != pixels[rowOffset + x - 1]) hTransitions++;
            }
        }
        for (int x = 0; x < FRAME_WIDTH; x++) {
            for (int y = 1; y < FRAME_HEIGHT; y++) {
                if (pixels[y * FRAME_WIDTH + x] != pixels[(y - 1) * FRAME_WIDTH + x]) vTransitions++;
            }
        }

        double mean = (double) lumaSum / FRAME_PIXELS;
        double variance = (double) lumaSquareSum / FRAME_PIXELS - mean * mean;
        double std = variance > 0 ? Math.sqrt(variance) : 0.0;
        double entropy = 0.0;
        for (int count : counts) {
            if (count > 0) {
                double p = (double) count / FRAME_PIXELS;
                entropy -= p * (Math.log(p) / Math.log(4));
            }
        }

        JSONObject analysis = new JSONObject();
        JSONArray vals = new JSONArray();
        for (int count : counts) vals.put(count);
        analysis.put("vals", vals);
        analysis.put("mean", scale255(mean));
        analysis.put("std", scale255(std));
        JSONArray bands = new JSONArray();
        int bandPixels = BAND_ROWS * FRAME_WIDTH;
        for (int band = 0; band < BAND_COUNT; band++) {
            bands.put(scale255((double) bandSums[band] / bandPixels));
        }
        analysis.put("bands", bands);
        analysis.put("h_trans", hTransitions);
        analysis.put("v_trans", vTransitions);
        analysis.put("tiles_bright", tilesBright);
        analysis.put("tiles_dark", tilesDark);
        analysis.put("entropy", Math.round(entropy * 100.0) / 100.0);
        return analysis;
    }

    /** Maps a 0-3 luma value to the 0-255 scale, rounded to an int. */
    private static int scale255(double luma3) {
        return (int) Math.round(luma3 * 255.0 / 3.0);
    }
}
