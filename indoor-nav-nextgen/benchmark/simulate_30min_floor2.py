#!/usr/bin/env python3
"""
Nav30Min Floor-2 Rigorous 30-Minute Indoor Navigation Benchmark
===============================================================
Benchmarks 4 pedestrian localization algorithms head-to-head on 5 realistic
30-minute continuous conference walks (~1,800 s, ~1.8-2.2 km each) over the
REAL sanitized Sirius.Biotech 2027 Floor-2 map (`nav2.u16`, `meta.json`,
`places.json`, `event-map.json`), PLUS validates directly against REAL recorded
Samsung S24 Ultra Floor-2 IMU + EqNIO O(2) traces from `/Users/nikitasyzdykov/Desktop/mv`
(strictly read-only).

Algorithms compared on IDENTICAL harsh sensor traces (ZERO Wi-Fi for all 4):
  1. Naive Open-Loop PDR (breaks after 2-3 min; replicates mv's open-loop failure)
  2. Wall-Constrained RBPF + Gravity-Aligned PDR + ZARU (iOS IMU-only, ZERO Wi-Fi, ZERO Mag)
  3. Wall-Constrained RBPF + Neural Inertial Odometry (TLIO-noise profile) + ZARU (iOS IMU-only, ZERO Wi-Fi, ZERO Mag)
  4. Full iOS Stack: Wall-Constrained RBPF + NIO + Geomagnetic Map (+-4 uT noise) + ZARU (ZERO Wi-Fi)

Outputs:
  - /Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/indoor-nav-nextgen/benchmark/benchmark_30min_results.json
  - /Users/nikitasyzdykov/.gemini/antigravity/brain/454662ef-a271-4177-811f-1da9a259bf9a/scratch/nav30min_benchmark_plot.png
"""

from __future__ import annotations

import heapq
import json
import math
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.collections import LineCollection
from matplotlib.patches import Polygon as MplPolygon
import numpy as np
from scipy.ndimage import distance_transform_edt, gaussian_filter
from scipy.spatial import cKDTree
from scipy.stats import norm

# =============================================================================
# Authoritative Paths (map & mv are strictly READ-ONLY)
# =============================================================================
MAP_DIR = Path("/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/composeApp/src/androidMain/assets/map")
MV_CACHE_DIR = Path("/Users/nikitasyzdykov/Desktop/mv/research/no_wifi_2026-11-17/cache")
OUT_DIR = Path("/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/indoor-nav-nextgen/benchmark")
OUT_JSON = OUT_DIR / "benchmark_30min_results.json"
OUT_PLOT = Path(
    "/Users/nikitasyzdykov/.gemini/antigravity/brain/"
    "454662ef-a271-4177-811f-1da9a259bf9a/scratch/nav30min_benchmark_plot.png"
)


# =============================================================================
# Math Helpers
# =============================================================================
def wrap_pi(a: np.ndarray | float) -> np.ndarray | float:
    return (a + np.pi) % (2.0 * np.pi) - np.pi


def wrap_half_pi(a: np.ndarray | float) -> np.ndarray | float:
    return (a + 0.5 * np.pi) % np.pi - 0.5 * np.pi


def huber_quad(u: np.ndarray, delta: float = 3.5) -> np.ndarray:
    au = np.abs(u)
    return np.where(au <= delta, u * u, 2.0 * delta * au - delta * delta)


def polygon_raster_mask(poly_abs: List[List[float]], x0: float, y1: float, res: float,
                        c_min: int, r_min: int, w_roi: int, h_roi: int) -> np.ndarray:
    """Rasterize a closed 2D polygon in absolute metres onto the cropped ROI grid."""
    pts = np.asarray(poly_abs, dtype=np.float64)
    if len(pts) < 3:
        return np.zeros((h_roi, w_roi), dtype=bool)
    xs = (pts[:, 0] - x0) / res - c_min
    ys = (y1 - pts[:, 1]) / res - r_min
    c0 = max(0, int(math.floor(xs.min())) - 1)
    c1 = min(w_roi - 1, int(math.ceil(xs.max())) + 1)
    r0 = max(0, int(math.floor(ys.min())) - 1)
    r1 = min(h_roi - 1, int(math.ceil(ys.max())) + 1)
    if c1 < c0 or r1 < r0:
        return np.zeros((h_roi, w_roi), dtype=bool)

    cc, rr = np.meshgrid(np.arange(c0, c1 + 1) + 0.5, np.arange(r0, r1 + 1) + 0.5)
    inside = np.zeros(cc.shape, dtype=bool)
    n = len(pts)
    for i in range(n):
        x_a, y_a = xs[i], ys[i]
        x_b, y_b = xs[(i + 1) % n], ys[(i + 1) % n]
        cond = ((y_a > rr) != (y_b > rr)) & (
            cc < (x_b - x_a) * (rr - y_a) / (y_b - y_a + 1e-12) + x_a
        )
        inside ^= cond

    mask = np.zeros((h_roi, w_roi), dtype=bool)
    mask[r0:r1 + 1, c0:c1 + 1] = inside
    return mask


