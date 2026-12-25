"""Regression test suite for Audit Package B (Backend Routers, RecSys & Embed Worker).

Covers:
  - P0-08: embed_worker never holds SQLite write-lock during inference & skips deleted/inactive users
  - P0-09: full canonicalization of MicroOnboardingScreen & client persona/intent/stage/modality/TA IDs
  - P0-10: strict vector-space separation by model_version across scoring, upsert & SBSV vector-pack
  - P1-15: viewer/admin cookie access via /admin/partners-api and /admin/partners-api/{id}
  - P1-16: editing poll option text with {id, text} preserves option ID and all existing votes
  - P1-17: /admin/polls-api audit logging & unified require_admin (no Bearer on /admin/*)
  - P1-18: admin moderation endpoints for mobile session_qa (list, answer/hide, delete, RBAC, audit)
  - P1-19: embed_worker daemon mode loads embedder once and reuses across cycles
  - P1-20: web server never loads 118MB ONNX by default and reuses stored non-fallback vectors
  - P1-21: partners table as single source of truth & synced CANONICAL_BOOTHS (0 OCR typos / GMP)
  - P1-22: explicit_fields metadata & skip_onboarding does not promote echoed defaults / inflate progress
  - P1-23: scrutability_tag localized string returned alongside scrutable_tags objects
  - P1-34: strict SBSV v1 wire contract & headers
  - P1-36: public guest read-only access to GET /api/v1/partners & /api/v1/partners/{id}
  - P2-07: fresh-DB _ensure_tables commits seed transaction before BEGIN IMMEDIATE
  - P2-08: tokenized prefix matching & scoring in partners_router.resolve_topic_specialty
  - P2-09: 15-min slot grid, 1:1 meetings overlap, my-bookings/cancel API & RecSys modality aliases
  - P2-10: qr_router commits reconcile_meeting_statuses before raising 409 + checkin-status API
  - P2-11: StaticModel2VecEmbedder unified tokenization, honest fallback-v1 tagging & E5 prefixes
  - P2-12: wrong_role_stage/not_my_topic sync to hidden_recommendations & no per-call DDL executescript
  - P2-13: opt-in include_icebreakers=false default on GET /api/v1/recsys/people
  - P2-14: zero .example URLs in SEED_PARTNERS & zero GMP/in/out-licensing in SEED_POLLS
  - P3-02: dead lightgbm import removed; qr_router fail-closed in prod + SBS_QR_SECRET_PREV rotation
"""
from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import secrets
import sqlite3
import struct
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import embed_worker  # noqa: E402
import partners_router  # noqa: E402
import polls_router  # noqa: E402
import qr_router  # noqa: E402
import recsys_engine as engine  # noqa: E402
import recsys_router  # noqa: E402


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _load_fresh_main(monkeypatch: pytest.MonkeyPatch, tmp_path: Path, db_name: str):
    monkeypatch.setenv("DATABASE_PATH", str(tmp_path / db_name))
    monkeypatch.setenv("ADMIN_CODE", "pkg-b-admin-secret-code-12345678")
    monkeypatch.setenv("ADMIN_VIEWER_CODE", "pkg-b-viewer-secret-code-1234567")
    monkeypatch.setenv("SBS_QR_SECRET", "pkg-b-qr-secret-key-1234567890ab")
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setenv("SBS_TESTING", "1")
    monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)
    monkeypatch.setenv("SBS_ENV", "local-demo")

    spec = importlib.util.spec_from_file_location(f"sbs_pkg_b_{db_name.replace('.', '_')}", BACKEND_DIR / "main.py")
    assert spec is not None and spec.loader is not None
    app_main = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(app_main)
    monkeypatch.setattr(polls_router, "_db_fn", app_main.db)
    monkeypatch.setattr(partners_router, "_db_fn", app_main.db)
    monkeypatch.setattr(qr_router, "_db_fn", app_main.db)
    monkeypatch.setattr(recsys_router, "_db_fn", app_main.db)
    return app_main


def _admin_login(client: TestClient, code: str = "pkg-b-admin-secret-code-12345678") -> dict[str, str]:
    r = client.post("/admin/login", json={"code": code})
    assert r.status_code == 200, r.text
    csrf = r.json().get("csrf") or r.json().get("csrf_token") or ""
    return {"X-CSRF-Token": csrf}


def _create_attendee(
    client: TestClient,
    admin_hdrs: dict[str, str],
    *,
    name: str,
    company: str = "",
    position: str = "",
    bio: str = "",
    category: str = "",
) -> tuple[dict[str, Any], dict[str, str]]:
    r = client.post(
        "/admin/api/participants",
        headers=admin_hdrs,
        json={"name": name, "role": "attendee", "company": company, "position": position, "bio": bio},
    )
    assert r.status_code == 201, r.text
    body = r.json()
    login = client.post("/api/v1/auth/login", json={"code": body["code"]})
    assert login.status_code == 200, login.text
    hdrs = {"Authorization": f"Bearer {login.json()['access_token']}"}
    if category:
        assert client.patch("/api/v1/me/profile", headers=hdrs, json={"category": category}).status_code == 200
    return body["profile"], hdrs


# ---------------------------------------------------------------------------
# P0-08: embed_worker NEVER holds SQLite write-lock during inference
# ---------------------------------------------------------------------------

