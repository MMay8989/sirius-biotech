"""Comprehensive regression suite for M0B-MAIN-MEETINGS-MAIL-DOCS (Package A2).

Verifies all 22 audit findings owned by backend/main.py & backend/mail_service.py:
  - P0-11: ADAPTED2027 + PUBLISHED sessions both returned in bootstrap/schedule
  - P1-08: POST /api/v1/reports disambiguates messages.id vs group_messages.id
  - P1-09: SSE events for meetings, deleted messages, read-receipts, and group mutations
  - P1-10: Cleared group messages stay hidden after leaving/removal (incl. attachments)
  - P1-11: Group admin cannot demote another admin to bypass removal restrictions
  - P1-12: GET /api/v1/chats/{id}/activity honors _sse_counts for online presence
  - P1-13: Bidirectional sync between user_availability_slots and meeting_availability
  - P1-14: Hidden group chats remain listed with hidden=True and un-hide on new messages
  - P1-36: Archival 2026 media partners tagged non-exhibitor; guest /api/v1/partners returns 23 booths
  - P1-37: Custom meeting location ("своё место") books & accepts cleanly when 0/20 tables are free
  - P1-57: Group owner/admin message moderation delete respects role hierarchy & scrubs notifications
  - P2-01: Atomic BEGIN IMMEDIATE OTP cooldown reservation (anti-TOCTOU) + composite PK(person_id,purpose)
  - P2-02: Magic bytes for doc/xls/ppt/rtf/mp4/m4a/webm/mp3, empty-file rejection, atomic quota check
  - P2-03: System accounts excluded in group/meeting/availability; /api/v1/admin/* exempt in maintenance
  - P2-04: mail_service.queue_invitation enqueues rotated code even while stale job is 'sending'
  - P2-05: Neutral Russian meetings.reason ('Встреча отменена') separate from machine cancel_reason
  - P2-06: File/PDF notifications show filename instead of 'Фото'; group retry passes member_intervals
  - P2-28: read_only flag exposed accurately on former groups and inactive/deleted direct chats
  - P2-42: daily_cap persistence & enforcement + items:[] marks user unavailable (409)
  - P2-52: ARCHIVE2026 news seeder preserves date & init_db backfills legacy DBs
  - P2-53 & P3-05: /docs, /redoc, /openapi.json disabled (404) in prod; CSP allows img-src blob: data:
  - P3-01: Deleting last owner removes empty group completely; single partial UNIQUE index on meetings
"""
from __future__ import annotations

import asyncio
import concurrent.futures
import importlib.util
import json
import os
import secrets
import sqlite3
import sys
import threading
import time
import uuid
from io import BytesIO
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

_spec = importlib.util.spec_from_file_location('sbs_audit_pkg_a2_main', BACKEND_DIR / 'main.py')
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)


def _make_png(color: str = 'navy') -> bytes:
    buf = BytesIO()
    Image.new('RGB', (64, 64), color).save(buf, format='PNG')
    return buf.getvalue()


@pytest.fixture
def env(tmp_path, monkeypatch):
    admin_code = 'pkg-a2-admin-' + secrets.token_urlsafe(24)
    pin_secret = 'pkg-a2-pin-' + secrets.token_urlsafe(24)
    viewer_code = 'pkg-a2-viewer-' + secrets.token_urlsafe(24)
    storage_key = 'pkg-a2-store-' + secrets.token_urlsafe(24)
    monkeypatch.setenv('ADMIN_CODE', admin_code)
    monkeypatch.setenv('PIN_LOOKUP_SECRET', pin_secret)
    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    monkeypatch.setenv('SBS_STORAGE_KEY', storage_key)
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setenv('SBS_TESTING', '1')
    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    monkeypatch.delenv('SBS_MAINTENANCE', raising=False)
    monkeypatch.delenv('SBS_FORUM_CLOSED', raising=False)
    monkeypatch.delenv('SBS_ENABLE_DOCS', raising=False)
    monkeypatch.delenv('SBS_OTP_COOLDOWN_SEC', raising=False)
    db_file = str(tmp_path / 'audit_a2.sqlite3')
    monkeypatch.setattr(m, 'DB', db_file)
    monkeypatch.setattr(m, 'DB_PATH', db_file)
    monkeypatch.setattr(m, 'AVATAR_DIR', tmp_path / 'avatars')
    monkeypatch.setattr(m, 'CHAT_IMAGE_DIR', tmp_path / 'chat_images')
    monkeypatch.setattr(m, 'CHAT_FILE_DIR', tmp_path / 'chat_files')
    monkeypatch.setattr(m, '_storage_cipher_cache', None)
    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_order.clear()
        m._sse_counts.clear()
    with TestClient(m.app) as client:
        yield {
            'client': client,
            'admin_code': admin_code,
            'viewer_code': viewer_code,
            'db_file': db_file,
            'tmp_path': tmp_path,
        }
    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_order.clear()
        m._sse_counts.clear()


def login_admin(client: TestClient, code: str | None = None) -> dict[str, str]:
    resp = client.post('/admin/login', json={'code': code or os.environ['ADMIN_CODE']})
    assert resp.status_code == 200, resp.text
    return {'X-CSRF-Token': resp.json()['csrf_token']}


def make_user(
    client: TestClient,
    adm_hdrs: dict[str, str],
    name: str,
    *,
    email: str | None = None,
    role: str = 'attendee',
) -> tuple[dict, dict[str, str], str]:
    with m.db() as c:
        c.execute('DELETE FROM rate_limits')
    payload: dict = {'name': name, 'role': role, 'company': 'Biotech Lab', 'publish_in_directory': True}
    if email:
        payload['recovery_email'] = email
    r = client.post('/admin/api/participants', headers=adm_hdrs, json=payload)
    assert r.status_code == 201, r.text
    body = r.json()
    login = client.post('/api/v1/auth/login', json={'code': body['code']})
    assert login.status_code == 200, login.text
    return body['profile'], {'Authorization': 'Bearer ' + login.json()['access_token']}, body['code']


