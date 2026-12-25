#!/usr/bin/env python3
"""
Deterministic Map Fusion Builder for Sirius Biotech 2026/2027 — Floor 2.

Reads read-only source assets from `--src-dir` (or `$SBS_MAP_SRC_DIR`,
default `<workspace>/navigator/src/main/assets/map`) and produces sanitized,
fused, NavigatorEngine-compatible Floor-2 artifacts in `--out-dir` (or
`$SBS_MAP_OUT_DIR`, default `<workspace>/build/biotech-floor2-map`).

Outputs:
  - floor2.bin
  - nav2.u16
  - nav2.u16.gz
  - meta.json
  - places.json
  - event-map.json
  - stairs.json
  - walked.json
  - biotech-floor2-fused.svg
  - biotech-floor2-fused.png
  - biotech-floor2-overlay-qa.png
"""

from __future__ import annotations

import argparse
import gzip
import heapq
import html
import json
import math
import os
import re
import struct
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

import cv2
import matplotlib

matplotlib.use("Agg")
import matplotlib.patches as mpatches
import matplotlib.pyplot as plt
from matplotlib.collections import LineCollection, PolyCollection
from matplotlib.patches import FancyBboxPatch, Polygon as MplPolygon
import numpy as np
from scipy import ndimage
from scipy.spatial import cKDTree

# =============================================================================
# PATHS & CONSTANTS
# =============================================================================

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent
WORKSPACE_ROOT = REPO_ROOT.parent

DEFAULT_SRC_DIR = WORKSPACE_ROOT / "navigator" / "src" / "main" / "assets" / "map"
DEFAULT_OUT_DIR = WORKSPACE_ROOT / "build" / "biotech-floor2-map"

SRC_DIR = Path(os.environ.get("SBS_MAP_SRC_DIR") or DEFAULT_SRC_DIR)
OUT_DIR = Path(os.environ.get("SBS_MAP_OUT_DIR") or DEFAULT_OUT_DIR)

# Display rotation (+17.60 deg CW aligns East Wing vertically & Atrium south,
# matching official Sirius Biotech 2026 PDF orientation).
DISPLAY_ROT_CW_DEG = 17.60
DISPLAY_ROT_RAD = math.radians(DISPLAY_ROT_CW_DEG)
COS_ROT = math.cos(DISPLAY_ROT_RAD)
SIN_ROT = math.sin(DISPLAY_ROT_RAD)

# Fitted concentric circle for curved south atrium promenade (in local metres)
ARC_CX = 17.45
ARC_CY = -46.50

# Biotech 2026/2027 visual palette
PALETTE = {
    "bg": "#ffffff",
    "shell_mint": "#daeeec",
    "shell_stroke": "#c3dfdc",
    "corridor_white": "#ffffff",
    "corridor_floor_bin": "#f7fbfb",
    "wall_gray": "#94a3b8",
    "hall_teal": "#0f9d8a",
    "hall_teal_dark": "#0b7a6b",
    "hall_teal_alt": "#249ba0",
    "hall_foyer_soft": "#c8ebe6",
    "shelter_purple": "#7c3aed",
    "shelter_purple_dark": "#5b21b6",
    "service_blue": "#1ea7e1",
    "service_blue_dark": "#0c7fb0",
    "wc_gray": "#aeb6be",
    "wc_gray_dark": "#7c858e",
    "booth_fill": "#ffffff",
    "booth_stroke": "#0f9d8a",
    "text_dark": "#1e293b",
    "text_muted": "#475569",
    "escalator_teal": "#38b2ac",
}


def hex_to_rgb(h: str) -> Tuple[int, int, int]:
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def rot_cw(x: Any, y: Any) -> Tuple[Any, Any]:
    """Rotate local Floor-2 (x, y) by +17.60 deg CW into PDF-aligned display frame."""
    return x * COS_ROT + y * SIN_ROT, -x * SIN_ROT + y * COS_ROT


def rot_ccw(xp: Any, yp: Any) -> Tuple[Any, Any]:
    """Inverse rotation (-17.60 deg CW) back into local Floor-2 metric frame."""
    return xp * COS_ROT - yp * SIN_ROT, xp * SIN_ROT + yp * COS_ROT


# =============================================================================
# KEPT ROOMS & CARVED NW DOORWAYS
# =============================================================================

