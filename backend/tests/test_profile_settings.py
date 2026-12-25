import os

from test_api import admin, client  # noqa: F401


def make_user(client, admin_headers, tag, email, phone):
    created = client.post(
        '/admin/api/participants',
        headers=admin_headers,
        json={
            'name': f'{tag} User',
            'last_name': tag,
            'first_name': 'User',
            'recovery_email': email,
        },
    )
    assert created.status_code == 201, created.text
    body = created.json()
    person = body['profile']
    login = client.post(
        '/api/v1/auth/login',
        json={'code': body['code']},
        headers={'X-Device-Name': f'{tag}-phone'},
    )
    assert login.status_code == 200
    headers = {'Authorization': 'Bearer ' + login.json()['access_token']}
    patched = client.patch(
        '/api/v1/me/profile',
        headers=headers,
        json={
            'phone': phone,
            'category': 'Сотрудник коммерческой организации или НКО',
            'interests': ['Партнёрство', 'Генная терапия', 'Онкология'],
            'emailVisibility': 'after_meeting',
            'phoneVisibility': 'after_meeting',
        },
    )
    assert patched.status_code == 200, patched.text
    return person, headers, login.json()['access_token']


def person_in_bootstrap(client, headers, person_id):
    data = client.get('/api/v1/bootstrap', headers=headers).json()
    return next((p for p in data['people'] if p['id'] == person_id), None)


def test_contact_visibility_all_after_meeting_nobody(client):
    a = admin(client)
    person_a, headers_a, _ = make_user(client, a, 'Alpha', 'alpha@example.org', '+7 900 000-00-01')
    person_b, headers_b, _ = make_user(client, a, 'Beta', 'beta@example.org', '+7 900 000-00-02')
    person_c, headers_c, _ = make_user(client, a, 'Gamma', 'gamma@example.org', '+7 900 000-00-03')

    # Default is after_meeting: no contacts before an accepted meeting.
    b_for_a = person_in_bootstrap(client, headers_a, person_b['id'])
    assert b_for_a['category'] == 'Сотрудник коммерческой организации или НКО'
    assert b_for_a['interests'] == ['Партнёрство', 'Генная терапия', 'Онкология']
    assert b_for_a['contacts'] == {}

    # Public own endpoint stays free of contacts, own endpoint keeps them.
    assert 'recovery_email' not in client.get('/api/v1/profile', headers=headers_b).text
    assert client.get('/api/v1/me/profile', headers=headers_b).json()['phone'] == '+7 900 000-00-02'

    # all -> any authenticated participant sees contacts.
    assert client.patch('/api/v1/me/profile', headers=headers_b, json={
        'emailVisibility': 'all', 'phoneVisibility': 'all',
    }).status_code == 200
    c_view = person_in_bootstrap(client, headers_c, person_b['id'])['contacts']
    assert c_view == {'email': 'beta@example.org', 'phone': '+7 900 000-00-02'}

    # nobody -> hidden from everyone.
    assert client.patch('/api/v1/me/profile', headers=headers_b, json={
        'emailVisibility': 'nobody', 'phoneVisibility': 'nobody',
    }).status_code == 200
    assert person_in_bootstrap(client, headers_a, person_b['id'])['contacts'] == {}

    # after_meeting -> visible only after an accepted meeting.
    assert client.patch('/api/v1/me/profile', headers=headers_b, json={
        'emailVisibility': 'after_meeting', 'phoneVisibility': 'all',
    }).status_code == 200
    assert person_in_bootstrap(client, headers_a, person_b['id'])['contacts'] == {
        'phone': '+7 900 000-00-02',
    }
    meeting = client.post('/api/v1/meetings', headers=headers_a, json={
        'person_id': person_b['id'],
        'starts_at': '2027-05-17T12:00:00+03:00',
        'location': 'Стол 5, партнёринг',
        'title': 'Знакомство',
    })
    assert meeting.status_code == 201, meeting.text
    meeting_id = meeting.json()['id']
    assert person_in_bootstrap(client, headers_a, person_b['id'])['contacts'] == {
        'phone': '+7 900 000-00-02',
    }
    assert client.patch('/api/v1/meetings/' + meeting_id, headers=headers_b, json={'status': 'accepted'}).status_code == 200
    assert person_in_bootstrap(client, headers_a, person_b['id'])['contacts'] == {
        'email': 'beta@example.org', 'phone': '+7 900 000-00-02',
    }
    # Unrelated participant still cannot see email.
    assert person_in_bootstrap(client, headers_c, person_b['id'])['contacts'] == {
        'phone': '+7 900 000-00-02',
    }
    # Cancelling the accepted meeting hides the after_meeting contact again.
    assert client.patch('/api/v1/meetings/' + meeting_id, headers=headers_a, json={
        'status': 'cancelled', 'reason': 'Планы изменились',
    }).status_code == 200
    assert person_in_bootstrap(client, headers_a, person_b['id'])['contacts'] == {
        'phone': '+7 900 000-00-02',
    }
    assert person_a['id'] != person_b['id']


