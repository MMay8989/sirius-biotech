"""Regression suite for GitHub Issues #24 & #17 (News publication visibility,
strict reverse-chronological ordering by `published_at DESC`, SSE `content_updated`
broadcasting, `Cache-Control: no-store`) and BUG-CC-10 (400 vs 401 on invalid OTP
for authenticated password-change and account-deletion endpoints).
"""
from __future__ import annotations

import asyncio
import importlib.util
import json
import os
import secrets
import sys
import time
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

_spec = importlib.util.spec_from_file_location('sbs_news_chronology_main', BACKEND_DIR / 'main.py')
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setenv('ADMIN_CODE', secrets.token_urlsafe(32))
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setenv('SBS_TESTING', '1')
    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    db_file = str(tmp_path / 'news_chronology.sqlite3')
    monkeypatch.setattr(m, 'DB', db_file)
    monkeypatch.setattr(m, 'DB_PATH', db_file)
    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()
    with TestClient(m.app) as c:
        yield c
    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()


def admin_headers(c: TestClient) -> dict[str, str]:
    resp = c.post('/admin/login', json={'code': os.environ['ADMIN_CODE']})
    assert resp.status_code == 200, resp.text
    return {'X-CSRF-Token': resp.json()['csrf_token']}


def make_attendee(
    c: TestClient,
    adm: dict[str, str],
    name: str,
    *,
    email: str | None = None,
    interests: list[str] | None = None,
) -> tuple[dict, dict[str, str]]:
    with m.db() as conn:
        conn.execute('DELETE FROM rate_limits')
    payload: dict = {'name': name, 'role': 'attendee'}
    if email:
        payload['recovery_email'] = email
    created = c.post('/admin/api/participants', headers=adm, json=payload)
    assert created.status_code == 201, created.text
    body = created.json()
    login = c.post('/api/v1/auth/login', json={'code': body['code']})
    assert login.status_code == 200, login.text
    headers = {'Authorization': 'Bearer ' + login.json()['access_token']}
    if interests is not None:
        patch = c.patch('/api/v1/me/profile', headers=headers, json={'interests': interests})
        assert patch.status_code == 200, patch.text
    return body['profile'], headers


def test_draft_visible_in_admin_and_absent_from_attendee_and_public_feeds(client):
    """Draft created in Admin is visible in /admin/api/posts and ABSENT from
    /api/v1/bootstrap, /api/v1/public/bootstrap, /api/v1/guest/bootstrap, and /api/v1/news.
    """
    adm = admin_headers(client)
    _, h_att = make_attendee(client, adm, 'Draft Viewer')

    draft_resp = client.post(
        '/admin/api/posts',
        headers=adm,
        json={'title': 'Internal Draft Only', 'description': 'Not published yet', 'label': 'DRAFT'},
    )
    assert draft_resp.status_code == 201, draft_resp.text
    draft = draft_resp.json()
    assert draft['created_at']
    assert draft['published_at'] == ''

    admin_ids = {item['id'] for item in client.get('/admin/api/posts', headers=adm).json()}
    assert draft['id'] in admin_ids

    boot_ids = {item['id'] for item in client.get('/api/v1/bootstrap', headers=h_att).json()['posts']}
    pub_ids = {item['id'] for item in client.get('/api/v1/public/bootstrap').json()['posts']}
    guest_ids = {item['id'] for item in client.get('/api/v1/guest/bootstrap').json()['posts']}
    news_ids = {item['id'] for item in client.get('/api/v1/news', headers=h_att).json()['items']}
    news_anon_ids = {item['id'] for item in client.get('/api/v1/news').json()['items']}

    for feed_ids in (boot_ids, pub_ids, guest_ids, news_ids, news_anon_ids):
        assert draft['id'] not in feed_ids


