#!/usr/bin/env bash
# Sirius.Biotech 2027 — Consistent Encrypted Online SQLite Backup & Verified Restore
# Uses SQLite .backup API + PRAGMA integrity_check, optional/enforced OpenSSL AES-256-CBC
# (PBKDF2-HMAC-SHA256, 600,000 iterations, random salt), decryption header verification,
# secure plaintext temp cleanup, SHA-256 manifest, and 7-day retention.
# Safe for cron/systemd timers and pre-deploy hooks. Never mutates the live DB.

set -euo pipefail

DEPLOY_ROOT="${DEPLOY_ROOT:-/opt/sirius-biotech}"
DATA_DIR="${DATA_DIR:-$DEPLOY_ROOT/data}"
BACKUP_DIR="${BACKUP_DIR:-$DEPLOY_ROOT/backups}"
ENV_FILE="${ENV_FILE:-$DEPLOY_ROOT/.env}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"
ALLOW_MISSING_DB="${ALLOW_MISSING_DB:-0}"
OPENSSL_PBKDF2_ITER=600000

MODE="backup"
FORCE_ENCRYPT=0
RESTORE_SRC=""
RESTORE_DST=""

usage() {
  cat >&2 <<'EOF'
Usage:
  cloud-backup.sh [--encrypt]
      Take a consistent SQLite .backup snapshot (via running server container or
      stopped host DB), verify PRAGMA integrity_check=ok, encrypt with AES-256-CBC
      (PBKDF2 600,000 iter, SHA-256) whenever SBS_BACKUP_KEY is set (or fail-closed
      when --encrypt is passed), write .sha256 checksum, and enforce RETENTION_DAYS.

  cloud-backup.sh --restore <backup.sqlite3[.enc]> <target.sqlite3>
      Verify .sha256 (when present), decrypt encrypted backup using SBS_BACKUP_KEY,
      validate SQLite header and PRAGMA integrity_check=ok, and atomically write
      the verified database to <target.sqlite3> (chmod 600).

Environment variables:
  SBS_BACKUP_KEY     Passphrase/key for AES-256-CBC encryption (falls back to ENV_FILE)
  DEPLOY_ROOT        Default: /opt/sirius-biotech
  DATA_DIR           Default: $DEPLOY_ROOT/data
  BACKUP_DIR         Default: $DEPLOY_ROOT/backups
  ENV_FILE           Default: $DEPLOY_ROOT/.env
  RETENTION_DAYS     Default: 7
  ALLOW_MISSING_DB   Default: 0 (set to 1 on initial deploy before first DB creation)
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --encrypt)
      FORCE_ENCRYPT=1
      shift
      ;;
    --restore)
      MODE="restore"
      if [[ $# -lt 3 ]]; then
        echo "[restore] ERROR: --restore requires <backup-file> <target.sqlite3>" >&2
        usage
        exit 2
      fi
      RESTORE_SRC="$2"
      RESTORE_DST="$3"
      shift 3
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "[backup] ERROR: Unknown argument: $1" >&2
      usage
      exit 2
      ;;
  esac
done

umask 077

# Safely extract SBS_BACKUP_KEY from ENV_FILE without executing shell code.
load_backup_key() {
  if [[ -n "${SBS_BACKUP_KEY:-}" ]]; then
    export SBS_BACKUP_KEY
    return 0
  fi
  if [[ -f "$ENV_FILE" && -r "$ENV_FILE" ]]; then
    local loaded
    loaded="$(python3 - "$ENV_FILE" <<'PY'
import sys
from pathlib import Path

env_path = Path(sys.argv[1])
value = ""
for raw_line in env_path.read_text(encoding="utf-8", errors="replace").splitlines():
    line = raw_line.strip()
    if not line or line.startswith("#"):
        continue
    if line.startswith("export "):
        line = line[len("export "):].lstrip()
    if "=" not in line:
        continue
    key, val = line.split("=", 1)
    if key.strip() != "SBS_BACKUP_KEY":
        continue
    val = val.strip()
    if len(val) >= 2 and val[0] == val[-1] and val[0] in ("'", '"'):
        val = val[1:-1]
    value = val
sys.stdout.write(value)
PY
)"
    if [[ -n "$loaded" ]]; then
      export SBS_BACKUP_KEY="$loaded"
    fi
  fi
}

# Securely overwrite and unlink sensitive temporary plaintext files.
secure_delete() {
  local target="$1"
  [[ -n "$target" && -e "$target" ]] || return 0
  if command -v shred >/dev/null 2>&1; then
    shred -u -z -n 1 "$target" 2>/dev/null || rm -f "$target"
  else
    python3 - "$target" <<'PY' 2>/dev/null || rm -f "$target"
import os, sys
p = sys.argv[1]
try:
    size = os.path.getsize(p)
    if size > 0:
        with open(p, "r+b", buffering=0) as fh:
            zero = b"\x00" * 65536
            remaining = size
            while remaining > 0:
                chunk = zero if remaining >= 65536 else b"\x00" * remaining
                fh.write(chunk)
                remaining -= len(chunk)
            fh.flush()
            os.fsync(fh.fileno())
finally:
    if os.path.exists(p):
        os.unlink(p)
PY
  fi
}

write_sha256() {
  local file_path="$1"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$file_path" > "$file_path.sha256"
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$file_path" > "$file_path.sha256"
  else
    python3 - "$file_path" <<'PY' > "$file_path.sha256"
import hashlib, sys
p = sys.argv[1]
h = hashlib.sha256()
with open(p, "rb") as fh:
    for chunk in iter(lambda: fh.read(65536), b""):
        h.update(chunk)
print(f"{h.hexdigest()}  {p}")
PY
  fi
  chmod 600 "$file_path.sha256"
}

verify_sha256_sidecar() {
  local file_path="$1"
  local sidecar="${file_path}.sha256"
  [[ -f "$sidecar" ]] || return 0
  python3 - "$file_path" "$sidecar" <<'PY'
import hashlib, sys
from pathlib import Path

file_path, sidecar = Path(sys.argv[1]), Path(sys.argv[2])
expected = ""
for line in sidecar.read_text(encoding="utf-8", errors="replace").splitlines():
    parts = line.strip().split()
    if parts:
        expected = parts[0].lower()
        break
if len(expected) != 64 or any(c not in "0123456789abcdef" for c in expected):
    sys.stderr.write(f"[restore] ERROR: Malformed SHA-256 sidecar: {sidecar}\n")
    sys.exit(1)
h = hashlib.sha256()
with file_path.open("rb") as fh:
    for chunk in iter(lambda: fh.read(65536), b""):
        h.update(chunk)
actual = h.hexdigest().lower()
if actual != expected:
    sys.stderr.write(f"[restore] ERROR: SHA-256 mismatch for {file_path} (expected {expected}, got {actual})\n")
    sys.exit(1)
sys.stderr.write(f"[restore] Verified SHA-256 checksum ({sidecar})\n")
PY
}

# Verify OpenSSL Salted__ header and stream-decrypt in memory to confirm valid SQLite header
# and exact byte count without ever writing plaintext back to disk.
verify_encrypted_snapshot() {
  local enc_path="$1"
  local expected_size="$2"
  python3 - "$enc_path" "$expected_size" "$OPENSSL_PBKDF2_ITER" <<'PY'
import os, subprocess, sys

enc_path = sys.argv[1]
expected_size = int(sys.argv[2])
iterations = sys.argv[3]

with open(enc_path, "rb") as fh:
    magic = fh.read(8)
if magic != b"Salted__":
    sys.stderr.write("[backup] ERROR: Encrypted snapshot missing OpenSSL Salted__ header.\n")
    sys.exit(1)

proc = subprocess.Popen(
    [
        "openssl", "enc", "-d", "-aes-256-cbc",
        "-pbkdf2", "-iter", iterations,
        "-md", "sha256",
        "-pass", "env:SBS_BACKUP_KEY",
        "-in", enc_path,
    ],
    stdout=subprocess.PIPE,
    stderr=subprocess.PIPE,
)
header = bytearray()
total = 0
assert proc.stdout is not None and proc.stderr is not None
while True:
    chunk = proc.stdout.read(65536)
    if not chunk:
        break
    if len(header) < 16:
        need = 16 - len(header)
        header.extend(chunk[:need])
    total += len(chunk)
stderr_data = proc.stderr.read().decode("utf-8", errors="replace").strip()
rc = proc.wait()
if rc != 0:
    sys.stderr.write(f"[backup] ERROR: Encryption round-trip decryption check failed (rc={rc}): {stderr_data}\n")
    sys.exit(1)
if bytes(header) != b"SQLite format 3\x00":
    sys.stderr.write("[backup] ERROR: Decrypted snapshot header does not match SQLite format 3.\n")
    sys.exit(1)
if total != expected_size:
    sys.stderr.write(f"[backup] ERROR: Decrypted size mismatch ({total} != {expected_size}).\n")
    sys.exit(1)
PY
}

# ---------------------------------------------------------------------------
# Restore mode: --restore <backup.sqlite3[.enc]> <target.sqlite3>
# ---------------------------------------------------------------------------
run_restore() {
  local src="$1"
  local dst="$2"

  if [[ ! -f "$src" || ! -s "$src" ]]; then
    echo "[restore] ERROR: Backup file not found or empty: $src" >&2
    exit 1
  fi
  if [[ -d "$dst" ]]; then
    echo "[restore] ERROR: Target path is a directory, expected file path: $dst" >&2
    exit 1
  fi

  local dst_dir
  dst_dir="$(dirname "$dst")"
  mkdir -p "$dst_dir"

  verify_sha256_sidecar "$src"

  local is_encrypted=0
  if [[ "$src" == *.enc ]]; then
    is_encrypted=1
  else
    local magic_hex
    magic_hex="$(python3 - "$src" <<'PY'
import sys
with open(sys.argv[1], "rb") as fh:
    sys.stdout.write(fh.read(8).hex())
PY
)"
    if [[ "$magic_hex" == "53616c7465645f5f" ]]; then
      is_encrypted=1
    fi
  fi

  local restore_tmp
  restore_tmp="$dst_dir/.restore-$(date -u +%Y%m%dT%H%M%SZ)-$$.tmp"
  trap 'secure_delete "$restore_tmp"' EXIT HUP INT TERM

  if [[ "$is_encrypted" == "1" ]]; then
    load_backup_key
    if [[ -z "${SBS_BACKUP_KEY:-}" || -z "${SBS_BACKUP_KEY//[[:space:]]/}" ]]; then
      echo "[restore] ERROR: Encrypted backup requires SBS_BACKUP_KEY in environment or $ENV_FILE." >&2
      exit 1
    fi
    if ! command -v openssl >/dev/null 2>&1; then
      echo "[restore] ERROR: openssl CLI is required to decrypt $src." >&2
      exit 1
    fi
    echo "[restore] Decrypting $src via OpenSSL AES-256-CBC (PBKDF2 $OPENSSL_PBKDF2_ITER iter)..." >&2
    openssl enc -d -aes-256-cbc -pbkdf2 -iter "$OPENSSL_PBKDF2_ITER" -md sha256 \
      -pass env:SBS_BACKUP_KEY \
      -in "$src" \
      -out "$restore_tmp"
  else
    echo "[restore] Copying unencrypted SQLite backup $src for verification..." >&2
    cp "$src" "$restore_tmp"
  fi

  chmod 600 "$restore_tmp"

  python3 - "$restore_tmp" <<'PY'
import sqlite3, sys

path = sys.argv[1]
with open(path, "rb") as fh:
    header = fh.read(16)
if header != b"SQLite format 3\x00":
    sys.stderr.write("[restore] ERROR: Restored file is not a valid SQLite 3 database (wrong key or corrupt archive).\n")
    sys.exit(1)

conn = sqlite3.connect(f"file:{path}?mode=ro", uri=True, timeout=30)
try:
    check = conn.execute("PRAGMA integrity_check").fetchone()[0]
    if check != "ok":
        sys.stderr.write(f"[restore] ERROR: PRAGMA integrity_check failed: {check}\n")
        sys.exit(1)
    tables = conn.execute("SELECT COUNT(*) FROM sqlite_master WHERE type='table'").fetchone()[0]
    sys.stderr.write(f"[restore] Verified SQLite database: PRAGMA integrity_check=ok ({tables} tables)\n")
finally:
    conn.close()
PY

  mv -f "$restore_tmp" "$dst"
  chmod 600 "$dst"
  trap - EXIT HUP INT TERM

  local size_bytes
  size_bytes="$(wc -c < "$dst" | tr -d ' ')"
  echo "[restore] OK: $dst ($size_bytes bytes, PRAGMA integrity_check=ok)" >&2
  echo "$dst"
}

