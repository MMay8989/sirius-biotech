#!/usr/bin/env bash
# Sirius.Biotech 2027 — Safe, Idempotent Yandex Cloud VM Deployment Script
# Target VM: biotech@158.160.205.107 (2 vCPU Intel Xeon avx512_vnni, 1.9 GiB RAM)
#
# Safety guarantees:
#   1. NEVER overwrites live .env, data/sbs.sqlite3 (-wal/-shm), or letsencrypt/.
#   2. Takes a consistent SQLite .backup via cloud-backup.sh BEFORE touching containers.
#   3. Optionally provisions a 2 GiB /swapfile (only if `swapon --show` is empty).
#   4. Syncs backend/, pwa/, shared/, deploy/, and A100 models/ -> /opt/sirius-biotech/.
#   5. Builds & starts Docker Compose, verifies all health/PWA/admin/API endpoints,
#      and prints exact copy-paste rollback instructions.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

REMOTE_HOST="${SBS_REMOTE_HOST:-biotech@158.160.205.107}"
PUBLIC_HOST="${SBS_PUBLIC_HOST:-158.160.205.107}"
REMOTE_DIR="${SBS_REMOTE_DIR:-/opt/sirius-biotech}"
SSH_KEY="${SBS_SSH_KEY:-}"
MODELS_DIR="${SBS_MODELS_DIR_LOCAL:-}"
AUTH_TOKEN="${SBS_VERIFY_TOKEN:-}"
PROVISION_SWAP=1
BUILD_PWA=1
SKIP_BUILD=0
DRY_RUN=0

usage() {
  cat <<'EOF'
Usage: deploy/deploy_yandex_vm.sh [options]

Options:
  --host USER@IP         SSH target (default: biotech@158.160.205.107)
  --public-host HOST     Public IP or domain for HTTPS checks (default: 158.160.205.107)
  --remote-dir PATH      Remote deployment root (default: /opt/sirius-biotech)
  --ssh-key PATH         Path to SSH private key
  --models-dir PATH      Local directory with A100 ONNX/Model2Vec artifacts
                         (auto-detects ./models or ./backend/models if omitted)
  --auth-token TOKEN     Optional participant Bearer token for 200 OK checks on
                         /api/v1/polls, /api/v1/partners, /api/v1/recsys/vector-pack
  --skip-swap            Skip automatic 2 GiB /swapfile provisioning check
  --skip-pwa-build       Skip running local pwa/build.py before sync
  --skip-build           Skip docker compose build (restart existing image)
  --dry-run              Validate local inputs and show planned sync/deploy steps only
  -h, --help             Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --host)          REMOTE_HOST="$2"; shift 2 ;;
    --public-host)   PUBLIC_HOST="$2"; shift 2 ;;
    --remote-dir)    REMOTE_DIR="$2"; shift 2 ;;
    --ssh-key)       SSH_KEY="$2"; shift 2 ;;
    --models-dir)    MODELS_DIR="$2"; shift 2 ;;
    --auth-token)    AUTH_TOKEN="$2"; shift 2 ;;
    --skip-swap)     PROVISION_SWAP=0; shift ;;
    --skip-pwa-build) BUILD_PWA=0; shift ;;
    --skip-build)    SKIP_BUILD=1; shift ;;
    --dry-run)       DRY_RUN=1; shift ;;
    -h|--help)       usage; exit 0 ;;
    *)
      echo "[deploy] ERROR: Unknown argument: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

log() {
  printf '[deploy %s] %s\n' "$(date -u +%H:%M:%SZ)" "$*"
}

die() {
  printf '[deploy] ERROR: %s\n' "$*" >&2
  exit 1
}

# 1. Local pre-flight validation
for req_dir in backend pwa shared deploy; do
  [[ -d "$REPO_ROOT/$req_dir" ]] || die "Missing required directory: $REPO_ROOT/$req_dir"
done
[[ -f "$REPO_ROOT/deploy/compose.cloud.yaml" ]] || die "Missing deploy/compose.cloud.yaml"
[[ -f "$REPO_ROOT/deploy/cloud-nginx.conf" ]] || die "Missing deploy/cloud-nginx.conf"
[[ -f "$REPO_ROOT/deploy/cloud-backup.sh" ]] || die "Missing deploy/cloud-backup.sh"

for cmd in ssh rsync python3; do
  command -v "$cmd" >/dev/null 2>&1 || die "Required local command not found: $cmd"
