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
export PIN_LOOKUP_SECRET="${PIN_LOOKUP_SECRET:-sirius-demo-pin-secret-2027-local}"

exec "$ROOT/backend/.venv/bin/python" mail_worker.py
