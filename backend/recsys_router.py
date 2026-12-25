"""FastAPI Router for Sirius Biotech 2027 Hybrid RecSys (`/api/v1/recsys`).

Exposes:
  - `router`: APIRouter(prefix="/api/v1/recsys", tags=["recsys"])
  - `init_tables(db_fn=None)`: idempotent SQLite DDL for
    `user_interest_profiles`, `recsys_feedback`, and `entity_vectors`
  - `configure(db_fn=None, current_user_dep=None)`: optional dependency injection
"""
from __future__ import annotations

import hashlib
import json
import os
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, ConfigDict, Field

_BACKEND_DIR = str(Path(__file__).resolve().parent)
if _BACKEND_DIR not in sys.path:
    sys.path.insert(0, _BACKEND_DIR)

import recsys_engine as engine  # noqa: E402

router = APIRouter(prefix="/api/v1/recsys", tags=["recsys"])

_db_fn: Callable[[], Any] | None = None
_current_user_dep: Callable[[Request], dict[str, Any]] | None = None

TABLES_SQL = """
CREATE TABLE IF NOT EXISTS user_interest_profiles(
    person_id TEXT PRIMARY KEY,
    persona TEXT NOT NULL DEFAULT '',
    seeking_intents TEXT NOT NULL DEFAULT '[]',
    offering_intents TEXT NOT NULL DEFAULT '[]',
    dev_stages TEXT NOT NULL DEFAULT '[]',
    modalities TEXT NOT NULL DEFAULT '[]',
    therapeutic_areas TEXT NOT NULL DEFAULT '[]',
    skip_onboarding INTEGER NOT NULL DEFAULT 0,
    scrutable_excludes TEXT NOT NULL DEFAULT '[]',
    updated_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS recsys_feedback(
    id TEXT PRIMARY KEY,
    person_id TEXT NOT NULL,
    target_id TEXT NOT NULL,
    target_kind TEXT NOT NULL DEFAULT 'person',
    action TEXT NOT NULL,
    reason TEXT NOT NULL DEFAULT '',
    dwell_ms INTEGER,
    meta TEXT NOT NULL DEFAULT '{}',
    created_at REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_recsys_fb_person_time
    ON recsys_feedback(person_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_recsys_fb_person_target
    ON recsys_feedback(person_id, target_id);

CREATE TABLE IF NOT EXISTS entity_vectors(
    entity_type TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    model_version TEXT NOT NULL DEFAULT 'fallback-v1',
    dim INTEGER NOT NULL DEFAULT 128,
    scale REAL NOT NULL,
    vec_int8 BLOB NOT NULL,
    text_hash TEXT NOT NULL DEFAULT '',
    updated_at TEXT NOT NULL DEFAULT '',
    PRIMARY KEY (entity_type, entity_id)
);
CREATE INDEX IF NOT EXISTS idx_entity_vectors_type
    ON entity_vectors(entity_type, entity_id);
"""


# ---------------------------------------------------------------------------
# Database & Auth Resolution (100% compatible with main.py)
# ---------------------------------------------------------------------------

def _resolve_db_fn() -> Callable[[], Any]:
    if _db_fn is not None:
        return _db_fn
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, "db") and callable(mod.db):
            return mod.db

    @contextmanager
    def _fallback_db():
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

    return _fallback_db


def configure(
    *,
    db_fn: Callable[[], Any] | None = None,
    current_user_dep: Callable[[Request], dict[str, Any]] | None = None,
) -> None:
    """Optionally bind host app DB context manager and auth dependency."""
    global _db_fn, _current_user_dep
    if db_fn is not None:
        _db_fn = db_fn
    if current_user_dep is not None:
        _current_user_dep = current_user_dep


def init_tables(db_fn: Any = None) -> None:
    """Create RecSys tables idempotently.

    Accepts:
      - a callable returning a context-managed sqlite3.Connection (like `main.db`),
      - an open `sqlite3.Connection` directly (like `mail.initialize(c)`),
      - or `None` (uses configured or auto-discovered `main.db`).
    """
    global _db_fn
    if isinstance(db_fn, sqlite3.Connection):
        db_fn.executescript(TABLES_SQL)
        return
    if callable(db_fn):
        _db_fn = db_fn
    ctx_fn = _resolve_db_fn()
    with ctx_fn() as conn:
        conn.executescript(TABLES_SQL)


@contextmanager
def _db_conn():
    ctx_fn = _resolve_db_fn()
    with ctx_fn() as conn:
        # Ensure tables exist even when DB path rotates per pytest fixture
        conn.executescript(TABLES_SQL)
        yield conn


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _column_exists(c: sqlite3.Connection, table_name: str, col_name: str) -> bool:
    return col_name in {r["name"] for r in c.execute(f"PRAGMA table_info({table_name})").fetchall()}


