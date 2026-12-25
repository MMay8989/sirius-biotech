"""Adversarial Phase 1 Bug-Hunt test suite (BUG-AUTH-CHATS).

Audits Auth, Chats, Groups, Polls, Session Q&A, Schedule Ratings, Favorites,
QR Badge Exchange, Partner Booths, RecSys cross-router gates, and Moderation
under strict production defaults (SBS_TESTING unset, SBS_ENV=production).

NOTE: Tests assert the REQUIRED secure / logically consistent behavior.
Several tests intentionally FAIL right now because they expose genuine,
reproducible bugs in backend/main.py and sibling routers for Phase 2 BUG-FIXER.
"""
from __future__ import annotations

import asyncio
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import hmac
import json
import os
import secrets
import sys
import time
from io import BytesIO
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import main as m  # noqa: E402
import partners_router  # noqa: E402
import polls_router  # noqa: E402
import qr_router  # noqa: E402
import recsys_router  # noqa: E402


# ---------------------------------------------------------------------------
# Helpers & Strict-Production Fixture
# ---------------------------------------------------------------------------

def make_png(color: str = 'teal', size: tuple[int, int] = (32, 32)) -> bytes:
    buf = BytesIO()
    Image.new('RGB', size, color).save(buf, format='PNG')
    return buf.getvalue()


@pytest.fixture
def env(tmp_path, monkeypatch):
    """Isolated strict-production environment covering main.py + all sibling routers."""
    monkeypatch.delenv('SBS_TESTING', raising=False)
    monkeypatch.setenv('SBS_ENV', 'production')

    admin_code = 'AdmHunt!' + secrets.token_urlsafe(24)
    viewer_code = 'VwrHunt!' + secrets.token_urlsafe(24)
    pin_secret = 'PinHunt!' + secrets.token_urlsafe(24)
    storage_key = 'StoHunt!' + secrets.token_urlsafe(24)
    qr_secret = 'QrHunt!' + secrets.token_urlsafe(24)

    monkeypatch.setenv('ADMIN_CODE', admin_code)
    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    monkeypatch.setenv('PIN_LOOKUP_SECRET', pin_secret)
    monkeypatch.setenv('SBS_STORAGE_KEY', storage_key)
    monkeypatch.setenv('SBS_QR_SECRET', qr_secret)
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setenv('SBS_SMTP_HOST', 'smtp.example.invalid')
    monkeypatch.setenv('SBS_SMTP_PORT', '587')
    monkeypatch.setenv('SBS_SMTP_FROM', 'noreply@siriusbiotech.invalid')
    monkeypatch.setenv('SBS_SMTP_SECURITY', 'starttls')
    monkeypatch.delenv('SBS_SMTP_USER', raising=False)
    monkeypatch.delenv('SBS_SMTP_PASSWORD', raising=False)
    monkeypatch.delenv('SBS_DEMO_MAIL', raising=False)
    monkeypatch.delenv('SBS_REQUIRE_VERIFIED_ONBOARDING', raising=False)
    monkeypatch.delenv('SBS_ADMIN_IDLE_SECONDS', raising=False)
    monkeypatch.delenv('SBS_OTP_COOLDOWN_SEC', raising=False)
    monkeypatch.delenv('SBS_OTP_HOURLY_LIMIT', raising=False)
    monkeypatch.delenv('SBS_FORUM_START', raising=False)
    monkeypatch.delenv('SBS_FORUM_END', raising=False)
    monkeypatch.delenv('SBS_FORUM_CLOSED', raising=False)
    monkeypatch.delenv('SBS_MAINTENANCE', raising=False)

    db_path = tmp_path / 'bug_hunt_auth_chats.sqlite3'
    monkeypatch.setattr(m, 'DB', str(db_path))
    monkeypatch.setattr(m, 'DB_PATH', str(db_path))
    monkeypatch.setattr(m, 'AVATAR_DIR', tmp_path / 'uploads')
    monkeypatch.setattr(m, 'CHAT_IMAGE_DIR', tmp_path / 'chat-images')
    monkeypatch.setattr(m, 'CHAT_FILE_DIR', tmp_path / 'chat-files')
    monkeypatch.setattr(m, '_storage_cipher_cache', None)

    # Ensure all sibling routers point at main.db for this test DB.
    monkeypatch.setattr(polls_router, '_db_fn', m.db)
    monkeypatch.setattr(qr_router, '_db_fn', m.db)
    monkeypatch.setattr(partners_router, '_db_fn', m.db)
    monkeypatch.setattr(recsys_router, '_db_fn', m.db)

    sent_mail: dict[str, list[tuple[str, str]]] = {'pin': [], 'reset': [], 'delete': []}
    monkeypatch.setattr(m, 'deliver_pin', lambda recipient, code: sent_mail['pin'].append((recipient, code)))
    monkeypatch.setattr(m, 'deliver_password_reset_code', lambda recipient, code: sent_mail['reset'].append((recipient, code)))
    monkeypatch.setattr(m, 'deliver_delete_code', lambda recipient, code: sent_mail['delete'].append((recipient, code)))

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()
    with m._typing_lock:
        m._typing_expiry.clear()

    with TestClient(m.app, raise_server_exceptions=False) as client:
        yield {
            'client': client,
            'db_path': db_path,
            'tmp_path': tmp_path,
            'admin_code': admin_code,
            'viewer_code': viewer_code,
            'sent_mail': sent_mail,
        }

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_counts.clear()
    with m._typing_lock:
        m._typing_expiry.clear()


def login_admin(client: TestClient, code: str | None = None) -> dict[str, str]:
    r = client.post('/admin/login', json={'code': code or os.environ['ADMIN_CODE']})
    assert r.status_code == 200, r.text
    return {'X-CSRF-Token': r.json()['csrf_token']}


def create_user(
    client: TestClient,
    admin_csrf: dict[str, str],
    name: str,
    email: str,
    sent_mail: dict[str, list[tuple[str, str]]],
    *,
    role: str = 'attendee',
    onboard: bool = True,
    company: str = 'Sirius Biotech Lab',
    device_id: str = '',
) -> tuple[dict, dict[str, str], str]:
    created = client.post(
        '/admin/api/participants',
        headers=admin_csrf,
        json={
            'name': name,
            'first_name': name.split()[0],
            'last_name': name.split()[-1],
            'recovery_email': email,
            'role': role,
            'company': company if onboard else '',
        },
    )
    assert created.status_code == 201, created.text
    code = created.json()['code']
    profile = created.json()['profile']
    login_hdrs = {'X-Device-Id': device_id, 'X-Device-Name': device_id or 'Device'} if device_id else {}

    if onboard and role == 'attendee':
        # Clear IP rate limit for email-search/send-pin when test creates many users from testclient IP.
        with m.db() as c:
            c.execute("DELETE FROM rate_limits WHERE key LIKE 'email-search:%' OR key LIKE 'send-pin:%' OR key LIKE 'verify-pin:%'")
        sel = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
        send = client.post('/api/v1/auth/send-pin', json={'selection_id': sel})
        assert send.status_code == 200, send.text
        otp = sent_mail['pin'][-1][1]
        ver = client.post(
            '/api/v1/auth/verify-pin',
            json={'challenge_id': send.json()['challenge_id'], 'code': otp},
            headers=login_hdrs,
        )
        assert ver.status_code == 200, ver.text
        auth_h = {'Authorization': 'Bearer ' + ver.json()['access_token']}
        done = client.post(
            '/api/v1/me/complete-onboarding',
            headers=auth_h,
            json={'name': name, 'company': company, 'consent': True},
        )
        assert done.status_code == 200, done.text
        return profile, auth_h, code

    with m.db() as c:
        c.execute("DELETE FROM rate_limits WHERE key LIKE 'login:%'")
    login = client.post('/api/v1/auth/login', json={'code': code}, headers=login_hdrs)
    assert login.status_code == 200, login.text
    return profile, {'Authorization': 'Bearer ' + login.json()['access_token']}, code


# ===========================================================================
# 1. CHATS & GROUPS
# ===========================================================================

