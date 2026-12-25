"""Map Admin & Public Mobile Map Sync Router for Sirius Biotech 2027.

Exposes:
  - `init_map_admin_tables(conn)`: idempotent SQLite DDL for `map_closures`,
    `map_pois_override`, and `map_masked_zones` (also aliased as `init_tables`).
  - `create_map_admin_router(get_db_conn, require_admin_role, log_audit_fn, static_map_dir)`:
    factory creating a FastAPI `APIRouter` for public mobile sync endpoints and
    authenticated admin/organizer map editing endpoints.
  - `router`: default module-level router wired dynamically to `main` when
    mounted via `OPTIONAL_ROUTERS`.
"""
from __future__ import annotations

import copy
import hashlib
import hmac
import inspect
import json
import math
import os
import re
import secrets
import sqlite3
import sys
import time
import types
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from fastapi.responses import FileResponse, JSONResponse
from fastapi.routing import APIRoute
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

ROOT = Path(__file__).resolve().parent
COOKIE_NAME = "sbs_admin"
DEFAULT_FLOOR = 2
ADMIN_IDLE_DEFAULT = 1800.0

COORD_MIN = -1000.0
COORD_MAX = 1000.0
RADIUS_MIN = 0.5
RADIUS_MAX = 60.0
POLYGON_MIN_VERTICES = 3
POLYGON_MAX_VERTICES = 256
POLYGON_JSON_MAX_CHARS = 32_768
STATIC_JSON_MAX_BYTES = 10 * 1024 * 1024

MAP_IMAGE_FILENAME = "biotech-floor2-fused.png"
MAP_FLOOR2_BIN_FILENAME = "floor2.bin"
MAP_META_FILENAME = "meta.json"
MAP_PLACES_FILENAME = "places.json"
MAP_EVENT_FILENAME = "event-map.json"


def _etag_matches(if_none_match: str, revision: str) -> bool:
    """Match an HTTP If-None-Match header against quoted or bare revision ETags."""
    inm = (if_none_match or "").strip()
    if not inm:
        return False
    quoted = f'"{revision}"'
    weak_quoted = f"w/{quoted}"
    weak_bare = f"w/{revision}"
    for raw_tok in inm.split(","):
        tok = raw_tok.strip()
        if not tok:
            continue
        if tok == "*" or tok == quoted or tok == revision:
            return True
        if tok.lower() in (weak_quoted, weak_bare):
            return True
    return False

_SCRIPT_STYLE_RE = re.compile(r"<(script|style)\b[^>]*>.*?</\1\b[^>]*>", re.IGNORECASE | re.DOTALL)
_UNCLOSED_SCRIPT_STYLE_RE = re.compile(r"<(script|style)\b[\s\S]*$", re.IGNORECASE)
_HTML_TAG_RE = re.compile(r"<[/!?a-zA-Z](?:[^<>\"']|\"[^\"]*\"|'[^']*')*>", re.DOTALL)
_UNCLOSED_TAG_RE = re.compile(r"<[/!?a-zA-Z][^>]*$")
_DANGEROUS_URI_RE = re.compile(r"(?:javascript|vbscript|data\s*:\s*text/html)\s*:", re.IGNORECASE)
_INLINE_EVENT_RE = re.compile(r"\bon[a-z]+\s*=\s*(?:\"[^\"]*\"|'[^']*'|[^\s>]+)", re.IGNORECASE)
_CTRL_CHAR_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")
_MULTI_SPACE_RE = re.compile(r"[ \t\r\n]+")
_POI_ID_RE = re.compile(r"^[A-Za-z0-9_.:-]{1,100}$")
_PARTNER_ID_RE = re.compile(r"^[A-Za-z0-9_.:-]{1,120}$")
_CATEGORY_RE = re.compile(r"^[a-z0-9_-]{1,60}$")


def _reject_non_finite_constant(const: str) -> Any:
    raise ValueError(f"Non-finite JSON constant not allowed: {const}")


class _StrictJSONRoute(APIRoute):
    """Reject non-RFC-8259 NaN / Infinity / -Infinity JSON bodies cleanly with HTTP 422
    ONLY AFTER route auth dependencies have succeeded (so unauth/forbidden still gets 401/403).
    """

    def get_route_handler(self) -> Callable:
        original_handler = super().get_route_handler()
        auth_dep_calls = [
            dep.call
            for dep in self.dependant.dependencies
            if dep.call is not None and getattr(dep.call, "_is_map_auth_dep", False)
        ]

        async def strict_handler(request: Request) -> Response:
            if request.method in ("POST", "PUT", "PATCH"):
                app = getattr(request, "app", None)
                overrides = getattr(app, "dependency_overrides", None) or {}
                for dep_call in auth_dep_calls:
                    resolved = overrides.get(dep_call, dep_call)
                    res = resolved(request)
                    if inspect.isawaitable(res):
                        await res
                ctype = (request.headers.get("content-type") or "").lower()
                if "application/json" in ctype or not ctype:
                    raw = await request.body()
                    if raw:
                        try:
                            json.loads(raw.decode("utf-8"), parse_constant=_reject_non_finite_constant)
                        except (ValueError, UnicodeDecodeError) as exc:
                            return JSONResponse(
                                status_code=422,
                                content={"detail": f"Invalid JSON payload: {exc}"},
                            )
            return await original_handler(request)

        return strict_handler

_AUDIT_REDACTED_KEYS = (
    "password", "code", "token", "secret", "body", "message",
    "cipher", "hash", "text", "csrf", "cookie", "authorization",
)

_SCHEMA_STATEMENTS: tuple[str, ...] = (
    """CREATE TABLE IF NOT EXISTS map_closures (
        id TEXT PRIMARY KEY,
        title TEXT NOT NULL,
        reason TEXT NOT NULL DEFAULT '',
        floor INTEGER NOT NULL DEFAULT 2,
        kind TEXT NOT NULL DEFAULT 'circle' CHECK (kind IN ('circle', 'polygon')),
        x REAL,
        y REAL,
        radius_m REAL NOT NULL DEFAULT 4.0,
        polygon_json TEXT NOT NULL DEFAULT '[]',
        active INTEGER NOT NULL DEFAULT 1,
        created_by TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL DEFAULT '',
        updated_at TEXT NOT NULL DEFAULT ''
    )""",
    "CREATE INDEX IF NOT EXISTS idx_map_closures_floor_active ON map_closures(floor, active)",
    """CREATE TABLE IF NOT EXISTS map_pois_override (
        id TEXT PRIMARY KEY,
        poi_id TEXT UNIQUE,
        name TEXT NOT NULL,
        short_name TEXT NOT NULL DEFAULT '',
        category TEXT NOT NULL DEFAULT 'hall',
        hall_num INTEGER,
        floor INTEGER NOT NULL DEFAULT 2,
        x REAL NOT NULL,
        y REAL NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        partner_id TEXT NOT NULL DEFAULT '',
        hidden INTEGER NOT NULL DEFAULT 0,
        updated_at TEXT NOT NULL DEFAULT ''
    )""",
    "CREATE INDEX IF NOT EXISTS idx_map_pois_override_poi_id ON map_pois_override(poi_id)",
    "CREATE INDEX IF NOT EXISTS idx_map_pois_override_floor ON map_pois_override(floor)",
    """CREATE TABLE IF NOT EXISTS map_masked_zones (
        id TEXT PRIMARY KEY,
        label TEXT NOT NULL,
        floor INTEGER NOT NULL DEFAULT 2,
        polygon_json TEXT NOT NULL,
        active INTEGER NOT NULL DEFAULT 1,
        updated_at TEXT NOT NULL DEFAULT ''
    )""",
    "CREATE INDEX IF NOT EXISTS idx_map_masked_zones_floor_active ON map_masked_zones(floor, active)",
)

_AUDIT_TABLE_SQL = """
CREATE TABLE IF NOT EXISTS admin_audit_log(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    created_at TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    actor_role TEXT NOT NULL,
    action TEXT NOT NULL,
    target_type TEXT NOT NULL,
    target_id TEXT NOT NULL,
    ip TEXT NOT NULL DEFAULT '',
    details_json TEXT NOT NULL DEFAULT '{}'
)
"""

# File-backed caches keyed by (resolved_path, mtime_ns, ctime_ns, size, ino)
_STATIC_JSON_CACHE: dict[tuple[str, int, int, int, int], tuple[dict[str, Any], str]] = {}
_STATIC_FILE_SHA_CACHE: dict[tuple[str, int, int, int, int], str] = {}
_db_fn_global: Callable | None = None


def _utcnow_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _sanitize_text(raw: str, max_length: int) -> str:
    cleaned = raw or ""
    # Iteratively strip closed/unclosed script/style blocks and HTML tags until convergence to defeat tag reconstruction.
    for _ in range(8):
        prev = cleaned
        cleaned = _SCRIPT_STYLE_RE.sub(" ", cleaned)
        cleaned = _UNCLOSED_SCRIPT_STYLE_RE.sub(" ", cleaned)
        cleaned = _HTML_TAG_RE.sub("", cleaned)
        cleaned = _UNCLOSED_TAG_RE.sub("", cleaned)
        if cleaned == prev:
            break
    cleaned = _DANGEROUS_URI_RE.sub("", cleaned)
    cleaned = _INLINE_EVENT_RE.sub("", cleaned)
    cleaned = cleaned.replace("<", "").replace(">", "")
    cleaned = _CTRL_CHAR_RE.sub("", cleaned)
    cleaned = _MULTI_SPACE_RE.sub(" ", cleaned).strip()
    if len(cleaned) > max_length:
        raise ValueError(f"Text must be at most {max_length} characters")
    return cleaned