def test_sequential_publications_ordered_newest_first_in_bootstrap_and_news(client):
    """Two posts published sequentially -> later post appears ABOVE earlier post
    in both /api/v1/bootstrap and /api/v1/news (and public/guest bootstrap),
    and both appear above undated ARCHIVE2026 items.
    """
    adm = admin_headers(client)
    _, h_att = make_attendee(client, adm, 'Chrono Reader')

    first = client.post(
        '/admin/api/posts',
        headers=adm,
        json={'title': 'First Breaking News', 'description': 'Published first', 'label': 'PUBLISHED'},
    )
    assert first.status_code == 201, first.text
    p1 = first.json()
    assert p1['published_at']
    assert p1['date']  # Default MSK YYYY-MM-DD auto-filled when omitted

    time.sleep(0.01)

    second = client.post(
        '/admin/api/posts',
        headers=adm,
        json={'title': 'Second Breaking News', 'description': 'Published second', 'label': 'PUBLISHED'},
    )
    assert second.status_code == 201, second.text
    p2 = second.json()
    assert p2['published_at'] > p1['published_at']

    for endpoint, key, hdrs in (
        ('/api/v1/bootstrap', 'posts', h_att),
        ('/api/v1/public/bootstrap', 'posts', {}),
        ('/api/v1/guest/bootstrap', 'posts', {}),
        ('/api/v1/news', 'items', h_att),
        ('/api/v1/news', 'items', {}),
    ):
        resp = client.get(endpoint, headers=hdrs)
        assert resp.status_code == 200, resp.text
        ids = [item['id'] for item in resp.json()[key]]
        assert ids[0] == p2['id'], f'{endpoint}: expected p2 first, got {ids[:4]}'
        assert ids[1] == p1['id'], f'{endpoint}: expected p1 second, got {ids[:4]}'


def test_earlier_draft_published_later_jumps_above_earlier_published_post(client):
    """Earlier saved draft published later gets `published_at = now` and jumps ABOVE
    an earlier published post; editing an already-published post preserves its
    original `published_at`; reverting to DRAFT clears `published_at` and hides it.
    """
    adm = admin_headers(client)
    _, h_att = make_attendee(client, adm, 'Draft Promoter')

    # 1. Save draft FIRST (oldest created_at, old editorial date).
    early_draft = client.post(
        '/admin/api/posts',
        headers=adm,
        json={'title': 'Early Draft', 'description': 'Created first', 'date': '2026-05-01', 'label': 'DRAFT'},
    ).json()
    assert early_draft['published_at'] == ''

    time.sleep(0.01)

    # 2. Create and publish Post A SECOND.
    post_a = client.post(
        '/admin/api/posts',
        headers=adm,
        json={'title': 'Published Earlier', 'description': 'Live first', 'label': 'PUBLISHED'},
    ).json()
    assert post_a['published_at']

    time.sleep(0.01)

    # 3. Publish the earlier draft THIRD -> its published_at is NOW (> post_a.published_at).
    promoted = client.put(
        f"/admin/api/posts/{early_draft['id']}",
        headers=adm,
        json={'title': 'Early Draft Now Live', 'description': 'Published later', 'label': 'PUBLISHED'},
    )
    assert promoted.status_code == 200, promoted.text
    promoted_item = promoted.json()
    assert promoted_item['created_at'] == early_draft['created_at']
    assert promoted_item['published_at'] > post_a['published_at']
    assert promoted_item['date'] == '2026-05-01'

    boot_ids = [item['id'] for item in client.get('/api/v1/bootstrap', headers=h_att).json()['posts']]
    news_ids = [item['id'] for item in client.get('/api/v1/news', headers=h_att).json()['items']]
    assert boot_ids[:2] == [early_draft['id'], post_a['id']]
    assert news_ids[:2] == [early_draft['id'], post_a['id']]

    # 4. Typo edit on already-published post_a MUST preserve post_a.published_at (does NOT jump above promoted).
    time.sleep(0.01)
    edited_a = client.put(
        f"/admin/api/posts/{post_a['id']}",
        headers=adm,
        json={'title': 'Published Earlier (typo fixed)', 'description': 'Live first', 'label': 'PUBLISHED'},
    ).json()
    assert edited_a['published_at'] == post_a['published_at']
    news_ids_after_edit = [item['id'] for item in client.get('/api/v1/news', headers=h_att).json()['items']]
    assert news_ids_after_edit[:2] == [early_draft['id'], post_a['id']]

    # 5. Reverting promoted back to DRAFT clears published_at and removes it from attendee feeds.
    reverted = client.put(
        f"/admin/api/posts/{early_draft['id']}",
        headers=adm,
        json={'title': 'Unpublished', 'description': 'Back to draft', 'label': 'DRAFT'},
    ).json()
    assert reverted['published_at'] == ''
    news_ids_reverted = [item['id'] for item in client.get('/api/v1/news', headers=h_att).json()['items']]
    assert early_draft['id'] not in news_ids_reverted
    assert news_ids_reverted[0] == post_a['id']


