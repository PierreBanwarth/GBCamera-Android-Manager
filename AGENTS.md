# AGENTS.md — GBCamera-Android-Manager

This file is the shared source of truth for AI agents working on this repository
(Mistral Vibe, GitHub Copilot, and others). Read it before making any change.
It only states verified facts about the project, or rules given by the owner.
Facts about hardware and USB protocols carry an explicit confidence level — see
`docs/knowledge/` and `docs/data/`.

## 1. Project identity

- Native Android application written in **Java** (no Kotlin source in the app code).
- Purpose: manage Game Boy Camera cartridges from an Android phone — photo/video
  gallery, cartridge import, printing — plus a **live camera** that streams the
  Game Boy Camera sensor over a USB serial reader (GBxCart RW, GBFlash, Game Bub,
  Joey Jr, generic LK-firmware readers).
- This is an existing, working project: preserve its architecture and technical
  choices. No global rewrites, no framework migrations, no Kotlin introduction
  without explicit justification from the owner.

## 2. Technical facts (verified in the repository)

| Item | Value |
|---|---|
| Language | Java (source/target compatibility Java 17) |
| Build | Gradle 9.4.1 (wrapper), Android Gradle Plugin 9.2.1 |
| SDK | compileSdk 36, minSdk 23, targetSdk 35 |
| Version | 1.9.5.1 (versionCode 54) — `gradle.properties` (`app.versionName`, `app.versionCode`) |
| CI JDK | Temurin 21 (`.github/workflows/android-release.yml`) |
| Persistence | Room 2.5.0, database version 10 (`db/AppDatabase.java`), schemas in `app/schemas/` |
| USB serial | `com.github.mik3y:usb-serial-for-android:3.10.0` (JitPack) |
| UI | View binding, Material 1.10.0, Navigation 2.5.3, single activity (`MainActivity`) + fragments |
| Orientation | follows the system rotation (no portrait lock); `MainActivity` handles orientation config changes itself, so a turn never recreates the activity or the fragments — never add code that assumes portrait |
| Tests | JUnit 4.13.2 (unit, `app/src/test`), Espresso/androidx.test (instrumented, `app/src/androidTest`) |
| Package | `com.mraulio.gbcameramanager` — exactly ONE app on the owner's device, see §6 |

**The live view is the app's home screen (owner's explicit requirement):** every
arrival on the camera/reader screen — `nav_camera` (start destination) and
`nav_usbserial`, the same `UsbSerialFragment` — auto-opens the live view. No
entry point may land on the stopped reader screen. On `nav_usbserial` only the
live camera starts (the raw-USB mode selector must stay reachable once the user
closes it); on `nav_camera` the auto-start also switches to the GBxCart mode
controls and stop returns to the gallery. A live view closed by the user never
restarts on its own while the user stays on the same screen instance; it
restarts on the next arrival. Reopening the app itself (activity resume after
it was stopped: home, screen off, launcher relaunch) also re-opens the live
view — on the reader when one is connected, on the phone camera otherwise —
so opening the app never lands on the stopped reader screen. Preserve this
rule in any navigation change.

Key source roots (under `app/src/main/java/com/mraulio/gbcameramanager/`):

- `gbxcart/` — reader protocols, firmware identification, live-camera capture,
  clock profiles, GBFlash firmware updater.
- `ui/usbserial/` — USB detection (`CameraUsbDevices`), connection UI
  (`UsbSerialFragment`), live camera preferences and helpers.
- `sessions/`, `sensor/`, `diagnostics/`, `db/`, `model/`, `backup/`, `samba/` —
  capture orchestration, orientation sensors, diagnostic reports, Room database,
  backups, Samba sync.

## 3. Build, test and verify

```bash
./gradlew assembleDebug        # debug APK (app/build/outputs/apk/debug/)
./gradlew assembleRelease      # release APK (debug-signed unless signing env vars are set)
./gradlew testDebugUnitTest    # unit tests
./gradlew connectedDebugAndroidTest  # instrumented tests (needs a device/emulator)
```

- After every change, run at least `assembleDebug` and the unit tests that cover
  the touched area, then review the git diff.
- Protocol logic (GBxCart RW commands, ACK-window transport, camera capture
  flow) can be exercised on the JVM with no device and no reader hardware via
  `SimulatedReader` (`app/src/main/java/.../gbxcart/SimulatedReader.java`,
  seeded with frames captured from physical readers in
  `docs/data/simulator_frames.json`):
  `./gradlew :app:testDebugUnitTest --tests "com.mraulio.gbcameramanager.gbxcart.SimulatedReaderTest"`.
  USB enumeration/re-enumeration and firmware update paths are NOT simulated.
- CI (`.github/workflows/android-release.yml`) only runs `assembleRelease` on
  `v*` tags; it does **not** run the test suites. Running tests locally is the
  agent's responsibility.

## 4. Development rules

- Read the relevant existing code before modifying anything. Never infer how a
  feature works from its name alone — verify the code.
- Preserve working functionality. Make small, isolated, reversible changes.
- Never invent VID/PID values, USB commands, protocol bytes, firmware behavior
  or hardware capabilities. Take them from the code (`gbxcart/`,
  `ui/usbserial/CameraUsbDevices.java`), the documented sources in
  `docs/knowledge/`, or ask the owner.
- Always label knowledge with a confidence level: `verified` (direct evidence:
  code read, physical test), `documented` (reliable external documentation),
  `hypothesis` (to check), `unknown`.
- A successful USB detection is **not** proof of functional compatibility with a
  reader. Readers must be studied individually (see `docs/knowledge/DEVICE_COMPATIBILITY.md`).
