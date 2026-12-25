#!/usr/bin/env python3
"""
Nav30Min Neural Inertial Odometry (NIO) — Tiny-ResNet1D / Dilated TCN Training & Mobile Export Pipeline.

Target: Sirius.Biotech 2027 (`indoor-nav-nextgen`, Android & iOS 30+ min Wi-Fi-free navigation)
Architecture: Tiny-ResNet1D / Multi-Scale Dilated TCN (~180K params, <0.7 MB FP16, <0.5 MB INT8)

Input:
  `imu_window`: float32 tensor of shape (B, 6, 200)
    - 2.0 s window @ 100 Hz in heading-free world-gravity frame (+z = -g_hat, +y = window-start heading)
    - Channels: [ax, ay, az, gx, gy, gz] (m/s^2 and rad/s)
    - Constructed via linear interpolation (accel/gyro) + quaternion SLERP (never ZOH!)

Outputs:
  `displacement`: float32 tensor of shape (B, 2)
    - 2D horizontal displacement (dx_right, dy_forward) in meters over the full 2.0 s window in
      heading-free frame (+x = right, +y = window-start forward, +z = up); runtime running at
      0.5 s stride scales displacement and covariance by dtSec / 2.0
  `log_covariance`: float32 tensor of shape (B, 3)
    - Aleatoric uncertainty parameters (log_var_x, log_var_y, rho)
    - Full 2x2 SPD covariance:
        Sigma = [[exp(log_var_x), rho * exp(0.5*(log_var_x + log_var_y))],
                 [rho * exp(0.5*(log_var_x + log_var_y)), exp(log_var_y)]]
    - Trained with exact TLIO 2D Multivariate Gaussian Negative Log-Likelihood (NLL) + MSE loss.

Supported Training / Fine-Tuning Sources (Zero Manual Labeling):
  1. S24 Ultra Scanner Sessions (`transforms.json` frames[].transform_matrix + optional `floor2_align.json` Sim(3) + `imu_mag_baro.jsonl` 200 Hz IMU)
  2. Public RoNIN HDF5 datasets (`data.hdf5` + `info.json`)
  3. Public TLIO datasets (`imu0_resampled.npy` / `data.hdf5`)
  4. Physics-coupled synthetic pedestrian walk generator (for `--dry-run-self-test` & warmup)

Direct Mobile Exports:
  - `nio_tcn_fp32.onnx`  : BN-fused ONNX FP32 reference graph (opset 17)
  - `nio_tcn_int8.onnx`  : ONNX INT8 quantized model for Android CPU/NNAPI (<0.5 MB, <1.5 ms CPU)
  - `NioTcn.mlpackage`   : Apple CoreML MLProgram FP16/INT8 for iOS Neural Engine (<0.5 MB, <0.8 ms ANE)
  - `nio_tcn_meta.json`  : Runtime contract, coordinate conventions & benchmark manifest

Quick Usage:
  # Local end-to-end verification (synthetic walks + S24 loader round-trip + ONNX/CoreML export):
  python3 train_neural_inertial_tcn.py --dry-run-self-test

  # Full Google Colab A100 training / fine-tuning on RoNIN + TLIO + S24 Scanner sessions:
  python3 train_neural_inertial_tcn.py \\
    --s24-sessions-dir /content/s24_sessions \\
    --ronin-dir /content/ronin_train \\
    --tlio-dir /content/tlio_train \\
    --out-dir /content/nio_tcn_out \\
    --epochs 60 --mse-warmup-epochs 12 --batch-size 256 --lr 1e-3 --device cuda
"""

from __future__ import annotations

import argparse
import contextlib
import copy
import json
import math
import os
import random
import shutil
import sys
import tempfile
import time
import warnings
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple

import numpy as np

try:
    from scipy.signal import butter as _scipy_butter
    from scipy.signal import sosfiltfilt as _scipy_sosfiltfilt
    _HAS_SCIPY = True
except ImportError:
    _scipy_butter = None
    _scipy_sosfiltfilt = None
    _HAS_SCIPY = False

import torch
import torch.nn as nn
import torch.nn.functional as F
from torch.utils.data import ConcatDataset, DataLoader, Dataset

warnings.filterwarnings("ignore", category=UserWarning)

# =============================================================================
# Global Constants & Physical Conventions (Aligned with nav30min_engine_spec.md)
# =============================================================================

SAMPLE_RATE_HZ: float = 100.0
WINDOW_SAMPLES: int = 200          # 2.0 s @ 100 Hz
WINDOW_DURATION_S: float = 2.0
DEFAULT_STRIDE_SAMPLES: int = 50   # 0.5 s stride -> 2 Hz RBPF updates
GRAVITY_MPS2: float = 9.80665

LOG_VAR_MIN: float = -8.0          # sigma_min ~= 0.018 m
LOG_VAR_MAX: float = 4.0           # sigma_max ~= 7.39 m
RHO_MAX: float = 0.95              # strictly guarantees det(Sigma) > 0

INPUT_TENSOR_NAME: str = "imu_window"
OUTPUT_DISPLACEMENT_NAME: str = "displacement"
OUTPUT_LOG_COVARIANCE_NAME: str = "log_covariance"

INPUT_CHANNELS: Tuple[str, ...] = ("ax", "ay", "az", "gx", "gy", "gz")
OUTPUT_DISP_NAMES: Tuple[str, ...] = ("dx", "dy")
OUTPUT_COV_NAMES: Tuple[str, ...] = ("log_var_x", "log_var_y", "rho")


# =============================================================================
# Reproducibility & Device Helpers
# =============================================================================

def seed_everything(seed: int = 42) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)


def resolve_device(requested: str) -> torch.device:
    req = requested.lower().strip()
    if req == "auto":
        if torch.cuda.is_available():
            return torch.device("cuda")
        if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
            return torch.device("mps")
        return torch.device("cpu")
    return torch.device(req)


# =============================================================================
# Quaternion Math, Exact SLERP & Gravity-Aligned Frame Transforms (No ZOH!)
# =============================================================================

def quat_normalize(q: np.ndarray) -> np.ndarray:
    """Normalize quaternions of shape (..., 4) in xyzw convention."""
    norm = np.linalg.norm(q, axis=-1, keepdims=True)
    safe = np.where(norm > 1e-12, norm, 1.0)
    out = q / safe
    zero_mask = (norm[..., 0] <= 1e-12)
    if np.any(zero_mask):
        out = out.copy()
        out[zero_mask] = np.array([0.0, 0.0, 0.0, 1.0], dtype=q.dtype)
    return out


def quat_enforce_hemisphere(q: np.ndarray) -> np.ndarray:
    """Ensure consecutive quaternions (N, 4) lie on the same hemisphere."""
    q = quat_normalize(np.asarray(q, dtype=np.float64)).copy()
    if len(q) <= 1:
        return q
    dots = np.sum(q[:-1] * q[1:], axis=-1)
    flips = np.cumprod(np.where(dots < 0.0, -1.0, 1.0))
    q[1:] *= flips[:, None]
    return q


def quat_to_rotmat(q: np.ndarray) -> np.ndarray:
    """Convert xyzw quaternion(s) (..., 4) to 3x3 rotation matrix (..., 3, 3)."""
    q = quat_normalize(np.asarray(q, dtype=np.float64))
    x, y, z, w = q[..., 0], q[..., 1], q[..., 2], q[..., 3]
    xx, yy, zz = x * x, y * y, z * z
    xy, xz, yz = x * y, x * z, y * z
    wx, wy, wz = w * x, w * y, w * z

    R = np.empty(q.shape[:-1] + (3, 3), dtype=np.float64)
    R[..., 0, 0] = 1.0 - 2.0 * (yy + zz)
    R[..., 0, 1] = 2.0 * (xy - wz)
    R[..., 0, 2] = 2.0 * (xz + wy)
    R[..., 1, 0] = 2.0 * (xy + wz)
    R[..., 1, 1] = 1.0 - 2.0 * (xx + zz)
    R[..., 1, 2] = 2.0 * (yz - wx)
    R[..., 2, 0] = 2.0 * (xz - wy)
    R[..., 2, 1] = 2.0 * (yz + wx)
    R[..., 2, 2] = 1.0 - 2.0 * (xx + yy)
    return R


def rotmat_to_quat(R: np.ndarray) -> np.ndarray:
    """Convert single 3x3 rotation matrix to xyzw quaternion."""
    tr = R[0, 0] + R[1, 1] + R[2, 2]
    if tr > 0.0:
        s = 2.0 * math.sqrt(tr + 1.0)
        w = 0.25 * s
        x = (R[2, 1] - R[1, 2]) / s
        y = (R[0, 2] - R[2, 0]) / s
        z = (R[1, 0] - R[0, 1]) / s
    elif R[0, 0] > R[1, 1] and R[0, 0] > R[2, 2]:
        s = 2.0 * math.sqrt(max(1e-12, 1.0 + R[0, 0] - R[1, 1] - R[2, 2]))
        w = (R[2, 1] - R[1, 2]) / s
        x = 0.25 * s
        y = (R[0, 1] + R[1, 0]) / s
        z = (R[0, 2] + R[2, 0]) / s
    elif R[1, 1] > R[2, 2]:
        s = 2.0 * math.sqrt(max(1e-12, 1.0 + R[1, 1] - R[0, 0] - R[2, 2]))
        w = (R[0, 2] - R[2, 0]) / s
        x = (R[0, 1] + R[1, 0]) / s
        y = 0.25 * s
        z = (R[1, 2] + R[2, 1]) / s
    else:
        s = 2.0 * math.sqrt(max(1e-12, 1.0 + R[2, 2] - R[0, 0] - R[1, 1]))
        w = (R[1, 0] - R[0, 1]) / s
        x = (R[0, 2] + R[2, 0]) / s
        y = (R[1, 2] + R[2, 1]) / s
        z = 0.25 * s
    return quat_normalize(np.array([x, y, z, w], dtype=np.float64))


def quat_from_euler_zyx(yaw: float, pitch: float, roll: float) -> np.ndarray:
    """Build xyzw quaternion R = Rz(yaw) @ Ry(pitch) @ Rx(roll)."""
    cy, sy = math.cos(0.5 * yaw), math.sin(0.5 * yaw)
    cp, sp = math.cos(0.5 * pitch), math.sin(0.5 * pitch)
    cr, sr = math.cos(0.5 * roll), math.sin(0.5 * roll)
    w = cr * cp * cy + sr * sp * sy
    x = sr * cp * cy - cr * sp * sy
    y = cr * sp * cy + sr * cp * sy
    z = cr * cp * sy - sr * sp * cy
    return np.array([x, y, z, w], dtype=np.float64)


def slerp_quaternions(t_src: np.ndarray, q_src: np.ndarray, t_dst: np.ndarray) -> np.ndarray:
    """
    Vectorized exact Spherical Linear Interpolation (SLERP) for xyzw quaternions.
    Eliminates the 42%-77% ZOH gravity-leakage artifacts documented in mv_imu_failure_postmortem.md.
    """
    t_src = np.asarray(t_src, dtype=np.float64)
    q_src = quat_enforce_hemisphere(q_src)
    t_dst = np.asarray(t_dst, dtype=np.float64)

    if len(t_src) == 1:
        return np.repeat(q_src, len(t_dst), axis=0)

    idx = np.searchsorted(t_src, t_dst, side="right") - 1
    idx = np.clip(idx, 0, len(t_src) - 2)
    t0 = t_src[idx]
    t1 = t_src[idx + 1]
    dt = np.maximum(t1 - t0, 1e-12)
    alpha = np.clip((t_dst - t0) / dt, 0.0, 1.0)

    q0 = q_src[idx]
    q1 = q_src[idx + 1].copy()
    dot = np.sum(q0 * q1, axis=-1)
    neg = dot < 0.0
    if np.any(neg):
        q1[neg] = -q1[neg]
        dot[neg] = -dot[neg]
    dot = np.clip(dot, -1.0, 1.0)

    # Linear fallback for very small angles (< ~0.5 deg) to avoid 0/0
    small = dot > 0.99995
    theta = np.arccos(np.where(small, 0.99995, dot))
    sin_theta = np.sin(theta)
    w0 = np.where(small, 1.0 - alpha, np.sin((1.0 - alpha) * theta) / np.where(small, 1.0, sin_theta))
    w1 = np.where(small, alpha, np.sin(alpha * theta) / np.where(small, 1.0, sin_theta))
    out = w0[:, None] * q0 + w1[:, None] * q1
    return quat_normalize(out)


def interp_vector_stream(
    t_src: np.ndarray,
    v_src: np.ndarray,
    t_dst: np.ndarray,
    anti_alias_hz: Optional[float] = None,
) -> np.ndarray:
    """Linearly interpolate a (N, D) sensor stream with optional zero-phase Butterworth LPF before downsampling."""
    t_src = np.asarray(t_src, dtype=np.float64)
    v_src = np.asarray(v_src, dtype=np.float64)
    if v_src.ndim == 1:
        v_src = v_src[:, None]

    # Deduplicate non-monotonic timestamps safely
    keep = np.concatenate([[True], np.diff(t_src) > 1e-7])
    t_src = t_src[keep]
    v_src = v_src[keep]

    if anti_alias_hz is not None and len(t_src) > 24:
        med_dt = float(np.median(np.diff(t_src)))
        fs_src = 1.0 / max(med_dt, 1e-6)
        if fs_src > 2.2 * anti_alias_hz:
            if _HAS_SCIPY and _scipy_butter is not None and _scipy_sosfiltfilt is not None:
                sos = _scipy_butter(2, anti_alias_hz / (0.5 * fs_src), btype="low", output="sos")
                v_src = _scipy_sosfiltfilt(sos, v_src, axis=0)
            else:
                # Pure-NumPy zero-phase windowed-sinc FIR low-pass fallback when scipy is absent
                fc = anti_alias_hz / fs_src
                taps = 15
                k = np.arange(taps) - (taps - 1) / 2.0
                h = np.sinc(2.0 * fc * k) * np.hamming(taps)
                h = h / np.sum(h)
                pad = taps // 2
                padded = np.pad(v_src, ((pad, pad), (0, 0)), mode="edge")
                filt = np.empty_like(v_src)
                for c in range(v_src.shape[1]):
                    filt[:, c] = np.convolve(padded[:, c], h, mode="valid")
                v_src = filt

    out = np.empty((len(t_dst), v_src.shape[1]), dtype=np.float64)
    for c in range(v_src.shape[1]):
        out[:, c] = np.interp(t_dst, t_src, v_src[:, c])
    return out


def complementary_filter_quaternions(
    t_s: np.ndarray,
    accel_body: np.ndarray,
    gyro_body: np.ndarray,
    kp: float = 0.8,
) -> np.ndarray:
    """
    Lightweight 6-axis Mahony complementary filter fallback when GAME_ROTATION_VECTOR is absent.
    Returns xyzw quaternions mapping body frame -> gravity-aligned world frame (+z = up).
    """
    n = len(t_s)
    quats = np.zeros((n, 4), dtype=np.float64)
    # Initialize roll/pitch from first 0.2 s of accelerometer
    a0 = np.mean(accel_body[: max(1, min(20, n))], axis=0)
    a0_norm = np.linalg.norm(a0)
    if a0_norm > 1e-3:
        ax, ay, az = a0 / a0_norm
        roll0 = math.atan2(ay, az)
        pitch0 = math.atan2(-ax, math.sqrt(ay * ay + az * az))
    else:
        roll0, pitch0 = 0.0, 0.0
    q = quat_from_euler_zyx(0.0, pitch0, roll0)  # xyzw
    quats[0] = q

    for i in range(1, n):
        dt = float(np.clip(t_s[i] - t_s[i - 1], 1e-4, 0.1))
        R = quat_to_rotmat(q)
        # Expected gravity vector in body frame is R^T @ [0, 0, 1]
        g_est_body = R[2, :]
        a = accel_body[i]
        a_norm = float(np.linalg.norm(a))
        omega = gyro_body[i].copy()
        if 4.0 < a_norm < 18.0:
            a_unit = a / a_norm
            # Cross product drives g_est_body toward a_unit
            err = np.cross(a_unit, g_est_body)
            omega = omega + kp * err
        # Quaternion kinematics: dq = 0.5 * q ⊗ [wx, wy, wz, 0]
        wx, wy, wz = omega
        qx, qy, qz, qw = q
        dq = 0.5 * np.array([
            qw * wx + qy * wz - qz * wy,
            qw * wy - qx * wz + qz * wx,
            qw * wz + qx * wy - qy * wx,
            -qx * wx - qy * wy - qz * wz,
        ], dtype=np.float64)
        q = quat_normalize(q + dq * dt)
        quats[i] = q
    return quats


