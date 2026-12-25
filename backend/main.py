"""Single-instance event API. No third-party services or AI integration."""
import asyncio
import hashlib
import hmac
import json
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

from fastapi import Depends, FastAPI, HTTPException, Request, Response, Query
from fastapi.responses import FileResponse, JSONResponse, HTMLResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, ConfigDict, Field, field_validator
from PIL import Image, ImageOps, UnidentifiedImageError
from starlette.concurrency import run_in_threadpool
from starlette.datastructures import UploadFile

ROOT = Path(__file__).resolve().parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import mail_service as mail

SPEAKER_PHOTOS = json.loads((ROOT/'fixtures/speaker-photos.json').read_text(encoding='utf-8')) if (ROOT/'fixtures/speaker-photos.json').is_file() else {}
DB = os.getenv('DATABASE_PATH', '/data/sbs.sqlite3')
DB_PATH = DB
TOKEN_TTL = 12 * 3600
COOKIE = 'sbs_admin'
CREDENTIAL_SECRET = None
VIEWER_ID = 'admin_viewer'
AVATAR_DIR = Path(os.getenv('AVATAR_UPLOAD_DIR', '/data/uploads'))
AVATAR_LIMIT = 4 * 1024 * 1024
CHAT_IMAGE_DIR = Path(os.getenv('CHAT_IMAGE_DIR', str(AVATAR_DIR.parent / 'chat-images')))
CHAT_FILE_DIR = Path(os.getenv('CHAT_FILE_DIR', str(AVATAR_DIR.parent / 'chat-files')))
CHAT_FILE_LIMIT = 10 * 1024 * 1024
AVATAR_NAME = re.compile(r'[0-9a-f]{64}\.(?:png|webp)', re.ASCII)
CHAT_ID_PATTERN = r'(?:[0-9a-f]{32}|grp_[0-9a-f]{16,48})'
GROUP_ID_PATTERN = r'grp_[0-9a-f]{16,48}'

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
    # Verify magic bytes for binary formats susceptible to content-type spoofing.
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
    served_mime = CANONICAL_MIME_BY_EXT[ext] if raw_mime == 'application/octet-stream' else raw_mime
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


def password_hash(value, salt=None):
    salt = salt or secrets.token_hex(16)
    return salt + ':' + hashlib.pbkdf2_hmac('sha256', value.encode(), bytes.fromhex(salt), 310000).hex()


def verify(value, stored):
    return hmac.compare_digest(password_hash(value, stored.split(':')[0]), stored)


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
    return [str(item).strip() for item in value if str(item).strip()][:30] if isinstance(value, list) else []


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
        "SELECT 1 FROM meetings WHERE status='accepted' AND "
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
    })
    return result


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
    code = os.environ.get('ADMIN_CODE', '')
    if len(code) < 16:
        raise RuntimeError('ADMIN_CODE must be set to a cryptographically random value of at least 16 characters')
    Path(DB).parent.mkdir(parents=True, exist_ok=True)
    with db() as c:
        c.executescript('''
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS people(id TEXT PRIMARY KEY,name TEXT NOT NULL,role TEXT NOT NULL,bio TEXT NOT NULL DEFAULT '',company TEXT NOT NULL DEFAULT '',position TEXT NOT NULL DEFAULT '',code_hash TEXT,code_key TEXT UNIQUE,active INTEGER NOT NULL DEFAULT 1);
        CREATE TABLE IF NOT EXISTS tokens(hash TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),expires REAL,kind TEXT,csrf TEXT,device_key TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS content(kind TEXT,id TEXT,data TEXT NOT NULL,PRIMARY KEY(kind,id));
        CREATE TABLE IF NOT EXISTS chats(id TEXT PRIMARY KEY,a TEXT REFERENCES people(id),b TEXT REFERENCES people(id),UNIQUE(a,b));
        CREATE TABLE IF NOT EXISTS chat_states(chat_id TEXT REFERENCES chats(id),person_id TEXT REFERENCES people(id),hidden INTEGER NOT NULL DEFAULT 0,muted INTEGER NOT NULL DEFAULT 0,last_read INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(chat_id,person_id));
        CREATE TABLE IF NOT EXISTS meeting_availability(person_id TEXT PRIMARY KEY REFERENCES people(id),data TEXT NOT NULL DEFAULT '[]');
        CREATE TABLE IF NOT EXISTS meeting_tables(table_id TEXT PRIMARY KEY,label TEXT NOT NULL,zone TEXT NOT NULL DEFAULT 'partnering',capacity INTEGER NOT NULL DEFAULT 4,is_active INTEGER NOT NULL DEFAULT 1);
        CREATE TABLE IF NOT EXISTS user_availability_slots(user_id TEXT NOT NULL REFERENCES people(id) ON DELETE CASCADE,slot_date TEXT NOT NULL,slot_time TEXT NOT NULL,is_available INTEGER NOT NULL DEFAULT 1,PRIMARY KEY(user_id,slot_date,slot_time));
        CREATE TABLE IF NOT EXISTS event_components(key TEXT PRIMARY KEY,enabled INTEGER NOT NULL DEFAULT 1,config_json TEXT NOT NULL DEFAULT '{}');
        CREATE TABLE IF NOT EXISTS messages(id INTEGER PRIMARY KEY AUTOINCREMENT,chat_id TEXT REFERENCES chats(id),sender_id TEXT REFERENCES people(id),text TEXT,created_at TEXT);
        CREATE TABLE IF NOT EXISTS groups(id TEXT PRIMARY KEY,title TEXT NOT NULL,description TEXT NOT NULL DEFAULT '',owner_id TEXT REFERENCES people(id),avatar_url TEXT NOT NULL DEFAULT '',permissions TEXT NOT NULL DEFAULT '{}',created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS group_members(group_id TEXT REFERENCES groups(id) ON DELETE CASCADE,person_id TEXT REFERENCES people(id),role TEXT NOT NULL DEFAULT 'member',joined_at TEXT NOT NULL,last_read INTEGER NOT NULL DEFAULT 0,cleared_before INTEGER NOT NULL DEFAULT 0,hidden INTEGER NOT NULL DEFAULT 0,muted INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(group_id,person_id));
        CREATE TABLE IF NOT EXISTS group_messages(id INTEGER PRIMARY KEY AUTOINCREMENT,group_id TEXT REFERENCES groups(id) ON DELETE CASCADE,sender_id TEXT REFERENCES people(id),text TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL,client_message_id TEXT,attachments TEXT NOT NULL DEFAULT '[]',reply_to_id INTEGER,reply_preview TEXT NOT NULL DEFAULT '',reply_sender TEXT NOT NULL DEFAULT '',forwarded_from TEXT NOT NULL DEFAULT '',kind TEXT NOT NULL DEFAULT 'message');
        CREATE TABLE IF NOT EXISTS chat_images(id TEXT PRIMARY KEY, chat_id TEXT NOT NULL, uploader_id TEXT NOT NULL, created REAL NOT NULL, message_id INTEGER);
        CREATE TABLE IF NOT EXISTS chat_files(id TEXT PRIMARY KEY, chat_id TEXT NOT NULL, uploader_id TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, created REAL NOT NULL, message_id INTEGER);
        CREATE TABLE IF NOT EXISTS meetings(id TEXT PRIMARY KEY,owner_id TEXT REFERENCES people(id),person_id TEXT REFERENCES people(id),starts_at TEXT,location TEXT,title TEXT,status TEXT,reason TEXT NOT NULL DEFAULT '',message TEXT NOT NULL DEFAULT '',table_id TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS favorites(person_id TEXT REFERENCES people(id),kind TEXT,item_id TEXT,PRIMARY KEY(person_id,kind,item_id));
        CREATE TABLE IF NOT EXISTS questions(id TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),session_id TEXT,text TEXT);
        CREATE TABLE IF NOT EXISTS ratings(person_id TEXT REFERENCES people(id),session_id TEXT,value INTEGER,PRIMARY KEY(person_id,session_id));
        CREATE TABLE IF NOT EXISTS rate_limits(key TEXT PRIMARY KEY,start REAL,count INTEGER);
        CREATE TABLE IF NOT EXISTS metadata(key TEXT PRIMARY KEY,value TEXT);
        CREATE INDEX IF NOT EXISTS messages_chat_order ON messages(chat_id,id);
        CREATE INDEX IF NOT EXISTS group_members_person ON group_members(person_id,group_id);
        CREATE INDEX IF NOT EXISTS group_messages_group_order ON group_messages(group_id,id);
        CREATE UNIQUE INDEX IF NOT EXISTS group_messages_client_id ON group_messages(group_id,sender_id,client_message_id) WHERE client_message_id IS NOT NULL;
        CREATE TABLE IF NOT EXISTS recovery_requests(id TEXT PRIMARY KEY,surname TEXT NOT NULL,contact TEXT NOT NULL,created_at TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'pending');
        CREATE TABLE IF NOT EXISTS auth_selections(hash TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),ip TEXT NOT NULL,recipient TEXT NOT NULL,expires REAL NOT NULL,used INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS auth_challenges(hash TEXT PRIMARY KEY,selection_hash TEXT NOT NULL,person_id TEXT REFERENCES people(id),ip TEXT NOT NULL,recipient TEXT NOT NULL,pin_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,delivered INTEGER NOT NULL DEFAULT 0,consumed INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS blocks(blocker_id TEXT REFERENCES people(id),blocked_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(blocker_id,blocked_id));
        CREATE TABLE IF NOT EXISTS reports(id TEXT PRIMARY KEY,reporter_id TEXT REFERENCES people(id),target_type TEXT NOT NULL,target_id TEXT NOT NULL,target_user_id TEXT NOT NULL DEFAULT '',reason TEXT NOT NULL,comment TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS hidden_recommendations(person_id TEXT REFERENCES people(id),target_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(person_id,target_id));
        CREATE TABLE IF NOT EXISTS delete_codes(person_id TEXT PRIMARY KEY REFERENCES people(id),code_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS password_reset_codes(person_id TEXT PRIMARY KEY REFERENCES people(id),code_hash TEXT NOT NULL,expires REAL NOT NULL,attempts INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS schedule_overrides(person_id TEXT REFERENCES people(id),session_id TEXT NOT NULL,included INTEGER NOT NULL,updated_at TEXT NOT NULL,PRIMARY KEY(person_id,session_id));
        CREATE TABLE IF NOT EXISTS notifications(id TEXT PRIMARY KEY,person_id TEXT REFERENCES people(id),kind TEXT NOT NULL,title TEXT NOT NULL,body TEXT NOT NULL DEFAULT '',target_type TEXT NOT NULL DEFAULT '',target_id TEXT NOT NULL DEFAULT '',created_at TEXT NOT NULL,read INTEGER NOT NULL DEFAULT 0,actor_id TEXT NOT NULL DEFAULT '');
        CREATE TABLE IF NOT EXISTS muted_people(person_id TEXT REFERENCES people(id),target_id TEXT REFERENCES people(id),created_at TEXT NOT NULL,PRIMARY KEY(person_id,target_id));
        CREATE INDEX IF NOT EXISTS notifications_person_time ON notifications(person_id,created_at DESC);
        CREATE INDEX IF NOT EXISTS auth_selections_expiry ON auth_selections(expires);
        CREATE INDEX IF NOT EXISTS auth_challenges_expiry ON auth_challenges(expires);
        CREATE INDEX IF NOT EXISTS user_availability_slots_lookup ON user_availability_slots(user_id,slot_date,slot_time);
        ''')
        mail.initialize(c)
        # Serialize additive migrations when upgrading an existing database.
        c.execute('BEGIN IMMEDIATE')
        additions = {
            'people': {'avatar_url': "TEXT NOT NULL DEFAULT ''", 'last_name': "TEXT NOT NULL DEFAULT ''", 'recovery_email': "TEXT NOT NULL DEFAULT ''", 'first_name': "TEXT NOT NULL DEFAULT ''", 'patronymic': "TEXT NOT NULL DEFAULT ''", 'access_code_cipher': "TEXT NOT NULL DEFAULT ''", 'registration_key': 'TEXT', 'registration_fingerprint': "TEXT NOT NULL DEFAULT ''", 'deleted': 'INTEGER NOT NULL DEFAULT 0', 'phone': "TEXT NOT NULL DEFAULT ''", 'category': "TEXT NOT NULL DEFAULT ''", 'interests': "TEXT NOT NULL DEFAULT '[]'", 'password_hash': "TEXT NOT NULL DEFAULT ''", 'password_changed_at': "TEXT NOT NULL DEFAULT ''", 'email_visibility': "TEXT NOT NULL DEFAULT 'after_meeting'", 'phone_visibility': "TEXT NOT NULL DEFAULT 'after_meeting'", 'last_seen': 'REAL NOT NULL DEFAULT 0'},
            'messages': {'client_message_id': 'TEXT', 'attachment_id': 'TEXT', 'attachment_name': "TEXT NOT NULL DEFAULT ''", 'attachment_mime': "TEXT NOT NULL DEFAULT ''", 'attachment_size': 'INTEGER NOT NULL DEFAULT 0', 'attachments': "TEXT NOT NULL DEFAULT '[]'", 'reply_to_id': 'INTEGER', 'reply_preview': "TEXT NOT NULL DEFAULT ''", 'reply_sender': "TEXT NOT NULL DEFAULT ''", 'forwarded_from': "TEXT NOT NULL DEFAULT ''"},
            'tokens': {'id': 'TEXT', 'created': 'REAL', 'last_seen': 'REAL', 'device': "TEXT NOT NULL DEFAULT ''", 'device_key': "TEXT NOT NULL DEFAULT ''"},
            'questions': {
                'status': "TEXT NOT NULL DEFAULT 'pending'",
                'response': "TEXT NOT NULL DEFAULT ''",
                'created_at': "TEXT NOT NULL DEFAULT ''",
                'updated_at': "TEXT NOT NULL DEFAULT ''",
            },
            'ratings': {'updated_at': "TEXT NOT NULL DEFAULT ''"},
            'meetings': {'reason': "TEXT NOT NULL DEFAULT ''", 'message': "TEXT NOT NULL DEFAULT ''", 'table_id': "TEXT NOT NULL DEFAULT ''"},
            'groups': {'permissions': "TEXT NOT NULL DEFAULT '{}'"},
            'group_messages': {'kind': "TEXT NOT NULL DEFAULT 'message'"},
            'notifications': {'actor_id': "TEXT NOT NULL DEFAULT ''"},
        }
        for table, columns in additions.items():
            existing_columns = {r['name'] for r in c.execute(f'PRAGMA table_info({table})')}
            for column, definition in columns.items():
                if column not in existing_columns:
                    c.execute(f'ALTER TABLE {table} ADD COLUMN {column} {definition}')
        c.execute('CREATE UNIQUE INDEX IF NOT EXISTS people_registration_key ON people(registration_key) WHERE registration_key IS NOT NULL')
        c.execute('CREATE UNIQUE INDEX IF NOT EXISTS messages_client_id ON messages(chat_id,sender_id,client_message_id) WHERE client_message_id IS NOT NULL')
        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS people_recovery_email_unique ON people(lower(recovery_email)) WHERE recovery_email!='' AND deleted=0")
        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_meetings_active_table ON meetings(starts_at, table_id) WHERE table_id!='' AND status IN ('pending','accepted')")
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
            c.execute('INSERT INTO people(id,name,role,code_hash,code_key) VALUES(?,?,?,?,?)', ('admin','Organizer','admin',password_hash(code),credential_key(code)))
        elif not existing['code_hash'] or not verify(code, existing['code_hash']):
            c.execute("UPDATE people SET code_hash=?,code_key=?,active=1,deleted=0 WHERE id='admin'", (password_hash(code),credential_key(code)))
            c.execute("DELETE FROM tokens WHERE person_id='admin'")
        elif not existing['active'] or existing['deleted']:
            c.execute("UPDATE people SET active=1,deleted=0 WHERE id='admin'")
        viewer_code = os.environ.get('ADMIN_VIEWER_CODE', '')
        if viewer_code:
            if len(viewer_code) < 16:
                raise RuntimeError('ADMIN_VIEWER_CODE must be at least 16 characters')
            viewer = c.execute('SELECT * FROM people WHERE id=?', (VIEWER_ID,)).fetchone()
            if not viewer:
                c.execute('INSERT INTO people(id,name,role,code_hash,code_key) VALUES(?,?,?,?,?)', (VIEWER_ID, 'Админ — просмотр', 'viewer', password_hash(viewer_code), credential_key(viewer_code)))
            elif not viewer['code_hash'] or not verify(viewer_code, viewer['code_hash']):
                c.execute('UPDATE people SET name=?,role=?,code_hash=?,code_key=?,active=1,deleted=0 WHERE id=?', ('Админ — просмотр', 'viewer', password_hash(viewer_code), credential_key(viewer_code), VIEWER_ID))
                c.execute('DELETE FROM tokens WHERE person_id=?', (VIEWER_ID,))
            elif not viewer['active'] or viewer['deleted'] or viewer['role'] != 'viewer':
                c.execute('UPDATE people SET name=?,role=?,active=1,deleted=0 WHERE id=?', ('Админ — просмотр', 'viewer', VIEWER_ID))
        else:
            c.execute('DELETE FROM tokens WHERE person_id=?', (VIEWER_ID,))
            c.execute('UPDATE people SET active=0 WHERE id=?', (VIEWER_ID,))
        if not c.execute("SELECT 1 FROM metadata WHERE key='archive_seeded'").fetchone():
            fixture = json.loads((ROOT / 'fixtures/programme-2026.json').read_text(encoding='utf-8'))
            for item in fixture['sessions']:
                c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)', ('sessions',item['id'],json.dumps(item,ensure_ascii=False)))
            c.execute("INSERT INTO metadata VALUES('archive_seeded','2026')")
        public_fixture=ROOT/'fixtures/official-2026-content.json'
        if public_fixture.exists() and not c.execute("SELECT 1 FROM metadata WHERE key='public_archive_seeded'").fetchone():
            public=json.loads(public_fixture.read_text(encoding='utf-8'))
            for kind,records in (('speakers',public['speakers']),('partners',public['partners']),('posts',public['news'])):
                for source in records:
                    record={'id':source['id'],'title':source.get('title',source.get('name','')),'name':source.get('name',''),'description':source.get('bio',source.get('summary',source.get('category',''))),'label':'ARCHIVE2026','year':2026,'source_url':source['sourceURL'],'avatar_url':source.get('photoURL',''),'image_url':source.get('imageURL',''),'url':source.get('websiteURL',source['sourceURL'])}
                    c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)',(kind,record['id'],json.dumps(record,ensure_ascii=False)))
            c.execute("INSERT INTO metadata VALUES('public_archive_seeded','2026')")
        adapted_path=ROOT/'fixtures/programme-adapted-2027.json'
        if adapted_path.exists() and not c.execute("SELECT 1 FROM metadata WHERE key='adapted_programme_2027'").fetchone():
            adapted=json.loads(adapted_path.read_text(encoding='utf-8'))
            for source in adapted['sessions']:
                record={**source,'label':'ADAPTED2027','year':2027,'source_year':adapted['source_year'],'room':source.get('room') or '', 'speaker':', '.join(p['name'] for p in source.get('speakers',[])), 'source_sha256':adapted['source_sha256']}
                c.execute('INSERT OR IGNORE INTO content VALUES(?,?,?)',('sessions',record['id'],json.dumps(record,ensure_ascii=False)))
            c.execute("INSERT INTO metadata VALUES('adapted_programme_2027','imported')")
        c.execute("INSERT OR IGNORE INTO metadata(key,value) VALUES('admin_revision','0')")
        for table in ('content','people','questions','ratings','recovery_requests','mail_outbox','event_components','meeting_tables'):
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
_sse_clients: dict[str, set[tuple[asyncio.AbstractEventLoop, asyncio.Queue]]] = {}
_sse_counts: dict[str, int] = {}
SSE_HEARTBEAT_SECONDS = float(os.getenv('SBS_SSE_HEARTBEAT', '15'))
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


