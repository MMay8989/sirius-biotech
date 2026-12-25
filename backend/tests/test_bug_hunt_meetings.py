"""Adversarial logic & concurrency audit suite for meeting booking, table allocation,
availability, rescheduling, acceptance, cancellation, expiry, blocking, and admin
deactivation in backend/main.py.

Created by Phase 1 bug hunter (BUG-MEETINGS). Tests marked with BUG-MTG-XX assert
true production invariants that currently FAIL against backend/main.py and are
intended for Phase 2 BUG-FIXER to resolve to 100% green.
"""
from __future__ import annotations

import concurrent.futures
import importlib.util
import os
import secrets
import sqlite3
import sys
import threading
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import quote

import pytest
from fastapi.testclient import TestClient

BACKEND_DIR = Path(__file__).resolve().parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

_spec = importlib.util.spec_from_file_location('sbs_bug_hunt_meetings_main', BACKEND_DIR / 'main.py')
m = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(m)

MSK = timezone(timedelta(hours=3))


# ---------------------------------------------------------------------------
# Fixtures & Helpers
# ---------------------------------------------------------------------------


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setenv('ADMIN_CODE', secrets.token_urlsafe(32))
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setenv('SBS_TESTING', '1')
    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    db_file = str(tmp_path / 'meetings_audit.sqlite3')
    monkeypatch.setattr(m, 'DB', db_file)
    monkeypatch.setattr(m, 'DB_PATH', db_file)
    with TestClient(m.app) as c:
        yield c


def admin_headers(c: TestClient) -> dict[str, str]:
    resp = c.post('/admin/login', json={'code': os.environ['ADMIN_CODE']})
    assert resp.status_code == 200, resp.text
    return {'X-CSRF-Token': resp.json()['csrf_token']}


def make_participant(
    c: TestClient,
    admin_hdrs: dict[str, str],
    name: str,
    *,
    role: str = 'attendee',
    email: str | None = None,
) -> tuple[dict, dict[str, str], str]:
    with m.db() as conn:
        conn.execute('DELETE FROM rate_limits')
    payload: dict = {'name': name, 'role': role}
    if email:
        payload['recovery_email'] = email
    created = c.post('/admin/api/participants', headers=admin_hdrs, json=payload)
    assert created.status_code == 201, created.text
    body = created.json()
    login = c.post('/api/v1/auth/login', json={'code': body['code']})
    assert login.status_code == 200, login.text
    return body['profile'], {'Authorization': 'Bearer ' + login.json()['access_token']}, body['code']


def disable_tables(c: TestClient, admin_hdrs: dict[str, str], table_ids: list[str]) -> None:
    for tid in table_ids:
        r = c.put(
            f'/admin/api/meeting-tables/{tid}',
            headers=admin_hdrs,
            json={'label': tid, 'is_active': False},
        )
        assert r.status_code == 200, r.text


def book_meeting(
    c: TestClient,
    headers: dict[str, str],
    person_id: str,
    starts_at: str,
    *,
    title: str = 'Partnering 1:1',
    location: str = 'Зона партнёринга',
    table_id: str = '',
):
    body = {
        'person_id': person_id,
        'starts_at': starts_at,
        'location': location,
        'title': title,
    }
    if table_id:
        body['table_id'] = table_id
    return c.post('/api/v1/meetings', headers=headers, json=body)


# ===========================================================================
# 1. SAME-TABLE DOUBLE-BOOKING, CANONICALIZATION & CONCURRENCY RACES
# ===========================================================================


def test_bug_mtg_01_starts_at_canonicalized_across_iso_formats_and_db_unique_index(client):
    """BUG-MTG-01: Different ISO-8601 representations of the EXACT SAME real instant
    (+03:00, Z, .000+03:00, +02:00, +05:45) MUST canonicalize to one uniform format
    (MSK +03:00) before DB insert so:
      1. SQLite partial UNIQUE index `idx_meetings_active_table` cannot be bypassed
         by alternate UTC-offset strings for the same instant.
      2. Explicit same-table collision across ISO formats returns 409.
      3. API responses match `GET /api/v1/meetings/tables/available` canonical format.
    """
    a = admin_headers(client)
    pairs = [
        (make_participant(client, a, f'IsoA{i}'), make_participant(client, a, f'IsoB{i}'))
        for i in range(6)
    ]

    same_instant_formats = [
        '2027-05-20T10:00:00+03:00',
        '2027-05-20T07:00:00Z',
        '2027-05-20T10:00:00.000+03:00',
        '2027-05-20T09:00:00+02:00',
        '2027-05-20T12:45:00+05:45',
    ]
    canonical_expected = '2027-05-20T10:00:00+03:00'

    created = []
    for idx, ts in enumerate(same_instant_formats):
        (p1, h1, _), (p2, _, _) = pairs[idx]
        resp = book_meeting(client, h1, p2['id'], ts, title=f'ISO {idx}')
        assert resp.status_code == 201, resp.text
        created.append(resp.json())

    # 5 distinct pairs at the same instant MUST occupy 5 distinct tables.
    allocated_tables = [item['table_id'] for item in created]
    assert len(set(allocated_tables)) == 5, f'Duplicate table allocation: {allocated_tables}'

    # Explicit collision on table-1 using Z / +02:00 / .000+03:00 MUST return 409.
    (_, h6, _), (p6b, _, _) = pairs[5]
    for ts in ('2027-05-20T07:00:00Z', '2027-05-20T09:00:00+02:00', '2027-05-20T10:00:00.000+03:00'):
        conflict = book_meeting(client, h6, p6b['id'], ts, table_id=created[0]['table_id'])
        assert conflict.status_code == 409, f'Expected 409 for {ts}, got {conflict.status_code}: {conflict.text}'

    # Verify DB-level partial UNIQUE index exists and blocks exact-canonical duplicate.
    with m.db() as conn:
        idx_row = conn.execute(
            "SELECT sql FROM sqlite_master WHERE type='index' AND name='idx_meetings_active_table'"
        ).fetchone()
        assert idx_row is not None and 'UNIQUE' in idx_row['sql'].upper()

        with pytest.raises(sqlite3.IntegrityError):
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,table_id,created_at) "
                "VALUES(?,?,?,?,?,?,?,?,?)",
                (
                    'dup-canonical-test',
                    pairs[5][0][0]['id'],
                    pairs[5][1][0]['id'],
                    created[0]['starts_at'],
                    'Партнёринг',
                    'Dup',
                    'pending',
                    created[0]['table_id'],
                    datetime.now(timezone.utc).isoformat(),
                ),
            )

    # CRITICAL INVARIANT (BUG-MTG-01): Every created meeting MUST have canonical MSK starts_at,
    # NOT raw '+00:00' / '+02:00' / '+05:45' strings that silently bypass idx_meetings_active_table!
    stored_starts = [item['starts_at'] for item in created]
    assert all(ts == canonical_expected for ts in stored_starts), (
        f'BUG-MTG-01: starts_at not canonicalized to {canonical_expected!r}; stored={stored_starts!r}'
    )


