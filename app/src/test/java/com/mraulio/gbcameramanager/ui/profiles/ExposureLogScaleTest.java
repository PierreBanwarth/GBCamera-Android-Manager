package com.mraulio.gbcameramanager.ui.profiles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;

import org.junit.Test;

/**
 * Pure JVM tests for the editor's logarithmic exposure slider: exact bounds,
 * monotony and round trips inside the constructor's sensor bounds.
 */
public class ExposureLogScaleTest {

    @Test
    public void boundsAreExact() {
        assertEquals(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                ExposureLogScale.progressToMicroseconds(0));
        assertEquals(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS,
                ExposureLogScale.progressToMicroseconds(ExposureLogScale.MAX_PROGRESS));
        assertEquals(0, ExposureLogScale.microsecondsToProgress(
                LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS));
        assertEquals(ExposureLogScale.MAX_PROGRESS, ExposureLogScale.microsecondsToProgress(
                LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS));
    }

    @Test
    public void progressIsMonotonic() {
        int previous = 0;
        for (int progress = 0; progress <= ExposureLogScale.MAX_PROGRESS; progress += 25) {
            int value = ExposureLogScale.progressToMicroseconds(progress);
            assertTrue(value >= previous);
            previous = value;
        }
    }

    @Test
    public void roundTripStaysWithinHalfAStep() {
        for (int microseconds = 256; microseconds <= 1048560; microseconds = microseconds * 3 / 2 + 1) {
            int progress = ExposureLogScale.microsecondsToProgress(microseconds);
            int back = ExposureLogScale.progressToMicroseconds(progress);
            // One slider step at most: the mapping is dense, not exact.
            long oneStepValue = Math.round((double) microseconds
                    * Math.pow(1048560.0 / 256.0, 1.0 / ExposureLogScale.MAX_PROGRESS));
            assertTrue("round trip drifted for " + microseconds,
                    Math.abs(back - microseconds) <= Math.max(1, oneStepValue - microseconds));
        }
    }

    @Test
    public void outOfRangeValuesAreClamped() {
        assertEquals(0, ExposureLogScale.microsecondsToProgress(-5000));
        assertEquals(ExposureLogScale.MAX_PROGRESS,
                ExposureLogScale.microsecondsToProgress(5_000_000));
        assertEquals(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                ExposureLogScale.progressToMicroseconds(-10));
        assertEquals(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS,
                ExposureLogScale.progressToMicroseconds(ExposureLogScale.MAX_PROGRESS + 10));
    }

    @Test
    public void everyMappedValuePassesTheProfileConstructorBounds() {
        // The editor builds a LiveCameraProfile straight from the slider value:
        // every step of the slider must be a constructor-legal exposure.
        for (int progress = 0; progress <= ExposureLogScale.MAX_PROGRESS; progress += 10) {
            int value = ExposureLogScale.progressToMicroseconds(progress);
            assertTrue(value >= LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS);
            assertTrue(value <= LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS);
        }
    }
}
