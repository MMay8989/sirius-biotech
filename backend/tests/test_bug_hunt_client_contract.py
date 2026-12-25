"""Adversarial client <-> server contract bug-hunt test suite (BUG-CLIENT-CONTRACT).

Covers real cross-layer mismatches between:
  - Android / KMP client (`composeApp/src/androidMain`, `composeApp/src/commonMain`, `composeApp/src/iosMain`)
  - FastAPI backend (`backend/main.py`, `backend/map_admin_router.py`, `backend/recsys_router.py`,
    `backend/recsys_engine.py`, `backend/polls_router.py`)

NOTE: Many tests in this file are intentionally adversarial and FAIL against the
current codebase to expose confirmed bugs for Phase 2 (`BUG-FIXER`). Every failing
assertion pinpoints a real production defect documented in `client_contract_bugs.md`.
"""
from __future__ import annotations

import importlib.util
import io
import os
import re
import secrets
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
BACKEND_DIR = REPO_ROOT / "backend"
COMPOSE_DIR = REPO_ROOT / "composeApp" / "src"
IOS_APP_DIR = REPO_ROOT / "iosApp"

ANDROID_REPO_KT = COMPOSE_DIR / "androidMain/kotlin/ru/siriusbiotech/app/AndroidAppRepository.kt"
IOS_REPO_KT = COMPOSE_DIR / "iosMain/kotlin/ru/siriusbiotech/app/IosAppRepository.kt"
PLATFORM_IMAGE_KT = COMPOSE_DIR / "androidMain/kotlin/ru/siriusbiotech/app/PlatformImage.kt"
PLATFORM_PHOTO_KT = COMPOSE_DIR / "androidMain/kotlin/ru/siriusbiotech/app/PlatformPhotoPicker.kt"
NAVI_MAIN_KT = COMPOSE_DIR / "androidMain/kotlin/com/gmcnav/navi/MainActivity.kt"
NAVI_MAP_VIEW_KT = COMPOSE_DIR / "androidMain/kotlin/com/gmcnav/navi/NaviMapView.kt"
MODELS_KT = COMPOSE_DIR / "commonMain/kotlin/ru/siriusbiotech/app/data/Models.kt"
APP_STATE_KT = COMPOSE_DIR / "commonMain/kotlin/ru/siriusbiotech/app/data/AppState.kt"
PROFILE_SCREEN_KT = COMPOSE_DIR / "commonMain/kotlin/ru/siriusbiotech/app/screens/ProfileScreen.kt"
MICRO_ONBOARDING_KT = COMPOSE_DIR / "commonMain/kotlin/ru/siriusbiotech/app/screens/MicroOnboardingScreen.kt"
RECSYS_ROUTER_PY = BACKEND_DIR / "recsys_router.py"

if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import recsys_engine as recsys_eng

_spec = importlib.util.spec_from_file_location("sbs_bug_hunt_client_contract_main", BACKEND_DIR / "main.py")
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)


# ---------------------------------------------------------------------------
# Helpers & Isolated Strict-Production Fixture
# ---------------------------------------------------------------------------

def _make_image(fmt: str = "JPEG", size: tuple[int, int] = (64, 64), color: str = "navy") -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", size, color).save(buf, format=fmt)
    return buf.getvalue()


@pytest.fixture
def prod_env(tmp_path, monkeypatch):
    """Run main.app in strict production mode (SBS_TESTING unset) with isolated SQLite DB."""
    monkeypatch.delenv("SBS_TESTING", raising=False)
    monkeypatch.setenv("SBS_ENV", "production")

    admin_code = "Adm!" + secrets.token_urlsafe(24)
    viewer_code = "Vwr!" + secrets.token_urlsafe(24)
    pin_secret = "Pin!" + secrets.token_urlsafe(24)
    storage_key = "Sto!" + secrets.token_urlsafe(24)

    monkeypatch.setenv("ADMIN_CODE", admin_code)
    monkeypatch.setenv("ADMIN_VIEWER_CODE", viewer_code)
    monkeypatch.setenv("PIN_LOOKUP_SECRET", pin_secret)
    monkeypatch.setenv("SBS_STORAGE_KEY", storage_key)
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setenv("SBS_SMTP_HOST", "smtp.example.invalid")
    monkeypatch.setenv("SBS_SMTP_PORT", "587")
    monkeypatch.setenv("SBS_SMTP_FROM", "noreply@siriusbiotech.invalid")
    monkeypatch.setenv("SBS_SMTP_SECURITY", "starttls")
    monkeypatch.delenv("SBS_DEMO_MAIL", raising=False)
    monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)
    monkeypatch.delenv("SBS_FORUM_START", raising=False)
    monkeypatch.delenv("SBS_FORUM_END", raising=False)

    db_path = tmp_path / "client_contract.sqlite3"
    monkeypatch.setattr(m, "DB", str(db_path))
    monkeypatch.setattr(m, "DB_PATH", str(db_path))
    monkeypatch.setattr(m, "AVATAR_DIR", tmp_path / "uploads")
    monkeypatch.setattr(m, "CHAT_IMAGE_DIR", tmp_path / "chat-images")
    monkeypatch.setattr(m, "CHAT_FILE_DIR", tmp_path / "chat-files")
    monkeypatch.setattr(m, "_storage_cipher_cache", None)
    monkeypatch.setitem(sys.modules, "main", m)

    sent_mail: dict[str, list[tuple[str, str]]] = {"pin": [], "reset": [], "delete": []}
    monkeypatch.setattr(m, "deliver_pin", lambda recipient, code: sent_mail["pin"].append((recipient, code)))
    monkeypatch.setattr(
        m,
        "deliver_password_reset_code",
        lambda recipient, code: sent_mail["reset"].append((recipient, code)),
    )
    monkeypatch.setattr(
        m,
        "deliver_delete_code",
        lambda recipient, code: sent_mail["delete"].append((recipient, code)),
    )

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()

    yield {
        "tmp_path": tmp_path,
        "db_path": db_path,
        "admin_code": admin_code,
        "sent_mail": sent_mail,
    }

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()


