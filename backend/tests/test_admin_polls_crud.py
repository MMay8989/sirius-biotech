"""Regression tests for Issue #24 (@ehot14x): Admin poll edit, close/reopen, and delete,
poll ordering & Cache-Control headers, SSE broadcasts, and admin directory visibility toggle."""
import asyncio
import importlib.util
import sys
import time
from pathlib import Path

from fastapi.testclient import TestClient


def _load_fresh_main(monkeypatch, tmp_path, db_name: str, *, require_onboarding: bool = False):
    monkeypatch.setenv("DATABASE_PATH", str(tmp_path / db_name))
    monkeypatch.setenv("ADMIN_CODE", "admin-test-secret-code-123456")
    monkeypatch.setenv("ADMIN_VIEWER_CODE", "viewer-test-secret-code-123456")
    monkeypatch.setenv("COOKIE_SECURE", "false")
    if require_onboarding:
        monkeypatch.delenv("SBS_TESTING", raising=False)
        monkeypatch.setenv("SBS_REQUIRE_VERIFIED_ONBOARDING", "1")
        monkeypatch.setenv("SBS_ENV", "production")
    else:
        monkeypatch.setenv("SBS_TESTING", "1")
        monkeypatch.delenv("SBS_REQUIRE_VERIFIED_ONBOARDING", raising=False)
        monkeypatch.setenv("SBS_ENV", "local-demo")

    backend_dir = Path(__file__).resolve().parent.parent
    if str(backend_dir) not in sys.path:
        sys.path.insert(0, str(backend_dir))
    spec = importlib.util.spec_from_file_location("sbs_admin_polls_crud_main", backend_dir / "main.py")
    assert spec is not None and spec.loader is not None
    app_main = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(app_main)
    return app_main


def _admin_login(client: TestClient, code: str) -> dict[str, str]:
    r = client.post("/admin/login", json={"code": code})
    assert r.status_code == 200, r.text
    body = r.json()
    csrf = body.get("csrf") or body.get("csrf_token") or ""
    assert csrf, f"Missing csrf in {body}"
    return {"X-CSRF-Token": csrf}


def _attendee_headers(client: TestClient, admin_headers: dict[str, str], name: str = "Poll Attendee", **extra) -> tuple[dict, dict[str, str]]:
    created = client.post(
        "/admin/api/participants",
        headers=admin_headers,
        json={"name": name, "role": "attendee", **extra},
    )
    assert created.status_code == 201, created.text
    body = created.json()
    login = client.post("/api/v1/auth/login", json={"code": body["code"]})
    assert login.status_code == 200, login.text
    return body, {"Authorization": f"Bearer {login.json()['access_token']}"}


