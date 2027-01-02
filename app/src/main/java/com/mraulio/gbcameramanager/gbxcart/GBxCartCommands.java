package com.mraulio.gbcameramanager.gbxcart;

import androidx.media3.common.util.UnstableApi;

import static com.mraulio.gbcameramanager.utils.StaticValues.dateLocale;
import static com.mraulio.gbcameramanager.ui.usbserial.UsbSerialUtils.magicIsReal;
import static com.mraulio.gbcameramanager.ui.usbserial.UsbSerialUtils.hasPhotoRollMagic;

import android.content.Context;
import android.graphics.Bitmap;
import com.mraulio.gbcameramanager.utils.AppTask;
import android.os.Build;
import android.util.Log;
import com.mraulio.gbcameramanager.gbxcart.SerialLink;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticSession;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;
import com.mraulio.gbcameramanager.ui.usbserial.UsbSerialFragment;
import com.mraulio.gbcameramanager.utils.Utils;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;

@UnstableApi
public class GBxCartCommands {
    //Class that contains the methods to communicate with the GBxCart
    //Translated from the code from Lesserkuma
    private static final String TAG = "GBxCartCommands";

    private static final int TIMEOUT = 2000;
        private static final int CAMERA_TIMEOUT = 10000;
            private static final int CAMERA_LIVE_FRAME_ADDRESS = 0xA100;
            public static final int CAMERA_LIVE_FRAME_SIZE = 16 * 14 * 16;
        public static final int CAMERA_LIVE_FRAME_WIDTH = 128;
        public static final int CAMERA_LIVE_FRAME_HEIGHT = 112;
            /**
             * Raw 2-bit tone that means a bright pixel in every live capture
             * source (0 = white, the Game Boy convention). Verified: the real
             * GB Camera sensor, the seeded SimulatedReader (frames captured
             * from physical readers) and the phone-camera simulator all emit
             * it — GbCameraFrameEncoder inverts its brightness steps to tone
             * 0 = white since the v1.8.1 polarity fix that made the phone live
             * view render as a negative (see PreviewLumaGain, which documents
             * "0 for every source"). Kept as one named constant so a future
             * source with a different polarity changes it in exactly one
             * place; the exposure overlay analysis and the preview effects
             * both read it.
             */
            static final int LIVE_BRIGHT_TONE_INDEX = 0;
            public static final int MIN_EXPOSURE_MICROSECONDS = 256;
            public static final int MAX_EXPOSURE_MICROSECONDS = 1048560;
            public static final int MIN_VOLTAGE_OUT_MILLIVOLTS = -992;
            public static final int MAX_VOLTAGE_OUT_MILLIVOLTS = 992;
            public static final int VOLTAGE_OUT_STEP_MILLIVOLTS = 32;
            public static final int MIN_CONTRAST_LEVEL = 1;
            public static final int MAX_CONTRAST_LEVEL = 16;
            public static final int MAX_GAIN_INDEX = 20;
            public static final int MAX_EDGE_OPERATION_INDEX = 3;
            public static final int MAX_DITHER_PATTERN_INDEX = 9;
            public static final int[] GB_PHOTO_EXPOSURE_MICROSECONDS = new int[] {
                256, 272, 304, 352, 400, 464, 512, 560, 608, 704, 800, 912, 1008, 1136, 1264, 1376,
                1504, 1744, 2000, 2256, 2512, 2752, 3008, 3504, 4000, 4496, 5008, 5504, 6000, 7008, 8000, 9008,
                10000, 11264, 12512, 13760, 15008, 17504, 20000, 22496, 25008, 27504, 30000, 35008, 40000, 45008, 50000, 55008,
                60000, 65008, 70000, 75008, 80000, 90000, 100000, 112496, 125008, 142496, 160000, 180000, 200000, 225008, 250000, 275008,
                300000, 350000, 400000, 450000, 500000, 550000, 600000, 700000, 800000, 900000, 1000000, 1048560,
            };
            private static final int[] GAIN_REGISTER_VALUES = new int[] {0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x15, 0x09, 0x17, 0x0A, 0x0B, 0x0C, 0x0D, 0x1C, 0x0E, 0x1D, 0x0F, 0x1F};
            private static final String[] GAIN_LABELS = new String[] {"14.0 dB", "15.5 dB", "17.0 dB", "18.5 dB", "20.0 dB", "21.5 dB", "23.0 dB", "24.5 dB", "26.0 dB", "27.5 dB", "29.0 dB", "30.5 dB", "32.0 dB", "35.0 dB", "38.0 dB", "41.0 dB", "44.0 dB", "45.5 dB", "47.0 dB", "51.5 dB", "57.5 dB"};
            /** Gain of each M64282FP gain index in dB, matching GAIN_LABELS. */
            private static final float[] GAIN_DB_VALUES = new float[] {14.0f, 15.5f, 17.0f, 18.5f, 20.0f, 21.5f, 23.0f, 24.5f, 26.0f, 27.5f, 29.0f, 30.5f, 32.0f, 35.0f, 38.0f, 41.0f, 44.0f, 45.5f, 47.0f, 51.5f, 57.5f};
            /** Gain index the sensor-sensitivity ratio and the auto exposure are calibrated against (20 dB). */
            static final int GAIN_CALIBRATION_INDEX = 4;

            /**
             * Exposure ratio that exactly compensates a one-index gain step down from
             * gainIndex, so the auto exposure can keep the total captured light constant
             * while the gain controller sheds amplification.
             */
            static double gainDownRatio(int gainIndex) {
                int from = constrainValue(gainIndex, 0, MAX_GAIN_INDEX);
                int to = constrainValue(gainIndex - 1, 0, MAX_GAIN_INDEX);
                return Math.pow(10.0, (GAIN_DB_VALUES[from] - GAIN_DB_VALUES[to]) / 20.0);
            }