def test_direct_chat_with_self_and_internal_accounts(env):
    """Self-DM must be 422; internal accounts ('admin', 'admin_viewer') must not be DM-able."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Self', 'alice.self@biotech.invalid', sent)

    # Self direct chat rejected
    assert client.post('/api/v1/chats', headers=h_alice, json={'person_id': alice['id']}).status_code == 422

    # Internal system accounts are hidden from /api/v1/people and MUST NOT allow attendee DM creation
    r_admin = client.post('/api/v1/chats', headers=h_alice, json={'person_id': 'admin'})
    assert r_admin.status_code == 404, f'Attendee should not be able to DM internal admin account: {r_admin.status_code} {r_admin.text}'
    r_viewer = client.post('/api/v1/chats', headers=h_alice, json={'person_id': m.VIEWER_ID})
    assert r_viewer.status_code == 404, f'Attendee should not be able to DM internal admin_viewer account: {r_viewer.status_code} {r_viewer.text}'


def test_direct_chat_blocked_both_directions_create_send_and_list(env):
    """Blocking must prevent creating DMs, sending DMs, and listing the DM in BOTH directions."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Blocker', 'alice.blk@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Blocked', 'bob.blk@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Unchatted', 'carol.blk@biotech.invalid', sent)

    # Pre-existing DM between Alice and Bob
    dm = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()
    cid = dm['id']
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Before block'}).status_code == 201

    # Alice blocks Bob and Carol
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201
    assert client.post(f"/api/v1/blocks/{carol['id']}", headers=h_alice).status_code == 201

    # New DM creation rejected in BOTH directions (blocker -> blocked AND blocked -> blocker)
    assert client.post('/api/v1/chats', headers=h_alice, json={'person_id': carol['id']}).status_code == 403
    assert client.post('/api/v1/chats', headers=h_carol, json={'person_id': alice['id']}).status_code == 403

    # Sending in existing DM rejected in BOTH directions
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Blocker -> Blocked'}).status_code == 403
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'Blocked -> Blocker'}).status_code == 403

    # Chat list hides blocked DM for BOTH users
    assert all(c['id'] != cid for c in client.get('/api/v1/chats', headers=h_alice).json())
    assert all(c['id'] != cid for c in client.get('/api/v1/chats', headers=h_bob).json())


def test_direct_chat_clear_cannot_delete_other_users_messages_or_bypass_block(env):
    """BUG: DELETE /api/v1/chats/{cid}/messages currently wipes BOTH users' messages AND allows a blocked user to destroy the blocker's chat history."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Victim', 'alice.wipe@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Attacker', 'bob.wipe@biotech.invalid', sent)

    cid = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()['id']
    m1 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Alice message'}).json()
    m2 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'Bob harassing message'}).json()

    # Even before blocking, Bob clearing chat must NOT destroy Alice's copy of the conversation
    clear_bob = client.delete(f'/api/v1/chats/{cid}/messages', headers=h_bob)
    assert clear_bob.status_code == 200
    alice_msgs = client.get(f'/api/v1/chats/{cid}/messages', headers=h_alice).json()
    assert {msg['id'] for msg in alice_msgs} >= {m1['id'], m2['id']}, (
        f"Bob's DELETE /chats/{{cid}}/messages destroyed Alice's messages! Alice sees: {alice_msgs}"
    )

    # After Alice blocks Bob, Bob MUST get 403 on DELETE /chats/{cid}/messages
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201
    blocked_clear = client.delete(f'/api/v1/chats/{cid}/messages', headers=h_bob)
    assert blocked_clear.status_code == 403, f'Blocked user must not clear chat: {blocked_clear.status_code}'


def test_blocked_user_side_channels_typing_activity_presence_uploads_state(env):
    """BUG: Blocked user can still push typing SSE, spy on blocker online/last_seen via activity & presence, upload files/images, and call PUT /state."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Private', 'alice.side@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Stalker', 'bob.side@biotech.invalid', sent)

    cid = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()['id']
    msg = client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Hi before block'}).json()

    # Alice sends heartbeat so she is online with a real last_seen timestamp
    assert client.post('/api/v1/presence/heartbeat', headers=h_alice).status_code == 200

    # Alice blocks Bob
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201

    # Register SSE queue for Alice to verify Bob cannot push typing events to her
    loop = asyncio.new_event_loop()
    alice_q: asyncio.Queue = asyncio.Queue(maxsize=10)
    entry = (loop, alice_q, m.digest(h_alice['Authorization'][7:]), time.time() + 3600)
    m.sse_register(alice['id'], entry)
    try:
        r_typing = client.post(f'/api/v1/chats/{cid}/typing', headers=h_bob, json={'typing': True})
        assert r_typing.status_code == 403, f'Blocked user could trigger typing event: {r_typing.status_code}'
        assert alice_q.empty(), 'Blocked user pushed SSE typing event to blocker!'
    finally:
        m.sse_unregister(alice['id'], entry)
        loop.close()

    # Blocked user must not read blocker's live activity or presence
    r_act = client.get(f'/api/v1/chats/{cid}/activity', headers=h_bob)
    assert r_act.status_code == 403, f'Blocked user leaked blocker activity: {r_act.status_code} {r_act.text}'

    r_pres = client.get(f"/api/v1/presence?ids={alice['id']}", headers=h_bob)
    assert r_pres.status_code == 200
    pres_item = r_pres.json()['items'][0]
    assert pres_item['online'] is False and pres_item['last_seen'] == '', (
        f'Blocked user leaked blocker presence: {pres_item}'
    )

    # Blocked user must not upload images/files into the blocked DM or mutate state (which also returns live online status)
    r_img = client.post(f'/api/v1/chats/{cid}/attachments', headers=h_bob, files={'file': ('x.png', make_png(), 'image/png')})
    assert r_img.status_code == 403, f'Blocked user uploaded image into blocked DM: {r_img.status_code}'

    r_file = client.post(f'/api/v1/chats/{cid}/files', headers=h_bob, files={'file': ('x.txt', b'blocked', 'text/plain')})
    assert r_file.status_code == 403, f'Blocked user uploaded file into blocked DM: {r_file.status_code}'

    r_state = client.put(f'/api/v1/chats/{cid}/state', headers=h_bob, json={'last_read': msg['id']})
    assert r_state.status_code == 403, f'Blocked user mutated DM state & leaked online status: {r_state.status_code} {r_state.text}'


def test_deactivated_and_deleted_accounts_cannot_receive_messages(env):
    """BUG: send_message checks deleted=1 but forgets active=0, allowing messages to deactivated accounts."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Sender', 'alice.deact@biotech.invalid', sent)
    deact, _, _ = create_user(client, adm, 'Dave Deactivated', 'dave.deact@biotech.invalid', sent)
    gone, _, _ = create_user(client, adm, 'Gina Deleted', 'gina.del@biotech.invalid', sent)

    cid_deact = client.post('/api/v1/chats', headers=h_alice, json={'person_id': deact['id']}).json()['id']
    cid_gone = client.post('/api/v1/chats', headers=h_alice, json={'person_id': gone['id']}).json()['id']

    # Admin deactivates Dave (active=0, deleted=0) and deletes Gina (active=0, deleted=1)
    assert client.patch(f"/admin/api/participants/{deact['id']}", headers=adm, json={'active': False}).status_code == 200
    assert client.delete(f"/admin/api/participants/{gone['id']}", headers=adm).status_code == 200

    # Deleted account rejects messages and new DMs
    assert client.post(f'/api/v1/chats/{cid_gone}/messages', headers=h_alice, json={'text': 'to deleted'}).status_code == 403
    assert client.post('/api/v1/chats', headers=h_alice, json={'person_id': gone['id']}).status_code == 404

    # Deactivated account MUST also reject new messages
    r_deact = client.post(f'/api/v1/chats/{cid_deact}/messages', headers=h_alice, json={'text': 'to deactivated'})
    assert r_deact.status_code == 403, f'Deactivated account still received DM: {r_deact.status_code} {r_deact.text}'


def test_deleted_account_unread_counts_notifications_reply_sender_and_qa_pii(env):
    """BUG: Deleted account still appears in unread counts, notification inbox, reply_sender, and session_qa author_name."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Reader', 'alice.unr@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Борис Секретный', 'bob.unr@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Group', 'carol.unr@biotech.invalid', sent)

    # Bob sends an unread DM to Alice (Alice replies to one message, leaves second unread)
    cid = client.post('/api/v1/chats', headers=h_bob, json={'person_id': alice['id']}).json()['id']
    m1 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'Msg 1'}).json()
    assert client.put(f'/api/v1/chats/{cid}/state', headers=h_alice, json={'last_read': m1['id']}).status_code == 200
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Reply', 'reply_to_id': m1['id']}).status_code == 201
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'Unread from Bob'}).status_code == 201

    # Bob also posts a non-anonymous Q&A question on a real session
    sid = client.get('/api/v1/schedule', headers=h_bob).json()['items'][0]['id']
    qa_res = client.post(f'/api/v1/sessions/{sid}/qa', headers=h_bob, json={'text': 'Вопрос от Бориса', 'anonymous': False})
    assert qa_res.status_code == 201

    # Bob deletes his account via admin (or self-delete; both call scrub_deleted_account)
    assert client.delete(f"/admin/api/participants/{bob['id']}", headers=adm).status_code == 200

    # 1. Deleted user's unread messages must NOT inflate recipient's DM unread count
    dm_entry = next(c for c in client.get('/api/v1/chats', headers=h_alice).json() if c['id'] == cid)
    assert dm_entry['unread'] == 0, f'Deleted account still appears in DM unread count: {dm_entry}'

    # 2. Deleted user's notifications must not leak real name or stay unread
    notifs = client.get('/api/v1/notifications', headers=h_alice).json()
    assert notifs['unread'] == 0 and 'Борис Секретный' not in json.dumps(notifs, ensure_ascii=False), (
        f'Deleted account leaked in notifications/unread: {notifs}'
    )

    # 3. reply_sender on Alice's reply must not retain deleted Bob's real name
    msgs = client.get(f'/api/v1/chats/{cid}/messages', headers=h_alice).json()
    reply_msg = next(x for x in msgs if x['reply_to_id'] == m1['id'])
    assert 'Борис Секретный' not in reply_msg['reply_sender'], f'Deleted name leaked in reply_sender: {reply_msg}'

    # 4. session_qa author_name must be anonymized after account deletion (BT-I-008)
    qa_items = client.get(f'/api/v1/sessions/{sid}/qa', headers=h_alice).json()['items']
    bob_q = next(q for q in qa_items if q['id'] == qa_res.json()['id'])
    assert bob_q['author_name'] == 'Удалённый участник', f'Deleted user PII leaked in session_qa: {bob_q}'