def test_p0_08_embed_worker_releases_sqlite_lock_during_inference_and_skips_deleted(tmp_path):
    db_path = tmp_path / "p0_08_worker.sqlite3"
    with sqlite3.connect(str(db_path)) as conn:
        conn.executescript(
            """
            CREATE TABLE people (
                id TEXT PRIMARY KEY, name TEXT, role TEXT, bio TEXT, company TEXT,
                position TEXT, category TEXT, interests TEXT, active INTEGER DEFAULT 1, deleted INTEGER DEFAULT 0
            );
            CREATE TABLE content (kind TEXT, id TEXT, data TEXT, PRIMARY KEY (kind, id));
            """
        )
        for i in range(10):
            conn.execute(
                "INSERT INTO people(id,name,role,bio,company,position,category,interests,active,deleted) "
                "VALUES(?,?,?,?,?,?,?,?,1,0)",
                (f"p_{i}", f"User {i}", "attendee", f"Preclinical oncology ADC project {i}", f"Bio {i}", "CEO", "", "[]"),
            )

    lock_checks: list[bool] = []

    class ConcurrentCheckEmbedder(embed_worker.BaseEmbedder):
        model_version = "mock-onnx-v1"
        backend_name = "mock_onnx"

        def encode_batch(self, texts, *, prefixes=None, extra_tags_list=None):
            # During EVERY batch inference (even batch 2+ after prior batch upserts!),
            # another SQLite connection MUST be able to acquire BEGIN IMMEDIATE with timeout=0.05s!
            other = sqlite3.connect(str(db_path), timeout=0.05)
            try:
                other.execute("BEGIN IMMEDIATE")
                # On batch 1, delete p_9 while inference is in-flight to verify active=1 AND deleted=0 guard
                if len(lock_checks) == 0:
                    other.execute("UPDATE people SET deleted=1 WHERE id='p_9'")
                other.commit()
                lock_checks.append(True)
            finally:
                other.close()
            return super().encode_batch(texts, prefixes=prefixes, extra_tags_list=extra_tags_list)

    stats = embed_worker.run_once(
        db_path=db_path,
        batch_size=3,
        force=True,
        embedder=ConcurrentCheckEmbedder(),
    )
    assert len(lock_checks) >= 4, "Expected multiple batches with concurrent BEGIN IMMEDIATE checks"
    assert all(lock_checks)
    assert stats["updated"] > 0

    with sqlite3.connect(str(db_path)) as conn:
        dead_rows = conn.execute(
            "SELECT * FROM entity_vectors WHERE entity_id='p_9' AND entity_type IN ('person_seek','person_offer')"
        ).fetchall()
        alive_rows = conn.execute(
            "SELECT * FROM entity_vectors WHERE entity_id='p_0' AND entity_type IN ('person_seek','person_offer')"
        ).fetchall()
    assert dead_rows == [], "Deleted user during inference must NOT be upserted into entity_vectors"
    assert len(alive_rows) == 2


# ---------------------------------------------------------------------------
# P0-09: Canonicalize ALL MicroOnboardingScreen & client IDs
# ---------------------------------------------------------------------------

