package com.mraulio.gbcameramanager.diagnostics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

public final class DiagnosticSession {
    private static final int MAX_LOG_ENTRIES = 200;
    private static final int MAX_CAMERA_FRAMES = 5;
    private static final int MAX_USB_DEVICES = 32;
    private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
    private static final ArrayDeque<String> EXCEPTIONS = new ArrayDeque<>();
    private static final ArrayDeque<String> USB_DEVICES = new ArrayDeque<>();
    private static final ArrayDeque<CameraFrameSnapshot> CAMERA_FRAMES = new ArrayDeque<>();
    private static ReaderFirmwareSnapshot readerFirmware;

    private static String usbStatus = "unknown";
    private static String serialStatus = "unknown";
    private static String cameraStatus = "unknown";
    private static String cameraStage = "not_started";
    private static String readerManufacturer;
    private static String readerProduct;
    private static String readerChipset;
    private static String readerVid;
    private static String readerPid;
    private static String cartridgeTitle;

    public static synchronized void updateUsb(String status, String manufacturer, String product,
                                              int vendorId, int productId, String chipset,
                                              boolean serialOpen) {
        readerFirmware = null;
        usbStatus = status;
        serialStatus = serialOpen ? "connected" : "not connected";
        readerManufacturer = manufacturer;
        readerProduct = product;
        readerVid = String.format(java.util.Locale.ROOT, "0x%04X", vendorId);
        readerPid = String.format(java.util.Locale.ROOT, "0x%04X", productId);
        readerChipset = chipset;
    }

    public static synchronized void setUsbStatus(String status) {
        usbStatus = status;
    }

    public static synchronized void setSerialStatus(String status) {
        serialStatus = status;
    }

    public static synchronized void setCameraStatus(String status) {
        cameraStatus = status;
    }

    public static synchronized void setCameraStage(String stage) {
        cameraStage = stage;
    }

    public static synchronized void setCartridgeTitle(String title) {
        cartridgeTitle = title;
    }

    public static synchronized void setReaderFirmware(int version, char signature, int pcbVersion,
                                                       String deviceName, String cameraProfile,
                                                       String cameraCompatibilityIssue,
                                                       boolean powerControlSupported,
                                                       String bootloaderResetStatus,
                                                       int probeBaudRate, int activeBaudRate) {
        readerFirmware = new ReaderFirmwareSnapshot(version, signature, pcbVersion, deviceName,
                cameraProfile, cameraCompatibilityIssue, powerControlSupported,
                bootloaderResetStatus, probeBaudRate, activeBaudRate);
    }

    public static synchronized void resetCameraFrames() {
        CAMERA_FRAMES.clear();
    }

    public static synchronized void recordLog(String source, String message) {
        addBounded(LOGS, sanitize(source + ": " + message));
    }

    /** Records a USB device enumerated at detection time so the report keeps it even after unplug. */
    public static synchronized void recordUsbDevice(String entry) {
        addBounded(USB_DEVICES, sanitize(entry), MAX_USB_DEVICES);
    }

    public static synchronized void recordException(String source, Throwable error) {
        if (error == null) return;
        String message = error.getMessage();
        addBounded(EXCEPTIONS, sanitize(source + ": " + error.getClass().getSimpleName()
                + (message == null || message.isEmpty() ? "" : ": " + message)));
    }

    public static synchronized void recordCameraFrame(int captureNumber, int readAttempt,
                                                       int expectedBytes, byte[] data,
                                                       boolean complete) {
        recordCameraFrame(captureNumber, readAttempt, expectedBytes, data, complete,
                0, -1, 0, null, null);
    }

    public static synchronized void recordCameraFrame(int captureNumber, int readAttempt,
                                                       int expectedBytes, byte[] data, boolean complete,
                                                       int exposureMicroseconds, int gainIndex,
                                                       int voltageOutMillivolts) {
        recordCameraFrame(captureNumber, readAttempt, expectedBytes, data, complete,
                exposureMicroseconds, gainIndex, voltageOutMillivolts, null, null);
    }

