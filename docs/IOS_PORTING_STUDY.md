# iOS Porting Study (GB Camera Manager on iPhone / iPad)

Status: study only — no code, no commitment. Written 2026-12-12.
Confidence levels follow the repository convention (`verified` = read in this
repo's code or measured here; `documented` = reliable public documentation,
cited; `hypothesis` = reasoned estimate, unverified).

## 1. Executive summary

A straight port of this Android app to iPhone is **blocked by Apple's USB
policy, not by our code**: iOS gives apps no public API to talk to arbitrary
USB CDC-ACM serial devices, and every reader this app supports (GBxCart RW,
GBFlash CH340/CDC, Game Bub, Joey Jr, GB Operator) presents itself to the
phone as exactly such a device. Three credible paths exist, in increasing
order of effort:

| Path | iPhone? | New hardware | Effort | Verdict |
|---|---|---|---|---|
| A. iPad (M-series) + DriverKit `SerialDriverKit` | no (iPad only) | M-series iPad + Apple DriverKit entitlement | high | Feasible but constrained and approval-gated |
| B. Wi-Fi serial bridge (ESP32/Pico W class) + native iOS app | yes | one small bridge device | medium | **Recommended** — also benefits Android/desktop |
| C. PC/Web-Serial companion + iOS gallery app | yes | none | medium-low | Partial port; camera stays on the PC |

The protocol core of this app is small, JVM-tested and Android-free
(~2,300 lines, measured in §4), and its `SerialLink` abstraction was designed
exactly so the transport can be swapped — a TCP bridge plugs in behind the
same interface. The expensive part of a port is the UI (≈ 28,000 lines) and
the platform services (Room, MediaCodec, WorkManager, jcifs-ng), all of which
must be rewritten against AVFoundation/CoreData/BGTaskScheduler equivalents.

## 2. The hard constraint: USB serial on iOS (sourced)

- **iPhone, any USB-C or Lightning model:** apps cannot open arbitrary USB
  devices. USB serial devices are not routed to apps by any high-level API;
  only MFi-program accessories speaking protocols approved by Apple are
  exposed through `ExternalAccessory`
  (Apple Developer Forums thread 655527, "Protocol availability
  inconsistencies" — Apple engineer guidance in thread; confidence
  `documented`).
