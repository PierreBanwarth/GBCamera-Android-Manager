import hmac
import json
import os
import tempfile
from html import escape

from fastapi import Depends, FastAPI, HTTPException, Request, Response
from fastapi.responses import FileResponse, HTMLResponse
from starlette.background import BackgroundTask

from .config import Config
from .ratelimit import FixedWindowLimiter
from .storage import Storage


def create_app(config: Config | None = None) -> FastAPI:
    config = config or Config.from_env()
    if not config.ingest_token:
        raise RuntimeError(
            "GBCAM_INGEST_TOKEN must be set (the ingestion token embedded in the app)."
        )
    storage = Storage(config.data_dir)
    limiter = FixedWindowLimiter(config.rate_limit_per_hour)

    app = FastAPI(title="GBCamera Telemetry Collector", docs_url=None, redoc_url=None)

    def require_token(request: Request) -> None:
        header = request.headers.get("authorization", "")
        expected = "Bearer " + config.ingest_token
        if not hmac.compare_digest(header, expected):
            raise HTTPException(status_code=401, detail="Invalid or missing bearer token.")

    def rate_limit(request: Request) -> None:
        client_ip = request.client.host if request.client else "unknown"
        allowed, retry_after = limiter.check(client_ip)
        if not allowed:
            raise HTTPException(
                status_code=429,
                detail="Rate limit exceeded.",
                headers={"Retry-After": str(retry_after)},
            )

    def require_admin(request: Request) -> None:
        if not config.admin_password:
            raise HTTPException(status_code=503, detail="Admin disabled: no admin password set.")
        header = request.headers.get("authorization", "")
        if not header.startswith("Basic "):
            raise _admin_unauthorized()
        import base64

        try:
            decoded = base64.b64decode(header[len("Basic "):].strip()).decode("utf-8")
            _, _, password = decoded.partition(":")
        except Exception:
            raise _admin_unauthorized()
        if not hmac.compare_digest(password, config.admin_password):
            raise _admin_unauthorized()

    def _admin_unauthorized() -> HTTPException:
        return HTTPException(
            status_code=401,
            detail="Unauthorized.",
            headers={"WWW-Authenticate": 'Basic realm="GBCamera Collector"'},
        )

    def client_ip(request: Request) -> str:
        return request.client.host if request.client else "unknown"

    @app.get("/healthz")
    def healthz():
        return {"status": "ok"}

    @app.post("/api/v1/reports", status_code=201, dependencies=[Depends(require_token), Depends(rate_limit)])
    async def receive_report(request: Request):
        body = await request.body()
        if len(body) > config.max_report_bytes:
            raise HTTPException(status_code=413, detail="Report exceeds the size limit.")
        try:
            report = json.loads(body)
        except json.JSONDecodeError:
            raise HTTPException(status_code=400, detail="Body is not valid JSON.")
        if not isinstance(report, dict):
            raise HTTPException(status_code=400, detail="Report must be a JSON object.")
        report_version = report.get("report_version")
        if not isinstance(report_version, int):
            raise HTTPException(status_code=400, detail="Missing or invalid report_version.")
        report_id = storage.store_report(report, client_ip(request))
        return {"status": "stored", "id": report_id}

    @app.post("/api/v1/events", status_code=201, dependencies=[Depends(require_token), Depends(rate_limit)])
    async def receive_events(request: Request):
        body = await request.body()
        if len(body) > config.max_events_per_batch * config.max_event_payload_bytes:
            raise HTTPException(status_code=413, detail="Event batch exceeds the size limit.")
        try:
            batch = json.loads(body)
        except json.JSONDecodeError:
            raise HTTPException(status_code=400, detail="Body is not valid JSON.")
        if not isinstance(batch, dict):
            raise HTTPException(status_code=400, detail="Batch must be a JSON object.")
        install_id = batch.get("install_id")
        if not isinstance(install_id, str) or not 8 <= len(install_id) <= config.max_install_id_length:
            raise HTTPException(status_code=400, detail="Missing or invalid install_id.")
        app_version = batch.get("app_version")
        if not isinstance(app_version, str) or len(app_version) > 32:
            raise HTTPException(status_code=400, detail="Missing or invalid app_version.")
        events = batch.get("events")
        if not isinstance(events, list) or not 1 <= len(events) <= config.max_events_per_batch:
            raise HTTPException(
                status_code=400,
                detail=f"events must be a non-empty list of at most {config.max_events_per_batch} items.",
            )
        for event in events:
            if not isinstance(event, dict):
                raise HTTPException(status_code=400, detail="Each event must be a JSON object.")
            name = event.get("name")
            if not isinstance(name, str) or not 1 <= len(name) <= config.max_event_name_length:
                raise HTTPException(status_code=400, detail="Each event needs a name.")
            payload = event.get("payload")
            if payload is not None and (
                not isinstance(payload, dict)
                or len(json.dumps(payload)) > config.max_event_payload_bytes
            ):
                raise HTTPException(status_code=400, detail="Event payload too large.")
        stored = storage.store_events(install_id, app_version, events, client_ip(request))
        return {"status": "stored", "stored": stored}

    # ---- Admin (HTTP Basic) -------------------------------------------------

    _PAGE = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>GBCamera Collector</title>
