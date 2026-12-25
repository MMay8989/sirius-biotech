"""Regression test suite for Audit Package C (Map Admin Router & Floor-2 Map Assets).

Covers all 13 findings:
  - P1-24 (AUD04-01): Reject self-intersecting polygons & duplicate vertices in closures / masked zones
  - P1-25 (AUD04-02): GET /api/v1/map/base never returns stale 304 after places.json or event-map.json update
  - P1-26 (AUD04-03): Changing floor of a base POI moves it cleanly without dual-floor duplication or hidden=True bypass
  - P2-15 (AUD04-04): 100% SHA-256 parity across Backend / Android (map + venue) / iOS / S24-scanner & 0 .gz in Android assets
  - P2-16 (AUD04-05): Creating/PATCHing polygon closures forcibly resets x=None, y=None
  - P2-17 (AUD04-06): GET /api/v1/map/image & /binary/floor2.bin honor If-None-Match with 304 Not Modified
  - P2-18 (AUD04-07): revision in /admin/api/map/state always matches /api/v1/map/config (default floor)
  - P2-19 (AUD04-08): _merge_pois_with_overrides separates boothNumber (category=="booth") and hallNumber
  - P2-20 (AUD04-09): Forbid reserved 'pov_' prefix in poi_id & check WHERE poi_id=? OR id=? on create
  - P2-21 (AUD04-10): _sanitize_text preserves math text after '<' ("Проход < 1.5 м") while stripping HTML/XSS
  - P2-22 (AUD04-11): booth_15 moved clear of wall fin; all 51 POIs have >= 0.90 m wall clearance in nav2.u16
  - P3-03 (AUD04-12): _StrictJSONRoute runs auth before strict JSON validation (401/403 before 422 on NaN/bad JSON)
  - P3-04 (AUD04-13): No hardcoded /Users/ paths in build_biotech_floor2_map.py; escalator_mini in meta.json & room 1108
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
from pathlib import Path

import numpy as np
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from scipy import ndimage

REPO_ROOT = Path(__file__).resolve().parents[2]
BACKEND_DIR = REPO_ROOT / "backend"
SCRIPTS_DIR = REPO_ROOT / "scripts"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from map_admin_router import (  # noqa: E402
    _sanitize_text,
    create_map_admin_router,
    init_map_admin_tables,
)

PNG_1X1 = (
    b"\x89PNG\r\n\x1a\n"
    b"\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00\x1f\x15\xc4\x89"
    b"\x00\x00\x00\rIDATx\x9cc\xf8\xcf\xc0\xf0\x1f\x00\x05\x00\x01\xff\x89\x99=\x1d"
    b"\x00\x00\x00\x00IEND\xaeB`\x82"
)
PNG_1X1_ALT = PNG_1X1 + b"\x00"
BIN_SAMPLE = b"\x02\x00\x00\x00[]\x00\x00FLOOR2BIN_V1"
BIN_SAMPLE_ALT = b"\x02\x00\x00\x00[]\x00\x00FLOOR2BIN_V2"

SAMPLE_META = {
    "title": "Сириус БИОТЕХ 2027 · 2 этаж",
    "center": [200, 110],
    "grid": {"x0": -150, "y1": 480, "res": 0.3, "cols": 2334, "rows": 2467},
    "floors": [{"n": 2, "elev": 5.25, "name": "2 этаж"}],
}

SAMPLE_PLACES = {
    "title": "Сириус БИОТЕХ 2027 · 2 этаж",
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
}


def _sha256_str(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _create_auth_schema(conn: sqlite3.Connection) -> None:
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
        """
    )