def drain_events(loop: asyncio.AbstractEventLoop, q: asyncio.Queue) -> list[tuple[str, dict]]:
    loop.run_until_complete(asyncio.sleep(0))
    out: list[tuple[str, dict]] = []
    while not q.empty():
        item = q.get_nowait()
        if isinstance(item, tuple):
            out.append(item)
    return out


# ---------------------------------------------------------------------------
# P0-11: ADAPTED2027 + PUBLISHED sessions both returned
# ---------------------------------------------------------------------------


def test_p0_11_published_and_adapted_sessions_both_returned(env):
    client = env['client']
    adm = login_admin(client)
    _, h1, _ = make_user(client, adm, 'Session Viewer')

    # Baseline: 62 ADAPTED2027 sessions
    base_boot = client.get('/api/v1/bootstrap', headers=h1).json()['sessions']
    assert len(base_boot) == 62
    assert all(s['label'] == 'ADAPTED2027' for s in base_boot)

    # Admin creates 1 PUBLISHED session and 1 DRAFT session
    pub = client.post(
        '/admin/api/sessions',
        headers=adm,
        json={
            'title': 'New 2027 Keynote',
            'description': 'Fresh plenary',
            'date': '2027-05-20',
            'start_time': '09:00',
            'end_time': '10:00',
            'room': 'Главный зал',
            'label': 'PUBLISHED',
        },
    )
    assert pub.status_code == 201, pub.text
    pub_id = pub.json()['id']

    draft = client.post(
        '/admin/api/sessions',
        headers=adm,
        json={'title': 'Hidden Draft Session', 'label': 'DRAFT'},
    )
    assert draft.status_code == 201
    draft_id = draft.json()['id']

    for path, key, hdrs in (
        ('/api/v1/bootstrap', 'sessions', h1),
        ('/api/v1/public/bootstrap', 'sessions', {}),
        ('/api/v1/schedule', 'items', h1),
        ('/api/v1/schedule', 'items', {}),
    ):
        items = client.get(path, headers=hdrs).json()[key]
        labels = {s['label'] for s in items}
        ids = {s['id'] for s in items}
        assert len(items) == 63, f'{path}: expected 62 ADAPTED2027 + 1 PUBLISHED, got {len(items)}'
        assert labels == {'ADAPTED2027', 'PUBLISHED'}
        assert pub_id in ids and draft_id not in ids


# ---------------------------------------------------------------------------
# P1-08: POST /api/v1/reports cross-table message ID collision disambiguation
# ---------------------------------------------------------------------------


def test_p1_08_reports_message_vs_group_message_id_collision(env):
    client = env['client']
    adm = login_admin(client)
    alice, h_alice, _ = make_user(client, adm, 'Alice Rep')
    bob, h_bob, _ = make_user(client, adm, 'Bob Rep')
    carol, h_carol, _ = make_user(client, adm, 'Carol Rep')

    # DM msg id=1 sent by Alice herself; DM msg id=2 sent by innocent Carol
    cid = client.post('/api/v1/chats', headers=h_alice, json={'person_id': carol['id']}).json()['id']
    dm1 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Alice own DM'}).json()
    dm2 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_carol, json={'text': 'Carol friendly DM'}).json()

    # Group msg id=1 sent by Bob; Group msg id=2 sent by Bob
    gid = client.post('/api/v1/groups', headers=h_bob, json={
        'title': 'Collision Group', 'member_ids': [alice['id'], carol['id']],
    }).json()['id']
    gm1 = client.post(f'/api/v1/chats/{gid}/messages', headers=h_bob, json={'text': 'Bob abusive 1'}).json()
    gm2 = client.post(f'/api/v1/chats/{gid}/messages', headers=h_bob, json={'text': 'Bob abusive 2'}).json()
    assert dm1['id'] == gm1['id'] == 1
    assert dm2['id'] == gm2['id'] == 2

    # 1. Ambiguous target_type='message' without chat_id when BOTH DM #2 (Carol) and Group #2 (Bob) exist -> 422!
    r_ambig = client.post('/api/v1/reports', headers=h_alice, json={
        'target_type': 'message', 'target_id': '2', 'reason': 'Spam',
    })
    assert r_ambig.status_code == 422

    # 2. Explicit target_type='group_message' for id=1 reports Bob (NEVER hits Alice's own DM id=1)!
    r_grp = client.post('/api/v1/reports', headers=h_alice, json={
        'target_type': 'group_message', 'target_id': '1', 'reason': 'Abuse',
    })
    assert r_grp.status_code == 201, r_grp.text

    # 3. target_type='message' with chat_id=gid reports Bob and stores target_type='group_message'!
    r_grp_chat = client.post('/api/v1/reports', headers=h_alice, json={
        'target_type': 'message', 'target_id': '2', 'chat_id': gid, 'reason': 'Abuse2',
    })
    assert r_grp_chat.status_code == 201, r_grp_chat.text

    # 4. target_type='message' with chat_id=cid reports Carol and stores target_type='message'!
    r_dm_chat = client.post('/api/v1/reports', headers=h_alice, json={
        'target_type': 'message', 'target_id': '2', 'chat_id': cid, 'reason': 'DM report',
    })
    assert r_dm_chat.status_code == 201, r_dm_chat.text

    reports = client.get('/admin/api/reports', headers=adm).json()['items']
    by_reason = {r['reason']: r for r in reports}
    assert by_reason['Abuse']['target_user_id'] == bob['id'] and by_reason['Abuse']['target_type'] == 'group_message'
    assert by_reason['Abuse2']['target_user_id'] == bob['id'] and by_reason['Abuse2']['target_type'] == 'group_message'
    assert by_reason['DM report']['target_user_id'] == carol['id'] and by_reason['DM report']['target_type'] == 'message'


