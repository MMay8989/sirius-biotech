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
export COOKIE_SECURE="${COOKIE_SECURE:-false}"
export SBS_MAIL_FILE_DIR="${SBS_MAIL_FILE_DIR:-$ROOT/.data/mail-out}"
export AVATAR_UPLOAD_DIR="${AVATAR_UPLOAD_DIR:-$ROOT/.data/uploads}"
export CHAT_IMAGE_DIR="${CHAT_IMAGE_DIR:-$ROOT/.data/chat-images}"
export CHAT_FILE_DIR="${CHAT_FILE_DIR:-$ROOT/.data/chat-files}"

if [ ! -x "$ROOT/backend/.venv/bin/python" ]; then
  UV="$(command -v uv || true)"
  if [ -z "$UV" ] && [ -x "$HOME/.local/bin/uv" ]; then UV="$HOME/.local/bin/uv"; fi
  if [ -z "$UV" ]; then
    echo "backend/.venv not found and uv not installed. Install uv or create the venv manually." >&2
    exit 1
  fi
  "$UV" venv --python 3.12 "$ROOT/backend/.venv"
  "$UV" pip install --python "$ROOT/backend/.venv/bin/python" -r "$ROOT/backend/requirements-test.txt"
fi

if [ -z "${ADMIN_CODE:-}" ] || [ -z "${PIN_LOOKUP_SECRET:-}" ]; then
  echo "ADMIN_CODE and PIN_LOOKUP_SECRET must be set in $ENV_FILE or environment." >&2
  exit 1
fi

exec "$ROOT/backend/.venv/bin/python" -m uvicorn main:app --host 0.0.0.0 --port "${PORT:-8080}"