def test_bug_mtg_01_get_meetings_chronological_order_with_mixed_timezones(client):
    """BUG-MTG-01: GET /api/v1/meetings uses `ORDER BY starts_at`. When meetings are
    stored with mixed timezone offsets (e.g. Z vs +03:00), lexicographical sorting
    returns LATER meetings BEFORE EARLIER meetings (and even on the wrong calendar date).
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'OrderOwner')
    peers = [make_participant(client, a, f'OrderPeer{i}')[0] for i in range(4)]

    # True chronological order (UTC):
    #   m0: 2027-05-20 00:00+03:00  (2027-05-19 21:00Z)
    #   m1: 2027-05-19 22:00Z       (2027-05-20 01:00+03:00 — 1h AFTER m0!)
    #   m2: 2027-05-20 10:00+03:00  (2027-05-20 07:00Z)
    #   m3: 2027-05-20 08:00Z       (2027-05-20 11:00+03:00 — 1h AFTER m2!)
    slots = [
        ('m2', '2027-05-20T10:00:00+03:00'),
        ('m3', '2027-05-20T08:00:00Z'),
        ('m0', '2027-05-20T00:00:00+03:00'),
        ('m1', '2027-05-19T22:00:00Z'),
    ]
    for idx, (label, ts) in enumerate(slots):
        r = book_meeting(client, h1, peers[idx]['id'], ts, title=label)
        assert r.status_code == 201, r.text

    listed = client.get('/api/v1/meetings', headers=h1).json()
    titles = [row['title'] for row in listed]
    parsed_utc = [datetime.fromisoformat(row['starts_at']).astimezone(timezone.utc) for row in listed]
    assert parsed_utc == sorted(parsed_utc), (
        f'BUG-MTG-01: GET /api/v1/meetings returned out-of-order meetings: '
        f'{[(r["title"], r["starts_at"]) for r in listed]}'
    )
    assert titles == ['m0', 'm1', 'm2', 'm3']


def test_bug_mtg_01_counter_meeting_canonicalizes_starts_at(client):
    """BUG-MTG-01: Rescheduling via POST /api/v1/meetings/{id}/counter with a UTC `Z`
    timestamp MUST canonicalize starts_at to MSK (+03:00) before DB insert.
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'CounterCanon1')
    p2, h2, _ = make_participant(client, a, 'CounterCanon2')

    orig = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert orig.status_code == 201
    counter = client.post(
        f"/api/v1/meetings/{orig.json()['id']}/counter",
        headers=h2,
        json={
            'starts_at': '2027-05-20T08:00:00Z',
            'location': 'Партнёринг',
            'title': 'Rescheduled in UTC',
        },
    )
    assert counter.status_code == 201, counter.text
    assert counter.json()['starts_at'] == '2027-05-20T11:00:00+03:00', (
        f"BUG-MTG-01: counter stored non-canonical starts_at={counter.json()['starts_at']!r}"
    )


def test_concurrent_ten_pairs_competing_for_five_tables_mixed_iso_formats(client):
    """Real ThreadPoolExecutor race: 10 simultaneous pairs compete for ONLY 5 active tables
    at the exact same real slot using mixed ISO formats (+03:00, Z, .000+03:00, +02:00).
    Exactly 5 must succeed with 5 distinct table_ids; 5 must get 409; 0 errors/500s.
    """
    a = admin_headers(client)
    disable_tables(client, a, [f'table-{i}' for i in range(6, 21)])

    pairs = [
        (make_participant(client, a, f'RaceA{i}'), make_participant(client, a, f'RaceB{i}'))
        for i in range(10)
    ]
    iso_variants = [
        '2027-05-20T10:00:00+03:00',
        '2027-05-20T07:00:00Z',
        '2027-05-20T10:00:00.000+03:00',
        '2027-05-20T09:00:00+02:00',
        '2027-05-20T07:00:00+00:00',
    ]

    barrier = threading.Barrier(10)

    def worker(idx: int):
        (_, h1, _), (p2, _, _) = pairs[idx]
        barrier.wait(timeout=10)
        r = book_meeting(client, h1, p2['id'], iso_variants[idx % len(iso_variants)], title=f'Race {idx}')
        return r.status_code, r.json() if r.headers.get('content-type', '').startswith('application/json') else r.text

    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as ex:
        results = list(ex.map(worker, range(10)))

    statuses = [code for code, _ in results]
    assert statuses.count(201) == 5, f'Expected 5x201, got {statuses}: {results}'
    assert statuses.count(409) == 5, f'Expected 5x409, got {statuses}: {results}'

    created_tables = [body['table_id'] for code, body in results if code == 201]
    assert sorted(created_tables) == ['table-1', 'table-2', 'table-3', 'table-4', 'table-5']

    # Available tables endpoint must accurately report 0 free out of 5 active.
    avail = client.get(
        '/api/v1/meetings/tables/available?date=2027-05-20&time=10:00',
        headers=pairs[0][0][1],
    ).json()
    assert avail['available_count'] == 0 and avail['total_active'] == 5 and avail['items'] == []


def test_concurrent_explicit_same_table_race_mixed_iso_formats(client):
    """Real ThreadPoolExecutor race: 6 simultaneous pairs request the EXACT SAME explicit
    table_id='table-1' at the same real instant in mixed ISO formats.
    Exactly 1 must win (201) and 5 must get 409.
    """
    a = admin_headers(client)
    pairs = [
        (make_participant(client, a, f'SameTblA{i}'), make_participant(client, a, f'SameTblB{i}'))
        for i in range(6)
    ]
    iso_variants = [
        '2027-05-20T14:00:00+03:00',
        '2027-05-20T11:00:00Z',
        '2027-05-20T14:00:00.000+03:00',
        '2027-05-20T13:00:00+02:00',
        '2027-05-20T11:00:00+00:00',
        '2027-05-20T16:45:00+05:45',
    ]
    barrier = threading.Barrier(6)

    def worker(idx: int):
        (_, h1, _), (p2, _, _) = pairs[idx]
        barrier.wait(timeout=10)
        r = book_meeting(client, h1, p2['id'], iso_variants[idx], title=f'Tbl1 {idx}', table_id='table-1')
        return r.status_code, r.text

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as ex:
        results = list(ex.map(worker, range(6)))

    statuses = [code for code, _ in results]
    assert statuses.count(201) == 1, f'Expected 1x201, got {results}'
    assert statuses.count(409) == 5, f'Expected 5x409, got {results}'

    with m.db() as conn:
        active_on_t1 = conn.execute(
            "SELECT COUNT(*) FROM meetings WHERE table_id='table-1' AND status IN ('pending','accepted')"
        ).fetchone()[0]
        assert active_on_t1 == 1


