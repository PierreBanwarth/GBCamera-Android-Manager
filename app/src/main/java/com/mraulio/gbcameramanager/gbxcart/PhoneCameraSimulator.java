package com.mraulio.gbcameramanager.gbxcart;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.util.Log;
import android.util.Size;

import androidx.annotation.NonNull;

import com.mraulio.gbcameramanager.diagnostics.DiagnosticSession;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Feeds the simulated GBxCart reader with frames captured by the phone's own
 * camera, so the live camera works without any reader hardware. Frames are
 * captured with Camera2 (YUV_420_888, back camera, no preview surface needed),
 * reduced to the 128x112 Game Boy Camera sensor grid and encoded to the raw
 * sensor format by {@link GbCameraFrameEncoder}, applying the exposure/gain
 * and dither registers the app staged in the simulated cartridge SRAM.
 */
public final class PhoneCameraSimulator implements SimulatedReader.CameraFrameSource {

    private static final String TAG = "PhoneCameraSimulator";
    private static final int TARGET_WIDTH = GbCameraFrameEncoder.WIDTH;
    private static final int TARGET_HEIGHT = GbCameraFrameEncoder.HEIGHT;
    /** Minimum interval between produced frames (~30 fps ceiling; the camera
     * sensor rate and the capture loop usually limit below this). */
    private static final long MIN_FRAME_INTERVAL_MS = 33;
    private static final long NEW_FRAME_WAIT_MS = 250;
    /**
     * Exposure ceiling for the phone sensor while emulating the Game Boy Camera.
     * The Game Boy-equivalent exposure is {@code phoneExposureUs * SENSOR_SENSITIVITY_RATIO};
     * the ceiling only bounds the phone integration (250 ms, above the Game Boy
     * auto exposure cadence cap of 200 ms). Long Game Boy exposures are therefore
     * integrated optically, accepting the lower frame rate a real Game Boy Camera
     * also has in the dark, instead of being faked with digital gain: gain cannot
     * create photons, and beyond the optical range it just saturates the frame to
     * white.
     */
    private static final int MAX_PHONE_EXPOSURE_US = 250_000;
    private static final int MIN_PHONE_EXPOSURE_US = 50;
    private static final int MANUAL_SENSITIVITY = 200;
    /**
     * Sensitivity ratio assumed for the front camera: phone front modules have a
     * smaller sensor and a slower lens than the back camera, roughly one stop
     * less signal per integration time, so the back-camera ratio is halved.
     * Same calibration caveat as {@link GbCameraFrameEncoder#SENSOR_SENSITIVITY_RATIO}.
     */
    private static final float FRONT_CAMERA_SENSITIVITY_RATIO = 4f;
    /**
     * Per-device-model back-camera ratio overrides, keyed by {@code Build.MODEL}.
     * The collector's "Sensor ratio estimates" panel (admin photo page) shows
     * the measured ratio per model; models whose median drifts from the
     * default get an entry here and every capture follows it without a
     * settings migration. The front camera always gets half the back value,
     * mirroring the default convention. Empty until field data justifies it.
     */
    private static final java.util.Map<String, Float> MODEL_BACK_RATIO_OVERRIDES =
            java.util.Collections.emptyMap();
    /** Re-arm the manual request when the wanted exposure moved by more than this. */
    private static final int EXPOSURE_REAPPLY_TOLERANCE_US = 50;
    /**
     * A phone camera delivering no frame for this long is dead (HAL stall,
     * device error), not slow: even the darkest manual exposure produces a
     * frame every {@link #MAX_PHONE_EXPOSURE_US} and auto-exposure convergence
     * after a torch or lens change stays well under a second. Past this the
     * capture fails loudly instead of freezing the preview on the last frame.
     */
    private static final long STALL_NO_FRAME_MS = 3000L;

