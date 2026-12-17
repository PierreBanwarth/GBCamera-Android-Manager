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
- `GET /admin/installs` — per-install summary: first/last seen, event count,
  app versions.
- `GET /admin/live` — real-time dashboard: live event feed (Server-Sent
  Events), hourly chart (optionally filtered to one event name), top
  events, counters. Feed has a pause button and a name filter; dark mode
  follows the system. Backed by `/admin/api/summary`, `/admin/api/hourly`,
  `/admin/api/events` and the SSE stream `/admin/api/stream`
  (heartbeat every 20 s; safe through Cloudflare).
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

Updating the deployed collector: inside the container run
`/opt/gbcamera-collector/server/deploy/update-collector.sh` — it pulls the
repository, snapshots the current code to `server.bak` (rollback), copies
the new `server/app`, installs requirements, restarts and checks
`/healthz`.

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
| `GBCAM_EVENTS_RETENTION_DAYS` | Delete events older than this; `0` = keep forever | `0` |
| `GBCAM_REPORT_RETENTION_DAYS` | Delete reports (rows + files) older than this; `0` = keep forever | `0` |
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
| **Proxmox at home + Cloudflare Tunnel (owner's setup)** | 0 EUR/month | The owner runs a Proxmox hypervisor at home: a small always-on LXC behind a Cloudflare Tunnel on `gbcam.pierrebanwarth.com` (domain at OVH, zone moved to Cloudflare — see the runbook below). Data stays home; vzdump backs it up. |

Recommendation for this project: **the owner's Proxmox** (runbook below) —
genuinely free, always-on, data at home. Alternatives if it must leave the
house one day: Oracle Cloud Always Free (genuinely free, always-on) or
Fly.io (zero invoice in practice, but a billing-policy courtesy).

## Deploy at home on Proxmox (runbook)

**Step-by-step guide for the owner (French): `server/deploy/GUIDE-DEPLOIEMENT-PROXMOX.md`.**

Everything runs in one Debian LXC: uvicorn as a systemd service bound to
`127.0.0.1`, and `cloudflared` providing the public HTTPS endpoint. No port
is opened on the Freebox; the home IP stays masked.

### 1. DNS: move pierrebanwarth.com to Cloudflare (one-time, ~15 min)

The tunnel needs the zone on Cloudflare (free plan). GitHub Pages keeps
working — recreate the exact same records there:

1. Cloudflare dashboard → Add domain `pierrebanwarth.com` (Free plan).
   Cloudflare shows two nameservers (e.g. `ada.ns.cloudflare.com`,
   `bob.ns.cloudflare.com`).
2. In the new Cloudflare zone, recreate the current records (verified
   2026-12-16), **DNS-only (grey cloud)** for the GitHub Pages ones:
   - `A @` → `185.199.108.153`, `185.199.109.153`, `185.199.110.153`,
     `185.199.111.153` (GitHub Pages)
   - `CNAME www` → `pierrebanwarth.github.io`
   - `TXT @` → `google-site-verification=dQVpG6ZqR5UV86QCGZyXZeaCx0e5BRCrvm-VR1OnulQ`
   - `TXT _github-pages-challenge-pierrebanwarth` →
     `9951c1c7cd9e1caf64d6a1ffbe2c8b` (GitHub Pages domain verification;
     without it GitHub may ask to re-verify the domain after the switch)
3. At OVH (domain → DNS servers): replace `dns103.ovh.net`/`ns103.ovh.net`
   with the two Cloudflare nameservers. Propagation takes minutes to hours;
   GitHub Pages keeps answering the whole time (old zone stays up until
   caches expire).
4. Do NOT change anything in the GitHub Pages settings.

### 2. Create the LXC (on the Proxmox host)

```bash
pveam update
pveam download local debian-12-standard_12.7-1_amd64.tar.zst   # version may differ: pveam available | grep debian
pct create 200 local:vztmpl/debian-12-standard_12.7-1_amd64.tar.zst \
  --hostname gbcam-collector --memory 512 --swap 512 --cores 1 \
  --rootfs local-lvm:4 --net0 name=eth0,bridge=vmbr0,ip=dhcp \
  --unprivileged 1 --onboot 1 --start 1
pct enter 200
```

`--onboot 1` matters: the collector comes back after a power cut. The
container's disk is covered by Proxmox vzdump backups.

### 3. Install the collector (inside the LXC)

```bash
apt update && apt install -y python3-venv git
adduser --system --group --home /opt/gbcamera-collector collector
git clone https://github.com/PierreBanwarth/GBCamera-Android-Manager.git /tmp/gbcam
mkdir -p /opt/gbcamera-collector/server
cp -r /tmp/gbcam/server/app /tmp/gbcam/server/requirements.txt /opt/gbcamera-collector/server/
python3 -m venv /opt/gbcamera-collector/venv
/opt/gbcamera-collector/venv/bin/pip install -r /opt/gbcamera-collector/server/requirements.txt
mkdir -p /var/lib/gbcamera-collector && chown collector: /var/lib/gbcamera-collector

# Env file: copy server/deploy/env.example to /etc/gbcamera-collector.env,
# fill in both generated values, then:
chown root:collector /etc/gbcamera-collector.env && chmod 640 /etc/gbcamera-collector.env

# Service:
cp /tmp/gbcam/server/deploy/gbcamera-collector.service /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now gbcamera-collector
curl -s http://127.0.0.1:8000/healthz   # {"status":"ok"}
```

### 4. Cloudflare Tunnel (inside the same LXC)

```bash
# Debian/Ubuntu:
mkdir -p --mode=0755 /usr/share/keyrings
curl -fsSL https://pkg.cloudflare.com/cloudflare-main.gpg | tee /usr/share/keyrings/cloudflare-main.gpg >/dev/null
echo 'deb [signed-by=/usr/share/keyrings/cloudflare-main.gpg] https://pkg.cloudflare.com/cloudflared any main' | tee /etc/apt/sources.list.d/cloudflared.list
apt update && apt install -y cloudflared

cloudflared tunnel login                          # browser auth on the zone
cloudflared tunnel create gbcamera-collector      # prints the TUNNEL-ID
cloudflared tunnel route dns gbcamera-collector gbcam.pierrebanwarth.com

# Config: copy server/deploy/cloudflared-config.example.yml to
# /etc/cloudflared/config.yml, insert the TUNNEL-ID, then:
cloudflared service install
systemctl enable --now cloudflared
curl -s https://gbcam.pierrebanwarth.com/healthz  # {"status":"ok"}
```

### 5. Point the app at it

Set `DiagnosticReportUpload.SERVER_BASE_URL` to
`https://gbcam.pierrebanwarth.com`, put the same `GBCAM_INGEST_TOKEN` in
`INGEST_TOKEN`, rebuild.

Notes for this setup:

- The collector listens on `127.0.0.1` only; the tunnel is the single way in.
- Data retrieval is direct: files under `/var/lib/gbcamera-collector`, the
  admin export endpoints over HTTPS, or `pct` console access — no sftp dance.
- If the house connection goes down, apps queue telemetry locally and
  WorkManager retries later; nothing is lost.
- Update procedure: `git pull` in /tmp/gbcam, re-copy `server/app`, `systemctl
  restart gbcamera-collector`.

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
