#!/usr/bin/env python3
"""Extrait les agregats de telemetrie depuis la base SQLite du collecteur
vers presentation/js/telemetry.js, charge par le slide "Le tableau de bord".

La base est un export du serveur de production (GET /admin/export/database).
Sources recherchees, dans l'ordre :
  1. img/photos_raw/collector.sqlite3 (copie locale, hors git)
  2. ~/Downloads/collector.sqlite3
  3. --db <chemin>

Usage : python tools/extract_telemetry.py [--db chemin]
"""
import json
import os
import sqlite3
import sys
import time
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
PRES = os.path.dirname(HERE)
OUT = os.path.join(PRES, "js", "telemetry.js")


def find_db():
    if len(sys.argv) > 2 and sys.argv[sys.argv.index("--db") + 1:]:
        return sys.argv[sys.argv.index("--db") + 1]
    candidates = [
        os.path.join(PRES, "img", "photos_raw", "collector.sqlite3"),
        os.path.join(os.path.expanduser("~"), "Downloads", "collector.sqlite3"),
    ]
    for path in candidates:
        if os.path.exists(path):
            return path
    sys.exit("Base introuvable. Place collector.sqlite3 dans img/photos_raw/ "
              "ou passe --db <chemin>.")


def main():
    db_path = find_db()
    con = sqlite3.connect(db_path)
    con.row_factory = sqlite3.Row

    rows = con.execute(
        "select event_name, event_ts_ms, received_at, install_id, app_version, payload"
        " from events").fetchall()
    photos = []
    names = Counter()
    installs = set()
    versions = Counter()
    ts_first, ts_last = None, None

    for row in rows:
        ts = row["event_ts_ms"]
        if ts is not None:
            ts_first = ts if ts_first is None else min(ts_first, ts)
            ts_last = ts if ts_last is None else max(ts_last, ts)
        names[row["event_name"]] += 1
        installs.add(row["install_id"])
        versions[row["app_version"]] += 1
        if row["event_name"] != "photo_captured":
            continue
        try:
            payload = json.loads(row["payload"] or "{}")
        except json.JSONDecodeError:
            continue
        photos.append(payload)

    reports = con.execute("select count(*) from reports").fetchone()[0]
    con.close()

    img = [p["image"] for p in photos if isinstance(p.get("image"), dict)]
    means = [im["mean"] for im in img if isinstance(im.get("mean"), (int, float))]
    stds = [im["std"] for im in img if isinstance(im.get("std"), (int, float))]
    ents = [im["entropy"] for im in img if isinstance(im.get("entropy"), (int, float))]

    hist = [0] * 16
    for m in means:
        hist[min(15, m // 16)] += 1
    mean_avg = round(sum(means) / len(means), 1) if means else None
    sorted_means = sorted(means)
    mean_p50 = sorted_means[len(sorted_means) // 2] if means else None

    vals_sums = [0.0] * 4
    vals_n = 0
    for im in img:
        vals = im.get("vals")
        if isinstance(vals, list) and len(vals) == 4 and sum(vals) > 0:
            total = sum(vals)
            for i in range(4):
                vals_sums[i] += vals[i] / total
            vals_n += 1
    vals_pct = [round(100 * s / vals_n, 1) for s in vals_sums] if vals_n else None

    torch = Counter()
    lens = Counter()
    pal = Counter()
    ratios = defaultdict(list)
    for p in photos:
        torch["on" if p.get("torch") else "off"] += 1
        lens[p.get("lens") or "unknown"] += 1
        pal[p.get("palette") or "unknown"] += 1
        exp, pexp = p.get("exposure_us"), p.get("phone_exposure_us")
        if exp and pexp:
            ratios[p.get("lens") or "unknown"].append(round(exp / pexp, 2))

    ratio_by_lens = {}
    for name, values in ratios.items():
        ratio_by_lens[name] = {
            "n": len(values),
            "avg": round(sum(values) / len(values), 2),
            "min": round(min(values), 2),
            "max": round(max(values), 2),
        }

    # Activite par heure sur la periode couverte (comme le sparkline admin).
    per_hour = []
    if ts_first is not None:
        start = ts_first - (ts_first % 3_600_000)
        hours = (ts_last - start) // 3_600_000 + 1
        hours = min(hours, 240)
        per_hour = [0] * hours
        for row in rows:
            ts = row["event_ts_ms"]
            if ts is None:
                continue
            i = (ts - start) // 3_600_000
            if 0 <= i < hours:
                per_hour[i] += 1

    data = {
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "db": os.path.basename(db_path),
        "totals": {
            "events": len(rows),
            "photos": len(photos),
            "installs": len(installs),
            "reports": reports,
            "versions": len(versions),
        },
        "photos": {
            "with_image": len(img),
            "mean_avg": mean_avg,
            "mean_p50": mean_p50,
            "std_avg": round(sum(stds) / len(stds), 1) if stds else None,
            "entropy_avg": round(sum(ents) / len(ents), 2) if ents else None,
            "mean_hist": hist,
            "vals_avg_pct": vals_pct,
            "torch": dict(torch),
            "lens": dict(lens),
            "palettes": [{"name": k, "count": v} for k, v in pal.most_common()],
            "ratio_by_lens": ratio_by_lens,
        },
        "top_events": [{"name": k, "count": v} for k, v in names.most_common(10)],
        "versions": [{"name": k, "count": v} for k, v in versions.most_common()],
        "events_per_hour": per_hour,
    }

    # La vraie periode : premier et dernier evenement recus.
    if ts_first is not None:
        data["period"] = {
            "first": time.strftime("%Y-%m-%d", time.gmtime(ts_first / 1000)),
            "last": time.strftime("%Y-%m-%d", time.gmtime(ts_last / 1000)),
        }

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as fh:
        fh.write("// Genere par tools/extract_telemetry.py depuis la base du collecteur\n")
        fh.write("// (export /admin/export/database). Ne pas editer a la main.\n")
        fh.write("var TELEMETRY = ")
        json.dump(data, fh, ensure_ascii=False, separators=(",", ":"))
        fh.write(";\n")
    print(f"{OUT}: {len(rows)} evenements, {len(photos)} photos, "
          f"{len(installs)} installs, {len(versions)} versions")


if __name__ == "__main__":
    main()