def test_blocked_user_notifications_suppressed_in_group_and_inbox(env):
    """BUG: Blocking a user does not suppress group chat notifications from them or hide their unread notifications."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Notif', 'alice.ntf@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Spammer', 'bob.ntf@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Host', 'carol.ntf@biotech.invalid', sent)

    # Shared group + DM notification before block
    gid = client.post('/api/v1/groups', headers=h_carol, json={'title': 'Shared', 'member_ids': [alice['id'], bob['id']]}).json()['id']
    cid = client.post('/api/v1/chats', headers=h_bob, json={'person_id': alice['id']}).json()['id']
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'DM before block'}).status_code == 201

    # Alice blocks Bob
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201

    # Bob sends message in shared group -> must NOT create a notification for Alice
    assert client.post(f'/api/v1/groups/{gid}/messages', headers=h_bob, json={'text': 'Spam in group'}).status_code == 201

    notifs = client.get('/api/v1/notifications', headers=h_alice).json()
    bob_notifs = [n for n in notifs['items'] if n.get('actor_id') == bob['id']]
    assert bob_notifs == [] and notifs['unread'] == 0, f'Blocked user leaked into notifications: {notifs}'


def test_group_rejoin_bt_i_003_exact_1_5_leave_6_10_rejoin_11_15_visibility(env):
    """BT-I-003 exact scenario: user joins -> msgs 1..5 -> leaves -> msgs 6..10 -> re-joins -> msgs 11..15.
    Verify user sees 1..5 AND 11..15, NEVER 6..10 (messages, files, images, replies, last_message preview)."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    owner, h_owner, _ = create_user(client, adm, 'Owner G', 'owner.bt3@biotech.invalid', sent)
    rejoiner, h_rej, _ = create_user(client, adm, 'Rejoiner G', 'rej.bt3@biotech.invalid', sent)
    other, h_oth, _ = create_user(client, adm, 'Other G', 'oth.bt3@biotech.invalid', sent)

    gid = client.post('/api/v1/groups', headers=h_owner, json={
        'title': 'BT-I-003 Group', 'member_ids': [rejoiner['id'], other['id']],
    }).json()['id']
    base = f'/api/v1/chats/{gid}'

    # Interval 1: messages 1..5
    msgs_1_5 = [
        client.post(base + '/messages', headers=h_owner, json={'text': f'MSG_{i}'}).json()
        for i in range(1, 6)
    ]

    # Rejoiner leaves group
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h_rej).status_code == 200

    # Gap: messages 6..10 (including a secret file and image on msg 8)
    gap_file = client.post(base + '/files', headers=h_owner, files={'file': ('gap.txt', b'SECRET_GAP_8', 'text/plain')}).json()['attachment_id']
    gap_img = client.post(base + '/attachments', headers=h_owner, files={'file': ('gap.png', make_png(), 'image/png')}).json()['attachment_id']
    msgs_6_10 = []
    for i in range(6, 11):
        body = {'text': f'MSG_{i}'}
        if i == 8:
            body['attachment_ids'] = [gap_file, gap_img]
        msgs_6_10.append(client.post(base + '/messages', headers=h_owner, json=body).json())

    # While out, chat list preview must NOT leak any gap message 6..10
    archived_entry = next(c for c in client.get('/api/v1/chats', headers=h_rej).json() if c['id'] == gid)
    assert archived_entry['read_only'] is True
    for i in range(6, 11):
        assert f'MSG_{i}' not in archived_entry['last_message']

    # Owner re-adds Rejoiner
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_owner, json={'person_ids': [rejoiner['id']]}).status_code == 200

    # Interval 2: messages 11..15
    msgs_11_15 = [
        client.post(base + '/messages', headers=h_owner, json={'text': f'MSG_{i}'}).json()
        for i in range(11, 16)
    ]

    # Verify Rejoiner sees 1..5 AND 11..15, NEVER 6..10
    visible = client.get(base + '/messages?limit=100', headers=h_rej).json()
    visible_ids = {x['id'] for x in visible}
    visible_texts = {x['text'] for x in visible}

    for i, msg in enumerate(msgs_1_5, start=1):
        assert msg['id'] in visible_ids and f'MSG_{i}' in visible_texts
    for i, msg in enumerate(msgs_11_15, start=11):
        assert msg['id'] in visible_ids and f'MSG_{i}' in visible_texts
    for i, msg in enumerate(msgs_6_10, start=6):
        assert msg['id'] not in visible_ids and f'MSG_{i}' not in visible_texts

    # Gap files, images, replies, and read-marker probes MUST be rejected
    assert client.get(f'{base}/files/{gap_file}', headers=h_rej).status_code == 403
    assert client.get(f'{base}/attachments/{gap_img}', headers=h_rej).status_code == 403
    assert client.post(base + '/messages', headers=h_rej, json={'text': 'probe', 'reply_to_id': msgs_6_10[0]['id']}).status_code == 422
    assert client.put(base + '/state', headers=h_rej, json={'last_read': msgs_6_10[0]['id']}).status_code == 422


