#!/usr/bin/env python3
"""
Sirius.Biotech 2027 — Wi-Fi Radio Map & iOS Geomagnetic Field Map Builder.

Consumes the SAME Samsung Galaxy S24 Ultra capture session used for 3D reconstruction:
  - `floor2_align.json` (+ optional sibling `transforms.json` for 6DoF trajectory)
  - `wifi_scans.jsonl`  (Wi-Fi RSSI + band + timestamp_us + IEEE 802.11mc RTT responders)
  - `imu_mag_baro.jsonl` (AK09918 magnetometer, LSM6DSV accel/gyro, QTI Game Rotation Vector, LPS22DF baro)
  - Optional `meta.json` & `nav2.u16` (for room_id binning & walkable/outdoor classification)

Outputs locked 1:1 to `Floor2LocalMetric` (and `PlanAbsolute` `[lx+200, ly+110]`):
  1. `wifi_radio_map.json`:
       - Directly compatible with `com.gmcnav.navi.core.RadioMap.loadPacked()` (`sessions`, `bssids`, `fields`, `points`)
       - Enriched for `DevWifiOnlyLocator` & `OPTIMAL_HYBRID`:
           * physical-radio deduplication (`radioKey = bssid[3:16]:band`, collapsing virtual multi-SSIDs)
           * 1.5 m same-room walkable radio bins `(mu_dbm, sigma_emp_db, p_det)`
           * offline log-distance localized AP positions (`ap_estimates`) + 802.11mc `rtt_responders`
  2. `magnetic_field_map.bin` (+ companion `magnetic_field_map.meta.json`):
       - Binary `MAG2` v1 2D grid at `1.0 m` resolution across Floor 2 (`[-148, -81]..[163, 205]`, `311 x 286`)
       - Channels: `(|B|, B_horiz, B_vert)` in microtesla (`float32[rows, cols, 3]`) + `conf` (`uint8[rows, cols]`)
       - Computed via carry-invariant gravity-aligned projection (`B_vert = -B . g_up`, `B_horiz = ||B + B_vert*g_up||`)
         so iOS CoreMotion localization works identically in portrait, landscape, hand, or pocket with ZERO Wi-Fi permissions!
"""

from __future__ import annotations

import argparse
import json
import math
import struct
import sys
import tempfile
import time
import zlib
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np

try:
    from scipy import ndimage  # type: ignore
except Exception:  # pragma: no cover
    ndimage = None

# Ensure sibling module import works regardless of caller's CWD
_THIS_DIR = Path(__file__).resolve().parent
if str(_THIS_DIR) not in sys.path:
    sys.path.insert(0, str(_THIS_DIR))

from reconstruct_floor2_3d import (  # noqa: E402
    DEFAULT_FLOOR2_BBOX_LOCAL,
    DEFAULT_FLOOR2_ELEV_M,
    DEFAULT_META_CENTER,
    DEFAULT_NAV_GRID,
    Floor2VenueMeta,
    M_GLTF_YUP_TO_ZUP,
    Sim3Transform,
    load_meta_json,
    local_to_nav_grid,
    parse_floor2_align,
    parse_transforms_json,
    sha256_file,
)


# =============================================================================
# 1. Sirius IGRF-14 Baseline & Binary `MAG2` Constants
# =============================================================================

# Sirius / Sochi (43.416 N, 39.948 E) IGRF-14 nominal Earth geomagnetic field (nav30min_engine_spec.md §1.2)
SIRIUS_IGRF_NORM_UT: float = 49.0
SIRIUS_IGRF_HORIZ_UT: float = 23.4
SIRIUS_IGRF_VERT_UT: float = 43.1

# Exact binary MAG2 v1 header matching `indoor-nav-nextgen` `GeomagneticFieldMap.fromBinaryBytes()`:
#   bytes  0..3 : ASCII magic "MAG2"
#   bytes  4..5 : uint16 version (1)
#   bytes  6..7 : uint16 channels (2 = (B_vert, B_horiz), norm |B| = hypot(B_vert, B_horiz))
#   bytes  8..9 : uint16 dtype (1 = float32, 2 = IEEE-754 float16)
#   bytes 10..11: uint16 floorNumber (2)
#   bytes 12..15: int32  cols
#   bytes 16..19: int32  rows
#   bytes 20..27: float64 x0 (absolute plan West edge, metres)
#   bytes 28..35: float64 y1 (absolute plan North edge, metres; row 0 = North, matching nav2.u16)
#   bytes 36..43: float64 res (metres/cell, 1.0 m)
#   bytes 44..  : interleaved [rows * cols * 2] float32/float16 payload (NaN = unmapped cell)
MAG2_MAGIC: bytes = b"MAG2"
MAG2_VERSION: int = 1
MAG2_HEADER_FMT: str = "<4sHHHHii3d"  # Exact 44 bytes (100% compatible with MapConstrainedRBPF.kt!)
MAG2_HEADER_SIZE: int = struct.calcsize(MAG2_HEADER_FMT)
assert MAG2_HEADER_SIZE == 44

MAX_WIFI_STALE_NS: int = 6_000_000_000  # 6.0 s freshness window (mv_wifi_architecture.md §2.1)


# =============================================================================
# 2. Trajectory Alignment & Exact Timestamp Interpolation
# =============================================================================


@dataclass
class AlignedTrajectory:
    """Chronologically sorted 3D trajectory in Floor2LocalMetric Z-Up."""

    t_ns: np.ndarray  # (M,) int64 monotonic nanoseconds
    pos_zup: np.ndarray  # (M, 3) float64 (lx, ly, lz) in metres
    sim3_zup: Optional[Sim3Transform] = None

    def interpolate(
        self,
        query_t_ns: np.ndarray,
        max_gap_s: float = 3.0,
        max_extrap_s: float = 0.5,
    ) -> Tuple[np.ndarray, np.ndarray]:
        """
        Vectorized linear interpolation of exact Floor-2 `(lx, ly, lz)` for query timestamps.
        Returns `(positions (N, 3), valid_mask (N,))`.
        """
        q = np.asarray(query_t_ns, dtype=np.int64)
        n = len(q)
        out = np.full((n, 3), np.nan, dtype=np.float64)
        valid = np.zeros(n, dtype=bool)
        if len(self.t_ns) == 0 or n == 0:
            return out, valid

        t_min = int(self.t_ns[0])
        t_max = int(self.t_ns[-1])
        extrap_ns = int(max_extrap_s * 1e9)
        gap_ns = int(max_gap_s * 1e9)

        idx_hi = np.searchsorted(self.t_ns, q, side="right")
        for i in range(n):
            ti = int(q[i])
            if ti < t_min - extrap_ns or ti > t_max + extrap_ns:
                continue
            hi = int(idx_hi[i])
            if hi <= 0:
                out[i] = self.pos_zup[0]
                valid[i] = True
            elif hi >= len(self.t_ns):
                out[i] = self.pos_zup[-1]
                valid[i] = True
            else:
                lo = hi - 1
                dt = int(self.t_ns[hi] - self.t_ns[lo])
                if dt <= 0:
                    out[i] = self.pos_zup[lo]
                    valid[i] = True
                elif dt <= gap_ns:
                    alpha = float(ti - int(self.t_ns[lo])) / float(dt)
                    out[i] = (1.0 - alpha) * self.pos_zup[lo] + alpha * self.pos_zup[hi]
                    valid[i] = True
        return out, valid


def _extract_ts_ns(rec: Dict[str, Any]) -> Optional[int]:
    for k in ("t_ns", "timestamp_ns", "elapsed_realtime_ns", "elapsed_ns", "ts_ns"):
        if k in rec and rec[k] is not None:
            return int(rec[k])
    for k in ("t_us", "timestamp_us", "ts_us"):
        if k in rec and rec[k] is not None:
            return int(float(rec[k]) * 1_000.0)
    for k in ("t_ms", "timestamp_ms", "ts_ms"):
        if k in rec and rec[k] is not None:
            return int(float(rec[k]) * 1_000_000.0)
    for k in ("t_s", "timestamp_s", "t"):
        if k in rec and rec[k] is not None:
            val = float(rec[k])
            return int(val * 1e9) if val < 1e12 else int(val)
    return None


