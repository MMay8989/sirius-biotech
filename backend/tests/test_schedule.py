import os

from test_api import admin, client  # noqa: F401


def _user(client, admin_headers, tag, interests):
    created = client.post(
        '/admin/api/participants',
        headers=admin_headers,
        json={
            'name': f'{tag} User',
            'last_name': tag,
            'first_name': 'User',
            'recovery_email': f'{tag.lower()}@example.org',
        },
    )
    assert created.status_code == 201, created.text
    code = created.json()['code']
    login = client.post('/api/v1/auth/login', json={'code': code})
    token = login.json()['access_token']
    headers = {'Authorization': 'Bearer ' + token}
    patched = client.patch('/api/v1/me/profile', headers=headers, json={'interests': interests})
    assert patched.status_code == 200, patched.text
    return created.json()['profile'], headers, code


def _session(client, headers, sid):
    sessions = client.get('/api/v1/bootstrap', headers=headers).json()['sessions']
    return next(s for s in sessions if s['id'] == sid)


def test_sessions_have_directions_and_auto_schedule_matches_interests(client):
    a = admin(client)
    _, headers, _ = _user(client, a, 'Alpha', ['Генная терапия'])
    sessions = client.get('/api/v1/bootstrap', headers=headers).json()['sessions']
    by_id = {s['id']: s for s in sessions}

    gene = by_id['pdf2027-008']
    assert 'Генная терапия' in gene['tags']
    assert gene['schedule_matches_direction'] is True
    assert gene['scheduled'] is True
    assert gene['schedule_override'] is None

    registration = by_id['pdf2027-040']
    assert registration['tags'] == []
    assert registration['scheduled'] is False
    assert registration['schedule_override'] is None

    # No duplicates in derived directions, and cards always can fall back to a title/category.
    assert len(gene['tags']) == len(set(gene['tags']))
    assert 'Инвестиции' in by_id['pdf2027-010']['tags']
    assert by_id['pdf2027-010']['scheduled'] is False

    # Case/whitespace-insensitive matching.
    _, headers2, _ = _user(client, a, 'Beta', ['  генная   ТЕРАПИЯ '])
    assert _session(client, headers2, 'pdf2027-008')['scheduled'] is True


def test_schedule_overrides_favorites_and_interest_changes(client):
    a = admin(client)
    person, headers, _ = _user(client, a, 'Gamma', ['Генная терапия'])
    gene_id = 'pdf2027-008'
    nonmatch_id = 'pdf2027-040'
    invest_id = 'pdf2027-010'

    assert _session(client, headers, gene_id)['scheduled'] is True
    assert _session(client, headers, nonmatch_id)['scheduled'] is False

    # Explicit exclusion wins over direction match.
    excluded = client.put('/api/v1/schedule/' + gene_id, headers=headers, json={'included': False})
    assert excluded.status_code == 200, excluded.text
    assert excluded.json()['scheduled'] is False
    assert excluded.json()['schedule_override'] is False
    assert _session(client, headers, gene_id)['scheduled'] is False

    # Explicit inclusion works for a session that matches nothing.
    included = client.put('/api/v1/schedule/' + nonmatch_id, headers=headers, json={'included': True})
    assert included.status_code == 200
    assert included.json()['scheduled'] is True and included.json()['schedule_override'] is True

    # Favorites are part of the automatic base, but an explicit override still wins.
    fav = {'items': [{'kind': 'sessions', 'item_id': gene_id}, {'kind': 'sessions', 'item_id': invest_id}]}
    assert client.put('/api/v1/favorites', headers=headers, json=fav).status_code == 200
    assert _session(client, headers, gene_id)['scheduled'] is False
    assert _session(client, headers, invest_id)['scheduled'] is True
    assert _session(client, headers, invest_id)['schedule_matches_direction'] is False
    assert _session(client, headers, nonmatch_id)['scheduled'] is True

    # Removing the favorite removes a non-matching, non-overridden session from the schedule.
    assert client.put('/api/v1/favorites', headers=headers, json={'items': [{'kind': 'sessions', 'item_id': gene_id}]}).status_code == 200
    assert _session(client, headers, invest_id)['scheduled'] is False

    # Changing profile interests recomputes automatic matches but keeps explicit overrides.
    changed = client.patch('/api/v1/me/profile', headers=headers, json={'interests': ['Инвестиции']})
    assert changed.status_code == 200
    assert _session(client, headers, invest_id)['scheduled'] is True
    assert _session(client, headers, gene_id)['scheduled'] is False
    assert _session(client, headers, nonmatch_id)['scheduled'] is True

    # Unknown and archived sessions cannot be added to the personal schedule.
    assert client.put('/api/v1/schedule/missing', headers=headers, json={'included': True}).status_code == 404
    assert client.put('/api/v1/schedule/archive2026-01', headers=headers, json={'included': True}).status_code == 404
    assert person['id']


def test_schedule_override_cleanup_on_account_delete(client, monkeypatch):
    from test_api import m as app_module
    a = admin(client)
    person, headers, _ = _user(client, a, 'Delta', ['Генная терапия'])
    assert client.put('/api/v1/schedule/pdf2027-040', headers=headers, json={'included': True}).status_code == 200
    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    req = client.post('/api/v1/me/delete-request', headers=headers)
    assert req.status_code == 200, req.text
    code = req.json()['demo_code']
    assert client.post('/api/v1/me/delete-confirm', headers=headers, json={'code': code}).status_code == 200
    with app_module.db() as c:
        assert c.execute('SELECT 1 FROM schedule_overrides WHERE person_id=?', (person['id'],)).fetchone() is None
