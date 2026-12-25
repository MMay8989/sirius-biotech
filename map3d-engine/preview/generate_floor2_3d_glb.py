#!/usr/bin/env python3
"""Programmatic 3D Floor-2 glTF 2.0 (.glb) Generator & Isometric Preview Renderer.

Reads the sanitized Sirius.Biotech 2026/2027 Floor-2 assets:
  - composeApp/src/androidMain/assets/map/floor2.bin
  - composeApp/src/androidMain/assets/map/meta.json
  - composeApp/src/androidMain/assets/map/places.json
  - composeApp/src/androidMain/assets/map/event-map.json (optional, auto-detected)

Programmatically extrudes the complete Floor-2 architectural 3D geometry following
`programmatic_3d_floor2_spec.md`:
  - Layer 0: Outer Building Plinth (room_idx[0:43], z = -0.35..-0.02 m — NEVER solid-extruded over corridors)
  - Layer 1a: Walkable Floor Slab (room_idx[43:263], z = -0.30..0.00 m, with exact OBB cutouts for the 3 escalator shafts!)
  - Layer 1b: Foyers (#c8ebe6/#249ba0, z = 0..0.025 m) & Service Strips (#1ea7e1, z = 0..0.15 m + tables/desks)
  - Layer 1c: 3 Public WC Cores (z = 0..3.20 m)
  - Layer 2a: 5 Covered Pale-Mint Service Islands (room_idx[263:348], z = 0..3.60 m + parapet rim)
  - Layer 3a: Welded Architectural Walls (0.1 mm weld -> 11,107 verts, 11,181 boundary edges, 0 non-manifold, z = 0..3.80 m)
  - Layer 3b: Door Thresholds + 9 Carved NW Conference Portal Frames (transoms z = 2.65..3.80 m)
  - Layer 4a: Active Biotech Halls 1-8, Plenary (+ stage), Library (3-zone glass envelope z = 0..4.20 m + mullions + cornice)
  - Layer 4b: Зал «Атом» 12-Tier Stepped Amphitheater (least-squares fitted concentric center from furn_xy,
              12 convex-clipped annular risers z = 0.25..3.00 m + all 353 curved seat rows & radial aisle curbs)
  - Layer 4c: Укрытие (Shelter, roomId 1251, z = 0..4.00 m purple enclosure)
  - Layer 5: Exhibition Booths 9-31 (23 U-shaped open-front cubicles z = 0..2.80 m with verified front openings + teal fascia + counters)
  - Layer 6: 3 Twin-Bank Sloped Public Escalators from stair_xy (open recessed floor wells z = -2.80..0 m, ribbed treads, glass balustrades +1.05 m)

Exports:
  1. Standards-compliant binary glTF 2.0 (.glb) in canonical Y-Up coordinates via det=+1 rotation
     M_{Z->Y}: (gx = lx, gy = lz, gz = -ly), preserving CCW winding and zero alignment drift
     with Samsung Galaxy S24 Ultra photogrammetry / 3DGS chunks.
  2. High-resolution isometric 3D preview PNG rendered via an exact Z-buffered multi-pass
     rasterizer (opaque + translucent glass + architectural grid + AO + directional/hemisphere shading)
     composited with PIL/matplotlib annotations and zoomed architectural detail insets.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import struct
import time
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import matplotlib
matplotlib.use("Agg")
import numpy as np
from PIL import Image, ImageDraw, ImageFont

# ---------------------------------------------------------------------------
# Canonical Constants (matched to programmatic_3d_floor2_spec.md)
# ---------------------------------------------------------------------------

DEFAULT_MAP_DIR = Path(
    "/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/composeApp/src/androidMain/assets/map"
)
DEFAULT_GLB_OUT = Path(
    "/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/map3d-engine/preview/floor2_programmatic_3d.glb"
)
DEFAULT_PREVIEW_OUT = Path(
    "/Users/nikitasyzdykov/.gemini/antigravity/brain/454662ef-a271-4177-811f-1da9a259bf9a/scratch/floor2_programmatic_3d_preview.png"
)

# Atom amphitheater parameters (exact concentric center fitted directly from floor2.bin["furn_xy"])
ATOM_TIER_COUNT = 12
ATOM_TIER_STEP_Z = 0.25

# Exact 23 exhibition booths (front opening unit vector verified against nav2.u16)
# Format: (booth_num, name, lx, ly, width, depth, front_dx, front_dy)
BOOTH_SPECS: List[Tuple[int, str, float, float, float, float, float, float]] = [
    (9, "ТД ХИММЕД", -71.45, 93.25, 4.6, 4.4, 0.0, -1.0),
    (10, "Eminence", -65.15, 89.95, 3.4, 3.6, -1.0, 0.0),
    (11, "Компания Хеликон", -65.15, 83.95, 3.4, 3.6, -1.0, 0.0),
    (12, "ДИАЭМ", -65.15, 77.95, 3.4, 3.6, -1.0, 0.0),
    (13, "BioEngine", -65.15, 71.95, 3.4, 3.6, -1.0, 0.0),
    (14, "Озон фармацевтика / Мабскейл", -65.15, 65.95, 3.4, 3.6, -1.0, 0.0),
    (15, "Физлабприбор", -65.15, 59.95, 3.4, 3.6, -1.0, 0.0),
    (16, "Лакопа", -65.15, 53.95, 3.4, 3.6, -1.0, 0.0),
    (17, "Артбиолент", -65.15, 47.95, 3.4, 3.6, -1.0, 0.0),
    (18, "АстраЗенека", -79.25, 80.35, 4.6, 4.4, 1.0, 0.0),
    (19, "Генериум", -83.15, 70.15, 4.6, 4.4, 1.0, 0.0),
    (20, "Биолайн", -83.15, 46.15, 3.4, 3.6, 1.0, 0.0),
    (21, "НИИ ХимРар", -82.55, 40.45, 3.4, 3.6, 1.0, 0.0),
    (22, "Биомирикс", -82.55, 35.05, 3.4, 3.6, 1.0, 0.0),
    (23, "Владисарт", -82.55, 29.65, 3.4, 3.6, 1.0, 0.0),
    (24, "Биолабмикс", -82.55, 23.95, 3.4, 3.6, 1.0, 0.0),
    (25, "Компания Пущинские Лаборатории", -82.55, 18.55, 3.4, 3.6, 1.0, 0.0),
    (26, "АлианБио", -82.55, 13.15, 3.4, 3.6, 1.0, 0.0),
    (27, "Гринвэн", -83.15, 7.45, 3.4, 3.6, 1.0, 0.0),
    (28, "Техноинфо", -83.45, 2.05, 3.4, 3.6, 1.0, 0.0),
    (29, "Фармсервис", -84.65, -3.35, 3.4, 3.6, 1.0, 0.0),
    (30, "БМК Групп", -85.55, -9.05, 3.4, 3.6, 1.0, 0.0),
    (31, "Информац. партнер", -87.05, -14.45, 3.4, 3.6, 1.0, 0.0),
]

# Verified 3 twin-bank public escalators (from stair_xy + places.json["conn"])
# Format: (name, center_x, center_y, run_len, total_width, ux_up, uy_up)
ESCALATOR_SPECS: List[Tuple[str, float, float, float, float, float, float]] = [
    ("Вход № 1", -54.39, 7.41, 12.66, 6.20, 0.4738, -0.8806),
    ("Вход № 2", 67.92, 28.25, 11.34, 5.80, 0.5212, 0.8534),
    ("Постерная сессия", -69.36, 121.83, 12.32, 5.20, -1.0000, 0.0052),
]

# 9 Carved NW conference doorways (last 9 segments of door_xy)
CARVED_DOOR_CENTERS: List[Tuple[int, str, float, float, float]] = [
    (9001, "Вход в 1. Зал «Мишень»", -127.05, 137.05, 2.7),
    (9002, "Вход в 7. Зал «Динамика»", -127.05, 151.35, 2.7),
    (9003, "Вход в 6. Зал «Лиганд»", -123.45, 177.20, 2.6),
    (9004, "Вход в 8. Комнату спикеров", -123.40, 184.45, 2.7),
    (9005, "Вход в 3. Зал «Молекула»", -110.70, 168.55, 2.7),
    (9006, "Вход в 4. Зал «Геном»", -110.70, 186.85, 2.7),
    (9007, "Вход в Укрытие (из фойе)", -110.70, 137.15, 2.7),
    (9008, "Вход в Укрытие (из галереи)", -100.90, 133.05, 2.6),
    (9009, "Главный вход в фойе залов 1–8", -118.25, 133.30, 4.5),
]


# ---------------------------------------------------------------------------
# Color & Geometry Data Structures
# ---------------------------------------------------------------------------

def hex_to_srgb(hex_color: str) -> Tuple[float, float, float]:
    h = hex_color.lstrip("#")
    return (int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0)


def srgb_to_linear(c: float) -> float:
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


@dataclass
class MaterialSpec:
    name: str
    hex_color: str
    alpha: float = 1.0
    metallic: float = 0.0
    roughness: float = 0.78
    double_sided: bool = False
    is_floor_grid: bool = False
    rim_top_z: float = 0.0

    @property
    def srgb(self) -> Tuple[float, float, float]:
        return hex_to_srgb(self.hex_color)

    @property
    def gltf_base_color_factor(self) -> List[float]:
        r, g, b = self.srgb
        return [
            round(srgb_to_linear(r), 6),
            round(srgb_to_linear(g), 6),
            round(srgb_to_linear(b), 6),
            round(self.alpha, 4),
        ]


@dataclass
class MeshBatch:
    """Accumulator for triangles in Floor2LocalMetric (right-handed Z-Up)."""
    node_name: str
    material: MaterialSpec
    pos_chunks: List[np.ndarray] = field(default_factory=list)
    norm_chunks: List[np.ndarray] = field(default_factory=list)
    ao_chunks: List[np.ndarray] = field(default_factory=list)
    idx_chunks: List[np.ndarray] = field(default_factory=list)
    vertex_count: int = 0

    def add(
        self,
        positions: np.ndarray,
        normals: np.ndarray,
        indices: np.ndarray,
        ao: Optional[np.ndarray] = None,
    ) -> None:
        if len(positions) == 0 or len(indices) == 0:
            return
        pos = np.asarray(positions, dtype=np.float32).reshape(-1, 3)
        nrm = np.asarray(normals, dtype=np.float32).reshape(-1, 3)
        idx = np.asarray(indices, dtype=np.uint32).reshape(-1) + np.uint32(self.vertex_count)
        ao_arr = np.ones(len(pos), dtype=np.float32) if ao is None else np.asarray(ao, dtype=np.float32).reshape(-1)
        self.pos_chunks.append(pos)
        self.norm_chunks.append(nrm)
        self.ao_chunks.append(ao_arr)
        self.idx_chunks.append(idx)
        self.vertex_count += len(pos)

    def finalize(self) -> Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
        if not self.pos_chunks:
            return (
                np.zeros((0, 3), dtype=np.float32),
                np.zeros((0, 3), dtype=np.float32),
                np.zeros((0,), dtype=np.float32),
                np.zeros((0,), dtype=np.uint32),
            )
        return (
            np.concatenate(self.pos_chunks, axis=0),
            np.concatenate(self.norm_chunks, axis=0),
            np.concatenate(self.ao_chunks, axis=0),
            np.concatenate(self.idx_chunks, axis=0),
        )

    @property
    def tri_count(self) -> int:
        return sum(len(c) for c in self.idx_chunks) // 3


# ---------------------------------------------------------------------------
# Binary floor2.bin Loader & Geometry Primitives
# ---------------------------------------------------------------------------

def load_floor2_bin(path: Path) -> Dict[str, np.ndarray]:
    raw = path.read_bytes()
    header_len = struct.unpack_from("<I", raw, 0)[0]
    descriptors = json.loads(raw[4 : 4 + header_len].decode("utf-8"))
    data_base = (4 + header_len + 3) & ~3
    dtype_map = {
        "float32": np.float32,
        "uint32": np.uint32,
        "uint8": np.uint8,
        "int32": np.int32,
    }
    tensors: Dict[str, np.ndarray] = {}
    for desc in descriptors:
        dt = dtype_map[desc["dtype"]]
        shape = desc["shape"]
        byte_len = desc["len"]
        if byte_len == 0:
            tensors[desc["k"]] = np.zeros(shape, dtype=dt)
        else:
            count = int(np.prod(shape))
            arr = np.frombuffer(raw, dtype=dt, offset=data_base + desc["off"], count=count)
            tensors[desc["k"]] = arr.reshape(shape).copy()
    return tensors


def polygon_signed_area(pts: np.ndarray) -> float:
    x = pts[:, 0]
    y = pts[:, 1]
    return 0.5 * float(np.sum(x * np.roll(y, -1) - np.roll(x, -1) * y))


def ensure_ccw(pts: np.ndarray) -> np.ndarray:
    pts = np.asarray(pts, dtype=np.float64)
    if polygon_signed_area(pts) < 0.0:
        return pts[::-1].copy()
    return pts.copy()


def ear_clip_triangulate(poly: np.ndarray) -> np.ndarray:
    """Deterministic ear-clipping triangulator for simple 2D polygons (returns CCW indices)."""
    pts = ensure_ccw(poly)
    n = len(pts)
    if n < 3:
        return np.zeros((0, 3), dtype=np.uint32)
    if n == 3:
        return np.array([[0, 1, 2]], dtype=np.uint32)

    def cross2(a: np.ndarray, b: np.ndarray, c: np.ndarray) -> float:
        return float((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]))

    def pt_in_tri(p: np.ndarray, a: np.ndarray, b: np.ndarray, c: np.ndarray) -> bool:
        return cross2(a, b, p) >= -1e-9 and cross2(b, c, p) >= -1e-9 and cross2(c, a, p) >= -1e-9

    idx = list(range(n))
    tris: List[Tuple[int, int, int]] = []
    guard = n * n + 10
    while len(idx) > 3 and guard > 0:
        guard -= 1
        ear_found = False
        m = len(idx)
        for i in range(m):
            i_prev, i_curr, i_next = idx[(i - 1) % m], idx[i], idx[(i + 1) % m]
            a, b, c = pts[i_prev], pts[i_curr], pts[i_next]
            if cross2(a, b, c) <= 1e-10:
                continue
            blocked = any(
                j not in (i_prev, i_curr, i_next) and pt_in_tri(pts[j], a, b, c)
                for j in idx
            )
            if not blocked:
                tris.append((i_prev, i_curr, i_next))
                idx.pop(i)
                ear_found = True
                break
        if not ear_found:
            best_i = max(
                range(m),
                key=lambda k: cross2(pts[idx[(k - 1) % m]], pts[idx[k]], pts[idx[(k + 1) % m]]),
            )
            tris.append((idx[(best_i - 1) % m], idx[best_i], idx[(best_i + 1) % m]))
            idx.pop(best_i)
    if len(idx) == 3:
        tris.append((idx[0], idx[1], idx[2]))
    return np.asarray(tris, dtype=np.uint32)


def _seg_line_intersect(s: np.ndarray, e: np.ndarray, a: np.ndarray, b: np.ndarray) -> np.ndarray:
    d1 = e - s
    d2 = b - a
    denom = d1[0] * d2[1] - d1[1] * d2[0]
    if abs(denom) < 1e-12:
        return 0.5 * (s + e)
    t = ((a[0] - s[0]) * d2[1] - (a[1] - s[1]) * d2[0]) / denom
    return s + np.clip(t, 0.0, 1.0) * d1


def clip_poly_to_convex(subject: np.ndarray, clip_ccw: np.ndarray) -> np.ndarray:
    """Sutherland-Hodgman clipping of a 2D polygon against a CCW convex polygon."""
    out = [np.asarray(p, dtype=np.float64) for p in subject]
    n_clip = len(clip_ccw)
    for i in range(n_clip):
        if not out:
            return np.zeros((0, 2), dtype=np.float64)
        a = clip_ccw[i]
        b = clip_ccw[(i + 1) % n_clip]
        edge = b - a
        inp = out
        out = []
        s = inp[-1]
        s_in = (edge[0] * (s[1] - a[1]) - edge[1] * (s[0] - a[0])) >= -1e-9
        for e in inp:
            e_in = (edge[0] * (e[1] - a[1]) - edge[1] * (e[0] - a[0])) >= -1e-9
            if e_in:
                if not s_in:
                    out.append(_seg_line_intersect(s, e, a, b))
                out.append(e)
            elif s_in:
                out.append(_seg_line_intersect(s, e, a, b))
            s = e
            s_in = e_in
    if len(out) < 3:
        return np.zeros((0, 2), dtype=np.float64)
    cleaned = [out[0]]
    for p in out[1:]:
        if np.linalg.norm(p - cleaned[-1]) > 1e-6:
            cleaned.append(p)
    if len(cleaned) > 1 and np.linalg.norm(cleaned[0] - cleaned[-1]) <= 1e-6:
        cleaned.pop()
    return np.asarray(cleaned, dtype=np.float64) if len(cleaned) >= 3 else np.zeros((0, 2), dtype=np.float64)


def _clip_poly_halfplane(poly: List[np.ndarray], axis: int, val: float, keep_le: bool) -> List[np.ndarray]:
    """Clips a 2D polygon to coordinate `p[axis] <= val` (if keep_le) or `p[axis] >= val`."""
    if len(poly) < 3:
        return []
    out: List[np.ndarray] = []
    s = poly[-1]
    s_in = (s[axis] <= val + 1e-9) if keep_le else (s[axis] >= val - 1e-9)
    for e in poly:
        e_in = (e[axis] <= val + 1e-9) if keep_le else (e[axis] >= val - 1e-9)
        if e_in != s_in:
            denom = e[axis] - s[axis]
            t = (val - s[axis]) / denom if abs(denom) > 1e-12 else 0.5
            inter = s + np.clip(t, 0.0, 1.0) * (e - s)
            if e_in:
                out.append(inter)
                out.append(e)
            else:
                out.append(inter)
        elif e_in:
            out.append(e)
        s, s_in = e, e_in
    return out if len(out) >= 3 else []


def subtract_obbs_from_triangles(
    xy: np.ndarray,
    tris: np.ndarray,
    obbs: List[Tuple[float, float, float, float, float, float]],
) -> Tuple[np.ndarray, np.ndarray]:
    """Subtracts oriented 2D rectangles (cx, cy, half_u, half_v, ux, uy) from a 2D triangle soup.

    Used to punch clean architectural floor cutouts into CORRIDOR_SLAB (z=0.00 m) above the
    3 twin-bank recessed escalator shafts so the descending treads (z=-2.80..0.00 m) are visible!
    """
    polys: List[np.ndarray] = [xy[t].astype(np.float64) for t in tris]

    for cx, cy, hu, hv, ux, uy in obbs:
        vx, vy = -uy, ux
        c_vec = np.array([cx, cy], dtype=np.float64)
        next_polys: List[np.ndarray] = []
        for poly in polys:
            # Project polygon vertices into OBB local (u, v) frame
            rel = poly - c_vec
            u = rel[:, 0] * ux + rel[:, 1] * uy
            v = rel[:, 0] * vx + rel[:, 1] * vy
            if u.max() <= -hu + 1e-6 or u.min() >= hu - 1e-6 or v.max() <= -hv + 1e-6 or v.min() >= hv - 1e-6:
                next_polys.append(poly)
                continue
            rem = [np.array([u[k], v[k]], dtype=np.float64) for k in range(len(poly))]
            pieces_uv: List[List[np.ndarray]] = []
            # 1. u <= -hu
            p_left = _clip_poly_halfplane(rem, 0, -hu, keep_le=True)
            if p_left:
                pieces_uv.append(p_left)
            rem = _clip_poly_halfplane(rem, 0, -hu, keep_le=False)
            # 2. u >= +hu
            p_right = _clip_poly_halfplane(rem, 0, +hu, keep_le=False)
            if p_right:
                pieces_uv.append(p_right)
            rem = _clip_poly_halfplane(rem, 0, +hu, keep_le=True)
            # 3. v <= -hv
            p_bot = _clip_poly_halfplane(rem, 1, -hv, keep_le=True)
            if p_bot:
                pieces_uv.append(p_bot)
            rem = _clip_poly_halfplane(rem, 1, -hv, keep_le=False)
            # 4. v >= +hv (remaining interior is discarded)
            p_top = _clip_poly_halfplane(rem, 1, +hv, keep_le=False)
            if p_top:
                pieces_uv.append(p_top)

            for p_uv in pieces_uv:
                arr_uv = np.asarray(p_uv, dtype=np.float64)
                world = np.column_stack([
                    cx + arr_uv[:, 0] * ux + arr_uv[:, 1] * vx,
                    cy + arr_uv[:, 0] * uy + arr_uv[:, 1] * vy,
                ])
                if abs(polygon_signed_area(world)) > 1e-5:
                    next_polys.append(ensure_ccw(world))
        polys = next_polys

    out_pts: List[np.ndarray] = []
    out_tris: List[np.ndarray] = []
    v_off = 0
    for poly in polys:
        m = len(poly)
        if m < 3:
            continue
        out_pts.append(poly)
        # Convex fan triangulation (every clipped piece of a triangle is strictly convex)
        fan = np.empty((m - 2, 3), dtype=np.uint32)
        fan[:, 0] = v_off
        fan[:, 1] = np.arange(v_off + 1, v_off + m - 1, dtype=np.uint32)
        fan[:, 2] = np.arange(v_off + 2, v_off + m, dtype=np.uint32)
        out_tris.append(fan)
        v_off += m
    return np.vstack(out_pts), np.vstack(out_tris)


def fit_atom_concentric_center(furn_segs: np.ndarray) -> np.ndarray:
    """Fits exact concentric arc center of Atom amphitheater rows from floor2.bin['furn_xy']."""
    p0 = furn_segs[:, 0].astype(np.float64)
    p1 = furn_segs[:, 1].astype(np.float64)
    mids = 0.5 * (p0 + p1)
    dv = p1 - p0
    dl = np.linalg.norm(dv, axis=1)
    u = dv / np.maximum(dl[:, None], 1e-6)
    center = np.array([136.78, 101.93], dtype=np.float64)
    for _ in range(6):
        rv = mids - center
        r = np.linalg.norm(rv, axis=1)
        rh = rv / np.maximum(r[:, None], 1e-6)
        tang = (np.abs(np.sum(u * rh, axis=1)) < 0.35) & (dl > 0.3)
        if np.sum(tang) < 10:
            break
        A = u[tang]
        b = np.sum(u[tang] * mids[tang], axis=1)
        center, *_ = np.linalg.lstsq(A, b, rcond=None)
    return center


def add_extruded_tri_mesh(
    xy: np.ndarray,
    tris: np.ndarray,
    z_min: float,
    z_max: float,
    top_batch: Optional[MeshBatch],
    side_batch: Optional[MeshBatch],
    ao_bot: float = 0.78,
    ao_top: float = 1.0,
    weld_tol: float = 1e-4,
    emit_rim_batch: Optional[MeshBatch] = None,
    rim_height: float = 0.04,
    rim_width: float = 0.16,
) -> Dict[str, int]:
    """Welds vertices at `weld_tol`, enforces CCW top cap, extracts clean boundary half-edges, and extrudes sidewalls."""
    xy64 = np.asarray(xy, dtype=np.float64)
    tris_arr = np.asarray(tris, dtype=np.int64).reshape(-1, 3)

    scale = round(1.0 / weld_tol)
    q = np.round(xy64 * scale).astype(np.int64)
    _, first_idx, inv = np.unique(q, axis=0, return_index=True, return_inverse=True)
    welded_xy = xy64[first_idx]
    w_tris = inv[tris_arr]

    p0 = welded_xy[w_tris[:, 0]]
    p1 = welded_xy[w_tris[:, 1]]
    p2 = welded_xy[w_tris[:, 2]]
    signed_area = 0.5 * ((p1[:, 0] - p0[:, 0]) * (p2[:, 1] - p0[:, 1]) - (p2[:, 0] - p0[:, 0]) * (p1[:, 1] - p0[:, 1]))
    valid = (
        (w_tris[:, 0] != w_tris[:, 1])
        & (w_tris[:, 1] != w_tris[:, 2])
        & (w_tris[:, 2] != w_tris[:, 0])
        & (np.abs(signed_area) > 1e-10)
    )
    w_tris = w_tris[valid]
    cw_mask = signed_area[valid] < 0.0
    if np.any(cw_mask):
        w_tris = w_tris.copy()
        w_tris[cw_mask, 1], w_tris[cw_mask, 2] = w_tris[cw_mask, 2].copy(), w_tris[cw_mask, 1].copy()

    if top_batch is not None and len(w_tris) > 0:
        n_v = len(welded_xy)
        pos_top = np.empty((n_v, 3), dtype=np.float32)
        pos_top[:, 0:2] = welded_xy.astype(np.float32)
        pos_top[:, 2] = z_max
        nrm_top = np.zeros((n_v, 3), dtype=np.float32)
        nrm_top[:, 2] = 1.0
        top_batch.add(pos_top, nrm_top, w_tris.astype(np.uint32))

    edge_counts: Counter[Tuple[int, int]] = Counter()
    for a, b, c in w_tris:
        ia, ib, ic = int(a), int(b), int(c)
        edge_counts[(ia, ib)] += 1
        edge_counts[(ib, ic)] += 1
        edge_counts[(ic, ia)] += 1

    non_manifold = sum(1 for cnt in edge_counts.values() if cnt > 1)
    bnd_edges = [(u, v) for (u, v) in edge_counts.keys() if (v, u) not in edge_counts]

    if side_batch is not None and bnd_edges and z_max > z_min + 1e-5:
        ne = len(bnd_edges)
        u_idx = np.fromiter((e[0] for e in bnd_edges), dtype=np.int64, count=ne)
        v_idx = np.fromiter((e[1] for e in bnd_edges), dtype=np.int64, count=ne)
        pu = welded_xy[u_idx]
        pv = welded_xy[v_idx]
        d = pv - pu
        seg_len = np.linalg.norm(d, axis=1)
        keep = seg_len > 1e-6
        pu, pv, d, seg_len = pu[keep], pv[keep], d[keep], seg_len[keep]
        m = len(pu)
        if m > 0:
            nx = (d[:, 1] / seg_len).astype(np.float32)
            ny = (-d[:, 0] / seg_len).astype(np.float32)

            pos = np.empty((m * 4, 3), dtype=np.float32)
            pos[0::4, 0:2] = pu; pos[0::4, 2] = z_min
            pos[1::4, 0:2] = pv; pos[1::4, 2] = z_min
            pos[2::4, 0:2] = pv; pos[2::4, 2] = z_max
            pos[3::4, 0:2] = pu; pos[3::4, 2] = z_max

            nrm = np.zeros((m * 4, 3), dtype=np.float32)
            nrm[0::4, 0] = nx; nrm[0::4, 1] = ny
            nrm[1::4, 0] = nx; nrm[1::4, 1] = ny
            nrm[2::4, 0] = nx; nrm[2::4, 1] = ny
            nrm[3::4, 0] = nx; nrm[3::4, 1] = ny

            ao = np.empty(m * 4, dtype=np.float32)
            ao[0::4] = ao_bot; ao[1::4] = ao_bot
            ao[2::4] = ao_top; ao[3::4] = ao_top

            base = np.arange(m, dtype=np.uint32) * 4
            idx = np.empty((m, 6), dtype=np.uint32)
            idx[:, 0] = base; idx[:, 1] = base + 1; idx[:, 2] = base + 2
            idx[:, 3] = base; idx[:, 4] = base + 2; idx[:, 5] = base + 3
            side_batch.add(pos, nrm, idx.ravel(), ao)

            if emit_rim_batch is not None:
                inward = np.column_stack([-nx * rim_width, -ny * rim_width])
                rpos = np.empty((m * 4, 3), dtype=np.float32)
                rpos[0::4, 0:2] = pu + inward; rpos[0::4, 2] = z_max + rim_height
                rpos[1::4, 0:2] = pv + inward; rpos[1::4, 2] = z_max + rim_height
                rpos[2::4, 0:2] = pv; rpos[2::4, 2] = z_max + rim_height
                rpos[3::4, 0:2] = pu; rpos[3::4, 2] = z_max + rim_height
                rnrm = np.zeros((m * 4, 3), dtype=np.float32)
                rnrm[:, 2] = 1.0
                ridx = np.empty((m, 6), dtype=np.uint32)
                ridx[:, 0] = base; ridx[:, 1] = base + 2; ridx[:, 2] = base + 1
                ridx[:, 3] = base; ridx[:, 4] = base + 3; ridx[:, 5] = base + 2
                emit_rim_batch.add(rpos, rnrm, ridx.ravel())

    return {
        "welded_verts": len(welded_xy),
        "tris": len(w_tris),
        "bnd_edges": len(bnd_edges),
        "non_manifold": non_manifold,
    }


def add_oriented_box(
    batch: MeshBatch,
    cx: float,
    cy: float,
    z0: float,
    z1: float,
    length_u: float,
    width_v: float,
    ux: float = 1.0,
    uy: float = 0.0,
    ao_bot: float = 0.80,
    ao_top: float = 1.0,
    top_batch: Optional[MeshBatch] = None,
) -> None:
    """Adds a watertight oriented 3D box along local axes u=(ux,uy), v=(-uy,ux)."""
    vx, vy = -uy, ux
    hu, hv = 0.5 * length_u, 0.5 * width_v
    c2d = np.array([
        [cx - hu * ux - hv * vx, cy - hu * uy - hv * vy],
        [cx + hu * ux - hv * vx, cy + hu * uy - hv * vy],
        [cx + hu * ux + hv * vx, cy + hu * uy + hv * vy],
        [cx - hu * ux + hv * vx, cy - hu * uy + hv * vy],
    ], dtype=np.float32)

    t_pos = np.column_stack([c2d, np.full(4, z1, dtype=np.float32)])
    t_nrm = np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (4, 1))
    t_idx = np.array([0, 1, 2, 0, 2, 3], dtype=np.uint32)
    (top_batch if top_batch is not None else batch).add(t_pos, t_nrm, t_idx)

    s_pos = np.empty((16, 3), dtype=np.float32)
    s_nrm = np.zeros((16, 3), dtype=np.float32)
    s_ao = np.empty(16, dtype=np.float32)
    s_idx = np.empty(24, dtype=np.uint32)
    face_norms = [(-vx, -vy), (ux, uy), (vx, vy), (-ux, -uy)]
    for fi in range(4):
        p0, p1 = c2d[fi], c2d[(fi + 1) % 4]
        nx, ny = face_norms[fi]
        k = fi * 4
        s_pos[k + 0] = [p0[0], p0[1], z0]
        s_pos[k + 1] = [p1[0], p1[1], z0]
        s_pos[k + 2] = [p1[0], p1[1], z1]
        s_pos[k + 3] = [p0[0], p0[1], z1]
        s_nrm[k : k + 4, 0] = nx
        s_nrm[k : k + 4, 1] = ny
        s_ao[k + 0] = ao_bot; s_ao[k + 1] = ao_bot
        s_ao[k + 2] = ao_top; s_ao[k + 3] = ao_top
        s_idx[fi * 6 : fi * 6 + 6] = [k, k + 1, k + 2, k, k + 2, k + 3]
    batch.add(s_pos, s_nrm, s_idx, s_ao)


def add_flat_strip(batch: MeshBatch, p0: np.ndarray, p1: np.ndarray, width: float, z: float) -> None:
    """Adds a crisp 2-triangle flat threshold strip at elevation z."""
    d = p1 - p0
    L = float(np.linalg.norm(d))
    if L < 1e-4:
        return
    nx, ny = float(-d[1] / L) * (0.5 * width), float(d[0] / L) * (0.5 * width)
    pos = np.array([
        [p0[0] - nx, p0[1] - ny, z],
        [p1[0] - nx, p1[1] - ny, z],
        [p1[0] + nx, p1[1] + ny, z],
        [p0[0] + nx, p0[1] + ny, z],
    ], dtype=np.float32)
    nrm = np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (4, 1))
    idx = np.array([0, 1, 2, 0, 2, 3], dtype=np.uint32)
    batch.add(pos, nrm, idx)


def add_segment_ribbon_box(
    batch: MeshBatch,
    p0: np.ndarray,
    p1: np.ndarray,
    thickness: float,
    z0: float,
    z1: float,
    ao_bot: float = 0.82,
    ao_top: float = 1.0,
) -> None:
    d = p1 - p0
    L = float(np.linalg.norm(d))
    if L < 1e-4:
        return
    ux, uy = float(d[0] / L), float(d[1] / L)
    cx, cy = float(0.5 * (p0[0] + p1[0])), float(0.5 * (p0[1] + p1[1]))
    add_oriented_box(batch, cx, cy, z0, z1, L, thickness, ux, uy, ao_bot=ao_bot, ao_top=ao_top)


def add_wall_strip_quad(
    batch: MeshBatch,
    p0: np.ndarray,
    p1: np.ndarray,
    z0: float,
    z1: float,
    ao_bot: float = 0.86,
    ao_top: float = 1.0,
) -> None:
    """Adds an outward CCW vertical quad for directed edge p0 -> p1."""
    d = p1 - p0
    L = float(np.linalg.norm(d))
    if L < 1e-5:
        return
    nx, ny = float(d[1] / L), float(-d[0] / L)
    pos = np.array([
        [p0[0], p0[1], z0],
        [p1[0], p1[1], z0],
        [p1[0], p1[1], z1],
        [p0[0], p0[1], z1],
    ], dtype=np.float32)
    nrm = np.tile(np.array([[nx, ny, 0.0]], dtype=np.float32), (4, 1))
    ao = np.array([ao_bot, ao_bot, ao_top, ao_top], dtype=np.float32)
    idx = np.array([0, 1, 2, 0, 2, 3], dtype=np.uint32)
    batch.add(pos, nrm, idx, ao)


def add_sloped_quad(
    batch: MeshBatch,
    p00: Sequence[float],
    p10: Sequence[float],
    p11: Sequence[float],
    p01: Sequence[float],
    ao_vals: Tuple[float, float, float, float] = (1.0, 1.0, 1.0, 1.0),
) -> None:
    pts = np.asarray([p00, p10, p11, p01], dtype=np.float32)
    n = np.cross(pts[1] - pts[0], pts[2] - pts[0])
    nl = float(np.linalg.norm(n))
    n = (n / nl) if nl > 1e-6 else np.array([0.0, 0.0, 1.0], dtype=np.float32)
    nrm = np.tile(n.reshape(1, 3), (4, 1))
    idx = np.array([0, 1, 2, 0, 2, 3], dtype=np.uint32)
    batch.add(pts, nrm, idx, np.asarray(ao_vals, dtype=np.float32))


# ---------------------------------------------------------------------------
# Order-Safe Room Component Classifier
# ---------------------------------------------------------------------------

@dataclass
class RoomComponent:
    index: int
    tri_indices: np.ndarray
    hex_color: str
    semantic: str
    bbox_min: np.ndarray
    bbox_max: np.ndarray


def classify_room_components(
    room_xy: np.ndarray, room_idx: np.ndarray, room_rgb: np.ndarray
) -> List[RoomComponent]:
    tris = room_idx.reshape(-1, 3)
    adj: Dict[int, List[int]] = defaultdict(list)
    for ti, (a, b, c) in enumerate(tris):
        adj[int(a)].append(ti); adj[int(b)].append(ti); adj[int(c)].append(ti)

    seen = [False] * len(tris)
    raw_comps: List[Tuple[int, np.ndarray, str, np.ndarray, np.ndarray]] = []
    for ti in range(len(tris)):
        if seen[ti]:
            continue
        stack = [ti]; seen[ti] = True; comp_tris: List[int] = []
        while stack:
            cur = stack.pop(); comp_tris.append(cur)
            for v in tris[cur]:
                for nt in adj[int(v)]:
                    if not seen[nt]:
                        seen[nt] = True; stack.append(nt)
        comp_tris.sort()
        tri_arr = tris[comp_tris]
        rgb0 = room_rgb[tri_arr[0, 0]]
        hexc = "#{:02x}{:02x}{:02x}".format(int(rgb0[0]), int(rgb0[1]), int(rgb0[2]))
        pts = room_xy[tri_arr.ravel()]
        raw_comps.append((comp_tris[0], tri_arr, hexc, pts.min(axis=0), pts.max(axis=0)))

    result: List[RoomComponent] = []
    seen_corridor = False
    i = 0
    while i < len(raw_comps):
        _, tri_arr, hexc, bmin, bmax = raw_comps[i]
        if hexc == "#0f9d8a" and i + 1 < len(raw_comps) and raw_comps[i + 1][2] == "#ffffff":
            _, n_tris, n_hex, nbmin, nbmax = raw_comps[i + 1]
            if (
                nbmin[0] >= bmin[0] - 0.25 and nbmin[1] >= bmin[1] - 0.25
                and nbmax[0] <= bmax[0] + 0.25 and nbmax[1] <= bmax[1] + 0.25
            ):
                result.append(RoomComponent(i, tri_arr, hexc, "BOOTH_2D_FOOTPRINT", bmin, bmax))
                result.append(RoomComponent(i + 1, n_tris, n_hex, "BOOTH_2D_FOOTPRINT", nbmin, nbmax))
                i += 2
                continue

        if hexc == "#f7fbfb":
            sem = "CORRIDOR_SLAB"; seen_corridor = True
        elif hexc == "#daeeec":
            sem = "SERVICE_ISLAND_MASSING" if seen_corridor else "OUTER_SHELL_BASE"
        elif hexc == "#0f9d8a":
            sem = "HALL_TEAL"
        elif hexc in ("#c8ebe6", "#249ba0"):
            sem = "HALL_FOYER"
        elif hexc == "#7c3aed":
            sem = "SHELTER_PURPLE"
        elif hexc == "#aeb6be":
            sem = "PUBLIC_WC"
        elif hexc == "#1ea7e1":
            sem = "SERVICE_STRIP"
        else:
            sem = "HALL_FOYER"

        result.append(RoomComponent(i, tri_arr, hexc, sem, bmin, bmax))
        i += 1
    return result


# ---------------------------------------------------------------------------
# Complete Programmatic Floor-2 3D Builder
# ---------------------------------------------------------------------------

def build_floor2_scene(
    floor2_bin_path: Path,
    meta_json_path: Path,
    places_json_path: Path,
    event_map_json_path: Optional[Path] = None,
) -> Tuple[List[MeshBatch], Dict[str, object]]:
    t0 = time.perf_counter()
    tensors = load_floor2_bin(floor2_bin_path)
    meta = json.loads(meta_json_path.read_text(encoding="utf-8"))
    places = json.loads(places_json_path.read_text(encoding="utf-8"))
    event_map = (
        json.loads(event_map_json_path.read_text(encoding="utf-8"))
        if event_map_json_path and event_map_json_path.exists()
        else None
    )

    # Canonical PBR materials matching programmatic_3d_floor2_spec.md Section 1.0
    m_plinth_top = MaterialSpec("OuterPlinthTop", "#E4EFEF", roughness=0.90)
    m_plinth_side = MaterialSpec("OuterPlinthSide", "#C3DFDC", roughness=0.88)
    m_slab_top = MaterialSpec("CorridorSlabTop", "#F7FBFB", roughness=0.82, is_floor_grid=True)
    m_slab_side = MaterialSpec("CorridorSlabSide", "#D6E5E5", roughness=0.85)
    m_foyer_plenary = MaterialSpec("FoyerPlenary", "#C8EBE6", roughness=0.85)
    m_foyer_zima = MaterialSpec("FoyerZima", "#249BA0", roughness=0.80)
    m_service_blue = MaterialSpec("ServiceStripBlue", "#1EA7E1", roughness=0.68)
    m_service_desk = MaterialSpec("ServiceFurniture", "#FFFFFF", roughness=0.55)
    m_wc_top = MaterialSpec("PublicWCTop", "#AEB6BE", roughness=0.82)
    m_wc_side = MaterialSpec("PublicWCSide", "#959FA8", roughness=0.84)
    m_island_top = MaterialSpec("ServiceIslandTop", "#DAEEEC", roughness=0.86)
    m_island_side = MaterialSpec("ServiceIslandSide", "#C7E1DF", roughness=0.85, rim_top_z=3.60)
    m_island_rim = MaterialSpec("ServiceIslandParapet", "#B8D8D5", roughness=0.78)
    m_wall_top = MaterialSpec("ArchWallTop", "#B0BECB", roughness=0.76)
    m_wall_side = MaterialSpec("ArchWallSide", "#94A3B8", roughness=0.78, rim_top_z=3.80)
    m_door_thresh = MaterialSpec("DoorThreshold", "#94A3B8", roughness=0.55, metallic=0.25)
    m_portal_frame = MaterialSpec("CarvedPortalTeal", "#0F9D8A", roughness=0.45, metallic=0.15)
    m_hall_carpet = MaterialSpec("HallAcousticCarpet", "#D5F0EC", roughness=0.90)
    m_hall_plinth = MaterialSpec("HallBasePlinth", "#0B7A6B", roughness=0.65)
    m_hall_glass = MaterialSpec(
        "HallTintedGlass", "#0F9D8A", alpha=0.32, metallic=0.10, roughness=0.18, double_sided=True
    )
    m_hall_cornice = MaterialSpec("HallAccentCornice", "#0F9D8A", roughness=0.45, rim_top_z=4.20)
    m_hall_crown = MaterialSpec("HallCrownRim", "#5EEAD4", roughness=0.35)
    m_hall_ceil = MaterialSpec(
        "HallCeilingGlass", "#0F9D8A", alpha=0.14, metallic=0.05, roughness=0.25, double_sided=True
    )
    m_atom_ceil = MaterialSpec(
        "AtomOculusGlass", "#0F9D8A", alpha=0.06, metallic=0.05, roughness=0.25, double_sided=True
    )
    m_stage_wood = MaterialSpec("StageWarmWood", "#D8C2A6", roughness=0.70)
    m_atom_tier_top = MaterialSpec("AtomTierFloor", "#E6F4F1", roughness=0.78)
    m_atom_tier_riser = MaterialSpec("AtomTierRiser", "#8AB5AF", roughness=0.82)
    m_atom_seat = MaterialSpec("AtomSeatBench", "#C89D7C", roughness=0.70)
    m_atom_aisle = MaterialSpec("AtomAisleCurb", "#0F766E", roughness=0.55)
    m_shelter_carpet = MaterialSpec("ShelterCarpet", "#EDE9FE", roughness=0.90)
    m_shelter_plinth = MaterialSpec("ShelterBasePlinth", "#5B21B6", roughness=0.65)
    m_shelter_glass = MaterialSpec(
        "ShelterGlass", "#7C3AED", alpha=0.36, metallic=0.10, roughness=0.20, double_sided=True
    )
    m_shelter_cornice = MaterialSpec("ShelterCornice", "#7C3AED", roughness=0.48, rim_top_z=4.00)
    m_shelter_ceil = MaterialSpec(
        "ShelterCeiling", "#7C3AED", alpha=0.16, roughness=0.25, double_sided=True
    )
    m_booth_plinth = MaterialSpec("BoothCarpetPlinth", "#E6F5F4", roughness=0.85)
    m_booth_wall = MaterialSpec("BoothPartitionWhite", "#FFFFFF", roughness=0.62, rim_top_z=2.80)
    m_booth_fascia = MaterialSpec("BoothTealFascia", "#0F9D8A", roughness=0.45)
    m_booth_counter_top = MaterialSpec("BoothCounterTop", "#249BA0", roughness=0.48)
    m_esc_shaft = MaterialSpec("EscalatorShaftDark", "#1E293B", roughness=0.82)
    m_esc_bottom = MaterialSpec("EscalatorShaftBottom", "#0F172A", roughness=0.90)
    m_esc_step = MaterialSpec("EscalatorAluminumStep", "#CBD5E1", roughness=0.42, metallic=0.35)
    m_esc_comb = MaterialSpec("EscalatorCombYellow", "#FACC15", roughness=0.50)
    m_esc_glass = MaterialSpec(
        "EscalatorBalustradeGlass", "#94A3B8", alpha=0.30, roughness=0.16, double_sided=True
    )
    m_esc_rail = MaterialSpec("EscalatorHandrail", "#1E293B", roughness=0.40)
    m_esc_up = MaterialSpec("EscalatorChevronUp", "#38B2AC", roughness=0.35)
    m_esc_down = MaterialSpec("EscalatorChevronDown", "#60A5FA", roughness=0.35)

    batches: Dict[str, MeshBatch] = {}

    def get_batch(node_name: str, mat: MaterialSpec) -> MeshBatch:
        key = f"{node_name}__{mat.name}"
        if key not in batches:
            batches[key] = MeshBatch(node_name=node_name, material=mat)
        return batches[key]

    # Escalator cutout OBBs so recessed shafts cut cleanly through CORRIDOR_SLAB & OUTER_SHELL_BASE
    esc_cutouts = [
        (ex, ey, 0.5 * run_len - 1.35, 0.5 * total_w, ux, uy)
        for _, ex, ey, run_len, total_w, ux, uy in ESCALATOR_SPECS
    ]

    # ------------------------------------------------------------------
    # 1. Room Components (Layers 0, 1a, 1b, 1c, 2a)
    # ------------------------------------------------------------------
    room_xy = tensors["room_xy"]
    room_idx = tensors["room_idx"]
    room_rgb = tensors["room_rgb"]
    comps = classify_room_components(room_xy, room_idx, room_rgb)

    stats: Dict[str, object] = {
        "room_components_total": len(comps),
        "service_islands": 0,
        "booth_2d_pairs_suppressed": 0,
        "public_wc_cores": 0,
    }

    for comp in comps:
        if comp.semantic == "OUTER_SHELL_BASE":
            # Invariant #1: NEVER solid-extrude outer shell over corridors!
            cut_xy, cut_tris = subtract_obbs_from_triangles(room_xy, comp.tri_indices, esc_cutouts)
            add_extruded_tri_mesh(
                cut_xy,
                cut_tris,
                z_min=-0.35,
                z_max=-0.02,
                top_batch=get_batch("OuterShellPlinth", m_plinth_top),
                side_batch=get_batch("OuterShellPlinth", m_plinth_side),
                ao_bot=0.86,
            )
        elif comp.semantic == "CORRIDOR_SLAB":
            # Subtract the 3 escalator shafts so recessed descending treads are cleanly exposed!
            cut_xy, cut_tris = subtract_obbs_from_triangles(room_xy, comp.tri_indices, esc_cutouts)
            add_extruded_tri_mesh(
                cut_xy,
                cut_tris,
                z_min=-0.30,
                z_max=0.00,
                top_batch=get_batch("CorridorFloorSlab", m_slab_top),
                side_batch=get_batch("CorridorFloorSlab", m_slab_side),
                ao_bot=0.84,
            )
        elif comp.semantic == "SERVICE_ISLAND_MASSING":
            stats["service_islands"] = int(stats["service_islands"]) + 1
            add_extruded_tri_mesh(
                room_xy,
                comp.tri_indices,
                z_min=0.00,
                z_max=3.60,
                top_batch=get_batch("ServiceIslands", m_island_top),
                side_batch=get_batch("ServiceIslands", m_island_side),
                ao_bot=0.78,
                emit_rim_batch=get_batch("ServiceIslands", m_island_rim),
                rim_height=0.02,
                rim_width=0.18,
            )
        elif comp.semantic == "HALL_FOYER":
            mat = m_foyer_zima if comp.hex_color == "#249ba0" else m_foyer_plenary
            add_extruded_tri_mesh(
                room_xy,
                comp.tri_indices,
                z_min=0.00,
                z_max=0.025,
                top_batch=get_batch("FoyersAndServices", mat),
                side_batch=get_batch("FoyersAndServices", mat),
                ao_bot=0.95,
            )
        elif comp.semantic == "PUBLIC_WC":
            stats["public_wc_cores"] = int(stats["public_wc_cores"]) + 1
            add_extruded_tri_mesh(
                room_xy,
                comp.tri_indices,
                z_min=0.00,
                z_max=3.20,
                top_batch=get_batch("PublicWCs", m_wc_top),
                side_batch=get_batch("PublicWCs", m_wc_side),
                ao_bot=0.78,
            )
        elif comp.semantic == "SERVICE_STRIP":
            add_extruded_tri_mesh(
                room_xy,
                comp.tri_indices,
                z_min=0.00,
                z_max=0.15,
                top_batch=get_batch("FoyersAndServices", m_service_blue),
                side_batch=get_batch("FoyersAndServices", m_service_blue),
                ao_bot=0.88,
            )
        elif comp.semantic == "BOOTH_2D_FOOTPRINT":
            stats["booth_2d_pairs_suppressed"] = int(stats["booth_2d_pairs_suppressed"]) + 1

    # Populate Partnering 20 B2B tables & Consultation desks on Layer 1b
    b_serv_desk = get_batch("FoyersAndServices", m_service_desk)
    b_serv_top = get_batch("FoyersAndServices", m_booth_counter_top)
    for tx in np.linspace(4.0, 44.0, 20):
        add_oriented_box(b_serv_desk, float(tx), 125.0, 0.15, 0.75, 0.90, 0.90, top_batch=b_serv_top)
    for ty in np.linspace(88.0, 111.0, 6):
        add_oriented_box(b_serv_desk, -130.8, float(ty), 0.15, 0.95, 0.75, 1.45, top_batch=b_serv_top)

    # ------------------------------------------------------------------
    # 2. Welded Architectural Walls (Layer 3a) — Invariant #2
    # ------------------------------------------------------------------
    wall_stats = add_extruded_tri_mesh(
        tensors["wall_xy"],
        tensors["wall_idx"].reshape(-1, 3),
        z_min=0.00,
        z_max=3.80,
        top_batch=get_batch("ArchitecturalWalls", m_wall_top),
        side_batch=get_batch("ArchitecturalWalls", m_wall_side),
        ao_bot=0.76,
        weld_tol=1e-4,
    )
    stats["wall_topology"] = wall_stats

    # ------------------------------------------------------------------
    # 3. Door Thresholds & 9 Carved NW Conference Portal Frames (Layer 3b)
    # ------------------------------------------------------------------
    door_segs = tensors["door_xy"].reshape(-1, 2, 2)
    b_thresh = get_batch("CarvedDoorPortals", m_door_thresh)
    b_portal = get_batch("CarvedDoorPortals", m_portal_frame)
    regular_doors = door_segs[:-9] if len(door_segs) >= 9 else door_segs
    carved_doors = door_segs[-9:] if len(door_segs) >= 9 else np.zeros((0, 2, 2))

    for seg in regular_doors:
        add_flat_strip(b_thresh, seg[0], seg[1], width=0.16, z=0.015)

    for seg in carved_doors:
        p0, p1 = seg[0].astype(np.float64), seg[1].astype(np.float64)
        d = p1 - p0
        L = float(np.linalg.norm(d))
        if L < 0.5:
            continue
        u = d / L
        mid = 0.5 * (p0 + p1)
        add_oriented_box(b_portal, float(p0[0]), float(p0[1]), 0.00, 3.80, 0.18, 0.36, float(u[0]), float(u[1]), ao_bot=0.80)
        add_oriented_box(b_portal, float(p1[0]), float(p1[1]), 0.00, 3.80, 0.18, 0.36, float(u[0]), float(u[1]), ao_bot=0.80)
        add_oriented_box(b_portal, float(mid[0]), float(mid[1]), 2.65, 3.80, L + 0.18, 0.34, float(u[0]), float(u[1]), ao_bot=0.92)
        add_flat_strip(b_thresh, p0, p1, width=0.28, z=0.015)

    # ------------------------------------------------------------------
    # 4. Active Biotech Halls (4a), Atom Amphitheater (4b), Shelter (4c)
    # ------------------------------------------------------------------
    halls_list = event_map["halls"] if event_map and "halls" in event_map else []
    carved_pts = np.array([[c[2], c[3], c[4]] for c in CARVED_DOOR_CENTERS], dtype=np.float64)

    def _split_edge_for_doors(a: np.ndarray, b: np.ndarray) -> List[Tuple[np.ndarray, np.ndarray]]:
        d = b - a
        L = float(np.linalg.norm(d))
        if L < 0.2:
            return []
        u = d / L
        cuts: List[Tuple[float, float]] = []
        for cx, cy, dw in carved_pts:
            rel = np.array([cx, cy]) - a
            proj = float(np.dot(rel, u))
            if proj < -dw * 0.6 or proj > L + dw * 0.6:
                continue
            perp = float(np.linalg.norm(rel - proj * u))
            if perp <= 1.25:
                lo, hi = max(0.0, proj - 0.5 * dw - 0.10), min(L, proj + 0.5 * dw + 0.10)
                if hi > lo + 0.05:
                    cuts.append((lo, hi))
        if not cuts:
            return [(a, b)]
        cuts.sort()
        segs: List[Tuple[np.ndarray, np.ndarray]] = []
        cur = 0.0
        for lo, hi in cuts:
            if lo > cur + 0.08:
                segs.append((a + cur * u, a + lo * u))
            cur = max(cur, hi)
        if L > cur + 0.08:
            segs.append((a + cur * u, b))
        return segs

    atom_poly_ccw: Optional[np.ndarray] = None
    hall_count = 0

    for h in halls_list:
        hid = h["id"]
        poly = ensure_ccw(np.asarray(h["polygonLocal"], dtype=np.float64))
        is_shelter = hid == "ukrytie"
        is_atom = hid == "atom"
        z_top = 4.00 if is_shelter else 4.20
        node = "ShelterUkrytie" if is_shelter else ("AtomAmphitheater" if is_atom else "BiotechHalls")

        if is_atom:
            atom_poly_ccw = poly
        hall_count += 1

        mat_carpet = m_shelter_carpet if is_shelter else m_hall_carpet
        mat_plinth = m_shelter_plinth if is_shelter else m_hall_plinth
        mat_glass = m_shelter_glass if is_shelter else m_hall_glass
        mat_cornice = m_shelter_cornice if is_shelter else m_hall_cornice
        mat_ceil = m_shelter_ceil if is_shelter else (m_atom_ceil if is_atom else m_hall_ceil)

        tris_poly = ear_clip_triangulate(poly)
        n_p = len(poly)
        pos_floor = np.column_stack([poly.astype(np.float32), np.full(n_p, 0.015, dtype=np.float32)])
        nrm_up = np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (n_p, 1))
        get_batch(node, mat_carpet).add(pos_floor, nrm_up, tris_poly.ravel())

        pos_ceil = np.column_stack([poly.astype(np.float32), np.full(n_p, z_top, dtype=np.float32)])
        get_batch(node, mat_ceil).add(pos_ceil, nrm_up, tris_poly.ravel())

        b_plinth = get_batch(node, mat_plinth)
        b_glass = get_batch(node, mat_glass)
        b_cornice = get_batch(node, mat_cornice)
        b_crown = get_batch(node, m_hall_crown)
        z_glass_top = z_top - 0.25

        for ei in range(n_p):
            p0, p1 = poly[ei], poly[(ei + 1) % n_p]
            for s0, s1 in _split_edge_for_doors(p0, p1):
                seg_len = float(np.linalg.norm(s1 - s0))
                if seg_len < 0.08:
                    continue
                add_segment_ribbon_box(b_plinth, s0, s1, thickness=0.14, z0=0.00, z1=0.75, ao_bot=0.78)
                add_wall_strip_quad(b_glass, s0, s1, z0=0.75, z1=z_glass_top, ao_bot=0.92)
                if seg_len >= 1.8:
                    n_mul = max(1, int(seg_len // 2.40))
                    u_dir = (s1 - s0) / seg_len
                    for mi in range(1, n_mul + 1):
                        mp = s0 + ((mi * seg_len) / (n_mul + 1)) * u_dir
                        add_oriented_box(
                            b_plinth, float(mp[0]), float(mp[1]), 0.75, z_glass_top,
                            0.08, 0.14, float(u_dir[0]), float(u_dir[1]), ao_bot=0.90,
                        )
                add_segment_ribbon_box(b_cornice, s0, s1, thickness=0.18, z0=z_glass_top, z1=z_top, ao_bot=0.92)
                if not is_shelter:
                    add_segment_ribbon_box(b_crown, s0, s1, thickness=0.08, z0=z_top, z1=z_top + 0.04, ao_bot=1.0)

        if hid == "plenary":
            add_oriented_box(
                get_batch("BiotechHalls", m_hall_plinth),
                3.4, 181.5, 0.015, 0.65, 28.0, 7.2, 1.0, 0.0, ao_bot=0.82,
                top_batch=get_batch("BiotechHalls", m_stage_wood),
            )

    stats["halls_extruded"] = hall_count

    # ------------------------------------------------------------------
    # 4b. Hero Geometry: Зал «Атом» 12-Tier Stepped Amphitheater from furn_xy
    # ------------------------------------------------------------------
    furn_segs = tensors["furn_xy"].reshape(-1, 2, 2)
    atom_center = fit_atom_concentric_center(furn_segs)
    # Compute exact radial span strictly inside the Atom D-polygon so all 12 tiers populate cleanly
    furn_mids = 0.5 * (furn_segs[:, 0].astype(np.float64) + furn_segs[:, 1].astype(np.float64))
    r_all = np.linalg.norm(furn_mids - atom_center, axis=1)
    r_stage = float(max(10.4, np.floor(r_all.min() - 0.8)))  # ~18.0 m semicircular stage/arena
    poly_max_r = (
        float(np.linalg.norm(atom_poly_ccw - atom_center, axis=1).max())
        if atom_poly_ccw is not None
        else float(r_all.max())
    )
    r_max_tier = min(float(r_all.max()), poly_max_r - 0.15)
    tier_pitch_r = (r_max_tier - r_stage) / ATOM_TIER_COUNT

    atom_stats: Dict[str, object] = {
        "center_local": [round(float(atom_center[0]), 3), round(float(atom_center[1]), 3)],
        "r_stage": round(r_stage, 2),
        "tier_pitch_r": round(tier_pitch_r, 3),
        "tiers": 0,
        "tangential_seats": 0,
        "radial_aisles": 0,
        "total_furn_segments": int(len(furn_segs)),
    }

    if atom_poly_ccw is not None:
        b_stage_top = get_batch("AtomAmphitheater", m_stage_wood)
        b_stage_side = get_batch("AtomAmphitheater", m_hall_plinth)
        b_tier_top = get_batch("AtomAmphitheater", m_atom_tier_top)
        b_tier_riser = get_batch("AtomAmphitheater", m_atom_tier_riser)
        b_seat = get_batch("AtomAmphitheater", m_atom_seat)
        b_aisle = get_batch("AtomAmphitheater", m_atom_aisle)

        # Raised semicircular presentation stage podium (r <= 11.5 m) near eastern flat chord
        n_arc = 48
        angles = np.linspace(0.0, 2.0 * math.pi, n_arc, endpoint=False)
        stage_circle = np.column_stack([
            atom_center[0] + 11.2 * np.cos(angles),
            atom_center[1] + 11.2 * np.sin(angles),
        ])
        stage_clipped = clip_poly_to_convex(stage_circle, atom_poly_ccw)
        if len(stage_clipped) >= 3:
            stage_tris = ear_clip_triangulate(stage_clipped)
            add_extruded_tri_mesh(
                stage_clipped, stage_tris, z_min=0.015, z_max=0.45,
                top_batch=b_stage_top, side_batch=b_stage_side, ao_bot=0.80,
            )

        # 12 Concentric Stepped Annular Tiers (k = 0..11, z = 0.25..3.00 m)
        n_sec = 54
        theta = np.linspace(0.0, 2.0 * math.pi, n_sec + 1)
        for k in range(ATOM_TIER_COUNT):
            r_in = r_stage + k * tier_pitch_r
            r_out = r_in + tier_pitch_r
            z_tier = 0.25 + k * ATOM_TIER_STEP_Z
            z_base = max(0.015, z_tier - ATOM_TIER_STEP_Z)
            tier_had_geo = False
            for si in range(n_sec):
                t0_a, t1_a = theta[si], theta[si + 1]
                quad = np.array([
                    [atom_center[0] + r_in * math.cos(t0_a), atom_center[1] + r_in * math.sin(t0_a)],
                    [atom_center[0] + r_out * math.cos(t0_a), atom_center[1] + r_out * math.sin(t0_a)],
                    [atom_center[0] + r_out * math.cos(t1_a), atom_center[1] + r_out * math.sin(t1_a)],
                    [atom_center[0] + r_in * math.cos(t1_a), atom_center[1] + r_in * math.sin(t1_a)],
                ], dtype=np.float64)
                clipped = clip_poly_to_convex(quad, atom_poly_ccw)
                if len(clipped) < 3:
                    continue
                clipped = ensure_ccw(clipped)
                tier_had_geo = True
                m_c = len(clipped)
                fan_idx = np.empty((m_c - 2, 3), dtype=np.uint32)
                fan_idx[:, 0] = 0
                fan_idx[:, 1] = np.arange(1, m_c - 1, dtype=np.uint32)
                fan_idx[:, 2] = np.arange(2, m_c, dtype=np.uint32)
                pos_t = np.column_stack([clipped.astype(np.float32), np.full(m_c, z_tier, dtype=np.float32)])
                nrm_t = np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (m_c, 1))
                b_tier_top.add(pos_t, nrm_t, fan_idx.ravel())

                # Crisp vertical step risers along inner concentric arc facing stage
                for ei in range(m_c):
                    e0, e1 = clipped[ei], clipped[(ei + 1) % m_c]
                    emid = 0.5 * (e0 + e1)
                    rm = float(np.linalg.norm(emid - atom_center))
                    if abs(rm - r_in) < 0.25 or abs(rm - r_out) < 0.25:
                        add_wall_strip_quad(b_tier_riser, e0, e1, z0=z_base, z1=z_tier, ao_bot=0.76)
            if tier_had_geo:
                atom_stats["tiers"] = int(atom_stats["tiers"]) + 1

        # All 353 furn_xy segments extruded concentrically onto their exact stepped tier
        for seg in furn_segs:
            p0, p1 = seg[0].astype(np.float64), seg[1].astype(np.float64)
            mid = 0.5 * (p0 + p1)
            dv = p1 - p0
            dl = float(np.linalg.norm(dv))
            if dl < 1e-4:
                continue
            uhat = dv / dl
            rv = mid - atom_center
            r_mid = float(np.linalg.norm(rv))
            rhat = rv / max(r_mid, 1e-6)
            tier_idx = max(0, min(ATOM_TIER_COUNT - 1, int(math.floor((r_mid - r_stage) / tier_pitch_r))))
            z_floor_local = 0.25 + ATOM_TIER_STEP_Z * tier_idx

            if abs(float(np.dot(uhat, rhat))) < 0.5:
                add_segment_ribbon_box(
                    b_seat, p0, p1, thickness=0.40,
                    z0=z_floor_local, z1=z_floor_local + 0.58, ao_bot=0.78,
                )
                atom_stats["tangential_seats"] = int(atom_stats["tangential_seats"]) + 1
            else:
                r0 = float(np.linalg.norm(p0 - atom_center))
                r1 = float(np.linalg.norm(p1 - atom_center))
                t0_i = max(0, min(ATOM_TIER_COUNT - 1, int(math.floor((r0 - r_stage) / tier_pitch_r))))
                t1_i = max(0, min(ATOM_TIER_COUNT - 1, int(math.floor((r1 - r_stage) / tier_pitch_r))))
                z_lo = 0.25 + ATOM_TIER_STEP_Z * min(t0_i, t1_i)
                z_hi = 0.25 + ATOM_TIER_STEP_Z * max(t0_i, t1_i) + 0.14
                add_segment_ribbon_box(
                    b_aisle, p0, p1, thickness=0.16, z0=z_lo, z1=z_hi, ao_bot=0.84,
                )
                atom_stats["radial_aisles"] = int(atom_stats["radial_aisles"]) + 1

    stats["atom_amphitheater"] = atom_stats

    # ------------------------------------------------------------------
    # 5. Exhibition Booths 9-31 (Layer 5: 23 U-Shaped Open-Front Cubicles)
    # ------------------------------------------------------------------
    b_booth_plinth = get_batch("ExhibitionBooths_9_31", m_booth_plinth)
    b_booth_wall = get_batch("ExhibitionBooths_9_31", m_booth_wall)
    b_booth_fascia = get_batch("ExhibitionBooths_9_31", m_booth_fascia)
    b_booth_ctop = get_batch("ExhibitionBooths_9_31", m_booth_counter_top)

    wall_t = 0.14
    for _, _, bx, by, w, d, fx, fy in BOOTH_SPECS:
        ux, uy = fx, fy
        vx, vy = -fy, fx
        depth_f, span_w = (w, d) if abs(fx) > 0.5 else (d, w)

        add_oriented_box(
            b_booth_fascia, bx, by, 0.00, 0.08, depth_f, span_w, ux, uy, ao_bot=0.85, top_batch=b_booth_plinth
        )
        back_off = -0.5 * (depth_f - wall_t)
        add_oriented_box(
            b_booth_wall, bx + back_off * ux, by + back_off * uy, 0.08, 2.80, wall_t, span_w, ux, uy, ao_bot=0.78
        )
        side_off = 0.5 * (span_w - wall_t)
        for sign in (-1.0, 1.0):
            add_oriented_box(
                b_booth_wall, bx + sign * side_off * vx, by + sign * side_off * vy,
                0.08, 2.80, depth_f, wall_t, ux, uy, ao_bot=0.78,
            )
        front_off = 0.5 * (depth_f - 0.22)
        add_oriented_box(
            b_booth_fascia, bx + front_off * ux, by + front_off * uy, 2.45, 2.80, 0.22, span_w, ux, uy, ao_bot=0.92
        )
        cnt_off = 0.5 * depth_f - 0.55 - 0.275
        add_oriented_box(
            b_booth_wall, bx + cnt_off * ux, by + cnt_off * uy,
            0.08, 1.02, 0.55, 0.46 * span_w, ux, uy, ao_bot=0.82, top_batch=b_booth_ctop,
        )

    stats["booths_extruded"] = len(BOOTH_SPECS)

    # ------------------------------------------------------------------
    # 6. Public Escalators (Layer 6: 3 Twin-Bank Sloped 3D Ramps)
    # ------------------------------------------------------------------
    b_esc_shaft = get_batch("PublicEscalators", m_esc_shaft)
    b_esc_bot = get_batch("PublicEscalators", m_esc_bottom)
    b_esc_step = get_batch("PublicEscalators", m_esc_step)
    b_esc_comb = get_batch("PublicEscalators", m_esc_comb)
    b_esc_glass = get_batch("PublicEscalators", m_esc_glass)
    b_esc_rail = get_batch("PublicEscalators", m_esc_rail)
    b_esc_up = get_batch("PublicEscalators", m_esc_up)
    b_esc_down = get_batch("PublicEscalators", m_esc_down)

    for _, ex, ey, run_len, total_w, ux, uy in ESCALATOR_SPECS:
        vx, vy = -uy, ux
        half_r, half_w = 0.5 * run_len, 0.5 * total_w
        z_bot = -2.80

        def pt3(u_val: float, v_val: float, z_val: float) -> Tuple[float, float, float]:
            return (ex + u_val * ux + v_val * vx, ey + u_val * uy + v_val * vy, z_val)

        # Open recessed floor-well shaft (z = -2.80..0.00 m) visible through CORRIDOR_SLAB cutout
        add_sloped_quad(
            b_esc_bot,
            pt3(-half_r, -half_w, z_bot),
            pt3(+half_r, -half_w, z_bot),
            pt3(+half_r, +half_w, z_bot),
            pt3(-half_r, +half_w, z_bot),
        )
        # Inward-facing recessed pit walls
        add_sloped_quad(
            b_esc_shaft,
            pt3(-half_r, -half_w, z_bot),
            pt3(+half_r, -half_w, z_bot),
            pt3(+half_r, -half_w, 0.0),
            pt3(-half_r, -half_w, 0.0),
        )
        add_sloped_quad(
            b_esc_shaft,
            pt3(+half_r, +half_w, z_bot),
            pt3(-half_r, +half_w, z_bot),
            pt3(-half_r, +half_w, 0.0),
            pt3(+half_r, +half_w, 0.0),
        )
        add_sloped_quad(
            b_esc_shaft,
            pt3(-half_r, +half_w, z_bot),
            pt3(-half_r, -half_w, z_bot),
            pt3(-half_r, -half_w, 0.0),
            pt3(-half_r, +half_w, 0.0),
        )

        # Twin parallel sloped decks: Right lane (-v) = UP (+u), Left lane (+v) = DOWN (-u)
        lane_w = min(1.35, total_w * 0.34)
        lane_offsets = [(-0.26 * total_w, True), (+0.26 * total_w, False)]
        u_top_start = half_r - 1.4
        u_bot_end = -half_r + 1.2
        n_steps = 14

        for v_ctr, is_up in lane_offsets:
            add_oriented_box(
                b_esc_step,
                ex + (half_r - 0.70) * ux + v_ctr * vx,
                ey + (half_r - 0.70) * uy + v_ctr * vy,
                -0.18, 0.01, 1.40, lane_w, ux, uy, ao_bot=0.85,
            )
            add_oriented_box(
                b_esc_comb,
                ex + (half_r - 0.12) * ux + v_ctr * vx,
                ey + (half_r - 0.12) * uy + v_ctr * vy,
                0.01, 0.03, 0.24, lane_w, ux, uy, ao_bot=1.0,
            )
            du = (u_top_start - u_bot_end) / n_steps
            dz = (0.0 - z_bot) / n_steps
            for si in range(n_steps):
                u_s = u_bot_end + (si + 0.5) * du
                z_s = z_bot + (si + 1) * dz
                add_oriented_box(
                    b_esc_step,
                    ex + u_s * ux + v_ctr * vx,
                    ey + u_s * uy + v_ctr * vy,
                    z_s - dz - 0.08, z_s, du * 1.02, lane_w, ux, uy, ao_bot=0.76,
                )
            chev_batch = b_esc_up if is_up else b_esc_down
            for frac in (0.28, 0.56, 0.84):
                u_c = u_bot_end + frac * (u_top_start - u_bot_end)
                z_c = z_bot + frac * (0.0 - z_bot) + 0.05
                add_oriented_box(
                    chev_batch,
                    ex + u_c * ux + v_ctr * vx,
                    ey + u_c * uy + v_ctr * vy,
                    z_c, z_c + 0.06, 0.58, lane_w * 0.50, ux, uy, ao_bot=1.0,
                )

        bal_vs = [-0.26 * total_w - 0.58 * lane_w, 0.0, +0.26 * total_w + 0.58 * lane_w]
        h_bal, rw, rh = 1.05, 0.055, 0.08
        for bv in bal_vs:
            add_sloped_quad(
                b_esc_glass,
                pt3(u_bot_end, bv, z_bot), pt3(u_top_start, bv, 0.0),
                pt3(u_top_start, bv, h_bal), pt3(u_bot_end, bv, z_bot + h_bal),
            )
            add_sloped_quad(
                b_esc_glass,
                pt3(u_top_start, bv, 0.0), pt3(half_r, bv, 0.0),
                pt3(half_r, bv, h_bal), pt3(u_top_start, bv, h_bal),
            )
            add_sloped_quad(
                b_esc_rail,
                pt3(u_bot_end, bv - rw, z_bot + h_bal + rh),
                pt3(u_top_start, bv - rw, h_bal + rh),
                pt3(u_top_start, bv + rw, h_bal + rh),
                pt3(u_bot_end, bv + rw, z_bot + h_bal + rh),
            )
            add_oriented_box(
                b_esc_rail,
                ex + (0.5 * (u_top_start + half_r)) * ux + bv * vx,
                ey + (0.5 * (u_top_start + half_r)) * uy + bv * vy,
                h_bal, h_bal + rh, half_r - u_top_start, rw * 2.0, ux, uy, ao_bot=0.95,
            )

    stats["escalators_extruded"] = len(ESCALATOR_SPECS)

    active_batches = [b for b in batches.values() if b.tri_count > 0]
    stats["total_triangles"] = sum(b.tri_count for b in active_batches)
    stats["total_vertices"] = sum(b.vertex_count for b in active_batches)
    stats["build_ms"] = round((time.perf_counter() - t0) * 1000.0, 2)
    stats["center_plan_abs"] = [float(meta["center"][0]), float(meta["center"][1]), float(meta["floors"][0]["elev"])]
    stats["places_room_count"] = len(places.get("rooms", []))
    return active_batches, stats


# ---------------------------------------------------------------------------
# Standards-Compliant Binary glTF 2.0 (.glb) Exporter & Validator
# ---------------------------------------------------------------------------

def _pad4(data: bytes, pad_byte: bytes) -> bytes:
    rem = len(data) % 4
    return data if rem == 0 else data + pad_byte * (4 - rem)


def export_glb(
    batches: List[MeshBatch],
    stats: Dict[str, object],
    out_path: Path,
) -> Dict[str, object]:
    """Exports all Floor-2 MeshBatches into a standards-compliant glTF 2.0 binary (.glb).

    Applies proper rotation M_{Z->Y} (det = +1): gx = lx, gy = lz, gz = -ly.
    """
    out_path.parent.mkdir(parents=True, exist_ok=True)

    mat_index: Dict[str, int] = {}
    gltf_materials: List[Dict[str, object]] = []
    for b in batches:
        if b.material.name not in mat_index:
            m = b.material
            gltf_materials.append({
                "name": m.name,
                "pbrMetallicRoughness": {
                    "baseColorFactor": m.gltf_base_color_factor,
                    "metallicFactor": round(m.metallic, 4),
                    "roughnessFactor": round(m.roughness, 4),
                },
                "doubleSided": bool(m.double_sided),
                "alphaMode": "BLEND" if m.alpha < 0.999 else "OPAQUE",
            })
            mat_index[m.name] = len(gltf_materials) - 1

    grouped: Dict[str, List[MeshBatch]] = defaultdict(list)
    for b in batches:
        grouped[b.node_name].append(b)

    bin_chunks: List[bytes] = []
    bin_offset = 0
    buffer_views: List[Dict[str, object]] = []
    accessors: List[Dict[str, object]] = []
    meshes: List[Dict[str, object]] = []
    nodes: List[Dict[str, object]] = []

    def append_buffer(raw_bytes: bytes, target: int) -> int:
        nonlocal bin_offset
        pad = (4 - (bin_offset % 4)) % 4
        if pad:
            bin_chunks.append(b"\x00" * pad)
            bin_offset += pad
        bv_idx = len(buffer_views)
        buffer_views.append({
            "buffer": 0,
            "byteOffset": bin_offset,
            "byteLength": len(raw_bytes),
            "target": target,
        })
        bin_chunks.append(raw_bytes)
        bin_offset += len(raw_bytes)
        return bv_idx

    child_node_indices: List[int] = []
    for node_name, node_batches in grouped.items():
        primitives: List[Dict[str, object]] = []
        for b in node_batches:
            pos_zup, nrm_zup, _, idx = b.finalize()
            if len(pos_zup) == 0 or len(idx) == 0:
                continue

            pos_yup = np.empty_like(pos_zup)
            pos_yup[:, 0] = pos_zup[:, 0]
            pos_yup[:, 1] = pos_zup[:, 2]
            pos_yup[:, 2] = -pos_zup[:, 1]

            nrm_yup = np.empty_like(nrm_zup)
            nrm_yup[:, 0] = nrm_zup[:, 0]
            nrm_yup[:, 1] = nrm_zup[:, 2]
            nrm_yup[:, 2] = -nrm_zup[:, 1]
            nlen = np.linalg.norm(nrm_yup, axis=1, keepdims=True)
            nrm_yup = np.where(nlen > 1e-6, nrm_yup / np.maximum(nlen, 1e-6), np.array([0.0, 1.0, 0.0], dtype=np.float32))

            pos_bv = append_buffer(pos_yup.astype("<f4").tobytes(), target=34962)
            nrm_bv = append_buffer(nrm_yup.astype("<f4").tobytes(), target=34962)
            idx_bv = append_buffer(idx.astype("<u4").tobytes(), target=34963)

            pos_acc = len(accessors)
            accessors.append({
                "bufferView": pos_bv,
                "componentType": 5126,
                "count": int(len(pos_yup)),
                "type": "VEC3",
                "min": [float(v) for v in pos_yup.min(axis=0)],
                "max": [float(v) for v in pos_yup.max(axis=0)],
            })
            nrm_acc = len(accessors)
            accessors.append({
                "bufferView": nrm_bv,
                "componentType": 5126,
                "count": int(len(nrm_yup)),
                "type": "VEC3",
            })
            idx_acc = len(accessors)
            accessors.append({
                "bufferView": idx_bv,
                "componentType": 5125,
                "count": int(len(idx)),
                "type": "SCALAR",
            })
            primitives.append({
                "attributes": {"POSITION": pos_acc, "NORMAL": nrm_acc},
                "indices": idx_acc,
                "material": mat_index[b.material.name],
                "mode": 4,
            })

        mesh_idx = len(meshes)
        meshes.append({"name": node_name, "primitives": primitives})
        node_idx = len(nodes)
        nodes.append({"name": node_name, "mesh": mesh_idx})
        child_node_indices.append(node_idx)

    root_idx = len(nodes)
    nodes.append({
        "name": "SiriusBiotech2027_Floor2_Root",
        "children": child_node_indices,
        "extras": {
            "venue": "Научно-технологический университет «Сириус»",
            "event": "Сириус БИОТЕХ 2026/2027",
            "floor": 2,
            "coordFrameSource": "Floor2LocalMetric_RightHanded_ZUp",
            "gltfAxisMap": {"gx": "lx", "gy": "lz", "gz": "-ly", "det": 1},
            "originPlanAbs": stats["center_plan_abs"],
            "northHeadingRad": -1.584349,
            "wgs84Origin": [39.94965596, 43.41424136],
            "s24UltraDropInCompatible": True,
        },
    })

    bin_blob = _pad4(b"".join(bin_chunks), b"\x00")
    gltf_doc = {
        "asset": {
            "version": "2.0",
            "generator": "SiriusBiotech2027 generate_floor2_3d_glb.py (Programmatic Floor-2 3D Engine)",
            "copyright": "Sirius.Biotech 2026/2027",
        },
        "scene": 0,
        "scenes": [{"name": "Floor2_Programmatic_3D", "nodes": [root_idx]}],
        "nodes": nodes,
        "meshes": meshes,
        "materials": gltf_materials,
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(bin_blob)}],
    }

    json_bytes = _pad4(json.dumps(gltf_doc, separators=(",", ":"), ensure_ascii=False).encode("utf-8"), b" ")
    total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_blob)
    glb_header = struct.pack("<III", 0x46546C67, 2, total_len)
    json_chunk = struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
    bin_chunk = struct.pack("<II", len(bin_blob), 0x004E4942) + bin_blob

    out_path.write_bytes(glb_header + json_chunk + bin_chunk)
    return validate_glb(out_path)


def validate_glb(path: Path) -> Dict[str, object]:
    """Strictly validates binary glTF 2.0 header, chunks, schema, accessors, and finite bounds."""
    data = path.read_bytes()
    magic, version, total_len = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67, f"Invalid GLB magic: {hex(magic)}"
    assert version == 2, f"Unsupported glTF version: {version}"
    assert total_len == len(data), f"GLB length mismatch: header={total_len}, actual={len(data)}"

    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A, "First chunk must be JSON"
    doc = json.loads(data[20 : 20 + jlen].decode("utf-8"))

    boff = 20 + jlen
    blen, btype = struct.unpack_from("<II", data, boff)
    assert btype == 0x004E4942, "Second chunk must be BIN"
    bin_view = memoryview(data)[boff + 8 : boff + 8 + blen]
    assert blen >= doc["buffers"][0]["byteLength"], "BIN chunk smaller than buffer.byteLength"

    total_tris = 0
    total_verts = 0
    for mesh in doc["meshes"]:
        for prim in mesh["primitives"]:
            p_acc = doc["accessors"][prim["attributes"]["POSITION"]]
            n_acc = doc["accessors"][prim["attributes"]["NORMAL"]]
            i_acc = doc["accessors"][prim["indices"]]
            assert "min" in p_acc and "max" in p_acc
            assert p_acc["count"] == n_acc["count"]
            assert i_acc["count"] % 3 == 0
            p_bv = doc["bufferViews"][p_acc["bufferView"]]
            i_bv = doc["bufferViews"][i_acc["bufferView"]]
            pts = np.frombuffer(bin_view, dtype="<f4", offset=p_bv["byteOffset"], count=p_acc["count"] * 3)
            idxs = np.frombuffer(bin_view, dtype="<u4", offset=i_bv["byteOffset"], count=i_acc["count"])
            assert np.all(np.isfinite(pts))
            assert int(idxs.max()) < p_acc["count"]
            total_verts += p_acc["count"]
            total_tris += i_acc["count"] // 3

    return {
        "glb_bytes": len(data),
        "nodes": len(doc["nodes"]),
        "meshes": len(doc["meshes"]),
        "materials": len(doc["materials"]),
        "vertices": total_verts,
        "triangles": total_tris,
        "valid": True,
    }


# ---------------------------------------------------------------------------
# Vectorized Z-Buffered 3D Software Rasterizer (Opaque + Translucent Glass)
# ---------------------------------------------------------------------------

def _build_camera_matrices(
    target_xy: Tuple[float, float],
    scale_px_per_m: float,
    yaw_rad: float,
    pitch_deg: float,
    width: int,
    height: int,
) -> Tuple[np.ndarray, np.ndarray]:
    """Exact spec Section 2.1 View-Projection matrix in Floor2LocalMetric Z-Up."""
    theta = math.radians(pitch_deg)
    t_fov = max(0.0, min(1.0, pitch_deg / 32.0))
    t_fov = t_fov * t_fov * (3.0 - 2.0 * t_fov)
    fov_y_rad = math.radians(14.0 + (45.0 - 14.0) * t_fov)
    dist = height / (2.0 * scale_px_per_m * math.tan(0.5 * fov_y_rad))

    cy_w, sy_w = math.cos(yaw_rad), math.sin(yaw_rad)
    f_vec = np.array([-sy_w, cy_w, 0.0], dtype=np.float64)
    z_vec = np.array([0.0, 0.0, 1.0], dtype=np.float64)

    target = np.array([target_xy[0], target_xy[1], 0.0], dtype=np.float64)
    eye = target - dist * math.sin(theta) * f_vec + dist * math.cos(theta) * z_vec
    up = math.cos(theta) * f_vec + math.sin(theta) * z_vec

    forward = target - eye
    forward /= np.linalg.norm(forward)
    right = np.cross(forward, up)
    right /= np.linalg.norm(right)
    true_up = np.cross(right, forward)

    V = np.eye(4, dtype=np.float64)
    V[0, :3] = right
    V[1, :3] = true_up
    V[2, :3] = -forward
    V[0, 3] = -np.dot(right, eye)
    V[1, 3] = -np.dot(true_up, eye)
    V[2, 3] = np.dot(forward, eye)

    z_near = max(0.45, 0.025 * dist)
    z_far = 4.2 * dist + 420.0
    aspect = width / float(height)
    f_cot = 1.0 / math.tan(0.5 * fov_y_rad)
    P = np.zeros((4, 4), dtype=np.float64)
    P[0, 0] = f_cot / aspect
    P[1, 1] = f_cot
    P[2, 2] = -(z_far + z_near) / (z_far - z_near)
    P[2, 3] = -(2.0 * z_far * z_near) / (z_far - z_near)
    P[3, 2] = -1.0
    return P @ V, eye


def _project_point(vp: np.ndarray, p3: Sequence[float], w: int, h: int) -> Optional[Tuple[float, float]]:
    clip = vp @ np.array([p3[0], p3[1], p3[2], 1.0], dtype=np.float64)
    if clip[3] <= 1e-5:
        return None
    return ((clip[0] / clip[3] * 0.5 + 0.5) * w, (0.5 - clip[1] / clip[3] * 0.5) * h)


def render_3d_panel(
    batches: List[MeshBatch],
    target_xy: Tuple[float, float],
    scale_px_per_m: float,
    yaw_rad: float,
    pitch_deg: float,
    width: int,
    height: int,
    ssaa: int = 2,
    bg_hex: str = "#ECEFEA",
) -> Tuple[Image.Image, np.ndarray]:
    """Exact software Z-buffer rasterizer with opaque + depth-tested translucent glass passes."""
    rw, rh = width * ssaa, height * ssaa
    vp, eye = _build_camera_matrices(target_xy, scale_px_per_m * ssaa, yaw_rad, pitch_deg, rw, rh)
    vp_1x, _ = _build_camera_matrices(target_xy, scale_px_per_m, yaw_rad, pitch_deg, width, height)

    bg = np.array(hex_to_srgb(bg_hex), dtype=np.float32)
    color_buf = np.broadcast_to(bg, (rh, rw, 3)).copy()
    depth_buf = np.full((rh, rw), np.inf, dtype=np.float32)

    sun_dir = np.array([-0.42, -0.58, 0.70], dtype=np.float32)
    sun_dir /= np.linalg.norm(sun_dir)
    sky_col = np.array([1.00, 1.00, 1.00], dtype=np.float32)
    ground_col = np.array([0.78, 0.84, 0.87], dtype=np.float32)
    rim_tint = np.array([0.89, 0.92, 0.96], dtype=np.float32)

    opaque_batches = [b for b in batches if b.material.alpha >= 0.999]
    glass_batches = [b for b in batches if b.material.alpha < 0.999]

    def rasterize_batch(batch: MeshBatch, is_translucent: bool) -> None:
        pos, nrm, ao, idx = batch.finalize()
        if len(idx) == 0:
            return
        tris = idx.reshape(-1, 3)

        hom = np.hstack([pos.astype(np.float64), np.ones((len(pos), 1), dtype=np.float64)])
        clip = hom @ vp.T
        w_clip = clip[:, 3]
        inv_w = 1.0 / np.where(np.abs(w_clip) > 1e-6, w_clip, 1e-6)
        sx = (clip[:, 0] * inv_w * 0.5 + 0.5) * rw
        sy = (0.5 - clip[:, 1] * inv_w * 0.5) * rh
        sz = (clip[:, 2] * inv_w).astype(np.float32)

        in_front = np.all(w_clip[tris] > 0.1, axis=1)
        x0, y0, z0 = sx[tris[:, 0]], sy[tris[:, 0]], sz[tris[:, 0]]
        x1, y1, z1 = sx[tris[:, 1]], sy[tris[:, 1]], sz[tris[:, 1]]
        x2, y2, z2 = sx[tris[:, 2]], sy[tris[:, 2]], sz[tris[:, 2]]

        area2 = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)
        vis = in_front & ((np.abs(area2) > 0.04) if batch.material.double_sided else (area2 < -0.04))

        min_x = np.floor(np.minimum(np.minimum(x0, x1), x2)).astype(np.int32)
        max_x = np.ceil(np.maximum(np.maximum(x0, x1), x2)).astype(np.int32)
        min_y = np.floor(np.minimum(np.minimum(y0, y1), y2)).astype(np.int32)
        max_y = np.ceil(np.maximum(np.maximum(y0, y1), y2)).astype(np.int32)
        vis &= (max_x >= 0) & (min_x < rw) & (max_y >= 0) & (min_y < rh)
        vis_idx = np.nonzero(vis)[0]
        if len(vis_idx) == 0:
            return

        mat = batch.material
        base_rgb = np.array(mat.srgb, dtype=np.float32)
        t_nrm = nrm[tris[vis_idx, 0]]
        t_ao = ao[tris[vis_idx]].mean(axis=1)

        if mat.double_sided:
            tri_center = pos[tris[vis_idx]].mean(axis=1)
            view_v = eye.astype(np.float32) - tri_center
            view_v /= np.maximum(np.linalg.norm(view_v, axis=1, keepdims=True), 1e-6)
            ndv = np.sum(t_nrm * view_v, axis=1)
            t_nrm = np.where(ndv[:, None] < 0.0, -t_nrm, t_nrm)
            fresnel_alpha = np.clip(mat.alpha + 0.34 * np.power(1.0 - np.abs(ndv), 2.2), mat.alpha, 0.72)
        else:
            fresnel_alpha = np.full(len(vis_idx), mat.alpha, dtype=np.float32)

        ndl = np.maximum(t_nrm @ sun_dir, 0.0)
        hemi_t = (t_nrm[:, 2] * 0.5 + 0.5)[:, None]
        hemi = ground_col * (1.0 - hemi_t) + sky_col * hemi_t
        lit = base_rgb[None, :] * (hemi * 0.62 + 0.46 * ndl[:, None]) * t_ao[:, None]

        if mat.rim_top_z > 0.0:
            is_side = (np.abs(t_nrm[:, 2]) < 0.85).astype(np.float32)
            z_hi = pos[tris[vis_idx], 2].max(axis=1)
            top_k = np.clip((z_hi - (mat.rim_top_z - 0.55)) / 0.55, 0.0, 1.0)
            lit = lit + rim_tint[None, :] * (is_side * top_k * 0.11)[:, None]

        lit = np.clip(lit, 0.0, 1.0)
        order = np.argsort(-((z0[vis_idx] + z1[vis_idx] + z2[vis_idx]) / 3.0)) if is_translucent else np.arange(len(vis_idx))

        is_grid = mat.is_floor_grid
        px_v0, py_v0 = pos[tris[vis_idx, 0], 0], pos[tris[vis_idx, 0], 1]
        px_v1, py_v1 = pos[tris[vis_idx, 1], 0], pos[tris[vis_idx, 1], 1]
        px_v2, py_v2 = pos[tris[vis_idx, 2], 0], pos[tris[vis_idx, 2], 1]

        for oi in order:
            ti = vis_idx[oi]
            x_lo, x_hi = max(0, int(min_x[ti])), min(rw - 1, int(max_x[ti]))
            y_lo, y_hi = max(0, int(min_y[ti])), min(rh - 1, int(max_y[ti]))
            if x_hi < x_lo or y_hi < y_lo:
                continue

            ax, ay, az = x0[ti], y0[ti], z0[ti]
            bx, by, bz = x1[ti], y1[ti], z1[ti]
            cx, cy, cz = x2[ti], y2[ti], z2[ti]
            inv_a2 = 1.0 / area2[ti]

            xs = np.arange(x_lo, x_hi + 1, dtype=np.float32) + 0.5
            ys = np.arange(y_lo, y_hi + 1, dtype=np.float32) + 0.5
            gx, gy = np.meshgrid(xs, ys)

            w0 = ((bx - gx) * (cy - gy) - (by - gy) * (cx - gx)) * inv_a2
            w1 = ((cx - gx) * (ay - gy) - (cy - gy) * (ax - gx)) * inv_a2
            w2 = 1.0 - w0 - w1
            inside = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not np.any(inside):
                continue

            z_interp = w0 * az + w1 * bz + w2 * cz
            sub_depth = depth_buf[y_lo : y_hi + 1, x_lo : x_hi + 1]
            sub_col = color_buf[y_lo : y_hi + 1, x_lo : x_hi + 1]

            if is_translucent:
                mask = inside & (z_interp <= sub_depth + 1e-4)
                if np.any(mask):
                    a_val = float(fresnel_alpha[oi])
                    sub_col[mask] = sub_col[mask] * (1.0 - a_val) + lit[oi] * a_val
            else:
                mask = inside & (z_interp < sub_depth)
                if np.any(mask):
                    sub_depth[mask] = z_interp[mask]
                    if is_grid:
                        wx = w0[mask] * px_v0[oi] + w1[mask] * px_v1[oi] + w2[mask] * px_v2[oi]
                        wy = w0[mask] * py_v0[oi] + w1[mask] * py_v1[oi] + w2[mask] * py_v2[oi]
                        gx_d = np.abs(((wx + 1.5) % 3.0) - 1.5)
                        gy_d = np.abs(((wy + 1.5) % 3.0) - 1.5)
                        line = (gx_d < 0.09) | (gy_d < 0.09)
                        c_out = np.broadcast_to(lit[oi], (int(mask.sum()), 3)).copy()
                        c_out[line] = c_out[line] * 0.92 + np.array([0.70, 0.82, 0.81], dtype=np.float32) * 0.08
                        sub_col[mask] = c_out
                    else:
                        sub_col[mask] = lit[oi]

    for b in opaque_batches:
        rasterize_batch(b, is_translucent=False)
    for b in glass_batches:
        rasterize_batch(b, is_translucent=True)

    img_u8 = np.clip(color_buf * 255.0 + 0.5, 0, 255).astype(np.uint8)
    img = Image.fromarray(img_u8, mode="RGB")
    if ssaa > 1:
        img = img.resize((width, height), Image.Resampling.LANCZOS)
    return img, vp_1x


# ---------------------------------------------------------------------------
# High-Resolution Multi-Panel Preview Sheet Composition (PIL)
# ---------------------------------------------------------------------------

def _load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    candidates = (
        [
            "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
            "/System/Library/Fonts/HelveticaNeue.ttc",
            "/Library/Fonts/Arial Unicode.ttf",
        ]
        if bold
        else [
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "/System/Library/Fonts/HelveticaNeue.ttc",
            "/Library/Fonts/Arial Unicode.ttf",
        ]
    )
    for p in candidates:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size=size)
            except OSError:
                continue
    return ImageFont.load_default()


def _draw_pill_label(
    draw: ImageDraw.ImageDraw,
    x: float,
    y: float,
    text: str,
    font: ImageFont.FreeTypeFont,
    fill_hex: str = "#0F9D8A",
    text_hex: str = "#FFFFFF",
    outline_hex: str = "#FFFFFF",
    pad_x: int = 8,
    pad_y: int = 4,
    anchor_y_bottom: Optional[float] = None,
) -> None:
    if anchor_y_bottom is not None:
        draw.line([(x, anchor_y_bottom), (x, y)], fill=fill_hex, width=2)
        draw.ellipse([x - 3, anchor_y_bottom - 3, x + 3, anchor_y_bottom + 3], fill=fill_hex, outline="#FFFFFF", width=1)
    bbox = draw.textbbox((0, 0), text, font=font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    rx0, ry0 = x - tw / 2 - pad_x, y - th / 2 - pad_y
    rx1, ry1 = x + tw / 2 + pad_x, y + th / 2 + pad_y
    draw.rounded_rectangle([rx0 + 1, ry0 + 2, rx1 + 1, ry1 + 2], radius=8, fill=(15, 23, 42, 48))
    draw.rounded_rectangle([rx0, ry0, rx1, ry1], radius=8, fill=fill_hex, outline=outline_hex, width=2)
    draw.text((x - tw / 2, y - th / 2 - bbox[1]), text, fill=text_hex, font=font)


def render_preview_sheet(
    batches: List[MeshBatch],
    stats: Dict[str, object],
    glb_info: Dict[str, object],
    out_path: Path,
) -> None:
    """Renders a high-resolution (2400x1600) architectural isometric 3D showcase PNG."""
    out_path.parent.mkdir(parents=True, exist_ok=True)
    W, H = 2400, 1600
    canvas = Image.new("RGB", (W, H), "#F4F7F6")

    header_h = 94
    margin = 24
    hero_w, hero_h = 1548, H - header_h - margin * 2
    side_w = W - hero_w - margin * 3
    side_h = (hero_h - margin) // 2

    # 1. Hero Isometric 3D View of ENTIRE sanitized Floor 2 (balanced framing including Зал «Зима» & Зал «Атом»)
    hero_img, hero_vp = render_3d_panel(
        batches,
        target_xy=(0.0, 60.0),
        scale_px_per_m=4.75,
        yaw_rad=0.307178,
        pitch_deg=50.0,
        width=hero_w,
        height=hero_h,
        ssaa=2,
        bg_hex="#ECEFEA",
    )

    # 2. Detail Zoom A: Зал «Атом» 12-Tier Stepped Amphitheater + Библиотека (camera angled into amphitheater!)
    atom_img, atom_vp = render_3d_panel(
        batches,
        target_xy=(114.0, 96.0),
        scale_px_per_m=10.6,
        yaw_rad=0.52,
        pitch_deg=46.0,
        width=side_w,
        height=side_h,
        ssaa=2,
        bg_hex="#ECEFEA",
    )

    # 3. Detail Zoom B: Exhibition Promenade (Booths 9-31) + Вход № 1 Recessed Twin Escalator
    booth_img, booth_vp = render_3d_panel(
        batches,
        target_xy=(-66.0, 38.0),
        scale_px_per_m=7.6,
        yaw_rad=0.36,
        pitch_deg=48.0,
        width=side_w,
        height=side_h,
        ssaa=2,
        bg_hex="#ECEFEA",
    )

    hx0, hy0 = margin, header_h + margin
    sx0, sy0 = hx0 + hero_w + margin, hy0
    sy1 = sy0 + side_h + margin

    canvas.paste(hero_img, (hx0, hy0))
    canvas.paste(atom_img, (sx0, sy0))
    canvas.paste(booth_img, (sx0, sy1))

    draw = ImageDraw.Draw(canvas, "RGBA")
    f_title = _load_font(30, bold=True)
    f_sub = _load_font(17, bold=False)
    f_panel = _load_font(17, bold=True)
    f_pill = _load_font(14, bold=True)
    f_small = _load_font(12, bold=True)
    f_meta = _load_font(14, bold=False)

    # Top Architectural Title Banner
    draw.rectangle([0, 0, W, header_h], fill="#0F172A")
    draw.rectangle([0, header_h - 4, W, header_h], fill="#0F9D8A")
    draw.text(
        (margin, 16),
        "SIRIUS.BIOTECH 2026/2027 · НТУ «СИРИУС», 2 ЭТАЖ — PROGRAMMATIC 3D FLOOR-2 MODEL (.GLB)",
        fill="#FFFFFF",
        font=f_title,
    )
    wt = stats["wall_topology"]
    at = stats["atom_amphitheater"]
    subtitle = (
        f"Source: floor2.bin (447.5 KB) · Welded Walls: {wt['welded_verts']:,} verts / {wt['bnd_edges']:,} bnd edges "
        f"(0 non-manifold) · {glb_info['triangles']:,} tris · {glb_info['glb_bytes'] / (1024*1024):.2f} MB GLB 2.0 "
        f"· Atom: {at['tiers']} tiers ({at['total_furn_segments']} furn segs) · 23 Booths (9–31) · 3 Cutaway Escalators"
    )
    draw.text((margin, 56), subtitle, fill="#94E2D5", font=f_sub)

    # Auto-sized Panel Title Badges (never clip or overflow text!)
    for rx, ry, rw_p, rh_p, title_txt in [
        (hx0, hy0, hero_w, hero_h, "FULL FLOOR-2 ISOMETRIC 3D OVERVIEW · pitch 50° · Biotech +17.6° · glTF Y-Up det=+1"),
        (sx0, sy0, side_w, side_h, "DETAIL A · ЗАЛ «АТОМ» 12-TIER AMPHITHEATER + БИБЛИОТЕКА"),
        (sx0, sy1, side_w, side_h, "DETAIL B · EXHIBITION BOOTHS 9–31 + ВХОД № 1 CUTAWAY ESCALATOR"),
    ]:
        draw.rectangle([rx, ry, rx + rw_p, ry + rh_p], outline="#CBD5E1", width=2)
        badge_font = f_panel if rw_p > 1000 else f_pill
        tb = draw.textbbox((0, 0), title_txt, font=badge_font)
        bw = (tb[2] - tb[0]) + 28
        bh = (tb[3] - tb[1]) + 16
        draw.rounded_rectangle([rx + 14, ry + 14, rx + 14 + bw, ry + 14 + bh], radius=8, fill=(15, 23, 42, 224))
        draw.text((rx + 28, ry + 22 - tb[1]), title_txt, fill="#FFFFFF", font=badge_font)

    # Project crisp 3D floating labels on Hero View
    hero_labels = [
        ((-132.65, 140.95, 4.2), "1. Мишень", "#0F9D8A"),
        ((-74.15, -63.95, 4.2), "2. Зал «Зима»", "#0F9D8A"),
        ((-98.75, 173.65, 4.2), "3. Молекула", "#0F9D8A"),
        ((-99.65, 189.55, 4.2), "4. Геном", "#0F9D8A"),
        ((-59.45, 161.95, 4.2), "5. Зал «Вектор»", "#0F9D8A"),
        ((-131.15, 173.65, 4.2), "6. Лиганд", "#0F9D8A"),
        ((-132.65, 157.15, 4.2), "7. Динамика", "#0F9D8A"),
        ((4.15, 173.95, 4.2), "Зал пленарных заседаний", "#0B7A6B"),
        ((123.55, 98.05, 4.2), "Зал «Атом» (12 ярусов)", "#0B7A6B"),
        ((82.45, 98.05, 4.2), "Библиотека", "#0F9D8A"),
        ((-103.25, 140.95, 4.0), "Укрытие", "#7C3AED"),
        ((-51.95, 2.65, 1.2), "↑↓ Вход № 1", "#0F766E"),
        ((71.95, 34.75, 1.2), "↑↓ Вход № 2", "#0F766E"),
        ((23.95, 125.05, 1.2), "Партнеринг", "#1EA7E1"),
        ((-74.5, 44.0, 3.0), "Стенды 9–31", "#0F172A"),
    ]
    for p3, txt, col in hero_labels:
        scr = _project_point(hero_vp, p3, hero_w, hero_h)
        scr_top = _project_point(hero_vp, (p3[0], p3[1], p3[2] + 3.0), hero_w, hero_h)
        if scr and scr_top:
            sx_l, sy_l = hx0 + scr_top[0], hy0 + scr_top[1]
            if hx0 + 30 < sx_l < hx0 + hero_w - 30 and hy0 + 62 < sy_l < hy0 + hero_h - 60:
                _draw_pill_label(draw, sx_l, sy_l, txt, f_pill, fill_hex=col, anchor_y_bottom=hy0 + scr[1])

    # Labels on Detail A (Atom)
    ac = at["center_local"]
    for p3, txt, col in [
        ((ac[0] - 2.0, ac[1] - 1.5, 0.5), "Сцена «Атом»", "#0B7A6B"),
        ((112.5, 90.0, 3.2), "12 ярусов + 353 ряда кресел", "#0F9D8A"),
        ((82.45, 98.05, 4.2), "Библиотека", "#0F9D8A"),
    ]:
        scr = _project_point(atom_vp, p3, side_w, side_h)
        if scr and 30 < scr[0] < side_w - 30 and 58 < scr[1] < side_h - 25:
            _draw_pill_label(draw, sx0 + scr[0], sy0 + scr[1] - 20, txt, f_small, fill_hex=col, anchor_y_bottom=sy0 + scr[1])

    # Labels on Detail B (Booths + Cutaway Escalator)
    for p3, txt, col in [
        ((-71.45, 93.25, 3.0), "9 · ХИММЕД", "#0F172A"),
        ((-65.15, 71.95, 3.0), "Стенды 10–17", "#0F9D8A"),
        ((-79.25, 80.35, 3.0), "18 · АстраЗенека", "#0F172A"),
        ((-82.55, 29.65, 3.0), "Стенды 20–31", "#0F9D8A"),
        ((-54.39, 7.41, 1.2), "↑↓ Эскалатор Вход № 1 (-2.8m)", "#0F766E"),
    ]:
        scr = _project_point(booth_vp, p3, side_w, side_h)
        if scr and 30 < scr[0] < side_w - 30 and 58 < scr[1] < side_h - 25:
            _draw_pill_label(draw, sx0 + scr[0], sy1 + scr[1] - 20, txt, f_small, fill_hex=col, anchor_y_bottom=sy1 + scr[1])

    # Compact Architectural Legend Strip at bottom-left of Hero Panel
    leg_x, leg_y = hx0 + 18, hy0 + hero_h - 54
    legend_items = [
        ("#0F9D8A", "Active Halls 4.2m"),
        ("#7C3AED", "Укрытие 4.0m"),
        ("#94A3B8", "Welded Walls 3.8m"),
        ("#DAEEEC", "Service Islands 3.6m"),
        ("#FFFFFF", "Booths 9–31 2.8m"),
        ("#1EA7E1", "Services"),
        ("#AEB6BE", "WC 3.2m"),
        ("#38B2AC", "Escalators -2.8..+1.05m"),
    ]
    total_leg_w = 24 + sum(22 + int(draw.textlength(lbl, font=f_meta)) + 16 for _, lbl in legend_items)
    draw.rounded_rectangle([leg_x, leg_y, leg_x + total_leg_w, leg_y + 38], radius=8, fill=(255, 255, 255, 236), outline="#CBD5E1", width=1)
    cx_leg = leg_x + 14
    for col_h, lbl in legend_items:
        draw.rounded_rectangle([cx_leg, leg_y + 11, cx_leg + 16, leg_y + 27], radius=3, fill=col_h, outline="#475569", width=1)
        draw.text((cx_leg + 22, leg_y + 11), lbl, fill="#1E293B", font=f_meta)
        cx_leg += 22 + int(draw.textlength(lbl, font=f_meta)) + 16

    canvas.save(out_path, format="PNG", optimize=True)


# ---------------------------------------------------------------------------
# CLI Entrypoint
# ---------------------------------------------------------------------------

def main() -> None:
    parser = argparse.ArgumentParser(description="Programmatic 3D Floor-2 glTF 2.0 (.glb) & Preview Generator")
    parser.add_argument("--floor2-bin", type=Path, default=DEFAULT_MAP_DIR / "floor2.bin")
    parser.add_argument("--meta-json", type=Path, default=DEFAULT_MAP_DIR / "meta.json")
    parser.add_argument("--places-json", type=Path, default=DEFAULT_MAP_DIR / "places.json")
    parser.add_argument("--event-map-json", type=Path, default=DEFAULT_MAP_DIR / "event-map.json")
    parser.add_argument("--glb-out", type=Path, default=DEFAULT_GLB_OUT)
    parser.add_argument("--preview-out", type=Path, default=DEFAULT_PREVIEW_OUT)
    args = parser.parse_args()

    print("[1/3] Building programmatic 3D Floor-2 geometry from floor2.bin + meta.json + places.json...")
    batches, stats = build_floor2_scene(
        floor2_bin_path=args.floor2_bin,
        meta_json_path=args.meta_json,
        places_json_path=args.places_json,
        event_map_json_path=args.event_map_json if args.event_map_json.exists() else None,
    )

    # Acceptance gate assertions (G2, G3, G7)
    wt = stats["wall_topology"]
    at = stats["atom_amphitheater"]
    assert wt["welded_verts"] == 11107, f"G2 failed: welded_verts={wt['welded_verts']}"
    assert wt["bnd_edges"] == 11181, f"G2 failed: bnd_edges={wt['bnd_edges']}"
    assert wt["non_manifold"] == 0, f"G2 failed: non_manifold={wt['non_manifold']}"
    assert stats["service_islands"] == 5, f"G3 failed: service_islands={stats['service_islands']}"
    assert at["tiers"] == 12, f"G7 failed: atom tiers={at['tiers']}"
    assert at["total_furn_segments"] == 353, f"G7 failed: total_furn_segments={at['total_furn_segments']}"
    print(f"      Geometry built in {stats['build_ms']} ms: {stats['total_triangles']:,} tris across {len(batches)} batches.")
    print(f"      G2 PASS (walls: 11,107 welded verts, 11,181 bnd edges, 0 non-manifold)")
    print(f"      G3 PASS (outer plinth isolated below z=-0.02 m; 5 service islands at z=0..3.6 m)")
    print(
        f"      G7 PASS (Atom concentric center {at['center_local']}: 12 stepped tiers, "
        f"{at['tangential_seats']} curved seats + {at['radial_aisles']} radial aisles = 353 segs)"
    )

    print(f"[2/3] Exporting standards-compliant binary glTF 2.0 -> {args.glb_out}")
    glb_info = export_glb(batches, stats, args.glb_out)
    print(
        f"      GLB VALIDATED: {glb_info['glb_bytes']:,} bytes ({glb_info['glb_bytes']/(1024*1024):.2f} MB), "
        f"{glb_info['nodes']} nodes, {glb_info['meshes']} meshes, {glb_info['materials']} materials, "
        f"{glb_info['triangles']:,} triangles."
    )

    print(f"[3/3] Rendering high-resolution isometric 3D preview PNG -> {args.preview_out}")
    t_ren = time.perf_counter()
    render_preview_sheet(batches, stats, glb_info, args.preview_out)
    ren_s = time.perf_counter() - t_ren
    print(f"      Preview rendered in {ren_s:.2f} s ({args.preview_out.stat().st_size:,} bytes).")


if __name__ == "__main__":
    main()
