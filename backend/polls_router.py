"""Polls, session Q&A (with upvotes), and session ratings router for Sirius Biotech 2027."""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from typing import Callable, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

router = APIRouter(tags=["polls_qa"])

COOKIE_NAME = "sbs_admin"
_db_fn: Callable | None = None

_SCRIPT_STYLE_RE = re.compile(r"<(script|style)\b[^>]*>.*?</\1>", re.IGNORECASE | re.DOTALL)
_HTML_TAG_RE = re.compile(r"<[^>]+>")
_CTRL_CHAR_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")
_MULTI_SPACE_RE = re.compile(r"[ \t\r\n]+")

SEED_POLLS: list[dict] = [
    {
        "id": "poll-sbs2027-focus",
        "question": "Ключевой фокус вашей компании на саммите 2027?",
        "description": "Выберите главный приоритет деловой программы вашей команды на «Сириус.Биотех 2027».",
        "session_id": "",
        "status": "active",
        "options": [
            ("opt-focus-1", "Поиск партнёров для лицензирования и совместных разработок"),
            ("opt-focus-2", "Контрактные исследования и биофармпроизводство"),
            ("opt-focus-3", "Привлечение венчурных инвестиций и грантов"),
            ("opt-focus-4", "Научные коллаборации и трансфер технологий"),
        ],
    },
    {
        "id": "poll-sbs2027-modality",
        "question": "Какая модальность покажет наибольший прорыв до 2030?",
        "description": "Интерактивное голосование пленарной сессии по перспективным терапевтическим платформам.",
        "session_id": "",
        "status": "active",
        "options": [
            ("opt-mod-1", "Генная терапия и CRISPR-редактирование (AAV / LNP)"),
            ("opt-mod-2", "мРНК-вакцины и РНК-терапевтики"),
            ("opt-mod-3", "Клеточная терапия (CAR-T / TCR-T / NK)"),
            ("opt-mod-4", "Конъюгаты антитело-препарат (ADC) и биспецифические антитела"),
            ("opt-mod-5", "AI-дизайн малых молекул и PROTAC"),
        ],
    },
    {
        "id": "poll-sbs2027-partnering",
        "question": "Оцените удобство зоны партнёринга",
        "description": "Помогите организаторам улучшить навигацию, столы 1:1 и цифровые сервисы площадки.",
        "session_id": "",
        "status": "active",
        "options": [
            ("opt-part-1", "Отлично — удобно находить столы и проводить встречи"),
            ("opt-part-2", "Хорошо, но нужно больше тихих переговорных капсул"),
            ("opt-part-3", "Удовлетворительно — не хватает навигации и напоминаний"),
            ("opt-part-4", "Пока не пользовался(ась) зоной партнёринга"),
        ],
    },
]

