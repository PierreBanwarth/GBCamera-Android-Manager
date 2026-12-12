# Diagnostics

Confidence: `verified` (read directly in the code) unless marked otherwise.

## What exists

- `app/src/main/java/com/mraulio/gbcameramanager/diagnostics/` builds a JSON
  diagnostic report (`report_version = 6` in `DiagnosticReport.java`).
- The report is written to the app's private cache directory (`diagnostics/`),
  reviewed by the user in a dialog, then shared manually via `FileProvider` and
  an email intent (`DEFAULT_RECIPIENT`, subject `[GBCamera] Diagnostic report`).
  Nothing is sent automatically. Reports older than 7 days are pruned
  (`DiagnosticReportGenerator.REPORT_RETENTION_MS`).
- Schema documented in `docs/diagnostic-report-schema.md` (note: its example is
  at version 5; the code emits version 6).

## Collected data

- App version; device manufacturer/model/Android version/API level.
- Reader VID/PID (formatted `0x%04X`), chipset, firmware snapshot (version,
  signature, PCB, camera profile, baud rates, power-control and
  bootloader-reset support).
- Attached and enumerated USB devices (class/subclass/interfaces; no serial
  numbers or device names per the schema doc).
- Cartridge title; connection/camera stage status strings.
- Bounded protocol logs (max 200 entries) and sanitized exceptions (credentials
  and local paths redacted, CR/LF stripped).
- Up to 5 recent live-frame snapshots: expected/received byte counts, exposure
  µs, gain index, output voltage mV, CRC32, unique/zero byte counts and full
  frame hex; a newer partial frame replaces the previous partial one.
- Transfer sizes: frame address, status reads, clock toggles/frequency,
  duration, USB chunk sizes.

Excluded by design: save data, videos, personal files, credentials, logcat.

## Local report archive

Captured reports are archived under `bug_report/`, grouped by generation date
(`bug_report/<YYYY-MM-DD>/`), with harmonized filenames
`diag_<yyyymmdd>-<hhmmss>_v<report>_app<app>_<device>_<reader>.json` and a
summary table in `bug_report/INDEX.md` (reader, firmware, PCB, camera profile,
capture stage reached, exception and frame counts). The archive holds 14
unique reports (2026-12-06 → 2026-12-10) covering GBxCart RW, GBFlash
(CH340 + CDC), Joey Jr and Game Bub on real hardware; the old checkout's
`bug_reports/` folder contains the same files (verified by hash).

## Tooling

- `scripts/adb-test.ps1` — debug driver for the headless test hook
  (`com.mraulio.gbcameramanager.isolatedtest`): actions
  `start|live|usb|firmware|tap|report|logcat`, uiautomator taps, pulls the
  diagnostic report with `run-as` and filtered logcat.
- `scripts/update-phone.ps1` — data-preserving reinstall (`adb install -r`) of
  the isolated debug package.
- A debug-only `probeReader()` in `GBFlashFirmwareUpdater` sweeps baud rates
  per CH34x device and logs all RX for USB bring-up diagnosis.

## Gaps

- No automated collection of logcat in reports (by design); pull it with
  `scripts/adb-test.ps1 -Action logcat` when needed.
- The schema doc lags the code (v5 vs v6) — update it when touching diagnostics.