@pytest.fixture
def client(prod_env):
    with TestClient(m.app) as c:
        for mod in m._mounted_router_modules:
            if hasattr(mod, "init_tables"):
                mod.init_tables(m.db)
        yield c


def _login_admin(c: TestClient, code: str) -> dict[str, str]:
    resp = c.post("/admin/login", json={"code": code})
    assert resp.status_code == 200, resp.text
    return {"X-CSRF-Token": resp.json()["csrf_token"]}


def _create_participant(
    c: TestClient,
    admin_csrf: dict[str, str],
    name: str,
    email: str,
    sent_mail: dict[str, list[tuple[str, str]]],
    *,
    onboard: bool = True,
    company: str = "Sirius Biotech Lab",
    position: str = "Research Lead",
) -> tuple[dict, dict[str, str], str]:
    created = c.post(
        "/admin/api/participants",
        headers=admin_csrf,
        json={
            "name": name,
            "last_name": name.split()[-1],
            "first_name": name.split()[0],
            "recovery_email": email,
            "role": "attendee",
            "company": company,
            "position": position,
        },
    )
    assert created.status_code == 201, created.text
    payload = created.json()
    code = payload["code"]
    profile = payload["profile"]

    if onboard:
        search = c.post("/api/v1/auth/search-email", json={"email": email})
        assert search.status_code == 200 and search.json()["items"], search.text
        sel_id = search.json()["items"][0]["selection_id"]
        send = c.post("/api/v1/auth/send-pin", json={"selection_id": sel_id})
        assert send.status_code == 200, send.text
        challenge_id = send.json()["challenge_id"]
        otp = sent_mail["pin"][-1][1]
        ver = c.post("/api/v1/auth/verify-pin", json={"challenge_id": challenge_id, "code": otp})
        assert ver.status_code == 200, ver.text
        token = ver.json()["access_token"]
        headers = {"Authorization": f"Bearer {token}"}
        comp = c.post(
            "/api/v1/me/complete-onboarding",
            headers=headers,
            json={"name": name, "company": company, "position": position, "consent": True},
        )
        assert comp.status_code == 200, comp.text
    else:
        login = c.post("/api/v1/auth/login", json={"code": code})
        assert login.status_code == 200, login.text
        token = login.json()["access_token"]
        headers = {"Authorization": f"Bearer {token}"}
    return profile, headers, code


def _future_summit_slot(hour: int = 12, minute: int = 0) -> str:
    min_d, _ = m.meeting_date_bounds()
    return f"{min_d.isoformat()}T{hour:02d}:{minute:02d}:00+03:00"


# ===========================================================================
# AREA 1: Meetings — table_id, availability, 409 detail, starts_at timezone
# ===========================================================================

def test_bug_cc_01_client_sends_table_id_and_avoids_visual_double_booking(client, prod_env):
    """BUG-CC-01: Mobile createMeeting/counterMeeting omit table_id, causing visual double-booking of tables."""
    csrf = _login_admin(client, prod_env["admin_code"])
    p1, h1, _ = _create_participant(client, csrf, "Alice One", "a1@test.org", prod_env["sent_mail"])
    p2, _, _ = _create_participant(client, csrf, "Bob Two", "b2@test.org", prod_env["sent_mail"])
    p3, h3, _ = _create_participant(client, csrf, "Carol Three", "c3@test.org", prod_env["sent_mail"])
    p4, _, _ = _create_participant(client, csrf, "Dave Four", "d4@test.org", prod_env["sent_mail"])

    slot = _future_summit_slot(11, 0)

    # Simulate exact Android/iOS client payload: location="Стол 5, партнёринг", NO table_id
    r1 = client.post(
        "/api/v1/meetings",
        headers=h1,
        json={
            "person_id": p2["id"],
            "starts_at": slot,
            "location": "Стол 5, партнёринг",
            "title": "Sync 1",
            "message": "",
        },
    )
    assert r1.status_code == 201, r1.text
    r2 = client.post(
        "/api/v1/meetings",
        headers=h3,
        json={
            "person_id": p4["id"],
            "starts_at": slot,
            "location": "Стол 5, партнёринг",
            "title": "Sync 2",
            "message": "",
        },
    )
    # Without table_id, backend auto-allocates table-1 and table-2 while BOTH display "Стол 5, партнёринг"!
    assert r1.json()["table_id"] == "table-1"
    assert r2.status_code == 201 and r2.json()["table_id"] == "table-2"
    assert r1.json()["location"] == r2.json()["location"] == "Стол 5, партнёринг"

    # Contract assertion: Android & iOS clients MUST send "table_id" in createMeeting & counterMeeting
    # and parse "table_id" in parseMeeting so the UI table matches the server-allocated table.
    android_src = ANDROID_REPO_KT.read_text(encoding="utf-8")
    ios_src = IOS_REPO_KT.read_text(encoding="utf-8")
    m_android = re.search(r"override suspend fun createMeeting[\s\S]{0,1800}override suspend fun counterMeeting", android_src)
    m_ios = re.search(r"override suspend fun createMeeting[\s\S]{0,1800}override suspend fun counterMeeting", ios_src)
    assert m_android and '"table_id"' in m_android.group(0), (
        "BUG-CC-01: AndroidAppRepository.createMeeting never sends table_id to POST /api/v1/meetings"
    )
    assert m_ios and '"table_id"' in m_ios.group(0), (
        "BUG-CC-01: IosAppRepository.createMeeting never sends table_id to POST /api/v1/meetings"
    )


