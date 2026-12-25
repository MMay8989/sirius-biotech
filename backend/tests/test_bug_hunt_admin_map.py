"""Adversarial Phase-1 bug-hunt test suite for Map Admin Backend & Admin Map UI.

Target files audited (read-only during Phase 1):
  - backend/map_admin_router.py
  - backend/static/admin.html
  - backend/static/admin.css
  - backend/static/admin.js

Covers:
  1. Backend Map Admin API RBAC (unauth 401, viewer 403, organizer 403 on reset, attendee 403, CSRF 403).
  2. Numeric & geometry validation (NaN, Infinity, -Infinity, radius bounds, polygons <3 / >256 / degenerate, non-numeric coords).
  3. XSS sanitization resistance across title, reason, name, short_name, description, partner_id, label.
  4. Public GET /api/v1/map/config & /api/v1/map/base filtering, revision hash monotonicity, floor isolation, zero PII/hidden-custom-POI leaks.
  5. BT-I-010 immutable admin_audit_log verification on every mutating route (1 row per mutation, 0 on rejected calls).
  6. Browser cookie-path & viewer admin-state integration with main.py.
  7. POI override merge semantics (boothNumber sync & clearing short_name/description/hall_num).
  8. Admin UI static & Node-executed behavioral checks: DOM ID/selector parity, CSP/XSS safety,
     CSRF headers on all map mutations, coordinate projection accuracy & edge cases, radius clamping,
     live edit preview, and viewer permission / session-reset isolation.
"""
from __future__ import annotations

import json
import math
import os
import re
import secrets
import shutil
import sqlite3
import subprocess
import sys
from collections import Counter
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
STATIC_DIR = BACKEND_DIR / "static"
MAP_STATIC_DIR = STATIC_DIR / "map"
ADMIN_HTML_PATH = STATIC_DIR / "admin.html"
ADMIN_CSS_PATH = STATIC_DIR / "admin.css"
ADMIN_JS_PATH = STATIC_DIR / "admin.js"

if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import main as main_mod  # noqa: E402


# ---------------------------------------------------------------------------
# Fixtures (live main.app with real map_admin_router mount & isolated SQLite DB)
# ---------------------------------------------------------------------------

@pytest.fixture
def live_env(tmp_path, monkeypatch):
    """Run against the real main.app with isolated SQLite DB and seeded admin/organizer/viewer/attendee users."""
    db_path = tmp_path / "bug_hunt_admin_map.sqlite3"
    admin_code = "AdminMapHunt_" + secrets.token_urlsafe(16)
    viewer_code = "ViewerMapHunt_" + secrets.token_urlsafe(16)

    monkeypatch.setenv("DATABASE_PATH", str(db_path))
    monkeypatch.setenv("ADMIN_CODE", admin_code)
    monkeypatch.setenv("ADMIN_VIEWER_CODE", viewer_code)
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setenv("SBS_TESTING", "1")
    monkeypatch.setattr(main_mod, "DB", str(db_path))
    monkeypatch.setattr(main_mod, "DB_PATH", str(db_path))

    main_mod.init_db()

    # Seed organizer and attendee accounts directly in people table for comprehensive RBAC testing
    org_id = "org_hunt_1"
    org_code = "OrgMapHunt_" + secrets.token_urlsafe(16)
    att_id = "att_hunt_1"
    att_code = "AttMapHunt_" + secrets.token_urlsafe(16)
    with main_mod.db() as conn:
        for uid, name, role, raw_code in (
            (org_id, "Olga Organizer", "organizer", org_code),
            (att_id, "Anton Attendee", "attendee", att_code),
        ):
            conn.execute(
                "INSERT INTO people(id, name, role, code_hash, code_key, active, deleted) "
                "VALUES(?, ?, ?, ?, ?, 1, 0)",
                (uid, name, role, main_mod.password_hash(raw_code), main_mod.credential_key(raw_code)),
            )

    def make_creds(uid: str, code: str) -> dict:
        web_tok, csrf = main_mod.issue(uid, "web")
        api_tok, _ = main_mod.issue(uid, "api")
        return {
            "id": uid,
            "code": code,
            "web_token": web_tok,
            "csrf": csrf,
            "api_token": api_tok,
            "cookie_only": {"Cookie": f"{main_mod.COOKIE}={web_tok}"},
            "web_headers": {"Cookie": f"{main_mod.COOKIE}={web_tok}", "X-CSRF-Token": csrf},
            "bearer_headers": {"Authorization": f"Bearer {api_tok}"},
        }

    creds = {
        "admin": make_creds("admin", admin_code),
        "organizer": make_creds(org_id, org_code),
        "viewer": make_creds(main_mod.VIEWER_ID, viewer_code),
        "attendee": make_creds(att_id, att_code),
    }

    with TestClient(main_mod.app, raise_server_exceptions=False) as client:
        yield {
            "client": client,
            "db": main_mod.db,
            "db_path": db_path,
            **creds,
        }


def _audit_rows(db_fn) -> list[dict]:
    with db_fn() as conn:
        rows = conn.execute("SELECT * FROM admin_audit_log ORDER BY id ASC").fetchall()
    return [dict(r) for r in rows]


def _seed_one_of_each(client: TestClient, headers: dict) -> tuple[dict, dict, dict]:
    cls = client.post(
        "/api/v1/admin/map/closures",
        headers=headers,
        json={"title": "Seed Closure", "reason": "Test", "kind": "circle", "x": 10.0, "y": 20.0, "radius_m": 4.0},
    )
    assert cls.status_code == 201, cls.text
    poi = client.post(
        "/api/v1/admin/map/pois",
        headers=headers,
        json={"poi_id": "seed_poi_1", "name": "Seed POI", "x": 5.0, "y": 15.0},
    )
    assert poi.status_code == 201, poi.text
    zone = client.post(
        "/api/v1/admin/map/zones",
        headers=headers,
        json={"label": "Seed Zone", "polygon": [[0.0, 0.0], [10.0, 0.0], [10.0, 10.0]]},
    )
    assert zone.status_code == 201, zone.text
    return cls.json(), poi.json(), zone.json()


# ---------------------------------------------------------------------------
# 1. Authentication (401) & RBAC / CSRF (403) across EVERY admin map route
# ---------------------------------------------------------------------------

def test_unauthenticated_gets_401_on_every_admin_map_route(live_env):
    c = live_env["client"]
    cls, poi, zone = _seed_one_of_each(c, live_env["admin"]["web_headers"])

    routes = [
        ("GET", "/api/v1/admin/map/state", None),
        ("POST", "/api/v1/admin/map/closures", {"title": "Unauth", "x": 0, "y": 0}),
        ("PATCH", f"/api/v1/admin/map/closures/{cls['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/closures/{cls['id']}", None),
        ("POST", "/api/v1/admin/map/pois", {"name": "Unauth", "x": 0, "y": 0}),
        ("PATCH", f"/api/v1/admin/map/pois/{poi['id']}", {"hidden": True}),
        ("DELETE", f"/api/v1/admin/map/pois/{poi['id']}", None),
        ("POST", "/api/v1/admin/map/zones", {"label": "Unauth", "polygon": [[0, 0], [5, 0], [5, 5]]}),
        ("PATCH", f"/api/v1/admin/map/zones/{zone['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/zones/{zone['id']}", None),
        ("POST", "/api/v1/admin/map/reset", None),
    ]

    before_audit = len(_audit_rows(live_env["db"]))
    for method, path, payload in routes:
        # Completely unauthenticated
        r_none = c.request(method, path, json=payload)
        assert r_none.status_code == 401, f"Expected 401 (no auth) on {method} {path}, got {r_none.status_code}"

        # Bogus Bearer token
        r_bad_bearer = c.request(method, path, headers={"Authorization": "Bearer invalid-token"}, json=payload)
        assert r_bad_bearer.status_code == 401, f"Expected 401 (bad bearer) on {method} {path}, got {r_bad_bearer.status_code}"

        # Bogus Cookie
        r_bad_cookie = c.request(
            method, path,
            headers={"Cookie": f"{main_mod.COOKIE}=bogus", "X-CSRF-Token": "bogus"},
            json=payload,
        )
        assert r_bad_cookie.status_code == 401, f"Expected 401 (bad cookie) on {method} {path}, got {r_bad_cookie.status_code}"

    assert len(_audit_rows(live_env["db"])) == before_audit


