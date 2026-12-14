package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.WindowManager;

/**
 * Turns the accelerometer into a 0/90/180/270 viewfinder rotation for the
 * live camera: the preview content rotates so it stays upright while the
 * user turns the phone. Both the device quadrant and Display.getRotation()
 * count counterclockwise from the natural orientation, so the extra content
 * rotation is the physical tilt minus what the UI already followed; with the
 * system rotation lock on the display rotation is 0 and the whole tilt is
 * applied. The rotation is recomputed when the display rotation changes too,
 * since the system follows the device tilt with a delay.
 */
final class LiveCameraOrientationController implements SensorEventListener {
    interface Listener {
        /** Called on the main thread with the new content rotation in degrees. */
        void onPreviewRotationChanged(int degrees);
    }

    /** Switching quadrant requires coming within this of the new quadrant centre. */
    static final float SWITCH_TOLERANCE_DEGREES = 35f;
    private static final float MIN_GRAVITY = 4f;
    /**
     * Below this in-plane share of gravity the phone lies flat and the
     * direction carries no usable signal; hold the last quadrant. Above it,
     * the residual direction decides even for a phone resting on a desk,
     * where the previous behaviour froze the viewfinder in portrait.
     */
    static final float MIN_IN_PLANE_GRAVITY = 0.3f;
    private static final float SMOOTHING = 0.15f;

    private final SensorManager sensorManager;
    private final Display display;
    private final DisplayManager displayManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }

        @Override
        public void onDisplayChanged(int displayId) {
            updateRotation();
        }
    };
    private final float[] smoothed = new float[3];
    private boolean hasSample;
    private Sensor sensor;
    private Listener listener;
    private int deviceQuadrant = -1;
    private int rotationDegrees;

    LiveCameraOrientationController(Context context) {
        Context appContext = context.getApplicationContext();
        sensorManager = (SensorManager) appContext.getSystemService(Context.SENSOR_SERVICE);
        WindowManager windowManager = appContext.getSystemService(WindowManager.class);
        display = windowManager == null ? null : windowManager.getDefaultDisplay();
        displayManager = appContext.getSystemService(DisplayManager.class);
    }

    void start(Listener listener) {
        stop();
        this.listener = listener;
        if (displayManager != null) displayManager.registerDisplayListener(displayListener, handler);
        if (sensorManager == null) return;
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor == null) return;
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler);
    }

    void stop() {
        if (displayManager != null) displayManager.unregisterDisplayListener(displayListener);
        if (sensorManager != null && sensor != null) sensorManager.unregisterListener(this, sensor);
        sensor = null;
        listener = null;
        hasSample = false;
        deviceQuadrant = -1;
        rotationDegrees = 0;
    }

    int getRotationDegrees() {
        return rotationDegrees;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.values.length < 3) return;
        if (!hasSample) {
            smoothed[0] = event.values[0];
            smoothed[1] = event.values[1];
            smoothed[2] = event.values[2];
            hasSample = true;
        } else {
            for (int axis = 0; axis < 3; axis++) {
                smoothed[axis] += SMOOTHING * (event.values[axis] - smoothed[axis]);
            }
        }
        int quadrant = deviceQuadrant(smoothed[0], smoothed[1], smoothed[2], deviceQuadrant);
        if (quadrant == deviceQuadrant) return;
        android.util.Log.d("LiveOrientation", "quadrant " + deviceQuadrant + " -> " + quadrant
                + " g=(" + smoothed[0] + "," + smoothed[1] + "," + smoothed[2] + ")");
        deviceQuadrant = quadrant;
        updateRotation();
    }

    /**
     * Recomputes the content rotation from the last known device quadrant and
     * the current display rotation. Called on quadrant changes and whenever
     * the display rotation changes (the system follows the tilt with a delay,
     * and with the rotation lock on it never follows at all).
     */
    private void updateRotation() {
        if (deviceQuadrant < 0) return;
        int displayRotation = display != null ? display.getRotation() : 0;
        int degrees = previewRotation(deviceQuadrant, displayRotation);
        android.util.Log.d("LiveOrientation", "updateRotation quadrant=" + deviceQuadrant
                + " display=" + displayRotation + " degrees=" + degrees
                + " (was " + rotationDegrees + ")");
        if (degrees == rotationDegrees) return;
        rotationDegrees = degrees;
        Listener current = listener;
        if (current != null) current.onPreviewRotationChanged(degrees);
    }

    /**
     * Combines the device quadrant (counterclockwise tilt from natural
     * portrait) with the display rotation (also counterclockwise, see
     * Display.getRotation()): the viewfinder content must turn by the whole
     * physical tilt minus what the rotated UI already followed.
     */
    static int previewRotation(int quadrant, int displayRotation) {
        int displayDegrees = displayRotation * 90;
        return (((quadrant * 90 - displayDegrees) % 360) + 360) % 360;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /**
     * Quantizes the accelerometer direction into the device quadrant (0/90/180/270,
     * counterclockwise from natural portrait) with hysteresis around the
     * 45-degree boundaries: a new quadrant is adopted only within
     * {@link #SWITCH_TOLERANCE_DEGREES} of its centre. Returns the previous
     * quadrant while the phone lies flat (the in-plane gravity share carries
     * no direction) or falls or shakes.
     *
     * <p>The accelerometer reports the proper acceleration, which points from
     * the ground toward the sky: a portrait phone reads (0, +9.81, 0), a phone
     * with its top edge to the left reads (+9.81, 0, 0). The device rotation
     * counterclockwise from portrait is therefore atan2(x, y). The in-plane
     * share, not the z share, decides flatness: a phone resting flat on a
     * desk still reports a small but stable in-plane direction from the
     * surface tilt, which is exactly the grip the user chose.</p>
     */
    static int deviceQuadrant(float gx, float gy, float gz, int previousQuadrant) {
        float magnitude = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (magnitude < MIN_GRAVITY) return previousQuadrant;
        float inPlane = (float) Math.sqrt(gx * gx + gy * gy);
        if (inPlane < MIN_IN_PLANE_GRAVITY) return previousQuadrant;
        float degrees = (float) Math.toDegrees(Math.atan2(gx, gy));
        float normalized = ((degrees % 360f) + 360f) % 360f;
        int candidate = Math.round(normalized / 90f) % 4;
        if (previousQuadrant >= 0 && previousQuadrant != candidate) {
            float offset = Math.abs(wrap180(normalized - candidate * 90f));
            if (offset > SWITCH_TOLERANCE_DEGREES) return previousQuadrant;
        }
        return candidate;
    }

    private static float wrap180(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped > 180f) return wrapped - 360f;
        if (wrapped < -180f) return wrapped + 360f;
        return wrapped;
    }
}