def test_bug_cc_02_meeting_availability_enforced_by_booking_and_parsed_on_ios(client, prod_env):
    """BUG-CC-02: PUT /api/v1/meeting-availability is ignored by validate_meeting_slot,
    and IosAppRepository parses available.self/peer as Object.items instead of JSON Array."""
    csrf = _login_admin(client, prod_env["admin_code"])
    p1, h1, _ = _create_participant(client, csrf, "Ivan Host", "ivan@test.org", prod_env["sent_mail"])
    p2, h2, _ = _create_participant(client, csrf, "Elena Peer", "elena@test.org", prod_env["sent_mail"])

    min_d, _ = m.meeting_date_bounds()
    day = min_d.isoformat()

    # Peer declares availability ONLY at 10:00-10:30 using the exact endpoint mobile calls
    put_resp = client.put(
        "/api/v1/meeting-availability",
        headers=h2,
        json={"items": [{"start": f"{day}T10:00:00+03:00", "end": f"{day}T10:30:00+03:00"}]},
    )
    assert put_resp.status_code == 200, put_resp.text

    # Verify /api/v1/meeting-options returns JSON arrays for available.self and available.peer
    opt = client.get(f"/api/v1/meeting-options?person_id={p2['id']}", headers=h1)
    assert opt.status_code == 200, opt.text
    avail = opt.json()["available"]
    assert isinstance(avail["peer"], list) and len(avail["peer"]) == 1

    # Booking at 14:00 (OUTSIDE peer's declared 10:00-10:30 availability) MUST be rejected with 409!
    outside_booking = client.post(
        "/api/v1/meetings",
        headers=h1,
        json={
            "person_id": p2["id"],
            "starts_at": f"{day}T14:00:00+03:00",
            "location": "Стол 1, партнёринг",
            "title": "Outside availability",
            "message": "",
        },
    )
    assert outside_booking.status_code == 409, (
        "BUG-CC-02: PUT /api/v1/meeting-availability writes to meeting_availability table, "
        "which validate_meeting_slot completely ignores (only checks user_availability_slots); "
        f"got HTTP {outside_booking.status_code}: {outside_booking.text}"
    )


def test_bug_cc_02b_ios_meeting_options_parses_json_array():
    """BUG-CC-02 (iOS half): IosAppRepository.getMeetingOptions reads available.self/peer as Object.items
    instead of JSON Array, so availability is ALWAYS empty on iOS."""
    ios_src = IOS_REPO_KT.read_text(encoding="utf-8")
    ios_opt = re.search(r"override suspend fun getMeetingOptions[\s\S]{0,2400}override suspend fun createMeeting", ios_src)
    assert ios_opt is not None
    assert 'available?.obj("self")' not in ios_opt.group(0), (
        "BUG-CC-02: IosAppRepository.getMeetingOptions calls available?.obj('self'), "
        "which always returns null because backend returns a JSON array for available.self/peer"
    )


def test_bug_cc_03_accepted_meeting_reschedule_and_409_detail_not_swallowed(client, prod_env):
    """BUG-CC-03: Countering an accepted meeting returns 409, AND AppState.meetingErrorMessage
    overwrites ALL 409 server details with a hardcoded generic time-conflict string."""
    csrf = _login_admin(client, prod_env["admin_code"])
    p1, h1, _ = _create_participant(client, csrf, "Olga One", "olga@test.org", prod_env["sent_mail"])
    p2, h2, _ = _create_participant(client, csrf, "Petr Two", "petr@test.org", prod_env["sent_mail"])

    created = client.post(
        "/api/v1/meetings",
        headers=h1,
        json={
            "person_id": p2["id"],
            "starts_at": _future_summit_slot(10, 0),
            "location": "Стол 1, партнёринг",
            "title": "Intro",
            "message": "",
            "table_id": "table-1",
        },
    )
    assert created.status_code == 201, created.text
    mid = created.json()["id"]

    acc = client.patch(f"/api/v1/meetings/{mid}", headers=h2, json={"status": "accepted"})
    assert acc.status_code == 200, acc.text

    # Rescheduling an accepted meeting fails with 409 on backend even though mobile UI shows the CTA
    counter = client.post(
        f"/api/v1/meetings/{mid}/counter",
        headers=h1,
        json={
            "starts_at": _future_summit_slot(11, 0),
            "location": "Стол 2, партнёринг",
            "title": "Intro",
            "message": "Move to 11:00",
        },
    )
    assert counter.status_code == 409
    assert "Only pending meetings can be rescheduled" in counter.json()["detail"]

    # Client meetingErrorMessage MUST preserve server 409 detail (e.g. table booked / unavailable / pending-only)
    app_state_src = APP_STATE_KT.read_text(encoding="utf-8")
    fn = re.search(r"private fun meetingErrorMessage[\s\S]{0,300}", app_state_src)
    assert fn is not None
    assert "e.code == 409 -> conflictMessage" not in fn.group(0), (
        "BUG-CC-03: AppState.meetingErrorMessage blindly discards e.message for every HTTP 409, "
        "hiding table conflicts, unavailability, and accepted-meeting reschedule failures"
    )


