"""Regression test suite for Audit Package B1 (M1-RECSYS-EMBED).

Covers all M1 RecSys & Embed Worker findings:
  - P0-08: embed_worker releases SQLite write-lock during multi-batch inference,
           skips deleted/deactivated profiles, and skips stale mid-inference updates
  - P0-09: canonicalization of MicroOnboardingScreen modality/intent/stage aliases,
           TA-in-modalities partitioning, Startup<->VC match without veto, Hard Gate 1
           on seek_job_internship, hiring dual-direction routing, zero raw slugs in XAI
  - P0-10: strict vector-space separation by model_version across people/sessions/
           partners/news scoring, _upsert_person_fallback_vectors, and SBSV vector-pack
  - P1-19: embed_worker daemon loads embedder once across cycles & ONNX header hash
           reads only 64 KiB instead of entire 118 MB model file
  - P1-20: web server never synchronously loads 118 MB ONNX on /people, /profile,
           /icebreakers, or /vector-pack and reuses stored non-fallback vectors
  - P1-21: CANONICAL_BOOTHS synced 1:1 with authoritative partners (23 booths 9-31,
           zero OCR typos, zero GMP/GLP remnants) & DB partners take precedence
  - P1-22: skip_onboarding=True with echoed defaults never inflates endowed_progress_pct
           or flips auto_inferred; explicit_fields accurate; TA-in-modalities no double-count
  - P1-23: scrutability_tag returns localized Russian label string (never raw JSON)
           alongside structured scrutable_tags objects
  - P2-11: StaticModel2VecEmbedder unified punctuation-free tokenization + stemming,
           honest fallback-v1 tagging for 0-hit / zero-norm vectors, and E5 `query: `/`passage: `
           prefixes in build_canonical_texts and _format_e5_input
  - P2-12: wrong_role_stage / not_my_topic / already_know hides sync to hidden_recommendations
           and restore cleanly while no_time_today stays 24h-only; _ensure_tables avoids DDL
           executescript when tables already exist
  - P2-13: GET /api/v1/recsys/people defaults to include_icebreakers=false (icebreakers=None)
           while include_icebreakers=true and /recsys/icebreakers/{id} remain functional
  - P3-02: dead lightgbm import and unused model artifact references removed from recsys_engine
"""
from __future__ import annotations

import importlib.util
import json
import sqlite3
import struct
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import embed_worker  # noqa: E402
import partners_router  # noqa: E402
import recsys_engine as engine  # noqa: E402
import recsys_router  # noqa: E402


def _load_fresh_main(monkeypatch: pytest.MonkeyPatch, tmp_path: Path, db_name: str):
    monkeypatch.setenv("DATABASE_PATH", str(tmp_path / db_name))
    monkeypatch.setenv("ADMIN_CODE", "pkg-b1-admin-secret-code-1234567")
    monkeypatch.setenv("ADMIN_VIEWER_CODE", "pkg-b1-viewer-secret-code-123456")
    monkeypatch.setenv("SBS_QR_SECRET", "pkg-b1-qr-secret-key-1234567890a")
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setenv("SBS_TESTING", "1")
    monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)
    monkeypatch.setenv("SBS_ENV", "local-demo")

    mod_name = f"sbs_pkg_b1_{db_name.replace('.', '_')}"
    spec = importlib.util.spec_from_file_location(mod_name, BACKEND_DIR / "main.py")
    assert spec is not None and spec.loader is not None
    app_main = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(app_main)
    monkeypatch.setattr(recsys_router, "_db_fn", app_main.db)
    monkeypatch.setattr(recsys_router, "_current_user_dep", None)
    return app_main


def _admin_login(client: TestClient) -> dict[str, str]:
    r = client.post("/admin/login", json={"code": "pkg-b1-admin-secret-code-1234567"})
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
    interests: list[str] | None = None,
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
    patch: dict[str, Any] = {}
    if category:
        patch["category"] = category
    if interests is not None:
        patch["interests"] = interests
    if patch:
        assert client.patch("/api/v1/me/profile", headers=hdrs, json=patch).status_code == 200
    return body["profile"], hdrs


# ---------------------------------------------------------------------------
# P0-08: embed_worker write-lock release + deleted & stale-update guards
# ---------------------------------------------------------------------------