- **DriverKit (custom USB drivers) exists on iPadOS but not iOS:** the base
  DriverKit framework "is available in macOS … and in iPadOS for devices with
  an M-series chip" (Apple, DriverKit documentation page), and
  `SerialDriverKit` covers CDC-ACM-style serial (Apple Developer Forums,
  SerialDriverKit tag; WWDC22 session 110373 "Bring your driver to iPad with
  DriverKit"). A request to bring DriverKit to USB-C iPhones was answered
  with no commitment (Apple Developer Forums thread 737447). Confidence:
  `documented`.
- **Web Serial (browser path):** Safari does not implement the Web Serial API
  on iOS, iPadOS or macOS — no iOS browser can open serial ports (MDN Web
  Serial API + caniuse `web-serial`; WebKit has an opposed standards
  position). This also rules out a web-app-only port targeting iPhones.
  Confidence: `documented`.
- **MFi custom-hardware path:** Redpark sells an MFi USB-C serial cable whose
  use is tied to the Redpark SDK and to apps distributed via Apple Business /
  School Manager (Apple Developer Forums thread 737447). Real for enterprise
  deployments, not for a personal open-source app. Confidence: `documented`.

Consequence: with the readers currently in `docs/data/usb_ids.json`, an
iPhone app has **no direct serial transport available at any price**. The
port question therefore reduces to "which transport do we add".

## 3. Hardware architectures for the iOS path

### Path A — iPad + DriverKit (native USB, iPad only)

- Requires an M-series iPad (iPadOS 16+ for DriverKit), a `SerialDriverKit`
  driver matching each reader (CDC-ACM readers: one driver; CH34x readers
  CH340/CH341A/CH9102F: likely one `USBDriverKit` driver each), and a
  DriverKit entitlement granted by Apple per driver (`documented`).
- The app-side serial stack then resembles today's: open, set baud, read,
  write — but baud switching, clone-tolerant CH34x init and 2 Mbaud sessions
  would have to be re-validated per driver (nothing in this repo validates
  Apple's serial driver behavior; `hypothesis`).
- Costs an M-series iPad and weeks of driver work for a device the owner does
  not use as their camera tool today. Not recommended as a first step.

### Path B — Wi-Fi serial bridge (recommended)

A small bridge (ESP32 or RP2040 + Wi-Fi, e.g. Pico W) sits between the USB
reader and the phone: USB host (or USB device passthrough) on one side, a
plain TCP socket on the other. The iOS app connects over the local network
(`Network.framework`); the protocol code is unchanged.

- The app already has the right seam: `gbxcart/SerialLink.java` is the
  transport interface implemented by `UsbSerialLink` and `SimulatedReader`
  (`verified`); a `TcpSerialLink` is one more implementation. The JVM test
  suite (`SimulatedReaderTest`, `EpilogueOperatorProtocolTest`, 2,666 lines)
  keeps running unchanged against a scripted device.
- Bandwidth: the fastest reader sessions run at 2 Mbaud = 250 KB/s
  (`verified`, `GBFlashProtocol`/`GameBubProtocol`); ordinary Wi-Fi carries
  several MB/s, so a Wi-Fi bridge is comfortable. A BLE bridge is **not**:
  practical BLE throughput is well below 2 Mbit/s sustained
  (`hypothesis`, to be measured) — BLE would only suit the GB Operator,
  which runs at 115200 (`verified`, `EpilogueOperatorProtocol`).
- Latency: live camera is a paced request/response loop; captures take on the
  order of 0.1–0.5 s, so a few ms of Wi-Fi round-trip per exchange should be
  invisible. Unverified — needs a bench test before committing (`hypothesis`).
- Bridge firmware is a real but bounded project (USB CDC host stack at 2
  Mbaud on ESP32-class silicon is known-feasible; `hypothesis` until
  prototyped). Bonus: the same bridge serves Android, desktop and the
  Operator; and it isolates the reader from phone USB quirks entirely.

### Path C — PC/Web companion + iOS gallery app

The PC (Chrome/Edge desktop) talks to the reader through the Web Serial API
(`documented`, MDN); the iPhone app handles gallery, palette editing,
`.sav` import/export, printing prep and Samba/backup consumption over the
network. No bridge hardware, no serial code on iOS, smallest viable iOS app —
but the phone stops being the capture device, which is the core of this app.

## 4. What the port actually costs (measured in this repo)

Line counts measured on `main` (2026-12-12, `wc -l` over
`app/src/main/java/com/mraulio/gbcameramanager/`); Android coupling checked
by grepping `import android`/`androidx` per file (`verified`).

| Package | Lines | Android-coupled? | iOS port strategy |
|---|---|---|---|
| `gbxcart/` (total) | 6,802 | 8 files are (serial glue, MediaCodec audio/video, Log) | see split below |
| — protocol core (SerialLink, protocols, profiles, auto-exposure, effects, SimulatedReader) | 2,322 | **no** (0 android imports) | Share as-is via Kotlin Multiplatform, or port to Swift (~2–3 k lines) |
| — capture orchestration (`GBxCartCommands.LiveCameraAsyncTask`, firmware update) | ~4,480 | `android.util.Log`, handler glue | Port logic, replace logging/threading |
| — video/audio recording (`LiveVideoEncoder`, `LiveAudioRecorder`, muxer) | ~1,100 | MediaCodec/MediaMuxer | Rewrite on AVFoundation/VideoToolbox |
| `ui/` (all fragments, dialogs, adapters) | 28,089 | yes | Full SwiftUI/UIKit rewrite — the dominant cost |
| `utils/` | 14,321 | mixed (composition not reviewed in this study) | Port case by case |
| `model/` | 796 | partially (Room annotations) | Plain data + new persistence |
| `gameboycameralib/` (codecs, save extractor) | 853 | mostly `android.graphics.Bitmap` | Decouple Bitmap from decode/encode, then share/port |
| `db/` (Room, v10) | 401 | Room | GRDB/Core Data/SwiftData |
| `sessions/`, `sensor/`, `backup/`, `samba/`, `diagnostics/` | 3,576 | yes (SensorManager, WorkManager, jcifs-ng) | Port per feature; Samba has no first-class iOS equivalent — re-scope |
| `MainActivity.java` | 898 | yes | N/A (SwiftUI app lifecycle) |
| JVM tests (`app/src/test`) | 2,666 | no | Run unchanged against the shared core (KMP) |

Reading: the reusable, already-tested heart is ≈ 2.3 k lines + 2.7 k lines of
tests; everything Android-specific that a port must redo is ≈ 50 k lines of
UI, storage, media and services.

### Sharing strategy

- **Kotlin Multiplatform (KMP):** the protocol core and tests move to a
  `commonMain` source set with a `SerialLink` expect/actual; iOS gets the
  battle-tested byte-level code and the JVM tests keep covering it. The core
  is already Java-with-no-Android, which is the hard part of KMP extraction
  (`verified`: zero android imports in the 2,322-line core).
- **Full Swift:** cleaner long-term, but byte protocols are exactly where
  transcription bugs live (CRC framing, 64-byte ACK windows, FF escaping);
  re-deriving them in Swift doubles the risk surface for no user-visible gain.

### Platform feature mapping (to verify during any real port — all `hypothesis` today)

| Android today | iOS equivalent | Notes |
|---|---|---|
| usb-serial-for-android + UsbManager | (nothing) / Network.framework over bridge | The §2 blocker |
| MediaCodec + MediaMuxer (H.264 live video) | AVAssetWriter / VideoToolbox | Encoder settings exist for pixel-art bitrates |
| Room DB v10 | GRDB / SwiftData | Schema export/simplification needed |
| WorkManager hourly backup | BGTaskScheduler | iOS scheduling is opportunistic, not hourly-exact |
| jcifs-ng Samba sync | third-party SMB library or drop feature | Re-scope candidate |
| SensorManager panorama orientation | CoreMotion | Direct equivalent |
| Material 3 + GB palette | SwiftUI theme | v1.6.0 palette work ports conceptually |

### Distribution (owner is in the EU)

- App Store is the normal path; a Wi-Fi-bridge app needs no special
  entitlement (multicast/network extensions would; plain TCP does not —
  `hypothesis` for exact entitlement needs, to confirm at provisioning time).
- Personal install without App Store: Xcode free provisioning re-signs every
  7 days; the paid Apple Developer Program extends this to 1 year per
  profile (`documented`, Apple personal-team provisioning docs).
- EU alternative marketplaces / web distribution are gated on scale criteria
  (e.g. 1 M+ first annual installs for web distribution, letter of credit for
  marketplaces) — irrelevant at this project's scale (Apple, "Changes for
  apps in the European Union"; `documented`).

## 5. Effort estimates (hypothesis, no hardware validated)

| Scenario | Scope | Estimate |
|---|---|---|
| C. iOS gallery/edit app (no capture) | UI subset + storage + codecs | 4–8 weeks part-time |
| B. Bridge firmware (ESP32/Pico W, USB host CDC @ 2 Mbaud, TCP) | new embedded project | 2–6 weeks, then hardware bring-up per reader |
| B. iOS live-camera app on top of C | TcpSerialLink + capture port + live UI | 6–12 weeks |
| A. iPad DriverKit native USB | 1–3 drivers + entitlement + iPad app | 3–6 months, approval-gated |

## 6. Recommendation

1. Do **not** start an iPhone app against USB: there is no transport, and no
   announcement changes that for arbitrary CDC devices.
2. If iPhone capture is genuinely wanted: prototype **Path B** — first a
   `TcpSerialLink` in the Android app + a €10 ESP32 bridge over the
   *existing* GBFlash/Operator (115200–2 Mbaud), measured end-to-end before
   writing any Swift. This de-risks the transport with tools we already have.
3. Keep the protocol core Android-free (it already is) and consider the KMP
   extraction only once Path B is proven; the JVM test suite is the safety
   net that makes either sharing strategy cheap.
4. Path A (iPad DriverKit) remains documented as the only native-USB Apple
   option; revisit only if a supported iPad and an approved driver become
   realistic.

## 7. Open questions

- Actual BLE throughput for a possible Operator-only BLE bridge (measured —
  §3 Path B).
- Wi-Fi round-trip tolerance of the LK capture loop (clock-burst pacing over
  TCP; needs a bench test with a real reader).
- Bridge-side USB host stack: which of the five readers' USB behaviors
  (baud switching, CH34x clone init, Game Bub 64-byte write rule) a bridge
  must reproduce — ideally none, if the bridge exposes raw USB-serial
  passthrough rather than re-implementing drivers.
- `utils/` package composition (14.3 k lines) was sized but not itemized in
  this study.

## 8. Sources

- Apple Developer Forums thread 655527 — USB serial not exposed to iOS apps;
  MFi/ExternalAccessory guidance.
- Apple — DriverKit framework page: macOS + iPadOS (M-series) availability;
  SerialDriverKit family.
- Apple Developer Forums thread 737447 — "DriverKit Support on USB-C
  iPhones" (no commitment); Redpark serial cable / ABM-ASM distribution note.
- WWDC22 session 110373 — "Bring your driver to iPad with DriverKit".
- MDN Web Serial API; caniuse `web-serial` — no Safari support on iOS/iPadOS;
  WebKit opposed standards position.
- Apple — "Changes for apps in the European Union" (developer.apple.com):
  alternative marketplace / web distribution thresholds.
- This repository: `docs/knowledge/ANDROID_ARCHITECTURE.md`,
  `docs/knowledge/USB_ARCHITECTURE.md`, `gbxcart/SerialLink.java`,
  `docs/data/usb_ids.json`, line counts measured 2026-12-12.
