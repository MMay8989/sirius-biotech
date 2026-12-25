'use strict';
const $ = id => document.getElementById(id);
let csrf = sessionStorage.getItem('sbs_csrf') || '';
let kind = 'sessions', editing = null, editorKind = '', feedbackOffset = 0, generation = 0, profile = null, records = [], sessions = [];
const sectionCache=new Map();let latestRevision=null,revisionTimer,loadingSections=0;
const cacheChannel=typeof BroadcastChannel==='function'?new BroadcastChannel('sbs-admin-updates'):null;
const sections = {
  sessions: ['Программа', 'Сессии, время и залы вашего события.', 'Добавить сессию'],
  people: ['Участники', 'Регистрация участников', 'Зарегистрировать участника'],
  posts: ['Новости', 'Важные сообщения для участников.', 'Добавить новость'],
  partners: ['Партнёры', 'Организации, которые поддерживают событие.', 'Добавить партнёра'],
  questions: ['Вопросы', 'Обращения участников к сессиям программы.'],
  ratings: ['Оценки', 'Отзывы участников о сессиях программы.'],
  recovery: ['Участники', 'Помощь со входом'],
  polls: ['Опросы (Polls)', 'Активные опросы участников, распределение голосов и публикация новых опросов.'],
  exhibitors: ['Партнёры (Стенды 9–31)', 'Все 23 экспонента «Сириус.Биотех 2027»: стенды, категории, представители и бронирования.'],
  components: ['Компоненты саммита', 'Управление флагами функций и модулями платформы в реальном времени.']
};
const labels = {DRAFT:'Черновик',PUBLISHED:'Опубликовано',ARCHIVE2026:'Архив · 2026',ADAPTED2027:'Программа · 2027',pending:'Ожидает ответа',answered:'Отвечен',hidden:'Скрыт',attendee:'Участник',organizer:'Организатор',admin:'Администратор',active:'Активный',closed:'Закрыт'};
const EXHIBITOR_CATEGORIES = {pharma:'Фармацевтика',biotech:'Биотех',cro_cdmo:'CRO / CDMO',equipment:'Оборудование',reagents:'Реагенты',media:'Медиа'};
const EXHIBITOR_TIERS = {platinum:'Platinum',gold:'Gold',silver:'Silver',standard:'Standard',media:'Media'};
const PRIMARY_FEATURE_FLAGS = [
  {key:'polls',title:'Опросы (Polls)',description:'Интерактивные опросы участников и распределение голосов в реальном времени.'},
  {key:'partners',title:'Партнёры и стенды 9–31',description:'Каталог 23 экспонентов и бронирование 15-минутных слотов со специалистами.'},
  {key:'qr',title:'QR-бейдж и сканирование',description:'Ротируемый HMAC QR-бейдж, обмен контактами и чек-ин встреч.'},
  {key:'recsys',title:'Рекомендации (RecSys)',description:'Персональный подбор контактов и сессий по профилю и научным интересам.'},
  {key:'floor2_map',title:'Карта 2-го этажа',description:'Интерактивный план залов, зоны партнёринга и стендов 9–31.'},
  {key:'dark_mode',title:'Тёмная тема',description:'Поддержка переключения светлой и тёмной темы интерфейса.'},
  {key:'i18n',title:'Мультиязычность (i18n)',description:'Переключение языка интерфейса (RU / EN) для участников саммита.'}
];
const BASE_COMPONENT_TITLES = {
  schedule:'Программа',
  people:'Участники',
  chats:'Чаты',
  meetings:'Встречи',
  map:'Карта площадки',
  materials:'Материалы и FAQ',
  availability:'Моё время встреч'
};
const isViewer = () => profile?.role === 'viewer';
const feedback = () => ['questions','ratings'].includes(kind);
const isExtendedSection = (section = kind) => ['polls','exhibitors','components'].includes(section);
const endpoint = (section = kind) => '/admin/api/' + (section === 'people' ? 'participants' : section);
const pathId = value => encodeURIComponent(value);
let pollItems = [], exhibitorItems = [], componentData = null;
const exhibitorLoads = new Map();
const apiAuth = (() => {
  let pendingCode = '';
  let token = sessionStorage.getItem('sbs_admin_api_token') || '';
  let exchangePromise = null;
  function setPending(code) { pendingCode = code || ''; }
  function clear() { pendingCode = ''; token = ''; exchangePromise = null; sessionStorage.removeItem('sbs_admin_api_token'); }
  function currentToken() {
    if (token) return token;
    const stored = sessionStorage.getItem('sbs_admin_api_token') || '';
    if (stored) { token = stored; return token; }
    return '';
  }
  async function exchangeCode(code) {
    const clean = (code || '').trim();
    if (!clean) return '';
    let res;
    try {
      res = await fetch('/api/v1/auth/login', {
        method: 'POST',
        cache: 'no-store',
        credentials: 'same-origin',
        headers: {'Content-Type':'application/json'},
        body: JSON.stringify({code: clean})
      });
    } catch {
      throw new Error('Проверьте интернет-соединение и повторите попытку.');
    }
    let data = null;
    try { data = await res.json(); } catch {}
    if (!res.ok) {
      if (res.status === 401) throw new Error('Код не подошёл. Проверьте его и попробуйте снова.');
      if (res.status === 403) throw new Error(typeof data?.detail === 'string' && /[А-Яа-я]/.test(data.detail) ? data.detail : 'Недостаточно прав для API-доступа.');
      if (res.status === 429) throw new Error('Слишком много попыток. Подождите и попробуйте позже.');
      throw new Error('Не удалось подтвердить API-доступ.');
    }
    if (data?.access_token) {
      token = data.access_token;
      sessionStorage.setItem('sbs_admin_api_token', token);
      return token;
    }
    return '';
  }
  async function ensureToken() {
    const existing = currentToken();
    if (existing) return existing;
    if (isViewer() || !pendingCode) return '';
    if (!exchangePromise) {
      const codeToUse = pendingCode;
      pendingCode = '';
      exchangePromise = exchangeCode(codeToUse).catch(() => '').finally(() => { exchangePromise = null; });
    }
    return exchangePromise;
  }
  function invalidateToken() { token = ''; sessionStorage.removeItem('sbs_admin_api_token'); }
  return {setPending, clear, currentToken, ensureToken, exchangeCode, invalidateToken};
})();
function pluralRu(count, one, few, many) {
  const abs = Math.abs(Number(count) || 0) % 100;
  const last = abs % 10;
  if (abs > 10 && abs < 20) return many;
  if (last > 1 && last < 5) return few;
  if (last === 1) return one;
  return many;
}
function el(tag, text, className) { const node = document.createElement(tag); if (text !== undefined) node.textContent = text; if (className) node.className = className; return node; }
function status(text, error = false) { $('status').textContent = text; $('status').classList.toggle('error', error); }
function hideSecret() { $('secret').textContent = ''; $('secret-panel').hidden = true; }
function syncPollFormState() {
  const panel = $('poll-create-panel');
  if (!panel) return;
  const readonly = isViewer();
  const hidden = kind !== 'polls' || readonly;
  panel.hidden = hidden;
  panel.querySelectorAll('input,textarea,select,button').forEach(control => {
    control.disabled = readonly;
  });
  const list = $('poll-options-list');
  const addBtn = $('poll-add-option');
  if (list && addBtn) {
    const rows = [...list.querySelectorAll('.poll-option-row')];
    rows.forEach(row => {
      const remove = row.querySelector('button');
      if (remove) {
        remove.hidden = rows.length <= 2;
        remove.disabled = readonly || rows.length <= 2;
      }
    });
    addBtn.disabled = readonly || rows.length >= 12;
  }
}
function signedOut() {
  sectionCache.clear();latestRevision=null;clearTimeout(revisionTimer);
  apiAuth.clear(); pollItems = []; exhibitorItems = []; exhibitorLoads.clear(); componentData = null;
  csrf = ''; profile = null; sessionStorage.removeItem('sbs_csrf'); generation++;
  hideSecret(); records = []; sessions = []; $('records').replaceChildren(); $('editor').close(); $('fields').replaceChildren();
  if ($('poll-create-panel')) $('poll-create-panel').hidden = true;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = true;
  if ($('exhibitor-category')) $('exhibitor-category').value = '';
  if ($('section-summary')) { $('section-summary').hidden = true; $('section-summary').replaceChildren(); }
  $('workspace').hidden = true; $('logout').hidden = true; $('login').hidden = false; $('read-only-indicator').hidden=true;
}
async function api(path, method = 'GET', body, snapshot = false) {
  const usedCsrf=csrf;
  let res;
  try { res = await fetch(path, {method, cache:'no-store', credentials:'same-origin', headers:{...(body instanceof FormData ? {} : {'Content-Type':'application/json'}),'X-CSRF-Token':csrf}, body:body === undefined ? undefined : body instanceof FormData ? body : JSON.stringify(body)}); }
  catch { throw new Error('Проверьте интернет-соединение и повторите попытку.'); }
  let data;
  try { data = await res.json(); } catch { throw new Error('Не удалось получить ответ. Попробуйте ещё раз.'); }
  if (!res.ok) {
    if (res.status === 401 && path !== '/admin/login') { signedOut(); $('login-error').textContent = 'Сессия завершена. Войдите снова.'; }
    const messages = {401:'Код не подошёл. Проверьте его и попробуйте снова.',403:'Недостаточно прав для этого действия. Проверьте доступ организатора.',404:'Запись больше не доступна. Обновите раздел.',409: typeof data.detail === 'string' ? data.detail : 'Действие недоступно для этой записи.',422: typeof data.detail === 'string' && /[А-Яа-я]/.test(data.detail) ? data.detail : 'Проверьте заполнение и длину полей.',429:'Слишком много попыток. Подождите и попробуйте позже.'};
    throw new Error(messages[res.status] || 'Не удалось выполнить действие. Повторите попытку.');
  }
  if(usedCsrf!==csrf)throw new Error('Сессия изменилась.');
  if(method!=='GET' && path.startsWith('/admin/api/') && !path.endsWith('/code/view') && !path.endsWith('/participant-avatar')){sectionCache.clear();latestRevision=null;cacheChannel?.postMessage({type:'changed'});}
  return snapshot?{data,revision:res.headers.get('X-SBS-Revision')}:data;
}
async function v1Api(path, method = 'GET', body, {auth = true} = {}) {
  const usedCsrf = csrf;
  const doFetch = async (bearer) => {
    const headers = {'Content-Type':'application/json'};
    if (csrf) headers['X-CSRF-Token'] = csrf;
    if (bearer) headers.Authorization = 'Bearer ' + bearer;
    let res;
    try {
      res = await fetch(path, {
        method,
        cache: 'no-store',
        credentials: 'same-origin',
        headers,
        body: body === undefined ? undefined : JSON.stringify(body)
      });
    } catch {
      throw new Error('Проверьте интернет-соединение и повторите попытку.');
    }
    let data = null;
    try { data = await res.json(); } catch {}
    return {res, data};
  };
  let bearer = auth ? await apiAuth.ensureToken() : '';
  let {res, data} = await doFetch(bearer);
  if (res.status === 401 && auth && bearer) {
    apiAuth.invalidateToken();
    const refreshed = await apiAuth.ensureToken();
    if (refreshed && refreshed !== bearer) {
      bearer = refreshed;
      ({res, data} = await doFetch(bearer));
    }
  }
  if (usedCsrf !== csrf) throw new Error('Сессия изменилась.');
  if (!res.ok) {
    const detail = typeof data?.detail === 'string' ? data.detail : '';
    const messages = {
      401: 'Требуется API-сессия организатора для загрузки этого раздела.',
      403: /[А-Яа-я]/.test(detail) ? detail : 'Недостаточно прав для этого действия. Проверьте доступ организатора.',
      404: 'Ресурс не найден. Обновите раздел.',
      409: /[А-Яа-я]/.test(detail) ? detail : 'Действие недоступно для этой записи.',
      422: /[А-Яа-я]/.test(detail) ? detail : 'Проверьте заполнение полей.',
      429: 'Слишком много попыток. Подождите и попробуйте позже.',
      503: /[А-Яа-я]/.test(detail) ? detail : 'Сервис временно недоступен.'
    };
    const error = new Error(messages[res.status] || 'Не удалось выполнить запрос. Повторите попытку.');
    error.status = res.status;
    if (res.status === 401) error.authRequired = true;
    throw error;
  }
  return data;
}
function showWorkspace(user) {
  profile = user;
  if (isViewer()) apiAuth.clear();
  $('login').hidden = true; $('workspace').hidden = false; $('logout').hidden = false; $('read-only-indicator').hidden = !isViewer();
  syncPollFormState();
}
async function action(target, work) { target.disabled = true; try { await work(); } catch (error) { status(error.message, true); } finally { target.disabled = false; } }
function button(text, work, className = 'quiet') { const node = el('button', text, className); node.type = 'button'; node.onclick = () => action(node, work); return node; }
$('login-form').onsubmit = async event => {
  event.preventDefault(); const submit = event.target.querySelector('button'); submit.disabled = true; $('login-error').textContent = '';
  const enteredCode = $('code').value;
  try {
    const data = await api('/admin/login','POST',{code:enteredCode});
    csrf = data.csrf_token; sessionStorage.setItem('sbs_csrf',csrf); $('code').value = '';
    if (data.profile?.role !== 'viewer') apiAuth.setPending(enteredCode); else apiAuth.clear();
    showWorkspace(data.profile); await load();scheduleRevisionCheck();
  }
  catch (error) { $('login-error').textContent = error.message; } finally { submit.disabled = false; }
};
$('logout').onclick = () => action($('logout'), async () => { await api('/admin/logout','POST',{}); signedOut();cacheChannel?.postMessage({type:'logout'});status(''); $('code').focus(); });
$('hide-secret').onclick = hideSecret;
function oneTime(code) { $('secret').textContent = code; $('secret-panel').hidden = false; $('secret-panel').scrollIntoView({block:'nearest',behavior:'smooth'}); }
function dateText(value) { if (!value) return ''; const date = new Date(value); return Number.isNaN(date.getTime()) ? value : new Intl.DateTimeFormat('ru-RU',{dateStyle:'medium',timeStyle:'short'}).format(date); }
function empty(text) { const node = el('div',undefined,'empty'); node.append(el('h2','Здесь пока ничего нет'),el('p',text)); return node; }
const recordFingerprints=new WeakMap();
function renderSummaryChips(items) {
  const strip = $('section-summary');
  if (!strip) return;
  if (!items || !items.length) { strip.hidden = true; strip.replaceChildren(); return; }
  strip.replaceChildren(...items.map(([label, value]) => {
    const chip = el('div', undefined, 'summary-chip');
    chip.append(el('strong', String(value)), el('span', label));
    return chip;
  }));
  strip.hidden = false;
}
function renderApiAuthPrompt(title, note) {
  renderSummaryChips([]);
  const container = $('records');
  if (isViewer()) {
    const box = empty(note || 'Просмотр этого раздела через API v1 требует учётной записи организатора.');
    box.firstChild.textContent = title || 'Недоступно в режиме только просмотра';
    container.replaceChildren(box);
    return;
  }
  const card = el('section', undefined, 'panel-card api-auth-card');
  card.append(el('h2', title || 'Подтвердите API-доступ организатора'), el('p', note || 'Введите код организатора, чтобы загрузить данные API v1 для этого раздела.'));
  const form = el('form', undefined, 'api-auth-form');
  const label = el('label', 'Код организатора');
  const input = el('input');
  input.type = 'password';
  input.required = true;
  input.maxLength = 256;
  input.autocomplete = 'current-password';
  label.append(input);
  const err = el('p', '', 'error');
  err.setAttribute('role', 'alert');
  const submit = el('button', 'Подключить и загрузить', 'primary');
  submit.type = 'submit';
  form.append(label, err, submit);
  form.addEventListener('submit', async event => {
    event.preventDefault();
    err.textContent = '';
    submit.disabled = true;
    try {
      await apiAuth.exchangeCode(input.value);
      input.value = '';
      await load();
    } catch (error) {
      err.textContent = error.message;
    } finally {
      submit.disabled = false;
    }
  });
  card.append(form);
  container.replaceChildren(card);
}
function renderPolls() {
  syncPollFormState();
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const totalVotesAll = pollItems.reduce((sum, p) => sum + (Number(p.total_votes) || 0), 0);
  const activeCount = pollItems.filter(p => p.status === 'active').length;
  renderSummaryChips([
    ['Всего опросов', pollItems.length],
    ['Активных', activeCount],
    ['Всего голосов', totalVotesAll]
  ]);
  const visible = pollItems.filter(poll => {
    if (!query) return true;
    const hay = [
      poll.question,
      poll.description,
      poll.status,
      labels[poll.status],
      poll.session_id,
      ...(poll.options || []).map(o => o.text)
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru');
    return hay.includes(query);
  });
  const container = $('records');
  if (!visible.length) {
    container.replaceChildren(empty(query ? 'Попробуйте другой запрос или очистите поиск.' : isViewer() ? 'Активных опросов пока нет.' : 'Создайте первый опрос с помощью формы выше.'));
    return;
  }
  const nodes = visible.map(poll => {
    const card = el('article', undefined, 'record poll-card');
    const body = el('div', undefined, 'record-body');
    const header = el('div', undefined, 'poll-header');
    const titleWrap = el('div');
    titleWrap.append(el('h2', poll.question));
    const metaParts = [dateText(poll.created_at), poll.session_id ? 'Сессия: ' + poll.session_id : ''].filter(Boolean);
    if (metaParts.length) titleWrap.append(el('p', metaParts.join(' · '), 'meta'));
    const badges = el('div', undefined, 'poll-badges');
    const votes = Number(poll.total_votes) || 0;
    badges.append(
      el('span', labels[poll.status] || poll.status, 'badge ' + (poll.status === 'active' ? 'published' : '')),
      el('span', votes + ' ' + pluralRu(votes, 'голос', 'голоса', 'голосов'), 'badge')
    );
    header.append(titleWrap, badges);
    body.append(header);
    if (poll.description) body.append(el('p', poll.description, 'poll-desc'));
    const list = el('ul', undefined, 'poll-options');
    (poll.options || []).forEach(opt => {
      const li = el('li', undefined, 'poll-option-item');
      const meta = el('div', undefined, 'poll-option-meta');
      const optVotes = Number(opt.votes) || 0;
      const pct = Number(opt.percentage) || 0;
      meta.append(
        el('span', opt.text, 'poll-option-label'),
        el('span', optVotes + ' ' + pluralRu(optVotes, 'голос', 'голоса', 'голосов') + ' · ' + pct.toFixed(1) + '%', 'poll-option-stat')
      );
      const bar = el('progress', undefined, 'poll-bar');
      bar.max = 100;
      bar.value = Math.max(0, Math.min(100, pct));
      bar.setAttribute('aria-label', opt.text + ': ' + pct.toFixed(1) + '%');
      li.append(meta, bar);
      list.append(li);
    });
    body.append(list);
    card.append(body);
    return card;
  });
  container.replaceChildren(...nodes);
}
function exhibitorBookingCount(item) {
  if (typeof item.booking_count === 'number') return item.booking_count;
  if (typeof item.bookings_count === 'number') return item.bookings_count;
  const loads = exhibitorLoads.get(item.id);
  if (!loads) return null;
  return Object.values(loads).reduce((sum, n) => sum + (Number(n) || 0), 0);
}
function renderExhibitors() {
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const categoryFilter = $('exhibitor-category')?.value || '';
  const visible = exhibitorItems.filter(item => {
    if (categoryFilter && item.category !== categoryFilter) return false;
    if (!query) return true;
    const catLabel = EXHIBITOR_CATEGORIES[item.category] || item.category;
    const hay = [
      String(item.booth_number),
      'стенд ' + item.booth_number,
      '№ ' + item.booth_number,
      item.floor2_place_id,
      item.name,
      item.category,
      catLabel,
      item.tier,
      item.description,
      ...(item.modalities || []),
      ...(item.offering_tags || []),
      ...(item.seeking_tags || []),
      ...(item.reps || []).flatMap(r => [r.name, r.title, r.specialty])
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru');
    return hay.includes(query);
  });
  const totalReps = visible.reduce((sum, item) => sum + ((item.reps || []).length), 0);
  const totalBookings = visible.reduce((sum, item) => sum + (exhibitorBookingCount(item) || 0), 0);
  const totalBookmarks = visible.reduce((sum, item) => sum + (Number(item.bookmark_count) || 0), 0);
  renderSummaryChips([
    ['Экспонентов', visible.length + ' / ' + exhibitorItems.length],
    ['Представителей', totalReps],
    ['Подтверждённых броней', totalBookings],
    ['В избранном', totalBookmarks]
  ]);
  const container = $('records');
  const openPartners = new Set([...container.querySelectorAll('details.reps-disclosure[open]')].map(node => node.dataset.partnerId));
  if (!visible.length) {
    container.replaceChildren(empty(query || categoryFilter ? 'По заданному фильтру стенды не найдены.' : 'Список партнёров пуст.'));
    return;
  }
  const wrap = el('div', undefined, 'table-wrap');
  const table = el('table', undefined, 'admin-table exhibitors-table');
  const thead = el('thead');
  const headRow = el('tr');
  ['Стенд', 'Партнёр', 'Категория', 'Представители', 'Бронирования'].forEach(col => headRow.append(el('th', col)));
  thead.append(headRow);
  const tbody = el('tbody');
  visible.forEach(item => {
    const tr = el('tr');
    const boothTd = el('td', undefined, 'booth-cell');
    boothTd.append(el('span', '№ ' + item.booth_number, 'booth-pill'));
    if (item.floor2_place_id) boothTd.append(el('span', item.floor2_place_id, 'booth-place-id'));

    const nameTd = el('td');
    const nameRow = el('div', undefined, 'partner-name-row');
    nameRow.append(el('span', item.name, 'partner-name'));
    if (item.tier) nameRow.append(el('span', EXHIBITOR_TIERS[item.tier] || item.tier, 'badge tier-' + item.tier));
    nameTd.append(nameRow);
    if (item.description) nameTd.append(el('p', item.description, 'partner-desc'));
    if (item.website && /^https?:\/\//i.test(item.website)) {
      const link = el('a', item.website.replace(/^https?:\/\//i, ''), 'partner-link');
      link.href = item.website;
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      nameTd.append(link);
    }

    const catTd = el('td', undefined, 'category-cell');
    catTd.append(el('span', EXHIBITOR_CATEGORIES[item.category] || item.category, 'badge'));

    const repsTd = el('td');
    const reps = Array.isArray(item.reps) ? item.reps : [];
    const countsBySpec = {};
    reps.forEach(rep => {
      const spec = rep.specialty || 'Другое';
      countsBySpec[spec] = (countsBySpec[spec] || 0) + 1;
    });
    repsTd.append(el('div', reps.length + ' ' + pluralRu(reps.length, 'представитель', 'представителя', 'представителей')));
    const chips = el('div', undefined, 'specialty-chips');
    Object.entries(countsBySpec).forEach(([spec, count]) => chips.append(el('span', spec + ': ' + count, 'specialty-chip')));
    if (chips.childElementCount) repsTd.append(chips);
    if (reps.length) {
      const details = el('details', undefined, 'reps-disclosure');
      details.dataset.partnerId = item.id;
      if (openPartners.has(item.id)) details.open = true;
      details.append(el('summary', 'Показать состав'));
      const repList = el('ul', undefined, 'reps-list');
      const loads = exhibitorLoads.get(item.id) || {};
      reps.forEach(rep => {
        const li = el('li');
        const repLoad = Number(loads[rep.id]) || 0;
        li.append(document.createTextNode(rep.name + ' (' + (rep.specialty || '—') + ')'));
        const metaText = [rep.title, repLoad ? repLoad + ' ' + pluralRu(repLoad, 'бронь', 'брони', 'броней') : ''].filter(Boolean).join(' · ');
        if (metaText) li.append(el('span', metaText, 'rep-meta'));
        repList.append(li);
      });
      details.append(repList);
      repsTd.append(details);
    }

    const bookTd = el('td', undefined, 'booking-count-cell');
    const count = exhibitorBookingCount(item);
    const bookingText = count === null ? '…' : count + ' ' + pluralRu(count, 'бронь', 'брони', 'броней');
    bookTd.append(
      el('span', bookingText, 'booking-count-main'),
      el('span', 'В избранном: ' + (Number(item.bookmark_count) || 0), 'booking-count-sub')
    );

    tr.append(boothTd, nameTd, catTd, repsTd, bookTd);
    tbody.append(tr);
  });
  table.append(thead, tbody);
  wrap.append(table);
  container.replaceChildren(wrap);
}
async function hydrateExhibitorBookings(ticket, owner) {
  const queue = exhibitorItems.filter(item => typeof item.booking_count !== 'number' && typeof item.bookings_count !== 'number');
  if (!queue.length) return;
  const batchSize = 6;
  for (let i = 0; i < queue.length; i += batchSize) {
    if (ticket !== generation || owner !== csrf || kind !== 'exhibitors') return;
    const chunk = queue.slice(i, i + batchSize);
    await Promise.all(chunk.map(async item => {
      try {
        const detail = await v1Api('/api/v1/partners/' + pathId(item.id));
        if (detail && typeof detail.rep_loads === 'object' && detail.rep_loads !== null) {
          exhibitorLoads.set(item.id, detail.rep_loads);
        } else {
          exhibitorLoads.set(item.id, {});
        }
      } catch {
        exhibitorLoads.set(item.id, {});
      }
    }));
    if (ticket === generation && owner === csrf && kind === 'exhibitors') renderExhibitors();
  }
}
async function toggleComponentFlag(key, enabled, config) {
  if (isViewer()) return null;
  const payload = config ? {enabled, config} : {enabled};
  try {
    return await v1Api('/api/v1/admin/components/' + pathId(key), 'PUT', payload);
  } catch (error) {
    if (error.status === 401) {
      return await api('/admin/api/components/' + pathId(key), 'PUT', payload);
    }
    throw error;
  }
}
function renderComponents() {
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const container = $('records');
  if (!componentData) {
    renderSummaryChips([]);
    container.replaceChildren(empty('Не удалось получить конфигурацию компонентов.'));
    return;
  }
  const byKey = new Map((componentData.components || []).map(item => [item.key, item]));
  const primarySet = new Set(PRIMARY_FEATURE_FLAGS.map(item => item.key));
  const primaryRows = PRIMARY_FEATURE_FLAGS.map(meta => {
    const existing = byKey.get(meta.key);
    return {
      key: meta.key,
      title: meta.title,
      description: meta.description,
      enabled: existing ? Boolean(existing.enabled) : true,
      persisted: Boolean(existing),
      config: existing?.config || {title: meta.title}
    };
  });
  const extraRows = (componentData.components || [])
    .filter(item => !primarySet.has(item.key))
    .sort((a, b) => ((a.config?.order ?? 999) - (b.config?.order ?? 999)) || a.key.localeCompare(b.key))
    .map(item => ({
      key: item.key,
      title: item.config?.title || BASE_COMPONENT_TITLES[item.key] || item.key,
      description: 'Базовый раздел платформы «Сириус.Биотех 2027».',
      enabled: Boolean(item.enabled),
      persisted: true,
      config: item.config || {}
    }));
  const updateComponentsSummary = () => {
    const enabledPrimary = primaryRows.filter(r => r.enabled).length;
    renderSummaryChips([
      ['Флаги саммита', enabledPrimary + ' / ' + primaryRows.length + ' вкл.'],
      ['Даты саммита', [componentData.forum_start, componentData.forum_end].filter(Boolean).join(' — ') || '—'],
      ['Режим', componentData.maintenance ? 'Техобслуживание' : componentData.forum_closed ? 'Архив' : 'Активный']
    ]);
  };
  updateComponentsSummary();
  const matches = row => !query || [row.key, row.title, row.description].join(' ').toLocaleLowerCase('ru').includes(query);
  const filteredPrimary = primaryRows.filter(matches);
  const filteredExtra = extraRows.filter(matches);
  if (!filteredPrimary.length && !filteredExtra.length) {
    container.replaceChildren(empty('По запросу компоненты не найдены.'));
    return;
  }
  const readonly = isViewer();
  const nodes = [];
  if (readonly) {
    nodes.push(el('p', 'Режим только просмотра: переключение флагов компонентов недоступно.', 'notice'));
  }
  const makeCard = row => {
    const card = el('article', undefined, 'record component-card' + (readonly ? ' is-readonly' : ''));
    const body = el('div', undefined, 'record-body');
    const titleRow = el('div', undefined, 'component-title-row');
    titleRow.append(el('h2', row.title), el('code', row.key, 'component-key'));
    const defaultBadge = !row.persisted ? el('span', 'По умолчанию', 'badge') : null;
    if (defaultBadge) titleRow.append(defaultBadge);
    body.append(titleRow, el('p', row.description, 'component-desc'));

    const control = el('div', undefined, 'toggle-control');
    const stateLabel = el('span', row.enabled ? 'Включено' : 'Отключено', 'toggle-state' + (row.enabled ? ' is-on' : ''));
    const switchLabel = el('label', undefined, 'toggle-switch');
    const input = el('input');
    input.type = 'checkbox';
    input.setAttribute('role', 'switch');
    input.checked = row.enabled;
    input.dataset.componentKey = row.key;
    input.setAttribute('aria-label', 'Компонент ' + row.title + ' (' + row.key + ')');
    if (readonly) {
      input.disabled = true;
      input.dataset.alwaysDisabled = 'true';
      input.setAttribute('aria-disabled', 'true');
    }
    input.addEventListener('change', async () => {
      if (isViewer()) { input.checked = row.enabled; return; }
      const nextEnabled = input.checked;
      input.disabled = true;
      status('');
      try {
        const updated = await toggleComponentFlag(row.key, nextEnabled, row.persisted ? null : {title: row.title});
        const finalEnabled = Boolean(updated?.enabled ?? nextEnabled);
        row.enabled = finalEnabled;
        row.persisted = true;
        if (defaultBadge && defaultBadge.isConnected) defaultBadge.remove();
        const list = componentData.components || (componentData.components = []);
        const idx = list.findIndex(item => item.key === row.key);
        const record = updated || {key: row.key, enabled: finalEnabled, config: row.config, config_json: JSON.stringify(row.config || {})};
        if (idx >= 0) list[idx] = record; else list.push(record);
        sectionCache.clear();
        latestRevision = null;
        cacheChannel?.postMessage({type:'changed'});
        stateLabel.textContent = finalEnabled ? 'Включено' : 'Отключено';
        stateLabel.classList.toggle('is-on', finalEnabled);
        updateComponentsSummary();
        status('Компонент «' + row.title + '» ' + (finalEnabled ? 'включён.' : 'отключён.'));
      } catch (error) {
        input.checked = !nextEnabled;
        status(error.message, true);
      } finally {
        if (!isViewer()) input.disabled = false;
      }
    });
    const track = el('span', undefined, 'toggle-track');
    track.setAttribute('aria-hidden', 'true');
    track.append(el('span', undefined, 'toggle-thumb'));
    switchLabel.append(input, track);
    control.append(stateLabel, switchLabel);
    card.append(body, control);
    return card;
  };
  if (filteredPrimary.length) {
    nodes.push(el('p', 'Флаги функций саммита', 'component-group-heading'));
    const grid = el('div', undefined, 'components-grid');
    filteredPrimary.forEach(row => grid.append(makeCard(row)));
    nodes.push(grid);
  }
  if (filteredExtra.length) {
    nodes.push(el('p', 'Базовые модули приложения', 'component-group-heading'));
    const grid = el('div', undefined, 'components-grid');
    filteredExtra.forEach(row => grid.append(makeCard(row)));
    nodes.push(grid);
  }
  container.replaceChildren(...nodes);
}
function render() {
  if (kind === 'polls') { renderPolls(); return; }
  if (kind === 'exhibitors') { renderExhibitors(); return; }
  if (kind === 'components') { renderComponents(); return; }
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const visible = records.filter(item => [item.title,item.name,item.company,item.position,item.text,item.person_name,item.surname,item.contact,item.recovery_email,item.last_name,item.first_name,item.patronymic,sessions.find(s => s.id === item.session_id)?.title].filter(Boolean).join(' ').toLocaleLowerCase('ru').includes(query));
  const container=$('records'), existing=new Map([...container.children].filter(row=>row.dataset.recordKey).map(row=>[row.dataset.recordKey,row]));let index=0;
  if (!visible.length) { container.replaceChildren(empty(query ? 'Попробуйте другое слово или очистите поиск.' : kind === 'recovery' ? 'Новые заявки на помощь со входом появятся здесь.' : feedback() ? 'Обращений по выбранным условиям пока нет.' : isViewer() ? 'Записи появятся здесь после добавления организатором.' : 'Добавьте первую запись с помощью кнопки вверху.')); return; }
  visible.forEach(item => {
    const key=kind+':'+(item.id || [item.session_id,item.person_id].join(':')), fingerprint=JSON.stringify([item,sessions.find(s=>s.id===item.session_id)?.title,profile?.role]);
    const previous=existing.get(key);if(previous && recordFingerprints.get(previous)===fingerprint){if(container.children[index]!==previous)container.insertBefore(previous,container.children[index]||null);index++;return;}
    const row = el('article',undefined,'record'), text = el('div',undefined,'record-body'), actions = el('div',undefined,'actions');
    if (kind === 'recovery') {
      text.append(el('h2',item.surname || 'Заявка участника'),el('p',item.contact,'contact'),el('p',dateText(item.created_at),'meta'),el('span',item.status === 'pending' ? 'Ожидает помощи' : 'Заявка получена','badge'));

    } else if (feedback()) {
      text.append(el('h2',kind === 'questions' ? item.text : 'Оценка: ' + item.value + ' из 5'));
      text.append(el('p',[sessions.find(s => s.id === item.session_id)?.title || '',item.person_name,dateText(item.created_at || item.updated_at)].filter(Boolean).join(' · '),'meta'));
      if (kind === 'questions') { text.append(el('span',labels[item.status] || 'Вопрос получен','badge')); text.append(questionForm(item)); }
      else if (!isViewer()) actions.append(button('Удалить оценку', async () => { if (!confirm('Удалить оценку? Участник сможет отправить новую.')) return; await api('/admin/api/ratings/' + pathId(item.session_id) + '/' + pathId(item.person_id),'DELETE'); await load(); },'quiet danger'));
    } else {
      text.append(el('h2',item.title || item.name));
      if (kind === 'people') {
        text.append(el('p',[item.company,item.position].filter(Boolean).join(' · '),'meta'));
        text.append(el('span',[labels[item.role] || 'Участник',item.active ? 'Доступ открыт' : 'Доступ закрыт'].join(' · '),'badge'));
        if (item.recovery_email) text.append(el('p',item.recovery_email,'contact'));
        if (item.avatar_url) { const image=el('img');image.src=item.avatar_url;image.alt='Фото участника';image.className='participant-photo';text.prepend(image); }
        const mailStates={queued:'Письмо в очереди',sending:'Отправляется',sent:'Принято почтовым сервером',failed:'Ошибка отправки',unknown:'Результат отправки неизвестен',cancelled:'Отправка отменена'};
        if(item.mail_status)text.append(el('p',(mailStates[item.mail_status.status] || item.mail_status.status)+(item.mail_status.last_error?' · '+item.mail_status.last_error:''),'meta'));
        const manageable = item.id !== 'admin' && (item.role !== 'organizer' || profile?.role === 'admin');
        if (isViewer()) {
          actions.append(button('Просмотреть', () => openEditor(item)));
        } else if (manageable) {
          actions.append(button('Изменить', () => openEditor(item)));
          const more=el('details',undefined,'participant-actions'),summary=el('summary','Действия ⋮'),menu=el('div',undefined,'participant-actions-menu');more.append(summary,menu);actions.append(more);menu.addEventListener('click',event=>{if(event.target.closest('button'))more.open=false;});
          more.addEventListener('toggle',()=>{if(more.open)document.querySelectorAll('.participant-actions[open]').forEach(other=>{if(other!==more)other.open=false;});});
          if(item.code_available)menu.append(button('Показать код',async()=>{const ticket=generation;const result=await api(endpoint('people')+'/'+pathId(item.id)+'/code/view','POST',{});if(ticket===generation&&csrf)oneTime(result.code);}));
          if(item.recovery_email && item.active)menu.append(button('Отправить код по email',async()=>{
            if(!item.code_available){if(!confirm('Старый код восстановить нельзя. Создать новый и отправить участнику? Прежний код и сеансы перестанут работать.'))return;const result=await api(endpoint('people')+'/'+pathId(item.id)+'/code','POST',{});oneTime(result.code);}
            else if(!confirm((item.mail_status?.status==='unknown'?'Результат предыдущей отправки неизвестен. Сначала проверьте получение письма. ':'')+'Отправить письмо с действующим кодом на '+item.recovery_email+'?'))return;
            await api(endpoint('people')+'/'+pathId(item.id)+'/invitation','POST',{});await load();status('Письмо добавлено в очередь отправки.');
          }));
          menu.append(button('Новый код', async () => { if (!confirm('Создать новый код? Предыдущий код и все сеансы участника перестанут работать.')) return; const ticket = generation; const result = await api(endpoint('people') + '/' + pathId(item.id) + '/code','POST',{}); if (ticket === generation && kind === 'people' && csrf) oneTime(result.code); }));
          menu.append(button(item.active ? 'Закрыть доступ' : 'Открыть доступ', async () => { if (!confirm(item.active ? 'Закрыть участнику доступ и завершить его сеансы?' : 'Открыть участнику доступ к событию?')) return; await api(endpoint('people') + '/' + pathId(item.id),'PATCH',{active:!item.active}); await load(); },item.active ? 'quiet danger' : 'quiet'));
          menu.append(button('Удалить',async()=>{if(!confirm('Удалить участника «'+item.name+'» из списка? Код и доступ перестанут действовать.'))return;await api(endpoint('people')+'/'+pathId(item.id),'DELETE');await load();status('Участник удалён.');},'quiet danger'));
        }
      } else {
        text.append(el('p',[item.date,[item.start_time,item.end_time].filter(Boolean).join('–'),item.room].filter(Boolean).join(' · '),'meta'));
        text.append(el('span',labels[item.label] || 'Не опубликовано','badge ' + (item.label === 'PUBLISHED' ? 'published' : '')));
        if (item.description) text.append(el('p',item.description,'excerpt'));
        if (isViewer()) {
          actions.append(button('Просмотреть', () => openEditor(item)));
        } else {
          if (item.label !== 'ARCHIVE2026') actions.append(button('Изменить', () => openEditor(item)));
          else actions.append(button('Создать копию', () => openEditor({...item,id:null,label:'DRAFT'})));
          const section = kind;
          actions.append(button('Удалить', async () => { if (!confirm('Удалить «' + item.title + '»? Действие нельзя отменить.')) return; await api(endpoint(section) + '/' + pathId(item.id),'DELETE'); await load(); },'quiet danger'));
        }
      }
    }
    row.dataset.recordKey=key;recordFingerprints.set(row,fingerprint);row.append(text);if(actions.childElementCount)row.append(actions);if(previous)previous.remove();container.insertBefore(row,container.children[index]||null);index++;
  });
  while(container.children.length>index)container.lastElementChild.remove();
  if(loadingSections || !$('freshness').hidden)lockRecords(true);
}
function questionForm(item) {
  const form = el('form',undefined,'question-form'), label = el('label','Ответ участнику'), response = el('textarea'), stateLabel = el('label','Статус вопроса'), state = el('select'), save = el('button','Сохранить ответ','primary'), error = el('p',undefined,'error');
  response.value = item.response || ''; response.maxLength = 10000; label.append(response);
  ['pending','answered','hidden'].forEach(value => state.add(new Option(labels[value],value))); state.value = item.status; stateLabel.append(state); save.type = 'submit'; error.setAttribute('role','alert'); form.append(label,stateLabel,error,save);
  form.onsubmit = async event => { event.preventDefault(); if (isViewer()) return; error.textContent = ''; if (state.value === 'answered' && !response.value.trim()) { error.textContent = 'Добавьте ответ участнику.'; response.focus(); return; } save.disabled = true;
    try { await api('/admin/api/questions/' + pathId(item.id),'PATCH',{status:state.value,response:response.value}); await load(); status('Ответ сохранён.'); } catch (e) { error.textContent = e.message; } finally { save.disabled = false; }
  }; if(isViewer()){response.readOnly=true;state.disabled=true;save.hidden=true;} return form;
}
function cacheKey(section=kind){return JSON.stringify([section,feedbackOffset,$('feedback-session').value,$('question-status').value]);}
function freshness(message){$('freshness').textContent=message;$('freshness').hidden=!message;}
function lockRecords(locked){$('records').querySelectorAll('button,summary,input[role="switch"]').forEach(node=>{if(node.tagName==='SUMMARY'){node.setAttribute('aria-disabled',String(locked));node.classList.toggle('is-locked',locked);}else node.disabled=locked||node.dataset.alwaysDisabled==='true';});}
async function loadExtended(section, {background=false}={}) {
  const ticket = ++generation, owner = csrf;
  loadingSections++;
  if (!background) { hideSecret(); status(''); }
  $('section-title').textContent = sections[section][0];
  $('section-description').textContent = sections[section][1] || '';
  $('section-description').hidden = !sections[section][1];
  $('new').textContent = ''; $('new').hidden = true;
  $('participant-tabs').hidden = true;
  $('mail-readiness').hidden = true; $('privacy-note').hidden = true;
  $('feedback-filters').hidden = true; $('question-status-label').hidden = true; $('feedback-pages').hidden = true;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = section !== 'exhibitors';
  syncPollFormState();
  $('search').placeholder = section === 'polls'
    ? 'Поиск по вопросу или вариантам ответа'
    : section === 'exhibitors'
      ? 'Стенд (9–31), компания, категория или представитель'
      : 'Поиск по названию или ключу компонента';
  if (!background) {
    renderSummaryChips([]);
    $('records').replaceChildren(el('p', 'Загружаем…', 'loading'));
  }
  $('records').setAttribute('aria-busy', 'true');
  try {
    if (section === 'polls') {
      const data = await v1Api('/api/v1/polls');
      if (ticket !== generation || owner !== csrf) return;
      pollItems = Array.isArray(data?.polls) ? data.polls : [];
      renderPolls();
      freshness('');
    } else if (section === 'exhibitors') {
      const data = await v1Api('/api/v1/partners');
      if (ticket !== generation || owner !== csrf) return;
      exhibitorItems = Array.isArray(data?.partners) ? data.partners : [];
      renderExhibitors();
      freshness('');
      hydrateExhibitorBookings(ticket, owner);
    } else if (section === 'components') {
      const data = await v1Api('/api/v1/config/components', 'GET', undefined, {auth: false});
      if (ticket !== generation || owner !== csrf) return;
      componentData = data;
      sectionCache.set(cacheKey(section), {records: data, sessions: [], revision: latestRevision});
      renderComponents();
      freshness('');
    }
  } catch (error) {
    if (ticket !== generation || owner !== csrf) return;
    if (error.authRequired) {
      renderApiAuthPrompt(
        section === 'polls' ? 'Доступ к опросам API v1' : 'Доступ к каталогу стендов 9–31',
        isViewer()
          ? 'Данные этого раздела API v1 требуют авторизованной сессии организатора и недоступны в режиме только просмотра.'
          : 'Введите код организатора для активации API-токена текущей сессии.'
      );
      freshness('');
    } else if (background) {
      freshness('Не удалось проверить обновления.');
    } else {
      renderSummaryChips([]);
      const box = empty('Проверьте соединение.');
      box.firstChild.textContent = 'Не удалось загрузить раздел';
      box.append(button('Повторить', () => load()));
      $('records').replaceChildren(box);
      status(error.message, true);
    }
  } finally {
    loadingSections--;
    if (ticket === generation) $('records').setAttribute('aria-busy', 'false');
  }
}
async function load({background=false}={}) {
  if (isExtendedSection(kind)) return loadExtended(kind, {background});
  const ticket=++generation,section=kind,isFeedback=feedback(),key=cacheKey(),owner=csrf;
  loadingSections++;
  if(!background){hideSecret();status('');}
  $('section-title').textContent=sections[section][0];$('section-description').hidden=true;
  $('new').textContent=sections[section][2]||'';$('new').hidden=isViewer() || !sections[section][2];
  $('participant-tabs').hidden=!['people','recovery'].includes(section);
  document.querySelectorAll('[data-participant-tab]').forEach(tab=>{const active=tab.dataset.participantTab===section;tab.classList.toggle('selected',active);tab.setAttribute('aria-current',active?'page':'false');});
  $('mail-readiness').hidden=true;$('privacy-note').hidden=true;
  $('feedback-filters').hidden=!isFeedback;$('question-status-label').hidden=section!=='questions';$('feedback-pages').hidden=!isFeedback;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = true;
  if ($('poll-create-panel')) $('poll-create-panel').hidden = true;
  renderSummaryChips([]);
  $('search').placeholder=section==='people'?'Имя, организация или email':section==='recovery'?'Фамилия или контакт':'Поиск';
  const cached=sectionCache.get(key);
  if(cached){records=cached.records;sessions=cached.sessions;if(!background)render();freshness('');lockRecords(true);}
  else if(!background){records=[];$('records').replaceChildren(el('p','Загружаем…','loading'));}
  lockRecords(true);$('records').setAttribute('aria-busy','true');
  const query=new URLSearchParams({limit:'50',offset:String(feedbackOffset)});
  if(isFeedback&&$('feedback-session').value)query.set('session_id',$('feedback-session').value);
  if(section==='questions'&&$('question-status').value)query.set('status',$('question-status').value);
  const path=endpoint(section)+(isFeedback?'?'+query:'');
  try {
    let result,sessionList;
    for(let attempt=0;attempt<3;attempt++){
      [result,sessionList]=await Promise.all([api(path,'GET',undefined,true),isFeedback?api('/admin/api/sessions','GET',undefined,true):Promise.resolve(null)]);
      if(ticket!==generation||owner!==csrf)return;
      if(!sessionList || result.revision===sessionList.revision)break;
      if(attempt===2)throw new Error('Данные изменяются. Повторяем обновление.');
    }
    records=result.data;sessions=sessionList?.data||[];
    if(isFeedback){const selected=$('feedback-session').value;$('feedback-session').replaceChildren(new Option('Все сессии',''));sessions.forEach(item=>$('feedback-session').add(new Option(item.title,item.id)));$('feedback-session').value=selected;}
    sectionCache.set(key,{records,sessions,revision:result.revision});if(sectionCache.size>32)sectionCache.delete(sectionCache.keys().next().value);
    latestRevision=result.revision;if(!cached || JSON.stringify(cached.records)!==JSON.stringify(records) || JSON.stringify(cached.sessions)!==JSON.stringify(sessions))render();freshness('');lockRecords(false);
    $('previous').disabled=feedbackOffset===0;$('next').disabled=records.length<50;$('page-label').textContent='Страница '+(feedbackOffset/50+1);
  } catch(error){
    if(ticket!==generation||owner!==csrf)return;
    if(cached || background){freshness('Показана сохранённая копия. Не удалось проверить обновления.');lockRecords(true);}
    else{const box=empty('Проверьте соединение.');box.firstChild.textContent='Не удалось загрузить раздел';box.append(button('Повторить',()=>load()));$('records').replaceChildren(box);status(error.message,true);}
  }finally{loadingSections--;if(ticket===generation)$('records').setAttribute('aria-busy','false');}
}
async function checkRevision(){
  if(!csrf||document.visibilityState!=='visible'||loadingSections)return;
  try{
    const owner=csrf,result=await api('/admin/api/revision');if(owner!==csrf)return;
    if(['polls','exhibitors'].includes(kind)){latestRevision=result.revision;freshness('');return;}
    if(kind==='components'){
      if(latestRevision!==null&&latestRevision!==result.revision){latestRevision=result.revision;await load({background:true});}
      else{latestRevision=result.revision;freshness('');}
      return;
    }
    const entry=sectionCache.get(cacheKey());
    if(!entry||entry.revision!==result.revision)await load({background:true});
    else{freshness('');lockRecords(false);latestRevision=result.revision;}
  }catch{if(csrf){freshness('Не удалось проверить обновления.');if(!isExtendedSection())lockRecords(true);}}
}
function scheduleRevisionCheck(){clearTimeout(revisionTimer);if(!csrf)return;revisionTimer=setTimeout(async()=>{await checkRevision();scheduleRevisionCheck();},3000);}
window.addEventListener('focus',()=>{checkRevision();scheduleRevisionCheck();});
window.addEventListener('online',()=>{checkRevision();scheduleRevisionCheck();});
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='visible'){checkRevision();scheduleRevisionCheck();}else clearTimeout(revisionTimer);});
if(cacheChannel)cacheChannel.onmessage=event=>{if(event.data?.type==='logout')signedOut();else if(event.data?.type==='changed')checkRevision();};
document.addEventListener('pointerdown',event=>document.querySelectorAll('.participant-actions[open]').forEach(menu=>{if(!menu.contains(event.target))menu.open=false;}));
document.addEventListener('keydown',event=>{if(event.key==='Escape')document.querySelectorAll('.participant-actions[open]').forEach(menu=>{menu.open=false;menu.querySelector('summary').focus();});});
document.querySelectorAll('[data-kind]').forEach(node => node.onclick = () => {
  kind = node.dataset.kind; feedbackOffset = 0; $('search').value = ''; $('feedback-session').value = ''; $('question-status').value = '';
  if ($('exhibitor-category')) $('exhibitor-category').value = '';
  document.querySelectorAll('[data-kind]').forEach(button => { const active = button === node; button.classList.toggle('selected',active); if (active) button.setAttribute('aria-current','page'); else button.removeAttribute('aria-current'); }); load();
});
document.querySelectorAll('[data-participant-tab]').forEach(tab=>tab.onclick=()=>{kind=tab.dataset.participantTab;feedbackOffset=0;$('search').value='';hideSecret();load();});
$('search').oninput = render; $('refresh').onclick = () => load();
if ($('exhibitor-category')) $('exhibitor-category').onchange = render;
$('feedback-session').onchange = $('question-status').onchange = () => { feedbackOffset = 0; load(); };
$('previous').onclick = () => { feedbackOffset = Math.max(0,feedbackOffset - 50); load(); };
$('next').onclick = () => { feedbackOffset += 50; load(); };
function initPollCreateForm() {
  const list = $('poll-options-list');
  const addBtn = $('poll-add-option');
  const form = $('poll-create-form');
  if (!list || !addBtn || !form) return;
  const syncOptionRows = () => {
    const rows = [...list.querySelectorAll('.poll-option-row')];
    rows.forEach((row, idx) => {
      const input = row.querySelector('input');
      const remove = row.querySelector('button');
      input.placeholder = 'Вариант ответа ' + (idx + 1);
      input.setAttribute('aria-label', 'Вариант ответа ' + (idx + 1));
      remove.hidden = rows.length <= 2;
      remove.disabled = isViewer() || rows.length <= 2;
    });
    addBtn.disabled = isViewer() || rows.length >= 12;
  };
  const addOptionRow = (value = '') => {
    if (list.querySelectorAll('.poll-option-row').length >= 12) return;
    const row = el('div', undefined, 'poll-option-row');
    const input = el('input');
    input.type = 'text';
    input.maxLength = 200;
    input.value = value;
    input.disabled = isViewer();
    const remove = el('button', 'Удалить', 'quiet danger');
    remove.type = 'button';
    remove.addEventListener('click', () => {
      if (isViewer() || list.querySelectorAll('.poll-option-row').length <= 2) return;
      row.remove();
      syncOptionRows();
    });
    row.append(input, remove);
    list.append(row);
    syncOptionRows();
  };
  const resetForm = () => {
    form.reset();
    $('poll-form-error').textContent = '';
    list.replaceChildren();
    addOptionRow('');
    addOptionRow('');
  };
  addBtn.addEventListener('click', () => { if (!isViewer()) addOptionRow(''); });
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (isViewer()) return;
    const err = $('poll-form-error');
    const submit = $('poll-submit');
    err.textContent = '';
    const question = ($('poll-question').value || '').trim();
    const description = ($('poll-description').value || '').trim();
    const pollStatus = $('poll-status').value === 'closed' ? 'closed' : 'active';
    const rawOptions = [...list.querySelectorAll('input')].map(i => i.value.trim()).filter(Boolean);
    const seen = new Set();
    const options = [];
    rawOptions.forEach(opt => {
      const key = opt.toLocaleLowerCase('ru');
      if (!seen.has(key)) { seen.add(key); options.push(opt); }
    });
    if (question.length < 3) { err.textContent = 'Введите вопрос опроса (минимум 3 символа).'; $('poll-question').focus(); return; }
    if (options.length < 2) { err.textContent = 'Добавьте минимум 2 разных непустых варианта ответа.'; return; }
    if (options.length > 12) { err.textContent = 'Допускается не более 12 вариантов ответа.'; return; }
    submit.disabled = true;
    try {
      await v1Api('/api/v1/admin/polls', 'POST', {question, description, session_id: '', status: pollStatus, options});
      resetForm();
      await load();
      status('Опрос опубликован.');
    } catch (error) {
      err.textContent = error.message;
    } finally {
      submit.disabled = isViewer();
    }
  });
  resetForm();
}
initPollCreateForm();
function field(key, title, type, max, item, required = false) {
  const label = el('label',title), input = el(type === 'textarea' ? 'textarea' : 'input'); input.name = key;
  if (type !== 'textarea') input.type = type; input.value = item?.[key] || ''; if (max) input.maxLength = max; input.required = required; label.append(input); $('fields').append(label); return input;
}
function openEditor(item = null) {
  const readonly = isViewer();
  if (readonly && !item?.id) return;
  editorKind = kind; editing = item?.id ? item : null; $('fields').replaceChildren(); $('edit-error').textContent = ''; $('edit-title').textContent = readonly ? 'Просмотр записи' : editing ? 'Изменить запись' : sections[kind][2];
  if (kind === 'people') {
    const parts=(item?.name || '').trim().split(/\s+/);
    const last=field('last_name','Фамилия','text',100,{last_name:item?.last_name || (parts.length>1?parts[0]:'')},true);
    const first=field('first_name','Имя','text',100,{first_name:item?.first_name || (parts.length>1?parts[1]:parts[0])},true);
    const patronymic=field('patronymic','Отчество','text',100,{patronymic:item?.patronymic || (parts.length>2?parts.slice(2).join(' '):'')});
    const full=field('name','ФИО в приложении','text',160,item,true);
    const sync=()=>{full.value=[last.value,first.value,patronymic.value].filter(Boolean).join(' ');};[last,first,patronymic].forEach(input=>input.addEventListener('input',sync));if(!item)sync();
    field('recovery_email','Email участника','email',254,item);
    field('company','Организация','text',200,item);field('position','Должность','text',200,item);field('bio','О себе','textarea',4000,item);
    const avatar=field('avatar_url','','hidden',128,item);avatar.parentElement.hidden=true;
    const photoLabel=el('div',undefined,'photo-picker'),photo=el('input'),preview=el('img'),choose=button(item?.avatar_url?'Заменить фото':'Загрузить фото',async()=>photo.click()),photoStatus=el('span',item?.avatar_url?'Фото загружено':'Фото не выбрано','hint');
    photo.type='file';photo.accept='image/jpeg,image/png,image/webp';photo.hidden=true;
    preview.className='participant-photo';preview.alt='Фото участника';preview.hidden=!item?.avatar_url;if(item?.avatar_url)preview.src=item.avatar_url;
    photoLabel.append(el('span','Фото участника'),choose,photo,photoStatus,preview);$('fields').append(photoLabel);
    choose.hidden = readonly;
    photo.onchange=async()=>{if(!photo.files[0])return;const selected=photo.files[0];$('save').disabled=true;choose.disabled=true;$('edit-error').textContent='';photoStatus.textContent='Обработка фото…';
      try{const {preparePhoto}=await import('/static/photo-upload.js');const compressed=await preparePhoto(selected);const {cropAvatar}=await import('/static/avatar-crop.js');const cropped=await cropAvatar(compressed,{language:'ru'});if(!cropped){photoStatus.textContent=avatar.value?'Фото загружено':'Фото не выбрано';return;}photoStatus.textContent='Загрузка фото…';const body=new FormData();body.append('file',cropped,'avatar.jpg');const result=await api('/admin/api/participant-avatar','POST',body);avatar.value=result.avatar_url;preview.src=result.avatar_url;preview.hidden=false;choose.textContent='Заменить фото';photoStatus.textContent='Фото загружено';}
      catch(error){$('edit-error').textContent=error.message;photoStatus.textContent=avatar.value?'Фото загружено':'Фото не выбрано';}finally{$('save').disabled=false;choose.disabled=false;photo.value='';}};
    if(!editing){const key=field('registration_key','','hidden',36,{registration_key:crypto.randomUUID()});key.parentElement.hidden=true;const label=el('label',undefined,'checkbox-field'),check=el('input');check.type='checkbox';check.name='send_email';label.append(check,document.createTextNode('Отправить письмо с кодом входа'));$('fields').append(label);}
    if (['admin','viewer'].includes(profile?.role)) { const label = el('label','Доступ'), select = el('select'); select.name = 'role'; ['attendee','organizer'].forEach(role => select.add(new Option(labels[role],role))); select.value = item?.role || 'attendee'; label.append(select); $('fields').append(label);  }
  } else {
    field('title',kind === 'partners' ? 'Название организации' : 'Название','text',300,item,true); field('description','Описание','textarea',20000,item);
    field('date','Дата','date',10,item);
    // Entry replaces the whole record. Keep existing values even in sections where they are seldom used.
    field('start_time','Время начала','time',5,item); field('end_time','Время окончания','time',5,item); field('room','Зал','text',200,item); field('url','Ссылка','url',2000,item);
    const label = el('label','Публикация'), select = el('select'); select.name = 'label';
    const options = {DRAFT:'Черновик',PUBLISHED:'Опубликовано'};
    if (item?.label === 'ADAPTED2027') options.ADAPTED2027 = labels.ADAPTED2027;
    if (item?.label && !options[item.label]) options[item.label] = 'Не опубликовано (сохранить текущий статус)';
    Object.entries(options).forEach(([value,text]) => select.add(new Option(text,value))); select.value = item?.label || 'DRAFT'; label.append(select); $('fields').append(label);

  }
  $('fields').querySelectorAll('input,textarea,select,button').forEach(control=>{if(control.tagName==='SELECT'||control.tagName==='BUTTON'||['checkbox','file'].includes(control.type))control.disabled=readonly;else control.readOnly=readonly;});$('save').disabled=readonly;$('save').hidden=readonly;
  $('editor').showModal();
}
$('new').onclick = () => openEditor(); $('close').onclick = () => $('editor').close();
$('editor').addEventListener('close', () => { $('fields').replaceChildren(); editing = null; });
$('edit-form').onsubmit = async event => {
  event.preventDefault(); if(isViewer())return; const data = Object.fromEntries(new FormData(event.target)), section = editorKind; $('edit-error').textContent = '';
  if (data.start_time && data.end_time && data.end_time <= data.start_time) { $('edit-error').textContent = 'Время окончания должно быть позже времени начала.'; return; }
  if(section==='people'&&!editing)data.send_email=data.send_email==='on';
  if(data.send_email&&!data.recovery_email){$('edit-error').textContent='Укажите email для отправки письма.';return;}
  $('save').disabled = true;
  try { const result = await api(endpoint(section) + (editing ? '/' + pathId(editing.id) : ''), editing ? (section === 'people' ? 'PATCH' : 'PUT') : 'POST',data); $('editor').close(); await load(); status(result.mail_id?'Участник зарегистрирован. Письмо добавлено в очередь.':'Изменения сохранены.'); if (result.code) oneTime(result.code); }
  catch (error) { $('edit-error').textContent = error.message; } finally { $('save').disabled = false; }
};
(async () => { if (csrf) { try { const data = await api('/admin/api/session'); showWorkspace(data.profile); await load();scheduleRevisionCheck(); } catch (error) { if (csrf) $('login-error').textContent = error.message; } } })();
