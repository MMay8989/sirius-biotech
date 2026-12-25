import os

from test_api import admin, client  # noqa: F401


def test_own_profile_password_login_and_demo_otp(client, monkeypatch):
    a = admin(client)
    created = client.post(
        '/admin/api/participants',
        headers=a,
        json={
            'name': 'Иван Тестов',
            'last_name': 'Тестов',
            'first_name': 'Иван',
            'patronymic': 'Петрович',
            'recovery_email': 'ivan.test@example.org',
        },
    )
    assert created.status_code == 201, created.text
    person = created.json()
    code = person['code']
    login = client.post('/api/v1/auth/login', json={'code': code})
    assert login.status_code == 200
    token = login.json()['access_token']
    headers = {'Authorization': 'Bearer ' + token}

    patched = client.patch(
        '/api/v1/me/profile',
        headers=headers,
        json={
            'surname': 'Тестов',
            'firstName': 'Иван',
            'patronymic': 'Петрович',
            'category': 'Научный сотрудник',
            'company': 'Лаборатория',
            'position': 'Исследователь',
            'phone': '+7 900 000-00-00',
            'bio': 'Коротко о себе',
            'interests': ['CRISPR', 'мРНК'],
        },
    )
    assert patched.status_code == 200, patched.text
    own = patched.json()
    assert own['category'] == 'Научный сотрудник'
    assert own['interests'] == ['CRISPR', 'мРНК']
    assert own['email'] == 'ivan.test@example.org'
    assert client.get('/api/v1/me/profile', headers=headers).json()['phone'] == '+7 900 000-00-00'
    # The legacy public profile response stays free of private onboarding fields.
    public_text = client.get('/api/v1/profile', headers=headers).text
    assert 'last_name' not in public_text and 'recovery_email' not in public_text
    assert 'ivan.test@example.org' not in public_text

    assert client.post('/api/v1/auth/password-login', json={'email': 'ivan.test@example.org', 'password': 'x' * 12}).status_code == 401
    saved = client.post('/api/v1/auth/password', headers=headers, json={'password': 'long-password-2027'})
    assert saved.status_code == 200
    assert client.post('/api/v1/auth/password', headers=headers, json={'password': 'short'}).status_code == 422
    pw = client.post('/api/v1/auth/password-login', json={'email': 'IVAN.TEST@example.org', 'password': 'long-password-2027'})
    assert pw.status_code == 200 and pw.json()['access_token']
    assert client.post('/api/v1/auth/password-login', json={'email': 'ivan.test@example.org', 'password': 'wrong-password'}).status_code == 401

    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    assert client.post('/api/v1/auth/search', json={'last_name': 'Тестов'}).json() == {'items': []}
    found = client.post('/api/v1/auth/search', json={'last_name': 'Тестов', 'email': 'ivan.test@example.org'})
    assert found.status_code == 200
    selection = found.json()['items'][0]['selection_id']
    pin = client.post('/api/v1/auth/send-pin', json={'selection_id': selection})
    assert pin.status_code == 200, pin.text
    demo_code = pin.json().get('demo_code')
    assert demo_code and len(demo_code) == 6
    verified = client.post('/api/v1/auth/verify-pin', json={'challenge_id': pin.json()['challenge_id'], 'code': demo_code})
    assert verified.status_code == 200 and verified.json()['access_token']
