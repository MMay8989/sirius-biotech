from test_api import admin, client, m, participant


def test_groups_lifecycle_and_read_receipts(client, tmp_path, monkeypatch):
    monkeypatch.setattr(m, 'CHAT_IMAGE_DIR', tmp_path / 'images')
    monkeypatch.setattr(m, 'CHAT_FILE_DIR', tmp_path / 'files')
    a = admin(client)
    owner, ho, _ = participant(client, a, 'Group Owner')
    member, hm, _ = participant(client, a, 'Group Member')
    reader, hr, _ = participant(client, a, 'Group Reader')
    outsider, hx, _ = participant(client, a, 'Group Outsider')

    assert client.post('/api/v1/groups', headers=ho, json={'title': 'Test', 'member_ids': [member['id']]}).status_code == 422
    created = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Биотех-партнёры', 'description': 'Описание', 'member_ids': [member['id'], reader['id']],
    })
    assert created.status_code == 201, created.text
    group = created.json()
    gid = group['id']
    assert group['my_role'] == 'owner' and group['member_count'] == 3
    assert {m['id'] for m in group['members']} == {owner['id'], member['id'], reader['id']}
    assert client.get('/api/v1/groups/' + gid, headers=hx).status_code == 404

    listed = client.get('/api/v1/chats', headers=ho).json()
    entry = next(c for c in listed if c['id'] == gid)
    assert entry['kind'] == 'group' and entry['title'] == 'Биотех-партнёры' and entry['member_count'] == 3
    assert any(c['id'] == gid for c in client.get('/api/v1/chats', headers=hm).json())
    assert not any(c['id'] == gid for c in client.get('/api/v1/chats', headers=hx).json())

    base = '/api/v1/chats/' + gid
    first = client.post(base + '/messages', headers=ho, json={'text': 'Первое сообщение'})
    assert first.status_code == 201, first.text
    first = first.json()
    assert first['sender_name'] == 'Group Owner' and first['read'] is False and first['read_by'] == []
    reply = client.post(base + '/messages', headers=hm, json={'text': 'Ответ', 'reply_to_id': first['id']})
    assert reply.status_code == 201, reply.text
    reply = reply.json()
    assert reply['reply_preview'] == 'Первое сообщение'
    assert reply['reply_sender'] == 'Group Owner'

    # One reader is enough to mark the message as read, and the reader list is exposed.
    reader_messages = client.get(base + '/messages', headers=hr).json()
    last_id = reader_messages[-1]['id']
    state = client.put(base + '/state', headers=hr, json={'last_read': last_id})
    assert state.status_code == 200, state.text
    owner_messages = client.get(base + '/messages', headers=ho).json()
    first_after = next(m for m in owner_messages if m['id'] == first['id'])
    assert first_after['read'] is True
    assert [r['id'] for r in first_after['read_by']] == [reader['id']]
    # Read receipts are exposed only on the viewer's own messages.
    reply_for_owner = next(m for m in owner_messages if m['id'] == reply['id'])
    assert reply_for_owner['read'] is False and reply_for_owner['read_by'] == [] and reply_for_owner['read_count'] == 0
    member_messages = client.get(base + '/messages', headers=hm).json()
    own_reply = next(m for m in member_messages if m['id'] == reply['id'])
    assert own_reply['read'] is True and own_reply['read_count'] == 1
    assert own_reply['read_by'][0]['id'] == reader['id'] != member['id']
    incoming_for_member = next(m for m in member_messages if m['id'] == first['id'])
    assert incoming_for_member['read_by'] == [] and incoming_for_member['read_count'] == 0

    # Attachments in groups use the same upload/message flow.
    upload = client.post(base + '/files', headers=ho, files={'file': ('brief.txt', b'group file', 'text/plain')})
    assert upload.status_code == 201, upload.text
    attachment_id = upload.json()['attachment_id']
    with_file = client.post(base + '/messages', headers=ho, json={'text': 'Файл', 'attachment_ids': [attachment_id]})
    assert with_file.status_code == 201, with_file.text
    assert with_file.json()['attachments'][0]['name'] == 'brief.txt'
    assert client.get(base + '/files/' + attachment_id, headers=hm).content == b'group file'
    assert client.get(base + '/files/' + attachment_id, headers=hx).status_code == 404

    # Clearing only hides history for the caller.
    assert client.delete(base + '/messages', headers=hr).status_code == 200
    assert client.get(base + '/messages', headers=hr).json() == []
    assert len(client.get(base + '/messages', headers=ho).json()) >= 2

    # Report target is accepted for a group member.
    report = client.post('/api/v1/reports', headers=hm, json={
        'target_type': 'group', 'target_id': gid, 'reason': 'Спам', 'comment': 'test',
    })
    assert report.status_code == 201, report.text


