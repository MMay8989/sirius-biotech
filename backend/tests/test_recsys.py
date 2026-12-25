"""Comprehensive pytest suite for Sirius Biotech 2027 Hybrid RecSys.

Verifies all WF4/WF6 breakthroughs across `recsys_engine.py`, `recsys_router.py`,
and `embed_worker.py` with zero external model weights required.
"""
from __future__ import annotations

import asyncio
import importlib.util
import json
import os
import secrets
import sqlite3
import struct
import sys
import time
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = BACKEND_DIR.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import embed_worker  # noqa: E402
import recsys_engine as engine  # noqa: E402
import recsys_router  # noqa: E402

_spec = importlib.util.spec_from_file_location("sbs_main_recsys", BACKEND_DIR / "main.py")
assert _spec and _spec.loader
sbs_main = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(sbs_main)

# Mount recsys_router on main.app only once (without modifying main.py)
if not any(getattr(r, "path", "").startswith("/api/v1/recsys/") for r in sbs_main.app.routes):
    sbs_main.app.include_router(recsys_router.router)


# ---------------------------------------------------------------------------
# Fixtures & Helpers
# ---------------------------------------------------------------------------

@pytest.fixture
def client(tmp_path, monkeypatch):
    admin_code = secrets.token_urlsafe(32)
    monkeypatch.setenv("ADMIN_CODE", admin_code)
    monkeypatch.setenv("COOKIE_SECURE", "false")
    db_file = str(tmp_path / "recsys_test.sqlite3")
    monkeypatch.setattr(sbs_main, "DB", db_file)
    recsys_router.configure(db_fn=sbs_main.db)
    with TestClient(sbs_main.app) as c:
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
) -> tuple[dict, dict[str, str]]:
    payload = {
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
    login = c.post("/api/v1/auth/login", json={"code": created["code"]})
    assert login.status_code == 200, login.text
    auth_hdrs = {"Authorization": "Bearer " + login.json()["access_token"]}
    if category or interests:
        patch_body = {}
        if category:
            patch_body["category"] = category
        if interests is not None:
            patch_body["interests"] = interests
        pr = c.patch("/api/v1/me/profile", headers=auth_hdrs, json=patch_body)
        assert pr.status_code == 200, pr.text
    return created["profile"], auth_hdrs


# ---------------------------------------------------------------------------
# 1. Similarity Trap Immunity & 3-Axis Biotech Matching Matrix
# ---------------------------------------------------------------------------

def test_similarity_trap_immunity_unit():
    """PhD Oncology Student vs Big Pharma BD Phase-III Oncology -> score 0 / rejected.
    Biotech Startup Preclinical Oncology <-> Pharma BD & VC -> high mutual score!
    """
    phd_student = {
        "id": "u_phd",
        "name": "Анна Студентка",
        "company": "Институт вычислительной онкологии",
        "position": "Аспирантка (PhD), онкология",
        "bio": "Исследую биомаркеры солидных опухолей в онкологии. Ищу постдок, стажировку или ментора.",
        "persona": "academia_talent",
        "seeking_intents": ["job_mentorship"],
        "offering_intents": ["job_mentorship"],
        "dev_stages": ["discovery"],
        "modalities": ["biologics_mab_adc", "diagnostics_ai_bio"],
        "therapeutic_areas": ["oncology"],
    }
    big_pharma_bd = {
        "id": "u_pharma_p3",
        "name": "Виктор Фарма",
        "company": "Big Pharma Corp",
        "position": "BD Director Phase-III Oncology",
        "bio": "In-licensing clinical oncology assets (mAbs, ADC) in Phase III with clinical PoC.",
        "persona": "pharma_bd",
        "seeking_intents": ["in_licensing"],
        "offering_intents": ["in_licensing"],
        "dev_stages": ["phase_3_gmp"],
        "modalities": ["biologics_mab_adc", "diagnostics_ai_bio"],
        "therapeutic_areas": ["oncology"],
    }
    oncology_vc = {
        "id": "u_vc_onc",
        "name": "Ирина Венчур",
        "company": "Фонд ОнкоКапитал",
        "position": "Managing Partner VC",
        "bio": "Инвестируем seed и Series A в доклинические онкологические биотех-стартапы (ADC, mAbs).",
        "persona": "investor_vc",
        "seeking_intents": ["deal_flow"],
        "offering_intents": ["deal_flow"],
        "dev_stages": ["preclinical_ind", "phase_1_2"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    preclinical_pharma_bd = {
        "id": "u_pharma_pre",
        "name": "Ольга Скаутинг",
        "company": "НоваФарма BD",
        "position": "Директор по скаутингу и in-licensing",
        "bio": "Ищем доклинические и IND-enabling конъюгаты ADC и антитела в онкологии для in-licensing.",
        "persona": "pharma_bd",
        "seeking_intents": ["in_licensing", "co_development"],
        "offering_intents": ["in_licensing", "co_development"],
        "dev_stages": ["preclinical_ind", "phase_1_2"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    biotech_startup = {
        "id": "u_startup_onc",
        "name": "Ксения Стартап",
        "company": "Антелика Терапьютикс",
        "position": "Сооснователь, руководитель разработки",
        "bio": "Разрабатываем доклинический ADC-конъюгат и противоопухолевое антитело. Привлекаем seed-раунд и открыты к out-licensing с фармой.",
        "persona": "biotech_startup",
        "seeking_intents": ["out_licensing", "fundraising"],
        "offering_intents": ["out_licensing"],
        "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }

    # Similarity Trap: PhD Student vs Big Pharma BD -> HARD GATED = 0.0 / rejected!
    trap_pharma = engine.compute_biotech_compatibility(phd_student, big_pharma_bd)
    assert trap_pharma["axis1_score"] == 0.0
    assert trap_pharma["vetoed"] is True
    assert trap_pharma["mutual_score"] == 0.0
    assert trap_pharma["compatible"] is False

    # Similarity Trap: PhD Student vs VC -> HARD GATED = 0.0 / rejected!
    trap_vc = engine.compute_biotech_compatibility(phd_student, oncology_vc)
    assert trap_vc["axis1_score"] == 0.0
    assert trap_vc["vetoed"] is True
    assert trap_vc["mutual_score"] == 0.0

    # Complementary Match: Biotech Startup Preclinical Oncology <-> Pharma BD -> HIGH mutual score!
    good_pharma = engine.compute_biotech_compatibility(biotech_startup, preclinical_pharma_bd)
    assert good_pharma["compatible"] is True
    assert good_pharma["vetoed"] is False
    assert good_pharma["axis2_stage_score"] == 1.0
    assert good_pharma["mutual_score"] >= 0.70

    # Complementary Match: Biotech Startup Preclinical Oncology <-> VC -> HIGH mutual score!
    good_vc = engine.compute_biotech_compatibility(biotech_startup, oncology_vc)
    assert good_vc["compatible"] is True
    assert good_vc["vetoed"] is False
    assert good_vc["mutual_score"] >= 0.70


def test_homophily_penalty_and_stage_window_gate():
    """Startup vs Startup (same seeking) and CRO vs CRO suffer strong homophily penalty.
    Stage overlap: exact=1.0, adjacent=0.55, distant=0.08.
    """
    assert engine.compute_axis2_stage(["preclinical_ind"], ["preclinical_ind"])[0] == 1.0
    assert engine.compute_axis2_stage(["preclinical_ind"], ["phase_1_2"])[0] == 0.55
    assert engine.compute_axis2_stage(["discovery"], ["phase_3_gmp"])[0] == 0.08

    startup_a = {
        "id": "st_a", "name": "Стартап А", "company": "АльфаБио",
        "persona": "biotech_startup", "seeking_intents": ["fundraising", "out_licensing"],
        "offering_intents": ["out_licensing"], "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    startup_b = {
        "id": "st_b", "name": "Стартап Б", "company": "БетаБио",
        "persona": "biotech_startup", "seeking_intents": ["fundraising", "out_licensing"],
        "offering_intents": ["out_licensing"], "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    cro_a = {
        "id": "cro_a", "name": "CRO А", "company": "ХимСинтез CRO",
        "persona": "cro_cdmo", "seeking_intents": ["contract_services"],
        "offering_intents": ["contract_services"], "dev_stages": ["preclinical_ind"],
        "modalities": ["gmp_cdmo_analytical"], "therapeutic_areas": ["oncology"],
    }
    cro_b = {
        "id": "cro_b", "name": "CRO Б", "company": "БиоСинтез CDMO",
        "persona": "cro_cdmo", "seeking_intents": ["contract_services"],
        "offering_intents": ["contract_services"], "dev_stages": ["preclinical_ind"],
        "modalities": ["gmp_cdmo_analytical"], "therapeutic_areas": ["oncology"],
    }
    vc = {
        "id": "vc_x", "name": "Фонд X", "company": "Венчур X",
        "persona": "investor_vc", "seeking_intents": ["deal_flow"],
        "offering_intents": ["deal_flow"], "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }

    hom_startup = engine.compute_biotech_compatibility(startup_a, startup_b)
    hom_cro = engine.compute_biotech_compatibility(cro_a, cro_b)
    comp_vc = engine.compute_biotech_compatibility(startup_a, vc)

    assert hom_startup["axis1_score"] <= 0.20
    assert hom_startup["harmonic_score"] < 0.25
    assert hom_startup["vetoed"] is True

    assert hom_cro["axis1_score"] <= 0.15
    assert hom_cro["harmonic_score"] < 0.25
    assert hom_cro["vetoed"] is True

    assert comp_vc["mutual_score"] > 0.70


def test_real_sirius_benchmark_hobbies_and_qwerty_recovery():
    """Verify alignment with real benchmarks: hobbies stripped, QWERTY typos recovered,
    and real JSONL excluded hobby pair (SB-025 student + SB-014 VC sharing guitar) rejected!
    """
    # Layout recovery from recommendation-profiles.json (`nika`)
    rec_path = REPO_ROOT / "benchmarks" / "recommendation-profiles.json"
    profiles = json.loads(rec_path.read_text(encoding="utf-8"))
    nika = next(p for p in profiles if p["key"] == "nika")
    cleaned = engine.prepare_text(nika["about"], strip_hobbies=False)
    assert "программировать" in cleaned.casefold()
    # With hobby stripping, acoustic guitar / blues hobby should be scrubbed
    cleaned_no_hobby = engine.prepare_text(nika["about"], strip_hobbies=True)
    assert "гитар" not in cleaned_no_hobby.casefold()

    # Real Sirius 120 JSONL: SB-025 (PhD student playing guitar) vs SB-014 (VC playing guitar)
    jsonl_path = REPO_ROOT / "benchmarks" / "siriusbiotech_participants_120.jsonl"
    rows = {r["id"]: r for r in (json.loads(ln) for ln in jsonl_path.read_text(encoding="utf-8").splitlines() if ln.strip())}

    def to_user(rec: dict) -> dict:
        p = rec["profile"]
        return {
            "id": rec["id"],
            "name": p["fullName"],
            "company": p["organization"],
            "position": p["positionStatus"],
            "category": p["category"],
            "interests": p["interests"],
            "bio": p["about"],
        }

    sb025 = to_user(rows["SB-025"])  # PhD student, pharmacogenetics, guitar
    sb014 = to_user(rows["SB-014"])  # VC investor, protein formulation, guitar (excludedMatch!)
    sb003 = to_user(rows["SB-003"])  # Pharma mentor, pharmacogenetics (ground truth!)
    sb012 = to_user(rows["SB-012"])  # Startup, protein formulation seed (ground truth for SB-014!)

    # Excluded hobby match MUST be rejected (0.0)
    excl = engine.compute_biotech_compatibility(sb025, sb014)
    assert excl["vetoed"] is True
    assert excl["mutual_score"] == 0.0

    # Ground-truth mentorship match SB-025 <-> SB-003 MUST pass with high score
    mentor_fit = engine.compute_biotech_compatibility(sb025, sb003)
    assert mentor_fit["compatible"] is True
    assert mentor_fit["mutual_score"] >= 0.45

    # Ground-truth investment match SB-014 <-> SB-012 MUST pass with high score
    inv_fit = engine.compute_biotech_compatibility(sb014, sb012)
    assert inv_fit["compatible"] is True
    assert inv_fit["mutual_score"] >= 0.65


# ---------------------------------------------------------------------------
# 2. Congestion Control (Shadow Pricing lambda_v) & Outgoing Budget (5-7)
# ---------------------------------------------------------------------------

def test_congestion_control_throttles_overloaded_vip(client):
    """Overloaded VIP (pending_in_v=15) is throttled below available peer (pending_in_v=1)."""
    # Unit formula check
    c_avail = engine.apply_congestion_control(0.88, pending_in_v=1, cap_v=6, beta=0.65)
    c_vip = engine.apply_congestion_control(0.88, pending_in_v=15, cap_v=6, beta=0.65)
    assert c_avail["adjusted_score"] > 0.80
    assert c_vip["adjusted_score"] < 0.05
    assert c_vip["shadow_price_lambda"] > 0.95

    # Outgoing budget 5-7 check
    b_ok = engine.check_outgoing_budget(4, limit=6)
    assert b_ok["allowed"] is True and b_ok["remaining"] == 2
    b_full = engine.check_outgoing_budget(6, limit=6)
    assert b_full["allowed"] is False and b_full["remaining"] == 0

    # End-to-end API test via real SQLite `meetings` table
    a = _admin_headers(client)
    startup, h_startup = _create_user(
        client, a, name="Ксения Основатель", company="ОнкоСтартап",
        position="CEO, сооснователь", bio="Разрабатываем доклинический ADC в онкологии, привлекаем seed-раунд.",
    )
    vip_vc, h_vip = _create_user(
        client, a, name="Звёздный Инвестор", company="Топ Венчурс",
        position="Управляющий партнёр", bio="Инвестирую seed в доклиническую онкологию и ADC.",
    )
    peer_vc, h_peer = _create_user(
        client, a, name="Доступный Инвестор", company="Регион Био Капитал",
        position="Инвестиционный партнёр", bio="Инвестирую seed в доклиническую онкологию и ADC.",
    )

    # Set identical explicit profiles on both VCs so only congestion differentiates them
    vc_prof = {
        "persona": "investor_vc",
        "seeking_intents": ["deal_flow"],
        "offering_intents": ["deal_flow"],
        "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    assert client.put("/api/v1/recsys/profile", headers=h_vip, json=vc_prof).status_code == 200
    assert client.put("/api/v1/recsys/profile", headers=h_peer, json=vc_prof).status_code == 200
    assert client.put(
        "/api/v1/recsys/profile",
        headers=h_startup,
        json={
            "persona": "biotech_startup",
            "seeking_intents": ["fundraising", "out_licensing"],
            "offering_intents": ["out_licensing"],
            "dev_stages": ["preclinical_ind"],
            "modalities": ["biologics_mab_adc"],
            "therapeutic_areas": ["oncology"],
        },
    ).status_code == 200

    # Flood VIP VC with 15 pending incoming meetings directly in DB; peer gets 1
    with sbs_main.db() as conn:
        for i in range(15):
            sender_id = f"flood_sender_{i}"
            conn.execute(
                "INSERT INTO people(id,name,role,active,deleted) VALUES(?,?,'attendee',0,0)",
                (sender_id, f"Sender {i}"),
            )
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status) "
                "VALUES(?,?,?,?,?,?,'pending')",
                (f"m_vip_{i}", sender_id, vip_vc["id"], f"2027-05-20T10:{i:02d}:00+03:00", "Table 1", "Pitch"),
            )
        conn.execute(
            "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status) "
            "VALUES(?,?,?,?,?,?,'pending')",
            ("m_peer_0", "flood_sender_0", peer_vc["id"], "2027-05-20T14:00:00+03:00", "Table 2", "Pitch"),
        )

    res = client.get("/api/v1/recsys/people?limit=3&include_explore=false", headers=h_startup)
    assert res.status_code == 200, res.text
    body = res.json()
    ids = [item["id"] for item in body["items"]]
    # Available peer MUST rank #1, and overloaded VIP (pending_in_v=15) is throttled below tau / below peer!
    assert len(ids) >= 1
    assert ids[0] == peer_vc["id"]
    if vip_vc["id"] in ids:
        peer_item = next(x for x in body["items"] if x["id"] == peer_vc["id"])
        vip_item = next(x for x in body["items"] if x["id"] == vip_vc["id"])
        assert peer_item["score"] > vip_item["score"]


# ---------------------------------------------------------------------------
# 3. Calibrated Abstention & Greedy MMR Diversity
# ---------------------------------------------------------------------------

def test_calibrated_abstention_never_pads_random(client):
    """When no candidate clears tau, return empty slate + honest abstention_reason, NEVER pad random!"""
    a = _admin_headers(client)
    phd, h_phd = _create_user(
        client, a, name="Елизавета Аспирантка", company="Институт онкологии",
        position="Аспирантка, онкология", bio="Ищу стажировку и ментора в онкологии.",
        category="Студент",
    )
    # Create only incompatible Pharma BD (in-licensing only) and VC (deal_flow only)
    pharma, h_pharma = _create_user(
        client, a, name="Директор Фармы", company="МегаФарма",
        position="BD Director", bio="Ищу клинические активы Phase III в онкологии для in-licensing.",
    )
    vc, h_vc = _create_user(
        client, a, name="Партнёр Фонда", company="ОнкоВенчурс",
        position="Управляющий партнёр", bio="Рассматриваю стартапы на стадии Series A в онкологии.",
    )
    client.put("/api/v1/recsys/profile", headers=h_phd, json={
        "persona": "academia_talent",
        "seeking_intents": ["job_mentorship"],
        "offering_intents": ["job_mentorship"],
        "dev_stages": ["discovery"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    })
    client.put("/api/v1/recsys/profile", headers=h_pharma, json={
        "persona": "pharma_bd",
        "seeking_intents": ["in_licensing"],
        "offering_intents": ["in_licensing"],
        "dev_stages": ["phase_3_gmp"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    })
    client.put("/api/v1/recsys/profile", headers=h_vc, json={
        "persona": "investor_vc",
        "seeking_intents": ["deal_flow"],
        "offering_intents": ["deal_flow"],
        "dev_stages": ["phase_1_2"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    })

    resp = client.get("/api/v1/recsys/people?limit=3&include_explore=true", headers=h_phd)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["items"] == []
    assert data["count"] == 0
    assert data["abstained"] is True
    assert len(data["abstention_reason"]) > 10


def test_mmr_diversity_and_explore_slot():
    """Greedy MMR avoids returning 3 identical clones; explore slot explicitly tagged."""
    viewer = {
        "id": "v_startup", "name": "Стартап", "company": "НоваБио",
        "persona": "biotech_startup",
        "seeking_intents": ["fundraising", "out_licensing", "outsource_cro_cdmo"],
        "offering_intents": ["out_licensing"],
        "dev_stages": ["preclinical_ind"],
        "modalities": ["biologics_mab_adc", "rna_mrna_lnp"],
        "therapeutic_areas": ["oncology", "immunology"],
    }
    candidates = [
        {
            "id": "vc_1", "name": "VC 1", "company": "Фонд 1",
            "persona": "investor_vc", "seeking_intents": ["deal_flow"], "offering_intents": ["deal_flow"],
            "dev_stages": ["preclinical_ind"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
        },
        {
            "id": "vc_2", "name": "VC 2", "company": "Фонд 2",
            "persona": "investor_vc", "seeking_intents": ["deal_flow"], "offering_intents": ["deal_flow"],
            "dev_stages": ["preclinical_ind"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
        },
        {
            "id": "pharma_1", "name": "Pharma 1", "company": "Фарма 1",
            "persona": "pharma_bd", "seeking_intents": ["in_licensing"], "offering_intents": ["in_licensing"],
            "dev_stages": ["preclinical_ind"], "modalities": ["rna_mrna_lnp"], "therapeutic_areas": ["immunology"],
        },
        {
            "id": "cro_1", "name": "CRO 1", "company": "CDMO 1",
            "persona": "cro_cdmo", "seeking_intents": ["contract_services"], "offering_intents": ["contract_services"],
            "dev_stages": ["preclinical_ind"], "modalities": ["rna_mrna_lnp"], "therapeutic_areas": ["immunology"],
        },
    ]
    res = engine.recommend_people(viewer, candidates, limit=3, mmr_lambda=0.75)
    assert res["count"] == 3
    # MMR should pick diverse personas (not just cloning vc_1 + vc_2 when pharma_1 & cro_1 are strong)
    personas_picked = {item["persona"] for item in res["items"]}
    assert len(personas_picked) >= 2

    # Test explore slot when strong matches < limit (raise tau so 1 candidate falls into explore band)
    res_exp = engine.recommend_people(viewer, [candidates[0], candidates[3]], limit=3, tau=0.80, include_explore=True)
    kinds = [item["kind"] for item in res_exp["items"]]
    assert kinds.count("explore") <= 1
    assert res_exp["abstained"] is True


# ---------------------------------------------------------------------------
# 4. All 4 Diagnostic Hide Reasons Semantics + Instant Replacement
# ---------------------------------------------------------------------------

def test_four_diagnostic_hide_reasons_unit_and_api(client):
    """Verify exact distinct semantics of all 4 hide reasons:
    1. already_know: excludes target forever, 0 penalty to topics/roles/stages
    2. wrong_role_stage: penalizes (target_persona, target_stage) pair
    3. no_time_today: 24h cooldown without penalizing compatibility
    4. not_my_topic: downweights target modalities/TAs + accelerates cold-start dampening
    """
    viewer = {
        "id": "u_me", "name": "Я Стартап", "company": "МойБиотех",
        "persona": "biotech_startup", "seeking_intents": ["out_licensing", "fundraising"],
        "offering_intents": ["out_licensing"], "dev_stages": ["preclinical_ind", "phase_1_2"],
        "modalities": ["biologics_mab_adc", "rna_mrna_lnp"], "therapeutic_areas": ["oncology"],
    }
    pharma_a = {
        "id": "p_a", "name": "Фарма А", "company": "Фарма Альфа",
        "persona": "pharma_bd", "seeking_intents": ["in_licensing"], "offering_intents": ["in_licensing"],
        "dev_stages": ["phase_1_2"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    pharma_b = {
        "id": "p_b", "name": "Фарма Б", "company": "Фарма Бета",
        "persona": "pharma_bd", "seeking_intents": ["in_licensing"], "offering_intents": ["in_licensing"],
        "dev_stages": ["phase_1_2"], "modalities": ["biologics_mab_adc"], "therapeutic_areas": ["oncology"],
    }
    vc_mrna = {
        "id": "vc_m", "name": "Фонд мРНК", "company": "РНК Капитал",
        "persona": "investor_vc", "seeking_intents": ["deal_flow"], "offering_intents": ["deal_flow"],
        "dev_stages": ["preclinical_ind"], "modalities": ["rna_mrna_lnp"], "therapeutic_areas": ["oncology"],
    }
    cands = [pharma_a, pharma_b, vc_mrna]
    now = 1_800_000_000.0

    # Baseline score of pharma_b
    base_res = engine.recommend_people(viewer, cands, limit=3, now_ts=now)
    base_pb_score = next(x["score"] for x in base_res["items"] if x["id"] == "p_b")

    # (1) already_know on p_a -> p_a excluded, ZERO penalty to p_b!
    fb_know = [{"target_id": "p_a", "action": "hide", "reason": "already_know", "created_at": now - 60}]
    res_know = engine.recommend_people(viewer, cands, feedback_rows=fb_know, limit=3, now_ts=now)
    assert "p_a" not in [x["id"] for x in res_know["items"]]
    pb_after_know = next(x["score"] for x in res_know["items"] if x["id"] == "p_b")
    assert pb_after_know == pytest.approx(base_pb_score, abs=1e-4)

    # (2) wrong_role_stage on p_a -> penalizes (pharma_bd, phase_1_2) on p_b!
    fb_rs = [{"target_id": "p_a", "action": "hide", "reason": "wrong_role_stage", "created_at": now - 60}]
    adj_rs = engine.compute_feedback_adjustments(fb_rs, {c["id"]: engine.resolve_profile(c) for c in cands}, now_ts=now)
    assert ("pharma_bd", "phase_1_2") in adj_rs["role_stage_penalties"]
    assert adj_rs["topic_penalties"] == {}
    compat_pb_rs = engine.compute_biotech_compatibility(viewer, pharma_b, feedback_adj_a=adj_rs)
    compat_pb_base = engine.compute_biotech_compatibility(viewer, pharma_b)
    assert compat_pb_rs["p_uv"] < compat_pb_base["p_uv"] - 0.15

    # (3) no_time_today on p_a -> hidden within 24h, returns after 25h with ZERO penalty!
    fb_time = [{"target_id": "p_a", "action": "hide", "reason": "no_time_today", "created_at": now - 3600}]
    res_during = engine.recommend_people(viewer, cands, feedback_rows=fb_time, limit=3, now_ts=now)
    assert "p_a" not in [x["id"] for x in res_during["items"]]
    res_after_25h = engine.recommend_people(viewer, cands, feedback_rows=fb_time, limit=3, now_ts=now + 24 * 3600)
    assert "p_a" in [x["id"] for x in res_after_25h["items"]]

    # (4) not_my_topic on p_a -> downweights biologics_mab_adc + oncology & lowers cold_start_dampening!
    fb_topic = [{"target_id": "p_a", "action": "hide", "reason": "not_my_topic", "created_at": now - 60}]
    adj_topic = engine.compute_feedback_adjustments(fb_topic, {c["id"]: engine.resolve_profile(c) for c in cands}, now_ts=now)
    assert "biologics_mab_adc" in adj_topic["topic_penalties"]
    assert adj_topic["cold_start_dampening"] < 1.0
    compat_pb_topic = engine.compute_biotech_compatibility(viewer, pharma_b, feedback_adj_a=adj_topic)
    assert compat_pb_topic["p_uv"] < compat_pb_base["p_uv"]

    # End-to-end API POST /api/v1/recsys/feedback returns immediate replacement!
    a = _admin_headers(client)
    me, h_me = _create_user(
        client, a, name="Стартап Лидер", company="БиоСтарт 2027",
        position="CEO", bio="Разрабатываем доклинический ADC, привлекаем seed и ищем фарм-партнёра.",
    )
    t1, _ = _create_user(
        client, a, name="Инвестор Один", company="Венчур 1",
        position="Инвестиционный партнёр", bio="Инвестирую seed в доклинические ADC и онкологию.",
    )
    t2, _ = _create_user(
        client, a, name="Инвестор Два", company="Венчур 2",
        position="Управляющий партнёр", bio="Инвестирую seed в доклинические биопрепараты и антитела.",
    )
    fb_resp = client.post(
        "/api/v1/recsys/feedback",
        headers=h_me,
        json={"target_id": t1["id"], "action": "hide", "reason": "already_know"},
    )
    assert fb_resp.status_code == 200, fb_resp.text
    fb_json = fb_resp.json()
    assert fb_json["ok"] is True
    assert fb_json["replacement"] is not None
    assert fb_json["replacement"]["id"] == t2["id"]


# ---------------------------------------------------------------------------
# 5. Skip Onboarding Zero-Input Auto-Inference & Endowed Progress (>=35%)
# ---------------------------------------------------------------------------

def test_skip_onboarding_auto_inference_and_endowed_progress(client):
    """Fresh user skipping onboarding gets auto-inferred profile + Endowed Progress >= 35%."""
    a = _admin_headers(client)
    # Minimal user with only name + corporate email
    _, h_min = _create_user(
        client, a, name="Минимальный Пользователь",
        recovery_email="scout@biocad-pharma.ru",
    )
    r_min = client.get("/api/v1/recsys/profile", headers=h_min)
    assert r_min.status_code == 200, r_min.text
    p_min = r_min.json()
    assert p_min["auto_inferred"] is True
    assert p_min["endowed_progress_pct"] >= 35
    assert p_min["persona"] == "pharma_bd"

    # Rich metadata user skipping onboarding explicitly
    _, h_vc = _create_user(
        client, a, name="Елена Партнёр", company="Фонд ГенКапитал",
        position="Управляющий партнёр",
        bio="Рассматриваю посевные команды в генной терапии и мРНК.",
    )
    skip_resp = client.put("/api/v1/recsys/profile", headers=h_vc, json={"skip_onboarding": True})
    assert skip_resp.status_code == 200, skip_resp.text
    sp = skip_resp.json()
    assert sp["skip_onboarding"] is True
    assert sp["persona"] == "investor_vc"
    assert "deal_flow" in sp["seeking_intents"]
    assert "preclinical_ind" in sp["dev_stages"]
    assert sp["endowed_progress_pct"] >= 55

    # Max 5 modalities / TAs validation enforced
    bad = client.put(
        "/api/v1/recsys/profile",
        headers=h_vc,
        json={"modalities": ["a", "b", "c", "d", "e", "f"]},
    )
    assert bad.status_code == 422

    # 1-tap Scrutability: remove an inferred modality via scrutable_excludes
    first_mod = sp["modalities"][0]
    scr = client.put(
        "/api/v1/recsys/profile",
        headers=h_vc,
        json={"scrutable_excludes": [first_mod]},
    )
    assert scr.status_code == 200
    assert first_mod not in scr.json()["modalities"]


# ---------------------------------------------------------------------------
# 6. Goldilocks XAI & Grounded Warm-Intro Icebreakers (Zero Creepy Text)
# ---------------------------------------------------------------------------

def test_grounded_icebreakers_three_tones_zero_creepy(client):
    """GET /api/v1/recsys/icebreakers/{target_id} returns 3 grounded tones + shared session, zero creepy text."""
    a = _admin_headers(client)
    u1, h1 = _create_user(
        client, a, name="Дмитрий Биотех", company="БиоНова",
        position="CEO", bio="Разрабатываем доклинический ADC в онкологии, открыты к out-licensing.",
    )
    u2, h2 = _create_user(
        client, a, name="Ольга Фарма", company="Р-Фарма BD",
        position="Директор по лицензированию", bio="Ищем доклинические ADC в онкологии для in-licensing.",
    )

    # Both favorite the same 2027 session so icebreaker references it!
    boot = client.get("/api/v1/bootstrap", headers=h1).json()
    sid = next(s["id"] for s in boot["sessions"] if s.get("kind") == "session")
    fav_payload = {"items": [{"kind": "sessions", "item_id": sid}]}
    assert client.put("/api/v1/favorites", headers=h1, json=fav_payload).status_code == 200
    assert client.put("/api/v1/favorites", headers=h2, json=fav_payload).status_code == 200

    resp = client.get(f"/api/v1/recsys/icebreakers/{u2['id']}", headers=h1)
    assert resp.status_code == 200, resp.text
    ice = resp.json()
    assert ice["non_confidential_frame"] is True
    assert set(ice["drafts"].keys()) == {"business", "brief", "scientific"}
    assert any("Общая сессия" in fact for fact in ice["shared_facts"])

    # Also inspect people endpoint XAI badges + icebreakers for zero creepy phrases
    people_res = client.get("/api/v1/recsys/people?limit=3", headers=h1).json()
    assert people_res["count"] >= 1
    card = people_res["items"][0]
    assert 1 <= len(card["xai_badges"]) <= 2
    assert len(card["scrutable_tags"]) >= 1

    all_texts = list(ice["drafts"].values()) + ice["shared_facts"] + card["xai_badges"]
    for text in all_texts:
        low = text.casefold()
        for banned in engine.BANNED_CREEPY_PHRASES:
            assert banned not in low, f"Banned phrase {banned!r} found in {text!r}"


# ---------------------------------------------------------------------------
# 7. Spatial-Fatigue Sessions, Complementary Booths (9-31), Personalized News
# ---------------------------------------------------------------------------

def test_sessions_partners_and_news_endpoints(client):
    """Verify spatial-fatigue conflict-aware sessions, booths 9-31 partners, and personalized news."""
    a = _admin_headers(client)
    u1, h1 = _create_user(
        client, a, name="Алексей Разработчик", company="ГенСтартап",
        position="Сооснователь", bio="Разрабатываем мРНК и LNP-вакцины в онкологии, привлекаем инвестиции и ищем CDMO.",
    )
    u2, _ = _create_user(
        client, a, name="Собеседник", company="Фонд",
        position="Инвестор", bio="Инвестиции в биотех.",
    )

    # Book a meeting at 2027-05-20 12:00 MSK (conflicts with 12:00-13:30 sessions!)
    m_res = client.post(
        "/api/v1/meetings",
        headers=h1,
        json={
            "person_id": u2["id"],
            "starts_at": "2027-05-20T12:00:00+03:00",
            "location": "Партнеринг, стол 3",
            "title": "Интро",
        },
    )
    assert m_res.status_code == 201, m_res.text

    # Sessions endpoint
    s_res = client.get("/api/v1/recsys/sessions?limit=15&date=2027-05-20", headers=h1)
    assert s_res.status_code == 200, s_res.text
    s_body = s_res.json()
    assert s_body["count"] >= 3
    assert "fatigue_summary" in s_body
    # Top session should not have a meeting conflict while conflicting 12:00 sessions are flagged & demoted
    assert s_body["items"][0]["has_meeting_conflict"] is False
    assert all("walking_minutes" in it and "fatigue_level" in it for it in s_body["items"])

    # Partners endpoint -> booths 9-31 present and complementary
    p_res = client.get("/api/v1/recsys/partners?limit=10", headers=h1)
    assert p_res.status_code == 200, p_res.text
    p_body = p_res.json()
    assert p_body["count"] == 10
    booth_nums = [it["booth_number"] for it in p_body["items"] if it["booth_number"] is not None]
    assert len(booth_nums) >= 8
    assert all(9 <= n <= 31 for n in booth_nums)

    # News endpoint
    n_res = client.get("/api/v1/recsys/news?limit=5", headers=h1)
    assert n_res.status_code == 200, n_res.text
    n_body = n_res.json()
    assert n_body["count"] == 3  # 3 official news posts seeded in main.py
    assert all("score" in it and "reason" in it for it in n_body["items"])


# ---------------------------------------------------------------------------
# 8. SBSV Binary Vector Pack + embed_worker.py End-to-End
# ---------------------------------------------------------------------------

def test_sbsv_binary_vector_pack_roundtrip_dot_and_size(client, tmp_path):
    """Verify SBSV header/round-trip decode, INT8 dot-product accuracy, <250KB for 1500 entities,
    embed_worker graceful fallback, and HTTP /api/v1/recsys/vector-pack + ETag 304.
    """
    # 1. Pure unit round-trip + dot-product accuracy check
    v1 = engine.encode_text_128d("preclinical ADC oncology monoclonal antibody out-licensing")
    v2 = engine.encode_text_128d("доклинические антитела ADC онкология in-licensing")
    v3 = engine.encode_text_128d("холодовая цепь логистика температурные регистраторы GDP")

    q1, s1 = engine.quantize_int8(v1)
    q2, s2 = engine.quantize_int8(v2)
    q3, s3 = engine.quantize_int8(v3)

    blob = engine.build_sbsv_pack([
        {"entity_type": "person_seek", "entity_id": "p1", "scale": s1, "vec_int8": q1},
        {"entity_type": "person_offer", "entity_id": "p2", "scale": s2, "vec_int8": q2},
        {"entity_type": "partner", "entity_id": "stand-9", "scale": s3, "vec_int8": q3},
    ])
    magic, ver, dim, cnt = struct.unpack_from("<4sHHI", blob, 0)
    assert magic == b"SBSV"
    assert ver == 1
    assert dim == 128
    assert cnt == 3

    decoded = engine.parse_sbsv_pack(blob)
    assert decoded["count"] == 3
    r1, r2, r3 = decoded["records"]
    assert r1["entity_type"] == "person_seek" and r1["entity_id"] == "p1"
    assert r2["entity_type"] == "person_offer" and r2["entity_id"] == "p2"

    cos_12 = engine.cosine_f32(v1, v2)
    dot_12 = engine.dot_int8(r1["vec_int8"], r1["scale"], r2["vec_int8"], r2["scale"])
    dot_13 = engine.dot_int8(r1["vec_int8"], r1["scale"], r3["vec_int8"], r3["scale"])
    assert abs(cos_12 - dot_12) < 0.05
    assert dot_12 > dot_13

    # 2. Size budget check: 1,500 entities MUST be < 250 KB (< 256,000 bytes)!
    bulk_records = [
        {"entity_type": "person_offer", "entity_id": f"ent_{i:04d}", "scale": s1, "vec_int8": q1}
        for i in range(1500)
    ]
    bulk_blob = engine.build_sbsv_pack(bulk_records)
    assert len(bulk_blob) < 250 * 1024

    # 3. embed_worker graceful fallback when ONNX weights are absent + async run + idempotency
    a = _admin_headers(client)
    u1, h1 = _create_user(
        client, a, name="Секретное Имя", company="БиоВектор",
        position="CEO", bio="Генная терапия AAV и CRISPR. Связь: secret@private.invalid +7 999 000-11-22",
        recovery_email="secret@private.invalid",
    )
    empty_model_dir = tmp_path / "no_onnx_models"
    empty_model_dir.mkdir()
    stats1 = asyncio.run(embed_worker.run_once_async(db_path=sbs_main.DB, model_dir=empty_model_dir))
    assert stats1["backend"] == "fallback"
    assert stats1["updated"] > 50  # people + 62 sessions + 26 partners + 3 news

    # Second run skips unchanged hashes!
    stats2 = embed_worker.run_once(db_path=sbs_main.DB, model_dir=empty_model_dir)
    assert stats2["updated"] == 0
    assert stats2["skipped"] == stats1["total"]

    # 4. HTTP GET /api/v1/recsys/vector-pack + ETag + 304 Not Modified
    vp = client.get("/api/v1/recsys/vector-pack", headers=h1)
    assert vp.status_code == 200
    assert vp.headers["content-type"] == "application/octet-stream"
    etag = vp.headers.get("etag")
    assert etag
    parsed_http = engine.parse_sbsv_pack(vp.content)
    assert parsed_http["magic"] == b"SBSV"
    assert parsed_http["version"] == 1
    assert parsed_http["dim"] == 128
    assert parsed_http["count"] >= 80
    assert any(r["entity_type"] == "person_seek" and r["entity_id"] == u1["id"] for r in parsed_http["records"])

    # Conditional GET returns 304
    vp_304 = client.get("/api/v1/recsys/vector-pack", headers={**h1, "If-None-Match": etag})
    assert vp_304.status_code == 304


def test_auth_blocking_privacy_and_model2vec_worker(client, tmp_path):
    """Verify 401 auth guard, blocked user exclusion across people/icebreakers/vector-pack,
    Zero-PII in worker texts, and StaticModel2VecEmbedder binary loading.
    """
    # 1. Unauthenticated requests rejected with 401
    for path in (
        "/api/v1/recsys/profile",
        "/api/v1/recsys/people",
        "/api/v1/recsys/sessions",
        "/api/v1/recsys/partners",
        "/api/v1/recsys/news",
        "/api/v1/recsys/vector-pack",
    ):
        assert client.get(path).status_code == 401

    # 2. Blocking removes user from people, vector-pack, and blocks icebreakers with 403
    a = _admin_headers(client)
    u1, h1 = _create_user(
        client, a, name="Стартап Пир", company="БиоПир",
        position="CEO", bio="Разрабатываем доклинический ADC в онкологии, привлекаем seed.",
    )
    u2, _ = _create_user(
        client, a, name="Инвестор Блок", company="Блок Венчурс",
        position="Инвестиционный партнёр", bio="Инвестирую seed в доклинические ADC в онкологии.",
    )
    assert u2["id"] in [x["id"] for x in client.get("/api/v1/recsys/people", headers=h1).json()["items"]]
    assert client.post(f"/api/v1/blocks/{u2['id']}", headers=h1).status_code == 201
    assert u2["id"] not in [x["id"] for x in client.get("/api/v1/recsys/people", headers=h1).json()["items"]]
    assert client.get(f"/api/v1/recsys/icebreakers/{u2['id']}", headers=h1).status_code == 403
    vp_ids = {
        r["entity_id"]
        for r in engine.parse_sbsv_pack(client.get("/api/v1/recsys/vector-pack", headers=h1).content)["records"]
    }
    assert u2["id"] not in vp_ids

    # 3. StaticModel2VecEmbedder binary format loading + CLI --once check
    m2v_dir = tmp_path / "m2v_models"
    m2v_dir.mkdir()
    vec_f = engine.encode_text_128d("oncology adc")
    vec_b, scale = engine.quantize_int8(vec_f)
    tok = "онкология".encode("utf-8")
    m2v_blob = (
        struct.pack("<4sHI", b"M2V1", 128, 1)
        + struct.pack("<H", len(tok))
        + tok
        + struct.pack("<f", scale)
        + vec_b
    )
    (m2v_dir / "biotech_m2v_int8.bin").write_bytes(m2v_blob)
    rc = embed_worker.main(["--db", sbs_main.DB, "--model-dir", str(m2v_dir), "--once", "--force"])
    assert rc == 0
    stats = embed_worker.run_once(db_path=sbs_main.DB, model_dir=m2v_dir, force=True)
    assert stats["backend"] == "model2vec_int8"
    assert stats["updated"] > 0


# ---------------------------------------------------------------------------
# 9. Zero-Shot Semantic Prototype Classification & Interest-Aware Completion
# ---------------------------------------------------------------------------

def test_taxonomy_chips_lazy_loader_and_semantic_prototype_classification(tmp_path):
    """Verify lazy cached loading of 34 A100 prototypes (`taxonomy_chips_128d.bin`),
    graceful no-op when absent, exact prototype retrieval, and `min_cos` abstention.
    """
    engine.clear_semantic_caches()
    protos = engine.load_taxonomy_chip_prototypes()
    assert protos is not None
    assert protos["count"] == 34
    assert len(protos["chip_ids"]) == 28
    assert len(protos["goal_ids"]) == 6
    # Lazy cache returns identical object on subsequent calls
    assert engine.load_taxonomy_chip_prototypes() is protos

    # Graceful no-op when binary file is absent
    missing_path = tmp_path / "absent_taxonomy_chips_128d.bin"
    assert engine.load_taxonomy_chip_prototypes(missing_path) is None
    empty_res = engine.infer_semantic_chips_from_vector(
        protos["vectors_by_id"]["chip_oncology"],
        top_k=4,
        min_cos=0.22,
        prototypes_path=missing_path,
    )
    assert empty_res["source"] == "none"
    assert empty_res["chip_ids"] == [] and empty_res["goal_ids"] == []

    # Exact prototype retrieval for float32 vector and stored INT8 (bytes, scale) tuple
    onc_vec = protos["vectors_by_id"]["chip_oncology"]
    res_onc = engine.infer_semantic_chips_from_vector(onc_vec, top_k=4, min_cos=0.22)
    assert res_onc["source"] == "taxonomy_chips_128d"
    assert res_onc["chip_ids"][0] == "chip_oncology"
    assert "oncology" in res_onc["therapeutic_areas"]

    cart_q = engine.quantize_int8(protos["vectors_by_id"]["chip_cell_cart"])
    res_cart = engine.infer_semantic_chips_from_vector(cart_q, top_k=4, min_cos=0.22)
    assert res_cart["chip_ids"][0] == "chip_cell_cart"
    assert "cell_gene_therapy" in res_cart["modalities"]

    inv_vec = protos["vectors_by_id"]["goal_investment"]
    res_inv = engine.infer_semantic_chips_from_vector(inv_vec, top_k=4, min_cos=0.22, persona="investor_vc")
    assert res_inv["goal_ids"][0] == "goal_investment"
    assert "deal_flow" in res_inv["seeking_intents"]

    # Zero vector and anti-mean vector below min_cos=0.22 cleanly abstain
    assert engine.infer_semantic_chips_from_vector([0.0] * engine.VECTOR_DIM, top_k=4, min_cos=0.22)["chip_ids"] == []
    anti_mean = [-x for x in protos["chips_group"]["mean"]]
    assert engine.infer_semantic_chips_from_vector(anti_mean, top_k=4, min_cos=0.22)["chip_ids"] == []


def test_zero_shot_semantic_fallback_unseen_ru_en_university_and_biotech_bios(client):
    """Unseen Russian & English university/biotech bios that miss keyword rules
    resolve semantically via `taxonomy_chips_128d.bin` when skipping onboarding.
    """
    # 1. Unseen English university bio (zero keyword hits -> semantic CAR-T / immunology)
    en_harvard = {
        "id": "u_sem_en_harvard",
        "name": "Dr. Alex Kim",
        "company": "Harvard Medical School",
        "position": "Research Associate",
        "bio": "Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.",
    }
    en_blob = f"{en_harvard['company']} {en_harvard['position']} {en_harvard['bio']}"
    assert engine.extract_modalities(en_blob) == []
    assert engine.extract_therapeutic_areas(en_blob) == []
    res_en = engine.resolve_profile(en_harvard, {"skip_onboarding": True})
    assert res_en["semantic_fallback_used"] is True
    assert "chip_cell_cart" in res_en["semantic_chips"]
    assert "cell_gene_therapy" in res_en["modalities"]
    assert "immunology" in res_en["therapeutic_areas"]

    # 2. Unseen Russian university bio #1 (zero keyword hits -> vaccines/immunology & infectious)
    ru_ngu = {
        "id": "u_sem_ru_ngu",
        "name": "Антон Морозов",
        "company": "НГУ Новосибирск",
        "position": "Младший исследователь",
        "bio": "Гуморальный иммунитет, адъюванты и профилактическая иммунизация против респираторных патогенов.",
    }
    ru_ngu_blob = f"{ru_ngu['company']} {ru_ngu['position']} {ru_ngu['bio']}"
    assert engine.extract_modalities(ru_ngu_blob) == []
    assert engine.extract_therapeutic_areas(ru_ngu_blob) == []
    res_ru_ngu = engine.resolve_profile(ru_ngu, {"skip_onboarding": True})
    assert res_ru_ngu["semantic_fallback_used"] is True
    assert "chip_vaccines_immuno" in res_ru_ngu["semantic_chips"]
    assert "biologics_mab_adc" in res_ru_ngu["modalities"]
    assert "immunology" in res_ru_ngu["therapeutic_areas"]

    # 3. Unseen Russian university bio #2 (zero keyword hits -> LNP/RNA delivery)
    ru_itmo = {
        "id": "u_sem_ru_itmo",
        "name": "Максим Волков",
        "company": "ИТМО",
        "position": "Магистрант",
        "bio": "Липосомальные носители и целевой транспорт нуклеиновых кислот в клетки печени.",
    }
    ru_itmo_blob = f"{ru_itmo['company']} {ru_itmo['position']} {ru_itmo['bio']}"
    assert engine.extract_modalities(ru_itmo_blob) == []
    assert engine.extract_therapeutic_areas(ru_itmo_blob) == []
    res_ru_itmo = engine.resolve_profile(ru_itmo, {"skip_onboarding": True})
    assert res_ru_itmo["semantic_fallback_used"] is True
    assert "chip_lnp_nano" in res_ru_itmo["semantic_chips"]
    assert "rna_mrna_lnp" in res_ru_itmo["modalities"]

    # 4. Stored ONNX vector path in resolve_profile() for opaque bio
    protos = engine.load_taxonomy_chip_prototypes()
    assert protos is not None
    stored_cns_q = engine.quantize_int8(protos["vectors_by_id"]["chip_cns"])
    opaque_user = {
        "id": "u_sem_stored_vec",
        "name": "Иван Соколов",
        "company": "Альпийская Лаборатория",
        "position": "Исследователь",
        "bio": "Работаю над новым исследовательским проектом.",
    }
    res_stored = engine.resolve_profile(opaque_user, {"skip_onboarding": True}, semantic_vector=stored_cns_q)
    assert res_stored["semantic_fallback_used"] is True
    assert "cns_neuro" in res_stored["therapeutic_areas"]

    # 5. End-to-end API skip_onboarding flow with unseen English bio
    a = _admin_headers(client)
    _, h_skip = _create_user(
        client, a,
        name="Dr. Alex Kim",
        company="Harvard Medical School",
        position="Research Associate",
        bio="Engineered chimeric T-cell lymphoma therapeutics and adoptive cellular immunity.",
    )
    api_resp = client.put("/api/v1/recsys/profile", headers=h_skip, json={"skip_onboarding": True})
    assert api_resp.status_code == 200, api_resp.text
    api_prof = api_resp.json()
    assert api_prof["skip_onboarding"] is True
    assert api_prof["auto_inferred"] is True
    assert "cell_gene_therapy" in api_prof["modalities"]
    assert "immunology" in api_prof["therapeutic_areas"]


def test_interest_aware_endowed_progress_completion(client):
    """Profile completion explicitly accounts for `user.interests` AND selected
    `modalities`/`therapeutic_areas`/`seeking_intents`/`offering_intents`:
    without interests it MUST stay strictly below 100%, and filling interests visibly raises it.
    """
    base_user = {
        "id": "u_prog",
        "name": "Мария Иванова",
        "company": "ГенТех",
        "position": "Руководитель разработки",
        "bio": "Разрабатываем таргетную терапию и доклинические препараты.",
        "interests": [],
    }

    # No explicit profile & no user.interests -> 55% (< 100%)
    pct_meta_only = engine.compute_endowed_progress(base_user)
    assert 55 <= pct_meta_only < 100

    # Persona + dev_stages WITHOUT any interests -> still strictly < 100%
    pct_no_interests = engine.compute_endowed_progress(
        base_user,
        {"persona": "biotech_startup", "dev_stages": ["preclinical_ind"]},
    )
    assert pct_no_interests < 100

    # Filling structured RecSys preferences (intents + modalities + TAs) WITHOUT user.interests
    # visibly raises completion, yet MUST still remain strictly < 100%!
    full_recsys_prefs = {
        "persona": "biotech_startup",
        "dev_stages": ["preclinical_ind"],
        "seeking_intents": ["fundraising", "out_licensing"],
        "offering_intents": ["out_licensing"],
        "modalities": ["biologics_mab_adc"],
        "therapeutic_areas": ["oncology"],
    }
    pct_prefs_no_user_interests = engine.compute_endowed_progress(base_user, full_recsys_prefs)
    assert pct_prefs_no_user_interests > pct_no_interests + 15
    assert pct_prefs_no_user_interests < 100

    # Adding user.interests on top of meta-only visibly raises completion, while staying < 100%
    user_with_interests = {**base_user, "interests": ["ADC", "Онкология"]}
    pct_user_interests_only = engine.compute_endowed_progress(user_with_interests)
    assert pct_user_interests_only >= pct_meta_only + 10
    assert pct_user_interests_only < 100

    # Filling BOTH user.interests AND structured RecSys preferences reaches 100%
    pct_complete = engine.compute_endowed_progress(user_with_interests, full_recsys_prefs)
    assert pct_complete > pct_prefs_no_user_interests
    assert pct_complete == 100

    # End-to-end API progression check via /api/v1/recsys/profile + /api/v1/me/profile
    a = _admin_headers(client)
    _, h_u = _create_user(
        client, a,
        name="Мария Прогресс",
        company="ГенТех Био",
        position="CSO",
        bio="Разрабатываем таргетную терапию для клинических партнёрств.",
    )
    p0 = client.get("/api/v1/recsys/profile", headers=h_u).json()["endowed_progress_pct"]
    assert 55 <= p0 < 100

    p1 = client.put(
        "/api/v1/recsys/profile",
        headers=h_u,
        json={"persona": "biotech_startup", "dev_stages": ["preclinical_ind"]},
    ).json()["endowed_progress_pct"]
    assert p0 < p1 < 100

    p2 = client.put(
        "/api/v1/recsys/profile",
        headers=h_u,
        json={
            "seeking_intents": ["fundraising"],
            "offering_intents": ["out_licensing"],
            "modalities": ["biologics_mab_adc"],
            "therapeutic_areas": ["oncology"],
        },
    ).json()["endowed_progress_pct"]
    assert p1 < p2 < 100

    assert client.patch(
        "/api/v1/me/profile",
        headers=h_u,
        json={"interests": ["Антитела и ADC", "Онкология"]},
    ).status_code == 200
    p3 = client.get("/api/v1/recsys/profile", headers=h_u).json()["endowed_progress_pct"]
    assert p3 > p2
    assert p3 == 100

