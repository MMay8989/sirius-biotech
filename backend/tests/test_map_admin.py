"""Comprehensive unit & integration tests for backend/map_admin_router.py."""
from __future__ import annotations

import hashlib
import importlib.util
import json
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from pathlib import Path

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from map_admin_router import (  # noqa: E402
    create_map_admin_router,
    init_map_admin_tables,
)

# Minimal valid 1x1 PNG bytes for image endpoint tests
PNG_1X1 = (
    b"\x89PNG\r\n\x1a\n"
    b"\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00\x1f\x15\xc4\x89"
    b"\x00\x00\x00\rIDATx\x9cc\xf8\xcf\xc0\xf0\x1f\x00\x05\x00\x01\xff\x89\x99=\x1d"
    b"\x00\x00\x00\x00IEND\xaeB`\x82"
)

SAMPLE_META = {
    "title": "Сириус БИОТЕХ 2027 · НТУ «Сириус», 2 этаж",
    "center": [200, 110],
    "grid": {"x0": -150, "y1": 480, "res": 0.3, "cols": 2334, "rows": 2467},
    "floors": [{"n": 2, "elev": 5.25, "name": "2 этаж"}],
    "_internal_debug_note": "must_be_stripped",
}

SAMPLE_PLACES = {
    "title": "Сириус БИОТЕХ 2027 · НТУ «Сириус», 2 этаж",
    "center": [200, 110],
    "floors": [{"n": 2, "elev": 5.25, "name": "2 этаж"}],
    "pois": [
        {
            "id": "hall_1",
            "name": "1. Зал «Мишень»",
            "shortName": "Зал «Мишень»",
            "subtitle": "",
            "category": "hall",
            "floor": 2,
            "roomId": 1245,
            "hallNumber": 1,
            "boothNumber": None,
            "local": [-132.65, 140.95],
            "abs": [67.35, 250.95],
            "walkable": True,
        },
        {
            "id": "booth_9",
            "name": "Стенд 9 · ТД ХИММЕД",
            "shortName": "ТД ХИММЕД",
            "subtitle": "Выставочный стенд № 9",
            "category": "booth",
            "floor": 2,
            "roomId": 1108,
            "hallNumber": None,
            "boothNumber": 9,
            "local": [-71.45, 93.25],
            "abs": [128.55, 203.25],
            "walkable": True,
        },
    ],
}

SAMPLE_EVENT_MAP = {
    "schemaVersion": "1.0",
    "event": "Сириус БИОТЕХ 2027",
    "floor": 2,
    "halls": [{"id": "hall_1", "name": "1. Зал «Мишень»"}],
    "booths": [{"id": "booth_9", "boothNumber": 9, "name": "ТД ХИММЕД"}],
    "_private": "strip_me",
}


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_map_fixtures(map_dir: Path, *, include_image: bool = True) -> None:
    map_dir.mkdir(parents=True, exist_ok=True)
    (map_dir / "meta.json").write_text(json.dumps(SAMPLE_META, ensure_ascii=False), encoding="utf-8")
    (map_dir / "places.json").write_text(json.dumps(SAMPLE_PLACES, ensure_ascii=False), encoding="utf-8")
    (map_dir / "event-map.json").write_text(json.dumps(SAMPLE_EVENT_MAP, ensure_ascii=False), encoding="utf-8")
    if include_image:
        (map_dir / "biotech-floor2-fused.png").write_bytes(PNG_1X1)


