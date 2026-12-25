"""Serve the built attendee PWA and the panel against a disposable local database."""
import json
import os
import secrets
from pathlib import Path

from fastapi import FastAPI
from starlette.staticfiles import StaticFiles

root = Path(__file__).resolve().parents[2]
stand = Path(os.environ['SBS_TEST_STAND'])
web = Path(os.environ.get('SBS_TEST_WEB', root / 'web/dist'))
if not (web / 'index.html').is_file():
    raise RuntimeError('Build the PWA first with python3 scripts/build_web.py')

stand.mkdir(mode=0o700, parents=True, exist_ok=True)
codes = stand / 'codes.json'
if not codes.exists():
    with os.fdopen(os.open(codes, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w') as output:
        json.dump({key: secrets.token_urlsafe(32) for key in (
            'ADMIN_CODE', 'ADMIN_VIEWER_CODE', 'PIN_LOOKUP_SECRET',
        )}, output)
os.environ.update(json.loads(codes.read_text()))
os.environ.update(
    DATABASE_PATH=str(stand / 'demo.sqlite3'),
    AVATAR_UPLOAD_DIR=str(stand / 'avatars'),
    CHAT_IMAGE_DIR=str(stand / 'chats'),
    COOKIE_SECURE='false',
)
for key in list(os.environ):
    if key.startswith('SBS_SMTP_'):
        del os.environ[key]

from main import app as api

app = FastAPI(lifespan=api.router.lifespan_context)
app.mount('/app', StaticFiles(directory=web, html=True))
app.mount('/', api)