def _enqueue_sse(entry: tuple[asyncio.AbstractEventLoop, asyncio.Queue], item):
    loop, q = entry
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


def publish_presence(person_id, online):
    with _sse_lock:
        entries = []
        for client_set in _sse_clients.values():
            entries.extend(client_set)
    item = ('presence', {'id': person_id, 'online': bool(online), 'last_seen': datetime.now(timezone.utc).isoformat() if online else ''})
    for entry in entries:
        _enqueue_sse(entry, item)


def sse_register(person_id, entry):
    with _sse_lock:
        _sse_clients.setdefault(person_id, set()).add(entry)
        first = _sse_counts.get(person_id, 0) == 0
        _sse_counts[person_id] = _sse_counts.get(person_id, 0) + 1
    if first:
        publish_presence(person_id, True)


def sse_unregister(person_id, entry):
    removed = False
    with _sse_lock:
        entries = _sse_clients.get(person_id)
        if entries and entry in entries:
            entries.discard(entry)
            removed = True
            count = max(0, _sse_counts.get(person_id, 1) - 1)
            if count == 0:
                _sse_counts.pop(person_id, None)
                _sse_clients.pop(person_id, None)
            else:
                _sse_counts[person_id] = count
    if removed and _sse_counts.get(person_id, 0) == 0:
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


@app.middleware('http')
async def system_mode_guard(request: Request, call_next):
    path = request.url.path
    if path.startswith('/api/v1/') and path not in ('/api/v1/config', '/api/v1/config/components'):
        if maintenance_mode():
            return JSONResponse({'detail': 'Сервис на техническом обслуживании. Попробуйте позже.'}, status_code=503)
        if forum_closed() and request.method not in ('GET', 'HEAD', 'OPTIONS'):
            return JSONResponse({'detail': 'Саммит завершён: доступен только архив'}, status_code=403)
    return await call_next(request)
app.mount('/static', StaticFiles(directory=ROOT / 'static'), name='static')


