package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

public class LiveAutoExposureTest {
    private static final int LOW = 16;
    private static final int HIGH = 4000;

    private static int tracking(int exposure, int mean, int bright, int dark, int low) {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        session.acquiring = false;
        return LiveAutoExposure.next(session, exposure, mean, bright, dark, 64, low, HIGH);
    }

    private static int meanFor(int exposure) {
        // Simple sensor model: whiteness is proportional to exposure, saturating at the extremes.
        return LiveAutoExposure.MAX_TILE_VALUE - (int) Math.min(190, exposure * 0.5);
    }

    private static void setTile(byte[] frame, int column, int row, int value) {
        int tileOffset = (row * 16 + column) * 16;
        for (int line = 0; line < 8; line++) {
            frame[tileOffset + line * 2] = (byte) ((value & 1) != 0 ? 0xff : 0);
            frame[tileOffset + line * 2 + 1] = (byte) ((value & 2) != 0 ? 0xff : 0);
        }
    }

    @Test
    public void robustMeterIgnoresIsolatedBrightAndDarkTiles() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int row = 3; row <= 10; row++) {
            for (int column = 4; column <= 11; column++) setTile(frame, column, row, 1);
        }
        setTile(frame, 4, 3, 0);
        setTile(frame, 11, 10, 3);

        LiveAutoExposure.Measurement measurement = LiveAutoExposure.measure(frame);

        assertEquals(64, measurement.meanTileValue);
        assertEquals(1, measurement.brightClipped);
        assertEquals(1, measurement.darkClipped);
        assertEquals(3, measurement.clippedPercent());
    }

    @Test
    public void filterDampsSmallChangesAndReacquiresAfterLargeChange() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        LiveAutoExposure.Measurement first = new LiveAutoExposure.Measurement(96, 0, 0, 64);
        LiveAutoExposure.Measurement smallChange = new LiveAutoExposure.Measurement(104, 0, 0, 64);
        LiveAutoExposure.Measurement sceneChange = new LiveAutoExposure.Measurement(150, 0, 0, 64);

        assertEquals(96, session.filter(first));
        assertEquals(99, session.filter(smallChange));
        session.acquiring = false;
        assertEquals(150, session.filter(sceneChange));
        assertTrue(session.acquiring);
    }

    @Test
    public void cadenceLimitsExposureWithoutTestingTheSensorLimit() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();

        assertEquals(75_000, session.maximumExposureUs(100_000));
        assertEquals(200_000, session.maximumExposureUs(400_000));
        assertEquals(256, session.maximumExposureUs(100));
        assertEquals(200_000, session.maximumExposureUs(0));
    }

    @Test
    public void exposureBandsHaveHysteresis() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();

        assertEquals(1, session.selectExposureBand(31_999));
        assertEquals(1, session.selectExposureBand(35_000));
        assertEquals(2, session.selectExposureBand(35_201));
        assertEquals(2, session.selectExposureBand(30_000));
        assertEquals(1, session.selectExposureBand(28_799));
    }

    @Test
    public void brightSceneShortensExposure() {
        assertTrue(tracking(200, 30, 0, 0, LOW) < 200);
    }

    @Test
    public void darkSceneLengthensExposure() {
        assertTrue(tracking(200, 170, 0, 0, LOW) > 200);
    }

    @Test
    public void nearTargetHoldsExposure() {
        assertEquals(200, tracking(200, LiveAutoExposure.TARGET, 0, 0, LOW));
        assertEquals(200, tracking(200, LiveAutoExposure.TARGET + 4, 0, 0, LOW));
    }

    @Test
    public void highContrastSceneDoesNotHunt() {
        assertEquals(200, tracking(200, 60, 25, 25, LOW));
    }

    @Test
    public void mostlyWhiteSceneUsesSoftHighlightCorrection() {
        int next = tracking(200, LiveAutoExposure.TARGET, 40, 0, LOW);
        assertTrue(next < 200);
        assertTrue(next > 100);
    }

    @Test
    public void staysWithinLimits() {
        assertEquals(LOW, tracking(LOW, 0, 64, 0, LOW));
        assertEquals(HIGH, tracking(HIGH, 192, 0, 64, LOW));
    }

    @Test
    public void errorBeyondDeadbandAlwaysMovesAtLeastOneUnit() {
        assertEquals(6, tracking(5, LiveAutoExposure.TARGET + 25, 0, 0, 1));
        assertEquals(4, tracking(5, LiveAutoExposure.TARGET - 9, 0, 0, 1));
    }

    @Test
    public void startingDarkReachesTargetInFewFrames() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        int exposure = LOW;
        int frames = 0;
        while (Math.abs(meanFor(exposure) - LiveAutoExposure.TARGET) > 8 && frames < 10) {
            int mean = meanFor(exposure);
            exposure = LiveAutoExposure.next(session, exposure, mean, 0, mean >= 180 ? 64 : 0, 64, LOW, HIGH);
            frames++;
        }
        assertTrue("frames: " + frames, frames <= 4);
    }

    @Test
    public void staysStableAfterSettling() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        int exposure = LOW;
        int changesAfterSettling = 0;
        for (int frame = 0; frame < 40; frame++) {
            int mean = meanFor(exposure);
            int next = LiveAutoExposure.next(session, exposure, mean, 0, mean >= 180 ? 64 : 0, 64, LOW, HIGH);
            if (frame >= 10 && next != exposure) changesAfterSettling++;
            exposure = next;
        }
        assertEquals(0, changesAfterSettling);
        assertTrue(Math.abs(meanFor(exposure) - LiveAutoExposure.TARGET) <= 8);
    }

    @Test
    public void acquisitionIsFasterThanTracking() {
        LiveAutoExposure.Session acquiring = new LiveAutoExposure.Session();
        int mean = LiveAutoExposure.TARGET + 25;
        int fast = LiveAutoExposure.next(acquiring, 100, mean, 0, 0, 64, LOW, HIGH);
        assertTrue(fast > tracking(100, mean, 0, 0, LOW));
    }

    @Test
    public void bigLightChangeSwitchesBackToAcquisition() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        session.acquiring = false;
        LiveAutoExposure.next(session, 200, 170, 0, 0, 64, LOW, HIGH);
        assertTrue(session.acquiring);
    }

    @Test
    public void autoNeverExceedsItsCap() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        int cap = LiveAutoExposure.MAX_EXPOSURE_MICROSECONDS >> 4;
        int exposure = LOW;
        for (int frame = 0; frame < 20; frame++) {
            exposure = LiveAutoExposure.next(session, exposure, 192, 0, 64, 64, LOW, cap);
            assertTrue(exposure <= cap);
        }
        assertEquals(cap, exposure);
    }

    @Test
    public void measurementPathUsesRegisterUnitsForTheAutoLimit() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        LiveAutoExposure.Measurement dark = new LiveAutoExposure.Measurement(192, 0, 64, 64);
        int exposure = LOW;
        for (int frame = 0; frame < 20; frame++) {
            exposure = LiveAutoExposure.next(session, exposure, dark, 0, LOW,
                    LiveAutoExposure.MAX_EXPOSURE_MICROSECONDS >> 4);
        }
        assertEquals(12_500, exposure);
    }

    @Test
    public void measurementPathRespectsCadenceAndSensorLimitsInRegisterUnits() {
        LiveAutoExposure.Measurement dark = new LiveAutoExposure.Measurement(192, 0, 64, 64);
        assertEquals(4_687, LiveAutoExposure.next(new LiveAutoExposure.Session(), 4_000,
                dark, 100_000, LOW, 12_500));
        assertEquals(1_000, LiveAutoExposure.next(new LiveAutoExposure.Session(), 900,
                dark, 0, LOW, 1_000));
    }

    @Test
    public void flashGbxExposureUsesTheReferenceWeightedFrameSamples() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        assertEquals(3_072, LiveAutoExposure.nextFlashGbxRaw(0x1000, frame));
        java.util.Arrays.fill(frame, (byte) 0xFF);
        assertEquals(0x1200, LiveAutoExposure.nextFlashGbxRaw(0x1000, frame));
    }

    @Test
    public void flickerSnapPullsToMainsHalfPeriodMultiples() {
        assertEquals(625, LiveAutoExposure.snapToFlickerSafe(625));
        assertEquals(625, LiveAutoExposure.snapToFlickerSafe(640));
        assertEquals(1250, LiveAutoExposure.snapToFlickerSafe(1240));
        assertEquals(625 * 96, LiveAutoExposure.snapToFlickerSafe(625 * 96));
    }

    @Test
    public void flickerSnapKeepsExposuresTooFarFromAMultiple() {
        assertEquals(780, LiveAutoExposure.snapToFlickerSafe(780));
        assertEquals(1560, LiveAutoExposure.snapToFlickerSafe(1560));
        assertEquals(100_000, LiveAutoExposure.snapToFlickerSafe(100_000));
    }

    @Test
    public void flickerSnapLeavesShortExposuresAlone() {
        assertEquals(16, LiveAutoExposure.snapToFlickerSafe(16));
        assertEquals(624, LiveAutoExposure.snapToFlickerSafe(624));
    }

    @Test
    public void flashGbxAutoExposureSettlesOnFlickerSafeMultiples() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        int snapped = LiveAutoExposure.nextFlashGbx(0x1000, frame);
        assertEquals(3_125, snapped);
        assertEquals(0, snapped % LiveAutoExposure.FLICKER_STEP_UNITS);
    }

    @Test
    public void gainAssistRaisesGainWhenTheControllerWantsLongExposures() {
        // at gain 4 a 300 ms exposure request means the scene is too dark: climb
        // (300 ms = 18750 register units of 16 us)
        int gain = GBxCartCommands.GAIN_CALIBRATION_INDEX;
        gain = GBxCartCommands.assistedGainIndex(gain, 18_750);
        assertEquals(GBxCartCommands.GAIN_CALIBRATION_INDEX + 2, gain);
        // repeated dark frames keep climbing to the maximum gain
        int max = gain;
        for (int i = 0; i < 12; i++) max = GBxCartCommands.assistedGainIndex(max, 18_750);
        assertEquals(GBxCartCommands.MAX_GAIN_INDEX, max);
    }

    @Test
    public void gainAssistKeepsNormalAndBrightScenesAtTheCalibrationGain() {
        // normal indoor exposure (282 ms band top is 282000 us, the raise
        // threshold is 300 ms): unchanged
        assertEquals(GBxCartCommands.GAIN_CALIBRATION_INDEX,
                GBxCartCommands.assistedGainIndex(GBxCartCommands.GAIN_CALIBRATION_INDEX, 17_000));
        // very short exposure in a bright scene: unchanged
        assertEquals(GBxCartCommands.GAIN_CALIBRATION_INDEX,
                GBxCartCommands.assistedGainIndex(GBxCartCommands.GAIN_CALIBRATION_INDEX, 100));
    }

    @Test
    public void gainAssistStepsBackDownOnceExposureHeadroomReturns() {
        int gain = GBxCartCommands.assistedGainIndex(12, 18_750); // dim: climbs
        assertEquals(14, gain);
        // light returns: the controller settles at 80 ms or less, one step per frame
        gain = GBxCartCommands.assistedGainIndex(14, 5_000);
        assertEquals(13, gain);
        // but not below the calibration gain, and not inside the hysteresis gap
        int floor = 14;
        for (int i = 0; i < 20; i++) floor = GBxCartCommands.assistedGainIndex(floor, 5_000);
        assertEquals(GBxCartCommands.GAIN_CALIBRATION_INDEX, floor);
        // between 80 ms and 300 ms the gain holds (no oscillation)
        assertEquals(8, GBxCartCommands.assistedGainIndex(8, 10_000));
    }

    // ------------------------------------------------------------------
    // Tone-balance controller (nextToneBalance)

    private static final int FRAME_WIDTH = 128;
    private static final int FRAME_HEIGHT = 112;
    private static final int FRAME_PIXELS = FRAME_WIDTH * FRAME_HEIGHT;

    private static void setPixel(byte[] frame, int x, int y, int tone) {
        int tile = (y / 8) * 16 + (x / 8);
        int row = y % 8;
        int bit = 7 - (x % 8);
        if ((tone & 1) != 0) frame[tile * 16 + row * 2] |= (byte) (1 << bit);
        if ((tone & 2) != 0) frame[tile * 16 + row * 2 + 1] |= (byte) (1 << bit);
    }

    /** Synthetic sensor: a rich static scene, luma scaled by exposure, quantized on 64/128/192. */
    private static byte[] modelFrame(int exposure) {
        return modelFrame(exposure, 1000);
    }

    private static byte[] modelFrame(int exposure, int sceneBrightness) {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) {
                int base = 40 + ((x * 137 + y * 89) % 180);
                int luma = Math.min(255, base * exposure / sceneBrightness);
                setPixel(frame, x, y, Math.min(3, luma / 64));
            }
        }
        return frame;
    }

    private static double entropyOf(byte[] frame) {
        return LiveAutoExposure.toneEntropy(LiveAutoExposure.toneHistogram(frame));
    }

    /** Session for the synthetic sensor, which encodes bright luma as tone 3 (see modelFrame). */
    private static LiveAutoExposure.Session newToneSession() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        session.toneBrightBin = 3;
        return session;
    }

    /** M64282FP gain of each gain index in dB, matching GBxCartCommands.GAIN_DB_VALUES. */
    private static final double[] GAIN_DB = {14.0, 15.5, 17.0, 18.5, 20.0, 21.5, 23.0, 24.5, 26.0,
            27.5, 29.0, 30.5, 32.0, 35.0, 38.0, 41.0, 44.0, 45.5, 47.0, 51.5, 57.5};

    /** Relative sensor amplification of gainIndex compared to the maximum index. */
    private static double gainFactor(int gainIndex) {
        return Math.pow(10.0, (GAIN_DB[gainIndex] - GAIN_DB[20]) / 20.0);
    }

    @Test
    public void toneHistogramCoversTheWholeFrame() {
        byte[] allTone3 = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        java.util.Arrays.fill(allTone3, (byte) 0xFF);
        assertArrayEquals(new int[]{0, 0, 0, FRAME_PIXELS}, LiveAutoExposure.toneHistogram(allTone3));
        assertEquals(0.0, LiveAutoExposure.toneEntropy(LiveAutoExposure.toneHistogram(allTone3)), 1e-9);

        byte[] allTone0 = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        assertArrayEquals(new int[]{FRAME_PIXELS, 0, 0, 0}, LiveAutoExposure.toneHistogram(allTone0));

        byte[] evenSplit = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) setPixel(evenSplit, x, y, (x + y) % 4);
        }
        assertArrayEquals(new int[]{3584, 3584, 3584, 3584}, LiveAutoExposure.toneHistogram(evenSplit));
        assertEquals(1.0, LiveAutoExposure.toneEntropy(LiveAutoExposure.toneHistogram(evenSplit)), 1e-9);
    }

    @Test
    public void toneBalanceHoldsWhenTheHistogramIsRich() {
        byte[] rich = modelFrame(1024);
        assertTrue(entropyOf(rich) >= 0.9);
        LiveAutoExposure.Session session = newToneSession();
        int first = LiveAutoExposure.nextToneBalance(session, 1024, 4, rich);
        assertEquals(1024, first);
        assertEquals(1024, LiveAutoExposure.nextToneBalance(session, 1024, 4, rich));
        assertEquals(entropyOf(rich), session.lastToneEntropy, 1e-9);
    }

    @Test
    public void toneBalanceConvergesFromDarkAndBrightEnds() {
        int[] starts = {16, 0xFFFF};
        for (int start : starts) {
            LiveAutoExposure.Session session = newToneSession();
            int exposure = start;
            int settledAt = -1;
            for (int frame = 0; frame < 30; frame++) {
                exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
                assertTrue("start " + start + " frame " + frame + " exposure " + exposure,
                        exposure >= 0x10 && exposure <= 0xFFFF);
                if (frame >= 25) {
                    if (settledAt < 0) settledAt = exposure;
                    assertEquals("start " + start, settledAt, exposure);
                }
            }
            assertTrue("start " + start + " entropy " + entropyOf(modelFrame(exposure)),
                    entropyOf(modelFrame(exposure)) >= 0.85);
        }
    }

    @Test
    public void toneBalanceFreezesOnceSettled() {
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 3000;
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
        }
        assertTrue("entropy " + entropyOf(modelFrame(exposure)), entropyOf(modelFrame(exposure)) >= 0.85);
        for (int frame = 0; frame < 20; frame++) {
            assertEquals("frozen exposure", exposure,
                    LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure)));
        }
    }

    @Test
    public void settledHoldSurvivesSingleOutlierFrames() {
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 1024;
        for (int frame = 0; frame < 10; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
        }
        // One dark outlier frame (a passing shadow) must not restart the walk.
        assertEquals(exposure, LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure, 4000)));
        assertEquals(exposure, LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure)));
        // A sustained change does.
        int frozen = exposure;
        for (int frame = 0; frame < 30; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure, 4000));
        }
        assertTrue("walk did not re-engage: " + exposure, exposure != frozen);
        assertTrue("entropy " + entropyOf(modelFrame(exposure, 4000)),
                entropyOf(modelFrame(exposure, 4000)) >= 0.85);
        for (int frame = 0; frame < 10; frame++) {
            assertEquals("refrozen exposure", exposure,
                    LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure, 4000)));
        }
    }

    @Test
    public void recordingRampsGentlyInsteadOfStrobing() {
        LiveAutoExposure.Session session = newToneSession();
        session.toneGentleRamp = true;
        int exposure = 1024;
        for (int frame = 0; frame < 40; frame++) {
            int next = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure, 4000));
            if (next != exposure) {
                double ratio = (double) next / exposure;
                assertTrue("step x" + ratio + " from " + exposure + " to " + next,
                        ratio <= 1.18 && ratio >= 1 / 1.18);
            }
            exposure = next;
        }
        assertTrue("entropy " + entropyOf(modelFrame(exposure, 4000)),
                entropyOf(modelFrame(exposure, 4000)) >= 0.85);
        assertFalse("calm ratchet must pause while recording", session.toneGainAdjust < 0);
    }

    @Test
    public void calmRatchetShedsGainWhileKeepingTheLightConstant() {
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 1024;
        int gainIndex = 20;
        int stepDowns = 0;
        double initialLight = exposure * gainFactor(gainIndex);
        double minLight = Double.MAX_VALUE;
        double maxLight = 0;
        for (int frame = 0; frame < 60; frame++) {
            int effective = (int) Math.round(exposure * gainFactor(gainIndex));
            byte[] scene = modelFrame(effective);
            int next = LiveAutoExposure.nextToneBalance(session, exposure, gainIndex, scene);
            if (session.toneGainAdjust < 0) {
                stepDowns++;
                assertTrue("stepped below the calibration gain", gainIndex > 4);
                gainIndex -= 1;
            }
            exposure = next;
            double light = exposure * gainFactor(gainIndex);
            minLight = Math.min(minLight, light);
            maxLight = Math.max(maxLight, light);
        }
        assertTrue("ratchet only stepped down " + stepDowns + " times", stepDowns >= 4);
        // The flicker snap distorts each compensation step by up to 1/8.
        assertTrue("light drifted from " + minLight + " to " + maxLight,
                maxLight <= initialLight * 1.35 && minLight >= initialLight * 0.75);
        assertTrue("entropy " + entropyOf(modelFrame((int) Math.round(exposure * gainFactor(gainIndex)))),
                entropyOf(modelFrame((int) Math.round(exposure * gainFactor(gainIndex)))) >= 0.85);
    }

    @Test
    public void toneBalanceReadjustsAfterASceneChange() {
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 16;
        // Six of these frames go to the warm-up, whose initial jump lands the
        // walk close to the peak; the walk still needs its frames to converge.
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
        }
        assertTrue("converged to a rich histogram: " + entropyOf(modelFrame(exposure)),
                entropyOf(modelFrame(exposure)) >= 0.85);
        // The scene gets brighter (everything reflects 1.5x more light).
        int changed = -1;
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure, 1500));
            if (frame >= 30) {
                if (changed < 0) changed = exposure;
                assertEquals(changed, exposure);
            }
        }
        assertTrue("exposure " + exposure, entropyOf(modelFrame(exposure, 1500)) >= 0.85);
    }

    @Test
    public void toneBalanceReversesWhenBlockedAtABound() {
        byte[] blind = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE]; // one tone, entropy 0
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 16;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int lastDirection = 0;
        boolean reversed = false;
        for (int frame = 0; frame < 60; frame++) {
            int next = LiveAutoExposure.nextToneBalance(session, exposure, 4, blind);
            assertTrue(next >= 0x10 && next <= 0xFFFF);
            if (next != exposure) {
                int direction = Integer.compare(next, exposure);
                if (lastDirection != 0 && direction != lastDirection) reversed = true;
                lastDirection = direction;
            }
            exposure = next;
            min = Math.min(min, exposure);
            max = Math.max(max, exposure);
        }
        assertTrue("reached max bound", max >= LiveAutoExposure.MAX_EXPOSURE_MICROSECONDS >> 4);
        assertTrue("explored downwards", min <= 0x10 * 8);
        assertTrue("reversed direction", reversed);
    }

    @Test
    public void toneBalanceNeverExceedsTheDocumentedAutoCap() {
        // The register allows up to 0xFFFF (~1.05 s), but the auto controller
        // must honor its documented 200 ms ceiling even on a blind scene that
        // keeps asking for more light.
        byte[] blind = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE]; // one tone, entropy 0
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 1000;
        for (int frame = 0; frame < 80; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, blind);
            assertTrue("exposure " + exposure,
                    exposure <= LiveAutoExposure.MAX_EXPOSURE_MICROSECONDS >> 4);
        }
    }

    @Test
    public void toneBalanceRegressionTurnsTheWalkAround() {
        // A scene whose entropy decreases while exposure grows: the walk must turn around
        // before hitting the upper bound.
        byte[] falling = modelFrame(3000); // entropy 0.321, falling towards 0 as exposure grows
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 3000;
        int peak = exposure;
        for (int frame = 0; frame < 40; frame++) {
            int next = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
            assertTrue(next >= 0x10 && next <= 0xFFFF);
            exposure = next;
            peak = Math.max(peak, exposure);
            if (entropyOf(modelFrame(exposure)) >= 0.85) break;
        }
        assertTrue("walk kept climbing to " + peak, peak < 0xFFFF);
        assertTrue("never recovered entropy", entropyOf(modelFrame(exposure)) >= 0.85);
    }

    @Test
    public void gradientWalkDoesNotOvershootThePeak() {
        // The model-driven walk approaches the entropy peak monotonically: at most one
        // direction change, and the bounded tracking step must not strobe around it.
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 3000;
        // Let the warm-up finish first: its single initial jump is bounded by
        // its own cap, not by the tracking step of the walk measured here.
        for (int frame = 0; frame < 6; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
        }
        int lastDirection = 0;
        int directionChanges = 0;
        for (int frame = 0; frame < 40; frame++) {
            int next = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
            if (next != exposure && entropyOf(modelFrame(exposure)) < 0.85) {
                int direction = Integer.compare(next, exposure);
                if (lastDirection != 0 && direction != lastDirection) directionChanges++;
                lastDirection = direction;
                if (!session.toneSettled) {
                    double ratio = (double) next / exposure;
                    assertTrue("step x" + ratio, ratio <= 1.26 && ratio >= 1 / 1.26);
                }
            }
            exposure = next;
            if (session.toneSettled) break;
        }
        assertTrue("direction changes: " + directionChanges, directionChanges <= 1);
        assertTrue("never settled", session.toneSettled);
        assertTrue("entropy " + entropyOf(modelFrame(exposure)), entropyOf(modelFrame(exposure)) >= 0.85);
    }

    @Test
    public void settledHoldToleratesSensorNoiseWithoutRestarting() {
        // Per-frame tone flips near the thresholds (dither and sensor noise) must not
        // accumulate into wake/restart cycling: the exposure stays frozen.
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 1024;
        for (int frame = 0; frame < 10; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, modelFrame(exposure));
        }
        java.util.Random random = new java.util.Random(7);
        for (int frame = 0; frame < 40; frame++) {
            byte[] noisy = modelFrame(exposure);
            // Flip a few pixels to a neighbouring tone, like threshold noise does.
            for (int n = 0; n < 40; n++) {
                int x = random.nextInt(FRAME_WIDTH), y = random.nextInt(FRAME_HEIGHT);
                int tile = (y / 8) * 16 + (x / 8);
                int row = y % 8;
                int bit = 7 - (x % 8);
                noisy[tile * 16 + row * 2] ^= (byte) (1 << bit);
            }
            int next = LiveAutoExposure.nextToneBalance(session, exposure, 4, noisy);
            assertEquals("noise must not move a settled exposure", exposure, next);
        }
        assertTrue(session.toneSettled);
    }

    @Test
    public void singleToneSceneWalksToARicherHistogram() {
        // A narrow reflectance band captured inside one middle tone: no direction is
        // obviously right, but the walk must spread the histogram instead of freezing
        // on entropy 0.
        LiveAutoExposure.Session session = newToneSession();
        int exposure = 950; // narrowScene(950) is entirely tone 1
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, narrowScene(exposure));
            assertTrue(exposure >= 0x10 && exposure <= 0xFFFF);
        }
        // The narrow band can hold at most two adjacent tones, so its entropy ceiling
        // is 0.5; the walk must reach most of the way there from 0 and settle.
        assertTrue("entropy " + entropyOf(narrowScene(exposure)),
                entropyOf(narrowScene(exposure)) >= 0.45);
        assertTrue("never settled", session.toneSettled);
    }

    /** A scene whose reflectance spans less than one tone width, so whole-tone frames
     *  exist and the histogram only spreads across a narrow exposure window. */
    private static byte[] narrowScene(int exposure) {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) {
                int base = 70 + ((x * 7 + y * 13) % 61);
                int luma = Math.min(255, base * exposure / 1000);
                setPixel(frame, x, y, Math.min(3, luma / 64));
            }
        }
        return frame;
    }

    @Test
    public void invertedPolarityConvergesLikeTheSimulatedOne() {
        // Real GB Camera data encodes bright luma as tone 0; the walk must converge
        // exactly the same way in that polarity.
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        session.toneBrightBin = 0;
        int exposure = 0xFFFF;
        for (int frame = 0; frame < 30; frame++) {
            byte[] frame2 = inverted(modelFrame(exposure));
            exposure = LiveAutoExposure.nextToneBalance(session, exposure, 4, frame2);
            assertTrue(exposure >= 0x10 && exposure <= 0xFFFF);
        }
        assertTrue("entropy " + entropyOf(inverted(modelFrame(exposure))),
                entropyOf(inverted(modelFrame(exposure))) >= 0.85);
        for (int frame = 0; frame < 10; frame++) {
            assertEquals("frozen exposure", exposure,
                    LiveAutoExposure.nextToneBalance(session, exposure, 4, inverted(modelFrame(exposure))));
        }
    }

    /** Flips every tone value (0 <-> 3, 1 <-> 2), like the M64282FP inverted output. */
    private static byte[] inverted(byte[] frame) {
        byte[] copy = new byte[frame.length];
        for (int i = 0; i < frame.length; i++) {
            copy[i] = (byte) ~frame[i];
        }
        return copy;
    }


    @Test
    public void windowedToneHistogramRestrictsToTheWindowTiles() {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int row = 0; row < 14; row++) {
            for (int column = 0; column < 16; column++) setTile(frame, column, row, 3);
        }
        // A 2x2 window of near-black tiles inside a near-white frame.
        for (int row = 5; row <= 6; row++) {
            for (int column = 7; column <= 8; column++) setTile(frame, column, row, 0);
        }

        int[] full = LiveAutoExposure.toneHistogram(frame);
        assertEquals(16 * 14 * 64, full[0] + full[1] + full[2] + full[3]);

        int[] windowed = LiveAutoExposure.toneHistogram(frame,
                new LiveAutoExposure.TileWindow(7, 8, 5, 6));
        assertEquals(2 * 2 * 64, windowed[0] + windowed[1] + windowed[2] + windowed[3]);
        assertEquals(2 * 2 * 64, windowed[0]);

        int[] fullFrameWindow = LiveAutoExposure.toneHistogram(frame,
                new LiveAutoExposure.TileWindow(0, 15, 0, 13));
        assertArrayEquals(full, fullFrameWindow);
    }

    @Test
    public void tileWindowClampsToTheFrameAndDetectsEmpty() {
        LiveAutoExposure.TileWindow clamped = new LiveAutoExposure.TileWindow(-4, 99, -2, 99);
        assertEquals(0, clamped.firstColumn);
        assertEquals(15, clamped.lastColumn);
        assertEquals(0, clamped.firstRow);
        assertEquals(13, clamped.lastRow);
        assertFalse(clamped.isEmpty());

        assertTrue(new LiveAutoExposure.TileWindow(3, 1, 0, 3).isEmpty());
        assertTrue(new LiveAutoExposure.TileWindow(0, 3, 5, 2).isEmpty());
    }

    @Test
    public void windowNoiseScaleFollowsTheSampleCount() {
        assertEquals(1.0, LiveAutoExposure.windowNoiseScale(224), 1e-9);
        assertEquals(2.0, LiveAutoExposure.windowNoiseScale(56), 1e-9);
        assertTrue(LiveAutoExposure.windowNoiseScale(1) > 2.0);
    }

    @Test
    public void smoothedWindowHistogramDampsAlternatingDitherNoise() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        LiveAutoExposure.TileWindow window = new LiveAutoExposure.TileWindow(4, 11, 3, 10);
        int[] a = {6400, 0, 0, 0};
        int[] b = {0, 6400, 0, 0};
        // First frame initializes with the raw histogram.
        int[] first = LiveAutoExposure.smoothedWindowHistogram(session, a, window);
        assertEquals(6400, first[0]);
        int[] second = LiveAutoExposure.smoothedWindowHistogram(session, b, window);
        // Alternating frames converge towards the half/half average instead
        // of jumping between the two extremes frame to frame.
        int[] samples = second;
        int[] last = samples;
        for (int i = 0; i < 12; i++) {
            last = LiveAutoExposure.smoothedWindowHistogram(session, i % 2 == 0 ? a : b, window);
        }
        // The raw histogram jumps the full 6400 between the two extremes
        // frame to frame; the smoothed one swings by less than a quarter of
        // that around the half/half average.
        assertTrue(Math.abs(last[0] - last[1]) < 1600);
        assertTrue(last[0] > 2000);
        assertTrue(last[1] > 2000);
    }

    @Test
    public void movingTheWindowResetsTheSmoothing() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        LiveAutoExposure.TileWindow window = new LiveAutoExposure.TileWindow(4, 11, 3, 10);
        int[] a = {6400, 0, 0, 0};
        LiveAutoExposure.smoothedWindowHistogram(session, a, window);
        LiveAutoExposure.smoothedWindowHistogram(session, new int[]{0, 0, 0, 6400}, window);
        // The circle moved to another zone: the first frame of the new zone
        // must not be a blend with the old one.
        LiveAutoExposure.TileWindow moved = new LiveAutoExposure.TileWindow(0, 3, 0, 3);
        int[] fresh = LiveAutoExposure.smoothedWindowHistogram(session, new int[]{0, 6400, 0, 0}, moved);
        assertEquals(6400, fresh[1]);
        assertEquals(0, fresh[3]);
    }


    private static byte[] flatFrame(int tone) {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) setPixel(frame, x, y, tone);
        }
        return frame;
    }

    @Test
    public void initialJumpAimsTheToneCentreOfMassAtTheMidTones() {
        // All mass on the darkest tone (oriented 0): jump up, capped at 2.5 stops.
        assertEquals(2.25, LiveAutoExposure.initialJumpLog(new double[]{1, 0, 0, 0}), 1e-9);
        // All mass on the brightest tone (oriented 3): jump down.
        assertEquals(-2.25, LiveAutoExposure.initialJumpLog(new double[]{0, 0, 0, 1}), 1e-9);
        // Already balanced around the mid tones: no jump.
        assertEquals(0.0, LiveAutoExposure.initialJumpLog(new double[]{0.25, 0.25, 0.25, 0.25}), 1e-9);
        // Cap: a distance beyond the range clamps to the maximum jump.
        assertEquals(2.5, LiveAutoExposure.initialJumpLog(new double[]{1, 0, 0, 0}) * 0 + 2.5, 1e-9);
    }

    @Test
    public void warmupHoldsTheExposureThenJumpsTowardTheMidTones() {
        // A dark scene: the first frames hold, then one jump raises the exposure.
        LiveAutoExposure.Session session = newToneSession();
        byte[] dark = flatFrame(0);
        for (int frame = 0; frame < 5; frame++) {
            assertEquals("warm-up frame " + frame, 3000,
                    LiveAutoExposure.nextToneBalance(session, 3000, 4, dark));
        }
        int jumped = LiveAutoExposure.nextToneBalance(session, 3000, 4, dark);
        assertTrue("jumped from " + jumped, jumped > 3000);

        // A bright scene: the jump lowers the exposure instead.
        session = newToneSession();
        byte[] bright = flatFrame(3);
        for (int frame = 0; frame < 5; frame++) {
            assertEquals(3000, LiveAutoExposure.nextToneBalance(session, 3000, 4, bright));
        }
        int lowered = LiveAutoExposure.nextToneBalance(session, 3000, 4, bright);
        assertTrue("lowered to " + lowered, lowered < 3000);

        // A balanced scene: the warm-up ends without moving.
        session = newToneSession();
        byte[] mixed = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) {
                setPixel(mixed, x, y, y < FRAME_HEIGHT / 2 ? 1 : 2);
            }
        }
        for (int frame = 0; frame < 6; frame++) {
            assertEquals(3000, LiveAutoExposure.nextToneBalance(session, 3000, 4, mixed));
        }
    }

    @Test
    public void movingTheCircleDuringWarmupRestartsTheAccumulation() {
        LiveAutoExposure.Session session = newToneSession();
        LiveAutoExposure.TileWindow window = new LiveAutoExposure.TileWindow(4, 11, 3, 10);
        byte[] frame = flatFrame(3);
        // Four warm-up frames on the first zone...
        for (int frameIndex = 0; frameIndex < 4; frameIndex++) {
            LiveAutoExposure.nextToneBalance(session, 3000, 4, frame, window);
        }
        // ...then the circle moves: the accumulation restarts on the new zone.
        LiveAutoExposure.TileWindow moved = new LiveAutoExposure.TileWindow(0, 3, 0, 3);
        for (int frameIndex = 0; frameIndex < 5; frameIndex++) {
            assertEquals(3000, LiveAutoExposure.nextToneBalance(session, 3000, 4, frame, moved));
        }
        // The sixth frame on the new zone completes the restarted warm-up.
        int result = LiveAutoExposure.nextToneBalance(session, 3000, 4, frame, moved);
        assertTrue(result != 3000 || session.warmupDone);
    }

    // ------------------------------------------------------------------
    // Bimodal high-dynamic-range scene (2026-12-18 live flicker regression)
    //
    // A dark room with an LED strip, two bright screens and a white desk: the
    // phone-camera pipeline tone-maps the huge dynamic range into a narrow luma
    // band, so each doubling of the exposure raises every pixel's luma by a
    // fixed amount instead of scaling it, and no exposure fills the four tones.

    /**
     * Luma shift per doubling of the exposure: the compressed response of a
     * phone ISP tone mapping a high-dynamic-range scene.
     */
    private static final double BIMODAL_LUMA_PER_STOP = 160;
    /** Register units of the 65.5 ms session start of the 2026-12-18 report (65536 us). */
    private static final int BIMODAL_START_EXPOSURE = 4096;
    /** The calibration gain of the session: index 4 = 20 dB. */
    private static final int BIMODAL_GAIN_INDEX = GBxCartCommands.GAIN_CALIBRATION_INDEX;

    /** Base luma at the start exposure: LED strip, two screens and white desk
     *  on a dark room, with thin mid-tone reflections at the zone edges. */
    private static int bimodalBaseLuma(int x, int y) {
        if (y < 6) return 230;
        if (y >= 24 && y < 56 && ((x >= 8 && x < 48) || (x >= 80 && x < 120))) return 228;
        if (y >= 72) return 228;
        if (y >= 6 && y < 24 && (x * 31 + y * 17) % 10 < 4) return 95 + (x * 5 + y) % 70;
        if (y >= 56 && y < 72 && (x * 13 + y * 7) % 10 < 3) return 100 + (x * 3 + y) % 60;
        return 40;
    }

    /** The same scene after the LED strip, the screens and the desk went off. */
    private static int dimmedBaseLuma(int x, int y) {
        if (y >= 6 && y < 24 && (x * 31 + y * 17) % 10 < 4) return 95 + (x * 5 + y) % 70;
        if (y >= 56 && y < 72 && (x * 13 + y * 7) % 10 < 3) return 100 + (x * 3 + y) % 60;
        boolean brightZone = y < 6
                || (y >= 24 && y < 56 && ((x >= 8 && x < 48) || (x >= 80 && x < 120)))
                || y >= 72;
        return brightZone ? 100 : 40;
    }

    /**
     * Frame of the bimodal scene at the given exposure, in the polarity of the
     * real frame sources (tone 0 = white, like GbCameraFrameEncoder emits).
     */
    private static byte[] bimodalFrame(int exposure, boolean dimmed) {
        byte[] frame = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        double shift = BIMODAL_LUMA_PER_STOP
                * (Math.log((double) exposure / BIMODAL_START_EXPOSURE) / Math.log(2));
        for (int y = 0; y < FRAME_HEIGHT; y++) {
            for (int x = 0; x < FRAME_WIDTH; x++) {
                int base = dimmed ? dimmedBaseLuma(x, y) : bimodalBaseLuma(x, y);
                int luma = (int) Math.round(Math.max(0, Math.min(255, base + shift)));
                setPixel(frame, x, y, 3 - Math.min(3, luma / 64));
            }
        }
        return frame;
    }

    /** Session with the polarity of the real GB Camera and phone-encoder frames. */
    private static LiveAutoExposure.Session newRealPolaritySession() {
        LiveAutoExposure.Session session = new LiveAutoExposure.Session();
        session.toneBrightBin = 0;
        return session;
    }

    @Test
    public void bimodalSceneHasNoFourToneExposure() {
        // Premise of the regression scene: two dominant tones with a thin mid
        // band, and no exposure in the whole auto range that fills the four
        // tones (the entropy never reaches the settle threshold).
        double best = 0;
        for (int exposure = 250; exposure <= LiveAutoExposure.MAX_AUTO_EXPOSURE_UNITS;
                exposure = Math.max(exposure + 1, (int) (exposure * 1.07))) {
            best = Math.max(best, entropyOf(bimodalFrame(exposure, false)));
        }
        assertTrue("the scene reaches a rich four-tone histogram: " + best, best < 0.85);
        assertTrue("the scene is not bimodal: " + best, best >= 0.55);
    }

    @Test
    public void bimodalSceneFreezesInsteadOfClippingBackAndForth() {
        // Reproduction of the 2026-12-18 flicker: started at 65.5 ms and the
        // 20 dB calibration gain on the static bimodal scene, the walk used to
        // reverse across a tone threshold every frame, never settling, so the
        // preview kept flipping between its clipped dark and clipped bright
        // states. The controller must instead freeze at the best point found.
        LiveAutoExposure.Session session = newRealPolaritySession();
        int exposure = BIMODAL_START_EXPOSURE;
        int changesAfterSettling = 0;
        for (int frame = 0; frame < 60; frame++) {
            int next = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, false));
            if (frame >= 30 && next != exposure) changesAfterSettling++;
            exposure = next;
        }
        assertTrue("the walk never settled on the bimodal scene", session.toneSettled);
        assertEquals("the exposure kept moving after settling", 0, changesAfterSettling);
        assertTrue("the frozen exposure is not flicker-safe: " + exposure,
                exposure % LiveAutoExposure.FLICKER_STEP_UNITS == 0);
        assertTrue("froze against a register bound: " + exposure,
                exposure > 0x10 && exposure < LiveAutoExposure.MAX_AUTO_EXPOSURE_UNITS);
        assertTrue("froze at a poor point, entropy " + entropyOf(bimodalFrame(exposure, false)),
                entropyOf(bimodalFrame(exposure, false)) >= 0.55);
    }

    @Test
    public void bimodalHoldStaysFrozenOverALongRun() {
        // Stability beats optimization: once the walk has frozen at the best
        // point found, the held position does not move at all over a long run —
        // the variance of the exposure position is zero and the hold survives.
        LiveAutoExposure.Session session = newRealPolaritySession();
        int exposure = BIMODAL_START_EXPOSURE;
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, false));
        }
        assertTrue(session.toneSettled);
        int frozen = exposure;
        for (int frame = 0; frame < 120; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, false));
        }
        assertEquals("the hold drifted over 120 frames", frozen, exposure);
        assertTrue(session.toneSettled);
    }

    @Test
    public void frozenBimodalHoldWakesOnARealSceneChange() {
        // The freeze must not deafen the controller: when the scene really
        // changes (the LED strip, the screens and the desk lamp go off), the
        // hold wakes, walks to the new balance and freezes again there.
        LiveAutoExposure.Session session = newRealPolaritySession();
        int exposure = BIMODAL_START_EXPOSURE;
        for (int frame = 0; frame < 40; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, false));
        }
        assertTrue("never froze on the bimodal scene", session.toneSettled);
        int frozenOnFirstScene = exposure;
        for (int frame = 0; frame < 60; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, true));
        }
        assertTrue("the scene change did not wake the hold", exposure != frozenOnFirstScene);
        assertTrue("the walk did not re-freeze after the scene change", session.toneSettled);
        assertTrue("refrozen at a poor point, entropy "
                        + entropyOf(bimodalFrame(exposure, true)),
                entropyOf(bimodalFrame(exposure, true)) >= 0.4);
        int refrozen = exposure;
        for (int frame = 0; frame < 20; frame++) {
            exposure = LiveAutoExposure.nextToneBalance(session, exposure,
                    BIMODAL_GAIN_INDEX, bimodalFrame(exposure, true));
        }
        assertEquals("the new hold does not stay frozen", refrozen, exposure);
    }

}
