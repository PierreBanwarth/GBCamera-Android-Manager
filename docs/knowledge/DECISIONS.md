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

## 6. Debug builds use an isolated application id (SUPERSEDED 2026-12-14)

**Decision (2026-12-14, owner's explicit requirement):** ONE app only.
Debug builds are installed on the owner's phone under the plain application id
`com.mraulio.gbcameramanager` and updated in place with `adb install -r`
(never uninstalled). Installing the app under any other application id on the
owner's device is forbidden. `scripts/isolated-debug.gradle` and the
`.isolatedtest` suffix were removed on 2026-12-14 after the isolated copy left
two app icons on the owner's device; `scripts/update-phone.ps1`,
`scripts/adb-test.ps1`, `scripts/run-ui-tests.ps1`, `scripts/run-ui-crawler.ps1`
and `scripts/panorama_lab.py` now target `com.mraulio.gbcameramanager`.
**Why:** the owner rejected the duplicate app icon created by the parallel
install. Instrumented tests and the crawler now run against the app holding the
real gallery data, so test runs must be checked for data mutations first
(see AGENTS.md §6).
**Evidence:** `scripts/update-phone.ps1`, `AGENTS.md` §6.

<details><summary>Superseded decision (2026-12-13, historical)</summary>

Debug builds installed on the owner's phone used the
`com.mraulio.gbcameramanager.isolatedtest` suffix (`scripts/isolated-debug.gradle`)
and were updated in place with `adb install -r` (never uninstalled), to protect
release data while keeping a fast, data-preserving debug loop.
</details>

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

## 10. Live camera "None" edge is N=0 with the 2-D selection (2026-12)

**Decision:** the live camera edge option "None" writes camera register 1 as
N=0 with VH=11 (`0x60 | gain`, e.g. `0x64` at gain 4) instead of the datasheet
VH=00 encoding (`0x00 | gain`).
**Why:** the M64282FP datasheet requires the N bit for every edge
extraction/enhancement mode, so VH=00 with N=1 is not a defined combination;
on tested hardware (GBFlash + GB Camera, 2026-12-12) it returns persistent
all-white frames, and so does VH=01 (Horizontal) at exposures 560 us to
5.01 ms. FlashGBX only ever writes VH=11 and toggles N (`0xE4`/`0x24`), so
N=0 + VH=11 is the reference-consistent way to say "no edge". Horizontal
keeps its datasheet value and remains broken on tested hardware
(see `docs/data/known_issues.json`, edge-modes entry).
**Evidence:** `GBxCartCommands.LiveCameraSettings.edgeModeRegister`,
`ClockToggleCommandTest.noEdgeOperationDisablesTheNBitWithThe2DSelection`,
hardware session captures `.vibe/live_67-live_75.png`.

## 11. GB Operator integration from the official SDK, not FlashGBX (2026-12)

**Decision:** integrate the Epilogue GB Operator as its own
`ReaderProtocol`/command pair (`epilogue-operator`) from the official SDK
`epilogue-co/operator-sdk-js` v0.3.0, wired only for identification (PING +
GET_INFO) and live camera (CART_STATUS → ROM-header type check →
CAMERA_START/CAPTURE/STOP). Save dumping and writing are deliberately not
wired yet.
**Why:** FlashGBX does not support the GB Operator at all (no mention in
`context/FlashGBX-master/`), so the SDK is the only primary reference. The
app's `.sav` format expects 131072 bytes while the Operator reports
SRAM_96K = 98304 — a format decision that needs a physical reader to settle;
SAVE_WRITE is never wired without a destructive test.
**Evidence / confidence:** wire protocol `documented` (SDK protocol.ts,
camera.ts, usb.ts; clones at `.vibe/epilogue-research/`, not committed);
exposure register = µs>>4 and gain register = `GAIN_REGISTER_VALUES[gain]`
are `hypothesis` mappings (exact fit for the SDK maximum 1048560 µs → 0xFFFF,
unverified on hardware); no Operator hardware owned, so physical validation is
`none recorded` (`DEVICE_COMPATIBILITY.md`). JVM-tested via
`EpilogueOperatorProtocolTest` (14 tests, scripted fake firmware).
**Evidence files:** `gbxcart/EpilogueOperatorCommands.java`,
`gbxcart/EpilogueOperatorProtocol.java`, `gbxcart/GBxCartCommands.java`
(`identifyEpilogueOperator`, `LiveCameraAsyncTask` operator branch),
`ui/usbserial/CameraUsbDevices.java`, `res/xml/usb_device_filter.xml`,
`docs/knowledge/USB_PROTOCOLS.md` (Operator section).

## 12. Entropy walk freezes at its best point in bimodal scenes (2026-12)

**Decision:** the auto-exposure walk records its best point (entropy,
exposure) and, after 8 consecutive model steps without a new best while a
best is on record, stops following the slope model's predictions, returns to
the best point with the usual bounded steps (recording ramp respected) and
settles there with the regular flicker snap. Wake (a real scene change)
invalidates the recorded best point.
**Why:** in strongly bimodal scenes the scene mass crosses a tone threshold
in one block; the slope model (slopes clamped at `SLOPE_MAGNITUDE_CAP`)
predicts the step splits that block over two tones, so the predicted entropy
gain never materializes and the walk inverts direction every frame — a
permanent clipped-state strobe, reproduced on a real session (2026-12-18,
phone-simulated source: dark room + LED strip + bright monitors, 24/88 saved
photos single-tone, mean tone per frame swinging 0.02↔3.0). With the scene's
entropy ceiling below `SETTLE_ENTROPY` the walk can never settle on its own;
stability at the best point beats chasing an unreachable optimum.
**Minimality:** purely additive (3 session fields, 1 constant, 1 method, 2
insertion points); inert by construction in healthy walks (worst healthy
stall measured across the existing scenarios: 6 steps) and in blind-scene
recovery (the model branch is never reached). All 49 pre-existing
`LiveAutoExposureTest` scenarios unchanged.
**Evidence:** `gbxcart/LiveAutoExposure.java` (`WALK_STALL_LIMIT`,
`freezeAtBest`, session fields `bestWalkEntropy`/`bestWalkExposure`/
`walkStallFrames`), `LiveAutoExposureTest` (bimodal reproduction + freeze +
120-frame stability + wake tests), real-session analysis in the 2026-12-18
hardware checkpoint (88-photo burst from the owner's Fairphone, analyzed
locally, not committed). Confidence: verified on JVM reproduction; hardware
validation of the fix pending (phone-simulated source first, real M64282FP
reader when available).
