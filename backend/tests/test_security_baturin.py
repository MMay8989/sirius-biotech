"""Automated security regression suite for the Baturin Audit (BT-I-001..BT-I-013)
plus Security Matrix #5 (PBKDF2 600k + whitespace preservation), #9 (30-min MSK
meeting slots, summit date bounds, availability, server table allocation, expiry),
and #17 (magic-byte file validation, forced attachment download, size limits).

NOTE: backend/tests/conftest.py ensures this file ALWAYS executes with SBS_TESTING
unset and SBS_ENV=production so every assertion verifies strict production defaults.
"""
from __future__ import annotations

import asyncio
import hashlib
import importlib.util
import os
import secrets
import sqlite3
import stat
import subprocess
import sys
import time
from datetime import datetime, timedelta, timezone
from io import BytesIO
from pathlib import Path

import pytest
from cryptography.exceptions import InvalidTag
from fastapi.testclient import TestClient
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
BACKEND_DIR = REPO_ROOT / 'backend'
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

import mail_service as mail_mod

_spec = importlib.util.spec_from_file_location('sbs_security_baturin_main', BACKEND_DIR / 'main.py')
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)


# ---------------------------------------------------------------------------
# Fixtures & Helpers
# ---------------------------------------------------------------------------

def make_png(color: str = 'teal', size: tuple[int, int] = (64, 64)) -> bytes:
    buf = BytesIO()
    Image.new('RGB', size, color).save(buf, format='PNG')
    return buf.getvalue()


def make_jpeg(color: str = 'navy', size: tuple[int, int] = (64, 64)) -> bytes:
    buf = BytesIO()
    Image.new('RGB', size, color).save(buf, format='JPEG')
    return buf.getvalue()


@pytest.fixture
def prod_env(tmp_path, monkeypatch):
    """Configure an isolated strict-production environment."""
    assert 'SBS_TESTING' not in os.environ, 'test_security_baturin.py must run without SBS_TESTING'
    assert os.environ.get('SBS_ENV') == 'production'

    admin_code = 'Adm!' + secrets.token_urlsafe(24)
    viewer_code = 'Vwr!' + secrets.token_urlsafe(24)
    pin_secret = 'Pin!' + secrets.token_urlsafe(24)
    storage_key = 'Sto!' + secrets.token_urlsafe(24)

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
    monkeypatch.delenv('SBS_FORUM_START', raising=False)
    monkeypatch.delenv('SBS_FORUM_END', raising=False)
    monkeypatch.delenv('SBS_ENCRYPT_MESSAGES', raising=False)

    db_path = tmp_path / 'prod_audit.sqlite3'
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
    device_id: str = '',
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
        },
    )
    assert created.status_code == 201, created.text
    payload = created.json()
    code = payload['code']
    profile = payload['profile']

    login_headers = {'X-Device-Id': device_id, 'X-Device-Name': device_id or 'TestDevice'} if device_id else {}
    if onboard and role == 'attendee':
        # Verify email through real SMTP OTP flow (never demo_code) to satisfy BT-I-012.
        search = c.post('/api/v1/auth/search-email', json={'email': email})
        assert search.status_code == 200 and search.json()['items'], search.text
        sel_id = search.json()['items'][0]['selection_id']
        before = len(sent_mail['pin'])
        send = c.post('/api/v1/auth/send-pin', json={'selection_id': sel_id})
        assert send.status_code == 200, send.text
        assert 'demo_code' not in send.json()
        assert len(sent_mail['pin']) == before + 1
        otp = sent_mail['pin'][-1][1]
        verify = c.post(
            '/api/v1/auth/verify-pin',
            json={'challenge_id': send.json()['challenge_id'], 'code': otp},
            headers=login_headers,
        )
        assert verify.status_code == 200, verify.text
        auth_headers = {'Authorization': 'Bearer ' + verify.json()['access_token']}
        done = c.post(
            '/api/v1/me/complete-onboarding',
            headers=auth_headers,
            json={'name': name, 'company': company, 'consent': True},
        )
        assert done.status_code == 200, done.text
        return profile, auth_headers, code

    login = c.post('/api/v1/auth/login', json={'code': code}, headers=login_headers)
    assert login.status_code == 200, login.text
    return profile, {'Authorization': 'Bearer ' + login.json()['access_token']}, code


# ---------------------------------------------------------------------------
# BT-I-001: Fail-Closed Startup Secrets & Demo Mail Protection
# ---------------------------------------------------------------------------

def test_bt_i_001_startup_fails_closed_on_weak_or_demo_secrets(tmp_path, monkeypatch):
    """Startup guard must reject missing, short, or published demo secrets and SBS_DEMO_MAIL=1 in production."""
    strong = 'Prod!' + secrets.token_urlsafe(24)

    bad_cases = [
        ({'ADMIN_CODE': ''}, 'ADMIN_CODE'),
        ({'ADMIN_CODE': 'short-15-chars!'}, 'ADMIN_CODE'),
        ({'ADMIN_CODE': 'sirius-demo-admin-2027-local'}, 'demo'),
        ({'ADMIN_CODE': 'changeme-production-value-99'}, 'demo'),
        ({'ADMIN_CODE': strong, 'PIN_LOOKUP_SECRET': 'too-short'}, 'PIN_LOOKUP_SECRET'),
        ({'ADMIN_CODE': strong, 'PIN_LOOKUP_SECRET': 'sirius-demo-pin-secret-2027-local'}, 'demo'),
        ({'ADMIN_CODE': strong, 'ADMIN_VIEWER_CODE': 'short-viewer'}, 'ADMIN_VIEWER_CODE'),
        ({'ADMIN_CODE': strong, 'ADMIN_VIEWER_CODE': 'my-demo-secret-viewer-2027'}, 'demo'),
        ({'ADMIN_CODE': strong, 'SBS_DEMO_MAIL': '1'}, 'SBS_DEMO_MAIL'),
    ]
    for idx, (overrides, expected_match) in enumerate(bad_cases):
        monkeypatch.delenv('SBS_TESTING', raising=False)
        monkeypatch.setenv('SBS_ENV', 'production')
        monkeypatch.delenv('ADMIN_CODE', raising=False)
        monkeypatch.delenv('PIN_LOOKUP_SECRET', raising=False)
        monkeypatch.delenv('ADMIN_VIEWER_CODE', raising=False)
        monkeypatch.delenv('SBS_DEMO_MAIL', raising=False)
        for k, v in overrides.items():
            monkeypatch.setenv(k, v)
        db_file = tmp_path / f'fail_{idx}.sqlite3'
        monkeypatch.setattr(m, 'DB', str(db_file))
        with pytest.raises(RuntimeError, match=expected_match):
            m.init_db()
        assert not db_file.exists(), f'DB should not be created on failed startup guard: {overrides}'

    # mail_service.cipher() also refuses published demo secrets in production.
    monkeypatch.setenv('PIN_LOOKUP_SECRET', 'sirius-demo-pin-secret-2027-local')
    with pytest.raises(RuntimeError, match='demo'):
        mail_mod.cipher()


def test_bt_i_001_demo_mail_never_leaks_otp_in_production(client, prod_env, monkeypatch):
    """Even if SBS_DEMO_MAIL=1 is set at runtime in production, demo_code is NEVER emitted."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    _, auth_h, _ = create_user(client, admin_csrf, 'Elena Smirnova', 'elena@biotech.invalid', sent, onboard=True)

    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    assert m.demo_mail_allowed() is False

    # With SMTP unconfigured, OTP endpoints fail closed with 503 instead of falling back to demo_code.
    monkeypatch.delenv('SBS_SMTP_HOST', raising=False)
    assert client.post('/api/v1/auth/password-reset/request', json={'email': 'elena@biotech.invalid'}).status_code == 503
    assert client.post('/api/v1/me/password/request-code', headers=auth_h).status_code == 503
    assert client.post('/api/v1/me/delete-request', headers=auth_h).status_code == 503

    # With SMTP configured, OTPs go strictly to SMTP and HTTP responses never contain demo_code.
    monkeypatch.setenv('SBS_SMTP_HOST', 'smtp.example.invalid')
    r_reset = client.post('/api/v1/auth/password-reset/request', json={'email': 'elena@biotech.invalid'})
    assert r_reset.status_code == 200 and 'demo_code' not in r_reset.json()
    r_change = client.post('/api/v1/me/password/request-code', headers=auth_h)
    assert r_change.status_code == 200 and 'demo_code' not in r_change.json()
    r_del = client.post('/api/v1/me/delete-request', headers=auth_h)
    assert r_del.status_code == 200 and 'demo_code' not in r_del.json()


# ---------------------------------------------------------------------------
# BT-I-002: Attendee Directory & Avatar Authentication / Privacy
# ---------------------------------------------------------------------------

def test_bt_i_002_public_bootstrap_and_people_require_auth(client, prod_env):
    """Guest/public bootstrap must NEVER expose attendee directory; /people and /bootstrap require auth."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    alice, _, _ = create_user(client, admin_csrf, 'Alice Secret', 'alice.dir@biotech.invalid', sent, onboard=True)

    for path in ('/api/v1/public/bootstrap', '/api/v1/guest/bootstrap'):
        resp = client.get(path)
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body['people'] == []
        assert 'Alice Secret' not in resp.text
        assert 'alice.dir@biotech.invalid' not in resp.text

    assert client.get('/api/v1/bootstrap').status_code == 401
    assert client.get('/api/v1/people').status_code == 401
    assert client.get(f"/api/v1/people/{alice['id']}").status_code == 401


