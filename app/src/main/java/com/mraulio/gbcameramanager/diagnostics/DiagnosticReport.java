package com.mraulio.gbcameramanager.diagnostics;

import java.util.List;

public final class DiagnosticReport {
    public final int report_version = 4;
    public String generated_at;
    public Application application;
    public AndroidDevice android;
    public UsbReader usb_reader;
    public List<UsbDeviceInfo> usb_devices;
    public Cartridge cartridge;
    public Connection connection;
    public List<String> application_logs;
    public List<String> relevant_exceptions;

    public static final class Application {
        public String version;
    }

    public static final class AndroidDevice {
        public String manufacturer;
        public String model;
        public String version;
        public int api_level;
    }

    public static final class UsbReader {
        public String manufacturer;
        public String product;
        public String vid;
        public String pid;
        public String chipset;
    }

    public static final class UsbDeviceInfo {
        public String vid;
        public String pid;
        public int device_class;
        public int device_subclass;
        public List<UsbInterfaceInfo> interfaces;
    }

    public static final class UsbInterfaceInfo {
        public int interface_id;
        public int class_code;
        public int subclass;
        public int protocol;
    }

    public static final class Cartridge {
        public String title;
    }

    public static final class Connection {
        public String usb_status;
        public String serial_status;
        public String camera_status;
        public String camera_stage;
    }
}