@pytest.fixture
def env(tmp_path):
    db_path = tmp_path / "pkg_c.sqlite3"
    map_dir = tmp_path / "static_map"
    map_dir.mkdir(parents=True, exist_ok=True)
    (map_dir / "meta.json").write_text(json.dumps(SAMPLE_META, ensure_ascii=False), encoding="utf-8")
    (map_dir / "places.json").write_text(json.dumps(SAMPLE_PLACES, ensure_ascii=False), encoding="utf-8")
    (map_dir / "event-map.json").write_text(json.dumps(SAMPLE_EVENT_MAP, ensure_ascii=False), encoding="utf-8")
    (map_dir / "biotech-floor2-fused.png").write_bytes(PNG_1X1)
    (map_dir / "floor2.bin").write_bytes(BIN_SAMPLE)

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
        _create_auth_schema(conn)
        init_map_admin_tables(conn)

    app = FastAPI(title="Pkg C Test App")
    app.include_router(
        create_map_admin_router(
            get_db_conn=test_db,
            require_admin_role=None,
            log_audit_fn=None,
            static_map_dir=map_dir,
        )
    )

    def seed_user(uid: str, name: str, role: str) -> dict:
        web_tok = secrets.token_urlsafe(24)
        api_tok = secrets.token_urlsafe(24)
        csrf = secrets.token_urlsafe(24)
        now = time.time()
        with test_db() as conn:
            conn.execute(
                "INSERT INTO people(id, name, role, active, deleted) VALUES(?, ?, ?, 1, 0)",
                (uid, name, role),
            )
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf, created, last_seen, last_activity_at) "
                "VALUES(?, ?, ?, 'web', ?, ?, ?, ?)",
                (_sha256_str(web_tok), uid, now + 3600, _sha256_str(csrf), now, now, now),
            )
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf, created, last_seen, last_activity_at) "
                "VALUES(?, ?, ?, 'api', '', ?, ?, ?)",
                (_sha256_str(api_tok), uid, now + 3600, now, now, now),
            )
        return {
            "id": uid,
            "role": role,
            "cookie_only": {"Cookie": f"sbs_admin={web_tok}"},
            "web_headers": {"Cookie": f"sbs_admin={web_tok}", "X-CSRF-Token": csrf},
            "bearer_headers": {"Authorization": f"Bearer {api_tok}"},
        }

    users = {
        "admin": seed_user("admin", "Admin", "admin"),
        "organizer": seed_user("org_1", "Organizer", "organizer"),
        "viewer": seed_user("viewer_1", "Viewer", "viewer"),
    }

    with TestClient(app) as client:
        yield {"client": client, "db": test_db, "map_dir": map_dir, **users}


# ---------------------------------------------------------------------------
# P1-24 (AUD04-01): Reject self-intersecting polygons & duplicate vertices
# ---------------------------------------------------------------------------

@pytest.mark.parametrize(
    "bad_poly",
    [
        # Asymmetric self-intersecting bowtie (non-zero signed area!)
        [[0.0, 0.0], [10.0, 0.0], [2.0, 10.0], [8.0, 10.0]],
        # Symmetric bowtie
        [[0.0, 0.0], [10.0, 10.0], [10.0, 0.0], [0.0, 10.0]],
        # Pinched vertex touching non-adjacent edge
        [[0.0, 0.0], [10.0, 0.0], [10.0, 10.0], [5.0, 0.0], [0.0, 10.0]],
        # Backtracking 180-degree collinear spike
        [[0.0, 0.0], [10.0, 0.0], [5.0, 0.0], [5.0, 5.0], [0.0, 5.0]],
        # Consecutive duplicate vertex
        [[0.0, 0.0], [0.0, 0.0], [10.0, 0.0], [10.0, 10.0]],
        # Closing duplicate vertex (first == last)
        [[0.0, 0.0], [10.0, 0.0], [10.0, 10.0], [0.0, 0.0]],
        # Non-consecutive duplicate vertex (figure-8)
        [[0.0, 0.0], [5.0, 0.0], [5.0, 5.0], [0.0, 5.0], [5.0, 0.0]],
    ],
)
def test_p1_24_rejects_self_intersecting_and_duplicate_vertex_polygons(env, bad_poly):
    c = env["client"]
    h = env["admin"]["web_headers"]

    r_cls = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Bad Poly Closure", "kind": "polygon", "polygon": bad_poly},
    )
    assert r_cls.status_code == 422, f"Expected 422 for closure polygon {bad_poly}, got {r_cls.status_code}"

    r_cls_json = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Bad Poly JSON", "kind": "polygon", "polygon_json": json.dumps(bad_poly)},
    )
    assert r_cls_json.status_code == 422

    r_zone = c.post(
        "/api/v1/admin/map/zones",
        headers=h,
        json={"label": "Bad Poly Zone", "polygon": bad_poly},
    )
    assert r_zone.status_code == 422, f"Expected 422 for zone polygon {bad_poly}, got {r_zone.status_code}"