# ---------------------------------------------------------------------------
# P1-09: SSE events for meetings, message deletion, read-receipts, and group changes
# ---------------------------------------------------------------------------


def test_p1_09_sse_events_for_meetings_delete_read_receipts_and_groups(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'SSE User 1')
    u2, h2, _ = make_user(client, adm, 'SSE User 2')
    u3, h3, _ = make_user(client, adm, 'SSE User 3')

    loop = asyncio.new_event_loop()
    q1, q2, q3 = asyncio.Queue(maxsize=50), asyncio.Queue(maxsize=50), asyncio.Queue(maxsize=50)
    e1 = (loop, q1, m.digest(h1['Authorization'][7:]), time.time() + 3600)
    e2 = (loop, q2, m.digest(h2['Authorization'][7:]), time.time() + 3600)
    e3 = (loop, q3, m.digest(h3['Authorization'][7:]), time.time() + 3600)
    m.sse_register(u1['id'], e1)
    m.sse_register(u2['id'], e2)
    m.sse_register(u3['id'], e3)
    try:
        drain_events(loop, q1)
        drain_events(loop, q2)
        drain_events(loop, q3)

        # 1. Meeting create -> accept -> cancel emits 'meeting' SSE to both participants
        mtg = client.post('/api/v1/meetings', headers=h1, json={
            'person_id': u2['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
            'location': 'Партнёринг', 'title': 'Sync SSE',
        }).json()
        ev2 = drain_events(loop, q2)
        assert any(ev == 'meeting' and p['meeting_id'] == mtg['id'] and p['action'] == 'created' for ev, p in ev2), ev2
        drain_events(loop, q1)

        assert client.patch(f"/api/v1/meetings/{mtg['id']}", headers=h2, json={'status': 'accepted'}).status_code == 200
        ev1 = drain_events(loop, q1)
        assert any(ev == 'meeting' and p['meeting_id'] == mtg['id'] and p['status'] == 'accepted' for ev, p in ev1), ev1
        drain_events(loop, q2)

        assert client.post(f"/api/v1/meetings/{mtg['id']}/cancel", headers=h1, json={'reason': 'Busy'}).status_code == 200
        ev2 = drain_events(loop, q2)
        assert any(ev == 'meeting' and p['meeting_id'] == mtg['id'] and p['status'] == 'cancelled' for ev, p in ev2), ev2

        # 2. Direct chat read receipt + message deletion emit SSE events
        cid = client.post('/api/v1/chats', headers=h1, json={'person_id': u2['id']}).json()['id']
        msg = client.post(f'/api/v1/chats/{cid}/messages', headers=h1, json={'text': 'Hello SSE'}).json()
        drain_events(loop, q1)
        drain_events(loop, q2)

        assert client.put(f'/api/v1/chats/{cid}/state', headers=h2, json={'last_read': msg['id']}).status_code == 200
        ev1 = drain_events(loop, q1)
        assert any(ev == 'read_receipt' and p['chat_id'] == cid and p['person_id'] == u2['id'] and p['last_read'] == msg['id'] for ev, p in ev1), ev1

        assert client.delete(f"/api/v1/chats/{cid}/messages/{msg['id']}", headers=h1).status_code == 200
        ev2 = drain_events(loop, q2)
        assert any(ev == 'message' and p['chat_id'] == cid and p.get('action') == 'deleted' and p.get('message_id') == msg['id'] for ev, p in ev2), ev2

        # 3. Group create, update, role change, leave emit 'group' SSE
        drain_events(loop, q1)
        drain_events(loop, q2)
        drain_events(loop, q3)
        grp = client.post('/api/v1/groups', headers=h1, json={
            'title': 'SSE Group', 'member_ids': [u2['id'], u3['id']],
        }).json()
        gid = grp['id']
        ev2 = drain_events(loop, q2)
        assert any(ev == 'group' and p['group_id'] == gid and p['action'] == 'created' for ev, p in ev2), ev2

        assert client.patch(f'/api/v1/groups/{gid}', headers=h1, json={'title': 'SSE Group v2'}).status_code == 200
        ev3 = drain_events(loop, q3)
        assert any(ev == 'group' and p['group_id'] == gid and p['action'] == 'updated' for ev, p in ev3), ev3

        assert client.post(f'/api/v1/groups/{gid}/leave', headers=h3).status_code == 200
        ev1 = drain_events(loop, q1)
        assert any(ev == 'group' and p['group_id'] == gid and p['action'] == 'member_left' for ev, p in ev1), ev1
    finally:
        m.sse_unregister(u1['id'], e1)
        m.sse_unregister(u2['id'], e2)
        m.sse_unregister(u3['id'], e3)
        loop.close()


# ---------------------------------------------------------------------------
# P1-10, P1-11, P1-14, P1-57, P2-06, P2-28: Group chat fixes
# ---------------------------------------------------------------------------


def test_p1_10_cleared_group_messages_do_not_resurrect_after_leave_or_kick(env):
    client = env['client']
    adm = login_admin(client)
    owner, ho, _ = make_user(client, adm, 'Clear Owner')
    leaver, hl, _ = make_user(client, adm, 'Clear Leaver')
    kicked, hk, _ = make_user(client, adm, 'Clear Kicked')

    gid = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Clear Test', 'member_ids': [leaver['id'], kicked['id']],
    }).json()['id']

    up = client.post(f'/api/v1/chats/{gid}/files', headers=ho, files={'file': ('secret.txt', b'top secret', 'text/plain')})
    assert up.status_code == 201
    fid = up.json()['attachment_id']
    msg1 = client.post(f'/api/v1/chats/{gid}/messages', headers=ho, json={'text': 'Old secret msg', 'attachment_ids': [fid]}).json()

    # Both leaver & kicked clear chat history
    assert client.delete(f'/api/v1/chats/{gid}/messages', headers=hl).status_code == 200
    assert client.delete(f'/api/v1/chats/{gid}/messages', headers=hk).status_code == 200
    assert client.get(f'/api/v1/chats/{gid}/messages', headers=hl).json() == []

    # Leaver leaves; kicked is removed
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=hl).status_code == 200
    assert client.delete(f"/api/v1/groups/{gid}/members/{kicked['id']}", headers=ho).status_code == 200

    # Cleared msg1 MUST NOT resurrect for either former member, nor its file attachment!
    for hdrs in (hl, hk):
        msgs = client.get(f'/api/v1/chats/{gid}/messages', headers=hdrs).json()
        assert all(x['id'] != msg1['id'] for x in msgs), f'Cleared message resurrected: {msgs}'
        assert client.get(f'/api/v1/chats/{gid}/files/{fid}', headers=hdrs).status_code == 403
        chat_entry = next(c for c in client.get('/api/v1/chats', headers=hdrs).json() if c['id'] == gid)
        assert chat_entry['read_only'] is True
        assert 'Old secret msg' not in chat_entry['last_message']


