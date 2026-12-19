import json
from html import escape

import pytest
from fastapi.testclient import TestClient

from app.config import Config
from app.main import create_app

TOKEN = "test-ingest-token"
ADMIN_PASSWORD = "test-admin-password"


@pytest.fixture()
def client(tmp_path):
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        rate_limit_per_hour=1000,
    )
    return TestClient(create_app(config))


def auth_headers():
    return {"Authorization": f"Bearer {TOKEN}"}


def sample_report():
    return {
        "report_version": 6,
        "generated_at": "2026-12-16T10:59:28.179Z",
        "application": {"version": "1.8.1"},
        "android": {"manufacturer": "samsung", "model": "SM-A536B", "version": "16", "api_level": 36},
        "reader_firmware": {"version": 16, "signature": "L", "device_name": "GBxCart RW"},
        "usb_reader": {"product": "GBxCart", "vendor_id": "0x1234"},
        "connection": {"usb_status": "connected", "serial_status": "active",
                       "camera_status": "connected", "camera_stage": "take_photo"},
        "camera_frames": [
            {"capture_number": 1, "complete": True, "received_bytes": 2304,
             "expected_bytes": 2304, "crc32": "1A2B3C4D", "exposure_microseconds": 220},
        ],
        "crash_history": ["java.lang.IllegalStateException: boom at Foo.java:42"],
        "cartridge": {"title": "PHOTO!"},
        "install_id": "01234567-89ab-cdef-0123-456789abcdef",
        "camera_capabilities": [
            {"lens": "back", "exposure_min_us": 1000, "exposure_max_us": 100000,
             "sensor_orientation": 90},
            {"lens": "front", "exposure_min_us": 2000, "exposure_max_us": 80000,
             "sensor_orientation": 270},
        ],
    }


def test_healthz(client):
    response = client.get("/healthz")
    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_report_requires_token(client):
    response = client.post("/api/v1/reports", json=sample_report())
    assert response.status_code == 401
    response = client.post(
        "/api/v1/reports", json=sample_report(), headers={"Authorization": "Bearer wrong"}
    )
    assert response.status_code == 401


def test_report_roundtrip_via_admin(client):
    response = client.post("/api/v1/reports", json=sample_report(), headers=auth_headers())
    assert response.status_code == 201
    report_id = response.json()["id"]

    listing = client.get("/admin/reports", auth=("admin", ADMIN_PASSWORD))
    assert listing.status_code == 200
    assert "GBxCart RW" in listing.text
    assert "01234567" in listing.text  # install ID column (short form)
    assert "samsung SM-A536B" in listing.text  # manufacturer + model

    view = client.get(f"/admin/reports/{report_id}", auth=("admin", ADMIN_PASSWORD))
    assert view.status_code == 200
    assert "PHOTO!" in view.text
    # Structured rendering: cards, status chips, KV tables, frames, logs.
    assert "SM-A536B" in view.text
    assert "chip ok" in view.text  # "connected" / "active" statuses
    assert "Reader firmware" in view.text
    assert "USB reader" in view.text
    assert "Camera capabilities" in view.text
    assert "1000 – 100000 µs" in view.text  # back-lens exposure range
    assert "Camera frames" in view.text
    assert "1A2B3C4D" in view.text
    assert "Crash history" in view.text
    assert escape("IllegalStateException: boom") in view.text
    assert "01234567" in view.text  # install ID card

    download = client.get(
        f"/admin/reports/{report_id}/download", auth=("admin", ADMIN_PASSWORD)
    )
    assert download.status_code == 200
    downloaded = json.loads(download.text)
    assert downloaded["report_version"] == 6
    assert downloaded["install_id"] == "01234567-89ab-cdef-0123-456789abcdef"


def test_corrupted_report_file_is_shown_not_500(client, tmp_path):
    response = client.post("/api/v1/reports", json=sample_report(), headers=auth_headers())
    assert response.status_code == 201
    report_id = response.json()["id"]

    # Truncate the stored JSON file on disk, then load the view page.
    reports_dir = tmp_path / "data" / "reports"
    for report_file in reports_dir.glob("*.json"):
        report_file.write_text('{"report_version": 6, "and', encoding="utf-8")
    view = client.get(f"/admin/reports/{report_id}", auth=("admin", ADMIN_PASSWORD))
    assert view.status_code == 200
    assert "not valid JSON" in view.text
    assert escape('{"report_version": 6, "and') in view.text


