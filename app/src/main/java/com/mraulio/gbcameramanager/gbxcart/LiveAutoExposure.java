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

        // Tone-balance controller state (see nextToneBalance).
        int toneDirection = 1;
        double toneStep = 2.0;
        /** Entropy of the latest frame, for the status line. */
        double lastToneEntropy = -1;
        /** Best entropy seen since the last turnaround; the walk turns back below it. */
        double tonePeakEntropy = -1;
        /** Tone bin that means "bright" for the frame source: real GB Camera data uses
         *  0 (white) while the simulated sensor encodes bright luma as 3. */
        int toneBrightBin = 0;
        /** +1 when the walk is blocked at a bound with an all-dark frame (wants more gain),
         *  -1 with an all-bright frame (wants less gain), 0 otherwise. */
        int toneGainAdjust;
        /** Consecutive hold frames at or below the 80 ms plenty threshold; the gain
         *  controller steps down every four of them. */
        int toneCalmFrames;
        int toneRegressions;
        int toneFlatFrames;
        /** True once the walk converged: the exposure freezes until the scene changes. */
        boolean toneSettled;
        /** Entropy at settle time; the hold wakes again when entropy falls below it minus SETTLE_WAKE_DROP. */
        double toneSettleEntropy;
        /** Consecutive wake-qualifying frames seen while settled. */
        int toneLowStreak;
        /** Set while a recording is open: the walk ramps gently because every captured
         *  frame is baked into the video, and the gain ratchet pauses. */
        boolean toneGentleRamp;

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
     * Tone-balance controller: instead of aiming for a target brightness, it hill-climbs
     * the Shannon entropy of the 4-tone histogram of the whole frame, so the picture keeps
     * as many different tones on screen as possible. The entropy is invariant under
     * renaming of the tones, so the controller works for both tone polarities.
     */
    static int[] toneHistogram(byte[] frame) {
        if (frame.length != GBxCartCommands.CAMERA_LIVE_FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        int[] histogram = new int[4];
        for (int tile = 0; tile < 16 * 14; tile++) {
            int base = tile * 16;
            for (int row = 0; row < 8; row++) {
                int low = frame[base + row * 2] & 0xFF;
                int high = frame[base + row * 2 + 1] & 0xFF;
                for (int bit = 7; bit >= 0; bit--) {
                    histogram[((high >> bit & 1) << 1) | (low >> bit & 1)]++;
                }
            }
        }
        return histogram;
    }

    /** Normalized Shannon entropy of a 4-bin histogram: 0 = one tone, 1 = quarter of each. */
    static double toneEntropy(int[] histogram) {
        double entropy = 0;
        int total = 0;
        for (int count : histogram) total += count;
        if (total == 0) return 0;
        for (int count : histogram) {
            if (count == 0) continue;
            double probability = (double) count / total;
            entropy -= probability * (Math.log(probability) / Math.log(2));
        }
        return entropy / 2;
    }

    /** Exposure register units for 80 ms: at or below this, the calibration gain is plenty. */
    private static final int GAIN_CALM_EXPOSURE_UNITS = 5_000;
    /** Entropy at which the walk declares the histogram rich and freezes the exposure. */
    private static final double SETTLE_ENTROPY = 0.85;
    /** A settled hold wakes the walk again below settle entropy minus this margin. */
    private static final double SETTLE_WAKE_DROP = 0.15;
    /** Consecutive wake-qualifying frames needed: dither noise must not wake the walk. */
    private static final int SETTLE_WAKE_STREAK = 4;
    /** Largest per-frame exposure step while a recording is open: a gentle visible ramp. */
    private static final double RECORDING_STEP_CAP = 1.15;

    /**
     * Tone-balance auto exposure. A hill-climb on the entropy of the 4-tone histogram
     * runs only while it has not converged; once the entropy reaches SETTLE_ENTROPY,
     * a real peak (peak at or above 0.5) is approached, or a plateau holds, the
     * exposure freezes. The hold only wakes again after SETTLE_WAKE_STREAK consecutive
     * frames at least SETTLE_WAKE_DROP below the settle entropy, so dither noise and
     * single outliers never restart the walk: a frozen exposure is what keeps the
     * picture from flickering. While settled and rich at a short exposure, a calm
     * ratchet steps the gain down towards the calibration value, raising the exposure
     * by the exact inverse ratio so the total captured light stays constant.
     */
    static int nextToneBalance(Session session, int exposure, int gainIndex, byte[] frame) {
        int[] histogram = toneHistogram(frame);
        double entropy = toneEntropy(histogram);
        session.lastToneEntropy = entropy;
        session.toneGainAdjust = 0;
        if (session.tonePeakEntropy < 0) {
            // First frame only sets the baseline.
            session.tonePeakEntropy = entropy;
            return Math.max(0x10, Math.min(0xFFFF, exposure));
        }
        if (session.toneSettled) {
            if (entropy >= session.toneSettleEntropy - SETTLE_WAKE_DROP) {
                session.toneLowStreak = 0;
                if (entropy >= 0.5 && !session.toneGentleRamp
                        && exposure <= GAIN_CALM_EXPOSURE_UNITS
                        && gainIndex > GBxCartCommands.GAIN_CALIBRATION_INDEX
                        && ++session.toneCalmFrames >= 4) {
                    // The hold sits at a short exposure with gain to spare: step the gain
                    // down and raise the exposure by the inverse ratio, so the picture
                    // brightness stays constant and the hold survives the step.
                    session.toneGainAdjust = -1;
                    session.toneCalmFrames = 0;
                    long next = Math.round(exposure * GBxCartCommands.gainDownRatio(gainIndex));
                    return Math.max(0x10, Math.min(0xFFFF, snapToFlickerSafe((int) next)));
                }
                return exposure;
            }
            if (++session.toneLowStreak < SETTLE_WAKE_STREAK) return exposure;
            // Sustained entropy loss: the scene changed, walk again from here towards
            // the tone the frame is now dominated by. The walk restarts moderately —
            // a x2 stride at a few FPS reads as strobing — and accelerates through the
            // progress branch if the scene really is far away.
            session.toneSettled = false;
            session.toneLowStreak = 0;
            session.tonePeakEntropy = entropy;
            session.toneStep = 1.6;
            session.toneRegressions = 0;
            session.toneFlatFrames = 0;
            session.toneCalmFrames = 0;
            int dominantBin = 0;
            for (int bin = 1; bin < 4; bin++) {
                if (histogram[bin] > histogram[dominantBin]) dominantBin = bin;
            }
            if (dominantBin == session.toneBrightBin) session.toneDirection = -1;
            else if (dominantBin == 3 - session.toneBrightBin) session.toneDirection = 1;
            return walk(session, exposure, histogram);
        }
        if (entropy >= SETTLE_ENTROPY) {
            settle(session, entropy);
            return exposure;
        }
        if (entropy > session.tonePeakEntropy + 0.004) {
            // Progress towards a richer histogram: keep the direction, let the step recover.
            session.tonePeakEntropy = entropy;
            session.toneRegressions = 0;
            session.toneFlatFrames = 0;
            session.toneStep = Math.min(2.0, session.toneStep * 1.2);
        } else if (session.tonePeakEntropy - entropy > 0.15) {
            // Far below the best seen: the walk overshot a narrow peak or the scene changed;
            // search back the other way from here. A structured scene (peak at or above 0.6)
            // gets the refined stride: a x2 stride would just strobe across its peak.
            session.tonePeakEntropy = entropy;
            session.toneDirection = -session.toneDirection;
            session.toneStep = session.tonePeakEntropy >= 0.6
                    ? Math.min(1.4, session.toneStep) : 2.0;
            session.toneRegressions = 0;
            session.toneFlatFrames = 0;
        } else if (entropy < session.tonePeakEntropy - 0.004) {
            // Slightly below the best seen: probably just past the peak.
            session.toneFlatFrames = 0;
            if (++session.toneRegressions >= 2) {
                if (session.tonePeakEntropy >= 0.5) {
                    // A real peak was found and the walk drifted just past it: freeze here
                    // instead of ping-ponging around the maximum.
                    settle(session, session.tonePeakEntropy);
                    return exposure;
                }
                session.toneDirection = -session.toneDirection;
                session.toneStep = Math.max(1.1, session.toneStep / 1.4);
                session.toneRegressions = 0;
                session.tonePeakEntropy = entropy;
            }
        } else {
            // Entropy unchanged: keep walking, refining the step, until a tone boundary
            // appears or the plateau holds enough tones to settle on.
            if (++session.toneFlatFrames >= 4 && entropy >= 0.5) {
                settle(session, entropy);
                return exposure;
            }
            session.toneStep = Math.max(1.1, session.toneStep / 1.5);
        }
        int next = walk(session, exposure, histogram);
        if (next == exposure && entropy < 0.5 && session.toneFlatFrames >= 4) {
            // Blind scene and the walk is blocked at a bound: search the other way, and
            // signal the gain controller. An all-bright frame at any bound means too much
            // light or gain; an all-dark frame only means too little light when even the
            // longest exposure cannot fill the histogram (blocked at the upper bound) —
            // at the lower bound it is what an over-gained bright scene also looks like,
            // so it must not raise the gain.
            int dominantBin = 0;
            for (int bin = 1; bin < 4; bin++) {
                if (histogram[bin] > histogram[dominantBin]) dominantBin = bin;
            }
            if (dominantBin == session.toneBrightBin) {
                session.toneGainAdjust = -1;
            } else if (dominantBin == 3 - session.toneBrightBin && session.toneDirection > 0) {
                session.toneGainAdjust = 1;
            }
            session.toneDirection = -session.toneDirection;
            session.toneStep = 2.0;
            session.toneFlatFrames = 0;
            return exposure;
        }
        return next;
    }

    private static void settle(Session session, double entropy) {
        session.toneSettled = true;
        session.toneSettleEntropy = entropy;
        session.toneLowStreak = 0;
        session.toneRegressions = 0;
        session.toneFlatFrames = 0;
        session.toneCalmFrames = 0;
    }

    /** One multiplicative step of the exposure walk in the current direction. */
    private static int walk(Session session, int exposure, int[] histogram) {
        double step = session.toneStep;
        int dominant = 0;
        for (int count : histogram) dominant = Math.max(dominant, count);
        if (dominant * 2 >= 128 * 112) step = 2.0;
        if (session.tonePeakEntropy >= 0.6 && step > 1.4) {
            // A structured scene has a real entropy peak: a x2 stride would jump over it.
            step = 1.4;
        }
        if (session.toneGentleRamp && step > RECORDING_STEP_CAP) {
            // Every captured frame is baked into the recording, so adaptation moves
            // in small visible ramps instead of strobes.
            step = RECORDING_STEP_CAP;
        }
        long next;
        if (session.toneDirection > 0) {
            next = Math.round(exposure * step);
            if (next <= exposure) next = exposure + 1;
        } else {
            next = Math.round(exposure / step);
            if (next >= exposure) next = exposure - 1;
        }
        int candidate = Math.max(0x10, Math.min(0xFFFF, (int) next));
        int snapped = Math.max(0x10, Math.min(0xFFFF, snapToFlickerSafe((int) next)));
        if (session.toneGentleRamp) {
            // Keep the mains snap only when it does not turn the gentle ramp into a jump.
            double ratio = (double) snapped / exposure;
            if (ratio <= RECORDING_STEP_CAP * 1.02 && ratio >= 1 / (RECORDING_STEP_CAP * 1.02)) {
                return snapped;
            }
            return candidate;
        }
        return snapped;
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
