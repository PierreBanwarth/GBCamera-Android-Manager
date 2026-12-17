# Telemetry Collector

**Status: implemented and locally verified (report upload + opt-in usage
telemetry), on 2026-12-16. What is verified: server unit tests (10/10) and
local end-to-end (real v6 report uploaded; a 3-event batch ingested and
shown on the admin dashboard); app-side queue/batch logic covered by JVM
unit tests (10 tests) plus server tests (pytest, 12/12). What is NOT
verified: the app running on a device
with the consent dialog and real event capture (needs a deployment to point
at), and the WorkManager flush on real hardware. Never claim device testing
that did not happen.**

## Purpose

Collect diagnostic reports from installed apps without the manual email flow
(`bug_report/` archive today), and usage events (reader connections, capture
outcomes) to validate the `DEVICE_COMPATIBILITY.md` matrix in the field.
Audience: public users of the released app, so the collector is token-gated,
rate-limited and payload-capped; it stores no personal data (IPs are kept
only as salted SHA-256 hashes).

## Where things live

- `server/` — FastAPI collector (Python 3.12, SQLite, no other services).
  See `server/README.md` for env vars, local run, Fly.io/Render deployment.
  Tests: `server/tests/` (pytest, 12 tests, all passing 2026-12-16).
- App side, diagnostics: `diagnostics/DiagnosticReportUpload.java`
  (HttpURLConnection; `SERVER_BASE_URL` + `INGEST_TOKEN` are **public and
  shared** with telemetry) and the "Send to server" neutral button in
  `DiagnosticReportReview`.
- App side, telemetry: `telemetry/` — `Telemetry` (static facade,
  `DiagnosticSession`-style, initialized from `MainActivity.onCreate`),
  `TelemetryPrefs` (consent, enabled flag, random install UUID in
  SharedPreferences), `TelemetryQueue` (pure-Java JSON-Lines file queue,
  capped at 5000 events), `TelemetryConsent` (one-time opt-in dialog),
  `TelemetryWorker` + `TelemetryScheduler` (WorkManager, unmetered network,
  batches of ≤ 500 events, daily periodic flush + on-demand flush every 20
  events or on failure/crash events).
- Settings: "Anonymous statistics" section (`cbTelemetry`,
  `tvTelemetryStatus`, `btnTelemetryResetId` in `SettingsFragment`).
  Disabling wipes the pending queue.

## Events emitted (v2, 2026-12-17)

The original five events plus a full usage-instrumentation pass (~100 event
names). Payload fields are always ids, counters, enums or booleans already
in scope at the call site; user-defined ids (palette/frame) are trimmed to
60 chars, error strings to 200-300 chars. Nothing user-identifying.

Original five (updated):

| Event | Where | Payload |
|---|---|---|
| `app_open` | `MainActivity.onCreate` (after consent) | manufacturer, model, android_api |
| `reader_connected` | `GBxCartCommands` at both identification sites | vid, pid, protocol, firmware_version, signature, pcb_version, device_name, camera_profile, camera_issue?, power_control, probe_baud, active_baud, **simulated** (true when the "reader" is the phone-camera simulator) |
| `photo_captured` | `UsbSerialFragment.captureGbxCartLiveCameraPhoto` (non-panorama branch) | source, mode, exposure_us, gain_index, voltage_mv, contrast_level, edge_op, dither_pattern, dither_high, auto, palette, effect_mode, effect_strength, image (frame analysis, see below) |
| `live_camera_failed` | `UsbSerialFragment` (`onStopped` failure branch + simulated-start catch) | error (truncated 300), stage, reader firmware fields, source |
| `crash` | `UncaughtExceptionHandler` | thread, exception class name |

### Frame analysis payload (`image`)

`FrameAnalysis.analyze` attaches content statistics of the captured frame to
`photo_captured` and `panorama_frame_captured` — never the image itself,
only distributions and small counters (~150 bytes):

- `vals` — pixel count of each raw 2-bit sensor value [0..3]. Convention:
  reader sensor 0 = white / 3 = black; the phone-camera simulator encodes
  bright as 3 (see `LiveAutoExposure.toneBrightBin`).