def test_p1_24_accepts_simple_concave_polygon(env):
    c = env["client"]
    h = env["admin"]["web_headers"]
    l_shape = [[0.0, 0.0], [10.0, 0.0], [10.0, 4.0], [4.0, 4.0], [4.0, 10.0], [0.0, 10.0]]

    r_cls = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "L-shaped Closure", "kind": "polygon", "polygon": l_shape},
    )
    assert r_cls.status_code == 201, r_cls.text

    r_zone = c.post(
        "/api/v1/admin/map/zones",
        headers=h,
        json={"label": "L-shaped Zone", "polygon": l_shape},
    )
    assert r_zone.status_code == 201, r_zone.text


# ---------------------------------------------------------------------------
# P1-25 (AUD04-02): /api/v1/map/base invalidates ETag on places.json / event-map.json change
# ---------------------------------------------------------------------------

def test_p1_25_map_base_does_not_return_false_304_when_places_or_event_map_changes(env):
    c = env["client"]
    map_dir = env["map_dir"]

    r1 = c.get("/api/v1/map/base")
    assert r1.status_code == 200
    etag1 = r1.headers["etag"]

    # Unchanged files -> genuine 304
    assert c.get("/api/v1/map/base", headers={"If-None-Match": etag1}).status_code == 304

    # 1) Update places.json WITHOUT changing meta.json or POI count (still 2 POIs!)
    updated_places = json.loads(json.dumps(SAMPLE_PLACES))
    updated_places["pois"][0]["name"] = "1. Зал «Мишень» (новый)"
    places_path = map_dir / "places.json"
    places_path.write_text(json.dumps(updated_places, ensure_ascii=False), encoding="utf-8")
    # Bump mtime explicitly so even coarse filesystems detect modification
    st = places_path.stat()
    os.utime(places_path, ns=(st.st_atime_ns, st.st_mtime_ns + 1_000_000))

    r2 = c.get("/api/v1/map/base", headers={"If-None-Match": etag1})
    assert r2.status_code == 200, "Expected 200 OK after places.json changed, got 304!"
    etag2 = r2.headers["etag"]
    assert etag2 != etag1
    assert any(p["name"] == "1. Зал «Мишень» (новый)" for p in r2.json()["pois"])
    assert c.get("/api/v1/map/config").json()["revision"] == r2.json()["revision"]

    # 2) Update event-map.json WITHOUT changing meta.json or places.json
    updated_event_map = json.loads(json.dumps(SAMPLE_EVENT_MAP))
    updated_event_map["event"] = "Сириус БИОТЕХ 2027 (обновлён)"
    ev_path = map_dir / "event-map.json"
    ev_path.write_text(json.dumps(updated_event_map, ensure_ascii=False), encoding="utf-8")
    st_ev = ev_path.stat()
    os.utime(ev_path, ns=(st_ev.st_atime_ns, st_ev.st_mtime_ns + 1_000_000))

    r3 = c.get("/api/v1/map/base", headers={"If-None-Match": etag2})
    assert r3.status_code == 200, "Expected 200 OK after event-map.json changed, got 304!"
    etag3 = r3.headers["etag"]
    assert etag3 != etag2
    assert r3.json()["event_map"]["event"] == "Сириус БИОТЕХ 2027 (обновлён)"
    assert c.get("/api/v1/map/config").json()["revision"] == r3.json()["revision"]


# ---------------------------------------------------------------------------
# P1-26 (AUD04-03): Changing floor of a base POI prevents duplication & hidden bypass
# ---------------------------------------------------------------------------

