"""Audit package B2 regression tests for polls_router, partners_router, and qr_router.

Covers:
- P1-15 (AUD03-04): Viewer & admin cookie access without Bearer in Partners / Booths 9-31
- P1-16 (AUD03-05): Editing poll option text preserves votes (both list[str] & {id, text})
- P1-17 (AUD03-06): Full parity between /admin/polls-api & /api/v1/admin/polls (audit, Bearer, forum_closed)
- P1-18 (AUD03-07): Mobile session_qa mirrored into /admin/api/questions with bidirectional moderation sync
- P2-07 (AUD03-13): Fresh DB _ensure_tables / init_tables commits before BEGIN IMMEDIATE
- P2-08 (AUD03-14): Tokenized prefix specialty routing without substring false positives
- P2-09 (AUD03-15): 15-min grid, 1:1 meeting overlap (+ stale reconciliation), my-bookings/DELETE, RecSys modality aliases
- P2-10 (AUD03-16): QR meeting_checkin commits reconcile_meeting_statuses on 409 + auto_release_prevented helpers/status API
- P3-02 (AUD03-21, qr_router): Production fail-closed QR secret check & SBS_QR_SECRET_PREV key rotation
"""
from __future__ import annotations

import hashlib
import importlib.util
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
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


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _load_fresh_main(monkeypatch, tmp_path, db_name: str):
    """Load an isolated main.py instance under a non-'main' module name to also verify host lookup."""
    monkeypatch.setenv("DATABASE_PATH", str(tmp_path / db_name))
    monkeypatch.setenv("ADMIN_CODE", "pkg-b2-admin-secret-code-12345678")
    monkeypatch.setenv("ADMIN_VIEWER_CODE", "pkg-b2-viewer-secret-code-1234567")
    monkeypatch.setenv("SBS_SECRET", "pkg-b2-signing-secret-0123456789abcdef")
    monkeypatch.setenv("COOKIE_SECURE", "false")
    monkeypatch.setenv("SBS_TESTING", "1")
    monkeypatch.setenv("SBS_ENV", "local-demo")
    monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)
    monkeypatch.delenv("SBS_FORUM_CLOSED", raising=False)
    monkeypatch.delenv("SBS_MAINTENANCE", raising=False)
    monkeypatch.delenv("SBS_QR_SECRET", raising=False)
    monkeypatch.delenv("SBS_QR_SECRET_PREV", raising=False)

    mod_name = f"sbs_pkg_b2_main_{db_name.replace('.', '_')}"
    spec = importlib.util.spec_from_file_location(mod_name, BACKEND_DIR / "main.py")
    assert spec is not None and spec.loader is not None
    app_main = importlib.util.module_from_spec(spec)
    sys.modules[mod_name] = app_main
    spec.loader.exec_module(app_main)
    return app_main


def _admin_login(client: TestClient, code: str = "pkg-b2-admin-secret-code-12345678") -> dict[str, str]:
    r = client.post("/admin/login", json={"code": code})
    assert r.status_code == 200, r.text
    body = r.json()
    csrf = body.get("csrf_token") or body.get("csrf") or ""
    assert csrf, f"Missing CSRF token in {body}"
    return {"X-CSRF-Token": csrf}


def _create_attendee(
    client: TestClient,
    admin_headers: dict[str, str],
    name: str,
    **extra,
) -> tuple[dict, dict[str, str]]:
    r = client.post(
        "/admin/api/participants",
        headers=admin_headers,
        json={"name": name, "role": "attendee", "publish_in_directory": True, **extra},
    )
    assert r.status_code == 201, r.text
    created = r.json()
    login = client.post("/api/v1/auth/login", json={"code": created["code"]})
    assert login.status_code == 200, login.text
    return created["profile"], {"Authorization": f"Bearer {login.json()['access_token']}"}


# ---------------------------------------------------------------------------
# P1-15 (AUD03-04): Viewer & admin without Bearer in Booths 9-31
# ---------------------------------------------------------------------------