def test_viewer_gets_403_on_every_mutating_route_and_csrf_enforced(live_env):
    c = live_env["client"]
    admin = live_env["admin"]
    org = live_env["organizer"]
    viewer = live_env["viewer"]
    attendee = live_env["attendee"]

    cls, poi, zone = _seed_one_of_each(c, admin["web_headers"])
    before_audit = len(_audit_rows(live_env["db"]))

    mutations = [
        ("POST", "/api/v1/admin/map/closures", {"title": "No", "x": 1, "y": 1}),
        ("PATCH", f"/api/v1/admin/map/closures/{cls['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/closures/{cls['id']}", None),
        ("POST", "/api/v1/admin/map/pois", {"name": "No", "x": 1, "y": 1}),
        ("PATCH", f"/api/v1/admin/map/pois/{poi['id']}", {"hidden": True}),
        ("PATCH", "/api/v1/admin/map/pois/hall_1", {"x": 0.0, "y": 0.0}),
        ("DELETE", f"/api/v1/admin/map/pois/{poi['id']}", None),
        ("POST", "/api/v1/admin/map/zones", {"label": "No", "polygon": [[0, 0], [5, 0], [5, 5]]}),
        ("PATCH", f"/api/v1/admin/map/zones/{zone['id']}", {"active": False}),
        ("DELETE", f"/api/v1/admin/map/zones/{zone['id']}", None),
        ("POST", "/api/v1/admin/map/reset", None),
    ]

    for method, path, payload in mutations:
        # Viewer with Cookie + valid CSRF -> 403
        r1 = c.request(method, path, headers=viewer["web_headers"], json=payload)
        assert r1.status_code == 403, f"Viewer cookie+CSRF allowed on {method} {path}: {r1.status_code}"
        assert r1.json().get("detail") == "Read-only access"

        # Viewer with Cookie WITHOUT CSRF -> 403
        r2 = c.request(method, path, headers=viewer["cookie_only"], json=payload)
        assert r2.status_code == 403, f"Viewer cookie-only allowed on {method} {path}: {r2.status_code}"

        # Viewer with Bearer -> 403
        r3 = c.request(method, path, headers=viewer["bearer_headers"], json=payload)
        assert r3.status_code == 403, f"Viewer bearer allowed on {method} {path}: {r3.status_code}"
        assert r3.json().get("detail") == "Read-only access"

        # Attendee with Bearer -> 403
        r4 = c.request(method, path, headers=attendee["bearer_headers"], json=payload)
        assert r4.status_code == 403, f"Attendee allowed on {method} {path}: {r4.status_code}"

        # Admin cookie WITHOUT CSRF -> 403
        r5 = c.request(method, path, headers=admin["cookie_only"], json=payload)
        assert r5.status_code == 403, f"Admin cookie without CSRF allowed on {method} {path}: {r5.status_code}"

        # Admin cookie with WRONG CSRF -> 403
        r6 = c.request(method, path, headers={**admin["cookie_only"], "X-CSRF-Token": "wrong"}, json=payload)
        assert r6.status_code == 403, f"Admin cookie with wrong CSRF allowed on {method} {path}: {r6.status_code}"

    # Organizer cannot call admin-only /reset
    assert c.post("/api/v1/admin/map/reset", headers=org["web_headers"]).status_code == 403
    assert c.post("/api/v1/admin/map/reset", headers=org["bearer_headers"]).status_code == 403

    # Attendee cannot read /state either
    assert c.get("/api/v1/admin/map/state", headers=attendee["bearer_headers"]).status_code == 403

    # None of the blocked mutations wrote audit entries
    assert len(_audit_rows(live_env["db"])) == before_audit


# ---------------------------------------------------------------------------
# 2. BUG-MAP-01 [CRITICAL]: NaN / Infinity / -Infinity raw JSON -> HTTP 500 crash!
# ---------------------------------------------------------------------------

@pytest.mark.parametrize(
    "endpoint,raw_body",
    [
        ("/api/v1/admin/map/closures", '{"title":"Bad NaN X","x":NaN,"y":0}'),
        ("/api/v1/admin/map/closures", '{"title":"Bad Inf X","x":Infinity,"y":0}'),
        ("/api/v1/admin/map/closures", '{"title":"Bad -Inf Y","x":0,"y":-Infinity}'),
        ("/api/v1/admin/map/closures", '{"title":"Bad NaN R","x":0,"y":0,"radius_m":NaN}'),
        ("/api/v1/admin/map/closures", '{"title":"Bad Inf R","x":0,"y":0,"radius_m":Infinity}'),
        ("/api/v1/admin/map/closures", '{"title":"Bad Poly NaN","kind":"polygon","polygon":[[NaN,0],[1,0],[1,1]]}'),
        ("/api/v1/admin/map/pois", '{"name":"Bad POI NaN","x":NaN,"y":0}'),
        ("/api/v1/admin/map/pois", '{"name":"Bad POI Inf","x":0,"y":Infinity}'),
        ("/api/v1/admin/map/zones", '{"label":"Bad Zone NaN","polygon":[[NaN,0],[1,0],[1,1]]}'),
        ("/api/v1/admin/map/zones", '{"label":"Bad Zone Inf","polygon":[[0,0],[Infinity,0],[1,1]]}'),
    ],
)
def test_bug_map_01_nan_and_infinity_json_must_return_4xx_not_500(live_env, endpoint, raw_body):
    """BUG-MAP-01: Non-finite JSON floats (NaN/Infinity/-Infinity) crash FastAPI's 422 JSONResponse with HTTP 500."""
    c = live_env["client"]
    hdrs = {**live_env["admin"]["web_headers"], "Content-Type": "application/json"}
    resp = c.post(endpoint, headers=hdrs, content=raw_body)
    assert resp.status_code in (400, 422), (
        f"Expected 400/422 for non-finite JSON {raw_body} on POST {endpoint}, "
        f"got {resp.status_code}: {resp.text[:200]}"
    )


def test_bug_map_01_nan_infinity_on_patch_endpoints_must_not_500(live_env):
    """BUG-MAP-01 (PATCH): Non-finite JSON floats on PATCH closures/pois/zones must return 400/422, not 500."""
    c = live_env["client"]
    hdrs = {**live_env["admin"]["web_headers"], "Content-Type": "application/json"}
    cls, poi, zone = _seed_one_of_each(c, live_env["admin"]["web_headers"])

    for path, body in (
        (f"/api/v1/admin/map/closures/{cls['id']}", '{"x":NaN}'),
        (f"/api/v1/admin/map/closures/{cls['id']}", '{"radius_m":Infinity}'),
        (f"/api/v1/admin/map/pois/{poi['id']}", '{"y":-Infinity}'),
        (f"/api/v1/admin/map/zones/{zone['id']}", '{"polygon":[[0,0],[NaN,1],[1,1]]}'),
    ):
        resp = c.patch(path, headers=hdrs, content=body)
        assert resp.status_code in (400, 422), (
            f"Expected 400/422 for PATCH {path} with {body}, got {resp.status_code}: {resp.text[:200]}"
        )


# ---------------------------------------------------------------------------
# 3. Standard invalid numeric & polygon bounds + BUG-MAP-11 degenerate polygons
# ---------------------------------------------------------------------------

def test_invalid_numeric_radius_coords_and_polygons_return_422(live_env):
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    # Negative, zero, sub-minimum, >60m, non-numeric, boolean radius
    for bad_r in (-10.0, -0.1, 0.0, 0.49, 60.01, 1000.0, "5.0", "abc", True, False):
        r = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "R", "x": 0, "y": 0, "radius_m": bad_r})
        assert r.status_code == 422, f"radius_m={bad_r!r} should be 422, got {r.status_code}"

    # Non-numeric / boolean / out-of-range coordinates
    for bad_x, bad_y in (
        ("10", 0),
        (0, "abc"),
        (True, 0),
        (0, False),
        (1000.01, 0),
        (0, -1000.01),
        (None, 0),
        (0, None),
    ):
        r = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "XY", "kind": "circle", "x": bad_x, "y": bad_y})
        assert r.status_code == 422, f"coords=({bad_x!r},{bad_y!r}) should be 422, got {r.status_code}"
        rp = c.post("/api/v1/admin/map/pois", headers=h, json={"name": "P", "x": bad_x, "y": bad_y})
        assert rp.status_code == 422, f"POI coords=({bad_x!r},{bad_y!r}) should be 422, got {rp.status_code}"

    # Polygon <3 points, >256 points, non-numeric vertices, malformed polygon_json
    for bad_poly in (
        {"polygon": []},
        {"polygon": [[0, 0]]},
        {"polygon": [[0, 0], [10, 0]]},
        {"polygon": [["0", 0], [1, 0], [1, 1]]},
        {"polygon": [[0, 0], [1, "bad"], [1, 1]]},
        {"polygon": [[i, i % 3] for i in range(257)]},
        {"polygon_json": "[[0,0],[1,1]]"},
        {"polygon_json": "not-json"},
        {"polygon_json": "[[NaN,0],[1,0],[1,1]]"},
        {"polygon_json": "[[Infinity,0],[1,0],[1,1]]"},
    ):
        rc = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "Poly", "kind": "polygon", **bad_poly})
        assert rc.status_code == 422, f"Closure bad poly {bad_poly!r} got {rc.status_code}"
        rz = c.post("/api/v1/admin/map/zones", headers=h, json={"label": "Zone", **bad_poly})
        assert rz.status_code == 422, f"Zone bad poly {bad_poly!r} got {rz.status_code}"