def test_bt_i_002_avatars_require_auth_and_allow_attendees_and_organizers(client, prod_env):
    """/media/avatars/* requires auth, allows attendees + organizers/admins, enforces privacy & no-store headers."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    alice, h_alice, _ = create_user(client, admin_csrf, 'Alice Avatar', 'alice.av@biotech.invalid', sent, onboard=True)
    bob, h_bob, _ = create_user(client, admin_csrf, 'Bob Avatar', 'bob.av@biotech.invalid', sent, onboard=True)
    _, h_org, org_code = create_user(client, admin_csrf, 'Olga Organizer', 'org.av@biotech.invalid', sent, role='organizer', onboard=False)

    up = client.post('/api/v1/profile/avatar', headers=h_alice, files={'file': ('a.png', make_png(), 'image/png')})
    assert up.status_code == 200, up.text
    avatar_url = up.json()['avatar_url']
    avatar_name = avatar_url.rsplit('/', 1)[1]

    # 1. Unauthenticated request ALWAYS returns 401 (even on symlink or missing path).
    assert client.get(avatar_url).status_code == 401
    outside = prod_env['tmp_path'] / 'outside.png'
    outside.write_bytes(make_png())
    symlink = m.AVATAR_DIR / ('c' * 64 + '.png')
    symlink.symlink_to(outside)
    assert client.get('/media/avatars/' + symlink.name).status_code == 401

    # 2. Valid authenticated attendees get 200 with strict private headers; symlinks/traversal get 404.
    for hdrs in (h_alice, h_bob):
        res = client.get(avatar_url, headers=hdrs)
        assert res.status_code == 200
        assert res.headers['cache-control'] == 'private, no-store'
        assert res.headers['x-content-type-options'] == 'nosniff'
        assert "default-src 'none'" in res.headers['content-security-policy']
        assert client.get('/media/avatars/' + symlink.name, headers=hdrs).status_code == 404
        assert client.get('/media/avatars/%2e%2e%2foutside.png', headers=hdrs).status_code == 404

    # 3. Blocking hides Alice's avatar from Bob (404), while organizers & admins still access it (200).
    assert client.post(f"/api/v1/blocks/{alice['id']}", headers=h_bob).status_code == 201
    assert client.get(avatar_url, headers=h_bob).status_code == 404
    assert client.get(avatar_url, headers=h_alice).status_code == 200

    # 4. Deactivating Alice hides avatar from other attendees, while admin/organizer Bearer + cookie succeed.
    assert client.patch(f"/admin/api/participants/{alice['id']}", headers=admin_csrf, json={'active': False}).status_code == 200
    assert client.get(avatar_url, headers=h_bob).status_code == 404

    admin_bearer = {'Authorization': 'Bearer ' + client.post('/api/v1/auth/login', json={'code': prod_env['admin_code']}).json()['access_token']}
    admin_cookie = client.cookies.get(m.COOKIE)
    assert admin_cookie
    assert client.get(avatar_url, headers=admin_bearer).status_code == 200
    assert client.get(avatar_url, headers=h_org).status_code == 200
    assert client.get(avatar_url, headers={'Cookie': f'{m.COOKIE}={admin_cookie}'}).status_code == 200
    assert client.get(f'/admin/api/avatars/{avatar_name}').status_code == 200

    # Organizer web cookie also works on /media/avatars/* and /admin/api/avatars/*.
    with TestClient(m.app) as org_web:
        org_login = org_web.post('/admin/login', json={'code': org_code})
        assert org_login.status_code == 200
        org_cookie = org_web.cookies.get(m.COOKIE)
        assert org_web.get(avatar_url, headers={'Cookie': f'{m.COOKIE}={org_cookie}'}).status_code == 200
        assert org_web.get(f'/admin/api/avatars/{avatar_name}').status_code == 200
        assert org_web.get('/media/avatars/' + symlink.name, headers={'Cookie': f'{m.COOKIE}={org_cookie}'}).status_code == 404


# ---------------------------------------------------------------------------
# BT-I-003: Group Chat Membership-Interval Isolation
# ---------------------------------------------------------------------------

def test_bt_i_003_group_membership_intervals_isolate_prejoin_postleave_and_gap(client, prod_env):
    """Pre-join, post-leave, and absence-gap messages/attachments must NEVER leak across intervals."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    owner, h_owner, _ = create_user(client, admin_csrf, 'Owner One', 'owner.g@biotech.invalid', sent)
    m1, h_m1, _ = create_user(client, admin_csrf, 'Member One', 'm1.g@biotech.invalid', sent)
    m2, h_m2, _ = create_user(client, admin_csrf, 'Member Two', 'm2.g@biotech.invalid', sent)
    late, h_late, _ = create_user(client, admin_csrf, 'Late Comer', 'late.g@biotech.invalid', sent)

    grp = client.post('/api/v1/groups', headers=h_owner, json={
        'title': 'Confidential R&D', 'member_ids': [m1['id'], m2['id']],
    })
    assert grp.status_code == 201, grp.text
    gid = grp.json()['id']
    base = f'/api/v1/chats/{gid}'

    # Pre-join message + file + image sent BEFORE Late Comer joins.
    f_pre = client.post(base + '/files', headers=h_owner, files={'file': ('pre.txt', b'PRE_JOIN_SECRET', 'text/plain')}).json()['attachment_id']
    i_pre = client.post(base + '/attachments', headers=h_owner, files={'file': ('pre.png', make_png(), 'image/png')}).json()['attachment_id']
    msg_pre = client.post(base + '/messages', headers=h_owner, json={'text': 'PRE_JOIN_MSG', 'attachment_ids': [f_pre, i_pre]}).json()

    # Add Late Comer -> interval 1 starts strictly after msg_pre.
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_owner, json={'person_ids': [late['id']]}).status_code == 200
    late_msgs = client.get(f'/api/v1/groups/{gid}/messages', headers=h_late).json()
    assert all(msg['id'] != msg_pre['id'] and 'PRE_JOIN_MSG' not in msg['text'] for msg in late_msgs)
    assert client.get(f'{base}/files/{f_pre}', headers=h_late).status_code == 403
    assert client.get(f'{base}/attachments/{i_pre}', headers=h_late).status_code == 403
    assert client.post(base + '/messages', headers=h_late, json={'text': 'sneaky reply', 'reply_to_id': msg_pre['id']}).status_code == 422
    assert client.put(base + '/state', headers=h_late, json={'last_read': msg_pre['id']}).status_code == 422
    assert client.post('/api/v1/reports', headers=h_late, json={'target_type': 'message', 'target_id': str(msg_pre['id']), 'reason': 'probe'}).status_code == 404

    # In-interval message + file sent WHILE Late Comer is a member.
    f_in = client.post(base + '/files', headers=h_owner, files={'file': ('in.txt', b'IN_INTERVAL_DATA', 'text/plain')}).json()['attachment_id']
    msg_in = client.post(base + '/messages', headers=h_owner, json={'text': 'IN_INTERVAL_MSG', 'attachment_ids': [f_in]}).json()
    assert any(msg['id'] == msg_in['id'] for msg in client.get(base + '/messages', headers=h_late).json())
    assert client.get(f'{base}/files/{f_in}', headers=h_late).content == b'IN_INTERVAL_DATA'

    # Remove Late Comer -> interval 1 closed; owner sends gap message + file.
    assert client.delete(f"/api/v1/groups/{gid}/members/{late['id']}", headers=h_owner).status_code == 200
    f_gap = client.post(base + '/files', headers=h_owner, files={'file': ('gap.txt', b'GAP_SECRET', 'text/plain')}).json()['attachment_id']
    msg_gap = client.post(base + '/messages', headers=h_owner, json={'text': 'GAP_SECRET_MSG', 'attachment_ids': [f_gap]}).json()

    # Former member gets read-only archived access ONLY to interval 1, zero post-leave leakage, and cannot post/upload.
    chats_list = client.get('/api/v1/chats', headers=h_late).json()
    archived = next(c for c in chats_list if c['id'] == gid)
    assert archived['read_only'] is True
    assert 'GAP_SECRET_MSG' not in archived['last_message']
    former_msgs = client.get(base + '/messages', headers=h_late).json()
    former_ids = {msg['id'] for msg in former_msgs}
    assert msg_in['id'] in former_ids
    assert msg_pre['id'] not in former_ids and msg_gap['id'] not in former_ids
    assert client.get(f'{base}/files/{f_in}', headers=h_late).status_code == 200
    assert client.get(f'{base}/files/{f_gap}', headers=h_late).status_code == 403
    assert client.get(f'{base}/files/{f_pre}', headers=h_late).status_code == 403
    assert client.post(base + '/messages', headers=h_late, json={'text': 'cannot post'}).status_code == 403
    assert client.post(base + '/files', headers=h_late, files={'file': ('x.txt', b'no', 'text/plain')}).status_code == 403
    assert client.post(base + '/typing', headers=h_late, json={'typing': True}).status_code == 403

    # Re-add Late Comer -> interval 2 opens strictly after msg_gap; owner sends msg_rejoin + file.
    assert client.post(f'/api/v1/groups/{gid}/members', headers=h_owner, json={'person_ids': [late['id']]}).status_code == 200
    f_rejoin = client.post(base + '/files', headers=h_owner, files={'file': ('rejoin.txt', b'REJOIN_DATA', 'text/plain')}).json()['attachment_id']
    msg_rejoin = client.post(base + '/messages', headers=h_owner, json={'text': 'REJOIN_MSG', 'attachment_ids': [f_rejoin]}).json()

    rejoined_ids = {msg['id'] for msg in client.get(base + '/messages', headers=h_late).json()}
    assert msg_in['id'] in rejoined_ids and msg_rejoin['id'] in rejoined_ids
    assert msg_pre['id'] not in rejoined_ids and msg_gap['id'] not in rejoined_ids
    assert client.get(f'{base}/files/{f_in}', headers=h_late).status_code == 200
    assert client.get(f'{base}/files/{f_rejoin}', headers=h_late).status_code == 200
    assert client.get(f'{base}/files/{f_pre}', headers=h_late).status_code == 403
    assert client.get(f'{base}/files/{f_gap}', headers=h_late).status_code == 403


# ---------------------------------------------------------------------------
# BT-I-004: Password Change Re-Authentication, OTP Purpose Separation & RBAC
# ---------------------------------------------------------------------------