def _sanitize_audit_value(val: Any, depth: int = 0) -> Any:
    if depth > 4:
        return "[truncated]"
    if isinstance(val, dict):
        cleaned: dict[str, Any] = {}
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


def _validate_coord(value: Any, field_name: str = "coordinate") -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError(f"{field_name} must be a finite number")
    fval = float(value)
    if not math.isfinite(fval):
        raise ValueError(f"{field_name} must be finite")
    if fval < COORD_MIN or fval > COORD_MAX:
        raise ValueError(f"{field_name} must be between {COORD_MIN} and {COORD_MAX}")
    return round(fval, 4)


def _validate_radius(value: Any) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError("radius_m must be a finite number")
    fval = float(value)
    if not math.isfinite(fval):
        raise ValueError("radius_m must be finite")
    if fval < RADIUS_MIN or fval > RADIUS_MAX:
        raise ValueError(f"radius_m must be between {RADIUS_MIN} and {RADIUS_MAX}")
    return round(fval, 4)


def _validate_floor(value: Any) -> int:
    if isinstance(value, bool) or not isinstance(value, int):
        raise ValueError("floor must be an integer")
    if value < 1 or value > 10:
        raise ValueError("floor must be between 1 and 10")
    return value


def _polygon_orient(a: list[float], b: list[float], c: list[float]) -> float:
    return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])


def _point_on_segment(a: list[float], b: list[float], p: list[float], eps: float = 1e-9) -> bool:
    return (
        min(a[0], b[0]) - eps <= p[0] <= max(a[0], b[0]) + eps
        and min(a[1], b[1]) - eps <= p[1] <= max(a[1], b[1]) + eps
    )


def _segments_intersect(p1: list[float], p2: list[float], q1: list[float], q2: list[float], eps: float = 1e-9) -> bool:
    o1 = _polygon_orient(p1, p2, q1)
    o2 = _polygon_orient(p1, p2, q2)
    o3 = _polygon_orient(q1, q2, p1)
    o4 = _polygon_orient(q1, q2, p2)

    if ((o1 > eps and o2 < -eps) or (o1 < -eps and o2 > eps)) and (
        (o3 > eps and o4 < -eps) or (o3 < -eps and o4 > eps)
    ):
        return True
    if abs(o1) <= eps and _point_on_segment(p1, p2, q1, eps):
        return True
    if abs(o2) <= eps and _point_on_segment(p1, p2, q2, eps):
        return True
    if abs(o3) <= eps and _point_on_segment(q1, q2, p1, eps):
        return True
    if abs(o4) <= eps and _point_on_segment(q1, q2, p2, eps):
        return True
    return False


def _validate_polygon_points(raw: Any, *, allow_empty: bool = False) -> list[list[float]]:
    if not isinstance(raw, list):
        raise ValueError("polygon must be a list of [x, y] coordinate pairs")
    if len(raw) == 0:
        if allow_empty:
            return []
        raise ValueError(f"polygon must contain at least {POLYGON_MIN_VERTICES} vertices")
    if len(raw) < POLYGON_MIN_VERTICES:
        raise ValueError(f"polygon must contain at least {POLYGON_MIN_VERTICES} vertices")
    if len(raw) > POLYGON_MAX_VERTICES:
        raise ValueError(f"polygon must contain at most {POLYGON_MAX_VERTICES} vertices")
    points: list[list[float]] = []
    for idx, pt in enumerate(raw):
        if not isinstance(pt, (list, tuple)) or len(pt) != 2:
            raise ValueError(f"polygon vertex {idx} must be a [x, y] pair")
        px = _validate_coord(pt[0], f"polygon[{idx}][0]")
        py = _validate_coord(pt[1], f"polygon[{idx}][1]")
        points.append([px, py])

    # Reject duplicate (or near-identical) vertices anywhere in the ring.
    n = len(points)
    for i in range(n):
        xi, yi = points[i]
        for j in range(i + 1, n):
            if math.hypot(xi - points[j][0], yi - points[j][1]) < 1e-4:
                raise ValueError("polygon must not contain duplicate vertices")

    # Reject degenerate zero-area polygons (strictly collinear or net-zero signed area).
    area2 = 0.0
    for i in range(n):
        x1, y1 = points[i]
        x2, y2 = points[(i + 1) % n]
        area2 += x1 * y2 - x2 * y1
    if 0.5 * abs(area2) < 1e-4:
        raise ValueError("polygon must enclose a non-zero area")

    # Reject adjacent backtracking (180-degree folded spikes).
    for i in range(n):
        a = points[(i - 1) % n]
        b = points[i]
        c = points[(i + 1) % n]
        if abs(_polygon_orient(a, b, c)) <= 1e-9:
            dot = (a[0] - b[0]) * (c[0] - b[0]) + (a[1] - b[1]) * (c[1] - b[1])
            if dot > 0.0:
                raise ValueError("polygon must not be self-intersecting")

    # Reject any intersection or vertex-on-edge contact between non-adjacent edges.
    for i in range(n):
        p1 = points[i]
        p2 = points[(i + 1) % n]
        for j in range(i + 2, n):
            if i == 0 and j == n - 1:
                continue
            q1 = points[j]
            q2 = points[(j + 1) % n]
            if _segments_intersect(p1, p2, q1, q2):
                raise ValueError("polygon must not be self-intersecting")
    return points


def _parse_polygon_json_strict(raw: str, *, allow_empty: bool = False) -> list[list[float]]:
    if not isinstance(raw, str):
        raise ValueError("polygon_json must be a JSON string")
    if len(raw) > POLYGON_JSON_MAX_CHARS:
        raise ValueError("polygon_json exceeds maximum allowed size")
    try:
        parsed = json.loads(raw, parse_constant=_reject_non_finite_constant)
    except (ValueError, TypeError) as exc:
        raise ValueError("polygon_json must be valid JSON") from exc
    return _validate_polygon_points(parsed, allow_empty=allow_empty)


def _parse_polygon_json_safe(raw: str | None) -> list[list[float]]:
    """Safely parse stored polygon_json from SQLite without ever raising."""
    if not raw or not isinstance(raw, str) or len(raw) > POLYGON_JSON_MAX_CHARS:
        return []
    try:
        parsed = json.loads(raw)
    except (ValueError, TypeError):
        return []
    if not isinstance(parsed, list):
        return []
    out: list[list[float]] = []
    for pt in parsed[:POLYGON_MAX_VERTICES]:
        if (
            isinstance(pt, (list, tuple))
            and len(pt) == 2
            and not isinstance(pt[0], bool)
            and not isinstance(pt[1], bool)
            and isinstance(pt[0], (int, float))
            and isinstance(pt[1], (int, float))
            and math.isfinite(float(pt[0]))
            and math.isfinite(float(pt[1]))
        ):
            out.append([float(pt[0]), float(pt[1])])
    return out


# ---------------------------------------------------------------------------
# Database & Schema Helpers
# ---------------------------------------------------------------------------

def _resolve_main_module() -> Any | None:
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        if mod is not None:
            return mod
    return None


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


def _resolve_db_provider(get_db_conn: Callable | None) -> Callable:
    if get_db_conn is not None:
        return get_db_conn
    if _db_fn_global is not None:
        return _db_fn_global
    mod = _resolve_main_module()
    if mod is not None and callable(getattr(mod, "db", None)):
        return mod.db
    return _fallback_db


@contextmanager
def _db_session(get_db_conn: Callable | None):
    provider = _resolve_db_provider(get_db_conn)
    res = provider()
    if isinstance(res, sqlite3.Connection):
        if res.row_factory is None:
            res.row_factory = sqlite3.Row
        try:
            yield res
            res.commit()
        except Exception:
            res.rollback()
            raise
        finally:
            res.close()
    elif isinstance(res, types.GeneratorType):
        conn = next(res)
        try:
            if getattr(conn, "row_factory", None) is None:
                conn.row_factory = sqlite3.Row
            yield conn
            conn.commit()
        except Exception:
            conn.rollback()
            raise
        finally:
            try:
                next(res)
            except StopIteration:
                pass
    else:
        with res as conn:
            if getattr(conn, "row_factory", None) is None:
                conn.row_factory = sqlite3.Row
            yield conn


def _create_tables_on_conn(conn: sqlite3.Connection) -> None:
    for stmt in _SCHEMA_STATEMENTS:
        conn.execute(stmt)


def _ensure_tables(conn: sqlite3.Connection) -> None:
    found = conn.execute(
        "SELECT COUNT(*) FROM sqlite_master WHERE type='table' "
        "AND name IN ('map_closures', 'map_pois_override', 'map_masked_zones')"
    ).fetchone()[0]
    if found < 3:
        _create_tables_on_conn(conn)


def init_map_admin_tables(conn_or_db: sqlite3.Connection | Callable | None = None) -> None:
    """Create the 3 map admin SQLite tables idempotently.

    Accepts either an open `sqlite3.Connection` or a DB context-manager/factory callable
    (such as `main.db`). When omitted, resolves the host `main.db` or `DATABASE_PATH`.
    """
    global _db_fn_global
    if isinstance(conn_or_db, sqlite3.Connection):
        _create_tables_on_conn(conn_or_db)
        return
    if callable(conn_or_db):
        _db_fn_global = conn_or_db
    with _db_session(conn_or_db) as conn:
        _create_tables_on_conn(conn)


# Alias for seamless compatibility with main.py's OPTIONAL_ROUTERS loader.
init_tables = init_map_admin_tables


# ---------------------------------------------------------------------------
# Audit Logging Helpers
# ---------------------------------------------------------------------------

