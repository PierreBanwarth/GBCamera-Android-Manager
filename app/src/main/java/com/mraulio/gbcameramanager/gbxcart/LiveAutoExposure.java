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
    /** The same cap in register units of 16 us, the domain of the tone-balance walk. */
    static final int MAX_AUTO_EXPOSURE_UNITS = MAX_EXPOSURE_MICROSECONDS / 16;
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

    /**
     * Inclusive tile window of the live frame (16 columns x 14 rows of 8x8
     * pixel tiles) that the tone balance and measurement restrict themselves
     * to. Null = the whole frame, the behaviour before spot metering.
     */
    static final class TileWindow {
        final int firstColumn;
        final int lastColumn;
        final int firstRow;
        final int lastRow;

        TileWindow(int firstColumn, int lastColumn, int firstRow, int lastRow) {
            this.firstColumn = Math.max(0, Math.min(15, firstColumn));
            this.lastColumn = Math.max(0, Math.min(15, lastColumn));
            this.firstRow = Math.max(0, Math.min(13, firstRow));
            this.lastRow = Math.max(0, Math.min(13, lastRow));
        }

        boolean isEmpty() {
            return lastColumn < firstColumn || lastRow < firstRow;
        }
    }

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

    /** Number of tiles a window covers. */
    static int windowTiles(TileWindow window) {
        return (window.lastColumn - window.firstColumn + 1)
                * (window.lastRow - window.firstRow + 1);
    }

    /**
     * Entropy noise scale of a windowed histogram versus the whole 224-tile
     * frame: the standard deviation of a histogram fraction scales with
     * 1/sqrt(samples), so thresholds tuned for the frame must widen by
     * sqrt(224/windowTiles) or the dither noise alone keeps waking the walk.
     */
    static double windowNoiseScale(int windowTiles) {
        return Math.sqrt(224.0 / Math.max(1, windowTiles));
    }

    /**
     * Exponential smoothing of the windowed histogram (weight 0.35 on the new
     * frame, ~3 frames of memory). A window move resets it: the old zone's
     * tones have nothing to do with the new one.
     */
    static int[] smoothedWindowHistogram(Session session, int[] histogram, TileWindow window) {
        if (window.firstColumn != session.windowFirstColumn
                || window.lastColumn != session.windowLastColumn
                || window.firstRow != session.windowFirstRow
                || window.lastRow != session.windowLastRow) {
            session.windowFirstColumn = window.firstColumn;
            session.windowLastColumn = window.lastColumn;
            session.windowFirstRow = window.firstRow;
            session.windowLastRow = window.lastRow;
            session.smoothedTonesReady = false;
        }
        if (!session.smoothedTonesReady) {
            for (int tone = 0; tone < 4; tone++) {
                session.smoothedTones[tone] = histogram[tone];
            }
            session.smoothedTonesReady = true;
            return histogram;
        }
        int[] out = new int[4];
        long total = 0;
        for (int tone = 0; tone < 4; tone++) {
            session.smoothedTones[tone] = 0.65 * session.smoothedTones[tone]
                    + 0.35 * histogram[tone];
            out[tone] = (int) Math.round(session.smoothedTones[tone]);
            total += out[tone];
        }
        if (total == 0) return histogram;
        return out;
    }

    /**
     * Warm-up of a fresh session: hold the exposure for the first frames —
     * no level adjusts while the picture is still settling, so the start does
     * not flicker — and average their histograms. When enough frames are in,
     * one bounded jump aims the tone centre of mass at the mid tones (stable
     * and contrasted: neither too black nor too white), and the walk refines
     * for the zone from there. Moving the circle restarts the warm-up.
     */
    private static int warmup(Session session, int exposure, int[] histogram, TileWindow window) {
        session.toneGainAdjust = 0;
        session.lastToneEntropy = toneEntropy(histogram);
        if (window != null) {
            if (window.firstColumn != session.windowFirstColumn
                    || window.lastColumn != session.windowLastColumn
                    || window.firstRow != session.windowFirstRow
                    || window.lastRow != session.windowLastRow) {
                session.windowFirstColumn = window.firstColumn;
                session.windowLastColumn = window.lastColumn;
                session.windowFirstRow = window.firstRow;
                session.windowLastRow = window.lastRow;
                java.util.Arrays.fill(session.warmupTones, 0);
                session.warmupFramesRemaining = TONE_WARMUP_FRAMES;
                session.smoothedTonesReady = false;
            }
        }
        for (int tone = 0; tone < 4; tone++) {
            session.warmupTones[tone] += histogram[tone];
        }
        if (--session.warmupFramesRemaining > 0) {
            return constrainExposureRegister(exposure);
        }
        session.warmupDone = true;
        int[] average = warmupAverage(session, histogram);
        // The zone average seeds the window smoothing, so the EMA continues
        // from it instead of jumping of its own.
        for (int tone = 0; tone < 4; tone++) session.smoothedTones[tone] = average[tone];
        session.smoothedTonesReady = window != null;
        double[] fractions = orientedFractions(session, average);
        System.arraycopy(fractions, 0, session.rawFractions, 0, 4);
        double[] cumulative = cumulativeFractions(fractions);
        System.arraycopy(cumulative, 0, session.lastCumulative, 0, 3);
        session.fractionsInitialized = true;
        session.lastLogExposure = Math.log(exposure) / LN2;
        session.lastToneEntropy = toneEntropy(average);
        double jump = initialJumpLog(fractions);
        if (Math.abs(jump) >= 0.1) {
            session.settleStreak = 0;
            return stepExposure(session, exposure, jump);
        }
        return constrainExposureRegister(exposure);
    }

    /** The warm-up accumulation as a one-frame-sized histogram. */
    private static int[] warmupAverage(Session session, int[] lastHistogram) {
        int[] average = new int[4];
        long total = 0;
        for (int tone = 0; tone < 4; tone++) {
            average[tone] = (int) Math.round(session.warmupTones[tone] / TONE_WARMUP_FRAMES);
            total += average[tone];
        }
        return total == 0 ? lastHistogram : average;
    }

    /**
     * Ballpark first move from the warm-up average: aims the oriented tone
     * centre of mass at the mid tones in one bounded jump. Oriented 3 is the
     * brightest tone, so a mass beyond 1.5 means too much light and the jump
     * is negative.
     */
    static double initialJumpLog(double[] orientedFractions) {
        double centre = 0;
        for (int tone = 0; tone < 4; tone++) centre += tone * orientedFractions[tone];
        double jump = (TONE_BALANCE_TARGET - centre) * TONE_STOPS_PER_UNIT;
        return Math.max(-MAX_INITIAL_JUMP_LOG2, Math.min(MAX_INITIAL_JUMP_LOG2, jump));
    }

    /** Starts in acquisition (large steps) and switches to tracking once the image is near the target. */
    static final class Session {
        boolean acquiring = true;
        double filteredMean = Double.NaN;
        Measurement measurement;
        int exposureBand = -1;

        // Tone-balance controller state (see nextToneBalance).
        /** Entropy of the latest frame, for the status line. */
        double lastToneEntropy = -1;
        /** Tone bin that means "bright" for the frame source: real GB Camera data uses
         *  0 (white) while the simulated sensor encodes bright luma as 3. */
        int toneBrightBin = 0;
        /** +1 when the walk is blocked at a bound with an all-dark frame (wants more gain),
         *  -1 with an all-bright frame (wants less gain), 0 otherwise. */
        int toneGainAdjust;
        /** Consecutive hold frames at or below the 80 ms plenty threshold; the gain
         *  controller steps down every four of them. */
        int toneCalmFrames;
        /** True once the walk converged: the exposure freezes until the scene changes. */
        boolean toneSettled;
        /** Entropy at settle time; the hold wakes again when entropy falls below it minus WAKE_ENTROPY_DROP. */
        double settleEntropy;
        /** Consecutive wake-qualifying frames seen while settled. */
        int wakeStreak;
        /** Set while a recording is open: the walk ramps gently because every captured
         *  frame is baked into the video, and the gain ratchet pauses. */
        boolean toneGentleRamp;
        /** Exponentially smoothed tone histogram while a metering window narrows
         *  the sample: a spot circle covers ~5x fewer pixels than the frame, so
         *  dither noise makes the raw per-frame histogram jump between tones and
         *  the controller kept waking and re-walking. */
        final double[] smoothedTones = new double[4];
        boolean smoothedTonesReady;
        /** Tile bounds of the previous frame's metering window; moving the
         *  circle changes the measured zone and resets the smoothing. */
        int windowFirstColumn = -1;
        int windowLastColumn = -1;
        int windowFirstRow = -1;
        int windowLastRow = -1;
        /** Warm-up: raw histogram accumulation while the first frames are held. */
        final double[] warmupTones = new double[4];
        int warmupFramesRemaining = TONE_WARMUP_FRAMES;
        boolean warmupDone;

        /** Fraction of pixels per oriented tone (0 = darkest ... 3 = brightest), raw
         *  from the latest frame: the solver needs current data, and the per-frame
         *  sampling noise (about 0.003) is far below the step deadband. */
        final double[] rawFractions = new double[4];
        boolean fractionsInitialized;
        /** Estimated slope d(cumulative fraction)/d(log2 exposure) at each of the three
         *  tone thresholds, in oriented space. Negative: raising the exposure moves
         *  pixels upwards through each threshold, shrinking the darker cumulative mass. */
        final double[] thresholdSlopes = {-0.25, -0.25, -0.25};
        /** Cumulative oriented fractions at the last slope-qualifying exposure change. */
        final double[] lastCumulative = new double[3];
        /** Log2 exposure at which the slopes were last measured, for distance ageing. */
        double slopesLogExposure = Double.NaN;
        double lastLogExposure = Double.NaN;
        /** Consecutive negligible-step frames; the walk settles after NEGLECT_STREAK of them. */
        int settleStreak;
        /** Best tone entropy seen during the current walk, with the exposure that
         *  produced it; the stall guard freezes the walk there when the model keeps
         *  circling without progress. -1 before the first walking frame. */
        double bestWalkEntropy = -1;
        int bestWalkExposure;
        /** Model steps in a row that brought no new entropy best. */
        int walkStallFrames;
        /** Entropy before the current discovery probe; -1 when no probe is in flight. */
        double probeEntropy = -1;
        int probeStartExposure;
        int probeDirection;
        int probeSteps;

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
        return toneHistogram(frame, null);
    }

    /**
     * Tone histogram of the given tile window (whole frame when null): the
     * spot-metering circle restricts the tone balance to the zone it covers,
     * so that zone keeps its detail instead of the full-frame average.
     */
    static int[] toneHistogram(byte[] frame, TileWindow window) {
        if (frame.length != GBxCartCommands.CAMERA_LIVE_FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        int firstColumn = 0, lastColumn = 15, firstRow = 0, lastRow = 13;
        if (window != null) {
            if (window.isEmpty()) {
                throw new IllegalArgumentException("Empty metering window");
            }
            firstColumn = window.firstColumn;
            lastColumn = window.lastColumn;
            firstRow = window.firstRow;
            lastRow = window.lastRow;
        }
        int[] histogram = new int[4];
        for (int row = firstRow; row <= lastRow; row++) {
            for (int column = firstColumn; column <= lastColumn; column++) {
                int base = ((row * 16) + column) * 16;
                for (int pixelRow = 0; pixelRow < 8; pixelRow++) {
                    int low = frame[base + pixelRow * 2] & 0xFF;
                    int high = frame[base + pixelRow * 2 + 1] & 0xFF;
                    for (int bit = 7; bit >= 0; bit--) {
                        histogram[((high >> bit & 1) << 1) | (low >> bit & 1)]++;
                    }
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
    /** Entropy at which the histogram is rich enough to freeze the exposure. */
    private static final double SETTLE_ENTROPY = 0.85;
    /** Entropy drop below the settle value that qualifies as a scene change. */
    private static final double WAKE_ENTROPY_DROP = 0.12;
    /** Consecutive wake-qualifying frames needed: dither noise must not wake the walk. */
    private static final int WAKE_STREAK = 3;
    /** Log2 exposure step while the frame shows a single tone (x1.5 blind search). */
    private static final double BLIND_STEP_LOG2 = 0.585;
    /** Largest per-frame log2 exposure step while tracking the entropy gradient (x1.25). */
    private static final double TRACK_STEP_LOG2 = 0.322;
    /** Predicted step below which the walk holds: it must sit above the smallest
     *  ladder step (0.06) so noisy gentle steps are never applied — they fall
     *  through to the discovery probe or the settle instead, and a probe walking
     *  through a saddle is what carries the walk past local plateaus. */
    private static final double HOLD_DEADBAND_LOG2 = 0.08;
    /** Consecutive negligible-step frames needed to freeze the exposure. */
    private static final int NEGLECT_STREAK = 3;
    /** Log2 exposure step that probes for a tone that may exist beyond an empty threshold. */
    private static final double EXPLORE_STEP_LOG2 = 0.15;
    /** Probe steps beyond which an undiscovered tone is declared absent. */
    private static final int PROBE_MAX_STEPS = 4;
    /** Entropy gain that makes a probe a success. */
    private static final double PROBE_GAIN = 0.02;
    /** Entropy dip a probe may tolerate while it walks through the saddle towards
     *  the hidden tone: the balance point is a local maximum along the populated
     *  threshold, so the entropy first drops before the discovery pays off. */
    private static final double PROBE_DIP_TOLERANCE = 0.06;
    /** Log2 exposure distance over which a slope estimate loses its validity: a slope
     *  describes the scene density at the threshold's current position, and probing
     *  moves that position. */
    private static final double SLOPE_MEMORY_LOG2 = 0.7;
    /** Oriented-tone fraction above which a frame counts as blind. */
    private static final double BLIND_FRACTION = 0.98;
    /** Threshold slopes below this magnitude carry no mass and are gated out of the gradient. */
    private static final double SLOPE_FLOOR = 0.02;
    /** Slopes are physical cumulative fractions: clamp them to [-2, 0]. */
    private static final double SLOPE_MAGNITUDE_CAP = 2.0;
    /** Smallest exposure change (log2) that carries usable slope information. */
    private static final double MIN_SLOPE_DELTA = 0.03;
    /** Exponential smoothing weight for the threshold slopes. */
    private static final double SLOPE_SMOOTHING = 0.6;
    /** Decay applied to a slope when nothing crossed its threshold: an empty crossing
     *  band is weak evidence of a low density, so the estimate shrinks gently instead
     *  of being erased, and a tone just beyond the current position stays discoverable. */
    private static final double SLOPE_NULL_DECAY = 0.15;
    /** Largest per-frame exposure step while a recording is open: a gentle visible ramp. */
    private static final double RECORDING_STEP_CAP = 1.15;
    /** Largest per-frame log2 exposure step of the probe undo: a quarter stop
     *  (x1.19). A failed probe used to return its whole distance (up to x1.5)
     *  in one frame — the visible brightness jump users complained about. The
     *  return now runs over a few frames and settles on arrival. */
    private static final double UNDO_STEP_LOG2 = 0.25;
    /**
     * Frames held at the start of a session before the first exposure move.
     * Their histograms are averaged, so the initial adjustment lands on data
     * instead of walking visibly frame by frame — the start does not flicker.
     */
    private static final int TONE_WARMUP_FRAMES = 6;
    /**
     * Tone centre of mass the initial jump aims at: the mid tones, neither
     * too black nor too white — a stable and contrasted starting point.
     */
    private static final double TONE_BALANCE_TARGET = 1.5;
    /** Exposure stops per tone unit of centre-of-mass error for the initial jump. */
    private static final double TONE_STOPS_PER_UNIT = 1.5;
    /** Largest initial jump, in stops. */
    private static final double MAX_INITIAL_JUMP_LOG2 = 2.5;
    private static final double LN2 = Math.log(2);

    /**
     * Tone-balance auto exposure, driven by a scene model instead of by probing the
     * live image. With a static scene and a fixed gain, the cumulative fraction of
     * pixels below each tone threshold is a monotone function of log2(exposure), and
     * all three thresholds slide over the same scene distribution. The controller
     * estimates the local slopes d(cumulative)/d(log2 exposure) from the frames where
     * the exposure actually changed, forms the exact entropy gradient
     * dH/dt = sum_m log2(p_m/p_{m-1}) * dq_m/dt, and takes bounded steps along it:
     * no blind direction reversals, no oscillation around the peak, and every
     * exposure change also feeds the slope estimates, so the walk converges instead
     * of strobing. The walk freezes on a rich histogram (entropy >= SETTLE_ENTROPY)
     * or after a short run of negligible gradients; the freeze only wakes after
     * WAKE_STREAK consecutive frames at least WAKE_ENTROPY_DROP below the settle
     * entropy, so dither noise and single outliers never restart the walk. A frame
     * dominated by a single oriented tone is searched with fixed multiplicative
     * strides, and a blind frame blocked at a bound signals the gain controller.
     * While settled and rich at a short exposure, a calm ratchet steps the gain down
     * towards the calibration value, raising the exposure by the exact inverse ratio
     * so the total captured light stays constant.
     */
    static int nextToneBalance(Session session, int exposure, int gainIndex, byte[] frame) {
        return nextToneBalance(session, exposure, gainIndex, frame, null);
    }

    static int nextToneBalance(Session session, int exposure, int gainIndex, byte[] frame,
                               TileWindow window) {
        int[] histogram = toneHistogram(frame, window);
        // A metering window samples 5x fewer pixels than the frame: the raw
        // per-frame histogram is dominated by dither noise, and the walk kept
        // waking and re-walking. Smooth the windowed histogram over a few
        // frames, and widen the noise-proportional thresholds by the same
        // statistical scale so a stable zone settles like the whole frame did.
        double wakeDrop = WAKE_ENTROPY_DROP;
        double probeDipTolerance = PROBE_DIP_TOLERANCE;
        if (window != null) {
            double noiseScale = windowNoiseScale(windowTiles(window));
            wakeDrop = Math.min(WAKE_ENTROPY_DROP * 2, WAKE_ENTROPY_DROP * noiseScale);
            probeDipTolerance = Math.min(PROBE_DIP_TOLERANCE * 2,
                    PROBE_DIP_TOLERANCE * noiseScale);
        }
        if (!session.warmupDone) {
            return warmup(session, exposure, histogram, window);
        }
        if (window != null) {
            histogram = smoothedWindowHistogram(session, histogram, window);
        }
        double entropy = toneEntropy(histogram);
        session.lastToneEntropy = entropy;
        session.toneGainAdjust = 0;
        double[] fractions = orientedFractions(session, histogram);
        double logExposure = Math.log(exposure) / LN2;
        if (!session.fractionsInitialized) {
            session.fractionsInitialized = true;
            System.arraycopy(fractions, 0, session.rawFractions, 0, 4);
            double[] cumulative = cumulativeFractions(fractions);
            System.arraycopy(cumulative, 0, session.lastCumulative, 0, 3);
            session.lastLogExposure = logExposure;
            return constrainExposureRegister(exposure);
        }
        updateModel(session, fractions, logExposure, !session.toneSettled);
        if (!session.toneSettled && entropy > session.bestWalkEntropy) {
            session.bestWalkEntropy = entropy;
            session.bestWalkExposure = exposure;
            session.walkStallFrames = 0;
        }
        if (session.toneSettled) {
            if (entropy >= session.settleEntropy - wakeDrop) {
                session.wakeStreak = 0;
                return holdOrRatchet(session, exposure, gainIndex);
            }
            if (++session.wakeStreak < WAKE_STREAK) return exposure;
            // Sustained entropy loss: the scene changed, walk again from here. The
            // slope estimates keep their last tracking values and refresh from the
            // frames of the new walk, so the restart moves gently.
            session.toneSettled = false;
            session.wakeStreak = 0;
            session.settleStreak = 0;
            session.probeEntropy = -1;
            // The best point on record belongs to the old scene: the new walk
            // must find its own instead of being pulled back to a stale hold.
            session.bestWalkEntropy = -1;
            session.walkStallFrames = 0;
        }
        if (entropy >= SETTLE_ENTROPY) {
            int snapped = settleSnap(exposure);
            if (snapped == exposure) {
                settle(session, entropy);
                return snapped;
            }
            // The Game Boy register snap moves the exposure: freezing here
            // would trust the histogram of a frame the controller is about
            // to stop holding. Verify at the snapped exposure first, so the
            // hold never settles on stale contrast.
            session.settleStreak = 0;
            return snapped;
        }
        int blindTone = blindTone(session);
        if (blindTone >= 0) {
            session.probeEntropy = -1;
            return blindStep(session, exposure, blindTone);
        }
        if (session.probeEntropy >= 0) {
            // A discovery probe owns the loop until it succeeds or gives up: the
            // ordinary walk must not re-balance the populated thresholds underneath it.
            if (entropy >= session.probeEntropy + PROBE_GAIN) {
                // The probe found hidden mass: walk again from here.
                session.probeEntropy = -1;
                session.settleStreak = 0;
                return constrainExposureRegister(exposure);
            }
            boolean failed = entropy < session.probeEntropy - probeDipTolerance;
            if (!failed && ++session.probeSteps < PROBE_MAX_STEPS) {
                return stepExposure(session, exposure, session.probeDirection * EXPLORE_STEP_LOG2);
            }
            // Nothing beyond the balance: walk back to where the probe started
            // and freeze. The return is capped to a quarter stop per frame —
            // the whole distance in one frame was a visible brightness jump —
            // so it runs over a few frames and settles on arrival; the
            // intermediate frames stay in the probe-in-flight branch above.
            double undoLog = Math.log((double) session.probeStartExposure / exposure) / LN2;
            if (Math.abs(undoLog) <= UNDO_STEP_LOG2) {
                session.probeEntropy = -1;
                settle(session, entropy);
            }
            return stepExposure(session, exposure,
                    Math.max(-UNDO_STEP_LOG2, Math.min(UNDO_STEP_LOG2, undoLog)));
        }
        double[] modelGain = new double[1];
        double deltaLog = modelPredictiveStep(session, modelGain);
        if (modelGain[0] >= PREDICTED_GAIN_FLOOR && Math.abs(deltaLog) >= HOLD_DEADBAND_LOG2) {
            if (session.bestWalkEntropy > 0
                    && entropy <= session.bestWalkEntropy
                    && ++session.walkStallFrames >= WALK_STALL_LIMIT) {
                return freezeAtBest(session, exposure, entropy);
            }
            session.settleStreak = 0;
            return stepExposure(session, exposure, deltaLog);
        }
        int undiscovered = undiscoveredThreshold(session, logExposure);
        if (undiscovered >= 0) {
            session.probeEntropy = entropy;
            session.probeStartExposure = exposure;
            session.probeSteps = 0;
            session.probeDirection = session.rawFractions[undiscovered] == 0 ? 1 : -1;
            return stepExposure(session, exposure, session.probeDirection * EXPLORE_STEP_LOG2);
        }
        // The solve wants less than a perceptible step and no tone hides beyond an
        // empty threshold: hold, and settle once the quiet stretch is confirmed.
        if (++session.settleStreak >= NEGLECT_STREAK) {
            if (modelGain[0] > 0) {
                // The model holds, but the histogram is not rich yet: the linear
                // model underestimates the gain where a threshold is just entering
                // dense scene mass, so probe once towards its most promising
                // direction before freezing. A failed probe undoes exactly and
                // settles; a successful one resumes the walk from beyond the
                // plateau the model could not see past.
                session.probeEntropy = entropy;
                session.probeStartExposure = exposure;
                session.probeSteps = 0;
                session.probeDirection = deltaLog >= 0 ? 1 : -1;
                return stepExposure(session, exposure, session.probeDirection * EXPLORE_STEP_LOG2);
            }
            settle(session, entropy);
            return settleSnap(exposure);
        }
        return constrainExposureRegister(exposure);
    }

    /** Stores the latest tone fractions and, while the walk moves the exposure,
     *  updates the threshold slope estimates from the observed cumulative changes.
     *  While settled the baseline stays fresh instead, so a wake restarts from clean
     *  data and the ratchet's exposure raises do not teach the model that slopes
     *  are zero. */
    private static void updateModel(Session session, double[] fractions, double logExposure,
                                    boolean walking) {
        System.arraycopy(fractions, 0, session.rawFractions, 0, 4);
        double deltaLog = logExposure - session.lastLogExposure;
        session.lastLogExposure = logExposure;
        double[] cumulative = cumulativeFractions(fractions);
        if (!walking || Math.abs(deltaLog) < MIN_SLOPE_DELTA) {
            System.arraycopy(cumulative, 0, session.lastCumulative, 0, 3);
            return;
        }
        double scale = 1 / deltaLog;
        for (int m = 0; m < 3; m++) {
            double raw = (cumulative[m] - session.lastCumulative[m]) * scale;
            raw = Math.max(-SLOPE_MAGNITUDE_CAP, Math.min(0, raw));
            double blend = Math.abs(raw) < 0.005 ? SLOPE_NULL_DECAY : SLOPE_SMOOTHING;
            session.thresholdSlopes[m] += blend * (raw - session.thresholdSlopes[m]);
            session.lastCumulative[m] = cumulative[m];
        }
        session.slopesLogExposure = logExposure;
    }

    /** Fractions per oriented tone: oriented 3 is the brightest tone regardless of the
     *  frame source's polarity, so raising the exposure always moves mass upwards. */
    private static double[] orientedFractions(Session session, int[] histogram) {
        int total = 0;
        for (int count : histogram) total += count;
        double[] oriented = new double[4];
        if (total == 0) return oriented;
        for (int tone = 0; tone < 4; tone++) {
            int o = session.toneBrightBin == 0 ? 3 - tone : tone;
            oriented[o] = (double) histogram[tone] / total;
        }
        return oriented;
    }

    private static double[] cumulativeFractions(double[] fractions) {
        double[] cumulative = new double[3];
        double run = 0;
        for (int m = 0; m < 3; m++) {
            run += fractions[m];
            cumulative[m] = run;
        }
        return cumulative;
    }

    /** The oriented tone that dominates the frame, or -1 when several tones are present. */
    private static int blindTone(Session session) {
        for (int o = 0; o < 4; o++) {
            if (session.rawFractions[o] >= BLIND_FRACTION) return o;
        }
        return -1;
    }

    /** One bounded tracking step. The threshold slopes turn the current tone
     *  fractions into a local model of the histogram at any candidate exposure, and
     *  the candidate the model predicts to gain the most entropy is applied. The
     *  model is only followed within its predicted gain, which keeps the delayed
     *  measurement loop from overshooting into limit cycles. */
    private static final double[] STEP_LADDER = {0.06, 0.12, 0.19, 0.26, TRACK_STEP_LOG2};
    /** Predicted entropy gain below which the model says the walk should hold. The
     *  linear slope model underestimates the gain in convex regions of the scene
     *  distribution (a threshold that just entered the dense mass still carries the
     *  small slope measured at the distribution edge), so the floor stays small.
     *  Steps rejected here fall through to the discovery probe or the settle, and
     *  the floor must stay well above the slope-measurement noise or the walk
     *  oscillates on plateaus. */
    private static final double PREDICTED_GAIN_FLOOR = 0.003;
    /**
     * Model steps in a row without a new entropy best after which the walk freezes
     * at the best point found instead of following the model further. On a bimodal
     * scene (one dark mass, one bright mass, thin mid tones) no exposure fills the
     * four tones: the dominant mass crosses each tone threshold as one block, the
     * clamped slope estimate then predicts that stepping back spreads that block
     * over two tones, and the promised entropy gain is never delivered — the walk
     * reverses every frame around the best point and the preview flickers between
     * clipped dark and clipped bright. Stability beats optimization: the walk
     * freezes at the best point it found and stays there until the scene changes.
     */
    private static final int WALK_STALL_LIMIT = 8;

    /** Best predicted entropy gain of a ladder step from the current position, written
     *  into {@code out[0]} (0 when every direction loses entropy). */
    private static double modelPredictiveStep(Session session, double[] out) {
        double base = predictedEntropy(session, 0);
        double bestDelta = 0;
        double bestGain = 0;
        for (double magnitude : STEP_LADDER) {
            for (int sign = 0; sign < 2; sign++) {
                double delta = sign == 0 ? magnitude : -magnitude;
                double gain = predictedEntropy(session, delta) - base;
                if (gain > bestGain) {
                    bestGain = gain;
                    bestDelta = delta;
                }
            }
        }
        out[0] = bestGain;
        return bestDelta;
    }

    /** Entropy the slope model predicts for a log2 exposure step from the current
     *  position: every threshold sweeps its share of the scene distribution, so the
     *  cumulative fractions move by slope * delta. */
    private static double predictedEntropy(Session session, double delta) {
        double[] fractions = new double[4];
        double previousQ = 0;
        double run = 0;
        for (int m = 1; m < 4; m++) {
            run += session.rawFractions[m - 1];
            double q = run + session.thresholdSlopes[m - 1] * delta;
            q = Math.max(previousQ, Math.min(1, q));
            fractions[m - 1] = q - previousQ;
            previousQ = q;
        }
        fractions[3] = 1 - previousQ;
        double entropy = 0;
        for (double fraction : fractions) {
            if (fraction <= 0) continue;
            entropy -= fraction * (Math.log(fraction) / LN2) / 2;
        }
        return entropy;
    }

    /** An empty tone next to a threshold whose aged slope still credibly promises
     *  scene mass beyond it, or -1 when every tone is either populated or unreachable. */
    private static int undiscoveredThreshold(Session session, double logExposure) {
        for (int m = 1; m < 4; m++) {
            boolean emptyAbove = session.rawFractions[m] <= 0;
            boolean emptyBelow = session.rawFractions[m - 1] <= 0;
            if (emptyAbove == emptyBelow) continue;
            if (Math.abs(agedSlope(session, m, logExposure)) < SLOPE_FLOOR) continue;
            return m;
        }
        return -1;
    }

    /** Slope estimate aged by the exposure distance travelled since it was measured:
     *  a slope describes the scene density at the threshold's current position, and
     *  every probing step moves that position. */
    private static double agedSlope(Session session, int threshold, double logExposure) {
        double slope = session.thresholdSlopes[threshold - 1];
        if (Double.isNaN(session.slopesLogExposure)) return slope;
        double distance = Math.abs(logExposure - session.slopesLogExposure);
        return slope * Math.exp(-distance / SLOPE_MEMORY_LOG2);
    }

    /** A frame dominated by one oriented tone: stride towards filling the histogram,
     *  and signal the gain controller when a bound blocks the stride. */
    private static int blindStep(Session session, int exposure, int blindTone) {
        session.settleStreak = 0;
        int direction = blindTone == 3 ? -1 : 1;
        if (direction > 0 && exposure >= MAX_AUTO_EXPOSURE_UNITS) {
            // Even the longest auto exposure cannot fill the histogram: ask
            // for gain.
            session.toneGainAdjust = 1;
            direction = -1;
        } else if (direction < 0 && exposure <= 0x10) {
            // An all-bright frame at the shortest exposure means too much light or gain.
            session.toneGainAdjust = -1;
            direction = 1;
        }
        return stepExposure(session, exposure, direction * BLIND_STEP_LOG2);
    }

    /** The settled hold: freeze, or ratchet the gain down at a short exposure while
     *  keeping the total captured light constant. */
    private static int holdOrRatchet(Session session, int exposure, int gainIndex) {
        if (session.lastToneEntropy >= 0.5 && !session.toneGentleRamp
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

    /**
     * The walk has stopped making progress: the model keeps promising entropy
     * gains the scene cannot deliver and the best histogram is on record. Return
     * to the best point found and freeze there, on a mains boundary like every
     * settled hold — a frozen exposure is what keeps the picture from flickering.
     */
    private static int freezeAtBest(Session session, int exposure, double entropy) {
        double deltaLog = Math.log((double) session.bestWalkExposure / exposure) / LN2;
        if (Math.abs(deltaLog) < HOLD_DEADBAND_LOG2) {
            // Arrived at the best point: freeze here, like any other settle.
            settle(session, entropy);
            return settleSnap(exposure);
        }
        return stepExposure(session, exposure,
                Math.max(-TRACK_STEP_LOG2, Math.min(TRACK_STEP_LOG2, deltaLog)));
    }

    private static void settle(Session session, double entropy) {
        session.toneSettled = true;
        session.settleEntropy = entropy;
        session.wakeStreak = 0;
        session.settleStreak = 0;
        session.toneCalmFrames = 0;
        session.probeEntropy = -1;
    }

    /** One bounded multiplicative step with a one-unit floor so the walk always moves.
     *  Transit steps are exact: the mains snap is applied once at settle time instead,
     *  so the snapping can never inflate a bounded step into a visible jump. */
    private static int stepExposure(Session session, int exposure, double deltaLog2) {
        if (session.toneGentleRamp) {
            double rampLimit = Math.log(RECORDING_STEP_CAP) / LN2;
            deltaLog2 = Math.max(-rampLimit, Math.min(rampLimit, deltaLog2));
        }
        long next = Math.round(exposure * Math.pow(2.0, deltaLog2));
        if (next == exposure) next = deltaLog2 > 0 ? exposure + 1 : exposure - 1;
        return constrainExposureRegister((int) next);
    }

    /** Settle-time flicker snap: pulls the frozen exposure to the nearest multiple of
     *  one 50 Hz half period when that moves it by at most 1/8, so the hold sits on a
     *  mains-cycle boundary and the picture does not pulse while it is stable. */
    private static int settleSnap(int exposure) {
        return constrainExposureRegister(snapToFlickerSafe(exposure));
    }

    private static int constrainExposureRegister(int exposure) {
        // The register allows up to 0xFFFF (~1.05 s), but the documented auto
        // contract caps the controller at MAX_EXPOSURE_MICROSECONDS: longer
        // exposures slow the frame rate and are not useful for live video.
        // The legacy mean-tracking path already enforced this through
        // Session.maximumExposureUs; the tone-balance controller honors it here.
        return Math.max(0x10, Math.min(MAX_AUTO_EXPOSURE_UNITS, exposure));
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