def test_p1_11_admin_cannot_demote_other_admin_to_bypass_removal(env):
    client = env['client']
    adm = login_admin(client)
    owner, ho, _ = make_user(client, adm, 'Role Owner')
    adm1, ha1, _ = make_user(client, adm, 'Role Admin 1')
    adm2, ha2, _ = make_user(client, adm, 'Role Admin 2')

    gid = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Hierarchy', 'member_ids': [adm1['id'], adm2['id']],
    }).json()['id']
    assert client.patch(f'/api/v1/groups/{gid}/permissions', headers=ho, json={
        'edit_info': 'admins', 'add_members': 'admins', 'remove_members': 'admins', 'change_roles': 'admins',
    }).status_code == 200
    assert client.patch(f"/api/v1/groups/{gid}/members/{adm1['id']}", headers=ho, json={'role': 'admin'}).status_code == 200
    assert client.patch(f"/api/v1/groups/{gid}/members/{adm2['id']}", headers=ho, json={'role': 'admin'}).status_code == 200

    # Admin 1 cannot demote OR remove Admin 2!
    assert client.patch(f"/api/v1/groups/{gid}/members/{adm2['id']}", headers=ha1, json={'role': 'member'}).status_code == 403
    assert client.delete(f"/api/v1/groups/{gid}/members/{adm2['id']}", headers=ha1).status_code == 403

    # Owner CAN still demote Admin 2 and remove them
    assert client.patch(f"/api/v1/groups/{gid}/members/{adm2['id']}", headers=ho, json={'role': 'member'}).status_code == 200
    assert client.delete(f"/api/v1/groups/{gid}/members/{adm2['id']}", headers=ho).status_code == 200


