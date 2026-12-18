# GBCamera Android Manager

[![Release](https://img.shields.io/github/v/release/PierreBanwarth/GBCamera-Android-Manager)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%206.0%2B-3DDC84?logo=android)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)
[![APK](https://img.shields.io/badge/download-APK-E91E63?logo=github)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)

**Turn a Game Boy Camera cartridge and an Android phone into a digital camera.** Preview the M64282FP sensor live through a USB reader, take photos, record videos, edit palettes and frames, and manage your gallery — all on the phone.

| Live camera | Gallery | Photo viewer |
|:---:|:---:|:---:|
| ![Live camera](screenshots/live-camera.png) | ![Gallery](screenshots/gallery.png) | ![Photo viewer](screenshots/photo-viewer.png) |

| Palettes | Frames | Save manager |
|:---:|:---:|:---:|
| ![Palettes](screenshots/palettes.png) | ![Frames](screenshots/frames.png) | ![Save manager](screenshots/save-manager.png) |

> **Hardware compatibility warning (FlashGBX v5.2.1):** FlashGBX's Game Boy Camera live viewer requires firmware L16 or newer and a physically connected CLK pin. Its release notes also state that GBxCart RW v1.3 is no longer supported because of technical limitations. These are FlashGBX requirements, not a guarantee of compatibility with this Android app: USB detection or standard cartridge access does not confirm live-view support. Check the board revision, firmware and CLK connection; a firmware update or a bodge-wire modification for v1.3 has not been verified. See the [FlashGBX release notes](https://github.com/Lesserkuma/FlashGBX/blob/5b2398bb36a0c2de0acbea9982fe65869317b02d/CHANGES.md) and its [live-view requirements](https://github.com/Lesserkuma/FlashGBX/blob/5b2398bb36a0c2de0acbea9982fe65869317b02d/FlashGBX/PocketCamera.py).

For composite USB readers such as Game Bub, firmware identification probes each exposed CDC serial port independently and records CDC interface candidates and endpoint details in diagnostics. Each successful firmware query decodes the response, checks the reader VID/PID and PCB revision, and stores its immutable firmware capabilities and camera profile against that USB serial port. Failed identification, closing the connection, or detaching the USB device invalidates that port's session. Capture then uses the profile selected for that connection without re-detecting the reader: it retains the known 1.4.16 sequence for GBFlash v1.3a and uses FlashGBX's exposure-derived 1 MHz clock sequence for Game Bub, Joey Jr, later GBFlash, CLK-capable GBxCart RW revisions and generic LK readers. New profiles require L16; GBxCart RW revisions are checked for CLK support. Palettes and preview effects remain in the image presentation path. Diagnostics log the selected profile and compare the first ten frames using frame and band checksums, without adding image data to the report.

The live camera works with the original Nintendo Game Boy Camera cartridge when connected through a supported USB reader.

## What you can do

- **Shoot live:** view the sensor, adjust exposure and other image settings, choose a palette or dither pattern, and use an optional framing grid or phone torch.
- **Record video:** save an MP4 with capture timestamps, optionally with microphone audio. Recordings keep every captured frame with its capture timestamp; the live-view temporal effects stay on the preview and are never baked into the file.
- **Manage photos:** import cartridge images, edit palettes and frames, create animations and HDR images, share, export and back up your gallery.
- **Work with hardware:** use GBxCart, [Arduino Printer Emulator](https://github.com/mofosyne/arduino-gameboy-printer-emulator), compatible serial readers and a Game Boy Printer.
- **Extract a video image:** seek to a frame and save a PNG to the phone.

Photos and live videos share one newest-first gallery grid. Video frames are encoded with the active palette; when the optional raw-frame archive is enabled, a saved video can be re-encoded with another palette from the video editor. Extracted PNGs retain the encoded colors and are not editable Game Boy photos in the app.

## Getting started

1. Connect the Game Boy Camera cartridge to a supported USB reader and connect it to your Android phone.
2. Open **Camera** in the side menu and grant USB permission if prompted. A fresh launch opens the camera automatically; without a reader plugged in it runs on the phone camera as a simulated source.
3. Use the controls above the preview for the framing grid, dither pattern and edge mode. Select a palette and open **Settings** for exposure, automatic adjustment and video effects.
4. Tap the white shutter for a photo, or the red shutter to start and stop video recording. Enable the microphone in **Settings** before recording if you want sound.
5. Open **Gallery** to view photos and live videos, edit photos or extract an image from a video.

| The camera view | Import files | Settings |
|:---:|:---:|:---:|
| ![Camera view](screenshots/live-camera.png) | ![Import](screenshots/import.png) | ![Settings](screenshots/settings.png) |

Capture speed depends on exposure, the reader and USB transfer. The framing grid is only an overlay and does not appear in saved media. Automatic reader detection uses shared USB identifiers and cannot guarantee that a connected device is a GBxCart.

For the original gallery workflows, see the upstream [wiki](https://github.com/Mraulio/GBCamera-Android-Manager/wiki/Gallery), which may not reflect the live camera features.

## Background and releases

This project builds on Mraulio's original Game Boy Camera gallery and cartridge manager, created as a final study project. The upstream [releases](https://github.com/Mraulio/GBCamera-Android-Manager/releases) describe the original application; features in this development repository may not be present there.

## How this fork extends the original app

The original photo gallery, cartridge import, editing, printer and backup workflows remain. This fork adds a direct, phone-sized live camera workflow around the Game Boy Camera sensor:

- **Connect and preview:** communicate with the camera through supported FTDI, CH34x, and CDC-ACM USB serial readers, including GBxCart RW, GBFlash (CH340 and CDC modes), Game Bub, Joey Jr, and the Epilogue GB Operator. Joey Jr must be running LK firmware; the GB Operator uses its own SDK protocol, not LK firmware. USB ID detection is only a hint; other products can share these identifiers.
- **Compose and capture:** adjust exposure, sensor gain, edge processing and dithering; choose a palette; toggle a framing grid and the phone's LED torch; save a cartridge-resolution photo or record a video.
- **Keep capture responsive:** serial capture, preview decoding and video encoding run on separate workers. Frames carry monotonic timestamps so slow USB transfers and variable exposure do not block the interface.
- **Improve live video:** encode each captured frame when effects are off, or render optional temporal transitions; optionally record phone-microphone audio with software gain control.

The live camera is a software view of the Game Boy Camera sensor, not the Android phone camera. The **Flash** control operates the phone's LED torch; it does not control a flash on the cartridge.

## Supported USB readers (expertise)

Detection is two-stage: `CameraUsbDevices.findAllDrivers()` probes every enumerated USB device with the usb-serial-for-android default probe table extended with the custom readers below (CH9102F 0x1A86:0x55D4 is registered explicitly because the library only self-probes CH340/CH341A). `isCandidate()` then keeps the reader ids; when several readers are plugged in, all are listed and a picker button next to the USB status dot lets you choose one (the choice is remembered). The same picker also offers the phone camera as a "simulated GB Camera" live source; choosing any source while the live camera runs restarts the capture on it. The simulated source drives the phone sensor manually: because the phone sensor is far more responsive than the M64282FP, the Game Boy exposure register maps onto a proportionally shorter real sensor exposure (exposure register divided by a sensor-sensitivity ratio, currently 8 for the back camera and 4 for the front camera, which is assumed about one stop less sensitive, clamped to 250 ms of phone integration so long Game Boy exposures stay optical and the frame rate degrades the way a real Game Boy Camera does in the dark; only the residual beyond that is digital gain). The ratio is a calibration hypothesis: the M64282FP datasheet publishes no calibrated sensitivity, and it is refined with the calibration capture described under [Sensor sensitivity calibration](#sensor-sensitivity-calibration). The phone's own auto exposure stays off during simulation, so it cannot fight the Game Boy auto exposure over the same scene. When the live camera is asked to start with no candidate reader plugged in, it does not loop on the error screen: it falls back to the phone camera after a toast, and a watcher polls every 3 s so a freshly plugged reader takes the capture back automatically (USB permission requested once per device). After opening a port, the app sends the LK firmware query (0xA1) on each CDC serial port until one answers (the Epilogue GB Operator is identified with its own PING + GET_INFO SDK handshake instead), decodes firmware version / signature / PCB / device name, and stores an immutable per-port session (protocol, capabilities, clock profile). That session is invalidated when the port is closed or the device detaches, so one reader's settings never leak into another connection.

| Reader | VID:PID | USB driver | Protocol id | Probe baud | Session baud | Specifics |
|---|---|---|---|---|---|---|
| GBFlash, CDC mode | 0x16C0:0x27DD | CdcAcmSerialDriver | `gbflash-cdc` | 1 Mbaud | 2 Mbaud | PCB 5 / 12 (v1.2) / 13 (v1.3, v1.3a → legacy clock profile `GBFLASH_V13A_LEGACY`); in-app firmware update to L16 |
| GBFlash, CH340 mode | 0x1A86:0x7523 | Ch34xSerialDriver (clone-tolerant init) | `gbflash-ch340` | 1 M → 1.5 M → 2 M fallback | 2 Mbaud | Shares the CH340 id with GBxCart RW — distinguished by the firmware name, not USB ids. The bootloader re-enumerates as the same CH340 id |
| GBxCart RW | 0x1A86:0x7523 (CH340) | Ch34xSerialDriver | `gbxcart-rw` | 1 Mbaud | 1.5 Mbaud (0x3E switch) | L16 ACK-window transport only on PCB 5/6 with fw ≥ 16, signature `L` (PCB 101 Mini stays raw); live camera needs a connected CLK pin (PCB 5/6/101); SRAM reads use exact 64-byte chunks |
| Game Bub | 0x1209:0xB010 | CdcAcmSerialDriver | `game-bub` | 2 Mbaud | 2 Mbaud | fw ≥ 16, signature `L` or `E`; writes split at 64-byte boundaries; SRAM chunk 1024 |
| Joey Jr | 0x0483:0x5740 | CdcAcmSerialDriver | `joey-jr` | 2 Mbaud + LK handshake | 2 Mbaud | SRAM chunk 0x2000; must run LK firmware |
| Generic LK reader | any candidate id | per chip | `generic-lk` | 1 Mbaud | — | Fallback profile `GENERIC_LK_L16` |
| Epilogue GB Operator | 0x16D0:0x123D / 0x123E / 0x134D | CdcAcmSerialDriver | `epilogue-operator` | 115200 | 115200 | Not LK firmware: official SDK packet protocol (CRC-32 framing, 512-byte packets). Identification + live camera only; app firmware 10.1.0+ required; source `operator-sdk-js` v0.3.0 — hardware untested |
| Plain serial chips (FTDI 0x0403:0x6001/0x6015…, CP210x, PL2303, CH341A 0x5523, CH9102F 0x55D4, Arduino/Pico CDC) | various | per chip | — | — | — | Generic serial modes only: Arduino printer emulator (115200/9600 baud), PicNRec, Pico GB Serial (0xCAFE:0x4001, 0x2E8A:0005/0x000A) |

Live camera requires LK firmware L16 or newer and, for GBxCart RW, a physically connected CLK pin — the same rule as FlashGBX. USB id detection is only a hint: other products can share these identifiers.

### In-app firmware update (GBFlash only)

The "Update firmware" button is visible when the identified session is a GBFlash, or as a rescue when the last identified reader was a GBFlash and one is plugged in (a reader stuck in bootloader mode does not answer the app-mode query). It flashes the bundled `assets/firmware/fw_GBFlash_L16.bin` — byte-identical to FlashGBX's `fw_GBFlash.zip` `fw.bin` (L16, 39380 bytes, valid for every GBFlash PCB revision including v1.3a; FlashGBX notes v1.3 needs no cable re-plug after the update) — through the bootloader protocol ported from `hw_GBFlash.FirmwareUpdater`: `0xF1` reset at 2 Mbaud, CH340 re-enumeration, `0x21` query for the page size, `0x24` page writes (index + length + data + CRC16, retried 1 s up to 5 times), `0x23` finalize with the image CRC16 and its complement. A dedicated USB permission action is used, and reconnects/detach broadcasts are blocked while the flash runs so the port is never closed mid-update.

### Feature matrix

| Feature | GBFlash | GBxCart RW | Game Bub | Joey Jr | Generic LK | GB Operator | Plain serial |
|---|---|---|---|---|---|---|---|
| Live camera (L16 rules above) | yes | yes (CLK pin) | yes | yes | yes | yes (SDK CAMERA ops, fw 10.1.0+) | no |
| Read ROM name / Read RAM / Dump full PHOTO! ROM | yes | yes | yes | yes | yes | no (not wired yet — .sav size mismatch) | no |
| In-app firmware update | yes | no | no | no | no | no | no |
| PicNRec mode | — | — | — | — | — | — | PicNRec device |
| Pico GB Serial import | — | — | — | — | — | — | 0xCAFE:0x4001 / Pico |
| Arduino printer emulator / print over serial | — | — | — | — | — | — | any serial adapter |

### Diagnostics and test tooling

The diagnostic report (bug icon in the live view) exports a JSON to `cache/diagnostics/report_<ts>/gbcamera-diagnostic.json`: enumerated USB devices with VID:PID, identified reader + firmware capabilities, connection stage, application logs and exceptions. A crash on a previous run is offered for sharing at the next start, with the full rotating application log (rotated and current capture) attached to the share; the same complete log is shareable from Settings at any time. On Windows, `scripts/update-phone.ps1` rebuilds and reinstalls the dev app with `adb install -r` (data preserved, checksum verified), and `scripts/adb-test.ps1` adds headless testing on top: `am start --es gbcam.action live|usb|firmware|probe|calib` (debug builds only) to open the live camera, the raw USB view, flash the firmware without the dialog, sweep CH340 bauds/commands into logcat, or toggle the sensor calibration capture, plus uiautomator taps, report pull via `run-as`, and filtered logcat.

### Sensor sensitivity calibration (dual sensor capture)

The sensor-sensitivity ratio in `GbCameraFrameEncoder` (phone sensor vs 1998 M64282FP) is a hypothesis refined with a calibration capture on real hardware. While the real GB Camera live view runs through a USB reader, a debug build can also record the phone's back camera at the same time and log both sensors into one CSV:

1. Point the GB Camera and the phone's back camera at the same still scene, Auto on, lighting inside the linear range (no blown highlights on the GB view).
2. Arm the capture: `adb shell am start -n com.mraulio.gbcameramanager/.MainActivity --es gbcam.action calib` (re-run the same command to stop it; it also stops when the activity is destroyed). A toast shows the session folder.
3. Pull the session: `adb shell run-as com.mraulio.gbcameramanager tar -c files/calibration/calib_<ts> > calib.tar` (or copy per file). The folder holds `calibration.csv` — phone rows with the real CaptureResult exposure/ISO and mean luma of the 128x112 grid, GB rows with the exposure register, gain, voltage and mean 2-bit tone — plus one 128x112 PNG per second per source for visual comparison.
4. Estimate the ratio: `python scripts/analyze_calibration.py <calib_dir>` (median signal/exposure slope per sensor in the linear region; prints the suggested `SENSOR_SENSITIVITY_RATIO`).

The phone and GB rows share one monotonic clock; the analysis restricts itself to the modal ISO band (phone) and modal gain/voltage band (GB), so mixed gain steps do not pollute the fit. The estimate is per device pair and per lighting condition — rerun on another scene before changing the constant.

## UI flows

`nav_camera` and `nav_usbserial` are the same `UsbSerialFragment`; both auto-open the live camera on every arrival (you never land on the stopped reader screen). `nav_camera` is camera-first (no raw-USB mode selector, stop returns to the gallery), while `nav_usbserial` keeps the mode selector and its local stop button, so closing the live view there exposes the classic USB tools again.

```mermaid
flowchart TD
    A[App launch ACTION_MAIN] --> C[nav_camera: start destination, live auto-start]
    G[nav_gallery: Gallery grid, menu/FAB]
    USB[USB_DEVICE_ATTACHED intent] -->|candidate reader| C
    USB -->|other device| U[nav_usbserial: USB view, live auto-start]
    FILE[VIEW / SEND .sav .gbc .json ...] --> I[nav_import: import fileUri]
    G -->|FAB galleryFloatingCamera| C
    G --> E[nav_extra_gallery] & SV[nav_savmanager] & P[nav_palettes] & F[nav_frames] & B[nav_gbstorage] & SE[nav_settings] & O[nav_orientation_diagnostic]
    C --> M{Mode radio rbGroup}
    U --> M
    M -->|rbGbx| GBX[GBxCart mode: Read ROM / Read RAM / Dump full PHOTO! ROM, btnFirmwareUpdate]
    M -->|rbPicNRec| PN[PicNRec: range start/end, preview, import]
    M -->|rbPicoGbSerial| PC[Pico GB Serial buffer: tag, select, import, clear]
    M -->|rbApe / rbPrint| AR[Arduino printer emulator / print over serial]
    GBX --> LIVE[Live camera layout: preview + top bar + quick controls]
    LIVE --> TOP[top bar: status dot, reader picker, firmware update, diagnostic report, copy logs, framing grid, dither, edge]
    LIVE --> QC[quick controls: palette carousel, auto, settings, torch, panorama, stop]
    LIVE --> SH[shutter: save photo / record video / gallery button]
    SH -->|btnGbxCartLiveGallery| G
    C --> FW[Firmware update button: confirm dialog, bootloader flash, toast]
    C --> DIAG[Diagnostic report dialog: JSON preview, email share]
    U --> LOG[serial log textV + gridView]
```

### UI coherence remarks

- **One fragment, two menu entries.** Camera and USB point to the same screen, differing only by the auto-start argument. Coherent, but the firmware update and reader picker only make sense once a reader is connected; their visibility is refreshed after each connection attempt and after a flash, so on the error screen they appear only via the rescue path.
- **Firmware button exists twice** (`btnFirmwareUpdate` in the USB actions row, `btnFirmwareUpdateLive` in the live top bar) with a shared handler and visibility logic — justified because the USB actions row is hidden in live mode. The live copy is smaller (12sp vs 15sp) and lived at the far right of a `HorizontalScrollView`, where it was clipped out of the viewport on narrow phones; it was moved next to the reader picker. Worth keeping the most-used controls pinned at the left of that scroll bar.
- **Mode switching force-hides the firmware button** in every non-GBx mode, then re-shows it only when a GBFlash session exists (or the rescue pref matches). When firmware identification fails while a GBFlash can still be rescued (last identified reader + one plugged in), the USB log now appends a "reader may be stuck in bootloader mode — use Update firmware" hint, so the rescue path is discoverable on the error screen.
- **Three feedback channels**: the on-screen serial log (`textV`), toasts for transient events, and the diagnostic report dialog for persistent state. Consistent, though the report dialog duplicates the log and the copy buttons; fine as-is.
- **Status affordances are coherent**: the color-coded USB dot (connected/waiting/disconnected, with `contentDescription`) sits next to the reader picker and the firmware button in the live top bar; the USB permission flow is explained through toasts and capped retries.
- **Camera ↔ Gallery loop is symmetric**: FAB in the gallery opens the camera, the gallery button in the live view returns to the gallery. Live quick controls (palette, auto, settings, torch, panorama, stop) are grouped under the preview, shutter actions at the bottom.
- **USB view compaction**: the mode radio group is now a horizontal scroll strip instead of five stacked rows, and the mode action buttons are grouped in horizontal rows with autosizing text (Read ROM + Update firmware, Dump PHOTO! ROM + Live Camera), so the serial log and grid keep visible space on phones in portrait.
- **i18n**: live-camera/USB/firmware strings are translated in en, fr, es, de, pt-rBR and ca, including the newest strings (`firmware_update_wait_connection`, `firmware_update_rescue_hint`, `rb_ape`, `live_camera_idle`); the last hardcoded labels in the USB view (`rbApe`, `btnGbxCartLiveCamera`, live status default) now use string resources.

## Building

Clone this repo, install [Android Studio](https://developer.android.com/studio), and open the project. Install the Android SDK requested by the build.

Use the emulator to test the app or build an APK from Android Studio. Some older database states may require changes to `AppDatabase.java` migrations.

### Updating the existing development app on Windows

Requirements: Java 17, Android SDK, and an authorized ADB connection.

From the repository root, run:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\update-phone.ps1
```

- **Choose a device:** if more than one is connected, pass `-Device <adb serial>` from `adb devices`.
- **What it updates:** the already installed, enabled `com.mraulio.gbcameramanager` debug app only — the single GBCamera app on the device. It builds the current working tree and verifies the installed APK checksum.
- **Safety:** it never uninstalls or installs a missing app. Keep the same debug keystore and version code; Android rejects incompatible updates. Never install the app under a second application id: the device must hold exactly one GBCamera app.

An in-place update normally preserves app data, but it is not a backup: keep independent backups, particularly before database migrations, and avoid updating while a recording is in progress. This command is manual and does not watch files or automatically retry a failed update.

### Automatic backups

On Android 10 and newer, automatic backups are enabled by default. In Settings, allow full photo and video access and select `Download/GBCamera Manager` as the backup source; without these grants the backup reports an error. WorkManager schedules backups approximately hourly; Android may delay background work. Seven backups are stored in shared `Download/GBCamera Manager/DB Backup` alongside manual backups. They include the database, sessions, ordinary settings, accessible media in the app's standard shared folders, the configured export folder and app-private files. Directories named `DB Backup` in the configured export folder are excluded to avoid recursively copying backups. Existing files are not overwritten on restoration; files from the custom export folder are restored to `Download/GBCamera Manager/Recovered exports`. After reinstall, use **Choose a backup folder to restore** and select `Download/GBCamera Manager/DB Backup`; Android may require renewed folder access. The settings screen shows the last successful time and any error.

Android permissions and the encrypted Samba password cannot be restored after uninstall and must be configured again. Existing files that Android does not permit the app to read are not included. On older Android versions shared automatic backup is unavailable. Backups contain personal media and settings and are not encrypted; protect access to shared storage. A backup on the same phone cannot protect against loss or failure of the phone.

## Importing PHOTO! rolls

- **Current roll:** PHOTO! stores it in camera RAM. Use **Read RAM** and import those images separately.
- **Saved rolls:** up to seven 128 KiB flash slots follow the 128 KiB program ROM. Use **Dump Full PHOTO! ROM** and import the slots separately.
- The full ROM dump and all seven slot files are kept in the PHOTO ROM Dumps folder, including unrecognized slots. If none are detected, check the cartridge switch and PHOTO!'s Flash Storage menu.

Save decoding and Drive uploads run in the background.

## Live camera and video

### Capture sessions and Freebox Samba sync

Create a session in the gallery with a title and filename prefix. New live photos and videos use that prefix; the gallery inserts a titled separator for each session. Existing media remains in the gallery without being reassigned.

In **Settings → Configure Freebox Samba sync**, enter the server name or IP, share, optional directory, and Samba account. The password is encrypted with Android Keystore. When enabled, WorkManager checks hourly on an unmetered network (normally Wi-Fi) and uploads only filenames not already present in the share. Photos are sent as PNG and live recordings as MP4. **Sync now** queues the same check immediately; it still waits for unmetered connectivity. Existing remote files are not overwritten.

### Recording modes

Press the red shutter to start recording; press it again to stop and save the MP4.

- **None:** each captured frame is written once with its capture timestamp. No duplicate frames are added.
- **Smooth transitions**, **Temporal trail** and **Brightness smoothing:** preview-only effects; recordings still keep every captured frame unfiltered, so the saved MP4 matches the raw sensor.
- **Microphone:** off by default. Enable **Record sound with phone microphone** in Settings before recording and grant Android microphone permission when prompted.

### Recording pipeline and files

- Each serial frame gets a monotonic timestamp when its transfer completes. Video and audio encoding run away from the USB capture loop.
- Frames flow through a bounded 16-frame queue to the encoder, which runs away from the USB capture loop. If the encoder cannot keep up, the oldest queued frame is dropped with a warning in the log.
- Recording begins on the first frame and ends at the requested stop time; the last image is held to that time.
- Audio starts after the first video frame. It is encoded as 44.1 kHz mono AAC at 96 kb/s. Hardware timestamps are used when available; otherwise timing is estimated from the first audio read. A short silent start or sync variation is possible.
- The FPS shown in the live status is the capture FPS and also the video frame rate; every captured frame is encoded.
- On Android 10+, recordings appear in `Movies/GBCamera Manager`; a configured export folder also receives a copy. Older Android versions use the configured folder or the app's private Movies directory.

### Live controls: palette, photos, flash and sound

**Palette**

Choose a four-color palette from the quick controls. The preview changes on the next captured frame; recorded frames use the palette active when each frame arrives. With **Archive raw frames** enabled in Settings, the recording also writes a `.gbcamraw` sidecar next to the MP4 (about 1.4 MB per 10 seconds) holding every 2-bit capture; the video editor then offers **Recolor with a palette** to re-encode the saved video with the chosen palette. Recordings without the sidecar cannot be recolored.

**Photo shutter**

The white shutter saves the latest 128 × 112 sensor frame as an editable photo with its palette. It does not include the framing grid, temporal effects or the enlarged video image.

**Video shutter**

The red shutter starts and stops recording. The selected temporal effect and strength are fixed when recording starts; palette changes continue to affect incoming frames.

**Phone flash**

**Flash** controls the phone's rear LED torch, not a Game Boy Camera flash. Android may report it unavailable; the app turns it off when leaving the camera and remembers the preference for the next session.

**Framing and sensor controls**

The top strip contains the rule-of-thirds grid, dither pattern and edge-processing selectors. The grid is an overlay only. Settings provides snapped or continuous exposure, gain, output voltage, contrast, dither highlight mode and automatic exposure.

**Microphone**

Sound is optional and off by default. Enable **Record sound with phone microphone** before recording and grant Android microphone permission when prompted. See [automatic microphone gain](#microphone-gain) for the audio format and clipping protection.

The Settings panel scrolls over the lower preview without resizing it. Sensor settings, palette, Auto, exposure-step mode, microphone and flash preferences persist between sessions; the temporal effect does not — every live session starts on the untouched current frame (None), so no ghosting or fading can appear by surprise from a leftover preference, and the trail strength is the only effect setting that persists. **Restore default camera settings** resets sensor values to the default preset (65.5 ms exposure at the 20 dB calibration gain, the auto exposure's starting point) and turns Auto off without changing the palette or effects.

### Automatic exposure

Auto exposure maximizes the tone spread of the picture: it drives the Shannon entropy of the 4-tone histogram of the whole frame towards its peak, so the image keeps as many different tones on screen as possible instead of aiming at a single brightness. The entropy is invariant under tone renaming, so the same controller drives the real sensor (tone 0 = white) and the simulated phone sensor (bright luma = tone 3). The controller works on a scene model instead of probing the live image, which is what keeps it from strobing.

- **Scene model:** with a static scene and a fixed gain, the cumulative fraction of pixels below each tone threshold is a monotone function of log2(exposure), and all three thresholds slide over the same scene distribution. The controller estimates the local slopes d(cumulative)/d(log2 exposure) from the frames where the exposure actually changed, smooths them, and ages them by the exposure distance travelled, so a slope measured at one position stops being trusted once the threshold has moved away.
- **Predicted step:** each frame, a ladder of candidate exposure steps (about ×1.04 to ×1.25, up and down) is projected through the slope model into a predicted histogram, and the step with the best predicted entropy gain is applied. The walk never probes the live image back and forth: one bounded, model-chosen step per frame. Steps whose predicted gain or size falls below a perceptibility threshold hold instead, so dither noise cannot dither the exposure.
- **Discovery probes:** an empty tone beside a threshold whose aged slope still promises scene mass is probed with bounded ×1.11 strides (at most four), because the entropy saddle can hide tones the local model cannot see. A probe that finds mass resumes the walk; a failed probe undoes exactly and freezes. The same excursion runs once at freeze time when the histogram is not rich yet: the linear model underestimates the gain where a threshold is just entering dense scene mass, and the probe walks past that plateau.
- **Settling:** as soon as the entropy reaches 0.85, or after three consecutive frames the model holds, the exposure freezes. The frozen hold wakes again only after three consecutive frames at least 0.12 below the settle entropy, so dither noise and single outliers never restart the walk — a frozen exposure is what keeps the picture from flickering. When it wakes (a real scene change), the walk restarts from the current position and the slope estimates refresh from the frames of the new walk. While a recording is open the walk ramps gently (×1.15 per frame at most) and the gain ratchet pauses, because every captured frame is baked into the video and the status line marks the adapting state with "adaptation".
- **Gain:** the exposure value says nothing about scene brightness, so the gain moves only on explicit signals. A blind frame blocked at a register bound signals it: an all-bright frame at any bound means too much light or gain (gain down); an all-dark frame only means too little light when even the longest exposure cannot fill the histogram — blocked at the upper bound (gain up); at the lower bound it is indistinguishable from an over-gained bright scene, so it raises nothing. Separately, while the hold sits frozen at a short exposure (80 ms or less) with gain above the calibration value (20 dB), a calm ratchet steps the gain down one index every four frames and raises the exposure by the exact inverse ratio from the M64282FP gain table, so the total captured light stays constant while the amplification — and with it the sensor noise — decreases.
- **Blind-scene bounds:** with a single-tone frame the walk bounces between the register bounds (256 µs to 1.05 s) while the bound signals repair the gain; both cameras then re-converge and freeze.
- **Anti-flicker:** transit steps stay exact; the mains alignment is applied once at freeze time, when the frozen exposure is pulled to the nearest 10 ms multiple (one 50 Hz half period) within 1/8 of its value, so the hold sits on a mains boundary and the picture does not pulse while it is stable. The simulated phone source applies the same 10 ms alignment to the real sensor exposure it drives, so mains-lit LED and fluorescent lighting does not band or pulse.

Capture speed still degrades with long exposures the way a real Game Boy Camera's does. The status line reports measured capture FPS, exposure, gain and tone entropy ("tones" percentage); this is a control estimate, not a histogram of the palette-colored preview.

### Video image quality

The camera source is 128 × 112 pixels with an 8:7 aspect ratio.

- **Scaling:** choose the largest supported integer scale (4×, 2× or 1×). A device supporting 4× records 512 × 448 without a smoothing resize.
- **Codec:** H.264 YUV 4:2:0 at a higher bitrate for pixel art. It is still lossy, not a copy of the original 2-bit data. Keyframes are placed about once per second of video (the encoder is declared the measured capture frame rate, so hardware encoders do not stretch the GOP beyond real time), which bounds the drift of the flat palette colors between keyframes.
- **Palette:** each frame uses the palette active at capture time. Palette changes affect later frames; with the raw-frame archive enabled, the video editor can re-encode a saved recording with another palette.

### Microphone gain

When microphone audio is enabled, the app reads mono PCM and applies software gain before AAC encoding.

- Target peak: 45% of full scale (about -7 dBFS).
- Gain range: 0.05× to 4×.
- Loud peaks are attenuated immediately; quieter audio is raised smoothly, faster during roughly the first second and more slowly afterwards.

This can prevent clipping introduced by digital gain, but cannot undo distortion inside the phone microphone or input circuitry. The app does not set hardware microphone gain.

### Connect and open the camera

- Choose **Camera** in the main menu and grant USB permission if Android asks.
- The live camera is the app's home screen: `nav_camera` is the navigation graph's start destination, so a launcher start (or a fresh open with a candidate reader) lands directly on the viewfinder — with a supported FTDI, CH34x, or CDC-ACM reader connected it captures from the cartridge, otherwise it runs on the phone camera as the simulated source. The **USB Serial** menu entry behaves the same way: every arrival on that screen auto-opens the live view, and closing it there brings the mode selector back. USB IDs are shared by other hardware, so detection cannot prove a device is a GBxCart RW, GBFlash, Game Bub, or Joey Jr.
- Opening a file takes priority. Restoring an existing screen does not restart the camera.
- Connection failures appear in the camera view. The app retries every five seconds while that view is active; use **Retry now** to retry immediately or request USB permission again.

### Camera layout and navigation

- The live preview uses the available screen width. The top strip scrolls horizontally and contains the framing grid, dither selector and edge selector; manual selectors are disabled while Auto is on.
- **Viewfinder rotation:** the live preview is device-locked, like a viewfinder bolted to the camera: the frames live in one fixed portrait reference, so turning the phone turns the scene inside the picture, and the preview content and framing grid rotate only to cancel the display's own rotation (no accelerometer), keeping the correct 8:7 mapping in any interface orientation. The rotation is viewfinder-only: photos stay the raw 128 × 112 sensor frame (Game Boy photos are that format) and recordings keep every captured frame in that fixed portrait reference, like the preview effects.
- The lower strip contains Gallery, the white photo shutter and the red video shutter. Palette, Settings, Flash and Close camera are in the quick-control strip; swipe it horizontally if needed.
- Settings opens a scrollable panel over the lower preview without resizing the image. Sensor settings, palette, Auto, exposure-step mode, video effect and strength, microphone option and flash preference are remembered.
- **Restore default camera settings** resets sensor values to the default preset (65.5 ms exposure at the 20 dB calibration gain) and turns Auto off. It leaves the palette and effects unchanged. Fresh installs use the default preset; existing saved values are kept until changed.
- **Gallery** opens the most recent available media. **Close camera** returns to the USB tools. Leaving the live camera stops retries, turns the torch off and finishes any active recording.

The media viewer lets you swipe through photos, videos and saved panoramas, with a preview of the neighboring item during the transition. Tap **Edit** on a Game Boy photo to show its editing controls, or use the grid button to browse the gallery by thumbnail. In the grid, floating controls provide navigation, filters, sorting, diagnostics and the other gallery tools. Photo edits are saved as they are made. Delete removes the displayed photo, panorama or video after confirmation; other exported copies are kept, and a storage provider may refuse deletion. A panorama can be cropped into a separate PNG in Pictures/GBCamera Manager (or the app's private Pictures folder before Android 10); the original is preserved and the copy is not added to the app's gallery. When sharing a Game Boy photo, choose the export format and size before selecting an app. Video preview has a play button; **Edit** provides playback controls, frame extraction, trim handles, speeds from 0.5× to 10× and optional audio removal. Some devices may not support previewing at every speed. Saving writes a new MP4 and leaves the original intact. Loading the gallery also copies older live videos in Downloads/GBCamera Manager/Images or the currently configured export folder to Movies/GBCamera Manager on Android 10 and later; the original files are kept.

### How smooth transitions work

The Game Boy Camera produces frames at a variable rate limited by exposure and USB transfer. **Smooth transitions**, available under **Settings**, creates intermediate images between captures; it does not make the sensor capture more frames or predict actual motion. It is off by default. The preview setting can be changed during capture; a recording uses the setting selected when recording starts.

1. The capture worker reads a raw frame, timestamps it with a monotonic clock when the transfer completes, and sends it to the preview and recording paths. The preview decoder keeps only the latest pending frame if it falls behind, so the USB reader does not wait for the display.
2. The raw 2-bit pixel indices are converted to RGB using the selected palette. On arrival of a new image, the preview starts a 200 ms fade from its current appearance to the new image. For each color channel, the conceptual calculation is:

   ```text
   weight = clamp(elapsed_since_transition / 200 ms, 0, 1)
   output = (1 - weight) * previous + weight * new
   ```

    The first image is displayed immediately.

    During a fade, the previous image remains opaque while the new image is overlaid with increasing opacity. This avoids fading both layers against black, which would cause a brightness dip. Redraws are requested about every 16 ms, subject to Android scheduling. If another frame arrives mid-fade, the current blended appearance becomes the next transition's starting point.
3. The preview shows the blend; recordings do not: the encoder writes every captured frame unfiltered at its capture timestamp, so the temporal effects never end up in the saved MP4. The 30 fps blend renderer is only used when re-rendering a raw diagnostic archive.

**What to expect:** blending happens after palette conversion, so intermediate pixels may use colors outside the four-color palette. It softens jumps but can add ghosting and up to 200 ms of transition delay; it cannot remove flicker already captured. Preview and video may differ under load. Photos always use the latest raw capture, not a blended image.

**Temporal trail (experimental)** is separate from the fade and averages up to three recent palette-colored captures, but only those captured within 300 ms of the newest one: at long exposures the capture rate drops to a frame every second or more, and blending captures that far apart left multi-second ghosts of anything that moved. When the last captures are older than the window the preview shows the newest frame unchanged, so the trail quietly becomes a no-op instead of a trail.

- At 100% strength, the newest, previous and oldest frames weigh 50%, 30% and 20%. At 0%, only the newest is used; intermediate settings scale the older-frame weights.
- Missing history uses the newest frame. History resets after a gap over two seconds, when preview effect/strength changes, and at recording start.
- The trail updates on capture and holds between frames. It does not predict motion or increase capture FPS. Moving subjects leave trails; palette changes can briefly mix colors.
- Preview changes immediately, while video uses the selected mode and strength from recording start. Photos are unfiltered. Choose **None**, **Smooth transitions**, **Temporal trail** or **Brightness smoothing** to compare.

**Brightness smoothing** addresses the same flicker as the fade — auto-exposure steps that pop the image brightness frame to frame — without blending anything spatially. A slow servo tracks the mean luminance of the raw 2-bit frames (time constant about 1.5 s) and scales the four palette colors by a gain that compensates the difference between the current frame and that reference, so a sudden exposure change shows up as a gentle brightness ramp instead of a pop.

- The displayed frame is always the current capture: no ghosting, no remanence, nothing spatially mixed. Only the palette colors are scaled (linearly, with black and white preserved at the extremes).
- The gain is clamped to 0.6×–1.6× and limited to ±3% per frame; near-black frames carry no measurable signal and leave the servo holding its current gain.
- It corrects the average brightness only: content that shifts between light and dark regions still changes pixel-for-pixel, just without the global luma pop. Extreme exposure steps larger than the gain range remain visible.
- Like the other temporal effects it is preview-only: photos and recordings always keep the unmodified palette.

The grid icon toggles a rule-of-thirds framing overlay on the preview. It is remembered between sessions and is not included in saved photos or videos.

Open a live video, choose **Edit**, then use the playback controls to select a moment and **Extract an image** to save its decoded frame as a PNG. On Android 10 and later the PNG is stored in the phone gallery under Pictures/GBCamera Manager; on older Android versions it is stored in the app's private Pictures folder. It retains the colors encoded in the MP4 and is not added to the app's editable Game Boy photo database.

Debug and release builds use the same application ID (`com.mraulio.gbcameramanager`) so that a development APK can update the installed app without removing its data. Android requires the APK to be signed with the same certificate as the installed app. When release signing is configured, both builds use that key; otherwise they use the local debug key.

The GitHub release workflow requires a persistent release keystore in the `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` secrets. It will not publish a release using the runner's temporary debug key.

### Google Drive setup

Drive upload requires a Google Cloud project with the Drive API enabled, an OAuth consent screen, and an Android OAuth client for the application ID and signing certificate SHA-1.

- Add the account as a consent-screen test user while the app is in testing.
- Register each signing certificate used by the app, including the Play app-signing certificate if applicable.
- On Windows, run `gradlew.bat :app:signingReport` to find the package and SHA-1. See Google's [authorization setup](https://developer.android.com/identity/authorization).

Cloud configuration and authorization cannot be completed by a code change alone.

## Libraries used
* [Gameboycameralib](https://github.com/KodeMunkie/gameboycameralib) to decode images, modified to work on Android and adapted to my needs.
* Serial communication: [https://github.com/mik3y/usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android).
* [Color picker](https://github.com/QuadFlask/colorpicker).
* [UnicodeExifInterface](https://github.com/ddyos/UnicodeExifInterface) to save Unicode chars in the User Comments Exif tag. Modified for recent Android APIs.
  
## Special thanks
* [Raphaël Boichot](https://github.com/Raphael-Boichot), for testing, French translations and help implementing some of his great projects as features, such as the [Printer Paper Simulation](https://github.com/Raphael-Boichot/GameboyPrinterPaperSimulation) and the [Arduino interface](https://github.com/Raphael-Boichot/PC-to-Game-Boy-Printer-interface) to print on real Game Boy Printer hardware. 
* [Andreas Hahn](https://github.com/HerrZatacke), for inspiration on his [Game Boy Camera Gallery](https://github.com/HerrZatacke/gb-printer-web), [base palettes](https://www.npmjs.com/package/gb-palettes), German translation and many constructive talks about the Game Boy Camera and compatibility with his gallery.
* [Lesserkuma](https://github.com/lesserkuma), for the great help with the [GBxCart communication protocol](https://github.com/lesserkuma/FlashGBX/blob/master/FlashGBX/hw_GBxCartRW.py) needed, sharing a [reduced version of the Python code](https://github.com/Mraulio/GBCamera-Android-Manager/blob/main/resourcesGithub/gbxcartrw_gbcamera.py) and guiding me through some issues I encountered.
* [Rafael Zenaro](https://github.com/zenaro147), for the Brazilian Portuguese translations and printing tests on real hardware.
* The [Game Boy Camera Club Discord](http://gameboy.camera) community for their continued support and inspiration on the amazing projects they create.
* [KuestenKeks](https://github.com/KuestenKeks), for German translation and feedback.

## License
As the project uses different libraries with different licenses I'll try to adapt it. Please contact me if there is any problem.
* Everything under the folder [gameboycameralib](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/gameboycameralib) is licensed under [APGL](https://www.gnu.org/licenses/#AGPL).
* The modified [UnicodeExifInterface](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/utils/UnicodeExifInterrace.java) is licensed under [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
* Everything else, including my own work is [MIT Licensed](https://opensource.org/license/mit/).

## Contact
You may find me in my Instagram account [@gbcameroid](https://www.instagram.com/gbcameroid/) and on the [Game Boy Camera Club Discord](http://gameboy.camera) as @Mraulio. There is a dedicated forum channel in the Discord server to this app. Feel free to reach out.

## Some useful info
  * [Gameboy 2BPP Graphics Format](https://www.huderlem.com/demos/gameboy2bpp.html) info.
  * Some info on the deleted images [here](https://www.insidegadgets.com/2017/07/11/learning-about-gameboy-camera-saves-and-converting-stored-images-to-bitmap/).
  * More info on deleted images and order in the sav [here](https://github.com/Raphael-Boichot/Inject-pictures-in-your-Game-Boy-Camera-saves#part-1-injecting-custom-pictures-into-the-save).
  * [Structure of the Game Boy Camera Save Data](https://funtography.online/wiki/Structure_of_the_Game_Boy_Camera_Save_Data)

## Live camera screenshots

![Live preview with the framing grid, automatic exposure status and capture controls](docs/screenshots/live-camera.png)

The status values are from one real capture session and vary with the scene, exposure and reader speed.

![Live palette picker showing the available four-color palettes](docs/screenshots/live-camera-palettes.png)

Palette selection updates the preview on the next captured frame. While recording, each incoming frame uses the palette selected at that moment.

![Live camera settings panel with automatic exposure, microphone and temporal effect controls](docs/screenshots/live-camera-settings.png)