done

# Auto-detect A100 models directory if not explicitly supplied
if [[ -z "$MODELS_DIR" ]]; then
  if [[ -d "$REPO_ROOT/models" ]]; then
    MODELS_DIR="$REPO_ROOT/models"
  elif [[ -d "$REPO_ROOT/backend/models" ]]; then
    MODELS_DIR="$REPO_ROOT/backend/models"
  fi
fi

# Validate scripts locally before touching the remote host
bash -n "$REPO_ROOT/deploy/cloud-backup.sh" "$REPO_ROOT/deploy/deploy_yandex_vm.sh"

# Build PWA dist locally unless skipped
if [[ "$BUILD_PWA" == "1" ]]; then
  if [[ "$DRY_RUN" == "1" ]]; then
    log "[dry-run] Would run: python3 $REPO_ROOT/pwa/build.py"
  else
    log "Building attendee PWA bundle locally (pwa/build.py)..."
    python3 "$REPO_ROOT/pwa/build.py"
  fi
fi
if [[ "$DRY_RUN" == "0" && ! -f "$REPO_ROOT/pwa/dist/index.html" ]]; then
  die "pwa/dist/index.html not found; run python3 pwa/build.py first"
fi

RELEASE_ID="rel-$(date -u +%Y%m%dT%H%M%SZ)"
SSH_OPTS=(
  -o BatchMode=yes
  -o ConnectTimeout=20
  -o ConnectionAttempts=3
  -o ServerAliveInterval=15
  -o StrictHostKeyChecking=accept-new
)
if [[ -n "$SSH_KEY" ]]; then
  [[ -f "$SSH_KEY" ]] || die "SSH key not found: $SSH_KEY"
  SSH_OPTS+=(-i "$SSH_KEY")
fi

RSYNC_SSH="ssh"
for opt in "${SSH_OPTS[@]}"; do
  RSYNC_SSH+=" $(printf '%q' "$opt")"
done

run_ssh() {
  ssh "${SSH_OPTS[@]}" "$REMOTE_HOST" "$@"
}

if [[ "$DRY_RUN" == "1" ]]; then
  log "[dry-run] Release ID:   $RELEASE_ID"
  log "[dry-run] Target VM:    $REMOTE_HOST:$REMOTE_DIR"
  log "[dry-run] Public Host:  $PUBLIC_HOST"
  log "[dry-run] Models Dir:   ${MODELS_DIR:-<none found locally; will keep existing VM models>}"
  log "[dry-run] Swap check:   $([[ "$PROVISION_SWAP" == "1" ]] && echo 'enabled (2 GiB if swapon --show is empty)' || echo 'skipped')"
  log "[dry-run] Protected:    .env, data/sbs.sqlite3*, letsencrypt/, backups/"
  log "[dry-run] Sync plan:    backend/, pwa/, shared/, deploy/, models/ -> $REMOTE_DIR/"
  log "[dry-run] Verify URLs:  /health, /app/, /admin, /api/v1/polls, /api/v1/partners, /api/v1/recsys/vector-pack"
  exit 0
fi

# 2. Remote pre-flight: verify live .env & letsencrypt exist (NEVER overwrite!)
log "Running remote pre-flight checks on $REMOTE_HOST ($REMOTE_DIR)..."
run_ssh sudo bash -s -- "$REMOTE_DIR" "$RELEASE_ID" <<'REMOTE_PREFLIGHT'
set -euo pipefail
REMOTE_DIR="$1"
RELEASE_ID="$2"

mkdir -p "$REMOTE_DIR"/{deploy,data,models,backups,certbot-www,releases/"$RELEASE_ID",backend,shared,pwa}
mkdir -p "$REMOTE_DIR"/data/{uploads,chat-images,chat-files}
chown -R biotech:biotech "$REMOTE_DIR"/{deploy,models,backend,shared,pwa} 2>/dev/null || true

if [[ ! -f "$REMOTE_DIR/.env" ]]; then
  echo "[remote] ERROR: $REMOTE_DIR/.env does not exist." >&2
  echo "[remote] Create $REMOTE_DIR/.env (chmod 600) with ADMIN_CODE and PIN_LOOKUP_SECRET before deploying." >&2
  exit 1
fi

