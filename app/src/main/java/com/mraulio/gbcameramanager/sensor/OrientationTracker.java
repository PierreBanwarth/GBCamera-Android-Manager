package com.mraulio.gbcameramanager.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

import java.util.Arrays;

public final class OrientationTracker implements SensorEventListener {
    private static final float SMOOTHING_TIME_SECONDS = 0.12f;
    private static final float STABLE_RATE_DEGREES_PER_SECOND = 5f;
    private static final long STABLE_DURATION_NANOS = 500_000_000L;
    private static final int GYRO_SAMPLE_COUNT = 32;
    private static final int CALIBRATION_SAMPLE_COUNT = 32;

    public enum Source {
        ROTATION_VECTOR,
        GAME_ROTATION_VECTOR,
        GYROSCOPE,
        UNAVAILABLE
    }

    public interface Listener {
        void onSourceChanged(Source source);

        void onReading(Reading reading);
    }

    public static final class Reading {
        public final float yawDegrees;
        public final float pitchDegrees;
        public final float rollDegrees;
        public final int accuracy;
        public final boolean calibrated;
        public final boolean stable;
        public final boolean calibrating;
        public final long timestampNanos;

        Reading(float yawDegrees, float pitchDegrees, float rollDegrees, int accuracy,
            boolean calibrated, boolean stable, boolean calibrating, long timestampNanos) {
            this.yawDegrees = yawDegrees;
            this.pitchDegrees = pitchDegrees;
            this.rollDegrees = rollDegrees;
            this.accuracy = accuracy;
            this.calibrated = calibrated;
            this.stable = stable;
            this.calibrating = calibrating;
            this.timestampNanos = timestampNanos;
        }
    }

    private final float[] rotationMatrix = new float[9];
    private final float[] relativeMatrix = new float[9];
    private final float[] orientationRadians = new float[3];
    private final float[] smoothedAngles = new float[3];
    private final float[] gyroBias = new float[3];
    private final float[][] gyroSamples = new float[GYRO_SAMPLE_COUNT][3];
    private final double[] calibrationQuaternionSum = new double[4];
    private final double[] calibrationQuaternionBase = new double[4];

    private SensorManager sensorManager;
    private Sensor sensor;
    private HandlerThread sensorThread;
    private Handler sensorHandler;
    private Listener listener;
    private Reading currentReading;
    private Source source = Source.UNAVAILABLE;
    private float[] latestRotationMatrix;
    private float[] referenceRotationMatrix;
    private float[] previousRotationMatrix;
    private int gyroSampleCount;
    private int gyroSampleIndex;
    private int calibrationSampleCount;
    private int accuracy = SensorManager.SENSOR_STATUS_UNRELIABLE;
    private long lastTimestampNanos;
    private long stableSinceNanos;
    private float gyroYaw;
    private float gyroPitch;
    private float gyroRoll;
    private float smoothedYaw;
    private float smoothedPitch;
    private float smoothedRoll;
    private boolean calibrated;
    private boolean calibrationInProgress;
    private boolean stable;

    public void start(Context context, Listener listener) {
        stop();
        this.listener = listener;
        sensorManager = (SensorManager) context.getApplicationContext()
                .getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) {
            notifySourceChanged(Source.UNAVAILABLE);
            return;
        }

        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        source = Source.ROTATION_VECTOR;
        if (sensor == null) {
            sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            source = Source.GAME_ROTATION_VECTOR;
        }
        if (sensor == null) {
            sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            source = Source.GYROSCOPE;
        }
        if (sensor == null) {
            source = Source.UNAVAILABLE;
            notifySourceChanged(source);
            return;
        }