def test_bug_map_11_degenerate_zero_area_polygons_rejected(live_env):
    """BUG-MAP-11: Identical-point or strictly collinear zero-area polygons should be rejected with 422."""
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    for degen in (
        [[0.0, 0.0], [0.0, 0.0], [0.0, 0.0]],
        [[0.0, 0.0], [5.0, 5.0], [10.0, 10.0]],
    ):
        rc = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "Degen", "kind": "polygon", "polygon": degen})
        assert rc.status_code == 422, f"Degenerate closure polygon {degen} was accepted with {rc.status_code}"
        rz = c.post("/api/v1/admin/map/zones", headers=h, json={"label": "Degen", "polygon": degen})
        assert rz.status_code == 422, f"Degenerate zone polygon {degen} was accepted with {rz.status_code}"


# ---------------------------------------------------------------------------
# 4. BUG-MAP-02 [HIGH]: XSS sanitizer bypasses in _sanitize_text & partner_id
# ---------------------------------------------------------------------------

@pytest.mark.parametrize(
    "payload",
    [
        "<img src=x onerror=alert(1)",
        "<svg/onload=alert(1)",
        "<script>alert(1)</script >",
        "<script>alert(1)</script\n>",
        "<script>alert(1)",
        '<img alt=">" onerror=alert(1)>',
        "<img<script></script> src=x onerror=alert(1)",
        "<style>body{background:url(javascript:alert(1))}</style >",
    ],
)
def test_bug_map_02_xss_payloads_never_stored_or_exposed_in_public_config(live_env, payload):
    """BUG-MAP-02: Unclosed tags, </script > whitespace, tag reconstruction, and quoted '>' bypass _sanitize_text()."""
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    # 1) Closure title + reason
    r_cls = c.post(
        "/api/v1/admin/map/closures",
        headers=h,
        json={"title": payload, "reason": payload, "kind": "circle", "x": 1.0, "y": 2.0, "radius_m": 3.0},
    )
    if r_cls.status_code == 201:
        body = r_cls.json()
        for fld in ("title", "reason"):
            val = body[fld]
            low = val.lower()
            assert "<" not in val and ">" not in val, f"Raw angle bracket leaked in closure.{fld}: {val!r}"
            assert "onerror" not in low and "onload" not in low and "alert(1)" not in low and "javascript:" not in low, (
                f"XSS payload survived in closure.{fld}: {val!r} (from {payload!r})"
            )

    # 2) POI name + description + partner_id
    r_poi = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={"name": payload, "description": payload, "partner_id": payload, "x": 1.0, "y": 2.0},
    )
    if r_poi.status_code == 201:
        body = r_poi.json()
        for fld in ("name", "description", "partner_id"):
            val = body[fld]
            low = val.lower()
            assert "<" not in val and ">" not in val, f"Raw angle bracket leaked in poi.{fld}: {val!r}"
            assert "onerror" not in low and "onload" not in low and "alert(1)" not in low and "javascript:" not in low, (
                f"XSS payload survived in poi.{fld}: {val!r} (from {payload!r})"
            )

    # 3) Masked zone label
    r_zone = c.post(
        "/api/v1/admin/map/zones",
        headers=h,
        json={"label": payload, "polygon": [[0, 0], [5, 0], [5, 5]]},
    )
    if r_zone.status_code == 201:
        val = r_zone.json()["label"]
        low = val.lower()
        assert "<" not in val and ">" not in val, f"Raw angle bracket leaked in zone.label: {val!r}"
        assert "onerror" not in low and "onload" not in low and "alert(1)" not in low and "javascript:" not in low, (
            f"XSS payload survived in zone.label: {val!r} (from {payload!r})"
        )

    # Double-check public config never contains unescaped HTML/script fragments
    pub_raw = c.get("/api/v1/map/config").text.lower()
    assert "<img" not in pub_raw and "<svg" not in pub_raw and "<script" not in pub_raw
    assert "onerror=" not in pub_raw and "onload=" not in pub_raw and "javascript:alert" not in pub_raw


# ---------------------------------------------------------------------------
# 5. Public /api/v1/map/config & /api/v1/map/base invariants + BUG-MAP-04/05/06
# ---------------------------------------------------------------------------

def test_public_config_excludes_inactive_changes_revision_on_every_mutation_and_has_zero_pii(live_env):
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    cfg0 = c.get("/api/v1/map/config").json()
    revs = [cfg0["revision"]]
    assert cfg0["closures"] == []
    assert cfg0["masked_zones"] == []

    # Active vs inactive closures & zones
    c_act = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "Act", "x": 1, "y": 2, "active": True}).json()
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    c_inact = c.post("/api/v1/admin/map/closures", headers=h, json={"title": "Inact", "x": 3, "y": 4, "active": False}).json()
    cfg_after_inact = c.get("/api/v1/map/config").json()
    assert [x["id"] for x in cfg_after_inact["closures"]] == [c_act["id"]]

    z_act = c.post("/api/v1/admin/map/zones", headers=h, json={"label": "ZAct", "polygon": [[0, 0], [5, 0], [5, 5]], "active": True}).json()
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    z_inact = c.post("/api/v1/admin/map/zones", headers=h, json={"label": "ZInact", "polygon": [[10, 0], [15, 0], [15, 5]], "active": False}).json()
    cfg_z = c.get("/api/v1/map/config").json()
    assert [x["id"] for x in cfg_z["masked_zones"]] == [z_act["id"]]

    # Mutate closure, create/patch/delete POI, mutate/delete zone, delete closure, reset -> revision changes immediately each time
    c.patch(f"/api/v1/admin/map/closures/{c_act['id']}", headers=h, json={"radius_m": 9.0})
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    poi = c.post("/api/v1/admin/map/pois", headers=h, json={"name": "Rev POI", "x": 12, "y": 14}).json()
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    c.patch(f"/api/v1/admin/map/pois/{poi['id']}", headers=h, json={"x": 18.0})
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    c.delete(f"/api/v1/admin/map/pois/{poi['id']}", headers=h)
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    c.patch(f"/api/v1/admin/map/zones/{z_act['id']}", headers=h, json={"label": "ZAct2"})
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    # Zero PII / admin fields / secrets anywhere in public config or public base
    for pub_url in ("/api/v1/map/config", "/api/map/config", "/api/v1/map/base"):
        resp = c.get(pub_url)
        assert resp.status_code == 200
        raw = resp.text
        data = resp.json()
        for cls_item in data["closures"]:
            assert "created_by" not in cls_item
            assert "created_at" not in cls_item
        for secret_str in (
            live_env["admin"]["code"],
            live_env["viewer"]["code"],
            live_env["admin"]["csrf"],
            live_env["admin"]["web_token"],
            live_env["admin"]["api_token"],
            "Olga Organizer",
            "Anton Attendee",
            "org_hunt_1",
        ):
            assert secret_str not in raw, f"Sensitive data {secret_str!r} leaked in {pub_url}"

    # Delete & Reset also immediately change revision
    c.delete(f"/api/v1/admin/map/zones/{z_act['id']}", headers=h)
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]

    c.post("/api/v1/admin/map/reset", headers=h)
    revs.append(c.get("/api/v1/map/config").json()["revision"])
    assert revs[-1] != revs[-2]


