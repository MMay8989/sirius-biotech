"""Targeted regression tests for M0A-MAIN-SECURITY-SSE audit fixes:
P0-01..P0-07, P0-12, P0-13, and P1-01..P1-07.
"""
from __future__ import annotations

import asyncio
import importlib.util
import os
import secrets
import sys
import time
from io import BytesIO
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
BACKEND_DIR = REPO_ROOT / 'backend'
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

_spec = importlib.util.spec_from_file_location('sbs_audit_pkg_a1_main', BACKEND_DIR / 'main.py')
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)


def make_png(color: str = 'teal', size: tuple[int, int] = (48, 48)) -> bytes:
    buf = BytesIO()
    Image.new('RGB', size, color).save(buf, format='PNG')
    return buf.getvalue()


@pytest.fixture
def prod_env(tmp_path, monkeypatch):
    """Run in strict production mode (SBS_TESTING unset, SBS_ENV=production)."""
    monkeypatch.delenv('SBS_TESTING', raising=False)
    monkeypatch.setenv('SBS_ENV', 'production')

    admin_code = 'AdmA1!' + secrets.token_urlsafe(24)
    viewer_code = 'VwrA1!' + secrets.token_urlsafe(24)
    pin_secret = 'PinA1!' + secrets.token_urlsafe(24)
    storage_key = 'StoA1!' + secrets.token_urlsafe(24)

    monkeypatch.setenv('ADMIN_CODE', admin_code)
    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    monkeypatch.setenv('PIN_LOOKUP_SECRET', pin_secret)
    monkeypatch.setenv('SBS_STORAGE_KEY', storage_key)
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
    monkeypatch.delenv('SBS_ENCRYPT_MESSAGES', raising=False)
    monkeypatch.delenv('SBS_SSE_MAX_PER_USER', raising=False)
    monkeypatch.delenv('SBS_SSE_MAX_GLOBAL', raising=False)

    db_path = tmp_path / 'audit_pkg_a1.sqlite3'
    monkeypatch.setattr(m, 'DB', str(db_path))
    monkeypatch.setattr(m, 'DB_PATH', str(db_path))
    monkeypatch.setattr(m, 'AVATAR_DIR', tmp_path / 'uploads')
    monkeypatch.setattr(m, 'CHAT_IMAGE_DIR', tmp_path / 'chat-images')
    monkeypatch.setattr(m, 'CHAT_FILE_DIR', tmp_path / 'chat-files')
    monkeypatch.setattr(m, '_storage_cipher_cache', None)

    sent_mail: dict[str, list[tuple[str, str]]] = {'pin': [], 'reset': [], 'delete': []}
    monkeypatch.setattr(m, 'deliver_pin', lambda recipient, code: sent_mail['pin'].append((recipient, code)))
    monkeypatch.setattr(m, 'deliver_password_reset_code', lambda recipient, code: sent_mail['reset'].append((recipient, code)))
    monkeypatch.setattr(m, 'deliver_delete_code', lambda recipient, code: sent_mail['delete'].append((recipient, code)))

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_order.clear()
        m._sse_counts.clear()

    yield {
        'tmp_path': tmp_path,
        'db_path': db_path,
        'admin_code': admin_code,
        'viewer_code': viewer_code,
        'pin_secret': pin_secret,
        'storage_key': storage_key,
        'sent_mail': sent_mail,
    }

    with m._sse_lock:
        m._sse_clients.clear()
        m._sse_order.clear()
        m._sse_counts.clear()


@pytest.fixture
def client(prod_env):
    with TestClient(m.app) as c:
        yield c


def login_admin(c: TestClient, code: str | None = None) -> dict[str, str]:
    resp = c.post('/admin/login', json={'code': code or os.environ['ADMIN_CODE']})
    assert resp.status_code == 200, resp.text
    return {'X-CSRF-Token': resp.json()['csrf_token']}


def create_user(
    c: TestClient,
    admin_csrf: dict[str, str],
    name: str,
    email: str,
    sent_mail: dict[str, list[tuple[str, str]]],
    *,
    role: str = 'attendee',
    onboard: bool = True,
    company: str = 'Sirius Biotech Lab',
) -> tuple[dict, dict[str, str], str]:
    created = c.post(
        '/admin/api/participants',
        headers=admin_csrf,
        json={
            'name': name,
            'last_name': name.split()[-1],
            'first_name': name.split()[0],
            'recovery_email': email,
            'role': role,
            'company': company if onboard else '',
            'publish_in_directory': onboard,
        },
    )
    assert created.status_code == 201, created.text
    payload = created.json()
    code = payload['code']
    profile = payload['profile']
    login = c.post('/api/v1/auth/login', json={'code': code})
    assert login.status_code == 200, login.text
    return profile, {'Authorization': 'Bearer ' + login.json()['access_token']}, code


