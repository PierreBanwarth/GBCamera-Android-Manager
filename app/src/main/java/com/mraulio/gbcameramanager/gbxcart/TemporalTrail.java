package com.mraulio.gbcameramanager.gbxcart;

/** A bounded three-capture RGB window. Instances belong to a single worker. */
final class TemporalTrail {
    private static final long MAX_GAP_US = 2_000_000;
    /** Captures older than this behind the newest take no part in the blend. */
    static final long MAX_AGE_US = 300_000;
    private final int[][] frames;
    private final long[] timesUs = new long[3];
    private int count;
    private int next;
    private long lastTimeUs = -1;

    TemporalTrail(int pixelCount) {
        if (pixelCount < 1) throw new IllegalArgumentException("Invalid frame size");
        frames = new int[3][pixelCount];
    }

    void add(int[] pixels, long timestampUs) {
        if (pixels.length != frames[0].length) throw new IllegalArgumentException("Invalid frame size");
        if (lastTimeUs >= 0 && (timestampUs < lastTimeUs || timestampUs - lastTimeUs > MAX_GAP_US)) {
            count = 0;
        }
        System.arraycopy(pixels, 0, frames[next], 0, pixels.length);
        timesUs[next] = timestampUs;
        next = (next + 1) % frames.length;
        count = Math.min(count + 1, frames.length);
        lastTimeUs = timestampUs;
    }

    void render(int[] output, int strength) {
        if (count == 0 || output.length != frames[0].length || strength < 0 || strength > 100) {
            throw new IllegalArgumentException("Invalid trail state or strength");
        }
        int[] newest = frames[(next + 2) % 3];
        int[] previous = count > 1 ? frames[(next + 1) % 3] : newest;
        int[] oldest = count > 2 ? frames[next] : newest;
        long newestTime = timesUs[(next + 2) % 3];
        int previousWeight = count > 1 && newestTime - timesUs[(next + 1) % 3] <= MAX_AGE_US ? 3 * strength : 0;
        int oldestWeight = count > 2 && newestTime - timesUs[next] <= MAX_AGE_US ? 2 * strength : 0;
        int newWeight = 1000 - previousWeight - oldestWeight;
        for (int i = 0; i < output.length; i++) {
            int a = newest[i], b = previous[i], c = oldest[i];
            int r = ((a >> 16 & 255) * newWeight + (b >> 16 & 255) * previousWeight + (c >> 16 & 255) * oldestWeight + 500) / 1000;
            int g = ((a >> 8 & 255) * newWeight + (b >> 8 & 255) * previousWeight + (c >> 8 & 255) * oldestWeight + 500) / 1000;
            int blue = ((a & 255) * newWeight + (b & 255) * previousWeight + (c & 255) * oldestWeight + 500) / 1000;
            output[i] = 0xff000000 | r << 16 | g << 8 | blue;
        }
    }
}
