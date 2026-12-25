"""Adversarial Bug-Hunt Test Suite: RecSys Engine, RecSys Router & Profile Routes.

Agent: BUG-RECSYS-PROFILE (Phase 1)
Scope:
  1. Profile completion percentage (`compute_endowed_progress`) & corrupted interests JSON
  2. RecSys safety & invariants (self, bidirectional blocks, 4 hide reasons + restore,
     deactivated/deleted accounts, non-onboarded ghost accounts, empty candidate pool,
     congestion lambda_v & normalization, zero-shot semantic fallback edge cases,
     BANNED_CREEPY_PHRASES leak/crash prevention)
"""
from __future__ import annotations

import json
import math
import os
import secrets
import sys
import time
from pathlib import Path
from typing import Any

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import main as sbs_main  # noqa: E402
import recsys_engine as engine  # noqa: E402
import recsys_router  # noqa: E402


# ---------------------------------------------------------------------------
# Fixtures & Helpers
# ---------------------------------------------------------------------------

def _make_client(tmp_path: Path, monkeypatch: pytest.MonkeyPatch, *, production_onboarding: bool = False):
    admin_code = secrets.token_urlsafe(32)
    monkeypatch.setenv("ADMIN_CODE", admin_code)
    monkeypatch.setenv("COOKIE_SECURE", "false")
    if production_onboarding:
        monkeypatch.delenv("SBS_TESTING", raising=False)
        monkeypatch.setenv("SBS_ENV", "production")
        monkeypatch.setenv("SBS_REQUIRE_VERIFIED_ONBOARDING", "1")
    else:
        monkeypatch.setenv("SBS_TESTING", "1")
        monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)

    db_file = str(tmp_path / ("prod_hunt.sqlite3" if production_onboarding else "recsys_hunt.sqlite3"))
    monkeypatch.setattr(sbs_main, "DB", db_file)
    monkeypatch.setattr(sbs_main, "DB_PATH", db_file)
    monkeypatch.setattr(recsys_router, "_db_fn", sbs_main.db)
    monkeypatch.setattr(recsys_router, "_current_user_dep", None)
    if not any(getattr(r, "path", "").startswith("/api/v1/recsys/") for r in sbs_main.app.routes):
        sbs_main.app.include_router(recsys_router.router)
    return TestClient(sbs_main.app, raise_server_exceptions=False)


@pytest.fixture
def client(tmp_path, monkeypatch):
    with _make_client(tmp_path, monkeypatch, production_onboarding=False) as c:
        recsys_router.init_tables(sbs_main.db)
        yield c


@pytest.fixture
def prod_client(tmp_path, monkeypatch):
    with _make_client(tmp_path, monkeypatch, production_onboarding=True) as c:
        recsys_router.init_tables(sbs_main.db)
        yield c


def _admin_headers(c: TestClient) -> dict[str, str]:
    resp = c.post("/admin/login", json={"code": os.environ["ADMIN_CODE"]})
    assert resp.status_code == 200, resp.text
    return {"X-CSRF-Token": resp.json()["csrf_token"]}


def _create_user(
    c: TestClient,
    admin_hdrs: dict[str, str],
    *,
    name: str,
    company: str = "",
    position: str = "",
    bio: str = "",
    recovery_email: str = "",
    category: str = "",
    interests: list[str] | None = None,
    onboard: bool = True,
) -> tuple[dict[str, Any], dict[str, str]]:
    payload: dict[str, Any] = {
        "name": name,
        "company": company,
        "position": position,
        "bio": bio,
        "role": "attendee",
    }
    if recovery_email:
        payload["recovery_email"] = recovery_email
    r = c.post("/admin/api/participants", headers=admin_hdrs, json=payload)
    assert r.status_code == 201, r.text
    created = r.json()
    pid = created["profile"]["id"]
    if onboard:
        with sbs_main.db() as conn:
            conn.execute(
                "UPDATE people SET email_verified=1, profile_completed=1, "
                "consent_accepted_at='2027-01-01T00:00:00+00:00' WHERE id=?",
                (pid,),
            )
    login = c.post("/api/v1/auth/login", json={"code": created["code"]})
    assert login.status_code == 200, login.text
    auth_hdrs = {"Authorization": "Bearer " + login.json()["access_token"]}
    if category or interests is not None:
        patch_body: dict[str, Any] = {}
        if category:
            patch_body["category"] = category
        if interests is not None:
            patch_body["interests"] = interests
        pr = c.patch("/api/v1/me/profile", headers=auth_hdrs, json=patch_body)
        assert pr.status_code == 200, pr.text
    return created["profile"], auth_hdrs


def _startup_user(uid: str = "u_startup", **overrides: Any) -> dict[str, Any]:
    base = {
        "id": uid,
        "name": "Ксения Разработчик",
        "company": "ОнкоНова Терапьютикс",
        "position": "CEO, сооснователь",
        "bio": "Разрабатываем доклинический ADC-конъюгат в онкологии. Привлекаем seed и открыты к out-licensing.",
        "persona": "biotech_startup",
        "seeking_intents": ["fundraising", "out_licensing"],
        "offering_intents": ["out_licensing"],
        "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
        "active": 1,
        "deleted": 0,
        "email_verified": 1,
        "profile_completed": 1,
    }
    base.update(overrides)
    return base


def _vc_user(uid: str = "u_vc", **overrides: Any) -> dict[str, Any]:
    base = {
        "id": uid,
        "name": "Ирина Инвестор",
        "company": "БиоВенчур Капитал",
        "position": "Управляющий партнёр",
        "bio": "Инвестирую seed и Series A в доклинические онкологические биотех-стартапы (ADC, антитела).",
        "persona": "investor_vc",
        "seeking_intents": ["deal_flow"],
        "offering_intents": ["deal_flow"],
        "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
        "active": 1,
        "deleted": 0,
        "email_verified": 1,
        "profile_completed": 1,
    }
    base.update(overrides)
    return base


# ===========================================================================
# PART 1: Profile Completion (`compute_endowed_progress`) & Corrupted JSON
# ===========================================================================