def _onboarding_gate_enabled() -> bool:
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        fn = getattr(mod, "onboarding_gate_enabled", None) if mod is not None else None
        if callable(fn):
            return bool(fn())
    raw = os.environ.get("SBS_REQUIRE_VERIFIED_ONBOARDING")
    if raw is not None and raw.strip() != "":
        return raw.strip().lower() not in ("0", "false", "no", "off")
    if os.environ.get("SBS_TESTING", "0").strip() == "1":
        return False
    return True


def _raise_onboarding_required(email_verified: bool, profile_completed: bool) -> None:
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        err_cls = getattr(mod, "OnboardingRequiredError", None) if mod is not None else None
        if err_cls is not None:
            raise err_cls(email_verified, profile_completed)
    raise HTTPException(status_code=403, detail="onboarding_required")


def _token_idle_cols(c: sqlite3.Connection) -> tuple[bool, str]:
    if _column_exists(c, "tokens", "last_activity_at"):
        return True, ", t.last_activity_at, t.last_seen AS tls, t.created AS tc"
    return False, ""


def get_current_user(request: Request) -> dict[str, Any]:
    if _current_user_dep is not None:
        return _current_user_dep(request)
    auth = request.headers.get("authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Bearer token required")
    now, token_h, idle_expired = time.time(), _digest(auth[7:]), False
    with _db_conn() as c:
        has_idle, extra = _token_idle_cols(c)
        row = c.execute(
            f"SELECT p.*{extra} FROM tokens t JOIN people p ON p.id=t.person_id "
            "WHERE t.hash=? AND t.kind='api' AND t.expires>? AND p.active=1 AND p.deleted=0",
            (token_h, now),
        ).fetchone()
        if not row:
            raise HTTPException(status_code=401, detail="Session expired or invalid")
        if has_idle and row["role"] in ("admin", "organizer", "viewer"):
            idle_sec = float(os.environ.get("SBS_ADMIN_IDLE_SECONDS") or 1800)
            last_act = row["last_activity_at"]
            if last_act is None:
                last_act = row["tls"] if row["tls"] is not None else (row["tc"] or 0.0)
            if last_act and (now - float(last_act)) > idle_sec:
                c.execute("DELETE FROM tokens WHERE hash=?", (token_h,))
                idle_expired = True
            else:
                c.execute("UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?", (now, now, token_h))
    if idle_expired:
        raise HTTPException(status_code=401, detail="Session expired due to inactivity")
    return {k: row[k] for k in ("id", "name", "role", "bio", "company", "position", "avatar_url")}


def require_onboarded_user(user: dict[str, Any] = Depends(get_current_user)) -> dict[str, Any]:
    """Enforce BT-I-012 onboarding gate on RecSys people/icebreakers/vector-pack routes."""
    if not _onboarding_gate_enabled() or user.get("role") in ("admin", "organizer"):
        return user
    with _db_conn() as c:
        if not (_column_exists(c, "people", "email_verified") and _column_exists(c, "people", "profile_completed")):
            return user
        row = c.execute(
            "SELECT email_verified, profile_completed FROM people WHERE id=? AND active=1 AND deleted=0",
            (user["id"],),
        ).fetchone()
    if not row:
        raise HTTPException(status_code=401, detail="Session expired or invalid")
    if not row["email_verified"] or not row["profile_completed"]:
        _raise_onboarding_required(bool(row["email_verified"]), bool(row["profile_completed"]))
    return user


# ---------------------------------------------------------------------------
# Request / Response Models
# ---------------------------------------------------------------------------

class RecSysModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class RecSysProfileUpdate(RecSysModel):
    persona: Literal[
        "pharma_bd", "biotech_startup", "investor_vc", "academia_talent", "cro_cdmo"
    ] | None = None
    seeking_intents: list[str] | None = Field(default=None, max_length=10)
    offering_intents: list[str] | None = Field(default=None, max_length=10)
    dev_stages: list[Literal["discovery", "preclinical_ind", "phase_1_2", "phase_3_gmp"]] | None = Field(
        default=None, max_length=4,
    )
    modalities: list[str] | None = Field(default=None, max_length=5)
    therapeutic_areas: list[str] | None = Field(default=None, max_length=5)
    skip_onboarding: bool | None = None
    scrutable_excludes: list[str] | None = Field(default=None, max_length=30)


class RecSysFeedbackCreate(RecSysModel):
    target_id: str = Field(min_length=1, max_length=128)
    action: Literal["hide", "save", "like", "view", "skip", "meeting_pulse"]
    reason: Literal["already_know", "wrong_role_stage", "no_time_today", "not_my_topic", ""] = ""
    dwell_ms: int | None = Field(default=None, ge=0, le=3_600_000)
    target_kind: Literal["person", "session", "partner", "news"] = "person"
    exclude_ids: list[str] = Field(default_factory=list, max_length=50)
    meta: dict[str, Any] = Field(default_factory=dict)


