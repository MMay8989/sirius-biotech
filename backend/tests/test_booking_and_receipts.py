from test_api import admin, client, participant  # noqa: F401


def test_message_read_receipts_follow_peer_last_read(client):
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Reader')
    p2, h2, _ = participant(client, a, 'Writer')
    chat = client.post('/api/v1/chats', headers=h2, json={'person_id': p1['id']}).json()
    url = '/api/v1/chats/' + chat['id']

    first = client.post(url + '/messages', headers=h2, json={'text': 'First'})
    assert first.status_code == 201 and first.json()['read'] is False
    first_id = first.json()['id']
    second = client.post(url + '/messages', headers=h2, json={'text': 'Second'}).json()
    second_id = second['id']

    writer_view = client.get(url + '/messages', headers=h2).json()
    assert [m['read'] for m in writer_view] == [False, False]
    reader_view = client.get(url + '/messages', headers=h1).json()
    assert all(m['read'] is False for m in reader_view)

    assert client.put(url + '/state', headers=h1, json={'last_read': first_id}).status_code == 200
    writer_view = client.get(url + '/messages', headers=h2).json()
    assert [(m['id'], m['read']) for m in writer_view] == [(first_id, True), (second_id, False)]

    assert client.put(url + '/state', headers=h1, json={'last_read': second_id}).status_code == 200
    writer_view = client.get(url + '/messages', headers=h2).json()
    assert all(m['read'] for m in writer_view)


def test_booking_message_and_counter_offer(client):
    a = admin(client)
    owner, ho, _ = participant(client, a, 'Owner')
    guest, hg, _ = participant(client, a, 'Guest')
    other, hx, _ = participant(client, a, 'Other')

    created = client.post(
        '/api/v1/meetings',
        headers=ho,
        json={
            'person_id': guest['id'],
            'starts_at': '2027-05-17T12:00:00+03:00',
            'location': 'Стол 5, партнёринг',
            'title': 'Партнёрство в генной терапии',
            'message': 'Предлагаю обсудить совместную программу.',
        },
    )
    assert created.status_code == 201
    original = created.json()
    assert original['message'] == 'Предлагаю обсудить совместную программу.'
    assert original['status'] == 'pending'

    # A conflicting counter slot is rejected before the original meeting is changed.
    blocker = client.post(
        '/api/v1/meetings',
        headers=hx,
        json={
            'person_id': owner['id'],
            'starts_at': '2027-05-18T10:00:00+03:00',
            'location': 'Стол 8, партнёринг',
            'title': 'Blocker',
        },
    )
    assert blocker.status_code == 201
    conflict = client.post(
        '/api/v1/meetings/' + original['id'] + '/counter',
        headers=hg,
        json={
            'starts_at': '2027-05-18T10:00:00+03:00',
            'location': 'Стол 3, партнёринг',
            'title': 'Новое время',
        },
    )
    assert conflict.status_code == 409
    assert client.get('/api/v1/meetings', headers=ho).json()[0]['status'] == 'pending'

    counter = client.post(
        '/api/v1/meetings/' + original['id'] + '/counter',
        headers=hg,
        json={
            'starts_at': '2027-05-18T14:00:00+03:00',
            'location': 'Стол 3, партнёринг',
            'title': 'Партнёрство в генной терапии',
            'message': 'Давайте встретимся в другое время.',
        },
    )
    assert counter.status_code == 201
    proposal = counter.json()
    assert proposal['owner_id'] == guest['id'] and proposal['person_id'] == owner['id']
    assert proposal['status'] == 'pending'
    assert proposal['starts_at'] == '2027-05-18T14:00:00+03:00'
    assert proposal['message'] == 'Давайте встретимся в другое время.'

    owner_rows = {m['id']: m for m in client.get('/api/v1/meetings', headers=ho).json()}
    assert owner_rows[original['id']]['status'] == 'declined'
    assert owner_rows[original['id']]['reason'] == 'Предложено другое время'
    assert owner_rows[proposal['id']]['status'] == 'pending'
    assert owner_rows[proposal['id']]['message'] == 'Давайте встретимся в другое время.'

    again = client.post(
        '/api/v1/meetings/' + original['id'] + '/counter',
        headers=hg,
        json={'starts_at': '2027-05-18T15:00:00+03:00', 'location': 'Стол 3', 'title': 'Again'},
    )
    assert again.status_code == 409
    assert client.post('/api/v1/meetings/unknown/counter', headers=hg, json={'starts_at': '2027-05-18T15:00:00+03:00', 'location': 'Стол 3', 'title': 'X'}).status_code == 404
    assert client.post('/api/v1/meetings/' + proposal['id'] + '/counter', headers=hg, json={'starts_at': '2027-05-18T15:00:00', 'location': 'Стол 3', 'title': 'X'}).status_code == 422
