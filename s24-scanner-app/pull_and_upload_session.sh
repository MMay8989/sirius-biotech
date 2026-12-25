#!/usr/bin/env bash
# =============================================================================
# pull_and_upload_session.sh
#
# Automated pipeline to:
#   1. Auto-detect Samsung Galaxy S24 Ultra (default R5CX52CWN0K) & scanner session
#   2. `adb pull` the Floor-2 capture session (RGB + 16-bit Depth + Hero UW +
#      200 Hz IMU/Mag/Baro + Wi-Fi/RTT + floor2_align.json)
#   3. Run automated Python 3 integrity & QA checks (counts, Hz, Wi-Fi cadence,
#      Floor-2 alignment RMS, SHA-256 checksums) -> writes `pull_manifest.json`
#   4. Pack a fast single-file `.tar.gz` (avoids 3,500x Drive API file overhead)
#   5. Upload directly to Google Drive (Drive for Desktop / `gdrive` CLI /
#      `rclone`) and/or a live Google Colab A100 SSH tunnel, then print the
#      exact ready-to-paste Colab A100 extraction & training cell.
#
# Compatible with macOS stock Bash 3.2+ and Linux Bash 4+.
# =============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEFAULT_SERIAL="R5CX52CWN0K"
DEFAULT_PACKAGE="ru.siriusbiotech.scanner"
DEFAULT_OUT_DIR="${SCRIPT_DIR}/pulled_sessions"
DEFAULT_DRIVE_FOLDER="SiriusBiotech2027/floor2_scans"

# CLI defaults
SERIAL="${S24_SERIAL:-}"
PACKAGE="${S24_SCANNER_PACKAGE:-}"
REMOTE_DIR="${S24_REMOTE_SESSIONS_DIR:-}"
SESSION_ID="latest"
LOCAL_SESSION_OVERRIDE=""
OUT_DIR="${S24_OUT_DIR:-${DEFAULT_OUT_DIR}}"
UPLOAD_BACKEND="auto"          # auto | drive-desktop | gdrive-cli | rclone | colab-ssh | none
DRIVE_FOLDER="${S24_DRIVE_FOLDER:-${DEFAULT_DRIVE_FOLDER}}"
GDRIVE_PARENT_ID="${S24_GDRIVE_PARENT_ID:-}"
RCLONE_REMOTE="${S24_RCLONE_REMOTE:-}"
COLAB_SSH_TARGET="${S24_COLAB_SSH:-}"
ARCHIVE_MODE="tar.gz"          # tar.gz | zip | none
LIST_ONLY=0
SKIP_VALIDATE=0
STRICT_QA=0
DRY_RUN=0
PRUNE_REMOTE=0

# Colors (disabled if non-TTY)
if [[ -t 1 ]]; then
  C_RESET="\033[0m"
  C_BOLD="\033[1m"
  C_GREEN="\033[0;32m"
  C_YELLOW="\033[0;33m"
  C_RED="\033[0;31m"
  C_CYAN="\033[0;36m"
else
  C_RESET="" C_BOLD="" C_GREEN="" C_YELLOW="" C_RED="" C_CYAN=""
fi

log_info()  { printf "%b[INFO]%b  %s\n" "${C_CYAN}" "${C_RESET}" "$*"; }
log_ok()    { printf "%b[OK]%b    %s\n" "${C_GREEN}" "${C_RESET}" "$*"; }
log_warn()  { printf "%b[WARN]%b  %s\n" "${C_YELLOW}" "${C_RESET}" "$*" >&2; }
log_err()   { printf "%b[ERR]%b   %s\n" "${C_RED}" "${C_RESET}" "$*" >&2; }
die()       { log_err "$*"; exit 1; }

usage() {
  cat <<'EOF'
Usage: pull_and_upload_session.sh [OPTIONS]

Pull a Floor-2 capture session from Samsung Galaxy S24 Ultra via ADB, run QA
validation + checksums, bundle a fast Colab-ready archive, and upload directly
to Google Drive / Colab A100.

Options:
  --list                        List available sessions on the connected S24 Ultra and exit
  --session <id|latest>         Session folder name to pull (default: latest)
  --local-session <path>        Skip `adb pull` and validate/archive/upload an existing local folder
  --serial <adb_serial>         ADB serial (default: auto-detect, prefers R5CX52CWN0K)
  --package <app_id>            Android package ID (default: auto from app/build.gradle.kts or ru.siriusbiotech.scanner)
  --remote-dir <android_path>   Override remote sessions directory on device
  --out-dir <local_dir>         Local staging directory (default: s24-scanner-app/pulled_sessions)
  --upload <backend>            Upload backend: auto | drive-desktop | gdrive-cli | rclone | colab-ssh | none (default: auto)
  --drive-folder <rel_path>     Relative folder inside Google Drive My Drive (default: SiriusBiotech2027/floor2_scans)
  --gdrive-parent-id <id>       Optional explicit Google Drive folder ID for `gdrive` CLI
  --rclone-remote <remote:dir>  Explicit rclone destination (e.g., gdrive:SiriusBiotech2027/floor2_scans)
  --colab-ssh <host:dir>        Direct rsync target over SSH to live Colab A100 (e.g., sbs-colab:/tmp/verdant_stage/floor2_scans)
  --archive <tar.gz|zip|none>   Archive format for fast Drive upload (default: tar.gz)
  --skip-validate               Skip post-pull Python QA validation
  --strict                      Abort upload if QA validation reports any errors
  --prune-remote                Delete remote session from phone ONLY after verified pull + upload (prompts unless YES)
  --dry-run                     Print resolved device/paths/commands without copying or uploading
  -h, --help                    Show this help message

Examples:
  ./pull_and_upload_session.sh --list
  ./pull_and_upload_session.sh
  ./pull_and_upload_session.sh --session s24_floor2_20270518_071500 --upload gdrive-cli
  ./pull_and_upload_session.sh --local-session ./pulled_sessions/s24_floor2_20270518_071500 --colab-ssh sbs-colab:/tmp/verdant_stage/floor2_scans
EOF
}