def test_bug_map_04_default_floor_config_and_base_must_not_leak_other_floors(live_env):
    """BUG-MAP-04: GET /api/v1/map/config (default floor=2) leaks floor=1 items & disagrees with ?floor=2."""
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    c.post("/api/v1/admin/map/closures", headers=h, json={"title": "F1 Block", "floor": 1, "x": 1, "y": 1, "active": True})
    c.post("/api/v1/admin/map/pois", headers=h, json={"name": "F1 POI", "floor": 1, "x": 2, "y": 2})
    c.post("/api/v1/admin/map/zones", headers=h, json={"label": "F1 Zone", "floor": 1, "polygon": [[0, 0], [5, 0], [5, 5]], "active": True})

    cfg_default = c.get("/api/v1/map/config").json()
    cfg_f2 = c.get("/api/v1/map/config?floor=2").json()

    assert cfg_default["floor"] == 2 and cfg_f2["floor"] == 2
    assert cfg_default["closures"] == cfg_f2["closures"] == [], (
        f"Default /api/v1/map/config (floor=2) leaked non-floor-2 closures: {cfg_default['closures']}"
    )
    assert cfg_default["pois_override"] == cfg_f2["pois_override"] == []
    assert cfg_default["masked_zones"] == cfg_f2["masked_zones"] == []
    assert cfg_default["revision"] == cfg_f2["revision"]

    # Also check /api/v1/map/base?floor=1 does not return Floor-2 base POIs from places.json
    base_f1 = c.get("/api/v1/map/base?floor=1").json()
    assert base_f1["floor"] == 1
    wrong_floor_pois = [p for p in base_f1["pois"] if p.get("floor") != 1]
    assert wrong_floor_pois == [], (
        f"GET /api/v1/map/base?floor=1 leaked {len(wrong_floor_pois)} POIs from other floors"
    )


def test_bug_map_05_hidden_custom_poi_must_not_leak_in_public_config(live_env):
    """BUG-MAP-05: A custom (non-base) POI created with hidden=True leaks its name/description/coords in public /api/v1/map/config."""
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    r = c.post(
        "/api/v1/admin/map/pois",
        headers=h,
        json={
            "poi_id": "custom_vip_staff_room",
            "name": "Секретный штаб оргкомитета",
            "description": "Только для внутреннего персонала",
            "x": 12.0,
            "y": 34.0,
            "hidden": True,
        },
    )
    assert r.status_code == 201

    cfg = c.get("/api/v1/map/config").json()
    base = c.get("/api/v1/map/base").json()
    assert "custom_vip_staff_room" not in {p["poi_id"] for p in cfg["pois_override"]}, (
        "Hidden custom POI leaked into public /api/v1/map/config pois_override!"
    )
    assert "Секретный штаб оргкомитета" not in json.dumps(cfg, ensure_ascii=False)
    assert "Секретный штаб оргкомитета" not in json.dumps(base, ensure_ascii=False)


def test_bug_map_06_booth_number_override_and_clearing_fields_on_base_poi(live_env):
    """BUG-MAP-06: Updating booth_9's hall_num leaves stale boothNumber=9; clearing short_name/description/hall_num keeps old base values."""
    c = live_env["client"]
    h = live_env["admin"]["web_headers"]

    # 1) Updating booth_9 number to 99 must update boothNumber in merged /api/v1/map/base
    r1 = c.patch("/api/v1/admin/map/pois/booth_9", headers=h, json={"hall_num": 99})
    assert r1.status_code == 200
    base1 = c.get("/api/v1/map/base").json()
    b9 = next(p for p in base1["pois"] if p["id"] == "booth_9")
    assert b9.get("boothNumber") == 99, (
        f"Merged booth_9 has stale boothNumber={b9.get('boothNumber')} after updating hall_num=99"
    )

    # 2) Clearing short_name, description, and hall_num on booth_9 must actually clear them in merged output
    r2 = c.patch(
        "/api/v1/admin/map/pois/booth_9",
        headers=h,
        json={"short_name": "", "description": "", "hall_num": None},
    )
    assert r2.status_code == 200
    base2 = c.get("/api/v1/map/base").json()
    b9_2 = next(p for p in base2["pois"] if p["id"] == "booth_9")
    assert b9_2.get("shortName") == "", f"Clearing short_name left stale shortName={b9_2.get('shortName')!r}"
    assert b9_2.get("subtitle") == "", f"Clearing description left stale subtitle={b9_2.get('subtitle')!r}"
    assert b9_2.get("hallNumber") is None and b9_2.get("boothNumber") is None, (
        f"Clearing hall_num left stale hallNumber={b9_2.get('hallNumber')!r} / boothNumber={b9_2.get('boothNumber')!r}"
    )


# ---------------------------------------------------------------------------
# 6. BT-I-010: Every single mutation writes exactly 1 immutable audit row
# ---------------------------------------------------------------------------

def test_bt_i_010_every_map_mutation_writes_exact_immutable_audit_entry(live_env):
    c = live_env["client"]
    h_org = live_env["organizer"]["web_headers"]
    h_adm = live_env["admin"]["web_headers"]

    start_len = len(_audit_rows(live_env["db"]))

    # All 10 mutating endpoints in order
    cls = c.post("/api/v1/admin/map/closures", headers=h_org, json={"title": "Audit C", "x": 1, "y": 2}).json()
    c.patch(f"/api/v1/admin/map/closures/{cls['id']}", headers=h_org, json={"radius_m": 6.0})
    c.delete(f"/api/v1/admin/map/closures/{cls['id']}", headers=h_org)

    poi = c.post("/api/v1/admin/map/pois", headers=h_org, json={"name": "Audit P", "x": 3, "y": 4}).json()
    c.patch(f"/api/v1/admin/map/pois/{poi['id']}", headers=h_org, json={"name": "Audit P2"})
    c.patch("/api/v1/admin/map/pois/hall_1", headers=h_org, json={"x": -130.0})
    c.delete(f"/api/v1/admin/map/pois/{poi['id']}", headers=h_org)

    zone = c.post("/api/v1/admin/map/zones", headers=h_org, json={"label": "Audit Z", "polygon": [[0, 0], [5, 0], [5, 5]]}).json()
    c.patch(f"/api/v1/admin/map/zones/{zone['id']}", headers=h_org, json={"label": "Audit Z2"})
    c.delete(f"/api/v1/admin/map/zones/{zone['id']}", headers=h_org)

    c.post("/api/v1/admin/map/reset", headers=h_adm)

    new_rows = _audit_rows(live_env["db"])[start_len:]
    expected_actions = [
        ("map.closure.create", "map_closure", live_env["organizer"]["id"], "organizer"),
        ("map.closure.update", "map_closure", live_env["organizer"]["id"], "organizer"),
        ("map.closure.delete", "map_closure", live_env["organizer"]["id"], "organizer"),
        ("map.poi.create", "map_poi", live_env["organizer"]["id"], "organizer"),
        ("map.poi.update", "map_poi", live_env["organizer"]["id"], "organizer"),
        ("map.poi.update", "map_poi", live_env["organizer"]["id"], "organizer"),
        ("map.poi.delete", "map_poi", live_env["organizer"]["id"], "organizer"),
        ("map.zone.create", "map_masked_zone", live_env["organizer"]["id"], "organizer"),
        ("map.zone.update", "map_masked_zone", live_env["organizer"]["id"], "organizer"),
        ("map.zone.delete", "map_masked_zone", live_env["organizer"]["id"], "organizer"),
        ("map.reset", "map", "admin", "admin"),
    ]
    assert len(new_rows) == len(expected_actions), (
        f"Expected exactly {len(expected_actions)} audit rows (no missing/duplicates), got {len(new_rows)}: "
        f"{[r['action'] for r in new_rows]}"
    )
    for row, (exp_act, exp_type, exp_actor, exp_role) in zip(new_rows, expected_actions):
        assert row["action"] == exp_act
        assert row["target_type"] == exp_type
        assert row["actor_id"] == exp_actor
        assert row["actor_role"] == exp_role
        assert row["target_id"]
        assert row["created_at"]

    # Confirm append-only SQLite immutability triggers block UPDATE & DELETE (BT-I-010)
    with live_env["db"]() as conn:
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("UPDATE admin_audit_log SET action='tampered' WHERE id=?", (new_rows[0]["id"],))
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("DELETE FROM admin_audit_log WHERE id=?", (new_rows[0]["id"],))


# ---------------------------------------------------------------------------
# 7. BUG-MAP-03 [HIGH]: Real browser /admin/login cookie session vs map state
# ---------------------------------------------------------------------------