def test_group_rejoin_bt_i_003_read_receipts_never_include_gap_messages(env):
    """BUG: After re-joining and marking msg 15 as read, group_message_view falsely shows the re-joined user in read_by for gap msgs 6..10."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    owner, h_owner, _ = create_user(client, adm, 'Owner RR', 'owner.rr@biotech.invalid', sent)
    rejoiner, h_rej, _ = create_user(client, adm, 'Rejoiner RR', 'rej.rr@biotech.invalid', sent)
    other, _, _ = create_user(client, adm, 'Other RR', 'oth.rr@biotech.invalid', sent)

    gid = client.post('/api/v1/groups', headers=h_owner, json={
        'title': 'Read Receipt Gap', 'member_ids': [rejoiner['id'], other['id']],
    }).json()['id']
    base = f'/api/v1/chats/{gid}'

    for i in range(1, 6):
        client.post(base + '/messages', headers=h_owner, json={'text': f'M{i}'})
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h_rej).status_code == 200
    gap_ids = [
        client.post(base + '/messages', headers=h_owner, json={'text': f'GAP_{i}'}).json()['id']
        for i in range(6, 11)
    ]
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_owner, json={'person_ids': [rejoiner['id']]}).status_code == 200
    m15 = client.post(base + '/messages', headers=h_owner, json={'text': 'M15'}).json()

    # Rejoiner reads M15
    assert client.put(base + '/state', headers=h_rej, json={'last_read': m15['id']}).status_code == 200

    # Owner checks read receipts on GAP_6..GAP_10: Rejoiner NEVER saw them and MUST NOT be in read_by!
    owner_msgs = client.get(base + '/messages?limit=100', headers=h_owner).json()
    for gid_msg in gap_ids:
        row = next(x for x in owner_msgs if x['id'] == gid_msg)
        reader_ids = [r['id'] for r in row['read_by']]
        assert rejoiner['id'] not in reader_ids, (
            f'Gap message {gid_msg} falsely claims rejoined user read it! read_by={row["read_by"]}'
        )


def test_group_rejoin_bt_i_003_preserves_read_state_no_phantom_unreads(env):
    """BUG: Re-joining a group resets last_read=0, turning already-read interval-1 messages 1..5 back into phantom unreads."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    owner, h_owner, _ = create_user(client, adm, 'Owner Unread', 'owner.ur@biotech.invalid', sent)
    rejoiner, h_rej, _ = create_user(client, adm, 'Rejoiner Unread', 'rej.ur@biotech.invalid', sent)
    other, _, _ = create_user(client, adm, 'Other Unread', 'oth.ur@biotech.invalid', sent)

    gid = client.post('/api/v1/groups', headers=h_owner, json={
        'title': 'Phantom Unread Group', 'member_ids': [rejoiner['id'], other['id']],
    }).json()['id']
    base = f'/api/v1/chats/{gid}'

    msgs_1_5 = [client.post(base + '/messages', headers=h_owner, json={'text': f'M{i}'}).json() for i in range(1, 6)]
    # Rejoiner reads ALL of messages 1..5 -> unread is 0
    assert client.put(base + '/state', headers=h_rej, json={'last_read': msgs_1_5[-1]['id']}).status_code == 200
    before_leave = next(c for c in client.get('/api/v1/chats', headers=h_rej).json() if c['id'] == gid)
    assert before_leave['unread'] == 0

    # Rejoiner leaves, gap messages 6..10 are sent, Rejoiner is re-added (NO new messages yet)
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h_rej).status_code == 200
    for i in range(6, 11):
        client.post(base + '/messages', headers=h_owner, json={'text': f'GAP_{i}'})
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_owner, json={'person_ids': [rejoiner['id']]}).status_code == 200

    # Immediately upon re-join (before msgs 11..15), unread MUST remain 0 — NOT 5!
    after_rejoin = next(c for c in client.get('/api/v1/chats', headers=h_rej).json() if c['id'] == gid)
    assert after_rejoin['unread'] == 0, f'Re-joining resurrected already-read messages as unread: {after_rejoin}'


def test_reply_delete_others_message_and_former_group_member_mutations(env):
    """Cross-chat reply rejected; deleting another user's message rejected; former group member cannot edit/post/delete."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Ops', 'alice.ops@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Ops', 'bob.ops@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Ops', 'carol.ops@biotech.invalid', sent)

    dm_ab = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()['id']
    dm_ac = client.post('/api/v1/chats', headers=h_alice, json={'person_id': carol['id']}).json()['id']

    m_ab = client.post(f'/api/v1/chats/{dm_ab}/messages', headers=h_alice, json={'text': 'Private AB'}).json()
    # Cross-chat reply attempt rejected
    assert client.post(f'/api/v1/chats/{dm_ac}/messages', headers=h_alice, json={'text': 'Leak', 'reply_to_id': m_ab['id']}).status_code == 422
    # Deleting another user's DM message rejected
    assert client.delete(f"/api/v1/chats/{dm_ab}/messages/{m_ab['id']}", headers=h_bob).status_code == 403

    # Group: deleting another user's message rejected; former member cannot edit group or delete own old message
    gid = client.post('/api/v1/groups', headers=h_alice, json={'title': 'Ops Group', 'member_ids': [bob['id'], carol['id']]}).json()['id']
    g_owner_msg = client.post(f'/api/v1/groups/{gid}/messages', headers=h_alice, json={'text': 'Owner msg'}).json()
    g_bob_msg = client.post(f'/api/v1/groups/{gid}/messages', headers=h_bob, json={'text': 'Bob msg'}).json()
    assert client.delete(f"/api/v1/chats/{gid}/messages/{g_owner_msg['id']}", headers=h_bob).status_code == 403

    # Bob leaves group -> cannot delete his own old message, post, edit title, or add/remove members
    assert client.post(f'/api/v1/groups/{gid}/leave', headers=h_bob).status_code == 200
    assert client.delete(f"/api/v1/chats/{gid}/messages/{g_bob_msg['id']}", headers=h_bob).status_code == 403
    assert client.post(f'/api/v1/groups/{gid}/messages', headers=h_bob, json={'text': 'After leave'}).status_code == 403
    assert client.patch(f'/api/v1/groups/{gid}', headers=h_bob, json={'title': 'Hijack'}).status_code == 404
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_bob, json={'person_ids': [bob['id']]}).status_code == 404


def test_deleting_message_scrubs_reply_preview_and_notification_body(env):
    """BUG: Deleting a message leaves its deleted text exposed in replies' reply_preview and in recipient's notifications."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice DelMsg', 'alice.delm@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob DelMsg', 'bob.delm@biotech.invalid', sent)

    cid = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()['id']
    secret_text = 'ACCIDENTAL_CONFIDENTIAL_SECRET_999'
    m1 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': secret_text}).json()
    m2 = client.post(f'/api/v1/chats/{cid}/messages', headers=h_bob, json={'text': 'Noted', 'reply_to_id': m1['id']}).json()

    assert client.delete(f"/api/v1/chats/{cid}/messages/{m1['id']}", headers=h_alice).status_code == 200

    # Last message preview & unread check
    msgs = client.get(f'/api/v1/chats/{cid}/messages', headers=h_bob).json()
    reply_after = next(x for x in msgs if x['id'] == m2['id'])
    assert secret_text not in reply_after['reply_preview'], (
        f'Deleted message text still leaked in reply_preview: {reply_after}'
    )

    notifs = client.get('/api/v1/notifications', headers=h_bob).json()
    assert secret_text not in json.dumps(notifs, ensure_ascii=False), (
        f'Deleted message text still leaked in notifications: {notifs}'
    )


def test_dm_pdf_attachment_preview_is_not_mislabeled_as_photo(env):
    """BUG: DM last_message preview hardcodes 'Фото' for ANY attachment_id even when it is a PDF document."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Pdf', 'alice.pdf@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Pdf', 'bob.pdf@biotech.invalid', sent)

    cid = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()['id']
    up = client.post(f'/api/v1/chats/{cid}/files', headers=h_alice, files={'file': ('protocol.pdf', b'%PDF-1.7\n%%EOF\n', 'application/pdf')})
    assert up.status_code == 201
    fid = up.json()['attachment_id']
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': '', 'attachment_ids': [fid]}).status_code == 201

    dm_view = next(c for c in client.get('/api/v1/chats', headers=h_bob).json() if c['id'] == cid)
    assert dm_view['last_message'] == 'protocol.pdf', f"PDF DM preview mislabeled as '{dm_view['last_message']}'"


# ===========================================================================
# 2. POLLS, RATINGS, FAVORITES, QR
# ===========================================================================

def test_poll_concurrent_double_vote_enforces_single_vote_per_user(env):
    """Concurrent voting on a single-choice poll by the same user must never double-count or 500."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    user, h_user, _ = create_user(client, adm, 'Voter Race', 'voter.race@biotech.invalid', sent)

    polls = client.get('/api/v1/polls', headers=h_user).json()['polls']
    poll = polls[0]
    poll_id = poll['id']
    opt_ids = [o['id'] for o in poll['options']]

    def cast_vote(idx: int):
        return client.post(
            f'/api/v1/polls/{poll_id}/vote',
            headers=h_user,
            json={'option_id': opt_ids[idx % len(opt_ids)]},
        )

    with ThreadPoolExecutor(max_workers=8) as pool:
        responses = list(pool.map(cast_vote, range(12)))

    assert all(r.status_code == 200 for r in responses), [r.status_code for r in responses]
    final_poll = next(p for p in client.get('/api/v1/polls', headers=h_user).json()['polls'] if p['id'] == poll_id)
    assert final_poll['total_votes'] == 1
    assert sum(o['votes'] for o in final_poll['options']) == 1
    with m.db() as c:
        cnt = c.execute('SELECT COUNT(*) FROM poll_votes WHERE poll_id=? AND person_id=?', (poll_id, user['id'])).fetchone()[0]
        assert cnt == 1