def test_group_roles_edit_leave_and_delete(client):
    a = admin(client)
    owner, ho, _ = participant(client, a, 'Owner One')
    second, hs, _ = participant(client, a, 'Second Member')
    third, ht, _ = participant(client, a, 'Third Member')
    fourth, hf, _ = participant(client, a, 'Fourth Member')
    group = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Roles', 'member_ids': [second['id'], third['id']],
    }).json()
    gid = group['id']
    assert client.patch('/api/v1/groups/' + gid, headers=hs, json={'title': 'Hacked'}).status_code == 403
    promoted = client.patch('/api/v1/groups/' + gid + '/members/' + second['id'], headers=ho, json={'role': 'admin'})
    assert promoted.status_code == 200, promoted.text
    assert client.patch('/api/v1/groups/' + gid, headers=hs, json={'title': 'Roles updated', 'description': 'New'}).json()['title'] == 'Roles updated'
    added = client.post('/api/v1/groups/' + gid + '/members', headers=ht, json={'person_ids': [fourth['id']]})
    assert added.status_code == 200 and added.json()['member_count'] == 4
    assert client.patch('/api/v1/groups/' + gid + '/members/' + third['id'], headers=hs, json={'role': 'admin'}).status_code == 403
    assert client.delete('/api/v1/groups/' + gid + '/members/' + fourth['id'], headers=hs).status_code == 200
    assert client.delete('/api/v1/groups/' + gid, headers=hs).status_code == 403

    # Owner leaves: ownership transfers to the admin.
    left = client.post('/api/v1/groups/' + gid + '/leave', headers=ho)
    assert left.status_code == 200 and left.json()['deleted'] is False
    assert client.get('/api/v1/groups/' + gid, headers=ho).status_code == 404
    details = client.get('/api/v1/groups/' + gid, headers=hs).json()
    assert details['my_role'] == 'owner' and details['owner_id'] == second['id']
    assert client.delete('/api/v1/groups/' + gid, headers=hs).status_code == 200
    assert client.get('/api/v1/groups/' + gid, headers=hs).status_code == 404
    assert all(c['id'] != gid for c in client.get('/api/v1/chats', headers=hs).json())


def test_group_last_owner_leave_deletes_group(client):
    a = admin(client)
    owner, ho, _ = participant(client, a, 'Solo Owner')
    m1, h1, _ = participant(client, a, 'Solo 1')
    m2, h2, _ = participant(client, a, 'Solo 2')
    gid = client.post('/api/v1/groups', headers=ho, json={'title': 'Solo', 'member_ids': [m1['id'], m2['id']]}).json()['id']
    assert client.post('/api/v1/groups/' + gid + '/leave', headers=h1).json()['deleted'] is False
    assert client.post('/api/v1/groups/' + gid + '/leave', headers=h2).json()['deleted'] is False
    left = client.post('/api/v1/groups/' + gid + '/leave', headers=ho)
    assert left.status_code == 200 and left.json()['deleted'] is True
    assert client.get('/api/v1/groups/' + gid, headers=ho).status_code == 404