def test_p0_08_embed_worker_no_lock_during_inference_and_skips_deleted_or_updated_profiles(tmp_path):
    db_path = tmp_path / "p0_08_b1.sqlite3"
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
        for i in range(12):
            conn.execute(
                "INSERT INTO people(id,name,role,bio,company,position,category,interests,active,deleted) "
                "VALUES(?,?,?,?,?,?,?,?,1,0)",
                (f"p_{i:02d}", f"User {i}", "attendee", f"Preclinical oncology ADC project {i}", f"Bio {i}", "CEO", "", "[]"),
            )

    lock_checks: list[bool] = []

    class ConcurrentCheckEmbedder(embed_worker.BaseEmbedder):
        model_version = "mock-onnx-b1"
        backend_name = "mock_onnx"

        def encode_batch(self, texts, *, prefixes=None, extra_tags_list=None):
            # Must acquire BEGIN IMMEDIATE with 50ms timeout on EVERY batch (even after batch 1 commits!)
            other = sqlite3.connect(str(db_path), timeout=0.05)
            try:
                other.execute("BEGIN IMMEDIATE")
                if len(lock_checks) == 0:
                    # Delete p_11 and update p_10 mid-inference before their batch commits
                    other.execute("UPDATE people SET deleted=1 WHERE id='p_11'")
                    other.execute("UPDATE people SET bio='Completely updated CNS neurology bio' WHERE id='p_10'")
                other.commit()
                lock_checks.append(True)
            finally:
                other.close()
            return super().encode_batch(texts, prefixes=prefixes, extra_tags_list=extra_tags_list)

    stats = embed_worker.run_once(
        db_path=db_path,
        batch_size=4,
        force=True,
        embedder=ConcurrentCheckEmbedder(),
    )
    assert len(lock_checks) >= 6
    assert all(lock_checks)
    assert stats["updated"] > 0

    with sqlite3.connect(str(db_path)) as conn:
        deleted_rows = conn.execute(
            "SELECT * FROM entity_vectors WHERE entity_id='p_11' AND entity_type IN ('person_seek','person_offer')"
        ).fetchall()
        stale_updated_rows = conn.execute(
            "SELECT * FROM entity_vectors WHERE entity_id='p_10' AND entity_type IN ('person_seek','person_offer')"
        ).fetchall()
        alive_rows = conn.execute(
            "SELECT * FROM entity_vectors WHERE entity_id='p_00' AND entity_type IN ('person_seek','person_offer')"
        ).fetchall()
    assert deleted_rows == [], "Deleted user must NOT be upserted after mid-inference deletion"
    assert stale_updated_rows == [], "Stale vector must NOT be upserted when profile changed mid-inference"
    assert len(alive_rows) == 2

    # Next cycle cleanly picks up updated p_10 and embeds its fresh profile!
    stats2 = embed_worker.run_once(
        db_path=db_path,
        batch_size=4,
        force=False,
        embedder=embed_worker.BaseEmbedder(),
    )
    assert stats2["updated"] >= 2


# ---------------------------------------------------------------------------
# P0-09: MicroOnboardingScreen alias canonicalization + TA partitioning + Hard Gate
# ---------------------------------------------------------------------------