def test_bug_cc_04_utc_starts_at_normalized_to_msk_and_status_labels_complete(client, prod_env):
    """BUG-CC-04: starts_at with Z/+00:00 is stored verbatim instead of canonical +03:00 MSK,
    breaking mobile startClock display (3h shift) and raw-text table unique index."""
    csrf = _login_admin(client, prod_env["admin_code"])
    p1, h1, _ = _create_participant(client, csrf, "Alex Utc", "alexu@test.org", prod_env["sent_mail"])
    p2, _, _ = _create_participant(client, csrf, "Nina Msk", "ninam@test.org", prod_env["sent_mail"])

    min_d, _ = m.meeting_date_bounds()
    utc_iso = f"{min_d.isoformat()}T09:00:00Z"  # == 12:00:00+03:00 MSK

    resp = client.post(
        "/api/v1/meetings",
        headers=h1,
        json={
            "person_id": p2["id"],
            "starts_at": utc_iso,
            "location": "Стол 3, партнёринг",
            "title": "Timezone test",
            "message": "",
            "table_id": "table-3",
        },
    )
    assert resp.status_code == 201, resp.text
    stored_starts_at = resp.json()["starts_at"]
    assert stored_starts_at.endswith("+03:00") and "T12:00:00+03:00" in stored_starts_at, (
        f"BUG-CC-04: Backend stored starts_at as {stored_starts_at!r} instead of normalizing to "
        "canonical Moscow time (+03:00), causing mobile Models.kt startClock to render 09:00 instead of 12:00"
    )

    models_src = MODELS_KT.read_text(encoding="utf-8")
    status_block = re.search(r"(?:fun statusLabel\(ru: Boolean\): String|val statusLabel: String)[\s\S]{0,600}", models_src)
    assert status_block is not None
    assert '"expired"' in status_block.group(0) and '"completed"' in status_block.group(0), (
        "BUG-CC-04: Models.kt Meeting.statusLabel lacks localized labels for backend 'expired' and 'completed' statuses"
    )


# ===========================================================================
# AREA 2: /api/v1/map/config — Schema Parity, Masked Zones, iOS Wiring, ETag
# ===========================================================================

def test_map_config_json_keys_match_android_and_ios_parsers(client, prod_env):
    """Positive parity check: verify /api/v1/map/config JSON field names match Android & iOS parsers 100%."""
    adm_login = client.post("/api/v1/auth/login", json={"code": prod_env["admin_code"]})
    assert adm_login.status_code == 200, adm_login.text
    adm_headers = {"Authorization": f"Bearer {adm_login.json()['access_token']}"}

    c_circle = client.post(
        "/api/v1/admin/map/closures",
        headers=adm_headers,
        json={"title": "VIP Zone", "reason": "Security", "floor": 2, "kind": "circle", "x": 10.0, "y": -5.0, "radius_m": 6.5, "active": True},
    )
    assert c_circle.status_code == 201, c_circle.text

    c_poly = client.post(
        "/api/v1/admin/map/closures",
        headers=adm_headers,
        json={"title": "Stage Block", "reason": "Rigging", "floor": 2, "kind": "polygon", "polygon": [[0, 0], [5, 0], [5, 5]], "active": True},
    )
    assert c_poly.status_code == 201, c_poly.text

    poi = client.post(
        "/api/v1/admin/map/pois",
        headers=adm_headers,
        json={"poi_id": "hall_1", "name": "Главный зал", "short_name": "Зал 1", "category": "hall", "hall_num": 1, "floor": 2, "x": 12.5, "y": -4.0, "description": "Пленарка", "partner_id": "", "hidden": False},
    )
    assert poi.status_code == 201, poi.text

    mz = client.post(
        "/api/v1/admin/map/zones",
        headers=adm_headers,
        json={"label": "Backstage", "floor": 2, "polygon": [[-10, -10], [-2, -10], [-2, -2]], "active": True},
    )
    assert mz.status_code == 201, mz.text

    cfg = client.get("/api/v1/map/config?floor=2")
    assert cfg.status_code == 200, cfg.text
    body = cfg.json()

    # Top-level fields expected by MainActivity.kt & IosAppRepository.kt
    for key in ("revision", "floor", "meta", "closures", "pois_override", "masked_zones", "base_places_count"):
        assert key in body, f"Missing top-level key {key}"
    assert isinstance(body["meta"]["center"], list) and len(body["meta"]["center"]) == 2

    # Closure keys
    assert len(body["closures"]) == 2
    for cl in body["closures"]:
        for key in ("id", "title", "reason", "floor", "kind", "x", "y", "radius_m", "polygon", "polygon_json", "active"):
            assert key in cl, f"Missing closure key {key}"

    # POI override keys
    assert len(body["pois_override"]) == 1
    for key in ("id", "poi_id", "name", "short_name", "category", "hall_num", "floor", "x", "y", "description", "partner_id", "hidden"):
        assert key in body["pois_override"][0], f"Missing pois_override key {key}"

    # Masked zone keys
    assert len(body["masked_zones"]) == 1
    for key in ("id", "label", "floor", "polygon", "polygon_json", "active"):
        assert key in body["masked_zones"][0], f"Missing masked_zones key {key}"


def test_bug_cc_05_android_map_visually_renders_masked_zones():
    """BUG-CC-05: Android MainActivity.kt only blocks masked_zones in A* router; NaviMapView never masks them visually."""
    navi_view_src = NAVI_MAP_VIEW_KT.read_text(encoding="utf-8")
    navi_main_src = NAVI_MAIN_KT.read_text(encoding="utf-8")
    has_visual_mask = ("maskedZones" in navi_view_src) or ("map.maskedZones" in navi_main_src)
    assert has_visual_mask, (
        "BUG-CC-05: Admin masked_zones are never passed to NaviMapView/MapGLView for visual masking on Android"
    )