    private final Object lock = new Object();
    private final int lensFacing;
    private android.os.HandlerThread cameraThread;
    private android.os.Handler handler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader imageReader;
    private CameraCharacteristics characteristics;
    private volatile boolean started;
    private volatile boolean failed;
    private volatile boolean manualExposureFailed;
    private volatile int phoneExposureUs;
    private byte[] luma;
    /** The phone exposure in effect when {@link #luma} was captured; 0 = auto exposure. */
    private int lumaExposureUs;
    private long lumaGeneration;
    private long lastFrameProducedMs;
    private Context appContext;
    /** The sensor's fixed mounting rotation (SENSOR_ORIENTATION), set at start. */
    private volatile int sensorOrientation = 90;
    /**
     * Rotation baked into produced frames: the sensor's fixed mounting
     * rotation minus the current display rotation (standard camera math).
     * In landscape the frames go through untouched; the preview draws them
     * as they come.
     */
    private volatile int frameRotation;
    /** Flash torch wanted on the open session; the request builders include it. */
    private volatile boolean torchRequested;
    /** Torch confirmed by a successful request; reset when the session stops. */
    private volatile boolean torchActive;
    /** Zoom wanted on the phone camera (1.0 = none); every request includes it. */
    private volatile float zoomRatio = 1f;
    /** Wall clock of the last frame the ImageReader delivered; 0 until the session is configured. */
    private volatile long lastFrameDeliveredMs;

    public PhoneCameraSimulator() {
        this(android.hardware.camera2.CameraMetadata.LENS_FACING_BACK);
    }

    /** @param lensFacing a {@code CameraMetadata.LENS_FACING_*} value. */
    public PhoneCameraSimulator(int lensFacing) {
        this.lensFacing = lensFacing;
    }

    /** Starts the camera; must be called with the CAMERA permission granted. */
    @SuppressLint("MissingPermission")
    public void start(Context context) throws Exception {
        CameraManager manager = context.getSystemService(CameraManager.class);
        String cameraId = selectCamera(manager, lensFacing);
        if (cameraId == null) throw new IllegalStateException("No camera available");
        CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
        this.characteristics = characteristics;
        StreamConfigurationMap map = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size captureSize = selectCaptureSize(map);
        int sensorOrientation = characteristics.get(
                CameraCharacteristics.SENSOR_ORIENTATION) != null
                ? characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) : 90;
        this.sensorOrientation = ((sensorOrientation % 360) + 360) % 360;
        appContext = context.getApplicationContext();
        this.frameRotation = frameRotationFor(this.sensorOrientation, isFrontFacing(), 0);

        cameraThread = new android.os.HandlerThread("GbCameraSimulator");
        cameraThread.start();
        handler = new android.os.Handler(cameraThread.getLooper());