def test_poll_vote_closed_archived_invalid_and_cross_poll_option(env):
    """Closed/archived polls reject voting (409); invalid or foreign option IDs reject voting (404)."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_user, _ = create_user(client, adm, 'Poll Tester', 'poll.test@biotech.invalid', sent)
    adm_bearer = {
        'Authorization': 'Bearer ' + client.post('/api/v1/auth/login', json={'code': env['admin_code']}).json()['access_token'],
    }

    # Admin creates a closed poll
    closed = client.post(
        '/api/v1/admin/polls',
        headers=adm_bearer,
        json={'question': 'Closed poll test?', 'status': 'closed', 'options': ['Yes', 'No']},
    )
    assert closed.status_code == 201, closed.text
    closed_poll = closed.json()

    # Voting on closed poll -> 409
    r_closed = client.post(
        f"/api/v1/polls/{closed_poll['id']}/vote",
        headers=h_user,
        json={'option_id': closed_poll['options'][0]['id']},
    )
    assert r_closed.status_code == 409

    # Voting on archived poll -> 409
    active_polls = client.get('/api/v1/polls?status=active', headers=h_user).json()['polls']
    p0, p1 = active_polls[0], active_polls[1]
    with m.db() as c:
        c.execute("UPDATE polls SET status='archived' WHERE id=?", (p1['id'],))
    r_arch = client.post(f"/api/v1/polls/{p1['id']}/vote", headers=h_user, json={'option_id': p1['options'][0]['id']})
    assert r_arch.status_code == 409

    # Non-existent option ID -> 404
    assert client.post(f"/api/v1/polls/{p0['id']}/vote", headers=h_user, json={'option_id': 'no-such-opt'}).status_code == 404

    # Cross-poll option ID (valid option belonging to another poll) -> 404
    assert client.post(f"/api/v1/polls/{p0['id']}/vote", headers=h_user, json={'option_id': p1['options'][0]['id']}).status_code == 404


def test_session_rating_bounds_non_integer_and_duplicate_averaging(env):
    """Out-of-bounds (0, 6, -1) and non-integer/bool ratings must be rejected (422); re-rating updates cleanly without inflating count."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_alice, _ = create_user(client, adm, 'Alice Rate', 'alice.rate@biotech.invalid', sent)
    _, h_bob, _ = create_user(client, adm, 'Bob Rate', 'bob.rate@biotech.invalid', sent)

    sid = client.get('/api/v1/schedule', headers=h_alice).json()['items'][0]['id']

    for bad_val in (0, 6, -1, 3.5, '4', True, False, None):
        assert client.put(f'/api/v1/sessions/{sid}/rating', headers=h_alice, json={'value': bad_val}).status_code == 422, f'PUT accepted {bad_val!r}'
        assert client.post(f'/api/v1/sessions/{sid}/rating', headers=h_alice, json={'stars': bad_val}).status_code == 422, f'POST accepted {bad_val!r}'

    # Alice rates 5 then updates to 1; Bob rates 3 -> count MUST be 2 and average MUST be 2.0
    assert client.post(f'/api/v1/sessions/{sid}/rating', headers=h_alice, json={'stars': 5}).status_code == 200
    assert client.post(f'/api/v1/sessions/{sid}/rating', headers=h_alice, json={'stars': 1}).status_code == 200
    r_bob = client.post(f'/api/v1/sessions/{sid}/rating', headers=h_bob, json={'stars': 3})
    assert r_bob.status_code == 200
    body = r_bob.json()
    assert body['count'] == 2 and body['average'] == 2.0


def test_session_rating_route_shadowing_and_split_brain_persistence(env):
    """CRITICAL BUG: main.py's GET /api/v1/sessions/{sid}/rating shadows polls_router's GET and reads from a different table ('ratings' vs 'session_ratings')."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_alice, _ = create_user(client, adm, 'Alice Split', 'alice.split@biotech.invalid', sent)
    _, h_bob, _ = create_user(client, adm, 'Bob Split', 'bob.split@biotech.invalid', sent)

    sid = client.get('/api/v1/schedule', headers=h_alice).json()['items'][0]['id']

    # Alice submits rating via POST (polls_router -> session_ratings)
    r_post = client.post(f'/api/v1/sessions/{sid}/rating', headers=h_alice, json={'stars': 5, 'comment': 'Отлично'})
    assert r_post.status_code == 200
    assert r_post.json()['user_rating'] == 5

    # Immediately fetching GET /api/v1/sessions/{sid}/rating MUST return Alice's rating (5), average, and count!
    r_get = client.get(f'/api/v1/sessions/{sid}/rating', headers=h_alice)
    assert r_get.status_code == 200
    get_body = r_get.json()
    assert get_body.get('value') == 5 and get_body.get('user_rating') == 5, (
        f'POST rating vanished on GET due to route shadowing & split tables! GET returned: {get_body}'
    )
    assert get_body.get('count') == 1 and get_body.get('average') == 5.0, (
        f'GET missing aggregate rating summary: {get_body}'
    )

    # Bob rates via PUT (legacy endpoint -> ratings); both endpoints MUST reflect unified count=2, avg=4.0
    assert client.put(f'/api/v1/sessions/{sid}/rating', headers=h_bob, json={'value': 3}).status_code == 200
    unified = client.get(f'/api/v1/sessions/{sid}/rating', headers=h_alice).json()
    assert unified.get('count') == 2 and unified.get('average') == 4.0, f'PUT and POST split-brain: {unified}'


def test_polls_router_rating_and_qa_reject_nonexistent_and_draft_sessions(env):
    """BUG: polls_router POST /sessions/{sid}/rating and /qa never validate that session_id exists or is published."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_alice, _ = create_user(client, adm, 'Alice Ghost', 'alice.ghost@biotech.invalid', sent)

    # Admin creates an unpublished DRAFT session
    draft = client.post('/admin/api/sessions', headers=adm, json={'title': 'Secret Draft Session', 'label': 'DRAFT'}).json()

    for bad_sid in ('nonexistent-session-999', draft['id']):
        r_rate = client.post(f'/api/v1/sessions/{bad_sid}/rating', headers=h_alice, json={'stars': 5})
        assert r_rate.status_code == 404, f'POST rating accepted invalid/draft session {bad_sid!r}: {r_rate.status_code} {r_rate.text}'
        r_qa = client.post(f'/api/v1/sessions/{bad_sid}/qa', headers=h_alice, json={'text': 'Question on invalid session'})
        assert r_qa.status_code == 404, f'POST Q&A accepted invalid/draft session {bad_sid!r}: {r_qa.status_code} {r_qa.text}'


