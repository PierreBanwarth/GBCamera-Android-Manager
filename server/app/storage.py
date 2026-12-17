import hashlib
import json
import os
import sqlite3
import threading
import time
import uuid
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _ip_hash(ip: str) -> str:
    return hashlib.sha256(("gbcam-salt:" + ip).encode("utf-8")).hexdigest()


class Storage:
    """SQLite-backed storage for reports and usage events.

    Reports are stored as JSON files on disk (they are tens of kilobytes each
    and are viewed whole); events are stored as rows for aggregation.
    """

    def __init__(self, data_dir: str):
        self.data_dir = data_dir
        self.reports_dir = os.path.join(data_dir, "reports")
        os.makedirs(self.reports_dir, exist_ok=True)
        self.db_path = os.path.join(data_dir, "collector.sqlite3")
        self._lock = threading.Lock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        connection = sqlite3.connect(self.db_path, timeout=30)
        connection.row_factory = sqlite3.Row
        # WAL keeps the many admin reads (dashboard polling, SSE) from
        # blocking on ingestion writes and vice versa.
        connection.execute("PRAGMA journal_mode=WAL")
        return connection

    @contextmanager
    def _session(self):
        """A transaction (commit/rollback) with an explicit close.

        sqlite3's connection context manager only commits or rolls back,
        it never closes; relying on the GC leaks connections until
        collection and holds the database file on Windows.
        """
        connection = self._connect()
        try:
            with connection:
                yield connection
        finally:
            connection.close()

    def _init_db(self) -> None:
        with self._lock, self._session() as connection:
            connection.executescript(
                """
                CREATE TABLE IF NOT EXISTS reports (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    received_at TEXT NOT NULL,
                    report_version INTEGER,
                    app_version TEXT,
                    android_model TEXT,
                    android_version TEXT,
                    reader_name TEXT,
                    cartridge_title TEXT,
                    sha256 TEXT,
                    file_name TEXT,
                    ip_hash TEXT
                );
                CREATE TABLE IF NOT EXISTS events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    received_at TEXT NOT NULL,
                    install_id TEXT,
                    app_version TEXT,
                    event_ts_ms INTEGER,
                    event_name TEXT,
                    payload TEXT
                );
                CREATE INDEX IF NOT EXISTS idx_events_name ON events(event_name);
                CREATE INDEX IF NOT EXISTS idx_events_received ON events(received_at);
                """
            )
            # Migration for databases created before reports carried the
            # telemetry install ID (the link to the events side).
            columns = {row[1] for row in connection.execute("PRAGMA table_info(reports)")}
            if "install_id" not in columns:
                connection.execute("ALTER TABLE reports ADD COLUMN install_id TEXT")

    def store_report(self, report: dict, client_ip: str) -> int:
        received_at = _utc_now_iso()
        file_name = f"{received_at.replace(':', '').replace('-', '')}_{uuid.uuid4().hex[:8]}.json"
        file_path = os.path.join(self.reports_dir, file_name)
        # ensure_ascii keeps the stored file pure ASCII: a report carrying a
        # lone surrogate (json.loads accepts them) would otherwise raise
        # UnicodeEncodeError mid-write, leaving an orphan file and a 500.
        serialized = json.dumps(report, ensure_ascii=True, indent=2)
        with open(file_path, "w", encoding="utf-8") as handle:
            handle.write(serialized)
        digest = hashlib.sha256(serialized.encode("utf-8")).hexdigest()

        android = report.get("android") or {}
        firmware = report.get("reader_firmware") or {}
        cartridge = report.get("cartridge") or {}
        application = report.get("application") or {}

        with self._lock, self._session() as connection:
            cursor = connection.execute(
                """
                INSERT INTO reports (
                    received_at, report_version, app_version, android_model,
                    android_version, reader_name, cartridge_title, sha256,
                    file_name, ip_hash, install_id
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    received_at,
                    report.get("report_version"),
                    application.get("version"),
                    " ".join(part for part in (android.get("manufacturer"), android.get("model")) if part) or None,
                    android.get("version"),
                    firmware.get("device_name"),
                    cartridge.get("title"),
                    digest,
                    file_name,
                    _ip_hash(client_ip),
                    report.get("install_id"),
                ),
            )
            return int(cursor.lastrowid)

    def store_events(self, install_id: str, app_version: str, events: list, client_ip: str) -> int:
        received_at = _utc_now_iso()
        rows = [
            (
                received_at,
                install_id,
                app_version,
                event.get("ts_ms") or int(time.time() * 1000),
                event.get("name"),
                # ensure_ascii keeps the bound value pure ASCII: a lone
                # surrogate (json.loads accepts them) would raise
                # UnicodeEncodeError at the SQLite bind and roll the batch back.
                json.dumps(event.get("payload") or {}, ensure_ascii=True),
            )
            for event in events
        ]
        with self._lock, self._session() as connection:
            connection.executemany(
                "INSERT INTO events (received_at, install_id, app_version, event_ts_ms, event_name, payload)"
                " VALUES (?, ?, ?, ?, ?, ?)",
                rows,
            )
        return len(rows)

    def list_reports(self, limit: int = 100) -> list:
        with self._session() as connection:
            rows = connection.execute(
                "SELECT * FROM reports ORDER BY id DESC LIMIT ?", (limit,)
            ).fetchall()
            return [dict(row) for row in rows]

    def install_models(self) -> dict:
        """Latest known device model per telemetry install ID. Diagnostic
        reports carry both fields (since the app embeds its install ID),
        which is the only install <-> model correlation available."""
        with self._session() as connection:
            rows = connection.execute(
                "SELECT install_id, android_model FROM reports "
                "WHERE install_id IS NOT NULL ORDER BY id"
            ).fetchall()
        models: dict[str, str | None] = {}
        for row in rows:  # ordered by id: the last row wins (latest report)
            models[row["install_id"]] = row["android_model"]
        return models

    def get_report_file(self, report_id: int):
        with self._session() as connection:
            row = connection.execute(
                "SELECT file_name FROM reports WHERE id = ?", (report_id,)
            ).fetchone()
        if row is None:
            return None
        return os.path.join(self.reports_dir, row["file_name"])

    def count_reports(self) -> int:
        with self._session() as connection:
            return connection.execute("SELECT COUNT(*) FROM reports").fetchone()[0]

    def count_events(self, since_days: int | None = None) -> int:
        with self._session() as connection:
            if since_days is None:
                return connection.execute("SELECT COUNT(*) FROM events").fetchone()[0]
            cutoff = (datetime.now(timezone.utc) - timedelta(days=since_days)).strftime(
                "%Y-%m-%dT%H:%M:%SZ"
            )
            return connection.execute(
                "SELECT COUNT(*) FROM events WHERE received_at >= ?", (cutoff,)
            ).fetchone()[0]

    def count_installs(self) -> int:
        with self._session() as connection:
            return connection.execute(
                "SELECT COUNT(DISTINCT install_id) FROM events"
            ).fetchone()[0]

    def top_event_names(self, since_days: int = 7, limit: int = 20) -> list:
        cutoff = (datetime.now(timezone.utc) - timedelta(days=since_days)).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        )
        with self._session() as connection:
            rows = connection.execute(
                "SELECT event_name, COUNT(*) AS total FROM events"
                " WHERE received_at >= ? GROUP BY event_name ORDER BY total DESC LIMIT ?",
                (cutoff, limit),
            ).fetchall()
            return [dict(row) for row in rows]

    def export_events(self, since_days: int | None = None, limit: int = 50000) -> list:
        """All events (bulk export), oldest first; payload stays JSON-encoded."""
        if since_days is None:
            cutoff = None
        else:
            cutoff = (datetime.now(timezone.utc) - timedelta(days=since_days)).strftime(
                "%Y-%m-%dT%H:%M:%SZ"
            )
        with self._session() as connection:
            if cutoff is None:
                rows = connection.execute(
                    "SELECT * FROM events ORDER BY id ASC LIMIT ?", (limit,)
                ).fetchall()
            else:
                rows = connection.execute(
                    "SELECT * FROM events WHERE received_at >= ? ORDER BY id ASC LIMIT ?",
                    (cutoff, limit),
                ).fetchall()
            return [dict(row) for row in rows]

    def backup_to(self, dest_path: str) -> None:
        """Consistent SQLite backup ( WAL-safe ) to dest_path."""
        source = sqlite3.connect(self.db_path, timeout=30)
        destination = sqlite3.connect(dest_path, timeout=30)
        try:
            with destination:
                source.backup(destination)
        finally:
            destination.close()
            source.close()

    def prune_events(self, retention_days: int) -> int:
        """Delete events older than the retention window; returns rows removed."""
        if retention_days <= 0:
            return 0
        cutoff = (datetime.now(timezone.utc) - timedelta(days=retention_days)).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        )
        with self._lock, self._session() as connection:
            cursor = connection.execute("DELETE FROM events WHERE received_at < ?", (cutoff,))
            return cursor.rowcount

    def prune_reports(self, retention_days: int) -> int:
        """Delete reports (rows + JSON files) older than the window; returns rows removed."""
        if retention_days <= 0:
            return 0
        cutoff = (datetime.now(timezone.utc) - timedelta(days=retention_days)).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        )
        with self._lock, self._session() as connection:
            rows = connection.execute(
                "SELECT id, file_name FROM reports WHERE received_at < ?", (cutoff,)
            ).fetchall()
            for row in rows:
                path = os.path.join(self.reports_dir, row["file_name"])
                if os.path.isfile(path):
                    try:
                        os.unlink(path)
                    except OSError:
                        pass
            connection.execute("DELETE FROM reports WHERE received_at < ?", (cutoff,))
        return len(rows)

    def list_installs(self, limit: int = 200) -> list:
        """Per-install summary for the admin page, most recently active first."""
        with self._session() as connection:
            rows = connection.execute(
                """
                SELECT install_id,
                       COUNT(*) AS events,
                       MIN(received_at) AS first_seen,
                       MAX(received_at) AS last_seen,
                       COUNT(DISTINCT app_version) AS versions,
                       MAX(app_version) AS latest_version
                FROM events GROUP BY install_id
                ORDER BY last_seen DESC LIMIT ?
                """,
                (limit,),
            ).fetchall()
            return [dict(row) for row in rows]

    def events_per_hour(self, since_hours: int = 24, name: str | None = None) -> list:
        """Event counts per UTC hour over the trailing window, gaps at 0.

        Used by the live dashboard's hourly chart; received_at is stored as
        "YYYY-MM-DDTHH:MM:SSZ", so substr(...,1,13) is the hour bucket.
        """
        now = datetime.now(timezone.utc).replace(minute=0, second=0, microsecond=0)
        buckets = {}
        for offset in range(since_hours - 1, -1, -1):
            hour = now - timedelta(hours=offset)
            buckets[hour.strftime("%Y-%m-%dT%H")] = 0
        cutoff = (now - timedelta(hours=since_hours - 1)).strftime("%Y-%m-%dT%H:%M:%SZ")
        with self._session() as connection:
            if name:
                rows = connection.execute(
                    "SELECT substr(received_at, 1, 13) AS hour, COUNT(*) AS total"
                    " FROM events WHERE received_at >= ? AND event_name = ? GROUP BY hour",
                    (cutoff, name),
                ).fetchall()
            else:
                rows = connection.execute(
                    "SELECT substr(received_at, 1, 13) AS hour, COUNT(*) AS total"
                    " FROM events WHERE received_at >= ? GROUP BY hour",
                    (cutoff,),
                ).fetchall()
        for row in rows:
            if row["hour"] in buckets:
                buckets[row["hour"]] = row["total"]
        return [{"hour": hour, "total": total} for hour, total in buckets.items()]

    def list_events(self, name: str | None = None, limit: int = 200,
                    install_id: str | None = None) -> list:
        with self._session() as connection:
            clauses, params = [], []
            if name:
                clauses.append("event_name = ?")
                params.append(name)
            if install_id:
                clauses.append("install_id = ?")
                params.append(install_id)
            where = f"WHERE {' AND '.join(clauses)} " if clauses else ""
            params.append(limit)
            rows = connection.execute(
                f"SELECT * FROM events {where}ORDER BY id DESC LIMIT ?",
                params,
            ).fetchall()
            return [dict(row) for row in rows]