def test_bt_i_004_password_change_requires_reauth_and_purpose_isolation(client, prod_env):
    """Changing an existing password requires valid current_password, revokes other sessions,
    and OTP codes are domain-separated between 'reset' and 'change' purposes; RBAC prevents escalation."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    user, h_dev1, code = create_user(client, admin_csrf, 'Auth User', 'auth.u@biotech.invalid', sent, device_id='dev-1')
    login2 = client.post('/api/v1/auth/login', json={'code': code}, headers={'X-Device-Id': 'dev-2', 'X-Device-Name': 'Device 2'})
    assert login2.status_code == 200
    h_dev2 = {'Authorization': 'Bearer ' + login2.json()['access_token']}

    # Initial password set enforces min 12 chars.
    assert client.post('/api/v1/auth/password', headers=h_dev1, json={'password': 'short-11chr'}).status_code == 422
    assert client.post('/api/v1/auth/password', headers=h_dev1, json={'password': 'InitialStrongPass!27'}).status_code == 200
    # Setting password already revoked other sessions -> re-login dev2.
    assert client.get('/api/v1/me', headers=h_dev2).status_code == 401
    h_dev2 = {'Authorization': 'Bearer ' + client.post('/api/v1/auth/login', json={'code': code}, headers={'X-Device-Id': 'dev-2'}).json()['access_token']}

    # Overwriting existing password without current_password OR with wrong current_password MUST fail 403.
    assert client.post('/api/v1/auth/password', headers=h_dev1, json={'password': 'HijackedPass!2027'}).status_code == 403
    assert client.post('/api/v1/auth/password', headers=h_dev1, json={
        'password': 'HijackedPass!2027', 'current_password': 'WrongCurrentPass!27',
    }).status_code == 403

    # With valid current_password -> succeeds 200 and revokes Device 2 while preserving Device 1.
    ok = client.post('/api/v1/auth/password', headers=h_dev1, json={
        'password': 'RotatedStrongPass!27', 'current_password': 'InitialStrongPass!27',
    })
    assert ok.status_code == 200
    assert client.get('/api/v1/me', headers=h_dev1).status_code == 200
    assert client.get('/api/v1/me', headers=h_dev2).status_code == 401

    # OTP purpose separation: a 'reset' code cannot be replayed on /me/password/change.
    assert client.post('/api/v1/auth/password-reset/request', json={'email': 'auth.u@biotech.invalid'}).status_code == 200
    reset_code = sent['reset'][-1][1]
    assert client.post('/api/v1/me/password/change', headers=h_dev1, json={
        'code': reset_code, 'password': 'WrongPurposePass!27',
    }).status_code == 401

    # And a 'change' code cannot be replayed on /auth/password-reset/confirm.
    assert client.post('/api/v1/me/password/request-code', headers=h_dev1).status_code == 200
    change_code = sent['reset'][-1][1]
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'auth.u@biotech.invalid', 'code': change_code, 'password': 'WrongPurposePass!27',
    }).status_code == 401

    # Privilege isolation: viewer cannot obtain API Bearer token; attendee cannot escalate role; organizer cannot promote organizer or touch admin.
    assert client.post('/api/v1/auth/login', json={'code': prod_env['viewer_code']}).status_code == 403
    assert client.patch('/api/v1/profile', headers=h_dev1, json={'role': 'admin'}).status_code == 422
    _, _, org_code = create_user(client, admin_csrf, 'Org User', 'org.rbac@biotech.invalid', sent, role='organizer', onboard=False)
    with TestClient(m.app) as org_c:
        org_csrf = login_admin(org_c, org_code)
        assert org_c.post('/admin/api/participants', headers=org_csrf, json={'name': 'Escalate', 'role': 'organizer'}).status_code == 403
        assert org_c.post('/admin/api/participants/admin/code', headers=org_csrf, json={}).status_code == 403
        assert org_c.delete('/admin/api/participants/admin', headers=org_csrf).status_code == 403


# ---------------------------------------------------------------------------
# BT-I-005: Brute-Force Lockout, OTP Cooldown/Quota & Prior-OTP Invalidation
# ---------------------------------------------------------------------------

def test_bt_i_005_persistent_password_lockout_and_otp_throttling(client, prod_env):
    """Verify persistent 5-failure account lockout, 60s OTP resend cooldown, 5/hr quota,
    atomic prior login OTP invalidation, and non-rollback 5-attempt OTP verification cap."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    email = 'lockout@biotech.invalid'
    _, h_user, _ = create_user(client, admin_csrf, 'Lock Target', email, sent, onboard=True)
    assert client.post('/api/v1/auth/password', headers=h_user, json={'password': 'CorrectHorse!2027'}).status_code == 200

    # 1. Persistent per-account lockout after 5 wrong password attempts (even with spoofed X-Forwarded-For).
    for i in range(5):
        r = client.post(
            '/api/v1/auth/password-login',
            headers={'X-Forwarded-For': f'198.51.100.{i + 1}'},
            json={'email': email, 'password': f'wrong-attempt-{i}'},
        )
        assert r.status_code == 401
    locked = client.post(
        '/api/v1/auth/password-login',
        headers={'X-Forwarded-For': '203.0.113.99'},
        json={'email': email, 'password': 'CorrectHorse!2027'},
    )
    assert locked.status_code == 429
    assert 'Retry-After' in locked.headers and int(locked.headers['Retry-After']) >= 1

    # 2. Login OTP 60s resend cooldown + atomic invalidation of prior unused OTP.
    # Clear cooldown from onboarding helper first.
    with m.db() as c:
        c.execute('DELETE FROM otp_send_log WHERE email=?', (email,))
        c.execute("DELETE FROM rate_limits WHERE key LIKE 'pin-%' OR key LIKE 'send-pin%'")

    sel1 = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    r1 = client.post('/api/v1/auth/send-pin', json={'selection_id': sel1})
    assert r1.status_code == 200, r1.text
    ch1, otp1 = r1.json()['challenge_id'], sent['pin'][-1][1]

    # Immediate second request hits 60-second cooldown -> 429 + Retry-After.
    sel_cool = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    r_cool = client.post('/api/v1/auth/send-pin', json={'selection_id': sel_cool})
    assert r_cool.status_code == 429 and 'Retry-After' in r_cool.headers

    # Shift otp_send_log past 60s cooldown, send OTP #2 -> OTP #1 is atomically invalidated (consumed=1)!
    with m.db() as c:
        c.execute('UPDATE otp_send_log SET sent_at = sent_at - 120 WHERE email=?', (email,))
    sel2 = client.post('/api/v1/auth/search-email', json={'email': email}).json()['items'][0]['selection_id']
    r2 = client.post('/api/v1/auth/send-pin', json={'selection_id': sel2})
    assert r2.status_code == 200, r2.text
    ch2, otp2 = r2.json()['challenge_id'], sent['pin'][-1][1]

    # Prior unused OTP #1 MUST fail 401 now.
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': ch1, 'code': otp1}).status_code == 401
    # 5 wrong attempts on OTP #2 exhaust the challenge (attempts are persisted, not rolled back).
    wrong_otp = '000000' if otp2 != '000000' else '111111'
    for _ in range(5):
        assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': ch2, 'code': wrong_otp}).status_code == 401
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': ch2, 'code': otp2}).status_code == 401

    # 3. Hourly quota (5 sends per normalized email per hour) on password-reset/request.
    quota_email = 'quota@biotech.invalid'
    create_user(client, admin_csrf, 'Quota User', quota_email, sent, onboard=False)
    with m.db() as c:
        c.execute('DELETE FROM otp_send_log WHERE email=?', (quota_email,))
    for i in range(5):
        resp = client.post('/api/v1/auth/password-reset/request', json={'email': quota_email})
        assert resp.status_code == 200, f'send {i + 1} failed: {resp.text}'
        # Advance sent_at past 60s cooldown (still well within 3600s hourly window).
        with m.db() as c:
            c.execute('UPDATE otp_send_log SET sent_at = sent_at - 120 WHERE email=?', (quota_email,))
    r_sixth = client.post('/api/v1/auth/password-reset/request', json={'email': quota_email})
    assert r_sixth.status_code == 429 and 'Retry-After' in r_sixth.headers


# ---------------------------------------------------------------------------
# BT-I-006: Transport Security, Origin Checks & Android URL-Bound Sessions
# ---------------------------------------------------------------------------

def test_bt_i_006_transport_security_origin_and_android_url_binding(client, prod_env):
    """Verify cross-origin admin login denial, spoofed XFF resistance, Android HTTPS-only
    network security configs, URL-bound session isolation, and Nginx TLS/Origin rules."""
    # Backend runtime: cross-origin admin login denied & X-Forwarded-For cannot bypass rate_limit.
    evil = client.post('/admin/login', headers={'Origin': 'https://evil.invalid'}, json={'code': prod_env['admin_code']})
    assert evil.status_code == 403

    for i in range(10):
        assert client.post('/api/v1/auth/login', headers={'X-Forwarded-For': f'10.0.0.{i}'}, json={'code': '000000'}).status_code == 401
    assert client.post('/api/v1/auth/login', headers={'X-Forwarded-For': '10.9.9.9'}, json={'code': '000000'}).status_code == 429

    # Android manifests & network_security_config.xml: HTTPS-only globally; debug cleartext strictly loopback.
    main_manifest = (REPO_ROOT / 'composeApp/src/androidMain/AndroidManifest.xml').read_text(encoding='utf-8')
    debug_manifest = (REPO_ROOT / 'composeApp/src/debug/AndroidManifest.xml').read_text(encoding='utf-8')
    rel_nsc = (REPO_ROOT / 'composeApp/src/androidMain/res/xml/network_security_config.xml').read_text(encoding='utf-8')
    dbg_nsc = (REPO_ROOT / 'composeApp/src/debug/res/xml/network_security_config.xml').read_text(encoding='utf-8')

    assert 'android:usesCleartextTraffic="false"' in main_manifest
    assert 'android:networkSecurityConfig="@xml/network_security_config"' in main_manifest
    assert 'android:usesCleartextTraffic="false"' in debug_manifest
    assert 'cleartextTrafficPermitted="false"' in rel_nsc
    assert 'cleartextTrafficPermitted="true"' not in rel_nsc
    assert '<certificates src="system"' in rel_nsc
    assert '<certificates src="user"' not in rel_nsc
    assert '<base-config cleartextTrafficPermitted="false">' in dbg_nsc
    assert '>10.0.2.2<' in dbg_nsc and '>127.0.0.1<' in dbg_nsc

    # Android URL-bound session isolation in SecureSessionStore & AndroidAppRepository.
    store_kt = (REPO_ROOT / 'composeApp/src/androidMain/kotlin/ru/siriusbiotech/app/SecureSessionStore.kt').read_text(encoding='utf-8')
    repo_kt = (REPO_ROOT / 'composeApp/src/androidMain/kotlin/ru/siriusbiotech/app/AndroidAppRepository.kt').read_text(encoding='utf-8')
    assert 'fun getAccessTokenForBaseUrl(' in store_kt
    assert 'fun clearIfBaseUrlMismatch(' in store_kt
    assert 'KEY_BOUND_BASE_URL' in store_kt
    assert 'if (authenticated)' in repo_kt and 'candidateBaseUrls' in repo_kt

    # Nginx edge proxy enforces HTTP->HTTPS 301, TLS 1.2/1.3, HSTS, Origin check, and XFF overwrite.
    nginx_conf = (REPO_ROOT / 'deploy/cloud-nginx.conf').read_text(encoding='utf-8')
    assert 'return 301 https://$host$request_uri;' in nginx_conf
    assert 'ssl_protocols TLSv1.2 TLSv1.3;' in nginx_conf
    assert 'Strict-Transport-Security' in nginx_conf
    assert 'proxy_set_header X-Forwarded-For $remote_addr;' in nginx_conf
    assert 'if ($http_origin !~' in nginx_conf and 'return 403;' in nginx_conf


