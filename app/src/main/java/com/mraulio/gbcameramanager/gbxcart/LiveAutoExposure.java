package com.mraulio.gbcameramanager.gbxcart;

import androidx.media3.common.util.UnstableApi;

/** Exposure controller for the live camera: fast multiplicative acquisition, then damped tracking. */
@UnstableApi
final class LiveAutoExposure {
    /** Mean tile value (0 = white ... 192 = black) the controller aims for. */
    static final int TARGET = 80;
    static final int MAX_TILE_VALUE = 192;
    private static final int DEADBAND = 8;
    private static final int REACQUIRE_ERROR = 4 * DEADBAND;
    /** Auto never goes above this: longer exposures slow the frame rate and are not useful for live video. */
    static final int MAX_EXPOSURE_MICROSECONDS = 200_000;
    private static final int[] EXPOSURE_BAND_LIMITS = {768, 32_000, 282_000, 573_000};
    private static final int[] FLASHGBX_EXPOSURE_SHIFTS = {
            2, 3, 3, 3, 4, 3, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4,
            4, 4, 4, 5, 4, 5, 5, 5, 5, 5, 6, 5, 6, 6, 6, 7,
            7, 8, 9, 16, 16, 16, 9, 8, 7, 7, 6, 6, 5, 6, 5, 5,
            5, 5, 4, 5
    };
    private static final int FLASHGBX_BRIGHTNESS_DIVISOR = 84;
    /**
     * Half period of the 50 Hz mains: exposures that are multiples of 10 ms integrate an
     * integer number of the 100 Hz light-power modulation of mains-lit LED and fluorescent
     * lighting, so the captured image does not band or pulse. In 16 us register units,
     * 10 ms is exactly 625.
     */
    static final int FLICKER_STEP_UNITS = 625;
    /** Largest accepted distance between the wanted exposure and a flicker-safe multiple. */
    private static final int FLICKER_SNAP_TOLERANCE = 8;
    private static final double ACQUIRE_DAMPING = 1.0;
    private static final double ACQUIRE_MAX_STEP = 2.0;
    private static final double TRACK_DAMPING = 0.75;
    private static final double TRACK_MAX_STEP = 3.0;

    private LiveAutoExposure() {}

    static final class Measurement {
        final int meanTileValue;
        final int brightClipped;
        final int darkClipped;
        final int tiles;

        Measurement(int meanTileValue, int brightClipped, int darkClipped, int tiles) {
            this.meanTileValue = meanTileValue;
            this.brightClipped = brightClipped;
            this.darkClipped = darkClipped;
            this.tiles = tiles;
        }

        int clippedPercent() {
            return (brightClipped + darkClipped) * 100 / tiles;
        }
    }

