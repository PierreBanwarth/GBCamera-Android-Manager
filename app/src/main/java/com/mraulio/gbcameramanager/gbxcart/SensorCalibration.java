package com.mraulio.gbcameramanager.gbxcart;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.util.Log;
import android.util.Size;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

import com.mraulio.gbcameramanager.diagnostics.DiagnosticSession;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Calibration capture for the phone/Game Boy sensor sensitivity gap (debug tool,
 * armed with {@code adb shell am start ... --es gbcam.action calib}). While the
 * real GB Camera live view runs through a USB reader, this also opens the
 * phone's back camera with its own auto exposure and logs both sensors'
 * measurements into one timestamp-shared CSV:
 *
 * <ul>
 *   <li><b>phone</b> rows: real sensor exposure (from the CaptureResult, in
 *   microseconds), ISO and mean luminance of the 128x112 Game Boy grid.</li>
 *   <li><b>gb</b> rows: Game Boy exposure register, gain index, output voltage
 *   and mean tone (0-3 quantised tones scaled to 0-255) of the raw 2-bit frame.</li>
 * </ul>
 *
 * Both sides also dump one 128x112 PNG per second so the frames can be compared
 * visually. Fitting mean signal against integration time for each sensor gives
 * the true sensitivity ratio for {@link GbCameraFrameEncoder#SENSOR_SENSITIVITY_RATIO}
 * (see {@code scripts/analyze_calibration.py}).
 *
 * <p>The session is written to {@code files/calibration/calib_<timestamp>/}
 * inside the app's private storage and is pulled with
 * {@code adb shell run-as com.mraulio.gbcameramanager}. Logging never blocks the
 * capture loops: rows are handed to a single-thread executor.</p>
 */
@OptIn(markerClass = UnstableApi.class)
public final class SensorCalibration {

    private static final String TAG = "SensorCalibration";
    private static final long PNG_INTERVAL_MS = 1000;
    /** One image in flight is enough; older ones are dropped like in the simulator. */
    private static final int IMAGE_BUFFER = 2;
    private static final int TARGET_WIDTH = GbCameraFrameEncoder.WIDTH;
    private static final int TARGET_HEIGHT = GbCameraFrameEncoder.HEIGHT;

    /** Neutral gray palette (0/85/170/255) so dumped GB frames can be compared with phone luma. */
    private static final GBxCartCommands.LivePalette GRAY_PALETTE =
            new GBxCartCommands.LivePalette("calibration-gray",
                    new int[]{0xFF000000, 0xFF555555, 0xFFAAAAAA, 0xFFFFFFFF});

    private static volatile boolean active;
    private static volatile boolean cameraFailed;
    private static File sessionDir;
    private static ExecutorService executor;
    private static BufferedWriter csv;

    // Phone camera pipeline state, guarded by the camera thread / volatile reads.
    private static android.os.HandlerThread cameraThread;
    private static android.os.Handler cameraHandler;
    private static CameraDevice camera;
    private static ImageReader imageReader;
    private static final ArrayDeque<PhoneResult> pendingResults = new ArrayDeque<>();
    private static volatile PhoneResult lastPhoneResult;
    private static final AtomicLong rowSequence = new AtomicLong();
    private static long lastPhonePngMs;
    private static long lastGbPngMs;

    private SensorCalibration() {
    }

    /** A CaptureResult's exposure and ISO, queued to pair with the next Image. */
    private static final class PhoneResult {
        final long exposureNs;
        final int iso;

        PhoneResult(long exposureNs, int iso) {
            this.exposureNs = exposureNs;
            this.iso = iso;
        }
    }

    public static boolean isActive() {
        return active;
    }

    public static File currentSessionDir() {
        return sessionDir;
    }

    /**
     * Starts a calibration session (idempotent): opens the phone back camera with
     * auto exposure and creates the CSV. The GB side logs through
     * {@link #onGbFrame} once the live camera captures frames.
     */
    public static synchronized void start(Context context) {
        if (active) return;
        cameraFailed = false;
        sessionDir = new File(new File(context.getFilesDir(), "calibration"),
                "calib_" + System.currentTimeMillis());
        if (!sessionDir.mkdirs() && !sessionDir.isDirectory()) {
            DiagnosticSession.recordLog(TAG, "Could not create " + sessionDir);
            return;
        }
        try {
            csv = new BufferedWriter(new FileWriter(new File(sessionDir, "calibration.csv")));
            csv.write("t_us,source,frame_number,exposure_us,iso,gain_index,voltage_mv,mean,center_mean\n");
        } catch (IOException error) {
            DiagnosticSession.recordLog(TAG, "Could not create calibration.csv: " + error);
            closeCsvQuietly();
            return;
        }
        executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "gbcam-calibration");
            thread.setDaemon(true);
            return thread;
        });
        active = true;
        Telemetry.record("sensor_calibration_started", new JSONObject());
        try {
            openPhoneCamera(context);
            String message = "Calibration capture started: " + sessionDir;
            DiagnosticSession.recordLog(TAG, message);
            Log.i(TAG, message);
        } catch (Exception error) {
            cameraFailed = true;
            String message = "Phone camera unavailable for calibration (GB frames still logged): " + error;
            DiagnosticSession.recordLog(TAG, message);
            Log.w(TAG, message);
        }
    }

    /** Stops the session, flushes the CSV and releases the phone camera. */
    public static synchronized void stop() {
        if (!active) return;
        active = false;
        stopPhoneCamera();
        ExecutorService currentExecutor = executor;
        if (currentExecutor != null) {
            currentExecutor.shutdown();
            executor = null;
        }
        String path = sessionDir != null ? sessionDir.toString() : "unknown";
        closeCsvQuietly();
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("gb_rows", (int) rowSequence.get());
            telemetryPayload.put("phone_camera_ok", !cameraFailed);
        } catch (JSONException ignored) {
        }
        Telemetry.record("sensor_calibration_stopped", telemetryPayload);
        String message = "Calibration capture stopped: " + path
                + (cameraFailed ? " (phone camera had failed; GB rows only)" : "");
        DiagnosticSession.recordLog(TAG, message);
        Log.i(TAG, message);
    }

    /**
     * Logs one raw GB frame. Called from the live capture worker with the capture
     * timestamp ({@code SystemClock.elapsedRealtimeNanos() / 1000}) already used
     * for recordings, so phone and GB rows share one monotonic clock.
     */
    public static void onGbFrame(byte[] frame, GBxCartCommands.LiveCameraSettings settings,
                                 long captureTimeUs) {
        if (!active || frame == null || settings == null) return;
        long frameNumber = rowSequence.incrementAndGet(); // shared sequence number space
        double mean = gbToneMean(frame);
        double center = gbCenterToneMean(frame);
        final String line = String.format(Locale.ROOT, "%d,gb,%d,%d,,%d,%d,%.2f,%.2f\n",
                captureTimeUs, frameNumber, settings.exposureMicroseconds,
                settings.gainIndex, settings.voltageOutMillivolts, mean, center);
        ExecutorService currentExecutor = executor;
        if (currentExecutor == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        final boolean dumpPng = now - lastGbPngMs >= PNG_INTERVAL_MS;
        if (dumpPng) lastGbPngMs = now;
        final byte[] frameCopy = frame.clone();
        currentExecutor.execute(() -> {
            writeRow(line);
            if (dumpPng) writeGbPng(frameCopy, frameNumber);
        });
    }

    // ------------------------------------------------------------- phone side

    @SuppressLint("MissingPermission")
    private static void openPhoneCamera(Context context) throws Exception {
        CameraManager manager = context.getSystemService(CameraManager.class);
        String cameraId = selectBackCamera(manager);
        if (cameraId == null) throw new IllegalStateException("No back camera available");
        CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
        StreamConfigurationMap map = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size captureSize = PhoneCameraSimulator.selectCaptureSize(map);
        int sensorOrientation = characteristics.get(
                CameraCharacteristics.SENSOR_ORIENTATION) != null
                ? characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) : 90;
        int rotation = sensorOrientation;
        cameraThread = new android.os.HandlerThread("GbCalibCamera");
        cameraThread.start();
        cameraHandler = new android.os.Handler(cameraThread.getLooper());
        imageReader = ImageReader.newInstance(captureSize.getWidth(), captureSize.getHeight(),
                ImageFormat.YUV_420_888, IMAGE_BUFFER);
        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image != null) processPhoneImage(image, rotation);
            } catch (Exception error) {
                cameraFailed = true;
            } finally {
                if (image != null) image.close();
            }
        }, cameraHandler);
        android.os.Handler handler = cameraHandler;
        manager.openCamera(cameraId, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(@NonNull CameraDevice device) {
                camera = device;
                try {
                    device.createCaptureSession(Collections.singletonList(imageReader.getSurface()),
                            new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(@NonNull CameraCaptureSession captureSession) {
                                    try {
                                        CaptureRequest.Builder builder = device.createCaptureRequest(
                                                CameraDevice.TEMPLATE_PREVIEW);
                                        builder.addTarget(imageReader.getSurface());
                                        PhoneCameraSimulator.applyFrameRateRange(builder, characteristics);
                                        // Auto exposure stays ON: the (exposure, luma) pairs it
                                        // produces while the scene stays still are exactly the
                                        // calibration data this session needs.
                                        captureSession.setRepeatingRequest(builder.build(),
                                                new CameraCaptureSession.CaptureCallback() {
                                                    @Override
                                                    public void onCaptureCompleted(
                                                            @NonNull CameraCaptureSession session,
                                                            @NonNull CaptureRequest request,
                                                            @NonNull TotalCaptureResult result) {
                                                        Long exposure = result.get(
                                                                CaptureResult.SENSOR_EXPOSURE_TIME);
                                                        Integer iso = result.get(
                                                                CaptureResult.SENSOR_SENSITIVITY);
                                                        PhoneResult phoneResult = new PhoneResult(
                                                                exposure != null ? exposure : 0,
                                                                iso != null ? iso : 0);
                                                        synchronized (pendingResults) {
                                                            pendingResults.addLast(phoneResult);
                                                            while (pendingResults.size() > 30) {
                                                                pendingResults.pollFirst();
                                                            }
                                                        }
                                                        lastPhoneResult = phoneResult;
                                                    }
                                                }, handler);
                                    } catch (Exception error) {
                                        cameraFailed = true;
                                    }
                                }

                                @Override
                                public void onConfigureFailed(
                                        @NonNull CameraCaptureSession captureSession) {
                                    cameraFailed = true;
                                }
                            }, handler);
                } catch (Exception error) {
                    cameraFailed = true;
                }
            }

            @Override
            public void onDisconnected(@NonNull CameraDevice device) {
                cameraFailed = true;
                device.close();
            }

            @Override
            public void onError(@NonNull CameraDevice device, int error) {
                cameraFailed = true;
                device.close();
            }
        }, cameraHandler);
    }

    private static void stopPhoneCamera() {
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {
            }
            imageReader = null;
        }
        if (camera != null) {
            try {
                camera.close();
            } catch (Exception ignored) {
            }
            camera = null;
        }
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
        }
        cameraHandler = null;
        synchronized (pendingResults) {
            pendingResults.clear();
        }
    }

    private static void processPhoneImage(Image image, int rotation) {
        // Images and capture results arrive in the same order, so pairing is FIFO;
        // acquireLatestImage may skip frames, in which case the oldest pending
        // result is used and later results are dropped (the exposure changes slowly,
        // so a one-frame offset is negligible for the calibration fit).
        PhoneResult paired;
        synchronized (pendingResults) {
            paired = pendingResults.pollFirst();
            if (paired == null) paired = lastPhoneResult;
        }
        long exposureNs = paired != null ? paired.exposureNs : 0;
        int iso = paired != null ? paired.iso : 0;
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
        byte[] upright = PhoneCameraSimulator.rotate(source, width, height, rotation);
        int rotatedWidth = rotation % 180 == 0 ? width : height;
        int rotatedHeight = rotation % 180 == 0 ? height : width;
        byte[] luma = PhoneCameraSimulator.cropAndDownscale(upright, rotatedWidth, rotatedHeight,
                TARGET_WIDTH, TARGET_HEIGHT);
        long frameId = rowSequence.incrementAndGet();
        long captureTimeUs = android.os.SystemClock.elapsedRealtimeNanos() / 1000;
        double mean = meanLuma(luma);
        double center = centerLuma(luma);
        final String line = String.format(Locale.ROOT, "%d,phone,%d,%d,%d,,,%.2f,%.2f\n",
                captureTimeUs, frameId, exposureNs / 1000L, iso, mean, center);
        ExecutorService currentExecutor = executor;
        if (currentExecutor == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        final boolean dumpPng = now - lastPhonePngMs >= PNG_INTERVAL_MS;
        if (dumpPng) lastPhonePngMs = now;
        final byte[] lumaCopy = luma.clone();
        currentExecutor.execute(() -> {
            writeRow(line);
            if (dumpPng) writeLumaPng(lumaCopy, frameId);
        });
    }

    // ------------------------------------------------------------ file writes

    private static void writeRow(String line) {
        BufferedWriter writer = csv;
        if (writer == null) return;
        try {
            writer.write(line);
        } catch (IOException error) {
            Log.w(TAG, "Calibration row write failed", error);
        }
    }

    private static void writeGbPng(byte[] frame, long frameNumber) {
        try {
            Bitmap bitmap = GBxCartCommands.renderLiveCameraFrame(frame, GRAY_PALETTE);
            writePng(bitmap, "gb_" + frameNumber);
        } catch (Exception error) {
            Log.w(TAG, "Calibration GB PNG failed", error);
        }
    }

    private static void writeLumaPng(byte[] luma, long frameNumber) {
        int[] pixels = new int[TARGET_WIDTH * TARGET_HEIGHT];
        for (int i = 0; i < pixels.length; i++) {
            int value = luma[i] & 0xFF;
            pixels[i] = 0xFF000000 | (value << 16) | (value << 8) | value;
        }
        Bitmap bitmap = Bitmap.createBitmap(pixels, TARGET_WIDTH, TARGET_HEIGHT,
                Bitmap.Config.ARGB_8888);
        writePng(bitmap, "phone_" + frameNumber);
    }

    private static void writePng(Bitmap bitmap, String baseName) {
        File file = new File(sessionDir, baseName + ".png");
        try (FileOutputStream output = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        } catch (Exception error) {
            Log.w(TAG, "Calibration PNG write failed: " + file, error);
        } finally {
            bitmap.recycle();
        }
    }

    private static void closeCsvQuietly() {
        if (csv != null) {
            try {
                csv.flush();
                csv.close();
            } catch (IOException ignored) {
            }
            csv = null;
        }
    }

    // ---------------------------------------------------------- pure metrics

    /** Mean luminance (0-255) of a WIDTH*HEIGHT luma frame. */
    static double meanLuma(byte[] luma) {
        long sum = 0;
        for (byte value : luma) sum += value & 0xFF;
        return luma.length == 0 ? 0 : (double) sum / luma.length;
    }

    /** Mean luminance of the central half (64x56) of a 128x112 luma frame. */
    static double centerLuma(byte[] luma) {
        return centerOf(luma, TARGET_WIDTH, TARGET_HEIGHT);
    }

    static double centerOf(byte[] luma, int width, int height) {
        int x0 = width / 4;
        int x1 = width - x0;
        int y0 = height / 4;
        int y1 = height - y0;
        long sum = 0;
        long count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                sum += luma[y * width + x] & 0xFF;
                count++;
            }
        }
        return count == 0 ? 0 : (double) sum / count;
    }

    /**
     * Mean tone (0-3) of a raw 2-bit live camera frame, scaled to 0-255 to be
     * directly comparable with {@link #meanLuma} (tone x 85).
     */
    static double gbToneMean(byte[] frame) {
        return gbToneSum(frame, false);
    }

    /** Mean tone of the central half of a raw 2-bit frame, scaled to 0-255. */
    static double gbCenterToneMean(byte[] frame) {
        return gbToneSum(frame, true);
    }

    private static double gbToneSum(byte[] frame, boolean centerOnly) {
        long sum = 0;
        long count = 0;
        for (int tile = 0; tile < 16 * 14; tile++) {
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            for (int y = 0; y < 8; y++) {
                int low = frame[tile * 16 + y * 2] & 255;
                int high = frame[tile * 16 + y * 2 + 1] & 255;
                for (int x = 0; x < 8; x++) {
                    int bit = 7 - x;
                    if (centerOnly) {
                        int pixelX = tileX + x;
                        int pixelY = tileY + y;
                        if (pixelX < 32 || pixelX >= 96 || pixelY < 28 || pixelY >= 84) continue;
                    }
                    int tone = ((high >> bit & 1) << 1) | (low >> bit & 1);
                    sum += tone;
                    count++;
                }
            }
        }
        if (count == 0) return 0;
        return (sum * 85.0) / count;
    }

    private static String selectBackCamera(CameraManager manager) {
        try {
            for (String id : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraMetadata.LENS_FACING_BACK) return id;
            }
            String[] ids = manager.getCameraIdList();
            return ids.length > 0 ? ids[0] : null;
        } catch (Exception error) {
            return null;
        }
    }
}
