#!/usr/bin/env python3
"""
Sirius.Biotech 2027 — Samsung Galaxy S24 Ultra -> Floor-2 3D Reconstruction Pipeline.

Designed for both:
  1. Server / Google Colab NVIDIA A100 (40/80 GB) full GPU reconstruction:
     - Path 1 (Recommended Mobile-First): Depth-fused TSDF / 2DGS / PGSR / SuGaR textured
       metric mesh extraction + UV atlas baking (JPEG / KTX2 BasisU ETC1S+UASTC) +
       decimation + Meshopt -> `floor2_scanned_3d.glb` (< 15 MB), locked 1:1 to `floor2.bin`.
     - Path 2 (Photoreal 3DGS): Nerfstudio `splatfacto` / `gsplat` v1.x (MCMC + Bilagrid)
       training + opacity/scale pruning + quantization -> compact `floor2_scanned_3d.splat`
       and Niantic `floor2_scanned_3d.spz` (< 20 MB) for flagship mobile / WebGPU.
  2. Local zero-GPU verification (`--synthetic-self-test`):
     - Generates a realistic synthetic S24 Ultra session (RGB frames, 16-bit DEPTH16, 8-bit
       confidence with injected glass/floor specular outliers, drifted/scaled ARCore poses,
       transforms.json, floor2_align.json with AprilTag/CAD GCPs).
     - Runs exact Umeyama Sim(3) alignment (7-DOF & gravity-locked 4-DOF + RANSAC + LOO-CV),
       COLMAP/Nerfstudio round-trip verification, metric TSDF + UV atlas baking + binary glTF
       2.0 `.glb` export & read-back verification, and 3DGS `.splat` + Niantic `.spz` export
       & read-back verification.

Canonical Coordinate Frames (per programmatic_3d_floor2_spec.md & sota_3d_reconstruction_s24.md):
  - Floor2LocalMetric (Right-Handed, Z-Up, 1.0 unit = 1.0 m):
      origin (0, 0, 0) == meta.json["center"] = [200.0, 110.0], elev = 5.25 m
      bbox = [-147.5, -80.3] .. [162.4, 204.4] m
  - glTF 2.0 / Three.js / Filament / ARCore Y-Up:
      gx = lx,  gy = lz,  gz = -ly   (M_{Z->Y}, det = +1, proper rotation, preserves CCW & SH)
      lx = gx,  ly = -gz, lz = gy    (M_{Y->Z} = M_{Z->Y}^T)
  - PlanAbsolute (nav2.u16 / places.json / RadioMap):
      ax = lx + 200.0,  ay = ly + 110.0,  az = lz + 5.25
"""

from __future__ import annotations

import argparse
import dataclasses
import gzip
import hashlib
import io
import json
import math
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
from PIL import Image, ImageDraw

try:
    import cv2  # type: ignore
except Exception:  # pragma: no cover
    cv2 = None

try:
    from scipy import ndimage  # type: ignore
except Exception:  # pragma: no cover
    ndimage = None


# =============================================================================
# 1. Canonical Floor-2 Venue Constants & Exact Coordinate Transforms
# =============================================================================

DEFAULT_META_CENTER: Tuple[float, float] = (200.0, 110.0)
DEFAULT_FLOOR2_ELEV_M: float = 5.25
DEFAULT_FLOOR2_BBOX_LOCAL: Tuple[float, float, float, float] = (-147.5, -80.3, 162.4, 204.4)
DEFAULT_NORTH_HEADING_RAD: float = -1.584349  # -90.78 deg (meta.json geo.plan_to_lonlat)
DEFAULT_NAV_GRID: Dict[str, float] = {
    "x0": -150.0,
    "y1": 480.0,
    "res": 0.30000000000000004,
    "cols": 2334,
    "rows": 2467,
}

# Proper rotation M_{Z->Y}: (lx, ly, lz) -> (lx, lz, -ly), det = +1.0
M_ZUP_TO_GLTF_YUP: np.ndarray = np.array(
    [
        [1.0, 0.0, 0.0, 0.0],
        [0.0, 0.0, 1.0, 0.0],
        [0.0, -1.0, 0.0, 0.0],
        [0.0, 0.0, 0.0, 1.0],
    ],
    dtype=np.float64,
)

# Orthogonal inverse M_{Y->Z}: (gx, gy, gz) -> (gx, -gz, gy), det = +1.0
M_GLTF_YUP_TO_ZUP: np.ndarray = M_ZUP_TO_GLTF_YUP.T.copy()

# Unit quaternion (w, x, y, z) representing R_{Z->Y} (-90 deg about +X)
Q_ZUP_TO_GLTF_YUP_WXYZ: np.ndarray = np.array(
    [math.sqrt(0.5), -math.sqrt(0.5), 0.0, 0.0], dtype=np.float64
)

# Payload & Alignment QA Gates (sota_3d_reconstruction_s24.md & programmatic_3d_floor2_spec.md)
MAX_GLB_BYTES: int = 15 * 1024 * 1024  # < 15 MB mobile-first GLB gate
MAX_SPLAT_BYTES: int = 20 * 1024 * 1024  # < 20 MB compact 3DGS gate
STRICT_GCP_RMSE_M: float = 0.05  # 5 cm SOTA metric alignment gate
PUBLISH_GCP_HORIZ_RMSE_M: float = 0.08  # 8 cm publish gate
PUBLISH_GCP_VERT_RMSE_M: float = 0.03  # 3 cm floor-plane vertical gate


def zup_to_gltf_yup(pts: np.ndarray) -> np.ndarray:
    """Convert (..., 3) points or vectors from Floor2LocalMetric Z-Up to glTF 2.0 Y-Up."""
    arr = np.asarray(pts, dtype=np.float64)
    out = np.empty_like(arr)
    out[..., 0] = arr[..., 0]
    out[..., 1] = arr[..., 2]
    out[..., 2] = -arr[..., 1]
    return out


def gltf_yup_to_zup(pts: np.ndarray) -> np.ndarray:
    """Convert (..., 3) points or vectors from glTF 2.0 Y-Up back to Floor2LocalMetric Z-Up."""
    arr = np.asarray(pts, dtype=np.float64)
    out = np.empty_like(arr)
    out[..., 0] = arr[..., 0]
    out[..., 1] = -arr[..., 2]
    out[..., 2] = arr[..., 1]
    return out


def local_to_plan_abs(
    lx: float, ly: float, lz: float = 0.0, center: Tuple[float, float] = DEFAULT_META_CENTER, elev: float = DEFAULT_FLOOR2_ELEV_M
) -> Tuple[float, float, float]:
    return (lx + center[0], ly + center[1], lz + elev)


def plan_abs_to_local(
    ax: float, ay: float, az: float = DEFAULT_FLOOR2_ELEV_M, center: Tuple[float, float] = DEFAULT_META_CENTER, elev: float = DEFAULT_FLOOR2_ELEV_M
) -> Tuple[float, float, float]:
    return (ax - center[0], ay - center[1], az - elev)


def local_to_nav_grid(
    lx: float,
    ly: float,
    center: Tuple[float, float] = DEFAULT_META_CENTER,
    grid: Dict[str, float] = DEFAULT_NAV_GRID,
) -> Tuple[int, int]:
    """Return (row, col) in nav2.u16 matching Building.kt & programmatic_3d_floor2_spec.md."""
    ax = lx + center[0]
    ay = ly + center[1]
    col = int(math.floor((ax - grid["x0"]) / grid["res"]))
    row = int(math.floor((grid["y1"] - ay) / grid["res"]))
    return row, col


def quat_mul_wxyz(q1: np.ndarray, q2: np.ndarray) -> np.ndarray:
    """Hamilton product for unit quaternions in (w, x, y, z) convention."""
    w1, x1, y1, z1 = q1[..., 0], q1[..., 1], q1[..., 2], q1[..., 3]
    w2, x2, y2, z2 = q2[..., 0], q2[..., 1], q2[..., 2], q2[..., 3]
    return np.stack(
        [
            w1 * w2 - x1 * x2 - y1 * y2 - z1 * z2,
            w1 * x2 + x1 * w2 + y1 * z2 - z1 * y2,
            w1 * y2 - x1 * z2 + y1 * w2 + z1 * x2,
            w1 * z2 + x1 * y2 - y1 * x2 + z1 * w2,
        ],
        axis=-1,
    )


def rotmat_to_quat_wxyz(R: np.ndarray) -> np.ndarray:
    """Numerically stable 3x3 SO(3) rotation matrix -> unit quaternion (w, x, y, z)."""
    R = np.asarray(R, dtype=np.float64)
    tr = R[0, 0] + R[1, 1] + R[2, 2]
    if tr > 0.0:
        s = math.sqrt(tr + 1.0) * 2.0
        w = 0.25 * s
        x = (R[2, 1] - R[1, 2]) / s
        y = (R[0, 2] - R[2, 0]) / s
        z = (R[1, 0] - R[0, 1]) / s
    elif R[0, 0] > R[1, 1] and R[0, 0] > R[2, 2]:
        s = math.sqrt(1.0 + R[0, 0] - R[1, 1] - R[2, 2]) * 2.0
        w = (R[2, 1] - R[1, 2]) / s
        x = 0.25 * s
        y = (R[0, 1] + R[1, 0]) / s
        z = (R[0, 2] + R[2, 0]) / s
    elif R[1, 1] > R[2, 2]:
        s = math.sqrt(1.0 + R[1, 1] - R[0, 0] - R[2, 2]) * 2.0
        w = (R[0, 2] - R[2, 0]) / s
        x = (R[0, 1] + R[1, 0]) / s
        y = 0.25 * s
        z = (R[1, 2] + R[2, 1]) / s
    else:
        s = math.sqrt(1.0 + R[2, 2] - R[0, 0] - R[1, 1]) * 2.0
        w = (R[1, 0] - R[0, 1]) / s
        x = (R[0, 2] + R[2, 0]) / s
        y = (R[1, 2] + R[2, 1]) / s
        z = 0.25 * s
    q = np.array([w, x, y, z], dtype=np.float64)
    norm = float(np.linalg.norm(q))
    if norm > 0.0:
        q /= norm
    if q[0] < 0.0:
        q = -q
    return q


def quat_wxyz_to_rotmat(q: np.ndarray) -> np.ndarray:
    """Unit quaternion (w, x, y, z) -> 3x3 rotation matrix."""
    q = np.asarray(q, dtype=np.float64)
    q = q / max(float(np.linalg.norm(q)), 1e-12)
    w, x, y, z = q
    return np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ],
        dtype=np.float64,
    )


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


# =============================================================================
# 2. Exact Umeyama Sim(3) & Gravity-Locked 4-DOF Registration (+ RANSAC / LOO)
# =============================================================================


@dataclass
class Sim3Transform:
    """Similarity transform: p_dst = scale * (R @ p_src) + t."""

    scale: float
    R: np.ndarray  # (3, 3), det(R) == +1
    t: np.ndarray  # (3,)
    mode: str = "umeyama_7dof"
    rmse_m: float = 0.0
    horiz_rmse_m: float = 0.0
    vert_rmse_m: float = 0.0
    loo_rmse_m: Optional[float] = None
    inlier_count: int = 0
    total_gcps: int = 0
    inlier_mask: List[bool] = field(default_factory=list)
    source_frame: str = "arcore_yup"
    target_frame: str = "Floor2LocalMetric_ZUp"

    @property
    def matrix4x4(self) -> np.ndarray:
        T = np.eye(4, dtype=np.float64)
        T[:3, :3] = self.scale * self.R
        T[:3, 3] = self.t
        return T

    @property
    def rigid_rotation_4x4(self) -> np.ndarray:
        T = np.eye(4, dtype=np.float64)
        T[:3, :3] = self.R
        T[:3, 3] = self.t
        return T

    def transform_points(self, pts: np.ndarray) -> np.ndarray:
        pts_arr = np.asarray(pts, dtype=np.float64)
        return (self.scale * (pts_arr @ self.R.T)) + self.t

    def transform_c2w_pose(self, c2w: np.ndarray) -> np.ndarray:
        """Transform a 4x4 camera-to-world pose while keeping camera rotation strictly SO(3)."""
        c2w = np.asarray(c2w, dtype=np.float64)
        R_new = self.R @ c2w[:3, :3]
        # Polar re-orthogonalization to eliminate floating-point drift
        U, _, Vt = np.linalg.svd(R_new)
        R_ortho = U @ Vt
        if np.linalg.det(R_ortho) < 0:
            U[:, -1] *= -1.0
            R_ortho = U @ Vt
        t_new = self.scale * (self.R @ c2w[:3, 3]) + self.t
        out = np.eye(4, dtype=np.float64)
        out[:3, :3] = R_ortho
        out[:3, 3] = t_new
        return out

    def to_gltf_yup(self) -> "Sim3Transform":
        """Compose M_{Z->Y} on the left so target frame becomes glTF 2.0 Y-Up."""
        R_zy = M_ZUP_TO_GLTF_YUP[:3, :3]
        return Sim3Transform(
            scale=self.scale,
            R=R_zy @ self.R,
            t=R_zy @ self.t,
            mode=self.mode,
            rmse_m=self.rmse_m,
            horiz_rmse_m=self.horiz_rmse_m,
            vert_rmse_m=self.vert_rmse_m,
            loo_rmse_m=self.loo_rmse_m,
            inlier_count=self.inlier_count,
            total_gcps=self.total_gcps,
            inlier_mask=list(self.inlier_mask),
            source_frame=self.source_frame,
            target_frame="glTF_2.0_YUp",
        )

    def to_dict(self) -> Dict[str, Any]:
        q_wxyz = rotmat_to_quat_wxyz(self.R)
        return {
            "mode": self.mode,
            "source_frame": self.source_frame,
            "target_frame": self.target_frame,
            "scale": float(self.scale),
            "det_R": float(np.linalg.det(self.R)),
            "rotation_matrix_3x3": self.R.tolist(),
            "rotation_quat_wxyz": q_wxyz.tolist(),
            "rotation_quat_xyzw": [float(q_wxyz[1]), float(q_wxyz[2]), float(q_wxyz[3]), float(q_wxyz[0])],
            "translation_m": self.t.tolist(),
            "matrix_4x4": self.matrix4x4.tolist(),
            "rmse_m": float(self.rmse_m),
            "horiz_rmse_m": float(self.horiz_rmse_m),
            "vert_rmse_m": float(self.vert_rmse_m),
            "loo_rmse_m": None if self.loo_rmse_m is None else float(self.loo_rmse_m),
            "inlier_count": int(self.inlier_count),
            "total_gcps": int(self.total_gcps),
        }


def umeyama_sim3(
    src_pts: np.ndarray,
    dst_pts: np.ndarray,
    estimate_scale: bool = True,
) -> Tuple[float, np.ndarray, np.ndarray]:
    """
    Closed-form Umeyama (TPAMI 1991) Sim(3) alignment minimizing sum_i || s*R*src_i + t - dst_i ||^2.
    Guarantees det(R) == +1 (proper rotation, no reflection).
    """
    P = np.asarray(src_pts, dtype=np.float64)
    Q = np.asarray(dst_pts, dtype=np.float64)
    if P.shape != Q.shape or P.ndim != 2 or P.shape[1] != 3:
        raise ValueError(f"Expected matching (N, 3) arrays, got {P.shape} vs {Q.shape}")
    n = P.shape[0]
    if n < 3:
        raise ValueError(f"Umeyama Sim(3) requires >= 3 control points, got {n}")

    mu_p = P.mean(axis=0)
    mu_q = Q.mean(axis=0)
    X = P - mu_p
    Y = Q - mu_q

    var_p = float(np.sum(X * X) / n)
    if var_p < 1e-12:
        raise ValueError("Degenerate source control points (zero spatial variance)")

    cov = (Y.T @ X) / n
    U, d, Vt = np.linalg.svd(cov)
    S = np.eye(3, dtype=np.float64)
    if np.linalg.det(U) * np.linalg.det(Vt) < 0.0:
        S[2, 2] = -1.0

    R = U @ S @ Vt
    if estimate_scale:
        scale = float(np.sum(d * np.diag(S)) / var_p)
    else:
        scale = 1.0
    t = mu_q - scale * (R @ mu_p)
    return scale, R, t


def gravity_locked_sim3(
    src_pts: np.ndarray,
    dst_pts: np.ndarray,
    source_is_yup: bool = True,
    estimate_scale: bool = True,
) -> Tuple[float, np.ndarray, np.ndarray]:
    """
    Gravity-locked 4-DOF Sim(3) (yaw + optional uniform scale + 3D translation) for ARCore / IMU
    scans where vertical gravity axis is locked to < 0.15 deg (programmatic_3d_floor2_spec.md §3.2).
    Returns (scale, R_total, t) mapping directly from raw src_pts -> Floor2LocalMetric Z-Up dst_pts.
    """
    P_raw = np.asarray(src_pts, dtype=np.float64)
    Q = np.asarray(dst_pts, dtype=np.float64)
    if P_raw.shape != Q.shape or P_raw.shape[0] < 2:
        raise ValueError(f"Gravity-locked Sim(3) requires >= 2 matching (N, 3) points, got {P_raw.shape}")

    R_pre = M_GLTF_YUP_TO_ZUP[:3, :3] if source_is_yup else np.eye(3, dtype=np.float64)
    P = P_raw @ R_pre.T  # Now Z-Up

    mu_p = P.mean(axis=0)
    mu_q = Q.mean(axis=0)
    X = P - mu_p
    Y = Q - mu_q

    # Exact 2D yaw around +Z
    a = float(np.sum(X[:, 0] * Y[:, 0] + X[:, 1] * Y[:, 1]))
    b = float(np.sum(X[:, 0] * Y[:, 1] - X[:, 1] * Y[:, 0]))
    yaw = math.atan2(b, a)
    c, s_ang = math.cos(yaw), math.sin(yaw)
    Rz = np.array(
        [[c, -s_ang, 0.0], [s_ang, c, 0.0], [0.0, 0.0, 1.0]],
        dtype=np.float64,
    )

    if estimate_scale:
        X_rot = X @ Rz.T
        z_var = float(np.var(X[:, 2]))
        if z_var > 0.04:  # Use full 3D variance when control points span heights
            denom = float(np.sum(X * X))
            numer = float(np.sum(X_rot * Y))
        else:  # Planar floor GCPs: solve scale from horizontal baseline
            denom = float(np.sum(X[:, :2] * X[:, :2]))
            numer = float(np.sum(X_rot[:, :2] * Y[:, :2]))
        if denom < 1e-12:
            raise ValueError("Degenerate horizontal baseline for gravity-locked Sim(3)")
        scale = max(0.1, numer / denom)
    else:
        scale = 1.0

    R_total = Rz @ R_pre
    t = mu_q - scale * (Rz @ mu_p)
    return scale, R_total, t