def test_p0_09_all_micro_onboarding_aliases_partitioning_and_hard_gate(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p0_09_b1.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u_startup, h_startup = _create_attendee(
            client, ah, name="Стартап Алиса", company="ОнкоБиоСтарт", position="CEO",
            bio="Разрабатываем противоопухолевые антитела и ADC.",
        )
        u_vc, h_vc = _create_attendee(
            client, ah, name="Инвестор Борис", company="МедВенчур", position="Партнёр",
            bio="Инвестируем в биотех-проекты ранних стадий.",
        )
        u_student, h_student = _create_attendee(
            client, ah, name="Студентка Вера", company="Университет Сириус", position="Аспирант",
            bio="Изучаю иммунотерапию и клеточные технологии.",
        )
        u_pharma, h_pharma = _create_attendee(
            client, ah, name="Фарма Найм", company="БиоФарм Корп", position="BD Director",
            bio="Лицензирование и найм специалистов R&D.",
        )
        u_cro, h_cro = _create_attendee(
            client, ah, name="Сервис CRO", company="БиоЛаб Сервис", position="Руководитель",
            bio="Доклинические исследования и контрактное производство.",
        )
        u_ta_only, h_ta_only = _create_attendee(
            client, ah, name="Только Тема", company="ОнкоЦентр", position="Исследователь",
            bio="Исследования в области онкологии.",
        )

        # Startup: seek_investment + seek_cro_cdmo + biologics_adc + gmp_cdmo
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
        assert st_prof["modalities"] == ["biologics_mab_adc", "gmp_cdmo_analytical"]

        # Investor: provide_investment_early + provide_investment_late + tech_transfer_ip + biologics_adc
        r_vc = client.put(
            "/api/v1/recsys/profile",
            headers=h_vc,
            json={
                "persona": "investor_vc",
                "seeking_intents": ["co_development", "tech_transfer_ip"],
                "offering_intents": ["provide_investment_early", "provide_investment_late"],
                "dev_stages": ["preclinical_ind"],
                "modalities": ["biologics_adc"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_vc.status_code == 200, r_vc.text
        vc_prof = r_vc.json()
        assert "deal_flow" in vc_prof["seeking_intents"] and "deal_flow" in vc_prof["offering_intents"]
        assert "ip_licensing" in vc_prof["seeking_intents"]
        assert vc_prof["modalities"] == ["biologics_mab_adc"]

        # Academia: seek_job_internship + mentorship + student_phd + cell_gene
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
        assert ac_prof["dev_stages"] == ["discovery"]
        assert "job_mentorship" in ac_prof["seeking_intents"]
        assert "mentorship_offer" not in ac_prof["offering_intents"]
        assert ac_prof["modalities"] == ["cell_gene_therapy", "biologics_mab_adc"]

        # Pharma: hiring sent inside seeking_intents -> dual-routed to offering_intents too!
        r_ph = client.put(
            "/api/v1/recsys/profile",
            headers=h_pharma,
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

        # CRO: offer_cro_preclinical + offer_cdmo_gmp + offer_cro_cdmo + rna_lnp + diagnostics_ai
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

        # AndroidAppRepository.kt quirk: TA dumped into modalities when modalities is empty
        r_ta = client.put(
            "/api/v1/recsys/profile",
            headers=h_ta_only,
            json={
                "persona": "biotech_startup",
                "modalities": ["oncology", "immunology"],
                "therapeutic_areas": ["oncology"],
            },
        )
        assert r_ta.status_code == 200, r_ta.text
        ta_prof = r_ta.json()
        assert ta_prof["explicit_fields"]["modalities"] is False
        assert ta_prof["explicit_fields"]["therapeutic_areas"] is True
        assert set(ta_prof["explicit_profile"]["therapeutic_areas"]) == {"oncology", "immunology"}
        assert "oncology" not in ta_prof["modalities"]

        # Startup <-> Investor matches strongly (NO veto!) and ZERO raw slugs in XAI / scrutable_tags
        recs_st = client.get("/api/v1/recsys/people?limit=5", headers=h_startup).json()
        by_id = {it["id"]: it for it in recs_st["items"]}
        assert u_vc["id"] in by_id
        vc_card = by_id[u_vc["id"]]
        assert vc_card["axis1_score"] >= 0.80
        assert vc_card["p_vu"] >= 0.45
        all_labels = vc_card["xai_badges"] + [t["label"] for t in vc_card["scrutable_tags"]] + [vc_card["scrutability_tag"]]
        assert all("biologics_adc" not in lbl and "oncology" not in lbl for lbl in all_labels)
        assert any("Антитела, ADC" in lbl for lbl in all_labels)
        assert u_cro["id"] in by_id

        # Student (seek_job_internship) MUST be hard-gated from VC, but match Pharma with hiring!
        recs_ac = client.get("/api/v1/recsys/people?limit=5&tau=0.0", headers=h_student).json()
        ac_ids = {it["id"] for it in recs_ac["items"]}
        assert u_vc["id"] not in ac_ids
        assert u_pharma["id"] in ac_ids


# ---------------------------------------------------------------------------
# P0-10: Strict vector-space separation (`model_version`)
# ---------------------------------------------------------------------------

def test_p0_10_strict_vector_space_separation_across_all_recommenders_and_sbsv(monkeypatch, tmp_path):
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
    v_pos, s_pos = engine.quantize_int8([1.0] + [0.0] * 127)
    v_neg, s_neg = engine.quantize_int8([-1.0] + [0.0] * 127)

    # People scoring ignores mismatched fallback-v1 vs onnx-int8 pairs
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

    # Same-space vectors ARE dotted cleanly
    same_vecs = {
        ("person_seek", "ua"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_offer", "ua"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_seek", "ub"): (v_pos, s_pos, "onnx-int8-deadbeef"),
        ("person_offer", "ub"): (v_pos, s_pos, "onnx-int8-deadbeef"),
    }
    assert engine.compute_biotech_compatibility(u_a, u_b, vectors=same_vecs)["semantic_uv"] >= 0.98

    # Sessions / Partners / News never dot fallback-v1 user against onnx-int8 entity
    sess = [{"id": "s1", "title": "Онкология и антитела ADC", "description": "Доклиника", "date": "2027-05-20", "start_time": "10:00", "end_time": "11:00", "kind": "session"}]
    res_s_mis = engine.recommend_sessions(u_a, sess, vectors={("session", "s1"): (v_neg, s_neg, "onnx-int8-abc")})
    res_s_clean = engine.recommend_sessions(u_a, sess, vectors=None)
    assert res_s_mis["items"][0]["score"] == pytest.approx(res_s_clean["items"][0]["score"], abs=1e-4)

    res_p_mis = engine.recommend_partners(u_a, None, vectors={("partner", "partner-booth-18"): (v_neg, s_neg, "onnx-int8-abc")}, limit=23)
    res_p_clean = engine.recommend_partners(u_a, None, vectors=None, limit=23)
    p18_mis = next(x["score"] for x in res_p_mis["items"] if x["id"] == "partner-booth-18")
    p18_clean = next(x["score"] for x in res_p_clean["items"] if x["id"] == "partner-booth-18")
    assert p18_mis == pytest.approx(p18_clean, abs=1e-4)

    posts = [{"id": "n1", "title": "Онкология ADC", "description": "Разработка антител", "publishedAt": "2027-05-01"}]
    res_n_mis = engine.recommend_news(u_a, posts, vectors={("news", "n1"): (v_neg, s_neg, "onnx-int8-abc")})
    res_n_clean = engine.recommend_news(u_a, posts, vectors=None)
    assert res_n_mis["items"][0]["score"] == pytest.approx(res_n_clean["items"][0]["score"], abs=1e-4)

    # Matching space on viewer + news uses stored ONNX vector cleanly
    res_n_match = engine.recommend_news(
        u_a, posts,
        vectors={
            ("person_seek", "ua"): (v_pos, s_pos, "onnx-int8-abc"),
            ("news", "n1"): (v_pos, s_pos, "onnx-int8-abc"),
        },
    )
    assert res_n_match["items"][0]["score"] >= res_n_clean["items"][0]["score"]

    # HTTP PUT /profile never clobbers ONNX vectors, and /vector-pack stays single-space
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p0_10_b1.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="ONNX User", company="Alpha", position="CEO", bio="Oncology ADC")
        u2, _ = _create_attendee(client, ah, name="Fallback User", company="Beta", position="Partner", bio="Oncology VC")

        now_iso = datetime.now(timezone.utc).isoformat()
        with app_main.db() as conn:
            recsys_router._ensure_tables(conn)
            for et in ("person_seek", "person_offer"):
                conn.execute(
                    "INSERT OR REPLACE INTO entity_vectors(entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
                    "VALUES(?,?,?,?,?,?,?,?)",
                    (et, u1["id"], "onnx-int8-9999999999", 128, s_pos, v_pos, "old", now_iso),
                )
                conn.execute(
                    "INSERT OR REPLACE INTO entity_vectors(entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
                    "VALUES(?,?,?,?,?,?,?,?)",
                    (et, u2["id"], "fallback-v1", 128, s_neg, v_neg, "fb", now_iso),
                )

        assert client.put(
            "/api/v1/recsys/profile", headers=h1,
            json={"persona": "biotech_startup", "modalities": ["biologics_mab_adc"]},
        ).status_code == 200
        with app_main.db() as conn:
            mvs = {r["model_version"] for r in conn.execute("SELECT model_version FROM entity_vectors WHERE entity_id=?", (u1["id"],)).fetchall()}
        assert mvs == {"onnx-int8-9999999999"}

        vp = client.get("/api/v1/recsys/vector-pack", headers=h1)
        assert vp.status_code == 200
        assert vp.headers.get("x-sbsv-model-version") == "onnx-int8-9999999999"
        eids = {r["entity_id"] for r in engine.parse_sbsv_pack(vp.content)["records"]}
        assert u1["id"] in eids and u2["id"] not in eids


# ---------------------------------------------------------------------------
# P1-19 & P1-20: Daemon single load, 64KB digest read, and web server zero ONNX load
# ---------------------------------------------------------------------------

def test_p1_19_and_p1_20_daemon_reuses_embedder_header_read_and_web_no_onnx(monkeypatch, tmp_path):
    # P1-19a: Daemon loads embedder ONCE across multiple cycles
    load_calls = 0
    cycle_count = 0

    def counting_load(mdir):
        nonlocal load_calls
        load_calls += 1
        return embed_worker.BaseEmbedder()

    def three_cycle_run_once(**kwargs):
        nonlocal cycle_count
        cycle_count += 1
        assert kwargs.get("embedder") is not None
        if cycle_count >= 3:
            embed_worker._running = False
        return {"backend": "fallback", "model_version": "fallback-v1", "total": 0, "updated": 0, "skipped": 0, "elapsed_ms": 0.1}

    monkeypatch.setattr(embed_worker, "load_embedder", counting_load)
    monkeypatch.setattr(embed_worker, "run_once", three_cycle_run_once)
    monkeypatch.setattr(embed_worker, "_running", True)
    monkeypatch.setattr(time, "sleep", lambda _: None)
    assert embed_worker.main(["--db", str(tmp_path / "daemon.sqlite3"), "--interval", "0.5"]) == 0
    assert cycle_count == 3 and load_calls == 1

    # P1-19b: OnnxInt8Embedder source does NOT call model_path.read_bytes() on 118MB file
    worker_src = (BACKEND_DIR / "embed_worker.py").read_text(encoding="utf-8")
    assert "model_path.read_bytes()" not in worker_src
    assert "fh.read(65536)" in worker_src

    # P1-20: Web process NEVER calls _load_onnx_semantic_encoder by default
    engine.clear_semantic_caches()
    monkeypatch.delenv("RECSYS_ALLOW_WEB_ONNX", raising=False)

    def forbidden_onnx(*_a, **_kw):
        raise AssertionError("Web process must NOT synchronously load 118MB ONNX model!")

    monkeypatch.setattr(engine, "_load_onnx_semantic_encoder", forbidden_onnx)
    vec = engine.embed_text_128d("Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.")
    assert vec is not None and len(vec) == 128

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_20_b1.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(
            client, ah, name="Dr. Alex Kim", company="Harvard Medical School",
            position="Research Associate",
            bio="Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.",
        )
        u2, _ = _create_attendee(
            client, ah, name="Pharma Partner", company="BioCorp",
            position="BD Director",
            bio="Looking for CAR-T and cell therapy partners in immunology.",
        )
        assert client.get("/api/v1/recsys/profile", headers=h1).status_code == 200
        assert client.get("/api/v1/recsys/people", headers=h1).status_code == 200
        assert client.get(f"/api/v1/recsys/icebreakers/{u2['id']}", headers=h1).status_code == 200
        assert client.get("/api/v1/recsys/vector-pack", headers=h1).status_code == 200


# ---------------------------------------------------------------------------
# P1-21, P1-22, P1-23, P2-12, P2-13, P3-02: Partners SoT, progress, scrutability, hides, icebreakers, cleanup
# ---------------------------------------------------------------------------

def test_p1_21_22_23_and_p2_12_13_and_p3_02_contracts(monkeypatch, tmp_path):
    # P1-21: CANONICAL_BOOTHS synced 1:1 with partners_router.SEED_PARTNERS (23 booths 9-31, 0 OCR typos, 0 GMP)
    assert len(engine.CANONICAL_BOOTHS) == 23
    c_by_b = {b["booth_number"]: b for b in engine.CANONICAL_BOOTHS}
    s_by_b = {b["booth_number"]: b for b in partners_router.SEED_PARTNERS}
    assert set(c_by_b) == set(s_by_b) == set(range(9, 32))
    bad_ocr = {"Епитопе", "Лакока", "Биолаф", "Биомикрик", "Алиантбио", "Гринвиск", "Фармасирвис", "Информ. партнер"}
    assert {b["name"] for b in engine.CANONICAL_BOOTHS}.isdisjoint(bad_ocr)
    for n in range(9, 32):
        assert c_by_b[n]["name"] == s_by_b[n]["name"]
        assert c_by_b[n]["description"] == s_by_b[n]["description"]
        assert "GMP" not in c_by_b[n]["description"] and "GLP" not in c_by_b[n]["description"]

    # P3-02 (recsys_engine.py part): zero lightgbm import or dead artifact references
    assert not hasattr(engine, "lgb")
    eng_src = (BACKEND_DIR / "recsys_engine.py").read_text(encoding="utf-8")
    for dead_ref in ("lightgbm", "lgbm_ranker.txt", "calibration.json", "catalog_vectors.sbsv"):
        assert dead_ref not in eng_src

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_21_22_23_b1.sqlite3")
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
        u3, _ = _create_attendee(
            client, ah, name="Мария Инвестор", company="Фарма Венчурс", position="Партнёр",
            bio="Инвестирую seed в доклинические антитела ADC в онкологии.",
        )

        # P1-22: skip_onboarding=True with echoed auto-inferred defaults does NOT inflate progress!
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

        # P1-23 & P2-13: scrutability_tag is clean Russian string; icebreakers default None (opt-in)
        r_people = client.get("/api/v1/recsys/people?limit=3", headers=h1).json()
        assert r_people["count"] >= 1
        card = r_people["items"][0]
        assert isinstance(card["scrutability_tag"], str) and len(card["scrutability_tag"]) > 0
        assert not card["scrutability_tag"].startswith("{")
        assert isinstance(card["scrutable_tags"], list) and all(isinstance(t, dict) and "label" in t for t in card["scrutable_tags"])
        assert card["icebreakers"] is None

        r_ice_on = client.get("/api/v1/recsys/people?limit=3&include_icebreakers=true", headers=h1).json()
        assert r_ice_on["items"][0]["icebreakers"] is not None
        assert set(r_ice_on["items"][0]["icebreakers"]["drafts"].keys()) == {"business", "brief", "scientific"}

        # P2-12a: wrong_role_stage & not_my_topic sync to hidden_recommendations & restore cleanly;
        # no_time_today does NOT sync to hidden_recommendations (temporary 24h cooldown only)
        assert client.post(
            "/api/v1/recsys/feedback", headers=h1,
            json={"target_id": u2["id"], "action": "hide", "reason": "wrong_role_stage"},
        ).status_code == 200
        assert client.post(
            "/api/v1/recsys/feedback", headers=h1,
            json={"target_id": u3["id"], "action": "hide", "reason": "no_time_today"},
        ).status_code == 200
        hidden_ids = {p["id"] for p in client.get("/api/v1/me/hidden-recommendations", headers=h1).json()["items"]}
        assert u2["id"] in hidden_ids
        assert u3["id"] not in hidden_ids

        # Restore u2 -> reappears
        assert client.delete(f"/api/v1/me/hidden-recommendations/{u2['id']}", headers=h1).status_code == 200
        assert u2["id"] in {p["id"] for p in client.get("/api/v1/recsys/people?limit=5", headers=h1).json()["items"]}

        # Hide u2 via not_my_topic -> syncs to hidden_recommendations & restores
        assert client.post(
            "/api/v1/recsys/feedback", headers=h1,
            json={"target_id": u2["id"], "action": "hide", "reason": "not_my_topic"},
        ).status_code == 200
        assert u2["id"] in {p["id"] for p in client.get("/api/v1/me/hidden-recommendations", headers=h1).json()["items"]}

        # P2-12b: _ensure_tables does NOT run executescript or write transaction when tables exist
        with app_main.db() as conn:
            recsys_router._ensure_tables(conn)
            assert conn.in_transaction is False
        router_src = (BACKEND_DIR / "recsys_router.py").read_text(encoding="utf-8")
        assert ".executescript(" not in router_src

        # P1-21 DB precedence: editing partner name in `partners` table reflects in /recsys/partners & embed_worker
        with app_main.db() as conn:
            conn.execute("UPDATE partners SET name='Eminence Updated' WHERE id='partner-booth-10'")
        p_recs = client.get("/api/v1/recsys/partners?limit=25", headers=h1).json()
        p_names = {p["name"] for p in p_recs["items"]}
        assert "Eminence Updated" in p_names
        assert "Епитопе" not in p_names


# ---------------------------------------------------------------------------
# P2-11: StaticModel2VecEmbedder unified tokenization, honest fallback-v1 & E5 prefixes
# ---------------------------------------------------------------------------

def test_p2_11_m2v_tokenization_honest_fallback_and_e5_prefixes(tmp_path):
    # Native E5 prefixes `query: ` and `passage: ` emitted directly by build_canonical_texts
    resolved = engine.resolve_profile(
        {"id": "u1", "name": "User", "company": "Bio", "position": "CEO", "bio": "Oncology ADC"},
        {"persona": "biotech_startup", "seeking_intents": ["fundraising"], "offering_intents": ["out_licensing"]},
    )
    seek_txt, offer_txt = engine.build_canonical_texts(resolved)
    assert seek_txt.startswith("query: ")
    assert offer_txt.startswith("passage: ")

    # _format_e5_input preserves existing E5 prefixes, repairs legacy ones, and applies query:/passage: by role
    assert embed_worker._format_e5_input(seek_txt, prefix="seek").startswith("query: ")
    assert embed_worker._format_e5_input(offer_txt, prefix="offer").startswith("passage: ")
    assert embed_worker._format_e5_input("query persona:startup", prefix="seek") == "query: persona:startup"
    assert embed_worker._format_e5_input("passage persona:vc", prefix="offer") == "passage: persona:vc"
    assert embed_worker._format_e5_input("онкология ADC", prefix="seek") == "query: онкология ADC"
    assert embed_worker._format_e5_input("онкология ADC", prefix="session") == "passage: онкология ADC"

    # StaticModel2VecEmbedder unified punctuation-free tokenization + honest fallback-v1 on 0-hit & zero-norm
    m2v_path = tmp_path / "m2v_b1.bin"
    vf = engine.encode_text_128d("oncology")
    vb, sc = engine.quantize_int8(vf)
    tok_onc = "онкология".encode("utf-8")
    tok_zero = "нулевой".encode("utf-8")
    m2v_path.write_bytes(
        struct.pack("<4sHI", b"M2V1", 128, 2)
        + struct.pack("<H", len(tok_onc)) + tok_onc + struct.pack("<f", sc) + vb
        + struct.pack("<H", len(tok_zero)) + tok_zero + struct.pack("<f", 0.0) + bytes(128)
    )
    m2v = embed_worker.StaticModel2VecEmbedder(m2v_path)
    pairs = m2v.encode_batch_with_versions([
        "Онкология, (ADC-конъюгаты)!",
        "completely unmatched rare tokens xyzzy",
        "нулевой",
    ])
    assert pairs[0][1] == m2v.model_version
    assert pairs[1][1] == engine.FALLBACK_MODEL_VERSION
    assert pairs[2][1] == engine.FALLBACK_MODEL_VERSION

    # Verify real biotech_m2v_int8.bin gets substantially higher token hit rate than naive split()
    real_m2v_path = BACKEND_DIR / "models" / "biotech_m2v_int8.bin"
    if real_m2v_path.is_file():
        real_m2v = embed_worker.StaticModel2VecEmbedder(real_m2v_path)
        sample = "Разрабатываем противоопухолевые антитела, ADC-конъюгаты (доклиника, онкология)!"
        clean = engine.prepare_text(sample)
        unified_hits = [t for t in engine.tokenize_m2v_text(clean, real_m2v.vocab) if t in real_m2v.vocab]
        naive_hits = [t for t in clean.lower().split() if t in real_m2v.vocab]
        assert len(unified_hits) > len(naive_hits) * 2