if [[ ! -f "$REMOTE_DIR/letsencrypt/live/sirius-public-ip/fullchain.pem" ]]; then
  echo "[remote] WARNING: TLS cert not found at $REMOTE_DIR/letsencrypt/live/sirius-public-ip/fullchain.pem" >&2
  echo "[remote] Proxy HTTPS startup will require valid certs under $REMOTE_DIR/letsencrypt/." >&2
fi

# Preserve pre-deploy deploy configs & container image tag for one-step rollback
if [[ -f "$REMOTE_DIR/deploy/compose.cloud.yaml" ]]; then
  cp -a "$REMOTE_DIR/deploy/compose.cloud.yaml" "$REMOTE_DIR/releases/$RELEASE_ID/compose.cloud.yaml.prev"
elif [[ -f "$REMOTE_DIR/compose.cloud.yaml" ]]; then
  cp -a "$REMOTE_DIR/compose.cloud.yaml" "$REMOTE_DIR/releases/$RELEASE_ID/compose.cloud.yaml.prev"
fi
if [[ -f "$REMOTE_DIR/deploy/cloud-nginx.conf" ]]; then
  cp -a "$REMOTE_DIR/deploy/cloud-nginx.conf" "$REMOTE_DIR/releases/$RELEASE_ID/cloud-nginx.conf.prev"
elif [[ -f "$REMOTE_DIR/cloud-nginx.conf" ]]; then
  cp -a "$REMOTE_DIR/cloud-nginx.conf" "$REMOTE_DIR/releases/$RELEASE_ID/cloud-nginx.conf.prev"
fi

if docker image inspect sirius-biotech-backend:latest >/dev/null 2>&1; then
  docker tag sirius-biotech-backend:latest "sirius-biotech-backend:rollback-$RELEASE_ID"
fi
REMOTE_PREFLIGHT

# 3. Upload cloud-backup.sh and take a consistent SQLite .backup BEFORE touching containers!
log "Uploading cloud-backup.sh and taking consistent SQLite .backup BEFORE touching containers..."
rsync -az -e "$RSYNC_SSH" \
  "$REPO_ROOT/deploy/cloud-backup.sh" \
  "$REMOTE_HOST:$REMOTE_DIR/deploy/cloud-backup.sh"

BACKUP_FILE="$(run_ssh "sudo chmod 750 $(printf '%q' "$REMOTE_DIR/deploy/cloud-backup.sh") && sudo DEPLOY_ROOT=$(printf '%q' "$REMOTE_DIR") ALLOW_MISSING_DB=1 bash $(printf '%q' "$REMOTE_DIR/deploy/cloud-backup.sh")")"
if [[ -n "$BACKUP_FILE" ]]; then
  log "Pre-deploy SQLite backup verified: $BACKUP_FILE"
else
  log "Pre-deploy backup skipped (fresh VM without existing sbs.sqlite3)."
fi

# 4. Optional safe 2 GiB /swapfile provisioning (only if swapon --show is empty)
if [[ "$PROVISION_SWAP" == "1" ]]; then
  log "Checking swap headroom on 1.9 GiB RAM VM..."
  run_ssh bash -s <<'REMOTE_SWAP'
set -euo pipefail
if [[ -n "$(swapon --show --noheadings 2>/dev/null || true)" ]]; then
  echo "[remote] Swap already active:"
  swapon --show
  exit 0
fi

AVAIL_MB="$(df -Pm / | awk 'NR==2 {print $4}')"
if (( AVAIL_MB < 4096 )); then
  echo "[remote] WARNING: Only ${AVAIL_MB} MiB free on /; skipping 2 GiB /swapfile creation." >&2
  exit 0
fi

SUDO=""
if [[ "$(id -u)" -ne 0 ]]; then
  if sudo -n true 2>/dev/null; then
    SUDO="sudo"
  else
    echo "[remote] WARNING: Non-interactive sudo unavailable; skipping /swapfile provisioning." >&2
    exit 0
  fi
fi

echo "[remote] Provisioning 2 GiB /swapfile for Docker build & ONNX memory headroom..."
if [[ ! -f /swapfile ]]; then
  $SUDO fallocate -l 2G /swapfile 2>/dev/null || $SUDO dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none
fi
$SUDO chmod 600 /swapfile
$SUDO mkswap /swapfile >/dev/null
$SUDO swapon /swapfile
if ! grep -q '^/swapfile ' /etc/fstab; then
  echo '/swapfile none swap sw 0 0' | $SUDO tee -a /etc/fstab >/dev/null