def extract_yaw_from_rotmat(R: np.ndarray) -> float:
    """
    Extract clockwise horizontal heading yaw (radians from world +Y toward +X) from
    body->world rotation matrix R. Handles portrait/horizontal/tilted carry poses
    gracefully without gimbal collapse.

    With psi_cw = atan2(fwd_w[0], fwd_w[1]):
      rot_z_3d(+psi_cw) @ fwd_w   == [0, +1, 0] (+Y forward)
      rot_z_3d(+psi_cw) @ right_w == [+1, 0, 0] (+X right)
    Matches KMP NeuralInertialOdometry.kt and MapConstrainedRBPF.kt (+Y forward, +X right, +Z up).
    """
    # Forward device axis (+y) projected to world XY; if nearly vertical, fall back to -z
    fwd_w = R[:, 1]
    horiz_norm = math.hypot(fwd_w[0], fwd_w[1])
    if horiz_norm < 0.25:
        fwd_w = -R[:, 2]
    return math.atan2(fwd_w[0], fwd_w[1])


def rot_z_2d(angle_rad: float) -> np.ndarray:
    c, s = math.cos(angle_rad), math.sin(angle_rad)
    return np.array([[c, -s], [s, c]], dtype=np.float64)


def rot_z_3d(angle_rad: float) -> np.ndarray:
    c, s = math.cos(angle_rad), math.sin(angle_rad)
    return np.array([[c, -s, 0.0], [s, c, 0.0], [0.0, 0.0, 1.0]], dtype=np.float64)


def build_gravity_aligned_windows(
    t_100hz: np.ndarray,
    accel_body: np.ndarray,
    gyro_body: np.ndarray,
    quat_world_body: np.ndarray,
    pos_world_xy: np.ndarray,
    window_samples: int = WINDOW_SAMPLES,
    stride_samples: int = DEFAULT_STRIDE_SAMPLES,
    max_speed_mps: float = 4.5,
) -> Tuple[np.ndarray, np.ndarray]:
    """
    Slice synchronized 100 Hz trajectories into (N, 6, 200) heading-free world-gravity IMU windows
    and (N, 2) target displacements (dx_right, dy_forward) in the window-start horizontal frame.

    At window start t0 with attitude R(t0) having clockwise yaw psi_cw0 = atan2(fwd_w[0], fwd_w[1]):
      R_grav_rel(t) = Rz(+psi_cw0) @ R(t)   -> maps device forward onto +Y, right onto +X, up onto +Z
      a_grav(t)     = R_grav_rel(t) @ a_body(t)
      g_grav(t)     = R_grav_rel(t) @ g_body(t)
      target_dxy    = Rz_2d(+psi_cw0) @ (pos_xy(t_end) - pos_xy(t0))
    """
    n_total = len(t_100hz)
    if n_total < window_samples:
        return np.zeros((0, 6, window_samples), dtype=np.float32), np.zeros((0, 2), dtype=np.float32)

    R_all = quat_to_rotmat(quat_world_body)  # (N, 3, 3)
    # Rotate all body IMU vectors into world gravity-aligned frame once: (N, 3)
    a_world = np.einsum("nij,nj->ni", R_all, accel_body)
    g_world = np.einsum("nij,nj->ni", R_all, gyro_body)

    windows: List[np.ndarray] = []
    targets: List[np.ndarray] = []
    expected_dt = (window_samples - 1) / SAMPLE_RATE_HZ

    for start in range(0, n_total - window_samples + 1, stride_samples):
        end = start + window_samples
        dt_span = t_100hz[end - 1] - t_100hz[start]
        if abs(dt_span - expected_dt) > 0.15:
            continue

        dxy_world = pos_world_xy[end - 1] - pos_world_xy[start]
        dist = float(np.linalg.norm(dxy_world))
        if not np.isfinite(dist) or dist > max_speed_mps * WINDOW_DURATION_S:
            continue

        # Remove absolute world heading at window start -> heading-free horizontal frame (+Y forward, +X right)
        psi_cw0 = extract_yaw_from_rotmat(R_all[start])
        Rz3 = rot_z_3d(psi_cw0)
        Rz2 = rot_z_2d(psi_cw0)

        a_loc = a_world[start:end] @ Rz3.T
        g_loc = g_world[start:end] @ Rz3.T
        if not (np.all(np.isfinite(a_loc)) and np.all(np.isfinite(g_loc))):
            continue

        win = np.concatenate([a_loc, g_loc], axis=-1).T.astype(np.float32)  # (6, 200)
        dxy_loc = (Rz2 @ dxy_world).astype(np.float32)                       # (2,) [dx_right, dy_forward]
        windows.append(win)
        targets.append(dxy_loc)

    if not windows:
        return np.zeros((0, 6, window_samples), dtype=np.float32), np.zeros((0, 2), dtype=np.float32)
    return np.stack(windows, axis=0), np.stack(targets, axis=0)


# =============================================================================
# Datasets: S24 Ultra Scanner, RoNIN, TLIO & Physics-Realistic Synthetic Walks
# =============================================================================

def _auto_time_seconds(ts: np.ndarray, unit_hint: Optional[str] = None) -> np.ndarray:
    """
    Convert nanosecond, microsecond, millisecond, or second timestamps to float64 seconds.
    Uses explicit unit_hint from JSON/HDF5 key names first; otherwise infers from median sample
    interval `diff(ts)` so Android CLOCK_BOOTTIME works identically right after boot or after weeks.
    """
    ts = np.asarray(ts, dtype=np.float64)
    if len(ts) == 0:
        return ts
    if unit_hint == "ns":
        return ts * 1e-9
    if unit_hint == "us":
        return ts * 1e-6
    if unit_hint == "ms":
        return ts * 1e-3
    if unit_hint == "s":
        return ts

    if len(ts) > 1:
        diffs = np.diff(np.sort(ts))
        pos_diffs = diffs[diffs > 0]
        if len(pos_diffs) > 0:
            med_dt = float(np.median(pos_diffs))
            if med_dt >= 1e5:     # >= 0.1 ms in ns (covers 2 Hz .. 10 kHz in nanoseconds)
                return ts * 1e-9
            if med_dt >= 5e2:     # >= 0.5 ms in us (covers 2 Hz .. 2 kHz in microseconds)
                return ts * 1e-6
            if med_dt >= 1.0:     # >= 1 ms in ms (covers 1 Hz .. 1 kHz in milliseconds)
                return ts * 1e-3
            return ts

    med = float(np.median(np.abs(ts)))
    if med > 1e14:
        return ts * 1e-9
    if med > 1e11:
        return ts * 1e-6
    return ts


_TIME_KEY_UNITS: Tuple[Tuple[str, Optional[str]], ...] = (
    ("timestamp_ns", "ns"),
    ("t_ns", "ns"),
    ("ts_ns", "ns"),
    ("timestampNs", "ns"),
    ("timestamp_us", "us"),
    ("t_us", "us"),
    ("ts_us", "us"),
    ("timestamp_ms", "ms"),
    ("t_ms", "ms"),
    ("ts_ms", "ms"),
    ("timestamp_s", "s"),
    ("t_s", "s"),
    ("timestamp", None),
    ("t", None),
)


def _extract_time_and_unit(rec: Dict[str, Any]) -> Tuple[Optional[float], Optional[str]]:
    for k, unit in _TIME_KEY_UNITS:
        if k in rec and rec[k] is not None:
            return float(rec[k]), unit
    return None, None


def _parse_pose_record(rec: Dict[str, Any]) -> Optional[Tuple[float, Optional[str], np.ndarray, Optional[np.ndarray]]]:
    """
    Flexibly parse a single 6DoF ARCore/Floor-2 pose entry from `transforms.json` or `floor2_align.json`.
    Returns (timestamp_raw, unit_hint, pos_xyz[3], quat_xyzw[4] or None).
    """
    state = str(rec.get("tracking_state", rec.get("trackingState", "TRACKING"))).upper()
    if state not in ("TRACKING", "OK", "VALID", ""):
        return None

    t_val, t_unit = _extract_time_and_unit(rec)
    if t_val is None:
        return None

    pos: Optional[np.ndarray] = None
    quat: Optional[np.ndarray] = None

    # Option A: 4x4 homogeneous pose matrix (ColmapSessionExporter writes `transform_matrix`)
    for mk in ("transform_matrix", "pose_matrix", "T_floor2_device", "T_wc", "matrix", "pose"):
        if mk in rec and isinstance(rec[mk], (list, tuple)) and len(rec[mk]) in (4, 16):
            M = np.asarray(rec[mk], dtype=np.float64).reshape(4, 4)
            pos = M[:3, 3].copy()
            R_mat = M[:3, :3].copy()
            det_r = float(np.linalg.det(R_mat))
            if det_r > 1e-9:
                s_est = det_r ** (1.0 / 3.0)
                if abs(s_est - 1.0) > 1e-3:
                    R_mat = R_mat / s_est
            quat = rotmat_to_quat(R_mat)
            break

    # Option B: explicit position vector / fields (including ColmapSessionExporter `arcore_pose`)
    if pos is None:
        for pk in ("floor2_xyz", "pos_floor2", "pos", "position", "translation", "t_xyz"):
            if pk in rec and isinstance(rec[pk], (list, tuple)) and len(rec[pk]) >= 2:
                arr = list(rec[pk])
                pos = np.array([arr[0], arr[1], arr[2] if len(arr) >= 3 else 0.0], dtype=np.float64)
                break
        if pos is None and "arcore_pose" in rec and isinstance(rec["arcore_pose"], (list, tuple)) and len(rec["arcore_pose"]) >= 3:
            ap = rec["arcore_pose"]
            pos = np.array([float(ap[0]), float(ap[1]), float(ap[2])], dtype=np.float64)
            if quat is None and len(ap) >= 7:
                quat = quat_normalize(np.array([float(ap[3]), float(ap[4]), float(ap[5]), float(ap[6])], dtype=np.float64))
        if pos is None and "floor2_xy" in rec and len(rec["floor2_xy"]) >= 2:
            xy = rec["floor2_xy"]
            pos = np.array([xy[0], xy[1], float(rec.get("z", 0.0))], dtype=np.float64)
        if pos is None and all(k in rec for k in ("x", "y")):
            pos = np.array([float(rec["x"]), float(rec["y"]), float(rec.get("z", 0.0))], dtype=np.float64)
        if pos is None and all(k in rec for k in ("tx", "ty")):
            pos = np.array([float(rec["tx"]), float(rec["ty"]), float(rec.get("tz", 0.0))], dtype=np.float64)

    if pos is None:
        return None

    # Option C: explicit quaternion
    if quat is None:
        for qk in ("quat_xyzw", "q_xyzw", "quat", "quaternion", "rotation"):
            if qk in rec and isinstance(rec[qk], (list, tuple)) and len(rec[qk]) == 4:
                quat = quat_normalize(np.asarray(rec[qk], dtype=np.float64))
                break
        if quat is None and "q_wxyz" in rec and len(rec["q_wxyz"]) == 4:
            qw, qx, qy, qz = rec["q_wxyz"]
            quat = quat_normalize(np.array([qx, qy, qz, qw], dtype=np.float64))
        if quat is None and all(k in rec for k in ("qx", "qy", "qz", "qw")):
            quat = quat_normalize(np.array([rec["qx"], rec["qy"], rec["qz"], rec["qw"]], dtype=np.float64))

    return t_val, t_unit, pos, quat


