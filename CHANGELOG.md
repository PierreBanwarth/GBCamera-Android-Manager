# Changelog

## 1.4.8 - 2026-12-05

### Added
- Export a reviewed, versioned JSON diagnostic report by email from Settings and the global debug action.
- Keep a debug-report action available during the immersive live camera view.

### Improved
- Show photos and live videos together in one chronological gallery grid.

## 1.4.7 - 2026-12-04

### Fixed
- Support legacy GBxCart firmware L1-L11 live camera clock pulses.

### Improved
- Show the firmware response payload in connection diagnostics.
- Add a copy-diagnostics action after connection and live-camera failures.

## 1.4.6 - 2026-12-04

### Fixed
- Send the firmware-required default clock frequency byte with `CLK_TOGGLE` on L16 and newer, fixing live camera initialization timeouts on recent GBxCart RW firmware.

## 1.4.5 - 2026-12-04

### Fixed
- Accept modern GBxCart firmware responses that omit only the optional bootloader-reset capability flag.
- Preserve power-control support when that optional flag is absent; still reject responses missing the required power-control flag.
- Detect padded CH34x firmware responses when the optional final flag is missing.

### Improved
- Show the received firmware payload in the on-screen connection diagnostics.
- Add a localized button to copy connection diagnostics for support and troubleshooting.

## 1.4.4 - 2026-12-04

### Added
- Adaptive software microphone gain during live video recording.
- Quick-access icons for live camera auto exposure, flash, palette, settings, close, and gallery.
- Compact live camera controls and readable exposure units.

### Improved
- Live video without blending preserves captured frames and uses integer scaling for sharper pixel edges.
- Automatic exposure uses a robust central measurement, faster acquisition, smoother tracking, exposure-band hysteresis, and a cadence-aware upper limit.
- Automatic exposure favors a brighter image and reports exposure, gain, and clipped areas.
- H.264 recording uses a higher bitrate for cleaner pixel-art edges.