# ---------------------------------------------------------------------------
# P0-01: Encrypted chat notifications.body + cleanup on clear & group delete
# ---------------------------------------------------------------------------

def test_p0_01_chat_notifications_encrypted_and_purged(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Alpha One', 'a1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Beta Two', 'b2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Gamma Three', 'g3@biotech.invalid', sent)

    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    dm_secret = 'CONFIDENTIAL_DM_NOTIFICATION_98765'
    r_dm = client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h1, json={'text': dm_secret})
    assert r_dm.status_code == 201

    grp = client.post('/api/v1/groups', headers=h1, json={'title': 'Secret Grp', 'member_ids': [p2['id'], p3['id']]}).json()
    grp_secret = 'CONFIDENTIAL_GRP_NOTIFICATION_54321'
    r_grp = client.post(f"/api/v1/groups/{grp['id']}/messages", headers=h1, json={'text': grp_secret})
    assert r_grp.status_code == 201

    # Raw SQLite notifications.body MUST be AES-256-GCM ciphertext with zero plaintext.
    with m.db() as c:
        rows = c.execute("SELECT kind, body, target_type FROM notifications WHERE person_id=? AND kind='chat'", (p2['id'],)).fetchall()
        assert len(rows) == 2
        for row in rows:
            assert row['body'].startswith(m.MSG_ENC_PREFIX)
            assert dm_secret not in row['body']
            assert grp_secret not in row['body']

    # API transparently decrypts both notifications.
    ntfs = client.get('/api/v1/notifications', headers=h2).json()['items']
    bodies = {item['body'] for item in ntfs}
    assert dm_secret in bodies and grp_secret in bodies

    # Clearing DM chat removes caller's chat notifications from SQLite.
    assert client.delete(f"/api/v1/chats/{chat['id']}/messages", headers=h2).status_code == 200
    with m.db() as c:
        assert c.execute("SELECT COUNT(*) FROM notifications WHERE person_id=? AND target_id=?", (p2['id'], chat['id'])).fetchone()[0] == 0

    # Deleting group removes all group notifications from SQLite.
    assert client.delete(f"/api/v1/groups/{grp['id']}", headers=h1).status_code == 200
    with m.db() as c:
        assert c.execute("SELECT COUNT(*) FROM notifications WHERE target_type='group' AND target_id=?", (grp['id'],)).fetchone()[0] == 0


# ---------------------------------------------------------------------------
# P0-02: Onboarding gate & block isolation across settings/presence/reports/favorites
# ---------------------------------------------------------------------------