def _default_log_audit(
    conn: sqlite3.Connection,
    actor_id: str,
    actor_role: str,
    action: str,
    target_type: str,
    target_id: str,
    request: Request | None = None,
    details: dict[str, Any] | None = None,
) -> None:
    ip = ""
    if request is not None:
        if request.client:
            ip = str(request.client.host or "")[:120]
        try:
            request.state.audit_logged = True
        except Exception:
            pass
    conn.execute(_AUDIT_TABLE_SQL)
    safe_details = _sanitize_audit_value(details or {})
    conn.execute(
        "INSERT INTO admin_audit_log(created_at,actor_id,actor_role,action,target_type,target_id,ip,details_json) "
        "VALUES(?,?,?,?,?,?,?,?)",
        (
            _utcnow_iso(),
            str(actor_id or "")[:100],
            str(actor_role or "")[:40],
            str(action or "")[:100],
            str(target_type or "")[:60],
            str(target_id or "")[:160],
            ip,
            json.dumps(safe_details, ensure_ascii=False),
        ),
    )


def _write_audit(
    log_audit_fn: Callable | None,
    conn: sqlite3.Connection,
    actor: dict[str, Any],
    action: str,
    target_type: str,
    target_id: str,
    request: Request,
    details: dict[str, Any] | None = None,
) -> None:
    actor_id = str(actor.get("id") or "")
    actor_role = str(actor.get("role") or "")
    try:
        request.state.audit_logged = True
    except Exception:
        pass
    fn = log_audit_fn
    if fn is None:
        mod = _resolve_main_module()
        if mod is not None and callable(getattr(mod, "log_admin_audit", None)):
            # Ensure admin_audit_log exists even in standalone unit test DBs.
            conn.execute(_AUDIT_TABLE_SQL)
            fn = mod.log_admin_audit
        else:
            fn = _default_log_audit
    fn(conn, actor_id, actor_role, action, target_type, target_id, request=request, details=details or {})


# ---------------------------------------------------------------------------
# Auth & CSRF Helpers (matching main.py conventions)
# ---------------------------------------------------------------------------

def _admin_idle_seconds() -> float:
    raw = os.environ.get("SBS_ADMIN_IDLE_SECONDS")
    if raw is not None and raw.strip() != "":
        try:
            return max(1.0, float(raw.strip()))
        except ValueError:
            return ADMIN_IDLE_DEFAULT
    return ADMIN_IDLE_DEFAULT


def _row_to_user(row: sqlite3.Row) -> dict[str, Any]:
    keys = set(row.keys())
    return {
        "id": row["id"],
        "name": row["name"] if "name" in keys else "",
        "role": row["role"],
        "bio": row["bio"] if "bio" in keys else "",
        "company": row["company"] if "company" in keys else "",
        "position": row["position"] if "position" in keys else "",
        "avatar_url": (row["avatar_url"] or "") if "avatar_url" in keys else "",
    }


def _lookup_session_user(
    get_db_conn: Callable | None,
    token: str,
    kind: Literal["web", "api"],
) -> tuple[dict[str, Any], str]:
    if not token:
        raise HTTPException(status_code=401, detail="Session expired or invalid")
    now = time.time()
    token_h = _digest(token)
    idle_expired = False
    with _db_session(get_db_conn) as conn:
        cols = {r["name"] for r in conn.execute("PRAGMA table_info(tokens)")}
        people_cols = {r["name"] for r in conn.execute("PRAGMA table_info(people)")}
        deleted_clause = "AND p.deleted=0" if "deleted" in people_cols else ""
        has_last_activity = "last_activity_at" in cols
        has_last_seen = "last_seen" in cols
        has_created = "created" in cols

        extra_cols = []
        if has_last_activity:
            extra_cols.append("t.last_activity_at")
        if has_last_seen:
            extra_cols.append("t.last_seen AS token_last_seen")
        if has_created:
            extra_cols.append("t.created AS token_created")
        extra_sql = (", " + ", ".join(extra_cols)) if extra_cols else ""

        row = conn.execute(
            f"SELECT p.*, t.csrf{extra_sql} "
            f"FROM tokens t JOIN people p ON p.id=t.person_id "
            f"WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1 {deleted_clause}",
            (token_h, kind, now),
        ).fetchone()
        if not row:
            raise HTTPException(status_code=401, detail="Session expired or invalid")

        row_keys = set(row.keys())
        if kind == "web" or row["role"] in ("admin", "organizer", "viewer"):
            last_act = row["last_activity_at"] if "last_activity_at" in row_keys else None
            if last_act is None and "token_last_seen" in row_keys:
                last_act = row["token_last_seen"]
            if last_act is None and "token_created" in row_keys:
                last_act = row["token_created"]
            if last_act and (now - float(last_act)) > _admin_idle_seconds():
                conn.execute("DELETE FROM tokens WHERE hash=?", (token_h,))
                idle_expired = True
            elif has_last_activity and has_last_seen:
                conn.execute(
                    "UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?",
                    (now, now, token_h),
                )
            elif has_last_seen:
                conn.execute("UPDATE tokens SET last_seen=? WHERE hash=?", (now, token_h))
    if idle_expired:
        raise HTTPException(status_code=401, detail="Session expired due to inactivity")
    return _row_to_user(row), str(row["csrf"] or "")


def _normalize_user(raw: Any) -> dict[str, Any]:
    if isinstance(raw, dict):
        return raw
    if isinstance(raw, sqlite3.Row):
        return _row_to_user(raw)
    if hasattr(raw, "id") and hasattr(raw, "role"):
        return {"id": getattr(raw, "id"), "role": getattr(raw, "role"), "name": getattr(raw, "name", "")}
    raise HTTPException(status_code=401, detail="Session expired or invalid")


def _enforce_roles(user: dict[str, Any], allowed_roles: tuple[str, ...], request: Request) -> dict[str, Any]:
    role = str(user.get("role") or "").strip().lower()
    if role not in allowed_roles:
        if role == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        if allowed_roles == ("admin",):
            raise HTTPException(status_code=403, detail="Admin access required")
        raise HTTPException(status_code=403, detail="Organizer access required")
    return user


def _default_authenticate_admin(
    request: Request,
    get_db_conn: Callable | None,
    allowed_roles: tuple[str, ...],
) -> dict[str, Any]:
    cookie = request.cookies.get(COOKIE_NAME, "")
    if cookie:
        user, csrf = _lookup_session_user(get_db_conn, cookie, "web")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        if user["role"] == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        if request.method not in ("GET", "HEAD"):
            header_csrf = request.headers.get("x-csrf-token", "")
            if not header_csrf or not csrf or not hmac.compare_digest(_digest(header_csrf), csrf):
                raise HTTPException(status_code=403, detail="CSRF token required")
        return _enforce_roles(user, allowed_roles, request)

    auth = request.headers.get("authorization", "")
    if auth.startswith("Bearer "):
        user, _ = _lookup_session_user(get_db_conn, auth[7:].strip(), "api")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        return _enforce_roles(user, allowed_roles, request)

    raise HTTPException(status_code=401, detail="Session expired or invalid")


def _build_role_dependency(
    require_admin_role: Callable | None,
    get_db_conn: Callable | None,
    allowed_roles: tuple[str, ...],
) -> Callable:
    def _cached_auth_lookup(request: Request, key: tuple[Any, ...]) -> dict[str, Any] | None:
        cache = getattr(request.state, "_map_admin_auth_cache", None)
        if isinstance(cache, dict) and key in cache:
            return cache[key]
        return None

    def _cached_auth_store(request: Request, key: tuple[Any, ...], user: dict[str, Any]) -> dict[str, Any]:
        cache = getattr(request.state, "_map_admin_auth_cache", None)
        if not isinstance(cache, dict):
            cache = {}
            request.state._map_admin_auth_cache = cache
        cache[key] = user
        return user

    if require_admin_role is None:
        cache_key = ("default", id(get_db_conn), allowed_roles)

        def _default_dep(request: Request) -> dict[str, Any]:
            cached = _cached_auth_lookup(request, cache_key)
            if cached is not None:
                return cached
            if get_db_conn is None and _db_fn_global is None:
                mod = _resolve_main_module()
                if mod is not None and callable(getattr(mod, "require_admin", None)):
                    user = _normalize_user(mod.require_admin(request))
                    return _cached_auth_store(request, cache_key, _enforce_roles(user, allowed_roles, request))
            return _cached_auth_store(
                request,
                cache_key,
                _default_authenticate_admin(request, get_db_conn, allowed_roles),
            )

        _default_dep._is_map_auth_dep = True  # type: ignore[attr-defined]
        return _default_dep

    try:
        sig = inspect.signature(require_admin_role)
        params = list(sig.parameters.values())
    except (TypeError, ValueError):
        params = []

    is_role_factory = (
        len(params) == 1
        and params[0].name in ("roles", "allowed_roles", "role", "min_role")
        and params[0].annotation is not Request
    )
    if is_role_factory:
        inner_dep = require_admin_role(allowed_roles)
        cache_key = ("factory", id(inner_dep), allowed_roles)

        async def _factory_dep(request: Request) -> dict[str, Any]:
            cached = _cached_auth_lookup(request, cache_key)
            if cached is not None:
                return cached
            res = inner_dep(request)
            if inspect.isawaitable(res):
                res = await res
            return _cached_auth_store(request, cache_key, _enforce_roles(_normalize_user(res), allowed_roles, request))

        _factory_dep._is_map_auth_dep = True  # type: ignore[attr-defined]
        return _factory_dep

    cache_key = ("direct", id(require_admin_role), allowed_roles)

    async def _direct_dep(request: Request) -> dict[str, Any]:
        cached = _cached_auth_lookup(request, cache_key)
        if cached is not None:
            return cached
        res = require_admin_role(request)
        if inspect.isawaitable(res):
            res = await res
        return _cached_auth_store(request, cache_key, _enforce_roles(_normalize_user(res), allowed_roles, request))

    _direct_dep._is_map_auth_dep = True  # type: ignore[attr-defined]
    return _direct_dep