def test_favorites_reject_self_blocked_admin_and_draft_content(env):
    """BUG: PUT /api/v1/favorites allows favoriting self, blocked users, internal admin, and unpublished DRAFT content."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Fav', 'alice.fav@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Fav', 'bob.fav@biotech.invalid', sent)

    draft = client.post('/admin/api/sessions', headers=adm, json={'title': 'Hidden Draft', 'label': 'DRAFT'}).json()
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201

    # Self-favorite must be rejected
    r_self = client.put('/api/v1/favorites', headers=h_alice, json={'items': [{'kind': 'people', 'item_id': alice['id']}]})
    assert r_self.status_code == 422, f'Allowed favoriting self: {r_self.status_code}'

    # Blocked user favorite must be rejected in BOTH directions
    r_blk1 = client.put('/api/v1/favorites', headers=h_alice, json={'items': [{'kind': 'people', 'item_id': bob['id']}]})
    r_blk2 = client.put('/api/v1/favorites', headers=h_bob, json={'items': [{'kind': 'people', 'item_id': alice['id']}]})
    assert r_blk1.status_code in (403, 422), f'Blocker could favorite blocked user: {r_blk1.status_code}'
    assert r_blk2.status_code in (403, 422), f'Blocked user could favorite blocker: {r_blk2.status_code}'

    # Internal admin account must not be favoriteable
    r_adm = client.put('/api/v1/favorites', headers=h_alice, json={'items': [{'kind': 'people', 'item_id': 'admin'}]})
    assert r_adm.status_code == 422, f'Attendee could favorite internal admin: {r_adm.status_code}'

    # Unpublished DRAFT session must not be favoriteable
    r_draft = client.put('/api/v1/favorites', headers=h_alice, json={'items': [{'kind': 'sessions', 'item_id': draft['id']}]})
    assert r_draft.status_code == 422, f'Attendee could favorite unpublished DRAFT session: {r_draft.status_code}'


def test_qr_contact_exchange_self_tampered_expired_blocked_deleted(env):
    """QR contact exchange rejects self-scan, tampered payloads/signatures, expired tokens, blocked users (both dirs), and deleted users."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice QR', 'alice.qr@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob QR', 'bob.qr@biotech.invalid', sent)
    gone, h_gone, _ = create_user(client, adm, 'Gone QR', 'gone.qr@biotech.invalid', sent)

    alice_tok = client.get('/api/v1/qr/my-badge', headers=h_alice).json()['token']
    bob_tok = client.get('/api/v1/qr/my-badge', headers=h_bob).json()['token']
    gone_tok = client.get('/api/v1/qr/my-badge', headers=h_gone).json()['token']

    # Self-scan -> 400
    assert client.post('/api/v1/qr/scan', headers=h_alice, json={'token': alice_tok, 'context': 'contact'}).status_code == 400

    # Tampered payload -> 403
    prefix, pay_b64, sig_b64 = alice_tok.split('.')
    fake_payload = base64.urlsafe_b64encode(json.dumps({'uid': bob['id'], 'iat': int(time.time()), 'exp': int(time.time()) + 300}).encode()).rstrip(b'=').decode()
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': f'{prefix}.{fake_payload}.{sig_b64}', 'context': 'contact'}).status_code == 403
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': f'{prefix}.{pay_b64}.{"A" * len(sig_b64)}', 'context': 'contact'}).status_code == 403
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': 'not-a-valid-qr-token', 'context': 'contact'}).status_code == 400

    # Expired token & future iat -> 403
    exp_tok, _, _ = qr_router.sign_qr_token(alice['id'], now=int(time.time()) - 400, ttl_seconds=300)
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': exp_tok, 'context': 'contact'}).status_code == 403
    fut_tok, _, _ = qr_router.sign_qr_token(alice['id'], now=int(time.time()) + 300, ttl_seconds=300)
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': fut_tok, 'context': 'contact'}).status_code == 403

    # Deleted user -> 404
    assert client.delete(f"/admin/api/participants/{gone['id']}", headers=adm).status_code == 200
    assert client.post('/api/v1/qr/scan', headers=h_alice, json={'token': gone_tok, 'context': 'contact'}).status_code == 404

    # Blocked user (BOTH directions) -> 403
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201
    assert client.post('/api/v1/qr/scan', headers=h_alice, json={'token': bob_tok, 'context': 'contact'}).status_code == 403
    assert client.post('/api/v1/qr/scan', headers=h_bob, json={'token': alice_tok, 'context': 'contact'}).status_code == 403


def test_qr_non_ascii_tampered_token_does_not_crash_500(env):
    """BUG: verify_qr_token calls .encode('ascii') without exception handling, crashing with HTTP 500 on non-ASCII QR payloads."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_alice, _ = create_user(client, adm, 'Alice Ascii', 'alice.ascii@biotech.invalid', sent)

    r = client.post('/api/v1/qr/scan', headers=h_alice, json={'token': 'sbsqr1.приветмир.сигнатура', 'context': 'contact'})
    assert r.status_code in (400, 403), f'Non-ASCII QR token crashed server with {r.status_code}: {r.text}'


def test_qr_booth_context_enforces_block_and_contacts_list_hides_blocked(env):
    """BUG: context='booth' omits block checks completely, and GET /api/v1/qr/contacts continues to leak blocked contacts."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Booth', 'alice.booth@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Booth', 'bob.booth@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Exchanged', 'carol.ex@biotech.invalid', sent)

    alice_tok = client.get('/api/v1/qr/my-badge', headers=h_alice).json()['token']
    carol_tok = client.get('/api/v1/qr/my-badge', headers=h_carol).json()['token']

    # Alice & Carol exchange contacts, then Alice blocks BOTH Bob and Carol
    assert client.post('/api/v1/qr/scan', headers=h_alice, json={'token': carol_tok, 'context': 'contact'}).status_code == 200
    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_alice).status_code == 201
    assert client.post(f"/api/v1/blocks/{carol['id']}", headers=h_alice).status_code == 201

    # Bob scanning Alice with context='booth' MUST be rejected with 403!
    r_booth = client.post('/api/v1/qr/scan', headers=h_bob, json={'token': alice_tok, 'context': 'booth', 'booth_id': 'stand-9'})
    assert r_booth.status_code == 403, f'Blocked user bypassed block via QR booth context: {r_booth.status_code} {r_booth.text}'

    # GET /api/v1/qr/contacts MUST hide blocked Carol from Alice and blocked Alice from Carol
    alice_contacts = client.get('/api/v1/qr/contacts', headers=h_alice).json()['contacts']
    carol_contacts = client.get('/api/v1/qr/contacts', headers=h_carol).json()['contacts']
    assert all(c['person_id'] != carol['id'] for c in alice_contacts), f'Blocked contact leaked to blocker: {alice_contacts}'
    assert all(c['person_id'] != alice['id'] for c in carol_contacts), f'Blocker contact leaked to blocked user: {carol_contacts}'


def test_qr_meeting_checkin_rejects_self_scan_and_non_accepted_meetings(env):
    """BUG: meeting_checkin allows self-scanning own QR badge AND allows checking into pending/expired/completed meetings."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Checkin', 'alice.ci@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Checkin', 'bob.ci@biotech.invalid', sent)

    alice_tok = client.get('/api/v1/qr/my-badge', headers=h_alice).json()['token']
    bob_tok = client.get('/api/v1/qr/my-badge', headers=h_bob).json()['token']

    # Create a PENDING meeting (Bob has NOT accepted yet)
    mtg_pending = client.post('/api/v1/meetings', headers=h_alice, json={
        'person_id': bob['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Pending Check-in', 'table_id': 'table-1',
    }).json()

    # Check-in on a PENDING meeting MUST be rejected (409)!
    r_pend = client.post('/api/v1/qr/scan', headers=h_alice, json={
        'token': bob_tok, 'context': 'meeting_checkin', 'meeting_id': mtg_pending['id'],
    })
    assert r_pend.status_code == 409, f'Allowed QR check-in on unaccepted pending meeting: {r_pend.status_code} {r_pend.text}'

    # Accept the meeting, then Alice tries to SELF-SCAN her OWN badge to fake check-in!
    assert client.patch(f"/api/v1/meetings/{mtg_pending['id']}", headers=h_bob, json={'status': 'accepted'}).status_code == 200
    r_self = client.post('/api/v1/qr/scan', headers=h_alice, json={
        'token': alice_tok, 'context': 'meeting_checkin', 'meeting_id': mtg_pending['id'],
    })
    assert r_self.status_code in (400, 403), f'Allowed self-scan QR check-in to squat partnering table: {r_self.status_code} {r_self.text}'

    # Mark meeting expired in DB -> check-in MUST be rejected (409)
    with m.db() as c:
        c.execute("UPDATE meetings SET status='expired' WHERE id=?", (mtg_pending['id'],))
    r_exp = client.post('/api/v1/qr/scan', headers=h_alice, json={
        'token': bob_tok, 'context': 'meeting_checkin', 'meeting_id': mtg_pending['id'],
    })
    assert r_exp.status_code == 409, f'Allowed QR check-in on expired meeting: {r_exp.status_code} {r_exp.text}'


# ===========================================================================
# 3. AUTH, SESSION EDGE CASES, MODERATION & CROSS-ROUTER ENFORCEMENT
# ===========================================================================

def test_auth_lockout_not_bypassed_by_uppercase_or_whitespace_email(env):
    """5 failed password-login attempts mixing uppercase and whitespace must lock the canonical email across all variants."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    _, h_user, _ = create_user(client, adm, 'Lock Case', 'user@mail.ru', sent)
    assert client.post('/api/v1/auth/password', headers=h_user, json={'password': 'ValidStrongPass!2027'}).status_code == 200

    variants = [
        'user@mail.ru',
        'USER@Mail.ru',
        '  User@MAIL.RU  ',
        '\tuser@MAIL.ru\n',
        'UsEr@mAiL.rU ',
    ]
    for i, email_var in enumerate(variants):
        r = client.post('/api/v1/auth/password-login', json={'email': email_var, 'password': f'wrong-pass-{i}'})
        assert r.status_code == 401, f'Attempt {i + 1} with {email_var!r} returned {r.status_code}'

    # 6th attempt with uppercase + whitespace AND correct password MUST be locked out (429)!
    for probe in ('USER@Mail.ru', '  user@mail.ru  ', 'user@mail.ru'):
        locked = client.post('/api/v1/auth/password-login', json={'email': probe, 'password': 'ValidStrongPass!2027'})
        assert locked.status_code == 429, f'Lockout bypassed using {probe!r}: {locked.status_code}'
        assert 'Retry-After' in locked.headers