def test_p0_02_onboarding_gate_and_block_profile_protection(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    victim, h_victim, _ = create_user(client, admin_csrf, 'Victim Full', 'victim@biotech.invalid', sent, onboard=True)
    assert client.patch('/api/v1/me', headers=h_victim, json={'bio': 'Private Bio', 'position': 'CSO', 'interests': ['CAR-T']}).status_code == 200

    unonb, h_unonb, _ = create_user(client, admin_csrf, 'Unonb User', 'unonb@biotech.invalid', sent, onboard=False)
    attacker, h_att, _ = create_user(client, admin_csrf, 'Attacker User', 'att@biotech.invalid', sent, onboard=True)

    # Un-onboarded user MUST get 403 onboarding_required on all networking/settings routes.
    for method, path, body in (
        ('GET', f"/api/v1/presence?ids={victim['id']}", None),
        ('POST', '/api/v1/presence/heartbeat', None),
        ('POST', f"/api/v1/me/hidden-recommendations/{victim['id']}", None),
        ('GET', '/api/v1/me/hidden-recommendations', None),
        ('POST', f"/api/v1/blocks/{victim['id']}", None),
        ('GET', '/api/v1/blocks', None),
        ('POST', f"/api/v1/me/muted/{victim['id']}", None),
        ('GET', '/api/v1/me/muted', None),
        ('POST', '/api/v1/reports', {'target_type': 'person', 'target_id': victim['id'], 'reason': 'probe'}),
        ('PUT', '/api/v1/favorites', {'items': [{'kind': 'people', 'item_id': victim['id']}]}),
    ):
        resp = client.request(method, path, headers=h_unonb, json=body)
        assert resp.status_code == 403, f'{method} {path} returned {resp.status_code}: {resp.text}'
        assert resp.json()['detail'] == 'onboarding_required'

    # Un-onboarded user can still favorite sessions (non-people).
    sess = client.get('/api/v1/schedule', headers=h_unonb).json()['items'][0]['id']
    assert client.put('/api/v1/favorites', headers=h_unonb, json={'items': [{'kind': 'sessions', 'item_id': sess}]}).status_code == 200

    # Victim blocks attacker -> attacker cannot add victim to hidden-recommendations, muted, or blocks, nor system/unonb users.
    assert client.post(f"/api/v1/blocks/{attacker['id']}", headers=h_victim).status_code == 201
    for path in (
        f"/api/v1/me/hidden-recommendations/{victim['id']}",
        f"/api/v1/me/muted/{victim['id']}",
        f"/api/v1/blocks/{victim['id']}",
        '/api/v1/me/hidden-recommendations/admin',
        '/api/v1/me/muted/admin',
        f"/api/v1/me/hidden-recommendations/{unonb['id']}",
        f"/api/v1/me/muted/{unonb['id']}",
    ):
        assert client.post(path, headers=h_att).status_code == 404, path

    # Victim's own GET /api/v1/blocks returns minimal fields (no bio/company/position/interests) and excludes deactivated users.
    blk_items = client.get('/api/v1/blocks', headers=h_victim).json()['items']
    assert len(blk_items) == 1
    assert blk_items[0]['id'] == attacker['id']
    assert blk_items[0]['bio'] == '' and blk_items[0]['company'] == '' and blk_items[0]['interests'] == []

    assert client.patch(f"/admin/api/participants/{attacker['id']}", headers=admin_csrf, json={'active': False}).status_code == 200
    assert client.get('/api/v1/blocks', headers=h_victim).json()['items'] == []


# ---------------------------------------------------------------------------
# P0-03: Deny-by-default /media/avatars/{name} (private groups, orphans, .png aliases)
# ---------------------------------------------------------------------------

def test_p0_03_avatar_access_deny_by_default_groups_orphans_and_aliases(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    u1, h1, _ = create_user(client, admin_csrf, 'Av One', 'av1@biotech.invalid', sent)
    u2, h2, _ = create_user(client, admin_csrf, 'Av Two', 'av2@biotech.invalid', sent)
    u3, h3, _ = create_user(client, admin_csrf, 'Av Three', 'av3@biotech.invalid', sent)
    outsider, h_out, _ = create_user(client, admin_csrf, 'Av Outsider', 'avout@biotech.invalid', sent)

    # 1. Private group avatar: member gets 200, outsider gets 404.
    grp = client.post('/api/v1/groups', headers=h1, json={'title': 'Private Grp', 'member_ids': [u2['id'], u3['id']]}).json()
    up_grp = client.post(f"/api/v1/groups/{grp['id']}/avatar", headers=h1, files={'file': ('g.png', make_png('blue'), 'image/png')})
    assert up_grp.status_code == 200, up_grp.text
    grp_av = up_grp.json()['avatar_url']
    assert client.get(grp_av, headers=h2).status_code == 200
    assert client.get(grp_av, headers=h_out).status_code == 404

    # 2. Orphan file on disk: outsider gets 404, admin Bearer gets 200.
    orphan_name = secrets.token_hex(32) + '.webp'
    (m.AVATAR_DIR / orphan_name).write_bytes(make_png('red'))
    assert client.get('/media/avatars/' + orphan_name, headers=h_out).status_code == 404
    admin_tok = client.post('/api/v1/auth/login', json={'code': prod_env['admin_code']}).json()['access_token']
    assert client.get('/media/avatars/' + orphan_name, headers={'Authorization': 'Bearer ' + admin_tok}).status_code == 200

    # 3. .png alias pointing to a blocked user's .webp avatar MUST return 404 to blocked peer.
    up_u1 = client.post('/api/v1/profile/avatar', headers=h1, files={'file': ('u1.png', make_png('green'), 'image/png')})
    assert up_u1.status_code == 200
    webp_name = up_u1.json()['avatar_url'].rsplit('/', 1)[1]
    png_alias_name = secrets.token_hex(32) + '.png'
    aliases_dir = m.AVATAR_DIR / 'aliases'
    aliases_dir.mkdir(parents=True, exist_ok=True)
    (aliases_dir / (png_alias_name + '.alias')).write_text(webp_name, encoding='ascii')

    assert client.get('/media/avatars/' + png_alias_name, headers=h_out).status_code == 200
    assert client.post(f"/api/v1/blocks/{outsider['id']}", headers=h1).status_code == 201
    assert client.get('/media/avatars/' + png_alias_name, headers=h_out).status_code == 404


# ---------------------------------------------------------------------------
# P0-04: Recipient binding & full code revocation on email/password/code changes
# ---------------------------------------------------------------------------

def test_p0_04_codes_bound_to_recipient_and_revoked(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    u1, h1, _ = create_user(client, admin_csrf, 'Reset User', 'old.reset@biotech.invalid', sent)

    # 1. Request reset code -> admin changes email without publish_in_directory -> email_verified=0 & code revoked.
    assert client.post('/api/v1/auth/password-reset/request', json={'email': 'old.reset@biotech.invalid'}).status_code == 200
    old_reset_code = sent['reset'][-1][1]
    patch = client.patch(
        f"/admin/api/participants/{u1['id']}",
        headers=admin_csrf,
        json={'recovery_email': 'new.reset@biotech.invalid'},
    )
    assert patch.status_code == 200
    assert patch.json()['email_verified'] is False
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'new.reset@biotech.invalid', 'code': old_reset_code, 'password': 'NewStrongPass!2027',
    }).status_code == 401
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'old.reset@biotech.invalid', 'code': old_reset_code, 'password': 'NewStrongPass!2027',
    }).status_code == 401

    # 2. Request reset code -> user sets password via /auth/password -> old reset code is revoked.
    u2, h2, _ = create_user(client, admin_csrf, 'Pw User', 'pw.rev@biotech.invalid', sent)
    assert client.post('/api/v1/auth/password-reset/request', json={'email': 'pw.rev@biotech.invalid'}).status_code == 200
    rst_code = sent['reset'][-1][1]
    assert client.post('/api/v1/auth/password', headers=h2, json={'password': 'InitialStrongPass!27'}).status_code == 200
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'pw.rev@biotech.invalid', 'code': rst_code, 'password': 'AnotherStrongPass!27',
    }).status_code == 401

    # 3. Code rotation revokes auth_selections, auth_challenges, password_reset_codes, and delete_codes.
    u3, h3, _ = create_user(client, admin_csrf, 'Rot User', 'rot.rev@biotech.invalid', sent)
    assert client.post('/api/v1/auth/password-reset/request', json={'email': 'rot.rev@biotech.invalid'}).status_code == 200
    assert client.post('/api/v1/me/delete-request', headers=h3).status_code == 200
    sel = client.post('/api/v1/auth/search-email', json={'email': 'rot.rev@biotech.invalid'}).json()['items'][0]['selection_id']
    assert client.post('/api/v1/auth/send-pin', json={'selection_id': sel}).status_code == 200
    assert client.post(f"/admin/api/participants/{u3['id']}/code", headers=admin_csrf, json={}).status_code == 200
    with m.db() as c:
        for tbl in ('auth_selections', 'auth_challenges', 'password_reset_codes', 'delete_codes'):
            assert c.execute(f'SELECT COUNT(*) FROM {tbl} WHERE person_id=?', (u3['id'],)).fetchone()[0] == 0

    # 4. Recipient mismatch in delete_codes rejects confirmation even if code matches.
    u4, h4, _ = create_user(client, admin_csrf, 'Del Bind', 'del.bind@biotech.invalid', sent)
    assert client.post('/api/v1/me/delete-request', headers=h4).status_code == 200
    del_code = sent['delete'][-1][1]
    with m.db() as c:
        c.execute("UPDATE delete_codes SET recipient='other@biotech.invalid' WHERE person_id=?", (u4['id'],))
    assert client.post('/api/v1/me/delete-confirm', headers=h4, json={'code': del_code}).status_code == 400