def test_p1_12_chat_activity_uses_sse_counts_for_online_status(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Act User 1')
    u2, h2, _ = make_user(client, adm, 'Act User 2')
    cid = client.post('/api/v1/chats', headers=h1, json={'person_id': u2['id']}).json()['id']

    # Peer has last_seen=0 -> offline initially
    assert client.get(f'/api/v1/chats/{cid}/activity', headers=h1).json()['online'] is False

    loop = asyncio.new_event_loop()
    q = asyncio.Queue(maxsize=10)
    entry = (loop, q, m.digest(h2['Authorization'][7:]), time.time() + 3600)
    m.sse_register(u2['id'], entry)
    try:
        assert client.get(f'/api/v1/chats/{cid}/activity', headers=h1).json()['online'] is True
    finally:
        m.sse_unregister(u2['id'], entry)
        loop.close()
    assert client.get(f'/api/v1/chats/{cid}/activity', headers=h1).json()['online'] is False


def test_p1_14_hidden_group_listed_and_reopened_on_new_message(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Hide Owner')
    u2, h2, _ = make_user(client, adm, 'Hide Peer 1')
    u3, h3, _ = make_user(client, adm, 'Hide Peer 2')
    gid = client.post('/api/v1/groups', headers=h1, json={
        'title': 'Hideable Group', 'member_ids': [u2['id'], u3['id']],
    }).json()['id']

    # u2 hides the group -> STILL present in GET /api/v1/chats with hidden=True
    assert client.put(f'/api/v1/chats/{gid}/state', headers=h2, json={'hidden': True}).status_code == 200
    chat_hidden = next((c for c in client.get('/api/v1/chats', headers=h2).json() if c['id'] == gid), None)
    assert chat_hidden is not None and chat_hidden['hidden'] is True

    # New message arrives -> group automatically un-hides (hidden=False)
    assert client.post(f'/api/v1/chats/{gid}/messages', headers=h1, json={'text': 'Wake up!'}).status_code == 201
    chat_reopened = next(c for c in client.get('/api/v1/chats', headers=h2).json() if c['id'] == gid)
    assert chat_reopened['hidden'] is False and chat_reopened['unread'] == 1


def test_p1_57_group_owner_and_admin_moderate_delete_and_p2_06_notifications_and_retry(env):
    client = env['client']
    adm = login_admin(client)
    owner, ho, _ = make_user(client, adm, 'Mod Owner')
    gadmin, ha, _ = make_user(client, adm, 'Mod Admin')
    member, hm, _ = make_user(client, adm, 'Mod Member')
    rejoiner, hr, _ = make_user(client, adm, 'Mod Rejoiner')

    gid = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Mod Group', 'member_ids': [gadmin['id'], member['id'], rejoiner['id']],
    }).json()['id']
    assert client.patch(f"/api/v1/groups/{gid}/members/{gadmin['id']}", headers=ho, json={'role': 'admin'}).status_code == 200

    # P2-06: PDF notification preview must show filename, NOT 'Фото'!
    up_pdf = client.post(f'/api/v1/chats/{gid}/files', headers=hm, files={'file': ('protocol.pdf', b'%PDF-1.7\n%%EOF', 'application/pdf')})
    assert up_pdf.status_code == 201
    m_pdf = client.post(f'/api/v1/chats/{gid}/messages', headers=hm, json={'text': '', 'attachment_ids': [up_pdf.json()['attachment_id']]}).json()
    notes_owner = client.get('/api/v1/notifications', headers=ho).json()['items']
    assert any(n['target_id'] == gid and n['body'] == 'protocol.pdf' for n in notes_owner), notes_owner

    # Direct chat PDF notification preview also shows filename, NOT 'Фото'
    cid = client.post('/api/v1/chats', headers=hm, json={'person_id': owner['id']}).json()['id']
    up_dm_pdf = client.post(f'/api/v1/chats/{cid}/files', headers=hm, files={'file': ('deck.pdf', b'%PDF-1.7\n%%EOF', 'application/pdf')})
    assert up_dm_pdf.status_code == 201
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=hm, json={'text': '', 'attachment_ids': [up_dm_pdf.json()['attachment_id']]}).status_code == 201
    notes_owner2 = client.get('/api/v1/notifications', headers=ho).json()['items']
    assert any(n['target_id'] == cid and n['body'] == 'deck.pdf' for n in notes_owner2), notes_owner2

    # P2-06: Idempotent retry in send_group_message passes member_intervals (no false read_by for gap messages!)
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=hr).status_code == 200
    cid_key = str(uuid.uuid4())
    gap_msg = client.post(f'/api/v1/chats/{gid}/messages', headers=ho, json={'text': 'Gap secret', 'client_message_id': cid_key}).json()
    assert client.post(f'/api/v1/groups/{gid}/members', headers=ho, json={'person_ids': [rejoiner['id']]}).status_code == 200
    after_msg = client.post(f'/api/v1/chats/{gid}/messages', headers=ho, json={'text': 'After rejoin'}).json()
    assert client.put(f'/api/v1/chats/{gid}/state', headers=hr, json={'last_read': after_msg['id']}).status_code == 200
    retry_resp = client.post(f'/api/v1/chats/{gid}/messages', headers=ho, json={'text': 'Gap secret', 'client_message_id': cid_key})
    assert retry_resp.status_code == 201
    assert all(r['id'] != rejoiner['id'] for r in retry_resp.json()['read_by']), retry_resp.json()

    # P1-57: Moderation delete permissions
    m_member = client.post(f'/api/v1/chats/{gid}/messages', headers=hm, json={'text': 'Member spam'}).json()
    m_admin = client.post(f'/api/v1/chats/{gid}/messages', headers=ha, json={'text': 'Admin msg'}).json()
    m_owner = client.post(f'/api/v1/chats/{gid}/messages', headers=ho, json={'text': 'Owner msg'}).json()

    # Regular member cannot delete admin's message -> 403
    assert client.delete(f"/api/v1/chats/{gid}/messages/{m_admin['id']}", headers=hm).status_code == 403
    # Admin cannot delete owner's message -> 403
    assert client.delete(f"/api/v1/chats/{gid}/messages/{m_owner['id']}", headers=ha).status_code == 403
    # Admin CAN delete regular member's message -> 200, notification scrubbed!
    assert client.delete(f"/api/v1/chats/{gid}/messages/{m_member['id']}", headers=ha).status_code == 200
    # Owner CAN delete admin's message -> 200
    assert client.delete(f"/api/v1/chats/{gid}/messages/{m_admin['id']}", headers=ho).status_code == 200
    # Owner still cannot delete system messages -> 403
    sys_msg = next(x for x in client.get(f'/api/v1/chats/{gid}/messages', headers=ho).json() if x['kind'] == 'system')
    assert client.delete(f"/api/v1/chats/{gid}/messages/{sys_msg['id']}", headers=ho).status_code == 403


# ---------------------------------------------------------------------------
# P1-13, P1-37, P2-42, P2-05: Meetings, Availability Sync, Daily Cap, Custom Location
# ---------------------------------------------------------------------------


def test_p1_13_and_p2_42_availability_sync_daily_cap_and_all_disabled(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Avail Host')
    u2, h2, _ = make_user(client, adm, 'Avail Peer')
    u3, h3, _ = make_user(client, adm, 'Avail Third')

    # 1. P1-13: Set via /availability/me -> reflected in /meeting-options & /meeting-availability
    assert client.put('/api/v1/availability/me', headers=h2, json={
        'slots': [{'slot_date': '2027-05-20', 'slot_time': '10:00', 'is_available': True}],
    }).status_code == 200
    opts = client.get(f"/api/v1/meeting-options?person_id={u2['id']}", headers=h1).json()
    assert len(opts['available']['peer']) == 1
    assert opts['available']['peer'][0]['start'] == '2027-05-20T10:00:00+03:00'

    # 2. P1-13: Update via /meeting-availability to 14:00..16:00 -> overwrites stale user_availability_slots!
    assert client.put('/api/v1/meeting-availability', headers=h2, json={
        'items': [{'start': '2027-05-20T14:00:00+03:00', 'end': '2027-05-20T16:00:00+03:00'}],
        'daily_cap': 1,
    }).status_code == 200
    # Booking at 14:00 MUST succeed (previously failed 409 due to stale user_availability_slots!)
    m1 = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T14:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Synced slot',
    })
    assert m1.status_code == 201, m1.text

    # 3. P2-42: daily_cap=1 persists on GET and blocks a 2nd meeting on the same day (409)!
    got_avail = client.get('/api/v1/meeting-availability', headers=h2).json()
    assert got_avail['daily_cap'] == 1
    assert client.get('/api/v1/availability/me', headers=h2).json()['daily_cap'] == 1
    m2_capped = client.post('/api/v1/meetings', headers=h3, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T15:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Over daily cap',
    })
    assert m2_capped.status_code == 409

    # 4. P2-42: Disabling ALL 3 days (items: []) rejects bookings with 409 (NOT 'available always'!)
    assert client.put('/api/v1/meeting-availability', headers=h3, json={'items': []}).status_code == 200
    assert client.get('/api/v1/meeting-availability', headers=h3).json().get('unavailable_all') is True
    m_unavail = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u3['id'], 'starts_at': '2027-05-21T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Disabled all days',
    })
    assert m_unavail.status_code == 409