_SCHEMA_STATEMENTS: tuple[str, ...] = (
    """CREATE TABLE IF NOT EXISTS polls (
        id TEXT PRIMARY KEY,
        question TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        session_id TEXT NOT NULL DEFAULT '',
        status TEXT NOT NULL DEFAULT 'active',
        created_by TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL
    )""",
    """CREATE TABLE IF NOT EXISTS poll_options (
        id TEXT PRIMARY KEY,
        poll_id TEXT NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
        text TEXT NOT NULL,
        sort_order INTEGER NOT NULL DEFAULT 0
    )""",
    "CREATE INDEX IF NOT EXISTS idx_poll_options_poll ON poll_options(poll_id, sort_order)",
    """CREATE TABLE IF NOT EXISTS poll_votes (
        poll_id TEXT NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
        person_id TEXT NOT NULL,
        option_id TEXT NOT NULL REFERENCES poll_options(id) ON DELETE CASCADE,
        voted_at TEXT NOT NULL,
        PRIMARY KEY (poll_id, person_id)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_poll_votes_option ON poll_votes(option_id)",
    """CREATE TABLE IF NOT EXISTS session_qa (
        id TEXT PRIMARY KEY,
        session_id TEXT NOT NULL,
        person_id TEXT NOT NULL,
        author_name TEXT NOT NULL DEFAULT '',
        text TEXT NOT NULL,
        anonymous INTEGER NOT NULL DEFAULT 0,
        status TEXT NOT NULL DEFAULT 'published',
        answer TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL
    )""",
    "CREATE INDEX IF NOT EXISTS idx_session_qa_session ON session_qa(session_id, created_at DESC)",
    """CREATE TABLE IF NOT EXISTS session_qa_upvotes (
        qa_id TEXT NOT NULL REFERENCES session_qa(id) ON DELETE CASCADE,
        person_id TEXT NOT NULL,
        created_at TEXT NOT NULL,
        PRIMARY KEY (qa_id, person_id)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_session_qa_upvotes_qa ON session_qa_upvotes(qa_id)",
    """CREATE TABLE IF NOT EXISTS session_ratings (
        session_id TEXT NOT NULL,
        person_id TEXT NOT NULL,
        stars INTEGER NOT NULL CHECK (stars >= 1 AND stars <= 5),
        comment TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL,
        PRIMARY KEY (session_id, person_id)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_session_ratings_session ON session_ratings(session_id)",
)


def _utcnow_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def sanitize_text(raw: str, max_length: int) -> str:
    cleaned = _SCRIPT_STYLE_RE.sub(" ", raw or "")
    cleaned = _HTML_TAG_RE.sub("", cleaned)
    cleaned = _CTRL_CHAR_RE.sub("", cleaned)
    cleaned = _MULTI_SPACE_RE.sub(" ", cleaned).strip()
    if len(cleaned) > max_length:
        raise ValueError(f"Text must be at most {max_length} characters")
    return cleaned


@contextmanager
def _default_db():
    db_path = os.getenv("DATABASE_PATH", "/data/sbs.sqlite3")
    conn = sqlite3.connect(db_path, timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _get_db():
    if _db_fn is not None:
        return _db_fn()
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        if mod is not None and callable(getattr(mod, "db", None)):
            return mod.db()
    return _default_db()


def _host_candidates() -> list:
    candidates: list = []
    if _db_fn is not None:
        fn = _db_fn
        while hasattr(fn, "__wrapped__"):
            fn = fn.__wrapped__
        db_globals = getattr(fn, "__globals__", None)
        if isinstance(db_globals, dict):
            candidates.append(db_globals)
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        if mod is not None:
            candidates.append(mod)
    return candidates


def _broadcast_content_updated(kind: str = "polls", item_id: str = "", action: str = "update") -> None:
    try:
        for target in _host_candidates():
            if isinstance(target, dict):
                publish_all = target.get("publish_all")
                broadcast_fn = target.get("broadcast_content_updated") or target.get("_broadcast_content_event")
            else:
                publish_all = getattr(target, "publish_all", None)
                broadcast_fn = getattr(target, "broadcast_content_updated", None) or getattr(
                    target, "_broadcast_content_event", None
                )
            if callable(publish_all):
                publish_all("content_updated", {"kind": kind, "id": item_id, "action": action})
                return
            if callable(broadcast_fn):
                broadcast_fn(kind)
                return
    except Exception:
        pass


def _broadcast_polls_updated(poll_id: str = "", action: str = "update") -> None:
    _broadcast_content_updated("polls", poll_id, action)


def _log_admin_audit(
    conn: sqlite3.Connection,
    admin_user: dict,
    action: str,
    target_type: str,
    target_id: str,
    request: Request | None = None,
    details: dict | None = None,
) -> None:
    """Append immutable admin audit log record for /admin/polls-api, /api/v1/admin/polls & session_qa (P1-17)."""
    if not _table_exists(conn, "admin_audit_log"):
        return
    for target in _host_candidates():
        log_fn = target.get("log_admin_audit") if isinstance(target, dict) else getattr(target, "log_admin_audit", None)
        if callable(log_fn):
            log_fn(
                conn,
                admin_user.get("id", ""),
                admin_user.get("role", ""),
                action,
                target_type,
                target_id,
                request=request,
                details=details or {},
            )
            return
    ip = ""
    if request is not None:
        if request.client:
            ip = str(request.client.host or "")[:120]
        try:
            request.state.audit_logged = True
        except Exception:
            pass
    conn.execute(
        "INSERT INTO admin_audit_log(created_at,actor_id,actor_role,action,target_type,target_id,ip,details_json) "
        "VALUES(?,?,?,?,?,?,?,?)",
        (
            _utcnow_iso(),
            str(admin_user.get("id") or "")[:100],
            str(admin_user.get("role") or "")[:40],
            str(action or "")[:100],
            str(target_type or "")[:60],
            str(target_id or "")[:160],
            ip,
            json.dumps(details or {}, ensure_ascii=False),
        ),
    )


def _is_forum_closed() -> bool:
    """Check whether summit archive/read-only mode is active (matches main.forum_closed(), P1-17)."""
    for target in _host_candidates():
        fn = target.get("forum_closed") if isinstance(target, dict) else getattr(target, "forum_closed", None)
        if callable(fn):
            try:
                return bool(fn())
            except Exception:
                pass
    return os.getenv("SBS_FORUM_CLOSED", "").strip().lower() in ("1", "true", "yes", "on")


def _has_questions_table(conn: sqlite3.Connection) -> bool:
    return (
        _table_exists(conn, "questions")
        and _column_exists(conn, "questions", "status")
        and _column_exists(conn, "questions", "response")
    )


def _qa_status_to_question_status(status: str) -> str:
    if status == "answered":
        return "answered"
    if status == "hidden":
        return "hidden"
    return "pending"


def _question_status_to_qa_status(status: str) -> str:
    if status == "answered":
        return "answered"
    if status == "hidden":
        return "hidden"
    return "published"


def _sync_session_qa_to_questions(conn: sqlite3.Connection) -> None:
    """Ensure any existing `session_qa` rows are visible in `questions` (`/admin/api/questions`, P1-18)."""
    if not _has_questions_table(conn):
        return
    rows = conn.execute(
        "SELECT sq.id, sq.person_id, sq.session_id, sq.text, sq.status, sq.answer, sq.created_at "
        "FROM session_qa sq "
        "LEFT JOIN questions q ON q.id = sq.id "
        "WHERE q.id IS NULL"
    ).fetchall()
    for r in rows:
        q_status = _qa_status_to_question_status(r["status"])
        ts = r["created_at"] or _utcnow_iso()
        conn.execute(
            "INSERT OR IGNORE INTO questions(id, person_id, session_id, text, status, response, created_at, updated_at) "
            "VALUES(?, ?, ?, ?, ?, ?, ?, ?)",
            (r["id"], r["person_id"], r["session_id"], r["text"], q_status, r["answer"] or "", ts, ts),
        )


def _sync_questions_to_session_qa(conn: sqlite3.Connection, session_id: str | None = None) -> None:
    """Pull moderation changes from `questions` (`/admin/api/questions/{id}`) into `session_qa` (P1-18)."""
    if not _has_questions_table(conn):
        return
    if session_id is not None:
        rows = conn.execute(
            "SELECT sq.id, sq.status AS qa_status, sq.answer AS qa_answer, "
            "       q.status AS q_status, q.response AS q_response "
            "FROM session_qa sq "
            "JOIN questions q ON q.id = sq.id "
            "WHERE sq.session_id = ?",
            (session_id,),
        ).fetchall()
    else:
        rows = conn.execute(
            "SELECT sq.id, sq.status AS qa_status, sq.answer AS qa_answer, "
            "       q.status AS q_status, q.response AS q_response "
            "FROM session_qa sq "
            "JOIN questions q ON q.id = sq.id"
        ).fetchall()
    for r in rows:
        desired_status = _question_status_to_qa_status(r["q_status"] or "pending")
        desired_answer = r["q_response"] or ""
        if r["qa_status"] != desired_status or (r["qa_answer"] or "") != desired_answer:
            conn.execute(
                "UPDATE session_qa SET status=?, answer=? WHERE id=?",
                (desired_status, desired_answer, r["id"]),
            )


def _create_and_seed(conn: sqlite3.Connection) -> None:
    was_in_tx = conn.in_transaction
    for stmt in _SCHEMA_STATEMENTS:
        conn.execute(stmt)
    existing = conn.execute("SELECT COUNT(*) FROM polls").fetchone()[0]
    if existing == 0:
        now = _utcnow_iso()
        for poll in SEED_POLLS:
            conn.execute(
                "INSERT OR IGNORE INTO polls(id, question, description, session_id, status, created_by, created_at) "
                "VALUES(?, ?, ?, ?, ?, 'system', ?)",
                (poll["id"], poll["question"], poll["description"], poll["session_id"], poll["status"], now),
            )
            for idx, (opt_id, opt_text) in enumerate(poll["options"]):
                conn.execute(
                    "INSERT OR IGNORE INTO poll_options(id, poll_id, text, sort_order) VALUES(?, ?, ?, ?)",
                    (opt_id, poll["id"], opt_text, idx),
                )
    _sync_session_qa_to_questions(conn)
    # P2-07: Commit implicit DML transaction opened by seed INSERTs before subsequent BEGIN IMMEDIATE
    if not was_in_tx and conn.in_transaction:
        conn.commit()


_REQUIRED_TABLES: tuple[str, ...] = (
    "polls",
    "poll_options",
    "poll_votes",
    "session_qa",
    "session_qa_upvotes",
    "session_ratings",
)


def _ensure_tables(conn: sqlite3.Connection) -> None:
    placeholders = ",".join("?" for _ in _REQUIRED_TABLES)
    present = conn.execute(
        f"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN ({placeholders})",
        _REQUIRED_TABLES,
    ).fetchone()[0]
    if int(present) < len(_REQUIRED_TABLES):
        _create_and_seed(conn)


def init_tables(db_fn: Callable | sqlite3.Connection | None = None) -> None:
    """Create polls/Q&A/ratings tables and pre-seed default Sirius Biotech 2027 polls."""
    global _db_fn
    if isinstance(db_fn, sqlite3.Connection):
        _create_and_seed(db_fn)
        return
    if db_fn is not None:
        _db_fn = db_fn
    with _get_db() as conn:
        _create_and_seed(conn)


def _row_to_profile(row: sqlite3.Row) -> dict:
    keys = set(row.keys())
    return {
        "id": row["id"],
        "name": row["name"],
        "role": row["role"],
        "bio": row["bio"] if "bio" in keys else "",
        "company": row["company"] if "company" in keys else "",
        "position": row["position"] if "position" in keys else "",
        "avatar_url": (row["avatar_url"] or "") if "avatar_url" in keys else "",
    }


def _table_exists(conn: sqlite3.Connection, table_name: str) -> bool:
    return bool(
        conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
            (table_name,),
        ).fetchone()
    )


def _column_exists(conn: sqlite3.Connection, table_name: str, col_name: str) -> bool:
    return col_name in {r["name"] for r in conn.execute(f"PRAGMA table_info({table_name})").fetchall()}


def _admin_idle_seconds() -> float:
    raw = os.environ.get("SBS_ADMIN_IDLE_SECONDS")
    if raw is not None and raw.strip() != "":
        try:
            return max(1.0, float(raw.strip()))
        except ValueError:
            return 1800.0
    return 1800.0


def _require_published_session(conn: sqlite3.Connection, session_id: str) -> None:
    if not session_id or len(session_id) > 100:
        raise HTTPException(status_code=404, detail="Session not found")
    if not _table_exists(conn, "content"):
        return
    row = conn.execute(
        "SELECT data FROM content WHERE kind='sessions' AND id=?",
        (session_id,),
    ).fetchone()
    if not row:
        raise HTTPException(status_code=404, detail="Session not found")
    try:
        parsed = json.loads(row["data"])
    except Exception:
        raise HTTPException(status_code=404, detail="Session not found")
    if parsed.get("label") not in ("PUBLISHED", "ARCHIVE2026", "ADAPTED2027"):
        raise HTTPException(status_code=404, detail="Session not found")


def _lookup_token_user(token: str, kind: str) -> tuple[dict, str]:
    if not token:
        raise HTTPException(status_code=401, detail="Authentication required")
    now = time.time()
    token_h = _digest(token)
    idle_expired = False
    with _get_db() as conn:
        has_idle_col = _column_exists(conn, "tokens", "last_activity_at")
        if has_idle_col:
            row = conn.execute(
                "SELECT p.*, t.csrf, t.last_activity_at, t.last_seen AS token_last_seen, t.created AS token_created "
                "FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1",
                (token_h, kind, now),
            ).fetchone()
        else:
            row = conn.execute(
                "SELECT p.*, t.csrf FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1",
                (token_h, kind, now),
            ).fetchone()
        if not row or ("deleted" in row.keys() and row["deleted"]):
            raise HTTPException(status_code=401, detail="Session expired or invalid")
        if has_idle_col and (kind == "web" or row["role"] in ("admin", "organizer", "viewer")):
            last_act = row["last_activity_at"]
            if last_act is None:
                last_act = row["token_last_seen"] if row["token_last_seen"] is not None else (row["token_created"] or 0.0)
            if last_act and (now - float(last_act)) > _admin_idle_seconds():
                conn.execute("DELETE FROM tokens WHERE hash=?", (token_h,))
                idle_expired = True
            else:
                conn.execute("UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?", (now, now, token_h))
    if idle_expired:
        raise HTTPException(status_code=401, detail="Session expired due to inactivity")
    return _row_to_profile(row), row["csrf"] or ""


def get_current_user(request: Request) -> dict:
    auth = request.headers.get("authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Bearer token required")
    return _lookup_token_user(auth[7:].strip(), "api")[0]


def require_admin(request: Request) -> dict:
    """Unified admin/organizer/viewer auth matching main.py (P1-17):
    - Checks `sbs_admin` web cookie FIRST (enforcing CSRF on writes & read-only for viewer).
    - Accepts `Bearer` API token ONLY on non-`/admin/*` paths (e.g. `/api/v1/admin/*`), never `/admin/*`.
    - Enforces `forum_closed` read-only archive mode identically on `/admin/*` and `/api/v1/admin/*`.
    """
    cookie_token = request.cookies.get(COOKIE_NAME, "")
    if cookie_token:
        user, csrf = _lookup_token_user(cookie_token, "web")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        if user["role"] == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        if request.method not in ("GET", "HEAD"):
            header_csrf = request.headers.get("x-csrf-token", "")
            if not header_csrf or not hmac.compare_digest(_digest(header_csrf), csrf):
                raise HTTPException(status_code=403, detail="CSRF token required")
        if request.method not in ("GET", "HEAD", "OPTIONS") and _is_forum_closed():
            raise HTTPException(status_code=403, detail="Саммит завершён: доступен только архив")
        return user
    auth = request.headers.get("authorization", "")
    if auth.startswith("Bearer ") and not request.url.path.startswith("/admin/"):
        user, _ = _lookup_token_user(auth[7:].strip(), "api")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        if user["role"] == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        if request.method not in ("GET", "HEAD", "OPTIONS") and _is_forum_closed():
            raise HTTPException(status_code=403, detail="Саммит завершён: доступен только архив")
        return user
    raise HTTPException(status_code=401, detail="Admin authentication required")


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class PollVoteRequest(StrictModel):
    option_id: str = Field(min_length=1, max_length=100)


class PollCreateRequest(StrictModel):
    question: str = Field(min_length=3, max_length=300)
    description: str = Field(default="", max_length=1000)
    session_id: str = Field(default="", max_length=100)
    status: Literal["active", "closed"] = "active"
    options: list[str] = Field(min_length=2, max_length=12)

    @field_validator("question")
    @classmethod
    def clean_question(cls, value: str) -> str:
        clean = sanitize_text(value, 300)
        if len(clean) < 3:
            raise ValueError("Question must be at least 3 characters")
        return clean

    @field_validator("description")
    @classmethod
    def clean_description(cls, value: str) -> str:
        return sanitize_text(value, 1000)

    @field_validator("options")
    @classmethod
    def clean_options(cls, values: list[str]) -> list[str]:
        cleaned: list[str] = []
        seen: set[str] = set()
        for raw in values:
            item = sanitize_text(raw, 200)
            if not item:
                continue
            key = item.casefold()
            if key not in seen:
                seen.add(key)
                cleaned.append(item)
        if len(cleaned) < 2:
            raise ValueError("At least 2 distinct non-empty poll options are required")
        return cleaned


class PollOptionInput(StrictModel):
    id: str | None = Field(default=None, max_length=100)
    text: str = Field(min_length=1, max_length=200)

    @field_validator("text")
    @classmethod
    def clean_opt_text(cls, value: str) -> str:
        return sanitize_text(value, 200)


class PollUpdateRequest(StrictModel):
    question: str | None = Field(default=None, min_length=3, max_length=300)
    description: str | None = Field(default=None, max_length=1000)
    session_id: str | None = Field(default=None, max_length=100)
    status: Literal["active", "closed"] | None = None
    options: list[str | PollOptionInput] | None = Field(default=None, min_length=2, max_length=12)

    @field_validator("question")
    @classmethod
    def clean_question(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = sanitize_text(value, 300)
        if len(clean) < 3:
            raise ValueError("Question must be at least 3 characters")
        return clean

    @field_validator("description")
    @classmethod
    def clean_description(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return sanitize_text(value, 1000)

    @field_validator("options")
    @classmethod
    def clean_options(cls, values: list[str | PollOptionInput] | None) -> list[PollOptionInput] | None:
        if values is None:
            return None
        cleaned: list[PollOptionInput] = []
        seen: set[str] = set()
        for raw in values:
            if isinstance(raw, PollOptionInput):
                item_text = sanitize_text(raw.text, 200)
                item_id = (raw.id or "").strip() or None
            else:
                item_text = sanitize_text(str(raw), 200)
                item_id = None
            if not item_text:
                continue
            key = item_text.casefold()
            if key not in seen:
                seen.add(key)
                cleaned.append(PollOptionInput(id=item_id, text=item_text))
        if len(cleaned) < 2:
            raise ValueError("At least 2 distinct non-empty poll options are required")
        return cleaned


class SessionQAModerateRequest(StrictModel):
    status: Literal["published", "answered", "hidden"] | None = None
    answer: str | None = Field(default=None, max_length=2000)

    @field_validator("answer")
    @classmethod
    def clean_answer(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return sanitize_text(value, 2000)


class SessionQACreateRequest(StrictModel):
    text: str = Field(min_length=1, max_length=1000)
    anonymous: bool = False

    @field_validator("text")
    @classmethod
    def clean_text(cls, value: str) -> str:
        clean = sanitize_text(value, 500)
        if not clean:
            raise ValueError("Question text cannot be empty")
        return clean


class SessionRatingRequest(StrictModel):
    stars: int | None = Field(default=None, ge=1, le=5, strict=True)
    rating: int | None = Field(default=None, ge=1, le=5, strict=True)
    value: int | None = Field(default=None, ge=1, le=5, strict=True)
    comment: str = Field(default="", max_length=1000)

    @field_validator("comment")
    @classmethod
    def clean_comment(cls, value: str) -> str:
        return sanitize_text(value, 1000)

    @model_validator(mode="after")
    def require_score(self) -> "SessionRatingRequest":
        scores = [v for v in (self.stars, self.rating, self.value) if v is not None]
        if not scores:
            raise ValueError("Rating stars (1-5) is required")
        if len(set(scores)) > 1:
            raise ValueError("Conflicting rating fields provided")
        self.stars = scores[0]
        return self


def _build_poll_view(conn: sqlite3.Connection, poll_row: sqlite3.Row, user_id: str) -> dict:
    poll_id = poll_row["id"]
    opt_rows = conn.execute(
        "SELECT o.id, o.text, o.sort_order, COUNT(v.person_id) AS votes "
        "FROM poll_options o "
        "LEFT JOIN poll_votes v ON v.option_id = o.id "
        "WHERE o.poll_id = ? "
        "GROUP BY o.id "
        "ORDER BY o.sort_order ASC, o.id ASC",
        (poll_id,),
    ).fetchall()
    total_votes = sum(int(r["votes"]) for r in opt_rows)
    vote_row = conn.execute(
        "SELECT option_id FROM poll_votes WHERE poll_id=? AND person_id=?",
        (poll_id, user_id),
    ).fetchone()
    user_vote_option_id = vote_row["option_id"] if vote_row else None
    options = []
    for r in opt_rows:
        votes = int(r["votes"])
        pct = round((votes * 100.0) / total_votes, 1) if total_votes > 0 else 0.0
        options.append(
            {
                "id": r["id"],
                "text": r["text"],
                "sort_order": int(r["sort_order"]),
                "votes": votes,
                "percentage": pct,
            }
        )
    return {
        "id": poll_id,
        "question": poll_row["question"],
        "description": poll_row["description"],
        "session_id": poll_row["session_id"],
        "status": poll_row["status"],
        "created_at": poll_row["created_at"],
        "total_votes": total_votes,
        "user_vote_option_id": user_vote_option_id,
        "options": options,
    }


def _rating_summary(conn: sqlite3.Connection, session_id: str, user_id: str) -> dict:
    # Backfill any legacy ratings rows not yet present in session_ratings so PUT and POST stay unified.
    if _table_exists(conn, "ratings"):
        legacy_rows = conn.execute(
            "SELECT person_id, value, updated_at FROM ratings WHERE session_id=?",
            (session_id,),
        ).fetchall()
        for lr in legacy_rows:
            ts = lr["updated_at"] or _utcnow_iso()
            conn.execute(
                "INSERT OR IGNORE INTO session_ratings(session_id, person_id, stars, comment, created_at, updated_at) "
                "VALUES(?, ?, ?, '', ?, ?)",
                (session_id, lr["person_id"], int(lr["value"]), ts, ts),
            )
    agg = conn.execute(
        "SELECT COUNT(*) AS cnt, AVG(stars) AS avg_stars FROM session_ratings WHERE session_id=?",
        (session_id,),
    ).fetchone()
    count = int(agg["cnt"] or 0)
    avg_val = round(float(agg["avg_stars"]), 2) if count > 0 and agg["avg_stars"] is not None else 0.0
    mine = conn.execute(
        "SELECT stars, comment, updated_at FROM session_ratings WHERE session_id=? AND person_id=?",
        (session_id, user_id),
    ).fetchone()
    user_stars = int(mine["stars"]) if mine else None
    return {
        "session_id": session_id,
        "average": avg_val,
        "avg": avg_val,
        "count": count,
        "user_rating": user_stars,
        "stars": user_stars,
        "value": user_stars,
        "user_comment": mine["comment"] if mine else "",
        "updated_at": mine["updated_at"] if mine else None,
    }


@router.get("/api/v1/polls")
def list_polls(
    response: Response,
    session_id: str | None = Query(default=None, max_length=100),
    status: Literal["active", "closed"] | None = Query(default=None),
    user: dict = Depends(get_current_user),
):
    response.headers["Cache-Control"] = "no-store"
    with _get_db() as conn:
        _ensure_tables(conn)
        clauses: list[str] = []
        params: list = []
        if session_id is not None:
            clauses.append("session_id = ?")
            params.append(session_id)
        if status is not None:
            clauses.append("status = ?")
            params.append(status)
        where = ("WHERE " + " AND ".join(clauses)) if clauses else ""
        rows = conn.execute(
            f"SELECT * FROM polls {where} ORDER BY created_at DESC, id DESC",
            params,
        ).fetchall()
        polls = [_build_poll_view(conn, row, user["id"]) for row in rows]
    return {"polls": polls, "total": len(polls)}


@router.post("/api/v1/polls/{poll_id}/vote")
def vote_poll(
    poll_id: str,
    data: PollVoteRequest,
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        poll_row = conn.execute("SELECT * FROM polls WHERE id=?", (poll_id,)).fetchone()
        if not poll_row:
            raise HTTPException(status_code=404, detail="Poll not found")
        if poll_row["status"] != "active":
            raise HTTPException(status_code=409, detail="Poll is closed")
        opt_row = conn.execute(
            "SELECT id FROM poll_options WHERE id=? AND poll_id=?",
            (data.option_id, poll_id),
        ).fetchone()
        if not opt_row:
            raise HTTPException(status_code=404, detail="Poll option not found")
        conn.execute(
            "INSERT INTO poll_votes(poll_id, person_id, option_id, voted_at) VALUES(?, ?, ?, ?) "
            "ON CONFLICT(poll_id, person_id) DO UPDATE SET option_id=excluded.option_id, voted_at=excluded.voted_at",
            (poll_id, user["id"], data.option_id, _utcnow_iso()),
        )
        return _build_poll_view(conn, poll_row, user["id"])


@router.post("/api/v1/admin/polls", status_code=201)
@router.post("/admin/polls-api", status_code=201)
def create_poll(
    data: PollCreateRequest,
    request: Request,
    admin_user: dict = Depends(require_admin),
):
    poll_id = "poll_" + secrets.token_hex(8)
    now = _utcnow_iso()
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "INSERT INTO polls(id, question, description, session_id, status, created_by, created_at) "
            "VALUES(?, ?, ?, ?, ?, ?, ?)",
            (poll_id, data.question, data.description, data.session_id, data.status, admin_user["id"], now),
        )
        for idx, opt_text in enumerate(data.options):
            opt_id = "opt_" + secrets.token_hex(6)
            conn.execute(
                "INSERT INTO poll_options(id, poll_id, text, sort_order) VALUES(?, ?, ?, ?)",
                (opt_id, poll_id, opt_text, idx),
            )
        _log_admin_audit(
            conn,
            admin_user,
            "poll.create",
            "poll",
            poll_id,
            request=request,
            details={"status": data.status, "options_count": len(data.options)},
        )
        poll_row = conn.execute("SELECT * FROM polls WHERE id=?", (poll_id,)).fetchone()
        result = _build_poll_view(conn, poll_row, admin_user["id"])
    _broadcast_polls_updated(poll_id, "create")
    return result


@router.get("/api/v1/admin/polls")
@router.get("/admin/polls-api")
def admin_list_polls(
    response: Response,
    status: Literal["active", "closed"] | None = Query(default=None),
    admin_user: dict = Depends(require_admin),
):
    response.headers["Cache-Control"] = "no-store"
    with _get_db() as conn:
        _ensure_tables(conn)
        if status is not None:
            rows = conn.execute(
                "SELECT * FROM polls WHERE status=? ORDER BY created_at DESC, id DESC",
                (status,),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT * FROM polls ORDER BY created_at DESC, id DESC",
            ).fetchall()
        polls = [_build_poll_view(conn, row, admin_user["id"]) for row in rows]
    return {"polls": polls, "total": len(polls)}


def _update_poll_impl(
    poll_id: str,
    data: PollUpdateRequest,
    admin_user: dict,
    *,
    request: Request | None = None,
    action: str = "update",
) -> dict:
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        existing = conn.execute("SELECT * FROM polls WHERE id=?", (poll_id,)).fetchone()
        if not existing:
            raise HTTPException(status_code=404, detail="Poll not found")
        new_question = data.question if data.question is not None else existing["question"]
        new_description = data.description if data.description is not None else existing["description"]
        new_session_id = data.session_id if data.session_id is not None else existing["session_id"]
        new_status = data.status if data.status is not None else existing["status"]
        conn.execute(
            "UPDATE polls SET question=?, description=?, session_id=?, status=? WHERE id=?",
            (new_question, new_description, new_session_id, new_status, poll_id),
        )
        if data.options is not None:
            old_opts = conn.execute(
                "SELECT id, text FROM poll_options WHERE poll_id=? ORDER BY sort_order ASC, id ASC",
                (poll_id,),
            ).fetchall()
            old_ids = {r["id"] for r in old_opts}
            old_by_norm = {r["text"].strip().casefold(): r["id"] for r in old_opts}

            # P1-16: Preserve votes when editing option text for BOTH structured `{id, text}` payloads
            # AND plain `list[str]` payloads (as sent by admin.js):
            #   Pass 1: explicit option ID match
            #   Pass 2: exact normalized text match (preserves votes across reorders & deletions)
            #   Pass 3: positional in-place update when caller sent plain strings without explicit IDs
            has_explicit_ids = any(
                isinstance(opt_item, PollOptionInput) and bool(opt_item.id)
                for opt_item in data.options
            )
            assigned_ids: list[str | None] = [None] * len(data.options)
            kept_ids: set[str] = set()

            # Pass 1: explicit option IDs
            for idx, opt_item in enumerate(data.options):
                opt_id = opt_item.id if isinstance(opt_item, PollOptionInput) else None
                if opt_id and opt_id in old_ids and opt_id not in kept_ids:
                    assigned_ids[idx] = opt_id
                    kept_ids.add(opt_id)

            # Pass 2: exact normalized text match
            for idx, opt_item in enumerate(data.options):
                if assigned_ids[idx] is not None:
                    continue
                opt_text = opt_item.text if isinstance(opt_item, PollOptionInput) else str(opt_item)
                existing_opt_id = old_by_norm.get(opt_text.strip().casefold())
                if existing_opt_id and existing_opt_id not in kept_ids:
                    assigned_ids[idx] = existing_opt_id
                    kept_ids.add(existing_opt_id)

            # Pass 3: positional in-place edit match for plain string lists (no explicit IDs sent)
            if not has_explicit_ids:
                for idx in range(min(len(data.options), len(old_opts))):
                    if assigned_ids[idx] is not None:
                        continue
                    candidate_id = old_opts[idx]["id"]
                    if candidate_id not in kept_ids:
                        assigned_ids[idx] = candidate_id
                        kept_ids.add(candidate_id)

            for idx, opt_item in enumerate(data.options):
                opt_text = opt_item.text if isinstance(opt_item, PollOptionInput) else str(opt_item)
                if assigned_ids[idx] is not None:
                    conn.execute(
                        "UPDATE poll_options SET text=?, sort_order=? WHERE id=?",
                        (opt_text, idx, assigned_ids[idx]),
                    )
                else:
                    new_opt_id = "opt_" + secrets.token_hex(6)
                    kept_ids.add(new_opt_id)
                    conn.execute(
                        "INSERT INTO poll_options(id, poll_id, text, sort_order) VALUES(?, ?, ?, ?)",
                        (new_opt_id, poll_id, opt_text, idx),
                    )
            for row in old_opts:
                if row["id"] not in kept_ids:
                    conn.execute("DELETE FROM poll_votes WHERE poll_id=? AND option_id=?", (poll_id, row["id"]))
                    conn.execute("DELETE FROM poll_options WHERE id=?", (row["id"],))
        _log_admin_audit(
            conn,
            admin_user,
            f"poll.{action}",
            "poll",
            poll_id,
            request=request,
            details={"status": new_status},
        )
        updated = conn.execute("SELECT * FROM polls WHERE id=?", (poll_id,)).fetchone()
        result = _build_poll_view(conn, updated, admin_user["id"])
    _broadcast_polls_updated(poll_id, action)
    return result


@router.put("/api/v1/admin/polls/{poll_id}")
@router.patch("/api/v1/admin/polls/{poll_id}")
@router.put("/admin/polls-api/{poll_id}")
@router.patch("/admin/polls-api/{poll_id}")
def update_poll(
    poll_id: str,
    data: PollUpdateRequest,
    request: Request,
    admin_user: dict = Depends(require_admin),
):
    return _update_poll_impl(poll_id, data, admin_user, request=request, action="update")


@router.post("/api/v1/admin/polls/{poll_id}/close")
@router.post("/admin/polls-api/{poll_id}/close")
def close_poll(poll_id: str, request: Request, admin_user: dict = Depends(require_admin)):
    return _update_poll_impl(poll_id, PollUpdateRequest(status="closed"), admin_user, request=request, action="close")


@router.post("/api/v1/admin/polls/{poll_id}/reopen")
@router.post("/admin/polls-api/{poll_id}/reopen")
def reopen_poll(poll_id: str, request: Request, admin_user: dict = Depends(require_admin)):
    return _update_poll_impl(poll_id, PollUpdateRequest(status="active"), admin_user, request=request, action="reopen")


@router.delete("/api/v1/admin/polls/{poll_id}")
@router.delete("/admin/polls-api/{poll_id}")
def delete_poll(poll_id: str, request: Request, admin_user: dict = Depends(require_admin)):
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        existing = conn.execute("SELECT id FROM polls WHERE id=?", (poll_id,)).fetchone()
        if not existing:
            raise HTTPException(status_code=404, detail="Poll not found")
        conn.execute("DELETE FROM poll_votes WHERE poll_id=?", (poll_id,))
        conn.execute("DELETE FROM poll_options WHERE poll_id=?", (poll_id,))
        conn.execute("DELETE FROM polls WHERE id=?", (poll_id,))
        _log_admin_audit(conn, admin_user, "poll.delete", "poll", poll_id, request=request)
    _broadcast_polls_updated(poll_id, "delete")
    return {"ok": True, "deleted_id": poll_id}


# ---------------------------------------------------------------------------
# Admin Moderation for Mobile `session_qa` (P1-18)
# ---------------------------------------------------------------------------

def _serialize_admin_qa_row(r: sqlite3.Row) -> dict:
    is_anon = bool(r["anonymous"])
    if is_anon:
        display_author = "Анонимный участник"
    elif r["author_deleted"]:
        display_author = "Удалённый участник"
    else:
        display_author = r["author_name"] or "Участник"
    return {
        "id": r["id"],
        "session_id": r["session_id"],
        "person_id": r["person_id"],
        "author_name": r["author_name"] or "",
        "display_author": display_author,
        "anonymous": is_anon,
        "text": r["text"],
        "status": r["status"],
        "answer": r["answer"] or "",
        "upvotes": int(r["upvotes"]),
        "created_at": r["created_at"],
    }


@router.get("/admin/session-qa-api")
@router.get("/api/v1/admin/session-qa")
def admin_list_session_qa(
    response: Response,
    session_id: str | None = Query(default=None, max_length=100),
    status: Literal["published", "answered", "hidden"] | None = Query(default=None),
    limit: int = Query(100, ge=1, le=500),
    offset: int = Query(0, ge=0),
    admin_user: dict = Depends(require_admin),
):
    response.headers["Cache-Control"] = "no-store"
    with _get_db() as conn:
        _ensure_tables(conn)
        _sync_questions_to_session_qa(conn, session_id)
        clauses: list[str] = []
        params: list = []
        if session_id is not None:
            clauses.append("q.session_id = ?")
            params.append(session_id)
        if status is not None:
            clauses.append("q.status = ?")
            params.append(status)
        where = ("WHERE " + " AND ".join(clauses)) if clauses else ""
        total = int(
            conn.execute(f"SELECT COUNT(*) FROM session_qa q {where}", params).fetchone()[0]
        )
        rows = conn.execute(
            "SELECT q.*, COALESCE(p.deleted, 0) AS author_deleted, COALESCE(u.cnt, 0) AS upvotes "
            "FROM session_qa q "
            "LEFT JOIN people p ON p.id = q.person_id "
            "LEFT JOIN (SELECT qa_id, COUNT(*) AS cnt FROM session_qa_upvotes GROUP BY qa_id) u "
            "  ON u.qa_id = q.id "
            f"{where} "
            "ORDER BY q.created_at DESC, q.id DESC "
            "LIMIT ? OFFSET ?",
            [*params, limit, offset],
        ).fetchall()
    items = [_serialize_admin_qa_row(r) for r in rows]
    return {"items": items, "total": total}


@router.patch("/admin/session-qa-api/{qa_id}")
@router.patch("/api/v1/admin/session-qa/{qa_id}")
def admin_moderate_session_qa(
    qa_id: str,
    data: SessionQAModerateRequest,
    request: Request,
    admin_user: dict = Depends(require_admin),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        existing = conn.execute("SELECT * FROM session_qa WHERE id=?", (qa_id,)).fetchone()
        if not existing:
            raise HTTPException(status_code=404, detail="Question not found")
        new_answer = data.answer if data.answer is not None else (existing["answer"] or "")
        if data.status is not None:
            new_status = data.status
        elif data.answer is not None and new_answer and existing["status"] != "hidden":
            new_status = "answered"
        else:
            new_status = existing["status"]
        conn.execute(
            "UPDATE session_qa SET status=?, answer=? WHERE id=?",
            (new_status, new_answer, qa_id),
        )
        if _has_questions_table(conn):
            now = _utcnow_iso()
            q_status = _qa_status_to_question_status(new_status)
            updated_q = conn.execute(
                "UPDATE questions SET status=?, response=?, updated_at=? WHERE id=?",
                (q_status, new_answer, now, qa_id),
            ).rowcount
            if not updated_q:
                conn.execute(
                    "INSERT OR IGNORE INTO questions("
                    "id, person_id, session_id, text, status, response, created_at, updated_at"
                    ") VALUES(?, ?, ?, ?, ?, ?, ?, ?)",
                    (
                        qa_id,
                        existing["person_id"],
                        existing["session_id"],
                        existing["text"],
                        q_status,
                        new_answer,
                        existing["created_at"] or now,
                        now,
                    ),
                )
        _log_admin_audit(
            conn,
            admin_user,
            "session_qa.moderate",
            "session_qa",
            qa_id,
            request=request,
            details={"status": new_status, "has_answer": bool(new_answer)},
        )
        row = conn.execute(
            "SELECT q.*, COALESCE(p.deleted, 0) AS author_deleted, COALESCE(u.cnt, 0) AS upvotes "
            "FROM session_qa q "
            "LEFT JOIN people p ON p.id = q.person_id "
            "LEFT JOIN (SELECT qa_id, COUNT(*) AS cnt FROM session_qa_upvotes GROUP BY qa_id) u "
            "  ON u.qa_id = q.id "
            "WHERE q.id = ?",
            (qa_id,),
        ).fetchone()
        result = _serialize_admin_qa_row(row)
    _broadcast_content_updated("session_qa", qa_id, "moderate")
    return result


@router.delete("/admin/session-qa-api/{qa_id}")
@router.delete("/api/v1/admin/session-qa/{qa_id}")
def admin_delete_session_qa(
    qa_id: str,
    request: Request,
    admin_user: dict = Depends(require_admin),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        existing = conn.execute("SELECT id FROM session_qa WHERE id=?", (qa_id,)).fetchone()
        if not existing:
            raise HTTPException(status_code=404, detail="Question not found")
        conn.execute("DELETE FROM session_qa_upvotes WHERE qa_id=?", (qa_id,))
        conn.execute("DELETE FROM session_qa WHERE id=?", (qa_id,))
        if _has_questions_table(conn):
            conn.execute("DELETE FROM questions WHERE id=?", (qa_id,))
        _log_admin_audit(conn, admin_user, "session_qa.delete", "session_qa", qa_id, request=request)
    _broadcast_content_updated("session_qa", qa_id, "delete")
    return {"ok": True, "deleted_id": qa_id}


@router.get("/api/v1/sessions/{session_id}/qa")
def list_session_qa(
    session_id: str,
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        _require_published_session(conn, session_id)
        _sync_questions_to_session_qa(conn, session_id)
        total = conn.execute(
            "SELECT COUNT(*) FROM session_qa WHERE session_id=? AND status!='hidden'",
            (session_id,),
        ).fetchone()[0]
        rows = conn.execute(
            "SELECT q.*, COALESCE(p.deleted, 0) AS author_deleted, COALESCE(u.cnt, 0) AS upvotes, "
            "CASE WHEN my.person_id IS NOT NULL THEN 1 ELSE 0 END AS user_upvoted "
            "FROM session_qa q "
            "LEFT JOIN people p ON p.id = q.person_id "
            "LEFT JOIN (SELECT qa_id, COUNT(*) AS cnt FROM session_qa_upvotes GROUP BY qa_id) u "
            "  ON u.qa_id = q.id "
            "LEFT JOIN session_qa_upvotes my "
            "  ON my.qa_id = q.id AND my.person_id = ? "
            "WHERE q.session_id = ? AND q.status != 'hidden' "
            "ORDER BY upvotes DESC, q.created_at DESC, q.id DESC "
            "LIMIT ? OFFSET ?",
            (user["id"], session_id, limit, offset),
        ).fetchall()
    items = []
    for r in rows:
        is_anon = bool(r["anonymous"])
        if is_anon:
            display_author = "Анонимный участник"
        elif r["author_deleted"]:
            display_author = "Удалённый участник"
        else:
            display_author = r["author_name"] or "Участник"
        items.append(
            {
                "id": r["id"],
                "session_id": r["session_id"],
                "author_name": display_author,
                "anonymous": is_anon,
                "is_own": r["person_id"] == user["id"],
                "text": r["text"],
                "status": r["status"],
                "answer": r["answer"],
                "upvotes": int(r["upvotes"]),
                "user_upvoted": bool(r["user_upvoted"]),
                "created_at": r["created_at"],
            }
        )
    return {"session_id": session_id, "items": items, "total": int(total)}


@router.post("/api/v1/sessions/{session_id}/qa", status_code=201)
def submit_session_qa(
    session_id: str,
    data: SessionQACreateRequest,
    user: dict = Depends(get_current_user),
):
    qa_id = "qa_" + secrets.token_hex(8)
    now = _utcnow_iso()
    author_name = user.get("name") or "Участник"
    with _get_db() as conn:
        _ensure_tables(conn)
        _require_published_session(conn, session_id)
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "INSERT INTO session_qa(id, session_id, person_id, author_name, text, anonymous, status, answer, created_at) "
            "VALUES(?, ?, ?, ?, ?, ?, 'published', '', ?)",
            (qa_id, session_id, user["id"], author_name, data.text, int(data.anonymous), now),
        )
        # P1-18: Mirror into main.py `questions` table so mobile Q&A is visible & moderatable in `/admin/api/questions`.
        if _has_questions_table(conn):
            conn.execute(
                "INSERT OR IGNORE INTO questions("
                "id, person_id, session_id, text, status, response, created_at, updated_at"
                ") VALUES(?, ?, ?, ?, 'pending', '', ?, ?)",
                (qa_id, user["id"], session_id, data.text, now, now),
            )
    return {
        "id": qa_id,
        "session_id": session_id,
        "author_name": "Анонимный участник" if data.anonymous else author_name,
        "anonymous": data.anonymous,
        "is_own": True,
        "text": data.text,
        "status": "published",
        "answer": "",
        "upvotes": 0,
        "user_upvoted": False,
        "created_at": now,
    }


@router.post("/api/v1/sessions/{session_id}/qa/{qa_id}/upvote")
def toggle_session_qa_upvote(
    session_id: str,
    qa_id: str,
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        _require_published_session(conn, session_id)
        conn.execute("BEGIN IMMEDIATE")
        _sync_questions_to_session_qa(conn, session_id)
        qa_row = conn.execute(
            "SELECT id FROM session_qa WHERE id=? AND session_id=? AND status!='hidden'",
            (qa_id, session_id),
        ).fetchone()
        if not qa_row:
            raise HTTPException(status_code=404, detail="Question not found")
        existing = conn.execute(
            "SELECT 1 FROM session_qa_upvotes WHERE qa_id=? AND person_id=?",
            (qa_id, user["id"]),
        ).fetchone()
        if existing:
            conn.execute(
                "DELETE FROM session_qa_upvotes WHERE qa_id=? AND person_id=?",
                (qa_id, user["id"]),
            )
            user_upvoted = False
        else:
            conn.execute(
                "INSERT INTO session_qa_upvotes(qa_id, person_id, created_at) VALUES(?, ?, ?)",
                (qa_id, user["id"], _utcnow_iso()),
            )
            user_upvoted = True
        upvotes = conn.execute(
            "SELECT COUNT(*) FROM session_qa_upvotes WHERE qa_id=?",
            (qa_id,),
        ).fetchone()[0]
    return {
        "id": qa_id,
        "session_id": session_id,
        "upvotes": int(upvotes),
        "user_upvoted": user_upvoted,
    }


@router.get("/api/v1/sessions/{session_id}/rating")
def get_session_rating(
    session_id: str,
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        _require_published_session(conn, session_id)
        return _rating_summary(conn, session_id, user["id"])


@router.post("/api/v1/sessions/{session_id}/rating")
def upsert_session_rating(
    session_id: str,
    data: SessionRatingRequest,
    user: dict = Depends(get_current_user),
):
    now = _utcnow_iso()
    with _get_db() as conn:
        _ensure_tables(conn)
        _require_published_session(conn, session_id)
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "INSERT INTO session_ratings(session_id, person_id, stars, comment, created_at, updated_at) "
            "VALUES(?, ?, ?, ?, ?, ?) "
            "ON CONFLICT(session_id, person_id) DO UPDATE SET "
            "stars=excluded.stars, comment=excluded.comment, updated_at=excluded.updated_at",
            (session_id, user["id"], data.stars, data.comment, now, now),
        )
        if _table_exists(conn, "ratings"):
            conn.execute(
                "INSERT INTO ratings(person_id, session_id, value, updated_at) VALUES(?, ?, ?, ?) "
                "ON CONFLICT(person_id, session_id) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at",
                (user["id"], session_id, data.stars, now),
            )
        return _rating_summary(conn, session_id, user["id"])