    public static synchronized void recordCameraFrame(int captureNumber, int readAttempt,
                                                       int expectedBytes, byte[] data, boolean complete,
                                                       int exposureMicroseconds, int gainIndex,
                                                       int voltageOutMillivolts,
                                                           CameraReadSnapshot readSnapshot,
                                                           List<Integer> usbReadChunkSizes) {
        if (data == null) return;
        boolean[] seenValues = new boolean[256];
        int uniqueValues = 0;
        int zeroBytes = 0;
        CRC32 crc = new CRC32();
        crc.update(data);
        StringBuilder dataHex = new StringBuilder(data.length * 2);
        char[] hexDigits = "0123456789ABCDEF".toCharArray();
        for (byte value : data) {
            int unsignedValue = value & 0xFF;
            if (!seenValues[unsignedValue]) {
                seenValues[unsignedValue] = true;
                uniqueValues++;
            }
            if (unsignedValue == 0) zeroBytes++;
            dataHex.append(hexDigits[unsignedValue >>> 4]);
            dataHex.append(hexDigits[unsignedValue & 0x0F]);
        }
        if (!complete) {
            Iterator<CameraFrameSnapshot> frames = CAMERA_FRAMES.iterator();
            while (frames.hasNext()) {
                if (!frames.next().complete) frames.remove();
            }
        }
        CAMERA_FRAMES.addLast(new CameraFrameSnapshot(captureNumber, readAttempt,
                        System.currentTimeMillis(), complete, expectedBytes, data.length,
                        exposureMicroseconds, gainIndex, voltageOutMillivolts, readSnapshot,
                        String.format(Locale.ROOT, "%08X", crc.getValue()), uniqueValues,
                        zeroBytes, dataHex.toString(), usbReadChunkSizes));
        while (CAMERA_FRAMES.size() > MAX_CAMERA_FRAMES) {
            Iterator<CameraFrameSnapshot> frames = CAMERA_FRAMES.iterator();
            while (frames.hasNext()) {
                if (frames.next().complete) {
                    frames.remove();
                    break;
                }
            }
        }
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(usbStatus, serialStatus, cameraStatus, readerManufacturer, readerProduct,
                readerChipset, readerVid, readerPid, cartridgeTitle,
                cameraStage, new ArrayList<>(LOGS), new ArrayList<>(EXCEPTIONS),
                new ArrayList<>(USB_DEVICES), readerFirmware, new ArrayList<>(CAMERA_FRAMES));
    }

    private static void addBounded(ArrayDeque<String> target, String value) {
        addBounded(target, value, MAX_LOG_ENTRIES);
    }

    private static void addBounded(ArrayDeque<String> target, String value, int maxEntries) {
        target.addLast(value);
        while (target.size() > maxEntries) target.removeFirst();
    }

    /** Sanitizes log text: strips newlines and secrets before it enters a report. */
    public static String sanitize(String value) {
        String sanitized = value == null ? "" : value.replace('\r', ' ').replace('\n', ' ');
        sanitized = sanitized.replaceAll("(?i)(password|token|api[_-]?key)\\s*[:=]\\s*[^\\s,;]+", "$1=<redacted>");
        sanitized = sanitized.replaceAll("(?i)[A-Z]:\\\\[^\\s]+", "<local-path>");
        sanitized = sanitized.replaceAll("/(?:data|storage)/[^\\s]+", "<local-path>");
        return sanitized;
    }

    public static final class Snapshot {
        public final String usbStatus;
        public final String serialStatus;
        public final String cameraStatus;
        public final String readerManufacturer;
        public final String readerProduct;
        public final String readerChipset;
        public final String readerVid;
        public final String readerPid;
        public final String cartridgeTitle;
        public final String cameraStage;
        public final List<String> logs;
        public final List<String> exceptions;
        public final List<String> usbDevices;
        public final ReaderFirmwareSnapshot readerFirmware;
        public final List<CameraFrameSnapshot> cameraFrames;

        Snapshot(String usbStatus, String serialStatus, String cameraStatus,
                 String readerManufacturer, String readerProduct, String readerChipset,
                 String readerVid, String readerPid, String cartridgeTitle,
                 String cameraStage, List<String> logs, List<String> exceptions,
                 List<String> usbDevices, ReaderFirmwareSnapshot readerFirmware,
                 List<CameraFrameSnapshot> cameraFrames) {
            this.usbStatus = usbStatus;
            this.serialStatus = serialStatus;
            this.cameraStatus = cameraStatus;
            this.readerManufacturer = readerManufacturer;
            this.readerProduct = readerProduct;
            this.readerChipset = readerChipset;
            this.readerVid = readerVid;
            this.readerPid = readerPid;
            this.cartridgeTitle = cartridgeTitle;
            this.cameraStage = cameraStage;
            this.logs = logs;
            this.exceptions = exceptions;
            this.usbDevices = usbDevices;
            this.readerFirmware = readerFirmware;
            this.cameraFrames = cameraFrames;
        }
    }