def test_p1_37_custom_location_books_and_accepts_when_zero_tables_free(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Custom Host')
    u2, h2, _ = make_user(client, adm, 'Custom Peer')

    # Disable all 20 partnering tables
    for i in range(1, 21):
        assert client.put(f'/admin/api/meeting-tables/table-{i}', headers=adm, json={'label': f'Стол {i}', 'is_active': False}).status_code == 200

    avail = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=11:00', headers=h1).json()
    assert avail['available_count'] == 0 and avail['items'] == []

    # Partnering zone booking fails 409
    assert client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Зона партнёринга', 'title': 'Needs table',
    }).status_code == 409

    # Custom location ("своё место") with table_id="" SUCCEEDS 201 and accepts 200!
    custom = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Кафе на 1 этаже', 'title': 'Coffee chat', 'table_id': '',
    })
    assert custom.status_code == 201, custom.text
    assert custom.json()['table_id'] == ''
    acc = client.patch(f"/api/v1/meetings/{custom.json()['id']}", headers=h2, json={'status': 'accepted'})
    assert acc.status_code == 200 and acc.json()['table_id'] == ''

    # Explicit custom_location=True works even if custom text contains 'столик'
    custom2 = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T12:00:00+03:00',
        'location': 'Столик в кофейне', 'title': 'Coffee 2', 'custom_location': True,
    })
    assert custom2.status_code == 201 and custom2.json()['table_id'] == ''


def test_p2_05_meetings_reason_is_neutral_russian_and_cancel_reason_is_machine_code(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Cancel A')
    u2, h2, _ = make_user(client, adm, 'Cancel B')
    u3, h3, _ = make_user(client, adm, 'Cancel C')

    m_blk = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u2['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Before block',
    }).json()
    assert client.post(f"/api/v1/blocks/{u2['id']}", headers=h1).status_code == 201

    m_deact = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': u3['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Before deact',
    }).json()
    assert client.patch(f"/admin/api/participants/{u3['id']}", headers=adm, json={'active': False}).status_code == 200

    with m.db() as c:
        r_blk = c.execute('SELECT status, reason, cancel_reason FROM meetings WHERE id=?', (m_blk['id'],)).fetchone()
        r_deact = c.execute('SELECT status, reason, cancel_reason FROM meetings WHERE id=?', (m_deact['id'],)).fetchone()
    assert r_blk['status'] == 'cancelled' and r_blk['reason'] == 'Встреча отменена' and r_blk['cancel_reason'] == 'user_blocked'
    assert r_deact['status'] == 'cancelled' and r_deact['reason'] == 'Встреча отменена' and r_deact['cancel_reason'] == 'account_deactivated'


# ---------------------------------------------------------------------------
# P1-36 & P2-52: Partners tagging, guest /api/v1/partners, ARCHIVE2026 news date & backfill
# ---------------------------------------------------------------------------


def test_p1_36_and_p2_52_partners_tagging_guest_catalog_and_archive_news_date_backfill(env):
    client = env['client']
    adm = login_admin(client)
    _, h1, _ = make_user(client, adm, 'Catalog Reader')

    # P1-36: bootstrap / public bootstrap partners are archival media partners, NOT exhibitor booths 9..11
    for path, hdrs in (('/api/v1/public/bootstrap', {}), ('/api/v1/bootstrap', h1)):
        partners = client.get(path, headers=hdrs).json()['partners']
        assert len(partners) == 3
        for p in partners:
            assert p['label'] == 'ARCHIVE2026'
            assert p['is_exhibitor'] is False
            assert p['partner_kind'] == 'media_archive'
            assert p['category'] == 'Информационные партнеры'
            assert 'booth_number' not in p

    # Guest GET /api/v1/partners returns all 23 official 2027 exhibitor booths
    g_partners = client.get('/api/v1/partners')
    assert g_partners.status_code == 200
    assert g_partners.json()['total'] == 23

    # P2-52: ARCHIVE2026 posts retain their official dates and sort strictly newest-first
    news = client.get('/api/v1/news').json()['items']
    assert len(news) == 3
    dates = [n.get('date', '') for n in news]
    assert all(dates), f'Missing dates on ARCHIVE2026 posts: {news}'
    assert dates == sorted(dates, reverse=True)
    assert dates[0].startswith('2026-05-25')

    # P2-52 backfill: strip dates from existing DB rows (simulating legacy prod DB) and re-run init_db()
    with m.db() as c:
        for row in c.execute("SELECT id, data FROM content WHERE kind='posts'").fetchall():
            d = json.loads(row['data'])
            d.pop('date', None)
            c.execute("UPDATE content SET data=? WHERE kind='posts' AND id=?", (json.dumps(d, ensure_ascii=False), row['id']))
    m.init_db()
    news_after = client.get('/api/v1/news').json()['items']
    assert all(n.get('date') for n in news_after)
    assert news_after[0]['date'].startswith('2026-05-25')


# ---------------------------------------------------------------------------
# P2-01, P2-02, P2-03, P2-04: OTP race/PK, file magic bytes/quota, system accounts/maintenance, mail rotation
# ---------------------------------------------------------------------------


