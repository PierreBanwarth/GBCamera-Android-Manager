import os
from dataclasses import dataclass


@dataclass
class Config:
    """Runtime configuration, sourced from environment variables."""

    ingest_token: str = ""
    admin_password: str = ""
    data_dir: str = "data"
    rate_limit_per_hour: int = 60
    max_report_bytes: int = 2 * 1024 * 1024
    max_events_per_batch: int = 500
    max_event_name_length: int = 64
    max_event_payload_bytes: int = 2 * 1024
    max_install_id_length: int = 64
    report_retention_days: int = 0  # 0 = keep forever
    events_retention_days: int = 0  # 0 = keep forever

    @staticmethod
    def from_env() -> "Config":
        def env_int(name: str, default: str) -> int:
            try:
                return int(os.environ.get(name, default))
            except ValueError:
                return int(default)

        return Config(
            ingest_token=os.environ.get("GBCAM_INGEST_TOKEN", ""),
            admin_password=os.environ.get("GBCAM_ADMIN_PASSWORD", ""),
            data_dir=os.environ.get("GBCAM_DATA_DIR", "data"),
            rate_limit_per_hour=env_int("GBCAM_RATE_LIMIT_PER_HOUR", "60"),
            report_retention_days=env_int("GBCAM_REPORT_RETENTION_DAYS", "0"),
            events_retention_days=env_int("GBCAM_EVENTS_RETENTION_DAYS", "0"),
        )