def test_bug_map_03_web_admin_cookie_session_can_read_map_state_without_bearer(live_env):
    """BUG-MAP-03: /admin/login sets sbs_admin cookie with Path=/admin, so browser sessions fail with 401
    on /api/v1/admin/map/state after page reload (no Bearer) and viewers cannot read admin map state at all.
    """
    # Admin browser session (only /admin/login, NO /api/v1/auth/login!)
    with TestClient(main_mod.app) as browser_admin:
        r_login = browser_admin.post("/admin/login", json={"code": live_env["admin"]["code"]})
        assert r_login.status_code == 200
        r_v1 = browser_admin.get("/api/v1/admin/map/state")
        r_alias = browser_admin.get("/admin/api/map/state")
        assert 200 in (r_v1.status_code, r_alias.status_code), (
            f"Admin browser cookie session failed to read map state: "
            f"/api/v1/admin/map/state -> {r_v1.status_code}, /admin/api/map/state -> {r_alias.status_code}"
        )

    # Viewer browser session (viewer is blocked from /api/v1/auth/login with 403 Panel-only account!)
    with TestClient(main_mod.app) as browser_viewer:
        r_vlogin = browser_viewer.post("/admin/login", json={"code": live_env["viewer"]["code"]})
        assert r_vlogin.status_code == 200
        rv_v1 = browser_viewer.get("/api/v1/admin/map/state")
        rv_alias = browser_viewer.get("/admin/api/map/state")
        assert 200 in (rv_v1.status_code, rv_alias.status_code), (
            f"Viewer browser cookie session failed to read admin map state: "
            f"/api/v1/admin/map/state -> {rv_v1.status_code}, /admin/api/map/state -> {rv_alias.status_code}"
        )


# ---------------------------------------------------------------------------
# 8. Admin UI Static Integrity (HTML/CSS/JS ID parity, selectors, CSP, CSRF)
# ---------------------------------------------------------------------------

def test_admin_ui_dom_ids_selectors_csp_and_syntax_integrity():
    html = ADMIN_HTML_PATH.read_text(encoding="utf-8")
    css = ADMIN_CSS_PATH.read_text(encoding="utf-8")
    js = ADMIN_JS_PATH.read_text(encoding="utf-8")

    # 1) Valid JavaScript syntax
    if shutil.which("node"):
        proc = subprocess.run(["node", "--check", str(ADMIN_JS_PATH)], capture_output=True, text=True)
        assert proc.returncode == 0, f"admin.js syntax error: {proc.stderr}"

    # 2) Zero duplicate IDs in admin.html
    all_html_ids = re.findall(r'\bid="([^"]+)"', html)
    dups = [k for k, v in Counter(all_html_ids).items() if v > 1]
    assert dups == [], f"Duplicate IDs in admin.html: {dups}"
    html_id_set = set(all_html_ids)

    # 3) EVERY $('...') and getElementById('...') in admin.js matches a real ID in admin.html
    js_id_refs = re.findall(r'(?:\$|getElementById)\(\s*[\'"]([^\'"]+)[\'"]\s*\)', js)
    missing_ids = sorted(set(js_id_refs) - html_id_set)
    assert missing_ids == [], f"admin.js references non-existent HTML IDs: {missing_ids}"

    # 4) EVERY [data-*] selector in admin.js matches a real data-* attribute in admin.html
    html_data_attrs = set(re.findall(r"\b(data-[a-z-]+)=", html))
    js_data_attrs = set(re.findall(r"\[(data-[a-z-]+)\]", js))
    assert js_data_attrs <= html_data_attrs, f"Missing data-* attrs in admin.html: {js_data_attrs - html_data_attrs}"

    # 5) Strict CSP compliance: zero inline style=, zero on*= attributes, zero .style. mutations, zero XSS DOM sinks
    assert not re.search(r"\bstyle=", html), "Inline style= attribute violates CSP style-src 'self'"
    assert not re.search(r"\bon[a-z]+\s*=", html), "Inline on*= handler violates CSP script-src 'self'"
    assert not re.search(r"\.style\.[a-zA-Z]+", js), "JS .style.* mutation violates strict CSP"
    for sink in (r"\binnerHTML\b", r"\bouterHTML\b", r"\binsertAdjacentHTML\b", r"\bdocument\.write\b", r"\beval\("):
        assert not re.search(sink, js), f"Forbidden XSS sink {sink} found in admin.js"

    # 6) Every /static/... asset referenced by admin.html / admin.css / admin.js exists on disk
    for fname, content in (("admin.html", html), ("admin.css", css), ("admin.js", js)):
        for m in re.finditer(r"/static/([^\"')\s?]+)", content):
            rel = m.group(1)
            assert (STATIC_DIR / rel).exists(), f"Missing static asset /static/{rel} referenced in {fname}"

    # 7) Every map editor POST/PATCH/DELETE request in admin.js goes through v1Api/api (sending X-CSRF-Token)
    map_mut_lines = [
        (idx, line.strip())
        for idx, line in enumerate(js.splitlines(), 1)
        if ("/map/" in line) and any(m in line for m in ("'POST'", '"POST"', "'PATCH'", '"PATCH"', "'DELETE'", '"DELETE"'))
    ]
    assert len(map_mut_lines) >= 12, f"Expected >=12 map mutation call sites in admin.js, found {len(map_mut_lines)}"
    for lineno, line in map_mut_lines:
        assert ("v1Api(" in line or "api(" in line), (
            f"Map mutation on admin.js:{lineno} bypasses CSRF-enforcing v1Api()/api(): {line}"
        )
    # Confirm v1Api sets X-CSRF-Token header
    v1_body = js[js.index("async function v1Api("):js.index("function showWorkspace(")]
    assert "headers['X-CSRF-Token'] = csrf" in v1_body or 'headers["X-CSRF-Token"] = csrf' in v1_body


# ---------------------------------------------------------------------------
# 9. Node-executed behavioral tests of admin.js (CSRF, Math, Radius, Preview, Viewer)
# ---------------------------------------------------------------------------