def test_bug_cc_06_ios_wires_fetch_map_config_into_app():
    """BUG-CC-06: IosAppRepository.fetchMapConfig is defined but never called anywhere on iOS."""
    callers = []
    for base_dir in (COMPOSE_DIR, IOS_APP_DIR):
        if not base_dir.exists():
            continue
        for path in list(base_dir.rglob("*.kt")) + list(base_dir.rglob("*.swift")):
            txt = path.read_text(encoding="utf-8", errors="ignore")
            for idx, line in enumerate(txt.splitlines(), 1):
                if "fetchMapConfig" in line and "suspend fun fetchMapConfig" not in line:
                    callers.append(f"{path.name}:{idx}")
    assert callers, "BUG-CC-06: IosAppRepository.fetchMapConfig has zero callers across composeApp/ and iosApp/"


def test_bug_cc_07_map_config_supports_conditional_if_none_match_304(client, prod_env):
    """BUG-CC-07: GET /api/v1/map/config emits ETag but ignores If-None-Match (never returns 304)."""
    first = client.get("/api/v1/map/config?floor=2")
    assert first.status_code == 200
    etag = first.headers.get("etag")
    assert etag, "Expected ETag header on /api/v1/map/config"

    second = client.get("/api/v1/map/config?floor=2", headers={"If-None-Match": etag})
    assert second.status_code == 304, (
        f"BUG-CC-07: GET /api/v1/map/config ignored If-None-Match={etag} and returned HTTP {second.status_code}"
    )


# ===========================================================================
# AREA 3: Auth, Logout, 401, 403 onboarding_required, /media/avatars/*
# ===========================================================================

def test_bug_cc_08_android_platform_image_attaches_bearer_for_protected_avatars(client, prod_env):
    """BUG-CC-08: Backend requires Bearer auth on /media/avatars/*, but Android PlatformImage.kt sends no Authorization header."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, h1, _ = _create_participant(client, csrf, "Avatar User", "ava@test.org", prod_env["sent_mail"])

    up = client.post(
        "/api/v1/profile/avatar",
        headers=h1,
        files={"file": ("avatar.jpg", _make_image("JPEG"), "image/jpeg")},
    )
    assert up.status_code == 200, up.text
    avatar_url = up.json()["avatar_url"]
    assert avatar_url.startswith("/media/avatars/")

    # Confirm server strictly rejects unauthenticated GET /media/avatars/* with 401
    unauth = client.get(avatar_url)
    assert unauth.status_code == 401, f"Expected 401 without Bearer, got {unauth.status_code}"
    auth_ok = client.get(avatar_url, headers=h1)
    assert auth_ok.status_code == 200
    assert "no-store" in auth_ok.headers.get("cache-control", "")

    # Contract assertion: Android PlatformImage.kt MUST send Authorization: Bearer and clear cache on logout
    platform_img_src = PLATFORM_IMAGE_KT.read_text(encoding="utf-8")
    assert "Authorization" in platform_img_src and "Bearer" in platform_img_src, (
        "BUG-CC-08: Android PlatformImage.kt does not attach Authorization: Bearer to /media/avatars/* requests, "
        "causing EVERY participant/group avatar to fail with HTTP 401 on Android"
    )


def test_bug_cc_09_onboarding_consent_and_verify_otp_403_handling(client, prod_env):
    """BUG-CC-09: Production 403 onboarding_required deadlock — client never sends consent=true,
    and AppState.verifyOtp logs user out on 403 instead of opening onboarding."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, h_unonboarded, _ = _create_participant(
        client, csrf, "New Attendee", "newbie@test.org", prod_env["sent_mail"], onboard=False
    )

    # Confirm server blocks networking routes with 403 onboarding_required
    blocked = client.get("/api/v1/people", headers=h_unonboarded)
    assert blocked.status_code == 403
    assert blocked.json()["detail"] == "onboarding_required"

    # Simulate exact Android/iOS patchOwnProfile payload (NO consent field!)
    patched = client.patch(
        "/api/v1/me/profile",
        headers=h_unonboarded,
        json={"surname": "Attendee", "firstName": "New", "company": "BioLab", "position": "Scientist"},
    )
    assert patched.status_code == 200
    assert patched.json()["profile_completed"] is False  # Remains False without consent=true!

    # Contract assertions against client sources
    models_src = MODELS_KT.read_text(encoding="utf-8")
    patch_cls = re.search(r"data class OwnProfilePatch\([\s\S]{0,600}\)", models_src)
    assert patch_cls and "consent" in patch_cls.group(0), (
        "BUG-CC-09: Models.kt OwnProfilePatch has no consent field; finishOnboarding can never satisfy backend profile_completed"
    )

    app_state_src = APP_STATE_KT.read_text(encoding="utf-8")
    verify_otp_fn = re.search(r"fun verifyOtp\([\s\S]{0,4500}private fun profileCompleteForMain", app_state_src)
    assert verify_otp_fn is not None
    assert "isOnboardingRequiredError" in verify_otp_fn.group(0), (
        "BUG-CC-09: AppState.verifyOtp calls repo.logout() on 403 onboarding_required instead of entering onboarding"
    )