- `mean`, `std` — frame luminance mean and standard deviation, 0-255
  (0 = black, 255 = bright, normalized across both sources).
- `bands` — mean of 7 horizontal bands of 16 pixel rows, 0-255: uneven
  lighting, exposure banding, mains flicker.
- `h_trans`, `v_trans` — count of adjacent pixel pairs that differ
  (horizontal/vertical): detail level and dithering activity.
- `tiles_bright`, `tiles_dark` — 8x8 tiles saturated all-white / all-black
  (thresholds of `LiveAutoExposure`).
- `entropy` — normalized Shannon entropy of the value distribution,
  0 = single tone, 1 = quarter of each (convention of
  `LiveAutoExposure.toneEntropy`).

Purpose: field data for tuning exposure, contrast, edge and dither defaults
per lighting condition.

New events by area (all payloads are the obvious fields: counts, ids,
bools, enum strings; success/error fields where applicable):

- Live camera: `live_camera_started`, `live_camera_stopped`,
  `live_camera_source_switched`, `capture_mode_selected`,
  `auto_exposure_toggled`, `camera_settings_changed` (control +
  resulting exposure/gain/voltage/contrast/edge/dither values),
  `camera_preset_reset`, `live_effect_changed`, `live_palette_selected`,
  `framing_grid_toggled`, `torch_toggled`, `camera_lens_switched`,
  `permission_denied`, `photo_save_failed`, `video_recording_started`,
  `video_recording_finished` (duration_ms).
- Panorama: `panorama_session_started`, `panorama_calibration_completed`,
  `panorama_frame_captured`, `panorama_frame_saved`,
  `panorama_frame_failed`, `panorama_session_completed`,
  `panorama_session_cancelled`, `panorama_session_recovered`.
- Readers / hardware: `reader_mode_selected`, `live_source_selected`,
  `reader_detached`, `firmware_update_started`, `firmware_update_finished`,
  `sensor_calibration_started`, `sensor_calibration_stopped`,
  `cart_photos_fetched` (photo_rom / cart_ram / picnrec), `cart_read`,
  `picnrec_memory_cleared`, `pico_capture_received`, `pico_buffer_imported`.
- Gallery: `gallery_open`, `gallery_photo_viewed`,
  `gallery_editor_opened`, `gallery_photos_deleted`,
  `gallery_viewer_media_deleted`, `gallery_photo_saved`,
  `gallery_photo_shared`, `gallery_media_shared_raw`,
  `gallery_sort_changed`, `palette_applied`, `frame_applied`,
  `invert_toggled`, `lock_frame_toggled`, `photo_rotated`,
  `photo_favorite_changed`, `photo_printed`, `photo_tags_updated`,
  `photos_duplicated`, `collage_created`, `hdr_created`,
  `animation_exported`, `json_backup_exported`, `fusion_created`,
  `rgb_composition_saved`, `live_video_frame_extracted`,
  `live_video_recolored`, `live_video_edit_saved`, `panorama_crop_saved`.
- Paperize: `paperize_used`, `paperized_saved`.
- Import: `import_file_selected`, `import_extracted`, `images_imported`,
  `palettes_imported`, `frames_imported`, `import_image_transformed`,
  `frame_saved`.
- GB Storage: `gbstorage_page_fetched`, `gbstorage_photo_viewed`,
  `gbstorage_images_downloaded`, `gbstorage_sync_completed`,
  `gbstorage_connection_tested`, `gbstorage_selection_sync_started`
  (never the server address or API key).
- Save manager: `sav_file_read`, `sav_images_added`, `sav_file_deleted`.
- Settings: `setting_changed` (whitelisted keys only; never
  gbstorage_server_address / gbstorage_api_key / samba credentials),
  `db_backup_exported`, `db_backup_restored`, `export_folder_changed`,
  `app_logs_shared`.
- Palettes / frames management: `palette_saved`, `palette_deleted`,
  `palette_favorite_toggled`, `palettes_exported`,
  `default_palette_changed`, `frame_deleted`, `frame_group_deleted`,
  `frames_exported`, `default_frame_changed`.