def test_two_attendees_with_different_interests_see_identical_chronological_order(client):
    """Two different attendee accounts with disjoint biotech interests see the
    exact same deterministic chronological order in /api/v1/bootstrap and /api/v1/news.
    """
    adm = admin_headers(client)
    _, h_alice = make_attendee(client, adm, 'Alice Gene', interests=['Генная терапия', 'CRISPR', 'AAV-векторы'])
    _, h_bob = make_attendee(client, adm, 'Bob Invest', interests=['Инвестиции', 'Стартапы', 'Партнёрство'])

    created_ids = []
    for title, desc in (
        ('CRISPR gene therapy breakthrough', 'Генная терапия и CRISPR-редактирование'),
        ('Venture capital panel update', 'Инвестиции и стартапы на саммите'),
        ('mRNA vaccine clinical results', 'мРНК-платформа и доклиника'),
    ):
        resp = client.post(
            '/admin/api/posts',
            headers=adm,
            json={'title': title, 'description': desc, 'label': 'PUBLISHED'},
        )
        assert resp.status_code == 201, resp.text
        created_ids.append(resp.json()['id'])
        time.sleep(0.01)

    # Also verify an ADAPTED2027 post with an explicit newer published_at sorts strictly by published_at DESC.
    with m.db() as conn:
        adapted_post = {
            'id': 'adapted-2027-news-latest',
            'title': 'Adapted 2027 Keynote Announcement',
            'description': 'Official 2027 update',
            'label': 'ADAPTED2027',
            'published_at': '2099-01-01T00:00:00.000000+00:00',
            'date': '2027-05-20',
        }
        conn.execute(
            'INSERT INTO content(kind,id,data) VALUES(?,?,?)',
            ('posts', adapted_post['id'], json.dumps(adapted_post, ensure_ascii=False)),
        )

    alice_boot = [p['id'] for p in client.get('/api/v1/bootstrap', headers=h_alice).json()['posts']]
    bob_boot = [p['id'] for p in client.get('/api/v1/bootstrap', headers=h_bob).json()['posts']]
    alice_news = [p['id'] for p in client.get('/api/v1/news', headers=h_alice).json()['items']]
    bob_news = [p['id'] for p in client.get('/api/v1/news', headers=h_bob).json()['items']]

    expected_top4 = ['adapted-2027-news-latest', created_ids[2], created_ids[1], created_ids[0]]
    assert alice_boot == bob_boot == alice_news == bob_news
    assert alice_news[:4] == expected_top4


