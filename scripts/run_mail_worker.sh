#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/backend"

ENV_FILE="${SBS_ENV_FILE:-$ROOT/.data/smtp.env}"
if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
fi

export DATABASE_PATH="${DATABASE_PATH:-$ROOT/.data/sbs.sqlite3}"
export SBS_MAIL_FILE_DIR="${SBS_MAIL_FILE_DIR:-$ROOT/.data/mail-out}"
exec "$ROOT/backend/.venv/bin/python" mail_worker.py
