from io import BytesIO
from PIL import Image
from test_api import admin, client, m, participant


def test_multiple_attachments_per_message(client, tmp_path, monkeypatch):
    monkeypatch.setattr(m, 'CHAT_IMAGE_DIR', tmp_path / 'images')
    monkeypatch.setattr(m, 'CHAT_FILE_DIR', tmp_path / 'files')
    a = admin(client)
    p1, h1, _ = participant(client, a, 'Sender')
    p2, h2, _ = participant(client, a, 'Recipient')
    chat = client.post('/api/v1/chats', headers=h1, json={'person_id': p2['id']}).json()
    base = '/api/v1/chats/' + chat['id']
    out = BytesIO()
    Image.new('RGB', (32, 32), 'blue').save(out, format='PNG')
    img = client.post(base + '/attachments', headers=h1, files={'file': ('p.png', out.getvalue(), 'image/png')}).json()['attachment_id']
    f1 = client.post(base + '/files', headers=h1, files={'file': ('doc.pdf', b'%PDF-test', 'application/pdf')}).json()['attachment_id']
    f2 = client.post(base + '/files', headers=h1, files={'file': ('notes.txt', b'hello', 'text/plain')}).json()['attachment_id']
    response = client.post(base + '/messages', headers=h1, json={
        'text': 'Три файла', 'attachment_ids': [img, f1, f2],
    })
    assert response.status_code == 201, response.text
    body = response.json()
    assert body['attachment_id'] == img
    assert [x['id'] for x in body['attachments']] == [img, f1, f2]
    assert body['attachments'][1]['name'] == 'doc.pdf'
    assert body['attachments'][2]['mime'] == 'text/plain'
    messages = client.get(base + '/messages', headers=h2).json()
    assert len(messages[-1]['attachments']) == 3
    assert client.get(base + '/files/' + f1, headers=h2).content == b'%PDF-test'
    too_many = client.post(base + '/messages', headers=h1, json={'attachment_ids': [f1] * 11})
    assert too_many.status_code == 422
    # Attachments already used cannot be sent twice in a new message.
    reused = client.post(base + '/messages', headers=h1, json={'attachment_ids': [f1]})
    assert reused.status_code == 404
