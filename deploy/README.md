# Sirius.Biotech 2027 — Cloud Operations Runbook (`deploy/`)

Production deployment and operations guide for the **Sirius.Biotech 2027** unified monorepo on Yandex Cloud.

---

## 1. Live VM Specifications & Memory Budget

| Property | Value |
| :--- | :--- |
| **Provider / IP** | Yandex Cloud · `158.160.205.107` |
| **SSH Target** | `biotech@158.160.205.107` |
| **OS / Runtime** | Ubuntu 24.04 LTS · Docker Engine + Compose v2 |
| **CPU** | 2 vCPU Intel Xeon (`avx512_vnni` capable for INT8 ONNX Runtime) |
| **RAM** | **1.9 GiB** physical RAM + **2 GiB `/swapfile`** (`vm.swappiness=10`) |
| **Deploy Root** | `/opt/sirius-biotech` |
| **Public URLs** | `https://158.160.205.107/app/` (PWA) · `https://158.160.205.107/admin` (Admin) |

### Hardened Service Topology (`compose.cloud.yaml`)

| Service | Image / Command | `mem_limit` | Network / Ports | Security & Mounts |
| :--- | :--- | :---: | :--- | :--- |
| **`server`** | `../backend` · `uvicorn main:app --port 8000 --workers 1 --proxy-headers` | **512 MiB** | `127.0.0.1:8000` (loopback only) | `read_only`, `cap_drop: [ALL]`, `/tmp` tmpfs, `./data:/app/data`, `./models:/app/models:ro`, `../pwa/dist:/app/pwa:ro` |
| **`embed_worker`** | `../backend` · `python embed_worker.py --interval 60 --model-dir /app/models` | **384 MiB** | Internal only | `read_only`, `cap_drop: [ALL]`, `OMP_NUM_THREADS=1`, `ORT_INTRA_OP_NUM_THREADS=1`, `./data:/app/data`, `./models:/app/models:ro` |
| **`mailer`** | `../backend` · `python mail_worker.py` | **128 MiB** | Internal only | `read_only`, `cap_drop: [ALL]`, `./data:/app/data` |
| **`proxy`** | `nginx:1.27-alpine` | **96 MiB** | `80:80`, `443:443` | HTTP→HTTPS redirect, ACME webroot, TLS 1.2/1.3, SSE (`/api/v1/events`, `/events`), strict CSP & security headers, `12m` upload cap |
| **Total Cap** | — | **1120 MiB** | — | Leaves ~825 MiB for Ubuntu kernel, Docker daemon, and SQLite page cache |

### Protected Live State (Never Overwritten by Deploys)

- `/opt/sirius-biotech/.env` (`chmod 600`: `ADMIN_CODE`, `ADMIN_VIEWER_CODE`, `PIN_LOOKUP_SECRET`, `SBS_SMTP_*`)
- `/opt/sirius-biotech/data/sbs.sqlite3` (plus `uploads/`, `chat-images/`, `chat-files/`, owned `10001:10001`)
- `/opt/sirius-biotech/letsencrypt/` (TLS certificates and renewal configs)
- `/opt/sirius-biotech/backups/` (7-day rolling SQLite snapshots)

---

## 2. Deployment & Low-Downtime Upgrade Procedure

Run from the monorepo root (`sirius-biotech-2027/`):

```bash
# Dry-run check (validates local scripts, paths, and sync plan without touching VM)
bash deploy/deploy_yandex_vm.sh --dry-run

# Production deploy (builds PWA, runs pre-deploy SQLite .backup, ensures 2G swap,
# syncs backend/pwa/shared/deploy/models, builds image once, restarts & verifies)
bash deploy/deploy_yandex_vm.sh --ssh-key ~/.ssh/sbs_yandex_ed25519

# Optional: include A100 model weights dir and a participant token for 200 OK API checks
bash deploy/deploy_yandex_vm.sh \
  --ssh-key ~/.ssh/sbs_yandex_ed25519 \
  --models-dir ./backend/models \
  --auth-token "$SBS_VERIFY_TOKEN"
```

### What Happens During an Upgrade

1. **Pre-flight & Snapshot:** Verifies `.env` and TLS certificates exist, tags the current `sirius-biotech-backend:latest` image as `rollback-<release>`, and archives prior `compose.cloud.yaml` / `cloud-nginx.conf`.
2. **Pre-deploy SQLite Backup:** Runs `deploy/cloud-backup.sh` via SQLite's online `.backup` API + `PRAGMA integrity_check` **before** stopping or rebuilding any container.
3. **Swap Headroom:** If `swapon --show` is empty (and ≥ 4 GiB disk is free), creates and activates a `2 GiB` `/swapfile` (`chmod 600`, `vm.swappiness=10`).
4. **Sync & Single Build:** Syncs `backend/`, `shared/`, `pwa/` (including `pwa/dist/`), `deploy/`, and optional `models/` (automatically unpacking `model_int8.onnx.zst` via `zstd` when present and syncing `shared/ml/biotech_m2v_int8.bin` as edge/fallback weight) while strictly excluding `.env`, `data/`, `letsencrypt/`, and `backups/`. Builds `sirius-biotech-backend:latest` **once** (avoiding parallel pip/compiler RAM spikes).
5. **Cutover & Verification:** Recreates changed containers (`up -d --remove-orphans`), waits for `server` healthcheck, runs `nginx -t`, checks loopback `/health`, HTTP `301` redirect, HTTPS `/health` + security headers, `/app/`, `/admin`, `/api/v1/polls`, `/api/v1/partners`, and `/api/v1/recsys/vector-pack`.
6. **PWA-Only Zero-Downtime Update:** Static files under `/opt/sirius-biotech/pwa/dist/` are bind-mounted into `proxy`; syncing `pwa/dist/` updates `/app/` immediately with zero container restarts.