fi
$SUDO sysctl -w vm.swappiness=10 >/dev/null 2>&1 || true
swapon --show
REMOTE_SWAP
fi

# 5. Sync monorepo directories -> /opt/sirius-biotech/ (strictly protecting live state)
log "Syncing backend/ -> $REMOTE_DIR/backend/ ..."
rsync -az --delete -e "$RSYNC_SSH" \
  --exclude '.pytest_cache/' \
  --exclude '__pycache__/' \
  --exclude '*.pyc' \
  --exclude '.env' \
  --exclude '.env.*' \
  --exclude 'data/' \
  --exclude 'models/' \
  "$REPO_ROOT/backend/" \
  "$REMOTE_HOST:$REMOTE_DIR/backend/"

log "Syncing shared/ -> $REMOTE_DIR/shared/ ..."
rsync -az --delete -e "$RSYNC_SSH" \
  --exclude '.DS_Store' \
  "$REPO_ROOT/shared/" \
  "$REMOTE_HOST:$REMOTE_DIR/shared/"

log "Syncing pwa/ -> $REMOTE_DIR/pwa/ (preserving runtime assets)..."
rsync -az -e "$RSYNC_SSH" \
  --exclude '.DS_Store' \
  "$REPO_ROOT/pwa/" \
  "$REMOTE_HOST:$REMOTE_DIR/pwa/"

log "Syncing deploy/ -> $REMOTE_DIR/deploy/ (strictly excluding .env, data, letsencrypt, models, backups)..."
rsync -az -e "$RSYNC_SSH" \
  --exclude '.DS_Store' \
  --exclude '.env' \
  --exclude '.env.*' \
  --exclude 'data' \
  --exclude 'data/' \
  --exclude 'letsencrypt' \
  --exclude 'letsencrypt/' \
  --exclude 'models' \
  --exclude 'models/' \
  --exclude 'certbot-www' \
  --exclude 'certbot-www/' \
  --exclude 'backups' \
  --exclude 'backups/' \
  "$REPO_ROOT/deploy/" \
  "$REMOTE_HOST:$REMOTE_DIR/deploy/"

if [[ -n "$MODELS_DIR" && -d "$MODELS_DIR" ]]; then
  if find "$MODELS_DIR" -maxdepth 2 -type f \( -name '*.onnx' -o -name '*.onnx.zst' -o -name '*.json' -o -name '*.bin' -o -name '*.sbsv' -o -name '*.txt' \) | grep -q .; then
    log "Syncing A100 ML models from $MODELS_DIR -> $REMOTE_DIR/models/ ..."
    rsync -az -e "$RSYNC_SSH" \
      --exclude '.DS_Store' \
      --exclude 'model_fp32.onnx' \
      "$MODELS_DIR/" \
      "$REMOTE_HOST:$REMOTE_DIR/models/"
  else
    log "No compiled ML weight files found in $MODELS_DIR; keeping existing $REMOTE_DIR/models/."
  fi
else
  log "No local models directory detected; keeping existing $REMOTE_DIR/models/ (fallback embedder remains active)."
fi

# Also sync compact Biotech Model2Vec INT8 fallback weight from shared/ml/ if present
if [[ -f "$REPO_ROOT/shared/ml/biotech_m2v_int8.bin" ]]; then
  log "Syncing shared/ml/biotech_m2v_int8.bin -> $REMOTE_DIR/models/ ..."
  rsync -az -e "$RSYNC_SSH" \
    "$REPO_ROOT/shared/ml/biotech_m2v_int8.bin" \
    "$REMOTE_HOST:$REMOTE_DIR/models/biotech_m2v_int8.bin"
fi

# 6. Prepare safe symlinks, build image once, and start Compose stack
log "Building and starting Docker Compose stack on $REMOTE_HOST..."
run_ssh sudo bash -s -- "$REMOTE_DIR" "$SKIP_BUILD" <<'REMOTE_DEPLOY'
set -euo pipefail
REMOTE_DIR="$1"
SKIP_BUILD="$2"

cd "$REMOTE_DIR"

# Ensure live runtime directories exist without ever modifying existing DB or certs
mkdir -p "$REMOTE_DIR/data"/{uploads,chat-images,chat-files} "$REMOTE_DIR/models" "$REMOTE_DIR/certbot-www" "$REMOTE_DIR/pwa/dist"