    static Measurement measure(byte[] frame) {
        if (frame.length != GBxCartCommands.CAMERA_LIVE_FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        final int firstColumn = 4, lastColumn = 11, firstRow = 3, lastRow = 10;
        final int brightClippedTileMaximum = 16;
        final int darkClippedTileMinimum = 176;
        int[] values = new int[(lastColumn - firstColumn + 1) * (lastRow - firstRow + 1)];
        int count = 0;
        int bright = 0;
        int dark = 0;
        for (int row = firstRow; row <= lastRow; row++) {
            for (int column = firstColumn; column <= lastColumn; column++) {
                int value = tileValue(frame, ((row * 16) + column) * 16);
                values[count++] = value;
                if (value <= brightClippedTileMaximum) bright++;
                else if (value >= darkClippedTileMinimum) dark++;
            }
        }
        java.util.Arrays.sort(values);
        int trim = values.length / 10;
        int sum = 0;
        for (int i = trim; i < values.length - trim; i++) sum += values[i];
        return new Measurement(sum / (values.length - trim * 2), bright, dark, values.length);
    }

    private static int tileValue(byte[] frame, int tileOffset) {
        int total = 0;
        for (int row = 0; row < 8; row++) {
            int offset = tileOffset + row * 2;
            total += Integer.bitCount(frame[offset] & 0xff)
                    + 2 * Integer.bitCount(frame[offset + 1] & 0xff);
        }
        return total;
    }

    /** Starts in acquisition (large steps) and switches to tracking once the image is near the target. */
    static final class Session {
        boolean acquiring = true;
        double filteredMean = Double.NaN;
        Measurement measurement;
        int exposureBand = -1;

        int filter(Measurement sample) {
            measurement = sample;
            if (Double.isNaN(filteredMean) || Math.abs(sample.meanTileValue - filteredMean) >= REACQUIRE_ERROR) {
                filteredMean = sample.meanTileValue;
                acquiring = true;
            } else {
                filteredMean = filteredMean * 0.65 + sample.meanTileValue * 0.35;
            }
            return (int) Math.round(filteredMean);
        }

        int maximumExposureUs(long captureIntervalUs) {
            if (captureIntervalUs <= 0) return MAX_EXPOSURE_MICROSECONDS;
            long cadenceLimit = captureIntervalUs * 3 / 4;
            return (int) Math.max(256, Math.min(MAX_EXPOSURE_MICROSECONDS, cadenceLimit));
        }

        int selectExposureBand(int exposureMicroseconds) {
            if (exposureBand < 0) {
                exposureBand = bandFor(exposureMicroseconds);
            }
            while (exposureBand < EXPOSURE_BAND_LIMITS.length
                    && exposureMicroseconds >= EXPOSURE_BAND_LIMITS[exposureBand] * 1.10) exposureBand++;
            while (exposureBand > 0
                    && exposureMicroseconds < EXPOSURE_BAND_LIMITS[exposureBand - 1] * 0.90) exposureBand--;
            return exposureBand;
        }

        private static int bandFor(int exposureMicroseconds) {
            for (int i = 0; i < EXPOSURE_BAND_LIMITS.length; i++) {
                if (exposureMicroseconds < EXPOSURE_BAND_LIMITS[i]) return i;
            }
            return EXPOSURE_BAND_LIMITS.length;
        }
    }

    /**
     * @param exposure       current exposure in 16 microsecond units
     * @param meanTileValue  mean value of the measured tiles
     * @param brightClipped  measured tiles that are almost entirely white
     * @param darkClipped    measured tiles that are almost entirely black
     * @param tiles          number of measured tiles
     */
    static int next(Session session, int exposure, int meanTileValue, int brightClipped, int darkClipped,
                    int tiles, int low, int high) {
        int error = meanTileValue - TARGET;
        if (session.acquiring && Math.abs(error) <= 2 * DEADBAND) session.acquiring = false;
        else if (!session.acquiring && Math.abs(error) > REACQUIRE_ERROR) session.acquiring = true;
        double damping = session.acquiring ? ACQUIRE_DAMPING : TRACK_DAMPING;
        double maxStep = session.acquiring ? ACQUIRE_MAX_STEP : TRACK_MAX_STEP;
        double factor = 1;
        if (Math.abs(error) > DEADBAND) {
            double whiteness = Math.max(1, MAX_TILE_VALUE - meanTileValue);
            factor = Math.pow((MAX_TILE_VALUE - TARGET) / whiteness, damping);
            factor = Math.max(1 / maxStep, Math.min(maxStep, factor));
        }
        int next = (int) Math.round(exposure * factor);
        if (factor > 1 && next <= exposure) next = exposure + 1;
        if (factor < 1 && next >= exposure) next = exposure - 1;

        boolean brightHalf = brightClipped * 2 >= tiles;
        boolean brightThird = brightClipped * 3 >= tiles;
        boolean darkHalf = darkClipped * 2 >= tiles;
        boolean darkThird = darkClipped * 3 >= tiles;
        if (brightThird && darkThird) {
            // Both extremes are present: exposure cannot fix this scene, so do not hunt.
            next = exposure;
        } else if (brightHalf) {
            next = Math.min(next, exposure - Math.max(exposure >> 2, 1));
        } else if (brightThird) {
            next = Math.min(next, exposure - Math.max(exposure >> 4, 1));
        } else if (darkHalf) {
            next = Math.max(next, exposure << 1);
        } else if (darkThird) {
            next = Math.max(next, exposure + Math.max(exposure >> 2, 1));
        }
        return Math.max(low, Math.min(high, next));
    }

    static int next(Session session, int exposure, Measurement measurement, long captureIntervalUs, int low, int high) {
        int mean = session.filter(measurement);
        return next(session, exposure, mean, measurement.brightClipped, measurement.darkClipped,
                measurement.tiles, low, Math.min(high, session.maximumExposureUs(captureIntervalUs) >> 4));
    }

    /**
     * FlashGBX-style auto exposure biased towards flicker-safe exposures: once the
     * wanted exposure reaches one 50 Hz half period (10 ms), it is pulled to the
     * nearest multiple of 10 ms as long as the correction stays within 1/8 of the
     * value, so settled exposures sit on mains-cycle boundaries without the coarse
     * snapping fighting the brightness corrections in brighter or darker scenes.
     */
    static int nextFlashGbxRaw(int exposure, byte[] frame) {
        if (frame.length != GBxCartCommands.CAMERA_LIVE_FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        int total = 0;
        int[][] samples = {
                {0x220, 10, 0x103, 2},
                {0x440, 6, 0x100, 1},
        };
        int[][] columns = {
                {0, 22, 44, 50, 72, 94, 100, 122, 128, 150, 172, 178},
                {0, 22, 44, 50, 72, 94, 100, 122},
        };
        for (int sample = 0; sample < samples.length; sample++) {
            int start = samples[sample][0];
            int rows = samples[sample][1];
            int stride = samples[sample][2];
            int weight = samples[sample][3];
            for (int row = 0; row < rows; row++) {
                for (int column : columns[sample]) {
                    int offset = start + row * stride + column;
                    total += weight * (Integer.bitCount(frame[offset] & 0xFF)
                            + 2 * Integer.bitCount(frame[offset + 1] & 0xFF));
                }
            }
        }
        int level = Math.min(159, total / FLASHGBX_BRIGHTNESS_DIVISOR);
        int shift = level < FLASHGBX_EXPOSURE_SHIFTS.length
                ? FLASHGBX_EXPOSURE_SHIFTS[level] : level < 80 ? 4 : 3;
        int step = exposure >> shift;
        int next = level < 36 ? exposure - step : exposure + step;
        return Math.max(0x10, Math.min(0xFFFF, next));
    }

    static int nextFlashGbx(int exposure, byte[] frame) {
        return snapToFlickerSafe(nextFlashGbxRaw(exposure, frame));
    }

    /**
     * Pulls exposures of at least one 50 Hz half period (625 register units = 10 ms)
     * to the nearest multiple of 10 ms when that moves them by at most 1/8 of the
     * value; shorter exposures are left untouched.
     */
    static int snapToFlickerSafe(int exposureUnits) {
        if (exposureUnits < FLICKER_STEP_UNITS) return exposureUnits;
        long snapped = Math.round((double) exposureUnits / FLICKER_STEP_UNITS) * FLICKER_STEP_UNITS;
        long delta = Math.abs(snapped - exposureUnits);
        if (delta <= exposureUnits / FLICKER_SNAP_TOLERANCE) return (int) snapped;
        return exposureUnits;
    }
}
