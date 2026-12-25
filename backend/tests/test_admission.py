from concurrent.futures import ThreadPoolExecutor
from threading import Event
from uuid import uuid4

from test_api import admin, client, m


def test_organizer_admission_lifecycle(client):
    organizer = client.post('/admin/api/participants', headers=admin(client),
                            json={'name': 'Demo organizer', 'role': 'organizer'})
    assert organizer.status_code == 201
    signed_in = client.post('/admin/login', json={'code': organizer.json()['code']})
    assert signed_in.status_code == 200 and signed_in.json()['profile']['role'] == 'organizer'
    headers = {'X-CSRF-Token': signed_in.json()['csrf_token']}
    registration = {'name': 'Demo attendee', 'registration_key': str(uuid4())}
    created = client.post('/admin/api/participants', headers=headers, json=registration)
    assert created.status_code == 201
    result = created.json()
    pid, code = result['profile']['id'], result['code']
    path = f'/admin/api/participants/{pid}'
    assert client.post('/admin/api/participants', headers=headers, json=registration).json() == result
    assert client.post(path + '/code/view', headers=headers).json() == {'code': code}

    def sign_in(access_code):
        response = client.post('/api/v1/auth/login', json={'code': access_code})
        assert response.status_code == 200
        return {'Authorization': 'Bearer ' + response.json()['access_token']}

    original_tokens = [sign_in(code), sign_in(code)]
    for token in original_tokens:
        assert client.get('/api/v1/bootstrap', headers=token).status_code == 200
    for _ in range(2):
        assert client.patch(path, headers=headers, json={'active': False}).status_code == 200
    for token in original_tokens:
        assert client.get('/api/v1/profile', headers=token).status_code == 401
        assert client.put('/api/v1/favorites', headers=token, json={'items': []}).status_code == 401
    assert client.post('/api/v1/auth/login', json={'code': code}).status_code == 401
    assert client.post(path + '/code/view', headers=headers).status_code == 409

    assert client.patch(path, headers=headers, json={'active': True}).status_code == 200
    restored = sign_in(code)
    assert client.get('/api/v1/profile', headers=restored).status_code == 200
    for token in original_tokens:
        assert client.get('/api/v1/profile', headers=token).status_code == 401
    rotated = client.post(path + '/code', headers=headers)
    assert rotated.status_code == 200
    replacement = rotated.json()['code']
    assert replacement != code
    assert client.get('/api/v1/profile', headers=restored).status_code == 401
    assert client.post('/api/v1/auth/login', json={'code': code}).status_code == 401
    assert client.get('/api/v1/profile', headers=sign_in(replacement)).status_code == 200


def test_login_in_progress_cannot_reissue_session_after_code_rotation(client, monkeypatch):
    headers = admin(client)
    created = client.post('/admin/api/participants', headers=headers, json={'name': 'Demo attendee'}).json()
    old_code = created['code']
    path = '/admin/api/participants/' + created['profile']['id']
    verified = Event()
    resume = Event()
    original_verify = m.verify

    def pause_after_verifying(code, stored):
        result = original_verify(code, stored)
        if code == old_code and result:
            verified.set()
            assert resume.wait(5), 'Timed out waiting for organizer to rotate the code'
        return result

    monkeypatch.setattr(m, 'verify', pause_after_verifying)
    with ThreadPoolExecutor(max_workers=1) as pool:
        pending = pool.submit(client.post, '/api/v1/auth/login', json={'code': old_code})
        try:
            assert verified.wait(5), 'Login did not reach code verification'
            assert client.post(path + '/code', headers=headers).status_code == 200
        finally:
            resume.set()
        assert pending.result(timeout=5).status_code == 401