# ===========================================================================
# 2. PARTICIPANT DOUBLE-BOOKING & SELF-BOOKING
# ===========================================================================


def test_participant_self_booking_and_double_booking_same_and_cross_tz(client):
    """Self-booking must fail (422); requester/recipient double-booking at the same
    slot (including across ISO timezone formats) and accepting two overlapping
    meetings must ALWAYS fail (409).
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'Alice')
    p2, h2, _ = make_participant(client, a, 'Bob')
    p3, h3, _ = make_participant(client, a, 'Carol')

    # Self-booking rejected (422).
    assert book_meeting(client, h1, p1['id'], '2027-05-20T10:00:00+03:00').status_code == 422

    # Alice books Bob at 10:00 MSK, Bob accepts.
    m1 = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert m1.status_code == 201
    m1_id = m1.json()['id']
    assert client.patch(f'/api/v1/meetings/{m1_id}', headers=h2, json={'status': 'accepted'}).status_code == 200

    # Alice cannot book Carol at same instant in +03:00, Z, or .000+03:00.
    for ts in ('2027-05-20T10:00:00+03:00', '2027-05-20T07:00:00Z', '2027-05-20T10:00:00.000+03:00'):
        assert book_meeting(client, h1, p3['id'], ts).status_code == 409
        assert book_meeting(client, h3, p1['id'], ts).status_code == 409
        assert book_meeting(client, h3, p2['id'], ts).status_code == 409

    # Even if a legacy pending meeting with Carol exists in DB at the same slot,
    # Alice CANNOT accept it while already having an accepted meeting with Bob.
    with m.db() as conn:
        conn.execute(
            "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,table_id,created_at) "
            "VALUES(?,?,?,?,?,?,?,?,?)",
            (
                'legacy-overlap-carol',
                p3['id'],
                p1['id'],
                '2027-05-20T10:00:00+03:00',
                'Партнёринг',
                'Conflicting Invite',
                'pending',
                'table-9',
                datetime.now(timezone.utc).isoformat(),
            ),
        )
    accept_conflict = client.patch(
        '/api/v1/meetings/legacy-overlap-carol', headers=h1, json={'status': 'accepted'}
    )
    assert accept_conflict.status_code == 409, accept_conflict.text


def test_concurrent_participant_double_booking_requester_and_recipient_races(client):
    """Real ThreadPoolExecutor races:
      - One requester simultaneously inviting 6 peers at the exact same instant.
      - 6 requesters simultaneously inviting the exact same recipient at the same instant.
    In both cases: EXACTLY 1 succeeds (201) and 5 fail (409).
    """
    a = admin_headers(client)
    hub, h_hub, _ = make_participant(client, a, 'HubUser')
    spokes = [make_participant(client, a, f'Spoke{i}') for i in range(6)]
    iso_variants = [
        '2027-05-21T10:00:00+03:00',
        '2027-05-21T07:00:00Z',
        '2027-05-21T10:00:00.000+03:00',
        '2027-05-21T09:00:00+02:00',
        '2027-05-21T07:00:00+00:00',
        '2027-05-21T10:00:00+03:00',
    ]

    # Race A: HubUser simultaneously invites 6 spokes at 10:00 MSK.
    b1 = threading.Barrier(6)

    def req_race(idx: int):
        b1.wait(timeout=10)
        return book_meeting(client, h_hub, spokes[idx][0]['id'], iso_variants[idx]).status_code

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as ex:
        res_a = list(ex.map(req_race, range(6)))
    assert res_a.count(201) == 1 and res_a.count(409) == 5, f'Requester race failed: {res_a}'

    # Race B: 6 spokes simultaneously invite HubUser at 11:00 MSK.
    b2 = threading.Barrier(6)
    iso_variants_11 = [
        '2027-05-21T11:00:00+03:00',
        '2027-05-21T08:00:00Z',
        '2027-05-21T11:00:00.000+03:00',
        '2027-05-21T10:00:00+02:00',
        '2027-05-21T08:00:00+00:00',
        '2027-05-21T11:00:00+03:00',
    ]

    def rec_race(idx: int):
        b2.wait(timeout=10)
        return book_meeting(client, spokes[idx][1], hub['id'], iso_variants_11[idx]).status_code

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as ex:
        res_b = list(ex.map(rec_race, range(6)))
    assert res_b.count(201) == 1 and res_b.count(409) == 5, f'Recipient race failed: {res_b}'


# ===========================================================================
# 3. RESCHEDULE (/counter) & ACCEPT (PATCH) TABLE & SLOT INVARIANTS
# ===========================================================================


def test_counter_reschedule_checks_new_slot_table_and_availability_and_frees_old_table(client):
    """Counter-offer rescheduling MUST validate participant availability, participant
    overlap, and table availability at the NEW slot, preserve original meeting & table
    on failure, and immediately release the OLD table on success.
    """
    a = admin_headers(client)
    disable_tables(client, a, [f'table-{i}' for i in range(3, 21)])  # Only table-1 and table-2 active

    p1, h1, _ = make_participant(client, a, 'ReschedA')
    p2, h2, _ = make_participant(client, a, 'ReschedB')
    p3, h3, _ = make_participant(client, a, 'Filler1A')
    p4, h4, _ = make_participant(client, a, 'Filler1B')
    p5, h5, _ = make_participant(client, a, 'Filler2A')
    p6, h6, _ = make_participant(client, a, 'Filler2B')

    # p1 marks 10:00 and 14:00 available, 12:00 unavailable.
    assert client.put(
        '/api/v1/availability/me',
        headers=h1,
        json={
            'slots': [
                {'slot_date': '2027-05-20', 'slot_time': '10:00', 'is_available': True},
                {'slot_date': '2027-05-20', 'slot_time': '12:00', 'is_available': False},
                {'slot_date': '2027-05-20', 'slot_time': '13:00', 'is_available': True},
                {'slot_date': '2027-05-20', 'slot_time': '14:00', 'is_available': True},
            ]
        },
    ).status_code == 200

    # Original meeting at 10:00 gets table-1.
    orig = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert orig.status_code == 201 and orig.json()['table_id'] == 'table-1'
    orig_id = orig.json()['id']

    # 1) Counter to p1's unavailable slot 12:00 -> 409, original still pending on table-1.
    r_unavail = client.post(
        f'/api/v1/meetings/{orig_id}/counter',
        headers=h2,
        json={'starts_at': '2027-05-20T12:00:00+03:00', 'location': 'Партнёринг', 'title': 'Unavail'},
    )
    assert r_unavail.status_code == 409

    # 2) Fill ALL active tables at 13:00 (table-1 and table-2) -> counter to 13:00 fails with 409.
    assert book_meeting(client, h3, p4['id'], '2027-05-20T13:00:00+03:00', table_id='table-1').status_code == 201
    assert book_meeting(client, h5, p6['id'], '2027-05-20T13:00:00+03:00', table_id='table-2').status_code == 201
    r_full = client.post(
        f'/api/v1/meetings/{orig_id}/counter',
        headers=h2,
        json={'starts_at': '2027-05-20T13:00:00+03:00', 'location': 'Партнёринг', 'title': 'NoTables'},
    )
    assert r_full.status_code == 409

    # Verify original meeting is STILL pending and STILL holds table-1 at 10:00.
    orig_still = next(r for r in client.get('/api/v1/meetings', headers=h1).json() if r['id'] == orig_id)
    assert orig_still['status'] == 'pending' and orig_still['table_id'] == 'table-1'

    # 3) Book table-1 at 14:00 by another pair; counter to 14:00 with auto-alloc gets table-2 and frees table-1 @ 10:00!
    assert book_meeting(client, h3, p4['id'], '2027-05-20T14:00:00+03:00', table_id='table-1').status_code == 201
    r_ok = client.post(
        f'/api/v1/meetings/{orig_id}/counter',
        headers=h2,
        json={'starts_at': '2027-05-20T14:00:00+03:00', 'location': 'Партнёринг', 'title': 'Moved'},
    )
    assert r_ok.status_code == 201 and r_ok.json()['table_id'] == 'table-2'

    # OLD table-1 at 10:00 MUST now be immediately free in available endpoint AND bookable!
    avail_10 = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=10:00', headers=h3).json()
    assert {t['table_id'] for t in avail_10['items']} == {'table-1', 'table-2'}
    rebook_old = book_meeting(client, h5, p6['id'], '2027-05-20T10:00:00+03:00', table_id='table-1')
    assert rebook_old.status_code == 201 and rebook_old.json()['table_id'] == 'table-1'


def test_concurrent_double_counter_race_on_same_pending_meeting(client):
    """Real ThreadPoolExecutor race: owner and invitee simultaneously counter-offer
    the exact same pending meeting. Exactly 1 must succeed (201) and 1 must get 409.
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'DblCounter1')
    p2, h2, _ = make_participant(client, a, 'DblCounter2')

    orig = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert orig.status_code == 201
    mid = orig.json()['id']

    barrier = threading.Barrier(2)

    def do_counter(args):
        hdrs, new_ts = args
        barrier.wait(timeout=10)
        r = client.post(
            f'/api/v1/meetings/{mid}/counter',
            headers=hdrs,
            json={'starts_at': new_ts, 'location': 'Партнёринг', 'title': 'Race counter'},
        )
        return r.status_code, r.text

    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as ex:
        results = list(
            ex.map(
                do_counter,
                [(h1, '2027-05-20T11:00:00+03:00'), (h2, '2027-05-20T12:00:00+03:00')],
            )
        )

    statuses = [code for code, _ in results]
    assert sorted(statuses) == [201, 409], f'Double counter race broken: {results}'
    active = [row for row in client.get('/api/v1/meetings', headers=h1).json() if row['status'] == 'pending']
    assert len(active) == 1