    public static final class ReaderFirmwareSnapshot {
        public final int version;
        public final String signature;
        public final int pcbVersion;
        public final String deviceName;
        public final String cameraProfile;
        public final String cameraCompatibilityIssue;
        public final boolean powerControlSupported;
        public final String bootloaderResetStatus;
        public final int probeBaudRate;
        public final int activeBaudRate;

        ReaderFirmwareSnapshot(int version, char signature, int pcbVersion, String deviceName,
                               String cameraProfile, String cameraCompatibilityIssue,
                               boolean powerControlSupported, String bootloaderResetStatus,
                               int probeBaudRate, int activeBaudRate) {
            this.version = version;
            this.signature = signature == 0 ? null : Character.toString(signature);
            this.pcbVersion = pcbVersion;
            this.deviceName = deviceName;
            this.cameraProfile = cameraProfile;
            this.cameraCompatibilityIssue = cameraCompatibilityIssue;
            this.powerControlSupported = powerControlSupported;
            this.bootloaderResetStatus = bootloaderResetStatus;
            this.probeBaudRate = probeBaudRate;
            this.activeBaudRate = activeBaudRate;
        }
    }

    public static final class CameraReadSnapshot {
        public final int frameAddress;
        public final int cameraStatus;
        public final int statusReadCount;
        public final int clockToggles;
        public final int clockFrequencyMhz;
        public final long captureDurationMs;
        public final int configuredTransferSize;
        public final List<Integer> transferCommandSizes;
        public final List<Integer> usbReadChunkSizes;

        public CameraReadSnapshot(int frameAddress, int cameraStatus, int statusReadCount,
                                  int clockToggles, int clockFrequencyMhz, long captureDurationMs,
                                  int configuredTransferSize, List<Integer> transferCommandSizes,
                                  List<Integer> usbReadChunkSizes) {
            this.frameAddress = frameAddress;
            this.cameraStatus = cameraStatus;
            this.statusReadCount = statusReadCount;
            this.clockToggles = clockToggles;
            this.clockFrequencyMhz = clockFrequencyMhz;
            this.captureDurationMs = captureDurationMs;
            this.configuredTransferSize = configuredTransferSize;
            this.transferCommandSizes = new ArrayList<>(transferCommandSizes);
            this.usbReadChunkSizes = new ArrayList<>(usbReadChunkSizes);
        }
    }

    public static final class CameraFrameSnapshot {
        public final int captureNumber;
        public final int readAttempt;
        public final long capturedAtEpochMs;
        public final boolean complete;
        public final int expectedBytes;
        public final int receivedBytes;
        public final int exposureMicroseconds;
        public final int gainIndex;
        public final int voltageOutMillivolts;
        public final CameraReadSnapshot read;
        public final String crc32;
        public final int uniqueByteValues;
        public final int zeroBytes;
                public final String dataHex;
                public final List<Integer> usbReadChunkSizes;

        CameraFrameSnapshot(int captureNumber, int readAttempt, long capturedAtEpochMs,
                            boolean complete, int expectedBytes, int receivedBytes,
                            int exposureMicroseconds, int gainIndex, int voltageOutMillivolts,
                            CameraReadSnapshot read, String crc32, int uniqueByteValues,
                            int zeroBytes, String dataHex, List<Integer> usbReadChunkSizes) {
            this.captureNumber = captureNumber;
            this.readAttempt = readAttempt;
            this.capturedAtEpochMs = capturedAtEpochMs;
            this.complete = complete;
            this.expectedBytes = expectedBytes;
            this.receivedBytes = receivedBytes;
            this.exposureMicroseconds = exposureMicroseconds;
            this.gainIndex = gainIndex;
            this.voltageOutMillivolts = voltageOutMillivolts;
            this.read = read;
            this.crc32 = crc32;
            this.uniqueByteValues = uniqueByteValues;
            this.zeroBytes = zeroBytes;
            this.dataHex = dataHex;
            this.usbReadChunkSizes = usbReadChunkSizes == null
                    ? new ArrayList<>() : new ArrayList<>(usbReadChunkSizes);
        }
    }

    private DiagnosticSession() {
    }
}