def test_otp_single_use_and_expired_otp_rejected_across_all_flows(env):
    """OTP codes must be strictly single-use and rejected immediately once expired across login, reset, change, and delete flows."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    email = 'otp.edge@biotech.invalid'
    user, h_user, _ = create_user(client, adm, 'OTP Edge', email, sent)
    assert client.post('/api/v1/auth/password', headers=h_user, json={'password': 'StartStrongPass!2027'}).status_code == 200

    # Clear cooldowns so we can exercise every OTP flow sequentially
    def clear_otp_limits():
        with m.db() as c:
            c.execute('DELETE FROM otp_send_log WHERE email=?', (email,))
            c.execute('DELETE FROM rate_limits')

    # 1. Login OTP: single-use + expired rejection
    clear_otp_limits()
    sel1 = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    s1 = client.post('/api/v1/auth/send-pin', json={'selection_id': sel1}).json()
    otp1 = sent['pin'][-1][1]
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': s1['challenge_id'], 'code': otp1}).status_code == 200
    # Reuse after verify -> 401
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': s1['challenge_id'], 'code': otp1}).status_code == 401

    clear_otp_limits()
    sel2 = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    s2 = client.post('/api/v1/auth/send-pin', json={'selection_id': sel2}).json()
    otp2 = sent['pin'][-1][1]
    with m.db() as c:
        c.execute('UPDATE auth_challenges SET expires=? WHERE hash=?', (time.time() - 5, m.digest(s2['challenge_id'])))
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': s2['challenge_id'], 'code': otp2}).status_code == 401

    # 2. Password reset OTP: expired rejection + single-use
    clear_otp_limits()
    assert client.post('/api/v1/auth/password-reset/request', json={'email': email}).status_code == 200
    rst_code = sent['reset'][-1][1]
    with m.db() as c:
        c.execute('UPDATE password_reset_codes SET expires=? WHERE person_id=?', (time.time() - 5, user['id']))
    assert client.post('/api/v1/auth/password-reset/confirm', json={'email': email, 'code': rst_code, 'password': 'ExpiredTryPass!2027'}).status_code == 401

    clear_otp_limits()
    assert client.post('/api/v1/auth/password-reset/request', json={'email': email}).status_code == 200
    rst_code2 = sent['reset'][-1][1]
    assert client.post('/api/v1/auth/password-reset/confirm', json={'email': email, 'code': rst_code2, 'password': 'ResetFreshPass!2027'}).status_code == 200
    # Reuse after confirm -> 401
    assert client.post('/api/v1/auth/password-reset/confirm', json={'email': email, 'code': rst_code2, 'password': 'ReuseResetPass!2027'}).status_code == 401

    # Re-login with new password for authenticated OTP flows
    tok = client.post('/api/v1/auth/password-login', json={'email': email, 'password': 'ResetFreshPass!2027'}).json()['access_token']
    h_new = {'Authorization': 'Bearer ' + tok}

    # 3. Password change OTP: expired + single-use (BUG-CC-10: 400 so valid Bearer session is not force-logged out)
    clear_otp_limits()
    assert client.post('/api/v1/me/password/request-code', headers=h_new).status_code == 200
    chg_code = sent['reset'][-1][1]
    with m.db() as c:
        c.execute('UPDATE password_reset_codes SET expires=? WHERE person_id=?', (time.time() - 5, user['id']))
    assert client.post('/api/v1/me/password/change', headers=h_new, json={'code': chg_code, 'password': 'ExpiredChgPass!2027'}).status_code == 400

    clear_otp_limits()
    assert client.post('/api/v1/me/password/request-code', headers=h_new).status_code == 200
    chg_code2 = sent['reset'][-1][1]
    assert client.post('/api/v1/me/password/change', headers=h_new, json={'code': chg_code2, 'password': 'ChangedFreshPass!27'}).status_code == 200
    assert client.post('/api/v1/me/password/change', headers=h_new, json={'code': chg_code2, 'password': 'ReuseChangedPass!27'}).status_code == 400

    # 4. Delete account OTP: expired rejection (BUG-CC-10: 400 so valid Bearer session is not force-logged out)
    clear_otp_limits()
    assert client.post('/api/v1/me/delete-request', headers=h_new).status_code == 200
    del_code = sent['delete'][-1][1]
    with m.db() as c:
        c.execute('UPDATE delete_codes SET expires=? WHERE person_id=?', (time.time() - 5, user['id']))
    assert client.post('/api/v1/me/delete-confirm', headers=h_new, json={'code': del_code}).status_code == 400


def test_password_reset_revokes_all_sessions_sse_and_pending_otps_immediately(env):
    """Password reset must immediately revoke ALL API/web sessions, ALL live SSE streams, AND invalidate pre-reset pending login/delete OTPs."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    email = 'org.reset@biotech.invalid'
    org, h_dev1, org_code = create_user(client, adm, 'Olga ResetOrg', email, sent, role='organizer', onboard=False, device_id='dev-1')
    h_dev2 = {
        'Authorization': 'Bearer ' + client.post(
            '/api/v1/auth/login', json={'code': org_code}, headers={'X-Device-Id': 'dev-2', 'X-Device-Name': 'Device 2'}
        ).json()['access_token'],
    }
    assert client.post('/api/v1/auth/password', headers=h_dev1, json={'password': 'OldOrgPassword!2027'}).status_code == 200
    # Re-issue dev2 + web admin cookie session for Olga
    h_dev2 = {
        'Authorization': 'Bearer ' + client.post(
            '/api/v1/auth/login', json={'code': org_code}, headers={'X-Device-Id': 'dev-2', 'X-Device-Name': 'Device 2'}
        ).json()['access_token'],
    }
    with TestClient(m.app) as org_web:
        wlogin = org_web.post('/admin/login', json={'code': org_code})
        assert wlogin.status_code == 200
        org_cookie = org_web.cookies.get(m.COOKIE)
        assert org_cookie

    # Issue a pending login OTP BEFORE password reset (simulating an in-flight attacker/session challenge)
    sel = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    send_res = client.post('/api/v1/auth/send-pin', json={'selection_id': sel})
    assert send_res.status_code == 200
    pending_ch, pending_otp = send_res.json()['challenge_id'], sent['pin'][-1][1]

    # Attach live SSE queues to both API sessions
    loop = asyncio.new_event_loop()
    q1, q2 = asyncio.Queue(maxsize=10), asyncio.Queue(maxsize=10)
    h1_hash = m.digest(h_dev1['Authorization'][7:])
    h2_hash = m.digest(h_dev2['Authorization'][7:])
    e1 = (loop, q1, h1_hash, time.time() + 3600)
    e2 = (loop, q2, h2_hash, time.time() + 3600)
    m.sse_register(org['id'], e1)
    m.sse_register(org['id'], e2)
    try:
        # Execute password reset
        assert client.post('/api/v1/auth/password-reset/request', json={'email': email}).status_code == 200
        reset_code = sent['reset'][-1][1]
        conf = client.post('/api/v1/auth/password-reset/confirm', json={
            'email': email, 'code': reset_code, 'password': 'NewOrgPassword!2027',
        })
        assert conf.status_code == 200, conf.text

        # Both live SSE queues MUST receive immediate _SSE_CLOSE
        assert loop.run_until_complete(asyncio.wait_for(q1.get(), timeout=1.0)) is m._SSE_CLOSE
        assert loop.run_until_complete(asyncio.wait_for(q2.get(), timeout=1.0)) is m._SSE_CLOSE
    finally:
        m.sse_unregister(org['id'], e1)
        m.sse_unregister(org['id'], e2)
        loop.close()

    # All API and web sessions MUST be revoked immediately
    assert client.get('/api/v1/me', headers=h_dev1).status_code == 401
    assert client.get('/api/v1/me', headers=h_dev2).status_code == 401
    assert client.get('/admin/api/session', headers={'Cookie': f'{m.COOKIE}={org_cookie}'}).status_code == 401
    assert m._sse_session_valid(h1_hash) is False and m._sse_session_valid(h2_hash) is False

    # BUG: Pre-reset pending login OTP MUST ALSO be invalidated so an attacker cannot immediately mint a fresh session!
    r_stale_otp = client.post('/api/v1/auth/verify-pin', json={'challenge_id': pending_ch, 'code': pending_otp})
    assert r_stale_otp.status_code == 401, (
        f'Pre-reset login OTP remained valid after password reset and minted a new token! {r_stale_otp.status_code}'
    )