def test_endowed_progress_strictly_below_100_without_interests_all_other_fields_filled(client):
    """User with ALL profile fields filled EXCEPT interests (interests=[] and no recsys
    chips/modalities/TAs/intents) MUST strictly get < 100%, and adding interests raises it to 100%.
    """
    full_meta_no_interests = {
        "id": "u_full_meta",
        "name": "Иван Сергеевич Петров",
        "firstName": "Иван",
        "surname": "Петров",
        "patronymic": "Сергеевич",
        "recovery_email": "ivan@biotech-corp.invalid",
        "phone": "+7 900 111-22-33",
        "category": "Сотрудник коммерческой организации или НКО",
        "company": "БиоТех Инновации",
        "position": "Директор по науке (CSO)",
        "bio": "Руководитель доклинических исследований моноклональных антител и ADC в онкологии.",
        "avatar_url": "/media/avatars/" + ("a" * 64) + ".webp",
        "interests": [],
    }

    # 1. All basic profile fields filled, ZERO interests and ZERO recsys chips -> strictly < 100%
    pct_no_chips = engine.compute_endowed_progress(full_meta_no_interests)
    assert 35 <= pct_no_chips <= 65
    assert pct_no_chips < 100

    # 2. Add persona + dev_stages ONLY (still NO interests, NO modalities/TAs/intents) -> still <= 65% < 100%
    pct_persona_stage = engine.compute_endowed_progress(
        full_meta_no_interests,
        {"persona": "biotech_startup", "dev_stages": ["preclinical_ind"]},
    )
    assert pct_no_chips < pct_persona_stage <= 65
    assert pct_persona_stage < 100

    # 3. Add structured recsys prefs (intents + modalities + TAs), STILL user.interests=[] -> strictly < 100%
    full_recsys = {
        "persona": "biotech_startup",
        "dev_stages": ["preclinical_ind"],
        "seeking_intents": ["fundraising", "out_licensing"],
        "offering_intents": ["out_licensing"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    pct_chips_no_user_interests = engine.compute_endowed_progress(full_meta_no_interests, full_recsys)
    assert pct_persona_stage < pct_chips_no_user_interests <= 90
    assert pct_chips_no_user_interests < 100

    # 4. Now add user.interests -> cleanly reaches 100%
    with_interests = {**full_meta_no_interests, "interests": ["Онкология", "ADC"]}
    pct_full = engine.compute_endowed_progress(with_interests, full_recsys)
    assert pct_full > pct_chips_no_user_interests
    assert pct_full == 100

    # 5. End-to-end API progression: verify adding interests raises pct to 100%, removing drops < 100%
    ah = _admin_headers(client)
    _, h_u = _create_user(
        client, ah,
        name="Елена Полная",
        company="БиоТех Альфа",
        position="CSO",
        bio="Разрабатываем противоопухолевые антитела и доклинические конъюгаты ADC.",
        category="Сотрудник коммерческой организации или НКО",
        interests=[],
    )
    p0 = client.get("/api/v1/recsys/profile", headers=h_u).json()["endowed_progress_pct"]
    assert p0 < 100

    p1 = client.put("/api/v1/recsys/profile", headers=h_u, json=full_recsys).json()["endowed_progress_pct"]
    assert p0 < p1 < 100

    assert client.patch("/api/v1/me/profile", headers=h_u, json={"interests": ["Онкология"]}).status_code == 200
    p2 = client.get("/api/v1/recsys/profile", headers=h_u).json()["endowed_progress_pct"]
    assert p2 == 100

    # Clearing interests back to [] MUST drop completion back strictly below 100%
    assert client.patch("/api/v1/me/profile", headers=h_u, json={"interests": []}).status_code == 200
    p3 = client.get("/api/v1/recsys/profile", headers=h_u).json()["endowed_progress_pct"]
    assert p3 < 100


def test_corrupted_malformed_interests_json_never_crashes_and_never_inflates_to_100(client):
    """BUG-04A: Corrupted/malformed `interests` JSON strings (e.g. '[broken', '{bad', '[null]',
    '[{}, []]', [None]) MUST NOT crash compute_endowed_progress/resolve_profile AND MUST NOT
    be treated as valid filled interests that falsely inflate completion to 100%!
    """
    full_recsys = {
        "persona": "biotech_startup",
        "dev_stages": ["preclinical_ind"],
        "seeking_intents": ["fundraising"],
        "offering_intents": ["out_licensing"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    corrupted_inputs: list[Any] = [
        "[invalid json",
        "{broken",
        '["oncology", ',
        "][{",
        "[null]",
        "[null, null]",
        "[{}, []]",
        "[true, false, 123]",
        "null",
        "123",
        "true",
        '{"not": "a_list"}',
        [None, "", "   "],
        [{}, []],
        None,
        42,
        {"bad": 1},
    ]

    for raw in corrupted_inputs:
        user = {
            "id": "u_corrupt",
            "name": "Corrupt Test",
            "company": "BioLab",
            "position": "CEO",
            "bio": "Developing oncology ADC therapeutics at preclinical stage.",
            "interests": raw,
        }
        # Must never crash
        pct = engine.compute_endowed_progress(user, full_recsys)
        resolved = engine.resolve_profile(user, full_recsys)
        assert isinstance(pct, int) and 35 <= pct <= 100
        # Corrupted JSON / null / non-string garbage MUST NOT parse as real interests or hit 100%!
        assert resolved["interests"] == [], f"Corrupted interests {raw!r} leaked into parsed list: {resolved['interests']!r}"
        assert pct < 100, f"Corrupted interests {raw!r} falsely inflated completion to {pct}%!"

    # Also verify SQLite corrupted `people.interests` via HTTP /api/v1/me/profile & /api/v1/recsys/profile
    ah = _admin_headers(client)
    u, h_u = _create_user(
        client, ah,
        name="DB Corrupt",
        company="BioLab",
        position="CEO",
        bio="Developing oncology ADC therapeutics at preclinical stage.",
    )
    assert client.put("/api/v1/recsys/profile", headers=h_u, json=full_recsys).status_code == 200

    for db_bad in ("[invalid json", "{broken", "[null]", "[{}, []]"):
        with sbs_main.db() as conn:
            conn.execute("UPDATE people SET interests=? WHERE id=?", (db_bad, u["id"]))
        me_resp = client.get("/api/v1/me/profile", headers=h_u)
        assert me_resp.status_code == 200, f"/me/profile failed on {db_bad!r}: {me_resp.text}"
        assert me_resp.json()["interests"] == [], f"own_interests leaked garbage for {db_bad!r}: {me_resp.json()['interests']!r}"

        rec_resp = client.get("/api/v1/recsys/profile", headers=h_u)
        assert rec_resp.status_code == 200, f"/recsys/profile failed on {db_bad!r}: {rec_resp.text}"
        assert rec_resp.json()["endowed_progress_pct"] < 100, (
            f"Corrupted DB interests={db_bad!r} falsely produced 100% completion!"
        )


def test_corrupted_json_in_user_interest_profiles_does_not_crash_recsys_endpoints(client):
    """BUG-04B: A corrupted JSON column in `user_interest_profiles` MUST NOT crash
    GET /api/v1/recsys/profile, GET /api/v1/recsys/people, or GET /api/v1/recsys/vector-pack
    with HTTP 500 for the affected user OR other users!
    """
    ah = _admin_headers(client)
    u1, h1 = _create_user(
        client, ah, name="Healthy User", company="NovaBio", position="CEO",
        bio="Preclinical oncology ADC startup raising seed.",
    )
    u2, h2 = _create_user(
        client, ah, name="Corrupted Profile User", company="Venture X", position="Partner",
        bio="Seed investor in preclinical oncology ADC.",
    )

    with sbs_main.db() as conn:
        conn.execute(
            "INSERT OR REPLACE INTO user_interest_profiles("
            "person_id,persona,seeking_intents,offering_intents,dev_stages,modalities,therapeutic_areas,scrutable_excludes"
            ") VALUES(?,?,?,?,?,?,?,?)",
            (u2["id"], "investor_vc", "{corrupted", "[bad", "not_json", "{broken", "][", "{oops"),
        )

    r_self = client.get("/api/v1/recsys/profile", headers=h2)
    assert r_self.status_code == 200, f"Corrupted user_interest_profiles crashed /profile: {r_self.status_code} {r_self.text}"

    r_other_people = client.get("/api/v1/recsys/people", headers=h1)
    assert r_other_people.status_code == 200, (
        f"One corrupted row in user_interest_profiles crashed /recsys/people for OTHER users: "
        f"{r_other_people.status_code} {r_other_people.text}"
    )

    r_vp = client.get("/api/v1/recsys/vector-pack", headers=h1)
    assert r_vp.status_code == 200, (
        f"One corrupted row in user_interest_profiles crashed /vector-pack: {r_vp.status_code} {r_vp.text}"
    )


def test_endowed_progress_does_not_count_auto_inferred_fields_or_invalid_stages():
    """BUG-04C: Calling compute_endowed_progress on a partially explicit resolved profile
    MUST NOT count auto-inferred modalities/TAs/intents as explicit selections, and invalid
    dev_stages values MUST NOT award completion credit.
    """
    user = {
        "id": "u_partial",
        "name": "Partial User",
        "company": "ОнкоБио",
        "position": "CEO",
        "bio": "Разрабатываем доклинические антитела ADC в онкологии.",
        "interests": ["Онкология"],
    }
    # User ONLY selected persona (no stages, no intents, no modalities, no TAs)
    resolved = engine.resolve_profile(user, {"persona": "biotech_startup"})
    pct_inside = resolved["endowed_progress_pct"]
    pct_recomputed = engine.compute_endowed_progress(resolved)
    assert pct_inside < 100
    assert pct_recomputed == pct_inside, (
        f"compute_endowed_progress(resolved) inflated progress from {pct_inside}% to {pct_recomputed}% "
        "by treating auto-inferred modalities/TAs/intents as explicit!"
    )

    # Invalid dev_stages string should NOT grant the +5% stage credit
    pct_valid_none = engine.compute_endowed_progress(user, {"persona": "biotech_startup"})
    pct_bogus_stage = engine.compute_endowed_progress(
        user, {"persona": "biotech_startup", "dev_stages": ["not_a_real_stage"]},
    )
    assert pct_bogus_stage == pct_valid_none, (
        f"Invalid dev_stages boosted progress from {pct_valid_none}% to {pct_bogus_stage}%!"
    )


# ===========================================================================
# PART 2: RecSys Safety & Invariants (Self, Blocks, Hides, Deactivated,
#         Deleted, Non-Onboarded Ghost Accounts)
# ===========================================================================

def test_self_bidirectional_blocks_and_four_hide_reasons_never_appear(client):
    """Self, blocked users (BOTH directions!), legacy hidden users, and all 4 hide reasons
    (`already_know`, `wrong_role_stage`, `no_time_today`, `not_my_topic`) MUST NEVER appear.
    """
    ah = _admin_headers(client)
    me, h_me = _create_user(
        client, ah, name="Я Стартап", company="МойБиотех", position="CEO",
        bio="Разрабатываем доклинический ADC в онкологии, привлекаем seed и ищем фарм-партнёра.",
    )
    # Candidates that all strongly match `me`
    c_blk_out, h_blk_out = _create_user(
        client, ah, name="Заблокирован Мной", company="Фонд Блок 1", position="Управляющий партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_blk_in, h_blk_in = _create_user(
        client, ah, name="Заблокировал Меня", company="Фонд Блок 2", position="Управляющий партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_h1, _ = _create_user(
        client, ah, name="Скрыт already_know", company="Фонд Скрыт 1", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_h2, _ = _create_user(
        client, ah, name="Скрыт wrong_role_stage", company="Фонд Скрыт 2", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_h3, _ = _create_user(
        client, ah, name="Скрыт no_time_today", company="Фонд Скрыт 3", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_h4, _ = _create_user(
        client, ah, name="Скрыт not_my_topic", company="Фонд Скрыт 4", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_legacy_hide, _ = _create_user(
        client, ah, name="Скрыт Legacy", company="Фонд Скрыт 5", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_deact, _ = _create_user(
        client, ah, name="Деактивированный", company="Фонд Деакт", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    c_del, _ = _create_user(
        client, ah, name="Удалённый", company="Фонд Удал", position="Партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )

    # Apply blocks in BOTH directions!
    assert client.post(f"/api/v1/blocks/{c_blk_out['id']}", headers=h_me).status_code == 201
    assert client.post(f"/api/v1/blocks/{me['id']}", headers=h_blk_in).status_code == 201

    # Apply all 4 diagnostic hide reasons + legacy hide
    for target, reason in (
        (c_h1, "already_know"),
        (c_h2, "wrong_role_stage"),
        (c_h3, "no_time_today"),
        (c_h4, "not_my_topic"),
    ):
        resp = client.post(
            "/api/v1/recsys/feedback",
            headers=h_me,
            json={"target_id": target["id"], "action": "hide", "reason": reason},
        )
        assert resp.status_code == 200, resp.text
        if resp.json()["replacement"]:
            assert resp.json()["replacement"]["id"] not in {
                me["id"], c_blk_out["id"], c_blk_in["id"], target["id"],
            }
    assert client.post(f"/api/v1/me/hidden-recommendations/{c_legacy_hide['id']}", headers=h_me).status_code == 201

    # Deactivate c_deact and delete c_del
    assert client.patch(f"/admin/api/participants/{c_deact['id']}", headers=ah, json={"active": False}).status_code == 200
    assert client.delete(f"/admin/api/participants/{c_del['id']}", headers=ah).status_code == 200

    # Check recommendations for `me` -> MUST be completely empty (0 leaks!)
    r_me = client.get("/api/v1/recsys/people?limit=5&include_explore=true&tau=0.0", headers=h_me)
    assert r_me.status_code == 200, r_me.text
    returned_ids = {item["id"] for item in r_me.json()["items"]}
    forbidden = {
        me["id"], c_blk_out["id"], c_blk_in["id"],
        c_h1["id"], c_h2["id"], c_h3["id"], c_h4["id"],
        c_legacy_hide["id"], c_deact["id"], c_del["id"],
        "admin", "admin_viewer",
    }
    assert returned_ids.isdisjoint(forbidden), f"Forbidden users leaked into recommendations: {returned_ids & forbidden}"
    assert r_me.json()["items"] == []

    # Check REVERSE direction: c_blk_out (who was blocked BY `me`) MUST NOT see `me` either!
    r_rev = client.get("/api/v1/recsys/people?limit=5&include_explore=true&tau=0.0", headers=h_blk_out)
    assert r_rev.status_code == 200
    assert me["id"] not in {x["id"] for x in r_rev.json()["items"]}
    assert client.get(f"/api/v1/recsys/icebreakers/{me['id']}", headers=h_blk_out).status_code == 403
    assert client.get(f"/api/v1/recsys/icebreakers/{c_blk_in['id']}", headers=h_me).status_code == 403

    # Vector-pack MUST also exclude bidirectional blocks, deactivated, and deleted users
    vp_ids = {
        r["entity_id"]
        for r in engine.parse_sbsv_pack(client.get("/api/v1/recsys/vector-pack", headers=h_me).content)["records"]
    }
    assert c_blk_out["id"] not in vp_ids
    assert c_blk_in["id"] not in vp_ids
    assert c_deact["id"] not in vp_ids
    assert c_del["id"] not in vp_ids


def test_engine_recommend_people_filters_inactive_deleted_admin_and_blank_ghost_candidates():
    """BUG-01A: Direct `engine.recommend_people()` MUST NEVER return self, inactive (`active=0`),
    deleted (`deleted=1`), admin/viewer role accounts, or blank-name ghost rows even if passed
    in the candidate list!
    """
    viewer = _startup_user("v_1")
    candidates = [
        _startup_user("v_1"),  # self
        _vc_user("cand_inactive", active=0, deleted=0),
        _vc_user("cand_deleted", active=1, deleted=1),
        _vc_user("cand_both_dead", active=0, deleted=1),
        _vc_user("cand_admin_role", role="admin"),
        _vc_user("cand_viewer_role", role="viewer"),
        _vc_user("cand_blank_name", name="   "),
        _vc_user("cand_valid"),
    ]
    res = engine.recommend_people(viewer, candidates, limit=5, tau=0.1, include_explore=True)
    ids = [item["id"] for item in res["items"]]
    assert ids == ["cand_valid"], f"Unsafe candidates leaked from recommend_people: {ids}"


def test_non_onboarded_ghost_accounts_excluded_in_production_and_cannot_bypass_onboarding_gate(prod_client):
    """BUG-01B (CRITICAL): In production mode (`onboarding_gate_enabled() == True`):
    1. Non-onboarded ghost accounts (`email_verified=0` or `profile_completed=0`) MUST NEVER
       appear in `/api/v1/recsys/people`, `/api/v1/recsys/vector-pack`, or `/api/v1/recsys/icebreakers/{ghost_id}`.
    2. Non-onboarded ghost accounts MUST NOT bypass the BT-I-012 onboarding gate via
       `/api/v1/recsys/people`, `/api/v1/recsys/icebreakers/{id}`, or `/api/v1/recsys/vector-pack` (403).
    """
    assert sbs_main.onboarding_gate_enabled() is True
    ah = _admin_headers(prod_client)

    onboarded_startup, h_startup = _create_user(
        prod_client, ah,
        name="Onboarded Startup",
        company="OnboardBio",
        position="CEO",
        bio="Developing preclinical oncology ADC, raising seed.",
        recovery_email="onboarded.startup@biotech.invalid",
        onboard=True,
    )
    ghost_unverified, h_ghost_unver = _create_user(
        prod_client, ah,
        name="Ghost Unverified VC",
        company="Ghost Ventures 1",
        position="Managing Partner",
        bio="Seed investor in preclinical oncology ADC startups.",
        recovery_email="ghost1@vc.invalid",
        onboard=False,
    )
    ghost_incomplete, _ = _create_user(
        prod_client, ah,
        name="Ghost Incomplete VC",
        company="Ghost Ventures 2",
        position="Managing Partner",
        bio="Seed investor in preclinical oncology ADC startups.",
        recovery_email="ghost2@vc.invalid",
        onboard=False,
    )
    # Mark ghost_incomplete as email_verified=1 ONLY (still profile_completed=0, no consent!)
    with sbs_main.db() as conn:
        conn.execute("UPDATE people SET email_verified=1, profile_completed=0 WHERE id=?", (ghost_incomplete["id"],))

    # 1. Fully onboarded viewer MUST NOT see either ghost account in recommendations!
    recs = prod_client.get("/api/v1/recsys/people?limit=5&include_explore=true&tau=0.0", headers=h_startup)
    assert recs.status_code == 200, recs.text
    rec_ids = {it["id"] for it in recs.json()["items"]}
    assert ghost_unverified["id"] not in rec_ids, "Unverified ghost account leaked into /recsys/people!"
    assert ghost_incomplete["id"] not in rec_ids, "Incomplete-profile ghost account leaked into /recsys/people!"

    # 2. Icebreakers for ghost account MUST return 404 (not expose unconsented ghost's profile!)
    ice_ghost = prod_client.get(f"/api/v1/recsys/icebreakers/{ghost_unverified['id']}", headers=h_startup)
    assert ice_ghost.status_code == 404, f"Ghost account exposed on /recsys/icebreakers: {ice_ghost.status_code}"

    # 3. Vector-pack MUST NOT include ghost accounts!
    vp_resp = prod_client.get("/api/v1/recsys/vector-pack", headers=h_startup)
    assert vp_resp.status_code == 200
    vp_ids = {r["entity_id"] for r in engine.parse_sbsv_pack(vp_resp.content)["records"]}
    assert ghost_unverified["id"] not in vp_ids, "Unverified ghost account leaked into /recsys/vector-pack!"
    assert ghost_incomplete["id"] not in vp_ids, "Incomplete ghost account leaked into /recsys/vector-pack!"

    # 4. Unonboarded ghost user MUST get 403 onboarding_required on recsys networking routes (BT-I-012)!
    for path in (
        "/api/v1/recsys/people",
        f"/api/v1/recsys/icebreakers/{onboarded_startup['id']}",
        "/api/v1/recsys/vector-pack",
    ):
        resp = prod_client.get(path, headers=h_ghost_unver)
        assert resp.status_code == 403, f"Unonboarded ghost bypassed BT-I-012 on {path}: got {resp.status_code}"
        assert resp.json().get("detail") == "onboarding_required"


def test_deleted_account_scrubs_person_seek_and_offer_vectors_and_rejects_deleted_token(client):
    """BUG-05 & BUG-01C:
    1. `scrub_deleted_account` MUST delete BOTH `person_seek` and `person_offer` rows from `entity_vectors`!
    2. `recsys_router.get_current_user` MUST reject tokens for rows with `deleted=1` (even if `active=1`).
    """
    ah = _admin_headers(client)
    u_del, h_del = _create_user(
        client, ah, name="Delete Vector Check", company="DelBio", position="CEO",
        bio="Preclinical ADC oncology startup.",
    )
    assert client.put("/api/v1/recsys/profile", headers=h_del, json={"persona": "biotech_startup"}).status_code == 200
    with sbs_main.db() as conn:
        before = conn.execute("SELECT entity_type FROM entity_vectors WHERE entity_id=?", (u_del["id"],)).fetchall()
        assert {r["entity_type"] for r in before} == {"person_seek", "person_offer"}

    assert client.delete(f"/admin/api/participants/{u_del['id']}", headers=ah).status_code == 200

    with sbs_main.db() as conn:
        after = conn.execute("SELECT entity_type FROM entity_vectors WHERE entity_id=?", (u_del["id"],)).fetchall()
    assert after == [], f"Deleted user's vectors leaked in entity_vectors: {[r['entity_type'] for r in after]}"

    # Also verify recsys_router.get_current_user checks p.deleted=0!
    u_flag, h_flag = _create_user(client, ah, name="Flagged Deleted", company="Bio", position="CEO", bio="Oncology")
    with sbs_main.db() as conn:
        conn.execute("UPDATE people SET active=1, deleted=1 WHERE id=?", (u_flag["id"],))
    r_deleted = client.get("/api/v1/recsys/profile", headers=h_flag)
    assert r_deleted.status_code == 401, f"recsys_router accepted token for deleted=1 user: {r_deleted.status_code}"


def test_restore_hidden_recommendation_and_target_kind_feedback_isolation(client):
    """BUG-07:
    1. Hiding a user via `POST /api/v1/recsys/feedback` (`reason='already_know'`) and then
       restoring via `DELETE /api/v1/me/hidden-recommendations/{id}` MUST allow them to reappear.
    2. Submitting feedback with `target_kind='news'` MUST NOT exclude people or penalize people recs.
    """
    ah = _admin_headers(client)
    me, h_me = _create_user(
        client, ah, name="Startup Restore", company="RestoreBio", position="CEO",
        bio="Developing preclinical oncology ADC, raising seed.",
    )
    vc1, _ = _create_user(
        client, ah, name="VC Restore", company="RestoreVC", position="Managing Partner",
        bio="Seed investor in preclinical oncology ADC.",
    )
    vc2, _ = _create_user(
        client, ah, name="VC TargetKind", company="NewsVC", position="Managing Partner",
        bio="Seed investor in preclinical oncology ADC.",
    )

    # Verify both appear initially
    init_ids = {x["id"] for x in client.get("/api/v1/recsys/people?limit=5", headers=h_me).json()["items"]}
    assert vc1["id"] in init_ids and vc2["id"] in init_ids

    # 1. Submit hide with target_kind='news' using vc2's ID -> MUST NOT hide person vc2!
    fb_news = client.post(
        "/api/v1/recsys/feedback",
        headers=h_me,
        json={"target_id": vc2["id"], "target_kind": "news", "action": "hide", "reason": "not_my_topic"},
    )
    assert fb_news.status_code == 200
    after_news_ids = {x["id"] for x in client.get("/api/v1/recsys/people?limit=5", headers=h_me).json()["items"]}
    assert vc2["id"] in after_news_ids, "Feedback with target_kind='news' polluted people recommendations!"

    # 2. Hide vc1 via already_know, then restore via DELETE /api/v1/me/hidden-recommendations/{id}
    assert client.post(
        "/api/v1/recsys/feedback",
        headers=h_me,
        json={"target_id": vc1["id"], "target_kind": "person", "action": "hide", "reason": "already_know"},
    ).status_code == 200
    assert vc1["id"] not in {x["id"] for x in client.get("/api/v1/recsys/people?limit=5", headers=h_me).json()["items"]}
    assert client.delete(f"/api/v1/me/hidden-recommendations/{vc1['id']}", headers=h_me).status_code == 200
    after_restore_ids = {x["id"] for x in client.get("/api/v1/recsys/people?limit=5", headers=h_me).json()["items"]}
    assert vc1["id"] in after_restore_ids, "DELETE /me/hidden-recommendations/{id} failed to restore already_know hide!"


# ===========================================================================
# PART 3: Empty Candidate Pool, Congestion lambda_v & Normalization Invariants
# ===========================================================================

def test_empty_candidate_pool_returns_clean_empty_200_and_zero_div_by_zero(client):
    """Empty candidate pool & empty content tables return clean `[]` with `200 OK`
    and zero division-by-zero in congestion `lambda_v` or normalization.
    """
    ah = _admin_headers(client)
    _, h_solo = _create_user(
        client, ah, name="Solo Participant", company="SoloBio", position="CEO",
        bio="Developing oncology ADC assets at preclinical stage.",
    )

    # Solo user -> zero other candidates
    for qs in ("", "?limit=1&include_explore=false", "?limit=5&include_explore=true&tau=0.0", "?limit=3&tau=1.0"):
        r = client.get(f"/api/v1/recsys/people{qs}", headers=h_solo)
        assert r.status_code == 200, r.text
        body = r.json()
        assert body["items"] == []
        assert body["count"] == 0
        assert body["abstained"] is True
        assert isinstance(body["abstention_reason"], str) and len(body["abstention_reason"]) > 0

    # Empty content tables -> sessions/news/partners/vector-pack all return 200 cleanly
    with sbs_main.db() as conn:
        conn.execute("DELETE FROM content")
    assert client.get("/api/v1/recsys/sessions", headers=h_solo).json()["items"] == []
    assert client.get("/api/v1/recsys/news", headers=h_solo).json()["items"] == []
    assert client.get("/api/v1/recsys/partners", headers=h_solo).status_code == 200
    assert client.get("/api/v1/recsys/vector-pack", headers=h_solo).status_code == 200

    # Direct engine empty pool & congestion edge cases
    r_unit = engine.recommend_people(_startup_user(), [], limit=3)
    assert r_unit["items"] == [] and r_unit["count"] == 0 and r_unit["abstained"] is True

    # Congestion lambda_v edge values (zero cap, zero pending, negative, extreme overflow)
    for harmonic, pending, cap, beta in (
        (0.0, 0, 6, 0.65),
        (0.85, 0, 0, 0.65),
        (0.85, 0, 6, 0.0),
        (0.85, -10, 6, 0.65),
        (0.85, 100_000, 6, 0.65),
    ):
        res = engine.apply_congestion_control(harmonic, pending, cap_v=cap, beta=beta)
        assert math.isfinite(res["adjusted_score"])
        assert math.isfinite(res["congestion_factor"])
        assert math.isfinite(res["shadow_price_lambda"])
        assert 0.0 <= res["congestion_factor"] <= 1.0
        assert 0.0 <= res["shadow_price_lambda"] <= 1.0
        assert res["adjusted_score"] >= 0.0

    # Zero vector normalization & cosine edge cases
    assert engine.encode_text_128d("") == [0.0] * engine.VECTOR_DIM
    assert engine.cosine_f32([0.0] * 128, [0.0] * 128) == 0.0
    qb, qs_val = engine.quantize_int8([0.0] * 128)
    assert len(qb) == 128 and math.isfinite(qs_val) and qs_val > 0.0


def test_nan_and_inf_vectors_do_not_produce_spurious_matches_or_chips():
    """BUG-06B: NaN/Inf vectors or scales MUST be rejected cleanly (never pass min_cos or return 0.99)."""
    for bad_vec in (
        [float("nan")] * engine.VECTOR_DIM,
        [float("inf")] * engine.VECTOR_DIM,
        [float("-inf")] * engine.VECTOR_DIM,
        (b"\x01" * engine.VECTOR_DIM, float("nan")),
        (b"\x01" * engine.VECTOR_DIM, float("inf")),
    ):
        sem = engine.infer_semantic_chips_from_vector(bad_vec, top_k=4, min_cos=0.22)
        assert sem["source"] == "none" and sem["chip_ids"] == [], (
            f"Non-finite vector {type(bad_vec)} bypassed norm/cosine gate and returned {sem['chip_ids']}"
        )

    u_a, u_b = _startup_user("ua"), _vc_user("ub")
    nan_vecs = {
        ("person_seek", "ua"): (b"\x01" * 128, float("nan")),
        ("person_offer", "ua"): (b"\x01" * 128, float("nan")),
        ("person_seek", "ub"): (b"\x01" * 128, float("nan")),
        ("person_offer", "ub"): (b"\x01" * 128, float("nan")),
    }
    comp = engine.compute_biotech_compatibility(u_a, u_b, vectors=nan_vecs)
    assert math.isfinite(comp["semantic_uv"]) and comp["semantic_uv"] == 0.0, (
        f"NaN scale produced bogus semantic_uv={comp['semantic_uv']} (min(1.0, nan) bug!)"
    )
    assert math.isfinite(comp["semantic_vu"]) and comp["semantic_vu"] == 0.0


# ===========================================================================
# PART 4: Zero-Shot Semantic Prototype Fallback (`taxonomy_chips_128d.bin`)
# ===========================================================================

def test_semantic_fallback_empty_emoji_and_10k_char_bios():
    """BUG-06A: Test empty string bio, emoji-only bio, and 10,000-char bio:
    - Never crashes
    - Empty bio & pure non-linguistic emoji-only bio MUST NOT hallucinate random biotech chips!
    - 10,000-char biotech bio finishes cleanly and produces sensible modalities/TAs.
    """
    # 1. Empty string bio
    r_empty = engine.resolve_profile(
        {"id": "u_empty", "name": "Empty", "company": "", "position": "", "bio": ""},
        {"skip_onboarding": True},
    )
    assert r_empty["semantic_fallback_used"] is False
    assert r_empty["semantic_chips"] == []
    assert r_empty["endowed_progress_pct"] == 35

    # 2. Pure emoji-only bio & punctuation-only bio -> MUST NOT hallucinate AAV/mRNA/VC chips!
    for label, user in (
        ("happy_emojis", {"id": "u_em1", "name": "Emoji", "company": "", "position": "", "bio": "😀🎉🔥💯😎🚀👍❤️"}),
        ("science_emojis", {"id": "u_em2", "name": "SciEmoji", "company": "🧬🔬", "position": "🧪", "bio": "🧬🔬💊🧪🦠💉🧫🏥"}),
        ("punct_only", {"id": "u_pun", "name": "Punct", "company": "...", "position": "---", "bio": "!!! ??? ... --- ///"}),
    ):
        r = engine.resolve_profile(user, {"skip_onboarding": True})
        assert r["semantic_chips"] == [], (
            f"{label} hallucinated semantic chips from non-word characters: {r['semantic_chips']}"
        )
        assert r["modalities"] == [], (
            f"{label} hallucinated modalities from non-word characters: {r['modalities']}"
        )

    # 3. 10,000-char bio (both real biotech prose and 10k-char repetition)
    long_biotech_bio = (
        "Developing preclinical monoclonal antibodies and ADC conjugates targeting solid tumors in oncology. " * 120
    )[:10_000]
    assert len(long_biotech_bio) == 10_000
    t0 = time.monotonic()
    r_long = engine.resolve_profile(
        {"id": "u_10k", "name": "Long Bio", "company": "NovaBio", "position": "CSO", "bio": long_biotech_bio},
        {"skip_onboarding": True},
    )
    elapsed_sec = time.monotonic() - t0
    assert elapsed_sec < 5.0
    assert "biologics_mab_adc" in r_long["modalities"]
    assert "oncology" in r_long["therapeutic_areas"]

    long_junk_bio = "x" * 10_000
    r_junk = engine.resolve_profile(
        {"id": "u_10k_junk", "name": "Junk", "company": "", "position": "", "bio": long_junk_bio},
        {"skip_onboarding": True},
    )
    assert isinstance(r_junk["persona"], str) and r_junk["persona"] in engine.PERSONAS


def test_english_only_bios_not_corrupted_by_qwerty_recovery_and_pii_scrubbed_first():
    """BUG-03 (CRITICAL): Normal English-only biotech bios with apostrophes (`We're`,
    `Alzheimer's`), abbreviations (`Ph.D.`, `e.g.`), 4-consonant biotech terms (`transplantation`,
    `downstream`, `hydrophobic`, `phosphatase`), or emails MUST NOT be mangled into Cyrillic
    gibberish by `_maybe_fix_qwerty_line`, AND emails/URLs MUST be scrubbed BEFORE layout recovery!
    """
    # 1. PII must be scrubbed BEFORE QWERTY recovery so emails/URLs never leak as Cyrillic gibberish
    pii_only = "test@example.com +7 999 123-45-67 https://example.com @handle"
    cleaned_pii = engine.prepare_text(pii_only, strip_hobbies=True, remove_pii=True)
    assert cleaned_pii == "", f"PII leaked past scrub_pii due to premature QWERTY conversion: {cleaned_pii!r}"

    # 2. Normal English biotech bios must preserve English text and extract correct domain/TA
    cases = [
        (
            "We're developing CRISPR therapies for Alzheimer's and Parkinson's disease.",
            "cell_gene_therapy",
            "cns_neuro",
        ),
        (
            "High-throughput screening of hydrophobic small molecules, e.g. kinase inhibitors.",
            "small_molecules",
            None,
        ),
        (
            "Researching downstream constructs in oncology and phosphatase pathways.",
            None,
            "oncology",
        ),
        (
            "Biotech founder working on mRNA vaccines and LNP delivery. We've completed IND-enabling studies. Contact: founder@mrnabio.org",
            "rna_mrna_lnp",
            "immunology",
        ),
    ]
    for bio, expected_mod, expected_ta in cases:
        cleaned = engine.prepare_text(bio, strip_hobbies=True, remove_pii=True)
        # Must stay in Latin script (NOT mangled into Cyrillic gibberish!)
        cyrillic_chars = sum(1 for ch in cleaned if "а" <= ch.lower() <= "я")
        assert cyrillic_chars == 0, f"English bio was corrupted into Cyrillic gibberish: {bio!r} -> {cleaned!r}"
        assert "@" not in cleaned, f"Email leaked into prepared text: {cleaned!r}"

        resolved = engine.resolve_profile(
            {"id": "u_en", "name": "Dr. Jane Doe", "company": "Oxford BioLabs", "position": "Scientist", "bio": bio},
            {"skip_onboarding": True},
        )
        if expected_mod:
            assert expected_mod in resolved["modalities"], f"Missed {expected_mod} for {bio!r}; got {resolved['modalities']}"
        if expected_ta:
            assert expected_ta in resolved["therapeutic_areas"], f"Missed {expected_ta} for {bio!r}; got {resolved['therapeutic_areas']}"


def test_unseen_university_names_resolve_sensibly_ru_and_en():
    """BUG-06C: Unseen Russian & English university names resolve cleanly to `academia_talent`
    with sensible scientific focus and zero crashes.
    """
    unseen_cases = [
        ("Университет Иннополис", "Исследователь", "Изучаю механизмы аутофагии и нейродегенерации.", "cns_neuro"),
        ("University of Oxford", "DPhil candidate", "Immunotherapy for solid tumors.", "oncology"),
        ("University of Cambridge", "", "Genomics and rare hereditary disease diagnostics.", "rare_orphan"),
        ("Massachusetts Institute of Technology", "Research Fellow", "Engineered chimeric T-cell lymphoma therapeutics.", None),
        ("Karolinska Institutet", "Scientist", "Translational neuroscience and neurodegeneration.", "cns_neuro"),
    ]
    for company, position, bio, expected_ta in unseen_cases:
        r = engine.resolve_profile(
            {"id": "u_uni", "name": "Academic Researcher", "company": company, "position": position, "bio": bio},
            {"skip_onboarding": True},
        )
        assert r["persona"] == "academia_talent", (
            f"Unseen university {company!r} misclassified as {r['persona']!r} instead of 'academia_talent'"
        )
        if expected_ta:
            assert expected_ta in r["therapeutic_areas"], (
                f"Unseen university {company!r} missed expected TA {expected_ta!r}; got {r['therapeutic_areas']}"
            )


# ===========================================================================
# PART 5: BANNED_CREEPY_PHRASES Never Leak AND Never Crash with HTTP 500!
# ===========================================================================

def test_no_creepy_phrases_leak_after_dwell_views_and_ordinary_names_do_not_crash_500(client):
    """BUG-02 (CRITICAL):
    1. After heavy `view` dwell_ms feedback, XAI badges & icebreakers MUST NEVER contain any
       phrase in `BANNED_CREEPY_PHRASES`.
    2. When a user's `company`/`name` or a shared session's `title` happens to contain a
       substring from `BANNED_CREEPY_PHRASES` (e.g. 'секунд', 'таймер', 'наблюдали', 'dwell'),
       `build_xai_explanation`, `generate_icebreakers`, `GET /api/v1/recsys/people`, and
       `GET /api/v1/recsys/icebreakers/{id}` MUST NOT crash with AssertionError / HTTP 500,
       AND MUST STILL emit zero banned phrases!
    """
    ah = _admin_headers(client)
    u_startup, h_startup = _create_user(
        client, ah, name="Ксения Стартап", company="Альфа Терапьютикс", position="CEO",
        bio="Разрабатываем доклинический ADC в онкологии, привлекаем seed.",
    )
    u_vc, h_vc = _create_user(
        client, ah, name="Виктор Инвестор", company="Секунда Венчурс", position="Управляющий партнёр",
        bio="Инвестирую seed в доклинические ADC в онкологии.",
    )

    # Record high dwell_ms views -> must stay completely silent in XAI/icebreakers
    for _ in range(3):
        fb = client.post(
            "/api/v1/recsys/feedback",
            headers=h_startup,
            json={"target_id": u_vc["id"], "action": "view", "dwell_ms": 12_500},
        )
        assert fb.status_code == 200, f"Feedback crashed with 500 on company containing 'секунд': {fb.status_code} {fb.text}"

    # Create a shared session whose title contains 'секунд' & 'dwell'
    sess_id = "s-bug-hunt-creepy-title"
    sess_payload = {
        "id": sess_id,
        "title": "Питч-сессия: биотех за 60 секунд и dwell-time фармакология",
        "description": "Короткие питчи онкологических ADC стартапов",
        "date": "2027-05-20",
        "start_time": "10:00",
        "end_time": "11:00",
        "room": "Зал 1",
        "track_id": "biotech",
        "kind": "session",
        "label": "PUBLISHED",
    }
    with sbs_main.db() as conn:
        conn.execute(
            "INSERT OR REPLACE INTO content(kind,id,data) VALUES('sessions',?,?)",
            (sess_id, json.dumps(sess_payload, ensure_ascii=False)),
        )
    fav_body = {"items": [{"kind": "sessions", "item_id": sess_id}]}
    assert client.put("/api/v1/favorites", headers=h_startup, json=fav_body).status_code == 200
    assert client.put("/api/v1/favorites", headers=h_vc, json=fav_body).status_code == 200

    # Both /recsys/people and /recsys/icebreakers MUST return 200 (NEVER 500 AssertionError!)
    r_people = client.get("/api/v1/recsys/people?limit=3", headers=h_startup)
    assert r_people.status_code == 200, f"/recsys/people crashed with {r_people.status_code}: {r_people.text}"
    body = r_people.json()
    assert body["count"] >= 1

    r_ice = client.get(f"/api/v1/recsys/icebreakers/{u_vc['id']}", headers=h_startup)
    assert r_ice.status_code == 200, f"/recsys/icebreakers crashed with {r_ice.status_code}: {r_ice.text}"
    ice = r_ice.json()

    # Verify ZERO BANNED_CREEPY_PHRASES leak into ANY explanation or icebreaker string
    all_texts: list[str] = []
    for card in body["items"]:
        all_texts.extend(card.get("xai_badges") or [])
        all_texts.extend((card.get("icebreakers") or {}).get("shared_facts") or [])
        all_texts.extend(((card.get("icebreakers") or {}).get("drafts") or {}).values())
    all_texts.extend(ice.get("shared_facts") or [])
    all_texts.extend((ice.get("drafts") or {}).values())

    assert len(all_texts) > 0
    for txt in all_texts:
        low = txt.casefold()
        for banned in engine.BANNED_CREEPY_PHRASES:
            assert banned not in low, f"Banned creepy phrase {banned!r} leaked into output: {txt!r}"
