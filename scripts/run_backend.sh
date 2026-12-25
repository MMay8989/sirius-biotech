#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/backend"

# Optional local secrets/configuration (ignored by git): SMTP and demo flags.
ENV_FILE="${SBS_ENV_FILE:-$ROOT/.data/smtp.env}"
if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
fi

# Local prototype defaults. Override in the environment or .data/smtp.env if needed.
export DATABASE_PATH="${DATABASE_PATH:-$ROOT/.data/sbs.sqlite3}"
export ADMIN_CODE="${ADMIN_CODE:-sirius-demo-admin-2027-local}"
export PIN_LOOKUP_SECRET="${PIN_LOOKUP_SECRET:-sirius-demo-pin-secret-2027-local}"
export COOKIE_SECURE="${COOKIE_SECURE:-false}"
export SBS_DEMO_MAIL="${SBS_DEMO_MAIL:-1}"
export AVATAR_UPLOAD_DIR="${AVATAR_UPLOAD_DIR:-$ROOT/.data/uploads}"
export CHAT_IMAGE_DIR="${CHAT_IMAGE_DIR:-$ROOT/.data/chat-images}"

if [ ! -x "$ROOT/backend/.venv/bin/python" ]; then
  UV="$(command -v uv || true)"
  if [ -z "$UV" ] && [ -x "$HOME/.local/bin/uv" ]; then UV="$HOME/.local/bin/uv"; fi
  if [ -z "$UV" ]; then
    echo "backend/.venv not found and uv not installed. Install uv or create the venv manually (see docs/PROTOTYPE.md)." >&2
    exit 1
  fi
  "$UV" venv --python 3.12 "$ROOT/backend/.venv"
  "$UV" pip install --python "$ROOT/backend/.venv/bin/python" -r "$ROOT/backend/requirements-test.txt"
fi

if [ ! -f "$DATABASE_PATH" ]; then
  "$ROOT/backend/.venv/bin/python" "$ROOT/backend/seed_demo.py"
fi

exec "$ROOT/backend/.venv/bin/python" -m uvicorn main:app --host 0.0.0.0 --port "${PORT:-8080}"
