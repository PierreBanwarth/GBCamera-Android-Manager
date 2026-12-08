# Diagnostic Report Schema

The app creates `gbcamera-diagnostic.json` in its private cache and lets the user review it before opening Android's share chooser. The JSON is not sent automatically. The file is shared read-only through the app's `FileProvider` and old report folders are removed when a later report is generated after the retention period.

## Version 5

`report_version` is an integer schema version. Consumers should ignore unknown fields and handle nullable fields. The timestamp is UTC in ISO 8601 format.

```json
{
  "report_version": 5,
  "generated_at": "2026-12-05T12:00:00.000Z",
  "application": {
    "version": "1.4.7"
  },
  "android": {
    "manufacturer": "Fairphone",
    "model": "FP4",
    "version": "15",
    "api_level": 35
  },
  "usb_reader": {
    "manufacturer": null,
    "product": null,
    "vid": "0x1A86",
    "pid": "0x7523",
    "chipset": "Ch34xSerialDriver"
  },
  "reader_firmware": {
    "version": 16,
    "signature": "L",
    "pcb_version": 6,
    "device_name": "GBxCart RW",
    "camera_profile": "GBXCART_RW_L16",
    "camera_compatibility_issue": null,
    "power_control_supported": true,
    "bootloader_reset_status": "unknown",
    "probe_baud_rate": 1000000,
    "active_baud_rate": 1500000
  },
  "usb_devices": [
    {
      "vid": "0x1A86",
      "pid": "0x7523",
      "device_class": 0,
      "device_subclass": 0,
      "interfaces": [
        {
          "interface_id": 1,
          "class_code": 2,
          "subclass": 2,
          "protocol": 1
        }
      ]
    }
  ],
  "cartridge": {
    "title": "PHOTO!"
  },
  "connection": {
    "usb_status": "connected",
    "serial_status": "connected; firmware identified",
    "camera_status": "ready",
    "camera_stage": "frame_sram_read"
  },
  "application_logs": [],
  "relevant_exceptions": [],
  "camera_frames": [
    {
      "capture_number": 7,
      "read_attempt": 2,
      "captured_at_epoch_ms": 1796720000000,
      "complete": false,
      "expected_bytes": 3584,
      "received_bytes": 3,
      "exposure_microseconds": 512,
      "gain_index": 4,
      "voltage_out_millivolts": 160,
      "crc32": "A1B2C3D4",
      "unique_byte_values": 3,
      "zero_bytes": 1,
      "data_hex": "00FF7E",
      "read": {
        "frame_address": 41216,
        "camera_status": 2,
        "status_read_count": 1,
        "clock_toggles": 33726,
        "clock_frequency_mhz": 1,
        "duration_ms": 24,
        "configured_transfer_size": 4096,
        "transfer_command_sizes": [3584],
        "usb_read_chunk_sizes": [1024, 1024, 1024, 512]
      }
    }
  ]
}
```

`usb_reader` is null when no reader has been detected. Manufacturer, product, chipset and cartridge title may be null when unavailable. VID/PID are hexadecimal strings. The app does not collect USB serial numbers.

`usb_devices` lists USB devices attached when the report is generated, including devices that were not recognized as serial readers. It contains VID/PID, interface IDs and class codes, and no USB device names, paths, or serial numbers. It may be empty when Android reports no attached USB devices.

`application_logs` contains a bounded in-process buffer of the app's GBxCart protocol diagnostics, not Android `logcat`. `relevant_exceptions` contains exception type and sanitized message from relevant app/USB failures; local paths and values labelled as passwords, tokens or API keys are redacted.

For the first three live captures, logs include the camera status immediately after triggering and before the requested clock generation. A missing busy bit is a warning, not proof of failure; for clock-polling profiles this is the first normal status read. For fixed-clock profiles the additional status read is diagnostic and is not included in the later `status_read_count`.

`camera_status` describes the overall camera state. `camera_stage` identifies the most recent protocol operation, such as reader connection, camera register setup, camera status read, or frame SRAM read. Older reports may contain `preview_ready`. It may be `not_started` when the live camera has not been requested.

`reader_firmware` records the identified firmware and PCB profile, compatibility decision, selected probe/active baud rates and power/reset capabilities. It is null until firmware identification succeeds.

`camera_frames` contains at most five live-camera SRAM reads held in memory: the most recent partial read, if any, and the most recent complete reads in the remaining slots. A newer partial read replaces the previous partial read. The buffer is reset when a live-camera session starts. `data_hex` is the exact received payload encoded as two uppercase hexadecimal characters per byte; decode each pair to recover the raw Game Boy Camera tile bytes. `complete`, `expected_bytes` and `received_bytes` distinguish a full frame from a truncated attempt. Records also include capture/attempt numbers, read time, exposure, gain, output voltage, CRC32 and byte-distribution statistics. The nested `read` object records the SRAM address, final camera status, status polls, clock generation, duration from the capture trigger through that read attempt (excluding setup and earlier attempts), configured transfer size, per-command SRAM lengths, and individual USB read return sizes. Three consecutive all-`FF` frames generate a warning, not a confirmed hardware failure: uniform bytes alone do not identify their cause. The payload may reveal photographed content.

The report excludes save data, videos, personal files, account credentials and unrelated Android system logs. Camera frame bytes are included only in the reviewed diagnostic JSON after the user opens the report action; the app does not send the report automatically. When changing the structure, increment `report_version` and update this document and serializer tests.

## Email Configuration

The confirmation screen pre-fills the configured support address from `DiagnosticReportEmailShare.DEFAULT_RECIPIENT` in an editable field. The user can change it before choosing an email app.