def test_p1_26_base_poi_floor_change_no_duplication_and_honors_hidden(env):
    c = env["client"]
    h = env["admin"]["web_headers"]

    rev_f2_before = c.get("/api/v1/map/config?floor=2").json()["revision"]

    # 1) Move base Floor-2 POI "hall_1" to floor 1 (visible)
    r_move = c.patch("/api/v1/admin/map/pois/hall_1", headers=h, json={"floor": 1})
    assert r_move.status_code == 200, r_move.text
    assert r_move.json()["floor"] == 1

    base_f2 = c.get("/api/v1/map/base?floor=2").json()
    base_f1 = c.get("/api/v1/map/base?floor=1").json()
    cfg_f2 = c.get("/api/v1/map/config?floor=2").json()
    cfg_f1 = c.get("/api/v1/map/config?floor=1").json()

    # Must NOT appear on floor 2, MUST appear ONCE on floor 1 (and not marked custom)
    assert "hall_1" not in {p["id"] for p in base_f2["pois"]}
    f1_matches = [p for p in base_f1["pois"] if p["id"] == "hall_1"]
    assert len(f1_matches) == 1
    assert f1_matches[0]["floor"] == 1
    assert f1_matches[0].get("custom") is not True
    assert f1_matches[0]["overridden"] is True

    # Offline Floor-2 clients receive a hide tombstone & Floor-2 revision changes
    assert cfg_f2["revision"] != rev_f2_before
    tomb_f2 = next((o for o in cfg_f2["pois_override"] if o["poi_id"] == "hall_1"), None)
    assert tomb_f2 is not None and tomb_f2["hidden"] is True and tomb_f2["floor"] == 2
    assert any(o["poi_id"] == "hall_1" and o["floor"] == 1 and not o["hidden"] for o in cfg_f1["pois_override"])

    # 2) Hide the moved POI on floor 1 with sensitive name -> MUST be hidden on BOTH floors and never leak secret name
    r_hide = c.patch(
        "/api/v1/admin/map/pois/hall_1",
        headers=h,
        json={"floor": 1, "hidden": True, "name": "Секретная комната"},
    )
    assert r_hide.status_code == 200

    base_f2_h = c.get("/api/v1/map/base?floor=2").json()
    base_f1_h = c.get("/api/v1/map/base?floor=1").json()
    cfg_f2_h = c.get("/api/v1/map/config?floor=2").json()
    cfg_f1_h = c.get("/api/v1/map/config?floor=1").json()

    assert "hall_1" not in {p["id"] for p in base_f2_h["pois"]}
    assert "hall_1" not in {p["id"] for p in base_f1_h["pois"]}
    assert "hall_1" not in {o["poi_id"] for o in cfg_f1_h["pois_override"]}
    assert "Секретная комната" not in json.dumps(cfg_f1_h, ensure_ascii=False)
    assert "Секретная комната" not in json.dumps(cfg_f2_h, ensure_ascii=False)
    tomb_f2_h = next((o for o in cfg_f2_h["pois_override"] if o["poi_id"] == "hall_1"), None)
    assert tomb_f2_h is not None and tomb_f2_h["hidden"] is True

    # 3) Deleting the override restores hall_1 to floor 2 and removes from floor 1
    assert c.delete("/api/v1/admin/map/pois/hall_1", headers=h).status_code == 200
    assert "hall_1" in {p["id"] for p in c.get("/api/v1/map/base?floor=2").json()["pois"]}
    assert "hall_1" not in {p["id"] for p in c.get("/api/v1/map/base?floor=1").json()["pois"]}


# ---------------------------------------------------------------------------
# P2-16 (AUD04-05): Polygon closures forcibly reset x=None, y=None
# ---------------------------------------------------------------------------