# -----------------------------------------------------------------------------
# Argument parsing
# -----------------------------------------------------------------------------
while [[ $# -gt 0 ]]; do
  case "$1" in
    --list)             LIST_ONLY=1; shift ;;
    --session)          [[ $# -ge 2 ]] || die "--session requires a value"; SESSION_ID="$2"; shift 2 ;;
    --local-session)    [[ $# -ge 2 ]] || die "--local-session requires a path"; LOCAL_SESSION_OVERRIDE="$2"; shift 2 ;;
    --serial)           [[ $# -ge 2 ]] || die "--serial requires a value"; SERIAL="$2"; shift 2 ;;
    --package)          [[ $# -ge 2 ]] || die "--package requires a value"; PACKAGE="$2"; shift 2 ;;
    --remote-dir)       [[ $# -ge 2 ]] || die "--remote-dir requires a path"; REMOTE_DIR="$2"; shift 2 ;;
    --out-dir)          [[ $# -ge 2 ]] || die "--out-dir requires a path"; OUT_DIR="$2"; shift 2 ;;
    --upload)           [[ $# -ge 2 ]] || die "--upload requires a backend"; UPLOAD_BACKEND="$2"; shift 2 ;;
    --drive-folder)     [[ $# -ge 2 ]] || die "--drive-folder requires a path"; DRIVE_FOLDER="$2"; shift 2 ;;
    --gdrive-parent-id) [[ $# -ge 2 ]] || die "--gdrive-parent-id requires an ID"; GDRIVE_PARENT_ID="$2"; shift 2 ;;
    --rclone-remote)    [[ $# -ge 2 ]] || die "--rclone-remote requires remote:path"; RCLONE_REMOTE="$2"; shift 2 ;;
    --colab-ssh)        [[ $# -ge 2 ]] || die "--colab-ssh requires host:path"; COLAB_SSH_TARGET="$2"; shift 2 ;;
    --archive)          [[ $# -ge 2 ]] || die "--archive requires tar.gz|zip|none"; ARCHIVE_MODE="$2"; shift 2 ;;
    --skip-validate)    SKIP_VALIDATE=1; shift ;;
    --strict)           STRICT_QA=1; shift ;;
    --prune-remote)     PRUNE_REMOTE=1; shift ;;
    --dry-run)          DRY_RUN=1; shift ;;
    -h|--help)          usage; exit 0 ;;
    *)                  die "Unknown argument: $1 (use --help)" ;;
  esac
done

case "${ARCHIVE_MODE}" in
  tar.gz|zip|none) ;;
  *) die "Invalid --archive mode '${ARCHIVE_MODE}'. Expected: tar.gz | zip | none" ;;
esac

case "${UPLOAD_BACKEND}" in
  auto|drive-desktop|gdrive-cli|rclone|colab-ssh|none) ;;
  *) die "Invalid --upload backend '${UPLOAD_BACKEND}'. Expected: auto | drive-desktop | gdrive-cli | rclone | colab-ssh | none" ;;
esac

# -----------------------------------------------------------------------------
# Tool discovery helpers
# -----------------------------------------------------------------------------
find_adb() {
  if [[ -n "${ADB:-}" && -x "${ADB}" ]]; then
    echo "${ADB}"; return 0
  fi
  if command -v adb >/dev/null 2>&1; then
    command -v adb; return 0
  fi
  local p
  for p in \
    "/opt/homebrew/bin/adb" \
    "/usr/local/bin/adb" \
    "${HOME}/Library/Android/sdk/platform-tools/adb" \
    "${HOME}/Android/Sdk/platform-tools/adb"
  do
    if [[ -x "$p" ]]; then
      echo "$p"; return 0
    fi
  done
  return 1
}

detect_package_name() {
  if [[ -n "${PACKAGE}" ]]; then
    echo "${PACKAGE}"; return 0
  fi
  local gradle_file="${SCRIPT_DIR}/app/build.gradle.kts"
  if [[ -f "${gradle_file}" ]]; then
    local parsed
    parsed="$(sed -n 's/.*applicationId[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' "${gradle_file}" | head -n 1 || true)"
    if [[ -n "${parsed}" ]]; then
      echo "${parsed}"; return 0
    fi
  fi
  echo "${DEFAULT_PACKAGE}"
}

detect_adb_serial() {
  local adb_bin="$1"
  if [[ -n "${SERIAL}" ]]; then
    local st
    st="$("${adb_bin}" -s "${SERIAL}" get-state 2>/dev/null || true)"
    if [[ "${st}" != "device" ]]; then
      die "ADB device '${SERIAL}' is not online (state='${st:-not found}'). Connect Galaxy S24 Ultra via USB-C and authorize USB Debugging."
    fi
    echo "${SERIAL}"; return 0
  fi

  local devices_raw
  devices_raw="$("${adb_bin}" devices | awk 'NR>1 && $2=="device" {print $1}')"
  if [[ -z "${devices_raw}" ]]; then
    log_err "No online ADB devices detected."
    "${adb_bin}" devices -l >&2 || true
    die "Plug Galaxy S24 Ultra (${DEFAULT_SERIAL}) into USB-C, unlock screen, and accept USB Debugging."
  fi

  # Prefer default S24 Ultra serial if present
  if printf "%s\n" "${devices_raw}" | grep -qx "${DEFAULT_SERIAL}"; then
    echo "${DEFAULT_SERIAL}"; return 0
  fi

  local count
  count="$(printf "%s\n" "${devices_raw}" | wc -l | tr -d ' ')"
  if [[ "${count}" -eq 1 ]]; then
    printf "%s\n" "${devices_raw}" | head -n 1; return 0
  fi

  log_err "Multiple ADB devices connected:"
  "${adb_bin}" devices -l >&2
  die "Specify which device to pull from using --serial <id>."
}

detect_remote_sessions_dir() {
  local adb_bin="$1"
  local serial="$2"
  local pkg="$3"

  if [[ -n "${REMOTE_DIR}" ]]; then
    echo "${REMOTE_DIR}"; return 0
  fi

  # Probe candidate directories on the phone in priority order
  local candidates=(
    "/sdcard/Android/data/${pkg}/files/sessions"
    "/sdcard/Android/data/${pkg}/files/scans"
    "/sdcard/Android/data/${pkg}/files"
    "/sdcard/Documents/SiriusScanner/sessions"
    "/sdcard/Documents/SiriusScanner"
    "/sdcard/Documents/S24Scanner/sessions"
    "/sdcard/Documents/S24Scanner"
    "/sdcard/Download/SiriusScanner"
  )

  # Also probe any other installed *scanner* package if the primary has no sessions yet
  local extra_pkg
  extra_pkg="$("${adb_bin}" -s "${serial}" shell "pm list packages 2>/dev/null" | tr -d '\r' | sed 's/^package://' | grep -iE 'sirius.*scan|biotech.*scan|s24.*scan' | head -n 1 || true)"
  if [[ -n "${extra_pkg}" && "${extra_pkg}" != "${pkg}" ]]; then
    candidates+=(
      "/sdcard/Android/data/${extra_pkg}/files/sessions"
      "/sdcard/Android/data/${extra_pkg}/files"
    )
  fi

  local d has_child
  for d in "${candidates[@]}"; do
    has_child="$("${adb_bin}" -s "${serial}" shell "if [ -d '${d}' ]; then ls -1 '${d}' 2>/dev/null | head -n 1; fi" | tr -d '\r' || true)"
    if [[ -n "${has_child}" ]]; then
      echo "${d}"; return 0
    fi
  done

  # Return the primary existing directory even if currently empty
  for d in "${candidates[@]}"; do
    if "${adb_bin}" -s "${serial}" shell "[ -d '${d}' ]" >/dev/null 2>&1; then
      echo "${d}"; return 0
    fi
  done

  die "No scanner session directory found on device ${serial} (checked ${pkg} external storage & Documents/SiriusScanner). Export a session in S24 Scanner first or pass --remote-dir <path>."
}

list_remote_sessions() {
  local adb_bin="$1"
  local serial="$2"
  local rdir="$3"

  # Return session subdirectories sorted newest-first by mtime (fall back to lexical desc)
  "${adb_bin}" -s "${serial}" shell "
    if [ ! -d '${rdir}' ]; then exit 1; fi
    cd '${rdir}' && ls -1dt */ 2>/dev/null | sed 's:/$::'
  " | tr -d '\r' || true
}

sha256_file() {
  local f="$1"
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "${f}" | awk '{print $1}'
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum "${f}" | awk '{print $1}'
  else
    python3 -c 'import hashlib,sys; h=hashlib.sha256(); f=open(sys.argv[1],"rb"); [h.update(c) for c in iter(lambda:f.read(1048576),b"")]; print(h.hexdigest())' "${f}"
  fi
}

# -----------------------------------------------------------------------------
# Step 1 & 2: Locate session (ADB pull OR --local-session)
# -----------------------------------------------------------------------------
PKG="$(detect_package_name)"
LOCAL_SESSION_DIR=""
REMOTE_SESSION_PATH=""
ADB_BIN=""

if [[ -n "${LOCAL_SESSION_OVERRIDE}" ]]; then
  [[ -d "${LOCAL_SESSION_OVERRIDE}" ]] || die "Local session directory does not exist: ${LOCAL_SESSION_OVERRIDE}"
  LOCAL_SESSION_DIR="$(cd "${LOCAL_SESSION_OVERRIDE}" && pwd)"
  SESSION_ID="$(basename "${LOCAL_SESSION_DIR}")"
  log_info "Using existing local session: ${LOCAL_SESSION_DIR}"
else
  ADB_BIN="$(find_adb)" || die "Could not find 'adb'. Install Android platform-tools (brew install --cask android-platform-tools)."
  SERIAL="$(detect_adb_serial "${ADB_BIN}")"
  MODEL="$("${ADB_BIN}" -s "${SERIAL}" shell getprop ro.product.model 2>/dev/null | tr -d '\r' || echo "Android")"
  log_ok "Connected to ${MODEL} (serial=${SERIAL}, package=${PKG})"

  REMOTE_DIR="$(detect_remote_sessions_dir "${ADB_BIN}" "${SERIAL}" "${PKG}")"
  log_info "Remote sessions directory: ${REMOTE_DIR}"

  SESSIONS_LIST="$(list_remote_sessions "${ADB_BIN}" "${SERIAL}" "${REMOTE_DIR}")"
  if [[ -z "${SESSIONS_LIST}" ]]; then
    die "No session subdirectories found inside ${REMOTE_DIR}."
  fi

  if [[ "${LIST_ONLY}" -eq 1 ]]; then
    printf "\n%bAvailable Floor-2 Scanner Sessions on %s (%s):%b\n" "${C_BOLD}" "${MODEL}" "${SERIAL}" "${C_RESET}"
    printf "%-30s  %-10s  %s\n" "SESSION_ID" "SIZE" "FILES"
    printf "%-30s  %-10s  %s\n" "------------------------------" "----------" "-----"
    while IFS= read -r sid; do
      [[ -n "${sid}" ]] || continue
      sz="$("${ADB_BIN}" -s "${SERIAL}" shell "du -sh '${REMOTE_DIR}/${sid}' 2>/dev/null | awk '{print \$1}'" | tr -d '\r' || echo "?")"
      fc="$("${ADB_BIN}" -s "${SERIAL}" shell "find '${REMOTE_DIR}/${sid}' -type f 2>/dev/null | wc -l" | tr -d '\r ' || echo "?")"
      printf "%-30s  %-10s  %s\n" "${sid}" "${sz}" "${fc}"
    done <<< "${SESSIONS_LIST}"
    exit 0
  fi

  if [[ "${SESSION_ID}" == "latest" ]]; then
    SESSION_ID="$(printf "%s\n" "${SESSIONS_LIST}" | head -n 1)"
    log_info "Resolved latest session: ${SESSION_ID}"
  else
    if ! printf "%s\n" "${SESSIONS_LIST}" | grep -qx "${SESSION_ID}"; then
      log_err "Session '${SESSION_ID}' not found in ${REMOTE_DIR}. Available sessions:"
      printf "%s\n" "${SESSIONS_LIST}" >&2
      exit 1
    fi
  fi

  REMOTE_SESSION_PATH="${REMOTE_DIR}/${SESSION_ID}"
  REMOTE_SIZE="$("${ADB_BIN}" -s "${SERIAL}" shell "du -sh '${REMOTE_SESSION_PATH}' 2>/dev/null | awk '{print \$1}'" | tr -d '\r' || echo "unknown")"
  REMOTE_FILES="$("${ADB_BIN}" -s "${SERIAL}" shell "find '${REMOTE_SESSION_PATH}' -type f 2>/dev/null | wc -l" | tr -d '\r ' || echo "?")"
  log_info "Target session: ${SESSION_ID} (${REMOTE_SIZE}, ${REMOTE_FILES} files)"

  mkdir -p "${OUT_DIR}"
  LOCAL_SESSION_DIR="${OUT_DIR}/${SESSION_ID}"

  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would run: \"${ADB_BIN}\" -s \"${SERIAL}\" pull \"${REMOTE_SESSION_PATH}\" \"${OUT_DIR}/\""
  else
    if [[ -d "${LOCAL_SESSION_DIR}" ]]; then
      log_warn "Local folder ${LOCAL_SESSION_DIR} already exists — pulling updates into it."
    fi
    log_info "Pulling session from S24 Ultra via USB-C ADB..."
    PULL_START="$(date +%s)"
    "${ADB_BIN}" -s "${SERIAL}" pull "${REMOTE_SESSION_PATH}" "${OUT_DIR}/"
    PULL_END="$(date +%s)"
    PULL_ELAPSED="$((PULL_END - PULL_START))"
    [[ "${PULL_ELAPSED}" -lt 1 ]] && PULL_ELAPSED=1
    LOCAL_SIZE="$(du -sh "${LOCAL_SESSION_DIR}" | awk '{print $1}')"
    log_ok "Pulled ${SESSION_ID} (${LOCAL_SIZE}) in ${PULL_ELAPSED}s -> ${LOCAL_SESSION_DIR}"
  fi
fi

# -----------------------------------------------------------------------------
# Step 3: Post-Pull QA Integrity Validation & pull_manifest.json Generation
# -----------------------------------------------------------------------------
QA_STATUS="skipped"
if [[ "${SKIP_VALIDATE}" -eq 0 && "${DRY_RUN}" -eq 0 ]]; then
  if command -v python3 >/dev/null 2>&1; then
    log_info "Running Floor-2 multi-modal QA integrity check (RGB, Depth16, Hero UW, IMU/Mag/Baro, Wi-Fi/RTT, Floor2Align)..."
    set +e
    python3 - "${LOCAL_SESSION_DIR}" "${SESSION_ID}" "${DRIVE_FOLDER}" <<'PYEOF'
import json, sys
from pathlib import Path
from datetime import datetime, timezone

session_dir = Path(sys.argv[1])
session_id = sys.argv[2]
drive_folder = sys.argv[3]

all_files = [p for p in session_dir.rglob("*") if p.is_file() and p.name != "pull_manifest.json"]
total_bytes = sum(p.stat().st_size for p in all_files)

def count_lines(p: Path) -> int:
    try:
        with p.open("rb") as f:
            return sum(1 for _ in f)
    except Exception:
        return 0

def count_colmap_noncomment(p: Path) -> int:
    if not p.is_file():
        return 0
    cnt = 0
    with p.open("r", encoding="utf-8", errors="replace") as f:
        for line in f:
            s = line.strip()
            if s and not s.startswith("#"):
                cnt += 1
    return cnt

rgb_files = []
depth_files = []
conf_files = []
hero_files = []
imu_mag_baro_files = []
separate_mag_files = []
wifi_files = []
rtt_files = []
plane_files = []

align_file = session_dir / "floor2_align.json"
probe_file = session_dir / "device_hardware_probe.json"
session_manifest_file = session_dir / "session_manifest.json"
transforms_file = session_dir / "transforms.json"
colmap_cams = session_dir / "colmap" / "sparse" / "0" / "cameras.txt"
colmap_imgs = session_dir / "colmap" / "sparse" / "0" / "images.txt"
colmap_pts = session_dir / "colmap" / "sparse" / "0" / "points3D.txt"

for p in all_files:
    rel = str(p.relative_to(session_dir)).lower()
    name = p.name.lower()
    ext = p.suffix.lower()

    if ("hero" in rel or "burst" in rel) and ext in (".jpg", ".jpeg", ".png", ".dng"):
        hero_files.append(p)
    elif ("conf" in rel) and ext in (".png", ".raw", ".bin"):
        conf_files.append(p)
    elif ("depth" in rel) and ext in (".png", ".raw", ".bin"):
        depth_files.append(p)
    elif ext in (".jpg", ".jpeg") or (("frame" in rel or "rgb" in rel or "images" in rel) and ext == ".png"):
        rgb_files.append(p)
    elif "rtt" in name and ext in (".jsonl", ".csv", ".json"):
        rtt_files.append(p)
    elif "wifi" in name and ext in (".jsonl", ".csv", ".json"):
        wifi_files.append(p)
    elif "plane" in name and ext in (".jsonl", ".json", ".csv"):
        plane_files.append(p)
    elif ("imu" in name or "sensor" in name) and ext in (".jsonl", ".csv", ".bin"):
        imu_mag_baro_files.append(p)
    elif "mag" in name and ext in (".jsonl", ".csv", ".bin"):
        separate_mag_files.append(p)

# Read authoritative app-written session_manifest.json if exported by ColmapSessionExporter.kt
app_manifest = {}
if session_manifest_file.is_file():
    try:
        app_manifest = json.loads(session_manifest_file.read_text(encoding="utf-8"))
    except Exception:
        app_manifest = {}

imu_file_rows = sum(max(0, count_lines(p) - (1 if p.suffix.lower() == ".csv" else 0)) for p in imu_mag_baro_files)
sep_mag_rows = sum(max(0, count_lines(p) - (1 if p.suffix.lower() == ".csv" else 0)) for p in separate_mag_files)
wifi_rows = sum(max(0, count_lines(p) - (1 if p.suffix.lower() == ".csv" else 0)) for p in wifi_files)
rtt_rows = sum(max(0, count_lines(p) - (1 if p.suffix.lower() == ".csv" else 0)) for p in rtt_files)
plane_rows = sum(count_lines(p) for p in plane_files)

# Prefer exact stream breakdown from session_manifest.json when present
imu_samples = int(app_manifest.get("imu_samples", imu_file_rows))
mag_samples = int(app_manifest.get("mag_samples", sep_mag_rows))
baro_samples = int(app_manifest.get("baro_samples", 0))
wifi_scans = int(app_manifest.get("wifi_scans", wifi_rows))
rtt_ranges = int(app_manifest.get("rtt_80211mc_ranges", rtt_rows))

transforms_frames = 0
if transforms_file.is_file():
    try:
        tdata = json.loads(transforms_file.read_text(encoding="utf-8"))
        transforms_frames = len(tdata.get("frames", []))
    except Exception:
        transforms_frames = -1

colmap_cam_count = count_colmap_noncomment(colmap_cams)
colmap_img_count = count_colmap_noncomment(colmap_imgs)
colmap_pt_count = count_colmap_noncomment(colmap_pts)

align_info = {}
warnings = []
errors = []

if len(rgb_files) == 0:
    errors.append("0 RGB keyframes found (expected ~2,000-3,500 for a full Floor-2 walk)")
elif len(rgb_files) < 100:
    warnings.append(f"Low RGB keyframe count ({len(rgb_files)}) — partial/test scan?")

if len(depth_files) == 0:
    warnings.append("0 ARCore Raw Depth PNG16 frames found (check ARCore DepthMode.AUTOMATIC / Raw Depth)")
elif len(rgb_files) > 0 and len(depth_files) < 0.5 * len(rgb_files):
    warnings.append(f"Depth coverage ratio low ({len(depth_files)}/{len(rgb_files)} frames)")

if transforms_file.is_file():
    if transforms_frames < 0:
        errors.append("transforms.json is invalid JSON")
    elif transforms_frames != len(rgb_files):
        warnings.append(f"transforms.json frame count ({transforms_frames}) differs from frames/ count ({len(rgb_files)})")
else:
    warnings.append("transforms.json missing (did you tap STOP & EXPORT SESSION?)")

if colmap_cam_count == 0 or colmap_img_count == 0:
    warnings.append("COLMAP sparse/0/{cameras,images}.txt missing or empty")

if len(hero_files) == 0:
    warnings.append("0 Ultra-Wide 13mm Hero Burst stills found (Atrium/Booths/Plenary/Atom bursts recommended)")

if imu_file_rows == 0 and imu_samples == 0:
    warnings.append("No imu_mag_baro.jsonl / IMU sensor log found (needed for NIO/ZARU & iOS mag2.bin)")

if wifi_scans == 0 and wifi_rows == 0:
    warnings.append("No Wi-Fi scan log found in wifi_scans.jsonl (check Location permission & Wi-Fi scan throttling)")
elif max(wifi_scans, wifi_rows) < 100:
    warnings.append(f"Low Wi-Fi scan count ({max(wifi_scans, wifi_rows)}) — verify 'Wi-Fi scan throttling' was OFF in Developer Options")

if align_file.is_file():
    try:
        adata = json.loads(align_file.read_text(encoding="utf-8"))
        align_info = {
            "mode": adata.get("mode"),
            "aligned": adata.get("aligned"),
            "anchor_count": adata.get("anchor_count"),
            "scale": adata.get("scale"),
            "rms_error_cm": adata.get("rms_error_cm"),
            "max_error_cm": adata.get("max_error_cm"),
            "scale_warning": adata.get("scale_warning"),
        }
        if not adata.get("aligned"):
            warnings.append(f"floor2_align.json reports aligned=false (anchor_count={adata.get('anchor_count', 0)}; need >= 2 anchors)")
        rms = float(adata.get("rms_error_cm") or 0.0)
        if rms > 80.0:
            warnings.append(f"High live Floor-2 alignment RMS ({rms:.1f} cm) — inspect anchor labels before 3DGS baking")
        if adata.get("scale_warning"):
            warnings.append(f"Aligner scale warning: {adata.get('scale_warning')}")
    except Exception as e:
        errors.append(f"Failed to parse floor2_align.json: {e}")
else:
    warnings.append("floor2_align.json missing — offline AprilTag or manual anchor registration required")

manifest = {
    "schema": "sirius_biotech_s24_pull_manifest_v1",
    "session_id": session_id,
    "pulled_at_utc": datetime.now(timezone.utc).isoformat(),
    "local_dir": str(session_dir),
    "drive_folder": f"{drive_folder}/{session_id}",
    "total_files": len(all_files),
    "total_bytes": total_bytes,
    "total_mb": round(total_bytes / (1024 * 1024), 2),
    "counts": {
        "rgb_keyframes": len(rgb_files),
        "depth16_frames": len(depth_files),
        "depth_conf_frames": len(conf_files),
        "hero_uw_photos": len(hero_files),
        "transforms_frames": transforms_frames,
        "colmap_cameras": colmap_cam_count,
        "colmap_images": colmap_img_count,
        "colmap_points3d": colmap_pt_count,
        "plane_snapshots": plane_rows,
        "imu_mag_baro_rows": imu_file_rows,
        "imu_samples": imu_samples,
        "mag_samples": mag_samples,
        "baro_samples": baro_samples,
        "wifi_scans": wifi_scans,
        "wifi_file_rows": wifi_rows,
        "rtt_80211mc_ranges": rtt_ranges,
    },
    "has_session_manifest": session_manifest_file.is_file(),
    "has_hardware_probe": probe_file.is_file(),
    "floor2_align": align_info,
    "warnings": warnings,
    "errors": errors,
}

(session_dir / "pull_manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

print("------------------------------------------------------------------")
print(f" Session QA Summary : {session_id} ({manifest['total_mb']} MB, {manifest['total_files']} files)")
print("------------------------------------------------------------------")
print(f"  RGB Keyframes     : {len(rgb_files)}  (transforms.json: {transforms_frames})")
print(f"  Depth16 / Conf    : {len(depth_files)} / {len(conf_files)}")
print(f"  COLMAP Sparse     : cams={colmap_cam_count}, imgs={colmap_img_count}, pts3D={colmap_pt_count}")
print(f"  Hero UW Bursts    : {len(hero_files)}")
print(f"  IMU / Mag / Baro  : {imu_samples} / {mag_samples} / {baro_samples}  (jsonl rows={imu_file_rows})")
print(f"  Wi-Fi / RTT       : {wifi_scans} scans / {rtt_ranges} RTT ranges  (jsonl rows={wifi_rows})")
print(f"  ARCore Planes     : {plane_rows} snapshots")
if align_info:
    print(f"  Floor-2 Align     : aligned={align_info.get('aligned')} mode={align_info.get('mode')} anchors={align_info.get('anchor_count')} RMS={align_info.get('rms_error_cm', 0):.1f} cm scale={align_info.get('scale', 1.0):.4f}")
else:
    print("  Floor-2 Align     : MISSING")
for w in warnings:
    print(f"  [WARN] {w}")
for e in errors:
    print(f"  [ERR]  {e}")
print("------------------------------------------------------------------")

sys.exit(2 if errors else 0)
PYEOF
    QA_RC=$?
    set -e
    if [[ "${QA_RC}" -eq 0 ]]; then
      QA_STATUS="passed"
      log_ok "QA validation passed -> ${LOCAL_SESSION_DIR}/pull_manifest.json"
    elif [[ "${QA_RC}" -eq 2 ]]; then
      QA_STATUS="errors"
      if [[ "${STRICT_QA}" -eq 1 ]]; then
        die "QA validation reported critical errors and --strict is enabled. Aborting upload."
      else
        log_warn "QA validation reported errors (continuing because --strict is not set)."
      fi
    else
      log_warn "QA script exited with code ${QA_RC}."
    fi
  else
    log_warn "python3 not found; skipping QA integrity validator."
  fi
fi

# -----------------------------------------------------------------------------
# Step 4: Fast Single-File Archive + SHA-256 Checksum (Optimal for Drive/Colab)
# -----------------------------------------------------------------------------
ARCHIVE_PATH=""
CHECKSUM_PATH=""
PARENT_LOCAL_DIR="$(dirname "${LOCAL_SESSION_DIR}")"

if [[ "${ARCHIVE_MODE}" != "none" ]]; then
  if [[ "${ARCHIVE_MODE}" == "tar.gz" ]]; then
    ARCHIVE_PATH="${PARENT_LOCAL_DIR}/${SESSION_ID}.tar.gz"
    CHECKSUM_PATH="${ARCHIVE_PATH}.sha256"
  else
    ARCHIVE_PATH="${PARENT_LOCAL_DIR}/${SESSION_ID}.zip"
    CHECKSUM_PATH="${ARCHIVE_PATH}.sha256"
  fi

  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would create ${ARCHIVE_PATH} and ${CHECKSUM_PATH}"
  else
    log_info "Packing fast Colab bundle (${ARCHIVE_MODE}) -> ${ARCHIVE_PATH}..."
    PACK_START="$(date +%s)"
    if [[ "${ARCHIVE_MODE}" == "tar.gz" ]]; then
      # Use fast level-1 compression (JPEGs/PNGs are already compressed; CSV/JSONL still shrink 4-6x)
      if command -v pigz >/dev/null 2>&1; then
        tar -C "${PARENT_LOCAL_DIR}" -cf - "${SESSION_ID}" | pigz -1 > "${ARCHIVE_PATH}"
      else
        GZIP="-1" tar -C "${PARENT_LOCAL_DIR}" -czf "${ARCHIVE_PATH}" "${SESSION_ID}"
      fi
    else
      (cd "${PARENT_LOCAL_DIR}" && zip -1 -q -r "${ARCHIVE_PATH}" "${SESSION_ID}")
    fi
    ARCHIVE_SHA="$(sha256_file "${ARCHIVE_PATH}")"
    printf "%s  %s\n" "${ARCHIVE_SHA}" "$(basename "${ARCHIVE_PATH}")" > "${CHECKSUM_PATH}"
    PACK_END="$(date +%s)"
    ARCHIVE_SIZE="$(du -sh "${ARCHIVE_PATH}" | awk '{print $1}')"
    log_ok "Created $(basename "${ARCHIVE_PATH}") (${ARCHIVE_SIZE}, sha256=${ARCHIVE_SHA:0:12}...) in $((PACK_END - PACK_START))s"
  fi
fi

# -----------------------------------------------------------------------------
# Step 5: Upload to Google Drive / Colab A100
# -----------------------------------------------------------------------------
detect_drive_desktop_root() {
  local d
  for d in \
    "${HOME}/Library/CloudStorage"/GoogleDrive-*/"My Drive" \
    "${HOME}/Google Drive/My Drive" \
    "${HOME}/GoogleDrive/My Drive"
  do
    if [[ -d "$d" ]]; then
      echo "$d"; return 0
    fi
  done
  return 1
}

detect_rclone_gdrive_remote() {
  if [[ -n "${RCLONE_REMOTE}" ]]; then
    echo "${RCLONE_REMOTE}"; return 0
  fi
  if ! command -v rclone >/dev/null 2>&1; then
    return 1
  fi
  local rem
  rem="$(rclone listremotes 2>/dev/null | grep -iE '^(gdrive|google|drive|colab):' | head -n 1 || true)"
  if [[ -n "${rem}" ]]; then
    echo "${rem}${DRIVE_FOLDER}"; return 0
  fi
  return 1
}

upload_via_drive_desktop() {
  local drive_root
  drive_root="$(detect_drive_desktop_root)" || die "Google Drive for Desktop mount not found under ~/Library/CloudStorage/GoogleDrive-*/My Drive"
  local dest_dir="${drive_root}/${DRIVE_FOLDER}/${SESSION_ID}"
  log_info "Uploading via Google Drive for Desktop -> ${dest_dir}"

  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would rsync bundle into '${dest_dir}'"
    return 0
  fi

  mkdir -p "${dest_dir}"
  if [[ -n "${ARCHIVE_PATH}" && -f "${ARCHIVE_PATH}" ]]; then
    rsync -avh --progress "${ARCHIVE_PATH}" "${CHECKSUM_PATH}" "${dest_dir}/"
    # Also copy lightweight sidecars uncompressed so Colab/humans can inspect alignment instantly
    for sidecar in "session_manifest.json" "pull_manifest.json" "floor2_align.json" "transforms.json" "device_hardware_probe.json"; do
      if [[ -f "${LOCAL_SESSION_DIR}/${sidecar}" ]]; then
        cp -f "${LOCAL_SESSION_DIR}/${sidecar}" "${dest_dir}/"
      fi
    done
  else
    rsync -avh --progress "${LOCAL_SESSION_DIR}/" "${dest_dir}/"
  fi
  log_ok "Synced to Google Drive Desktop: ${dest_dir}"
  log_info "Note: Google Drive Desktop syncs to cloud in the background; confirm green checkmark before launching Colab."
}

ensure_gdrive_folder_path() {
  # Resolves or creates nested path `A/B/C` via `gdrive` CLI and echoes final folder ID
  local rel_path="$1"
  local parent_id="${GDRIVE_PARENT_ID}"
  local IFS='/'
  local seg
  for seg in ${rel_path}; do
    [[ -n "${seg}" ]] || continue
    local found_id=""
    if [[ -n "${parent_id}" ]]; then
      found_id="$(gdrive readonly search --parent-id "${parent_id}" --name-exact "${seg}" --type folder --json 2>/dev/null \
        | python3 -c 'import json,sys; d=json.load(sys.stdin); items=d if isinstance(d,list) else d.get("files",d.get("items",[])); print(items[0]["id"] if items else "")' 2>/dev/null || true)"
    else
      found_id="$(gdrive readonly search --name-exact "${seg}" --type folder --json 2>/dev/null \
        | python3 -c 'import json,sys; d=json.load(sys.stdin); items=d if isinstance(d,list) else d.get("files",d.get("items",[])); print(items[0]["id"] if items else "")' 2>/dev/null || true)"
    fi

    if [[ -z "${found_id}" ]]; then
      if [[ -n "${parent_id}" ]]; then
        found_id="$(gdrive mutate mkdir "${seg}" --parent "${parent_id}" --json 2>/dev/null \
          | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("id",""))' 2>/dev/null || true)"
      else
        found_id="$(gdrive mutate mkdir "${seg}" --json 2>/dev/null \
          | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("id",""))' 2>/dev/null || true)"
      fi
    fi
    [[ -n "${found_id}" ]] || die "Could not resolve or create Google Drive folder '${seg}' via gdrive CLI."
    parent_id="${found_id}"
  done
  echo "${parent_id}"
}

upload_via_gdrive_cli() {
  command -v gdrive >/dev/null 2>&1 || die "'gdrive' CLI not found on PATH."
  [[ -n "${ARCHIVE_PATH}" ]] || die "gdrive-cli backend works best with --archive tar.gz (or zip) so thousands of frames upload in 1 request."

  local full_drive_path="${DRIVE_FOLDER}/${SESSION_ID}"
  log_info "Uploading via gdrive CLI -> My Drive/${full_drive_path}"
  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would create/locate Drive folder '${full_drive_path}' and run: gdrive mutate upload ${ARCHIVE_PATH}"
    return 0
  fi

  local folder_id
  folder_id="$(ensure_gdrive_folder_path "${full_drive_path}")"
  log_info "Target Google Drive folder ID: ${folder_id}"

  gdrive mutate upload "${ARCHIVE_PATH}" --parent "${folder_id}"
  gdrive mutate upload "${CHECKSUM_PATH}" --parent "${folder_id}"
  for sidecar in "session_manifest.json" "pull_manifest.json" "floor2_align.json" "transforms.json" "device_hardware_probe.json"; do
    if [[ -f "${LOCAL_SESSION_DIR}/${sidecar}" ]]; then
      gdrive mutate upload "${LOCAL_SESSION_DIR}/${sidecar}" --parent "${folder_id}"
    fi
  done
  log_ok "Uploaded directly to Google Drive via gdrive CLI (folder ID=${folder_id})"
}

upload_via_rclone() {
  command -v rclone >/dev/null 2>&1 || die "'rclone' not found on PATH (brew install rclone)."
  local target_base
  target_base="$(detect_rclone_gdrive_remote)" || die "No Google Drive rclone remote configured. Pass --rclone-remote <remote:path> or run 'rclone config'."
  local target="${target_base%/}/${SESSION_ID}"

  log_info "Uploading via rclone -> ${target}"
  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would run: rclone copy --progress '${ARCHIVE_PATH:-${LOCAL_SESSION_DIR}}' '${target}'"
    return 0
  fi

  if [[ -n "${ARCHIVE_PATH}" && -f "${ARCHIVE_PATH}" ]]; then
    rclone copy --progress --transfers 4 --checkers 8 "${ARCHIVE_PATH}" "${target}/"
    rclone copy --progress "${CHECKSUM_PATH}" "${target}/"
    for sidecar in "session_manifest.json" "pull_manifest.json" "floor2_align.json" "transforms.json" "device_hardware_probe.json"; do
      if [[ -f "${LOCAL_SESSION_DIR}/${sidecar}" ]]; then
        rclone copy "${LOCAL_SESSION_DIR}/${sidecar}" "${target}/"
      fi
    done
  else
    rclone copy --progress --transfers 8 --checkers 16 "${LOCAL_SESSION_DIR}" "${target}"
  fi
  log_ok "Uploaded via rclone -> ${target}"
}

upload_via_colab_ssh() {
  [[ -n "${COLAB_SSH_TARGET}" ]] || die "--upload colab-ssh requires --colab-ssh <host:/remote/dir> (e.g., sbs-colab:/tmp/verdant_stage/floor2_scans)"
  local host="${COLAB_SSH_TARGET%%:*}"
  local rpath="${COLAB_SSH_TARGET#*:}"
  [[ "${host}" != "${rpath}" && -n "${rpath}" ]] || die "Invalid --colab-ssh format '${COLAB_SSH_TARGET}'. Expected host:/remote/dir"

  log_info "Uploading directly to live Colab A100 SSH target -> ${host}:${rpath}/${SESSION_ID}/"
  if [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would rsync to ${host}:${rpath}/${SESSION_ID}/"
    return 0
  fi

  ssh "${host}" "mkdir -p '${rpath}/${SESSION_ID}'"
  if [[ -n "${ARCHIVE_PATH}" && -f "${ARCHIVE_PATH}" ]]; then
    rsync -avh --progress "${ARCHIVE_PATH}" "${CHECKSUM_PATH}" "${host}:${rpath}/${SESSION_ID}/"
    for sidecar in "session_manifest.json" "pull_manifest.json" "floor2_align.json" "transforms.json" "device_hardware_probe.json"; do
      if [[ -f "${LOCAL_SESSION_DIR}/${sidecar}" ]]; then
        rsync -avh "${LOCAL_SESSION_DIR}/${sidecar}" "${host}:${rpath}/${SESSION_ID}/"
      fi
    done
  else
    rsync -avh --progress "${LOCAL_SESSION_DIR}/" "${host}:${rpath}/${SESSION_ID}/"
  fi
  log_ok "Uploaded directly to Colab A100 SSH host: ${host}:${rpath}/${SESSION_ID}/"
}

RESOLVED_BACKEND="${UPLOAD_BACKEND}"
if [[ "${UPLOAD_BACKEND}" == "auto" ]]; then
  if [[ -n "${COLAB_SSH_TARGET}" ]]; then
    RESOLVED_BACKEND="colab-ssh"
  elif [[ -n "${RCLONE_REMOTE}" ]]; then
    RESOLVED_BACKEND="rclone"
  elif detect_drive_desktop_root >/dev/null 2>&1; then
    RESOLVED_BACKEND="drive-desktop"
  elif detect_rclone_gdrive_remote >/dev/null 2>&1; then
    RESOLVED_BACKEND="rclone"
  elif command -v gdrive >/dev/null 2>&1; then
    RESOLVED_BACKEND="gdrive-cli"
  else
    RESOLVED_BACKEND="none"
    log_warn "No automatic Drive/Colab backend detected (checked Drive Desktop, rclone, gdrive CLI). Session remains staged locally at ${LOCAL_SESSION_DIR}."
  fi
fi

log_info "Selected upload backend: ${RESOLVED_BACKEND}"
UPLOAD_SUCCEEDED=0
case "${RESOLVED_BACKEND}" in
  drive-desktop) upload_via_drive_desktop; UPLOAD_SUCCEEDED=1 ;;
  gdrive-cli)    upload_via_gdrive_cli;    UPLOAD_SUCCEEDED=1 ;;
  rclone)        upload_via_rclone;        UPLOAD_SUCCEEDED=1 ;;
  colab-ssh)     upload_via_colab_ssh;     UPLOAD_SUCCEEDED=1 ;;
  none)          log_info "Skipping remote upload (--upload none or no backend configured)." ;;
