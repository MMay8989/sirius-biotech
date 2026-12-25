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

- `/opt/sirius-biotech/.env` (`chmod 600`: `ADMIN_CODE`, `ADMIN_VIEWER_CODE`, `PIN_LOOKUP_SECRET`, `SBS_QR_SECRET`, `SBS_STORAGE_KEY`, `SBS_BACKUP_KEY`, `SBS_REQUIRE_VERIFIED_ONBOARDING`, `SBS_SMTP_*`)
- `/opt/sirius-biotech/data/sbs.sqlite3` (plus `uploads/`, `chat-images/`, `chat-files/`, owned `10001:10001`)
- `/opt/sirius-biotech/letsencrypt/` (TLS certificates and renewal configs)
- `/opt/sirius-biotech/backups/` (7-day rolling encrypted SQLite snapshots `sbs-*.sqlite3.enc` + `.sha256`)

### Production Security Defaults (`compose.cloud.yaml`)

| Variable | Default in `compose.cloud.yaml` | Purpose |
| :--- | :---: | :--- |
| `SBS_ENV` | `production` | Enforces production profile; rejects demo secrets and unsafe defaults (`BT-I-001`) |
| `SBS_DEMO_MAIL` | `"0"` | Disables OTP leakage in HTTP responses; requires real SMTP delivery (`BT-I-001`) |
| `SBS_ENCRYPT_MESSAGES` | `"1"` | Enables at-rest encryption for private chat messages and stored attachments (`BT-I-013`) |
| `SBS_STORAGE_KEY` | `${SBS_STORAGE_KEY:-}` | Application-level encryption key loaded from `/opt/sirius-biotech/.env` (`BT-I-013`) |
| `SBS_ADMIN_IDLE_SECONDS` | `"1800"` | Enforces 30-minute inactivity timeout for web admin/viewer sessions (`BT-I-011`) |
| `SBS_REQUIRE_VERIFIED_ONBOARDING` | `${SBS_REQUIRE_VERIFIED_ONBOARDING:-false}` | Gates catalog/chats/meetings on verified email & completed profile (`BT-I-012`). Keep `false` during live migration of the existing 9 accounts, then set `SBS_REQUIRE_VERIFIED_ONBOARDING=true` in `.env` once verified emails are populated |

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

## 3. Encrypted Backups, Systemd Timer & Verified Restore (`BT-I-013`)

### 3.1 Encrypted Backup Setup (`deploy/cloud-backup.sh`)

`deploy/cloud-backup.sh` takes a consistent online snapshot via SQLite's `.backup` API (safe under WAL mode and live traffic), verifies `PRAGMA integrity_check == ok`, and when `SBS_BACKUP_KEY` is configured (or `--encrypt` is passed):

1. Encrypts the snapshot using **OpenSSL AES-256-CBC** with **PBKDF2-HMAC-SHA256 (`600,000` iterations, random salt)** via `env:SBS_BACKUP_KEY` (never exposed in process arguments), producing `sbs-<TIMESTAMP>.sqlite3.enc`.
2. Verifies the ciphertext `Salted__` header and stream-decrypts in memory to confirm the `SQLite format 3` magic header and exact byte count without writing plaintext back to disk.
3. Securely removes the temporary plaintext snapshot (`shred -u -z -n 1`, with zero-overwrite fallback).
4. Writes a `chmod 600` `.sha256` checksum sidecar and enforces 7-day rolling retention (`RETENTION_DAYS=7`) strictly on backup files.

Generate and store `SBS_BACKUP_KEY` (and `SBS_STORAGE_KEY`) in `/opt/sirius-biotech/.env` (`chmod 600`), and archive an offline copy of both keys in Yandex Cloud Lockbox / offline password vault:

```bash
# On the VM (as root or biotech with sudo):
umask 077
printf 'SBS_BACKUP_KEY=%s\n' "$(openssl rand -base64 32)" | sudo tee -a /opt/sirius-biotech/.env >/dev/null
printf 'SBS_STORAGE_KEY=%s\n' "$(openssl rand -base64 32)" | sudo tee -a /opt/sirius-biotech/.env >/dev/null
sudo chmod 600 /opt/sirius-biotech/.env

# Run an immediate enforced encrypted backup
sudo /opt/sirius-biotech/deploy/cloud-backup.sh --encrypt

# Inspect recent encrypted snapshots and checksums
ls -lh /opt/sirius-biotech/backups/
```

### 3.2 Installing the Daily Systemd Timer (`sbs-backup.timer`)