def test_p2_16_polygon_closure_clears_stale_circle_xy(env):
    c = env["client"]
    h = env["admin"]["web_headers"]
    tri = [[0.0, 0.0], [10.0, 0.0], [5.0, 10.0]]

    # 1) Create polygon closure while passing stale x/y -> must be saved as None/None
    r_create = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Poly Direct", "kind": "polygon", "x": 12.5, "y": 34.5, "polygon": tri},
    )
    assert r_create.status_code == 201, r_create.text
    assert r_create.json()["x"] is None and r_create.json()["y"] is None

    # 2) Create circle closure then PATCH to kind="polygon" -> old circle x/y must be cleared
    r_circle = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Circle To Poly", "kind": "circle", "x": 11.0, "y": 22.0, "radius_m": 5.0},
    )
    assert r_circle.status_code == 201
    cid = r_circle.json()["id"]

    r_switch = c.patch(
        f"/api/v1/admin/map/closures/{cid}",
        headers=h,
        json={"kind": "polygon", "polygon": tri},
    )
    assert r_switch.status_code == 200, r_switch.text
    assert r_switch.json()["kind"] == "polygon"
    assert r_switch.json()["x"] is None and r_switch.json()["y"] is None

    # 3) PATCHing x/y onto an existing polygon closure still keeps x=None, y=None
    r_stale = c.patch(
        f"/api/v1/admin/map/closures/{cid}",
        headers=h,
        json={"x": 99.0, "y": -99.0},
    )
    assert r_stale.status_code == 200
    assert r_stale.json()["x"] is None and r_stale.json()["y"] is None


# ---------------------------------------------------------------------------
# P2-17 (AUD04-06): /api/v1/map/image & /binary/floor2.bin honor If-None-Match (304)
# ---------------------------------------------------------------------------

@pytest.mark.parametrize(
    "url,filename,initial_bytes,updated_bytes",
    [
        ("/api/v1/map/image", "biotech-floor2-fused.png", PNG_1X1, PNG_1X1_ALT),
        ("/api/v1/map/binary/floor2.bin", "floor2.bin", BIN_SAMPLE, BIN_SAMPLE_ALT),
        ("/api/map/binary/floor2.bin", "floor2.bin", BIN_SAMPLE, BIN_SAMPLE_ALT),
    ],
)
def test_p2_17_image_and_binary_support_if_none_match_304(env, url, filename, initial_bytes, updated_bytes):
    c = env["client"]
    target = env["map_dir"] / filename

    r1 = c.get(url)
    assert r1.status_code == 200
    assert r1.content == initial_bytes
    etag1 = r1.headers.get("etag")
    assert etag1 and etag1.startswith('"') and etag1.endswith('"')

    # Matching strong and weak ETags -> 304 with empty body
    r304 = c.get(url, headers={"If-None-Match": etag1})
    assert r304.status_code == 304
    assert r304.content == b""
    assert r304.headers.get("etag") == etag1

    r304_weak = c.get(url, headers={"If-None-Match": f"W/{etag1}"})
    assert r304_weak.status_code == 304

    # Modify file -> old ETag must return 200 OK with fresh bytes & new ETag
    target.write_bytes(updated_bytes)
    st = target.stat()
    os.utime(target, ns=(st.st_atime_ns, st.st_mtime_ns + 1_000_000))

    r2 = c.get(url, headers={"If-None-Match": etag1})
    assert r2.status_code == 200
    assert r2.content == updated_bytes
    assert r2.headers.get("etag") != etag1


# ---------------------------------------------------------------------------
# P2-18 (AUD04-07): /admin/api/map/state revision always matches /api/v1/map/config
# ---------------------------------------------------------------------------

def test_p2_18_admin_state_revision_matches_public_config(env):
    c = env["client"]
    h = env["admin"]["web_headers"]
    hc = env["admin"]["cookie_only"]

    # Add hidden custom POI on floor 2 + objects on floor 1
    assert c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "hidden_staff_only", "name": "Staff Only", "floor": 2, "x": 1.0, "y": 2.0, "hidden": True},
    ).status_code == 201
    assert c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "F1 Closure", "floor": 1, "x": 3.0, "y": 4.0, "active": True},
    ).status_code == 201
    assert c.post(
        "/api/v1/admin/map/zones",
        headers=h,
        json={"label": "F1 Zone", "floor": 1, "polygon": [[0, 0], [5, 0], [5, 5]], "active": True},
    ).status_code == 201
    assert c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "f1_custom_poi", "name": "F1 Custom", "floor": 1, "x": 5.0, "y": 6.0},
    ).status_code == 201

    pub_rev = c.get("/api/v1/map/config").json()["revision"]
    state_v1_rev = c.get("/api/v1/admin/map/state", headers=hc).json()["revision"]
    state_alias_rev = c.get("/admin/api/map/state", headers=hc).json()["revision"]
    assert state_v1_rev == pub_rev
    assert state_alias_rev == pub_rev