- Extra gallery (exported files): `extra_gallery_open`,
  `extra_file_viewed`, `extra_file_shared`, `extra_file_saved`,
  `extra_file_deleted`, `extra_batch_operation`.

No photos, no location, no serial numbers, no personal data. The install
ID is a random UUID, regenerable from Settings.

## Privacy / consent model

- Explicit opt-in dialog on first launch (`telemetry_consent_*` strings,
  EN+FR); nothing is recorded before acceptance (no app_open before the
  dialog is answered).
- Off by default; refusing the dialog keeps it off; Settings toggle at any
  time; reset identifier button; disabling wipes the queue.

## Endpoints (v1)

- `POST /api/v1/reports` — body: diagnostic report JSON. Validates
  `report_version` (int, required), size ≤ 2 MB. Stores the JSON file and an
  index row (received_at, app version, Android model, reader name,
  cartridge title, sha256, file name, IP hash).
- `POST /api/v1/events` — body: `{install_id, app_version, events:[{ts_ms,
  name, payload}]}`. Caps: 500 events/batch, 2 KB per payload. The app's
  worker builds the body with pure string concatenation (`TelemetryWorker
  .buildBatchBody`, unit-tested on the JVM since org.json is stubbed in
  local unit tests).
- `GET /admin/`, `/admin/reports`, `/admin/reports/{id}` (+`/download`),
  `/admin/events?name=` — HTTP Basic (user `admin`, `GBCAM_ADMIN_PASSWORD`;
  empty password disables admin entirely).
- `GET /admin/export/events[?days=n]` — all events as JSON (bulk export).
- `GET /admin/export/database` — consistent SQLite dump of everything
  (sqlite backup API, WAL-safe), download for offline analysis.
- `GET /admin/live` — real-time dashboard (live feed via Server-Sent
  Events, hourly chart, top events, counters). Backed by
  `/admin/api/summary`, `/admin/api/events` (payload parsed to JSON) and
  `/admin/api/stream` (SSE, 20 s heartbeat, reconnecting client). Ingest
  publishes to all open streams immediately after storing.
- `GET /admin/installs` — per-install summary (first/last seen, events,
  app versions).
- Retention: `GBCAM_EVENTS_RETENTION_DAYS` / `GBCAM_REPORT_RETENTION_DAYS`
  (default 0 = keep forever) prune at startup then daily via a lifespan
  background task; the live dashboard's hourly chart takes an optional
  `?name=` filter, the feed has pause + name filter + automatic dark mode.
- App: the queue also flushes when the app goes to the background
  (`MainActivity.onStop` → `Telemetry.requestFlush`), so light usage does
  not wait for the 20-event threshold or the daily periodic flush.
- `GET /healthz` — liveness.

## Open items

1. **Before any release carrying this feature**, set the deployed URL in
   `DiagnosticReportUpload.SERVER_BASE_URL` and generate the shared token
   (`GBCAM_INGEST_TOKEN` on the server = `INGEST_TOKEN` in the app). Both
   currently hold placeholders.
2. Hosting decision (owner, 2026-12-16): **the owner's Proxmox at home** —
   one always-on Debian LXC (`--onboot 1`) running uvicorn as a systemd
   service bound to 127.0.0.1, exposed publicly through a Cloudflare Tunnel
   at `gbcam.pierrebanwarth.com` (domain at OVH, zone moved to Cloudflare
   free plan; GitHub Pages records recreated identically). No port opened
   on the Freebox, home IP masked, data stays home, vzdump covers backups.
   Full runbook in `server/README.md` ("Deploy at home on Proxmox");
   systemd unit and cloudflared/env templates in `server/deploy/`.
   Fallbacks documented there too (Oracle Always Free, Fly.io — which has
   no free tier for new organizations, invoices under $5 waived).
3. Unverified on device: consent dialog UX, event capture on a real reader
   session, WorkManager flush behavior. Test with `scripts/adb-test.ps1`
   after deployment.
4. The email flow stays untouched: upload is an additional option, not a
   replacement.
5. Usage instrumentation v2 (2026-12-17): the events above are
   implemented and compile-verified, but NOT yet verified on a device
   (capture on a real reader session, WorkManager flush behavior).