def test_p1_15_viewer_and_admin_without_bearer_can_access_partners(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_15.sqlite3")
    with TestClient(app_main.app) as admin_client:
        adm_hdrs = _admin_login(admin_client)
        _, att_hdrs = _create_attendee(admin_client, adm_hdrs, name="Стенд Гость")

        # Book one slot so rep_loads is non-empty on booth 18
        book = admin_client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=att_hdrs,
            json={"slot_start": "2027-05-20T10:00:00+03:00", "topic": "BD"},
        )
        assert book.status_code == 201, book.text

        # Admin web cookie WITHOUT Bearer -> 200 on both /admin/partners-api* and /api/v1/partners*
        r_adm_list = admin_client.get("/admin/partners-api")
        assert r_adm_list.status_code == 200 and r_adm_list.json()["total"] == 23
        assert r_adm_list.headers.get("cache-control") == "no-store"
        r_adm_detail = admin_client.get("/admin/partners-api/partner-booth-18")
        assert r_adm_detail.status_code == 200
        assert sum(r_adm_detail.json()["rep_loads"].values()) == 1
        assert admin_client.get("/api/v1/partners").status_code == 200
        assert admin_client.get("/api/v1/partners/partner-booth-18").status_code == 200

        # Viewer web cookie WITHOUT Bearer -> 200 on both /admin/partners-api* and /api/v1/partners*
        viewer_client = TestClient(app_main.app)
        _admin_login(viewer_client, code="pkg-b2-viewer-secret-code-1234567")
        vr = viewer_client.get("/admin/partners-api")
        assert vr.status_code == 200 and vr.json()["total"] == 23
        vd = viewer_client.get("/admin/partners-api/partner-booth-18")
        assert vd.status_code == 200 and sum(vd.json()["rep_loads"].values()) == 1
        # Browser won't send path=/admin cookie to /api/v1/partners -> still 200, never 401!
        bare_client = TestClient(app_main.app)
        assert bare_client.get("/api/v1/partners").status_code == 200
        assert bare_client.get("/api/v1/partners/partner-booth-18").status_code == 200

        # Security boundaries preserved:
        assert bare_client.get("/admin/partners-api").status_code == 401
        assert bare_client.get("/admin/partners-api", headers=att_hdrs).status_code == 401
        assert bare_client.get("/api/v1/partners", headers={"Authorization": "Bearer dead-token"}).status_code == 401
        assert bare_client.post("/api/v1/partners/partner-booth-18/bookmark").status_code == 401
        assert bare_client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            json={"slot_start": "2027-05-20T11:00:00+03:00", "topic": "BD"},
        ).status_code == 401


# ---------------------------------------------------------------------------
# P1-16 (AUD03-05): Editing poll option text preserves votes (list[str] AND {id, text})
# ---------------------------------------------------------------------------