def test_two_pending_meetings_accept_with_one_free_table_sequential_and_concurrent(client):
    """If two pending meetings (e.g. legacy/seeded table_id='') share a requested slot
    and only 1 active table is free, accepting both MUST allocate the table to exactly 1
    and return clean 409 Conflict to the second (NEVER share table_id). When 2 tables
    are free, both get distinct table_ids.
    """
    a = admin_headers(client)
    disable_tables(client, a, [f'table-{i}' for i in range(2, 21)])  # ONLY table-1 active

    p1, h1, _ = make_participant(client, a, 'Pend1A')
    p2, h2, _ = make_participant(client, a, 'Pend1B')
    p3, h3, _ = make_participant(client, a, 'Pend2A')
    p4, h4, _ = make_participant(client, a, 'Pend2B')

    now_iso = datetime.now(timezone.utc).isoformat()
    with m.db() as conn:
        for mid, own, per in (('pend-slot-1', p1['id'], p2['id']), ('pend-slot-2', p3['id'], p4['id'])):
            conn.execute(
                "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,table_id,created_at) "
                "VALUES(?,?,?,?,?,?,?,?,?)",
                (mid, own, per, '2027-05-20T10:00:00+03:00', 'Партнёринг', mid, 'pending', '', now_iso),
            )

    # Concurrent accept race when ONLY 1 table exists.
    barrier = threading.Barrier(2)

    def accept_worker(args):
        mid, hdrs = args
        barrier.wait(timeout=10)
        r = client.patch(f'/api/v1/meetings/{mid}', headers=hdrs, json={'status': 'accepted'})
        return r.status_code, r.json() if r.headers.get('content-type', '').startswith('application/json') else r.text

    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as ex:
        results = list(ex.map(accept_worker, [('pend-slot-1', h2), ('pend-slot-2', h4)]))

    statuses = sorted(code for code, _ in results)
    assert statuses == [200, 409], f'Expected [200, 409] with 1 free table, got {results}'
    winner = next(body for code, body in results if code == 200)
    assert winner['table_id'] == 'table-1'

    # Now re-enable table-2 and accept the losing pending meeting -> MUST succeed with table-2!
    assert client.put(
        '/admin/api/meeting-tables/table-2',
        headers=a,
        json={'label': 'Стол 2', 'is_active': True},
    ).status_code == 200
    loser_id, loser_hdrs = ('pend-slot-2', h4) if winner['id'] == 'pend-slot-1' else ('pend-slot-1', h2)
    second = client.patch(f'/api/v1/meetings/{loser_id}', headers=loser_hdrs, json={'status': 'accepted'})
    assert second.status_code == 200, second.text
    assert second.json()['table_id'] == 'table-2'