esac

# Optional secondary Colab SSH push if user specified BOTH a Drive backend AND --colab-ssh
if [[ -n "${COLAB_SSH_TARGET}" && "${RESOLVED_BACKEND}" != "colab-ssh" ]]; then
  upload_via_colab_ssh
fi

# -----------------------------------------------------------------------------
# Optional Safe Remote Prune (ONLY when explicitly requested with --prune-remote)
# -----------------------------------------------------------------------------
if [[ "${PRUNE_REMOTE}" -eq 1 && -n "${REMOTE_SESSION_PATH}" && -n "${ADB_BIN}" ]]; then
  if [[ "${UPLOAD_SUCCEEDED}" -ne 1 && "${UPLOAD_BACKEND}" != "none" ]]; then
    log_warn "Skipping --prune-remote because upload did not complete."
  elif [[ "${DRY_RUN}" -eq 1 ]]; then
    log_info "[DRY-RUN] Would delete remote phone folder: ${REMOTE_SESSION_PATH}"
  else
    printf "Delete pulled session '%s' from Galaxy S24 Ultra? [y/N]: " "${REMOTE_SESSION_PATH}"
    read -r confirm_del
    if [[ "${confirm_del}" == "y" || "${confirm_del}" == "Y" ]]; then
      "${ADB_BIN}" -s "${SERIAL}" shell "rm -rf '${REMOTE_SESSION_PATH}'"
      log_ok "Pruned remote session from phone: ${REMOTE_SESSION_PATH}"
    else
      log_info "Kept remote session on phone."
    fi
  fi