# If compressed A100 ONNX INT8 weights were synced, decompress cleanly for embed_worker
if [[ -f "$REMOTE_DIR/models/model_int8.onnx.zst" ]]; then
  if [[ ! -f "$REMOTE_DIR/models/model_int8.onnx" || "$REMOTE_DIR/models/model_int8.onnx.zst" -nt "$REMOTE_DIR/models/model_int8.onnx" ]]; then
    if command -v zstd >/dev/null 2>&1; then
      echo "[remote] Decompressing models/model_int8.onnx.zst -> models/model_int8.onnx ..."
      zstd -df --keep "$REMOTE_DIR/models/model_int8.onnx.zst" -o "$REMOTE_DIR/models/model_int8.onnx"
    else
      echo "[remote] WARNING: zstd not installed; install zstd to unpack model_int8.onnx.zst (biotech_m2v_int8.bin/fallback remains active)." >&2
    fi
  fi
fi

# Preserve ONLY Kotlin-JS navigator core.js and splash PNGs from flat /opt/sirius-biotech/pwa/ into pwa/dist/
# NEVER copy legacy raw assets/map/* (which would risk leaking unmasked floor1/floor3/staff data!).
if [[ -f "$REMOTE_DIR/pwa/navigator/core.js" && ! -f "$REMOTE_DIR/pwa/dist/navigator/core.js" ]]; then
  mkdir -p "$REMOTE_DIR/pwa/dist/navigator"
  cp -a "$REMOTE_DIR/pwa/navigator/core.js" "$REMOTE_DIR/pwa/dist/navigator/core.js"
fi
for sp in "$REMOTE_DIR"/pwa/assets/splash-*.png "$REMOTE_DIR"/pwa/assets/icon-*.png; do
  if [[ -f "$sp" ]]; then
    mkdir -p "$REMOTE_DIR/pwa/dist/assets"
    cp -an "$sp" "$REMOTE_DIR/pwa/dist/assets/" 2>/dev/null || true
  fi
done

# Ensure non-root backend UID 10001 can read/write newly created data subdirs (best-effort if non-root)
if [[ "$(id -u)" -eq 0 ]]; then
  chown -R 10001:10001 "$REMOTE_DIR/data"
elif sudo -n true 2>/dev/null; then
  sudo chown -R 10001:10001 "$REMOTE_DIR/data"
fi

# Create safe symlinks inside deploy/ so ./data, ./models, ./letsencrypt, ./certbot-www
# always resolve cleanly to /opt/sirius-biotech/{data,models,letsencrypt,certbot-www}
for link_name in data models letsencrypt certbot-www; do
  target="$REMOTE_DIR/deploy/$link_name"
  if [[ -L "$target" ]]; then
    ln -sfn "../$link_name" "$target"
  elif [[ ! -e "$target" ]]; then
    ln -s "../$link_name" "$target"
  fi
done

chmod +x "$REMOTE_DIR/deploy/cloud-backup.sh" "$REMOTE_DIR/deploy/deploy_yandex_vm.sh" 2>/dev/null || true

export SBS_ENV_FILE="$REMOTE_DIR/.env"
export SBS_DATA_DIR="$REMOTE_DIR/data"
export SBS_MODELS_DIR="$REMOTE_DIR/models"
export SBS_LETSENCRYPT_DIR="$REMOTE_DIR/letsencrypt"
export SBS_PWA_DIR="$REMOTE_DIR/pwa/dist"
export SBS_CERTBOT_WWW_DIR="$REMOTE_DIR/certbot-www"

COMPOSE_CMD=(docker compose -f "$REMOTE_DIR/deploy/compose.cloud.yaml" --env-file "$REMOTE_DIR/.env")

# Validate rendered compose configuration before touching running services
"${COMPOSE_CMD[@]}" config -q

if [[ "$SKIP_BUILD" != "1" ]]; then
  # Build the shared backend image ONCE (server, embed_worker, and mailer all share sirius-biotech-backend:latest)
  "${COMPOSE_CMD[@]}" build server
fi