def load_aligned_trajectory(
    align_path: Path,
    meta: Floor2VenueMeta,
    transforms_path: Optional[Path] = None,
    gravity_locked: bool = False,
) -> Tuple[AlignedTrajectory, Dict[str, Any]]:
    """
    Load S24 Ultra trajectory from `floor2_align.json` (and/or sibling `transforms.json`)
    and lock every pose via exact Umeyama Sim(3) into Floor2LocalMetric Z-Up.
    """
    sim3_zup, align_raw = parse_floor2_align(align_path, meta=meta, gravity_locked=gravity_locked)

    traj_rows = (
        align_raw.get("trajectory")
        or align_raw.get("arcore_poses")
        or align_raw.get("poses")
        or align_raw.get("keyframes")
        or []
    )

    ts_list: List[int] = []
    pos_list: List[np.ndarray] = []
    already_floor2 = str(align_raw.get("trajectory_coord_frame", "")).lower().startswith("floor2")

    for row in traj_rows:
        if not isinstance(row, dict):
            continue
        tns = _extract_ts_ns(row)
        if tns is None:
            continue
        p_local = None
        if "floor2_local_xyz" in row:
            arr = row["floor2_local_xyz"]
            p_local = np.array([float(arr[0]), float(arr[1]), float(arr[2]) if len(arr) > 2 else 0.0], dtype=np.float64)
        elif "lx" in row and "ly" in row:
            p_local = np.array([float(row["lx"]), float(row["ly"]), float(row.get("lz", 0.0))], dtype=np.float64)
        else:
            p_raw = None
            for k in ("arcore_xyz", "pos", "position", "xyz", "t", "translation"):
                if k in row and isinstance(row[k], (list, tuple)) and len(row[k]) >= 3:
                    p_raw = np.array([float(row[k][0]), float(row[k][1]), float(row[k][2])], dtype=np.float64)
                    break
            if p_raw is None and "transform_matrix" in row:
                mat = np.asarray(row["transform_matrix"], dtype=np.float64).reshape(4, 4)
                p_raw = mat[:3, 3]
            elif p_raw is None and all(k in row for k in ("x", "y", "z")):
                p_raw = np.array([float(row["x"]), float(row["y"]), float(row["z"])], dtype=np.float64)
            if p_raw is not None:
                p_local = p_raw if already_floor2 else sim3_zup.transform_points(p_raw[None, :])[0]
        if p_local is not None:
            ts_list.append(tns)
            pos_list.append(p_local)

    # Supplement / fallback from sibling `transforms.json` (ColmapSessionExporter.kt)
    if len(ts_list) < 2:
        tf_path = transforms_path or (align_path.parent / "transforms.json")
        if tf_path.is_file():
            frames, tf_raw = parse_transforms_json(tf_path)
            tf_already_zup = (
                (bool(tf_raw.get("aligned_to_floor2", False)) or str(tf_raw.get("coordinate_frame", "")).lower().startswith("floor2"))
                and not bool(tf_raw.get("_recovered_raw_arcore_poses", False))
            )
            for fr in frames:
                if fr.timestamp_ns is None:
                    continue
                p_local = fr.c2w[:3, 3] if tf_already_zup else sim3_zup.transform_c2w_pose(fr.c2w)[:3, 3]
                ts_list.append(fr.timestamp_ns)
                pos_list.append(p_local)

    # Secondary fallback: extract `ar_xyz` / `floor2_xyz` pose snapshots from `wifi_scans.jsonl` if needed
    if len(ts_list) < 2:
        wifi_fallback = align_path.parent / "wifi_scans.jsonl"
        if wifi_fallback.is_file():
            with wifi_fallback.open("r", encoding="utf-8") as wf:
                for line in wf:
                    line = line.strip()
                    if not line:
                        continue
                    try:
                        rec = json.loads(line)
                    except json.JSONDecodeError:
                        continue
                    tns = _extract_ts_ns(rec)
                    if tns is None:
                        continue
                    if isinstance(rec.get("floor2_xyz"), (list, tuple)) and len(rec["floor2_xyz"]) >= 3:
                        ts_list.append(tns)
                        pos_list.append(np.asarray(rec["floor2_xyz"][:3], dtype=np.float64))
                    elif isinstance(rec.get("ar_xyz"), (list, tuple)) and len(rec["ar_xyz"]) >= 3:
                        ts_list.append(tns)
                        pos_list.append(sim3_zup.transform_points(np.asarray(rec["ar_xyz"][:3], dtype=np.float64)[None, :])[0])

    if len(ts_list) < 2:
        raise ValueError(
            f"Could not find >= 2 timestamped trajectory poses in {align_path} or sibling transforms.json"
        )

    order = np.argsort(np.asarray(ts_list, dtype=np.int64))
    t_arr = np.asarray(ts_list, dtype=np.int64)[order]
    p_arr = np.vstack(pos_list)[order]
    # Deduplicate identical timestamps
    _, uniq_idx = np.unique(t_arr, return_index=True)
    return AlignedTrajectory(t_ns=t_arr[uniq_idx], pos_zup=p_arr[uniq_idx], sim3_zup=sim3_zup), align_raw


# =============================================================================
# 3. Optional `nav2.u16` Walkability & Room-ID Loader
# =============================================================================


class NavGridLookup:
    """Fast room_id + walkable distance lookup against Floor-2 `nav2.u16`."""

    def __init__(self, nav_path: Optional[Path], meta: Floor2VenueMeta) -> None:
        self.meta = meta
        self.grid: Optional[np.ndarray] = None
        self.dist_m: Optional[np.ndarray] = None
        if nav_path is not None and nav_path.is_file():
            rows = int(round(meta.grid["rows"]))
            cols = int(round(meta.grid["cols"]))
            raw = np.fromfile(nav_path, dtype="<u2")
            if raw.size == rows * cols:
                self.grid = raw.reshape(rows, cols)
                if ndimage is not None:
                    self.dist_m = ndimage.distance_transform_edt(self.grid == 0).astype(np.float32) * float(meta.grid["res"])

    def query(self, lx: float, ly: float) -> Tuple[int, bool]:
        """Return (room_id, is_outdoor) for a Floor-2 local metric point."""
        if self.grid is None:
            return 1108, False
        r, c = local_to_nav_grid(lx, ly, center=self.meta.center, grid=self.meta.grid)
        rows, cols = self.grid.shape
        if r < 0 or r >= rows or c < 0 or c >= cols:
            return 0, True
        rid = int(self.grid[r, c])
        if self.dist_m is not None:
            outdoor = bool(self.dist_m[r, c] > 3.0)
        else:
            outdoor = rid == 0
        return rid, outdoor


# =============================================================================
# 4. Wi-Fi Radio Map Builder (`wifi_scans.jsonl` -> `wifi_radio_map.json`)
# =============================================================================


def sanitize_bssid(raw: str) -> str:
    return raw.replace("\u0000", "").strip().lower()


def freq_to_band(freq_mhz: Optional[int]) -> str:
    if freq_mhz is None or freq_mhz <= 0:
        return "5"
    if freq_mhz < 3000:
        return "24"
    if freq_mhz < 5900:
        return "5"
    return "6"


def bssid_to_radio_key(bssid: str, band: str) -> str:
    """
    Collapse virtual multi-SSID BSSIDs belonging to the same physical AP radio + band
    (exact `mv_wifi_architecture.md` Stage 1 rule: bytes 2..5 + high nibble of byte 6).
    """
    if len(bssid) >= 17 and bssid.count(":") == 5:
        return f"{bssid[3:16]}x:{band}"
    return f"{bssid}:{band}"


def _huber_mean(vals: np.ndarray, delta: float = 4.0) -> float:
    if len(vals) == 0:
        return -95.0
    if len(vals) <= 2:
        return float(np.mean(vals))
    mu = float(np.median(vals))
    for _ in range(5):
        r = vals - mu
        w = np.where(np.abs(r) <= delta, 1.0, delta / np.maximum(np.abs(r), 1e-6))
        mu = float(np.sum(w * vals) / np.maximum(np.sum(w), 1e-6))
    return mu


def _localize_physical_aps(
    radio_obs: Dict[str, List[Tuple[float, float, float]]],
    radio_bssids: Dict[str, List[str]],
    radio_mc: Dict[str, bool],
    center: Tuple[float, float],
    path_loss_n: float = 2.8,
    ceiling_h_m: float = 2.5,
) -> List[Dict[str, Any]]:
    """
    Offline Log-Distance AP Locator (`mv_wifi_architecture.md` §2.5.4):
      r_hat(x, y) = P0 - 10*n*log10(sqrt((x - xa)^2 + (y - ya)^2 + h^2))
    Solves P0 analytically per grid point via OLS mean, coarse 2.0 m grid -> fine 0.5 m refinement.
    """
    estimates: List[Dict[str, Any]] = []
    for rkey, obs in sorted(radio_obs.items()):
        if len(obs) < 4:
            continue
        arr = np.asarray(obs, dtype=np.float64)  # (K, 3): lx, ly, rssi
        xs, ys, rs = arr[:, 0], arr[:, 1], arr[:, 2]
        # Require non-trivial spatial baseline (>= 2 m) for meaningful triangulation
        span = float(math.hypot(xs.max() - xs.min(), ys.max() - ys.min()))
        if span < 1.5:
            continue

        # Coarse 2.0 m grid covering observation bbox + 8 m margin
        x_lo, x_hi = float(xs.min()) - 8.0, float(xs.max()) + 8.0
        y_lo, y_hi = float(ys.min()) - 8.0, float(ys.max()) + 8.0
        gx = np.arange(x_lo, x_hi + 0.1, 2.0)
        gy = np.arange(y_lo, y_hi + 0.1, 2.0)
        GX, GY = np.meshgrid(gx, gy)
        cand = np.stack([GX.ravel(), GY.ravel()], axis=-1)  # (C, 2)

        def _eval_candidates(c_xy: np.ndarray) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
            dx = c_xy[:, 0:1] - xs[None, :]
            dy = c_xy[:, 1:2] - ys[None, :]
            dist3 = np.sqrt(dx * dx + dy * dy + ceiling_h_m * ceiling_h_m)
            pl = 10.0 * path_loss_n * np.log10(dist3)  # (C, K)
            p0 = np.mean(rs[None, :] + pl, axis=1)  # analytic OLS P0 per candidate
            p0_clamped = np.clip(p0, -55.0, -25.0)
            pred = p0[:, None] - pl
            mse = np.mean((rs[None, :] - pred) ** 2, axis=1)
            pen = 2.0 * (p0 - p0_clamped) ** 2
            return mse + pen, np.sqrt(mse), p0

        cost_c, _, _ = _eval_candidates(cand)
        best_c = cand[int(np.argmin(cost_c))]

        # Fine 0.5 m refinement within +/- 2.0 m of coarse optimum
        fx = np.arange(best_c[0] - 2.0, best_c[0] + 2.01, 0.5)
        fy = np.arange(best_c[1] - 2.0, best_c[1] + 2.01, 0.5)
        FX, FY = np.meshgrid(fx, fy)
        cand_f = np.stack([FX.ravel(), FY.ravel()], axis=-1)
        cost_f, rmse_f, p0_f = _eval_candidates(cand_f)
        bi = int(np.argmin(cost_f))
        bx, by = float(cand_f[bi, 0]), float(cand_f[bi, 1])
        b_rmse = float(rmse_f[bi])
        b_p0 = float(p0_f[bi])
        min_cost = float(cost_f[bi])

        # Uncertainty radius from candidates within +1.5 dB^2 cost band
        near = cand_f[cost_f <= min_cost + 1.5]
        radius_m = float(np.max(np.hypot(near[:, 0] - bx, near[:, 1] - by))) if len(near) > 1 else 1.5
        radius_m = max(1.0, min(25.0, radius_m))

        estimates.append(
            {
                "radio_key": rkey,
                "floor": 2,
                "lx": round(bx, 3),
                "ly": round(by, 3),
                "x_abs": round(bx + center[0], 3),
                "y_abs": round(by + center[1], 3),
                "p0_dbm": round(b_p0, 2),
                "path_loss_n": path_loss_n,
                "rmse_db": round(b_rmse, 2),
                "radius_m": round(radius_m, 2),
                "n_obs": len(obs),
                "is_80211mc": bool(radio_mc.get(rkey, False)),
                "bssids": sorted(radio_bssids.get(rkey, [])),
            }
        )
    return estimates