def test_p1_16_editing_poll_option_text_preserves_votes_for_strings_and_objects(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_16.sqlite3")
    with TestClient(app_main.app) as client:
        adm_hdrs = _admin_login(client)
        _, h1 = _create_attendee(client, adm_hdrs, name="Голосующий 1")
        _, h2 = _create_attendee(client, adm_hdrs, name="Голосующий 2")
        _, h3 = _create_attendee(client, adm_hdrs, name="Голосующий 3")

        created = client.post(
            "/admin/polls-api",
            headers=adm_hdrs,
            json={"question": "Какой трек полезнее?", "options": ["Онкология", "Генная терапия", "мРНК"]},
        ).json()
        pid = created["id"]
        opt0, opt1, opt2 = [o["id"] for o in created["options"]]

        # Vote: 2 votes on opt0, 1 vote on opt1
        assert client.post(f"/api/v1/polls/{pid}/vote", headers=h1, json={"option_id": opt0}).status_code == 200
        assert client.post(f"/api/v1/polls/{pid}/vote", headers=h2, json={"option_id": opt0}).status_code == 200
        assert client.post(f"/api/v1/polls/{pid}/vote", headers=h3, json={"option_id": opt1}).status_code == 200

        # 1) Plain list[str] edit (exact payload format sent by admin.js!) fixes typo in option 0
        ed_str = client.put(
            f"/admin/polls-api/{pid}",
            headers=adm_hdrs,
            json={"options": ["Онкология и ADC (испр.)", "Генная терапия", "мРНК"]},
        )
        assert ed_str.status_code == 200, ed_str.text
        body1 = ed_str.json()
        assert body1["total_votes"] == 3
        by_id1 = {o["id"]: o for o in body1["options"]}
        assert opt0 in by_id1 and by_id1[opt0]["text"] == "Онкология и ADC (испр.)" and by_id1[opt0]["votes"] == 2
        assert opt1 in by_id1 and by_id1[opt1]["votes"] == 1

        # 2) Structured {id, text} edit with simultaneous reorder + text edit preserves all votes
        ed_obj = client.put(
            f"/admin/polls-api/{pid}",
            headers=adm_hdrs,
            json={
                "options": [
                    {"id": opt1, "text": "Генная и клеточная терапия"},
                    {"id": opt0, "text": "Онкология, ADC и биспецифики"},
                    {"id": opt2, "text": "мРНК и LNP"},
                ]
            },
        )
        assert ed_obj.status_code == 200, ed_obj.text
        body2 = ed_obj.json()
        assert body2["total_votes"] == 3
        assert [o["id"] for o in body2["options"]] == [opt1, opt0, opt2]
        assert body2["options"][0]["votes"] == 1
        assert body2["options"][1]["votes"] == 2

        # 3) Plain string edit deleting middle option & appending a brand-new option does NOT steal votes!
        ed_del = client.put(
            f"/admin/polls-api/{pid}",
            headers=adm_hdrs,
            json={"options": ["Генная и клеточная терапия", "мРНК и LNP", "Совершенно новый вариант"]},
        )
        assert ed_del.status_code == 200, ed_del.text
        body3 = ed_del.json()
        assert body3["total_votes"] == 1
        by_text3 = {o["text"]: o for o in body3["options"]}
        assert by_text3["Генная и клеточная терапия"]["votes"] == 1
        assert by_text3["Совершенно новый вариант"]["votes"] == 0
        assert by_text3["Совершенно новый вариант"]["id"] != opt0

        # 4) Structured payload dropping an existing ID & adding a new option without ID removes dropped votes
        ed_drop = client.put(
            f"/admin/polls-api/{pid}",
            headers=adm_hdrs,
            json={
                "options": [
                    {"id": opt2, "text": "мРНК и LNP"},
                    {"text": "Другой новый вариант"},
                ]
            },
        )
        assert ed_drop.status_code == 200, ed_drop.text
        assert ed_drop.json()["total_votes"] == 0


# ---------------------------------------------------------------------------
# P1-17 (AUD03-06): Parity between /admin/polls-api and /api/v1/admin/polls
# ---------------------------------------------------------------------------


def test_p1_17_polls_admin_routes_parity_audit_bearer_and_forum_closed(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_17.sqlite3")
    with TestClient(app_main.app) as client:
        adm_hdrs = _admin_login(client)
        adm_bearer_tok = client.post(
            "/api/v1/auth/login",
            json={"code": "pkg-b2-admin-secret-code-12345678"},
        ).json()["access_token"]
        adm_bearer = {"Authorization": f"Bearer {adm_bearer_tok}"}

        # 1) Bearer auth parity: rejected on /admin/polls-api, accepted on /api/v1/admin/polls
        bare = TestClient(app_main.app)
        assert bare.post(
            "/admin/polls-api",
            headers=adm_bearer,
            json={"question": "Bearer на /admin?", "options": ["Да", "Нет"]},
        ).status_code == 401
        r_v1 = bare.post(
            "/api/v1/admin/polls",
            headers=adm_bearer,
            json={"question": "Опрос через v1 Bearer", "options": ["Да", "Нет"]},
        )
        assert r_v1.status_code == 201, r_v1.text
        v1_id = r_v1.json()["id"]

        # 2) Audit log parity: /admin/polls-api AND /api/v1/admin/polls each write EXACTLY 1 immutable row per mutation
        r_adm = client.post(
            "/admin/polls-api",
            headers=adm_hdrs,
            json={"question": "Опрос через /admin cookie", "options": ["Да", "Нет"]},
        )
        assert r_adm.status_code == 201, r_adm.text
        adm_id = r_adm.json()["id"]
        assert client.put(f"/admin/polls-api/{adm_id}", headers=adm_hdrs, json={"question": "Обновлённый опрос"}).status_code == 200
        assert client.post(f"/admin/polls-api/{adm_id}/close", headers=adm_hdrs).status_code == 200
        assert client.post(f"/admin/polls-api/{adm_id}/reopen", headers=adm_hdrs).status_code == 200
        assert client.delete(f"/admin/polls-api/{adm_id}", headers=adm_hdrs).status_code == 200

        with app_main.db() as conn:
            adm_actions = [
                r["action"]
                for r in conn.execute("SELECT action FROM admin_audit_log WHERE target_id=? ORDER BY id", (adm_id,)).fetchall()
            ]
            v1_actions = [
                r["action"]
                for r in conn.execute("SELECT action FROM admin_audit_log WHERE target_id=? ORDER BY id", (v1_id,)).fetchall()
            ]
        assert adm_actions == ["poll.create", "poll.update", "poll.close", "poll.reopen", "poll.delete"]
        assert v1_actions == ["poll.create"]

        # 3) forum_closed parity: BOTH /admin/polls-api* and /api/v1/admin/polls* allow GET (200) and reject writes (403)
        monkeypatch.setenv("SBS_FORUM_CLOSED", "1")
        assert client.get("/admin/polls-api").status_code == 200
        assert bare.get("/api/v1/admin/polls", headers=adm_bearer).status_code == 200

        r_closed_adm = client.post(
            "/admin/polls-api",
            headers=adm_hdrs,
            json={"question": "После закрытия?", "options": ["А", "Б"]},
        )
        r_closed_v1 = bare.post(
            "/api/v1/admin/polls",
            headers=adm_bearer,
            json={"question": "После закрытия v1?", "options": ["А", "Б"]},
        )
        assert r_closed_adm.status_code == 403
        assert r_closed_v1.status_code == 403
        assert r_closed_adm.json()["detail"] == r_closed_v1.json()["detail"]

        assert client.put(f"/admin/polls-api/{v1_id}", headers=adm_hdrs, json={"status": "closed"}).status_code == 403
        assert client.post(f"/admin/polls-api/{v1_id}/close", headers=adm_hdrs).status_code == 403
        assert client.delete(f"/admin/polls-api/{v1_id}", headers=adm_hdrs).status_code == 403


# ---------------------------------------------------------------------------
# P1-18 (AUD03-07): Mobile session_qa visible & moderatable in /admin/api/questions
# ---------------------------------------------------------------------------


def test_p1_18_mobile_session_qa_visible_and_moderatable_in_admin_api_questions(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p1_18.sqlite3")
    with TestClient(app_main.app) as client:
        adm_hdrs = _admin_login(client)
        _, h1 = _create_attendee(client, adm_hdrs, name="Мобильный Участник 1")
        _, h2 = _create_attendee(client, adm_hdrs, name="Мобильный Участник 2")

        sid = client.get("/api/v1/bootstrap", headers=h1).json()["sessions"][0]["id"]

        # 1) Mobile user submits question via /api/v1/sessions/{sid}/qa
        qa_res = client.post(
            f"/api/v1/sessions/{sid}/qa",
            headers=h1,
            json={"text": "Будет ли запись доклада по CAR-T?", "anonymous": True},
        )
        assert qa_res.status_code == 201, qa_res.text
        qa_id = qa_res.json()["id"]

        # 2) Admin immediately sees it in /admin/api/questions (used by admin.js!)
        inbox = client.get("/admin/api/questions", params={"session_id": sid})
        assert inbox.status_code == 200, inbox.text
        inbox_items = inbox.json()
        assert any(q["id"] == qa_id and q["status"] == "pending" for q in inbox_items)

        # 3) Admin answers via PATCH /admin/api/questions/{qa_id} -> answer propagates to mobile /qa!
        mod_ans = client.patch(
            f"/admin/api/questions/{qa_id}",
            headers=adm_hdrs,
            json={"status": "answered", "response": "Да, запись появится в архиве через неделю."},
        )
        assert mod_ans.status_code == 200, mod_ans.text

        pub_after_ans = client.get(f"/api/v1/sessions/{sid}/qa", headers=h2).json()["items"]
        matched = next(it for it in pub_after_ans if it["id"] == qa_id)
        assert matched["status"] == "answered"
        assert matched["answer"] == "Да, запись появится в архиве через неделю."
        assert matched["anonymous"] is True
        assert matched["author_name"] == "Анонимный участник"

        # 4) Admin hides via PATCH /admin/api/questions/{qa_id} -> disappears from mobile /qa AND blocks upvote!
        mod_hide = client.patch(
            f"/admin/api/questions/{qa_id}",
            headers=adm_hdrs,
            json={"status": "hidden", "response": ""},
        )
        assert mod_hide.status_code == 200, mod_hide.text
        assert all(it["id"] != qa_id for it in client.get(f"/api/v1/sessions/{sid}/qa", headers=h2).json()["items"])
        assert client.post(f"/api/v1/sessions/{sid}/qa/{qa_id}/upvote", headers=h2).status_code == 404

        # 5) Admin un-hides back to pending via /admin/api/questions/{qa_id} -> visible again in mobile /qa!
        assert client.patch(
            f"/admin/api/questions/{qa_id}",
            headers=adm_hdrs,
            json={"status": "pending", "response": ""},
        ).status_code == 200
        restored = client.get(f"/api/v1/sessions/{sid}/qa", headers=h2).json()["items"]
        assert any(it["id"] == qa_id and it["status"] == "published" for it in restored)

        # 6) Moderating/deleting via /admin/session-qa-api mirrors back to /admin/api/questions
        assert client.patch(
            f"/admin/session-qa-api/{qa_id}",
            headers=adm_hdrs,
            json={"answer": "Уточнённый ответ"},
        ).status_code == 200
        inbox2 = client.get("/admin/api/questions", params={"session_id": sid}).json()
        assert any(q["id"] == qa_id and q["status"] == "answered" and q["response"] == "Уточнённый ответ" for q in inbox2)

        assert client.delete(f"/admin/session-qa-api/{qa_id}", headers=adm_hdrs).status_code == 200
        inbox3 = client.get("/admin/api/questions", params={"session_id": sid}).json()
        assert all(q["id"] != qa_id for q in inbox3)


# ---------------------------------------------------------------------------
# P2-07 (AUD03-13): Fresh DB _ensure_tables & init_tables commit before BEGIN IMMEDIATE
# ---------------------------------------------------------------------------


def test_p2_07_fresh_db_no_open_transaction_before_begin_immediate(tmp_path, monkeypatch):
    monkeypatch.setenv("SBS_SECRET", "fresh-db-b2-secret-key-0123456789")
    db_path = tmp_path / "fresh_b2.sqlite3"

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

    tok_a = secrets.token_urlsafe(24)
    tok_b = secrets.token_urlsafe(24)
    with fresh_db() as conn:
        conn.executescript(
            """
            CREATE TABLE people(id TEXT PRIMARY KEY, name TEXT, role TEXT, bio TEXT DEFAULT '', company TEXT DEFAULT '', position TEXT DEFAULT '', avatar_url TEXT DEFAULT '', active INTEGER DEFAULT 1, deleted INTEGER DEFAULT 0);
            CREATE TABLE tokens(hash TEXT PRIMARY KEY, person_id TEXT, expires REAL, kind TEXT, csrf TEXT);
            """
        )
        conn.execute("INSERT INTO people(id,name,role) VALUES('ua','User A','admin'),('ub','User B','attendee')")
        conn.execute("INSERT INTO tokens(hash,person_id,expires,kind,csrf) VALUES(?,'ua',?,'api','')", (_sha256(tok_a), time.time() + 3600))
        conn.execute("INSERT INTO tokens(hash,person_id,expires,kind,csrf) VALUES(?,'ub',?,'api','')", (_sha256(tok_b), time.time() + 3600))

    monkeypatch.setattr(polls_router, "_db_fn", fresh_db)
    monkeypatch.setattr(partners_router, "_db_fn", fresh_db)
    monkeypatch.setattr(qr_router, "_db_fn", fresh_db)

    app = FastAPI()
    app.include_router(polls_router.router)
    app.include_router(partners_router.router)
    app.include_router(qr_router.router)

    h_a = {"Authorization": f"Bearer {tok_a}"}
    h_b = {"Authorization": f"Bearer {tok_b}"}
    with TestClient(app) as client:
        # Deliberately NEVER call init_tables(); first requests invoke _ensure_tables + BEGIN IMMEDIATE
        assert client.post(
            "/api/v1/polls/poll-sbs2027-focus/vote",
            headers=h_a,
            json={"option_id": "opt-focus-1"},
        ).status_code == 200
        assert client.post(
            "/api/v1/partners/partner-booth-9/book-slot",
            headers=h_a,
            json={"slot_start": "2027-05-20T10:00:00+03:00", "topic": "BD"},
        ).status_code == 201
        qr_tok = client.get("/api/v1/qr/my-badge", headers=h_b).json()["token"]
        assert client.post(
            "/api/v1/qr/scan",
            headers=h_a,
            json={"token": qr_tok, "context": "contact"},
        ).status_code == 200

    # Also verify direct init_tables(raw_conn) commits seed DML so BEGIN IMMEDIATE works immediately
    raw_path = tmp_path / "raw_conn.sqlite3"
    raw = sqlite3.connect(str(raw_path))
    raw.row_factory = sqlite3.Row
    try:
        polls_router.init_tables(raw)
        assert raw.in_transaction is False
        raw.execute("BEGIN IMMEDIATE")
        raw.rollback()

        partners_router.init_tables(raw)
        assert raw.in_transaction is False
        raw.execute("BEGIN IMMEDIATE")
        raw.rollback()
    finally:
        raw.close()


# ---------------------------------------------------------------------------
# P2-08 (AUD03-14) & P2-09 (AUD03-15): Topic routing, 15-min grid, 1:1 overlap, cancel, modality aliases
# ---------------------------------------------------------------------------


def test_p2_08_and_p2_09_routing_grid_overlap_reconcile_cancel_and_modalities(monkeypatch, tmp_path):
    # P2-08: Prefix-based token matching with scoring (no substring collisions, no hyphen double-count)
    assert partners_router.resolve_topic_specialty("Наработка белка в биореакторе") in ("R&D", "GMP")
    assert partners_router.resolve_topic_specialty("Наработка белка") == "R&D"
    assert partners_router.resolve_topic_specialty("Обработка данных") is None
    assert partners_router.resolve_topic_specialty("Отработка методики") == "R&D"
    assert partners_router.resolve_topic_specialty("Переработка образцов") is None
    assert partners_router.resolve_topic_specialty("Контрактное производство") == "GMP"
    assert partners_router.resolve_topic_specialty("Контрактные исследования") == "R&D"
    assert partners_router.resolve_topic_specialty("internal review") is None
    assert partners_router.resolve_topic_specialty("internal assay review") == "R&D"
    assert partners_router.resolve_topic_specialty("intern program") == "HR"
    assert partners_router.resolve_topic_specialty("internship") == "HR"
    assert partners_router.resolve_topic_specialty("Работа и вакансии") == "HR"
    assert partners_router.resolve_topic_specialty("in-licensing") == "BD"
    assert partners_router.resolve_topic_specialty("in-licensing vs preclinical clinical research") == "R&D"

    app_main = _load_fresh_main(monkeypatch, tmp_path, "p2_09.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="Участник Брони 1")
        u2, h2 = _create_attendee(client, ah, name="Участник Брони 2")

        # RecSys modality aliases all work
        for recsys_mod in (
            "biologics_mab_adc",
            "rna_mrna_lnp",
            "diagnostics_ai_bio",
            "gmp_cdmo_analytical",
            "cell_gene",
            "small_molecule",
        ):
            r_mod = client.get("/api/v1/partners", params={"modality": recsys_mod}, headers=h1)
            assert r_mod.status_code == 200 and r_mod.json()["total"] >= 1, f"Failed for modality={recsys_mod}"

        # Off-grid minutes / seconds / microseconds rejected with 422
        for bad_slot in (
            "2027-05-20T10:07:00+03:00",
            "2027-05-20T10:15:30+03:00",
            "2027-05-20T10:30:00.500000+03:00",
        ):
            assert client.post(
                "/api/v1/partners/partner-booth-18/book-slot",
                headers=h1,
                json={"slot_start": bad_slot, "topic": "BD"},
            ).status_code == 422

        # Active 1:1 meeting (11:00..11:30 MSK) blocks overlapping booth bookings at 11:00 and 11:15
        assert client.post(
            "/api/v1/meetings",
            headers=h1,
            json={"person_id": u2["id"], "starts_at": "2027-05-20T11:00:00+03:00", "location": "Стол 1", "title": "1:1"},
        ).status_code == 201
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T11:00:00+03:00", "topic": "BD"},
        ).status_code == 409
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T11:15:00+03:00", "topic": "BD"},
        ).status_code == 409

        # Stale expired (>24h old) pending 1:1 meeting at 13:00 is reconciled and does NOT block booth booking!
        with app_main.db() as conn:
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,created_at) "
                "VALUES('m_stale_partner', ?, ?, '2027-05-20T13:00:00+03:00', 'Стол 3', 'Old', 'pending', '2020-01-01T00:00:00+00:00')",
                (u1["id"], u2["id"]),
            )
        b_after_stale = client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T13:00:00+03:00", "topic": "BD"},
        )
        assert b_after_stale.status_code == 201, b_after_stale.text
        bid = b_after_stale.json()["id"]

        # my-bookings lists it; other user gets 403 on cancel; partner-scoped DELETE cancels & frees slot
        my_b = client.get("/api/v1/partners/my-bookings", headers=h1).json()
        assert my_b["total"] == 1 and my_b["bookings"][0]["id"] == bid
        assert client.delete(f"/api/v1/partners/partner-booth-18/bookings/{bid}", headers=h2).status_code == 403
        assert client.delete(f"/api/v1/partners/partner-booth-18/bookings/{bid}", headers=h1).status_code == 200
        assert client.get("/api/v1/partners/my-bookings", headers=h1).json()["total"] == 0
        assert client.get("/api/v1/partners/my-bookings", params={"include_cancelled": "true"}, headers=h1).json()["total"] == 1

        # Re-booking same slot via UTC timestamp (10:00Z == 13:00+03:00 MSK) now succeeds!
        assert client.post(
            "/api/v1/partners/partner-booth-18/book-slot",
            headers=h1,
            json={"slot_start": "2027-05-20T10:00:00Z", "topic": "BD"},
        ).status_code == 201