def test_admin_poll_edit_close_reopen_and_delete(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "polls_crud.sqlite3")

    with TestClient(app_main.app) as client:
        headers = _admin_login(client, "admin-test-secret-code-123456")

        # 1. Create poll via /admin/polls-api (cookie + CSRF)
        cr = client.post(
            "/admin/polls-api",
            headers=headers,
            json={
                "question": "Исходный вопрос опроса?",
                "description": "Описание 1",
                "options": ["Вариант А", "Вариант Б"],
                "status": "active",
            },
        )
        assert cr.status_code == 201, cr.text
        poll = cr.json()
        poll_id = poll["id"]

        # 2. Edit question, description, and options
        ed = client.put(
            f"/admin/polls-api/{poll_id}",
            headers=headers,
            json={
                "question": "Обновлённый вопрос опроса?",
                "description": "Описание 2",
                "options": ["Вариант А", "Вариант В", "Вариант Г"],
            },
        )
        assert ed.status_code == 200, ed.text
        edited = ed.json()
        assert edited["question"] == "Обновлённый вопрос опроса?"
        assert edited["description"] == "Описание 2"
        assert [o["text"] for o in edited["options"]] == ["Вариант А", "Вариант В", "Вариант Г"]

        # 3. Close poll -> verify status == closed; then reopen -> active
        cl = client.post(f"/admin/polls-api/{poll_id}/close", headers=headers)
        assert cl.status_code == 200, cl.text
        assert cl.json()["status"] == "closed"

        ro = client.post(f"/admin/polls-api/{poll_id}/reopen", headers=headers)
        assert ro.status_code == 200, ro.text
        assert ro.json()["status"] == "active"

        # 4. Viewer role gets 403 on edit/close/delete
        viewer_client = TestClient(app_main.app)
        v_headers = _admin_login(viewer_client, "viewer-test-secret-code-123456")
        v_list = viewer_client.get("/admin/polls-api", headers=v_headers)
        assert v_list.status_code == 200
        assert v_list.headers.get("cache-control") == "no-store"
        assert viewer_client.put(
            f"/admin/polls-api/{poll_id}", headers=v_headers, json={"status": "closed"}
        ).status_code == 403
        assert viewer_client.post(
            f"/admin/polls-api/{poll_id}/close", headers=v_headers
        ).status_code == 403
        assert viewer_client.delete(
            f"/admin/polls-api/{poll_id}", headers=v_headers
        ).status_code == 403

        # 5. Delete poll -> disappears from list & 404 on second delete
        dl = client.delete(f"/admin/polls-api/{poll_id}", headers=headers)
        assert dl.status_code == 200, dl.text
        assert dl.json()["deleted_id"] == poll_id
        listed = client.get("/admin/polls-api", headers=headers).json()["polls"]
        assert all(p["id"] != poll_id for p in listed)
        assert client.delete(f"/admin/polls-api/{poll_id}", headers=headers).status_code == 404


def test_polls_newest_first_cache_control_and_sse_broadcast(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "polls_order_sse.sqlite3")

    with TestClient(app_main.app) as client:
        # Unauthenticated GET /api/v1/polls must remain 401
        assert client.get("/api/v1/polls").status_code == 401

        adm_headers = _admin_login(client, "admin-test-secret-code-123456")
        att_body, att_headers = _attendee_headers(client, adm_headers, name="Mobile Voter")

        # Register SSE listener for attendee to verify live content_updated broadcasts
        loop = asyncio.new_event_loop()
        q: asyncio.Queue = asyncio.Queue(maxsize=20)
        entry = (loop, q, app_main.digest(att_headers["Authorization"][7:]), time.time() + 3600)
        app_main.sse_register(att_body["profile"]["id"], entry)
        try:
            loop.run_until_complete(asyncio.sleep(0))
            while not q.empty():
                q.get_nowait()

            p1 = client.post(
                "/admin/polls-api",
                headers=adm_headers,
                json={"question": "Первый новый опрос?", "options": ["Да", "Нет"]},
            )
            assert p1.status_code == 201, p1.text
            p1_id = p1.json()["id"]
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "polls", "id": p1_id, "action": "create"}

            time.sleep(0.01)

            p2 = client.post(
                "/admin/polls-api",
                headers=adm_headers,
                json={"question": "Самый свежий опрос?", "options": ["Опция 1", "Опция 2"]},
            )
            assert p2.status_code == 201, p2.text
            p2_id = p2.json()["id"]
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "polls", "id": p2_id, "action": "create"}

            # Mobile GET /api/v1/polls returns Cache-Control: no-store and newest poll FIRST
            mobile_res = client.get("/api/v1/polls", headers=att_headers)
            assert mobile_res.status_code == 200, mobile_res.text
            assert mobile_res.headers.get("cache-control") == "no-store"
            mobile_ids = [p["id"] for p in mobile_res.json()["polls"]]
            assert mobile_ids[0] == p2_id, f"Expected newest poll {p2_id} first, got {mobile_ids}"
            assert mobile_ids[1] == p1_id, f"Expected second-newest poll {p1_id} second, got {mobile_ids}"

            # Admin list endpoints also return Cache-Control: no-store
            adm_api_login = client.post("/api/v1/auth/login", json={"code": "admin-test-secret-code-123456"})
            assert adm_api_login.status_code == 200, adm_api_login.text
            adm_bearer = {"Authorization": f"Bearer {adm_api_login.json()['access_token']}"}
            for admin_path, hdrs in (
                ("/api/v1/admin/polls", adm_bearer),
                ("/admin/polls-api", adm_headers),
            ):
                adm_res = client.get(admin_path, headers=hdrs)
                assert adm_res.status_code == 200, adm_res.text
                assert adm_res.headers.get("cache-control") == "no-store"

            # Close, reopen, and delete emit content_updated SSE events
            assert client.post(f"/admin/polls-api/{p2_id}/close", headers=adm_headers).status_code == 200
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload["kind"] == "polls" and payload["id"] == p2_id

            assert client.post(f"/admin/polls-api/{p2_id}/reopen", headers=adm_headers).status_code == 200
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload["kind"] == "polls" and payload["id"] == p2_id

            assert client.delete(f"/admin/polls-api/{p2_id}", headers=adm_headers).status_code == 200
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "polls", "id": p2_id, "action": "delete"}
        finally:
            app_main.sse_unregister(att_body["profile"]["id"], entry)
            loop.close()


