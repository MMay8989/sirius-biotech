"""Single-instance event API. No third-party services or AI integration."""
import asyncio
import base64
import hashlib
import hmac
import json
import math
import os
import re
import secrets
import smtplib
import sqlite3
import ssl
import sys
import threading
import time
import types
import unicodedata
from email.message import EmailMessage
import warnings
from contextlib import asynccontextmanager, contextmanager
from datetime import date, datetime, timedelta, timezone
from io import BytesIO
from pathlib import Path
from typing import Literal
from urllib.parse import quote as url_quote
from uuid import UUID

from cryptography.exceptions import InvalidTag
from cryptography.fernet import InvalidToken
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from fastapi import Depends, FastAPI, HTTPException, Request, Response, Query
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import FileResponse, JSONResponse, HTMLResponse, RedirectResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, ConfigDict, Field, field_validator
from PIL import Image, ImageOps, UnidentifiedImageError
from starlette.concurrency import run_in_threadpool
from starlette.datastructures import UploadFile

ROOT = Path(__file__).resolve().parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import mail_service as mail
from map_admin_router import create_map_admin_router, init_map_admin_tables

SPEAKER_PHOTOS = json.loads((ROOT/'fixtures/speaker-photos.json').read_text(encoding='utf-8')) if (ROOT/'fixtures/speaker-photos.json').is_file() else {}
DB = os.getenv('DATABASE_PATH', '/data/sbs.sqlite3')
DB_PATH = DB
TOKEN_TTL = 12 * 3600
ADMIN_IDLE_DEFAULT = 1800
PBKDF2_ITERATIONS = 600_000
LEGACY_PBKDF2_ITERATIONS = 310_000
COOKIE = 'sbs_admin'
COOKIE_V1_ADMIN = 'sbs_admin_api'
CREDENTIAL_SECRET = None
VIEWER_ID = 'admin_viewer'
AVATAR_DIR = Path(os.getenv('AVATAR_UPLOAD_DIR', '/data/uploads'))
AVATAR_LIMIT = 4 * 1024 * 1024
CHAT_IMAGE_DIR = Path(os.getenv('CHAT_IMAGE_DIR', str(AVATAR_DIR.parent / 'chat-images')))
CHAT_FILE_DIR = Path(os.getenv('CHAT_FILE_DIR', str(AVATAR_DIR.parent / 'chat-files')))
CHAT_FILE_LIMIT = 10 * 1024 * 1024
AVATAR_NAME = re.compile(r'[0-9a-f]{64}\.(?:png|webp)', re.ASCII)
CHAT_ID_PATTERN = r'(?:[0-9a-f]{32}|grp_[A-Za-z0-9_-]{3,64})'
GROUP_ID_PATTERN = r'grp_[A-Za-z0-9_-]{3,64}'
STORAGE_ENC_MAGIC = b'SBSENC1'
MSG_ENC_PREFIX = 'enc:v1:'
MSG_PLAIN_PREFIX = 'plain:v1:'

KNOWN_DEMO_SECRET_EXACT = frozenset({
    'demo', 'sirius-demo', 'changeme', 'change-me', '123456', '1234567890123456',
    'password', 'admin', 'secret', 'default', 'example', 'qwerty', 'test',
    'sirius-demo-admin-2027-local',
    'sirius-demo-pin-secret-2027-local',
    'sirius-demo-admin-2027',
    'sirius-demo-pin-2027',
    'sbs-2027-dev-secret',
    'dev-secret-change-me',
})
KNOWN_DEMO_SECRET_SUBSTRINGS = (
    'sirius-demo', 'changeme', 'change-me', 'change_me', 'placeholder',
    'replace-me', 'replace_me', 'example-secret', 'demo-admin', 'demo-pin',
    'demo-secret', 'dev-secret', 'insecure',
)


def is_published_demo_secret(value: str) -> bool:
    low = (value or '').strip().lower()
    if len(low) < 16 or low in KNOWN_DEMO_SECRET_EXACT:
        return True
    return any(tok in low for tok in KNOWN_DEMO_SECRET_SUBSTRINGS)


def is_local_demo_or_testing() -> bool:
    env_mode = (os.environ.get('SBS_ENV') or '').strip().lower()
    return env_mode == 'local-demo' or os.environ.get('SBS_TESTING', '0').strip() == '1'


def demo_mail_allowed() -> bool:
    """Permit demo OTP mail ONLY when SBS_DEMO_MAIL=1 AND (SBS_ENV=local-demo OR SBS_TESTING=1)."""
    if os.environ.get('SBS_DEMO_MAIL', '0').strip() != '1':
        return False
    return is_local_demo_or_testing()


def validate_runtime_security() -> None:
    """Startup guard (BT-I-001): fail closed on weak/demo secrets or network demo mail."""
    code = os.environ.get('ADMIN_CODE', '')
    if len(code) < 16:
        raise RuntimeError('ADMIN_CODE must be set to a cryptographically random value of at least 16 characters')
    pin_secret = os.environ.get('PIN_LOOKUP_SECRET', '')
    if pin_secret and len(pin_secret) < 16:
        raise RuntimeError('PIN_LOOKUP_SECRET must be at least 16 random characters')
    viewer_code = os.environ.get('ADMIN_VIEWER_CODE', '')
    if viewer_code and len(viewer_code) < 16:
        raise RuntimeError('ADMIN_VIEWER_CODE must be at least 16 characters')
    storage_key = os.environ.get('SBS_STORAGE_KEY', '')
    if storage_key and len(storage_key) < 16:
        raise RuntimeError('SBS_STORAGE_KEY must be at least 16 random characters')
    if not is_local_demo_or_testing():
        demo_flag = os.environ.get('SBS_DEMO_MAIL', '0').strip().lower()
        if demo_flag in ('1', 'true', 'yes', 'on'):
            raise RuntimeError('SBS_DEMO_MAIL=1 is forbidden outside local-demo or testing environment')
        if is_published_demo_secret(code):
            raise RuntimeError('ADMIN_CODE must not use a published demo or weak secret')
        if pin_secret and is_published_demo_secret(pin_secret):
            raise RuntimeError('PIN_LOOKUP_SECRET must not use a published demo or weak secret')
        if viewer_code and is_published_demo_secret(viewer_code):
            raise RuntimeError('ADMIN_VIEWER_CODE must not use a published demo or weak secret')
        if storage_key and is_published_demo_secret(storage_key):
            raise RuntimeError('SBS_STORAGE_KEY must not use a published demo or weak secret')


class StorageCipher:
    """Application-layer AES-256-GCM encryption at rest (BT-I-013) keyed via HKDF-SHA256."""

    def __init__(self, secret_material: str):
        if not secret_material:
            raise RuntimeError('Storage encryption secret is not configured')
        hkdf = HKDF(
            algorithm=hashes.SHA256(),
            length=32,
            salt=b'sbs-storage-v1-salt',
            info=b'sbs-aes-256-gcm-storage-v1',
        )
        self._key = hkdf.derive(secret_material.encode('utf-8'))
        self._aesgcm = AESGCM(self._key)

    def encrypt_bytes(self, raw: bytes) -> bytes:
        nonce = os.urandom(12)
        ct = self._aesgcm.encrypt(nonce, raw, STORAGE_ENC_MAGIC)
        return STORAGE_ENC_MAGIC + nonce + ct

    def decrypt_bytes(self, blob: bytes) -> bytes:
        if blob.startswith(STORAGE_ENC_MAGIC) and len(blob) >= len(STORAGE_ENC_MAGIC) + 12 + 16:
            offset = len(STORAGE_ENC_MAGIC)
            nonce = blob[offset:offset + 12]
            ct = blob[offset + 12:]
            return self._aesgcm.decrypt(nonce, ct, STORAGE_ENC_MAGIC)
        return blob

    def encrypt_text(self, plain: str) -> str:
        if not plain:
            return ''
        nonce = os.urandom(12)
        ct = self._aesgcm.encrypt(nonce, plain.encode('utf-8'), b'sbs-msg-v1')
        return MSG_ENC_PREFIX + base64.urlsafe_b64encode(nonce + ct).decode('ascii')

    def decrypt_text(self, raw: str) -> str:
        if not raw:
            return ''
        if raw.startswith(MSG_ENC_PREFIX):
            packed = base64.urlsafe_b64decode(raw[len(MSG_ENC_PREFIX):].encode('ascii'))
            nonce, ct = packed[:12], packed[12:]
            return self._aesgcm.decrypt(nonce, ct, b'sbs-msg-v1').decode('utf-8')
        return raw


_storage_cipher_cache: tuple[str, StorageCipher] | None = None


def storage_cipher() -> StorageCipher:
    global _storage_cipher_cache
    material = (
        os.environ.get('SBS_STORAGE_KEY')
        or os.environ.get('PIN_LOOKUP_SECRET')
        or CREDENTIAL_SECRET
        or os.environ.get('ADMIN_CODE')
        or ''
    )
    if _storage_cipher_cache is None or _storage_cipher_cache[0] != material:
        _storage_cipher_cache = (material, StorageCipher(material))
    return _storage_cipher_cache[1]


def encrypt_messages_enabled() -> bool:
    return os.environ.get('SBS_ENCRYPT_MESSAGES', '1').strip().lower() not in ('0', 'false', 'no', 'off')


def enc_message_body(text: str) -> str:
    if not text:
        return ''
    if not encrypt_messages_enabled():
        if text.startswith(MSG_ENC_PREFIX) or text.startswith(MSG_PLAIN_PREFIX):
            return MSG_PLAIN_PREFIX + text
        return text
    return storage_cipher().encrypt_text(text)


def dec_message_body(raw: str | None) -> str:
    if not raw:
        return ''
    if isinstance(raw, str):
        if raw.startswith(MSG_PLAIN_PREFIX):
            return raw[len(MSG_PLAIN_PREFIX):]
        if raw.startswith(MSG_ENC_PREFIX):
            try:
                return storage_cipher().decrypt_text(raw)
            except Exception:
                return ''
    return str(raw)

BLOCKED_FILE_EXTENSIONS = frozenset({
    '.html', '.htm', '.xhtml', '.shtml', '.mhtml', '.svg', '.svgz',
    '.js', '.mjs', '.cjs', '.jsx', '.ts', '.tsx',
    '.xml', '.xsl', '.xslt', '.dtd', '.swf',
    '.exe', '.dll', '.bat', '.cmd', '.com', '.msi', '.scr', '.pif',
    '.sh', '.bash', '.zsh', '.ps1', '.vbs', '.jar', '.apk',
    '.php', '.phtml', '.jsp', '.asp', '.aspx', '.cgi',
})
BLOCKED_FILE_MIMES = frozenset({
    'text/html', 'application/xhtml+xml', 'image/svg+xml',
    'text/javascript', 'application/javascript', 'application/x-javascript',
    'application/ecmascript', 'text/ecmascript',
    'text/xml', 'application/xml', 'text/xsl', 'application/xslt+xml',
    'application/x-shockwave-flash', 'application/x-msdownload',
    'application/x-sh', 'application/x-csh', 'text/x-script.sh',
})
ALLOWED_CHAT_FILE_EXTENSIONS: dict[str, set[str]] = {
    '.pdf': {'application/pdf', 'application/octet-stream'},
    '.txt': {'text/plain', 'application/octet-stream'},
    '.csv': {'text/csv', 'text/plain', 'application/vnd.ms-excel', 'application/octet-stream'},
    '.md': {'text/markdown', 'text/plain', 'application/octet-stream'},
    '.rtf': {'application/rtf', 'text/rtf', 'application/octet-stream'},
    '.doc': {'application/msword', 'application/octet-stream'},
    '.docx': {'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 'application/zip', 'application/octet-stream'},
    '.xls': {'application/vnd.ms-excel', 'application/octet-stream'},
    '.xlsx': {'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', 'application/zip', 'application/octet-stream'},
    '.ppt': {'application/vnd.ms-powerpoint', 'application/octet-stream'},
    '.pptx': {'application/vnd.openxmlformats-officedocument.presentationml.presentation', 'application/zip', 'application/octet-stream'},
    '.odt': {'application/vnd.oasis.opendocument.text', 'application/octet-stream'},
    '.ods': {'application/vnd.oasis.opendocument.spreadsheet', 'application/octet-stream'},
    '.odp': {'application/vnd.oasis.opendocument.presentation', 'application/octet-stream'},
    '.json': {'application/json', 'text/plain', 'application/octet-stream'},
    '.zip': {'application/zip', 'application/x-zip-compressed', 'application/octet-stream'},
    '.7z': {'application/x-7z-compressed', 'application/octet-stream'},
    '.gz': {'application/gzip', 'application/x-gzip', 'application/octet-stream'},
    '.jpg': {'image/jpeg', 'application/octet-stream'},
    '.jpeg': {'image/jpeg', 'application/octet-stream'},
    '.png': {'image/png', 'application/octet-stream'},
    '.webp': {'image/webp', 'application/octet-stream'},
    '.gif': {'image/gif', 'application/octet-stream'},
    '.mp3': {'audio/mpeg', 'application/octet-stream'},
    '.m4a': {'audio/mp4', 'audio/x-m4a', 'application/octet-stream'},
    '.ogg': {'audio/ogg', 'application/ogg', 'application/octet-stream'},
    '.wav': {'audio/wav', 'audio/x-wav', 'audio/wave', 'application/octet-stream'},
    '.mp4': {'video/mp4', 'application/octet-stream'},
    '.webm': {'video/webm', 'audio/webm', 'application/octet-stream'},
}
CANONICAL_MIME_BY_EXT: dict[str, str] = {
    '.pdf': 'application/pdf',
    '.txt': 'text/plain',
    '.csv': 'text/csv',
    '.md': 'text/markdown',
    '.rtf': 'application/rtf',
    '.doc': 'application/msword',
    '.docx': 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    '.xls': 'application/vnd.ms-excel',
    '.xlsx': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    '.ppt': 'application/vnd.ms-powerpoint',
    '.pptx': 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    '.odt': 'application/vnd.oasis.opendocument.text',
    '.ods': 'application/vnd.oasis.opendocument.spreadsheet',
    '.odp': 'application/vnd.oasis.opendocument.presentation',
    '.json': 'application/json',
    '.zip': 'application/zip',
    '.7z': 'application/x-7z-compressed',
    '.gz': 'application/gzip',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.png': 'image/png',
    '.webp': 'image/webp',
    '.gif': 'image/gif',
    '.mp3': 'audio/mpeg',
    '.m4a': 'audio/mp4',
    '.ogg': 'audio/ogg',
    '.wav': 'audio/wav',
    '.mp4': 'video/mp4',
    '.webm': 'video/webm',
}
SAFE_INLINE_RASTER_MIMES = frozenset({'image/jpeg', 'image/png', 'image/webp', 'image/gif'})
SAFE_SERVED_FILE_MIMES = frozenset(CANONICAL_MIME_BY_EXT.values()) | {'application/octet-stream'}


def validate_chat_file_upload(filename: str, content_type: str, raw: bytes) -> tuple[str, str]:
    clean_name = (filename or 'file').replace('\\', '/').split('/')[-1]
    clean_name = ''.join(ch for ch in clean_name if ch.isprintable() and ch not in ('\r', '\n', '\x00')).strip()[:160] or 'file'
    ext = Path(clean_name).suffix.lower()
    raw_mime = (content_type or 'application/octet-stream').split(';', 1)[0].strip().lower()[:120] or 'application/octet-stream'
    if ext in BLOCKED_FILE_EXTENSIONS or raw_mime in BLOCKED_FILE_MIMES:
        fail(415, 'Unsupported or unsafe file type')
    if not ext or ext not in ALLOWED_CHAT_FILE_EXTENSIONS:
        fail(415, 'Unsupported file extension')
    if raw_mime not in ALLOWED_CHAT_FILE_EXTENSIONS[ext]:
        fail(415, 'File MIME type does not match extension')
    if not raw:
        fail(422, 'Empty file is not allowed')
    # Verify magic bytes for binary/structured formats susceptible to content-type spoofing (Matrix #17, P2-02).
    if ext == '.pdf' and not raw.startswith(b'%PDF-'):
        fail(415, 'Invalid PDF file')
    elif ext in ('.jpg', '.jpeg') and not raw.startswith(b'\xff\xd8\xff'):
        fail(415, 'Invalid JPEG file')
    elif ext == '.png' and not raw.startswith(b'\x89PNG\r\n\x1a\n'):
        fail(415, 'Invalid PNG file')
    elif ext == '.webp' and not (len(raw) >= 12 and raw[:4] == b'RIFF' and raw[8:12] == b'WEBP'):
        fail(415, 'Invalid WebP file')
    elif ext == '.gif' and not (raw.startswith(b'GIF87a') or raw.startswith(b'GIF89a')):
        fail(415, 'Invalid GIF file')
    elif ext in ('.zip', '.docx', '.xlsx', '.pptx', '.odt', '.ods', '.odp') and not (raw.startswith(b'PK\x03\x04') or raw.startswith(b'PK\x05\x06')):
        fail(415, 'Invalid archive or office document')
    elif ext in ('.doc', '.xls', '.ppt') and not raw.startswith(b'\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1'):
        fail(415, 'Invalid legacy Office document')
    elif ext == '.rtf' and not raw.lstrip().startswith(b'{\\rtf'):
        fail(415, 'Invalid RTF file')
    elif ext == '.gz' and not raw.startswith(b'\x1f\x8b'):
        fail(415, 'Invalid GZIP file')
    elif ext == '.7z' and not raw.startswith(b'7z\xbc\xaf\x27\x1c'):
        fail(415, 'Invalid 7z archive')
    elif ext == '.ogg' and not raw.startswith(b'OggS'):
        fail(415, 'Invalid OGG file')
    elif ext == '.wav' and not (len(raw) >= 12 and raw[:4] == b'RIFF' and raw[8:12] == b'WAVE'):
        fail(415, 'Invalid WAV file')
    elif ext in ('.mp4', '.m4a') and not (len(raw) >= 12 and raw[4:8] == b'ftyp'):
        fail(415, 'Invalid MP4/M4A file')
    elif ext == '.webm' and not raw.startswith(b'\x1a\x45\xdf\xa3'):
        fail(415, 'Invalid WebM file')
    elif ext == '.mp3' and not (
        raw.startswith(b'ID3')
        or (len(raw) >= 2 and raw[0] == 0xFF and (raw[1] & 0xE0) == 0xE0 and (raw[1] & 0x06) != 0x00)
    ):
        fail(415, 'Invalid MP3 file')
    # Never trust client-supplied MIME when storing/serving; always use server canonical MIME.
    served_mime = CANONICAL_MIME_BY_EXT[ext]
    return clean_name, served_mime


def safe_content_disposition(filename: str, inline: bool = False) -> str:
    clean = ''.join(ch for ch in (filename or 'file') if ch.isprintable() and ch not in ('\r', '\n', '\x00', '/', '\\', '"')).strip()[:160] or 'file'
    ascii_fallback = ''.join(ch if 32 <= ord(ch) < 127 and ch not in ('"', ';', '\\') else '_' for ch in clean).strip() or 'file'
    encoded = url_quote(clean, safe='')
    kind = 'inline' if inline else 'attachment'
    return f'{kind}; filename="{ascii_fallback}"; filename*=UTF-8\'\'{encoded}'


def avatar_path(url):
    prefix = '/media/avatars/'
    if not url.startswith(prefix) or not AVATAR_NAME.fullmatch(url[len(prefix):]):
        raise ValueError('Use an existing avatar URL or leave empty')
    name=url[len(prefix):]
    path = AVATAR_DIR / name
    if not path.is_file() and name.endswith('.png'):
        alias=AVATAR_DIR / 'aliases' / (name+'.alias')
        if alias.is_file() and not alias.is_symlink():
            target=alias.read_text(encoding='ascii').strip()
            if AVATAR_NAME.fullmatch(target) and target.endswith('.webp'):
                path=AVATAR_DIR / target
    if path.is_symlink() or not path.is_file():
        raise ValueError('Avatar does not exist')
    return path


def controlled_avatar(url):
    if url:
        avatar_path(url)
    return url


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


def credential_key(value):
    # Keyed lookup avoids reducing six-digit PIN protection to a plain SHA lookup.
    return hmac.new(CREDENTIAL_SECRET.encode(), value.encode(), hashlib.sha256).hexdigest()


def password_hash(value, salt=None, iterations=PBKDF2_ITERATIONS):
    salt = salt or secrets.token_hex(16)
    dk = hashlib.pbkdf2_hmac('sha256', value.encode('utf-8'), bytes.fromhex(salt), int(iterations)).hex()
    return f'pbkdf2_sha256:{int(iterations)}:{salt}:{dk}'


def verify(value, stored):
    if not stored or ':' not in stored:
        return False
    if stored.startswith('pbkdf2_sha256:'):
        parts = stored.split(':')
        if len(parts) != 4:
            return False
        _, iters_str, salt, expected = parts
        try:
            iters = int(iters_str)
            salt_bytes = bytes.fromhex(salt)
        except ValueError:
            return False
        actual = hashlib.pbkdf2_hmac('sha256', value.encode('utf-8'), salt_bytes, iters).hex()
        return hmac.compare_digest(actual, expected)
    # Legacy 310,000-iteration salt:hex format — transparently verified and upgraded on login.
    parts = stored.split(':')
    if len(parts) != 2:
        return False
    salt, expected = parts
    try:
        salt_bytes = bytes.fromhex(salt)
    except ValueError:
        return False
    actual = hashlib.pbkdf2_hmac('sha256', value.encode('utf-8'), salt_bytes, LEGACY_PBKDF2_ITERATIONS).hex()
    return hmac.compare_digest(actual, expected)


def needs_rehash(stored: str) -> bool:
    if not stored or not stored.startswith('pbkdf2_sha256:'):
        return True
    parts = stored.split(':')
    if len(parts) != 4:
        return True
    try:
        return int(parts[1]) < PBKDF2_ITERATIONS
    except ValueError:
        return True


@contextmanager
def db():
    conn = sqlite3.connect(DB, timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute('PRAGMA foreign_keys=ON')
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def fail(status=404, detail='Not found'):
    raise HTTPException(status, detail)


def profile(row):
    return {k: row[k] for k in ('id', 'name', 'role', 'bio', 'company', 'position', 'avatar_url')}


def own_interests(row):
    try:
        value = json.loads(row['interests']) if row['interests'] else []
    except Exception:
        value = []
    return [item.strip() for item in value if isinstance(item, str) and item.strip()][:30] if isinstance(value, list) else []


def public_person(row, viewer_id=None, c=None):
    """Public participant payload. Contacts are viewer-scoped and never leak hidden values."""
    result = profile(row)
    result['category'] = row['category'] or ''
    result['interests'] = own_interests(row)
    contacts = {}
    if viewer_id is not None and c is not None and row['id'] != viewer_id:
        if contact_allowed(row, 'email', viewer_id, c):
            email = row['recovery_email'] or ''
            if email:
                contacts['email'] = email
        if contact_allowed(row, 'phone', viewer_id, c):
            phone = row['phone'] or ''
            if phone:
                contacts['phone'] = phone
    result['contacts'] = contacts
    return result


def contact_allowed(row, kind, viewer_id, c):
    setting = row['email_visibility'] if kind == 'email' else row['phone_visibility']
    if setting == 'all':
        return True
    if setting == 'nobody':
        return False
    return bool(c.execute(
        "SELECT 1 FROM meetings WHERE status IN ('accepted','completed') AND "
        "((owner_id=? AND person_id=?) OR (owner_id=? AND person_id=?)) LIMIT 1",
        (viewer_id, row['id'], row['id'], viewer_id),
    ).fetchone())


def blocked_pair(c, a, b):
    return bool(c.execute(
        'SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)',
        (a, b, b, a),
    ).fetchone())


def dirnorm(value):
    return ' '.join(str(value).casefold().replace('ё', 'е').split())


SESSION_DIRECTION_RULES = [
    (('генная терапия', 'генно', 'генотерап', 'генной терапи', 'генной терап', 'генетическ', 'генная', 'генетич'), 'Генная терапия'),
    (('car-t', 'car t', 'car-t', 'treg', 'т-клеточ', 'т клеточ', 'car'), 'CAR-T'),
    (('crispr', 'редактирован', 'редактир'), 'CRISPR'),
    (('мрнк', 'mrna'), 'мРНК'),
    (('aav', 'аденоассоциир', 'аденовирусн', 'вектор'), 'AAV-векторы'),
    (('липидн', 'наночастиц', 'наномедиц', 'доставк', 'инкапсуляц', 'транспортер', 'имплантируем'), 'Липидные наночастицы'),
    (('онколог', 'опухол', 'противоопухол', 'рак'), 'Онкология'),
    (('гематолог',), 'Гематология'),
    (('иммунолог', 'аутоиммун', 'иммунн'), 'Иммунология'),
    (('антител', 'adc', 'моноклональн'), 'Моноклональные антитела'),
    (('вакцин',), 'Вакцины'),
    (('регенератив', 'стволов'), 'Регенеративная медицина'),
    (('клеточн',), 'Клеточные технологии'),
    (('доклиническ', 'доклиник'), 'Доклиника'),
    (('клиническ', 'исследован'), 'Клинические исследования'),
    (('биоинформат', 'искусственн', 'нейросет', 'математическ', 'моделирован'), 'Биоинформатика'),
    (('малые молекулы', 'малых молекул', 'малых молекул', 'поиск лекарств', 'медицинск', 'хими', 'синтез'), 'Поиск лекарств'),
    (('биомаркер',), 'Биомаркеры'),
    (('фармакокинет',), 'Фармакокинетика'),
    (('биосимиляр',), 'Биосимиляры'),
    (('производств', 'gmp', 'качеств', 'аналитик', 'очистк'), 'GMP-производство'),
    (('редк', 'орфан'), 'Редкие заболевания'),
    (('нейро',), 'Нейронауки'),
    (('метабол',), 'Метаболическая терапия'),
    (('трансфер', 'партнер', 'партнёр', 'аутсорс', 'контрактн', 'сателлит', 'симпозиум', 'пациентск'), 'Партнёрство'),
    (('инвестиц', 'венчур', 'капитал', 'грант'), 'Инвестиции'),
    (('стартап',), 'Стартапы'),
    (('вирусн', 'инфекцион', 'бактериал', 'противогрипп', 'туберкулез'), 'Поиск лекарств'),
]

SEED_SESSION_DIRECTIONS = {
    's-2027-01': [],
    's-2027-02': ['Партнёрство', 'Генная терапия'],
    's-2027-03': ['CAR-T', 'Онкология', 'Клеточные технологии'],
    's-2027-04': ['Инвестиции', 'Партнёрство'],
    's-2027-05': ['Инвестиции', 'Партнёрство'],
    's-2027-06': ['Клинические исследования', 'Доклиника'],
    's-2027-07': ['Генная терапия', 'Редкие заболевания'],
    's-2027-08': ['Биоинформатика', 'Поиск лекарств'],
    's-2027-09': ['Партнёрство', 'Инвестиции'],
    's-2027-10': ['Стартапы', 'Инвестиции', 'Партнёрство'],
    's-2027-11': [],
}


def session_directions(record):
    explicit = record.get('tags')
    if isinstance(explicit, list):
        return [str(x).strip() for x in explicit if str(x).strip()][:6]
    if record.get('id') in SEED_SESSION_DIRECTIONS:
        return list(SEED_SESSION_DIRECTIONS[record['id']])
    kind = str(record.get('kind') or '').lower()
    if kind in ('registration', 'break', 'lunch', 'coffee', 'social', 'closing'):
        return []
    text = ' '.join(str(record.get(k) or '') for k in ('title', 'description', 'source_title', 'source_description')).casefold().replace('ё', 'е')
    tags = []
    for needles, label in SESSION_DIRECTION_RULES:
        if any(needle in text for needle in needles) and label not in tags:
            tags.append(label)
        if len(tags) >= 5:
            break
    track = str(record.get('track_id') or '').lower()
    fallback = {'delivery': 'Липидные наночастицы', 'small-molecules': 'Поиск лекарств', 'partners': 'Партнёрство'}.get(track)
    if not tags and fallback:
        tags.append(fallback)
    return tags


def session_view(record, user_id, interests, favorite_ids, overrides):
    result = dict(record)
    tags = session_directions(record)
    result['tags'] = tags
    session_id = str(record.get('id') or '')
    override_row = overrides.get(session_id)
    override = None if override_row is None else bool(override_row)
    wanted = {dirnorm(tag) for tag in tags if dirnorm(tag)}
    matches = bool(wanted and wanted.intersection(interests))
    favorite = session_id in favorite_ids
    default = favorite or matches
    result['scheduled'] = override if override is not None else default
    result['schedule_override'] = override
    result['schedule_matches_direction'] = matches
    return result


def user_schedule_context(c, user_id):
    row = c.execute('SELECT * FROM people WHERE id=?', (user_id,)).fetchone()
    interests = {dirnorm(x) for x in own_interests(row) if dirnorm(x)} if row else set()
    favorite_ids = {r['item_id'] for r in c.execute("SELECT item_id FROM favorites WHERE person_id=? AND kind='sessions'", (user_id,))}
    overrides = {r['session_id']: r['included'] for r in c.execute('SELECT session_id,included FROM schedule_overrides WHERE person_id=?', (user_id,))}
    return interests, favorite_ids, overrides


def active_sessions(c):
    rows = content(c, 'sessions')
    adapted = bool(c.execute("SELECT 1 FROM metadata WHERE key='adapted_programme_2027'").fetchone())
    return [
        item for item in rows
        if item.get('label') in ('PUBLISHED', 'ARCHIVE2026', 'ADAPTED2027')
        and not (adapted and item.get('label') == 'ARCHIVE2026')
    ]


def public_sessions(c, user_id):
    interests, favorite_ids, overrides = user_schedule_context(c, user_id)
    return [session_view(item, user_id, interests, favorite_ids, overrides) for item in active_sessions(c)]


def own_profile(row):
    keys = set(row.keys())
    result = profile(row)
    result.update({
        'surname': row['last_name'] or '',
        'firstName': row['first_name'] or '',
        'patronymic': row['patronymic'] or '',
        'email': row['recovery_email'] or '',
        'phone': row['phone'] or '',
        'category': row['category'] or '',
        'interests': own_interests(row),
        'emailVisibility': row['email_visibility'] or 'after_meeting',
        'phoneVisibility': row['phone_visibility'] or 'after_meeting',
        'passwordSet': bool(row['password_hash']),
        'passwordChangedAt': row['password_changed_at'] or '',
        'email_verified': bool(row['email_verified']) if 'email_verified' in keys else False,
        'profile_completed': bool(row['profile_completed']) if 'profile_completed' in keys else False,
        'consent_accepted_at': (row['consent_accepted_at'] or '') if 'consent_accepted_at' in keys else '',
    })
    return result


_AUDIT_REDACTED_KEYS = (
    'password', 'code', 'token', 'secret', 'body', 'message',
    'cipher', 'hash', 'text', 'csrf', 'cookie', 'authorization',
)


def _sanitize_audit_value(val, depth=0):
    if depth > 4:
        return '[truncated]'
    if isinstance(val, dict):
        cleaned = {}
        for k, v in val.items():
            low = str(k).lower()
            if any(bad in low for bad in _AUDIT_REDACTED_KEYS):
                continue
            cleaned[str(k)[:64]] = _sanitize_audit_value(v, depth + 1)
        return cleaned
    if isinstance(val, (list, tuple)):
        return [_sanitize_audit_value(x, depth + 1) for x in val[:25]]
    if isinstance(val, (int, float, bool)) or val is None:
        return val
    return str(val)[:200]


def log_admin_audit(c, actor_id: str, actor_role: str, action: str, target_type: str, target_id: str, request: Request | None = None, details: dict | None = None) -> None:
    """Append an immutable admin audit record inside the caller's transaction (BT-I-010)."""
    ip = ''
    if request is not None:
        if request.client:
            ip = str(request.client.host or '')[:120]
        try:
            request.state.audit_logged = True
        except Exception:
            pass
    safe_details = _sanitize_audit_value(details or {})
    c.execute(
        'INSERT INTO admin_audit_log(created_at,actor_id,actor_role,action,target_type,target_id,ip,details_json) '
        'VALUES(?,?,?,?,?,?,?,?)',
        (
            datetime.now(timezone.utc).isoformat(),
            str(actor_id or '')[:100],
            str(actor_role or '')[:40],
            str(action or '')[:100],
            str(target_type or '')[:60],
            str(target_id or '')[:160],
            ip,
            json.dumps(safe_details, ensure_ascii=False),
        ),
    )


OPTIONAL_ROUTERS = ("polls_router", "partners_router", "qr_router", "recsys_router")
_mounted_router_modules: list = []

DEFAULT_EVENT_COMPONENTS: list[tuple[str, int, dict]] = [
    ('schedule', 1, {'title': 'Программа', 'order': 1}),
    ('people', 1, {'title': 'Участники', 'order': 2}),
    ('chats', 1, {'title': 'Чаты', 'order': 3}),
    ('meetings', 1, {'title': 'Встречи', 'order': 4}),
    ('map', 1, {'title': 'Карта площадки', 'order': 5}),
    ('partners', 1, {'title': 'Партнёры и стенды', 'order': 6}),
    ('polls', 1, {'title': 'Опросы', 'order': 7}),
    ('qr', 1, {'title': 'QR-бейдж', 'order': 8}),
    ('recsys', 1, {'title': 'Рекомендации', 'order': 9}),
    ('materials', 1, {'title': 'Материалы и FAQ', 'order': 10}),
    ('availability', 1, {'title': 'Моё время встреч', 'order': 11}),
]


def init_db():
    global CREDENTIAL_SECRET, DB_PATH
    DB_PATH = DB
    validate_runtime_security()
    code = os.environ.get('ADMIN_CODE', '')
    Path(DB).parent.mkdir(parents=True, exist_ok=True)
    with db() as c:
        c.executescript('''
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS people(id TEXT PRIMARY KEY,name TEXT NOT NULL,role TEXT NOT NULL,bio TEXT NOT NULL DEFAULT '',company TEXT NOT NULL DEFAULT '',position TEXT NOT NULL DEFAULT '',code_hash TEXT,code_key TEXT UNIQUE,active INTEGER NOT NULL DEFAULT 1);
        CREATE TABLE IF NOT EXISTS tokens(hash TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),expires REAL,kind TEXT,csrf TEXT,device_key TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS content(kind TEXT,id TEXT,data TEXT NOT NULL,PRIMARY KEY(kind,id));
        CREATE TABLE IF NOT EXISTS chats(id TEXT PRIMARY KEY,a TEXT REFERENCES people(id),b TEXT REFERENCES people(id),UNIQUE(a,b));
        CREATE TABLE IF NOT EXISTS chat_states(chat_id TEXT REFERENCES chats(id),person_id TEXT REFERENCES people(id),hidden INTEGER NOT NULL DEFAULT 0,muted INTEGER NOT NULL DEFAULT 0,last_read INTEGER NOT NULL DEFAULT 0,cleared_before INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(chat_id,person_id));
        CREATE TABLE IF NOT EXISTS meeting_availability(person_id TEXT PRIMARY KEY REFERENCES people(id),data TEXT NOT NULL DEFAULT '[]',daily_cap INTEGER,explicit_empty INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS meeting_tables(table_id TEXT PRIMARY KEY,label TEXT NOT NULL,zone TEXT NOT NULL DEFAULT 'partnering',capacity INTEGER NOT NULL DEFAULT 4,is_active INTEGER NOT NULL DEFAULT 1);
        CREATE TABLE IF NOT EXISTS user_availability_slots(user_id TEXT NOT NULL REFERENCES people(id) ON DELETE CASCADE,slot_date TEXT NOT NULL,slot_time TEXT NOT NULL,is_available INTEGER NOT NULL DEFAULT 1,PRIMARY KEY(user_id,slot_date,slot_time));
        CREATE TABLE IF NOT EXISTS event_components(key TEXT PRIMARY KEY,enabled INTEGER NOT NULL DEFAULT 1,config_json TEXT NOT NULL DEFAULT '{}');
        CREATE TABLE IF NOT EXISTS messages(id INTEGER PRIMARY KEY AUTOINCREMENT,chat_id TEXT REFERENCES chats(id),sender_id TEXT REFERENCES people(id),text TEXT,created_at TEXT);
        CREATE TABLE IF NOT EXISTS groups(id TEXT PRIMARY KEY,title TEXT NOT NULL,description TEXT NOT NULL DEFAULT '',owner_id TEXT REFERENCES people(id),avatar_url TEXT NOT NULL DEFAULT '',permissions TEXT NOT NULL DEFAULT '{}',created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS group_members(group_id TEXT REFERENCES groups(id) ON DELETE CASCADE,person_id TEXT REFERENCES people(id),role TEXT NOT NULL DEFAULT 'member',joined_at TEXT NOT NULL,last_read INTEGER NOT NULL DEFAULT 0,cleared_before INTEGER NOT NULL DEFAULT 0,hidden INTEGER NOT NULL DEFAULT 0,muted INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(group_id,person_id));
        CREATE TABLE IF NOT EXISTS group_membership_intervals(id INTEGER PRIMARY KEY AUTOINCREMENT,group_id TEXT NOT NULL REFERENCES groups(id) ON DELETE CASCADE,person_id TEXT NOT NULL REFERENCES people(id),joined_at TEXT NOT NULL,left_at TEXT,joined_msg_id INTEGER NOT NULL DEFAULT 0,left_msg_id INTEGER,last_read INTEGER NOT NULL DEFAULT 0,cleared_before INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS group_messages(id INTEGER PRIMARY KEY AUTOINCREMENT,group_id TEXT REFERENCES groups(id) ON DELETE CASCADE,sender_id TEXT REFERENCES people(id),text TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL,client_message_id TEXT,attachments TEXT NOT NULL DEFAULT '[]',reply_to_id INTEGER,reply_preview TEXT NOT NULL DEFAULT '',reply_sender TEXT NOT NULL DEFAULT '',forwarded_from TEXT NOT NULL DEFAULT '',kind TEXT NOT NULL DEFAULT 'message');
        CREATE TABLE IF NOT EXISTS chat_images(id TEXT PRIMARY KEY, chat_id TEXT NOT NULL, uploader_id TEXT NOT NULL, created REAL NOT NULL, message_id INTEGER);
        CREATE TABLE IF NOT EXISTS chat_files(id TEXT PRIMARY KEY, chat_id TEXT NOT NULL, uploader_id TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, created REAL NOT NULL, message_id INTEGER);
        CREATE TABLE IF NOT EXISTS meetings(id TEXT PRIMARY KEY,owner_id TEXT REFERENCES people(id),person_id TEXT REFERENCES people(id),starts_at TEXT,location TEXT,title TEXT,status TEXT,reason TEXT NOT NULL DEFAULT '',message TEXT NOT NULL DEFAULT '',table_id TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL DEFAULT '',cancel_reason TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS favorites(person_id TEXT REFERENCES people(id),kind TEXT,item_id TEXT,PRIMARY KEY(person_id,kind,item_id));
        CREATE TABLE IF NOT EXISTS questions(id TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),session_id TEXT,text TEXT);
        CREATE TABLE IF NOT EXISTS ratings(person_id TEXT REFERENCES people(id),session_id TEXT,value INTEGER,PRIMARY KEY(person_id,session_id));
        CREATE TABLE IF NOT EXISTS rate_limits(key TEXT PRIMARY KEY,start REAL,count INTEGER);
        CREATE TABLE IF NOT EXISTS auth_lockouts(key TEXT PRIMARY KEY,failures INTEGER NOT NULL DEFAULT 0,locked_until REAL NOT NULL DEFAULT 0,updated_at REAL NOT NULL);
        CREATE TABLE IF NOT EXISTS otp_send_log(id INTEGER PRIMARY KEY AUTOINCREMENT,email TEXT NOT NULL,purpose TEXT NOT NULL,sent_at REAL NOT NULL);
        CREATE TABLE IF NOT EXISTS admin_audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,created_at TEXT NOT NULL,actor_id TEXT NOT NULL,actor_role TEXT NOT NULL,action TEXT NOT NULL,target_type TEXT NOT NULL,target_id TEXT NOT NULL,ip TEXT NOT NULL DEFAULT '',details_json TEXT NOT NULL DEFAULT '{}');
        CREATE TABLE IF NOT EXISTS metadata(key TEXT PRIMARY KEY,value TEXT);
        CREATE INDEX IF NOT EXISTS messages_chat_order ON messages(chat_id,id);
        CREATE INDEX IF NOT EXISTS group_members_person ON group_members(person_id,group_id);
        CREATE INDEX IF NOT EXISTS idx_group_intervals_group_person ON group_membership_intervals(group_id,person_id);
        CREATE INDEX IF NOT EXISTS group_messages_group_order ON group_messages(group_id,id);
        CREATE UNIQUE INDEX IF NOT EXISTS group_messages_client_id ON group_messages(group_id,sender_id,client_message_id) WHERE client_message_id IS NOT NULL;
        CREATE INDEX IF NOT EXISTS idx_otp_send_log_lookup ON otp_send_log(email,purpose,sent_at);
        CREATE INDEX IF NOT EXISTS idx_admin_audit_time ON admin_audit_log(created_at DESC,id DESC);
        CREATE TRIGGER IF NOT EXISTS admin_audit_log_no_update BEFORE UPDATE ON admin_audit_log BEGIN SELECT RAISE(ABORT, 'admin_audit_log is append-only'); END;
        CREATE TRIGGER IF NOT EXISTS admin_audit_log_no_delete BEFORE DELETE ON admin_audit_log BEGIN SELECT RAISE(ABORT, 'admin_audit_log is append-only'); END;
        CREATE TABLE IF NOT EXISTS recovery_requests(id TEXT PRIMARY KEY,surname TEXT NOT NULL,contact TEXT NOT NULL,created_at TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'pending');
        CREATE TABLE IF NOT EXISTS auth_selections(hash TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),ip TEXT NOT NULL,recipient TEXT NOT NULL,expires REAL NOT NULL,used INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS auth_challenges(hash TEXT PRIMARY KEY,selection_hash TEXT NOT NULL,person_id TEXT REFERENCES people(id),ip TEXT NOT NULL,recipient TEXT NOT NULL,pin_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,delivered INTEGER NOT NULL DEFAULT 0,consumed INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS blocks(blocker_id TEXT REFERENCES people(id),blocked_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(blocker_id,blocked_id));
        CREATE TABLE IF NOT EXISTS reports(id TEXT PRIMARY KEY,reporter_id TEXT REFERENCES people(id),target_type TEXT NOT NULL,target_id TEXT NOT NULL,target_user_id TEXT NOT NULL DEFAULT '',reason TEXT NOT NULL,comment TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS hidden_recommendations(person_id TEXT REFERENCES people(id),target_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(person_id,target_id));
        CREATE TABLE IF NOT EXISTS delete_codes(person_id TEXT PRIMARY KEY REFERENCES people(id),code_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,recipient TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS password_reset_codes(person_id TEXT NOT NULL REFERENCES people(id),purpose TEXT NOT NULL DEFAULT 'reset',code_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,recipient TEXT NOT NULL DEFAULT '',PRIMARY KEY(person_id,purpose));
        CREATE TABLE IF NOT EXISTS schedule_overrides(person_id TEXT REFERENCES people(id),session_id TEXT NOT NULL,included INTEGER NOT NULL,updated_at TEXT NOT NULL,PRIMARY KEY(person_id,session_id));
        CREATE TABLE IF NOT EXISTS notifications(id TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),kind TEXT NOT NULL,title TEXT NOT NULL,body TEXT NOT NULL DEFAULT '',target_type TEXT NOT NULL DEFAULT '',target_id TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL,read INTEGER NOT NULL DEFAULT 0,actor_id TEXT NOT NULL DEFAULT '',message_id INTEGER);
        CREATE TABLE IF NOT EXISTS muted_people(person_id TEXT REFERENCES people(id),target_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(person_id,target_id));
        CREATE INDEX IF NOT EXISTS notifications_person_time ON notifications(person_id,created_at DESC);
        CREATE INDEX IF NOT EXISTS auth_selections_expiry ON auth_selections(expires);
        CREATE INDEX IF NOT EXISTS auth_challenges_expiry ON auth_challenges(expires);
        CREATE INDEX IF NOT EXISTS user_availability_slots_lookup ON user_availability_slots(user_id,slot_date,slot_time);
        ''')
        mail.initialize(c)
        init_map_admin_tables(c)
        # Serialize additive migrations when upgrading an existing database.
        c.execute('BEGIN IMMEDIATE')
        people_cols_before = {r['name'] for r in c.execute('PRAGMA table_info(people)')}
        had_email_verified = 'email_verified' in people_cols_before
        additions = {
            'people': {
                'avatar_url': "TEXT NOT NULL DEFAULT ''", 'last_name': "TEXT NOT NULL DEFAULT ''",
                'recovery_email': "TEXT NOT NULL DEFAULT ''", 'first_name': "TEXT NOT NULL DEFAULT ''",
                'patronymic': "TEXT NOT NULL DEFAULT ''", 'access_code_cipher': "TEXT NOT NULL DEFAULT ''",
                'registration_key': 'TEXT', 'registration_fingerprint': "TEXT NOT NULL DEFAULT ''",
                'deleted': 'INTEGER NOT NULL DEFAULT 0', 'phone': "TEXT NOT NULL DEFAULT ''",
                'category': "TEXT NOT NULL DEFAULT ''", 'interests': "TEXT NOT NULL DEFAULT '[]'",
                'password_hash': "TEXT NOT NULL DEFAULT ''", 'password_changed_at': "TEXT NOT NULL DEFAULT ''",
                'email_visibility': "TEXT NOT NULL DEFAULT 'after_meeting'",
                'phone_visibility': "TEXT NOT NULL DEFAULT 'after_meeting'",
                'last_seen': 'REAL NOT NULL DEFAULT 0',
                'email_verified': 'INTEGER NOT NULL DEFAULT 0',
                'profile_completed': 'INTEGER NOT NULL DEFAULT 0',
                'consent_accepted_at': "TEXT NOT NULL DEFAULT ''",
            },
            'messages': {'client_message_id': 'TEXT', 'attachment_id': 'TEXT', 'attachment_name': "TEXT NOT NULL DEFAULT ''", 'attachment_mime': "TEXT NOT NULL DEFAULT ''", 'attachment_size': 'INTEGER NOT NULL DEFAULT 0', 'attachments': "TEXT NOT NULL DEFAULT '[]'", 'reply_to_id': 'INTEGER', 'reply_preview': "TEXT NOT NULL DEFAULT ''", 'reply_sender': "TEXT NOT NULL DEFAULT ''", 'forwarded_from': "TEXT NOT NULL DEFAULT ''"},
            'tokens': {'id': 'TEXT', 'created': 'REAL', 'last_seen': 'REAL', 'last_activity_at': 'REAL', 'device': "TEXT NOT NULL DEFAULT ''", 'device_key': "TEXT NOT NULL DEFAULT ''"},
            'questions': {
                'status': "TEXT NOT NULL DEFAULT 'pending'",
                'response': "TEXT NOT NULL DEFAULT ''",
                'created_at': "TEXT NOT NULL DEFAULT ''",
                'updated_at': "TEXT NOT NULL DEFAULT ''",
            },
            'ratings': {'updated_at': "TEXT NOT NULL DEFAULT ''"},
            'meetings': {'reason': "TEXT NOT NULL DEFAULT ''", 'message': "TEXT NOT NULL DEFAULT ''", 'table_id': "TEXT NOT NULL DEFAULT ''", 'created_at': "TEXT NOT NULL DEFAULT ''", 'cancel_reason': "TEXT NOT NULL DEFAULT ''"},
            'meeting_availability': {'daily_cap': 'INTEGER', 'explicit_empty': 'INTEGER NOT NULL DEFAULT 0'},
            'groups': {'permissions': "TEXT NOT NULL DEFAULT '{}'"},
            'group_messages': {'kind': "TEXT NOT NULL DEFAULT 'message'"},
            'chat_states': {'cleared_before': 'INTEGER NOT NULL DEFAULT 0'},
            'group_membership_intervals': {'last_read': 'INTEGER NOT NULL DEFAULT 0', 'cleared_before': 'INTEGER NOT NULL DEFAULT 0'},
            'notifications': {'actor_id': "TEXT NOT NULL DEFAULT ''", 'message_id': 'INTEGER'},
            'reports': {'status': "TEXT NOT NULL DEFAULT 'open'", 'resolved_by': "TEXT NOT NULL DEFAULT ''", 'resolved_at': "TEXT NOT NULL DEFAULT ''", 'resolution': "TEXT NOT NULL DEFAULT ''"},
            'delete_codes': {'recipient': "TEXT NOT NULL DEFAULT ''"},
            'password_reset_codes': {'purpose': "TEXT NOT NULL DEFAULT 'reset'", 'recipient': "TEXT NOT NULL DEFAULT ''"},
        }
        for table, columns in additions.items():
            existing_columns = {r['name'] for r in c.execute(f'PRAGMA table_info({table})')}
            for column, definition in columns.items():
                if column not in existing_columns:
                    c.execute(f'ALTER TABLE {table} ADD COLUMN {column} {definition}')
        # Migrate legacy password_reset_codes with single-column PK(person_id) to composite PK(person_id, purpose) (P2-01).
        prc_info = c.execute('PRAGMA table_info(password_reset_codes)').fetchall()
        prc_pk_cols = {r['name'] for r in prc_info if r['pk']}
        if prc_info and prc_pk_cols != {'person_id', 'purpose'}:
            c.execute(
                'CREATE TABLE password_reset_codes_v2('
                'person_id TEXT NOT NULL REFERENCES people(id),'
                "purpose TEXT NOT NULL DEFAULT 'reset',"
                'code_hash TEXT NOT NULL,'
                'expires REAL NOT NULL,'
                'attempts INTEGER NOT NULL DEFAULT 0,'
                "recipient TEXT NOT NULL DEFAULT '',"
                'PRIMARY KEY(person_id,purpose))'
            )
            c.execute(
                'INSERT OR REPLACE INTO password_reset_codes_v2(person_id,purpose,code_hash,expires,attempts,recipient) '
                "SELECT person_id, COALESCE(NULLIF(purpose,''),'reset'), code_hash, expires, attempts, COALESCE(recipient,'') "
                'FROM password_reset_codes'
            )
            c.execute('DROP TABLE password_reset_codes')
            c.execute('ALTER TABLE password_reset_codes_v2 RENAME TO password_reset_codes')
        # Migrate pre-upgrade active rows that already had a name so existing live accounts don't break (BT-I-012).
        if not had_email_verified:
            c.execute("UPDATE people SET email_verified=1, profile_completed=1 WHERE active=1 AND deleted=0 AND trim(name)!=''")
        # Backfill last_activity_at on pre-existing tokens.
        c.execute('UPDATE tokens SET last_activity_at=COALESCE(last_seen, created, ?) WHERE last_activity_at IS NULL', (time.time(),))
        # Backfill group_membership_intervals for legacy group_members rows without intervals.
        c.execute(
            'INSERT INTO group_membership_intervals(group_id,person_id,joined_at,left_at,joined_msg_id,left_msg_id) '
            'SELECT gm.group_id, gm.person_id, gm.joined_at, NULL, 0, NULL '
            'FROM group_members gm '
            'WHERE NOT EXISTS (SELECT 1 FROM group_membership_intervals gmi WHERE gmi.group_id=gm.group_id AND gmi.person_id=gm.person_id)'
        )
        c.execute('CREATE UNIQUE INDEX IF NOT EXISTS people_registration_key ON people(registration_key) WHERE registration_key IS NOT NULL')
        c.execute('CREATE UNIQUE INDEX IF NOT EXISTS messages_client_id ON messages(chat_id,sender_id,client_message_id) WHERE client_message_id IS NOT NULL')
        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS people_recovery_email_unique ON people(lower(recovery_email)) WHERE recovery_email!='' AND deleted=0")
        # Canonicalize legacy meeting starts_at timestamps to Moscow ISO (+03:00) and resolve any legacy active duplicate table slots before creating partial UNIQUE indexes.
        _seen_active_slots: set[tuple[str, str]] = set()
        _legacy_meetings = c.execute(
            "SELECT rowid, id, starts_at, table_id, status FROM meetings "
            "ORDER BY CASE status WHEN 'accepted' THEN 0 WHEN 'pending' THEN 1 ELSE 2 END, rowid ASC"
        ).fetchall()
        for _mrow in _legacy_meetings:
            _raw_ts = _mrow['starts_at'] or ''
            _canon_ts = _raw_ts
            if _raw_ts:
                try:
                    _dt = datetime.fromisoformat(_raw_ts)
                    if _dt.tzinfo is not None:
                        _canon_ts = _dt.astimezone(MSK).replace(microsecond=0).isoformat()
                except Exception:
                    pass
            _tid = (_mrow['table_id'] or '').strip()
            _is_active = _mrow['status'] in ('pending', 'accepted')
            if _is_active and _tid:
                _slot_key = (_tid, _canon_ts)
                if _slot_key in _seen_active_slots:
                    # Legacy collision: clear duplicate table_id so partial UNIQUE index creation succeeds cleanly.
                    c.execute("UPDATE meetings SET starts_at=?, table_id='' WHERE id=?", (_canon_ts, _mrow['id']))
                    continue
                _seen_active_slots.add(_slot_key)
            if _canon_ts != _raw_ts:
                c.execute('UPDATE meetings SET starts_at=? WHERE id=?', (_canon_ts, _mrow['id']))
        c.execute("DROP INDEX IF EXISTS idx_meetings_active_table_slot")
        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_meetings_active_table ON meetings(starts_at, table_id) WHERE table_id IS NOT NULL AND table_id!='' AND status IN ('pending','accepted')")
        c.execute('CREATE INDEX IF NOT EXISTS questions_inbox ON questions(status,session_id,id)')
        c.execute('CREATE INDEX IF NOT EXISTS ratings_session ON ratings(session_id,person_id)')
        # Seed default partnering tables (1..20) and event components cleanly.
        for num in range(1, 21):
            c.execute(
                'INSERT OR IGNORE INTO meeting_tables(table_id,label,zone,capacity,is_active) VALUES(?,?,?,?,1)',
                (f'table-{num}', f'Стол {num}', 'Зона партнёринга', 4),
            )
        for comp_key, comp_enabled, comp_cfg in DEFAULT_EVENT_COMPONENTS:
            c.execute(
                'INSERT OR IGNORE INTO event_components(key,enabled,config_json) VALUES(?,?,?)',
                (comp_key, comp_enabled, json.dumps(comp_cfg, ensure_ascii=False)),
            )
        # Collapse legacy duplicate sessions from the same device, keeping the newest.
        legacy_tokens = c.execute(
            "SELECT hash,person_id,kind,device,device_key,created,last_seen FROM tokens "
            "WHERE kind='api' ORDER BY COALESCE(created,last_seen,0) DESC, expires DESC"
        ).fetchall()
        seen_devices = set()
        for token_row in legacy_tokens:
            device_mark = token_row['device_key'] or token_row['device'] or ''
            if not device_mark:
                continue
            marker = (token_row['person_id'], device_mark)
            if marker in seen_devices:
                c.execute('DELETE FROM tokens WHERE hash=?', (token_row['hash'],))
            else:
                seen_devices.add(marker)
        CREDENTIAL_SECRET = os.environ.get('PIN_LOOKUP_SECRET') or code
        if len(CREDENTIAL_SECRET) < 16:
            raise RuntimeError('PIN_LOOKUP_SECRET must be at least 16 random characters')
        existing = c.execute("SELECT * FROM people WHERE id='admin'").fetchone()
        if not existing:
            c.execute('INSERT INTO people(id,name,role,code_hash,code_key,email_verified,profile_completed) VALUES(?,?,?,?,?,1,1)', ('admin','Organizer','admin',password_hash(code),credential_key(code)))
        elif not existing['code_hash'] or not verify(code, existing['code_hash']):
            c.execute("UPDATE people SET code_hash=?,code_key=?,active=1,deleted=0,email_verified=1,profile_completed=1 WHERE id='admin'", (password_hash(code),credential_key(code)))
            c.execute("DELETE FROM tokens WHERE person_id='admin'")
        elif not existing['active'] or existing['deleted'] or not existing['email_verified'] or not existing['profile_completed']:
            c.execute("UPDATE people SET active=1,deleted=0,email_verified=1,profile_completed=1 WHERE id='admin'")
        viewer_code = os.environ.get('ADMIN_VIEWER_CODE', '')
        if viewer_code:
            if len(viewer_code) < 16:
                raise RuntimeError('ADMIN_VIEWER_CODE must be at least 16 characters')
            viewer = c.execute('SELECT * FROM people WHERE id=?', (VIEWER_ID,)).fetchone()
            if not viewer:
                c.execute('INSERT INTO people(id,name,role,code_hash,code_key,email_verified,profile_completed) VALUES(?,?,?,?,?,1,1)', (VIEWER_ID, 'Админ — просмотр', 'viewer', password_hash(viewer_code), credential_key(viewer_code)))
            elif not viewer['code_hash'] or not verify(viewer_code, viewer['code_hash']):
                c.execute('UPDATE people SET name=?,role=?,code_hash=?,code_key=?,active=1,deleted=0,email_verified=1,profile_completed=1 WHERE id=?', ('Админ — просмотр', 'viewer', password_hash(viewer_code), credential_key(viewer_code), VIEWER_ID))
                c.execute('DELETE FROM tokens WHERE person_id=?', (VIEWER_ID,))
            elif not viewer['active'] or viewer['deleted'] or viewer['role'] != 'viewer':
                c.execute('UPDATE people SET name=?,role=?,active=1,deleted=0,email_verified=1,profile_completed=1 WHERE id=?', ('Админ — просмотр', 'viewer', VIEWER_ID))
        else:
            c.execute('DELETE FROM tokens WHERE person_id=?', (VIEWER_ID,))
            c.execute('UPDATE people SET active=0 WHERE id=?', (VIEWER_ID,))
        if not c.execute("SELECT 1 FROM metadata WHERE key='archive_seeded'").fetchone():
            fixture = json.loads((ROOT / 'fixtures/programme-2026.json').read_text(encoding='utf-8'))
            for item in fixture['sessions']:
                c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)', ('sessions',item['id'],json.dumps(item,ensure_ascii=False)))
            c.execute("INSERT INTO metadata VALUES('archive_seeded','2026')")
        public_fixture=ROOT/'fixtures/official-2026-content.json'
        if public_fixture.exists():
            public=json.loads(public_fixture.read_text(encoding='utf-8'))
            if not c.execute("SELECT 1 FROM metadata WHERE key='public_archive_seeded'").fetchone():
                for kind,records in (('speakers',public['speakers']),('partners',public['partners']),('posts',public['news'])):
                    for source in records:
                        record={
                            'id':source['id'],
                            'title':source.get('title',source.get('name','')),
                            'name':source.get('name',''),
                            'description':source.get('bio',source.get('summary',source.get('category',''))),
                            'label':'ARCHIVE2026',
                            'year':2026,
                            'source_url':source['sourceURL'],
                            'avatar_url':source.get('photoURL',''),
                            'image_url':source.get('imageURL',''),
                            'url':source.get('websiteURL',source['sourceURL']),
                        }
                        if kind == 'posts' and source.get('date'):
                            record['date'] = str(source['date']).strip()
                        if kind == 'partners' and source.get('category'):
                            record['category'] = str(source['category']).strip()
                        c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)',(kind,record['id'],json.dumps(record,ensure_ascii=False)))
                c.execute("INSERT INTO metadata VALUES('public_archive_seeded','2026')")
            # Idempotent backfill of `date` on ARCHIVE2026 posts and `category` on ARCHIVE2026 partners for upgraded DBs (P2-52, P1-36).
            for source in public.get('news', []):
                src_date = str(source.get('date') or '').strip()
                if not src_date:
                    continue
                row = c.execute("SELECT data FROM content WHERE kind='posts' AND id=?", (source['id'],)).fetchone()
                if row:
                    try:
                        parsed = json.loads(row['data'])
                    except Exception:
                        continue
                    if isinstance(parsed, dict) and parsed.get('label') == 'ARCHIVE2026' and not str(parsed.get('date') or '').strip():
                        parsed['date'] = src_date
                        c.execute("UPDATE content SET data=? WHERE kind='posts' AND id=?", (json.dumps(parsed, ensure_ascii=False), source['id']))
            for source in public.get('partners', []):
                src_cat = str(source.get('category') or '').strip()
                if not src_cat:
                    continue
                row = c.execute("SELECT data FROM content WHERE kind='partners' AND id=?", (source['id'],)).fetchone()
                if row:
                    try:
                        parsed = json.loads(row['data'])
                    except Exception:
                        continue
                    if isinstance(parsed, dict) and parsed.get('label') == 'ARCHIVE2026' and not str(parsed.get('category') or '').strip():
                        parsed['category'] = src_cat
                        c.execute("UPDATE content SET data=? WHERE kind='partners' AND id=?", (json.dumps(parsed, ensure_ascii=False), source['id']))
        adapted_path=ROOT/'fixtures/programme-adapted-2027.json'
        if adapted_path.exists() and not c.execute("SELECT 1 FROM metadata WHERE key='adapted_programme_2027'").fetchone():
            adapted=json.loads(adapted_path.read_text(encoding='utf-8'))
            for source in adapted['sessions']:
                record={**source,'label':'ADAPTED2027','year':2027,'source_year':adapted['source_year'],'room':source.get('room') or '', 'speaker':', '.join(p['name'] for p in source.get('speakers',[])), 'source_sha256':adapted['source_sha256']}
                c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)',('sessions',record['id'],json.dumps(record,ensure_ascii=False)))
            c.execute("INSERT INTO metadata VALUES('adapted_programme_2027','imported')")
        c.execute("INSERT OR IGNORE INTO metadata(key,value) VALUES('admin_revision','0')")
        for table in ('content','people','questions','ratings','recovery_requests','mail_outbox','event_components','meeting_tables','map_closures','map_pois_override','map_masked_zones'):
            for operation in ('INSERT','UPDATE','DELETE'):
                c.execute(f"CREATE TRIGGER IF NOT EXISTS admin_revision_{table}_{operation.lower()} AFTER {operation} ON {table} BEGIN UPDATE metadata SET value=CAST(value AS INTEGER)+1 WHERE key='admin_revision'; END")
    # Initialize optional sibling router tables after core schema commits so test DBs always get all tables.
    for _mod in list(_mounted_router_modules):
        if hasattr(_mod, 'init_tables'):
            _mod.init_tables(db)


@asynccontextmanager
async def lifespan(app):
    init_db()
    yield


app = FastAPI(title='SBS Event API', version='1.0.0', lifespan=lifespan)
MSK = timezone(timedelta(hours=3))


def _sanitize_non_finite(obj):
    if isinstance(obj, float):
        return str(obj) if not math.isfinite(obj) else obj
    if isinstance(obj, dict):
        return {k: _sanitize_non_finite(v) for k, v in obj.items()}
    if isinstance(obj, (list, tuple)):
        return [_sanitize_non_finite(x) for x in obj]
    return obj


@app.exception_handler(RequestValidationError)
async def _request_validation_exception_handler(request: Request, exc: RequestValidationError):
    safe_errors = _sanitize_non_finite(jsonable_encoder(exc.errors()))
    return JSONResponse(status_code=422, content={'detail': safe_errors})


def _canonical_meeting_start(dt: datetime) -> str:
    """Normalize any timezone-aware meeting timestamp to canonical Moscow ISO (YYYY-MM-DDTHH:MM:00+03:00)."""
    return dt.astimezone(MSK).replace(microsecond=0).isoformat()


def _iso_now_utc() -> str:
    return datetime.now(timezone.utc).isoformat(timespec='microseconds')
PRESENCE_TTL = 8.0
TYPING_TTL = 4.0
_typing_lock = threading.Lock()
_typing_expiry: dict[tuple[str, str], float] = {}


def _is_online(last_seen, now=None):
    return float(last_seen or 0) > (now or time.time()) - PRESENCE_TTL


def presence_online(c, person_id, now=None):
    if _sse_counts.get(person_id, 0) > 0:
        return True
    row = c.execute('SELECT last_seen FROM people WHERE id=?', (person_id,)).fetchone()
    return bool(row and _is_online(row['last_seen'], now))


def _typing_cleanup(now):
    stale = [key for key, until in _typing_expiry.items() if until <= now]
    for key in stale:
        _typing_expiry.pop(key, None)


def set_typing_state(conversation_id, person_id, typing):
    now = time.monotonic()
    with _typing_lock:
        _typing_cleanup(now)
        key = (conversation_id, person_id)
        if typing:
            _typing_expiry[key] = now + TYPING_TTL
        else:
            _typing_expiry.pop(key, None)


def typing_active(conversation_id, person_id, now=None):
    now = time.monotonic() if now is None else now
    with _typing_lock:
        _typing_cleanup(now)
        return _typing_expiry.get((conversation_id, person_id), 0) > now


def typing_person_ids(conversation_id, exclude_id='', now=None):
    now = time.monotonic() if now is None else now
    with _typing_lock:
        _typing_cleanup(now)
        return [person_id for (cid, person_id), until in list(_typing_expiry.items())
                if cid == conversation_id and person_id != exclude_id and until > now]


_sse_lock = threading.Lock()
_SSE_CLOSE = object()
# Each entry is (loop, queue, token_hash, expires_at) so SSE streams are bound to their exact session (BT-I-011).
_sse_clients: dict[str, set[tuple[asyncio.AbstractEventLoop, asyncio.Queue, str, float]]] = {}
_sse_order: dict[str, list[tuple[asyncio.AbstractEventLoop, asyncio.Queue, str, float]]] = {}
_sse_counts: dict[str, int] = {}
SSE_HEARTBEAT_SECONDS = float(os.getenv('SBS_SSE_HEARTBEAT', '15'))
SSE_MAX_PER_USER = int(os.getenv('SBS_SSE_MAX_PER_USER', '5'))
SSE_MAX_GLOBAL = int(os.getenv('SBS_SSE_MAX_GLOBAL', '500'))
DEFAULT_FORUM_START = '2027-05-20'
DEFAULT_FORUM_END = '2027-05-22'


def _put_queue_nowait(q: asyncio.Queue, item):
    try:
        q.put_nowait(item)
    except asyncio.QueueFull:
        try:
            q.get_nowait()
            q.put_nowait(item)
        except Exception:
            pass
    except Exception:
        pass


def _enqueue_sse(entry: tuple[asyncio.AbstractEventLoop, asyncio.Queue, str, float], item):
    loop, q = entry[0], entry[1]
    try:
        if loop.is_closed():
            return
        try:
            running = asyncio.get_running_loop()
        except RuntimeError:
            running = None
        if running is loop:
            _put_queue_nowait(q, item)
        else:
            loop.call_soon_threadsafe(_put_queue_nowait, q, item)
    except RuntimeError:
        pass


def _close_queue_nowait(q: asyncio.Queue):
    try:
        while not q.empty():
            q.get_nowait()
    except Exception:
        pass
    _put_queue_nowait(q, _SSE_CLOSE)


def _close_sse_entry(entry: tuple[asyncio.AbstractEventLoop, asyncio.Queue, str, float]):
    loop, q = entry[0], entry[1]
    try:
        if loop.is_closed():
            return
        try:
            running = asyncio.get_running_loop()
        except RuntimeError:
            running = None
        if running is loop:
            _close_queue_nowait(q)
        else:
            loop.call_soon_threadsafe(_close_queue_nowait, q)
    except RuntimeError:
        pass


def sse_evict_token(person_id: str, token_hash: str) -> None:
    """Immediately close all live SSE queues bound to a specific revoked token_hash (BT-I-011)."""
    if not person_id or not token_hash:
        return
    with _sse_lock:
        entries = [e for e in _sse_clients.get(person_id, ()) if e[2] == token_hash]
    for entry in entries:
        _close_sse_entry(entry)


def sse_evict_user_sessions(person_id: str, keep_token_hash: str | None = None) -> None:
    """Immediately close all live SSE queues for person_id (except keep_token_hash if specified)."""
    if not person_id:
        return
    with _sse_lock:
        entries = [
            e for e in _sse_clients.get(person_id, ())
            if keep_token_hash is None or e[2] != keep_token_hash
        ]
    for entry in entries:
        _close_sse_entry(entry)


def _sse_session_valid(token_hash: str) -> bool:
    if not token_hash:
        return False
    now = time.time()
    try:
        with db() as c:
            row = c.execute(
                "SELECT p.role, t.last_activity_at, t.last_seen, t.created "
                "FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind='api' AND t.expires>? AND p.active=1 AND p.deleted=0",
                (token_hash, now),
            ).fetchone()
            if not row:
                return False
            # Enforce 30-minute sliding inactivity timeout for admin/organizer/viewer SSE streams (BT-I-011).
            if row['role'] in ('admin', 'organizer', 'viewer'):
                last_act = row['last_activity_at']
                if last_act is None:
                    last_act = row['last_seen'] if row['last_seen'] is not None else (row['created'] or 0.0)
                if last_act and (now - float(last_act)) > _admin_idle_seconds():
                    c.execute('DELETE FROM tokens WHERE hash=?', (token_hash,))
                    return False
        return True
    except Exception:
        return False


def publish_user(person_id, event, payload):
    if not person_id:
        return
    with _sse_lock:
        entries = list(_sse_clients.get(person_id, ()))
    item = (event, payload)
    for entry in entries:
        _enqueue_sse(entry, item)


notify_user_event = publish_user


def publish_users(person_ids, event, payload):
    for pid in set(p for p in person_ids if p):
        publish_user(pid, event, payload)


def _eligible_onboarded_uids(candidate_uids: list[str]) -> set[str] | None:
    """Return subset of candidate_uids allowed to receive directory/participant SSE events, or None on DB error."""
    if not candidate_uids:
        return set()
    if not onboarding_gate_enabled():
        return set(candidate_uids)
    try:
        marks = ','.join('?' for _ in candidate_uids)
        with db() as c:
            rows = c.execute(
                f"SELECT id FROM people WHERE id IN ({marks}) AND active=1 AND deleted=0 "
                "AND ((email_verified=1 AND profile_completed=1) OR role IN ('admin','organizer'))",
                candidate_uids,
            ).fetchall()
        return {r['id'] for r in rows}
    except Exception:
        return None


def publish_all(event, payload):
    with _sse_lock:
        candidate_uids = list(_sse_clients.keys())
    if not candidate_uids:
        return
    restrict_participants = (
        event == 'content_updated'
        and isinstance(payload, dict)
        and payload.get('kind') == 'participants'
    )
    allowed_uids: set[str] | None = None
    if restrict_participants:
        allowed_uids = _eligible_onboarded_uids(candidate_uids)
        if not allowed_uids:
            return
    with _sse_lock:
        entries = [
            entry
            for uid, client_set in _sse_clients.items()
            if allowed_uids is None or uid in allowed_uids
            for entry in client_set
        ]
    item = (event, payload)
    for entry in entries:
        _enqueue_sse(entry, item)


def _presence_filter_snapshot(person_id: str, candidate_uids: list[str]) -> set[str] | None:
    """Return subset of candidate_uids permitted to see presence for person_id, or None on DB failure (fail-closed)."""
    if not candidate_uids or not person_id or person_id in ('admin', VIEWER_ID):
        return set()
    try:
        with db() as c:
            src = c.execute(
                f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}",
                (person_id,),
            ).fetchone()
            if not src:
                return set()
            blocked_ids = {
                r['blocker_id'] if r['blocked_id'] == person_id else r['blocked_id']
                for r in c.execute(
                    'SELECT blocker_id, blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?',
                    (person_id, person_id),
                )
            }
            remaining = [uid for uid in candidate_uids if uid not in blocked_ids]
            if not remaining:
                return set()
            if not onboarding_gate_enabled():
                return set(remaining)
            marks = ','.join('?' for _ in remaining)
            rows = c.execute(
                f"SELECT id FROM people WHERE id IN ({marks}) AND active=1 AND deleted=0 "
                "AND ((email_verified=1 AND profile_completed=1) OR role IN ('admin','organizer'))",
                remaining,
            ).fetchall()
            return {r['id'] for r in rows}
    except Exception:
        return None


def _dispatch_presence(person_id: str, online: bool) -> None:
    with _sse_lock:
        candidate_uids = list(_sse_clients.keys())
    if not candidate_uids:
        return
    allowed_uids = _presence_filter_snapshot(person_id, candidate_uids)
    if not allowed_uids:
        return
    with _sse_lock:
        entries = [
            entry
            for uid, client_set in _sse_clients.items()
            if uid in allowed_uids
            for entry in client_set
        ]
    item = ('presence', {'id': person_id, 'online': bool(online), 'last_seen': datetime.now(timezone.utc).isoformat() if online else ''})
    for entry in entries:
        _enqueue_sse(entry, item)


def publish_presence(person_id, online):
    try:
        loop = asyncio.get_running_loop()
    except RuntimeError:
        loop = None
    if loop is not None and loop.is_running():
        try:
            loop.run_in_executor(None, _dispatch_presence, person_id, bool(online))
        except RuntimeError:
            pass
    else:
        _dispatch_presence(person_id, bool(online))


def _sse_max_per_user() -> int:
    try:
        return max(1, int(os.getenv('SBS_SSE_MAX_PER_USER', str(SSE_MAX_PER_USER))))
    except ValueError:
        return max(1, SSE_MAX_PER_USER)


def _sse_max_global() -> int:
    try:
        return max(1, int(os.getenv('SBS_SSE_MAX_GLOBAL', str(SSE_MAX_GLOBAL))))
    except ValueError:
        return max(1, SSE_MAX_GLOBAL)


def sse_register(person_id, entry) -> bool:
    evicted: list = []
    max_per_user = _sse_max_per_user()
    max_global = _sse_max_global()
    with _sse_lock:
        user_set = _sse_clients.setdefault(person_id, set())
        user_order = _sse_order.setdefault(person_id, [])
        # Keep _sse_order synchronized if _sse_clients was mutated externally (e.g. test reset).
        user_order[:] = [e for e in user_order if e in user_set]
        for existing in user_set:
            if existing not in user_order:
                user_order.append(existing)
        was_empty = len(user_set) == 0
        while len(user_set) >= max_per_user and user_order:
            oldest = user_order.pop(0)
            if oldest in user_set:
                user_set.discard(oldest)
                evicted.append(oldest)
        _sse_counts[person_id] = len(user_set)
        total_active = sum(_sse_counts.values())
        if entry not in user_set and total_active >= max_global:
            if not user_set:
                _sse_clients.pop(person_id, None)
                _sse_order.pop(person_id, None)
                _sse_counts.pop(person_id, None)
            for old in evicted:
                _close_sse_entry(old)
            return False
        if entry not in user_set:
            user_set.add(entry)
            user_order.append(entry)
        _sse_counts[person_id] = len(user_set)
    for old in evicted:
        _close_sse_entry(old)
    if was_empty and not evicted:
        publish_presence(person_id, True)
    return True


def sse_unregister(person_id, entry):
    removed = False
    became_offline = False
    with _sse_lock:
        entries = _sse_clients.get(person_id)
        if entries and entry in entries:
            entries.discard(entry)
            order = _sse_order.get(person_id)
            if order:
                try:
                    order.remove(entry)
                except ValueError:
                    pass
            removed = True
            count = len(entries)
            if count == 0:
                _sse_counts.pop(person_id, None)
                _sse_clients.pop(person_id, None)
                _sse_order.pop(person_id, None)
                became_offline = True
            else:
                _sse_counts[person_id] = count
    if removed and became_offline:
        publish_presence(person_id, False)


def forum_dates() -> tuple[str, str]:
    start_str = (os.getenv('SBS_FORUM_START', DEFAULT_FORUM_START) or DEFAULT_FORUM_START).strip()
    end_str = (os.getenv('SBS_FORUM_END', DEFAULT_FORUM_END) or DEFAULT_FORUM_END).strip()
    try:
        date.fromisoformat(start_str)
    except ValueError:
        start_str = DEFAULT_FORUM_START
    try:
        date.fromisoformat(end_str)
    except ValueError:
        end_str = DEFAULT_FORUM_END
    return start_str, end_str


def forum_closed(now: datetime | None = None) -> bool:
    flag = os.getenv('SBS_FORUM_CLOSED', '').lower() in ('1', 'true', 'yes', 'on')
    if flag:
        return True
    try:
        _, end_str = forum_dates()
        end_date = date.fromisoformat(end_str)
        # All 3 forum days (default May 20–22, 2027) remain open through 23:59:59.999999 MSK of the end date.
        end_cutoff = datetime(end_date.year, end_date.month, end_date.day, 23, 59, 59, 999999, tzinfo=MSK)
        current_dt = (now or datetime.now(MSK)).astimezone(MSK)
        return current_dt > end_cutoff
    except Exception:
        return False


def maintenance_mode():
    return os.getenv('SBS_MAINTENANCE', '').lower() in ('1', 'true', 'yes', 'on')


def docs_enabled() -> bool:
    """Disable OpenAPI/Swagger/ReDoc in production unless SBS_ENABLE_DOCS=1 (P2-53)."""
    raw = os.environ.get('SBS_ENABLE_DOCS')
    if raw is not None and raw.strip() != '':
        return raw.strip().lower() in ('1', 'true', 'yes', 'on')
    return os.environ.get('SBS_TESTING', '0').strip() == '1'


@app.middleware('http')
async def system_mode_guard(request: Request, call_next):
    path = request.url.path
    if path in ('/docs', '/docs/oauth2-redirect', '/redoc', '/openapi.json') and not docs_enabled():
        return JSONResponse({'detail': 'Not found'}, status_code=404)
    if (
        path.startswith('/api/v1/')
        and not path.startswith('/api/v1/admin/')
        and path not in ('/api/v1/config', '/api/v1/config/components', '/api/v1/admin')
    ):
        if maintenance_mode():
            return JSONResponse({'detail': 'Сервис на техническом обслуживании. Попробуйте позже.'}, status_code=503)
        if forum_closed() and request.method not in ('GET', 'HEAD', 'OPTIONS') and path != '/api/v1/auth/logout':
            return JSONResponse({'detail': 'Саммит завершён: доступен только архив'}, status_code=403)
    return await call_next(request)
app.mount('/static', StaticFiles(directory=ROOT / 'static'), name='static')


@app.middleware('http')
async def security_headers(request, call_next):
    if request.method in ('POST','PUT','PATCH'):
        path = request.url.path
        if (
            re.fullmatch(rf'/api/v1/chats/{CHAT_ID_PATTERN}/files', path)
            or re.fullmatch(rf'/api/v1/groups/{GROUP_ID_PATTERN}/files', path)
        ):
            limit = CHAT_FILE_LIMIT + 65536
        elif (
            path in ('/api/v1/profile/avatar', '/admin/api/participant-avatar')
            or re.fullmatch(rf'/api/v1/chats/{CHAT_ID_PATTERN}/attachments', path)
            or re.fullmatch(rf'/api/v1/groups/{GROUP_ID_PATTERN}/attachments', path)
            or re.fullmatch(rf'/api/v1/groups/{GROUP_ID_PATTERN}/avatar', path)
        ):
            limit = AVATAR_LIMIT + 65536
        else:
            limit = 262144
        length = request.headers.get('content-length')
        if length and (not length.isdigit() or int(length) > limit):
            return JSONResponse({'detail':'Request body too large'}, status_code=413)
        # Bound chunked bodies as well as bodies carrying Content-Length.
        body = bytearray()
        async for chunk in request.stream():
            body.extend(chunk)
            if len(body) > limit:
                return JSONResponse({'detail':'Request body too large'}, status_code=413)
        request._body = bytes(body)
    response = await call_next(request)
    # Fallback immutable audit record for sibling-router mutating admin routes (e.g. /api/v1/admin/polls).
    if (
        request.method in ('POST', 'PUT', 'PATCH', 'DELETE')
        and response.status_code < 300
        and request.url.path.startswith('/api/v1/admin/')
        and not getattr(request.state, 'audit_logged', False)
    ):
        try:
            actor = None
            auth = request.headers.get('authorization', '')
            cookie = request.cookies.get(COOKIE, '') or request.cookies.get(COOKIE_V1_ADMIN, '')
            if auth.startswith('Bearer '):
                actor = token_user(auth[7:], 'api')[0]
            elif cookie:
                actor = token_user(cookie, 'web')[0]
            if actor is not None:
                parts = [p for p in request.url.path.split('/') if p]
                target_type = parts[3] if len(parts) > 3 else 'admin_resource'
                target_id = parts[4] if len(parts) > 4 else ''
                with db() as c:
                    log_admin_audit(
                        c, actor['id'], actor['role'],
                        f'{request.method.lower()}.{target_type}',
                        target_type, target_id, request=request,
                        details={'path': request.url.path},
                    )
        except Exception:
            pass
    response.headers['X-Content-Type-Options'] = 'nosniff'
    response.headers['X-Frame-Options'] = 'DENY'
    response.headers['Referrer-Policy'] = 'no-referrer'
    response.headers.setdefault('Cache-Control', 'no-store')
    response.headers.setdefault(
        'Content-Security-Policy',
        "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
    )
    return response


class Model(BaseModel):
    model_config = ConfigDict(extra='forbid', str_strip_whitespace=True)


class PasswordModel(BaseModel):
    """Pydantic base for credential payloads: NEVER strips leading/trailing password whitespace (Matrix #5)."""
    model_config = ConfigDict(extra='forbid', str_strip_whitespace=False)


class Login(Model):
    code: str = Field(min_length=1, max_length=256)


def rate_limit(request, bucket='login', maximum=10, window=900):
    # Only direct peer IP is trusted; untrusted forwarded headers cannot bypass limits.
    key = bucket + ':' + (request.client.host if request.client else 'unknown')
    rate_limit_key(key, maximum, window)


def rate_limit_key(key, maximum, window=900):
    now = time.time()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM rate_limits WHERE start < ?', (now - 900,))
        row = c.execute('SELECT * FROM rate_limits WHERE key=?', (key,)).fetchone()
        if row and row['start'] <= now - window:
            c.execute('DELETE FROM rate_limits WHERE key=?', (key,))
            row = None
        if row and row['count'] >= maximum:
            remaining = max(1, int(window - (now - row['start'])) + 1)
            raise HTTPException(429, 'Too many attempts; try again later', headers={'Retry-After':str(remaining)})
        if row:
            c.execute('UPDATE rate_limits SET count=count+1 WHERE key=?', (key,))
        else:
            # Keep storage bounded even when many distinct addresses hit this instance.
            c.execute('DELETE FROM rate_limits WHERE key IN (SELECT key FROM rate_limits ORDER BY start LIMIT MAX(0,(SELECT COUNT(*) FROM rate_limits)-4095))')
            c.execute('INSERT INTO rate_limits VALUES(?,?,1)', (key,now))


def check_account_lockout(key: str) -> None:
    """Check persistent per-account lockout (BT-I-005); raise 429 if currently locked."""
    now = time.time()
    with db() as c:
        row = c.execute('SELECT locked_until FROM auth_lockouts WHERE key=?', (key,)).fetchone()
    if row and float(row['locked_until'] or 0) > now:
        remaining = max(1, int(float(row['locked_until']) - now) + 1)
        raise HTTPException(429, 'Account temporarily locked due to too many failed attempts', headers={'Retry-After': str(remaining)})


def record_account_failure(key: str, max_failures: int = 5, lock_seconds: int = 900) -> int:
    """Atomically persist a failed login attempt before raising 401/429 (BT-I-005)."""
    now = time.time()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT failures, locked_until, updated_at FROM auth_lockouts WHERE key=?', (key,)).fetchone()
        if row and float(row['locked_until'] or 0) <= now and float(row['updated_at'] or 0) < now - lock_seconds:
            failures = 1
        elif row and float(row['locked_until'] or 0) > 0 and float(row['locked_until'] or 0) <= now:
            failures = 1
        else:
            failures = (int(row['failures']) if row else 0) + 1
        locked_until = now + lock_seconds if failures >= max_failures else 0.0
        c.execute(
            'INSERT INTO auth_lockouts(key,failures,locked_until,updated_at) VALUES(?,?,?,?) '
            'ON CONFLICT(key) DO UPDATE SET failures=excluded.failures, locked_until=excluded.locked_until, updated_at=excluded.updated_at',
            (key, failures, locked_until, now),
        )
    return failures


def clear_account_lockout(key: str) -> None:
    with db() as c:
        c.execute('DELETE FROM auth_lockouts WHERE key=?', (key,))


def _otp_cooldown_seconds() -> float:
    raw = os.environ.get('SBS_OTP_COOLDOWN_SEC')
    if raw is not None and raw.strip() != '':
        try:
            return max(0.0, float(raw.strip()))
        except ValueError:
            return 60.0
    if os.environ.get('SBS_TESTING', '0').strip() == '1':
        return 0.0
    return 60.0


def _otp_hourly_limit() -> int:
    raw = os.environ.get('SBS_OTP_HOURLY_LIMIT')
    if raw is not None and raw.strip() != '':
        try:
            return max(1, int(raw.strip()))
        except ValueError:
            return 5
    return 5


def reserve_otp_send_slot(normalized_email: str, purpose: str) -> int | None:
    """Atomically check 60s cooldown & hourly quota AND reserve a log slot inside BEGIN IMMEDIATE before SMTP (P2-01)."""
    email = (normalized_email or '').strip().lower()
    if not email:
        return None
    now = time.time()
    cooldown = _otp_cooldown_seconds()
    hourly_limit = _otp_hourly_limit()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM otp_send_log WHERE sent_at < ?', (now - 3600,))
        if cooldown > 0:
            latest = c.execute(
                'SELECT sent_at FROM otp_send_log WHERE email=? AND purpose=? ORDER BY sent_at DESC LIMIT 1',
                (email, purpose),
            ).fetchone()
            if latest and (now - float(latest['sent_at'])) < cooldown:
                wait = max(1, int(cooldown - (now - float(latest['sent_at']))) + 1)
                raise HTTPException(
                    429,
                    'Please wait before requesting another verification code',
                    headers={'Retry-After': str(wait)},
                )
        hourly_rows = c.execute(
            'SELECT sent_at FROM otp_send_log WHERE email=? AND sent_at >= ? ORDER BY sent_at ASC',
            (email, now - 3600),
        ).fetchall()
        if len(hourly_rows) >= hourly_limit:
            oldest = float(hourly_rows[0]['sent_at'])
            wait = max(1, int(3600 - (now - oldest)) + 1)
            raise HTTPException(
                429,
                'Hourly verification code limit exceeded; try again later',
                headers={'Retry-After': str(wait)},
            )
        cur = c.execute('INSERT INTO otp_send_log(email,purpose,sent_at) VALUES(?,?,?)', (email, purpose, now))
        return int(cur.lastrowid)


def release_otp_send_slot(slot_id: int | None) -> None:
    if slot_id is None:
        return
    try:
        with db() as c:
            c.execute('DELETE FROM otp_send_log WHERE id=?', (int(slot_id),))
    except Exception:
        pass


def enforce_otp_send_policy(normalized_email: str, purpose: str) -> None:
    """Enforce 60-second resend cooldown and hourly quota per normalized email (BT-I-005)."""
    email = (normalized_email or '').strip().lower()
    if not email:
        return
    now = time.time()
    cooldown = _otp_cooldown_seconds()
    hourly_limit = _otp_hourly_limit()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM otp_send_log WHERE sent_at < ?', (now - 3600,))
        if cooldown > 0:
            latest = c.execute(
                'SELECT sent_at FROM otp_send_log WHERE email=? AND purpose=? ORDER BY sent_at DESC LIMIT 1',
                (email, purpose),
            ).fetchone()
            if latest and (now - float(latest['sent_at'])) < cooldown:
                wait = max(1, int(cooldown - (now - float(latest['sent_at']))) + 1)
                raise HTTPException(
                    429,
                    'Please wait before requesting another verification code',
                    headers={'Retry-After': str(wait)},
                )
        hourly_rows = c.execute(
            'SELECT sent_at FROM otp_send_log WHERE email=? AND sent_at >= ? ORDER BY sent_at ASC',
            (email, now - 3600),
        ).fetchall()
        if len(hourly_rows) >= hourly_limit:
            oldest = float(hourly_rows[0]['sent_at'])
            wait = max(1, int(3600 - (now - oldest)) + 1)
            raise HTTPException(
                429,
                'Hourly verification code limit exceeded; try again later',
                headers={'Retry-After': str(wait)},
            )


def record_otp_sent(normalized_email: str, purpose: str) -> None:
    email = (normalized_email or '').strip().lower()
    if not email:
        return
    with db() as c:
        c.execute('INSERT INTO otp_send_log(email,purpose,sent_at) VALUES(?,?,?)', (email, purpose, time.time()))


def _authenticate_code_row(code):
    key = credential_key(code)
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE code_key=? AND active=1 AND deleted=0', (key,)).fetchone()
    # Spend the same expensive hash work for unknown credentials.
    valid = verify(code, row['code_hash'] if row and row['code_hash'] else DUMMY_HASH)
    if not row or not row['code_hash'] or not valid:
        fail(401, 'Invalid credentials')
    stored_hash = row['code_hash']
    if needs_rehash(stored_hash):
        upgraded = password_hash(code)
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            cur = c.execute('SELECT code_hash FROM people WHERE id=? AND active=1 AND deleted=0', (row['id'],)).fetchone()
            if cur and hmac.compare_digest(cur['code_hash'] or '', stored_hash):
                c.execute('UPDATE people SET code_hash=? WHERE id=?', (upgraded, row['id']))
                stored_hash = upgraded
    return profile(row), stored_hash, key


def authenticate(code):
    return _authenticate_code_row(code)[0]


DUMMY_HASH = password_hash('not-a-real-credential')


def request_device(request):
    raw = request.headers.get('x-device-name') or request.headers.get('user-agent') or 'Устройство'
    clean = ''.join(ch for ch in raw if ch.isprintable()).strip()
    return (clean or 'Устройство')[:80]


def request_device_key(request):
    raw = request.headers.get('x-device-id') or request.headers.get('x-device-name') or ''
    clean = ''.join(ch for ch in raw if ch.isprintable()).strip()[:200]
    return digest('device:' + clean) if clean else ''


def issue(person_id, kind, device='', device_key='', *, expected_code_hash=None, expected_code_key=None, expected_password_hash=None):
    token = secrets.token_urlsafe(32)
    csrf = secrets.token_urlsafe(32)
    now = time.time()
    replaced_hashes: list[str] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        # Re-verify active status and credential hash atomically to prevent TOCTOU session re-issue on rotation/deactivation.
        row = c.execute('SELECT active, deleted, code_hash, code_key, password_hash FROM people WHERE id=?', (person_id,)).fetchone()
        if not row or not row['active'] or row['deleted']:
            fail(401, 'Invalid credentials')
        if expected_code_hash is not None and not hmac.compare_digest(row['code_hash'] or '', expected_code_hash):
            fail(401, 'Invalid credentials')
        if expected_code_key is not None and not hmac.compare_digest(row['code_key'] or '', expected_code_key):
            fail(401, 'Invalid credentials')
        if expected_password_hash is not None and not hmac.compare_digest(row['password_hash'] or '', expected_password_hash):
            fail(401, 'Invalid email or password')
        c.execute('DELETE FROM tokens WHERE expires < ?', (now,))
        if kind == 'api' and device_key:
            replaced_hashes = [
                r['hash'] for r in c.execute(
                    "SELECT hash FROM tokens WHERE person_id=? AND kind='api' AND (device_key=? OR (device_key='' AND device=?))",
                    (person_id, device_key, device[:80]),
                ).fetchall()
            ]
            c.execute(
                "DELETE FROM tokens WHERE person_id=? AND kind='api' AND (device_key=? OR (device_key='' AND device=?))",
                (person_id, device_key, device[:80]),
            )
        overflow = [
            r['hash'] for r in c.execute(
                'SELECT hash FROM tokens WHERE person_id=? AND kind=? ORDER BY expires DESC LIMIT -1 OFFSET 19',
                (person_id, kind),
            ).fetchall()
        ]
        replaced_hashes.extend(overflow)
        c.execute('DELETE FROM tokens WHERE hash IN (SELECT hash FROM tokens WHERE person_id=? AND kind=? ORDER BY expires DESC LIMIT -1 OFFSET 19)', (person_id,kind))
        c.execute(
            'INSERT INTO tokens(hash,person_id,expires,kind,csrf,id,created,last_seen,last_activity_at,device,device_key) VALUES(?,?,?,?,?,?,?,?,?,?,?)',
            (digest(token), person_id, now+TOKEN_TTL, kind, digest(csrf), secrets.token_hex(8), now, now, now, device[:80], device_key[:200]),
        )
    for old_hash in replaced_hashes:
        sse_evict_token(person_id, old_hash)
    return token, csrf


def current(request: Request):
    auth = request.headers.get('authorization', '')
    if not auth.startswith('Bearer '):
        fail(401, 'Bearer token required')
    return token_user(auth[7:], 'api')[0]


get_current_user = current


def get_optional_user(request: Request):
    auth = request.headers.get('authorization', '')
    if not auth.startswith('Bearer '):
        return None
    return token_user(auth[7:], 'api')[0]


def _admin_idle_seconds() -> float:
    raw = os.environ.get('SBS_ADMIN_IDLE_SECONDS')
    if raw is not None and raw.strip() != '':
        try:
            return max(1.0, float(raw.strip()))
        except ValueError:
            return float(ADMIN_IDLE_DEFAULT)
    return float(ADMIN_IDLE_DEFAULT)


def token_user(token, kind):
    if not token:
        fail(401, 'Session expired or invalid')
    now = time.time()
    token_h = digest(token)
    idle_expired = False
    with db() as c:
        row = c.execute(
            'SELECT p.*, t.csrf, t.last_activity_at, t.last_seen AS token_last_seen, t.created AS token_created '
            'FROM tokens t JOIN people p ON p.id=t.person_id '
            'WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1 AND p.deleted=0',
            (token_h, kind, now),
        ).fetchone()
        if not row:
            fail(401, 'Session expired or invalid')
        # Enforce 30-minute sliding inactivity timeout for admin/web sessions (BT-I-011).
        if kind == 'web' or row['role'] in ('admin', 'organizer', 'viewer'):
            last_act = row['last_activity_at']
            if last_act is None:
                last_act = row['token_last_seen'] if row['token_last_seen'] is not None else (row['token_created'] or 0.0)
            if last_act and (now - float(last_act)) > _admin_idle_seconds():
                c.execute('DELETE FROM tokens WHERE hash=?', (token_h,))
                idle_expired = True
            else:
                c.execute('UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?', (now, now, token_h))
    if idle_expired:
        fail(401, 'Session expired due to inactivity')
    return profile(row), row['csrf']


class OnboardingRequiredError(Exception):
    def __init__(self, email_verified: bool, profile_completed: bool):
        self.email_verified = bool(email_verified)
        self.profile_completed = bool(profile_completed)


@app.exception_handler(OnboardingRequiredError)
async def _onboarding_required_handler(request: Request, exc: OnboardingRequiredError):
    return JSONResponse(
        status_code=403,
        content={
            'detail': 'onboarding_required',
            'email_verified': exc.email_verified,
            'profile_completed': exc.profile_completed,
        },
    )


def onboarding_gate_enabled() -> bool:
    """Enforce email_verified & profile_completed on networking routes (BT-I-012)."""
    raw = os.environ.get('SBS_REQUIRE_VERIFIED_ONBOARDING')
    if raw is not None and raw.strip() != '':
        return raw.strip().lower() not in ('0', 'false', 'no', 'off')
    if os.environ.get('SBS_TESTING', '0').strip() == '1':
        return False
    return True


def _ensure_onboarded(user: dict) -> dict:
    """Enforce email_verified & profile_completed on networking actions (BT-I-012)."""
    if not onboarding_gate_enabled() or user.get('role') in ('admin', 'organizer'):
        return user
    with db() as c:
        row = c.execute('SELECT email_verified, profile_completed FROM people WHERE id=? AND active=1 AND deleted=0', (user['id'],)).fetchone()
    if not row:
        fail(401, 'Session expired or invalid')
    if not row['email_verified'] or not row['profile_completed']:
        raise OnboardingRequiredError(bool(row['email_verified']), bool(row['profile_completed']))
    return user


def require_onboarded_user(user=Depends(current)):
    """Gate networking routes until email is verified and mandatory profile + consent are completed (BT-I-012)."""
    return _ensure_onboarded(user)


def _admin_cookie_from_request(request: Request) -> str:
    cookie = request.cookies.get(COOKIE, '')
    if not cookie and request.url.path.startswith('/api/v1/admin'):
        cookie = request.cookies.get(COOKIE_V1_ADMIN, '')
    return cookie


def admin(request: Request):
    user, csrf = token_user(_admin_cookie_from_request(request), 'web')
    if user['role'] not in ('admin','organizer','viewer'):
        fail(403, 'Organizer access required')
    if user['role'] == 'viewer' and request.method not in ('GET','HEAD') and request.url.path != '/admin/logout':
        fail(403, 'Read-only access')
    if request.method not in ('GET','HEAD') and not hmac.compare_digest(digest(request.headers.get('x-csrf-token','')),csrf):
        fail(403, 'CSRF token required')
    return user


def require_admin(request: Request):
    """Admin/organizer/viewer dependency for unified /api/v1/admin/* and sibling routers."""
    auth = request.headers.get('authorization', '')
    if auth.startswith('Bearer ') and not request.url.path.startswith('/admin/'):
        user = token_user(auth[7:], 'api')[0]
        if user['role'] not in ('admin', 'organizer', 'viewer'):
            fail(403, 'Organizer access required')
        return user
    if _admin_cookie_from_request(request):
        return admin(request)
    fail(401, 'Session expired or invalid')


def require_admin_write(request: Request):
    """Strict write-capable admin dependency: always denies read-only viewer role."""
    user = require_admin(request)
    if user['role'] == 'viewer':
        fail(403, 'Read-only access')
    return user


@app.get('/health')
def health():
    with db() as c:
        c.execute('SELECT 1')
    return {'status':'ok'}


@app.get('/ready')
def ready():
    with db() as c:
        c.execute('SELECT 1')
    return {'status':'ready'}


@app.get('/', include_in_schema=False)
def root_redirect():
    return RedirectResponse(url='/admin', status_code=302)


@app.get('/api/v1/config')
def public_config():
    return {'forum_closed': forum_closed(), 'maintenance': maintenance_mode()}


class EventComponentUpdate(Model):
    enabled: bool
    config: dict | None = None
    config_json: str | None = Field(default=None, max_length=16000)


def _component_row_view(row):
    raw_json = row['config_json'] or '{}'
    try:
        parsed = json.loads(raw_json)
        if not isinstance(parsed, dict):
            parsed = {}
    except Exception:
        parsed = {}
    return {
        'key': row['key'],
        'enabled': bool(row['enabled']),
        'config': parsed,
        'config_json': raw_json,
    }


@app.get('/api/v1/config/components')
def get_event_components():
    forum_start, forum_end = forum_dates()
    with db() as c:
        rows = c.execute('SELECT key, enabled, config_json FROM event_components ORDER BY key').fetchall()
    return {
        'forum_start': forum_start,
        'forum_end': forum_end,
        'forum_closed': forum_closed(),
        'maintenance': maintenance_mode(),
        'components': [_component_row_view(r) for r in rows],
    }


def _upsert_event_component(key: str, data: EventComponentUpdate, user: dict | None = None, request: Request | None = None):
    clean_key = key.strip()
    if not re.fullmatch(r'[a-z][a-z0-9_-]{0,63}', clean_key):
        fail(422, 'Invalid component key')
    if data.config is not None:
        config_str = json.dumps(data.config, ensure_ascii=False)
    elif data.config_json is not None:
        try:
            parsed = json.loads(data.config_json)
        except ValueError:
            fail(422, 'config_json must be valid JSON')
        if not isinstance(parsed, dict):
            fail(422, 'config_json must encode a JSON object')
        config_str = json.dumps(parsed, ensure_ascii=False)
    else:
        config_str = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        existing = c.execute('SELECT config_json FROM event_components WHERE key=?', (clean_key,)).fetchone()
        if config_str is None:
            config_str = existing['config_json'] if existing else '{}'
        c.execute(
            'INSERT INTO event_components(key,enabled,config_json) VALUES(?,?,?) '
            'ON CONFLICT(key) DO UPDATE SET enabled=excluded.enabled, config_json=excluded.config_json',
            (clean_key, int(data.enabled), config_str),
        )
        if user is not None:
            log_admin_audit(
                c, user['id'], user['role'], 'component.update', 'event_component', clean_key,
                request=request, details={'enabled': bool(data.enabled)},
            )
        row = c.execute('SELECT key, enabled, config_json FROM event_components WHERE key=?', (clean_key,)).fetchone()
    return _component_row_view(row)


@app.put('/api/v1/admin/components/{key}')
def update_event_component(key: str, data: EventComponentUpdate, request: Request, user=Depends(require_admin_write)):
    return _upsert_event_component(key, data, user=user, request=request)


@app.get('/admin/api/components')
def admin_list_components(user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        rows = c.execute('SELECT key, enabled, config_json FROM event_components ORDER BY key').fetchall()
        return admin_response(c, [_component_row_view(r) for r in rows])


@app.put('/admin/api/components/{key}')
def admin_update_component(key: str, data: EventComponentUpdate, request: Request, user=Depends(admin)):
    return _upsert_event_component(key, data, user=user, request=request)


@app.post('/api/v1/presence/heartbeat')
def presence_heartbeat(user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('UPDATE people SET last_seen=? WHERE id=?', (time.time(), user['id']))
    publish_presence(user['id'], True)
    return {'ok': True}


@app.get('/api/v1/presence')
def get_presence(ids: str = Query(default='', max_length=4000), user=Depends(require_onboarded_user)):
    wanted = []
    for raw in ids.split(','):
        value = raw.strip()[:100]
        if value and value not in wanted:
            wanted.append(value)
    wanted = wanted[:100]
    if not wanted:
        return {'items': []}
    now = time.time()
    marks = ','.join('?' for _ in wanted)
    with db() as c:
        blocked = {
            r['blocker_id'] if r['blocked_id'] == user['id'] else r['blocked_id']
            for r in c.execute('SELECT blocker_id,blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?', (user['id'], user['id']))
        }
        rows = c.execute(
            f'SELECT id,last_seen,active,deleted,role,name,email_verified,profile_completed FROM people WHERE id IN ({marks})',
            wanted,
        ).fetchall()
    gate = onboarding_gate_enabled()
    by_id = {}
    for row in rows:
        pid = row['id']
        if pid != user['id']:
            if pid in blocked or pid in ('admin', VIEWER_ID) or not row['active'] or row['deleted'] or row['role'] in ('admin', 'viewer') or not (row['name'] or '').strip():
                continue
            if gate and row['role'] != 'organizer' and not (row['email_verified'] and row['profile_completed']):
                continue
        by_id[pid] = row['last_seen']
    return {'items': [{
        'id': pid,
        'online': (pid in by_id) and (_sse_counts.get(pid, 0) > 0 or _is_online(by_id.get(pid), now)),
        'last_seen': datetime.fromtimestamp(float(by_id[pid]), timezone.utc).isoformat() if by_id.get(pid) else '',
    } for pid in wanted]}


@app.get('/api/v1/events')
async def event_stream(request: Request, user=Depends(require_onboarded_user)):
    rate_limit(request, 'sse', 60, 60)
    rate_limit_key('sse-user:' + user['id'], 30, 60)
    token_hash = request_api_hash(request)
    with db() as c:
        trow = c.execute("SELECT expires FROM tokens WHERE hash=? AND kind='api'", (token_hash,)).fetchone()
    if not trow:
        fail(401, 'Session expired or invalid')
    expires_at = float(trow['expires'] or 0)
    # Fail fast before starting the stream when global SSE capacity is full and this user cannot replace an own slot.
    max_per_user = _sse_max_per_user()
    max_global = _sse_max_global()
    with _sse_lock:
        if sum(_sse_counts.values()) >= max_global and _sse_counts.get(user['id'], 0) < max_per_user:
            fail(503, 'Too many active event streams')
    loop = asyncio.get_running_loop()
    q: asyncio.Queue = asyncio.Queue(maxsize=200)
    entry = (loop, q, token_hash, expires_at)

    async def generator():
        registered = False
        try:
            registered = sse_register(user['id'], entry)
            if not registered:
                return
            yield 'event: ready\ndata: {}\n\n'
            heartbeat_interval = max(1.0, min(60.0, SSE_HEARTBEAT_SECONDS))
            while True:
                if await request.is_disconnected():
                    break
                if time.time() >= expires_at:
                    break
                try:
                    item = await asyncio.wait_for(q.get(), timeout=heartbeat_interval)
                    if item is _SSE_CLOSE:
                        break
                    event, payload = item
                    yield f"event: {event}\ndata: {json.dumps(payload, ensure_ascii=False)}\n\n"
                except asyncio.TimeoutError:
                    if await request.is_disconnected():
                        break
                    if not await run_in_threadpool(_sse_session_valid, token_hash):
                        break
                    yield ': ping\n\n'
        except asyncio.CancelledError:
            raise
        finally:
            if registered:
                sse_unregister(user['id'], entry)

    return StreamingResponse(generator(), media_type='text/event-stream', headers={
        'Cache-Control': 'no-cache, no-store',
        'X-Accel-Buffering': 'no',
        'Connection': 'keep-alive',
    })


@app.get('/api/v1/me/muted')
def get_muted_people(user=Depends(require_onboarded_user)):
    gate = onboarding_gate_enabled()
    with db() as c:
        rows = c.execute(
            "SELECT m.target_id, p.name, p.avatar_url, p.role, p.email_verified, p.profile_completed "
            "FROM muted_people m JOIN people p ON p.id=m.target_id "
            "WHERE m.person_id=? AND p.active=1 AND p.deleted=0 AND p.id NOT IN ('admin','admin_viewer') AND p.role NOT IN ('admin','viewer') "
            "ORDER BY m.created_at DESC",
            (user['id'],),
        ).fetchall()
        items = []
        for r in rows:
            is_blocked = blocked_pair(c, user['id'], r['target_id'])
            is_hidden = gate and r['role'] != 'organizer' and not (r['email_verified'] and r['profile_completed'])
            if is_blocked or is_hidden:
                items.append({'id': r['target_id'], 'name': 'Участник', 'avatar_url': ''})
            else:
                items.append({'id': r['target_id'], 'name': r['name'], 'avatar_url': r['avatar_url'] or ''})
    return {'items': items}


@app.post('/api/v1/me/muted/{person_id}', status_code=201)
def mute_person(person_id: str, user=Depends(require_onboarded_user)):
    if person_id == user['id']:
        fail(422, 'Cannot mute yourself')
    if person_id in ('admin', VIEWER_ID):
        fail(404, 'Participant not found')
    with db() as c:
        if blocked_pair(c, user['id'], person_id):
            fail(404, 'Participant not found')
        if not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO muted_people(person_id,target_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


@app.delete('/api/v1/me/muted/{person_id}')
def unmute_person(person_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('DELETE FROM muted_people WHERE person_id=? AND target_id=?', (user['id'], person_id))
    return {'ok': True}


def add_notification(c, person_id, kind, title, body, target_type='', target_id='', actor_id='', message_id=None):
    if not person_id:
        return
    if actor_id:
        if blocked_pair(c, person_id, actor_id):
            return
        if c.execute('SELECT 1 FROM muted_people WHERE person_id=? AND target_id=?', (person_id, actor_id)).fetchone():
            return
    nid = 'ntf_' + secrets.token_hex(12)
    raw_body = (body or '')[:500]
    stored_body = enc_message_body(raw_body) if kind == 'chat' else raw_body
    c.execute(
        'INSERT INTO notifications(id,person_id,kind,title,body,target_type,target_id,created_at,read,actor_id,message_id) VALUES(?,?,?,?,?,?,?,?,0,?,?)',
        (nid, person_id, kind, title[:160], stored_body, target_type, target_id,
         datetime.now().astimezone().isoformat(), actor_id or '', message_id),
    )
    publish_user(person_id, 'notification', {'id': nid})


class NotificationsRead(Model):
    ids: list[str] = Field(default_factory=list, max_length=500)
    all: bool = False


@app.get('/api/v1/notifications')
def get_notifications(limit: int = Query(50, ge=1, le=100), offset: int = Query(0, ge=0), user=Depends(current)):
    uid = user['id']
    block_filter = (
        " AND (actor_id='' OR NOT EXISTS ("
        "SELECT 1 FROM blocks b WHERE (b.blocker_id=? AND b.blocked_id=notifications.actor_id) "
        "OR (b.blocker_id=notifications.actor_id AND b.blocked_id=?)))"
    )
    with db() as c:
        rows = c.execute(
            f'SELECT * FROM notifications WHERE person_id=?{block_filter} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?',
            (uid, uid, uid, limit, offset),
        ).fetchall()
        unread = c.execute(
            f'SELECT COUNT(*) FROM notifications WHERE person_id=? AND read=0{block_filter}',
            (uid, uid, uid),
        ).fetchone()[0]
        return {
            'items': [{
                'id': r['id'], 'kind': r['kind'], 'title': r['title'],
                'body': dec_message_body(r['body']) if r['kind'] == 'chat' else (r['body'] or ''),
                'target_type': r['target_type'], 'target_id': r['target_id'],
                'created_at': r['created_at'], 'read': bool(r['read']), 'actor_id': r['actor_id'] or '',
            } for r in rows],
            'unread': unread,
        }


@app.post('/api/v1/notifications/read')
def read_notifications(data: NotificationsRead, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if data.all:
            c.execute('UPDATE notifications SET read=1 WHERE person_id=?', (user['id'],))
        elif data.ids:
            for nid in data.ids[:500]:
                c.execute('UPDATE notifications SET read=1 WHERE person_id=? AND id=?', (user['id'], nid))
        unread = c.execute('SELECT COUNT(*) FROM notifications WHERE person_id=? AND read=0', (user['id'],)).fetchone()[0]
        return {'ok': True, 'unread': unread}


@app.delete('/api/v1/notifications/{notification_id}')
def delete_notification(notification_id: str, user=Depends(current)):
    with db() as c:
        if not c.execute('SELECT 1 FROM notifications WHERE id=? AND person_id=?', (notification_id, user['id'])).fetchone():
            fail()
        c.execute('DELETE FROM notifications WHERE id=? AND person_id=?', (notification_id, user['id']))
        unread = c.execute('SELECT COUNT(*) FROM notifications WHERE person_id=? AND read=0', (user['id'],)).fetchone()[0]
    return {'ok': True, 'unread': unread}


def _published_speakers(c) -> list[dict]:
    return [{
        'id': x['id'], 'name': x['name'], 'role': 'speaker_archive2026', 'position': x['description'],
        'bio': x['description'], 'company': 'Сириус.Биотех 2026',
        'avatar_url': SPEAKER_PHOTOS.get(x['id'], x.get('avatar_url', '')), 'archive': True,
        'year': 2026, 'source_url': x['source_url'],
    } for x in content(c, 'speakers')]


def _bootstrap_partners(c) -> list[dict]:
    """Return bootstrap archival/CMS partners clearly tagged as non-exhibitor media records (P1-36).
    The 23 official 2027 exhibitor booths live in GET /api/v1/partners (`partners` table).
    """
    items: list[dict] = []
    for raw in content(c, 'partners'):
        if raw.get('label') not in ('PUBLISHED', 'ARCHIVE2026', 'ADAPTED2027'):
            continue
        item = dict(raw)
        if item.get('label') == 'ARCHIVE2026':
            item.setdefault('category', 'Информационные партнеры')
            item.setdefault('partner_kind', 'media_archive')
        else:
            item.setdefault('partner_kind', 'partner')
        item.setdefault('is_exhibitor', False)
        items.append(item)
    return items


@app.get('/api/v1/public/bootstrap')
@app.get('/api/v1/guest/bootstrap')
def public_bootstrap(response: Response):
    """Unauthenticated guest bootstrap (BT-I-002): NEVER returns attendee directory (`people: []`)."""
    response.headers['Cache-Control'] = 'no-store'
    with db() as c:
        result = {'sessions': [session_view(item, None, set(), set(), {}) for item in active_sessions(c)]}
        result['posts'] = published_posts(c)
        result['partners'] = _bootstrap_partners(c)
        result['speakers'] = _published_speakers(c)
        result['people'] = []
        return result


@app.get('/api/v1/schedule')
def get_schedule(user=Depends(get_optional_user)):
    """Public/authenticated summit programme (accessible before onboarding completion)."""
    with db() as c:
        if user is not None:
            return {'items': public_sessions(c, user['id'])}
        return {'items': [session_view(item, None, set(), set(), {}) for item in active_sessions(c)]}


@app.get('/api/v1/news')
def get_news(response: Response, user=Depends(get_optional_user)):
    """Public/authenticated published news posts (accessible before onboarding completion)."""
    response.headers['Cache-Control'] = 'no-store'
    with db() as c:
        posts = published_posts(c)
    return {'items': posts}


def _directory_visibility_sql() -> str:
    base = "active=1 AND deleted=0 AND trim(name)!='' AND id NOT IN ('admin','admin_viewer') AND role NOT IN ('admin','viewer')"
    if onboarding_gate_enabled():
        return base + " AND ((email_verified=1 AND profile_completed=1) OR role='organizer')"
    return base


@app.get('/api/v1/people')
def list_people(user=Depends(require_onboarded_user)):
    """Authenticated attendee directory (BT-I-002, BT-I-012)."""
    with db() as c:
        hidden_blocks = {
            r['blocker_id'] if r['blocked_id'] == user['id'] else r['blocked_id']
            for r in c.execute('SELECT blocker_id,blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?', (user['id'], user['id']))
        }
        people_rows = [
            r for r in c.execute(f"SELECT * FROM people WHERE {_directory_visibility_sql()} ORDER BY name")
            if r['id'] not in hidden_blocks
        ]
        items = [public_person(r, user['id'], c) for r in people_rows]
    return {'items': items}


@app.get('/api/v1/people/{person_id}')
def get_person(person_id: str, user=Depends(require_onboarded_user)):
    """Authenticated single participant card (BT-I-002, BT-I-012)."""
    if person_id in ('admin', VIEWER_ID):
        fail(404, 'Participant not found')
    with db() as c:
        if person_id != user['id'] and blocked_pair(c, user['id'], person_id):
            fail(404, 'Participant not found')
        if person_id == user['id']:
            row = c.execute("SELECT * FROM people WHERE id=? AND active=1 AND deleted=0", (person_id,)).fetchone()
        else:
            row = c.execute(f"SELECT * FROM people WHERE id=? AND {_directory_visibility_sql()}", (person_id,)).fetchone()
        if not row:
            fail(404, 'Participant not found')
        return public_person(row, user['id'], c)


@app.post('/api/v1/auth/login')
def login(data: Login, request: Request):
    rate_limit(request)
    user, stored_hash, stored_key = _authenticate_code_row(data.code)
    if user['role'] == 'viewer':
        fail(403, 'Panel-only account')
    token, _ = issue(
        user['id'], 'api', request_device(request), request_device_key(request),
        expected_code_hash=stored_hash, expected_code_key=stored_key,
    )
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    return {'access_token': token, 'token_type': 'bearer', 'expires_in': TOKEN_TTL, 'profile': own_profile(row) if row else user}


@app.post('/api/v1/auth/logout')
def api_logout(request: Request, user=Depends(current)):
    """Server-side Bearer session revocation + immediate SSE eviction (BT-I-011)."""
    token_hash = request_api_hash(request)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM tokens WHERE hash=? AND person_id=?', (token_hash, user['id']))
    sse_evict_token(user['id'], token_hash)
    return {'ok': True}


def normalized_last_name(value):
    return ' '.join(unicodedata.normalize('NFKC', value).casefold().split())


def recovery_address(value):
    # Deliberately narrow ASCII mailbox syntax: no display names or header controls.
    if value and (len(value) > 254 or not re.fullmatch(
            r"[A-Za-z0-9_+%-]+(?:\.[A-Za-z0-9_+%-]+)*@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+", value)):
        raise ValueError('Use a plain ASCII email address or leave empty')
    return value


def ensure_unique_email(c, email, exclude_id=None):
    clean = (email or '').strip().lower()
    if not clean:
        return ''
    row = c.execute(
        "SELECT id FROM people WHERE lower(recovery_email)=? AND deleted=0 AND id!=?",
        (clean, exclude_id or ''),
    ).fetchone()
    if row:
        fail(409, 'Участник с таким email уже существует')
    return clean


def masked_contact(value):
    if not value:
        return None
    _, domain = value.split('@')
    # Do not expose the raw destination, even for a one-character local part.
    return '***@' + domain


def smtp_settings():
    try:
        host = os.environ.get('SBS_SMTP_HOST', '')
        sender = recovery_address(os.environ.get('SBS_SMTP_FROM', ''))
        security = os.environ.get('SBS_SMTP_SECURITY', 'starttls')
        port = int(os.environ.get('SBS_SMTP_PORT', '587'))
        user = os.environ.get('SBS_SMTP_USER', '')
        password = os.environ.get('SBS_SMTP_PASSWORD', '')
        if not host or any(ch.isspace() or ord(ch) < 32 for ch in host) or not sender or security not in ('starttls', 'ssl') or not 1 <= port <= 65535 or bool(user) != bool(password):
            raise ValueError()
        return host, port, sender, security, user, password
    except (ValueError, TypeError):
        fail(503, 'Code delivery unavailable')


def deliver_pin(recipient, code):
    host, port, sender, security, user, password = smtp_settings()
    message = EmailMessage()
    message['From'] = sender
    message['To'] = recovery_address(recipient)
    message['Subject'] = 'SBS sign-in code'
    message.set_content('Your SBS sign-in code is: ' + code + '\nIt expires in 10 minutes. Do not share this code.')
    context = ssl.create_default_context()
    transport = smtplib.SMTP_SSL if security == 'ssl' else smtplib.SMTP
    kwargs = {'timeout': 10}
    if security == 'ssl':
        kwargs['context'] = context
    with transport(host, port, **kwargs) as smtp:
        if security == 'starttls':
            smtp.ehlo()
            smtp.starttls(context=context)
            smtp.ehlo()
        if user:
            smtp.login(user, password)
        if smtp.send_message(message):
            raise RuntimeError('Delivery refused')


class SurnameSearch(Model):
    last_name: str = Field(min_length=1, max_length=100)
    email: str | None = Field(default=None, max_length=254)


class SendPin(Model):
    selection_id: str = Field(min_length=20, max_length=128)


class VerifyPin(Model):
    challenge_id: str = Field(min_length=20, max_length=128)
    code: str = Field(pattern=r'^[0-9]{6}$')


def peer(request):
    return digest(request.client.host if request.client else 'unknown')


class EmailSearch(Model):
    email: str = Field(min_length=3, max_length=254)


@app.post('/api/v1/auth/search-email')
def search_email(data: EmailSearch, request: Request):
    rate_limit(request, 'email-search', 20)
    now = time.time()
    wanted = data.email.strip().lower()
    # Never leak full name, email domain, or account existence to unauthenticated callers.
    selection = secrets.token_urlsafe(32)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM auth_challenges WHERE expires<=?', (now,))
        c.execute('DELETE FROM auth_selections WHERE expires<=?', (now,))
        row = c.execute(
            "SELECT id, recovery_email FROM people WHERE active=1 AND deleted=0 AND role NOT IN ('admin','viewer') AND lower(recovery_email)=?",
            (wanted,),
        ).fetchone()
        if row and row['recovery_email']:
            c.execute(
                'INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,?,?,?,?)',
                (digest(selection), row['id'], peer(request), row['recovery_email'], now + 600),
            )
        else:
            c.execute(
                'INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,NULL,?,?,?)',
                (digest(selection), peer(request), wanted, now + 600),
            )
    return {'items': [{'selection_id': selection, 'name': '', 'contact': '***@***'}]}


@app.post('/api/v1/auth/search')
def search_surname(data: SurnameSearch, request: Request):
    rate_limit(request, 'surname-search', 20)
    # Never allow unauthenticated surname-only enumeration (discloses names, domains, and account existence).
    if not data.email or not data.email.strip():
        return {'items': []}
    wanted_last = normalized_last_name(data.last_name)
    wanted_email = data.email.strip().lower()
    now = time.time()
    selection = secrets.token_urlsafe(32)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM auth_challenges WHERE expires<=?', (now,))
        c.execute('DELETE FROM auth_selections WHERE expires<=?', (now,))
        row = c.execute(
            "SELECT id, last_name, recovery_email FROM people "
            "WHERE active=1 AND deleted=0 AND role NOT IN ('admin','viewer') AND last_name!='' AND lower(recovery_email)=?",
            (wanted_email,),
        ).fetchone()
        if row and row['recovery_email'] and wanted_last and normalized_last_name(row['last_name']) == wanted_last:
            c.execute(
                'INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,?,?,?,?)',
                (digest(selection), row['id'], peer(request), row['recovery_email'], now + 600),
            )
        else:
            c.execute(
                'INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,NULL,?,?,?)',
                (digest(selection), peer(request), wanted_email, now + 600),
            )
    return {'items': [{'selection_id': selection, 'name': '', 'contact': '***@***'}]}


@app.post('/api/v1/auth/send-pin')
def send_pin(data: SendPin, request: Request):
    rate_limit(request, 'send-pin', 10)
    now = time.time()
    selection_hash = digest(data.selection_id)
    with db() as c:
        row = c.execute(
            'SELECT s.*, p.active, p.deleted, p.recovery_email '
            'FROM auth_selections s LEFT JOIN people p ON p.id=s.person_id '
            'WHERE s.hash=? AND s.ip=? AND s.expires>? AND s.used=0',
            (selection_hash, peer(request), now),
        ).fetchone()
    if not row:
        fail(404, 'Selection expired or invalid')
    is_decoy = row['person_id'] is None
    if not is_decoy and (not row['active'] or row['deleted'] or row['recipient'] != row['recovery_email']):
        fail(404, 'Selection expired or invalid')
    normalized_recipient = (row['recipient'] or '').strip().lower()
    if not normalized_recipient:
        fail(503, 'Code delivery unavailable')
    if not is_decoy:
        rate_limit_key('pin-person:' + row['person_id'], 3)
    rate_limit_key('pin-recipient:' + digest(normalized_recipient), 3)
    demo_mail = demo_mail_allowed()
    if not demo_mail:
        smtp_settings()
    otp_slot_id = reserve_otp_send_slot(normalized_recipient, 'login')
    challenge = secrets.token_urlsafe(32)
    challenge_hash = digest(challenge)
    if is_decoy:
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            changed = c.execute('UPDATE auth_selections SET used=1 WHERE hash=? AND used=0 AND expires>?', (selection_hash, time.time())).rowcount
            if not changed:
                release_otp_send_slot(otp_slot_id)
                fail(404, 'Selection expired or invalid')
        return {'status': 'success', 'challenge_id': challenge, 'contact': '***@***'}
    code = f'{secrets.randbelow(1000000):06d}'
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        changed = c.execute('UPDATE auth_selections SET used=1 WHERE hash=? AND used=0 AND expires>?', (selection_hash, time.time())).rowcount
        if not changed:
            release_otp_send_slot(otp_slot_id)
            fail(404, 'Selection expired or invalid')
        c.execute('INSERT INTO auth_challenges(hash,selection_hash,person_id,ip,recipient,pin_hash,expires) VALUES(?,?,?,?,?,?,?)',
                  (challenge_hash, selection_hash, row['person_id'], peer(request), row['recipient'], credential_key(challenge + ':' + code), time.time() + 600))
    try:
        if not demo_mail:
            # Sync endpoint executes in the worker pool; each SMTP operation has a timeout.
            deliver_pin(row['recipient'], code)
    except Exception:
        with db() as c:
            c.execute('DELETE FROM auth_challenges WHERE hash=?', (challenge_hash,))
        release_otp_send_slot(otp_slot_id)
        fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        changed = c.execute(
            'UPDATE auth_challenges SET delivered=1 WHERE hash=? AND expires>? '
            'AND EXISTS (SELECT 1 FROM people p WHERE p.id=auth_challenges.person_id AND p.active=1 AND p.deleted=0 AND p.recovery_email=auth_challenges.recipient)',
            (challenge_hash, time.time()),
        ).rowcount
        if changed:
            # Atomically invalidate all previous unused login OTPs for this normalized email (BT-I-005).
            c.execute(
                'UPDATE auth_challenges SET consumed=1 WHERE lower(recipient)=? AND hash!=? AND consumed=0',
                (normalized_recipient, challenge_hash),
            )
    if not changed:
        release_otp_send_slot(otp_slot_id)
        fail(503, 'Code delivery unavailable')
    result = {'status': 'success', 'challenge_id': challenge, 'contact': '***@***'}
    if demo_mail:
        result['demo_code'] = code
    return result


@app.post('/api/v1/auth/verify-pin')
def verify_pin(data: VerifyPin, request: Request):
    rate_limit(request, 'verify-pin', 30)
    user = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT ch.*,p.active,p.deleted,p.recovery_email FROM auth_challenges ch JOIN people p ON p.id=ch.person_id WHERE ch.hash=? AND ch.ip=? AND ch.expires>? AND ch.delivered=1 AND ch.consumed=0 AND ch.attempts<5',
                        (digest(data.challenge_id), peer(request), time.time())).fetchone()
        if row and row['active'] and not row['deleted'] and row['recipient'] == row['recovery_email']:
            c.execute('UPDATE auth_challenges SET attempts=attempts+1 WHERE hash=?', (row['hash'],))
            if hmac.compare_digest(row['pin_hash'], credential_key(data.challenge_id + ':' + data.code)):
                c.execute('UPDATE auth_challenges SET consumed=1 WHERE hash=?', (row['hash'],))
                c.execute('UPDATE people SET email_verified=1 WHERE id=?', (row['person_id'],))
                user = own_profile(c.execute('SELECT * FROM people WHERE id=?', (row['person_id'],)).fetchone())
    # Failure is raised after commit so wrong attempts cannot be rolled back.
    if user is None:
        fail(401, 'Invalid or expired code')
    token, _ = issue(user['id'], 'api', request_device(request), request_device_key(request))
    return {'access_token': token, 'token_type': 'bearer', 'expires_in': TOKEN_TTL, 'profile': user}


class PasswordLogin(PasswordModel):
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=1, max_length=128)

    @field_validator('email')
    @classmethod
    def strip_email(cls, value: str) -> str:
        clean = value.strip()
        if len(clean) < 3:
            raise ValueError('Invalid email')
        return clean


@app.post('/api/v1/auth/password-login')
def password_login(data: PasswordLogin, request: Request):
    rate_limit(request, 'password-login', 12)
    email = data.email.strip().lower()
    lock_key = 'pw:' + email
    check_account_lockout(lock_key)
    with db() as c:
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0", (email,)).fetchone()
    valid = verify(data.password, row['password_hash'] if row and row['password_hash'] else DUMMY_HASH)
    if not row or not row['password_hash'] or not valid or row['role'] == 'viewer':
        record_account_failure(lock_key, max_failures=5, lock_seconds=900)
        fail(401, 'Invalid email or password')
    clear_account_lockout(lock_key)
    stored_pw_hash = row['password_hash']
    if needs_rehash(stored_pw_hash):
        upgraded = password_hash(data.password)
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            cur = c.execute('SELECT password_hash FROM people WHERE id=? AND active=1 AND deleted=0', (row['id'],)).fetchone()
            if cur and hmac.compare_digest(cur['password_hash'] or '', stored_pw_hash):
                c.execute('UPDATE people SET password_hash=? WHERE id=?', (upgraded, row['id']))
                stored_pw_hash = upgraded
    token, _ = issue(
        row['id'], 'api', request_device(request), request_device_key(request),
        expected_password_hash=stored_pw_hash,
    )
    with db() as c:
        fresh_row = c.execute('SELECT * FROM people WHERE id=?', (row['id'],)).fetchone()
    return {'access_token': token, 'token_type': 'bearer', 'expires_in': TOKEN_TTL, 'profile': own_profile(fresh_row or row)}


def _revoke_auth_codes(c, person_id: str) -> None:
    c.execute('DELETE FROM auth_selections WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM auth_challenges WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM password_reset_codes WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM delete_codes WHERE person_id=?', (person_id,))


class PasswordSet(PasswordModel):
    password: str = Field(min_length=12, max_length=128)
    current_password: str | None = Field(default=None, max_length=128)


@app.post('/api/v1/auth/password')
def set_password(data: PasswordSet, request: Request, user=Depends(current)):
    with db() as c:
        existing = c.execute('SELECT password_hash FROM people WHERE id=? AND active=1 AND deleted=0', (user['id'],)).fetchone()
    if not existing:
        fail(404, 'Participant not found')
    existing_hash = existing['password_hash'] or ''
    if existing_hash:
        rate_limit(request, 'password-change:' + user['id'], 10, 600)
        if not data.current_password or not verify(data.current_password, existing_hash):
            fail(403, 'Valid current_password is required to change an existing password')
    now = datetime.now(timezone.utc).isoformat()
    new_hash = password_hash(data.password)
    current_hash = request_api_hash(request)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        fresh = c.execute('SELECT password_hash FROM people WHERE id=? AND active=1 AND deleted=0', (user['id'],)).fetchone()
        if not fresh:
            fail(404, 'Participant not found')
        if (fresh['password_hash'] or '') != existing_hash:
            fail(409, 'Password was changed concurrently; please retry')
        c.execute('UPDATE people SET password_hash=?, password_changed_at=? WHERE id=?', (new_hash, now, user['id']))
        _revoke_auth_codes(c, user['id'])
        if current_hash:
            c.execute('DELETE FROM tokens WHERE person_id=? AND hash!=?', (user['id'], current_hash))
        else:
            c.execute('DELETE FROM tokens WHERE person_id=?', (user['id'],))
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    sse_evict_user_sessions(user['id'], keep_token_hash=current_hash or None)
    return own_profile(row)


class PasswordResetRequest(Model):
    email: str = Field(min_length=3, max_length=254)


def deliver_password_reset_code(recipient, code):
    host, port, sender, security, user, password = smtp_settings()
    message = EmailMessage()
    message['From'] = sender
    message['To'] = recovery_address(recipient)
    message['Subject'] = 'SBS password reset code'
    message.set_content('Your SBS password reset code is: ' + code + '\nIt expires in 10 minutes. Do not share this code.')
    context = ssl.create_default_context()
    transport = smtplib.SMTP_SSL if security == 'ssl' else smtplib.SMTP
    kwargs = {'timeout': 10}
    if security == 'ssl':
        kwargs['context'] = context
    with transport(host, port, **kwargs) as smtp:
        if security == 'starttls':
            smtp.ehlo()
            smtp.starttls(context=context)
            smtp.ehlo()
        if user:
            smtp.login(user, password)
        if smtp.send_message(message):
            raise RuntimeError('Delivery refused')


@app.post('/api/v1/auth/password-reset/request')
def request_password_reset(data: PasswordResetRequest, request: Request):
    rate_limit(request, 'password-reset-request', 12, 600)
    email = data.email.strip().lower()
    demo_mail = demo_mail_allowed()
    if not demo_mail:
        smtp_settings()
    otp_slot_id = reserve_otp_send_slot(email, 'password_reset')
    with db() as c:
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0 AND role!='viewer'", (email,)).fetchone()
    if not row or not row['recovery_email']:
        # Uniform response prevents unauthenticated account-existence enumeration.
        return {'status': 'success', 'contact': '***@***'}
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_password_reset_code(row['recovery_email'], code)
        except Exception:
            release_otp_send_slot(otp_slot_id)
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute(
            "INSERT INTO password_reset_codes(person_id,purpose,code_hash,expires,attempts,recipient) VALUES(?,'reset',?,?,0,?) "
            "ON CONFLICT(person_id,purpose) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0,recipient=excluded.recipient",
            (row['id'], credential_key(row['id'] + ':' + code), time.time() + 600, email),
        )
    result = {'status': 'success', 'contact': '***@***'}
    if demo_mail:
        result['demo_code'] = code
    return result


def mask_contact_full(value):
    local, _, domain = value.partition('@')
    if not domain:
        return '***'
    visible = local[:1] if len(local) > 1 else ''
    return visible + '***@' + domain


class PasswordResetConfirm(PasswordModel):
    email: str = Field(min_length=3, max_length=254)
    code: str = Field(pattern=r'^[0-9]{6}$')
    password: str = Field(min_length=12, max_length=128)

    @field_validator('email', 'code', mode='before')
    @classmethod
    def strip_meta(cls, value):
        return value.strip() if isinstance(value, str) else value


@app.post('/api/v1/auth/password-reset/confirm')
def confirm_password_reset(data: PasswordResetConfirm, request: Request):
    rate_limit(request, 'password-reset-confirm', 20, 600)
    email = data.email.strip().lower()
    error = None
    reset_person_id = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0 AND role!='viewer'", (email,)).fetchone()
        if not row:
            error = (401, 'Неверный или просроченный код')
        else:
            code_row = c.execute(
                "SELECT * FROM password_reset_codes WHERE person_id=? AND purpose='reset'",
                (row['id'],),
            ).fetchone()
            stored_recipient = (code_row['recipient'] or '').strip().lower() if code_row and 'recipient' in code_row.keys() else ''
            current_email = (row['recovery_email'] or '').strip().lower()
            if (
                not code_row
                or code_row['expires'] <= time.time()
                or not stored_recipient
                or stored_recipient != current_email
            ):
                error = (401, 'Неверный или просроченный код')
            elif code_row['attempts'] >= 5:
                error = (429, 'Слишком много попыток. Запросите новый код')
            else:
                c.execute(
                    "UPDATE password_reset_codes SET attempts=attempts+1 WHERE person_id=? AND purpose='reset'",
                    (row['id'],),
                )
                if not hmac.compare_digest(code_row['code_hash'], credential_key(row['id'] + ':' + data.code)):
                    error = (401, 'Неверный или просроченный код')
                else:
                    c.execute(
                        'UPDATE people SET password_hash=?, password_changed_at=? WHERE id=?',
                        (password_hash(data.password), datetime.now(timezone.utc).isoformat(), row['id']),
                    )
                    _revoke_auth_codes(c, row['id'])
                    c.execute('DELETE FROM tokens WHERE person_id=?', (row['id'],))
                    reset_person_id = row['id']
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
    if reset_person_id:
        clear_account_lockout('pw:' + email)
        sse_evict_user_sessions(reset_person_id)
    return {'ok': True}


@app.post('/api/v1/me/password/request-code')
def request_password_change_code(request: Request, user=Depends(current)):
    rate_limit(request, 'password-change-request:' + user['id'], 5, 600)
    with db() as c:
        row = c.execute('SELECT recovery_email FROM people WHERE id=?', (user['id'],)).fetchone()
    email = row['recovery_email'] if row else ''
    if not email:
        fail(503, 'К почте профиля не привязан адрес для кода')
    normalized_email = email.strip().lower()
    demo_mail = demo_mail_allowed()
    if not demo_mail:
        smtp_settings()
    otp_slot_id = reserve_otp_send_slot(normalized_email, 'password_change')
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_password_reset_code(email, code)
        except Exception:
            release_otp_send_slot(otp_slot_id)
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute(
            "INSERT INTO password_reset_codes(person_id,purpose,code_hash,expires,attempts,recipient) VALUES(?,'change',?,?,0,?) "
            "ON CONFLICT(person_id,purpose) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0,recipient=excluded.recipient",
            (user['id'], credential_key(user['id'] + ':' + code), time.time() + 600, normalized_email),
        )
    result = {'status': 'success', 'contact': mask_contact_full(email)}
    if demo_mail:
        result['demo_code'] = code
    return result


class PasswordChangeConfirm(PasswordModel):
    code: str = Field(pattern=r'^[0-9]{6}$')
    password: str = Field(min_length=12, max_length=128)

    @field_validator('code', mode='before')
    @classmethod
    def strip_code(cls, value):
        return value.strip() if isinstance(value, str) else value


@app.post('/api/v1/me/password/change')
def change_password_with_code(data: PasswordChangeConfirm, request: Request, user=Depends(current)):
    rate_limit(request, 'password-change-confirm:' + user['id'], 20, 600)
    error = None
    updated_row = None
    current_hash = request_api_hash(request)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        person_row = c.execute('SELECT recovery_email, active, deleted FROM people WHERE id=?', (user['id'],)).fetchone()
        code_row = c.execute(
            "SELECT * FROM password_reset_codes WHERE person_id=? AND purpose='change'",
            (user['id'],),
        ).fetchone()
        other_purpose_row = c.execute(
            "SELECT code_hash, expires, recipient FROM password_reset_codes WHERE person_id=? AND purpose='reset'",
            (user['id'],),
        ).fetchone()
        stored_recipient = (code_row['recipient'] or '').strip().lower() if code_row and 'recipient' in code_row.keys() else ''
        current_email = (person_row['recovery_email'] or '').strip().lower() if person_row else ''
        expected_code_hash = credential_key(user['id'] + ':' + data.code)
        replayed_reset_code = bool(
            other_purpose_row
            and other_purpose_row['expires'] > time.time()
            and (other_purpose_row['recipient'] or '').strip().lower() == current_email
            and hmac.compare_digest(other_purpose_row['code_hash'], expected_code_hash)
        )
        if not person_row or not person_row['active'] or person_row['deleted']:
            error = (400, 'Неверный или просроченный код')
        elif not code_row or code_row['expires'] <= time.time() or not stored_recipient or stored_recipient != current_email:
            error = (401, 'Неверный или просроченный код') if replayed_reset_code else (400, 'Неверный или просроченный код')
        elif code_row['attempts'] >= 5:
            error = (429, 'Слишком много попыток. Запросите новый код')
        else:
            c.execute(
                "UPDATE password_reset_codes SET attempts=attempts+1 WHERE person_id=? AND purpose='change'",
                (user['id'],),
            )
            if not hmac.compare_digest(code_row['code_hash'], expected_code_hash):
                error = (401, 'Неверный или просроченный код') if replayed_reset_code else (400, 'Неверный или просроченный код')
            else:
                c.execute(
                    'UPDATE people SET password_hash=?, password_changed_at=? WHERE id=?',
                    (password_hash(data.password), datetime.now(timezone.utc).isoformat(), user['id']),
                )
                _revoke_auth_codes(c, user['id'])
                c.execute('DELETE FROM tokens WHERE person_id=? AND hash!=?', (user['id'], current_hash))
                updated_row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
    sse_evict_user_sessions(user['id'], keep_token_hash=current_hash or None)
    return own_profile(updated_row)


class RecoveryRequest(Model):
    surname: str = Field(min_length=1,max_length=100)
    contact: str = Field(min_length=5,max_length=254)


@app.post('/api/v1/auth/recovery',status_code=202)
def recover_id(data: RecoveryRequest,request: Request):
    rate_limit(request,'recovery',5,900)
    # Never disclose matching names, registration status, contact details or the access code.
    with db() as c:
        rid=secrets.token_hex(16)
        c.execute('INSERT INTO recovery_requests(id,surname,contact,created_at) VALUES(?,?,?,?)',(rid,data.surname,data.contact,datetime.now().astimezone().isoformat()))
    return {'status':'pending','message':'Organizer review requested'}


@app.get('/admin/api/recovery')
def recovery_inbox(user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, [dict(r) for r in c.execute('SELECT * FROM recovery_requests ORDER BY created_at DESC LIMIT 100')])


@app.get('/api/v1/profile')
def get_profile(user=Depends(current)):
    return user


def normalize_avatar(raw, content_type):
    try:
        with warnings.catch_warnings():
            warnings.simplefilter('error', Image.DecompressionBombWarning)
            with Image.open(BytesIO(raw)) as image:
                expected = {'image/jpeg': 'JPEG', 'image/png': 'PNG', 'image/webp': 'WEBP'}[content_type]
                if image.format != expected or image.width * image.height > 16_000_000:
                    fail(415, 'Invalid or oversized JPEG/PNG image')
                image.verify()
            with Image.open(BytesIO(raw)) as image:
                image.load()
                oriented = ImageOps.exif_transpose(image)
                fitted = ImageOps.fit(oriented.convert('RGB'), (512, 512), Image.Resampling.LANCZOS)
                # A fresh image strips EXIF, text chunks, ICC and all other source metadata.
                clean = Image.new('RGB', fitted.size)
                clean.paste(fitted)
                output = BytesIO()
                clean.save(output, format='WEBP', quality=88, method=6)
                return output.getvalue()
    except (UnidentifiedImageError, OSError, ValueError, SyntaxError,
            Image.DecompressionBombError, Image.DecompressionBombWarning):
        fail(415, 'Invalid JPEG/PNG image')


async def receive_avatar(request: Request):
    # Parse only after authentication, with bounded multipart fields and body size.
    try:
        form = await request.form(max_files=1, max_fields=0)
    except Exception:
        fail(400, 'Invalid multipart form data')
    try:
        file = form.get('file')
        if len(form.multi_items()) != 1 or not isinstance(file, UploadFile):
            fail(422, 'Exactly one multipart file field named file is required')
        if file.content_type not in ('image/jpeg', 'image/png', 'image/webp'):
            fail(415, 'Only JPEG, PNG and WebP images are supported')
        raw = await file.read(AVATAR_LIMIT + 1)
        if len(raw) > AVATAR_LIMIT:
            fail(413, 'Compressed avatar must not exceed 4 MiB')
        image = await run_in_threadpool(normalize_avatar, raw, file.content_type)
    finally:
        await form.close()
    AVATAR_DIR.mkdir(parents=True, exist_ok=True)
    name = secrets.token_hex(32) + '.webp'
    path = AVATAR_DIR / name
    with path.open('xb') as output:
        output.write(image)
    return '/media/avatars/' + name


@app.post('/admin/api/participant-avatar')
async def organizer_avatar(request: Request, user=Depends(admin)):
    rate_limit(request, 'admin-avatar:' + user['id'], 60, 60)
    url = await receive_avatar(request)
    with db() as c:
        log_admin_audit(c, user['id'], user['role'], 'participant.upload_avatar', 'avatar', url.rsplit('/', 1)[-1], request=request)
    return {'avatar_url': url}


@app.post('/api/v1/profile/avatar')
async def upload_avatar(request: Request, user=Depends(current)):
    rate_limit(request, 'avatar:' + user['id'], 20, 60)
    url = await receive_avatar(request)
    path = avatar_path(url)
    old_url = ''
    try:
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            prev = c.execute('SELECT avatar_url FROM people WHERE id=?', (user['id'],)).fetchone()
            old_url = (prev['avatar_url'] or '') if prev else ''
            c.execute('UPDATE people SET avatar_url=? WHERE id=?', (url, user['id']))
            result = own_profile(c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone())
    except Exception:
        path.unlink(missing_ok=True)
        raise
    if old_url and old_url != url:
        _cleanup_orphan_avatar(old_url)
    return result


def _avatar_requester(request: Request) -> tuple[dict, bool]:
    """Authenticate /media/avatars/* requests via Bearer API token OR admin web cookie (BT-I-002)."""
    auth = request.headers.get('authorization', '')
    if auth.startswith('Bearer '):
        user = token_user(auth[7:], 'api')[0]
        return user, user['role'] in ('admin', 'organizer', 'viewer')
    cookie = request.cookies.get(COOKIE, '') or request.cookies.get(COOKIE_V1_ADMIN, '')
    if cookie:
        user, _ = token_user(cookie, 'web')
        if user['role'] in ('admin', 'organizer', 'viewer'):
            return user, True
    fail(401, 'Authentication required for participant avatars')


@app.get('/admin/api/avatars/{name}')
def admin_get_avatar(name: str, user=Depends(admin)):
    url = '/media/avatars/' + name
    try:
        path = avatar_path(url)
    except ValueError:
        fail()
    return FileResponse(
        path,
        media_type='image/webp' if path.suffix == '.webp' else 'image/png',
        headers={
            'Cache-Control': 'private, no-store',
            'X-Content-Type-Options': 'nosniff',
            'Content-Security-Policy': "default-src 'none'; sandbox",
        },
    )


@app.get('/media/avatars/{name}')
def get_avatar(name: str, request: Request):
    """Participant and group avatars require server-side authentication and private no-store caching (BT-I-002)."""
    requester, is_admin_panel = _avatar_requester(request)
    url = '/media/avatars/' + name
    try:
        path = avatar_path(url)
    except ValueError:
        fail()
    canonical_url = '/media/avatars/' + path.name
    candidate_urls = (canonical_url,) if canonical_url == url else (url, canonical_url)
    marks = ','.join('?' for _ in candidate_urls)
    if not is_admin_panel:
        gate = onboarding_gate_enabled()
        with db() as c:
            req_onboarded = True
            if gate and requester.get('role') not in ('admin', 'organizer'):
                req_row = c.execute(
                    'SELECT email_verified, profile_completed FROM people WHERE id=? AND active=1 AND deleted=0',
                    (requester['id'],),
                ).fetchone()
                req_onboarded = bool(req_row and req_row['email_verified'] and req_row['profile_completed'])
            accessible = False
            owners = c.execute(
                f'SELECT id, active, deleted, role, name, email_verified, profile_completed '
                f'FROM people WHERE avatar_url IN ({marks})',
                candidate_urls,
            ).fetchall()
            for owner in owners:
                if owner['id'] == requester['id']:
                    accessible = True
                    break
                if not req_onboarded:
                    continue
                if (
                    owner['active']
                    and not owner['deleted']
                    and owner['id'] not in ('admin', VIEWER_ID)
                    and owner['role'] not in ('admin', 'viewer')
                    and (owner['name'] or '').strip()
                    and (not gate or owner['role'] == 'organizer' or (owner['email_verified'] and owner['profile_completed']))
                    and not blocked_pair(c, requester['id'], owner['id'])
                ):
                    accessible = True
                    break
            if not accessible and req_onboarded:
                in_group = c.execute(
                    f'SELECT 1 FROM groups g WHERE g.avatar_url IN ({marks}) AND ('
                    'EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id=g.id AND gm.person_id=?) OR '
                    'EXISTS (SELECT 1 FROM group_membership_intervals gmi WHERE gmi.group_id=g.id AND gmi.person_id=?)'
                    ') LIMIT 1',
                    (*candidate_urls, requester['id'], requester['id']),
                ).fetchone()
                if in_group:
                    accessible = True
            if not accessible:
                fail(404, 'Avatar unavailable')
    return FileResponse(
        path,
        media_type='image/webp' if path.suffix == '.webp' else 'image/png',
        headers={
            'Cache-Control': 'private, no-store',
            'X-Content-Type-Options': 'nosniff',
            'Content-Security-Policy': "default-src 'none'; sandbox",
        },
    )


class ProfilePatch(Model):
    name: str | None = Field(default=None,min_length=1,max_length=160)
    bio: str | None = Field(default=None,max_length=4000)
    company: str | None = Field(default=None,max_length=200)
    position: str | None = Field(default=None,max_length=200)


class OwnProfilePatch(Model):
    name: str | None = Field(default=None, min_length=1, max_length=160)
    surname: str | None = Field(default=None, max_length=100)
    firstName: str | None = Field(default=None, max_length=100)
    patronymic: str | None = Field(default=None, max_length=100)
    category: str | None = Field(default=None, max_length=120)
    company: str | None = Field(default=None, max_length=200)
    position: str | None = Field(default=None, max_length=200)
    phone: str | None = Field(default=None, max_length=40)
    bio: str | None = Field(default=None, max_length=4000)
    interests: list[str] | None = Field(default=None, max_length=30)
    emailVisibility: Literal['all', 'after_meeting', 'nobody'] | None = None
    phoneVisibility: Literal['all', 'after_meeting', 'nobody'] | None = None
    consent: bool | None = None


class OnboardingComplete(Model):
    name: str | None = Field(default=None, min_length=1, max_length=160)
    firstName: str | None = Field(default=None, max_length=100)
    surname: str | None = Field(default=None, max_length=100)
    patronymic: str | None = Field(default=None, max_length=100)
    company: str = Field(min_length=1, max_length=200)
    position: str | None = Field(default=None, max_length=200)
    bio: str | None = Field(default=None, max_length=4000)
    category: str | None = Field(default=None, max_length=120)
    interests: list[str] | None = Field(default=None, max_length=30)
    consent: bool = False


@app.get('/api/v1/me')
@app.get('/api/v1/me/profile')
def get_own_profile(user=Depends(current)):
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    if not row:
        fail()
    return own_profile(row)


def _apply_own_profile_patch(data: OwnProfilePatch, user: dict):
    changes = data.model_dump(exclude_none=True)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        if not row:
            fail()
        column_map = {
            'name': 'name', 'surname': 'last_name', 'firstName': 'first_name', 'patronymic': 'patronymic',
            'category': 'category', 'company': 'company', 'position': 'position',
            'phone': 'phone', 'bio': 'bio',
            'emailVisibility': 'email_visibility', 'phoneVisibility': 'phone_visibility',
        }
        for key, column in column_map.items():
            if key in changes:
                c.execute(f'UPDATE people SET {column}=? WHERE id=?', (changes[key].strip(), user['id']))
        if 'interests' in changes:
            clean = []
            for item in changes['interests']:
                value = str(item).strip()
                if value and value not in clean:
                    clean.append(value[:80])
            c.execute('UPDATE people SET interests=? WHERE id=?', (json.dumps(clean[:30], ensure_ascii=False), user['id']))
        updated = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        if 'name' not in changes:
            first = updated['first_name'] or ''
            surname = updated['last_name'] or ''
            full_name = ' '.join(part for part in (first, surname) if part).strip()
            if full_name and (full_name != updated['name']):
                c.execute('UPDATE people SET name=? WHERE id=?', (full_name, user['id']))
                updated = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        consent_now = changes.get('consent')
        consent_at = updated['consent_accepted_at'] or ''
        if consent_now is True and not consent_at:
            consent_at = datetime.now(timezone.utc).isoformat()
            c.execute('UPDATE people SET consent_accepted_at=? WHERE id=?', (consent_at, user['id']))
        if (consent_now is True or bool(consent_at)) and (updated['name'] or '').strip() and (updated['company'] or '').strip():
            c.execute('UPDATE people SET profile_completed=1 WHERE id=?', (user['id'],))
        if any(k in changes for k in ('bio', 'company', 'position', 'interests', 'category')) and _table_exists(c, 'entity_vectors'):
            c.execute("DELETE FROM entity_vectors WHERE entity_type IN ('person','person_seek','person_offer') AND entity_id=?", (user['id'],))
        updated = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        return own_profile(updated)


@app.patch('/api/v1/me')
@app.patch('/api/v1/me/profile')
def update_own_profile(data: OwnProfilePatch, user=Depends(current)):
    return _apply_own_profile_patch(data, user)


@app.post('/api/v1/me/complete-onboarding')
def complete_onboarding(data: OnboardingComplete, user=Depends(current)):
    """Complete mandatory attendee onboarding (name, company, consent) (BT-I-012)."""
    if not data.consent:
        fail(422, 'Consent acceptance is required to complete onboarding')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM people WHERE id=? AND active=1 AND deleted=0', (user['id'],)).fetchone()
        if not row:
            fail(404, 'Participant not found')
        first = (data.firstName if data.firstName is not None else row['first_name'] or '').strip()
        surname = (data.surname if data.surname is not None else row['last_name'] or '').strip()
        patronymic = (data.patronymic if data.patronymic is not None else row['patronymic'] or '').strip()
        resolved_name = (data.name or '').strip() or ' '.join(p for p in (first, surname) if p).strip() or (row['name'] or '').strip()
        resolved_company = (data.company or '').strip()
        if not resolved_name or not resolved_company:
            fail(422, 'Name and company are required to complete onboarding')
        now_iso = datetime.now(timezone.utc).isoformat()
        c.execute(
            'UPDATE people SET name=?, first_name=?, last_name=?, patronymic=?, company=?, '
            'profile_completed=1, consent_accepted_at=? WHERE id=?',
            (resolved_name[:160], first[:100], surname[:100], patronymic[:100], resolved_company[:200], now_iso, user['id']),
        )
        if data.position is not None:
            c.execute('UPDATE people SET position=? WHERE id=?', (data.position.strip()[:200], user['id']))
        if data.bio is not None:
            c.execute('UPDATE people SET bio=? WHERE id=?', (data.bio.strip()[:4000], user['id']))
        if data.category is not None:
            c.execute('UPDATE people SET category=? WHERE id=?', (data.category.strip()[:120], user['id']))
        if data.interests is not None:
            clean = []
            for item in data.interests:
                val = str(item).strip()
                if val and val not in clean:
                    clean.append(val[:80])
            c.execute('UPDATE people SET interests=? WHERE id=?', (json.dumps(clean[:30], ensure_ascii=False), user['id']))
        updated = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        return own_profile(updated)


def _table_exists(c, table_name: str) -> bool:
    return bool(c.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (table_name,)).fetchone())


def _publish_meeting_events(events: list[tuple[str, str, str, str, str]]) -> None:
    """Publish SSE 'meeting' events to both participants after commit (P1-09)."""
    for mid, owner_id, person_id, status, action in events:
        publish_users([owner_id, person_id], 'meeting', {
            'meeting_id': mid,
            'status': status,
            'action': action,
        })


def _cancel_meetings_for_person(c, person_id: str, cancel_reason: str) -> list[tuple[str, str, str, str, str]]:
    """Atomically cancel all pending, ongoing, and future accepted meetings involving person_id (BT-I-008, P2-05)."""
    now_utc = datetime.now(timezone.utc)
    cancelled: list[tuple[str, str, str, str, str]] = []
    rows = c.execute(
        "SELECT id, owner_id, person_id, starts_at, status, title FROM meetings "
        "WHERE status IN ('pending','accepted') AND (owner_id=? OR person_id=?)",
        (person_id, person_id),
    ).fetchall()
    for row in rows:
        should_cancel = row['status'] == 'pending'
        if not should_cancel and row['status'] == 'accepted':
            try:
                starts = datetime.fromisoformat(row['starts_at']).astimezone(timezone.utc)
                should_cancel = (starts + timedelta(minutes=30)) > now_utc
            except Exception:
                should_cancel = True
        if should_cancel:
            c.execute(
                "UPDATE meetings SET status='cancelled', reason=?, cancel_reason=? WHERE id=?",
                ('Встреча отменена', cancel_reason, row['id']),
            )
            cancelled.append((row['id'], row['owner_id'], row['person_id'], 'cancelled', 'cancelled'))
    return cancelled


def _cancel_meetings_between(c, person_a: str, person_b: str, cancel_reason: str) -> list[tuple[str, str, str, str, str]]:
    """Atomically cancel all pending, ongoing, and future accepted meetings between person_a and person_b (BT-I-008, P2-05)."""
    now_utc = datetime.now(timezone.utc)
    cancelled: list[tuple[str, str, str, str, str]] = []
    rows = c.execute(
        "SELECT id, owner_id, person_id, starts_at, status FROM meetings "
        "WHERE status IN ('pending','accepted') "
        "AND ((owner_id=? AND person_id=?) OR (owner_id=? AND person_id=?))",
        (person_a, person_b, person_b, person_a),
    ).fetchall()
    for row in rows:
        should_cancel = row['status'] == 'pending'
        if not should_cancel and row['status'] == 'accepted':
            try:
                starts = datetime.fromisoformat(row['starts_at']).astimezone(timezone.utc)
                should_cancel = (starts + timedelta(minutes=30)) > now_utc
            except Exception:
                should_cancel = True
        if should_cancel:
            c.execute(
                "UPDATE meetings SET status='cancelled', reason=?, cancel_reason=? WHERE id=?",
                ('Встреча отменена', cancel_reason, row['id']),
            )
            cancelled.append((row['id'], row['owner_id'], row['person_id'], 'cancelled', 'cancelled'))
    return cancelled


def _cleanup_orphan_avatar(avatar_url: str | None) -> None:
    if not avatar_url or not avatar_url.startswith('/media/avatars/'):
        return
    try:
        path = avatar_path(avatar_url)
        canonical_url = '/media/avatars/' + path.name
        urls = (canonical_url,) if canonical_url == avatar_url else (avatar_url, canonical_url)
        marks = ','.join('?' for _ in urls)
        with db() as c:
            still_used = (
                c.execute(f'SELECT 1 FROM people WHERE avatar_url IN ({marks}) LIMIT 1', urls).fetchone()
                or c.execute(f'SELECT 1 FROM groups WHERE avatar_url IN ({marks}) LIMIT 1', urls).fetchone()
            )
        if not still_used and path.parent == AVATAR_DIR:
            path.unlink(missing_ok=True)
            aliases_dir = AVATAR_DIR / 'aliases'
            if aliases_dir.is_dir():
                for alias_file in aliases_dir.glob('*.alias'):
                    try:
                        if not alias_file.is_symlink() and alias_file.read_text(encoding='ascii').strip() == path.name:
                            alias_file.unlink(missing_ok=True)
                    except Exception:
                        pass
    except Exception:
        pass


def scrub_deleted_account(
    c,
    person_id: str,
    *,
    pending_media_paths: list[Path] | None = None,
    extra_orphan_avatars: list[str] | None = None,
    cancelled_meetings: list[tuple[str, str, str, str, str]] | None = None,
) -> str | None:
    """Atomically anonymize all PII, revoke sessions/derived data, and cancel meetings on deletion (BT-I-008)."""
    existing = c.execute('SELECT avatar_url, recovery_email FROM people WHERE id=?', (person_id,)).fetchone()
    old_avatar = existing['avatar_url'] if existing else ''
    old_email = (existing['recovery_email'] or '').strip().lower() if existing else ''
    now_iso = datetime.now(timezone.utc).isoformat()
    c.execute(
        "UPDATE people SET "
        "name='Удалённый участник', first_name='', last_name='', patronymic='', "
        "bio='', company='', position='', phone='', recovery_email='', category='', "
        "interests='[]', avatar_url='', active=0, deleted=1, last_seen=0, "
        "code_hash=NULL, code_key=NULL, access_code_cipher='', "
        "password_hash='', password_changed_at='', "
        "email_verified=0, profile_completed=0, consent_accepted_at='' "
        "WHERE id=?",
        (person_id,),
    )
    c.execute(
        "UPDATE mail_outbox SET status=CASE WHEN status IN ('queued','sending') THEN 'cancelled' ELSE status END, "
        "recipient='', payload='', last_error='' WHERE person_id=?",
        (person_id,),
    )
    c.execute('DELETE FROM mail_subscriptions WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM tokens WHERE person_id=?', (person_id,))
    _revoke_auth_codes(c, person_id)
    if old_email:
        c.execute('DELETE FROM auth_lockouts WHERE key=?', ('pw:' + old_email,))
        c.execute('DELETE FROM otp_send_log WHERE lower(email)=?', (old_email,))
        c.execute('DELETE FROM recovery_requests WHERE lower(contact)=?', (old_email,))
    pending_img_ids = [
        r['id'] for r in c.execute(
            'SELECT id FROM chat_images WHERE uploader_id=? AND message_id IS NULL',
            (person_id,),
        ).fetchall()
    ]
    pending_file_ids = [
        r['id'] for r in c.execute(
            'SELECT id FROM chat_files WHERE uploader_id=? AND message_id IS NULL',
            (person_id,),
        ).fetchall()
    ]
    c.execute('DELETE FROM chat_images WHERE uploader_id=? AND message_id IS NULL', (person_id,))
    c.execute('DELETE FROM chat_files WHERE uploader_id=? AND message_id IS NULL', (person_id,))
    pending_paths = [CHAT_IMAGE_DIR / (img_id + '.jpg') for img_id in pending_img_ids] + [
        CHAT_FILE_DIR / fid for fid in pending_file_ids
    ]
    if pending_media_paths is not None:
        pending_media_paths.extend(pending_paths)
    else:
        for p in pending_paths:
            p.unlink(missing_ok=True)
    c.execute('DELETE FROM chat_states WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM blocks WHERE blocker_id=? OR blocked_id=?', (person_id, person_id))
    c.execute('DELETE FROM muted_people WHERE person_id=? OR target_id=?', (person_id, person_id))
    c.execute('DELETE FROM hidden_recommendations WHERE person_id=? OR target_id=?', (person_id, person_id))
    c.execute('DELETE FROM schedule_overrides WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM user_availability_slots WHERE user_id=?', (person_id,))
    c.execute('DELETE FROM meeting_availability WHERE person_id=?', (person_id,))
    c.execute('DELETE FROM favorites WHERE person_id=? OR (kind=\'people\' AND item_id=?)', (person_id, person_id))
    c.execute('DELETE FROM notifications WHERE person_id=? OR actor_id=?', (person_id, person_id))
    # Scrub deleted user's denormalized display name from message replies (BT-I-008).
    c.execute(
        "UPDATE messages SET reply_sender='Удалённый участник' "
        "WHERE EXISTS (SELECT 1 FROM messages src WHERE src.id=messages.reply_to_id AND src.chat_id=messages.chat_id AND src.sender_id=?)",
        (person_id,),
    )
    c.execute(
        "UPDATE group_messages SET reply_sender='Удалённый участник' "
        "WHERE EXISTS (SELECT 1 FROM group_messages src WHERE src.id=group_messages.reply_to_id AND src.group_id=group_messages.group_id AND src.sender_id=?)",
        (person_id,),
    )
    # Close open group membership intervals and remove active group memberships cleanly (P3-01: delete empty groups).
    memberships = c.execute('SELECT group_id, role, last_read, cleared_before FROM group_members WHERE person_id=?', (person_id,)).fetchall()
    for mem in memberships:
        gid = mem['group_id']
        max_id = c.execute('SELECT COALESCE(MAX(id),0) FROM group_messages WHERE group_id=?', (gid,)).fetchone()[0]
        c.execute(
            'UPDATE group_membership_intervals SET left_at=?, left_msg_id=?, last_read=MAX(last_read,?), cleared_before=MAX(cleared_before,?) '
            'WHERE group_id=? AND person_id=? AND left_at IS NULL',
            (now_iso, max_id, int(mem['last_read'] or 0), int(mem['cleared_before'] or 0), gid, person_id),
        )
        cand = c.execute(
            "SELECT person_id FROM group_members WHERE group_id=? AND person_id!=? "
            "ORDER BY CASE role WHEN 'admin' THEN 0 ELSE 1 END, joined_at, person_id LIMIT 1",
            (gid, person_id),
        ).fetchone()
        if not cand:
            grp_avatar = delete_group_completely(c, gid)
            if grp_avatar and extra_orphan_avatars is not None:
                extra_orphan_avatars.append(grp_avatar)
            continue
        if mem['role'] == 'owner':
            c.execute("UPDATE group_members SET role='owner' WHERE group_id=? AND person_id=?", (gid, cand['person_id']))
            c.execute('UPDATE groups SET owner_id=? WHERE id=?', (cand['person_id'], gid))
        c.execute('DELETE FROM group_members WHERE group_id=? AND person_id=?', (gid, person_id))
    # Clean optional sibling router derived data tables if present.
    if _table_exists(c, 'user_interest_profiles'):
        c.execute('DELETE FROM user_interest_profiles WHERE person_id=?', (person_id,))
    if _table_exists(c, 'recsys_feedback'):
        c.execute('DELETE FROM recsys_feedback WHERE person_id=? OR target_id=?', (person_id, person_id))
    if _table_exists(c, 'entity_vectors'):
        c.execute("DELETE FROM entity_vectors WHERE entity_type IN ('person','person_seek','person_offer') AND entity_id=?", (person_id,))
    if _table_exists(c, 'qr_contact_exchanges'):
        c.execute('DELETE FROM qr_contact_exchanges WHERE scanner_id=? OR target_id=?', (person_id, person_id))
    if _table_exists(c, 'meeting_checkins'):
        c.execute('DELETE FROM meeting_checkins WHERE person_id=?', (person_id,))
    if _table_exists(c, 'session_qa'):
        c.execute("UPDATE session_qa SET author_name='Удалённый участник' WHERE person_id=?", (person_id,))
    if _table_exists(c, 'partner_bookmarks'):
        c.execute('DELETE FROM partner_bookmarks WHERE person_id=?', (person_id,))
    if _table_exists(c, 'partner_slot_bookings'):
        c.execute("UPDATE partner_slot_bookings SET status='cancelled' WHERE person_id=? AND status='confirmed'", (person_id,))
    # Cancel all pending, ongoing, and future accepted meetings, releasing tables and slots.
    cancelled = _cancel_meetings_for_person(c, person_id, 'account_deleted')
    if cancelled_meetings is not None:
        cancelled_meetings.extend(cancelled)
    return old_avatar or None


def settings_person(row):
    return {**profile(row), 'category': row['category'] or '', 'interests': own_interests(row)}


def minimal_settings_person(row, *, masked_name: bool = False):
    return {
        'id': row['id'],
        'name': 'Участник' if masked_name else (row['name'] or 'Участник'),
        'role': row['role'] or 'attendee',
        'bio': '',
        'company': '',
        'position': '',
        'avatar_url': '',
        'category': '',
        'interests': [],
    }


def _row_visible_in_directory(row) -> bool:
    if not row['active'] or row['deleted']:
        return False
    if row['id'] in ('admin', VIEWER_ID) or row['role'] in ('admin', 'viewer'):
        return False
    if not (row['name'] or '').strip():
        return False
    if onboarding_gate_enabled() and row['role'] != 'organizer':
        return bool(row['email_verified'] and row['profile_completed'])
    return True


@app.get('/api/v1/blocks')
def get_blocks(user=Depends(require_onboarded_user)):
    with db() as c:
        rows = c.execute(
            "SELECT p.* FROM blocks b JOIN people p ON p.id=b.blocked_id "
            "WHERE b.blocker_id=? AND p.active=1 AND p.deleted=0 "
            "AND p.id NOT IN ('admin','admin_viewer') AND p.role NOT IN ('admin','viewer') "
            "ORDER BY b.created_at DESC",
            (user['id'],),
        ).fetchall()
        items = []
        for r in rows:
            reverse_blocked = bool(c.execute(
                'SELECT 1 FROM blocks WHERE blocker_id=? AND blocked_id=?',
                (r['id'], user['id']),
            ).fetchone())
            items.append(minimal_settings_person(r, masked_name=reverse_blocked or not _row_visible_in_directory(r)))
        return {'items': items}


@app.post('/api/v1/blocks/{person_id}', status_code=201)
def block_person(person_id: str, user=Depends(require_onboarded_user)):
    if person_id == user['id']:
        fail(422, 'Cannot block yourself')
    if person_id in ('admin', VIEWER_ID):
        fail(404, 'Participant not found')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if c.execute('SELECT 1 FROM blocks WHERE blocker_id=? AND blocked_id=?', (person_id, user['id'])).fetchone():
            fail(404, 'Participant not found')
        if not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO blocks(blocker_id,blocked_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
        c.execute(
            "DELETE FROM favorites WHERE kind='people' AND ((person_id=? AND item_id=?) OR (person_id=? AND item_id=?))",
            (user['id'], person_id, person_id, user['id']),
        )
        c.execute(
            'UPDATE notifications SET read=1 WHERE (person_id=? AND actor_id=?) OR (person_id=? AND actor_id=?)',
            (user['id'], person_id, person_id, user['id']),
        )
        # Cancel all pending, ongoing, and future accepted meetings between blocker and target, freeing tables & slots (BT-I-008).
        cancelled_meetings = _cancel_meetings_between(c, user['id'], person_id, 'user_blocked')
    _publish_meeting_events(cancelled_meetings)
    return {'ok': True}


@app.delete('/api/v1/blocks/{person_id}')
def unblock_person(person_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('DELETE FROM blocks WHERE blocker_id=? AND blocked_id=?', (user['id'], person_id))
    return {'ok': True}


@app.get('/api/v1/me/hidden-recommendations')
def get_hidden_recommendations(user=Depends(require_onboarded_user)):
    with db() as c:
        rows = c.execute(
            "SELECT p.* FROM hidden_recommendations h JOIN people p ON p.id=h.target_id "
            "WHERE h.person_id=? AND p.active=1 AND p.deleted=0 "
            "AND p.id NOT IN ('admin','admin_viewer') AND p.role NOT IN ('admin','viewer') "
            "ORDER BY h.created_at DESC",
            (user['id'],),
        ).fetchall()
        items = []
        for r in rows:
            if blocked_pair(c, user['id'], r['id']) or not _row_visible_in_directory(r):
                items.append(minimal_settings_person(r, masked_name=True))
            else:
                items.append(settings_person(r))
        return {'items': items}


@app.post('/api/v1/me/hidden-recommendations/{person_id}', status_code=201)
def hide_recommendation(person_id: str, user=Depends(require_onboarded_user)):
    if person_id == user['id']:
        fail(422, 'Cannot hide yourself')
    if person_id in ('admin', VIEWER_ID):
        fail(404, 'Participant not found')
    with db() as c:
        if blocked_pair(c, user['id'], person_id):
            fail(404, 'Participant not found')
        if not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO hidden_recommendations(person_id,target_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


@app.delete('/api/v1/me/hidden-recommendations/{person_id}')
def restore_recommendation(person_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('DELETE FROM hidden_recommendations WHERE person_id=? AND target_id=?', (user['id'], person_id))
        if _table_exists(c, 'recsys_feedback'):
            c.execute(
                "DELETE FROM recsys_feedback WHERE person_id=? AND target_id=? AND target_kind='person' AND action='hide'",
                (user['id'], person_id),
            )
    return {'ok': True}


class ReportCreate(Model):
    target_type: Literal['person', 'message', 'group', 'group_message']
    target_id: str = Field(min_length=1, max_length=100)
    reason: str = Field(min_length=1, max_length=100)
    comment: str = Field(default='', max_length=2000)
    chat_id: str | None = Field(default=None, max_length=100)
    group_id: str | None = Field(default=None, max_length=100)


@app.post('/api/v1/reports', status_code=201)
def create_report(data: ReportCreate, request: Request, user=Depends(require_onboarded_user)):
    rate_limit(request, 'report:' + user['id'], 30, 600)
    target_user_id = ''
    stored_target_type = data.target_type
    with db() as c:
        if data.target_type == 'person':
            if data.target_id in ('admin', VIEWER_ID):
                fail(404, 'Participant not found')
            target = c.execute(
                "SELECT id FROM people WHERE id=? AND active=1 AND deleted=0 AND role NOT IN ('admin','viewer')",
                (data.target_id,),
            ).fetchone()
            if not target or target['id'] == user['id']:
                fail(404, 'Participant not found')
            target_user_id = target['id']
        elif data.target_type == 'group':
            target = c.execute(
                'SELECT g.owner_id FROM groups g JOIN group_members gm ON gm.group_id=g.id AND gm.person_id=? WHERE g.id=?',
                (user['id'], data.target_id),
            ).fetchone()
            if not target:
                fail(404, 'Group not found')
            target_user_id = target['owner_id']
        elif data.target_type in ('message', 'group_message'):
            try:
                msg_id = int(data.target_id)
            except (TypeError, ValueError):
                fail(404, 'Message not found')
            scoped_group_id = (data.group_id or '').strip() or (
                (data.chat_id or '').strip() if (data.chat_id or '').strip().startswith('grp_') else ''
            )
            scoped_chat_id = (data.chat_id or '').strip() if (data.chat_id or '').strip() and not (data.chat_id or '').strip().startswith('grp_') else ''
            want_group = data.target_type == 'group_message' or bool(scoped_group_id)
            want_direct = data.target_type == 'message' and bool(scoped_chat_id) and not want_group
            dm_target = None
            grp_target = None
            if not want_group:
                if want_direct:
                    dm_target = c.execute(
                        'SELECT m.sender_id FROM messages m JOIN chats ch ON ch.id=m.chat_id '
                        'WHERE m.id=? AND m.chat_id=? AND (ch.a=? OR ch.b=?)',
                        (msg_id, scoped_chat_id, user['id'], user['id']),
                    ).fetchone()
                else:
                    dm_target = c.execute(
                        'SELECT m.sender_id FROM messages m JOIN chats ch ON ch.id=m.chat_id '
                        'WHERE m.id=? AND (ch.a=? OR ch.b=?)',
                        (msg_id, user['id'], user['id']),
                    ).fetchone()
            if not want_direct:
                if scoped_group_id:
                    gmsg = c.execute(
                        'SELECT id, group_id, sender_id, created_at, kind FROM group_messages WHERE id=? AND group_id=?',
                        (msg_id, scoped_group_id),
                    ).fetchone()
                else:
                    gmsg = c.execute(
                        'SELECT id, group_id, sender_id, created_at, kind FROM group_messages WHERE id=?',
                        (msg_id,),
                    ).fetchone()
                if gmsg and can_access_group_message(c, gmsg['group_id'], user['id'], gmsg['id'], gmsg['created_at']):
                    grp_target = gmsg
            # Disambiguate cross-table ID collisions instead of accusing the wrong sender (P1-08).
            if not want_group and not want_direct and dm_target and grp_target:
                fail(422, 'Ambiguous message target: specify target_type="group_message" or provide chat_id')
            if want_group:
                target = grp_target
                stored_target_type = 'group_message'
            elif want_direct:
                target = dm_target
                stored_target_type = 'message'
            elif grp_target and not dm_target:
                target = grp_target
                stored_target_type = 'group_message'
            else:
                target = dm_target
                stored_target_type = 'message'
            if not target:
                fail(404, 'Message not found')
            if 'kind' in target.keys() and target['kind'] == 'system':
                fail(422, 'System messages cannot be reported')
            if target['sender_id'] == user['id']:
                fail(422, 'Cannot report your own message')
            target_user_id = target['sender_id']
        else:
            fail(422, 'Unsupported report target')
        c.execute(
            'INSERT INTO reports(id,reporter_id,target_type,target_id,target_user_id,reason,comment,created_at) '
            'VALUES(?,?,?,?,?,?,?,?)',
            (secrets.token_hex(16), user['id'], stored_target_type, data.target_id, target_user_id,
             data.reason.strip()[:100], data.comment.strip()[:2000], datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


def session_payload(row, current_hash):
    created = row['created'] or row['last_seen'] or 0
    return {
        'id': row['id'] or row['hash'][:16],
        'device': row['device'] or 'Android',
        'created_at': datetime.fromtimestamp(created, timezone.utc).isoformat() if created else '',
        'current': row['hash'] == current_hash,
    }


def request_api_hash(request):
    auth = request.headers.get('authorization', '')
    return digest(auth[7:]) if auth.startswith('Bearer ') else ''


@app.get('/api/v1/me/sessions')
def get_sessions(request: Request, user=Depends(current)):
    current_hash = request_api_hash(request)
    with db() as c:
        rows = c.execute(
            "SELECT * FROM tokens WHERE person_id=? AND kind='api' AND expires>? ORDER BY COALESCE(created,last_seen,0) DESC",
            (user['id'], time.time()),
        ).fetchall()
    return {'items': [session_payload(r, current_hash) for r in rows]}


@app.delete('/api/v1/me/sessions/{session_id}')
def revoke_session(session_id: str, request: Request, user=Depends(current)):
    current_hash = request_api_hash(request)
    revoked_hash = ''
    with db() as c:
        row = c.execute(
            "SELECT * FROM tokens WHERE person_id=? AND kind='api' AND (id=? OR substr(hash,1,16)=?)",
            (user['id'], session_id, session_id),
        ).fetchone()
        if not row:
            fail(404, 'Session not found')
        if row['hash'] == current_hash:
            fail(422, 'Current session cannot be ended separately')
        revoked_hash = row['hash']
        c.execute('DELETE FROM tokens WHERE hash=?', (revoked_hash,))
    sse_evict_token(user['id'], revoked_hash)
    return {'ok': True}


@app.post('/api/v1/me/sessions/revoke-others')
def revoke_other_sessions(request: Request, user=Depends(current)):
    current_hash = request_api_hash(request)
    with db() as c:
        c.execute("DELETE FROM tokens WHERE person_id=? AND kind='api' AND hash!=?", (user['id'], current_hash))
    sse_evict_user_sessions(user['id'], keep_token_hash=current_hash or None)
    return {'ok': True}


def deliver_delete_code(recipient, code):
    host, port, sender, security, user, password = smtp_settings()
    message = EmailMessage()
    message['From'] = sender
    message['To'] = recovery_address(recipient)
    message['Subject'] = 'SBS account deletion code'
    message.set_content('Your SBS account deletion code is: ' + code + '\nIt expires in 10 minutes. Do not share this code.')
    context = ssl.create_default_context()
    transport = smtplib.SMTP_SSL if security == 'ssl' else smtplib.SMTP
    kwargs = {'timeout': 10}
    if security == 'ssl':
        kwargs['context'] = context
    with transport(host, port, **kwargs) as smtp:
        if security == 'starttls':
            smtp.ehlo()
            smtp.starttls(context=context)
            smtp.ehlo()
        if user:
            smtp.login(user, password)
        if smtp.send_message(message):
            raise RuntimeError('Delivery refused')


@app.post('/api/v1/me/delete-request')
def request_delete_account(request: Request, user=Depends(current)):
    rate_limit(request, 'delete-request:' + user['id'], 5, 600)
    with db() as c:
        row = c.execute('SELECT recovery_email FROM people WHERE id=?', (user['id'],)).fetchone()
    email = row['recovery_email'] if row else ''
    if not email:
        fail(503, 'Code delivery unavailable')
    normalized_email = email.strip().lower()
    demo_mail = demo_mail_allowed()
    if not demo_mail:
        smtp_settings()
    otp_slot_id = reserve_otp_send_slot(normalized_email, 'account_delete')
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_delete_code(email, code)
        except Exception:
            release_otp_send_slot(otp_slot_id)
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute(
            'INSERT INTO delete_codes(person_id,code_hash,expires,attempts,recipient) VALUES(?,?,?,0,?) '
            'ON CONFLICT(person_id) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0,recipient=excluded.recipient',
            (user['id'], credential_key(user['id'] + ':' + code), time.time() + 600, normalized_email),
        )
    result = {'status': 'success', 'contact': masked_contact(email)}
    if demo_mail:
        result['demo_code'] = code
    return result


class DeleteConfirm(Model):
    code: str = Field(pattern=r'^[0-9]{6}$')


@app.post('/api/v1/me/delete-confirm')
def confirm_delete_account(data: DeleteConfirm, user=Depends(current)):
    uid = user['id']
    error = None
    old_avatar = None
    extra_avatars: list[str] = []
    cancelled_meetings: list[tuple[str, str, str, str, str]] = []
    pending_media: list[Path] = []
    deleted_ok = False
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        person_row = c.execute('SELECT recovery_email, active, deleted FROM people WHERE id=?', (uid,)).fetchone()
        row = c.execute('SELECT * FROM delete_codes WHERE person_id=?', (uid,)).fetchone()
        stored_recipient = (row['recipient'] or '').strip().lower() if row and 'recipient' in row.keys() else ''
        current_email = (person_row['recovery_email'] or '').strip().lower() if person_row else ''
        if (
            not person_row
            or not person_row['active']
            or person_row['deleted']
            or not row
            or row['expires'] <= time.time()
            or not stored_recipient
            or stored_recipient != current_email
        ):
            error = (400, 'Invalid or expired code')
        elif row['attempts'] >= 5:
            error = (429, 'Too many attempts')
        else:
            c.execute('UPDATE delete_codes SET attempts=attempts+1 WHERE person_id=?', (uid,))
            if not hmac.compare_digest(row['code_hash'], credential_key(uid + ':' + data.code)):
                error = (400, 'Invalid or expired code')
            else:
                old_avatar = scrub_deleted_account(
                    c, uid,
                    pending_media_paths=pending_media,
                    extra_orphan_avatars=extra_avatars,
                    cancelled_meetings=cancelled_meetings,
                )
                deleted_ok = True
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
    if deleted_ok:
        _cleanup_orphan_avatar(old_avatar)
        for av in extra_avatars:
            _cleanup_orphan_avatar(av)
        for p in pending_media:
            p.unlink(missing_ok=True)
        sse_evict_user_sessions(uid)
        _publish_meeting_events(cancelled_meetings)
    return {'ok': True}


@app.patch('/api/v1/profile')
def update_profile(data: ProfilePatch, user=Depends(current)):
    changes = data.model_dump(exclude_none=True)
    with db() as c:
        for key,value in changes.items():
            c.execute(f'UPDATE people SET {key}=? WHERE id=?', (value,user['id']))
        if any(k in changes for k in ('bio', 'company', 'position')) and _table_exists(c, 'entity_vectors'):
            c.execute("DELETE FROM entity_vectors WHERE entity_type IN ('person','person_seek','person_offer') AND entity_id=?", (user['id'],))
        return profile(c.execute('SELECT * FROM people WHERE id=?',(user['id'],)).fetchone())


def content(c,kind):
    return [json.loads(r['data']) for r in c.execute('SELECT data FROM content WHERE kind=? ORDER BY id',(kind,))]


_EPOCH_UTC = datetime(1970, 1, 1, tzinfo=timezone.utc)
PUBLISHED_POST_LABELS = ('PUBLISHED', 'ADAPTED2027', 'ARCHIVE2026')


def _parse_post_ts_us(value: str | None) -> int:
    raw = str(value or '').strip()
    if not raw:
        return -1
    try:
        normalized = raw.replace('Z', '+00:00')
        if ' ' in normalized and 'T' not in normalized:
            normalized = normalized.replace(' ', 'T', 1)
        dt = datetime.fromisoformat(normalized)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        delta = dt.astimezone(timezone.utc) - _EPOCH_UTC
        return (delta.days * 86400 + delta.seconds) * 1_000_000 + delta.microseconds
    except ValueError:
        return -1


def _post_sort_key(item: dict) -> tuple:
    pub_raw = str(item.get('published_at') or '').strip()
    has_pub = 1 if pub_raw else 0
    pub_ts = _parse_post_ts_us(pub_raw)
    date_raw = str(item.get('date') or '').strip()
    date_ts = _parse_post_ts_us(date_raw)
    created_raw = str(item.get('created_at') or '').strip()
    created_ts = _parse_post_ts_us(created_raw)
    is_published = 1 if item.get('label') == 'PUBLISHED' else 0
    return (
        has_pub,
        pub_ts,
        pub_raw,
        is_published,
        date_ts,
        date_raw,
        created_ts,
        created_raw,
        str(item.get('id') or ''),
    )


def published_posts(c) -> list[dict]:
    """Return visible posts ordered strictly newest-published-first across all clients."""
    items = [item for item in content(c, 'posts') if item.get('label') in PUBLISHED_POST_LABELS]
    items.sort(key=_post_sort_key, reverse=True)
    return items


@app.get('/api/v1/bootstrap')
def bootstrap(response: Response, user=Depends(current)):
    response.headers['Cache-Control'] = 'no-store'
    with db() as c:
        sessions = public_sessions(c, user['id'])
        result = {'sessions': sessions}
        result['posts'] = published_posts(c)
        result['partners'] = _bootstrap_partners(c)
        allow_directory = True
        if onboarding_gate_enabled() and user.get('role') not in ('admin', 'organizer'):
            me_row = c.execute('SELECT email_verified, profile_completed FROM people WHERE id=?', (user['id'],)).fetchone()
            if not me_row or not me_row['email_verified'] or not me_row['profile_completed']:
                allow_directory = False
        if allow_directory:
            hidden_blocks = {r['blocker_id'] if r['blocked_id'] == user['id'] else r['blocked_id'] for r in c.execute('SELECT blocker_id,blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?', (user['id'], user['id']))}
            people_rows = [r for r in c.execute(f"SELECT * FROM people WHERE {_directory_visibility_sql()} ORDER BY name") if r['id'] not in hidden_blocks]
            result['people'] = [public_person(r, user['id'], c) for r in people_rows]
            result['people'].extend(_published_speakers(c))
        else:
            result['people'] = []
        return result


_GROUP_INTERVAL_SQL = (
    'EXISTS (SELECT 1 FROM group_membership_intervals gmi '
    'WHERE gmi.group_id=gm.group_id AND gmi.person_id=? '
    'AND gm.id>=gmi.joined_msg_id AND (gmi.left_msg_id IS NULL OR gm.id<=gmi.left_msg_id))'
)


def group_cleared_before(c, group_id: str, person_id: str, member=None) -> int:
    """Return effective cleared_before watermark for active OR former group members (P1-10)."""
    if member is not None:
        return int(member['cleared_before'] or 0)
    row = c.execute(
        'SELECT COALESCE(MAX(cleared_before), 0) AS cb FROM group_membership_intervals WHERE group_id=? AND person_id=?',
        (group_id, person_id),
    ).fetchone()
    return int(row['cb'] or 0) if row else 0


def can_access_group_message(c, group_id: str, person_id: str, msg_id: int | None, msg_created_at: str = '') -> bool:
    """Single centralized membership-interval + cleared_before check for group messages & attachments (BT-I-003, P1-10)."""
    if msg_id is None:
        return False
    member = c.execute(
        'SELECT cleared_before FROM group_members WHERE group_id=? AND person_id=?',
        (group_id, person_id),
    ).fetchone()
    if int(msg_id) <= group_cleared_before(c, group_id, person_id, member):
        return False
    row = c.execute(
        'SELECT 1 FROM group_membership_intervals '
        'WHERE group_id=? AND person_id=? '
        'AND ? >= joined_msg_id AND (left_msg_id IS NULL OR ? <= left_msg_id) '
        'LIMIT 1',
        (group_id, person_id, int(msg_id), int(msg_id)),
    ).fetchone()
    return bool(row)


def open_group_interval(c, group_id: str, person_id: str, now_iso: str) -> None:
    """Open a new membership interval starting strictly after all existing group messages (BT-I-003)."""
    max_id = c.execute('SELECT COALESCE(MAX(id),0) FROM group_messages WHERE group_id=?', (group_id,)).fetchone()[0]
    joined_msg_id = 0 if int(max_id) == 0 else int(max_id) + 1
    c.execute(
        'INSERT INTO group_membership_intervals(group_id,person_id,joined_at,left_at,joined_msg_id,left_msg_id) '
        'VALUES(?,?,?,NULL,?,NULL)',
        (group_id, person_id, now_iso, joined_msg_id),
    )


def close_group_interval(c, group_id: str, person_id: str, now_iso: str, *, last_read: int = 0, cleared_before: int = 0) -> None:
    """Close the active membership interval on leave/removal without deleting historical intervals (BT-I-003)."""
    max_id = c.execute('SELECT COALESCE(MAX(id),0) FROM group_messages WHERE group_id=?', (group_id,)).fetchone()[0]
    c.execute(
        'UPDATE group_membership_intervals SET left_at=?, left_msg_id=?, last_read=MAX(last_read,?), cleared_before=MAX(cleared_before,?) '
        'WHERE group_id=? AND person_id=? AND left_at IS NULL',
        (now_iso, int(max_id), int(last_read or 0), int(cleared_before or 0), group_id, person_id),
    )


def require_chat(c, chat_id, user):
    row = c.execute('SELECT * FROM chats WHERE id=? AND (a=? OR b=?)',(chat_id,user['id'],user['id'])).fetchone()
    if not row:
        fail()
    return row


def chat_view(c,row,user):
    other = row['b'] if row['a']==user['id'] else row['a']
    person = c.execute('SELECT name,avatar_url,deleted,active FROM people WHERE id=?',(other,)).fetchone()
    peer_deleted = (not person) or bool(person['deleted'])
    peer_title = 'Удалённый участник' if peer_deleted else person['name']
    peer_avatar = '' if peer_deleted else (person['avatar_url'] or '')
    state = c.execute('SELECT * FROM chat_states WHERE chat_id=? AND person_id=?',(row['id'],user['id'])).fetchone()
    cleared = int(state['cleared_before'] or 0) if state and 'cleared_before' in state.keys() else 0
    read = int(state['last_read'] or 0) if state else 0
    last = c.execute(
        'SELECT id,text,created_at,attachment_id,attachment_name,attachment_mime,attachments FROM messages '
        'WHERE chat_id=? AND id>? ORDER BY id DESC LIMIT 1',
        (row['id'], cleared),
    ).fetchone()
    if peer_deleted:
        unread = 0
    else:
        unread = c.execute(
            'SELECT COUNT(*) FROM messages WHERE chat_id=? AND sender_id!=? AND id>? AND id>?',
            (row['id'], user['id'], read, cleared),
        ).fetchone()[0]
    return {
        'id': row['id'], 'kind': 'direct', 'person_id': other, 'group_id': '', 'member_count': 2,
        'last_sender_name': '', 'title': peer_title, 'avatar_url': peer_avatar,
        'last_message': group_preview(last) if last else '',
        'updated_at': last['created_at'] if last else None,
        'last_message_id': last['id'] if last else 0, 'unread': unread,
        'hidden': bool(state and state['hidden']), 'muted': bool(state and state['muted']),
        'online': False if peer_deleted else presence_online(c, other),
        'read_only': bool(peer_deleted or not person['active']),
    }


def require_conversation(c, conversation_id, user, *, allow_former_group: bool = False):
    chat = c.execute('SELECT * FROM chats WHERE id=? AND (a=? OR b=?)', (conversation_id, user['id'], user['id'])).fetchone()
    if chat:
        peer_id = chat['b'] if chat['a'] == user['id'] else chat['a']
        if blocked_pair(c, user['id'], peer_id):
            fail(403, 'User is blocked')
        return 'direct', chat, None
    group = c.execute('SELECT * FROM groups WHERE id=?', (conversation_id,)).fetchone()
    if group:
        member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (conversation_id, user['id'])).fetchone()
        if member:
            return 'group', group, member
        has_history = c.execute(
            'SELECT 1 FROM group_membership_intervals WHERE group_id=? AND person_id=? LIMIT 1',
            (conversation_id, user['id']),
        ).fetchone()
        if has_history:
            if allow_former_group:
                return 'group', group, None
            fail(403, 'Former group members have read-only access to past messages')
    fail()


class TypingState(Model):
    typing: bool = False


@app.post('/api/v1/chats/{chat_id}/typing')
def update_typing(chat_id: str, data: TypingState, user=Depends(require_onboarded_user)):
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            recipients = [
                r['person_id']
                for r in c.execute('SELECT person_id FROM group_members WHERE group_id=? AND person_id!=?', (chat_id, user['id']))
                if not blocked_pair(c, user['id'], r['person_id'])
            ]
        else:
            peer_id = row['b'] if row['a'] == user['id'] else row['a']
            peer_status = c.execute('SELECT active, deleted FROM people WHERE id=?', (peer_id,)).fetchone()
            if not peer_status or peer_status['deleted'] or not peer_status['active']:
                fail(403, 'Recipient account is inactive or deleted')
            if blocked_pair(c, user['id'], peer_id):
                fail(403, 'User is blocked')
            recipients = [peer_id]
    set_typing_state(chat_id, user['id'], data.typing)
    publish_users(recipients, 'typing', {'chat_id': chat_id, 'person_id': user['id'], 'typing': data.typing})
    return {'ok': True, 'typing': data.typing}


@app.get('/api/v1/chats/{chat_id}/activity')
def chat_activity(chat_id: str, user=Depends(require_onboarded_user)):
    now = time.time()
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            typing_ids = [pid for pid in typing_person_ids(chat_id, user['id']) if not blocked_pair(c, user['id'], pid)]
            people = []
            if typing_ids:
                marks = ','.join('?' for _ in typing_ids)
                for p in c.execute(f'SELECT id,name FROM people WHERE id IN ({marks}) AND active=1 AND deleted=0', typing_ids):
                    people.append({'id': p['id'], 'name': p['name']})
            return {'kind': 'group', 'online': False, 'last_seen': '', 'typing': bool(people), 'typing_users': people}
        peer_id = row['b'] if row['a'] == user['id'] else row['a']
        if blocked_pair(c, user['id'], peer_id):
            fail(403, 'User is blocked')
        peer = c.execute('SELECT last_seen, active, deleted FROM people WHERE id=?', (peer_id,)).fetchone()
        if not peer or peer['deleted'] or not peer['active']:
            return {'kind': 'direct', 'online': False, 'last_seen': '', 'typing': False, 'typing_users': []}
        last_seen = float(peer['last_seen']) if peer['last_seen'] else 0.0
        return {
            'kind': 'direct',
            'online': (_sse_counts.get(peer_id, 0) > 0) or _is_online(last_seen, now),
            'last_seen': datetime.fromtimestamp(last_seen, timezone.utc).isoformat() if last_seen else '',
            'typing': typing_active(chat_id, peer_id),
            'typing_users': [],
        }


def require_group(c, group_id, user):
    group = c.execute('SELECT * FROM groups WHERE id=?', (group_id,)).fetchone()
    member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
    if not group or not member:
        fail()
    return group, member


GROUP_PERMISSION_LEVELS = {
    'edit_info': ('owner', 'admins', 'all'),
    'add_members': ('owner', 'admins', 'all'),
    'remove_members': ('owner', 'admins'),
    'change_roles': ('owner', 'admins'),
}
DEFAULT_GROUP_PERMISSIONS = {
    'edit_info': 'admins',
    'add_members': 'all',
    'remove_members': 'admins',
    'change_roles': 'owner',
}


def group_permissions(group):
    result = dict(DEFAULT_GROUP_PERMISSIONS)
    try:
        raw = json.loads(group['permissions']) if group['permissions'] else {}
    except Exception:
        raw = {}
    if isinstance(raw, dict):
        for key, allowed in GROUP_PERMISSION_LEVELS.items():
            value = raw.get(key)
            if value in allowed:
                result[key] = value
    return result


def can_group(group, member, key):
    if member['role'] == 'owner':
        return True
    if key in ('edit_access', 'delete'):
        return False
    level = group_permissions(group).get(key, 'owner')
    if level == 'all':
        return True
    if level == 'admins':
        return member['role'] in ('owner', 'admin')
    return False


def group_can_map(group, member):
    return {
        'edit_info': can_group(group, member, 'edit_info'),
        'add_members': can_group(group, member, 'add_members'),
        'remove_members': can_group(group, member, 'remove_members'),
        'change_roles': can_group(group, member, 'change_roles'),
        'edit_access': can_group(group, member, 'edit_access'),
        'delete': can_group(group, member, 'delete'),
    }


def actor_verb(c, user_id, feminine, masculine):
    row = c.execute('SELECT name, first_name FROM people WHERE id=?', (user_id,)).fetchone()
    first = ((row['first_name'] if row else '') or (row['name'] if row else '') or '').strip().split(' ')[0].lower() if row else ''
    return feminine if first.endswith(('а', 'я')) else masculine


def add_group_system_message(c, group_id, actor_id, text, created_at=None):
    cursor = c.execute(
        "INSERT INTO group_messages(group_id,sender_id,text,created_at,attachments,kind) VALUES(?,?,?,?,'[]','system')",
        (group_id, actor_id, enc_message_body(text), created_at or datetime.now().astimezone().isoformat()),
    )
    return cursor.lastrowid


def group_members_with_reads(c, group_id):
    return c.execute(
        "SELECT gm.person_id, gm.role, gm.last_read, "
        "CASE WHEN p.deleted=1 THEN 'Удалённый участник' ELSE p.name END AS name, "
        "CASE WHEN p.deleted=1 THEN '' ELSE p.avatar_url END AS avatar_url "
        "FROM group_members gm JOIN people p ON p.id=gm.person_id WHERE gm.group_id=? "
        "ORDER BY CASE gm.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END, p.name",
        (group_id,),
    ).fetchall()


def group_unread(c, group_id, member):
    return c.execute(
        "SELECT COUNT(*) FROM group_messages gm LEFT JOIN people p ON p.id=gm.sender_id "
        f"WHERE gm.group_id=? AND gm.kind='message' AND gm.sender_id!=? AND COALESCE(p.deleted,0)=0 "
        f"AND gm.id>? AND gm.id>? AND {_GROUP_INTERVAL_SQL}",
        (group_id, member['person_id'], member['last_read'] or 0, member['cleared_before'] or 0, member['person_id']),
    ).fetchone()[0]


def group_preview(row):
    if not row:
        return ''
    text = dec_message_body(row['text']).strip()
    if text:
        return text
    attachments = message_attachments(row)['attachments']
    if not attachments:
        return ''
    first = attachments[0]
    return 'Фото' if str(first.get('mime', '')).startswith('image/') else (first.get('name') or 'Файл')


def group_chat_view(c, group, member, *, person_id: str = ''):
    uid = member['person_id'] if member is not None else person_id
    cleared = group_cleared_before(c, group['id'], uid, member)
    last = c.execute(
        "SELECT gm.*, CASE WHEN p.deleted=1 THEN 'Удалённый участник' ELSE p.name END AS sender_name "
        "FROM group_messages gm LEFT JOIN people p ON p.id=gm.sender_id "
        f"WHERE gm.group_id=? AND gm.id>? AND {_GROUP_INTERVAL_SQL} ORDER BY gm.id DESC LIMIT 1",
        (group['id'], cleared, uid),
    ).fetchone()
    count = c.execute('SELECT COUNT(*) FROM group_members WHERE group_id=?', (group['id'],)).fetchone()[0]
    return {
        'id': group['id'], 'kind': 'group', 'person_id': '', 'group_id': group['id'],
        'member_count': count, 'title': group['title'], 'avatar_url': group['avatar_url'] or '',
        'last_message': group_preview(last), 'last_sender_name': ('' if last and last['kind'] == 'system' else (last['sender_name'] or '')) if last else '',
        'updated_at': last['created_at'] if last else group['created_at'],
        'last_message_id': last['id'] if last else 0,
        'unread': group_unread(c, group['id'], member) if member is not None else 0,
        'hidden': bool(member['hidden']) if member is not None else False,
        'muted': bool(member['muted']) if member is not None else False,
        'online': False,
        'read_only': member is None,
    }


def group_member_intervals_map(c, group_id: str) -> dict[str, list[tuple[int, int | None]]]:
    intervals: dict[str, list[tuple[int, int | None]]] = {}
    for r in c.execute(
        'SELECT person_id, joined_msg_id, left_msg_id FROM group_membership_intervals WHERE group_id=?',
        (group_id,),
    ):
        left_val = int(r['left_msg_id']) if r['left_msg_id'] is not None else None
        intervals.setdefault(r['person_id'], []).append((int(r['joined_msg_id'] or 0), left_val))
    return intervals


def _msg_in_intervals(msg_id: int, intervals: list[tuple[int, int | None]] | None) -> bool:
    if intervals is None:
        return True
    for j_id, l_id in intervals:
        if msg_id >= j_id and (l_id is None or msg_id <= l_id):
            return True
    return False


def group_message_view(row, members, user_id, member_intervals: dict[str, list[tuple[int, int | None]]] | None = None):
    if row['kind'] == 'system':
        return message_view(row, user_id, read=False, read_by=[], read_count=0)
    if row['sender_id'] != user_id:
        return message_view(row, user_id, read=False, read_by=[], read_count=0)
    msg_id = int(row['id'])
    readers = [
        {'id': m['person_id'], 'name': m['name'], 'avatar_url': m['avatar_url'] or ''}
        for m in members
        if m['person_id'] != row['sender_id']
        and (m['last_read'] or 0) >= msg_id
        and _msg_in_intervals(msg_id, member_intervals.get(m['person_id'], []) if member_intervals is not None else None)
    ]
    return message_view(row, user_id, read=bool(readers), read_by=readers, read_count=len(readers))


def group_message_row(c, group_id, message_id):
    return c.execute(
        "SELECT gm.*, "
        "CASE WHEN p.deleted=1 THEN 'Удалённый участник' ELSE p.name END AS sender_name, "
        "CASE WHEN p.deleted=1 THEN '' ELSE p.avatar_url END AS sender_avatar_url "
        "FROM group_messages gm LEFT JOIN people p ON p.id=gm.sender_id WHERE gm.id=? AND gm.group_id=?",
        (message_id, group_id),
    ).fetchone()


def group_info_view(c, group, member):
    members = []
    for row in c.execute(
        "SELECT gm.role, gm.person_id, p.name, p.avatar_url, p.company, p.position, p.category "
        "FROM group_members gm JOIN people p ON p.id=gm.person_id WHERE gm.group_id=? "
        "ORDER BY CASE gm.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END, p.name",
        (group['id'],),
    ):
        members.append({
            'id': row['person_id'], 'name': row['name'], 'avatar_url': row['avatar_url'] or '',
            'role': row['role'], 'company': row['company'] or '', 'position': row['position'] or '',
            'category': row['category'] or '',
        })
    return {
        'id': group['id'], 'title': group['title'], 'description': group['description'] or '',
        'avatar_url': group['avatar_url'] or '', 'owner_id': group['owner_id'],
        'created_at': group['created_at'], 'my_role': member['role'],
        'member_count': len(members), 'members': members,
        'permissions': group_permissions(group), 'can': group_can_map(group, member),
    }


def delete_group_files(c, group_id):
    rows = c.execute('SELECT id FROM chat_images WHERE chat_id=?', (group_id,)).fetchall()
    for row in rows:
        (CHAT_IMAGE_DIR / (row['id'] + '.jpg')).unlink(missing_ok=True)
    rows = c.execute('SELECT id FROM chat_files WHERE chat_id=?', (group_id,)).fetchall()
    for row in rows:
        (CHAT_FILE_DIR / row['id']).unlink(missing_ok=True)
    c.execute('DELETE FROM chat_images WHERE chat_id=?', (group_id,))
    c.execute('DELETE FROM chat_files WHERE chat_id=?', (group_id,))


def delete_group_completely(c, group_id) -> str | None:
    grow = c.execute('SELECT avatar_url FROM groups WHERE id=?', (group_id,)).fetchone()
    old_avatar = (grow['avatar_url'] or '') if grow else ''
    delete_group_files(c, group_id)
    c.execute("DELETE FROM notifications WHERE target_type='group' AND target_id=?", (group_id,))
    c.execute('DELETE FROM group_membership_intervals WHERE group_id=?', (group_id,))
    c.execute('DELETE FROM group_messages WHERE group_id=?', (group_id,))
    c.execute('DELETE FROM group_members WHERE group_id=?', (group_id,))
    c.execute('DELETE FROM groups WHERE id=?', (group_id,))
    return old_avatar or None


class ChatState(Model):
    hidden: bool | None = None
    muted: bool | None = None
    last_read: int | None = Field(default=None,ge=0)


@app.put('/api/v1/chats/{chat_id}/state')
def update_chat_state(chat_id: str,data: ChatState,user=Depends(require_onboarded_user)):
    read_receipt_recipients: list[str] = []
    read_receipt_value: int | None = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            if data.last_read:
                if not c.execute('SELECT 1 FROM group_messages WHERE group_id=? AND id=?',(chat_id,data.last_read)).fetchone() or not can_access_group_message(c, chat_id, user['id'], data.last_read):
                    fail(422,'Read marker does not belong to this chat')
            prev_read = int(member['last_read'] or 0)
            values = data.model_dump(exclude_none=True)
            for key, value in values.items():
                if key == 'last_read':
                    c.execute('UPDATE group_members SET last_read=MAX(last_read,?) WHERE group_id=? AND person_id=?', (value, chat_id, user['id']))
                elif key in ('hidden', 'muted'):
                    c.execute('UPDATE group_members SET '+key+'=? WHERE group_id=? AND person_id=?', (int(value), chat_id, user['id']))
            fresh = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (chat_id, user['id'])).fetchone()
            new_read = int(fresh['last_read'] or 0)
            if data.last_read is not None and new_read > prev_read:
                read_receipt_value = new_read
                read_receipt_recipients = [
                    r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (chat_id,)).fetchall()
                ]
            result = group_chat_view(c, row, fresh)
        else:
            peer_id = row['b'] if row['a'] == user['id'] else row['a']
            if blocked_pair(c, user['id'], peer_id):
                fail(403, 'User is blocked')
            if data.last_read and not c.execute('SELECT 1 FROM messages WHERE chat_id=? AND id=?',(chat_id,data.last_read)).fetchone():
                fail(422,'Read marker does not belong to this chat')
            prev_state = c.execute('SELECT last_read FROM chat_states WHERE chat_id=? AND person_id=?', (chat_id, user['id'])).fetchone()
            prev_read = int(prev_state['last_read'] or 0) if prev_state else 0
            c.execute('INSERT OR IGNORE INTO chat_states(chat_id,person_id) VALUES(?,?)',(chat_id,user['id']))
            for key,value in data.model_dump(exclude_none=True).items():
                if key=='last_read':
                    c.execute('UPDATE chat_states SET last_read=MAX(last_read,?) WHERE chat_id=? AND person_id=?',(value,chat_id,user['id']))
                else:
                    c.execute('UPDATE chat_states SET '+key+'=? WHERE chat_id=? AND person_id=?',(int(value),chat_id,user['id']))
            fresh_state = c.execute('SELECT last_read FROM chat_states WHERE chat_id=? AND person_id=?', (chat_id, user['id'])).fetchone()
            new_read = int(fresh_state['last_read'] or 0) if fresh_state else 0
            if data.last_read is not None and new_read > prev_read:
                read_receipt_value = new_read
                read_receipt_recipients = [peer_id, user['id']]
            result = chat_view(c,row,user)
    if read_receipt_value is not None and read_receipt_recipients:
        publish_users(read_receipt_recipients, 'read_receipt', {
            'chat_id': chat_id,
            'person_id': user['id'],
            'last_read': read_receipt_value,
        })
    return result


@app.get('/api/v1/chats')
def chats(limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(require_onboarded_user)):
    with db() as c:
        blocked = {r['blocked_id'] for r in c.execute('SELECT blocked_id FROM blocks WHERE blocker_id=?', (user['id'],))}
        blocked |= {r['blocker_id'] for r in c.execute('SELECT blocker_id FROM blocks WHERE blocked_id=?', (user['id'],))}
        items = [chat_view(c,r,user) for r in c.execute('SELECT * FROM chats WHERE a=? OR b=? ORDER BY id',(user['id'],user['id'])) if (r['b'] if r['a']==user['id'] else r['a']) not in blocked]
        active_group_ids: set[str] = set()
        # Include hidden groups with hidden=True (matching direct chats) so they remain reachable/unhideable (P1-14).
        for link in c.execute('SELECT group_id FROM group_members WHERE person_id=?', (user['id'],)).fetchall():
            active_group_ids.add(link['group_id'])
            group = c.execute('SELECT * FROM groups WHERE id=?', (link['group_id'],)).fetchone()
            member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (link['group_id'], user['id'])).fetchone()
            if group and member:
                items.append(group_chat_view(c, group, member))
        # Former members keep read-only archived preview strictly within past membership intervals (BT-I-003).
        for row in c.execute(
            'SELECT DISTINCT group_id FROM group_membership_intervals WHERE person_id=?',
            (user['id'],),
        ).fetchall():
            gid = row['group_id']
            if gid in active_group_ids:
                continue
            group = c.execute('SELECT * FROM groups WHERE id=?', (gid,)).fetchone()
            if group:
                items.append(group_chat_view(c, group, None, person_id=user['id']))
        items.sort(key=lambda item: item.get('updated_at') or '', reverse=True)
        return items[offset:offset+limit]


class PersonRef(Model):
    person_id: str = Field(min_length=1,max_length=100)


@app.post('/api/v1/chats',status_code=201)
def create_chat(data: PersonRef,user=Depends(require_onboarded_user)):
    if data.person_id == user['id']:
        fail(422,'Cannot create a direct conversation with yourself')
    if data.person_id in ('admin', VIEWER_ID):
        fail(404, 'Participant not found')
    a,b = sorted((data.person_id,user['id']))
    with db() as c:
        if not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (data.person_id,)).fetchone():
            fail()
        if blocked_pair(c, user['id'], data.person_id):
            fail(403, 'User is blocked')
        c.execute('INSERT OR IGNORE INTO chats VALUES(?,?,?)',(secrets.token_hex(16),a,b))
        return chat_view(c,c.execute('SELECT * FROM chats WHERE a=? AND b=?',(a,b)).fetchone(),user)


class GroupCreate(Model):
    title: str = Field(min_length=1, max_length=100)
    description: str = Field(default='', max_length=1000)
    member_ids: list[str] = Field(default_factory=list, max_length=100)


class GroupUpdate(Model):
    title: str | None = Field(default=None, min_length=1, max_length=100)
    description: str | None = Field(default=None, max_length=1000)


class GroupMembersAdd(Model):
    person_ids: list[str] = Field(min_length=1, max_length=100)


class GroupMemberPatch(Model):
    role: Literal['admin', 'member']


class GroupPermissionsUpdate(Model):
    edit_info: Literal['owner', 'admins', 'all']
    add_members: Literal['owner', 'admins', 'all']
    remove_members: Literal['owner', 'admins']
    change_roles: Literal['owner', 'admins']


@app.post('/api/v1/groups', status_code=201)
def create_group(data: GroupCreate, user=Depends(require_onboarded_user)):
    title = data.title.strip()
    if not title:
        fail(422, 'Group title is required')
    ids = []
    for pid in data.member_ids:
        if pid and pid != user['id'] and pid not in ids:
            ids.append(pid)
    if len(ids) < 2:
        fail(422, 'At least two participants are required')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        for pid in ids:
            if pid in ('admin', VIEWER_ID) or not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (pid,)).fetchone():
                fail(404, 'Participant not found')
            if blocked_pair(c, user['id'], pid):
                fail(403, 'User is blocked')
        gid = 'grp_' + secrets.token_hex(12)
        now = datetime.now().astimezone().isoformat()
        c.execute(
            "INSERT INTO groups(id,title,description,owner_id,avatar_url,created_at) VALUES(?,?,?,?,'',?)",
            (gid, title[:100], data.description.strip()[:1000], user['id'], now),
        )
        c.execute(
            "INSERT INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
            (gid, user['id'], 'owner', now),
        )
        open_group_interval(c, gid, user['id'], now)
        for pid in ids:
            c.execute(
                "INSERT INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
                (gid, pid, 'member', now),
            )
            open_group_interval(c, gid, pid, now)
        group = c.execute('SELECT * FROM groups WHERE id=?', (gid,)).fetchone()
        member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (gid, user['id'])).fetchone()
        result = group_info_view(c, group, member)
    publish_users([user['id']] + ids, 'group', {'chat_id': gid, 'group_id': gid, 'action': 'created'})
    return result


@app.get('/api/v1/groups/{group_id}')
def get_group(group_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        group, member = require_group(c, group_id, user)
        return group_info_view(c, group, member)


@app.patch('/api/v1/groups/{group_id}')
def update_group(group_id: str, data: GroupUpdate, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'edit_info'):
            fail(403, 'Not allowed to edit this group')
        old_title = group['title']
        old_description = group['description'] or ''
        title = old_title if data.title is None else data.title.strip()
        if not title:
            fail(422, 'Group title is required')
        description = old_description if data.description is None else data.description.strip()
        c.execute('UPDATE groups SET title=?,description=? WHERE id=?', (title[:100], description[:1000], group_id))
        verb = actor_verb(c, user['id'], 'изменила', 'изменил')
        if title[:100] != old_title:
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} название группы с «{old_title}» на «{title[:100]}»")
        if data.description is not None and description[:1000] != old_description:
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} описание группы")
        fresh = c.execute('SELECT * FROM groups WHERE id=?', (group_id,)).fetchone()
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        result = group_info_view(c, fresh, member)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'updated'})
    return result


@app.patch('/api/v1/groups/{group_id}/permissions')
def update_group_permissions(group_id: str, data: GroupPermissionsUpdate, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if member['role'] != 'owner':
            fail(403, 'Only the group owner can change access settings')
        old = group_permissions(group)
        new = data.model_dump()
        c.execute('UPDATE groups SET permissions=? WHERE id=?', (json.dumps(new, ensure_ascii=False), group_id))
        labels = {
            'edit_info': 'изменение информации',
            'add_members': 'добавление участников',
            'remove_members': 'исключение участников',
            'change_roles': 'назначение ролей',
        }
        levels = {'owner': 'только владелец', 'admins': 'владелец и админы', 'all': 'все участники'}
        changes = [f"{labels[key]} — {levels[new[key]]}" for key in labels if new[key] != old[key]]
        if changes:
            verb = actor_verb(c, user['id'], 'изменила', 'изменил')
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} настройки доступа: " + '; '.join(changes))
        fresh = c.execute('SELECT * FROM groups WHERE id=?', (group_id,)).fetchone()
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        result = group_info_view(c, fresh, member)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'permissions_updated'})
    return result


@app.post('/api/v1/groups/{group_id}/avatar')
async def upload_group_avatar(group_id: str, request: Request, user=Depends(require_onboarded_user)):
    rate_limit(request, 'group-avatar:' + user['id'], 20, 60)
    with db() as c:
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'edit_info'):
            fail(403, 'Not allowed to edit this group')
    url = await receive_avatar(request)
    path = avatar_path(url)
    old_url = ''
    recipients: list[str] = []
    try:
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            group, member = require_group(c, group_id, user)
            if not can_group(group, member, 'edit_info'):
                fail(403, 'Not allowed to edit this group')
            old_url = group['avatar_url'] or ''
            c.execute('UPDATE groups SET avatar_url=? WHERE id=?', (url, group_id))
            verb = actor_verb(c, user['id'], 'обновила', 'обновил')
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} фото группы")
            fresh = c.execute('SELECT * FROM groups WHERE id=?', (group_id,)).fetchone()
            recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
            result = group_info_view(c, fresh, member)
    except Exception:
        path.unlink(missing_ok=True)
        raise
    if old_url and old_url != url:
        _cleanup_orphan_avatar(old_url)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'avatar_updated'})
    return result


@app.post('/api/v1/groups/{group_id}/members')
def add_group_members(group_id: str, data: GroupMembersAdd, user=Depends(require_onboarded_user)):
    added_names: list[str] = []
    recipients: list[str] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'add_members'):
            fail(403, 'Not allowed to add participants')
        now = datetime.now().astimezone().isoformat()
        seen = set()
        for pid in data.person_ids:
            if not pid or pid == user['id'] or pid in seen:
                continue
            seen.add(pid)
            if c.execute('SELECT 1 FROM group_members WHERE group_id=? AND person_id=?', (group_id, pid)).fetchone():
                continue
            person = c.execute(f"SELECT id,name FROM people WHERE id=? AND {_directory_visibility_sql()}", (pid,)).fetchone()
            if not person or pid in ('admin', VIEWER_ID):
                fail(404, 'Participant not found')
            if blocked_pair(c, user['id'], pid):
                fail(403, 'User is blocked')
            prev_state = c.execute(
                'SELECT COALESCE(MAX(last_read),0) AS lr, COALESCE(MAX(cleared_before),0) AS cb '
                'FROM group_membership_intervals WHERE group_id=? AND person_id=?',
                (group_id, pid),
            ).fetchone()
            init_last_read = int(prev_state['lr'] or 0) if prev_state else 0
            init_cleared = int(prev_state['cb'] or 0) if prev_state else 0
            c.execute(
                "INSERT INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,?,?)",
                (group_id, pid, 'member', now, init_last_read, init_cleared),
            )
            open_group_interval(c, group_id, pid, now)
            added_names.append(person['name'])
        if added_names:
            verb = actor_verb(c, user['id'], 'добавила', 'добавил')
            if len(added_names) == 1:
                text = f"{user['name']} {verb} участника: {added_names[0]}"
            else:
                text = f"{user['name']} {verb} участников: " + ', '.join(added_names)
            add_group_system_message(c, group_id, user['id'], text)
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        result = group_info_view(c, group, fresh_member)
    if added_names:
        publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'members_added'})
    return result


@app.patch('/api/v1/groups/{group_id}/members/{person_id}')
def update_group_member(group_id: str, person_id: str, data: GroupMemberPatch, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'change_roles'):
            fail(403, 'Not allowed to change roles')
        target = c.execute(
            'SELECT gm.*, p.name FROM group_members gm JOIN people p ON p.id=gm.person_id WHERE gm.group_id=? AND gm.person_id=?',
            (group_id, person_id),
        ).fetchone()
        if not target:
            fail(404, 'Member not found')
        if target['role'] == 'owner' or person_id == user['id']:
            fail(422, 'The owner role cannot be changed here')
        # Prevent an admin from demoting another admin to bypass remove_group_member restrictions (P1-11).
        if member['role'] == 'admin' and target['role'] == 'admin':
            fail(403, 'Only the owner can change an admin role')
        c.execute('UPDATE group_members SET role=? WHERE group_id=? AND person_id=?', (data.role, group_id, person_id))
        verb = actor_verb(c, user['id'], 'назначила', 'назначил') if data.role == 'admin' else actor_verb(c, user['id'], 'сняла', 'снял')
        text = (
            f"{user['name']} {verb} {target['name']} администратором"
            if data.role == 'admin'
            else f"{user['name']} {verb} права администратора с {target['name']}"
        )
        add_group_system_message(c, group_id, user['id'], text)
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        result = group_info_view(c, group, fresh_member)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'member_role_updated', 'person_id': person_id, 'role': data.role})
    return result


@app.delete('/api/v1/groups/{group_id}/members/{person_id}')
def remove_group_member(group_id: str, person_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'remove_members'):
            fail(403, 'Not allowed to remove participants')
        target = c.execute(
            'SELECT gm.*, p.name FROM group_members gm JOIN people p ON p.id=gm.person_id WHERE gm.group_id=? AND gm.person_id=?',
            (group_id, person_id),
        ).fetchone()
        if not target:
            fail(404, 'Member not found')
        if target['role'] == 'owner':
            fail(422, 'The group owner cannot be removed')
        if person_id == user['id']:
            fail(422, 'Use leave to exit the group')
        if member['role'] == 'admin' and target['role'] == 'admin':
            fail(403, 'Only the owner can remove an admin')
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        now = datetime.now().astimezone().isoformat()
        close_group_interval(
            c, group_id, person_id, now,
            last_read=int(target['last_read'] or 0),
            cleared_before=int(target['cleared_before'] or 0),
        )
        c.execute('DELETE FROM group_members WHERE group_id=? AND person_id=?', (group_id, person_id))
        verb = actor_verb(c, user['id'], 'исключила', 'исключил')
        add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} участника: {target['name']}")
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        result = group_info_view(c, group, fresh_member)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'member_removed', 'person_id': person_id})
    return result


@app.post('/api/v1/groups/{group_id}/leave')
def leave_group(group_id: str, user=Depends(require_onboarded_user)):
    old_avatar = None
    deleted = False
    recipients: list[str] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        if member['role'] == 'owner':
            candidates = c.execute(
                "SELECT person_id FROM group_members WHERE group_id=? AND person_id!=? "
                "ORDER BY CASE role WHEN 'admin' THEN 0 ELSE 1 END, joined_at, person_id",
                (group_id, user['id']),
            ).fetchall()
            if not candidates:
                old_avatar = delete_group_completely(c, group_id)
                deleted = True
            else:
                new_owner = candidates[0]['person_id']
                c.execute("UPDATE group_members SET role='owner' WHERE group_id=? AND person_id=?", (group_id, new_owner))
                c.execute('UPDATE groups SET owner_id=? WHERE id=?', (new_owner, group_id))
        if not deleted:
            now = datetime.now().astimezone().isoformat()
            verb = actor_verb(c, user['id'], 'покинула', 'покинул')
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} группу")
            close_group_interval(
                c, group_id, user['id'], now,
                last_read=int(member['last_read'] or 0),
                cleared_before=int(member['cleared_before'] or 0),
            )
            c.execute('DELETE FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id']))
    if deleted and old_avatar:
        _cleanup_orphan_avatar(old_avatar)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'deleted' if deleted else 'member_left', 'person_id': user['id']})
    return {'ok': True, 'deleted': deleted}


@app.delete('/api/v1/groups/{group_id}')
def delete_group(group_id: str, user=Depends(require_onboarded_user)):
    old_avatar = None
    recipients: list[str] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        _, member = require_group(c, group_id, user)
        if member['role'] != 'owner':
            fail(403, 'Only the group owner can delete the group')
        recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (group_id,)).fetchall()]
        old_avatar = delete_group_completely(c, group_id)
    if old_avatar:
        _cleanup_orphan_avatar(old_avatar)
    publish_users(recipients, 'group', {'chat_id': group_id, 'group_id': group_id, 'action': 'deleted'})
    return {'ok': True}


class Text(Model):
    text: str = Field(min_length=1,max_length=10000)


class Message(Model):
    text: str = Field(default='',max_length=10000)
    client_message_id: UUID | None = None
    attachment_id: str | None = Field(default=None,pattern=r'^[0-9a-f]{64}$')
    attachment_ids: list[str] | None = Field(default=None, max_length=10)
    reply_to_id: int | None = None
    forwarded_from: str | None = Field(default=None, max_length=160)


def peer_last_read(c,chat_id,user_id):
    row = c.execute('SELECT a,b FROM chats WHERE id=?',(chat_id,)).fetchone()
    peer = row['b'] if row['a']==user_id else row['a']
    state = c.execute('SELECT last_read FROM chat_states WHERE chat_id=? AND person_id=?',(chat_id,peer)).fetchone()
    return state['last_read'] if state else 0


def message_attachments(row):
    value = dict(row)
    raw = value.get('attachments')
    items = []
    if isinstance(raw, str) and raw:
        try:
            parsed = json.loads(raw)
            if isinstance(parsed, list):
                items = [x for x in parsed if isinstance(x, dict) and x.get('id')]
        except Exception:
            items = []
    if not items and value.get('attachment_id'):
        items = [{
            'id': value['attachment_id'],
            'name': value.get('attachment_name') or 'Фото',
            'mime': value.get('attachment_mime') or 'image/jpeg',
            'size': int(value.get('attachment_size') or 0),
        }]
    value['attachments'] = items
    return value


def message_view(row,user_id,**extra):
    value = message_attachments(row)
    value['text'] = dec_message_body(value.get('text'))
    if 'reply_preview' in value:
        value['reply_preview'] = dec_message_body(value.get('reply_preview'))
    value.update(extra)
    if 'read' not in value:
        value['read'] = False
    return value


def _list_conversation_messages(
    chat_id: str,
    limit: int,
    offset: int,
    user: dict,
    *,
    before_id: int | None = None,
    after_id: int | None = None,
    order: Literal['asc', 'desc'] | None = None,
):
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user, allow_former_group=True)
        if kind == 'group':
            members = group_members_with_reads(c, chat_id)
            intervals = group_member_intervals_map(c, chat_id)
            cleared = group_cleared_before(c, chat_id, user['id'], member)
            clauses = ['gm.group_id=?', 'gm.id>?', _GROUP_INTERVAL_SQL]
            params: list = [chat_id, cleared, user['id']]
            if before_id is not None:
                clauses.append('gm.id<?')
                params.append(before_id)
            if after_id is not None:
                clauses.append('gm.id>?')
                params.append(after_id)
            where_sql = ' AND '.join(clauses)
            if after_id is not None:
                sql_order = 'DESC' if order == 'desc' else 'ASC'
                reverse_rows = False
                use_offset = False
            elif before_id is not None:
                sql_order = 'DESC'
                reverse_rows = (order != 'desc')
                use_offset = False
            elif order == 'asc':
                sql_order = 'ASC'
                reverse_rows = False
                use_offset = True
            elif order == 'desc':
                sql_order = 'DESC'
                reverse_rows = False
                use_offset = True
            else:
                # Default: return latest `limit` messages (tail pagination) in chronological ASC order.
                sql_order = 'DESC'
                reverse_rows = True
                use_offset = True
            tail_sql = 'LIMIT ? OFFSET ?' if use_offset else 'LIMIT ?'
            query_params = (*params, limit, offset) if use_offset else (*params, limit)
            rows = c.execute(
                "SELECT gm.*, "
                "CASE WHEN p.deleted=1 THEN 'Удалённый участник' ELSE p.name END AS sender_name, "
                "CASE WHEN p.deleted=1 THEN '' ELSE p.avatar_url END AS sender_avatar_url "
                "FROM group_messages gm LEFT JOIN people p ON p.id=gm.sender_id "
                f"WHERE {where_sql} ORDER BY gm.id {sql_order} {tail_sql}",
                query_params,
            ).fetchall()
            if reverse_rows:
                rows = list(reversed(rows))
            return [group_message_view(r, members, user['id'], intervals) for r in rows]
        seen = peer_last_read(c, chat_id, user['id'])
        my_state = c.execute('SELECT cleared_before FROM chat_states WHERE chat_id=? AND person_id=?', (chat_id, user['id'])).fetchone()
        cleared = int(my_state['cleared_before'] or 0) if my_state and 'cleared_before' in my_state.keys() else 0
        clauses = ['chat_id=?', 'id>?']
        params = [chat_id, cleared]
        if before_id is not None:
            clauses.append('id<?')
            params.append(before_id)
        if after_id is not None:
            clauses.append('id>?')
            params.append(after_id)
        where_sql = ' AND '.join(clauses)
        if after_id is not None:
            sql_order = 'DESC' if order == 'desc' else 'ASC'
            reverse_rows = False
            use_offset = False
        elif before_id is not None:
            sql_order = 'DESC'
            reverse_rows = (order != 'desc')
            use_offset = False
        elif order == 'asc':
            sql_order = 'ASC'
            reverse_rows = False
            use_offset = True
        elif order == 'desc':
            sql_order = 'DESC'
            reverse_rows = False
            use_offset = True
        else:
            # Default: return latest `limit` messages (tail pagination) in chronological ASC order.
            sql_order = 'DESC'
            reverse_rows = True
            use_offset = True
        tail_sql = 'LIMIT ? OFFSET ?' if use_offset else 'LIMIT ?'
        query_params = (*params, limit, offset) if use_offset else (*params, limit)
        rows = c.execute(
            f'SELECT * FROM messages WHERE {where_sql} ORDER BY id {sql_order} {tail_sql}',
            query_params,
        ).fetchall()
        if reverse_rows:
            rows = list(reversed(rows))
        return [
            message_view(r, user['id'], read=bool(r['sender_id'] == user['id'] and r['id'] <= seen))
            for r in rows
        ]


@app.get('/api/v1/chats/{chat_id}/messages')
def messages(
    chat_id: str,
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    before_id: int | None = Query(default=None, ge=1),
    after_id: int | None = Query(default=None, ge=1),
    order: Literal['asc', 'desc'] | None = Query(default=None),
    user=Depends(require_onboarded_user),
):
    return _list_conversation_messages(chat_id, limit, offset, user, before_id=before_id, after_id=after_id, order=order)


@app.get('/api/v1/groups/{group_id}/messages')
def group_messages_list(
    group_id: str,
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    before_id: int | None = Query(default=None, ge=1),
    after_id: int | None = Query(default=None, ge=1),
    order: Literal['asc', 'desc'] | None = Query(default=None),
    user=Depends(require_onboarded_user),
):
    return _list_conversation_messages(group_id, limit, offset, user, before_id=before_id, after_id=after_id, order=order)


@app.post('/api/v1/groups/{group_id}/messages', status_code=201)
def group_messages_send(group_id: str, data: Message, request: Request, user=Depends(require_onboarded_user)):
    return send_message(group_id, data, request, user)


def _stored_image_plaintext_size(image_path: Path) -> int:
    if not image_path.is_file():
        return 0
    raw_size = image_path.stat().st_size
    try:
        with image_path.open('rb') as f:
            header = f.read(len(STORAGE_ENC_MAGIC))
        if header == STORAGE_ENC_MAGIC:
            return max(0, raw_size - len(STORAGE_ENC_MAGIC) - 12 - 16)
    except Exception:
        pass
    return raw_size


def _attachment_notification_preview(text: str, attachment_meta: list[dict]) -> str:
    clean = (text or '').strip()
    if clean:
        return clean
    if not attachment_meta:
        return 'Вложение'
    first = attachment_meta[0]
    if str(first.get('mime', '')).startswith('image/'):
        return 'Фото'
    return str(first.get('name') or '').strip() or 'Файл'


def send_group_message(c, group, member, data, user):
    group_id = group['id']
    desired_ids = list(data.attachment_ids or [])
    if not desired_ids and data.attachment_id:
        desired_ids = [data.attachment_id]
    if len(desired_ids) > 10:
        fail(422, 'At most 10 attachments are allowed')
    if len(set(desired_ids)) != len(desired_ids):
        fail(422, 'Duplicate attachment id')
    client_id = str(data.client_message_id) if data.client_message_id is not None else None
    if client_id is not None:
        existing = c.execute(
            'SELECT * FROM group_messages WHERE group_id=? AND sender_id=? AND client_message_id=?',
            (group_id, user['id'], client_id),
        ).fetchone()
        if existing:
            existing_meta = message_attachments(existing)['attachments']
            if dec_message_body(existing['text']) != data.text or [x['id'] for x in existing_meta] != desired_ids:
                fail(409, 'client_message_id already used with different text or attachments')
            if existing['reply_to_id'] != data.reply_to_id:
                fail(409, 'client_message_id already used with different reply')
            if existing['forwarded_from'] != (data.forwarded_from or '').strip():
                fail(409, 'client_message_id already used with different forward')
            row = group_message_row(c, group_id, existing['id'])
            return group_message_view(row, group_members_with_reads(c, group_id), user['id'], group_member_intervals_map(c, group_id))
    reply_preview = ''
    reply_sender = ''
    if data.reply_to_id is not None:
        original = c.execute('SELECT * FROM group_messages WHERE id=? AND group_id=?', (data.reply_to_id, group_id)).fetchone()
        if not original or original['kind'] == 'system' or not can_access_group_message(c, group_id, user['id'], original['id'], original['created_at']):
            fail(422, 'Reply target not found')
        sender_row = c.execute('SELECT name, deleted FROM people WHERE id=?', (original['sender_id'],)).fetchone()
        reply_sender = ('Удалённый участник' if sender_row['deleted'] else sender_row['name']) if sender_row else 'Участник'
        reply_preview = dec_message_body(original['text']).strip()
        if not reply_preview:
            preview_meta = message_attachments(original)['attachments']
            reply_preview = preview_meta[0]['name'] if preview_meta else 'Вложение'
    attachment_meta = []
    for attachment_id in desired_ids:
        if not re.fullmatch(r'[0-9a-f]{64}', attachment_id):
            fail(422, 'Invalid attachment id')
        if c.execute(
            'SELECT 1 FROM chat_images WHERE id=? AND chat_id=? AND uploader_id=? AND message_id IS NULL',
            (attachment_id, group_id, user['id']),
        ).fetchone():
            image_path = CHAT_IMAGE_DIR / (attachment_id + '.jpg')
            attachment_meta.append({
                'id': attachment_id, 'name': 'Фото', 'mime': 'image/jpeg',
                'size': _stored_image_plaintext_size(image_path),
            })
        else:
            file_row = c.execute(
                'SELECT * FROM chat_files WHERE id=? AND chat_id=? AND uploader_id=? AND message_id IS NULL',
                (attachment_id, group_id, user['id']),
            ).fetchone()
            if not file_row:
                fail(404, 'Attachment unavailable')
            attachment_meta.append({
                'id': attachment_id, 'name': file_row['name'], 'mime': file_row['mime'], 'size': file_row['size'],
            })
    if not data.text.strip() and not desired_ids:
        fail(422, 'Message must contain text or at least one attachment')
    cursor = c.execute(
        'INSERT INTO group_messages(group_id,sender_id,text,created_at,client_message_id,attachments,reply_to_id,reply_preview,reply_sender,forwarded_from) '
        'VALUES(?,?,?,?,?,?,?,?,?,?)',
        (group_id, user['id'], enc_message_body(data.text), datetime.now().astimezone().isoformat(), client_id,
         json.dumps(attachment_meta, ensure_ascii=False), data.reply_to_id, enc_message_body(reply_preview[:500]),
         reply_sender[:160], (data.forwarded_from or '').strip()[:160]),
    )
    for meta in attachment_meta:
        c.execute('UPDATE chat_images SET message_id=? WHERE id=?', (cursor.lastrowid, meta['id']))
        c.execute('UPDATE chat_files SET message_id=? WHERE id=?', (cursor.lastrowid, meta['id']))
    # Reopen hidden group chats for active members on new message (P1-14).
    c.execute('UPDATE group_members SET hidden=0 WHERE group_id=?', (group_id,))
    row = group_message_row(c, group_id, cursor.lastrowid)
    preview = _attachment_notification_preview(data.text, attachment_meta)
    group_recipients = [target['person_id'] for target in c.execute('SELECT person_id FROM group_members WHERE group_id=? AND person_id!=?', (group_id, user['id'])).fetchall()]
    for target_id in group_recipients:
        add_notification(c, target_id, 'chat', f"{user['name']} в группе «{group['title']}»", preview, 'group', group_id, actor_id=user['id'], message_id=cursor.lastrowid)
    publish_users(group_recipients + [user['id']], 'message', {'chat_id': group_id})
    return group_message_view(row, group_members_with_reads(c, group_id), user['id'], group_member_intervals_map(c, group_id))


@app.post('/api/v1/chats/{chat_id}/messages',status_code=201)
def send_message(chat_id: str,data: Message,request: Request,user=Depends(require_onboarded_user)):
    rate_limit(request,'message:'+user['id'],120,60)
    with db() as c:
        # Serialize retries before checking the per-chat, per-sender key.
        c.execute('BEGIN IMMEDIATE')
        kind, conversation, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            return send_group_message(c, conversation, member, data, user)
        chat_row = conversation
        peer_id = chat_row['b'] if chat_row['a']==user['id'] else chat_row['a']
        peer_status = c.execute('SELECT active, deleted FROM people WHERE id=?', (peer_id,)).fetchone()
        if not peer_status or peer_status['deleted'] or not peer_status['active']:
            fail(403, 'Recipient account is inactive or deleted')
        if blocked_pair(c, user['id'], peer_id):
            fail(403, 'User is blocked')
        desired_ids = list(data.attachment_ids or [])
        if not desired_ids and data.attachment_id:
            desired_ids = [data.attachment_id]
        if len(desired_ids) > 10:
            fail(422, 'At most 10 attachments are allowed')
        if len(set(desired_ids)) != len(desired_ids):
            fail(422, 'Duplicate attachment id')
        client_id = str(data.client_message_id) if data.client_message_id is not None else None
        if client_id is not None:
            existing = c.execute('SELECT * FROM messages WHERE chat_id=? AND sender_id=? AND client_message_id=?',(chat_id,user['id'],client_id)).fetchone()
            if existing:
                existing_meta = message_attachments(existing)['attachments']
                if dec_message_body(existing['text']) != data.text or [x['id'] for x in existing_meta] != desired_ids:
                    fail(409,'client_message_id already used with different text or attachments')
                if (existing['reply_to_id'] != data.reply_to_id):
                    fail(409,'client_message_id already used with different reply')
                if existing['forwarded_from'] != (data.forwarded_from or '').strip():
                    fail(409,'client_message_id already used with different forward')
                return message_view(existing,user['id'],read=existing['id']<=peer_last_read(c,chat_id,user['id']))
        reply_preview = ''
        reply_sender = ''
        if data.reply_to_id is not None:
            original = c.execute('SELECT * FROM messages WHERE id=? AND chat_id=?', (data.reply_to_id, chat_id)).fetchone()
            if not original:
                fail(422, 'Reply target not found')
            sender_row = c.execute('SELECT name, deleted FROM people WHERE id=?', (original['sender_id'],)).fetchone()
            reply_sender = ('Удалённый участник' if sender_row['deleted'] else sender_row['name']) if sender_row else 'Участник'
            reply_preview = dec_message_body(original['text']).strip()
            if not reply_preview:
                preview_meta = message_attachments(original)['attachments']
                reply_preview = preview_meta[0]['name'] if preview_meta else 'Вложение'
        attachment_meta = []
        for attachment_id in desired_ids:
            if not re.fullmatch(r'[0-9a-f]{64}', attachment_id):
                fail(422, 'Invalid attachment id')
            if c.execute('SELECT 1 FROM chat_images WHERE id=? AND chat_id=? AND uploader_id=? AND message_id IS NULL',(attachment_id,chat_id,user['id'])).fetchone():
                image_path = CHAT_IMAGE_DIR / (attachment_id + '.jpg')
                attachment_meta.append({
                    'id': attachment_id, 'name': 'Фото', 'mime': 'image/jpeg',
                    'size': _stored_image_plaintext_size(image_path),
                })
            else:
                file_row = c.execute('SELECT * FROM chat_files WHERE id=? AND chat_id=? AND uploader_id=? AND message_id IS NULL',(attachment_id,chat_id,user['id'])).fetchone()
                if not file_row:
                    fail(404,'Attachment unavailable')
                attachment_meta.append({
                    'id': attachment_id, 'name': file_row['name'], 'mime': file_row['mime'],
                    'size': file_row['size'],
                })
        if not data.text.strip() and not desired_ids:
            fail(422,'Message must contain text or at least one attachment')
        first_meta = attachment_meta[0] if attachment_meta else {'id': None, 'name': '', 'mime': '', 'size': 0}
        cursor = c.execute(
            'INSERT INTO messages(chat_id,sender_id,text,created_at,client_message_id,attachment_id,attachment_name,attachment_mime,attachment_size,attachments,reply_to_id,reply_preview,reply_sender,forwarded_from) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
            (chat_id,user['id'],enc_message_body(data.text),datetime.now().astimezone().isoformat(),client_id,
             first_meta['id'], first_meta.get('name',''), first_meta.get('mime',''), first_meta.get('size',0),
             json.dumps(attachment_meta, ensure_ascii=False), data.reply_to_id, enc_message_body(reply_preview[:500]), reply_sender[:160],
             (data.forwarded_from or '').strip()[:160]),
        )
        for meta in attachment_meta:
            c.execute('UPDATE chat_images SET message_id=? WHERE id=?',(cursor.lastrowid,meta['id']))
            c.execute('UPDATE chat_files SET message_id=? WHERE id=?',(cursor.lastrowid,meta['id']))
        c.execute('UPDATE chat_states SET hidden=0 WHERE chat_id=? AND person_id!=?',(chat_id,user['id']))
        preview = _attachment_notification_preview(data.text, attachment_meta)
        add_notification(c, peer_id, 'chat', f"Новое сообщение от {user['name']}", preview, 'chat', chat_id, actor_id=user['id'], message_id=cursor.lastrowid)
        publish_users([peer_id, user['id']], 'message', {'chat_id': chat_id})
        return message_view(c.execute('SELECT * FROM messages WHERE id=?',(cursor.lastrowid,)).fetchone(),user['id'],read=False)


def normalize_chat_image(raw, content_type):
    try:
        with warnings.catch_warnings():
            warnings.simplefilter('error', Image.DecompressionBombWarning)
            with Image.open(BytesIO(raw)) as image:
                expected={'image/jpeg':'JPEG','image/png':'PNG','image/webp':'WEBP'}[content_type]
                if image.format != expected or image.width * image.height > 32_000_000:
                    fail(415,'Invalid or oversized image')
                image.verify()
            with Image.open(BytesIO(raw)) as image:
                image.load()
                image=ImageOps.exif_transpose(image).convert('RGB')
                image.thumbnail((2560,2560),Image.Resampling.LANCZOS)
                for quality in (92,86,78,68,58):
                    output=BytesIO()
                    image.save(output,format='JPEG',quality=quality,optimize=True)
                    if output.tell() <= AVATAR_LIMIT:
                        return output.getvalue()
                fail(413,'Image cannot be compressed to 4 MiB')
    except (UnidentifiedImageError,OSError,ValueError,SyntaxError,Image.DecompressionBombError,Image.DecompressionBombWarning):
        fail(415,'Invalid image')


def _require_writable_conversation(c, chat_id: str, user: dict):
    kind, conv, member = require_conversation(c, chat_id, user)
    if kind == 'direct':
        peer_id = conv['b'] if conv['a'] == user['id'] else conv['a']
        peer_status = c.execute('SELECT active, deleted FROM people WHERE id=?', (peer_id,)).fetchone()
        if not peer_status or peer_status['deleted'] or not peer_status['active']:
            fail(403, 'Recipient account is inactive or deleted')
        if blocked_pair(c, user['id'], peer_id):
            fail(403, 'User is blocked')
    return kind, conv, member


@app.post('/api/v1/chats/{chat_id}/attachments', status_code=201)
async def upload_chat_image(chat_id: str, request: Request, user=Depends(require_onboarded_user)):
    rate_limit(request,'chat-image:'+user['id'],30,60)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        _require_writable_conversation(c,chat_id,user)
        expired=[r['id'] for r in c.execute('SELECT id FROM chat_images WHERE uploader_id=? AND message_id IS NULL AND created<?',(user['id'],time.time()-86400))]
        c.executemany('DELETE FROM chat_images WHERE id=?',[(i,) for i in expired])
        if c.execute('SELECT COUNT(*) FROM chat_images WHERE uploader_id=? AND message_id IS NULL',(user['id'],)).fetchone()[0]>=20:
            fail(429,'Too many pending images')
    for image_id in expired:
        (CHAT_IMAGE_DIR / (image_id+'.jpg')).unlink(missing_ok=True)
    try:
        form = await request.form(max_files=1, max_fields=0)
    except Exception:
        fail(400, 'Invalid multipart form data')
    try:
        file = form.get('file')
        if len(form.multi_items()) != 1 or not isinstance(file, UploadFile):
            fail(422, 'Exactly one file is required')
        if file.content_type not in ('image/jpeg', 'image/png', 'image/webp'):
            fail(415, 'Only JPEG, PNG and WebP images are supported')
        raw = await file.read(AVATAR_LIMIT + 1)
        if not raw:
            fail(422, 'Empty image is not allowed')
        if len(raw) > AVATAR_LIMIT:
            fail(413, 'Compressed image must not exceed 4 MiB')
        image = await run_in_threadpool(normalize_chat_image, raw, file.content_type)
    finally:
        await form.close()
    CHAT_IMAGE_DIR.mkdir(parents=True,exist_ok=True)
    image_id=secrets.token_hex(32)
    path=CHAT_IMAGE_DIR / (image_id+'.jpg')
    encrypted_image = storage_cipher().encrypt_bytes(image)
    expired_after: list[str] = []
    try:
        with path.open('xb') as output:
            os.chmod(path,0o600)
            output.write(encrypted_image)
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            _require_writable_conversation(c,chat_id,user)
            expired_after = [r['id'] for r in c.execute('SELECT id FROM chat_images WHERE uploader_id=? AND message_id IS NULL AND created<?',(user['id'],time.time()-86400))]
            c.executemany('DELETE FROM chat_images WHERE id=?',[(i,) for i in expired_after])
            if c.execute('SELECT COUNT(*) FROM chat_images WHERE uploader_id=? AND message_id IS NULL',(user['id'],)).fetchone()[0]>=20:
                fail(429,'Too many pending images')
            c.execute('INSERT INTO chat_images(id,chat_id,uploader_id,created) VALUES(?,?,?,?)',(image_id,chat_id,user['id'],time.time()))
    except Exception:
        path.unlink(missing_ok=True)
        raise
    for old_id in expired_after:
        (CHAT_IMAGE_DIR / (old_id+'.jpg')).unlink(missing_ok=True)
    return {'attachment_id':image_id}


@app.get('/api/v1/chats/{chat_id}/attachments/{image_id}')
def get_chat_image(chat_id: str,image_id: str,user=Depends(require_onboarded_user)):
    if not re.fullmatch(r'[0-9a-f]{64}',image_id):
        fail()
    with db() as c:
        kind, _, _ = require_conversation(c,chat_id,user,allow_former_group=True)
        row = c.execute('SELECT message_id FROM chat_images WHERE id=? AND chat_id=? AND message_id IS NOT NULL',(image_id,chat_id)).fetchone()
        if not row:
            fail()
        if kind == 'group' and not can_access_group_message(c, chat_id, user['id'], row['message_id']):
            fail(403, 'Attachment outside membership interval')
    path=CHAT_IMAGE_DIR / (image_id+'.jpg')
    if path.is_symlink() or not path.is_file():
        fail()
    try:
        plaintext = storage_cipher().decrypt_bytes(path.read_bytes())
    except (InvalidTag, ValueError):
        fail(404, 'Attachment unavailable')
    return Response(content=plaintext, media_type='image/jpeg', headers={
        'Cache-Control':'private, no-store',
        'X-Content-Type-Options':'nosniff',
        'Content-Security-Policy':"default-src 'none'; sandbox",
    })


@app.delete('/api/v1/chats/{chat_id}/messages/{message_id}')
def delete_chat_message(chat_id: str, message_id: int, user=Depends(require_onboarded_user)):
    sse_recipients: list[str] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, conv, member = require_conversation(c, chat_id, user)
        table = 'group_messages' if kind == 'group' else 'messages'
        key = 'group_id' if kind == 'group' else 'chat_id'
        row = c.execute(f'SELECT * FROM {table} WHERE id=? AND {key}=?', (message_id, chat_id)).fetchone()
        if not row:
            fail(404, 'Message not found')
        if table == 'group_messages' and row['kind'] == 'system':
            fail(403, 'System messages cannot be deleted')
        if kind == 'group':
            if not can_access_group_message(c, chat_id, user['id'], row['id'], row['created_at']):
                fail(404, 'Message not found')
            if row['sender_id'] != user['id']:
                caller_role = member['role'] if member else ''
                sender_member = c.execute(
                    'SELECT role FROM group_members WHERE group_id=? AND person_id=?',
                    (chat_id, row['sender_id']),
                ).fetchone()
                sender_role = sender_member['role'] if sender_member else 'member'
                # Owner may delete any non-system message; admin may delete regular/former member messages (P1-57).
                can_moderate = caller_role == 'owner' or (caller_role == 'admin' and sender_role not in ('owner', 'admin'))
                if not can_moderate:
                    fail(403, 'Only the sender or group moderators can delete this message')
            sse_recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=?', (chat_id,)).fetchall()]
        else:
            if row['sender_id'] != user['id']:
                fail(403, 'Only the sender can delete this message')
            peer_id = conv['b'] if conv['a'] == user['id'] else conv['a']
            sse_recipients = [peer_id, user['id']]
        deleted_plain = dec_message_body(row['text']).strip()
        for meta in message_attachments(row)['attachments']:
            if c.execute('SELECT 1 FROM chat_images WHERE id=?', (meta['id'],)).fetchone():
                (CHAT_IMAGE_DIR / (meta['id'] + '.jpg')).unlink(missing_ok=True)
                c.execute('DELETE FROM chat_images WHERE id=?', (meta['id'],))
            if c.execute('SELECT 1 FROM chat_files WHERE id=?', (meta['id'],)).fetchone():
                (CHAT_FILE_DIR / meta['id']).unlink(missing_ok=True)
                c.execute('DELETE FROM chat_files WHERE id=?', (meta['id'],))
        c.execute(f'DELETE FROM {table} WHERE id=? AND {key}=?', (message_id, chat_id))
        deleted_marker = enc_message_body('Сообщение удалено')
        c.execute(
            f'UPDATE {table} SET reply_preview=? WHERE {key}=? AND reply_to_id=?',
            (deleted_marker, chat_id, message_id),
        )
        ntf_target_type = 'group' if kind == 'group' else 'chat'
        c.execute(
            "UPDATE notifications SET body=? WHERE target_type=? AND target_id=? AND message_id=?",
            (deleted_marker, ntf_target_type, chat_id, message_id),
        )
        if deleted_plain:
            legacy_rows = c.execute(
                "SELECT id, body FROM notifications WHERE target_type=? AND target_id=? AND actor_id=? AND message_id IS NULL",
                (ntf_target_type, chat_id, row['sender_id']),
            ).fetchall()
            for lrow in legacy_rows:
                if dec_message_body(lrow['body']) == deleted_plain[:500]:
                    c.execute('UPDATE notifications SET body=? WHERE id=?', (deleted_marker, lrow['id']))
    publish_users(sse_recipients, 'message', {'chat_id': chat_id, 'action': 'deleted', 'message_id': message_id})
    return {'ok': True}


@app.post('/api/v1/chats/{chat_id}/files', status_code=201)
async def upload_chat_file(chat_id: str, request: Request, user=Depends(require_onboarded_user)):
    rate_limit(request, 'chat-file:' + user['id'], 30, 60)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        _require_writable_conversation(c, chat_id, user)
        expired = [
            r['id'] for r in c.execute(
                'SELECT id FROM chat_files WHERE uploader_id=? AND message_id IS NULL AND created<?',
                (user['id'], time.time() - 86400),
            )
        ]
        c.executemany('DELETE FROM chat_files WHERE id=?', [(i,) for i in expired])
        if c.execute('SELECT COUNT(*) FROM chat_files WHERE uploader_id=? AND message_id IS NULL', (user['id'],)).fetchone()[0] >= 30:
            fail(429, 'Too many pending files')
    for old_file_id in expired:
        (CHAT_FILE_DIR / old_file_id).unlink(missing_ok=True)
    try:
        form = await request.form(max_files=1, max_fields=0)
    except Exception:
        fail(400, 'Invalid multipart form data')
    try:
        file = form.get('file')
        if len(form.multi_items()) != 1 or not isinstance(file, UploadFile):
            fail(422, 'Exactly one file is required')
        raw = await file.read(CHAT_FILE_LIMIT + 1)
        if len(raw) > CHAT_FILE_LIMIT:
            fail(413, 'File must not exceed 10 MiB')
        name, mime = validate_chat_file_upload(file.filename or 'file', file.content_type or 'application/octet-stream', raw)
    finally:
        await form.close()
    CHAT_FILE_DIR.mkdir(parents=True, exist_ok=True)
    file_id = secrets.token_hex(32)
    path = CHAT_FILE_DIR / file_id
    encrypted_file = storage_cipher().encrypt_bytes(raw)
    expired_after: list[str] = []
    try:
        with path.open('xb') as output:
            os.chmod(path, 0o600)
            output.write(encrypted_file)
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            _require_writable_conversation(c, chat_id, user)
            expired_after = [
                r['id'] for r in c.execute(
                    'SELECT id FROM chat_files WHERE uploader_id=? AND message_id IS NULL AND created<?',
                    (user['id'], time.time() - 86400),
                )
            ]
            c.executemany('DELETE FROM chat_files WHERE id=?', [(i,) for i in expired_after])
            if c.execute('SELECT COUNT(*) FROM chat_files WHERE uploader_id=? AND message_id IS NULL', (user['id'],)).fetchone()[0] >= 30:
                fail(429, 'Too many pending files')
            c.execute(
                'INSERT INTO chat_files(id,chat_id,uploader_id,name,mime,size,created) VALUES(?,?,?,?,?,?,?)',
                (file_id, chat_id, user['id'], name, mime, len(raw), time.time()),
            )
    except Exception:
        path.unlink(missing_ok=True)
        raise
    for old_file_id in expired_after:
        (CHAT_FILE_DIR / old_file_id).unlink(missing_ok=True)
    return {'attachment_id': file_id, 'name': name, 'mime': mime, 'size': len(raw)}


@app.get('/api/v1/chats/{chat_id}/files/{file_id}')
def get_chat_file(chat_id: str, file_id: str, user=Depends(require_onboarded_user)):
    if not re.fullmatch(r'[0-9a-f]{64}', file_id):
        fail()
    with db() as c:
        kind, _, _ = require_conversation(c, chat_id, user, allow_former_group=True)
        row = c.execute('SELECT * FROM chat_files WHERE id=? AND chat_id=? AND message_id IS NOT NULL', (file_id, chat_id)).fetchone()
        if not row:
            fail()
        if kind == 'group' and not can_access_group_message(c, chat_id, user['id'], row['message_id']):
            fail(403, 'Attachment outside membership interval')
    path = CHAT_FILE_DIR / file_id
    if path.is_symlink() or not path.is_file():
        fail()
    ext = Path(row['name'] or '').suffix.lower()
    stored_mime = CANONICAL_MIME_BY_EXT.get(ext, 'application/octet-stream')
    if stored_mime not in SAFE_SERVED_FILE_MIMES or stored_mime in BLOCKED_FILE_MIMES:
        stored_mime = 'application/octet-stream'
    # Force attachment download on all general chat files (Matrix #17) and decrypt at rest (BT-I-013).
    try:
        plaintext = storage_cipher().decrypt_bytes(path.read_bytes())
    except (InvalidTag, ValueError):
        fail(404, 'Attachment unavailable')
    headers = {
        'Cache-Control': 'private, no-store',
        'X-Content-Type-Options': 'nosniff',
        'Content-Security-Policy': "default-src 'none'; sandbox",
        'Content-Disposition': safe_content_disposition(row['name'], inline=False),
    }
    return Response(content=plaintext, media_type=stored_mime, headers=headers)


@app.delete('/api/v1/chats/{chat_id}/messages')
def clear_chat_messages(chat_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, conv, _ = require_conversation(c, chat_id, user)
        if kind == 'group':
            last_id = c.execute('SELECT COALESCE(MAX(id),0) FROM group_messages WHERE group_id=?', (chat_id,)).fetchone()[0]
            c.execute(
                'UPDATE group_members SET cleared_before=MAX(cleared_before,?), last_read=MAX(last_read,?) WHERE group_id=? AND person_id=?',
                (last_id, last_id, chat_id, user['id']),
            )
            c.execute(
                'UPDATE group_membership_intervals SET cleared_before=MAX(cleared_before,?), last_read=MAX(last_read,?) '
                'WHERE group_id=? AND person_id=? AND left_at IS NULL',
                (last_id, last_id, chat_id, user['id']),
            )
            c.execute(
                "DELETE FROM notifications WHERE person_id=? AND target_type='group' AND target_id=? AND (message_id IS NULL OR message_id<=?)",
                (user['id'], chat_id, last_id),
            )
            return {'ok': True}
        chat_row = require_chat(c, chat_id, user)
        peer_id = chat_row['b'] if chat_row['a'] == user['id'] else chat_row['a']
        if blocked_pair(c, user['id'], peer_id):
            fail(403, 'User is blocked')
        last_id = c.execute('SELECT COALESCE(MAX(id),0) FROM messages WHERE chat_id=?', (chat_id,)).fetchone()[0]
        c.execute('INSERT OR IGNORE INTO chat_states(chat_id,person_id) VALUES(?,?)', (chat_id, user['id']))
        c.execute(
            'UPDATE chat_states SET cleared_before=MAX(cleared_before,?), last_read=MAX(last_read,?) WHERE chat_id=? AND person_id=?',
            (last_id, last_id, chat_id, user['id']),
        )
        c.execute(
            "DELETE FROM notifications WHERE person_id=? AND target_type='chat' AND target_id=? AND (message_id IS NULL OR message_id<=?)",
            (user['id'], chat_id, last_id),
        )
        # Only physically delete messages/files when BOTH direct chat participants have cleared past them.
        peer_state = c.execute('SELECT cleared_before FROM chat_states WHERE chat_id=? AND person_id=?', (chat_id, peer_id)).fetchone()
        peer_cleared = int(peer_state['cleared_before'] or 0) if peer_state else 0
        both_cleared = min(int(last_id), peer_cleared)
        if both_cleared > 0:
            for row in c.execute('SELECT id FROM chat_images WHERE chat_id=? AND message_id IS NOT NULL AND message_id<=?', (chat_id, both_cleared)):
                (CHAT_IMAGE_DIR / (row['id'] + '.jpg')).unlink(missing_ok=True)
            for row in c.execute('SELECT id FROM chat_files WHERE chat_id=? AND message_id IS NOT NULL AND message_id<=?', (chat_id, both_cleared)):
                (CHAT_FILE_DIR / row['id']).unlink(missing_ok=True)
            c.execute('DELETE FROM chat_images WHERE chat_id=? AND message_id IS NOT NULL AND message_id<=?', (chat_id, both_cleared))
            c.execute('DELETE FROM chat_files WHERE chat_id=? AND message_id IS NOT NULL AND message_id<=?', (chat_id, both_cleared))
            c.execute('DELETE FROM messages WHERE chat_id=? AND id<=?', (chat_id, both_cleared))
            c.execute(
                "DELETE FROM notifications WHERE target_type='chat' AND target_id=? AND message_id IS NOT NULL AND message_id<=?",
                (chat_id, both_cleared),
            )
    return {'ok': True}


class Meeting(Model):
    person_id: str = Field(min_length=1,max_length=100)
    starts_at: datetime
    location: str = Field(min_length=1,max_length=300)
    title: str = Field(min_length=1,max_length=200)
    message: str = Field(default='',max_length=2000)
    table_id: str = Field(default='',max_length=64)
    custom_location: bool = False

    @field_validator('starts_at')
    @classmethod
    def timezone_required(cls,value):
        if value.tzinfo is None:
            raise ValueError('Timezone is required')
        return value


class MeetingCounter(Model):
    starts_at: datetime
    location: str = Field(min_length=1,max_length=300)
    title: str = Field(min_length=1,max_length=200)
    message: str = Field(default='',max_length=2000)
    table_id: str = Field(default='',max_length=64)
    custom_location: bool = False

    @field_validator('starts_at')
    @classmethod
    def timezone_required(cls,value):
        if value.tzinfo is None:
            raise ValueError('Timezone is required')
        return value


class MeetingPatch(Model):
    status: Literal['accepted','declined','cancelled']
    reason: str | None = Field(default=None, max_length=500)


class MeetingCancelBody(Model):
    reason: str | None = Field(default=None, max_length=500)


class MeetingTableUpdate(Model):
    label: str = Field(min_length=1, max_length=120)
    zone: str = Field(default='Зона партнёринга', max_length=120)
    capacity: int = Field(default=4, ge=1, le=50)
    is_active: bool = True


class AvailabilityInterval(Model):
    start: datetime
    end: datetime

    @field_validator('start','end')
    @classmethod
    def timezone_required(cls,value):
        if value.tzinfo is None:
            raise ValueError('Timezone is required')
        return value

    @field_validator('end')
    @classmethod
    def ordered(cls,value,info):
        if 'start' in info.data and (value<=info.data['start'] or value-info.data['start']>timedelta(days=1)):
            raise ValueError('An interval must be positive and no longer than one day')
        return value


class Availability(Model):
    items: list[AvailabilityInterval] = Field(max_length=100)
    daily_cap: int | None = Field(default=None, ge=1, le=50)


class AvailabilitySlotItem(Model):
    slot_date: str = Field(pattern=r'^\d{4}-\d{2}-\d{2}$')
    slot_time: str = Field(pattern=r'^\d{2}:\d{2}$')
    is_available: bool = True

    @field_validator('slot_date')
    @classmethod
    def valid_date(cls, value):
        date.fromisoformat(value)
        return value

    @field_validator('slot_time')
    @classmethod
    def valid_time(cls, value):
        hour, minute = int(value[:2]), int(value[3:])
        if not (0 <= hour <= 23 and 0 <= minute <= 59):
            raise ValueError('Invalid slot_time')
        return value


class AvailabilitySlotsUpdate(Model):
    slots: list[AvailabilitySlotItem] = Field(default_factory=list, max_length=300)
    daily_cap: int | None = Field(default=None, ge=1, le=50)


def _slots_to_intervals(slots: list[dict]) -> list[dict]:
    """Convert 30-min MSK availability slots with is_available=True into merged {start, end} ISO intervals (P1-13)."""
    pairs: list[tuple[datetime, datetime]] = []
    for item in slots:
        if not item.get('is_available', True):
            continue
        try:
            d = date.fromisoformat(str(item['slot_date']))
            t_str = str(item['slot_time'])
            hh, mm = int(t_str[:2]), int(t_str[3:5])
            start_dt = datetime(d.year, d.month, d.day, hh, mm, tzinfo=MSK)
            pairs.append((start_dt, start_dt + timedelta(minutes=30)))
        except Exception:
            continue
    if not pairs:
        return []
    pairs.sort(key=lambda pair: pair[0])
    merged: list[tuple[datetime, datetime]] = [pairs[0]]
    for s, e in pairs[1:]:
        prev_s, prev_e = merged[-1]
        if s <= prev_e:
            merged[-1] = (prev_s, max(prev_e, e))
        else:
            merged.append((s, e))
    return [{'start': s.isoformat(), 'end': e.isoformat()} for s, e in merged]


def _intervals_to_slots(items: list[dict]) -> list[tuple[str, str, int]]:
    """Expand {start, end} ISO intervals into 30-min MSK slots fitting fully inside each interval (P1-13)."""
    seen: set[tuple[str, str]] = set()
    for iv in items:
        try:
            iv_start = datetime.fromisoformat(str(iv.get('start', ''))).astimezone(MSK)
            iv_end = datetime.fromisoformat(str(iv.get('end', ''))).astimezone(MSK)
        except Exception:
            continue
        if iv_end <= iv_start:
            continue
        cur = iv_start.replace(second=0, microsecond=0)
        rem = cur.minute % 30
        if rem != 0 or cur < iv_start:
            cur += timedelta(minutes=(30 - rem) if rem != 0 else 30)
        while cur + timedelta(minutes=30) <= iv_end:
            seen.add((cur.strftime('%Y-%m-%d'), cur.strftime('%H:%M')))
            cur += timedelta(minutes=30)
    return [(d, t, 1) for d, t in sorted(seen)]


def _person_availability_meta(c, person_id: str) -> tuple[int | None, bool]:
    """Return (daily_cap, unavailable_all) for person_id across both availability tables (P1-13, P2-42)."""
    row = c.execute(
        'SELECT data, daily_cap, explicit_empty FROM meeting_availability WHERE person_id=?',
        (person_id,),
    ).fetchone()
    daily_cap = int(row['daily_cap']) if row and row['daily_cap'] is not None else None
    if row and row['explicit_empty']:
        return daily_cap, True
    if not row:
        slot_rows = c.execute(
            'SELECT is_available FROM user_availability_slots WHERE user_id=?',
            (person_id,),
        ).fetchall()
        if slot_rows and not any(r['is_available'] for r in slot_rows):
            return daily_cap, True
    return daily_cap, False


def available_intervals(c,person_id):
    row = c.execute('SELECT data, explicit_empty FROM meeting_availability WHERE person_id=?',(person_id,)).fetchone()
    if row:
        if row['explicit_empty']:
            return []
        return json.loads(row['data']) if row['data'] else []
    slot_rows = c.execute(
        'SELECT slot_date, slot_time, is_available FROM user_availability_slots WHERE user_id=? ORDER BY slot_date, slot_time',
        (person_id,),
    ).fetchall()
    if slot_rows:
        return _slots_to_intervals([dict(r) for r in slot_rows])
    return []


def meeting_date_bounds() -> tuple[date, date]:
    start_str, end_str = forum_dates()
    min_d = date.fromisoformat(start_str)
    max_d = date.fromisoformat(end_str)
    # Preserve legacy 2027-05-17..22 fixture dates ONLY when SBS_TESTING=1 and SBS_FORUM_START is not explicitly set.
    if os.environ.get('SBS_TESTING', '0').strip() == '1' and not os.environ.get('SBS_FORUM_START'):
        min_d = min(min_d, date(2027, 5, 17))
    return min_d, max_d


def reconcile_meeting_statuses(c, now: datetime | None = None) -> None:
    """Auto-expire pending requests (>24h or past start) and auto-complete past accepted meetings (Matrix #9)."""
    now_utc = (now or datetime.now(timezone.utc)).astimezone(timezone.utc)
    rows = c.execute("SELECT id, starts_at, status, created_at FROM meetings WHERE status IN ('pending','accepted')").fetchall()
    for row in rows:
        try:
            starts_utc = datetime.fromisoformat(row['starts_at']).astimezone(timezone.utc)
        except Exception:
            continue
        if row['status'] == 'pending':
            if starts_utc <= now_utc:
                c.execute(
                    "UPDATE meetings SET status='expired', cancel_reason='start_time_passed', reason='Время встречи прошло' WHERE id=?",
                    (row['id'],),
                )
            elif row['created_at']:
                try:
                    created_utc = datetime.fromisoformat(row['created_at']).astimezone(timezone.utc)
                    if (now_utc - created_utc) > timedelta(hours=24):
                        c.execute(
                            "UPDATE meetings SET status='expired', cancel_reason='request_expired_24h', reason='Истёк срок ожидания ответа (24 часа)' WHERE id=?",
                            (row['id'],),
                        )
                except Exception:
                    pass
        elif row['status'] == 'accepted':
            if (starts_utc + timedelta(minutes=30)) <= now_utc:
                c.execute("UPDATE meetings SET status='completed' WHERE id=?", (row['id'],))


def _booked_tables_for_slot(c, start: datetime, exclude_id: str | None = None) -> set[str]:
    end = start + timedelta(minutes=30)
    booked: set[str] = set()
    for row in c.execute("SELECT id, table_id, starts_at FROM meetings WHERE status IN ('pending','accepted') AND table_id!=''"):
        if row['id'] == exclude_id:
            continue
        try:
            prev = datetime.fromisoformat(row['starts_at'])
        except Exception:
            continue
        if start < prev + timedelta(minutes=30) and end > prev:
            booked.add(row['table_id'])
    return booked


def _person_available_in_intervals(c, pid: str, start: datetime, end: datetime) -> bool:
    row = c.execute(
        'SELECT data, explicit_empty FROM meeting_availability WHERE person_id=?',
        (pid,),
    ).fetchone()
    if row and row['explicit_empty']:
        return False
    intervals = available_intervals(c, pid)
    if not intervals:
        return True
    start_utc = start.astimezone(timezone.utc)
    end_utc = end.astimezone(timezone.utc)
    parsed: list[tuple[datetime, datetime]] = []
    for iv in intervals:
        try:
            iv_start = datetime.fromisoformat(str(iv.get('start', ''))).astimezone(timezone.utc)
            iv_end = datetime.fromisoformat(str(iv.get('end', ''))).astimezone(timezone.utc)
            if iv_end > iv_start:
                parsed.append((iv_start, iv_end))
        except Exception:
            continue
    if not parsed:
        return False
    parsed.sort(key=lambda pair: pair[0])
    merged: list[tuple[datetime, datetime]] = [parsed[0]]
    for iv_s, iv_e in parsed[1:]:
        prev_s, prev_e = merged[-1]
        if iv_s <= prev_e:
            merged[-1] = (prev_s, max(prev_e, iv_e))
        else:
            merged.append((iv_s, iv_e))
    return any(iv_start <= start_utc and end_utc <= iv_end for iv_start, iv_end in merged)


def _location_requires_partnering_table(location: str) -> bool:
    """Return True when location refers to the partnering zone/table; custom venues skip table allocation (P1-37)."""
    low = (location or '').strip().casefold().replace('ё', 'е')
    if not low:
        return True
    return any(tok in low for tok in ('партнеринг', 'partnering', 'стол', 'table'))


def _next_free_active_table(c, start: datetime, *, exclude_id: str | None = None, skip_tables: set[str] | None = None) -> str | None:
    booked_tables = _booked_tables_for_slot(c, start, exclude_id=exclude_id)
    if skip_tables:
        booked_tables = booked_tables | skip_tables
    active_tables = c.execute(
        "SELECT table_id FROM meeting_tables WHERE is_active=1 "
        "ORDER BY CASE WHEN table_id LIKE 'table-%' THEN CAST(substr(table_id, 7) AS INTEGER) ELSE 999999 END, table_id"
    ).fetchall()
    for t in active_tables:
        if t['table_id'] not in booked_tables:
            return t['table_id']
    return None


def validate_meeting_slot(
    c,
    owner_id,
    person_id,
    start,
    exclude_id=None,
    table_id='',
    *,
    location: str = '',
    custom_location: bool = False,
    skip_tables: set[str] | None = None,
) -> str:
    """Validate 30-min MSK slot, summit dates, future time, participant availability, daily cap, overlaps, and table allocation (Matrix #9, P1-13, P1-37, P2-42)."""
    reconcile_meeting_statuses(c)
    start_msk = start.astimezone(MSK)
    if start_msk.minute not in (0, 30) or start_msk.second != 0 or start_msk.microsecond != 0:
        fail(422, 'Meeting start time must align to a 30-minute Moscow time slot (:00 or :30)')
    min_d, max_d = meeting_date_bounds()
    if not (min_d <= start_msk.date() <= max_d):
        fail(422, f'Meeting date must be within summit dates ({min_d.isoformat()}..{max_d.isoformat()})')
    if start_msk.astimezone(timezone.utc) <= datetime.now(timezone.utc):
        fail(422, 'Meeting start time must be in the future')
    slot_date = start_msk.strftime('%Y-%m-%d')
    slot_time = start_msk.strftime('%H:%M')
    end = start_msk + timedelta(minutes=30)
    for pid in (owner_id, person_id):
        if c.execute('SELECT 1 FROM user_availability_slots WHERE user_id=? LIMIT 1', (pid,)).fetchone():
            avail = c.execute(
                'SELECT is_available FROM user_availability_slots WHERE user_id=? AND slot_date=? AND slot_time=?',
                (pid, slot_date, slot_time),
            ).fetchone()
            if not avail or not avail['is_available']:
                fail(409, 'Participant is not available in the requested time slot')
        if not _person_available_in_intervals(c, pid, start_msk, end):
            fail(409, 'Participant is not available in the requested time slot')
        cap, _ = _person_availability_meta(c, pid)
        if cap is not None:
            same_day_count = 0
            for mrow in c.execute(
                "SELECT id, starts_at FROM meetings WHERE status IN ('pending','accepted') AND (owner_id=? OR person_id=?)",
                (pid, pid),
            ):
                if mrow['id'] == exclude_id:
                    continue
                try:
                    if datetime.fromisoformat(mrow['starts_at']).astimezone(MSK).strftime('%Y-%m-%d') == slot_date:
                        same_day_count += 1
                except Exception:
                    continue
            if same_day_count >= cap:
                fail(409, 'Daily meeting limit reached for this date')
    for row in c.execute("SELECT id,starts_at FROM meetings WHERE status IN ('pending','accepted') AND (owner_id IN (?,?) OR person_id IN (?,?))", (owner_id, person_id, owner_id, person_id)):
        previous = datetime.fromisoformat(row['starts_at'])
        if row['id'] != exclude_id and start_msk < previous + timedelta(minutes=30) and end > previous:
            fail(409, 'Selected time is already booked')
    booked_tables = _booked_tables_for_slot(c, start_msk, exclude_id=exclude_id)
    if skip_tables:
        booked_tables = booked_tables | skip_tables
    clean_table = (table_id or '').strip()
    if custom_location or clean_table.lower() in ('custom', 'none'):
        return ''
    if clean_table:
        table_row = c.execute('SELECT is_active FROM meeting_tables WHERE table_id=?', (clean_table,)).fetchone()
        if not table_row or not table_row['is_active']:
            fail(422, 'Unknown or inactive meeting table')
        if clean_table in booked_tables:
            fail(409, 'Selected table is already booked for this time slot')
        return clean_table
    if location and not _location_requires_partnering_table(location):
        return ''
    # Atomically allocate the first free active server table in meeting_tables.
    chosen = _next_free_active_table(c, start_msk, exclude_id=exclude_id, skip_tables=skip_tables)
    if chosen:
        return chosen
    fail(409, 'No free meeting tables available for this time slot')


@app.get('/api/v1/meeting-tables')
def list_meeting_tables(starts_at: datetime | None = Query(default=None), user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        tables = c.execute(
            "SELECT table_id, label, zone, capacity, is_active FROM meeting_tables WHERE is_active=1 "
            "ORDER BY CASE WHEN table_id LIKE 'table-%' THEN CAST(substr(table_id, 7) AS INTEGER) ELSE 999999 END, table_id"
        ).fetchall()
        booked: set[str] = set()
        if starts_at is not None:
            if starts_at.tzinfo is None:
                fail(422, 'Timezone is required')
            booked = _booked_tables_for_slot(c, starts_at)
    items = []
    for t in tables:
        item = {
            'table_id': t['table_id'],
            'label': t['label'],
            'zone': t['zone'],
            'capacity': t['capacity'],
            'is_active': bool(t['is_active']),
        }
        if starts_at is not None:
            item['available'] = t['table_id'] not in booked
        items.append(item)
    return {'items': items}


@app.get('/api/v1/meetings/tables/available')
def available_meeting_tables(
    slot_date: str | None = Query(default=None, alias='date', pattern=r'^\d{4}-\d{2}-\d{2}$'),
    slot_time: str | None = Query(default=None, alias='time', pattern=r'^\d{2}:\d{2}$'),
    starts_at: datetime | None = Query(default=None),
    user=Depends(require_onboarded_user),
):
    """Return currently free active meeting tables for a 30-min Moscow slot (Matrix #9)."""
    if starts_at is not None:
        if starts_at.tzinfo is None:
            fail(422, 'Timezone is required')
        target = starts_at.astimezone(MSK)
    elif slot_date and slot_time:
        try:
            d = date.fromisoformat(slot_date)
            hh, mm = int(slot_time[:2]), int(slot_time[3:])
            target = datetime(d.year, d.month, d.day, hh, mm, tzinfo=MSK)
        except ValueError:
            fail(422, 'Invalid date or time')
    else:
        fail(422, 'Specify either date and time (Moscow) or starts_at')
    if target.minute not in (0, 30) or target.second != 0 or target.microsecond != 0:
        fail(422, 'Slot time must align to :00 or :30 Moscow time')
    min_d, max_d = meeting_date_bounds()
    if not (min_d <= target.date() <= max_d):
        fail(422, f'Date must be within summit dates ({min_d.isoformat()}..{max_d.isoformat()})')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        tables = c.execute(
            "SELECT table_id, label, zone, capacity, is_active FROM meeting_tables WHERE is_active=1 "
            "ORDER BY CASE WHEN table_id LIKE 'table-%' THEN CAST(substr(table_id, 7) AS INTEGER) ELSE 999999 END, table_id"
        ).fetchall()
        booked = _booked_tables_for_slot(c, target)
    free_items = [
        {
            'table_id': t['table_id'],
            'label': t['label'],
            'zone': t['zone'],
            'capacity': t['capacity'],
            'is_active': True,
            'available': True,
        }
        for t in tables
        if t['table_id'] not in booked
    ]
    return {
        'date': target.strftime('%Y-%m-%d'),
        'time': target.strftime('%H:%M'),
        'starts_at': target.isoformat(),
        'items': free_items,
        'available_count': len(free_items),
        'total_active': len(tables),
    }


@app.put('/api/v1/admin/meeting-tables/{table_id}')
def upsert_meeting_table(table_id: str, data: MeetingTableUpdate, request: Request, user=Depends(require_admin_write)):
    return _upsert_meeting_table(table_id, data, user=user, request=request)


@app.put('/admin/api/meeting-tables/{table_id}')
def admin_upsert_meeting_table(table_id: str, data: MeetingTableUpdate, request: Request, user=Depends(admin)):
    return _upsert_meeting_table(table_id, data, user=user, request=request)


def _upsert_meeting_table(table_id: str, data: MeetingTableUpdate, user: dict | None = None, request: Request | None = None):
    clean_id = table_id.strip()
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', clean_id):
        fail(422, 'Invalid table_id')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute(
            'INSERT INTO meeting_tables(table_id,label,zone,capacity,is_active) VALUES(?,?,?,?,?) '
            'ON CONFLICT(table_id) DO UPDATE SET label=excluded.label, zone=excluded.zone, capacity=excluded.capacity, is_active=excluded.is_active',
            (clean_id, data.label, data.zone, data.capacity, int(data.is_active)),
        )
        if user is not None:
            log_admin_audit(
                c, user['id'], user['role'], 'meeting_table.upsert', 'meeting_table', clean_id,
                request=request, details={'label': data.label, 'zone': data.zone, 'capacity': data.capacity, 'is_active': data.is_active},
            )
        row = c.execute('SELECT table_id, label, zone, capacity, is_active FROM meeting_tables WHERE table_id=?', (clean_id,)).fetchone()
    return {
        'table_id': row['table_id'],
        'label': row['label'],
        'zone': row['zone'],
        'capacity': row['capacity'],
        'is_active': bool(row['is_active']),
    }


def _availability_slots_list(c, user_id: str):
    rows = c.execute(
        'SELECT slot_date, slot_time, is_available FROM user_availability_slots WHERE user_id=? ORDER BY slot_date, slot_time',
        (user_id,),
    ).fetchall()
    if rows:
        return [{'slot_date': r['slot_date'], 'slot_time': r['slot_time'], 'is_available': bool(r['is_available'])} for r in rows]
    ma_row = c.execute('SELECT data, explicit_empty FROM meeting_availability WHERE person_id=?', (user_id,)).fetchone()
    if ma_row:
        if ma_row['explicit_empty']:
            min_d, max_d = meeting_date_bounds()
            out = []
            cur = min_d
            while cur <= max_d:
                out.append({'slot_date': cur.isoformat(), 'slot_time': '09:00', 'is_available': False})
                cur += timedelta(days=1)
            return out
        intervals = json.loads(ma_row['data']) if ma_row['data'] else []
        return [{'slot_date': d, 'slot_time': t, 'is_available': bool(ok)} for d, t, ok in _intervals_to_slots(intervals)]
    return []


@app.get('/api/v1/availability/me')
def get_my_availability_slots(user=Depends(require_onboarded_user)):
    with db() as c:
        cap, _ = _person_availability_meta(c, user['id'])
        return {'user_id': user['id'], 'slots': _availability_slots_list(c, user['id']), 'daily_cap': cap}


@app.put('/api/v1/availability/me')
def set_my_availability_slots(data: AvailabilitySlotsUpdate, user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        prev_cap, _ = _person_availability_meta(c, user['id'])
        cap = data.daily_cap if data.daily_cap is not None else prev_cap
        c.execute('DELETE FROM user_availability_slots WHERE user_id=?', (user['id'],))
        for item in data.slots:
            c.execute(
                'INSERT INTO user_availability_slots(user_id,slot_date,slot_time,is_available) VALUES(?,?,?,?) '
                'ON CONFLICT(user_id,slot_date,slot_time) DO UPDATE SET is_available=excluded.is_available',
                (user['id'], item.slot_date, item.slot_time, int(item.is_available)),
            )
        # Keep meeting_availability synchronized with user_availability_slots (P1-13, P2-42).
        if not data.slots:
            if cap is not None:
                c.execute(
                    "INSERT INTO meeting_availability(person_id,data,daily_cap,explicit_empty) VALUES(?,'[]',?,0) "
                    "ON CONFLICT(person_id) DO UPDATE SET data='[]', daily_cap=excluded.daily_cap, explicit_empty=0",
                    (user['id'], cap),
                )
            else:
                c.execute('DELETE FROM meeting_availability WHERE person_id=?', (user['id'],))
        else:
            derived_intervals = _slots_to_intervals([item.model_dump() for item in data.slots])
            explicit_empty = 1 if not derived_intervals else 0
            c.execute(
                'INSERT INTO meeting_availability(person_id,data,daily_cap,explicit_empty) VALUES(?,?,?,?) '
                'ON CONFLICT(person_id) DO UPDATE SET data=excluded.data, daily_cap=excluded.daily_cap, explicit_empty=excluded.explicit_empty',
                (user['id'], json.dumps(derived_intervals), cap, explicit_empty),
            )
        return {'user_id': user['id'], 'slots': _availability_slots_list(c, user['id']), 'daily_cap': cap}


@app.get('/api/v1/availability/{user_id}')
def get_user_availability_slots(user_id: str, user=Depends(require_onboarded_user)):
    with db() as c:
        if user_id != user['id']:
            if user_id in ('admin', VIEWER_ID) or not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (user_id,)).fetchone():
                fail(404, 'Participant not found')
            if blocked_pair(c, user['id'], user_id):
                fail(403, 'User is blocked')
        elif not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (user_id,)).fetchone():
            fail(404, 'Participant not found')
        cap, _ = _person_availability_meta(c, user_id)
        return {'user_id': user_id, 'slots': _availability_slots_list(c, user_id), 'daily_cap': cap}


@app.get('/api/v1/meeting-availability')
def get_availability(user=Depends(require_onboarded_user)):
    with db() as c:
        items = available_intervals(c, user['id'])
        cap, unavailable_all = _person_availability_meta(c, user['id'])
        result: dict = {'items': items}
        if cap is not None:
            result['daily_cap'] = cap
        if unavailable_all:
            result['unavailable_all'] = True
        return result


@app.put('/api/v1/meeting-availability')
def set_availability(data: Availability,user=Depends(require_onboarded_user)):
    items = [item.model_dump(mode='json') for item in data.items]
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        prev_cap, _ = _person_availability_meta(c, user['id'])
        cap = data.daily_cap if data.daily_cap is not None else prev_cap
        explicit_empty = 1 if len(items) == 0 else 0
        c.execute(
            'INSERT INTO meeting_availability(person_id,data,daily_cap,explicit_empty) VALUES(?,?,?,?) '
            'ON CONFLICT(person_id) DO UPDATE SET data=excluded.data, daily_cap=excluded.daily_cap, explicit_empty=excluded.explicit_empty',
            (user['id'], json.dumps(items), cap, explicit_empty),
        )
        # Keep user_availability_slots synchronized with meeting_availability (P1-13, P2-42).
        c.execute('DELETE FROM user_availability_slots WHERE user_id=?', (user['id'],))
        if items:
            expanded = _intervals_to_slots(items)
            if expanded:
                c.executemany(
                    'INSERT OR REPLACE INTO user_availability_slots(user_id,slot_date,slot_time,is_available) VALUES(?,?,?,?)',
                    [(user['id'], d, t, avail) for d, t, avail in expanded],
                )
            else:
                min_d, _ = meeting_date_bounds()
                c.execute(
                    "INSERT OR REPLACE INTO user_availability_slots(user_id,slot_date,slot_time,is_available) VALUES(?,?,'09:00',0)",
                    (user['id'], min_d.isoformat()),
                )
        else:
            min_d, max_d = meeting_date_bounds()
            cur = min_d
            while cur <= max_d:
                c.execute(
                    "INSERT OR REPLACE INTO user_availability_slots(user_id,slot_date,slot_time,is_available) VALUES(?,?,'09:00',0)",
                    (user['id'], cur.isoformat()),
                )
                cur += timedelta(days=1)
    result: dict = {'items': items}
    if cap is not None:
        result['daily_cap'] = cap
    if explicit_empty:
        result['unavailable_all'] = True
    return result


@app.get('/api/v1/meeting-options')
def meeting_options(person_id: str=Query(min_length=1,max_length=100),user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        if person_id == user['id'] or person_id in ('admin', VIEWER_ID) or not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (person_id,)).fetchone():
            fail(422,'Invalid participant')
        if blocked_pair(c, user['id'], person_id):
            fail(403, 'User is blocked')
        busy=[]
        for row in c.execute("SELECT starts_at FROM meetings WHERE status IN ('pending','accepted') AND (owner_id IN (?,?) OR person_id IN (?,?))",(person_id,user['id'],person_id,user['id'])):
            start=datetime.fromisoformat(row['starts_at']).astimezone(MSK)
            busy.append({'start':start.isoformat(),'end':(start+timedelta(minutes=30)).isoformat()})
        self_cap, self_unavail = _person_availability_meta(c, user['id'])
        peer_cap, peer_unavail = _person_availability_meta(c, person_id)
        return {
            'busy': busy,
            'available': {'self': available_intervals(c, user['id']), 'peer': available_intervals(c, person_id)},
            'unavailable_all': {'self': self_unavail, 'peer': peer_unavail},
            'daily_cap': {'self': self_cap, 'peer': peer_cap},
        }


@app.get('/api/v1/meetings')
def meetings(user=Depends(require_onboarded_user)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        rows = [dict(r) for r in c.execute('SELECT * FROM meetings WHERE owner_id=? OR person_id=? ORDER BY starts_at',(user['id'],user['id']))]
        rows.sort(key=lambda r: datetime.fromisoformat(r['starts_at']).astimezone(timezone.utc) if r.get('starts_at') else datetime.min.replace(tzinfo=timezone.utc))
        return rows


@app.post('/api/v1/meetings',status_code=201)
def create_meeting(data: Meeting,user=Depends(require_onboarded_user)):
    canonical_start = _canonical_meeting_start(data.starts_at)
    explicit_table = (data.table_id or '').strip()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if data.person_id == user['id'] or data.person_id in ('admin', VIEWER_ID) or not c.execute(f"SELECT 1 FROM people WHERE id=? AND {_directory_visibility_sql()}", (data.person_id,)).fetchone():
            fail(422,'Invalid participant')
        if blocked_pair(c, user['id'], data.person_id):
            fail(403, 'User is blocked')
        tried_tables: set[str] = set()
        mid = secrets.token_hex(16)
        now_iso = datetime.now(timezone.utc).isoformat()
        while True:
            allocated_table = validate_meeting_slot(
                c, user['id'], data.person_id, data.starts_at,
                table_id=explicit_table,
                location=data.location,
                custom_location=data.custom_location,
                skip_tables=tried_tables,
            )
            try:
                c.execute(
                    'INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,message,table_id,created_at,cancel_reason) VALUES(?,?,?,?,?,?,?,?,?,?,?)',
                    (mid,user['id'],data.person_id,canonical_start,data.location,data.title,'pending',data.message,allocated_table,now_iso,''),
                )
                break
            except sqlite3.IntegrityError:
                if explicit_table or not allocated_table:
                    fail(409, 'Selected table is already booked for this time slot')
                tried_tables.add(allocated_table)
                if len(tried_tables) >= 64:
                    fail(409, 'No free meeting tables available for this time slot')
        add_notification(c, data.person_id, 'meeting', f"Новая встреча от {user['name']}", data.title, 'meeting', mid, actor_id=user['id'])
        created = dict(c.execute('SELECT * FROM meetings WHERE id=?',(mid,)).fetchone())
    _publish_meeting_events([(mid, user['id'], data.person_id, 'pending', 'created')])
    return created


@app.post('/api/v1/meetings/{meeting_id}/counter',status_code=201)
def counter_meeting(meeting_id: str,data: MeetingCounter,user=Depends(require_onboarded_user)):
    canonical_start = _canonical_meeting_start(data.starts_at)
    explicit_table = (data.table_id or '').strip()
    error: tuple[int, str] | None = None
    result = None
    sse_events: list[tuple[str, str, str, str, str]] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)',(meeting_id,user['id'],user['id'])).fetchone()
        if not row:
            error = (404, 'Not found')
        elif row['status'] != 'pending':
            error = (409, 'Only pending meetings can be rescheduled')
        else:
            other = row['person_id'] if row['owner_id'] == user['id'] else row['owner_id']
            other_row = c.execute("SELECT active, deleted FROM people WHERE id=?", (other,)).fetchone()
            if not other_row or not other_row['active'] or other_row['deleted']:
                error = (409, 'Participant account is inactive or deleted')
            elif blocked_pair(c, user['id'], other):
                error = (403, 'User is blocked')
            else:
                tried_tables: set[str] = set()
                try:
                    allocated_table = validate_meeting_slot(
                        c, user['id'], other, data.starts_at, meeting_id,
                        table_id=explicit_table,
                        location=data.location,
                        custom_location=data.custom_location,
                        skip_tables=tried_tables,
                    )
                except HTTPException as exc:
                    error = (exc.status_code, str(exc.detail))
                else:
                    reason = 'Предложено другое время'
                    closed_status = 'cancelled' if row['owner_id'] == user['id'] else 'declined'
                    c.execute('UPDATE meetings SET status=?, reason=?, cancel_reason=? WHERE id=?',(closed_status,reason,reason,meeting_id))
                    mid = secrets.token_hex(16)
                    now_iso = datetime.now(timezone.utc).isoformat()
                    while True:
                        try:
                            c.execute(
                                'INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,message,table_id,created_at,cancel_reason) VALUES(?,?,?,?,?,?,?,?,?,?,?)',
                                (mid,user['id'],other,canonical_start,data.location,data.title,'pending',data.message,allocated_table,now_iso,''),
                            )
                            break
                        except sqlite3.IntegrityError:
                            if explicit_table or not allocated_table:
                                fail(409, 'Selected table is already booked for this time slot')
                            tried_tables.add(allocated_table)
                            allocated_table = validate_meeting_slot(
                                c, user['id'], other, data.starts_at, meeting_id,
                                table_id='',
                                location=data.location,
                                custom_location=data.custom_location,
                                skip_tables=tried_tables,
                            )
                    add_notification(c, other, 'meeting', f"{user['name']} предлагает другое время", data.title, 'meeting', mid, actor_id=user['id'])
                    result = dict(c.execute('SELECT * FROM meetings WHERE id=?',(mid,)).fetchone())
                    sse_events.append((mid, user['id'], other, 'pending', 'countered'))
    # Raise after commit so reconcile_meeting_statuses expiry updates are NEVER rolled back!
    if error is not None:
        fail(*error)
    _publish_meeting_events(sse_events)
    return result


def _cancel_meeting_clean(meeting_id: str, reason: str | None, user: dict):
    sse_events: list[tuple[str, str, str, str, str]] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)', (meeting_id, user['id'], user['id'])).fetchone()
        if not row:
            fail()
        # Idempotent for already closed meetings to avoid 409 mismatches between PWA and KMP retries.
        if row['status'] in ('cancelled', 'declined', 'expired', 'completed'):
            return dict(row)
        is_owner = user['id'] == row['owner_id']
        clean_reason = (reason or '').strip()[:500]
        if row['status'] == 'pending':
            desired = 'cancelled' if is_owner else 'declined'
            final_reason = clean_reason
        else:
            desired = 'cancelled'
            final_reason = clean_reason or 'Отменено участником'
        c.execute('UPDATE meetings SET status=?, reason=?, cancel_reason=? WHERE id=?', (desired, final_reason, final_reason, meeting_id))
        other = row['person_id'] if is_owner else row['owner_id']
        title = f"{user['name']} отклонил(а) встречу" if desired == 'declined' else f"{user['name']} отменил(а) встречу"
        add_notification(c, other, 'meeting', title, row['title'], 'meeting', meeting_id, actor_id=user['id'])
        result = dict(c.execute('SELECT * FROM meetings WHERE id=?', (meeting_id,)).fetchone())
        sse_events.append((meeting_id, row['owner_id'], row['person_id'], desired, desired))
    _publish_meeting_events(sse_events)
    return result


@app.post('/api/v1/meetings/{meeting_id}/cancel')
def cancel_meeting_post(meeting_id: str, data: MeetingCancelBody | None = None, reason: str | None = Query(default=None, max_length=500), user=Depends(require_onboarded_user)):
    effective_reason = (data.reason if data and data.reason else None) or reason
    return _cancel_meeting_clean(meeting_id, effective_reason, user)


@app.delete('/api/v1/meetings/{meeting_id}')
def cancel_meeting_delete(meeting_id: str, reason: str | None = Query(default=None, max_length=500), user=Depends(require_onboarded_user)):
    return _cancel_meeting_clean(meeting_id, reason, user)


@app.patch('/api/v1/meetings/{meeting_id}')
def patch_meeting(meeting_id: str,data: MeetingPatch,user=Depends(require_onboarded_user)):
    error: tuple[int, str] | None = None
    result = None
    sse_events: list[tuple[str, str, str, str, str]] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        reconcile_meeting_statuses(c)
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)',(meeting_id,user['id'],user['id'])).fetchone()
        if not row:
            error = (404, 'Not found')
        elif row['status'] in ('cancelled','declined','expired','completed'):
            error = (409, 'Meeting is closed')
        else:
            is_owner = user['id'] == row['owner_id']
            desired = data.status
            if row['status'] == 'pending':
                if is_owner and desired != 'cancelled':
                    error = (403, 'Only invitees accept or decline; only owners can withdraw')
                elif not is_owner and desired == 'cancelled':
                    error = (403, 'Invitees can accept or decline; owners withdraw')
            elif row['status'] == 'accepted':
                if desired != 'cancelled':
                    error = (409, 'Only cancellation is available for an accepted meeting')
            reason = (data.reason or '').strip()
            if error is None:
                if desired in ('declined','cancelled'):
                    if row['status'] == 'accepted' and not reason:
                        error = (422, 'Cancellation reason is required')
                elif reason:
                    error = (422, 'Reason is only allowed when declining or cancelling')
            if error is None:
                other = row['person_id'] if row['owner_id'] == user['id'] else row['owner_id']
                canonical_start = row['starts_at']
                allocated_table = (row['table_id'] or '').strip()
                if desired == 'accepted':
                    if blocked_pair(c, row['owner_id'], row['person_id']):
                        error = (403, 'User is blocked')
                    else:
                        other_row = c.execute('SELECT active, deleted FROM people WHERE id=?', (other,)).fetchone()
                        if not other_row or not other_row['active'] or other_row['deleted']:
                            error = (409, 'Participant account is inactive or deleted')
                        else:
                            start_dt = datetime.fromisoformat(row['starts_at'])
                            canonical_start = _canonical_meeting_start(start_dt)
                            is_custom_loc = (not allocated_table) and (not _location_requires_partnering_table(row['location'] or ''))
                            # If the pre-allocated table was deactivated or taken, seamlessly reallocate a free active table (or return clean 409).
                            candidate_table = allocated_table
                            if candidate_table:
                                tbl_row = c.execute('SELECT is_active FROM meeting_tables WHERE table_id=?', (candidate_table,)).fetchone()
                                booked = _booked_tables_for_slot(c, start_dt, exclude_id=row['id'])
                                if not tbl_row or not tbl_row['is_active'] or candidate_table in booked:
                                    candidate_table = ''
                            tried_tables: set[str] = set()
                            while True:
                                try:
                                    allocated_table = validate_meeting_slot(
                                        c, row['owner_id'], row['person_id'], start_dt, row['id'],
                                        table_id=candidate_table,
                                        location=row['location'] or '',
                                        custom_location=is_custom_loc,
                                        skip_tables=tried_tables,
                                    )
                                except HTTPException as exc:
                                    error = (exc.status_code, str(exc.detail))
                                    break
                                try:
                                    c.execute(
                                        'UPDATE meetings SET status=?, reason=?, cancel_reason=?, table_id=?, starts_at=? WHERE id=?',
                                        (desired, '', '', allocated_table, canonical_start, meeting_id),
                                    )
                                    break
                                except sqlite3.IntegrityError:
                                    if not allocated_table:
                                        error = (409, 'No free meeting tables available for this time slot')
                                        break
                                    tried_tables.add(allocated_table)
                                    candidate_table = ''
                                    if len(tried_tables) >= 64:
                                        error = (409, 'No free meeting tables available for this time slot')
                                        break
                else:
                    final_reason = reason if desired in ('declined','cancelled') else ''
                    c.execute(
                        'UPDATE meetings SET status=?, reason=?, cancel_reason=?, table_id=? WHERE id=?',
                        (desired, final_reason, final_reason, allocated_table, meeting_id),
                    )
                if error is None:
                    titles = {
                        'accepted': f"{user['name']} подтвердил(а) встречу",
                        'declined': f"{user['name']} отклонил(а) встречу",
                        'cancelled': f"{user['name']} отменил(а) встречу",
                    }
                    add_notification(c, other, 'meeting', titles.get(desired, 'Статус встречи изменён'), row['title'], 'meeting', meeting_id, actor_id=user['id'])
                    result = dict(c.execute('SELECT * FROM meetings WHERE id=?',(meeting_id,)).fetchone())
                    sse_events.append((meeting_id, row['owner_id'], row['person_id'], desired, desired))
    # Raise after commit so reconcile_meeting_statuses expiry updates are NEVER rolled back!
    if error is not None:
        fail(*error)
    _publish_meeting_events(sse_events)
    return result


class Favorite(Model):
    kind: Literal['sessions','people','posts','partners']
    item_id: str = Field(min_length=1,max_length=100)


class Favorites(Model):
    items: list[Favorite] = Field(max_length=1000)


@app.get('/api/v1/favorites')
def favorites(user=Depends(current)):
    gate = onboarding_gate_enabled()
    with db() as c:
        allow_people = True
        if gate and user.get('role') not in ('admin', 'organizer'):
            me_row = c.execute('SELECT email_verified, profile_completed FROM people WHERE id=?', (user['id'],)).fetchone()
            allow_people = bool(me_row and me_row['email_verified'] and me_row['profile_completed'])
        rows = c.execute('SELECT kind,item_id FROM favorites WHERE person_id=? ORDER BY kind,item_id',(user['id'],)).fetchall()
        items = []
        for r in rows:
            if r['kind'] == 'people':
                if not allow_people:
                    continue
                pid = r['item_id']
                if pid in ('admin', VIEWER_ID) or pid == user['id']:
                    continue
                if blocked_pair(c, user['id'], pid):
                    continue
                p_row = c.execute('SELECT * FROM people WHERE id=?', (pid,)).fetchone()
                if p_row and not _row_visible_in_directory(p_row):
                    continue
            items.append({'kind': r['kind'], 'item_id': r['item_id']})
        return {'items': items}


@app.put('/api/v1/favorites')
def set_favorites(data: Favorites,user=Depends(current)):
    if any(item.kind == 'people' for item in data.items):
        _ensure_onboarded(user)
    published_labels = ('PUBLISHED', 'ARCHIVE2026', 'ADAPTED2027')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        for item in data.items:
            if item.kind=='people':
                if item.item_id == user['id'] or item.item_id in ('admin', VIEWER_ID):
                    fail(422, 'Invalid favorite person')
                person_row = c.execute(f"SELECT role FROM people WHERE id=? AND {_directory_visibility_sql()}", (item.item_id,)).fetchone()
                if person_row:
                    if blocked_pair(c, user['id'], item.item_id):
                        fail(403, 'User is blocked')
                else:
                    spk_row = c.execute("SELECT data FROM content WHERE kind='speakers' AND id=?", (item.item_id,)).fetchone()
                    if not spk_row or json.loads(spk_row['data']).get('label') not in published_labels:
                        fail(422, 'Unknown favorite item')
            else:
                row = c.execute('SELECT data FROM content WHERE kind=? AND id=?', (item.kind, item.item_id)).fetchone()
                if not row or json.loads(row['data']).get('label') not in published_labels:
                    fail(422, 'Unknown favorite item')
        c.execute('DELETE FROM favorites WHERE person_id=?',(user['id'],))
        c.executemany('INSERT OR IGNORE INTO favorites VALUES(?,?,?)',[(user['id'],i.kind,i.item_id) for i in data.items])
    return favorites(user)


class SchedulePatch(Model):
    included: bool


@app.put('/api/v1/schedule/{session_id}')
def set_schedule_override(session_id: str, data: SchedulePatch, user=Depends(current)):
    with db() as c:
        record = next((item for item in active_sessions(c) if item.get('id') == session_id), None)
        if record is None:
            fail(404, 'Session not found')
        c.execute(
            'INSERT INTO schedule_overrides(person_id,session_id,included,updated_at) VALUES(?,?,?,?) '
            'ON CONFLICT(person_id,session_id) DO UPDATE SET included=excluded.included, updated_at=excluded.updated_at',
            (user['id'], session_id, int(data.included), datetime.now(timezone.utc).isoformat()),
        )
        interests, favorite_ids, overrides = user_schedule_context(c, user['id'])
        return session_view(record, user['id'], interests, favorite_ids, overrides)


def require_session(c,sid):
    row = c.execute("SELECT data FROM content WHERE kind='sessions' AND id=?",(sid,)).fetchone()
    if not row or json.loads(row['data']).get('label') not in ('PUBLISHED','ARCHIVE2026','ADAPTED2027'):
        fail()


@app.post('/api/v1/sessions/{session_id}/questions',status_code=201)
def question(session_id: str,data: Text,user=Depends(current)):
    with db() as c:
        require_session(c,session_id)
        qid = secrets.token_hex(16)
        now = datetime.now().astimezone().isoformat()
        c.execute('INSERT INTO questions(id,person_id,session_id,text,created_at,updated_at) VALUES(?,?,?,?,?,?)',(qid,user['id'],session_id,data.text,now,now))
        return dict(c.execute('SELECT * FROM questions WHERE id=?',(qid,)).fetchone())


@app.get('/api/v1/sessions/{session_id}/questions')
def own_questions(session_id: str,limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(current)):
    with db() as c:
        require_session(c,session_id)
        return [dict(r) for r in c.execute('SELECT * FROM questions WHERE session_id=? AND person_id=? ORDER BY created_at,id LIMIT ? OFFSET ?',(session_id,user['id'],limit,offset))]


class Rating(Model):
    value: int = Field(ge=1,le=5,strict=True)


@app.put('/api/v1/sessions/{session_id}/rating')
def rating(session_id: str,data: Rating,user=Depends(current)):
    now_iso = datetime.now().astimezone().isoformat()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        require_session(c,session_id)
        c.execute(
            'INSERT INTO ratings(person_id,session_id,value,updated_at) VALUES(?,?,?,?) '
            'ON CONFLICT(person_id,session_id) DO UPDATE SET value=excluded.value,updated_at=excluded.updated_at',
            (user['id'],session_id,data.value,now_iso),
        )
        if _table_exists(c, 'session_ratings'):
            c.execute(
                "INSERT INTO session_ratings(session_id,person_id,stars,comment,created_at,updated_at) VALUES(?,?,?,'',?,?) "
                'ON CONFLICT(session_id,person_id) DO UPDATE SET stars=excluded.stars, updated_at=excluded.updated_at',
                (session_id, user['id'], data.value, now_iso, now_iso),
            )
    return {'session_id':session_id,'value':data.value,'user_rating':data.value,'stars':data.value}


@app.get('/admin',include_in_schema=False)
def admin_page():
    return FileResponse(ROOT / 'static/admin.html')


@app.post('/admin/login')
def admin_login(data: Login,request: Request,response: Response):
    if request.headers.get('origin') and request.headers['origin'] != str(request.base_url).rstrip('/'):
        fail(403,'Cross-origin login denied')
    rate_limit(request,'admin-login')
    user, stored_hash, stored_key = _authenticate_code_row(data.code)
    if user['role'] not in ('admin','organizer','viewer'):
        fail(403,'Organizer access required')
    token,csrf = issue(user['id'],'web',expected_code_hash=stored_hash,expected_code_key=stored_key)
    with db() as c:
        log_admin_audit(c, user['id'], user['role'], 'admin.login', 'session', user['id'], request=request)
    secure_cookie = os.getenv('COOKIE_SECURE', 'true').lower() == 'true'
    response.set_cookie(COOKIE, token, httponly=True, secure=secure_cookie, samesite='strict', max_age=TOKEN_TTL, path='/admin')
    response.set_cookie(COOKIE_V1_ADMIN, token, httponly=True, secure=secure_cookie, samesite='strict', max_age=TOKEN_TTL, path='/api/v1/admin')
    return {'csrf_token': csrf, 'profile': user}


@app.post('/admin/logout')
def logout(request: Request, response: Response, user=Depends(admin)):
    cookie_val = _admin_cookie_from_request(request)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM tokens WHERE hash=?', (digest(cookie_val),))
        log_admin_audit(c, user['id'], user['role'], 'admin.logout', 'session', user['id'], request=request)
    response.delete_cookie(COOKIE, path='/admin')
    response.delete_cookie(COOKIE_V1_ADMIN, path='/api/v1/admin')
    return {'ok': True}


@app.get('/admin/api/session')
def admin_session(user=Depends(admin)):
    return {'profile':user}


class Participant(Model):
    registration_key: UUID | None = None
    first_name: str = Field(default='', max_length=100)
    patronymic: str = Field(default='', max_length=100)
    send_email: bool = False
    last_name: str = Field(default='', max_length=100)
    recovery_email: str = Field(default='', max_length=254)
    _email = field_validator('recovery_email')(recovery_address)

    name: str = Field(min_length=1,max_length=160)
    company: str = Field(default='',max_length=200)
    position: str = Field(default='',max_length=200)
    bio: str = Field(default='',max_length=4000)
    role: Literal['attendee','organizer'] = 'attendee'
    avatar_url: str = Field(default='', max_length=128)
    publish_in_directory: bool | None = None

    _avatar = field_validator('avatar_url')(controlled_avatar)


class ParticipantPatch(ProfilePatch):
    first_name: str | None = Field(default=None, max_length=100)
    patronymic: str | None = Field(default=None, max_length=100)
    last_name: str | None = Field(default=None, max_length=100)
    recovery_email: str | None = Field(default=None, max_length=254)

    @field_validator('recovery_email')
    @classmethod
    def validate_recovery_email(cls, value):
        return recovery_address(value) if value is not None else None

    avatar_url: str | None = Field(default=None, max_length=128)

    @field_validator('avatar_url')
    @classmethod
    def validate_avatar(cls, value):
        return controlled_avatar(value) if value is not None else None

    active: bool | None = None
    role: Literal['attendee','organizer'] | None = None
    publish_in_directory: bool | None = None


def _admin_participant_directory_flags(row) -> dict:
    keys = set(row.keys())
    email_verified = bool(row['email_verified']) if 'email_verified' in keys else False
    profile_completed = bool(row['profile_completed']) if 'profile_completed' in keys else False
    active = bool(row['active']) if 'active' in keys else True
    deleted = bool(row['deleted']) if 'deleted' in keys else False
    role = row['role'] if 'role' in keys else ''
    in_directory = bool(
        active
        and not deleted
        and (
            not onboarding_gate_enabled()
            or (email_verified and profile_completed)
            or role == 'organizer'
        )
    )
    return {
        'email_verified': email_verified,
        'profile_completed': profile_completed,
        'in_directory': in_directory,
    }


def new_code(c):
    for _ in range(50):
        code = f'{secrets.randbelow(1000000):06d}'
        if not c.execute('SELECT 1 FROM people WHERE code_key=?',(credential_key(code),)).fetchone():
            return code
    fail(503,'Unable to allocate access code')


def admin_response(c, data):
    revision = c.execute("SELECT value FROM metadata WHERE key='admin_revision'").fetchone()[0]
    return JSONResponse(data,headers={'X-SBS-Revision':revision})


@app.get('/admin/api/revision')
def admin_revision(user=Depends(admin)):
    with db() as c:
        return {'revision':c.execute("SELECT value FROM metadata WHERE key='admin_revision'").fetchone()[0]}


@app.get('/admin/api/participants')
def participants(user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, [{**profile(r), **_admin_participant_directory_flags(r), 'active':bool(r['active']),'last_name':r['last_name'],'recovery_email':r['recovery_email'],'first_name':r['first_name'],'patronymic':r['patronymic'],'code_available':bool(r['access_code_cipher']),'mail_status': dict(mail_row) if (mail_row := c.execute('SELECT id,status,updated_at,last_error FROM mail_outbox WHERE person_id=? ORDER BY created_at DESC LIMIT 1',(r['id'],)).fetchone()) else None} for r in c.execute("SELECT * FROM people WHERE deleted=0 AND id NOT IN ('admin','admin_viewer') ORDER BY name")])


@app.post('/admin/api/participants',status_code=201)
def create_participant(data: Participant, request: Request, user=Depends(admin)):
    if data.role=='organizer' and user['role']!='admin':
        fail(403,'Only admin can grant organizer access')
    created_pid = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        registration_key = str(data.registration_key) if data.registration_key else None
        fingerprint = digest(json.dumps(data.model_dump(exclude={'registration_key'}),sort_keys=True,ensure_ascii=False))
        if registration_key:
            existing = c.execute('SELECT * FROM people WHERE registration_key=?',(registration_key,)).fetchone()
            if existing:
                if existing['deleted']:
                    fail(409,'Эта регистрация была удалена. Создайте новую регистрацию.')
                if existing['registration_fingerprint'] != fingerprint:
                    fail(409,'Эта регистрация уже сохранена с другими данными. Обновите список участников.')
                latest = c.execute('SELECT id FROM mail_outbox WHERE person_id=? ORDER BY created_at DESC LIMIT 1',(existing['id'],)).fetchone()
                try:
                    unsealed_code = mail.unseal(existing['access_code_cipher'])
                except (InvalidToken, ValueError, TypeError):
                    fail(409, 'Для сохранённого профиля создайте новый код; прежний код восстановить нельзя.')
                return {'profile':profile(existing),'code':unsealed_code,'mail_id':latest['id'] if latest else None,**_admin_participant_directory_flags(existing)}
        email = ensure_unique_email(c, data.recovery_email)
        pid,code = secrets.token_hex(16),new_code(c)
        c.execute('INSERT INTO people(id,name,role,bio,company,position,avatar_url,code_hash,code_key,last_name,recovery_email) VALUES(?,?,?,?,?,?,?,?,?,?,?)',(pid,data.name,data.role,data.bio,data.company,data.position,data.avatar_url,password_hash(code),credential_key(code),data.last_name,email))
        c.execute('UPDATE people SET first_name=?,patronymic=?,access_code_cipher=?,registration_key=?,registration_fingerprint=? WHERE id=?',(data.first_name,data.patronymic,mail.seal(code),registration_key,fingerprint,pid))
        if data.publish_in_directory is True:
            c.execute(
                "UPDATE people SET email_verified=1, profile_completed=1, "
                "consent_accepted_at=COALESCE(NULLIF(consent_accepted_at,''), ?) WHERE id=?",
                (_iso_now_utc(), pid),
            )
        person = c.execute('SELECT * FROM people WHERE id=?',(pid,)).fetchone()
        mail_id = None
        if data.send_email:
            try:
                mail_id = mail.queue_invitation(c,person,code)
            except ValueError as error:
                fail(422,str(error))
        log_admin_audit(
            c, user['id'], user['role'], 'participant.create', 'participant', pid,
            request=request, details={'role': data.role, 'send_email': data.send_email, 'publish_in_directory': bool(data.publish_in_directory)},
        )
        result = {'profile':profile(person),'code':code,'mail_id':mail_id,**_admin_participant_directory_flags(person)}
        created_pid = pid
    if created_pid:
        publish_all('content_updated', {'kind': 'participants', 'id': created_pid, 'action': 'create'})
    return result



def manageable(c,pid,user):
    row = c.execute('SELECT * FROM people WHERE id=?',(pid,)).fetchone()
    if not row or row['deleted']:
        fail()
    if pid in ('admin', VIEWER_ID) or (row['role']=='organizer' and user['role']!='admin'):
        fail(403,'Protected organizer account')
    return row


@app.patch('/admin/api/participants/{pid}')
def patch_participant(pid: str, data: ParticipantPatch, request: Request, user=Depends(admin)):
    if data.role=='organizer' and user['role']!='admin':
        fail(403,'Only admin can grant organizer access')
    old_avatar_to_clean = ''
    cancelled_meetings: list[tuple[str, str, str, str, str]] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        prev_row = manageable(c, pid, user)
        changes = data.model_dump(exclude_none=True)
        publish_flag = changes.pop('publish_in_directory', None)
        email_changed = False
        if 'recovery_email' in changes:
            changes['recovery_email'] = ensure_unique_email(c, changes['recovery_email'], pid)
            email_changed = changes['recovery_email'] != (prev_row['recovery_email'] or '').strip().lower()
        if 'avatar_url' in changes and (prev_row['avatar_url'] or '') and changes['avatar_url'] != prev_row['avatar_url']:
            old_avatar_to_clean = prev_row['avatar_url']
        if any(k in data.model_fields_set for k in ('last_name', 'recovery_email', 'active')):
            _revoke_auth_codes(c, pid)
        for key, value in changes.items():
            c.execute(f'UPDATE people SET {key}=? WHERE id=?', (value, pid))
        if email_changed and publish_flag is not True:
            c.execute('UPDATE people SET email_verified=0 WHERE id=?', (pid,))
        if email_changed or changes.get('active') is False:
            c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND status='queued'", (pid,))
        if publish_flag is True:
            c.execute(
                "UPDATE people SET email_verified=1, profile_completed=1, "
                "consent_accepted_at=COALESCE(NULLIF(consent_accepted_at,''), ?) WHERE id=?",
                (_iso_now_utc(), pid),
            )
        elif publish_flag is False:
            c.execute('UPDATE people SET profile_completed=0 WHERE id=?', (pid,))
        if changes.get('active') is False:
            cancelled_meetings = _cancel_meetings_for_person(c, pid, 'account_deactivated')
        c.execute('DELETE FROM tokens WHERE person_id=?', (pid,))
        audit_fields = sorted(list(changes.keys()) + (['publish_in_directory'] if publish_flag is not None else []))
        action_name = 'participant.deactivate' if changes.get('active') is False else 'participant.update'
        log_admin_audit(
            c, user['id'], user['role'], action_name, 'participant', pid,
            request=request, details={'fields': audit_fields, 'active': changes.get('active')},
        )
        updated_row = c.execute('SELECT * FROM people WHERE id=?', (pid,)).fetchone()
        result = {**profile(updated_row), **_admin_participant_directory_flags(updated_row)}
    if old_avatar_to_clean:
        _cleanup_orphan_avatar(old_avatar_to_clean)
    sse_evict_user_sessions(pid)
    _publish_meeting_events(cancelled_meetings)
    publish_all('content_updated', {'kind': 'participants', 'id': pid, 'action': 'update'})
    return result


@app.delete('/admin/api/participants/{pid}')
def delete_participant(pid: str, request: Request, user=Depends(admin)):
    # Atomically scrub PII, cancel pending/future meetings, and revoke sessions (BT-I-008).
    old_avatar = None
    extra_avatars: list[str] = []
    cancelled_meetings: list[tuple[str, str, str, str, str]] = []
    pending_media: list[Path] = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        manageable(c, pid, user)
        old_avatar = scrub_deleted_account(
            c, pid,
            pending_media_paths=pending_media,
            extra_orphan_avatars=extra_avatars,
            cancelled_meetings=cancelled_meetings,
        )
        log_admin_audit(c, user['id'], user['role'], 'participant.delete', 'participant', pid, request=request)
    _cleanup_orphan_avatar(old_avatar)
    for av in extra_avatars:
        _cleanup_orphan_avatar(av)
    for p in pending_media:
        p.unlink(missing_ok=True)
    sse_evict_user_sessions(pid)
    _publish_meeting_events(cancelled_meetings)
    publish_all('content_updated', {'kind': 'participants', 'id': pid, 'action': 'delete'})
    return {'ok': True}


@app.post('/admin/api/participants/{pid}/code')
def rotate_code(pid: str, request: Request, user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        manageable(c, pid, user)
        code = new_code(c)
        c.execute('UPDATE people SET code_hash=?,code_key=?,access_code_cipher=? WHERE id=?', (password_hash(code), credential_key(code), mail.seal(code), pid))
        c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND status='queued'", (pid,))
        _revoke_auth_codes(c, pid)
        c.execute('DELETE FROM tokens WHERE person_id=?', (pid,))
        log_admin_audit(c, user['id'], user['role'], 'participant.reset_code', 'participant', pid, request=request)
    sse_evict_user_sessions(pid)
    return {'code': code}


@app.post('/admin/api/participants/{pid}/code/view')
def view_participant_code(pid: str, request: Request, user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        person = manageable(c, pid, user)
        if not person['access_code_cipher'] or not person['active']:
            fail(409, 'Для старого профиля создайте новый код; прежний код восстановить нельзя.')
        try:
            code = mail.unseal(person['access_code_cipher'])
        except (InvalidToken, ValueError, TypeError):
            fail(409, 'Для старого профиля создайте новый код; прежний код восстановить нельзя.')
        log_admin_audit(c, user['id'], user['role'], 'participant.view_code', 'participant', pid, request=request)
        return {'code': code}


@app.get('/admin/api/mail/status')
def mail_status(user=Depends(admin)):
    return {'configured': mail.delivery_ready(), 'transport': 'smtp', 'sender_name': mail.SENDER_NAME, 'sender_address': os.environ.get('SBS_SMTP_FROM', ''), 'domain': os.environ.get('SBS_MAIL_DOMAIN', '')}


@app.post('/admin/api/participants/{pid}/invitation', status_code=202)
def send_invitation(pid: str, request: Request, user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        person = manageable(c, pid, user)
        if not person['access_code_cipher']:
            fail(409, 'Для старого профиля сначала создайте новый код.')
        try:
            unsealed_code = mail.unseal(person['access_code_cipher'])
        except (InvalidToken, ValueError, TypeError):
            fail(409, 'Для старого профиля сначала создайте новый код.')
        try:
            identifier = mail.queue_invitation(c, person, unsealed_code)
        except ValueError as error:
            fail(422, str(error))
        log_admin_audit(c, user['id'], user['role'], 'participant.send_invitation', 'participant', pid, request=request, details={'mail_id': identifier})
        return {'id': identifier, 'status': c.execute('SELECT status FROM mail_outbox WHERE id=?', (identifier,)).fetchone()['status']}


@app.get('/mail/unsubscribe/{token}',response_class=HTMLResponse)
def unsubscribe_page(token: str):
    with db() as c:
        row = c.execute('SELECT unsubscribed FROM mail_subscriptions WHERE token=?',(token,)).fetchone()
    if not row:fail()
    text = 'Вы уже отказались от писем.' if row['unsubscribed'] else 'Отказаться от писем Sirius Biotech Summit?'
    form = '' if row['unsubscribed'] else '<form method="post"><button type="submit">Отказаться от писем</button></form>'
    return '<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Sirius Biotech Summit</title><body><h1>Sirius Biotech Summit</h1><p>'+text+'</p>'+form+'</body></html>'


@app.post('/mail/unsubscribe/{token}',response_class=HTMLResponse)
def unsubscribe_mail(token: str):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM mail_subscriptions WHERE token=?',(token,)).fetchone()
        if not row:fail()
        c.execute('UPDATE mail_subscriptions SET unsubscribed=1 WHERE token=?',(token,))
        c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND recipient=? AND status='queued'",(row['person_id'],row['email']))
    return '<!doctype html><html lang="ru"><meta charset="utf-8"><title>Sirius Biotech Summit</title><body><h1>Вы отказались от писем Sirius Biotech Summit</h1><p>Доступ к приложению сохранён.</p></body></html>'


@app.get('/admin/api/questions')
def question_inbox(status: Literal['pending','answered','hidden'] | None=None,session_id: str | None=Query(None,max_length=100),limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, [dict(r) for r in c.execute("""SELECT q.*,p.name AS person_name FROM questions q
            JOIN people p ON p.id=q.person_id
            WHERE p.deleted=0 AND EXISTS (SELECT 1 FROM content c WHERE c.kind='sessions' AND c.id=q.session_id) AND (? IS NULL OR q.status=?) AND (? IS NULL OR q.session_id=?)
            ORDER BY q.created_at DESC,q.id LIMIT ? OFFSET ?""",(status,status,session_id,session_id,limit,offset))])


class QuestionModeration(Model):
    status: Literal['pending','answered','hidden']
    response: str = Field(default='',max_length=10000)


@app.patch('/admin/api/questions/{question_id}')
def moderate_question(question_id: str, data: QuestionModeration, request: Request, user=Depends(admin)):
    if data.status=='answered' and not data.response:
        fail(422,'An answered question requires a response')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if not c.execute('UPDATE questions SET status=?,response=?,updated_at=? WHERE id=?',(data.status,data.response,datetime.now().astimezone().isoformat(),question_id)).rowcount:
            fail()
        log_admin_audit(c, user['id'], user['role'], 'question.moderate', 'question', question_id, request=request, details={'status': data.status})
        return dict(c.execute('SELECT * FROM questions WHERE id=?',(question_id,)).fetchone())


@app.get('/admin/api/ratings')
def rating_inbox(session_id: str | None=Query(None,max_length=100),limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, [dict(r) for r in c.execute("""SELECT r.*,p.name AS person_name FROM ratings r
            JOIN people p ON p.id=r.person_id WHERE p.deleted=0 AND EXISTS (SELECT 1 FROM content c WHERE c.kind='sessions' AND c.id=r.session_id) AND (? IS NULL OR r.session_id=?)
            ORDER BY r.updated_at DESC,r.session_id,r.person_id LIMIT ? OFFSET ?""",(session_id,session_id,limit,offset))])


@app.delete('/admin/api/ratings/{session_id}/{person_id}')
def delete_rating(session_id: str, person_id: str, request: Request, user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        deleted_legacy = c.execute('DELETE FROM ratings WHERE session_id=? AND person_id=?',(session_id,person_id)).rowcount
        deleted_modern = 0
        if _table_exists(c, 'session_ratings'):
            deleted_modern = c.execute('DELETE FROM session_ratings WHERE session_id=? AND person_id=?', (session_id, person_id)).rowcount
        if not (deleted_legacy or deleted_modern):
            fail()
        log_admin_audit(c, user['id'], user['role'], 'rating.delete', 'rating', f'{session_id}:{person_id}', request=request)
    return {'ok':True}


def _query_audit_log(limit: int, offset: int, action: str | None = None, actor_id: str | None = None, target_type: str | None = None):
    clauses: list[str] = []
    params: list = []
    if action:
        clauses.append('action=?')
        params.append(action)
    if actor_id:
        clauses.append('actor_id=?')
        params.append(actor_id)
    if target_type:
        clauses.append('target_type=?')
        params.append(target_type)
    where = ('WHERE ' + ' AND '.join(clauses)) if clauses else ''
    with db() as c:
        total = c.execute(f'SELECT COUNT(*) FROM admin_audit_log {where}', params).fetchone()[0]
        rows = c.execute(
            f'SELECT * FROM admin_audit_log {where} ORDER BY id DESC LIMIT ? OFFSET ?',
            (*params, limit, offset),
        ).fetchall()
    items = []
    for r in rows:
        item = dict(r)
        try:
            item['details'] = json.loads(item['details_json']) if item.get('details_json') else {}
        except Exception:
            item['details'] = {}
        items.append(item)
    return {'items': items, 'total': total, 'limit': limit, 'offset': offset}


@app.get('/api/v1/admin/audit-log')
def get_admin_audit_log_v1(
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    action: str | None = Query(default=None, max_length=100),
    actor_id: str | None = Query(default=None, max_length=100),
    target_type: str | None = Query(default=None, max_length=60),
    user=Depends(require_admin),
):
    """Read-only immutable admin audit log accessible to admin, organizer, and viewer (BT-I-010)."""
    return _query_audit_log(limit, offset, action, actor_id, target_type)


@app.get('/admin/api/audit-log')
def get_admin_audit_log(
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    action: str | None = Query(default=None, max_length=100),
    actor_id: str | None = Query(default=None, max_length=100),
    target_type: str | None = Query(default=None, max_length=60),
    user=Depends(admin),
):
    return _query_audit_log(limit, offset, action, actor_id, target_type)


class ReportResolve(Model):
    status: Literal['resolved', 'dismissed'] = 'resolved'
    resolution: str = Field(default='', max_length=1000)


def _list_admin_reports(limit: int, offset: int):
    with db() as c:
        rows = c.execute('SELECT * FROM reports ORDER BY created_at DESC LIMIT ? OFFSET ?', (limit, offset)).fetchall()
    return {'items': [dict(r) for r in rows]}


def _resolve_admin_report(report_id: str, data: ReportResolve, request: Request, user: dict):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM reports WHERE id=?', (report_id,)).fetchone()
        if not row:
            fail(404, 'Report not found')
        now_iso = datetime.now(timezone.utc).isoformat()
        c.execute(
            'UPDATE reports SET status=?, resolved_by=?, resolved_at=?, resolution=? WHERE id=?',
            (data.status, user['id'], now_iso, data.resolution.strip()[:1000], report_id),
        )
        log_admin_audit(
            c, user['id'], user['role'], 'report.resolve', 'report', report_id,
            request=request, details={'status': data.status, 'target_type': row['target_type'], 'target_id': row['target_id']},
        )
        return dict(c.execute('SELECT * FROM reports WHERE id=?', (report_id,)).fetchone())


@app.get('/api/v1/admin/reports')
def list_admin_reports_v1(limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0), user=Depends(require_admin)):
    return _list_admin_reports(limit, offset)


@app.post('/api/v1/admin/reports/{report_id}/resolve')
def resolve_admin_report_v1(report_id: str, data: ReportResolve, request: Request, user=Depends(require_admin_write)):
    return _resolve_admin_report(report_id, data, request, user)


@app.get('/admin/api/reports')
def list_admin_reports(limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0), user=Depends(admin)):
    return _list_admin_reports(limit, offset)


@app.post('/admin/api/reports/{report_id}/resolve')
def resolve_admin_report(report_id: str, data: ReportResolve, request: Request, user=Depends(admin)):
    return _resolve_admin_report(report_id, data, request, user)


class Entry(Model):
    title: str = Field(min_length=1,max_length=300)
    description: str = Field(default='',max_length=20000)
    date: str = Field(default='',max_length=10)
    start_time: str = Field(default='',max_length=5)
    end_time: str = Field(default='',max_length=5)
    room: str = Field(default='',max_length=200)
    url: str = Field(default='',max_length=2000)
    label: str = Field(default='DRAFT',max_length=40)


def kind_check(kind):
    if kind not in ('sessions','posts','partners'):
        fail()


@app.get('/admin/api/{kind}')
def admin_content(kind: str,user=Depends(admin)):
    kind_check(kind)
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, content(c,kind))


@app.post('/admin/api/{kind}',status_code=201)
def add_content(kind: str, data: Entry, request: Request, user=Depends(admin)):
    kind_check(kind)
    now_iso = _iso_now_utc()
    item = {'id': secrets.token_hex(16), **data.model_dump(), 'created_at': now_iso, 'published_at': ''}
    if item.get('label') == 'PUBLISHED':
        item['published_at'] = now_iso
        if not (item.get('date') or '').strip():
            item['date'] = datetime.now(MSK).strftime('%Y-%m-%d')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('INSERT INTO content VALUES(?,?,?)',(kind,item['id'],json.dumps(item, ensure_ascii=False)))
        log_admin_audit(
            c, user['id'], user['role'], f'content.{kind}.create', kind, item['id'],
            request=request, details={'label': item['label'], 'title': item['title'][:80]},
        )
    publish_all('content_updated', {'kind': kind, 'id': item['id'], 'action': 'create'})
    return item


@app.put('/admin/api/{kind}/{item_id}')
def edit_content(kind: str, item_id: str, data: Entry, request: Request, user=Depends(admin)):
    kind_check(kind)
    now_iso = _iso_now_utc()
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT data FROM content WHERE kind=? AND id=?',(kind,item_id)).fetchone()
        if not row:
            fail()
        old = json.loads(row['data'])
        if old.get('label')=='ARCHIVE2026':
            fail(409,'Archival source records are immutable; create a new draft instead')
        item = {
            'id': item_id,
            **data.model_dump(),
            'created_at': old.get('created_at') or now_iso,
            'published_at': old.get('published_at') or '',
        }
        if item.get('label') == 'PUBLISHED':
            if old.get('label') != 'PUBLISHED' or not old.get('published_at'):
                item['published_at'] = now_iso
            if not (item.get('date') or '').strip():
                item['date'] = (old.get('date') or '').strip() or datetime.now(MSK).strftime('%Y-%m-%d')
        elif item.get('label') == 'DRAFT':
            item['published_at'] = ''
        c.execute('UPDATE content SET data=? WHERE kind=? AND id=?',(json.dumps(item, ensure_ascii=False),kind,item_id))
        is_publish = item.get('label') == 'PUBLISHED' and old.get('label') != 'PUBLISHED'
        action = f'content.{kind}.publish' if is_publish else f'content.{kind}.update'
        log_admin_audit(
            c, user['id'], user['role'], action, kind, item_id,
            request=request, details={'label': item['label'], 'title': item['title'][:80]},
        )
    publish_all('content_updated', {'kind': kind, 'id': item_id, 'action': 'publish' if is_publish else 'update'})
    return item


@app.delete('/admin/api/{kind}/{item_id}')
def delete_content(kind: str, item_id: str, request: Request, user=Depends(admin)):
    kind_check(kind)
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if not c.execute('DELETE FROM content WHERE kind=? AND id=?',(kind,item_id)).rowcount:
            fail()
        c.execute('DELETE FROM favorites WHERE kind=? AND item_id=?',(kind,item_id))
        log_admin_audit(c, user['id'], user['role'], f'content.{kind}.delete', kind, item_id, request=request)
    publish_all('content_updated', {'kind': kind, 'id': item_id, 'action': 'delete'})
    return {'ok':True}


class _MainModuleProxy(types.ModuleType):
    """Forwards attribute lookups to the live module globals when loaded via exec_module."""
    def __init__(self, name: str, namespace: dict):
        super().__init__(name)
        object.__setattr__(self, '_ns', namespace)

    def __getattr__(self, item: str):
        ns = object.__getattribute__(self, '_ns')
        if item in ns:
            return ns[item]
        raise AttributeError(f"module {self.__name__!r} has no attribute {item!r}")

    def __setattr__(self, item: str, value):
        object.__getattribute__(self, '_ns')[item] = value


def mount_optional_routers():
    if 'main' not in sys.modules:
        sys.modules['main'] = sys.modules.get(__name__) or _MainModuleProxy('main', globals())
    for _mod_name in OPTIONAL_ROUTERS:
        try:
            _mod = __import__(_mod_name)
        except ImportError:
            continue
        if _mod not in _mounted_router_modules:
            _mounted_router_modules.append(_mod)
            if hasattr(_mod, 'init_tables') and Path(DB).is_file():
                try:
                    _mod.init_tables(db)
                except sqlite3.OperationalError:
                    pass
            if hasattr(_mod, 'router'):
                app.include_router(_mod.router)


mount_optional_routers()

app.include_router(
    create_map_admin_router(
        get_db_conn=db,
        require_admin_role=require_admin,
        log_audit_fn=log_admin_audit,
        static_map_dir=ROOT / 'static' / 'map',
    )
)
