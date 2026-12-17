package com.mraulio.gbcameramanager.diagnostics;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.mraulio.gbcameramanager.BuildConfig;
import com.mraulio.gbcameramanager.utils.Utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

public final class DiagnosticReportGenerator {
    private static final String REPORT_DIRECTORY = "diagnostics";
    private static final long REPORT_RETENTION_MS = 7L * 24 * 60 * 60 * 1000;
    private final DiagnosticReportJsonSerializer serializer;

    public DiagnosticReportGenerator() {
        this(new DiagnosticReportJsonSerializer());
    }

    DiagnosticReportGenerator(DiagnosticReportJsonSerializer serializer) {
        this.serializer = serializer;
    }

    public GeneratedReport generate(Context context) throws IOException {
        DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();
        DiagnosticReport report = new DiagnosticReport();
        report.generated_at = timestamp(new Date());
        report.install_id = com.mraulio.gbcameramanager.telemetry.Telemetry.installIdOrNull(context);
        report.application = new DiagnosticReport.Application();
        report.application.version = BuildConfig.VERSION_NAME;
        report.android = new DiagnosticReport.AndroidDevice();
        report.android.manufacturer = Build.MANUFACTURER;
        report.android.model = Build.MODEL;
        report.android.version = Build.VERSION.RELEASE;
        report.android.api_level = Build.VERSION.SDK_INT;
        report.usb_reader = new DiagnosticReport.UsbReader();
        report.usb_reader.manufacturer = snapshot.readerManufacturer;
        report.usb_reader.product = snapshot.readerProduct;
        report.usb_reader.vid = snapshot.readerVid;
        report.usb_reader.pid = snapshot.readerPid;
        report.usb_reader.chipset = snapshot.readerChipset;
        if (snapshot.readerFirmware != null) {
            report.reader_firmware = new DiagnosticReport.ReaderFirmware();
            report.reader_firmware.version = snapshot.readerFirmware.version;
            report.reader_firmware.signature = snapshot.readerFirmware.signature;
            report.reader_firmware.pcb_version = snapshot.readerFirmware.pcbVersion;
            report.reader_firmware.device_name = snapshot.readerFirmware.deviceName;
            report.reader_firmware.camera_profile = snapshot.readerFirmware.cameraProfile;
            report.reader_firmware.camera_compatibility_issue = snapshot.readerFirmware.cameraCompatibilityIssue;
            report.reader_firmware.power_control_supported = snapshot.readerFirmware.powerControlSupported;
            report.reader_firmware.bootloader_reset_status = snapshot.readerFirmware.bootloaderResetStatus;
            report.reader_firmware.probe_baud_rate = snapshot.readerFirmware.probeBaudRate;
            report.reader_firmware.active_baud_rate = snapshot.readerFirmware.activeBaudRate;
        }
        report.usb_devices = connectedUsbDevices(context);
        report.enumerated_usb_devices = snapshot.usbDevices;
        report.cartridge = new DiagnosticReport.Cartridge();
        report.cartridge.title = snapshot.cartridgeTitle;
        report.connection = new DiagnosticReport.Connection();
        report.connection.usb_status = snapshot.usbStatus;
        report.connection.serial_status = snapshot.serialStatus;
        report.connection.camera_status = snapshot.cameraStatus;
        report.connection.camera_stage = snapshot.cameraStage;
        report.application_logs = snapshot.logs;
        report.relevant_exceptions = snapshot.exceptions;
        report.crash_history = readCrashHistory();
        report.camera_capabilities = readCameraCapabilities(context);
        report.camera_frames = new ArrayList<>(snapshot.cameraFrames.size());
        for (DiagnosticSession.CameraFrameSnapshot frame : snapshot.cameraFrames) {
            DiagnosticReport.CameraFrame reportFrame = new DiagnosticReport.CameraFrame();
            reportFrame.capture_number = frame.captureNumber;
            reportFrame.read_attempt = frame.readAttempt;
            reportFrame.captured_at_epoch_ms = frame.capturedAtEpochMs;
            reportFrame.complete = frame.complete;
            reportFrame.expected_bytes = frame.expectedBytes;
            reportFrame.received_bytes = frame.receivedBytes;
            reportFrame.exposure_microseconds = frame.exposureMicroseconds;
            reportFrame.gain_index = frame.gainIndex;
            reportFrame.voltage_out_millivolts = frame.voltageOutMillivolts;
            reportFrame.crc32 = frame.crc32;
            reportFrame.unique_byte_values = frame.uniqueByteValues;
            reportFrame.zero_bytes = frame.zeroBytes;
            reportFrame.data_hex = frame.dataHex;
            if (frame.read != null) {
                reportFrame.read = new DiagnosticReport.CameraRead();
                reportFrame.read.frame_address = frame.read.frameAddress;
                reportFrame.read.camera_status = frame.read.cameraStatus;
                reportFrame.read.status_read_count = frame.read.statusReadCount;
                reportFrame.read.clock_toggles = frame.read.clockToggles;
                reportFrame.read.clock_frequency_mhz = frame.read.clockFrequencyMhz;
                reportFrame.read.duration_ms = frame.read.captureDurationMs;
                reportFrame.read.configured_transfer_size = frame.read.configuredTransferSize;
                reportFrame.read.transfer_command_sizes = frame.read.transferCommandSizes;
                reportFrame.read.usb_read_chunk_sizes = frame.usbReadChunkSizes;
            }
            report.camera_frames.add(reportFrame);
        }

        File reportRoot = new File(context.getCacheDir(), REPORT_DIRECTORY);
        if (!reportRoot.exists() && !reportRoot.mkdirs()) {
            throw new IOException("Could not create diagnostic cache directory");
        }
        cleanupOldReports(reportRoot, System.currentTimeMillis());
        File reportDirectory = new File(reportRoot, "report_" + System.currentTimeMillis()
                + "_" + UUID.randomUUID().toString().substring(0, 8));
        if (!reportDirectory.mkdirs()) throw new IOException("Could not create temporary report directory");
        File reportFile = new File(reportDirectory, "gbcamera-diagnostic.json");
        String json = serializer.serialize(report);
        try (FileOutputStream output = new FileOutputStream(reportFile)) {
            output.write(json.getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        } catch (IOException e) {
            deleteRecursively(reportDirectory);
            throw e;
        }
        return new GeneratedReport(report, reportFile, json);
    }

    /**
     * Tail of the persistent crash log written by UncaughtExceptionHandler.
     * Unlike the in-memory exception ring, it survives app restarts, so a
     * report sent after a crash still shows the crash that came before.
     */
    private static List<String> readCrashHistory() {
        File crashLog = new File(Utils.MAIN_FOLDER, "error_log.txt");
        if (!crashLog.isFile()) return null;
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(crashLog))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
                if (lines.size() > 400) lines.remove(0);
            }
        } catch (IOException error) {
            return null;
        }
        int from = Math.max(0, lines.size() - 40);
        List<String> tail = new ArrayList<>();
        for (String line : lines.subList(from, lines.size())) {
            if (!line.trim().isEmpty()) tail.add(DiagnosticSession.sanitize(line));
        }
        return tail.isEmpty() ? null : tail;
    }

    /**
     * Per-lens sensor integration bounds, read straight from
     * CameraCharacteristics (no camera open, no permission needed). The
     * phone-side exposure is clamped to this range, which is what makes
     * ratio estimates read low on devices with a narrow ceiling.
     */
    private static List<DiagnosticReport.CameraCapabilities> readCameraCapabilities(Context context) {
        List<DiagnosticReport.CameraCapabilities> capabilities = new ArrayList<>();
        try {
            Object cameraService = context.getSystemService(Context.CAMERA_SERVICE);
            if (!(cameraService instanceof android.hardware.camera2.CameraManager)) return capabilities;
            android.hardware.camera2.CameraManager manager =
                    (android.hardware.camera2.CameraManager) cameraService;
            boolean seenBack = false, seenFront = false;
            for (String id : manager.getCameraIdList()) {
                android.hardware.camera2.CameraCharacteristics characteristics =
                        manager.getCameraCharacteristics(id);
                Integer facing = characteristics.get(
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                if (facing == null) continue;
                String lens;
                if (facing == android.hardware.camera2.CameraMetadata.LENS_FACING_BACK && !seenBack) {
                    lens = "back";
                    seenBack = true;
                } else if (facing == android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT && !seenFront) {
                    lens = "front";
                    seenFront = true;
                } else {
                    continue; // extra modules of the same facing: noise
                }
                DiagnosticReport.CameraCapabilities cap = new DiagnosticReport.CameraCapabilities();
                cap.lens = lens;
                android.util.Range<Long> range = characteristics.get(
                        android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
                if (range != null) {
                    cap.exposure_min_us = range.getLower() / 1000L;
                    cap.exposure_max_us = range.getUpper() / 1000L;
                }
                cap.sensor_orientation = characteristics.get(
                        android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION);
                capabilities.add(cap);
            }
        } catch (Exception ignored) {
            // Some HALs throw on characteristics; the report must not fail.
        }
        return capabilities;
    }

    private static List<DiagnosticReport.UsbDeviceInfo> connectedUsbDevices(Context context) {
        Object usbService = context.getSystemService(Context.USB_SERVICE);
        if (!(usbService instanceof UsbManager)) return Collections.emptyList();

        Map<String, UsbDevice> connectedDevices = ((UsbManager) usbService).getDeviceList();
        List<UsbDevice> devices = new ArrayList<>(connectedDevices.values());
        Collections.sort(devices, new Comparator<UsbDevice>() {
            @Override
            public int compare(UsbDevice left, UsbDevice right) {
                int byVendor = Integer.compare(left.getVendorId(), right.getVendorId());
                return byVendor != 0 ? byVendor : Integer.compare(left.getProductId(), right.getProductId());
            }
        });

        List<DiagnosticReport.UsbDeviceInfo> result = new ArrayList<>(devices.size());
        for (UsbDevice device : devices) {
            DiagnosticReport.UsbDeviceInfo deviceInfo = new DiagnosticReport.UsbDeviceInfo();
            deviceInfo.vid = String.format(Locale.ROOT, "0x%04X", device.getVendorId());
            deviceInfo.pid = String.format(Locale.ROOT, "0x%04X", device.getProductId());
            deviceInfo.device_class = device.getDeviceClass();
            deviceInfo.device_subclass = device.getDeviceSubclass();
            deviceInfo.interfaces = new ArrayList<>(device.getInterfaceCount());
            for (int index = 0; index < device.getInterfaceCount(); index++) {
                UsbInterface usbInterface = device.getInterface(index);
                DiagnosticReport.UsbInterfaceInfo interfaceInfo = new DiagnosticReport.UsbInterfaceInfo();
                interfaceInfo.interface_id = usbInterface.getId();
                interfaceInfo.class_code = usbInterface.getInterfaceClass();
                interfaceInfo.subclass = usbInterface.getInterfaceSubclass();
                interfaceInfo.protocol = usbInterface.getInterfaceProtocol();
                deviceInfo.interfaces.add(interfaceInfo);
            }
            result.add(deviceInfo);
        }
        return result;
    }

    static void cleanupOldReports(File reportRoot, long nowMs) {
        File[] children = reportRoot.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory() && child.getName().startsWith("report_")
                    && nowMs - child.lastModified() > REPORT_RETENTION_MS) {
                deleteRecursively(child);
            }
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        if (!file.delete()) file.deleteOnExit();
    }

    private static String timestamp(Date date) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(date);
    }

    public static final class GeneratedReport {
        public final DiagnosticReport report;
        public final File file;
        public final String json;

        GeneratedReport(DiagnosticReport report, File file, String json) {
            this.report = report;
            this.file = file;
            this.json = json;
        }
    }
}