def _run_node_admin_harness(test_body_js: str) -> dict:
    """Load real backend/static/admin.js into a lightweight Node DOM harness and run assertions."""
    if not shutil.which("node"):
        pytest.skip("Node.js not available")

    harness = f"""
const fs = require('fs');
const vm = require('vm');

const html = fs.readFileSync({json.dumps(str(ADMIN_HTML_PATH))}, 'utf8');
const jsSource = fs.readFileSync({json.dumps(str(ADMIN_JS_PATH))}, 'utf8');

class MockClassList {{
  constructor(initial = '') {{
    this._set = new Set(initial.split(/\\s+/).filter(Boolean));
  }}
  add(...cls) {{ cls.forEach(c => this._set.add(c)); }}
  remove(...cls) {{ cls.forEach(c => this._set.delete(c)); }}
  toggle(c, force) {{
    if (force === undefined) {{
      if (this._set.has(c)) {{ this._set.delete(c); return false; }}
      this._set.add(c); return true;
    }}
    if (force) this._set.add(c); else this._set.delete(c);
    return Boolean(force);
  }}
  contains(c) {{ return this._set.has(c); }}
}}

const canvasDrawLog = [];

class MockCanvasCtx {{
  constructor() {{}}
  setTransform() {{}}
  save() {{}}
  restore() {{}}
  beginPath() {{ canvasDrawLog.push({{op: 'beginPath'}}); }}
  closePath() {{}}
  moveTo(x, y) {{}}
  lineTo(x, y) {{}}
  arc(x, y, r) {{ canvasDrawLog.push({{op: 'arc', x, y, r}}); }}
  roundRect() {{}}
  fill() {{}}
  stroke() {{}}
  clip() {{}}
  translate() {{}}
  rotate() {{}}
  setLineDash() {{}}
  fillRect() {{}}
  drawImage() {{}}
  fillText() {{}}
  measureText(t) {{ return {{width: String(t || '').length * 7}}; }}
}}

class MockElement {{
  constructor(tag, attrs = {{}}) {{
    this.tagName = tag.toUpperCase();
    this.id = attrs.id || '';
    this.type = attrs.type || '';
    this.value = attrs.value !== undefined ? String(attrs.value) : '';
    this.min = attrs.min || '';
    this.max = attrs.max || '';
    this.step = attrs.step || '';
    this.checked = 'checked' in attrs;
    this.hidden = 'hidden' in attrs;
    this.disabled = 'disabled' in attrs;
    this.readOnly = 'readonly' in attrs;
    this.textContent = '';
    this.dataset = {{}};
    this.attributes = {{...attrs}};
    for (const [k, v] of Object.entries(attrs)) {{
      if (k.startsWith('data-')) {{
        const camel = k.slice(5).replace(/-([a-z])/g, (_, ch) => ch.toUpperCase());
        this.dataset[camel] = v;
      }}
    }}
    this.classList = new MockClassList(attrs.class || '');
    this.children = [];
    this.parentElement = null;
    this._listeners = {{}};
    this.options = [];
    this.width = 800;
    this.height = 600;
    this._ctx = this.tagName === 'CANVAS' ? new MockCanvasCtx() : null;
  }}
  get childElementCount() {{ return this.children.length; }}
  get firstChild() {{ return this.children[0] || null; }}
  get lastElementChild() {{ return this.children[this.children.length - 1] || null; }}
  append(...nodes) {{
    for (const n of nodes) {{
      if (n && typeof n === 'object') {{
        n.parentElement = this;
        this.children.push(n);
        if (this.tagName === 'SELECT' && n.tagName === 'OPTION') this.options.push(n);
      }}
    }}
  }}
  prepend(...nodes) {{ this.children.unshift(...nodes); }}
  replaceChildren(...nodes) {{
    this.children = [];
    if (this.tagName === 'SELECT') this.options = [];
    this.append(...nodes);
  }}
  insertBefore(node, ref) {{
    const i = this.children.indexOf(ref);
    if (i >= 0) this.children.splice(i, 0, node); else this.children.push(node);
  }}
  remove() {{
    if (this.parentElement) {{
      const i = this.parentElement.children.indexOf(this);
      if (i >= 0) this.parentElement.children.splice(i, 1);
    }}
  }}
  add(opt) {{ this.append(opt); }}
  addEventListener(type, fn) {{ (this._listeners[type] ||= []).push(fn); }}
  dispatch(type, evt = {{}}) {{
    const e = {{
      type, target: this, preventDefault() {{}}, stopPropagation() {{}},
      clientX: 0, clientY: 0, button: 0, pointerId: 1, deltaY: 0,
      ...evt,
    }};
    if (type === 'submit' && typeof this.onsubmit === 'function') this.onsubmit(e);
    if (type === 'click' && typeof this.onclick === 'function') this.onclick(e);
    if (type === 'input' && typeof this.oninput === 'function') this.oninput(e);
    if (type === 'change' && typeof this.onchange === 'function') this.onchange(e);
    for (const fn of (this._listeners[type] || [])) fn(e);
  }}
  setAttribute(k, v) {{ this.attributes[k] = String(v); }}
  getAttribute(k) {{ return this.attributes[k] ?? null; }}
  removeAttribute(k) {{ delete this.attributes[k]; }}
  focus() {{}}
  close() {{}}
  showModal() {{}}
  scrollIntoView() {{}}
  setPointerCapture() {{}}
  getBoundingClientRect() {{ return {{left: 0, top: 0, width: 800, height: 600}}; }}
  getContext(kind) {{ return this._ctx; }}
  reset() {{}}
  contains(other) {{ return other === this || this.children.some(c => c.contains && c.contains(other)); }}
  querySelectorAll(sel) {{
    const parts = sel.split(',').map(s => s.trim());
    const out = [];
    const walk = node => {{
      for (const ch of node.children) {{
        if (parts.some(p => matchesSelector(ch, p))) out.push(ch);
        walk(ch);
      }}
    }};
    walk(this);
    return out;
  }}
  querySelector(sel) {{ return this.querySelectorAll(sel)[0] || null; }}
}}

function matchesSelector(el, sel) {{
  if (sel.startsWith('[') && sel.endsWith(']')) {{
    const attr = sel.slice(1, -1);
    return attr in el.attributes;
  }}
  if (sel.startsWith('.')) return el.classList.contains(sel.slice(1));
  return el.tagName === sel.toUpperCase();
}}

// Parse admin.html into MockElement tree (preserving hierarchy for forms & selects!)
const allElements = [];
const byId = new Map();
const root = new MockElement('body');
const stack = [root];
const voidTags = new Set(['meta','link','img','input','br','hr','source','area','base','col','embed','param','track','wbr']);
const tagRe = /<(\\/)?([a-zA-Z0-9-]+)([^>]*)>/g;
let m;
while ((m = tagRe.exec(html)) !== null) {{
  const closing = Boolean(m[1]);
  const tag = m[2].toLowerCase();
  const attrStr = m[3] || '';
  if (closing) {{
    for (let i = stack.length - 1; i >= 1; i--) {{
      if (stack[i].tagName.toLowerCase() === tag) {{
        stack.length = i;
        break;
      }}
    }}
    continue;
  }}
  const attrs = {{}};
  const aRe = /([a-zA-Z0-9_-]+)(?:="([^"]*)")?/g;
  let am;
  while ((am = aRe.exec(attrStr)) !== null) {{
    attrs[am[1]] = am[2] !== undefined ? am[2] : '';
  }}
  const node = new MockElement(tag, attrs);
  stack[stack.length - 1].append(node);
  allElements.push(node);
  if (node.id) byId.set(node.id, node);
  if (!voidTags.has(tag) && !attrStr.trim().endsWith('/')) {{
    stack.push(node);
  }}
}}

// Make input[type="range"] clamp .value just like a real browser HTMLInputElement!
const radiusEl = byId.get('closure-radius');
if (radiusEl) {{
  let _rval = radiusEl.value || '4.0';
  Object.defineProperty(radiusEl, 'value', {{
    get() {{ return _rval; }},
    set(v) {{
      const min = parseFloat(this.min);
      const max = parseFloat(this.max);
      let n = parseFloat(v);
      if (!Number.isFinite(n)) n = min;
      if (Number.isFinite(min)) n = Math.max(min, n);
      if (Number.isFinite(max)) n = Math.min(max, n);
      _rval = String(n);
    }}
  }});
}}

const fetchCalls = [];
let mockFetchImpl = async (url, opts) => ({{
  ok: true,
  status: 200,
  headers: {{ get: () => null }},
  json: async () => ({{ok: true, id: 'cls_new', poi_id: 'poi_new'}}),
}});

const storage = new Map();
const docListeners = {{}};
const sandbox = {{
  console,
  Math,
  Date,
  Number,
  String,
  Boolean,
  Array,
  Object,
  Map,
  Set,
  WeakMap,
  JSON,
  URLSearchParams,
  Intl,
  Promise,
  Error,
  RegExp,
  parseFloat,
  parseInt,
  isNaN,
  isFinite,
  encodeURIComponent,
  setTimeout: (fn, ms = 0) => (ms <= 50 ? setTimeout(fn, ms) : 1),
  clearTimeout: (id) => {{ if (typeof id !== 'number') clearTimeout(id); }},
  requestAnimationFrame: (fn) => {{ fn(); return 1; }},
  confirm: () => true,
  prompt: () => '',
  FormData: class {{}},
  Option: function(text, value) {{ const o = new MockElement('option', {{value}}); o.textContent = text; return o; }},
  Image: class {{
    constructor() {{ this.naturalWidth = 0; this.naturalHeight = 0; }}
    set src(v) {{ this._src = v; }}
    get src() {{ return this._src; }}
  }},
  sessionStorage: {{
    getItem: k => storage.has(k) ? storage.get(k) : null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
  }},
  document: {{
    visibilityState: 'visible',
    activeElement: null,
    getElementById: id => byId.get(id) || null,
    querySelectorAll: sel => root.querySelectorAll(sel),
    querySelector: sel => root.querySelector(sel),
    createElement: tag => new MockElement(tag),
    createTextNode: txt => ({{textContent: txt}}),
    addEventListener: (t, fn) => (docListeners[t] ||= []).push(fn),
  }},
  window: {{
    scrollY: 0,
    devicePixelRatio: 1,
    addEventListener: () => {{}},
  }},
  fetch: async (url, opts = {{}}) => {{
    fetchCalls.push({{url, method: opts.method || 'GET', headers: opts.headers || {{}}, body: opts.body}});
    return await mockFetchImpl(url, opts);
  }},
  __byId: byId,
  __fetchCalls: fetchCalls,
  __canvasDrawLog: canvasDrawLog,
  __setMockFetch: fn => {{ mockFetchImpl = fn; }},
  __getDocListeners: () => docListeners,
}};
sandbox.globalThis = sandbox;
sandbox.self = sandbox;

// Expose internal helper hooks inside mapEditor for direct white-box verification
const instrumented = jsSource.replace(
  "return {{init, fetchMapState, applyState, syncPermissions, resetSession, fitView}};",
  "return {{init, fetchMapState, applyState, syncPermissions, resetSession, fitView, editClosure, selectPoi, editZone, localToImg, imgToLocal, localToCanvas, isFusedProjection, getDisplayRotRad, poiLocalXY, handleCanvasClick, draw, setImageForTest: (w, h) => {{ image = {{naturalWidth: w, naturalHeight: h}}; imageReady = true; }}, getState: () => state }};"
);

vm.createContext(sandbox);
vm.runInContext(instrumented, sandbox);

const testRunner = `
  (async () => {{
    try {{
      const result = await (async () => {{
        {test_body_js}
      }})();
      __done({{ok: true, result}});
    }} catch (err) {{
      __done({{ok: false, error: err.message, stack: err.stack}});
    }}
  }})();
`;

sandbox.__done = payload => {{
  process.stdout.write(JSON.stringify(payload));
  if (!payload.ok) process.exitCode = 1;
}};
vm.runInContext(testRunner, sandbox);
"""
    proc = subprocess.run(["node", "-e", harness], capture_output=True, text=True, timeout=15)
    assert proc.stdout, f"Node harness produced no stdout. stderr={proc.stderr}"
    parsed = json.loads(proc.stdout)
    if not parsed.get("ok"):
        pytest.fail(f"Node admin.js test failed: {parsed.get('error')}\n{parsed.get('stack')}")
    return parsed.get("result") or {}


