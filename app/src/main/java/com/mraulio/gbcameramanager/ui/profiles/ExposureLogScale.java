package com.mraulio.gbcameramanager.ui.profiles;

import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;

/**
 * Pure logarithmic mapping between the profile editor's exposure slider
 * (linear progress) and exposure microseconds: the sensor range spans three
 * orders of magnitude (256 µs .. 1.048 s), so a linear slider would waste
 * almost all of its travel on the long exposures. Pure JVM code, unit-tested.
 */
public final class ExposureLogScale {
    private ExposureLogScale() {}

    /** Slider resolution: 1000 steps feels continuous on every density. */
    public static final int MAX_PROGRESS = 1000;

    /** Exposure (µs) for a slider progress in [0, MAX_PROGRESS]. */
    public static int progressToMicroseconds(int progress) {
        int clamped = Math.max(0, Math.min(MAX_PROGRESS, progress));
        double min = LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS;
        double max = LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS;
        double scale = (double) clamped / MAX_PROGRESS;
        double value = min * Math.pow(max / min, scale);
        return Math.max(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                Math.min(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, (int) Math.round(value)));
    }

    /** Slider progress for an exposure (µs), clamped to the sensor bounds. */
    public static int microsecondsToProgress(int microseconds) {
        double clamped = Math.max(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                Math.min(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, microseconds));
        double min = LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS;
        double max = LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS;
        double ratio = Math.log(clamped / min) / Math.log(max / min);
        return Math.max(0, Math.min(MAX_PROGRESS, (int) Math.round(ratio * MAX_PROGRESS)));
    }
}