# ---------------------------------------------------------------------------
# BT-I-007: Android Backup Exclusion, KeyStore & Client Logout Cache Hygiene
# ---------------------------------------------------------------------------

def test_bt_i_007_android_backup_exclusion_and_client_cache_hygiene():
    """Verify Android backup/extraction exclusions, KeyStore AES-256-GCM, noBackupFilesDir,
    and complete client-side cache wiping on logout in both Android and PWA."""
    manifest = (REPO_ROOT / 'composeApp/src/androidMain/AndroidManifest.xml').read_text(encoding='utf-8')
    backup_xml = (REPO_ROOT / 'composeApp/src/androidMain/res/xml/backup_rules.xml').read_text(encoding='utf-8')
    extract_xml = (REPO_ROOT / 'composeApp/src/androidMain/res/xml/data_extraction_rules.xml').read_text(encoding='utf-8')
    store_kt = (REPO_ROOT / 'composeApp/src/androidMain/kotlin/ru/siriusbiotech/app/SecureSessionStore.kt').read_text(encoding='utf-8')
    repo_kt = (REPO_ROOT / 'composeApp/src/androidMain/kotlin/ru/siriusbiotech/app/AndroidAppRepository.kt').read_text(encoding='utf-8')
    pwa_app_path = REPO_ROOT / 'pwa/src/app.js'

    assert 'android:allowBackup="false"' in manifest
    assert 'android:fullBackupContent="@xml/backup_rules"' in manifest
    assert 'android:dataExtractionRules="@xml/data_extraction_rules"' in manifest

    for xml_doc in (backup_xml, extract_xml):
        for domain in ('sharedpref', 'database', 'file', 'external', 'root'):
            assert f'domain="{domain}"' in xml_doc
        assert 'sirius_cache' in xml_doc
    assert '<cloud-backup>' in extract_xml and '<device-transfer>' in extract_xml

    assert 'AndroidKeyStore' in store_kt
    assert 'AES/GCM/NoPadding' in store_kt
    assert 'KEY_SIZE_BITS = 256' in store_kt
    assert 'migrateFromLegacyPrefs' in store_kt

    assert 'noBackupFilesDir' in repo_kt
    assert 'legacyCacheDir.deleteRecursively()' in repo_kt
    assert 'clearLocalSessionState' in repo_kt and 'wipeSiriusCache()' in repo_kt and 'chatCache.clearAll()' in repo_kt

    if pwa_app_path.is_file():
        pwa_app = pwa_app_path.read_text(encoding='utf-8')
        assert "localStorage.removeItem('sbs-token')" in pwa_app
        assert 'await wipeCache()' in pwa_app


# ---------------------------------------------------------------------------
# BT-I-008: Account Deletion PII Scrubbing & Block/Delete Meeting Cancellation
# ---------------------------------------------------------------------------

def test_bt_i_008_account_deletion_scrubs_pii_cancels_meetings_and_frees_tables(client, prod_env):
    """Both self-deletion and admin deletion atomically scrub all PII, revoke sessions/SSE,
    remove orphan avatars, clean derived data, transfer group ownership, and cancel pending
    & future accepted meetings freeing tables."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    alice, h_alice, alice_code = create_user(client, admin_csrf, 'Alice Delete', 'alice.del@biotech.invalid', sent)
    bob, h_bob, _ = create_user(client, admin_csrf, 'Bob Survivor', 'bob.del@biotech.invalid', sent)
    carol, h_carol, _ = create_user(client, admin_csrf, 'Carol Third', 'carol.del@biotech.invalid', sent)
    dave, h_dave, _ = create_user(client, admin_csrf, 'Dave Fourth', 'dave.del@biotech.invalid', sent)

    # Populate Alice's PII, avatar, favorites, availability, chat, group (owner), pending & accepted meetings, and QR row.
    assert client.patch('/api/v1/me/profile', headers=h_alice, json={
        'phone': '+7 999 123-45-67', 'bio': 'Secret Bio PII', 'interests': ['CRISPR'],
    }).status_code == 200
    avatar_url = client.post('/api/v1/profile/avatar', headers=h_alice, files={'file': ('a.png', make_png(), 'image/png')}).json()['avatar_url']
    avatar_file = m.AVATAR_DIR / avatar_url.rsplit('/', 1)[1]
    assert avatar_file.is_file()

    chat = client.post('/api/v1/chats', headers=h_alice, json={'person_id': bob['id']}).json()
    assert client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h_alice, json={'text': 'History kept'}).status_code == 201
    grp = client.post('/api/v1/groups', headers=h_alice, json={'title': 'Alice Group', 'member_ids': [bob['id'], carol['id']]}).json()

    m_pending = client.post('/api/v1/meetings', headers=h_alice, json={
        'person_id': bob['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Pending 1:1', 'table_id': 'table-1',
    }).json()
    m_accepted = client.post('/api/v1/meetings', headers=h_alice, json={
        'person_id': carol['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Accepted 1:1', 'table_id': 'table-2',
    }).json()
    assert client.patch(f"/api/v1/meetings/{m_accepted['id']}", headers=h_carol, json={'status': 'accepted'}).status_code == 200

    # Register a live SSE queue for Alice to verify immediate eviction on deletion.
    loop = asyncio.new_event_loop()
    alice_q: asyncio.Queue = asyncio.Queue(maxsize=10)
    alice_hash = m.digest(h_alice['Authorization'][7:])
    entry = (loop, alice_q, alice_hash, time.time() + 3600)
    m.sse_register(alice['id'], entry)
    try:
        # Self-delete via OTP flow (captured via SMTP mock).
        req = client.post('/api/v1/me/delete-request', headers=h_alice)
        assert req.status_code == 200 and 'demo_code' not in req.json()
        del_code = sent['delete'][-1][1]
        conf = client.post('/api/v1/me/delete-confirm', headers=h_alice, json={'code': del_code})
        assert conf.status_code == 200

        # SSE queue receives immediate _SSE_CLOSE sentinel.
        assert loop.run_until_complete(asyncio.wait_for(alice_q.get(), timeout=1.0)) is m._SSE_CLOSE
    finally:
        m.sse_unregister(alice['id'], entry)
        loop.close()

    # Verify complete PII scrub, orphan avatar removal, token revocation, group ownership transfer, and meeting cancellation.
    assert client.get('/api/v1/me', headers=h_alice).status_code == 401
    assert client.post('/api/v1/auth/login', json={'code': alice_code}).status_code == 401
    assert not avatar_file.exists(), 'Orphan avatar file must be deleted from disk'

    with m.db() as c:
        row = c.execute('SELECT * FROM people WHERE id=?', (alice['id'],)).fetchone()
        assert row['deleted'] == 1 and row['active'] == 0
        assert row['name'] == 'Удалённый участник'
        for col in ('first_name', 'last_name', 'patronymic', 'bio', 'company', 'position',
                    'phone', 'recovery_email', 'category', 'avatar_url', 'access_code_cipher', 'password_hash'):
            assert row[col] == '', f'{col} not scrubbed: {row[col]!r}'
        assert row['code_hash'] is None and row['code_key'] is None
        assert row['email_verified'] == 0 and row['profile_completed'] == 0
        assert c.execute('SELECT COUNT(*) FROM tokens WHERE person_id=?', (alice['id'],)).fetchone()[0] == 0
        for mid in (m_pending['id'], m_accepted['id']):
            mrow = c.execute('SELECT status, cancel_reason FROM meetings WHERE id=?', (mid,)).fetchone()
            assert mrow['status'] == 'cancelled' and mrow['cancel_reason'] == 'account_deleted'

    # Freed tables (table-1 @ 10:00 and table-2 @ 11:00) can immediately be booked by Carol & Dave.
    rebook1 = client.post('/api/v1/meetings', headers=h_carol, json={
        'person_id': dave['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Rebook 1', 'table_id': 'table-1',
    })
    rebook2 = client.post('/api/v1/meetings', headers=h_carol, json={
        'person_id': dave['id'], 'starts_at': '2027-05-20T11:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Rebook 2', 'table_id': 'table-2',
    })
    assert rebook1.status_code == 201 and rebook2.status_code == 201

    # Group ownership transferred away from deleted Alice; surviving peer keeps chat history as 'Удалённый участник' and cannot DM.
    grp_after = client.get(f"/api/v1/groups/{grp['id']}", headers=h_bob).json()
    assert grp_after['owner_id'] in (bob['id'], carol['id'])
    bob_chats = client.get('/api/v1/chats', headers=h_bob).json()
    dm_view = next(ch for ch in bob_chats if ch['id'] == chat['id'])
    assert dm_view['title'] == 'Удалённый участник'
    assert client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h_bob, json={'text': 'hi'}).status_code == 403

    # Admin deletion also performs identical atomic scrub + meeting cancellation.
    m_admin_del = client.post('/api/v1/meetings', headers=h_bob, json={
        'person_id': dave['id'], 'starts_at': '2027-05-21T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Admin Delete Meeting', 'table_id': 'table-3',
    }).json()
    assert client.delete(f"/admin/api/participants/{bob['id']}", headers=admin_csrf).status_code == 200
    assert client.get('/api/v1/me', headers=h_bob).status_code == 401
    with m.db() as c:
        brow = c.execute('SELECT deleted, name, recovery_email FROM people WHERE id=?', (bob['id'],)).fetchone()
        assert brow['deleted'] == 1 and brow['name'] == 'Удалённый участник' and brow['recovery_email'] == ''
        mrow = c.execute('SELECT status, cancel_reason FROM meetings WHERE id=?', (m_admin_del['id'],)).fetchone()
        assert mrow['status'] == 'cancelled' and mrow['cancel_reason'] == 'account_deleted'


def test_bt_i_008_blocking_cancels_pending_and_future_accepted_meetings(client, prod_env):
    """Blocking a user atomically cancels pending & future accepted meetings between the pair and frees tables."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Blocker One', 'blk1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Blocked Two', 'blk2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Other Three', 'blk3@biotech.invalid', sent)
    p4, h4, _ = create_user(client, admin_csrf, 'Other Four', 'blk4@biotech.invalid', sent)

    mp = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': p2['id'], 'starts_at': '2027-05-21T12:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Pending', 'table_id': 'table-5',
    }).json()
    ma = client.post('/api/v1/meetings', headers=h2, json={
        'person_id': p1['id'], 'starts_at': '2027-05-21T13:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Accepted', 'table_id': 'table-6',
    }).json()
    assert client.patch(f"/api/v1/meetings/{ma['id']}", headers=h1, json={'status': 'accepted'}).status_code == 200

    assert client.post(f"/api/v1/blocks/{p2['id']}", headers=h1).status_code == 201
    with m.db() as c:
        for mid in (mp['id'], ma['id']):
            row = c.execute('SELECT status, cancel_reason FROM meetings WHERE id=?', (mid,)).fetchone()
            assert row['status'] == 'cancelled' and row['cancel_reason'] == 'user_blocked'

    # Freed tables immediately available to p3 & p4.
    assert client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-21T12:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Reuse 5', 'table_id': 'table-5',
    }).status_code == 201
    assert client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-21T13:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Reuse 6', 'table_id': 'table-6',
    }).status_code == 201
    # Blocked pair cannot chat or book new meetings.
    assert client.post('/api/v1/chats', headers=h2, json={'person_id': p1['id']}).status_code == 403
    assert client.post('/api/v1/meetings', headers=h2, json={
        'person_id': p1['id'], 'starts_at': '2027-05-21T14:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Blocked',
    }).status_code == 403