# ---------------------------------------------------------------------------
# Internal DB Helpers
# ---------------------------------------------------------------------------

def _table_exists(c: sqlite3.Connection, table_name: str) -> bool:
    return bool(
        c.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
            (table_name,),
        ).fetchone()
    )


def _row_to_dict(row: sqlite3.Row | None) -> dict[str, Any] | None:
    return dict(row) if row is not None else None


def _safe_json_list(raw: Any) -> list[str]:
    if isinstance(raw, list):
        return [x.strip() for x in raw if isinstance(x, str) and x.strip()]
    if not isinstance(raw, str) or not raw.strip():
        return []
    try:
        parsed = json.loads(raw)
    except Exception:
        return []
    if not isinstance(parsed, list):
        return []
    return [x.strip() for x in parsed if isinstance(x, str) and x.strip()]


def _load_saved_profile(c: sqlite3.Connection, person_id: str) -> dict[str, Any] | None:
    row = c.execute(
        "SELECT * FROM user_interest_profiles WHERE person_id=?",
        (person_id,),
    ).fetchone()
    if not row:
        return None
    return {
        "persona": row["persona"] or None,
        "seeking_intents": _safe_json_list(row["seeking_intents"]),
        "offering_intents": _safe_json_list(row["offering_intents"]),
        "dev_stages": _safe_json_list(row["dev_stages"]),
        "modalities": _safe_json_list(row["modalities"]),
        "therapeutic_areas": _safe_json_list(row["therapeutic_areas"]),
        "skip_onboarding": bool(row["skip_onboarding"]),
        "scrutable_excludes": _safe_json_list(row["scrutable_excludes"]),
        "updated_at": row["updated_at"] or "",
    }


def _load_all_saved_profiles(c: sqlite3.Connection) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    for row in c.execute("SELECT * FROM user_interest_profiles"):
        result[row["person_id"]] = {
            "persona": row["persona"] or None,
            "seeking_intents": _safe_json_list(row["seeking_intents"]),
            "offering_intents": _safe_json_list(row["offering_intents"]),
            "dev_stages": _safe_json_list(row["dev_stages"]),
            "modalities": _safe_json_list(row["modalities"]),
            "therapeutic_areas": _safe_json_list(row["therapeutic_areas"]),
            "skip_onboarding": bool(row["skip_onboarding"]),
            "scrutable_excludes": _safe_json_list(row["scrutable_excludes"]),
            "updated_at": row["updated_at"] or "",
        }
    return result


def _load_vectors(c: sqlite3.Connection) -> dict[tuple[str, str], tuple[bytes, float]]:
    vecs: dict[tuple[str, str], tuple[bytes, float]] = {}
    for row in c.execute("SELECT entity_type, entity_id, scale, vec_int8 FROM entity_vectors WHERE dim=?", (engine.VECTOR_DIM,)):
        blob = bytes(row["vec_int8"])
        if len(blob) == engine.VECTOR_DIM:
            vecs[(row["entity_type"], row["entity_id"])] = (blob, float(row["scale"]))
    return vecs


def _load_content_items(c: sqlite3.Connection, kind: str) -> list[dict[str, Any]]:
    if not _table_exists(c, "content"):
        return []
    rows = [json.loads(r["data"]) for r in c.execute("SELECT data FROM content WHERE kind=? ORDER BY id", (kind,))]
    if kind == "sessions":
        adapted = _table_exists(c, "metadata") and bool(
            c.execute("SELECT 1 FROM metadata WHERE key='adapted_programme_2027'").fetchone()
        )
        return [
            item for item in rows
            if item.get("label") in ("PUBLISHED", "ARCHIVE2026", "ADAPTED2027")
            and not (adapted and item.get("label") == "ARCHIVE2026")
        ]
    return [item for item in rows if item.get("label") in ("PUBLISHED", "ARCHIVE2026", "ADAPTED2027")]


def _blocked_ids(c: sqlite3.Connection, viewer_id: str) -> set[str]:
    if not _table_exists(c, "blocks"):
        return set()
    rows = c.execute(
        "SELECT blocker_id, blocked_id FROM blocks WHERE blocker_id=? OR blocked_id=?",
        (viewer_id, viewer_id),
    ).fetchall()
    return {r["blocker_id"] if r["blocked_id"] == viewer_id else r["blocked_id"] for r in rows}


def _legacy_hidden_ids(c: sqlite3.Connection, viewer_id: str) -> set[str]:
    if not _table_exists(c, "hidden_recommendations"):
        return set()
    return {
        r["target_id"]
        for r in c.execute("SELECT target_id FROM hidden_recommendations WHERE person_id=?", (viewer_id,))
    }