if [[ "$MODE" == "restore" ]]; then
  run_restore "$RESTORE_SRC" "$RESTORE_DST"
  exit 0
fi

# ---------------------------------------------------------------------------
# Backup mode: consistent SQLite .backup -> optional/enforced encryption
# ---------------------------------------------------------------------------
if [[ -d "$DEPLOY_ROOT" ]]; then
  cd "$DEPLOY_ROOT"
fi
mkdir -p "$BACKUP_DIR"

load_backup_key

USE_ENCRYPTION=0
if [[ "$FORCE_ENCRYPT" == "1" ]]; then
  if [[ -z "${SBS_BACKUP_KEY:-}" || -z "${SBS_BACKUP_KEY//[[:space:]]/}" ]]; then
    echo "[backup] ERROR: --encrypt was requested, but SBS_BACKUP_KEY is not set in environment or $ENV_FILE." >&2
    exit 1
  fi
  USE_ENCRYPTION=1
elif [[ -n "${SBS_BACKUP_KEY:-}" && -n "${SBS_BACKUP_KEY//[[:space:]]/}" ]]; then
  USE_ENCRYPTION=1
fi

if [[ "$USE_ENCRYPTION" == "1" ]] && ! command -v openssl >/dev/null 2>&1; then
  echo "[backup] ERROR: openssl CLI is required for encrypted backups." >&2
  exit 1