# ---------------------------------------------------------------------------
# BT-I-009: Security Headers, Mail Injection Defense, Moderation RBAC & Hardening
# ---------------------------------------------------------------------------

def test_bt_i_009_security_headers_mail_injection_moderation_rbac_and_hardening(client, prod_env, monkeypatch):
    """Verify strict response security headers, SMTP CRLF/HTML-XSS defenses, report moderation RBAC,
    and container/dependency supply-chain hardening."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Reporter One', 'rep1@biotech.invalid', sent)
    p2, _, _ = create_user(client, admin_csrf, 'Target Two', 'rep2@biotech.invalid', sent)

    # 1. Strict HTTP security headers on API & admin responses.
    for path in ('/health', '/api/v1/config', '/admin'):
        r = client.get(path)
        assert r.status_code == 200
        assert r.headers['x-content-type-options'] == 'nosniff'
        assert r.headers['x-frame-options'] == 'DENY'
        assert r.headers['referrer-policy'] == 'no-referrer'
        assert r.headers['cache-control'] == 'no-store'
        csp = r.headers['content-security-policy']
        assert "frame-ancestors 'none'" in csp and "script-src 'self'" in csp

    # 2. Mail header CRLF/NUL injection & HTML XSS defense in mail_service.
    with pytest.raises(ValueError):
        mail_mod.invitation('victim@example.org\r\nBcc: evil@attacker.invalid', '123456', 'User', 'tok', '<id@ex>', sender='noreply@ex.org')
    with pytest.raises(ValueError):
        mail_mod.invitation('victim@example.org', '123456', 'User', 'tok\nX-Injected: 1', '<id@ex>', sender='noreply@ex.org')
    msg = mail_mod.invitation('victim@example.org', '123456', '<script>alert(1)</script>', 'tok', '<id@ex>', sender='noreply@ex.org')
    html_part = msg.get_body(preferencelist=('html',)).get_content()
    assert '<script>' not in html_part and '&lt;script&gt;alert(1)&lt;/script&gt;' in html_part
    monkeypatch.setenv('SBS_SMTP_SECURITY', 'none')
    with pytest.raises(RuntimeError, match='TLS required'):
        mail_mod.deliver(msg)

    # 3. Moderation / Reports RBAC: attendee creates report but cannot access admin moderation;
    # viewer can list reports but CANNOT resolve; admin resolves with audit entry.
    rep = client.post('/api/v1/reports', headers=h1, json={
        'target_type': 'person', 'target_id': p2['id'], 'reason': 'Spam', 'comment': 'Please review',
    })
    assert rep.status_code == 201
    assert client.get('/api/v1/admin/reports', headers=h1).status_code == 403

    with TestClient(m.app) as viewer_c:
        viewer_csrf = login_admin(viewer_c, prod_env['viewer_code'])
        viewer_cookie = viewer_c.cookies.get(m.COOKIE)
        listed = viewer_c.get('/admin/api/reports')
        assert listed.status_code == 200 and len(listed.json()['items']) == 1
        report_id = listed.json()['items'][0]['id']
        assert viewer_c.post(f'/admin/api/reports/{report_id}/resolve', headers=viewer_csrf, json={'status': 'resolved'}).status_code == 403
        assert viewer_c.post(
            f'/api/v1/admin/reports/{report_id}/resolve',
            headers={**viewer_csrf, 'Cookie': f'{m.COOKIE}={viewer_cookie}'},
            json={'status': 'resolved'},
        ).status_code == 403

    resolved = client.post(f'/admin/api/reports/{report_id}/resolve', headers=admin_csrf, json={
        'status': 'resolved', 'resolution': 'Warning issued',
    })
    assert resolved.status_code == 200 and resolved.json()['status'] == 'resolved'

    # 4. Container & dependency supply-chain hardening.
    dockerfile = (BACKEND_DIR / 'Dockerfile').read_text(encoding='utf-8')
    assert 'USER 10001:10001' in dockerfile
    assert 'SBS_DEMO_MAIL=0' in dockerfile and 'SBS_ENV=production' in dockerfile
    assert '--no-proxy-headers' in dockerfile and '--no-access-log' in dockerfile

    compose = (REPO_ROOT / 'deploy/compose.cloud.yaml').read_text(encoding='utf-8')
    assert 'read_only: true' in compose
    assert 'no-new-privileges:true' in compose
    assert '- ALL' in compose
    assert '"127.0.0.1:8000:8000"' in compose
    assert 'SBS_ENV: production' in compose and 'SBS_DEMO_MAIL: "0"' in compose and 'COOKIE_SECURE: "true"' in compose

    reqs = [ln.strip() for ln in (BACKEND_DIR / 'requirements.txt').read_text(encoding='utf-8').splitlines() if ln.strip() and not ln.startswith('#')]
    assert reqs and all('==' in ln for ln in reqs), 'All production Python dependencies must be pinned with =='


# ---------------------------------------------------------------------------
# BT-I-010: Immutable Append-Only Admin Audit Log
# ---------------------------------------------------------------------------

def test_bt_i_010_immutable_admin_audit_log_redaction_and_rbac(client, prod_env):
    """Admin audit log is append-only (UPDATE/DELETE blocked by SQLite triggers), redacts secrets,
    records all sensitive admin mutations, and enforces read-only RBAC."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    created = client.post('/admin/api/participants', headers=admin_csrf, json={
        'name': 'Audit Subject', 'recovery_email': 'audit.subj@biotech.invalid',
    })
    assert created.status_code == 201
    pid = created.json()['profile']['id']
    secret_code = created.json()['code']

    assert client.post(f'/admin/api/participants/{pid}/code/view', headers=admin_csrf, json={}).status_code == 200
    assert client.post(f'/admin/api/participants/{pid}/code', headers=admin_csrf, json={}).status_code == 200
    assert client.put('/admin/api/components/polls', headers=admin_csrf, json={'enabled': True}).status_code == 200
    assert client.put('/admin/api/meeting-tables/table-1', headers=admin_csrf, json={'label': 'Стол 1 VIP'}).status_code == 200
    assert client.delete(f'/admin/api/participants/{pid}', headers=admin_csrf).status_code == 200

    # Verify entries exist via both /admin/api/audit-log and /api/v1/admin/audit-log, and no secret leaked.
    log_resp = client.get('/admin/api/audit-log?limit=50')
    assert log_resp.status_code == 200
    items = log_resp.json()['items']
    actions = {item['action'] for item in items}
    for expected in ('admin.login', 'participant.create', 'participant.view_code',
                     'participant.reset_code', 'component.update', 'meeting_table.upsert', 'participant.delete'):
        assert expected in actions, f'Missing expected audit action: {expected}'
    assert secret_code not in log_resp.text

    # Redaction helper strips all sensitive keys recursively.
    sanitized = m._sanitize_audit_value({
        'password': 'secret', 'code': '123456', 'token': 'tok', 'authorization': 'Bearer x',
        'nested': {'cookie': 'sbs_admin=1', 'safe_flag': True}, 'safe': 'ok',
    })
    assert sanitized == {'nested': {'safe_flag': True}, 'safe': 'ok'}

    # SQLite triggers strictly reject UPDATE and DELETE on admin_audit_log.
    first_id = items[0]['id']
    with m.db() as c:
        with pytest.raises(sqlite3.IntegrityError, match='append-only'):
            c.execute("UPDATE admin_audit_log SET action='tampered' WHERE id=?", (first_id,))
        with pytest.raises(sqlite3.IntegrityError, match='append-only'):
            c.execute('DELETE FROM admin_audit_log WHERE id=?', (first_id,))

    # RBAC: viewer & admin/organizer Bearer can read audit log; attendee & unauthenticated cannot; POST/DELETE rejected (405).
    with TestClient(m.app) as viewer_c:
        login_admin(viewer_c, prod_env['viewer_code'])
        viewer_cookie = viewer_c.cookies.get(m.COOKIE)
        assert viewer_c.get('/admin/api/audit-log').status_code == 200
        assert viewer_c.get('/api/v1/admin/audit-log', headers={'Cookie': f'{m.COOKIE}={viewer_cookie}'}).status_code == 200

    admin_bearer = {'Authorization': 'Bearer ' + client.post('/api/v1/auth/login', json={'code': prod_env['admin_code']}).json()['access_token']}
    assert client.get('/api/v1/admin/audit-log', headers=admin_bearer).status_code == 200

    _, h_att, _ = create_user(client, admin_csrf, 'Regular Attendee', 'reg.aud@biotech.invalid', sent, onboard=False)
    assert client.get('/api/v1/admin/audit-log', headers=h_att).status_code == 403
    assert client.post('/api/v1/admin/audit-log', headers=admin_csrf, json={}).status_code == 405
    assert client.delete('/api/v1/admin/audit-log', headers=admin_csrf).status_code == 405
    with TestClient(m.app) as anon_c:
        assert anon_c.get('/api/v1/admin/audit-log').status_code == 401
        assert anon_c.get('/admin/api/audit-log').status_code == 401


