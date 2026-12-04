# Changelog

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