fi

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
TEMP_FILE="$BACKUP_DIR/.snapshot-$STAMP-$$.tmp"
ENC_TEMP_FILE="$BACKUP_DIR/.snapshot-$STAMP-$$.enc.tmp"
cleanup_backup_temps() {
  secure_delete "$TEMP_FILE"
  rm -f "$ENC_TEMP_FILE"
}
trap cleanup_backup_temps EXIT HUP INT TERM

compose_server_running() {
  local cf="$1"
  [[ -n "$cf" && -f "$cf" && -f "$ENV_FILE" ]] || return 1
  command -v docker >/dev/null 2>&1 || return 1
  local cid
  cid="$(docker compose -f "$cf" --env-file "$ENV_FILE" ps -q --status running server 2>/dev/null || true)"
  [[ -n "$cid" ]]
}

ACTIVE_COMPOSE=""
if compose_server_running "$DEPLOY_ROOT/deploy/compose.cloud.yaml"; then
  ACTIVE_COMPOSE="$DEPLOY_ROOT/deploy/compose.cloud.yaml"
elif compose_server_running "$DEPLOY_ROOT/compose.cloud.yaml"; then
  ACTIVE_COMPOSE="$DEPLOY_ROOT/compose.cloud.yaml"
fi

if [[ -n "$ACTIVE_COMPOSE" ]]; then
  echo "[backup] Taking consistent online SQLite .backup via running server container ($ACTIVE_COMPOSE)..." >&2
  docker compose -f "$ACTIVE_COMPOSE" --env-file "$ENV_FILE" exec -T server python -c '