def _create_base_auth_schema(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        CREATE TABLE people (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            role TEXT NOT NULL,
            bio TEXT NOT NULL DEFAULT '',
            company TEXT NOT NULL DEFAULT '',
            position TEXT NOT NULL DEFAULT '',
            avatar_url TEXT NOT NULL DEFAULT '',
            active INTEGER NOT NULL DEFAULT 1,
            deleted INTEGER NOT NULL DEFAULT 0
        );
        CREATE TABLE tokens (
            hash TEXT PRIMARY KEY,
            person_id TEXT REFERENCES people(id),
            expires REAL,
            kind TEXT,
            csrf TEXT,
            created REAL,
            last_seen REAL,
            last_activity_at REAL
        );
        CREATE TABLE admin_audit_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            created_at TEXT NOT NULL,
            actor_id TEXT NOT NULL,
            actor_role TEXT NOT NULL,
            action TEXT NOT NULL,
            target_type TEXT NOT NULL,
            target_id TEXT NOT NULL,
            ip TEXT NOT NULL DEFAULT '',
            details_json TEXT NOT NULL DEFAULT '{}'
        );
        CREATE TRIGGER admin_audit_log_no_update BEFORE UPDATE ON admin_audit_log
            BEGIN SELECT RAISE(ABORT, 'admin_audit_log is append-only'); END;
        CREATE TRIGGER admin_audit_log_no_delete BEFORE DELETE ON admin_audit_log
            BEGIN SELECT RAISE(ABORT, 'admin_audit_log is append-only'); END;
        """
    )


@pytest.fixture
def env(tmp_path):
    """Isolated SQLite DB + static map directory + FastAPI TestClient."""
    db_path = tmp_path / "map_admin_test.sqlite3"
    map_dir = tmp_path / "static_map"
    _write_map_fixtures(map_dir)

    @contextmanager
    def test_db():
        conn = sqlite3.connect(str(db_path), timeout=15)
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

    with test_db() as conn:
        _create_base_auth_schema(conn)
        init_map_admin_tables(conn)

    audit_calls: list[dict] = []

    def record_audit(conn, actor_id, actor_role, action, target_type, target_id, request=None, details=None):
        ip = request.client.host if (request and request.client) else ""
        if request is not None:
            request.state.audit_logged = True
        conn.execute(
            "INSERT INTO admin_audit_log(created_at,actor_id,actor_role,action,target_type,target_id,ip,details_json) "
            "VALUES(datetime('now'),?,?,?,?,?,?,?)",
            (actor_id, actor_role, action, target_type, target_id, ip, json.dumps(details or {}, ensure_ascii=False)),
        )
        audit_calls.append(
            {
                "actor_id": actor_id,
                "actor_role": actor_role,
                "action": action,
                "target_type": target_type,
                "target_id": target_id,
                "details": details or {},
            }
        )

    router = create_map_admin_router(
        get_db_conn=test_db,
        require_admin_role=None,
        log_audit_fn=record_audit,
        static_map_dir=map_dir,
    )
    app = FastAPI(title="Map Admin Test App")
    app.include_router(router)

    def seed_session(uid: str, name: str, role: str) -> dict:
        web_token = secrets.token_urlsafe(32)
        api_token = secrets.token_urlsafe(32)
        csrf = secrets.token_urlsafe(32)
        now = time.time()
        with test_db() as conn:
            conn.execute(
                "INSERT INTO people(id, name, role, active, deleted) VALUES(?, ?, ?, 1, 0)",
                (uid, name, role),
            )
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf, created, last_seen, last_activity_at) "
                "VALUES(?, ?, ?, 'web', ?, ?, ?, ?)",
                (_sha256(web_token), uid, now + 3600, _sha256(csrf), now, now, now),
            )
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf, created, last_seen, last_activity_at) "
                "VALUES(?, ?, ?, 'api', '', ?, ?, ?)",
                (_sha256(api_token), uid, now + 3600, now, now, now),
            )
        return {
            "id": uid,
            "role": role,
            "cookie_only": {"Cookie": f"sbs_admin={web_token}"},
            "web_headers": {"Cookie": f"sbs_admin={web_token}", "X-CSRF-Token": csrf},
            "bearer_headers": {"Authorization": f"Bearer {api_token}"},
        }

    admin_user = seed_session("admin", "Main Admin", "admin")
    organizer_user = seed_session("org_1", "Event Organizer", "organizer")
    viewer_user = seed_session("admin_viewer", "Read-Only Viewer", "viewer")
    attendee_user = seed_session("att_1", "Regular Attendee", "attendee")

    with TestClient(app) as client:
        yield {
            "client": client,
            "db": test_db,
            "map_dir": map_dir,
            "audit_calls": audit_calls,
            "admin": admin_user,
            "organizer": organizer_user,
            "viewer": viewer_user,
            "attendee": attendee_user,
        }


def _audit_rows(db_fn) -> list[dict]:
    with db_fn() as conn:
        rows = conn.execute("SELECT * FROM admin_audit_log ORDER BY id ASC").fetchall()
    return [dict(r) for r in rows]


# ---------------------------------------------------------------------------
# 1. Schema Initialization
# ---------------------------------------------------------------------------

def test_init_map_admin_tables_creates_expected_schema(tmp_path):
    db_path = tmp_path / "schema_only.sqlite3"
    conn = sqlite3.connect(str(db_path))
    try:
        init_map_admin_tables(conn)
        # Idempotent second call
        init_map_admin_tables(conn)

        tables = {
            r[0]
            for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()
        }
        assert {"map_closures", "map_pois_override", "map_masked_zones"}.issubset(tables)

        closure_cols = {r[1] for r in conn.execute("PRAGMA table_info(map_closures)").fetchall()}
        assert closure_cols == {
            "id", "title", "reason", "floor", "kind", "x", "y",
            "radius_m", "polygon_json", "active", "created_by", "created_at", "updated_at",
        }

        poi_cols = {r[1] for r in conn.execute("PRAGMA table_info(map_pois_override)").fetchall()}
        assert poi_cols == {
            "id", "poi_id", "name", "short_name", "category", "hall_num",
            "floor", "x", "y", "description", "partner_id", "hidden", "updated_at",
        }

        zone_cols = {r[1] for r in conn.execute("PRAGMA table_info(map_masked_zones)").fetchall()}
        assert zone_cols == {
            "id", "label", "floor", "polygon_json", "active", "updated_at",
        }
    finally:
        conn.close()


# ---------------------------------------------------------------------------
# 2. Closures CRUD + Public Filtering + Audit Logging
# ---------------------------------------------------------------------------

def test_closure_crud_and_public_inactive_filtering(env):
    c = env["client"]
    admin = env["admin"]
    org = env["organizer"]

    # Baseline public config (both /api/v1/map/config and alias /api/map/config)
    r_v1 = c.get("/api/v1/map/config")
    r_alias = c.get("/api/map/config")
    assert r_v1.status_code == 200
    assert r_alias.status_code == 200
    assert r_v1.json() == r_alias.json()
    base_cfg = r_v1.json()
    assert base_cfg["floor"] == 2
    assert base_cfg["closures"] == []
    assert base_cfg["pois_override"] == []
    assert base_cfg["masked_zones"] == []
    assert base_cfg["base_places_count"] == 2
    assert base_cfg["meta"]["title"] == SAMPLE_META["title"]
    assert "_internal_debug_note" not in base_cfg["meta"]
    rev0 = base_cfg["revision"]

    # Create active circle closure as organizer (cookie + CSRF)
    create_circle = c.post(
        "/api/v1/admin/map/closures",
        headers=org["web_headers"],
        json={
            "title": "Проход к залу «Мишень» закрыт",
            "reason": "Монтаж оборудования",
            "floor": 2,
            "kind": "circle",
            "x": -110.5,
            "y": 140.25,
            "radius_m": 6.5,
            "active": True,
        },
    )
    assert create_circle.status_code == 201, create_circle.text
    circle = create_circle.json()
    assert circle["id"].startswith("cls_")
    assert circle["kind"] == "circle"
    assert circle["x"] == -110.5 and circle["y"] == 140.25
    assert circle["radius_m"] == 6.5
    assert circle["active"] is True
    assert circle["created_by"] == org["id"]

    # Create inactive polygon closure as admin (using polygon_json string)
    poly_pts = [[-60.0, 40.0], [-40.0, 40.0], [-40.0, 60.0], [-60.0, 60.0]]
    create_poly = c.post(
        "/api/v1/admin/map/closures",
        headers=admin["web_headers"],
        json={
            "title": "VIP-коридор (неактивно)",
            "reason": "Подготовка",
            "kind": "polygon",
            "polygon_json": json.dumps(poly_pts),
            "active": False,
        },
    )
    assert create_poly.status_code == 201, create_poly.text
    poly = create_poly.json()
    assert poly["kind"] == "polygon"
    assert poly["polygon"] == poly_pts
    assert poly["active"] is False

    # Public /api/v1/map/config MUST include only active closure and ZERO PII (no created_by)
    pub = c.get("/api/v1/map/config").json()
    assert pub["revision"] != rev0
    assert len(pub["closures"]) == 1
    assert pub["closures"][0]["id"] == circle["id"]
    assert "created_by" not in pub["closures"][0]
    assert "created_at" not in pub["closures"][0]
    assert c.get("/api/map/config").json() == pub

    # Floor query parameter filters correctly
    assert len(c.get("/api/v1/map/config?floor=2").json()["closures"]) == 1
    assert c.get("/api/v1/map/config?floor=1").json()["closures"] == []

    # Admin state MUST include BOTH active and inactive closures (including created_by)
    state = c.get("/api/v1/admin/map/state", headers=admin["cookie_only"]).json()
    assert len(state["closures"]) == 2
    assert state["counts"]["closures_total"] == 2
    assert state["counts"]["closures_active"] == 1
    by_id = {item["id"]: item for item in state["closures"]}
    assert by_id[circle["id"]]["created_by"] == org["id"]
    assert by_id[poly["id"]]["active"] is False

    # Deactivate circle closure via PATCH -> public closures becomes empty & revision changes
    rev1 = pub["revision"]
    patch_res = c.patch(
        f"/api/v1/admin/map/closures/{circle['id']}",
        headers=admin["web_headers"],
        json={"active": False, "radius_m": 12.0},
    )
    assert patch_res.status_code == 200
    assert patch_res.json()["active"] is False
    assert patch_res.json()["radius_m"] == 12.0

    pub_after_deact = c.get("/api/v1/map/config").json()
    assert pub_after_deact["closures"] == []
    assert pub_after_deact["revision"] != rev1

    # Activate polygon closure via PATCH -> appears in public config
    act_poly = c.patch(
        f"/api/v1/admin/map/closures/{poly['id']}",
        headers=admin["web_headers"],
        json={"active": True},
    )
    assert act_poly.status_code == 200
    pub_poly = c.get("/api/v1/map/config").json()
    assert [x["id"] for x in pub_poly["closures"]] == [poly["id"]]
    assert pub_poly["closures"][0]["polygon"] == poly_pts

    # Delete circle closure
    del_res = c.delete(
        f"/api/v1/admin/map/closures/{circle['id']}",
        headers=admin["web_headers"],
    )
    assert del_res.status_code == 200
    assert del_res.json() == {"ok": True, "id": circle["id"]}
    assert c.delete(
        f"/api/v1/admin/map/closures/{circle['id']}",
        headers=admin["web_headers"],
    ).status_code == 404

    # Verify audit trail recorded every successful mutation
    audits = _audit_rows(env["db"])
    actions = [a["action"] for a in audits]
    assert actions == [
        "map.closure.create",
        "map.closure.create",
        "map.closure.update",
        "map.closure.update",
        "map.closure.delete",
    ]
    assert audits[0]["actor_id"] == org["id"] and audits[0]["actor_role"] == "organizer"
    assert audits[1]["actor_id"] == admin["id"] and audits[1]["actor_role"] == "admin"


# ---------------------------------------------------------------------------
# 3. POI Override CRUD (Create / Move / Hide / Restore)
# ---------------------------------------------------------------------------

def test_poi_create_move_hide_and_base_merge(env):
    c = env["client"]
    admin = env["admin"]

    # 1) Create a brand-new custom POI
    created = c.post(
        "/api/v1/admin/map/pois",
        headers=admin["web_headers"],
        json={
            "poi_id": "custom_coffee_vip",
            "name": "Кофе-пойнт «Биотех»",
            "short_name": "Кофе-пойнт",
            "category": "service",
            "floor": 2,
            "x": 15.5,
            "y": 88.0,
            "description": "Свежий кофе для участников",
            "partner_id": "partner-booth-9",
        },
    )
    assert created.status_code == 201, created.text
    poi = created.json()
    assert poi["poi_id"] == "custom_coffee_vip"
    assert poi["hidden"] is False

    # Duplicate poi_id -> 409 Conflict
    dup = c.post(
        "/api/v1/admin/map/pois",
        headers=admin["web_headers"],
        json={"poi_id": "custom_coffee_vip", "name": "Dup", "x": 0.0, "y": 0.0},
    )
    assert dup.status_code == 409

    # 2) Move an existing base POI ("hall_1") directly via PATCH (auto-materializes override)
    moved = c.patch(
        "/api/v1/admin/map/pois/hall_1",
        headers=admin["web_headers"],
        json={"x": -125.0, "y": 145.5, "name": "1. Зал «Мишень» (обновлён)"},
    )
    assert moved.status_code == 200, moved.text
    moved_data = moved.json()
    assert moved_data["poi_id"] == "hall_1"
    assert moved_data["x"] == -125.0 and moved_data["y"] == 145.5
    assert moved_data["hall_num"] == 1

    # 3) Hide another base POI ("booth_9") directly via PATCH
    hidden_res = c.patch(
        "/api/v1/admin/map/pois/booth_9",
        headers=admin["web_headers"],
        json={"hidden": True},
    )
    assert hidden_res.status_code == 200
    assert hidden_res.json()["hidden"] is True

    # Verify /api/v1/map/base merges overrides cleanly:
    # - hall_1 moved & renamed
    # - booth_9 hidden (excluded from visible merged pois)
    # - custom_coffee_vip appended
    base_resp = c.get("/api/v1/map/base")
    assert base_resp.status_code == 200
    base = base_resp.json()
    assert "_private" not in base["event_map"]
    visible_by_id = {p["id"]: p for p in base["pois"]}
    assert set(visible_by_id.keys()) == {"hall_1", "custom_coffee_vip"}
    assert visible_by_id["hall_1"]["local"] == [-125.0, 145.5]
    assert visible_by_id["hall_1"]["abs"] == [75.0, 255.5]
    assert visible_by_id["hall_1"]["name"] == "1. Зал «Мишень» (обновлён)"
    assert visible_by_id["custom_coffee_vip"]["custom"] is True
    assert base["places"]["pois"] == base["pois"]

    # /api/v1/map/config still includes hidden booth_9 in pois_override so offline clients know to hide it
    cfg = c.get("/api/v1/map/config").json()
    ov_by_poi = {o["poi_id"]: o for o in cfg["pois_override"]}
    assert ov_by_poi["booth_9"]["hidden"] is True
    assert ov_by_poi["hall_1"]["x"] == -125.0
    assert "custom_coffee_vip" in ov_by_poi

    # 4) Delete booth_9 override -> booth_9 reappears in /api/v1/map/base
    del_ov = c.delete("/api/v1/admin/map/pois/booth_9", headers=admin["web_headers"])
    assert del_ov.status_code == 200
    base_restored = c.get("/api/v1/map/base").json()
    assert "booth_9" in {p["id"] for p in base_restored["pois"]}

    # PATCH / DELETE unknown POI -> 404
    assert c.patch(
        "/api/v1/admin/map/pois/nonexistent_poi",
        headers=admin["web_headers"],
        json={"x": 1.0},
    ).status_code == 404
    assert c.delete(
        "/api/v1/admin/map/pois/nonexistent_poi",
        headers=admin["web_headers"],
    ).status_code == 404

    actions = [a["action"] for a in _audit_rows(env["db"])]
    assert actions == [
        "map.poi.create",
        "map.poi.update",
        "map.poi.update",
        "map.poi.delete",
    ]


# ---------------------------------------------------------------------------
# 4. Masked Zones Polygon CRUD
# ---------------------------------------------------------------------------

def test_masked_zone_polygon_crud(env):
    c = env["client"]
    admin = env["admin"]

    tri = [[10.0, 20.0], [30.0, 20.0], [20.0, 40.0]]
    created = c.post(
        "/api/v1/admin/map/zones",
        headers=admin["web_headers"],
        json={"label": "Служебная зона А", "floor": 2, "polygon": tri, "active": True},
    )
    assert created.status_code == 201, created.text
    zone = created.json()
    assert zone["id"].startswith("mzn_")
    assert zone["polygon"] == tri
    assert zone["active"] is True

    # Appears in public config
    cfg = c.get("/api/v1/map/config").json()
    assert len(cfg["masked_zones"]) == 1
    assert cfg["masked_zones"][0]["id"] == zone["id"]

    # Update polygon via polygon_json and deactivate
    quad = [[0.0, 0.0], [25.0, 0.0], [25.0, 25.0], [0.0, 25.0]]
    patched = c.patch(
        f"/api/v1/admin/map/zones/{zone['id']}",
        headers=admin["web_headers"],
        json={"label": "Служебная зона Б", "polygon_json": json.dumps(quad), "active": False},
    )
    assert patched.status_code == 200
    assert patched.json()["label"] == "Служебная зона Б"
    assert patched.json()["polygon"] == quad
    assert patched.json()["active"] is False

    # Inactive masked zone excluded from public config, still present in admin state
    assert c.get("/api/v1/map/config").json()["masked_zones"] == []
    state = c.get("/api/v1/admin/map/state", headers=admin["cookie_only"]).json()
    assert len(state["masked_zones"]) == 1
    assert state["counts"]["masked_zones_total"] == 1
    assert state["counts"]["masked_zones_active"] == 0

    # Delete zone
    deleted = c.delete(f"/api/v1/admin/map/zones/{zone['id']}", headers=admin["web_headers"])
    assert deleted.status_code == 200
    assert deleted.json() == {"ok": True, "id": zone["id"]}
    assert c.delete(f"/api/v1/admin/map/zones/{zone['id']}", headers=admin["web_headers"]).status_code == 404

    actions = [a["action"] for a in _audit_rows(env["db"])]
    assert actions == ["map.zone.create", "map.zone.update", "map.zone.delete"]


# ---------------------------------------------------------------------------
# 5. RBAC (Viewer 403, Organizer vs Admin Reset) + CSRF Enforcement
# ---------------------------------------------------------------------------

def test_rbac_viewer_403_csrf_and_admin_reset(env):
    c = env["client"]
    admin = env["admin"]
    org = env["organizer"]
    viewer = env["viewer"]
    attendee = env["attendee"]

    # Seed one of each resource as admin first
    cls = c.post(
        "/api/v1/admin/map/closures",
        headers=admin["web_headers"],
        json={"title": "Закрытие", "kind": "circle", "x": 10, "y": 20, "radius_m": 4.0},
    ).json()
    poi = c.post(
        "/api/v1/admin/map/pois",
        headers=admin["web_headers"],
        json={"name": "Точка", "x": 5, "y": 5},
    ).json()
    zone = c.post(
        "/api/v1/admin/map/zones",
        headers=admin["web_headers"],
        json={"label": "Маска", "polygon": [[0, 0], [5, 0], [5, 5]]},
    ).json()

    audit_count_before = len(_audit_rows(env["db"]))

    # Unauthenticated -> 401
    assert c.get("/api/v1/admin/map/state").status_code == 401
    assert c.post("/api/v1/admin/map/closures", json={"title": "X", "x": 0, "y": 0}).status_code == 401

    # Attendee -> 403 on read & write
    assert c.get("/api/v1/admin/map/state", headers=attendee["bearer_headers"]).status_code == 403
    assert c.post(
        "/api/v1/admin/map/closures",
        headers=attendee["bearer_headers"],
        json={"title": "X", "x": 0, "y": 0},
    ).status_code == 403

    # Viewer -> 200 on GET /state (both cookie and Bearer)
    assert c.get("/api/v1/admin/map/state", headers=viewer["cookie_only"]).status_code == 200
    assert c.get("/api/v1/admin/map/state", headers=viewer["bearer_headers"]).status_code == 200

    # Viewer -> 403 Read-only access on EVERY mutation (both cookie+CSRF and Bearer!)
    viewer_mutations = [
        ("POST", "/api/v1/admin/map/closures", {"title": "No", "x": 0, "y": 0}),
        ("PATCH", f"/api/v1/admin/map/closures/{cls['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/closures/{cls['id']}", None),
        ("POST", "/api/v1/admin/map/pois", {"name": "No", "x": 0, "y": 0}),
        ("PATCH", f"/api/v1/admin/map/pois/{poi['id']}", {"hidden": True}),
        ("DELETE", f"/api/v1/admin/map/pois/{poi['id']}", None),
        ("POST", "/api/v1/admin/map/zones", {"label": "No", "polygon": [[0, 0], [1, 0], [1, 1]]}),
        ("PATCH", f"/api/v1/admin/map/zones/{zone['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/zones/{zone['id']}", None),
        ("POST", "/api/v1/admin/map/reset", None),
    ]
    for method, url, payload in viewer_mutations:
        res_cookie = c.request(method, url, headers=viewer["web_headers"], json=payload)
        assert res_cookie.status_code == 403, f"Viewer cookie allowed on {method} {url}"
        assert res_cookie.json()["detail"] == "Read-only access"

        res_bearer = c.request(method, url, headers=viewer["bearer_headers"], json=payload)
        assert res_bearer.status_code == 403, f"Viewer bearer allowed on {method} {url}"
        assert res_bearer.json()["detail"] == "Read-only access"

    # Admin cookie WITHOUT CSRF or with WRONG CSRF -> 403
    assert c.post(
        "/api/v1/admin/map/closures",
        headers=admin["cookie_only"],
        json={"title": "No CSRF", "x": 0, "y": 0},
    ).status_code == 403
    assert c.post(
        "/api/v1/admin/map/closures",
        headers={**admin["cookie_only"], "X-CSRF-Token": "wrong-csrf-token"},
        json={"title": "Bad CSRF", "x": 0, "y": 0},
    ).status_code == 403
    assert c.post("/api/v1/admin/map/reset", headers=admin["cookie_only"]).status_code == 403

    # Organizer -> 403 on admin-only /reset (cookie + CSRF and Bearer)
    org_reset = c.post("/api/v1/admin/map/reset", headers=org["web_headers"])
    assert org_reset.status_code == 403
    assert org_reset.json()["detail"] == "Admin access required"
    assert c.post("/api/v1/admin/map/reset", headers=org["bearer_headers"]).status_code == 403

    # No unauthorized attempts wrote to audit log
    assert len(_audit_rows(env["db"])) == audit_count_before

    # Admin -> 200 on /reset, clears all 3 tables and logs audit entry
    reset_res = c.post("/api/v1/admin/map/reset", headers=admin["web_headers"])
    assert reset_res.status_code == 200
    assert reset_res.json() == {
        "ok": True,
        "cleared": {"closures": 1, "pois_override": 1, "masked_zones": 1},
    }

    state_after = c.get("/api/v1/admin/map/state", headers=admin["cookie_only"]).json()
    assert state_after["closures"] == []
    assert state_after["pois_override"] == []
    assert state_after["masked_zones"] == []

    audits = _audit_rows(env["db"])
    assert audits[-1]["action"] == "map.reset"
    assert audits[-1]["actor_id"] == admin["id"]
    assert json.loads(audits[-1]["details_json"]) == {
        "closures_deleted": 1,
        "pois_deleted": 1,
        "zones_deleted": 1,
    }


# ---------------------------------------------------------------------------
# 6. Validation & Safe JSON Parsing
# ---------------------------------------------------------------------------

def test_validation_coordinates_radius_polygons_titles_and_safe_json(env):
    c = env["client"]
    h = env["admin"]["web_headers"]

    # Empty / whitespace / HTML-only titles -> 422
    for bad_title in ("", "   ", "<script>alert(1)</script>", "<b></b>"):
        assert c.post(
            "/api/v1/admin/map/closures",
            headers=h,
            json={"title": bad_title, "x": 0, "y": 0, "radius_m": 4.0},
        ).status_code == 422

    # Radius boundaries: < 0.5 and > 60.0 rejected; 0.5 and 60.0 accepted
    for bad_radius in (-1.0, 0.0, 0.49, 60.01, 100.0, True):
        assert c.post(
            "/api/v1/admin/map/closures",
            headers=h,
            json={"title": "R test", "x": 0, "y": 0, "radius_m": bad_radius},
        ).status_code == 422
    assert c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Min R", "x": 0, "y": 0, "radius_m": 0.5},
    ).status_code == 201
    assert c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Max R", "x": 0, "y": 0, "radius_m": 60.0},
    ).status_code == 201

    # Coordinates out of bounds or boolean or missing for circle -> 422
    for bad_xy in (
        {"x": 1000.1, "y": 0},
        {"x": 0, "y": -1000.1},
        {"x": True, "y": 0},
        {"x": 10.0},
        {},
    ):
        assert c.post(
            "/api/v1/admin/map/closures",
            headers=h,
            json={"title": "Coord test", "kind": "circle", **bad_xy},
        ).status_code == 422

    # Polygon closures / masked zones: < 3 points, NaN/Infinity, malformed JSON, bad shapes -> 422
    bad_polygons = [
        {"polygon": []},
        {"polygon": [[0, 0]]},
        {"polygon": [[0, 0], [1, 1]]},
        {"polygon": [[0, 0], [1, 1], [2]]},
        {"polygon": [[0, 0], [1, 1], [5000, 0]]},
        {"polygon": [[0, 0], [True, 1], [2, 2]]},
        {"polygon_json": "{not valid json"},
        {"polygon_json": '{"x": 1}'},
        {"polygon_json": "[[0,0],[1,1]]"},
        {"polygon_json": "[[NaN, 0], [1, 0], [1, 1]]"},
        {"polygon_json": "[[Infinity, 0], [1, 0], [1, 1]]"},
        {"polygon": [[0, 0], [1, 0], [1, 1]], "polygon_json": "[[0,0],[1,0],[1,1]]"},
    ]
    for bad_poly in bad_polygons:
        assert c.post(
            "/api/v1/admin/map/closures",
            headers=h,
            json={"title": "Poly test", "kind": "polygon", **bad_poly},
        ).status_code == 422
        assert c.post(
            "/api/v1/admin/map/zones",
            headers=h,
            json={"label": "Zone test", **bad_poly},
        ).status_code == 422

    # Switching a circle closure to polygon via PATCH without >=3 vertices -> 422
    circle_id = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Switch test", "kind": "circle", "x": 1.0, "y": 2.0},
    ).json()["id"]
    assert c.patch(
        f"/api/v1/admin/map/closures/{circle_id}",
        headers=h,
        json={"kind": "polygon"},
    ).status_code == 422

    # Unknown extra fields -> 422
    assert c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"name": "POI", "x": 1.0, "y": 2.0, "unexpected_field": 123},
    ).status_code == 422

    # Corrupted polygon_json manually placed in SQLite must NOT crash public/admin reads
    with env["db"]() as conn:
        conn.execute(
            "INSERT INTO map_masked_zones(id,label,floor,polygon_json,active,updated_at) "
            "VALUES('mzn_corrupt','Corrupt',2,'{broken-json',1,'2027-01-01T00:00:00Z')"
        )
    pub = c.get("/api/v1/map/config")
    assert pub.status_code == 200
    corrupt_items = [z for z in pub.json()["masked_zones"] if z["id"] == "mzn_corrupt"]
    assert len(corrupt_items) == 1 and corrupt_items[0]["polygon"] == []

    # Corrupted static meta.json / places.json degrades gracefully (no 500)
    (env["map_dir"] / "meta.json").write_text("{corrupt", encoding="utf-8")
    (env["map_dir"] / "places.json").write_text("[]", encoding="utf-8")
    res_bad_static = c.get("/api/v1/map/config")
    assert res_bad_static.status_code == 200
    assert res_bad_static.json()["meta"] is None
    assert res_bad_static.json()["base_places_count"] == 0


# ---------------------------------------------------------------------------
# 7. Map Image Serving, Cache-Control Header & Symlink Protection
# ---------------------------------------------------------------------------

def test_map_image_endpoint_cache_control_404_and_symlink_protection(env, tmp_path):
    c = env["client"]

    res = c.get("/api/v1/map/image")
    assert res.status_code == 200
    assert res.headers["content-type"] == "image/png"
    assert res.headers["cache-control"] == "public, max-age=300"
    assert res.content == PNG_1X1

    # Replacing image with symlink outside static_map_dir must be rejected with 404
    outside = tmp_path / "secret.png"
    outside.write_bytes(PNG_1X1)
    img_path = env["map_dir"] / "biotech-floor2-fused.png"
    img_path.unlink()
    img_path.symlink_to(outside)
    assert c.get("/api/v1/map/image").status_code == 404

    # Missing image returns clean 404
    img_path.unlink()
    assert c.get("/api/v1/map/image").status_code == 404


# ---------------------------------------------------------------------------
# 8. Plain sqlite3.Connection Factory Compatibility (get_conn())
# ---------------------------------------------------------------------------

def test_raw_sqlite_connection_factory_and_role_factory(tmp_path):
    """Verify create_map_admin_router works with a plain get_conn() returning sqlite3.Connection."""
    db_path = tmp_path / "raw_conn.sqlite3"
    map_dir = tmp_path / "map"
    _write_map_fixtures(map_dir)

    def get_conn() -> sqlite3.Connection:
        conn = sqlite3.connect(str(db_path), timeout=15)
        conn.row_factory = sqlite3.Row
        return conn

    init_conn = get_conn()
    try:
        init_map_admin_tables(init_conn)
        init_conn.commit()
    finally:
        init_conn.close()

    def require_role_factory(allowed_roles):
        def _dep(request):
            role = request.headers.get("x-test-role", "admin")
            return {"id": f"user_{role}", "role": role}
        return _dep

    app = FastAPI()
    app.include_router(
        create_map_admin_router(
            get_db_conn=get_conn,
            require_admin_role=require_role_factory,
            log_audit_fn=None,
            static_map_dir=map_dir,
        )
    )
    with TestClient(app) as client:
        # Viewer gets 200 on state, 403 on write
        assert client.get("/api/v1/admin/map/state", headers={"x-test-role": "viewer"}).status_code == 200
        assert client.post(
            "/api/v1/admin/map/closures",
            headers={"x-test-role": "viewer"},
            json={"title": "Denied", "x": 0, "y": 0},
        ).status_code == 403

        # Admin succeeds and default audit logger auto-records in admin_audit_log
        res = client.post(
            "/api/v1/admin/map/closures",
            headers={"x-test-role": "admin"},
            json={"title": "Raw conn closure", "x": 12.5, "y": -5.0, "radius_m": 3.0},
        )
        assert res.status_code == 201
        cid = res.json()["id"]

        check_conn = get_conn()
        try:
            row = check_conn.execute("SELECT * FROM admin_audit_log WHERE target_id=?", (cid,)).fetchone()
            assert row is not None and row["action"] == "map.closure.create"
        finally:
            check_conn.close()


# ---------------------------------------------------------------------------
# 9. Direct Integration with backend/main.py Helpers (Read-Only Mount Test)
# ---------------------------------------------------------------------------

def test_factory_integration_with_main_helpers(tmp_path, monkeypatch):
    """Verify create_map_admin_router plugs cleanly into main.py's db, require_admin, and log_admin_audit."""
    spec = importlib.util.spec_from_file_location("sbs_main_map_test", BACKEND_DIR / "main.py")
    main_mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(main_mod)

    admin_code = secrets.token_urlsafe(32)
    viewer_code = secrets.token_urlsafe(32)
    monkeypatch.setenv("ADMIN_CODE", admin_code)
    monkeypatch.setenv("ADMIN_VIEWER_CODE", viewer_code)
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setattr(main_mod, "DB", str(tmp_path / "integrated.sqlite3"))

    map_dir = tmp_path / "map_assets"
    _write_map_fixtures(map_dir)

    main_mod.init_db()
    with main_mod.db() as conn:
        init_map_admin_tables(conn)

    wrapper_app = FastAPI(title="Main Integration Wrapper")
    wrapper_app.include_router(
        create_map_admin_router(
            get_db_conn=main_mod.db,
            require_admin_role=main_mod.require_admin,
            log_audit_fn=main_mod.log_admin_audit,
            static_map_dir=map_dir,
        )
    )

    admin_cookie, admin_csrf = main_mod.issue("admin", "web")
    viewer_cookie, viewer_csrf = main_mod.issue(main_mod.VIEWER_ID, "web")

    with TestClient(wrapper_app) as client:
        # Public config & image work unauthenticated
        assert client.get("/api/v1/map/config").status_code == 200
        img_res = client.get("/api/v1/map/image")
        assert img_res.status_code == 200
        assert img_res.headers["cache-control"] == "public, max-age=300"

        # Admin without CSRF -> 403
        assert client.post(
            "/api/v1/admin/map/closures",
            headers={"Cookie": f"{main_mod.COOKIE}={admin_cookie}"},
            json={"title": "No CSRF", "x": 1.0, "y": 2.0},
        ).status_code == 403

        # Viewer with CSRF -> 403 Read-only access
        viewer_denied = client.post(
            "/api/v1/admin/map/closures",
            headers={"Cookie": f"{main_mod.COOKIE}={viewer_cookie}", "X-CSRF-Token": viewer_csrf},
            json={"title": "Viewer blocked", "x": 1.0, "y": 2.0},
        )
        assert viewer_denied.status_code == 403
        assert viewer_denied.json() == {"detail": "Read-only access"}

        # Admin with CSRF -> 201 and single audit record written to main's admin_audit_log
        ok = client.post(
            "/api/v1/admin/map/closures",
            headers={"Cookie": f"{main_mod.COOKIE}={admin_cookie}", "X-CSRF-Token": admin_csrf},
            json={"title": "Интеграционный тест", "x": -10.0, "y": 20.0, "radius_m": 5.0},
        )
        assert ok.status_code == 201, ok.text
        created_id = ok.json()["id"]

        with main_mod.db() as conn:
            audit_rows = conn.execute(
                "SELECT * FROM admin_audit_log WHERE target_id=?",
                (created_id,),
            ).fetchall()
        assert len(audit_rows) == 1
        assert audit_rows[0]["actor_id"] == "admin"
        assert audit_rows[0]["actor_role"] == "admin"
        assert audit_rows[0]["action"] == "map.closure.create"
        assert audit_rows[0]["target_type"] == "map_closure"