def solve_robust_floor2_alignment(
    src_pts: np.ndarray,
    dst_pts: np.ndarray,
    source_frame: str = "arcore_yup",
    gravity_locked: bool = False,
    estimate_scale: bool = True,
    ransac_thresh_m: float = 0.25,
) -> Sim3Transform:
    """
    Solve Sim(3) from scan frame -> Floor2LocalMetric Z-Up with RANSAC outlier rejection
    (active when N >= 6) and Leave-One-Out Cross-Validation (LOO-CV) RMSE.
    """
    P = np.asarray(src_pts, dtype=np.float64)
    Q = np.asarray(dst_pts, dtype=np.float64)
    n = P.shape[0]
    sf_norm = source_frame.lower().replace("_", "").replace("-", "").replace(" ", "")
    src_is_yup = ("yup" in sf_norm) or ("arcore" in sf_norm and "zup" not in sf_norm)

    def _fit(p_sub: np.ndarray, q_sub: np.ndarray) -> Tuple[float, np.ndarray, np.ndarray]:
        if gravity_locked:
            return gravity_locked_sim3(p_sub, q_sub, source_is_yup=src_is_yup, estimate_scale=estimate_scale)
        # Check collinearity / coplanarity: if all points lie on z=const, standard 3D Umeyama
        # still works cleanly in 3D when rank >= 2 because S_22 enforces det(R) = +1,
        # UNLESS both src and dst are strictly coplanar with tiny z-noise that can flip Z!
        # Detect near-planar Z-Up target (std(dst_z) < 0.05 m) and disambiguate with gravity_locked
        # if full Umeyama would invert Z.
        s_u, R_u, t_u = umeyama_sim3(p_sub, q_sub, estimate_scale=estimate_scale)
        # Verify up-axis consistency if source_is_yup (source +Y should map roughly to target +Z)
        if src_is_yup:
            up_mapped = R_u @ np.array([0.0, 1.0, 0.0])
            if up_mapped[2] < 0.25 and float(np.std(q_sub[:, 2])) < 0.08:
                return gravity_locked_sim3(p_sub, q_sub, source_is_yup=True, estimate_scale=estimate_scale)
        return s_u, R_u, t_u

    min_sample = 2 if gravity_locked else 3
    if n < min_sample:
        raise ValueError(f"Need at least {min_sample} GCPs, got {n}")

    inlier_mask = np.ones(n, dtype=bool)
    if n >= 6:
        # Exhaustive (small N) or deterministic-seed RANSAC
        rng = np.random.default_rng(2027)
        best_inliers = inlier_mask.copy()
        best_count = 0
        best_err = float("inf")
        n_trials = min(200, max(30, n * (n - 1) * 2))
        for _ in range(n_trials):
            idx = rng.choice(n, size=min_sample, replace=False)
            try:
                s_c, R_c, t_c = _fit(P[idx], Q[idx])
            except ValueError:
                continue
            pred = (s_c * (P @ R_c.T)) + t_c
            errs = np.linalg.norm(pred - Q, axis=1)
            mask = errs <= ransac_thresh_m
            cnt = int(mask.sum())
            mean_e = float(errs[mask].mean()) if cnt > 0 else float("inf")
            if cnt > best_count or (cnt == best_count and mean_e < best_err):
                best_count = cnt
                best_err = mean_e
                best_inliers = mask
        if best_count >= min_sample:
            inlier_mask = best_inliers

    P_in = P[inlier_mask]
    Q_in = Q[inlier_mask]
    scale, R, t = _fit(P_in, Q_in)
    pred_in = (scale * (P_in @ R.T)) + t
    resid = pred_in - Q_in
    rmse_m = float(np.sqrt(np.mean(np.sum(resid * resid, axis=1))))
    horiz_rmse_m = float(np.sqrt(np.mean(np.sum(resid[:, :2] * resid[:, :2], axis=1))))
    vert_rmse_m = float(np.sqrt(np.mean(resid[:, 2] ** 2)))

    # Leave-One-Out CV RMSE over inliers
    loo_rmse_m: Optional[float] = None
    m_in = P_in.shape[0]
    if m_in >= min_sample + 1:
        loo_sq: List[float] = []
        for i in range(m_in):
            keep = np.arange(m_in) != i
            try:
                s_l, R_l, t_l = _fit(P_in[keep], Q_in[keep])
                e_l = float(np.linalg.norm((s_l * (R_l @ P_in[i]) + t_l) - Q_in[i]))
                loo_sq.append(e_l * e_l)
            except ValueError:
                continue
        if loo_sq:
            loo_rmse_m = float(math.sqrt(sum(loo_sq) / len(loo_sq)))

    return Sim3Transform(
        scale=scale,
        R=R,
        t=t,
        mode="gravity_locked_4dof" if gravity_locked else "umeyama_7dof",
        rmse_m=rmse_m,
        horiz_rmse_m=horiz_rmse_m,
        vert_rmse_m=vert_rmse_m,
        loo_rmse_m=loo_rmse_m,
        inlier_count=int(inlier_mask.sum()),
        total_gcps=n,
        inlier_mask=[bool(x) for x in inlier_mask],
        source_frame=source_frame,
        target_frame="Floor2LocalMetric_ZUp",
    )


# =============================================================================
# 3. Parsers: meta.json, floor2.bin, floor2_align.json, transforms.json, COLMAP
# =============================================================================


@dataclass
class Floor2VenueMeta:
    center: Tuple[float, float] = DEFAULT_META_CENTER
    elev_m: float = DEFAULT_FLOOR2_ELEV_M
    bbox_local: Tuple[float, float, float, float] = DEFAULT_FLOOR2_BBOX_LOCAL
    north_heading_rad: float = DEFAULT_NORTH_HEADING_RAD
    grid: Dict[str, float] = field(default_factory=lambda: dict(DEFAULT_NAV_GRID))


def load_meta_json(meta_path: Optional[Path]) -> Floor2VenueMeta:
    if meta_path is None or not meta_path.is_file():
        return Floor2VenueMeta()
    data = json.loads(meta_path.read_text(encoding="utf-8"))
    center = tuple(float(v) for v in data.get("center", DEFAULT_META_CENTER)[:2])
    floors = data.get("floors", [])
    elev = DEFAULT_FLOOR2_ELEV_M
    bbox = DEFAULT_FLOOR2_BBOX_LOCAL
    for fl in floors:
        if int(fl.get("n", 2)) == 2:
            elev = float(fl.get("elev", DEFAULT_FLOOR2_ELEV_M))
            bb = fl.get("bbox", DEFAULT_FLOOR2_BBOX_LOCAL)
            if len(bb) == 4:
                bbox = (float(bb[0]), float(bb[1]), float(bb[2]), float(bb[3]))
            break
    grid = dict(DEFAULT_NAV_GRID)
    if isinstance(data.get("grid"), dict):
        for k in ("x0", "y1", "res", "cols", "rows"):
            if k in data["grid"]:
                grid[k] = float(data["grid"][k])
    return Floor2VenueMeta(center=(center[0], center[1]), elev_m=elev, bbox_local=bbox, grid=grid)


