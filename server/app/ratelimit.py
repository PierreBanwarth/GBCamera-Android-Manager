import threading
import time


class FixedWindowLimiter:
    """In-memory fixed-window rate limiter, keyed by client IP.

    Single-process only (the collector is designed to run as one small
    service); the window resets every hour from process start.
    """

    def __init__(self, max_per_hour: int):
        self.max_per_hour = max_per_hour
        self._lock = threading.Lock()
        self._window_start = time.monotonic()
        self._counts: dict[str, int] = {}

    def check(self, key: str) -> tuple[bool, int]:
        """Return (allowed, retry_after_seconds)."""
        now = time.monotonic()
        with self._lock:
            if now - self._window_start >= 3600:
                self._window_start = now
                self._counts = {}
            count = self._counts.get(key, 0)
            if count >= self.max_per_hour:
                retry_after = max(1, int(3600 - (now - self._window_start)))
                return False, retry_after
            self._counts[key] = count + 1
            return True, 0
