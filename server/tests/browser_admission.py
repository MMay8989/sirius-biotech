"""Run the local browser acceptance scenarios against browser_stand."""
import json
import os
import re
from datetime import datetime, timezone
from pathlib import Path
from time import monotonic

from playwright.sync_api import expect, sync_playwright

base = 'http://127.0.0.1:' + os.environ.get('SBS_TEST_PORT', '3000')
stand = Path(os.environ['SBS_TEST_STAND'])
codes = json.loads((stand / 'codes.json').read_text())


def panel(context, code):
    page = context.new_page()
    assert page.goto(base + '/admin').status == 200
    page.locator('#code').fill(code)
    page.locator('#login-form button').click()
    expect(page.locator('#workspace')).to_be_visible()
    expect(page.locator('#records')).to_have_attribute('aria-busy', 'false')
    return page


def section(page, kind):
    page.locator(f'[data-kind="{kind}"]').click()
    expect(page.locator('#records')).to_have_attribute('aria-busy', 'false')


def csrf(page):
    return {'X-CSRF-Token': page.evaluate("sessionStorage.getItem('sbs_csrf')")}


def create(api, page, **fields):
    response = api.post(base + '/admin/api/participants', headers=csrf(page), data=fields)
    assert response.status == 201, response.text()
    return response.json()


def new_attendee(page):
    page.locator('#new').click()
    for key, value in dict(first_name='Тест', last_name='Допуск', patronymic='Сценариевич',
                           company='Лаборатория Демо', position='Проверка',
                           recovery_email='attendee@example.invalid', name='Демонстрационный профиль').items():
        page.locator(f'#fields [name="{key}"]').fill(value)
    page.locator('#save').click()
    expect(page.locator('#editor')).to_be_hidden()
    expect(page.locator('#secret')).to_have_text(re.compile(r'^\d{6}$'))
    code = page.locator('#secret').inner_text()
    page.locator('#hide-secret').click()
    return code


def find(page, query):
    page.locator('#search').fill(query)
    expect(page.locator('#records .record h2')).to_have_text('Демонстрационный профиль', timeout=2500)


def attendee_row(page):
    return page.locator('#records article').filter(has_text='Демонстрационный профиль')


def action(page, name, confirm=False):
    row = attendee_row(page)
    row.locator('summary').click()
    if confirm:
        page.once('dialog', lambda dialog: dialog.accept())
    row.get_by_role('button', name=name, exact=True).click()


def enter_app(page):
    page.locator('.event-card-button').click()
    page.get_by_role('button', name='Открыть', exact=True).click()
    page.get_by_role('button', name='Войти', exact=True).click()
    expect(page.locator('input[name=code]')).to_be_visible()


def sign_in(page, code, status=200):
    with page.expect_response(lambda r: r.url.endswith('/api/v1/auth/login')) as reply:
        pin = page.locator('input[name=code]')
        if pin.input_value() == code:
            pin.clear()
        pin.fill(code)
    assert reply.value.status == status
    if status == 200:
        expect(page.get_by_role('button', name='Настройки', exact=True)).to_be_visible()
        expect(page.locator('#notice')).to_be_hidden(timeout=2000)
    else:
        expect(page.locator('input[name=code]')).to_be_enabled()
        expect(page.locator('#notice')).to_contain_text('Некорректный ID')


def private_rows(page):
    return page.evaluate("""() => new Promise((resolve, reject) => {
        const db = indexedDB.open('sbs-private-v1');
        db.onerror = () => reject(db.error);
        db.onsuccess = () => {
            const connection = db.result;
            const tx = connection.transaction('reads', 'readonly');
            const count = tx.objectStore('reads').count();
            tx.oncomplete = () => { connection.close(); resolve(count.result); };
        };
    })""")


