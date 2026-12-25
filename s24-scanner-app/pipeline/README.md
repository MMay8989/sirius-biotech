# Sirius.Biotech 2027 — S24 Ultra Reconstruction, Radio & Geomagnetic Pipeline

Complete server / Google Colab A100 offline reconstruction & map-building pipeline for Samsung Galaxy S24 Ultra (`SM-S928B`) Floor-2 venue capture sessions.

## Pipeline Scripts

| Script | Purpose | Key Outputs |
| :--- | :--- | :--- |
| [`reconstruct_floor2_3d.py`](./reconstruct_floor2_3d.py) | Ingests S24 Ultra session (`transforms.json`, `frames/`, `depth/`, `conf/`, `floor2_align.json`), solves exact Umeyama/Gravity-Locked `Sim(3)` alignment to `floor2.bin` (`meta.json` origin `[200, 110]`, `elev=5.25 m`), runs Path 1 (Mobile-First Textured Metric Mesh) + Path 2 (Photoreal 3DGS). | `floor2_scanned_3d.glb` (`< 15 MB`), `floor2_scanned_3d.splat` & `.spz` (`< 20 MB`), `floor2_scan_manifest.json`, `alignment_report.json`, aligned COLMAP & Nerfstudio poses |
| [`build_radio_and_mag_maps.py`](./build_radio_and_mag_maps.py) | Consumes the same walk's `floor2_align.json`, `wifi_scans.jsonl`, and `imu_mag_baro.jsonl`; interpolates exact Floor-2 `(lx, ly)` for every Wi-Fi scan and magnetometer sample. | `wifi_radio_map.json` (ready for `RadioMap.loadPacked()`, `DevWifiOnlyLocator`, & Hybrid mode) + `magnetic_field_map.bin` (`1.0 m` 2D grid of `(|B|, B_horiz, B_vert)` for iOS zero-permission localization) |

## Canonical Coordinate Frame Invariants

- **Floor2LocalMetric (Right-Handed, Z-Up):** origin `(0, 0, 0)` = `meta.json["center"] = [200.0, 110.0]`, `elev = 5.25 m`, bbox `[-147.5, -80.3] .. [162.4, 204.4]`.
- **glTF 2.0 / Three.js / Filament Y-Up:** `gx = lx, gy = lz, gz = -ly` ($\det(\mathbf{M}_{Z \to Y}) = +1$, no mirroring, preserves CCW winding and 3DGS quaternions).
- **PlanAbsolute (`nav2.u16` / `RadioMap`):** `ax = lx + 200.0`, `ay = ly + 110.0`.

## Quick Start

### 1. Local Zero-GPU Verification (CPU)
```bash
python3 -m py_compile reconstruct_floor2_3d.py build_radio_and_mag_maps.py
python3 reconstruct_floor2_3d.py --synthetic-self-test
python3 build_radio_and_mag_maps.py --synthetic-self-test
```

### 2. Google Colab A100 Production Run
```bash
python3 reconstruct_floor2_3d.py \
  --session-dir /content/s24_floor2_session \
  --out-dir /content/floor2_3d_out \
  --meta-json ../../composeApp/src/androidMain/assets/map/meta.json \
  --floor2-bin ../../composeApp/src/androidMain/assets/map/floor2.bin \
  --paths both \
  --mesh-backend 2dgs \
  --gs-backend auto \
  --atlas-size 2048 \
  --max-tris 80000 \
  --max-splats 350000

python3 build_radio_and_mag_maps.py \
  --session-dir /content/s24_floor2_session \
  --out-dir /content/floor2_maps_out \
  --meta-json ../../composeApp/src/androidMain/assets/map/meta.json \
  --nav2-u16 ../../composeApp/src/androidMain/assets/map/nav2.u16 \
  --mag-res-m 1.0 \
  --wifi-bin-m 1.5
```

## Binary Format: `magnetic_field_map.bin` (`MAG2` v1 — KMP/iOS Native)

Byte-for-byte compatible with `ru.siriusbiotech.nav30.GeomagneticFieldMap.fromBinaryBytes()` in `indoor-nav-nextgen/kmp-core`:

- **44-byte Little-Endian Header (`<4sHHHHii3d`):**
  `magic="MAG2"`, `version=1`, `channels=2` (`B_vert`, `B_horiz` in $\mu\text{T}$; lossless total field $|B| = \sqrt{B_v^2 + B_h^2}$), `dtype=1` (`float32`, or `2` for `float16` via `--mag-fp16`), `floorNumber=2`, `cols=311`, `rows=286`, `x0=52.0` (absolute plan West edge), `y1=315.0` (absolute plan North edge; row 0 = North, identical to `nav2.u16`), `res=1.0` m/cell.
- **Payload:**
  `float32[rows, cols, 2]` (or `float16` with `--mag-fp16`) interleaved `(B_vert, B_horiz)` in microtesla ($\mu\text{T}$), with `NaN` for unmapped far cells (`> 8 m` from surveyed walk). Companion `magnetic_field_map.meta.json` stores `(|B|, B_horiz, B_vert)` statistics, Sirius IGRF-14 baseline, barometer reference, CRC32, and SHA-256.
