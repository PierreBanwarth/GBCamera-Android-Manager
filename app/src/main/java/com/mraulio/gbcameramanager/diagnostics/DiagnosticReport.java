package com.mraulio.gbcameramanager.diagnostics;

import java.util.List;

public final class DiagnosticReport {
    /** 7: added camera_capabilities (per-lens sensor exposure bounds). */
    public final int report_version = 7;
    public String generated_at;
    /** Telemetry install ID linking this report to the events side; null when telemetry is off. */
    public String install_id;
    public Application application;
    public AndroidDevice android;
    public UsbReader usb_reader;
    public ReaderFirmware reader_firmware;
    public List<UsbDeviceInfo> usb_devices;
    /** USB devices enumerated by the system at detection-failure time (kept even if unplugged later). */
    public List<String> enumerated_usb_devices;
    public Cartridge cartridge;
    public Connection connection;
    public List<String> application_logs;
    public List<String> relevant_exceptions;
    /** Crash entries from the persistent error_log.txt, kept across app restarts. */
    public List<String> crash_history;
    public List<CameraFrame> camera_frames;
    /** Per-lens sensor capabilities (exposure integration range) — the
     * bounds that clamp the phone-side exposure and skew ratio estimates. */
    public List<CameraCapabilities> camera_capabilities;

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

    public static final class ReaderFirmware {
        public int version;
        public String signature;
        public int pcb_version;
        public String device_name;
        public String camera_profile;
        public String camera_compatibility_issue;
        public boolean power_control_supported;
        public String bootloader_reset_status;
        public int probe_baud_rate;
        public int active_baud_rate;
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

    public static final class CameraFrame {
        public int capture_number;
        public int read_attempt;
        public long captured_at_epoch_ms;
        public boolean complete;
        public int expected_bytes;
        public int received_bytes;
        public int exposure_microseconds;
        public int gain_index;
        public int voltage_out_millivolts;
        public String crc32;
        public int unique_byte_values;
        public int zero_bytes;
        public String data_hex;
        public CameraRead read;
    }

    public static final class CameraRead {
        public int frame_address;
        public int camera_status;
        public int status_read_count;
        public int clock_toggles;
        public int clock_frequency_mhz;
        public long duration_ms;
        public int configured_transfer_size;
        public List<Integer> transfer_command_sizes;
        public List<Integer> usb_read_chunk_sizes;
    }

    public static final class CameraCapabilities {
        /** "back" or "front". */
        public String lens;
        /** Sensor integration bounds in microseconds, null when unreported. */
        public Long exposure_min_us;
        public Long exposure_max_us;
        public Integer sensor_orientation;
    }
}