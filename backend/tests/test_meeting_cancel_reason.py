from test_api import admin, client, participant  # noqa: F401


def _closed_meeting(client, headers, peer_id, starts_at, title='Discussion'):
    created = client.post(
        '/api/v1/meetings',
        headers=headers,
        json={'person_id': peer_id, 'starts_at': starts_at, 'title': title, 'location': 'Foyer'},
    )
    assert created.status_code == 201
    return created.json()


def test_accepted_meeting_can_be_cancelled_by_either_participant_with_reason(client):
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Owner')
    p2, h2, _ = participant(client, a, 'Guest')

    first = _closed_meeting(client, h1, p2['id'], '2027-05-20T10:00:00+03:00')
    url = '/api/v1/meetings/' + first['id']
    assert client.patch(url, headers=h2, json={'status': 'accepted', 'reason': 'not allowed'}).status_code == 422
    accepted = client.patch(url, headers=h2, json={'status': 'accepted'})
    assert accepted.status_code == 200 and accepted.json()['status'] == 'accepted'
    assert accepted.json()['reason'] == ''
    assert client.patch(url, headers=h2, json={'status': 'cancelled'}).status_code == 422
    cancelled = client.patch(url, headers=h2, json={'status': 'cancelled', 'reason': '  Изменились планы  '})
    assert cancelled.status_code == 200
    assert cancelled.json()['status'] == 'cancelled'
    assert cancelled.json()['reason'] == 'Изменились планы'
    assert client.patch(url, headers=h1, json={'status': 'cancelled', 'reason': 'Повтор'}).status_code == 409

    second = _closed_meeting(client, h1, p2['id'], '2027-05-20T11:00:00+03:00', 'Second')
    url2 = '/api/v1/meetings/' + second['id']
    assert client.patch(url2, headers=h2, json={'status': 'accepted'}).status_code == 200
    owner_cancelled = client.patch(url2, headers=h1, json={'status': 'cancelled', 'reason': 'Нет свободного стола'})
    assert owner_cancelled.status_code == 200
    assert owner_cancelled.json()['reason'] == 'Нет свободного стола'

    third = _closed_meeting(client, h1, p2['id'], '2027-05-20T12:00:00+03:00', 'Third')
    url3 = '/api/v1/meetings/' + third['id']
    declined = client.patch(url3, headers=h2, json={'status': 'declined', 'reason': 'Занят'})
    assert declined.status_code == 200
    assert declined.json()['status'] == 'declined' and declined.json()['reason'] == 'Занят'

    listed = client.get('/api/v1/meetings', headers=h1).json()
    assert {m['status'] for m in listed} == {'cancelled', 'declined'}