<style>
body{font-family:system-ui,sans-serif;margin:2rem;color:#222}
table{border-collapse:collapse;margin:1rem 0}
td,th{border:1px solid #ccc;padding:.35rem .6rem;text-align:left;font-size:.95rem}
nav a{margin-right:1rem}
h1{font-size:1.4rem}h2{font-size:1.1rem;margin-top:2rem}
code,pre{font-family:ui-monospace,monospace}
pre{background:#f4f4f4;padding:1rem;overflow-x:auto;border-radius:6px}
</style></head><body>
<nav><a href="/admin/">Dashboard</a><a href="/admin/reports">Reports</a><a href="/admin/events">Events</a>
<a href="/admin/export/events">Export events (JSON)</a><a href="/admin/export/database">Export database (SQLite)</a></nav>
"""

    @app.get("/admin/", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_dashboard():
        reports_total = storage.count_reports()
        events_total = storage.count_events()
        events_week = storage.count_events(since_days=7)
        installs = storage.count_installs()
        top_events = storage.top_event_names()
        rows = "".join(
            f"<tr><td>{escape(str(row['event_name']))}</td><td>{row['total']}</td></tr>"
            for row in top_events
        )
        return HTMLResponse(
            _PAGE
            + f"<h1>GBCamera Collector</h1>"
            + f"<table><tr><th>Reports</th><td>{reports_total}</td></tr>"
            + f"<tr><th>Events (total)</th><td>{events_total}</td></tr>"
            + f"<tr><th>Events (7 days)</th><td>{events_week}</td></tr>"
            + f"<tr><th>Distinct installs</th><td>{installs}</td></tr></table>"
            + "<h2>Top events (7 days)</h2>"
            + (f"<table><tr><th>Event</th><th>Count</th></tr>{rows}</table>" if rows else "<p>No events yet.</p>")
            + "</body></html>"
        )

    @app.get("/admin/reports", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_reports():
        reports = storage.list_reports()
        rows = "".join(
            "<tr>"
            f"<td>{row['id']}</td><td>{escape(str(row['received_at']))}</td>"
            f"<td>{escape(str(row['app_version']))}</td>"
            f"<td>{escape(str(row['android_model'] or ''))}</td>"
            f"<td>{escape(str(row['reader_name'] or ''))}</td>"
            f"<td><a href='/admin/reports/{row['id']}'>view</a> "
            f"<a href='/admin/reports/{row['id']}/download'>download</a></td>"
            "</tr>"
            for row in reports
        )
        return HTMLResponse(
            _PAGE
            + "<h1>Diagnostic reports</h1>"
            + (f"<table><tr><th>#</th><th>Received</th><th>App</th><th>Android</th><th>Reader</th><th></th></tr>{rows}</table>"
               if rows
               else "<p>No reports yet.</p>")
            + "</body></html>"
        )

    @app.get("/admin/reports/{report_id}", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_report_view(report_id: int):
        file_path = storage.get_report_file(report_id)
        if file_path is None or not os.path.isfile(file_path):
            raise HTTPException(status_code=404, detail="Report not found.")
        with open(file_path, encoding="utf-8") as handle:
            report_json = handle.read()
        pretty = json.dumps(json.loads(report_json), ensure_ascii=False, indent=2)
        return HTMLResponse(
            _PAGE
            + f"<h1>Report #{report_id}</h1>"
            + f"<p><a href='/admin/reports/{report_id}/download'>Download raw JSON</a></p>"
            + f"<pre>{escape(pretty)}</pre></body></html>"
        )

    @app.get("/admin/reports/{report_id}/download", dependencies=[Depends(require_admin)])
    def admin_report_download(report_id: int):
        file_path = storage.get_report_file(report_id)
        if file_path is None or not os.path.isfile(file_path):
            raise HTTPException(status_code=404, detail="Report not found.")
        return FileResponse(
            file_path,
            media_type="application/json",
            filename=f"gbcamera-diagnostic-report-{report_id}.json",
        )

    @app.get("/admin/events", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_events(name: str | None = None):
        events = storage.list_events(name=name)
        filter_hint = escape(name) if name else ""
        rows = "".join(
            "<tr>"
            f"<td>{escape(str(event['received_at']))}</td>"
            f"<td>{escape(str(event['install_id'])[:8])}…</td>"
            f"<td>{escape(str(event['app_version']))}</td>"
            f"<td>{escape(str(event['event_name']))}</td>"
            f"<td><code>{escape(str(event['payload'])[:200])}</code></td>"
            "</tr>"
            for event in events
        )
        return HTMLResponse(
            _PAGE
            + f"<h1>Events{(' — ' + filter_hint) if filter_hint else ''}</h1>"
            + (f"<table><tr><th>Received</th><th>Install</th><th>App</th><th>Event</th><th>Payload</th></tr>{rows}</table>"
               if rows
               else "<p>No events yet.</p>")
            + "</body></html>"
        )

    # ---- Data export (bulk retrieval for offline analysis) ---------------

    @app.get("/admin/export/events", dependencies=[Depends(require_admin)])
    def admin_export_events(days: int | None = None):
        events = storage.export_events(since_days=days)
        return Response(
            content=json.dumps(events, ensure_ascii=False, indent=2),
            media_type="application/json",
            headers={"Content-Disposition": 'attachment; filename="events.json"'},
        )

    @app.get("/admin/export/database", dependencies=[Depends(require_admin)])
    def admin_export_database():
        handle = tempfile.NamedTemporaryFile(
            prefix="collector-export-", suffix=".sqlite3", delete=False
        )
        handle.close()
        storage.backup_to(handle.name)
        return FileResponse(
            handle.name,
            media_type="application/x-sqlite3",
            filename="collector.sqlite3",
            background=BackgroundTask(lambda: os.path.exists(handle.name) and os.unlink(handle.name)),
        )

    return app