        resetTrackingState();
        sensorThread = new HandlerThread("orientation-sensor");
        sensorThread.start();
        sensorHandler = new Handler(sensorThread.getLooper());
        if (!sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, sensorHandler)) {
            sensorManager = null;
            sensor = null;
            source = Source.UNAVAILABLE;
            stopSensorThread();
            notifySourceChanged(source);
            return;
        }
        notifySourceChanged(source);
    }

    public synchronized boolean calibrate() {
        if (!stable) return false;
        if (source == Source.GYROSCOPE) {
            if (gyroSampleCount == 0) return false;
            applyGyroscopeCalibration();
        } else {
            if (latestRotationMatrix == null) return false;
            referenceRotationMatrix = latestRotationMatrix.clone();
        }
        calibrated = true;
        calibrationInProgress = false;
        smoothedYaw = 0f;
        smoothedPitch = 0f;
        smoothedRoll = 0f;
        stableSinceNanos = 0L;
        stable = false;
        return true;
    }

    public synchronized boolean beginCalibration() {
        if (source == Source.UNAVAILABLE) return false;
        calibrated = false;
        calibrationInProgress = true;
        calibrationSampleCount = 0;
        Arrays.fill(calibrationQuaternionSum, 0d);
        Arrays.fill(calibrationQuaternionBase, 0d);
        gyroSampleCount = 0;
        gyroSampleIndex = 0;
        Arrays.fill(gyroBias, 0f);
        referenceRotationMatrix = null;
        stableSinceNanos = 0L;
        stable = false;
        smoothedYaw = 0f;
        smoothedPitch = 0f;
        smoothedRoll = 0f;
        return true;
    }

    public synchronized Reading getCurrentReading() {
        return currentReading;
    }

    public void stop() {
        SensorManager currentManager = sensorManager;
        if (currentManager != null) currentManager.unregisterListener(this);
        sensorManager = null;
        sensor = null;
        listener = null;
        stopSensorThread();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor != sensor) return;
        Reading reading;
        synchronized (this) {
            accuracy = event.accuracy;
            if (source == Source.GYROSCOPE) {
                reading = processGyroscope(event);
            } else {
                reading = processRotationVector(event);
            }
            currentReading = reading;
        }
        Listener currentListener = listener;
        if (currentListener != null) currentListener.onReading(reading);
    }

    @Override
    public void onAccuracyChanged(Sensor changedSensor, int sensorAccuracy) {
        if (changedSensor != sensor) return;
        synchronized (this) {
            accuracy = sensorAccuracy;
            if (currentReading != null) {
                currentReading = new Reading(currentReading.yawDegrees, currentReading.pitchDegrees,
                        currentReading.rollDegrees, accuracy, currentReading.calibrated,
                    currentReading.stable, currentReading.calibrating, currentReading.timestampNanos);
            }
        }
    }

    private Reading processRotationVector(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
        latestRotationMatrix = rotationMatrix.clone();
        if (calibrationInProgress) {
            accumulateCalibrationQuaternion(event.values);
            if (calibrationSampleCount >= CALIBRATION_SAMPLE_COUNT) finishRotationVectorCalibration();
        }
        float rate = rotationRateDegreesPerSecond(latestRotationMatrix, event.timestamp);
        updateStability(rate, event.timestamp);
        float yaw = 0f;
        float pitch = 0f;
        float roll = 0f;
        if (calibrated && referenceRotationMatrix != null) {
            multiplyTransposeLeft(referenceRotationMatrix, latestRotationMatrix, relativeMatrix);
            SensorManager.getOrientation(relativeMatrix, orientationRadians);
            float[] target = {
                    wrapDegrees((float) Math.toDegrees(orientationRadians[0])),
                    wrapDegrees((float) Math.toDegrees(orientationRadians[1])),
                    wrapDegrees((float) Math.toDegrees(orientationRadians[2]))
            };
            float elapsedSeconds = lastTimestampNanos == 0L ? 0f
                    : Math.max(0f, (event.timestamp - lastTimestampNanos) / 1_000_000_000f);
            float alpha = elapsedSeconds <= 0f ? 1f
                    : 1f - (float) Math.exp(-elapsedSeconds / SMOOTHING_TIME_SECONDS);
            smoothedYaw = smoothAngle(smoothedYaw, target[0], alpha);
            smoothedPitch = smoothAngle(smoothedPitch, target[1], alpha);
            smoothedRoll = smoothAngle(smoothedRoll, target[2], alpha);
            yaw = smoothedYaw;
            pitch = smoothedPitch;
            roll = smoothedRoll;
        }
        previousRotationMatrix = latestRotationMatrix.clone();
        lastTimestampNanos = event.timestamp;
        return new Reading(yaw, pitch, roll, accuracy, calibrated, stable,
            calibrationInProgress, event.timestamp);
    }

    private Reading processGyroscope(SensorEvent event) {
        if (!calibrated) {
            gyroSamples[gyroSampleIndex] = event.values.clone();
            gyroSampleIndex = (gyroSampleIndex + 1) % GYRO_SAMPLE_COUNT;
            gyroSampleCount = Math.min(gyroSampleCount + 1, GYRO_SAMPLE_COUNT);
            float rawRate = (float) Math.toDegrees(vectorMagnitude(event.values));
            updateStability(rawRate, event.timestamp);
            if (calibrationInProgress && gyroSampleCount >= CALIBRATION_SAMPLE_COUNT) {
                applyGyroscopeCalibration();
                calibrated = true;
                calibrationInProgress = false;
            }
            lastTimestampNanos = event.timestamp;
            return new Reading(0f, 0f, 0f, accuracy, calibrated, stable,
                    calibrationInProgress, event.timestamp);
        }

        float elapsedSeconds = lastTimestampNanos == 0L ? 0f
                : Math.max(0f, (event.timestamp - lastTimestampNanos) / 1_000_000_000f);
        float xRate = event.values[0] - gyroBias[0];
        float yRate = event.values[1] - gyroBias[1];
        float zRate = event.values[2] - gyroBias[2];
        float rate = (float) Math.toDegrees(Math.sqrt(xRate * xRate + yRate * yRate + zRate * zRate));
        gyroRoll = wrapDegrees(gyroRoll + (float) Math.toDegrees(xRate * elapsedSeconds));
        gyroPitch = wrapDegrees(gyroPitch + (float) Math.toDegrees(yRate * elapsedSeconds));
        gyroYaw = wrapDegrees(gyroYaw + (float) Math.toDegrees(zRate * elapsedSeconds));
        updateStability(rate, event.timestamp);
        lastTimestampNanos = event.timestamp;
        return new Reading(gyroYaw, gyroPitch, gyroRoll, accuracy, true, stable,
                false, event.timestamp);
    }

    private void accumulateCalibrationQuaternion(float[] rotationVector) {
        if (rotationVector.length < 3) return;
        double x = rotationVector[0];
        double y = rotationVector[1];
        double z = rotationVector[2];
        double w = rotationVector.length >= 4
                ? rotationVector[3] : Math.sqrt(Math.max(0d, 1d - x * x - y * y - z * z));
        double magnitude = Math.sqrt(x * x + y * y + z * z + w * w);
        if (magnitude == 0d) return;
        double[] quaternion = {x / magnitude, y / magnitude, z / magnitude, w / magnitude};
        if (calibrationSampleCount == 0) {
            System.arraycopy(quaternion, 0, calibrationQuaternionBase, 0, quaternion.length);
        } else {
            double dot = 0d;
            for (int index = 0; index < quaternion.length; index++) {
                dot += quaternion[index] * calibrationQuaternionBase[index];
            }
            if (dot < 0d) {
                for (int index = 0; index < quaternion.length; index++) quaternion[index] = -quaternion[index];
            }
        }
        for (int index = 0; index < quaternion.length; index++) {
            calibrationQuaternionSum[index] += quaternion[index];
        }
        calibrationSampleCount++;
    }

    private void finishRotationVectorCalibration() {
        double magnitude = 0d;
        for (double component : calibrationQuaternionSum) magnitude += component * component;
        magnitude = Math.sqrt(magnitude);
        if (magnitude == 0d) {
            calibrationSampleCount = 0;
            Arrays.fill(calibrationQuaternionSum, 0d);
            return;
        }
        float[] meanQuaternion = new float[4];
        for (int index = 0; index < meanQuaternion.length; index++) {
            meanQuaternion[index] = (float) (calibrationQuaternionSum[index] / magnitude);
        }
        float[] reference = new float[9];
        SensorManager.getRotationMatrixFromVector(reference, meanQuaternion);
        referenceRotationMatrix = reference;
        calibrated = true;
        calibrationInProgress = false;
        smoothedYaw = 0f;
        smoothedPitch = 0f;
        smoothedRoll = 0f;
    }

    private void applyGyroscopeCalibration() {
        Arrays.fill(gyroBias, 0f);
        for (int index = 0; index < gyroSampleCount; index++) {
            for (int axis = 0; axis < 3; axis++) gyroBias[axis] += gyroSamples[index][axis];
        }
        for (int axis = 0; axis < 3; axis++) gyroBias[axis] /= gyroSampleCount;
        gyroYaw = 0f;
        gyroPitch = 0f;
        gyroRoll = 0f;
    }

    private float rotationRateDegreesPerSecond(float[] currentMatrix, long timestampNanos) {
        if (previousRotationMatrix == null || lastTimestampNanos == 0L) return 0f;
        multiplyTransposeLeft(previousRotationMatrix, currentMatrix, relativeMatrix);
        float trace = relativeMatrix[0] + relativeMatrix[4] + relativeMatrix[8];
        float cosine = Math.max(-1f, Math.min(1f, (trace - 1f) / 2f));
        float angle = (float) Math.toDegrees(Math.acos(cosine));
        float elapsed = (timestampNanos - lastTimestampNanos) / 1_000_000_000f;
        return elapsed <= 0f ? 0f : angle / elapsed;
    }

    private void updateStability(float rateDegreesPerSecond, long timestampNanos) {
        if (rateDegreesPerSecond <= STABLE_RATE_DEGREES_PER_SECOND) {
            if (stableSinceNanos == 0L) stableSinceNanos = timestampNanos;
            stable = timestampNanos - stableSinceNanos >= STABLE_DURATION_NANOS;
        } else {
            stableSinceNanos = 0L;
            stable = false;
        }
    }

    private void resetTrackingState() {
        latestRotationMatrix = null;
        referenceRotationMatrix = null;
        previousRotationMatrix = null;
        currentReading = null;
        gyroSampleCount = 0;
        gyroSampleIndex = 0;
        calibrationSampleCount = 0;
        Arrays.fill(calibrationQuaternionSum, 0d);
        Arrays.fill(calibrationQuaternionBase, 0d);
        Arrays.fill(gyroBias, 0f);
        lastTimestampNanos = 0L;
        stableSinceNanos = 0L;
        gyroYaw = 0f;
        gyroPitch = 0f;
        gyroRoll = 0f;
        calibrated = false;
        calibrationInProgress = false;
        stable = false;
        accuracy = SensorManager.SENSOR_STATUS_UNRELIABLE;
    }

    private void notifySourceChanged(Source updatedSource) {
        Listener currentListener = listener;
        if (currentListener != null) currentListener.onSourceChanged(updatedSource);
    }

    private void stopSensorThread() {
        HandlerThread currentThread = sensorThread;
        sensorThread = null;
        sensorHandler = null;
        if (currentThread != null) currentThread.quitSafely();
    }

    private static void multiplyTransposeLeft(float[] left, float[] right, float[] output) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                output[row * 3 + column] = left[row] * right[column]
                        + left[3 + row] * right[3 + column]
                        + left[6 + row] * right[6 + column];
            }
        }
    }

    private static float smoothAngle(float current, float target, float alpha) {
        return wrapDegrees(current + wrapDegrees(target - current) * alpha);
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped > 180f) return wrapped - 360f;
        if (wrapped < -180f) return wrapped + 360f;
        return wrapped;
    }

    private static double vectorMagnitude(float[] vector) {
        return Math.sqrt(vector[0] * vector[0] + vector[1] * vector[1] + vector[2] * vector[2]);
    }
}