def test_report_validation(client):
    response = client.post(
        "/api/v1/reports", data="not json", headers=auth_headers()
    )
    assert response.status_code == 400

    report = sample_report()
    del report["report_version"]
    response = client.post("/api/v1/reports", json=report, headers=auth_headers())
    assert response.status_code == 400

    huge = sample_report()
    huge["padding"] = "x" * (2 * 1024 * 1024 + 100)
    response = client.post("/api/v1/reports", json=huge, headers=auth_headers())
    assert response.status_code == 413

    bad_section = sample_report()
    bad_section["cartridge"] = "PHOTO!"
    response = client.post("/api/v1/reports", json=bad_section, headers=auth_headers())
    assert response.status_code == 400


def test_events_roundtrip(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [
            {"ts_ms": 1797418747926, "name": "reader_connected", "payload": {"device_name": "GBxCart RW"}},
            {"ts_ms": 1797418750000, "name": "capture_finished", "payload": {"frames": 5}},
        ],
    }
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 201
    assert response.json() == {"status": "stored", "stored": 2}

    events_page = client.get("/admin/events", auth=("admin", ADMIN_PASSWORD))
    assert events_page.status_code == 200
    assert "reader_connected" in events_page.text

    filtered = client.get("/admin/events", params={"name": "capture_finished"}, auth=("admin", ADMIN_PASSWORD))
    assert filtered.status_code == 200
    assert "capture_finished" in filtered.text
    assert "reader_connected" not in filtered.text

    dashboard = client.get("/admin/", auth=("admin", ADMIN_PASSWORD))
    assert dashboard.status_code == 200
    assert "Distinct installs" in dashboard.text