def load_s24_scanner_session(
    session_dir: Path,
    window_samples: int = WINDOW_SAMPLES,
    stride_samples: int = DEFAULT_STRIDE_SAMPLES,
) -> Tuple[np.ndarray, np.ndarray, Dict[str, Any]]:
    """
    Load a Samsung Galaxy S24 Ultra Scanner session with ZERO manual labeling:
      - `transforms.json`    : ColmapSessionExporter 6DoF keyframe poses (`frames[].transform_matrix`)
      - `floor2_align.json`  : Optional Sim(3)/SE(2) alignment (`matrix_4x4_row_major`) or legacy pose list fallback
      - `imu_mag_baro.jsonl` : 200 Hz LSM6DSV Accel/Gyro + QTI Game Rotation Vector (`s: "game_rotvec"`)

    Synchronizes CLOCK_BOOTTIME timestamps, applies anti-aliased linear interpolation (accel/gyro/pos)
    and exact SLERP (quaternions) to 100 Hz, and builds heading-free gravity-aligned (6, 200) windows.
    """
    transforms_path = session_dir / "transforms.json"
    align_path = session_dir / "floor2_align.json"
    imu_path = session_dir / "imu_mag_baro.jsonl"
    if not imu_path.exists() or (not transforms_path.exists() and not align_path.exists()):
        raise FileNotFoundError(
            f"S24 session directory {session_dir} must contain imu_mag_baro.jsonl and "
            "transforms.json (or legacy floor2_align.json with poses)"
        )

    # --- 1. Parse 6DoF ground-truth poses: prefer transforms.json, fallback to floor2_align.json ---
    transforms_data: Optional[Any] = None
    align_data: Optional[Any] = None
    if transforms_path.exists():
        with transforms_path.open("r", encoding="utf-8") as f:
            transforms_data = json.load(f)
    if align_path.exists():
        with align_path.open("r", encoding="utf-8") as f:
            align_data = json.load(f)

    # Optional global Sim(3)/SE(3) alignment transform (applied when poses are still in ARCore Y-up frame)
    sim3_R = np.eye(3, dtype=np.float64)
    sim3_t = np.zeros(3, dtype=np.float64)
    sim3_s = 1.0
    poses_already_aligned = True
    pose_list: Optional[List[Any]] = None
    pose_source = ""
    pose_file_ref = transforms_path if transforms_path.exists() else align_path

    if isinstance(transforms_data, dict):
        for key in ("frames", "poses", "aligned_poses", "keyframes", "trajectory"):
            if key in transforms_data and isinstance(transforms_data[key], list) and len(transforms_data[key]) > 0:
                pose_list = transforms_data[key]
                pose_source = "transforms.json"
                pose_file_ref = transforms_path
                break
        if pose_list is not None:
            coord_frame = str(transforms_data.get("coordinate_frame", "")).lower()
            aligned_flag = transforms_data.get("aligned_to_floor2")
            if aligned_flag is True or "z_up" in coord_frame or "floor2" in coord_frame:
                poses_already_aligned = True
            elif aligned_flag is False or "y_up" in coord_frame or "arcore" in coord_frame:
                # Apply Floor2Aligner Sim(3)/SE(2) matrix if available and aligned, else Y-up -> Z-up swap
                if isinstance(align_data, dict) and align_data.get("aligned") and "matrix_4x4_row_major" in align_data:
                    M = np.asarray(align_data["matrix_4x4_row_major"], dtype=np.float64).reshape(4, 4)
                    sim3_R = M[:3, :3]
                    sim3_t = M[:3, 3]
                    sim3_s = 1.0
                else:
                    # Pure right-handed ARCore Y-up -> Z-up: (ax, ay, az) -> (ax, -az, ay)
                    sim3_R = np.array([[1.0, 0.0, 0.0], [0.0, 0.0, -1.0], [0.0, 1.0, 0.0]], dtype=np.float64)
                    sim3_t = np.zeros(3, dtype=np.float64)
                    sim3_s = 1.0
                poses_already_aligned = False

    if pose_list is None and align_data is not None:
        pose_file_ref = align_path
        pose_source = "floor2_align.json"
        if isinstance(align_data, dict):
            if align_data.get("poses_in_arcore_frame", False) or "T_floor2_arcore" in align_data or "sim3" in align_data:
                if "T_floor2_arcore" in align_data:
                    M = np.asarray(align_data["T_floor2_arcore"], dtype=np.float64).reshape(4, 4)
                    sim3_R = M[:3, :3]
                    sim3_t = M[:3, 3]
                    sim3_s = 1.0
                    poses_already_aligned = not align_data.get("poses_in_arcore_frame", True)
                elif "sim3" in align_data and isinstance(align_data["sim3"], dict):
                    s_obj = align_data["sim3"]
                    sim3_s = float(s_obj.get("scale", 1.0))
                    if "rotation" in s_obj:
                        sim3_R = np.asarray(s_obj["rotation"], dtype=np.float64).reshape(3, 3)
                    elif "yaw_rad" in s_obj:
                        sim3_R = rot_z_3d(float(s_obj["yaw_rad"]))
                    if "translation" in s_obj:
                        t_arr = s_obj["translation"]
                        sim3_t = np.array([t_arr[0], t_arr[1], t_arr[2] if len(t_arr) > 2 else 0.0], dtype=np.float64)
                    poses_already_aligned = not align_data.get("poses_in_arcore_frame", True)
            elif align_data.get("poses_in_arcore_frame", False) and "matrix_4x4_row_major" in align_data:
                M = np.asarray(align_data["matrix_4x4_row_major"], dtype=np.float64).reshape(4, 4)
                sim3_R = M[:3, :3]
                sim3_t = M[:3, 3]
                sim3_s = 1.0
                poses_already_aligned = False

            for key in ("poses", "aligned_poses", "frames", "keyframes", "trajectory"):
                if key in align_data and isinstance(align_data[key], list):
                    pose_list = align_data[key]
                    break
        elif isinstance(align_data, list):
            pose_list = align_data

    if pose_list is None:
        raise ValueError(f"Could not locate pose list in transforms.json or {align_path}")

    pose_ts_raw: List[float] = []
    pose_t_unit: Optional[str] = None
    pose_xyz: List[np.ndarray] = []
    pose_q: List[Optional[np.ndarray]] = []
    for rec in pose_list:
        if not isinstance(rec, dict):
            continue
        parsed = _parse_pose_record(rec)
        if parsed is None:
            continue
        t_val, t_unit, p, q = parsed
        if pose_t_unit is None and t_unit is not None:
            pose_t_unit = t_unit
        if not poses_already_aligned:
            p = sim3_s * (sim3_R @ p) + sim3_t
            if q is not None:
                # Normalize scale out of sim3_R if non-unit
                det_s = float(np.linalg.det(sim3_R))
                R_orth = sim3_R / max(1e-9, det_s ** (1.0 / 3.0)) if det_s > 0.0 else np.eye(3)
                q = rotmat_to_quat(R_orth @ quat_to_rotmat(q))
        pose_ts_raw.append(t_val)
        pose_xyz.append(p)
        pose_q.append(q)

    if len(pose_ts_raw) < 10:
        raise ValueError(f"Too few valid ARCore poses ({len(pose_ts_raw)}) in {pose_file_ref}")

    pose_t = _auto_time_seconds(np.array(pose_ts_raw, dtype=np.float64), unit_hint=pose_t_unit)
    order = np.argsort(pose_t)
    pose_t = pose_t[order]
    pose_xyz_arr = np.stack(pose_xyz, axis=0)[order]
    has_pose_quat = all(q is not None for q in pose_q)
    pose_q_arr = np.stack([q for q in pose_q if q is not None], axis=0)[order] if has_pose_quat else None

    # --- 2. Parse 200 Hz IMU stream from imu_mag_baro.jsonl ---
    acc_t: List[float] = []
    acc_v: List[List[float]] = []
    gyr_t: List[float] = []
    gyr_v: List[List[float]] = []
    grv_t: List[float] = []
    grv_q: List[List[float]] = []
    acc_uncal_seen = False
    gyr_uncal_seen = False
    acc_cal_t: List[float] = []
    acc_cal_v: List[List[float]] = []
    gyr_cal_t: List[float] = []
    gyr_cal_v: List[List[float]] = []
    imu_t_unit: Optional[str] = None

    with imu_path.open("r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                ev = json.loads(line)
            except json.JSONDecodeError:
                continue
            if not isinstance(ev, dict):
                continue

            t_val, t_unit = _extract_time_and_unit(ev)
            if t_val is None:
                continue
            if imu_t_unit is None and t_unit is not None:
                imu_t_unit = t_unit

            # Format A: Unified flat sample row containing ax,ay,az,gx,gy,gz (and optional qx,qy,qz,qw)
            if all(k in ev for k in ("ax", "ay", "az", "gx", "gy", "gz")):
                acc_t.append(t_val)
                acc_v.append([float(ev["ax"]), float(ev["ay"]), float(ev["az"])])
                gyr_t.append(t_val)
                gyr_v.append([float(ev["gx"]), float(ev["gy"]), float(ev["gz"])])
                if all(k in ev for k in ("qx", "qy", "qz", "qw")):
                    grv_t.append(t_val)
                    grv_q.append([float(ev["qx"]), float(ev["qy"]), float(ev["qz"]), float(ev["qw"])])
                continue

            # Format B: Event-typed SensorEvent JSONL rows (SensorWifiCoLogger writes `"s"` + `"v"`)
            stype = str(
                ev.get("s") or ev.get("type") or ev.get("sensor") or ev.get("sensor_type") or ""
            ).lower()
            vals = ev.get("values", ev.get("v"))
            if vals is None and all(k in ev for k in ("x", "y", "z")):
                vals = [ev["x"], ev["y"], ev["z"]]
                if "w" in ev:
                    vals.append(ev["w"])
            if not isinstance(vals, (list, tuple)) or len(vals) < 3:
                continue

            if stype in ("accel_uncal", "accelerometer_uncalibrated", "acc_uncal", "35"):
                acc_uncal_seen = True
                if len(vals) >= 6:
                    # Subtract hardware bias estimate vals[3:6] for calibrated zero-offset accel
                    acc_v.append([float(vals[0] - vals[3]), float(vals[1] - vals[4]), float(vals[2] - vals[5])])
                else:
                    acc_v.append([float(vals[0]), float(vals[1]), float(vals[2])])
                acc_t.append(t_val)
            elif stype in ("accel", "accelerometer", "acc", "1"):
                acc_cal_t.append(t_val)
                acc_cal_v.append([float(vals[0]), float(vals[1]), float(vals[2])])
            elif stype in ("gyro_uncal", "gyroscope_uncalibrated", "gyr_uncal", "16"):
                gyr_uncal_seen = True
                if len(vals) >= 6:
                    gyr_v.append([float(vals[0] - vals[3]), float(vals[1] - vals[4]), float(vals[2] - vals[5])])
                else:
                    gyr_v.append([float(vals[0]), float(vals[1]), float(vals[2])])
                gyr_t.append(t_val)
            elif stype in ("gyro", "gyroscope", "gyr", "4"):
                gyr_cal_t.append(t_val)
                gyr_cal_v.append([float(vals[0]), float(vals[1]), float(vals[2])])
            elif stype in ("game_rotvec", "game_rot", "game_rotation_vector", "game_rv", "grv", "15"):
                if len(vals) >= 4:
                    q_row = [float(vals[0]), float(vals[1]), float(vals[2]), float(vals[3])]
                else:
                    # Reconstruct w from Android 3-element rotation vector
                    x, y, z = float(vals[0]), float(vals[1]), float(vals[2])
                    w = math.sqrt(max(0.0, 1.0 - (x * x + y * y + z * z)))
                    q_row = [x, y, z, w]
                grv_t.append(t_val)
                grv_q.append(q_row)
            # Note: deliberately IGNORE TYPE_ROTATION_VECTOR (11) for indoor yaw (steel distortion!)

    if not acc_uncal_seen and acc_cal_t:
        acc_t, acc_v = acc_cal_t, acc_cal_v
    if not gyr_uncal_seen and gyr_cal_t:
        gyr_t, gyr_v = gyr_cal_t, gyr_cal_v

    if len(acc_t) < window_samples or len(gyr_t) < window_samples:
        raise ValueError(f"Insufficient IMU rows in {imu_path} (accel={len(acc_t)}, gyro={len(gyr_t)})")

    acc_ts = _auto_time_seconds(np.array(acc_t, dtype=np.float64), unit_hint=imu_t_unit)
    gyr_ts = _auto_time_seconds(np.array(gyr_t, dtype=np.float64), unit_hint=imu_t_unit)
    acc_ord = np.argsort(acc_ts)
    gyr_ord = np.argsort(gyr_ts)
    acc_ts, acc_arr = acc_ts[acc_ord], np.asarray(acc_v, dtype=np.float64)[acc_ord]
    gyr_ts, gyr_arr = gyr_ts[gyr_ord], np.asarray(gyr_v, dtype=np.float64)[gyr_ord]

    # --- 3. Synchronize overlapping time span onto uniform 100 Hz grid ---
    t_start = max(float(pose_t[0]), float(acc_ts[0]), float(gyr_ts[0]))
    t_end = min(float(pose_t[-1]), float(acc_ts[-1]), float(gyr_ts[-1]))
    if len(grv_t) >= 10:
        grv_ts = _auto_time_seconds(np.array(grv_t, dtype=np.float64), unit_hint=imu_t_unit)
        grv_ord = np.argsort(grv_ts)
        grv_ts, grv_arr = grv_ts[grv_ord], np.asarray(grv_q, dtype=np.float64)[grv_ord]
        t_start = max(t_start, float(grv_ts[0]))
        t_end = min(t_end, float(grv_ts[-1]))
    else:
        grv_ts, grv_arr = None, None

    if t_end - t_start < WINDOW_DURATION_S:
        raise ValueError(
            f"Overlapping time span too short ({t_end - t_start:.2f}s) between {pose_file_ref} and {imu_path}"
        )

    n_100 = int(math.floor((t_end - t_start) * SAMPLE_RATE_HZ)) + 1
    t_100 = t_start + np.arange(n_100, dtype=np.float64) / SAMPLE_RATE_HZ

    # Anti-aliased interpolation from 200 Hz -> 100 Hz (cutoff 42 Hz < Nyquist 50 Hz)
    acc_100 = interp_vector_stream(acc_ts, acc_arr, t_100, anti_alias_hz=42.0)
    gyr_100 = interp_vector_stream(gyr_ts, gyr_arr, t_100, anti_alias_hz=42.0)
    pos_100 = interp_vector_stream(pose_t, pose_xyz_arr[:, :2], t_100, anti_alias_hz=None)

    if grv_ts is not None and grv_arr is not None:
        q_100 = slerp_quaternions(grv_ts, grv_arr, t_100)
        attitude_source = "game_rotation_vector_slerp"
    elif pose_q_arr is not None:
        q_100 = slerp_quaternions(pose_t, pose_q_arr, t_100)
        attitude_source = "arcore_pose_quat_slerp"
    else:
        q_100 = complementary_filter_quaternions(t_100, acc_100, gyr_100)
        attitude_source = "complementary_filter_6axis"

    windows, targets = build_gravity_aligned_windows(
        t_100hz=t_100,
        accel_body=acc_100,
        gyro_body=gyr_100,
        quat_world_body=q_100,
        pos_world_xy=pos_100,
        window_samples=window_samples,
        stride_samples=stride_samples,
    )
    meta = {
        "session": str(session_dir),
        "pose_source": pose_source,
        "duration_s": round(float(t_end - t_start), 2),
        "attitude_source": attitude_source,
        "num_windows": int(len(windows)),
        "accel_uncal_used": acc_uncal_seen,
        "gyro_uncal_used": gyr_uncal_seen,
    }
    return windows, targets, meta


def load_ronin_sequence(
    seq_dir: Path,
    window_samples: int = WINDOW_SAMPLES,
    stride_samples: int = DEFAULT_STRIDE_SAMPLES,
) -> Tuple[np.ndarray, np.ndarray]:
    """Load a public RoNIN HDF5 sequence (`data.hdf5`) and convert to 100 Hz (6, 200) windows."""
    import h5py

    h5_path = seq_dir / "data.hdf5"
    if not h5_path.exists():
        raise FileNotFoundError(f"Missing RoNIN HDF5 file: {h5_path}")

    with h5py.File(h5_path, "r") as f:
        ts = _auto_time_seconds(f["synced/time"][:])
        acce = np.asarray(f["synced/acce"][:], dtype=np.float64)
        gyro = np.asarray(f["synced/gyro"][:], dtype=np.float64)
        # Prefer magnetometer-free game_rv if available, else rv / tango_ori
        if "synced/game_rv" in f:
            raw_q = np.asarray(f["synced/game_rv"][:], dtype=np.float64)
            # RoNIN stores quaternions in wxyz order -> convert to xyzw
            q_xyzw = np.stack([raw_q[:, 1], raw_q[:, 2], raw_q[:, 3], raw_q[:, 0]], axis=-1)
        elif "synced/rv" in f:
            raw_q = np.asarray(f["synced/rv"][:], dtype=np.float64)
            q_xyzw = np.stack([raw_q[:, 1], raw_q[:, 2], raw_q[:, 3], raw_q[:, 0]], axis=-1)
        else:
            raw_q = np.asarray(f["pose/tango_ori"][:], dtype=np.float64)
            q_xyzw = np.stack([raw_q[:, 1], raw_q[:, 2], raw_q[:, 3], raw_q[:, 0]], axis=-1)
        pos = np.asarray(f["pose/tango_pos"][:], dtype=np.float64)

    n_100 = int(math.floor((ts[-1] - ts[0]) * SAMPLE_RATE_HZ)) + 1
    t_100 = ts[0] + np.arange(n_100, dtype=np.float64) / SAMPLE_RATE_HZ
    acc_100 = interp_vector_stream(ts, acce, t_100, anti_alias_hz=42.0)
    gyr_100 = interp_vector_stream(ts, gyro, t_100, anti_alias_hz=42.0)
    pos_100 = interp_vector_stream(ts, pos[:, :2], t_100, anti_alias_hz=None)
    q_100 = slerp_quaternions(ts, q_xyzw, t_100)

    return build_gravity_aligned_windows(t_100, acc_100, gyr_100, q_100, pos_100, window_samples, stride_samples)


def load_tlio_sequence(
    seq_dir: Path,
    window_samples: int = WINDOW_SAMPLES,
    stride_samples: int = DEFAULT_STRIDE_SAMPLES,
) -> Tuple[np.ndarray, np.ndarray]:
    """Load a public TLIO sequence (`imu0_resampled.npy` or `data.hdf5`) into 100 Hz (6, 200) windows."""
    npy_path = seq_dir / "imu0_resampled.npy"
    h5_path = seq_dir / "data.hdf5"

    if npy_path.exists():
        # Standard TLIO columns: [ts_us(0), gyr(1:4), acc(4:7), qxyzw(7:11), pos(11:14), vel(14:17)]
        arr = np.load(npy_path)
        ts = _auto_time_seconds(arr[:, 0])
        gyro = arr[:, 1:4].astype(np.float64)
        acce = arr[:, 4:7].astype(np.float64)
        q_xyzw = arr[:, 7:11].astype(np.float64)
        pos = arr[:, 11:14].astype(np.float64)
    elif h5_path.exists():
        import h5py
        with h5py.File(h5_path, "r") as f:
            ts = _auto_time_seconds(f["ts_us"][:] if "ts_us" in f else f["timestamp"][:])
            gyro = np.asarray(f["gyr_calibrated"][:] if "gyr_calibrated" in f else f["gyro"][:], dtype=np.float64)
            acce = np.asarray(f["acc_calibrated"][:] if "acc_calibrated" in f else f["accel"][:], dtype=np.float64)
            q_xyzw = np.asarray(f["qxyzw_WorldDevice"][:] if "qxyzw_WorldDevice" in f else f["quat"][:], dtype=np.float64)
            pos = np.asarray(f["pos_WorldDevice"][:] if "pos_WorldDevice" in f else f["pos"][:], dtype=np.float64)
    else:
        raise FileNotFoundError(f"Missing TLIO sequence file in {seq_dir}")

    n_100 = int(math.floor((ts[-1] - ts[0]) * SAMPLE_RATE_HZ)) + 1
    t_100 = ts[0] + np.arange(n_100, dtype=np.float64) / SAMPLE_RATE_HZ
    acc_100 = interp_vector_stream(ts, acce, t_100, anti_alias_hz=42.0)
    gyr_100 = interp_vector_stream(ts, gyro, t_100, anti_alias_hz=42.0)
    pos_100 = interp_vector_stream(ts, pos[:, :2], t_100, anti_alias_hz=None)
    q_100 = slerp_quaternions(ts, q_xyzw, t_100)

    return build_gravity_aligned_windows(t_100, acc_100, gyr_100, q_100, pos_100, window_samples, stride_samples)


def generate_synthetic_pedestrian_windows(
    num_windows: int,
    seed: int = 42,
    window_samples: int = WINDOW_SAMPLES,
) -> Tuple[np.ndarray, np.ndarray]:
    """
    Generate physics-coupled 2.0 s @ 100 Hz gravity-aligned IMU windows & 2D displacements
    simulating realistic Sirius Floor-2 pedestrian motion:
      - Stationary ZUPT stops (15% of windows): v = 0, tight noise
      - Straight corridor walks, gentle curved atrium arcs, and sharp 90-deg turns
      - Biomechanical gait harmonics: vertical double-support bounce (f_step),
        anteroposterior propulsion/braking (f_step + 2*f_step), mediolateral footfall sway (0.5*f_step),
        pelvic yaw-rate & gait wobble, and speed-dependent cadence/amplitude coupling
      - Heteroscedastic carry-mode uncertainty (hand-held low noise vs pocket-swing higher noise)
        so the TLIO NLL covariance head genuinely learns calibrated aleatoric uncertainty!
    """
    rng = np.random.default_rng(seed)
    t = np.arange(window_samples, dtype=np.float64) / SAMPLE_RATE_HZ  # [0, 1.99] s
    dt = 1.0 / SAMPLE_RATE_HZ

    X = np.zeros((num_windows, 6, window_samples), dtype=np.float32)
    Y = np.zeros((num_windows, 2), dtype=np.float32)

    for i in range(num_windows):
        is_stationary = rng.random() < 0.14
        # Carry-mode noise profile: 0=hand-held clean, 1=pocket moderate, 2=swinging/regrip noisy
        carry_mode = int(rng.choice([0, 1, 2], p=[0.55, 0.30, 0.15]))
        noise_scale = [1.0, 1.8, 3.2][carry_mode]

        # Random horizontal walk heading in the heading-free frame (SO(2) invariant!)
        heading0 = float(rng.uniform(-math.pi, math.pi))
        phase0 = float(rng.uniform(0.0, 2.0 * math.pi))

        if is_stationary:
            speed_t = np.zeros(window_samples, dtype=np.float64)
            yaw_rate_t = rng.normal(0.0, 0.02 * noise_scale, size=window_samples)
            theta_t = heading0 + np.cumsum(yaw_rate_t) * dt
            # Subtle breathing/hand tremor only
            a_fwd = rng.normal(0.0, 0.04 * noise_scale, size=window_samples)
            a_lat = rng.normal(0.0, 0.04 * noise_scale, size=window_samples)
            a_up = GRAVITY_MPS2 + rng.normal(0.0, 0.04 * noise_scale, size=window_samples)
            g_pitch = rng.normal(0.0, 0.02 * noise_scale, size=window_samples)
            g_roll = rng.normal(0.0, 0.02 * noise_scale, size=window_samples)
            g_yaw = yaw_rate_t
            dxy = rng.normal(0.0, 0.005, size=2)
        else:
            # Speed profile: linear accel/decel around realistic conference pace [0.55, 1.85] m/s
            v0 = float(rng.uniform(0.55, 1.75))
            v_slope = float(rng.uniform(-0.20, 0.20))
            speed_t = np.clip(v0 + v_slope * (t - 1.0), 0.30, 2.10)
            v_mean = float(np.mean(speed_t))

            # Turning profile: straight, curved atrium arc, or 90-deg hallway corner
            turn_kind = rng.random()
            if turn_kind < 0.55:
                omega_z = float(rng.normal(0.0, 0.05))
                yaw_rate_t = np.full(window_samples, omega_z, dtype=np.float64)
            elif turn_kind < 0.85:
                omega_z = float(rng.uniform(-0.65, 0.65))
                yaw_rate_t = np.full(window_samples, omega_z, dtype=np.float64)
            else:
                # Smooth localized corner turn
                turn_center = float(rng.uniform(0.4, 1.6))
                turn_amp = float(rng.choice([-1.0, 1.0]) * rng.uniform(0.8, 1.5))
                yaw_rate_t = turn_amp * np.exp(-0.5 * ((t - turn_center) / 0.35) ** 2)

            theta_t = heading0 + np.cumsum(yaw_rate_t) * dt

            # True 2D integrated pedestrian displacement over the 2.0 s window
            vx_t = speed_t * np.cos(theta_t)
            vy_t = speed_t * np.sin(theta_t)
            dx_true = float(np.sum(vx_t) * dt)
            dy_true = float(np.sum(vy_t) * dt)

            # Biomechanical gait frequency scales monotonically with walking speed
            f_step = float(np.clip(1.25 + 0.55 * v_mean + rng.normal(0.0, 0.05), 1.35, 2.45))
            phi = 2.0 * math.pi * f_step * t + phase0

            # Physical translational + centripetal + biomechanical gait accelerations in walking frame
            dv_dt = np.gradient(speed_t, dt)
            a_centripetal = speed_t * yaw_rate_t
            # Forward braking/push-off (encodes speed via amplitude + harmonic asymmetry)
            a_fwd = (
                dv_dt
                + (0.85 * speed_t) * np.sin(phi)
                + (0.35 * speed_t) * np.cos(2.0 * phi)
                + 0.18 * speed_t  # slight forward lean dynamic bias in gait cycle
            )
            # Mediolateral sway (half step frequency = left/right stride alternation) + centripetal
            a_lat = (
                a_centripetal
                + (0.45 * speed_t) * np.sin(0.5 * phi + 0.4)
                + (0.15 * speed_t) * np.cos(phi)
            )
            # Vertical step bounce around +g (strongly encodes walking speed & cadence)
            a_up = (
                GRAVITY_MPS2
                + (1.45 * speed_t) * np.cos(phi)
                + (0.55 * speed_t) * np.sin(2.0 * phi)
            )

            # Gait-induced angular wobble (pitch/roll) + true yaw rate
            swing_amp = [0.12, 0.45, 0.95][carry_mode]
            g_pitch = swing_amp * speed_t * np.cos(phi + 0.3)
            g_roll = 0.7 * swing_amp * speed_t * np.sin(0.5 * phi)
            g_yaw = yaw_rate_t + 0.15 * swing_amp * np.sin(phi)

            # Add heteroscedastic ground-truth walk jitter matching carry mode
            gt_jitter = [0.025, 0.065, 0.135][carry_mode]
            dxy = np.array([dx_true, dy_true], dtype=np.float64) + rng.normal(0.0, gt_jitter, size=2)

        # Rotate walking-frame (fwd, lat) vectors into heading-free world horizontal (x, y)
        cos_th = np.cos(theta_t)
        sin_th = np.sin(theta_t)
        ax = a_fwd * cos_th - a_lat * sin_th + rng.normal(0.0, 0.08 * noise_scale, size=window_samples)
        ay = a_fwd * sin_th + a_lat * cos_th + rng.normal(0.0, 0.08 * noise_scale, size=window_samples)
        az = a_up + rng.normal(0.0, 0.08 * noise_scale, size=window_samples)

        gx = g_pitch * cos_th - g_roll * sin_th + rng.normal(0.0, 0.02 * noise_scale, size=window_samples)
        gy = g_pitch * sin_th + g_roll * cos_th + rng.normal(0.0, 0.02 * noise_scale, size=window_samples)
        gz = g_yaw + rng.normal(0.0, 0.015 * noise_scale, size=window_samples)

        X[i, 0] = ax
        X[i, 1] = ay
        X[i, 2] = az
        X[i, 3] = gx
        X[i, 4] = gy
        X[i, 5] = gz
        Y[i] = dxy.astype(np.float32)

    return X, Y


def write_mock_s24_session(out_dir: Path, duration_s: float = 12.0, seed: int = 123) -> Path:
    """
    Create a realistic synthetic Samsung Galaxy S24 Ultra Scanner session on disk matching the exact
    `s24-scanner-app` production schema:
      - `transforms.json`    : ColmapSessionExporter 6DoF keyframe poses (`frames[].transform_matrix`)
      - `floor2_align.json`  : Floor2Aligner `sirius_biotech_floor2_align_v1` Sim(3) & anchors (no poses)
      - `imu_mag_baro.jsonl` : SensorWifiCoLogger (`t_ns`, `s`: `acc_uncal`/`gyro_uncal`/`game_rotvec`/`mag_uncal`/`baro`, `acc`, `v`)
    Used to end-to-end verify the S24 loader during `--dry-run-self-test`.
    """
    rng = np.random.default_rng(seed)
    out_dir.mkdir(parents=True, exist_ok=True)
    t0_ns = 1_700_000_000_000  # CLOCK_BOOTTIME ns

    # Smooth 200 Hz ground-truth walk along Sirius Floor-2 corridor + curved turn
    n_imu = int(duration_s * 200)
    t_imu = np.arange(n_imu, dtype=np.float64) / 200.0
    speed = 1.25
    yaw_rate = 0.25 * np.sin(2.0 * math.pi * t_imu / duration_s)
    theta = 0.4 + np.cumsum(yaw_rate) / 200.0
    x = 128.55 + np.cumsum(speed * np.cos(theta)) / 200.0
    y = 203.25 + np.cumsum(speed * np.sin(theta)) / 200.0
    z = np.full(n_imu, 1.35, dtype=np.float64)

    # Device held tilted in hand (pitch ~25 deg, roll ~8 deg) with device +Y facing along walking direction:
    # Rz(yaw_z) maps body +Y -> (-sin(yaw_z), cos(yaw_z)) = (cos(theta), sin(theta)) when yaw_z = theta - pi/2.
    pitch = math.radians(25.0)
    roll = math.radians(8.0)

    # Write 30 Hz ARCore/Floor-2 keyframes -> transforms.json (ColmapSessionExporter schema)
    frames = []
    for idx, k in enumerate(range(0, n_imu, 7)):  # ~28.6 Hz
        q = quat_from_euler_zyx(float(theta[k] - 0.5 * math.pi), pitch, roll)
        R_wb = quat_to_rotmat(q)
        mat4 = [
            [round(float(R_wb[0, 0]), 6), round(float(R_wb[0, 1]), 6), round(float(R_wb[0, 2]), 6), round(float(x[k]), 5)],
            [round(float(R_wb[1, 0]), 6), round(float(R_wb[1, 1]), 6), round(float(R_wb[1, 2]), 6), round(float(y[k]), 5)],
            [round(float(R_wb[2, 0]), 6), round(float(R_wb[2, 1]), 6), round(float(R_wb[2, 2]), 6), round(float(z[k]), 5)],
            [0.0, 0.0, 0.0, 1.0],
        ]
        frames.append({
            "file_path": f"images/frame_{idx:05d}.jpg",
            "timestamp_ns": int(t0_ns + round(t_imu[k] * 1e9)),
            "transform_matrix": mat4,
            "arcore_pose": [
                round(float(x[k]), 5), round(float(z[k]), 5), round(float(-y[k]), 5),
                round(float(q[0]), 6), round(float(q[1]), 6), round(float(q[2]), 6), round(float(q[3]), 6),
            ],
        })

    transforms_doc = {
        "camera_model": "OPENCV",
        "coordinate_frame": "floor2_local_metric_z_up",
        "aligned_to_floor2": True,
        "alignment_rms_cm": 1.2,
        "applied_scale": 1.0,
        "frames": frames,
    }
    (out_dir / "transforms.json").write_text(json.dumps(transforms_doc, indent=2), encoding="utf-8")

    # Write Floor2Aligner schema -> floor2_align.json (Sim(3) + anchors only, matching Floor2Aligner.kt)
    align_doc = {
        "schema": "sirius_biotech_floor2_align_v1",
        "mode": "SE2_RIGID",
        "aligned": True,
        "anchor_count": 2,
        "scale": 1.0,
        "yaw_rad": 0.0,
        "yaw_deg": 0.0,
        "translation_m": [0.0, 0.0, 0.0],
        "rms_error_cm": 1.2,
        "max_error_cm": 1.8,
        "scale_warning": None,
        "floor2_center_plan_m": [200.0, 110.0],
        "floor2_elevation_m": 5.25,
        "arcore_frame": "right_handed_y_up",
        "floor2_frame": "right_handed_z_up_local_metric",
        "matrix_4x4_row_major": [
            [1.0, 0.0, 0.0, 0.0],
            [0.0, 0.0, -1.0, 0.0],
            [0.0, 1.0, 0.0, 0.0],
            [0.0, 0.0, 0.0, 1.0],
        ],
        "anchors": [
            {
                "id": "corr_1_mock",
                "label": "Вход № 1",
                "timestamp_ns": int(t0_ns),
                "arcore_xyz": [float(x[0]), float(z[0]), float(-y[0])],
                "floor2_local_xyz": [float(x[0]), float(y[0]), float(z[0])],
                "residual_cm": 1.0,
            }
        ],
    }
    (out_dir / "floor2_align.json").write_text(json.dumps(align_doc, indent=2), encoding="utf-8")

    # Write 200 Hz IMU + 100 Hz game_rotvec + 50 Hz mag + 25 Hz baro -> imu_mag_baro.jsonl (SensorWifiCoLogger schema)
    acc_bias = np.array([0.04, -0.03, 0.05])
    gyr_bias = np.array([0.002, -0.001, 0.0015])
    with (out_dir / "imu_mag_baro.jsonl").open("w", encoding="utf-8") as f:
        for k in range(n_imu):
            ts_ns = int(t0_ns + round(t_imu[k] * 1e9))
            q = quat_from_euler_zyx(float(theta[k] - 0.5 * math.pi), pitch, roll)
            R_wb = quat_to_rotmat(q)  # body -> world

            # World-frame specific force (gravity + step bounce) and angular velocity
            phi = 2.0 * math.pi * 1.9 * t_imu[k]
            a_world = np.array([
                0.8 * math.sin(phi) * math.cos(theta[k]),
                0.8 * math.sin(phi) * math.sin(theta[k]),
                GRAVITY_MPS2 + 1.5 * math.cos(phi),
            ])
            g_world = np.array([0.05 * math.cos(phi), 0.05 * math.sin(phi), float(yaw_rate[k])])
            a_body = R_wb.T @ a_world + acc_bias + rng.normal(0.0, 0.03, size=3)
            g_body = R_wb.T @ g_world + gyr_bias + rng.normal(0.0, 0.005, size=3)

            f.write(json.dumps({
                "t_ns": ts_ns,
                "s": "acc_uncal",
                "acc": 3,
                "v": [float(a_body[0]), float(a_body[1]), float(a_body[2]),
                      float(acc_bias[0]), float(acc_bias[1]), float(acc_bias[2])],
            }) + "\n")
            f.write(json.dumps({
                "t_ns": ts_ns,
                "s": "gyro_uncal",
                "acc": 3,
                "v": [float(g_body[0]), float(g_body[1]), float(g_body[2]),
                      float(gyr_bias[0]), float(gyr_bias[1]), float(gyr_bias[2])],
            }) + "\n")
            if k % 2 == 0:  # 100 Hz game_rotation_vector
                f.write(json.dumps({
                    "t_ns": ts_ns,
                    "s": "game_rotvec",
                    "acc": 3,
                    "v": [float(q[0]), float(q[1]), float(q[2]), float(q[3])],
                }) + "\n")
            if k % 4 == 0:  # 50 Hz AK09918 mag
                f.write(json.dumps({
                    "t_ns": ts_ns,
                    "s": "mag_uncal",
                    "acc": 3,
                    "v": [23.4, 2.1, -43.1, 0.0, 0.0, 0.0],
                }) + "\n")
            if k % 8 == 0:  # 25 Hz LPS22DF baro
                f.write(json.dumps({
                    "t_ns": ts_ns,
                    "s": "baro",
                    "acc": 3,
                    "v": [1012.35],
                }) + "\n")
    return out_dir


class InertialWindowDataset(Dataset):
    """
    PyTorch Dataset holding (6, 200) heading-free gravity-aligned IMU windows and (2,) displacements.
    Applies physics-preserving SO(2) horizontal yaw augmentation + IMU sensor bias/tilt/noise perturbations.
    """

    def __init__(
        self,
        windows: np.ndarray,
        targets: np.ndarray,
        augment: bool = False,
        accel_bias_std: float = 0.12,
        gyro_bias_std: float = 0.025,
        tilt_deg_std: float = 2.0,
        accel_noise_std: float = 0.04,
        gyro_noise_std: float = 0.008,
    ) -> None:
        self.windows = np.ascontiguousarray(windows, dtype=np.float32)
        self.targets = np.ascontiguousarray(targets, dtype=np.float32)
        self.augment = augment
        self.accel_bias_std = accel_bias_std
        self.gyro_bias_std = gyro_bias_std
        self.tilt_rad_std = math.radians(tilt_deg_std)
        self.accel_noise_std = accel_noise_std
        self.gyro_noise_std = gyro_noise_std

    def __len__(self) -> int:
        return len(self.windows)

    def __getitem__(self, idx: int) -> Tuple[torch.Tensor, torch.Tensor]:
        x = self.windows[idx].copy()  # (6, 200)
        y = self.targets[idx].copy()  # (2,)

        if self.augment:
            # 1. Exact SO(2) random horizontal rotation around world gravity (+z)
            alpha = random.uniform(-math.pi, math.pi)
            ca, sa = math.cos(alpha), math.sin(alpha)
            ax, ay = x[0].copy(), x[1].copy()
            gx, gy = x[3].copy(), x[4].copy()
            x[0] = ca * ax - sa * ay
            x[1] = sa * ax + ca * ay
            x[3] = ca * gx - sa * gy
            x[4] = sa * gx + ca * gy
            dx, dy = float(y[0]), float(y[1])
            y[0] = ca * dx - sa * dy
            y[1] = sa * dx + ca * dy

            # 2. Small gravity tilt perturbation (simulates GAME_ROTATION_VECTOR roll/pitch error)
            if self.tilt_rad_std > 0.0:
                rx = random.gauss(0.0, self.tilt_rad_std)
                ry = random.gauss(0.0, self.tilt_rad_std)
                cx, sx = math.cos(rx), math.sin(rx)
                cy, sy = math.cos(ry), math.sin(ry)
                R_tilt = np.array([
                    [cy, sx * sy, cx * sy],
                    [0.0, cx, -sx],
                    [-sy, sx * cy, cx * cy],
                ], dtype=np.float32)
                x[0:3] = R_tilt @ x[0:3]
                x[3:6] = R_tilt @ x[3:6]

            # 3. Constant per-window sensor bias + white measurement noise
            if self.accel_bias_std > 0.0:
                x[0:3] += np.random.normal(0.0, self.accel_bias_std, size=(3, 1)).astype(np.float32)
            if self.gyro_bias_std > 0.0:
                x[3:6] += np.random.normal(0.0, self.gyro_bias_std, size=(3, 1)).astype(np.float32)
            if self.accel_noise_std > 0.0:
                x[0:3] += np.random.normal(0.0, self.accel_noise_std, size=x[0:3].shape).astype(np.float32)
            if self.gyro_noise_std > 0.0:
                x[3:6] += np.random.normal(0.0, self.gyro_noise_std, size=x[3:6].shape).astype(np.float32)

        return torch.from_numpy(x), torch.from_numpy(y)


def discover_and_load_datasets(
    s24_dir: Optional[Path] = None,
    ronin_dir: Optional[Path] = None,
    tlio_dir: Optional[Path] = None,
    window_samples: int = WINDOW_SAMPLES,
    stride_samples: int = DEFAULT_STRIDE_SAMPLES,
) -> Tuple[np.ndarray, np.ndarray, List[Dict[str, Any]]]:
    """Recursively discover and load all S24 Ultra Scanner, RoNIN, and TLIO sequences."""
    all_x: List[np.ndarray] = []
    all_y: List[np.ndarray] = []
    manifests: List[Dict[str, Any]] = []

    # 1. S24 Ultra Scanner sessions (transforms.json or floor2_align.json + imu_mag_baro.jsonl)
    if s24_dir is not None and s24_dir.exists():
        candidate_dirs = sorted({
            p.parent
            for p in list(s24_dir.rglob("transforms.json")) + list(s24_dir.rglob("floor2_align.json"))
        })
        for sess_dir in candidate_dirs:
            if (sess_dir / "imu_mag_baro.jsonl").exists():
                wx, wy, meta = load_s24_scanner_session(sess_dir, window_samples, stride_samples)
                if len(wx) > 0:
                    all_x.append(wx)
                    all_y.append(wy)
                    manifests.append({"source": "s24_scanner", **meta})

    # 2. Public RoNIN sequences (data.hdf5 + info.json)
    if ronin_dir is not None and ronin_dir.exists():
        for h5 in sorted(ronin_dir.rglob("data.hdf5")):
            if (h5.parent / "info.json").exists():
                wx, wy = load_ronin_sequence(h5.parent, window_samples, stride_samples)
                if len(wx) > 0:
                    all_x.append(wx)
                    all_y.append(wy)
                    manifests.append({"source": "ronin", "session": str(h5.parent), "num_windows": int(len(wx))})

    # 3. Public TLIO sequences (imu0_resampled.npy or data.hdf5 without info.json)
    if tlio_dir is not None and tlio_dir.exists():
        tlio_dirs = sorted({p.parent for p in tlio_dir.rglob("imu0_resampled.npy")})
        if not tlio_dirs:
            tlio_dirs = sorted({p.parent for p in tlio_dir.rglob("data.hdf5")})
        for seq_dir in tlio_dirs:
            wx, wy = load_tlio_sequence(seq_dir, window_samples, stride_samples)
            if len(wx) > 0:
                all_x.append(wx)
                all_y.append(wy)
                manifests.append({"source": "tlio", "session": str(seq_dir), "num_windows": int(len(wx))})

    if not all_x:
        return (
            np.zeros((0, 6, window_samples), dtype=np.float32),
            np.zeros((0, 2), dtype=np.float32),
            manifests,
        )
    return np.concatenate(all_x, axis=0), np.concatenate(all_y, axis=0), manifests


# =============================================================================
# Model: Tiny-ResNet1D / Dilated TCN (~180K Params, <0.7 MB FP16, <0.5 MB INT8)
# =============================================================================

class ResidualTCNBlock1D(nn.Module):
    """
    1D Residual Temporal Convolutional Block with configurable stride & dilation.
    Uses only ONNX opset-17 + Apple ANE / Android NNAPI native ops (Conv1d, BN1d, ReLU, Add).
    """

    def __init__(
        self,
        in_ch: int,
        out_ch: int,
        kernel_size: int = 3,
        stride: int = 1,
        dilation1: int = 1,
        dilation2: int = 1,
        dropout: float = 0.05,
    ) -> None:
        super().__init__()
        pad1 = ((kernel_size - 1) * dilation1) // 2
        pad2 = ((kernel_size - 1) * dilation2) // 2

        self.conv1 = nn.Conv1d(
            in_ch, out_ch, kernel_size=kernel_size, stride=stride,
            padding=pad1, dilation=dilation1, bias=False,
        )
        self.bn1 = nn.BatchNorm1d(out_ch)
        self.relu1 = nn.ReLU(inplace=True)
        self.drop = nn.Dropout(p=dropout) if dropout > 0.0 else nn.Identity()

        self.conv2 = nn.Conv1d(
            out_ch, out_ch, kernel_size=kernel_size, stride=1,
            padding=pad2, dilation=dilation2, bias=False,
        )
        self.bn2 = nn.BatchNorm1d(out_ch)
        self.relu2 = nn.ReLU(inplace=True)

        if stride != 1 or in_ch != out_ch:
            self.downsample: Optional[nn.Sequential] = nn.Sequential(
                nn.Conv1d(in_ch, out_ch, kernel_size=1, stride=stride, bias=False),
                nn.BatchNorm1d(out_ch),
            )
        else:
            self.downsample = None

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        identity = x if self.downsample is None else self.downsample(x)
        out = self.relu1(self.bn1(self.conv1(x)))
        out = self.drop(out)
        out = self.bn2(self.conv2(out))
        return self.relu2(out + identity)


class TinyResNet1DTCN(nn.Module):
    """
    Compact Tiny-ResNet1D + Multi-Scale Dilated TCN (~179K params) for 2 Hz on-device NIO.

    Receptive field across the 4 residual TCN stages exceeds the full 200-sample (2.0 s) window,
    capturing complete double-step gait cycles, speed-dependent cadence harmonics, and corner turns.

    Input:  imu_window      (B, 6, 200)  [ax, ay, az, gx, gy, gz] in world-gravity heading-free frame
    Output: displacement    (B, 2)       [dx, dy] in meters
            log_covariance  (B, 3)       [log_var_x, log_var_y, rho] (SPD-guaranteed)
    """

    def __init__(
        self,
        in_channels: int = 6,
        channels: Tuple[int, int, int, int, int] = (32, 48, 64, 96, 104),
        head_hidden: int = 32,
        dropout: float = 0.05,
    ) -> None:
        super().__init__()
        c0, c1, c2, c3, c4 = channels

        # Fixed physical standardization buffers (folded cleanly into ONNX/CoreML graph)
        # Centers gravity-aligned az around 0 and scales accel (~m/s^2) & gyro (~rad/s) comparably
        self.register_buffer(
            "input_mean",
            torch.tensor([0.0, 0.0, GRAVITY_MPS2, 0.0, 0.0, 0.0], dtype=torch.float32).view(1, 6, 1),
        )
        self.register_buffer(
            "input_inv_std",
            torch.tensor([1.0 / 3.0, 1.0 / 3.0, 1.0 / 3.0, 1.0 / 1.5, 1.0 / 1.5, 1.0 / 1.5], dtype=torch.float32).view(1, 6, 1),
        )

        # Stem: 200 -> 100
        self.stem_conv = nn.Conv1d(in_channels, c0, kernel_size=7, stride=2, padding=3, bias=False)
        self.stem_bn = nn.BatchNorm1d(c0)
        self.stem_relu = nn.ReLU(inplace=True)

        # Residual dilated TCN backbone (100 -> 50 -> 25 -> 25 -> 25; RF > 200 samples!)
        self.block1 = ResidualTCNBlock1D(c0, c1, kernel_size=3, stride=2, dilation1=1, dilation2=1, dropout=dropout)
        self.block2 = ResidualTCNBlock1D(c1, c2, kernel_size=3, stride=2, dilation1=1, dilation2=2, dropout=dropout)
        self.block3 = ResidualTCNBlock1D(c2, c3, kernel_size=3, stride=1, dilation1=2, dilation2=4, dropout=dropout)
        self.block4 = ResidualTCNBlock1D(c3, c4, kernel_size=3, stride=1, dilation1=4, dilation2=4, dropout=dropout)

        feat_dim = c4 * 2  # global mean + global max temporal pooling

        # Dual TLIO heads: 2D displacement + 2D correlated aleatoric log-covariance
        self.disp_head = nn.Sequential(
            nn.Linear(feat_dim, head_hidden),
            nn.ReLU(inplace=True),
            nn.Linear(head_hidden, 2),
        )
        self.cov_head = nn.Sequential(
            nn.Linear(feat_dim, head_hidden),
            nn.ReLU(inplace=True),
            nn.Linear(head_hidden, 3),
        )
        self._init_weights()

    def _init_weights(self) -> None:
        for m in self.modules():
            if isinstance(m, nn.Conv1d):
                nn.init.kaiming_normal_(m.weight, mode="fan_out", nonlinearity="relu")
                if m.bias is not None:
                    nn.init.zeros_(m.bias)
            elif isinstance(m, nn.BatchNorm1d):
                nn.init.ones_(m.weight)
                nn.init.zeros_(m.bias)
            elif isinstance(m, nn.Linear):
                nn.init.xavier_uniform_(m.weight)
                nn.init.zeros_(m.bias)
        # Initialize covariance head to modest initial uncertainty (sigma ~= 0.37 m, rho = 0)
        final_cov = self.cov_head[-1]
        assert isinstance(final_cov, nn.Linear)
        nn.init.zeros_(final_cov.weight)
        final_cov.bias.data.copy_(torch.tensor([-2.0, -2.0, 0.0]))

    def forward(self, imu_window: torch.Tensor) -> Tuple[torch.Tensor, torch.Tensor]:
        x = (imu_window - self.input_mean) * self.input_inv_std
        h = self.stem_relu(self.stem_bn(self.stem_conv(x)))
        h = self.block1(h)
        h = self.block2(h)
        h = self.block3(h)
        h = self.block4(h)

        # ONNX & CoreML ANE native temporal pooling (captures mean velocity + peak step impulse)
        h_mean = h.mean(dim=-1)
        h_max = h.amax(dim=-1)
        feat = torch.cat([h_mean, h_max], dim=-1)

        disp = self.disp_head(feat)
        raw_cov = self.cov_head(feat)

        log_var_xy = torch.clamp(raw_cov[:, 0:2], min=LOG_VAR_MIN, max=LOG_VAR_MAX)
        rho = RHO_MAX * torch.tanh(raw_cov[:, 2:3])
        log_cov = torch.cat([log_var_xy, rho], dim=-1)
        return disp, log_cov


def count_parameters(model: nn.Module) -> Tuple[int, int]:
    total = sum(p.numel() for p in model.parameters())
    trainable = sum(p.numel() for p in model.parameters() if p.requires_grad)
    return total, trainable


def reconstruct_covariance_2x2(log_cov: torch.Tensor) -> torch.Tensor:
    """Reconstruct SPD 2x2 covariance matrix Sigma (B, 2, 2) from [log_var_x, log_var_y, rho]."""
    log_vx = log_cov[..., 0]
    log_vy = log_cov[..., 1]
    rho = log_cov[..., 2]
    vx = torch.exp(log_vx)
    vy = torch.exp(log_vy)
    cov_xy = rho * torch.exp(0.5 * (log_vx + log_vy))
    row0 = torch.stack([vx, cov_xy], dim=-1)
    row1 = torch.stack([cov_xy, vy], dim=-1)
    return torch.stack([row0, row1], dim=-2)


def reconstruct_cholesky_2x2(log_cov: torch.Tensor) -> torch.Tensor:
    """Reconstruct lower-triangular Cholesky factor L (B, 2, 2) such that L @ L^T = Sigma."""
    sx = torch.exp(0.5 * log_cov[..., 0])
    sy = torch.exp(0.5 * log_cov[..., 1])
    rho = log_cov[..., 2]
    l00 = sx
    l01 = torch.zeros_like(sx)
    l10 = rho * sy
    l11 = sy * torch.sqrt(torch.clamp(1.0 - rho * rho, min=1e-6))
    row0 = torch.stack([l00, l01], dim=-1)
    row1 = torch.stack([l10, l11], dim=-1)
    return torch.stack([row0, row1], dim=-2)


# =============================================================================
# Exact TLIO 2D Multivariate Gaussian NLL + MSE Loss
# =============================================================================

class TlioGaussianNLLLoss(nn.Module):
    """
    Exact 2D Multivariate Gaussian Negative Log-Likelihood + MSE Loss (TLIO formulation).

    For error e = y - mu, log_var_x = u_x, log_var_y = u_y, correlation rho in (-0.95, 0.95):
      log|Sigma| = u_x + u_y + log(1 - rho^2)
      z_x = e_x * exp(-0.5 * u_x),   z_y = e_y * exp(-0.5 * u_y)
      d_M^2 = e^T Sigma^{-1} e = (z_x^2 - 2 * rho * z_x * z_y + z_y^2) / (1 - rho^2)
      NLL = 0.5 * (log|Sigma| + d_M^2) + log(2 * pi)

    Total loss = nll_weight * NLL + mse_weight * MSE
    During warmup epochs, setting nll_weight = 0.0 (or small) prevents early large residuals
    from saturating log_var -> +inf before displacement features converge.
    """

    def __init__(self, mse_weight: float = 1.0, nll_weight: float = 1.0, eps: float = 1e-6) -> None:
        super().__init__()
        self.mse_weight = mse_weight
        self.nll_weight = nll_weight
        self.eps = eps
        self.const_2d = math.log(2.0 * math.pi)

    def forward(
        self,
        pred_disp: torch.Tensor,
        pred_log_cov: torch.Tensor,
        target_disp: torch.Tensor,
        nll_weight_override: Optional[float] = None,
    ) -> Dict[str, torch.Tensor]:
        err = target_disp - pred_disp  # (B, 2)
        ex = err[:, 0]
        ey = err[:, 1]

        u_x = torch.clamp(pred_log_cov[:, 0], min=LOG_VAR_MIN, max=LOG_VAR_MAX)
        u_y = torch.clamp(pred_log_cov[:, 1], min=LOG_VAR_MIN, max=LOG_VAR_MAX)
        rho = torch.clamp(pred_log_cov[:, 2], min=-RHO_MAX, max=RHO_MAX)

        one_minus_r2 = torch.clamp(1.0 - rho * rho, min=self.eps)
        zx = ex * torch.exp(-0.5 * u_x)
        zy = ey * torch.exp(-0.5 * u_y)

        # Numerically guaranteed >= 0 quadratic form
        mahal_sq = (zx * zx - 2.0 * rho * zx * zy + zy * zy) / one_minus_r2
        mahal_sq = torch.clamp(mahal_sq, min=0.0)
        log_det = u_x + u_y + torch.log(one_minus_r2)

        nll_per_sample = 0.5 * (log_det + mahal_sq) + self.const_2d
        nll = nll_per_sample.mean()
        mse = (err * err).mean()

        w_nll = self.nll_weight if nll_weight_override is None else nll_weight_override
        total = w_nll * nll + self.mse_weight * mse

        return {
            "loss": total,
            "nll": nll,
            "mse": mse,
            "rmse_2d": torch.sqrt(torch.mean(ex * ex + ey * ey) + 1e-12),
            "mahal_sq": mahal_sq.mean(),
            "mean_sigma": torch.exp(0.5 * 0.5 * (u_x + u_y)).mean(),
        }


# =============================================================================
# Training & Evaluation Loops
# =============================================================================

@dataclass
class EpochMetrics:
    epoch: int
    phase: str
    train_loss: float
    train_nll: float
    train_mse: float
    val_loss: float
    val_nll: float
    val_mse: float
    val_rmse_2d: float
    val_mahal_sq: float
    val_mean_sigma: float
    lr: float


def run_epoch(
    model: nn.Module,
    loader: DataLoader,
    criterion: TlioGaussianNLLLoss,
    device: torch.device,
    optimizer: Optional[torch.optim.Optimizer] = None,
    nll_weight: float = 1.0,
    grad_clip: float = 1.0,
    use_amp: bool = False,
) -> Dict[str, float]:
    is_train = optimizer is not None
    model.train(is_train)

    sums = {"loss": 0.0, "nll": 0.0, "mse": 0.0, "sq_err_2d": 0.0, "mahal_sq": 0.0, "mean_sigma": 0.0}
    n_samples = 0

    amp_ctx = (
        torch.amp.autocast(device_type="cuda", dtype=torch.bfloat16)
        if (use_amp and device.type == "cuda")
        else contextlib.nullcontext()
    )

    with torch.set_grad_enabled(is_train):
        for bx, by in loader:
            bx = bx.to(device, non_blocking=True)
            by = by.to(device, non_blocking=True)
            bsz = bx.shape[0]

            if is_train:
                optimizer.zero_grad(set_to_none=True)

            with amp_ctx:
                pred_disp, pred_log_cov = model(bx)
                out = criterion(pred_disp, pred_log_cov, by, nll_weight_override=nll_weight)

            if is_train:
                out["loss"].backward()
                if grad_clip > 0.0:
                    nn.utils.clip_grad_norm_(model.parameters(), grad_clip)
                optimizer.step()

            err = (by - pred_disp).detach()
            sq_2d = float((err[:, 0] ** 2 + err[:, 1] ** 2).sum().item())

            sums["loss"] += float(out["loss"].item()) * bsz
            sums["nll"] += float(out["nll"].item()) * bsz
            sums["mse"] += float(out["mse"].item()) * bsz
            sums["sq_err_2d"] += sq_2d
            sums["mahal_sq"] += float(out["mahal_sq"].item()) * bsz
            sums["mean_sigma"] += float(out["mean_sigma"].item()) * bsz
            n_samples += bsz

    denom = max(1, n_samples)
    return {
        "loss": sums["loss"] / denom,
        "nll": sums["nll"] / denom,
        "mse": sums["mse"] / denom,
        "rmse_2d": math.sqrt(sums["sq_err_2d"] / denom),
        "mahal_sq": sums["mahal_sq"] / denom,
        "mean_sigma": sums["mean_sigma"] / denom,
    }


def train_model(
    model: TinyResNet1DTCN,
    train_ds: Dataset,
    val_ds: Dataset,
    device: torch.device,
    epochs: int = 50,
    mse_warmup_epochs: int = 10,
    batch_size: int = 128,
    lr: float = 1e-3,
    weight_decay: float = 1e-4,
    mse_weight: float = 1.0,
    nll_weight: float = 1.0,
    num_workers: int = 0,
    verbose: bool = True,
) -> Tuple[TinyResNet1DTCN, List[EpochMetrics]]:
    train_loader = DataLoader(
        train_ds, batch_size=batch_size, shuffle=True, num_workers=num_workers,
        pin_memory=(device.type == "cuda"), drop_last=False,
    )
    val_loader = DataLoader(
        val_ds, batch_size=batch_size, shuffle=False, num_workers=num_workers,
        pin_memory=(device.type == "cuda"), drop_last=False,
    )

    model = model.to(device)
    criterion = TlioGaussianNLLLoss(mse_weight=mse_weight, nll_weight=nll_weight)
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=weight_decay)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, epochs), eta_min=lr * 0.02)

    best_val_loss = float("inf")
    best_state = copy.deepcopy(model.state_dict())
    history: List[EpochMetrics] = []

    for epoch in range(1, epochs + 1):
        if epoch <= mse_warmup_epochs:
            phase = "mse_warmup"
            ep_nll_w = 0.05 * nll_weight  # gentle covariance anchor during MSE warmup
        else:
            phase = "tlio_nll_mse"
            ep_nll_w = nll_weight

        tr = run_epoch(model, train_loader, criterion, device, optimizer=optimizer, nll_weight=ep_nll_w, use_amp=(device.type == "cuda"))
        va = run_epoch(model, val_loader, criterion, device, optimizer=None, nll_weight=nll_weight, use_amp=False)
        cur_lr = float(optimizer.param_groups[0]["lr"])
        scheduler.step()

        # Select best checkpoint on full NLL+MSE objective once past warmup (or always if warmup == epochs)
        if (epoch > mse_warmup_epochs or mse_warmup_epochs >= epochs) and va["loss"] < best_val_loss:
            best_val_loss = va["loss"]
            best_state = copy.deepcopy(model.state_dict())

        rec = EpochMetrics(
            epoch=epoch,
            phase=phase,
            train_loss=tr["loss"],
            train_nll=tr["nll"],
            train_mse=tr["mse"],
            val_loss=va["loss"],
            val_nll=va["nll"],
            val_mse=va["mse"],
            val_rmse_2d=va["rmse_2d"],
            val_mahal_sq=va["mahal_sq"],
            val_mean_sigma=va["mean_sigma"],
            lr=cur_lr,
        )
        history.append(rec)

        if verbose and (epoch == 1 or epoch == mse_warmup_epochs or epoch == epochs or epoch % max(1, epochs // 10) == 0):
            print(
                f"[Epoch {epoch:03d}/{epochs:03d} | {phase:12s}] "
                f"train_loss={tr['loss']:+.4f} (nll={tr['nll']:+.4f}, mse={tr['mse']:.4f}) | "
                f"val_loss={va['loss']:+.4f} (nll={va['nll']:+.4f}, rmse2d={va['rmse_2d']:.3f}m, "
                f"dM2={va['mahal_sq']:.2f}, sigma={va['mean_sigma']:.3f}m)"
            )

    model.load_state_dict(best_state)
    return model, history


# =============================================================================
# Deployment Optimization: BatchNorm Folding + ONNX FP32/INT8 + Apple CoreML
# =============================================================================

def _fuse_conv1d_bn1d(conv: nn.Conv1d, bn: nn.BatchNorm1d) -> nn.Conv1d:
    """Algebraically fold BatchNorm1d into Conv1d for faster mobile inference & cleaner INT8 quantization."""
    fused = nn.Conv1d(
        in_channels=conv.in_channels,
        out_channels=conv.out_channels,
        kernel_size=conv.kernel_size,
        stride=conv.stride,
        padding=conv.padding,
        dilation=conv.dilation,
        groups=conv.groups,
        bias=True,
    )
    w = conv.weight.detach().clone()
    b = conv.bias.detach().clone() if conv.bias is not None else torch.zeros(conv.out_channels, dtype=w.dtype)

    gamma = bn.weight.detach()
    beta = bn.bias.detach()
    mean = bn.running_mean.detach()
    var = bn.running_var.detach()
    inv_std = gamma / torch.sqrt(var + bn.eps)

    fused.weight.data.copy_(w * inv_std.view(-1, 1, 1))
    fused.bias.data.copy_((b - mean) * inv_std + beta)
    return fused


def fuse_tcn_batchnorm(model: TinyResNet1DTCN) -> TinyResNet1DTCN:
    """Return an eval-mode deep copy with every BatchNorm1d fused into its preceding Conv1d."""
    m = copy.deepcopy(model).cpu().eval()
    m.stem_conv = _fuse_conv1d_bn1d(m.stem_conv, m.stem_bn)
    m.stem_bn = nn.Identity()

    for blk_name in ("block1", "block2", "block3", "block4"):
        blk: ResidualTCNBlock1D = getattr(m, blk_name)
        blk.conv1 = _fuse_conv1d_bn1d(blk.conv1, blk.bn1)
        blk.bn1 = nn.Identity()
        blk.conv2 = _fuse_conv1d_bn1d(blk.conv2, blk.bn2)
        blk.bn2 = nn.Identity()
        blk.drop = nn.Identity()
        if blk.downsample is not None:
            ds_conv, ds_bn = blk.downsample[0], blk.downsample[1]
            blk.downsample = nn.Sequential(_fuse_conv1d_bn1d(ds_conv, ds_bn))
    return m.eval()


class _PerChannelInt8Conv1d(nn.Module):
    """Per-output-channel symmetric INT8 weight-quantized Conv1d (used when onnx pip pkg is absent)."""

    def __init__(self, conv: nn.Conv1d) -> None:
        super().__init__()
        w = conv.weight.detach().float()
        scale = w.abs().amax(dim=(1, 2), keepdim=True).clamp(min=1e-8) / 127.0
        q = torch.round(w / scale).clamp(-127, 127).to(torch.int8)
        self.register_buffer("w_q", q)
        self.register_buffer("w_scale", scale)
        if conv.bias is not None:
            self.register_buffer("bias", conv.bias.detach().float())
        else:
            self.bias = None
        self.stride = conv.stride
        self.padding = conv.padding
        self.dilation = conv.dilation
        self.groups = conv.groups

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        w = self.w_q.to(torch.float32) * self.w_scale
        return F.conv1d(x, w, self.bias, self.stride, self.padding, self.dilation, self.groups)


class _PerChannelInt8Linear(nn.Module):
    """Per-output-channel symmetric INT8 weight-quantized Linear (used when onnx pip pkg is absent)."""

    def __init__(self, linear: nn.Linear) -> None:
        super().__init__()
        w = linear.weight.detach().float()
        scale = w.abs().amax(dim=1, keepdim=True).clamp(min=1e-8) / 127.0
        q = torch.round(w / scale).clamp(-127, 127).to(torch.int8)
        self.register_buffer("w_q", q)
        self.register_buffer("w_scale", scale)
        if linear.bias is not None:
            self.register_buffer("bias", linear.bias.detach().float())
        else:
            self.bias = None

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        w = self.w_q.to(torch.float32) * self.w_scale
        return F.linear(x, w, self.bias)


def _quantize_module_weights_int8(module: nn.Module) -> nn.Module:
    q_mod = copy.deepcopy(module).cpu().eval()
    for name, child in list(q_mod.named_children()):
        if isinstance(child, nn.Conv1d):
            setattr(q_mod, name, _PerChannelInt8Conv1d(child))
        elif isinstance(child, nn.Linear):
            setattr(q_mod, name, _PerChannelInt8Linear(child))
        else:
            setattr(q_mod, name, _quantize_module_weights_int8(child))
    return q_mod


@contextlib.contextmanager
def _torch_onnx_export_compat():
    """
    PyTorch 2.6 unconditionally imports `onnx` inside `_add_onnxscript_fn` even when
    zero custom onnxscript ops exist. If `onnx` is not installed locally, bypass that
    no-op post-pass so libtorch's native C++ ONNX serializer still writes a standard `.onnx` file.
    """
    try:
        import onnx  # noqa: F401
        has_onnx = True
    except ImportError:
        has_onnx = False

    if has_onnx:
        yield True
        return

    from torch.onnx._internal import onnx_proto_utils
    orig = onnx_proto_utils._add_onnxscript_fn
    onnx_proto_utils._add_onnxscript_fn = lambda model_bytes, custom_opsets: model_bytes
    try:
        yield False
    finally:
        onnx_proto_utils._add_onnxscript_fn = orig


def _benchmark_ort_session(
    onnx_path: Path,
    sample_x: np.ndarray,
    ref_disp: np.ndarray,
    ref_cov: np.ndarray,
    runs: int = 120,
    warmup: int = 20,
) -> Dict[str, Any]:
    import onnxruntime as ort

    sess_opts = ort.SessionOptions()
    sess_opts.intra_op_num_threads = 1
    sess_opts.inter_op_num_threads = 1
    sess_opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL

    sess = ort.InferenceSession(str(onnx_path), sess_options=sess_opts, providers=["CPUExecutionProvider"])
    in_name = sess.get_inputs()[0].name

    out_disp, out_cov = sess.run(None, {in_name: sample_x})
    max_diff_disp = float(np.max(np.abs(out_disp - ref_disp)))
    max_diff_cov = float(np.max(np.abs(out_cov - ref_cov)))

    # Latency benchmark on batch=1 (exact mobile 2 Hz inference profile)
    x1 = np.ascontiguousarray(sample_x[:1])
    for _ in range(warmup):
        sess.run(None, {in_name: x1})
    latencies_ms: List[float] = []
    for _ in range(runs):
        t0 = time.perf_counter()
        sess.run(None, {in_name: x1})
        latencies_ms.append((time.perf_counter() - t0) * 1000.0)

    lat_arr = np.asarray(latencies_ms, dtype=np.float64)
    return {
        "file": str(onnx_path),
        "size_bytes": int(onnx_path.stat().st_size),
        "size_mb": round(onnx_path.stat().st_size / (1024.0 * 1024.0), 4),
        "max_abs_diff_disp": max_diff_disp,
        "max_abs_diff_cov": max_diff_cov,
        "latency_p50_ms": round(float(np.percentile(lat_arr, 50)), 4),
        "latency_p95_ms": round(float(np.percentile(lat_arr, 95)), 4),
    }


def export_onnx_fp32_and_int8(
    model: TinyResNet1DTCN,
    out_dir: Path,
    opset_version: int = 17,
) -> Dict[str, Any]:
    """
    Fold BatchNorm -> export `nio_tcn_fp32.onnx` -> quantize to `nio_tcn_int8.onnx` (<0.5 MB)
    and verify both with single-thread ONNX Runtime CPU inference.
    """
    out_dir.mkdir(parents=True, exist_ok=True)
    fp32_path = out_dir / "nio_tcn_fp32.onnx"
    int8_path = out_dir / "nio_tcn_int8.onnx"

    fused = fuse_tcn_batchnorm(model)
    dummy = torch.randn(2, 6, WINDOW_SAMPLES, dtype=torch.float32)

    with torch.no_grad():
        ref_disp_orig, ref_cov_orig = model.cpu().eval()(dummy)
        ref_disp_fused, ref_cov_fused = fused(dummy)
        bn_fuse_diff = float(
            max(
                (ref_disp_orig - ref_disp_fused).abs().max().item(),
                (ref_cov_orig - ref_cov_fused).abs().max().item(),
            )
        )

    export_kwargs = dict(
        opset_version=opset_version,
        input_names=[INPUT_TENSOR_NAME],
        output_names=[OUTPUT_DISPLACEMENT_NAME, OUTPUT_LOG_COVARIANCE_NAME],
        dynamic_axes={
            INPUT_TENSOR_NAME: {0: "batch"},
            OUTPUT_DISPLACEMENT_NAME: {0: "batch"},
            OUTPUT_LOG_COVARIANCE_NAME: {0: "batch"},
        },
    )

    with _torch_onnx_export_compat() as has_onnx:
        torch.onnx.export(fused, dummy, str(fp32_path), do_constant_folding=True, **export_kwargs)

        if has_onnx:
            import onnx
            onnx.checker.check_model(str(fp32_path))

        # --- INT8 Quantization ---
        quant_method = "per_channel_int8_weights"
        if has_onnx:
            try:
                from onnxruntime.quantization import QuantType, quantize_dynamic
                # QUInt8 is natively supported by ORT CPU ConvInteger + MatMulInteger across x86/ARM64
                quantize_dynamic(
                    model_input=str(fp32_path),
                    model_output=str(int8_path),
                    weight_type=QuantType.QUInt8,
                    op_types_to_quantize=["Conv", "MatMul", "Gemm"],
                )
                quant_method = "onnxruntime_quantize_dynamic_quint8"
                # Smoke-test that ORT executes the dynamically quantized graph cleanly
                import onnxruntime as ort
                _s = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])
                _s.run(None, {INPUT_TENSOR_NAME: dummy[:1].numpy()})
            except Exception as exc:
                print(f"[ONNX] quantize_dynamic fallback triggered ({exc}); exporting per-channel INT8 weights.")
                quant_method = "per_channel_int8_weights"

        if quant_method == "per_channel_int8_weights":
            q_model = _quantize_module_weights_int8(fused)
            torch.onnx.export(q_model, dummy, str(int8_path), do_constant_folding=False, **export_kwargs)

    report: Dict[str, Any] = {
        "bn_fusion_max_abs_diff": bn_fuse_diff,
        "quantization_method": quant_method,
        "fp32_path": str(fp32_path),
        "fp32_size_mb": round(fp32_path.stat().st_size / (1024.0 * 1024.0), 4),
        "int8_path": str(int8_path),
        "int8_size_mb": round(int8_path.stat().st_size / (1024.0 * 1024.0), 4),
    }

    try:
        import onnxruntime  # noqa: F401
        sample_np = dummy.numpy()
        ref_d = ref_disp_fused.numpy()
        ref_c = ref_cov_fused.numpy()
        report["ort_fp32"] = _benchmark_ort_session(fp32_path, sample_np, ref_d, ref_c)
        report["ort_int8"] = _benchmark_ort_session(int8_path, sample_np, ref_d, ref_c)
    except ImportError:
        report["ort_verified"] = False
        print("[ONNX] Warning: onnxruntime not installed; skipped ORT CPU verification.")
    else:
        report["ort_verified"] = True

    return report