# ---------------------------------------------------------------------------
# P0-05: validate_runtime_security validates SBS_STORAGE_KEY
# ---------------------------------------------------------------------------

def test_p0_05_validate_runtime_security_rejects_weak_storage_key(monkeypatch):
    strong = 'ProdKey!' + secrets.token_urlsafe(24)
    monkeypatch.delenv('SBS_TESTING', raising=False)
    monkeypatch.setenv('SBS_ENV', 'production')
    monkeypatch.setenv('ADMIN_CODE', strong)
    monkeypatch.setenv('PIN_LOOKUP_SECRET', 'PinKey!' + secrets.token_urlsafe(24))
    monkeypatch.delenv('ADMIN_VIEWER_CODE', raising=False)
    monkeypatch.delenv('SBS_DEMO_MAIL', raising=False)

    for bad_key in ('short', 'changeme', 'sirius-demo-storage-key-2027', 'dev-secret-change-me'):
        monkeypatch.setenv('SBS_STORAGE_KEY', bad_key)
        with pytest.raises(RuntimeError, match='SBS_STORAGE_KEY'):
            m.validate_runtime_security()

    monkeypatch.setenv('SBS_STORAGE_KEY', 'GoodStorage!' + secrets.token_urlsafe(24))
    m.validate_runtime_security()


# ---------------------------------------------------------------------------
# P0-06: Blocked user loses direct chat read, attachment/file download & delete
# ---------------------------------------------------------------------------