# ---------------------------------------------------------------------------
# P2-19 (AUD04-08): Separate boothNumber (category=="booth") and hallNumber
# ---------------------------------------------------------------------------

def test_p2_19_booth_number_and_hall_number_separated_in_merge(env):
    c = env["client"]
    h = env["admin"]["web_headers"]

    # 1) Custom booth -> gets boothNumber=42, hallNumber=None
    r_cb = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "custom_booth_42", "name": "Стенд 42", "category": "booth", "hall_num": 42, "x": 10.0, "y": 10.0},
    )
    assert r_cb.status_code == 201

    # 2) Custom hall -> gets hallNumber=12, boothNumber=None
    r_ch = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "custom_hall_12", "name": "Зал 12", "category": "hall", "hall_num": 12, "x": 20.0, "y": 20.0},
    )
    assert r_ch.status_code == 201

    # 3) Overridden base booth -> gets boothNumber=99, hallNumber=None (NO stray hallNumber!)
    assert c.patch("/api/v1/admin/map/pois/booth_9", headers=h, json={"hall_num": 99}).status_code == 200

    # 4) Overridden base hall -> gets hallNumber=7, boothNumber=None
    assert c.patch("/api/v1/admin/map/pois/hall_1", headers=h, json={"hall_num": 7}).status_code == 200

    by_id = {p["id"]: p for p in c.get("/api/v1/map/base").json()["pois"]}
    assert by_id["custom_booth_42"]["boothNumber"] == 42
    assert by_id["custom_booth_42"]["hallNumber"] is None

    assert by_id["custom_hall_12"]["hallNumber"] == 12
    assert by_id["custom_hall_12"]["boothNumber"] is None

    assert by_id["booth_9"]["boothNumber"] == 99
    assert by_id["booth_9"]["hallNumber"] is None

    assert by_id["hall_1"]["hallNumber"] == 7
    assert by_id["hall_1"]["boothNumber"] is None


# ---------------------------------------------------------------------------
# P2-20 (AUD04-09): Prevent poi_id collision with primary key id (pov_*)
# ---------------------------------------------------------------------------

def test_p2_20_forbids_pov_prefix_and_id_collision_on_create(env):
    c = env["client"]
    h = env["admin"]["web_headers"]

    first = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "legit_poi", "name": "Legit POI", "x": 1.0, "y": 2.0},
    )
    assert first.status_code == 201
    first_pk = first.json()["id"]
    assert first_pk.startswith("pov_")

    # Trying to pass pov_* (or uppercase POV_*) as poi_id must fail validation with 422
    for bad_pid in (first_pk, "pov_custom_123", "POV_UPPER"):
        res = c.post(
            "/api/v1/admin/map/pois",
            headers=h,
            json={"poi_id": bad_pid, "name": "Collide", "x": 3.0, "y": 4.0},
        )
        assert res.status_code == 422, f"Expected 422 for poi_id={bad_pid!r}, got {res.status_code}"

    # Even if a legacy row has a non-pov primary key id, WHERE poi_id=? OR id=? rejects collision with 409
    with env["db"]() as conn:
        conn.execute(
            "INSERT INTO map_pois_override(id,poi_id,name,short_name,category,hall_num,floor,x,y,description,partner_id,hidden,updated_at) "
            "VALUES('legacy_pk_1','legacy_poi_1','Legacy','','hall',NULL,2,0,0,'','',0,'2027-01-01T00:00:00Z')"
        )
    r_col = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"poi_id": "legacy_pk_1", "name": "Collision", "x": 5.0, "y": 6.0},
    )
    assert r_col.status_code == 409


# ---------------------------------------------------------------------------
# P2-21 (AUD04-10): _sanitize_text preserves math text after '<' while blocking XSS
# ---------------------------------------------------------------------------