def _meeting_counts(c: sqlite3.Connection, viewer_id: str) -> tuple[dict[str, int], int]:
    pending_in: dict[str, int] = {}
    pending_out = 0
    if not _table_exists(c, "meetings"):
        return pending_in, pending_out
    for r in c.execute("SELECT person_id, COUNT(*) AS cnt FROM meetings WHERE status='pending' GROUP BY person_id"):
        pending_in[r["person_id"]] = int(r["cnt"])
    row = c.execute(
        "SELECT COUNT(*) AS cnt FROM meetings WHERE owner_id=? AND status='pending'",
        (viewer_id,),
    ).fetchone()
    pending_out = int(row["cnt"]) if row else 0
    return pending_in, pending_out


def _shared_sessions_map(
    c: sqlite3.Connection,
    viewer_id: str,
    sessions: list[dict[str, Any]],
) -> dict[str, list[dict[str, Any]]]:
    if not sessions or not _table_exists(c, "favorites"):
        return {}
    by_id = {str(s.get("id") or ""): s for s in sessions if s.get("id")}
    viewer_sids = {
        r["item_id"]
        for r in c.execute("SELECT item_id FROM favorites WHERE person_id=? AND kind='sessions'", (viewer_id,))
    }
    if _table_exists(c, "schedule_overrides"):
        for r in c.execute("SELECT session_id, included FROM schedule_overrides WHERE person_id=?", (viewer_id,)):
            if r["included"]:
                viewer_sids.add(r["session_id"])
            else:
                viewer_sids.discard(r["session_id"])
    if not viewer_sids:
        return {}

    shared: dict[str, list[dict[str, Any]]] = {}
    marks = ",".join("?" for _ in viewer_sids)
    for r in c.execute(
        f"SELECT person_id, item_id FROM favorites WHERE kind='sessions' AND person_id!=? AND item_id IN ({marks})",
        [viewer_id, *sorted(viewer_sids)],
    ):
        sess = by_id.get(r["item_id"])
        if sess:
            shared.setdefault(r["person_id"], []).append(sess)
    if _table_exists(c, "schedule_overrides"):
        for r in c.execute(
            f"SELECT person_id, session_id FROM schedule_overrides WHERE included=1 AND person_id!=? AND session_id IN ({marks})",
            [viewer_id, *sorted(viewer_sids)],
        ):
            sess = by_id.get(r["session_id"])
            if sess and sess not in shared.get(r["person_id"], []):
                shared.setdefault(r["person_id"], []).append(sess)
    return shared


def _upsert_person_fallback_vectors(c: sqlite3.Connection, person_row: dict[str, Any], saved: dict[str, Any] | None) -> None:
    """Refresh deterministic 128D INT8 vectors for a person when not managed by ONNX."""
    resolved = engine.resolve_profile(person_row, saved)
    seek_txt, offer_txt = engine.build_canonical_texts(resolved)
    now_iso = datetime.now(timezone.utc).isoformat()
    for etype, txt, pfx in (
        ("person_seek", seek_txt, "seek"),
        ("person_offer", offer_txt, "offer"),
    ):
        thash = hashlib.sha256(txt.encode("utf-8")).hexdigest()
        existing = c.execute(
            "SELECT model_version, text_hash FROM entity_vectors WHERE entity_type=? AND entity_id=?",
            (etype, resolved["id"]),
        ).fetchone()
        if existing and existing["text_hash"] == thash:
            continue
        vec = engine.encode_text_128d(
            txt,
            prefix=pfx,
            extra_tags=resolved["modalities"] + resolved["therapeutic_areas"],
        )
        vec_bytes, scale = engine.quantize_int8(vec)
        c.execute(
            "INSERT INTO entity_vectors(entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
            "VALUES(?,?,?,?,?,?,?,?) "
            "ON CONFLICT(entity_type,entity_id) DO UPDATE SET "
            "model_version=excluded.model_version, dim=excluded.dim, scale=excluded.scale, "
            "vec_int8=excluded.vec_int8, text_hash=excluded.text_hash, updated_at=excluded.updated_at",
            (etype, resolved["id"], "fallback-v1", engine.VECTOR_DIM, scale, vec_bytes, thash, now_iso),
        )


def _eligible_people_where(c: sqlite3.Connection) -> str:
    clauses = [
        "active=1",
        "deleted=0",
        "trim(name)!=''",
        "id NOT IN ('admin','admin_viewer')",
        "role NOT IN ('admin','viewer')",
    ]
    if _onboarding_gate_enabled() and _column_exists(c, "people", "email_verified") and _column_exists(c, "people", "profile_completed"):
        clauses.append("((email_verified=1 AND profile_completed=1) OR role='organizer')")
    return " AND ".join(clauses)


