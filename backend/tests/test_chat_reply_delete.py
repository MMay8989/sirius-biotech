from test_api import admin, client, participant


def test_reply_and_delete_message(client):
    a = admin(client)
    _, h1, _ = participant(client, a, 'Reply sender')
    p2, h2, _ = participant(client, a, 'Reply recipient')
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    base = '/api/v1/chats/' + chat['id']
    original = client.post(base + '/messages', headers=h1, json={'text': 'Исходное сообщение'}).json()
    reply = client.post(base + '/messages', headers=h2, json={
        'text': 'Ответ на сообщение', 'reply_to_id': original['id'],
    })
    assert reply.status_code == 201, reply.text
    body = reply.json()
    assert body['reply_to_id'] == original['id']
    assert body['reply_preview'] == 'Исходное сообщение'
    assert body['reply_sender']
    messages = client.get(base + '/messages', headers=h1).json()
    assert messages[-1]['reply_preview'] == 'Исходное сообщение'
    forwarded = client.post(base + '/messages', headers=h1, json={
        'text': 'Текст пересылки', 'forwarded_from': 'Марк Левин', 'client_message_id': '11111111-1111-1111-1111-111111111111',
    })
    assert forwarded.status_code == 201, forwarded.text
    assert forwarded.json()['forwarded_from'] == 'Марк Левин'
    assert client.post(base + '/messages', headers=h1, json={
        'text': 'Текст пересылки', 'client_message_id': '11111111-1111-1111-1111-111111111111',
    }).status_code == 409
    # Only the sender can delete the message.
    assert client.delete(base + '/messages/' + str(original['id']), headers=h2).status_code == 403
    assert client.delete(base + '/messages/' + str(original['id']), headers=h1).status_code == 200
    remaining = client.get(base + '/messages', headers=h1).json()
    assert all(m['id'] != original['id'] for m in remaining)
