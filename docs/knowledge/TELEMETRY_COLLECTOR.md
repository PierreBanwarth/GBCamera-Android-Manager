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

## Events emitted (v1)

| Event | Where | Payload |
|---|---|---|
| `app_open` | `MainActivity.onCreate` (after consent) | manufacturer, model, android_api |
| `reader_connected` | `GBxCartCommands` at both identification sites (`readFirmwareInfo`, Epilogue branch) | vid, pid, protocol, firmware_version, signature, pcb_version, device_name, camera_profile, camera_issue?, power_control, probe_baud, active_baud — this is the DEVICE_COMPATIBILITY.md field data |
| `photo_captured` | `UsbSerialFragment.captureGbxCartLiveCameraPhoto` (non-panorama branch) | source: reader/phone_camera |
| `live_camera_failed` | `UsbSerialFragment` (`onStopped` failure branch) | error (truncated 300), stage, plus reader firmware fields from the DiagnosticSession snapshot |
| `crash` | `UncaughtExceptionHandler` | thread, exception class name |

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
5. Possible later events: video/panorama outcomes, gallery import/export
   counts, GB Storage sync. Do not add new payloads with personal data.