# ---------------------------------------------------------------------------
# BT-I-011: Server-Side Logout, Immediate SSE Eviction & 30-Min Admin Timeout
# ---------------------------------------------------------------------------

def test_bt_i_011_logout_revokes_session_and_immediately_evicts_sse(client, prod_env):
    """POST /api/v1/auth/logout revokes the caller's Bearer token server-side and immediately
    evicts ONLY that session's SSE stream, leaving other devices intact."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    user, h_dev1, code = create_user(client, admin_csrf, 'SSE User', 'sse@biotech.invalid', sent, device_id='sse-1')
    login2 = client.post('/api/v1/auth/login', json={'code': code}, headers={'X-Device-Id': 'sse-2', 'X-Device-Name': 'Device 2'})
    h_dev2 = {'Authorization': 'Bearer ' + login2.json()['access_token']}

    hash1 = m.digest(h_dev1['Authorization'][7:])
    hash2 = m.digest(h_dev2['Authorization'][7:])
    assert m._sse_session_valid(hash1) is True and m._sse_session_valid(hash2) is True

    loop = asyncio.new_event_loop()
    q1: asyncio.Queue = asyncio.Queue(maxsize=10)
    q2: asyncio.Queue = asyncio.Queue(maxsize=10)
    e1 = (loop, q1, hash1, time.time() + 3600)
    e2 = (loop, q2, hash2, time.time() + 3600)
    m.sse_register(user['id'], e1)
    m.sse_register(user['id'], e2)
    try:
        out = client.post('/api/v1/auth/logout', headers=h_dev1)
        assert out.status_code == 200

        # Device 1 token revoked immediately and its SSE queue receives _SSE_CLOSE.
        assert client.get('/api/v1/me', headers=h_dev1).status_code == 401
        assert m._sse_session_valid(hash1) is False
        assert loop.run_until_complete(asyncio.wait_for(q1.get(), timeout=1.0)) is m._SSE_CLOSE

        # Device 2 token and SSE queue stay alive until explicitly evicted.
        assert client.get('/api/v1/me', headers=h_dev2).status_code == 200
        assert m._sse_session_valid(hash2) is True
        assert q2.empty()
    finally:
        m.sse_unregister(user['id'], e1)
        m.sse_unregister(user['id'], e2)
        loop.close()


def test_bt_i_011_admin_web_session_30min_sliding_idle_timeout(client, prod_env):
    """Admin/web sessions enforce a 30-minute (1800s) sliding inactivity timeout."""
    assert m._admin_idle_seconds() == 1800.0
    login_admin(client)
    cookie_val = client.cookies.get(m.COOKIE)
    assert cookie_val
    tok_hash = m.digest(cookie_val)

    # Active request within 30 minutes succeeds and refreshes last_activity_at.
    with m.db() as c:
        c.execute('UPDATE tokens SET last_activity_at=? WHERE hash=?', (time.time() - 600, tok_hash))
    assert client.get('/admin/api/session').status_code == 200
    with m.db() as c:
        refreshed = c.execute('SELECT last_activity_at FROM tokens WHERE hash=?', (tok_hash,)).fetchone()['last_activity_at']
        assert time.time() - refreshed < 10

    # Idle > 1800 seconds -> 401 Session expired due to inactivity and token deleted from DB.
    with m.db() as c:
        c.execute('UPDATE tokens SET last_activity_at=? WHERE hash=?', (time.time() - 1805, tok_hash))
    expired = client.get('/admin/api/session')
    assert expired.status_code == 401 and 'inactivity' in expired.json()['detail'].lower()
    with m.db() as c:
        assert c.execute('SELECT 1 FROM tokens WHERE hash=?', (tok_hash,)).fetchone() is None


# ---------------------------------------------------------------------------
# BT-I-012: Mandatory Email Verification & Onboarding Gate
# ---------------------------------------------------------------------------

def test_bt_i_012_onboarding_gate_blocks_networking_until_email_and_profile_verified(client, prod_env):
    """Under production defaults, networking endpoints return 403 onboarding_required until
    BOTH email_verified=1 AND profile_completed=1 (+ consent) are satisfied."""
    assert m.onboarding_gate_enabled() is True
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    peer, _, _ = create_user(client, admin_csrf, 'Verified Peer', 'peer.ob@biotech.invalid', sent, onboard=True)
    new_user, h_new, _ = create_user(client, admin_csrf, 'Unverified New', 'new.ob@biotech.invalid', sent, onboard=False)

    # Pre-onboarding: public schedule/news/own-profile work, bootstrap hides people directory.
    assert client.get('/api/v1/schedule', headers=h_new).status_code == 200
    assert client.get('/api/v1/news', headers=h_new).status_code == 200
    me_before = client.get('/api/v1/me', headers=h_new).json()
    assert me_before['email_verified'] is False and me_before['profile_completed'] is False
    assert client.get('/api/v1/bootstrap', headers=h_new).json()['people'] == []

    # Networking endpoints all return 403 with structured onboarding_required payload.
    for method, path, body in (
        ('GET', '/api/v1/people', None),
        ('GET', f"/api/v1/people/{peer['id']}", None),
        ('GET', '/api/v1/chats', None),
        ('POST', '/api/v1/chats', {'person_id': peer['id']}),
        ('GET', '/api/v1/meetings', None),
        ('GET', '/api/v1/meeting-tables', None),
        ('GET', '/api/v1/availability/me', None),
    ):
        resp = client.request(method, path, headers=h_new, json=body)
        assert resp.status_code == 403, f'{method} {path} returned {resp.status_code}: {resp.text}'
        assert resp.json() == {'detail': 'onboarding_required', 'email_verified': False, 'profile_completed': False}

    # Consent & company are mandatory on /me/complete-onboarding.
    assert client.post('/api/v1/me/complete-onboarding', headers=h_new, json={'name': 'Unverified New', 'company': 'Lab', 'consent': False}).status_code == 422
    assert client.post('/api/v1/me/complete-onboarding', headers=h_new, json={'name': 'Unverified New', 'company': '', 'consent': True}).status_code == 422

    # Completing profile + consent alone is NOT enough without verified email.
    done = client.post('/api/v1/me/complete-onboarding', headers=h_new, json={
        'name': 'Unverified New', 'company': 'Biotech Corp', 'consent': True,
    })
    assert done.status_code == 200 and done.json()['profile_completed'] is True and done.json()['consent_accepted_at']
    still_blocked = client.get('/api/v1/people', headers=h_new)
    assert still_blocked.status_code == 403
    assert still_blocked.json() == {'detail': 'onboarding_required', 'email_verified': False, 'profile_completed': True}

    # Verify email via OTP -> now ALL networking routes & attendee directory unlock.
    sel = client.post('/api/v1/auth/search-email', json={'email': 'new.ob@biotech.invalid'}).json()['items'][0]['selection_id']
    send = client.post('/api/v1/auth/send-pin', json={'selection_id': sel})
    assert send.status_code == 200
    verify = client.post('/api/v1/auth/verify-pin', json={'challenge_id': send.json()['challenge_id'], 'code': sent['pin'][-1][1]})
    assert verify.status_code == 200
    h_verified = {'Authorization': 'Bearer ' + verify.json()['access_token']}

    people = client.get('/api/v1/people', headers=h_verified)
    assert people.status_code == 200 and any(p['id'] == peer['id'] for p in people.json()['items'])
    assert len(client.get('/api/v1/bootstrap', headers=h_verified).json()['people']) > 0
    assert client.get('/api/v1/chats', headers=h_verified).status_code == 200
    assert client.get('/api/v1/meetings', headers=h_verified).status_code == 200


# ---------------------------------------------------------------------------
# BT-I-013: AES-256-GCM Encryption at Rest & Encrypted SQLite Backups
# ---------------------------------------------------------------------------

def test_bt_i_013_messages_images_and_files_encrypted_at_rest(client, prod_env):
    """DM texts, group texts, reply previews, chat images, and chat files must be encrypted
    at rest with AES-256-GCM (HKDF-SHA256) and transparently decrypted on authorized reads."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Crypto One', 'c1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Crypto Two', 'c2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Crypto Three', 'c3@biotech.invalid', sent)

    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    base = f"/api/v1/chats/{chat['id']}"

    dm_secret = 'TOP_SECRET_CLINICAL_TRIAL_DATA_2027'
    m1 = client.post(base + '/messages', headers=h1, json={'text': dm_secret}).json()
    m2 = client.post(base + '/messages', headers=h2, json={'text': 'Reply secret body', 'reply_to_id': m1['id']}).json()

    pdf_payload = b'%PDF-1.7\n%CONFIDENTIAL_PATENT_FORMULA_9999\n%%EOF\n'
    f_up = client.post(base + '/files', headers=h1, files={'file': ('patent.pdf', pdf_payload, 'application/pdf')}).json()['attachment_id']
    i_up = client.post(base + '/attachments', headers=h1, files={'file': ('lab.png', make_png(), 'image/png')}).json()['attachment_id']
    assert client.post(base + '/messages', headers=h1, json={'text': 'Attached', 'attachment_ids': [f_up, i_up]}).status_code == 201

    grp = client.post('/api/v1/groups', headers=h1, json={'title': 'Enc Group', 'member_ids': [p2['id'], p3['id']]}).json()
    grp_secret = 'GROUP_CONFIDENTIAL_BIOMARKER_777'
    assert client.post(f"/api/v1/groups/{grp['id']}/messages", headers=h1, json={'text': grp_secret}).status_code == 201

    # Raw SQLite columns MUST hold enc:v1: ciphertext and ZERO plaintext.
    with m.db() as c:
        dm_rows = c.execute('SELECT text, reply_preview FROM messages WHERE chat_id=?', (chat['id'],)).fetchall()
        assert all(r['text'].startswith(m.MSG_ENC_PREFIX) for r in dm_rows if r['text'])
        assert all(dm_secret not in (r['text'] or '') and dm_secret not in (r['reply_preview'] or '') for r in dm_rows)
        reply_row = c.execute('SELECT reply_preview FROM messages WHERE id=?', (m2['id'],)).fetchone()
        assert reply_row['reply_preview'].startswith(m.MSG_ENC_PREFIX)
        g_row = c.execute('SELECT text FROM group_messages WHERE group_id=? ORDER BY id DESC LIMIT 1', (grp['id'],)).fetchone()
        assert g_row['text'].startswith(m.MSG_ENC_PREFIX) and grp_secret not in g_row['text']

    # Raw disk files MUST start with SBSENC1, have chmod 0600, and contain ZERO plaintext.
    file_path = m.CHAT_FILE_DIR / f_up
    img_path = m.CHAT_IMAGE_DIR / (i_up + '.jpg')
    raw_file = file_path.read_bytes()
    raw_img = img_path.read_bytes()
    assert raw_file.startswith(m.STORAGE_ENC_MAGIC)
    assert b'%PDF-' not in raw_file and b'CONFIDENTIAL_PATENT_FORMULA_9999' not in raw_file
    assert stat.S_IMODE(file_path.stat().st_mode) == 0o600
    assert raw_img.startswith(m.STORAGE_ENC_MAGIC) and not raw_img.startswith(b'\xff\xd8\xff')
    assert stat.S_IMODE(img_path.stat().st_mode) == 0o600

    # Authorized API reads transparently decrypt messages, reply previews, PDF, and image.
    msgs = client.get(base + '/messages', headers=h2).json()
    assert msgs[0]['text'] == dm_secret and msgs[1]['reply_preview'] == dm_secret
    assert client.get(f"/api/v1/groups/{grp['id']}/messages", headers=h2).json()[-1]['text'] == grp_secret
    assert client.get(f'{base}/files/{f_up}', headers=h2).content == pdf_payload
    img_resp = client.get(f'{base}/attachments/{i_up}', headers=h2)
    assert img_resp.status_code == 200 and img_resp.content.startswith(b'\xff\xd8\xff')

    # Tampered ciphertext fails AES-GCM authentication tag verification.
    tampered = bytearray(raw_file)
    tampered[-1] ^= 0xFF
    with pytest.raises(InvalidTag):
        m.storage_cipher().decrypt_bytes(bytes(tampered))