def test_p0_09_micro_onboarding_client_ids_canonicalized_end_to_end(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p0_09.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u_startup, h_startup = _create_attendee(
            client, ah, name="Стартап Алиса", company="ОнкоБиоСтарт", position="CEO",
            bio="Разрабатываем инновационные конъюгаты для терапии солидных опухолей.",
        )
        u_vc, h_vc = _create_attendee(
            client, ah, name="Инвестор Борис", company="МедВенчур Капитал", position="Партнёр",
            bio="Инвестируем в ранние биотех-проекты.",
        )
        u_student, h_student = _create_attendee(
            client, ah, name="Студентка Вера", company="Университет Сириус", position="Аспирант",
            bio="Исследую CAR-T и антитела.",
        )
        u_pharma_hiring, h_pharma_hiring = _create_attendee(
            client, ah, name="Фарма Найм", company="БиоФарм Плюс", position="BD Director",
            bio="Ищем партнёров и таланты в команду R&D.",
        )
        u_cro, h_cro = _create_attendee(
            client, ah, name="Сервис CRO", company="БиоЛаб Сервис", position="Руководитель проектов",
            bio="Оказываем услуги доклиники и контрактного производства.",
        )

        # 1. Exact MicroOnboardingScreen payload: Startup (seek_investment, biologics_adc)
        r_st = client.put(
            "/api/v1/recsys/profile",
            headers=h_startup,
            json={
                "persona": "biotech_startup",
                "seeking_intents": ["seek_investment", "seek_cro_cdmo"],
                "offering_intents": [],
                "dev_stages": ["preclinical_ind"],
                "modalities": ["biologics_adc", "gmp_cdmo"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_st.status_code == 200, r_st.text
        st_prof = r_st.json()
        assert "fundraising" in st_prof["seeking_intents"]
        assert "outsource_cro_cdmo" in st_prof["seeking_intents"]
        assert "biologics_mab_adc" in st_prof["modalities"]
        assert "gmp_cdmo_analytical" in st_prof["modalities"]

        # 2. Exact MicroOnboardingScreen payload: Investor (provide_investment_early, biologics_adc)
        r_vc = client.put(
            "/api/v1/recsys/profile",
            headers=h_vc,
            json={
                "persona": "investor_vc",
                "seeking_intents": ["co_development"],
                "offering_intents": ["provide_investment_early"],
                "dev_stages": ["preclinical_ind"],
                "modalities": ["biologics_adc"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_vc.status_code == 200, r_vc.text
        vc_prof = r_vc.json()
        assert "deal_flow" in vc_prof["seeking_intents"]
        assert "deal_flow" in vc_prof["offering_intents"]
        assert "biologics_mab_adc" in vc_prof["modalities"]

        # 3. Exact MicroOnboardingScreen payload: Academia (academia_talent, seek_job_internship, student_phd, cell_gene)
        r_ac = client.put(
            "/api/v1/recsys/profile",
            headers=h_student,
            json={
                "persona": "academia_talent",
                "seeking_intents": ["seek_job_internship"],
                "offering_intents": ["mentorship"],
                "dev_stages": ["student_phd"],
                "modalities": ["cell_gene", "biologics_adc"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_ac.status_code == 200, r_ac.text
        ac_prof = r_ac.json()
        assert ac_prof["persona"] == "academia_talent"
        assert ac_prof["dev_stages"] == ["discovery"]
        assert "job_mentorship" in ac_prof["seeking_intents"]
        assert "mentorship_offer" not in ac_prof["offering_intents"]
        assert "cell_gene_therapy" in ac_prof["modalities"]

        # Legacy persisted aliases (e.g. academia_career, phase_3_commercial) also canonicalize inside engine.resolve_profile
        legacy_resolved = engine.resolve_profile(
            {"id": "u_leg", "name": "Legacy", "company": "Inst", "position": "PI", "bio": ""},
            {"persona": "academia_career", "dev_stages": ["phase_3_commercial"], "modalities": ["biologics_adc"]},
        )
        assert legacy_resolved["persona"] == "academia_talent"
        assert legacy_resolved["dev_stages"] == ["phase_3_gmp"]
        assert legacy_resolved["modalities"] == ["biologics_mab_adc"]

        # 4. Pharma BD sending `hiring` in seeking_intents (as AppState.kt does) -> canonicalized to offering_intents too!
        r_ph = client.put(
            "/api/v1/recsys/profile",
            headers=h_pharma_hiring,
            json={
                "persona": "pharma_bd",
                "seeking_intents": ["in_licensing", "hiring"],
                "offering_intents": [],
                "dev_stages": ["preclinical_ind"],
                "modalities": ["cell_gene", "biologics_adc"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_ph.status_code == 200, r_ph.text
        assert "hiring" in r_ph.json()["offering_intents"]

        # 5. CRO sending offer_cro_preclinical + offer_cdmo_gmp + rna_lnp + diagnostics_ai
        r_cro = client.put(
            "/api/v1/recsys/profile",
            headers=h_cro,
            json={
                "persona": "cro_cdmo",
                "seeking_intents": ["offer_cro_preclinical"],
                "offering_intents": ["offer_cdmo_gmp", "offer_cro_cdmo"],
                "dev_stages": ["preclinical_ind"],
                "modalities": ["gmp_cdmo", "rna_lnp", "diagnostics_ai"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_cro.status_code == 200, r_cro.text
        cro_prof = r_cro.json()
        assert "contract_services" in cro_prof["seeking_intents"]
        assert "contract_services" in cro_prof["offering_intents"]
        assert set(cro_prof["modalities"]) == {"gmp_cdmo_analytical", "rna_mrna_lnp", "diagnostics_ai_bio"}

        # Verify Startup <-> Investor match is strong, NOT vetoed, and XAI/scrutable_tags have ZERO raw slugs!
        recs_st = client.get("/api/v1/recsys/people?limit=5", headers=h_startup).json()
        by_id = {it["id"]: it for it in recs_st["items"]}
        assert u_vc["id"] in by_id, f"Startup <-> VC failed to match after canonicalization! got {list(by_id)}"
        vc_card = by_id[u_vc["id"]]
        assert vc_card["axis1_score"] >= 0.80
        assert vc_card["p_vu"] >= 0.45
        # No raw 'biologics_adc' slug in XAI or scrutable_tags or scrutability_tag (P0-09 + P1-23)
        all_labels = vc_card["xai_badges"] + [t["label"] for t in vc_card["scrutable_tags"]] + [vc_card["scrutability_tag"]]
        assert all("biologics_adc" not in lbl for lbl in all_labels)
        assert any("Антитела, ADC" in lbl for lbl in all_labels)
        # Startup <-> CRO also matches!
        assert u_cro["id"] in by_id

        # Verify Student (`seek_job_internship`) is HARD GATED from VC (`provide_investment_early`),
        # while matching Pharma BD (`hiring`)!
        recs_ac = client.get("/api/v1/recsys/people?limit=5&tau=0.0", headers=h_student).json()
        ac_ids = {it["id"] for it in recs_ac["items"]}
        assert u_vc["id"] not in ac_ids, "seek_job_internship bypassed Hard Gate 1 against VC!"
        assert u_pharma_hiring["id"] in ac_ids, "Pharma with hiring in seeking_intents failed to match job_mentorship!"


# ---------------------------------------------------------------------------
# P0-10: Strict vector-space separation (`model_version`)
# ---------------------------------------------------------------------------

def test_p0_10_strict_vector_space_separation_scoring_upsert_and_sbsv(monkeypatch, tmp_path):
    # 1. Unit check: compute_biotech_compatibility MUST NOT dot fallback-v1 with onnx-int8
    u_a = {
        "id": "ua", "name": "Startup A", "company": "Alpha", "persona": "biotech_startup",
        "seeking_intents": ["fundraising"], "offering_intents": ["out_licensing"],
        "dev_stages": ["preclinical_ind"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    u_b = {
        "id": "ub", "name": "VC B", "company": "Beta VC", "persona": "investor_vc",
        "seeking_intents": ["deal_flow"], "offering_intents": ["deal_flow"],
        "dev_stages": ["preclinical_ind"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    # Craft anti-correlated orthogonal vectors in different model_versions: if dotted together, raw dot = -1.0 -> sem = 0.0!
    v_pos, s_pos = engine.quantize_int8([1.0] + [0.0] * 127)
    v_neg, s_neg = engine.quantize_int8([-1.0] + [0.0] * 127)
    mixed_vecs = {
        ("person_seek", "ua"): (v_pos, s_pos, "fallback-v1"),
        ("person_offer", "ua"): (v_pos, s_pos, "fallback-v1"),
        ("person_seek", "ub"): (v_neg, s_neg, "onnx-int8-deadbeef"),
        ("person_offer", "ub"): (v_neg, s_neg, "onnx-int8-deadbeef"),
    }
    comp_mixed = engine.compute_biotech_compatibility(u_a, u_b, vectors=mixed_vecs)
    comp_clean = engine.compute_biotech_compatibility(u_a, u_b, vectors=None)
    assert comp_mixed["semantic_uv"] == pytest.approx(comp_clean["semantic_uv"], abs=1e-4)
    assert comp_mixed["semantic_vu"] == pytest.approx(comp_clean["semantic_vu"], abs=1e-4)
    assert comp_mixed["semantic_uv"] > 0.3

    # Same-space vectors ARE used via dot_int8
    same_space_vecs = {
        ("person_seek", "ua"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_offer", "ua"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_seek", "ub"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_offer", "ub"): (v_pos, s_pos, "onnx-int8-deadbeef"),
    }
    comp_same = engine.compute_biotech_compatibility(u_a, u_b, vectors=same_space_vecs)
    assert comp_same["semantic_uv"] >= 0.98

    # 2. Sessions / Partners / News: never dot fallback-v1 user_vec against onnx-int8 entity vector
    sess = [{"id": "s1", "title": "Онкология и антитела ADC", "description": "Доклиника ADC", "date": "2027-05-20", "start_time": "10:00", "end_time": "11:00", "kind": "session"}]
    # Entity has onnx-int8 with v_neg, viewer has NO onnx-int8 -> must fall back cleanly, NOT dot fallback vs onnx
    res_s_mismatch = engine.recommend_sessions(u_a, sess, vectors={("session", "s1"): (v_neg, s_neg, "onnx-int8-abc")})
    res_s_clean = engine.recommend_sessions(u_a, sess, vectors=None)
    assert res_s_mismatch["items"][0]["score"] == pytest.approx(res_s_clean["items"][0]["score"], abs=1e-4)

    # When BOTH viewer and session share onnx-int8-abc (with v_pos), dot_int8 = 1.0 boosts score
    res_s_match = engine.recommend_sessions(
        u_a, sess,
        vectors={
            ("person_seek", "ua"): (v_pos, s_pos, "onnx-int8-abc"),
            ("session", "s1"): (v_pos, s_pos, "onnx-int8-abc"),
        },
    )
    assert res_s_match["items"][0]["score"] >= res_s_clean["items"][0]["score"]

    # 3. PUT /api/v1/recsys/profile MUST NOT overwrite ONNX vectors with fallback-v1,
    #    and GET /api/v1/recsys/vector-pack MUST serve a single consistent model_version!
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p0_10_api.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="ONNX User 1", company="Alpha", position="CEO", bio="Oncology ADC")
        u2, _ = _create_attendee(client, ah, name="Fallback User 2", company="Beta", position="Partner", bio="Oncology VC")

        now_iso = datetime.now(timezone.utc).isoformat()
        with app_main.db() as conn:
            recsys_router._ensure_tables(conn)
            for et in ("person_seek", "person_offer"):
                conn.execute(
                    "INSERT OR REPLACE INTO entity_vectors(entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
                    "VALUES(?,?,?,?,?,?,?,?)",
                    (et, u1["id"], "onnx-int8-1234567890", 128, s_pos, v_pos, "oldhash", now_iso),
                )
                conn.execute(
                    "INSERT OR REPLACE INTO entity_vectors(entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
                    "VALUES(?,?,?,?,?,?,?,?)",
                    (et, u2["id"], "fallback-v1", 128, s_neg, v_neg, "fbhash", now_iso),
                )

        # Updating profile MUST preserve u1's onnx-int8 model_version (NOT clobber with fallback-v1)
        assert client.put(
            "/api/v1/recsys/profile",
            headers=h1,
            json={"persona": "biotech_startup", "modalities": ["biologics_mab_adc"]},
        ).status_code == 200
        with app_main.db() as conn:
            mvs = {
                r["model_version"]
                for r in conn.execute("SELECT model_version FROM entity_vectors WHERE entity_id=?", (u1["id"],)).fetchall()
            }
        assert mvs == {"onnx-int8-1234567890"}

        # Vector pack for u1 MUST emit ONLY onnx-int8-1234567890 records (u2's fallback-v1 MUST NOT be mixed in!)
        vp = client.get("/api/v1/recsys/vector-pack", headers=h1)
        assert vp.status_code == 200
        assert vp.headers.get("x-sbsv-model-version") == "onnx-int8-1234567890"
        assert vp.headers.get("x-sbsv-format") == "compact-12b-u8id-1based"
        parsed = engine.parse_sbsv_pack(vp.content)
        eids = {r["entity_id"] for r in parsed["records"]}
        assert u1["id"] in eids
        assert u2["id"] not in eids, "Mixed fallback-v1 vector into an onnx-int8 SBSV pack!"


# ---------------------------------------------------------------------------
# P1-15 & P1-36: Admin/Viewer cookie routes & Guest read-only /api/v1/partners
# ---------------------------------------------------------------------------

def test_p1_15_and_p1_36_partners_admin_viewer_cookie_and_guest_access(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_15_36.sqlite3")
    with TestClient(app_main.app) as client:
        # Unauthenticated /admin/partners-api -> 401
        assert client.get("/admin/partners-api").status_code == 401
        assert client.get("/admin/partners-api/partner-booth-18").status_code == 401

        # P1-36: Guest read-only GET /api/v1/partners & /{id} -> 200 with 23 booths
        g_list = client.get("/api/v1/partners")
        assert g_list.status_code == 200
        assert g_list.json()["total"] == 23
        assert all(p["bookmarked"] is False for p in g_list.json()["partners"])

        g_detail = client.get("/api/v1/partners/partner-booth-18")
        assert g_detail.status_code == 200
        assert g_detail.json()["name"] == "АстраЗенека"
        assert g_detail.json()["my_bookings"] == []
        assert g_detail.json()["rep_loads"] == {}

        # Invalid Bearer token still rejected with 401!
        assert client.get("/api/v1/partners", headers={"Authorization": "Bearer invalid-tok"}).status_code == 401
        # Mutations still require auth!
        assert client.post("/api/v1/partners/partner-booth-18/bookmark").status_code == 401

        # P1-15: Viewer cookie can read /admin/partners-api & /admin/partners-api/{id} AND /api/v1/partners
        viewer_client = TestClient(app_main.app)
        _admin_login(viewer_client, code="pkg-b-viewer-secret-code-1234567")
        vr = viewer_client.get("/admin/partners-api")
        assert vr.status_code == 200
        assert vr.headers.get("cache-control") == "no-store"
        assert vr.json()["total"] == 23
        vd = viewer_client.get("/admin/partners-api/partner-booth-18")
        assert vd.status_code == 200 and vd.json()["booth_number"] == 18
        assert viewer_client.get("/api/v1/partners").status_code == 200


# ---------------------------------------------------------------------------
# P1-16, P1-17, P1-18: Polls option edit vote preservation, audit, RBAC & session_qa moderation
# ---------------------------------------------------------------------------

def test_p1_16_17_18_polls_preserve_votes_audit_parity_and_session_qa_moderation(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_16_17_18.sqlite3")
    with TestClient(app_main.app) as client:
        adm_hdrs = _admin_login(client)
        _, att_hdrs = _create_attendee(client, adm_hdrs, name="Голосующий Участник")

        # Create poll via /admin/polls-api
        cr = client.post(
            "/admin/polls-api",
            headers=adm_hdrs,
            json={"question": "Опрос на сохранение голосов?", "options": ["Исходный А", "Исходный Б"]},
        )
        assert cr.status_code == 201, cr.text
        poll = cr.json()
        poll_id = poll["id"]
        opt_a, opt_b = poll["options"][0]["id"], poll["options"][1]["id"]

        # Attendee votes for opt_a
        assert client.post(f"/api/v1/polls/{poll_id}/vote", headers=att_hdrs, json={"option_id": opt_a}).status_code == 200

        # P1-16: Edit option text passing {id, text} -> votes MUST be preserved!
        ed = client.put(
            f"/admin/polls-api/{poll_id}",
            headers=adm_hdrs,
            json={
                "options": [
                    {"id": opt_a, "text": "Исходный А (исправлена опечатка)"},
                    {"id": opt_b, "text": "Исходный Б"},
                ]
            },
        )
        assert ed.status_code == 200, ed.text
        edited = ed.json()
        assert edited["total_votes"] == 1
        by_id = {o["id"]: o for o in edited["options"]}
        assert opt_a in by_id
        assert by_id[opt_a]["text"] == "Исходный А (исправлена опечатка)"
        assert by_id[opt_a]["votes"] == 1

        # P1-17: /admin/polls-api MUST write immutable rows to admin_audit_log AND reject Bearer without cookie!
        with app_main.db() as conn:
            audit_actions = [
                r["action"]
                for r in conn.execute("SELECT action FROM admin_audit_log WHERE target_id=?", (poll_id,)).fetchall()
            ]
        assert "poll.create" in audit_actions
        assert "poll.update" in audit_actions

        adm_bearer_login = client.post("/api/v1/auth/login", json={"code": "pkg-b-admin-secret-code-12345678"})
        adm_bearer = {"Authorization": f"Bearer {adm_bearer_login.json()['access_token']}"}
        bare_client = TestClient(app_main.app)
        assert bare_client.post(
            "/admin/polls-api", headers=adm_bearer, json={"question": "Bearer на /admin?", "options": ["A", "B"]}
        ).status_code == 401
        assert bare_client.post(
            "/api/v1/admin/polls", headers=adm_bearer, json={"question": "Bearer на /api/v1/admin?", "options": ["A", "B"]}
        ).status_code == 201

        # P1-18: Mobile session_qa moderation in admin API
        boot = client.get("/api/v1/bootstrap", headers=att_hdrs).json()
        sid = boot["sessions"][0]["id"]
        qa = client.post(f"/api/v1/sessions/{sid}/qa", headers=att_hdrs, json={"text": "Когда клиника фазы II?"})
        assert qa.status_code == 201, qa.text
        qa_id = qa.json()["id"]

        # Admin sees question in /admin/session-qa-api
        adm_q = client.get("/admin/session-qa-api", params={"session_id": sid}, headers=adm_hdrs)
        assert adm_q.status_code == 200
        assert any(it["id"] == qa_id for it in adm_q.json()["items"])

        # Viewer can read, cannot moderate or delete
        v_client = TestClient(app_main.app)
        v_hdrs = _admin_login(v_client, code="pkg-b-viewer-secret-code-1234567")
        assert v_client.get("/admin/session-qa-api", headers=v_hdrs).status_code == 200
        assert v_client.patch(f"/admin/session-qa-api/{qa_id}", headers=v_hdrs, json={"status": "hidden"}).status_code == 403
        assert v_client.delete(f"/admin/session-qa-api/{qa_id}", headers=v_hdrs).status_code == 403

        # Admin answers question -> visible with answer & status='answered' to attendee
        ans = client.patch(
            f"/admin/session-qa-api/{qa_id}",
            headers=adm_hdrs,
            json={"answer": "Запуск во втором полугодии 2027."},
        )
        assert ans.status_code == 200
        assert ans.json()["status"] == "answered"
        assert ans.json()["answer"] == "Запуск во втором полугодии 2027."
        pub_qa = client.get(f"/api/v1/sessions/{sid}/qa", headers=att_hdrs).json()["items"]
        assert any(it["id"] == qa_id and it["answer"] == "Запуск во втором полугодии 2027." for it in pub_qa)

        # Admin hides question -> disappears from public list, still visible in admin list
        assert client.patch(f"/admin/session-qa-api/{qa_id}", headers=adm_hdrs, json={"status": "hidden"}).status_code == 200
        assert all(it["id"] != qa_id for it in client.get(f"/api/v1/sessions/{sid}/qa", headers=att_hdrs).json()["items"])
        assert any(it["id"] == qa_id and it["status"] == "hidden" for it in client.get("/admin/session-qa-api", headers=adm_hdrs).json()["items"])

        # Admin deletes question & verify audit log
        assert client.delete(f"/admin/session-qa-api/{qa_id}", headers=adm_hdrs).status_code == 200
        with app_main.db() as conn:
            qa_audit = [
                r["action"]
                for r in conn.execute("SELECT action FROM admin_audit_log WHERE target_id=?", (qa_id,)).fetchall()
            ]
        assert "session_qa.moderate" in qa_audit
        assert "session_qa.delete" in qa_audit


# ---------------------------------------------------------------------------
# P1-19 & P1-20: Daemon loads embedder once; web server never loads 118MB ONNX
# ---------------------------------------------------------------------------

def test_p1_19_and_p1_20_daemon_reuses_embedder_and_web_never_loads_onnx(monkeypatch, tmp_path):
    # P1-19: embed_worker daemon loads embedder ONCE across multiple cycles
    load_calls = 0
    orig_load = embed_worker.load_embedder

    def counting_load(mdir):
        nonlocal load_calls
        load_calls += 1
        return embed_worker.BaseEmbedder()

    cycle_count = 0
    orig_run_once = embed_worker.run_once

    def two_cycle_run_once(**kwargs):
        nonlocal cycle_count
        cycle_count += 1
        if cycle_count >= 2:
            embed_worker._running = False
        return {"backend": "fallback", "model_version": "fallback-v1", "total": 0, "updated": 0, "skipped": 0, "elapsed_ms": 0.1}

    monkeypatch.setattr(embed_worker, "load_embedder", counting_load)
    monkeypatch.setattr(embed_worker, "run_once", two_cycle_run_once)
    monkeypatch.setattr(embed_worker, "_running", True)
    monkeypatch.setattr(time, "sleep", lambda _: None)
    assert embed_worker.main(["--db", str(tmp_path / "d.sqlite3"), "--interval", "0.5"]) == 0
    assert cycle_count == 2
    assert load_calls == 1, f"Daemon reloaded embedder {load_calls} times instead of once!"
    monkeypatch.setattr(embed_worker, "load_embedder", orig_load)
    monkeypatch.setattr(embed_worker, "run_once", orig_run_once)

    # P1-20: Web process NEVER calls _load_onnx_semantic_encoder by default
    engine.clear_semantic_caches()
    monkeypatch.delenv("RECSYS_ALLOW_WEB_ONNX", raising=False)

    def forbidden_onnx(*_args, **_kwargs):
        raise AssertionError("118MB ONNX encoder must NOT be loaded in web server process by default!")

    monkeypatch.setattr(engine, "_load_onnx_semantic_encoder", forbidden_onnx)
    vec = engine.embed_text_128d("Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.")
    assert vec is not None and len(vec) == 128

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_20.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        _, h1 = _create_attendee(
            client, ah, name="Dr. Alex Kim", company="Harvard Medical School",
            position="Research Associate",
            bio="Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.",
        )
        assert client.get("/api/v1/recsys/people", headers=h1).status_code == 200
        assert client.get("/api/v1/recsys/vector-pack", headers=h1).status_code == 200


# ---------------------------------------------------------------------------
# P1-21, P1-22, P1-23, P2-12, P2-13, P2-14: Partners SoT, skip_onboarding, scrutability_tag, hides, icebreakers
# ---------------------------------------------------------------------------

def test_p1_21_22_23_and_p2_12_13_14_recsys_partners_polls_contracts(monkeypatch, tmp_path):
    # P1-21 & P2-14: Verify zero OCR typos / GMP remnants in CANONICAL_BOOTHS, zero .example URLs, clean SEED_POLLS
    bad_ocr = {"Епитопе", "Лакока", "Биолаф", "Биомикрик", "Алиантбио", "Гринвиск", "Фармасирвис", "Информ. партнер"}
    canonical_names = {b["name"] for b in engine.CANONICAL_BOOTHS}
    assert canonical_names.isdisjoint(bad_ocr)
    assert all("GMP" not in b["description"] and "GLP" not in b["description"] and "in-licensing" not in b["description"] for b in engine.CANONICAL_BOOTHS)
    assert all(".example" not in p["website"] for p in partners_router.SEED_PARTNERS)
    for poll in polls_router.SEED_POLLS:
        for _, opt_text in poll["options"]:
            assert "GMP" not in opt_text
            assert "in/out-licensing" not in opt_text

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_21_22_23.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(
            client, ah, name="Ольга Основатель", company="БиоСтарт", position="CEO",
            bio="Разрабатываем доклинические антитела ADC в онкологии, привлекаем seed-раунд.",
        )
        u2, _ = _create_attendee(
            client, ah, name="Иван Инвестор", company="Венчур Био", position="Управляющий партнёр",
            bio="Инвестирую seed в доклинические антитела ADC в онкологии.",
        )

        # P1-22: GET /recsys/profile exposes explicit_fields, and skip_onboarding with echoed defaults does NOT inflate progress!
        p_init = client.get("/api/v1/recsys/profile", headers=h1).json()
        assert p_init["auto_inferred"] is True
        assert all(v is False for v in p_init["explicit_fields"].values())
        init_pct = p_init["endowed_progress_pct"]

        p_skip = client.put(
            "/api/v1/recsys/profile",
            headers=h1,
            json={
                "persona": p_init["persona"],
                "seeking_intents": p_init["seeking_intents"],
                "offering_intents": p_init["offering_intents"],
                "dev_stages": p_init["dev_stages"],
                "modalities": p_init["modalities"],
                "therapeutic_areas": p_init["therapeutic_areas"],
                "skip_onboarding": True,
            },
        ).json()
        assert p_skip["skip_onboarding"] is True
        assert p_skip["auto_inferred"] is True
        assert p_skip["endowed_progress_pct"] == init_pct
        assert all(v is False for v in p_skip["explicit_fields"].values())

        # P1-23 & P2-13: scrutability_tag is a clean string (never raw JSON) and icebreakers default to None (opt-in)
        r_people = client.get("/api/v1/recsys/people?limit=3", headers=h1).json()
        assert r_people["count"] >= 1
        card = r_people["items"][0]
        assert isinstance(card["scrutability_tag"], str) and len(card["scrutability_tag"]) > 0
        assert not card["scrutability_tag"].startswith("{")
        assert card["icebreakers"] is None

        r_people_ice = client.get("/api/v1/recsys/people?limit=3&include_icebreakers=true", headers=h1).json()
        assert r_people_ice["items"][0]["icebreakers"] is not None
        assert set(r_people_ice["items"][0]["icebreakers"]["drafts"].keys()) == {"business", "brief", "scientific"}

        # P2-12: wrong_role_stage & not_my_topic hides sync to hidden_recommendations & can be restored!
        assert client.post(
            "/api/v1/recsys/feedback",
            headers=h1,
            json={"target_id": u2["id"], "action": "hide", "reason": "not_my_topic"},
        ).status_code == 200
        hidden_ids = {p["id"] for p in client.get("/api/v1/me/hidden-recommendations", headers=h1).json()["items"]}
        assert u2["id"] in hidden_ids
        assert client.delete(f"/api/v1/me/hidden-recommendations/{u2['id']}", headers=h1).status_code == 200
        restored_ids = {p["id"] for p in client.get("/api/v1/recsys/people?limit=5", headers=h1).json()["items"]}
        assert u2["id"] in restored_ids

        # P1-21: /api/v1/recsys/partners uses authoritative `partners` table (e.g. Eminence, booth 10)
        p_recs = client.get("/api/v1/recsys/partners?limit=25", headers=h1).json()
        names = {p["name"] for p in p_recs["items"]}
        assert "Eminence" in names
        assert "Епитопе" not in names


# ---------------------------------------------------------------------------
# P2-07: Fresh DB _ensure_tables does NOT crash BEGIN IMMEDIATE
# ---------------------------------------------------------------------------

def test_p2_07_fresh_db_ensure_tables_commits_before_begin_immediate(tmp_path, monkeypatch):
    monkeypatch.setenv("SBS_SECRET", "fresh-db-test-secret-key-123456789")
    db_path = tmp_path / "fresh_no_init.sqlite3"

    @contextmanager
    def fresh_db():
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

    tok = secrets.token_urlsafe(24)
    with fresh_db() as conn:
        conn.executescript(
            """
            CREATE TABLE people(id TEXT PRIMARY KEY, name TEXT, role TEXT, bio TEXT DEFAULT '', company TEXT DEFAULT '', position TEXT DEFAULT '', avatar_url TEXT DEFAULT '', active INTEGER DEFAULT 1, deleted INTEGER DEFAULT 0);
            CREATE TABLE tokens(hash TEXT PRIMARY KEY, person_id TEXT, expires REAL, kind TEXT, csrf TEXT);
            """
        )
        conn.execute("INSERT INTO people(id,name,role) VALUES('u1','User One','attendee')")
        conn.execute("INSERT INTO tokens(hash,person_id,expires,kind,csrf) VALUES(?,'u1',?,'api','')", (_sha256(tok), time.time() + 3600))

    # Deliberately DO NOT call init_tables()! First mutating request must seed & commit before BEGIN IMMEDIATE.
    monkeypatch.setattr(polls_router, "_db_fn", fresh_db)
    monkeypatch.setattr(partners_router, "_db_fn", fresh_db)
    monkeypatch.setattr(qr_router, "_db_fn", fresh_db)

    app = FastAPI()
    app.include_router(polls_router.router)
    app.include_router(partners_router.router)
    app.include_router(qr_router.router)
    hdrs = {"Authorization": f"Bearer {tok}"}
    with TestClient(app) as client:
        v = client.post("/api/v1/polls/poll-sbs2027-focus/vote", headers=hdrs, json={"option_id": "opt-focus-1"})
        assert v.status_code == 200, v.text
        bm = client.post("/api/v1/partners/partner-booth-9/bookmark", headers=hdrs)
        assert bm.status_code == 200, bm.text


# ---------------------------------------------------------------------------
# P2-08 & P2-09: Specialty routing, 15-min grid, 1:1 meeting overlap, my-bookings & cancel, modality aliases
# ---------------------------------------------------------------------------

def test_p2_08_and_p2_09_partners_routing_grid_overlap_cancel_and_modality_aliases(monkeypatch, tmp_path):
    # P2-08: Word-prefix matching eliminates false substring matches
    assert partners_router.resolve_topic_specialty("Наработка белка") == "R&D"
    assert partners_router.resolve_topic_specialty("Обработка данных") is None
    assert partners_router.resolve_topic_specialty("Отработка методики") == "R&D"
    assert partners_router.resolve_topic_specialty("Контрактное производство") == "GMP"
    assert partners_router.resolve_topic_specialty("internal assay review") == "R&D"
    assert partners_router.resolve_topic_specialty("Поиск работы и стажировка") == "HR"

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p2_09.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="Анна Бронь")
        u2, h2 = _create_attendee(client, ah, name="Борис Бронь")

        # P2-09: RecSys modality aliases filter partners cleanly
        r_adc = client.get("/api/v1/partners", params={"modality": "biologics_mab_adc"}, headers=h1)
        assert r_adc.status_code == 200 and r_adc.json()["total"] >= 10
        r_rna = client.get("/api/v1/partners", params={"modality": "rna_mrna_lnp"}, headers=h1)
        assert r_rna.status_code == 200 and r_rna.json()["total"] >= 5

        # Off-grid minute (:07) -> 422
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T10:07:00+03:00", "topic": "BD"},
        ).status_code == 422

        # Create 1:1 meeting at 2027-05-20T11:00..11:30 -> booth booking at 11:15 MUST return 409!
        assert client.post(
            "/api/v1/meetings",
            headers=h1,
            json={"person_id": u2["id"], "starts_at": "2027-05-20T11:00:00+03:00", "location": "Стол 1", "title": "1:1"},
        ).status_code == 201
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T11:15:00+03:00", "topic": "BD"},
        ).status_code == 409

        # Book valid 15-min slot at 12:00 -> list in my-bookings -> other user gets 403 on cancel -> owner cancels & frees slot
        b = client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T12:00:00+03:00", "topic": "BD"},
        )
        assert b.status_code == 201, b.text
        bid = b.json()["id"]

        my_b = client.get("/api/v1/partners/my-bookings", headers=h1)
        assert my_b.status_code == 200
        assert [x["id"] for x in my_b.json()["bookings"]] == [bid]

        assert client.delete(f"/api/v1/partners/bookings/{bid}", headers=h2).status_code == 403
        dl = client.delete(f"/api/v1/partners/bookings/{bid}", headers=h1)
        assert dl.status_code == 200 and dl.json()["status"] == "cancelled"
        assert client.get("/api/v1/partners/my-bookings", headers=h1).json()["total"] == 0

        # Re-booking same 12:00 slot now succeeds!
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T12:00:00+03:00", "topic": "BD"},
        ).status_code == 201


# ---------------------------------------------------------------------------
# P2-10, P2-11, P1-34, P3-02: QR reconcile commit + key rotation + fail-closed, M2V & E5, no lightgbm
# ---------------------------------------------------------------------------

def test_p2_10_p2_11_p1_34_p3_02_qr_rotation_reconcile_m2v_sbsv_and_cleanups(monkeypatch, tmp_path):
    # P3-02: Dead lightgbm import removed from recsys_engine
    assert not hasattr(engine, "lgb")

    # P3-02: Fail-closed QR signing in production against missing / dev / short secret
    monkeypatch.delenv("SBS_TESTING", raising=False)
    monkeypatch.setenv("SBS_ENV", "production")
    monkeypatch.delenv("SBS_QR_SECRET", raising=False)
    monkeypatch.delenv("SBS_SECRET", raising=False)
    monkeypatch.delenv("ADMIN_CODE", raising=False)
    monkeypatch.delenv("SBS_QR_SECRET_PREV", raising=False)
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_1")

    monkeypatch.setenv("SBS_QR_SECRET", "sbs-2027-dev-secret")
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_1")

    monkeypatch.setenv("SBS_QR_SECRET", "too-short")
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_1")

    # P3-02: Key rotation via SBS_QR_SECRET_PREV
    monkeypatch.setenv("SBS_QR_SECRET", "prod-secret-v1-0123456789abcdef")
    tok_v1, _, _ = qr_router.sign_qr_token("u_rotate")
    monkeypatch.setenv("SBS_QR_SECRET", "prod-secret-v2-fedcba9876543210")
    monkeypatch.setenv("SBS_QR_SECRET_PREV", "prod-secret-v1-0123456789abcdef")
    tok_v2, _, _ = qr_router.sign_qr_token("u_rotate")
    assert qr_router.verify_qr_token(tok_v1)["uid"] == "u_rotate"
    assert qr_router.verify_qr_token(tok_v2)["uid"] == "u_rotate"
    monkeypatch.delenv("SBS_QR_SECRET_PREV", raising=False)
    with pytest.raises(Exception) as exc_info:
        qr_router.verify_qr_token(tok_v1)
    assert getattr(exc_info.value, "status_code", None) == 403

    # P2-10: meeting_checkin commits reconcile_meeting_statuses even when returning 409
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p2_10.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="QR User 1")
        u2, h2 = _create_attendee(client, ah, name="QR User 2")
        # Insert an expired (>24h old) pending meeting so reconcile_meeting_statuses transitions it to 'expired'
        old_created = "2020-01-01T00:00:00+00:00"
        with app_main.db() as conn:
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,created_at) "
                "VALUES('m_stale', ?, ?, '2027-05-20T10:00:00+03:00', 'Стол 1', 'Stale', 'pending', ?)",
                (u1["id"], u2["id"], old_created),
            )
        u2_tok = client.get("/api/v1/qr/my-badge", headers=h2).json()["token"]
        r_409 = client.post(
            "/api/v1/qr/scan",
            headers=h1,
            json={"token": u2_tok, "context": "meeting_checkin", "meeting_id": "m_stale"},
        )
        assert r_409.status_code == 409
        with app_main.db() as conn:
            st = conn.execute("SELECT status FROM meetings WHERE id='m_stale'").fetchone()["status"]
        assert st == "expired", f"reconcile_meeting_statuses was rolled back on 409! status={st!r}"

        # Check-in status endpoint works for accepted checked-in meeting
        with app_main.db() as conn:
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,created_at) "
                "VALUES('m_ok', ?, ?, '2027-05-20T14:00:00+03:00', 'Стол 2', 'Accepted', 'accepted', ?)",
                (u1["id"], u2["id"], datetime.now(timezone.utc).isoformat()),
            )
        assert client.post(
            "/api/v1/qr/scan",
            headers=h1,
            json={"token": u2_tok, "context": "meeting_checkin", "meeting_id": "m_ok"},
        ).status_code == 200
        cs = client.get("/api/v1/qr/meetings/m_ok/checkin-status", headers=h1)
        assert cs.status_code == 200
        assert cs.json()["checked_in"] is True
        assert cs.json()["auto_release_prevented"] is True

    # P2-11: StaticModel2VecEmbedder unified punctuation-free tokenization & honest fallback-v1 tagging + E5 prefixes
    assert embed_worker._format_e5_input("query persona:startup", prefix="seek") == "query: persona:startup"
    assert embed_worker._format_e5_input("passage persona:vc", prefix="offer") == "passage: persona:vc"
    assert embed_worker._format_e5_input("онкология ADC", prefix="seek") == "query: онкология ADC"
    assert embed_worker._format_e5_input("онкология ADC", prefix="session") == "passage: онкология ADC"

    m2v_path = tmp_path / "mini_m2v.bin"
    vf = engine.encode_text_128d("oncology")
    vb, sc = engine.quantize_int8(vf)
    tok_b = "онкология".encode("utf-8")
    m2v_path.write_bytes(
        struct.pack("<4sHI", b"M2V1", 128, 1)
        + struct.pack("<H", len(tok_b))
        + tok_b
        + struct.pack("<f", sc)
        + vb
    )
    m2v = embed_worker.StaticModel2VecEmbedder(m2v_path)
    pairs = m2v.encode_batch_with_versions(["Онкология, (ADC)!", "completely unknown unmatched words"])
    assert pairs[0][1] == m2v.model_version, "Punctuated token missed M2V vocabulary!"
    assert pairs[1][1] == engine.FALLBACK_MODEL_VERSION, "0-hit fallback vector must NOT be tagged as m2v-int8!"

    # P1-34: parse_sbsv_pack rejects trailing bytes & non-finite scale
    valid_pack = engine.build_sbsv_pack([{"entity_type": "partner", "entity_id": "partner-booth-9", "scale": sc, "vec_int8": vb}])
    assert engine.parse_sbsv_pack(valid_pack)["records"][0]["entity_type_code"] == 4
    with pytest.raises(ValueError):
        engine.parse_sbsv_pack(valid_pack + b"\x00")