def test_bug_mtg_05_booking_and_counter_reject_past_slots_during_live_summit(client, monkeypatch):
    """BUG-MTG-05: During an active summit (SBS_FORUM_START <= today <= SBS_FORUM_END),
    validate_meeting_slot NEVER checks `starts_at > now`. As a result, booking or
    counter-offering an ALREADY-ELAPSED slot succeeds with 201 Created, creates a
    phantom pending meeting, sends notifications, and cancels the valid original on
    counter-offer!
    """
    today_msk = datetime.now(MSK).date()
    yesterday_msk = today_msk - timedelta(days=1)
    tomorrow_msk = today_msk + timedelta(days=1)
    monkeypatch.setenv('SBS_FORUM_START', yesterday_msk.isoformat())
    monkeypatch.setenv('SBS_FORUM_END', tomorrow_msk.isoformat())

    past_slot = f'{yesterday_msk.isoformat()}T10:00:00+03:00'
    future_slot = f'{tomorrow_msk.isoformat()}T10:00:00+03:00'

    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'LivePast1')
    p2, h2, _ = make_participant(client, a, 'LivePast2')

    # Direct booking in the past MUST be rejected (422), NOT 201!
    r_past = book_meeting(client, h1, p2['id'], past_slot, title='Already elapsed')
    assert r_past.status_code == 422, (
        f'BUG-MTG-05: Booking an already-elapsed past slot returned {r_past.status_code}: {r_past.text}'
    )

    # Valid future booking succeeds, then countering it to an elapsed past slot MUST fail (422)
    # and preserve the valid pending meeting!
    r_future = book_meeting(client, h1, p2['id'], future_slot, title='Valid future')
    assert r_future.status_code == 201, r_future.text
    fid = r_future.json()['id']

    r_counter_past = client.post(
        f'/api/v1/meetings/{fid}/counter',
        headers=h2,
        json={'starts_at': past_slot, 'location': 'Партнёринг', 'title': 'Counter to past'},
    )
    assert r_counter_past.status_code == 422, (
        f'BUG-MTG-05: Counter to past slot returned {r_counter_past.status_code}: {r_counter_past.text}'
    )
    row_after = next(r for r in client.get('/api/v1/meetings', headers=h1).json() if r['id'] == fid)
    assert row_after['status'] == 'pending'


# ===========================================================================
# 4. TABLE RELEASE ON CANCEL / DECLINE / EXPIRY / BLOCK / DELETION / DEACTIVATION
# ===========================================================================


def test_table_release_on_cancel_decline_delete_and_24h_expiry_reflected_in_available(client):
    """After withdraw (PATCH cancelled), decline (PATCH declined), accepted cancel
    (PATCH / POST /cancel / DELETE), and >24h pending expiry, the freed (table_id, starts_at)
    must immediately appear in GET /api/v1/meetings/tables/available and be rebookable.
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'RelA')
    p2, h2, _ = make_participant(client, a, 'RelB')
    p3, h3, _ = make_participant(client, a, 'RelC')
    p4, h4, _ = make_participant(client, a, 'RelD')

    slot = '2027-05-20T15:00:00+03:00'

    def avail_ids():
        d = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=15:00', headers=h3).json()
        return {t['table_id'] for t in d['items']}, d['available_count']

    # 1) Owner withdraws pending via PATCH status=cancelled
    m1 = book_meeting(client, h1, p2['id'], slot, table_id='table-1').json()
    ids, cnt = avail_ids()
    assert 'table-1' not in ids and cnt == 19
    assert client.patch(f"/api/v1/meetings/{m1['id']}", headers=h1, json={'status': 'cancelled'}).status_code == 200
    ids, cnt = avail_ids()
    assert 'table-1' in ids and cnt == 20

    # 2) Invitee declines pending via PATCH status=declined
    m2 = book_meeting(client, h1, p2['id'], slot, table_id='table-1').json()
    assert client.patch(
        f"/api/v1/meetings/{m2['id']}", headers=h2, json={'status': 'declined', 'reason': 'Занят'}
    ).status_code == 200
    ids, cnt = avail_ids()
    assert 'table-1' in ids and cnt == 20

    # 3) Accepted meeting cancelled via DELETE /api/v1/meetings/{id}
    m3 = book_meeting(client, h1, p2['id'], slot, table_id='table-1').json()
    assert client.patch(f"/api/v1/meetings/{m3['id']}", headers=h2, json={'status': 'accepted'}).status_code == 200
    assert 'table-1' not in avail_ids()[0]
    assert client.delete(f"/api/v1/meetings/{m3['id']}", headers=h1).status_code == 200
    ids, cnt = avail_ids()
    assert 'table-1' in ids and cnt == 20

    # 4) >24h pending expiry frees table-1 immediately for GET available and rebooking
    m4 = book_meeting(client, h1, p2['id'], slot, table_id='table-1').json()
    assert 'table-1' not in avail_ids()[0]
    with m.db() as conn:
        conn.execute(
            'UPDATE meetings SET created_at=? WHERE id=?',
            ((datetime.now(timezone.utc) - timedelta(hours=25)).isoformat(), m4['id']),
        )
    ids, cnt = avail_ids()
    assert 'table-1' in ids and cnt == 20
    rebook = book_meeting(client, h3, p4['id'], slot, table_id='table-1')
    assert rebook.status_code == 201 and rebook.json()['table_id'] == 'table-1'


def test_bug_mtg_06_reconcile_expiry_persisted_not_rolled_back_on_patch_and_counter_409(client):
    """BUG-MTG-06: In patch_meeting and counter_meeting, reconcile_meeting_statuses(c)
    updates expired rows to status='expired', then the handler raises fail(409) INSIDE
    `with db() as c:`, which triggers `conn.rollback()` and REVERTS the meeting back
    to `status='pending'` in SQLite!
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'ExpRollA')
    p2, h2, _ = make_participant(client, a, 'ExpRollB')

    m1 = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00', table_id='table-7').json()
    m2 = book_meeting(client, h1, p2['id'], '2027-05-20T11:00:00+03:00', table_id='table-8').json()

    old_ts = (datetime.now(timezone.utc) - timedelta(hours=25)).isoformat()
    with m.db() as conn:
        conn.execute('UPDATE meetings SET created_at=? WHERE id IN (?,?)', (old_ts, m1['id'], m2['id']))

    # PATCH accept on expired m1 returns 409, AND MUST persist status='expired' in DB.
    r_patch = client.patch(f"/api/v1/meetings/{m1['id']}", headers=h2, json={'status': 'accepted'})
    assert r_patch.status_code == 409
    with m.db() as conn:
        s1 = conn.execute('SELECT status FROM meetings WHERE id=?', (m1['id'],)).fetchone()['status']
    assert s1 == 'expired', f'BUG-MTG-06: PATCH 409 rolled back expiry; DB status is still {s1!r}!'

    # POST /counter on expired m2 returns 409, AND MUST persist status='expired' in DB.
    r_counter = client.post(
        f"/api/v1/meetings/{m2['id']}/counter",
        headers=h2,
        json={'starts_at': '2027-05-20T12:00:00+03:00', 'location': 'Партнёринг', 'title': 'Late counter'},
    )
    assert r_counter.status_code == 409
    with m.db() as conn:
        s2 = conn.execute('SELECT status FROM meetings WHERE id=?', (m2['id'],)).fetchone()['status']
    assert s2 == 'expired', f'BUG-MTG-06: counter 409 rolled back expiry; DB status is still {s2!r}!'