def test_bug_cc_10_wrong_otp_on_password_change_and_delete_must_not_return_401(client, prod_env):
    """BUG-CC-10: Wrong 6-digit confirmation code on authenticated endpoints returns HTTP 401,
    triggering mobile unauthorizedListener and forcefully logging out a valid session."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, headers, _ = _create_participant(client, csrf, "Sec User", "sec@test.org", prod_env["sent_mail"])

    # 1. Request password change code, submit WRONG 6-digit code
    req_pw = client.post("/api/v1/me/password/request-code", headers=headers, json={})
    assert req_pw.status_code == 200, req_pw.text
    bad_pw = client.post(
        "/api/v1/me/password/change",
        headers=headers,
        json={"code": "000000", "password": "VeryStrongPassword!2027"},
    )

    # 2. Request account delete code, submit WRONG 6-digit code
    req_del = client.post("/api/v1/me/delete-request", headers=headers, json={})
    assert req_del.status_code == 200, req_del.text
    bad_del = client.post(
        "/api/v1/me/delete-confirm",
        headers=headers,
        json={"code": "000000"},
    )

    # Session Bearer token is STILL VALID, so returning HTTP 401 causes mobile unauthorizedListener to destroy the session!
    assert bad_pw.status_code != 401, (
        "BUG-CC-10: POST /api/v1/me/password/change returned HTTP 401 on wrong 6-digit OTP code, "
        "causing AndroidAppRepository/IosAppRepository unauthorizedListener to log the user out!"
    )
    assert bad_del.status_code != 401, (
        "BUG-CC-10: POST /api/v1/me/delete-confirm returned HTTP 401 on wrong 6-digit OTP code, "
        "causing AndroidAppRepository/IosAppRepository unauthorizedListener to log the user out!"
    )


def test_bug_cc_11_forum_closed_must_still_allow_logout(client, prod_env, monkeypatch):
    """BUG-CC-11: system_mode_guard blocks POST /api/v1/auth/logout with 403 when forum_closed() is True."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, headers, _ = _create_participant(client, csrf, "Archive User", "arch@test.org", prod_env["sent_mail"])

    # Enable forum_closed mode via SBS_FORUM_CLOSED=1
    monkeypatch.setenv("SBS_FORUM_CLOSED", "1")

    logout_resp = client.post("/api/v1/auth/logout", headers=headers, json={})
    assert logout_resp.status_code == 200, (
        f"BUG-CC-11: POST /api/v1/auth/logout was blocked with HTTP {logout_resp.status_code} "
        f"({logout_resp.text}) when forum_closed=1; users cannot revoke tokens on logout!"
    )


def test_bug_cc_12_recsys_people_enforces_onboarding_gate_and_deleted_filter(client, prod_env):
    """BUG-CC-12: GET /api/v1/recsys/people bypasses require_onboarded_user (leaking participants
    to un-onboarded users) and recsys_router.get_current_user omits AND p.deleted=0."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _create_participant(client, csrf, "Target Scientist", "target@test.org", prod_env["sent_mail"], onboard=True)
    _, h_unonboarded, _ = _create_participant(
        client, csrf, "Unonboarded User", "unonb@test.org", prod_env["sent_mail"], onboard=False
    )

    # Confirm main /api/v1/people blocks un-onboarded user with 403
    assert client.get("/api/v1/people", headers=h_unonboarded).status_code == 403

    # /api/v1/recsys/people MUST also enforce the onboarding gate!
    recsys_resp = client.get("/api/v1/recsys/people", headers=h_unonboarded)
    assert recsys_resp.status_code == 403, (
        f"BUG-CC-12: Un-onboarded user bypassed onboarding gate via GET /api/v1/recsys/people "
        f"(HTTP {recsys_resp.status_code}, items={len(recsys_resp.json().get('items', []))})"
    )

    # Also verify recsys_router.get_current_user SQL checks p.deleted=0
    recsys_src = RECSYS_ROUTER_PY.read_text(encoding="utf-8")
    auth_fn = re.search(r"def get_current_user[\s\S]{0,700}", recsys_src)
    assert auth_fn and "deleted=0" in auth_fn.group(0), (
        "BUG-CC-12: recsys_router.get_current_user SQL query omits AND p.deleted=0"
    )


def test_bug_cc_13_logout_uses_suspend_remote_revocation_and_clears_avatar_cache():
    """BUG-CC-13: AppState.logout() calls fire-and-forget repo.logout() (never awaiting logoutRemote()),
    and Android logout never clears RemoteBitmapCache."""
    app_state_src = APP_STATE_KT.read_text(encoding="utf-8")
    android_src = ANDROID_REPO_KT.read_text(encoding="utf-8")
    logout_remote_callers = re.findall(r"logoutRemote\s*\(", app_state_src)
    assert logout_remote_callers, (
        "BUG-CC-13: AppState never calls suspend logoutRemote() — logout fires an unawaited background "
        "POST /api/v1/auth/logout while wiping local stores immediately"
    )
    assert "clearRemoteBitmapCache" in android_src or "RemoteBitmapCache" in android_src, (
        "BUG-CC-13: AndroidAppRepository.logout() never evicts in-memory RemoteBitmapCache"
    )


# ===========================================================================
# AREA 4: Photo & Attachment Upload Limits, Field Name, MIME Type
# ===========================================================================

def test_avatar_upload_contract_field_name_mime_and_4mib_limit(client, prod_env):
    """Positive parity check: multipart field 'file', MIME 'image/jpeg', and 4 MiB ceiling align."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, headers, _ = _create_participant(client, csrf, "Photo Ok", "pok@test.org", prod_env["sent_mail"])

    ok = client.post(
        "/api/v1/profile/avatar",
        headers=headers,
        files={"file": ("avatar.jpg", _make_image("JPEG"), "image/jpeg")},
    )
    assert ok.status_code == 200, ok.text

    wrong_field = client.post(
        "/api/v1/profile/avatar",
        headers=headers,
        files={"avatar": ("avatar.jpg", _make_image("JPEG"), "image/jpeg")},
    )
    assert wrong_field.status_code == 422

    too_big = client.post(
        "/api/v1/profile/avatar",
        headers=headers,
        files={"file": ("huge.jpg", b"\xff\xd8" + b"\x00" * (4 * 1024 * 1024 + 1024), "image/jpeg")},
    )
    assert too_big.status_code == 413