import os, sqlite3, sys, tempfile

db_path = os.environ.get("DATABASE_PATH", "/app/data/sbs.sqlite3")
if not os.path.isfile(db_path) and os.path.isfile("/data/sbs.sqlite3"):
    db_path = "/data/sbs.sqlite3"
if not os.path.isfile(db_path):
    sys.stderr.write(f"Database not found inside container: {db_path}\n")
    sys.exit(2)

fd, tmp_path = tempfile.mkstemp(suffix=".sqlite3")
os.close(fd)
try:
    source = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True, timeout=30)
    target = sqlite3.connect(tmp_path)
    source.backup(target)
    check = target.execute("PRAGMA integrity_check").fetchone()[0]
    if check != "ok":
        raise RuntimeError(f"SQLite integrity_check failed: {check}")
    target.close()
    source.close()
    with open(tmp_path, "rb") as fh:
        while True:
            chunk = fh.read(65536)
            if not chunk:
                break
            sys.stdout.buffer.write(chunk)
finally:
    if os.path.exists(tmp_path):
        os.unlink(tmp_path)
' > "$TEMP_FILE"
else
  LIVE_DB="$DATA_DIR/sbs.sqlite3"
  if [[ ! -f "$LIVE_DB" ]]; then
    if [[ "$ALLOW_MISSING_DB" == "1" ]]; then
      echo "[backup] No existing SQLite database at $LIVE_DB (fresh deployment); skipping snapshot." >&2
      exit 0
    fi
    echo "[backup] ERROR: Live SQLite database not found at $LIVE_DB and no running server container." >&2
    exit 1
  fi
  echo "[backup] Server container stopped; taking consistent SQLite .backup directly from $LIVE_DB..." >&2
  python3 - "$LIVE_DB" "$TEMP_FILE" <<'PY'
