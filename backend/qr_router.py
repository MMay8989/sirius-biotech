"""HMAC-SHA256 rotating QR badge, mutual contact exchange, and 5-minute meeting check-in router."""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from typing import Callable, Literal

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, ConfigDict, Field

router = APIRouter(tags=["qr"])

QR_TOKEN_PREFIX = "sbsqr1"
QR_TTL_SECONDS = 300  # 5-minute rotating window prevents static screenshot replay
MEETING_CHECKIN_GRACE_MINUTES = 5
_MAX_CLOCK_SKEW_SECONDS = 60
_MAX_ALLOWED_TTL_SECONDS = 600
_db_fn: Callable | None = None

_SCHEMA_STATEMENTS: tuple[str, ...] = (
    """CREATE TABLE IF NOT EXISTS qr_contact_exchanges (
        id TEXT PRIMARY KEY,
        scanner_id TEXT NOT NULL,
        target_id TEXT NOT NULL,
        context TEXT NOT NULL DEFAULT 'contact',
        booth_id TEXT NOT NULL DEFAULT '',
        meeting_id TEXT NOT NULL DEFAULT '',
        initiated_by TEXT NOT NULL DEFAULT '',
        token_jti TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL,
        UNIQUE (scanner_id, target_id, context)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_qr_exchanges_scanner ON qr_contact_exchanges(scanner_id, updated_at DESC)",
    "CREATE INDEX IF NOT EXISTS idx_qr_exchanges_target ON qr_contact_exchanges(target_id, updated_at DESC)",
    """CREATE TABLE IF NOT EXISTS meeting_checkins (
        id TEXT PRIMARY KEY,
        meeting_id TEXT NOT NULL,
        person_id TEXT NOT NULL,
        verified_by TEXT NOT NULL,
        token_jti TEXT NOT NULL DEFAULT '',
        checked_in_at TEXT NOT NULL,
        auto_release_prevented INTEGER NOT NULL DEFAULT 1,
        UNIQUE (meeting_id, person_id)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_meeting_checkins_meeting ON meeting_checkins(meeting_id)",
)


def _utcnow_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _b64url_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _b64url_decode(encoded: str) -> bytes:
    if not encoded or any(ch not in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_" for ch in encoded):
        raise ValueError("Invalid base64url characters")
    padding = "=" * ((4 - len(encoded) % 4) % 4)
    return base64.urlsafe_b64decode((encoded + padding).encode("ascii"))


_DEV_QR_SECRET = "sbs-2027-dev-secret"


def _is_local_demo_or_testing() -> bool:
    env_mode = (os.environ.get("SBS_ENV") or "").strip().lower()
    return env_mode == "local-demo" or os.environ.get("SBS_TESTING", "0").strip() == "1"


def _derive_qr_key(secret: str) -> bytes:
    return hmac.new(secret.encode("utf-8"), b"sbs-qr-v1-signing-key", hashlib.sha256).digest()


def _qr_signing_key() -> bytes:
    """Return active HMAC-SHA256 signing key; fail closed in production against missing/dev/weak secret (P3-02)."""
    secret = ""
    for env_name in ("SBS_QR_SECRET", "SBS_SECRET", "ADMIN_CODE"):
        candidate = (os.environ.get(env_name) or "").strip()
        if candidate:
            secret = candidate
            break
    if not secret:
        if _is_local_demo_or_testing():
            secret = _DEV_QR_SECRET
        else:
            raise RuntimeError("SBS_QR_SECRET (or SBS_SECRET/ADMIN_CODE) must be configured in production")
    elif not _is_local_demo_or_testing():
        if secret == _DEV_QR_SECRET or len(secret) < 16:
            raise RuntimeError(
                "QR signing secret must be at least 16 characters and must not use the dev secret in production"
            )
    return _derive_qr_key(secret)


def _qr_verification_keys() -> list[bytes]:
    """Return active signing key plus optional rotated previous key(s) from `SBS_QR_SECRET_PREV` (P3-02)."""
    keys = [_qr_signing_key()]
    prev_raw = (os.environ.get("SBS_QR_SECRET_PREV") or "").strip()
    if prev_raw:
        for prev in (p.strip() for p in prev_raw.split(",")):
            if not prev:
                continue
            if not _is_local_demo_or_testing() and (prev == _DEV_QR_SECRET or len(prev) < 16):
                continue
            derived = _derive_qr_key(prev)
            if derived not in keys:
                keys.append(derived)
    return keys


def sign_qr_token(
    person_id: str,
    *,
    now: int | None = None,
    ttl_seconds: int = QR_TTL_SECONDS,
) -> tuple[str, int, int]:
    """Create compact HMAC-SHA256 signed QR token: sbsqr1.<payload_b64>.<sig_b64>."""
    iat = int(time.time()) if now is None else int(now)
    exp = iat + int(ttl_seconds)
    payload = {
        "uid": person_id,
        "iat": iat,
        "exp": exp,
        "jti": secrets.token_hex(6),
        "v": 1,
    }
    payload_bytes = json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8")
    payload_b64 = _b64url_encode(payload_bytes)
    signing_input = f"{QR_TOKEN_PREFIX}.{payload_b64}".encode("ascii")
    sig_b64 = _b64url_encode(hmac.new(_qr_signing_key(), signing_input, hashlib.sha256).digest())
    return f"{QR_TOKEN_PREFIX}.{payload_b64}.{sig_b64}", iat, exp


def verify_qr_token(token: str, *, now: int | None = None) -> dict:
    """Verify HMAC-SHA256 signature and 5-minute TTL of a compact sbsqr1 token."""
    if not isinstance(token, str) or not token.isascii():
        raise HTTPException(status_code=400, detail="Malformed QR token")
    parts = token.strip().split(".")
    if len(parts) != 3:
        raise HTTPException(status_code=400, detail="Malformed QR token format")
    prefix, payload_b64, sig_b64 = parts
    if prefix != QR_TOKEN_PREFIX:
        raise HTTPException(status_code=400, detail="Unsupported QR token version")

    try:
        signing_input = f"{prefix}.{payload_b64}".encode("ascii")
    except UnicodeEncodeError:
        raise HTTPException(status_code=400, detail="Malformed QR token")
    sig_valid = any(
        hmac.compare_digest(_b64url_encode(hmac.new(k, signing_input, hashlib.sha256).digest()), sig_b64)
        for k in _qr_verification_keys()
    )
    if not sig_valid:
        raise HTTPException(status_code=403, detail="Invalid QR token signature")

    try:
        payload = json.loads(_b64url_decode(payload_b64).decode("utf-8"))
    except Exception:
        raise HTTPException(status_code=400, detail="Corrupted QR payload")

    if not isinstance(payload, dict):
        raise HTTPException(status_code=400, detail="Invalid QR payload structure")
    uid = payload.get("uid")
    iat = payload.get("iat")
    exp = payload.get("exp")
    if (
        not isinstance(uid, str)
        or not uid.strip()
        or not isinstance(iat, int)
        or isinstance(iat, bool)
        or not isinstance(exp, int)
        or isinstance(exp, bool)
    ):
        raise HTTPException(status_code=400, detail="Missing required QR claims")

    if exp <= iat or (exp - iat) > _MAX_ALLOWED_TTL_SECONDS:
        raise HTTPException(status_code=400, detail="Invalid QR expiration window")

    current_ts = int(time.time()) if now is None else int(now)
    if iat > current_ts + _MAX_CLOCK_SKEW_SECONDS:
        raise HTTPException(status_code=403, detail="QR token is not valid yet")
    if exp <= current_ts:
        raise HTTPException(status_code=403, detail="QR badge has expired; please refresh")

    return payload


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
    for mod_name in ("main", "sbs_main", "backend.main"):
        mod = sys.modules.get(mod_name)
        if mod is not None:
            candidates.append(mod)
    return candidates


def _host_attr(name: str):
    for target in _host_candidates():
        val = target.get(name) if isinstance(target, dict) else getattr(target, name, None)
        if val is not None:
            return val
    return None


def _reconcile_meetings(conn: sqlite3.Connection) -> None:
    if not (_table_exists(conn, "meetings") and _column_exists(conn, "meetings", "created_at")):
        return
    reconcile_fn = _host_attr("reconcile_meeting_statuses")
    if callable(reconcile_fn):
        reconcile_fn(conn)


def _admin_idle_seconds() -> float:
    raw = os.environ.get("SBS_ADMIN_IDLE_SECONDS")
    if raw is not None and raw.strip() != "":
        try:
            return max(1.0, float(raw.strip()))
        except ValueError:
            return 1800.0
    return 1800.0


def _create_tables(conn: sqlite3.Connection) -> None:
    was_in_tx = conn.in_transaction
    for stmt in _SCHEMA_STATEMENTS:
        conn.execute(stmt)
    if not was_in_tx and conn.in_transaction:
        conn.commit()


_REQUIRED_TABLES: tuple[str, ...] = ("qr_contact_exchanges", "meeting_checkins")


def _ensure_tables(conn: sqlite3.Connection) -> None:
    placeholders = ",".join("?" for _ in _REQUIRED_TABLES)
    present = conn.execute(
        f"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN ({placeholders})",
        _REQUIRED_TABLES,
    ).fetchone()[0]
    if int(present) < len(_REQUIRED_TABLES):
        _create_tables(conn)


def is_meeting_checked_in(conn: sqlite3.Connection, meeting_id: str) -> bool:
    """Return True if at least one participant checked in via QR with `auto_release_prevented=1` (P2-10)."""
    if not meeting_id or not _table_exists(conn, "meeting_checkins"):
        return False
    return bool(
        conn.execute(
            "SELECT 1 FROM meeting_checkins WHERE meeting_id=? AND auto_release_prevented=1 LIMIT 1",
            (meeting_id,),
        ).fetchone()
    )


def should_auto_release_meeting(
    conn: sqlite3.Connection,
    meeting_id: str,
    starts_at: str | datetime,
    *,
    now: datetime | None = None,
    grace_minutes: int = MEETING_CHECKIN_GRACE_MINUTES,
) -> bool:
    """Return True when an accepted meeting passed its 5-minute check-in window without QR check-in (P2-10)."""
    if is_meeting_checked_in(conn, meeting_id):
        return False
    try:
        if isinstance(starts_at, datetime):
            start_dt = starts_at
        else:
            start_dt = datetime.fromisoformat(str(starts_at).strip())
        if start_dt.tzinfo is None:
            start_dt = start_dt.replace(tzinfo=timezone(timedelta(hours=3)))
        start_utc = start_dt.astimezone(timezone.utc)
    except Exception:
        return False
    now_utc = (now or datetime.now(timezone.utc)).astimezone(timezone.utc)
    return now_utc >= (start_utc + timedelta(minutes=int(grace_minutes)))


def init_tables(db_fn: Callable | sqlite3.Connection | None = None) -> None:
    """Create QR contact exchange and meeting check-in tables."""
    global _db_fn
    if isinstance(db_fn, sqlite3.Connection):
        _create_tables(db_fn)
        return
    if db_fn is not None:
        _db_fn = db_fn
    with _get_db() as conn:
        _create_tables(conn)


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


def _onboarding_gate_enabled() -> bool:
    fn = _host_attr("onboarding_gate_enabled")
    if callable(fn):
        return bool(fn())
    raw = os.environ.get("SBS_REQUIRE_VERIFIED_ONBOARDING")
    if raw is not None and raw.strip() != "":
        return raw.strip().lower() not in ("0", "false", "no", "off")
    if os.environ.get("SBS_TESTING", "0").strip() == "1":
        return False
    return True


def _raise_onboarding_required(email_verified: bool, profile_completed: bool) -> None:
    err_cls = _host_attr("OnboardingRequiredError")
    if err_cls is not None:
        raise err_cls(email_verified, profile_completed)
    raise HTTPException(status_code=403, detail="onboarding_required")


def get_current_user(request: Request) -> dict:
    auth = request.headers.get("authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Bearer token required")
    token = auth[7:].strip()
    if not token:
        raise HTTPException(status_code=401, detail="Bearer token required")
    now = time.time()
    token_h = _digest(token)
    idle_expired = False
    with _get_db() as conn:
        has_idle = _column_exists(conn, "tokens", "last_activity_at")
        if has_idle:
            row = conn.execute(
                "SELECT p.*, t.last_activity_at, t.last_seen AS token_last_seen, t.created AS token_created "
                "FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind='api' AND t.expires>? AND p.active=1",
                (token_h, now),
            ).fetchone()
        else:
            row = conn.execute(
                "SELECT p.* FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind='api' AND t.expires>? AND p.active=1",
                (token_h, now),
            ).fetchone()
        if not row or ("deleted" in row.keys() and row["deleted"]):
            raise HTTPException(status_code=401, detail="Session expired or invalid")
        if has_idle and row["role"] in ("admin", "organizer", "viewer"):
            idle_sec = _admin_idle_seconds()
            last_act = row["last_activity_at"]
            if last_act is None:
                last_act = row["token_last_seen"] if row["token_last_seen"] is not None else (row["token_created"] or 0.0)
            if last_act and (now - float(last_act)) > idle_sec:
                conn.execute("DELETE FROM tokens WHERE hash=?", (token_h,))
                idle_expired = True
            else:
                conn.execute("UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?", (now, now, token_h))
        if not idle_expired and _onboarding_gate_enabled() and row["role"] not in ("admin", "organizer"):
            keys = set(row.keys())
            if "email_verified" in keys and "profile_completed" in keys:
                if not row["email_verified"] or not row["profile_completed"]:
                    _raise_onboarding_required(bool(row["email_verified"]), bool(row["profile_completed"]))
    if idle_expired:
        raise HTTPException(status_code=401, detail="Session expired due to inactivity")
    return _row_to_profile(row)


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class QRScanRequest(StrictModel):
    token: str = Field(min_length=10, max_length=2048)
    context: Literal["contact", "booth", "meeting_checkin"] = "contact"
    meeting_id: str | None = Field(default=None, max_length=100)
    booth_id: str | None = Field(default=None, max_length=100)


@router.get("/api/v1/qr/my-badge")
def get_my_qr_badge(user: dict = Depends(get_current_user)):
    with _get_db() as conn:
        _ensure_tables(conn)
        row = conn.execute("SELECT * FROM people WHERE id=? AND active=1", (user["id"],)).fetchone()
    display = _row_to_profile(row) if row else user
    token, iat, exp = sign_qr_token(display["id"], ttl_seconds=QR_TTL_SECONDS)
    return {
        "token": token,
        "qr_payload": token,
        "issued_at": datetime.fromtimestamp(iat, timezone.utc).isoformat(),
        "expires_at": datetime.fromtimestamp(exp, timezone.utc).isoformat(),
        "ttl_seconds": QR_TTL_SECONDS,
        "user": {
            "id": display["id"],
            "name": display["name"],
            "company": display["company"],
            "position": display["position"],
            "role": display["role"],
            "avatar_url": display["avatar_url"],
        },
    }


@router.post("/api/v1/qr/scan")
def scan_qr_badge(
    data: QRScanRequest,
    user: dict = Depends(get_current_user),
):
    payload = verify_qr_token(data.token)
    target_id = payload["uid"]
    token_jti = str(payload.get("jti") or "")
    scanner_id = user["id"]
    now_iso = _utcnow_iso()

    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")

        target_row = conn.execute(
            "SELECT * FROM people WHERE id=? AND active=1",
            (target_id,),
        ).fetchone()
        if not target_row or ("deleted" in target_row.keys() and target_row["deleted"]):
            raise HTTPException(status_code=404, detail="Badge holder not found")
        target = _row_to_profile(target_row)
        target_summary = {
            "id": target["id"],
            "name": target["name"],
            "company": target["company"],
            "position": target["position"],
            "role": target["role"],
            "avatar_url": target["avatar_url"],
        }

        def _is_blocked_pair() -> bool:
            if not _table_exists(conn, "blocks"):
                return False
            return bool(
                conn.execute(
                    "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)",
                    (scanner_id, target_id, target_id, scanner_id),
                ).fetchone()
            )

        if data.context == "contact":
            if scanner_id == target_id:
                raise HTTPException(status_code=400, detail="Cannot scan your own QR badge for contact exchange")
            if _is_blocked_pair():
                raise HTTPException(status_code=403, detail="Contact exchange unavailable for blocked user")

            # Mutual contact exchange: record both directions atomically (idempotent on re-scan).
            for a_id, b_id in ((scanner_id, target_id), (target_id, scanner_id)):
                conn.execute(
                    "INSERT INTO qr_contact_exchanges("
                    "id, scanner_id, target_id, context, booth_id, meeting_id, initiated_by, token_jti, created_at, updated_at"
                    ") VALUES(?, ?, ?, 'contact', '', '', ?, ?, ?, ?) "
                    "ON CONFLICT(scanner_id, target_id, context) DO UPDATE SET "
                    "token_jti=excluded.token_jti, updated_at=excluded.updated_at",
                    ("qrc_" + secrets.token_hex(8), a_id, b_id, scanner_id, token_jti, now_iso, now_iso),
                )
            return {
                "ok": True,
                "context": "contact",
                "mutual": True,
                "contact": target_summary,
                "exchanged_at": now_iso,
            }

        if data.context == "booth":
            if scanner_id == target_id:
                raise HTTPException(status_code=400, detail="Cannot scan your own QR badge")
            if _is_blocked_pair():
                raise HTTPException(status_code=403, detail="Contact exchange unavailable for blocked user")
            booth_id = (data.booth_id or "").strip()
            conn.execute(
                "INSERT INTO qr_contact_exchanges("
                "id, scanner_id, target_id, context, booth_id, meeting_id, initiated_by, token_jti, created_at, updated_at"
                ") VALUES(?, ?, ?, 'booth', ?, '', ?, ?, ?, ?) "
                "ON CONFLICT(scanner_id, target_id, context) DO UPDATE SET "
                "booth_id=excluded.booth_id, token_jti=excluded.token_jti, updated_at=excluded.updated_at",
                ("qrc_" + secrets.token_hex(8), scanner_id, target_id, booth_id, scanner_id, token_jti, now_iso, now_iso),
            )
            return {
                "ok": True,
                "context": "booth",
                "booth_id": booth_id,
                "contact": target_summary,
                "exchanged_at": now_iso,
            }

        # context == "meeting_checkin"
        meeting_id = (data.meeting_id or "").strip()
        if not meeting_id:
            raise HTTPException(status_code=400, detail="meeting_id is required for meeting_checkin")
        if scanner_id == target_id:
            raise HTTPException(status_code=400, detail="Cannot check in by scanning your own QR badge")
        if _is_blocked_pair():
            raise HTTPException(status_code=403, detail="Meeting check-in unavailable for blocked user")

        participants_to_check_in = [(target_id, scanner_id)]
        deferred_error: tuple[int, str] | None = None
        if _table_exists(conn, "meetings"):
            # Reconcile stale pending/completed meetings before checking status when main.py schema is present.
            _reconcile_meetings(conn)
            meeting_row = conn.execute(
                "SELECT * FROM meetings WHERE id=?",
                (meeting_id,),
            ).fetchone()
            # P2-10: Capture validation errors AFTER reconcile_meeting_statuses so exiting `with _get_db()`
            # COMMITS reconciled meeting statuses instead of rolling them back on HTTPException!
            if not meeting_row:
                deferred_error = (404, "Meeting not found")
            elif meeting_row["status"] != "accepted":
                deferred_error = (409, "Meeting must be accepted for check-in")
            else:
                meeting_members = {meeting_row["owner_id"], meeting_row["person_id"]}
                if target_id not in meeting_members:
                    deferred_error = (403, "Badge holder is not a participant of this meeting")
                else:
                    is_staff = user.get("role") in ("admin", "organizer")
                    if scanner_id not in meeting_members and not is_staff:
                        deferred_error = (403, "Only meeting participants or organizers can confirm check-in")
                    elif scanner_id in meeting_members and scanner_id != target_id:
                        participants_to_check_in.append((scanner_id, target_id))
        else:
            if scanner_id != target_id:
                participants_to_check_in.append((scanner_id, target_id))

        if deferred_error is None:
            for person_id, verified_by in participants_to_check_in:
                conn.execute(
                    "INSERT INTO meeting_checkins("
                    "id, meeting_id, person_id, verified_by, token_jti, checked_in_at, auto_release_prevented"
                    ") VALUES(?, ?, ?, ?, ?, ?, 1) "
                    "ON CONFLICT(meeting_id, person_id) DO UPDATE SET "
                    "verified_by=excluded.verified_by, token_jti=excluded.token_jti, "
                    "checked_in_at=excluded.checked_in_at, auto_release_prevented=1",
                    ("mci_" + secrets.token_hex(8), meeting_id, person_id, verified_by, token_jti, now_iso),
                )

            checked_rows = conn.execute(
                "SELECT person_id, checked_in_at, verified_by FROM meeting_checkins "
                "WHERE meeting_id=? ORDER BY checked_in_at ASC",
                (meeting_id,),
            ).fetchall()

            return {
                "ok": True,
                "context": "meeting_checkin",
                "meeting_id": meeting_id,
                "checked_in": True,
                "auto_release_prevented": True,
                "checked_in_at": now_iso,
                "checked_in_person_id": target_id,
                "checked_in_participants": [
                    {
                        "person_id": r["person_id"],
                        "checked_in_at": r["checked_in_at"],
                        "verified_by": r["verified_by"],
                    }
                    for r in checked_rows
                ],
                "contact": target_summary,
            }

    if deferred_error is not None:
        raise HTTPException(status_code=deferred_error[0], detail=deferred_error[1])


@router.get("/api/v1/qr/meetings/{meeting_id}/checkin-status")
def get_meeting_checkin_status(
    meeting_id: str,
    user: dict = Depends(get_current_user),
):
    """Inspect meeting QR check-in / auto-release prevention state (P2-10)."""
    with _get_db() as conn:
        _ensure_tables(conn)
        meeting_row = None
        if _table_exists(conn, "meetings"):
            meeting_row = conn.execute("SELECT * FROM meetings WHERE id=?", (meeting_id,)).fetchone()
            if not meeting_row:
                raise HTTPException(status_code=404, detail="Meeting not found")
            if user["id"] not in (meeting_row["owner_id"], meeting_row["person_id"]) and user.get("role") not in ("admin", "organizer"):
                raise HTTPException(status_code=403, detail="Only meeting participants or organizers can view check-in status")
            _reconcile_meetings(conn)
            meeting_row = conn.execute("SELECT * FROM meetings WHERE id=?", (meeting_id,)).fetchone()
        checked_rows = conn.execute(
            "SELECT person_id, checked_in_at, verified_by, auto_release_prevented FROM meeting_checkins "
            "WHERE meeting_id=? ORDER BY checked_in_at ASC",
            (meeting_id,),
        ).fetchall()
        auto_release_prevented = is_meeting_checked_in(conn, meeting_id)
        auto_release_due = False
        if meeting_row is not None and meeting_row["status"] == "accepted" and meeting_row["starts_at"]:
            auto_release_due = should_auto_release_meeting(conn, meeting_id, meeting_row["starts_at"])
    checked_in = bool(checked_rows)
    return {
        "meeting_id": meeting_id,
        "checked_in": checked_in,
        "auto_release_prevented": auto_release_prevented,
        "auto_release_due": auto_release_due,
        "checked_in_participants": [
            {
                "person_id": r["person_id"],
                "checked_in_at": r["checked_in_at"],
                "verified_by": r["verified_by"],
            }
            for r in checked_rows
        ],
    }


@router.get("/api/v1/qr/contacts")
def list_qr_contacts(user: dict = Depends(get_current_user)):
    with _get_db() as conn:
        _ensure_tables(conn)
        has_deleted = _column_exists(conn, "people", "deleted")
        has_blocks = _table_exists(conn, "blocks")
        del_clause = " AND p.deleted = 0" if has_deleted else ""
        if has_blocks:
            rows = conn.execute(
                "SELECT e.*, p.name, p.company, p.position, p.role, p.avatar_url "
                "FROM qr_contact_exchanges e "
                "JOIN people p ON p.id = e.target_id "
                f"WHERE e.scanner_id = ? AND p.active = 1{del_clause} "
                "AND NOT EXISTS ("
                "  SELECT 1 FROM blocks b WHERE (b.blocker_id=? AND b.blocked_id=e.target_id) "
                "  OR (b.blocker_id=e.target_id AND b.blocked_id=?)"
                ") "
                "ORDER BY e.updated_at DESC, e.id DESC",
                (user["id"], user["id"], user["id"]),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT e.*, p.name, p.company, p.position, p.role, p.avatar_url "
                "FROM qr_contact_exchanges e "
                "JOIN people p ON p.id = e.target_id "
                f"WHERE e.scanner_id = ? AND p.active = 1{del_clause} "
                "ORDER BY e.updated_at DESC, e.id DESC",
                (user["id"],),
            ).fetchall()
    contacts = []
    for r in rows:
        contacts.append(
            {
                "id": r["id"],
                "person_id": r["target_id"],
                "name": r["name"],
                "company": r["company"] or "",
                "position": r["position"] or "",
                "role": r["role"] or "",
                "avatar_url": r["avatar_url"] or "",
                "context": r["context"],
                "booth_id": r["booth_id"] or "",
                "direction": "scanned" if r["initiated_by"] == user["id"] else "scanned_by",
                "exchanged_at": r["updated_at"],
                "created_at": r["created_at"],
            }
        )
    return {"contacts": contacts, "total": len(contacts)}