# ---------------------------------------------------------------------------
# Static Map File Helpers
# ---------------------------------------------------------------------------

def _default_static_map_dirs() -> list[Path]:
    dirs: list[Path] = []
    for env_key in ("SBS_MAP_STATIC_DIR", "STATIC_MAP_DIR"):
        env_val = (os.environ.get(env_key) or "").strip()
        if env_val:
            dirs.append(Path(env_val))
    dirs.extend([
        ROOT / "static" / "map",
        ROOT / "static" / "assets" / "map",
        ROOT.parent / "pwa" / "src" / "assets" / "map",
        ROOT.parent / "pwa" / "dist" / "assets" / "map",
        ROOT.parent / "composeApp" / "src" / "androidMain" / "assets" / "map",
    ])
    return dirs


def _safe_child_file(base_dir: Path, filename: str) -> Path | None:
    try:
        resolved_base = base_dir.resolve(strict=True)
    except OSError:
        return None
    candidate = base_dir / filename
    if candidate.is_symlink():
        return None
    try:
        resolved = candidate.resolve(strict=True)
    except OSError:
        return None
    try:
        resolved.relative_to(resolved_base)
    except ValueError:
        return None
    if not resolved.is_file():
        return None
    return resolved


def _resolve_static_file(static_map_dir: Path | None, filename: str, *, include_build_fallback: bool = False) -> Path | None:
    if static_map_dir is not None:
        return _safe_child_file(static_map_dir, filename)
    candidates = _default_static_map_dirs()
    if include_build_fallback:
        candidates.append(ROOT.parent.parent / "build" / "biotech-floor2-map")
    for base_dir in candidates:
        found = _safe_child_file(base_dir, filename)
        if found is not None:
            return found
    return None


def _sanitize_static_payload(data: Any, depth: int = 0) -> Any:
    if depth > 20:
        return None
    if isinstance(data, dict):
        return {
            str(k): _sanitize_static_payload(v, depth + 1)
            for k, v in data.items()
            if not str(k).startswith("_")
        }
    if isinstance(data, list):
        return [_sanitize_static_payload(item, depth + 1) for item in data]
    return data


def _load_static_json(static_map_dir: Path | None, filename: str) -> tuple[dict[str, Any] | None, str]:
    path = _resolve_static_file(static_map_dir, filename)
    if path is None:
        return None, ""
    try:
        st = path.stat()
        if st.st_size > STATIC_JSON_MAX_BYTES:
            return None, ""
        cache_key = (str(path), st.st_mtime_ns, st.st_ctime_ns, st.st_size, st.st_ino)
        cached = _STATIC_JSON_CACHE.get(cache_key)
        if cached is not None:
            return copy.deepcopy(cached[0]), cached[1]
        raw_bytes = path.read_bytes()
        parsed = json.loads(raw_bytes.decode("utf-8"))
        if not isinstance(parsed, dict):
            return None, ""
        sanitized = _sanitize_static_payload(parsed)
        sha = hashlib.sha256(raw_bytes).hexdigest()
        if len(_STATIC_JSON_CACHE) > 64:
            _STATIC_JSON_CACHE.clear()
        _STATIC_JSON_CACHE[cache_key] = (sanitized, sha)
        return copy.deepcopy(sanitized), sha
    except (OSError, UnicodeDecodeError, ValueError, TypeError):
        return None, ""


def _load_static_file_sha(path: Path) -> str:
    st = path.stat()
    cache_key = (str(path), st.st_mtime_ns, st.st_ctime_ns, st.st_size, st.st_ino)
    cached = _STATIC_FILE_SHA_CACHE.get(cache_key)
    if cached is not None:
        return cached
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    if len(_STATIC_FILE_SHA_CACHE) > 64:
        _STATIC_FILE_SHA_CACHE.clear()
    _STATIC_FILE_SHA_CACHE[cache_key] = sha
    return sha


def _extract_base_pois(places: dict[str, Any] | None) -> list[dict[str, Any]]:
    if not isinstance(places, dict):
        return []
    pois = places.get("pois")
    if isinstance(pois, list):
        return [item for item in pois if isinstance(item, dict)]
    return []


def _extract_center(meta: dict[str, Any] | None, places: dict[str, Any] | None) -> tuple[float, float]:
    for src in (meta, places):
        if isinstance(src, dict):
            center = src.get("center")
            if (
                isinstance(center, (list, tuple))
                and len(center) == 2
                and isinstance(center[0], (int, float))
                and isinstance(center[1], (int, float))
            ):
                return float(center[0]), float(center[1])
    return 200.0, 110.0


def _merge_pois_with_overrides(
    base_pois: list[dict[str, Any]],
    overrides: list[dict[str, Any]],
    center: tuple[float, float],
    *,
    include_hidden: bool = False,
    floor: int | None = None,
) -> list[dict[str, Any]]:
    cx, cy = center
    by_poi_id = {ov["poi_id"]: ov for ov in overrides if ov.get("poi_id")}
    seen_ids: set[str] = set()
    merged: list[dict[str, Any]] = []

    for base in base_pois:
        pid = str(base.get("id") or "")
        if pid:
            seen_ids.add(pid)
        ov = by_poi_id.get(pid)
        if ov is None:
            if floor is not None and int(base.get("floor", DEFAULT_FLOOR)) != floor:
                continue
            merged.append(copy.deepcopy(base))
            continue
        if floor is not None and int(ov["floor"]) != floor:
            continue
        if ov["hidden"] and not include_hidden:
            continue
        is_booth = ov["category"] == "booth"
        item = copy.deepcopy(base)
        item["id"] = ov["poi_id"]
        item["override_id"] = ov["id"]
        item["name"] = ov["name"]
        item["shortName"] = ov["short_name"]
        item["short_name"] = ov["short_name"]
        item["category"] = ov["category"]
        item["hallNumber"] = None if is_booth else ov["hall_num"]
        item["boothNumber"] = ov["hall_num"] if is_booth else None
        item["hall_num"] = ov["hall_num"]
        item["floor"] = ov["floor"]
        item["x"] = ov["x"]
        item["y"] = ov["y"]
        item["local"] = [ov["x"], ov["y"]]
        item["abs"] = [round(ov["x"] + cx, 4), round(ov["y"] + cy, 4)]
        item["description"] = ov["description"]
        item["subtitle"] = ov["description"]
        item["partner_id"] = ov["partner_id"]
        item["hidden"] = bool(ov["hidden"])
        item["overridden"] = True
        merged.append(item)

    for ov in overrides:
        pid = ov["poi_id"]
        if pid in seen_ids:
            continue
        if floor is not None and int(ov["floor"]) != floor:
            continue
        if ov["hidden"] and not include_hidden:
            continue
        is_booth = ov["category"] == "booth"
        merged.append({
            "id": pid,
            "override_id": ov["id"],
            "name": ov["name"],
            "shortName": ov["short_name"] or ov["name"],
            "short_name": ov["short_name"],
            "subtitle": ov["description"],
            "description": ov["description"],
            "category": ov["category"],
            "floor": ov["floor"],
            "hallNumber": None if is_booth else ov["hall_num"],
            "boothNumber": ov["hall_num"] if is_booth else None,
            "hall_num": ov["hall_num"],
            "partner_id": ov["partner_id"],
            "x": ov["x"],
            "y": ov["y"],
            "local": [ov["x"], ov["y"]],
            "abs": [round(ov["x"] + cx, 4), round(ov["y"] + cy, 4)],
            "walkable": True,
            "hidden": bool(ov["hidden"]),
            "custom": True,
            "overridden": True,
        })
    return merged


# ---------------------------------------------------------------------------
# Row Serialization & Revision Hashing
# ---------------------------------------------------------------------------

def _serialize_closure(row: sqlite3.Row, *, include_admin_fields: bool) -> dict[str, Any]:
    polygon = _parse_polygon_json_safe(row["polygon_json"])
    item: dict[str, Any] = {
        "id": row["id"],
        "title": row["title"],
        "reason": row["reason"] or "",
        "floor": int(row["floor"]),
        "kind": row["kind"],
        "x": float(row["x"]) if row["x"] is not None else None,
        "y": float(row["y"]) if row["y"] is not None else None,
        "radius_m": float(row["radius_m"]),
        "polygon": polygon,
        "polygon_json": json.dumps(polygon, separators=(",", ":")),
        "active": bool(row["active"]),
        "updated_at": row["updated_at"] or "",
    }
    if include_admin_fields:
        item["created_by"] = row["created_by"] or ""
        item["created_at"] = row["created_at"] or ""
    return item


def _serialize_poi_override(row: sqlite3.Row) -> dict[str, Any]:
    return {
        "id": row["id"],
        "poi_id": row["poi_id"],
        "name": row["name"],
        "short_name": row["short_name"] or "",
        "category": row["category"] or "hall",
        "hall_num": int(row["hall_num"]) if row["hall_num"] is not None else None,
        "floor": int(row["floor"]),
        "x": float(row["x"]),
        "y": float(row["y"]),
        "description": row["description"] or "",
        "partner_id": row["partner_id"] or "",
        "hidden": bool(row["hidden"]),
        "updated_at": row["updated_at"] or "",
    }


def _serialize_masked_zone(row: sqlite3.Row) -> dict[str, Any]:
    polygon = _parse_polygon_json_safe(row["polygon_json"])
    return {
        "id": row["id"],
        "label": row["label"],
        "floor": int(row["floor"]),
        "polygon": polygon,
        "polygon_json": json.dumps(polygon, separators=(",", ":")),
        "active": bool(row["active"]),
        "updated_at": row["updated_at"] or "",
    }