def test_p2_21_sanitize_text_preserves_math_lt_and_strips_xss(env):
    c = env["client"]
    h = env["admin"]["web_headers"]

    res = _sanitize_text("Проход < 1.5 м", 200)
    assert "Проход" in res and "1.5 м" in res, f"Text after '<' was truncated: {res!r}"
    assert "<" not in res and ">" not in res

    res_both = _sanitize_text("Ширина < 2.0 и > 1.0 м", 200)
    assert "2.0 и" in res_both and "1.0 м" in res_both, f"Text between '<' and '>' was eaten: {res_both!r}"

    # Unclosed HTML/XSS tags still stripped completely
    assert _sanitize_text("Опасность <img src=x onerror=alert(1)", 200) == "Опасность"
    assert _sanitize_text("Текст </script", 200) == "Текст"
    assert _sanitize_text("Текст <!-- hidden comment", 200) == "Текст"
    assert _sanitize_text("Текст <?xml version='1.0'", 200) == "Текст"

    # End-to-end via API closure creation
    r = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": "Проход < 1.5 м", "reason": "Ограничение < 2 м", "x": 0.0, "y": 0.0},
    )
    assert r.status_code == 201
    assert "1.5 м" in r.json()["title"]
    assert "2 м" in r.json()["reason"]


# ---------------------------------------------------------------------------
# P3-03 (AUD04-12): Auth executes BEFORE strict JSON validation
# ---------------------------------------------------------------------------

def test_p3_03_auth_runs_before_strict_json_validation(env):
    c = env["client"]
    hdr_json = {"Content-Type": "application/json"}
    nan_body = '{"title":"NaN Test","x":NaN,"y":0}'
    broken_body = '{"title": broken'

    # 1) Unauthenticated -> 401 (never 422!)
    for body in (nan_body, broken_body):
        r = c.post("/api/v1/admin/map/closures", headers=hdr_json, content=body)
        assert r.status_code == 401, f"Expected 401 for unauth {body}, got {r.status_code}"

    # 2) Viewer -> 403 Read-only access (never 422!)
    r_viewer = c.post(
        "/api/v1/admin/map/closures",
        headers={**env["viewer"]["web_headers"], **hdr_json},
        content=nan_body,
    )
    assert r_viewer.status_code == 403
    assert r_viewer.json()["detail"] == "Read-only access"

    # 3) Admin cookie without CSRF -> 403 CSRF token required (never 422!)
    r_no_csrf = c.post(
        "/api/v1/admin/map/closures",
        headers={**env["admin"]["cookie_only"], **hdr_json},
        content=nan_body,
    )
    assert r_no_csrf.status_code == 403
    assert r_no_csrf.json()["detail"] == "CSRF token required"

    # 4) Organizer on admin-only /reset -> 403 Admin access required (never 422!)
    r_org_reset = c.post(
        "/api/v1/admin/map/reset",
        headers={**env["organizer"]["web_headers"], **hdr_json},
        content=nan_body,
    )
    assert r_org_reset.status_code == 403
    assert r_org_reset.json()["detail"] == "Admin access required"

    # 5) Authenticated Admin with valid CSRF -> 422 Invalid JSON payload (never 500!)
    r_admin = c.post(
        "/api/v1/admin/map/closures",
        headers={**env["admin"]["web_headers"], **hdr_json},
        content=nan_body,
    )
    assert r_admin.status_code == 422


# ---------------------------------------------------------------------------
# P2-15, P2-22, P3-04: Map Builder Script & Cross-Platform Map Assets Parity
# ---------------------------------------------------------------------------