# If a legacy pre-monorepo compose stack at /opt/sirius-biotech/compose.cloud.yaml is
# holding ports 80/443 under a different project name, stop it cleanly before cutover.
if [[ -f "$REMOTE_DIR/compose.cloud.yaml" ]]; then
  LEGACY_IDS="$(docker compose -f "$REMOTE_DIR/compose.cloud.yaml" --env-file "$REMOTE_DIR/.env" ps -q 2>/dev/null || true)"
  if [[ -n "$LEGACY_IDS" ]]; then
    echo "[remote] Stopping legacy pre-monorepo compose stack prior to cutover..."
    docker compose -f "$REMOTE_DIR/compose.cloud.yaml" --env-file "$REMOTE_DIR/.env" down --remove-orphans
  fi
fi

"${COMPOSE_CMD[@]}" up -d --remove-orphans

# Wait for server container to report healthy (up to 90s)
echo "[remote] Waiting for server container healthcheck..."
SERVER_CID="$("${COMPOSE_CMD[@]}" ps -q server)"
HEALTHY=0
for _ in $(seq 1 30); do
  STATUS="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$SERVER_CID" 2>/dev/null || echo unknown)"
  if [[ "$STATUS" == "healthy" ]]; then
    HEALTHY=1
    break
  fi
  sleep 3
done

"${COMPOSE_CMD[@]}" ps
if [[ "$HEALTHY" != "1" ]]; then
  echo "[remote] ERROR: server container did not become healthy in time (status=$STATUS)." >&2
  "${COMPOSE_CMD[@]}" logs --tail=60 server proxy
  exit 1
fi

# Check Nginx config inside proxy
"${COMPOSE_CMD[@]}" exec -T proxy nginx -t
REMOTE_DEPLOY

# 7. Post-deploy endpoint & security verification
log "Verifying live endpoints (/health, /app/, /admin, /api/v1/polls, /api/v1/partners, /api/v1/recsys/vector-pack)..."
run_ssh bash -s -- "$PUBLIC_HOST" "$AUTH_TOKEN" <<'REMOTE_VERIFY'
set -euo pipefail
PUBLIC_HOST="${1:-158.160.205.107}"
AUTH_TOKEN="${2:-}"

CURL_HTTPS=(curl --resolve "${PUBLIC_HOST}:443:127.0.0.1" --max-time 10 -sS)

# 7a. Loopback API check (must be reachable on 127.0.0.1:8000 only)
LOCAL_HEALTH="$(curl --max-time 5 -fsS http://127.0.0.1:8000/health)"
echo "[verify] loopback /health -> $LOCAL_HEALTH"

# 7b. Port 80 HTTP -> HTTPS redirect
HTTP_CODE="$(curl --max-time 5 -s -o /dev/null -w '%{http_code}' -H "Host: ${PUBLIC_HOST}" http://127.0.0.1/)"
[[ "$HTTP_CODE" == "301" ]] || { echo "[verify] ERROR: Expected 301 redirect on port 80, got $HTTP_CODE" >&2; exit 1; }
echo "[verify] HTTP :80 redirect -> $HTTP_CODE"

# 7c. Public HTTPS /health + security headers
HEALTH_HEADERS="$(mktemp)"
trap 'rm -f "$HEALTH_HEADERS"' EXIT
HEALTH_BODY="$("${CURL_HTTPS[@]}" -D "$HEALTH_HEADERS" -f "https://${PUBLIC_HOST}/health")"
echo "$HEALTH_BODY" | grep -q '"ok"' || { echo "[verify] ERROR: Unexpected /health body: $HEALTH_BODY" >&2; exit 1; }
grep -qi '^x-content-type-options:.*nosniff' "$HEALTH_HEADERS" || { echo "[verify] ERROR: Missing X-Content-Type-Options header" >&2; exit 1; }
grep -qi '^x-frame-options:.*DENY' "$HEALTH_HEADERS" || { echo "[verify] ERROR: Missing X-Frame-Options header" >&2; exit 1; }
grep -qi '^referrer-policy:.*no-referrer' "$HEALTH_HEADERS" || { echo "[verify] ERROR: Missing Referrer-Policy header" >&2; exit 1; }
echo "[verify] HTTPS /health -> 200 OK (security headers verified)"

# 7d. PWA /app/ and Admin /admin
APP_CODE="$("${CURL_HTTPS[@]}" -o /dev/null -w '%{http_code}' "https://${PUBLIC_HOST}/app/")"
[[ "$APP_CODE" == "200" ]] || { echo "[verify] ERROR: /app/ returned HTTP $APP_CODE" >&2; exit 1; }
echo "[verify] HTTPS /app/ -> $APP_CODE OK"