KEPT_ROOMS: Dict[int, Dict[str, Any]] = {
    # Halls 1–8
    1245: {"title": "1. Зал «Мишень»", "short": "Зал «Мишень»", "cat": "hall", "hall_num": 1, "func": ["конференц-зал", "зал"]},
    1579: {"title": "2. Зал «Зима»", "short": "Зал «Зима»", "cat": "hall", "hall_num": 2, "func": ["конференц-зал", "зал", "кофе-брейк", "гардероб"]},
    1139: {"title": "3. Зал «Молекула»", "short": "Зал «Молекула»", "cat": "hall", "hall_num": 3, "func": ["конференц-зал", "зал"]},
    1067: {"title": "4. Зал «Геном»", "short": "Зал «Геном»", "cat": "hall", "hall_num": 4, "func": ["конференц-зал", "зал"]},
    1141: {"title": "5. Зал «Вектор»", "short": "Зал «Вектор»", "cat": "hall", "hall_num": 5, "func": ["конференц-зал", "зал"]},
    1138: {"title": "6. Зал «Лиганд»", "short": "Зал «Лиганд»", "cat": "hall", "hall_num": 6, "func": ["конференц-зал", "зал"]},
    1162: {"title": "7. Зал «Динамика»", "short": "Зал «Динамика»", "cat": "hall", "hall_num": 7, "func": ["конференц-зал", "зал"]},
    1066: {"title": "8. Комната спикеров", "short": "Комната спикеров", "cat": "hall", "hall_num": 8, "func": ["комната спикеров", "зал"]},
    # Major Spaces
    1055: {"title": "Зал пленарных заседаний", "short": "Зал пленарных заседаний", "cat": "hall", "hall_num": None, "func": ["пленарный зал", "зал"]},
    1165: {"title": "Зал «Атом»", "short": "Зал «Атом»", "cat": "hall", "hall_num": None, "func": ["лекционный зал", "зал"]},
    1325: {"title": "Библиотека", "short": "Библиотека", "cat": "hall", "hall_num": None, "func": ["библиотека", "зал"]},
    1251: {"title": "Укрытие", "short": "Укрытие", "cat": "shelter", "hall_num": None, "func": ["укрытие", "безопасность"]},
    # Public Corridors & Lobbies
    1108: {"title": "Главная выставочная галерея", "short": "Выставочная галерея", "cat": "corridor", "hall_num": None, "func": ["выставка", "галерея"]},
    1019: {"title": "Фойе конференц-залов", "short": "Фойе залов 1–8", "cat": "corridor", "hall_num": None, "func": ["фойе"]},
    1031: {"title": "Проход к залам 3–4 и туалетам", "short": "Проход к залам", "cat": "corridor", "hall_num": None, "func": ["коридор"]},
    1130: {"title": "Фойе зала «Вектор»", "short": "Фойе «Вектор»", "cat": "corridor", "hall_num": None, "func": ["фойе"]},
    1170: {"title": "Входное фойе зала «Вектор»", "short": "Фойе «Вектор»", "cat": "corridor", "hall_num": None, "func": ["фойе"]},
    1248: {"title": "Западное фойе зала «Вектор»", "short": "Фойе «Вектор»", "cat": "corridor", "hall_num": None, "func": ["фойе"]},
    1427: {"title": "Проход к туалетам у зала «Атом»", "short": "Проход к туалетам", "cat": "corridor", "hall_num": None, "func": ["коридор"]},
    # WC-1 (NW near Hall 3 / Hall 7)
    1159: {"title": "Туалет мужской (конференц-залы)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1160: {"title": "Туалеты (конференц-залы)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1173: {"title": "Туалет МГН (конференц-залы)", "short": "Туалет МГН", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1193: {"title": "Туалеты (конференц-залы)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1202: {"title": "Туалет женский (конференц-залы)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    # WC-2 (Central near Booths 10–13)
    1348: {"title": "Туалет МГН (выставочная зона)", "short": "Туалет МГН", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1370: {"title": "Туалет женский (выставочная зона)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1371: {"title": "Туалеты (выставочная зона)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1313: {"title": "Проход к туалетам (выставочная зона)", "short": "Проход к туалетам", "cat": "corridor", "hall_num": None, "func": ["коридор"]},
    # WC-3 (East near Atom)
    1432: {"title": "Туалет женский (зал «Атом»)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1434: {"title": "Туалеты (зал «Атом»)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1440: {"title": "Туалет мужской (зал «Атом»)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1443: {"title": "Туалет МГН (зал «Атом»)", "short": "Туалет МГН", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
    1448: {"title": "Туалеты (зал «Атом»)", "short": "Туалеты", "cat": "wc", "hall_num": None, "func": ["туалет", "санузел"]},
}

# 9 carved walkable doorway openings (7 NW lobby 1019 doorways to halls/Ukrytie + main lobby 1108<->1019 archway + Ukrytie south door)
CARVED_DOORWAYS: List[Dict[str, Any]] = [
    {"door_id": 9001, "name": "Вход в 1. Зал «Мишень»", "box": (-128.1, -126.0, 135.7, 138.4), "rooms": (1245, 1019), "axis": "x", "width_m": 2.7},
    {"door_id": 9002, "name": "Вход в 7. Зал «Динамика»", "box": (-128.1, -126.0, 150.0, 152.7), "rooms": (1162, 1019), "axis": "x", "width_m": 2.7},
    {"door_id": 9003, "name": "Вход в 6. Зал «Лиганд»", "box": (-124.5, -122.4, 175.9, 178.5), "rooms": (1138, 1019), "axis": "x", "width_m": 2.6},
    {"door_id": 9004, "name": "Вход в 8. Комнату спикеров", "box": (-124.5, -122.3, 183.1, 185.8), "rooms": (1066, 1019), "axis": "x", "width_m": 2.7},
    {"door_id": 9005, "name": "Вход в 3. Зал «Молекула»", "box": (-111.6, -109.8, 167.2, 169.9), "rooms": (1019, 1139), "axis": "x", "width_m": 2.7},
    {"door_id": 9006, "name": "Вход в 4. Зал «Геном»", "box": (-111.6, -109.8, 185.5, 188.2), "rooms": (1019, 1067), "axis": "x", "width_m": 2.7},
    {"door_id": 9007, "name": "Вход в Укрытие (из фойе)", "box": (-111.6, -109.8, 135.8, 138.5), "rooms": (1019, 1251), "axis": "x", "width_m": 2.7},
    {"door_id": 9008, "name": "Вход в Укрытие (из галереи)", "box": (-102.2, -99.6, 132.0, 134.1), "rooms": (1108, 1251), "axis": "y", "width_m": 2.6},
    {"door_id": 9009, "name": "Главный вход в фойе конференц-залов 1–8", "box": (-120.5, -116.0, 132.0, 134.6), "rooms": (1108, 1019), "axis": "y", "width_m": 4.5},
]

# Exhibitor booths 9–31 verbatim from official Sirius Biotech 2026 legend
# Position (lx, ly) placed cleanly inside walkable gallery 1108 adjacent to true architectural facades
BOOTHS_SPEC: List[Dict[str, Any]] = [
    {"num": 9,  "name": "ТД ХИММЕД",                           "local": (-71.3, 93.2),  "size": (4.6, 4.4), "aliases": ["химмед", "td chimmed", "chimmed", "стенд 9"]},
    {"num": 10, "name": "Eminence",                             "local": (-65.0, 90.0),  "size": (3.4, 3.6), "aliases": ["эминенс", "стенд 10"]},
    {"num": 11, "name": "Компания Хеликон",                     "local": (-65.0, 84.0),  "size": (3.4, 3.6), "aliases": ["хеликон", "helicon", "стенд 11"]},
    {"num": 12, "name": "ДИАЭМ",                                "local": (-65.0, 78.0),  "size": (3.4, 3.6), "aliases": ["diaem", "диаэм", "стенд 12"]},
    {"num": 13, "name": "BioEngine",                            "local": (-65.0, 72.0),  "size": (3.4, 3.6), "aliases": ["биоэнджин", "стенд 13"]},
    {"num": 14, "name": "Озон фармацевтика / Мабскейл",         "local": (-65.0, 66.0),  "size": (3.4, 3.6), "aliases": ["озон", "мабскейл", "ozon", "mabscale", "стенд 14"]},
    {"num": 15, "name": "Физлабприбор",                         "local": (-66.5, 60.0),  "size": (3.4, 3.6), "aliases": ["физлаб", "стенд 15"]},
    {"num": 16, "name": "Лакопа",                               "local": (-65.0, 54.0),  "size": (3.4, 3.6), "aliases": ["lakopa", "стенд 16"]},
    {"num": 17, "name": "Артбиолент",                           "local": (-65.0, 48.0),  "size": (3.4, 3.6), "aliases": ["artbiolent", "стенд 17"]},
    {"num": 18, "name": "АстраЗенека",                          "local": (-79.2, 80.4),  "size": (4.6, 4.4), "aliases": ["astrazeneca", "астразенека", "стенд 18"]},
    {"num": 19, "name": "Генериум",                             "local": (-83.0, 70.0),  "size": (4.6, 4.4), "aliases": ["generium", "генериум", "стенд 19"]},
    {"num": 20, "name": "Биолайн",                              "local": (-83.0, 46.0),  "size": (3.4, 3.6), "aliases": ["bioline", "биолайн", "стенд 20"]},
    {"num": 21, "name": "НИИ ХимРар",                           "local": (-82.5, 40.5),  "size": (3.4, 3.6), "aliases": ["химрар", "chemrar", "стенд 21"]},
    {"num": 22, "name": "Биомирикс",                            "local": (-82.5, 35.0),  "size": (3.4, 3.6), "aliases": ["biomirix", "стенд 22"]},
    {"num": 23, "name": "Владисарт",                            "local": (-82.5, 29.5),  "size": (3.4, 3.6), "aliases": ["vladisart", "стенд 23"]},
    {"num": 24, "name": "Биолабмикс",                           "local": (-82.5, 24.0),  "size": (3.4, 3.6), "aliases": ["biolabmix", "стенд 24"]},
    {"num": 25, "name": "Компания Пущинские Лаборатории",       "local": (-82.5, 18.5),  "size": (3.4, 3.6), "aliases": ["пущинские", "стенд 25"]},
    {"num": 26, "name": "АлианБио",                             "local": (-82.5, 13.0),  "size": (3.4, 3.6), "aliases": ["alianbio", "стенд 26"]},
    {"num": 27, "name": "Гринвэн",                              "local": (-83.0, 7.5),   "size": (3.4, 3.6), "aliases": ["greenvan", "стенд 27"]},
    {"num": 28, "name": "Техноинфо",                            "local": (-83.5, 2.0),   "size": (3.4, 3.6), "aliases": ["technoinfo", "стенд 28"]},
    {"num": 29, "name": "Фармсервис",                           "local": (-84.5, -3.5),  "size": (3.4, 3.6), "aliases": ["pharmservice", "стенд 29"]},
    {"num": 30, "name": "БМК Групп",                            "local": (-85.5, -9.0),  "size": (3.4, 3.6), "aliases": ["bmk", "стенд 30"]},
    {"num": 31, "name": "Информац. партнер",                    "local": (-87.0, -14.5), "size": (3.4, 3.6), "aliases": ["информационный партнер", "медиапартнер", "стенд 31"]},
]


# =============================================================================
# PURE-PYTHON DETERMINISTIC SIMPLE-POLYGON EAR-CLIPPING TRIANGULATOR
# =============================================================================

def polygon_signed_area(pts: Sequence[Tuple[float, float]]) -> float:
    n = len(pts)
    if n < 3:
        return 0.0
    s = 0.0
    for i in range(n):
        x1, y1 = pts[i]
        x2, y2 = pts[(i + 1) % n]
        s += x1 * y2 - x2 * y1
    return 0.5 * s


def clean_polygon(pts: Sequence[Tuple[float, float]], eps: float = 1e-4) -> List[Tuple[float, float]]:
    out: List[Tuple[float, float]] = []
    for p in pts:
        x, y = float(p[0]), float(p[1])
        if not out or math.hypot(x - out[-1][0], y - out[-1][1]) > eps:
            out.append((x, y))
    if len(out) >= 2 and math.hypot(out[0][0] - out[-1][0], out[0][1] - out[-1][1]) <= eps:
        out.pop()
    # Remove strictly collinear vertices
    cleaned: List[Tuple[float, float]] = []
    n = len(out)
    for i in range(n):
        a = out[(i - 1) % n]
        b = out[i]
        c = out[(i + 1) % n]
        cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
        if abs(cross) > 1e-6:
            cleaned.append(b)
    return cleaned if len(cleaned) >= 3 else out


def _point_in_tri(px: float, py: float, ax: float, ay: float, bx: float, by: float, cx: float, cy: float) -> bool:
    # Assumes triangle (a, b, c) is CCW
    c1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
    c2 = (cx - bx) * (py - by) - (cy - by) * (px - bx)
    c3 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx)
    return (c1 >= -1e-9) and (c2 >= -1e-9) and (c3 >= -1e-9)


def earclip_triangulate(pts_in: Sequence[Tuple[float, float]]) -> Tuple[List[Tuple[float, float]], List[Tuple[int, int, int]]]:
    """Deterministic ear-clipping triangulation of a simple polygon (no holes)."""
    pts = clean_polygon(pts_in)
    if len(pts) < 3:
        return [], []
    if polygon_signed_area(pts) < 0:
        pts = list(reversed(pts))

    idxs = list(range(len(pts)))
    tris: List[Tuple[int, int, int]] = []
    guard = 0
    max_guard = len(pts) * len(pts) + 50

    while len(idxs) > 3 and guard < max_guard:
        guard += 1
        ear_found = False
        m = len(idxs)
        for i in range(m):
            i_prev = idxs[(i - 1) % m]
            i_curr = idxs[i]
            i_next = idxs[(i + 1) % m]
            ax, ay = pts[i_prev]
            bx, by = pts[i_curr]
            cx, cy = pts[i_next]
            cross = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
            if cross <= 1e-8:
                continue  # reflex or collinear
            has_inside = False
            for j in range(m):
                idx_j = idxs[j]
                if idx_j in (i_prev, i_curr, i_next):
                    continue
                px, py = pts[idx_j]
                if _point_in_tri(px, py, ax, ay, bx, by, cx, cy):
                    has_inside = True
                    break
            if not has_inside:
                tris.append((i_prev, i_curr, i_next))
                idxs.pop(i)
                ear_found = True
                break
        if not ear_found:
            # Relax collinearity fallback for nearly-degenerate vertices
            best_i = 0
            best_cross = -1e18
            for i in range(m):
                ax, ay = pts[idxs[(i - 1) % m]]
                bx, by = pts[idxs[i]]
                cx, cy = pts[idxs[(i + 1) % m]]
                cross = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                if cross > best_cross:
                    best_cross = cross
                    best_i = i
            tris.append((idxs[(best_i - 1) % m], idxs[best_i], idxs[(best_i + 1) % m]))
            idxs.pop(best_i)

    if len(idxs) == 3:
        tris.append((idxs[0], idxs[1], idxs[2]))
    return pts, tris


def rect_polygon(cx: float, cy: float, w: float, h: float, angle_deg: float = 0.0) -> List[Tuple[float, float]]:
    hw, hh = w * 0.5, h * 0.5
    corners = [(-hw, -hh), (hw, -hh), (hw, hh), (-hw, hh)]
    if abs(angle_deg) > 1e-6:
        rad = math.radians(angle_deg)
        c, s = math.cos(rad), math.sin(rad)
        corners = [(x * c - y * s, x * s + y * c) for x, y in corners]
    return [(round(cx + x, 3), round(cy + y, 3)) for x, y in corners]


def atom_semicircle_polygon(n_arc: int = 36) -> List[Tuple[float, float]]:
    """
    Build crisp iconic D-shaped semicircular Зал «Атом» auditorium polygon in local metric space
    aligned strictly with the real 1165 Atom amphitheater (x' in [130, 161.5], y' in [28, 84]).
    """
    xp_east = 161.2
    yp_center = 55.8
    radius_y = 28.0
    radius_x = 30.5
    pts_rot: List[Tuple[float, float]] = [(xp_east, yp_center - radius_y), (xp_east, yp_center + radius_y)]
    # Curved western amphitheater arc from +90 deg to +270 deg (curving west toward Library)
    for k in range(1, n_arc):
        theta = math.pi * 0.5 + math.pi * (k / n_arc)
        xp = xp_east + radius_x * math.cos(theta)
        yp = yp_center + radius_y * math.sin(theta)
        pts_rot.append((xp, yp))
    return [(round(lx, 3), round(ly, 3)) for lx, ly in (rot_ccw(x, y) for x, y in pts_rot)]


# =============================================================================
# CONTOUR EXTRACTION FROM GRID MASKS
# =============================================================================

def mask_to_polygons(
    mask: np.ndarray,
    x0: float,
    y1: float,
    res: float,
    cx: float,
    cy: float,
    eps_m: float = 0.45,
    min_area_m2: float = 12.0,
    mode: int = cv2.RETR_EXTERNAL,
) -> Tuple[List[List[Tuple[float, float]]], List[List[Tuple[float, float]]]]:
    """Extract smoothed outer and hole polygons in local metres from a boolean mask."""
    u8 = (mask.astype(np.uint8) * 255)
    contours, hierarchy = cv2.findContours(u8, mode, cv2.CHAIN_APPROX_NONE)
    if hierarchy is None or len(contours) == 0:
        return [], []
    hier = hierarchy[0]
    outers: List[List[Tuple[float, float]]] = []
    holes: List[List[Tuple[float, float]]] = []
    eps_px = max(0.5, eps_m / res)
    min_area_px = min_area_m2 / (res * res)

    for i, cnt in enumerate(contours):
        area = cv2.contourArea(cnt)
        if area < min_area_px:
            continue
        approx = cv2.approxPolyDP(cnt, eps_px, True)
        if len(approx) < 3:
            continue
        pts: List[Tuple[float, float]] = []
        for pt in approx[:, 0, :]:
            c_px, r_px = float(pt[0]), float(pt[1])
            lx = x0 + (c_px + 0.5) * res - cx
            ly = y1 - (r_px + 0.5) * res - cy
            pts.append((round(lx, 3), round(ly, 3)))
        pts = clean_polygon(pts, eps=0.05)
        if len(pts) < 3:
            continue
        parent = hier[i][3]
        if parent == -1:
            outers.append(pts)
        else:
            holes.append(pts)
    return outers, holes


# =============================================================================
# A* / DIJKSTRA PATHFINDING ON NAV2.U16
# =============================================================================

def snap_to_walkable(
    nav: np.ndarray,
    lx: float,
    ly: float,
    x0: float,
    y1: float,
    res: float,
    cx: float,
    cy: float,
    prefer_room: Optional[int] = None,
    max_r: int = 30,
) -> Tuple[int, int, float, float, int]:
    """Find nearest walkable cell (optionally preferring prefer_room) and return (r, c, lx, ly, rid)."""
    rows, cols = nav.shape
    c0 = int(math.floor((lx + cx - x0) / res))
    r0 = int(math.floor((y1 - (ly + cy)) / res))

    def search(target_rid: Optional[int]) -> Optional[Tuple[int, int]]:
        for d in range(0, max_r + 1):
            best = None
            best_d2 = 10**9
            for dr in range(-d, d + 1):
                for dc in range(-d, d + 1):
                    if max(abs(dr), abs(dc)) != d:
                        continue
                    r, c = r0 + dr, c0 + dc
                    if 0 <= r < rows and 0 <= c < cols:
                        v = int(nav[r, c])
                        if v != 0 and (target_rid is None or v == target_rid):
                            d2 = dr * dr + dc * dc
                            if d2 < best_d2:
                                best_d2 = d2
                                best = (r, c)
            if best is not None:
                return best
        return None

    hit = search(prefer_room) if prefer_room is not None else None
    if hit is None:
        hit = search(None)
    if hit is None:
        raise RuntimeError(f"Could not snap ({lx}, {ly}) to any walkable cell within {max_r} cells")
    r, c = hit
    snapped_lx = round(x0 + (c + 0.5) * res - cx, 3)
    snapped_ly = round(y1 - (r + 0.5) * res - cy, 3)
    return r, c, snapped_lx, snapped_ly, int(nav[r, c])


def astar_path(
    nav: np.ndarray,
    start_rc: Tuple[int, int],
    goal_rc: Tuple[int, int],
    res: float,
) -> Tuple[List[Tuple[int, int]], float]:
    """8-connected A* without wall corner-cutting on nav2.u16."""
    rows, cols = nav.shape
    sr, sc = start_rc
    gr, gc = goal_rc
    if nav[sr, sc] == 0 or nav[gr, gc] == 0:
        return [], float("inf")
    if start_rc == goal_rc:
        return [start_rc], 0.0

    # Restrict search to active bounding box of walkable cells for speed
    rs_nz, cs_nz = np.where(nav > 0)
    r_min, r_max = int(rs_nz.min()), int(rs_nz.max())
    c_min, c_max = int(cs_nz.min()), int(cs_nz.max())
    H = r_max - r_min + 1
    W = c_max - c_min + 1
    sub = (nav[r_min : r_max + 1, c_min : c_max + 1] > 0)

    sr0, sc0 = sr - r_min, sc - c_min
    gr0, gc0 = gr - r_min, gc - c_min

    SQ2 = 1.4142135623730951
    dist = np.full(H * W, np.inf, dtype=np.float64)
    parent = np.full(H * W, -1, dtype=np.int32)
    start_idx = sr0 * W + sc0
    goal_idx = gr0 * W + gc0
    dist[start_idx] = 0.0

    pq: List[Tuple[float, int]] = [(math.hypot(gr0 - sr0, gc0 - sc0), start_idx)]
    dirs = [(-1, 0, 1.0), (1, 0, 1.0), (0, -1, 1.0), (0, 1, 1.0),
            (-1, -1, SQ2), (-1, 1, SQ2), (1, -1, SQ2), (1, 1, SQ2)]

    while pq:
        f, u = heapq.heappop(pq)
        if u == goal_idx:
            break
        du = dist[u]
        r, c = divmod(u, W)
        if f - math.hypot(gr0 - r, gc0 - c) > du + 1e-6:
            continue
        for dr, dc, step in dirs:
            nr, nc = r + dr, c + dc
            if 0 <= nr < H and 0 <= nc < W and sub[nr, nc]:
                if dr != 0 and dc != 0:
                    # Disallow diagonal corner cutting
                    if not (sub[r + dr, c] and sub[r, c + dc]):
                        continue
                v = nr * W + nc
                nd = du + step
                if nd < dist[v]:
                    dist[v] = nd
                    parent[v] = u
                    heapq.heappush(pq, (nd + math.hypot(gr0 - nr, gc0 - nc), v))

    if not math.isfinite(dist[goal_idx]):
        return [], float("inf")

    path_rc: List[Tuple[int, int]] = []
    cur = goal_idx
    while cur != -1:
        r, c = divmod(cur, W)
        path_rc.append((r + r_min, c + c_min))
        cur = int(parent[cur])
    path_rc.reverse()
    return path_rc, float(dist[goal_idx] * res)


def bfs_reachable_from(nav: np.ndarray, start_rc: Tuple[int, int]) -> np.ndarray:
    """4-connected reachability mask from start_rc (matches Building.kt connectivity)."""
    labeled, _ = ndimage.label(nav > 0)
    comp = labeled[start_rc[0], start_rc[1]]
    if comp == 0:
        return np.zeros_like(nav, dtype=bool)
    return labeled == comp


# =============================================================================
# FLOOR2.BIN READER & WRITER (100% map_p1_binary_spec.json COMPLIANT)
# =============================================================================

DTYPE_MAP = {
    "float32": "<f4",
    "uint32": "<u4",
    "uint8": "u1",
    "uint16": "<u2",
    "int32": "<i4",
}


def read_floor_bin(path: Path) -> Dict[str, np.ndarray]:
    raw = path.read_bytes()
    hl = struct.unpack_from("<I", raw, 0)[0]
    hdr = json.loads(raw[4 : 4 + hl].decode("utf-8"))
    base = (4 + hl + 3) & ~3
    layers: Dict[str, np.ndarray] = {}
    for h in hdr:
        off = base + h["off"]
        ln = h["len"]
        assert off + ln <= len(raw), f"Layer {h['k']} exceeds EOF"
        dt = np.dtype(DTYPE_MAP[h["dtype"]])
        count = int(np.prod(h["shape"]))
        assert count * dt.itemsize == ln, f"Layer {h['k']} byte length mismatch"
        arr = np.frombuffer(raw, dtype=dt, count=count, offset=off).reshape(h["shape"]).copy()
        layers[h["k"]] = arr
    return layers


def write_floor_bin(path: Path, ordered_layers: List[Tuple[str, str, np.ndarray]]) -> None:
    """
    Write floor2.bin with 4-byte aligned header end AND 4-byte aligned tensor offsets.
    """
    hdr = []
    blobs: List[bytes] = []
    off = 0
    for key, dtype_str, arr in ordered_layers:
        dt = np.dtype(DTYPE_MAP[dtype_str])
        arr_c = np.ascontiguousarray(arr, dtype=dt)
        b = arr_c.tobytes()
        pad = (4 - (off % 4)) % 4
        if pad:
            blobs.append(b"\x00" * pad)
            off += pad
        hdr.append({
            "k": key,
            "dtype": dtype_str,
            "shape": [int(x) for x in arr_c.shape],
            "off": off,
            "len": len(b),
        })
        blobs.append(b)
        off += len(b)

    hdr_bytes = json.dumps(hdr, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    hl = len(hdr_bytes)
    base = (4 + hl + 3) & ~3
    hdr_pad = b"\x00" * (base - (4 + hl))
    with path.open("wb") as f:
        f.write(struct.pack("<I", hl))
        f.write(hdr_bytes)
        f.write(hdr_pad)
        for b in blobs:
            f.write(b)


def make_wall_quad(p0: Tuple[float, float], p1: Tuple[float, float], thickness: float = 0.35) -> Tuple[np.ndarray, np.ndarray]:
    """Return 4 vertices and 6 triangle indices for a thin architectural wall segment."""
    x0, y0 = p0
    x1, y1 = p1
    dx, dy = x1 - x0, y1 - y0
    L = math.hypot(dx, dy)
    if L < 1e-4:
        return np.zeros((0, 2), dtype="<f4"), np.zeros((0,), dtype="<u4")
    nx, ny = -dy / L * (thickness * 0.5), dx / L * (thickness * 0.5)
    verts = np.array([
        [x0 + nx, y0 + ny],
        [x1 + nx, y1 + ny],
        [x1 - nx, y1 - ny],
        [x0 - nx, y0 - ny],
    ], dtype="<f4")
    idx = np.array([0, 1, 2, 0, 2, 3], dtype="<u4")
    return verts, idx


# =============================================================================
# SVG + HIGH-RES PNG RENDERERS (BIOTECH 2026/2027 PDF STYLE, +17.6° CW ROTATED)
# =============================================================================

def transform_poly_rot(poly: Sequence[Tuple[float, float]]) -> List[Tuple[float, float]]:
    return [rot_cw(x, y) for x, y in poly]


def generate_svg(
    out_path: Path,
    shell_polys: List[List[Tuple[float, float]]],
    walk_outer_polys: List[List[Tuple[float, float]]],
    island_hole_polys: List[List[Tuple[float, float]]],
    hall_shapes: List[Dict[str, Any]],
    wc_shapes: List[Dict[str, Any]],
    strip_shapes: List[Dict[str, Any]],
    booth_items: List[Dict[str, Any]],
    escalator_segs: np.ndarray,
    atom_furn_segs: np.ndarray,
    pois: List[Dict[str, Any]],
    kpp1_poly_local: List[Tuple[float, float]],
) -> None:
    """Emit crisp, self-contained vector biotech-floor2-fused.svg matching the Biotech PDF aesthetic."""
    W, H = 1600, 1120
    # Compute bounding box of rotated shell to place map cleanly on the right ~73% of canvas
    all_rx, all_ry = [], []
    for p in shell_polys:
        for x, y in transform_poly_rot(p):
            all_rx.append(x)
            all_ry.append(y)
    # Include KPP 1 courtyard banner below the arch
    for x, y in transform_poly_rot(kpp1_poly_local):
        all_rx.append(x)
        all_ry.append(y)

    rxmin, rxmax = min(all_rx), max(all_rx)
    rymin, rymax = min(all_ry), max(all_ry)

    # Map viewport box in SVG pixel space (leaving crisp left column for legend & bottom bar for icons)
    map_left, map_right = 415.0, 1555.0
    map_top, map_bottom = 118.0, 988.0
    scale = min((map_right - map_left) / (rxmax - rxmin), (map_bottom - map_top) / (rymax - rymin))
    cx_rot = 0.5 * (rxmin + rxmax)
    cy_rot = 0.5 * (rymin + rymax)
    cx_svg = 0.5 * (map_left + map_right)
    cy_svg = 0.5 * (map_top + map_bottom)

    def to_svg(lx: float, ly: float) -> Tuple[float, float]:
        rx, ry = rot_cw(lx, ly)
        sx = cx_svg + (rx - cx_rot) * scale
        sy = cy_svg - (ry - cy_rot) * scale
        return sx, sy

    def poly_str(pts: Sequence[Tuple[float, float]]) -> str:
        return " ".join(f"{sx:.1f},{sy:.1f}" for sx, sy in (to_svg(x, y) for x, y in pts))

    def esc_xml(s: str) -> str:
        return html.escape(s, quote=True)

    lines: List[str] = []
    lines.append(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}">')
    lines.append("  <defs>")
    lines.append('    <style>')
    lines.append('      .title-main { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; fill: #0f9d8a; }')
    lines.append('      .title-year { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 400; fill: #0f9d8a; }')
    lines.append('      .subtitle { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 400; fill: #475569; }')
    lines.append('      .legend-hdr { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; font-size: 15px; fill: #0f172a; }')
    lines.append('      .legend-txt { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 600; font-size: 13.5px; fill: #1e293b; }')
    lines.append('      .hall-num { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; fill: #ffffff; text-anchor: middle; dominant-baseline: central; }')
    lines.append('      .hall-lbl { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; fill: #ffffff; text-anchor: middle; dominant-baseline: central; }')
    lines.append('      .booth-num { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; font-size: 10.5px; fill: #0f172a; text-anchor: middle; dominant-baseline: central; }')
    lines.append('      .map-lbl { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 700; fill: #1e293b; text-anchor: middle; dominant-baseline: central; }')
    lines.append('      .map-sub { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 600; fill: #334155; text-anchor: middle; dominant-baseline: central; }')
    lines.append('      .icon-lbl { font-family: "PT Sans", "Helvetica Neue", Arial, sans-serif; font-weight: 600; font-size: 14px; fill: #1e293b; dominant-baseline: central; }')
    lines.append('    </style>')
    lines.append("  </defs>")

    # Clean white canvas
    lines.append(f'  <rect width="{W}" height="{H}" fill="#ffffff"/>')

    # Header (top-left)
    lines.append('  <text x="54" y="76" font-size="52" class="title-main">Сириус БИОТЕХ <tspan class="title-year">2026/2027</tspan></text>')
    lines.append('  <text x="56" y="106" font-size="16" class="subtitle">План 2 этажа · НТУ «Сириус» · Олимпийский пр., 1</text>')

    # Layer 1: Masked Architectural Building Shell (#daeeec)
    lines.append('  <g id="architectural-shell">')
    for poly in shell_polys:
        lines.append(f'    <polygon points="{poly_str(poly)}" fill="{PALETTE["shell_mint"]}" stroke="{PALETTE["shell_stroke"]}" stroke-width="1.5" stroke-linejoin="round"/>')
    lines.append('  </g>')

    # Layer 2: Walkable Public Corridors (#ffffff)
    lines.append('  <g id="walkable-corridors">')
    for poly in walk_outer_polys:
        lines.append(f'    <polygon points="{poly_str(poly)}" fill="#ffffff" stroke="#b8d4d1" stroke-width="1.4" stroke-linejoin="round"/>')
    lines.append('  </g>')

    # Layer 3: Masked Covered Service Islands (#daeeec) — ZERO internal service walls/labels!
    lines.append('  <g id="masked-service-islands">')
    for poly in island_hole_polys:
        lines.append(f'    <polygon points="{poly_str(poly)}" fill="{PALETTE["shell_mint"]}" stroke="{PALETTE["shell_stroke"]}" stroke-width="1.4" stroke-linejoin="round"/>')
    lines.append('  </g>')

    # Layer 4: Active Biotech Halls & Ukrytie
    lines.append('  <g id="biotech-halls">')
    for h in hall_shapes:
        stroke_c = h.get("stroke", PALETTE["hall_teal_dark"])
        lines.append(f'    <polygon points="{poly_str(h["poly"])}" fill="{h["fill"]}" stroke="{stroke_c}" stroke-width="1.5" stroke-linejoin="round"/>')
    # Subtle Atom amphitheater seat arcs inside Зал «Атом»
    if len(atom_furn_segs) > 0:
        lines.append('    <g stroke="#ffffff" stroke-opacity="0.28" stroke-width="0.9">')
        for seg in atom_furn_segs:
            x0s, y0s = to_svg(float(seg[0, 0]), float(seg[0, 1]))
            x1s, y1s = to_svg(float(seg[1, 0]), float(seg[1, 1]))
            lines.append(f'      <line x1="{x0s:.1f}" y1="{y0s:.1f}" x2="{x1s:.1f}" y2="{y1s:.1f}"/>')
        lines.append('    </g>')
    lines.append('  </g>')

    # Layer 5: 3 Public WCs (#aeb6be)
    lines.append('  <g id="public-wcs">')
    for w in wc_shapes:
        lines.append(f'    <polygon points="{poly_str(w["poly"])}" fill="{PALETTE["wc_gray"]}" stroke="{PALETTE["wc_gray_dark"]}" stroke-width="1.2" stroke-linejoin="round"/>')
        wx, wy = to_svg(w["label_local"][0], w["label_local"][1])
        lines.append(f'    <text x="{wx:.1f}" y="{wy:.1f}" font-size="11" font-weight="700" fill="#ffffff" text-anchor="middle" dominant-baseline="central" font-family="PT Sans, Arial, sans-serif">WC</text>')
    lines.append('  </g>')

    # Layer 6: Service Feature Strips (Партнеринг, Консультации по биопроцессам)
    lines.append('  <g id="service-strips">')
    for st in strip_shapes:
        lines.append(f'    <polygon points="{poly_str(st["poly"])}" fill="{st["fill"]}" stroke="{PALETTE["service_blue_dark"]}" stroke-width="1.2" stroke-linejoin="round"/>')
    lines.append('  </g>')

    # Layer 7: KPP 1 · Registration Banner in South Courtyard
    lines.append('  <g id="kpp1-registration">')
    lines.append(f'    <polygon points="{poly_str(kpp1_poly_local)}" fill="{PALETTE["hall_teal"]}" stroke="{PALETTE["hall_teal_dark"]}" stroke-width="1.5" stroke-linejoin="round"/>')
    kx, ky = to_svg(17.0, -43.5)
    lines.append(f'    <text x="{kx:.1f}" y="{ky - 9:.1f}" font-size="17" class="hall-lbl">КПП 1</text>')
    lines.append(f'    <text x="{kx:.1f}" y="{ky + 11:.1f}" font-size="15" class="hall-lbl" font-weight="400">Регистрация</text>')
    lines.append('  </g>')

    # Layer 8: Escalators (3 public escalators)
    lines.append('  <g id="escalators">')
    if len(escalator_segs) > 0:
        lines.append(f'    <g stroke="{PALETTE["escalator_teal"]}" stroke-width="1.5" stroke-linecap="round">')
        for seg in escalator_segs:
            x0s, y0s = to_svg(float(seg[0, 0]), float(seg[0, 1]))
            x1s, y1s = to_svg(float(seg[1, 0]), float(seg[1, 1]))
            lines.append(f'      <line x1="{x0s:.1f}" y1="{y0s:.1f}" x2="{x1s:.1f}" y2="{y1s:.1f}"/>')
        lines.append('    </g>')
    # Escalator stylized pill badges at Вход №1, Вход №2
    for ename, eloc, lbl_off in [
        ("Вход № 1", (-51.95, 2.65), (28, 30)),
        ("Вход № 2", (71.95, 34.75), (-26, 36)),
    ]:
        ex, ey = to_svg(eloc[0], eloc[1])
        lines.append(f'    <circle cx="{ex:.1f}" cy="{ey:.1f}" r="11" fill="#0f9d8a" stroke="#ffffff" stroke-width="2"/>')
        lines.append(f'    <text x="{ex:.1f}" y="{ey:.1f}" font-size="11" class="hall-num">⇅</text>')
        lines.append(f'    <text x="{ex + lbl_off[0]:.1f}" y="{ey + lbl_off[1]:.1f}" font-size="13.5" class="map-lbl">{ename}</text>')
    lines.append('  </g>')

    # Layer 9: Exhibitor Booths 9–31
    lines.append('  <g id="exhibitor-booths">')
    for b in booth_items:
        lines.append(f'    <polygon points="{poly_str(b["poly"])}" fill="{PALETTE["booth_fill"]}" stroke="{PALETTE["booth_stroke"]}" stroke-width="1.4" stroke-linejoin="round"/>')
        bx, by = to_svg(b["local"][0], b["local"][1])
        lines.append(f'    <text x="{bx:.1f}" y="{by:.1f}" class="booth-num">{b["num"]}</text>')
    lines.append('  </g>')

    # Layer 10: Hall & Major Room Labels
    lines.append('  <g id="hall-labels">')
    for h in hall_shapes:
        if not h.get("draw_label", True):
            continue
        lx, ly = h["label_local"]
        sx, sy = to_svg(lx, ly)
        txt = h["map_label"]
        fs = h.get("font_size", 15)
        if "\n" in txt:
            parts = txt.split("\n")
            dy_step = fs + 2
            y_start = sy - 0.5 * (len(parts) - 1) * dy_step
            for k, part in enumerate(parts):
                lines.append(f'    <text x="{sx:.1f}" y="{y_start + k * dy_step:.1f}" font-size="{fs}" class="hall-lbl">{esc_xml(part)}</text>')
        elif h.get("vertical"):
            lines.append(f'    <text x="{sx:.1f}" y="{sy:.1f}" font-size="{fs}" class="hall-lbl" transform="rotate(-90 {sx:.1f} {sy:.1f})">{esc_xml(txt)}</text>')
        else:
            lines.append(f'    <text x="{sx:.1f}" y="{sy:.1f}" font-size="{fs}" class="hall-lbl">{esc_xml(txt)}</text>')
    lines.append('  </g>')

    # Layer 11: Service Badges & Corridor Labels
    lines.append('  <g id="service-badges">')
    badge_specs = [
        ("i",  (-44.0, 10.0),   "место сбора\nна экскурсию", (16, -4), "start"),
        ("i",  (81.5, 60.5),    "", (0, 0), "middle"),
        ("📷", (-107.0, 126.5), "", (0, 0), "middle"),
        ("📷", (-46.3, 40.1),   "", (0, 0), "middle"),
        ("☕", (-80.5, -49.5),  "Кофе-брейк", (-6, -20), "middle"),
        ("Г",  (-69.5, -49.5),  "Гардероб", (15, -14), "start"),
        ("П",  (24.0, 125.0),   "Партнеринг", (0, -18), "middle"),
    ]
    for sym, loc, sub_txt, off, anchor in badge_specs:
        sx, sy = to_svg(loc[0], loc[1])
        lines.append(f'    <circle cx="{sx:.1f}" cy="{sy:.1f}" r="11" fill="{PALETTE["service_blue"]}" stroke="#ffffff" stroke-width="1.8"/>')
        lbl_sym = "i" if sym == "i" else ("Ф" if sym == "📷" else ("К" if sym == "☕" else sym))
        lines.append(f'    <text x="{sx:.1f}" y="{sy:.1f}" font-size="11.5" class="hall-num">{lbl_sym}</text>')
        if sub_txt:
            parts = sub_txt.split("\n")
            for k, p_str in enumerate(parts):
                lines.append(f'    <text x="{sx + off[0]:.1f}" y="{sy + off[1] + k * 12:.1f}" font-size="11" class="map-sub" style="text-anchor:{anchor}">{esc_xml(p_str)}</text>')

    # Text labels for Постерная сессия & Консультации по биопроцессам
    px, py = to_svg(-78.5, 113.5)
    lines.append(f'    <text x="{px:.1f}" y="{py - 6:.1f}" font-size="11.5" class="map-lbl">Постерная</text>')
    lines.append(f'    <text x="{px:.1f}" y="{py + 7:.1f}" font-size="11.5" class="map-lbl">сессия</text>')

    cx_c, cy_c = to_svg(-135.8, 99.0)
    lines.append(f'    <g transform="rotate(-72.4 {cx_c:.1f} {cy_c:.1f})">')
    lines.append(f'      <text x="{cx_c:.1f}" y="{cy_c - 6:.1f}" font-size="11" class="map-lbl">Консультации</text>')
    lines.append(f'      <text x="{cx_c:.1f}" y="{cy_c + 7:.1f}" font-size="11" class="map-lbl">по биопроцессам</text>')
    lines.append('    </g>')
    lines.append('  </g>')

    # Layer 12: Left Column Legend (Halls 1–8 + Booths 9–31)
    lines.append('  <g id="legend-left">')
    lines.append('    <rect x="44" y="132" width="352" height="846" rx="14" fill="#f8fafc" stroke="#e2e8f0" stroke-width="1.2"/>')
    y_cur = 160
    lines.append(f'    <text x="64" y="{y_cur}" class="legend-hdr" fill="#0f9d8a">ЗАЛЫ КОНФЕРЕНЦИИ</text>')
    y_cur += 24
    hall_legend = [
        "1. Зал «Мишень»",
        "2. Зал «Зима»",
        "3. Зал «Молекула»",
        "4. Зал «Геном»",
        "5. Зал «Вектор»",
        "6. Зал «Лиганд»",
        "7. Зал «Динамика»",
        "8. Комната спикеров",
    ]
    for item in hall_legend:
        lines.append(f'    <text x="64" y="{y_cur}" class="legend-txt">{esc_xml(item)}</text>')
        y_cur += 22

    y_cur += 16
    lines.append(f'    <text x="64" y="{y_cur}" class="legend-hdr" fill="#0f9d8a">ВЫСТАВОЧНЫЕ СТЕНДЫ (9–31)</text>')
    y_cur += 24
    for b in BOOTHS_SPEC:
        lines.append(f'    <text x="64" y="{y_cur}" class="legend-txt">{b["num"]}. {esc_xml(b["name"])}</text>')
        y_cur += 24.5
    lines.append('  </g>')

    # Layer 13: Bottom Service Legend Bar
    lines.append('  <g id="legend-bottom">')
    lines.append('    <rect x="44" y="1014" width="1512" height="72" rx="14" fill="#f8fafc" stroke="#e2e8f0" stroke-width="1.2"/>')
    bottom_items = [
        ("i",  PALETTE["service_blue"],   "Информационно-сервисный пункт", 74),
        ("Г",  PALETTE["service_blue"],   "Гардероб",                      398),
        ("К",  PALETTE["service_blue"],   "Кофе-брейк",                    538),
        ("П",  PALETTE["service_blue"],   "Партнеринг",                    692),
        ("Ф",  PALETTE["service_blue"],   "Фотозона",                      848),
        ("WC", PALETTE["wc_gray"],        "Туалеты",                       996),
        ("У",  PALETTE["shelter_purple"], "Укрытие",                      1138),
        ("⇅",  PALETTE["hall_teal"],      "Вход / Эскалатор",             1278),
    ]
    for sym, col, label, bx in bottom_items:
        lines.append(f'    <circle cx="{bx}" cy="1050" r="15" fill="{col}"/>')
        fs_s = 11 if len(sym) > 1 else 13.5
        lines.append(f'    <text x="{bx}" y="1050" font-size="{fs_s}" class="hall-num">{sym}</text>')
        lines.append(f'    <text x="{bx + 24}" y="1050" class="icon-lbl">{esc_xml(label)}</text>')
    lines.append('  </g>')

    lines.append("</svg>\n")
    out_path.write_text("\n".join(lines), encoding="utf-8")


def render_fused_png(
    out_path: Path,
    shell_polys: List[List[Tuple[float, float]]],
    walk_outer_polys: List[List[Tuple[float, float]]],
    island_hole_polys: List[List[Tuple[float, float]]],
    hall_shapes: List[Dict[str, Any]],
    wc_shapes: List[Dict[str, Any]],
    strip_shapes: List[Dict[str, Any]],
    booth_items: List[Dict[str, Any]],
    escalator_segs: np.ndarray,
    atom_furn_segs: np.ndarray,
    kpp1_poly_local: List[Tuple[float, float]],
) -> None:
    """Render high-res 3200x2240 px crisp Biotech Floor-2 fused PNG oriented like the official PDF."""
    plt.rcParams["font.family"] = ["PT Sans", "Helvetica Neue", "Arial", "DejaVu Sans"]

    fig = plt.figure(figsize=(16.0, 11.2), dpi=200, facecolor="#ffffff")
    # Main map axes (right ~72% of canvas, above bottom legend bar)
    ax = fig.add_axes([0.265, 0.115, 0.715, 0.785], facecolor="#ffffff")
    # Overlay axes for title + left legend + bottom legend bar
    ax_ui = fig.add_axes([0.0, 0.0, 1.0, 1.0], facecolor="none")
    ax_ui.set_xlim(0, 1600)
    ax_ui.set_ylim(0, 1120)
    ax_ui.axis("off")

    def add_poly(pts_local: Sequence[Tuple[float, float]], fc: str, ec: str, lw: float = 1.2, z: int = 1, alpha: float = 1.0) -> None:
        pts_r = transform_poly_rot(pts_local)
        ax.add_patch(MplPolygon(pts_r, closed=True, facecolor=fc, edgecolor=ec, linewidth=lw, zorder=z, alpha=alpha, joinstyle="round"))

    # 1. Outer pale-mint shell
    for p in shell_polys:
        add_poly(p, PALETTE["shell_mint"], PALETTE["shell_stroke"], lw=1.4, z=1)
    # 2. Walkable white corridors
    for p in walk_outer_polys:
        add_poly(p, "#ffffff", "#b8d4d1", lw=1.2, z=2)
    # 3. Covered pale-mint service islands
    for p in island_hole_polys:
        add_poly(p, PALETTE["shell_mint"], PALETTE["shell_stroke"], lw=1.2, z=3)
    # 4. Active Biotech halls & Ukrytie
    for h in hall_shapes:
        add_poly(h["poly"], h["fill"], h.get("stroke", PALETTE["hall_teal_dark"]), lw=1.4, z=5)
    # Subtle curved seats inside Atom
    if len(atom_furn_segs) > 0:
        rot_segs = []
        for seg in atom_furn_segs:
            p0 = rot_cw(float(seg[0, 0]), float(seg[0, 1]))
            p1 = rot_cw(float(seg[1, 0]), float(seg[1, 1]))
            rot_segs.append([p0, p1])
        ax.add_collection(LineCollection(rot_segs, colors="#ffffff", linewidths=0.75, alpha=0.32, zorder=6))
    # 5. Public WCs
    for w in wc_shapes:
        add_poly(w["poly"], PALETTE["wc_gray"], PALETTE["wc_gray_dark"], lw=1.0, z=6)
        wx, wy = rot_cw(*w["label_local"])
        ax.text(wx, wy, "WC", color="#ffffff", fontsize=8.5, fontweight="bold", ha="center", va="center", zorder=11)
    # 6. Service strips (Партнеринг, Консультации)
    for st in strip_shapes:
        add_poly(st["poly"], st["fill"], PALETTE["service_blue_dark"], lw=1.0, z=6)
    # 7. KPP 1 Registration Banner
    add_poly(kpp1_poly_local, PALETTE["hall_teal"], PALETTE["hall_teal_dark"], lw=1.4, z=6)
    kx, ky = rot_cw(17.0, -43.5)
    ax.text(kx, ky + 3.2, "КПП 1", color="#ffffff", fontsize=12.5, fontweight="bold", ha="center", va="center", zorder=12)
    ax.text(kx, ky - 4.0, "Регистрация", color="#ffffff", fontsize=10.5, ha="center", va="center", zorder=12)
    # Entry arrows above & below KPP 1
    ax.text(kx - 16, ky + 16.5, "↓", color="#1e293b", fontsize=14, fontweight="bold", ha="center", va="center", zorder=12)
    ax.text(kx + 16, ky + 16.5, "↑", color="#1e293b", fontsize=14, fontweight="bold", ha="center", va="center", zorder=12)

    # 8. Escalators
    if len(escalator_segs) > 0:
        rot_escs = [[rot_cw(float(s[0, 0]), float(s[0, 1])), rot_cw(float(s[1, 0]), float(s[1, 1]))] for s in escalator_segs]
        ax.add_collection(LineCollection(rot_escs, colors=PALETTE["escalator_teal"], linewidths=1.3, zorder=7))
    for ename, eloc, lbl_dx, lbl_dy in [
        ("Вход № 1", (-51.95, 2.65), 11.0, -13.0),
        ("Вход № 2", (71.95, 34.75), -9.0, -15.5),
    ]:
        ex, ey = rot_cw(*eloc)
        ax.scatter([ex], [ey], s=260, c=PALETTE["hall_teal"], edgecolors="#ffffff", linewidths=2.0, zorder=10)
        ax.text(ex, ey, "⇅", color="#ffffff", fontsize=9.5, fontweight="bold", ha="center", va="center", zorder=11)
        ax.text(ex + lbl_dx, ey + lbl_dy, ename, color="#0f172a", fontsize=10.0, fontweight="bold", ha="center", va="center", zorder=12)

    # 9. Booths 9–31
    for b in booth_items:
        add_poly(b["poly"], PALETTE["booth_fill"], PALETTE["booth_stroke"], lw=1.2, z=8)
        bx, by = rot_cw(*b["local"])
        ax.text(bx, by, str(b["num"]), color="#0f172a", fontsize=7.5, fontweight="bold", ha="center", va="center", zorder=11)

    # 10. Hall & Major Room labels
    for h in hall_shapes:
        if not h.get("draw_label", True):
            continue
        sx, sy = rot_cw(*h["label_local"])
        rot_ang = 90 if h.get("vertical") else 0
        ax.text(
            sx, sy, h["map_label"],
            color="#ffffff",
            fontsize=h.get("png_font_size", 10.5),
            fontweight="bold",
            ha="center",
            va="center",
            rotation=rot_ang,
            zorder=12,
        )

    # 11. Service Badges & Corridor Labels
    badges = [
        ("i", (-44.0, 10.0),   "место сбора\nна экскурсию", (6.0, 0.5), "left"),
        ("i", (81.5, 60.5),    "", (0, 0), "center"),
        ("Ф", (-107.0, 126.5), "", (0, 0), "center"),
        ("Ф", (-46.3, 40.1),   "", (0, 0), "center"),
        ("К", (-80.5, -49.5),  "Кофе-брейк", (-2.0, 8.8), "center"),
        ("Г", (-69.5, -49.5),  "Гардероб", (6.0, 5.5), "left"),
        ("П", (24.0, 125.0),   "Партнеринг", (0.0, 8.5), "center"),
    ]
    for sym, loc, sub_txt, (dx, dy), ha_mode in badges:
        sx, sy = rot_cw(*loc)
        ax.scatter([sx], [sy], s=230, c=PALETTE["service_blue"], edgecolors="#ffffff", linewidths=1.8, zorder=10)
        ax.text(sx, sy, sym, color="#ffffff", fontsize=8.5, fontweight="bold", ha="center", va="center", zorder=11)
        if sub_txt:
            ax.text(sx + dx, sy + dy, sub_txt, color="#1e293b", fontsize=8.0, fontweight="bold", ha=ha_mode, va="center", zorder=12)

    px, py = rot_cw(-78.5, 113.5)
    ax.text(px, py, "Постерная\nсессия", color="#1e293b", fontsize=8.5, fontweight="bold", ha="center", va="center", zorder=12)
    cx_c, cy_c = rot_cw(-135.8, 99.0)
    ax.text(cx_c, cy_c, "Консультации\nпо биопроцессам", color="#1e293b", fontsize=8.0, fontweight="bold", ha="center", va="center", rotation=72.4, zorder=12)

    # Frame map axes tightly
    all_rx, all_ry = [], []
    for p in shell_polys + [kpp1_poly_local]:
        for x, y in transform_poly_rot(p):
            all_rx.append(x)
            all_ry.append(y)
    pad = 8.0
    ax.set_xlim(min(all_rx) - pad, max(all_rx) + pad)
    ax.set_ylim(min(all_ry) - pad, max(all_ry) + pad)
    ax.set_aspect("equal", adjustable="box")
    ax.axis("off")

    # Header (top-left)
    ax_ui.text(52, 1054, "Сириус БИОТЕХ", color=PALETTE["hall_teal"], fontsize=34, fontweight="bold", va="center")
    ax_ui.text(398, 1054, "2026/2027", color=PALETTE["hall_teal"], fontsize=34, fontweight="normal", va="center")
    ax_ui.text(54, 1018, "План 2 этажа · НТУ «Сириус» · Олимпийский пр., 1", color="#475569", fontsize=11.5, va="center")

    # Left Legend Panel (Halls 1–8 + Booths 9–31)
    ax_ui.add_patch(FancyBboxPatch((44, 126), 356, 864, boxstyle="round,pad=0,rounding_size=14", facecolor="#f8fafc", edgecolor="#e2e8f0", linewidth=1.2))
    y_cur = 964
    ax_ui.text(64, y_cur, "ЗАЛЫ КОНФЕРЕНЦИИ", color=PALETTE["hall_teal"], fontsize=11.0, fontweight="bold", va="center")
    y_cur -= 24
    for item in [
        "1. Зал «Мишень»",
        "2. Зал «Зима»",
        "3. Зал «Молекула»",
        "4. Зал «Геном»",
        "5. Зал «Вектор»",
        "6. Зал «Лиганд»",
        "7. Зал «Динамика»",
        "8. Комната спикеров",
    ]:
        ax_ui.text(64, y_cur, item, color="#0f172a", fontsize=10.2, fontweight="bold", va="center")
        y_cur -= 22.5

    y_cur -= 14
    ax_ui.text(64, y_cur, "ВЫСТАВОЧНЫЕ СТЕНДЫ (9–31)", color=PALETTE["hall_teal"], fontsize=11.0, fontweight="bold", va="center")
    y_cur -= 24
    for b in BOOTHS_SPEC:
        ax_ui.text(64, y_cur, f'{b["num"]}. {b["name"]}', color="#1e293b", fontsize=9.8, fontweight="semibold", va="center")
        y_cur -= 25.2

    # Bottom Service Icon Legend Bar
    ax_ui.add_patch(FancyBboxPatch((44, 28), 1512, 72, boxstyle="round,pad=0,rounding_size=14", facecolor="#f8fafc", edgecolor="#e2e8f0", linewidth=1.2))
    bottom_items = [
        ("i",  PALETTE["service_blue"],   "Информационно-сервисный пункт", 76),
        ("Г",  PALETTE["service_blue"],   "Гардероб",                      402),
        ("К",  PALETTE["service_blue"],   "Кофе-брейк",                    544),
        ("П",  PALETTE["service_blue"],   "Партнеринг",                    700),
        ("Ф",  PALETTE["service_blue"],   "Фотозона",                      856),
        ("WC", PALETTE["wc_gray"],        "Туалеты",                       1002),
        ("У",  PALETTE["shelter_purple"], "Укрытие",                       1144),
        ("⇅",  PALETTE["hall_teal"],      "Вход / Эскалатор",              1286),
    ]
    for sym, col, label, bx in bottom_items:
        ax_ui.add_patch(mpatches.Circle((bx, 64), radius=15, facecolor=col, edgecolor="none"))
        ax_ui.text(bx, 64, sym, color="#ffffff", fontsize=8.5 if len(sym) > 1 else 10.5, fontweight="bold", ha="center", va="center")
        ax_ui.text(bx + 24, 64, label, color="#1e293b", fontsize=10.2, fontweight="semibold", va="center")

    fig.savefig(out_path, dpi=200, facecolor="#ffffff")
    plt.close(fig)


# =============================================================================
# DIAGNOSTIC QA OVERLAY RENDERER (biotech-floor2-overlay-qa.png)
# =============================================================================

def render_qa_overlay_png(
    out_path: Path,
    nav_src: np.ndarray,
    nav_clean: np.ndarray,
    grid: Dict[str, Any],
    center: Sequence[float],
    pois: List[Dict[str, Any]],
    qa_routes: List[Dict[str, Any]],
) -> None:
    """Render high-res diagnostic QA verification image with walkable green, masked hatch, POIs, and 6 real A* paths."""
    plt.rcParams["font.family"] = ["PT Sans", "Helvetica Neue", "Arial", "DejaVu Sans"]
    cx, cy = float(center[0]), float(center[1])
    x0, y1, res = float(grid["x0"]), float(grid["y1"]), float(grid["res"])

    # Crop to active Floor-2 region (plus context of masked adjacent wings)
    r0 = int(math.floor((y1 - (210.0 + cy)) / res))
    r1 = int(math.floor((y1 - (-82.0 + cy)) / res))
    c0 = int(math.floor((-162.0 + cx - x0) / res))
    c1 = int(math.floor((166.0 + cx - x0) / res))
    sub_src = nav_src[r0:r1, c0:c1]
    sub_clean = nav_clean[r0:r1, c0:c1]

    # Build RGB diagnostic base
    H, W = sub_clean.shape
    img = np.ones((H, W, 3), dtype=np.float32) * 0.97

    # Masked / excluded source rooms: gray base with red diagonal hatch stripes!
    masked = (sub_src > 0) & (sub_clean == 0)
    img[masked] = [0.84, 0.85, 0.87]
    yy, xx = np.indices((H, W))
    hatch = masked & (((xx + yy) % 10) < 2)
    img[hatch] = [0.88, 0.62, 0.62]

    # Walkable nav2.u16 mask: translucent green over white!
    walk = sub_clean > 0
    img[walk] = [0.70, 0.92, 0.74]
    # Highlight active Biotech halls slightly deeper green-teal
    for rid, info in KEPT_ROOMS.items():
        if info["cat"] == "hall":
            img[sub_clean == rid] = [0.46, 0.82, 0.68]
        elif info["cat"] == "shelter":
            img[sub_clean == rid] = [0.76, 0.62, 0.96]
        elif info["cat"] == "wc":
            img[sub_clean == rid] = [0.96, 0.80, 0.52]

    extent = [x0 + c0 * res - cx, x0 + c1 * res - cx, y1 - r1 * res - cy, y1 - r0 * res - cy]

    fig = plt.figure(figsize=(16.0, 12.0), dpi=180, facecolor="#ffffff")
    ax = fig.add_axes([0.04, 0.05, 0.68, 0.88])
    ax_panel = fig.add_axes([0.74, 0.05, 0.24, 0.88], facecolor="#f8fafc")
    ax_panel.set_xlim(0, 1)
    ax_panel.set_ylim(0, 1)
    ax_panel.axis("off")

    ax.imshow(img, extent=extent, origin="upper", interpolation="nearest", zorder=1)
    ax.set_xticks(np.arange(-160, 170, 20))
    ax.set_yticks(np.arange(-80, 220, 20))
    ax.grid(True, color="#475569", alpha=0.22, linewidth=0.5, zorder=2)
    ax.set_xlabel("Local X (metres, North-Up Floor 2)", fontsize=9)
    ax.set_ylabel("Local Y (metres, North-Up Floor 2)", fontsize=9)
    ax.set_title("Biotech 2026/2027 Floor 2 — QA Overlay: Walkable nav2.u16, Masked Excluded Zones, Carved NW Doorways & 6 A* Paths", fontsize=11.5, fontweight="bold", pad=10)

    # Highlight carved NW doorways
    for dw in CARVED_DOORWAYS:
        xa, xb, ya, yb = dw["box"]
        rect = mpatches.Rectangle((xa, ya), xb - xa, yb - ya, facecolor="#facc15", edgecolor="#b45309", linewidth=1.4, alpha=0.85, zorder=6)
        ax.add_patch(rect)

    # Plot 6 actual A* shortest paths
    route_colors = ["#dc2626", "#2563eb", "#7c3aed", "#ea580c", "#059669", "#db2777"]
    for idx, rt in enumerate(qa_routes):
        col = route_colors[idx % len(route_colors)]
        pts = np.array(rt["path_local"], dtype=np.float64)
        ax.plot(pts[:, 0], pts[:, 1], color="#ffffff", linewidth=4.2, alpha=0.85, zorder=7)
        ax.plot(pts[:, 0], pts[:, 1], color=col, linewidth=2.4, alpha=0.95, zorder=8)

    # Plot ALL POI pins
    cat_style = {
        "hall": ("#0f766e", "s", 46),
        "shelter": ("#6d28d9", "D", 50),
        "booth": ("#0284c7", "o", 26),
        "entrance": ("#dc2626", "^", 75),
        "registration": ("#dc2626", "P", 70),
        "wc": ("#d97706", "o", 42),
        "service": ("#2563eb", "o", 38),
        "info": ("#0369a1", "o", 42),
        "photozone": ("#0891b2", "o", 38),
        "escalator": ("#0d9488", "^", 44),
    }
    for p in pois:
        lx, ly = p["local"]
        col, mk, sz = cat_style.get(p["category"], ("#334155", "o", 30))
        ax.scatter([lx], [ly], c=col, marker=mk, s=sz, edgecolors="#ffffff", linewidths=0.9, zorder=10)
        if p["category"] == "booth":
            ax.text(lx + 1.8, ly + 0.5, str(p["boothNumber"]), fontsize=6.2, fontweight="bold", color="#0c4a6e", zorder=11)
        elif p["category"] in ("hall", "shelter", "entrance", "wc", "info", "service"):
            short_l = p["shortName"]
            if p["category"] == "hall" and p.get("hallNumber"):
                short_l = f'{p["hallNumber"]}. {short_l}'
            ox, oy, ha_m = 2.0, 1.5, "left"
            if p["id"] == "coffee_break":
                ox, oy, ha_m = -2.0, 2.8, "right"
            elif p["id"] == "wardrobe":
                ox, oy, ha_m = 2.2, -2.5, "left"
            ax.text(lx + ox, ly + oy, short_l, fontsize=6.5, fontweight="bold", color="#0f172a", ha=ha_m,
                    bbox=dict(boxstyle="round,pad=0.14", fc="#ffffff", ec="none", alpha=0.78), zorder=11)

    # QA Summary Sidebar
    ax_panel.add_patch(FancyBboxPatch((0.02, 0.01), 0.96, 0.98, boxstyle="round,pad=0.01,rounding_size=0.02", facecolor="#f8fafc", edgecolor="#cbd5e1", linewidth=1.2))
    y = 0.95
    ax_panel.text(0.06, y, "QA VERIFICATION REPORT", fontsize=11.5, fontweight="bold", color="#0f172a", va="top")
    y -= 0.045
    ax_panel.text(0.06, y, f"• Walkable cells: {int(np.count_nonzero(nav_clean)):,}", fontsize=8.8, color="#15803d", fontweight="bold", va="top")
    y -= 0.032
    ax_panel.text(0.06, y, f"• Masked excluded cells: {int(((nav_src > 0) & (nav_clean == 0)).sum()):,}", fontsize=8.8, color="#b91c1c", fontweight="bold", va="top")
    y -= 0.032
    ax_panel.text(0.06, y, f"• Connected components: 1 (100%)", fontsize=8.8, color="#0f766e", fontweight="bold", va="top")
    y -= 0.032
    ax_panel.text(0.06, y, f"• Carved doorways: {len(CARVED_DOORWAYS)} (2.6–2.7m)", fontsize=8.8, color="#b45309", fontweight="bold", va="top")
    y -= 0.032
    ax_panel.text(0.06, y, f"• Total POIs verified: {len(pois)} / {len(pois)} OK", fontsize=8.8, color="#0f172a", fontweight="bold", va="top")

    y -= 0.055
    ax_panel.text(0.06, y, "6 A* SHORTEST PATHS (Вход № 1 →)", fontsize=9.8, fontweight="bold", color="#0f172a", va="top")
    y -= 0.038
    for idx, rt in enumerate(qa_routes):
        col = route_colors[idx % len(route_colors)]
        ax_panel.plot([0.06, 0.14], [y - 0.009, y - 0.009], color=col, linewidth=3.2)
        ax_panel.text(0.17, y, f'{rt["target_name"]}', fontsize=8.6, fontweight="bold", color="#1e293b", va="top")
        y -= 0.025
        ax_panel.text(0.17, y, f'dist = {rt["distance_m"]:.1f} m  ({len(rt["path_local"])} cells)', fontsize=8.0, color="#475569", va="top")
        y -= 0.036

    y -= 0.03
    ax_panel.text(0.06, y, "MAP LEGEND", fontsize=9.8, fontweight="bold", color="#0f172a", va="top")
    y -= 0.035
    leg_items = [
        ("#b3ebbd", "#15803d", "Walkable nav2.u16 corridor"),
        ("#75d1ad", "#0f766e", "Active Biotech hall (1–8, Plenary, Atom, Library)"),
        ("#c29ef5", "#6d28d9", "Укрытие (Shelter)"),
        ("#f5cc84", "#b45309", "Public WC (3 clusters)"),
        ("#e0a0a0", "#b91c1c", "Masked excluded / service zones (nav=0)"),
        ("#facc15", "#b45309", "Carved NW doorway openings (2.6–2.7 m)"),
    ]
    for fc, ec, lbl in leg_items:
        ax_panel.add_patch(mpatches.Rectangle((0.06, y - 0.018), 0.07, 0.020, facecolor=fc, edgecolor=ec, linewidth=1.0))
        ax_panel.text(0.16, y - 0.008, lbl, fontsize=8.0, color="#1e293b", va="center")
        y -= 0.035

    fig.savefig(out_path, dpi=180, facecolor="#ffffff")
    plt.close(fig)


# =============================================================================
# SPATIAL DOOR CLUSTERING, PASSAGE/EVACUATION FILTERING & WALL-GAP SEALING
# =============================================================================

def cluster_door_segments(segs: np.ndarray, thresh: float = 1.6) -> List[List[int]]:
    """Group line segments (N, 2, 2) via Union-Find when endpoints/midpoints are within `thresh` metres."""
    n = len(segs)
    if n == 0:
        return []
    pts = np.concatenate([segs[:, 0, :], segs[:, 1, :], segs.mean(axis=1)], axis=0)
    seg_ids = np.tile(np.arange(n), 3)
    tree = cKDTree(pts)
    parent = list(range(n))

    def find(a: int) -> int:
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    for i, j in tree.query_pairs(r=thresh):
        ri, rj = find(int(seg_ids[i])), find(int(seg_ids[j]))
        if ri != rj:
            parent[ri] = rj

    groups: Dict[int, List[int]] = {}
    for s in range(n):
        groups.setdefault(find(s), []).append(s)
    return list(groups.values())


def dijkstra_verify_all_paths(
    nav: np.ndarray,
    start_rc: Tuple[int, int],
    goal_rcs: Sequence[Tuple[int, int]],
    res: float,
) -> Tuple[int, int]:
    """
    Single-source 8-connected Dijkstra (exact same no-corner-cutting transitions as astar_path)
    to verify every goal_rc is reachable with 0 masked-cell intrusions.
    Returns (reachable_count, intrusion_count).
    """
    sr, sc = start_rc
    if nav[sr, sc] == 0:
        return 0, len(goal_rcs)

    rs_nz, cs_nz = np.where(nav > 0)
    r_min, r_max = int(rs_nz.min()), int(rs_nz.max())
    c_min, c_max = int(cs_nz.min()), int(cs_nz.max())
    H = r_max - r_min + 1
    W = c_max - c_min + 1
    sub = (nav[r_min : r_max + 1, c_min : c_max + 1] > 0)

    sr0, sc0 = sr - r_min, sc - c_min
    SQ2 = 1.4142135623730951
    dist = np.full(H * W, np.inf, dtype=np.float64)
    parent = np.full(H * W, -1, dtype=np.int32)
    start_idx = sr0 * W + sc0
    dist[start_idx] = 0.0

    pq: List[Tuple[float, int]] = [(0.0, start_idx)]
    dirs = [
        (-1, 0, 1.0), (1, 0, 1.0), (0, -1, 1.0), (0, 1, 1.0),
        (-1, -1, SQ2), (-1, 1, SQ2), (1, -1, SQ2), (1, 1, SQ2),
    ]
    while pq:
        d, u = heapq.heappop(pq)
        if d > dist[u] + 1e-9:
            continue
        r, c = divmod(u, W)
        for dr, dc, step in dirs:
            nr, nc = r + dr, c + dc
            if 0 <= nr < H and 0 <= nc < W and sub[nr, nc]:
                if dr != 0 and dc != 0 and not (sub[r + dr, c] and sub[r, c + dc]):
                    continue
                v = nr * W + nc
                nd = d + step
                if nd < dist[v]:
                    dist[v] = nd
                    parent[v] = u
                    heapq.heappush(pq, (nd, v))

    reachable = 0
    intrusions = 0
    for gr, gc in goal_rcs:
        g_idx = (gr - r_min) * W + (gc - c_min)
        if not (0 <= gr - r_min < H and 0 <= gc - c_min < W) or not math.isfinite(dist[g_idx]):
            continue
        reachable += 1
        cur = g_idx
        while cur != -1:
            rr, cc = divmod(cur, W)
            if nav[rr + r_min, cc + c_min] == 0:
                intrusions += 1
            cur = int(parent[cur])
    return reachable, intrusions


def render_doors_qa_png(
    out_path: Path,
    room_xy: np.ndarray,
    room_idx: np.ndarray,
    room_rgb: np.ndarray,
    wall_xy: np.ndarray,
    wall_idx: np.ndarray,
    escalator_segs: np.ndarray,
    kept_src_segs: np.ndarray,
    carved_segs: np.ndarray,
    removed_src_segs: np.ndarray,
    sealed_wall_lines: List[Tuple[Tuple[float, float], Tuple[float, float]]],
    stats: Dict[str, Any],
) -> None:
    """Render high-res diagnostic PNG plotting kept public/evacuation doors in bright green and removed dead-end doors in red."""
    plt.rcParams["font.family"] = ["PT Sans", "Helvetica Neue", "Arial", "DejaVu Sans"]
    out_path.parent.mkdir(parents=True, exist_ok=True)

    fig = plt.figure(figsize=(18.0, 12.2), dpi=180, facecolor="#ffffff")
    ax = fig.add_axes([0.035, 0.05, 0.72, 0.88], facecolor="#ffffff")
    ax_panel = fig.add_axes([0.77, 0.05, 0.215, 0.88], facecolor="#f8fafc")
    ax_panel.set_xlim(0, 1)
    ax_panel.set_ylim(0, 1)
    ax_panel.axis("off")

    rtris = room_xy[room_idx.reshape(-1, 3)]
    rcols = room_rgb[room_idx.reshape(-1, 3)[:, 0]] / 255.0
    ax.add_collection(PolyCollection(rtris, facecolors=rcols, edgecolors="none", zorder=1))

    wtris = wall_xy[wall_idx.reshape(-1, 3)]
    ax.add_collection(PolyCollection(wtris, facecolors="#334155", edgecolors="none", zorder=2))

    if len(escalator_segs) > 0:
        ax.add_collection(LineCollection(escalator_segs, colors="#0284c7", linewidths=1.2, zorder=3))
    if sealed_wall_lines:
        ax.add_collection(LineCollection(sealed_wall_lines, colors="#f59e0b", linewidths=2.2, zorder=4))
    if len(removed_src_segs) > 0:
        ax.add_collection(LineCollection(removed_src_segs, colors="#ef4444", linewidths=1.4, alpha=0.92, zorder=5))
    if len(kept_src_segs) > 0:
        ax.add_collection(LineCollection(kept_src_segs, colors="#16a34a", linewidths=2.0, zorder=6))
    if len(carved_segs) > 0:
        ax.add_collection(LineCollection(carved_segs, colors="#15803d", linewidths=2.6, zorder=7))

    ax.set_xlim(-146, 166)
    ax.set_ylim(-78, 204)
    ax.set_aspect("equal")
    ax.grid(True, color="#475569", alpha=0.20, linewidth=0.5, zorder=0)
    ax.set_xlabel("Local X (metres, North-Up Floor 2)", fontsize=9)
    ax.set_ylabel("Local Y (metres, North-Up Floor 2)", fontsize=9)
    ax.set_title(
        "Floor-2 Doors QA: Kept Public / Carved / Evacuation Doors (GREEN) vs Removed Dead-End Service Doors (RED)",
        fontsize=12.0,
        fontweight="bold",
        pad=10,
    )

    ax_panel.add_patch(FancyBboxPatch((0.02, 0.01), 0.96, 0.98, boxstyle="round,pad=0.01,rounding_size=0.02", facecolor="#f8fafc", edgecolor="#cbd5e1", linewidth=1.2))
    y = 0.95
    ax_panel.text(0.06, y, "FLOOR-2 DOORS FILTER QA", fontsize=11.0, fontweight="bold", color="#0f172a", va="top")
    y -= 0.05
    summary_lines = [
        ("BEFORE door segments", f"{stats['before_total_segs']:,} ({stats['before_src_segs']:,} src + {stats['carved_segs']} carved)", "#334155"),
        ("AFTER door segments", f"{stats['after_total_segs']:,} ({stats['after_src_segs']:,} src + {stats['carved_segs']} carved)", "#15803d"),
        ("Removed door segments", f"{stats['removed_src_segs']:,} ({stats['removed_pct']:.1f}% reduction)", "#dc2626"),
        ("Total door clusters", f"{stats['total_clusters']}", "#0f172a"),
        ("Kept clusters", f"{stats['kept_clusters']} (+ {stats['carved_segs']} carved openings)", "#15803d"),
        ("Removed clusters", f"{stats['removed_clusters']}", "#dc2626"),
        ("Wall gaps sealed", f"{stats['wall_gaps_sealed']} (0.35 m wall quads)", "#d97706"),
    ]
    for k_lbl, v_lbl, col in summary_lines:
        ax_panel.text(0.06, y, k_lbl, fontsize=8.3, color="#475569", va="top")
        y -= 0.024
        ax_panel.text(0.06, y, v_lbl, fontsize=9.0, fontweight="bold", color=col, va="top")
        y -= 0.042

    y -= 0.015
    ax_panel.text(0.06, y, "KEPT BY CATEGORY", fontsize=9.5, fontweight="bold", color="#0f172a", va="top")
    y -= 0.032
    for cat_key, cat_cnt in sorted(stats["kept_by_reason"].items()):
        ax_panel.text(0.08, y, f"• {cat_key}: {cat_cnt}", fontsize=8.4, color="#166534", fontweight="semibold", va="top")
        y -= 0.028

    y -= 0.025
    ax_panel.text(0.06, y, "COLOR LEGEND", fontsize=9.5, fontweight="bold", color="#0f172a", va="top")
    y -= 0.034
    leg_entries = [
        ("#16a34a", 3.2, "Kept public / evacuation doors"),
        ("#15803d", 3.6, "Carved NW conference doorways (9)"),
        ("#ef4444", 2.6, "Removed dead-end / masked doors"),
        ("#f59e0b", 3.0, "Added wall seals across removed gaps"),
        ("#334155", 2.6, "Architectural walls (wall_xy)"),
        ("#0284c7", 2.4, "Public escalators (3)"),
    ]
    for col, lw, lbl in leg_entries:
        ax_panel.plot([0.06, 0.16], [y - 0.008, y - 0.008], color=col, linewidth=lw)
        ax_panel.text(0.19, y - 0.008, lbl, fontsize=8.1, color="#1e293b", va="center")
        y -= 0.034

    fig.savefig(out_path, dpi=180, facecolor="#ffffff")
    plt.close(fig)


# =============================================================================
# MAIN PIPELINE
# =============================================================================

def _parse_cli_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Deterministic Map Fusion Builder for Sirius Biotech 2026/2027 — Floor 2.",
    )
    parser.add_argument(
        "--src-dir",
        type=Path,
        default=Path(os.environ.get("SBS_MAP_SRC_DIR") or DEFAULT_SRC_DIR),
        help="Read-only source Floor-2 navigator map assets directory (env: SBS_MAP_SRC_DIR).",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path(os.environ.get("SBS_MAP_OUT_DIR") or DEFAULT_OUT_DIR),
        help="Output directory for built Floor-2 map artifacts (env: SBS_MAP_OUT_DIR).",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> None:
    global SRC_DIR, OUT_DIR
    args = _parse_cli_args(argv)
    SRC_DIR = args.src_dir.expanduser().resolve()
    OUT_DIR = args.out_dir.expanduser().resolve()
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    print(f"[1/8] Reading source assets from {SRC_DIR} (read-only)...")
    meta_src = json.loads((SRC_DIR / "meta.json").read_text(encoding="utf-8"))
    places_src = json.loads((SRC_DIR / "places.json").read_text(encoding="utf-8"))
    stairs_src_path = SRC_DIR / "stairs.json"
    stairs_src = json.loads(stairs_src_path.read_text(encoding="utf-8")) if stairs_src_path.exists() else {}
    bin_src = read_floor_bin(SRC_DIR / "floor2.bin")

    grid = meta_src["grid"]
    cx, cy = float(meta_src["center"][0]), float(meta_src["center"][1])
    x0, y1, res = float(grid["x0"]), float(grid["y1"]), float(grid["res"])
    cols, rows = int(grid["cols"]), int(grid["rows"])
    nav_src = np.fromfile(SRC_DIR / "nav2.u16", dtype="<u2").reshape(rows, cols)

    # -------------------------------------------------------------------------
    # [2/8] Mask excluded zones & carve NW doorways in nav2.u16
    # -------------------------------------------------------------------------
    print(f"[2/8] Masking excluded service zones & carving {len(CARVED_DOORWAYS)} walkable doorways in nav2.u16...")
    xs = x0 + (np.arange(cols) + 0.5) * res - cx
    ys = y1 - (np.arange(rows) + 0.5) * res - cy
    LX, LY = np.meshgrid(xs, ys)
    XP, YP = rot_cw(LX, LY)
    ARC_R = np.hypot(LX - ARC_CX, LY - ARC_CY)
    ARC_ANG = np.degrees(np.arctan2(LY - ARC_CY, LX - ARC_CX))

    kept_ids_arr = np.array(sorted(KEPT_ROOMS.keys()), dtype=np.uint16)
    nav = np.where(np.isin(nav_src, kept_ids_arr), nav_src, np.uint16(0))

    # Global perimeter clips
    nav[LX < -141.5] = 0
    nav[LY > 198.5] = 0
    nav[(LY < -42.0) & (LX < -89.5)] = 0

    # Clip NW corridor north tails & WC-1 electrical tail
    nav[(nav == 1019) & (LY > 197.8)] = 0
    nav[(nav == 1031) & (LY > 197.8)] = 0
    nav[(nav == 1202) & (LY < 150.5)] = 0

    # Clip 1313 strictly to WC-2 access vestibule
    nav[(nav == 1313) & ~((LX >= -50.5) & (LX <= -35.2) & (LY >= 75.0) & (LY <= 109.0))] = 0

    # Clip 1165 unused northern third (above Atom & Library)
    nav[(nav == 1165) & (YP > 98.0)] = 0

    # Clip 1427 strictly to Corridor 2391 + WC-3 vestibule (masks Hall D 2244)
    nav[(nav == 1427) & ~((YP >= 14.2) | ((XP >= 149.0) & (YP >= 4.2)))] = 0

    # Spatial clipping of 1108 catch-all corridor
    m1108 = (nav == 1108)
    nav[m1108 & (LY > 134.6)] = 0
    nav[m1108 & (LY > 133.2) & (LX > 32.0)] = 0
    # Island 1 (Southwest)
    isl1_xmax = np.where(LY < -10.0, -91.5 - (-10.0 - LY) * (10.5 / 34.0), -91.5)
    nav[m1108 & (LY >= -45.0) & (LY <= 49.5) & (LX <= isl1_xmax)] = 0
    nav[m1108 & (LY < -42.0) & (LX < -89.5)] = 0
    # Island 2 (West-North)
    nav[m1108 & (LX >= -129.0) & (LX <= -88.5) & (LY >= 57.0) & (LY <= 117.5)] = 0
    # Island 3 (Central-East, keeping WC-2 vestibule open!)
    nav[m1108 & (LX > -35.2) & (ARC_R > 113.5) & (LY < 117.8) & (XP < 92.0)] = 0
    nav[m1108 & (LX >= -61.0) & (LX <= -50.2) & (LY >= 45.0) & (LY <= 105.5)] = 0
    nav[m1108 & (LX >= -50.5) & (LX <= -35.2) & (LY < 75.5) & (ARC_R > 113.5)] = 0
    # Inner curved atrium service band
    nav[m1108 & (ARC_R < 104.2) & (ARC_ANG >= 63.0) & (ARC_ANG <= 134.5)] = 0
    # SE excluded wing below Corridor 2391
    nav[m1108 & (XP > 92.0) & (YP < 14.5)] = 0

    # Carve 8 clean 2.6–2.7m walkable doorways
    for dw in CARVED_DOORWAYS:
        xa, xb, ya, yb = dw["box"]
        id_a, id_b = dw["rooms"]
        box = (LX >= xa) & (LX <= xb) & (LY >= ya) & (LY <= yb)
        if dw["axis"] == "x":
            mid = 0.5 * (xa + xb)
            nav[box & (LX < mid)] = id_a
            nav[box & (LX >= mid)] = id_b
        else:
            mid = 0.5 * (ya + yb)
            nav[box & (LY < mid)] = id_a
            nav[box & (LY >= mid)] = id_b

    # Carve wide Plenary auditorium & foyer doorways + widen narrow 0.30m doorway pinches
    # WITHOUT leaking into any masked service room!
    # 1. Room 1055 (Зал пленарных заседаний): TWO 3.6m (12-cell) internal partition doorways
    #    connecting the south foyer cleanly into the main plenary auditorium (west & east aisles).
    nav[728:739, 1133:1145] = 1055  # West aisle: 12 cells = 3.6m (only crosses hollow wall cavity 1188)
    nav[728:739, 1210:1222] = 1055  # East aisle: 12 cells = 3.6m (only crosses hollow wall cavity 1223; 7 cells west of 1232)

    # 2. Room 1055 south corridor-to-foyer doorways (adjacent to 1108 with zero masked rooms):
    #    Main doorway widened to 4.2m (14 cells) + symmetric west-side double doorway 3.9m (13 cells).
    nav[788:792, 1182:1196] = 1055
    nav[792:798, 1182:1196] = 1108
    nav[788:792, 1128:1141] = 1055
    nav[792:798, 1128:1141] = 1108

    # 3. Укрытие (1251): clear 3 threshold specks outside south door 9008 & interior 8-pixel furniture speck
    #    (zero wall triangles at (-103, 141) in floor2.bin; keeps ukrytie POI coordinate 100% synced).
    nav[792:794, 826:835] = 1108
    nav[762:765, 823:826] = 1251

    # 4. Библиотека (1325): widen west doorway from gallery 1108 to 2.7m (9 cells; pure nav_src==0 wall).
    nav[874:883, 1408:1410] = 1108
    nav[874:883, 1410:1413] = 1325

    # 5. WC-1 (1031): widen south entrance from gallery 1108 to 2.4m (8 cells; pure wall, east of masked 1283).
    nav[789:791, 869:877] = 1031
    nav[791:794, 869:877] = 1108

    # 6. WC-2 (1371) & vestibule 1313: widen 1108<->1313 north entry to 2.1m (7 cells) & 1313<->1371 doorway to 2.4m (8 cells).
    nav[872:874, 1042:1049] = 1108
    nav[874:876, 1042:1049] = 1313
    nav[926:934, 1039:1042] = 1371
    nav[926:934, 1042:1044] = 1313

    # 7. WC-3 (1434) & corridor 1427: widen 1427<->1434 doorway from 0.6m to 2.4m (8 cells; pure wall).
    nav[1032:1040, 1648:1649] = 1427
    nav[1032:1040, 1649:1652] = 1434

    # 8. Вход № 1 (1108): trim 3-row (0.9m) glass-fin tip north of Escalator 31/32 landing so exit clearance >= 1.3m.
    nav[1179:1182, 972:976] = 1108

    # Enforce ONE single 4-connected walkable component (drop detached border slivers)
    labeled, ncomp = ndimage.label(nav > 0)
    comp_sizes = ndimage.sum(nav > 0, labeled, range(1, ncomp + 1))
    main_comp = int(np.argmax(comp_sizes)) + 1
    nav_clean = np.where(labeled == main_comp, nav, np.uint16(0)).astype("<u2")

    # Assert every single kept room is present and connected
    for rid in sorted(KEPT_ROOMS.keys()):
        cnt = int((nav_clean == rid).sum())
        assert cnt > 0, f"Kept room {rid} has 0 walkable cells in main component!"

    # Save nav2.u16 and deterministic nav2.u16.gz
    nav_bytes = nav_clean.tobytes()
    assert len(nav_bytes) == rows * cols * 2
    (OUT_DIR / "nav2.u16").write_bytes(nav_bytes)
    with gzip.GzipFile(filename="", mode="wb", fileobj=(OUT_DIR / "nav2.u16.gz").open("wb"), compresslevel=9, mtime=0) as gz:
        gz.write(nav_bytes)
    print(f"      Walkable cells: {int(np.count_nonzero(nav_clean)):,} (1 connected component, {len(KEPT_ROOMS)} kept rooms)")

    # -------------------------------------------------------------------------
    # [3/8] Build Complete Sanitized POI Catalog (51 POIs) & Verify Reachability
    # -------------------------------------------------------------------------
    print("[3/8] Building sanitized Biotech POI catalog & snapping to verified walkable cells...")

    def make_poi(
        pid: str,
        name: str,
        short_name: str,
        category: str,
        target_local: Tuple[float, float],
        prefer_room: Optional[int] = None,
        booth_number: Optional[int] = None,
        hall_number: Optional[int] = None,
        aliases: Optional[List[str]] = None,
        subtitle: str = "",
        visual_local: Optional[Tuple[float, float]] = None,
    ) -> Dict[str, Any]:
        r, c, slx, sly, rid = snap_to_walkable(nav_clean, target_local[0], target_local[1], x0, y1, res, cx, cy, prefer_room=prefer_room)
        snap_dist = math.hypot(slx - target_local[0], sly - target_local[1])
        assert snap_dist <= 3.5, f"POI {pid} snapped too far ({snap_dist:.2f}m) from {target_local} to {(slx, sly)}"
        entry: Dict[str, Any] = {
            "id": pid,
            "name": name,
            "shortName": short_name,
            "subtitle": subtitle,
            "category": category,
            "floor": 2,
            "roomId": rid,
            "hallNumber": hall_number,
            "boothNumber": booth_number,
            "local": [round(slx, 2), round(sly, 2)],
            "abs": [round(slx + cx, 2), round(sly + cy, 2)],
            "grid": [r, c],
            "walkable": True,
            "aliases": aliases or [],
        }
        if visual_local is not None:
            entry["visualLocal"] = [round(visual_local[0], 2), round(visual_local[1], 2)]
            entry["visualAbs"] = [round(visual_local[0] + cx, 2), round(visual_local[1] + cy, 2)]
        return entry

    pois: List[Dict[str, Any]] = [
        # Halls 1–8
        make_poi("hall_1", "1. Зал «Мишень»", "Зал «Мишень»", "hall", (-132.5, 141.0), prefer_room=1245, hall_number=1, aliases=["зал 1", "мишень", "mishen"]),
        make_poi("hall_2", "2. Зал «Зима»", "Зал «Зима»", "hall", (-74.0, -64.0), prefer_room=1579, hall_number=2, aliases=["зал 2", "зима", "zima"]),
        make_poi("hall_3", "3. Зал «Молекула»", "Зал «Молекула»", "hall", (-98.8, 173.5), prefer_room=1139, hall_number=3, aliases=["зал 3", "молекула", "molekula"]),
        make_poi("hall_4", "4. Зал «Геном»", "Зал «Геном»", "hall", (-99.5, 189.5), prefer_room=1067, hall_number=4, aliases=["зал 4", "геном", "genom"]),
        make_poi("hall_5", "5. Зал «Вектор»", "Зал «Вектор»", "hall", (-59.5, 162.0), prefer_room=1141, hall_number=5, aliases=["зал 5", "вектор", "vektor"]),
        make_poi("hall_6", "6. Зал «Лиганд»", "Зал «Лиганд»", "hall", (-131.0, 173.5), prefer_room=1138, hall_number=6, aliases=["зал 6", "лиганд", "ligand"]),
        make_poi("hall_7", "7. Зал «Динамика»", "Зал «Динамика»", "hall", (-132.5, 157.0), prefer_room=1162, hall_number=7, aliases=["зал 7", "динамика", "dinamika"]),
        make_poi("hall_8", "8. Комната спикеров", "Комната спикеров", "hall", (-131.0, 189.5), prefer_room=1066, hall_number=8, aliases=["зал 8", "спикеры", "speakers"]),
        # Major Spaces
        make_poi("plenary", "Зал пленарных заседаний", "Зал пленарных заседаний", "hall", (4.1, 174.0), prefer_room=1055, aliases=["пленарный зал", "пленарное заседание", "plenary"]),
        make_poi("atom", "Зал «Атом»", "Зал «Атом»", "hall", (123.5, 98.0), prefer_room=1165, aliases=["атом", "atom", "лекционный зал"]),
        make_poi("library", "Библиотека", "Библиотека", "hall", (82.5, 98.0), prefer_room=1325, aliases=["library", "читальный зал"]),
        make_poi("ukrytie", "Укрытие", "Укрытие", "shelter", (-103.0, 141.0), prefer_room=1251, aliases=["shelter", "безопасное помещение"]),
        # Entrances & Registration
        make_poi("entrance_1", "Вход № 1", "Вход № 1", "entrance", (-51.95, 2.65), prefer_room=1108, aliases=["вход 1", "эскалатор 1", "главный вход"], subtitle="Эскалатор · Главный вход"),
        make_poi("entrance_2", "Вход № 2", "Вход № 2", "entrance", (71.95, 34.75), prefer_room=1108, aliases=["вход 2", "эскалатор 2", "восточный вход"], subtitle="Эскалатор · К залу «Атом»"),
        make_poi("kpp_1_registration", "КПП 1 · Регистрация", "КПП 1 · Регистрация", "registration", (-51.95, 2.65), prefer_room=1108,
                 aliases=["кпп 1", "кпп", "регистрация", "бейджи", "аккредитация"], subtitle="1 этаж, входная площадь (спуск по эскалатору Вход № 1 / № 2)", visual_local=(17.0, -43.5)),
        # Services & Event Zones
        make_poi("partnering", "Партнеринг", "Партнеринг", "service", (24.0, 125.0), prefer_room=1108, aliases=["partnering", "деловые встречи", "биржа контактов"]),
        make_poi("poster_session", "Постерная сессия", "Постерная сессия", "service", (-78.0, 114.0), prefer_room=1108, aliases=["постеры", "стендовые доклады", "posters"]),
        make_poi("consultations", "Консультации по биопроцессам", "Консультации по биопроцессам", "service", (-133.5, 96.5), prefer_room=1108, aliases=["консультации", "биопроцессы"]),
        make_poi("coffee_break", "Кофе-брейк", "Кофе-брейк", "service", (-80.5, -50.5), prefer_room=1108, aliases=["кофе", "питание", "фуршет", "coffee"]),
        make_poi("wardrobe", "Гардероб", "Гардероб", "service", (-72.0, -52.0), prefer_room=1579, aliases=["раздевалка", "wardrobe", "одежда"]),
        make_poi("info_1", "Информационно-сервисный пункт (Вход № 1)", "Инфопункт · Вход № 1", "info", (-44.0, 10.0), prefer_room=1108, aliases=["информация", "инфостойка", "место сбора на экскурсию", "экскурсия"], subtitle="Место сбора на экскурсию"),
        make_poi("info_2", "Информационно-сервисный пункт (Библиотека)", "Инфопункт · Библиотека", "info", (81.5, 60.5), prefer_room=1108, aliases=["информация", "инфостойка", "стойка информации"]),
        make_poi("photozone_1", "Фотозона (у зала «Мишень»)", "Фотозона · Север", "photozone", (-107.0, 126.5), prefer_room=1108, aliases=["фотозона", "фото", "photo"]),
        make_poi("photozone_2", "Фотозона (у Входа № 1)", "Фотозона · Атриум", "photozone", (-46.3, 40.1), prefer_room=1108, aliases=["фотозона", "фото", "photo"]),
        make_poi("escalator_mini", "Эскалатор (Постерная сессия)", "Эскалатор · Постеры", "escalator", (-75.95, 121.75), prefer_room=1108, aliases=["эскалатор", "подъем"]),
        # 3 Public WCs
        make_poi("wc_1", "Туалеты (конференц-залы)", "Туалеты · Залы 1–8", "wc", (-91.5, 158.0), prefer_room=1031, aliases=["туалет", "санузел", "wc", "уборная", "мгн"]),
        make_poi("wc_2", "Туалеты (выставочная зона)", "Туалеты · Выставка", "wc", (-39.65, 90.55), prefer_room=1371, aliases=["туалет", "санузел", "wc", "уборная", "мгн"]),
        make_poi("wc_3", "Туалеты (зал «Атом»)", "Туалеты · Атом", "wc", (147.0, 58.0), prefer_room=1434, aliases=["туалет", "санузел", "wc", "уборная", "мгн"]),
    ]

    # Add all 23 Exhibitor Booths 9–31
    for b in BOOTHS_SPEC:
        pois.append(make_poi(
            pid=f"booth_{b['num']}",
            name=f"Стенд {b['num']} · {b['name']}",
            short_name=b["name"],
            category="booth",
            target_local=b["local"],
            prefer_room=1108,
            booth_number=b["num"],
            aliases=b["aliases"] + [str(b["num"]), b["name"].lower()],
            subtitle=f"Выставочный стенд № {b['num']}",
        ))

    # Verify 100% reachability from BOTH Вход № 1 and Вход № 2
    poi_by_id = {p["id"]: p for p in pois}
    reach_from_e1 = bfs_reachable_from(nav_clean, tuple(poi_by_id["entrance_1"]["grid"]))
    reach_from_e2 = bfs_reachable_from(nav_clean, tuple(poi_by_id["entrance_2"]["grid"]))
    for p in pois:
        r, c = p["grid"]
        assert reach_from_e1[r, c], f"POI {p['id']} unreachable from Вход № 1!"
        assert reach_from_e2[r, c], f"POI {p['id']} unreachable from Вход № 2!"
    print(f"      Verified 100% reachability for all {len(pois)} POIs from both Вход № 1 and Вход № 2!")

    # Compute 6 actual A* shortest paths for QA image
    qa_targets = [
        ("hall_1", "1. Зал «Мишень»"),
        ("hall_5", "5. Зал «Вектор»"),
        ("plenary", "Зал пленарных заседаний"),
        ("atom", "Зал «Атом»"),
        ("booth_9", "Стенд 9 · ТД ХИММЕД"),
        ("booth_20", "Стенд 20 · Биолайн"),
    ]
    start_rc = tuple(poi_by_id["entrance_1"]["grid"])
    qa_routes: List[Dict[str, Any]] = []
    for tid, tlabel in qa_targets:
        goal_rc = tuple(poi_by_id[tid]["grid"])
        path_rc, dist_m = astar_path(nav_clean, start_rc, goal_rc, res)
        assert len(path_rc) > 1 and math.isfinite(dist_m), f"A* path failed for {tid}"
        path_local = [(round(x0 + (c + 0.5) * res - cx, 2), round(y1 - (r + 0.5) * res - cy, 2)) for r, c in path_rc]
        qa_routes.append({"target_id": tid, "target_name": tlabel, "distance_m": round(dist_m, 2), "path_local": path_local})
        print(f"      A* Вход № 1 -> {tlabel:26s}: {dist_m:6.1f} m ({len(path_rc)} cells)")

    # -------------------------------------------------------------------------
    # [4/8] Extract Clean Metric Vector Geometry (Shell, Corridors, Islands, Halls)
    # -------------------------------------------------------------------------
    print("[4/8] Extracting clean metric architectural polygons (zero service-zone clutter)...")

    # Outer building silhouette from nav_src cropped to Biotech visible envelope
    shell_mask = (nav_src > 0) & (LX >= -146.5) & (LY <= 204.5)
    # Trim narrow stray SE bottom-east corner & west Zima kitchen tail so shell silhouette is sleek
    shell_mask[(LY < -76.0)] = False
    shell_mask[(LY < -48.0) & (LX < -144.0)] = False
    # Morphological closing merges all internal excluded rooms/walls into ONE clean building silhouette
    k_close = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (29, 29))  # ~4.3m radius
    shell_closed = cv2.morphologyEx(shell_mask.astype(np.uint8), cv2.MORPH_CLOSE, k_close) > 0
    # Ensure walkable area is strictly inside shell
    shell_closed |= (nav_clean > 0)
    shell_closed = cv2.morphologyEx(shell_closed.astype(np.uint8), cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (15, 15))) > 0
    shell_polys, _ = mask_to_polygons(shell_closed, x0, y1, res, cx, cy, eps_m=0.65, min_area_m2=500.0, mode=cv2.RETR_EXTERNAL)
    assert len(shell_polys) >= 1, "Failed to extract outer building silhouette"

    # Walkable public footprint (outer contour + covered island hole polygons)
    # Light closing fills interior structural columns inside corridors/halls without bridging across islands
    k_col = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (13, 13))  # ~1.9m radius
    walk_smooth = cv2.morphologyEx((nav_clean > 0).astype(np.uint8), cv2.MORPH_CLOSE, k_col) > 0
    walk_outer_polys, island_hole_polys = mask_to_polygons(walk_smooth, x0, y1, res, cx, cy, eps_m=0.45, min_area_m2=80.0, mode=cv2.RETR_CCOMP)

    def room_primary_poly(mask: np.ndarray, eps_m: float = 0.35, close_px: int = 9) -> List[Tuple[float, float]]:
        closed = cv2.morphologyEx(mask.astype(np.uint8), cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (close_px, close_px))) > 0
        polys, _ = mask_to_polygons(closed, x0, y1, res, cx, cy, eps_m=eps_m, min_area_m2=10.0, mode=cv2.RETR_EXTERNAL)
        assert len(polys) >= 1, "Empty room polygon"
        return max(polys, key=lambda p: abs(polygon_signed_area(p)))

    # Crisp hall & major space polygons
    hall_shapes: List[Dict[str, Any]] = [
        {"id": "hall_1",  "room_id": 1245, "poly": room_primary_poly(nav_clean == 1245), "fill": PALETTE["hall_teal"], "map_label": "1", "label_local": (-133.0, 141.0), "font_size": 17, "png_font_size": 12.5},
        {"id": "hall_2",  "room_id": 1579, "poly": room_primary_poly((nav_clean == 1579) & (LY <= -54.5)), "fill": PALETTE["hall_teal"], "map_label": "2", "label_local": (-72.0, -64.0), "font_size": 17, "png_font_size": 12.5},
        {"id": "zima_foyer", "room_id": 1579, "poly": room_primary_poly((nav_clean == 1579) & (LY >= -55.0)), "fill": PALETTE["hall_teal_alt"], "map_label": "", "label_local": (-76.0, -52.0), "draw_label": False},
        {"id": "hall_3",  "room_id": 1139, "poly": room_primary_poly(nav_clean == 1139), "fill": PALETTE["hall_teal"], "map_label": "3", "label_local": (-98.8, 173.5), "font_size": 17, "png_font_size": 12.5},
        {"id": "hall_4",  "room_id": 1067, "poly": room_primary_poly(nav_clean == 1067), "fill": PALETTE["hall_teal"], "map_label": "4", "label_local": (-99.5, 189.5), "font_size": 17, "png_font_size": 12.5},
        {"id": "hall_5",  "room_id": 1141, "poly": room_primary_poly(nav_clean == 1141), "fill": PALETTE["hall_teal"], "map_label": "5", "label_local": (-59.5, 161.5), "font_size": 18, "png_font_size": 13.0},
        {"id": "hall_6",  "room_id": 1138, "poly": room_primary_poly(nav_clean == 1138), "fill": PALETTE["hall_teal"], "map_label": "6", "label_local": (-131.0, 173.5), "font_size": 17, "png_font_size": 12.5},
        {"id": "hall_7",  "room_id": 1162, "poly": room_primary_poly(nav_clean == 1162), "fill": PALETTE["hall_teal"], "map_label": "7", "label_local": (-133.0, 157.0), "font_size": 17, "png_font_size": 12.5},
        {"id": "hall_8",  "room_id": 1066, "poly": room_primary_poly(nav_clean == 1066), "fill": PALETTE["hall_teal"], "map_label": "8", "label_local": (-131.0, 189.5), "font_size": 17, "png_font_size": 12.5},
        {"id": "plenary_foyer", "room_id": 1055, "poly": room_primary_poly((nav_clean == 1055) & (LY <= 151.0)), "fill": PALETTE["hall_foyer_soft"], "stroke": "#86cfc5", "map_label": "", "label_local": (4.0, 141.0), "draw_label": False},
        {"id": "plenary", "room_id": 1055, "poly": room_primary_poly((nav_clean == 1055) & (LY >= 150.5) & (LY <= 189.0)), "fill": PALETTE["hall_teal"], "map_label": "Зал пленарных\nзаседаний", "label_local": (4.5, 172.0), "font_size": 13.5, "png_font_size": 10.0},
        {"id": "library", "room_id": 1325, "poly": room_primary_poly(nav_clean == 1325), "fill": PALETTE["hall_teal"], "map_label": "Библиотека", "label_local": (82.5, 99.5), "font_size": 12.0, "png_font_size": 8.8, "vertical": True},
        {"id": "atom",    "room_id": 1165, "poly": atom_semicircle_polygon(), "fill": PALETTE["hall_teal"], "map_label": "Зал «Атом»", "label_local": (124.2, 98.0), "font_size": 14.0, "png_font_size": 10.2},
        {"id": "ukrytie", "room_id": 1251, "poly": room_primary_poly(nav_clean == 1251), "fill": PALETTE["shelter_purple"], "stroke": PALETTE["shelter_purple_dark"], "map_label": "Укрытие", "label_local": (-103.0, 141.0), "font_size": 10.5, "png_font_size": 7.6},
    ]

    # 3 Public WC visual blocks
    wc_shapes: List[Dict[str, Any]] = [
        {"id": "wc_1", "poly": room_primary_poly(np.isin(nav_clean, [1159, 1160, 1173, 1193, 1202]), eps_m=0.4, close_px=15), "label_local": (-95.5, 158.0)},
        {"id": "wc_2", "poly": room_primary_poly(np.isin(nav_clean, [1348, 1370, 1371]) | ((nav_clean == 1108) & (LX >= -46.5) & (LX <= -37.0) & (LY >= 92.0) & (LY <= 100.5)), eps_m=0.4, close_px=15), "label_local": (-41.5, 89.0)},
        {"id": "wc_3", "poly": room_primary_poly(np.isin(nav_clean, [1432, 1434, 1440, 1443, 1448]), eps_m=0.4, close_px=15), "label_local": (151.0, 57.5)},
    ]

    # Service feature strips (Партнеринг, Консультации по биопроцессам)
    strip_shapes: List[Dict[str, Any]] = [
        {"id": "partnering_strip", "poly": rect_polygon(24.0, 125.0, 46.0, 4.4), "fill": PALETTE["service_blue"]},
        {"id": "consult_strip", "poly": rect_polygon(-130.8, 99.5, 3.0, 29.0), "fill": PALETTE["service_blue"]},
    ]

    # Booth polygon footprints
    booth_items: List[Dict[str, Any]] = []
    for b in BOOTHS_SPEC:
        p = poi_by_id[f"booth_{b['num']}"]
        bw, bh = b["size"]
        booth_items.append({
            "num": b["num"],
            "name": b["name"],
            "local": p["local"],
            "abs": p["abs"],
            "poly": rect_polygon(p["local"][0], p["local"][1], bw, bh),
        })

    # KPP 1 Registration banner polygon in South Courtyard (oriented horizontal in rotated PDF frame!)
    kpp_cx_r, kpp_cy_r = rot_cw(17.0, -43.5)
    kpp_rot_corners = [
        (kpp_cx_r - 34.0, kpp_cy_r - 11.5),
        (kpp_cx_r + 34.0, kpp_cy_r - 11.5),
        (kpp_cx_r + 34.0, kpp_cy_r + 11.5),
        (kpp_cx_r - 34.0, kpp_cy_r + 11.5),
    ]
    kpp1_poly_local = [(round(x, 3), round(y, 3)) for x, y in (rot_ccw(xr, yr) for xr, yr in kpp_rot_corners)]

    # -------------------------------------------------------------------------
    # [5/8] Build Sanitized floor2.bin (100% map_p1_binary_spec.json compliant)
    # -------------------------------------------------------------------------
    print("[5/8] Constructing sanitized floor2.bin (masked mint silhouette + crisp Biotech halls + filtered walls)...")

    room_verts_list: List[np.ndarray] = []
    room_idx_list: List[np.ndarray] = []
    room_rgb_list: List[np.ndarray] = []
    v_offset = 0

    def append_room_poly(poly: Sequence[Tuple[float, float]], hex_color: str) -> None:
        nonlocal v_offset
        pts, tris = earclip_triangulate(poly)
        if not tris:
            return
        rgb = hex_to_rgb(hex_color)
        # Emit non-shared or per-polygon uniform-color vertices (guarantees 0 mixed-color triangles!)
        v_arr = np.array(pts, dtype="<f4")
        t_arr = np.array(tris, dtype="<u4").reshape(-1) + np.uint32(v_offset)
        c_arr = np.tile(np.array(rgb, dtype=np.uint8), (len(pts), 1))
        room_verts_list.append(v_arr)
        room_idx_list.append(t_arr)
        room_rgb_list.append(c_arr)
        v_offset += len(pts)

    # Painter's algorithm draw order (bottom -> top, matches MapGLView.kt & venue-map.js!):
    # 1. Outer masked architectural silhouette (#daeeec)
    for p in shell_polys:
        append_room_poly(p, PALETTE["shell_mint"])
    # 2. Public walkable floor footprint (#f7fbfb)
    for p in walk_outer_polys:
        append_room_poly(p, PALETTE["corridor_floor_bin"])
    # 3. Covered pale-mint service islands (#daeeec)
    for p in island_hole_polys:
        append_room_poly(p, PALETTE["shell_mint"])
    # 4. Active Biotech halls & Ukrytie
    for h in hall_shapes:
        append_room_poly(h["poly"], h["fill"])
    # 5. Public WCs
    for w in wc_shapes:
        append_room_poly(w["poly"], PALETTE["wc_gray"])
    # 6. Service strips
    for st in strip_shapes:
        append_room_poly(st["poly"], st["fill"])
    # 7. Booth frames + fills (outer teal frame + slightly inset white fill)
    for b in booth_items:
        append_room_poly(b["poly"], PALETTE["booth_stroke"])
        bw, bh = next(s["size"] for s in BOOTHS_SPEC if s["num"] == b["num"])
        append_room_poly(rect_polygon(b["local"][0], b["local"][1], bw - 0.45, bh - 0.45), PALETTE["booth_fill"])

    room_xy = np.vstack(room_verts_list).astype("<f4")
    room_idx = np.concatenate(room_idx_list).astype("<u4")
    room_rgb = np.vstack(room_rgb_list).astype(np.uint8)

    # Filter source wall_xy / wall_idx strictly to architectural walls bordering nav_clean > 0
    # AND outside all 8 carved doorway openings!
    near_walk = ndimage.binary_dilation(nav_clean > 0, iterations=4)  # ~1.2m around public space
    src_w_xy = bin_src["wall_xy"]
    src_w_idx = bin_src["wall_idx"].reshape(-1, 3)
    w_tris = src_w_xy[src_w_idx]  # (M, 3, 2)
    w_cent = w_tris.mean(axis=1)
    wc_c = np.clip(np.floor((w_cent[:, 0] + cx - x0) / res).astype(int), 0, cols - 1)
    wc_r = np.clip(np.floor((y1 - (w_cent[:, 1] + cy)) / res).astype(int), 0, rows - 1)
    keep_wall = near_walk[wc_r, wc_c]

    # Remove wall triangles inside the carved doorway openings (9 NW doorways + 4 wide Plenary doorways)
    plenary_wall_cutouts = [
        # (r0, r1_incl, c0, c1_incl) converted to local metres
        (728, 738, 1133, 1144),  # Plenary internal west aisle (3.6m)
        (728, 738, 1210, 1221),  # Plenary internal east aisle (3.6m)
        (788, 797, 1182, 1195),  # Plenary south main doorway (4.2m)
        (788, 797, 1128, 1140),  # Plenary south west double doorway (3.9m)
    ]
    for dw in CARVED_DOORWAYS:
        xa, xb, ya, yb = dw["box"]
        in_dw = (w_cent[:, 0] >= xa - 0.15) & (w_cent[:, 0] <= xb + 0.15) & (w_cent[:, 1] >= ya - 0.15) & (w_cent[:, 1] <= yb + 0.15)
        keep_wall &= ~in_dw
    for r_a, r_b, c_a, c_b in plenary_wall_cutouts:
        xa = x0 + c_a * res - cx
        xb = x0 + (c_b + 1) * res - cx
        ya = y1 - (r_b + 1) * res - cy
        yb = y1 - r_a * res - cy
        in_pw = (w_cent[:, 0] >= xa - 0.15) & (w_cent[:, 0] <= xb + 0.15) & (w_cent[:, 1] >= ya - 0.15) & (w_cent[:, 1] <= yb + 0.15)
        keep_wall &= ~in_pw

    # Remove any wall straying far outside public bounds
    keep_wall &= (w_cent[:, 0] >= -142.2) & (w_cent[:, 1] <= 198.6) & (w_cent[:, 1] >= -76.0)
    kept_w_tris = w_tris[keep_wall]  # (K, 3, 2)
    wall_verts_parts = [kept_w_tris.reshape(-1, 2).astype("<f4")]
    wall_idx_parts = [np.arange(kept_w_tris.shape[0] * 3, dtype="<u4")]
    w_v_off = kept_w_tris.shape[0] * 3

    # Add crisp thin sealing wall segments along our clipped corridor boundaries
    seal_segments = [
        ((-141.5, 49.5), (-141.5, 133.5)),  # Far-west wing cut
        ((-127.5, 197.8), (-78.0, 197.8)),  # North NW corridor cut
        (rot_ccw(100.8, 98.0), rot_ccw(166.5, 98.0)),  # North 1165 Atom hall cut
        (rot_ccw(102.0, 14.2), rot_ccw(149.0, 14.2)),  # South Corridor 2391 / Hall D cut
    ]
    for p0, p1 in seal_segments:
        qv, qi = make_wall_quad(p0, p1, thickness=0.35)
        wall_verts_parts.append(qv)
        wall_idx_parts.append(qi + np.uint32(w_v_off))
        w_v_off += len(qv)

    # Spatial trees over kept architectural walls (for floating-door detection & dead-end wall-gap sealing)
    kept_w_verts = kept_w_tris.reshape(-1, 2)
    kept_w_cent = kept_w_tris.mean(axis=1)
    w_vert_tree = cKDTree(kept_w_verts)
    w_cent_tree = cKDTree(kept_w_cent)

    # Filter stair_xy strictly to the 3 public escalators (needed before door classification)
    src_stairs = bin_src["stair_xy"].reshape(-1, 2, 2)
    s_mid = src_stairs.mean(axis=1)
    esc_boxes = [
        (-63.0, 1.0, -49.0, 17.0),    # Esc 31/32 Вход № 1
        (61.0, 21.0, 75.0, 37.0),     # Esc 33/34 Вход № 2
        (-77.0, 118.0, -60.0, 126.0), # Esc 35/36 Mini near Poster session
    ]
    keep_stair = np.zeros(len(src_stairs), dtype=bool)
    for xb0, yb0, xb1, yb1 in esc_boxes:
        keep_stair |= (s_mid[:, 0] >= xb0) & (s_mid[:, 0] <= xb1) & (s_mid[:, 1] >= yb0) & (s_mid[:, 1] <= yb1)
    escalator_segs = src_stairs[keep_stair]
    stair_xy = escalator_segs.reshape(-1, 2).astype("<f4")

    # Build evacuation stairwell reference (original stair_xy + stairs.json Floor-2 multi-flight stairwells + ext=True doors)
    evac_stair_pts_list: List[np.ndarray] = [s_mid]
    for _sid, floors_map in stairs_src.items():
        f2_st = floors_map.get("2") if isinstance(floors_map, dict) else None
        if f2_st and isinstance(f2_st.get("stair"), list) and len(f2_st["stair"]) >= 20:
            arr_st = np.array(f2_st["stair"], dtype=np.float64)
            mids_local = np.column_stack([
                0.5 * (arr_st[:, 0] + arr_st[:, 2]) - cx,
                0.5 * (arr_st[:, 1] + arr_st[:, 3]) - cy,
            ])
            evac_stair_pts_list.append(mids_local)
    stair_tree = cKDTree(np.vstack(evac_stair_pts_list))

    rooms_src_f2 = {r["id"]: r for r in places_src["rooms"] if r["floor"] == 2}
    near_evac_mask = ndimage.binary_dilation(nav_clean > 0, iterations=6)  # ~1.8m
    evac_stair_rids = set()
    for rid_s, rinfo_s in rooms_src_f2.items():
        txt_s = " ".join(rinfo_s.get("nums", []) + rinfo_s.get("names", []) + rinfo_s.get("func", [])).lower()
        if "лестниц" in txt_s and np.any((nav_src == rid_s) & near_evac_mask):
            evac_stair_rids.add(rid_s)
    ext_door_pts = np.array(
        [[d["x"] - cx, d["y"] - cy] for d in places_src["doors"] if d["floor"] == 2 and d.get("ext")],
        dtype=np.float64,
    )

    # Build SKUD access-control index from places_src["access"] & places_src["doors"] (Floor 2)
    # Distinguish:
    #   (1) HARD-LOCKED SKUD doors/lines (electrical switchboards "электрощитов*" or key-locked "ключ*") -> ALWAYS REMOVE!
    #   (2) General SKUD lines/doors (level >= 1) -> REMOVE unless it is a public event-day venue entrance
    #       (connecting 2 distinct kept event halls/rooms like Atom/Library/Plenary/Hall 5, Shelter 1251,
    #        carved NW doorway, evacuation stair, or the sole public route to a Biotech POI such as WC-2).
    skud_acc_by_id = {a["id"]: a for a in places_src.get("access", []) if a.get("floor") == 2}
    hard_skud_pts_list: List[np.ndarray] = []
    soft_skud_pts_list: List[np.ndarray] = []
    for a in skud_acc_by_id.values():
        if int(a.get("level", 0)) < 1 or not a.get("pts"):
            continue
        pts_a = np.array([[p[0] - cx, p[1] - cy] for p in a["pts"]], dtype=np.float64)
        samples_a = []
        for i_s in range(len(pts_a) - 1):
            v_s = pts_a[i_s + 1] - pts_a[i_s]
            L_s = float(np.hypot(v_s[0], v_s[1]))
            steps_s = max(2, int(math.ceil(L_s / 0.3)))
            for t_s in np.linspace(0.0, 1.0, steps_s):
                samples_a.append(pts_a[i_s] + t_s * v_s)
        if not samples_a:
            samples_a.append(pts_a[0])
        arr_sa = np.array(samples_a, dtype=np.float64)
        nm_low = str(a.get("name", "")).lower()
        is_hard = ("электрощитов" in nm_low) or ("элекрощитов" in nm_low) or ("ключ" in nm_low)
        if is_hard:
            hard_skud_pts_list.append(arr_sa)
        else:
            soft_skud_pts_list.append(arr_sa)
    for d_sk in places_src["doors"]:
        if d_sk["floor"] != 2:
            continue
        if int(d_sk.get("access", 0)) == 0 and int(d_sk.get("access_line", 0)) == 0:
            continue
        pt_sk = np.array([[d_sk["x"] - cx, d_sk["y"] - cy]], dtype=np.float64)
        acc_info = skud_acc_by_id.get(d_sk.get("access_line", -1), {})
        nm_low = str(acc_info.get("name", "")).lower()
        is_hard = ("электрощитов" in nm_low) or ("элекрощитов" in nm_low) or ("ключ" in nm_low)
        if is_hard:
            hard_skud_pts_list.append(pt_sk)
        else:
            soft_skud_pts_list.append(pt_sk)

    hard_skud_tree = cKDTree(np.vstack(hard_skud_pts_list)) if hard_skud_pts_list else None
    soft_skud_tree = cKDTree(np.vstack(soft_skud_pts_list)) if soft_skud_pts_list else None

    # Compute shortest-path corridor cells to WC-2 from Вход № 1 / № 2 so the sole public WC-2 entrance
    # (which is only locked on non-event university days) is recognized as an essential public event passage!
    wc2_path_pts_list: List[np.ndarray] = []
    for e_id in ("entrance_1", "entrance_2"):
        p_wc2, _ = astar_path(nav_clean, tuple(poi_by_id[e_id]["grid"]), tuple(poi_by_id["wc_2"]["grid"]), res)
        if p_wc2:
            wc2_path_pts_list.append(np.array(
                [[x0 + (c_p + 0.5) * res - cx, y1 - (r_p + 0.5) * res - cy] for r_p, c_p in p_wc2],
                dtype=np.float64,
            ))
    wc2_path_tree = cKDTree(np.vstack(wc2_path_pts_list)) if wc2_path_pts_list else None

    # Filter door_xy rigorously by spatial door clustering:
    # Keep ONLY genuine two-sided walkable passages, carved NW doorways, Shelter/Entrances/Escalators,
    # and evacuation stairwell / emergency exit doorways; remove all dead-end masked/service doors!
    near_door_mask = ndimage.binary_dilation(nav_clean > 0, iterations=3)
    src_doors = bin_src["door_xy"].reshape(-1, 2, 2)
    d_mid = src_doors.mean(axis=1)
    dc_c = np.clip(np.floor((d_mid[:, 0] + cx - x0) / res).astype(int), 0, cols - 1)
    dc_r = np.clip(np.floor((y1 - (d_mid[:, 1] + cy)) / res).astype(int), 0, rows - 1)
    cand_door_mask = near_door_mask[dc_r, dc_c] & (d_mid[:, 0] > -137.5) & (d_mid[:, 1] < 197.5)
    cand_doors = src_doors[cand_door_mask]
    before_src_segs = int(len(cand_doors))

    # 1. Group src_doors segments into architectural door clusters (1.6m proximity; split multi-door chains >2.9m at 0.45m)
    raw_door_clusters = cluster_door_segments(cand_doors, thresh=1.6)
    door_clusters: List[List[int]] = []
    for g in raw_door_clusters:
        g_pts = cand_doors[g].reshape(-1, 2)
        g_span = math.hypot(float(np.ptp(g_pts[:, 0])), float(np.ptp(g_pts[:, 1])))
        if g_span > 2.9:
            for sg in cluster_door_segments(cand_doors[g], thresh=0.45):
                door_clusters.append([g[i] for i in sg])
        else:
            door_clusters.append(g)

    def _sample_grid(arr: np.ndarray, lx_v: float, ly_v: float) -> int:
        cc = int(math.floor((lx_v + cx - x0) / res))
        rr = int(math.floor((y1 - (ly_v + cy)) / res))
        if 0 <= rr < rows and 0 <= cc < cols:
            return int(arr[rr, cc])
        return 0

    def _classify_door_cluster(segs: np.ndarray) -> Tuple[bool, str, Tuple[float, float]]:
        pts = segs.reshape(-1, 2)
        mx, my = float(pts[:, 0].mean()), float(pts[:, 1].mean())
        span = math.hypot(float(np.ptp(pts[:, 0])), float(np.ptp(pts[:, 1])))
        if span < 0.45:
            return False, "SLIVER", (mx, my)

        # (b) Carved NW conference doorways (within 3.0m)
        for dw in CARVED_DOORWAYS:
            dmx = 0.5 * (dw["box"][0] + dw["box"][1])
            dmy = 0.5 * (dw["box"][2] + dw["box"][3])
            if math.hypot(mx - dmx, my - dmy) <= 3.0:
                return True, "CARVED_DOORWAY", (mx, my)

        # Local disk around door cluster center
        c0 = int(math.floor((mx + cx - x0) / res))
        r0 = int(math.floor((y1 - (my + cy)) / res))
        dr = int(math.ceil(2.4 / res))
        r_lo, r_hi = max(0, r0 - dr), min(rows, r0 + dr + 1)
        c_lo, c_hi = max(0, c0 - dr), min(cols, c0 + dr + 1)
        sub_lx = LX[r_lo:r_hi, c_lo:c_hi]
        sub_ly = LY[r_lo:r_hi, c_lo:c_hi]
        sub_nc = nav_clean[r_lo:r_hi, c_lo:c_hi]
        sub_ns = nav_src[r_lo:r_hi, c_lo:c_hi]
        d2 = (sub_lx - mx) ** 2 + (sub_ly - my) ** 2
        in_18 = d2 <= 1.8 ** 2
        in_22 = d2 <= 2.2 ** 2
        walk_frac = float((sub_nc[in_18] > 0).mean()) if np.any(in_18) else 0.0
        rids_clean = [int(v) for v in np.unique(sub_nc[in_18]) if v > 0]
        rids_src = {int(v) for v in np.unique(sub_ns[in_22]) if v > 0}

        # (c) Shelter (Укрытие 1251), Escalators / Entrances, Evacuation stairwells & exterior emergency exits
        if 1251 in rids_clean:
            return True, "SHELTER", (mx, my)
        for xb0, yb0, xb1, yb1 in esc_boxes:
            if xb0 - 2.0 <= mx <= xb1 + 2.0 and yb0 - 2.0 <= my <= yb1 + 2.0:
                return True, "ESCALATOR", (mx, my)
        sd_stair, _ = stair_tree.query([mx, my])
        if (rids_src & evac_stair_rids) and float(sd_stair) <= 5.0:
            if np.any(np.isin(sub_ns, list(evac_stair_rids)) & (d2 <= 2.4 ** 2)):
                return True, "EVAC_STAIR", (mx, my)
        if len(ext_door_pts) > 0 and float(np.hypot(ext_door_pts[:, 0] - mx, ext_door_pts[:, 1] - my).min()) <= 2.5:
            return True, "EXT_EXIT", (mx, my)

        # Drop floating CAD artifacts disconnected from any architectural wall
        if float(w_vert_tree.query(pts)[0].min()) > 2.5:
            return False, "FLOATING", (mx, my)

        # Drop internal WC-1 cubicle stall doors (matches clean WC-2 & WC-3; keeps all 5 WC-1 entrance/vestibule doors)
        if rids_clean and set(rids_clean).issubset({1159, 1202}):
            return False, "WC_CUBICLE", (mx, my)

        # Reject HARD-LOCKED SKUD doors (electrical switchboards "электрощитовая" & key-locked "нужен ключ")
        # Note: Shelter (1251), Carved NW doorways, and Evacuation stairwells were already handled above!
        if hard_skud_tree is not None and float(hard_skud_tree.query(pts)[0].min()) <= 0.45:
            return False, "SKUD_HARD_LOCKED", (mx, my)

        # (a) Two-sided walkable passage test (walk_frac >= 45% + opposite sides hit nav_clean > 0)
        w_mask = in_22 & (sub_nc > 0)
        if not np.any(w_mask) or walk_frac < 0.45:
            return False, "DEADEND_LOW_WALK", (mx, my)

        vx = float((sub_lx[w_mask] - mx).mean())
        vy = float((sub_ly[w_mask] - my).mean())
        v_norm = math.hypot(vx, vy)
        ux, uy = (vx / v_norm, vy / v_norm) if v_norm > 1e-6 else (0.0, 0.0)

        centered = pts - np.array([mx, my])
        cov = np.cov(centered.T) if len(pts) >= 2 else np.eye(2)
        _, evecs = np.linalg.eigh(cov)
        normal = evecs[:, 0]
        n_pos = any(_sample_grid(nav_clean, mx + d * normal[0], my + d * normal[1]) > 0 for d in (0.8, 1.2, 1.6, 2.0, 2.2))
        n_neg = any(_sample_grid(nav_clean, mx - d * normal[0], my - d * normal[1]) > 0 for d in (0.8, 1.2, 1.6, 2.0, 2.2))

        # Half-plane dead-end check: probe opposite of walkable centroid vector (-u) at 0.9..2.1m
        opp_hits = 0
        if v_norm > 0.15:
            for ang_deg in (-20, 0, 20):
                ca, sa = math.cos(math.radians(ang_deg)), math.sin(math.radians(ang_deg))
                dx, dy = -(ux * ca - uy * sa), -(ux * sa + uy * ca)
                for dist in (0.9, 1.3, 1.7, 2.1):
                    if _sample_grid(nav_clean, mx + dist * dx, my + dist * dy) > 0:
                        opp_hits += 1
        else:
            opp_hits = 12

        # Inter-room check across opposite rays within +/-30 deg of principal normal
        n_ang = math.degrees(math.atan2(normal[1], normal[0]))
        diff_rooms_opposite = False
        for off in (-30, -15, 0, 15, 30):
            rad = math.radians(n_ang + off)
            dx, dy = math.cos(rad), math.sin(rad)
            p_c = {_sample_grid(nav_clean, mx + d * dx, my + d * dy) for d in (0.6, 1.0, 1.4)} - {0}
            n_c = {_sample_grid(nav_clean, mx - d * dx, my - d * dy) for d in (0.6, 1.0, 1.4)} - {0}
            if p_c and n_c and not (p_c & n_c):
                diff_rooms_opposite = True
                break

        normal_perp_to_u = abs(float(normal[0] * ux + normal[1] * uy)) < 0.45
        if diff_rooms_opposite and (opp_hits >= 3 or v_norm < 0.35 or normal_perp_to_u):
            return True, "PASSAGE_2ROOM", (mx, my)

        # Same-room two-sided passage:
        # (1) Reject any SKUD-locked same-room door UNLESS it is on the sole public event route to WC-2!
        if soft_skud_tree is not None and float(soft_skud_tree.query(pts)[0].min()) <= 0.45:
            on_wc2_route = wc2_path_tree is not None and float(wc2_path_tree.query([mx, my])[0]) <= 2.0
            if not on_wc2_route:
                return False, "SKUD_LOCKED_PASSAGE", (mx, my)

        # (2) Also require deep walkable clearance (3.5..6.5m) on BOTH sides of normal
        # so doors opening into thin clipped masked-island slivers (Island 1 / Inner Curved Atrium) are removed!
        if opp_hits >= 3 and v_norm < 0.50 and ((n_pos and n_neg) or v_norm < 0.35):
            pos_deep = sum(_sample_grid(nav_clean, mx + d * normal[0], my + d * normal[1]) > 0 for d in (3.5, 4.5, 5.5, 6.5))
            neg_deep = sum(_sample_grid(nav_clean, mx - d * normal[0], my - d * normal[1]) > 0 for d in (3.5, 4.5, 5.5, 6.5))
            if min(pos_deep, neg_deep) >= 1:
                return True, "PASSAGE_2SIDE", (mx, my)
            return False, "SLIVER_DEADEND", (mx, my)

        return False, "DEADEND_MASKED", (mx, my)

    kept_door_clusters: List[Tuple[List[int], str, Tuple[float, float]]] = []
    removed_door_clusters: List[Tuple[List[int], str, Tuple[float, float]]] = []
    kept_by_reason: Dict[str, int] = {}
    for g in door_clusters:
        keep_ok, reason, center_pt = _classify_door_cluster(cand_doors[g])
        if keep_ok:
            kept_door_clusters.append((g, reason, center_pt))
            kept_by_reason[reason] = kept_by_reason.get(reason, 0) + 1
        else:
            removed_door_clusters.append((g, reason, center_pt))

    kept_doors = np.vstack([cand_doors[g] for g, _, _ in kept_door_clusters]) if kept_door_clusters else np.zeros((0, 2, 2), dtype="<f4")
    removed_doors = np.vstack([cand_doors[g] for g, _, _ in removed_door_clusters]) if removed_door_clusters else np.zeros((0, 2, 2), dtype="<f4")

    # Seal wall gaps left behind removed dead-end doors with thin 0.35m wall quads snapped flush to wall_xy jambs
    door_seal_lines: List[Tuple[Tuple[float, float], Tuple[float, float]]] = []
    for g, reason, (mx, my) in removed_door_clusters:
        if reason in ("WC_CUBICLE", "SLIVER", "FLOATING"):
            continue
        pts = cand_doors[g].reshape(-1, 2)
        dists, w_idxs = w_vert_tree.query(pts)

        rad_u = 5.0 if reason in ("SLIVER_DEADEND", "SKUD_LOCKED_PASSAGE") else 2.2
        c0 = int(math.floor((mx + cx - x0) / res))
        r0 = int(math.floor((y1 - (my + cy)) / res))
        dr = int(math.ceil(rad_u / res))
        r_lo, r_hi = max(0, r0 - dr), min(rows, r0 + dr + 1)
        c_lo, c_hi = max(0, c0 - dr), min(cols, c0 + dr + 1)
        sub_lx = LX[r_lo:r_hi, c_lo:c_hi]
        sub_ly = LY[r_lo:r_hi, c_lo:c_hi]
        sub_nc = nav_clean[r_lo:r_hi, c_lo:c_hi]
        wm = ((sub_lx - mx) ** 2 + (sub_ly - my) ** 2 <= rad_u ** 2) & (sub_nc > 0)
        ux, uy, vn_l = 0.0, 0.0, 0.0
        if np.any(wm):
            vx, vy = float((sub_lx[wm] - mx).mean()), float((sub_ly[wm] - my).mean())
            vn_l = math.hypot(vx, vy)
            if vn_l > 0.20:
                ux, uy = vx / vn_l, vy / vn_l

        best_pair: Optional[Tuple[np.ndarray, np.ndarray]] = None
        best_span = 0.0
        for j_tol in (0.22, 0.45, 0.65):
            mask_j = dists <= j_tol
            if int(mask_j.sum()) < 2:
                continue
            w_cand = np.unique(kept_w_verts[w_idxs[mask_j]], axis=0)
            if len(w_cand) < 2:
                continue
            for i in range(len(w_cand)):
                for j in range(i + 1, len(w_cand)):
                    v = w_cand[j] - w_cand[i]
                    L = float(np.hypot(v[0], v[1]))
                    if L < 0.60 or L > 3.60:
                        continue
                    if vn_l > 0.25 and abs(float((v[0] * ux + v[1] * uy) / L)) > 0.40:
                        continue
                    samples = np.array([w_cand[i] + t * v for t in (0.3, 0.5, 0.7)])
                    sd, _ = w_cent_tree.query(samples)
                    if float(sd.max()) < 0.32:
                        continue
                    if L > best_span:
                        best_span = L
                        best_pair = (w_cand[i], w_cand[j])
            if best_pair is not None:
                break

        if best_pair is not None:
            p0_w, p1_w = best_pair
            u_seg = (p1_w - p0_w) / best_span
            p0_e = (float(p0_w[0] - 0.06 * u_seg[0]), float(p0_w[1] - 0.06 * u_seg[1]))
            p1_e = (float(p1_w[0] + 0.06 * u_seg[0]), float(p1_w[1] + 0.06 * u_seg[1]))
            qv, qi = make_wall_quad(p0_e, p1_e, thickness=0.35)
            wall_verts_parts.append(qv)
            wall_idx_parts.append(qi + np.uint32(w_v_off))
            w_v_off += len(qv)
            door_seal_lines.append((p0_e, p1_e))

    wall_xy = np.vstack(wall_verts_parts).astype("<f4")
    wall_idx = np.concatenate(wall_idx_parts).astype("<u4")

    # Add crisp carved doorway lines (9 openings)
    new_door_segs = []
    for dw in CARVED_DOORWAYS:
        xa, xb, ya, yb = dw["box"]
        if dw["axis"] == "x":
            xm = 0.5 * (xa + xb)
            new_door_segs.append([[xm, ya], [xm, yb]])
        else:
            ym = 0.5 * (ya + yb)
            new_door_segs.append([[xa, ym], [xb, ym]])
    carved_door_arr = np.array(new_door_segs, dtype="<f4")
    door_xy = np.vstack([kept_doors, carved_door_arr]).reshape(-1, 2).astype("<f4")

    door_qa_stats: Dict[str, Any] = {
        "before_src_segs": before_src_segs,
        "before_total_segs": before_src_segs + len(carved_door_arr),
        "after_src_segs": int(len(kept_doors)),
        "after_total_segs": int(len(door_xy) // 2),
        "removed_src_segs": int(len(removed_doors)),
        "removed_pct": 100.0 * len(removed_doors) / max(1, before_src_segs + len(carved_door_arr)),
        "carved_segs": int(len(carved_door_arr)),
        "total_clusters": len(door_clusters),
        "kept_clusters": len(kept_door_clusters),
        "removed_clusters": len(removed_door_clusters),
        "kept_by_reason": kept_by_reason,
        "wall_gaps_sealed": len(door_seal_lines),
    }
    print(
        f"      Door filter BEFORE vs AFTER: "
        f"{door_qa_stats['before_total_segs']} -> {door_qa_stats['after_total_segs']} segs "
        f"(-{door_qa_stats['removed_src_segs']} dead-end segs, -{door_qa_stats['removed_pct']:.1f}%)"
    )
    print(
        f"      Door clusters: total={door_qa_stats['total_clusters']} | "
        f"kept={door_qa_stats['kept_clusters']} {kept_by_reason} (+{len(carved_door_arr)} carved) | "
        f"removed={door_qa_stats['removed_clusters']} | wall_gaps_sealed={door_qa_stats['wall_gaps_sealed']}"
    )

    # Filter furn_xy strictly to Зал «Атом» amphitheater seats inside nav_clean == 1165
    src_furn = bin_src["furn_xy"].reshape(-1, 2, 2)
    f_mid = src_furn.mean(axis=1)
    fc_c = np.clip(np.floor((f_mid[:, 0] + cx - x0) / res).astype(int), 0, cols - 1)
    fc_r = np.clip(np.floor((y1 - (f_mid[:, 1] + cy)) / res).astype(int), 0, rows - 1)
    keep_furn = (nav_clean[fc_r, fc_c] == 1165)
    atom_furn_segs = src_furn[keep_furn]
    furn_xy = atom_furn_segs.reshape(-1, 2).astype("<f4")

    empty_lines = np.zeros((0, 2), dtype="<f4")
    write_floor_bin(
        OUT_DIR / "floor2.bin",
        [
            ("wall_xy", "float32", wall_xy),
            ("wall_idx", "uint32", wall_idx),
            ("room_xy", "float32", room_xy),
            ("room_idx", "uint32", room_idx),
            ("room_rgb", "uint8", room_rgb),
            ("door_xy", "float32", door_xy),
            ("stair_xy", "float32", stair_xy),
            ("furn_xy", "float32", furn_xy),
            ("roof_xy", "float32", empty_lines),
            ("fence_xy", "float32", empty_lines),
            ("path_xy", "float32", empty_lines),
            ("edit_xy", "float32", empty_lines),
        ],
    )
    print(f"      floor2.bin written: room_tris={len(room_idx)//3}, wall_tris={len(wall_idx)//3}, doors={len(door_xy)//2}, escalators={len(stair_xy)//2}, furn={len(furn_xy)//2}")

    # -------------------------------------------------------------------------
    # [6/8] Generate Sanitized meta.json, places.json, event-map.json, companion files
    # -------------------------------------------------------------------------
    print("[6/8] Generating sanitized meta.json, places.json, event-map.json, stairs.json, walked.json...")

    # Compute exact pole-of-inaccessibility, anchor [r, c], and area for every kept room
    room_stats: Dict[int, Dict[str, Any]] = {}
    for rid in sorted(KEPT_ROOMS.keys()):
        m = (nav_clean == rid)
        area_m2 = round(float(m.sum()) * (res * res), 1)
        dist_tf = ndimage.distance_transform_edt(m)
        best_flat = int(np.argmax(dist_tf))
        pr, pc = divmod(best_flat, cols)
        px_abs = round(x0 + (pc + 0.5) * res, 2)
        py_abs = round(y1 - (pr + 0.5) * res, 2)
        room_stats[rid] = {
            "area": area_m2,
            "pole_abs": [px_abs, py_abs],
            "pole_local": [round(px_abs - cx, 2), round(py_abs - cy, 2)],
            "anchor": [int(pr), int(pc)],
            "width": round(float(dist_tf[pr, pc]) * 2.0 * res, 2),
        }

    # Compute active Floor-2 bbox in local coords
    rs_nz, cs_nz = np.where(nav_clean > 0)
    bbox_local = [
        round(float(x0 + cs_nz.min() * res - cx) - 6.0, 2),
        round(float(y1 - rs_nz.max() * res - cy) - 6.0, 2),
        round(float(x0 + cs_nz.max() * res - cx) + 6.0, 2),
        round(float(y1 - rs_nz.min() * res - cy) + 6.0, 2),
    ]
    bbox_abs = [round(bbox_local[0] + cx, 2), round(bbox_local[1] + cy, 2), round(bbox_local[2] + cx, 2), round(bbox_local[3] + cy, 2)]

    # Build sanitized meta.json labels (local metres)
    meta_labels: List[List[Any]] = []
    for p in pois:
        if p["category"] == "registration":
            continue  # Floor 1 exterior courtyard banner
        lx, ly = p["local"]
        if p["category"] in ("hall", "shelter"):
            meta_labels.append([lx, ly, p["name"], "", 2])
        elif p["category"] == "entrance":
            meta_labels.append([lx, ly, p["name"], p["subtitle"], 2])
        elif p["category"] == "booth":
            meta_labels.append([lx, ly, f"Стенд {p['boothNumber']}", p["shortName"], 1])
        elif p["category"] in ("service", "info", "photozone", "wc", "escalator"):
            meta_labels.append([lx, ly, p["shortName"], p["subtitle"], 1])

    # Public escalator connectors (Floor 2 ONLY!)
    esc_specs = [
        {"id": 20, "name": "Вход № 1 (Эскалатор)", "poi_id": "entrance_1", "near": "Информационно-сервисный пункт", "esc": ["31", "32"], "bbox_local": [-61.79, 2.61, -50.34, 15.16]},
        {"id": 21, "name": "Вход № 2 (Эскалатор)", "poi_id": "entrance_2", "near": "Библиотека", "esc": ["33", "34"], "bbox_local": [63.0, 22.73, 73.44, 35.84]},
        {"id": 22, "name": "Эскалатор (Постерная сессия)", "poi_id": "escalator_mini", "near": "Постерная сессия", "esc": ["35", "36"], "bbox_local": [-74.89, 119.1, -62.6, 124.6]},
    ]
    meta_conns = []
    places_conns = []
    for ec in esc_specs:
        ep = poi_by_id[ec["poi_id"]]
        meta_conns.append({
            "kind": "escalator",
            "name": ec["name"],
            "pos": {"2": ep["local"]},
        })
        bx0, by0, bx1, by1 = ec["bbox_local"]
        places_conns.append({
            "id": ec["id"],
            "kind": "escalator",
            "name": ec["name"],
            "floors": [2],
            "pos": {"2": [ep["abs"][0], ep["abs"][1], ep["grid"][0], ep["grid"][1]]},
            "near": ec["near"],
            "esc": ec["esc"],
            "bbox": [round(bx0 + cx, 2), round(by0 + cy, 2), round(bx1 + cx, 2), round(by1 + cy, 2)],
        })

    # Sanitized meta.json (Floor-2-only!)
    title_str = "Сириус БИОТЕХ 2026/2027 · НТУ «Сириус», 2 этаж"
    meta_out = {
        "title": title_str,
        "center": meta_src["center"],
        "grid": grid,
        "floors": [
            {
                "n": 2,
                "elev": 5.25,
                "name": "2 этаж (Сириус БИОТЕХ)",
                "bbox": bbox_local,
                "labels": meta_labels,
                "walls": int(len(wall_idx) // 3),
                "rooms": int(len(room_idx) // 3),
            }
        ],
        "rooms": [[rid, 2, KEPT_ROOMS[rid]["title"]] for rid in sorted(KEPT_ROOMS.keys())],
        "conns": meta_conns,
        "access": [],
        "access_rooms": [],
        "geo": meta_src.get("geo"),
    }
    (OUT_DIR / "meta.json").write_text(json.dumps(meta_out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # Build places.json rooms (Floor-2-only, sanitized, with merged booths/services in 1108 & 1579 so native Search finds all POIs!)
    places_rooms: List[Dict[str, Any]] = []
    for rid in sorted(KEPT_ROOMS.keys()):
        info = KEPT_ROOMS[rid]
        st = room_stats[rid]
        nums: List[str] = []
        names: List[str] = []
        labels_abs: List[List[float]] = []

        if rid == 1108:
            # Attach every exhibition booth & corridor service/escalator POI located inside 1108
            for p in pois:
                if p["roomId"] == 1108 and p["category"] in ("booth", "service", "info", "photozone", "entrance", "registration", "escalator"):
                    if p["category"] == "booth":
                        nums.append(f"Стенд {p['boothNumber']}")
                        names.append(p["shortName"])
                    else:
                        nums.append(p["name"])
                        names.append(p["subtitle"])
                    labels_abs.append(p["abs"])
        elif rid == 1579:
            # Зал «Зима» + Гардероб
            zima_p = poi_by_id["hall_2"]
            ward_p = poi_by_id["wardrobe"]
            nums = ["2. Зал «Зима»", "Гардероб"]
            names = ["Зал «Зима»", "Гардероб участников"]
            labels_abs = [zima_p["abs"], ward_p["abs"]]
        else:
            nums = [info["title"]]
            names = [""]
            # For Atom hall, center pole right on the semicircular amphitheater!
            if rid == 1165:
                atom_p = poi_by_id["atom"]
                st = dict(st, pole_abs=atom_p["abs"], anchor=atom_p["grid"])
                labels_abs = [atom_p["abs"]]
            elif rid == 1055:
                plen_p = poi_by_id["plenary"]
                st = dict(st, pole_abs=plen_p["abs"], anchor=plen_p["grid"])
                labels_abs = [plen_p["abs"]]
            else:
                labels_abs = [st["pole_abs"]]

        places_rooms.append({
            "id": rid,
            "floor": 2,
            "nums": nums,
            "names": names,
            "func": info["func"],
            "zone": None,
            "area": st["area"],
            "pole": st["pole_abs"],
            "labels": labels_abs,
            "reach": True,
            "anchor": st["anchor"],
            "void": False,
            "width": st["width"],
        })

    # Sanitized Floor-2 doors (ONLY genuinely passable doors connecting >= 2 kept rooms in nav_clean, zero SKUD!) + 9 carved doorways
    kept_set = set(KEPT_ROOMS.keys())
    places_doors: List[Dict[str, Any]] = []
    for d in places_src["doors"]:
        if d["floor"] != 2:
            continue
        adj = [r for r in d["rooms"] if r in kept_set]
        if len(adj) < 2:
            continue
        dlx, dly = d["x"] - cx, d["y"] - cy
        dc = int(np.clip(math.floor((d["x"] - x0) / res), 0, cols - 1))
        dr = int(np.clip(math.floor((y1 - d["y"]) / res), 0, rows - 1))
        if not near_door_mask[dr, dc]:
            continue
        # Reject hard-locked SKUD doors (electrical rooms / key-only service doors) from places.json too!
        if hard_skud_tree is not None and float(hard_skud_tree.query([dlx, dly])[0]) <= 1.2:
            continue
        # Ensure >= 2 distinct kept rooms are ACTUALLY walkable in nav_clean within 2.0m (filters clipped dead-ends)
        rad_d = int(math.ceil(2.0 / res))
        sub_d = nav_clean[max(0, dr - rad_d) : min(rows, dr + rad_d + 1), max(0, dc - rad_d) : min(cols, dc + rad_d + 1)]
        present_rids = [int(v) for v in np.unique(sub_d) if v > 0]
        if len(present_rids) < 2 or float((sub_d > 0).mean()) < 0.40:
            continue
        places_doors.append({
            "id": int(d["id"]),
            "floor": 2,
            "x": round(float(d["x"]), 2),
            "y": round(float(d["y"]), 2),
            "rooms": sorted(present_rids),
            "ext": False,
            "size": round(float(d.get("size", 1.5)), 2),
            "access": 0,
            "access_line": 0,
            "schedule": [],
        })
    for dw in CARVED_DOORWAYS:
        xa, xb, ya, yb = dw["box"]
        places_doors.append({
            "id": dw["door_id"],
            "floor": 2,
            "x": round(0.5 * (xa + xb) + cx, 2),
            "y": round(0.5 * (ya + yb) + cy, 2),
            "rooms": list(dw["rooms"]),
            "ext": False,
            "size": dw["width_m"],
            "access": 0,
            "access_line": 0,
            "schedule": [],
        })

    places_out = {
        "title": title_str,
        "grid": grid,
        "center": meta_src["center"],
        "floors": [
            {
                "n": 2,
                "elev": 5.25,
                "name": "2 этаж (Сириус БИОТЕХ)",
                "wall_h": 5.1,
            }
        ],
        "rooms": places_rooms,
        "doors": places_doors,
        "conn": places_conns,
        "access": [],
        "access_rooms": [],
        "geo": meta_src.get("geo"),
        "pois": pois,
    }
    (OUT_DIR / "places.json").write_text(json.dumps(places_out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # Companion files required by web/src/venue-worker.js
    (OUT_DIR / "stairs.json").write_text("{}\n", encoding="utf-8")
    (OUT_DIR / "walked.json").write_text('{"floors":{}}\n', encoding="utf-8")

    # Build rich event-map.json for KMP Compose & PWA UI
    event_map_out = {
        "schemaVersion": "1.0",
        "event": "Сириус БИОТЕХ 2026/2027",
        "venue": "Научно-технологический университет «Сириус»",
        "floor": 2,
        "elevMetres": 5.25,
        "coordinateFrame": {
            "center": meta_src["center"],
            "formula": "abs = local + center",
            "grid": grid,
            "pdfDisplayRotationDeg": -DISPLAY_ROT_CW_DEG,
            "pdfDisplayRotationNote": "Rotate local Floor-2 north-up coordinates by +17.6 deg CW (CSS/Canvas -17.6 deg CCW in Y-down screen space) to align East Wing vertically like the official Biotech PDF.",
        },
        "walkableBoundsLocal": bbox_local,
        "walkableBoundsAbs": bbox_abs,
        "palette": PALETTE,
        "halls": [
            {
                "id": p["id"],
                "legendNumber": p["hallNumber"],
                "name": p["name"],
                "shortName": p["shortName"],
                "roomId": p["roomId"],
                "category": p["category"],
                "areaM2": room_stats[p["roomId"]]["area"],
                "local": p["local"],
                "abs": p["abs"],
                "polygonLocal": next((h["poly"] for h in hall_shapes if h["id"] == p["id"]), []),
                "color": PALETTE["shelter_purple"] if p["category"] == "shelter" else PALETTE["hall_teal"],
                "aliases": p["aliases"],
            }
            for p in pois if p["category"] in ("hall", "shelter")
        ],
        "booths": [
            {
                "id": f"booth_{b['num']}",
                "boothNumber": b["num"],
                "name": b["name"],
                "label": f"{b['num']}. {b['name']}",
                "roomId": poi_by_id[f"booth_{b['num']}"]["roomId"],
                "local": b["local"],
                "abs": b["abs"],
                "polygonLocal": b["poly"],
                "aliases": poi_by_id[f"booth_{b['num']}"]["aliases"],
            }
            for b in booth_items
        ],
        "services": [
            {
                "id": p["id"],
                "name": p["name"],
                "shortName": p["shortName"],
                "subtitle": p["subtitle"],
                "category": p["category"],
                "roomId": p["roomId"],
                "local": p["local"],
                "abs": p["abs"],
                "visualLocal": p.get("visualLocal", p["local"]),
                "aliases": p["aliases"],
            }
            for p in pois if p["category"] not in ("hall", "shelter", "booth")
        ],
        "carvedDoorways": [
            {
                "doorId": dw["door_id"],
                "name": dw["name"],
                "rooms": list(dw["rooms"]),
                "widthM": dw["width_m"],
                "centerLocal": [round(0.5 * (dw["box"][0] + dw["box"][1]), 2), round(0.5 * (dw["box"][2] + dw["box"][3]), 2)],
                "centerAbs": [round(0.5 * (dw["box"][0] + dw["box"][1]) + cx, 2), round(0.5 * (dw["box"][2] + dw["box"][3]) + cy, 2)],
            }
            for dw in CARVED_DOORWAYS
        ],
        "legend": {
            "halls": [p["name"] for p in pois if p["category"] == "hall" and p["hallNumber"] is not None],
            "majorSpaces": ["Зал пленарных заседаний", "Зал «Атом»", "Библиотека", "Укрытие"],
            "booths": [f"{b['num']}. {b['name']}" for b in BOOTHS_SPEC],
            "services": [
                "Информационно-сервисный пункт",
                "Гардероб",
                "Кофе-брейк",
                "Партнеринг",
                "Постерная сессия",
                "Консультации по биопроцессам",
                "Фотозона",
                "Туалеты",
                "КПП 1 · Регистрация",
                "Вход № 1",
                "Вход № 2",
            ],
        },
        "qaRoutes": [
            {"from": "Вход № 1", "to": r["target_name"], "distanceM": r["distance_m"]}
            for r in qa_routes
        ],
    }
    (OUT_DIR / "event-map.json").write_text(json.dumps(event_map_out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # -------------------------------------------------------------------------
    # [7/8] Render biotech-floor2-fused.svg, biotech-floor2-fused.png, biotech-floor2-overlay-qa.png
    # -------------------------------------------------------------------------
    print("[7/8] Rendering biotech-floor2-fused.svg, biotech-floor2-fused.png (3200x2240), and biotech-floor2-overlay-qa.png...")
    generate_svg(
        OUT_DIR / "biotech-floor2-fused.svg",
        shell_polys, walk_outer_polys, island_hole_polys,
        hall_shapes, wc_shapes, strip_shapes, booth_items,
        escalator_segs, atom_furn_segs, pois, kpp1_poly_local,
    )
    render_fused_png(
        OUT_DIR / "biotech-floor2-fused.png",
        shell_polys, walk_outer_polys, island_hole_polys,
        hall_shapes, wc_shapes, strip_shapes, booth_items,
        escalator_segs, atom_furn_segs, kpp1_poly_local,
    )
    render_qa_overlay_png(
        OUT_DIR / "biotech-floor2-overlay-qa.png",
        nav_src, nav_clean, grid, meta_src["center"], pois, qa_routes,
    )
    render_doors_qa_png(
        OUT_DIR / "biotech-floor2-doors-qa.png",
        room_xy, room_idx, room_rgb, wall_xy, wall_idx, escalator_segs,
        kept_doors, carved_door_arr, removed_doors, door_seal_lines, door_qa_stats,
    )

    # -------------------------------------------------------------------------
    # [8/8] Comprehensive Self-Check Suite
    # -------------------------------------------------------------------------
    print("[8/8] Running automated self-checks (binary contract, 102/102 shortest paths, privacy/sanitization)...")

    # 8a. Verify all required files exist
    required_files = [
        "floor2.bin", "nav2.u16", "nav2.u16.gz", "meta.json", "places.json",
        "event-map.json", "biotech-floor2-fused.svg", "biotech-floor2-fused.png",
        "biotech-floor2-overlay-qa.png", "biotech-floor2-doors-qa.png", "stairs.json", "walked.json",
    ]
    for fn in required_files:
        fp = OUT_DIR / fn
        assert fp.exists() and fp.stat().st_size > 0, f"Missing or empty output file: {fp}"

    # 8a-2. Verify ALL 102/102 8-connected shortest paths (51 POIs x 2 entrances) with 0 masked-zone intrusions!
    all_poi_rcs = [tuple(p["grid"]) for p in pois]
    reach_1, intr_1 = dijkstra_verify_all_paths(nav_clean, tuple(poi_by_id["entrance_1"]["grid"]), all_poi_rcs, res)
    reach_2, intr_2 = dijkstra_verify_all_paths(nav_clean, tuple(poi_by_id["entrance_2"]["grid"]), all_poi_rcs, res)
    total_verified_paths = reach_1 + reach_2
    total_intrusions = intr_1 + intr_2
    assert reach_1 == len(pois) and reach_2 == len(pois), f"Path verification failed: e1={reach_1}/{len(pois)}, e2={reach_2}/{len(pois)}"
    assert total_intrusions == 0, f"Found {total_intrusions} masked-zone intrusions across 102 paths!"
    print(f"      Shortest-path QA: {len(pois)}/{len(pois)} POIs reachable, {total_verified_paths}/{len(pois)*2} A*/Dijkstra paths verified, {total_intrusions} intrusions")

    # 8a-3. Verify 1 connected 4-conn component, 51/51 POIs & 33/33 rooms reachable, and max-min clearance bounds!
    lbl_4, ncomp_4 = ndimage.label(nav_clean > 0)
    assert ncomp_4 == 1, f"Expected 1 4-connected walkable component, got {ncomp_4}!"
    reach_e1_4 = bfs_reachable_from(nav_clean, tuple(poi_by_id["entrance_1"]["grid"]))
    reach_e2_4 = bfs_reachable_from(nav_clean, tuple(poi_by_id["entrance_2"]["grid"]))
    for rm in places_rooms:
        ar, ac = rm["anchor"]
        assert reach_e1_4[ar, ac] and reach_e2_4[ar, ac], f"Room {rm['id']} anchor {[ar, ac]} unreachable in 4-conn BFS!"
    dt_clr = ndimage.distance_transform_edt(nav_clean > 0)
    rs_c, cs_c = np.where(nav_clean > 0)
    r_cmin, r_cmax = int(rs_c.min()), int(rs_c.max())
    c_cmin, c_cmax = int(cs_c.min()), int(cs_c.max())
    H_c, W_c = r_cmax - r_cmin + 1, c_cmax - c_cmin + 1
    sub_dt_c = dt_clr[r_cmin : r_cmax + 1, c_cmin : c_cmax + 1]
    best_clr = np.zeros((H_c, W_c), dtype=np.float32)
    e1_r0, e1_c0 = poi_by_id["entrance_1"]["grid"][0] - r_cmin, poi_by_id["entrance_1"]["grid"][1] - c_cmin
    best_clr[e1_r0, e1_c0] = sub_dt_c[e1_r0, e1_c0]
    pq_c: List[Tuple[float, int, int]] = [(-float(best_clr[e1_r0, e1_c0]), e1_r0, e1_c0)]
    while pq_c:
        neg_v, rr, cc = heapq.heappop(pq_c)
        val = -neg_v
        if val < best_clr[rr, cc] - 1e-6:
            continue
        for dr_c, dc_c in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            nr, nc = rr + dr_c, cc + dc_c
            if 0 <= nr < H_c and 0 <= nc < W_c and sub_dt_c[nr, nc] > 0:
                nv = min(val, float(sub_dt_c[nr, nc]))
                if nv > best_clr[nr, nc] + 1e-6:
                    best_clr[nr, nc] = nv
                    heapq.heappush(pq_c, (-nv, nr, nc))
    min_clr_by_id = {"plenary": 1.20}
    clr_report = []
    min_all_poi_clr = float("inf")
    min_all_poi_id = ""
    for p in pois:
        pid_c = p["id"]
        gr_c, gc_c = p["grid"]
        local_clr_m = float(dt_clr[gr_c, gc_c]) * res
        path_clr_m = float(best_clr[gr_c - r_cmin, gc_c - c_cmin]) * res
        req_m = min_clr_by_id.get(pid_c, 0.90)
        assert local_clr_m >= req_m - 1e-6, f"Local wall clearance pinch for {pid_c}: {local_clr_m:.3f}m < {req_m:.2f}m!"
        assert path_clr_m >= req_m - 1e-6, f"Route clearance pinch for {pid_c}: {path_clr_m:.3f}m < {req_m:.2f}m!"
        if path_clr_m < min_all_poi_clr:
            min_all_poi_clr = path_clr_m
            min_all_poi_id = pid_c
        if pid_c in ("plenary", "ukrytie", "library", "wc_1", "wc_2", "wc_3", "booth_15"):
            clr_report.append(f"{pid_c}={path_clr_m:.2f}m")
    print(
        f"      Clearance QA (all {len(pois)}/{len(pois)} POIs >=0.90m, min={min_all_poi_id}:{min_all_poi_clr:.2f}m): "
        f"{', '.join(clr_report)} | {len(places_rooms)}/{len(places_rooms)} rooms reachable (4-conn)"
    )

    # 8b. Verify nav2.u16 and nav2.u16.gz match byte-for-byte
    raw_u16 = (OUT_DIR / "nav2.u16").read_bytes()
    assert len(raw_u16) == 11515956, f"Unexpected nav2.u16 size: {len(raw_u16)}"
    assert gzip.decompress((OUT_DIR / "nav2.u16.gz").read_bytes()) == raw_u16, "nav2.u16.gz round-trip mismatch!"
    nav_check = np.frombuffer(raw_u16, dtype="<u2").reshape(rows, cols)
    assert set(int(x) for x in np.unique(nav_check) if x != 0) == kept_set, "Unexpected room ID in nav2.u16!"

    # 8c. Verify floor2.bin parses cleanly under MapData.kt / venue-map.js contract
    parsed = read_floor_bin(OUT_DIR / "floor2.bin")
    req_layers = ["wall_xy", "wall_idx", "room_xy", "room_idx", "room_rgb", "door_xy", "stair_xy", "furn_xy", "roof_xy", "fence_xy", "path_xy", "edit_xy"]
    for k in req_layers:
        assert k in parsed, f"Missing layer {k} in floor2.bin"
    assert parsed["room_xy"].shape[0] == parsed["room_rgb"].shape[0], "room_xy / room_rgb vertex count mismatch"
    assert len(parsed["room_idx"]) % 3 == 0 and int(parsed["room_idx"].max()) < parsed["room_xy"].shape[0]
    assert len(parsed["wall_idx"]) % 3 == 0 and int(parsed["wall_idx"].max()) < parsed["wall_xy"].shape[0]
    # Verify 0 mixed-color room triangles (required for venue-map.js Canvas 2D fallback!)
    rtris = parsed["room_idx"].reshape(-1, 3)
    rgb0 = parsed["room_rgb"][rtris[:, 0]]
    rgb1 = parsed["room_rgb"][rtris[:, 1]]
    rgb2 = parsed["room_rgb"][rtris[:, 2]]
    mixed = int((~(np.all(rgb0 == rgb1, axis=1) & np.all(rgb0 == rgb2, axis=1))).sum())
    assert mixed == 0, f"Found {mixed} mixed-color triangles in room_rgb!"
    for lk in ("door_xy", "stair_xy", "furn_xy", "roof_xy", "fence_xy", "path_xy", "edit_xy"):
        assert parsed[lk].shape[0] % 2 == 0, f"Odd vertex count in GL_LINES layer {lk}"
        if parsed[lk].size > 0:
            assert np.all(np.isfinite(parsed[lk])), f"Non-finite values in {lk}"

    # 8d. Verify PNG image resolution >= 2400px wide
    from PIL import Image
    with Image.open(OUT_DIR / "biotech-floor2-fused.png") as im:
        assert im.width >= 2400, f"biotech-floor2-fused.png width {im.width} < 2400"
        print(f"      biotech-floor2-fused.png dimensions: {im.width}x{im.height} px")
    with Image.open(OUT_DIR / "biotech-floor2-overlay-qa.png") as im:
        print(f"      biotech-floor2-overlay-qa.png dimensions: {im.width}x{im.height} px")

    # 8e. Strict privacy & sanitization scan across all text/JSON/SVG outputs
    forbidden_patterns = [
        r"\bскуд\b", r"охрана", r"охран[аыеу]", r"\bфсо\b", r"\bкск\b",
        r"электрощитов", r"серверн", r"насосн", r"венткамер",
        r"мусорокамер", r"кладовая", r"моечная", r"кабинет", r"\bофис", r"председател", r"росатом",
        r"карпова", r"петровская", r"сысоева", r"владимировна", r"васильевна", r"горячий цех",
        r"холодный цех", r"мясной цех", r"рыбный цех", r"учебный офис", r"лаборатория «",
        r"\b(2454|2218|2229|2470|2065|1489|1514|1460|2187|2194|2302|2303|2305|2244|2245|2246|2247|2248|2001|2370|2371)\b",
    ]
    for fn in ("meta.json", "places.json", "event-map.json", "biotech-floor2-fused.svg"):
        txt_lower = (OUT_DIR / fn).read_text(encoding="utf-8").lower()
        for pat in forbidden_patterns:
            m_bad = re.search(pat, txt_lower)
            assert m_bad is None, f"PRIVACY VIOLATION: forbidden pattern {pat!r} matched {m_bad.group(0)!r} in {fn}!"

    # 8f. Verify Floor-2-only constraints in meta.json & places.json
    m_chk = json.loads((OUT_DIR / "meta.json").read_text(encoding="utf-8"))
    p_chk = json.loads((OUT_DIR / "places.json").read_text(encoding="utf-8"))
    assert [f["n"] for f in m_chk["floors"]] == [2], "meta.json must contain ONLY Floor 2"
    assert [f["n"] for f in p_chk["floors"]] == [2], "places.json must contain ONLY Floor 2"
    assert all(r["floor"] == 2 for r in p_chk["rooms"]), "places.json rooms must be Floor 2 only"
    assert all(c["floors"] == [2] and list(c["pos"].keys()) == ["2"] for c in p_chk["conn"]), "places.json conn must be Floor 2 only"
    assert m_chk["access"] == [] and m_chk["access_rooms"] == []
    assert p_chk["access"] == [] and p_chk["access_rooms"] == []

    # Verify all 23 exhibitor booth names exist verbatim in event-map.json, places.json, and SVG
    for b in BOOTHS_SPEC:
        for fn in ("event-map.json", "places.json", "biotech-floor2-fused.svg"):
            content = (OUT_DIR / fn).read_text(encoding="utf-8")
            assert b["name"] in content, f"Missing booth {b['num']} ({b['name']}) in {fn}!"

    total_src_rooms = len([r for r in places_src["rooms"] if r["floor"] == 2])
    kept_rooms_count = len(KEPT_ROOMS)
    masked_rooms_count = total_src_rooms - kept_rooms_count
    print("\n=== BUILD COMPLETE & ALL SELF-CHECKS PASSED ===")
    print(f"  Output directory     : {OUT_DIR}")
    print(f"  Kept Floor-2 rooms   : {kept_rooms_count}")
    print(f"  Masked Floor-2 rooms : {masked_rooms_count} (out of {total_src_rooms})")
    print(f"  Total Biotech POIs   : {len(pois)}")
    print(f"  NW doorways carved   : {len(CARVED_DOORWAYS)}")
    print(f"  Doors BEFORE -> AFTER: {door_qa_stats['before_total_segs']} -> {door_qa_stats['after_total_segs']} segs ({door_qa_stats['kept_clusters']} kept / {door_qa_stats['removed_clusters']} removed clusters, {door_qa_stats['wall_gaps_sealed']} wall gaps sealed)")


if __name__ == "__main__":
    main()
