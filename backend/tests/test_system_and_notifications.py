from test_api import admin, client, participant


def test_public_guest_config_and_notifications(client):
    config = client.get('/api/v1/config')
    assert config.status_code == 200 and config.json() == {'forum_closed': False, 'maintenance': False}
    public = client.get('/api/v1/public/bootstrap')
    assert public.status_code == 200, public.text
    body = public.json()
    assert len(body['sessions']) == 62 and len(body['posts']) == 3 and len(body['partners']) == 3
    assert body['people'] == [] and len(body['speakers']) == 12
    assert all('contacts' not in person or person['contacts'] == {} for person in body['speakers'])
    assert client.get('/api/v1/chats').status_code == 401

    a = admin(client)
    p1, h1, _ = participant(client, a, 'Анна Отправитель')
    p2, h2, _ = participant(client, a, 'Марк Получатель')
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    sent = client.post('/api/v1/chats/' + chat['id'] + '/messages', headers=h1, json={'text': 'Привет через сервер'})
    assert sent.status_code == 201
    notes = client.get('/api/v1/notifications', headers=h2).json()
    assert notes['unread'] == 1 and notes['items'][0]['kind'] == 'chat'
    assert notes['items'][0]['target_type'] == 'chat' and notes['items'][0]['target_id'] == chat['id']
    assert 'Привет через сервер' in notes['items'][0]['body']
    assert client.post('/api/v1/notifications/read', headers=h2, json={'ids': [notes['items'][0]['id']]}).json()['unread'] == 0
    # Meeting request also creates a server notification.
    meeting = client.post('/api/v1/meetings', headers=h1, json={
        'person_id': p2['id'], 'starts_at': '2027-05-17T10:00:00+03:00',
        'location': 'зона партнёринга, стол 1', 'title': 'Тестовая встреча', 'message': 'Привет',
    })
    assert meeting.status_code == 201, meeting.text
    notes = client.get('/api/v1/notifications', headers=h2).json()
    assert any(item['kind'] == 'meeting' and item['target_id'] == meeting.json()['id'] for item in notes['items'])
    assert client.post('/api/v1/notifications/read', headers=h2, json={'all': True}).json()['unread'] == 0


def test_forum_closed_read_only_archive(client, monkeypatch):
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Архивный Участник')
    monkeypatch.setenv('SBS_FORUM_CLOSED', '1')
    assert client.get('/api/v1/config').json()['forum_closed'] is True
    assert client.post('/api/v1/auth/login', json={'code': '111111'}).status_code == 403
    assert client.get('/api/v1/public/bootstrap').status_code == 200
    assert client.get('/api/v1/chats', headers=h1).status_code == 200
    assert client.post('/api/v1/chats', headers=h1, json={'person_id': p1['id']}).status_code == 403
    assert client.post('/api/v1/meetings', headers=h1, json={}).status_code == 403


def test_maintenance_mode(client, monkeypatch):
    monkeypatch.setenv('SBS_MAINTENANCE', '1')
    assert client.get('/api/v1/config').json()['maintenance'] is True
    assert client.get('/api/v1/public/bootstrap').status_code == 503
    assert client.get('/api/v1/auth/login').status_code in (403, 405, 503)


def test_presence_typing_activity_and_notification_delete(client):
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Presence One')
    p2, h2, _ = participant(client, a, 'Presence Two')
    assert client.post('/api/v1/presence/heartbeat', headers=h1).status_code == 200
    presence = client.get('/api/v1/presence?ids=' + p1['id'] + ',' + p2['id'], headers=h2).json()['items']
    online = {item['id']: item['online'] for item in presence}
    assert online[p1['id']] is True and online[p2['id']] is False
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    assert chat['online'] is False
    assert client.post(f"/api/v1/chats/{chat['id']}/typing", headers=h1, json={'typing': True}).status_code == 200
    activity = client.get(f"/api/v1/chats/{chat['id']}/activity", headers=h2).json()
    assert activity['typing'] is True and activity['online'] is True
    assert client.post(f"/api/v1/chats/{chat['id']}/typing", headers=h1, json={'typing': False}).status_code == 200
    assert client.get(f"/api/v1/chats/{chat['id']}/activity", headers=h2).json()['typing'] is False
    sent = client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h1, json={'text': 'ping'})
    assert sent.status_code == 201
    notes = client.get('/api/v1/notifications', headers=h2).json()['items']
    nid = next(item['id'] for item in notes if item['kind'] == 'chat')
    assert client.delete(f'/api/v1/notifications/{nid}', headers=h1).status_code == 404
    assert client.delete(f'/api/v1/notifications/{nid}', headers=h2).status_code == 200
    assert all(item['id'] != nid for item in client.get('/api/v1/notifications', headers=h2).json()['items'])


def test_same_device_login_replaces_previous_session(client):
    a = admin(client)
    created = client.post('/admin/api/participants', headers=a, json={
        'name': 'Device Session', 'last_name': 'Device', 'first_name': 'Session',
    }).json()
    code = created['code']
    h1 = {'X-Device-Id': 'install-aaa', 'X-Device-Name': 'Pixel 7'}
    first = client.post('/api/v1/auth/login', json={'code': code}, headers=h1).json()['access_token']
    second = client.post('/api/v1/auth/login', json={'code': code}, headers=h1).json()['access_token']
    assert client.get('/api/v1/me/profile', headers={'Authorization': 'Bearer ' + first}).status_code == 401
    h2 = {'X-Device-Id': 'install-bbb', 'X-Device-Name': 'Pixel 7'}
    third = client.post('/api/v1/auth/login', json={'code': code}, headers=h2).json()['access_token']
    sessions = client.get('/api/v1/me/sessions', headers={'Authorization': 'Bearer ' + second}).json()['items']
    assert len(sessions) == 2
    assert client.post('/api/v1/me/sessions/revoke-others', headers={'Authorization': 'Bearer ' + third}).status_code == 200
    assert client.get('/api/v1/me/profile', headers={'Authorization': 'Bearer ' + second}).status_code == 401


def test_muted_person_suppresses_new_notifications(client):
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Muted Sender')
    p2, h2, _ = participant(client, a, 'Muted Recipient')
    assert client.get('/api/v1/me/muted', headers=h2).json()['items'] == []
    assert client.post('/api/v1/me/muted/' + p2['id'], headers=h2).status_code == 422
    assert client.post('/api/v1/me/muted/' + p1['id'], headers=h2).status_code == 201
    muted = client.get('/api/v1/me/muted', headers=h2).json()['items']
    assert [item['id'] for item in muted] == [p1['id']]
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    assert client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h1, json={'text': 'silent'}).status_code == 201
    notes = client.get('/api/v1/notifications', headers=h2).json()['items']
    assert not any(item['kind'] == 'chat' and item['target_id'] == chat['id'] for item in notes)
    assert client.delete('/api/v1/me/muted/' + p1['id'], headers=h2).status_code == 200
    assert client.post(f"/api/v1/chats/{chat['id']}/messages", headers=h1, json={'text': 'loud'}).status_code == 201
    notes = client.get('/api/v1/notifications', headers=h2).json()['items']
    chat_notes = [item for item in notes if item['kind'] == 'chat' and item['target_id'] == chat['id']]
    assert chat_notes and chat_notes[0]['actor_id'] == p1['id']