def test_cache_control_no_store_headers_and_sse_content_updated_broadcast(client):
    """Cache-Control: no-store must be present on /api/v1/news, /api/v1/bootstrap,
    /api/v1/public/bootstrap, and /api/v1/guest/bootstrap; admin create/edit/delete
    must broadcast SSE `content_updated` to all connected clients.
    """
    adm = admin_headers(client)
    p1, h1 = make_attendee(client, adm, 'SSE Listener One')
    p2, h2 = make_attendee(client, adm, 'SSE Listener Two')

    for path, hdrs in (
        ('/api/v1/news', h1),
        ('/api/v1/news', {}),
        ('/api/v1/bootstrap', h1),
        ('/api/v1/public/bootstrap', {}),
        ('/api/v1/guest/bootstrap', {}),
    ):
        resp = client.get(path, headers=hdrs)
        assert resp.status_code == 200, resp.text
        assert resp.headers.get('cache-control') == 'no-store', (
            f'Expected Cache-Control: no-store on {path}, got {resp.headers.get("cache-control")!r}'
        )

    loop = asyncio.new_event_loop()
    q1: asyncio.Queue = asyncio.Queue(maxsize=20)
    q2: asyncio.Queue = asyncio.Queue(maxsize=20)
    e1 = (loop, q1, m.digest(h1['Authorization'][7:]), time.time() + 3600)
    e2 = (loop, q2, m.digest(h2['Authorization'][7:]), time.time() + 3600)
    m.sse_register(p1['id'], e1)
    m.sse_register(p2['id'], e2)
    try:
        # Flush and drain initial presence events queued via call_soon_threadsafe.
        loop.run_until_complete(asyncio.sleep(0))
        for q in (q1, q2):
            while not q.empty():
                q.get_nowait()

        created = client.post(
            '/admin/api/posts',
            headers=adm,
            json={'title': 'Live SSE Post', 'description': 'Draft first', 'label': 'DRAFT'},
        ).json()
        pid = created['id']

        for q in (q1, q2):
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == 'content_updated'
            assert payload == {'kind': 'posts', 'id': pid, 'action': 'create'}

        assert client.put(
            f'/admin/api/posts/{pid}',
            headers=adm,
            json={'title': 'Live SSE Post', 'description': 'Now published', 'label': 'PUBLISHED'},
        ).status_code == 200
        for q in (q1, q2):
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == 'content_updated'
            assert payload == {'kind': 'posts', 'id': pid, 'action': 'publish'}

        assert client.delete(f'/admin/api/posts/{pid}', headers=adm).status_code == 200
        for q in (q1, q2):
            ev, payload = loop.run_until_complete(asyncio.wait_for(q.get(), timeout=1.0))
            assert ev == 'content_updated'
            assert payload == {'kind': 'posts', 'id': pid, 'action': 'delete'}
    finally:
        m.sse_unregister(p1['id'], e1)
        m.sse_unregister(p2['id'], e2)
        loop.close()


def test_bug_cc_10_invalid_or_expired_confirmation_codes_return_400_not_401(client):
    """BUG-CC-10: Authenticated /me/password/change and /me/delete-confirm must return
    HTTP 400 (NOT 401) for invalid or expired 6-digit email confirmation codes so
    valid mobile sessions are never force-logged out.
    """
    adm = admin_headers(client)
    user, hdrs = make_attendee(client, adm, 'Code Tester', email='codetest@example.org')

    # 1. Missing code (never requested) -> 400
    assert client.post(
        '/api/v1/me/password/change',
        headers=hdrs,
        json={'code': '123456', 'password': 'VeryStrongPassword!2027'},
    ).status_code == 400
    assert client.post('/api/v1/me/delete-confirm', headers=hdrs, json={'code': '123456'}).status_code == 400

    # 2. Wrong 6-digit confirmation code -> 400 (session stays valid)
    req_pw = client.post('/api/v1/me/password/request-code', headers=hdrs)
    assert req_pw.status_code == 200, req_pw.text
    pw_code = req_pw.json()['demo_code']
    wrong_pw = '000000' if pw_code != '000000' else '111111'
    assert client.post(
        '/api/v1/me/password/change',
        headers=hdrs,
        json={'code': wrong_pw, 'password': 'VeryStrongPassword!2027'},
    ).status_code == 400

    req_del = client.post('/api/v1/me/delete-request', headers=hdrs)
    assert req_del.status_code == 200, req_del.text
    del_code = req_del.json()['demo_code']
    wrong_del = '000000' if del_code != '000000' else '111111'
    assert client.post('/api/v1/me/delete-confirm', headers=hdrs, json={'code': wrong_del}).status_code == 400

    # 3. Expired confirmation codes -> 400
    with m.db() as conn:
        conn.execute('UPDATE password_reset_codes SET expires=? WHERE person_id=?', (time.time() - 10, user['id']))
        conn.execute('UPDATE delete_codes SET expires=? WHERE person_id=?', (time.time() - 10, user['id']))
    assert client.post(
        '/api/v1/me/password/change',
        headers=hdrs,
        json={'code': pw_code, 'password': 'VeryStrongPassword!2027'},
    ).status_code == 400
    assert client.post('/api/v1/me/delete-confirm', headers=hdrs, json={'code': del_code}).status_code == 400

    # Session must still be completely valid!
    assert client.get('/api/v1/me', headers=hdrs).status_code == 200