def _compute_revision(
    *,
    floor: int,
    closures: list[dict[str, Any]],
    pois_override: list[dict[str, Any]],
    masked_zones: list[dict[str, Any]],
    meta_sha: str,
    base_places_count: int,
    places_sha: str = "",
    event_map_sha: str = "",
) -> str:
    payload = {
        "floor": floor,
        "closures": closures,
        "pois_override": pois_override,
        "masked_zones": masked_zones,
        "meta_sha": meta_sha,
        "places_sha": places_sha,
        "event_map_sha": event_map_sha,
        "base_places_count": base_places_count,
    }
    canonical = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()


# ---------------------------------------------------------------------------
# Pydantic Request Schemas
# ---------------------------------------------------------------------------

class StrictMapModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class ClosureCreate(StrictMapModel):
    title: str = Field(min_length=1, max_length=200)
    reason: str = Field(default="", max_length=1000)
    floor: int = Field(default=DEFAULT_FLOOR)
    kind: Literal["circle", "polygon"] = "circle"
    x: float | None = None
    y: float | None = None
    radius_m: float = Field(default=4.0)
    polygon: list[Any] | None = None
    polygon_json: str | None = Field(default=None, max_length=POLYGON_JSON_MAX_CHARS)
    active: bool = True

    @field_validator("title")
    @classmethod
    def clean_title(cls, value: str) -> str:
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("title must not be empty")
        return clean

    @field_validator("reason")
    @classmethod
    def clean_reason(cls, value: str) -> str:
        return _sanitize_text(value, 1000)

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int:
        return _validate_floor(value)

    @field_validator("x", "y", mode="before")
    @classmethod
    def check_xy(cls, value: Any) -> float | None:
        if value is None:
            return None
        return _validate_coord(value, "coordinate")

    @field_validator("radius_m", mode="before")
    @classmethod
    def check_radius(cls, value: Any) -> float:
        return _validate_radius(value)

    @model_validator(mode="after")
    def validate_geometry(self) -> "ClosureCreate":
        if self.polygon is not None and self.polygon_json is not None:
            raise ValueError("Specify either polygon or polygon_json, not both")
        parsed_poly: list[list[float]] = []
        if self.polygon is not None:
            parsed_poly = _validate_polygon_points(self.polygon, allow_empty=(self.kind == "circle"))
        elif self.polygon_json is not None:
            parsed_poly = _parse_polygon_json_strict(self.polygon_json, allow_empty=(self.kind == "circle"))

        if self.kind == "circle":
            if self.x is None or self.y is None:
                raise ValueError("Circle closure requires both x and y coordinates")
            self.polygon = []
            self.polygon_json = "[]"
        else:
            if len(parsed_poly) < POLYGON_MIN_VERTICES:
                raise ValueError(f"Polygon closure requires at least {POLYGON_MIN_VERTICES} vertices")
            self.x = None
            self.y = None
            self.polygon = parsed_poly
            self.polygon_json = json.dumps(parsed_poly, separators=(",", ":"))
        return self