            /** The auto exposure never drops below the FlashGBX reference gain. */
            private static final int GAIN_ASSIST_MIN_INDEX = GAIN_CALIBRATION_INDEX;
            /** Auto exposure raises the sensor gain once the controller wants at least this exposure. */
            static final int GAIN_ASSIST_RAISE_EXPOSURE_US = 300_000;
            /** Auto exposure steps the gain back down once this exposure is enough. */
            static final int GAIN_ASSIST_LOWER_EXPOSURE_US = 80_000;
            private static final String[] EDGE_LABELS = new String[] {"2D", "Horizontal", "Vertical", "None"};
            private static final String[] DITHER_LABELS = new String[] {"Off", "Default", "2x2", "Grid", "Maze", "Nest", "Fuzz", "Vertical", "Horizontal", "Mix"};
            private static final int[] EDGE_OPERATION_VALUES = new int[] {0x60, 0x20, 0x40, 0x00};
            private static final int[] EDGE_RATIO_VALUES = new int[] {0x00, 0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70};
            private static final int[] VOLTAGE_REFERENCE_VALUES = new int[] {0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07};
            private static final int[] ZERO_POINT_VALUES = new int[] {0x00, 0x80, 0x40};
            private static final int[][] DITHER_HIGH_LIGHT_VALUES = new int[][] {
                {0x80, 0x8F, 0xD0, 0xE6}, {0x82, 0x90, 0xC8, 0xE3}, {0x84, 0x90, 0xC0, 0xE0}, {0x85, 0x91, 0xB8, 0xDD},
                {0x86, 0x91, 0xB1, 0xDB}, {0x87, 0x92, 0xAA, 0xD8}, {0x88, 0x92, 0xA5, 0xD5}, {0x89, 0x92, 0xA2, 0xD2},
                {0x8A, 0x92, 0xA1, 0xC8}, {0x8B, 0x92, 0xA0, 0xBE}, {0x8C, 0x92, 0x9E, 0xB4}, {0x8D, 0x92, 0x9C, 0xAC},
                {0x8E, 0x92, 0x9B, 0xA5}, {0x8F, 0x92, 0x99, 0xA0}, {0x90, 0x92, 0x97, 0x9A}, {0x92, 0x92, 0x92, 0x92},
            };
            private static final int[][] DITHER_LOW_LIGHT_VALUES = new int[][] {
                {0x80, 0x94, 0xDC, 0xFF}, {0x82, 0x95, 0xD2, 0xFF}, {0x84, 0x96, 0xCA, 0xFF}, {0x86, 0x96, 0xC4, 0xFF},
                {0x88, 0x97, 0xBE, 0xFF}, {0x8A, 0x97, 0xB8, 0xFF}, {0x8B, 0x98, 0xB2, 0xF5}, {0x8C, 0x98, 0xAC, 0xEB},
                {0x8D, 0x98, 0xAA, 0xDD}, {0x8E, 0x98, 0xA8, 0xD0}, {0x8F, 0x98, 0xA6, 0xC4}, {0x90, 0x98, 0xA4, 0xBA},
                {0x92, 0x98, 0xA1, 0xB2}, {0x94, 0x98, 0x9D, 0xA8}, {0x96, 0x98, 0x99, 0xA0}, {0x98, 0x98, 0x98, 0x98},
            };
            private static final int[][] DITHER_PATTERN_MATRICES = new int[][] {
                {0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00},
                {0x00, 0x0C, 0x03, 0x0F, 0x08, 0x04, 0x0B, 0x07, 0x02, 0x0E, 0x01, 0x0D, 0x0A, 0x06, 0x09, 0x05},
                {0x01, 0x01, 0x0A, 0x0A, 0x01, 0x01, 0x0A, 0x0A, 0x0D, 0x0D, 0x03, 0x03, 0x0D, 0x0D, 0x03, 0x03},
                {0x0C, 0x08, 0x07, 0x0C, 0x07, 0x01, 0x02, 0x07, 0x07, 0x07, 0x02, 0x08, 0x0D, 0x08, 0x08, 0x0C},
                {0x00, 0x01, 0x03, 0x05, 0x02, 0x0A, 0x0B, 0x0D, 0x04, 0x0C, 0x07, 0x08, 0x06, 0x0E, 0x09, 0x0F},
                {0x00, 0x01, 0x08, 0x0B, 0x02, 0x06, 0x0A, 0x0C, 0x09, 0x0E, 0x03, 0x04, 0x0D, 0x0F, 0x05, 0x07},
                {0x00, 0x09, 0x0E, 0x07, 0x04, 0x0D, 0x02, 0x0B, 0x08, 0x01, 0x06, 0x0F, 0x0C, 0x05, 0x0A, 0x03},
                {0x00, 0x0A, 0x07, 0x0D, 0x01, 0x0B, 0x04, 0x0E, 0x02, 0x08, 0x05, 0x0F, 0x03, 0x09, 0x06, 0x0C},
                {0x00, 0x01, 0x02, 0x03, 0x0A, 0x0B, 0x08, 0x09, 0x07, 0x04, 0x05, 0x06, 0x0D, 0x0E, 0x0F, 0x0C},
                {0x00, 0x01, 0x02, 0x03, 0x0A, 0x0B, 0x08, 0x09, 0x07, 0x04, 0x05, 0x06, 0x0D, 0x0E, 0x0F, 0x0C},
            };
            private static final int[] DITHER_PATTERN_MIX_MIDDLE = new int[] {0x00, 0x08, 0x04, 0x0C, 0x0D, 0x01, 0x09, 0x05, 0x06, 0x0E, 0x02, 0x0A, 0x0B, 0x07, 0x0F, 0x03};
            private static final int[] DITHER_PATTERN_MIX_HIGH = new int[] {0x00, 0x0A, 0x07, 0x0D, 0x01, 0x0B, 0x04, 0x0E, 0x02, 0x08, 0x05, 0x0F, 0x03, 0x09, 0x06, 0x0C};
    private static final Map<SerialLink, DeviceSession> DEVICE_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());

    static final class DeviceSession {
        final int firmwareVersion;
        final char firmwareSignature;
        final int firmwarePcbVersion;
        final String deviceName;
        final boolean powerControlSupport;
        final boolean bootloaderResetSupport;
        final ReaderProtocol protocol;
        final CameraClockProfile cameraClockProfile;
        final String cameraCompatibilityIssue;
        final GbxRwAckState ackState = new GbxRwAckState();

        DeviceSession(int firmwareVersion, char firmwareSignature, int firmwarePcbVersion,
                      String deviceName, boolean powerControlSupport, boolean bootloaderResetSupport,
                      CameraClockProfile cameraClockProfile, String cameraCompatibilityIssue) {
            this(firmwareVersion, firmwareSignature, firmwarePcbVersion, deviceName,
                    powerControlSupport, bootloaderResetSupport,
                    ReaderProtocols.generic(), cameraClockProfile, cameraCompatibilityIssue);
        }

        DeviceSession(int firmwareVersion, char firmwareSignature, int firmwarePcbVersion,
                      String deviceName, boolean powerControlSupport, boolean bootloaderResetSupport,
                      ReaderProtocol protocol, CameraClockProfile cameraClockProfile,
                      String cameraCompatibilityIssue) {
            this.firmwareVersion = firmwareVersion;
            this.firmwareSignature = firmwareSignature;
            this.firmwarePcbVersion = firmwarePcbVersion;
            this.deviceName = deviceName;
            this.powerControlSupport = powerControlSupport;
            this.bootloaderResetSupport = bootloaderResetSupport;
            this.protocol = protocol;
            this.cameraClockProfile = cameraClockProfile;
            this.cameraCompatibilityIssue = cameraCompatibilityIssue;
        }
    }

    public interface DiagnosticListener {
        void onDiagnostic(String message);
    }

    private static volatile DiagnosticListener diagnosticListener;

    /**
     * The simulated reader is an in-process loopback: its transport has none of the
     * real CH34x quirks, so per-chunk transport debug logging and polling delays are
     * skipped to keep the simulated live camera fast. Error/WARN/INFO logs and the
     * full diagnostic report stay enabled for real hardware and the simulated link.
     */
    private static boolean isSimulatedLink(SerialLink port) {
        return port instanceof SimulatedReader;
    }

    public static void setDiagnosticListener(DiagnosticListener listener) {
        diagnosticListener = listener;
    }

    private static void diagnostic(int priority, String tag, String message, Throwable throwable) {
        if (priority == Log.DEBUG && !Log.isLoggable(TAG, Log.DEBUG)) {
            return;
        }
        String line = "[" + tag + "] " + message;
        Log.println(priority, TAG, line);
        DiagnosticSession.recordLog("GBxCart", line);
        if (throwable != null) {
            Log.println(priority, TAG, Log.getStackTraceString(throwable));
            DiagnosticSession.recordException("GBxCart " + tag, throwable);
        }
        DiagnosticListener listener = diagnosticListener;
        if (listener != null && priority != Log.DEBUG) {
            listener.onDiagnostic(line + (throwable == null ? "" : "\n" + throwable));
        }
    }

    private static String bytesToHex(byte[] bytes, int length) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < length; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(String.format(Locale.ROOT, "%02X", bytes[index] & 0xFF));
        }
        return result.toString();
    }

    public static class LiveCameraSettings {
        public final int exposureMicroseconds;
        public final int gainIndex;
        public final int voltageOutMillivolts;
        public final int edgeOperation;
        public final boolean edgeExclusive;
        public final int edgeRatioIndex;
        public final int voltageReferenceIndex;
        public final int zeroPointIndex;
        public final boolean invertOutput;
        public final int contrastLevel;
        public final int ditherPattern;
        public final boolean ditherHighLight;

        public LiveCameraSettings(int exposureMicroseconds, int gainIndex, int voltageOutMillivolts, int edgeOperation,
                                  boolean edgeExclusive, int edgeRatioIndex, int voltageReferenceIndex, int zeroPointIndex,
                                  boolean invertOutput, int contrastLevel, int ditherPattern, boolean ditherHighLight) {
            this.exposureMicroseconds = exposureMicroseconds;
            this.gainIndex = gainIndex;
            this.voltageOutMillivolts = voltageOutMillivolts;
            this.edgeOperation = edgeOperation;
            this.edgeExclusive = edgeExclusive;
            this.edgeRatioIndex = edgeRatioIndex;
            this.voltageReferenceIndex = voltageReferenceIndex;
            this.zeroPointIndex = zeroPointIndex;
            this.invertOutput = invertOutput;
            this.contrastLevel = contrastLevel;
            this.ditherPattern = ditherPattern;
            this.ditherHighLight = ditherHighLight;
        }

        /**
         * Default manual preset: 65.5 ms at the 20 dB calibration gain, the same
         * starting point the auto exposure uses. The historical 256 µs minimum was
         * unusable indoors and forced every fresh session to start near black.
         */
        public static LiveCameraSettings defaultSettings() {
            return new LiveCameraSettings(0x10000, GAIN_CALIBRATION_INDEX, 192, 0, true, 0, 3, 1, false, 8, 1, true);
        }

        public LiveCameraSettings constrain() {
            return new LiveCameraSettings(
                    constrainValue(exposureMicroseconds, MIN_EXPOSURE_MICROSECONDS, MAX_EXPOSURE_MICROSECONDS),
                    constrainValue(gainIndex, 0, MAX_GAIN_INDEX),
                    constrainToStep(voltageOutMillivolts, MIN_VOLTAGE_OUT_MILLIVOLTS, MAX_VOLTAGE_OUT_MILLIVOLTS, VOLTAGE_OUT_STEP_MILLIVOLTS),
                    constrainValue(edgeOperation, 0, MAX_EDGE_OPERATION_INDEX),
                    edgeExclusive,
                    constrainValue(edgeRatioIndex, 0, EDGE_RATIO_VALUES.length - 1),
                    constrainValue(voltageReferenceIndex, 0, VOLTAGE_REFERENCE_VALUES.length - 1),
                    constrainValue(zeroPointIndex, 0, ZERO_POINT_VALUES.length - 1),
                    invertOutput,
                    constrainValue(contrastLevel, MIN_CONTRAST_LEVEL, MAX_CONTRAST_LEVEL),
                    constrainValue(ditherPattern, 0, MAX_DITHER_PATTERN_INDEX),
                    ditherHighLight);
        }

        public byte[] toParameterRegisters() {
            LiveCameraSettings settings = constrain();
            int exposureValue = constrainValue(settings.exposureMicroseconds >> 4, 0x10, 0xFFFF);
            return new byte[] {
                    (byte) (edgeModeRegister(settings) | GAIN_REGISTER_VALUES[settings.gainIndex]),
                    (byte) ((exposureValue >> 8) & 0xFF),
                    (byte) (exposureValue & 0xFF),
                    (byte) (EDGE_RATIO_VALUES[settings.edgeRatioIndex] | (settings.invertOutput ? 0x08 : 0x00) | VOLTAGE_REFERENCE_VALUES[settings.voltageReferenceIndex]),
                    (byte) (ZERO_POINT_VALUES[settings.zeroPointIndex] | toVoltageOutRegister(settings.voltageOutMillivolts)),
            };
        }

        /**
         * Edge half of camera register 1 (M64282FP register 1: N | VH1 | VH0).
         * The datasheet VH table is 00=no edge, 01=horizontal, 10=vertical,
         * 11=2-D, but its edge extraction/enhancement modes (d) and (f) all
         * require the N bit, so "no edge" is encoded as N=0 with the 2-D
         * selection — the only non-2D byte FlashGBX ever writes (0x24 with
         * gain 4). VH=00 and VH=01 with N=1 return persistent all-white
         * frames on tested hardware (GBFlash + GB Camera, exposures 560 us
         * to 5.01 ms), while VH=10 and VH=11 render normally.
         */
        private static int edgeModeRegister(LiveCameraSettings settings) {
            if (settings.edgeOperation == MAX_EDGE_OPERATION_INDEX) {
                return EDGE_OPERATION_VALUES[0];
            }
            return (settings.edgeExclusive ? 0x80 : 0x00) | EDGE_OPERATION_VALUES[settings.edgeOperation];
        }

        public byte[] createDitherPatternRegisters() {
            LiveCameraSettings settings = constrain();
            int[] ranges = settings.ditherHighLight ? DITHER_HIGH_LIGHT_VALUES[settings.contrastLevel - 1] : DITHER_LOW_LIGHT_VALUES[settings.contrastLevel - 1];
            int[][] bases = new int[][] {createDitherBaseValues(ranges[0], ranges[1]), createDitherBaseValues(ranges[1], ranges[2]), createDitherBaseValues(ranges[2], ranges[3])};
            int[] lowPattern = DITHER_PATTERN_MATRICES[settings.ditherPattern];
            int[] middlePattern = settings.ditherPattern == 9 ? DITHER_PATTERN_MIX_MIDDLE : lowPattern;
            int[] highPattern = settings.ditherPattern == 9 ? DITHER_PATTERN_MIX_HIGH : lowPattern;
            byte[] registers = new byte[48];
            for (int index = 0; index < 16; index++) {
                int outputOffset = index * 3;
                registers[outputOffset] = (byte) bases[0][lowPattern[index]];
                registers[outputOffset + 1] = (byte) bases[1][middlePattern[index]];
                registers[outputOffset + 2] = (byte) bases[2][highPattern[index]];
            }
            return registers;
        }

        public LiveCameraSettings withExposure(int exposureMicroseconds) {
            return new LiveCameraSettings(exposureMicroseconds, gainIndex, voltageOutMillivolts, edgeOperation, edgeExclusive, edgeRatioIndex, voltageReferenceIndex, zeroPointIndex, invertOutput, contrastLevel, ditherPattern, ditherHighLight).constrain();
        }

        public LiveCameraSettings withDitherPattern(int pattern) {
            return new LiveCameraSettings(exposureMicroseconds, gainIndex, voltageOutMillivolts, edgeOperation, edgeExclusive, edgeRatioIndex, voltageReferenceIndex, zeroPointIndex, invertOutput, contrastLevel, pattern, ditherHighLight).constrain();
        }

        public LiveCameraSettings withEdgeOperation(int edge) {
            return new LiveCameraSettings(exposureMicroseconds, gainIndex, voltageOutMillivolts, edge, edgeExclusive, edgeRatioIndex, voltageReferenceIndex, zeroPointIndex, invertOutput, contrastLevel, ditherPattern, ditherHighLight).constrain();
        }

        public LiveCameraSettings withExposureBand(int voltageOutMillivolts, int gainIndex) {
            return new LiveCameraSettings(exposureMicroseconds, gainIndex, voltageOutMillivolts, 0, true, edgeRatioIndex, voltageReferenceIndex, zeroPointIndex, invertOutput, contrastLevel, ditherPattern, ditherHighLight).constrain();
        }

        public LiveCameraSettings withTwoDimensionalEdge() {
            return new LiveCameraSettings(exposureMicroseconds, gainIndex, voltageOutMillivolts, 0, true, edgeRatioIndex, voltageReferenceIndex, zeroPointIndex, invertOutput, contrastLevel, ditherPattern, ditherHighLight).constrain();
        }

        public String summary() {
            LiveCameraSettings settings = constrain();
            return "exposure " + LiveExposureFormat.format(settings.exposureMicroseconds) + ", gain " + GAIN_LABELS[settings.gainIndex]
                    + ", voltage " + settings.voltageOutMillivolts + " mV, edge " + EDGE_LABELS[settings.edgeOperation]
                    + ", contrast " + settings.contrastLevel + ", dither " + DITHER_LABELS[settings.ditherPattern]
                    + (settings.ditherHighLight ? " high" : " low");
        }
    }

    public interface LiveCameraSettingsController {
        LiveCameraSettings getSettings();
        LivePalette getPalette();
        LiveEffect getEffect();
        boolean isAutomaticAdjustmentEnabled();

        /**
         * Tile window (inclusive bounds of a 16x14 tile grid) the auto
         * exposure meters when the user moved the spot circle in the live
         * preview. Null = whole frame, the default lighting.
         */
        default LiveMeteringWindow getMeteringWindow() {
            return null;
        }

        /**
         * Whether the live preview publishes the exposure overlay data — the
         * polarity-normalized 4-tone histogram and the clipped tile counts of
         * each preview frame, for the future zebra/histogram overlay. The
         * default is false: the current UI never asks for it, a later UI wave
         * overrides this to enable the overlay. When enabled, the analysis
         * runs on the preview worker thread, never on the capture thread.
         */
        default boolean isExposureOverlayDataEnabled() {
            return false;
        }

        void onAutomaticSettings(LiveCameraSettings settings);
    }

    /**
     * Inclusive tile window of the live frame the auto exposure meters:
     * 16 columns x 14 rows of 8x8 pixel tiles. Built from the position of
     * the spot-metering circle by the live preview.
     */
    public static final class LiveMeteringWindow {
        public final int firstColumn;
        public final int lastColumn;
        public final int firstRow;
        public final int lastRow;

        public LiveMeteringWindow(int firstColumn, int lastColumn, int firstRow, int lastRow) {
            this.firstColumn = Math.max(0, Math.min(15, firstColumn));
            this.lastColumn = Math.max(0, Math.min(15, lastColumn));
            this.firstRow = Math.max(0, Math.min(13, firstRow));
            this.lastRow = Math.max(0, Math.min(13, lastRow));
        }

        LiveAutoExposure.TileWindow toTileWindow() {
            return new LiveAutoExposure.TileWindow(firstColumn, lastColumn, firstRow, lastRow);
        }
    }

    public static final class LivePalette {
        public final String id;
        private final int[] colors;

        public LivePalette(String id, int[] colors) {
            if (id == null || colors == null || colors.length != 4) {
                throw new IllegalArgumentException("A live palette must have an ID and four colors");
            }
            this.id = id;
            this.colors = Arrays.copyOf(colors, colors.length);
        }

        public int[] getColors() {
            return Arrays.copyOf(colors, colors.length);
        }
    }

    public interface LiveCameraProgressListener {
        void onProgress(LiveCameraProgress progress);
        void onStopped();
    }

    public static String getGainLabel(int gainIndex) {
        return GAIN_LABELS[constrainValue(gainIndex, 0, MAX_GAIN_INDEX)];
    }

    public static String getEdgeLabel(int edgeOperation) {
        return EDGE_LABELS[constrainValue(edgeOperation, 0, MAX_EDGE_OPERATION_INDEX)];
    }

    public static String getDitherLabel(int ditherPattern) {
        return DITHER_LABELS[constrainValue(ditherPattern, 0, MAX_DITHER_PATTERN_INDEX)];
    }

    public static int snapExposureToGbPhotoValue(int exposureMicroseconds) {
        int constrained = constrainValue(exposureMicroseconds, MIN_EXPOSURE_MICROSECONDS, MAX_EXPOSURE_MICROSECONDS);
        int nearest = GB_PHOTO_EXPOSURE_MICROSECONDS[0];
        int nearestDistance = Math.abs(constrained - nearest);
        for (int index = 1; index < GB_PHOTO_EXPOSURE_MICROSECONDS.length; index++) {
            int candidate = GB_PHOTO_EXPOSURE_MICROSECONDS[index];
            int distance = Math.abs(constrained - candidate);
            if (distance < nearestDistance) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    public static int getGbPhotoExposureIndex(int exposureMicroseconds) {
        int snapped = snapExposureToGbPhotoValue(exposureMicroseconds);
        for (int index = 0; index < GB_PHOTO_EXPOSURE_MICROSECONDS.length; index++) {
            if (GB_PHOTO_EXPOSURE_MICROSECONDS[index] == snapped) {
                return index;
            }
        }
        return 0;
    }

    public static boolean readFirmwareInfo(SerialLink port) {
        forgetDeviceSession(port);
        try {
            if (port == null || !port.isOpen()) {
                throw new IOException("Cannot query firmware: serial port is not open");
            }
            SerialLink.SerialIdentity usbDevice = port.identity();
            int vendorId = usbDevice == null ? -1 : usbDevice.vendorId;
            int productId = usbDevice == null ? -1 : usbDevice.productId;
            int probeBaudRate = firmwareProbeBaudRate(vendorId, productId);
            port.setParameters(probeBaudRate, 8, SerialLink.STOPBITS_1, SerialLink.PARITY_NONE);
            if (ReaderProtocols.forProbe(vendorId, productId) instanceof EpilogueOperatorProtocol) {
                identifyEpilogueOperator(port, vendorId, productId, probeBaudRate);
                return true;
            }
            if (ReaderProtocols.forProbe(vendorId, productId).needsJoeyHandshake()) {
                prepareJoeyJr(port);
            }
            FirmwareProbeResult probe = queryFirmwarePayloadWithBaudFallback(port, probeBaudRate);
            FirmwareMetadata metadata = decodeFirmwareMetadata(probe.payload);
            DeviceSession session = configureDeviceSession(metadata, port);
            rememberDeviceSession(port, session);
            configureCameraSerialBaudRate(port, session, probe.baudRate);
            configureGbxRwAckTransport(port, session);
                int activeBaudRate = Math.max(probe.baudRate, session.cameraClockProfile.serialBaudRate);
                DiagnosticSession.setReaderFirmware(session.firmwareVersion, session.firmwareSignature,
                    session.firmwarePcbVersion, session.deviceName, session.cameraClockProfile.name(),
                    session.cameraCompatibilityIssue, session.powerControlSupport,
                    metadata.bootloaderResetStatus, probe.baudRate, activeBaudRate);
                telemetryReaderConnected(vendorId, productId, session.protocol.id(),
                        session.firmwareVersion, session.firmwareSignature, session.firmwarePcbVersion,
                        session.deviceName, session.cameraClockProfile.name(),
                        session.cameraCompatibilityIssue, session.powerControlSupport,
                        probe.baudRate, activeBaudRate, isSimulatedLink(port));
            diagnostic(Log.INFO, "Firmware", "version=" + session.firmwareVersion + ", device=\""
                    + session.deviceName + "\", signature=" + session.firmwareSignature
                    + ", pcbVersion=" + session.firmwarePcbVersion
                    + ", cameraProfile=" + session.cameraClockProfile.name()
                    + ", cameraSupport=" + (session.cameraCompatibilityIssue == null
                    ? "available" : session.cameraCompatibilityIssue)
                    + ", powerControl=" + session.powerControlSupport
                    + ", bootloaderReset=" + metadata.bootloaderResetStatus
                    + ", protocol=" + session.protocol.id(), null);
            return true;
        } catch (Exception e) {
            forgetDeviceSession(port);
            diagnostic(Log.ERROR, "Firmware", "Firmware query failed; no GBxCart operation will continue", e);
            return false;
        }
    }

    /**
     * Telemetry hook, called once per successful reader identification
     * (both call sites of {@link DiagnosticSession#setReaderFirmware}).
     * Feeds the DEVICE_COMPATIBILITY.md matrix with field data. No-op
     * unless the user opted in.
     */
    private static void telemetryReaderConnected(int vendorId, int productId, String protocolId,
                                                 int firmwareVersion, char firmwareSignature,
                                                 int pcbVersion, String deviceName,
                                                 String cameraProfile, String cameraIssue,
                                                 boolean powerControl, int probeBaudRate,
                                                 int activeBaudRate, boolean simulated) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("simulated", simulated);
            payload.put("vid", String.format(Locale.ROOT, "%04X", vendorId & 0xFFFF));
            payload.put("pid", String.format(Locale.ROOT, "%04X", productId & 0xFFFF));
            payload.put("protocol", protocolId);
            payload.put("firmware_version", firmwareVersion);
            if (firmwareSignature != 0) {
                payload.put("signature", String.valueOf(firmwareSignature));
            }
            payload.put("pcb_version", pcbVersion);
            payload.put("device_name", deviceName);
            payload.put("camera_profile", cameraProfile);
            if (cameraIssue != null) {
                payload.put("camera_issue", cameraIssue);
            }
            payload.put("power_control", powerControl);
            payload.put("probe_baud", probeBaudRate);
            payload.put("active_baud", activeBaudRate);
        } catch (JSONException ignored) {
            return;
        }
        Telemetry.record("reader_connected", payload);
    }

    static int firmwareProbeBaudRate(int vendorId, int productId) {
        return ReaderProtocols.probeBaudRateFor(vendorId, productId);
    }

    /**
     * Epilogue GB Operator identification. The reader does not answer QUERY_FW_INFO:
     * it speaks the official Operator SDK protocol (framed packets, see
     * {@link EpilogueOperatorCommands}), so identification is PING + GET_INFO at a
     * fixed 115200 baud. Protocol facts are documented (operator-sdk-js source);
     * the behaviour on physical hardware is not verified yet.
     */
    private static void identifyEpilogueOperator(SerialLink port, int vendorId, int productId,
                                                 int probeBaudRate) throws IOException {
        EpilogueOperatorProtocol protocol = new EpilogueOperatorProtocol();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(port);
        try {
            EpilogueOperatorCommands.DeviceInfo info = commands.identify();
            String deviceName = info.deviceId == 0
                    ? "GB Operator" : "Operator (device id " + info.deviceId + ")";
            int firmwareVersion = EpilogueOperatorProtocol.encodeFirmwareVersion(
                    info.appVersion[0], info.appVersion[1], info.appVersion[2]);
            String cameraIssue = protocol.liveCameraIssue(firmwareVersion, '\0', 0,
                    CameraClockProfile.EPILOGUE_OPERATOR);
            if (cameraIssue == null
                    && !(info.has(EpilogueOperatorCommands.OP_CAMERA_START)
                    && info.has(EpilogueOperatorCommands.OP_CAMERA_CAPTURE)
                    && info.has(EpilogueOperatorCommands.OP_CAMERA_STOP))) {
                cameraIssue = "Operator firmware does not expose the SDK camera commands (capabilities 0x"
                        + String.format(Locale.ROOT, "%08X", info.capabilities) + ")";
            }
            DeviceSession session = new DeviceSession(firmwareVersion, '\0', info.boardRevision,
                    deviceName, false, false, protocol, CameraClockProfile.EPILOGUE_OPERATOR,
                    cameraIssue);
            rememberDeviceSession(port, session);
            DiagnosticSession.setReaderFirmware(firmwareVersion, '\0', info.boardRevision,
                    deviceName, CameraClockProfile.EPILOGUE_OPERATOR.name(), cameraIssue,
                    false, "unknown", probeBaudRate, probeBaudRate);
            telemetryReaderConnected(vendorId, productId, protocol.id(),
                    firmwareVersion, '\0', info.boardRevision, deviceName,
                    CameraClockProfile.EPILOGUE_OPERATOR.name(), cameraIssue, false,
                    probeBaudRate, probeBaudRate, false);
            diagnostic(Log.INFO, "Firmware", "Epilogue Operator identified: app="
                    + info.appVersionString() + ", sys=" + info.sysVersion[0] + "."
                    + info.sysVersion[1] + "." + info.sysVersion[2]
                    + ", sdkProtocol=" + info.protocolVersion + ", board=" + info.boardRevision
                    + ", serial=" + info.serial + ", capabilities=0x"
                    + String.format(Locale.ROOT, "%08X", info.capabilities)
                    + ", cameraSupport=" + (cameraIssue == null ? "available" : cameraIssue), null);
        } catch (Exception e) {
            forgetDeviceSession(port);
            diagnostic(Log.ERROR, "Firmware", "GB Operator identification failed", e);
            throw (e instanceof IOException)
                    ? (IOException) e
                    : new IOException("GB Operator identification failed", e);
        }
    }

    private static FirmwareProbeResult queryFirmwarePayloadWithBaudFallback(SerialLink port,
                                                                             int initialBaudRate)
            throws Exception {
        try {
            synchronizeCh34xReader(port);
            return new FirmwareProbeResult(queryFirmwarePayloadAtCurrentBaud(port),
                    initialBaudRate);
        } catch (Exception normalBaudError) {
            for (int fallbackBaudRate : fallbackProbeBaudRates(port, initialBaudRate)) {
                diagnostic(Log.WARN, "Firmware", "Retrying firmware probe at " + fallbackBaudRate + " baud", normalBaudError);
                try {
                    port.setParameters(fallbackBaudRate, 8,
                            SerialLink.STOPBITS_1, SerialLink.PARITY_NONE);
                    synchronizeCh34xReader(port);
                    return new FirmwareProbeResult(queryFirmwarePayloadAtCurrentBaud(port),
                            fallbackBaudRate);
                } catch (Exception fallbackError) {
                    normalBaudError.addSuppressed(fallbackError);
                }
            }
            try {
                port.setParameters(GBxCartConstants.BAUDRATE, 8,
                        SerialLink.STOPBITS_1, SerialLink.PARITY_NONE);
            } catch (Exception restoreError) {
                normalBaudError.addSuppressed(restoreError);
            }
            throw normalBaudError;
        }
    }

    /**
     * CH340 readers answer at different bauds depending on the firmware: GBxCart RW at
     * 1.5 Mbaud, GBFlash at 2 Mbaud (FlashGBX hw_GBFlash.Initialize connects with
     * max_baud=2000000, firmware query included), so every known fallback is tried.
     */
    private static List<Integer> fallbackProbeBaudRates(SerialLink port, int initialBaudRate) {
        List<Integer> rates = new ArrayList<>();
        int fastBaudRate = fastProbeBaudRate(port);
        if (fastBaudRate > 0 && fastBaudRate != initialBaudRate) rates.add(fastBaudRate);
        if (isCh34xReader(port)
                && GBxCartConstants.LK_CDC_FAST_BAUDRATE != initialBaudRate
                && !rates.contains(GBxCartConstants.LK_CDC_FAST_BAUDRATE)) {
            rates.add(GBxCartConstants.LK_CDC_FAST_BAUDRATE);
        }
        return rates;
    }

    private static boolean isCh34xReader(SerialLink port) {
        SerialLink.SerialIdentity device = port == null ? null : port.identity();
        return device != null && ReaderProtocols.isCh34x(device.vendorId, device.productId);
    }

    private static int fastProbeBaudRate(SerialLink port) {
        SerialLink.SerialIdentity device = port == null ? null : port.identity();
        if (device == null) return -1;
        // Resolved for any known device, not just CH34x readers: a CDC GBFlash
        // (16C0:27DD) also has a documented fast baud (2 Mbaud, FlashGBX
        // hw_GBFlash.Initialize max_baud=2000000, firmware query included),
        // and the CH34x-gated list below could never reach it - every other
        // protocol's fastBaudRate() is -1, so this adds nothing for them.
        return ReaderProtocols.forProbe(device.vendorId, device.productId).fastBaudRate();
    }

    private static void synchronizeCh34xReader(SerialLink port) throws Exception {
        if (!isCh34xReader(port)) return;
        DeviceSession session = deviceSessionForPort(port);
        if (session != null) session.ackState.setEnabled(false);
        byte[] synchronization = {
                (byte) 0xFF, 0x18, (byte) 0xFF, 0x18, (byte) 0xFF, 0x18
        };
        try {
            port.purgeHwBuffers(true, true);
        } catch (UnsupportedOperationException ignored) {
        }
        port.write(synchronization, TIMEOUT);
        Thread.sleep(200L);
        purgeRawInput(port);
        diagnostic(Log.DEBUG, "Firmware", "Synchronized CH34x serial framing", null);
    }

    private static byte[] queryFirmwarePayloadAtCurrentBaud(SerialLink port) throws Exception {
        Integer commandValue = GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO");
        byte[] command = new byte[]{(byte) (commandValue & 0xFF)};
        diagnostic(Log.INFO, "Firmware", "TX query 0x"
                + String.format(Locale.ROOT, "%02X", command[0] & 0xFF), null);
        purgeInput(port);
        writeToDevice(port, command, TIMEOUT);

        ByteArrayOutputStream response = new ByteArrayOutputStream();
        long deadline = System.currentTimeMillis() + TIMEOUT;
        while (System.currentTimeMillis() < deadline) {
            byte[] chunk = new byte[64];
            int chunkLength = port.read(chunk,
                    Math.max(1, (int) (deadline - System.currentTimeMillis())));
            if (chunkLength <= 0) {
                continue;
            }
            diagnostic(Log.DEBUG, "Firmware", "RX chunk " + chunkLength + " byte(s): "
                    + bytesToHex(chunk, chunkLength), null);
            response.write(chunk, 0, chunkLength);
            byte[] partial = response.toByteArray();
            if (partial.length >= 4) {
                int partialFirmware = ((partial[2] & 0xFF) << 8) | (partial[3] & 0xFF);
                if (partialFirmware < 12) {
                    break;
                }
                if (partial.length >= 10) {
                    int expectedLength = 12 + (partial[9] & 0xFF);
                    if (partial.length >= expectedLength) {
                        break;
                    }
                }
            }
        }
        byte[] payload = normalizeFirmwarePayload(response.toByteArray());
        if (payload.length < 4) {
            throw new IOException("Firmware query returned " + payload.length
                    + " payload byte(s), expected at least 4");
        }
        diagnostic(Log.INFO, "Firmware", "RX payload " + payload.length
                + " byte(s): " + bytesToHex(payload, payload.length), null);
        return payload;
    }

    private static FirmwareMetadata decodeFirmwareMetadata(byte[] data) throws IOException {
        int firmware = ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        if (firmware > 999) {
            throw new IOException("Invalid firmware value " + firmware + " from bytes 2-3");
        }

        char signature = data.length > 1 ? (char) (data[1] & 0xFF) : 0;
        int pcbVersion = data.length > 4 ? data[4] & 0xFF : -1;
        String deviceName = "GBxCart RW";
        boolean powerControlSupport = firmware >= 2;
        boolean bootloaderResetSupport = false;
        String bootloaderResetStatus = "false";
        if (firmware >= 12) {
            if (data.length >= 10) {
                int nameLength = data[9] & 0xFF;
                int flagsIndex = 10 + nameLength;
                int expectedLength = 12 + nameLength;
                String powerFlag = data.length > flagsIndex
                        ? String.format(Locale.ROOT, "0x%02X", data[flagsIndex] & 0xFF) : "missing";
                String bootloaderFlag = data.length > flagsIndex + 1
                        ? String.format(Locale.ROOT, "0x%02X", data[flagsIndex + 1] & 0xFF) : "missing";
                diagnostic(Log.INFO, "Firmware", "Capability response " + data.length + "/"
                        + expectedLength + " byte(s): powerControl=" + powerFlag
                        + ", bootloaderReset=" + bootloaderFlag, null);
            }
            FirmwareInfoResponse info = FirmwareInfoResponse.parse(data);
            deviceName = info.deviceName;
            powerControlSupport = info.powerControlSupport;
            bootloaderResetSupport = info.bootloaderResetSupport;
            if (!info.bootloaderResetFlagPresent) {
                diagnostic(Log.WARN, "Firmware", "Firmware response omitted the bootloader-reset capability flag; capability is unknown", null);
                bootloaderResetStatus = "unknown";
            } else {
                bootloaderResetStatus = Boolean.toString(info.bootloaderResetSupport);
            }
        }
        return new FirmwareMetadata(firmware, signature, pcbVersion, deviceName,
                powerControlSupport, bootloaderResetSupport, bootloaderResetStatus);
    }

    private static DeviceSession configureDeviceSession(FirmwareMetadata metadata, SerialLink port) {
        SerialLink.SerialIdentity usbDevice = port.identity();
        int vendorId = usbDevice == null ? -1 : usbDevice.vendorId;
        int productId = usbDevice == null ? -1 : usbDevice.productId;
        String usbProduct = usbDevice == null ? null : usbDevice.productName;
        ReaderProtocol protocol = ReaderProtocols.resolve(vendorId, productId, usbProduct,
                metadata.deviceName);
        CameraClockProfile profile = protocol.clockProfile(metadata.deviceName,
                metadata.pcbVersion, vendorId, productId, usbProduct);
        String compatibilityIssue = protocol.liveCameraIssue(metadata.firmwareVersion,
                metadata.signature, metadata.pcbVersion, profile);
        return new DeviceSession(metadata.firmwareVersion, metadata.signature, metadata.pcbVersion,
                metadata.deviceName, metadata.powerControlSupport, metadata.bootloaderResetSupport,
                protocol, profile, compatibilityIssue);
    }

    private static void configureCameraSerialBaudRate(SerialLink port, DeviceSession session,
                                                      int currentBaudRate) throws IOException {
        int targetBaudRate = session.protocol.fastBaudRate();
        int command = session.protocol.fastBaudSwitchCommand();
        if (targetBaudRate <= 0 || targetBaudRate <= currentBaudRate) {
            return;
        }
        if (command >= 0) {
            writeToDevice(port, new byte[] {(byte) command}, TIMEOUT);
        }
        try {
            port.setParameters(targetBaudRate, 8,
                    SerialLink.STOPBITS_1, SerialLink.PARITY_NONE);
        } catch (Exception e) {
            throw new IOException("Could not switch " + session.deviceName + " to "
                    + targetBaudRate + " baud", e);
        }
        diagnostic(Log.INFO, "Firmware", "Serial baud rate switched to "
                + targetBaudRate + " for " + session.deviceName, null);
    }

    private static void configureGbxRwAckTransport(SerialLink port, DeviceSession session)
            throws IOException {
        if (!isCh34xReader(port)
                || !session.protocol.supportsAckTransport(session.firmwareVersion,
                        session.firmwareSignature, session.firmwarePcbVersion)) {
            return;
        }
        try {
            purgeRawInput(port);
            writeRawToDevice(port, new byte[] {'~', 0}, TIMEOUT);
            byte[] response = new byte[1];
            int responseLength = port.read(response, 200);
            boolean supported = responseLength == 1 && (response[0] & 0xFF) == 0x06;
            session.ackState.setSupported(supported);
            if (!supported) {
                diagnostic(Log.WARN, "Firmware", "GBxCart RW ACK transport is not supported; using raw transport", null);
                purgeRawInput(port);
                return;
            }
            try {
                setGbxRwAckMode(port, session, true);
            } catch (IOException error) {
                diagnostic(Log.WARN, "Firmware", "Retrying GBxCart RW ACK negotiation after synchronization", error);
                synchronizeCh34xReader(port);
                setGbxRwAckMode(port, session, true);
            }
            diagnostic(Log.INFO, "Firmware", "GBxCart RW 64-byte ACK transport enabled", null);
        } catch (IOException error) {
            session.ackState.setSupported(false);
            session.ackState.setEnabled(false);
            throw new IOException("Could not establish GBxCart RW ACK transport", error);
        } catch (Exception error) {
            session.ackState.setSupported(false);
            session.ackState.setEnabled(false);
            throw new IOException("Could not synchronize GBxCart RW ACK transport", error);
        }
    }

    private static void setGbxRwAckMode(SerialLink port, DeviceSession session, boolean enabled)
            throws IOException {
        if (!session.ackState.isSupported()) return;
        boolean wasEnabled = session.ackState.isEnabled();
        if (wasEnabled == enabled) return;
        session.ackState.setEnabled(false);
        writeRawToDevice(port, new byte[] {'~', (byte) (enabled ? 1 : 0)}, TIMEOUT);
        byte[] response = readRawExact(port, 1, TIMEOUT);
        if ((response[0] & 0xFF) != 0x06) {
            throw new IOException("GBxCart RW ACK mode negotiation failed");
        }
        session.ackState.setEnabled(enabled);
    }

    private static final class FirmwareMetadata {
        final int firmwareVersion;
        final char signature;
        final int pcbVersion;
        final String deviceName;
        final boolean powerControlSupport;
        final boolean bootloaderResetSupport;
        final String bootloaderResetStatus;

        FirmwareMetadata(int firmwareVersion, char signature, int pcbVersion, String deviceName,
                         boolean powerControlSupport, boolean bootloaderResetSupport,
                         String bootloaderResetStatus) {
            this.firmwareVersion = firmwareVersion;
            this.signature = signature;
            this.pcbVersion = pcbVersion;
            this.deviceName = deviceName;
            this.powerControlSupport = powerControlSupport;
            this.bootloaderResetSupport = bootloaderResetSupport;
            this.bootloaderResetStatus = bootloaderResetStatus;
        }
    }

    private static final class FirmwareProbeResult {
        final byte[] payload;
        final int baudRate;

        FirmwareProbeResult(byte[] payload, int baudRate) {
            this.payload = payload;
            this.baudRate = baudRate;
        }
    }

    private static void prepareJoeyJr(SerialLink port) throws Exception {
        SerialLink.SerialIdentity device = port.identity();
        if (device == null) {
            return;
        }
        if (!ReaderProtocols.forProbe(device.vendorId, device.productId).needsJoeyHandshake()) {
            return;
        }

        diagnostic(Log.INFO, "Firmware", "Enabling Joey Jr LK firmware mode", null);
        purgeInput(port);
        writeToDevice(port, new byte[]{0x55, (byte) 0xAA}, TIMEOUT);
        delay(10);
        byte[] response = new byte[64];
        int responseLength = port.read(response, 100);
        if (responseLength <= 0) {
            throw new IOException("Joey Jr did not respond to firmware-mode detection");
        }

        String deviceId = new String(response, 0, responseLength, StandardCharsets.ISO_8859_1);
        if (!deviceId.contains("Joey")) {
            throw new IOException("Connected device did not identify itself as a Joey Jr");
        }
        if (!deviceId.contains("FW L")) {
            throw new IOException("Joey Jr is not running LK firmware");
        }
        if (response[0] == 0) {
            writeToDevice(port, new byte[]{'L', 'K'}, TIMEOUT);
            byte[] acknowledgement = new byte[1];
            if (port.read(acknowledgement, TIMEOUT) != 1
                    || (acknowledgement[0] & 0xFF) != 0xFF) {
                throw new IOException("Joey Jr failed to enter LK firmware mode");
            }
        }
    }

    private static void writeToDevice(SerialLink port, byte[] data, int timeout) throws IOException {
        SerialLink.SerialIdentity device = port.identity();
        DeviceSession session = deviceSessionForPort(port);
        if (session != null && session.ackState.isEnabled()) {
            port.write(escapeGbxRwAckPayload(data), timeout);
            return;
        }
        boolean splitAt64 = session != null
                ? session.protocol.splitWritesAt64ByteBoundary()
                : device != null && ReaderProtocols.forProbe(device.vendorId,
                        device.productId).splitWritesAt64ByteBoundary();
        if (splitAt64 && data.length > 1 && data.length % 64 == 0) {
            port.write(Arrays.copyOf(data, data.length - 1), timeout);
            port.write(new byte[]{data[data.length - 1]}, timeout);
        } else {
            port.write(data, timeout);
        }
    }

    static byte[] escapeGbxRwAckPayload(byte[] data) {
        ByteArrayOutputStream escaped = new ByteArrayOutputStream(data.length);
        for (byte value : data) {
            escaped.write(value & 0xFF);
            if ((value & 0xFF) == 0xFF) escaped.write(0xFF);
        }
        return escaped.toByteArray();
    }

    private static void writeRawToDevice(SerialLink port, byte[] data, int timeout) throws IOException {
        port.write(data, timeout);
    }

    private static int readFromDevice(SerialLink port, byte[] buffer, int timeout) throws Exception {
        DeviceSession session = deviceSessionForPort(port);
        if (session == null || !session.ackState.isEnabled()) {
            return port.read(buffer, timeout);
        }
        int limit = session.ackState.readLimit(buffer.length);
        if (limit <= 0) {
            throw new IOException("GBxCart RW ACK read window was not advanced");
        }
        byte[] chunk = new byte[limit];
        int read = port.read(chunk, timeout);
        if (read <= 0) return read;
        System.arraycopy(chunk, 0, buffer, 0, read);
        int sequence = session.ackState.recordRead(read);
        if (sequence >= 0) {
            writeRawToDevice(port, new byte[] {(byte) 0xFF, 0x06, (byte) sequence}, timeout);
        }
        return read;
    }

    private static byte[] readRawExact(SerialLink port, int length, int timeout) throws IOException {
        byte[] output = new byte[length];
        int offset = 0;
        long deadline = System.currentTimeMillis() + timeout;
        while (offset < length) {
            if (System.currentTimeMillis() >= deadline) {
                throw new IOException("Timed out reading " + length + " raw GBxCart byte(s); received " + offset);
            }
            byte[] chunk = new byte[length - offset];
            int read = port.read(chunk,
                    Math.max(1, (int) (deadline - System.currentTimeMillis())));
            if (read > 0) {
                System.arraycopy(chunk, 0, output, offset, read);
                offset += read;
            }
        }
        return output;
    }

    private static void purgeRawInput(SerialLink port) throws IOException {
        try {
            port.purgeHwBuffers(false, true);
        } catch (UnsupportedOperationException ignored) {
            byte[] discard = new byte[64];
            long deadline = System.currentTimeMillis() + 50;
            while (System.currentTimeMillis() < deadline && port.read(discard, 5) > 0) {
                deadline = System.currentTimeMillis() + 5;
            }
        }
    }

    private static byte[] normalizeFirmwarePayload(byte[] payload) {
        int offset = FirmwareInfoResponse.findPayloadOffset(payload);
        if (offset > 0) {
            diagnostic(Log.DEBUG, "Firmware", "Skipped " + offset
                    + " leading CH34x padding byte(s): " + bytesToHex(payload, offset), null);
        }
        return Arrays.copyOfRange(payload, offset, payload.length);
    }

    private static boolean waitForAck(SerialLink port) {
        byte[] ack = new byte[64];
        long deadline = System.currentTimeMillis() + TIMEOUT;
        int received = 0;
        boolean transportLogs = Log.isLoggable(TAG, Log.DEBUG) && !isSimulatedLink(port);
        try {
            if (transportLogs) {
                diagnostic(Log.DEBUG, "ACK", "Waiting for 0x01 or 0x03 (timeout=" + TIMEOUT + "ms)", null);
            }
            while (System.currentTimeMillis() < deadline) {
                int remaining = Math.max(1, (int) (deadline - System.currentTimeMillis()));
                int len = readFromDevice(port, ack, remaining);
                if (len > 0) {
                    received += len;
                    if (transportLogs) {
                        diagnostic(Log.DEBUG, "ACK", "RX packet " + bytesToHex(ack, len), null);
                    }
                    for (int index = 0; index < len; index++) {
                        int value = ack[index] & 0xFF;
                        if (value == 0x01 || value == 0x03) {
                            if (transportLogs) {
                                diagnostic(Log.DEBUG, "ACK", "Valid ACK 0x"
                                        + String.format(Locale.ROOT, "%02X", value) + " at byte " + index, null);
                            }
                            return true;
                        }
                    }
                } else if (System.currentTimeMillis() < deadline) {
                    Thread.sleep(Math.min(10, remaining));
                }
            }
            diagnostic(Log.ERROR, "ACK", received == 0 ? "Timeout: no ACK received"
                    : "No valid ACK in " + received + " received byte(s)", null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            diagnostic(Log.ERROR, "ACK", "Interrupted while waiting for ACK", e);
        } catch (Exception e) {
            diagnostic(Log.ERROR, "ACK", "Failed while reading ACK", e);
        }
        return false;
    }

    private static void delay(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {}
    }

    public static boolean powerOff(SerialLink port, Context context) {
        return setPowerState(false, port);
    }

    public static boolean powerOn(SerialLink port, Context context) {
        return setPowerState(true, port);
    }

    private static boolean setPowerState(boolean enabled, SerialLink port) {
        String state = enabled ? "ON" : "OFF";
        DeviceSession session = null;
        boolean ackWasEnabled = false;
        boolean commandSucceeded = false;
        try {
            session = requireDeviceSession(port);
            ackWasEnabled = session.ackState.isEnabled();
            if (ackWasEnabled) setGbxRwAckMode(port, session, false);
            int firmwareVersion = session.firmwareVersion;
            boolean modern = firmwareVersion >= 12;
            if (modern && enabled) {
                // Mirrors FlashGBX LK_Device.CartPowerOn: ask the firmware whether the
                // cart is powered; only then (re)apply DMG mode and switch power on,
                // and verify the power state afterwards.
                diagnostic(Log.INFO, "Power", "Power ON (firmware=" + firmwareVersion + ")", null);
                int query = GBxCartConstants.DEVICE_CMD.get("QUERY_CART_PWR");
                diagnostic(Log.DEBUG, "Power", "TX 0x" + String.format(Locale.ROOT, "%02X", query & 0xFF), null);
                writeToDevice(port, new byte[]{(byte) query}, TIMEOUT);
                byte[] powerState = new byte[1];
                int powerRead = readFromDevice(port, powerState, TIMEOUT);
                if (powerRead == 1 && powerState[0] == 0) {
                    diagnostic(Log.INFO, "Power", "Cart power was off; re-applying DMG mode and powering on", null);
                    writeToDevice(port, new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("SET_MODE_DMG") & 0xFF)}, TIMEOUT);
                    if (!waitForAck(port)) {
                        throw new IOException("GBxCart did not acknowledge SET_MODE_DMG during power-on");
                    }
                    int on = GBxCartConstants.DEVICE_CMD.get("CART_PWR_ON");
                    diagnostic(Log.DEBUG, "Power", "TX 0x" + String.format(Locale.ROOT, "%02X", on & 0xFF), null);
                    writeToDevice(port, new byte[]{(byte) on}, TIMEOUT);
                    if (!waitForAck(port)) {
                        throw new IOException("GBxCart did not acknowledge CART_PWR_ON");
                    }
                }
                writeToDevice(port, new byte[]{(byte) query}, TIMEOUT);
                powerRead = readFromDevice(port, powerState, TIMEOUT);
                if (powerRead != 1 || powerState[0] != 1) {
                    throw new IOException("Cartridge power did not come on (QUERY_CART_PWR="
                            + (powerRead == 1 ? String.format(Locale.ROOT, "%02X", powerState[0] & 0xFF) : "no response") + ")");
                }
                commandSucceeded = true;
            } else {
                int command = GBxCartConstants.DEVICE_CMD.get(modern
                        ? (enabled ? "CART_PWR_ON" : "CART_PWR_OFF")
                        : (enabled ? "OFW_CART_PWR_ON" : "OFW_CART_PWR_OFF"));
                diagnostic(Log.INFO, "Power", "Power " + state + " (firmware=" + firmwareVersion + ")", null);
                diagnostic(Log.DEBUG, "Power", "TX 0x" + String.format(Locale.ROOT, "%02X", command & 0xFF), null);
                writeToDevice(port, new byte[]{(byte) command}, TIMEOUT);
                if (modern) {
                    commandSucceeded = waitForAck(port);
                } else {
                    commandSucceeded = true;
                }
            }
            if (firmwareVersion >= 2) {
                delay(200);
            }
        } catch (Exception e) {
            diagnostic(Log.ERROR, "Power", "Power " + state + " failed", e);
            commandSucceeded = false;
        }
        if (ackWasEnabled && session != null) {
            try {
                setGbxRwAckMode(port, session, true);
            } catch (IOException error) {
                session.ackState.setEnabled(false);
                diagnostic(Log.ERROR, "Firmware", "Could not restore GBxCart RW ACK transport after power change", error);
                return false;
            }
        }
        return commandSucceeded;
    }

    public static boolean setCartType(SerialLink port, Context context) {
        diagnostic(Log.INFO, "Mode", "Configuring DMG mode and 5V supply", null);
        try {
            int firmwareVersion = requireDeviceSession(port).firmwareVersion;
            int[] commands = new int[]{
                    GBxCartConstants.DEVICE_CMD.get("SET_MODE_DMG"),
                    GBxCartConstants.DEVICE_CMD.get("SET_VOLTAGE_5V")
            };
            for (int command : commands) {
                diagnostic(Log.DEBUG, "Mode", "TX 0x" + String.format(Locale.ROOT, "%02X", command & 0xFF), null);
                writeToDevice(port, new byte[]{(byte) command}, TIMEOUT);
                if (firmwareVersion >= 12 && !waitForAck(port)) {
                    return false;
                }
            }
            return setFwVariable("DMG_READ_METHOD", 1, port, context)
                    && setFwVariable("CART_MODE", 1, port, context);
        } catch (Exception e) {
            diagnostic(Log.ERROR, "Mode", "Cartridge mode configuration failed", e);
            return false;
        }
    }

    private static boolean setFwVariable(String key, int value, SerialLink port, Context context) {
        int firmwareVersion;
        try {
            firmwareVersion = requireDeviceSession(port).firmwareVersion;
        } catch (IOException e) {
            diagnostic(Log.ERROR, "Variable", "Firmware is not identified for this USB port", e);
            return false;
        }
        if (Log.isLoggable(TAG, Log.DEBUG) && !isSimulatedLink(port)) {
            diagnostic(Log.DEBUG, "Variable", "Set " + key + " = 0x" + String.format(Locale.ROOT, "%08X", value), null);
        }
        int size = 0;
        int keyInt = 0;
        boolean found = false;
        for (Map.Entry<String, int[]> entry : GBxCartConstants.DEVICE_VAR.entrySet()) {
            String k = entry.getKey();
            int[] v = entry.getValue();
            if (k.equals(key)) {
                found = true;
                if (v[0] == 8) {
                    size = 1;
                } else if (v[0] == 16) {
                    size = 2;
                } else if (v[0] == 32) {
                    size = 4;
                }
                keyInt = v[1];
                break;
            }
        }

        if (!found || size == 0) {
            diagnostic(Log.ERROR, "Variable", "Unknown variable or invalid width: " + key, null);
            return false;
        }

        int temp = GBxCartConstants.DEVICE_CMD.get("SET_VARIABLE");
        ByteBuffer bb = ByteBuffer.allocate(10);
        bb.order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) temp);
        bb.put((byte) size);
        bb.putInt(keyInt);
        bb.putInt(value);
        byte[] byteArray = bb.array();
        if (Log.isLoggable(TAG, Log.DEBUG) && !isSimulatedLink(port)) {
            diagnostic(Log.DEBUG, "Variable", "TX " + bytesToHex(byteArray, byteArray.length)
                    + " (key=0x" + String.format(Locale.ROOT, "%02X", keyInt) + ", bytes=" + size
                    + ", firmware=" + firmwareVersion + ")", null);
        }

        try {
            if (firmwareVersion < 0) {
                throw new IOException("Firmware version is unknown");
            }
            if (firmwareVersion < 12) {
                writeToDevice(port, byteArray, TIMEOUT);
                delay(10);
                return true;
            } else {
                writeToDevice(port, byteArray, TIMEOUT);
                if (!waitForAck(port)) {
                    diagnostic(Log.ERROR, "Variable", key + " was not acknowledged", null);
                    return false;
                }
                return true;
            }
        } catch (Exception e) {
            diagnostic(Log.ERROR, "Variable", "Failed to set " + key, e);
            return false;
        }
    }

    private static int getFwVariable(String key, SerialLink port) throws Exception {
        int firmwareVersion = requireDeviceSession(port).firmwareVersion;
        if (firmwareVersion < 10) return 0;
        int size = 0;
        int keyInt = 0;
        for (Map.Entry<String, int[]> entry : GBxCartConstants.DEVICE_VAR.entrySet()) {
            int[] definition = entry.getValue();
            if (entry.getKey().equals(key)) {
                size = definition[0] == 8 ? 1 : definition[0] == 16 ? 2 : definition[0] == 32 ? 4 : 0;
                keyInt = definition[1];
                break;
            }
        }
        if (size == 0) {
            throw new IOException("Unknown firmware variable or invalid width: " + key);
        }
        ByteBuffer command = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN);
        command.put((byte) (GBxCartConstants.DEVICE_CMD.get("GET_VARIABLE") & 0xFF));
        command.put((byte) size);
        command.putInt(keyInt);
        writeToDevice(port, command.array(), TIMEOUT);
        byte[] response = readExact(port, 4, TIMEOUT);
        int value = ByteBuffer.wrap(response).order(ByteOrder.BIG_ENDIAN).getInt();
        diagnostic(Log.DEBUG, "Variable", "Get " + key + " = 0x"
                + String.format(Locale.ROOT, "%08X", value), null);
        return value;
    }

    private static boolean CartRead_ROM(int length, SerialLink port, Context context) {
        int max_length = 64;
        if (length > max_length) {
            length = max_length;
        }
        int num = (int) Math.ceil((double) length / (double) max_length);
        byte[] commandByte = new byte[1];
        try {
            int firmwareVersion = requireDeviceSession(port).firmwareVersion;
            diagnostic(Log.INFO, "ROM", "Starting read command: length=" + length
                    + ", firmware=" + firmwareVersion, null);
            for (int i = 0; i < num; i++) {
                int command = GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ");
                commandByte[0] = (byte) command;
                diagnostic(Log.DEBUG, "ROM", "TX command 0x" + String.format(Locale.ROOT, "%02X", commandByte[0] & 0xFF), null);
                writeToDevice(port, commandByte, TIMEOUT);
            }
            diagnostic(Log.DEBUG, "ROM", "Read command accepted; payload follows directly for all supported firmware versions", null);
            return true;
        } catch (Exception e) {
            diagnostic(Log.ERROR, "ROM", "Failed to send read command", e);
            return false;
        }
    }

    public static String ReadRomName(SerialLink port, Context context) {
        diagnostic(Log.INFO, "ROM Name", "Starting 16-byte cartridge title read at 0x0134", null);
        try {
            String maskedTitleCandidate = null;
            for (int readMethod = 0; readMethod <= 2; readMethod++) {
                for (int csPulse : new int[]{0, 1}) {
                    diagnostic(Log.INFO, "ROM Name", "Trying DMG read method " + readMethod
                            + (readMethod == 0 ? " (RD)" : readMethod == 1 ? " (A15)" : " (SlowA15)")
                            + ", CS pulse=" + csPulse, null);
                    if (!setFwVariable("DMG_READ_METHOD", readMethod, port, context)
                            || !setFwVariable("TRANSFER_SIZE", 0x40, port, context)
                            || !setFwVariable("DMG_ACCESS_MODE", 1, port, context)
                            || !writeCommandWithAck("DISABLE_PULLUPS", port, "ROM Name")
                            || !writeCommandWithAck("DMG_MBC_RESET", port, "ROM Name")
                            || !setFwVariable("DMG_READ_CS_PULSE", csPulse, port, context)
                            || !setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)
                            || !setFwVariable("ADDRESS", 0x100, port, context)) {
                        throw new IOException("Failed while configuring firmware variables");
                    }
                    purgeInput(port);
                    if (!CartRead_ROM(0x40, port, context)) {
                        throw new IOException("Failed to issue ROM header read command");
                    }
                    byte[] header = readExact(port, 0x40, TIMEOUT);
                    diagnostic(Log.INFO, "ROM Name", "Header at 0x0100 using method " + readMethod
                            + ", CS pulse=" + csPulse + ": " + bytesToHex(header, header.length), null);
                    byte[] data = Arrays.copyOfRange(header, 0x34, 0x44);
                    String romName = decodePrintableRomTitle(data);
                    if (romName != null) {
                        diagnostic(Log.INFO, "ROM Name", "Decoded title with method " + readMethod
                                + ", CS pulse=" + csPulse + ": \"" + romName + "\"", null);
                        return romName;
                    }
                    byte[] withoutStuckD7 = Arrays.copyOf(data, data.length);
                    for (int index = 0; index < withoutStuckD7.length; index++) {
                        withoutStuckD7[index] &= 0x7F;
                    }
                    String maskedTitle = decodePrintableRomTitle(withoutStuckD7);
                    if (maskedTitle != null) {
                        maskedTitleCandidate = maskedTitle;
                        diagnostic(Log.WARN, "ROM Name", "D7-stuck title detected with method " + readMethod
                                + ", CS pulse=" + csPulse + ": \"" + maskedTitle + "\"", null);
                    } else if (isAllZero(data)) {
                        diagnostic(Log.WARN, "ROM Name", "Method " + readMethod + ", CS pulse=" + csPulse
                                + " returned an all-zero title", null);
                    }
                }
            }
            if (maskedTitleCandidate != null) {
                diagnostic(Log.WARN, "ROM Name", "D7 remained stuck high in every read mode; using recovered title \""
                        + maskedTitleCandidate + "\" for identification", null);
                return maskedTitleCandidate;
            }
            throw new IOException("All DMG read methods and CS pulse modes returned an invalid cartridge header/title at 0x0100");
        } catch (Exception e) {
            diagnostic(Log.ERROR, "ROM Name", "Detection failed; reconnect the GBFlash and retry", e);
            return "";
        }
    }

    private static boolean isAllZero(byte[] data) {
        for (byte value : data) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private static String decodePrintableRomTitle(byte[] data) {
        StringBuilder result = new StringBuilder();
        for (byte value : data) {
            int character = value & 0xFF;
            if (character == 0) {
                break;
            }
            if (character < 0x20 || character > 0x7E) {
                return null;
            }
            result.append((char) character);
        }
        String title = result.toString().trim();
        return title.length() >= 3 ? title : null;
    }

    private static boolean writeCommandWithAck(String commandName, SerialLink port, String tag) {
        int command = GBxCartConstants.DEVICE_CMD.get(commandName);
        diagnostic(Log.INFO, tag, commandName + " TX 0x"
                + String.format(Locale.ROOT, "%02X", command & 0xFF), null);
        try {
            int firmwareVersion = requireDeviceSession(port).firmwareVersion;
            writeToDevice(port, new byte[]{(byte) command}, TIMEOUT);
            if (firmwareVersion >= 12 && !waitForAck(port)) {
                return false;
            }
            return true;
        } catch (Exception e) {
            diagnostic(Log.ERROR, tag, commandName + " failed", e);
            return false;
        }
    }

    public static void Cart_write(int address, int value, SerialLink port, Context context) throws Exception {

        byte[] buffer = new byte[6];
        buffer[0] = (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF);
        byte[] addressBytes = ByteBuffer.allocate(4).putInt(address).array();
        System.arraycopy(addressBytes, 0, buffer, 1, 4);
        buffer[5] = (byte) (value & 0xFF);

        // Failures propagate (like writeRomRegister): this write is typically
        // an MBC5 bank switch during the SRAM dump, and swallowing it could
        // silently dump the wrong SRAM bank.
        int firmwareVersion = requireDeviceSession(port).firmwareVersion;
        writeToDevice(port, buffer, TIMEOUT);
        if (firmwareVersion >= 12 && !waitForAck(port)) {
            throw new IOException("GBxCart did not acknowledge cart write to 0x"
                    + Integer.toHexString(address));
        }
    }

    public static void CartRead_RAM(int address, int length, SerialLink port, Context context) {

        byte[] commandByte = new byte[1];

        String command = "DMG_CART_READ";
        try {
//
            int x = GBxCartConstants.DEVICE_CMD.get(command);
            commandByte[0] = (byte) x;
            writeToDevice(port, commandByte, TIMEOUT);

        } catch (Exception e) {
//            Toast.makeText(context, "Error en cartReadRom\n" + e.toString(), Toast.LENGTH_LONG).show();
        }
    }

    private static void writeRomRegister(int address, int value, SerialLink port, Context context) throws Exception {
        int firmwareVersion = requireDeviceSession(port).firmwareVersion;
        if (!setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)) {
            throw new IOException("Could not configure ROM register write");
        }
        ByteBuffer bb = ByteBuffer.allocate(6);
        bb.order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF));
        bb.putInt(address);
        bb.put((byte) (value & 0xFF));
        writeToDevice(port, bb.array(), TIMEOUT);
        if (firmwareVersion >= 12 && !waitForAck(port)) {
            throw new IOException("GBxCart did not acknowledge ROM register write");
        }
    }

    private static void writeSramWindow(int address, byte[] data, SerialLink port, Context context) throws Exception {
        DeviceSession session = requireDeviceSession(port);
        int firmwareVersion = session.firmwareVersion;
        int chunkSize = cameraRegisterWriteChunkSize(session.cameraClockProfile, data.length);
        try {
            if (!setFwVariable("DMG_WRITE_CS_PULSE", 1, port, context)
                    || !setFwVariable("TRANSFER_SIZE", chunkSize, port, context)
                    || !setFwVariable("DMG_ACCESS_MODE", 4, port, context)) {
                throw new IOException("Could not configure camera register write");
            }
            byte[] command = new byte[] {(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE_SRAM") & 0xFF)};
            for (int offset = 0; offset < data.length; offset += chunkSize) {
                if (!setFwVariable("ADDRESS", address + offset, port, context)) {
                    throw new IOException("Could not set camera register address");
                }
                writeToDevice(port, command, TIMEOUT);
                writeToDevice(port, Arrays.copyOfRange(data, offset, Math.min(offset + chunkSize, data.length)), TIMEOUT);
                if (firmwareVersion >= 12 && !waitForAck(port)) {
                    throw new IOException("GBxCart did not acknowledge SRAM register write");
                }
            }
        } finally {
            // When the reader link died mid-write, both resets below would only
            // repeat the identification error already reported by the failure
            // path; no return statement here — it would swallow the in-flight
            // exception — so the resets are skipped via the flag instead.
            if (deviceSessionForPort(port) != null) {
                if (!setFwVariable("ADDRESS", 0, port, context)) {
                    diagnostic(Log.WARN, "Camera", "Could not reset camera SRAM address after write", null);
                }
                if (!setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)) {
                    diagnostic(Log.WARN, "Camera", "Could not reset camera SRAM write mode", null);
                }
            }
        }
    }

    static int cameraRegisterWriteChunkSize(CameraClockProfile profile, int length) {
        if (length <= 0) throw new IllegalArgumentException("Camera register data must not be empty");
        return length;
    }

    private static byte[] readSramWindow(int address, int length, SerialLink port, Context context) throws Exception {
        return readSramWindow(address, length, port, context,
                -1, null, 0, 0, 0, 0, 0L);
    }

    private static byte[] readSramWindow(int address, int length, SerialLink port, Context context,
                                         int cameraCaptureNumber, LiveCameraSettings cameraSettings,
                                         int cameraStatus, int statusReadCount, int clockToggles,
                                         int clockFrequencyMhz, long captureDurationMs) throws Exception {
        int transferSize = Math.min(requireDeviceSession(port).protocol.sramReadChunkSize(), length);
        if (!setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)
            || !setFwVariable("DMG_ACCESS_MODE", 3, port, context)) {
            throw new IOException("Could not configure camera SRAM read mode");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream(length);
        for (int attempt = 1; attempt <= 2; attempt++) {
            List<Integer> commandTransferSizes = new ArrayList<>();
            List<Integer> usbReadChunkSizes = new ArrayList<>();
            long frameReadStartedAt = android.os.SystemClock.elapsedRealtime();
            try {
                if (!setFwVariable("TRANSFER_SIZE", transferSize, port, context)
                        || !setFwVariable("ADDRESS", 0xA000 + address, port, context)
                        || !setFwVariable("DMG_READ_CS_PULSE", 1, port, context)) {
                    throw new IOException("Could not configure camera SRAM read window");
                }
                purgeInput(port);
                output.reset();
                for (int offset = 0; offset < length; offset += transferSize) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("Live camera capture interrupted");
                    }
                    int chunkLength = Math.min(transferSize, length - offset);
                    if (chunkLength != transferSize
                            && !setFwVariable("TRANSFER_SIZE", chunkLength, port, context)) {
                        throw new IOException("Could not configure final camera SRAM read");
                    }
                    commandTransferSizes.add(chunkLength);
                    writeToDevice(port, new byte[] {(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, TIMEOUT);
                    List<Integer> currentCommandReadSizes = new ArrayList<>();
                    try {
                        output.write(readExact(port, chunkLength, CAMERA_TIMEOUT, currentCommandReadSizes));
                    } finally {
                        usbReadChunkSizes.addAll(currentCommandReadSizes);
                    }
                }
                byte[] frameData = output.toByteArray();
                if (cameraCaptureNumber > 0) {
                    DiagnosticSession.CameraReadSnapshot readSnapshot = new DiagnosticSession.CameraReadSnapshot(
                            0xA000 + address, cameraStatus, statusReadCount, clockToggles,
                            clockFrequencyMhz, captureDurationMs
                                    + android.os.SystemClock.elapsedRealtime() - frameReadStartedAt,
                            transferSize, commandTransferSizes, usbReadChunkSizes);
                    DiagnosticSession.recordCameraFrame(cameraCaptureNumber, attempt, length,
                            frameData, true, cameraSettings.exposureMicroseconds,
                            cameraSettings.gainIndex, cameraSettings.voltageOutMillivolts,
                            readSnapshot, usbReadChunkSizes);
                }
                return frameData;
            } catch (IOException error) {
                if (cameraCaptureNumber > 0 && error instanceof IncompleteReadException) {
                    ByteArrayOutputStream partialFrame = new ByteArrayOutputStream(length);
                    partialFrame.write(output.toByteArray(), 0, output.size());
                    byte[] partialChunk = ((IncompleteReadException) error).partialData;
                    partialFrame.write(partialChunk, 0, partialChunk.length);
                    DiagnosticSession.CameraReadSnapshot readSnapshot = new DiagnosticSession.CameraReadSnapshot(
                            0xA000 + address, cameraStatus, statusReadCount, clockToggles,
                            clockFrequencyMhz, captureDurationMs
                                    + android.os.SystemClock.elapsedRealtime() - frameReadStartedAt,
                            transferSize, commandTransferSizes, usbReadChunkSizes);
                    DiagnosticSession.recordCameraFrame(cameraCaptureNumber, attempt, length,
                            partialFrame.toByteArray(), false, cameraSettings.exposureMicroseconds,
                            cameraSettings.gainIndex, cameraSettings.voltageOutMillivolts,
                            readSnapshot, usbReadChunkSizes);
                }
                if (attempt >= 2 || Thread.currentThread().isInterrupted()) throw error;
                diagnostic(Log.WARN, "Camera", "SRAM read failed on attempt " + attempt
                        + "; retrying the complete window from its start", error);
            } finally {
                // Same dead-link guard as the write window: skipping the reset
                // here must not swallow the in-flight exception either.
                if (deviceSessionForPort(port) != null) {
                    if (!setFwVariable("DMG_READ_CS_PULSE", 0, port, context)) {
                        diagnostic(Log.WARN, "Camera", "Could not reset camera SRAM read mode", null);
                    }
                }
            }
        }
        throw new IOException("Could not read camera SRAM window");
    }

    private static byte readSramByte(int address, SerialLink port, Context context) throws Exception {
        return readSramWindow(address, 1, port, context)[0];
    }

    private static void toggleClock(int count, int frequencyMhz, SerialLink port) throws Exception {
        int firmwareVersion = requireDeviceSession(port).firmwareVersion;
        if (firmwareVersion < 12) {
            writeToDevice(port, createLegacyClockToggleCommand(count), CAMERA_TIMEOUT);
            return;
        }
        int effectiveFrequency = firmwareVersion >= 16 ? frequencyMhz : 0;
        byte[] command = createClockToggleCommand(firmwareVersion, count, effectiveFrequency);
        writeToDevice(port, command, CAMERA_TIMEOUT);
        if (!waitForAck(port)) {
            throw new IOException("GBxCart did not acknowledge clock toggle");
        }
    }

    static byte[] createLegacyClockToggleCommand(int count) {
        if (count < 0 || count > Integer.MAX_VALUE / 2) {
            throw new IllegalArgumentException("Invalid clock toggle count");
        }
        int high = GBxCartConstants.DEVICE_CMD.get("CLK_HIGH");
        int low = GBxCartConstants.DEVICE_CMD.get("CLK_LOW");
        byte[] commands = new byte[count * 2];
        for (int i = 0; i < count; i++) {
            commands[i * 2] = (byte) high;
            commands[i * 2 + 1] = (byte) low;
        }
        return commands;
    }

    static byte[] createClockToggleCommand(int firmware, int count) {
        return createClockToggleCommand(firmware, count, 0);
    }

    static byte[] createClockToggleCommand(int firmware, int count, int frequencyMhz) {
        if (count < 0 || frequencyMhz < 0 || frequencyMhz > 255) {
            throw new IllegalArgumentException("Invalid clock toggle parameters");
        }
        if (firmware < 16 && frequencyMhz != 0) {
            throw new IllegalArgumentException("Clock frequency selection requires firmware L16 or newer");
        }
        ByteBuffer bb = ByteBuffer.allocate(firmware >= 16 ? 6 : 5);
        bb.order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) (GBxCartConstants.DEVICE_CMD.get("CLK_TOGGLE") & 0xFF));
        bb.putInt(count);
        if (firmware >= 16) bb.put((byte) frequencyMhz);
        return bb.array();
    }

    static String liveCameraCompatibilityIssue(int firmware, char signature, String name,
                                               int pcbVersion, int vendorId, int productId) {
        return liveCameraCompatibilityIssue(firmware, signature, name, pcbVersion,
                vendorId, productId, null);
    }

    static String liveCameraCompatibilityIssue(int firmware, char signature, String name,
                                               int pcbVersion, int vendorId, int productId,
                                               String usbProduct) {
        ReaderProtocol protocol = ReaderProtocols.resolve(vendorId, productId, usbProduct, name);
        CameraClockProfile profile = protocol.clockProfile(name, pcbVersion, vendorId,
                productId, usbProduct);
        return protocol.liveCameraIssue(firmware, signature, pcbVersion, profile);
    }

    static CameraClockProfile resolveCameraClockProfile(String name, int pcbVersion,
                                                        int vendorId, int productId,
                                                        String usbProduct) {
        return ReaderProtocols.resolve(vendorId, productId, usbProduct, name)
                .clockProfile(name, pcbVersion, vendorId, productId, usbProduct);
    }

    public static String liveCameraCompatibilityIssue(SerialLink port) {
        DeviceSession session = deviceSessionForPort(port);
        if (session == null) {
            return "Reader firmware has not been identified and configured";
        }
        return session.cameraCompatibilityIssue;
    }

    private static void prepareCameraRegisterBank(SerialLink port, Context context) throws Exception {
        writeRomRegister(0x0000, 0x0A, port, context);
        writeRomRegister(0x4000, 0x10, port, context);
    }

    static boolean isGameBoyCameraCartridgeType(int cartridgeType) {
        return cartridgeType == 0xFC;
    }

    private static int readGameBoyCameraCartridgeType(SerialLink port, Context context) throws Exception {
        DeviceSession session = requireDeviceSession(port);
        if (session.firmwareVersion >= 15) {
            int switchCommand = GBxCartConstants.DEVICE_CMD.get("GET_SWITCH_STATE");
            writeToDevice(port, new byte[] {(byte) switchCommand}, TIMEOUT);
            byte[] switchState = new byte[1];
            int switchRead = readFromDevice(port, switchState, TIMEOUT);
            diagnostic(Log.INFO, "Camera", "GET_SWITCH_STATE="
                    + (switchRead == 1 ? String.format(Locale.ROOT, "%02X", switchState[0] & 0xFF) : "no response")
                    + " (bit0=cart presence, bit1=mode switch)", null);
        }
        if (session.protocol.resetRomRegisterBeforeCartTypeRead()) {
            writeRomRegister(0, 0xFF, port, context);
        }
        // Single-byte read at 0x0147 (as in v1.5.3): multi-byte DMG_CART_READ bursts
        // return zeros on some GBFlash CH340 firmware revisions.
        if (!setFwVariable("TRANSFER_SIZE", 1, port, context)
                || !setFwVariable("ADDRESS", 0x0147, port, context)
                || !setFwVariable("DMG_ACCESS_MODE", 1, port, context)
                || !setFwVariable("DMG_READ_METHOD", 1, port, context)
                || !setFwVariable("DMG_READ_CS_PULSE", 0, port, context)) {
            throw new IOException("Could not configure camera cartridge identification read");
        }
        purgeInput(port);
        writeToDevice(port, new byte[] {(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, TIMEOUT);
        byte[] response = readExact(port, 1, TIMEOUT);
        int cartridgeType = response[0] & 0xFF;
        diagnostic(Log.INFO, "Camera", "Cartridge type at 0x0147=0x"
                + String.format(Locale.ROOT, "%02X", cartridgeType), null);
        return cartridgeType;
    }

    static int cameraCartridgeType(byte[] header) {
        if (header == null || header.length <= 0x147) {
            throw new IllegalArgumentException("Incomplete Game Boy ROM header");
        }
        return header[0x147] & 0xFF;
    }

    private static final class LiveCameraFirmwareState {
        final int autoPowerOffTime;
        final int autoPowerOffEnabled;
        final int readCsPulse;
        final int writeCsPulse;

        LiveCameraFirmwareState(int autoPowerOffTime, int autoPowerOffEnabled,
                                int readCsPulse, int writeCsPulse) {
            this.autoPowerOffTime = autoPowerOffTime;
            this.autoPowerOffEnabled = autoPowerOffEnabled;
            this.readCsPulse = readCsPulse;
            this.writeCsPulse = writeCsPulse;
        }
    }

    private static LiveCameraFirmwareState prepareLiveCameraFirmwareState(
            SerialLink port, Context context) throws Exception {
        LiveCameraFirmwareState previous = new LiveCameraFirmwareState(
                getFwVariable("AUTO_POWEROFF_TIME", port),
                getFwVariable("AUTO_POWEROFF_ENABLED", port),
                getFwVariable("DMG_READ_CS_PULSE", port),
                getFwVariable("DMG_WRITE_CS_PULSE", port));
        try {
            if (!setFwVariable("AUTO_POWEROFF_ENABLED", 0, port, context)
                    || !setFwVariable("AUTO_POWEROFF_TIME", 0, port, context)
                    || !setFwVariable("DMG_READ_CS_PULSE", 0, port, context)
                    || !setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)) {
                throw new IOException("Could not prepare GBxCart firmware for camera capture");
            }
            return previous;
        } catch (Exception error) {
            restoreLiveCameraFirmwareState(port, context, previous);
            throw error;
        }
    }

    private static void restoreLiveCameraFirmwareState(SerialLink port, Context context,
                                                        LiveCameraFirmwareState previous) {
        boolean wasInterrupted = Thread.interrupted();
        try {
            if (deviceSessionForPort(port) == null) {
                // The reader link died before the session was identified:
                // every remaining restore would fail the same way and log
                // the same two lines, so say it once and stop.
                diagnostic(Log.WARN, "Camera",
                        "Reader link is down; skipping the firmware variable restore", null);
                return;
            }
            restoreFirmwareVariable("AUTO_POWEROFF_TIME", previous.autoPowerOffTime, port, context);
            restoreFirmwareVariable("AUTO_POWEROFF_ENABLED", previous.autoPowerOffEnabled, port, context);
            restoreFirmwareVariable("DMG_WRITE_CS_PULSE", previous.writeCsPulse, port, context);
            restoreFirmwareVariable("DMG_READ_CS_PULSE", previous.readCsPulse, port, context);
        } finally {
            if (wasInterrupted) Thread.currentThread().interrupt();
        }
    }

    private static void restoreFirmwareVariable(String key, int value, SerialLink port, Context context) {
        if (!setFwVariable(key, value, port, context)) {
            diagnostic(Log.WARN, "Camera", "Could not restore firmware variable " + key, null);
        }
    }

    public static String deviceName(SerialLink port) throws IOException {
        return requireDeviceSession(port).deviceName;
    }

    static DeviceSession deviceSessionForPort(SerialLink port) {
        synchronized (DEVICE_SESSIONS) {
            return DEVICE_SESSIONS.get(port);
        }
    }

    /** True when this port runs the GBFlash firmware (bootloader update is possible). */
    public static boolean isGbFlashPort(SerialLink port) {
        DeviceSession session = deviceSessionForPort(port);
        return session != null && session.protocol.id().startsWith("gbflash");
    }

    /** Protocol id of the identified session, or null when the firmware was not identified. */
    public static String deviceProtocolId(SerialLink port) {
        DeviceSession session = deviceSessionForPort(port);
        return session == null ? null : session.protocol.id();
    }

    private static DeviceSession requireDeviceSession(SerialLink port) throws IOException {
        DeviceSession session = deviceSessionForPort(port);
        if (session == null) {
            throw new IOException("Firmware has not been identified for this USB serial port");
        }
        return session;
    }

    static void rememberDeviceSession(SerialLink port, DeviceSession session) {
        if (port == null || session == null) {
            throw new IllegalArgumentException("A USB port and firmware session are required");
        }
        synchronized (DEVICE_SESSIONS) {
            DEVICE_SESSIONS.put(port, session);
        }
    }

    public static void forgetDeviceSession(SerialLink port) {
        synchronized (DEVICE_SESSIONS) {
            DEVICE_SESSIONS.remove(port);
        }
    }

    public static void forgetDeviceSessionsForDeviceName(String deviceName) {
        if (deviceName == null) {
            return;
        }
        synchronized (DEVICE_SESSIONS) {
            Iterator<Map.Entry<SerialLink, DeviceSession>> sessions =
                    DEVICE_SESSIONS.entrySet().iterator();
            while (sessions.hasNext()) {
                SerialLink port = sessions.next().getKey();
                if (port != null) {
                    SerialLink.SerialIdentity portIdentity = port.identity();
                    if (portIdentity != null && deviceName.equals(portIdentity.deviceName)) {
                        sessions.remove();
                    }
                }
            }
        }
    }

    static int cameraCaptureClockCount(LiveCameraSettings settings) {
        LiveCameraSettings constrained = settings.constrain();
        int exposureRegister = constrained.exposureMicroseconds >> 4;
        int clocks = 32446 + 16 * exposureRegister + 1024;
        if ((EDGE_OPERATION_VALUES[constrained.edgeOperation] & 0x40) == 0) {
            clocks += 512;
        }
        return clocks;
    }

    private static void initializeLiveCamera(SerialLink port, Context context, LiveCameraSettings settings) throws Exception {
        prepareCameraRegisterBank(port, context);
        writeSramWindow(0xA001, settings.constrain().toParameterRegisters(), port, context);
        writeSramWindow(0xA006, settings.constrain().createDitherPatternRegisters(), port, context);
        writeRomRegister(0x0000, 0x00, port, context);
    }

    private static byte[] captureLiveCameraFrame(SerialLink port, Context context, LiveCameraSettings settings,
                                                  byte[] previousParameters, byte[] previousDither,
                                                  int captureNumber) throws Exception {
        DeviceSession deviceSession = requireDeviceSession(port);
        CameraClockProfile clockProfile = deviceSession.cameraClockProfile;
        boolean usesClockPolling = clockProfile.clockTogglesPerPoll > 0;
        int totalClockToggles = 0;
        LiveCameraSettings constrained = settings.constrain();
        DiagnosticSession.setCameraStage("capture_setup");
        prepareCameraRegisterBank(port, context);
        byte[] parameters = constrained.toParameterRegisters();
        byte[] dither = constrained.createDitherPatternRegisters();
        if (!Arrays.equals(parameters, previousParameters)) {
            writeSramWindow(0xA001, parameters, port, context);
        }
        if (!Arrays.equals(dither, previousDither)) {
            writeSramWindow(0xA006, dither, port, context);
        }
        int exposureRegister = constrained.exposureMicroseconds >> 4;
        if (captureNumber <= 3) {
            diagnostic(Log.INFO, "Camera", "Capture " + captureNumber
                    + " profile=" + clockProfile.name()
                    + ", trigger=0x" + String.format(Locale.ROOT, "%02X", clockProfile.triggerValue)
                    + ", exposureRegister=" + exposureRegister
                    + ", clockToggles=" + (usesClockPolling
                    ? clockProfile.clockTogglesPerPoll + " per poll"
                    : cameraCaptureClockCount(constrained))
                    + ", clockFrequencyMHz=" + (clockProfile.clockFrequencyMhz == 0
                    ? "max" : clockProfile.clockFrequencyMhz), null);
        }
        DiagnosticSession.setCameraStage("capture_trigger");
        long captureStartedAt = android.os.SystemClock.elapsedRealtime();
        writeSramWindow(0xA000, new byte[] {(byte) clockProfile.triggerValue},
                port, context);
        if (!usesClockPolling && captureNumber <= 3) {
            DiagnosticSession.setCameraStage("camera_status_before_clock");
            int beforeClock = readSramByte(0, port, context) & 0xFF;
            diagnostic((beforeClock & 1) == 0 ? Log.WARN : Log.INFO, "Camera",
                    "Capture " + captureNumber + " status before clock=0x"
                            + String.format(Locale.ROOT, "%02X", beforeClock)
                            + ((beforeClock & 1) == 0
                            ? "; busy bit was not observed after trigger" : ""), null);
        }
        if (!usesClockPolling) {
            DiagnosticSession.setCameraStage("camera_clock_generation");
            int clockCount = cameraCaptureClockCount(constrained);
            toggleClock(clockCount, clockProfile.clockFrequencyMhz, port);
            totalClockToggles += clockCount;
        }

        long pollingStartedAt = android.os.SystemClock.elapsedRealtime();
        long deadline = pollingStartedAt + CAMERA_TIMEOUT;
        long nextBusyLogAt = pollingStartedAt + 1000L;
        int statusReadCount = 0;
        byte status;
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Live camera capture interrupted");
            }
            DiagnosticSession.setCameraStage("camera_status_read");
            status = readSramByte(0, port, context);
            statusReadCount++;
            if (usesClockPolling && captureNumber <= 3 && statusReadCount == 1) {
                diagnostic((status & 1) == 0 ? Log.WARN : Log.INFO, "Camera",
                        "Capture " + captureNumber + " status before clock=0x"
                                + String.format(Locale.ROOT, "%02X", status & 0xFF)
                                + ((status & 1) == 0
                                ? "; busy bit was not observed after trigger" : ""), null);
            }
            if ((status & 0x01) == 0) {
                break;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (now >= nextBusyLogAt) {
                diagnostic(Log.WARN, "Camera", "Capture " + captureNumber + " still busy after "
                        + (now - pollingStartedAt) + " ms: status=0x"
                        + String.format(Locale.ROOT, "%02X", status & 0xFF)
                        + ", statusReads=" + statusReadCount + ", exposureUs="
                        + constrained.exposureMicroseconds + ", gain=" + getGainLabel(constrained.gainIndex)
                        + ", voltageMv=" + constrained.voltageOutMillivolts, null);
                nextBusyLogAt = now + 1000L;
            }
            if (now >= deadline) {
                throw new IOException("Camera capture " + captureNumber + " timed out after "
                        + (now - pollingStartedAt) + " ms; camera remained busy with status 0x"
                        + String.format(Locale.ROOT, "%02X", status & 0xFF) + " after " + statusReadCount
                        + " reads (exposureUs=" + constrained.exposureMicroseconds + ", gain="
                        + getGainLabel(constrained.gainIndex) + ", voltageMv="
                        + constrained.voltageOutMillivolts + ")");
            }
            if (usesClockPolling) {
                DiagnosticSession.setCameraStage("camera_clock_generation");
                toggleClock(clockProfile.clockTogglesPerPoll, clockProfile.clockFrequencyMhz, port);
                totalClockToggles += clockProfile.clockTogglesPerPoll;
            } else if (!isSimulatedLink(port)) {
                Thread.sleep(100L);
            }
        }
        if (captureNumber <= 3) {
            diagnostic(Log.INFO, "Camera", "Capture " + captureNumber + " completed with status=0x"
                    + String.format(Locale.ROOT, "%02X", status & 0xFF) + " after " + statusReadCount
                + " status read(s)", null);
        }

        DiagnosticSession.setCameraStage("frame_bank_select");
        writeRomRegister(0x0000, 0x0A, port, context);
        writeRomRegister(0x4000, 0x00, port, context);
        DiagnosticSession.setCameraStage("frame_sram_read");
        return readSramWindow(CAMERA_LIVE_FRAME_ADDRESS - 0xA000, CAMERA_LIVE_FRAME_SIZE,
                port, context, captureNumber, constrained, status & 0xFF, statusReadCount,
                totalClockToggles, clockProfile.clockFrequencyMhz,
                android.os.SystemClock.elapsedRealtime() - captureStartedAt);
    }

    private static byte[] readExact(SerialLink port, int length, int timeout) throws Exception {
        return readExact(port, length, timeout, null);
    }

    private static byte[] readExact(SerialLink port, int length, int timeout,
                                    List<Integer> observedReadSizes) throws Exception {
        byte[] output = new byte[length];
        int offset = 0;
        long deadline = System.currentTimeMillis() + timeout;
        boolean transportLogs = Log.isLoggable(TAG, Log.DEBUG) && !isSimulatedLink(port);
        if (transportLogs) {
            diagnostic(Log.DEBUG, "Read", "Waiting for exactly " + length + " byte(s)", null);
        }
        while (offset < length) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Live camera capture interrupted");
            }
            int remaining = length - offset;
            byte[] buffer = new byte[Math.min(remaining, 4096)];
            int read = readFromDevice(port, buffer,
                    Math.max(1, (int) (deadline - System.currentTimeMillis())));
            if (read > 0) {
                if (observedReadSizes != null) observedReadSizes.add(read);
                if (transportLogs) {
                    diagnostic(Log.DEBUG, "Read", "RX chunk " + read + " byte(s) at offset " + offset
                            + ": " + bytesToHex(buffer, read), null);
                }
                System.arraycopy(buffer, 0, output, offset, Math.min(read, remaining));
                offset += Math.min(read, remaining);
                deadline = System.currentTimeMillis() + timeout;
            }
            if (System.currentTimeMillis() >= deadline) {
                IncompleteReadException incomplete = new IncompleteReadException("Timed out reading " + length
                    + " bytes from GBxCart; received " + offset, Arrays.copyOf(output, offset),
                    observedReadSizes == null ? Collections.emptyList()
                        : new ArrayList<>(observedReadSizes));
                try {
                    recoverGbxRwAckTransport(port);
                } catch (Exception recoveryError) {
                    incomplete.addSuppressed(recoveryError);
                }
                throw incomplete;
            }
        }
        return output;
    }

    private static final class IncompleteReadException extends IOException {
        final byte[] partialData;
        final List<Integer> usbReadChunkSizes;

        IncompleteReadException(String message, byte[] partialData, List<Integer> usbReadChunkSizes) {
            super(message);
            this.partialData = partialData;
            this.usbReadChunkSizes = usbReadChunkSizes;
        }
    }

    /** Last time the purge log line was emitted, for the one-per-second throttle. */
    private static long lastPurgeLogMs;

    private static void purgeInput(SerialLink port) {
        try {
            if (port instanceof SimulatedReader) {
                // In-memory link: the ACK renegotiation below would add the
                // CH34x 200 ms settling sleep to every purge (the simulated
                // capture purges several times per frame). There is no UART
                // to resynchronise, so just drop any pending device output and
                // keep the negotiated ACK state; no log either — at several
                // purges per frame it only floods logcat and the diagnostic
                // session's log buffer.
                port.purgeHwBuffers(true, false);
                return;
            }
            // The real capture loop also purges several times per frame; on
            // devices with debug logging enabled that floods the log buffer
            // and pushes out the useful lines, so the message is throttled.
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastPurgeLogMs >= 1000) {
                lastPurgeLogMs = now;
                diagnostic(Log.DEBUG, "USB", "Purging pending input bytes", null);
            }
            DeviceSession session = deviceSessionForPort(port);
            if (session != null && session.ackState.isEnabled()) {
                recoverGbxRwAckTransport(port);
                return;
            }
            port.purgeHwBuffers(true, false);
        } catch (UnsupportedOperationException e) {
            diagnostic(Log.DEBUG, "USB", "Input-buffer purge is unsupported by this serial driver", null);
        } catch (Exception e) {
            diagnostic(Log.WARN, "USB", "Could not purge input buffer", e);
        }
    }

    private static void recoverGbxRwAckTransport(SerialLink port) throws Exception {
        DeviceSession session = deviceSessionForPort(port);
        if (session == null || !session.ackState.isEnabled()) return;
        synchronizeCh34xReader(port);
        setGbxRwAckMode(port, session, true);
    }

    static boolean isAllFF(byte[] frame) {
        if (frame.length == 0) return false;
        for (byte value : frame) {
            if ((value & 0xFF) != 0xFF) return false;
        }
        return true;
    }

    static Bitmap renderLiveCameraFrame(byte[] frame, LivePalette palette) {
        int[] pixels = new int[CAMERA_LIVE_FRAME_WIDTH * CAMERA_LIVE_FRAME_HEIGHT];
        decodeLiveCameraFrame(frame, palette, pixels);
        return Bitmap.createBitmap(pixels, CAMERA_LIVE_FRAME_WIDTH, CAMERA_LIVE_FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
    }

    static void decodeLiveCameraFrame(byte[] frame, LivePalette palette, int[] pixels) {
        if (frame.length != CAMERA_LIVE_FRAME_SIZE
                || pixels.length != CAMERA_LIVE_FRAME_WIDTH * CAMERA_LIVE_FRAME_HEIGHT) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        int[] colors = palette.colors;
        for (int tile = 0; tile < 16 * 14; tile++) {
            int tileX = (tile % 16) * 8;
            int tileY = (tile / 16) * 8;
            for (int y = 0; y < 8; y++) {
                int low = frame[tile * 16 + y * 2] & 255;
                int high = frame[tile * 16 + y * 2 + 1] & 255;
                int offset = (tileY + y) * CAMERA_LIVE_FRAME_WIDTH + tileX;
                for (int x = 0; x < 8; x++) {
                    int bit = 7 - x;
                    pixels[offset + x] = colors[((high >> bit & 1) << 1) | (low >> bit & 1)];
                }
            }
        }
    }

    static String cameraFrameDiagnostics(byte[] frame) {
        if (frame.length != CAMERA_LIVE_FRAME_SIZE) {
            throw new IllegalArgumentException("Invalid live camera frame size");
        }
        boolean[] seenValues = new boolean[256];
        int uniqueValues = 0;
        int zeroBytes = 0;
        CRC32 frameCrc = new CRC32();
        frameCrc.update(frame);

        StringBuilder bands = new StringBuilder();
        int bandSize = CAMERA_LIVE_FRAME_SIZE / 8;
        for (int band = 0; band < 8; band++) {
            int offset = band * bandSize;
            CRC32 bandCrc = new CRC32();
            bandCrc.update(frame, offset, bandSize);
            if (band > 0) bands.append(',');
            bands.append(String.format(Locale.ROOT, "%08X", bandCrc.getValue()));
        }
        for (byte value : frame) {
            int unsignedValue = value & 0xFF;
            if (!seenValues[unsignedValue]) {
                seenValues[unsignedValue] = true;
                uniqueValues++;
            }
            if (unsignedValue == 0) zeroBytes++;
        }
        return "bytes=" + frame.length
                + ", crc32=" + String.format(Locale.ROOT, "%08X", frameCrc.getValue())
                + ", uniqueByteValues=" + uniqueValues
                + ", zeroBytes=" + zeroBytes
                + ", bandCrc32=" + bands;
    }

    private static LiveCameraSettings adjustLiveCameraSettings(byte[] frame, LiveCameraSettings currentSettings,
                                                               LiveAutoExposure.Session session,
                                                               LiveMeteringWindow meteringWindow) {
        LiveCameraSettings constrained = currentSettings.constrain();
        int exposure = constrained.exposureMicroseconds >> 4;
        LiveAutoExposure.TileWindow tileWindow = meteringWindow == null || meteringWindow.toTileWindow().isEmpty()
                ? null : meteringWindow.toTileWindow();
        int newExposure = LiveAutoExposure.nextToneBalance(session, exposure, constrained.gainIndex, frame, tileWindow);
        // The tone-balance walk positions its exposure anywhere in the register range while
        // searching, so its value says nothing about scene brightness: the gain only moves
        // when the walk is blocked at a bound with a blind frame or when the settled hold
        // ratchets the gain down at a short exposure (see LiveAutoExposure.Session.toneGainAdjust).
        int gainIndex = constrained.gainIndex;
        if (session.toneGainAdjust > 0) {
            gainIndex = Math.min(MAX_GAIN_INDEX, gainIndex + (session.toneGentleRamp ? 1 : 2));
        } else if (session.toneGainAdjust < 0 && gainIndex > 0) {
            gainIndex -= 1;
        }
        return constrained.withExposure(newExposure << 4)
                .withExposureBand(0, gainIndex)
                .withTwoDimensionalEdge();
    }

    /**
     * Per-frame auto exposure step of the live capture loop, extracted pure so
     * the freeze discipline of a multi-frame stack is unit-testable on the
     * JVM. While a stack is active the settings are held exactly as they were
     * when the stack started — no tone-balance walk, no gain ratchet, no
     * controller notification — and the exposure resumes on the first frame
     * after the delivery. Outside a stack the behaviour is identical to the
     * historical inline loop block: gentle ramp while a recording is open,
     * tone-balance adjustment, controller notification and the "Auto" status
     * line.
     *
     * @param status appended with the "Auto" status line when the adjustment runs
     * @return the settings for the next frame (unchanged when manual or frozen)
     */
    static LiveCameraSettings applyFrameAutoExposure(byte[] frame, LiveCameraSettings settings,
                                                     LiveAutoExposure.Session autoSession,
                                                     LiveCameraSettingsController settingsController,
                                                     boolean automatic, boolean recordingActive,
                                                     boolean stackActive, StringBuilder status) {
        if (!automatic || stackActive) {
            return settings;
        }
        // While a recording is open every captured frame is baked into the
        // video, so adaptation ramps gently and the gain ratchet pauses.
        autoSession.toneGentleRamp = recordingActive;
        LiveCameraSettings adjusted = adjustLiveCameraSettings(frame, settings, autoSession,
                settingsController.getMeteringWindow()).constrain();
        settingsController.onAutomaticSettings(adjusted);
        status.append(String.format(Locale.ROOT, "\nAuto: %s · %s · tones %d%%",
                LiveExposureFormat.format(adjusted.exposureMicroseconds),
                getGainLabel(adjusted.gainIndex),
                (int) Math.round(autoSession.lastToneEntropy * 100)));
        if (!autoSession.toneSettled) status.append(" · adaptation");
        return adjusted;
    }

    static LiveCameraSettings initialAutomaticCameraSettings() {
        return initialAutomaticCameraSettings(new LiveCameraSettings(
                0x10000, 4, 0, 0, true, 0, 3, 1, false, 8, 1, false));
    }

    static LiveCameraSettings initialAutomaticCameraSettings(LiveCameraSettings userSettings) {
        LiveCameraSettings base = new LiveCameraSettings(
                0x10000, 4, 0, 0, true, 0, 3, 1, false, 8, 1, false);
        LiveCameraSettings user = userSettings.constrain();
        return new LiveCameraSettings(
                base.exposureMicroseconds, base.gainIndex, base.voltageOutMillivolts,
                base.edgeOperation, base.edgeExclusive, base.edgeRatioIndex,
                base.voltageReferenceIndex, base.zeroPointIndex, base.invertOutput,
                user.contrastLevel, user.ditherPattern, user.ditherHighLight).constrain();
    }

    /**
     * Recovers the M64282FP gain index from camera parameter register 0, whose
     * low five bits carry the gain register. Unknown register values fall back
     * to the calibration gain.
     */
    static int gainIndexFromParameterRegister(byte register0) {
        int gainRegister = register0 & 0x1F;
        for (int index = 0; index < GAIN_REGISTER_VALUES.length; index++) {
            if (GAIN_REGISTER_VALUES[index] == gainRegister) return index;
        }
        return GAIN_CALIBRATION_INDEX;
    }

    /**
     * How much brighter the sensor signal gets at a gain index compared with the
     * calibration gain (index 4, 20 dB), following the M64282FP gain table
     * (1.5 dB steps, wider at the top of the range).
     */
    static float gainRelativeScale(int gainIndex) {
        int index = Math.max(0, Math.min(GAIN_DB_VALUES.length - 1, gainIndex));
        return (float) Math.pow(10,
                (GAIN_DB_VALUES[index] - GAIN_DB_VALUES[GAIN_CALIBRATION_INDEX]) / 20);
    }

    /**
     * Gain assist for the auto exposure. The FlashGBX controller only drives the
     * exposure register, so in a dim scene it pins the register at its ceiling
     * and the image stays dark even though the sensor offers 37.5 dB more gain.
     * Like a Game Boy Camera operator turning the gain up, raise the gain two
     * indices per frame while the controller still wants 300 ms or more, and
     * step back down one index per frame once 80 ms is plenty. The 300/80 ms
     * gap is wider than any single gain step (3 dB, x1.41), so the loop cannot
     * oscillate across a threshold. Normal and bright scenes never reach the
     * raise threshold, keeping the FlashGBX behaviour at gain 4.
     */
    static int assistedGainIndex(int gainIndex, int newExposureRegisterUnits) {
        int exposureUs = newExposureRegisterUnits << 4;
        if (exposureUs >= GAIN_ASSIST_RAISE_EXPOSURE_US) {
            return Math.min(MAX_GAIN_INDEX, gainIndex + 2);
        }
        if (exposureUs <= GAIN_ASSIST_LOWER_EXPOSURE_US && gainIndex > GAIN_ASSIST_MIN_INDEX) {
            return gainIndex - 1;
        }
        return gainIndex;
    }

    private static int toVoltageOutRegister(int millivolts) {
        int stepped = constrainToStep(millivolts, MIN_VOLTAGE_OUT_MILLIVOLTS, MAX_VOLTAGE_OUT_MILLIVOLTS, VOLTAGE_OUT_STEP_MILLIVOLTS);
        int steps = stepped / VOLTAGE_OUT_STEP_MILLIVOLTS;
        return stepped < 0 ? (~(-steps) + 1) & 0x1F : (steps & 0x1F) | 0x20;
    }

    private static int[] createDitherBaseValues(int start, int end) {
        int[] values = new int[16];
        int current = start << 8;
        int step = start < end ? ((end << 8) - current) >> 4 : 0;
        for (int index = 0; index < values.length; index++, current += step) {
            values[index] = current >> 8;
        }
        return values;
    }

    private static int constrainValue(int value, int min, int max) {
        if (value < min) return min;
        return Math.min(value, max);
    }

    private static int constrainToStep(int value, int min, int max, int step) {
        int constrained = constrainValue(value, min, max);
        int remainder = constrained % step;
        return remainder == 0 ? constrained : constrained - remainder;
    }

    public static class LiveCameraProgress {
        public final Bitmap bitmap;
        public final byte[] frame;
        public final String status;
        public final int frameCount;
        public final LiveCameraSettings settings;
        public final LivePalette palette;
        public final LiveEffect effect;
        public final String captureRequestId;
        public final long captureTimestampNanos;
        public final String captureError;
        /**
         * Oriented 4-tone histogram of the preview frame (index 0 = darkest,
         * 3 = brightest) for the future zebra/histogram overlay, computed on
         * the preview worker. Null when the overlay data is disabled — the
         * two clipped-tile counts below are then 0 and meaningless.
         */
        public final int[] exposureToneHistogram;
        public final int exposureClippedHighTiles;
        public final int exposureClippedLowTiles;

        public LiveCameraProgress(Bitmap bitmap, byte[] frame, String status, int frameCount, LiveCameraSettings settings) {
            this(bitmap, frame, status, frameCount, settings, null);
        }

        public LiveCameraProgress(Bitmap bitmap, byte[] frame, String status, int frameCount, LiveCameraSettings settings, LivePalette palette) {
            this(bitmap, frame, status, frameCount, settings, palette, null);
        }

        public LiveCameraProgress(Bitmap bitmap, byte[] frame, String status, int frameCount, LiveCameraSettings settings, LivePalette palette, LiveEffect effect) {
            this(bitmap, frame, status, frameCount, settings, palette, effect, null, 0L, null, null, 0, 0);
        }

        private LiveCameraProgress(Bitmap bitmap, byte[] frame, String status, int frameCount,
                                   LiveCameraSettings settings, LivePalette palette, LiveEffect effect,
                                   String captureRequestId, long captureTimestampNanos, String captureError,
                                   int[] exposureToneHistogram, int exposureClippedHighTiles,
                                   int exposureClippedLowTiles) {
            this.bitmap = bitmap;
            this.frame = frame;
            this.status = status;
            this.frameCount = frameCount;
            this.settings = settings;
            this.palette = palette;
            this.effect = effect;
            this.captureRequestId = captureRequestId;
            this.captureTimestampNanos = captureTimestampNanos;
            this.captureError = captureError;
            this.exposureToneHistogram = exposureToneHistogram;
            this.exposureClippedHighTiles = exposureClippedHighTiles;
            this.exposureClippedLowTiles = exposureClippedLowTiles;
        }

        /**
         * Preview progress carrying the exposure overlay data computed on the
         * preview worker (see {@code computePreviewExposureData}).
         */
        static LiveCameraProgress previewWithExposureData(Bitmap bitmap, byte[] frame, String status,
                                                         int frameCount, LiveCameraSettings settings,
                                                         LivePalette palette, LiveEffect effect,
                                                         int[] exposureToneHistogram,
                                                         int exposureClippedHighTiles,
                                                         int exposureClippedLowTiles) {
            return new LiveCameraProgress(bitmap, frame, status, frameCount, settings, palette,
                    effect, null, 0L, null, exposureToneHistogram,
                    exposureClippedHighTiles, exposureClippedLowTiles);
        }

        private static LiveCameraProgress captureResult(String requestId, byte[] frame,
                                                        LiveCameraSettings settings, LivePalette palette,
                                                        int frameCount, long captureTimestampNanos) {
            return new LiveCameraProgress(null, frame, "Panorama frame captured", frameCount,
                    settings, palette, null, requestId, captureTimestampNanos, null, null, 0, 0);
        }

        private static LiveCameraProgress captureFailure(String requestId, String error,
                                                        LiveCameraSettings settings, int frameCount) {
            return captureFailure(requestId, error, "Panorama frame capture failed", settings, frameCount);
        }

        private static LiveCameraProgress captureFailure(String requestId, String error, String status,
                                                        LiveCameraSettings settings, int frameCount) {
            return new LiveCameraProgress(null, null, status, frameCount,
                    settings, null, null, requestId, 0L, error, null, 0, 0);
        }
    }

    /**
     * State machine of one bounded multi-frame stack — the photo-only "long
     * exposure" of the live camera — inside the live capture loop. Pure JVM,
     * no Android dependency, so the loop wiring around it stays unit-testable.
     *
     * <p>Lifecycle: {@link #request} arms a pending stack; the capture loop
     * consumes it with {@link #startPendingStack} at the top of the next
     * iteration; every captured frame is then accumulated into a
     * {@link FrameStacker} of the requested capacity until {@link #isComplete};
     * the loop delivers {@link #deliveryFrame} as a dedicated capture result
     * under the id {@code baseId + "#stack"} and calls {@link #finishDelivery}.
     * Any stop or failure in between calls {@link #takeUnfinished}, which
     * abandons the partial stack (no partial photo is ever delivered) and
     * reports the base id so the loop can publish a capture failure.</p>
     *
     * <p>Exclusivity, both ways: a stack never starts while a dedicated
     * panorama capture or a recording is outstanding, and
     * {@code LiveCameraAsyncTask.requestNextCapture} refuses while a stack is
     * pending or active. All methods are synchronized on this instance: the
     * UI thread arms requests while the capture thread consumes frames.</p>
     */
    static final class FrameStackCapture {

        /** Suffix appended to the base id to build the delivered stack result id. */
        static final String DELIVERY_ID_SUFFIX = "#stack";

        private String pendingBaseId;
        private int pendingFrameCount;
        private String activeBaseId;
        private int activeFrameCount;
        private FrameStacker stacker;

        /** Snapshot of a stack interrupted before completion. */
        static final class UnfinishedStack {
            final String baseId;
            final int framesAccumulated;
            final int framesWanted;

            UnfinishedStack(String baseId, int framesAccumulated, int framesWanted) {
                this.baseId = baseId;
                this.framesAccumulated = framesAccumulated;
                this.framesWanted = framesWanted;
            }
        }

        /**
         * Arms one stack request.
         *
         * @param baseId                requester id the result/failure is published under
         * @param frameCount            number of frames to accumulate, at least 2
         * @param loopClosed            the live camera loop already stopped
         * @param dedicatedCaptureOutstanding a dedicated panorama capture is pending or running
         * @param recordingActive       a live recording is open
         * @return null when accepted, otherwise the English rejection reason
         * @throws IllegalArgumentException when frameCount is below 2
         */
        synchronized String request(String baseId, int frameCount, boolean loopClosed,
                                    boolean dedicatedCaptureOutstanding, boolean recordingActive) {
            if (frameCount < 2) {
                throw new IllegalArgumentException("frameCount must be >= 2, got " + frameCount);
            }
            if (baseId == null || baseId.isEmpty()) return "the request carries no base id";
            if (loopClosed) return "the live camera loop is closed";
            if (dedicatedCaptureOutstanding) return "a dedicated frame capture is outstanding";
            if (recordingActive) return "a live recording is active";
            if (hasPendingOrActiveStack()) return "another stack is already in progress";
            pendingBaseId = baseId;
            pendingFrameCount = frameCount;
            return null;
        }

        /** True while a stack is armed or running: dedicated captures must not start. */
        synchronized boolean hasPendingOrActiveStack() {
            return pendingBaseId != null || activeBaseId != null;
        }

        /** Consumes an armed request into an active stack; true when one just started. */
        synchronized boolean startPendingStack() {
            if (pendingBaseId == null) return false;
            activeBaseId = pendingBaseId;
            activeFrameCount = pendingFrameCount;
            stacker = new FrameStacker(pendingFrameCount);
            pendingBaseId = null;
            pendingFrameCount = 0;
            return true;
        }

        synchronized boolean isStackActive() {
            return activeBaseId != null;
        }

        /**
         * True while the exposure must hold still: from the first stacked
         * frame until the delivery unfreezes it.
         */
        synchronized boolean isExposureFrozen() {
            return activeBaseId != null;
        }

        /** Id under which the completed stack is delivered. */
        synchronized String deliveryId() {
            return activeBaseId + DELIVERY_ID_SUFFIX;
        }

        synchronized boolean addFrame(byte[] frame) {
            FrameStacker active = stacker;
            return active != null && active.addFrame(frame);
        }

        synchronized boolean isComplete() {
            return stacker != null && stacker.isComplete();
        }

        /** Requantized stack result; call only on a complete stack. */
        synchronized byte[] deliveryFrame() {
            return stacker.requantize();
        }

        /** Clears the delivered stack and unfreezes the exposure. */
        synchronized void finishDelivery() {
            activeBaseId = null;
            activeFrameCount = 0;
            stacker = null;
        }

        /**
         * Abandons an armed or running stack and reports what was lost: no
         * partial photo is ever delivered. Null when no stack exists.
         */
        synchronized UnfinishedStack takeUnfinished() {
            String baseId = activeBaseId != null ? activeBaseId : pendingBaseId;
            if (baseId == null) return null;
            int framesWanted = activeBaseId != null ? activeFrameCount : pendingFrameCount;
            int framesAccumulated = stacker != null ? stacker.getFrameCount() : 0;
            pendingBaseId = null;
            pendingFrameCount = 0;
            finishDelivery();
            return new UnfinishedStack(baseId, framesAccumulated, framesWanted);
        }
    }

    /**
     * Stack branch of the live capture loop, extracted pure so the wiring is
     * unit-testable on the JVM. Feeds one captured frame to the active stack
     * and, once the requested frame count is accumulated, produces the
     * dedicated capture result that carries the requantized stack frame. The
     * loop publishes the returned progress and nothing else changes; when
     * null is returned the frame only flows through the normal paths.
     *
     * @param frameCount total frames captured by the loop so far
     * @return the delivery progress once the stack completes, otherwise null
     */
    static LiveCameraProgress processStackedFrame(FrameStackCapture stack, byte[] frame,
                                                  LiveCameraSettings settings, LivePalette palette,
                                                  int frameCount, long captureTimestampNanos) {
        if (!stack.isStackActive()) return null;
        stack.addFrame(frame);
        if (!stack.isComplete()) return null;
        LiveCameraProgress result = LiveCameraProgress.captureResult(stack.deliveryId(),
                stack.deliveryFrame(), settings, palette, frameCount, captureTimestampNanos);
        stack.finishDelivery();
        return result;
    }

    /**
     * Capture failure of an interrupted multi-frame stack. The partial stack
     * is abandoned — never delivered — and the base id receives the failure
     * with an explicit reason, mirroring the unfinished dedicated-capture
     * handling of the loop's finally block.
     *
     * @return the failure progress when a stack was interrupted, otherwise null
     */
    static LiveCameraProgress stackCaptureFailure(FrameStackCapture stack, String reason,
                                                  LiveCameraSettings settings, int frameCount) {
        FrameStackCapture.UnfinishedStack unfinished = stack.takeUnfinished();
        if (unfinished == null) return null;
        return LiveCameraProgress.captureFailure(unfinished.baseId,
                reason + " (" + unfinished.framesAccumulated + " of "
                        + unfinished.framesWanted
                        + " frames accumulated; no partial photo was delivered)",
                "Multi-frame stack capture failed", settings, frameCount);
    }

    /**
     * Exposure overlay data of one preview frame — the polarity-normalized
     * 4-tone histogram and the clipped tile counts — computed on the preview
     * worker (which owns the frame) when the overlay is enabled, never on the
     * capture thread. The bright tone index comes from the capture path
     * ({@link #LIVE_BRIGHT_TONE_INDEX}).
     *
     * @return the analysis to attach to the preview progress, null when disabled
     */
    static LiveExposureAnalysis.Result computePreviewExposureData(byte[] frame, int brightToneIndex,
                                                                 boolean enabled) {
        if (!enabled) return null;
        return LiveExposureAnalysis.analyze(frame, brightToneIndex);
    }

    public static class LiveCameraAsyncTask extends AppTask<Void, LiveCameraProgress, Void> {
        private final SerialLink port;
        private final Context context;
        private final LiveCameraSettingsController settingsController;
        private final LiveCameraProgressListener progressListener;
        private final LiveCameraRecording recording;
        private final ExecutorService previewWorker = Executors.newSingleThreadExecutor();
        private final AtomicReference<PreviewFrame> pendingPreview = new AtomicReference<>();
        private final AtomicBoolean previewScheduled = new AtomicBoolean();
        private volatile boolean previewClosed;
        private volatile RuntimeException previewFailure;
        private String pendingCaptureRequestId;
        private String activeCaptureRequestId;
        private String outstandingCaptureRequestId;
        private final FrameStackCapture stackState = new FrameStackCapture();
        private TemporalTrail previewTrail;
        private PreviewLumaGain previewLumaGain;
        private LiveEffect previewEffect;
        private final int[] previewPixels = new int[CAMERA_LIVE_FRAME_WIDTH * CAMERA_LIVE_FRAME_HEIGHT];

        private static final class PreviewFrame {
            final byte[] frame;
            final LivePalette palette;
            final String status;
            final int frameCount;
            final LiveCameraSettings settings;
            final LiveEffect effect;
            final long captureTimeUs;
            final int toneBrightBin;
            final boolean exposureOverlayEnabled;

            PreviewFrame(byte[] frame, LivePalette palette, String status, int frameCount, LiveCameraSettings settings, LiveEffect effect, long captureTimeUs, int toneBrightBin, boolean exposureOverlayEnabled) {
                this.frame = frame;
                this.palette = palette;
                this.status = status;
                this.frameCount = frameCount;
                this.settings = settings;
                this.effect = effect;
                this.captureTimeUs = captureTimeUs;
                this.toneBrightBin = toneBrightBin;
                this.exposureOverlayEnabled = exposureOverlayEnabled;
            }
        }

        public LiveCameraAsyncTask(SerialLink port, Context context, LiveCameraSettingsController settingsController,
                                   LiveCameraProgressListener progressListener, LiveCameraRecording recording) {
            this.port = port;
            this.context = context;
            this.settingsController = settingsController;
            this.progressListener = progressListener;
            this.recording = recording;
        }

        public synchronized boolean requestNextCapture(String requestId) {
            // A pending or active multi-frame stack is exclusive with a dedicated
            // capture (see requestStackCapture); the request is simply refused.
            if (requestId == null || requestId.isEmpty() || previewClosed
                    || outstandingCaptureRequestId != null
                    || stackState.hasPendingOrActiveStack()) return false;
            pendingCaptureRequestId = requestId;
            outstandingCaptureRequestId = requestId;
            return true;
        }

        /**
         * Requests one bounded multi-frame stack — the photo-only "long
         * exposure": the next {@code frameCount} captured frames (at least 2)
         * are accumulated into a {@link FrameStacker} while the auto exposure,
         * the gain ratchet and the recording are held, and the requantized
         * result is delivered once as a dedicated capture result under the id
         * {@code baseId + "#stack"} — the same captureResult/captureFailure
         * channel the panorama captures use. The preview keeps showing the
         * current frame during the stack.
         *
         * <p>Exclusivity, both ways: refused while a dedicated capture or a
         * recording is outstanding or while another stack runs, and
         * {@link #requestNextCapture} is refused while a stack is pending or
         * active. On refusal this returns false and logs the reason to the
         * diagnostic session. If the loop stops or fails mid-stack, the base
         * id receives a capture failure and the partial stack is abandoned
         * (no partial photo).</p>
         *
         * @return true when the stack was armed
         * @throws IllegalArgumentException when frameCount is below 2
         */
        public synchronized boolean requestStackCapture(String baseId, int frameCount) {
            String rejection = stackState.request(baseId, frameCount, previewClosed,
                    outstandingCaptureRequestId != null,
                    recording != null && recording.isActive());
            if (rejection != null) {
                diagnostic(Log.INFO, "Camera",
                        "Stack capture request rejected: " + rejection, null);
                return false;
            }
            return true;
        }

        /**
         * Whether a multi-frame stack is armed or running — for the future UI
         * wave that will gate a recording start on it. The loop itself already
         * refuses dedicated captures and holds the exposure while it runs.
         */
        public synchronized boolean isStackCaptureActive() {
            return stackState.hasPendingOrActiveStack();
        }

        public synchronized void acknowledgeCaptureRequest(String requestId) {
            if (requestId == null || !requestId.equals(outstandingCaptureRequestId)) return;
            pendingCaptureRequestId = null;
            activeCaptureRequestId = null;
            outstandingCaptureRequestId = null;
        }

        private synchronized String takePendingCaptureRequest() {
            String requestId = pendingCaptureRequestId;
            pendingCaptureRequestId = null;
            activeCaptureRequestId = requestId;
            return requestId;
        }

        private synchronized String takeUnfinishedCaptureRequest() {
            String requestId = activeCaptureRequestId != null
                    ? activeCaptureRequestId : pendingCaptureRequestId;
            activeCaptureRequestId = null;
            pendingCaptureRequestId = null;
            return requestId;
        }

        private synchronized void finishCaptureDelivery(String requestId) {
            if (requestId != null && requestId.equals(activeCaptureRequestId)) {
                activeCaptureRequestId = null;
            }
        }

        @Override
        protected Void doInBackground(Void... voids) {
            int frameCount = 0;
            LiveCameraSettings settings = settingsController.getSettings().constrain();
            LiveCameraFirmwareState firmwareState = null;
            boolean operatorLive = false;
            EpilogueOperatorCommands operatorCommands = null;
            DiagnosticSession.resetCameraFrames();
            try {
                publishProgress(new LiveCameraProgress(null, null, "Preparing GBxCart live camera...", frameCount, settings));
                // FlashGBX never powers the cart off here; a power cycle can leave this
                // hardware with a dead cart bus, so we only ensure power is on below.
                DeviceSession liveSession = deviceSessionForPort(port);
                operatorLive = liveSession != null
                        && liveSession.protocol instanceof EpilogueOperatorProtocol;
                if (operatorLive) {
                    // Epilogue GB Operator: the reader firmware drives the cartridge camera
                    // itself (CAMERA_START/CAMERA_CAPTURE ops of the official SDK); none of
                    // the LK clock/register commands below exist on that transport.
                    operatorCommands = new EpilogueOperatorCommands(port);
                    diagnostic(Log.INFO, "Camera", "Operator live camera: frames come from the "
                            + "Operator SDK CAMERA_CAPTURE op; the app edge/dither settings are "
                            + "not sent (SDK defaults), exposure register = us>>4, gain register "
                            + "= GAIN_REGISTER_VALUES[gain] (mapping hypothesis, unverified on "
                            + "hardware)", null);
                    DiagnosticSession.setCameraStage("camera_cartridge_check");
                    EpilogueOperatorCommands.CartridgeInfo cart = operatorCommands.cartStatus();
                    if (cart.platform != EpilogueOperatorCommands.PLATFORM_GB) {
                        throw new IOException("No Game Boy cartridge detected (platform 0x"
                                + String.format(Locale.ROOT, "%02X", cart.platform) + ")");
                    }
                    byte[] header = operatorCommands.readRom(cart.saveChip, cart.romSize, 0, 512);
                    int cartridgeType = header[0x0147] & 0xFF;
                    if (!isGameBoyCameraCartridgeType(cartridgeType)) {
                        throw new IOException("No Game Boy Camera cartridge detected at 0x0147 (type 0x"
                                + String.format(Locale.ROOT, "%02X", cartridgeType) + ")");
                    }
                    DiagnosticSession.setCameraStage("camera_register_setup");
                    operatorCommands.cameraStart();
                } else {
                DiagnosticSession.setCameraStage("configure_cart_mode");
                if (!setCartType(port, context)) {
                    throw new IOException("Could not configure GBxCart DMG mode");
                }
                DiagnosticSession.setCameraStage("camera_firmware_state");
                firmwareState = prepareLiveCameraFirmwareState(port, context);
                DiagnosticSession.setCameraStage("power_on");
                if (!powerOn(port, context)) {
                    throw new IOException("Could not power on GBxCart for camera capture");
                }
                int cameraFirmwareVersion = requireDeviceSession(port).firmwareVersion;
                // FlashGBX ReadHeader applies these AFTER CartPowerOn: a power cycle can
                // reset voltage/mode/pull-up state, and a 5V cart read at the wrong
                // voltage returns zeros on the bus.
                if (cameraFirmwareVersion >= 8
                        && !writeCommandWithAck("DISABLE_PULLUPS", port, "Camera")) {
                    throw new IOException("GBxCart did not acknowledge DISABLE_PULLUPS");
                }
                if (!writeCommandWithAck("SET_MODE_DMG", port, "Camera")
                        || !writeCommandWithAck("SET_VOLTAGE_5V", port, "Camera")) {
                    throw new IOException("GBxCart did not acknowledge mode/voltage setup");
                }
                if (!writeCommandWithAck("DMG_MBC_RESET", port, "Camera")) {
                    throw new IOException("GBxCart did not acknowledge the DMG memory-bank reset");
                }
                Thread.sleep(200L);
                DiagnosticSession.setCameraStage("camera_cartridge_check");
                int cartridgeType = readGameBoyCameraCartridgeType(port, context);
                if (!isGameBoyCameraCartridgeType(cartridgeType)) {
                    throw new IOException("No Game Boy Camera cartridge detected at 0x0147 (type 0x"
                            + String.format(Locale.ROOT, "%02X", cartridgeType) + ")");
                }
                DiagnosticSession.setCameraStage("camera_register_setup");
                initializeLiveCamera(port, context, settings);
                }
                byte[] previousParameters = settings.toParameterRegisters();
                byte[] previousDither = settings.createDitherPatternRegisters();
                long fpsStart = android.os.SystemClock.elapsedRealtime();
                int fpsFrames = 0;
                double fps = 0;
                LiveAutoExposure.Session autoSession = null;
                byte[] previousFrame = null;
                int consecutiveAllFFFrames = 0;

                while (!isCancelled() && !Thread.currentThread().isInterrupted()) {
                    if (previewFailure != null) throw previewFailure;
                    stackState.startPendingStack();
                    // A stack holds the exposure exactly as it was when it started:
                    // no controller refresh, no auto session (re)init, no adjustment.
                    boolean stackActive = stackState.isStackActive();
                    boolean automatic = settingsController.isAutomaticAdjustmentEnabled();
                    if (!stackActive) {
                        if (!automatic) {
                            settings = settingsController.getSettings().constrain();
                        } else if (autoSession == null) {
                            autoSession = new LiveAutoExposure.Session();
                            settings = initialAutomaticCameraSettings(settingsController.getSettings());
                        }
                    }
                        int captureNumber = frameCount + 1;
                        // Stacks and dedicated captures are mutually exclusive by
                        // construction (requestStackCapture / requestNextCapture
                        // reject each other); the guard keeps a panorama request
                        // pending for after the stack instead of consuming it.
                        String captureRequestId = stackActive ? null : takePendingCaptureRequest();
                        if (captureNumber <= 3) {
                            diagnostic(Log.INFO, "Camera", "Starting capture " + captureNumber
                                    + ": exposureUs=" + settings.exposureMicroseconds
                                    + ", gain=" + getGainLabel(settings.gainIndex)
                                    + ", voltageMv=" + settings.voltageOutMillivolts
                                    + ", auto=" + automatic, null);
                        }
                        byte[] frame;
                        try {
                            frame = operatorLive
                                    ? operatorCommands.cameraCapture(
                                            settings.constrain().exposureMicroseconds >> 4,
                                            GAIN_REGISTER_VALUES[settings.constrain().gainIndex])
                                    : captureLiveCameraFrame(port, context, settings, previousParameters,
                                            previousDither, captureNumber);
                        } catch (Exception error) {
                            if (captureRequestId != null) {
                                publishProgress(LiveCameraProgress.captureFailure(captureRequestId,
                                        error.toString(), settings, frameCount));
                                finishCaptureDelivery(captureRequestId);
                            }
                            LiveCameraProgress stackedFailure = stackCaptureFailure(stackState,
                                    "Live camera failed during the multi-frame stack: " + error,
                                    settings, frameCount);
                            if (stackedFailure != null) {
                                publishProgress(stackedFailure);
                            }
                            throw error;
                        }
                        if (captureNumber <= 10) {
                        String frameComparison = previousFrame == null ? "not_available"
                            : Boolean.toString(Arrays.equals(previousFrame, frame));
                        DiagnosticSession.recordLog("Camera", "Frame " + captureNumber
                                + "; identicalToPrevious=" + frameComparison + "; "
                                + cameraFrameDiagnostics(frame)
                                + "; exposureUs=" + settings.exposureMicroseconds
                                + ", gain=" + getGainLabel(settings.gainIndex)
                                + ", voltageMv=" + settings.voltageOutMillivolts);
                        }
                        previousFrame = frame;
                    consecutiveAllFFFrames = isAllFF(frame) ? consecutiveAllFFFrames + 1 : 0;
                    if (consecutiveAllFFFrames == 3) {
                        diagnostic(Log.WARN, "Camera", "Three consecutive frames contain only 0xFF; "
                                + "this can be image data or an SRAM/cartridge communication problem. "
                                + "Check the cartridge connection and mode; the cause is not confirmed.", null);
                    }
                    long captureTimestampNanos = android.os.SystemClock.elapsedRealtimeNanos();
                    long captureTimeUs = captureTimestampNanos / 1000;
                    SensorCalibration.onGbFrame(frame, settings, captureTimeUs);
                    previousParameters = settings.toParameterRegisters();
                    previousDither = settings.createDitherPatternRegisters();
                    frameCount++;
                    fpsFrames++;
                    long elapsed = android.os.SystemClock.elapsedRealtime() - fpsStart;
                    if (elapsed >= 1000) {
                        fps = fpsFrames * 1000.0 / elapsed;
                        fpsFrames = 0;
                        fpsStart += elapsed;
                        recording.setMeasuredFpsHint(fps);
                    }
                    LivePalette palette = settingsController.getPalette();
                    // Frames of a stack are never baked into a recording: the
                    // stack is photo-only and the exposure is held.
                    if (!stackActive) {
                        recording.onFrame(frame, palette, captureTimeUs);
                    }
                    if (captureRequestId != null) {
                        publishProgress(LiveCameraProgress.captureResult(captureRequestId,
                                Arrays.copyOf(frame, frame.length), settings, palette, frameCount,
                                captureTimestampNanos));
                        finishCaptureDelivery(captureRequestId);
                    }
                    LiveCameraProgress stackedResult = processStackedFrame(stackState, frame,
                            settings, palette, frameCount, captureTimestampNanos);
                    if (stackedResult != null) {
                        publishProgress(stackedResult);
                    }
                    // Owner's decision: the on-screen frame counter serves no
                    // purpose; only the capture FPS remains in the status line.
                    String status = String.format(Locale.ROOT, "%.1f capture FPS", fps);
                    StringBuilder autoStatus = new StringBuilder();
                    settings = applyFrameAutoExposure(frame, settings, autoSession, settingsController,
                            automatic, automatic && !stackActive && recording.isActive(),
                            stackActive, autoStatus);
                    status += autoStatus;
                    queuePreview(new PreviewFrame(frame, palette, status, frameCount, settings,
                            settingsController.getEffect(), captureTimeUs, LIVE_BRIGHT_TONE_INDEX,
                            settingsController.isExposureOverlayDataEnabled()));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                diagnostic(Log.ERROR, "Camera", "Live camera failed", e);
                publishProgress(new LiveCameraProgress(null, null, "GBxCart live camera error: " + e, frameCount, settings));
            } finally {
                String unfinishedCaptureRequest = takeUnfinishedCaptureRequest();
                if (unfinishedCaptureRequest != null) {
                    publishProgress(LiveCameraProgress.captureFailure(unfinishedCaptureRequest,
                            "Live camera stopped before the requested frame completed", settings, frameCount));
                }
                LiveCameraProgress unfinishedStackFailure = stackCaptureFailure(stackState,
                        "Live camera stopped before the multi-frame stack completed",
                        settings, frameCount);
                if (unfinishedStackFailure != null) {
                    publishProgress(unfinishedStackFailure);
                }
                synchronized (this) {
                    previewClosed = true;
                    pendingPreview.set(null);
                    previewWorker.shutdown();
                }
                recording.finish();
                if (firmwareState != null) {
                    restoreLiveCameraFirmwareState(port, context, firmwareState);
                }
                if (operatorLive) {
                    if (operatorCommands != null) {
                        try {
                            operatorCommands.cameraStop();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    try {
                        powerOff(port, context);
                    } catch (Exception ignored) {
                    }
                }
            }
            return null;
        }

        private synchronized void queuePreview(PreviewFrame frame) {
            if (previewClosed || previewFailure != null) return;
            pendingPreview.set(frame);
            if (previewScheduled.compareAndSet(false, true)) previewWorker.execute(this::renderPreview);
        }

        private void renderPreview() {
            try {
                while (!previewClosed) {
                    PreviewFrame frame = pendingPreview.getAndSet(null);
                    if (frame == null) break;
                    if (frame.effect != previewEffect) {
                        previewTrail = null;
                        previewLumaGain = null;
                        previewEffect = frame.effect;
                    }
                    Bitmap bitmap;
                    if (frame.effect.mode == LiveEffect.Mode.TRAIL) {
                        if (previewTrail == null) previewTrail = new TemporalTrail(previewPixels.length);
                        decodeLiveCameraFrame(frame.frame, frame.palette, previewPixels);
                        previewTrail.add(previewPixels, frame.captureTimeUs);
                        previewTrail.render(previewPixels, frame.effect.strength);
                        bitmap = Bitmap.createBitmap(previewPixels, CAMERA_LIVE_FRAME_WIDTH,
                                CAMERA_LIVE_FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
                    } else if (frame.effect.mode == LiveEffect.Mode.LUMA) {
                        // Brightness-only smoothing: the palette colors drift
                        // toward a slow reference, the pixels stay the current
                        // frame's own, so exposure steps soften without ghosts.
                        if (previewLumaGain == null) previewLumaGain = new PreviewLumaGain();
                        LivePalette smoothed = new LivePalette(frame.palette.id,
                                previewLumaGain.apply(frame.palette, frame.frame, frame.toneBrightBin,
                                        frame.captureTimeUs));
                        bitmap = renderLiveCameraFrame(frame.frame, smoothed);
                    } else {
                        bitmap = renderLiveCameraFrame(frame.frame, frame.palette);
                    }
                    if (!previewClosed) {
                        // Exposure overlay data is computed here on the preview
                        // worker — which owns the frame — never on the capture
                        // thread; the capture path passes the polarity
                        // (LIVE_BRIGHT_TONE_INDEX) and the enable flag along.
                        LiveExposureAnalysis.Result exposure = computePreviewExposureData(
                                frame.frame, frame.toneBrightBin, frame.exposureOverlayEnabled);
                        if (exposure == null) {
                            publishProgress(new LiveCameraProgress(bitmap, frame.frame, frame.status,
                                    frame.frameCount, frame.settings, frame.palette, frame.effect));
                        } else {
                            publishProgress(LiveCameraProgress.previewWithExposureData(bitmap,
                                    frame.frame, frame.status, frame.frameCount, frame.settings,
                                    frame.palette, frame.effect, exposure.toneHistogram,
                                    exposure.clippedHighTiles, exposure.clippedLowTiles));
                        }
                    }
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Live camera preview failed", e);
                previewFailure = e;
            } finally {
                synchronized (this) {
                    previewScheduled.set(false);
                    if (!previewClosed && pendingPreview.get() != null && previewFailure == null
                            && previewScheduled.compareAndSet(false, true)) {
                        previewWorker.execute(this::renderPreview);
                    }
                }
            }
        }

        @Override
        protected void onProgressUpdate(LiveCameraProgress... values) {
            super.onProgressUpdate(values);
            if (values.length == 0 || values[0] == null) {
                return;
            }
            LiveCameraProgress progress = values[0];
            progressListener.onProgress(progress);
        }

        @Override
        protected void onPostExecute(Void unused) {
            super.onPostExecute(unused);
            progressListener.onStopped();
        }

        @Override
        protected void onCancelled() {
            super.onCancelled();
            progressListener.onStopped();
        }
    }

    public static class ReadPHOTORomAsyncTask extends AppTask<Void, Integer, Void> {
        private Context context;
        private ProgressListener progress;
        private SerialLink port;
        List<File> fullRomFileList;
        List<byte[]> fullRomFileBytes;

        public ReadPHOTORomAsyncTask(SerialLink port, Context context, ProgressListener progress, List<File> fullRomFileList, List<byte[]> fullRomFileBytes) {
            this.port = port;
            this.context = context;
            this.progress = progress;
            this.fullRomFileList = fullRomFileList;
            this.fullRomFileBytes = fullRomFileBytes;
        }


        @Override
        protected Void doInBackground(Void... voids) {
            try {
                return dumpRom();
            } finally {
                powerOff(port, context);
            }
        }

        private Void dumpRom() {
            //DUMP 1 MB ROM file
            LocalDateTime now = null;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                now = LocalDateTime.now();
            }
            Date nowDate = new Date();

            String fileName = "PhotoFullRom_";

            String folderName = null;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "HH-mm-ss");
                folderName = "PhotoFullRom_" + dtf.format(now);
                fileName += dtf.format(now) + "-full.gbc";
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                folderName = "PhotoFullRom_" + sdf.format(nowDate);
                fileName += sdf.format(nowDate) + "-full.gbc";
            }

            UsbSerialFragment.photoFolder = new File(Utils.PHOTO_DUMPS_FOLDER, folderName);
            if (!UsbSerialFragment.photoFolder.exists() && !UsbSerialFragment.photoFolder.mkdirs()) {
                throw new IllegalStateException("Couldn't create dir: " + UsbSerialFragment.photoFolder);
            }
            File file = new File(UsbSerialFragment.photoFolder, fileName);

            if (!writeCommandWithAck("DISABLE_PULLUPS", port, "PHOTO ROM")
                    || !writeCommandWithAck("DMG_MBC_RESET", port, "PHOTO ROM")) {
                throw new IllegalStateException("Could not initialize Photo! cartridge ROM read");
            }
            if (!setFwVariable("TRANSFER_SIZE", 64, port, context)
                    || !setFwVariable("DMG_ACCESS_MODE", 1, port, context)
                    || !setFwVariable("DMG_READ_CS_PULSE", 0, port, context)
                    || !setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)) {
                throw new IllegalStateException("Could not configure PHOTO! ROM read");
            }

            try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(file))) {

                int bytesPerBank = 0x4000; // 16 KiB
                int transferSize = 64;
                int chunksPerBank = bytesPerBank / transferSize;

                int totalIterations = 64 * chunksPerBank;
                int currentIteration = 0;
                int lastProgress = -1;

                for (int bank = 0; bank < 64; bank++) {
                    // Select ROM bank
                    writeRomRegister(0x2000, bank, port, context);

                    // First bank starts at 0, others at 0x4000
                    if (bank == 0) {
                        if (!setFwVariable("ADDRESS", 0x0000, port, context)) {
                            throw new IOException("Could not set ROM bank 0 address");
                        }
                    } else {
                        if (!setFwVariable("ADDRESS", 0x4000, port, context)) {
                            throw new IOException("Could not set ROM bank " + bank + " address");
                        }
                    }

                    for (int j = 0; j < chunksPerBank; j++) {
                        // Send DMG_CART_READ
                        int cmdInt = GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ");
                        byte[] cmd = new byte[]{ (byte)(cmdInt & 0xFF) };
                        writeToDevice(port, cmd, TIMEOUT);

                        byte[] buffer = readExact(port, transferSize, TIMEOUT);
                        output.write(buffer);

                        currentIteration++;
                        int progress = currentIteration * 100 / totalIterations;
                        if (progress != lastProgress) {
                            publishProgress(progress, 0);
                            lastProgress = progress;
                        }
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException("PHOTO! ROM dump failed", e);
            }

            publishProgress(100, 1);

            //Now I divide the 1MB file into 8. First will be the gbc rom, next 7 ram files
            int fileSize = (int) file.length();
            if (fileSize != 1024 * 1024) {
                throw new IllegalStateException("PHOTO! ROM dump incomplete: " + fileSize + " bytes");
            }
            int partSize = fileSize / 8; // One program ROM and seven camera rolls.

            try (RandomAccessFile reader = new RandomAccessFile(file, "r")) {
                for (int i = 0; i < 8; i++) {
                    String extension = "";
                    if (i == 0) {
                        extension = ".gbc";
                    } else {
                        extension = ".part_" + i + ".sav";
                    }
                    File outputFile = new File(UsbSerialFragment.photoFolder, fileName + extension);

                    byte[] partBytes = new byte[partSize];
                    reader.readFully(partBytes);
                    try (OutputStream writer = new FileOutputStream(outputFile)) {
                        writer.write(partBytes);
                    }
                    if (i != 0) {
                        if (hasPhotoRollMagic(partBytes)) {
                            fullRomFileList.add(outputFile);
                            fullRomFileBytes.add(partBytes);
                        }
                        Log.i(TAG, "PHOTO! flash slot " + i + ": "
                                + (hasPhotoRollMagic(partBytes) ? "recognized" : "not recognized"));
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("Could not split PHOTO! ROM dump", e);
            }
            return null;
        }

        @Override
        protected void onProgressUpdate(Integer... values) {
            super.onProgressUpdate(values);
            int progress = values[0];
            int finishedExtracting = values[1];
            if (finishedExtracting == 0)
                this.progress.onStatus(context.getString(R.string.dumping_rom_wait) + "\n" + progress + "%");
            else if (finishedExtracting == 1) {
                this.progress.onMessage("\n" + context.getString(R.string.analyzing));
            }
        }

        @Override
        protected void onPostExecute(Void aVoid) {
            super.onPostExecute(aVoid);
            progress.onMessage("\n" + context.getString(R.string.done_analyzing));
            progress.onMessage("\n" + context.getString(R.string.done_dumping_photo));
            UsbSerialFragment.readRomSavs();
            progress.onMessage("\n" + context.getString(R.string.photo_flash_read_hint));
            if (fullRomFileList.isEmpty()) {
                progress.onMessage("\n" + context.getString(R.string.photo_no_flash_rolls));
            }
        }

        @Override
        protected void onError(Throwable error) {
            Log.e(TAG, "PHOTO! ROM dump failed", error);
            progress.onMessage("\nPHOTO! ROM: " + error);
            Utils.toast(context, "PHOTO! ROM: " + error.getMessage());
        }
    }

    /**
     * User-facing progress of long protocol operations. The protocol layer
     * must not hold views: the caller decides where the text lands (the
     * fragment wires it to its diagnostics text view on the main thread).
     */
    public interface ProgressListener {
        /** Replaces the current progress line (e.g. "Dumping RAM… 42%"). */
        void onStatus(String message);

        /** Appends a line to the operation log. */
        void onMessage(String message);
    }

    public static class ReadRamAsyncTask extends AppTask<Void, Integer, Void> {
        private Context context;
        private ProgressListener progress;
        private SerialLink port;
        File latestFile;
        byte[] savedData;

        public ReadRamAsyncTask(SerialLink port, Context context, ProgressListener progress, File latestFile) {
            this.port = port;
            this.context = context;
            this.progress = progress;
            this.latestFile = latestFile;
        }

        @Override
        protected Void doInBackground(Void... voids) {
            try {
                if (!powerOff(port, context) || !setCartType(port, context) || !powerOn(port, context)) {
                    throw new IllegalStateException("Could not initialize cartridge for RAM dump");
                }
                Thread.sleep(100);
                return dumpRam();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("RAM dump initialization interrupted", e);
            } catch (Exception e) {
                // Cart_write failures (unacknowledged MBC5 bank switch) and
                // transport errors surface here instead of silently dumping
                // the wrong SRAM bank
                throw new IllegalStateException("RAM dump failed", e);
            } finally {
                powerOff(port, context);
            }
        }

        private Void dumpRam() throws Exception {
            LocalDateTime now = null;
            Date nowDate = new Date();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                now = LocalDateTime.now();
            }
            String fileName = "gbCamera_";

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");
                fileName += dtf.format(now) + ".sav";
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                fileName += sdf.format(nowDate) + ".sav";
            }

            File file = new File(Utils.SAVE_FOLDER, fileName);
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            //I create the new directory if it doesn't exists
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IllegalStateException("Couldn't create dir: " + parent);
                }
            } catch (Exception e) {
                throw new IllegalStateException("Could not prepare RAM dump output file", e);
            }
            //# Enable SRAM access
            if (!writeCommandWithAck("DISABLE_PULLUPS", port, "SRAM")
                    || !writeCommandWithAck("DMG_MBC_RESET", port, "SRAM")
                    || !setFwVariable("DMG_WRITE_CS_PULSE", 0, port, context)) {
                throw new IllegalStateException("Could not initialize cartridge for SRAM dump");
            }
            Cart_write(0x6000, 0x01, port, context);
            Cart_write(0x0000, 0x0A, port, context);

            setFwVariable("TRANSFER_SIZE", 64, port, context);
            setFwVariable("DMG_ACCESS_MODE", 3, port, context);
            setFwVariable("DMG_READ_CS_PULSE", 1, port, context);

            try {
                int totalNonZeroBytes = 0;
                int lastProgress = -1;
                for (int i = 0; i < 16; i++) {
                    int bankNonZeroBytes = 0;
                    // Set SRAM bank
                    Cart_write(0x4000, i, port, context);
                    // Set ADDRESS once per bank switch
                    setFwVariable("ADDRESS", 0xA000, port, context);
                    // Read 8 KiB of SRAM
                    for (int j = 0; j < 128; j++) {
                        CartRead_RAM(j * 64, 64, port, context);
                        byte[] chunk = readExact(port, 64, TIMEOUT);
                        for (byte value : chunk) {
                            if (value != 0) {
                                bankNonZeroBytes++;
                                totalNonZeroBytes++;
                            }
                        }

                        outputStream.write(chunk);

                        int totalIterations = 16 * 128;
                        int currentIteration = i * 128 + j + 1;
                        int progress = currentIteration * 100 / totalIterations;

                        if (progress != lastProgress) {
                            publishProgress(progress);
                            lastProgress = progress;
                        }
                    }
                    diagnostic(bankNonZeroBytes == 0 ? Log.WARN : Log.DEBUG, "SRAM",
                            "Bank " + i + ": " + bankNonZeroBytes + " non-zero byte(s)", null);
                }
                savedData = outputStream.toByteArray();
                if (savedData.length != 128 * 1024) {
                    throw new IOException("Incomplete SRAM dump: expected 131072 bytes, received "
                            + savedData.length);
                }
                try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(file))) {
                    output.write(savedData);
                }
                latestFile = file;
                diagnostic(totalNonZeroBytes == 0 ? Log.ERROR : Log.INFO, "SRAM",
                        "Dump complete: " + savedData.length + " byte(s), "
                                + totalNonZeroBytes + " non-zero byte(s)"
                                + (totalNonZeroBytes == 0
                                ? "; check the physical Photo ROM / Camera switch"
                                : ""), null);
            } catch (Exception e) {
                throw new IllegalStateException("RAM dump failed", e);
            }
            return null;
        }

        @Override
        protected void onProgressUpdate(Integer... values) {
            super.onProgressUpdate(values);
            int percent = values[0];
            progress.onStatus(context.getString(R.string.dumping_ram_wait) + "\n" + percent + "%");
        }

        @Override
        protected void onPostExecute(Void aVoid) {
            super.onPostExecute(aVoid);

            progress.onMessage("\n" + context.getString(R.string.done_dumping_ram));
            if (!magicIsReal(savedData)) {
                progress.onMessage(context.getString(R.string.no_valid_file)
                        + "\nGBFlash received no valid Game Boy Camera data. Check the cartridge physical Photo ROM / Camera switch and retry.");
                return;
            }

            progress.onMessage(context.getString(R.string.last_sav_name) + latestFile.getName() + ".\n" +
                    context.getString(R.string.size) + latestFile.length() / 1024 + "KB");
            UsbSerialFragment.readRamSave(latestFile, savedData);

        }

        @Override
        protected void onError(Throwable error) {
            Log.e(TAG, "RAM dump failed", error);
            progress.onMessage("\nRAM: " + error);
            Utils.toast(context, "RAM: " + error.getMessage());
        }
    }

}