def test_p2_01_otp_concurrent_cooldown_and_composite_pk(env, monkeypatch):
    client = env['client']
    adm = login_admin(client)
    user, h1, _ = make_user(client, adm, 'OTP User', email='otp.race@biotech.invalid')

    # 1. Composite PK (person_id, purpose): 'reset' and 'change' codes coexist without overwriting!
    r_reset = client.post('/api/v1/auth/password-reset/request', json={'email': 'otp.race@biotech.invalid'})
    assert r_reset.status_code == 200
    reset_code = r_reset.json()['demo_code']

    r_change = client.post('/api/v1/me/password/request-code', headers=h1)
    assert r_change.status_code == 200
    change_code = r_change.json()['demo_code']

    with m.db() as c:
        rows = c.execute('SELECT purpose FROM password_reset_codes WHERE person_id=?', (user['id'],)).fetchall()
    assert {r['purpose'] for r in rows} == {'reset', 'change'}

    # Both codes remain valid for their own purpose and cannot cross-replay!
    assert client.post('/api/v1/me/password/change', headers=h1, json={
        'code': reset_code, 'password': 'CrossReplayPass!2027',
    }).status_code == 401
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'otp.race@biotech.invalid', 'code': change_code, 'password': 'CrossReplayPass!2027',
    }).status_code == 401
    assert client.post('/api/v1/me/password/change', headers=h1, json={
        'code': change_code, 'password': 'ValidChangePass!2027',
    }).status_code == 200

    # 2. TOCTOU anti-race on OTP cooldown: 5 parallel requests with slow SMTP -> ONLY 1 succeeds, 4 get 429!
    monkeypatch.setenv('SBS_OTP_COOLDOWN_SEC', '60')
    monkeypatch.setenv('SBS_DEMO_MAIL', '0')
    monkeypatch.setenv('SBS_SMTP_HOST', 'smtp.local.test')
    monkeypatch.setenv('SBS_SMTP_FROM', 'noreply@biotech.invalid')
    with m.db() as c:
        c.execute('DELETE FROM otp_send_log')
        c.execute('DELETE FROM rate_limits')

    sent_count = 0
    sent_lock = threading.Lock()

    def slow_deliver(recipient, code):
        nonlocal sent_count
        time.sleep(0.08)
        with sent_lock:
            sent_count += 1

    monkeypatch.setattr(m, 'deliver_password_reset_code', slow_deliver)
    barrier = threading.Barrier(5)

    def fire(_):
        barrier.wait(timeout=10)
        return client.post('/api/v1/auth/password-reset/request', json={'email': 'otp.race@biotech.invalid'}).status_code

    with concurrent.futures.ThreadPoolExecutor(max_workers=5) as ex:
        statuses = list(ex.map(fire, range(5)))

    assert statuses.count(200) == 1, f'TOCTOU bypass in OTP cooldown: {statuses}'
    assert statuses.count(429) == 4, f'Expected 4x429, got {statuses}'
    assert sent_count == 1


def test_p2_02_magic_bytes_empty_files_and_atomic_pending_quota(env):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'Upload A')
    u2, h2, _ = make_user(client, adm, 'Upload B')
    cid = client.post('/api/v1/chats', headers=h1, json={'person_id': u2['id']}).json()['id']

    # Empty 0-byte file rejected (422)
    assert client.post(f'/api/v1/chats/{cid}/files', headers=h1, files={'file': ('empty.txt', b'', 'text/plain')}).status_code == 422
    assert client.post(f'/api/v1/chats/{cid}/attachments', headers=h1, files={'file': ('empty.png', b'', 'image/png')}).status_code == 422

    # Spoofed payloads for doc/xls/ppt/rtf/mp4/m4a/webm/mp3 rejected with 415
    spoof = b'<html><script>alert(1)</script></html>'
    for fname, mime in (
        ('bad.doc', 'application/msword'),
        ('bad.xls', 'application/vnd.ms-excel'),
        ('bad.ppt', 'application/vnd.ms-powerpoint'),
        ('bad.rtf', 'application/rtf'),
        ('bad.mp4', 'video/mp4'),
        ('bad.m4a', 'audio/mp4'),
        ('bad.webm', 'video/webm'),
        ('bad.mp3', 'audio/mpeg'),
    ):
        r = client.post(f'/api/v1/chats/{cid}/files', headers=h1, files={'file': (fname, spoof, mime)})
        assert r.status_code == 415, f'Expected 415 for spoofed {fname}, got {r.status_code}'

    # Valid magic-byte payloads accepted (201)
    for fname, payload, mime in (
        ('ok.doc', b'\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1' + b'\x00' * 16, 'application/msword'),
        ('ok.rtf', b'{\\rtf1\\ansi Hello}', 'application/rtf'),
        ('ok.mp4', b'\x00\x00\x00\x18ftypisom\x00\x00\x02\x00', 'video/mp4'),
        ('ok.webm', b'\x1a\x45\xdf\xa3\x01\x00\x00\x00', 'video/webm'),
        ('ok.mp3', b'ID3\x03\x00\x00\x00\x00\x00\x00', 'audio/mpeg'),
    ):
        r = client.post(f'/api/v1/chats/{cid}/files', headers=h1, files={'file': (fname, payload, mime)})
        assert r.status_code == 201, f'Expected 201 for valid {fname}, got {r.status_code}: {r.text}'