def main():
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=os.environ.get('SBS_CHROMIUM'))
        admin_context = browser.new_context(viewport={'width': 1280, 'height': 900})
        org_context = browser.new_context(viewport={'width': 1280, 'height': 900})
        viewer_context = browser.new_context(viewport={'width': 1280, 'height': 900})
        person_context = browser.new_context(viewport={'width': 430, 'height': 860}, reduced_motion='reduce', timezone_id='Europe/Moscow')
        admin = panel(admin_context, codes['ADMIN_CODE'])
        org_creds = create(admin_context.request, admin, name='Организатор Демо', role='organizer')
        meeting_partner = create(admin_context.request, admin, name='Второй участник Демо')
        org = panel(org_context, org_creds['code'])
        viewer = panel(viewer_context, codes['ADMIN_VIEWER_CODE'])
        expect(viewer.locator('#new')).to_be_hidden()
        section(viewer, 'people')
        expect(viewer.locator('#new')).to_be_hidden()
        expect(viewer.locator('#read-only-indicator')).to_be_visible()
        section(org, 'people')
        code = new_attendee(org)
        action(org, 'Показать код')
        expect(org.locator('#secret')).to_have_text(code)
        org.locator('#hide-secret').click()
        for key in ('Тест', 'Допуск', 'Сценариевич', 'Лаборатория Демо', 'Проверка', 'ATTENDEE@EXAMPLE.INVALID'):
            find(org, key)
        print('PASS participant search by name, organization, position and email', flush=True)
        org.locator('#search').fill('')
        expect(viewer.get_by_text('Демонстрационный профиль', exact=True)).to_be_visible(timeout=9000)
        expect(viewer.locator('#records summary')).to_have_count(0)
        print('PASS viewer controls stay read-only after automatic synchronization', flush=True)
        attendee = person_context.new_page()
        assert attendee.goto(base + '/app/').status == 200
        for _ in range(3):
            attendee.get_by_role('button', name='Продолжить', exact=True).click()
        attendee.locator('input[name=agreement0]').check()
        attendee.locator('input[name=agreement1]').check()
        attendee.get_by_role('button', name='Продолжить', exact=True).click()
        enter_app(attendee)
        sign_in(attendee, code)
        print('PASS attendee PWA login', flush=True)
        deadline = monotonic() + 18
        while not attendee.evaluate("() => Boolean(navigator.serviceWorker.controller)"):
            assert monotonic() < deadline, 'Service worker did not take control'
            attendee.wait_for_timeout(200)
        assert private_rows(attendee) >= 3
        token = attendee.evaluate("localStorage.getItem('sbs-token')")
        session = {'Authorization': 'Bearer ' + token}

        action(org, 'Закрыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ закрыт', exact=True)).to_be_visible()
        attendee.get_by_role('button', name='Встречи', exact=True).click()
        expect(attendee.locator('.event-card-button')).to_be_visible()
        assert not attendee.evaluate("localStorage.getItem('sbs-token')") and private_rows(attendee) == 0
        assert person_context.request.get(base + '/api/v1/profile', headers=session).status == 401
        enter_app(attendee)
        sign_in(attendee, code, 401)
        action(org, 'Открыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ открыт', exact=True)).to_be_visible()
        sign_in(attendee, code)

        person_context.set_offline(True)
        attendee.reload()
        expect(attendee.get_by_role('button', name='Настройки', exact=True)).to_be_visible()
        assert private_rows(attendee) >= 3
        action(org, 'Закрыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ закрыт', exact=True)).to_be_visible()
        expect(attendee.get_by_role('button', name='Настройки', exact=True)).to_be_visible()
        person_context.set_offline(False)
        expect(attendee.locator('.event-card-button')).to_be_visible(timeout=20000)
        assert not attendee.evaluate("localStorage.getItem('sbs-token')") and private_rows(attendee) == 0
        print('PASS online revocation and offline cache / reconnect', flush=True)

        action(org, 'Открыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ открыт', exact=True)).to_be_visible()
        enter_app(attendee)
        sign_in(attendee, code)
        person_context.set_offline(True)
        expect(attendee.locator('#notice')).to_contain_text('Отсутствует подключение')
        attendee.evaluate("""() => {
            Object.defineProperty(document, 'visibilityState', {configurable: true, value: 'hidden'});
            window.demoOnline = new Promise(resolve => addEventListener('online', resolve, {once: true}));
        }""")
        action(org, 'Закрыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ закрыт', exact=True)).to_be_visible()
        person_context.set_offline(False)
        attendee.evaluate('() => window.demoOnline')
        attendee.evaluate("""() => {
            delete document.visibilityState;
            document.dispatchEvent(new Event('visibilitychange'));
        }""")
        expect(attendee.locator('.event-card-button')).to_be_visible(timeout=4500)
        print('PASS revoke detected when returning to the foreground after reconnect', flush=True)
        assert not attendee.evaluate("localStorage.getItem('sbs-token')") and private_rows(attendee) == 0

        action(org, 'Открыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ открыт', exact=True)).to_be_visible()
        enter_app(attendee)
        sign_in(attendee, code)
        action(org, 'Новый код', confirm=True)
        expect(org.locator('#secret')).to_have_text(re.compile(r'^\d{6}$'))
        replacement = org.locator('#secret').inner_text()
        assert replacement != code
        org.locator('#hide-secret').click()
        attendee.get_by_role('button', name='Встречи', exact=True).click()
        expect(attendee.locator('.event-card-button')).to_be_visible()
        enter_app(attendee)
        sign_in(attendee, code, 401)
        sign_in(attendee, replacement)
        print('PASS role login, registration, code view, revoke/restore, code rotation', flush=True)

        section(viewer, 'people')
        viewer.locator('#refresh').click()
        expect(viewer.locator('#records')).to_have_attribute('aria-busy', 'false')
        expect(viewer.locator('#new')).to_be_hidden()
        expect(viewer.locator('#records summary')).to_have_count(0)
        viewed = viewer.locator('article').filter(has_text='Демонстрационный профиль')
        viewed.get_by_role('button', name='Просмотреть', exact=True).click()
        expect(viewer.locator('#editor')).to_be_visible()
        expect(viewer.locator('#fields [name="company"]')).to_have_attribute('readonly', '')
        expect(viewer.locator('#save')).to_be_hidden()
        viewer.locator('#close').click()
        viewer.screenshot(path=str(stand / 'viewer.png'), animations='disabled')

        section(org, 'sessions')
        org.locator('#new').click()
        org.locator('#fields [name="title"]').fill('Демонстрационный слот')
        org.locator('#fields [name="date"]').fill('2027-05-20')
        org.locator('#fields [name="start_time"]').fill('09:00')
        org.locator('#fields [name="end_time"]').fill('09:30')
        org.locator('#fields [name="room"]').fill('Стол Демо')
        org.locator('#fields [name="label"]').select_option('PUBLISHED')
        org.locator('#save').click()
        expect(org.get_by_text('Демонстрационный слот', exact=True)).to_be_visible()
        published = org_context.request.get(base + '/admin/api/sessions').json()
        session_id = next(item['id'] for item in published if item['title'] == 'Демонстрационный слот')
        token = attendee.evaluate("localStorage.getItem('sbs-token')")
        session = {'Authorization': 'Bearer ' + token}
        question = person_context.request.post(base + f'/api/v1/sessions/{session_id}/questions',
                                               headers=session, data={'text': 'Вопрос для демонстрации'})
        assert question.status == 201
        section(viewer, 'questions')
        expect(viewer.get_by_text('Вопрос для демонстрации', exact=True)).to_be_visible()
        expect(viewer.locator('.question-form select')).to_be_disabled()
        expect(viewer.locator('.question-form button')).to_be_hidden()
        viewer.locator('#logout').click()
        expect(viewer.locator('#login-form')).to_be_visible()
        assert viewer_context.request.get(base + '/admin/api/session').status == 401
        print('PASS viewer manual refresh, section switch, questions and logout', flush=True)

        partner_login = person_context.request.post(base + '/api/v1/auth/login', data={'code': meeting_partner['code']})
        assert partner_login.status == 200
        partner_headers = {'Authorization': 'Bearer ' + partner_login.json()['access_token']}
        slots = {'items': [{'start': '2027-05-20T09:00:00+03:00', 'end': '2027-05-20T11:00:00+03:00'}]}
        assert person_context.request.put(base + '/api/v1/meeting-availability', headers=partner_headers, data=slots).status == 200
        assert person_context.request.get(base + '/api/v1/meeting-options',
                                          params={'person_id': meeting_partner['profile']['id']}, headers=session).json()['available']['peer'] == slots['items']
        attendee.clock.set_fixed_time(datetime(2027, 5, 19, 12, tzinfo=timezone.utc))
        attendee.get_by_role('button', name='Встречи', exact=True).click()
        attendee.locator('.native-empty').get_by_role('button', name='Назначить встречу').click()
        attendee.get_by_role('button', name='Второй участник Демо').click()
        attendee.locator('[name=title]').fill('Демонстрационная встреча')
        attendee.locator('.native-detail-choice').filter(has_text='Выбрать дату и время').click()
        attendee.locator('[data-value="2027-05-20"]').click()
        attendee.locator('[data-value="09:00"]').click()
        attendee.get_by_role('button', name='Выбрать', exact=True).click()
        attendee.locator('.native-detail-choice').filter(has_text='Выбрать место').click()
        attendee.locator('.venue-event').get_by_role('button', name='Поиск', exact=True).click(timeout=25000)
        attendee.get_by_role('searchbox', name='Куда', exact=True).fill('2296')
        attendee.locator('.venue-search-result').filter(has_text='Стол справочной библиотеки').first.click(timeout=10000)
        expect(attendee.locator('.native-detail-choice').filter(has_text='Стол справочной библиотеки')).to_be_visible()
        attendee.screenshot(path=str(stand / 'meeting.png'), animations='disabled')
        attendee.get_by_role('button', name='Пригласить', exact=True).click()
        expect(attendee.get_by_text('Демонстрационная встреча', exact=True)).to_be_visible()
        [meeting] = person_context.request.get(base + '/api/v1/meetings', headers=partner_headers).json()
        assert meeting['starts_at'] == '2027-05-20T06:00:00+00:00'
        assert 'Стол справочной библиотеки' in meeting['location']
        print('PASS demo programme slot, participant availability and existing map location', flush=True)

        section(org, 'people')
        org.locator('#search').fill('Демонстрационный профиль')
        action(org, 'Закрыть доступ', confirm=True)
        expect(attendee_row(org).get_by_text('Участник · Доступ закрыт', exact=True)).to_be_visible()
        org.screenshot(path=str(stand / 'revoked.png'), animations='disabled')

        browser.close()


if __name__ == '__main__':
    main()