def test_bt_i_013_encrypted_backup_and_verified_restore_script(tmp_path):
    """deploy/cloud-backup.sh --encrypt produces an OpenSSL AES-256-CBC (PBKDF2 600k)
    encrypted archive + SHA-256 sidecar, scrubs plaintext temp files, rejects wrong key /
    tampered checksum, and cleanly restores verified SQLite data; systemd timer enforces --encrypt."""
    backup_script = REPO_ROOT / 'deploy/cloud-backup.sh'
    service_unit = (REPO_ROOT / 'deploy/sbs-backup.service').read_text(encoding='utf-8')
    timer_unit = (REPO_ROOT / 'deploy/sbs-backup.timer').read_text(encoding='utf-8')
    assert '--encrypt' in service_unit and 'UMask=0077' in service_unit
    assert 'Persistent=true' in timer_unit and 'OnCalendar=' in timer_unit

    data_dir = tmp_path / 'data'
    backup_dir = tmp_path / 'backups'
    data_dir.mkdir()
    src_db = data_dir / 'sbs.sqlite3'
    secret_marker = 'SENSITIVE_DB_ROW_MARKER_BT_I_013'
    with sqlite3.connect(src_db) as conn:
        conn.execute('CREATE TABLE secrets(id INTEGER PRIMARY KEY, val TEXT NOT NULL)')
        conn.execute('INSERT INTO secrets(val) VALUES(?)', (secret_marker,))

    backup_key = 'BkKey!' + secrets.token_urlsafe(24)
    env = {
        **os.environ,
        'DEPLOY_ROOT': str(tmp_path / 'no-docker'),
        'DATA_DIR': str(data_dir),
        'BACKUP_DIR': str(backup_dir),
        'ENV_FILE': str(tmp_path / 'absent.env'),
        'SBS_BACKUP_KEY': backup_key,
    }

    res = subprocess.run(['bash', str(backup_script), '--encrypt'], env=env, capture_output=True, text=True, check=False)
    assert res.returncode == 0, f'Backup failed:\nSTDOUT:{res.stdout}\nSTDERR:{res.stderr}'
    enc_path = Path(res.stdout.strip().splitlines()[-1])
    assert enc_path.is_file() and enc_path.name.endswith('.sqlite3.enc')
    assert (backup_dir / (enc_path.name + '.sha256')).is_file()
    # No plaintext .sqlite3 snapshot left in backup_dir.
    assert list(backup_dir.glob('*.sqlite3')) == []

    enc_bytes = enc_path.read_bytes()
    assert enc_bytes.startswith(b'Salted__')
    assert b'SQLite format 3' not in enc_bytes
    assert secret_marker.encode() not in enc_bytes
    assert stat.S_IMODE(enc_path.stat().st_mode) == 0o600

    # Wrong key fails restore.
    bad_restore = subprocess.run(
        ['bash', str(backup_script), '--restore', str(enc_path), str(tmp_path / 'bad.sqlite3')],
        env={**env, 'SBS_BACKUP_KEY': 'WrongKey!1234567890'},
        capture_output=True, text=True, check=False,
    )
    assert bad_restore.returncode != 0
    assert not (tmp_path / 'bad.sqlite3').exists()

    # Correct key restores verified SQLite DB with exact row data.
    restored_db = tmp_path / 'restored.sqlite3'
    ok_restore = subprocess.run(
        ['bash', str(backup_script), '--restore', str(enc_path), str(restored_db)],
        env=env, capture_output=True, text=True, check=False,
    )
    assert ok_restore.returncode == 0, f'Restore failed:\nSTDERR:{ok_restore.stderr}'
    with sqlite3.connect(restored_db) as conn:
        assert conn.execute('SELECT val FROM secrets').fetchone()[0] == secret_marker


# ---------------------------------------------------------------------------
# Matrix #5: PBKDF2-HMAC-SHA256 600,000 Iterations & Password Whitespace Preserved
# ---------------------------------------------------------------------------

def test_matrix_05_pbkdf2_600k_rehash_and_whitespace_preserved(client, prod_env):
    """Verify PBKDF2 600,000 iterations, transparent upgrade from legacy 310k hashes,
    and exact preservation of leading/trailing password whitespace across all auth endpoints."""
    assert m.PBKDF2_ITERATIONS == 600_000
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    email = 'matrix5@biotech.invalid'
    user, h_user, _ = create_user(client, admin_csrf, 'Matrix Five', email, sent, onboard=True)

    # Access code hash uses pbkdf2_sha256:600000: format.
    with m.db() as c:
        code_hash = c.execute('SELECT code_hash FROM people WHERE id=?', (user['id'],)).fetchone()['code_hash']
        assert code_hash.startswith('pbkdf2_sha256:600000:')

    # Transparent upgrade from legacy 310,000-iteration salt:hex hash on password-login.
    legacy_pw = 'LegacyPassword!2027'
    legacy_salt = secrets.token_hex(16)
    legacy_dk = hashlib.pbkdf2_hmac('sha256', legacy_pw.encode('utf-8'), bytes.fromhex(legacy_salt), 310_000).hex()
    legacy_stored = f'{legacy_salt}:{legacy_dk}'
    assert m.needs_rehash(legacy_stored) is True
    with m.db() as c:
        c.execute('UPDATE people SET password_hash=? WHERE id=?', (legacy_stored, user['id']))

    up_login = client.post('/api/v1/auth/password-login', json={'email': email, 'password': legacy_pw})
    assert up_login.status_code == 200
    with m.db() as c:
        upgraded_hash = c.execute('SELECT password_hash FROM people WHERE id=?', (user['id'],)).fetchone()['password_hash']
        assert upgraded_hash.startswith('pbkdf2_sha256:600000:') and not m.needs_rehash(upgraded_hash)

    # Whitespace preservation on POST /api/v1/auth/password + password-login.
    padded_pw = '  BioTech 2027!  '
    set_pw = client.post('/api/v1/auth/password', headers=h_user, json={
        'password': padded_pw, 'current_password': legacy_pw,
    })
    assert set_pw.status_code == 200
    assert client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw.strip()}).status_code == 401
    ok_padded = client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw})
    assert ok_padded.status_code == 200
    h_fresh = {'Authorization': 'Bearer ' + ok_padded.json()['access_token']}

    # Whitespace preservation on /api/v1/me/password/change.
    assert client.post('/api/v1/me/password/request-code', headers=h_fresh).status_code == 200
    chg_code = sent['reset'][-1][1]
    padded_pw2 = '  Changed Pass 2027  '
    assert client.post('/api/v1/me/password/change', headers=h_fresh, json={
        'code': chg_code, 'password': padded_pw2,
    }).status_code == 200
    assert client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw2.strip()}).status_code == 401
    assert client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw2}).status_code == 200

    # Whitespace preservation on /api/v1/auth/password-reset/confirm.
    assert client.post('/api/v1/auth/password-reset/request', json={'email': email}).status_code == 200
    rst_code = sent['reset'][-1][1]
    padded_pw3 = '   Reset Pass 2027   '
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': email, 'code': rst_code, 'password': padded_pw3,
    }).status_code == 200
    assert client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw3.strip()}).status_code == 401
    assert client.post('/api/v1/auth/password-login', json={'email': email, 'password': padded_pw3}).status_code == 200


# ---------------------------------------------------------------------------
# Matrix #9: 30-Min Moscow Slots, Summit Date Bounds, Availability, Tables & Expiry
# ---------------------------------------------------------------------------