def _compute_people_slate(
    c: sqlite3.Connection,
    viewer_id: str,
    *,
    limit: int = 3,
    include_explore: bool = True,
    tau: float = 0.32,
    extra_exclude_ids: set[str] | None = None,
) -> dict[str, Any]:
    viewer_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (viewer_id,)).fetchone())
    if not viewer_row:
        raise HTTPException(status_code=404, detail="Participant not found")

    saved_profiles = _load_all_saved_profiles(c)
    where_sql = _eligible_people_where(c)
    candidates = [
        dict(r)
        for r in c.execute(
            f"SELECT * FROM people WHERE {where_sql} AND id!=? ORDER BY name",
            (viewer_id,),
        ).fetchall()
    ]
    feedback_rows = [
        dict(r)
        for r in c.execute(
            "SELECT * FROM recsys_feedback WHERE person_id=? AND target_kind='person' ORDER BY created_at ASC",
            (viewer_id,),
        ).fetchall()
    ]
    blocked = _blocked_ids(c, viewer_id)
    legacy_hidden = _legacy_hidden_ids(c, viewer_id)
    pending_in, pending_out = _meeting_counts(c, viewer_id)
    sessions = _load_content_items(c, "sessions")
    shared_sess = _shared_sessions_map(c, viewer_id, sessions)
    vectors = _load_vectors(c)

    return engine.recommend_people(
        viewer_row,
        candidates,
        viewer_profile=saved_profiles.get(viewer_id),
        candidate_profiles=saved_profiles,
        feedback_rows=feedback_rows,
        pending_in_counts=pending_in,
        pending_out_count=pending_out,
        blocked_ids=blocked,
        exclude_ids=(legacy_hidden | set(extra_exclude_ids or set())),
        shared_sessions_by_target=shared_sess,
        vectors=vectors,
        limit=limit,
        tau=tau,
        include_explore=include_explore,
    )


# ---------------------------------------------------------------------------
# Endpoints
# ---------------------------------------------------------------------------

@router.get("/profile")
def get_recsys_profile(user: dict[str, Any] = Depends(get_current_user)) -> dict[str, Any]:
    """Return user's RecSys interest profile + Endowed Progress + auto-inferred defaults."""
    with _db_conn() as c:
        person_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        if not person_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        saved = _load_saved_profile(c, user["id"])
        _, pending_out = _meeting_counts(c, user["id"])

    resolved = engine.resolve_profile(person_row, saved)
    return {
        "person_id": user["id"],
        "persona": resolved["persona"],
        "persona_label": engine.PERSONA_LABELS_RU.get(resolved["persona"], resolved["persona"]),
        "seeking_intents": resolved["seeking_intents"],
        "offering_intents": resolved["offering_intents"],
        "directional_intents": resolved["directional_intents"],
        "dev_stages": resolved["dev_stages"],
        "modalities": resolved["modalities"],
        "therapeutic_areas": resolved["therapeutic_areas"],
        "skip_onboarding": resolved["skip_onboarding"],
        "scrutable_excludes": resolved["scrutable_excludes"],
        "auto_inferred": resolved["auto_inferred"],
        "endowed_progress_pct": resolved["endowed_progress_pct"],
        "inferred_defaults": resolved["inferred_defaults"],
        "outgoing_budget": engine.check_outgoing_budget(pending_out),
    }


