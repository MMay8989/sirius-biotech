import secrets
from fastapi.testclient import TestClient
from test_api import admin, m


def test_viewer_reads_but_cannot_write_or_enter_app(tmp_path, monkeypatch):
    admin_code, viewer_code = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    monkeypatch.setenv('ADMIN_CODE', admin_code)
    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setattr(m, 'DB', str(tmp_path / 'db.sqlite3'))
    with TestClient(m.app) as c:
        admin_headers = admin(c)
        created = c.post('/admin/api/participants', headers=admin_headers, json={'name': 'Demo participant'})
        assert created.status_code == 201
        person = '/admin/api/participants/' + created.json()['profile']['id']
        login = c.post('/admin/login', json={'code':viewer_code})
        assert login.status_code == 200 and login.json()['profile']['role'] == 'viewer'
        headers = {'X-CSRF-Token':login.json()['csrf_token']}
        for path in ('sessions', 'posts', 'partners', 'participants', 'recovery', 'questions', 'ratings'):
            assert c.get('/admin/api/'+path).status_code == 200
        assert c.post('/admin/api/posts', headers=headers, json={'title':'test'}).status_code == 403
        assert c.post('/admin/api/participants', headers=headers, json={'name':'test'}).status_code == 403
        assert c.patch('/admin/api/participants/admin', headers=headers, json={'name':'test'}).status_code == 403
        assert c.delete('/admin/api/posts/anything', headers=headers).status_code == 403
        assert c.post('/admin/api/participant-avatar', headers=headers).status_code in (403, 422)
        revision = c.get('/admin/api/revision').json()
        for method, path, body in (
            ('PATCH', person, {'name': 'Renamed'}),
            ('PATCH', person, {'active': False}),
            ('DELETE', person, None),
            ('POST', person + '/code', {}),
            ('POST', person + '/code/view', {}),
            ('POST', person + '/invitation', {}),
            ('POST', '/admin/api/sessions', {'title': 'Demo session'}),
            ('PUT', '/admin/api/sessions/demo', {'title': 'Changed'}),
            ('POST', '/admin/api/partners', {'title': 'Demo partner'}),
            ('PATCH', '/admin/api/questions/demo', {'status': 'answered', 'response': 'Demo'}),
            ('DELETE', '/admin/api/ratings/demo/person', None),
        ):
            denied = c.request(method, path, headers=headers, json=body)
            assert denied.status_code == 403
            assert denied.json() == {'detail': 'Read-only access'}
        assert c.get('/admin/api/revision').json() == revision
        [listed] = c.get('/admin/api/participants').json()
        assert listed['name'] == 'Demo participant' and listed['active']
        assert created.json()['code'] not in listed.values()
        assert c.post('/api/v1/auth/login', json={'code':viewer_code}).status_code == 403
        assert c.post('/admin/logout', headers=headers).status_code == 200
        assert c.get('/admin/api/session').status_code == 401
        assert c.post('/admin/login', json={'code':admin_code}).status_code == 200


def test_viewer_can_be_reenabled_with_the_same_code(tmp_path, monkeypatch):
    monkeypatch.setenv('ADMIN_CODE', secrets.token_urlsafe(32))
    monkeypatch.setenv('COOKIE_SECURE', 'false')
    monkeypatch.setattr(m, 'DB', str(tmp_path / 'db.sqlite3'))
    viewer_code = secrets.token_urlsafe(32)
    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    with TestClient(m.app) as c:
        assert c.post('/admin/login', json={'code': viewer_code}).status_code == 200
        previous_cookie = c.cookies[m.COOKIE]

    monkeypatch.delenv('ADMIN_VIEWER_CODE')
    with TestClient(m.app) as c:
        assert c.post('/admin/login', json={'code': viewer_code}).status_code == 401
        assert c.get('/admin/api/session', headers={'Cookie': f'{m.COOKIE}={previous_cookie}'}).status_code == 401

    monkeypatch.setenv('ADMIN_VIEWER_CODE', viewer_code)
    with TestClient(m.app) as c:
        assert c.post('/admin/login', json={'code': viewer_code}).status_code == 200
        assert c.get('/admin/api/session', headers={'Cookie': f'{m.COOKIE}={previous_cookie}'}).status_code == 401
