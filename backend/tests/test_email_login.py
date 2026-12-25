from test_api import admin, client  # noqa: F401


def test_email_code_login_and_password_metadata(client, monkeypatch):
    a = admin(client)
    created = client.post('/admin/api/participants', headers=a, json={
        'name': 'Email Login', 'last_name': 'Login', 'first_name': 'Email',
        'recovery_email': 'email.login@example.org',
    })
    assert created.status_code == 201
    code = created.json()['code']
    login = client.post('/api/v1/auth/login', json={'code': code})
    h = {'Authorization': 'Bearer ' + login.json()['access_token']}
    own = client.get('/api/v1/me/profile', headers=h).json()
    assert own['passwordSet'] is False and own['passwordChangedAt'] == ''

    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    found = client.post('/api/v1/auth/search-email', json={'email': ' EMAIL.LOGIN@example.org '})
    assert found.status_code == 200, found.text
    items = found.json()['items']
    assert len(items) == 1 and items[0]['contact'] == '***@***' and items[0]['name'] == ''
    assert 'email.login@example.org' not in found.text and 'example.org' not in found.text
    unknown = client.post('/api/v1/auth/search-email', json={'email': 'nobody@example.org'}).json()['items']
    assert len(unknown) == 1 and unknown[0]['contact'] == '***@***' and unknown[0]['name'] == ''
    decoy_pin = client.post('/api/v1/auth/send-pin', json={'selection_id': unknown[0]['selection_id']})
    assert decoy_pin.status_code == 200 and 'demo_code' not in decoy_pin.json()
    assert client.post('/api/v1/auth/verify-pin', json={'challenge_id': decoy_pin.json()['challenge_id'], 'code': '123456'}).status_code == 401
    pin = client.post('/api/v1/auth/send-pin', json={'selection_id': items[0]['selection_id']})
    assert pin.status_code == 200, pin.text
    verified = client.post('/api/v1/auth/verify-pin', json={
        'challenge_id': pin.json()['challenge_id'], 'code': pin.json()['demo_code'],
    })
    assert verified.status_code == 200

    updated = client.post('/api/v1/auth/password', headers=h, json={'password': 'long-password-2027'}).json()
    assert updated['passwordSet'] is True and updated['passwordChangedAt']
    assert updated['passwordChangedAt'] != ''
    assert 'password_hash' not in updated

    # Replacing an existing password from the profile requires an emailed code.
    req = client.post('/api/v1/me/password/request-code', headers=h)
    assert req.status_code == 200, req.text
    assert req.json()['contact'] == 'e***@example.org' and len(req.json()['demo_code']) == 6
    bad = client.post('/api/v1/me/password/change', headers=h, json={'code': '000000' if req.json()['demo_code'] != '000000' else '111111', 'password': 'changed-password-2027'})
    assert bad.status_code == 400
    changed = client.post('/api/v1/me/password/change', headers=h, json={'code': req.json()['demo_code'], 'password': 'changed-password-2027'})
    assert changed.status_code == 200, changed.text
    assert changed.json()['passwordSet'] is True and changed.json()['passwordChangedAt'] != updated['passwordChangedAt']
    assert client.get('/api/v1/me/profile', headers=h).status_code == 200
    assert client.post('/api/v1/auth/password-login', json={'email': 'email.login@example.org', 'password': 'long-password-2027'}).status_code == 401
    assert client.post('/api/v1/auth/password-login', json={'email': 'email.login@example.org', 'password': 'changed-password-2027'}).status_code == 200


def test_admin_email_is_unique_and_case_insensitive(client):
    a = admin(client)
    first = client.post('/admin/api/participants', headers=a, json={
        'name': 'Первый Участник', 'last_name': 'Первый', 'first_name': 'Участник',
        'recovery_email': ' Unique.Test@Example.Org ',
    })
    assert first.status_code == 201, first.text
    duplicate = client.post('/admin/api/participants', headers=a, json={
        'name': 'Второй Участник', 'last_name': 'Второй', 'first_name': 'Участник',
        'recovery_email': 'unique.test@example.org',
    })
    assert duplicate.status_code == 409
    second = client.post('/admin/api/participants', headers=a, json={
        'name': 'Второй Участник', 'last_name': 'Второй', 'first_name': 'Участник',
        'recovery_email': 'second@example.org',
    })
    assert second.status_code == 201, second.text
    second_id = second.json()['profile']['id']
    clash = client.patch(f'/admin/api/participants/{second_id}', headers=a, json={
        'recovery_email': 'UNIQUE.TEST@example.org',
    })
    assert clash.status_code == 409
    assert client.patch(f'/admin/api/participants/{second_id}', headers=a, json={
        'recovery_email': 'Second@Example.org',
    }).status_code == 200
    found = client.post('/api/v1/auth/search-email', json={'email': 'unique.test@example.org'}).json()
    assert len(found['items']) == 1
    found_second = client.post('/api/v1/auth/search-email', json={'email': 'second@example.org'}).json()
    assert len(found_second['items']) == 1