ADMIN_CODE="$("${CURL_HTTPS[@]}" -o /dev/null -w '%{http_code}' "https://${PUBLIC_HOST}/admin")"
[[ "$ADMIN_CODE" == "200" ]] || { echo "[verify] ERROR: /admin returned HTTP $ADMIN_CODE" >&2; exit 1; }
echo "[verify] HTTPS /admin -> $ADMIN_CODE OK"

# 7e. Protected API modules: /api/v1/polls, /api/v1/partners, /api/v1/recsys/vector-pack
for endpoint in /api/v1/polls /api/v1/partners /api/v1/recsys/vector-pack; do
  if [[ -n "$AUTH_TOKEN" ]]; then
    CODE="$("${CURL_HTTPS[@]}" -H "Authorization: Bearer ${AUTH_TOKEN}" -o /dev/null -w '%{http_code}' "https://${PUBLIC_HOST}${endpoint}")"
    [[ "$CODE" == "200" ]] || { echo "[verify] ERROR: ${endpoint} returned HTTP ${CODE} with Bearer token" >&2; exit 1; }
    echo "[verify] HTTPS ${endpoint} (authenticated) -> ${CODE} OK"
  else
    CODE="$("${CURL_HTTPS[@]}" -o /dev/null -w '%{http_code}' "https://${PUBLIC_HOST}${endpoint}")"
    if [[ "$CODE" != "200" && "$CODE" != "401" ]]; then
      echo "[verify] ERROR: ${endpoint} returned unexpected HTTP ${CODE} (expected 200 or auth-enforced 401)" >&2
      exit 1
    fi
    echo "[verify] HTTPS ${endpoint} -> HTTP ${CODE} (route active & auth-enforced; pass --auth-token for 200 check)"
  fi
done

# 7f. Print live container RAM snapshot
docker stats --no-stream --format 'table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}\t{{.MemPerc}}'
REMOTE_VERIFY

# 8. Print clean rollback instructions
cat <<EOF

================================================================================
 DEPLOYMENT SUCCEEDED — Sirius.Biotech 2027 ($RELEASE_ID)
================================================================================
 Target VM:        $REMOTE_HOST ($REMOTE_DIR)
 Live HTTPS:       https://${PUBLIC_HOST}/app/
 Organizer Panel:  https://${PUBLIC_HOST}/admin
 Pre-Deploy DB:    ${BACKUP_FILE:-<none (fresh VM)>}
 Release Snapshot: ${REMOTE_DIR}/releases/${RELEASE_ID}

 --- ROLLBACK INSTRUCTIONS (if needed) ---
 1) Roll back backend container image + previous compose/nginx config:
    ssh ${REMOTE_HOST} '
      set -euo pipefail
      cd ${REMOTE_DIR}
      docker tag sirius-biotech-backend:rollback-${RELEASE_ID} sirius-biotech-backend:latest
      [ -f releases/${RELEASE_ID}/compose.cloud.yaml.prev ] && cp -a releases/${RELEASE_ID}/compose.cloud.yaml.prev deploy/compose.cloud.yaml
      [ -f releases/${RELEASE_ID}/cloud-nginx.conf.prev ] && cp -a releases/${RELEASE_ID}/cloud-nginx.conf.prev deploy/cloud-nginx.conf
      docker compose -f deploy/compose.cloud.yaml --env-file .env up -d --no-build
      curl -fsS http://127.0.0.1:8000/health
    '

 2) Roll back SQLite database ONLY if data/schema recovery is required:
    ssh ${REMOTE_HOST} '
      set -euo pipefail
      cd ${REMOTE_DIR}
      docker compose -f deploy/compose.cloud.yaml --env-file .env stop server embed_worker mailer
      cp -a data/sbs.sqlite3 "backups/pre-rollback-\$(date -u +%Y%m%dT%H%M%SZ).sqlite3"
      rm -f data/sbs.sqlite3-wal data/sbs.sqlite3-shm
      cp -a ${BACKUP_FILE:-backups/sbs-<TIMESTAMP>.sqlite3} data/sbs.sqlite3
      chown 10001:10001 data/sbs.sqlite3 || sudo chown 10001:10001 data/sbs.sqlite3
      docker compose -f deploy/compose.cloud.yaml --env-file .env start server embed_worker mailer
      curl -fsS http://127.0.0.1:8000/health
    '
================================================================================
EOF
