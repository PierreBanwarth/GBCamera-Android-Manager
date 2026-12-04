package com.mraulio.gbcameramanager.gbxcart;

/** Adjusts 16-bit little-endian mono PCM gain from the measured peak level so loud sound never clips. */
final class AudioGainController {
    private static final float TARGET_PEAK = 0.45f * 32768f;
    private static final float SILENCE_PEAK = 0.01f * 32768f;
    private static final float MIN_GAIN = 0.05f;
    private static final float MAX_GAIN = 4f;
    private static final float FAST_RELEASE = 0.15f;
    private static final float SLOW_RELEASE = 0.01f;
    private static final int FAST_CHUNKS = 45;

    private float gain = 1f;
    private int chunks;

    float getGain() {
        return gain;
    }

    /** Scales the samples in place. */
    void process(byte[] pcm, int length) {
        int samples = length / 2;
        if (samples == 0) return;
        int peak = 0;
        for (int i = 0; i < samples; i++) {
            peak = Math.max(peak, Math.abs(sample(pcm, i)));
        }
        float next = gain;
        if (peak > SILENCE_PEAK) {
            float wanted = Math.max(MIN_GAIN, Math.min(MAX_GAIN, TARGET_PEAK / peak));
            if (wanted < gain) {
                next = wanted;
            } else {
                float release = chunks < FAST_CHUNKS ? FAST_RELEASE : SLOW_RELEASE;
                next = gain + (wanted - gain) * release;
            }
        }
        // The chunk's own peak must never exceed full scale after scaling.
        if (peak * next > 32767f) next = Math.max(MIN_GAIN, 32767f / peak);
        chunks++;
        // Attenuation applies to the whole chunk (a ramp from a higher gain would clip); increases ramp.
        float start = next < gain ? next : gain;
        for (int i = 0; i < samples; i++) {
            float g = start + (next - start) * (i + 1) / samples;
            int value = Math.round(sample(pcm, i) * g);
            value = Math.max(-32768, Math.min(32767, value));
            pcm[2 * i] = (byte) value;
            pcm[2 * i + 1] = (byte) (value >> 8);
        }
        gain = next;
    }

    private static int sample(byte[] pcm, int index) {
        return (short) ((pcm[2 * index] & 0xff) | (pcm[2 * index + 1] << 8));
    }
}