@app.middleware('http')
async def security_headers(request, call_next):
    if request.method in ('POST','PUT','PATCH'):
        path = request.url.path
        if re.fullmatch(rf'/api/v1/chats/{CHAT_ID_PATTERN}/files', path):
            limit = CHAT_FILE_LIMIT + 65536
        elif (
            path in ('/api/v1/profile/avatar', '/admin/api/participant-avatar')
            or re.fullmatch(rf'/api/v1/chats/{CHAT_ID_PATTERN}/attachments', path)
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
    response.headers['X-Content-Type-Options'] = 'nosniff'
    response.headers['X-Frame-Options'] = 'DENY'
    response.headers['Referrer-Policy'] = 'no-referrer'
    default_cache = (
        'public, max-age=31536000, immutable'
        if request.method == 'GET' and response.status_code == 200 and re.fullmatch(r'/media/avatars/[0-9a-f]{64}\.(?:png|webp)', request.url.path)
        else 'no-store'
    )
    response.headers.setdefault('Cache-Control', default_cache)
    response.headers.setdefault(
        'Content-Security-Policy',
        "default-src 'self'; script-src 'self'; style-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
    )
    return response


class Model(BaseModel):
    model_config = ConfigDict(extra='forbid', str_strip_whitespace=True)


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


def _authenticate_code_row(code):
    key = credential_key(code)
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE code_key=? AND active=1 AND deleted=0', (key,)).fetchone()
    # Spend the same expensive hash work for unknown credentials.
    valid = verify(code, row['code_hash'] if row and row['code_hash'] else DUMMY_HASH)
    if not row or not row['code_hash'] or not valid:
        fail(401, 'Invalid credentials')
    return profile(row), row['code_hash'], key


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
            c.execute(
                "DELETE FROM tokens WHERE person_id=? AND kind='api' AND (device_key=? OR (device_key='' AND device=?))",
                (person_id, device_key, device[:80]),
            )
        c.execute('DELETE FROM tokens WHERE hash IN (SELECT hash FROM tokens WHERE person_id=? AND kind=? ORDER BY expires DESC LIMIT -1 OFFSET 19)', (person_id,kind))
        c.execute('INSERT INTO tokens(hash,person_id,expires,kind,csrf,id,created,last_seen,device,device_key) VALUES(?,?,?,?,?,?,?,?,?,?)',
                  (digest(token), person_id, now+TOKEN_TTL, kind, digest(csrf), secrets.token_hex(8), now, now, device[:80], device_key[:200]))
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


def token_user(token, kind):
    with db() as c:
        row = c.execute('SELECT p.*,t.csrf FROM tokens t JOIN people p ON p.id=t.person_id WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1 AND p.deleted=0', (digest(token),kind,time.time())).fetchone()
    if not row:
        fail(401, 'Session expired or invalid')
    return profile(row), row['csrf']


def admin(request: Request):
    user, csrf = token_user(request.cookies.get(COOKIE,''), 'web')
    if user['role'] not in ('admin','organizer','viewer'):
        fail(403, 'Organizer access required')
    if user['role'] == 'viewer' and request.method not in ('GET','HEAD') and request.url.path != '/admin/logout':
        fail(403, 'Read-only access')
    if request.method not in ('GET','HEAD') and not hmac.compare_digest(digest(request.headers.get('x-csrf-token','')),csrf):
        fail(403, 'CSRF token required')
    return user


def require_admin(request: Request):
    """Admin/organizer/viewer dependency for unified /api/v1/admin/* and sibling routers."""
    cookie = request.cookies.get(COOKIE, '')
    if cookie:
        return admin(request)
    auth = request.headers.get('authorization', '')
    if auth.startswith('Bearer ') and not request.url.path.startswith('/admin/'):
        user = token_user(auth[7:], 'api')[0]
        if user['role'] not in ('admin', 'organizer'):
            fail(403, 'Organizer access required')
        return user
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


def _upsert_event_component(key: str, data: EventComponentUpdate):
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
        row = c.execute('SELECT key, enabled, config_json FROM event_components WHERE key=?', (clean_key,)).fetchone()
    return _component_row_view(row)


@app.put('/api/v1/admin/components/{key}')
def update_event_component(key: str, data: EventComponentUpdate, user=Depends(require_admin_write)):
    return _upsert_event_component(key, data)


@app.get('/admin/api/components')
def admin_list_components(user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        rows = c.execute('SELECT key, enabled, config_json FROM event_components ORDER BY key').fetchall()
        return admin_response(c, [_component_row_view(r) for r in rows])


@app.put('/admin/api/components/{key}')
def admin_update_component(key: str, data: EventComponentUpdate, user=Depends(admin)):
    return _upsert_event_component(key, data)


@app.post('/api/v1/presence/heartbeat')
def presence_heartbeat(user=Depends(current)):
    with db() as c:
        c.execute('UPDATE people SET last_seen=? WHERE id=?', (time.time(), user['id']))
    publish_presence(user['id'], True)
    return {'ok': True}


@app.get('/api/v1/presence')
def get_presence(ids: str = Query(default='', max_length=4000), user=Depends(current)):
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
        rows = c.execute(f'SELECT id,last_seen FROM people WHERE id IN ({marks})', wanted).fetchall()
    by_id = {row['id']: row['last_seen'] for row in rows}
    return {'items': [{
        'id': pid,
        'online': _sse_counts.get(pid, 0) > 0 or _is_online(by_id.get(pid), now),
        'last_seen': datetime.fromtimestamp(float(by_id[pid]), timezone.utc).isoformat() if by_id.get(pid) else '',
    } for pid in wanted]}


@app.get('/api/v1/events')
async def event_stream(request: Request, user=Depends(current)):
    loop = asyncio.get_running_loop()
    q: asyncio.Queue = asyncio.Queue(maxsize=200)
    entry = (loop, q)
    sse_register(user['id'], entry)

    async def generator():
        try:
            yield 'event: ready\ndata: {}\n\n'
            heartbeat_interval = max(1.0, min(60.0, SSE_HEARTBEAT_SECONDS))
            while True:
                if await request.is_disconnected():
                    break
                try:
                    event, payload = await asyncio.wait_for(q.get(), timeout=heartbeat_interval)
                    yield f"event: {event}\ndata: {json.dumps(payload, ensure_ascii=False)}\n\n"
                except asyncio.TimeoutError:
                    if await request.is_disconnected():
                        break
                    yield ': ping\n\n'
        except asyncio.CancelledError:
            raise
        finally:
            sse_unregister(user['id'], entry)

    return StreamingResponse(generator(), media_type='text/event-stream', headers={
        'Cache-Control': 'no-cache, no-store',
        'X-Accel-Buffering': 'no',
        'Connection': 'keep-alive',
    })


@app.get('/api/v1/me/muted')
def get_muted_people(user=Depends(current)):
    with db() as c:
        rows = c.execute(
            'SELECT m.target_id, p.name, p.avatar_url FROM muted_people m JOIN people p ON p.id=m.target_id '
            'WHERE m.person_id=? AND p.active=1 AND p.deleted=0 ORDER BY m.created_at DESC',
            (user['id'],),
        ).fetchall()
    return {'items': [{'id': r['target_id'], 'name': r['name'], 'avatar_url': r['avatar_url'] or ''} for r in rows]}


@app.post('/api/v1/me/muted/{person_id}', status_code=201)
def mute_person(person_id: str, user=Depends(current)):
    if person_id == user['id']:
        fail(422, 'Cannot mute yourself')
    with db() as c:
        if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO muted_people(person_id,target_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


@app.delete('/api/v1/me/muted/{person_id}')
def unmute_person(person_id: str, user=Depends(current)):
    with db() as c:
        c.execute('DELETE FROM muted_people WHERE person_id=? AND target_id=?', (user['id'], person_id))
    return {'ok': True}


def add_notification(c, person_id, kind, title, body, target_type='', target_id='', actor_id=''):
    if not person_id:
        return
    if actor_id and c.execute('SELECT 1 FROM muted_people WHERE person_id=? AND target_id=?', (person_id, actor_id)).fetchone():
        return
    nid = 'ntf_' + secrets.token_hex(12)
    c.execute(
        'INSERT INTO notifications(id,person_id,kind,title,body,target_type,target_id,created_at,read,actor_id) VALUES(?,?,?,?,?,?,?,?,0,?)',
        (nid, person_id, kind, title[:160], (body or '')[:500], target_type, target_id,
         datetime.now().astimezone().isoformat(), actor_id or ''),
    )
    publish_user(person_id, 'notification', {'id': nid})


class NotificationsRead(Model):
    ids: list[str] = Field(default_factory=list, max_length=500)
    all: bool = False


@app.get('/api/v1/notifications')
def get_notifications(limit: int = Query(50, ge=1, le=100), offset: int = Query(0, ge=0), user=Depends(current)):
    with db() as c:
        rows = c.execute(
            'SELECT * FROM notifications WHERE person_id=? ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?',
            (user['id'], limit, offset),
        ).fetchall()
        unread = c.execute('SELECT COUNT(*) FROM notifications WHERE person_id=? AND read=0', (user['id'],)).fetchone()[0]
        return {
            'items': [{
                'id': r['id'], 'kind': r['kind'], 'title': r['title'], 'body': r['body'],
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


@app.get('/api/v1/public/bootstrap')
def public_bootstrap():
    with db() as c:
        result = {'sessions': [session_view(item, None, set(), set(), {}) for item in active_sessions(c)]}
        for kind in ('posts', 'partners'):
            result[kind] = [item for item in content(c, kind) if item.get('label') in ('PUBLISHED', 'ARCHIVE2026', 'ADAPTED2027')]
        people_rows = c.execute("SELECT * FROM people WHERE active=1 AND deleted=0 AND id NOT IN ('admin','admin_viewer') ORDER BY name").fetchall()
        result['people'] = [public_person(r, None, None) for r in people_rows]
        result['people'].extend({
            'id': x['id'], 'name': x['name'], 'role': 'speaker_archive2026', 'position': x['description'],
            'bio': x['description'], 'company': 'Сириус.Биотех 2026',
            'avatar_url': SPEAKER_PHOTOS.get(x['id'], x.get('avatar_url', '')), 'archive': True,
            'year': 2026, 'source_url': x['source_url'],
        } for x in content(c, 'speakers'))
        return result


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
    return {'access_token':token,'token_type':'bearer','expires_in':TOKEN_TTL,'profile':user}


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
    items = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM auth_challenges WHERE expires<=?', (now,))
        c.execute('DELETE FROM auth_selections WHERE expires<=?', (now,))
        row = c.execute(
            "SELECT * FROM people WHERE active=1 AND deleted=0 AND role NOT IN ('admin','viewer') AND lower(recovery_email)=?",
            (wanted,),
        ).fetchone()
        if row and row['recovery_email']:
            selection = secrets.token_urlsafe(32)
            c.execute(
                'INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,?,?,?,?)',
                (digest(selection), row['id'], peer(request), row['recovery_email'], now + 600),
            )
            items.append({'selection_id': selection, 'name': row['name'], 'contact': masked_contact(row['recovery_email'])})
    return {'items': items}


@app.post('/api/v1/auth/search')
def search_surname(data: SurnameSearch, request: Request):
    rate_limit(request, 'surname-search', 20)
    wanted = normalized_last_name(data.last_name)
    now = time.time()
    items = []
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM auth_challenges WHERE expires<=?', (now,))
        c.execute('DELETE FROM auth_selections WHERE expires<=?', (now,))
        rows = c.execute("SELECT * FROM people WHERE active=1 AND role NOT IN ('admin','viewer') AND last_name!=''").fetchall()
        for row in rows:
            if not wanted or normalized_last_name(row['last_name']) != wanted:
                continue
            selection = secrets.token_urlsafe(32)
            c.execute('INSERT INTO auth_selections(hash,person_id,ip,recipient,expires) VALUES(?,?,?,?,?)',
                      (digest(selection), row['id'], peer(request), row['recovery_email'], now + 600))
            items.append({'selection_id': selection, 'name': row['name'], 'contact': masked_contact(row['recovery_email'])})
    return {'items': items}


@app.post('/api/v1/auth/send-pin')
def send_pin(data: SendPin, request: Request):
    rate_limit(request, 'send-pin', 10)
    now = time.time()
    selection_hash = digest(data.selection_id)
    with db() as c:
        row = c.execute('SELECT s.*,p.active,p.recovery_email FROM auth_selections s JOIN people p ON p.id=s.person_id WHERE s.hash=? AND s.ip=? AND s.expires>? AND s.used=0',
                        (selection_hash, peer(request), now)).fetchone()
    if not row or not row['active'] or row['recipient'] != row['recovery_email']:
        fail(404, 'Selection expired or invalid')
    rate_limit_key('pin-person:' + row['person_id'], 3)
    rate_limit_key('pin-recipient:' + digest(row['recipient']), 3)
    if not row['recipient']:
        fail(503, 'Code delivery unavailable')
    demo_mail = os.environ.get('SBS_DEMO_MAIL') == '1'
    if not demo_mail:
        smtp_settings()
    challenge = secrets.token_urlsafe(32)
    code = f'{secrets.randbelow(1000000):06d}'
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        changed = c.execute('UPDATE auth_selections SET used=1 WHERE hash=? AND used=0 AND expires>?', (selection_hash, time.time())).rowcount
        if not changed:
            fail(404, 'Selection expired or invalid')
        c.execute('INSERT INTO auth_challenges(hash,selection_hash,person_id,ip,recipient,pin_hash,expires) VALUES(?,?,?,?,?,?,?)',
                  (digest(challenge), selection_hash, row['person_id'], peer(request), row['recipient'], credential_key(challenge + ':' + code), time.time() + 600))
    try:
        if not demo_mail:
            # Sync endpoint executes in the worker pool; each SMTP operation has a timeout.
            deliver_pin(row['recipient'], code)
    except Exception:
        with db() as c:
            c.execute('DELETE FROM auth_challenges WHERE hash=?', (digest(challenge),))
        fail(503, 'Code delivery unavailable')
    with db() as c:
        changed = c.execute('UPDATE auth_challenges SET delivered=1 WHERE hash=? AND expires>? AND EXISTS (SELECT 1 FROM people p WHERE p.id=auth_challenges.person_id AND p.active=1 AND p.recovery_email=auth_challenges.recipient)', (digest(challenge), time.time())).rowcount
    if not changed:
        fail(503, 'Code delivery unavailable')
    result = {'status': 'success', 'challenge_id': challenge, 'contact': masked_contact(row['recipient'])}
    if demo_mail:
        result['demo_code'] = code
    return result


@app.post('/api/v1/auth/verify-pin')
def verify_pin(data: VerifyPin, request: Request):
    rate_limit(request, 'verify-pin', 30)
    user = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT ch.*,p.active,p.recovery_email FROM auth_challenges ch JOIN people p ON p.id=ch.person_id WHERE ch.hash=? AND ch.ip=? AND ch.expires>? AND ch.delivered=1 AND ch.consumed=0 AND ch.attempts<5',
                        (digest(data.challenge_id), peer(request), time.time())).fetchone()
        if row and row['active'] and row['recipient'] == row['recovery_email']:
            c.execute('UPDATE auth_challenges SET attempts=attempts+1 WHERE hash=?', (row['hash'],))
            if hmac.compare_digest(row['pin_hash'], credential_key(data.challenge_id + ':' + data.code)):
                c.execute('UPDATE auth_challenges SET consumed=1 WHERE hash=?', (row['hash'],))
                user = profile(c.execute('SELECT * FROM people WHERE id=?', (row['person_id'],)).fetchone())
    # Failure is raised after commit so wrong attempts cannot be rolled back.
    if user is None:
        fail(401, 'Invalid or expired code')
    token, _ = issue(user['id'], 'api', request_device(request), request_device_key(request))
    return {'access_token': token, 'token_type': 'bearer', 'expires_in': TOKEN_TTL, 'profile': user}


class PasswordLogin(Model):
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=1, max_length=128)


@app.post('/api/v1/auth/password-login')
def password_login(data: PasswordLogin, request: Request):
    rate_limit(request, 'password-login', 12)
    email = data.email.strip().lower()
    with db() as c:
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0", (email,)).fetchone()
    valid = verify(data.password, row['password_hash'] if row and row['password_hash'] else DUMMY_HASH)
    if not row or not row['password_hash'] or not valid or row['role'] == 'viewer':
        fail(401, 'Invalid email or password')
    token, _ = issue(
        row['id'], 'api', request_device(request), request_device_key(request),
        expected_password_hash=row['password_hash'],
    )
    return {'access_token': token, 'token_type': 'bearer', 'expires_in': TOKEN_TTL, 'profile': profile(row)}


class PasswordSet(Model):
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
        if not data.current_password:
            fail(403, 'Current password is required to change an existing password')
        if not verify(data.current_password, existing_hash):
            fail(401, 'Current password is incorrect')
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
        if existing_hash and current_hash:
            c.execute("DELETE FROM tokens WHERE person_id=? AND kind='api' AND hash!=?", (user['id'], current_hash))
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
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
    with db() as c:
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0 AND role!='viewer'", (email,)).fetchone()
    if not row or not row['recovery_email']:
        fail(404, 'Аккаунт с такой почтой не найден')
    demo_mail = os.environ.get('SBS_DEMO_MAIL') == '1'
    if not demo_mail:
        smtp_settings()
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_password_reset_code(row['recovery_email'], code)
        except Exception:
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute(
            'INSERT INTO password_reset_codes(person_id,code_hash,expires,attempts) VALUES(?,?,?,0) '
            'ON CONFLICT(person_id) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0',
            (row['id'], credential_key(row['id'] + ':' + code), time.time() + 600),
        )
    result = {'status': 'success', 'contact': mask_contact_full(row['recovery_email'])}
    if demo_mail:
        result['demo_code'] = code
    return result


def mask_contact_full(value):
    local, _, domain = value.partition('@')
    if not domain:
        return '***'
    visible = local[:1] if len(local) > 1 else ''
    return visible + '***@' + domain


class PasswordResetConfirm(Model):
    email: str = Field(min_length=3, max_length=254)
    code: str = Field(pattern=r'^[0-9]{6}$')
    password: str = Field(min_length=12, max_length=128)


@app.post('/api/v1/auth/password-reset/confirm')
def confirm_password_reset(data: PasswordResetConfirm, request: Request):
    rate_limit(request, 'password-reset-confirm', 20, 600)
    email = data.email.strip().lower()
    error = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute("SELECT * FROM people WHERE lower(recovery_email)=? AND active=1 AND deleted=0 AND role!='viewer'", (email,)).fetchone()
        if not row:
            error = (401, 'Неверный или просроченный код')
        else:
            code_row = c.execute('SELECT * FROM password_reset_codes WHERE person_id=?', (row['id'],)).fetchone()
            if not code_row or code_row['expires'] <= time.time():
                error = (401, 'Неверный или просроченный код')
            elif code_row['attempts'] >= 5:
                error = (429, 'Слишком много попыток. Запросите новый код')
            else:
                c.execute('UPDATE password_reset_codes SET attempts=attempts+1 WHERE person_id=?', (row['id'],))
                if not hmac.compare_digest(code_row['code_hash'], credential_key(row['id'] + ':' + data.code)):
                    error = (401, 'Неверный или просроченный код')
                else:
                    c.execute(
                        'UPDATE people SET password_hash=?, password_changed_at=? WHERE id=?',
                        (password_hash(data.password), datetime.now(timezone.utc).isoformat(), row['id']),
                    )
                    c.execute('DELETE FROM password_reset_codes WHERE person_id=?', (row['id'],))
                    c.execute('DELETE FROM tokens WHERE person_id=?', (row['id'],))
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
    return {'ok': True}


@app.post('/api/v1/me/password/request-code')
def request_password_change_code(request: Request, user=Depends(current)):
    rate_limit(request, 'password-change-request:' + user['id'], 5, 600)
    with db() as c:
        row = c.execute('SELECT recovery_email FROM people WHERE id=?', (user['id'],)).fetchone()
    email = row['recovery_email'] if row else ''
    if not email:
        fail(503, 'К почте профиля не привязан адрес для кода')
    demo_mail = os.environ.get('SBS_DEMO_MAIL') == '1'
    if not demo_mail:
        smtp_settings()
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_password_reset_code(email, code)
        except Exception:
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute(
            'INSERT INTO password_reset_codes(person_id,code_hash,expires,attempts) VALUES(?,?,?,0) '
            'ON CONFLICT(person_id) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0',
            (user['id'], credential_key(user['id'] + ':' + code), time.time() + 600),
        )
    result = {'status': 'success', 'contact': mask_contact_full(email)}
    if demo_mail:
        result['demo_code'] = code
    return result


class PasswordChangeConfirm(Model):
    code: str = Field(pattern=r'^[0-9]{6}$')
    password: str = Field(min_length=12, max_length=128)


@app.post('/api/v1/me/password/change')
def change_password_with_code(data: PasswordChangeConfirm, request: Request, user=Depends(current)):
    rate_limit(request, 'password-change-confirm:' + user['id'], 20, 600)
    error = None
    updated_row = None
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        code_row = c.execute('SELECT * FROM password_reset_codes WHERE person_id=?', (user['id'],)).fetchone()
        if not code_row or code_row['expires'] <= time.time():
            error = (401, 'Неверный или просроченный код')
        elif code_row['attempts'] >= 5:
            error = (429, 'Слишком много попыток. Запросите новый код')
        else:
            c.execute('UPDATE password_reset_codes SET attempts=attempts+1 WHERE person_id=?', (user['id'],))
            if not hmac.compare_digest(code_row['code_hash'], credential_key(user['id'] + ':' + data.code)):
                error = (401, 'Неверный или просроченный код')
            else:
                c.execute(
                    'UPDATE people SET password_hash=?, password_changed_at=? WHERE id=?',
                    (password_hash(data.password), datetime.now(timezone.utc).isoformat(), user['id']),
                )
                c.execute('DELETE FROM password_reset_codes WHERE person_id=?', (user['id'],))
                current_hash = request_api_hash(request)
                c.execute("DELETE FROM tokens WHERE person_id=? AND kind='api' AND hash!=?", (user['id'], current_hash))
                updated_row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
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
    async with request.form(max_files=1, max_fields=0) as form:
        file = form.get('file')
        if len(form.multi_items()) != 1 or not isinstance(file, UploadFile):
            fail(422, 'Exactly one multipart file field named file is required')
        if file.content_type not in ('image/jpeg', 'image/png', 'image/webp'):
            fail(415, 'Only JPEG, PNG and WebP images are supported')
        raw = await file.read(AVATAR_LIMIT + 1)
        if len(raw) > AVATAR_LIMIT:
            fail(413, 'Compressed avatar must not exceed 4 MiB')
        image = await run_in_threadpool(normalize_avatar, raw, file.content_type)
    AVATAR_DIR.mkdir(parents=True, exist_ok=True)
    name = secrets.token_hex(32) + '.webp'
    path = AVATAR_DIR / name
    with path.open('xb') as output:
        output.write(image)
    return '/media/avatars/' + name


@app.post('/admin/api/participant-avatar')
async def organizer_avatar(request: Request,user=Depends(admin)):
    return {'avatar_url':await receive_avatar(request)}


@app.post('/api/v1/profile/avatar')
async def upload_avatar(request: Request,user=Depends(current)):
    url = await receive_avatar(request)
    path = avatar_path(url)
    try:
        with db() as c:
            c.execute('UPDATE people SET avatar_url=? WHERE id=?', (url, user['id']))
            return own_profile(c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone())
    except Exception:
        path.unlink(missing_ok=True)
        raise


@app.get('/media/avatars/{name}')
def get_avatar(name: str):
    """Avatars are public to anyone with the unguessable link, not private files."""
    try:
        path = avatar_path('/media/avatars/' + name)
    except ValueError:
        fail()
    return FileResponse(path, media_type='image/webp' if path.suffix=='.webp' else 'image/png', headers={'Cache-Control':'public, max-age=31536000, immutable'})


class ProfilePatch(Model):
    name: str | None = Field(default=None,min_length=1,max_length=160)
    bio: str | None = Field(default=None,max_length=4000)
    company: str | None = Field(default=None,max_length=200)
    position: str | None = Field(default=None,max_length=200)


class OwnProfilePatch(Model):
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


@app.get('/api/v1/me/profile')
def get_own_profile(user=Depends(current)):
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
    if not row:
        fail()
    return own_profile(row)


@app.patch('/api/v1/me/profile')
def update_own_profile(data: OwnProfilePatch, user=Depends(current)):
    changes = data.model_dump(exclude_none=True)
    with db() as c:
        row = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        if not row:
            fail()
        column_map = {
            'surname': 'last_name', 'firstName': 'first_name', 'patronymic': 'patronymic',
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
        first = updated['first_name'] or ''
        surname = updated['last_name'] or ''
        full_name = ' '.join(part for part in (first, surname) if part).strip()
        if full_name and (full_name != updated['name']):
            c.execute('UPDATE people SET name=? WHERE id=?', (full_name, user['id']))
        updated = c.execute('SELECT * FROM people WHERE id=?', (user['id'],)).fetchone()
        return own_profile(updated)


def settings_person(row):
    return {**profile(row), 'category': row['category'] or '', 'interests': own_interests(row)}


@app.get('/api/v1/blocks')
def get_blocks(user=Depends(current)):
    with db() as c:
        rows = c.execute(
            'SELECT p.* FROM blocks b JOIN people p ON p.id=b.blocked_id '
            'WHERE b.blocker_id=? ORDER BY b.created_at DESC',
            (user['id'],),
        ).fetchall()
        return {'items': [settings_person(r) for r in rows]}


@app.post('/api/v1/blocks/{person_id}', status_code=201)
def block_person(person_id: str, user=Depends(current)):
    if person_id == user['id']:
        fail(422, 'Cannot block yourself')
    with db() as c:
        if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO blocks(blocker_id,blocked_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


@app.delete('/api/v1/blocks/{person_id}')
def unblock_person(person_id: str, user=Depends(current)):
    with db() as c:
        c.execute('DELETE FROM blocks WHERE blocker_id=? AND blocked_id=?', (user['id'], person_id))
    return {'ok': True}


@app.get('/api/v1/me/hidden-recommendations')
def get_hidden_recommendations(user=Depends(current)):
    with db() as c:
        rows = c.execute(
            'SELECT p.* FROM hidden_recommendations h JOIN people p ON p.id=h.target_id '
            'WHERE h.person_id=? AND p.active=1 AND p.deleted=0 ORDER BY h.created_at DESC',
            (user['id'],),
        ).fetchall()
        return {'items': [settings_person(r) for r in rows]}


@app.post('/api/v1/me/hidden-recommendations/{person_id}', status_code=201)
def hide_recommendation(person_id: str, user=Depends(current)):
    if person_id == user['id']:
        fail(422, 'Cannot hide yourself')
    with db() as c:
        if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (person_id,)).fetchone():
            fail(404, 'Participant not found')
        c.execute(
            'INSERT OR IGNORE INTO hidden_recommendations(person_id,target_id,created_at) VALUES(?,?,?)',
            (user['id'], person_id, datetime.now(timezone.utc).isoformat()),
        )
    return {'ok': True}


@app.delete('/api/v1/me/hidden-recommendations/{person_id}')
def restore_recommendation(person_id: str, user=Depends(current)):
    with db() as c:
        c.execute('DELETE FROM hidden_recommendations WHERE person_id=? AND target_id=?', (user['id'], person_id))
    return {'ok': True}


class ReportCreate(Model):
    target_type: Literal['person', 'message', 'group']
    target_id: str = Field(min_length=1, max_length=100)
    reason: str = Field(min_length=1, max_length=100)
    comment: str = Field(default='', max_length=2000)


@app.post('/api/v1/reports', status_code=201)
def create_report(data: ReportCreate, request: Request, user=Depends(current)):
    rate_limit(request, 'report:' + user['id'], 30, 600)
    target_user_id = ''
    with db() as c:
        if data.target_type == 'person':
            target = c.execute('SELECT id FROM people WHERE id=? AND active=1 AND deleted=0', (data.target_id,)).fetchone()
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
        elif data.target_type == 'message':
            target = c.execute(
                'SELECT m.sender_id FROM messages m JOIN chats ch ON ch.id=m.chat_id '
                'WHERE m.id=? AND (ch.a=? OR ch.b=?)',
                (data.target_id, user['id'], user['id']),
            ).fetchone()
            if not target:
                target = c.execute(
                    'SELECT m.sender_id FROM group_messages m JOIN group_members gm ON gm.group_id=m.group_id AND gm.person_id=? '
                    'WHERE m.id=?', (user['id'], data.target_id),
                ).fetchone()
            if not target:
                fail(404, 'Message not found')
            target_user_id = target['sender_id']
        else:
            fail(422, 'Unsupported report target')
        c.execute(
            'INSERT INTO reports(id,reporter_id,target_type,target_id,target_user_id,reason,comment,created_at) '
            'VALUES(?,?,?,?,?,?,?,?)',
            (secrets.token_hex(16), user['id'], data.target_type, data.target_id, target_user_id,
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
    with db() as c:
        row = c.execute(
            "SELECT * FROM tokens WHERE person_id=? AND kind='api' AND (id=? OR substr(hash,1,16)=?)",
            (user['id'], session_id, session_id),
        ).fetchone()
        if not row:
            fail(404, 'Session not found')
        if row['hash'] == current_hash:
            fail(422, 'Current session cannot be ended separately')
        c.execute('DELETE FROM tokens WHERE hash=?', (row['hash'],))
    return {'ok': True}


@app.post('/api/v1/me/sessions/revoke-others')
def revoke_other_sessions(request: Request, user=Depends(current)):
    current_hash = request_api_hash(request)
    with db() as c:
        c.execute("DELETE FROM tokens WHERE person_id=? AND kind='api' AND hash!=?", (user['id'], current_hash))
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
    demo_mail = os.environ.get('SBS_DEMO_MAIL') == '1'
    if not demo_mail:
        smtp_settings()
    code = f'{secrets.randbelow(1000000):06d}'
    if not demo_mail:
        try:
            deliver_delete_code(email, code)
        except Exception:
            fail(503, 'Code delivery unavailable')
    with db() as c:
        c.execute(
            'INSERT INTO delete_codes(person_id,code_hash,expires,attempts) VALUES(?,?,?,0) '
            'ON CONFLICT(person_id) DO UPDATE SET code_hash=excluded.code_hash,expires=excluded.expires,attempts=0',
            (user['id'], credential_key(user['id'] + ':' + code), time.time() + 600),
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
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM delete_codes WHERE person_id=?', (uid,)).fetchone()
        if not row or row['expires'] <= time.time():
            error = (401, 'Invalid or expired code')
        elif row['attempts'] >= 5:
            error = (429, 'Too many attempts')
        else:
            c.execute('UPDATE delete_codes SET attempts=attempts+1 WHERE person_id=?', (uid,))
            if not hmac.compare_digest(row['code_hash'], credential_key(uid + ':' + data.code)):
                error = (401, 'Invalid or expired code')
            else:
                c.execute(
                    "UPDATE people SET active=0,deleted=1,code_hash=NULL,code_key=NULL,access_code_cipher='' WHERE id=?",
                    (uid,),
                )
                c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND status='queued'", (uid,))
                c.execute('DELETE FROM tokens WHERE person_id=?', (uid,))
                c.execute('DELETE FROM auth_selections WHERE person_id=?', (uid,))
                c.execute('DELETE FROM auth_challenges WHERE person_id=?', (uid,))
                c.execute('DELETE FROM delete_codes WHERE person_id=?', (uid,))
                c.execute('DELETE FROM blocks WHERE blocker_id=? OR blocked_id=?', (uid, uid))
                c.execute('DELETE FROM hidden_recommendations WHERE person_id=? OR target_id=?', (uid, uid))
                c.execute('DELETE FROM schedule_overrides WHERE person_id=?', (uid,))
                c.execute('DELETE FROM user_availability_slots WHERE user_id=?', (uid,))
    # Raise after commit so incremented attempts counter is never rolled back.
    if error is not None:
        fail(*error)
    return {'ok': True}


@app.patch('/api/v1/profile')
def update_profile(data: ProfilePatch, user=Depends(current)):
    changes = data.model_dump(exclude_none=True)
    with db() as c:
        for key,value in changes.items():
            c.execute(f'UPDATE people SET {key}=? WHERE id=?', (value,user['id']))
        return profile(c.execute('SELECT * FROM people WHERE id=?',(user['id'],)).fetchone())


def content(c,kind):
    return [json.loads(r['data']) for r in c.execute('SELECT data FROM content WHERE kind=? ORDER BY id',(kind,))]


@app.get('/api/v1/bootstrap')
def bootstrap(user=Depends(current)):
    with db() as c:
        sessions = public_sessions(c, user['id'])
        result = {'sessions': sessions}
        for kind in ('posts','partners'):
            result[kind] = [item for item in content(c,kind) if item.get('label') in ('PUBLISHED','ARCHIVE2026','ADAPTED2027')]
        hidden_blocks = {r['blocker_id'] if r['blocked_id'] == user['id'] else r['blocked_id'] for r in c.execute('SELECT blocker_id,blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?', (user['id'], user['id']))}
        people_rows = [r for r in c.execute("SELECT * FROM people WHERE active=1 AND deleted=0 AND id NOT IN ('admin','admin_viewer') ORDER BY name") if r['id'] not in hidden_blocks]
        result['people'] = [public_person(r, user['id'], c) for r in people_rows]
        result['people'].extend({'id':x['id'],'name':x['name'],'role':'speaker_archive2026','position':x['description'],'bio':x['description'],'company':'Сириус.Биотех 2026','avatar_url':SPEAKER_PHOTOS.get(x['id'],x.get('avatar_url','')),'archive':True,'year':2026,'source_url':x['source_url']} for x in content(c,'speakers'))
        return result


def require_chat(c, chat_id, user):
    row = c.execute('SELECT * FROM chats WHERE id=? AND (a=? OR b=?)',(chat_id,user['id'],user['id'])).fetchone()
    if not row:
        fail()
    return row


def chat_view(c,row,user):
    other = row['b'] if row['a']==user['id'] else row['a']
    person = c.execute('SELECT name,avatar_url FROM people WHERE id=?',(other,)).fetchone()
    last = c.execute('SELECT id,text,created_at,attachment_id FROM messages WHERE chat_id=? ORDER BY id DESC LIMIT 1',(row['id'],)).fetchone()
    state = c.execute('SELECT * FROM chat_states WHERE chat_id=? AND person_id=?',(row['id'],user['id'])).fetchone()
    read = state['last_read'] if state else 0
    unread = c.execute('SELECT COUNT(*) FROM messages WHERE chat_id=? AND sender_id!=? AND id>?',(row['id'],user['id'],read)).fetchone()[0]
    return {'id':row['id'],'kind':'direct','person_id':other,'group_id':'','member_count':2,'last_sender_name':'','title':person['name'],'avatar_url':person['avatar_url'] or '', 'last_message':(last['text'] or ('Фото' if last['attachment_id'] else '')) if last else '', 'updated_at':last['created_at'] if last else None,'last_message_id':last['id'] if last else 0,'unread':unread,'hidden':bool(state and state['hidden']),'muted':bool(state and state['muted']),'online':presence_online(c, other)}


def require_conversation(c, conversation_id, user):
    chat = c.execute('SELECT * FROM chats WHERE id=? AND (a=? OR b=?)', (conversation_id, user['id'], user['id'])).fetchone()
    if chat:
        return 'direct', chat, None
    group = c.execute('SELECT * FROM groups WHERE id=?', (conversation_id,)).fetchone()
    if group:
        member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (conversation_id, user['id'])).fetchone()
        if member:
            return 'group', group, member
    fail()


class TypingState(Model):
    typing: bool = False


@app.post('/api/v1/chats/{chat_id}/typing')
def update_typing(chat_id: str, data: TypingState, user=Depends(current)):
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            recipients = [r['person_id'] for r in c.execute('SELECT person_id FROM group_members WHERE group_id=? AND person_id!=?', (chat_id, user['id']))]
        else:
            recipients = [row['b'] if row['a'] == user['id'] else row['a']]
    set_typing_state(chat_id, user['id'], data.typing)
    publish_users(recipients, 'typing', {'chat_id': chat_id, 'person_id': user['id'], 'typing': data.typing})
    return {'ok': True, 'typing': data.typing}


@app.get('/api/v1/chats/{chat_id}/activity')
def chat_activity(chat_id: str, user=Depends(current)):
    now = time.time()
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            typing_ids = typing_person_ids(chat_id, user['id'])
            people = []
            if typing_ids:
                marks = ','.join('?' for _ in typing_ids)
                for p in c.execute(f'SELECT id,name FROM people WHERE id IN ({marks})', typing_ids):
                    people.append({'id': p['id'], 'name': p['name']})
            return {'kind': 'group', 'online': False, 'last_seen': '', 'typing': bool(people), 'typing_users': people}
        peer_id = row['b'] if row['a'] == user['id'] else row['a']
        peer = c.execute('SELECT last_seen FROM people WHERE id=?', (peer_id,)).fetchone()
        last_seen = float(peer['last_seen']) if peer and peer['last_seen'] else 0.0
        return {
            'kind': 'direct',
            'online': _is_online(last_seen, now),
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
        (group_id, actor_id, text, created_at or datetime.now().astimezone().isoformat()),
    )
    return cursor.lastrowid


def group_members_with_reads(c, group_id):
    return c.execute(
        "SELECT gm.person_id, gm.role, gm.last_read, p.name, p.avatar_url "
        "FROM group_members gm JOIN people p ON p.id=gm.person_id WHERE gm.group_id=? "
        "ORDER BY CASE gm.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END, p.name",
        (group_id,),
    ).fetchall()


def group_unread(c, group_id, member):
    return c.execute(
        'SELECT COUNT(*) FROM group_messages WHERE group_id=? AND kind=\'message\' AND sender_id!=? AND id>? AND id>?',
        (group_id, member['person_id'], member['last_read'] or 0, member['cleared_before'] or 0),
    ).fetchone()[0]


def group_preview(row):
    if not row:
        return ''
    text = (row['text'] or '').strip()
    if text:
        return text
    attachments = message_attachments(row)['attachments']
    if not attachments:
        return ''
    first = attachments[0]
    return 'Фото' if str(first.get('mime', '')).startswith('image/') else (first.get('name') or 'Файл')


def group_chat_view(c, group, member):
    last = c.execute(
        "SELECT gm.*, p.name AS sender_name FROM group_messages gm "
        "LEFT JOIN people p ON p.id=gm.sender_id WHERE gm.group_id=? AND gm.id>? ORDER BY gm.id DESC LIMIT 1",
        (group['id'], member['cleared_before'] or 0),
    ).fetchone()
    count = c.execute('SELECT COUNT(*) FROM group_members WHERE group_id=?', (group['id'],)).fetchone()[0]
    return {
        'id': group['id'], 'kind': 'group', 'person_id': '', 'group_id': group['id'],
        'member_count': count, 'title': group['title'], 'avatar_url': group['avatar_url'] or '',
        'last_message': group_preview(last), 'last_sender_name': ('' if last and last['kind'] == 'system' else (last['sender_name'] or '')) if last else '',
        'updated_at': last['created_at'] if last else group['created_at'],
        'last_message_id': last['id'] if last else 0,
        'unread': group_unread(c, group['id'], member),
        'hidden': bool(member['hidden']), 'muted': bool(member['muted']), 'online': False,
    }


def group_message_view(row, members, user_id):
    if row['kind'] == 'system':
        return message_view(row, user_id, read=False, read_by=[], read_count=0)
    if row['sender_id'] != user_id:
        return message_view(row, user_id, read=False, read_by=[], read_count=0)
    readers = [
        {'id': m['person_id'], 'name': m['name'], 'avatar_url': m['avatar_url'] or ''}
        for m in members
        if m['person_id'] != row['sender_id'] and (m['last_read'] or 0) >= row['id']
    ]
    return message_view(row, user_id, read=bool(readers), read_by=readers, read_count=len(readers))


def group_message_row(c, group_id, message_id):
    return c.execute(
        "SELECT gm.*, p.name AS sender_name, p.avatar_url AS sender_avatar_url "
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


def delete_group_completely(c, group_id):
    delete_group_files(c, group_id)
    c.execute('DELETE FROM group_messages WHERE group_id=?', (group_id,))
    c.execute('DELETE FROM group_members WHERE group_id=?', (group_id,))
    c.execute('DELETE FROM groups WHERE id=?', (group_id,))


class ChatState(Model):
    hidden: bool | None = None
    muted: bool | None = None
    last_read: int | None = Field(default=None,ge=0)


@app.put('/api/v1/chats/{chat_id}/state')
def update_chat_state(chat_id: str,data: ChatState,user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            if data.last_read and not c.execute('SELECT 1 FROM group_messages WHERE group_id=? AND id=?',(chat_id,data.last_read)).fetchone():
                fail(422,'Read marker does not belong to this chat')
            values = data.model_dump(exclude_none=True)
            for key, value in values.items():
                if key == 'last_read':
                    c.execute('UPDATE group_members SET last_read=MAX(last_read,?) WHERE group_id=? AND person_id=?', (value, chat_id, user['id']))
                elif key in ('hidden', 'muted'):
                    c.execute('UPDATE group_members SET '+key+'=? WHERE group_id=? AND person_id=?', (int(value), chat_id, user['id']))
            fresh = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (chat_id, user['id'])).fetchone()
            return group_chat_view(c, row, fresh)
        if data.last_read and not c.execute('SELECT 1 FROM messages WHERE chat_id=? AND id=?',(chat_id,data.last_read)).fetchone():
            fail(422,'Read marker does not belong to this chat')
        c.execute('INSERT OR IGNORE INTO chat_states(chat_id,person_id) VALUES(?,?)',(chat_id,user['id']))
        for key,value in data.model_dump(exclude_none=True).items():
            if key=='last_read':
                c.execute('UPDATE chat_states SET last_read=MAX(last_read,?) WHERE chat_id=? AND person_id=?',(value,chat_id,user['id']))
            else:
                c.execute('UPDATE chat_states SET '+key+'=? WHERE chat_id=? AND person_id=?',(int(value),chat_id,user['id']))
        return chat_view(c,row,user)


@app.get('/api/v1/chats')
def chats(limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(current)):
    with db() as c:
        blocked = {r['blocked_id'] for r in c.execute('SELECT blocked_id FROM blocks WHERE blocker_id=?', (user['id'],))}
        blocked |= {r['blocker_id'] for r in c.execute('SELECT blocker_id FROM blocks WHERE blocked_id=?', (user['id'],))}
        items = [chat_view(c,r,user) for r in c.execute('SELECT * FROM chats WHERE a=? OR b=? ORDER BY id',(user['id'],user['id'])) if (r['b'] if r['a']==user['id'] else r['a']) not in blocked]
        for link in c.execute('SELECT group_id FROM group_members WHERE person_id=? AND hidden=0', (user['id'],)).fetchall():
            group = c.execute('SELECT * FROM groups WHERE id=?', (link['group_id'],)).fetchone()
            member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (link['group_id'], user['id'])).fetchone()
            if group and member:
                items.append(group_chat_view(c, group, member))
        items.sort(key=lambda item: item.get('updated_at') or '', reverse=True)
        return items[offset:offset+limit]


class PersonRef(Model):
    person_id: str = Field(min_length=1,max_length=100)


@app.post('/api/v1/chats',status_code=201)
def create_chat(data: PersonRef,user=Depends(current)):
    if data.person_id == user['id']:
        fail(422,'Cannot create a direct conversation with yourself')
    a,b = sorted((data.person_id,user['id']))
    with db() as c:
        if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1',(data.person_id,)).fetchone():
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
def create_group(data: GroupCreate, user=Depends(current)):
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
            if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (pid,)).fetchone():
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
        for pid in ids:
            c.execute(
                "INSERT INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
                (gid, pid, 'member', now),
            )
        group = c.execute('SELECT * FROM groups WHERE id=?', (gid,)).fetchone()
        member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (gid, user['id'])).fetchone()
        return group_info_view(c, group, member)


@app.get('/api/v1/groups/{group_id}')
def get_group(group_id: str, user=Depends(current)):
    with db() as c:
        group, member = require_group(c, group_id, user)
        return group_info_view(c, group, member)


@app.patch('/api/v1/groups/{group_id}')
def update_group(group_id: str, data: GroupUpdate, user=Depends(current)):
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
        return group_info_view(c, fresh, member)


@app.patch('/api/v1/groups/{group_id}/permissions')
def update_group_permissions(group_id: str, data: GroupPermissionsUpdate, user=Depends(current)):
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
        return group_info_view(c, fresh, member)


@app.post('/api/v1/groups/{group_id}/avatar')
async def upload_group_avatar(group_id: str, request: Request, user=Depends(current)):
    with db() as c:
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'edit_info'):
            fail(403, 'Not allowed to edit this group')
    url = await receive_avatar(request)
    path = avatar_path(url)
    try:
        with db() as c:
            c.execute('BEGIN IMMEDIATE')
            group, member = require_group(c, group_id, user)
            if not can_group(group, member, 'edit_info'):
                fail(403, 'Not allowed to edit this group')
            old = group['avatar_url'] or ''
            c.execute('UPDATE groups SET avatar_url=? WHERE id=?', (url, group_id))
            verb = actor_verb(c, user['id'], 'обновила', 'обновил')
            add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} фото группы")
            if old.startswith('/media/avatars/') and old != url:
                try:
                    old_path = avatar_path(old)
                    if old_path.parent == AVATAR_DIR:
                        old_path.unlink(missing_ok=True)
                except Exception:
                    pass
            fresh = c.execute('SELECT * FROM groups WHERE id=?', (group_id,)).fetchone()
            return group_info_view(c, fresh, member)
    except Exception:
        path.unlink(missing_ok=True)
        raise


@app.post('/api/v1/groups/{group_id}/members')
def add_group_members(group_id: str, data: GroupMembersAdd, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if not can_group(group, member, 'add_members'):
            fail(403, 'Not allowed to add participants')
        now = datetime.now().astimezone().isoformat()
        seen = set()
        added_names = []
        for pid in data.person_ids:
            if not pid or pid == user['id'] or pid in seen:
                continue
            seen.add(pid)
            if c.execute('SELECT 1 FROM group_members WHERE group_id=? AND person_id=?', (group_id, pid)).fetchone():
                continue
            person = c.execute('SELECT id,name FROM people WHERE id=? AND active=1 AND deleted=0', (pid,)).fetchone()
            if not person:
                fail(404, 'Participant not found')
            if blocked_pair(c, user['id'], pid):
                fail(403, 'User is blocked')
            c.execute(
                "INSERT INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
                (group_id, pid, 'member', now),
            )
            added_names.append(person['name'])
        if added_names:
            verb = actor_verb(c, user['id'], 'добавила', 'добавил')
            if len(added_names) == 1:
                text = f"{user['name']} {verb} участника: {added_names[0]}"
            else:
                text = f"{user['name']} {verb} участников: " + ', '.join(added_names)
            add_group_system_message(c, group_id, user['id'], text)
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        return group_info_view(c, group, fresh_member)


@app.patch('/api/v1/groups/{group_id}/members/{person_id}')
def update_group_member(group_id: str, person_id: str, data: GroupMemberPatch, user=Depends(current)):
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
        c.execute('UPDATE group_members SET role=? WHERE group_id=? AND person_id=?', (data.role, group_id, person_id))
        verb = actor_verb(c, user['id'], 'назначила', 'назначил') if data.role == 'admin' else actor_verb(c, user['id'], 'сняла', 'снял')
        text = (
            f"{user['name']} {verb} {target['name']} администратором"
            if data.role == 'admin'
            else f"{user['name']} {verb} права администратора с {target['name']}"
        )
        add_group_system_message(c, group_id, user['id'], text)
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        return group_info_view(c, group, fresh_member)


@app.delete('/api/v1/groups/{group_id}/members/{person_id}')
def remove_group_member(group_id: str, person_id: str, user=Depends(current)):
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
        c.execute('DELETE FROM group_members WHERE group_id=? AND person_id=?', (group_id, person_id))
        verb = actor_verb(c, user['id'], 'исключила', 'исключил')
        add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} участника: {target['name']}")
        fresh_member = c.execute('SELECT * FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id'])).fetchone()
        return group_info_view(c, group, fresh_member)


@app.post('/api/v1/groups/{group_id}/leave')
def leave_group(group_id: str, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        group, member = require_group(c, group_id, user)
        if member['role'] == 'owner':
            candidates = c.execute(
                "SELECT person_id FROM group_members WHERE group_id=? AND person_id!=? "
                "ORDER BY CASE role WHEN 'admin' THEN 0 ELSE 1 END, joined_at, person_id",
                (group_id, user['id']),
            ).fetchall()
            if not candidates:
                delete_group_completely(c, group_id)
                return {'ok': True, 'deleted': True}
            new_owner = candidates[0]['person_id']
            c.execute("UPDATE group_members SET role='owner' WHERE group_id=? AND person_id=?", (group_id, new_owner))
            c.execute('UPDATE groups SET owner_id=? WHERE id=?', (new_owner, group_id))
        verb = actor_verb(c, user['id'], 'покинула', 'покинул')
        add_group_system_message(c, group_id, user['id'], f"{user['name']} {verb} группу")
        c.execute('DELETE FROM group_members WHERE group_id=? AND person_id=?', (group_id, user['id']))
        return {'ok': True, 'deleted': False}


@app.delete('/api/v1/groups/{group_id}')
def delete_group(group_id: str, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        _, member = require_group(c, group_id, user)
        if member['role'] != 'owner':
            fail(403, 'Only the group owner can delete the group')
        delete_group_completely(c, group_id)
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
    value.update(extra)
    if 'read' not in value:
        value['read'] = False
    return value


@app.get('/api/v1/chats/{chat_id}/messages')
def messages(chat_id: str,limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(current)):
    with db() as c:
        kind, row, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            members = group_members_with_reads(c, chat_id)
            rows = c.execute(
                "SELECT gm.*, p.name AS sender_name, p.avatar_url AS sender_avatar_url FROM group_messages gm "
                "LEFT JOIN people p ON p.id=gm.sender_id WHERE gm.group_id=? AND gm.id>? ORDER BY gm.id LIMIT ? OFFSET ?",
                (chat_id, member['cleared_before'] or 0, limit, offset),
            ).fetchall()
            return [group_message_view(r, members, user['id']) for r in rows]
        seen = peer_last_read(c,chat_id,user['id'])
        return [
            message_view(r, user['id'], read=bool(r['sender_id']==user['id'] and r['id']<=seen))
            for r in c.execute('SELECT * FROM messages WHERE chat_id=? ORDER BY id LIMIT ? OFFSET ?',(chat_id,limit,offset))
        ]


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
            if existing['text'] != data.text or [x['id'] for x in existing_meta] != desired_ids:
                fail(409, 'client_message_id already used with different text or attachments')
            if existing['reply_to_id'] != data.reply_to_id:
                fail(409, 'client_message_id already used with different reply')
            if existing['forwarded_from'] != (data.forwarded_from or '').strip():
                fail(409, 'client_message_id already used with different forward')
            row = group_message_row(c, group_id, existing['id'])
            return group_message_view(row, group_members_with_reads(c, group_id), user['id'])
    reply_preview = ''
    reply_sender = ''
    if data.reply_to_id is not None:
        original = c.execute('SELECT * FROM group_messages WHERE id=? AND group_id=?', (data.reply_to_id, group_id)).fetchone()
        if not original or original['kind'] == 'system':
            fail(422, 'Reply target not found')
        sender_row = c.execute('SELECT name FROM people WHERE id=?', (original['sender_id'],)).fetchone()
        reply_sender = sender_row['name'] if sender_row else 'Участник'
        reply_preview = (original['text'] or '').strip()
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
                'size': image_path.stat().st_size if image_path.is_file() else 0,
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
        (group_id, user['id'], data.text, datetime.now().astimezone().isoformat(), client_id,
         json.dumps(attachment_meta, ensure_ascii=False), data.reply_to_id, reply_preview[:500],
         reply_sender[:160], (data.forwarded_from or '').strip()[:160]),
    )
    for meta in attachment_meta:
        c.execute('UPDATE chat_images SET message_id=? WHERE id=?', (cursor.lastrowid, meta['id']))
        c.execute('UPDATE chat_files SET message_id=? WHERE id=?', (cursor.lastrowid, meta['id']))
    row = group_message_row(c, group_id, cursor.lastrowid)
    preview = (data.text or '').strip() or ('Фото' if desired_ids else 'Вложение')
    group_recipients = [target['person_id'] for target in c.execute('SELECT person_id FROM group_members WHERE group_id=? AND person_id!=?', (group_id, user['id'])).fetchall()]
    for target_id in group_recipients:
        add_notification(c, target_id, 'chat', f"{user['name']} в группе «{group['title']}»", preview, 'group', group_id, actor_id=user['id'])
    publish_users(group_recipients + [user['id']], 'message', {'chat_id': group_id})
    return group_message_view(row, group_members_with_reads(c, group_id), user['id'])


@app.post('/api/v1/chats/{chat_id}/messages',status_code=201)
def send_message(chat_id: str,data: Message,request: Request,user=Depends(current)):
    rate_limit(request,'message:'+user['id'],120,60)
    with db() as c:
        # Serialize retries before checking the per-chat, per-sender key.
        c.execute('BEGIN IMMEDIATE')
        kind, conversation, member = require_conversation(c, chat_id, user)
        if kind == 'group':
            return send_group_message(c, conversation, member, data, user)
        chat_row = conversation
        peer_id = chat_row['b'] if chat_row['a']==user['id'] else chat_row['a']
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
                if existing['text'] != data.text or [x['id'] for x in existing_meta] != desired_ids:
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
            sender_row = c.execute('SELECT name FROM people WHERE id=?', (original['sender_id'],)).fetchone()
            reply_sender = sender_row['name'] if sender_row else 'Участник'
            reply_preview = (original['text'] or '').strip()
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
                    'size': image_path.stat().st_size if image_path.is_file() else 0,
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
            (chat_id,user['id'],data.text,datetime.now().astimezone().isoformat(),client_id,
             first_meta['id'], first_meta.get('name',''), first_meta.get('mime',''), first_meta.get('size',0),
             json.dumps(attachment_meta, ensure_ascii=False), data.reply_to_id, reply_preview[:500], reply_sender[:160],
             (data.forwarded_from or '').strip()[:160]),
        )
        for meta in attachment_meta:
            c.execute('UPDATE chat_images SET message_id=? WHERE id=?',(cursor.lastrowid,meta['id']))
            c.execute('UPDATE chat_files SET message_id=? WHERE id=?',(cursor.lastrowid,meta['id']))
        c.execute('UPDATE chat_states SET hidden=0 WHERE chat_id=? AND person_id!=?',(chat_id,user['id']))
        preview = (data.text or '').strip() or ('Фото' if data.attachment_ids or data.attachment_id else 'Вложение')
        add_notification(c, peer_id, 'chat', f"Новое сообщение от {user['name']}", preview, 'chat', chat_id, actor_id=user['id'])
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
                for quality in (88,78,68,58,48):
                    output=BytesIO()
                    image.save(output,format='JPEG',quality=quality,optimize=True)
                    if output.tell() <= AVATAR_LIMIT:
                        return output.getvalue()
                fail(413,'Image cannot be compressed to 4 MiB')
    except (UnidentifiedImageError,OSError,ValueError,SyntaxError,Image.DecompressionBombError,Image.DecompressionBombWarning):
        fail(415,'Invalid image')


@app.post('/api/v1/chats/{chat_id}/attachments', status_code=201)
async def upload_chat_image(chat_id: str, request: Request, user=Depends(current)):
    rate_limit(request,'chat-image:'+user['id'],30,60)
    with db() as c:
        require_conversation(c,chat_id,user)
        expired=[r['id'] for r in c.execute('SELECT id FROM chat_images WHERE uploader_id=? AND message_id IS NULL AND created<?',(user['id'],time.time()-86400))]
        c.executemany('DELETE FROM chat_images WHERE id=?',[(i,) for i in expired])
        if c.execute('SELECT COUNT(*) FROM chat_images WHERE uploader_id=? AND message_id IS NULL',(user['id'],)).fetchone()[0]>=20:
            fail(429,'Too many pending images')
    for image_id in expired:
        (CHAT_IMAGE_DIR / (image_id+'.jpg')).unlink(missing_ok=True)
    async with request.form(max_files=1,max_fields=0) as form:
        file=form.get('file')
        if len(form.multi_items())!=1 or not isinstance(file,UploadFile):
            fail(422,'Exactly one file is required')
        if file.content_type not in ('image/jpeg','image/png','image/webp'):
            fail(415,'Only JPEG, PNG and WebP images are supported')
        raw=await file.read(AVATAR_LIMIT+1)
        if len(raw)>AVATAR_LIMIT:
            fail(413,'Compressed image must not exceed 4 MiB')
        image=await run_in_threadpool(normalize_chat_image,raw,file.content_type)
    CHAT_IMAGE_DIR.mkdir(parents=True,exist_ok=True)
    image_id=secrets.token_hex(32)
    path=CHAT_IMAGE_DIR / (image_id+'.jpg')
    try:
        with path.open('xb') as output:
            os.chmod(path,0o600)
            output.write(image)
        with db() as c:
            require_conversation(c,chat_id,user)
            c.execute('INSERT INTO chat_images(id,chat_id,uploader_id,created) VALUES(?,?,?,?)',(image_id,chat_id,user['id'],time.time()))
    except Exception:
        path.unlink(missing_ok=True)
        raise
    return {'attachment_id':image_id}


@app.get('/api/v1/chats/{chat_id}/attachments/{image_id}')
def get_chat_image(chat_id: str,image_id: str,user=Depends(current)):
    if not re.fullmatch(r'[0-9a-f]{64}',image_id):
        fail()
    with db() as c:
        require_conversation(c,chat_id,user)
        if not c.execute('SELECT 1 FROM chat_images WHERE id=? AND chat_id=? AND message_id IS NOT NULL',(image_id,chat_id)).fetchone():
            fail()
    path=CHAT_IMAGE_DIR / (image_id+'.jpg')
    if path.is_symlink() or not path.is_file():
        fail()
    return FileResponse(path,media_type='image/jpeg',headers={
        'Cache-Control':'private, no-store',
        'X-Content-Type-Options':'nosniff',
        'Content-Security-Policy':"default-src 'none'; sandbox",
    })


@app.delete('/api/v1/chats/{chat_id}/messages/{message_id}')
def delete_chat_message(chat_id: str, message_id: int, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, _, _ = require_conversation(c, chat_id, user)
        table = 'group_messages' if kind == 'group' else 'messages'
        key = 'group_id' if kind == 'group' else 'chat_id'
        row = c.execute(f'SELECT * FROM {table} WHERE id=? AND {key}=?', (message_id, chat_id)).fetchone()
        if not row:
            fail(404, 'Message not found')
        if row['sender_id'] != user['id']:
            fail(403, 'Only the sender can delete this message')
        if table == 'group_messages' and row['kind'] == 'system':
            fail(403, 'System messages cannot be deleted')
        for meta in message_attachments(row)['attachments']:
            if c.execute('SELECT 1 FROM chat_images WHERE id=?', (meta['id'],)).fetchone():
                (CHAT_IMAGE_DIR / (meta['id'] + '.jpg')).unlink(missing_ok=True)
                c.execute('DELETE FROM chat_images WHERE id=?', (meta['id'],))
            if c.execute('SELECT 1 FROM chat_files WHERE id=?', (meta['id'],)).fetchone():
                (CHAT_FILE_DIR / meta['id']).unlink(missing_ok=True)
                c.execute('DELETE FROM chat_files WHERE id=?', (meta['id'],))
        c.execute(f'DELETE FROM {table} WHERE id=? AND {key}=?', (message_id, chat_id))
    return {'ok': True}


@app.post('/api/v1/chats/{chat_id}/files', status_code=201)
async def upload_chat_file(chat_id: str, request: Request, user=Depends(current)):
    rate_limit(request, 'chat-file:' + user['id'], 30, 60)
    with db() as c:
        require_conversation(c, chat_id, user)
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
    async with request.form(max_files=1, max_fields=0) as form:
        file = form.get('file')
        if len(form.multi_items()) != 1 or not isinstance(file, UploadFile):
            fail(422, 'Exactly one file is required')
        raw = await file.read(CHAT_FILE_LIMIT + 1)
        if len(raw) > CHAT_FILE_LIMIT:
            fail(413, 'File must not exceed 10 MiB')
        name, mime = validate_chat_file_upload(file.filename or 'file', file.content_type or 'application/octet-stream', raw)
    CHAT_FILE_DIR.mkdir(parents=True, exist_ok=True)
    file_id = secrets.token_hex(32)
    path = CHAT_FILE_DIR / file_id
    try:
        with path.open('xb') as output:
            os.chmod(path, 0o600)
            output.write(raw)
        with db() as c:
            require_conversation(c, chat_id, user)
            c.execute(
                'INSERT INTO chat_files(id,chat_id,uploader_id,name,mime,size,created) VALUES(?,?,?,?,?,?,?)',
                (file_id, chat_id, user['id'], name, mime, len(raw), time.time()),
            )
    except Exception:
        path.unlink(missing_ok=True)
        raise
    return {'attachment_id': file_id, 'name': name, 'mime': mime, 'size': len(raw)}


@app.get('/api/v1/chats/{chat_id}/files/{file_id}')
def get_chat_file(chat_id: str, file_id: str, user=Depends(current)):
    if not re.fullmatch(r'[0-9a-f]{64}', file_id):
        fail()
    with db() as c:
        require_conversation(c, chat_id, user)
        row = c.execute('SELECT * FROM chat_files WHERE id=? AND chat_id=? AND message_id IS NOT NULL', (file_id, chat_id)).fetchone()
        if not row:
            fail()
    path = CHAT_FILE_DIR / file_id
    if path.is_symlink() or not path.is_file():
        fail()
    stored_mime = (row['mime'] or 'application/octet-stream').split(';', 1)[0].strip().lower()
    if stored_mime not in SAFE_SERVED_FILE_MIMES or stored_mime in BLOCKED_FILE_MIMES:
        stored_mime = 'application/octet-stream'
    is_raster = stored_mime in SAFE_INLINE_RASTER_MIMES
    headers = {
        'Cache-Control': 'private, no-store',
        'X-Content-Type-Options': 'nosniff',
        'Content-Security-Policy': "default-src 'none'; sandbox",
        'Content-Disposition': safe_content_disposition(row['name'], inline=is_raster),
    }
    return FileResponse(path, media_type=stored_mime, headers=headers)


@app.delete('/api/v1/chats/{chat_id}/messages')
def clear_chat_messages(chat_id: str, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        kind, _, _ = require_conversation(c, chat_id, user)
        if kind == 'group':
            last_id = c.execute('SELECT COALESCE(MAX(id),0) FROM group_messages WHERE group_id=?', (chat_id,)).fetchone()[0]
            c.execute(
                'UPDATE group_members SET cleared_before=?, last_read=MAX(last_read,?) WHERE group_id=? AND person_id=?',
                (last_id, last_id, chat_id, user['id']),
            )
            return {'ok': True}
        require_chat(c, chat_id, user)
        c.execute('DELETE FROM messages WHERE chat_id=?', (chat_id,))
        for row in c.execute('SELECT id FROM chat_images WHERE chat_id=?', (chat_id,)):
            (CHAT_IMAGE_DIR / (row['id'] + '.jpg')).unlink(missing_ok=True)
        for row in c.execute('SELECT id FROM chat_files WHERE chat_id=?', (chat_id,)):
            (CHAT_FILE_DIR / row['id']).unlink(missing_ok=True)
        c.execute('DELETE FROM chat_images WHERE chat_id=?', (chat_id,))
        c.execute('DELETE FROM chat_files WHERE chat_id=?', (chat_id,))
        c.execute('UPDATE chat_states SET last_read=0 WHERE chat_id=?', (chat_id,))
    return {'ok': True}


class Meeting(Model):
    person_id: str = Field(min_length=1,max_length=100)
    starts_at: datetime
    location: str = Field(min_length=1,max_length=300)
    title: str = Field(min_length=1,max_length=200)
    message: str = Field(default='',max_length=2000)
    table_id: str = Field(default='',max_length=64)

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


def available_intervals(c,person_id):
    row = c.execute('SELECT data FROM meeting_availability WHERE person_id=?',(person_id,)).fetchone()
    return json.loads(row['data']) if row else []


def validate_meeting_slot(c,owner_id,person_id,start,exclude_id=None,table_id=''):
    end=start+timedelta(minutes=30)
    for row in c.execute("SELECT id,starts_at FROM meetings WHERE status IN ('pending','accepted') AND (owner_id IN (?,?) OR person_id IN (?,?))",(owner_id,person_id,owner_id,person_id)):
        previous=datetime.fromisoformat(row['starts_at'])
        if row['id']!=exclude_id and start<previous+timedelta(minutes=30) and end>previous:
            fail(409,'Selected time is already booked')
    clean_table = (table_id or '').strip()
    if clean_table:
        table_row = c.execute('SELECT is_active FROM meeting_tables WHERE table_id=?', (clean_table,)).fetchone()
        if not table_row or not table_row['is_active']:
            fail(422, 'Unknown or inactive meeting table')
        for row in c.execute("SELECT id,starts_at FROM meetings WHERE status IN ('pending','accepted') AND table_id=?", (clean_table,)):
            previous = datetime.fromisoformat(row['starts_at'])
            if row['id'] != exclude_id and start < previous + timedelta(minutes=30) and end > previous:
                fail(409, 'Selected table is already booked for this time slot')


@app.get('/api/v1/meeting-tables')
def list_meeting_tables(starts_at: datetime | None = Query(default=None), user=Depends(current)):
    with db() as c:
        tables = c.execute('SELECT table_id, label, zone, capacity, is_active FROM meeting_tables WHERE is_active=1 ORDER BY table_id').fetchall()
        booked: set[str] = set()
        if starts_at is not None:
            if starts_at.tzinfo is None:
                fail(422, 'Timezone is required')
            end = starts_at + timedelta(minutes=30)
            for row in c.execute("SELECT table_id, starts_at FROM meetings WHERE status IN ('pending','accepted') AND table_id!=''"):
                prev = datetime.fromisoformat(row['starts_at'])
                if starts_at < prev + timedelta(minutes=30) and end > prev:
                    booked.add(row['table_id'])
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


@app.put('/api/v1/admin/meeting-tables/{table_id}')
def upsert_meeting_table(table_id: str, data: MeetingTableUpdate, user=Depends(require_admin_write)):
    return _upsert_meeting_table(table_id, data)


@app.put('/admin/api/meeting-tables/{table_id}')
def admin_upsert_meeting_table(table_id: str, data: MeetingTableUpdate, user=Depends(admin)):
    return _upsert_meeting_table(table_id, data)


def _upsert_meeting_table(table_id: str, data: MeetingTableUpdate):
    clean_id = table_id.strip()
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', clean_id):
        fail(422, 'Invalid table_id')
    with db() as c:
        c.execute(
            'INSERT INTO meeting_tables(table_id,label,zone,capacity,is_active) VALUES(?,?,?,?,?) '
            'ON CONFLICT(table_id) DO UPDATE SET label=excluded.label, zone=excluded.zone, capacity=excluded.capacity, is_active=excluded.is_active',
            (clean_id, data.label, data.zone, data.capacity, int(data.is_active)),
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
    return [{'slot_date': r['slot_date'], 'slot_time': r['slot_time'], 'is_available': bool(r['is_available'])} for r in rows]


@app.get('/api/v1/availability/me')
def get_my_availability_slots(user=Depends(current)):
    with db() as c:
        return {'user_id': user['id'], 'slots': _availability_slots_list(c, user['id'])}


@app.put('/api/v1/availability/me')
def set_my_availability_slots(data: AvailabilitySlotsUpdate, user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        c.execute('DELETE FROM user_availability_slots WHERE user_id=?', (user['id'],))
        for item in data.slots:
            c.execute(
                'INSERT INTO user_availability_slots(user_id,slot_date,slot_time,is_available) VALUES(?,?,?,?) '
                'ON CONFLICT(user_id,slot_date,slot_time) DO UPDATE SET is_available=excluded.is_available',
                (user['id'], item.slot_date, item.slot_time, int(item.is_available)),
            )
        return {'user_id': user['id'], 'slots': _availability_slots_list(c, user['id'])}


@app.get('/api/v1/availability/{user_id}')
def get_user_availability_slots(user_id: str, user=Depends(current)):
    with db() as c:
        if not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0', (user_id,)).fetchone():
            fail(404, 'Participant not found')
        if user_id != user['id'] and blocked_pair(c, user['id'], user_id):
            fail(403, 'User is blocked')
        return {'user_id': user_id, 'slots': _availability_slots_list(c, user_id)}


@app.get('/api/v1/meeting-availability')
def get_availability(user=Depends(current)):
    with db() as c:
        return {'items':available_intervals(c,user['id'])}


@app.put('/api/v1/meeting-availability')
def set_availability(data: Availability,user=Depends(current)):
    items = [item.model_dump(mode='json') for item in data.items]
    with db() as c:
        c.execute('INSERT INTO meeting_availability(person_id,data) VALUES(?,?) ON CONFLICT(person_id) DO UPDATE SET data=excluded.data',(user['id'],json.dumps(items)))
    return {'items':items}


@app.get('/api/v1/meeting-options')
def meeting_options(person_id: str=Query(min_length=1,max_length=100),user=Depends(current)):
    with db() as c:
        if person_id==user['id'] or not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0',(person_id,)).fetchone():
            fail(422,'Invalid participant')
        if blocked_pair(c, user['id'], person_id):
            fail(403, 'User is blocked')
        busy=[]
        for row in c.execute("SELECT starts_at FROM meetings WHERE status IN ('pending','accepted') AND (owner_id IN (?,?) OR person_id IN (?,?))",(person_id,user['id'],person_id,user['id'])):
            start=datetime.fromisoformat(row['starts_at'])
            busy.append({'start':start.isoformat(),'end':(start+timedelta(minutes=30)).isoformat()})
        return {'busy':busy,'available':{'self':available_intervals(c,user['id']),'peer':available_intervals(c,person_id)}}


@app.get('/api/v1/meetings')
def meetings(user=Depends(current)):
    with db() as c:
        return [dict(r) for r in c.execute('SELECT * FROM meetings WHERE owner_id=? OR person_id=? ORDER BY starts_at',(user['id'],user['id']))]


@app.post('/api/v1/meetings',status_code=201)
def create_meeting(data: Meeting,user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        if data.person_id==user['id'] or not c.execute('SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0',(data.person_id,)).fetchone():
            fail(422,'Invalid participant')
        if blocked_pair(c, user['id'], data.person_id):
            fail(403, 'User is blocked')
        clean_table = (data.table_id or '').strip()
        validate_meeting_slot(c,user['id'],data.person_id,data.starts_at,table_id=clean_table)
        mid = secrets.token_hex(16)
        try:
            c.execute(
                'INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,message,table_id) VALUES(?,?,?,?,?,?,?,?,?)',
                (mid,user['id'],data.person_id,data.starts_at.isoformat(),data.location,data.title,'pending',data.message,clean_table),
            )
        except sqlite3.IntegrityError:
            fail(409, 'Selected table is already booked for this time slot')
        add_notification(c, data.person_id, 'meeting', f"Новая встреча от {user['name']}", data.title, 'meeting', mid, actor_id=user['id'])
        return dict(c.execute('SELECT * FROM meetings WHERE id=?',(mid,)).fetchone())


@app.post('/api/v1/meetings/{meeting_id}/counter',status_code=201)
def counter_meeting(meeting_id: str,data: MeetingCounter,user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)',(meeting_id,user['id'],user['id'])).fetchone()
        if not row:
            fail()
        if row['status'] != 'pending':
            fail(409,'Only pending meetings can be rescheduled')
        other = row['person_id'] if row['owner_id'] == user['id'] else row['owner_id']
        if blocked_pair(c, user['id'], other):
            fail(403, 'User is blocked')
        clean_table = (data.table_id or '').strip()
        validate_meeting_slot(c,user['id'],other,data.starts_at,meeting_id,table_id=clean_table)
        reason = 'Предложено другое время'
        closed_status = 'cancelled' if row['owner_id'] == user['id'] else 'declined'
        c.execute('UPDATE meetings SET status=?, reason=? WHERE id=?',(closed_status,reason,meeting_id))
        mid = secrets.token_hex(16)
        try:
            c.execute(
                'INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,message,table_id) VALUES(?,?,?,?,?,?,?,?,?)',
                (mid,user['id'],other,data.starts_at.isoformat(),data.location,data.title,'pending',data.message,clean_table),
            )
        except sqlite3.IntegrityError:
            fail(409, 'Selected table is already booked for this time slot')
        add_notification(c, other, 'meeting', f"{user['name']} предлагает другое время", data.title, 'meeting', mid, actor_id=user['id'])
        return dict(c.execute('SELECT * FROM meetings WHERE id=?',(mid,)).fetchone())


def _cancel_meeting_clean(meeting_id: str, reason: str | None, user: dict):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)', (meeting_id, user['id'], user['id'])).fetchone()
        if not row:
            fail()
        # Idempotent for already closed meetings to avoid 409 mismatches between PWA and KMP retries.
        if row['status'] in ('cancelled', 'declined'):
            return dict(row)
        is_owner = user['id'] == row['owner_id']
        clean_reason = (reason or '').strip()[:500]
        if row['status'] == 'pending':
            desired = 'cancelled' if is_owner else 'declined'
            final_reason = clean_reason
        else:
            desired = 'cancelled'
            final_reason = clean_reason or 'Отменено участником'
        c.execute('UPDATE meetings SET status=?, reason=? WHERE id=?', (desired, final_reason, meeting_id))
        other = row['person_id'] if is_owner else row['owner_id']
        title = f"{user['name']} отклонил(а) встречу" if desired == 'declined' else f"{user['name']} отменил(а) встречу"
        add_notification(c, other, 'meeting', title, row['title'], 'meeting', meeting_id, actor_id=user['id'])
        return dict(c.execute('SELECT * FROM meetings WHERE id=?', (meeting_id,)).fetchone())


@app.post('/api/v1/meetings/{meeting_id}/cancel')
def cancel_meeting_post(meeting_id: str, data: MeetingCancelBody | None = None, reason: str | None = Query(default=None, max_length=500), user=Depends(current)):
    effective_reason = (data.reason if data and data.reason else None) or reason
    return _cancel_meeting_clean(meeting_id, effective_reason, user)


@app.delete('/api/v1/meetings/{meeting_id}')
def cancel_meeting_delete(meeting_id: str, reason: str | None = Query(default=None, max_length=500), user=Depends(current)):
    return _cancel_meeting_clean(meeting_id, reason, user)


@app.patch('/api/v1/meetings/{meeting_id}')
def patch_meeting(meeting_id: str,data: MeetingPatch,user=Depends(current)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        row = c.execute('SELECT * FROM meetings WHERE id=? AND (owner_id=? OR person_id=?)',(meeting_id,user['id'],user['id'])).fetchone()
        if not row:
            fail()
        if row['status'] in ('cancelled','declined'):
            fail(409,'Meeting is closed')
        is_owner = user['id'] == row['owner_id']
        desired = data.status
        if row['status'] == 'pending':
            if is_owner and desired != 'cancelled':
                fail(403,'Only invitees accept or decline; only owners can withdraw')
            if not is_owner and desired == 'cancelled':
                fail(403,'Invitees can accept or decline; owners withdraw')
        elif row['status'] == 'accepted':
            if desired != 'cancelled':
                fail(409,'Only cancellation is available for an accepted meeting')
        reason = (data.reason or '').strip()
        if desired in ('declined','cancelled'):
            if row['status'] == 'accepted' and not reason:
                fail(422,'Cancellation reason is required')
        elif reason:
            fail(422,'Reason is only allowed when declining or cancelling')
        if desired == 'accepted':
            validate_meeting_slot(c,row['owner_id'],row['person_id'],datetime.fromisoformat(row['starts_at']),row['id'],table_id=row['table_id'] or '')
        try:
            c.execute(
                'UPDATE meetings SET status=?, reason=? WHERE id=?',
                (desired, reason if desired in ('declined','cancelled') else '', meeting_id),
            )
        except sqlite3.IntegrityError:
            fail(409, 'Selected table is already booked for this time slot')
        other = row['person_id'] if row['owner_id'] == user['id'] else row['owner_id']
        titles = {
            'accepted': f"{user['name']} подтвердил(а) встречу",
            'declined': f"{user['name']} отклонил(а) встречу",
            'cancelled': f"{user['name']} отменил(а) встречу",
        }
        add_notification(c, other, 'meeting', titles.get(desired, 'Статус встречи изменён'), row['title'], 'meeting', meeting_id, actor_id=user['id'])
        return dict(c.execute('SELECT * FROM meetings WHERE id=?',(meeting_id,)).fetchone())


class Favorite(Model):
    kind: Literal['sessions','people','posts','partners']
    item_id: str = Field(min_length=1,max_length=100)


class Favorites(Model):
    items: list[Favorite] = Field(max_length=1000)


@app.get('/api/v1/favorites')
def favorites(user=Depends(current)):
    with db() as c:
        return {'items':[dict(r) for r in c.execute('SELECT kind,item_id FROM favorites WHERE person_id=? ORDER BY kind,item_id',(user['id'],))]}


@app.put('/api/v1/favorites')
def set_favorites(data: Favorites,user=Depends(current)):
    with db() as c:
        for item in data.items:
            if item.kind=='people':
                exists = c.execute('SELECT 1 FROM people WHERE id=? AND active=1',(item.item_id,)).fetchone() or c.execute("SELECT 1 FROM content WHERE kind='speakers' AND id=?",(item.item_id,)).fetchone()
            else:
                exists = c.execute('SELECT 1 FROM content WHERE kind=? AND id=?',(item.kind,item.item_id)).fetchone()
            if not exists:
                fail(422,'Unknown favorite item')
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
    with db() as c:
        require_session(c,session_id)
        c.execute('INSERT INTO ratings(person_id,session_id,value,updated_at) VALUES(?,?,?,?) ON CONFLICT(person_id,session_id) DO UPDATE SET value=excluded.value,updated_at=excluded.updated_at',(user['id'],session_id,data.value,datetime.now().astimezone().isoformat()))
    return {'session_id':session_id,'value':data.value}


@app.get('/api/v1/sessions/{session_id}/rating')
def own_rating(session_id: str,user=Depends(current)):
    with db() as c:
        require_session(c,session_id)
        row = c.execute('SELECT session_id,value,updated_at FROM ratings WHERE session_id=? AND person_id=?',(session_id,user['id'])).fetchone()
        return dict(row) if row else {'session_id':session_id,'value':None,'updated_at':None}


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
    response.set_cookie(COOKIE,token,httponly=True,secure=os.getenv('COOKIE_SECURE','true').lower()=='true',samesite='strict',max_age=TOKEN_TTL,path='/admin')
    return {'csrf_token':csrf,'profile':user}


@app.post('/admin/logout')
def logout(request: Request,response: Response,user=Depends(admin)):
    with db() as c:
        c.execute('DELETE FROM tokens WHERE hash=?',(digest(request.cookies.get(COOKIE,'')),))
    response.delete_cookie(COOKIE,path='/admin')
    return {'ok':True}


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
        return admin_response(c, [{**profile(r),'active':bool(r['active']),'last_name':r['last_name'],'recovery_email':r['recovery_email'],'first_name':r['first_name'],'patronymic':r['patronymic'],'code_available':bool(r['access_code_cipher']),'mail_status': dict(mail_row) if (mail_row := c.execute('SELECT id,status,updated_at,last_error FROM mail_outbox WHERE person_id=? ORDER BY created_at DESC LIMIT 1',(r['id'],)).fetchone()) else None} for r in c.execute("SELECT * FROM people WHERE deleted=0 AND id NOT IN ('admin','admin_viewer') ORDER BY name")])


@app.post('/admin/api/participants',status_code=201)
def create_participant(data: Participant,user=Depends(admin)):
    if data.role=='organizer' and user['role']!='admin':
        fail(403,'Only admin can grant organizer access')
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
                return {'profile':profile(existing),'code':mail.unseal(existing['access_code_cipher']),'mail_id':latest['id'] if latest else None}
        email = ensure_unique_email(c, data.recovery_email)
        pid,code = secrets.token_hex(16),new_code(c)
        c.execute('INSERT INTO people(id,name,role,bio,company,position,avatar_url,code_hash,code_key,last_name,recovery_email) VALUES(?,?,?,?,?,?,?,?,?,?,?)',(pid,data.name,data.role,data.bio,data.company,data.position,data.avatar_url,password_hash(code),credential_key(code),data.last_name,email))
        c.execute('UPDATE people SET first_name=?,patronymic=?,access_code_cipher=?,registration_key=?,registration_fingerprint=? WHERE id=?',(data.first_name,data.patronymic,mail.seal(code),registration_key,fingerprint,pid))
        person = c.execute('SELECT * FROM people WHERE id=?',(pid,)).fetchone()
        mail_id = None
        if data.send_email:
            try:
                mail_id = mail.queue_invitation(c,person,code)
            except ValueError as error:
                fail(422,str(error))
        return {'profile':profile(person),'code':code,'mail_id':mail_id}



def manageable(c,pid,user):
    row = c.execute('SELECT * FROM people WHERE id=?',(pid,)).fetchone()
    if not row or row['deleted']:
        fail()
    if pid in ('admin', VIEWER_ID) or (row['role']=='organizer' and user['role']!='admin'):
        fail(403,'Protected organizer account')
    return row


@app.patch('/admin/api/participants/{pid}')
def patch_participant(pid: str,data: ParticipantPatch,user=Depends(admin)):
    if data.role=='organizer' and user['role']!='admin':
        fail(403,'Only admin can grant organizer access')
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        manageable(c,pid,user)
        changes = data.model_dump(exclude_none=True)
        if 'recovery_email' in changes:
            changes['recovery_email'] = ensure_unique_email(c, changes['recovery_email'], pid)
        if any(k in data.model_fields_set for k in ('last_name', 'recovery_email', 'active')):
            c.execute('DELETE FROM auth_selections WHERE person_id=?', (pid,))
            c.execute('DELETE FROM auth_challenges WHERE person_id=?', (pid,))
        for key,value in changes.items():
            c.execute(f'UPDATE people SET {key}=? WHERE id=?',(value,pid))
        c.execute('DELETE FROM tokens WHERE person_id=?',(pid,))
        return profile(c.execute('SELECT * FROM people WHERE id=?',(pid,)).fetchone())


@app.delete('/admin/api/participants/{pid}')
def delete_participant(pid: str,user=Depends(admin)):
    # Remove the account from participant lists while preserving chat references.
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        manageable(c,pid,user)
        c.execute("UPDATE people SET active=0,deleted=1,code_hash=NULL,code_key=NULL,access_code_cipher='' WHERE id=?",(pid,))
        c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND status='queued'",(pid,))
        c.execute('DELETE FROM tokens WHERE person_id=?',(pid,))
        c.execute('DELETE FROM auth_selections WHERE person_id=?',(pid,))
        c.execute('DELETE FROM auth_challenges WHERE person_id=?',(pid,))
        c.execute('DELETE FROM schedule_overrides WHERE person_id=?',(pid,))
        c.execute('DELETE FROM user_availability_slots WHERE user_id=?',(pid,))
    return {'ok':True}


@app.post('/admin/api/participants/{pid}/code')
def rotate_code(pid: str,user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        manageable(c,pid,user)
        code = new_code(c)
        c.execute('UPDATE people SET code_hash=?,code_key=?,access_code_cipher=? WHERE id=?',(password_hash(code),credential_key(code),mail.seal(code),pid))
        c.execute("UPDATE mail_outbox SET status='cancelled',payload='' WHERE person_id=? AND status='queued'",(pid,))
        c.execute('DELETE FROM tokens WHERE person_id=?',(pid,))
        return {'code':code}


@app.post('/admin/api/participants/{pid}/code/view')
def view_participant_code(pid: str,user=Depends(admin)):
    with db() as c:
        person = manageable(c,pid,user)
        if not person['access_code_cipher'] or not person['active']:
            fail(409,'Для старого профиля создайте новый код; прежний код восстановить нельзя.')
        return {'code':mail.unseal(person['access_code_cipher'])}


@app.get('/admin/api/mail/status')
def mail_status(user=Depends(admin)):
    return {'configured':mail.delivery_ready(),'transport':'smtp','sender_name':mail.SENDER_NAME,'sender_address':os.environ.get('SBS_SMTP_FROM',''),'domain':os.environ.get('SBS_MAIL_DOMAIN','')}


@app.post('/admin/api/participants/{pid}/invitation',status_code=202)
def send_invitation(pid: str,user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN IMMEDIATE')
        person = manageable(c,pid,user)
        if not person['access_code_cipher']:
            fail(409,'Для старого профиля сначала создайте новый код.')
        try:
            identifier = mail.queue_invitation(c,person,mail.unseal(person['access_code_cipher']))
        except ValueError as error:
            fail(422,str(error))
        return {'id':identifier,'status':c.execute('SELECT status FROM mail_outbox WHERE id=?',(identifier,)).fetchone()['status']}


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
def moderate_question(question_id: str,data: QuestionModeration,user=Depends(admin)):
    if data.status=='answered' and not data.response:
        fail(422,'An answered question requires a response')
    with db() as c:
        if not c.execute('UPDATE questions SET status=?,response=?,updated_at=? WHERE id=?',(data.status,data.response,datetime.now().astimezone().isoformat(),question_id)).rowcount:
            fail()
        return dict(c.execute('SELECT * FROM questions WHERE id=?',(question_id,)).fetchone())


@app.get('/admin/api/ratings')
def rating_inbox(session_id: str | None=Query(None,max_length=100),limit: int=Query(50,ge=1,le=100),offset: int=Query(0,ge=0),user=Depends(admin)):
    with db() as c:
        c.execute('BEGIN')
        return admin_response(c, [dict(r) for r in c.execute("""SELECT r.*,p.name AS person_name FROM ratings r
            JOIN people p ON p.id=r.person_id WHERE p.deleted=0 AND EXISTS (SELECT 1 FROM content c WHERE c.kind='sessions' AND c.id=r.session_id) AND (? IS NULL OR r.session_id=?)
            ORDER BY r.updated_at DESC,r.session_id,r.person_id LIMIT ? OFFSET ?""",(session_id,session_id,limit,offset))])


@app.delete('/admin/api/ratings/{session_id}/{person_id}')
def delete_rating(session_id: str,person_id: str,user=Depends(admin)):
    with db() as c:
        if not c.execute('DELETE FROM ratings WHERE session_id=? AND person_id=?',(session_id,person_id)).rowcount:
            fail()
    return {'ok':True}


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
def add_content(kind: str,data: Entry,user=Depends(admin)):
    kind_check(kind)
    item = {'id':secrets.token_hex(16),**data.model_dump()}
    with db() as c:
        c.execute('INSERT INTO content VALUES(?,?,?)',(kind,item['id'],json.dumps(item)))
    return item


@app.put('/admin/api/{kind}/{item_id}')
def edit_content(kind: str,item_id: str,data: Entry,user=Depends(admin)):
    kind_check(kind)
    with db() as c:
        row = c.execute('SELECT data FROM content WHERE kind=? AND id=?',(kind,item_id)).fetchone()
        if not row:
            fail()
        old = json.loads(row['data'])
        if old.get('label')=='ARCHIVE2026':
            fail(409,'Archival source records are immutable; create a new draft instead')
        item = {'id':item_id,**data.model_dump()}
        c.execute('UPDATE content SET data=? WHERE kind=? AND id=?',(json.dumps(item),kind,item_id))
    return item


@app.delete('/admin/api/{kind}/{item_id}')
def delete_content(kind: str,item_id: str,user=Depends(admin)):
    kind_check(kind)
    with db() as c:
        if not c.execute('DELETE FROM content WHERE kind=? AND id=?',(kind,item_id)).rowcount:
            fail()
        c.execute('DELETE FROM favorites WHERE kind=? AND item_id=?',(kind,item_id))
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