def test_sibling_routers_enforce_bt_i_012_onboarding_gate(env):
    """CRITICAL BUG: Unverified / non-onboarded users blocked on /api/v1/people bypass BT-I-012 via recsys, qr, and partners routers."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    peer, h_peer, _ = create_user(client, adm, 'Verified Target', 'peer.ob2@biotech.invalid', sent, onboard=True)
    _, h_unv, _ = create_user(client, adm, 'Unverified Probe', 'unv.ob2@biotech.invalid', sent, onboard=False)

    # Confirm main.py enforces onboarding_required on /api/v1/people
    assert client.get('/api/v1/people', headers=h_unv).status_code == 403

    # Sibling networking endpoints MUST ALSO return 403 onboarding_required (NOT leak attendee directory!)
    r_rec_people = client.get('/api/v1/recsys/people?tau=0.0', headers=h_unv)
    assert r_rec_people.status_code == 403, f'Unverified user bypassed BT-I-012 via /recsys/people (leaked peer={peer["name"]!r}): {r_rec_people.status_code} {r_rec_people.text}'

    r_rec_ice = client.get(f"/api/v1/recsys/icebreakers/{peer['id']}", headers=h_unv)
    assert r_rec_ice.status_code == 403, f'Unverified user bypassed BT-I-012 via /recsys/icebreakers: {r_rec_ice.status_code}'

    r_rec_vp = client.get('/api/v1/recsys/vector-pack', headers=h_unv)
    assert r_rec_vp.status_code == 403, f'Unverified user bypassed BT-I-012 via /recsys/vector-pack: {r_rec_vp.status_code}'

    r_qr = client.get('/api/v1/qr/my-badge', headers=h_unv)
    assert r_qr.status_code == 403, f'Unverified user bypassed BT-I-012 via /qr/my-badge: {r_qr.status_code}'

    peer_tok = client.get('/api/v1/qr/my-badge', headers=h_peer).json()['token']
    r_scan = client.post('/api/v1/qr/scan', headers=h_unv, json={'token': peer_tok, 'context': 'contact'})
    assert r_scan.status_code == 403, f'Unverified user bypassed BT-I-012 via /qr/scan: {r_scan.status_code}'

    r_book = client.post('/api/v1/partners/partner-booth-9/book-slot', headers=h_unv, json={
        'slot_start': '2027-05-20T11:00:00+03:00', 'topic': 'BD',
    })
    assert r_book.status_code == 403, f'Unverified user bypassed BT-I-012 via /partners/book-slot: {r_book.status_code}'


def test_sibling_routers_enforce_bt_i_011_admin_idle_timeout(env):
    """BUG: polls_router.require_admin ignores last_activity_at, letting an idle-expired admin Bearer OR cookie session create polls."""
    client = env['client']
    adm_csrf = login_admin(client)
    cookie_val = client.cookies.get(m.COOKIE)
    assert cookie_val
    web_hash = m.digest(cookie_val)

    adm_tok = client.post('/api/v1/auth/login', json={'code': env['admin_code']}).json()['access_token']
    api_hash = m.digest(adm_tok)

    # Age BOTH admin sessions past the 30-minute (1800s) inactivity threshold
    with m.db() as c:
        c.execute('UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash IN (?, ?)', (time.time() - 2000, time.time() - 2000, web_hash, api_hash))

    # 1. Idle-expired admin Bearer token MUST be rejected with 401 on /api/v1/admin/polls
    r_bearer = client.post(
        '/api/v1/admin/polls',
        headers={'Authorization': 'Bearer ' + adm_tok},
        json={'question': 'Created by idle-expired Bearer admin?', 'options': ['A', 'B']},
    )
    assert r_bearer.status_code == 401, (
        f'Idle-expired admin Bearer token bypassed BT-I-011 on /api/v1/admin/polls! status={r_bearer.status_code} {r_bearer.text}'
    )

    # 2. Idle-expired admin web cookie MUST also be rejected with 401 on /api/v1/admin/polls
    r_cookie = client.post(
        '/api/v1/admin/polls',
        headers={**adm_csrf, 'Cookie': f'{m.COOKIE}={cookie_val}'},
        json={'question': 'Created by idle-expired cookie admin?', 'options': ['A', 'B']},
    )
    assert r_cookie.status_code == 401, (
        f'Idle-expired admin cookie bypassed BT-I-011 on /api/v1/admin/polls! status={r_cookie.status_code} {r_cookie.text}'
    )


def test_report_message_self_system_and_cross_table_id_collision(env):
    """BUG: POST /api/v1/reports allows reporting own messages & system messages, and collides messages.id with group_messages.id."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice Rep', 'alice.rep@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, adm, 'Bob Rep', 'bob.rep@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, adm, 'Carol Rep', 'carol.rep@biotech.invalid', sent)

    # Create DM msg id=1 (sent by Carol) and Group msg id=1 (sent by Bob)
    cid = client.post('/api/v1/chats', headers=h_carol, json={'person_id': alice['id']}).json()['id']
    dm_msg = client.post(f'/api/v1/chats/{cid}/messages', headers=h_carol, json={'text': 'Friendly DM from Carol'}).json()
    own_dm = client.post(f'/api/v1/chats/{cid}/messages', headers=h_alice, json={'text': 'Alice own msg'}).json()

    gid = client.post('/api/v1/groups', headers=h_bob, json={'title': 'Rep Group', 'member_ids': [alice['id'], carol['id']]}).json()['id']
    grp_msg = client.post(f'/api/v1/groups/{gid}/messages', headers=h_bob, json={'text': 'Abusive group msg from Bob'}).json()
    assert dm_msg['id'] == grp_msg['id'] == 1

    # Reporting own message MUST be rejected (422/404)
    r_own = client.post('/api/v1/reports', headers=h_alice, json={'target_type': 'message', 'target_id': str(own_dm['id']), 'reason': 'Self'})
    assert r_own.status_code in (404, 422), f'Allowed user to report their own message: {r_own.status_code}'

    # Generate a group system message (title change) and try reporting it -> MUST be rejected
    assert client.patch(f'/api/v1/groups/{gid}', headers=h_bob, json={'title': 'Renamed Group'}).status_code == 200
    sys_msg = [x for x in client.get(f'/api/v1/groups/{gid}/messages', headers=h_alice).json() if x['kind'] == 'system'][-1]
    r_sys = client.post('/api/v1/reports', headers=h_alice, json={'target_type': 'message', 'target_id': str(sys_msg['id']), 'reason': 'System'})
    assert r_sys.status_code in (404, 422), f'Allowed reporting group system message: {r_sys.status_code}'


def test_partner_booth_booking_summit_date_and_cross_booth_overlap(env):
    """BUG: partners_router allows booking out-of-summit dates (1999) and double-booking the same user across two booths simultaneously."""
    client, sent = env['client'], env['sent_mail']
    adm = login_admin(client)
    alice, h_alice, _ = create_user(client, adm, 'Alice BoothBook', 'alice.bb@biotech.invalid', sent)

    # Booking a date in year 1999 (outside summit dates) MUST be rejected (422)
    r_past = client.post('/api/v1/partners/partner-booth-9/book-slot', headers=h_alice, json={
        'slot_start': '1999-01-01T10:00:00+03:00', 'topic': 'BD',
    })
    assert r_past.status_code == 422, f'Allowed partner booth booking in 1999: {r_past.status_code} {r_past.text}'

    # Booking two DIFFERENT booths at the exact same 15-min slot by the same user MUST conflict (409)
    slot = '2027-05-20T12:00:00+03:00'
    assert client.post('/api/v1/partners/partner-booth-9/book-slot', headers=h_alice, json={'slot_start': slot, 'topic': 'BD'}).status_code == 201
    r_overlap = client.post('/api/v1/partners/partner-booth-10/book-slot', headers=h_alice, json={'slot_start': slot, 'topic': 'BD'})
    assert r_overlap.status_code == 409, f'Same attendee double-booked across two booths simultaneously: {r_overlap.status_code}'