import sqlite3, sys

src_path, dst_path = sys.argv[1], sys.argv[2]
source = sqlite3.connect(f"file:{src_path}?mode=ro", uri=True, timeout=30)
target = sqlite3.connect(dst_path)
try:
    source.backup(target)
    check = target.execute("PRAGMA integrity_check").fetchone()[0]
    if check != "ok":
        raise RuntimeError(f"SQLite integrity_check failed: {check}")
finally:
    target.close()
    source.close()
PY
fi

if [[ ! -s "$TEMP_FILE" ]]; then
  echo "[backup] ERROR: Snapshot file is empty." >&2
  exit 1
fi

PLAIN_SIZE_BYTES="$(wc -c < "$TEMP_FILE" | tr -d ' ')"

if [[ "$USE_ENCRYPTION" == "1" ]]; then
  OUT_FILE="$BACKUP_DIR/sbs-$STAMP.sqlite3.enc"
  echo "[backup] Encrypting snapshot via OpenSSL AES-256-CBC (PBKDF2 $OPENSSL_PBKDF2_ITER iter, SHA-256)..." >&2
  openssl enc -aes-256-cbc -pbkdf2 -iter "$OPENSSL_PBKDF2_ITER" -salt -md sha256 \
    -pass env:SBS_BACKUP_KEY \
    -in "$TEMP_FILE" \
    -out "$ENC_TEMP_FILE"
  chmod 600 "$ENC_TEMP_FILE"

  verify_encrypted_snapshot "$ENC_TEMP_FILE" "$PLAIN_SIZE_BYTES"
  secure_delete "$TEMP_FILE"

  mv "$ENC_TEMP_FILE" "$OUT_FILE"
  chmod 600 "$OUT_FILE"
  write_sha256 "$OUT_FILE"
else
  OUT_FILE="$BACKUP_DIR/sbs-$STAMP.sqlite3"
  echo "[backup] WARNING: SBS_BACKUP_KEY not configured — writing unencrypted snapshot. Set SBS_BACKUP_KEY in $ENV_FILE for AES-256 at-rest encryption." >&2
  mv "$TEMP_FILE" "$OUT_FILE"
  chmod 600 "$OUT_FILE"
  write_sha256 "$OUT_FILE"
fi

# Retention applies strictly to snapshots created by this script, never the live database.
find "$BACKUP_DIR" -maxdepth 1 \( \
  -name 'sbs-*.sqlite3' -o \
  -name 'sbs-*.sqlite3.sha256' -o \
  -name 'sbs-*.sqlite3.enc' -o \
  -name 'sbs-*.sqlite3.enc.sha256' \
\) -mtime +"$RETENTION_DAYS" -delete

SIZE_BYTES="$(wc -c < "$OUT_FILE" | tr -d ' ')"
if [[ "$USE_ENCRYPTION" == "1" ]]; then
  echo "[backup] OK: $OUT_FILE ($SIZE_BYTES bytes encrypted, AES-256-CBC PBKDF2-$OPENSSL_PBKDF2_ITER, PRAGMA integrity_check=ok)" >&2
else
  echo "[backup] OK: $OUT_FILE ($SIZE_BYTES bytes, PRAGMA integrity_check=ok)" >&2
fi
echo "$OUT_FILE"
