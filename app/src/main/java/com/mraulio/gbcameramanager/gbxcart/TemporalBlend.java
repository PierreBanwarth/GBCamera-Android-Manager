package com.mraulio.gbcameramanager.gbxcart;

/** Causal cross-fade in RGB, using reusable opaque pixel buffers. */
final class TemporalBlend {
    static final long FADE_US = 200_000;

    static void blend(int[] from, int[] to, int[] output, long elapsedUs, boolean enabled) {
        int weight = enabled ? (int) (Math.max(0, Math.min(FADE_US, elapsedUs)) * 256 / FADE_US) : 256;
        if (weight == 0) {
            System.arraycopy(from, 0, output, 0, output.length);
        } else if (weight == 256) {
            System.arraycopy(to, 0, output, 0, output.length);
        } else {
            int inverse = 256 - weight;
            for (int i = 0; i < output.length; i++) {
                int a = from[i];
                int b = to[i];
                int r = (((a >> 16 & 255) * inverse + (b >> 16 & 255) * weight) >> 8);
                int g = (((a >> 8 & 255) * inverse + (b >> 8 & 255) * weight) >> 8);
                int blue = (((a & 255) * inverse + (b & 255) * weight) >> 8);
                output[i] = 0xff000000 | (r << 16) | (g << 8) | blue;
            }
        }
    }

    static long timestamp(long firstUs, long frameIndex, int fps) {
        return firstUs + frameIndex * 1_000_000L / fps;
    }
}