fi

# -----------------------------------------------------------------------------
# Step 6: Print Ready-to-Paste Google Colab A100 Handoff Cell
# -----------------------------------------------------------------------------
ARCHIVE_BASENAME="$(basename "${ARCHIVE_PATH:-${SESSION_ID}.tar.gz}")"
printf "\n%b===========================================================================\n" "${C_BOLD}"
printf "  GOOGLE COLAB A100 — READY-TO-PASTE INGEST CELL\n"
printf "===========================================================================%b\n" "${C_RESET}"
cat <<EOF
# Paste into Cell 1 of your Colab A100 notebook (80 GB / 40 GB):
from google.colab import drive
drive.mount('/content/drive')

!mkdir -p /content/work
!cp "/content/drive/MyDrive/${DRIVE_FOLDER}/${SESSION_ID}/${ARCHIVE_BASENAME}" /content/work/
!cp "/content/drive/MyDrive/${DRIVE_FOLDER}/${SESSION_ID}/${ARCHIVE_BASENAME}.sha256" /content/work/
!cd /content/work && sha256sum -c "${ARCHIVE_BASENAME}.sha256"
!cd /content/work && tar -xzf "${ARCHIVE_BASENAME}"
!ls -lah "/content/work/${SESSION_ID}"

# Inspect QA, COLMAP sparse model & Floor-2 alignment before running 3DGS/2DGS + Wi-Fi/Mag builders:
!cat "/content/work/${SESSION_ID}/pull_manifest.json"
!cat "/content/work/${SESSION_ID}/floor2_align.json"
!ls -lah "/content/work/${SESSION_ID}/colmap/sparse/0/"
===========================================================================
EOF

log_ok "Done! Local session: ${LOCAL_SESSION_DIR} (QA=${QA_STATUS}, upload=${RESOLVED_BACKEND})"