def export_coreml_mlpackage(
    model: TinyResNet1DTCN,
    out_dir: Path,
    quantize_int8: bool = False,
) -> Dict[str, Any]:
    """
    Export BN-fused Tiny-ResNet1D/TCN directly to Apple CoreML (`NioTcn.mlpackage`)
    for iOS Neural Engine (ANE) execution (<0.5 MB, <0.8 ms).
    """
    try:
        import coremltools as ct
    except ImportError:
        return {
            "exported": False,
            "reason": "coremltools not installed in current Python environment (install `pip install coremltools` on macOS/Colab)",
        }

    out_dir.mkdir(parents=True, exist_ok=True)
    pkg_path = out_dir / "NioTcn.mlpackage"
    if pkg_path.exists():
        shutil.rmtree(pkg_path)

    fused = fuse_tcn_batchnorm(model)
    example_x = torch.randn(1, 6, WINDOW_SAMPLES, dtype=torch.float32)
    with torch.no_grad():
        ref_disp, ref_cov = fused(example_x)

    traced = torch.jit.trace(fused, example_x)
    traced.eval()

    mlmodel = ct.convert(
        traced,
        convert_to="mlprogram",
        minimum_deployment_target=ct.target.iOS16,
        compute_precision=ct.precision.FLOAT16,
        compute_units=ct.ComputeUnit.ALL,
        inputs=[ct.TensorType(name=INPUT_TENSOR_NAME, shape=(1, 6, WINDOW_SAMPLES), dtype=np.float32)],
        outputs=[
            ct.TensorType(name=OUTPUT_DISPLACEMENT_NAME, dtype=np.float32),
            ct.TensorType(name=OUTPUT_LOG_COVARIANCE_NAME, dtype=np.float32),
        ],
    )

    # Optional INT8 affine weight compression via coremltools.optimize
    coreml_precision = "fp16"
    if quantize_int8:
        try:
            import coremltools.optimize.coreml as cto
            op_cfg = cto.OpLinearQuantizerConfig(mode="linear_symmetric", dtype="int8", weight_threshold=512)
            cfg = cto.OptimizationConfig(global_config=op_cfg)
            mlmodel = cto.linear_quantize_weights(mlmodel, config=cfg)
            coreml_precision = "int8_weights_fp16_act"
        except Exception as exc:
            print(f"[CoreML] INT8 weight compression skipped ({exc}); keeping FP16 weights.")

    mlmodel.author = "Sirius.Biotech 2027 — Nav30Min NIO"
    mlmodel.short_description = (
        "Tiny-ResNet1D/TCN Neural Inertial Odometry: (1, 6, 200) 2.0s@100Hz world-gravity IMU -> "
        "2D displacement (dx, dy) + TLIO aleatoric log-covariance (log_var_x, log_var_y, rho)."
    )
    mlmodel.version = "1.0.0"
    mlmodel.save(str(pkg_path))

    total_bytes = sum(p.stat().st_size for p in pkg_path.rglob("*") if p.is_file())
    res: Dict[str, Any] = {
        "exported": True,
        "path": str(pkg_path),
        "precision": coreml_precision,
        "size_bytes": int(total_bytes),
        "size_mb": round(total_bytes / (1024.0 * 1024.0), 4),
    }

    # On macOS, directly verify CoreML predictions & latency on local Apple Silicon / CPU
    if sys.platform == "darwin":
        try:
            pred = mlmodel.predict({INPUT_TENSOR_NAME: example_x.numpy()})
            c_disp = np.asarray(pred[OUTPUT_DISPLACEMENT_NAME])
            c_cov = np.asarray(pred[OUTPUT_LOG_COVARIANCE_NAME])
            res["max_abs_diff_disp"] = float(np.max(np.abs(c_disp - ref_disp.numpy())))
            res["max_abs_diff_cov"] = float(np.max(np.abs(c_cov - ref_cov.numpy())))
            for _ in range(15):
                mlmodel.predict({INPUT_TENSOR_NAME: example_x.numpy()})
            lats = []
            for _ in range(60):
                t0 = time.perf_counter()
                mlmodel.predict({INPUT_TENSOR_NAME: example_x.numpy()})
                lats.append((time.perf_counter() - t0) * 1000.0)
            res["latency_p50_ms"] = round(float(np.percentile(lats, 50)), 4)
            res["latency_p95_ms"] = round(float(np.percentile(lats, 95)), 4)
            res["macos_predict_verified"] = True
        except Exception as exc:
            res["macos_predict_verified"] = False
            res["macos_predict_error"] = str(exc)

    return res