def test_table_release_on_block_and_self_or_admin_account_deletion(client):
    """Future pending & accepted meetings are cancelled and their tables immediately
    released on user block, self account deletion, and admin account deletion.
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'BlkA', email='blka@example.org')
    p2, h2, _ = make_participant(client, a, 'BlkB', email='blkb@example.org')
    p3, h3, _ = make_participant(client, a, 'BlkC', email='blkc@example.org')
    p4, h4, _ = make_participant(client, a, 'BlkD', email='blkd@example.org')

    # Block releases table-1 (pending) and table-2 (accepted).
    mp = book_meeting(client, h1, p2['id'], '2027-05-21T10:00:00+03:00', table_id='table-1').json()
    ma = book_meeting(client, h2, p1['id'], '2027-05-21T11:00:00+03:00', table_id='table-2').json()
    assert client.patch(f"/api/v1/meetings/{ma['id']}", headers=h1, json={'status': 'accepted'}).status_code == 200
    assert client.post(f"/api/v1/blocks/{p2['id']}", headers=h1).status_code == 201

    avail_10 = client.get('/api/v1/meetings/tables/available?date=2027-05-21&time=10:00', headers=h3).json()
    avail_11 = client.get('/api/v1/meetings/tables/available?date=2027-05-21&time=11:00', headers=h3).json()
    assert 'table-1' in {t['table_id'] for t in avail_10['items']}
    assert 'table-2' in {t['table_id'] for t in avail_11['items']}
    assert book_meeting(client, h3, p4['id'], '2027-05-21T10:00:00+03:00', table_id='table-1').status_code == 201
    assert book_meeting(client, h3, p4['id'], '2027-05-21T11:00:00+03:00', table_id='table-2').status_code == 201

    # Self account deletion releases table-3.
    ms = book_meeting(client, h1, p3['id'], '2027-05-21T12:00:00+03:00', table_id='table-3').json()
    assert client.patch(f"/api/v1/meetings/{ms['id']}", headers=h3, json={'status': 'accepted'}).status_code == 200
    del_req = client.post('/api/v1/me/delete-request', headers=h1)
    assert del_req.status_code == 200
    assert client.post('/api/v1/me/delete-confirm', headers=h1, json={'code': del_req.json()['demo_code']}).status_code == 200
    avail_12 = client.get('/api/v1/meetings/tables/available?date=2027-05-21&time=12:00', headers=h3).json()
    assert 'table-3' in {t['table_id'] for t in avail_12['items']}
    assert book_meeting(client, h3, p4['id'], '2027-05-21T12:00:00+03:00', table_id='table-3').status_code == 201

    # Admin account deletion releases table-4.
    madm = book_meeting(client, h2, p3['id'], '2027-05-21T13:00:00+03:00', table_id='table-4').json()
    assert client.patch(f"/api/v1/meetings/{madm['id']}", headers=h3, json={'status': 'accepted'}).status_code == 200
    assert client.delete(f"/admin/api/participants/{p2['id']}", headers=a).status_code == 200
    avail_13 = client.get('/api/v1/meetings/tables/available?date=2027-05-21&time=13:00', headers=h3).json()
    assert 'table-4' in {t['table_id'] for t in avail_13['items']}
    assert book_meeting(client, h3, p4['id'], '2027-05-21T13:00:00+03:00', table_id='table-4').status_code == 201


def test_bug_mtg_04_ongoing_accepted_meeting_cancelled_and_table_freed_on_block_and_delete(client):
    """BUG-MTG-04: _cancel_meetings_for_person and _cancel_meetings_between check
    `starts > now_utc` instead of `starts + 30 min > now_utc`. When an accepted meeting
    is currently IN PROGRESS (starts_at <= now < starts_at + 30m), blocking or deleting
    the participant leaves status='accepted' and keeps the table occupied!
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'OngoingA')
    p2, h2, _ = make_participant(client, a, 'OngoingB')
    p3, h3, _ = make_participant(client, a, 'OngoingC')
    p4, h4, _ = make_participant(client, a, 'OngoingD')

    ongoing_start = (datetime.now(MSK) - timedelta(minutes=10)).replace(microsecond=0).isoformat()
    q_ts = quote(ongoing_start, safe='')

    # 1) Ongoing accepted meeting on table-5 between p1 & p2, then p1 blocks p2.
    m_blk = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00', table_id='table-5').json()
    assert client.patch(f"/api/v1/meetings/{m_blk['id']}", headers=h2, json={'status': 'accepted'}).status_code == 200
    with m.db() as conn:
        conn.execute('UPDATE meetings SET starts_at=? WHERE id=?', (ongoing_start, m_blk['id']))

    # Confirm table-5 is currently occupied before block.
    before_blk = {
        t['table_id']: t['available']
        for t in client.get(f'/api/v1/meeting-tables?starts_at={q_ts}', headers=h3).json()['items']
    }
    assert before_blk['table-5'] is False

    assert client.post(f"/api/v1/blocks/{p2['id']}", headers=h1).status_code == 201

    with m.db() as conn:
        row_blk = conn.execute('SELECT status, cancel_reason FROM meetings WHERE id=?', (m_blk['id'],)).fetchone()
    assert row_blk['status'] == 'cancelled', (
        f"BUG-MTG-04: Ongoing accepted meeting was NOT cancelled on user block (status={row_blk['status']!r})"
    )
    after_blk = {
        t['table_id']: t['available']
        for t in client.get(f'/api/v1/meeting-tables?starts_at={q_ts}', headers=h3).json()['items']
    }
    assert after_blk['table-5'] is True, 'BUG-MTG-04: table-5 still occupied after blocking during ongoing meeting'

    # 2) Ongoing accepted meeting on table-6 between p3 & p4, then p3 is deleted by admin.
    m_del = book_meeting(client, h3, p4['id'], '2027-05-20T11:00:00+03:00', table_id='table-6').json()
    assert client.patch(f"/api/v1/meetings/{m_del['id']}", headers=h4, json={'status': 'accepted'}).status_code == 200
    with m.db() as conn:
        conn.execute('UPDATE meetings SET starts_at=? WHERE id=?', (ongoing_start, m_del['id']))

    assert client.delete(f"/admin/api/participants/{p3['id']}", headers=a).status_code == 200

    with m.db() as conn:
        row_del = conn.execute('SELECT status, cancel_reason FROM meetings WHERE id=?', (m_del['id'],)).fetchone()
    assert row_del['status'] == 'cancelled', (
        f"BUG-MTG-04: Ongoing accepted meeting was NOT cancelled on account deletion (status={row_del['status']!r})"
    )
    after_del = {
        t['table_id']: t['available']
        for t in client.get(f'/api/v1/meeting-tables?starts_at={q_ts}', headers=h4).json()['items']
    }
    assert after_del['table-6'] is True, 'BUG-MTG-04: table-6 still occupied after deleting account during ongoing meeting'


