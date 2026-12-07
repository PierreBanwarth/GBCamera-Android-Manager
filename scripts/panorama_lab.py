#!/usr/bin/env python3
"""Pull one PanoramaSession from a debuggable Android app and generate local previews."""

from __future__ import annotations

import argparse
import json
import math
import os
import pathlib
import sqlite3
import subprocess
import tempfile
import time
from dataclasses import dataclass

import numpy as np
from PIL import Image, ImageDraw


PACKAGE_DEFAULT = "com.mraulio.gbcameramanager.isolatedtest"
CAMERA_WIDTH = 160
CAMERA_HEIGHT = 144
CORE_LEFT = 16
CORE_TOP = 16
CORE_WIDTH = 128
CORE_HEIGHT = 112
FALLBACK_PALETTE = (0xFFFFFFFF, 0xFFAAAAAA, 0xFF555555, 0xFF000000)
MAX_CANVAS_WIDTH = 8192
MAX_CANVAS_HEIGHT = 2048
MAX_CANVAS_PIXELS = 16_000_000


@dataclass
class Frame:
    sequence: int
    media_id: str
    image_name: str
    yaw: float
    pitch: float
    roll: float
    orientation_timestamp_ns: int
    capture_timestamp_ns: int
    palette_id: str
    palette: tuple[int, ...]
    raw: bytes
    pixels: np.ndarray | None = None


@dataclass
class PixelRenderResult:
    pixels: np.ndarray
    valid_mask: np.ndarray
    provenance: np.ndarray
    bounds: dict
    metrics: dict


