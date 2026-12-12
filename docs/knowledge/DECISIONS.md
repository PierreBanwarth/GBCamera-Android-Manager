# Technical Decisions

Recorded decisions with their rationale. Each entry states the decision, the
reason and its evidence. New decisions should be appended with a date.

## 1. Protocol classes per reader (fork work, 2025-12)

**Decision:** replace the single monolithic GBxCart code path with a
`ReaderProtocol` abstraction and one class per reader
(`GbxCartRwProtocol`, `GBFlashProtocol`, `GameBubProtocol`, `JoeyJrProtocol`,
`GenericLkProtocol`) resolved from USB IDs **and** firmware identity.
**Why:** readers sharing the CH340 VID/PID (GBFlash vs GBxCart RW) or behaving
differently at the USB level (Game Bub 64-byte write rule, Joey Jr handshake)
cannot be distinguished by USB IDs alone. The firmware device name wins over
USB IDs in `ReaderProtocols.resolve()`.
**Evidence:** `gbxcart/ReaderProtocols.java`, README "Supported USB readers".

## 2. Per-port immutable device sessions

**Decision:** store firmware capabilities and the `CameraClockProfile` in an
immutable `DeviceSession` keyed by `UsbSerialPort` (`WeakHashMap`), invalidated
on close, detach, failed identification, or firmware-update completion.
**Why:** settings from one reader must never leak into another connection, and
composite CDC devices expose several ports that must be probed independently.
**Evidence:** `GBxCartCommands.java` session map; README detection section.

## 3. Clone-tolerant CH34x port wrapper

**Decision:** open CH34x ports through `CompatibleCh34xSerialPort` instead of
the stock driver port, and add an explicit `CH9102F (1A86:55D4)` probe-table
entry.
**Why:** CH340 clones reject the stock init sequence #1 (`0xEC`); the
usb-serial-for-android library only self-probes CH340/CH341A PIDs.
**Evidence:** `ui/usbserial/CompatibleCh34xSerialPort.java`,
`CameraUsbDevices.findAllDrivers`, `GBFlashFirmwareUpdater` comment.

## 4. Exposure-derived 1 MHz clock burst (no polling profile shipped)

**Decision:** all live-capable clock profiles use a single exposure-derived
clock burst (`clockTogglesPerPoll = 0`); count =
`32446 + 16 * (exposureUs >> 4) + 1024` (+512 depending on edge operation).
**Why:** matches FlashGBX's exposure-derived 1 MHz clock sequence; the polling
mode remains implemented but unused.
**Evidence:** `CameraClockProfile.java`, `GBxCartCommands.cameraCaptureClockCount()`.

## 5. GBFlash sessions run at 2 Mbaud

**Decision:** probe and run GBFlash sessions at 2 Mbaud (no baud-switch
command), keeping cart reads off 1 Mbaud.
**Why:** our original note attributed this to FlashGBX `max_baud = 2000000`.
The FlashGBX v5.2.1 cross-check (`docs/knowledge/FLASHGBX_REFERENCE.md`)
showed the "1 Mbaud reads return zeros" claim is **not in the FlashGBX
source**, and FlashGBX's GUI actually defaults to a 1 Mbaud limit. The 2 Mbaud
choice stays — it works in practice (capture reached `frame_sram_read`, see
`bug_report/INDEX.md`) — but its rationale is now our own empirical choice,
not a FlashGBX citation. Confidence: verified (app behavior) / hypothesis
(1 Mbaud failure).
**Evidence:** `GBFlashProtocol.java`; `context/FlashGBX-master/FlashGBX/hw_GBFlash.py`,
`FlashGBX_GUI.py` (LimitBaudRate default).

## 6. Debug builds use an isolated application id

**Decision:** debug builds installed on the owner's phone use the
`com.mraulio.gbcameramanager.isolatedtest` suffix (`scripts/isolated-debug.gradle`)
and are updated in place with `adb install -r` (never uninstalled).
**Why:** parallel install protects release data while keeping a fast,
data-preserving debug loop.
**Evidence:** `scripts/adb-test.ps1`, `scripts/update-phone.ps1`.

## 7. Diagnostics are manual and sanitized

**Decision:** diagnostic reports (JSON v6) are written to private cache,
reviewed by the user, shared manually by email; credentials/paths are redacted;
retention 7 days.
**Why:** privacy — no automatic upload, no personal data in reports.
**Evidence:** `diagnostics/` package, `docs/diagnostic-report-schema.md`.

## 8. Documentation-first knowledge base (2025-12)

**Decision:** agents document USB/protocol knowledge in `docs/knowledge/` +
`docs/data/` with explicit confidence levels; never invent hardware facts.
The authoritative cross-check against the FlashGBX v5.2.1 reference source
(shipped in `context/FlashGBX-master/`) lives in
`docs/knowledge/FLASHGBX_REFERENCE.md`; discrepancies found there are tracked
as open issues, never silently "fixed".
**Why:** several readers and clone variants exist; wrong protocol assumptions
can brick hardware or corrupt cartridges.
**Evidence:** this file set; AGENTS.md §4.

## 9. SerialLink abstraction and software reader simulator (2025-12)

**Decision:** protocol classes (`GBxCartCommands`, `PicNRecCommands`,
`PicoGbSerialCommands`) depend on the new `SerialLink` interface instead of
usb-serial-for-android's `UsbSerialPort`; `UsbSerialLink.wrap(port)` adapts the
real port. A JVM-side `SimulatedReader` implements the same interface and
replays frames captured from physical readers
(`docs/data/simulator_frames.json`).
**Why:** decouples protocol logic from USB so it can be tested on the JVM with
no device and no reader; the simulator lets us exercise readers we do not own
using real captured data only (no synthesized protocol bytes).
**Scope:** phases 3 (in-app debug toggle) and 4 (PC-side reader lab) were
considered and deferred, not rejected. `GBFlashFirmwareUpdater` stays on
`UsbSerialPort` on purpose: it depends on USB re-enumeration, which cannot be
simulated at the `SerialLink` level.
**Evidence:** `gbxcart/SerialLink.java`, `gbxcart/UsbSerialLink.java`,
`gbxcart/SimulatedReader.java`, `SimulatedReaderTest` (10 JVM tests),
`docs/knowledge/USB_PROTOCOLS.md` (simulator section).
