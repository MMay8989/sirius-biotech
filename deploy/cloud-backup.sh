#!/usr/bin/env bash
# Sirius.Biotech 2027 — Consistent Online SQLite Backup (.backup API + integrity_check)
# Safe for cron/systemd timers and pre-deploy hooks. Never mutates the live DB.

set -euo pipefail

DEPLOY_ROOT="${DEPLOY_ROOT:-/opt/sirius-biotech}"
DATA_DIR="${DATA_DIR:-$DEPLOY_ROOT/data}"
BACKUP_DIR="${BACKUP_DIR:-$DEPLOY_ROOT/backups}"
ENV_FILE="${ENV_FILE:-$DEPLOY_ROOT/.env}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"
ALLOW_MISSING_DB="${ALLOW_MISSING_DB:-0}"

cd "$DEPLOY_ROOT"
umask 077
mkdir -p "$BACKUP_DIR"

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="$BACKUP_DIR/sbs-$STAMP.sqlite3"
TEMP_FILE="$BACKUP_DIR/.snapshot-$STAMP.tmp"
trap 'rm -f "$TEMP_FILE"' EXIT HUP INT TERM

# Resolve active Compose file if a server container is currently running
COMPOSE_FILE=""
if [[ -f "$DEPLOY_ROOT/deploy/compose.cloud.yaml" ]]; then
  COMPOSE_FILE="$DEPLOY_ROOT/deploy/compose.cloud.yaml"
elif [[ -f "$DEPLOY_ROOT/compose.cloud.yaml" ]]; then
  COMPOSE_FILE="$DEPLOY_ROOT/compose.cloud.yaml"
fi

compose_server_running() {
  local cf="$1"
  [[ -n "$cf" && -f "$cf" && -f "$ENV_FILE" ]] || return 1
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

mv "$TEMP_FILE" "$OUT_FILE"
chmod 600 "$OUT_FILE"

if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$OUT_FILE" > "$OUT_FILE.sha256"
  chmod 600 "$OUT_FILE.sha256"
elif command -v shasum >/dev/null 2>&1; then
  shasum -a 256 "$OUT_FILE" > "$OUT_FILE.sha256"
  chmod 600 "$OUT_FILE.sha256"
fi

# Retention applies strictly to snapshots created by this script, never the live database.
find "$BACKUP_DIR" -maxdepth 1 \( -name 'sbs-*.sqlite3' -o -name 'sbs-*.sqlite3.sha256' \) -mtime +"$RETENTION_DAYS" -delete

SIZE_BYTES="$(wc -c < "$OUT_FILE" | tr -d ' ')"
echo "[backup] OK: $OUT_FILE ($SIZE_BYTES bytes, PRAGMA integrity_check=ok)" >&2
echo "$OUT_FILE"