def test_group_permissions_access_settings_and_system_messages(client):
    a = admin(client)
    owner, ho, _ = participant(client, a, 'Анна Владелец')
    admin_p, ha, _ = participant(client, a, 'Борис Админ')
    member, hm, _ = participant(client, a, 'Вера Участник')
    third, ht, _ = participant(client, a, 'Глеб Третий')
    newcomer, hn, _ = participant(client, a, 'Дарья Новая')
    group = client.post('/api/v1/groups', headers=ho, json={
        'title': 'Старое имя', 'member_ids': [admin_p['id'], member['id'], third['id']],
    }).json()
    gid = group['id']
    base = '/api/v1/chats/' + gid
    assert group['permissions'] == {
        'edit_info': 'admins', 'add_members': 'all', 'remove_members': 'admins', 'change_roles': 'owner',
    }
    assert group['can']['edit_info'] is True
    assert group['can']['edit_access'] is True

    # Promote admin and check the system event.
    promoted = client.patch('/api/v1/groups/' + gid + '/members/' + admin_p['id'], headers=ho, json={'role': 'admin'})
    assert promoted.status_code == 200, promoted.text
    messages = client.get(base + '/messages', headers=ho).json()
    assert messages[-1]['kind'] == 'system'
    assert 'назначила' in messages[-1]['text'] and 'Борис Админ' in messages[-1]['text']
    assert messages[-1]['read_by'] == [] and messages[-1]['read'] is False
    assert client.delete(base + '/messages/' + str(messages[-1]['id']), headers=ho).status_code == 403

    # Admin edits the title under default permissions; system event shows old and new titles.
    edited = client.patch('/api/v1/groups/' + gid, headers=ha, json={'title': 'Новое имя'})
    assert edited.status_code == 200, edited.text
    messages = client.get(base + '/messages', headers=ho).json()
    assert messages[-1]['kind'] == 'system'
    assert 'Борис Админ' in messages[-1]['text'] and '«Старое имя»' in messages[-1]['text'] and '«Новое имя»' in messages[-1]['text']
    assert client.patch('/api/v1/groups/' + gid, headers=hm, json={'title': 'Нельзя'}).status_code == 403

    # System notices do not count as unread messages in the chat list.
    member_chat = next(c for c in client.get('/api/v1/chats', headers=hm).json() if c['id'] == gid)
    assert member_chat['unread'] == 0
    assert member_chat['last_message'] == messages[-1]['text']
    assert member_chat['last_sender_name'] == ''

    # Access settings: only owner can edit; invalid levels are rejected.
    assert client.patch('/api/v1/groups/' + gid + '/permissions', headers=ha, json={
        'edit_info': 'all', 'add_members': 'all', 'remove_members': 'admins', 'change_roles': 'owner',
    }).status_code == 403
    assert client.patch('/api/v1/groups/' + gid + '/permissions', headers=ho, json={
        'edit_info': 'all', 'add_members': 'all', 'remove_members': 'all', 'change_roles': 'owner',
    }).status_code == 422
    locked = client.patch('/api/v1/groups/' + gid + '/permissions', headers=ho, json={
        'edit_info': 'owner', 'add_members': 'owner', 'remove_members': 'owner', 'change_roles': 'admins',
    })
    assert locked.status_code == 200, locked.text
    assert locked.json()['permissions']['edit_info'] == 'owner'
    messages = client.get(base + '/messages', headers=ho).json()
    assert 'настройки доступа' in messages[-1]['text'] and 'изменение информации' in messages[-1]['text']

    # Old permissions are enforced server-side.
    assert client.patch('/api/v1/groups/' + gid, headers=ha, json={'title': 'Ещё раз'}).status_code == 403
    assert client.post('/api/v1/groups/' + gid + '/members', headers=hm, json={'person_ids': [newcomer['id']]}).status_code == 403
    assert client.delete('/api/v1/groups/' + gid + '/members/' + member['id'], headers=ha).status_code == 403
    # Admin can change roles when permission allows it, but cannot change the owner or self.
    changed_role = client.patch('/api/v1/groups/' + gid + '/members/' + member['id'], headers=ha, json={'role': 'admin'})
    assert changed_role.status_code == 200, changed_role.text
    assert changed_role.json()['can']['edit_info'] is False
    messages = client.get(base + '/messages', headers=ho).json()
    assert 'Борис Админ' in messages[-1]['text'] and 'назначил' in messages[-1]['text']
    assert client.patch('/api/v1/groups/' + gid + '/members/' + owner['id'], headers=ha, json={'role': 'admin'}).status_code == 422

    # Open adding to everyone, then a regular member adds a participant.
    opened = client.patch('/api/v1/groups/' + gid + '/permissions', headers=ho, json={
        'edit_info': 'owner', 'add_members': 'all', 'remove_members': 'owner', 'change_roles': 'admins',
    })
    assert opened.status_code == 200
    added = client.post('/api/v1/groups/' + gid + '/members', headers=hm, json={'person_ids': [newcomer['id']]})
    assert added.status_code == 200 and added.json()['member_count'] == 5
    messages = client.get(base + '/messages', headers=ho).json()
    assert messages[-1]['kind'] == 'system' and 'добавила участника: Дарья Новая' in messages[-1]['text']

    # Open editing to everyone: a regular member can edit title and photo permission path is allowed too.
    opened_all = client.patch('/api/v1/groups/' + gid + '/permissions', headers=ho, json={
        'edit_info': 'all', 'add_members': 'all', 'remove_members': 'owner', 'change_roles': 'admins',
    })
    assert opened_all.status_code == 200
    assert client.patch('/api/v1/groups/' + gid, headers=hm, json={'title': 'Имя от участника'}).status_code == 200

    # Owner removes a participant; system event records the actor and target.
    removed = client.delete('/api/v1/groups/' + gid + '/members/' + third['id'], headers=ho)
    assert removed.status_code == 200 and removed.json()['member_count'] == 4
    messages = client.get(base + '/messages', headers=ho).json()
    assert 'исключила участника: Глеб Третий' in messages[-1]['text']
    # A participant who leaves produces a system event and loses access.
    assert client.post('/api/v1/groups/' + gid + '/leave', headers=ht).status_code == 404  # already removed
    assert client.post('/api/v1/groups/' + gid + '/leave', headers=hn).json()['deleted'] is False
    remaining = client.get(base + '/messages', headers=ho).json()
    assert 'Дарья Новая' in remaining[-1]['text'] and 'покинула группу' in remaining[-1]['text']