def test_hidden_recommendations_report_blocks_and_enforcement(client):
    a = admin(client)
    person_a, headers_a, _ = make_user(client, a, 'Alpha', 'alpha2@example.org', '+7 900 100-00-01')
    person_b, headers_b, _ = make_user(client, a, 'Beta', 'beta2@example.org', '+7 900 100-00-02')

    # Hidden recommendations are per-user and restorable.
    assert client.post('/api/v1/me/hidden-recommendations/' + person_b['id'], headers=headers_a).status_code == 201
    hidden = client.get('/api/v1/me/hidden-recommendations', headers=headers_a).json()['items']
    assert [p['id'] for p in hidden] == [person_b['id']]
    assert client.get('/api/v1/me/hidden-recommendations', headers=headers_b).json()['items'] == []
    assert client.delete('/api/v1/me/hidden-recommendations/' + person_b['id'], headers=headers_a).status_code == 200
    assert client.get('/api/v1/me/hidden-recommendations', headers=headers_a).json()['items'] == []

    # Reports: person and own-chat message.
    assert client.post('/api/v1/reports', headers=headers_a, json={
        'target_type': 'person', 'target_id': person_b['id'], 'reason': 'Спам', 'comment': 'Проверьте профиль',
    }).status_code == 201
    chat = client.post('/api/v1/chats', headers=headers_a, json={'person_id': person_b['id']})
    assert chat.status_code == 201, chat.text
    chat_id = chat.json()['id']
    message = client.post('/api/v1/chats/' + chat_id + '/messages', headers=headers_a, json={'text': 'Привет'})
    assert message.status_code == 201
    assert client.post('/api/v1/reports', headers=headers_b, json={
        'target_type': 'message', 'target_id': str(message.json()['id']), 'reason': 'Неприемлемое поведение',
    }).status_code == 201
    assert client.post('/api/v1/reports', headers=headers_a, json={
        'target_type': 'message', 'target_id': '999999', 'reason': 'Спам',
    }).status_code == 404

    # Blocking hides the pair from people/chats and blocks messages and meetings.
    assert client.post('/api/v1/blocks/' + person_b['id'], headers=headers_a).status_code == 201
    assert client.post('/api/v1/blocks/' + person_b['id'], headers=headers_a).status_code == 201
    assert [p['id'] for p in client.get('/api/v1/blocks', headers=headers_a).json()['items']] == [person_b['id']]
    assert person_in_bootstrap(client, headers_a, person_b['id']) is None
    assert person_in_bootstrap(client, headers_b, person_a['id']) is None
    assert client.get('/api/v1/chats', headers=headers_a).json() == []
    assert client.get('/api/v1/chats', headers=headers_b).json() == []
    blocked_send = client.post('/api/v1/chats/' + chat_id + '/messages', headers=headers_b, json={'text': 'Есть?'})
    assert blocked_send.status_code == 403
    blocked_meeting = client.post('/api/v1/meetings', headers=headers_b, json={
        'person_id': person_a['id'], 'starts_at': '2027-05-18T12:00:00+03:00',
        'location': 'Стол 6, партнёринг', 'title': 'Встреча',
    })
    assert blocked_meeting.status_code == 403
    blocked_chat = client.post('/api/v1/chats', headers=headers_b, json={'person_id': person_a['id']})
    assert blocked_chat.status_code == 403

    assert client.delete('/api/v1/blocks/' + person_b['id'], headers=headers_a).status_code == 200
    assert person_in_bootstrap(client, headers_a, person_b['id']) is not None
    assert client.post('/api/v1/chats/' + chat_id + '/messages', headers=headers_b, json={'text': 'Снова на связи'}).status_code == 201


def test_sessions_and_account_deletion(client, monkeypatch):
    a = admin(client)
    make_user(client, a, 'Alpha', 'alpha3@example.org', '+7 900 200-00-01')
    # Issue a second real token by logging in with the known code from creation.
    created = client.post('/admin/api/participants', headers=a, json={
        'name': 'Sessions User', 'last_name': 'Sessions', 'first_name': 'User',
        'recovery_email': 'sessions@example.org',
    }).json()
    login_one = client.post('/api/v1/auth/login', json={'code': created['code']}, headers={'X-Device-Name': 'Pixel One'})
    login_two = client.post('/api/v1/auth/login', json={'code': created['code']}, headers={'X-Device-Name': 'Pixel Two'})
    h1 = {'Authorization': 'Bearer ' + login_one.json()['access_token']}
    h2 = {'Authorization': 'Bearer ' + login_two.json()['access_token']}
    sessions = client.get('/api/v1/me/sessions', headers=h1).json()['items']
    assert len(sessions) == 2
    assert {s['device'] for s in sessions} == {'Pixel One', 'Pixel Two'}
    current = [s for s in sessions if s['current']]
    other = [s for s in sessions if not s['current']]
    assert len(current) == 1 and len(other) == 1
    assert client.delete('/api/v1/me/sessions/' + current[0]['id'], headers=h1).status_code == 422
    assert client.delete('/api/v1/me/sessions/' + other[0]['id'], headers=h1).status_code == 200
    assert client.get('/api/v1/me/sessions', headers=h2).status_code == 401
    assert len(client.get('/api/v1/me/sessions', headers=h1).json()['items']) == 1

    # Delete account: demo code, wrong code, successful soft-delete.
    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    req = client.post('/api/v1/me/delete-request', headers=h1)
    assert req.status_code == 200, req.text
    code = req.json()['demo_code']
    assert len(code) == 6 and req.json()['contact'] == '***@example.org'
    wrong = '000000' if code != '000000' else '111111'
    assert client.post('/api/v1/me/delete-confirm', headers=h1, json={'code': wrong}).status_code == 400
    confirmed = client.post('/api/v1/me/delete-confirm', headers=h1, json={'code': code})
    assert confirmed.status_code == 200, confirmed.text
    assert client.get('/api/v1/me/profile', headers=h1).status_code == 401
    assert client.post('/api/v1/auth/login', json={'code': created['code']}).status_code == 401
    assert os.environ['SBS_DEMO_MAIL'] == '1'