def test_bug_mtg_03_admin_participant_deactivation_cancels_meetings_frees_tables_and_blocks_accept_counter(client):
    """BUG-MTG-03: PATCH /admin/api/participants/{pid} with `active=False` revokes the
    user's tokens (so they can never cancel their own meetings) but DOES NOT cancel
    their pending/accepted meetings or release their tables. Furthermore, neither
    PATCH /api/v1/meetings/{id} (accept) nor POST /api/v1/meetings/{id}/counter checks
    that the peer is still active=1 AND deleted=0!
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'DeactTarget')
    p2, h2, _ = make_participant(client, a, 'DeactPeer1')
    p3, h3, _ = make_participant(client, a, 'DeactPeer2')
    p4, h4, _ = make_participant(client, a, 'DeactOther')

    mp = book_meeting(client, h1, p2['id'], '2027-05-22T10:00:00+03:00', table_id='table-1').json()
    ma = book_meeting(client, h3, p1['id'], '2027-05-22T11:00:00+03:00', table_id='table-2').json()
    assert client.patch(f"/api/v1/meetings/{ma['id']}", headers=h1, json={'status': 'accepted'}).status_code == 200

    # Admin deactivates p1 (closes access).
    assert client.patch(f"/admin/api/participants/{p1['id']}", headers=a, json={'active': False}).status_code == 200

    # 1) Both meetings MUST be cancelled and tables immediately released!
    with m.db() as conn:
        sp = conn.execute('SELECT status FROM meetings WHERE id=?', (mp['id'],)).fetchone()['status']
        sa = conn.execute('SELECT status FROM meetings WHERE id=?', (ma['id'],)).fetchone()['status']
    assert sp == 'cancelled' and sa == 'cancelled', (
        f'BUG-MTG-03: Deactivating participant left meetings active (pending={sp!r}, accepted={sa!r})'
    )

    avail_10 = client.get('/api/v1/meetings/tables/available?date=2027-05-22&time=10:00', headers=h4).json()
    avail_11 = client.get('/api/v1/meetings/tables/available?date=2027-05-22&time=11:00', headers=h4).json()
    assert 'table-1' in {t['table_id'] for t in avail_10['items']}, 'BUG-MTG-03: table-1 still locked by deactivated user'
    assert 'table-2' in {t['table_id'] for t in avail_11['items']}, 'BUG-MTG-03: table-2 still locked by deactivated user'

    # 2) Defense-in-depth: even if a pending row referencing an inactive user exists in DB,
    #    accepting or counter-offering it MUST be rejected (NOT 200 / 201)!
    now_iso = datetime.now(timezone.utc).isoformat()
    with m.db() as conn:
        conn.execute(
            "INSERT INTO meetings(id,owner_id,person_id,starts_at,location,title,status,table_id,created_at) "
            "VALUES(?,?,?,?,?,?,?,?,?)",
            ('zombie-inactive', p1['id'], p2['id'], '2027-05-22T12:00:00+03:00', 'Партнёринг', 'Zombie', 'pending', 'table-9', now_iso),
        )
    r_acc = client.patch('/api/v1/meetings/zombie-inactive', headers=h2, json={'status': 'accepted'})
    assert r_acc.status_code in (403, 409, 422), (
        f'BUG-MTG-03: Allowed accepting meeting with deactivated user: {r_acc.status_code} {r_acc.text}'
    )
    r_cnt = client.post(
        '/api/v1/meetings/zombie-inactive/counter',
        headers=h2,
        json={'starts_at': '2027-05-22T13:00:00+03:00', 'location': 'Партнёринг', 'title': 'Counter zombie'},
    )
    assert r_cnt.status_code in (403, 409, 422), (
        f'BUG-MTG-03: Allowed counter-offering meeting with deactivated user: {r_cnt.status_code} {r_cnt.text}'
    )


def test_bug_mtg_07_patch_accept_rejects_blocked_pair(client):
    """BUG-MTG-07: patch_meeting does not check blocked_pair(c, owner_id, person_id)
    when accepting a pending meeting. Defense-in-depth requires returning 403.
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'BlkPatch1')
    p2, h2, _ = make_participant(client, a, 'BlkPatch2')

    m1 = book_meeting(client, h1, p2['id'], '2027-05-20T16:00:00+03:00').json()
    # Simulate a pre-existing block row in DB (e.g. race/migration) without cancelling m1.
    with m.db() as conn:
        conn.execute(
            'INSERT INTO blocks(blocker_id, blocked_id, created_at) VALUES(?,?,?)',
            (p1['id'], p2['id'], datetime.now(timezone.utc).isoformat()),
        )

    r_accept = client.patch(f"/api/v1/meetings/{m1['id']}", headers=h2, json={'status': 'accepted'})
    assert r_accept.status_code == 403, (
        f'BUG-MTG-07: PATCH accept succeeded despite active block: {r_accept.status_code} {r_accept.text}'
    )


