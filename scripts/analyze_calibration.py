#!/usr/bin/env python3
"""Analyse a SensorCalibration capture (phone + GB Camera dual sensor log).

Estimates the phone/M64282FP sensor sensitivity ratio from one calibration
session: for each sensor, the mean signal is proportional to the integration
time (linear region), so the ratio of signal-per-microsecond slopes is the
sensitivity ratio for GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO.

Usage:
    python scripts/analyze_calibration.py <calibration_dir-or-csv> [--iso ISO] [--gain INDEX]

The estimator takes, per sensor, the median of signal/(exposure) over rows in
the linear region (unsaturated, above noise), restricted to the modal ISO for
the phone and the modal (gain, voltage) band for the GB Camera. Rows outside
the linear region, and rows whose ISO/gain band carries too few samples, are
excluded; the script prints what it kept so a bad session is visible.

All figures are estimates from one session on one device pair; treat the result
as a calibration input, not a datasheet value.
"""

import argparse
import csv
import sys
from collections import Counter
from pathlib import Path
from statistics import median

PHONE_MIN_MEAN = 25.0    # below: sensor noise floor, non-linear
PHONE_MAX_MEAN = 230.0   # above: highlight saturation, non-linear
GB_MIN_MEAN = 15.0
GB_MAX_MEAN = 240.0
MIN_ROWS = 20


def read_rows(path: Path):
    with path.open(newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            yield row


def to_float(value):
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def modal_value(values):
    counts = Counter(values)
    return counts.most_common(1)[0] if counts else (None, 0)


def phone_estimate(rows, iso_filter=None):
    """Median luma/us at the modal ISO (or the requested one), linear region only."""
    usable = []
    rejected = {"no_exposure": 0, "iso_zero": 0, "out_of_range": 0}
    for row in rows:
        if row.get("source") != "phone":
            continue
        exposure = to_float(row.get("exposure_us"))
        iso = to_float(row.get("iso"))
        mean = to_float(row.get("mean"))
        if not exposure or exposure <= 0:
            rejected["no_exposure"] += 1
            continue
        if not iso or iso <= 0:
            rejected["iso_zero"] += 1
            continue
        if mean is None or not (PHONE_MIN_MEAN <= mean <= PHONE_MAX_MEAN):
            rejected["out_of_range"] += 1
            continue
        usable.append((exposure, iso, mean))
    if not usable:
        return None, usable, rejected
    chosen_iso = iso_filter or modal_value([iso for _, iso, _ in usable])[0]
    kept = [(exposure, mean) for exposure, iso, mean in usable if iso == chosen_iso]
    slopes = [mean / exposure for exposure, mean in kept]
    if len(kept) < MIN_ROWS:
        return None, kept, rejected
    return (median(slopes), chosen_iso), kept, rejected


def gb_estimate(rows, gain_filter=None):
    """Median tone255/us at the modal (gain, voltage) band, linear region only."""
    usable = []
    rejected = {"out_of_range": 0}
    for row in rows:
        if row.get("source") != "gb":
            continue
        exposure = to_float(row.get("exposure_us"))
        mean = to_float(row.get("mean"))
        if exposure is None or exposure <= 0:
            continue
        if mean is None or not (GB_MIN_MEAN <= mean <= GB_MAX_MEAN):
            rejected["out_of_range"] += 1
            continue
        band = (row.get("gain_index"), row.get("voltage_mv"))
        usable.append((exposure, mean, band))
    if not usable:
        return None, usable, rejected
    chosen_band = gain_filter or modal_value([band for _, _, band in usable])[0]
    kept = [(exposure, mean) for exposure, mean, band in usable if band == chosen_band]
    slopes = [mean / exposure for exposure, mean in kept]
    if len(kept) < MIN_ROWS:
        return None, kept, rejected
    return (median(slopes), chosen_band), kept, rejected


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("path", type=Path, help="calibration directory or calibration.csv")
    parser.add_argument("--iso", type=float, default=None,
                        help="phone ISO band to use (default: modal ISO)")
    parser.add_argument("--gain", default=None,
                        help="GB gain_index to use (default: modal band)")
    args = parser.parse_args()

    csv_path = args.path
    if args.path.suffix != ".csv" and args.path.is_dir():
        csv_path = args.path / "calibration.csv"
    if not csv_path.is_file():
        sys.exit(f"Not found: {csv_path}")
    rows = list(read_rows(csv_path))
    phone_rows = [row for row in rows if row.get("source") == "phone"]
    gb_rows = [row for row in rows if row.get("source") == "gb"]
    print(f"{csv_path}")
    print(f"rows: phone={len(phone_rows)} gb={len(gb_rows)}")

    phone = phone_estimate(rows, args.iso)
    gb = gb_estimate(rows, (args.gain, None) if args.gain else None)

    if phone[0]:
        slope, iso = phone[0]
        print(f"phone: modal ISO {iso}, {len(phone[1])} linear rows, "
              f"signal = {slope:.6g} luma/us (rejected: {phone[2]})")
    else:
        print(f"phone: not enough linear data ({len(phone[1])} rows, rejected: {phone[2]})")

    if gb[0]:
        slope, band = gb[0]
        print(f"gb: modal band gain={band[0]} voltage={band[1]} mV, "
              f"{len(gb[1])} linear rows, signal = {slope:.6g} tone255/us (rejected: {gb[2]})")
    else:
        print(f"gb: not enough linear data ({len(gb[1])} rows, rejected: {gb[2]})")

    if phone[0] and gb[0]:
        ratio = phone[0][0] / gb[0][0]
        print(f"\nSENSITIVITY RATIO (phone/gb) = {ratio:.2f}")
        rounded = round(ratio)
        print(f"suggested GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO = {rounded}"
              f"  (current model value to compare against)")
        print("Caveat: single-session estimate; the GB gain register mapping and the")
        print("phone ISO normalisation are hypotheses - rerun on another scene/light")
        print("level and compare before changing the constant.")
    else:
        print("\nRatio not computable: need >= %d linear rows on both sides." % MIN_ROWS)
        print("Rerun the capture with the scene still, Auto on, lighting inside the")
        print("linear range (no blown highlights on the GB view).")


if __name__ == "__main__":
    main()
