"""Standalone pytest suite for MSS modules: polls/Q&A/ratings, 23 exhibitors & round-robin booking, and HMAC QR."""
from __future__ import annotations

import base64
import hashlib
import json
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import partners_router  # noqa: E402
import polls_router  # noqa: E402
import qr_router  # noqa: E402


EXPECTED_OFFICIAL_EXHIBITORS = {
    9: "ТД ХИММЕД",
    10: "Eminence",
    11: "Компания Хеликон",
    12: "ДИАЭМ",
    13: "BioEngine",
    14: "Озон фармацевтика / Мабскейл",
    15: "Физлабприбор",
    16: "Лакопа",
    17: "Артбиолент",
    18: "АстраЗенека",
    19: "Генериум",
    20: "Биолайн",
    21: "НИИ ХимРар",
    22: "Биомирикс",
    23: "Владисарт",
    24: "Биолабмикс",
    25: "Компания Пущинские Лаборатории",
    26: "АлианБио",
    27: "Гринвэн",
    28: "Техноинфо",
    29: "Фармсервис",
    30: "БМК Групп",
    31: "Информац. партнер",
}


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@pytest.fixture
def env(tmp_path, monkeypatch):
    """Build an isolated SQLite DB + FastAPI app mounting polls, partners, and QR routers."""
    monkeypatch.setenv("SBS_SECRET", "test-sbs-2027-hmac-secret-key-xyz")
    monkeypatch.delenv("SBS_QR_SECRET", raising=False)
    db_path = tmp_path / "mss_test.sqlite3"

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
                csrf TEXT
            );
            CREATE TABLE meetings (
                id TEXT PRIMARY KEY,
                owner_id TEXT REFERENCES people(id),
                person_id TEXT REFERENCES people(id),
                starts_at TEXT,
                location TEXT,
                title TEXT,
                status TEXT
            );
            CREATE TABLE blocks (
                blocker_id TEXT REFERENCES people(id),
                blocked_id TEXT REFERENCES people(id),
                created_at TEXT NOT NULL,
                PRIMARY KEY (blocker_id, blocked_id)
            );
            """
        )

    prev_polls_db = polls_router._db_fn
    prev_partners_db = partners_router._db_fn
    prev_qr_db = qr_router._db_fn

    polls_router.init_tables(test_db)
    partners_router.init_tables(test_db)
    qr_router.init_tables(test_db)

    app = FastAPI(title="SBS MSS Modules Test App")
    app.include_router(polls_router.router)
    app.include_router(partners_router.router)
    app.include_router(qr_router.router)

    def create_user(
        uid: str,
        name: str,
        role: str = "attendee",
        company: str = "Sirius Bio",
        position: str = "BD Director",
    ) -> dict:
        token = secrets.token_urlsafe(32)
        csrf = secrets.token_urlsafe(32)
        with test_db() as conn:
            conn.execute(
                "INSERT INTO people(id, name, role, company, position, active, deleted) VALUES(?, ?, ?, ?, ?, 1, 0)",
                (uid, name, role, company, position),
            )
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf) VALUES(?, ?, ?, 'api', ?)",
                (_sha256(token), uid, time.time() + 3600, _sha256(csrf)),
            )
        return {
            "id": uid,
            "name": name,
            "role": role,
            "headers": {"Authorization": f"Bearer {token}"},
        }

    def create_admin_cookie(uid: str) -> tuple[str, str]:
        web_token = secrets.token_urlsafe(32)
        csrf = secrets.token_urlsafe(32)
        with test_db() as conn:
            conn.execute(
                "INSERT INTO tokens(hash, person_id, expires, kind, csrf) VALUES(?, ?, ?, 'web', ?)",
                (_sha256(web_token), uid, time.time() + 3600, _sha256(csrf)),
            )
        return web_token, csrf

    alice = create_user("u_alice", "Алиса Иванова", "attendee", "BioNext", "VP Business Development")
    bob = create_user("u_bob", "Борис Смирнов", "attendee", "OncoLab", "Head of R&D")
    charlie = create_user("u_charlie", "Чарли Петров", "attendee", "MedVC", "Principal")
    admin_user = create_user("u_admin", "Организатор", "admin", "Университет Сириус", "Организатор")
    viewer_user = create_user("u_viewer", "Наблюдатель", "viewer", "Университет Сириус", "Наблюдатель")

    with TestClient(app) as client:
        yield {
            "client": client,
            "db": test_db,
            "alice": alice,
            "bob": bob,
            "charlie": charlie,
            "admin": admin_user,
            "viewer": viewer_user,
            "create_admin_cookie": create_admin_cookie,
        }

    polls_router._db_fn = prev_polls_db
    partners_router._db_fn = prev_partners_db
    qr_router._db_fn = prev_qr_db


# ---------------------------------------------------------------------------
# 1. Polls, Voting Percentages, Admin Poll Creation
# ---------------------------------------------------------------------------


def test_polls_preseeded_voting_idempotency_and_percentages(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]
    h_charlie = env["charlie"]["headers"]

    # Auth required
    assert client.get("/api/v1/polls").status_code == 401

    res = client.get("/api/v1/polls", headers=h_alice)
    assert res.status_code == 200
    body = res.json()
    assert body["total"] == 3
    assert len(body["polls"]) == 3

    poll = body["polls"][0]
    poll_id = poll["id"]
    opt0, opt1 = poll["options"][0]["id"], poll["options"][1]["id"]
    assert poll["total_votes"] == 0
    assert poll["user_vote_option_id"] is None
    assert all(o["percentage"] == 0.0 for o in poll["options"])

    # Alice votes for opt0
    v1 = client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_alice, json={"option_id": opt0})
    assert v1.status_code == 200
    p1 = v1.json()
    assert p1["total_votes"] == 1
    assert p1["user_vote_option_id"] == opt0
    by_id = {o["id"]: o for o in p1["options"]}
    assert by_id[opt0]["votes"] == 1 and by_id[opt0]["percentage"] == 100.0
    assert by_id[opt1]["votes"] == 0 and by_id[opt1]["percentage"] == 0.0

    # Idempotent repeat vote does NOT double-count
    v1_repeat = client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_alice, json={"option_id": opt0})
    assert v1_repeat.status_code == 200
    assert v1_repeat.json()["total_votes"] == 1

    # Bob votes for opt1 -> 50% / 50%
    v2 = client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_bob, json={"option_id": opt1})
    assert v2.status_code == 200
    p2 = v2.json()
    assert p2["total_votes"] == 2
    assert p2["user_vote_option_id"] == opt1
    by_id = {o["id"]: o for o in p2["options"]}
    assert by_id[opt0]["percentage"] == 50.0
    assert by_id[opt1]["percentage"] == 50.0

    # Alice switches vote to opt1 -> 0% / 100%
    v1_switch = client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_alice, json={"option_id": opt1})
    assert v1_switch.status_code == 200
    p_sw = v1_switch.json()
    assert p_sw["total_votes"] == 2
    assert p_sw["user_vote_option_id"] == opt1
    by_id = {o["id"]: o for o in p_sw["options"]}
    assert by_id[opt0]["votes"] == 0 and by_id[opt0]["percentage"] == 0.0
    assert by_id[opt1]["votes"] == 2 and by_id[opt1]["percentage"] == 100.0

    # Charlie votes opt0 -> 33.3% / 66.7%
    v3 = client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_charlie, json={"option_id": opt0})
    assert v3.status_code == 200
    by_id = {o["id"]: o for o in v3.json()["options"]}
    assert by_id[opt0]["percentage"] == 33.3
    assert by_id[opt1]["percentage"] == 66.7

    # Invalid poll / option -> 404
    assert client.post(f"/api/v1/polls/{poll_id}/vote", headers=h_alice, json={"option_id": "nonexistent"}).status_code == 404
    assert client.post("/api/v1/polls/missing-poll/vote", headers=h_alice, json={"option_id": opt0}).status_code == 404


def test_admin_poll_creation_auth_modes(env):
    client = env["client"]
    payload = {
        "question": "Нужна ли дополнительная сессия по регуляторике ЕАЭС?",
        "description": "Экспресс-опрос оргкомитета",
        "options": ["Да, обязательно", "Нет, достаточно текущих", "Интересен формат круглого стола"],
    }

    # Unauthenticated -> 401; regular attendee -> 403
    assert client.post("/api/v1/admin/polls", json=payload).status_code == 401
    assert client.post("/api/v1/admin/polls", headers=env["alice"]["headers"], json=payload).status_code == 403

    # Admin via Bearer token -> 201
    created = client.post("/api/v1/admin/polls", headers=env["admin"]["headers"], json=payload)
    assert created.status_code == 201
    poll = created.json()
    assert poll["question"] == payload["question"]
    assert len(poll["options"]) == 3
    assert poll["total_votes"] == 0

    # Admin via web cookie + CSRF -> 201 (and missing CSRF -> 403)
    web_tok, csrf = env["create_admin_cookie"](env["admin"]["id"])
    client.cookies.set(polls_router.COOKIE_NAME, web_tok)
    assert client.post("/api/v1/admin/polls", json=payload).status_code == 403
    cookie_ok = client.post(
        "/api/v1/admin/polls",
        headers={"X-CSRF-Token": csrf},
        json={**payload, "question": "Второй опрос через cookie-сессию"},
    )
    assert cookie_ok.status_code == 201
    client.cookies.clear()

    # Viewer cookie cannot create polls
    v_tok, v_csrf = env["create_admin_cookie"](env["viewer"]["id"])
    client.cookies.set(polls_router.COOKIE_NAME, v_tok)
    assert client.post("/api/v1/admin/polls", headers={"X-CSRF-Token": v_csrf}, json=payload).status_code == 403
    client.cookies.clear()

    # Poll count increased from 3 to 5
    assert client.get("/api/v1/polls", headers=env["alice"]["headers"]).json()["total"] == 5


# ---------------------------------------------------------------------------
# 2. Session Q&A (Sanitization, Upvote Toggle, Ordering) & Session Ratings 1-5
# ---------------------------------------------------------------------------


def test_session_qa_sanitization_upvotes_and_sorting(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]
    h_charlie = env["charlie"]["headers"]
    sid = "s-2027-03"

    # Reject > 500 chars and empty-after-sanitization
    assert client.post(f"/api/v1/sessions/{sid}/qa", headers=h_alice, json={"text": "x" * 501}).status_code == 422
    assert (
        client.post(f"/api/v1/sessions/{sid}/qa", headers=h_alice, json={"text": "<script>alert(1)</script>"}).status_code
        == 422
    )

    # XSS stripped cleanly, question saved
    q1 = client.post(
        f"/api/v1/sessions/{sid}/qa",
        headers=h_alice,
        json={"text": "<script>evil()</script><b>Какой титр AAV</b> достигнут в пилоте?"},
    )
    assert q1.status_code == 201
    q1_data = q1.json()
    assert q1_data["text"] == "Какой титр AAV достигнут в пилоте?"
    assert q1_data["upvotes"] == 0
    assert q1_data["author_name"] == "Алиса Иванова"

    # Second anonymous question (newer -> appears first when both have 0 upvotes)
    q2 = client.post(
        f"/api/v1/sessions/{sid}/qa",
        headers=h_bob,
        json={"text": "Планируется ли фаза IIb в 2027 году?", "anonymous": True},
    )
    assert q2.status_code == 201
    q2_data = q2.json()
    assert q2_data["anonymous"] is True
    assert q2_data["author_name"] == "Анонимный участник"

    initial_listing = client.get(f"/api/v1/sessions/{sid}/qa", headers=h_bob).json()
    assert [item["id"] for item in initial_listing["items"]] == [q2_data["id"], q1_data["id"]]

    # Upvote q1 by Bob and Charlie -> q1 has 2 upvotes, rises to #1 above newer q2
    up1 = client.post(f"/api/v1/sessions/{sid}/qa/{q1_data['id']}/upvote", headers=h_bob)
    assert up1.status_code == 200 and up1.json()["upvotes"] == 1 and up1.json()["user_upvoted"] is True
    up2 = client.post(f"/api/v1/sessions/{sid}/qa/{q1_data['id']}/upvote", headers=h_charlie)
    assert up2.status_code == 200 and up2.json()["upvotes"] == 2

    listing = client.get(f"/api/v1/sessions/{sid}/qa", headers=h_bob).json()
    assert listing["total"] == 2
    assert [item["id"] for item in listing["items"]] == [q1_data["id"], q2_data["id"]]
    assert listing["items"][0]["user_upvoted"] is True
    assert listing["items"][1]["user_upvoted"] is False

    # Toggle upvote OFF by Bob -> drops to 1
    down = client.post(f"/api/v1/sessions/{sid}/qa/{q1_data['id']}/upvote", headers=h_bob)
    assert down.status_code == 200
    assert down.json()["upvotes"] == 1
    assert down.json()["user_upvoted"] is False


def test_session_rating_1_to_5_upsert_avg_and_count(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]
    sid = "s-2027-07"

    # Initial empty state
    empty = client.get(f"/api/v1/sessions/{sid}/rating", headers=h_alice)
    assert empty.status_code == 200
    assert empty.json()["count"] == 0
    assert empty.json()["avg"] == 0.0
    assert empty.json()["user_rating"] is None

    # Out-of-range / invalid ratings rejected
    assert client.post(f"/api/v1/sessions/{sid}/rating", headers=h_alice, json={"stars": 0}).status_code == 422
    assert client.post(f"/api/v1/sessions/{sid}/rating", headers=h_alice, json={"stars": 6}).status_code == 422
    assert client.post(f"/api/v1/sessions/{sid}/rating", headers=h_alice, json={"comment": "no stars"}).status_code == 422

    # Alice rates 5 with comment
    r1 = client.post(
        f"/api/v1/sessions/{sid}/rating",
        headers=h_alice,
        json={"stars": 5, "comment": "Сильный доклад по генной терапии!"},
    )
    assert r1.status_code == 200
    assert r1.json()["count"] == 1
    assert r1.json()["avg"] == 5.0
    assert r1.json()["user_rating"] == 5
    assert r1.json()["user_comment"] == "Сильный доклад по генной терапии!"

    # Bob rates 3 -> avg 4.0, count 2
    r2 = client.post(f"/api/v1/sessions/{sid}/rating", headers=h_bob, json={"stars": 3})
    assert r2.status_code == 200
    assert r2.json()["count"] == 2
    assert r2.json()["avg"] == 4.0

    # Alice updates her rating from 5 to 4 (upsert, count remains 2, avg becomes 3.5)
    r3 = client.post(
        f"/api/v1/sessions/{sid}/rating",
        headers=h_alice,
        json={"stars": 4, "comment": "Обновила оценку"},
    )
    assert r3.status_code == 200
    assert r3.json()["count"] == 2
    assert r3.json()["avg"] == 3.5
    assert r3.json()["user_rating"] == 4

    # GET reflects persisted summary
    fetched = client.get(f"/api/v1/sessions/{sid}/rating", headers=h_alice).json()
    assert fetched["count"] == 2 and fetched["average"] == 3.5 and fetched["user_rating"] == 4


# ---------------------------------------------------------------------------
# 3. All 23 Official Exhibitors, Search/Filter, Bookmarks, Skill-Based Round-Robin
# ---------------------------------------------------------------------------


def test_all_23_partners_seeded_searchable_and_bookmarkable(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]

    res = client.get("/api/v1/partners", headers=h_alice)
    assert res.status_code == 200
    data = res.json()
    assert data["total"] == 23
    assert len(data["partners"]) == 23

    # Verify EVERY official booth 9..31 verbatim name and floor2_place_id
    by_booth = {p["booth_number"]: p for p in data["partners"]}
    assert set(by_booth.keys()) == set(range(9, 32))
    for booth_num, expected_name in EXPECTED_OFFICIAL_EXHIBITORS.items():
        partner = by_booth[booth_num]
        assert partner["name"] == expected_name
        assert partner["floor2_place_id"] == f"booth_{booth_num}"
        assert partner["category"] in {"pharma", "biotech", "cro_cdmo", "equipment", "reagents", "media"}
        rep_specialties = {r["specialty"] for r in partner["reps"]}
        assert {"BD", "R&D", "HR"}.issubset(rep_specialties)

    # Search Cyrillic case-insensitively
    q_res = client.get("/api/v1/partners", params={"q": "астразенека"}, headers=h_alice).json()
    assert q_res["total"] == 1
    assert q_res["partners"][0]["booth_number"] == 18

    q_chem = client.get("/api/v1/partners", params={"q": "химрар"}, headers=h_alice).json()
    assert q_chem["total"] == 1
    assert q_chem["partners"][0]["category"] == "cro_cdmo"

    # Filter by category & modality
    pharma = client.get("/api/v1/partners", params={"category": "pharma"}, headers=h_alice).json()
    assert pharma["total"] == 3
    assert {p["booth_number"] for p in pharma["partners"]} == {14, 18, 19}

    mrna = client.get("/api/v1/partners", params={"modality": "rna_mrna"}, headers=h_alice).json()
    assert mrna["total"] >= 5
    assert all("rna_mrna" in p["modalities"] for p in mrna["partners"])

    # Detail lookup by partner_id and floor2_place_id
    detail = client.get("/api/v1/partners/partner-booth-19", headers=h_alice)
    assert detail.status_code == 200 and detail.json()["name"] == "Генериум"
    by_place = client.get("/api/v1/partners/booth_19", headers=h_alice)
    assert by_place.status_code == 200 and by_place.json()["id"] == "partner-booth-19"
    assert client.get("/api/v1/partners/booth_999", headers=h_alice).status_code == 404

    # Bookmark toggle & bookmarked_only filter
    bm_on = client.post("/api/v1/partners/partner-booth-18/bookmark", headers=h_alice)
    assert bm_on.status_code == 200 and bm_on.json()["bookmarked"] is True and bm_on.json()["bookmark_count"] == 1

    only_bm = client.get("/api/v1/partners", params={"bookmarked_only": "true"}, headers=h_alice).json()
    assert only_bm["total"] == 1 and only_bm["partners"][0]["id"] == "partner-booth-18"

    bm_off = client.post("/api/v1/partners/partner-booth-18/bookmark", headers=h_alice)
    assert bm_off.status_code == 200 and bm_off.json()["bookmarked"] is False and bm_off.json()["bookmark_count"] == 0
    assert client.get("/api/v1/partners", params={"bookmarked_only": "true"}, headers=h_alice).json()["total"] == 0


def test_partner_skill_based_round_robin_slot_booking(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]
    h_charlie = env["charlie"]["headers"]
    pid = "partner-booth-18"  # АстраЗенека (2 BD, 2 R&D, 2 HR reps)

    # 1) Alice books BD slot -> gets rep-18-bd-1 (15 min slot)
    b1 = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_alice,
        json={"slot_start": "2027-05-19T10:00:00+03:00", "topic": "BD / Лицензирование", "notes": "ADC asset"},
    )
    assert b1.status_code == 201
    d1 = b1.json()
    assert d1["duration_minutes"] == 15
    assert d1["slot_end"] == "2027-05-19T10:15:00+03:00"
    assert d1["matched_specialty"] == "BD"
    assert d1["assigned_rep"]["specialty"] == "BD"
    rep_bd_1 = d1["assigned_rep"]["id"]

    # 2) Bob books BD at a later slot -> round-robin assigns the OTHER BD rep (rep-18-bd-2)!
    b2 = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_bob,
        json={"slot_start": "2027-05-19T10:30:00+03:00", "topic": "BD"},
    )
    assert b2.status_code == 201
    d2 = b2.json()
    assert d2["assigned_rep"]["specialty"] == "BD"
    rep_bd_2 = d2["assigned_rep"]["id"]
    assert rep_bd_2 != rep_bd_1

    # 3) Charlie books BD at 11:00 -> round-robin cycles back to rep_bd_1 (least recently assigned)
    b3 = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_charlie,
        json={"slot_start": "2027-05-19T11:00:00+03:00", "topic": "in-licensing"},
    )
    assert b3.status_code == 201
    assert b3.json()["assigned_rep"]["id"] == rep_bd_1

    # 4) Skill-based routing: R&D and HR topics route strictly to R&D and HR reps; legacy GMP still routes cleanly
    b_rd = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_alice,
        json={"slot_start": "2027-05-19T12:00:00+03:00", "topic": "R&D / Доклинические исследования"},
    )
    assert b_rd.status_code == 201
    assert b_rd.json()["assigned_rep"]["specialty"] == "R&D"

    b_hr = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_bob,
        json={"slot_start": "2027-05-19T12:00:00+03:00", "topic": "HR / Карьера и стажировки"},
    )
    assert b_hr.status_code == 201
    assert b_hr.json()["assigned_rep"]["specialty"] == "HR"

    b_gmp_legacy = client.post(
        f"/api/v1/partners/{pid}/book-slot",
        headers=h_charlie,
        json={"slot_start": "2027-05-19T12:00:00+03:00", "topic": "GMP-производство и валидация"},
    )
    assert b_gmp_legacy.status_code == 201
    assert b_gmp_legacy.json()["assigned_rep"]["specialty"] in {"R&D", "BD", "HR"}

    # 5) Same-slot capacity exhaustion: 2 BD reps booked at 14:00, 3rd gets 409 Conflict
    assert (
        client.post(
            f"/api/v1/partners/{pid}/book-slot",
            headers=h_alice,
            json={"slot_start": "2027-05-19T14:00:00+03:00", "topic": "BD"},
        ).status_code
        == 201
    )
    # Off-grid 14:05 slot rejected with 422 (15-minute alignment, P2-09)
    assert (
        client.post(
            f"/api/v1/partners/{pid}/book-slot",
            headers=h_alice,
            json={"slot_start": "2027-05-19T14:05:00+03:00", "topic": "R&D"},
        ).status_code
        == 422
    )
    # Alice cannot double-book herself in overlapping 14:00 slot -> 409
    assert (
        client.post(
            f"/api/v1/partners/{pid}/book-slot",
            headers=h_alice,
            json={"slot_start": "2027-05-19T14:00:00+03:00", "topic": "R&D"},
        ).status_code
        == 409
    )
    assert (
        client.post(
            f"/api/v1/partners/{pid}/book-slot",
            headers=h_bob,
            json={"slot_start": "2027-05-19T14:00:00+03:00", "topic": "BD"},
        ).status_code
        == 201
    )
    # All 2 BD reps busy at 14:00 -> Charlie gets 409
    assert (
        client.post(
            f"/api/v1/partners/{pid}/book-slot",
            headers=h_charlie,
            json={"slot_start": "2027-05-19T14:00:00+03:00", "topic": "BD"},
        ).status_code
        == 409
    )


# ---------------------------------------------------------------------------
# 4. HMAC-SHA256 Rotating QR Badge, Valid Scan, Tampered/Expired Rejection, Check-in
# ---------------------------------------------------------------------------


def test_qr_badge_generation_valid_scan_and_mutual_contacts(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]

    # Bob requests rotating QR badge
    badge_res = client.get("/api/v1/qr/my-badge", headers=h_bob)
    assert badge_res.status_code == 200
    badge = badge_res.json()
    token = badge["token"]
    assert token.startswith("sbsqr1.")
    assert len(token.split(".")) == 3
    assert badge["ttl_seconds"] == 300
    assert badge["user"]["id"] == "u_bob"
    assert badge["user"]["name"] == "Борис Смирнов"

    # Verify 5-minute TTL window inside payload
    issued = datetime.fromisoformat(badge["issued_at"])
    expires = datetime.fromisoformat(badge["expires_at"])
    assert int((expires - issued).total_seconds()) == 300

    # Self-scan rejected for contact exchange (400)
    self_scan = client.post("/api/v1/qr/scan", headers=h_bob, json={"token": token, "context": "contact"})
    assert self_scan.status_code == 400

    # Alice scans Bob's badge -> mutual contact exchange logged for BOTH users
    scan = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": token, "context": "contact"})
    assert scan.status_code == 200
    s_data = scan.json()
    assert s_data["ok"] is True
    assert s_data["mutual"] is True
    assert s_data["contact"]["id"] == "u_bob"

    alice_contacts = client.get("/api/v1/qr/contacts", headers=h_alice).json()
    bob_contacts = client.get("/api/v1/qr/contacts", headers=h_bob).json()
    assert alice_contacts["total"] == 1
    assert alice_contacts["contacts"][0]["person_id"] == "u_bob"
    assert alice_contacts["contacts"][0]["direction"] == "scanned"
    assert bob_contacts["total"] == 1
    assert bob_contacts["contacts"][0]["person_id"] == "u_alice"
    assert bob_contacts["contacts"][0]["direction"] == "scanned_by"

    # Booth context scan
    booth_scan = client.post(
        "/api/v1/qr/scan",
        headers=h_alice,
        json={"token": token, "context": "booth", "booth_id": "booth_18"},
    )
    assert booth_scan.status_code == 200
    assert booth_scan.json()["booth_id"] == "booth_18"


def test_qr_tampered_malformed_and_expired_tokens_rejected(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]

    token = client.get("/api/v1/qr/my-badge", headers=h_bob).json()["token"]
    prefix, payload_b64, sig_b64 = token.split(".")

    # 1) Tampered signature -> 403
    flipped_sig = ("A" if sig_b64[0] != "A" else "B") + sig_b64[1:]
    tampered_sig_tok = f"{prefix}.{payload_b64}.{flipped_sig}"
    r_sig = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": tampered_sig_tok, "context": "contact"})
    assert r_sig.status_code in (400, 403)
    assert r_sig.status_code == 403

    # 2) Tampered payload (trying to impersonate u_charlie with Bob's signature) -> 403
    forged_payload = json.dumps(
        {"uid": "u_charlie", "iat": int(time.time()), "exp": int(time.time()) + 300, "jti": "deadbeef", "v": 1},
        separators=(",", ":"),
        sort_keys=True,
    ).encode("utf-8")
    forged_b64 = base64.urlsafe_b64encode(forged_payload).rstrip(b"=").decode("ascii")
    forged_tok = f"{prefix}.{forged_b64}.{sig_b64}"
    r_payload = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": forged_tok, "context": "contact"})
    assert r_payload.status_code == 403

    # 3) Malformed token & wrong prefix -> 400
    r_bad = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": "not-a-valid-qr-token", "context": "contact"})
    assert r_bad.status_code == 400
    r_ver = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": f"sbsqr9.{payload_b64}.{sig_b64}", "context": "contact"})
    assert r_ver.status_code == 400

    # 4) Expired token (older than 5-minute window) -> 403
    expired_tok, _, _ = qr_router.sign_qr_token("u_bob", now=int(time.time()) - 400, ttl_seconds=300)
    r_exp = client.post("/api/v1/qr/scan", headers=h_alice, json={"token": expired_tok, "context": "contact"})
    assert r_exp.status_code == 403


def test_qr_meeting_checkin_prevents_auto_release(env):
    client = env["client"]
    h_alice = env["alice"]["headers"]
    h_bob = env["bob"]["headers"]
    h_charlie = env["charlie"]["headers"]

    meeting_id = "meet_sbs2027_001"
    with env["db"]() as conn:
        conn.execute(
            "INSERT INTO meetings(id, owner_id, person_id, starts_at, location, title, status) "
            "VALUES(?, 'u_alice', 'u_bob', '2027-05-19T11:00:00+03:00', 'Стол 7, Партнёринг', 'ADC Licensing', 'accepted')",
            (meeting_id,),
        )

    bob_token = client.get("/api/v1/qr/my-badge", headers=h_bob).json()["token"]
    charlie_token = client.get("/api/v1/qr/my-badge", headers=h_charlie).json()["token"]

    # Missing meeting_id -> 400
    assert (
        client.post("/api/v1/qr/scan", headers=h_alice, json={"token": bob_token, "context": "meeting_checkin"}).status_code
        == 400
    )

    # Non-participant badge holder rejected -> 403
    assert (
        client.post(
            "/api/v1/qr/scan",
            headers=h_alice,
            json={"token": charlie_token, "context": "meeting_checkin", "meeting_id": meeting_id},
        ).status_code
        == 403
    )

    # Non-participant scanner rejected -> 403
    assert (
        client.post(
            "/api/v1/qr/scan",
            headers=h_charlie,
            json={"token": bob_token, "context": "meeting_checkin", "meeting_id": meeting_id},
        ).status_code
        == 403
    )

    # Alice scans Bob's QR at Table 7 -> confirms 5-min check-in for both & prevents auto-release
    checkin = client.post(
        "/api/v1/qr/scan",
        headers=h_alice,
        json={"token": bob_token, "context": "meeting_checkin", "meeting_id": meeting_id},
    )
    assert checkin.status_code == 200
    c_data = checkin.json()
    assert c_data["ok"] is True
    assert c_data["checked_in"] is True
    assert c_data["auto_release_prevented"] is True
    assert c_data["meeting_id"] == meeting_id
    checked_ids = {p["person_id"] for p in c_data["checked_in_participants"]}
    assert checked_ids == {"u_alice", "u_bob"}

    # Verify DB persistence in meeting_checkins
    with env["db"]() as conn:
        rows = conn.execute(
            "SELECT person_id, auto_release_prevented FROM meeting_checkins WHERE meeting_id=?",
            (meeting_id,),
        ).fetchall()
    assert len(rows) == 2
    assert all(r["auto_release_prevented"] == 1 for r in rows)


def test_init_tables_idempotency_and_edge_cases(env):
    # Re-calling init_tables with db_fn or an active Connection is safe and idempotent
    polls_router.init_tables(env["db"])
    partners_router.init_tables(env["db"])
    qr_router.init_tables(env["db"])

    with env["db"]() as conn:
        conn.execute("BEGIN IMMEDIATE")
        polls_router.init_tables(conn)
        partners_router.init_tables(conn)
        qr_router.init_tables(conn)
        assert conn.execute("SELECT COUNT(*) FROM polls").fetchone()[0] == 3
        assert conn.execute("SELECT COUNT(*) FROM partners").fetchone()[0] == 23

    # Short-token word boundary check: "lambda" must NOT false-match "bd"
    assert partners_router.resolve_topic_specialty("lambda phage study") is None
    assert partners_router.resolve_topic_specialty("BD / Лицензирование") == "BD"
    assert partners_router.resolve_topic_specialty("R&D доклиника") == "R&D"
    assert partners_router.resolve_topic_specialty("HR / Карьера и стажировки") == "HR"
    assert partners_router.resolve_topic_specialty("Поиск работы и вакансии") == "HR"
    assert partners_router.resolve_topic_specialty("Совместная разработка") == "R&D"
    assert partners_router.resolve_topic_specialty("GMP валидация") == "GMP"

    # Blocked user cannot exchange QR contacts
    with env["db"]() as conn:
        conn.execute(
            "INSERT INTO blocks(blocker_id, blocked_id, created_at) VALUES('u_alice', 'u_charlie', ?)",
            (datetime.now(timezone.utc).isoformat(),),
        )
    charlie_tok = env["client"].get("/api/v1/qr/my-badge", headers=env["charlie"]["headers"]).json()["token"]
    blocked_scan = env["client"].post(
        "/api/v1/qr/scan",
        headers=env["alice"]["headers"],
        json={"token": charlie_tok, "context": "contact"},
    )
    assert blocked_scan.status_code == 403