def write_runtime_manifest(
    out_dir: Path,
    model: TinyResNet1DTCN,
    onnx_report: Dict[str, Any],
    coreml_report: Dict[str, Any],
    history: List[EpochMetrics],
    data_manifests: List[Dict[str, Any]],
) -> Path:
    total_params, trainable_params = count_parameters(model)
    manifest = {
        "model_name": "TinyResNet1DTCN",
        "version": "1.0.0",
        "parameters": {
            "total": total_params,
            "trainable": trainable_params,
            "fp16_theoretical_mb": round((total_params * 2) / (1024.0 * 1024.0), 4),
            "int8_theoretical_mb": round(total_params / (1024.0 * 1024.0), 4),
        },
        "io_contract": {
            "sample_rate_hz": SAMPLE_RATE_HZ,
            "window_samples": WINDOW_SAMPLES,
            "window_duration_s": WINDOW_DURATION_S,
            "prediction_horizon_s": WINDOW_DURATION_S,
            "default_stride_samples": DEFAULT_STRIDE_SAMPLES,
            "default_stride_duration_s": DEFAULT_STRIDE_SAMPLES / SAMPLE_RATE_HZ,
            "input_name": INPUT_TENSOR_NAME,
            "input_shape": [1, 6, WINDOW_SAMPLES],
            "input_channels": list(INPUT_CHANNELS),
            "axes": {"x": "right", "y": "forward", "z": "up"},
            "coordinate_frame": "heading-free world-gravity (+z = -g_hat, +y = window-start forward, +x = right, R_rel(t) = Rz(+psi_cw0) @ R(q_grav(t)))",
            "outputs": {
                OUTPUT_DISPLACEMENT_NAME: {
                    "shape": [1, 2],
                    "fields": list(OUTPUT_DISP_NAMES),
                    "units": "meters",
                    "horizon_s": WINDOW_DURATION_S,
                },
                OUTPUT_LOG_COVARIANCE_NAME: {
                    "shape": [1, 3],
                    "fields": list(OUTPUT_COV_NAMES),
                    "bounds": {"log_var": [LOG_VAR_MIN, LOG_VAR_MAX], "rho": [-RHO_MAX, RHO_MAX]},
                    "decode_formula": "covXX=exp(clamp(u0,-8,4)); covYY=exp(clamp(u1,-8,4)); covXY=clamp(u2,-0.95,0.95)*sqrt(covXX*covYY)",
                },
            },
        },
        "exports": {
            "onnx": onnx_report,
            "coreml": coreml_report,
        },
        "datasets": data_manifests,
        "final_metrics": asdict(history[-1]) if history else None,
    }
    meta_path = out_dir / "nio_tcn_meta.json"
    meta_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    return meta_path


