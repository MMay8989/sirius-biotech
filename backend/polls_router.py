"""Polls, session Q&A (with upvotes), and session ratings router for Sirius Biotech 2027."""
from __future__ import annotations

import hashlib
import hmac
import os
import re
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from typing import Callable, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request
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
            ("opt-focus-1", "Поиск партнёров для лицензирования (in/out-licensing)"),
            ("opt-focus-2", "Контрактная разработка и GMP-производство (CRO/CDMO)"),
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


def _create_and_seed(conn: sqlite3.Connection) -> None:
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


def _ensure_tables(conn: sqlite3.Connection) -> None:
    has_table = conn.execute(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name='polls'"
    ).fetchone()
    if not has_table:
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


def _lookup_token_user(token: str, kind: str) -> tuple[dict, str]:
    if not token:
        raise HTTPException(status_code=401, detail="Authentication required")
    with _get_db() as conn:
        row = conn.execute(
            "SELECT p.*, t.csrf FROM tokens t JOIN people p ON p.id=t.person_id "
            "WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1",
            (_digest(token), kind, time.time()),
        ).fetchone()
    if not row:
        raise HTTPException(status_code=401, detail="Session expired or invalid")
    if "deleted" in row.keys() and row["deleted"]:
        raise HTTPException(status_code=401, detail="Session expired or invalid")
    return _row_to_profile(row), row["csrf"] or ""


def get_current_user(request: Request) -> dict:
    auth = request.headers.get("authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Bearer token required")
    return _lookup_token_user(auth[7:].strip(), "api")[0]


def require_admin(request: Request) -> dict:
    auth = request.headers.get("authorization", "")
    if auth.startswith("Bearer "):
        user, _ = _lookup_token_user(auth[7:].strip(), "api")
        if user["role"] not in ("admin", "organizer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        return user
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
        "value": user_stars,
        "user_comment": mine["comment"] if mine else "",
        "updated_at": mine["updated_at"] if mine else None,
    }


@router.get("/api/v1/polls")
def list_polls(
    session_id: str | None = Query(default=None, max_length=100),
    status: Literal["active", "closed"] | None = Query(default=None),
    user: dict = Depends(get_current_user),
):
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
            f"SELECT * FROM polls {where} ORDER BY created_at ASC, id ASC",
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
def create_poll(
    data: PollCreateRequest,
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
        poll_row = conn.execute("SELECT * FROM polls WHERE id=?", (poll_id,)).fetchone()
        return _build_poll_view(conn, poll_row, admin_user["id"])


@router.get("/api/v1/sessions/{session_id}/qa")
def list_session_qa(
    session_id: str,
    limit: int = Query(50, ge=1, le=200),
    offset: int = Query(0, ge=0),
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        total = conn.execute(
            "SELECT COUNT(*) FROM session_qa WHERE session_id=? AND status!='hidden'",
            (session_id,),
        ).fetchone()[0]
        rows = conn.execute(
            "SELECT q.*, COALESCE(u.cnt, 0) AS upvotes, "
            "CASE WHEN my.person_id IS NOT NULL THEN 1 ELSE 0 END AS user_upvoted "
            "FROM session_qa q "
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
        items.append(
            {
                "id": r["id"],
                "session_id": r["session_id"],
                "author_name": "Анонимный участник" if is_anon else (r["author_name"] or "Участник"),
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
        conn.execute(
            "INSERT INTO session_qa(id, session_id, person_id, author_name, text, anonymous, status, answer, created_at) "
            "VALUES(?, ?, ?, ?, ?, ?, 'published', '', ?)",
            (qa_id, session_id, user["id"], author_name, data.text, int(data.anonymous), now),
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
        conn.execute("BEGIN IMMEDIATE")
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
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "INSERT INTO session_ratings(session_id, person_id, stars, comment, created_at, updated_at) "
            "VALUES(?, ?, ?, ?, ?, ?) "
            "ON CONFLICT(session_id, person_id) DO UPDATE SET "
            "stars=excluded.stars, comment=excluded.comment, updated_at=excluded.updated_at",
            (session_id, user["id"], data.stars, data.comment, now, now),
        )
        return _rating_summary(conn, session_id, user["id"])