        imageReader = ImageReader.newInstance(captureSize.getWidth(), captureSize.getHeight(),
                ImageFormat.YUV_420_888, 2);
        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image != null) processImage(image, frameRotation);
            } catch (Exception error) {
                failed = true;
            } finally {
                if (image != null) image.close();
            }
        }, handler);

        android.os.Handler handlerRef = handler;
        manager.openCamera(cameraId, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(@NonNull CameraDevice device) {
                camera = device;
                try {
                    device.createCaptureSession(Collections.singletonList(imageReader.getSurface()),
                            new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(@NonNull CameraCaptureSession captureSession) {
                                    session = captureSession;
                                    try {
                                        CaptureRequest.Builder builder = device.createCaptureRequest(
                                                CameraDevice.TEMPLATE_PREVIEW);
                                        builder.addTarget(imageReader.getSurface());
                                        applyFrameRateRange(builder, characteristics);
                                        applyFlashMode(builder);
                                        applyZoom(builder);
                                        captureSession.setRepeatingRequest(builder.build(), null, handlerRef);
                                        started = true;
                                        lastFrameDeliveredMs = System.currentTimeMillis();
                                    } catch (Exception error) {
                                        failed = true;
                                    }
                                }

                                @Override
                                public void onConfigureFailed(@NonNull CameraCaptureSession captureSession) {
                                    failed = true;
                                }
                            }, handlerRef);
                } catch (Exception error) {
                    failed = true;
                }
            }

            @Override
            public void onDisconnected(@NonNull CameraDevice device) {
                failed = true;
                device.close();
            }

            @Override
            public void onError(@NonNull CameraDevice device, int error) {
                failed = true;
                device.close();
            }
        }, handler);
    }

    public void stop() {
        started = false;
        lastFrameDeliveredMs = 0L;
        manualExposureFailed = false;
        phoneExposureUs = 0;
        torchRequested = false;
        torchActive = false;
        appContext = null;
        synchronized (lock) {
            lumaExposureUs = 0;
            lock.notifyAll();
        }
        if (session != null) {
            try {
                session.close();
            } catch (Exception ignored) {
            }
            session = null;
        }
        if (camera != null) {
            try {
                camera.close();
            } catch (Exception ignored) {
            }
            camera = null;
        }
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {
            }
            imageReader = null;
        }
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
        }
        handler = null;
    }
    @Override
    public byte[] nextFrame(byte[] parameterRegisters, byte[] ditherRegisters) {
        byte[] current;
        int capturedExposureUs;
        long generationAtStart;
        synchronized (lock) {
            generationAtStart = lumaGeneration;
            long deadline = System.currentTimeMillis() + NEW_FRAME_WAIT_MS;
            while (started && !failed && generationAtStart == lumaGeneration) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) break;
                try {
                    lock.wait(remaining);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            current = luma;
            capturedExposureUs = lumaExposureUs;
        }
        // A dead camera must fail the session loudly: returning the stale
        // luma forever left the preview frozen on the last frame with no
        // error anywhere (telemetry showed whole afternoons of frozen
        // sessions with zero live_camera_failed events).
        if (failed) {
            throw new IllegalStateException("Phone camera failed; restart the live camera");
        }
        long nowMs = System.currentTimeMillis();
        if (started && nowMs - lastFrameDeliveredMs >= STALL_NO_FRAME_MS) {
            failed = true;
            String message = "Phone camera stalled: no frame for "
                    + (nowMs - lastFrameDeliveredMs) + " ms";
            DiagnosticSession.recordLog(TAG, message);
            Log.w(TAG, message);
            throw new IllegalStateException(message);
        }
        if (current == null) return null;
        long now = System.currentTimeMillis();
        long sinceLast = now - lastFrameProducedMs;
        if (sinceLast >= 0 && sinceLast < MIN_FRAME_INTERVAL_MS) {
            try {
                Thread.sleep(MIN_FRAME_INTERVAL_MS - sinceLast);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        lastFrameProducedMs = System.currentTimeMillis();
        float ratio = sensitivityRatio();
        // Drive the sensor towards the requested Game Boy exposure for the frames
        // captured from now on, but encode this frame with the exposure that was
        // in effect when its luma was captured: the new request only reaches the
        // sensor one or two frames later, and dividing by the not-yet-applied
        // exposure made every auto-exposure ramp step over- or under-compensate.
        applyPhoneExposure(parameterRegisters, ratio);
        return GbCameraFrameEncoder.encode(current, parameterRegisters, ditherRegisters,
                capturedExposureUs, ratio);
    }

    /** The sensor sensitivity ratio assumed for the selected lens facing,
     * honouring the per-model override when one exists. The front camera
     * additionally honours the user-tunable ratio from the live camera
     * settings sheet ("LiveCamera" preferences), which takes precedence over
     * the per-model and default front values. */
    private float sensitivityRatio() {
        boolean front = lensFacing == android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT;
        if (front) {
            float userOverride = frontSensitivityOverride();
            if (userOverride > 0f) return userOverride;
        }
        Float override = MODEL_BACK_RATIO_OVERRIDES.get(android.os.Build.MODEL);
        if (override != null) {
            return front ? override / 2f : override;
        }
        return front ? FRONT_CAMERA_SENSITIVITY_RATIO
                : GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO;
    }

    /**
     * Front-camera sensitivity ratio tuned by the user in the live camera
     * settings sheet; 0 = never tuned, fall back to the per-model or default
     * front value. Read live so a slider move applies to the next frame
     * without restarting the camera. Mirrors the "LiveCamera" preferences
     * file name used by UsbSerialFragment.
     */
    private float frontSensitivityOverride() {
        Context context = appContext;
        if (context == null) return 0f;
        return context.getSharedPreferences("LiveCamera", Context.MODE_PRIVATE)
                .getFloat("front_sensitivity_ratio", 0f);
    }

    /**
     * Drives the phone sensor to integrate the exposure the Game Boy registers ask
     * for (optical emulation) with the phone auto exposure switched off, so the
     * phone camera no longer fights the Game Boy auto exposure over the same scene
     * brightness. Returns the exposure actually applied, or 0 when manual sensor
     * control is unavailable and the auto request stays in place (the encoder then
     * falls back to the purely digital brightness mapping).
     */
    private int applyPhoneExposure(byte[] parameterRegisters, float ratio) {
        int requestedUs = GbCameraFrameEncoder.exposureRegisterMicroseconds(parameterRegisters);
        // The phone sensor is {@code ratio} times more responsive than the
        // M64282FP, so it integrates proportionally less time to produce the signal a
        // Game Boy Camera would produce at the requested exposure. The 250 ms clamp
        // only bounds the phone-side integration; the Game Boy exposure beyond it is
        // compensated digitally by the encoder's brightness factor (residual only).
        int targetUs = Math.max(MIN_PHONE_EXPOSURE_US,
                Math.min(MAX_PHONE_EXPOSURE_US, Math.round(requestedUs / ratio)));
        // Sensors report the integration range they actually accept (in ns);
        // requesting beyond it throws and would disable manual exposure for the
        // whole session, so the target is clamped to the device range first.
        android.util.Range<Long> exposureRange = characteristics != null
                ? characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) : null;
        if (exposureRange != null) {
            long minUs = exposureRange.getLower() / 1000L;
            long maxUs = exposureRange.getUpper() / 1000L;
            targetUs = (int) Math.max(minUs, Math.min(maxUs, targetUs));
        }
        targetUs = snapToMainsHalfPeriod(targetUs);
        if (manualExposureFailed || !started) return 0;
        // While the torch burns the session runs an AE-ON request (see
        // setTorch); re-applying the manual request here would switch AE off
        // mid-torch and stall the stream on some HALs. The exposure value is
        // kept so the encoder still reports it for the digital mapping.
        if (torchActive) return phoneExposureUs;
        // stop() tears the session down concurrently: capture the references
        // once and bail out instead of issuing requests on a closing camera.
        android.os.Handler exposureHandler = handler;
        CameraDevice device = camera;
        CameraCaptureSession captureSession = session;
        ImageReader reader = imageReader;
        if (device == null || captureSession == null || reader == null || exposureHandler == null) return 0;
        int applied = phoneExposureUs;
        if (applied != 0 && Math.abs(applied - targetUs) <= EXPOSURE_REAPPLY_TOLERANCE_US) return applied;
        try {
            CaptureRequest.Builder builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(reader.getSurface());
            builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, targetUs * 1000L);
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedSensitivity());
            applyFlashMode(builder);
            applyZoom(builder);
            captureSession.setRepeatingRequest(builder.build(), null, exposureHandler);
            if (phoneExposureUs == 0) {
                String message = "Manual sensor exposure active: " + targetUs
                        + " us at sensitivity " + builder.get(CaptureRequest.SENSOR_SENSITIVITY)
                        + " (phone auto exposure off, sensor sensitivity ratio " + ratio + ")";
                DiagnosticSession.recordLog("SimCamera", message);
                Log.i(TAG, message);
            }
            phoneExposureUs = targetUs;
            return targetUs;
        } catch (Exception error) {
            manualExposureFailed = true;
            String message = "Manual sensor control unavailable; falling back to phone auto exposure";
            DiagnosticSession.recordLog("SimCamera", message);
            Log.i(TAG, message);
            // Do not restore on a camera that stop() may have closed already.
            if (started && handler != null) {
                restoreAutoRequest(device, captureSession, reader);
            }
            return 0;
        }
    }

    private int clampedSensitivity() {
        if (characteristics == null) return MANUAL_SENSITIVITY;
        android.util.Range<Integer> range = characteristics.get(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        if (range == null) return MANUAL_SENSITIVITY;
        return Math.max(range.getLower(), Math.min(range.getUpper(), MANUAL_SENSITIVITY));
    }

    /** True when the selected lens supports zooming beyond 1x. */
    public boolean zoomAvailable() {
        return maxZoomRatio() > 1f;
    }

    /** The current zoom ratio applied to the phone camera (1.0 = none). */
    public float getZoomRatio() {
        return zoomRatio;
    }

    /**
     * Zooms the phone camera, clamped to the sensor's range. The zoom is
     * applied by re-arming the repeating request, so it survives the manual
     * exposure re-requests and the torch toggles, which all include it.
     */
    public void setZoomRatio(float ratio) {
        float clamped = Math.max(1f, Math.min(maxZoomRatio(), ratio));
        if (Math.abs(clamped - zoomRatio) < 0.01f) return;
        zoomRatio = clamped;
        reapplyRepeatingRequest();
    }

    /** Largest zoom ratio the sensor supports, capped at 12x like most camera apps. */
    public float maxZoomRatio() {
        if (failed || characteristics == null) return 1f;
        float max = 1f;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.util.Range<Float> range = characteristics.get(
                    CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (range != null) max = range.getUpper();
        }
        if (max <= 1f) {
            Float scalerMax = characteristics.get(
                    CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if (scalerMax != null) max = scalerMax;
        }
        return Math.max(1f, Math.min(12f, max));
    }

    /** Applies the wanted zoom to a request, via the API the device supports. */
    private void applyZoom(CaptureRequest.Builder builder) {
        if (zoomRatio <= 1f) return;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio);
        } else {
            android.graphics.Rect active = characteristics != null
                    ? characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) : null;
            if (active == null) return;
            int cropWidth = Math.max(1, (int) (active.width() / zoomRatio));
            int cropHeight = Math.max(1, (int) (active.height() / zoomRatio));
            int left = active.left + (active.width() - cropWidth) / 2;
            int top = active.top + (active.height() - cropHeight) / 2;
            builder.set(CaptureRequest.SCALER_CROP_REGION,
                    new android.graphics.Rect(left, top, left + cropWidth, top + cropHeight));
        }
    }

    /**
     * Rebuilds the repeating request for the current state (torch, manual
     * exposure or the auto fallback) so a zoom change applies immediately.
     */
    private void reapplyRepeatingRequest() {
        android.os.Handler exposureHandler = handler;
        CameraDevice device = camera;
        CameraCaptureSession captureSession = session;
        ImageReader reader = imageReader;
        if (exposureHandler == null || device == null
                || captureSession == null || reader == null || !started) return;
        exposureHandler.post(() -> {
            try {
                CaptureRequest.Builder builder = device.createCaptureRequest(
                        CameraDevice.TEMPLATE_PREVIEW);
                builder.addTarget(reader.getSurface());
                if (torchRequested) {
                    applyFrameRateRange(builder, characteristics);
                } else if (!manualExposureFailed && phoneExposureUs != 0) {
                    builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
                    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, phoneExposureUs * 1000L);
                    builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedSensitivity());
                } else {
                    applyFrameRateRange(builder, characteristics);
                }
                applyFlashMode(builder);
                applyZoom(builder);
                captureSession.setRepeatingRequest(builder.build(), null, exposureHandler);
            } catch (Exception error) {
                DiagnosticSession.recordLog(TAG, "Zoom request failed; zoom not applied: " + error);
            }
        });
    }

    /** True when the selected lens has a flash unit to light the scene. */
    public boolean torchAvailable() {
        return !failed
                && characteristics != null
                && Boolean.TRUE.equals(characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
    }

    /** True after a torch request was accepted; the flash is on. */
    public boolean isTorchActive() {
        return torchActive;
    }

    /**
     * The exposure the phone sensor currently integrates, in microseconds;
     * 0 while the auto-exposure fallback is in control.
     */
    public int appliedExposureUs() {
        return phoneExposureUs;
    }

    /**
     * Turns the flash torch on/off for the session this simulator holds open.
     * CameraManager.setTorchMode cannot be used here: the camera device is
     * already open, so the flash is driven through FLASH_MODE_TORCH on the
     * repeating request instead (works with the manual exposure request too).
     */
    public void setTorch(boolean on) {
        torchRequested = on && torchAvailable();
        if (!torchRequested) torchActive = false;
        android.os.Handler exposureHandler = handler;
        CameraDevice device = camera;
        CameraCaptureSession captureSession = session;
        ImageReader reader = imageReader;
        if (exposureHandler == null || device == null
                || captureSession == null || reader == null) return;
        // A request is submitted for BOTH states: turning the torch off by
        // skipping the request would leave the last TORCH request repeating
        // and the lamp physically on.
        exposureHandler.post(() -> {
            try {
                CaptureRequest.Builder builder = device.createCaptureRequest(
                        CameraDevice.TEMPLATE_PREVIEW);
                builder.addTarget(reader.getSurface());
                if (torchRequested) {
                    // While the torch burns the session runs auto exposure,
                    // like every camera app does: several HALs stall the
                    // stream when AE is OFF and the flash fires continuously.
                    // The encoder falls back to the digital brightness mapping
                    // (lumaExposureUs keeps the last manual value).
                    applyFrameRateRange(builder, characteristics);
                } else if (!manualExposureFailed && phoneExposureUs != 0) {
                    builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
                    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, phoneExposureUs * 1000L);
                    builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedSensitivity());
                } else {
                    applyFrameRateRange(builder, characteristics);
                }
                applyFlashMode(builder);
                applyZoom(builder);
                captureSession.setRepeatingRequest(builder.build(), null, exposureHandler);
                torchActive = torchRequested;
                Log.i(TAG, "Torch " + (torchRequested ? "on" : "off")
                        + "; flash mode applied to the capture request");
            } catch (Exception error) {
                torchActive = false;
                torchRequested = false;
                DiagnosticSession.recordLog(TAG,
                        "Torch request failed; flash stays off: " + error);
                Log.w(TAG, "Torch request failed; flash stays off", error);
            }
        });
    }

    /** Includes the wanted flash state in every repeating request this class builds. */
    private void applyFlashMode(CaptureRequest.Builder builder) {
        builder.set(CaptureRequest.FLASH_MODE, torchRequested
                ? CameraMetadata.FLASH_MODE_TORCH : CameraMetadata.FLASH_MODE_OFF);
    }

    /**
     * Half period of the 50 Hz mains (the same 10 ms convention as the Game Boy
     * register flicker snap): a phone exposure that is a multiple of 10 ms integrates
     * an integer number of the 100 Hz light-power modulation of mains-lit LED and
     * fluorescent lighting, so a fixed exposure no longer pulses frame to frame.
     * Without the snap, every frame integrates a different phase and the picture
     * breathes even when the controller holds the exposure perfectly still.
     */
    private static final int MAINS_HALF_PERIOD_US = 10_000;
    /** Largest accepted relative distance between the wanted exposure and a mains multiple. */
    private static final int MAINS_SNAP_DENOMINATOR = 8;

    private static int snapToMainsHalfPeriod(int exposureUs) {
        if (exposureUs < MAINS_HALF_PERIOD_US) return exposureUs;
        long snapped = Math.round((double) exposureUs / MAINS_HALF_PERIOD_US) * MAINS_HALF_PERIOD_US;
        long delta = Math.abs(snapped - exposureUs);
        if (delta <= exposureUs / MAINS_SNAP_DENOMINATOR) return (int) snapped;
        return exposureUs;
    }

    /** Falls back to the historical auto-exposure request when manual sensor control fails. */
    private void restoreAutoRequest(CameraDevice device, CameraCaptureSession captureSession,
                                    ImageReader reader) {
        try {
            CaptureRequest.Builder builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(reader.getSurface());
            applyFrameRateRange(builder, characteristics);
            applyFlashMode(builder);
            applyZoom(builder);
            captureSession.setRepeatingRequest(builder.build(), null, handler);
        } catch (Exception ignored) {
            // The session is failing anyway; the capture loop reports it separately.
        }
    }

    // ------------------------------------------------------------- internals

    /**
     * Sets the display rotation (0/1/2/3 counterclockwise quarter turns from the
     * natural orientation, exactly {@code Display.getRotation()}). The frames
     * are produced upright for that orientation — standard camera math, no
     * other rotation is applied: in landscape the raw sensor frame goes through
     * untouched, and the preview draws the frames as they come.
     */
    public void setDisplayRotation(int displayRotationQuarters) {
        this.frameRotation = frameRotationFor(sensorOrientation, isFrontFacing(), displayRotationQuarters);
    }

    /** The rotation currently baked into produced frames, for the debug readout. */
    public int getFrameRotation() {
        return frameRotation;
    }

    /**
     * Frame rotation for one display orientation, so produced frames (and
     * everything the app saves from them) read upright on the screen
     * orientation they were captured in. The back camera follows the classic
     * formula — the sensor's mounting rotation minus the display rotation.
     * The front lens mirrors the view, so the display rotation adds up
     * instead of subtracting; sharing the back formula there leaves the
     * landscape preview upside down.
     */
    static int frameRotationFor(int sensorOrientation, boolean frontFacing, int displayRotationQuarters) {
        int delta = (frontFacing ? 90 : -90) * displayRotationQuarters;
        return (((sensorOrientation + delta) % 360) + 360) % 360;
    }

    /** True when the selected lens faces the user (mirrored view). */
    public boolean isFrontFacing() {
        return lensFacing == android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT;
    }

    private void processImage(Image image, int rotation) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int width = image.getWidth();
        int height = image.getHeight();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        byte[] source = new byte[width * height];
        for (int row = 0; row < height; row++) {
            int rowStart = row * rowStride;
            for (int col = 0; col < width; col++) {
                source[row * width + col] = buffer.get(rowStart + col * pixelStride);
            }
        }
        byte[] upright = rotate(source, width, height, rotation);
        int rotatedWidth = rotation % 180 == 0 ? width : height;
        int rotatedHeight = rotation % 180 == 0 ? height : width;
        byte[] downsampled = cropAndDownscale(upright, rotatedWidth, rotatedHeight,
                TARGET_WIDTH, TARGET_HEIGHT);
        synchronized (lock) {
            luma = downsampled;
            lumaExposureUs = phoneExposureUs;
            lumaGeneration++;
            lastFrameDeliveredMs = System.currentTimeMillis();
            lock.notifyAll();
        }
    }

    /** First camera with the requested lens facing, falling back to any camera. */
    private static String selectCamera(CameraManager manager, int lensFacing) {
        try {
            String fallback = null;
            for (String id : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == lensFacing) return id;
                if (fallback == null) fallback = id;
            }
            return fallback;
        } catch (Exception error) {
            return null;
        }
    }

    /** Smallest YUV size large enough that downscaling averages several pixels. */
    static Size selectCaptureSize(StreamConfigurationMap map) {
        Size best = null;
        if (map != null) {
            List<Size> sizes = new ArrayList<>(Arrays.asList(map.getOutputSizes(ImageFormat.YUV_420_888)));
            Collections.sort(sizes, (a, b) -> Long.compare((long) a.getWidth() * a.getHeight(),
                    (long) b.getWidth() * b.getHeight()));
            for (Size size : sizes) {
                if (size.getWidth() >= 176) {
                    best = size;
                    break;
                }
            }
            if (best == null && !sizes.isEmpty()) best = sizes.get(sizes.size() - 1);
        }
        if (best == null) best = new Size(320, 240);
        return best;
    }

    static void applyFrameRateRange(CaptureRequest.Builder builder,
                                            CameraCharacteristics characteristics) {
        android.util.Range<Integer>[] ranges = characteristics.get(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (ranges == null) return;
        // Prefer a fixed ~30 fps range so the simulated camera is not the capture
        // bottleneck and does not slow down with auto exposure in a dark scene;
        // MIN_FRAME_INTERVAL_MS still caps production at ~30 fps.
        for (android.util.Range<Integer> range : ranges) {
            if (range.getLower() >= 25 && range.getLower() == range.getUpper()
                    && range.getUpper() <= 30) {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
                return;
            }
        }
        for (android.util.Range<Integer> range : ranges) {
            if (range.getLower() >= 5 && range.getUpper() >= 25 && range.getUpper() <= 30) {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
                return;
            }
        }
        for (android.util.Range<Integer> range : ranges) {
            if (range.getLower() >= 8 && range.getUpper() <= 20) {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
                return;
            }
        }
    }

    static byte[] rotate(byte[] source, int width, int height, int degrees) {
        int rotation = ((degrees % 360) + 360) % 360;
        if (rotation == 0) return source;
        byte[] output = new byte[source.length];
        switch (rotation) {
            case 90:
                // dst(x,y) = src(y, height-1-x); dst is height x width
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        output[x * height + (height - 1 - y)] = source[y * width + x];
                    }
                }
                break;
            case 180:
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        output[(height - 1 - y) * width + (width - 1 - x)] = source[y * width + x];
                    }
                }
                break;
            case 270:
                // dst(x,y) = src(height-1-y, x); dst is height x width
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        output[(width - 1 - x) * height + y] = source[y * width + x];
                    }
                }
                break;
            default:
                return source;
        }
        return output;
    }

    /** Center-crops to the sensor aspect (8:7) then box-averages to the target grid. */
    static byte[] cropAndDownscale(byte[] source, int width, int height,
                                           int targetWidth, int targetHeight) {
        int cropWidth = Math.min(width, (int) ((long) height * targetWidth / targetHeight));
        int cropHeight = Math.min(height, (int) ((long) width * targetHeight / targetWidth));
        int cropX = (width - cropWidth) / 2;
        int cropY = (height - cropHeight) / 2;
        byte[] output = new byte[targetWidth * targetHeight];
        for (int ty = 0; ty < targetHeight; ty++) {
            int srcY0 = cropY + ty * cropHeight / targetHeight;
            int srcY1 = cropY + (ty + 1) * cropHeight / targetHeight;
            if (srcY1 <= srcY0) srcY1 = srcY0 + 1;
            for (int tx = 0; tx < targetWidth; tx++) {
                int srcX0 = cropX + tx * cropWidth / targetWidth;
                int srcX1 = cropX + (tx + 1) * cropWidth / targetWidth;
                if (srcX1 <= srcX0) srcX1 = srcX0 + 1;
                int sum = 0;
                int count = 0;
                for (int sy = srcY0; sy < srcY1; sy++) {
                    int row = sy * width;
                    for (int sx = srcX0; sx < srcX1; sx++) {
                        sum += source[row + sx] & 0xFF;
                        count++;
                    }
                }
                output[ty * targetWidth + tx] = (byte) (count > 0 ? sum / count : 0);
            }
        }
        return output;
    }
}
