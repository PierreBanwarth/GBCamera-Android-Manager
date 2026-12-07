package com.mraulio.gbcameramanager.diagnostics;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.mraulio.gbcameramanager.BuildConfig;

import java.io.File;
import java.io.FileOutputStream;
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
        report.usb_devices = connectedUsbDevices(context);
        report.cartridge = new DiagnosticReport.Cartridge();
        report.cartridge.title = snapshot.cartridgeTitle;
        report.connection = new DiagnosticReport.Connection();
        report.connection.usb_status = snapshot.usbStatus;
        report.connection.serial_status = snapshot.serialStatus;
        report.connection.camera_status = snapshot.cameraStatus;
        report.connection.camera_stage = snapshot.cameraStage;
        report.application_logs = snapshot.logs;
        report.relevant_exceptions = snapshot.exceptions;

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

    private static List<DiagnosticReport.UsbDeviceInfo> connectedUsbDevices(Context context) {
        Object usbService = context.getSystemService(Context.USB_SERVICE);
        if (!(usbService instanceof UsbManager)) return Collections.emptyList();

        Map<String, UsbDevice> connectedDevices = ((UsbManager) usbService).getDeviceList();
        List<UsbDevice> devices = new ArrayList<>(connectedDevices.values());
        devices.sort(Comparator.comparingInt(UsbDevice::getVendorId)
                .thenComparingInt(UsbDevice::getProductId));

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