def test_bug_cc_14_chat_attachment_png_not_spoofed_as_jpeg(client, prod_env):
    """BUG-CC-14: Android & iOS uploadChatAttachment hardcode safeMime='image/jpeg' for all image/*,
    causing backend normalize_chat_image to reject every PNG/WebP chat attachment with HTTP 415."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, h1, _ = _create_participant(client, csrf, "Chat A", "chata@test.org", prod_env["sent_mail"])
    p2, _, _ = _create_participant(client, csrf, "Chat B", "chatb@test.org", prod_env["sent_mail"])

    chat = client.post("/api/v1/chats", headers=h1, json={"person_id": p2["id"]})
    assert chat.status_code in (200, 201), chat.text
    chat_id = chat.json()["id"]
    png_bytes = _make_image("PNG")

    # Prove real PNG with real image/png MIME succeeds (201)
    good = client.post(
        f"/api/v1/chats/{chat_id}/attachments",
        headers=h1,
        files={"file": ("diagram.png", png_bytes, "image/png")},
    )
    assert good.status_code == 201, good.text

    # Prove client's spoofed image/jpeg MIME for PNG bytes fails with HTTP 415
    spoofed = client.post(
        f"/api/v1/chats/{chat_id}/attachments",
        headers=h1,
        files={"file": ("photo.jpg", png_bytes, "image/jpeg")},
    )
    assert spoofed.status_code == 415

    # Contract assertion: clients MUST NOT hardcode safeMime = "image/jpeg" for all image/*
    for label, path in (("AndroidAppRepository", ANDROID_REPO_KT), ("IosAppRepository", IOS_REPO_KT)):
        src = path.read_text(encoding="utf-8")
        fn = re.search(r"override suspend fun uploadChatAttachment[\s\S]{0,650}", src)
        assert fn is not None
        assert 'val safeMime = if (isImage) "image/jpeg"' not in fn.group(0), (
            f"BUG-CC-14: {label}.uploadChatAttachment forces safeMime='image/jpeg' for all image/* files, "
            "breaking PNG/WebP chat attachments with HTTP 415"
        )


def test_bug_cc_15_photo_picker_enforces_4mib_ceiling_beyond_quality_82():
    """BUG-CC-15: High-entropy 2048x2048 JPEG at quality=82 can exceed 4 MiB, yet PlatformPhotoPicker stops at quality<=82."""
    # Empirical proof: 2048x2048 high-entropy RGB at JPEG quality=82 (4:4:4) exceeds 4 MiB AVATAR_LIMIT
    raw = os.urandom(2048 * 2048 * 3)
    img = Image.frombytes("RGB", (2048, 2048), raw)
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=82, subsampling=0)
    assert buf.tell() > m.AVATAR_LIMIT, "Expected high-entropy 2048x2048 q=82 4:4:4 JPEG to exceed 4 MiB"

    src = PLATFORM_PHOTO_KT.read_text(encoding="utf-8")
    fn = re.search(r"private fun bitmapToPicked[\s\S]{0,450}", src)
    assert fn is not None
    assert "quality <= 82" not in fn.group(0), (
        "BUG-CC-15: PlatformPhotoPicker.kt stops JPEG compression loop at quality <= 82 without further "
        "quality reduction or dimension downscaling, risking >4 MiB HTTP 413 uploads"
    )


def test_bug_cc_16_file_picker_bounds_stream_before_read_bytes():
    """BUG-CC-16: PlatformPhotoPicker.kt rememberFilePicker calls unbounded readBytes() before checking 10 MiB cap."""
    src = PLATFORM_PHOTO_KT.read_text(encoding="utf-8")
    fn = re.search(r"fun rememberFilePicker[\s\S]{0,900}", src)
    assert fn is not None
    assert "it.readBytes()" not in fn.group(0), (
        "BUG-CC-16: PlatformPhotoPicker.kt rememberFilePicker reads entire file into JVM heap via readBytes() "
        "before checking the 10 MiB limit (OOM risk on large files)"
    )


# ===========================================================================
# AREA 5: Profile Completion % & Micro-Onboarding RecSys Contract
# ===========================================================================

def test_bug_cc_17_profile_completion_percent_aligned_with_backend():
    """BUG-CC-17: ProfileScreen.kt calculateProfileCompletionPercent diverges wildly from backend
    compute_endowed_progress, and AppState.completeMicroOnboarding hardcodes completionPercent = 100."""
    # Case 1: User has name, avatar, company, position, 2-char bio, email, 1 profile interest, NO RecSys prefs
    # Client formula gives: 15+15+15+10+15+10+20 = 100%
    # Backend formula gives: 35 (base) + 10 (company+position) + 0 (bio<15 chars) + 10 (interests) = 55%
    person_row = {
        "name": "Иван Петров",
        "company": "BioLab",
        "position": "Lead",
        "bio": "Hi",
        "interests": '["Биотех"]',
    }
    backend_pct = recsys_eng.compute_endowed_progress(
        person_row,
        explicit_profile={
            "persona": None,
            "seeking_intents": [],
            "offering_intents": [],
            "dev_stages": [],
            "modalities": [],
            "therapeutic_areas": [],
        },
    )
    assert backend_pct == 55, f"Expected backend_pct=55, got {backend_pct}"

    # Verify ProfileScreen.kt does NOT use a contradictory local formula ignoring endowed_progress_pct
    profile_src = PROFILE_SCREEN_KT.read_text(encoding="utf-8")
    app_state_src = APP_STATE_KT.read_text(encoding="utf-8")
    micro_fn = re.search(r"fun completeMicroOnboarding[\s\S]{0,900}", app_state_src)
    assert micro_fn is not None
    assert "completionPercent = 100" not in micro_fn.group(0), (
        "BUG-CC-17: AppState.completeMicroOnboarding hardcodes completionPercent = 100 regardless of backend endowed_progress_pct"
    )
    assert "interestProfile.completionPercent" in profile_src, (
        "BUG-CC-17: ProfileScreen.kt ignores backend InterestProfile.completionPercent (endowed_progress_pct) "
        f"and computes divergent local % (100% vs backend {backend_pct}%)"
    )


def test_bug_cc_18_micro_onboarding_ids_accepted_by_backend_and_android_normalizer(client, prod_env):
    """BUG-CC-18: MicroOnboardingScreen emits 'academia_career' & 'phase_3_commercial' + dumps TAs into modalities."""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, headers, _ = _create_participant(client, csrf, "Recsys User", "rec@test.org", prod_env["sent_mail"])

    # Confirm backend rejects MicroOnboardingScreen's raw IDs with HTTP 422
    bad_persona = client.put("/api/v1/recsys/profile", headers=headers, json={"persona": "academia_career"})
    assert bad_persona.status_code == 422
    bad_stage = client.put("/api/v1/recsys/profile", headers=headers, json={"dev_stages": ["phase_3_commercial"]})
    assert bad_stage.status_code == 422

    # Contract assertion: AndroidAppRepository normalizers must map EVERY persona & stage ID emitted by MicroOnboardingScreen
    android_src = ANDROID_REPO_KT.read_text(encoding="utf-8")
    norm_persona = re.search(r"private fun normalizeRecsysPersona[\s\S]{0,450}", android_src)
    norm_stage = re.search(r"private fun normalizeRecsysStage[\s\S]{0,450}", android_src)
    assert norm_persona and '"academia_career"' in norm_persona.group(0), (
        "BUG-CC-18: AndroidAppRepository.normalizeRecsysPersona silently drops MicroOnboardingScreen persona 'academia_career'"
    )
    assert norm_stage and '"phase_3_commercial"' in norm_stage.group(0), (
        "BUG-CC-18: AndroidAppRepository.normalizeRecsysStage silently drops MicroOnboardingScreen stage 'phase_3_commercial'"
    )


# ===========================================================================
# BONUS HIGH-IMPACT CONTRACT BUGS
# ===========================================================================

def test_bug_cc_19_session_rating_post_visible_on_subsequent_get(client, prod_env):
    """BUG-CC-19: Duplicate GET /api/v1/sessions/{id}/rating route in main.py shadows polls_router.py,
    causing ratings saved via POST to disappear (value=None) on GET!"""
    csrf = _login_admin(client, prod_env["admin_code"])
    _, headers, _ = _create_participant(client, csrf, "Rater User", "rater@test.org", prod_env["sent_mail"])

    # Pick an existing seeded session ID from /api/v1/schedule
    prog = client.get("/api/v1/schedule", headers=headers)
    assert prog.status_code == 200, prog.text
    raw_prog = prog.json()
    items = raw_prog.get("items") if isinstance(raw_prog, dict) else raw_prog
    assert len(items) > 0
    session_id = items[0]["id"]

    posted = client.post(
        f"/api/v1/sessions/{session_id}/rating",
        headers=headers,
        json={"stars": 5, "comment": "Отличный доклад"},
    )
    assert posted.status_code == 200, posted.text

    fetched = client.get(f"/api/v1/sessions/{session_id}/rating", headers=headers)
    assert fetched.status_code == 200, fetched.text
    body = fetched.json()
    assert body.get("stars") == 5 or body.get("value") == 5, (
        f"BUG-CC-19: POST /api/v1/sessions/{session_id}/rating saved stars=5 to session_ratings, "
        f"but GET matched legacy main.py route reading empty ratings table -> returned {body!r}"
    )


def test_bug_cc_20_sse_ready_event_forwarded_by_mobile_repositories():
    """BUG-CC-20: Backend emits SSE 'event: ready' and AppState handles it, but Android/iOS SSE parsers drop it."""
    for label, path in (("AndroidAppRepository", ANDROID_REPO_KT), ("IosAppRepository", IOS_REPO_KT)):
        src = path.read_text(encoding="utf-8")
        sse_block = re.search(r'"message" -> RealtimeEvent\("message"[\s\S]{0,700}', src)
        assert sse_block is not None
        assert '"ready"' in sse_block.group(0), (
            f"BUG-CC-20: {label} SSE event parser drops 'event: ready' emitted by backend /api/v1/events"
        )


def test_bug_cc_21_scan_qr_does_not_return_fake_ok_on_http_error():
    """BUG-CC-21: AppState.scanQr fabricates status='ok' inside its catch block on any server error."""
    app_state_src = APP_STATE_KT.read_text(encoding="utf-8")
    scan_fn = re.search(r"fun scanQr\([\s\S]{0,4500}fun loadAvailability", app_state_src)
    assert scan_fn is not None
    catch_part = scan_fn.group(0).split("catch", 1)[-1]
    assert 'status = "ok"' not in catch_part, (
        "BUG-CC-21: AppState.scanQr fabricates status='ok' (isSuccess=true) when backend rejects a QR scan"
    )