# ---------------------------------------------------------------------------
# P2-10 (AUD03-16) & P3-02 (AUD03-21, qr_router): Reconcile commit, auto_release_prevented, prod fail-closed & rotation
# ---------------------------------------------------------------------------


def test_p2_10_qr_reconcile_commit_on_409_and_auto_release_prevented(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "p2_10.sqlite3")
    with TestClient(app_main.app) as client:
        ah = _admin_login(client)
        u1, h1 = _create_attendee(client, ah, name="QR Checkin 1")
        u2, h2 = _create_attendee(client, ah, name="QR Checkin 2")

        # Insert stale pending meeting (>24h old); note main.py was loaded under custom module name!
        with app_main.db() as conn:
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,created_at) "
                "VALUES('m_b2_stale', ?, ?, '2027-05-20T10:00:00+03:00', 'Стол 1', 'Stale', 'pending', '2020-01-01T00:00:00+00:00')",
                (u1["id"], u2["id"]),
            )
        u2_tok = client.get("/api/v1/qr/my-badge", headers=h2).json()["token"]
        r_409 = client.post(
            "/api/v1/qr/scan",
            headers=h1,
            json={"token": u2_tok, "context": "meeting_checkin", "meeting_id": "m_b2_stale"},
        )
        assert r_409.status_code == 409
        with app_main.db() as conn:
            st = conn.execute("SELECT status FROM meetings WHERE id='m_b2_stale'").fetchone()["status"]
        assert st == "expired", f"reconcile_meeting_statuses must commit even when raising 409! got {st!r}"

        # Accepted meeting in progress (started 6 minutes ago, still within 30-min duration)
        started_6m_ago = (datetime.now(timezone.utc) - timedelta(minutes=6)).isoformat()
        with app_main.db() as conn:
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,created_at) "
                "VALUES('m_b2_live', ?, ?, ?, 'Стол 4', 'Live', 'accepted', ?)",
                (u1["id"], u2["id"], started_6m_ago, started_6m_ago),
            )
            assert qr_router.is_meeting_checked_in(conn, "m_b2_live") is False
            assert qr_router.should_auto_release_meeting(conn, "m_b2_live", started_6m_ago) is True

        before = client.get("/api/v1/qr/meetings/m_b2_live/checkin-status", headers=h1).json()
        assert before["checked_in"] is False
        assert before["auto_release_prevented"] is False
        assert before["auto_release_due"] is True

        # Check in via QR -> prevents auto-release!
        ok = client.post(
            "/api/v1/qr/scan",
            headers=h1,
            json={"token": u2_tok, "context": "meeting_checkin", "meeting_id": "m_b2_live"},
        )
        assert ok.status_code == 200 and ok.json()["auto_release_prevented"] is True

        after = client.get("/api/v1/qr/meetings/m_b2_live/checkin-status", headers=h1).json()
        assert after["checked_in"] is True
        assert after["auto_release_prevented"] is True
        assert after["auto_release_due"] is False
        with app_main.db() as conn:
            assert qr_router.is_meeting_checked_in(conn, "m_b2_live") is True
            assert qr_router.should_auto_release_meeting(conn, "m_b2_live", started_6m_ago) is False


