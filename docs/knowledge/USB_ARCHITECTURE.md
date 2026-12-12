# USB Architecture (Android side)

Confidence: all items below are `verified` (read directly in the code).

## Library

`com.github.mik3y:usb-serial-for-android:3.10.0` (JitPack). All serial I/O goes
through its `UsbSerialPort` API (`open`, `setParameters`, `write`, `read`,
`purgeHwBuffers`, `setDTR`/`setRTS`); the app has no direct endpoint handling.
Manifest declares `android.hardware.usb.host` with `required="false"`.

## Two-stage detection (`ui/usbserial/CameraUsbDevices.java`)

1. **`findAllDrivers(UsbManager)`** — starts from
   `UsbSerialProber.getDefaultProbeTable()` and extends it once (guarded by a
   static flag) with custom entries mapped to drivers:
   - `0x1209:0xB010` Game Bub → `CdcAcmSerialDriver`
   - `0x16C0:0x27DD` GBFlash CDC → `CdcAcmSerialDriver`
   - `0x0483:0x5740` Joey Jr → `CdcAcmSerialDriver`
   - `0xCAFE:0x4001` Pico GB Serial → `CdcAcmSerialDriver` (probe table only;
     not a camera candidate)
   - `0x1A86:0x55D4` CH9102F → `Ch34xSerialDriver` (the library only
     self-probes CH340 `0x7523` / CH341A `0x5523`)
   Then calls `new UsbSerialProber(probeTable).findAllDrivers(manager)`.
2. **`isCandidate(vendorId, productId)`** — keeps only reader IDs:
   FTDI `0x0403:0x6001` / `0x0403:0x6015`, WCH `0x1A86:0x7523` / `0x5523` /
   `0x55D4`, Game Bub `0x1209:0xB010`, GBFlash CDC `0x16C0:0x27DD`,
   Joey Jr `0x0483:0x5740`.

`res/xml/usb_device_filter.xml` gates the manifest-level
`ACTION_USB_DEVICE_ATTACHED` launch with a broader ID list (FTDI, SiLabs,
Prolific, WCH, GBFlash CDC, Game Bub, Arduino, Teensy, ST CDC, Pico, ...).

Detection is only a hint: IDs are shared across products (e.g. `0x1A86:0x7523`
is used by both GBxCart RW and GBFlash in CH340 mode) and the README states
shared identifiers cannot guarantee the device is a supported reader.

## Entry points and permission flow (`ui/usbserial/UsbSerialFragment.java`)

- Launching via USB attach intent: `MainActivity` routes to the camera
  navigation destination when the attached device `isCandidate()`, otherwise to
  the USB serial screen.
- A `RECEIVER_NOT_EXPORTED` broadcast receiver handles
  `ACTION_USB_DEVICE_ATTACHED`, `ACTION_USB_DEVICE_DETACHED` and the app-local
  `ACTION_USB_PERMISSION = "com.mraulio.gbcameramanager.USB_PERMISSION"`.
- `connect()` → `findAllDrivers` → if permission missing,
  `requestUsbPermission` (broadcast `PendingIntent`) and
  `IllegalStateException("USB permission requested. Try again after accepting it.")`.
  After a grant, up to 20 retries spaced 250 ms wait for the permission to
  become visible. A `PendingUsbAction` enum remembers which operation
  (GBX mode, ROM read, RAM read, live camera, PicNRec, Pico GB Serial, ...)
  to resume once permission is granted.
- Connection state enum: `CONNECTED / WAITING / DISCONNECTED` (status dot).
- Port open: remembered device name (see §Reader picker) first, else first
  candidate; CH34x drivers are wrapped in `CompatibleCh34xSerialPort`, which
  tolerates the CH340-clone init sequence (stock init #1 `0xEC` may fail on
  clones).

## Firmware identification and per-port session (`gbxcart/GBxCartCommands.java`)

- `ensureGbxConnectionBlocking` iterates the candidate ports (multi-port CDC
  devices are reopened per port index) and calls `readFirmwareInfo(port)` until
  one answers; exhausted ports raise
  `gbx_firmware_identification_failed` (with a GBFlash-bootloader rescue hint
  when the last identified protocol was GBFlash).
- `readFirmwareInfo`: probe baud from the VID/PID, optional Joey Jr handshake,
  `QUERY_FW_INFO (0xA1)` query with CH34x synchronization
  (`FF 18 FF 18 FF 18` + purge + 200 ms) and baud fallbacks; decodes version,
  signature char, PCB version, device name and capability flags.
- The resulting immutable `DeviceSession` (protocol, `CameraClockProfile`,
  capabilities, compatibility issue + mutable `GbxRwAckState`) is stored in a
  `WeakHashMap<UsbSerialPort, DeviceSession>` keyed by the port.
- Invalidation: any identification failure, port close
  (`closeCurrentUsbConnection`), USB detach
  (`forgetDeviceSessionsForDevice`) or firmware-update completion. During a
  firmware update the detach receiver deliberately keeps the port open — the
  reader re-enumerates in bootloader mode and the updater owns it.

## Reader picker and remembered choice

- `btnUsbReaderPicker` opens an alert listing all drivers (candidates first,
  with permission state and a "current" marker, described by
  `CameraUsbDevices.describe`).
- The choice is persisted in SharedPreferences file `"UsbReader"`, key
  `"cameraUsbDeviceName"`; `"lastReaderProtocol"` stores the last identified
  protocol id (used only by the GBFlash-bootloader rescue path).