`deploy/sbs-backup.service` and `deploy/sbs-backup.timer` schedule an automated encrypted backup every day at **03:15 UTC** (+ up to 15 minutes randomized delay, `Persistent=true` to catch up after reboots).

```bash
# Install unit files on the VM
sudo chmod 750 /opt/sirius-biotech/deploy/cloud-backup.sh
sudo install -m 0644 /opt/sirius-biotech/deploy/sbs-backup.service /etc/systemd/system/sbs-backup.service
sudo install -m 0644 /opt/sirius-biotech/deploy/sbs-backup.timer /etc/systemd/system/sbs-backup.timer

# Reload systemd, enable & start the daily timer
sudo systemctl daemon-reload
sudo systemctl enable --now sbs-backup.timer

# Verify schedule and trigger one immediate test run
systemctl list-timers sbs-backup.timer
sudo systemctl start sbs-backup.service
sudo journalctl -u sbs-backup.service -n 30 --no-pager
```

> **Off-VM Copies:** On-VM snapshots protect against bad deploys or accidental edits, not VM/disk loss. Periodically replicate the encrypted `.sqlite3.enc` + `.sha256` files from `/opt/sirius-biotech/backups/` to Yandex Object Storage (SSE-KMS enabled, lifecycle retention 30 days) or another isolated host.

### 3.3 Restore Verification Drill & Disaster Recovery (`--restore`)

Verify disaster recovery **non-destructively** (recommended weekly and before every release) using `--restore` against a temporary path — this validates the `.sha256` checksum, decrypts with `SBS_BACKUP_KEY`, checks the SQLite magic header, and runs `PRAGMA integrity_check=ok` without touching the live database:

```bash
cd /opt/sirius-biotech

# Non-destructive restore verification drill (safe while production is running)
LATEST_ENC="$(ls -1t backups/sbs-*.sqlite3.enc | head -n 1)"
sudo /opt/sirius-biotech/deploy/cloud-backup.sh --restore "$LATEST_ENC" /tmp/sbs-restore-drill.sqlite3
sudo rm -f /tmp/sbs-restore-drill.sqlite3
```

**Full Production Cutover Restore:**

```bash
cd /opt/sirius-biotech

# 1. Decrypt and verify backup into a staging file first (fail early if key/checksum invalid)
sudo /opt/sirius-biotech/deploy/cloud-backup.sh --restore \
  backups/sbs-<TIMESTAMP>.sqlite3.enc \
  backups/verified-restore.sqlite3

# 2. Stop all database writers
docker compose -f deploy/compose.cloud.yaml --env-file .env stop server embed_worker mailer

# 3. Preserve current live DB, clear stale WAL/SHM, move verified snapshot into place
cp -a data/sbs.sqlite3 "backups/pre-restore-$(date -u +%Y%m%dT%H%M%SZ).sqlite3"
rm -f data/sbs.sqlite3-wal data/sbs.sqlite3-shm
mv -f backups/verified-restore.sqlite3 data/sbs.sqlite3
sudo chown 10001:10001 data/sbs.sqlite3
sudo chmod 600 data/sbs.sqlite3

# 4. Restart writers and confirm health
docker compose -f deploy/compose.cloud.yaml --env-file .env start server embed_worker mailer
curl -fsS http://127.0.0.1:8000/health
```

---

## 4. Disk Encryption at Rest (LUKS2 & Yandex Cloud KMS)

In addition to application-level message/attachment encryption (`SBS_ENCRYPT_MESSAGES=1`, `SBS_STORAGE_KEY`) and AES-256 encrypted backups (`SBS_BACKUP_KEY`), encrypt the underlying persistent data volume storing `/opt/sirius-biotech/data` and `/opt/sirius-biotech/backups`:

### 4.1 Dedicated LUKS2 (`dm-crypt`) Data Volume

Attach a dedicated Yandex Cloud block disk (e.g., `/dev/vdb`) for `/opt/sirius-biotech/data` and `/opt/sirius-biotech/backups`:

```bash
# 1. Generate a 64-byte random volume key (wrap/store master copy in Yandex Cloud KMS / Lockbox)
sudo install -d -m 0700 /etc/sbs-keys
sudo sh -c 'umask 077 && openssl rand -out /etc/sbs-keys/data-disk.key 64'

# 2. Format attached block device with LUKS2 (AES-256-XTS + Argon2id)
sudo cryptsetup luksFormat --type luks2 --cipher aes-xts-plain64 --key-size 512 --hash sha256 \
  /dev/vdb /etc/sbs-keys/data-disk.key

# 3. Open mapping, create ext4 filesystem, and mount
sudo cryptsetup luksOpen --key-file /etc/sbs-keys/data-disk.key /dev/vdb sbs_data_crypt
sudo mkfs.ext4 -m 1 -L sbs_data /dev/mapper/sbs_data_crypt
sudo mkdir -p /mnt/sbs-encrypted
sudo mount /dev/mapper/sbs_data_crypt /mnt/sbs-encrypted

# 4. Migrate data/ & backups/ during a short maintenance window, then mount at /opt/sirius-biotech/data
# Add UUID to /etc/crypttab and /etc/fstab for automated unlock on reboot (avoid discard/TRIM if threat model forbids free-block leakage).
```

### 4.2 Yandex Cloud KMS & Lockbox Key Management

- **Yandex Cloud KMS:** Create a symmetric AES-256 KMS key (`yc kms symmetric-key create --name sbs-2027-master --default-algorithm aes-256 --rotation-period 2160h`) with strict IAM (`kms.keys.encrypterDecrypter` granted solely to the VM's dedicated service account).
- **Envelope Encryption / Lockbox:** Store `SBS_STORAGE_KEY`, `SBS_BACKUP_KEY`, `ADMIN_CODE`, `PIN_LOOKUP_SECRET`, `SBS_QR_SECRET`, and the wrapped LUKS2 volume key inside **Yandex Lockbox** (backed by the KMS key above). Fetch secrets via VM metadata service account token at boot into `tmpfs` or `chmod 600 /opt/sirius-biotech/.env` rather than keeping plaintext keys in git or CI logs.
- **Yandex Object Storage (Off-VM Backups):** Enable server-side encryption with the same KMS key (`SSE-KMS`) on the backup bucket so backups remain doubly encrypted (client-side OpenSSL AES-256-CBC + server-side KMS).

---

## 5. Secret Rotation Procedure

Rotate secrets on a scheduled cadence (every **90 days**, before/after major events, or immediately upon suspected exposure). Always keep `/opt/sirius-biotech/.env` at `chmod 600` and never commit secrets to git.

| Secret | Rotation Impact | Safe Rotation Steps |
| :--- | :--- | :--- |
| **`ADMIN_CODE`** | Invalidates existing admin sessions; requires new code on `/admin` | Update `ADMIN_CODE` in `.env` (`openssl rand -base64 24`), run `docker compose -f deploy/compose.cloud.yaml --env-file .env up -d server`, verify login at `/admin` and confirm old code returns `401`. |
| **`ADMIN_VIEWER_CODE`** | Revokes prior read-only viewer cookies immediately | Update or remove `ADMIN_VIEWER_CODE` in `.env`, recreate `server`. |
| **`SBS_QR_SECRET`** | Rotates HMAC key for dynamic attendee QR badges (auto-refreshes on clients) | Update `SBS_QR_SECRET` (`openssl rand -hex 32`) in `.env`, recreate `server`. |
| **`SBS_BACKUP_KEY`** | Applies to all newly created `.sqlite3.enc` snapshots | 1) Archive the previous `SBS_BACKUP_KEY` with its validity dates in Yandex Lockbox for at least `RETENTION_DAYS` (or off-VM retention window) so older snapshots remain restorable. 2) Set the new `SBS_BACKUP_KEY` in `.env`. 3) Run `sudo /opt/sirius-biotech/deploy/cloud-backup.sh --encrypt` and immediately verify with `--restore` to `/tmp`. |
| **`SBS_STORAGE_KEY`** | Encrypts private messages / attachments at rest | **Never discard the old key before re-encrypting existing records!** Take an encrypted backup first, run any key-reencryption migration with old+new key during maintenance, archive old key in Lockbox until old backups expire, then recreate `server` and `mailer`. |
| **`PIN_LOOKUP_SECRET`** | Keyed HMAC for participant access-code lookup & invitation encryption | Rotate only during planned maintenance (requires re-keying participant `code_key` hashes or re-issuing access codes); take an encrypted backup first and recreate both `server` and `mailer`. |
| **`SBS_SMTP_PASSWORD`** | Outbound invitation / OTP mail delivery | Update `SBS_SMTP_PASSWORD` in `.env`, recreate `server` and `mailer`, verify mail worker heartbeat. |

---

## 6. TLS Certificates & Zero-Downtime Renewal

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

## 7. Quick Diagnostics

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