def test_p3_02_qr_fail_closed_in_prod_and_secret_rotation(monkeypatch):
    monkeypatch.delenv("SBS_TESTING", raising=False)
    monkeypatch.setenv("SBS_ENV", "production")
    monkeypatch.delenv("SBS_QR_SECRET", raising=False)
    monkeypatch.delenv("SBS_SECRET", raising=False)
    monkeypatch.delenv("ADMIN_CODE", raising=False)
    monkeypatch.delenv("SBS_QR_SECRET_PREV", raising=False)

    # 1) Missing secret -> RuntimeError
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_prod")

    # 2) Dev secret -> RuntimeError
    monkeypatch.setenv("SBS_QR_SECRET", "sbs-2027-dev-secret")
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_prod")

    # 3) Short secret -> RuntimeError
    monkeypatch.setenv("SBS_QR_SECRET", "short-secret")
    with pytest.raises(RuntimeError):
        qr_router.sign_qr_token("u_prod")

    # 4) Whitespace-only SBS_QR_SECRET falls back cleanly to strong SBS_SECRET
    monkeypatch.setenv("SBS_QR_SECRET", "   ")
    monkeypatch.setenv("SBS_SECRET", "prod-fallback-secret-0123456789")
    tok_fb, _, _ = qr_router.sign_qr_token("u_fb")
    assert qr_router.verify_qr_token(tok_fb)["uid"] == "u_fb"

    # 5) Key rotation via SBS_QR_SECRET_PREV (including comma-separated list & ignoring weak/dev prev secrets)
    monkeypatch.setenv("SBS_QR_SECRET", "prod-key-v1-aaaaaaaaaaaaaaaaaaaa")
    tok_v1, _, _ = qr_router.sign_qr_token("u_rot")
    monkeypatch.setenv("SBS_QR_SECRET", "prod-key-v2-bbbbbbbbbbbbbbbbbbbb")
    tok_v2, _, _ = qr_router.sign_qr_token("u_rot")
    monkeypatch.setenv("SBS_QR_SECRET", "prod-key-v3-cccccccccccccccccccc")
    monkeypatch.setenv(
        "SBS_QR_SECRET_PREV",
        "sbs-2027-dev-secret, tiny, prod-key-v2-bbbbbbbbbbbbbbbbbbbb, prod-key-v1-aaaaaaaaaaaaaaaaaaaa",
    )
    tok_v3, _, _ = qr_router.sign_qr_token("u_rot")
    assert qr_router.verify_qr_token(tok_v1)["uid"] == "u_rot"
    assert qr_router.verify_qr_token(tok_v2)["uid"] == "u_rot"
    assert qr_router.verify_qr_token(tok_v3)["uid"] == "u_rot"

    # Dropping SBS_QR_SECRET_PREV immediately invalidates rotated-out keys
    monkeypatch.delenv("SBS_QR_SECRET_PREV", raising=False)
    assert qr_router.verify_qr_token(tok_v3)["uid"] == "u_rot"
    for old_tok in (tok_v1, tok_v2):
        with pytest.raises(Exception) as exc:
            qr_router.verify_qr_token(old_tok)
        assert getattr(exc.value, "status_code", None) == 403
