# Diagnostic Report Schema

The app creates `gbcamera-diagnostic.json` in its private cache and lets the user review it before opening Android's share chooser. The JSON is not sent automatically. The file is shared read-only through the app's `FileProvider` and old report folders are removed when a later report is generated after the retention period.

## Version 4

`report_version` is an integer schema version. Consumers should ignore unknown fields and handle nullable fields. The timestamp is UTC in ISO 8601 format.

```json
{
  "report_version": 4,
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
    "camera_stage": "preview_ready"
  },
  "application_logs": [],
  "relevant_exceptions": []
}
```

`usb_reader` is null when no reader has been detected. Manufacturer, product, chipset and cartridge title may be null when unavailable. VID/PID are hexadecimal strings. The app does not collect USB serial numbers.

`usb_devices` lists USB devices attached when the report is generated, including devices that were not recognized as serial readers. It contains VID/PID, interface IDs and class codes, and no USB device names, paths, or serial numbers. It may be empty when Android reports no attached USB devices.

`application_logs` contains a bounded in-process buffer of the app's GBxCart protocol diagnostics, not Android `logcat`. `relevant_exceptions` contains exception type and sanitized message from relevant app/USB failures; local paths and values labelled as passwords, tokens or API keys are redacted.

`camera_status` describes the overall camera state. `camera_stage` identifies the most recent operation, such as reader connection, camera register setup, camera status read, or frame SRAM read. It may be `not_started` when the live camera has not been requested.

The report intentionally excludes save data, photos, videos, personal files, account credentials and unrelated Android system logs. When changing the structure, increment `report_version` and update this document and serializer tests.

## Email Configuration

The confirmation screen pre-fills the configured support address from `DiagnosticReportEmailShare.DEFAULT_RECIPIENT` in an editable field. The user can change it before choosing an email app.