def test_admin_ui_csrf_header_sent_on_every_map_mutation_dynamically():
    """Dynamically execute closure/POI/zone POST/PATCH/DELETE and reset in admin.js and assert X-CSRF-Token on EVERY call."""
    res = _run_node_admin_harness("""
      csrf = 'csrf-token-secret-xyz';
      sessionStorage.setItem('sbs_admin_api_token', 'bearer-abc');
      showWorkspace({id: 'admin', name: 'Main Admin', role: 'admin'});
      mapEditor.applyState({
        revision: 'rev1',
        floor: 2,
        meta: {center: [200, 110], grid: {x0: -150, y1: 480, res: 0.3, cols: 2334, rows: 2467}},
        event_map: {coordinateFrame: {pdfDisplayRotationDeg: -17.6}},
        merged_places: [{id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'}],
        pois_override: [{id: 'pov_1', poi_id: 'hall_1'}],
        closures: [{id: 'cls_1', title: 'C1', reason: '', kind: 'circle', x: 10, y: 20, radius_m: 4, active: true}],
        masked_zones: [{id: 'mzn_1', label: 'Z1', polygon: [[0,0],[5,0],[5,5]], active: true}],
      });
      __fetchCalls.length = 0;

      // 1) POST closure
      __byId.get('closure-title').value = 'New Block';
      __byId.get('closure-x').value = '10';
      __byId.get('closure-y').value = '20';
      __byId.get('closure-form').dispatch('submit');
      await new Promise(r => setTimeout(r, 10));

      // 2) PATCH + DELETE closure
      mapEditor.editClosure({id: 'cls_1', title: 'C1', reason: '', kind: 'circle', x: 10, y: 20, radius_m: 4, active: true});
      __byId.get('closure-form').dispatch('submit');
      await new Promise(r => setTimeout(r, 10));
      mapEditor.editClosure({id: 'cls_1', title: 'C1', reason: '', kind: 'circle', x: 10, y: 20, radius_m: 4, active: true});
      __byId.get('closure-delete').dispatch('click');
      await new Promise(r => setTimeout(r, 10));

      // 3) PATCH + DELETE POI
      mapEditor.selectPoi({id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'});
      __byId.get('poi-form').dispatch('submit');
      await new Promise(r => setTimeout(r, 10));
      mapEditor.applyState({
        revision: 'rev1', floor: 2, meta: null, event_map: null,
        merged_places: [{id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'}],
        pois_override: [{id: 'pov_1', poi_id: 'hall_1'}], closures: [], masked_zones: [],
      });
      mapEditor.selectPoi({id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'});
      __byId.get('poi-revert').dispatch('click');
      await new Promise(r => setTimeout(r, 10));

      // 4) PATCH + DELETE Zone
      mapEditor.editZone({id: 'mzn_1', label: 'Z1', polygon: [[0,0],[5,0],[5,5]], active: true});
      __byId.get('zone-form').dispatch('submit');
      await new Promise(r => setTimeout(r, 10));
      mapEditor.editZone({id: 'mzn_1', label: 'Z1', polygon: [[0,0],[5,0],[5,5]], active: true});
      __byId.get('zone-delete').dispatch('click');
      await new Promise(r => setTimeout(r, 10));

      // 5) POST Reset
      __byId.get('map-reset-blueprint').dispatch('click');
      await new Promise(r => setTimeout(r, 10));

      const mutations = __fetchCalls.filter(c => ['POST','PATCH','DELETE'].includes(c.method) && c.url.includes('/map/'));
      return {count: mutations.length, mutations};
    """)
    assert res["count"] >= 8, f"Expected >=8 captured map mutation fetches, got {res['count']}"
    for call in res["mutations"]:
        assert call["headers"].get("X-CSRF-Token") == "csrf-token-secret-xyz", (
            f"Missing or wrong X-CSRF-Token header on {call['method']} {call['url']}: {call['headers']}"
        )


def test_admin_ui_fused_coordinate_math_roundtrip_and_png_alignment():
    """Verify fused PNG projection round-trips accurately and aligns with biotech-floor2-fused.png landmarks."""
    meta = json.loads((MAP_STATIC_DIR / "meta.json").read_text(encoding="utf-8"))
    places = json.loads((MAP_STATIC_DIR / "places.json").read_text(encoding="utf-8"))
    event_map = json.loads((MAP_STATIC_DIR / "event-map.json").read_text(encoding="utf-8"))

    res = _run_node_admin_harness(f"""
      mapEditor.applyState({{
        revision: 'r1',
        floor: 2,
        meta: {json.dumps(meta)},
        event_map: {json.dumps(event_map)},
        merged_places: {json.dumps(places['pois'][:10])},
        pois_override: [],
        closures: [],
        masked_zones: [],
      }});
      mapEditor.setImageForTest(3200, 2240);
      const pts = [[-132.65, 140.95], [-51.95, 2.65], [71.95, 34.75], [24.0, 125.0], [-80.5, -49.5]];
      const out = pts.map(([lx, ly]) => {{
        const [px, py] = mapEditor.localToImg(lx, ly);
        const [lx2, ly2] = mapEditor.imgToLocal(px, py);
        return {{lx, ly, px, py, err: Math.hypot(lx - lx2, ly - ly2)}};
      }});
      return {{fused: mapEditor.isFusedProjection(), out}};
    """)
    assert res["fused"] is True
    for item in res["out"]:
        assert item["err"] < 1e-9, f"Round-trip precision loss: {item}"
        assert 0 <= item["px"] <= 3200 and 0 <= item["py"] <= 2240


def test_bug_map_08a_raw_meta_grid_image_uses_meta_projection():
    """BUG-MAP-08a: Loading a raw unrotated meta.json grid image (2334x2467) while event-map.json has
    pdfDisplayRotationDeg=-17.6 wrongly activates isFusedProjection()=true, shifting POIs >350px off-map!
    """
    meta = json.loads((MAP_STATIC_DIR / "meta.json").read_text(encoding="utf-8"))
    event_map = json.loads((MAP_STATIC_DIR / "event-map.json").read_text(encoding="utf-8"))

    res = _run_node_admin_harness(f"""
      const meta = {json.dumps(meta)};
      const eventMap = {json.dumps(event_map)};
      mapEditor.applyState({{
        revision: 'r1', floor: 2, meta, event_map: eventMap,
        merged_places: [], pois_override: [], closures: [], masked_zones: [],
      }});
      mapEditor.setImageForTest(meta.grid.cols, meta.grid.rows);
      return {{
        fusedOnRawGrid: mapEditor.isFusedProjection(),
        hall1RawPx: mapEditor.localToImg(-132.65, 140.95),
      }};
    """)
    assert res["fusedOnRawGrid"] is False, (
        "isFusedProjection() returned true for a raw 2334x2467 meta.json grid image because event-map.json has pdfDisplayRotationDeg!"
    )
    assert abs(res["hall1RawPx"][0] - 724.5) < 1.0 and abs(res["hall1RawPx"][1] - 763.5) < 1.0, (
        f"Raw meta.json grid projection for hall_1 expected ~(724.5, 763.5), got {res['hall1RawPx']}"
    )


def test_bug_map_08b_null_rotation_and_null_poi_xy_not_coerced_to_zero():
    """BUG-MAP-08b: JS Number(null) === 0 coercion traps in getDisplayRotRad() and poiLocalXY():
    1) pdfDisplayRotationDeg: null coerces to 0 deg instead of fallback 17.60 deg (~40-60m pin offset).
    2) poiLocalXY({x: null, y: null, local: [-132.65, 140.95]}) returns [0, 0] instead of poi.local.
    """
    meta = json.loads((MAP_STATIC_DIR / "meta.json").read_text(encoding="utf-8"))
    event_map = json.loads((MAP_STATIC_DIR / "event-map.json").read_text(encoding="utf-8"))
    event_map["coordinateFrame"]["pdfDisplayRotationDeg"] = None

    res = _run_node_admin_harness(f"""
      mapEditor.applyState({{
        revision: 'r2', floor: 2, meta: {json.dumps(meta)}, event_map: {json.dumps(event_map)},
        merged_places: [], pois_override: [], closures: [], masked_zones: [],
      }});
      mapEditor.setImageForTest(3200, 2240);
      return {{
        rotRadOnNull: mapEditor.getDisplayRotRad(),
        nullPoiXY: mapEditor.poiLocalXY({{id: 'hall_1', x: null, y: null, local: [-132.65, 140.95]}}),
      }};
    """)
    assert abs(res["rotRadOnNull"] - math.radians(17.60)) < 1e-6, (
        f"getDisplayRotRad() returned {math.degrees(res['rotRadOnNull']):.2f} deg for null pdfDisplayRotationDeg (Number(null)===0 bug!)"
    )
    assert res["nullPoiXY"] == [-132.65, 140.95], (
        f"poiLocalXY({{x:null,y:null,local:[-132.65,140.95]}}) returned {res['nullPoiXY']} (Number(null)===0 bug!)"
    )