def test_bug_mtg_08_after_meeting_contact_visibility_survives_meeting_completion(client):
    """BUG-MTG-08: contact_allowed checks `status='accepted'` only, forgetting `'completed'`.
    As soon as an accepted meeting finishes (+30 min) and reconcile_meeting_statuses marks
    it `'completed'`, `after_meeting` email/phone visibility is mistakenly REVOKED!
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'VisA', email='visa@example.org')
    p2, h2, _ = make_participant(client, a, 'VisB', email='visb@example.org')

    assert client.patch(
        '/api/v1/me/profile',
        headers=h2,
        json={'phone': '+7 900 111-22-33', 'emailVisibility': 'after_meeting', 'phoneVisibility': 'after_meeting'},
    ).status_code == 200

    m1 = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00').json()
    assert client.patch(f"/api/v1/meetings/{m1['id']}", headers=h2, json={'status': 'accepted'}).status_code == 200

    # Visible while accepted.
    def b_contacts():
        people = client.get('/api/v1/bootstrap', headers=h1).json()['people']
        return next(p for p in people if p['id'] == p2['id'])['contacts']

    assert b_contacts() == {'email': 'visb@example.org', 'phone': '+7 900 111-22-33'}

    # Move meeting 2 hours into the past and trigger reconcile -> status becomes 'completed'.
    with m.db() as conn:
        conn.execute(
            'UPDATE meetings SET starts_at=? WHERE id=?',
            ((datetime.now(timezone.utc) - timedelta(hours=2)).isoformat(), m1['id']),
        )
    reconciled = client.get('/api/v1/meetings', headers=h1).json()
    assert reconciled[0]['status'] == 'completed'

    # Contacts with `after_meeting` MUST remain visible AFTER the meeting completes!
    assert b_contacts() == {'email': 'visb@example.org', 'phone': '+7 900 111-22-33'}, (
        f'BUG-MTG-08: after_meeting contacts revoked upon meeting completion: got {b_contacts()!r}'
    )


# ===========================================================================
# 5. ADMIN MEETING-TABLE DEACTIVATION
# ===========================================================================


def test_admin_table_deactivation_excludes_table_from_new_bookings_counter_and_available(client):
    """When admin or organizer disables tables (is_active=False), new auto-allocations,
    explicit table bookings, counter-offers, and available table queries must NEVER
    select or allow them.
    """
    a = admin_headers(client)
    _, h_org, _ = make_participant(client, a, 'OrgAdmin', role='organizer')
    p1, h1, _ = make_participant(client, a, 'TblA')
    p2, h2, _ = make_participant(client, a, 'TblB')

    # Admin disables table-1; organizer disables table-2 via /api/v1/admin/meeting-tables.
    assert client.put(
        '/admin/api/meeting-tables/table-1', headers=a, json={'label': 'Стол 1', 'is_active': False}
    ).status_code == 200
    assert client.put(
        '/api/v1/admin/meeting-tables/table-2', headers=h_org, json={'label': 'Стол 2', 'is_active': False}
    ).status_code == 200

    avail = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=10:00', headers=h1).json()
    avail_ids = {t['table_id'] for t in avail['items']}
    assert 'table-1' not in avail_ids and 'table-2' not in avail_ids
    assert avail['total_active'] == 18 and avail['available_count'] == 18

    listed_ids = {t['table_id'] for t in client.get('/api/v1/meeting-tables', headers=h1).json()['items']}
    assert 'table-1' not in listed_ids and 'table-2' not in listed_ids

    # Explicit booking of disabled table -> 422.
    assert book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00', table_id='table-1').status_code == 422
    assert book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00', table_id='table-2').status_code == 422

    # Auto-allocated booking skips disabled table-1 & table-2 and picks table-3.
    created = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert created.status_code == 201 and created.json()['table_id'] == 'table-3'

    # Counter-offer explicitly requesting disabled table -> 422.
    r_cnt_bad = client.post(
        f"/api/v1/meetings/{created.json()['id']}/counter",
        headers=h2,
        json={
            'starts_at': '2027-05-20T11:00:00+03:00',
            'location': 'Партнёринг',
            'title': 'Disabled table counter',
            'table_id': 'table-1',
        },
    )
    assert r_cnt_bad.status_code == 422

    # Disabling ALL remaining tables -> new booking returns 409, available_count == 0.
    disable_tables(client, a, [f'table-{i}' for i in range(3, 21)])
    avail_zero = client.get('/api/v1/meetings/tables/available?date=2027-05-20&time=12:00', headers=h1).json()
    assert avail_zero['available_count'] == 0 and avail_zero['total_active'] == 0
    assert book_meeting(client, h1, p2['id'], '2027-05-20T12:00:00+03:00').status_code == 409


def test_bug_mtg_02_accepting_pending_meeting_after_its_table_was_deactivated_reallocates_or_409(client):
    """BUG-MTG-02: When a pending meeting was auto-allocated `table-1` and an admin
    subsequently deactivates `table-1` (is_active=False):
      A) If other active tables (e.g. table-2..table-20) are free at that slot,
         accepting via PATCH MUST seamlessly reallocate a free active table (200 OK,
         table_id != 'table-1') rather than bricking acceptance with 422!
      B) If ZERO active tables are free at that slot, accepting MUST return clean
         409 Conflict (no free tables), NOT 422!
    """
    a = admin_headers(client)
    p1, h1, _ = make_participant(client, a, 'DeactTbl1A')
    p2, h2, _ = make_participant(client, a, 'DeactTbl1B')
    p3, h3, _ = make_participant(client, a, 'DeactTbl2A')
    p4, h4, _ = make_participant(client, a, 'DeactTbl2B')

    # Part A: Auto-allocated table-1 is deactivated while table-2..20 remain free.
    m1 = book_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    assert m1.status_code == 201 and m1.json()['table_id'] == 'table-1'
    disable_tables(client, a, ['table-1'])

    acc1 = client.patch(f"/api/v1/meetings/{m1.json()['id']}", headers=h2, json={'status': 'accepted'})
    assert acc1.status_code == 200, (
        f'BUG-MTG-02: Accepting pending meeting after its auto-allocated table was disabled '
        f'failed with {acc1.status_code} ({acc1.text}) even though 19 active tables are free!'
    )
    assert acc1.json()['table_id'] != 'table-1' and acc1.json()['table_id'] == 'table-2'

    # Part B: Auto-allocated table-2 at 11:00, then ALL remaining tables are disabled -> clean 409.
    m2 = book_meeting(client, h3, p4['id'], '2027-05-20T11:00:00+03:00')
    assert m2.status_code == 201 and m2.json()['table_id'] == 'table-2'
    disable_tables(client, a, [f'table-{i}' for i in range(2, 21)])

    acc2 = client.patch(f"/api/v1/meetings/{m2.json()['id']}", headers=h4, json={'status': 'accepted'})
    assert acc2.status_code == 409, (
        f'BUG-MTG-02: Expected clean 409 Conflict when 0 active tables remain, '
        f'got {acc2.status_code}: {acc2.text}'
    )