def load_floor2_bin(floor2_bin_path: Optional[Path]) -> Optional[Dict[str, np.ndarray]]:
    """Parse Sirius.Biotech `floor2.bin` binary tensor bundle (exact 447,508 B layout)."""
    if floor2_bin_path is None or not floor2_bin_path.is_file():
        return None
    raw = floor2_bin_path.read_bytes()
    if len(raw) < 8:
        return None
    hlen = struct.unpack_from("<I", raw, 0)[0]
    header = json.loads(raw[4 : 4 + hlen].decode("utf-8"))
    data_base = (4 + hlen + 3) & ~3
    dtype_map = {
        "float32": np.float32,
        "uint32": np.uint32,
        "uint16": np.uint16,
        "uint8": np.uint8,
        "int32": np.int32,
    }
    tensors: Dict[str, np.ndarray] = {}
    for desc in header:
        key = desc["k"]
        dt = dtype_map[desc["dtype"]]
        off = data_base + int(desc["off"])
        length = int(desc["len"])
        shape = tuple(int(s) for s in desc["shape"])
        if length == 0:
            tensors[key] = np.zeros(shape, dtype=dt)
        else:
            arr = np.frombuffer(raw, dtype=dt, count=length // np.dtype(dt).itemsize, offset=off)
            tensors[key] = arr.reshape(shape).copy()
    return tensors


@dataclass
class CameraIntrinsics:
    w: int
    h: int
    fl_x: float
    fl_y: float
    cx: float
    cy: float
    k1: float = 0.0
    k2: float = 0.0
    p1: float = 0.0
    p2: float = 0.0
    camera_model: str = "PINHOLE"


@dataclass
class FrameRecord:
    frame_id: int
    file_path: str
    c2w: np.ndarray  # (4, 4) float64 OpenGL camera-to-world
    intrinsics: CameraIntrinsics
    depth_file_path: Optional[str] = None
    conf_file_path: Optional[str] = None
    timestamp_ns: Optional[int] = None
    gyro_rad_s: Optional[float] = None
    sharpness: Optional[float] = None
    lens: str = "wide_23mm"


def _extract_point3(obj: Any, keys_candidates: Sequence[Sequence[str]], default_z: float = 0.0) -> Optional[np.ndarray]:
    if isinstance(obj, (list, tuple)) and len(obj) >= 2:
        z = float(obj[2]) if len(obj) >= 3 else default_z
        return np.array([float(obj[0]), float(obj[1]), z], dtype=np.float64)
    if isinstance(obj, dict):
        for ks in keys_candidates:
            if ks[0] in obj and ks[1] in obj:
                z = float(obj[ks[2]]) if len(ks) >= 3 and ks[2] in obj else default_z
                return np.array([float(obj[ks[0]]), float(obj[ks[1]]), z], dtype=np.float64)
    return None


def parse_floor2_align(
    align_path: Path,
    meta: Floor2VenueMeta,
    gravity_locked: bool = False,
) -> Tuple[Sim3Transform, Dict[str, Any]]:
    """
    Parse `floor2_align.json` exported by `s24-scanner-app` (schema-tolerant).
    Supports:
      - `gcps` / `anchors` / `control_points` / `correspondences` with ARCore/scan 3D points
        paired to Floor-2 local `(lx, ly, lz)` OR plan absolute `(ax, ay)` coordinates.
      - Pre-solved `sim3` / `arcore_to_floor2_4x4` matrix fallback when < 3 GCPs exist.
    """
    data = json.loads(align_path.read_text(encoding="utf-8"))
    source_frame = str(
        data.get("source_frame", data.get("scan_coord_frame", data.get("arcore_frame", "arcore_yup")))
    )
    meta_origin = (
        data.get("meta_origin")
        or data.get("origin_plan_abs")
        or data.get("floor2_center_plan_m")
        or data.get("center")
    )
    if isinstance(meta_origin, (list, tuple)) and len(meta_origin) >= 2:
        center = (float(meta_origin[0]), float(meta_origin[1]))
    else:
        center = meta.center

    gcp_list = (
        data.get("gcps")
        or data.get("anchors")
        or data.get("control_points")
        or data.get("correspondences")
        or []
    )
    src_pts: List[np.ndarray] = []
    dst_pts: List[np.ndarray] = []

    for item in gcp_list:
        if not isinstance(item, dict):
            continue
        # Source point in ARCore / scanner frame
        p_src = None
        for k in ("arcore_xyz", "arcore", "scan_xyz", "scan", "src_xyz", "vio_xyz", "camera_world_xyz"):
            if k in item:
                p_src = _extract_point3(item[k], [("x", "y", "z"), ("ax", "ay", "az")])
                if p_src is not None:
                    break
        if p_src is None:
            p_src = _extract_point3(item, [("arcore_x", "arcore_y", "arcore_z"), ("scan_x", "scan_y", "scan_z")])

        # Target point in Floor2LocalMetric Z-Up (lx, ly, lz)
        p_dst = None
        for k in ("floor2_local_xyz", "floor2_xyz", "floor2_local", "local_xyz", "dst_xyz", "map_local"):
            if k in item:
                p_dst = _extract_point3(item[k], [("lx", "ly", "lz"), ("x", "y", "z")], default_z=0.0)
                if p_dst is not None:
                    break
        if p_dst is None:
            p_dst = _extract_point3(
                item,
                [("lx", "ly", "lz"), ("floor2_lx", "floor2_ly", "floor2_lz"), ("map_lx", "map_ly", "map_lz")],
                default_z=0.0,
            )
        if p_dst is None:
            # Check plan absolute (ax, ay) and convert to Floor2LocalMetric
            p_abs = None
            for k in ("plan_abs_xy", "plan_abs_xyz", "floor2_plan_xy", "floor2_abs"):
                if k in item:
                    p_abs = _extract_point3(item[k], [("x", "y", "z"), ("ax", "ay", "az")], default_z=0.0)
                    if p_abs is not None:
                        break
            if p_abs is None:
                p_abs = _extract_point3(item, [("x_abs", "y_abs", "z_local"), ("ax", "ay", "az")], default_z=0.0)
            if p_abs is not None:
                p_dst = np.array([p_abs[0] - center[0], p_abs[1] - center[1], p_abs[2]], dtype=np.float64)

        # Match Floor2Aligner.kt: anchor tap records floor point `lz` + handheld `camera_height_m`
        if p_dst is not None and "camera_height_m" in item and item["camera_height_m"] is not None:
            p_dst = p_dst.copy()
            p_dst[2] += float(item["camera_height_m"])

        if p_src is not None and p_dst is not None:
            src_pts.append(p_src)
            dst_pts.append(p_dst)

    # Honor Floor2Aligner.kt mode hint if caller didn't override gravity_locked and N == 2
    align_mode_str = str(data.get("mode", "")).upper()
    use_gravity_locked = gravity_locked or (len(src_pts) == 2 and align_mode_str in ("SE2_RIGID", "SIM3_SCALE"))
    est_scale = bool(data.get("estimate_scale", align_mode_str != "SE2_RIGID"))
    min_req = 2 if use_gravity_locked else 3
    if len(src_pts) >= min_req:
        sim3 = solve_robust_floor2_alignment(
            np.vstack(src_pts),
            np.vstack(dst_pts),
            source_frame=source_frame,
            gravity_locked=use_gravity_locked,
            estimate_scale=est_scale,
        )
        return sim3, data

    # Fallback: explicit pre-solved matrix in floor2_align.json (incl. Floor2Aligner.kt `matrix_4x4_row_major`)
    mat_raw = (
        data.get("matrix_4x4_row_major")
        or data.get("arcore_to_floor2_4x4")
        or data.get("sim3_matrix_4x4")
        or (data.get("sim3") or {}).get("matrix_4x4")
    )
    if mat_raw is not None:
        T = np.asarray(mat_raw, dtype=np.float64).reshape(4, 4)
        A = T[:3, :3]
        scale = float(np.cbrt(max(abs(np.linalg.det(A)), 1e-12)))
        R = A / scale
        U, _, Vt = np.linalg.svd(R)
        R = U @ Vt
        if np.linalg.det(R) < 0:
            U[:, -1] *= -1.0
            R = U @ Vt
        sim3 = Sim3Transform(
            scale=scale,
            R=R,
            t=T[:3, 3].copy(),
            mode="precomputed_matrix",
            source_frame=source_frame,
        )
        return sim3, data

    raise ValueError(
        f"floor2_align.json ({align_path}) has only {len(src_pts)} valid GCPs (need >= {min_req}) "
        "and no pre-solved 4x4 alignment matrix."
    )


def parse_transforms_json(transforms_path: Path) -> Tuple[List[FrameRecord], Dict[str, Any]]:
    """Parse Nerfstudio / Instant-NGP / S24 Ultra `transforms.json`."""
    raw = json.loads(transforms_path.read_text(encoding="utf-8"))
    global_w = int(raw.get("w", 1920))
    global_h = int(raw.get("h", 1080))
    global_fl_x = float(raw.get("fl_x", raw.get("focal_x", global_w * 0.75)))
    global_fl_y = float(raw.get("fl_y", raw.get("focal_y", global_fl_x)))
    global_cx = float(raw.get("cx", global_w * 0.5))
    global_cy = float(raw.get("cy", global_h * 0.5))
    global_k1 = float(raw.get("k1", 0.0))
    global_k2 = float(raw.get("k2", 0.0))
    global_p1 = float(raw.get("p1", 0.0))
    global_p2 = float(raw.get("p2", 0.0))
    global_model = str(raw.get("camera_model", "OPENCV"))

    already_aligned = bool(raw.get("aligned_to_floor2", False)) or (
        str(raw.get("coordinate_frame", raw.get("coord_frame", ""))).lower().startswith("floor2")
    )
    frames: List[FrameRecord] = []
    for idx, fr in enumerate(raw.get("frames", [])):
        # If ColmapSessionExporter.kt already pre-aligned transform_matrix into Floor-2 Z-Up,
        # prefer raw `arcore_pose` [tx, ty, tz, qx, qy, qz, qw] when present so offline Umeyama Sim(3)
        # runs cleanly from raw ARCore coordinates without double-transforming!
        if already_aligned and isinstance(fr.get("arcore_pose"), (list, tuple)) and len(fr["arcore_pose"]) >= 7:
            tx, ty, tz, qx, qy, qz, qw = [float(v) for v in fr["arcore_pose"][:7]]
            mat = np.eye(4, dtype=np.float64)
            mat[:3, :3] = quat_wxyz_to_rotmat(np.array([qw, qx, qy, qz], dtype=np.float64))
            mat[:3, 3] = np.array([tx, ty, tz], dtype=np.float64)
            raw["_recovered_raw_arcore_poses"] = True
        else:
            mat = np.asarray(fr["transform_matrix"], dtype=np.float64).reshape(4, 4)
        intr = CameraIntrinsics(
            w=int(fr.get("w", global_w)),
            h=int(fr.get("h", global_h)),
            fl_x=float(fr.get("fl_x", global_fl_x)),
            fl_y=float(fr.get("fl_y", global_fl_y)),
            cx=float(fr.get("cx", global_cx)),
            cy=float(fr.get("cy", global_cy)),
            k1=float(fr.get("k1", global_k1)),
            k2=float(fr.get("k2", global_k2)),
            p1=float(fr.get("p1", global_p1)),
            p2=float(fr.get("p2", global_p2)),
            camera_model=str(fr.get("camera_model", global_model)),
        )
        t_ns = fr.get("timestamp_ns", fr.get("t_ns"))
        gyro_val = fr.get("gyro_rad_s", fr.get("gyro_norm_rad_s"))
        frames.append(
            FrameRecord(
                frame_id=int(fr.get("frame_id", idx)),
                file_path=str(fr["file_path"]),
                c2w=mat,
                intrinsics=intr,
                depth_file_path=fr.get("depth_file_path"),
                conf_file_path=fr.get("conf_file_path", fr.get("confidence_file_path")),
                timestamp_ns=int(t_ns) if t_ns is not None else None,
                gyro_rad_s=float(gyro_val) if gyro_val is not None else None,
                sharpness=float(fr["sharpness"]) if "sharpness" in fr and fr["sharpness"] is not None else None,
                lens=str(fr.get("lens", "wide_23mm")),
            )
        )
    return frames, raw


def write_nerfstudio_transforms(
    out_path: Path,
    frames: Sequence[FrameRecord],
    sim3_target: Sim3Transform,
    extra_meta: Optional[Dict[str, Any]] = None,
) -> Path:
    """Write aligned Nerfstudio `transforms.json` with exact camera intrinsics & Floor-2 metadata."""
    if not frames:
        raise ValueError("Cannot write transforms.json with 0 frames")
    ref = frames[0].intrinsics
    payload: Dict[str, Any] = {
        "camera_model": ref.camera_model,
        "w": ref.w,
        "h": ref.h,
        "fl_x": ref.fl_x,
        "fl_y": ref.fl_y,
        "cx": ref.cx,
        "cy": ref.cy,
        "k1": ref.k1,
        "k2": ref.k2,
        "p1": ref.p1,
        "p2": ref.p2,
        "applied_transform": sim3_target.matrix4x4[:3, :].tolist(),
        "applied_scale": float(sim3_target.scale),
        "coord_frame": sim3_target.target_frame,
        "frames": [],
    }
    if extra_meta:
        payload["floor2_meta"] = extra_meta

    for fr in frames:
        c2w_aligned = sim3_target.transform_c2w_pose(fr.c2w)
        item: Dict[str, Any] = {
            "frame_id": fr.frame_id,
            "file_path": fr.file_path,
            "transform_matrix": c2w_aligned.tolist(),
            "lens": fr.lens,
        }
        if fr.depth_file_path:
            item["depth_file_path"] = fr.depth_file_path
        if fr.conf_file_path:
            item["conf_file_path"] = fr.conf_file_path
        if fr.timestamp_ns is not None:
            item["timestamp_ns"] = fr.timestamp_ns
        if fr.intrinsics != ref:
            item.update(
                {
                    "w": fr.intrinsics.w,
                    "h": fr.intrinsics.h,
                    "fl_x": fr.intrinsics.fl_x,
                    "fl_y": fr.intrinsics.fl_y,
                    "cx": fr.intrinsics.cx,
                    "cy": fr.intrinsics.cy,
                }
            )
        payload["frames"].append(item)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    return out_path


def write_colmap_text_model(
    colmap_dir: Path,
    frames: Sequence[FrameRecord],
    sim3_zup: Sim3Transform,
    sparse_pts_zup: Optional[np.ndarray] = None,
    sparse_rgb: Optional[np.ndarray] = None,
) -> Path:
    """
    Export aligned poses as a standard COLMAP text model (`cameras.txt`, `images.txt`, `points3D.txt`)
    in OpenCV world-to-camera convention so `gsplat` / `2DGS` / `PGSR` / `COLMAP` consume it directly.
    """
    colmap_dir.mkdir(parents=True, exist_ok=True)
    # OpenGL c2w -> OpenCV c2w flips local Y and Z axes
    gl_to_cv = np.diag([1.0, -1.0, -1.0])

    # Deduplicate camera intrinsics
    cam_keys: Dict[Tuple[Any, ...], int] = {}
    cam_lines = ["# Camera list with one line of data per camera:", "#   CAMERA_ID, MODEL, WIDTH, HEIGHT, PARAMS[]"]
    img_lines = [
        "# Image list with two lines of data per image:",
        "#   IMAGE_ID, QW, QX, QY, QZ, TX, TY, TZ, CAMERA_ID, NAME",
        "#   POINTS2D[] as (X, Y, POINT3D_ID)",
    ]

    for i, fr in enumerate(frames, start=1):
        intr = fr.intrinsics
        ck = (intr.camera_model, intr.w, intr.h, round(intr.fl_x, 4), round(intr.fl_y, 4), round(intr.cx, 4), round(intr.cy, 4), round(intr.k1, 6), round(intr.k2, 6), round(intr.p1, 6), round(intr.p2, 6))
        if ck not in cam_keys:
            cid = len(cam_keys) + 1
            cam_keys[ck] = cid
            if intr.camera_model.upper() == "OPENCV":
                cam_lines.append(
                    f"{cid} OPENCV {intr.w} {intr.h} {intr.fl_x:.6f} {intr.fl_y:.6f} {intr.cx:.6f} {intr.cy:.6f} "
                    f"{intr.k1:.8f} {intr.k2:.8f} {intr.p1:.8f} {intr.p2:.8f}"
                )
            else:
                cam_lines.append(
                    f"{cid} PINHOLE {intr.w} {intr.h} {intr.fl_x:.6f} {intr.fl_y:.6f} {intr.cx:.6f} {intr.cy:.6f}"
                )
        cid = cam_keys[ck]
        c2w_gl = sim3_zup.transform_c2w_pose(fr.c2w)
        R_c2w_cv = c2w_gl[:3, :3] @ gl_to_cv
        t_c2w = c2w_gl[:3, 3]
        R_w2c = R_c2w_cv.T
        t_w2c = -R_w2c @ t_c2w
        q = rotmat_to_quat_wxyz(R_w2c)
        # COLMAP / gsplat resolve image names relative to `<data_dir>/images/`.
        # Strip leading `frames/` or `images/` prefix so `aligned_session/images/<name>` resolves
        # cleanly through `aligned_session/images -> frames`.
        colmap_img_name = fr.file_path
        if colmap_img_name.startswith("frames/"):
            colmap_img_name = colmap_img_name[len("frames/"):]
        elif colmap_img_name.startswith("images/"):
            colmap_img_name = colmap_img_name[len("images/"):]
        img_lines.append(
            f"{i} {q[0]:.9f} {q[1]:.9f} {q[2]:.9f} {q[3]:.9f} {t_w2c[0]:.9f} {t_w2c[1]:.9f} {t_w2c[2]:.9f} {cid} {colmap_img_name}"
        )
        img_lines.append("")

    pts_lines = ["# 3D point list with one line of data per point:", "#   POINT3D_ID, X, Y, Z, R, G, B, ERROR, TRACK[]"]
    if sparse_pts_zup is not None and len(sparse_pts_zup) > 0:
        rgbs = sparse_rgb if sparse_rgb is not None else np.full((len(sparse_pts_zup), 3), 180, dtype=np.uint8)
        for pid, (p, c) in enumerate(zip(sparse_pts_zup, rgbs), start=1):
            pts_lines.append(f"{pid} {p[0]:.6f} {p[1]:.6f} {p[2]:.6f} {int(c[0])} {int(c[1])} {int(c[2])} 0.01")

    (colmap_dir / "cameras.txt").write_text("\n".join(cam_lines) + "\n", encoding="utf-8")
    (colmap_dir / "images.txt").write_text("\n".join(img_lines) + "\n", encoding="utf-8")
    (colmap_dir / "points3D.txt").write_text("\n".join(pts_lines) + "\n", encoding="utf-8")
    return colmap_dir


def parse_colmap_text_model(colmap_dir: Path) -> Tuple[Dict[int, CameraIntrinsics], List[Tuple[int, np.ndarray, int, str]]]:
    """Parse COLMAP `cameras.txt` and `images.txt` back to OpenGL c2w poses for verification & ingestion."""
    cameras: Dict[int, CameraIntrinsics] = {}
    for line in (colmap_dir / "cameras.txt").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        cid = int(parts[0])
        model = parts[1].upper()
        w, h = int(parts[2]), int(parts[3])
        params = [float(x) for x in parts[4:]]
        if model == "OPENCV" and len(params) >= 8:
            cameras[cid] = CameraIntrinsics(w, h, params[0], params[1], params[2], params[3], params[4], params[5], params[6], params[7], "OPENCV")
        elif model == "PINHOLE" and len(params) >= 4:
            cameras[cid] = CameraIntrinsics(w, h, params[0], params[1], params[2], params[3], camera_model="PINHOLE")
        else:
            fx = params[0]
            cx = params[1] if len(params) > 1 else w * 0.5
            cy = params[2] if len(params) > 2 else h * 0.5
            cameras[cid] = CameraIntrinsics(w, h, fx, fx, cx, cy, camera_model=model)

    cv_to_gl = np.diag([1.0, -1.0, -1.0])
    images: List[Tuple[int, np.ndarray, int, str]] = []
    lines = [ln.strip() for ln in (colmap_dir / "images.txt").read_text(encoding="utf-8").splitlines() if not ln.strip().startswith("#")]
    i = 0
    while i < len(lines):
        if not lines[i]:
            i += 1
            continue
        parts = lines[i].split()
        if len(parts) >= 10:
            iid = int(parts[0])
            q = np.array([float(parts[1]), float(parts[2]), float(parts[3]), float(parts[4])], dtype=np.float64)
            t_w2c = np.array([float(parts[5]), float(parts[6]), float(parts[7])], dtype=np.float64)
            cid = int(parts[8])
            name = " ".join(parts[9:])
            R_w2c = quat_wxyz_to_rotmat(q)
            R_c2w_cv = R_w2c.T
            t_c2w = -R_c2w_cv @ t_w2c
            c2w_gl = np.eye(4, dtype=np.float64)
            c2w_gl[:3, :3] = R_c2w_cv @ cv_to_gl
            c2w_gl[:3, 3] = t_c2w
            images.append((iid, c2w_gl, cid, name))
            i += 2  # Skip POINTS2D line
        else:
            i += 1
    return cameras, images


# =============================================================================
# 4. Depth Loading, Confidence Gating & Frame Quality Control (S24 Ultra Rules)
# =============================================================================


def load_depth_and_confidence(
    session_dir: Path,
    frame: FrameRecord,
    depth_scale_sim3: float = 1.0,
    min_conf: int = 160,
    min_depth_m: float = 0.5,
    max_depth_m: float = 5.0,
) -> Tuple[Optional[np.ndarray], Optional[np.ndarray], Optional[np.ndarray]]:
    """
    Load RGB (uint8 HxWx3), gated metric depth_m (float32 HxW, 0=invalid), and confidence (uint8 HxW).
    Enforces S24 Ultra ARCore Raw Depth gating (sota_3d_reconstruction_s24.md §3.5):
      - reject pixels with confidence < 160/255 (reflective floors, glass balustrades, textureless drift)
      - reject pixels outside [0.5 m, 5.0 m] (ARCore DfM quadratic error beyond 5 m)
      - scale raw mm depth by Sim(3) scale factor so depth matches aligned Floor-2 metric frame.
    """
    rgb_path = session_dir / frame.file_path
    rgb: Optional[np.ndarray] = None
    if rgb_path.is_file():
        rgb = np.asarray(Image.open(rgb_path).convert("RGB"), dtype=np.uint8)

    if not frame.depth_file_path:
        return rgb, None, None
    depth_path = session_dir / frame.depth_file_path
    if not depth_path.is_file():
        return rgb, None, None

    depth_raw = np.asarray(Image.open(depth_path))
    if depth_raw.dtype == np.uint16 or depth_raw.max() > 255:
        depth_m = depth_raw.astype(np.float32) * (0.001 * float(depth_scale_sim3))
    else:
        depth_m = depth_raw.astype(np.float32) * float(depth_scale_sim3)

    conf: Optional[np.ndarray] = None
    if frame.conf_file_path:
        conf_path = session_dir / frame.conf_file_path
        if conf_path.is_file():
            conf = np.asarray(Image.open(conf_path).convert("L"), dtype=np.uint8)
            if conf.shape != depth_m.shape:
                conf = np.asarray(
                    Image.fromarray(conf).resize((depth_m.shape[1], depth_m.shape[0]), Image.NEAREST),
                    dtype=np.uint8,
                )

    valid = (depth_m >= min_depth_m) & (depth_m <= max_depth_m)
    if conf is not None:
        valid &= conf >= min_conf
    depth_gated = np.where(valid, depth_m, 0.0).astype(np.float32)
    return rgb, depth_gated, conf


def filter_frames_qc(
    frames: Sequence[FrameRecord],
    max_gyro_rad_s: float = 0.35,
) -> List[FrameRecord]:
    """Filter motion-blurred frames using S24 Ultra gyro rolling-shutter gate (<= 0.35 rad/s)."""
    kept = [fr for fr in frames if fr.gyro_rad_s is None or abs(fr.gyro_rad_s) <= max_gyro_rad_s]
    return kept if kept else list(frames)


# =============================================================================
# 5. Path 1 (Mobile-First): Depth-Fused TSDF / 2DGS / SuGaR -> Textured GLB (<15 MB)
# =============================================================================


@dataclass
class MeshData:
    vertices_zup: np.ndarray  # (V, 3) float32 in Floor2LocalMetric Z-Up
    normals_zup: np.ndarray  # (V, 3) float32
    uvs: np.ndarray  # (V, 2) float32
    colors_rgb: np.ndarray  # (V, 3) uint8
    indices: np.ndarray  # (T, 3) uint32 CCW in Z-Up
    atlas_image: Optional[Image.Image] = None


def _compute_vertex_normals(vertices: np.ndarray, indices: np.ndarray) -> np.ndarray:
    v0 = vertices[indices[:, 0]]
    v1 = vertices[indices[:, 1]]
    v2 = vertices[indices[:, 2]]
    fn = np.cross(v1 - v0, v2 - v0)
    vn = np.zeros_like(vertices, dtype=np.float64)
    np.add.at(vn, indices[:, 0], fn)
    np.add.at(vn, indices[:, 1], fn)
    np.add.at(vn, indices[:, 2], fn)
    lens = np.linalg.norm(vn, axis=1, keepdims=True)
    vn = np.where(lens > 1e-12, vn / np.maximum(lens, 1e-12), np.array([0.0, 0.0, 1.0]))
    return vn.astype(np.float32)


def backproject_depth_to_zup(
    rgb: Optional[np.ndarray],
    depth_m: np.ndarray,
    intr: CameraIntrinsics,
    c2w_zup: np.ndarray,
    stride: int = 1,
) -> Tuple[np.ndarray, np.ndarray]:
    """Back-project gated metric depth pixels into Floor2LocalMetric Z-Up point cloud + RGB."""
    dh, dw = depth_m.shape
    sx = dw / float(intr.w)
    sy = dh / float(intr.h)
    fx = intr.fl_x * sx
    fy = intr.fl_y * sy
    cx = intr.cx * sx
    cy = intr.cy * sy

    ys, xs = np.mgrid[0:dh:stride, 0:dw:stride]
    d = depth_m[0:dh:stride, 0:dw:stride]
    mask = d > 0.0
    if not np.any(mask):
        return np.zeros((0, 3), dtype=np.float32), np.zeros((0, 3), dtype=np.uint8)

    u = xs[mask].astype(np.float64) + 0.5
    v = ys[mask].astype(np.float64) + 0.5
    z_cv = d[mask].astype(np.float64)
    x_cv = (u - cx) * z_cv / fx
    y_cv = (v - cy) * z_cv / fy

    # OpenCV -> OpenGL camera coords: (x, -y, -z)
    pts_cam = np.stack([x_cv, -y_cv, -z_cv], axis=-1)
    pts_world = (pts_cam @ c2w_zup[:3, :3].T) + c2w_zup[:3, 3]

    if rgb is not None:
        rh, rw = rgb.shape[:2]
        ru = np.clip((u * (rw / float(dw))).astype(np.int32), 0, rw - 1)
        rv = np.clip((v * (rh / float(dh))).astype(np.int32), 0, rh - 1)
        cols = rgb[rv, ru].astype(np.uint8)
    else:
        cols = np.full((len(pts_world), 3), 185, dtype=np.uint8)

    return pts_world.astype(np.float32), cols


def fuse_depth_tsdf_numpy(
    session_dir: Path,
    frames: Sequence[FrameRecord],
    sim3_zup: Sim3Transform,
    voxel_size_m: float = 0.12,
    trunc_margin_m: Optional[float] = None,
    min_conf: int = 160,
    min_depth_m: float = 0.5,
    max_depth_m: float = 5.0,
    clamp_floor_z: bool = True,
    max_voxels: int = 2_500_000,
) -> Tuple[MeshData, np.ndarray, np.ndarray]:
    """
    Pure-NumPy Depth-Fused Metric TSDF + Naive Surface Nets mesh extractor.
    Works locally on CPU without Open3D/GPU and automatically backs off voxel size if scene is huge.
    Returns (MeshData in Floor2LocalMetric Z-Up, dense_pts_zup, dense_rgb).
    """
    if trunc_margin_m is None:
        trunc_margin_m = 3.0 * voxel_size_m

    # Pass 1: collect back-projected points to determine tight metric bounding box
    all_pts: List[np.ndarray] = []
    all_cols: List[np.ndarray] = []
    loaded_frames: List[Tuple[FrameRecord, np.ndarray, Optional[np.ndarray], np.ndarray, Optional[np.ndarray]]] = []

    for fr in frames:
        rgb, depth_m, conf = load_depth_and_confidence(
            session_dir, fr, depth_scale_sim3=sim3_zup.scale, min_conf=min_conf, min_depth_m=min_depth_m, max_depth_m=max_depth_m
        )
        if depth_m is None or not np.any(depth_m > 0):
            continue
        c2w_zup = sim3_zup.transform_c2w_pose(fr.c2w)
        pts, cols = backproject_depth_to_zup(rgb, depth_m, fr.intrinsics, c2w_zup, stride=2)
        if len(pts) > 0:
            all_pts.append(pts)
            all_cols.append(cols)
            loaded_frames.append((fr, c2w_zup, rgb, depth_m, conf))

    if not all_pts:
        raise RuntimeError("No valid gated depth pixels found across session frames.")

    cloud_pts = np.concatenate(all_pts, axis=0)
    cloud_rgb = np.concatenate(all_cols, axis=0)

    p_min = np.percentile(cloud_pts, 0.5, axis=0) - 2.0 * voxel_size_m
    p_max = np.percentile(cloud_pts, 99.5, axis=0) + 2.0 * voxel_size_m
    p_min[2] = min(p_min[2], -0.25)

    extents = np.maximum(p_max - p_min, voxel_size_m * 4.0)
    dims = np.ceil(extents / voxel_size_m).astype(np.int64) + 1
    while int(dims[0] * dims[1] * dims[2]) > max_voxels:
        voxel_size_m *= 1.25
        trunc_margin_m = 3.0 * voxel_size_m
        dims = np.ceil(extents / voxel_size_m).astype(np.int64) + 1

    nx, ny, nz = int(dims[0]), int(dims[1]), int(dims[2])
    tsdf = np.ones((nx, ny, nz), dtype=np.float32)
    weight = np.zeros((nx, ny, nz), dtype=np.float32)
    color_acc = np.zeros((nx, ny, nz, 3), dtype=np.float32)

    # Precompute voxel center coordinates (nx*ny*nz, 3)
    gx = p_min[0] + np.arange(nx, dtype=np.float32) * voxel_size_m
    gy = p_min[1] + np.arange(ny, dtype=np.float32) * voxel_size_m
    gz = p_min[2] + np.arange(nz, dtype=np.float32) * voxel_size_m
    XX, YY, ZZ = np.meshgrid(gx, gy, gz, indexing="ij")
    vox_flat = np.stack([XX.ravel(), YY.ravel(), ZZ.ravel()], axis=-1)

    tsdf_f = tsdf.ravel()
    weight_f = weight.ravel()
    color_f = color_acc.reshape(-1, 3)

    # Pass 2: volumetric TSDF integration
    for fr, c2w_zup, rgb, depth_m, conf in loaded_frames:
        dh, dw = depth_m.shape
        sx = dw / float(fr.intrinsics.w)
        sy = dh / float(fr.intrinsics.h)
        fx = fr.intrinsics.fl_x * sx
        fy = fr.intrinsics.fl_y * sy
        cx = fr.intrinsics.cx * sx
        cy = fr.intrinsics.cy * sy

        R_w2c = c2w_zup[:3, :3].T.astype(np.float32)
        t_c2w = c2w_zup[:3, 3].astype(np.float32)

        # Transform voxels into OpenGL camera frame -> OpenCV (x, -y, -z)
        rel = vox_flat - t_c2w
        cam_gl = rel @ R_w2c.T
        z_cv = -cam_gl[:, 2]
        in_front = (z_cv >= min_depth_m * 0.7) & (z_cv <= max_depth_m + trunc_margin_m)
        idx_cand = np.flatnonzero(in_front)
        if len(idx_cand) == 0:
            continue

        x_cv = cam_gl[idx_cand, 0]
        y_cv = -cam_gl[idx_cand, 1]
        zc = z_cv[idx_cand]
        u = np.round(fx * (x_cv / zc) + cx - 0.5).astype(np.int32)
        v = np.round(fy * (y_cv / zc) + cy - 0.5).astype(np.int32)
        in_img = (u >= 0) & (u < dw) & (v >= 0) & (v < dh)
        if not np.any(in_img):
            continue

        idx_cand = idx_cand[in_img]
        u = u[in_img]
        v = v[in_img]
        zc = zc[in_img]

        d_obs = depth_m[v, u]
        sdf = d_obs - zc
        valid = (d_obs > 0.0) & (sdf >= -trunc_margin_m)
        if not np.any(valid):
            continue

        idx_v = idx_cand[valid]
        sdf_v = sdf[valid]
        uv_u = u[valid]
        uv_v = v[valid]
        tsdf_obs = np.clip(sdf_v / trunc_margin_m, -1.0, 1.0)
        if conf is not None:
            w_obs = (conf[uv_v, uv_u].astype(np.float32) / 255.0).clip(0.2, 1.0)
        else:
            w_obs = np.ones_like(tsdf_obs, dtype=np.float32)

        w_old = weight_f[idx_v]
        w_new = w_old + w_obs
        tsdf_f[idx_v] = (tsdf_f[idx_v] * w_old + tsdf_obs * w_obs) / w_new
        weight_f[idx_v] = w_new

        # Only integrate color near the surface band to avoid bleeding background colors
        near_surf = np.abs(sdf_v) <= trunc_margin_m
        if rgb is not None and np.any(near_surf):
            idx_c = idx_v[near_surf]
            rh, rw = rgb.shape[:2]
            ru = np.clip((uv_u[near_surf] * (rw / float(dw))).astype(np.int32), 0, rw - 1)
            rv = np.clip((uv_v[near_surf] * (rh / float(dh))).astype(np.int32), 0, rh - 1)
            rgb_obs = rgb[rv, ru].astype(np.float32)
            wo = w_old[near_surf, None]
            wn = w_obs[near_surf, None]
            # Weight color update smoothly
            color_f[idx_c] = (color_f[idx_c] * wo + rgb_obs * wn) / np.maximum(wo + wn, 1e-6)

    # Pass 3: Naive Surface Nets zero-crossing mesh extraction
    mesh = extract_surface_nets_mesh(
        tsdf=tsdf,
        weight=weight,
        color_rgb=color_acc,
        origin_zup=p_min,
        voxel_size_m=voxel_size_m,
        min_weight=0.4,
        clamp_floor_z=clamp_floor_z,
    )
    return mesh, cloud_pts, cloud_rgb


def extract_surface_nets_mesh(
    tsdf: np.ndarray,
    weight: np.ndarray,
    color_rgb: np.ndarray,
    origin_zup: np.ndarray,
    voxel_size_m: float,
    min_weight: float = 0.4,
    clamp_floor_z: bool = True,
) -> MeshData:
    """
    Naive Surface Nets iso-surface extraction at TSDF == 0.
    Produces clean, manifold, consistently outward-oriented triangles (normals pointing toward +TSDF / free space).
    """
    nx, ny, nz = tsdf.shape
    obs = weight >= min_weight

    # 8 corners of each cell (nx-1, ny-1, nz-1)
    c_offsets = np.array(
        [
            [0, 0, 0], [1, 0, 0], [0, 1, 0], [1, 1, 0],
            [0, 0, 1], [1, 0, 1], [0, 1, 1], [1, 1, 1],
        ],
        dtype=np.int32,
    )
    cell_edges = [
        (0, 1), (2, 3), (4, 5), (6, 7),  # X edges
        (0, 2), (1, 3), (4, 6), (5, 7),  # Y edges
        (0, 4), (1, 5), (2, 6), (3, 7),  # Z edges
    ]

    cx, cy, cz = nx - 1, ny - 1, nz - 1
    corner_vals = np.empty((8, cx, cy, cz), dtype=np.float32)
    corner_obs = np.empty((8, cx, cy, cz), dtype=bool)
    for k, (dx, dy, dz) in enumerate(c_offsets):
        corner_vals[k] = tsdf[dx : dx + cx, dy : dy + cy, dz : dz + cz]
        corner_obs[k] = obs[dx : dx + cx, dy : dy + cy, dz : dz + cz]

    all_obs = np.all(corner_obs, axis=0)
    has_neg = np.any(corner_vals < 0.0, axis=0)
    has_pos = np.any(corner_vals >= 0.0, axis=0)
    active_cells = all_obs & has_neg & has_pos
    cell_coords = np.argwhere(active_cells)  # (V, 3)

    if len(cell_coords) == 0:
        raise RuntimeError("TSDF Surface Nets found zero iso-surface crossings.")

    cell_to_vid = np.full((cx, cy, cz), -1, dtype=np.int32)
    cell_to_vid[cell_coords[:, 0], cell_coords[:, 1], cell_coords[:, 2]] = np.arange(len(cell_coords), dtype=np.int32)

    # Interpolate each active cell's vertex position & color from its sign-changing edges
    n_verts = len(cell_coords)
    pos_acc = np.zeros((n_verts, 3), dtype=np.float64)
    col_acc = np.zeros((n_verts, 3), dtype=np.float64)
    cnt_acc = np.zeros(n_verts, dtype=np.float64)

    ci, cj, ck = cell_coords[:, 0], cell_coords[:, 1], cell_coords[:, 2]
    for a, b in cell_edges:
        va = corner_vals[a, ci, cj, ck]
        vb = corner_vals[b, ci, cj, ck]
        cross = (va < 0.0) != (vb < 0.0)
        if not np.any(cross):
            continue
        idxs = np.flatnonzero(cross)
        t = va[idxs] / (va[idxs] - vb[idxs] + 1e-12)
        t = np.clip(t, 0.0, 1.0)
        pa = c_offsets[a].astype(np.float64)
        pb = c_offsets[b].astype(np.float64)
        p_interp = pa[None, :] * (1.0 - t[:, None]) + pb[None, :] * t[:, None]
        pos_acc[idxs] += p_interp
        cnt_acc[idxs] += 1.0

        ia, ja, ka = ci[idxs] + c_offsets[a, 0], cj[idxs] + c_offsets[a, 1], ck[idxs] + c_offsets[a, 2]
        ib, jb, kb = ci[idxs] + c_offsets[b, 0], cj[idxs] + c_offsets[b, 1], ck[idxs] + c_offsets[b, 2]
        ca = color_rgb[ia, ja, ka]
        cb = color_rgb[ib, jb, kb]
        col_acc[idxs] += ca * (1.0 - t[:, None]) + cb * t[:, None]

    local_off = pos_acc / np.maximum(cnt_acc[:, None], 1.0)
    vertices = (origin_zup[None, :] + (cell_coords.astype(np.float64) + local_off) * voxel_size_m).astype(np.float32)
    colors = np.clip(np.round(col_acc / np.maximum(cnt_acc[:, None], 1.0)), 0, 255).astype(np.uint8)

    # Emit 1 oriented quad (2 CCW triangles) for every interior grid edge with a sign change
    tris: List[np.ndarray] = []

    def _emit_quads_for_axis(axis: int) -> None:
        if axis == 0:
            # X-aligned interior edge from (i, j, k) to (i+1, j, k), j in [1..ny-2], k in [1..nz-2]
            v0 = tsdf[:-1, 1:-1, 1:-1]
            v1 = tsdf[1:, 1:-1, 1:-1]
            o0 = obs[:-1, 1:-1, 1:-1]
            o1 = obs[1:, 1:-1, 1:-1]
            cross = o0 & o1 & ((v0 < 0.0) != (v1 < 0.0))
            pts = np.argwhere(cross)
            if len(pts) == 0:
                return
            i, j, k = pts[:, 0], pts[:, 1] + 1, pts[:, 2] + 1
            # 4 surrounding cells around edge (i..i+1, j, k)
            q0 = cell_to_vid[i, j - 1, k - 1]
            q1 = cell_to_vid[i, j, k - 1]
            q2 = cell_to_vid[i, j, k]
            q3 = cell_to_vid[i, j - 1, k]
            flip = v0[pts[:, 0], pts[:, 1], pts[:, 2]] >= 0.0  # normal should point toward positive TSDF (+X if v1>=0, -X if v0>=0)
        elif axis == 1:
            # Y-aligned interior edge from (i, j, k) to (i, j+1, k), i in [1..nx-2], k in [1..nz-2]
            v0 = tsdf[1:-1, :-1, 1:-1]
            v1 = tsdf[1:-1, 1:, 1:-1]
            o0 = obs[1:-1, :-1, 1:-1]
            o1 = obs[1:-1, 1:, 1:-1]
            cross = o0 & o1 & ((v0 < 0.0) != (v1 < 0.0))
            pts = np.argwhere(cross)
            if len(pts) == 0:
                return
            i, j, k = pts[:, 0] + 1, pts[:, 1], pts[:, 2] + 1
            q0 = cell_to_vid[i - 1, j, k - 1]
            q1 = cell_to_vid[i - 1, j, k]
            q2 = cell_to_vid[i, j, k]
            q3 = cell_to_vid[i, j, k - 1]
            flip = v0[pts[:, 0], pts[:, 1], pts[:, 2]] >= 0.0
        else:
            # Z-aligned interior edge from (i, j, k) to (i, j, k+1), i in [1..nx-2], j in [1..ny-2]
            v0 = tsdf[1:-1, 1:-1, :-1]
            v1 = tsdf[1:-1, 1:-1, 1:]
            o0 = obs[1:-1, 1:-1, :-1]
            o1 = obs[1:-1, 1:-1, 1:]
            cross = o0 & o1 & ((v0 < 0.0) != (v1 < 0.0))
            pts = np.argwhere(cross)
            if len(pts) == 0:
                return
            i, j, k = pts[:, 0] + 1, pts[:, 1] + 1, pts[:, 2]
            q0 = cell_to_vid[i - 1, j - 1, k]
            q1 = cell_to_vid[i, j - 1, k]
            q2 = cell_to_vid[i, j, k]
            q3 = cell_to_vid[i - 1, j, k]
            flip = v0[pts[:, 0], pts[:, 1], pts[:, 2]] >= 0.0

        valid = (q0 >= 0) & (q1 >= 0) & (q2 >= 0) & (q3 >= 0)
        q0, q1, q2, q3, flip = q0[valid], q1[valid], q2[valid], q3[valid], flip[valid]
        if len(q0) == 0:
            return
        t1 = np.where(flip[:, None], np.stack([q0, q2, q1], axis=1), np.stack([q0, q1, q2], axis=1))
        t2 = np.where(flip[:, None], np.stack([q0, q3, q2], axis=1), np.stack([q0, q2, q3], axis=1))
        tris.append(t1.astype(np.uint32))
        tris.append(t2.astype(np.uint32))

    _emit_quads_for_axis(0)
    _emit_quads_for_axis(1)
    _emit_quads_for_axis(2)

    if not tris:
        raise RuntimeError("Surface Nets emitted 0 triangles.")
    indices = np.concatenate(tris, axis=0)
    normals = _compute_vertex_normals(vertices, indices)

    # Architectural floor clamping (z = 0.000 m, sota_3d_reconstruction_s24.md §3.5)
    if clamp_floor_z:
        floor_mask = (np.abs(vertices[:, 2]) < max(0.08, voxel_size_m * 0.85)) & (normals[:, 2] > 0.75)
        vertices[floor_mask, 2] = 0.0
        normals = _compute_vertex_normals(vertices, indices)

    uvs = np.zeros((len(vertices), 2), dtype=np.float32)
    return MeshData(
        vertices_zup=vertices,
        normals_zup=normals,
        uvs=uvs,
        colors_rgb=colors,
        indices=indices,
    )


def decimate_mesh_vertex_clustering(mesh: MeshData, max_tris: int = 80_000) -> MeshData:
    """
    Deterministic spatial vertex-clustering decimator (keeps mobile `.glb` well within 60 FPS
    triangle budget when Open3D quadric decimation is unavailable).
    """
    if len(mesh.indices) <= max_tris:
        return mesh

    ratio = math.sqrt(len(mesh.indices) / float(max_tris))
    bbox = mesh.vertices_zup.max(axis=0) - mesh.vertices_zup.min(axis=0)
    cell = max(0.02, float(np.mean(bbox)) / max(24.0, 220.0 / ratio))

    v_min = mesh.vertices_zup.min(axis=0)
    for _ in range(8):
        keys = np.floor((mesh.vertices_zup - v_min) / cell).astype(np.int64)
        # Pack (kx, ky, kz) into structured rows for fast unique
        _, inv, counts = np.unique(keys, axis=0, return_inverse=True, return_counts=True)
        new_idx = inv[mesh.indices]
        keep = (new_idx[:, 0] != new_idx[:, 1]) & (new_idx[:, 1] != new_idx[:, 2]) & (new_idx[:, 0] != new_idx[:, 2])
        new_idx = new_idx[keep]
        if len(new_idx) <= max_tris or cell > 1.0:
            break
        cell *= 1.35

    n_new = int(counts.shape[0])
    new_v = np.zeros((n_new, 3), dtype=np.float64)
    new_c = np.zeros((n_new, 3), dtype=np.float64)
    np.add.at(new_v, inv, mesh.vertices_zup)
    np.add.at(new_c, inv, mesh.colors_rgb.astype(np.float64))
    new_v = (new_v / counts[:, None]).astype(np.float32)
    new_c = np.clip(np.round(new_c / counts[:, None]), 0, 255).astype(np.uint8)

    # Compact unused vertices
    used_verts, remap = np.unique(new_idx.ravel(), return_inverse=True)
    final_v = new_v[used_verts]
    final_c = new_c[used_verts]
    final_idx = remap.reshape(-1, 3).astype(np.uint32)
    final_n = _compute_vertex_normals(final_v, final_idx)
    return MeshData(
        vertices_zup=final_v,
        normals_zup=final_n,
        uvs=np.zeros((len(final_v), 2), dtype=np.float32),
        colors_rgb=final_c,
        indices=final_idx,
    )


def unwrap_and_bake_texture_atlas(
    mesh: MeshData,
    atlas_size: int = 1024,
) -> MeshData:
    """
    Deterministic 6-Direction Planar UV Unwrap (3x2 chart atlas for +X, -X, +Y, -Y, +Z, -Z faces)
    + rasterized texture atlas baking (guarantees zero UV overlap between orthogonal walls/floors
    and crisp baked albedo inside `floor2_scanned_3d.glb`).
    """
    v = mesh.vertices_zup
    idx = mesh.indices
    v0, v1, v2 = v[idx[:, 0]], v[idx[:, 1]], v[idx[:, 2]]
    fn = np.cross(v1 - v0, v2 - v0)
    abs_fn = np.abs(fn)
    dom_axis = np.argmax(abs_fn, axis=1)  # 0=X, 1=Y, 2=Z
    dom_sign = np.where(
        dom_axis == 0,
        fn[:, 0] >= 0,
        np.where(dom_axis == 1, fn[:, 1] >= 0, fn[:, 2] >= 0),
    )
    # 6 chart IDs: 0:+X, 1:-X, 2:+Y, 3:-Y, 4:+Z, 5:-Z
    chart_id = dom_axis * 2 + np.where(dom_sign, 0, 1)

    p_min = v.min(axis=0)
    p_span = np.maximum(v.max(axis=0) - p_min, 1e-3)
    # Split shared vertices across chart seams by emitting per-chart unique vertices
    # (compact: at most ~1.3x vertices, keeps smooth shading within each chart)
    tri_corners = np.repeat(chart_id, 3)
    vert_ids = idx.ravel()
    pair_keys = vert_ids.astype(np.int64) * 6 + tri_corners.astype(np.int64)
    uniq_pairs, inv = np.unique(pair_keys, return_inverse=True)
    orig_v = (uniq_pairs // 6).astype(np.int64)
    orig_chart = (uniq_pairs % 6).astype(np.int64)

    new_v = v[orig_v]
    new_n = mesh.normals_zup[orig_v]
    new_c = mesh.colors_rgb[orig_v]
    new_idx = inv.reshape(-1, 3).astype(np.uint32)

    # Normalized local coords in [0, 1]
    pn = (new_v - p_min[None, :]) / p_span[None, :]
    # 3 cols x 2 rows tile grid with 2% gutter margin
    tile_w = 1.0 / 3.0
    tile_h = 1.0 / 2.0
    pad = 0.015

    u_local = np.zeros(len(new_v), dtype=np.float32)
    v_local = np.zeros(len(new_v), dtype=np.float32)
    # +/-X faces project (Y, Z)
    mx = (orig_chart == 0) | (orig_chart == 1)
    u_local[mx] = pn[mx, 1]
    v_local[mx] = pn[mx, 2]
    # +/-Y faces project (X, Z)
    my = (orig_chart == 2) | (orig_chart == 3)
    u_local[my] = pn[my, 0]
    v_local[my] = pn[my, 2]
    # +/-Z faces (floor/ceiling) project (X, Y)
    mz = (orig_chart == 4) | (orig_chart == 5)
    u_local[mz] = pn[mz, 0]
    v_local[mz] = pn[mz, 1]

    tile_col = (orig_chart % 3).astype(np.float32)
    tile_row = (orig_chart // 3).astype(np.float32)
    u_atlas = (tile_col + pad + u_local * (1.0 - 2.0 * pad)) * tile_w
    v_atlas = (tile_row + pad + v_local * (1.0 - 2.0 * pad)) * tile_h
    uvs = np.stack([u_atlas, v_atlas], axis=-1).astype(np.float32)

    # Bake texture atlas (neutral architectural base + rasterized surface triangles + dilation)
    atlas = Image.new("RGB", (atlas_size, atlas_size), (235, 242, 242))
    draw = ImageDraw.Draw(atlas)
    px_u = uvs[:, 0] * (atlas_size - 1)
    px_v = uvs[:, 1] * (atlas_size - 1)
    tri_cols = np.round(new_c[new_idx].mean(axis=1)).astype(np.uint8)
    for t_i in range(len(new_idx)):
        a, b, c_i = int(new_idx[t_i, 0]), int(new_idx[t_i, 1]), int(new_idx[t_i, 2])
        poly = [(float(px_u[a]), float(px_v[a])), (float(px_u[b]), float(px_v[b])), (float(px_u[c_i]), float(px_v[c_i]))]
        col = (int(tri_cols[t_i, 0]), int(tri_cols[t_i, 1]), int(tri_cols[t_i, 2]))
        draw.polygon(poly, fill=col, outline=col)

    return MeshData(
        vertices_zup=new_v,
        normals_zup=new_n,
        uvs=uvs,
        colors_rgb=new_c,
        indices=new_idx,
        atlas_image=atlas,
    )


def export_glb_v2(
    mesh: MeshData,
    out_glb_path: Path,
    meta_extras: Optional[Dict[str, Any]] = None,
    jpeg_quality: int = 86,
    max_bytes: int = MAX_GLB_BYTES,
) -> Dict[str, Any]:
    """
    Export a spec-compliant glTF 2.0 binary `.glb` in canonical glTF Y-Up (`gx=lx, gy=lz, gz=-ly`),
    embedding geometry (POS, NORMAL, TEXCOORD_0, COLOR_0, INDICES) and JPEG texture atlas.
    Automatically guarantees `< 15 MB` payload budget and invokes `gltf-transform` (KTX2 + Meshopt)
    if installed on the host.
    """
    # Convert Floor2LocalMetric Z-Up -> canonical glTF 2.0 Y-Up (det(M_{Z->Y}) == +1, preserves CCW!)
    pos_yup = zup_to_gltf_yup(mesh.vertices_zup).astype(np.float32)
    norm_yup = zup_to_gltf_yup(mesh.normals_zup).astype(np.float32)
    n_len = np.linalg.norm(norm_yup, axis=1, keepdims=True)
    norm_yup = np.where(n_len > 1e-8, norm_yup / np.maximum(n_len, 1e-8), np.array([0.0, 1.0, 0.0], dtype=np.float32))
    uv = mesh.uvs.astype(np.float32)
    # Emit VEC4 FLOAT COLOR_0 (componentType=5126) for 100% compatibility with BOTH standard glTF 2.0
    # viewers (Three.js/Filament/Blender) AND map3d-engine's Floor2Mesh3DBuilder.loadGlbOverlay()!
    col_rgba_f32 = np.concatenate(
        [
            (mesh.colors_rgb.astype(np.float32) / 255.0),
            np.ones((len(pos_yup), 1), dtype=np.float32),
        ],
        axis=1,
    )
    indices = mesh.indices.astype(np.uint32).ravel()

    # Encode texture atlas as JPEG (adaptive quality to honor < 15 MB gate)
    img_bytes = b""
    if mesh.atlas_image is not None:
        q = jpeg_quality
        atlas_img = mesh.atlas_image
        while True:
            buf = io.BytesIO()
            atlas_img.save(buf, format="JPEG", quality=q, optimize=True)
            img_bytes = buf.getvalue()
            est_total = pos_yup.nbytes + norm_yup.nbytes + uv.nbytes + col_rgba_f32.nbytes + indices.nbytes + len(img_bytes) + 8192
            if est_total <= max_bytes or q <= 55:
                break
            q -= 10
            if q <= 65 and atlas_img.width > 1024:
                atlas_img = atlas_img.resize((atlas_img.width // 2, atlas_img.height // 2), Image.LANCZOS)

    # Assemble 4-byte-aligned binary buffer
    bin_parts: List[bytes] = []
    buffer_views: List[Dict[str, Any]] = []
    offset = 0

    def _append_view(data: bytes, target: Optional[int] = None) -> int:
        nonlocal offset
        pad_len = (-len(data)) % 4
        padded = data + (b"\x00" * pad_len)
        bv: Dict[str, Any] = {"buffer": 0, "byteOffset": offset, "byteLength": len(data)}
        if target is not None:
            bv["target"] = target
        bv_idx = len(buffer_views)
        buffer_views.append(bv)
        bin_parts.append(padded)
        offset += len(padded)
        return bv_idx

    bv_pos = _append_view(pos_yup.tobytes(), target=34962)
    bv_norm = _append_view(norm_yup.tobytes(), target=34962)
    bv_uv = _append_view(uv.tobytes(), target=34962)
    bv_col = _append_view(col_rgba_f32.tobytes(), target=34962)
    bv_idx = _append_view(indices.tobytes(), target=34963)
    bv_img = _append_view(img_bytes) if img_bytes else None

    bin_blob = b"".join(bin_parts)

    pos_min = [float(x) for x in pos_yup.min(axis=0)]
    pos_max = [float(x) for x in pos_yup.max(axis=0)]
    accessors: List[Dict[str, Any]] = [
        {"bufferView": bv_pos, "componentType": 5126, "count": int(len(pos_yup)), "type": "VEC3", "min": pos_min, "max": pos_max},
        {"bufferView": bv_norm, "componentType": 5126, "count": int(len(norm_yup)), "type": "VEC3"},
        {"bufferView": bv_uv, "componentType": 5126, "count": int(len(uv)), "type": "VEC2"},
        {"bufferView": bv_col, "componentType": 5126, "count": int(len(col_rgba_f32)), "type": "VEC4"},
        {"bufferView": bv_idx, "componentType": 5125, "count": int(len(indices)), "type": "SCALAR"},
    ]

    pbr: Dict[str, Any] = {"metallicFactor": 0.0, "roughnessFactor": 0.88}
    gltf: Dict[str, Any] = {
        "asset": {
            "version": "2.0",
            "generator": "Sirius.Biotech 2027 S24-PIPELINE reconstruct_floor2_3d.py",
            "extras": meta_extras or {},
        },
        "scene": 0,
        "scenes": [{"name": "SiriusFloor2Scanned", "nodes": [0]}],
        "nodes": [{"name": "Floor2MetricMesh", "mesh": 0}],
        "meshes": [
            {
                "name": "Floor2Surface",
                "primitives": [
                    {
                        "attributes": {
                            "POSITION": 0,
                            "NORMAL": 1,
                            "TEXCOORD_0": 2,
                            "COLOR_0": 3,
                        },
                        "indices": 4,
                        "material": 0,
                        "mode": 4,
                    }
                ],
            }
        ],
        "materials": [{"name": "Floor2BakedAtlas", "pbrMetallicRoughness": pbr, "doubleSided": False}],
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(bin_blob)}],
    }

    if bv_img is not None:
        pbr["baseColorTexture"] = {"index": 0}
        gltf["samplers"] = [{"magFilter": 9729, "minFilter": 9987, "wrapS": 33071, "wrapT": 33071}]
        gltf["images"] = [{"bufferView": bv_img, "mimeType": "image/jpeg", "name": "floor2_atlas"}]
        gltf["textures"] = [{"sampler": 0, "source": 0}]

    json_bytes = json.dumps(gltf, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    json_pad = (-len(json_bytes)) % 4
    json_chunk = json_bytes + (b" " * json_pad)

    total_len = 12 + 8 + len(json_chunk) + 8 + len(bin_blob)
    out_glb_path.parent.mkdir(parents=True, exist_ok=True)
    with out_glb_path.open("wb") as f:
        f.write(struct.pack("<III", 0x46546C67, 2, total_len))
        f.write(struct.pack("<II", len(json_chunk), 0x4E4F534A))
        f.write(json_chunk)
        f.write(struct.pack("<II", len(bin_blob), 0x004E4942))
        f.write(bin_blob)

    # Optional Colab/Linux post-optimization: KTX2 BasisU ETC1S + EXT_meshopt_compression
    optimized_with: List[str] = []
    if shutil.which("gltf-transform"):
        try:
            tex_tmp = out_glb_path.with_suffix(".ktx2.glb")
            if shutil.which("toktx"):
                subprocess.run(
                    ["gltf-transform", "etc1s", str(out_glb_path), str(tex_tmp), "--quality", "255"],
                    check=True,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                )
                if tex_tmp.is_file() and tex_tmp.stat().st_size > 0:
                    tex_tmp.replace(out_glb_path)
                    optimized_with.append("KHR_texture_basisu")
            opt_tmp = out_glb_path.with_suffix(".opt.glb")
            subprocess.run(
                ["gltf-transform", "meshopt", str(out_glb_path), str(opt_tmp), "--level", "medium"],
                check=True,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
            )
            if opt_tmp.is_file() and opt_tmp.stat().st_size > 0:
                opt_tmp.replace(out_glb_path)
                optimized_with.append("EXT_meshopt_compression")
        except Exception:
            pass

    size_bytes = out_glb_path.stat().st_size
    if size_bytes > max_bytes:
        raise RuntimeError(f"Exported GLB {size_bytes / 1e6:.2f} MB exceeds mobile gate {max_bytes / 1e6:.2f} MB")

    return {
        "path": str(out_glb_path),
        "bytes": size_bytes,
        "vertices": int(len(pos_yup)),
        "triangles": int(len(mesh.indices)),
        "bbox_gltf_yup_min": pos_min,
        "bbox_gltf_yup_max": pos_max,
        "bbox_floor2_zup_min": gltf_yup_to_zup(np.array(pos_min)).tolist(),
        "bbox_floor2_zup_max": gltf_yup_to_zup(np.array(pos_max)).tolist(),
        "compression": optimized_with or ["glTF_2.0_JPEG_Atlas"],
        "sha256": sha256_file(out_glb_path),
    }


def inspect_glb_v2(glb_path: Path) -> Dict[str, Any]:
    """Strict binary glTF 2.0 `.glb` parser & validator (used in self-test & QA)."""
    raw = glb_path.read_bytes()
    if len(raw) < 28:
        raise ValueError("GLB file too small")
    magic, version, total_len = struct.unpack_from("<III", raw, 0)
    if magic != 0x46546C67 or version != 2 or total_len != len(raw):
        raise ValueError(f"Invalid GLB header: magic={hex(magic)}, version={version}, len={total_len}/{len(raw)}")

    j_len, j_type = struct.unpack_from("<II", raw, 12)
    if j_type != 0x4E4F534A:
        raise ValueError(f"Expected JSON chunk, got {hex(j_type)}")
    gltf = json.loads(raw[20 : 20 + j_len].decode("utf-8"))

    b_off = 20 + j_len
    b_len, b_type = struct.unpack_from("<II", raw, b_off)
    if b_type != 0x004E4942:
        raise ValueError(f"Expected BIN chunk, got {hex(b_type)}")
    bin_data = raw[b_off + 8 : b_off + 8 + b_len]

    # Read POSITION accessor and verify min/max + embedded image decodability
    pos_acc = gltf["accessors"][0]
    pos_bv = gltf["bufferViews"][pos_acc["bufferView"]]
    pos = np.frombuffer(bin_data, dtype=np.float32, count=pos_acc["count"] * 3, offset=pos_bv["byteOffset"]).reshape(-1, 3)

    img_info = None
    if gltf.get("images"):
        im_bv = gltf["bufferViews"][gltf["images"][0]["bufferView"]]
        im_bytes = bin_data[im_bv["byteOffset"] : im_bv["byteOffset"] + im_bv["byteLength"]]
        im = Image.open(io.BytesIO(im_bytes))
        im_arr = np.asarray(im)
        img_info = {
            "width": im.width,
            "height": im.height,
            "mode": im.mode,
            "bytes": len(im_bytes),
            "std_rgb": float(im_arr.std()),
        }

    zup_pts = gltf_yup_to_zup(pos)
    return {
        "bytes": len(raw),
        "vertices": int(pos_acc["count"]),
        "triangles": int(gltf["accessors"][4]["count"] // 3),
        "pos_min_yup": pos.min(axis=0).tolist(),
        "pos_max_yup": pos.max(axis=0).tolist(),
        "pos_min_zup": zup_pts.min(axis=0).tolist(),
        "pos_max_zup": zup_pts.max(axis=0).tolist(),
        "asset_extras": gltf.get("asset", {}).get("extras", {}),
        "embedded_texture": img_info,
    }


def load_mesh_from_ply_open3d(ply_path: Path, max_tris: int = 80_000) -> Optional[MeshData]:
    """Load an extracted GPU 2DGS/SuGaR/TSDF `.ply` triangle mesh via Open3D and decimate to budget."""
    try:
        import open3d as o3d  # type: ignore

        o3d_mesh = o3d.io.read_triangle_mesh(str(ply_path))
        if not o3d_mesh.has_triangles():
            return None
        if len(o3d_mesh.triangles) > max_tris:
            o3d_mesh = o3d_mesh.simplify_quadric_decimation(target_number_of_triangles=max_tris)
        o3d_mesh.compute_vertex_normals()
        verts = np.asarray(o3d_mesh.vertices, dtype=np.float32)
        norms = np.asarray(o3d_mesh.vertex_normals, dtype=np.float32)
        idx = np.asarray(o3d_mesh.triangles, dtype=np.uint32)
        if o3d_mesh.has_vertex_colors():
            cols = np.clip(np.round(np.asarray(o3d_mesh.vertex_colors) * 255.0), 0, 255).astype(np.uint8)
        else:
            cols = np.full((len(verts), 3), 210, dtype=np.uint8)
        return MeshData(
            vertices_zup=verts,
            normals_zup=norms,
            uvs=np.zeros((len(verts), 2), dtype=np.float32),
            colors_rgb=cols,
            indices=idx,
        )
    except Exception:
        return None


def fuse_depth_tsdf_open3d_if_available(
    session_dir: Path,
    frames: Sequence[FrameRecord],
    sim3_zup: Sim3Transform,
    voxel_size_m: float = 0.05,
    min_conf: int = 160,
    min_depth_m: float = 0.5,
    max_depth_m: float = 5.0,
    max_tris: int = 80_000,
) -> Optional[Tuple[MeshData, np.ndarray, np.ndarray]]:
    """Use Open3D ScalableTSDFVolume on Colab/Server when installed for 4-5 cm full-floor TSDF fusion."""
    try:
        import open3d as o3d  # type: ignore
    except Exception:
        return None

    vol = o3d.pipelines.integration.ScalableTSDFVolume(
        voxel_length=float(voxel_size_m),
        sdf_trunc=float(3.0 * voxel_size_m),
        color_type=o3d.pipelines.integration.TSDFVolumeColorType.RGB8,
    )
    gl_to_cv = np.diag([1.0, -1.0, -1.0])
    pts_all: List[np.ndarray] = []
    rgb_all: List[np.ndarray] = []

    for fr in frames:
        rgb, depth_m, _ = load_depth_and_confidence(
            session_dir, fr, depth_scale_sim3=sim3_zup.scale, min_conf=min_conf, min_depth_m=min_depth_m, max_depth_m=max_depth_m
        )
        if depth_m is None or rgb is None or not np.any(depth_m > 0):
            continue
        dh, dw = depth_m.shape
        if rgb.shape[:2] != (dh, dw):
            rgb_res = np.asarray(Image.fromarray(rgb).resize((dw, dh), Image.BILINEAR), dtype=np.uint8)
        else:
            rgb_res = rgb
        c2w_zup = sim3_zup.transform_c2w_pose(fr.c2w)
        R_c2w_cv = c2w_zup[:3, :3] @ gl_to_cv
        extr = np.eye(4, dtype=np.float64)
        extr[:3, :3] = R_c2w_cv.T
        extr[:3, 3] = -R_c2w_cv.T @ c2w_zup[:3, 3]

        sx = dw / float(fr.intrinsics.w)
        sy = dh / float(fr.intrinsics.h)
        o3d_intr = o3d.camera.PinholeCameraIntrinsic(
            dw, dh, fr.intrinsics.fl_x * sx, fr.intrinsics.fl_y * sy, fr.intrinsics.cx * sx, fr.intrinsics.cy * sy
        )
        rgbd = o3d.geometry.RGBDImage.create_from_color_and_depth(
            o3d.geometry.Image(np.ascontiguousarray(rgb_res)),
            o3d.geometry.Image(np.ascontiguousarray(depth_m)),
            depth_scale=1.0,
            depth_trunc=float(max_depth_m),
            convert_rgb_to_intensity=False,
        )
        vol.integrate(rgbd, o3d_intr, extr)
        p_i, c_i = backproject_depth_to_zup(rgb, depth_m, fr.intrinsics, c2w_zup, stride=4)
        if len(p_i) > 0:
            pts_all.append(p_i)
            rgb_all.append(c_i)

    o3d_mesh = vol.extract_triangle_mesh()
    if not o3d_mesh.has_triangles():
        return None
    if len(o3d_mesh.triangles) > max_tris:
        o3d_mesh = o3d_mesh.simplify_quadric_decimation(target_number_of_triangles=max_tris)
    o3d_mesh.compute_vertex_normals()
    verts = np.asarray(o3d_mesh.vertices, dtype=np.float32)
    norms = np.asarray(o3d_mesh.vertex_normals, dtype=np.float32)
    # Clamp architectural floor to z = 0.000 m
    floor_m = (np.abs(verts[:, 2]) < max(0.08, voxel_size_m * 0.85)) & (norms[:, 2] > 0.75)
    verts[floor_m, 2] = 0.0
    cols = np.clip(np.round(np.asarray(o3d_mesh.vertex_colors) * 255.0), 0, 255).astype(np.uint8)
    idx = np.asarray(o3d_mesh.triangles, dtype=np.uint32)
    mesh = MeshData(
        vertices_zup=verts,
        normals_zup=_compute_vertex_normals(verts, idx),
        uvs=np.zeros((len(verts), 2), dtype=np.float32),
        colors_rgb=cols,
        indices=idx,
    )
    cloud_p = np.concatenate(pts_all, axis=0) if pts_all else verts
    cloud_c = np.concatenate(rgb_all, axis=0) if rgb_all else cols
    return mesh, cloud_p, cloud_c


def run_gpu_mesh_backend_if_available(
    backend: str,
    aligned_transforms_path: Path,
    colmap_dir: Path,
    work_dir: Path,
) -> Optional[Path]:
    """
    Colab A100 GPU orchestrator for SOTA surface reconstruction (2DGS / PGSR / SuGaR / DN-Splatter).
    Returns path to extracted `.ply`/`.obj`/`.glb` if the GPU backend ran, else None (falls back to TSDF).
    """
    try:
        import torch  # type: ignore

        has_cuda = bool(torch.cuda.is_available())
    except Exception:
        has_cuda = False

    if not has_cuda or backend in ("tsdf", "auto_cpu"):
        return None

    # Nerfstudio DN-Splatter / 2DGS / SuGaR CLI hooks on Colab A100
    if backend in ("2dgs", "sugar", "dn-splatter") and shutil.which("ns-train") and shutil.which("ns-export"):
        ns_out = work_dir / f"ns_{backend}"
        method = "dn-splatter" if backend in ("2dgs", "dn-splatter") else "sugar"
        cmd = [
            "ns-train",
            method,
            "--data",
            str(aligned_transforms_path.parent),
            "--output-dir",
            str(ns_out),
            "--max-num-iterations",
            "15000",
            "--viewer.quit-on-train-completion",
            "True",
        ]
        print(f"[Path 1 GPU] Running: {' '.join(cmd)}")
        res = subprocess.run(cmd, check=False)
        if res.returncode == 0:
            cfgs = sorted(ns_out.rglob("config.yml"))
            if cfgs:
                mesh_dir = work_dir / f"mesh_{backend}"
                subprocess.run(
                    ["ns-export", "tsdf", "--load-config", str(cfgs[-1]), "--output-dir", str(mesh_dir)],
                    check=False,
                )
                plys = sorted(mesh_dir.rglob("*.ply"))
                if plys:
                    return plys[-1]
    return None


# =============================================================================
# 6. Path 2 (Photoreal 3DGS): gsplat / Nerfstudio + Pruning + .splat & Niantic .spz (<20 MB)
# =============================================================================


@dataclass
class GaussianCloud:
    """Metric 3D Gaussian Splat cloud stored in Floor2LocalMetric Z-Up before glTF Y-Up export."""

    positions_zup: np.ndarray  # (N, 3) float32
    scales: np.ndarray  # (N, 3) float32 linear scales in metres (> 0)
    rotations_wxyz: np.ndarray  # (N, 4) float32 unit quaternions in Z-Up
    colors_rgb: np.ndarray  # (N, 3) float32 in [0, 1]
    opacities: np.ndarray  # (N,) float32 in (0, 1)


def lift_depth_to_gaussians(
    pts_zup: np.ndarray,
    rgb_u8: np.ndarray,
    mesh_hint: Optional[MeshData] = None,
    voxel_size_m: float = 0.08,
    max_splats: int = 300_000,
) -> GaussianCloud:
    """
    Build a metric surface-aligned 3D Gaussian cloud from aligned depth-lifted points (and mesh
    normals if available). Used directly for CPU/zero-GPU initialization & `--synthetic-self-test`,
    and as the exact dense geometric initializer for Colab A100 `gsplat` MCMC / `splatfacto` training.
    """
    if mesh_hint is not None and len(mesh_hint.vertices_zup) > 0:
        # Combine dense surface vertices + sampled depth points
        pos = np.concatenate([mesh_hint.vertices_zup, pts_zup], axis=0)
        col = np.concatenate([mesh_hint.colors_rgb, rgb_u8], axis=0)
        norms = np.concatenate(
            [mesh_hint.normals_zup, np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (len(pts_zup), 1))],
            axis=0,
        )
    else:
        pos = pts_zup.astype(np.float32)
        col = rgb_u8.astype(np.uint8)
        norms = np.tile(np.array([[0.0, 0.0, 1.0]], dtype=np.float32), (len(pos), 1))

    # Spatial voxel aggregation to remove duplicate points and estimate local density
    v_min = pos.min(axis=0)
    keys = np.floor((pos - v_min) / voxel_size_m).astype(np.int64)
    _, inv, counts = np.unique(keys, axis=0, return_inverse=True, return_counts=True)
    n_u = len(counts)
    p_avg = np.zeros((n_u, 3), dtype=np.float64)
    c_avg = np.zeros((n_u, 3), dtype=np.float64)
    n_avg = np.zeros((n_u, 3), dtype=np.float64)
    np.add.at(p_avg, inv, pos)
    np.add.at(c_avg, inv, col.astype(np.float64))
    np.add.at(n_avg, inv, norms)
    p_avg = (p_avg / counts[:, None]).astype(np.float32)
    c_avg = np.clip((c_avg / counts[:, None]) / 255.0, 0.0, 1.0).astype(np.float32)
    n_len = np.linalg.norm(n_avg, axis=1, keepdims=True)
    n_avg = np.where(n_len > 1e-6, n_avg / np.maximum(n_len, 1e-6), np.array([0.0, 0.0, 1.0]))

    # Orient each surfel Gaussian so local +Z aligns with surface normal (flat disk: sx=sy=0.65*voxel, sz=0.20*voxel)
    z_axis = np.array([0.0, 0.0, 1.0], dtype=np.float64)
    quats = np.zeros((n_u, 4), dtype=np.float32)
    for i in range(n_u):
        nv = n_avg[i]
        dot = float(np.clip(np.dot(z_axis, nv), -1.0, 1.0))
        if dot > 0.9999:
            quats[i] = [1.0, 0.0, 0.0, 0.0]
        elif dot < -0.9999:
            quats[i] = [0.0, 1.0, 0.0, 0.0]
        else:
            axis = np.cross(z_axis, nv)
            axis /= max(float(np.linalg.norm(axis)), 1e-12)
            ang = math.acos(dot)
            quats[i] = [math.cos(0.5 * ang), *(axis * math.sin(0.5 * ang))]

    scales = np.tile(np.array([[voxel_size_m * 0.65, voxel_size_m * 0.65, voxel_size_m * 0.22]], dtype=np.float32), (n_u, 1))
    opacities = np.clip(0.55 + 0.40 * (1.0 - np.exp(-counts.astype(np.float32) / 3.0)), 0.1, 0.98).astype(np.float32)

    cloud = GaussianCloud(
        positions_zup=p_avg,
        scales=scales,
        rotations_wxyz=quats,
        colors_rgb=c_avg,
        opacities=opacities,
    )
    return prune_and_cap_gaussians(cloud, max_splats=max_splats)


def prune_and_cap_gaussians(
    cloud: GaussianCloud,
    min_opacity: float = 0.05,
    max_scale_m: float = 0.85,
    bbox_zup: Tuple[float, float, float, float, float, float] = (-155.0, -88.0, -0.5, 170.0, 212.0, 6.5),
    max_splats: int = 350_000,
) -> GaussianCloud:
    """Prune low-opacity floaters, giant outlier Gaussians, out-of-venue splats, and cap count for mobile VRAM."""
    p = cloud.positions_zup
    s = cloud.scales
    op = cloud.opacities

    keep = (
        (op >= min_opacity)
        & np.all(np.isfinite(p), axis=1)
        & np.all(np.isfinite(s), axis=1)
        & (s.max(axis=1) <= max_scale_m)
        & (s.min(axis=1) >= 1e-4)
        & (p[:, 0] >= bbox_zup[0]) & (p[:, 0] <= bbox_zup[3])
        & (p[:, 1] >= bbox_zup[1]) & (p[:, 1] <= bbox_zup[4])
        & (p[:, 2] >= bbox_zup[2]) & (p[:, 2] <= bbox_zup[5])
    )
    idx = np.flatnonzero(keep)
    if len(idx) == 0:
        idx = np.arange(len(p))

    # Importance score = opacity * volume proxy (antimatter15 / gsplat sorting convention)
    imp = op[idx] * np.prod(s[idx], axis=1)
    order = idx[np.argsort(-imp)]
    if len(order) > max_splats:
        order = order[:max_splats]

    return GaussianCloud(
        positions_zup=p[order].astype(np.float32),
        scales=s[order].astype(np.float32),
        rotations_wxyz=cloud.rotations_wxyz[order].astype(np.float32),
        colors_rgb=cloud.colors_rgb[order].astype(np.float32),
        opacities=op[order].astype(np.float32),
    )


def _cloud_zup_to_gltf_yup(cloud: GaussianCloud) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
    """Transform Gaussian centers & rotations from Floor2LocalMetric Z-Up -> glTF 2.0 Y-Up."""
    pos_yup = zup_to_gltf_yup(cloud.positions_zup).astype(np.float32)
    q_yup = quat_mul_wxyz(Q_ZUP_TO_GLTF_YUP_WXYZ[None, :], cloud.rotations_wxyz.astype(np.float64))
    q_yup /= np.maximum(np.linalg.norm(q_yup, axis=1, keepdims=True), 1e-12)
    # Canonical positive w hemisphere
    q_yup = np.where(q_yup[:, :1] < 0.0, -q_yup, q_yup).astype(np.float32)
    return pos_yup, cloud.scales.astype(np.float32), q_yup


def export_splat_binary(
    cloud: GaussianCloud,
    out_splat_path: Path,
    max_bytes: int = MAX_SPLAT_BYTES,
) -> Dict[str, Any]:
    """
    Export compact standard `.splat` (32 bytes/Gaussian: float32[3] pos, float32[3] scale,
    uint8[4] rgba, uint8[4] rot_wxyz_128) in canonical glTF 2.0 Y-Up frame.
    """
    max_for_budget = max(1, max_bytes // 32)
    if len(cloud.positions_zup) > max_for_budget:
        cloud = prune_and_cap_gaussians(cloud, max_splats=max_for_budget)

    pos_yup, scales, q_yup = _cloud_zup_to_gltf_yup(cloud)
    n = len(pos_yup)

    rgba = np.empty((n, 4), dtype=np.uint8)
    rgba[:, :3] = np.clip(np.round(cloud.colors_rgb * 255.0), 0, 255).astype(np.uint8)
    rgba[:, 3] = np.clip(np.round(cloud.opacities * 255.0), 0, 255).astype(np.uint8)
    rot_u8 = np.clip(np.round(q_yup * 128.0 + 128.0), 0, 255).astype(np.uint8)

    dt = np.dtype(
        [
            ("pos", "<f4", 3),
            ("scale", "<f4", 3),
            ("rgba", "u1", 4),
            ("rot", "u1", 4),
        ]
    )
    packed = np.empty(n, dtype=dt)
    packed["pos"] = pos_yup
    packed["scale"] = scales
    packed["rgba"] = rgba
    packed["rot"] = rot_u8

    out_splat_path.parent.mkdir(parents=True, exist_ok=True)
    out_splat_path.write_bytes(packed.tobytes())
    size_bytes = out_splat_path.stat().st_size
    if size_bytes > max_bytes:
        raise RuntimeError(f".splat file {size_bytes / 1e6:.2f} MB exceeds {max_bytes / 1e6:.2f} MB gate")

    return {
        "path": str(out_splat_path),
        "bytes": size_bytes,
        "splatCount": int(n),
        "bytesPerSplat": 32,
        "sha256": sha256_file(out_splat_path),
    }


# Niantic SPZ v2 Binary Specification (magic 0x5053474E = "NGSP", GZip-compressed)
SPZ_MAGIC: int = 0x5053474E
SPZ_VERSION: int = 2
SH_C0: float = 0.28209479177387814


def export_spz_v2(
    cloud: GaussianCloud,
    out_spz_path: Path,
    fractional_bits: int = 12,
    max_bytes: int = MAX_SPLAT_BYTES,
) -> Dict[str, Any]:
    """
    Export compact Niantic `.spz` v2 quantized 3DGS container (~10x smaller than PLY):
      - 16-byte header: magic("NGSP"), version=2, numPoints, shDegree=0, fractionalBits=12, flags, reserved
      - positions: 24-bit signed fixed-point (x, y, z) * 2^fractionalBits in glTF Y-Up
      - alphas: uint8 (sigmoid opacity * 255)
      - colors: uint8[3] (SH0 color offset by 0.5, scale 0.15 -> exact Niantic SPZ colorScale)
      - scales: uint8[3] (round((log(scale) + 10.0) * 16.0))
      - rotations: uint8[3] (xyz of canonical w>=0 unit quaternion * 127.5 + 127.5)
      - GZip-compressed stream.
    """
    pos_yup, scales, q_yup = _cloud_zup_to_gltf_yup(cloud)
    n = len(pos_yup)

    # 24-bit signed little-endian fixed-point positions
    scale_fp = float(1 << fractional_bits)
    p_int = np.clip(np.round(pos_yup.astype(np.float64) * scale_fp), -(1 << 23), (1 << 23) - 1).astype(np.int32)
    p_u32 = p_int.view(np.uint32)
    pos_bytes = np.stack(
        [
            (p_u32 & 0xFF).astype(np.uint8),
            ((p_u32 >> 8) & 0xFF).astype(np.uint8),
            ((p_u32 >> 16) & 0xFF).astype(np.uint8),
        ],
        axis=-1,
    ).reshape(n, 9)

    alphas_u8 = np.clip(np.round(cloud.opacities * 255.0), 0, 255).astype(np.uint8)

    # SPZ color encoding: sh0 = (rgb - 0.5) / SH_C0; byte = clamp((sh0 * colorScale + 0.5) * 255, 0, 255), colorScale=0.15
    sh0 = (cloud.colors_rgb.astype(np.float64) - 0.5) / SH_C0
    colors_u8 = np.clip(np.round((sh0 * 0.15 + 0.5) * 255.0), 0, 255).astype(np.uint8)

    # SPZ log-scale quantization: uint8 = clamp((log(s) + 10.0) * 16.0, 0, 255)
    log_s = np.log(np.maximum(scales.astype(np.float64), 1e-6))
    scales_u8 = np.clip(np.round((log_s + 10.0) * 16.0), 0, 255).astype(np.uint8)

    # SPZ v2 rotation quantization: canonical w >= 0 -> encode (x, y, z) in [0, 255]
    rot_xyz_u8 = np.clip(np.round(q_yup[:, 1:4] * 127.5 + 127.5), 0, 255).astype(np.uint8)

    header = struct.pack("<IIIBBBB", SPZ_MAGIC, SPZ_VERSION, n, 0, fractional_bits, 0, 0)
    raw_payload = (
        header
        + pos_bytes.tobytes()
        + alphas_u8.tobytes()
        + colors_u8.tobytes()
        + scales_u8.tobytes()
        + rot_xyz_u8.tobytes()
    )

    out_spz_path.parent.mkdir(parents=True, exist_ok=True)
    with gzip.open(out_spz_path, "wb", compresslevel=6) as gz:
        gz.write(raw_payload)

    size_bytes = out_spz_path.stat().st_size
    if size_bytes > max_bytes:
        raise RuntimeError(f".spz file {size_bytes / 1e6:.2f} MB exceeds {max_bytes / 1e6:.2f} MB gate")

    return {
        "path": str(out_spz_path),
        "bytes": size_bytes,
        "splatCount": int(n),
        "shDegree": 0,
        "spzVersion": SPZ_VERSION,
        "bytesPerSplat": round(size_bytes / max(n, 1), 2),
        "sha256": sha256_file(out_spz_path),
    }


def inspect_spz_v2(spz_path: Path) -> Dict[str, Any]:
    """Decode & validate a Niantic `.spz` v2 binary file (round-trip check)."""
    with gzip.open(spz_path, "rb") as gz:
        raw = gz.read()
    magic, version, n, sh_deg, frac_bits, flags, _ = struct.unpack_from("<IIIBBBB", raw, 0)
    if magic != SPZ_MAGIC or version != SPZ_VERSION:
        raise ValueError(f"Invalid SPZ header: magic={hex(magic)}, version={version}")
    off = 16
    p_raw = np.frombuffer(raw, dtype=np.uint8, count=n * 9, offset=off).reshape(n, 3, 3)
    off += n * 9
    p_u32 = p_raw[:, :, 0].astype(np.uint32) | (p_raw[:, :, 1].astype(np.uint32) << 8) | (p_raw[:, :, 2].astype(np.uint32) << 16)
    # Sign-extend 24-bit integer
    p_i32 = np.where((p_u32 & 0x800000) != 0, p_u32 | 0xFF000000, p_u32).astype(np.uint32).view(np.int32)
    pos_yup = p_i32.astype(np.float64) / float(1 << frac_bits)

    alphas = np.frombuffer(raw, dtype=np.uint8, count=n, offset=off).astype(np.float32) / 255.0
    off += n
    colors_u8 = np.frombuffer(raw, dtype=np.uint8, count=n * 3, offset=off).reshape(n, 3)
    off += n * 3
    scales_u8 = np.frombuffer(raw, dtype=np.uint8, count=n * 3, offset=off).reshape(n, 3)
    off += n * 3
    rot_u8 = np.frombuffer(raw, dtype=np.uint8, count=n * 3, offset=off).reshape(n, 3)

    q_xyz = (rot_u8.astype(np.float64) - 127.5) / 127.5
    q_w = np.sqrt(np.maximum(0.0, 1.0 - np.sum(q_xyz * q_xyz, axis=1)))
    q_norms = np.sqrt(q_w * q_w + np.sum(q_xyz * q_xyz, axis=1))
    pos_zup = gltf_yup_to_zup(pos_yup)

    return {
        "bytes": spz_path.stat().st_size,
        "splatCount": int(n),
        "shDegree": int(sh_deg),
        "pos_min_zup": pos_zup.min(axis=0).tolist(),
        "pos_max_zup": pos_zup.max(axis=0).tolist(),
        "mean_opacity": float(alphas.mean()),
        "mean_quat_norm": float(q_norms.mean()),
        "color_std": float(colors_u8.std()),
        "scale_min_m": float(np.exp(scales_u8.min() / 16.0 - 10.0)),
    }


def load_ply_gaussians(ply_path: Path) -> Optional[GaussianCloud]:
    """Read binary little-endian 3DGS `.ply` exported by Nerfstudio `splatfacto` or `gsplat`."""
    raw = ply_path.read_bytes()
    end_hdr = raw.find(b"end_header\n")
    if end_hdr < 0:
        return None
    hdr_lines = raw[:end_hdr].decode("ascii", errors="ignore").splitlines()
    n_verts = 0
    props: List[Tuple[str, str]] = []
    in_vert = False
    for ln in hdr_lines:
        parts = ln.split()
        if len(parts) >= 3 and parts[0] == "element":
            in_vert = parts[1] == "vertex"
            if in_vert:
                n_verts = int(parts[2])
        elif in_vert and len(parts) >= 3 and parts[0] == "property":
            props.append((parts[1], parts[2]))
    if n_verts <= 0 or not props:
        return None
    fmt_map = {"float": "<f4", "double": "<f8", "uchar": "u1", "int": "<i4"}
    dt = np.dtype([(name, fmt_map.get(tp, "<f4")) for tp, name in props])
    data = np.frombuffer(raw, dtype=dt, count=n_verts, offset=end_hdr + len(b"end_header\n"))
    names = set(data.dtype.names or ())
    if not {"x", "y", "z"}.issubset(names):
        return None
    pos = np.stack([data["x"], data["y"], data["z"]], axis=-1).astype(np.float32)
    if {"scale_0", "scale_1", "scale_2"}.issubset(names):
        scales = np.exp(np.stack([data["scale_0"], data["scale_1"], data["scale_2"]], axis=-1)).astype(np.float32)
    else:
        scales = np.full((n_verts, 3), 0.05, dtype=np.float32)
    if {"rot_0", "rot_1", "rot_2", "rot_3"}.issubset(names):
        rots = np.stack([data["rot_0"], data["rot_1"], data["rot_2"], data["rot_3"]], axis=-1).astype(np.float32)
        rots /= np.maximum(np.linalg.norm(rots, axis=1, keepdims=True), 1e-8)
    else:
        rots = np.tile(np.array([[1.0, 0.0, 0.0, 0.0]], dtype=np.float32), (n_verts, 1))
    if {"f_dc_0", "f_dc_1", "f_dc_2"}.issubset(names):
        dc = np.stack([data["f_dc_0"], data["f_dc_1"], data["f_dc_2"]], axis=-1).astype(np.float32)
        cols = np.clip(0.5 + SH_C0 * dc, 0.0, 1.0)
    else:
        cols = np.full((n_verts, 3), 0.7, dtype=np.float32)
    if "opacity" in names:
        op = (1.0 / (1.0 + np.exp(-np.clip(data["opacity"].astype(np.float64), -20.0, 20.0)))).astype(np.float32)
    else:
        op = np.full(n_verts, 0.85, dtype=np.float32)
    return GaussianCloud(positions_zup=pos, scales=scales, rotations_wxyz=rots, colors_rgb=cols, opacities=op)


def run_gpu_3dgs_training_if_available(
    backend: str,
    aligned_transforms_path: Path,
    colmap_dir: Path,
    work_dir: Path,
    max_splats: int = 350_000,
    iterations: int = 20_000,
) -> Optional[GaussianCloud]:
    """
    Colab A100 GPU training orchestrator for Path 2 (Nerfstudio `splatfacto` or `gsplat` v1.x MCMC).
    Returns trained GaussianCloud in Floor2LocalMetric Z-Up when GPU + trainer are present, else None.
    """
    try:
        import torch  # type: ignore

        has_cuda = bool(torch.cuda.is_available())
    except Exception:
        has_cuda = False

    if not has_cuda or backend == "depth_lift":
        return None

    # Option A: Nerfstudio `ns-train splatfacto` + `ns-export gaussian-splat`
    if backend in ("auto", "splatfacto") and shutil.which("ns-train") and shutil.which("ns-export"):
        ns_out = work_dir / "ns_splatfacto"
        cmd = [
            "ns-train",
            "splatfacto",
            "--data",
            str(aligned_transforms_path.parent),
            "--output-dir",
            str(ns_out),
            "--max-num-iterations",
            str(iterations),
            "--pipeline.model.cull-alpha-thresh",
            "0.05",
            "--pipeline.model.use-bilateral-grid",
            "True",
            "--viewer.quit-on-train-completion",
            "True",
        ]
        print(f"[Path 2 GPU] Running Nerfstudio splatfacto: {' '.join(cmd)}")
        res = subprocess.run(cmd, check=False)
        if res.returncode == 0:
            cfgs = sorted(ns_out.rglob("config.yml"))
            if cfgs:
                exp_dir = work_dir / "ns_splat_export"
                subprocess.run(
                    ["ns-export", "gaussian-splat", "--load-config", str(cfgs[-1]), "--output-dir", str(exp_dir)],
                    check=False,
                )
                plys = sorted(exp_dir.rglob("*.ply"))
                if plys:
                    cloud = load_ply_gaussians(plys[-1])
                    if cloud is not None:
                        return prune_and_cap_gaussians(cloud, max_splats=max_splats)

    # Option B: `gsplat` MCMC trainer script if installed in Colab environment
    if backend in ("auto", "gsplat"):
        try:
            import gsplat  # type: ignore

            trainer = Path(gsplat.__file__).resolve().parent.parent / "examples" / "simple_trainer.py"
            if trainer.is_file():
                gs_out = work_dir / "gsplat_mcmc"
                cmd = [
                    sys.executable,
                    str(trainer),
                    "mcmc",
                    "--data_dir",
                    str(colmap_dir.parent.parent),
                    "--result_dir",
                    str(gs_out),
                    "--max_steps",
                    str(iterations),
                    "--strategy.cap-max",
                    str(max_splats),
                    "--with_ut",
                    "--use_bilateral_grid",
                    "--save_ply",
                ]
                print(f"[Path 2 GPU] Running gsplat MCMC: {' '.join(cmd)}")
                res = subprocess.run(cmd, check=False)
                if res.returncode == 0:
                    plys = sorted(gs_out.rglob("*.ply"))
                    if plys:
                        cloud = load_ply_gaussians(plys[-1])
                        if cloud is not None:
                            return prune_and_cap_gaussians(cloud, max_splats=max_splats)
        except Exception:
            pass

    return None


# =============================================================================
# 7. End-to-End Pipeline Runner & Manifest Generator
# =============================================================================


def build_scan_manifest(
    chunk_id: str,
    meta: Floor2VenueMeta,
    sim3_zup: Sim3Transform,
    glb_info: Optional[Dict[str, Any]],
    splat_info: Optional[Dict[str, Any]],
    spz_info: Optional[Dict[str, Any]],
) -> Dict[str, Any]:
    """Emit `floor2_scan_manifest.json` matching programmatic_3d_floor2_spec.md §3.3."""
    if glb_info is not None:
        bmin = glb_info["bbox_floor2_zup_min"]
        bmax = glb_info["bbox_floor2_zup_max"]
        aabb_local = [round(bmin[0], 3), round(bmin[1], 3), round(bmin[2], 3), round(bmax[0], 3), round(bmax[1], 3), round(bmax[2], 3)]
    else:
        aabb_local = [*meta.bbox_local[:2], -0.5, *meta.bbox_local[2:], 5.5]

    formats: Dict[str, Any] = {}
    if spz_info is not None:
        formats["spz"] = {
            "url": f"/static/map3d/floor2/{Path(spz_info['path']).name}",
            "bytes": spz_info["bytes"],
            "splatCount": spz_info["splatCount"],
            "shDegree": spz_info["shDegree"],
            "sha256": spz_info["sha256"],
        }
    if splat_info is not None:
        formats["splat"] = {
            "url": f"/static/map3d/floor2/{Path(splat_info['path']).name}",
            "bytes": splat_info["bytes"],
            "splatCount": splat_info["splatCount"],
            "sha256": splat_info["sha256"],
        }
    if glb_info is not None:
        formats["glb"] = {
            "url": f"/static/map3d/floor2/{Path(glb_info['path']).name}",
            "bytes": glb_info["bytes"],
            "vertices": glb_info["vertices"],
            "triangles": glb_info["triangles"],
            "compression": glb_info["compression"],
            "sha256": glb_info["sha256"],
        }

    return {
        "schemaVersion": "1.0",
        "venue": "sirius-biotech-2027",
        "floor": 2,
        "coordFrame": "Floor2LocalMetric_RightHanded_ZUp",
        "gltfAxisMap": {"gx": "lx", "gy": "lz", "gz": "-ly"},
        "originPlanAbs": [meta.center[0], meta.center[1], meta.elev_m],
        "northHeadingRad": meta.north_heading_rad,
        "revision": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "chunks": [
            {
                "chunkId": chunk_id,
                "label": "Sirius.Biotech Floor 2 S24 Ultra Reconstruction",
                "aabbLocal": aabb_local,
                "featherMarginM": 1.5,
                "captureDevice": "Samsung Galaxy S24 Ultra",
                "registrationRmseM": round(sim3_zup.rmse_m, 5),
                "registrationHorizRmseM": round(sim3_zup.horiz_rmse_m, 5),
                "registrationVertRmseM": round(sim3_zup.vert_rmse_m, 5),
                "gcpCount": sim3_zup.inlier_count,
                "formats": formats,
                "deltaTransformLocal4x4": [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
                "suppressProgrammaticLayers": ["walls", "booths", "floor_tiles", "service_islands"],
            }
        ],
    }


def _ensure_dir_symlink(link_path: Path, target: Path) -> None:
    """Idempotently create a directory symlink (falls back to copy if symlinks are unsupported)."""
    if link_path.is_symlink():
        try:
            if Path(os.readlink(link_path)) == target:
                return
        except OSError:
            pass
        link_path.unlink()
    elif link_path.exists():
        return
    try:
        link_path.symlink_to(target, target_is_directory=True)
    except OSError:
        resolved = target if target.is_absolute() else (link_path.parent / target).resolve()
        if resolved.is_dir():
            shutil.copytree(resolved, link_path, dirs_exist_ok=True)


def run_pipeline(
    session_dir: Path,
    out_dir: Path,
    meta_json: Optional[Path] = None,
    floor2_bin: Optional[Path] = None,
    paths: str = "both",
    gravity_locked: bool = False,
    mesh_backend: str = "tsdf",
    gs_backend: str = "auto",
    voxel_size_m: float = 0.12,
    atlas_size: int = 1024,
    max_tris: int = 80_000,
    max_splats: int = 350_000,
    min_depth_conf: int = 160,
    min_depth_m: float = 0.5,
    max_depth_m: float = 5.0,
    chunk_id: str = "floor2_scanned_3d",
) -> Dict[str, Any]:
    """Execute complete S24 Ultra -> Floor-2 3D reconstruction pipeline."""
    t0 = time.perf_counter()
    out_dir.mkdir(parents=True, exist_ok=True)
    meta = load_meta_json(meta_json)
    _ = load_floor2_bin(floor2_bin)  # Verified CAD bundle when provided

    transforms_path = session_dir / "transforms.json"
    align_path = session_dir / "floor2_align.json"
    if not transforms_path.is_file():
        raise FileNotFoundError(f"Missing transforms.json in {session_dir}")
    if not align_path.is_file():
        raise FileNotFoundError(f"Missing floor2_align.json in {session_dir}")

    # Stage 1: Parse session & solve exact Umeyama / Sim(3) Floor-2 alignment
    frames_all, tf_raw = parse_transforms_json(transforms_path)
    frames = filter_frames_qc(frames_all)
    sim3_zup, align_raw = parse_floor2_align(align_path, meta=meta, gravity_locked=gravity_locked)
    # Guard against double-transforming transforms.json that was pre-aligned by ColmapSessionExporter.kt
    # without per-frame raw `arcore_pose` fields!
    tf_already_zup = (
        (bool(tf_raw.get("aligned_to_floor2", False)) or str(tf_raw.get("coordinate_frame", "")).lower().startswith("floor2"))
        and not bool(tf_raw.get("_recovered_raw_arcore_poses", False))
    )
    pose_transform_zup = (
        Sim3Transform(
            scale=1.0,
            R=np.eye(3, dtype=np.float64),
            t=np.zeros(3, dtype=np.float64),
            mode="already_aligned_floor2_zup",
            rmse_m=sim3_zup.rmse_m,
            horiz_rmse_m=sim3_zup.horiz_rmse_m,
            vert_rmse_m=sim3_zup.vert_rmse_m,
            loo_rmse_m=sim3_zup.loo_rmse_m,
            inlier_count=sim3_zup.inlier_count,
            total_gcps=sim3_zup.total_gcps,
            source_frame="Floor2LocalMetric_ZUp",
            target_frame="Floor2LocalMetric_ZUp",
        )
        if tf_already_zup
        else sim3_zup
    )
    sim3_yup = sim3_zup.to_gltf_yup()
    pose_transform_yup = pose_transform_zup.to_gltf_yup()

    det_r = float(np.linalg.det(sim3_zup.R))
    det_m = float(np.linalg.det(M_ZUP_TO_GLTF_YUP[:3, :3]))
    gates = {
        "det_R_unit": abs(det_r - 1.0) < 1e-6,
        "det_M_ZtoY_unit": abs(det_m - 1.0) < 1e-6,
        "horiz_rmse_le_8cm": sim3_zup.horiz_rmse_m <= PUBLISH_GCP_HORIZ_RMSE_M,
        "vert_rmse_le_3cm": sim3_zup.vert_rmse_m <= PUBLISH_GCP_VERT_RMSE_M,
        "strict_sota_5cm": sim3_zup.rmse_m <= STRICT_GCP_RMSE_M,
        "scale_sane": 0.85 <= sim3_zup.scale <= 1.15,
    }

    aligned_dir = out_dir / "aligned_session"
    aligned_dir.mkdir(parents=True, exist_ok=True)
    # Symlink raw session media dirs into aligned_session/ so Nerfstudio (`--data aligned_session`)
    # and gsplat (`--data_dir aligned_session`, expecting `sparse/0` + `images/`) find all assets.
    for sub in ("frames", "depth", "conf"):
        src_sub = (session_dir / sub).resolve()
        if src_sub.is_dir():
            _ensure_dir_symlink(aligned_dir / sub, src_sub)
    if (aligned_dir / "frames").exists():
        _ensure_dir_symlink(aligned_dir / "images", Path("frames"))
    elif (session_dir / "images").is_dir():
        _ensure_dir_symlink(aligned_dir / "images", (session_dir / "images").resolve())

    aligned_ns_transforms = write_nerfstudio_transforms(
        aligned_dir / "transforms.json",
        frames,
        pose_transform_zup,
        extra_meta={"originPlanAbs": [meta.center[0], meta.center[1], meta.elev_m], "floor": 2},
    )
    aligned_ns_zup = write_nerfstudio_transforms(
        aligned_dir / "transforms_floor2_zup.json",
        frames,
        pose_transform_zup,
        extra_meta={"originPlanAbs": [meta.center[0], meta.center[1], meta.elev_m], "floor": 2},
    )
    aligned_ns_yup = write_nerfstudio_transforms(
        aligned_dir / "transforms_gltf_yup.json",
        frames,
        pose_transform_yup,
        extra_meta={"originPlanAbs": [meta.center[0], meta.center[1], meta.elev_m], "floor": 2},
    )

    # Stage 2: Path 1 (Mobile-First Depth-Fused TSDF / 2DGS / SuGaR -> Textured GLB < 15 MB)
    mesh: Optional[MeshData] = None
    dense_pts = np.zeros((0, 3), dtype=np.float32)
    dense_rgb = np.zeros((0, 3), dtype=np.uint8)
    glb_info: Optional[Dict[str, Any]] = None

    colmap_dir = write_colmap_text_model(aligned_dir / "sparse" / "0", frames, pose_transform_zup)

    if paths in ("both", "mesh", "path1"):
        gpu_ply = run_gpu_mesh_backend_if_available(mesh_backend, aligned_ns_transforms, colmap_dir, out_dir / "work")
        if gpu_ply is not None:
            mesh = load_mesh_from_ply_open3d(gpu_ply, max_tris=max_tris)
        if mesh is None:
            o3d_res = fuse_depth_tsdf_open3d_if_available(
                session_dir=session_dir,
                frames=frames,
                sim3_zup=pose_transform_zup,
                voxel_size_m=voxel_size_m,
                min_conf=min_depth_conf,
                min_depth_m=min_depth_m,
                max_depth_m=max_depth_m,
                max_tris=max_tris,
            )
            if o3d_res is not None:
                mesh, dense_pts, dense_rgb = o3d_res
            else:
                mesh, dense_pts, dense_rgb = fuse_depth_tsdf_numpy(
                    session_dir=session_dir,
                    frames=frames,
                    sim3_zup=pose_transform_zup,
                    voxel_size_m=voxel_size_m,
                    min_conf=min_depth_conf,
                    min_depth_m=min_depth_m,
                    max_depth_m=max_depth_m,
                    clamp_floor_z=True,
                )
        mesh = decimate_mesh_vertex_clustering(mesh, max_tris=max_tris)
        mesh = unwrap_and_bake_texture_atlas(mesh, atlas_size=atlas_size)
        glb_info = export_glb_v2(
            mesh,
            out_dir / "floor2_scanned_3d.glb",
            meta_extras={
                "venue": "sirius-biotech-2027",
                "floor": 2,
                "coordFrame": "glTF_2.0_YUp",
                "gltfAxisMap": {"gx": "lx", "gy": "lz", "gz": "-ly"},
                "originPlanAbs": [meta.center[0], meta.center[1], meta.elev_m],
                "alignmentRmseM": round(sim3_zup.rmse_m, 5),
            },
        )
        # Re-write COLMAP sparse points with subsampled metric points for downstream 3DGS initialization
        if len(dense_pts) > 0:
            stride = max(1, len(dense_pts) // 2500)
            write_colmap_text_model(
                colmap_dir,
                frames,
                pose_transform_zup,
                sparse_pts_zup=dense_pts[::stride],
                sparse_rgb=dense_rgb[::stride],
            )

    # Stage 3: Path 2 (Photoreal 3DGS -> pruned & quantized .splat + Niantic .spz < 20 MB)
    splat_info: Optional[Dict[str, Any]] = None
    spz_info: Optional[Dict[str, Any]] = None
    if paths in ("both", "3dgs", "path2"):
        cloud = run_gpu_3dgs_training_if_available(
            backend=gs_backend,
            aligned_transforms_path=aligned_ns_transforms,
            colmap_dir=colmap_dir,
            work_dir=out_dir / "work",
            max_splats=max_splats,
        )
        if cloud is None:
            if len(dense_pts) == 0:
                pts_l, col_l = [], []
                for fr in frames:
                    rgb, dm, _ = load_depth_and_confidence(
                        session_dir, fr, depth_scale_sim3=pose_transform_zup.scale, min_conf=min_depth_conf, min_depth_m=min_depth_m, max_depth_m=max_depth_m
                    )
                    if dm is not None:
                        p_i, c_i = backproject_depth_to_zup(rgb, dm, fr.intrinsics, pose_transform_zup.transform_c2w_pose(fr.c2w), stride=2)
                        if len(p_i) > 0:
                            pts_l.append(p_i)
                            col_l.append(c_i)
                dense_pts = np.concatenate(pts_l, axis=0)
                dense_rgb = np.concatenate(col_l, axis=0)
            cloud = lift_depth_to_gaussians(
                dense_pts,
                dense_rgb,
                mesh_hint=mesh,
                voxel_size_m=max(0.05, voxel_size_m * 0.75),
                max_splats=max_splats,
            )

        splat_info = export_splat_binary(cloud, out_dir / "floor2_scanned_3d.splat", max_bytes=MAX_SPLAT_BYTES)
        spz_info = export_spz_v2(cloud, out_dir / "floor2_scanned_3d.spz", max_bytes=MAX_SPLAT_BYTES)

    manifest = build_scan_manifest(chunk_id, meta, sim3_zup, glb_info, splat_info, spz_info)
    manifest_path = out_dir / "floor2_scan_manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")

    report = {
        "elapsed_sec": round(time.perf_counter() - t0, 3),
        "frames_total": len(frames_all),
        "frames_after_qc": len(frames),
        "alignment_zup": sim3_zup.to_dict(),
        "alignment_gltf_yup": sim3_yup.to_dict(),
        "gates": gates,
        "aligned_transforms": str(aligned_ns_transforms),
        "aligned_transforms_zup": str(aligned_ns_zup),
        "aligned_transforms_yup": str(aligned_ns_yup),
        "colmap_dir": str(colmap_dir),
        "path1_glb": glb_info,
        "path2_splat": splat_info,
        "path2_spz": spz_info,
        "manifest": str(manifest_path),
    }
    (out_dir / "alignment_report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    return report


# =============================================================================
# 8. Synthetic Zero-GPU End-to-End Self-Test (`--synthetic-self-test`)
# =============================================================================


def _raycast_box_room_zup(
    c2w_zup: np.ndarray,
    intr: CameraIntrinsics,
    room_bounds: Tuple[float, float, float, float, float, float],
    pillar_bounds: Tuple[float, float, float, float, float, float],
    max_range: float = 12.0,
) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
    """
    Exact analytic raycaster for a realistic Sirius Floor-2 gallery segment in Floor2LocalMetric Z-Up:
      - Floor at z = z_min (= 0.0 m), ceiling at z = z_max (= 3.8 m)
      - East/West/North/South gallery walls + central exhibition booth/pillar block
      - Returns (rgb uint8 HxWx3, depth_m float32 HxW, conf uint8 HxW).
    """
    h, w = intr.h, intr.w
    xs, ys = np.meshgrid(np.arange(w, dtype=np.float64) + 0.5, np.arange(h, dtype=np.float64) + 0.5)
    # OpenCV -> OpenGL camera ray direction (unit Z depth corresponds to z_cv = 1)
    dx_cam = (xs - intr.cx) / intr.fl_x
    dy_cam = -(ys - intr.cy) / intr.fl_y
    dz_cam = -np.ones_like(dx_cam)
    dirs_cam = np.stack([dx_cam, dy_cam, dz_cam], axis=-1)  # z_cv == 1 along this unnormalized ray!

    R = c2w_zup[:3, :3]
    o = c2w_zup[:3, 3]
    dirs_w = dirs_cam @ R.T  # (H, W, 3)

    xmin, xmax, ymin, ymax, zmin, zmax = room_bounds
    t_best = np.full((h, w), max_range, dtype=np.float64)
    hit_id = np.zeros((h, w), dtype=np.int32)  # 1:floor, 2:ceil, 3:west, 4:east, 5:south, 6:north, 7:pillar

    # Intersect interior planes of room box
    planes = [
        (2, zmin, 1),
        (2, zmax, 2),
        (0, xmin, 3),
        (0, xmax, 4),
        (1, ymin, 5),
        (1, ymax, 6),
    ]
    for axis, val, pid in planes:
        d_ax = dirs_w[..., axis]
        valid_dir = np.abs(d_ax) > 1e-8
        t = np.where(valid_dir, (val - o[axis]) / np.where(valid_dir, d_ax, 1.0), max_range)
        pts = o[None, None, :] + t[..., None] * dirs_w
        eps = 1e-3
        inside = (
            (t > 0.15)
            & (t < t_best)
            & (pts[..., 0] >= xmin - eps) & (pts[..., 0] <= xmax + eps)
            & (pts[..., 1] >= ymin - eps) & (pts[..., 1] <= ymax + eps)
            & (pts[..., 2] >= zmin - eps) & (pts[..., 2] <= zmax + eps)
        )
        t_best = np.where(inside, t, t_best)
        hit_id = np.where(inside, pid, hit_id)

    # Intersect exterior AABB of exhibition booth / pillar
    px0, px1, py0, py1, pz0, pz1 = pillar_bounds
    inv_d = np.where(np.abs(dirs_w) > 1e-8, 1.0 / np.where(np.abs(dirs_w) > 1e-8, dirs_w, 1.0), 1e9)
    t0s = (np.array([px0, py0, pz0]) - o) * inv_d
    t1s = (np.array([px1, py1, pz1]) - o) * inv_d
    tmin = np.max(np.minimum(t0s, t1s), axis=-1)
    tmax = np.min(np.maximum(t0s, t1s), axis=-1)
    hit_p = (tmax >= np.maximum(tmin, 0.15)) & (tmin > 0.15) & (tmin < t_best)
    t_best = np.where(hit_p, tmin, t_best)
    hit_id = np.where(hit_p, 7, hit_id)

    # Note: because dirs_cam has dz_cam == -1 (z_cv == 1), parameter `t` IS exact pinhole z-depth!
    depth_m = np.where(hit_id > 0, t_best, 0.0).astype(np.float32)
    pts_hit = o[None, None, :] + t_best[..., None] * dirs_w

    # Procedural Sirius.Biotech architectural coloring (teal booths, mint walls, stone floor tiles)
    rgb = np.zeros((h, w, 3), dtype=np.uint8)
    # Floor: light tiled stone (#F4FAFA) with 1 m grid lines
    tile_grid = ((np.abs(np.mod(pts_hit[..., 0] + 0.03, 1.0) - 0.03) < 0.03) | (np.abs(np.mod(pts_hit[..., 1] + 0.03, 1.0) - 0.03) < 0.03))
    floor_col = np.where(tile_grid[..., None], np.array([196, 218, 218], dtype=np.uint8), np.array([242, 249, 249], dtype=np.uint8))
    rgb = np.where((hit_id == 1)[..., None], floor_col, rgb)
    # Ceiling: soft off-white
    rgb = np.where((hit_id == 2)[..., None], np.array([232, 238, 244], dtype=np.uint8), rgb)
    # Walls: pale architectural slate/mint with teal header stripe at z in [2.4, 2.8]
    stripe = (pts_hit[..., 2] >= 2.35) & (pts_hit[..., 2] <= 2.75)
    wall_col = np.where(stripe[..., None], np.array([15, 157, 138], dtype=np.uint8), np.array([185, 205, 216], dtype=np.uint8))
    rgb = np.where(((hit_id >= 3) & (hit_id <= 6))[..., None], wall_col, rgb)
    # Booth/pillar: crisp Sirius Biotech white body + bright teal fascia
    booth_fascia = pts_hit[..., 2] >= 2.20
    booth_col = np.where(booth_fascia[..., None], np.array([15, 157, 138], dtype=np.uint8), np.array([250, 252, 252], dtype=np.uint8))
    rgb = np.where((hit_id == 7)[..., None], booth_col, rgb)

    conf = np.where(hit_id > 0, 235, 0).astype(np.uint8)
    return rgb, depth_m, conf


def run_synthetic_self_test(out_dir: Optional[Path] = None) -> None:
    """
    Zero-GPU end-to-end validation of:
      1. Canonical coordinate transforms (`det(M_{Z->Y}) == +1`, round-trip `< 1e-9 m`)
      2. Exact Umeyama 7-DOF & Gravity-Locked 4-DOF Sim(3) with RANSAC outlier rejection & LOO-CV
      3. Nerfstudio `transforms.json` + COLMAP text model round-trip pose accuracy (`< 1e-6 m`)
      4. Depth confidence gating (rejecting injected low-confidence glass/floor specular outliers)
      5. Path 1: Depth-fused metric TSDF -> UV atlas baking -> decimation -> binary glTF 2.0 `.glb` (<15 MB) + read-back verification
      6. Path 2: Depth-lifted 3DGS -> pruning -> quantization -> `.splat` & Niantic `.spz` (<20 MB) + read-back verification
      7. `floor2_scan_manifest.json` schema & SHA-256 verification.
    """
    print("=" * 76)
    print("Sirius.Biotech 2027 — S24-PIPELINE Synthetic Self-Test (Zero-GPU)")
    print("=" * 76)

    # 1. Verify exact coordinate invariants
    det_zy = float(np.linalg.det(M_ZUP_TO_GLTF_YUP[:3, :3]))
    assert abs(det_zy - 1.0) < 1e-12, f"det(M_Z->Y) must be +1, got {det_zy}"
    test_pts = np.array([[-71.45, 93.25, 0.0], [123.55, 98.05, 4.2], [-51.95, 2.65, 1.5]], dtype=np.float64)
    rt_err = float(np.max(np.abs(gltf_yup_to_zup(zup_to_gltf_yup(test_pts)) - test_pts)))
    assert rt_err < 1e-12, f"Z-Up <-> glTF Y-Up round-trip error {rt_err}"
    # Verify quaternion matches M_ZUP_TO_GLTF_YUP
    R_q = quat_wxyz_to_rotmat(Q_ZUP_TO_GLTF_YUP_WXYZ)
    assert float(np.max(np.abs(R_q - M_ZUP_TO_GLTF_YUP[:3, :3]))) < 1e-12
    # Verify nav2.u16 grid mapping at Floor-2 origin (lx=0, ly=0) -> ax=200, ay=110
    r0, c0 = local_to_nav_grid(0.0, 0.0)
    assert (r0, c0) == (int(math.floor((480.0 - 110.0) / DEFAULT_NAV_GRID["res"])), int(math.floor((200.0 - (-150.0)) / DEFAULT_NAV_GRID["res"])))
    print("[PASS 1/7] Coordinate frame invariants (det(M_Z->Y)=+1.0, quat exact, NavGrid exact)")

    tmp_ctx = tempfile.TemporaryDirectory(prefix="s24_pipeline_selftest_") if out_dir is None else None
    root = Path(tmp_ctx.name) if tmp_ctx is not None else out_dir
    assert root is not None
    try:
        sess_dir = root / "synthetic_s24_session"
        res_dir = root / "pipeline_out"
        (sess_dir / "frames").mkdir(parents=True, exist_ok=True)
        (sess_dir / "depth").mkdir(parents=True, exist_ok=True)
        (sess_dir / "conf").mkdir(parents=True, exist_ok=True)

        # Synthetic gallery bay in real Floor-2 Main Exhibition Gallery (near Booths 12-14)
        # Floor2LocalMetric Z-Up: lx in [-72.0, -64.0], ly in [68.0, 76.0], lz in [0.0, 3.6]
        room_bounds = (-72.0, -64.0, 68.0, 76.0, 0.0, 3.6)
        pillar_bounds = (-69.0, -67.0, 71.0, 73.0, 0.0, 2.6)

        # Ground-truth ARCore Y-Up -> Floor2LocalMetric Z-Up Sim(3):
        # True scale drift 1.037 (+3.7% VIO scale drift), yaw = +34.5 deg, plus small 1.2 deg pitch/roll tilt
        s_true = 1.037
        yaw = math.radians(34.5)
        pitch = math.radians(0.8)
        roll = math.radians(-0.6)
        Rz = np.array([[math.cos(yaw), -math.sin(yaw), 0], [math.sin(yaw), math.cos(yaw), 0], [0, 0, 1]], dtype=np.float64)
        Ry = np.array([[math.cos(pitch), 0, math.sin(pitch)], [0, 1, 0], [-math.sin(pitch), 0, math.cos(pitch)]], dtype=np.float64)
        Rx = np.array([[1, 0, 0], [0, math.cos(roll), -math.sin(roll)], [0, math.sin(roll), math.cos(roll)]], dtype=np.float64)
        R_true = (Rz @ Ry @ Rx) @ M_GLTF_YUP_TO_ZUP[:3, :3]  # ARCore Y-Up -> Floor2 Z-Up
        t_true = np.array([-68.0, 72.0, 0.05], dtype=np.float64)

        def floor2_to_arcore(p_zup: np.ndarray) -> np.ndarray:
            return ((p_zup - t_true) @ R_true) / s_true

        # 8 Ground Control Points (7 clean with 4 mm realistic noise + 1 gross 1.8 m outlier to verify RANSAC!)
        rng = np.random.default_rng(42)
        gcps_floor2 = np.array(
            [
                [-72.0, 68.0, 0.0],
                [-64.0, 68.0, 0.0],
                [-64.0, 76.0, 0.0],
                [-72.0, 76.0, 0.0],
                [-69.0, 71.0, 2.6],
                [-67.0, 73.0, 2.6],
                [-72.0, 72.0, 1.5],
                [-64.0, 72.0, 1.5],  # will receive a 1.8 m outlier in ARCore space
            ],
            dtype=np.float64,
        )
        gcps_arcore = floor2_to_arcore(gcps_floor2) + rng.normal(0.0, 0.003, size=gcps_floor2.shape)
        gcps_arcore[7] += np.array([1.4, -0.8, 0.9])  # gross outlier

        align_json = {
            "schema_version": "1.0",
            "venue": "sirius-biotech-2027",
            "floor": 2,
            "source_frame": "arcore_yup",
            "meta_origin": [DEFAULT_META_CENTER[0], DEFAULT_META_CENTER[1], DEFAULT_FLOOR2_ELEV_M],
            "gcps": [
                {
                    "id": f"tag_{i:02d}",
                    "arcore_xyz": gcps_arcore[i].tolist(),
                    "floor2_local_xyz": gcps_floor2[i].tolist(),
                }
                for i in range(len(gcps_floor2))
            ],
        }
        (sess_dir / "floor2_align.json").write_text(json.dumps(align_json, indent=2), encoding="utf-8")

        # Synthesize 12 keyframes orbiting around the central booth inside the gallery bay
        intr = CameraIntrinsics(w=160, h=120, fl_x=110.0, fl_y=110.0, cx=80.0, cy=60.0, camera_model="OPENCV")
        transforms_frames: List[Dict[str, Any]] = []
        n_views = 12
        center_xy = np.array([-68.0, 72.0], dtype=np.float64)
        for k in range(n_views):
            ang = 2.0 * math.pi * (k / n_views)
            cam_pos_zup = np.array([center_xy[0] + 2.85 * math.cos(ang), center_xy[1] + 2.85 * math.sin(ang), 1.48], dtype=np.float64)
            # Look slightly inward & outward alternating so both booth & walls are well observed
            target_zup = np.array([center_xy[0], center_xy[1], 1.25 if (k % 2 == 0) else 1.55], dtype=np.float64)
            if k % 3 == 2:
                # Look outward toward surrounding gallery walls
                target_zup = cam_pos_zup + np.array([math.cos(ang), math.sin(ang), -0.15]) * 2.5

            fwd = target_zup - cam_pos_zup
            fwd /= np.linalg.norm(fwd)
            up_ref = np.array([0.0, 0.0, 1.0])
            right = np.cross(fwd, up_ref)
            right /= np.linalg.norm(right)
            up = np.cross(right, fwd)
            # OpenGL c2w columns: [+X=right, +Y=up, -Z=fwd => +Z=-fwd]
            c2w_zup = np.eye(4, dtype=np.float64)
            c2w_zup[:3, 0] = right
            c2w_zup[:3, 1] = up
            c2w_zup[:3, 2] = -fwd
            c2w_zup[:3, 3] = cam_pos_zup

            rgb, depth_floor2_m, conf = _raycast_box_room_zup(c2w_zup, intr, room_bounds, pillar_bounds)
            # Convert true metric depth back into drifted ARCore depth (scaled by 1 / s_true)
            depth_arcore_m = depth_floor2_m / s_true
            # Inject 5% synthetic low-confidence reflective-floor/glass outlier pixels (depth = 4.9 m, conf = 40 < 160)
            outlier_mask = rng.random(depth_arcore_m.shape) < 0.05
            depth_arcore_m = np.where(outlier_mask, 4.90, depth_arcore_m)
            conf = np.where(outlier_mask, 40, conf).astype(np.uint8)
            depth_u16 = np.clip(np.round(depth_arcore_m * 1000.0), 0, 65535).astype(np.uint16)

            f_rel = f"frames/frame_{k:04d}.jpg"
            d_rel = f"depth/depth_{k:04d}.png"
            c_rel = f"conf/conf_{k:04d}.png"
            Image.fromarray(rgb).save(sess_dir / f_rel, quality=92)
            Image.fromarray(depth_u16).save(sess_dir / d_rel)
            Image.fromarray(conf).save(sess_dir / c_rel)

            # Convert Floor-2 Z-Up c2w -> ARCore Y-Up c2w
            c2w_arcore = np.eye(4, dtype=np.float64)
            c2w_arcore[:3, :3] = R_true.T @ c2w_zup[:3, :3]
            c2w_arcore[:3, 3] = floor2_to_arcore(cam_pos_zup)

            transforms_frames.append(
                {
                    "frame_id": k,
                    "file_path": f_rel,
                    "depth_file_path": d_rel,
                    "conf_file_path": c_rel,
                    "transform_matrix": c2w_arcore.tolist(),
                    "timestamp_ns": int(1_700_000_000_000_000_000 + k * 500_000_000),
                    "gyro_rad_s": 0.12 if k != 11 else 0.08,
                    "lens": "wide_23mm",
                }
            )

        transforms_json = {
            "camera_model": intr.camera_model,
            "w": intr.w,
            "h": intr.h,
            "fl_x": intr.fl_x,
            "fl_y": intr.fl_y,
            "cx": intr.cx,
            "cy": intr.cy,
            "k1": 0.0,
            "k2": 0.0,
            "p1": 0.0,
            "p2": 0.0,
            "frames": transforms_frames,
        }
        (sess_dir / "transforms.json").write_text(json.dumps(transforms_json, indent=2), encoding="utf-8")

        # Execute full pipeline end-to-end!
        meta_repo = Path(__file__).resolve().parents[2] / "composeApp" / "src" / "androidMain" / "assets" / "map" / "meta.json"
        floor2_repo = meta_repo.parent / "floor2.bin"
        report = run_pipeline(
            session_dir=sess_dir,
            out_dir=res_dir,
            meta_json=meta_repo if meta_repo.is_file() else None,
            floor2_bin=floor2_repo if floor2_repo.is_file() else None,
            paths="both",
            gravity_locked=False,
            mesh_backend="tsdf",
            gs_backend="depth_lift",
            voxel_size_m=0.14,
            atlas_size=512,
            max_tris=40_000,
            max_splats=120_000,
            min_depth_conf=160,
            min_depth_m=0.5,
            max_depth_m=6.0,
            chunk_id="gallery_booths_12_14_test",
        )

        # 2. Verify Umeyama Sim(3) accuracy + RANSAC outlier rejection
        al = report["alignment_zup"]
        scale_err = abs(al["scale"] - s_true)
        R_est = np.asarray(al["rotation_matrix_3x3"], dtype=np.float64)
        rot_err_deg = math.degrees(math.acos(np.clip((np.trace(R_est.T @ R_true) - 1.0) * 0.5, -1.0, 1.0)))
        assert al["inlier_count"] == 7 and al["total_gcps"] == 8, f"RANSAC failed to reject outlier: {al['inlier_count']}/{al['total_gcps']}"
        assert scale_err < 0.005, f"Scale error too high: {scale_err}"
        assert rot_err_deg < 0.25, f"Rotation error too high: {rot_err_deg} deg"
        assert al["rmse_m"] < 0.02 and report["gates"]["strict_sota_5cm"], f"Alignment RMSE failed: {al['rmse_m']}"
        print(
            f"[PASS 2/7] Umeyama Sim(3) + RANSAC: inliers={al['inlier_count']}/{al['total_gcps']}, "
            f"scale={al['scale']:.5f} (true {s_true}), rot_err={rot_err_deg:.3f} deg, "
            f"RMSE={al['rmse_m']*100:.2f} cm, LOO={al['loo_rmse_m']*100:.2f} cm"
        )

        # Also validate Gravity-Locked 4-DOF solver explicitly on pure-yaw GCPs
        R_gl_true = Rz @ M_GLTF_YUP_TO_ZUP[:3, :3]
        p_gl_src = ((gcps_floor2[:7] - t_true) @ R_gl_true) / s_true
        sim_gl = solve_robust_floor2_alignment(p_gl_src, gcps_floor2[:7], source_frame="arcore_yup", gravity_locked=True)
        assert abs(sim_gl.scale - s_true) < 1e-6 and sim_gl.rmse_m < 1e-6
        print(f"[PASS 3/7] Gravity-Locked 4-DOF Sim(3): scale={sim_gl.scale:.6f}, RMSE={sim_gl.rmse_m:.2e} m")

        # 4. Verify COLMAP text model round-trip parse & GPU dataset layout (Nerfstudio + gsplat)
        colmap_dir = Path(report["colmap_dir"])
        aligned_root = colmap_dir.parent.parent
        assert (aligned_root / "transforms.json").is_file(), "Missing aligned_session/transforms.json for ns-train"
        assert (aligned_root / "frames").is_dir(), "Missing aligned_session/frames symlink"
        assert (aligned_root / "depth").is_dir(), "Missing aligned_session/depth symlink"
        assert (aligned_root / "conf").is_dir(), "Missing aligned_session/conf symlink"
        assert (aligned_root / "images").is_dir(), "Missing aligned_session/images -> frames symlink"
        cams, imgs = parse_colmap_text_model(colmap_dir)
        assert len(cams) == 1 and len(imgs) == n_views
        ns_frames, _ = parse_transforms_json(aligned_root / "transforms.json")
        max_pose_diff = 0.0
        for (_, c2w_cm, _, img_name), fr_ns in zip(imgs, ns_frames):
            assert (aligned_root / "images" / img_name).is_file(), f"gsplat image missing: {aligned_root / 'images' / img_name}"
            assert (aligned_root / fr_ns.file_path).is_file(), f"ns-train frame missing: {aligned_root / fr_ns.file_path}"
            if fr_ns.depth_file_path:
                assert (aligned_root / fr_ns.depth_file_path).is_file()
            if fr_ns.conf_file_path:
                assert (aligned_root / fr_ns.conf_file_path).is_file()
            max_pose_diff = max(max_pose_diff, float(np.max(np.abs(c2w_cm - fr_ns.c2w))))
        assert max_pose_diff < 1e-5, f"COLMAP <-> Nerfstudio pose mismatch: {max_pose_diff}"
        print(f"[PASS 4/7] COLMAP <-> Nerfstudio transforms & GPU layout round-trip: max_diff={max_pose_diff:.2e}")

        # 5. Inspect & verify exported glTF 2.0 `.glb`
        glb_path = Path(report["path1_glb"]["path"])
        glb_chk = inspect_glb_v2(glb_path)
        assert glb_chk["bytes"] < MAX_GLB_BYTES
        assert glb_chk["vertices"] > 100 and glb_chk["triangles"] > 100
        assert glb_chk["embedded_texture"] is not None and glb_chk["embedded_texture"]["std_rgb"] > 5.0
        zmin_g, zmax_g = glb_chk["pos_min_zup"], glb_chk["pos_max_zup"]
        # Mesh bounds must stay tightly aligned to the true [-72..-64, 68..76, 0..3.6] gallery bay!
        assert abs(zmin_g[2] - 0.0) < 0.20, f"Floor not aligned to z=0.0: z_min={zmin_g[2]}"
        assert zmin_g[0] >= room_bounds[0] - 0.35 and zmax_g[0] <= room_bounds[1] + 0.35
        assert zmin_g[1] >= room_bounds[2] - 0.35 and zmax_g[1] <= room_bounds[3] + 0.35
        print(
            f"[PASS 5/7] Path 1 Mobile GLB 2.0: {glb_chk['bytes']/1024:.1f} KB (<15 MB), "
            f"{glb_chk['vertices']} verts, {glb_chk['triangles']} tris, "
            f"Floor2 Z-Up bbox=[{zmin_g[0]:.2f},{zmin_g[1]:.2f},{zmin_g[2]:.2f}]..[{zmax_g[0]:.2f},{zmax_g[1]:.2f},{zmax_g[2]:.2f}], "
            f"atlas={glb_chk['embedded_texture']['width']}x{glb_chk['embedded_texture']['height']}"
        )

        # 6. Inspect & verify exported `.splat` & Niantic `.spz` v2
        splat_path = Path(report["path2_splat"]["path"])
        spz_path = Path(report["path2_spz"]["path"])
        assert splat_path.stat().st_size < MAX_SPLAT_BYTES
        assert spz_path.stat().st_size < MAX_SPLAT_BYTES
        spz_chk = inspect_spz_v2(spz_path)
        assert spz_chk["splatCount"] == report["path2_splat"]["splatCount"] and spz_chk["splatCount"] > 100
        assert abs(spz_chk["mean_quat_norm"] - 1.0) < 0.03
        smin, smax = spz_chk["pos_min_zup"], spz_chk["pos_max_zup"]
        assert smin[0] >= room_bounds[0] - 0.35 and smax[0] <= room_bounds[1] + 0.35
        assert smin[1] >= room_bounds[2] - 0.35 and smax[1] <= room_bounds[3] + 0.35
        print(
            f"[PASS 6/7] Path 2 3DGS Export: {spz_chk['splatCount']} splats, "
            f".splat={splat_path.stat().st_size/1024:.1f} KB, "
            f".spz={spz_chk['bytes']/1024:.1f} KB ({report['path2_spz']['bytesPerSplat']} B/splat, <20 MB), "
            f"quat_norm={spz_chk['mean_quat_norm']:.4f}"
        )

        # 7. Verify manifest JSON & SHA-256 checksums
        manifest = json.loads(Path(report["manifest"]).read_text(encoding="utf-8"))
        chunk = manifest["chunks"][0]
        assert chunk["formats"]["glb"]["sha256"] == sha256_file(glb_path)
        assert chunk["formats"]["spz"]["sha256"] == sha256_file(spz_path)
        assert chunk["formats"]["splat"]["sha256"] == sha256_file(splat_path)
        print(f"[PASS 7/7] floor2_scan_manifest.json verified (SHA-256 intact, elapsed={report['elapsed_sec']}s)")
        print("=" * 76)
        print("ALL 7 SYNTHETIC SELF-TEST CHECKS PASSED (100% CLEAN)")
        print("=" * 76)
    finally:
        if tmp_ctx is not None:
            tmp_ctx.cleanup()


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Sirius.Biotech 2027 — S24 Ultra Floor-2 3D Reconstruction Pipeline (GLB + 3DGS .splat/.spz)"
    )
    parser.add_argument("--session-dir", type=Path, help="Exported S24 Ultra session directory (transforms.json, frames/, depth/, conf/, floor2_align.json)")
    parser.add_argument("--out-dir", type=Path, default=None, help="Output directory for floor2_scanned_3d.glb, .splat, .spz, and manifest")
    parser.add_argument("--meta-json", type=Path, default=None, help="Optional path to composeApp/.../assets/map/meta.json")
    parser.add_argument("--floor2-bin", type=Path, default=None, help="Optional path to composeApp/.../assets/map/floor2.bin")
    parser.add_argument("--paths", choices=["both", "mesh", "3dgs"], default="both", help="Run Path 1 (mesh GLB), Path 2 (3DGS), or both")
    parser.add_argument("--gravity-locked", action="store_true", help="Use gravity-locked 4-DOF Sim(3) instead of full 7-DOF Umeyama")
    parser.add_argument("--mesh-backend", choices=["tsdf", "2dgs", "sugar", "dn-splatter"], default="tsdf", help="Path 1 reconstruction engine")
    parser.add_argument("--gs-backend", choices=["auto", "splatfacto", "gsplat", "depth_lift"], default="auto", help="Path 2 3DGS trainer")
    parser.add_argument("--voxel-size-m", type=float, default=0.10, help="Metric TSDF voxel size in metres (default: 0.10)")
    parser.add_argument("--atlas-size", type=int, default=2048, help="Baked texture atlas resolution (default: 2048)")
    parser.add_argument("--max-tris", type=int, default=80_000, help="Mobile 60 FPS triangle cap (default: 80,000)")
    parser.add_argument("--max-splats", type=int, default=350_000, help="Mobile 60 FPS 3DGS primitive cap (default: 350,000)")
    parser.add_argument("--min-depth-conf", type=int, default=160, help="ARCore Raw Depth confidence gate 0..255 (default: 160)")
    parser.add_argument("--min-depth-m", type=float, default=0.5, help="Minimum trusted ARCore depth in metres")
    parser.add_argument("--max-depth-m", type=float, default=5.0, help="Maximum trusted ARCore depth in metres")
    parser.add_argument("--chunk-id", type=str, default="floor2_scanned_3d", help="Zone chunk identifier for floor2_scan_manifest.json")
    parser.add_argument("--synthetic-self-test", action="store_true", help="Run local zero-GPU end-to-end validation suite")
    args = parser.parse_args(argv)

    if args.synthetic_self_test:
        run_synthetic_self_test(out_dir=args.out_dir)
        return 0

    if args.session_dir is None:
        parser.error("Provide --session-dir <path> or --synthetic-self-test")

    out_dir = args.out_dir or (args.session_dir / "reconstructed_floor2")
    report = run_pipeline(
        session_dir=args.session_dir,
        out_dir=out_dir,
        meta_json=args.meta_json,
        floor2_bin=args.floor2_bin,
        paths=args.paths,
        gravity_locked=args.gravity_locked,
        mesh_backend=args.mesh_backend,
        gs_backend=args.gs_backend,
        voxel_size_m=args.voxel_size_m,
        atlas_size=args.atlas_size,
        max_tris=args.max_tris,
        max_splats=args.max_splats,
        min_depth_conf=args.min_depth_conf,
        min_depth_m=args.min_depth_m,
        max_depth_m=args.max_depth_m,
        chunk_id=args.chunk_id,
    )
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