@router.put("/profile")
def put_recsys_profile(
    data: RecSysProfileUpdate,
    user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """Update persona, directional intents, stages, modalities (<=5), TAs (<=5), skip_onboarding, scrutable_excludes."""
    now_iso = datetime.now(timezone.utc).isoformat()
    with _db_conn() as c:
        person_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        if not person_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        existing = _load_saved_profile(c, user["id"]) or {}

        persona = data.persona if data.persona is not None else (existing.get("persona") or "")
        seeking = data.seeking_intents if data.seeking_intents is not None else existing.get("seeking_intents", [])
        offering = data.offering_intents if data.offering_intents is not None else existing.get("offering_intents", [])
        dev_stages = data.dev_stages if data.dev_stages is not None else existing.get("dev_stages", [])
        modalities = data.modalities if data.modalities is not None else existing.get("modalities", [])
        therapeutic_areas = (
            data.therapeutic_areas if data.therapeutic_areas is not None else existing.get("therapeutic_areas", [])
        )
        skip_onboarding = (
            bool(data.skip_onboarding) if data.skip_onboarding is not None else bool(existing.get("skip_onboarding", False))
        )
        scrutable_excludes = (
            data.scrutable_excludes if data.scrutable_excludes is not None else existing.get("scrutable_excludes", [])
        )

        # Deduplicate while preserving order & max-5 limits
        modalities = list(dict.fromkeys(str(x).strip() for x in modalities if str(x).strip()))[:5]
        therapeutic_areas = list(dict.fromkeys(str(x).strip() for x in therapeutic_areas if str(x).strip()))[:5]
        seeking = list(dict.fromkeys(str(x).strip() for x in seeking if str(x).strip()))[:10]
        offering = list(dict.fromkeys(str(x).strip() for x in offering if str(x).strip()))[:10]
        dev_stages = list(dict.fromkeys(str(x).strip() for x in dev_stages if str(x).strip()))[:4]
        scrutable_excludes = list(dict.fromkeys(str(x).strip() for x in scrutable_excludes if str(x).strip()))[:30]

        c.execute(
            "INSERT INTO user_interest_profiles("
            "person_id,persona,seeking_intents,offering_intents,dev_stages,modalities,"
            "therapeutic_areas,skip_onboarding,scrutable_excludes,updated_at) "
            "VALUES(?,?,?,?,?,?,?,?,?,?) "
            "ON CONFLICT(person_id) DO UPDATE SET "
            "persona=excluded.persona, seeking_intents=excluded.seeking_intents, "
            "offering_intents=excluded.offering_intents, dev_stages=excluded.dev_stages, "
            "modalities=excluded.modalities, therapeutic_areas=excluded.therapeutic_areas, "
            "skip_onboarding=excluded.skip_onboarding, scrutable_excludes=excluded.scrutable_excludes, "
            "updated_at=excluded.updated_at",
            (
                user["id"],
                persona,
                json.dumps(seeking, ensure_ascii=False),
                json.dumps(offering, ensure_ascii=False),
                json.dumps(dev_stages, ensure_ascii=False),
                json.dumps(modalities, ensure_ascii=False),
                json.dumps(therapeutic_areas, ensure_ascii=False),
                int(skip_onboarding),
                json.dumps(scrutable_excludes, ensure_ascii=False),
                now_iso,
            ),
        )
        saved = _load_saved_profile(c, user["id"])
        _upsert_person_fallback_vectors(c, person_row, saved)
        _, pending_out = _meeting_counts(c, user["id"])

    resolved = engine.resolve_profile(person_row, saved)
    return {
        "person_id": user["id"],
        "persona": resolved["persona"],
        "persona_label": engine.PERSONA_LABELS_RU.get(resolved["persona"], resolved["persona"]),
        "seeking_intents": resolved["seeking_intents"],
        "offering_intents": resolved["offering_intents"],
        "directional_intents": resolved["directional_intents"],
        "dev_stages": resolved["dev_stages"],
        "modalities": resolved["modalities"],
        "therapeutic_areas": resolved["therapeutic_areas"],
        "skip_onboarding": resolved["skip_onboarding"],
        "scrutable_excludes": resolved["scrutable_excludes"],
        "auto_inferred": resolved["auto_inferred"],
        "endowed_progress_pct": resolved["endowed_progress_pct"],
        "inferred_defaults": resolved["inferred_defaults"],
        "outgoing_budget": engine.check_outgoing_budget(pending_out),
    }


@router.get("/people")
def get_people_recommendations(
    limit: int = Query(3, ge=1, le=5),
    include_explore: bool = Query(True),
    tau: float = Query(0.32, ge=0.0, le=1.0),
    user: dict[str, Any] = Depends(require_onboarded_user),
) -> dict[str, Any]:
    """Top Mutual Matches Today (default 3, max 5) with XAI, icebreakers & abstention."""
    with _db_conn() as c:
        return _compute_people_slate(
            c,
            user["id"],
            limit=limit,
            include_explore=include_explore,
            tau=tau,
        )


@router.post("/feedback")
def post_recsys_feedback(
    data: RecSysFeedbackCreate,
    user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """Record explicit/implicit feedback and immediately return a replacement recommendation."""
    if data.target_kind == "person":
        require_onboarded_user(user)
    if data.target_id == user["id"] and data.target_kind == "person":
        raise HTTPException(status_code=422, detail="Cannot submit feedback for yourself")

    fid = "rfb_" + secrets.token_hex(12)
    now_ts = time.time()
    now_iso = datetime.now(timezone.utc).isoformat()

    with _db_conn() as c:
        c.execute(
            "INSERT INTO recsys_feedback(id,person_id,target_id,target_kind,action,reason,dwell_ms,meta,created_at) "
            "VALUES(?,?,?,?,?,?,?,?,?)",
            (
                fid,
                user["id"],
                data.target_id,
                data.target_kind,
                data.action,
                data.reason,
                data.dwell_ms,
                json.dumps(data.meta, ensure_ascii=False),
                now_ts,
            ),
        )
        # Keep compatibility with main.py's hidden_recommendations for permanent `already_know`
        if (
            data.action == "hide"
            and data.target_kind == "person"
            and data.reason == "already_know"
            and _table_exists(c, "hidden_recommendations")
        ):
            if c.execute("SELECT 1 FROM people WHERE id=? AND active=1 AND deleted=0", (data.target_id,)).fetchone():
                c.execute(
                    "INSERT OR IGNORE INTO hidden_recommendations(person_id,target_id,created_at) VALUES(?,?,?)",
                    (user["id"], data.target_id, now_iso),
                )

        replacement = None
        abstention_reason = ""
        if data.target_kind == "person":
            excludes = set(data.exclude_ids) | {data.target_id}
            slate = _compute_people_slate(
                c,
                user["id"],
                limit=1,
                include_explore=True,
                extra_exclude_ids=excludes,
            )
            if slate["items"]:
                replacement = slate["items"][0]
            else:
                abstention_reason = slate["abstention_reason"]

    return {
        "ok": True,
        "feedback_id": fid,
        "target_id": data.target_id,
        "action": data.action,
        "reason": data.reason,
        "replacement": replacement,
        "abstention_reason": abstention_reason,
    }


@router.get("/icebreakers/{target_id}")
def get_icebreakers(
    target_id: str,
    user: dict[str, Any] = Depends(require_onboarded_user),
) -> dict[str, Any]:
    """Return 3 grounded editable warm-intro drafts (business, brief, scientific) + shared facts."""
    if target_id == user["id"]:
        raise HTTPException(status_code=422, detail="Cannot generate icebreakers for yourself")
    with _db_conn() as c:
        viewer_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        where_sql = _eligible_people_where(c)
        target_row = _row_to_dict(
            c.execute(
                f"SELECT * FROM people WHERE id=? AND {where_sql}",
                (target_id,),
            ).fetchone()
        )
        if not viewer_row or not target_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        if target_id in _blocked_ids(c, user["id"]):
            raise HTTPException(status_code=403, detail="User is blocked")

        saved_viewer = _load_saved_profile(c, user["id"])
        saved_target = _load_saved_profile(c, target_id)
        sessions = _load_content_items(c, "sessions")
        shared_sess = _shared_sessions_map(c, user["id"], sessions).get(target_id, [])
        vectors = _load_vectors(c)

    compat = engine.compute_biotech_compatibility(
        viewer_row,
        target_row,
        profile_a=saved_viewer,
        profile_b=saved_target,
        vectors=vectors,
        shared_sessions_count=len(shared_sess),
        allow_same_company=True,
    )
    return engine.generate_icebreakers(
        viewer_row,
        target_row,
        profile_a=saved_viewer,
        profile_b=saved_target,
        shared_sessions=shared_sess,
        compat=compat,
    )


@router.get("/sessions")
def get_session_recommendations(
    limit: int = Query(10, ge=1, le=50),
    date: str | None = Query(default=None, max_length=10),
    fatigue_mode: bool = Query(True),
    user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """Spatial-fatigue & time-conflict-aware session recommendations."""
    with _db_conn() as c:
        viewer_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        if not viewer_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        saved = _load_saved_profile(c, user["id"])
        sessions = _load_content_items(c, "sessions")
        meetings = (
            [
                dict(r)
                for r in c.execute(
                    "SELECT * FROM meetings WHERE owner_id=? OR person_id=?",
                    (user["id"], user["id"]),
                ).fetchall()
            ]
            if _table_exists(c, "meetings")
            else []
        )
        fav_ids = (
            {
                r["item_id"]
                for r in c.execute(
                    "SELECT item_id FROM favorites WHERE person_id=? AND kind='sessions'",
                    (user["id"],),
                )
            }
            if _table_exists(c, "favorites")
            else set()
        )
        overrides = (
            {
                r["session_id"]: int(r["included"])
                for r in c.execute(
                    "SELECT session_id, included FROM schedule_overrides WHERE person_id=?",
                    (user["id"],),
                )
            }
            if _table_exists(c, "schedule_overrides")
            else {}
        )
        vectors = _load_vectors(c)

    return engine.recommend_sessions(
        viewer_row,
        sessions,
        viewer_profile=saved,
        meetings=meetings,
        favorite_session_ids=fav_ids,
        schedule_overrides=overrides,
        vectors=vectors,
        date_filter=date,
        limit=limit,
        fatigue_mode=fatigue_mode,
    )


@router.get("/partners")
def get_partner_recommendations(
    limit: int = Query(10, ge=1, le=30),
    user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """Complementary exhibitor/booth recommendations (booths 9-31 + content partners)."""
    with _db_conn() as c:
        viewer_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        if not viewer_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        saved = _load_saved_profile(c, user["id"])
        db_partners = _load_content_items(c, "partners")
        vectors = _load_vectors(c)

    return engine.recommend_partners(
        viewer_row,
        db_partners,
        viewer_profile=saved,
        vectors=vectors,
        limit=limit,
    )


@router.get("/news")
def get_news_recommendations(
    limit: int = Query(10, ge=1, le=50),
    user: dict[str, Any] = Depends(get_current_user),
) -> dict[str, Any]:
    """Personalized freshness-banded news feed."""
    with _db_conn() as c:
        viewer_row = _row_to_dict(c.execute("SELECT * FROM people WHERE id=?", (user["id"],)).fetchone())
        if not viewer_row:
            raise HTTPException(status_code=404, detail="Participant not found")
        saved = _load_saved_profile(c, user["id"])
        posts = _load_content_items(c, "posts")
        fav_posts = (
            {
                r["item_id"]
                for r in c.execute(
                    "SELECT item_id FROM favorites WHERE person_id=? AND kind='posts'",
                    (user["id"],),
                )
            }
            if _table_exists(c, "favorites")
            else set()
        )
        vectors = _load_vectors(c)

    return engine.recommend_news(
        viewer_row,
        posts,
        viewer_profile=saved,
        favorite_post_ids=fav_posts,
        vectors=vectors,
        limit=limit,
    )


@router.get("/vector-pack")
def get_vector_pack(
    request: Request,
    user: dict[str, Any] = Depends(require_onboarded_user),
) -> Response:
    """Serve compact SBSV 128D INT8 binary vector pack with private ETag caching."""
    with _db_conn() as c:
        blocked = _blocked_ids(c, user["id"])
        saved_profiles = _load_all_saved_profiles(c)
        stored_vectors = _load_vectors(c)

        records: list[dict[str, Any]] = []

        # 1. Active non-blocked onboarded people (person_seek + person_offer)
        where_sql = _eligible_people_where(c)
        people_rows = c.execute(
            f"SELECT * FROM people WHERE {where_sql} ORDER BY id"
        ).fetchall()
        for row in people_rows:
            pid = row["id"]
            if pid in blocked:
                continue
            pdict = dict(row)
            resolved = engine.resolve_profile(pdict, saved_profiles.get(pid))
            seek_txt, offer_txt = engine.build_canonical_texts(resolved)
            for etype, txt, pfx in (("person_seek", seek_txt, "seek"), ("person_offer", offer_txt, "offer")):
                if (etype, pid) in stored_vectors:
                    vb, sc = stored_vectors[(etype, pid)]
                else:
                    vf = engine.encode_text_128d(
                        txt,
                        prefix=pfx,
                        extra_tags=resolved["modalities"] + resolved["therapeutic_areas"],
                    )
                    vb, sc = engine.quantize_int8(vf)
                records.append({"entity_type": etype, "entity_id": pid, "scale": sc, "vec_int8": vb})

        # 2. Sessions
        for sess in _load_content_items(c, "sessions"):
            sid = str(sess.get("id") or "")
            if not sid:
                continue
            if ("session", sid) in stored_vectors:
                vb, sc = stored_vectors[("session", sid)]
            else:
                vf = engine.encode_text_128d(f"{sess.get('title', '')} {sess.get('description', '')}")
                vb, sc = engine.quantize_int8(vf)
            records.append({"entity_type": "session", "entity_id": sid, "scale": sc, "vec_int8": vb})

        # 3. Partners (booths 9-31 + DB partners)
        for partner in engine.get_all_partners(_load_content_items(c, "partners")):
            pid = str(partner.get("id") or "")
            if not pid:
                continue
            if ("partner", pid) in stored_vectors:
                vb, sc = stored_vectors[("partner", pid)]
            else:
                vf = engine.encode_text_128d(
                    f"{partner.get('name', '')} {partner.get('description', '')}",
                    extra_tags=list(partner.get("modalities") or []) + list(partner.get("therapeutic_areas") or []),
                )
                vb, sc = engine.quantize_int8(vf)
            records.append({"entity_type": "partner", "entity_id": pid, "scale": sc, "vec_int8": vb})

        # 4. News posts
        for post in _load_content_items(c, "posts"):
            nid = str(post.get("id") or "")
            if not nid:
                continue
            if ("news", nid) in stored_vectors:
                vb, sc = stored_vectors[("news", nid)]
            else:
                vf = engine.encode_text_128d(f"{post.get('title', '')} {post.get('description', '')}")
                vb, sc = engine.quantize_int8(vf)
            records.append({"entity_type": "news", "entity_id": nid, "scale": sc, "vec_int8": vb})

    pack_bytes = engine.build_sbsv_pack(records)
    etag = '"' + hashlib.sha256(pack_bytes).hexdigest()[:24] + '"'
    if request.headers.get("if-none-match") == etag:
        return Response(
            status_code=304,
            headers={
                "ETag": etag,
                "Cache-Control": "private, max-age=60",
            },
        )
    return Response(
        content=pack_bytes,
        media_type="application/octet-stream",
        headers={
            "ETag": etag,
            "Cache-Control": "private, max-age=60",
            "X-SBSV-Count": str(len(records)),
            "X-SBSV-Dim": str(engine.VECTOR_DIM),
        },
    )