# =============================================================================
# End-to-End Local Self-Test (`--dry-run-self-test`)
# =============================================================================

def run_dry_run_self_test(
    out_dir: Optional[Path] = None,
    export_coreml: bool = True,
    coreml_int8: bool = False,
    seed: int = 42,
) -> int:
    """
    Verify every invariant locally right now:
      1. Tiny-ResNet1D/TCN parameter count (~180K) & FP16 footprint (<0.7 MB)
      2. Forward pass shapes, finite values, SPD covariance & exact Cholesky reconstruction
      3. S24 Ultra Scanner (`floor2_align.json` + `imu_mag_baro.jsonl`) round-trip ingestion
      4. Exact TLIO Multivariate Gaussian NLL + MSE convergence on synthetic pedestrian walks
      5. BN-fusion parity + ONNX FP32 & ONNX INT8 (<0.5 MB) export + ORT single-thread CPU latency
      6. Apple CoreML (`NioTcn.mlpackage`) export (when coremltools is available)
    """
    seed_everything(seed)
    t_start_all = time.perf_counter()
    use_temp_dir = out_dir is None
    work_dir = Path(tempfile.mkdtemp(prefix="nio_tcn_selftest_")) if use_temp_dir else out_dir
    work_dir.mkdir(parents=True, exist_ok=True)

    print("=" * 78)
    print("Nav30Min Tiny-ResNet1D/TCN — Dry-Run Self-Test")
    print("=" * 78)

    try:
        # --- CHECK 1: Architecture & Parameter Budget ---
        model = TinyResNet1DTCN()
        total_params, trainable_params = count_parameters(model)
        fp16_mb = (total_params * 2) / (1024.0 * 1024.0)
        print(f"[1/6] Model params: {total_params:,} (trainable={trainable_params:,}, FP16={fp16_mb:.3f} MB)")
        assert 150_000 <= total_params <= 210_000, f"Expected ~180K params, got {total_params}"
        assert fp16_mb < 0.70, f"FP16 size {fp16_mb:.3f} MB exceeds 0.70 MB budget"

        # --- CHECK 2: Forward Pass, SPD Covariance & Cholesky Factor ---
        model.eval()
        probe_x = torch.randn(4, 6, WINDOW_SAMPLES)
        with torch.no_grad():
            p_disp, p_cov = model(probe_x)
            Sigma = reconstruct_covariance_2x2(p_cov)
            L = reconstruct_cholesky_2x2(p_cov)
            recon_err = float((L @ L.transpose(-1, -2) - Sigma).abs().max().item())
            eigvals = torch.linalg.eigvalsh(Sigma)
        assert p_disp.shape == (4, 2), f"Bad disp shape: {p_disp.shape}"
        assert p_cov.shape == (4, 3), f"Bad cov shape: {p_cov.shape}"
        assert torch.isfinite(p_disp).all() and torch.isfinite(p_cov).all(), "Non-finite forward output"
        assert float(eigvals.min().item()) > 0.0, f"Non-SPD covariance: min eig={eigvals.min().item()}"
        assert recon_err < 1e-5, f"Cholesky mismatch: {recon_err}"
        print(
            f"[2/6] Forward pass OK: disp={tuple(p_disp.shape)}, cov={tuple(p_cov.shape)}, "
            f"min_eig={eigvals.min().item():.5f} > 0, cholesky_err={recon_err:.2e}"
        )

        # --- CHECK 3: S24 Ultra Scanner Round-Trip Loader (Zero Manual Labeling) ---
        mock_s24_dir = work_dir / "mock_s24_session"
        write_mock_s24_session(mock_s24_dir, duration_s=12.0, seed=seed + 7)
        s24_x, s24_y, s24_meta = load_s24_scanner_session(mock_s24_dir)
        assert s24_meta["pose_source"] == "transforms.json", f"Expected transforms.json, got {s24_meta['pose_source']}"
        assert s24_meta["attitude_source"] == "game_rotation_vector_slerp", (
            f"Expected game_rotation_vector_slerp, got {s24_meta['attitude_source']}"
        )
        assert s24_x.ndim == 3 and s24_x.shape[1:] == (6, WINDOW_SAMPLES), f"Bad S24 window shape: {s24_x.shape}"
        assert s24_y.ndim == 2 and s24_y.shape[1] == 2 and len(s24_x) >= 15, f"Too few S24 windows: {len(s24_x)}"
        mean_disp_m = float(np.linalg.norm(s24_y, axis=-1).mean())
        mean_dx = float(s24_y[:, 0].mean())
        mean_dy = float(s24_y[:, 1].mean())
        assert 1.5 < mean_disp_m < 3.5, f"Unexpected 2.0s walk displacement {mean_disp_m:.2f} m (expected ~2.5 m)"
        assert mean_dy > 1.5 and abs(mean_dx) < 0.8, (
            f"Forward motion must map to +Y (got mean dx={mean_dx:.2f} m, dy={mean_dy:.2f} m)"
        )
        print(
            f"[3/6] S24 Scanner loader OK: {len(s24_x)} windows ({s24_meta['duration_s']}s, "
            f"poses={s24_meta['pose_source']}, attitude={s24_meta['attitude_source']}, "
            f"mean_2s_disp={mean_disp_m:.2f} m, dx={mean_dx:+.2f}, dy={mean_dy:+.2f})"
        )

        # --- CHECK 4: TLIO NLL + MSE Convergence on Physics-Coupled Synthetic Walks ---
        print("[4/6] Training Tiny-ResNet1D/TCN on synthetic pedestrian walks (MSE warmup + TLIO NLL)...")
        tr_x, tr_y = generate_synthetic_pedestrian_windows(num_windows=768, seed=seed + 1)
        va_x, va_y = generate_synthetic_pedestrian_windows(num_windows=192, seed=seed + 2)
        tr_ds = InertialWindowDataset(tr_x, tr_y, augment=True)
        va_ds = InertialWindowDataset(va_x, va_y, augment=False)

        baseline_rmse = float(np.sqrt(np.mean(np.sum(va_y ** 2, axis=-1))))
        device = torch.device("cpu")
        model, history = train_model(
            model=model,
            train_ds=tr_ds,
            val_ds=va_ds,
            device=device,
            epochs=18,
            mse_warmup_epochs=4,
            batch_size=64,
            lr=3e-3,
            weight_decay=1e-4,
            mse_weight=1.0,
            nll_weight=1.0,
            verbose=True,
        )

        init_nll = history[0].val_nll
        final_nll = history[-1].val_nll
        best_nll = min(h.val_nll for h in history)
        init_rmse = history[0].val_rmse_2d
        final_rmse = history[-1].val_rmse_2d
        best_rmse = min(h.val_rmse_2d for h in history)

        assert best_nll < init_nll - 1.0, f"NLL failed to converge: init={init_nll:.3f}, best={best_nll:.3f}"
        assert best_rmse < baseline_rmse * 0.45, (
            f"Displacement RMSE failed to converge strongly: best={best_rmse:.3f}m vs baseline={baseline_rmse:.3f}m"
        )
        print(
            f"      Convergence PASS: val_nll {init_nll:+.3f} -> {final_nll:+.3f} (best {best_nll:+.3f}), "
            f"val_rmse2d {init_rmse:.3f}m -> {final_rmse:.3f}m (best {best_rmse:.3f}m vs zero-pred {baseline_rmse:.3f}m)"
        )

        # --- CHECK 5: BN-Fusion + ONNX FP32 & ONNX INT8 (<0.5 MB) Export + ORT Latency ---
        export_dir = work_dir / "exports"
        onnx_report = export_onnx_fp32_and_int8(model, export_dir, opset_version=17)
        assert onnx_report["bn_fusion_max_abs_diff"] < 1e-4, f"BN fusion drift: {onnx_report['bn_fusion_max_abs_diff']}"
        assert onnx_report["int8_size_mb"] < 0.50, f"INT8 ONNX too large: {onnx_report['int8_size_mb']} MB"
        if onnx_report.get("ort_verified"):
            assert onnx_report["ort_fp32"]["max_abs_diff_disp"] < 1e-4
            assert onnx_report["ort_fp32"]["max_abs_diff_cov"] < 1e-4
            assert onnx_report["ort_int8"]["max_abs_diff_disp"] < 0.15
            assert onnx_report["ort_int8"]["max_abs_diff_cov"] < 0.25
            print(
                f"[5/6] ONNX Export PASS: FP32={onnx_report['fp32_size_mb']:.3f} MB "
                f"(p50={onnx_report['ort_fp32']['latency_p50_ms']:.3f} ms), "
                f"INT8={onnx_report['int8_size_mb']:.3f} MB [<0.5 MB] "
                f"(method={onnx_report['quantization_method']}, "
                f"p50={onnx_report['ort_int8']['latency_p50_ms']:.3f} ms, "
                f"disp_diff={onnx_report['ort_int8']['max_abs_diff_disp']:.4f} m)"
            )
        else:
            print(
                f"[5/6] ONNX Export PASS (ORT absent): FP32={onnx_report['fp32_size_mb']:.3f} MB, "
                f"INT8={onnx_report['int8_size_mb']:.3f} MB"
            )

        # --- CHECK 6: Apple CoreML Export (`NioTcn.mlpackage`) ---
        if export_coreml:
            coreml_report = export_coreml_mlpackage(model, export_dir, quantize_int8=coreml_int8)
            if coreml_report.get("exported"):
                assert coreml_report["size_mb"] < 0.70, f"CoreML package too large: {coreml_report['size_mb']} MB"
                lat_str = (
                    f", macOS p50={coreml_report['latency_p50_ms']:.3f} ms"
                    if coreml_report.get("macos_predict_verified")
                    else ""
                )
                print(
                    f"[6/6] CoreML Export PASS: NioTcn.mlpackage={coreml_report['size_mb']:.3f} MB "
                    f"(precision={coreml_report['precision']}{lat_str})"
                )
            else:
                print(f"[6/6] CoreML Export SKIPPED (optional locally): {coreml_report['reason']}")
        else:
            coreml_report = {"exported": False, "reason": "disabled via --no-coreml"}
            print("[6/6] CoreML Export SKIPPED (--no-coreml)")

        meta_path = write_runtime_manifest(export_dir, model, onnx_report, coreml_report, history, [s24_meta])
        elapsed = time.perf_counter() - t_start_all
        print("=" * 78)
        print(f"ALL SELF-TEST CHECKS PASSED in {elapsed:.2f}s! Manifest: {meta_path}")
        print("=" * 78)
        return 0
    finally:
        if use_temp_dir and work_dir.exists():
            shutil.rmtree(work_dir, ignore_errors=True)