def test_admin_participant_publish_in_directory_preserves_bt_i_012_and_toggles_visibility(monkeypatch, tmp_path):
    app_main = _load_fresh_main(monkeypatch, tmp_path, "participants_visibility.sqlite3", require_onboarding=True)
    assert app_main.onboarding_gate_enabled() is True

    with TestClient(app_main.app) as client:
        adm_headers = _admin_login(client, "admin-test-secret-code-123456")

        # 1. Onboarded viewer attendee created via publish_in_directory=True
        viewer_created, viewer_headers = _attendee_headers(
            client,
            adm_headers,
            name="Onboarded Viewer",
            company="Sirius Lab",
            publish_in_directory=True,
        )
        viewer_id = viewer_created["profile"]["id"]
        assert viewer_created["email_verified"] is True
        assert viewer_created["profile_completed"] is True
        assert viewer_created["in_directory"] is True

        # Register SSE listener on viewer to check participant create/patch/delete broadcasts
        loop = asyncio.new_event_loop()
        q: asyncio.Queue = asyncio.Queue(maxsize=20)
        entry = (loop, q, app_main.digest(viewer_headers["Authorization"][7:]), time.time() + 3600)
        app_main.sse_register(viewer_id, entry)
        try:
            loop.run_until_complete(asyncio.sleep(0))
            while not q.empty():
                q.get_nowait()

            # 2. Default POST /admin/api/participants preserves BT-I-012 (email_verified=0, profile_completed=0)
            default_res = client.post(
                "/admin/api/participants",
                headers=adm_headers,
                json={"name": "Default Unverified", "company": "Stealth Bio"},
            )
            assert default_res.status_code == 201, default_res.text
            default_body = default_res.json()
            default_id = default_body["profile"]["id"]
            assert default_body["email_verified"] is False
            assert default_body["profile_completed"] is False
            assert default_body["in_directory"] is False
            with app_main.db() as conn:
                row = conn.execute(
                    "SELECT email_verified, profile_completed, consent_accepted_at FROM people WHERE id=?",
                    (default_id,),
                ).fetchone()
                assert row["email_verified"] == 0
                assert row["profile_completed"] == 0
                assert row["consent_accepted_at"] == ""

            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "participants", "id": default_id, "action": "create"}

            # 3. POST /admin/api/participants with publish_in_directory=True is immediately visible in GET /api/v1/people
            pub_res = client.post(
                "/admin/api/participants",
                headers=adm_headers,
                json={"name": "Published Attendee", "company": "Visible Bio", "publish_in_directory": True},
            )
            assert pub_res.status_code == 201, pub_res.text
            pub_body = pub_res.json()
            pub_id = pub_body["profile"]["id"]
            assert pub_body["email_verified"] is True
            assert pub_body["profile_completed"] is True
            assert pub_body["in_directory"] is True
            with app_main.db() as conn:
                pub_row = conn.execute(
                    "SELECT email_verified, profile_completed, consent_accepted_at FROM people WHERE id=?",
                    (pub_id,),
                ).fetchone()
                assert pub_row["email_verified"] == 1
                assert pub_row["profile_completed"] == 1
                assert pub_row["consent_accepted_at"] != ""

            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "participants", "id": pub_id, "action": "create"}

            # Verify directory visibility for onboarded attendee and absence of admin-only keys in public_person()
            people_res = client.get("/api/v1/people", headers=viewer_headers)
            assert people_res.status_code == 200, people_res.text
            people_items = people_res.json()["items"]
            people_ids = {p["id"] for p in people_items}
            assert pub_id in people_ids
            assert default_id not in people_ids
            pub_card = next(p for p in people_items if p["id"] == pub_id)
            assert "in_directory" not in pub_card
            assert "email_verified" not in pub_card
            assert "profile_completed" not in pub_card

            # Verify GET /admin/api/participants exposes email_verified, profile_completed, in_directory
            admin_list = {p["id"]: p for p in client.get("/admin/api/participants", headers=adm_headers).json()}
            assert admin_list[default_id]["email_verified"] is False
            assert admin_list[default_id]["profile_completed"] is False
            assert admin_list[default_id]["in_directory"] is False
            assert admin_list[pub_id]["email_verified"] is True
            assert admin_list[pub_id]["profile_completed"] is True
            assert admin_list[pub_id]["in_directory"] is True

            # 4. PATCH publish_in_directory=True makes default participant visible in directory
            patch_on = client.patch(
                f"/admin/api/participants/{default_id}",
                headers=adm_headers,
                json={"publish_in_directory": True},
            )
            assert patch_on.status_code == 200, patch_on.text
            patch_on_body = patch_on.json()
            assert patch_on_body["email_verified"] is True
            assert patch_on_body["profile_completed"] is True
            assert patch_on_body["in_directory"] is True
            with app_main.db() as conn:
                consent_ts = conn.execute(
                    "SELECT consent_accepted_at FROM people WHERE id=?", (default_id,)
                ).fetchone()["consent_accepted_at"]
                assert consent_ts != ""

            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "participants", "id": default_id, "action": "update"}

            people_after_on = {p["id"] for p in client.get("/api/v1/people", headers=viewer_headers).json()["items"]}
            assert default_id in people_after_on

            # 5. PATCH publish_in_directory=False hides participant from directory cleanly
            patch_off = client.patch(
                f"/admin/api/participants/{default_id}",
                headers=adm_headers,
                json={"publish_in_directory": False},
            )
            assert patch_off.status_code == 200, patch_off.text
            patch_off_body = patch_off.json()
            assert patch_off_body["profile_completed"] is False
            assert patch_off_body["in_directory"] is False

            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "participants", "id": default_id, "action": "update"}

            admin_list_after = {p["id"]: p for p in client.get("/admin/api/participants", headers=adm_headers).json()}
            assert admin_list_after[default_id]["profile_completed"] is False
            assert admin_list_after[default_id]["in_directory"] is False

            people_after_off = {p["id"] for p in client.get("/api/v1/people", headers=viewer_headers).json()["items"]}
            assert default_id not in people_after_off

            # 6. DELETE emits content_updated SSE event too
            del_res = client.delete(f"/admin/api/participants/{default_id}", headers=adm_headers)
            assert del_res.status_code == 200, del_res.text
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == "content_updated" and payload == {"kind": "participants", "id": default_id, "action": "delete"}
        finally:
            app_main.sse_unregister(viewer_id, entry)
            loop.close()
