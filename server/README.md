# GBCamera Telemetry Collector

A small FastAPI service that collects diagnostic reports and (later) usage
events from installed GBCamera Manager apps, with a password-protected admin
area to browse what was received.

- `POST /api/v1/reports` — diagnostic report JSON (the same document the app
  already emails; see `docs/diagnostic-report-schema.md`).
- `POST /api/v1/events` — batched usage events (reserved for the opt-in
  telemetry phase; the endpoint is already live and validated).
- `GET /admin/` — dashboard, report list/viewer/download, event list
  (HTTP Basic, user `admin`).
- `GET /healthz` — liveness probe.

## Getting your data out

Three ways, from most to least convenient:

1. **Bulk export from the admin** (auth: user `admin`, your
   `GBCAM_ADMIN_PASSWORD`):
   ```bash
   # All telemetry events as JSON (optional: ?days=7)
   curl -u admin:<password> -OJ https://gbcamera-telemetry.fly.dev/admin/export/events
   # The whole database as a consistent SQLite dump (WAL-safe, opens in any
   # SQLite tool / Python / pandas)
   curl -u admin:<password> -OJ https://gbcamera-telemetry.fly.dev/admin/export/database
   ```
   Both links are also in the admin navigation bar.
2. **`fly sftp`** — file transfer straight off the volume:
   ```bash
   fly ssh sftp get /data/collector.sqlite3
   fly ssh sftp get --remote-dir /data/reports
   ```
3. **`fly ssh console`** — a shell on the machine (`sqlite3` is not
   preinstalled; use `python3 -c` or copy the file out with sftp).

Backups beyond that (continuous replication to object storage, e.g.
Litestream to S3/B2) can be added later.

Storage: SQLite + report JSON files under `GBCAM_DATA_DIR` (default `data/`).
Single process, in-memory rate limiting (default 60 POSTs per hour per IP).

## Security model

- Every ingestion call must carry `Authorization: Bearer <GBCAM_INGEST_TOKEN>`.
  The token is the one embedded in the released app (`DiagnosticReportUpload.INGEST_TOKEN`).
  It is a shared secret: anyone can extract it from the APK, so the real
  gates are the rate limit, payload caps and schema validation.
- Payload caps: reports 2 MB, event batches 500 events / 2 KB per event payload.
- Client IPs are never stored raw — only a salted SHA-256 hash, enough to
  spot abuse without keeping personal data.

## Environment variables

| Variable | Purpose | Default |
|---|---|---|
| `GBCAM_INGEST_TOKEN` | Bearer token for ingestion (required, app must ship the same value) | — |
| `GBCAM_ADMIN_PASSWORD` | Admin password; empty disables `/admin/` entirely | `""` |
| `GBCAM_DATA_DIR` | SQLite + report files directory | `data` |
| `GBCAM_RATE_LIMIT_PER_HOUR` | POSTs per hour per IP | `60` |
| `PORT` | Listen port (set by Render/Fly) | `8000` |

## Run locally

```bash
cd server
python -m venv .venv && .venv/Scripts/python -m pip install -r requirements.txt
GBCAM_INGEST_TOKEN=dev-token GBCAM_ADMIN_PASSWORD=dev-admin .venv/Scripts/python -m uvicorn app.main:create_app --factory --port 8000
# tests
.venv/Scripts/python -m pytest tests
```

## Hosting options (checked 2026-12-16 — verify before committing)

Traffic here is tiny (bursts of telemetry batches, occasional reports), so
the smallest always-on footprint is enough. Realistic free options:

| Host | Real cost | Notes |
|---|---|---|
| Oracle Cloud Always Free | 0 EUR/month, for the life of the account | 2 AMD micro VMs + Arm Ampere A1 (2 OCPU / 12 GB), 200 GB block storage, no sleep. ARM64 (the Dockerfile's `python:3.12-slim` pulls the arm64 variant automatically). Caveats: no SLA, signup can be picky, and Oracle may reclaim Always Free instances that stay idle (low CPU/network for 7 days) — mitigate with an external cron ping on `/healthz`. |
| Fly.io | ~0 EUR/month effective | No free tier for new organizations anymore (since late 2024): $1 trial for 7 days, then the smallest always-on machine is ~$2.19/month + ~$0.15/GB volume. **Invoices under $5 are waived**, so one small app costs nothing in practice — but this is a billing policy, not a guaranteed free tier, and a card is required. |
| Render | 0 EUR/month + $0.25/GB/month for a disk | The free web service sleeps after 15 min idle and has an ephemeral filesystem: without a paid disk, SQLite and reports are wiped on every redeploy/spin-down. |
| Cloudflare Workers + D1 | 0 EUR/month, permanent | 100k req/day, D1: 5 GB, 5M reads / 100k writes per day. The most durable free option, but the collector would need a rewrite (Workers runtime; D1 instead of a SQLite file). |
| Home machine + Cloudflare Tunnel | 0 EUR/month | Free tunnel, permanent HTTPS URL. Needs an always-on machine (the Freebox cannot run the collector); a Raspberry Pi is a one-time ~50 EUR. |

Recommendation for this project: **Oracle Cloud Always Free** for a genuinely
free, always-on host (accepting the idle-reclamation caveat), or **Fly.io**
for the simplest setup that lands at a zero invoice in practice.

## Deploy on Fly.io

1. Install the `fly` CLI and `fly auth login`.
2. From this directory:
   ```bash
   fly launch --no-deploy --name gbcamera-telemetry --region cdg
   fly volumes create collector_data --size 1        # persistent SQLite + reports
   ```
3. Edit the generated `fly.toml` to mount the volume and set secrets:
   ```toml
   [mounts]
     source = "collector_data"
     destination = "/data"
   ```
   ```bash
   fly secrets set GBCAM_INGEST_TOKEN="$(python -c 'import secrets;print(secrets.token_urlsafe(32))')" \
                   GBCAM_ADMIN_PASSWORD="choose-an-admin-password" \
                   GBCAM_DATA_DIR=/data
   fly deploy
   ```
4. The app answers at `https://gbcamera-telemetry.fly.dev`. Put that URL in
   `DiagnosticReportUpload.SERVER_BASE_URL` and the same token in
   `INGEST_TOKEN`, rebuild the app, done.

## Deploy on Render (alternative)

1. New → Web Service → this repository, root directory `server`, environment
   Docker (the `Dockerfile` here works as-is).
2. Add the same environment variables; for persistence add a small disk
   mounted at `/data` (paid feature — without it, SQLite is wiped on each
   redeploy) and set `GBCAM_DATA_DIR=/data`.

## Caveats

- The free tiers sleep when idle: the first request after a pause takes a few
  extra seconds. Reports are only ever sent on explicit user action, so a
  slow first upload is acceptable; if it bothers users, add a keep-alive ping
  later.
- No redundancy: one process, one SQLite file. Back up `GBCAM_DATA_DIR`.