# =============================================================================
# CLI Entrypoint (Full Training / Fine-Tuning + Direct Mobile Export)
# =============================================================================

def build_arg_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        description="Nav30Min Tiny-ResNet1D/TCN Neural Inertial Odometry Trainer & ONNX/CoreML Exporter"
    )
    p.add_argument("--dry-run-self-test", action="store_true", help="Run full local verification self-test and exit 0")
    p.add_argument("--s24-sessions-dir", type=Path, default=None, help="Directory with S24 Scanner sessions (floor2_align.json + imu_mag_baro.jsonl)")
    p.add_argument("--ronin-dir", type=Path, default=None, help="Directory with public RoNIN HDF5 sequences")
    p.add_argument("--tlio-dir", type=Path, default=None, help="Directory with public TLIO sequences")
    p.add_argument("--synthetic-windows", type=int, default=0, help="Optional extra synthetic pedestrian windows to mix in")
    p.add_argument("--resume", type=Path, default=None, help="Pretrained checkpoint (.pt) for fine-tuning on S24 sessions")
    p.add_argument("--out-dir", type=Path, default=None, help="Output directory for checkpoints, ONNX INT8, and CoreML mlpackage")
    p.add_argument("--epochs", type=int, default=60, help="Total training epochs")
    p.add_argument("--mse-warmup-epochs", type=int, default=12, help="Initial MSE warmup epochs before full TLIO NLL")
    p.add_argument("--batch-size", type=int, default=256, help="Mini-batch size")
    p.add_argument("--lr", type=float, default=1e-3, help="Initial AdamW learning rate")
    p.add_argument("--weight-decay", type=float, default=1e-4, help="AdamW weight decay")
    p.add_argument("--mse-weight", type=float, default=1.0, help="MSE loss weight alongside TLIO Gaussian NLL")
    p.add_argument("--nll-weight", type=float, default=1.0, help="TLIO Gaussian NLL loss weight")
    p.add_argument("--stride-samples", type=int, default=DEFAULT_STRIDE_SAMPLES, help="Window stride at 100 Hz (50 = 0.5 s)")
    p.add_argument("--val-split", type=float, default=0.15, help="Fraction of windows reserved for contiguous validation split")
    p.add_argument("--device", type=str, default="auto", help="Training device: auto | cuda | mps | cpu")
    p.add_argument("--num-workers", type=int, default=0, help="DataLoader workers")
    p.add_argument("--seed", type=int, default=42, help="Random seed")
    p.add_argument("--no-coreml", action="store_true", help="Skip CoreML export")
    p.add_argument("--coreml-int8", action="store_true", help="Apply INT8 linear weight quantization to CoreML mlpackage")
    p.add_argument("--require-coreml", action="store_true", help="Fail with non-zero exit if coremltools export cannot run")
    return p


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_arg_parser().parse_args(argv)

    if args.dry_run_self_test:
        return run_dry_run_self_test(
            out_dir=args.out_dir,
            export_coreml=not args.no_coreml,
            coreml_int8=args.coreml_int8,
            seed=args.seed,
        )

    seed_everything(args.seed)
    device = resolve_device(args.device)
    out_dir = args.out_dir or Path("./nio_tcn_out")
    out_dir.mkdir(parents=True, exist_ok=True)

    # 1. Load real datasets (S24 Ultra Scanner + RoNIN + TLIO) and optional synthetic mix
    x_real, y_real, data_manifests = discover_and_load_datasets(
        s24_dir=args.s24_sessions_dir,
        ronin_dir=args.ronin_dir,
        tlio_dir=args.tlio_dir,
        window_samples=WINDOW_SAMPLES,
        stride_samples=args.stride_samples,
    )

    x_parts = [x_real] if len(x_real) > 0 else []
    y_parts = [y_real] if len(y_real) > 0 else []
    if args.synthetic_windows > 0:
        sx, sy = generate_synthetic_pedestrian_windows(args.synthetic_windows, seed=args.seed)
        x_parts.append(sx)
        y_parts.append(sy)
        data_manifests.append({"source": "synthetic_pedestrian", "num_windows": int(len(sx))})

    if not x_parts:
        print(
            "ERROR: No training data supplied. Pass --s24-sessions-dir, --ronin-dir, --tlio-dir, "
            "--synthetic-windows N, or run --dry-run-self-test.",
            file=sys.stderr,
        )
        return 2

    X_all = np.concatenate(x_parts, axis=0)
    Y_all = np.concatenate(y_parts, axis=0)
    n_total = len(X_all)

    # Contiguous tail split (prevents temporal overlap leakage between train and val windows!)
    n_val = max(1, int(round(n_total * args.val_split)))
    n_train = n_total - n_val
    if n_train < 2:
        print(f"ERROR: Too few windows ({n_total}) for train/val split.", file=sys.stderr)
        return 2

    train_ds = InertialWindowDataset(X_all[:n_train], Y_all[:n_train], augment=True)
    val_ds = InertialWindowDataset(X_all[n_train:], Y_all[n_train:], augment=False)

    model = TinyResNet1DTCN()
    if args.resume is not None and args.resume.exists():
        ckpt = torch.load(args.resume, map_location="cpu", weights_only=True)
        state = ckpt["model_state_dict"] if isinstance(ckpt, dict) and "model_state_dict" in ckpt else ckpt
        model.load_state_dict(state, strict=True)
        print(f"Loaded pretrained weights for fine-tuning from {args.resume}")

    total_params, _ = count_parameters(model)
    print(
        f"Training TinyResNet1DTCN ({total_params:,} params) on {device} | "
        f"train={n_train:,} windows, val={n_val:,} windows | sources={len(data_manifests)}"
    )

    model, history = train_model(
        model=model,
        train_ds=train_ds,
        val_ds=val_ds,
        device=device,
        epochs=args.epochs,
        mse_warmup_epochs=args.mse_warmup_epochs,
        batch_size=args.batch_size,
        lr=args.lr,
        weight_decay=args.weight_decay,
        mse_weight=args.mse_weight,
        nll_weight=args.nll_weight,
        num_workers=args.num_workers,
        verbose=True,
    )

    # Save PyTorch checkpoint
    ckpt_path = out_dir / "nio_tcn_best.pt"
    torch.save(
        {
            "model_state_dict": model.cpu().state_dict(),
            "total_params": total_params,
            "history": [asdict(h) for h in history],
            "args": {k: str(v) if isinstance(v, Path) else v for k, v in vars(args).items()},
        },
        ckpt_path,
    )

    # Export ONNX FP32 + INT8 & Apple CoreML
    onnx_report = export_onnx_fp32_and_int8(model, out_dir, opset_version=17)
    coreml_report = (
        {"exported": False, "reason": "disabled via --no-coreml"}
        if args.no_coreml
        else export_coreml_mlpackage(model, out_dir, quantize_int8=args.coreml_int8)
    )
    if args.require_coreml and not coreml_report.get("exported"):
        print(f"ERROR: CoreML export required but unavailable: {coreml_report}", file=sys.stderr)
        return 3

    meta_path = write_runtime_manifest(out_dir, model, onnx_report, coreml_report, history, data_manifests)
    print(f"Saved checkpoint: {ckpt_path}")
    print(f"Saved ONNX INT8 : {onnx_report['int8_path']} ({onnx_report['int8_size_mb']:.3f} MB)")
    if coreml_report.get("exported"):
        print(f"Saved CoreML    : {coreml_report['path']} ({coreml_report['size_mb']:.3f} MB)")
    print(f"Saved Manifest  : {meta_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