class ClosureUpdate(StrictMapModel):
    title: str | None = Field(default=None, min_length=1, max_length=200)
    reason: str | None = Field(default=None, max_length=1000)
    floor: int | None = None
    kind: Literal["circle", "polygon"] | None = None
    x: float | None = None
    y: float | None = None
    radius_m: float | None = None
    polygon: list[Any] | None = None
    polygon_json: str | None = Field(default=None, max_length=POLYGON_JSON_MAX_CHARS)
    active: bool | None = None

    @field_validator("title")
    @classmethod
    def clean_title(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("title must not be empty")
        return clean

    @field_validator("reason")
    @classmethod
    def clean_reason(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _sanitize_text(value, 1000)

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int | None:
        if value is None:
            return None
        return _validate_floor(value)

    @field_validator("x", "y", mode="before")
    @classmethod
    def check_xy(cls, value: Any) -> float | None:
        if value is None:
            return None
        return _validate_coord(value, "coordinate")

    @field_validator("radius_m", mode="before")
    @classmethod
    def check_radius(cls, value: Any) -> float | None:
        if value is None:
            return None
        return _validate_radius(value)

    @model_validator(mode="after")
    def check_polygon_input(self) -> "ClosureUpdate":
        if self.polygon is not None and self.polygon_json is not None:
            raise ValueError("Specify either polygon or polygon_json, not both")
        if self.polygon is not None:
            parsed = _validate_polygon_points(self.polygon, allow_empty=(self.kind != "polygon"))
            self.polygon = parsed
            self.polygon_json = json.dumps(parsed, separators=(",", ":"))
        elif self.polygon_json is not None:
            parsed = _parse_polygon_json_strict(self.polygon_json, allow_empty=(self.kind != "polygon"))
            self.polygon = parsed
            self.polygon_json = json.dumps(parsed, separators=(",", ":"))
        return self


class PoiOverrideCreate(StrictMapModel):
    poi_id: str | None = Field(default=None, max_length=100)
    name: str = Field(min_length=1, max_length=200)
    short_name: str = Field(default="", max_length=120)
    category: str = Field(default="hall", max_length=60)
    hall_num: int | None = None
    floor: int = Field(default=DEFAULT_FLOOR)
    x: float
    y: float
    description: str = Field(default="", max_length=2000)
    partner_id: str = Field(default="", max_length=120)
    hidden: bool = False

    @field_validator("poi_id")
    @classmethod
    def check_poi_id(cls, value: str | None) -> str | None:
        if value is None or value == "":
            return None
        if not _POI_ID_RE.fullmatch(value):
            raise ValueError("poi_id may contain only letters, digits, '_', '-', '.', ':' (1..100 chars)")
        if value.lower().startswith("pov_"):
            raise ValueError("poi_id must not start with reserved prefix 'pov_'")
        return value

    @field_validator("name")
    @classmethod
    def clean_name(cls, value: str) -> str:
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("name must not be empty")
        return clean

    @field_validator("short_name")
    @classmethod
    def clean_short_name(cls, value: str) -> str:
        return _sanitize_text(value, 120)

    @field_validator("category")
    @classmethod
    def clean_category(cls, value: str) -> str:
        low = value.strip().lower()
        if not _CATEGORY_RE.fullmatch(low):
            raise ValueError("category must match [a-z0-9_-]{1,60}")
        return low

    @field_validator("hall_num", mode="before")
    @classmethod
    def check_hall_num(cls, value: Any) -> int | None:
        if value is None:
            return None
        if isinstance(value, bool) or not isinstance(value, int):
            raise ValueError("hall_num must be an integer")
        if value < 0 or value > 9999:
            raise ValueError("hall_num must be between 0 and 9999")
        return value

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int:
        return _validate_floor(value)

    @field_validator("x", "y", mode="before")
    @classmethod
    def check_xy(cls, value: Any) -> float:
        return _validate_coord(value, "coordinate")

    @field_validator("description")
    @classmethod
    def clean_description(cls, value: str) -> str:
        return _sanitize_text(value, 2000)

    @field_validator("partner_id")
    @classmethod
    def clean_partner_id(cls, value: str) -> str:
        clean = value.strip()
        if not clean:
            return ""
        if not _PARTNER_ID_RE.fullmatch(clean):
            raise ValueError("partner_id may contain only letters, digits, '_', '-', '.', ':' (1..120 chars)")
        return clean


class PoiOverrideUpdate(StrictMapModel):
    name: str | None = Field(default=None, min_length=1, max_length=200)
    short_name: str | None = Field(default=None, max_length=120)
    category: str | None = Field(default=None, max_length=60)
    hall_num: int | None = None
    floor: int | None = None
    x: float | None = None
    y: float | None = None
    description: str | None = Field(default=None, max_length=2000)
    partner_id: str | None = Field(default=None, max_length=120)
    hidden: bool | None = None

    @field_validator("name")
    @classmethod
    def clean_name(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("name must not be empty")
        return clean

    @field_validator("short_name")
    @classmethod
    def clean_short_name(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _sanitize_text(value, 120)

    @field_validator("category")
    @classmethod
    def clean_category(cls, value: str | None) -> str | None:
        if value is None:
            return None
        low = value.strip().lower()
        if not _CATEGORY_RE.fullmatch(low):
            raise ValueError("category must match [a-z0-9_-]{1,60}")
        return low

    @field_validator("hall_num", mode="before")
    @classmethod
    def check_hall_num(cls, value: Any) -> int | None:
        if value is None:
            return None
        if isinstance(value, bool) or not isinstance(value, int):
            raise ValueError("hall_num must be an integer")
        if value < 0 or value > 9999:
            raise ValueError("hall_num must be between 0 and 9999")
        return value

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int | None:
        if value is None:
            return None
        return _validate_floor(value)

    @field_validator("x", "y", mode="before")
    @classmethod
    def check_xy(cls, value: Any) -> float | None:
        if value is None:
            return None
        return _validate_coord(value, "coordinate")

    @field_validator("description")
    @classmethod
    def clean_description(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _sanitize_text(value, 2000)

    @field_validator("partner_id")
    @classmethod
    def clean_partner_id(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip()
        if not clean:
            return ""
        if not _PARTNER_ID_RE.fullmatch(clean):
            raise ValueError("partner_id may contain only letters, digits, '_', '-', '.', ':' (1..120 chars)")
        return clean


class MaskedZoneCreate(StrictMapModel):
    label: str = Field(min_length=1, max_length=200)
    floor: int = Field(default=DEFAULT_FLOOR)
    polygon: list[Any] | None = None
    polygon_json: str | None = Field(default=None, max_length=POLYGON_JSON_MAX_CHARS)
    active: bool = True

    @field_validator("label")
    @classmethod
    def clean_label(cls, value: str) -> str:
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("label must not be empty")
        return clean

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int:
        return _validate_floor(value)

    @model_validator(mode="after")
    def validate_polygon(self) -> "MaskedZoneCreate":
        if self.polygon is not None and self.polygon_json is not None:
            raise ValueError("Specify either polygon or polygon_json, not both")
        if self.polygon is not None:
            parsed = _validate_polygon_points(self.polygon, allow_empty=False)
        elif self.polygon_json is not None:
            parsed = _parse_polygon_json_strict(self.polygon_json, allow_empty=False)
        else:
            raise ValueError(f"polygon with at least {POLYGON_MIN_VERTICES} vertices is required")
        self.polygon = parsed
        self.polygon_json = json.dumps(parsed, separators=(",", ":"))
        return self


class MaskedZoneUpdate(StrictMapModel):
    label: str | None = Field(default=None, min_length=1, max_length=200)
    floor: int | None = None
    polygon: list[Any] | None = None
    polygon_json: str | None = Field(default=None, max_length=POLYGON_JSON_MAX_CHARS)
    active: bool | None = None

    @field_validator("label")
    @classmethod
    def clean_label(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = _sanitize_text(value, 200)
        if not clean:
            raise ValueError("label must not be empty")
        return clean

    @field_validator("floor", mode="before")
    @classmethod
    def check_floor(cls, value: Any) -> int | None:
        if value is None:
            return None
        return _validate_floor(value)

    @model_validator(mode="after")
    def validate_polygon(self) -> "MaskedZoneUpdate":
        if self.polygon is not None and self.polygon_json is not None:
            raise ValueError("Specify either polygon or polygon_json, not both")
        if self.polygon is not None:
            parsed = _validate_polygon_points(self.polygon, allow_empty=False)
            self.polygon = parsed
            self.polygon_json = json.dumps(parsed, separators=(",", ":"))
        elif self.polygon_json is not None:
            parsed = _parse_polygon_json_strict(self.polygon_json, allow_empty=False)
            self.polygon = parsed
            self.polygon_json = json.dumps(parsed, separators=(",", ":"))
        return self


# ---------------------------------------------------------------------------
# Router Factory
# ---------------------------------------------------------------------------

def create_map_admin_router(
    get_db_conn: Callable | None = None,
    require_admin_role: Callable | None = None,
    log_audit_fn: Callable | None = None,
    static_map_dir: str | Path | None = None,
) -> APIRouter:
    """Build the FastAPI router for public mobile map sync and admin map editing."""
    map_router = APIRouter(tags=["map"], route_class=_StrictJSONRoute)
    resolved_static_dir = Path(static_map_dir) if static_map_dir is not None else None

    dep_admin_read = _build_role_dependency(require_admin_role, get_db_conn, ("admin", "organizer", "viewer"))
    dep_admin_write = _build_role_dependency(require_admin_role, get_db_conn, ("admin", "organizer"))
    dep_admin_only = _build_role_dependency(require_admin_role, get_db_conn, ("admin",))

    def _query_public_bundle(floor: int | None) -> tuple[dict[str, Any], dict[str, Any] | None, dict[str, Any] | None, list[dict[str, Any]]]:
        meta, meta_sha = _load_static_json(resolved_static_dir, MAP_META_FILENAME)
        places, places_sha = _load_static_json(resolved_static_dir, MAP_PLACES_FILENAME)
        event_map, event_map_sha = _load_static_json(resolved_static_dir, MAP_EVENT_FILENAME)
        response_floor = floor if floor is not None else DEFAULT_FLOOR
        all_base_pois = _extract_base_pois(places)
        base_pois_on_floor = [p for p in all_base_pois if int(p.get("floor", DEFAULT_FLOOR)) == response_floor]
        base_by_id_on_floor = {str(p.get("id") or ""): p for p in base_pois_on_floor if p.get("id")}

        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            closure_rows = conn.execute(
                "SELECT * FROM map_closures WHERE active=1 AND floor=? ORDER BY created_at ASC, id ASC",
                (response_floor,),
            ).fetchall()
            poi_rows = conn.execute(
                "SELECT * FROM map_pois_override ORDER BY poi_id ASC, id ASC"
            ).fetchall()
            zone_rows = conn.execute(
                "SELECT * FROM map_masked_zones WHERE active=1 AND floor=? ORDER BY id ASC",
                (response_floor,),
            ).fetchall()

        closures = [_serialize_closure(r, include_admin_fields=False) for r in closure_rows]
        # Never leak hidden custom (non-base) POIs into public config; keep hidden overrides
        # for base POIs on this floor (and emit a non-secret hide tombstone if a base POI from
        # this floor was moved to another floor, preventing cross-floor duplication & hidden bypass).
        pois_override: list[dict[str, Any]] = []
        for row in poi_rows:
            ov = _serialize_poi_override(row)
            pid = ov["poi_id"]
            if ov["floor"] == response_floor:
                if ov["hidden"] and pid not in base_by_id_on_floor:
                    continue
                pois_override.append(ov)
            elif pid in base_by_id_on_floor:
                base_p = base_by_id_on_floor[pid]
                local_xy = base_p.get("local")
                bx = float(local_xy[0]) if isinstance(local_xy, (list, tuple)) and len(local_xy) >= 2 else 0.0
                by = float(local_xy[1]) if isinstance(local_xy, (list, tuple)) and len(local_xy) >= 2 else 0.0
                base_num = base_p.get("hallNumber")
                if not isinstance(base_num, int) or isinstance(base_num, bool):
                    base_num = base_p.get("boothNumber")
                if not isinstance(base_num, int) or isinstance(base_num, bool):
                    base_num = None
                pois_override.append({
                    "id": ov["id"],
                    "poi_id": pid,
                    "name": str(base_p.get("name") or pid),
                    "short_name": str(base_p.get("shortName") or ""),
                    "category": str(base_p.get("category") or "hall"),
                    "hall_num": base_num,
                    "floor": response_floor,
                    "x": round(bx, 4),
                    "y": round(by, 4),
                    "description": "",
                    "partner_id": "",
                    "hidden": True,
                    "updated_at": ov["updated_at"],
                })

        masked_zones = [_serialize_masked_zone(r) for r in zone_rows]
        base_places_count = len(base_pois_on_floor)

        revision = _compute_revision(
            floor=response_floor,
            closures=closures,
            pois_override=pois_override,
            masked_zones=masked_zones,
            meta_sha=meta_sha,
            places_sha=places_sha,
            event_map_sha=event_map_sha,
            base_places_count=base_places_count,
        )
        cfg = {
            "revision": revision,
            "floor": response_floor,
            "closures": closures,
            "pois_override": pois_override,
            "masked_zones": masked_zones,
            "meta": meta,
            "base_places_count": base_places_count,
        }
        return cfg, places, event_map, all_base_pois

    def _query_public_config(floor: int | None) -> dict[str, Any]:
        cfg, _, _, _ = _query_public_bundle(floor)
        return cfg

    # --- Public Mobile Sync Endpoints (Read-only, zero PII) ---

    @map_router.get("/api/v1/map/config")
    @map_router.get("/api/map/config")
    def get_public_map_config(
        request: Request,
        response: Response,
        floor: int | None = Query(default=None, ge=1, le=10),
    ):
        payload = _query_public_config(floor)
        revision = payload["revision"]
        etag = f'"{revision}"'
        if _etag_matches(request.headers.get("if-none-match") or "", revision):
            return Response(status_code=304, headers={"ETag": etag, "Cache-Control": "public, max-age=15"})
        response.headers["ETag"] = etag
        response.headers["Cache-Control"] = "public, max-age=15"
        return payload

    @map_router.get("/api/v1/map/base")
    def get_public_map_base(
        request: Request,
        response: Response,
        floor: int | None = Query(default=None, ge=1, le=10),
    ):
        cfg, places, event_map, all_base_pois = _query_public_bundle(floor)
        revision = cfg["revision"]
        etag = f'"{revision}"'
        if _etag_matches(request.headers.get("if-none-match") or "", revision):
            return Response(status_code=304, headers={"ETag": etag, "Cache-Control": "public, max-age=30"})
        center = _extract_center(cfg["meta"], places)
        merged_pois = _merge_pois_with_overrides(
            all_base_pois,
            cfg["pois_override"],
            center,
            include_hidden=False,
            floor=cfg["floor"],
        )
        merged_places: dict[str, Any] | None = None
        if places is not None:
            merged_places = copy.deepcopy(places)
            merged_places["pois"] = merged_pois

        response.headers["ETag"] = etag
        response.headers["Cache-Control"] = "public, max-age=30"
        return {
            "revision": cfg["revision"],
            "floor": cfg["floor"],
            "meta": cfg["meta"],
            "places": merged_places,
            "event_map": event_map,
            "pois": merged_pois,
            "closures": cfg["closures"],
            "pois_override": cfg["pois_override"],
            "masked_zones": cfg["masked_zones"],
            "base_places_count": cfg["base_places_count"],
        }

    @map_router.get("/api/v1/map/image")
    def get_public_map_image(request: Request) -> Response:
        img_path = _resolve_static_file(
            resolved_static_dir,
            MAP_IMAGE_FILENAME,
            include_build_fallback=(resolved_static_dir is None),
        )
        if img_path is None:
            raise HTTPException(status_code=404, detail="Map image not found")
        file_sha = _load_static_file_sha(img_path)
        etag = f'"{file_sha}"'
        headers = {"ETag": etag, "Cache-Control": "public, max-age=300"}
        if _etag_matches(request.headers.get("if-none-match") or "", file_sha):
            return Response(status_code=304, headers=headers)
        return FileResponse(
            path=img_path,
            media_type="image/png",
            headers=headers,
        )

    @map_router.get("/api/v1/map/binary/floor2.bin")
    @map_router.get("/api/map/binary/floor2.bin")
    def get_public_map_binary_floor2(request: Request) -> Response:
        bin_path = _resolve_static_file(
            resolved_static_dir,
            MAP_FLOOR2_BIN_FILENAME,
            include_build_fallback=(resolved_static_dir is None),
        )
        if bin_path is None:
            raise HTTPException(status_code=404, detail="Map binary not found")
        file_sha = _load_static_file_sha(bin_path)
        etag = f'"{file_sha}"'
        headers = {"ETag": etag, "Cache-Control": "public, max-age=300"}
        if _etag_matches(request.headers.get("if-none-match") or "", file_sha):
            return Response(status_code=304, headers=headers)
        return FileResponse(
            path=bin_path,
            media_type="application/octet-stream",
            headers=headers,
        )

    # --- Admin / Organizer Map State & Editing Endpoints ---

    @map_router.get("/api/v1/admin/map/state")
    @map_router.get("/admin/api/map/state")
    def get_admin_map_state(
        user: dict[str, Any] = Depends(dep_admin_read),
    ) -> dict[str, Any]:
        public_cfg, places, event_map, base_pois = _query_public_bundle(DEFAULT_FLOOR)
        meta = public_cfg["meta"]
        center = _extract_center(meta, places)

        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            closure_rows = conn.execute(
                "SELECT * FROM map_closures ORDER BY created_at DESC, id ASC"
            ).fetchall()
            poi_rows = conn.execute(
                "SELECT * FROM map_pois_override ORDER BY poi_id ASC, id ASC"
            ).fetchall()
            zone_rows = conn.execute(
                "SELECT * FROM map_masked_zones ORDER BY updated_at DESC, id ASC"
            ).fetchall()

        all_closures = [_serialize_closure(r, include_admin_fields=True) for r in closure_rows]
        active_closures_count = sum(1 for r in closure_rows if r["active"])
        pois_override = [_serialize_poi_override(r) for r in poi_rows]
        all_zones = [_serialize_masked_zone(r) for r in zone_rows]
        active_zones_count = sum(1 for r in zone_rows if r["active"])
        merged_places = _merge_pois_with_overrides(
            base_pois,
            pois_override,
            center,
            include_hidden=True,
        )
        revision = public_cfg["revision"]
        has_image = (
            _resolve_static_file(
                resolved_static_dir,
                MAP_IMAGE_FILENAME,
                include_build_fallback=(resolved_static_dir is None),
            )
            is not None
        )
        has_binary = (
            _resolve_static_file(
                resolved_static_dir,
                MAP_FLOOR2_BIN_FILENAME,
                include_build_fallback=(resolved_static_dir is None),
            )
            is not None
        )
        return {
            "revision": revision,
            "floor": DEFAULT_FLOOR,
            "meta": meta,
            "event_map": event_map,
            "base_places": base_pois,
            "merged_places": merged_places,
            "pois_override": pois_override,
            "closures": all_closures,
            "masked_zones": all_zones,
            "has_image": has_image,
            "has_binary": has_binary,
            "counts": {
                "base_places": len(base_pois),
                "pois_override": len(pois_override),
                "closures_total": len(all_closures),
                "closures_active": active_closures_count,
                "masked_zones_total": len(all_zones),
                "masked_zones_active": active_zones_count,
            },
        }

    # --- Closures CRUD ---

    @map_router.post("/api/v1/admin/map/closures", status_code=201)
    @map_router.post("/admin/api/map/closures", status_code=201)
    def create_closure(
        data: ClosureCreate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        closure_id = "cls_" + secrets.token_hex(8)
        now = _utcnow_iso()
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            conn.execute(
                "INSERT INTO map_closures("
                "id,title,reason,floor,kind,x,y,radius_m,polygon_json,active,created_by,created_at,updated_at"
                ") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (
                    closure_id,
                    data.title,
                    data.reason,
                    data.floor,
                    data.kind,
                    data.x,
                    data.y,
                    data.radius_m,
                    data.polygon_json or "[]",
                    int(data.active),
                    user["id"],
                    now,
                    now,
                ),
            )
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.closure.create",
                "map_closure",
                closure_id,
                request,
                details={
                    "title": data.title,
                    "kind": data.kind,
                    "floor": data.floor,
                    "active": data.active,
                },
            )
            row = conn.execute("SELECT * FROM map_closures WHERE id=?", (closure_id,)).fetchone()
        return _serialize_closure(row, include_admin_fields=True)

    @map_router.patch("/api/v1/admin/map/closures/{closure_id}")
    @map_router.patch("/admin/api/map/closures/{closure_id}")
    def update_closure(
        closure_id: str,
        data: ClosureUpdate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        fields = data.model_fields_set
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute("SELECT * FROM map_closures WHERE id=?", (closure_id,)).fetchone()
            if not existing:
                raise HTTPException(status_code=404, detail="Closure not found")

            title = data.title if "title" in fields and data.title is not None else existing["title"]
            reason = data.reason if "reason" in fields and data.reason is not None else existing["reason"]
            floor = data.floor if "floor" in fields and data.floor is not None else int(existing["floor"])
            kind = data.kind if "kind" in fields and data.kind is not None else existing["kind"]
            x = data.x if "x" in fields else existing["x"]
            y = data.y if "y" in fields else existing["y"]
            radius_m = data.radius_m if "radius_m" in fields and data.radius_m is not None else float(existing["radius_m"])
            active = int(data.active) if "active" in fields and data.active is not None else int(existing["active"])

            if "polygon" in fields or "polygon_json" in fields:
                poly_points = data.polygon if data.polygon is not None else []
            else:
                poly_points = _parse_polygon_json_safe(existing["polygon_json"])

            if kind == "circle":
                if x is None or y is None:
                    raise HTTPException(status_code=422, detail="Circle closure requires both x and y coordinates")
                poly_json = "[]"
            else:
                if len(poly_points) < POLYGON_MIN_VERTICES:
                    raise HTTPException(
                        status_code=422,
                        detail=f"Polygon closure requires at least {POLYGON_MIN_VERTICES} vertices",
                    )
                x = None
                y = None
                poly_json = json.dumps(poly_points, separators=(",", ":"))

            now = _utcnow_iso()
            conn.execute(
                "UPDATE map_closures SET title=?,reason=?,floor=?,kind=?,x=?,y=?,radius_m=?,polygon_json=?,active=?,updated_at=? "
                "WHERE id=?",
                (title, reason, floor, kind, x, y, radius_m, poly_json, active, now, closure_id),
            )
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.closure.update",
                "map_closure",
                closure_id,
                request,
                details={
                    "title": title,
                    "kind": kind,
                    "floor": floor,
                    "active": bool(active),
                    "changed_fields": sorted(fields),
                },
            )
            row = conn.execute("SELECT * FROM map_closures WHERE id=?", (closure_id,)).fetchone()
        return _serialize_closure(row, include_admin_fields=True)

    @map_router.delete("/api/v1/admin/map/closures/{closure_id}")
    @map_router.delete("/admin/api/map/closures/{closure_id}")
    def delete_closure(
        closure_id: str,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute("SELECT id, title FROM map_closures WHERE id=?", (closure_id,)).fetchone()
            if not existing:
                raise HTTPException(status_code=404, detail="Closure not found")
            conn.execute("DELETE FROM map_closures WHERE id=?", (closure_id,))
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.closure.delete",
                "map_closure",
                closure_id,
                request,
                details={"title": existing["title"]},
            )
        return {"ok": True, "id": closure_id}

    # --- POIs Override CRUD ---

    @map_router.post("/api/v1/admin/map/pois", status_code=201)
    @map_router.post("/admin/api/map/pois", status_code=201)
    def create_poi_override(
        data: PoiOverrideCreate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        row_id = "pov_" + secrets.token_hex(8)
        poi_id = data.poi_id or ("poi_" + secrets.token_hex(6))
        now = _utcnow_iso()
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            duplicate = conn.execute(
                "SELECT id FROM map_pois_override WHERE poi_id=? OR id=?",
                (poi_id, poi_id),
            ).fetchone()
            if duplicate:
                raise HTTPException(status_code=409, detail="POI override already exists for this poi_id")
            conn.execute(
                "INSERT INTO map_pois_override("
                "id,poi_id,name,short_name,category,hall_num,floor,x,y,description,partner_id,hidden,updated_at"
                ") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (
                    row_id,
                    poi_id,
                    data.name,
                    data.short_name,
                    data.category,
                    data.hall_num,
                    data.floor,
                    data.x,
                    data.y,
                    data.description,
                    data.partner_id,
                    int(data.hidden),
                    now,
                ),
            )
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.poi.create",
                "map_poi",
                row_id,
                request,
                details={
                    "poi_id": poi_id,
                    "name": data.name,
                    "category": data.category,
                    "floor": data.floor,
                    "hidden": data.hidden,
                },
            )
            row = conn.execute("SELECT * FROM map_pois_override WHERE id=?", (row_id,)).fetchone()
        return _serialize_poi_override(row)

    @map_router.patch("/api/v1/admin/map/pois/{poi_ref}")
    @map_router.patch("/admin/api/map/pois/{poi_ref}")
    def update_poi_override(
        poi_ref: str,
        data: PoiOverrideUpdate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        fields = data.model_fields_set
        now = _utcnow_iso()
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute(
                "SELECT * FROM map_pois_override WHERE id=? OR poi_id=? "
                "ORDER BY CASE WHEN id=? THEN 0 ELSE 1 END LIMIT 1",
                (poi_ref, poi_ref, poi_ref),
            ).fetchone()

            if existing is not None:
                row_id = existing["id"]
                poi_id = existing["poi_id"]
                name = data.name if "name" in fields and data.name is not None else existing["name"]
                short_name = data.short_name if "short_name" in fields and data.short_name is not None else existing["short_name"]
                category = data.category if "category" in fields and data.category is not None else existing["category"]
                hall_num = data.hall_num if "hall_num" in fields else existing["hall_num"]
                floor = data.floor if "floor" in fields and data.floor is not None else int(existing["floor"])
                x = data.x if "x" in fields and data.x is not None else float(existing["x"])
                y = data.y if "y" in fields and data.y is not None else float(existing["y"])
                description = data.description if "description" in fields and data.description is not None else existing["description"]
                partner_id = data.partner_id if "partner_id" in fields and data.partner_id is not None else existing["partner_id"]
                hidden = int(data.hidden) if "hidden" in fields and data.hidden is not None else int(existing["hidden"])

                conn.execute(
                    "UPDATE map_pois_override SET name=?,short_name=?,category=?,hall_num=?,floor=?,x=?,y=?,"
                    "description=?,partner_id=?,hidden=?,updated_at=? WHERE id=?",
                    (name, short_name, category, hall_num, floor, x, y, description, partner_id, hidden, now, row_id),
                )
            else:
                # Allow direct PATCH on a base POI id from places.json by materializing its override row.
                places, _ = _load_static_json(resolved_static_dir, MAP_PLACES_FILENAME)
                base_match = next(
                    (p for p in _extract_base_pois(places) if str(p.get("id") or "") == poi_ref),
                    None,
                )
                if base_match is None:
                    raise HTTPException(status_code=404, detail="POI override not found")
                local_xy = base_match.get("local")
                base_x = float(local_xy[0]) if isinstance(local_xy, (list, tuple)) and len(local_xy) >= 2 else 0.0
                base_y = float(local_xy[1]) if isinstance(local_xy, (list, tuple)) and len(local_xy) >= 2 else 0.0
                base_cat = str(base_match.get("category") or "hall").strip().lower()
                if not _CATEGORY_RE.fullmatch(base_cat):
                    base_cat = "hall"
                base_hall = base_match.get("hallNumber")
                if not isinstance(base_hall, int) or isinstance(base_hall, bool):
                    base_hall = base_match.get("boothNumber")
                if not isinstance(base_hall, int) or isinstance(base_hall, bool):
                    base_hall = None
                base_floor = base_match.get("floor")
                if not isinstance(base_floor, int) or isinstance(base_floor, bool) or not (1 <= base_floor <= 10):
                    base_floor = DEFAULT_FLOOR

                row_id = "pov_" + secrets.token_hex(8)
                poi_id = poi_ref
                name = data.name if "name" in fields and data.name is not None else _sanitize_text(str(base_match.get("name") or poi_ref), 200)
                short_name = data.short_name if "short_name" in fields and data.short_name is not None else _sanitize_text(str(base_match.get("shortName") or ""), 120)
                category = data.category if "category" in fields and data.category is not None else base_cat
                hall_num = data.hall_num if "hall_num" in fields else base_hall
                floor = data.floor if "floor" in fields and data.floor is not None else base_floor
                x = data.x if "x" in fields and data.x is not None else _validate_coord(base_x, "x")
                y = data.y if "y" in fields and data.y is not None else _validate_coord(base_y, "y")
                description = data.description if "description" in fields and data.description is not None else _sanitize_text(str(base_match.get("subtitle") or ""), 2000)
                partner_id = data.partner_id if "partner_id" in fields and data.partner_id is not None else ""
                hidden = int(data.hidden) if "hidden" in fields and data.hidden is not None else 0

                conn.execute(
                    "INSERT INTO map_pois_override("
                    "id,poi_id,name,short_name,category,hall_num,floor,x,y,description,partner_id,hidden,updated_at"
                    ") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    (row_id, poi_id, name, short_name, category, hall_num, floor, x, y, description, partner_id, hidden, now),
                )

            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.poi.update",
                "map_poi",
                row_id,
                request,
                details={
                    "poi_id": poi_id,
                    "name": name,
                    "hidden": bool(hidden),
                    "changed_fields": sorted(fields),
                },
            )
            row = conn.execute("SELECT * FROM map_pois_override WHERE id=?", (row_id,)).fetchone()
        return _serialize_poi_override(row)

    @map_router.delete("/api/v1/admin/map/pois/{poi_ref}")
    @map_router.delete("/admin/api/map/pois/{poi_ref}")
    def delete_poi_override(
        poi_ref: str,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute(
                "SELECT id, poi_id, name FROM map_pois_override WHERE id=? OR poi_id=? "
                "ORDER BY CASE WHEN id=? THEN 0 ELSE 1 END LIMIT 1",
                (poi_ref, poi_ref, poi_ref),
            ).fetchone()
            if not existing:
                raise HTTPException(status_code=404, detail="POI override not found")
            conn.execute("DELETE FROM map_pois_override WHERE id=?", (existing["id"],))
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.poi.delete",
                "map_poi",
                existing["id"],
                request,
                details={"poi_id": existing["poi_id"], "name": existing["name"]},
            )
        return {"ok": True, "id": existing["id"], "poi_id": existing["poi_id"]}

    # --- Masked Zones CRUD ---

    @map_router.post("/api/v1/admin/map/zones", status_code=201)
    @map_router.post("/admin/api/map/zones", status_code=201)
    def create_masked_zone(
        data: MaskedZoneCreate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        zone_id = "mzn_" + secrets.token_hex(8)
        now = _utcnow_iso()
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            conn.execute(
                "INSERT INTO map_masked_zones(id,label,floor,polygon_json,active,updated_at) "
                "VALUES(?,?,?,?,?,?)",
                (
                    zone_id,
                    data.label,
                    data.floor,
                    data.polygon_json,
                    int(data.active),
                    now,
                ),
            )
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.zone.create",
                "map_masked_zone",
                zone_id,
                request,
                details={
                    "label": data.label,
                    "floor": data.floor,
                    "vertices": len(data.polygon or []),
                    "active": data.active,
                },
            )
            row = conn.execute("SELECT * FROM map_masked_zones WHERE id=?", (zone_id,)).fetchone()
        return _serialize_masked_zone(row)

    @map_router.patch("/api/v1/admin/map/zones/{zone_id}")
    @map_router.patch("/admin/api/map/zones/{zone_id}")
    def update_masked_zone(
        zone_id: str,
        data: MaskedZoneUpdate,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        fields = data.model_fields_set
        now = _utcnow_iso()
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute("SELECT * FROM map_masked_zones WHERE id=?", (zone_id,)).fetchone()
            if not existing:
                raise HTTPException(status_code=404, detail="Masked zone not found")

            label = data.label if "label" in fields and data.label is not None else existing["label"]
            floor = data.floor if "floor" in fields and data.floor is not None else int(existing["floor"])
            active = int(data.active) if "active" in fields and data.active is not None else int(existing["active"])
            if "polygon" in fields or "polygon_json" in fields:
                poly_json = data.polygon_json
                vertices = len(data.polygon or [])
            else:
                poly_json = existing["polygon_json"]
                vertices = len(_parse_polygon_json_safe(poly_json))

            if not poly_json or vertices < POLYGON_MIN_VERTICES:
                raise HTTPException(
                    status_code=422,
                    detail=f"Masked zone requires at least {POLYGON_MIN_VERTICES} polygon vertices",
                )

            conn.execute(
                "UPDATE map_masked_zones SET label=?,floor=?,polygon_json=?,active=?,updated_at=? WHERE id=?",
                (label, floor, poly_json, active, now, zone_id),
            )
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.zone.update",
                "map_masked_zone",
                zone_id,
                request,
                details={
                    "label": label,
                    "floor": floor,
                    "vertices": vertices,
                    "active": bool(active),
                    "changed_fields": sorted(fields),
                },
            )
            row = conn.execute("SELECT * FROM map_masked_zones WHERE id=?", (zone_id,)).fetchone()
        return _serialize_masked_zone(row)

    @map_router.delete("/api/v1/admin/map/zones/{zone_id}")
    @map_router.delete("/admin/api/map/zones/{zone_id}")
    def delete_masked_zone(
        zone_id: str,
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_write),
    ) -> dict[str, Any]:
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            existing = conn.execute("SELECT id, label FROM map_masked_zones WHERE id=?", (zone_id,)).fetchone()
            if not existing:
                raise HTTPException(status_code=404, detail="Masked zone not found")
            conn.execute("DELETE FROM map_masked_zones WHERE id=?", (zone_id,))
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.zone.delete",
                "map_masked_zone",
                zone_id,
                request,
                details={"label": existing["label"]},
            )
        return {"ok": True, "id": zone_id}

    # --- Admin-Only Full Blueprint Reset ---

    @map_router.post("/api/v1/admin/map/reset")
    @map_router.post("/admin/api/map/reset")
    def reset_map_state(
        request: Request,
        user: dict[str, Any] = Depends(dep_admin_only),
    ) -> dict[str, Any]:
        with _db_session(get_db_conn) as conn:
            _ensure_tables(conn)
            if not conn.in_transaction:
                conn.execute("BEGIN IMMEDIATE")
            closures_deleted = conn.execute("DELETE FROM map_closures").rowcount
            pois_deleted = conn.execute("DELETE FROM map_pois_override").rowcount
            zones_deleted = conn.execute("DELETE FROM map_masked_zones").rowcount
            _write_audit(
                log_audit_fn,
                conn,
                user,
                "map.reset",
                "map",
                "all",
                request,
                details={
                    "closures_deleted": closures_deleted,
                    "pois_deleted": pois_deleted,
                    "zones_deleted": zones_deleted,
                },
            )
        return {
            "ok": True,
            "cleared": {
                "closures": closures_deleted,
                "pois_override": pois_deleted,
                "masked_zones": zones_deleted,
            },
        }

    return map_router


# Default module-level router for optional zero-config mounting via OPTIONAL_ROUTERS.
router = create_map_admin_router()
