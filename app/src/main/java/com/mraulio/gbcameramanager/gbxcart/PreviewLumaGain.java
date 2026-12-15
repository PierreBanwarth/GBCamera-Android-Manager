package com.mraulio.gbcameramanager.gbxcart;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

/**
 * Brightness-only preview smoothing: keeps a slow reference of the frame mean
 * luma and scales the palette colors so each displayed frame drifts toward
 * that reference, compensating exposure steps without mixing pixels from
 * different captures (no ghosting, the spatial pattern is always the current
 * frame's). Instances belong to the preview worker.
 */
@OptIn(markerClass = UnstableApi.class)
final class PreviewLumaGain {
    /** Reference time constant in microseconds. */
    static final long REFERENCE_TAU_US = 1_500_000;
    /** Largest per-frame gain step, so corrections stay invisible. */
    static final float MAX_SLEW_PER_FRAME = 0.03f;
    static final float MIN_GAIN = 0.6f;
    static final float MAX_GAIN = 1.6f;
    /** Frames darker than this mean level carry no usable brightness signal. */
    static final float MIN_MEAN_LEVEL = 0.02f;

    private float reference = -1f;
    private float gain = 1f;
    private long lastTimeUs = -1;

    /**
     * Updates the servo with the current frame and returns the palette colors
     * scaled by the smoothing gain. {@code toneBrightBin} is the tone index
     * that represents a bright pixel — 0 for every source since the simulated
     * phone-camera encoder emits the Game Boy convention (tone 0 = white); the
     * parameter is kept so tests can exercise the polarity handling.
     */
    int[] apply(GBxCartCommands.LivePalette palette, byte[] frame, int toneBrightBin, long timestampUs) {
        float mean = meanLevel(frame, toneBrightBin);
        if (reference < 0f) {
            reference = mean;
            gain = 1f;
        } else if (mean >= MIN_MEAN_LEVEL) {
            long gapUs = lastTimeUs < 0 ? 0 : Math.max(0, timestampUs - lastTimeUs);
            float alpha = Math.min(1f, gapUs / (float) REFERENCE_TAU_US);
            reference += alpha * (mean - reference);
            float wanted = Math.max(MIN_GAIN, Math.min(MAX_GAIN, reference / mean));
            float step = Math.max(-MAX_SLEW_PER_FRAME, Math.min(MAX_SLEW_PER_FRAME, wanted - gain));
            gain += step;
        }
        lastTimeUs = timestampUs;
        return scaleColors(palette.getColors(), gain);
    }

    /** Current gain, for tests and diagnostics. */
    float gain() {
        return gain;
    }

    /**
     * Mean brightness of a packed 2-bit frame on a 0..1 scale, honoring the
     * tone polarity: the tone sum counts each pixel as 0..3 bright steps.
     */
    static float meanLevel(byte[] frame, int toneBrightBin) {
        int pixelCount = frame.length * 4;
        int toneSum = 0;
        for (int tile = 0; tile < frame.length / 16; tile++) {
            for (int y = 0; y < 8; y++) {
                int low = frame[tile * 16 + y * 2] & 255;
                int high = frame[tile * 16 + y * 2 + 1] & 255;
                toneSum += 2 * Integer.bitCount(high) + Integer.bitCount(low);
            }
        }
        float level = toneSum / (3f * pixelCount);
        return toneBrightBin == 0 ? 1f - level : level;
    }

    /**
     * Scales every palette color linearly by the gain, clamped to 255: black
     * stays black, white saturates, mid tones brighten or dim proportionally.
     */
    static int[] scaleColors(int[] colors, float gain) {
        int[] scaled = new int[colors.length];
        for (int i = 0; i < colors.length; i++) {
            int color = colors[i];
            int r = Math.min(255, Math.round((color >> 16 & 255) * gain));
            int g = Math.min(255, Math.round((color >> 8 & 255) * gain));
            int b = Math.min(255, Math.round((color & 255) * gain));
            scaled[i] = 0xff000000 | r << 16 | g << 8 | b;
        }
        return scaled;
    }
}