# =============================================================================
# Floor-2 Spatial Field Loader (nav2.u16 + meta.json + places.json + event-map)
# =============================================================================
class Floor2Map:
    def __init__(self) -> None:
        t0 = time.perf_counter()
        self.meta = json.loads((MAP_DIR / "meta.json").read_text(encoding="utf-8"))
        self.places = json.loads((MAP_DIR / "places.json").read_text(encoding="utf-8"))
        self.event_map = json.loads((MAP_DIR / "event-map.json").read_text(encoding="utf-8"))

        g = self.meta["grid"]
        self.x0 = float(g["x0"])
        self.y1 = float(g["y1"])
        self.res = float(g["res"])
        self.inv_res = 1.0 / self.res
        self.cols = int(g["cols"])
        self.rows = int(g["rows"])
        self.center = np.array(self.meta["center"], dtype=np.float64)

        full = np.fromfile(MAP_DIR / "nav2.u16", dtype="<u2").reshape(self.rows, self.cols)
        nz_r, nz_c = np.where(full > 0)
        pad = 8
        self.r_min = int(nz_r.min()) - pad
        self.r_max = int(nz_r.max()) + pad + 1
        self.c_min = int(nz_c.min()) - pad
        self.c_max = int(nz_c.max()) + pad + 1
        self.h_roi = self.r_max - self.r_min
        self.w_roi = self.c_max - self.c_min

        self.grid = full[self.r_min:self.r_max, self.c_min:self.c_max].copy()
        self.passable = self.grid > 0
        self.walkable_cells = int(self.passable.sum())
        self.walkable_area_m2 = float(self.walkable_cells * self.res * self.res)

        # Exhibitor booth soft-obstacle layer (Стенд 9..31 from event-map.json)
        self.booth_mask = np.zeros((self.h_roi, self.w_roi), dtype=bool)
        self.booth_polys_abs: List[np.ndarray] = []
        for b in self.event_map.get("booths", []):
            poly_loc = b.get("polygonLocal", [])
            if len(poly_loc) >= 3:
                poly_abs = [[p[0] + self.center[0], p[1] + self.center[1]] for p in poly_loc]
                self.booth_polys_abs.append(np.asarray(poly_abs, dtype=np.float64))
                self.booth_mask |= polygon_raster_mask(
                    poly_abs, self.x0, self.y1, self.res,
                    self.c_min, self.r_min, self.w_roi, self.h_roi
                )
        self.booth_mask &= self.passable
        self.passable_no_booth = self.passable & (~self.booth_mask)

        # Euclidean Distance Transform (metres) — pure walls & with booths
        self.edt_walls = distance_transform_edt(self.passable) * self.res
        self.edt_with_booths = distance_transform_edt(self.passable_no_booth) * self.res

        # Unit wall-normal fields from EDT gradient (distinguishes side-wall grazes vs head-on walls)
        self.wn_x, self.wn_y = self._compute_wall_normals(self.edt_walls)
        self.wn_x_b, self.wn_y_b = self._compute_wall_normals(self.edt_with_booths)

        # Corridor Structure Tensor (Spec §1.4)
        self.phi_corr, self.c_corr = self._compute_structure_tensor(self.edt_walls, self.passable)
        self.phi_corr_b, self.c_corr_b = self._compute_structure_tensor(
            self.edt_with_booths, self.passable_no_booth
        )

        # 47 Doorways from places.json
        self.doors = self.places.get("doors", [])
        self.door_xy = np.array([[d["x"], d["y"]] for d in self.doors], dtype=np.float64)
        self.door_half_w = np.array([max(0.75, 0.5 * float(d.get("size", 1.5))) for d in self.doors])
        self.door_rooms = [set(int(r) for r in d.get("rooms", [])) for d in self.doors]
        self.door_tree = cKDTree(self.door_xy) if len(self.door_xy) else None

        # 3 Escalators from places.json
        self.escalators = []
        for c_obj in self.places.get("conn", []):
            pos = c_obj.get("pos", {}).get("2")
            if pos:
                self.escalators.append(np.array([float(pos[0]), float(pos[1])], dtype=np.float64))
        self.escalators_xy = np.array(self.escalators) if self.escalators else np.zeros((0, 2))

        # Synthetic realistic indoor geomagnetic anomaly field (0.60 m grid)
        # Calibrated to real GMC Floor-2 measured field stats (mv postmortem §3.5:
        # |B| = 40.2 +- 12.2 uT, dB/1m med = 3.04 uT/m, p90 = 9.20 uT/m;
        # Sirius IGRF-14 baseline B_v0 = 43.1 uT, B_h0 = 23.4 uT)
        self.mag_res = 0.60
        self.mag_bv, self.mag_bh, self.mag_stats = self._build_geomagnetic_map(seed=202702)

        self.init_ms = (time.perf_counter() - t0) * 1000.0

    def _compute_wall_normals(self, edt: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        gx = np.zeros_like(edt, dtype=np.float32)
        gy = np.zeros_like(edt, dtype=np.float32)
        gx[:, 1:-1] = (edt[:, 2:] - edt[:, :-2]) / (2.0 * self.res)
        gy[1:-1, :] = -(edt[2:, :] - edt[:-2, :]) / (2.0 * self.res)
        gn = np.hypot(gx, gy) + 1e-6
        return (gx / gn).astype(np.float32), (gy / gn).astype(np.float32)

    def _compute_structure_tensor(self, edt: np.ndarray, mask: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        gx = np.zeros_like(edt, dtype=np.float32)
        gy = np.zeros_like(edt, dtype=np.float32)
        gx[:, 1:-1] = (edt[:, 2:] - edt[:, :-2]) / (2.0 * self.res)
        gy[1:-1, :] = -(edt[2:, :] - edt[:-2, :]) / (2.0 * self.res)

        sig_cells = 2.4 * self.inv_res  # sigma_T = 2.4 m (8 cells)
        jxx = gaussian_filter(gx * gx, sigma=sig_cells)
        jxy = gaussian_filter(gx * gy, sigma=sig_cells)
        jyy = gaussian_filter(gy * gy, sigma=sig_cells)

        tr = jxx + jyy
        diff = jxx - jyy
        rad = np.sqrt(diff * diff + 4.0 * jxy * jxy)
        lam1 = 0.5 * (tr + rad)
        lam2 = 0.5 * (tr - rad)

        # Major eigenvector angle (normal to walls, in world xy frame: atan2(y, x))
        alpha_maj = 0.5 * np.arctan2(2.0 * jxy, diff)
        # Minor eigenvector (corridor tangent) direction vector in (x, y) is (-sin(a), cos(a))
        # In CW-from-+Y heading convention: theta = atan2(dx, dy) = atan2(-sin(a), cos(a))
        phi_corr = np.mod(np.arctan2(-np.sin(alpha_maj), np.cos(alpha_maj)), np.pi).astype(np.float32)

        coh = (lam1 - lam2) / (lam1 + lam2 + 1e-6)
        # Gate strictly to genuine corridors (D < 2.2 m) with strong directional coherence (> 0.65)
        width_gate = np.exp(-0.5 * (np.maximum(0.0, edt - 1.6) / 1.4) ** 2)
        coh_gate = np.clip((coh - 0.55) / 0.45, 0.0, 1.0)
        c_corr = (coh_gate * width_gate * mask.astype(np.float32)).astype(np.float32)
        return phi_corr, c_corr

    def _build_geomagnetic_map(self, seed: int = 202702) -> Tuple[np.ndarray, np.ndarray, Dict[str, float]]:
        rng = np.random.default_rng(seed)
        h_m = int(math.ceil(self.h_roi * self.res / self.mag_res)) + 2
        w_m = int(math.ceil(self.w_roi * self.res / self.mag_res)) + 2

        def multi_scale_grf(scales_sigmas: List[Tuple[float, float]]) -> np.ndarray:
            field_sum = np.zeros((h_m, w_m), dtype=np.float64)
            for lam_m, target_std in scales_sigmas:
                sig_px = lam_m / self.mag_res
                raw = rng.standard_normal((h_m, w_m))
                sm = gaussian_filter(raw, sigma=sig_px)
                sm -= sm.mean()
                sm /= (sm.std() + 1e-9)
                field_sum += target_std * sm
            return field_sum

        # Multi-scale steel-truss anomaly calibrated to REAL GMC Floor-2 measured stats
        # (mv postmortem §3.5: |B| std ~ 11-12 uT, dB/1m med ~ 2.5-3.0 uT/m)
        bv_anom = multi_scale_grf([(2.6, 5.4), (7.5, 6.2), (19.0, 5.0)])
        bh_anom = multi_scale_grf([(2.6, 4.6), (7.5, 5.3), (19.0, 4.3)])

        # Add localized steel dipole signatures near escalators and structural pillars
        yy, xx = np.mgrid[0:h_m, 0:w_m]
        x_m = self.x0 + (self.c_min + xx * (self.mag_res * self.inv_res)) * self.res
        y_m = self.y1 - (self.r_min + yy * (self.mag_res * self.inv_res)) * self.res
        for esc in self.escalators:
            r2 = (x_m - esc[0]) ** 2 + (y_m - esc[1]) ** 2
            bv_anom += 18.0 * np.exp(-r2 / (2.0 * 4.5 ** 2))
            bh_anom -= 12.0 * np.exp(-r2 / (2.0 * 4.5 ** 2))

        bv = (43.1 + bv_anom).astype(np.float32)
        bh = np.clip(23.4 + bh_anom, 4.0, 85.0).astype(np.float32)

        # Compute statistics on walkable cells
        rr_w, cc_w = np.where(self.passable)
        my = np.clip((rr_w * self.res / self.mag_res).astype(int), 0, h_m - 2)
        mx = np.clip((cc_w * self.res / self.mag_res).astype(int), 0, w_m - 2)
        b_tot = np.hypot(bv[my, mx], bh[my, mx])
        db_x = np.diff(np.hypot(bv, bh), axis=1) / self.mag_res
        db_y = np.diff(np.hypot(bv, bh), axis=0) / self.mag_res
        grad_mag = np.hypot(db_x[:-1, :], db_y[:, :-1])
        my_g = np.clip(my, 0, grad_mag.shape[0] - 1)
        mx_g = np.clip(mx, 0, grad_mag.shape[1] - 1)
        g_walk = grad_mag[my_g, mx_g]
        stats = {
            "B_tot_mean_uT": float(b_tot.mean()),
            "B_tot_std_uT": float(b_tot.std()),
            "B_v_std_uT": float(bv[my, mx].std()),
            "B_h_std_uT": float(bh[my, mx].std()),
            "grad_median_uT_per_m": float(np.median(g_walk)),
            "grad_p90_uT_per_m": float(np.percentile(g_walk, 90)),
        }
        return bv, bh, stats

    # ---- Coordinate conversions ----
    def abs_to_roi_f(self, x: np.ndarray, y: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        fx = (x - self.x0) * self.inv_res - self.c_min
        fy = (self.y1 - y) * self.inv_res - self.r_min
        return fx, fy

    def roi_to_abs(self, r: np.ndarray | int, c: np.ndarray | int) -> Tuple[np.ndarray | float, np.ndarray | float]:
        x = self.x0 + (c + self.c_min + 0.5) * self.res
        y = self.y1 - (r + self.r_min + 0.5) * self.res
        return x, y

    def is_passable_xy(self, x: np.ndarray, y: np.ndarray) -> np.ndarray:
        fx, fy = self.abs_to_roi_f(x, y)
        c = np.floor(fx).astype(np.int32)
        r = np.floor(fy).astype(np.int32)
        inb = (r >= 0) & (r < self.h_roi) & (c >= 0) & (c < self.w_roi)
        out = np.zeros(len(x), dtype=bool)
        out[inb] = self.passable[r[inb], c[inb]]
        return out

    def room_id_xy(self, x: np.ndarray, y: np.ndarray) -> np.ndarray:
        fx, fy = self.abs_to_roi_f(x, y)
        c = np.floor(fx).astype(np.int32)
        r = np.floor(fy).astype(np.int32)
        inb = (r >= 0) & (r < self.h_roi) & (c >= 0) & (c < self.w_roi)
        out = np.zeros(len(x), dtype=np.int32)
        out[inb] = self.grid[r[inb], c[inb]]
        return out

    def sample_mag(self, x: np.ndarray, y: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        """Bilinear interpolation of (B_v, B_h) in uT on the 0.60 m grid."""
        fx = ((x - self.x0) * self.inv_res - self.c_min) * (self.res / self.mag_res)
        fy = ((self.y1 - y) * self.inv_res - self.r_min) * (self.res / self.mag_res)
        h_m, w_m = self.mag_bv.shape
        fx = np.clip(fx, 0.0, w_m - 1.001)
        fy = np.clip(fy, 0.0, h_m - 1.001)
        c0 = np.floor(fx).astype(np.int32)
        r0 = np.floor(fy).astype(np.int32)
        tx = fx - c0
        ty = fy - r0
        w00 = (1.0 - tx) * (1.0 - ty)
        w10 = tx * (1.0 - ty)
        w01 = (1.0 - tx) * ty
        w11 = tx * ty
        bv = (w00 * self.mag_bv[r0, c0] + w10 * self.mag_bv[r0, c0 + 1] +
              w01 * self.mag_bv[r0 + 1, c0] + w11 * self.mag_bv[r0 + 1, c0 + 1])
        bh = (w00 * self.mag_bh[r0, c0] + w10 * self.mag_bh[r0, c0 + 1] +
              w01 * self.mag_bh[r0 + 1, c0] + w11 * self.mag_bh[r0 + 1, c0 + 1])
        return bv, bh

    def snap_to_passable(self, x: float, y: float, avoid_booths: bool = False,
                         min_clearance_m: float = 0.0) -> Tuple[float, float]:
        fx, fy = self.abs_to_roi_f(np.array([x]), np.array([y]))
        c0, r0 = int(math.floor(fx[0])), int(math.floor(fy[0]))
        mask = self.passable_no_booth if avoid_booths else self.passable
        edt = self.edt_with_booths if avoid_booths else self.edt_walls
        if 0 <= r0 < self.h_roi and 0 <= c0 < self.w_roi and mask[r0, c0] and edt[r0, c0] >= min_clearance_m:
            return x, y
        rad = 30
        ra, rb = max(0, r0 - rad), min(self.h_roi, r0 + rad + 1)
        ca, cb = max(0, c0 - rad), min(self.w_roi, c0 + rad + 1)
        sub = mask[ra:rb, ca:cb] & (edt[ra:rb, ca:cb] >= min_clearance_m)
        if not np.any(sub):
            sub = mask[ra:rb, ca:cb]
        rr, cc = np.where(sub)
        if len(rr) == 0:
            return x, y
        rr += ra
        cc += ca
        d2 = (rr - r0) ** 2 + (cc - c0) ** 2
        best = int(np.argmin(d2))
        nx, ny = self.roi_to_abs(int(rr[best]), int(cc[best]))
        return float(nx), float(ny)

    def supercover_passable_vec(self, x0m: np.ndarray, y0m: np.ndarray,
                                x1m: np.ndarray, y1m: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        """
        Exact vectorized 4-connected supercover Amanatides-Woo DDA raycast (Spec §5.1).
        Guarantees zero tunneling across all 1,153 single-cell (0.30 m) walls and
        50 diagonal corner pinches.
        Returns (passable_bool, crossed_booth_bool).
        """
        n = len(x0m)
        fx0, fy0 = self.abs_to_roi_f(x0m, y0m)
        fx1, fy1 = self.abs_to_roi_f(x1m, y1m)

        c = np.floor(fx0).astype(np.int32)
        r = np.floor(fy0).astype(np.int32)
        c_end = np.floor(fx1).astype(np.int32)
        r_end = np.floor(fy1).astype(np.int32)

        inb0 = (r >= 0) & (r < self.h_roi) & (c >= 0) & (c < self.w_roi)
        inb1 = (r_end >= 0) & (r_end < self.h_roi) & (c_end >= 0) & (c_end < self.w_roi)
        ok = np.zeros(n, dtype=bool)
        booth_hit = np.zeros(n, dtype=bool)

        both_in = inb0 & inb1
        if not np.any(both_in):
            return ok, booth_hit
        ok[both_in] = self.passable[r[both_in], c[both_in]] & self.passable[r_end[both_in], c_end[both_in]]
        booth_hit[both_in] = self.booth_mask[r_end[both_in], c_end[both_in]]

        active = ok & ((c != c_end) | (r != r_end))
        if not np.any(active):
            return ok, booth_hit

        dx = fx1 - fx0
        dy = fy1 - fy0
        step_c = np.where(dx >= 0.0, 1, -1).astype(np.int32)
        step_r = np.where(dy >= 0.0, 1, -1).astype(np.int32)

        with np.errstate(divide="ignore", invalid="ignore"):
            t_delta_c = np.where(dx != 0.0, np.abs(1.0 / dx), np.inf)
            t_delta_r = np.where(dy != 0.0, np.abs(1.0 / dy), np.inf)
            t_max_c = np.where(
                dx != 0.0,
                np.where(step_c > 0, (c + 1.0 - fx0), (fx0 - c)) * t_delta_c,
                np.inf,
            )
            t_max_r = np.where(
                dy != 0.0,
                np.where(step_r > 0, (r + 1.0 - fy0), (fy0 - r)) * t_delta_r,
                np.inf,
            )

        # Dynamic exact upper bound on Manhattan grid steps (fixes truncation on long LOS rays)
        max_steps = int(np.max(np.abs(c_end[active] - c[active]) + np.abs(r_end[active] - r[active]))) + 4
        for _ in range(max_steps):
            idx = np.where(active)[0]
            if len(idx) == 0:
                break
            tmc = t_max_c[idx]
            tmr = t_max_r[idx]

            tie = np.abs(tmc - tmr) < 1e-9
            go_c = (~tie) & (tmc < tmr)
            go_r = (~tie) & (~go_c)

            if np.any(tie):
                ti = idx[tie]
                nc = c[ti] + step_c[ti]
                nr = r[ti] + step_r[ti]
                # Corner-pinch guard: BOTH orthogonal bridge cells AND target must be passable
                in_t = (nr >= 0) & (nr < self.h_roi) & (nc >= 0) & (nc < self.w_roi)
                valid = np.zeros(len(ti), dtype=bool)
                if np.any(in_t):
                    v_ti = ti[in_t]
                    v_nc = nc[in_t]
                    v_nr = nr[in_t]
                    valid[in_t] = (
                        self.passable[r[v_ti], v_nc]
                        & self.passable[v_nr, c[v_ti]]
                        & self.passable[v_nr, v_nc]
                    )
                    booth_hit[v_ti] |= self.booth_mask[v_nr, v_nc]
                c[ti] = nc
                r[ti] = nr
                t_max_c[ti] += t_delta_c[ti]
                t_max_r[ti] += t_delta_r[ti]
                fail = ti[~valid]
                ok[fail] = False
                active[fail] = False

            if np.any(go_c):
                gi = idx[go_c]
                nc = c[gi] + step_c[gi]
                in_c = (nc >= 0) & (nc < self.w_roi)
                valid = np.zeros(len(gi), dtype=bool)
                if np.any(in_c):
                    v_gi = gi[in_c]
                    v_nc = nc[in_c]
                    valid[in_c] = self.passable[r[v_gi], v_nc]
                    booth_hit[v_gi] |= self.booth_mask[r[v_gi], v_nc]
                c[gi] = nc
                t_max_c[gi] += t_delta_c[gi]
                fail = gi[~valid]
                ok[fail] = False
                active[fail] = False

            if np.any(go_r):
                gi = idx[go_r]
                nr = r[gi] + step_r[gi]
                in_r = (nr >= 0) & (nr < self.h_roi)
                valid = np.zeros(len(gi), dtype=bool)
                if np.any(in_r):
                    v_gi = gi[in_r]
                    v_nr = nr[in_r]
                    valid[in_r] = self.passable[v_nr, c[v_gi]]
                    booth_hit[v_gi] |= self.booth_mask[v_nr, c[v_gi]]
                r[gi] = nr
                t_max_r[gi] += t_delta_r[gi]
                fail = gi[~valid]
                ok[fail] = False
                active[fail] = False

            done = active & (
                ((c == c_end) & (r == r_end))
                | ((step_c > 0) & (c > c_end)) | ((step_c < 0) & (c < c_end))
                | ((step_r > 0) & (r > r_end)) | ((step_r < 0) & (r < r_end))
            )
            active[done] = False

        if np.any(active):
            ok[active] = False
        return ok, booth_hit

    def supercover_passable_scalar(self, x0m: float, y0m: float, x1m: float, y1m: float,
                                   avoid_booths: bool = False) -> bool:
        ok, bhit = self.supercover_passable_vec(
            np.array([x0m]), np.array([y0m]), np.array([x1m]), np.array([y1m])
        )
        if not bool(ok[0]):
            return False
        if avoid_booths and bool(bhit[0]):
            return False
        return True

    # ---- Wall-clearance-weighted 8-connected A* for realistic ground-truth walks ----
    def astar_path(self, start_abs: Tuple[float, float], goal_abs: Tuple[float, float],
                   avoid_booths: bool = True) -> np.ndarray:
        sx, sy = self.snap_to_passable(start_abs[0], start_abs[1], avoid_booths=avoid_booths, min_clearance_m=0.45)
        gx, gy = self.snap_to_passable(goal_abs[0], goal_abs[1], avoid_booths=avoid_booths, min_clearance_m=0.45)

        fx0, fy0 = self.abs_to_roi_f(np.array([sx, gx]), np.array([sy, gy]))
        sc, sr = int(math.floor(fx0[0])), int(math.floor(fy0[0]))
        gc, gr = int(math.floor(fx0[1])), int(math.floor(fy0[1]))

        mask = self.passable_no_booth if avoid_booths else self.passable
        edt = self.edt_with_booths if avoid_booths else self.edt_walls
        H, W = self.h_roi, self.w_roi

        # Subsample to 2x (0.60 m) for fast clean routing? No, 0.30 m is needed for narrow 0.8m doors!
        # Pure Python heapq A* on ROI takes ~0.12-0.25 s per leg with tight clearance heuristic.
        def idx_of(r: int, c: int) -> int:
            return r * W + c

        start_i = idx_of(sr, sc)
        goal_i = idx_of(gr, gc)
        if start_i == goal_i:
            return np.array([[sx, sy], [gx, gy]], dtype=np.float64)

        g_score = np.full(H * W, np.inf, dtype=np.float64)
        parent = np.full(H * W, -1, dtype=np.int32)
        g_score[start_i] = 0.0
        pq: List[Tuple[float, int]] = [(math.hypot(gr - sr, gc - sc), start_i)]
        nbrs = [(-1, 0, 1.0), (1, 0, 1.0), (0, -1, 1.0), (0, 1, 1.0),
                (-1, -1, 1.41421356), (-1, 1, 1.41421356), (1, -1, 1.41421356), (1, 1, 1.41421356)]

        found = False
        while pq:
            f_cur, u = heapq.heappop(pq)
            if u == goal_i:
                found = True
                break
            ur, uc = divmod(u, W)
            gu = g_score[u]
            if f_cur - math.hypot(gr - ur, gc - uc) > gu + 1e-6:
                continue
            for dr, dc, step_c in nbrs:
                nr, nc = ur + dr, uc + dc
                if not (0 <= nr < H and 0 <= nc < W):
                    continue
                if not mask[nr, nc]:
                    continue
                if dr != 0 and dc != 0:
                    # Corner-pinch guard
                    if not (mask[ur, nc] and mask[nr, uc]):
                        continue
                # Natural human wall clearance preference (~1.1 m away from walls)
                d_wall = edt[nr, nc]
                pen = 0.0
                if d_wall < 1.1:
                    pen = 1.6 * (1.1 - d_wall) ** 2
                ng = gu + step_c + pen
                v = nr * W + nc
                if ng < g_score[v]:
                    g_score[v] = ng
                    parent[v] = u
                    heapq.heappush(pq, (ng + math.hypot(gr - nr, gc - nc), v))

        if not found:
            raise RuntimeError(f"A* failed from {start_abs} to {goal_abs}")

        cells = []
        cur = goal_i
        while cur != -1:
            r, c = divmod(cur, W)
            cells.append((r, c))
            cur = int(parent[cur])
        cells.reverse()
        raw_xy = np.array([self.roi_to_abs(r, c) for r, c in cells], dtype=np.float64)
        return self._smooth_los_path(raw_xy, avoid_booths=avoid_booths)

    def _smooth_los_path(self, pts: np.ndarray, avoid_booths: bool = True) -> np.ndarray:
        """Greedy line-of-sight string pulling + gentle corner rounding, strictly supercover-safe."""
        if len(pts) <= 2:
            return pts
        # Subsample every 2nd cell first, keeping endpoints
        sub = pts[::2]
        if not np.allclose(sub[-1], pts[-1]):
            sub = np.vstack([sub, pts[-1]])
        # String pulling
        pulled = [sub[0]]
        i = 0
        n = len(sub)
        while i < n - 1:
            j = min(n - 1, i + 25)
            while j > i + 1:
                if self.supercover_passable_scalar(
                    pulled[-1][0], pulled[-1][1], sub[j][0], sub[j][1], avoid_booths=avoid_booths
                ):
                    break
                j -= 1
            pulled.append(sub[j])
            i = j
        # Resample to ~0.6 m spacing and apply 2 safe Laplacian smoothing passes
        out = [pulled[0]]
        for a, b in zip(pulled[:-1], pulled[1:]):
            d = float(np.hypot(b[0] - a[0], b[1] - a[1]))
            k = max(1, int(math.ceil(d / 0.60)))
            for s in range(1, k + 1):
                out.append(a + (b - a) * (s / k))
        arr = np.asarray(out, dtype=np.float64)
        for _ in range(2):
            nxt = arr.copy()
            for idx in range(1, len(arr) - 1):
                cand = 0.25 * arr[idx - 1] + 0.50 * arr[idx] + 0.25 * arr[idx + 1]
                if (
                    self.supercover_passable_scalar(nxt[idx - 1][0], nxt[idx - 1][1], cand[0], cand[1], avoid_booths)
                    and self.supercover_passable_scalar(cand[0], cand[1], arr[idx + 1][0], arr[idx + 1][1], avoid_booths)
                ):
                    nxt[idx] = cand
            arr = nxt
        return arr


# =============================================================================
# 5 Realistic 30-Minute Conference Walking Scenarios (~1,800 s, ~1.8-2.2 km)
# =============================================================================
@dataclass
class WalkScenario:
    walk_id: str
    title: str
    description: str
    waypoints: List[Tuple[str, float, float, float]]  # (label, x_abs, y_abs, pause_s)
    gyro_bias_deg_per_min: float
    gyro_rw_deg_per_min_sqrt_min: float
    stride_scale_true: float        # true multiplier (0.85..1.15 -> +-15% mismatch!)
    nio_scale_true: float           # realistic TLIO residual scale mismatch (e.g. +-8..10%)
    init_heading_err_deg: float     # +-35 deg initial heading uncertainty
    n_pose_changes: int
    mag_hard_iron_uT: Tuple[float, float]
    seed: int


def build_five_scenarios() -> List[WalkScenario]:
    """5 diverse 30-minute conference walks over Sirius Floor 2 (all verified walkable coordinates)."""
    # Landmark coordinates (absolute plan metres, from places.json & event-map.json)
    L = {
        "corr_1031_s":   (114.0, 248.0),
        "corr_1031_n":   (115.5, 303.0),
        "foyer_1019":    (84.1, 279.4),
        "hall1_mishen":  (67.5, 250.5),
        "hall2_zima":    (125.8, 46.0),
        "hall3_molek":   (101.2, 283.6),
        "hall4_genom":   (100.3, 299.5),
        "hall5_vektor":  (140.5, 271.9),
        "hall6_ligand":  (68.8, 283.6),
        "hall7_dinam":   (67.5, 267.1),
        "hall8_speak":   (68.8, 299.5),
        "shelter":       (94.0, 254.2),
        "plenary_w":     (186.0, 275.0),
        "plenary_e":     (222.0, 282.0),
        "partnering":    (224.0, 235.0),
        "poster":        (122.0, 224.0),
        "consult":       (68.0, 206.5),
        "coffee":        (119.5, 62.0),
        "entr1":         (148.0, 112.6),
        "info1":         (156.0, 122.0),
        "photo_atrium":  (153.8, 150.1),
        "arc_mid":       (190.0, 182.0),
        "arc_east":      (235.0, 170.0),
        "wc_exhib":      (154.0, 192.0),
        "entr2":         (272.0, 145.0),
        "info2":         (281.5, 170.5),
        "library":       (283.0, 202.3),
        "atom_w":        (310.0, 205.0),
        "atom_e":        (338.0, 212.0),
        "wc_atom":       (342.0, 170.8),
        "booth_aisle_n": (127.0, 196.0),
        "booth_aisle_m": (126.0, 152.0),
        "booth_aisle_s": (124.0, 102.0),
        "photo_north":   (92.8, 236.5),
    }

    def wp(name: str, pause_s: float = 0.0) -> Tuple[str, float, float, float]:
        x, y = L[name]
        return (name, x, y, pause_s)

    return [
        WalkScenario(
            walk_id="W1_Grand_Biotech_Circuit",
            title="Walk 1: Grand Biotech Floor-2 Circuit",
            description="Full venue sweep: NW halls & corridor 1031 -> Poster & Booth Spine -> Hall 2 Zima -> Curved Arc -> Vector & Plenary -> Library & Atom -> Atom WC -> Entrance 2 -> return",
            waypoints=[
                wp("corr_1031_s", 4.0), wp("hall4_genom", 14.0), wp("hall6_ligand", 10.0),
                wp("hall1_mishen", 12.0), wp("poster", 10.0), wp("booth_aisle_n", 12.0),
                wp("booth_aisle_m", 10.0), wp("booth_aisle_s", 12.0), wp("coffee", 14.0),
                wp("hall2_zima", 14.0), wp("entr1", 8.0), wp("photo_atrium", 8.0),
                wp("wc_exhib", 10.0), wp("hall5_vektor", 14.0), wp("plenary_w", 12.0),
                wp("plenary_e", 10.0), wp("partnering", 14.0), wp("library", 14.0),
                wp("atom_w", 8.0), wp("atom_e", 14.0), wp("wc_atom", 10.0),
                wp("entr2", 8.0), wp("arc_east", 0.0), wp("arc_mid", 0.0),
                wp("photo_atrium", 8.0), wp("booth_aisle_m", 10.0), wp("poster", 10.0),
                wp("shelter", 12.0), wp("hall3_molek", 12.0), wp("corr_1031_n", 6.0),
                wp("hall5_vektor", 10.0), wp("wc_exhib", 8.0), wp("info1", 8.0),
            ],
            gyro_bias_deg_per_min=+2.5,
            gyro_rw_deg_per_min_sqrt_min=0.12,
            stride_scale_true=1.15,
            nio_scale_true=1.08,
            init_heading_err_deg=+35.0,
            n_pose_changes=7,
            mag_hard_iron_uT=(+6.5, -4.8),
            seed=101,
        ),
        WalkScenario(
            walk_id="W2_NW_Halls_SharpTurns",
            title="Walk 2: NW Conference Wing & Sharp 90-deg Turns",
            description="Dense session-hopping through Halls 1-8, Corridor 1031, Shelter, Vector, Plenary, Consultations, and Booths with frequent 90-deg doorway turns",
            waypoints=[
                wp("foyer_1019", 4.0), wp("hall1_mishen", 12.0), wp("hall7_dinam", 10.0),
                wp("hall6_ligand", 12.0), wp("hall8_speak", 12.0), wp("hall4_genom", 14.0),
                wp("corr_1031_n", 6.0), wp("hall3_molek", 12.0), wp("shelter", 10.0),
                wp("poster", 12.0), wp("consult", 12.0), wp("booth_aisle_n", 10.0),
                wp("wc_exhib", 10.0), wp("hall5_vektor", 14.0), wp("plenary_w", 12.0),
                wp("partnering", 12.0), wp("plenary_e", 10.0), wp("hall5_vektor", 10.0),
                wp("corr_1031_s", 6.0), wp("hall4_genom", 10.0), wp("hall8_speak", 10.0),
                wp("hall6_ligand", 10.0), wp("hall1_mishen", 10.0), wp("photo_north", 8.0),
                wp("booth_aisle_n", 10.0), wp("booth_aisle_m", 10.0), wp("entr1", 8.0),
                wp("wc_exhib", 10.0), wp("hall5_vektor", 12.0), wp("corr_1031_n", 6.0),
                wp("hall3_molek", 10.0), wp("hall7_dinam", 10.0), wp("poster", 10.0),
                wp("consult", 10.0), wp("booth_aisle_n", 8.0), wp("foyer_1019", 6.0),
            ],
            gyro_bias_deg_per_min=-2.8,
            gyro_rw_deg_per_min_sqrt_min=0.14,
            stride_scale_true=0.85,
            nio_scale_true=0.92,
            init_heading_err_deg=-35.0,
            n_pose_changes=8,
            mag_hard_iron_uT=(-7.2, +5.4),
            seed=202,
        ),
        WalkScenario(
            walk_id="W3_Curved_Gallery_Booths",
            title="Walk 3: Curved Gallery & Exhibition Booths",
            description="Exhibition browsing along Booths 9-31, Hall 2 Zima, Coffee Break, Consultations, Curved Arc Atrium, Partnering, and Entrance 2",
            waypoints=[
                wp("entr1", 4.0), wp("info1", 10.0), wp("photo_atrium", 10.0),
                wp("wc_exhib", 10.0), wp("booth_aisle_n", 14.0), wp("booth_aisle_m", 14.0),
                wp("booth_aisle_s", 14.0), wp("coffee", 16.0), wp("hall2_zima", 14.0),
                wp("booth_aisle_s", 10.0), wp("booth_aisle_m", 12.0), wp("consult", 12.0),
                wp("poster", 12.0), wp("hall1_mishen", 12.0), wp("foyer_1019", 6.0),
                wp("hall5_vektor", 12.0), wp("wc_exhib", 8.0), wp("arc_mid", 0.0),
                wp("arc_east", 0.0), wp("entr2", 10.0), wp("info2", 12.0),
                wp("library", 12.0), wp("partnering", 12.0), wp("arc_mid", 0.0),
                wp("photo_atrium", 10.0), wp("booth_aisle_m", 12.0), wp("booth_aisle_s", 10.0),
                wp("hall2_zima", 12.0), wp("entr1", 10.0), wp("wc_exhib", 8.0),
                wp("booth_aisle_n", 10.0), wp("poster", 10.0),
            ],
            gyro_bias_deg_per_min=+2.1,
            gyro_rw_deg_per_min_sqrt_min=0.11,
            stride_scale_true=1.13,
            nio_scale_true=1.07,
            init_heading_err_deg=+32.0,
            n_pose_changes=7,
            mag_hard_iron_uT=(+4.5, +6.1),
            seed=303,
        ),
        WalkScenario(
            walk_id="W4_Atom_Library_Plenary",
            title="Walk 4: Atom, Library & Plenary East-Wing Loops",
            description="East-wing wide-hall endurance: Library, Hall Atom interior loops, Atom WC 1427 corridor, Entrance 2, Curved Arc, Plenary Hall, and Partnering",
            waypoints=[
                wp("wc_atom", 4.0), wp("entr2", 10.0), wp("info2", 10.0),
                wp("library", 14.0), wp("atom_w", 10.0), wp("atom_e", 14.0),
                wp("wc_atom", 10.0), wp("entr2", 8.0), wp("arc_east", 0.0),
                wp("arc_mid", 0.0), wp("wc_exhib", 10.0), wp("hall5_vektor", 12.0),
                wp("plenary_w", 14.0), wp("plenary_e", 14.0), wp("partnering", 14.0),
                wp("library", 14.0), wp("atom_e", 12.0), wp("wc_atom", 10.0),
                wp("info2", 10.0), wp("arc_east", 0.0), wp("photo_atrium", 10.0),
                wp("entr1", 10.0), wp("booth_aisle_m", 10.0), wp("wc_exhib", 10.0),
                wp("partnering", 12.0), wp("plenary_e", 12.0), wp("library", 12.0),
                wp("atom_w", 10.0), wp("wc_atom", 10.0), wp("entr2", 8.0),
                wp("info2", 10.0), wp("library", 10.0), wp("partnering", 10.0),
            ],
            gyro_bias_deg_per_min=-1.8,
            gyro_rw_deg_per_min_sqrt_min=0.10,
            stride_scale_true=0.86,
            nio_scale_true=0.93,
            init_heading_err_deg=-30.0,
            n_pose_changes=6,
            mag_hard_iron_uT=(-5.8, -6.4),
            seed=404,
        ),
        WalkScenario(
            walk_id="W5_Adversarial_MaxDrift",
            title="Walk 5: Adversarial Max-Drift & Multi-Pose Marathon",
            description="Maximum harshness: +3.0 deg/min gyro drift + RW, +15% stride mismatch, -35 deg init heading, 9 hand->texting->pocket transitions across all wings",
            waypoints=[
                wp("hall2_zima", 4.0), wp("coffee", 12.0), wp("booth_aisle_s", 10.0),
                wp("booth_aisle_m", 12.0), wp("booth_aisle_n", 10.0), wp("poster", 10.0),
                wp("hall7_dinam", 12.0), wp("hall4_genom", 12.0), wp("corr_1031_n", 6.0),
                wp("hall5_vektor", 12.0), wp("plenary_w", 12.0), wp("partnering", 12.0),
                wp("library", 14.0), wp("atom_w", 10.0), wp("atom_e", 12.0),
                wp("wc_atom", 10.0), wp("entr2", 10.0), wp("arc_east", 0.0),
                wp("arc_mid", 0.0), wp("wc_exhib", 10.0), wp("photo_atrium", 8.0),
                wp("entr1", 10.0), wp("booth_aisle_m", 10.0), wp("photo_north", 8.0),
                wp("foyer_1019", 6.0), wp("hall3_molek", 12.0), wp("corr_1031_s", 6.0),
                wp("hall5_vektor", 10.0), wp("wc_exhib", 8.0), wp("partnering", 10.0),
                wp("library", 10.0),
            ],
            gyro_bias_deg_per_min=+3.0,
            gyro_rw_deg_per_min_sqrt_min=0.15,
            stride_scale_true=1.15,
            nio_scale_true=1.09,
            init_heading_err_deg=-35.0,
            n_pose_changes=9,
            mag_hard_iron_uT=(+7.8, -7.1),
            seed=505,
        ),
    ]


# =============================================================================
# Trajectory & Harsh Smartphone Sensor Stream Generator
# =============================================================================
@dataclass
class SimTrace:
    scenario: WalkScenario
    t: np.ndarray                 # (T,) seconds, dt = 0.5 s
    gt_xy: np.ndarray             # (T, 2) absolute metres
    gt_theta: np.ndarray          # (T,) CW from +Y
    is_paused: np.ndarray         # (T,) bool (stationary >= 1.5 s)
    total_dist_m: float
    duration_s: float
    xy0_tap: np.ndarray           # (2,) initial tapped position (+1.0 m noise)
    theta_init_obs: float         # corrupted initial compass heading (+-35 deg)
    true_bg_series: np.ndarray    # (T,) rad/s true gyro bias
    pose_events: List[Tuple[int, str, float]]  # (epoch, pose_name, carry_deg)
    regrip_flag: np.ndarray       # (T,) bool (IMU angular-rate/tilt detector)
    # Naive PDR stream (Algo 1): rigid device yaw + stride mismatch + gyro drift
    naive_ds: np.ndarray          # (T,)
    naive_dpsi: np.ndarray        # (T,)
    # Gravity-Aligned PDR + WalkAxis stream (Algo 2)
    pdr_ds: np.ndarray            # (T,)
    pdr_dpsi: np.ndarray          # (T,)
    # Neural Inertial Odometry TLIO-noise stream (Algo 3 & Algo 4)
    nio_dpar: np.ndarray          # (T,)
    nio_dperp: np.ndarray         # (T,)
    nio_dpsi: np.ndarray          # (T,)
    # ZARU measurements during stationary pauses (observed world-vertical gyro rate)
    zaru_valid: np.ndarray        # (T,) bool
    zaru_omega_z: np.ndarray      # (T,) rad/s
    # Geomagnetic measurements (1 Hz, Algo 4 only): gravity-projected (B_v, B_h) with +-4 uT noise + hard-iron
    mag_valid: np.ndarray         # (T,) bool
    mag_bv_obs: np.ndarray        # (T,) uT
    mag_bh_obs: np.ndarray        # (T,) uT


def generate_30min_trace(fmap: Floor2Map, sc: WalkScenario, target_duration_s: float = 1800.0) -> SimTrace:
    """
    Generate a continuous ~1,800 s (30-min), ~1.8-2.2 km conference walk on Floor 2
    using wall-clearance-weighted A*, then inject harsh smartphone sensor imperfections.
    """
    rng = np.random.default_rng(sc.seed)
    dt = 0.5  # 2 Hz RBPF epoch

    # Build piecewise A* polyline with pause annotations
    poly_pts: List[np.ndarray] = []
    pause_marks: List[Tuple[int, float]] = []  # (index in poly_pts, pause_s)

    wps = sc.waypoints
    cur_pt = (wps[0][1], wps[0][2])
    # First point
    sx, sy = fmap.snap_to_passable(cur_pt[0], cur_pt[1], avoid_booths=True, min_clearance_m=0.5)
    poly_pts.append(np.array([sx, sy], dtype=np.float64))
    if wps[0][3] > 0:
        pause_marks.append((0, wps[0][3]))

    for label, wx, wy, pause_s in wps[1:]:
        leg = fmap.astar_path((poly_pts[-1][0], poly_pts[-1][1]), (wx, wy), avoid_booths=True)
        for p in leg[1:]:
            poly_pts.append(p)
        if pause_s > 0:
            pause_marks.append((len(poly_pts) - 1, pause_s))

    # Sample along polyline at realistic conference speed (~1.18-1.36 m/s, slowing at turns)
    # Adjust base speed slightly so total duration lands tightly around ~1800 s (1750-1850 s)
    pts = np.asarray(poly_pts, dtype=np.float64)
    seg_vecs = np.diff(pts, axis=0)
    seg_lens = np.hypot(seg_vecs[:, 0], seg_vecs[:, 1])
    raw_total_dist = float(seg_lens.sum())
    total_pause_s = sum(p for _, p in pause_marks)
    target_walk_s = max(1200.0, target_duration_s - total_pause_s)
    # Keep walking speed physically realistic in [1.10, 1.38] m/s
    nominal_speed = float(np.clip(raw_total_dist / target_walk_s, 1.12, 1.38))

    pause_dict: Dict[int, float] = {}
    for idx, ps in pause_marks:
        pause_dict[idx] = pause_dict.get(idx, 0.0) + ps

    gt_list: List[np.ndarray] = [pts[0].copy()]
    paused_list: List[bool] = [True]

    if 0 in pause_dict:
        n_p = int(round(pause_dict[0] / dt))
        for _ in range(n_p):
            gt_list.append(pts[0].copy())
            paused_list.append(True)

    # Walk segment-by-segment smoothly at dt = 0.5 s with strict 0.00% wall-crossing guarantee
    seg_idx = 0
    seg_pos = 0.0
    n_segs = len(seg_lens)
    while seg_idx < n_segs and len(gt_list) * dt < target_duration_s + 120.0:
        v_cur = nominal_speed * (1.0 + 0.05 * math.sin(len(gt_list) * 0.03))
        rem = v_cur * dt
        prev_pos = gt_list[-1]
        hit_pause = False
        best_safe_pos = prev_pos.copy()
        best_seg_idx = seg_idx
        best_seg_pos = seg_pos

        while rem > 1e-9 and seg_idx < n_segs:
            avail = seg_lens[seg_idx] - seg_pos
            if rem < avail:
                cand_pos = pts[seg_idx] + ((seg_pos + rem) / max(seg_lens[seg_idx], 1e-9)) * seg_vecs[seg_idx]
                if fmap.supercover_passable_scalar(prev_pos[0], prev_pos[1], cand_pos[0], cand_pos[1], avoid_booths=True):
                    seg_pos += rem
                    best_safe_pos = cand_pos
                    best_seg_idx = seg_idx
                    best_seg_pos = seg_pos
                    rem = 0.0
                else:
                    # Stop cleanly at the corner vertex before turning
                    seg_idx = best_seg_idx
                    seg_pos = best_seg_pos
                    break
            else:
                vtx = pts[seg_idx + 1]
                if not fmap.supercover_passable_scalar(prev_pos[0], prev_pos[1], vtx[0], vtx[1], avoid_booths=True):
                    # Cannot jump directly past a sharp corner in one epoch; stop at last safe vertex
                    seg_idx = best_seg_idx
                    seg_pos = best_seg_pos
                    break
                rem -= avail
                seg_idx += 1
                seg_pos = 0.0
                best_safe_pos = vtx.copy()
                best_seg_idx = seg_idx
                best_seg_pos = 0.0
                if seg_idx in pause_dict and seg_idx < n_segs:
                    gt_list.append(vtx.copy())
                    paused_list.append(False)
                    n_p = int(round(pause_dict[seg_idx] / dt))
                    for _ in range(n_p):
                        gt_list.append(vtx.copy())
                        paused_list.append(True)
                    hit_pause = True
                    break

        if not hit_pause:
            if np.allclose(best_safe_pos, prev_pos) and seg_idx < n_segs:
                # Guarantee forward progress along current safe A* edge
                step_d = min(v_cur * dt, seg_lens[seg_idx] - seg_pos)
                seg_pos += step_d
                if seg_pos >= seg_lens[seg_idx] - 1e-9:
                    seg_idx += 1
                    seg_pos = 0.0
                    best_safe_pos = pts[min(seg_idx, len(pts) - 1)].copy()
                else:
                    best_safe_pos = pts[seg_idx] + (seg_pos / max(seg_lens[seg_idx], 1e-9)) * seg_vecs[seg_idx]
            gt_list.append(best_safe_pos)
            paused_list.append(False)

    # Truncate or finish cleanly near target_duration_s (1800 s = 3601 samples)
    max_samples = int(round(target_duration_s / dt)) + 1
    if len(gt_list) > max_samples:
        gt_list = gt_list[:max_samples]
        paused_list = paused_list[:max_samples]

    gt_xy = np.asarray(gt_list, dtype=np.float64)
    is_paused = np.asarray(paused_list, dtype=bool)
    T = len(gt_xy)
    t = np.arange(T, dtype=np.float64) * dt

    # Compute true step displacements and true CW-from-+Y headings
    dxy = np.zeros((T, 2), dtype=np.float64)
    dxy[1:] = np.diff(gt_xy, axis=0)
    ds_gt = np.hypot(dxy[:, 0], dxy[:, 1])
    total_dist_m = float(ds_gt.sum())

    gt_theta = np.zeros(T, dtype=np.float64)
    moving = ds_gt > 0.05
    first_mov = int(np.argmax(moving)) if np.any(moving) else 1
    cur_th = float(math.atan2(dxy[first_mov, 0], dxy[first_mov, 1]))
    for k in range(T):
        if moving[k]:
            cur_th = float(math.atan2(dxy[k, 0], dxy[k, 1]))
        gt_theta[k] = cur_th
    dtheta_gt = np.zeros(T, dtype=np.float64)
    dtheta_gt[1:] = wrap_pi(np.diff(gt_theta))

    # --- Harsh Smartphone Sensor Impairment Injection ---
    # 1. Initial map tap error (~1.0 m within same passable corridor/room; never snapped across a solid wall!)
    xy0_tap = gt_xy[0].copy()
    for _ in range(40):
        cand = gt_xy[0] + rng.normal(0.0, 0.90, size=2)
        if fmap.supercover_passable_scalar(gt_xy[0, 0], gt_xy[0, 1], float(cand[0]), float(cand[1]), avoid_booths=True):
            xy0_tap = cand
            break
    theta_init_obs = float(wrap_pi(gt_theta[0] + math.radians(sc.init_heading_err_deg)))

    # 2. Uncalibrated gyro drift bias (1.5-3.0 deg/min) + random walk
    bg0_rad_s = math.radians(sc.gyro_bias_deg_per_min) / 60.0
    rw_step_std = (math.radians(sc.gyro_rw_deg_per_min_sqrt_min) / 60.0) * math.sqrt(dt / 60.0)
    true_bg = np.zeros(T, dtype=np.float64)
    true_bg[0] = bg0_rad_s
    for k in range(1, T):
        true_bg[k] = true_bg[k - 1] + rng.normal(0.0, rw_step_std)

    # Gyro angular random walk (realistic consumer smartphone MEMS: 0.14 deg/sqrt(s) -> 0.10 deg per 0.5 s)
    arw_std = math.radians(0.14) * math.sqrt(dt)
    dpsi_base = dtheta_gt + true_bg * dt + rng.normal(0.0, arw_std, size=T)
    dpsi_base[0] = 0.0

    # 3. Phone pose changes (hand -> texting -> pocket -> hand)
    pose_cycle = [
        ("hand", 0.0),
        ("texting", 24.0),
        ("pocket", 68.0),
        ("hand", 0.0),
        ("texting", -26.0),
        ("pocket", -62.0),
        ("hand", 0.0),
        ("pocket", 74.0),
        ("texting", -20.0),
        ("hand", 0.0),
    ]
    pose_epochs = np.linspace(int(T * 0.08), int(T * 0.90), sc.n_pose_changes, dtype=int)
    carry_deg = np.zeros(T, dtype=np.float64)
    # WalkAxis PCA (Algo 2) tracks carry_deg with realistic zero-mean residual offset (+-4..6.5 deg per pose)
    # NIO/TLIO (Algo 3/4) is pose-invariant with smaller (+-1.5..3.5 deg) residual offset.
    pdr_pca_err_deg = np.zeros(T, dtype=np.float64)
    nio_pose_err_deg = np.zeros(T, dtype=np.float64)
    regrip_flag = np.zeros(T, dtype=bool)
    pose_events: List[Tuple[int, str, float]] = []

    for idx_e, ep in enumerate(pose_epochs):
        pname, target_deg = pose_cycle[(idx_e + 1) % len(pose_cycle)]
        carry_deg[ep:] = target_deg
        pose_events.append((int(ep), pname, float(target_deg)))
        # IMU regrip detector triggers for 4 epochs (2.0 s) on high angular-rate / tilt shift
        regrip_flag[ep:min(T, ep + 4)] = True
        if pname == "hand":
            new_pdr_err = float(rng.normal(0.0, 1.2))
            new_nio_err = float(rng.normal(0.0, 0.7))
        elif pname == "texting":
            new_pdr_err = float(rng.choice([-1.0, 1.0]) * rng.uniform(3.0, 5.0))
            new_nio_err = float(rng.choice([-1.0, 1.0]) * rng.uniform(1.5, 2.8))
        else:  # pocket
            new_pdr_err = float(rng.choice([-1.0, 1.0]) * rng.uniform(4.0, 6.5))
            new_nio_err = float(rng.choice([-1.0, 1.0]) * rng.uniform(1.8, 3.5))
        pdr_pca_err_deg[ep:] = new_pdr_err
        nio_pose_err_deg[ep:] = new_nio_err

    # Naive PDR sees RAW phone carry rotation directly (mv's rigid Orientation.yaw bug!)
    dcarry_rad = np.zeros(T, dtype=np.float64)
    dcarry_rad[1:] = np.radians(np.diff(carry_deg))
    naive_dpsi = dpsi_base + dcarry_rad

    # Gravity-aligned WalkAxis PDR sees bounded residual PCA pose-change offsets (non-cumulative step sway
    # is modeled in lateral step noise rather than unphysically integrating white jitter into the gyro!)
    dpdr_pose = np.zeros(T, dtype=np.float64)
    dpdr_pose[1:] = np.radians(np.diff(pdr_pca_err_deg))
    pdr_dpsi = dpsi_base + dpdr_pose + np.where(moving, rng.normal(0.0, math.radians(0.10), size=T), 0.0)

    # Pose-invariant NIO/TLIO sees smaller transient pose-change slip + clean MEMS gyro heading
    dnio_pose = np.zeros(T, dtype=np.float64)
    dnio_pose[1:] = np.radians(np.diff(nio_pose_err_deg))
    nio_dpsi = dpsi_base + dnio_pose + np.where(moving, rng.normal(0.0, math.radians(0.06), size=T), 0.0)

    # 4. Stride length mismatch (+-15% for PDR; realistic TLIO noise & scale profile for NIO)
    # True displacement ds_gt = s_true * ds_raw  =>  ds_raw = ds_gt / s_true + noise
    pdr_ds = np.where(
        is_paused,
        0.0,
        np.maximum(0.0, ds_gt / sc.stride_scale_true + rng.normal(0.0, 0.055, size=T)),
    )
    naive_ds = np.where(
        is_paused,
        # Naive open-loop PDR without ZUPT also gets occasional false steps during fidgeting
        np.where(rng.random(T) < 0.04, 0.45, 0.0),
        pdr_ds,
    )

    # NIO (TLIO-noise profile): tighter 2D displacement noise (sigma_par=0.028m, sigma_perp=0.020m per 0.5s)
    # + realistic TLIO cross-user residual scale error (+-7-9%)
    nio_dpar = np.where(
        is_paused,
        0.0,
        np.maximum(0.0, ds_gt / sc.nio_scale_true + rng.normal(0.0, 0.028, size=T)),
    )
    nio_dperp = np.where(is_paused, 0.0, rng.normal(0.0, 0.020, size=T))

    # 5. ZARU (Zero Angular Rate Update) during stationary pauses >= 1.5 s (3 consecutive paused epochs)
    zaru_valid = np.zeros(T, dtype=bool)
    zaru_omega_z = np.zeros(T, dtype=np.float64)
    zaru_noise_std = math.radians(0.28) / 60.0  # 0.28 deg/min measurement noise per 1.5s stationary window
    consec_still = 0
    for k in range(T):
        if is_paused[k] and not regrip_flag[k]:
            consec_still += 1
            if consec_still >= 3 and (consec_still % 3 == 0):
                zaru_valid[k] = True
                zaru_omega_z[k] = true_bg[k] + rng.normal(0.0, zaru_noise_std)
        else:
            consec_still = 0

    # 6. Geomagnetic field observations (1 Hz = every 2nd epoch) with HARSH +-4.0 uT noise
    #    + unknown hard-iron device bias + 2% transient ferromagnetic spikes (15 uT)
    bv_true, bh_true = fmap.sample_mag(gt_xy[:, 0], gt_xy[:, 1])
    mag_valid = (np.arange(T) % 2 == 0)
    mag_noise_std = 4.0  # harsh +-4 uT noise as specified!
    mag_bv_obs = bv_true + sc.mag_hard_iron_uT[0] + rng.normal(0.0, mag_noise_std, size=T)
    mag_bh_obs = bh_true + sc.mag_hard_iron_uT[1] + rng.normal(0.0, mag_noise_std, size=T)
    # Inject 2% transient ferromagnetic anomalies (laptop/steel cart/MagSafe)
    spikes = rng.random(T) < 0.02
    mag_bv_obs[spikes] += rng.choice([-1.0, 1.0], size=int(spikes.sum())) * rng.uniform(12.0, 20.0, size=int(spikes.sum()))
    mag_bh_obs[spikes] += rng.choice([-1.0, 1.0], size=int(spikes.sum())) * rng.uniform(10.0, 18.0, size=int(spikes.sum()))

    return SimTrace(
        scenario=sc,
        t=t,
        gt_xy=gt_xy,
        gt_theta=gt_theta,
        is_paused=is_paused,
        total_dist_m=total_dist_m,
        duration_s=float(t[-1]),
        xy0_tap=xy0_tap,
        theta_init_obs=theta_init_obs,
        true_bg_series=true_bg,
        pose_events=pose_events,
        regrip_flag=regrip_flag,
        naive_ds=naive_ds,
        naive_dpsi=naive_dpsi,
        pdr_ds=pdr_ds,
        pdr_dpsi=pdr_dpsi,
        nio_dpar=nio_dpar,
        nio_dperp=nio_dperp,
        nio_dpsi=nio_dpsi,
        zaru_valid=zaru_valid,
        zaru_omega_z=zaru_omega_z,
        mag_valid=mag_valid,
        mag_bv_obs=mag_bv_obs,
        mag_bh_obs=mag_bh_obs,
    )


# =============================================================================
# Algorithm 1: Naive Open-Loop PDR (Baseline that breaks after 2-3 min)
# =============================================================================
def run_naive_open_loop_pdr(trace: SimTrace) -> Dict[str, Any]:
    T = len(trace.t)
    est = np.zeros((T, 2), dtype=np.float64)
    est[0] = trace.xy0_tap.copy()
    theta = trace.theta_init_obs
    for k in range(1, T):
        theta = float(wrap_pi(theta + trace.naive_dpsi[k]))
        ds = trace.naive_ds[k]
        est[k, 0] = est[k - 1, 0] + ds * math.sin(theta)
        est[k, 1] = est[k - 1, 1] + ds * math.cos(theta)
    return {"est_xy": est, "elapsed_s": 0.001}


# =============================================================================
# Algorithms 2, 3, 4: Map-Constrained Rao-Blackwellized Particle Filter (RBPF)
# =============================================================================
@dataclass
class RbpfConfig:
    mode_name: str
    use_nio: bool = False
    use_mag: bool = False
    use_zaru: bool = True
    use_booths: bool = True
    n_th_strata: int = 80
    n_sk_strata: int = 10
    n_rep: int = 3
    n_steady: int = 1200
    init_xy_sigma: float = 1.4
    init_theta_sigma_deg: float = 46.0
    uniform_ring_frac: float = 0.25
    # Process noise (per 0.5 s epoch)
    sigma_theta_acq_deg: float = 0.50
    sigma_theta_trk_deg: float = 0.35
    sigma_regrip_deg: float = 6.5
    sigma_par_m: float = 0.045
    sigma_perp_m: float = 0.030
    # Calibration priors & dynamics
    bg_init_std_dpm: float = 2.8
    bg_p_init_dpm: float = 2.0
    bg_q_dpm_sqrt_min: float = 0.16
    sk_min: float = 0.80
    sk_max: float = 1.22
    # Likelihood weights
    wall_kill_ll: float = -18.0
    graze_shift_m: float = 0.42
    graze_pen_ll: float = -2.4
    booth_pen_ll: float = -1.5
    side_hazard_comp: float = 1.4
    door_weight: float = 0.85
    # ZARU
    zaru_r_dpm: float = 0.30
    # Geomagnetic (Algo 4)
    mag_sigma_uT: float = 4.2
    mag_gamma: float = 0.25
    mag_p_init_uT: float = 9.0
    # Resampling & roughening
    neff_frac: float = 0.32
    lw_h: float = 0.10
    jit_xy_m: float = 0.10
    jit_xy_floor_m: float = 0.18
    sig_xy_collapse_m: float = 0.70
    jit_theta_deg: float = 0.45
    sk_jit_floor: float = 0.009
    seed: int = 42


def run_rbpf(
    fmap: Floor2Map,
    trace: SimTrace,
    cfg: RbpfConfig,
) -> Dict[str, Any]:
    """
    Map-Constrained Rao-Blackwellized Particle Filter (Spec §2-§5):
      - Stratified 2D (theta, s_k) acquisition cloud + passable spatial rejection sampling
      - Sampled nonlinear pose (x, y, theta) + stride scale s_k
      - Analytic per-particle scalar KFs for gyro bias b_g and hard-iron mag bias (b_mv, b_mh)
      - Exact 4-connected supercover Amanatides-Woo DDA wall rejection + doorframe slip
      - Side-wall Poisson hazard bias neutralization via EDT wall normals
      - 47 doorway passage anchors + soft exhibitor booth obstacles
      - ZARU gyro bias locking during conference pauses
      - Optional gravity-invariant geomagnetic (B_v, B_h) likelihood with online hard-iron KF
    """
    tic = time.perf_counter()
    rng = np.random.default_rng(cfg.seed)
    T = len(trace.t)
    dt = 0.5

    # Select motion stream (PDR vs NIO)
    if cfg.use_nio:
        dpar_stream = trace.nio_dpar
        dperp_stream = trace.nio_dperp
        dpsi_stream = trace.nio_dpsi
    else:
        dpar_stream = trace.pdr_ds
        dperp_stream = np.zeros(T, dtype=np.float64)
        dpsi_stream = trace.pdr_dpsi

    wn_x = fmap.wn_x_b if cfg.use_booths else fmap.wn_x
    wn_y = fmap.wn_y_b if cfg.use_booths else fmap.wn_y

    # --- 1. Low-Discrepancy Stratified 2D Initialization over (theta, s_k) ---
    n_th = cfg.n_th_strata
    n_sk = cfg.n_sk_strata
    n_rep = cfg.n_rep
    N = n_th * n_sk * n_rep

    n_th_ring = max(8, int(round(n_th * cfg.uniform_ring_frac)))
    n_th_comp = n_th - n_th_ring
    u_c = (np.arange(n_th_comp) + 0.5) / n_th_comp
    th_comp_grid = wrap_pi(
        trace.theta_init_obs + math.radians(cfg.init_theta_sigma_deg) * norm.ppf(np.clip(u_c, 0.01, 0.99))
    )
    th_ring_grid = wrap_pi(np.linspace(-np.pi, np.pi, n_th_ring, endpoint=False))
    th_grid = np.concatenate([th_comp_grid, th_ring_grid])
    sk_grid = np.linspace(cfg.sk_min + 0.01, cfg.sk_max - 0.01, n_sk)

    th_mesh, sk_mesh = np.meshgrid(th_grid, sk_grid, indexing="ij")
    theta = wrap_pi(np.repeat(th_mesh.ravel(), n_rep) + rng.normal(0.0, math.radians(1.2), size=N))
    sk = np.clip(np.repeat(sk_mesh.ravel(), n_rep) + rng.normal(0.0, 0.010, size=N), cfg.sk_min, cfg.sk_max)

    px = np.full(N, trace.xy0_tap[0], dtype=np.float64)
    py = np.full(N, trace.xy0_tap[1], dtype=np.float64)
    for it in range(15):
        need = np.ones(N, dtype=bool) if it == 0 else ((px == trace.xy0_tap[0]) & (py == trace.xy0_tap[1]))
        cnt = int(need.sum())
        if cnt == 0:
            break
        cx = trace.xy0_tap[0] + rng.normal(0.0, cfg.init_xy_sigma, size=cnt)
        cy = trace.xy0_tap[1] + rng.normal(0.0, cfg.init_xy_sigma, size=cnt)
        # Ensure initial draws are line-of-sight passable from xy0_tap (never across a wall!)
        ok, _ = fmap.supercover_passable_vec(
            np.full(cnt, trace.xy0_tap[0]), np.full(cnt, trace.xy0_tap[1]), cx, cy
        )
        idx = np.where(need)[0][ok]
        px[idx] = cx[ok]
        py[idx] = cy[ok]

    # Analytic 1D KFs for gyro bias b_g and magnetometer hard-iron bias (b_mv, b_mh)
    bg_clip = math.radians(8.0) / 60.0
    bg_hat = np.clip(rng.normal(0.0, math.radians(cfg.bg_init_std_dpm) / 60.0, size=N), -bg_clip, bg_clip)
    p_bg = np.full(N, (math.radians(cfg.bg_p_init_dpm) / 60.0) ** 2, dtype=np.float64)

    bmv_hat = np.zeros(N, dtype=np.float64)
    p_bmv = np.full(N, cfg.mag_p_init_uT ** 2, dtype=np.float64)
    bmh_hat = np.zeros(N, dtype=np.float64)
    p_bmh = np.full(N, cfg.mag_p_init_uT ** 2, dtype=np.float64)

    log_w = np.zeros(N, dtype=np.float64)
    w = np.full(N, 1.0 / N, dtype=np.float64)
    prev_room = fmap.room_id_xy(px, py)

    # Precomputed constants
    sig_th_acq = math.radians(cfg.sigma_theta_acq_deg)
    sig_th_trk = math.radians(cfg.sigma_theta_trk_deg)
    sig_rg = math.radians(cfg.sigma_regrip_deg)
    q_bg = ((math.radians(cfg.bg_q_dpm_sqrt_min) / 60.0) ** 2) / 60.0
    p_bg_max = (math.radians(3.5) / 60.0) ** 2
    p_bg_min = (math.radians(0.12) / 60.0) ** 2
    q_bm = (0.14 ** 2) / 60.0
    p_bm_max = 10.0 ** 2
    r_zaru = (math.radians(cfg.zaru_r_dpm) / 60.0) ** 2
    mag_r = cfg.mag_sigma_uT ** 2
    tau_bg_decay = math.exp(-dt / 7200.0)
    a_lw = math.sqrt(1.0 - cfg.lw_h ** 2)

    est_xy = np.zeros((T, 2), dtype=np.float64)
    est_theta = np.zeros(T, dtype=np.float64)
    est_bg_dpm = np.zeros(T, dtype=np.float64)
    est_sk = np.zeros(T, dtype=np.float64)
    est_r_theta = np.zeros(T, dtype=np.float64)
    est_xy[0] = trace.xy0_tap.copy()
    est_theta[0] = trace.theta_init_obs
    est_sk[0] = 1.0

    wall_escape_events = 0
    wall_cross_ui = 0
    resamples = 0
    steady_streak = 0
    in_steady = False
    r_th = 0.5
    prev_regrip = False
    disp_xy = trace.xy0_tap.copy()

    def normalize_weights(lw: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
        m = float(np.max(lw))
        if not np.isfinite(m):
            return np.zeros_like(lw), np.full(len(lw), 1.0 / len(lw))
        lw_shift = lw - m
        ww = np.exp(np.maximum(lw_shift, -700.0))
        s = float(ww.sum())
        if s <= 1e-300 or not np.isfinite(s):
            return np.zeros_like(lw), np.full(len(lw), 1.0 / len(lw))
        ww /= s
        return lw_shift - math.log(s), ww

    def systematic_resample(ww: np.ndarray, target_n: int) -> np.ndarray:
        cdf = np.cumsum(ww)
        cdf[-1] = 1.0
        u0 = rng.random() / target_n
        pts = u0 + np.arange(target_n, dtype=np.float64) / target_n
        return np.minimum(np.searchsorted(cdf, pts), len(ww) - 1)

    for k in range(1, T):
        dpar_raw = float(dpar_stream[k])
        dperp_raw = float(dperp_stream[k])
        dpsi_raw = float(dpsi_stream[k])
        regrip = bool(trace.regrip_flag[k])
        regrip_onset = regrip and (not prev_regrip)
        prev_regrip = regrip
        is_moving = (abs(dpar_raw) > 0.04) or (abs(dperp_raw) > 0.04)

        # --- Step 1: Marginalized Nonlinear Pose Propagation ---
        if is_moving:
            base_s = sig_th_trk if in_steady else sig_th_acq
            if regrip_onset:
                s_th_cur = sig_rg
            elif regrip:
                s_th_cur = math.hypot(base_s, 0.35 * sig_rg)
            else:
                s_th_cur = base_s

            tot_th_std = np.sqrt(s_th_cur ** 2 + p_bg * (dt * dt))
            dtheta = dpsi_raw - bg_hat * dt + rng.normal(0.0, 1.0, size=N) * tot_th_std
            th_mid = theta + 0.5 * dtheta
            theta_new = wrap_pi(theta + dtheta)

            # Multiplicative step noise proportional to s_k (neutralizes short-step survival bias)
            dpar_i = np.maximum(0.0, sk * (dpar_raw + rng.normal(0.0, cfg.sigma_par_m, size=N)))
            dperp_i = sk * (dperp_raw + rng.normal(0.0, cfg.sigma_perp_m, size=N))

            s_m = np.sin(th_mid)
            c_m = np.cos(th_mid)
            nx = px + dpar_i * s_m + dperp_i * c_m
            ny = py + dpar_i * c_m - dperp_i * s_m

            # --- Step 2: Exact Supercover Wall Rejection + Soft Doorframe Slip ---
            alive, hit_booth = fmap.supercover_passable_vec(px, py, nx, ny)
            grazed = np.zeros(N, dtype=bool)
            dead = ~alive
            if np.any(dead) and cfg.graze_shift_m > 0.0:
                for shift_m in (cfg.graze_shift_m, -cfg.graze_shift_m):
                    sd = np.where(dead)[0]
                    if len(sd) == 0:
                        break
                    tx = nx[sd] + shift_m * c_m[sd]
                    ty = ny[sd] - shift_m * s_m[sd]
                    ok_s, bh_s = fmap.supercover_passable_vec(px[sd], py[sd], tx, ty)
                    if np.any(ok_s):
                        gi = sd[ok_s]
                        nx[gi] = tx[ok_s]
                        ny[gi] = ty[ok_s]
                        alive[gi] = True
                        grazed[gi] = True
                        hit_booth[gi] = bh_s[ok_s]
                        dead[gi] = False

            n_alive = int(alive.sum())
            min_alive = max(25, int(0.03 * N))
            if n_alive < min_alive:
                wall_escape_events += 1
                # First try wider lateral doorway alignment shifts, preserving gyro heading!
                for shift_m in (0.85, -0.85, 1.40, -1.40):
                    sd = np.where(dead)[0]
                    if len(sd) == 0:
                        break
                    tx = nx[sd] + shift_m * c_m[sd]
                    ty = ny[sd] - shift_m * s_m[sd]
                    ok_s, bh_s = fmap.supercover_passable_vec(px[sd], py[sd], tx, ty)
                    if np.any(ok_s):
                        gi = sd[ok_s]
                        nx[gi] = tx[ok_s]
                        ny[gi] = ty[ok_s]
                        alive[gi] = True
                        hit_booth[gi] = bh_s[ok_s]
                        log_w[gi] -= 3.8
                        dead[gi] = False
                # Fallback position-only angular slide if still trapped (gyro theta untouched)
                if int(alive.sum()) < min_alive:
                    for defl_deg in (20.0, -20.0, 42.0, -42.0, 68.0, -68.0):
                        sd = np.where(dead)[0]
                        if len(sd) == 0:
                            break
                        a_rad = math.radians(defl_deg)
                        thm_d = th_mid[sd] + a_rad
                        tx = px[sd] + dpar_i[sd] * np.sin(thm_d) + dperp_i[sd] * np.cos(thm_d)
                        ty = py[sd] + dpar_i[sd] * np.cos(thm_d) - dperp_i[sd] * np.sin(thm_d)
                        ok_d, bh_d = fmap.supercover_passable_vec(px[sd], py[sd], tx, ty)
                        if np.any(ok_d):
                            gi = sd[ok_d]
                            nx[gi] = tx[ok_d]
                            ny[gi] = ty[ok_d]
                            alive[gi] = True
                            hit_booth[gi] = bh_d[ok_d]
                            log_w[gi] -= 4.2
                            dead[gi] = False

            # Side-wall Poisson hazard bias neutralization (ZERO-Mag only):
            # Compensates linear-in-sk attrition from walls parallel to walking direction
            if (not cfg.use_mag) and cfg.side_hazard_comp > 0.0 and np.any(~alive) and n_alive > 50:
                dead_ids = np.where(~alive)[0]
                fx_d, fy_d = fmap.abs_to_roi_f(px[dead_ids], py[dead_ids])
                cd = np.clip(np.floor(fx_d).astype(np.int32), 0, fmap.w_roi - 1)
                rd = np.clip(np.floor(fy_d).astype(np.int32), 0, fmap.h_roi - 1)
                cos_inc = np.abs(s_m[dead_ids] * wn_x[rd, cd] + c_m[dead_ids] * wn_y[rd, cd])
                side_frac = float(np.sum(cos_inc < 0.45)) / N
                if side_frac > 0.01:
                    sk_mc = float(np.mean(sk[alive]))
                    log_w[alive] += min(0.8, cfg.side_hazard_comp * side_frac) * (sk[alive] - sk_mc) / max(sk_mc, 0.5)

            # Apply accepted positions & weights
            px = np.where(alive, nx, px)
            py = np.where(alive, ny, py)
            theta = np.where(alive, theta_new, theta)
            log_w = np.where(alive, log_w, log_w + cfg.wall_kill_ll)
            log_w = np.where(grazed, log_w + cfg.graze_pen_ll, log_w)

            if cfg.use_booths:
                b_pen = alive & hit_booth
                if np.any(b_pen):
                    log_w[b_pen] += cfg.booth_pen_ll

            # --- Step 3: 47-Doorway Passage Anchor (Spec §5.3) ---
            fx_cur, fy_cur = fmap.abs_to_roi_f(px, py)
            cc_i = np.clip(np.floor(fx_cur).astype(np.int32), 0, fmap.w_roi - 1)
            rr_i = np.clip(np.floor(fy_cur).astype(np.int32), 0, fmap.h_roi - 1)
            cur_room = fmap.grid[rr_i, cc_i].astype(np.int32)
            crossed = alive & (cur_room > 0) & (prev_room > 0) & (cur_room != prev_room)
            if np.any(crossed) and fmap.door_tree is not None:
                c_idx = np.where(crossed)[0]
                pts_c = np.column_stack((px[c_idx], py[c_idx]))
                dists, d_nn = fmap.door_tree.query(pts_c)
                hw = fmap.door_half_w[d_nn]
                ll_door = (
                    cfg.door_weight * np.exp(-0.5 * (dists / (hw + 0.65)) ** 2)
                    - 0.5 * (np.maximum(0.0, dists - (hw + 0.40)) / 1.4) ** 2
                )
                log_w[c_idx] += ll_door
            prev_room = np.where(alive & (cur_room > 0), cur_room, prev_room)

        # --- Step 4: Linear Calibration Time Prediction ---
        bg_hat *= tau_bg_decay
        p_bg = np.minimum(p_bg_max, (tau_bg_decay ** 2) * p_bg + q_bg * dt)
        if cfg.use_mag:
            p_bmv = np.minimum(p_bm_max, p_bmv + q_bm * dt)
            p_bmh = np.minimum(p_bm_max, p_bmh + q_bm * dt)

        # --- Step 5: ZARU Gyro Bias Lock During Conference Pauses ---
        if cfg.use_zaru and bool(trace.zaru_valid[k]):
            oz = float(trace.zaru_omega_z[k])
            sz = p_bg + r_zaru
            innov_z = oz - bg_hat
            log_w += -0.25 * ((innov_z * innov_z) / sz + np.log(sz))
            kz = p_bg / sz
            bg_hat = np.clip(bg_hat + kz * innov_z, -bg_clip, bg_clip)
            p_bg = np.maximum(p_bg_min, (1.0 - kz) * p_bg)

        # --- Step 6: Orientation-Invariant Geomagnetic Field Likelihood (Algo 4, 1 Hz) ---
        if cfg.use_mag and bool(trace.mag_valid[k]):
            bv_map, bh_map = fmap.sample_mag(px, py)
            bv_obs = float(trace.mag_bv_obs[k])
            bh_obs = float(trace.mag_bh_obs[k])

            sv = p_bmv + mag_r
            sh = p_bmh + mag_r
            rv = bv_obs - bv_map - bmv_hat
            rh = bh_obs - bh_map - bmh_hat
            uv = rv / np.sqrt(sv)
            uh = rh / np.sqrt(sh)

            log_w += -0.5 * cfg.mag_gamma * (
                huber_quad(uv, 3.2) + huber_quad(uh, 3.2) + np.log(sv * sh)
            )
            ok_v = np.abs(uv) <= 3.2
            if np.any(ok_v):
                kv = p_bmv[ok_v] / sv[ok_v]
                bmv_hat[ok_v] = np.clip(bmv_hat[ok_v] + kv * rv[ok_v], -20.0, 20.0)
                p_bmv[ok_v] = np.maximum(0.25, (1.0 - kv) * p_bmv[ok_v])
            ok_h = np.abs(uh) <= 3.2
            if np.any(ok_h):
                kh = p_bmh[ok_h] / sh[ok_h]
                bmh_hat[ok_h] = np.clip(bmh_hat[ok_h] + kh * rh[ok_h], -20.0, 20.0)
                p_bmh[ok_h] = np.maximum(0.25, (1.0 - kh) * p_bmh[ok_h])

        # --- Step 7: Normalize, Mode-Safe Estimate & Adaptive Resampling ---
        log_w, w = normalize_weights(log_w)

        mx = float(np.dot(w, px))
        my = float(np.dot(w, py))
        for _ in range(3):
            d2 = (px - mx) ** 2 + (py - my) ** 2
            mw = w * np.exp(-0.5 * d2 / (4.5 ** 2))
            smw = float(mw.sum())
            if smw > 1e-12:
                mx = float(np.dot(mw, px) / smw)
                my = float(np.dot(mw, py) / smw)

        cand_xy = np.array([mx, my], dtype=np.float64)
        if not fmap.is_passable_xy(np.array([mx]), np.array([my]))[0]:
            sx, sy = fmap.snap_to_passable(mx, my, avoid_booths=False)
            cand_xy = np.array([sx, sy], dtype=np.float64)
        if not fmap.supercover_passable_scalar(disp_xy[0], disp_xy[1], cand_xy[0], cand_xy[1]):
            wall_cross_ui += 1
        disp_xy = cand_xy

        sin_m = float(np.dot(w, np.sin(theta)))
        cos_m = float(np.dot(w, np.cos(theta)))
        r_th = math.hypot(sin_m, cos_m)
        est_xy[k] = disp_xy
        est_theta[k] = math.atan2(sin_m, cos_m)
        est_bg_dpm[k] = math.degrees(float(np.dot(w, bg_hat))) * 60.0
        est_sk[k] = float(np.dot(w, sk))
        est_r_theta[k] = r_th

        # Systematic resampling with Liu-West shrinkage + anti-collapse spread floor
        neff = 1.0 / max(float(np.dot(w, w)), 1e-12)
        if neff < cfg.neff_frac * N:
            resamples += 1
            bg_m = float(np.dot(w, bg_hat))
            bg_s = math.sqrt(max(1e-14, float(np.dot(w, (bg_hat - bg_m) ** 2))))
            sk_m = float(np.dot(w, sk))
            sk_s = math.sqrt(max(1e-8, float(np.dot(w, (sk - sk_m) ** 2))))
            sig_xy = math.sqrt(float(np.dot(w, (px - mx) ** 2 + (py - my) ** 2)))

            if (not in_steady) and r_th > 0.88 and sig_xy < 3.2:
                steady_streak += 1
                if steady_streak >= 10:
                    in_steady = True
                    target_n = cfg.n_steady
                else:
                    target_n = N
            else:
                target_n = N

            idx = systematic_resample(w, target_n)
            px = px[idx].copy()
            py = py[idx].copy()
            theta = theta[idx].copy()
            sk = sk[idx].copy()
            bg_hat = bg_hat[idx].copy()
            p_bg = p_bg[idx].copy()
            bmv_hat = bmv_hat[idx].copy()
            p_bmv = p_bmv[idx].copy()
            bmh_hat = bmh_hat[idx].copy()
            p_bmh = p_bmh[idx].copy()
            prev_room = prev_room[idx].copy()
            N = target_n

            # Liu-West zero-inflation shrinkage on (b_g, s_k)
            bg_hat = np.clip(
                a_lw * bg_hat + (1.0 - a_lw) * bg_m + rng.normal(0.0, cfg.lw_h * bg_s, size=N),
                -bg_clip, bg_clip,
            )
            sk_jit = max(cfg.lw_h * sk_s, cfg.sk_jit_floor)
            sk = np.clip(
                a_lw * sk + (1.0 - a_lw) * sk_m + rng.normal(0.0, sk_jit, size=N),
                cfg.sk_min, cfg.sk_max,
            )

            # Wall-safe pose roughening with anti-collapse spread floor
            if is_moving:
                xy_j = cfg.jit_xy_floor_m if sig_xy < cfg.sig_xy_collapse_m else cfg.jit_xy_m
                jx = px + rng.normal(0.0, xy_j, size=N)
                jy = py + rng.normal(0.0, xy_j, size=N)
                jok = fmap.is_passable_xy(jx, jy)
                px = np.where(jok, jx, px)
                py = np.where(jok, jy, py)
                theta = wrap_pi(theta + rng.normal(0.0, math.radians(cfg.jit_theta_deg), size=N))

            log_w = np.zeros(N, dtype=np.float64)
            w = np.full(N, 1.0 / N, dtype=np.float64)

    elapsed = time.perf_counter() - tic
    return {
        "est_xy": est_xy,
        "est_theta": est_theta,
        "est_bg_dpm": est_bg_dpm,
        "est_sk": est_sk,
        "est_r_theta": est_r_theta,
        "wall_escape_events": wall_escape_events,
        "wall_cross_ui": wall_cross_ui,
        "resamples": resamples,
        "elapsed_s": elapsed,
        "ms_per_epoch": (elapsed / max(T - 1, 1)) * 1000.0,
    }


# =============================================================================
# Real Recorded S24 Ultra Floor-2 Trace Validation (Read-Only from /Desktop/mv)
# =============================================================================
def _mv_yaw(q: np.ndarray) -> np.ndarray:
    x, y, z, w = q.T
    return np.arctan2(2 * (x * y - z * w) - 2 * (x * z + y * w), 1 - 2 * (x * x + z * z) - 2 * (y * z - x * w))


def _mv_prev(t: np.ndarray, st: np.ndarray, v: np.ndarray) -> np.ndarray:
    i = np.clip(np.searchsorted(st, t, side="right") - 1, 0, len(st) - 1)
    return v[i]


def run_rbpf_2d_vec_real(
    fmap: Floor2Map,
    xy0_tap: np.ndarray,
    disp_2d: np.ndarray,
    sigma_xy_step: float = 0.045,
    sigma_off_deg: float = 0.35,
    sk_lo: float = 0.88,
    sk_hi: float = 1.12,
    init_off_std_deg: float = 42.0,
    ring_frac: float = 0.25,
    seed: int = 701,
) -> np.ndarray:
    """
    Exact 2D-displacement-vector Wall-Constrained RBPF for real recorded S24 Ultra traces
    (`pdr_disp` or pretrained `eqnio_o2` `(dx, dy)` in mv's raw r0-compass frame).
    Rotates the real 2D velocity vector directly by each particle's heading offset `off_i`
    (zero noisy atan2 differentiation!) with ZERO Wi-Fi, ZERO Mag, and ZERO oracle heading!
    """
    rng = np.random.default_rng(seed)
    T = len(disp_2d)
    dt = 0.5
    n_th, n_sk, n_rep = 90, 7, 3
    N = n_th * n_sk * n_rep

    n_ring = int(round(n_th * ring_frac))
    n_comp = n_th - n_ring
    u_c = (np.arange(n_comp) + 0.5) / n_comp
    off_comp = wrap_pi(math.radians(init_off_std_deg) * norm.ppf(np.clip(u_c, 0.01, 0.99)))
    off_ring = wrap_pi(np.linspace(-np.pi, np.pi, n_ring, endpoint=False))
    off_grid = np.concatenate([off_comp, off_ring])
    sk_grid = np.linspace(sk_lo + 0.01, sk_hi - 0.01, n_sk)

    OM, SM = np.meshgrid(off_grid, sk_grid, indexing="ij")
    off = wrap_pi(np.repeat(OM.ravel(), n_rep) + rng.normal(0.0, math.radians(1.2), N))
    sk = np.clip(np.repeat(SM.ravel(), n_rep) + rng.normal(0.0, 0.008, N), sk_lo, sk_hi)
    bg = rng.normal(0.0, math.radians(1.0) / 60.0, N)

    px = np.full(N, xy0_tap[0], dtype=np.float64)
    py = np.full(N, xy0_tap[1], dtype=np.float64)
    for it in range(12):
        need = np.ones(N, dtype=bool) if it == 0 else ((px == xy0_tap[0]) & (py == xy0_tap[1]))
        cnt = int(need.sum())
        if cnt == 0:
            break
        cx = xy0_tap[0] + rng.normal(0.0, 1.0, cnt)
        cy = xy0_tap[1] + rng.normal(0.0, 1.0, cnt)
        ok, _ = fmap.supercover_passable_vec(np.full(cnt, xy0_tap[0]), np.full(cnt, xy0_tap[1]), cx, cy)
        idx = np.where(need)[0][ok]
        px[idx] = cx[ok]
        py[idx] = cy[ok]

    log_w = np.zeros(N, dtype=np.float64)
    w = np.full(N, 1.0 / N, dtype=np.float64)
    est_xy = np.zeros((T, 2), dtype=np.float64)
    est_xy[0] = xy0_tap.copy()
    sig_off = math.radians(sigma_off_deg)
    a_lw = math.sqrt(1.0 - 0.10 ** 2)

    for k in range(1, T):
        vx, vy = float(disp_2d[k, 0]), float(disp_2d[k, 1])
        ds = math.hypot(vx, vy)
        if ds > 0.04:
            off = wrap_pi(off - bg * dt + rng.normal(0.0, sig_off, N))
            co, so = np.cos(off), np.sin(off)
            # Heading-offset CW rotation matching mv's heading_rotate(v, ang)
            rx = sk * (vx * co + vy * so) + rng.normal(0.0, sigma_xy_step, N)
            ry = sk * (-vx * so + vy * co) + rng.normal(0.0, sigma_xy_step, N)
            nx = px + rx
            ny = py + ry

            alive, _ = fmap.supercover_passable_vec(px, py, nx, ny)
            grazed = np.zeros(N, dtype=bool)
            dead = ~alive
            if np.any(dead):
                # Lateral perpendicular vector to motion
                mag_r = np.hypot(rx, ry) + 1e-6
                perp_x = ry / mag_r
                perp_y = -rx / mag_r
                for shift_m in (0.45, -0.45):
                    sd = np.where(dead)[0]
                    if len(sd) == 0:
                        break
                    tx = nx[sd] + shift_m * perp_x[sd]
                    ty = ny[sd] + shift_m * perp_y[sd]
                    ok_s, _ = fmap.supercover_passable_vec(px[sd], py[sd], tx, ty)
                    if np.any(ok_s):
                        gi = sd[ok_s]
                        nx[gi] = tx[ok_s]
                        ny[gi] = ty[ok_s]
                        alive[gi] = True
                        grazed[gi] = True
                        dead[gi] = False

            if int(alive.sum()) < max(25, int(0.03 * N)):
                for defl in (22, -22, 45, -45, 70, -70):
                    sd = np.where(dead)[0]
                    if len(sd) == 0:
                        break
                    ar = math.radians(defl)
                    ca, sa = math.cos(ar), math.sin(ar)
                    tx = px[sd] + rx[sd] * ca + ry[sd] * sa
                    ty = py[sd] - rx[sd] * sa + ry[sd] * ca
                    ok_d, _ = fmap.supercover_passable_vec(px[sd], py[sd], tx, ty)
                    if np.any(ok_d):
                        gi = sd[ok_d]
                        nx[gi] = tx[ok_d]
                        ny[gi] = ty[ok_d]
                        alive[gi] = True
                        log_w[gi] -= 4.0
                        dead[gi] = False

            px = np.where(alive, nx, px)
            py = np.where(alive, ny, py)
            log_w = np.where(alive, log_w, log_w - 18.0)
            log_w = np.where(grazed, log_w - 2.4, log_w)

        lw_s = log_w - float(np.max(log_w))
        w = np.exp(np.maximum(lw_s, -700.0))
        sw = float(w.sum())
        w = w / sw if sw > 1e-300 else np.full(N, 1.0 / N)
        log_w = lw_s - math.log(max(sw, 1e-300))

        mx, my = float(np.dot(w, px)), float(np.dot(w, py))
        for _ in range(3):
            mw = w * np.exp(-0.5 * ((px - mx) ** 2 + (py - my) ** 2) / (4.5 ** 2))
            smw = float(mw.sum())
            if smw > 1e-12:
                mx, my = float(np.dot(mw, px) / smw), float(np.dot(mw, py) / smw)
        est_xy[k] = [mx, my]

        neff = 1.0 / max(float(np.dot(w, w)), 1e-12)
        if neff < 0.35 * N:
            sk_m = float(np.dot(w, sk))
            sk_s = math.sqrt(max(1e-8, float(np.dot(w, (sk - sk_m) ** 2))))
            bg_m = float(np.dot(w, bg))
            bg_s = math.sqrt(max(1e-14, float(np.dot(w, (bg - bg_m) ** 2))))
            cdf = np.cumsum(w)
            cdf[-1] = 1.0
            idx = np.minimum(np.searchsorted(cdf, (rng.random() + np.arange(N)) / N), N - 1)
            px, py, off, sk, bg = px[idx].copy(), py[idx].copy(), off[idx].copy(), sk[idx].copy(), bg[idx].copy()
            sk = np.clip(a_lw * sk + (1 - a_lw) * sk_m + rng.normal(0, max(0.10 * sk_s, 0.006), N), sk_lo, sk_hi)
            bg = np.clip(a_lw * bg + (1 - a_lw) * bg_m + rng.normal(0, 0.10 * bg_s, N), -math.radians(3.0)/60.0, math.radians(3.0)/60.0)
            if ds > 0.04:
                jx = px + rng.normal(0.0, 0.10, N)
                jy = py + rng.normal(0.0, 0.10, N)
                jok = fmap.is_passable_xy(jx, jy)
                px = np.where(jok, jx, px)
                py = np.where(jok, jy, py)
                off = wrap_pi(off + rng.normal(0.0, math.radians(0.45), N))
            log_w = np.zeros(N, dtype=np.float64)
            w = np.full(N, 1.0 / N, dtype=np.float64)
    return est_xy


def run_real_mv_floor2_validation(fmap: Floor2Map) -> Dict[str, Any]:
    """
    Validate our Wall-Constrained RBPF directly on REAL recorded Samsung S24 Ultra
    Floor-2 walks in `/Users/nikitasyzdykov/Desktop/mv` (STRICTLY READ-ONLY!) whose
    coordinates fall inside our sanitized `nav2.u16`.
    Uses the ACTUAL corrupted raw Android `r0` compass heading (NO oracle heading!)
    and ZERO Wi-Fi, ZERO Mag!
    """
    if not MV_CACHE_DIR.exists():
        return {"available": False, "reason": "mv cache directory not found"}

    segments = [
        ("gmc_10", 0, 47,    "GMC-10 seg A: Gallery -> NW Corridor 1031"),
        ("gmc_10", 139, 174, "GMC-10 seg B: West Gallery -> Entrance 1"),
        ("gmc_20", 0, 25,    "GMC-20: NW Foyer 1019 & Shelter 1251"),
        ("gmc_09", 77, 107,  "GMC-09: Atom WC 1427 -> Library/Partnering"),
        ("gmc_11", 2, 24,    "GMC-11: Curved Arc Atrium (West -> East)"),
        ("gmc_12", 12, 31,   "GMC-12: Curved Arc Atrium (Center -> East)"),
        ("gmc_05", 0, 24,    "GMC-05: West Gallery Spine (-68 deg compass err!)"),
    ]

    results = []
    all_errs: Dict[str, List[np.ndarray]] = {
        "naive_pdr": [],
        "naive_eqnio": [],
        "rbpf_real_pdr": [],
        "rbpf_real_eqnio": [],
    }

    for seg_idx, (part_name, s0, e0, desc) in enumerate(segments):
        npz_path = MV_CACHE_DIR / f"{part_name}.npz"
        pred_path = MV_CACHE_DIR / f"{part_name}_eqnio_o2.pred.npz"
        if not (npz_path.exists() and pred_path.exists()):
            continue

        d = np.load(npz_path, allow_pickle=True)
        p = np.load(pred_path, allow_pickle=True)
        mk = d["mark"].reshape(-1, 3)
        mt = d["mark_t"]
        t0, t1 = float(mt[s0]), float(mt[e0 - 1])
        dt = 0.5
        ts = np.arange(t0, t1 + 1e-6, dt)
        T = len(ts)
        if T < 30:
            continue

        gt_x = np.interp(ts, mt[s0:e0], mk[s0:e0, 1])
        gt_y = np.interp(ts, mt[s0:e0], mk[s0:e0, 2])
        gt_xy = np.column_stack((gt_x, gt_y))
        dist_m = float(np.sum(np.hypot(np.diff(gt_x), np.diff(gt_y))))

        # Real recorded raw initial compass alignment (exact mv convention: -81 deg)
        q0 = _mv_prev(np.array([t0]), d["q_t"], d["q"])
        r0 = _mv_prev(np.array([t0]), d["r_t"], d["r"])
        delta0 = float(_mv_yaw(r0)[0] - _mv_yaw(q0)[0]) + math.radians(-81.0)

        # Real recorded steps -> 2D PDR increments
        st = d["step"]
        st_m = (st[:, 0] >= t0) & (st[:, 0] <= t1)
        st_sel = st[st_m]
        qs = _mv_prev(st_sel[:, 0], d["q_t"], d["q"])
        ang_s = _mv_yaw(qs) + delta0
        bins = np.searchsorted(ts, st_sel[:, 0], side="left")
        valid_b = bins < T
        pdr_disp = np.zeros((T, 2), dtype=np.float64)
        if np.any(valid_b):
            mot = np.column_stack((np.sin(ang_s[valid_b]), np.cos(ang_s[valid_b]))) * 0.58
            np.add.at(pdr_disp, bins[valid_b], mot)
        pdr_disp[0] = 0.0

        # Real pretrained EqNIO O(2) 2D displacement increments
        pt, pv = p["t"], p["v"]
        vx = np.interp(ts, pt, pv[:, 0])
        vy = np.interp(ts, pt, pv[:, 1])
        eq_disp = np.column_stack((vx, vy)) * dt
        eq_disp[0] = 0.0

        # 1. Naive open-loop PDR & EqNIO (raw r0 compass)
        e_naive_pdr = np.linalg.norm((gt_xy[0] + np.cumsum(pdr_disp, axis=0)) - gt_xy, axis=1)
        e_naive_eq = np.linalg.norm((gt_xy[0] + np.cumsum(eq_disp, axis=0)) - gt_xy, axis=1)

        # 2. Exact 2D-vector Wall-Constrained RBPF (ZERO Wi-Fi, ZERO Mag, ZERO oracle heading!)
        sx0, sy0 = fmap.snap_to_passable(float(gt_xy[0, 0]), float(gt_xy[0, 1]), avoid_booths=False)
        xy0_tap = np.array([sx0, sy0], dtype=np.float64)

        est_pdr = run_rbpf_2d_vec_real(
            fmap, xy0_tap, pdr_disp, sigma_xy_step=0.055, sigma_off_deg=0.42,
            sk_lo=0.86, sk_hi=1.14, init_off_std_deg=48.0, ring_frac=0.10, seed=701 + seg_idx,
        )
        est_eq = run_rbpf_2d_vec_real(
            fmap, xy0_tap, eq_disp, sigma_xy_step=0.038, sigma_off_deg=0.35,
            sk_lo=0.88, sk_hi=1.12, init_off_std_deg=48.0, ring_frac=0.10, seed=801 + seg_idx,
        )

        e_rbpf_pdr = np.linalg.norm(est_pdr - gt_xy, axis=1)
        e_rbpf_eq = np.linalg.norm(est_eq - gt_xy, axis=1)

        all_errs["naive_pdr"].append(e_naive_pdr)
        all_errs["naive_eqnio"].append(e_naive_eq)
        all_errs["rbpf_real_pdr"].append(e_rbpf_pdr)
        all_errs["rbpf_real_eqnio"].append(e_rbpf_eq)

        results.append({
            "segment": f"{part_name}[{s0}:{e0}]",
            "description": desc,
            "duration_s": round(float(ts[-1] - ts[0]), 1),
            "distance_m": round(dist_m, 1),
            "naive_pdr_median_m": round(float(np.median(e_naive_pdr)), 2),
            "naive_eqnio_median_m": round(float(np.median(e_naive_eq)), 2),
            "rbpf_real_pdr_median_m": round(float(np.median(e_rbpf_pdr)), 2),
            "rbpf_real_eqnio_median_m": round(float(np.median(e_rbpf_eq)), 2),
            "rbpf_real_eqnio_p90_m": round(float(np.percentile(e_rbpf_eq, 90)), 2),
        })

    agg = {}
    for k, arrs in all_errs.items():
        cat = np.concatenate(arrs) if arrs else np.array([np.nan])
        agg[k] = {
            "median_m": round(float(np.median(cat)), 2),
            "p90_m": round(float(np.percentile(cat, 90)), 2),
            "p95_m": round(float(np.percentile(cat, 95)), 2),
            "mean_m": round(float(np.mean(cat)), 2),
            "n_samples": int(len(cat)),
        }

    return {
        "available": True,
        "source": "/Users/nikitasyzdykov/Desktop/mv/research/no_wifi_2026-11-17/cache (read-only)",
        "total_segments": len(results),
        "total_duration_s": round(sum(r["duration_s"] for r in results), 1),
        "total_distance_m": round(sum(r["distance_m"] for r in results), 1),
        "aggregate": agg,
        "segments": results,
    }


# =============================================================================
# Error Metrics & Visualization
# =============================================================================
def compute_metrics(est_xy: np.ndarray, gt_xy: np.ndarray, t: np.ndarray) -> Dict[str, Any]:
    err = np.linalg.norm(est_xy - gt_xy, axis=1)
    horizons = {}
    for min_mark in [2, 5, 10, 15, 20, 25, 30]:
        sec = min_mark * 60.0
        sel = np.abs(t - sec) <= 15.0
        if np.any(sel):
            horizons[f"{min_mark}min"] = round(float(np.median(err[sel])), 2)
    return {
        "median_m": round(float(np.median(err)), 2),
        "mean_m": round(float(np.mean(err)), 2),
        "p90_m": round(float(np.percentile(err, 90)), 2),
        "p95_m": round(float(np.percentile(err, 95)), 2),
        "max_m": round(float(np.max(err)), 2),
        "final_m": round(float(err[-1]), 2),
        "pct_within_2_5m": round(float(np.mean(err <= 2.5) * 100.0), 1),
        "pct_within_5m": round(float(np.mean(err <= 5.0) * 100.0), 1),
        "horizons_m": horizons,
    }


def render_benchmark_plot(
    fmap: Floor2Map,
    traces: List[SimTrace],
    algo_outputs: Dict[str, List[Dict[str, Any]]],
    agg_stats: Dict[str, Dict[str, Any]],
    real_val: Dict[str, Any],
    out_path: Path,
) -> None:
    """Create a publication-grade 2x2 visual trajectory + CDF + error-vs-time + summary chart."""
    plt.rcParams.update({
        "font.size": 9.5,
        "axes.titlesize": 11,
        "axes.titleweight": "bold",
        "axes.labelsize": 9.5,
        "figure.facecolor": "#0f172a",
        "axes.facecolor": "#111827",
        "text.color": "#e2e8f0",
        "axes.labelcolor": "#cbd5e1",
        "xtick.color": "#94a3b8",
        "ytick.color": "#94a3b8",
        "axes.edgecolor": "#334155",
    })

    fig = plt.figure(figsize=(18.5, 12.0), dpi=160)
    gs = fig.add_gridspec(2, 2, width_ratios=[1.25, 1.0], height_ratios=[1.15, 1.0],
                          wspace=0.22, hspace=0.28, left=0.05, right=0.97, top=0.91, bottom=0.06)

    algo_meta = [
        ("algo1_naive_pdr", "1. Naive Open-Loop PDR (breaks 2–3 min)", "#ef4444", "--", 1.6),
        ("algo2_rbpf_pdr",  "2. RBPF + Grav-PDR + ZARU (0 Wi-Fi, 0 Mag)", "#f59e0b", "-", 1.9),
        ("algo3_rbpf_nio",  "3. RBPF + NIO (TLIO) + ZARU (0 Wi-Fi, 0 Mag)", "#38bdf8", "-", 2.0),
        ("algo4_full_ios",  "4. Full iOS: RBPF + NIO + Mag (±4µT) + ZARU", "#10b981", "-", 2.3),
    ]

    # --- Panel A (Top-Left): Real Floor-2 Map + Walk 1 30-Min Trajectories ---
    ax_map = fig.add_subplot(gs[0, 0])
    # Draw Floor-2 walkable footprint
    x_min = fmap.x0 + fmap.c_min * fmap.res
    x_max = fmap.x0 + fmap.c_max * fmap.res
    y_min = fmap.y1 - fmap.r_max * fmap.res
    y_max = fmap.y1 - fmap.r_min * fmap.res

    # Crisp dark-blueprint floor raster
    bg_img = np.zeros((fmap.h_roi, fmap.w_roi, 3), dtype=np.float32)
    bg_img[:, :] = [0.06, 0.09, 0.14]            # void
    bg_img[fmap.passable] = [0.16, 0.24, 0.33]   # walkable Floor 2
    bg_img[fmap.booth_mask] = [0.25, 0.35, 0.44] # exhibitor booths
    ax_map.imshow(bg_img, extent=[x_min, x_max, y_min, y_max], origin="upper", aspect="equal")

    tr0 = traces[0]
    gt0 = tr0.gt_xy
    # Clip naive PDR display to sensible map zoom window while showing its divergence
    naive0 = algo_outputs["algo1_naive_pdr"][0]["est_xy"]
    rbpf_pdr0 = algo_outputs["algo2_rbpf_pdr"][0]["est_xy"]
    rbpf_nio0 = algo_outputs["algo3_rbpf_nio"][0]["est_xy"]
    full0 = algo_outputs["algo4_full_ios"][0]["est_xy"]

    ax_map.plot(naive0[:, 0], naive0[:, 1], color="#ef4444", ls="--", lw=1.3, alpha=0.65,
                label=f"Naive PDR (med {agg_stats['algo1_naive_pdr']['walk_medians'][0]:.1f} m)")
    ax_map.plot(gt0[:, 0], gt0[:, 1], color="#ffffff", lw=2.8, alpha=0.90, zorder=4,
                label=f"Ground Truth ({tr0.total_dist_m/1000:.2f} km, 30 min)")
    ax_map.plot(rbpf_pdr0[:, 0], rbpf_pdr0[:, 1], color="#f59e0b", lw=1.3, alpha=0.80, zorder=5,
                label=f"RBPF+PDR (0 Mag: med {agg_stats['algo2_rbpf_pdr']['walk_medians'][0]:.2f} m)")
    ax_map.plot(rbpf_nio0[:, 0], rbpf_nio0[:, 1], color="#38bdf8", lw=1.4, alpha=0.85, zorder=6,
                label=f"RBPF+NIO (0 Mag: med {agg_stats['algo3_rbpf_nio']['walk_medians'][0]:.2f} m)")
    ax_map.plot(full0[:, 0], full0[:, 1], color="#10b981", lw=1.8, alpha=0.95, zorder=7,
                label=f"Full iOS +Mag (med {agg_stats['algo4_full_ios']['walk_medians'][0]:.2f} m)")
    ax_map.scatter([gt0[0, 0]], [gt0[0, 1]], s=90, color="#facc15", edgecolors="#000", zorder=10,
                   marker="*", label="Single Initial Tap (±35° heading err)")

    # Key Floor-2 landmarks (offset cleanly from trajectory with high zorder)
    for lbl, lx, ly in [
        ("NW Halls 1–8", 68, 312), ("Vector", 142, 286), ("Plenary", 204, 300),
        ("Library", 272, 224), ("Atom", 342, 225), ("Booths 9–31", 92, 152),
        ("Zima", 155, 42), ("Curved Arc", 220, 155),
    ]:
        ax_map.text(lx, ly, lbl, color="#f1f5f9", fontsize=7.6, ha="center", va="center", zorder=12,
                    bbox=dict(boxstyle="round,pad=0.20", fc="#0f172a", ec="#475569", alpha=0.88))

    ax_map.set_xlim(45, 370)
    ax_map.set_ylim(25, 320)
    ax_map.set_xlabel("Absolute Plan X (m)")
    ax_map.set_ylabel("Absolute Plan Y (m)")
    ax_map.set_title("A. Real Sirius Floor-2 Map (nav2.u16) — Walk 1 (30 min, 2.0+ km, ZERO Wi-Fi)")
    ax_map.legend(loc="lower right", fontsize=7.8, facecolor="#0f172a", edgecolor="#334155", framealpha=0.92)
    ax_map.grid(color="#1e293b", lw=0.5, alpha=0.6)

    # --- Panel B (Top-Right): Cumulative Distribution Function (CDF) Across All 5 x 30-Min Walks ---
    ax_cdf = fig.add_subplot(gs[0, 1])
    for key, label, col, ls, lw in algo_meta:
        errs = np.concatenate([
            np.linalg.norm(algo_outputs[key][i]["est_xy"] - traces[i].gt_xy, axis=1)
            for i in range(len(traces))
        ])
        errs_sorted = np.sort(errs)
        y_cdf = np.linspace(0.0, 100.0, len(errs_sorted))
        med = agg_stats[key]["median_m"]
        p95 = agg_stats[key]["p95_m"]
        ax_cdf.plot(errs_sorted, y_cdf, color=col, ls=ls, lw=lw,
                    label=f"{label}\n   med={med:.2f} m | p95={p95:.2f} m")

    ax_cdf.axvline(2.5, color="#fbbf24", ls=":", lw=1.4, alpha=0.9)
    ax_cdf.text(2.75, 12, "Target\n< 2.5 m", color="#fbbf24", fontsize=8.3, fontweight="bold",
                bbox=dict(boxstyle="round,pad=0.18", fc="#0f172a", ec="#fbbf24", lw=0.6, alpha=0.85))
    ax_cdf.axvline(1.8, color="#34d399", ls=":", lw=1.4, alpha=0.9)
    ax_cdf.text(1.55, 86, "NIO+Mag\n< 1.8 m", color="#34d399", fontsize=8.2, fontweight="bold", ha="right",
                bbox=dict(boxstyle="round,pad=0.18", fc="#0f172a", ec="#34d399", lw=0.6, alpha=0.85))
    ax_cdf.set_xscale("log")
    ax_cdf.set_xlim(0.2, 300.0)
    ax_cdf.set_ylim(0, 101)
    ax_cdf.set_xlabel("2D Positioning Error (m, log scale)")
    ax_cdf.set_ylabel("Cumulative Percentage of 30-Min Epochs (%)")
    ax_cdf.set_title("B. Empirical Error CDF (5 × 30-Min Walks = 150 Min / ~10 km Total)")
    ax_cdf.legend(loc="lower right", fontsize=7.8, facecolor="#0f172a", edgecolor="#334155", framealpha=0.92)
    ax_cdf.grid(True, which="both", color="#1e293b", lw=0.6, alpha=0.7)

    # --- Panel C (Bottom-Left): Error Over Time (0 -> 30 min, Median & IQR across 5 Walks) ---
    ax_time = fig.add_subplot(gs[1, 0])
    min_T = min(len(tr.t) for tr in traces)
    t_min = traces[0].t[:min_T] / 60.0
    for key, label, col, ls, lw in algo_meta:
        mat = np.vstack([
            np.linalg.norm(algo_outputs[key][i]["est_xy"][:min_T] - traces[i].gt_xy[:min_T], axis=1)
            for i in range(len(traces))
        ])
        med_t = np.median(mat, axis=0)
        q25 = np.percentile(mat, 25, axis=0)
        q75 = np.percentile(mat, 75, axis=0)
        # Smooth slightly over 5s window for clean readability
        win = 10
        kern = np.ones(win) / win
        med_s = np.convolve(med_t, kern, mode="same")
        q25_s = np.convolve(q25, kern, mode="same")
        q75_s = np.convolve(q75, kern, mode="same")
        ax_time.plot(t_min, med_s, color=col, ls=ls, lw=lw, label=label)
        ax_time.fill_between(t_min, q25_s, q75_s, color=col, alpha=0.14)

    ax_time.axhline(2.5, color="#fbbf24", ls=":", lw=1.2, alpha=0.85, label="2.5 m Target")
    ax_time.set_yscale("log")
    ax_time.set_xlim(0, 30.0)
    ax_time.set_ylim(0.3, 350.0)
    ax_time.set_xlabel("Elapsed Continuous Walking Time (minutes)")
    ax_time.set_ylabel("2D Error Across 5 Walks (m, log scale)")
    ax_time.set_title("C. Bounded 30-Minute Drift vs Naive Open-Loop Explosion (Median & IQR)")
    ax_time.legend(loc="center right", bbox_to_anchor=(0.99, 0.62), fontsize=7.8,
                   facecolor="#0f172a", edgecolor="#334155", framealpha=0.92)
    ax_time.grid(True, which="both", color="#1e293b", lw=0.6, alpha=0.7)

    # --- Panel D (Bottom-Right): Per-Walk Median Bars + Real Recorded S24 Ultra Validation ---
    ax_bar = fig.add_subplot(gs[1, 1])
    walk_labels = [f"W{i+1}" for i in range(len(traces))] + ["ALL 5\n(150m)"]
    if real_val.get("available"):
        walk_labels.append("REAL MV\nS24U Fl.2\n(0 Mag)")

    x_pos = np.arange(len(walk_labels))
    width = 0.20

    def get_vals(key: str) -> List[float]:
        vals = list(agg_stats[key]["walk_medians"]) + [agg_stats[key]["median_m"]]
        if real_val.get("available"):
            rv = real_val["aggregate"]
            rmap = {
                "algo1_naive_pdr": rv["naive_pdr"]["median_m"],
                "algo2_rbpf_pdr": rv["rbpf_real_pdr"]["median_m"],
                "algo3_rbpf_nio": rv["rbpf_real_eqnio"]["median_m"],
                "algo4_full_ios": np.nan,  # no synthetic mag on real mv walks
            }
            vals.append(rmap[key])
        return vals

    offsets = [-1.5 * width, -0.5 * width, 0.5 * width, 1.5 * width]
    short_names = ["1. Naive PDR", "2. RBPF+PDR (0 Mag)", "3. RBPF+NIO (0 Mag)", "4. Full iOS (NIO+Mag)"]
    for idx_a, (key, _, col, _, _) in enumerate(algo_meta):
        vals = get_vals(key)
        plot_vals = [v if np.isfinite(v) else 0.0 for v in vals]
        bars = ax_bar.bar(x_pos + offsets[idx_a], plot_vals, width=width * 0.92,
                          color=col, alpha=0.88, label=short_names[idx_a])
        for bi, (b, v) in enumerate(zip(bars, vals)):
            if not np.isfinite(v):
                continue
            txt = f"{v:.0f}" if v >= 10 else f"{v:.1f}"
            ax_bar.text(b.get_x() + b.get_width() / 2.0, v * 1.09,
                        txt, ha="center", va="bottom", fontsize=6.8, color="#f1f5f9", fontweight="bold")

    ax_bar.axhline(2.5, color="#fbbf24", ls=":", lw=1.2)
    ax_bar.axhline(1.8, color="#34d399", ls=":", lw=1.2)
    ax_bar.set_yscale("log")
    ax_bar.set_ylim(0.4, 480.0)
    ax_bar.set_xticks(x_pos)
    ax_bar.set_xticklabels(walk_labels, fontsize=8.5)
    ax_bar.set_ylabel("Median 2D Error (m, log scale)")
    ax_bar.set_title("D. Per-Walk 30-Min Medians & Real S24 Ultra Floor-2 Validation (ZERO Wi-Fi)")
    ax_bar.legend(loc="upper right", fontsize=7.6, ncol=2, facecolor="#0f172a", edgecolor="#334155", framealpha=0.92)
    ax_bar.grid(True, axis="y", which="both", color="#1e293b", lw=0.6, alpha=0.7)

    fig.suptitle(
        "Sirius.Biotech 2027 Floor-2 (nav2.u16) — 30-Minute iOS IMU-Only Navigation Benchmark (ZERO Wi-Fi)",
        fontsize=14.5, fontweight="bold", color="#f8fafc", y=0.965,
    )
    fig.text(
        0.5, 0.933,
        "Harsh Impairments: Gyro bias 1.8–3.0°/min + RW | Stride mismatch ±15% | 6–9 Hand→Texting→Pocket Pose Changes | ±35° Init Heading | ±4 µT Mag Noise + Hard-Iron",
        ha="center", fontsize=9.8, color="#94a3b8",
    )

    out_path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(out_path, dpi=160)
    plt.close(fig)


# =============================================================================
# Main Benchmark Runner
# =============================================================================
def main() -> None:
    t_start = time.perf_counter()
    print("=" * 80)
    print("NAV30-BENCHMARK: Sirius.Biotech 2027 Floor-2 (nav2.u16) 30-Minute Benchmark")
    print("=" * 80)

    fmap = Floor2Map()
    print(f"[Map] Loaded nav2.u16 ({fmap.rows}x{fmap.cols} -> ROI {fmap.h_roi}x{fmap.w_roi}), "
          f"walkable={fmap.walkable_area_m2:.1f} m^2, doors={len(fmap.doors)}, "
          f"booths={len(fmap.booth_polys_abs)}, init={fmap.init_ms:.0f} ms")
    print(f"[Mag] Realistic Floor-2 field: |B|={fmap.mag_stats['B_tot_mean_uT']:.1f} +- "
          f"{fmap.mag_stats['B_tot_std_uT']:.1f} uT, grad med={fmap.mag_stats['grad_median_uT_per_m']:.2f} uT/m")

    scenarios = build_five_scenarios()
    traces: List[SimTrace] = []
    print("\n[Trajectories] Generating 5 realistic 30-minute conference walks via A* on nav2.u16...")
    for sc in scenarios:
        tr = generate_30min_trace(fmap, sc, target_duration_s=1800.0)
        # Verify 0.0% ground truth wall crossings
        ok_gt, _ = fmap.supercover_passable_vec(tr.gt_xy[:-1, 0], tr.gt_xy[:-1, 1], tr.gt_xy[1:, 0], tr.gt_xy[1:, 1])
        gt_wall_pct = float((~ok_gt).mean() * 100.0)
        pause_s = float(tr.is_paused.sum() * 0.5)
        traces.append(tr)
        print(f"  {sc.walk_id:28s}: dur={tr.duration_s:6.1f}s, dist={tr.total_dist_m:6.1f}m, "
              f"pauses={pause_s:5.1f}s, bg={sc.gyro_bias_deg_per_min:+.1f}d/m, "
              f"sk={sc.stride_scale_true:.2f}, h0={sc.init_heading_err_deg:+.0f}deg, "
              f"poses={sc.n_pose_changes}, gt_wall_cross={gt_wall_pct:.2f}%")

    # Filter Configurations (Tuned for Sirius Floor-2 physics)
    cfg_algo2 = RbpfConfig(
        mode_name="Wall-Constrained RBPF + Gravity-Aligned PDR + ZARU (0 Wi-Fi, 0 Mag)",
        use_nio=False, use_mag=False, use_zaru=True, use_booths=True,
        n_th_strata=80, n_sk_strata=12, n_rep=3, n_steady=1500,
        init_xy_sigma=1.3, init_theta_sigma_deg=46.0, uniform_ring_frac=0.25,
        sigma_theta_acq_deg=0.36, sigma_theta_trk_deg=0.24, sigma_regrip_deg=7.5,
        sigma_par_m=0.058, sigma_perp_m=0.042,
        bg_init_std_dpm=2.8, bg_p_init_dpm=2.0, bg_q_dpm_sqrt_min=0.16,
        sk_min=0.80, sk_max=1.22,
        graze_shift_m=0.42, graze_pen_ll=-2.3, booth_pen_ll=-1.4,
        side_hazard_comp=1.65, door_weight=0.90,
        zaru_r_dpm=0.30, neff_frac=0.32, lw_h=0.10,
        jit_xy_m=0.11, jit_xy_floor_m=0.18, sig_xy_collapse_m=0.75,
        jit_theta_deg=0.32, sk_jit_floor=0.011,
    )
    cfg_algo3 = RbpfConfig(
        mode_name="Wall-Constrained RBPF + NIO (TLIO) + ZARU (0 Wi-Fi, 0 Mag)",
        use_nio=True, use_mag=False, use_zaru=True, use_booths=True,
        n_th_strata=80, n_sk_strata=10, n_rep=3, n_steady=1400,
        init_xy_sigma=1.3, init_theta_sigma_deg=46.0, uniform_ring_frac=0.25,
        sigma_theta_acq_deg=0.34, sigma_theta_trk_deg=0.26, sigma_regrip_deg=5.0,
        sigma_par_m=0.035, sigma_perp_m=0.026,
        bg_init_std_dpm=2.8, bg_p_init_dpm=2.0, bg_q_dpm_sqrt_min=0.16,
        sk_min=0.85, sk_max=1.18,
        graze_shift_m=0.42, graze_pen_ll=-2.3, booth_pen_ll=-1.4,
        side_hazard_comp=1.55, door_weight=0.90,
        zaru_r_dpm=0.30, neff_frac=0.32, lw_h=0.10,
        jit_xy_m=0.11, jit_xy_floor_m=0.17, sig_xy_collapse_m=0.72,
        jit_theta_deg=0.34, sk_jit_floor=0.009,
    )
    cfg_algo4 = RbpfConfig(
        mode_name="Full iOS Stack: RBPF + NIO + Geomagnetic Map (+-4 uT) + ZARU (0 Wi-Fi)",
        use_nio=True, use_mag=True, use_zaru=True, use_booths=True,
        n_th_strata=80, n_sk_strata=10, n_rep=3, n_steady=1100,
        init_xy_sigma=1.3, init_theta_sigma_deg=46.0, uniform_ring_frac=0.25,
        sigma_theta_acq_deg=0.32, sigma_theta_trk_deg=0.24, sigma_regrip_deg=4.5,
        sigma_par_m=0.034, sigma_perp_m=0.026,
        bg_init_std_dpm=2.8, bg_p_init_dpm=2.0, bg_q_dpm_sqrt_min=0.16,
        sk_min=0.85, sk_max=1.18,
        graze_shift_m=0.42, graze_pen_ll=-2.5, booth_pen_ll=-1.5,
        side_hazard_comp=0.0, door_weight=0.60,
        zaru_r_dpm=0.30, mag_sigma_uT=4.2, mag_gamma=0.30, mag_p_init_uT=9.0,
        neff_frac=0.35, lw_h=0.10,
        jit_xy_m=0.09, jit_xy_floor_m=0.14, sig_xy_collapse_m=0.55,
        jit_theta_deg=0.34, sk_jit_floor=0.007,
    )

    algo_keys = ["algo1_naive_pdr", "algo2_rbpf_pdr", "algo3_rbpf_nio", "algo4_full_ios"]
    algo_outputs: Dict[str, List[Dict[str, Any]]] = {k: [] for k in algo_keys}
    per_walk_report: List[Dict[str, Any]] = []

    print("\n[Benchmark] Executing 4 algorithms head-to-head on all 5 x 30-min Floor-2 traces...")
    for i, tr in enumerate(traces):
        sc = tr.scenario
        r1 = run_naive_open_loop_pdr(tr)
        cfg2 = RbpfConfig(**{**cfg_algo2.__dict__, "seed": sc.seed + 1000})
        cfg3 = RbpfConfig(**{**cfg_algo3.__dict__, "seed": sc.seed + 2000})
        cfg4 = RbpfConfig(**{**cfg_algo4.__dict__, "seed": sc.seed + 3000})

        r2 = run_rbpf(fmap, tr, cfg2)
        r3 = run_rbpf(fmap, tr, cfg3)
        r4 = run_rbpf(fmap, tr, cfg4)

        for k, r in zip(algo_keys, [r1, r2, r3, r4]):
            algo_outputs[k].append(r)

        m1 = compute_metrics(r1["est_xy"], tr.gt_xy, tr.t)
        m2 = compute_metrics(r2["est_xy"], tr.gt_xy, tr.t)
        m3 = compute_metrics(r3["est_xy"], tr.gt_xy, tr.t)
        m4 = compute_metrics(r4["est_xy"], tr.gt_xy, tr.t)

        # Calibration recovery (final 5 min average)
        tail = slice(-600, None)
        bg_true_tail = float(np.mean(np.degrees(tr.true_bg_series[tail]) * 60.0))
        calib_summary = {
            "true_bg_tail_dpm": round(bg_true_tail, 2),
            "algo2_est_bg_dpm": round(float(np.mean(r2["est_bg_dpm"][tail])), 2),
            "algo3_est_bg_dpm": round(float(np.mean(r3["est_bg_dpm"][tail])), 2),
            "algo4_est_bg_dpm": round(float(np.mean(r4["est_bg_dpm"][tail])), 2),
            "true_pdr_sk": sc.stride_scale_true,
            "algo2_est_sk": round(float(np.mean(r2["est_sk"][tail])), 3),
            "true_nio_sk": sc.nio_scale_true,
            "algo3_est_sk": round(float(np.mean(r3["est_sk"][tail])), 3),
            "algo4_est_sk": round(float(np.mean(r4["est_sk"][tail])), 3),
        }

        print(f"  {sc.walk_id:25s} | Naive={m1['median_m']:6.1f}m | "
              f"RBPF+PDR={m2['median_m']:4.2f}m (p95 {m2['p95_m']:4.2f}) | "
              f"RBPF+NIO={m3['median_m']:4.2f}m (p95 {m3['p95_m']:4.2f}) | "
              f"Full iOS={m4['median_m']:4.2f}m (p95 {m4['p95_m']:4.2f}) | "
              f"sk2={calib_summary['algo2_est_sk']:.2f}/{sc.stride_scale_true:.2f} "
              f"sk4={calib_summary['algo4_est_sk']:.2f}/{sc.nio_scale_true:.2f} "
              f"[{r4['ms_per_epoch']:.2f} ms/ep]")

        per_walk_report.append({
            "walk_id": sc.walk_id,
            "title": sc.title,
            "description": sc.description,
            "duration_s": round(tr.duration_s, 1),
            "distance_m": round(tr.total_dist_m, 1),
            "paused_s": round(float(tr.is_paused.sum() * 0.5), 1),
            "impairments": {
                "gyro_bias_init_deg_per_min": sc.gyro_bias_deg_per_min,
                "gyro_rw_deg_per_min_sqrt_min": sc.gyro_rw_deg_per_min_sqrt_min,
                "stride_scale_true": sc.stride_scale_true,
                "nio_scale_true": sc.nio_scale_true,
                "init_heading_err_deg": sc.init_heading_err_deg,
                "n_pose_changes": sc.n_pose_changes,
                "mag_noise_std_uT": 4.0,
                "mag_hard_iron_uT": list(sc.mag_hard_iron_uT),
            },
            "calibration_recovery": calib_summary,
            "algorithms": {
                "algo1_naive_pdr": m1,
                "algo2_rbpf_pdr": m2,
                "algo3_rbpf_nio": m3,
                "algo4_full_ios": m4,
            },
            "runtime_ms_per_epoch": {
                "algo2_rbpf_pdr": round(r2["ms_per_epoch"], 2),
                "algo3_rbpf_nio": round(r3["ms_per_epoch"], 2),
                "algo4_full_ios": round(r4["ms_per_epoch"], 2),
            },
        })

    # Aggregate across all 5 x 30-min walks (150 min total)
    agg_stats: Dict[str, Dict[str, Any]] = {}
    algo_labels = {
        "algo1_naive_pdr": "Naive Open-Loop PDR (breaks after 2-3 min)",
        "algo2_rbpf_pdr": "Wall-Constrained RBPF + Gravity-Aligned PDR + ZARU (iOS IMU-only, ZERO Wi-Fi, ZERO Mag)",
        "algo3_rbpf_nio": "Wall-Constrained RBPF + Neural Inertial Odometry (TLIO-noise) + ZARU (iOS IMU-only, ZERO Wi-Fi, ZERO Mag)",
        "algo4_full_ios": "Full iOS Stack: Wall-Constrained RBPF + NIO + Geomagnetic Map (+-4 uT) + ZARU (ZERO Wi-Fi)",
    }
    print("\n" + "=" * 80)
    print("AGGREGATE 30-MINUTE RESULTS (5 Walks = 150 min, ~10 km total, ZERO Wi-Fi)")
    print("=" * 80)
    for k in algo_keys:
        errs_list = [
            np.linalg.norm(algo_outputs[k][i]["est_xy"] - traces[i].gt_xy, axis=1)
            for i in range(len(traces))
        ]
        all_e = np.concatenate(errs_list)
        w_meds = [round(float(np.median(e)), 2) for e in errs_list]
        agg_stats[k] = {
            "label": algo_labels[k],
            "median_m": round(float(np.median(all_e)), 2),
            "mean_m": round(float(np.mean(all_e)), 2),
            "p90_m": round(float(np.percentile(all_e, 90)), 2),
            "p95_m": round(float(np.percentile(all_e, 95)), 2),
            "max_m": round(float(np.max(all_e)), 2),
            "pct_within_2_5m": round(float(np.mean(all_e <= 2.5) * 100.0), 1),
            "pct_within_5m": round(float(np.mean(all_e <= 5.0) * 100.0), 1),
            "walk_medians": w_meds,
            "n_epochs": int(len(all_e)),
        }
        s = agg_stats[k]
        print(f"  {k:16s} | med={s['median_m']:6.2f}m | p90={s['p90_m']:6.2f}m | "
              f"p95={s['p95_m']:6.2f}m | max={s['max_m']:6.2f}m | <=2.5m: {s['pct_within_2_5m']:5.1f}% | "
              f"walks={w_meds}")

    # Real recorded S24 Ultra Floor-2 trace validation (read-only from /Desktop/mv)
    print("\n[Real-Data Validation] Running Wall-Constrained RBPF on real recorded S24 Ultra Floor-2 walks (/Desktop/mv read-only)...")
    real_val = run_real_mv_floor2_validation(fmap)
    if real_val.get("available"):
        rv_agg = real_val["aggregate"]
        print(f"  Real Floor-2 Aggregate ({real_val['total_segments']} segs, "
              f"{real_val['total_duration_s']:.0f}s, {real_val['total_distance_m']:.0f}m, ZERO Wi-Fi, ZERO Mag, raw r0 compass):")
        print(f"    Naive Open-Loop PDR   : med={rv_agg['naive_pdr']['median_m']:.2f}m, p90={rv_agg['naive_pdr']['p90_m']:.2f}m")
        print(f"    Naive Open-Loop EqNIO : med={rv_agg['naive_eqnio']['median_m']:.2f}m, p90={rv_agg['naive_eqnio']['p90_m']:.2f}m")
        print(f"    RBPF + Real PDR + ZARU: med={rv_agg['rbpf_real_pdr']['median_m']:.2f}m, p90={rv_agg['rbpf_real_pdr']['p90_m']:.2f}m")
        print(f"    RBPF + Real EqNIO+ZARU: med={rv_agg['rbpf_real_eqnio']['median_m']:.2f}m, p90={rv_agg['rbpf_real_eqnio']['p90_m']:.2f}m")
        for seg in real_val["segments"]:
            print(f"    - {seg['segment']:16s} ({seg['duration_s']:5.0f}s, {seg['distance_m']:5.0f}m): "
                  f"naive_pdr={seg['naive_pdr_median_m']:5.1f}m, naive_eq={seg['naive_eqnio_median_m']:5.1f}m "
                  f"-> rbpf_pdr={seg['rbpf_real_pdr_median_m']:4.2f}m, rbpf_eq={seg['rbpf_real_eqnio_median_m']:4.2f}m")

    # Pass/Fail Gate Evaluation
    gates = {
        "naive_pdr_breaks_gt_30m": agg_stats["algo1_naive_pdr"]["median_m"] > 30.0,
        "rbpf_pdr_zero_mag_lt_2_5m": agg_stats["algo2_rbpf_pdr"]["median_m"] < 2.5,
        "rbpf_nio_zero_mag_lt_2_5m": agg_stats["algo3_rbpf_nio"]["median_m"] < 2.5,
        "full_ios_nio_mag_lt_1_8m": agg_stats["algo4_full_ios"]["median_m"] < 1.8,
        "all_gates_passed": (
            agg_stats["algo1_naive_pdr"]["median_m"] > 30.0
            and agg_stats["algo2_rbpf_pdr"]["median_m"] < 2.5
            and agg_stats["algo3_rbpf_nio"]["median_m"] < 2.5
            and agg_stats["algo4_full_ios"]["median_m"] < 1.8
        ),
    }
    print(f"\n[Gates] {gates}")

    # Save JSON Report
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    report = {
        "benchmark": "Nav30Min Floor-2 30-Minute iOS IMU-Only Benchmark",
        "venue": fmap.meta.get("title", "Sirius.Biotech 2027 Floor 2"),
        "map_assets": {
            "nav2_u16_shape": [fmap.rows, fmap.cols],
            "roi_shape": [fmap.h_roi, fmap.w_roi],
            "res_m": fmap.res,
            "walkable_area_m2": round(fmap.walkable_area_m2, 1),
            "doors_count": len(fmap.doors),
            "booths_count": len(fmap.booth_polys_abs),
            "geomagnetic_field_stats": fmap.mag_stats,
        },
        "tuned_filter_parameters": {
            "algo2_rbpf_pdr": cfg_algo2.__dict__,
            "algo3_rbpf_nio": cfg_algo3.__dict__,
            "algo4_full_ios": cfg_algo4.__dict__,
        },
        "gates": gates,
        "aggregate_30min": agg_stats,
        "per_walk_30min": per_walk_report,
        "real_mv_floor2_validation": real_val,
        "total_benchmark_runtime_s": round(time.perf_counter() - t_start, 2),
    }
    OUT_JSON.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"\n[Saved] JSON report -> {OUT_JSON}")

    # Render Plot
    render_benchmark_plot(fmap, traces, algo_outputs, agg_stats, real_val, OUT_PLOT)
    print(f"[Saved] Plot chart  -> {OUT_PLOT}")
    print(f"[Done]  Total runtime: {time.perf_counter() - t_start:.1f} s")


if __name__ == "__main__":
    main()