---

## 3. Backup & Restore

### Automated & On-Demand Backups (`deploy/cloud-backup.sh`)

`cloud-backup.sh` uses SQLite's consistent online `.backup` API (safe under WAL mode and live traffic), verifies `PRAGMA integrity_check == ok`, writes a `.sha256` checksum alongside the snapshot, and prunes snapshots older than 7 days (`RETENTION_DAYS=7`).

```bash
# Manual backup on the VM
sudo /opt/sirius-biotech/deploy/cloud-backup.sh

# Inspect recent backups
ls -lh /opt/sirius-biotech/backups/
```

Schedule via cron or systemd timer (`sirius-backup.timer`) running daily as root:
```cron
15 3 * * * /opt/sirius-biotech/deploy/cloud-backup.sh >> /var/log/sirius-backup.log 2>&1
```

> **Off-VM Copies:** On-VM snapshots protect against bad deploys or accidental edits, not VM/disk loss. Periodically pull encrypted copies from `/opt/sirius-biotech/backups/` off-host.

### Restoring a Backup

```bash
cd /opt/sirius-biotech

# 1. Verify snapshot checksum and SQLite integrity before touching live data
sha256sum -c backups/sbs-<TIMESTAMP>.sqlite3.sha256
python3 -c "import sqlite3; c=sqlite3.connect('backups/sbs-<TIMESTAMP>.sqlite3'); assert c.execute('PRAGMA integrity_check').fetchone()[0]=='ok'; print('OK')"

# 2. Stop all database writers (proxy stays up returning 502 briefly, or stop all)
docker compose -f deploy/compose.cloud.yaml --env-file .env stop server embed_worker mailer

# 3. Preserve current DB just in case, remove stale WAL/SHM, restore snapshot
cp -a data/sbs.sqlite3 "backups/pre-restore-$(date -u +%Y%m%dT%H%M%SZ).sqlite3"
rm -f data/sbs.sqlite3-wal data/sbs.sqlite3-shm
cp -a backups/sbs-<TIMESTAMP>.sqlite3 data/sbs.sqlite3
sudo chown 10001:10001 data/sbs.sqlite3

# 4. Start writers and verify health
docker compose -f deploy/compose.cloud.yaml --env-file .env start server embed_worker mailer
curl -fsS http://127.0.0.1:8000/health
```

---

## 4. TLS Certificates & Zero-Downtime Renewal

`proxy` serves port `80` solely for:
- `/.well-known/acme-challenge/` → `/var/www/certbot` (host `/opt/sirius-biotech/certbot-www`)
- All other HTTP requests → `301 https://$host$request_uri`

Let's Encrypt IP certificates (`158.160.205.107`, stored under `/opt/sirius-biotech/letsencrypt/live/sirius-public-ip/`) are short-lived, so renew twice daily with **zero downtime** using webroot mode (no need to stop `proxy` on port 80):

```bash
cd /opt/sirius-biotech

# Zero-downtime webroot renewal + Nginx reload
docker run --rm \
  -v /opt/sirius-biotech/letsencrypt:/etc/letsencrypt \
  -v /opt/sirius-biotech/certbot-www:/var/www/certbot \
  certbot/certbot:v5.4.0 renew \
    --webroot -w /var/www/certbot \
    --quiet

docker compose -f deploy/compose.cloud.yaml --env-file .env exec -T proxy nginx -t
docker compose -f deploy/compose.cloud.yaml --env-file .env exec -T proxy nginx -s reload
```

> **Migrating from legacy `renew-public-tls.sh`:** The legacy script bound Certbot standalone to host port `80` (`-p 80:80`). Because `proxy` now binds `80:80` to handle HTTP→HTTPS redirects and ACME webroot challenges, update `sirius-tls.service` to use the webroot command above (and ensure `/opt/sirius-biotech/letsencrypt/renewal/sirius-public-ip.conf` uses `authenticator = webroot` with `[[webroot_map]]` pointing to `/var/www/certbot`).

### Check Certificate Expiry

```bash
openssl x509 -in /opt/sirius-biotech/letsencrypt/live/sirius-public-ip/fullchain.pem -noout -dates -subject
```

---

## 5. Quick Diagnostics

```bash
cd /opt/sirius-biotech

# Service status & health
docker compose -f deploy/compose.cloud.yaml --env-file .env ps

# Live memory & CPU usage (verify total stays well within 1.9 GiB RAM)
docker stats --no-stream

# Tail logs (no PII or access logs are emitted)
docker compose -f deploy/compose.cloud.yaml --env-file .env logs -f --tail=100 server embed_worker mailer proxy

# Run a one-off embedding sync manually
docker compose -f deploy/compose.cloud.yaml --env-file .env exec -T embed_worker \
  python embed_worker.py --once --model-dir /app/models
```
