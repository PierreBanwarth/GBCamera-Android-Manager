package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.WindowManager;

/**
 * Turns the accelerometer into a 0/90/180/270 viewfinder rotation for the
 * live camera: the preview content rotates so it stays upright while the
 * user turns the phone. When the system rotates the activity (auto-rotate)
 * the display rotation is added, so the content only turns by the
 * difference between the physical tilt and what the UI already followed;
 * with the system rotation lock on, the whole tilt is applied.
 */
final class LiveCameraOrientationController implements SensorEventListener {
    interface Listener {
        /** Called on the main thread with the new content rotation in degrees. */
        void onPreviewRotationChanged(int degrees);
    }

    /** Switching quadrant requires coming within this of the new quadrant centre. */
    static final float SWITCH_TOLERANCE_DEGREES = 35f;
    private static final float MIN_GRAVITY = 4f;
    /** Above this z share of gravity the phone lies flat; hold the last quadrant. */
    private static final float MAX_FLAT_Z_RATIO = 0.85f;
    private static final float SMOOTHING = 0.15f;

    private final SensorManager sensorManager;
    private final Display display;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float[] smoothed = new float[3];
    private boolean hasSample;
    private Sensor sensor;
    private Listener listener;
    private int deviceQuadrant = -1;
    private int rotationDegrees;

    LiveCameraOrientationController(Context context) {
        sensorManager = (SensorManager) context.getApplicationContext()
                .getSystemService(Context.SENSOR_SERVICE);
        display = context.getApplicationContext().getSystemService(WindowManager.class) == null
                ? null : context.getApplicationContext().getSystemService(WindowManager.class).getDefaultDisplay();
    }

    void start(Listener listener) {
        stop();
        this.listener = listener;
        if (sensorManager == null) return;
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor == null) return;
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler);
    }

    void stop() {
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
        deviceQuadrant = quadrant;
        // Display.getRotation() follows the device in the OPPOSITE direction:
        // ROTATION_90 corresponds to a phone turned 90 degrees clockwise
        // (top edge to the right), while the quadrant counts counterclockwise.
        // The system rotates window content counterclockwise by the display
        // rotation, so the extra clockwise content rotation needed is the
        // physical tilt PLUS the display rotation.
        int displayDegrees = display != null ? display.getRotation() * 90 : 0;
        rotationDegrees = ((quadrant * 90 + displayDegrees) % 360 + 360) % 360;
        Listener current = listener;
        if (current != null) current.onPreviewRotationChanged(rotationDegrees);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /**
     * Quantizes the accelerometer direction into the device quadrant (0/90/180/270,
     * counterclockwise from natural portrait) with hysteresis around the
     * 45-degree boundaries: a new quadrant is adopted only within
     * {@link #SWITCH_TOLERANCE_DEGREES} of its centre. Returns the previous
     * quadrant while the phone lies flat, falls or shakes.
     *
     * <p>The accelerometer reports the proper acceleration, which points from
     * the ground toward the sky: a portrait phone reads (0, +9.81, 0), a phone
     * with its top edge to the left reads (+9.81, 0, 0). The device rotation
     * counterclockwise from portrait is therefore atan2(x, y).</p>
     */
    static int deviceQuadrant(float gx, float gy, float gz, int previousQuadrant) {
        float magnitude = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (magnitude < MIN_GRAVITY) return previousQuadrant;
        if (Math.abs(gz) > MAX_FLAT_Z_RATIO * magnitude) return previousQuadrant;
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