def test_p0_06_blocked_user_denied_direct_chat_read_files_and_delete(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    alice, h_a, _ = create_user(client, admin_csrf, 'Alice Dm', 'adm@biotech.invalid', sent)
    bob, h_b, _ = create_user(client, admin_csrf, 'Bob Dm', 'bdm@biotech.invalid', sent)

    chat = client.post('/api/v1/chats', headers=h_a, json={'person_id': bob['id']}).json()
    cid = chat['id']
    img_id = client.post(f'/api/v1/chats/{cid}/attachments', headers=h_a, files={'file': ('a.png', make_png(), 'image/png')}).json()['attachment_id']
    file_id = client.post(f'/api/v1/chats/{cid}/files', headers=h_a, files={'file': ('ev.pdf', b'%PDF-1.7\n%%EOF', 'application/pdf')}).json()['attachment_id']
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h_a, json={'text': 'Alice msg', 'attachment_ids': [img_id, file_id]}).status_code == 201
    bob_msg = client.post(f'/api/v1/chats/{cid}/messages', headers=h_b, json={'text': 'Bob evidence'}).json()

    assert client.post(f"/api/v1/blocks/{bob['id']}", headers=h_a).status_code == 201

    assert client.get(f'/api/v1/chats/{cid}/messages', headers=h_b).status_code == 403
    assert client.get(f'/api/v1/chats/{cid}/attachments/{img_id}', headers=h_b).status_code == 403
    assert client.get(f'/api/v1/chats/{cid}/files/{file_id}', headers=h_b).status_code == 403
    assert client.delete(f"/api/v1/chats/{cid}/messages/{bob_msg['id']}", headers=h_b).status_code == 403
    with m.db() as c:
        assert c.execute('SELECT 1 FROM messages WHERE id=?', (bob_msg['id'],)).fetchone() is not None


# ---------------------------------------------------------------------------
# P0-07 & P1-02: SSE limits, no early leak, fail-closed presence, admin idle
# ---------------------------------------------------------------------------

def test_p0_07_and_p1_02_sse_limits_presence_and_admin_idle(client, prod_env, monkeypatch):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    u1, h1, _ = create_user(client, admin_csrf, 'Sse One', 'sse1@biotech.invalid', sent)
    u2, h2, _ = create_user(client, admin_csrf, 'Sse Two', 'sse2@biotech.invalid', sent)
    unonb, h_unonb, _ = create_user(client, admin_csrf, 'Sse Unonb', 'sseu@biotech.invalid', sent, onboard=False)

    # 1. Un-onboarded user blocked from /api/v1/events (403 onboarding_required).
    r_unonb = client.get('/api/v1/events', headers=h_unonb)
    assert r_unonb.status_code == 403 and r_unonb.json()['detail'] == 'onboarding_required'

    # 2. Per-user cap evicts oldest connection; global cap rejects overflow.
    monkeypatch.setenv('SBS_SSE_MAX_PER_USER', '2')
    monkeypatch.setenv('SBS_SSE_MAX_GLOBAL', '3')
    loop = asyncio.new_event_loop()
    try:
        q1, q2, q3, q4, q5 = [asyncio.Queue(maxsize=10) for _ in range(5)]
        e1 = (loop, q1, 'h1', time.time() + 300)
        e2 = (loop, q2, 'h2', time.time() + 300)
        e3 = (loop, q3, 'h3', time.time() + 300)
        e4 = (loop, q4, 'h4', time.time() + 300)
        e5 = (loop, q5, 'h5', time.time() + 300)

        assert m.sse_register(u1['id'], e1) is True
        assert m.sse_register(u1['id'], e2) is True
        # 3rd for u1 evicts oldest (e1 -> _SSE_CLOSE) and stays at 2.
        assert m.sse_register(u1['id'], e3) is True
        assert m._sse_counts[u1['id']] == 2
        assert loop.run_until_complete(asyncio.wait_for(q1.get(), timeout=1.0)) is m._SSE_CLOSE

        # 3rd global (for u2) succeeds; 4th global (for u2) hits global cap -> False.
        assert m.sse_register(u2['id'], e4) is True
        assert m.sse_register(u2['id'], e5) is False

        # 3. publish_presence fails closed on DB exception (sends ZERO events).
        while not q4.empty():
            q4.get_nowait()

        def broken_db():
            raise RuntimeError('sqlite locked')

        with monkeypatch.context() as mp:
            mp.setattr(m, 'db', broken_db)
            m.publish_presence(u1['id'], True)
        assert q4.empty()

        # 4. publish_all('content_updated', {'kind': 'participants'}) skips un-onboarded users.
        q_un = asyncio.Queue(maxsize=10)
        e_un = (loop, q_un, 'hun', time.time() + 300)
        with monkeypatch.context() as mp:
            mp.setenv('SBS_SSE_MAX_GLOBAL', '10')
            assert m.sse_register(unonb['id'], e_un) is True
            while not q_un.empty():
                q_un.get_nowait()
            m.publish_all('content_updated', {'kind': 'participants', 'id': u1['id'], 'action': 'update'})
            assert q_un.empty()
            m.sse_unregister(unonb['id'], e_un)
    finally:
        for uid, entry in ((u1['id'], e1), (u1['id'], e2), (u1['id'], e3), (u2['id'], e4), (u2['id'], e5)):
            m.sse_unregister(uid, entry)
        loop.close()

    # 5. Admin API token idle > 1800s fails _sse_session_valid and is deleted from tokens.
    admin_tok = client.post('/api/v1/auth/login', json={'code': prod_env['admin_code']}).json()['access_token']
    admin_hash = m.digest(admin_tok)
    assert m._sse_session_valid(admin_hash) is True
    with m.db() as c:
        c.execute('UPDATE tokens SET last_activity_at=? WHERE hash=?', (time.time() - 1810, admin_hash))
    assert m._sse_session_valid(admin_hash) is False
    with m.db() as c:
        assert c.execute('SELECT 1 FROM tokens WHERE hash=?', (admin_hash,)).fetchone() is None