def run_adb(adb: str, device: str, *args: str, binary: bool = False) -> bytes | str:
    result = subprocess.run(
        [adb, "-s", device, *args],
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    return result.stdout if binary else result.stdout.decode("utf-8", errors="replace")


def pull_database(adb: str, device: str, package: str, destination: pathlib.Path) -> pathlib.Path:
    destination.mkdir(parents=True, exist_ok=True)
    database_path = destination / "Database"
    database_path.write_bytes(run_adb(adb, device, "exec-out", "run-as", package,
                                      "cat", "databases/Database", binary=True))
    wal_path = destination / "Database-wal"
    try:
        wal_path.write_bytes(run_adb(adb, device, "exec-out", "run-as", package,
                                     "cat", "databases/Database-wal", binary=True))
    except subprocess.CalledProcessError:
        wal_path.unlink(missing_ok=True)
    return database_path


def palette_from_text(value: str | None) -> tuple[int, ...]:
    if not value:
        return FALLBACK_PALETTE
    try:
        palette = tuple(int(component) & 0xFFFFFFFF for component in value.split(",") if component)
    except ValueError:
        return FALLBACK_PALETTE
    return palette if len(palette) == 4 else FALLBACK_PALETTE


def load_session(connection: sqlite3.Connection, selector: str) -> tuple[dict, list[Frame]]:
    connection.row_factory = sqlite3.Row
    if selector == "latest":
        session_row = connection.execute(
            "SELECT * FROM panorama_sessions ORDER BY created_at_ms DESC LIMIT 1"
        ).fetchone()
    else:
        session_row = connection.execute(
            "SELECT * FROM panorama_sessions WHERE session_id = ? LIMIT 1", (selector,)
        ).fetchone()
    if session_row is None:
        raise ValueError(f"Panorama session not found: {selector}")
    session = dict(session_row)
    rows = connection.execute(
        """SELECT f.sequence_index, f.media_id, f.relative_yaw, f.relative_pitch,
                  f.relative_roll, f.orientation_timestamp_nanos, f.capture_timestamp_nanos,
                  f.capture_status, g.image_name, g.palette_id, COALESCE(d.data, g.imageBytes) AS image_data,
                  p.palette_colors
           FROM panorama_frames AS f
           LEFT JOIN GbcImage AS g ON g.hashCode = f.media_id
           LEFT JOIN image_data AS d ON d.image_id = f.media_id
           LEFT JOIN GbcPalette AS p ON p.paletteId = g.palette_id
           WHERE f.session_id = ?
           ORDER BY f.sequence_index ASC""",
        (session["session_id"],),
    ).fetchall()
    frames: list[Frame] = []
    for row in rows:
        if row["capture_status"] != "SAVED" or not row["media_id"] or row["image_data"] is None:
            continue
        frames.append(Frame(
            sequence=row["sequence_index"],
            media_id=row["media_id"],
            image_name=row["image_name"] or "",
            yaw=row["relative_yaw"],
            pitch=row["relative_pitch"],
            roll=row["relative_roll"],
            orientation_timestamp_ns=row["orientation_timestamp_nanos"],
            capture_timestamp_ns=row["capture_timestamp_nanos"],
            palette_id=row["palette_id"] or "",
            palette=palette_from_text(row["palette_colors"]),
            raw=bytes(row["image_data"]),
        ))
    if not frames:
        raise ValueError(f"Session {session['title']} contains no saved source frames")
    return session, frames


def argb_to_rgba(colors: tuple[int, ...]) -> np.ndarray:
    values = np.asarray(colors, dtype=np.uint32)
    return np.stack(((values >> 16) & 255, (values >> 8) & 255,
                     values & 255, (values >> 24) & 255), axis=1).astype(np.uint8)


def decode_gbc_frame(frame: Frame) -> np.ndarray:
    raw = np.frombuffer(frame.raw, dtype=np.uint8)
    expected_size = CAMERA_WIDTH // 8 * (CAMERA_HEIGHT // 8) * 16
    if raw.size != expected_size:
        raise ValueError(f"Frame {frame.sequence} has {raw.size} bytes; expected {expected_size}")
    tiles = raw.reshape(CAMERA_HEIGHT // 8, CAMERA_WIDTH // 8, 8, 2)
    bit_mask = (1 << np.arange(7, -1, -1, dtype=np.uint8))[None, None, None, :]
    low = tiles[..., 0, None]
    high = tiles[..., 1, None]
    indices = (((high & bit_mask) != 0).astype(np.uint8) << 1) | ((low & bit_mask) != 0).astype(np.uint8)
    tiled_pixels = argb_to_rgba(frame.palette)[indices]
    full_image = tiled_pixels.transpose(0, 2, 1, 3, 4).reshape(CAMERA_HEIGHT, CAMERA_WIDTH, 4)
    core = full_image[CORE_TOP:CORE_TOP + CORE_HEIGHT, CORE_LEFT:CORE_LEFT + CORE_WIDTH].copy()
    frame.pixels = core
    return core


def unwrap_degrees(values: list[float]) -> np.ndarray:
    return np.rad2deg(np.unwrap(np.deg2rad(np.asarray(values, dtype=np.float64))))


def angle_arrays(frames: list[Frame]) -> dict[str, np.ndarray]:
    return {
        "yaw": unwrap_degrees([frame.yaw for frame in frames]),
        "pitch": unwrap_degrees([frame.pitch for frame in frames]),
        "roll": unwrap_degrees([frame.roll for frame in frames]),
    }


def choose_axes(frames: list[Frame], axis_name: str) -> tuple[str, str, dict[str, np.ndarray]]:
    angles = angle_arrays(frames)
    spans = {name: float(values.max() - values.min()) for name, values in angles.items()}
    if axis_name == "auto":
        sweep_axis = max(spans, key=spans.get)
    else:
        sweep_axis = axis_name
    remaining = [name for name in spans if name != sweep_axis]
    vertical_axis = max(remaining, key=spans.get)
    return sweep_axis, vertical_axis, angles


def grayscale(image: np.ndarray) -> np.ndarray:
    rgb = image[..., :3].astype(np.float32)
    return (rgb[..., 0] * 0.2126 + rgb[..., 1] * 0.7152 + rgb[..., 2] * 0.0722)


def normalized_correlation(reference: np.ndarray, sample: np.ndarray,
                           dx: int, dy: int) -> float:
    height, width = reference.shape
    x0, x1 = max(0, dx), min(width, width + dx)
    y0, y1 = max(0, dy), min(height, height + dy)
    if x1 - x0 < width // 3 or y1 - y0 < height // 3:
        return -1.0
    first = reference[y0:y1:2, x0:x1:2]
    second = sample[y0 - dy:y1 - dy:2, x0 - dx:x1 - dx:2]
    if first.shape != second.shape or first.size < 100:
        return -1.0
    first = first - first.mean()
    second = second - second.mean()
    denominator = float(np.linalg.norm(first) * np.linalg.norm(second))
    if denominator < first.size * 4:
        return -1.0
    return float(np.sum(first * second) / denominator)


def align_frames(frames: list[Frame], sweep: np.ndarray, vertical: np.ndarray,
                 fov: float, method: str, radius_x: int, radius_y: int,
                                 min_correlation: float, reverse_sweep: bool = False,
                                 minimum_match_margin: float = 0.008,
                                 minimum_texture: float = 4.0,
                                 global_sensor_prior: float = 0.08) -> tuple[np.ndarray, np.ndarray, list[dict]]:
    if method == "image-improved":
        return align_frames_improved(frames, sweep, vertical, fov, radius_x, radius_y,
                                                                         min_correlation, reverse_sweep,
                                                                         minimum_match_margin, minimum_texture)
    if method == "global":
        return align_frames_global(frames, sweep, vertical, fov, radius_x, radius_y,
                                                                     min_correlation, reverse_sweep,
                                                                     minimum_match_margin, minimum_texture, global_sensor_prior)
    height, width = frames[0].pixels.shape[:2]
    focal = width / (2 * math.tan(math.radians(fov / 2)))
    vertical_focal = focal * height / width
    sensor_x = focal * np.deg2rad(sweep - sweep[0]) * (-1 if reverse_sweep else 1)
    sensor_y = -vertical_focal * np.deg2rad(vertical - vertical[0])
    positions_x = np.zeros(len(frames), dtype=np.float64)
    positions_y = np.zeros(len(frames), dtype=np.float64)
    diagnostics = [{
        "sequence": frames[0].sequence,
        "sensor_dx": 0.0,
        "sensor_dy": 0.0,
        "matched_dx": 0.0,
        "matched_dy": 0.0,
        "correlation": 1.0,
        "overlap_width": width,
        "overlap_height": height,
        "used_sensor_fallback": method == "sensor",
    }]
    if method == "sensor":
        for index in range(1, len(frames)):
            dx = float(sensor_x[index] - sensor_x[index - 1])
            dy = float(sensor_y[index] - sensor_y[index - 1])
            positions_x[index] = positions_x[index - 1] + dx
            positions_y[index] = positions_y[index - 1] + dy
            diagnostics.append({
                "sequence": frames[index].sequence,
                "sensor_dx": dx,
                "sensor_dy": dy,
                "matched_dx": dx,
                "matched_dy": dy,
                "correlation": None,
                "overlap_width": max(0, width - round(abs(dx))),
                "overlap_height": max(0, height - round(abs(dy))),
                "used_sensor_fallback": True,
            })
        return positions_x, positions_y, diagnostics

    gray_frames = [grayscale(frame.pixels) for frame in frames]
    radius_x = min(max(0, radius_x), width // 3)
    radius_y = min(max(0, radius_y), height // 4)
    for index in range(1, len(frames)):
        predicted_x = sensor_x[index] - sensor_x[index - 1]
        predicted_y = sensor_y[index] - sensor_y[index - 1]
        center_x, center_y = int(round(predicted_x)), int(round(predicted_y))
        best_score = -1.0
        best_dx, best_dy = center_x, center_y
        for dy in range(center_y - radius_y, center_y + radius_y + 1):
            for dx in range(center_x - radius_x, center_x + radius_x + 1):
                if abs(dx) > width * 2 // 3 or abs(dy) > height // 2:
                    continue
                score = normalized_correlation(gray_frames[index - 1], gray_frames[index], dx, dy)
                score -= (abs(dx - center_x) + abs(dy - center_y)) * 0.003
                if score > best_score:
                    best_score, best_dx, best_dy = score, dx, dy
        allowed_x_correction = max(3.0, abs(predicted_x) * 0.25)
        allowed_y_correction = max(3.0, abs(predicted_y) * 0.25)
        correction_rejected = (method != "image-relaxed" and (
            abs(best_dx - predicted_x) > allowed_x_correction
            or abs(best_dy - predicted_y) > allowed_y_correction
        ))
        used_fallback = bool(best_score < min_correlation or correction_rejected)
        if used_fallback:
            best_dx, best_dy = center_x, center_y
        positions_x[index] = positions_x[index - 1] + best_dx
        positions_y[index] = positions_y[index - 1] + best_dy
        diagnostics.append({
            "sequence": frames[index].sequence,
            "sensor_dx": float(predicted_x),
            "sensor_dy": float(predicted_y),
            "matched_dx": int(best_dx),
            "matched_dy": int(best_dy),
            "correlation": round(float(best_score), 4),
            "overlap_width": max(0, width - abs(int(best_dx))),
            "overlap_height": max(0, height - abs(int(best_dy))),
            "used_sensor_fallback": used_fallback,
        })
    return positions_x, positions_y, diagnostics


def gradient_magnitude(image: np.ndarray) -> np.ndarray:
    gradient_y, gradient_x = np.gradient(image.astype(np.float32))
    return np.hypot(gradient_x, gradient_y)


def match_translation(reference: np.ndarray, sample: np.ndarray,
                       predicted_x: float, predicted_y: float,
                       radius_x: int, radius_y: int,
                       reference_gradient: np.ndarray | None = None,
                       sample_gradient: np.ndarray | None = None) -> dict:
    height, width = reference.shape
    center_x, center_y = int(round(predicted_x)), int(round(predicted_y))
    radius_x = min(max(radius_x, int(math.ceil(abs(predicted_x) * 0.12))), width // 3)
    radius_y = min(max(radius_y, int(math.ceil(abs(predicted_y) * 0.12))), height // 4)
    candidates = []
    score_map = {}
    for dy in range(center_y - radius_y, center_y + radius_y + 1):
        for dx in range(center_x - radius_x, center_x + radius_x + 1):
            if abs(dx) > width * 2 // 3 or abs(dy) > height // 2:
                continue
            luminance_score = normalized_correlation(reference, sample, dx, dy)
            if luminance_score < -0.5:
                continue
            if reference_gradient is not None and sample_gradient is not None:
                edge_score = normalized_correlation(reference_gradient, sample_gradient, dx, dy)
                combined_score = (0.75 * luminance_score + 0.25 * edge_score
                                  if edge_score >= -0.5 else luminance_score)
            else:
                combined_score = luminance_score
            penalty = (abs(dx - center_x) + abs(dy - center_y)) * 0.002
            ranked_score = combined_score - penalty
            candidates.append((ranked_score, combined_score, dx, dy))
            score_map[(dx, dy)] = combined_score

    if not candidates:
        return {"dx": center_x, "dy": center_y, "score": -1.0, "second_best_score": -1.0,
                "confidence_margin": 0.0, "texture": 0.0, "subpixel_dx": float(center_x),
                "subpixel_dy": float(center_y), "overlap_width": 0, "overlap_height": 0}

    candidates.sort(reverse=True)
    best_ranked, best_score, best_x, best_y = candidates[0]
    second_scores = [candidate[0] for candidate in candidates[1:]
                     if abs(candidate[2] - best_x) > 1 or abs(candidate[3] - best_y) > 1]
    second_best = max(second_scores) if second_scores else -1.0
    x0, x1 = max(0, best_x), min(width, width + best_x)
    y0, y1 = max(0, best_y), min(height, height + best_y)
    reference_overlap = reference[y0:y1:2, x0:x1:2]
    sample_overlap = sample[y0 - best_y:y1 - best_y:2, x0 - best_x:x1 - best_x:2]
    texture = float(min(reference_overlap.std(), sample_overlap.std()))

    def subpixel(axis: str) -> float:
        if axis == "x":
            before = score_map.get((best_x - 1, best_y))
            center = score_map.get((best_x, best_y))
            after = score_map.get((best_x + 1, best_y))
        else:
            before = score_map.get((best_x, best_y - 1))
            center = score_map.get((best_x, best_y))
            after = score_map.get((best_x, best_y + 1))
        if before is None or center is None or after is None:
            return 0.0
        denominator = before - 2 * center + after
        if denominator >= -1e-8:
            return 0.0
        return float(np.clip(0.5 * (before - after) / denominator, -0.5, 0.5))

    return {
        "dx": best_x,
        "dy": best_y,
        "score": float(best_score),
        "second_best_score": float(second_best),
        "confidence_margin": float(best_ranked - second_best),
        "texture": texture,
        "subpixel_dx": float(best_x + subpixel("x")),
        "subpixel_dy": float(best_y + subpixel("y")),
        "overlap_width": max(0, width - abs(best_x)),
        "overlap_height": max(0, height - abs(best_y)),
    }


def sensor_positions(frames: list[Frame], sweep: np.ndarray, vertical: np.ndarray,
                     fov: float, reverse_sweep: bool) -> tuple[np.ndarray, np.ndarray]:
    height, width = frames[0].pixels.shape[:2]
    focal = width / (2 * math.tan(math.radians(fov / 2)))
    vertical_focal = focal * height / width
    direction = -1 if reverse_sweep else 1
    positions_x = focal * np.deg2rad(sweep - sweep[0]) * direction
    positions_y = -vertical_focal * np.deg2rad(vertical - vertical[0])
    return positions_x, positions_y


def align_frames_improved(frames: list[Frame], sweep: np.ndarray, vertical: np.ndarray,
                          fov: float, radius_x: int, radius_y: int,
                          min_correlation: float, reverse_sweep: bool,
                          minimum_match_margin: float = 0.008,
                          minimum_texture: float = 4.0) -> tuple[np.ndarray, np.ndarray, list[dict]]:
    sensor_x, sensor_y = sensor_positions(frames, sweep, vertical, fov, reverse_sweep)
    gray = [grayscale(frame.pixels) for frame in frames]
    gradients = [gradient_magnitude(image) for image in gray]
    positions_x = np.zeros(len(frames), dtype=np.float64)
    positions_y = np.zeros(len(frames), dtype=np.float64)
    first = {"sequence": frames[0].sequence, "sensor_dx": 0.0, "sensor_dy": 0.0,
             "matched_dx": 0.0, "matched_dy": 0.0, "correlation": 1.0,
             "second_best_score": None, "confidence_margin": None, "texture": None,
             "subpixel_dx": 0.0, "subpixel_dy": 0.0, "used_sensor_fallback": False}
    diagnostics = [first]
    height, width = frames[0].pixels.shape[:2]
    for index in range(1, len(frames)):
        predicted_x = float(sensor_x[index] - sensor_x[index - 1])
        predicted_y = float(sensor_y[index] - sensor_y[index - 1])
        match = match_translation(gray[index - 1], gray[index], predicted_x, predicted_y,
                                  radius_x, radius_y, gradients[index - 1], gradients[index])
        correction_x = max(5.0, abs(predicted_x) * 0.5)
        correction_y = max(5.0, abs(predicted_y) * 0.5)
        fallback = (match["score"] < min_correlation
                or match["confidence_margin"] < minimum_match_margin
                or match["texture"] < minimum_texture
                    or abs(match["dx"] - predicted_x) > correction_x
                    or abs(match["dy"] - predicted_y) > correction_y)
        dx = int(round(predicted_x)) if fallback else int(match["dx"])
        dy = int(round(predicted_y)) if fallback else int(match["dy"])
        positions_x[index] = positions_x[index - 1] + dx
        positions_y[index] = positions_y[index - 1] + dy
        diagnostics.append({
            "sequence": frames[index].sequence,
            "sensor_dx": predicted_x,
            "sensor_dy": predicted_y,
            "matched_dx": dx,
            "matched_dy": dy,
            "correlation": round(match["score"], 4),
            "second_best_score": round(match["second_best_score"], 4),
            "confidence_margin": round(match["confidence_margin"], 4),
            "texture": round(match["texture"], 2),
            "subpixel_dx": round(match["subpixel_dx"], 3),
            "subpixel_dy": round(match["subpixel_dy"], 3),
            "overlap_width": max(0, width - abs(dx)),
            "overlap_height": max(0, height - abs(dy)),
            "used_sensor_fallback": fallback,
        })
    return positions_x, positions_y, diagnostics


def solve_position_graph(frame_count: int, sensor_x: np.ndarray, sensor_y: np.ndarray,
                         edges: list[dict], sensor_prior_weight: float = 0.08) -> tuple[np.ndarray, np.ndarray, list[dict]]:
    edge_count = len(edges)
    row_count = edge_count + frame_count + 1
    matrix = np.zeros((row_count, frame_count), dtype=np.float64)
    target_x = np.zeros(row_count, dtype=np.float64)
    target_y = np.zeros(row_count, dtype=np.float64)
    base_weights = np.ones(row_count, dtype=np.float64)
    for edge_index, edge in enumerate(edges):
        matrix[edge_index, edge["i"]] = -1.0
        matrix[edge_index, edge["j"]] = 1.0
        target_x[edge_index] = edge["dx"]
        target_y[edge_index] = edge["dy"]
        base_weights[edge_index] = edge["weight"]
    for index in range(frame_count):
        row = edge_count + index
        matrix[row, index] = 1.0
        target_x[row] = sensor_x[index]
        target_y[row] = sensor_y[index]
        base_weights[row] = sensor_prior_weight
    matrix[-1, 0] = 1.0
    base_weights[-1] = 100.0

    def solve(target: np.ndarray) -> np.ndarray:
        weights = base_weights.copy()
        solution = np.zeros(frame_count, dtype=np.float64)
        for _ in range(5):
            root_weights = np.sqrt(weights)
            solution = np.linalg.lstsq(matrix * root_weights[:, None], target * root_weights, rcond=None)[0]
            if edge_count == 0:
                break
            residuals = np.abs(matrix[:edge_count] @ solution - target[:edge_count])
            scale = max(1.0, float(np.median(residuals)) * 1.4826)
            robust = np.minimum(1.0, 1.5 * scale / np.maximum(residuals, 1e-9))
            weights[:edge_count] = base_weights[:edge_count] * robust
        return solution

    positions_x = solve(target_x)
    positions_y = solve(target_y)
    edge_diagnostics = []
    for edge in edges:
        residual_x = positions_x[edge["j"]] - positions_x[edge["i"]] - edge["dx"]
        residual_y = positions_y[edge["j"]] - positions_y[edge["i"]] - edge["dy"]
        edge_diagnostics.append({**edge, "residual_x": float(residual_x),
                                 "residual_y": float(residual_y),
                                 "residual_norm": float(math.hypot(residual_x, residual_y))})
    return positions_x, positions_y, edge_diagnostics


def align_frames_global(frames: list[Frame], sweep: np.ndarray, vertical: np.ndarray,
                        fov: float, radius_x: int, radius_y: int,
                        min_correlation: float, reverse_sweep: bool,
                        minimum_match_margin: float = 0.008,
                        minimum_texture: float = 4.0,
                        global_sensor_prior: float = 0.08) -> tuple[np.ndarray, np.ndarray, list[dict]]:
    sensor_x, sensor_y = sensor_positions(frames, sweep, vertical, fov, reverse_sweep)
    gray = [grayscale(frame.pixels) for frame in frames]
    gradients = [gradient_magnitude(image) for image in gray]
    height, width = frames[0].pixels.shape[:2]
    edges = []
    for first in range(len(frames)):
        for second in range(first + 1, len(frames)):
            predicted_x = float(sensor_x[second] - sensor_x[first])
            predicted_y = float(sensor_y[second] - sensor_y[first])
            if (width - abs(predicted_x) < width / 3
                    or height - abs(predicted_y) < height / 3):
                continue
            match = match_translation(gray[first], gray[second], predicted_x, predicted_y,
                                      radius_x, radius_y, gradients[first], gradients[second])
            if (match["score"] < min_correlation
                    or match["confidence_margin"] < minimum_match_margin
                    or match["texture"] < minimum_texture):
                continue
            confidence_weight = max(0.08, match["score"] - min_correlation + 0.12)
            ambiguity_weight = min(1.0, max(0.1, match["confidence_margin"] * 10))
            edges.append({
                "i": first, "j": second, "sequence_i": frames[first].sequence,
                "sequence_j": frames[second].sequence,
                "dx": int(match["dx"]), "dy": int(match["dy"]),
                "sensor_dx": predicted_x, "sensor_dy": predicted_y,
                "correlation": match["score"],
                "confidence_margin": match["confidence_margin"],
                "texture": match["texture"],
                "weight": confidence_weight * ambiguity_weight,
            })

    positions_x, positions_y, edge_diagnostics = solve_position_graph(
        len(frames), sensor_x, sensor_y, edges, global_sensor_prior)
    incident = [[] for _ in frames]
    for edge in edge_diagnostics:
        incident[edge["i"]].append(edge)
        incident[edge["j"]].append(edge)
    diagnostics = []
    for index, frame in enumerate(frames):
        related = incident[index]
        previous_x = (positions_x[index] - positions_x[index - 1]) if index else 0.0
        previous_y = (positions_y[index] - positions_y[index - 1]) if index else 0.0
        adjacent_sensor_x = (sensor_x[index] - sensor_x[index - 1]) if index else 0.0
        adjacent_sensor_y = (sensor_y[index] - sensor_y[index - 1]) if index else 0.0
        diagnostics.append({
            "sequence": frame.sequence,
            "sensor_dx": float(adjacent_sensor_x), "sensor_dy": float(adjacent_sensor_y),
            "matched_dx": float(previous_x), "matched_dy": float(previous_y),
            "correlation": round(float(np.mean([edge["correlation"] for edge in related])), 4)
            if related else None,
            "pairwise_constraints": len(related),
            "mean_pairwise_residual": round(float(np.mean([edge["residual_norm"] for edge in related])), 3)
            if related else None,
            "used_sensor_fallback": not bool(related),
            "canvas_x": float(positions_x[index]), "canvas_y": float(positions_y[index]),
        })
    diagnostics[0]["global_pairwise_edges"] = edge_diagnostics
    diagnostics[0]["global_pairwise_edge_count"] = len(edge_diagnostics)
    return positions_x, positions_y, diagnostics


def ordered_palette(colors: tuple[int, ...]) -> np.ndarray:
    rgba = argb_to_rgba(colors)
    components = rgba[:, :3].astype(np.int32)
    luminance = components[:, 0] * 54 + components[:, 1] * 183 + components[:, 2] * 19
    return rgba[np.argsort(luminance)]


def matching_seam(existing: np.ndarray, incoming: np.ndarray, overlap: np.ndarray,
                  cost_mode: str = "rgb", smoothness: float = 0.0,
                  return_details: bool = False) -> tuple[int, int, np.ndarray] | None | tuple[tuple[int, int, np.ndarray] | None, dict]:
    if cost_mode not in ("rgb", "luminance", "edge", "hybrid"):
        raise ValueError(f"Unknown seam cost mode: {cost_mode}")

    def finish(seam: tuple[int, int, np.ndarray] | None, details: dict):
        return (seam, details) if return_details else seam

    rows = np.flatnonzero(overlap.any(axis=1))
    if rows.size == 0:
        return finish(None, {"confidence": 0.0, "mean_cost": None, "failure": "no-overlap"})
    top, bottom = int(rows[0]), int(rows[-1] + 1)
    if not np.all(overlap[top:bottom].any(axis=1)):
        return finish(None, {"confidence": 0.0, "mean_cost": None, "failure": "disconnected-overlap-rows"})
    columns = np.flatnonzero(overlap[top:bottom].all(axis=0))
    if columns.size < 3:
        return finish(None, {"confidence": 0.0, "mean_cost": None, "failure": "narrow-overlap"})
    breaks = np.flatnonzero(np.diff(columns) > 1) + 1
    runs = np.split(columns, breaks)
    columns = max(runs, key=len)
    if columns.size < 3:
        return finish(None, {"confidence": 0.0, "mean_cost": None, "failure": "fragmented-overlap"})
    left, right = int(columns[0]), int(columns[-1] + 1)
    first = existing[top:bottom, left:right, :3].astype(np.int16)
    second = incoming[top:bottom, left:right, :3].astype(np.int16)
    rgb_cost = np.abs(first - second).sum(axis=2).astype(np.float32)
    first_luma = (first[..., 0] * 54 + first[..., 1] * 183 + first[..., 2] * 19) / 256
    second_luma = (second[..., 0] * 54 + second[..., 1] * 183 + second[..., 2] * 19) / 256
    luminance_cost = np.abs(first_luma - second_luma) * 3
    first_edges = gradient_magnitude(first_luma)
    second_edges = gradient_magnitude(second_luma)
    edge_difference = np.abs(first_edges - second_edges)
    boundary_cost = first_edges + second_edges
    edge_cost = (edge_difference + boundary_cost * 0.25) * 3
    if cost_mode == "rgb":
        costs = rgb_cost
        cost_scale = 765.0
    elif cost_mode == "luminance":
        costs = luminance_cost
        cost_scale = 765.0
    elif cost_mode == "edge":
        costs = edge_cost
        cost_scale = 1530.0
    else:
        costs = 0.55 * rgb_cost + 0.25 * luminance_cost + 0.20 * edge_cost
        cost_scale = 918.0
    height, width = costs.shape
    cumulative = costs[0].astype(np.float64)
    parents = np.zeros((height, width), dtype=np.int8)
    for row in range(1, height):
        candidates = np.stack((np.r_[np.inf, cumulative[:-1] + smoothness],
                               cumulative,
                               np.r_[cumulative[1:] + smoothness, np.inf]))
        choices = np.argmin(candidates, axis=0)
        parents[row] = choices.astype(np.int8) - 1
        cumulative = costs[row] + candidates[choices, np.arange(width)]
    path = np.empty(height, dtype=np.int32)
    path[-1] = int(np.argmin(cumulative))
    for row in range(height - 1, 0, -1):
        path[row - 1] = path[row] + parents[row, path[row]]
    seam = (top, bottom, path + left)
    selected_costs = costs[np.arange(height), path]
    mean_cost = float(selected_costs.mean())
    normalized_cost = min(1.0, mean_cost / cost_scale)
    confidence = max(0.0, 1.0 - normalized_cost)
    path_smoothness = float(np.abs(np.diff(path)).mean()) if path.size > 1 else 0.0
    return finish(seam, {
        "confidence": round(confidence, 4),
        "mean_cost": round(mean_cost, 3),
        "normalized_cost": round(normalized_cost, 4),
        "path_smoothness": round(path_smoothness, 3),
        "overlap_width": right - left,
        "overlap_height": height,
        "cost_mode": cost_mode,
        "smoothness_penalty": smoothness,
    })


def compose(frames: list[Frame], positions_x: np.ndarray, positions_y: np.ndarray,
            palette: tuple[int, ...], blend: str, fov: float,
            crop: str = "none", seam_cost: str = "rgb",
            seam_smoothness: float = 0.0,
            seam_min_confidence: float = 0.2) -> tuple[np.ndarray, dict]:
    height, width = frames[0].pixels.shape[:2]
    lefts = np.rint(positions_x).astype(np.int32)
    tops = np.rint(positions_y).astype(np.int32)
    focal = width / (2 * math.tan(math.radians(fov / 2)))
    center_x = (width - 1) / 2
    projected_x = np.rint(focal * np.arctan((np.arange(width) - center_x) / focal) + center_x).astype(np.int32)
    min_left = int(min(lefts + int(projected_x.min())))
    min_top = int(min(tops))
    max_right = int(max(lefts + int(projected_x.max()) + 1))
    max_bottom = int(max(tops + height))
    canvas_width, canvas_height = max_right - min_left, max_bottom - min_top
    if (canvas_width <= 0 or canvas_width > MAX_CANVAS_WIDTH
            or canvas_height <= 0 or canvas_height > MAX_CANVAS_HEIGHT
            or canvas_width * canvas_height > MAX_CANVAS_PIXELS):
        raise ValueError(f"Canvas size out of bounds: {canvas_width}x{canvas_height}")

    rgb_sums = np.zeros((canvas_height, canvas_width, 3), dtype=np.uint32)
    weight_sums = np.zeros((canvas_height, canvas_width), dtype=np.uint32)
    hard_pixels = np.zeros((canvas_height, canvas_width, 4), dtype=np.uint8)
    hard_weights = np.zeros((canvas_height, canvas_width), dtype=np.uint8)
    feather = max(8, min(32, width // 4))
    x_weights = np.minimum(feather, np.minimum(np.arange(width) + 1, width - np.arange(width)))
    y_weights = np.minimum(feather, np.minimum(np.arange(height) + 1, height - np.arange(height)))
    seam_results = []
    for frame_index, (frame, left, top) in enumerate(zip(frames, lefts, tops)):
        y0 = int(top - min_top)
        if blend == "seam":
            layer = np.zeros_like(hard_pixels)
            layer_mask = np.zeros((canvas_height, canvas_width), dtype=bool)
            for source_x, local_x in enumerate(projected_x):
                target_x = int(left + local_x - min_left)
                layer[y0:y0 + height, target_x] = frame.pixels[:, source_x, :]
                layer_mask[y0:y0 + height, target_x] = True
            existing_mask = hard_weights > 0
            overlap = existing_mask & layer_mask
            seam, seam_details = matching_seam(
                hard_pixels, layer, overlap, seam_cost, seam_smoothness, return_details=True)
            use_incoming = layer_mask & ~existing_mask
            if seam is not None and seam_details["confidence"] >= seam_min_confidence:
                seam_top, seam_bottom, seam_path = seam
                columns = np.arange(canvas_width)[None, :]
                moving_right = frame_index == 0 or lefts[frame_index] >= lefts[frame_index - 1]
                side = columns >= seam_path[:, None] if moving_right else columns <= seam_path[:, None]
                use_incoming[seam_top:seam_bottom] |= overlap[seam_top:seam_bottom] & side
                seam_results.append({"sequence": frame.sequence, "top": int(seam_top + min_top),
                                     "bottom": int(seam_bottom + min_top),
                                     "path_x": (seam_path + min_left).tolist(),
                                     "applied": True, **seam_details})
            else:
                seam_results.append({"sequence": frame.sequence, "applied": False,
                                     "fallback": "kept-existing-overlap", **seam_details})
            hard_pixels[use_incoming] = layer[use_incoming]
            hard_weights[layer_mask] = 1
            continue
        for source_x, local_x in enumerate(projected_x):
            target_x = int(left + local_x - min_left)
            if target_x < 0 or target_x >= canvas_width:
                continue
            weights = np.minimum(y_weights, x_weights[source_x]).astype(np.uint32)
            target_weights = weight_sums[y0:y0 + height, target_x]
            if blend == "hard":
                current = hard_weights[y0:y0 + height, target_x]
                replace = weights > current
                target = hard_pixels[y0:y0 + height, target_x]
                target[replace] = frame.pixels[:, source_x, :][replace]
                current[replace] = weights[replace].astype(np.uint8)
            else:
                rgb_sums[y0:y0 + height, target_x] += frame.pixels[:, source_x, :3].astype(np.uint32) * weights[:, None]
                target_weights += weights

    valid = hard_weights > 0 if blend in ("hard", "seam") else weight_sums > 0
    if blend in ("hard", "seam"):
        averaged = hard_pixels[..., :3]
    else:
        averaged = np.zeros_like(rgb_sums, dtype=np.uint8)
        averaged[valid] = (rgb_sums[valid] // weight_sums[valid, None]).astype(np.uint8)
    shades = ordered_palette(palette)
    shade_luminance = shades[:, 0].astype(np.int32) * 54 + shades[:, 1].astype(np.int32) * 183 + shades[:, 2].astype(np.int32) * 19
    thresholds = ((shade_luminance[:-1] + shade_luminance[1:]) // 2).astype(np.int32)
    luminance = averaged[..., 0].astype(np.int32) * 54 + averaged[..., 1].astype(np.int32) * 183 + averaged[..., 2].astype(np.int32) * 19
    indices = np.searchsorted(thresholds, luminance, side="left")
    output = shades[indices]
    output[~valid] = shades[-1]
    common_top = int(max(tops))
    common_bottom = int(min(tops + height))
    common_height = max(0, common_bottom - common_top)
    horizontal_span = int(max(lefts) - min(lefts))
    vertical_span = int(max(tops) - min(tops))
    apply_common_crop = (crop == "auto" and len(frames) > 1
                         and horizontal_span > vertical_span
                         and common_height >= math.ceil(height / 2))
    if apply_common_crop:
        first_row = common_top - min_top
        last_row = common_bottom - min_top
        output = output[first_row:last_row]
        valid = valid[first_row:last_row]
        min_top = common_top
        max_bottom = common_bottom
        canvas_height = max_bottom - min_top
    bounds = {
        "left": min_left,
        "top": min_top,
        "right": max_right,
        "bottom": max_bottom,
        "width": canvas_width,
        "height": canvas_height,
        "uncovered_pixels": int(np.count_nonzero(~valid)),
        "crop_mode": crop,
        "common_band_applied": bool(apply_common_crop),
        "common_band_height": common_height,
        "horizontal_span": horizontal_span,
        "vertical_span": vertical_span,
        "seams": seam_results,
    }
    return output, bounds


def projection_coordinates(width: int, height: int, fov: float,
                           projection: str) -> tuple[np.ndarray, np.ndarray]:
    source_y, source_x = np.indices((height, width), dtype=np.float64)
    center_x = (width - 1) / 2
    center_y = (height - 1) / 2
    if projection == "integer":
        return source_x.astype(np.int32), source_y.astype(np.int32)

    focal = width / (2 * math.tan(math.radians(fov / 2)))
    ray_x = source_x - center_x
    ray_y = source_y - center_y
    target_x = focal * np.arctan(ray_x / focal) + center_x
    if projection == "horizontal":
        target_y = source_y
    elif projection == "cylindrical":
        target_y = focal * ray_y / np.sqrt(focal * focal + ray_x * ray_x) + center_y
    else:
        raise ValueError(f"Unknown projection: {projection}")
    return np.rint(target_x).astype(np.int32), np.rint(target_y).astype(np.int32)


def largest_valid_rectangle(valid_mask: np.ndarray) -> tuple[int, int, int, int]:
    height, width = valid_mask.shape
    histogram = np.zeros(width, dtype=np.int32)
    best = (0, 0, 0, 0)
    best_area = 0
    for row in range(height):
        histogram = np.where(valid_mask[row], histogram + 1, 0)
        stack: list[int] = []
        for column in range(width + 1):
            current = int(histogram[column]) if column < width else 0
            while stack and int(histogram[stack[-1]]) > current:
                bar = stack.pop()
                rect_height = int(histogram[bar])
                left = stack[-1] + 1 if stack else 0
                rect_width = column - left
                area = rect_height * rect_width
                if area > best_area:
                    best_area = area
                    best = (left, row - rect_height + 1, column, row + 1)
            stack.append(column)
    return best


def unified_palette_colors(frames: list[Frame], palette: tuple[int, ...] | None) -> np.ndarray:
    colors = palette if palette is not None else frames[0].palette
    rgba = argb_to_rgba(colors)
    if rgba.shape != (4, 4):
        raise ValueError("Unified palette must contain exactly four RGBA colors")
    return rgba


def parse_palette_color(value: str) -> int:
    text = value.strip().lstrip("#")
    if len(text) == 6:
        text = "FF" + text
    if len(text) != 8:
        raise argparse.ArgumentTypeError("Palette colors must be RRGGBB or AARRGGBB hex values")
    try:
        return int(text, 16)
    except ValueError as error:
        raise argparse.ArgumentTypeError(f"Invalid palette color: {value}") from error


def compose_pixel_preserving(frames: list[Frame], positions_x: np.ndarray,
                             positions_y: np.ndarray, fov: float = 45,
                             projection: str = "integer", palette_mode: str = "native",
                             unified_palette: tuple[int, ...] | None = None,
                             color_distance: str = "rgb", crop: str = "none",
                             overlap_selection: str = "center", seam_cost: str = "rgb",
                             seam_smoothness: float = 0.0,
                             seam_min_confidence: float = 0.2) -> PixelRenderResult:
    if not frames:
        raise ValueError("At least one frame is required")
    if palette_mode not in ("native", "unified"):
        raise ValueError(f"Unknown palette mode: {palette_mode}")
    if color_distance not in ("rgb", "luminance"):
        raise ValueError(f"Unknown unified color distance: {color_distance}")
    if crop not in ("none", "largest"):
        raise ValueError(f"Unknown pixel-preserving crop mode: {crop}")
    if overlap_selection not in ("center", "seam"):
        raise ValueError(f"Unknown pixel overlap selection: {overlap_selection}")

    height, width = frames[0].pixels.shape[:2]
    if any(frame.pixels.shape[:2] != (height, width) for frame in frames):
        raise ValueError("Panorama photos have inconsistent dimensions")
    if len(positions_x) != len(frames) or len(positions_y) != len(frames):
        raise ValueError("Every frame must have one x/y position")

    projected_x, projected_y = projection_coordinates(width, height, fov, projection)
    integer_x = np.rint(positions_x).astype(np.int32)
    integer_y = np.rint(positions_y).astype(np.int32)
    min_x = min(int(left + int(projected_x.min())) for left in integer_x)
    min_y = min(int(top + int(projected_y.min())) for top in integer_y)
    max_x = max(int(left + int(projected_x.max()) + 1) for left in integer_x)
    max_y = max(int(top + int(projected_y.max()) + 1) for top in integer_y)
    canvas_width, canvas_height = max_x - min_x, max_y - min_y
    if (canvas_width <= 0 or canvas_width > 8192 or canvas_height <= 0 or canvas_height > 2048
            or canvas_width * canvas_height > MAX_CANVAS_PIXELS):
        raise ValueError(f"Canvas size out of bounds: {canvas_width}x{canvas_height}")

    canvas = np.zeros((canvas_height, canvas_width, 4), dtype=np.uint8)
    valid = np.zeros((canvas_height, canvas_width), dtype=bool)
    provenance = np.full((canvas_height, canvas_width), -1, dtype=np.int32)
    quality = np.full((canvas_height, canvas_width), -1, dtype=np.int16)
    source_pixels_dropped = 0
    overlap_pixels = 0
    source_size = width * height
    source_indices = np.arange(source_size, dtype=np.int32)
    source_quality = np.minimum.reduce((
        np.tile(np.arange(width, 0, -1, dtype=np.int16), height),
        np.repeat(np.arange(height, 0, -1, dtype=np.int16), width),
        np.tile(np.arange(1, width + 1, dtype=np.int16), height),
        np.repeat(np.arange(1, height + 1, dtype=np.int16), width),
    ))
    seam_results = []
    unified_colors = unified_palette_colors(frames, unified_palette) if palette_mode == "unified" else None

    for frame_index, (frame, left, top) in enumerate(zip(frames, integer_x, integer_y)):
        target_x = (left + projected_x - min_x).ravel()
        target_y = (top + projected_y - min_y).ravel()
        target_indices = target_y * canvas_width + target_x
        order = np.lexsort((source_indices, -source_quality, target_indices))
        sorted_targets = target_indices[order]
        first_in_target = np.r_[True, sorted_targets[1:] != sorted_targets[:-1]]
        chosen_sources = order[first_in_target]
        chosen_targets = sorted_targets[first_in_target]
        source_pixels_dropped += source_size - chosen_sources.size
        flat_valid = valid.ravel()
        already_covered = flat_valid[chosen_targets]
        overlap_pixels += int(np.count_nonzero(already_covered))
        chosen_quality = source_quality[chosen_sources]
        replace = (~already_covered) | (chosen_quality > quality.ravel()[chosen_targets])
        if overlap_selection == "seam" and np.any(already_covered):
            incoming_layer = np.zeros_like(canvas)
            incoming_valid = np.zeros_like(valid)
            incoming_layer.reshape(-1, 4)[chosen_targets] = frame.pixels.reshape(-1, 4)[chosen_sources]
            incoming_valid.ravel()[chosen_targets] = True
            seam, seam_details = matching_seam(
                canvas, incoming_layer, valid & incoming_valid, seam_cost,
                seam_smoothness, return_details=True)
            if seam is not None and seam_details["confidence"] >= seam_min_confidence:
                seam_top, seam_bottom, seam_path = seam
                seam_side = np.zeros_like(valid)
                moving_right = frame_index == 0 or integer_x[frame_index] >= integer_x[frame_index - 1]
                for seam_row, seam_column in enumerate(seam_path, start=seam_top):
                    if moving_right:
                        seam_side[seam_row, seam_column:] = True
                    else:
                        seam_side[seam_row, :seam_column + 1] = True
                replace = (~already_covered) | seam_side.ravel()[chosen_targets]
                seam_results.append({"sequence": frame.sequence, "applied": True,
                                     "top": int(seam_top + min_y), "bottom": int(seam_bottom + min_y),
                                     "path_x": (seam_path + min_x).tolist(), **seam_details})
            else:
                seam_results.append({"sequence": frame.sequence, "applied": False,
                                     "fallback": "center-weight", **seam_details})
        destinations = chosen_targets[replace]
        selected_sources = chosen_sources[replace]
        flat_canvas = canvas.reshape(-1, 4)
        flat_canvas[destinations] = frame.pixels.reshape(-1, 4)[selected_sources]
        if palette_mode == "unified":
            source_rgb = flat_canvas[destinations, :3].astype(np.int32)
            palette_rgb = unified_colors[:, :3].astype(np.int32)
            if color_distance == "rgb":
                distances = np.sum((source_rgb[:, None, :] - palette_rgb[None, :, :]) ** 2, axis=2)
            else:
                source_luma = source_rgb @ np.array([54, 183, 19], dtype=np.int32)
                palette_luma = palette_rgb @ np.array([54, 183, 19], dtype=np.int32)
                distances = np.abs(source_luma[:, None] - palette_luma[None, :])
            flat_canvas[destinations] = unified_colors[np.argmin(distances, axis=1)]
        valid.ravel()[destinations] = True
        provenance.ravel()[destinations] = frame_index * source_size + selected_sources
        quality.ravel()[destinations] = chosen_quality[replace]

    original_bounds = {"left": min_x, "top": min_y, "right": max_x, "bottom": max_y,
                       "width": canvas_width, "height": canvas_height}
    largest_rectangle = largest_valid_rectangle(valid)
    largest_absolute = [min_x + largest_rectangle[0], min_y + largest_rectangle[1],
                        min_x + largest_rectangle[2], min_y + largest_rectangle[3]]
    crop_rect = (0, 0, canvas_width, canvas_height)
    if crop == "largest":
        crop_rect = largest_rectangle
        crop_left, crop_top, crop_right, crop_bottom = crop_rect
        if crop_right <= crop_left or crop_bottom <= crop_top:
            raise ValueError("No fully covered rectangle is available")
        canvas = canvas[crop_top:crop_bottom, crop_left:crop_right]
        valid = valid[crop_top:crop_bottom, crop_left:crop_right]
        provenance = provenance[crop_top:crop_bottom, crop_left:crop_right]
        min_x += crop_left
        min_y += crop_top

    bounds = {
        **original_bounds,
        "left": min_x,
        "top": min_y,
        "right": min_x + canvas.shape[1],
        "bottom": min_y + canvas.shape[0],
        "width": int(canvas.shape[1]),
        "height": int(canvas.shape[0]),
        "projection": projection,
        "palette_mode": palette_mode,
        "crop_mode": crop,
        "crop_rect": list(crop_rect),
        "largest_fully_covered_rectangle": largest_absolute,
        "uncovered_pixels": int(np.count_nonzero(~valid)),
        "overlap_selection": overlap_selection,
        "seams": seam_results,
    }
    metrics = {
        "valid_pixels": int(np.count_nonzero(valid)),
        "uncovered_pixels": int(np.count_nonzero(~valid)),
        "source_pixels_dropped_by_projection": source_pixels_dropped,
        "overlap_pixels_considered": overlap_pixels,
        "pixel_provenance_complete": bool(np.all(provenance[valid] >= 0)),
        "pixel_color_preservation": ("native" if palette_mode == "native" else "unified"),
        "seams_applied": sum(bool(seam["applied"]) for seam in seam_results),
        "seams_rejected": sum(not seam["applied"] for seam in seam_results),
        "unified_palette_argb": ([int(color) for color in unified_palette]
                      if palette_mode == "unified" and unified_palette is not None
                      else list(frames[0].palette) if palette_mode == "unified" else None),
        "unified_color_distance": color_distance if palette_mode == "unified" else None,
    }
    return PixelRenderResult(canvas, valid, provenance, bounds, metrics)


def pixel_integrity_metrics(result: PixelRenderResult, frames: list[Frame]) -> dict:
    source_size = frames[0].pixels.shape[0] * frames[0].pixels.shape[1]
    exact_pixels = 0
    valid_count = int(np.count_nonzero(result.valid_mask))
    for frame_index, frame in enumerate(frames):
        selected = result.valid_mask & (result.provenance // source_size == frame_index)
        source_indices = result.provenance[selected] % source_size
        exact_pixels += int(np.count_nonzero(
            np.all(result.pixels[selected] == frame.pixels.reshape(-1, 4)[source_indices], axis=1)
        ))
    return {
        "exact_source_pixel_fraction": exact_pixels / max(1, valid_count),
        "valid_pixels_with_provenance": int(np.count_nonzero(result.valid_mask & (result.provenance >= 0))),
        "provenance_complete": bool(np.all(result.provenance[result.valid_mask] >= 0)),
    }


def overlap_disagreement(frames: list[Frame], positions_x: np.ndarray,
                         positions_y: np.ndarray, fov: float,
                         projection: str) -> dict:
    height, width = frames[0].pixels.shape[:2]
    projected_x, projected_y = projection_coordinates(width, height, fov, projection)
    lefts = np.rint(positions_x).astype(np.int32)
    tops = np.rint(positions_y).astype(np.int32)
    min_x = min(int(left + int(projected_x.min())) for left in lefts)
    min_y = min(int(top + int(projected_y.min())) for top in tops)
    max_x = max(int(left + int(projected_x.max()) + 1) for left in lefts)
    canvas_width = max_x - min_x
    source_size = width * height
    source_indices = np.arange(source_size, dtype=np.int32)
    source_quality = np.minimum.reduce((
        np.tile(np.arange(width, 0, -1, dtype=np.int16), height),
        np.repeat(np.arange(height, 0, -1, dtype=np.int16), width),
        np.tile(np.arange(1, width + 1, dtype=np.int16), height),
        np.repeat(np.arange(1, height + 1, dtype=np.int16), width),
    ))
    samples = []
    for frame, left, top in zip(frames, lefts, tops):
        target_x = (left + projected_x - min_x).ravel()
        target_y = (top + projected_y - min_y).ravel()
        keys = target_y * canvas_width + target_x
        order = np.lexsort((source_indices, -source_quality, keys))
        sorted_keys = keys[order]
        first = np.r_[True, sorted_keys[1:] != sorted_keys[:-1]]
        selected_sources = order[first]
        samples.append((sorted_keys[first], frame.pixels.reshape(-1, 4)[selected_sources, :3]))

    minimum_overlap = max(64, width * height // 100)
    total_difference = 0
    total_samples = 0
    overlapping_pairs = 0
    for first_index in range(len(samples)):
        for second_index in range(first_index + 1, len(samples)):
            common, first_locations, second_locations = np.intersect1d(
                samples[first_index][0], samples[second_index][0], return_indices=True)
            if common.size < minimum_overlap:
                continue
            differences = np.abs(
                samples[first_index][1][first_locations].astype(np.int16)
                - samples[second_index][1][second_locations].astype(np.int16)
            ).sum(axis=1)
            total_difference += int(differences.sum())
            total_samples += int(differences.size)
            overlapping_pairs += 1
    return {
        "overlapping_frame_pairs": overlapping_pairs,
        "overlap_samples": total_samples,
        "overlap_rgb_l1_mean": total_difference / max(1, total_samples),
    }


def run_quality_benchmark(args: argparse.Namespace, session: dict,
                          frames: list[Frame], sweep_axis: str,
                          vertical_axis: str, angles: dict[str, np.ndarray]) -> pathlib.Path:
    benchmark_dir = args.output_dir / f"benchmark_{session['session_id']}"
    benchmark_dir.mkdir(parents=True, exist_ok=True)
    fov = args.benchmark_fov
    axis = sweep_axis if args.axes[0] == "auto" else args.axes[0]
    vertical = args.vertical_axis if args.vertical_axis != "auto" else vertical_axis
    variants = [
        {"name": "current", "alignment": "image", "render": "current",
         "projection": "horizontal", "crop": "auto", "blend": "hard"},
        {"name": "pixel-integrity", "alignment": "image", "render": "native",
         "projection": "integer", "crop": "none", "blend": "hard", "overlap": "center"},
        {"name": "improved-image-alignment", "alignment": "image-improved", "render": "native",
         "projection": "integer", "crop": "none", "blend": "hard", "overlap": "center"},
        {"name": "global-alignment", "alignment": "global", "render": "native",
         "projection": "integer", "crop": "none", "blend": "hard", "overlap": "center"},
        {"name": "optimized-seam", "alignment": "image-improved", "render": "native",
         "projection": "integer", "crop": "none", "blend": "hard", "overlap": "seam"},
        {"name": "complete-cylindrical", "alignment": "global", "render": "native",
         "projection": "cylindrical", "crop": "none", "blend": "hard", "overlap": "center"},
        {"name": "unified-palette", "alignment": "image-improved", "render": "unified",
         "projection": "integer", "crop": "none", "blend": "hard", "overlap": "center"},
    ]
    source_colors = set()
    source_palettes = {tuple(frame.palette) for frame in frames}
    for frame in frames:
        source_colors.update(map(tuple, np.unique(frame.pixels.reshape(-1, 4), axis=0)))
    results = []
    thumbnails = []

    for index, variant in enumerate(variants, start=1):
        started = time.perf_counter()
        positions_x, positions_y, alignment_diagnostics = align_frames(
            frames, angles[axis], angles[vertical], fov, variant["alignment"],
            args.radius_x, args.radius_y, args.min_correlation, args.reverse_sweep,
            args.minimum_match_margin, args.minimum_texture, args.global_sensor_prior)
        alignment_seconds = time.perf_counter() - started
        output = benchmark_dir / f"{index:02d}_{variant['name']}.png"
        if variant["render"] == "current":
            image, bounds = compose(frames, positions_x, positions_y, frames[0].palette,
                                    variant["blend"], fov, variant["crop"],
                                    args.seam_cost, args.seam_smoothness,
                                    args.seam_min_confidence)
            Image.fromarray(image, "RGBA").save(output)
            write_diagnostic(output.with_name(output.stem + "_diagnostic.png"), image, frames,
                             positions_x, positions_y, alignment_diagnostics, bounds,
                             axis, vertical, fov, variant["alignment"], variant["blend"])
            provenance_metrics = {"exact_source_pixel_fraction": None,
                                  "provenance_complete": False}
            output_colors = set(map(tuple, np.unique(image.reshape(-1, 4), axis=0)))
            uncovered_pixels = bounds["uncovered_pixels"]
            seam_results = bounds.get("seams", [])
            projection = "horizontal"
            render_specific_metrics = {"pixel_provenance_available": False,
                                       "projection_source_samples_dropped": None}
        else:
            result = compose_pixel_preserving(
                frames, positions_x, positions_y, fov, variant["projection"], variant["render"],
                None, args.color_distance, variant["crop"], variant["overlap"],
                args.seam_cost, args.seam_smoothness, args.seam_min_confidence)
            Image.fromarray(result.pixels, "RGBA").save(output)
            write_pixel_diagnostic(output.with_name(output.stem + "_diagnostic.png"), result,
                                   frames, positions_x, positions_y, alignment_diagnostics,
                                   axis, vertical, fov, variant["projection"], variant["render"])
            bounds = result.bounds
            provenance_metrics = pixel_integrity_metrics(result, frames)
            output_colors = set(map(tuple, np.unique(result.pixels[result.valid_mask], axis=0)))
            uncovered_pixels = result.metrics["uncovered_pixels"]
            seam_results = result.bounds.get("seams", [])
            projection = variant["projection"]
            render_specific_metrics = {
                **result.metrics,
                **provenance_metrics,
                "pixel_provenance_available": True,
                "projection_source_samples_dropped": result.metrics["source_pixels_dropped_by_projection"],
            }
        processing_seconds = time.perf_counter() - started
        overlap_metrics = overlap_disagreement(frames, positions_x, positions_y, fov, projection)
        scores = [item["correlation"] for item in alignment_diagnostics
                  if item.get("correlation") is not None]
        residuals = [edge["residual_norm"]
                     for edge in alignment_diagnostics[0].get("global_pairwise_edges", [])]
        if not residuals:
            residuals = [math.hypot(item["matched_dx"] - item["sensor_dx"],
                                    item["matched_dy"] - item["sensor_dy"])
                         for item in alignment_diagnostics[1:]]
        seam_confidences = [item["confidence"] for item in seam_results if "confidence" in item]
        seam_costs = [item["mean_cost"] for item in seam_results if item.get("mean_cost") is not None]
        seam_smoothness = [item["path_smoothness"] for item in seam_results
                   if item.get("path_smoothness") is not None]
        metrics = {
            "variant": variant["name"],
            "alignment": variant["alignment"],
            "projection": projection,
            "palette_mode": variant["render"],
            "blend": variant["blend"],
            "size": list(Image.open(output).size),
            "uncovered_pixels": uncovered_pixels,
            "uncovered_fraction": uncovered_pixels / max(1, bounds["width"] * bounds["height"]),
            "processing_seconds": round(processing_seconds, 4),
            "alignment_seconds": round(alignment_seconds, 4),
            "mean_alignment_score": round(float(np.mean(scores)), 4) if scores else None,
            "fallback_count": sum(bool(item.get("used_sensor_fallback"))
                                   for item in alignment_diagnostics),
            "pairwise_constraints": alignment_diagnostics[0].get("global_pairwise_edge_count", 0),
            "geometric_residual_mean_px": round(float(np.mean(residuals)), 3) if residuals else None,
            "overlap_disagreement": overlap_metrics,
            "seams_applied": sum(bool(item.get("applied", True)) for item in seam_results),
            "seams_rejected": sum(not bool(item.get("applied", True)) for item in seam_results),
            "seam_confidence_mean": round(float(np.mean(seam_confidences)), 4) if seam_confidences else None,
            "seam_mean_cost": round(float(np.mean(seam_costs)), 3) if seam_costs else None,
            "seam_path_smoothness_mean": round(float(np.mean(seam_smoothness)), 3)
            if seam_smoothness else None,
            "unique_output_colors": len(output_colors),
            "source_color_set_coverage": round(len(output_colors & source_colors) / max(1, len(output_colors)), 4),
            "source_palette_count": len(source_palettes),
            **provenance_metrics,
            **render_specific_metrics,
            "bounds": bounds,
            "alignment_diagnostics": alignment_diagnostics,
            "output_path": output.name,
            "valid_mask_path": output.stem + "_valid.png" if variant["render"] != "current" else None,
            "provenance_path": output.stem + "_provenance.npz" if variant["render"] != "current" else None,
        }
        results.append(metrics)
        rgba = Image.open(output).convert("RGBA")
        background = Image.new("RGBA", rgba.size, (255, 255, 255, 255))
        background.alpha_composite(rgba)
        thumbnail = background.convert("RGB")
        thumbnail.thumbnail((450, 230), Image.Resampling.NEAREST)
        thumbnails.append((variant["name"], thumbnail.copy(), metrics))

    cell_width, cell_height, columns = 480, 290, 3
    rows = math.ceil(len(thumbnails) / columns)
    comparison = Image.new("RGB", (columns * cell_width, rows * cell_height), "#f2f3f4")
    draw = ImageDraw.Draw(comparison)
    for index, (name, thumbnail, metrics) in enumerate(thumbnails):
        x = (index % columns) * cell_width + 12
        y = (index // columns) * cell_height
        draw.text((x, y + 8),
                  f"{name} | {metrics['size'][0]}x{metrics['size'][1]} | gaps {metrics['uncovered_pixels']}",
                  fill="#101820")
        comparison.paste(thumbnail, (x, y + 35))
    comparison_path = benchmark_dir / "comparison.png"
    comparison.save(comparison_path)
    report = {
        "session_id": session["session_id"],
        "title": session["title"],
        "source_bundle": (args.source_dir.as_posix() if args.source_dir is not None
                          else "single ADB extraction reused in memory"),
        "source_extracted_once": True,
        "source_frame_count": len(frames),
        "source_palette_count": len(source_palettes),
        "source_unique_rgba_colors": len(source_colors),
        "common_parameters": {
            "sweep_axis": axis, "vertical_axis": vertical, "fov_degrees": fov,
            "reverse_sweep": args.reverse_sweep, "radius_x": args.radius_x,
            "radius_y": args.radius_y, "minimum_correlation": args.min_correlation,
            "minimum_match_margin": args.minimum_match_margin,
            "minimum_texture": args.minimum_texture,
            "global_sensor_prior": args.global_sensor_prior,
        },
        "comparison_sheet": comparison_path.name,
        "variants": results,
    }
    report_path = benchmark_dir / "benchmark.json"
    report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    return report_path


def write_diagnostic(output_path: pathlib.Path, panorama: np.ndarray, frames: list[Frame],
                     positions_x: np.ndarray, positions_y: np.ndarray,
                     diagnostics: list[dict], bounds: dict, axis: str, vertical_axis: str,
                     fov: float, alignment: str, blend: str) -> None:
    image = Image.fromarray(panorama, "RGBA").convert("RGB")
    draw = ImageDraw.Draw(image)
    colors = ((0, 255, 255), (255, 0, 255), (255, 255, 0), (0, 255, 0))
    for index, frame in enumerate(frames):
        left = int(round(positions_x[index] - bounds["left"]))
        top = int(round(positions_y[index] - bounds["top"]))
        color = colors[index % len(colors)]
        draw.rectangle((left, top, left + frame.pixels.shape[1] - 1,
                        top + frame.pixels.shape[0] - 1), outline=color, width=1)
    image.save(output_path)
    frame_read_order = {
        frame.sequence: rank
        for rank, frame in enumerate(sorted(frames, key=lambda item: item.capture_timestamp_ns), start=1)
    }
    records = {
        "sweep_axis": axis,
        "vertical_axis": vertical_axis,
        "fov_degrees": fov,
        "alignment": alignment,
        "blend": blend,
        "crop_bounds": bounds,
        "frames": [
            {
                **diagnostics[index],
                "yaw": frame.yaw,
                "pitch": frame.pitch,
                "roll": frame.roll,
                "orientation_timestamp_ns": frame.orientation_timestamp_ns,
                "capture_timestamp_ns": frame.capture_timestamp_ns,
                "frame_read_order": frame_read_order[frame.sequence],
                "orientation_to_frame_read_ms": round(
                    (frame.capture_timestamp_ns - frame.orientation_timestamp_ns) / 1_000_000, 1
                ),
                "canvas_x": float(positions_x[index]),
                "canvas_y": float(positions_y[index]),
            }
            for index, frame in enumerate(frames)
        ],
    }
    output_path.with_suffix(".json").write_text(json.dumps(records, indent=2), encoding="utf-8")
    write_trajectory(output_path, frames, positions_x, positions_y)


def write_trajectory(output_path: pathlib.Path, frames: list[Frame],
                     positions_x: np.ndarray, positions_y: np.ndarray) -> pathlib.Path:
    frame_height, frame_width = frames[0].pixels.shape[:2]
    min_x = float(np.min(positions_x))
    min_y = float(np.min(positions_y))
    span_x = float(np.max(positions_x + frame_width) - min_x)
    span_y = float(np.max(positions_y + frame_height) - min_y)
    margin = 44
    header = 38
    scale = min(3.0, 1400 / max(1.0, span_x), 900 / max(1.0, span_y))
    image_width = int(math.ceil(span_x * scale)) + margin * 2
    image_height = int(math.ceil(span_y * scale)) + header + margin * 2
    image = Image.new("RGB", (image_width, image_height), "#f5f7f8")
    draw = ImageDraw.Draw(image)
    draw.text((margin, 12), "Capture order: arrows follow sequence; labels are frame sequence numbers",
              fill="#202830")
    colors = ("#007f87", "#ba4a37", "#5265a7", "#7b6a18", "#a43d75",
              "#387a42", "#8054a4", "#a05a20")
    centers = []
    for index in range(len(frames)):
        left = margin + (float(positions_x[index]) - min_x) * scale
        top = header + margin + (float(positions_y[index]) - min_y) * scale
        centers.append((left + frame_width * scale / 2, top + frame_height * scale / 2))

    for start, end in zip(centers, centers[1:]):
        dx, dy = end[0] - start[0], end[1] - start[1]
        if math.hypot(dx, dy) < 1:
            continue
        angle = math.atan2(dy, dx)
        arrow_size = 8
        draw.line((start, end), fill="#263746", width=2)
        draw.polygon((
            end,
            (end[0] - arrow_size * math.cos(angle - 0.45),
             end[1] - arrow_size * math.sin(angle - 0.45)),
            (end[0] - arrow_size * math.cos(angle + 0.45),
             end[1] - arrow_size * math.sin(angle + 0.45)),
        ), fill="#263746")

    for index, frame in enumerate(frames):
        left = margin + (float(positions_x[index]) - min_x) * scale
        top = header + margin + (float(positions_y[index]) - min_y) * scale
        right = left + frame_width * scale
        bottom = top + frame_height * scale
        color = colors[index % len(colors)]
        draw.rectangle((left, top, right, bottom), outline=color, width=max(1, int(scale)))
        label = str(frame.sequence)
        center_x, center_y = centers[index]
        text_bounds = draw.textbbox((center_x + 3, center_y + 3), label)
        draw.rectangle(text_bounds, fill="#ffffff")
        draw.text((center_x + 3, center_y + 3), label, fill="#15202b")

    trajectory_path = output_path.with_name(
        output_path.stem.removesuffix("_diagnostic") + "_trajectory.png"
    )
    image.save(trajectory_path)
    return trajectory_path


def write_pixel_diagnostic(output_path: pathlib.Path, result: PixelRenderResult,
                           frames: list[Frame], positions_x: np.ndarray,
                           positions_y: np.ndarray, diagnostics: list[dict],
                           axis: str, vertical_axis: str, fov: float,
                           projection: str, palette_mode: str) -> None:
    image = Image.fromarray(result.pixels, "RGBA").convert("RGB")
    draw = ImageDraw.Draw(image)
    colors = ((0, 255, 255), (255, 0, 255), (255, 255, 0), (0, 255, 0))
    for index, frame in enumerate(frames):
        left = int(round(positions_x[index] - result.bounds["left"]))
        top = int(round(positions_y[index] - result.bounds["top"]))
        draw.rectangle((left, top, left + frame.pixels.shape[1] - 1,
                        top + frame.pixels.shape[0] - 1), outline=colors[index % len(colors)])
    image.save(output_path)

    stem = output_path.stem.removesuffix("_diagnostic")
    mask_name = stem + "_valid.png"
    provenance_name = stem + "_provenance.npz"
    Image.fromarray(result.valid_mask.astype(np.uint8) * 255, "L").save(output_path.with_name(mask_name))
    np.savez_compressed(output_path.with_name(provenance_name),
                        valid_mask=result.valid_mask, provenance=result.provenance)
    source_size = frames[0].pixels.shape[0] * frames[0].pixels.shape[1]
    exact_pixels = 0
    for frame_index, frame in enumerate(frames):
        selected = result.valid_mask & (result.provenance // source_size == frame_index)
        source_indices = result.provenance[selected] % source_size
        exact_pixels += int(np.count_nonzero(
            np.all(result.pixels[selected] == frame.pixels.reshape(-1, 4)[source_indices], axis=1)
        ))
    valid_count = max(1, int(np.count_nonzero(result.valid_mask)))
    records = {
        "render_mode": palette_mode,
        "projection": projection,
        "sweep_axis": axis,
        "vertical_axis": vertical_axis,
        "fov_degrees": fov,
        "bounds": result.bounds,
        "metrics": {
            **result.metrics,
            "exact_source_pixel_fraction": exact_pixels / valid_count,
            "unique_output_colors": int(np.unique(result.pixels[result.valid_mask], axis=0).shape[0]),
        },
        "valid_mask_path": mask_name,
        "provenance_path": provenance_name,
        "provenance_encoding": "frame_index * source_frame_pixel_count + row_major_source_pixel_index; -1 means uncovered",
        "source_frames": [
            {"frame_index": index, "sequence": frame.sequence, "media_id": frame.media_id,
             "palette_id": frame.palette_id, "palette_argb": list(frame.palette)}
            for index, frame in enumerate(frames)
        ],
        "frames": [
            {**diagnostics[index], "sequence": frame.sequence, "yaw": frame.yaw,
             "pitch": frame.pitch, "roll": frame.roll,
             "orientation_timestamp_ns": frame.orientation_timestamp_ns,
             "capture_timestamp_ns": frame.capture_timestamp_ns,
             "canvas_x": float(positions_x[index]), "canvas_y": float(positions_y[index])}
            for index, frame in enumerate(frames)
        ],
    }
    output_path.with_suffix(".json").write_text(json.dumps(records, indent=2), encoding="utf-8")
    write_trajectory(output_path, frames, positions_x, positions_y)


def write_bundle(output_dir: pathlib.Path, session: dict, frames: list[Frame]) -> None:
    frame_dir = output_dir / "source_frames"
    frame_dir.mkdir(parents=True, exist_ok=True)
    metadata = {
        "session_id": session["session_id"],
        "title": session["title"],
        "state": session["state"],
        "existing_output_uri": session.get("output_uri"),
        "frames": [],
    }
    for frame in frames:
        stem = f"frame_{frame.sequence:04d}"
        (frame_dir / f"{stem}.gbc").write_bytes(frame.raw)
        Image.fromarray(frame.pixels, "RGBA").save(frame_dir / f"{stem}.png")
        metadata["frames"].append({
            "sequence": frame.sequence,
            "media_id": frame.media_id,
            "image_name": frame.image_name,
            "yaw": frame.yaw,
            "pitch": frame.pitch,
            "roll": frame.roll,
            "orientation_timestamp_ns": frame.orientation_timestamp_ns,
            "capture_timestamp_ns": frame.capture_timestamp_ns,
            "palette_id": frame.palette_id,
            "palette_argb": list(frame.palette),
        })
    (output_dir / "metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")


def load_bundle(source_dir: pathlib.Path) -> tuple[dict, list[Frame]]:
    metadata = json.loads((source_dir / "metadata.json").read_text(encoding="utf-8"))
    frames = []
    for item in metadata["frames"]:
        stem = f"frame_{item['sequence']:04d}"
        raw_path = source_dir / "source_frames" / f"{stem}.gbc"
        palette = tuple(item.get("palette_argb", FALLBACK_PALETTE))
        frame = Frame(
            sequence=item["sequence"], media_id=item.get("media_id", ""),
            image_name=item.get("image_name", ""), yaw=item["yaw"],
            pitch=item["pitch"], roll=item["roll"],
            orientation_timestamp_ns=item.get("orientation_timestamp_ns", 0),
            capture_timestamp_ns=item.get("capture_timestamp_ns", 0),
            palette_id=item.get("palette_id", ""), palette=palette,
            raw=raw_path.read_bytes() if raw_path.exists() else b"",
        )
        png_path = source_dir / "source_frames" / f"{stem}.png"
        if png_path.exists():
            frame.pixels = np.asarray(Image.open(png_path).convert("RGBA"))
        elif frame.raw:
            decode_gbc_frame(frame)
        else:
            raise ValueError(f"Bundle frame {frame.sequence} has neither PNG pixels nor raw bytes")
        frames.append(frame)
    if not frames:
        raise ValueError(f"No source frames found in bundle: {source_dir}")
    session = {
        "session_id": metadata["session_id"],
        "title": metadata["title"],
        "state": metadata.get("state", ""),
        "output_uri": metadata.get("existing_output_uri"),
    }
    return session, frames


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", default="192.168.1.152:41499", help="ADB device serial or IP:port")
    parser.add_argument("--package", default=PACKAGE_DEFAULT, help="Debuggable app package")
    parser.add_argument("--session", default="latest", help="Panorama session UUID, or latest")
    parser.add_argument("--source-dir", type=pathlib.Path,
                        help="Reuse an extracted source bundle; skips all ADB access")
    parser.add_argument("--output-dir", type=pathlib.Path, default=pathlib.Path("build/panorama-lab"))
    parser.add_argument("--axes", nargs="+", default=["auto"], choices=("auto", "yaw", "pitch", "roll"))
    parser.add_argument("--vertical-axis", choices=("auto", "yaw", "pitch", "roll"), default="auto",
                        help="Select the vertical orientation axis instead of choosing by span")
    parser.add_argument("--fovs", nargs="+", type=float, default=[30.0, 45.0, 60.0])
    parser.add_argument("--alignment", choices=("image", "image-relaxed", "image-improved", "global", "sensor"), default="image",
                        help="Choose legacy, improved texture-aware, all-pairs global, or sensor-only alignment")
    parser.add_argument("--reverse-sweep", action="store_true",
                        help="Reverse the horizontal sweep direction without mirroring source frames")
    parser.add_argument("--blend", choices=("feather", "hard", "seam"), default="hard")
    parser.add_argument("--seam-cost", choices=("rgb", "luminance", "edge", "hybrid"), default="rgb")
    parser.add_argument("--seam-smoothness", type=float, default=0.0)
    parser.add_argument("--seam-min-confidence", type=float, default=0.2)
    parser.add_argument("--crop", choices=("none", "auto", "largest"), default="auto",
                        help="Legacy common-band crop, largest-valid crop in pixel modes, or none")
    parser.add_argument("--radius-x", type=int, default=10, help="Maximum visual horizontal correction from sensor prediction")
    parser.add_argument("--radius-y", type=int, default=8, help="Maximum visual vertical correction from sensor prediction")
    parser.add_argument("--min-correlation", type=float, default=0.45)
    parser.add_argument("--minimum-match-margin", type=float, default=0.008)
    parser.add_argument("--minimum-texture", type=float, default=4.0)
    parser.add_argument("--global-sensor-prior", type=float, default=0.08)
    parser.add_argument("--render-mode", choices=("current", "native", "unified"), default="current",
                        help="Keep the legacy renderer or use provenance-tracked pixel rendering")
    parser.add_argument("--projection", choices=("horizontal", "integer", "cylindrical"),
                        help="Pixel-render projection; defaults to integer outside current mode")
    parser.add_argument("--unified-palette", nargs=4, type=parse_palette_color,
                        help="Four AARRGGBB or RRGGBB colors for unified rendering")
    parser.add_argument("--color-distance", choices=("rgb", "luminance"), default="rgb")
    parser.add_argument("--uncovered-fill", choices=("transparent", "first-palette"), default="transparent",
                        help="Fill uncovered native/unified pixels transparently or with the first palette's brightest shade")
    parser.add_argument("--native-overlap", choices=("center", "seam"), default="center",
                        help="Select a source pixel by center weight or a confidence-checked seam")
    parser.add_argument("--benchmark", action="store_true",
                        help="Benchmark current, native, improved, global, seam and cylindrical variants on one extraction")
    parser.add_argument("--benchmark-fov", type=float, default=45.0)
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    if args.render_mode == "current" and args.projection not in (None, "horizontal"):
        raise SystemExit("--projection integer/cylindrical requires --render-mode native or unified")
    if args.render_mode == "current" and args.crop == "largest":
        raise SystemExit("--crop largest requires --render-mode native or unified")
    if args.render_mode != "unified" and args.unified_palette is not None:
        raise SystemExit("--unified-palette requires --render-mode unified")
    args.output_dir.mkdir(parents=True, exist_ok=True)
    if args.source_dir is not None:
        session, frames = load_bundle(args.source_dir)
    else:
        adb = os.path.join(os.environ.get("ANDROID_HOME", ""), "platform-tools", "adb.exe")
        if not os.path.isfile(adb):
            raise SystemExit("ADB not found; set ANDROID_HOME")
        with tempfile.TemporaryDirectory(prefix="gbcamera-panorama-db-") as temporary:
            database_path = pull_database(adb, args.device, args.package, pathlib.Path(temporary))
            connection = sqlite3.connect(str(database_path))
            try:
                session, frames = load_session(connection, args.session)
            finally:
                connection.close()
        for frame in frames:
            frame.pixels = decode_gbc_frame(frame)
        write_bundle(args.output_dir, session, frames)
    sweep_axis, vertical_axis, angles = choose_axes(frames, "auto")
    print(f"Session: {session['title']} ({session['session_id']})")
    vertical_description = (f"vertical axis: {vertical_axis}" if args.vertical_axis == "auto"
                            else f"vertical axis override: {args.vertical_axis}")
    print(f"Frames: {len(frames)}; sweep axis: {sweep_axis}; {vertical_description}")
    if args.benchmark:
        report_path = run_quality_benchmark(args, session, frames, sweep_axis, vertical_axis, angles)
        print(f"Benchmark complete: {report_path}")
        return
    for axis_name in args.axes:
        axis = sweep_axis if axis_name == "auto" else axis_name
        if args.vertical_axis == "auto":
            vertical_candidates = [name for name in angles if name != axis]
            vertical = max(vertical_candidates, key=lambda name: float(np.ptp(angles[name])))
        else:
            vertical = args.vertical_axis
            if vertical == axis:
                raise SystemExit(f"Sweep axis and vertical axis cannot both be {axis}")
        for fov in args.fovs:
            positions_x, positions_y, diagnostics = align_frames(
                frames, angles[axis], angles[vertical], fov, args.alignment,
                args.radius_x, args.radius_y, args.min_correlation, args.reverse_sweep,
                args.minimum_match_margin, args.minimum_texture, args.global_sensor_prior)
            direction = "_reverse" if args.reverse_sweep else ""
            vertical_suffix = f"_v{vertical}" if args.vertical_axis != "auto" else ""
            if args.render_mode == "current":
                preview, bounds = compose(frames, positions_x, positions_y, frames[0].palette,
                                         args.blend, fov, args.crop, args.seam_cost,
                                         args.seam_smoothness, args.seam_min_confidence)
                bounds["reverse_sweep"] = args.reverse_sweep
                output = args.output_dir / f"panorama_{axis_name}_fov{fov:g}_{args.alignment}_{args.blend}_crop-{args.crop}{direction}{vertical_suffix}.png"
                Image.fromarray(preview, "RGBA").save(output)
                write_diagnostic(output.with_name(output.stem + "_diagnostic.png"), preview, frames,
                                 positions_x, positions_y, diagnostics, bounds, axis, vertical, fov,
                                 args.alignment, args.blend)
                output_size = preview.shape[:2]
                uncovered_pixels = bounds["uncovered_pixels"]
                metrics = None
            else:
                projection = args.projection or "integer"
                pixel_crop = "none" if args.crop == "none" else "largest"
                result = compose_pixel_preserving(
                    frames, positions_x, positions_y, fov, projection, args.render_mode,
                    tuple(args.unified_palette) if args.unified_palette else None,
                    args.color_distance, pixel_crop, args.native_overlap,
                    args.seam_cost, args.seam_smoothness, args.seam_min_confidence)
                if args.uncovered_fill == "first-palette":
                    result.pixels[~result.valid_mask] = ordered_palette(frames[0].palette)[-1]
                result.bounds["reverse_sweep"] = args.reverse_sweep
                output = args.output_dir / (
                    f"panorama_{axis_name}_fov{fov:g}_{args.alignment}_{args.blend}_"
                    f"{args.render_mode}_{projection}_crop-{pixel_crop}{direction}{vertical_suffix}.png"
                )
                Image.fromarray(result.pixels, "RGBA").save(output)
                write_pixel_diagnostic(
                    output.with_name(output.stem + "_diagnostic.png"), result, frames,
                    positions_x, positions_y, diagnostics, axis, vertical, fov,
                    projection, args.render_mode)
                output_size = result.pixels.shape[:2]
                uncovered_pixels = result.metrics["uncovered_pixels"]
                metrics = result.metrics

            scores = [item["correlation"] for item in diagnostics if item["correlation"] is not None]
            print(f"Wrote {output} ({output_size[1]}x{output_size[0]}), "
                  f"axis={axis}/{vertical}, uncovered={uncovered_pixels}, "
                  + (f"registration confidence min/mean={min(scores):.3f}/{sum(scores)/len(scores):.3f}"
                     if scores else "sensor-only alignment")
                  + (f", pixel provenance={metrics['pixel_provenance_complete']}, "
                     f"projection drops={metrics['source_pixels_dropped_by_projection']}"
                     if metrics else ""))


if __name__ == "__main__":
    main()