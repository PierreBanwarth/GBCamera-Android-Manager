#!/bin/sh
# Update the GBCamera collector inside the Proxmox LXC from the GitHub repo.
#
# Usage (inside the container, as root):
#   /opt/gbcamera-collector/server/deploy/update-collector.sh
#
# What it does:
#   1. git pull the repository (the clone at /tmp/gbcam is (re)created if
#      missing);
#   2. snapshot the current server/ tree to server.bak (one level, kept
#      until the next update);
#   3. copy the new server/app + requirements.txt into place;
#   4. restart the service and check /healthz.
#
# Rollback if the health check fails (or manually):
#   rm -rf /opt/gbcamera-collector/server/app
#   mv /opt/gbcamera-collector/server.bak/app /opt/gbcamera-collector/server/app
#   systemctl restart gbcamera-collector
set -eu

REPO_URL="https://github.com/PierreBanwarth/GBCamera-Android-Manager.git"
BASE="/opt/gbcamera-collector"
SERVER="$BASE/server"
CLONE="/tmp/gbcam"

echo "==> Fetching the latest code"
if [ -d "$CLONE/.git" ]; then
    git -C "$CLONE" pull --ff-only
else
    rm -rf "$CLONE"
    git clone --depth 1 "$REPO_URL" "$CLONE"
fi

echo "==> Backing up the current server tree"
rm -rf "$BASE/server.bak"
cp -r "$SERVER" "$BASE/server.bak"

echo "==> Installing the new server code"
rm -rf "$SERVER/app"
cp -r "$CLONE/server/app" "$SERVER/app"
cp "$CLONE/server/requirements.txt" "$SERVER/requirements.txt"
"$BASE/venv/bin/pip" install -q -r "$SERVER/requirements.txt"

echo "==> Restarting the service"
systemctl restart gbcamera-collector
sleep 2
systemctl is-active --quiet gbcamera-collector

if curl -sf http://127.0.0.1:8000/healthz >/dev/null; then
    echo "OK: collector updated and healthy."
    echo "Previous version kept at $BASE/server.bak for rollback."
else
    echo "WARNING: health check failed - check with:" >&2
    echo "  journalctl -u gbcamera-collector -n 30" >&2
    echo "  systemctl status gbcamera-collector" >&2
    echo "Rollback: restore $BASE/server.bak/app over $SERVER/app and restart." >&2
    exit 1
fi