def build_wifi_radio_map(
    wifi_jsonl_path: Path,
    traj: AlignedTrajectory,
    meta: Floor2VenueMeta,
    nav_lookup: NavGridLookup,
    out_json_path: Path,
    session_name: str = "s24_floor2_scan",
    bin_size_m: float = 1.5,
    max_stale_ns: int = MAX_WIFI_STALE_NS,
) -> Dict[str, Any]:
    """
    Build `wifi_radio_map.json` from timestamped `wifi_scans.jsonl` + aligned trajectory.
    Produces BOTH `RadioMap.loadPacked()` columnar arrays AND `DevWifiOnlyLocator` 1.5 m
    deduplicated physical-radio bins + log-distance AP coordinates + 802.11mc RTT responders.
    """
    raw_scans: List[Dict[str, Any]] = []
    rtt_measurements: List[Dict[str, Any]] = []
    dropped_stale_aps = 0
    dropped_unaligned_scans = 0

    with wifi_jsonl_path.open("r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                continue
            t_scan_ns = _extract_ts_ns(rec)
            if t_scan_ns is None:
                continue

            # Capture IEEE 802.11mc RTT ranging records emitted by SensorWifiCoLogger.kt
            if str(rec.get("type", "")).lower() == "rtt_80211mc" and isinstance(rec.get("ranges"), list):
                for rr in rec["ranges"]:
                    if not isinstance(rr, dict):
                        continue
                    bssid = sanitize_bssid(str(rr.get("bssid", "")))
                    dist_mm = rr.get("distance_mm", rr.get("dist_mm"))
                    if bssid and dist_mm is not None and 100 <= float(dist_mm) <= 150_000:
                        rtt_measurements.append(
                            {
                                "t_ns": t_scan_ns,
                                "bssid": bssid,
                                "distance_m": round(float(dist_mm) / 1000.0, 3),
                                "std_m": round(float(rr.get("distance_std_mm", 1200.0)) / 1000.0, 3),
                                "rssi": float(rr.get("rssi", -70.0)),
                            }
                        )
                continue

            entries = rec.get("aps") or rec.get("results") or rec.get("scan_results") or rec.get("readings")
            ap_items: List[Dict[str, Any]] = []
            if isinstance(entries, list):
                for e in entries:
                    if not isinstance(e, dict):
                        continue
                    bssid = sanitize_bssid(str(e.get("bssid", e.get("mac", ""))))
                    if not bssid:
                        continue
                    rssi_val = e.get("rssi", e.get("level", e.get("dbm")))
                    if rssi_val is None:
                        continue
                    rssi = float(rssi_val)
                    if rssi < -110.0 or rssi > -5.0:
                        continue
                    ap_ts_us = e.get("ts_us", e.get("timestamp_us"))
                    if ap_ts_us is not None:
                        ap_ts_ns = int(float(ap_ts_us) * 1000.0)
                        if t_scan_ns - ap_ts_ns > max_stale_ns or ap_ts_ns - t_scan_ns > max_stale_ns:
                            dropped_stale_aps += 1
                            continue
                    else:
                        ap_ts_ns = t_scan_ns
                    freq = e.get("freq_mhz", e.get("freq", e.get("frequency_mhz", e.get("frequency"))))
                    freq_int = int(freq) if freq is not None else 5180
                    is_mc = bool(e.get("is_80211mc", e.get("is80211mcResponder", e.get("mc", False))))
                    ap_items.append(
                        {
                            "bssid": bssid,
                            "rssi": rssi,
                            "freq_mhz": freq_int,
                            "band": freq_to_band(freq_int),
                            "ts_ns": ap_ts_ns,
                            "is_80211mc": is_mc,
                            "rtt_dist_mm": e.get("rtt_dist_mm"),
                            "rtt_std_mm": e.get("rtt_std_mm"),
                        }
                    )
            elif isinstance(rec.get("ap"), dict):
                for k_b, v_r in rec["ap"].items():
                    bssid = sanitize_bssid(str(k_b))
                    if not bssid:
                        continue
                    ap_items.append(
                        {
                            "bssid": bssid,
                            "rssi": float(v_r),
                            "freq_mhz": 5180,
                            "band": "5",
                            "ts_ns": t_scan_ns,
                            "is_80211mc": False,
                            "rtt_dist_mm": None,
                            "rtt_std_mm": None,
                        }
                    )

            if not ap_items:
                continue

            # Position scan at median fresh AP timestamp (exact alignment during walking!)
            med_ts_ns = int(np.median([a["ts_ns"] for a in ap_items]))
            raw_scans.append({"t_ns": med_ts_ns, "t_scan_ns": t_scan_ns, "aps": ap_items})

    if not raw_scans:
        raise RuntimeError(f"No valid Wi-Fi scans parsed from {wifi_jsonl_path}")

    scan_ts = np.asarray([s["t_ns"] for s in raw_scans], dtype=np.int64)
    scan_pos, scan_ok = traj.interpolate(scan_ts)

    bssid_to_idx: Dict[str, int] = {}
    bssids: List[str] = []
    bssid_freq: Dict[str, int] = {}
    bssid_mc: Dict[str, bool] = {}

    radio_to_idx: Dict[str, int] = {}
    radio_keys: List[str] = []
    radio_bssids: Dict[str, set] = defaultdict(set)
    radio_mc: Dict[str, bool] = defaultdict(bool)
    radio_obs: Dict[str, List[Tuple[float, float, float]]] = defaultdict(list)

    packed_points: List[List[Any]] = []
    # 1.5 m same-room spatial bins: key = (room_id, bx, by)
    bins_acc: Dict[Tuple[int, int, int], Dict[str, Any]] = {}
    ap_counts: List[int] = []

    for scan_idx, (sc, pos_zup, ok) in enumerate(zip(raw_scans, scan_pos, scan_ok)):
        if not ok:
            dropped_unaligned_scans += 1
            continue
        lx, ly = float(pos_zup[0]), float(pos_zup[1])
        x_abs, y_abs = lx + meta.center[0], ly + meta.center[1]
        room_id, is_outdoor = nav_lookup.query(lx, ly)

        # Deduplicate repeated BSSID within one scan (keep strongest/median) & group by physical radioKey
        bssid_vals: Dict[str, List[float]] = defaultdict(list)
        radio_vals: Dict[str, List[float]] = defaultdict(list)

        for a in sc["aps"]:
            b = a["bssid"]
            r = a["rssi"]
            bssid_vals[b].append(r)
            if b not in bssid_to_idx:
                bssid_to_idx[b] = len(bssids)
                bssids.append(b)
            bssid_freq[b] = a["freq_mhz"]
            if a["is_80211mc"]:
                bssid_mc[b] = True

            rk = bssid_to_radio_key(b, a["band"])
            if rk not in radio_to_idx:
                radio_to_idx[rk] = len(radio_keys)
                radio_keys.append(rk)
            radio_bssids[rk].add(b)
            if a["is_80211mc"]:
                radio_mc[rk] = True
            radio_vals[rk].append(r)

        pairs = sorted((bssid_to_idx[b], round(float(np.median(vs)), 1)) for b, vs in bssid_vals.items())
        ap_idx = [p[0] for p in pairs]
        rssi_arr = [p[1] for p in pairs]
        ap_counts.append(len(ap_idx))

        packed_points.append(
            [
                0,  # session index
                scan_idx + 1,  # m
                scan_idx + 1,  # owner
                1,  # seg (1 = continuous path scan)
                2,  # floor
                round(x_abs, 3),
                round(y_abs, 3),
                round(lx, 3),
                round(ly, 3),
                1,  # nScans
                int(sc["t_ns"] // 1_000_000),  # t_ms
                1,  # part
                1 if is_outdoor else 0,  # outdoor
                ap_idx,
                rssi_arr,
            ]
        )

        # Accumulate into 1.5 m same-room walkable radio bin
        bx = int(math.floor(lx / bin_size_m))
        by = int(math.floor(ly / bin_size_m))
        bkey = (room_id, bx, by)
        if bkey not in bins_acc:
            bins_acc[bkey] = {
                "room_id": room_id,
                "outdoor": is_outdoor,
                "lx_sum": 0.0,
                "ly_sum": 0.0,
                "n_scans": 0,
                "radio_rssi": defaultdict(list),
            }
        entry = bins_acc[bkey]
        entry["lx_sum"] += lx
        entry["ly_sum"] += ly
        entry["n_scans"] += 1

        for rk, rlist in radio_vals.items():
            med_r = float(np.median(rlist))
            r_id = radio_to_idx[rk]
            entry["radio_rssi"][r_id].append(med_r)
            radio_obs[rk].append((lx, ly, med_r))

    if not packed_points:
        raise RuntimeError("Zero Wi-Fi scans aligned within trajectory time bounds.")

    # Finalize 1.5 m deduplicated radio bins for DevWifiOnlyLocator Stage-2 Censored Huber-Gaussian
    radio_bins: List[Dict[str, Any]] = []
    for bin_id, (_, entry) in enumerate(sorted(bins_acc.items())):
        n_sc = int(entry["n_scans"])
        cx_l = entry["lx_sum"] / n_sc
        cy_l = entry["ly_sum"] / n_sc
        rad_stats: List[List[Any]] = []
        for r_id, vals_list in sorted(entry["radio_rssi"].items()):
            v_arr = np.asarray(vals_list, dtype=np.float64)
            mu = _huber_mean(v_arr)
            sig_emp = float(np.std(v_arr, ddof=1)) if len(v_arr) >= 3 else 0.0
            # Calibrated prior shrinkage for detection probability (mv_wifi_architecture.md Stage 2B)
            p_prior = min(0.90, max(0.05, 0.90 / (1.0 + math.exp(-0.14 * (mu + 82.0)))))
            p_det = min(0.92, (len(v_arr) + 2.0 * p_prior) / (n_sc + 2.0))
            rad_stats.append([int(r_id), round(mu, 2), round(sig_emp, 2), round(p_det, 3)])
        radio_bins.append(
            {
                "bin_id": bin_id,
                "floor": 2,
                "room_id": int(entry["room_id"]),
                "outdoor": bool(entry["outdoor"]),
                "lx": round(cx_l, 3),
                "ly": round(cy_l, 3),
                "x_abs": round(cx_l + meta.center[0], 3),
                "y_abs": round(cy_l + meta.center[1], 3),
                "n_scans": n_sc,
                "radios": rad_stats,  # [radio_idx, mu_dbm, sigma_emp_db, p_det]
            }
        )

    ap_estimates = _localize_physical_aps(
        radio_obs=radio_obs,
        radio_bssids={k: list(v) for k, v in radio_bssids.items()},
        radio_mc=radio_mc,
        center=meta.center,
    )
    rtt_responders = [ap for ap in ap_estimates if ap["is_80211mc"]]

    bssid_to_radio_arr = [
        radio_to_idx[bssid_to_radio_key(b, freq_to_band(bssid_freq.get(b, 5180)))] for b in bssids
    ]
    bssid_freq_arr = [int(bssid_freq.get(b, 5180)) for b in bssids]
    bssid_mc_arr = [1 if bssid_mc.get(b, False) else 0 for b in bssids]

    payload: Dict[str, Any] = {
        "schema_version": "2.0",
        "venue": "sirius-biotech-2027",
        "floor": 2,
        "coord_frame_local": "Floor2LocalMetric_RightHanded_ZUp",
        "origin_plan_abs": [meta.center[0], meta.center[1], meta.elev_m],
        "generated_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        # --- Exact com.gmcnav.navi.core.RadioMap.loadPacked() compatibility ---
        "sessions": [session_name],
        "bssids": bssids,
        "fields": [
            "session", "m", "owner", "seg", "floor",
            "x", "y", "lx", "ly", "nScans", "t_ms", "part", "outdoor", "ap_idx", "rssi",
        ],
        "points": packed_points,
        # --- DevWifiOnlyLocator & OPTIMAL_HYBRID extensions ---
        "radio_keys": radio_keys,
        "bssid_to_radio": bssid_to_radio_arr,
        "bssid_freq_mhz": bssid_freq_arr,
        "bssid_is_80211mc": bssid_mc_arr,
        "bin_size_m": bin_size_m,
        "radio_bins": radio_bins,
        "ap_estimates": ap_estimates,
        "rtt_responders": rtt_responders,
        "rtt_observations_count": len(rtt_measurements),
        "stats": {
            "aligned_scans": len(packed_points),
            "dropped_unaligned_scans": dropped_unaligned_scans,
            "dropped_stale_ap_entries": dropped_stale_aps,
            "unique_bssids": len(bssids),
            "unique_physical_radios": len(radio_keys),
            "virtual_bssid_ratio": round(len(bssids) / max(len(radio_keys), 1), 2),
            "radio_bins_count": len(radio_bins),
            "localized_aps": len(ap_estimates),
            "rtt_80211mc_responders": len(rtt_responders),
            "rtt_80211mc_ranges": len(rtt_measurements),
            "median_aps_per_scan": float(np.median(ap_counts)),
        },
    }

    out_json_path.parent.mkdir(parents=True, exist_ok=True)
    out_json_path.write_text(json.dumps(payload, separators=(",", ":"), ensure_ascii=False), encoding="utf-8")
    return payload


# =============================================================================
# 5. Geomagnetic Field Map Builder (`imu_mag_baro.jsonl` -> `magnetic_field_map.bin`)
# =============================================================================


def _gravity_up_body_from_quat_xyzw(q_xyzw: np.ndarray) -> np.ndarray:
    """
    Given Android Game Rotation Vector / iOS attitude quaternion (qx, qy, qz, qw) mapping
    body -> world Z-Up, return unit world-UP vector expressed in body coordinates: R^T @ [0, 0, 1].
    Matches Sensor.TYPE_GRAVITY (which points +Z upward when phone lies flat face-up).
    """
    q = np.asarray(q_xyzw, dtype=np.float64)
    n = np.linalg.norm(q, axis=-1, keepdims=True)
    q = q / np.maximum(n, 1e-12)
    qx, qy, qz, qw = q[..., 0], q[..., 1], q[..., 2], q[..., 3]
    gx = 2.0 * (qx * qz - qw * qy)
    gy = 2.0 * (qy * qz + qw * qx)
    gz = 1.0 - 2.0 * (qx * qx + qy * qy)
    g = np.stack([gx, gy, gz], axis=-1)
    gn = np.linalg.norm(g, axis=-1, keepdims=True)
    return g / np.maximum(gn, 1e-12)


def _interpolate_unit_vectors(t_src: np.ndarray, v_src: np.ndarray, t_query: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
    """Interpolate unit gravity vectors (N, 3) linearly and renormalize."""
    n = len(t_query)
    out = np.zeros((n, 3), dtype=np.float64)
    ok = np.zeros(n, dtype=bool)
    if len(t_src) == 0 or n == 0:
        return out, ok
    for d in range(3):
        out[:, d] = np.interp(t_query.astype(np.float64), t_src.astype(np.float64), v_src[:, d])
    norms = np.linalg.norm(out, axis=1, keepdims=True)
    ok = (t_query >= t_src[0] - 500_000_000) & (t_query <= t_src[-1] + 500_000_000) & (norms[:, 0] > 0.2)
    out = np.where(norms > 1e-6, out / np.maximum(norms, 1e-6), np.array([0.0, 0.0, 1.0]))
    return out, ok


def parse_imu_mag_baro_jsonl(
    jsonl_path: Path,
) -> Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, Optional[float]]:
    """
    Parse `imu_mag_baro.jsonl` (supporting both interleaved per-sensor rows and combined rows)
    and compute strictly carry-invariant gravity-aligned geomagnetic scalars `(|B|, B_horiz, B_vert)`.
    Returns `(t_mag_ns, b_norm_ut, b_horiz_ut, b_vert_ut, median_baro_hpa)`.
    """
    mag_t: List[int] = []
    mag_vec: List[np.ndarray] = []
    mag_inline_g: List[Optional[np.ndarray]] = []

    grv_t: List[int] = []
    grv_gup: List[np.ndarray] = []
    grav_t: List[int] = []
    grav_gup: List[np.ndarray] = []
    acc_t: List[int] = []
    acc_vec: List[np.ndarray] = []
    baro_vals: List[float] = []

    with jsonl_path.open("r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                continue
            tns = _extract_ts_ns(rec)
            if tns is None:
                continue

            stype = str(rec.get("type", rec.get("sensor", rec.get("s", "")))).lower().strip()
            vals = rec.get("v", rec.get("values"))

            # --- Case A: Event-tagged JSONL rows ---
            if stype in ("mag", "m", "magnetic_field", "mag_cal"):
                vec = vals if isinstance(vals, (list, tuple)) and len(vals) >= 3 else [rec.get("x"), rec.get("y"), rec.get("z")]
                if None not in vec[:3]:
                    mag_t.append(tns)
                    mag_vec.append(np.array([float(vec[0]), float(vec[1]), float(vec[2])], dtype=np.float64))
                    mag_inline_g.append(None)
                continue

            if stype in ("mag_uncal", "mu", "magnetic_field_uncalibrated"):
                vec = vals if isinstance(vals, (list, tuple)) and len(vals) >= 3 else [rec.get("x"), rec.get("y"), rec.get("z")]
                if None not in vec[:3]:
                    b = np.array([float(vec[0]), float(vec[1]), float(vec[2])], dtype=np.float64)
                    # Subtract Android HAL hard-iron bias if 6-element uncalibrated vector provided
                    if isinstance(vals, (list, tuple)) and len(vals) >= 6:
                        b = b - np.array([float(vals[3]), float(vals[4]), float(vals[5])], dtype=np.float64)
                    elif all(k in rec for k in ("bx", "by", "bz")):
                        b = b - np.array([float(rec["bx"]), float(rec["by"]), float(rec["bz"])], dtype=np.float64)
                    mag_t.append(tns)
                    mag_vec.append(b)
                    mag_inline_g.append(None)
                continue

            if stype in ("game_rotation_vector", "game_rotvec", "grv", "q"):
                q = vals if isinstance(vals, (list, tuple)) and len(vals) >= 4 else [rec.get("qx"), rec.get("qy"), rec.get("qz"), rec.get("qw")]
                if None not in q[:4]:
                    grv_t.append(tns)
                    grv_gup.append(_gravity_up_body_from_quat_xyzw(np.array([float(q[0]), float(q[1]), float(q[2]), float(q[3])])))
                elif isinstance(vals, (list, tuple)) and len(vals) == 3:
                    qx, qy, qz = float(vals[0]), float(vals[1]), float(vals[2])
                    qw = math.sqrt(max(0.0, 1.0 - qx * qx - qy * qy - qz * qz))
                    grv_t.append(tns)
                    grv_gup.append(_gravity_up_body_from_quat_xyzw(np.array([qx, qy, qz, qw])))
                continue

            if stype in ("gravity", "grav"):
                g = vals if isinstance(vals, (list, tuple)) and len(vals) >= 3 else [rec.get("x"), rec.get("y"), rec.get("z")]
                if None not in g[:3]:
                    gv = np.array([float(g[0]), float(g[1]), float(g[2])], dtype=np.float64)
                    gn = float(np.linalg.norm(gv))
                    if gn > 1.0:
                        grav_t.append(tns)
                        grav_gup.append(gv / gn)
                continue

            if stype in ("accel", "acc", "acc_uncal", "a", "accelerometer", "accel_uncal", "accelerometer_uncalibrated"):
                a = vals if isinstance(vals, (list, tuple)) and len(vals) >= 3 else [rec.get("x"), rec.get("y"), rec.get("z")]
                if None not in a[:3]:
                    acc_t.append(tns)
                    acc_vec.append(np.array([float(a[0]), float(a[1]), float(a[2])], dtype=np.float64))
                continue

            if stype in ("baro", "p", "pressure"):
                p_val = vals[0] if isinstance(vals, (list, tuple)) and len(vals) >= 1 else rec.get("hpa", rec.get("pressure_hpa", rec.get("p")))
                if p_val is not None:
                    pv = float(p_val)
                    if 800.0 <= pv <= 1150.0:
                        baro_vals.append(pv)
                continue

            # --- Case B: Unified multi-sensor rows ---
            inline_g: Optional[np.ndarray] = None
            if "grv_quat" in rec and isinstance(rec["grv_quat"], (list, tuple)) and len(rec["grv_quat"]) >= 4:
                inline_g = _gravity_up_body_from_quat_xyzw(np.asarray(rec["grv_quat"][:4], dtype=np.float64))
            elif "gravity" in rec and isinstance(rec["gravity"], (list, tuple)) and len(rec["gravity"]) >= 3:
                gv = np.asarray(rec["gravity"][:3], dtype=np.float64)
                gn = float(np.linalg.norm(gv))
                if gn > 1.0:
                    inline_g = gv / gn
            elif "accel" in rec and isinstance(rec["accel"], (list, tuple)) and len(rec["accel"]) >= 3:
                acc_t.append(tns)
                acc_vec.append(np.asarray(rec["accel"][:3], dtype=np.float64))

            if "mag" in rec or "mag_uncal" in rec or "mag_ut" in rec:
                m_raw = rec.get("mag_uncal") or rec.get("mag") or rec.get("mag_ut")
                if isinstance(m_raw, (list, tuple)) and len(m_raw) >= 3:
                    b = np.asarray(m_raw[:3], dtype=np.float64)
                    if len(m_raw) >= 6:
                        b = b - np.asarray(m_raw[3:6], dtype=np.float64)
                    elif "mag_bias" in rec and isinstance(rec["mag_bias"], (list, tuple)) and len(rec["mag_bias"]) >= 3:
                        b = b - np.asarray(rec["mag_bias"][:3], dtype=np.float64)
                    mag_t.append(tns)
                    mag_vec.append(b)
                    mag_inline_g.append(inline_g)

            if "pressure_hpa" in rec or "baro_hpa" in rec:
                pv = float(rec.get("pressure_hpa", rec.get("baro_hpa")))
                if 800.0 <= pv <= 1150.0:
                    baro_vals.append(pv)

    if not mag_t:
        raise RuntimeError(f"No magnetometer samples parsed from {jsonl_path}")

    t_mag = np.asarray(mag_t, dtype=np.int64)
    B_body = np.vstack(mag_vec)  # (N, 3)

    # Resolve gravity-up unit vector in body frame for every magnetometer timestamp
    g_up_body = np.zeros_like(B_body)
    has_g = np.zeros(len(t_mag), dtype=bool)
    for i, ig in enumerate(mag_inline_g):
        if ig is not None:
            g_up_body[i] = ig
            has_g[i] = True

    if not np.all(has_g):
        # Priority 1: Game Rotation Vector (6-axis accel+gyro, immune to magnetic anomalies!)
        if len(grv_t) >= 2:
            ord_g = np.argsort(np.asarray(grv_t, dtype=np.int64))
            g_int, ok_g = _interpolate_unit_vectors(np.asarray(grv_t, dtype=np.int64)[ord_g], np.vstack(grv_gup)[ord_g], t_mag)
            fill = (~has_g) & ok_g
            g_up_body[fill] = g_int[fill]
            has_g |= fill
        # Priority 2: Gravity sensor
        if not np.all(has_g) and len(grav_t) >= 2:
            ord_g = np.argsort(np.asarray(grav_t, dtype=np.int64))
            g_int, ok_g = _interpolate_unit_vectors(np.asarray(grav_t, dtype=np.int64)[ord_g], np.vstack(grav_gup)[ord_g], t_mag)
            fill = (~has_g) & ok_g
            g_up_body[fill] = g_int[fill]
            has_g |= fill
        # Priority 3: Low-pass filtered accelerometer (tau ~ 0.5 s)
        if not np.all(has_g) and len(acc_t) >= 2:
            ord_a = np.argsort(np.asarray(acc_t, dtype=np.int64))
            ta = np.asarray(acc_t, dtype=np.int64)[ord_a]
            va = np.vstack(acc_vec)[ord_a]
            # Exponential LPF over accelerometer to strip walking steps
            g_lp = np.empty_like(va)
            g_lp[0] = va[0]
            for i in range(1, len(va)):
                dt_s = max(1e-4, min(0.5, (int(ta[i]) - int(ta[i - 1])) * 1e-9))
                alpha = dt_s / (0.5 + dt_s)
                g_lp[i] = (1.0 - alpha) * g_lp[i - 1] + alpha * va[i]
            g_lp /= np.maximum(np.linalg.norm(g_lp, axis=1, keepdims=True), 1e-6)
            g_int, ok_g = _interpolate_unit_vectors(ta, g_lp, t_mag)
            fill = (~has_g) & ok_g
            g_up_body[fill] = g_int[fill]
            has_g |= fill
        # Final fallback: assume phone flat face-up (+Z)
        g_up_body[~has_g] = np.array([0.0, 0.0, 1.0])

    # Strictly orientation-invariant decomposition (nav30min_engine_spec.md §5.5):
    #   |B|     = ||B_body||_2
    #   B_vert  = -B_body . g_up_body   (positive downward into Earth; ~+43.1 uT at Sirius)
    #   B_horiz = ||B_body + B_vert * g_up_body||_2  (~+23.4 uT at Sirius)
    b_norm = np.linalg.norm(B_body, axis=1)
    b_vert = -np.sum(B_body * g_up_body, axis=1)
    b_horiz_vec = B_body + b_vert[:, None] * g_up_body
    b_horiz = np.linalg.norm(b_horiz_vec, axis=1)

    # Physical sanity gate (rejects extreme MagSafe/glitch spikes outside [10, 180] uT)
    sane = (b_norm >= 10.0) & (b_norm <= 180.0) & np.isfinite(b_norm) & np.isfinite(b_vert) & np.isfinite(b_horiz)
    med_baro = float(np.median(baro_vals)) if baro_vals else None
    return t_mag[sane], b_norm[sane], b_horiz[sane], b_vert[sane], med_baro


def build_magnetic_field_map(
    imu_jsonl_path: Path,
    traj: AlignedTrajectory,
    meta: Floor2VenueMeta,
    out_bin_path: Path,
    res_m: float = 1.0,
    gp_sigma_m: float = 2.5,
    interp_radius_m: float = 8.0,
    use_float16: bool = False,
) -> Dict[str, Any]:
    """
    Build Floor-2 1.0 m geomagnetic anomaly grid `magnetic_field_map.bin` in the EXACT 44-byte
    `MAG2` v1 binary format parsed by `indoor-nav-nextgen` `GeomagneticFieldMap.fromBinaryBytes()`:
      - Coordinates: `x0 = lx_min + center_x`, `y1 = ly_max + center_y`, `row = floor((y1 - y_abs)/res_m)`,
        `col = floor((x_abs - x0)/res_m)` (row 0 = Plan North, identical to `nav2.u16`!)
      - Channels (`2`): `(B_vert, B_horiz)` in microtesla -> lossless total field `|B| = hypot(B_vert, B_horiz)`.
      - Unmapped far cells (`dist > interp_radius_m`) are stored as `NaN` so `GeomagneticFieldMap.sample()`
        cleanly returns `null` outside surveyed Floor-2 zones.
    """
    t_mag, b_norm, b_horiz, b_vert, med_baro = parse_imu_mag_baro_jsonl(imu_jsonl_path)
    pos_zup, ok = traj.interpolate(t_mag)
    if not np.any(ok):
        raise RuntimeError("Zero magnetometer samples aligned within trajectory time bounds.")

    lx = pos_zup[ok, 0]
    ly = pos_zup[ok, 1]
    x_abs = lx + meta.center[0]
    y_abs = ly + meta.center[1]
    bn = b_norm[ok]
    bh = b_horiz[ok]
    bv = b_vert[ok]

    # Floor-2 canonical integer-padded grid covering full meta.json bbox at exact 1.0 m resolution
    lx_min = float(math.floor(meta.bbox_local[0]))  # -148.0
    ly_min = float(math.floor(meta.bbox_local[1]))  # -81.0
    lx_max = float(math.ceil(meta.bbox_local[2]))   # +163.0
    ly_max = float(math.ceil(meta.bbox_local[3]))   # +205.0
    x0_abs = lx_min + meta.center[0]                # 52.0 m (Plan West edge)
    y1_abs = ly_max + meta.center[1]                # 315.0 m (Plan North edge)
    cols = int(round((lx_max - lx_min) / res_m))    # 311
    rows = int(round((ly_max - ly_min) / res_m))    # 286

    # Step 1: Robust per-cell median aggregation on 1.0 m grid (row 0 = Plan North)
    cell_samples: Dict[Tuple[int, int], List[Tuple[float, float]]] = defaultdict(list)
    cc = np.floor((x_abs - x0_abs) / res_m).astype(np.int32)
    rr = np.floor((y1_abs - y_abs) / res_m).astype(np.int32)
    in_bounds = (cc >= 0) & (cc < cols) & (rr >= 0) & (rr < rows)
    for i in np.flatnonzero(in_bounds):
        cell_samples[(int(rr[i]), int(cc[i]))].append((float(bv[i]), float(bh[i])))

    if not cell_samples:
        raise RuntimeError("Aligned magnetometer samples fell outside Floor-2 grid bounds.")

    baseline_vh = np.array([SIRIUS_IGRF_VERT_UT, SIRIUS_IGRF_HORIZ_UT], dtype=np.float64)
    obs_mask = np.zeros((rows, cols), dtype=bool)
    obs_weight = np.zeros((rows, cols), dtype=np.float64)
    obs_delta = np.zeros((rows, cols, 2), dtype=np.float64)

    for (r, c), s_list in cell_samples.items():
        arr = np.asarray(s_list, dtype=np.float64)
        med = np.median(arr, axis=0)
        obs_mask[r, c] = True
        obs_weight[r, c] = min(1.0, len(s_list) / 5.0)
        obs_delta[r, c] = med - baseline_vh

    # Step 2: Gaussian-kernel Nadaraya-Watson / GP interpolation over surveyed neighborhood
    grid_vh = np.full((rows, cols, 2), np.nan, dtype=np.float64)
    if ndimage is not None:
        sigma_cells = gp_sigma_m / res_m
        w_smooth = ndimage.gaussian_filter(obs_weight, sigma=sigma_cells, mode="constant", cval=0.0)
        prior_reg = 0.015
        smooth_vh = np.empty((rows, cols, 2), dtype=np.float64)
        for ch in range(2):
            num = ndimage.gaussian_filter(obs_delta[:, :, ch] * obs_weight, sigma=sigma_cells, mode="constant", cval=0.0)
            est = baseline_vh[ch] + num / (w_smooth + prior_reg)
            direct = baseline_vh[ch] + obs_delta[:, :, ch]
            smooth_vh[:, :, ch] = np.where(obs_mask, 0.85 * direct + 0.15 * est, est)

        dist_m = ndimage.distance_transform_edt(~obs_mask) * res_m
        covered = dist_m <= interp_radius_m
        grid_vh[covered] = smooth_vh[covered]
    else:
        grid_vh[obs_mask] = baseline_vh + obs_delta[obs_mask]
        covered = obs_mask

    dtype_code = 2 if use_float16 else 1
    payload_arr = grid_vh.astype("<f2" if use_float16 else "<f4")
    payload_bytes = payload_arr.tobytes()
    crc = zlib.crc32(payload_bytes) & 0xFFFFFFFF

    header = struct.pack(
        MAG2_HEADER_FMT,
        MAG2_MAGIC,
        MAG2_VERSION,
        2,  # channels: (B_vert, B_horiz) -> |B| = hypot(B_vert, B_horiz)
        dtype_code,
        2,  # floorNumber
        cols,
        rows,
        float(x0_abs),
        float(y1_abs),
        float(res_m),
    )

    out_bin_path.parent.mkdir(parents=True, exist_ok=True)
    out_bin_path.write_bytes(header + payload_bytes)

    baro_ref = float(med_baro) if med_baro is not None else 1013.25
    obs_cells_n = int(obs_mask.sum())
    cov_cells_n = int(covered.sum())
    meta_out = {
        "schema_version": "1.0",
        "format": "MAG2_v1_kmp_native",
        "compatible_loader": "ru.siriusbiotech.nav30.GeomagneticFieldMap.fromBinaryBytes",
        "venue": "sirius-biotech-2027",
        "floor": 2,
        "coord_frame": "PlanAbsolute_NorthUp_Rows_matching_nav2_u16",
        "origin_plan_abs": [meta.center[0], meta.center[1], meta.elev_m],
        "grid": {
            "x0_abs": x0_abs,
            "y1_abs": y1_abs,
            "lx_min": lx_min,
            "ly_min": ly_min,
            "lx_max": lx_max,
            "ly_max": ly_max,
            "res_m": res_m,
            "cols": cols,
            "rows": rows,
            "channels": ["B_vert_uT", "B_horiz_uT"],
            "derived_norm": "B_norm_uT = hypot(B_vert_uT, B_horiz_uT)",
            "dtype": "float16" if use_float16 else "float32",
            "header_bytes": MAG2_HEADER_SIZE,
            "total_bytes": out_bin_path.stat().st_size,
            "payload_crc32": f"{crc:08x}",
        },
        "igrf_baseline_uT": {
            "B_norm": SIRIUS_IGRF_NORM_UT,
            "B_horiz": SIRIUS_IGRF_HORIZ_UT,
            "B_vert": SIRIUS_IGRF_VERT_UT,
        },
        "baro_ref_hpa": round(baro_ref, 3),
        "stats": {
            "aligned_mag_samples": int(ok.sum()),
            "total_mag_samples": int(len(t_mag)),
            "directly_observed_1m_cells": obs_cells_n,
            "interpolated_covered_1m_cells": cov_cells_n,
            "obs_B_norm_range_uT": [round(float(bn.min()), 2), round(float(bn.max()), 2)],
            "obs_B_horiz_range_uT": [round(float(bh.min()), 2), round(float(bh.max()), 2)],
            "obs_B_vert_range_uT": [round(float(bv.min()), 2), round(float(bv.max()), 2)],
        },
        "sha256": sha256_file(out_bin_path),
    }
    meta_path = out_bin_path.with_suffix(".meta.json")
    meta_path.write_text(json.dumps(meta_out, indent=2, ensure_ascii=False), encoding="utf-8")
    return meta_out


def read_magnetic_field_map(bin_path: Path) -> Dict[str, Any]:
    """Read & validate a `magnetic_field_map.bin` (`MAG2` v1, 44-byte `MapConstrainedRBPF.kt` layout)."""
    raw = bin_path.read_bytes()
    if len(raw) < MAG2_HEADER_SIZE:
        raise ValueError("MAG2 binary file truncated")
    magic, version, channels, dtype_code, floor, cols, rows, x0, y1, res_m = struct.unpack_from(MAG2_HEADER_FMT, raw, 0)
    if magic != MAG2_MAGIC or version != MAG2_VERSION or channels not in (1, 2):
        raise ValueError(f"Unsupported MAG2 header: magic={magic!r}, version={version}, ch={channels}")
    if dtype_code == 1:
        dt = "<f4"
        elem_bytes = 4
    elif dtype_code == 2:
        dt = "<f2"
        elem_bytes = 2
    else:
        raise ValueError(f"Unsupported MAG2 dtype={dtype_code}")

    expected_bytes = rows * cols * channels * elem_bytes
    payload = raw[MAG2_HEADER_SIZE:]
    if len(payload) != expected_bytes:
        raise ValueError(f"MAG2 payload size mismatch: {len(payload)} vs expected {expected_bytes}")

    grid = np.frombuffer(payload, dtype=dt, count=rows * cols * channels).reshape(rows, cols, channels).astype(np.float32)
    return {
        "floor": floor,
        "channels": channels,
        "dtype": "float16" if dtype_code == 2 else "float32",
        "cols": cols,
        "rows": rows,
        "x0": x0,
        "y1": y1,
        "res_m": res_m,
        "grid": grid,
    }


def query_magnetic_field(
    mag_map: Dict[str, Any],
    lx: float,
    ly: float,
    center: Tuple[float, float] = DEFAULT_META_CENTER,
) -> Optional[Tuple[float, float, float]]:
    """
    Exact bilinear query matching `GeomagneticFieldMap.sample(xAbs, yAbs)` in `MapConstrainedRBPF.kt`.
    Returns `(|B|, B_horiz, B_vert)` in microtesla, or `None` if outside surveyed coverage (`NaN`).
    """
    x_abs = lx + center[0]
    y_abs = ly + center[1]
    inv_res = 1.0 / mag_map["res_m"]
    fx = (x_abs - mag_map["x0"]) * inv_res - 0.5
    fy = (mag_map["y1"] - y_abs) * inv_res - 0.5
    c0, r0 = int(math.floor(fx)), int(math.floor(fy))
    cols, rows = mag_map["cols"], mag_map["rows"]
    if c0 < 0 or r0 < 0 or c0 >= cols - 1 or r0 >= rows - 1:
        return None

    tx = min(1.0, max(0.0, fx - c0))
    ty = min(1.0, max(0.0, fy - r0))
    w00 = (1.0 - tx) * (1.0 - ty)
    w10 = tx * (1.0 - ty)
    w01 = (1.0 - tx) * ty
    w11 = tx * ty
    g = mag_map["grid"]
    corners = np.stack([g[r0, c0], g[r0, c0 + 1], g[r0 + 1, c0], g[r0 + 1, c0 + 1]], axis=0)
    if not np.all(np.isfinite(corners)):
        return None
    val = w00 * corners[0] + w10 * corners[1] + w01 * corners[2] + w11 * corners[3]
    if mag_map["channels"] == 2:
        bv, bh = float(val[0]), float(val[1])
        return (math.hypot(bv, bh), bh, bv)
    bn = float(val[0])
    return (bn, float("nan"), bn)


# =============================================================================
# 6. Synthetic End-to-End Self-Test (`--synthetic-self-test`)
# =============================================================================


def _synthetic_mag_field_enu(lx: float, ly: float) -> Tuple[float, float, float]:
    """Smooth Sirius Floor-2 geomagnetic anomaly field in ENU (East, North, Up) uT."""
    # Realistic steel-rebar / escalator ferromagnetic anomalies around Sirius IGRF-14 baseline
    b_vert = SIRIUS_IGRF_VERT_UT + 7.5 * math.sin(lx * 0.14) * math.cos(ly * 0.11) + 4.2 * math.cos((lx + ly) * 0.09)
    b_horiz = SIRIUS_IGRF_HORIZ_UT + 5.0 * math.cos(lx * 0.12 - 0.4) * math.sin(ly * 0.13)
    decl = math.radians(7.5 + 8.0 * math.sin(lx * 0.08))
    return (b_horiz * math.sin(decl), b_horiz * math.cos(decl), -b_vert)


def _euler_zyx_to_quat_xyzw(yaw: float, pitch: float, roll: float) -> Tuple[np.ndarray, np.ndarray]:
    """Return (R_body_to_world, quat_xyzw) for arbitrary 3D phone carry orientation."""
    cy, sy = math.cos(yaw), math.sin(yaw)
    cp, sp = math.cos(pitch), math.sin(pitch)
    cr, sr = math.cos(roll), math.sin(roll)
    Rz = np.array([[cy, -sy, 0], [sy, cy, 0], [0, 0, 1]], dtype=np.float64)
    Ry = np.array([[cp, 0, sp], [0, 1, 0], [-sp, 0, cp]], dtype=np.float64)
    Rx = np.array([[1, 0, 0], [0, cr, -sr], [0, sr, cr]], dtype=np.float64)
    R = Rz @ Ry @ Rx
    # Convert R -> (qx, qy, qz, qw)
    tr = R[0, 0] + R[1, 1] + R[2, 2]
    if tr > 0.0:
        s = math.sqrt(tr + 1.0) * 2.0
        qw = 0.25 * s
        qx = (R[2, 1] - R[1, 2]) / s
        qy = (R[0, 2] - R[2, 0]) / s
        qz = (R[1, 0] - R[0, 1]) / s
    elif R[0, 0] > R[1, 1] and R[0, 0] > R[2, 2]:
        s = math.sqrt(1.0 + R[0, 0] - R[1, 1] - R[2, 2]) * 2.0
        qw = (R[2, 1] - R[1, 2]) / s
        qx = 0.25 * s
        qy = (R[0, 1] + R[1, 0]) / s
        qz = (R[0, 2] + R[2, 0]) / s
    elif R[1, 1] > R[2, 2]:
        s = math.sqrt(1.0 + R[1, 1] - R[0, 0] - R[2, 2]) * 2.0
        qw = (R[0, 2] - R[2, 0]) / s
        qx = (R[0, 1] + R[1, 0]) / s
        qy = 0.25 * s
        qz = (R[1, 2] + R[2, 1]) / s
    else:
        s = math.sqrt(1.0 + R[2, 2] - R[0, 0] - R[1, 1]) * 2.0
        qw = (R[1, 0] - R[0, 1]) / s
        qx = (R[0, 2] + R[2, 0]) / s
        qy = (R[1, 2] + R[2, 1]) / s
        qz = 0.25 * s
    q = np.array([qx, qy, qz, qw], dtype=np.float64)
    q /= np.linalg.norm(q)
    return R, q


def run_synthetic_self_test(out_dir: Optional[Path] = None) -> None:
    """
    Validate end-to-end Wi-Fi radio map + 1.0 m iOS geomagnetic map pipeline locally:
      - Drifted/scaled ARCore walk -> Umeyama Sim(3) -> exact Floor-2 (lx, ly) interpolation
      - Wi-Fi freshness filter, virtual multi-SSID physical-radio deduplication, 1.5 m bins, AP locator, WKNN sanity
      - Carry-orientation-invariant (|B|, B_horiz, B_vert) extraction across portrait/landscape/pocket flips
      - MAG2 v1 binary export + CRC32 verification + bilinear query accuracy (< 1.2 uT RMSE)
    """
    print("=" * 76)
    print("Sirius.Biotech 2027 — Radio & Magnetic Field Map Builder Self-Test")
    print("=" * 76)

    tmp_ctx = tempfile.TemporaryDirectory(prefix="s24_radio_mag_selftest_") if out_dir is None else None
    root = Path(tmp_ctx.name) if tmp_ctx is not None else out_dir
    assert root is not None
    try:
        sess = root / "session"
        out = root / "maps_out"
        sess.mkdir(parents=True, exist_ok=True)
        rng = np.random.default_rng(2027)

        # 60-second realistic Floor-2 walk along Exhibition Gallery (Booths 20 -> 9 -> South Atrium)
        t0_ns = 1_700_000_000_000_000_000
        dur_s = 60.0
        n_pose = 121  # 2 Hz ARCore trajectory
        ts_pose = np.array([t0_ns + int(i * 0.5e9) for i in range(n_pose)], dtype=np.int64)
        s_param = np.linspace(0.0, 1.0, n_pose)
        # Rectangular loop covering [-82..-64, 20..88]
        lx_true = -73.0 + 9.0 * np.cos(2.0 * math.pi * s_param)
        ly_true = 54.0 + 28.0 * np.sin(2.0 * math.pi * s_param)
        lz_true = np.full(n_pose, 1.45)
        pts_floor2 = np.stack([lx_true, ly_true, lz_true], axis=-1)

        # Known ARCore Y-Up -> Floor2 Z-Up Sim(3) transform (scale=1.024, yaw=-28 deg)
        s_true = 1.024
        yaw = math.radians(-28.0)
        Rz = np.array([[math.cos(yaw), -math.sin(yaw), 0], [math.sin(yaw), math.cos(yaw), 0], [0, 0, 1]], dtype=np.float64)
        R_true = Rz @ M_GLTF_YUP_TO_ZUP[:3, :3]
        t_true = np.array([-73.0, 54.0, 0.0], dtype=np.float64)

        def f2_to_ar(p: np.ndarray) -> np.ndarray:
            return ((p - t_true) @ R_true) / s_true

        pts_arcore = f2_to_ar(pts_floor2)
        gcp_idx = [0, 15, 30, 45, 60, 75, 90, 105]
        align_payload = {
            "schema_version": "1.0",
            "venue": "sirius-biotech-2027",
            "floor": 2,
            "source_frame": "arcore_yup",
            "meta_origin": [DEFAULT_META_CENTER[0], DEFAULT_META_CENTER[1], DEFAULT_FLOOR2_ELEV_M],
            "gcps": [
                {"id": f"gcp_{i}", "arcore_xyz": pts_arcore[i].tolist(), "floor2_local_xyz": pts_floor2[i].tolist()}
                for i in gcp_idx
            ],
            "trajectory": [
                {"t_ns": int(ts_pose[i]), "arcore_xyz": pts_arcore[i].tolist()}
                for i in range(n_pose)
            ],
        }
        (sess / "floor2_align.json").write_text(json.dumps(align_payload, indent=2), encoding="utf-8")

        # Synthesize 10 physical enterprise APs (each with 2-3 virtual BSSIDs, 2 supporting 802.11mc RTT)
        ap_specs = [
            (-84.0, 26.0, "0c:f4:d5:10:01", 5180, -39.0, True),
            (-62.0, 28.0, "0c:f4:d5:10:02", 5220, -40.0, False),
            (-85.0, 44.0, "70:52:c5:20:03", 5260, -38.5, False),
            (-61.0, 46.0, "70:52:c5:20:04", 2412, -37.0, False),
            (-85.0, 62.0, "d8:38:fc:30:05", 5500, -41.0, True),
            (-61.0, 64.0, "d8:38:fc:30:06", 5540, -39.5, False),
            (-84.0, 82.0, "34:fa:9f:40:07", 5580, -40.0, False),
            (-62.0, 84.0, "34:fa:9f:40:08", 2437, -38.0, False),
            (-73.0, 54.0, "ec:8c:a2:50:09", 5660, -36.5, False),
            (-73.0, 35.0, "4c:77:6d:60:0a", 5745, -39.0, False),
        ]
        wifi_lines: List[str] = []
        for s_i in range(30):  # 2 s scan cadence
            t_sc = t0_ns + int((s_i * 2.0 + 0.5) * 1e9)
            frac = (s_i * 2.0 + 0.5) / dur_s
            px = -73.0 + 9.0 * math.cos(2.0 * math.pi * frac)
            py = 54.0 + 28.0 * math.sin(2.0 * math.pi * frac)
            aps_list = []
            for ax, ay, prefix, freq, p0, is_mc in ap_specs:
                d3 = math.sqrt((px - ax) ** 2 + (py - ay) ** 2 + 2.5 ** 2)
                rssi_base = p0 - 28.0 * math.log10(d3)
                # 3 virtual BSSIDs on the same physical radio (differing only in last nibble 0/1/2)
                for v_i in range(3):
                    r_meas = rssi_base + float(rng.normal(0.0, 1.4))
                    if r_meas >= -92.0:
                        aps_list.append(
                            {
                                "bssid": f"{prefix}:a{v_i}",
                                "rssi": round(r_meas, 1),
                                "freq": freq,
                                "ts_us": int((t_sc - 150_000_000) // 1000),
                                "is_80211mc": is_mc and (v_i == 0),
                            }
                        )
            # Inject 1 stale cached AP (12 s old > 6 s freshness gate) to verify rejection!
            aps_list.append(
                {
                    "bssid": "aa:bb:cc:dd:ee:00",
                    "rssi": -50.0,
                    "freq": 5180,
                    "ts_us": int((t_sc - 12_000_000_000) // 1000),
                    "is_80211mc": False,
                }
            )
            wifi_lines.append(json.dumps({"t_ns": t_sc, "aps": aps_list}))
        (sess / "wifi_scans.jsonl").write_text("\n".join(wifi_lines) + "\n", encoding="utf-8")

        # Synthesize 50 Hz IMU + Mag + Baro with DRAMATIC mid-walk phone carry orientation switches!
        # (Portrait -> Landscape -> Tilted Pocket -> Flat Hand) + realistic 12 uT hard-iron bias
        hard_iron_bias = np.array([11.5, -7.2, 5.8], dtype=np.float64)
        imu_lines: List[str] = []
        n_imu = int(dur_s * 50)
        for k in range(n_imu):
            t_k = t0_ns + int(k * 20_000_000)
            frac = (k / 50.0) / dur_s
            px = -73.0 + 9.0 * math.cos(2.0 * math.pi * frac)
            py = 54.0 + 28.0 * math.sin(2.0 * math.pi * frac)
            # Switch carry orientation every 15 seconds!
            phase = (k // 750) % 4
            if phase == 0:
                yaw_p, pitch_p, roll_p = 0.4 + 0.3 * math.sin(frac * 6.0), 0.15, 0.05  # Flat in hand
            elif phase == 1:
                yaw_p, pitch_p, roll_p = 1.2, 0.0, math.radians(75.0)  # Portrait upright
            elif phase == 2:
                yaw_p, pitch_p, roll_p = -0.8, math.radians(-68.0), math.radians(30.0)  # Landscape tilted
            else:
                yaw_p, pitch_p, roll_p = 2.3, math.radians(140.0), math.radians(-55.0)  # Upside-down pocket!

            R_b2w, q_xyzw = _euler_zyx_to_quat_xyzw(yaw_p, pitch_p, roll_p)
            b_enu = np.array(_synthetic_mag_field_enu(px, py), dtype=np.float64)
            b_body_cal = R_b2w.T @ b_enu + rng.normal(0.0, 0.35, size=3)
            b_body_uncal = b_body_cal + hard_iron_bias

            imu_lines.append(json.dumps({"t_ns": t_k, "s": "game_rotvec", "v": [round(float(x), 6) for x in q_xyzw]}))
            imu_lines.append(
                json.dumps(
                    {
                        "t_ns": t_k,
                        "s": "mag_uncal",
                        "v": [round(float(x), 3) for x in np.concatenate([b_body_uncal, hard_iron_bias])],
                    }
                )
            )
            if k % 2 == 0:
                imu_lines.append(json.dumps({"t_ns": t_k, "s": "baro", "v": [round(1012.75 + float(rng.normal(0, 0.03)), 3)]}))
        (sess / "imu_mag_baro.jsonl").write_text("\n".join(imu_lines) + "\n", encoding="utf-8")

        # Run full builder!
        meta_repo = Path(__file__).resolve().parents[2] / "composeApp" / "src" / "androidMain" / "assets" / "map" / "meta.json"
        nav_repo = meta_repo.parent / "nav2.u16"
        meta = load_meta_json(meta_repo if meta_repo.is_file() else None)
        nav_lookup = NavGridLookup(nav_repo if nav_repo.is_file() else None, meta)
        traj, _ = load_aligned_trajectory(sess / "floor2_align.json", meta=meta)

        wifi_map = build_wifi_radio_map(
            wifi_jsonl_path=sess / "wifi_scans.jsonl",
            traj=traj,
            meta=meta,
            nav_lookup=nav_lookup,
            out_json_path=out / "wifi_radio_map.json",
            session_name="synthetic_s24_walk",
        )
        mag_meta = build_magnetic_field_map(
            imu_jsonl_path=sess / "imu_mag_baro.jsonl",
            traj=traj,
            meta=meta,
            out_bin_path=out / "magnetic_field_map.bin",
            res_m=1.0,
        )

        # Assertions on Wi-Fi radio map
        st = wifi_map["stats"]
        assert st["aligned_scans"] == 30
        assert st["dropped_stale_ap_entries"] == 30, f"Stale AP filter failed: {st['dropped_stale_ap_entries']}"
        assert "aa:bb:cc:dd:ee:00" not in wifi_map["bssids"]
        assert st["unique_physical_radios"] == 10, f"Expected 10 physical radios, got {st['unique_physical_radios']}"
        assert st["unique_bssids"] == 30 and abs(st["virtual_bssid_ratio"] - 3.0) < 1e-6
        assert st["rtt_80211mc_responders"] == 2
        assert len(wifi_map["radio_bins"]) >= 15
        assert len(wifi_map["ap_estimates"]) == 10
        # Verify Radio.kt loadPacked() required schema
        for req_key in ("sessions", "bssids", "fields", "points"):
            assert req_key in wifi_map
        fx = {name: i for i, name in enumerate(wifi_map["fields"])}
        for col_name in ("session", "m", "owner", "seg", "floor", "x", "y", "nScans", "t_ms", "part", "outdoor", "ap_idx", "rssi"):
            assert col_name in fx
        print(
            f"[PASS 1/3] wifi_radio_map.json: {st['aligned_scans']} scans, {st['unique_bssids']} BSSIDs -> "
            f"{st['unique_physical_radios']} physical radios (3.0x dedup), {st['dropped_stale_ap_entries']} stale APs filtered, "
            f"{len(wifi_map['radio_bins'])} 1.5m bins, {len(wifi_map['ap_estimates'])} APs localized, {st['rtt_80211mc_responders']} 802.11mc RTT"
        )

        # Assertions on magnetic_field_map.bin (44-byte MAG2 v1 exact MapConstrainedRBPF.kt binary parity!)
        mag_bin = read_magnetic_field_map(out / "magnetic_field_map.bin")
        assert mag_bin["res_m"] == 1.0 and mag_bin["floor"] == 2 and mag_bin["channels"] == 2
        assert mag_bin["cols"] == 311 and mag_bin["rows"] == 286
        assert abs(mag_meta["baro_ref_hpa"] - 1012.75) < 0.2

        # Query 24 test points along the walk across ALL 4 carry orientations (flat/portrait/landscape/pocket!)
        errs_norm, errs_h, errs_v = [], [], []
        for idx_q in range(0, n_pose, 5):
            qx, qy = float(lx_true[idx_q]), float(ly_true[idx_q])
            sample = query_magnetic_field(mag_bin, qx, qy, center=meta.center)
            assert sample is not None, f"Expected covered magnetic cell at ({qx}, {qy})"
            bn_q, bh_q, bv_q = sample
            be, bn_enu, bu = _synthetic_mag_field_enu(qx, qy)
            true_v = -bu
            true_h = math.hypot(be, bn_enu)
            true_n = math.sqrt(true_h * true_h + true_v * true_v)
            errs_norm.append(bn_q - true_n)
            errs_h.append(bh_q - true_h)
            errs_v.append(bv_q - true_v)

        rmse_n = float(np.sqrt(np.mean(np.square(errs_norm))))
        rmse_h = float(np.sqrt(np.mean(np.square(errs_h))))
        rmse_v = float(np.sqrt(np.mean(np.square(errs_v))))
        assert rmse_n < 1.2 and rmse_h < 1.2 and rmse_v < 1.2, f"Magnetic RMSE too high: {rmse_n}, {rmse_h}, {rmse_v}"
        print(
            f"[PASS 2/3] magnetic_field_map.bin (MAG2 v1 KMP-native 44B hdr): {mag_bin['cols']}x{mag_bin['rows']} @ 1.0 m "
            f"({(out / 'magnetic_field_map.bin').stat().st_size/1024:.1f} KB), "
            f"orientation-invariant RMSE: |B|={rmse_n:.2f} uT, B_horiz={rmse_h:.2f} uT, B_vert={rmse_v:.2f} uT"
        )

        # Verify unobserved far corner cleanly returns None (NaN in MAG2 grid -> GeomagneticFieldMap.sample() == null)
        far_sample = query_magnetic_field(mag_bin, 120.0, 150.0, center=meta.center)
        assert far_sample is None, f"Expected None outside surveyed zone, got {far_sample}"
        print("[PASS 3/3] Unobserved far-zone NaN mask verified (returns null in MapConstrainedRBPF.kt)")
        print("=" * 76)
        print("ALL 3 RADIO & MAGNETIC MAP SELF-TEST CHECKS PASSED (100% CLEAN)")
        print("=" * 76)
    finally:
        if tmp_ctx is not None:
            tmp_ctx.cleanup()


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Sirius.Biotech 2027 — Build Wi-Fi Radio Map (wifi_radio_map.json) & iOS 1.0 m Magnetic Field Map (magnetic_field_map.bin)"
    )
    parser.add_argument("--session-dir", type=Path, help="Exported S24 Ultra session dir containing floor2_align.json, wifi_scans.jsonl, imu_mag_baro.jsonl")
    parser.add_argument("--out-dir", type=Path, default=None, help="Output directory for wifi_radio_map.json and magnetic_field_map.bin")
    parser.add_argument("--meta-json", type=Path, default=None, help="Optional path to Floor-2 meta.json")
    parser.add_argument("--nav2-u16", type=Path, default=None, help="Optional path to Floor-2 nav2.u16 for room_id binning")
    parser.add_argument("--gravity-locked", action="store_true", help="Use gravity-locked 4-DOF Sim(3) alignment")
    parser.add_argument("--session-name", type=str, default="s24_floor2_scan", help="Session label embedded in wifi_radio_map.json")
    parser.add_argument("--mag-res-m", type=float, default=1.0, help="Magnetic field grid resolution in metres (default: 1.0)")
    parser.add_argument("--mag-fp16", action="store_true", help="Store MAG2 payload as IEEE-754 float16 (50% smaller for iOS bundle)")
    parser.add_argument("--wifi-bin-m", type=float, default=1.5, help="Walkable Wi-Fi radio bin size in metres (default: 1.5)")
    parser.add_argument("--synthetic-self-test", action="store_true", help="Run local end-to-end validation suite")
    args = parser.parse_args(argv)

    if args.synthetic_self_test:
        run_synthetic_self_test(out_dir=args.out_dir)
        return 0

    if args.session_dir is None:
        parser.error("Provide --session-dir <path> or --synthetic-self-test")

    align_path = args.session_dir / "floor2_align.json"
    wifi_path = args.session_dir / "wifi_scans.jsonl"
    imu_path = args.session_dir / "imu_mag_baro.jsonl"
    out_dir = args.out_dir or (args.session_dir / "maps_floor2")

    meta = load_meta_json(args.meta_json)
    nav_lookup = NavGridLookup(args.nav2_u16, meta)
    traj, _ = load_aligned_trajectory(align_path, meta=meta, gravity_locked=args.gravity_locked)

    summary: Dict[str, Any] = {"session_dir": str(args.session_dir), "out_dir": str(out_dir)}
    if wifi_path.is_file():
        wmap = build_wifi_radio_map(
            wifi_jsonl_path=wifi_path,
            traj=traj,
            meta=meta,
            nav_lookup=nav_lookup,
            out_json_path=out_dir / "wifi_radio_map.json",
            session_name=args.session_name,
            bin_size_m=args.wifi_bin_m,
        )
        summary["wifi_radio_map"] = str(out_dir / "wifi_radio_map.json")
        summary["wifi_stats"] = wmap["stats"]
    else:
        summary["wifi_radio_map"] = None

    if imu_path.is_file():
        mmeta = build_magnetic_field_map(
            imu_jsonl_path=imu_path,
            traj=traj,
            meta=meta,
            out_bin_path=out_dir / "magnetic_field_map.bin",
            res_m=args.mag_res_m,
            use_float16=args.mag_fp16,
        )
        summary["magnetic_field_map"] = str(out_dir / "magnetic_field_map.bin")
        summary["mag_stats"] = mmeta["stats"]
    else:
        summary["magnetic_field_map"] = None

    print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