# ---------------------------------------------------------------------------
# P0-12: Tail & cursor pagination for >100 messages (DM and group)
# ---------------------------------------------------------------------------

def test_p0_12_messages_tail_and_cursor_pagination_over_100(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Page One', 'pg1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Page Two', 'pg2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Page Three', 'pg3@biotech.invalid', sent)

    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    cid = chat['id']
    grp = client.post('/api/v1/groups', headers=h1, json={'title': 'Long Grp', 'member_ids': [p2['id'], p3['id']]}).json()
    gid = grp['id']

    # Insert 115 encrypted messages directly into both DM and group for speed.
    with m.db() as c:
        for i in range(1, 116):
            c.execute(
                'INSERT INTO messages(chat_id,sender_id,text,created_at) VALUES(?,?,?,?)',
                (cid, p1['id'], m.enc_message_body(f'dm-{i}'), f'2027-05-20T10:00:{i % 60:02d}+03:00'),
            )
            c.execute(
                "INSERT INTO group_messages(group_id,sender_id,text,created_at,attachments,kind) VALUES(?,?,?,?,'[]','message')",
                (gid, p1['id'], m.enc_message_body(f'grp-{i}'), f'2027-05-20T10:00:{i % 60:02d}+03:00'),
            )

    # Default limit=100&offset=0 returns latest 100 (#16..#115) in chronological ASC order.
    dm_tail = client.get(f'/api/v1/chats/{cid}/messages?limit=100&offset=0', headers=h2).json()
    assert len(dm_tail) == 100
    assert dm_tail[0]['text'] == 'dm-16' and dm_tail[-1]['text'] == 'dm-115'

    # before_id fetches older history (#1..#15) in chronological ASC order.
    dm_older = client.get(f"/api/v1/chats/{cid}/messages?limit=100&before_id={dm_tail[0]['id']}", headers=h2).json()
    assert len(dm_older) == 15
    assert dm_older[0]['text'] == 'dm-1' and dm_older[-1]['text'] == 'dm-15'

    # after_id fetches newer messages (#101..#115).
    id_100 = dm_tail[100 - 16]['id']
    dm_newer = client.get(f'/api/v1/chats/{cid}/messages?limit=50&after_id={id_100}', headers=h2).json()
    assert [x['text'] for x in dm_newer] == [f'dm-{i}' for i in range(101, 116)]

    # Group messages behave identically.
    grp_tail = client.get(f'/api/v1/groups/{gid}/messages?limit=100&offset=0', headers=h2).json()
    assert len(grp_tail) == 100
    assert grp_tail[0]['text'] == 'grp-16' and grp_tail[-1]['text'] == 'grp-115'
    grp_older = client.get(f"/api/v1/groups/{gid}/messages?limit=100&before_id={grp_tail[0]['id']}", headers=h2).json()
    assert len(grp_older) == 15 and grp_older[0]['text'] == 'grp-1'


# ---------------------------------------------------------------------------
# P0-13, P1-01, P1-03, P1-04, P1-05, P1-06, P1-07
# ---------------------------------------------------------------------------

def test_p0_13_login_returns_onboarding_status(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    u, h, code = create_user(client, admin_csrf, 'Flag User', 'flag@biotech.invalid', sent, onboard=False)
    assert client.post('/api/v1/auth/password', headers=h, json={'password': 'FlagStrongPass!27'}).status_code == 200

    r_code = client.post('/api/v1/auth/login', json={'code': code})
    assert r_code.status_code == 200
    prof = r_code.json()['profile']
    assert prof['email_verified'] is False and prof['profile_completed'] is False and 'consent_accepted_at' in prof

    r_pw = client.post('/api/v1/auth/password-login', json={'email': 'flag@biotech.invalid', 'password': 'FlagStrongPass!27'})
    assert r_pw.status_code == 200
    prof2 = r_pw.json()['profile']
    assert prof2['email_verified'] is False and prof2['profile_completed'] is False


def test_p1_01_admin_cookie_works_on_v1_admin_endpoints(client, prod_env):
    with TestClient(m.app) as vc:
        login_admin(vc, prod_env['viewer_code'])
        # No manual Cookie header needed: sbs_admin_api cookie is scoped to /api/v1/admin.
        assert vc.get('/api/v1/admin/audit-log').status_code == 200
        assert vc.get('/api/v1/admin/reports').status_code == 200


def test_p1_03_malformed_multipart_crypto_errors_and_enc_prefix_plaintext(client, prod_env, monkeypatch):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Err One', 'err1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Err Two', 'err2@biotech.invalid', sent)
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    cid = chat['id']

    # 1. Malformed multipart returns 400, not 500.
    bad_hdr = {**h1, 'Content-Type': 'multipart/form-data'}
    assert client.post('/api/v1/profile/avatar', headers=bad_hdr, content=b'garbage').status_code == 400
    assert client.post(f'/api/v1/chats/{cid}/attachments', headers=bad_hdr, content=b'garbage').status_code == 400
    assert client.post(f'/api/v1/chats/{cid}/files', headers=bad_hdr, content=b'garbage').status_code == 400

    # 2. Tampered AESGCM image/file on disk returns 404, not 500.
    img_id = client.post(f'/api/v1/chats/{cid}/attachments', headers=h1, files={'file': ('a.png', make_png(), 'image/png')}).json()['attachment_id']
    file_id = client.post(f'/api/v1/chats/{cid}/files', headers=h1, files={'file': ('a.txt', b'hello', 'text/plain')}).json()['attachment_id']
    assert client.post(f'/api/v1/chats/{cid}/messages', headers=h1, json={'text': 'hi', 'attachment_ids': [img_id, file_id]}).status_code == 201
    for path in (m.CHAT_IMAGE_DIR / (img_id + '.jpg'), m.CHAT_FILE_DIR / file_id):
        raw = bytearray(path.read_bytes())
        raw[-1] ^= 0xFF
        path.write_bytes(bytes(raw))
    assert client.get(f'/api/v1/chats/{cid}/attachments/{img_id}', headers=h2).status_code == 404
    assert client.get(f'/api/v1/chats/{cid}/files/{file_id}', headers=h2).status_code == 404

    # 3. Corrupt Fernet access_code_cipher returns 409, not 500.
    with m.db() as c:
        c.execute("UPDATE people SET access_code_cipher='not-a-valid-fernet-token' WHERE id=?", (p1['id'],))
    assert client.post(f"/admin/api/participants/{p1['id']}/code/view", headers=admin_csrf, json={}).status_code == 409
    assert client.post(f"/admin/api/participants/{p1['id']}/invitation", headers=admin_csrf, json={}).status_code == 409

    # 4. SBS_ENCRYPT_MESSAGES=0 preserves literal 'enc:v1:' message bodies without data loss.
    monkeypatch.setenv('SBS_ENCRYPT_MESSAGES', '0')
    literal = 'enc:v1:literal-user-text'
    sent_msg = client.post(f'/api/v1/chats/{cid}/messages', headers=h1, json={'text': literal})
    assert sent_msg.status_code == 201 and sent_msg.json()['text'] == literal
    listed = client.get(f'/api/v1/chats/{cid}/messages', headers=h2).json()
    assert listed[-1]['text'] == literal


def test_p1_04_account_deletion_scrubs_outbox_lockouts_and_pending_files(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    email = 'pii.scrub@biotech.invalid'
    u1, h1, _ = create_user(client, admin_csrf, 'Pii User', email, sent)
    u2, h2, _ = create_user(client, admin_csrf, 'Pii Peer', 'pii.peer@biotech.invalid', sent)
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': u2['id']}).json()
    cid = chat['id']

    # Create pending unsent image & file, outbox row, lockout, otp log, recovery request.
    p_img = client.post(f'/api/v1/chats/{cid}/attachments', headers=h1, files={'file': ('p.png', make_png(), 'image/png')}).json()['attachment_id']
    p_file = client.post(f'/api/v1/chats/{cid}/files', headers=h1, files={'file': ('p.txt', b'pending', 'text/plain')}).json()['attachment_id']
    assert client.post(f"/admin/api/participants/{u1['id']}/invitation", headers=admin_csrf, json={}).status_code == 202
    assert client.post('/api/v1/auth/recovery', json={'surname': 'User', 'contact': email}).status_code == 202
    m.record_account_failure('pw:' + email)
    m.record_otp_sent(email, 'login')

    assert (m.CHAT_IMAGE_DIR / (p_img + '.jpg')).is_file()
    assert (m.CHAT_FILE_DIR / p_file).is_file()

    assert client.delete(f"/admin/api/participants/{u1['id']}", headers=admin_csrf).status_code == 200

    assert not (m.CHAT_IMAGE_DIR / (p_img + '.jpg')).exists()
    assert not (m.CHAT_FILE_DIR / p_file).exists()
    with m.db() as c:
        outbox = c.execute('SELECT status, recipient, payload FROM mail_outbox WHERE person_id=?', (u1['id'],)).fetchall()
        assert outbox and all(r['recipient'] == '' and r['payload'] == '' and r['status'] == 'cancelled' for r in outbox)
        assert c.execute('SELECT COUNT(*) FROM auth_lockouts WHERE key=?', ('pw:' + email,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM otp_send_log WHERE lower(email)=?', (email,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM recovery_requests WHERE lower(contact)=?', (email,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM chat_images WHERE id=?', (p_img,)).fetchone()[0] == 0
        assert c.execute('SELECT COUNT(*) FROM chat_files WHERE id=?', (p_file,)).fetchone()[0] == 0


def test_p1_05_auth_search_and_reset_no_pii_or_existence_oracle(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    create_user(client, admin_csrf, 'Secret Ivanov', 'ivanov@secretcorp.invalid', sent)

    # 1. /auth/search-email reveals no name, no email domain, and returns identical shape for unknown email.
    r_ex = client.post('/api/v1/auth/search-email', json={'email': 'ivanov@secretcorp.invalid'})
    r_no = client.post('/api/v1/auth/search-email', json={'email': 'nobody@unknowncorp.invalid'})
    assert r_ex.status_code == 200 and r_no.status_code == 200
    item_ex, item_no = r_ex.json()['items'][0], r_no.json()['items'][0]
    assert item_ex['name'] == '' and item_no['name'] == ''
    assert item_ex['contact'] == '***@***' and item_no['contact'] == '***@***'
    assert 'Secret' not in r_ex.text and 'secretcorp' not in r_ex.text

    # Decoy send-pin returns uniform 200 without sending SMTP; verify-pin fails 401.
    before_pins = len(sent['pin'])
    r_decoy_send = client.post('/api/v1/auth/send-pin', json={'selection_id': item_no['selection_id']})
    assert r_decoy_send.status_code == 200 and r_decoy_send.json()['contact'] == '***@***'
    assert len(sent['pin']) == before_pins
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': r_decoy_send.json()['challenge_id'], 'code': '123456'}).status_code == 401

    # 2. /auth/search (surname-only) discloses nothing.
    r_sur = client.post('/api/v1/auth/search', json={'last_name': 'Ivanov'})
    assert r_sur.status_code == 200 and r_sur.json() == {'items': []}

    # 3. /auth/password-reset/request returns uniform 200 for unknown email (no 404 oracle, no domain leak).
    r_rst_no = client.post('/api/v1/auth/password-reset/request', json={'email': 'ghost@hidden.invalid'})
    assert r_rst_no.status_code == 200 and r_rst_no.json() == {'status': 'success', 'contact': '***@***'}


def test_p1_06_avatar_orphan_cleanup_and_p1_07_meeting_interval_end(client, prod_env):
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Clean One', 'cl1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Clean Two', 'cl2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Clean Three', 'cl3@biotech.invalid', sent)

    # P1-06: Replacing profile avatar removes old file; deleting group removes group avatar; admin clearing avatar removes old file.
    av1 = client.post('/api/v1/profile/avatar', headers=h1, files={'file': ('1.png', make_png('red'), 'image/png')}).json()['avatar_url']
    f1 = m.AVATAR_DIR / av1.rsplit('/', 1)[1]
    assert f1.is_file()
    av2 = client.post('/api/v1/profile/avatar', headers=h1, files={'file': ('2.png', make_png('blue'), 'image/png')}).json()['avatar_url']
    f2 = m.AVATAR_DIR / av2.rsplit('/', 1)[1]
    assert not f1.exists() and f2.is_file()

    assert client.patch(f"/admin/api/participants/{p1['id']}", headers=admin_csrf, json={'avatar_url': ''}).status_code == 200
    assert not f2.exists()

    grp = client.post('/api/v1/groups', headers=h2, json={'title': 'AvGrp', 'member_ids': [p1['id'], p3['id']]}).json()
    gav = client.post(f"/api/v1/groups/{grp['id']}/avatar", headers=h2, files={'file': ('g.png', make_png('green'), 'image/png')}).json()['avatar_url']
    gf = m.AVATAR_DIR / gav.rsplit('/', 1)[1]
    assert gf.is_file()
    assert client.delete(f"/api/v1/groups/{grp['id']}", headers=h2).status_code == 200
    assert not gf.exists()

    # P1-07: Availability window 10:00..11:00 allows 10:30..11:00 but rejects 11:00..11:30.
    assert client.put('/api/v1/meeting-availability', headers=h3, json={
        'items': [{'start': '2027-05-20T10:00:00+03:00', 'end': '2027-05-20T11:00:00+03:00'}],
    }).status_code == 200
    assert client.post('/api/v1/meetings', headers=h2, json={
        'person_id': p3['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Past end boundary',
    }).status_code == 409
    assert client.post('/api/v1/meetings', headers=h2, json={
        'person_id': p3['id'], 'starts_at': '2027-05-20T10:30:00+03:00',
        'location': 'Партнёринг', 'title': 'Fits inside window',
    }).status_code == 201
