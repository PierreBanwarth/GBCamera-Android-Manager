# Telemetry Collector

**Status: implemented (report upload + server), verified in code and by local
end-to-end test on 2026-12-16 (real v6 report uploaded, stored, listed and
viewed). Usage telemetry (opt-in events) is planned — the `/api/v1/events`
endpoint already exists and is validated, but no app code emits events yet.
Never claim device-side telemetry works before it is implemented and tested.**

## Purpose

Collect diagnostic reports from installed apps without the manual email flow
(`bug_report/` archive today), and later usage events (reader connections,
capture outcomes) to validate the `DEVICE_COMPATIBILITY.md` matrix in the
field. Audience: public users of the released app, so the collector is
token-gated, rate-limited and payload-capped; it stores no personal data
(IPs are kept only as salted SHA-256 hashes).

## Where things live

- `server/` — FastAPI collector (Python 3.12, SQLite, no other services).
  See `server/README.md` for env vars, local run, Fly.io/Render deployment.
  Tests: `server/tests/` (pytest, 10 tests, all passing 2026-12-16).
- App side: `diagnostics/DiagnosticReportUpload.java` (HttpURLConnection,
  background thread, `SERVER_BASE_URL` + `INGEST_TOKEN` constants) and the
  "Send to server" neutral button added to `DiagnosticReportReview`.
- UX: the report is still reviewed in the dialog before upload; success
  shows a confirmation, failure shows the reason in the dialog.

## Endpoints (v1)

- `POST /api/v1/reports` — body: diagnostic report JSON. Validates
  `report_version` (int, required), size ≤ 2 MB. Stores the JSON file and an
  index row (received_at, app version, Android model, reader name,
  cartridge title, sha256, file name, IP hash).
- `POST /api/v1/events` — body: `{install_id, app_version, events:[{ts_ms,
  name, payload}]}`. Caps: 500 events/batch, 2 KB per payload. Reserved for
  the opt-in telemetry phase; not emitted by the app yet.
- `GET /admin/`, `/admin/reports`, `/admin/reports/{id}` (+`/download`),
  `/admin/events?name=` — HTTP Basic (user `admin`, `GBCAM_ADMIN_PASSWORD`;
  empty password disables admin entirely).
- `GET /healthz` — liveness.

## Open items

1. **Before any release carrying this feature**, set the deployed URL in
   `DiagnosticReportUpload.SERVER_BASE_URL` and generate the shared token
   (`GBCAM_INGEST_TOKEN` on the server = `INGEST_TOKEN` in the app). Both
   currently hold placeholders.
2. Host choice: free palette (Fly.io preferred: free persistent volume for
   SQLite; Render free tier wipes storage on redeploy unless a paid disk is
   attached).
3. Phase 2 (not started): opt-in consent dialog, install ID, event emission
   (reader connected, capture outcome/stage, app usage), WorkManager batch
   upload, settings toggle. Update `DECISIONS.md` when the opt-in model is
   decided.
4. The email flow stays untouched: upload is an additional option, not a
   replacement.