- Do not touch secrets, `local.properties`, keystores, or machine-specific files.
  Never commit API keys or personal data.

## 5. Mandatory working method

1. Understand the problem; examine the code concerned.
2. Present findings and the files concerned.
3. Propose an approach before any significant modification.
4. Implement progressively.
5. Run the available checks and tests (§3).
6. Review the git diff.
7. Update the documentation concerned (README, CHANGELOG, `docs/`).
8. Report clearly: changes, tests run, limitations, and what remains to verify.

## 6. Device deployment (adb debugging)

- The owner debugs on a Fairphone over **wireless adb** (mDNS discovery via
  `adb mdns services`, or `adb connect <ip:port>` with the address shown in the
  phone's Wireless debugging screen; the port changes on every re-toggle).
- **One app rule (owner's explicit requirement):** exactly ONE GBCamera app may
  be installed on the owner's device, under `com.mraulio.gbcameramanager`.
  NEVER install a build under a different applicationId on the owner's device —
  no suffix builds, no clone packages, no "test copy". A second installed copy
  (`com.mraulio.gbcameramanager.isolatedtest`) existed from 2026-12-13 to
  2026-12-14 and the owner explicitly rejected it; `scripts/isolated-debug.gradle`
  was deleted for that reason. Do not recreate it.
- When installing a build on the device, **always update the existing app**:
  use `adb install -r <apk>` (never uninstall/reinstall, which wipes data).
  `scripts/update-phone.ps1` builds, installs and checksum-verifies the single
  package in one command.
- Only target `com.mraulio.gbcameramanager` (and its `.test` instrumentation
  package when running instrumented tests). Do not reinstall or touch unrelated
  packages on the device.
- Keep the debug loop fast and fluid: prefer `scripts/adb-test.ps1` (actions
  `start|live|usb|firmware|tap|report|logcat`, `-NoBuild` to skip build+install)
  and `scripts/update-phone.ps1` for data-preserving reinstalls.
- For instrumented (UI) tests, prefer `scripts/run-ui-tests.ps1` over
  `connectedDebugAndroidTest`: it installs the app + test APKs once, then runs
  `am instrument -w -e class <Class>#<method>` directly on
  `com.mraulio.gbcameramanager.test`, so one test round-trip takes
  seconds. Options: `-Class`, `-Method`, `-Device` (wireless serial), `-Build`
  (force rebuild), `-NoInstall`, `-List`. Screen-level tests live in
  `MainActivityNavigationInstrumentedTest` and drive `MainActivity` through the
  debug-only `gbcam.action` extra (never active in release builds).
- Because there is only one installed app, instrumented tests, the UI crawler
  and `panorama_lab.py` run against the app that holds the owner's REAL gallery
  data. Before running any of them, check what the test mutates; never run a
  test that creates or deletes media on the owner's device without asking, and
  prefer the emulator for destructive test cases.

## 7. Documentation map

- `README.md` — user-facing feature documentation (kept up to date).
- `CHANGELOG.md` — version history; add entries for user-visible changes.
- `docs/diagnostic-report-schema.md` — diagnostic report structure.
- `docs/knowledge/` — technical knowledge base written by/for agents
  (architecture, USB, protocols, compatibility, diagnostics, decisions).
  `docs/knowledge/FLASHGBX_REFERENCE.md` is the authoritative cross-check
  against the FlashGBX v5.2.1 source shipped in `context/FlashGBX-master/`
  (reference implementation of the readers and of the live camera).
- `docs/data/` — structured data files (JSON) backing that knowledge
  (`devices.json`, `usb_ids.json`, `protocol_profiles.json`, `test_results.json`,
  `known_issues.json`). Keep them valid JSON; only add verified or documented
  entries with their sources and confidence levels.
- `bug_report/` — archive of captured diagnostic reports, grouped by date,
  indexed in `bug_report/INDEX.md`. New reports go in a dated subfolder and
  follow the existing naming scheme; update the index when adding one.
- Cross-project knowledge — `gbcamera-knowledge` (local clone:
  `..\gbcamera-knowledge`, sibling of this repo): ecosystem map, per-repo
  history deep dives, cross-project lessons, the agent working method, and
  the vendored skills library (`agents/skills/`, moved from this repo's
  `.agents/` on 2026-12-19). Read it before touching another ecosystem repo
  (telemetry, website, design).

## 8. Communication with the owner

- Reply in **French**.
- Write code, identifiers and technical documentation in **English**.
- Explain technical notions without assuming Android expertise.
- Never claim a hardware test was performed if it was not. State explicitly what
  was verified in code, what was tested on real hardware, and what remains
  unknown.

## 9. Presentation deck (conference)

- The deck ("Retour d'experience Mistral") moved OUT of this repo in the
  2026-12-19 split: it now lives in the `personnal-website` repo under
  `public/presentation/` (local clone:
  `C:\Users\Pierre\Pictures\GB Camera\dev\android dev\website`, branch
  `master`, GitHub PierreBanwarth/personnal-website).
- **Publication convention (owner decision, 2026-12):** the deck is served
  from `https://pierrebanwarth.com/presentation/` by the website repo's
  `deploy.yml`. Do NOT publish the deck via GitHub Pages of this
  repository; `presentation-pages.yml` no longer exists here.
- Website work (integration, deployment) is delegated to a dedicated child
  agent spawned for the website repo; never mix website commits with app
  repo commits.
- Deck tooling (`tools/extract_photos.py`, `tools/extract_telemetry.py`,
  `tools/make_icon_kit.py`) moved with the deck to the website repo
  (`tools/presentation/tools/`).
- NEVER copy raw extraction material (`photos_raw`, telemetry exports)
  anywhere public: it includes the real telemetry database.