def test_p2_15_cross_platform_map_assets_sha256_parity_and_zero_gz_in_android():
    backend_dir = REPO_ROOT / "backend" / "static" / "map"
    android_map_dir = REPO_ROOT / "composeApp" / "src" / "androidMain" / "assets" / "map"
    android_venue_event_map = REPO_ROOT / "composeApp" / "src" / "androidMain" / "assets" / "venue" / "event-map.json"
    ios_dir = REPO_ROOT / "iosApp" / "SiriusBiotech" / "Resources"
    s24_dir = REPO_ROOT / "s24-scanner-app" / "app" / "src" / "main" / "assets" / "map"

    # 0 .gz files anywhere in Android assets
    android_assets_root = REPO_ROOT / "composeApp" / "src" / "androidMain" / "assets"
    gz_files = list(android_assets_root.rglob("*.gz"))
    assert gz_files == [], f"Forbidden .gz files in Android assets: {gz_files}"

    shared_full = ("event-map.json", "floor2.bin", "meta.json", "nav2.u16", "places.json", "stairs.json", "walked.json")
    for fname in shared_full:
        ref = _sha256_file(backend_dir / fname)
        assert _sha256_file(android_map_dir / fname) == ref, f"Android map/{fname} SHA-256 mismatch vs backend"
        assert _sha256_file(ios_dir / fname) == ref, f"iOS Resources/{fname} SHA-256 mismatch vs backend"

    # Android venue/event-map.json must also be 100% synced (or absent)
    if android_venue_event_map.exists():
        assert _sha256_file(android_venue_event_map) == _sha256_file(backend_dir / "event-map.json"), (
            "composeApp/src/androidMain/assets/venue/event-map.json is stale vs backend/static/map/event-map.json"
        )

    # S24 scanner app bundled map assets must be 100% synced
    for fname in ("floor2.bin", "meta.json", "places.json"):
        assert _sha256_file(s24_dir / fname) == _sha256_file(backend_dir / fname), (
            f"s24-scanner-app assets/map/{fname} SHA-256 mismatch vs backend"
        )


def test_p2_22_booth_15_and_all_51_pois_clearance_at_least_0_90m():
    map_dir = REPO_ROOT / "backend" / "static" / "map"
    meta = json.loads((map_dir / "meta.json").read_text(encoding="utf-8"))
    places = json.loads((map_dir / "places.json").read_text(encoding="utf-8"))
    g = meta["grid"]
    res, cols, rows = float(g["res"]), int(g["cols"]), int(g["rows"])
    nav = np.fromfile(map_dir / "nav2.u16", dtype="<u2").reshape(rows, cols)

    pois = places["pois"]
    assert len(pois) == 51
    dt = ndimage.distance_transform_edt(nav > 0) * res
    for p in pois:
        r, c = p["grid"]
        clr = float(dt[r, c])
        assert clr >= 0.90 - 1e-6, f"POI {p['id']} clearance {clr:.3f}m < 0.90m (local={p['local']})"

    b15 = next(p for p in pois if p["id"] == "booth_15")
    assert b15["local"][0] < -65.5, f"booth_15 was not shifted west of wall fin: {b15['local']}"


def test_p3_04_build_script_no_hardcoded_user_paths_and_escalator_mini_present():
    script_src = (SCRIPTS_DIR / "build_biotech_floor2_map.py").read_text(encoding="utf-8")
    assert "/Users/" not in script_src, "Hardcoded /Users/ path still exists in build_biotech_floor2_map.py"
    assert "--src-dir" in script_src and "--out-dir" in script_src
    assert "SBS_MAP_SRC_DIR" in script_src and "SBS_MAP_OUT_DIR" in script_src

    map_dir = REPO_ROOT / "backend" / "static" / "map"
    meta = json.loads((map_dir / "meta.json").read_text(encoding="utf-8"))
    places = json.loads((map_dir / "places.json").read_text(encoding="utf-8"))

    # escalator_mini appears in meta.json labels
    meta_labels = meta["floors"][0]["labels"]
    assert any("Эскалатор" in str(lbl[2]) and "Постер" in str(lbl[2]) for lbl in meta_labels), (
        "escalator_mini missing from meta.json floors[0].labels"
    )

    # escalator_mini appears in room 1108 nums in places.json
    room_1108 = next(r for r in places["rooms"] if r["id"] == 1108)
    assert any("Эскалатор" in str(n) and "Постер" in str(n) for n in room_1108["nums"]), (
        "escalator_mini missing from room 1108 nums in places.json"
    )
