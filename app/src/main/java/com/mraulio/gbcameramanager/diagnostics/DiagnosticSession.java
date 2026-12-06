package com.mraulio.gbcameramanager.diagnostics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public final class DiagnosticSession {
    private static final int MAX_LOG_ENTRIES = 200;
    private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
    private static final ArrayDeque<String> EXCEPTIONS = new ArrayDeque<>();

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

    public static synchronized void recordLog(String source, String message) {
        addBounded(LOGS, sanitize(source + ": " + message));
    }

    public static synchronized void recordException(String source, Throwable error) {
        if (error == null) return;
        String message = error.getMessage();
        addBounded(EXCEPTIONS, sanitize(source + ": " + error.getClass().getSimpleName()
                + (message == null || message.isEmpty() ? "" : ": " + message)));
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(usbStatus, serialStatus, cameraStatus, readerManufacturer, readerProduct,
                readerChipset, readerVid, readerPid, cartridgeTitle,
            cameraStage, new ArrayList<>(LOGS), new ArrayList<>(EXCEPTIONS));
    }

    private static void addBounded(ArrayDeque<String> target, String value) {
        target.addLast(value);
        while (target.size() > MAX_LOG_ENTRIES) target.removeFirst();
    }

    private static String sanitize(String value) {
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

        Snapshot(String usbStatus, String serialStatus, String cameraStatus,
                 String readerManufacturer, String readerProduct, String readerChipset,
                 String readerVid, String readerPid, String cartridgeTitle,
                 String cameraStage, List<String> logs, List<String> exceptions) {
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
        }
    }

    private DiagnosticSession() {
    }
}