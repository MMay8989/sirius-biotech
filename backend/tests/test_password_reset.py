from test_api import admin, client  # noqa: F401


def test_password_reset_full_flow(client, monkeypatch):
    a = admin(client)
    created = client.post('/admin/api/participants', headers=a, json={
        'name': 'Reset User', 'last_name': 'Reset', 'first_name': 'User',
        'recovery_email': 'reset@example.org',
    })
    assert created.status_code == 201, created.text
    code = created.json()['code']
    login = client.post('/api/v1/auth/login', json={'code': code})
    old_headers = {'Authorization': 'Bearer ' + login.json()['access_token']}
    assert client.post('/api/v1/auth/password', headers=old_headers, json={'password': 'old-password-2027'}).status_code == 200

    monkeypatch.setenv('SBS_DEMO_MAIL', '1')
    missing = client.post('/api/v1/auth/password-reset/request', json={'email': 'missing@example.org'})
    assert missing.status_code == 200 and missing.json() == {'status': 'success', 'contact': '***@***'}
    req = client.post('/api/v1/auth/password-reset/request', json={'email': 'RESET@example.org'})
    assert req.status_code == 200, req.text
    body = req.json()
    assert body['contact'] == '***@***'
    assert len(body['demo_code']) == 6
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'reset@example.org', 'code': '000000' if body['demo_code'] != '000000' else '111111',
        'password': 'new-password-2027',
    }).status_code == 401
    ok = client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'reset@example.org', 'code': body['demo_code'], 'password': 'new-password-2027',
    })
    assert ok.status_code == 200, ok.text
    assert client.get('/api/v1/me/profile', headers=old_headers).status_code == 401
    assert client.post('/api/v1/auth/password-login', json={'email': 'reset@example.org', 'password': 'old-password-2027'}).status_code == 401
    assert client.post('/api/v1/auth/password-login', json={'email': 'reset@example.org', 'password': 'new-password-2027'}).status_code == 200
    # Code is single-use.
    assert client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'reset@example.org', 'code': body['demo_code'], 'password': 'other-password-2027',
    }).status_code == 401


def test_password_reset_requires_short_password_rejected(client):
    bad = client.post('/api/v1/auth/password-reset/confirm', json={
        'email': 'reset@example.org', 'code': '123456', 'password': 'short',
    })
    assert bad.status_code == 422