def test_matrix_09_meeting_slots_bounds_availability_tables_and_expiry(client, prod_env):
    """Verify 30-min MSK alignment, strict May 20-22 2027 bounds, participant availability,
    server-side atomic table allocation, overlap prevention, and auto-expiry/completion."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'Meet One', 'm1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'Meet Two', 'm2@biotech.invalid', sent)
    p3, h3, _ = create_user(client, admin_csrf, 'Meet Three', 'm3@biotech.invalid', sent)
    p4, h4, _ = create_user(client, admin_csrf, 'Meet Four', 'm4@biotech.invalid', sent)

    # 1. Non-30-minute Moscow slots and naive timestamps rejected (422).
    for bad_ts in ('2027-05-20T10:15:00+03:00', '2027-05-20T10:45:00+03:00',
                   '2027-05-20T10:00:05+03:00', '2027-05-20T10:00:00'):
        assert client.post('/api/v1/meetings', headers=h1, json={
            'person_id': p2['id'], 'starts_at': bad_ts, 'location': 'Партнёринг', 'title': 'Bad slot',
        }).status_code == 422

    # 2. Dates outside summit bounds (2027-05-20..2027-05-22 in production) rejected (422).
    for bad_date in ('2027-05-17T10:00:00+03:00', '2027-05-19T10:00:00+03:00', '2027-05-23T10:00:00+03:00'):
        assert client.post('/api/v1/meetings', headers=h1, json={
            'person_id': p2['id'], 'starts_at': bad_date, 'location': 'Партнёринг', 'title': 'Out of bounds',
        }).status_code == 422

    # 3. Participant availability enforcement (PUT /api/v1/availability/me).
    assert client.put('/api/v1/availability/me', headers=h2, json={
        'slots': [
            {'slot_date': '2027-05-20', 'slot_time': '10:00', 'is_available': True},
            {'slot_date': '2027-05-20', 'slot_time': '10:30', 'is_available': False},
        ],
    }).status_code == 200
    assert client.post('/api/v1/meetings', headers=h1, json={
        'person_id': p2['id'], 'starts_at': '2027-05-20T10:30:00+03:00', 'location': 'Партнёринг', 'title': 'Unavailable',
    }).status_code == 409

    # 4. Atomic server-side table allocation, double-booking guard, available tables query, and cancellation release.
    m1 = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': p2['id'], 'starts_at': '2027-05-20T10:00:00+03:00', 'location': 'Партнёринг', 'title': 'Auto 1',
    })
    assert m1.status_code == 201, m1.text
    assert m1.json()['table_id'] == 'table-1'

    # Participant overlap rejected (409).
    assert client.post('/api/v1/meetings', headers=h1, json={
        'person_id': p3['id'], 'starts_at': '2027-05-20T10:00:00+03:00', 'location': 'Партнёринг', 'title': 'Overlap',
    }).status_code == 409

    # Explicit double-booking of table-1 by another pair rejected (409); unknown table rejected (422).
    assert client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Conflict Table', 'table_id': 'table-1',
    }).status_code == 409
    assert client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-20T10:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Bad Table', 'table_id': 'table-999',
    }).status_code == 422

    # Second distinct pair auto-allocates table-2; available endpoint reflects 18/20 free.
    m2 = client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-20T10:00:00+03:00', 'location': 'Партнёринг', 'title': 'Auto 2',
    })
    assert m2.status_code == 201 and m2.json()['table_id'] == 'table-2'

    avail = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=10:00', headers=h1).json()
    avail_ids = {t['table_id'] for t in avail['items']}
    assert 'table-1' not in avail_ids and 'table-2' not in avail_ids and avail['available_count'] == 18

    # Cancelling m1 frees table-1 immediately.
    assert client.post(f"/api/v1/meetings/{m1.json()['id']}/cancel", headers=h1, json={'reason': 'Reschedule'}).status_code == 200
    avail_after = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=10:00', headers=h1).json()
    assert 'table-1' in {t['table_id'] for t in avail_after['items']} and avail_after['available_count'] == 19

    # 5. Auto-expiry (>24h pending, past-start pending) & auto-completion (past accepted + 30m).
    m_old24 = client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-22T14:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Stale 24h', 'table_id': 'table-10',
    }).json()
    m_past_pend = client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-22T15:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Past Pending', 'table_id': 'table-11',
    }).json()
    m_past_acc = client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-22T16:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Past Accepted', 'table_id': 'table-12',
    }).json()
    assert client.patch(f"/api/v1/meetings/{m_past_acc['id']}", headers=h4, json={'status': 'accepted'}).status_code == 200

    now_utc = datetime.now(timezone.utc)
    with m.db() as c:
        c.execute('UPDATE meetings SET created_at=? WHERE id=?', ((now_utc - timedelta(hours=25)).isoformat(), m_old24['id']))
        c.execute('UPDATE meetings SET starts_at=? WHERE id=?', ((now_utc - timedelta(hours=1)).isoformat(), m_past_pend['id']))
        c.execute('UPDATE meetings SET starts_at=? WHERE id=?', ((now_utc - timedelta(hours=2)).isoformat(), m_past_acc['id']))

    reconciled = {row['id']: row for row in client.get('/api/v1/meetings', headers=h3).json()}
    assert reconciled[m_old24['id']]['status'] == 'expired'
    assert reconciled[m_old24['id']]['cancel_reason'] == 'request_expired_24h'
    assert reconciled[m_past_pend['id']]['status'] == 'expired'
    assert reconciled[m_past_pend['id']]['cancel_reason'] == 'start_time_passed'
    assert reconciled[m_past_acc['id']]['status'] == 'completed'

    # Expired pending meeting freed table-10 for immediate reuse.
    assert client.post('/api/v1/meetings', headers=h3, json={
        'person_id': p4['id'], 'starts_at': '2027-05-22T14:00:00+03:00',
        'location': 'Партнёринг', 'title': 'Reuse 10', 'table_id': 'table-10',
    }).status_code == 201


# ---------------------------------------------------------------------------
# Matrix #17: Magic-Byte Validation, Forced Attachment Download & Size Limits
# ---------------------------------------------------------------------------

def test_matrix_17_magic_bytes_attachment_disposition_and_size_limits(client, prod_env):
    """Verify blocked unsafe extensions/MIMEs, strict magic-byte validation against spoofing,
    forced Content-Disposition: attachment + sandbox CSP + nosniff, and upload/body size limits."""
    admin_csrf = login_admin(client)
    sent = prod_env['sent_mail']
    p1, h1, _ = create_user(client, admin_csrf, 'File Sender', 'fs1@biotech.invalid', sent)
    p2, h2, _ = create_user(client, admin_csrf, 'File Receiver', 'fs2@biotech.invalid', sent)
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    base = f"/api/v1/chats/{chat['id']}"

    # 1. Dangerous extensions and MIME types rejected with 415.
    for fname, raw, mime in (
        ('xss.html', b'<html><script>alert(1)</script></html>', 'text/html'),
        ('xss.svg', b'<svg onload="alert(1)"/>', 'image/svg+xml'),
        ('code.js', b'alert(1)', 'application/javascript'),
        ('dropper.exe', b'MZ\x90\x00', 'application/octet-stream'),
        ('shell.php', b'<?php echo 1; ?>', 'text/plain'),
        ('run.sh', b'#!/bin/sh\nid\n', 'text/plain'),
    ):
        assert client.post(base + '/files', headers=h1, files={'file': (fname, raw, mime)}).status_code == 415

    # 2. Magic-byte spoofing (HTML/XSS payload masquerading under allowed binary extensions) rejected with 415.
    spoof = b'<html><script>alert(document.domain)</script></html>'
    for fname, mime in (
        ('spoof.pdf', 'application/pdf'),
        ('spoof.png', 'image/png'),
        ('spoof.jpg', 'image/jpeg'),
        ('spoof.webp', 'image/webp'),
        ('spoof.gif', 'image/gif'),
        ('spoof.zip', 'application/zip'),
        ('spoof.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'),
        ('spoof.gz', 'application/gzip'),
        ('spoof.7z', 'application/x-7z-compressed'),
        ('spoof.ogg', 'audio/ogg'),
        ('spoof.wav', 'audio/wav'),
    ):
        assert client.post(base + '/files', headers=h1, files={'file': (fname, spoof, mime)}).status_code == 415, f'Failed to block spoofed {fname}'

    # 3. Valid files accepted, served strictly with Content-Disposition: attachment, nosniff, sandbox CSP, canonical MIME.
    valid_cases = [
        ('report.pdf', b'%PDF-1.7\n1 0 obj<<>>endobj\n%%EOF', 'application/octet-stream', 'application/pdf'),
        ('chart.png', make_png(), 'application/octet-stream', 'image/png'),
        ('archive.zip', b'PK\x03\x04fake-zip-payload', 'application/octet-stream', 'application/zip'),
        ('notes.txt', b'plain biotech notes', 'text/plain', 'text/plain'),
    ]
    for fname, payload, upload_mime, expected_mime in valid_cases:
        up = client.post(base + '/files', headers=h1, files={'file': (fname, payload, upload_mime)})
        assert up.status_code == 201, f'{fname}: {up.text}'
        fid = up.json()['attachment_id']
        assert up.json()['mime'] == expected_mime
        assert client.post(base + '/messages', headers=h1, json={'text': '', 'attachment_ids': [fid]}).status_code == 201
        dl = client.get(f'{base}/files/{fid}', headers=h2)
        assert dl.status_code == 200
        assert dl.content == payload
        assert dl.headers['content-type'].startswith(expected_mime)
        assert dl.headers['content-disposition'].startswith('attachment;')
        assert dl.headers['x-content-type-options'] == 'nosniff'
        assert "default-src 'none'" in dl.headers['content-security-policy'] and 'sandbox' in dl.headers['content-security-policy']
        assert dl.headers['cache-control'] == 'private, no-store'

    # 4. Size limits: >10 MiB on /files (incl. chunked), >4 MiB on /attachments & /profile/avatar, >256 KiB JSON -> 413.
    assert client.post(base + '/files', headers=h1, files={'file': ('huge.txt', b'A' * (m.CHAT_FILE_LIMIT + 1), 'text/plain')}).status_code == 413
    boundary = 'sec-chunk-boundary'
    prefix = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="huge.txt"\r\n'
              'Content-Type: text/plain\r\n\r\n').encode()
    suffix = f'\r\n--{boundary}--\r\n'.encode()
    chunked = client.post(
        base + '/files',
        headers={**h1, 'Content-Type': f'multipart/form-data; boundary={boundary}'},
        content=iter([prefix, b'A' * (m.CHAT_FILE_LIMIT + 65537), suffix]),
    )
    assert chunked.status_code == 413
    assert client.post(base + '/attachments', headers=h1, files={'file': ('big.png', b'B' * (m.AVATAR_LIMIT + 1), 'image/png')}).status_code == 413
    assert client.post('/api/v1/profile/avatar', headers=h1, files={'file': ('big.png', b'B' * (m.AVATAR_LIMIT + 1), 'image/png')}).status_code == 413
    assert client.patch('/api/v1/profile', headers=h1, content=b'{' + b' ' * 262145 + b'}').status_code == 413