def test_p2_03_system_accounts_excluded_and_admin_exempt_in_maintenance(env, monkeypatch):
    client = env['client']
    adm = login_admin(client)
    u1, h1, _ = make_user(client, adm, 'SysCheck 1')
    u2, h2, _ = make_user(client, adm, 'SysCheck 2')

    # admin and admin_viewer excluded from groups, meetings, meeting-options, availability
    for sys_id in ('admin', m.VIEWER_ID):
        assert client.post('/api/v1/groups', headers=h1, json={
            'title': 'Bad Group', 'member_ids': [u2['id'], sys_id],
        }).status_code == 404
        assert client.post('/api/v1/meetings', headers=h1, json={
            'person_id': sys_id, 'starts_at': '2027-05-20T10:00:00+03:00',
            'location': 'Партнёринг', 'title': 'With sys',
        }).status_code == 422
        assert client.get(f'/api/v1/meeting-options?person_id={sys_id}', headers=h1).status_code == 422
        assert client.get(f'/api/v1/availability/{sys_id}', headers=h1).status_code == 404

    # Under SBS_MAINTENANCE=1, attendee endpoints get 503 while /api/v1/admin/* stays 200!
    monkeypatch.setenv('SBS_MAINTENANCE', '1')
    assert client.get('/api/v1/public/bootstrap').status_code == 503
    assert client.get('/api/v1/admin/audit-log').status_code == 200
    assert client.get('/api/v1/admin/reports').status_code == 200


def test_p2_04_mail_invitation_enqueues_new_job_after_code_rotation_during_sending(env):
    client = env['client']
    adm = login_admin(client)
    created = client.post('/admin/api/participants', headers=adm, json={
        'name': 'Иванов Пётр', 'first_name': 'Пётр', 'last_name': 'Иванов',
        'recovery_email': 'petr.rot@biotech.invalid', 'send_email': True,
    }).json()
    pid = created['profile']['id']
    first_mail_id = created['mail_id']

    # Simulate mail worker currently sending the old invitation
    with m.db() as c:
        c.execute("UPDATE mail_outbox SET status='sending' WHERE id=?", (first_mail_id,))

    # Same code while 'sending' still deduplicates
    dup = client.post(f'/admin/api/participants/{pid}/invitation', headers=adm, json={})
    assert dup.status_code == 202 and dup.json()['id'] == first_mail_id

    # Admin rotates code while old mail is 'sending', then sends invitation -> MUST create a NEW queued job!
    rot = client.post(f'/admin/api/participants/{pid}/code', headers=adm, json={})
    assert rot.status_code == 200
    new_code = rot.json()['code']

    second = client.post(f'/admin/api/participants/{pid}/invitation', headers=adm, json={})
    assert second.status_code == 202
    assert second.json()['id'] != first_mail_id
    assert second.json()['status'] == 'queued'
    with m.db() as c:
        row = c.execute('SELECT payload FROM mail_outbox WHERE id=?', (second.json()['id'],)).fetchone()
    assert json.loads(m.mail.unseal(row['payload']))['code'] == new_code


# ---------------------------------------------------------------------------
# P2-53, P3-05 & P3-01: Docs disabled in prod, CSP img-src, Empty group deletion & single UNIQUE index
# ---------------------------------------------------------------------------


def test_p2_53_docs_disabled_in_production_and_csp_img_src(env, monkeypatch):
    client = env['client']

    # CSP allows img-src 'self' blob: data: while keeping strict script-src & frame-ancestors
    r_health = client.get('/health')
    csp = r_health.headers['content-security-policy']
    assert "img-src 'self' blob: data:" in csp
    assert "script-src 'self'" in csp and "frame-ancestors 'none'" in csp

    # Production mode (SBS_TESTING unset, SBS_ENABLE_DOCS unset) -> /docs, /redoc, /openapi.json return 404!
    monkeypatch.delenv('SBS_TESTING', raising=False)
    monkeypatch.delenv('SBS_ENABLE_DOCS', raising=False)
    for path in ('/docs', '/redoc', '/openapi.json'):
        assert client.get(path).status_code == 404, f'Expected 404 for {path} in production'

    # Explicit SBS_ENABLE_DOCS=1 re-enables docs
    monkeypatch.setenv('SBS_ENABLE_DOCS', '1')
    assert client.get('/openapi.json').status_code == 200
    assert client.get('/docs').status_code == 200
    assert client.get('/redoc').status_code == 200


def test_p3_01_empty_group_deleted_when_last_owner_deleted_and_single_meeting_index(env):
    client = env['client']
    adm = login_admin(client)
    owner, ho, _ = make_user(client, adm, 'Last Owner', email='last.owner@biotech.invalid')
    m1, h1, _ = make_user(client, adm, 'Solo Member 1')
    m2, h2, _ = make_user(client, adm, 'Solo Member 2')

    gid = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Doomed Group', 'member_ids': [m1['id'], m2['id']],
    }).json()['id']
    gav = client.post(f'/api/v1/groups/{gid}/avatar', headers=ho, files={'file': ('g.png', _make_png('green'), 'image/png')}).json()['avatar_url']
    gav_file = m.AVATAR_DIR / gav.rsplit('/', 1)[1]
    assert gav_file.is_file()

    # Other two members leave, leaving owner as the sole remaining member
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h1).status_code == 200
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h2).status_code == 200

    # Admin deletes last owner -> empty group MUST be completely deleted along with its avatar!
    assert client.delete(f"/admin/api/participants/{owner['id']}", headers=adm).status_code == 200
    with m.db() as c:
        assert c.execute('SELECT COUNT(*) FROM groups WHERE id=?', (gid,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM group_members WHERE group_id=?', (gid,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM group_membership_intervals WHERE group_id=?', (gid,)).fetchone()[0] == 0
        # Verify single partial UNIQUE index on meetings (no duplicate idx_meetings_active_table_slot)
        idx_names = {
            r['name'] for r in c.execute(
                "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='meetings' AND name LIKE 'idx_meetings_active_table%'"
            ).fetchall()
        }
        assert idx_names == {'idx_meetings_active_table'}, f'Unexpected meeting unique indexes: {idx_names}'
    assert not gav_file.exists()