def test_bug_map_07_closure_radius_slider_must_not_corrupt_large_or_small_radius_on_edit():
    """BUG-MAP-07: Editing title of a closure with radius_m=25.0 silently clamps and overwrites radius_m to 15.0."""
    res = _run_node_admin_harness("""
      csrf = 'csrf-tok';
      sessionStorage.setItem('sbs_admin_api_token', 'bearer-tok');
      showWorkspace({id: 'admin', name: 'Admin', role: 'admin'});
      mapEditor.applyState({
        revision: 'r1', floor: 2, meta: null, event_map: null,
        merged_places: [], pois_override: [], masked_zones: [],
        closures: [{id: 'cls_big', title: 'Big Hall Block', reason: 'Tech', kind: 'circle', x: 10, y: 20, radius_m: 25.0, active: true}],
      });
      __fetchCalls.length = 0;

      // Admin selects 25m closure, edits ONLY title, clicks Save
      mapEditor.editClosure({id: 'cls_big', title: 'Big Hall Block', reason: 'Tech', kind: 'circle', x: 10, y: 20, radius_m: 25.0, active: true});
      __byId.get('closure-title').value = 'Big Hall Block (Updated)';
      __byId.get('closure-form').dispatch('submit');
      await new Promise(r => setTimeout(r, 0));

      const patch = __fetchCalls.find(c => c.method === 'PATCH' && c.url.includes('cls_big'));
      return {payload: patch ? JSON.parse(patch.body) : null, sliderMax: __byId.get('closure-radius').max};
    """)
    assert res["payload"] is not None
    assert res["payload"]["radius_m"] == 25.0, (
        f"Editing title of 25.0m closure silently corrupted radius_m to {res['payload']['radius_m']} "
        f"(slider max={res['sliderMax']})!"
    )


def test_bug_map_09_editing_existing_circle_closure_shows_live_preview_when_moved():
    """BUG-MAP-09: Moving an existing circle closure by clicking the map gives zero canvas preview because draw() checks !selectedClosureId."""
    res = _run_node_admin_harness("""
      csrf = 'csrf-tok';
      showWorkspace({id: 'admin', name: 'Admin', role: 'admin'});
      mapEditor.applyState({
        revision: 'r1', floor: 2,
        meta: {center: [200, 110], grid: {x0: -150, y1: 480, res: 0.3, cols: 2334, rows: 2467}},
        event_map: {coordinateFrame: {pdfDisplayRotationDeg: -17.6}},
        merged_places: [], pois_override: [], masked_zones: [],
        closures: [{id: 'cls_move', title: 'Move Me', reason: '', kind: 'circle', x: -50, y: 50, radius_m: 4.0, active: true}],
      });
      mapEditor.setImageForTest(3200, 2240);
      mapEditor.editClosure({id: 'cls_move', title: 'Move Me', reason: '', kind: 'circle', x: -50, y: 50, radius_m: 4.0, active: true});

      // Click a distant point on canvas to relocate the closure center
      const [newSx, newSy] = mapEditor.localToCanvas(60, 80);
      __canvasDrawLog.length = 0;
      mapEditor.handleCanvasClick(newSx, newSy, false);
      mapEditor.draw();

      const arcsNearNewCenter = __canvasDrawLog.filter(
        d => d.op === 'arc' && Math.hypot(d.x - newSx, d.y - newSy) < 3.0
      );
      return {newSx, newSy, arcsNearNewCenterCount: arcsNearNewCenter.length};
    """)
    assert res["arcsNearNewCenterCount"] > 0, (
        f"Expected live preview arc drawn at moved center ({res['newSx']:.1f}, {res['newSy']:.1f}), "
        "but draw() skipped preview because selectedClosureId is set!"
    )


def test_bug_map_10_logout_and_viewer_login_must_clear_admin_form_and_hide_delete_controls():
    """BUG-MAP-10: resetSession() fails to reset map forms/search and leaves #closure-delete, #zone-delete,
    and #poi-revert unhidden across admin logout -> viewer login on the same tab.
    """
    res = _run_node_admin_harness("""
      // 1) Admin logs in, opens Map, edits a closure, POI, and zone (unhiding delete/revert buttons & filling inputs)
      csrf = 'admin-csrf';
      showWorkspace({id: 'admin', name: 'Admin', role: 'admin'});
      mapEditor.applyState({
        revision: 'r1', floor: 2, meta: null, event_map: null,
        merged_places: [{id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'}],
        pois_override: [{id: 'pov_1', poi_id: 'hall_1'}],
        closures: [{id: 'cls_1', title: 'Secret Admin Draft', reason: 'Internal', kind: 'circle', x: 10, y: 20, radius_m: 4, active: true}],
        masked_zones: [{id: 'mzn_1', label: 'Secret Zone', polygon: [[0,0],[5,0],[5,5]], active: true}],
      });
      mapEditor.editClosure({id: 'cls_1', title: 'Secret Admin Draft', reason: 'Internal', kind: 'circle', x: 10, y: 20, radius_m: 4, active: true});
      mapEditor.selectPoi({id: 'hall_1', name: 'Hall 1', category: 'hall', local: [-132.65, 140.95], overridden: true, override_id: 'pov_1'});
      mapEditor.editZone({id: 'mzn_1', label: 'Secret Zone', polygon: [[0,0],[5,0],[5,5]], active: true});
      __byId.get('map-poi-search').value = 'VIP secret';

      // 2) Admin signs out, then Viewer logs in on the same tab
      signedOut();
      csrf = 'viewer-csrf';
      showWorkspace({id: 'admin_viewer', name: 'Viewer', role: 'viewer'});

      return {
        readonlyBannerHidden: __byId.get('map-readonly-banner').hidden,
        resetBtnHidden: __byId.get('map-reset-blueprint').hidden,
        closureNewHidden: __byId.get('closure-new-btn').hidden,
        poiAddHidden: __byId.get('poi-add-btn').hidden,
        zoneNewHidden: __byId.get('zone-new-btn').hidden,
        closureDeleteHidden: __byId.get('closure-delete').hidden,
        zoneDeleteHidden: __byId.get('zone-delete').hidden,
        poiRevertHidden: __byId.get('poi-revert').hidden,
        poiFormHidden: __byId.get('poi-form').hidden,
        closureTitleValue: __byId.get('closure-title').value,
        zoneLabelValue: __byId.get('zone-label').value,
        mapSearchValue: __byId.get('map-poi-search').value,
        closureSaveDisabled: __byId.get('closure-save').disabled,
        poiSaveDisabled: __byId.get('poi-save').disabled,
        zoneSaveDisabled: __byId.get('zone-save').disabled,
      };
    """)
    # Baseline viewer controls that already work:
    assert res["readonlyBannerHidden"] is False
    assert res["resetBtnHidden"] is True
    assert res["closureNewHidden"] is True
    assert res["poiAddHidden"] is True
    assert res["zoneNewHidden"] is True
    assert res["closureSaveDisabled"] is True
    assert res["poiSaveDisabled"] is True
    assert res["zoneSaveDisabled"] is True

    # BUG-MAP-10 assertions (leaked form data & unhidden delete/revert buttons):
    assert res["closureDeleteHidden"] is True, "#closure-delete stayed visible after admin logout -> viewer login!"
    assert res["zoneDeleteHidden"] is True, "#zone-delete stayed visible after admin logout -> viewer login!"
    assert res["poiRevertHidden"] is True, "#poi-revert stayed visible after admin logout -> viewer login!"
    assert res["poiFormHidden"] is True, "#poi-form stayed open with previous admin POI after logout!"
    assert res["closureTitleValue"] == "", f"Leaked admin closure-title to viewer: {res['closureTitleValue']!r}"
    assert res["zoneLabelValue"] == "", f"Leaked admin zone-label to viewer: {res['zoneLabelValue']!r}"
    assert res["mapSearchValue"] == "", f"Leaked admin map-poi-search to viewer: {res['mapSearchValue']!r}"
