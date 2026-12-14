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
}