def test_events_filter_by_install_shows_model(client):
    # Install <-> model correlation comes from a diagnostic report.
    report = sample_report()
    report["install_id"] = "0123456789abcdef"
    assert client.post("/api/v1/reports", json=report, headers=auth_headers()).status_code == 201

    for install_id in ("0123456789abcdef", "ffffffffffffffff"):
        batch = {
            "install_id": install_id,
            "app_version": "1.8.1",
            "events": [{"ts_ms": 1797418747926, "name": "reader_connected", "payload": {}}],
        }
        assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    # No filter: both installs, model shown under the correlated one.
    page = client.get("/admin/events", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "samsung SM-A536B" in page.text
    assert "Install ID" in page.text  # filter input present

    filtered = client.get(
        "/admin/events", params={"install": "0123456789abcdef"}, auth=("admin", ADMIN_PASSWORD)
    )
    assert filtered.status_code == 200
    assert "samsung SM-A536B" in filtered.text
    # The other install's events are gone from the filtered view.
    assert "ffffffff" not in filtered.text


def test_events_validation(client):
    response = client.post("/api/v1/events", json={"install_id": "x" * 5}, headers=auth_headers())
    assert response.status_code == 400

    batch = {"install_id": "0123456789abcdef", "app_version": "1.8.1", "events": []}
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 400

    batch["events"] = [{"name": ""}] * 1
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 400

    batch["events"] = [{"name": "ok", "payload": {"blob": "x" * (4 * 1024)}}]
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 400

    batch["events"] = [{"name": "ok", "ts_ms": {"not": "an int"}}]
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 400

    # Lone surrogates in raw-bound strings must be rejected, not 500. The body
    # is pre-serialized (ensure_ascii) because the test client cannot encode a
    # raw surrogate itself.
    surrogate_id = {"install_id": "01234567\ud800", "app_version": "1.8.1",
                     "events": [{"name": "ok"}]}
    response = client.post("/api/v1/events", data=json.dumps(surrogate_id),
                           headers=auth_headers())
    assert response.status_code == 400

    # In payloads they are stored as ASCII escapes instead of crashing the bind.
    batch["events"] = [{"name": "ok", "payload": {"x": "\ud800"}}]
    response = client.post("/api/v1/events", data=json.dumps(batch),
                           headers=auth_headers())
    assert response.status_code == 201


def test_export_events(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [{"ts_ms": 1797418747926, "name": "reader_connected", "payload": {"pcb_version": 6}}],
    }
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 201

    response = client.get("/admin/export/events")
    assert response.status_code == 401
    response = client.get("/admin/export/events", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    events = response.json()
    assert len(events) == 1
    assert events[0]["event_name"] == "reader_connected"
    assert json.loads(events[0]["payload"]) == {"pcb_version": 6}

    # An absurd days value is rejected by validation, not a timedelta Overflow.
    response = client.get(
        "/admin/export/events?days=1000000000000", auth=("admin", ADMIN_PASSWORD)
    )
    assert response.status_code == 422


def test_export_events_reports_truncation(tmp_path):
    # Past the 50k cap the export signals truncation in a header instead of
    # silently dropping rows.
    from app.storage import Storage

    data_dir = tmp_path / "data"
    storage = Storage(str(data_dir))
    storage.store_events(
        "0123456789abcdef",
        "1.8.1",
        [{"name": "bulk_event", "payload": {}} for _ in range(50001)],
        "127.0.0.1",
    )
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(data_dir),
        rate_limit_per_hour=1000,
    )
    client = TestClient(create_app(config))
    response = client.get("/admin/export/events", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    assert response.headers["X-Truncated"] == "true"
    assert len(response.json()) == 50000


def test_export_database(client):
    response = client.post(
        "/api/v1/reports", json=sample_report(), headers=auth_headers()
    )
    assert response.status_code == 201

    response = client.get("/admin/export/database")
    assert response.status_code == 401
    response = client.get("/admin/export/database", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    assert response.content[:16] == b"SQLite format 3\x00"
    import sqlite3
    import tempfile

    with tempfile.NamedTemporaryFile(suffix=".sqlite3", delete=False) as handle:
        handle.write(response.content)
        path = handle.name
    connection = sqlite3.connect(path)
    try:
        tables = {
            row[0]
            for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table'")
        }
        assert {"reports", "events"} <= tables
        assert connection.execute("SELECT COUNT(*) FROM reports").fetchone()[0] == 1
    finally:
        connection.close()
        import os

        os.unlink(path)


def test_admin_requires_auth(client):
    response = client.get("/admin/")
    assert response.status_code == 401
    response = client.get("/admin/", auth=("admin", "wrong"))
    assert response.status_code == 401


def test_admin_pages_use_the_deck_theme(client):
    # The admin pages carry the conference deck's visual DNA: the 4 Game
    # Boy grays and the DMG green accent on an always-dark theme. There is
    # no system-scheme switch anymore — the palette picker retints the
    # CSS variables live.
    for path in ("/admin/", "/admin/reports", "/admin/events", "/admin/installs"):
        response = client.get(path, auth=("admin", ADMIN_PASSWORD))
        assert response.status_code == 200
        assert "--gb-white:#ffffff" in response.text
        assert "--gb-light:#aaaaaa" in response.text
        assert "--gb-dark:#555555" in response.text
        assert "--gb-black:#0d0d0d" in response.text
        assert "--dmg:#9bbc0f" in response.text
        assert "--bg:#0b0e0c" in response.text
        assert "background:var(--card)" in response.text
        assert "border-left:6px solid var(--dmg)" in response.text
        assert "prefers-color-scheme" not in response.text


def test_admin_pages_ship_the_palette_selector(client):
    # All admin pages carry the floating phone button, the picker panel
    # and the 57 in-app palettes as JS data; the choice persists in
    # localStorage under "gbpal", like the deck.
    for path in (
        "/admin/",
        "/admin/live",
        "/admin/reports",
        "/admin/events",
        "/admin/photos",
        "/admin/installs",
    ):
        response = client.get(path, auth=("admin", ADMIN_PASSWORD))
        assert response.status_code == 200
        assert "id='palbtn'" in response.text
        assert "id='palpopGrid'" in response.text
        # The 57 palettes as embedded JS data.
        assert response.text.count('"n":') == 57
        assert '"Black & White"' in response.text
        assert 'localStorage.setItem("gbpal"' in response.text
        # Derived colors follow the deck's mix() recipe.
        assert "mix(c[3], c[1], .16)" in response.text
        assert "mix(c[3], c[1], .30)" in response.text
        assert "mix(c[1], c[0], .30)" in response.text
        assert "mix(c[3], c[1], .45)" in response.text
        # The bw palette keeps the DMG green accent, like the deck.
        assert 'p.n === "bw" ? "#9bbc0f" : c[0]' in response.text


def test_admin_dashboard_links_to_detail_pages(client):
    response = client.get("/admin/", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    # Counters drill down to their detail pages.
    assert "href='/admin/reports'" in response.text
    assert "href='/admin/events'" in response.text
    assert "href='/admin/installs'" in response.text
    assert "href='/admin/photos'" in response.text
    # 7-day activity sparkline and the live dashboard are on the page.
    assert "polyline" in response.text
    assert "<a href='/admin/live'>Live dashboard</a>" in response.text


def test_admin_pages_carry_the_brand(client):
    # Every admin page ships the Y2 logo as an SVG data-URI favicon (the
    # palette script re-generates it from the active tones), and the
    # dashboard also shows the mark next to its title.
    for path in (
        "/admin/",
        "/admin/live",
        "/admin/reports",
        "/admin/events",
        "/admin/photos",
        "/admin/installs",
    ):
        response = client.get(path, auth=("admin", ADMIN_PASSWORD))
        assert response.status_code == 200
        assert "<link id='favlink' rel='icon' type='image/svg+xml' href='data:image/svg+xml," in response.text
    dashboard = client.get("/admin/", auth=("admin", ADMIN_PASSWORD))
    assert "<h1><svg viewBox='0 0 108 108' width='24' height='24'" in dashboard.text
    # The mark is the logo itself: quadrant tones plus the inverted ring,
    # riding the CSS variables so it follows the active palette.
    assert dashboard.text.count("A32.4,32.4 0 0 1") >= 4
    assert "fill='var(--gb-white)'" in dashboard.text
    assert "stroke='var(--gb-black)'" in dashboard.text


def test_live_dashboard_requires_auth(client):
    response = client.get("/admin/live")
    assert response.status_code == 401
    response = client.get("/admin/live", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    assert "Live telemetry" in response.text
    assert "/admin/api/stream" in response.text


def test_live_api_summary(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [
            {"ts_ms": 1797418747926, "name": "photo_captured", "payload": {"source": "reader"}},
            {"ts_ms": 1797418750000, "name": "photo_captured", "payload": {"source": "phone_camera"}},
        ],
    }
    assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    response = client.get("/admin/api/summary")
    assert response.status_code == 401
    response = client.get("/admin/api/summary", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    summary = response.json()
    assert summary["events_total"] == 2
    assert summary["events_24h"] == 2
    assert summary["installs"] == 1
    assert len(summary["per_hour"]) == 24
    assert summary["per_hour"][-1]["total"] == 2
    assert summary["top_events"][0]["event_name"] == "photo_captured"
    assert summary["events_retention_days"] == 0
    assert summary["report_retention_days"] == 0


def test_live_api_recent_events(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [{"ts_ms": 1797418747926, "name": "reader_connected", "payload": {"pcb_version": 6}}],
    }
    assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    response = client.get("/admin/api/events")
    assert response.status_code == 401
    response = client.get("/admin/api/events", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    events = response.json()["events"]
    assert len(events) == 1
    assert events[0]["event_name"] == "reader_connected"
    # payload is parsed into a JSON object, not left as a string
    assert events[0]["payload"] == {"pcb_version": 6}

    # The events page shows the full pretty-printed payload, expandable.
    page = client.get("/admin/events", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Showing the latest 1 events" in page.text
    assert "<details><summary>payload</summary>" in page.text
    assert escape('"pcb_version": 6') in page.text
    # Timestamps are marked for local-time rendering by the page script.
    assert "<time class='ts'" in page.text
    assert "DOMContentLoaded" in page.text

    # The name filter is exposed as a form and a clear link.
    assert "<form method='get' action='/admin/events'" in page.text
    filtered = client.get(
        "/admin/events?name=reader_connected", auth=("admin", ADMIN_PASSWORD)
    )
    assert filtered.status_code == 200
    assert "value='reader_connected'" in filtered.text
    assert "<a href='/admin/events'>clear</a>" in filtered.text


def test_live_stream_requires_auth(client):
    response = client.get("/admin/api/stream")
    assert response.status_code == 401
    response = client.get("/admin/api/stream", auth=("admin", "wrong"))
    assert response.status_code == 401


def test_admin_installs(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [{"ts_ms": 1797418747926, "name": "app_open", "payload": {}}],
    }
    assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    response = client.get("/admin/installs")
    assert response.status_code == 401
    response = client.get("/admin/installs", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    assert "01234567" in response.text
    assert "Last seen" in response.text


def test_admin_installs_flags_behind_latest_version(client):
    for install_id, version in (("0123456789abcdef", "1.9.1"),
                                ("ffffffffffffffff", "1.9.0")):
        batch = {
            "install_id": install_id,
            "app_version": version,
            "events": [{"ts_ms": 1797418747926, "name": "app_open", "payload": {}}],
        }
        assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    page = client.get("/admin/installs", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Latest app version" in page.text
    # Exactly one install lags behind the freshest version observed.
    assert page.text.count("behind") == 1


def test_hourly_per_event(client):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.8.1",
        "events": [
            {"ts_ms": 1797418747926, "name": "photo_captured", "payload": {}},
            {"ts_ms": 1797418750000, "name": "photo_captured", "payload": {}},
            {"ts_ms": 1797418750000, "name": "app_open", "payload": {}},
        ],
    }
    assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201

    response = client.get("/admin/api/hourly", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    assert sum(h["total"] for h in response.json()["per_hour"]) == 3

    response = client.get(
        "/admin/api/hourly", params={"name": "photo_captured"}, auth=("admin", ADMIN_PASSWORD)
    )
    assert response.status_code == 200
    assert sum(h["total"] for h in response.json()["per_hour"]) == 2


def test_prune_events_and_reports(tmp_path):
    from app.storage import Storage

    storage = Storage(str(tmp_path / "data"))
    storage.store_events("0123456789abcdef", "1.8.1", [{"name": "app_open", "payload": {}}], "ip")
    # Backdate the stored event beyond the retention window
    import sqlite3

    connection = sqlite3.connect(storage.db_path)
    connection.execute("UPDATE events SET received_at = '2020-01-01T00:00:00Z'")
    connection.commit()
    connection.close()

    assert storage.prune_events(0) == 0  # 0 = disabled
    assert storage.prune_events(30) == 1
    assert storage.count_events() == 0

    report_id = storage.store_report(sample_report(), "ip")
    connection = sqlite3.connect(storage.db_path)
    connection.execute("UPDATE reports SET received_at = '2020-01-01T00:00:00Z'")
    connection.commit()
    connection.close()
    assert storage.prune_reports(30) == 1
    assert storage.count_reports() == 0
    import os

    assert not os.listdir(storage.reports_dir)
    assert report_id  # the id was consumed; nothing else to assert


def test_retention_config_from_env(monkeypatch):
    from app.config import Config

    monkeypatch.setenv("GBCAM_EVENTS_RETENTION_DAYS", "365")
    monkeypatch.setenv("GBCAM_REPORT_RETENTION_DAYS", "90")
    monkeypatch.setenv("GBCAM_RATE_LIMIT_PER_HOUR", "not-a-number")
    config = Config.from_env()
    assert config.events_retention_days == 365
    assert config.report_retention_days == 90
    assert config.rate_limit_per_hour == 60  # invalid value falls back to the default


def test_retention_lifespan_prunes_on_startup(tmp_path):
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        events_retention_days=30,
    )
    with TestClient(create_app(config)) as client:
        batch = {
            "install_id": "0123456789abcdef",
            "app_version": "1.8.1",
            "events": [{"ts_ms": 1797418747926, "name": "app_open", "payload": {}}],
        }
        assert client.post("/api/v1/events", json=batch, headers=auth_headers()).status_code == 201
    # Prune did not touch fresh data: still exactly one event.
    assert client.get("/admin/api/summary", auth=("admin", ADMIN_PASSWORD)).json()["events_total"] == 1


def test_rate_limit(tmp_path):
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        rate_limit_per_hour=2,
    )
    client = TestClient(create_app(config))
    for _ in range(2):
        response = client.post("/api/v1/reports", json=sample_report(), headers=auth_headers())
        assert response.status_code == 201
    response = client.post("/api/v1/reports", json=sample_report(), headers=auth_headers())
    assert response.status_code == 429


def test_admin_disabled_without_password(tmp_path):
    config = Config(ingest_token=TOKEN, admin_password="", data_dir=str(tmp_path / "data"))
    client = TestClient(create_app(config))
    response = client.get("/admin/", auth=("admin", "anything"))
    assert response.status_code == 503


def test_app_requires_token_config():
    with pytest.raises(RuntimeError):
        create_app(Config(ingest_token="", data_dir="data"))


def test_non_ascii_admin_password_is_rejected_not_500(client):
    # A non-ASCII password reaches hmac.compare_digest as a str; before the
    # byte-comparison fix that raised TypeError and returned a 500.
    response = client.get("/admin/", auth=("admin", "motdepasse\u00e9\u00e8\u00e7"))
    assert response.status_code == 401


def test_admin_brute_force_is_throttled(tmp_path):
    # Failed admin authentications are counted per real client IP; past the
    # hourly budget the endpoint answers 429 instead of 401 forever.
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        rate_limit_per_hour=3,
    )
    client = TestClient(create_app(config))
    for _ in range(3):
        response = client.get("/admin/", auth=("admin", "wrong"))
        assert response.status_code == 401
    response = client.get("/admin/", auth=("admin", "wrong"))
    assert response.status_code == 429
    # The lockout throttles guessing but is not an account lockout: the
    # correct password still works, so nobody can DoS the owner out of
    # their own admin by spraying failures.
    response = client.get("/admin/", auth=("admin", ADMIN_PASSWORD))
    assert response.status_code == 200
    # A different client gets its own budget either way.
    response = client.get("/admin/", auth=("admin", "wrong"), headers={"CF-Connecting-IP": "203.0.113.9"})
    assert response.status_code == 401


def test_token_brute_force_is_throttled(tmp_path):
    # Failed bearer attempts are counted per real client IP; past the hourly
    # budget the endpoint answers 429, and a correct token still works (the
    # lockout throttles guessing without locking out the app itself).
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        rate_limit_per_hour=3,
    )
    client = TestClient(create_app(config))
    for _ in range(3):
        response = client.post("/api/v1/events", json={}, headers={"Authorization": "Bearer wrong"})
        assert response.status_code == 401
    response = client.post("/api/v1/events", json={}, headers={"Authorization": "Bearer wrong"})
    assert response.status_code == 429
    batch = {"install_id": "0123456789abcdef", "app_version": "1.8.1",
             "events": [{"name": "ok"}]}
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 201


def test_rate_limit_keys_on_forwarded_client_ip(tmp_path):
    # Behind the Cloudflare tunnel every direct connection comes from
    # 127.0.0.1; the limiter must key on CF-Connecting-IP so each real
    # client gets its own budget.
    config = Config(
        ingest_token=TOKEN,
        admin_password=ADMIN_PASSWORD,
        data_dir=str(tmp_path / "data"),
        rate_limit_per_hour=2,
    )
    client = TestClient(create_app(config))
    for _ in range(2):
        response = client.post(
            "/api/v1/reports",
            json=sample_report(),
            headers={**auth_headers(), "CF-Connecting-IP": "203.0.113.7"},
        )
        assert response.status_code == 201
    # Budget exhausted for 203.0.113.7...
    response = client.post(
        "/api/v1/reports",
        json=sample_report(),
        headers={**auth_headers(), "CF-Connecting-IP": "203.0.113.7"},
    )
    assert response.status_code == 429
    # ...but a different client still has its own budget.
    response = client.post(
        "/api/v1/reports",
        json=sample_report(),
        headers={**auth_headers(), "CF-Connecting-IP": "198.51.100.9"},
    )
    assert response.status_code == 201


def sample_photo_payload(mean, std, entropy=0.5, tiles_bright=10, tiles_dark=100,
                         exposure_us=200000, palette="glmo", torch=False, lens=None,
                         phone_exposure_us=25000):
    return {
        "source": "phone_camera",
        "mode": "photo",
        "exposure_us": exposure_us,
        "phone_exposure_us": phone_exposure_us,
        "lens": lens,
        "torch": torch,
        "gain_index": 18,
        "voltage_mv": 0,
        "contrast_level": 8,
        "edge_op": 0,
        "dither_pattern": 1,
        "dither_high": True,
        "auto": True,
        "palette": palette,
        "effect_mode": "none",
        "effect_strength": 50,
        "image": {
            "vals": [2000, 300, 100, 11536],
            "mean": mean,
            "std": std,
            "bands": [100, 150, 200, 200, 200, 200, 200],
            "h_trans": 950,
            "v_trans": 870,
            "tiles_bright": tiles_bright,
            "tiles_dark": tiles_dark,
            "entropy": entropy,
        },
    }


def post_photo_events(client, payloads):
    batch = {
        "install_id": "0123456789abcdef",
        "app_version": "1.9.0",
        "events": [{"name": "photo_captured", "payload": p} for p in payloads],
    }
    response = client.post("/api/v1/events", json=batch, headers=auth_headers())
    assert response.status_code == 201


def test_photo_stats_api(client):
    post_photo_events(client, [
        sample_photo_payload(mean=100, std=40, entropy=0.3, palette="glmo"),
        sample_photo_payload(mean=200, std=80, entropy=0.9, palette="bw"),
        sample_photo_payload(mean=160, std=60, entropy=0.6, palette="glmo"),
    ])
    # A capture without a usable frame analysis (image_reason from the app).
    no_image = sample_photo_payload(mean=100, std=40)
    no_image["image_reason"] = "no_frame"
    del no_image["image"]
    post_photo_events(client, [no_image])
    response = client.get("/admin/api/photos")
    assert response.status_code == 401
    data = client.get("/admin/api/photos", auth=("admin", ADMIN_PASSWORD)).json()
    assert data["count"] == 3
    assert data["without_image"] == 1
    assert data["image_reasons"] == {"no_frame": 1}
    assert data["palettes"] == {"glmo": 2, "bw": 1}
    assert data["sources"] == {"phone_camera": 3}
    assert data["mean"]["avg"] == 153.33
    assert data["mean"]["p50"] == 160
    assert data["mean"]["hist"] == [0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 0, 0, 0]
    assert len(data["bands_avg"]) == 7
    assert data["bands_avg"][0] == 100.0
    assert len(data["vals_avg_pct"]) == 4
    assert round(sum(data["vals_avg_pct"])) == 100
    assert data["entropy"]["avg"] == 0.6
    assert data["exposure_us"] == {"200000": 3}
    assert data["phone_exposure_us"] == {"25000": 3}
    assert data["torch"] == {"off": 3}
    assert data["effect_modes"] == {"none": 3}
    assert data["effect_strengths"] == {"50": 3}
    # 200000 µs GB exposure / 25000 µs integrated = ratio 8.0 per photo.
    assert data["sensor_ratios"] == {"0123456789abcdef": [8.0, 8.0, 8.0]}
    assert data["sensor_ratios_by_lens"] == {
        "0123456789abcdef": {"unknown": {"ratios": [8.0, 8.0, 8.0], "clamped": 0}}
    }


def test_photo_stats_api_empty(client):
    data = client.get("/admin/api/photos", auth=("admin", ADMIN_PASSWORD)).json()
    assert data["count"] == 0
    assert data["without_image"] == 0
    assert data["image_reasons"] == {}
    assert data["mean"] == {"count": 0, "avg": None, "p5": None, "p50": None,
                            "p95": None, "hist": []}
    assert data["bands_avg"] == []


def test_photo_analysis_page(client):
    post_photo_events(client, [
        sample_photo_payload(mean=100, std=40, entropy=0.3),
        sample_photo_payload(mean=200, std=80, entropy=0.9, palette="bw"),
    ])
    response = client.get("/admin/photos")
    assert response.status_code == 401
    page = client.get("/admin/photos", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Photo analysis" in page.text
    assert "Photos analyzed</div>" in page.text
    assert "Captured without analysis" in page.text
    assert "<svg" in page.text
    assert "Brightness distribution" in page.text
    assert "Average brightness by band" in page.text
    assert "Pixel value mix" in page.text
    assert "Most used capture settings" in page.text
    assert "Effect mode" in page.text
    assert "glmo" in page.text
    # The nav offers the page everywhere.
    assert '<a href="/admin/photos">Photos</a>' in page.text
    # Two photos is below the 5-photo threshold: no ratio estimate panel.
    assert "Sensor ratio estimates" not in page.text
    # All photos are torch-off: no torch-split histograms.
    assert "torch on vs off" not in page.text


def test_photo_stats_split_by_torch(client):
    post_photo_events(client, [
        sample_photo_payload(mean=200, std=80, torch=True),
        sample_photo_payload(mean=190, std=75, torch=True),
        sample_photo_payload(mean=60, std=30, torch=False),
        sample_photo_payload(mean=50, std=25, torch=False),
    ])
    data = client.get("/admin/api/photos", auth=("admin", ADMIN_PASSWORD)).json()
    assert data["mean_by_torch"]["on"]["count"] == 2
    assert data["mean_by_torch"]["off"]["count"] == 2
    assert data["mean_by_torch"]["on"]["avg"] == 195.0
    assert data["mean_by_torch"]["off"]["avg"] == 55.0
    assert data["std_by_torch"]["on"]["avg"] == 77.5

    page = client.get("/admin/photos", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Brightness (mean) — torch on vs off" in page.text
    assert "Contrast (std) — torch on vs off" in page.text
    assert "Torch on: 2 photos" in page.text
    assert "Torch off: 2 photos" in page.text


def test_sensor_ratio_panel_needs_model_and_five_photos(client):
    # The install -> model correlation comes from diagnostic reports.
    report = sample_report()
    report["install_id"] = "0123456789abcdef"  # same install as the events below
    response = client.post("/api/v1/reports", json=report, headers=auth_headers())
    assert response.status_code == 201
    post_photo_events(client, [sample_photo_payload(mean=100, std=40) for _ in range(5)])

    data = client.get("/admin/api/photos", auth=("admin", ADMIN_PASSWORD)).json()
    assert data["sensor_ratios"] == {"0123456789abcdef": [8.0] * 5}

    page = client.get("/admin/photos", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Sensor ratio estimates" in page.text
    assert "samsung SM-A536B" in page.text  # model from the report
    assert "Median ratio" in page.text


def test_sensor_ratio_panel_hidden_below_threshold(client):
    post_photo_events(client, [sample_photo_payload(mean=100, std=40) for _ in range(4)])
    page = client.get("/admin/photos", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "Sensor ratio estimates" not in page.text


def test_sensor_ratio_panel_splits_by_lens_and_flags_clamped(client):
    report = sample_report()
    report["install_id"] = "0123456789abcdef"
    assert client.post("/api/v1/reports", json=report, headers=auth_headers()).status_code == 201
    # 5 back-camera shots (one clamped at the 250 ms ceiling), 3 selfie shots.
    post_photo_events(client, [
        sample_photo_payload(mean=100, std=40, lens="back") for _ in range(4)
    ] + [
        sample_photo_payload(mean=100, std=40, lens="back",
                             exposure_us=2_000_000, phone_exposure_us=250_000)
    ] + [
        sample_photo_payload(mean=100, std=40, lens="front") for _ in range(3)
    ])

    data = client.get("/admin/api/photos", auth=("admin", ADMIN_PASSWORD)).json()
    by_lens = data["sensor_ratios_by_lens"]["0123456789abcdef"]
    assert len(by_lens["back"]["ratios"]) == 5
    assert by_lens["back"]["clamped"] == 1  # 2'000'000 / 250'000 = ratio 8, ceiling-pinned
    assert len(by_lens["front"]["ratios"]) == 3

    page = client.get("/admin/photos", auth=("admin", ADMIN_PASSWORD))
    assert page.status_code == 200
    assert "samsung SM-A536B — back camera" in page.text
    assert "at the 250 ms ceiling" in page.text
    # Install column links to the filtered events page for cross-checking.
    assert "href='/admin/events?install=0123456789abcdef'" in page.text
    # Selfie group has only 3 photos: below the 5-photo threshold, no row.
    assert "— selfie" not in page.text
