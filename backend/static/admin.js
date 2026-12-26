'use strict';

const $ = id => document.getElementById(id);

let csrf = sessionStorage.getItem('sbs_csrf') || '';
let kind = 'sessions';
let editing = null;
let editorKind = '';
let feedbackOffset = 0;
let generation = 0;
let profile = null;
let records = [];
let recordsKind = '';
let sessions = [];

const sectionCache = new Map();
let latestRevision = null;
let revisionTimer;
let idleTimer;
let loadingSections = 0;
let lastUserActivity = Date.now();

const ADMIN_IDLE_MS = 30 * 60 * 1000;
const SESSION_EXPIRED_MESSAGE = 'Сессия истекла из-за бездействия (30 мин) или была завершена. Войдите снова.';
const cacheChannel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('sbs-admin-updates') : null;

const sections = {
  sessions: ['Программа', 'Сессии, время и залы вашего события.', 'Добавить сессию'],
  people: ['Участники', 'Регистрация участников и управление кодами входа.', 'Зарегистрировать участника'],
  posts: ['Новости', 'Важные сообщения и объявления для участников.', 'Добавить новость'],
  partners: ['Партнёры', 'Организации, которые поддерживают событие.', 'Добавить партнёра'],
  questions: ['Вопросы', 'Обращения участников к сессиям программы.'],
  ratings: ['Оценки', 'Отзывы участников о сессиях программы.'],
  reports: ['Жалобы', 'Обращения по модерации контента и профилей участников.'],
  recovery: ['Участники', 'Помощь со входом'],
  polls: ['Опросы', 'Активные опросы участников, распределение голосов и публикация новых опросов.'],
  exhibitors: ['Партнёры (Стенды 9–31)', 'Все 23 экспонента «Сириус.Биотех 2027»: стенды, категории, представители и бронирования.'],
  map: ['Карта площадки', 'Гибкий редактор 2-го этажа НТУ «Сириус»: перекрытия коридоров, точки, стенды и скрытые зоны.'],
  components: ['Компоненты саммита', 'Управление флагами функций и модулями платформы в реальном времени.'],
  audit: ['Журнал аудита', 'Неизменяемая история административных операций: время, исполнитель, действие, объект и детали.']
};

const labels = {
  DRAFT: 'Черновик',
  PUBLISHED: 'Опубликовано',
  ARCHIVE2026: 'Архив · 2026',
  ADAPTED2027: 'Программа · 2027',
  pending: 'Ожидает ответа',
  answered: 'Отвечен',
  hidden: 'Скрыт',
  open: 'Открыта',
  resolved: 'Решена',
  dismissed: 'Отклонена',
  attendee: 'Участник',
  organizer: 'Организатор',
  admin: 'Администратор',
  viewer: 'Наблюдатель',
  system: 'Система',
  active: 'Активный',
  closed: 'Закрыт'
};

const AUDIT_ACTION_LABELS = {
  'admin.login': 'Вход в кабинет',
  'admin.logout': 'Выход из кабинета',
  'participant.create': 'Регистрация участника',
  'participant.update': 'Изменение участника',
  'participant.deactivate': 'Закрытие доступа участника',
  'participant.delete': 'Удаление участника',
  'participant.reset_code': 'Перевыпуск кода доступа',
  'participant.code.rotate': 'Перевыпуск кода доступа',
  'participant.view_code': 'Просмотр кода доступа',
  'participant.code.view': 'Просмотр кода доступа',
  'participant.send_invitation': 'Отправка приглашения по email',
  'participant.invitation.send': 'Отправка приглашения по email',
  'participant.upload_avatar': 'Загрузка фото участника',
  'participant.access.toggle': 'Изменение статуса доступа',
  'session.create': 'Добавление сессии',
  'session.update': 'Изменение сессии',
  'session.delete': 'Удаление сессии',
  'content.sessions.create': 'Добавление сессии',
  'content.sessions.update': 'Изменение сессии',
  'content.sessions.publish': 'Публикация сессии',
  'content.sessions.delete': 'Удаление сессии',
  'post.create': 'Добавление новости',
  'post.update': 'Изменение новости',
  'post.delete': 'Удаление новости',
  'content.posts.create': 'Добавление новости',
  'content.posts.update': 'Изменение новости',
  'content.posts.publish': 'Публикация новости',
  'content.posts.delete': 'Удаление новости',
  'partner.create': 'Добавление партнёра',
  'partner.update': 'Изменение партнёра',
  'partner.delete': 'Удаление партнёра',
  'content.partners.create': 'Добавление партнёра',
  'content.partners.update': 'Изменение партнёра',
  'content.partners.publish': 'Публикация партнёра',
  'content.partners.delete': 'Удаление партнёра',
  'poll.create': 'Создание опроса',
  'poll.update': 'Изменение опроса',
  'poll.close': 'Закрытие опроса',
  'poll.reopen': 'Повторное открытие опроса',
  'poll.delete': 'Удаление опроса',
  'question.moderate': 'Модерация вопроса',
  'question.update': 'Ответ на вопрос',
  'session_qa.moderate': 'Модерация вопроса к сессии',
  'session_qa.delete': 'Удаление вопроса к сессии',
  'rating.delete': 'Удаление оценки',
  'report.resolve': 'Обработка жалобы',
  'component.update': 'Изменение флага компонента',
  'meeting_table.update': 'Изменение стола встреч',
  'meeting_table.upsert': 'Настройка стола встреч',
  'map.closure.create': 'Создание перекрытия на карте',
  'map.closure.update': 'Изменение перекрытия на карте',
  'map.closure.delete': 'Удаление перекрытия на карте',
  'map.poi.create': 'Добавление точки на карту',
  'map.poi.update': 'Изменение точки на карте',
  'map.poi.delete': 'Удаление правки точки на карте',
  'map.zone.create': 'Добавление скрытой зоны на карте',
  'map.zone.update': 'Изменение скрытой зоны на карте',
  'map.zone.delete': 'Удаление скрытой зоны на карте',
  'map.reset': 'Сброс карты к базовой схеме'
};

const AUDIT_HTTP_VERB_LABELS = {
  post: 'Создание',
  put: 'Обновление',
  patch: 'Изменение',
  delete: 'Удаление'
};

const AUDIT_TARGET_LABELS = {
  participant: 'Участник',
  participants: 'Участник',
  person: 'Участник',
  people: 'Участник',
  avatar: 'Фото участника',
  session: 'Сессия',
  sessions: 'Сессия',
  post: 'Новость',
  posts: 'Новость',
  partner: 'Партнёр',
  partners: 'Партнёр',
  poll: 'Опрос',
  polls: 'Опрос',
  question: 'Вопрос',
  questions: 'Вопрос',
  session_qa: 'Вопрос к сессии',
  rating: 'Оценка',
  ratings: 'Оценка',
  report: 'Жалоба',
  reports: 'Жалоба',
  component: 'Компонент',
  components: 'Компонент',
  event_component: 'Компонент',
  meeting_table: 'Стол встреч',
  meeting_tables: 'Стол встреч',
  map: 'Карта площадки',
  map_closure: 'Перекрытие карты',
  map_poi: 'Точка карты',
  map_masked_zone: 'Скрытая зона',
  auth: 'Сессия входа',
  admin: 'Кабинет',
  admin_resource: 'Ресурс кабинета'
};

const AUDIT_DETAIL_LABELS = {
  role: 'Роль',
  send_email: 'Отправка email',
  publish_in_directory: 'В каталоге',
  fields: 'Поля',
  active: 'Активен',
  is_active: 'Активен',
  mail_id: 'ID письма',
  status: 'Статус',
  target_type: 'Тип объекта',
  target_id: 'ID объекта',
  label: 'Статус',
  title: 'Название',
  enabled: 'Включено',
  zone: 'Зона',
  capacity: 'Мест',
  kind: 'Форма',
  floor: 'Этаж',
  poi_id: 'ID точки',
  name: 'Название',
  category: 'Категория',
  hidden: 'Скрыто',
  vertices: 'Вершин',
  closures_deleted: 'Удалено перекрытий',
  pois_deleted: 'Удалено правок точек',
  zones_deleted: 'Удалено скрытых зон',
  options_count: 'Вариантов',
  has_answer: 'Есть ответ',
  path: 'Путь'
};

const REPORT_TARGET_LABELS = {
  person: 'Профиль участника',
  message: 'Личное сообщение',
  group: 'Групповой чат',
  group_message: 'Сообщение в группе'
};

const REPORT_REASON_LABELS = {
  spam: 'Спам',
  harassment: 'Оскорбления или травля',
  inappropriate: 'Неприемлемый контент',
  abuse: 'Нарушение правил',
  fraud: 'Мошенничество',
  impersonation: 'Выдача себя за другого',
  other: 'Другое'
};

const EXHIBITOR_CATEGORIES = {
  pharma: 'Фармацевтика',
  biotech: 'Биотех',
  cro_cdmo: 'Исследования и наука',
  equipment: 'Оборудование',
  reagents: 'Реагенты',
  media: 'Медиа'
};

const EXHIBITOR_TIERS = {
  platinum: 'Платиновый',
  gold: 'Золотой',
  silver: 'Серебряный',
  standard: 'Стандартный',
  media: 'Медиа'
};

const MODALITY_LABELS = {
  small_molecules: 'Малые молекулы',
  biologics: 'Биопрепараты и антитела',
  biologics_mab_adc: 'Антитела, ADC и биопрепараты',
  cell_gene_therapy: 'Генная и клеточная терапия',
  rna_mrna: 'мРНК-технологии',
  rna_mrna_lnp: 'мРНК и LNP-доставка',
  diagnostics_ai: 'Диагностика и AI',
  diagnostics_ai_bio: 'Диагностика, биомаркеры и AI',
  gmp_manufacturing: 'Фармпроизводство и контроль качества',
  gmp_cdmo_analytical: 'Доклиника, биоаналитика и производство'
};

const THERAPEUTIC_AREA_LABELS = {
  oncology: 'Онкология',
  immunology: 'Иммунология и вакцины',
  cns_neuro: 'ЦНС и нейронауки',
  rare_orphan: 'Орфанные заболевания',
  metabolic_infectious: 'Метаболизм и инфекции',
  platform_agnostic: 'Платформенные технологии'
};

const PRIMARY_FEATURE_FLAGS = [
  {key: 'polls', title: 'Опросы', description: 'Интерактивные опросы участников и распределение голосов в реальном времени.'},
  {key: 'partners', title: 'Партнёры и стенды 9–31', description: 'Каталог 23 экспонентов и бронирование 15-минутных слотов со специалистами.'},
  {key: 'qr', title: 'QR-бейдж и сканирование', description: 'Ротируемый QR-бейдж, обмен контактами и чек-ин встреч.'},
  {key: 'recsys', title: 'Рекомендации', description: 'Персональный подбор контактов и сессий по профилю и научным интересам.'},
  {key: 'floor2_map', title: 'Карта 2-го этажа', description: 'Интерактивный план залов, зоны партнёринга и стендов 9–31.'},
  {key: 'dark_mode', title: 'Тёмная тема', description: 'Поддержка переключения светлой и тёмной темы интерфейса.'},
  {key: 'i18n', title: 'Языки интерфейса', description: 'Переключение языка интерфейса (русский / английский) для участников саммита.'}
];

const BASE_COMPONENT_TITLES = {
  schedule: 'Программа',
  people: 'Участники',
  chats: 'Чаты',
  meetings: 'Встречи',
  map: 'Карта площадки',
  materials: 'Материалы и FAQ',
  availability: 'Моё время встреч'
};

const POI_CATEGORIES = {
  hall: 'Зал',
  booth: 'Стенд',
  entrance: 'Вход',
  escalator: 'Эскалатор',
  registration: 'Регистрация',
  service: 'Сервис',
  info: 'Инфопункт',
  photozone: 'Фотозона',
  wc: 'Туалеты',
  shelter: 'Укрытие'
};

const TRACK_LABELS = {
  biotech: 'Биотехнологии',
  delivery: 'Системы доставки',
  partners: 'Партнёринг и индустрия',
  'small-molecules': 'Малые молекулы',
  plenary: 'Пленарные заседания'
};

const VIEW_STATE_KEY = 'sbs_admin_view_v1';
const VIEW_CONTROLS_SECTIONS = new Set(['sessions', 'people', 'posts', 'partners', 'exhibitors', 'polls']);

const GROUP_BY_OPTIONS = {
  sessions: [
    ['date', 'По дням'],
    ['room', 'По залам'],
    ['track', 'По трекам'],
    ['status', 'По статусу'],
    ['none', 'Без группировки']
  ],
  people: [
    ['none', 'Без группировки'],
    ['role_access', 'По роли и допуску'],
    ['company', 'По организации'],
    ['directory', 'По видимости в каталоге']
  ],
  posts: [
    ['chronology', 'Хронология (по дням)'],
    ['status', 'По статусу'],
    ['rubric', 'По рубрике'],
    ['none', 'Без группировки']
  ],
  partners: [
    ['category', 'По категории'],
    ['booth', 'По стенду'],
    ['status', 'По статусу'],
    ['none', 'Без группировки']
  ],
  exhibitors: [
    ['category', 'По категории'],
    ['tier', 'По уровню'],
    ['booth', 'По номеру стенда'],
    ['none', 'Без группировки']
  ],
  polls: [
    ['none', 'Без группировки'],
    ['status', 'По статусу']
  ]
};

const DEFAULT_GROUP_BY = {
  sessions: 'date',
  people: 'none',
  posts: 'chronology',
  partners: 'category',
  exhibitors: 'category',
  polls: 'none'
};

function createDefaultViewState() {
  return {
    viewMode: {sessions: 'list', people: 'list', posts: 'list', partners: 'list', exhibitors: 'list', polls: 'list'},
    programDay: '',
    groupBy: {...DEFAULT_GROUP_BY},
    secondaryFilter: {sessions: '', people: '', posts: '', partners: '', exhibitors: '', polls: ''},
    collapsedGroups: {}
  };
}

function loadViewState() {
  const base = createDefaultViewState();
  try {
    if (typeof localStorage === 'undefined') return base;
    const raw = localStorage.getItem(VIEW_STATE_KEY);
    if (!raw) return base;
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return base;
    if (parsed.viewMode && typeof parsed.viewMode === 'object') {
      Object.keys(base.viewMode).forEach(sec => {
        if (parsed.viewMode[sec] === 'grid' || parsed.viewMode[sec] === 'list') {
          base.viewMode[sec] = parsed.viewMode[sec];
        }
      });
    } else if (parsed.viewMode === 'grid' || parsed.viewMode === 'list') {
      Object.keys(base.viewMode).forEach(sec => { base.viewMode[sec] = parsed.viewMode; });
    }
    if (typeof parsed.programDay === 'string' && ['', '2027-05-20', '2027-05-21', '2027-05-22'].includes(parsed.programDay)) {
      base.programDay = parsed.programDay;
    }
    if (parsed.groupBy && typeof parsed.groupBy === 'object') {
      Object.keys(base.groupBy).forEach(sec => {
        const opts = GROUP_BY_OPTIONS[sec] || [];
        if (opts.some(([val]) => val === parsed.groupBy[sec])) {
          base.groupBy[sec] = parsed.groupBy[sec];
        }
      });
    }
    if (parsed.secondaryFilter && typeof parsed.secondaryFilter === 'object') {
      Object.keys(base.secondaryFilter).forEach(sec => {
        if (typeof parsed.secondaryFilter[sec] === 'string') {
          base.secondaryFilter[sec] = parsed.secondaryFilter[sec];
        }
      });
    }
    if (parsed.collapsedGroups && typeof parsed.collapsedGroups === 'object') {
      base.collapsedGroups = {...parsed.collapsedGroups};
    }
  } catch {}
  return base;
}

const viewState = loadViewState();

function saveViewState() {
  try {
    if (typeof localStorage !== 'undefined') {
      localStorage.setItem(VIEW_STATE_KEY, JSON.stringify(viewState));
    }
  } catch {}
}

function getViewMode(section = kind) {
  return viewState.viewMode[section] === 'grid' ? 'grid' : 'list';
}

function setViewMode(mode, section = kind) {
  if (!VIEW_CONTROLS_SECTIONS.has(section)) return;
  viewState.viewMode[section] = mode === 'grid' ? 'grid' : 'list';
  saveViewState();
}

function getGroupBy(section = kind) {
  const opts = GROUP_BY_OPTIONS[section];
  if (!opts) return 'none';
  const current = viewState.groupBy[section];
  return opts.some(([val]) => val === current) ? current : (DEFAULT_GROUP_BY[section] || 'none');
}

function setGroupBy(value, section = kind) {
  const opts = GROUP_BY_OPTIONS[section];
  if (!opts || !opts.some(([val]) => val === value)) return;
  viewState.groupBy[section] = value;
  saveViewState();
}

function getSecondaryFilter(section = kind) {
  return viewState.secondaryFilter[section] || '';
}

function setSecondaryFilter(value, section = kind) {
  viewState.secondaryFilter[section] = String(value || '');
  saveViewState();
}

function getProgramDay() {
  return viewState.programDay || '';
}

function setProgramDay(day) {
  viewState.programDay = ['', '2027-05-20', '2027-05-21', '2027-05-22'].includes(day) ? day : '';
  saveViewState();
}

function adminAvatarUrl(url) {
  if (!url || typeof url !== 'string') return '';
  const trimmed = url.trim();
  if (trimmed.startsWith('/media/avatars/')) {
    return '/admin/api/avatars/' + trimmed.slice('/media/avatars/'.length);
  }
  return trimmed;
}

function personInitials(name) {
  const parts = String(name || '').trim().split(/\s+/).map(w => w.replace(/^[^\p{L}\p{N}]+/u, '')).filter(Boolean);
  return parts.slice(0, 2).map(p => p[0].toUpperCase()).join('') || 'У';
}

function createAvatarNode(avatarUrl, fullName) {
  const wrap = el('div', undefined, 'participant-avatar-wrap');
  const fallback = el('span', personInitials(fullName), 'participant-initials');
  const resolved = adminAvatarUrl(avatarUrl);
  if (resolved) {
    const img = el('img');
    img.src = resolved;
    img.alt = 'Фото: ' + (fullName || 'участник');
    img.className = 'participant-photo';
    img.loading = 'lazy';
    img.addEventListener('error', () => {
      img.remove();
      if (!fallback.isConnected) wrap.append(fallback);
    });
    wrap.append(img);
  } else {
    wrap.append(fallback);
  }
  return wrap;
}

let pollPanelOpen = true;
let pollFormController = null;

const isViewer = () => profile?.role === 'viewer';
const isAdminRole = () => profile?.role === 'admin';
const feedback = () => ['questions', 'ratings'].includes(kind);
const isExtendedSection = (section = kind) => ['polls', 'exhibitors', 'components', 'audit', 'reports', 'map'].includes(section);
const endpoint = (section = kind) => '/admin/api/' + (section === 'people' ? 'participants' : section);
const pathId = value => encodeURIComponent(value);

let pollItems = [];
let exhibitorItems = [];
let componentData = null;
let auditItems = [];
let reportItems = [];
const exhibitorLoads = new Map();

/* ==========================================================================
   MSS Scroll-Driven Toolbar Shadow (toolbar_shadow_animator) & Logo Upgrade
   ========================================================================== */

function initMssChrome() {
  const topbar = $('topbar');
  if (topbar) {
    const syncShadow = () => topbar.classList.toggle('is-scrolled', window.scrollY > 4);
    window.addEventListener('scroll', syncShadow, {passive: true});
    syncShadow();
  }
  ['brand-logo', 'login-brand-logo'].forEach(id => {
    const img = $(id);
    if (!img) return;
    img.addEventListener('error', () => {
      if (!img.dataset.fallbackApplied) {
        img.dataset.fallbackApplied = '1';
        img.src = '/static/assets/sirius_logo.png';
      }
    });
  });
}

function updateUserBadge(user) {
  const pill = $('user-pill');
  if (!pill) return;
  if (!user) {
    pill.hidden = true;
    return;
  }
  const displayName = (user.name || labels[user.role] || 'Организатор').trim();
  const words = displayName.split(/\s+/).map(w => w.replace(/^[^\p{L}\p{N}]+/u, '')).filter(Boolean);
  const initials = words.slice(0, 2).map(part => part[0].toUpperCase()).join('') || 'О';
  if ($('user-avatar')) $('user-avatar').textContent = initials;
  if ($('user-name')) $('user-name').textContent = displayName;
  if ($('user-role')) $('user-role').textContent = labels[user.role] || user.role || '';
  pill.hidden = false;
}

/* ==========================================================================
   API v1 Auth Helper (Preserved 100%)
   ========================================================================== */

const apiAuth = (() => {
  let pendingCode = '';
  let token = sessionStorage.getItem('sbs_admin_api_token') || '';
  let exchangePromise = null;
  function setPending(code) { pendingCode = code || ''; }
  function clear() {
    pendingCode = '';
    token = '';
    exchangePromise = null;
    sessionStorage.removeItem('sbs_admin_api_token');
  }
  function currentToken() {
    if (token) return token;
    const stored = sessionStorage.getItem('sbs_admin_api_token') || '';
    if (stored) {
      token = stored;
      return token;
    }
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
        headers: {'Content-Type': 'application/json'},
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
  function invalidateToken() {
    token = '';
    sessionStorage.removeItem('sbs_admin_api_token');
  }
  return {setPending, clear, currentToken, ensureToken, exchangeCode, invalidateToken};
})();

/* ==========================================================================
   Shared DOM & Session Helpers (Preserved 100%)
   ========================================================================== */

function pluralRu(count, one, few, many) {
  const abs = Math.abs(Number(count) || 0) % 100;
  const last = abs % 10;
  if (abs > 10 && abs < 20) return many;
  if (last > 1 && last < 5) return few;
  if (last === 1) return one;
  return many;
}

function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className) node.className = className;
  return node;
}

function status(text, error = false) {
  $('status').textContent = text;
  $('status').classList.toggle('error', error);
}

function hideSecret() {
  $('secret').textContent = '';
  $('secret-panel').hidden = true;
}

function syncPollFormState() {
  const panel = $('poll-create-panel');
  const toggleBtn = $('poll-toggle-create');
  const closeBtn = $('poll-panel-close');
  const readonly = isViewer();
  const isPolls = kind === 'polls';
  if (toggleBtn) toggleBtn.hidden = !isPolls || readonly;
  if (!panel) return;
  const hidden = !isPolls || readonly || !pollPanelOpen;
  panel.hidden = hidden;
  if (closeBtn) closeBtn.hidden = hidden;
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
  sectionCache.clear();
  latestRevision = null;
  clearTimeout(revisionTimer);
  clearTimeout(idleTimer);
  apiAuth.clear();
  pollItems = [];
  exhibitorItems = [];
  exhibitorLoads.clear();
  componentData = null;
  auditItems = [];
  reportItems = [];
  pollPanelOpen = true;
  pollFormController?.resetToCreate();
  mapEditor.resetSession();
  csrf = '';
  profile = null;
  sessionStorage.removeItem('sbs_csrf');
  generation++;
  hideSecret();
  records = [];
  recordsKind = '';
  sessions = [];
  $('records').replaceChildren();
  $('records').classList.remove('view-grid');
  $('editor').close();
  $('fields').replaceChildren();
  if ($('poll-create-panel')) $('poll-create-panel').hidden = true;
  if ($('poll-toggle-create')) $('poll-toggle-create').hidden = true;
  if ($('view-controls')) $('view-controls').hidden = true;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = true;
  if ($('exhibitor-category')) $('exhibitor-category').value = '';
  if ($('audit-filters')) $('audit-filters').hidden = true;
  if ($('audit-action')) $('audit-action').value = '';
  if ($('map-workspace')) $('map-workspace').hidden = true;
  if ($('content-area')) $('content-area').classList.remove('is-map-mode');
  if ($('list-tools')) $('list-tools').hidden = false;
  if ($('records')) $('records').hidden = false;
  if ($('section-summary')) {
    $('section-summary').hidden = true;
    $('section-summary').replaceChildren();
  }
  updateUserBadge(null);
  $('workspace').hidden = true;
  $('logout').hidden = true;
  $('login').hidden = false;
  $('read-only-indicator').hidden = true;
}

function handleSessionExpired(detail = '') {
  const wasSignedIn = Boolean(csrf || profile || !$('workspace').hidden);
  signedOut();
  const isIdle = /inactiv|idle|timeout|неактив|бездейств/i.test(detail || '');
  $('login-error').textContent = isIdle
    ? 'Сессия завершена после 30 минут бездействия. Войдите снова.'
    : SESSION_EXPIRED_MESSAGE;
  status('');
  $('code')?.focus();
  return wasSignedIn;
}

function expireIfIdle() {
  if (!csrf) return false;
  if (Date.now() - lastUserActivity < ADMIN_IDLE_MS) return false;
  const oldCsrf = csrf;
  fetch('/admin/logout', {
    method: 'POST',
    cache: 'no-store',
    credentials: 'same-origin',
    headers: {'Content-Type': 'application/json', 'X-CSRF-Token': oldCsrf},
    body: '{}',
    keepalive: true
  }).catch(() => {});
  cacheChannel?.postMessage({type: 'logout'});
  handleSessionExpired('inactivity');
  return true;
}

function scheduleIdleCheck() {
  clearTimeout(idleTimer);
  if (!csrf) return;
  const remaining = Math.max(1000, ADMIN_IDLE_MS - (Date.now() - lastUserActivity));
  idleTimer = setTimeout(() => { expireIfIdle(); }, remaining);
}

function touchActivity() {
  lastUserActivity = Date.now();
  if (csrf) scheduleIdleCheck();
}

async function verifyWebSessionAlive() {
  if (!csrf) return false;
  try {
    const probe = await fetch('/admin/api/session', {method: 'GET', cache: 'no-store', credentials: 'same-origin'});
    if (probe.status === 401) {
      let detail = '';
      try {
        const body = await probe.json();
        detail = typeof body?.detail === 'string' ? body.detail : '';
      } catch {}
      handleSessionExpired(detail);
      return false;
    }
    return probe.ok;
  } catch {
    return true;
  }
}

async function api(path, method = 'GET', body, snapshot = false) {
  const usedCsrf = csrf;
  let res;
  try {
    res = await fetch(path, {
      method,
      cache: 'no-store',
      credentials: 'same-origin',
      headers: {
        ...(body instanceof FormData ? {} : {'Content-Type': 'application/json'}),
        'X-CSRF-Token': csrf
      },
      body: body === undefined ? undefined : body instanceof FormData ? body : JSON.stringify(body)
    });
  } catch {
    throw new Error('Проверьте интернет-соединение и повторите попытку.');
  }
  let data = null;
  try { data = await res.json(); } catch {}
  if (!res.ok) {
    const detail = typeof data?.detail === 'string' ? data.detail : '';
    if (res.status === 401 && path !== '/admin/login') {
      handleSessionExpired(detail);
      const err = new Error($('login-error').textContent || SESSION_EXPIRED_MESSAGE);
      err.status = 401;
      err.sessionExpired = true;
      throw err;
    }
    const messages = {
      401: 'Код не подошёл. Проверьте его и попробуйте снова.',
      403: 'Недостаточно прав для этого действия. Проверьте доступ организатора.',
      404: 'Запись больше не доступна. Обновите раздел.',
      409: detail && /[А-Яа-я]/.test(detail) ? detail : 'Действие недоступно для этой записи.',
      422: detail && /[А-Яа-я]/.test(detail) ? detail : 'Проверьте заполнение и длину полей.',
      429: 'Слишком много попыток. Подождите и попробуйте позже.'
    };
    const err = new Error(messages[res.status] || 'Не удалось выполнить действие. Повторите попытку.');
    err.status = res.status;
    throw err;
  }
  if (data === null) throw new Error('Не удалось получить ответ. Попробуйте ещё раз.');
  if (usedCsrf !== csrf) throw new Error('Сессия изменилась.');
  if (method !== 'GET' && (path.startsWith('/admin/api/') || path.startsWith('/admin/polls-api')) && !path.endsWith('/code/view') && !path.endsWith('/participant-avatar')) {
    sectionCache.clear();
    latestRevision = null;
    cacheChannel?.postMessage({type: 'changed'});
  }
  return snapshot ? {data, revision: res.headers.get('X-SBS-Revision')} : data;
}

async function v1Api(path, method = 'GET', body, {auth = true} = {}) {
  const usedCsrf = csrf;
  const doFetch = async bearer => {
    const headers = {'Content-Type': 'application/json'};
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
    if (res.status === 401 && csrf) {
      const alive = await verifyWebSessionAlive();
      if (!alive) {
        const err = new Error($('login-error').textContent || SESSION_EXPIRED_MESSAGE);
        err.status = 401;
        err.sessionExpired = true;
        throw err;
      }
    }
    const messages = {
      401: 'Требуется API-сессия организатора для загрузки этого раздела.',
      403: /[А-Яа-я]/.test(detail) ? detail : 'Недостаточно прав для этого действия. Проверьте доступ организатора.',
      404: 'Ресурс не найден. Обновите раздел.',
      409: /[А-Яа-я]/.test(detail) ? detail : 'Конфликт данных: такая запись уже существует.',
      422: detail && /[А-Яа-я]/.test(detail) ? detail : 'Проверьте корректность заполнения полей.',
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

const REMOVED_SECTIONS = new Set(['components', 'audit']);

function resolveSafeSection(raw) {
  const sec = String(raw || '').trim();
  if (!sec || REMOVED_SECTIONS.has(sec) || !sections[sec]) return 'sessions';
  return sec;
}

function syncActiveNav(section = kind) {
  const activeKind = section === 'recovery' ? 'people' : section;
  document.querySelectorAll('[data-kind]').forEach(btn => {
    const active = btn.dataset.kind === activeKind;
    btn.classList.toggle('selected', active);
    if (active) btn.setAttribute('aria-current', 'page');
    else btn.removeAttribute('aria-current');
  });
}

function selectSection(nextSection) {
  kind = resolveSafeSection(nextSection);
  feedbackOffset = 0;
  if ($('search')) $('search').value = '';
  if ($('feedback-session')) $('feedback-session').value = '';
  if ($('question-status')) $('question-status').value = '';
  if ($('exhibitor-category')) $('exhibitor-category').value = '';
  if ($('audit-action')) $('audit-action').value = '';
  syncActiveNav(kind);
  const content = $('content-area');
  if (content) {
    content.classList.remove('mss-spring-in');
    void content.offsetWidth;
    content.classList.add('mss-spring-in');
  }
  return load();
}

function showWorkspace(user) {
  profile = user;
  if (isViewer()) apiAuth.clear();
  if (typeof location !== 'undefined' && location.hash) {
    const hashSec = location.hash.replace(/^#/, '').trim();
    if (REMOVED_SECTIONS.has(hashSec)) {
      kind = 'sessions';
      if (typeof history !== 'undefined' && typeof history.replaceState === 'function') {
        try { history.replaceState(null, '', '#sessions'); } catch {}
      }
    } else if (sections[hashSec]) {
      kind = hashSec;
    }
  }
  kind = resolveSafeSection(kind);
  syncActiveNav(kind);
  updateUserBadge(user);
  $('login').hidden = true;
  $('workspace').hidden = false;
  $('logout').hidden = false;
  $('read-only-indicator').hidden = !isViewer();
  syncPollFormState();
  mapEditor.syncPermissions();
  touchActivity();
}

async function action(target, work) {
  target.disabled = true;
  try {
    await work();
  } catch (error) {
    if (!error?.sessionExpired) status(error.message, true);
  } finally {
    target.disabled = false;
  }
}

function button(text, work, className = 'quiet') {
  const node = el('button', text, className);
  node.type = 'button';
  node.onclick = () => action(node, work);
  return node;
}

$('login-form').onsubmit = async event => {
  event.preventDefault();
  const submit = event.target.querySelector('button');
  submit.disabled = true;
  $('login-error').textContent = '';
  const enteredCode = $('code').value;
  try {
    const data = await api('/admin/login', 'POST', {code: enteredCode});
    csrf = data.csrf_token;
    sessionStorage.setItem('sbs_csrf', csrf);
    $('code').value = '';
    if (data.profile?.role !== 'viewer') apiAuth.setPending(enteredCode);
    else apiAuth.clear();
    showWorkspace(data.profile);
    await load();
    scheduleRevisionCheck();
  } catch (error) {
    $('login-error').textContent = error.message;
  } finally {
    submit.disabled = false;
  }
};

$('logout').onclick = () => action($('logout'), async () => {
  await api('/admin/logout', 'POST', {});
  signedOut();
  cacheChannel?.postMessage({type: 'logout'});
  status('');
  $('code').focus();
});

$('hide-secret').onclick = hideSecret;

function oneTime(code) {
  $('secret').textContent = code;
  $('secret-panel').hidden = false;
  $('secret-panel').scrollIntoView({block: 'nearest', behavior: 'smooth'});
}

function dateText(value) {
  if (!value) return '';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : new Intl.DateTimeFormat('ru-RU', {dateStyle: 'medium', timeStyle: 'short'}).format(date);
}

function empty(text) {
  const node = el('div', undefined, 'empty');
  node.append(el('h2', 'Здесь пока ничего нет'), el('p', text));
  return node;
}

const recordFingerprints = new WeakMap();

function renderSummaryChips(items) {
  const strip = $('section-summary');
  if (!strip) return;
  if (!items || !items.length) {
    strip.hidden = true;
    strip.replaceChildren();
    return;
  }
  strip.replaceChildren(...items.map(([label, value]) => {
    const chip = el('div', undefined, 'summary-chip');
    chip.append(el('strong', String(value)), el('span', label));
    return chip;
  }));
  strip.hidden = false;
}

function renderApiAuthPrompt(title, note) {
  renderSummaryChips([]);
  if ($('map-workspace')) $('map-workspace').hidden = true;
  if ($('records')) $('records').hidden = false;
  const container = $('records');
  if (isViewer()) {
    const box = empty(note || 'Просмотр этого раздела через API v1 требует учётной записи организатора.');
    box.firstChild.textContent = title || 'Недоступно в режиме только просмотра';
    container.replaceChildren(box);
    return;
  }
  const card = el('section', undefined, 'panel-card api-auth-card');
  card.append(
    el('h2', title || 'Подтвердите API-доступ организатора'),
    el('p', note || 'Введите код организатора, чтобы загрузить данные API v1 для этого раздела.')
  );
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
      if (!error?.sessionExpired) err.textContent = error.message;
    } finally {
      submit.disabled = false;
    }
  });
  card.append(form);
  container.replaceChildren(card);
}

/* ==========================================================================
   Multi-Axis Grouping, Sorting & View Controls Helpers
   ========================================================================== */

function formatRuDayHeading(isoDay) {
  const clean = String(isoDay || '').trim().slice(0, 10);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(clean)) return 'Без даты';
  const [y, m, d] = clean.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d, 12, 0, 0));
  if (Number.isNaN(dt.getTime())) return clean;
  try {
    return new Intl.DateTimeFormat('ru-RU', {
      day: 'numeric',
      month: 'long',
      year: 'numeric',
      weekday: 'short',
      timeZone: 'UTC'
    }).format(dt);
  } catch {
    return clean;
  }
}

function postTimestampMs(item) {
  for (const fieldName of ['published_at', 'created_at', 'date']) {
    const raw = String(item?.[fieldName] || '').trim();
    if (!raw) continue;
    const normalized = /^\d{4}-\d{2}-\d{2}$/.test(raw) ? raw + 'T00:00:00Z' : raw.replace(' ', 'T');
    const ts = Date.parse(normalized);
    if (!Number.isNaN(ts)) return ts;
  }
  return 0;
}

function postDayKey(item) {
  for (const fieldName of ['published_at', 'created_at', 'date']) {
    const raw = String(item?.[fieldName] || '').trim();
    const match = raw.match(/^(\d{4}-\d{2}-\d{2})/);
    if (match) return match[1];
  }
  return '';
}

function comparePostsDesc(a, b) {
  const diff = postTimestampMs(b) - postTimestampMs(a);
  if (diff !== 0) return diff;
  const aRaw = String(a?.published_at || a?.created_at || a?.date || '');
  const bRaw = String(b?.published_at || b?.created_at || b?.date || '');
  const rawCmp = bRaw.localeCompare(aRaw);
  if (rawCmp !== 0) return rawCmp;
  return String(b?.id || '').localeCompare(String(a?.id || ''));
}

function compareSessionsAsc(a, b) {
  const aDate = String(a?.date || '9999-99-99');
  const bDate = String(b?.date || '9999-99-99');
  if (aDate !== bDate) return aDate.localeCompare(bDate);
  const aStart = String(a?.start_time || '99:99');
  const bStart = String(b?.start_time || '99:99');
  if (aStart !== bStart) return aStart.localeCompare(bStart);
  const aEnd = String(a?.end_time || '99:99');
  const bEnd = String(b?.end_time || '99:99');
  if (aEnd !== bEnd) return aEnd.localeCompare(bEnd);
  return String(a?.title || '').localeCompare(String(b?.title || ''), 'ru');
}

function sessionTrackLabel(item) {
  const explicit = String(item?.track || item?.track_title || '').trim();
  if (explicit) return explicit;
  const tid = String(item?.track_id || '').trim().toLowerCase();
  if (tid && TRACK_LABELS[tid]) return TRACK_LABELS[tid];
  if (tid) return tid;
  if (item?.kind === 'plenary') return TRACK_LABELS.plenary;
  if (['registration', 'break', 'coffee', 'lunch', 'social', 'closing'].includes(item?.kind)) return 'Организационные слоты';
  return 'Общая программа';
}

function postRubricLabel(item) {
  const explicit = String(item?.rubric || item?.category || item?.tag || item?.room || '').trim();
  if (explicit) return explicit;
  if (item?.label === 'ARCHIVE2026') return 'Архив 2026';
  const hay = [item?.title, item?.description].filter(Boolean).join(' ');
  if (/программ|сесси|доклад|спикер|пленар/i.test(hay)) return 'Программа и спикеры';
  if (/регистр|вход|площадк|карт|навигац|стенд/i.test(hay)) return 'Площадка и организация';
  return 'Новости саммита';
}

function partnerCategoryLabel(item) {
  const explicit = String(item?.category || '').trim();
  if (explicit) return EXHIBITOR_CATEGORIES[explicit] || explicit;
  if (item?.label === 'ARCHIVE2026' && item?.description && item.description.length <= 64 && !item.description.includes('\n')) {
    return item.description.trim();
  }
  return 'Партнёры саммита';
}

function partnerBoothLabel(item) {
  const rawBooth = item?.booth_number ?? item?.booth;
  if (rawBooth !== undefined && rawBooth !== null && String(rawBooth).trim() !== '') {
    return 'Стенд № ' + String(rawBooth).trim();
  }
  const room = String(item?.room || '').trim();
  if (room) return room;
  const hay = [item?.title, item?.description].filter(Boolean).join(' ');
  const m = hay.match(/стенд\s*№?\s*(\d+[А-Яа-яA-Za-z-]*)/i);
  if (m) return 'Стенд № ' + m[1];
  return 'Без стенда';
}

function isSpeakerPerson(item) {
  if (!item) return false;
  if (item.role === 'speaker' || item.is_speaker) return true;
  const hay = [item.position, item.bio, item.category].filter(Boolean).join(' ');
  return /спикер|докладчик|модератор|лектор|speaker|keynote/i.test(hay);
}

function getSecondaryFilterConfig(section, sourceItems = []) {
  if (section === 'sessions') {
    const rooms = [...new Set(sourceItems.map(item => String(item?.room || '').trim()).filter(Boolean))]
      .sort((a, b) => a.localeCompare(b, 'ru'));
    const hasEmptyRoom = sourceItems.some(item => !String(item?.room || '').trim());
    const options = [['', 'Все залы'], ...rooms.map(r => [r, r])];
    if (hasEmptyRoom && rooms.length > 0) options.push(['__none__', 'Без зала']);
    return {label: 'Зал', options};
  }
  if (section === 'people') {
    return {
      label: 'Фильтр',
      options: [
        ['', 'Все'],
        ['in_directory', 'В каталоге'],
        ['hidden_directory', 'Скрыты до входа'],
        ['active', 'Доступ открыт'],
        ['inactive', 'Доступ закрыт'],
        ['speakers', 'Спикеры'],
        ['organizers', 'Организаторы']
      ]
    };
  }
  if (section === 'posts') {
    return {
      label: 'Статус',
      options: [
        ['', 'Все статусы'],
        ['PUBLISHED', 'Опубликовано'],
        ['DRAFT', 'Черновик'],
        ['ARCHIVE2026', 'Архив 2026']
      ]
    };
  }
  if (section === 'partners') {
    return {
      label: 'Статус',
      options: [
        ['', 'Все статусы'],
        ['PUBLISHED', 'Опубликовано'],
        ['DRAFT', 'Черновик']
      ]
    };
  }
  if (section === 'exhibitors') {
    return {
      label: 'Уровень',
      options: [
        ['', 'Все уровни'],
        ['platinum', 'Платиновый'],
        ['gold', 'Золотой'],
        ['silver', 'Серебряный'],
        ['standard', 'Стандартный'],
        ['media', 'Медиа']
      ]
    };
  }
  if (section === 'polls') {
    return {
      label: 'Статус',
      options: [
        ['', 'Все статусы'],
        ['active', 'Активные'],
        ['closed', 'Закрытые']
      ]
    };
  }
  return null;
}

function syncViewControls(sourceItems = null, {allowReset = true} = {}) {
  const bar = $('view-controls');
  const recordsEl = $('records');
  const active = VIEW_CONTROLS_SECTIONS.has(kind);
  if (bar) bar.hidden = !active;
  if (!active) {
    if (recordsEl) recordsEl.classList.remove('view-grid');
    return;
  }

  const dayTabs = $('program-day-tabs');
  if (dayTabs) {
    dayTabs.hidden = kind !== 'sessions';
    const currentDay = getProgramDay();
    dayTabs.querySelectorAll('[data-day]').forEach(btn => {
      const sel = (btn.dataset.day || '') === currentDay;
      btn.classList.toggle('selected', sel);
      btn.setAttribute('aria-selected', String(sel));
    });
  }

  const groupSelect = $('group-by-select');
  if (groupSelect) {
    const opts = GROUP_BY_OPTIONS[kind] || [['none', 'Без группировки']];
    const currentGroup = getGroupBy(kind);
    const sig = opts.map(([v, t]) => v + ':' + t).join('|');
    if (groupSelect.dataset.optionsSig !== sig) {
      groupSelect.replaceChildren(...opts.map(([val, text]) => new Option(text, val)));
      groupSelect.dataset.optionsSig = sig;
    }
    groupSelect.value = currentGroup;
  }

  const secWrap = $('secondary-filter-wrap');
  const secLabel = $('secondary-filter-label');
  const secSelect = $('secondary-filter-select');
  if (secWrap && secSelect) {
    const items = Array.isArray(sourceItems)
      ? sourceItems
      : kind === 'exhibitors'
        ? exhibitorItems
        : kind === 'polls'
          ? pollItems
          : (recordsKind === kind ? records : []);
    const cfg = getSecondaryFilterConfig(kind, items);
    if (!cfg) {
      secWrap.hidden = true;
    } else {
      secWrap.hidden = false;
      if (secLabel) secLabel.textContent = cfg.label;
      let currentSec = getSecondaryFilter(kind);
      const opts = [...cfg.options];
      if (currentSec && !opts.some(([v]) => v === currentSec)) {
        if (!allowReset || (kind === 'sessions' && items.length === 0)) {
          opts.push([currentSec, currentSec === '__none__' ? 'Без зала' : currentSec]);
        } else {
          currentSec = '';
          setSecondaryFilter('', kind);
        }
      }
      const sig = kind + '|' + opts.map(([v, t]) => v + ':' + t).join('|');
      if (secSelect.dataset.optionsSig !== sig) {
        secSelect.replaceChildren(...opts.map(([val, text]) => new Option(text, val)));
        secSelect.dataset.optionsSig = sig;
      }
      secSelect.value = currentSec;
    }
  }

  const viewMode = getViewMode(kind);
  const toggleWrap = $('view-mode-toggle');
  if (toggleWrap) {
    toggleWrap.querySelectorAll('[data-view-mode]').forEach(btn => {
      const sel = btn.dataset.viewMode === viewMode;
      btn.classList.toggle('selected', sel);
      btn.setAttribute('aria-pressed', String(sel));
    });
  }
  if (recordsEl) {
    recordsEl.classList.toggle('view-grid', viewMode === 'grid');
  }
}

function createRecordGroup(section, groupKey, title, count, itemNodes) {
  const collapseKey = section + ':' + getGroupBy(section) + ':' + groupKey;
  const collapsed = Boolean(viewState.collapsedGroups[collapseKey]);
  const group = el('section', undefined, 'record-group' + (collapsed ? ' is-collapsed' : ''));
  const header = el('button', undefined, 'record-group-header');
  header.type = 'button';
  header.setAttribute('aria-expanded', String(!collapsed));
  const chevron = el('span', '▾', 'record-group-chevron');
  chevron.setAttribute('aria-hidden', 'true');
  header.append(
    chevron,
    el('span', title, 'record-group-title'),
    el('span', String(count), 'record-group-count')
  );
  header.addEventListener('click', () => {
    const nextCollapsed = !group.classList.contains('is-collapsed');
    group.classList.toggle('is-collapsed', nextCollapsed);
    header.setAttribute('aria-expanded', String(!nextCollapsed));
    if (nextCollapsed) viewState.collapsedGroups[collapseKey] = true;
    else delete viewState.collapsedGroups[collapseKey];
    saveViewState();
  });
  const itemsWrap = el('div', undefined, 'record-group-items');
  itemsWrap.append(...itemNodes);
  group.append(header, itemsWrap);
  return group;
}

function buildGroups(items, classifyFn, compareGroupsFn) {
  const map = new Map();
  items.forEach(item => {
    const info = classifyFn(item);
    const key = String(info.key);
    let bucket = map.get(key);
    if (!bucket) {
      bucket = {key, title: info.title, order: info.order ?? 0, items: []};
      map.set(key, bucket);
    }
    bucket.items.push(item);
  });
  const list = [...map.values()];
  if (compareGroupsFn) {
    list.sort(compareGroupsFn);
  } else {
    list.sort((a, b) => (a.order - b.order) || a.title.localeCompare(b.title, 'ru'));
  }
  return list;
}

/* ==========================================================================
   Polls, Exhibitors, Components, Reports & Audit Log Renderers
   ========================================================================== */

function buildPollCard(poll) {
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

  if (!isViewer()) {
    const cardActions = el('div', undefined, 'poll-card-actions');
    cardActions.append(
      button('Изменить', async () => {
        pollFormController?.startEdit(poll);
      }, 'quiet'),
      button(poll.status === 'active' ? 'Закрыть опрос' : 'Открыть снова', async () => {
        const closing = poll.status === 'active';
        await api('/admin/polls-api/' + pathId(poll.id) + (closing ? '/close' : '/reopen'), 'POST', {});
        await load();
        status(closing ? 'Опрос закрыт.' : 'Опрос снова открыт.');
      }, 'quiet'),
      button('Удалить', async () => {
        if (!confirm('Удалить опрос «' + poll.question + '»? Действие нельзя отменить.')) return;
        await api('/admin/polls-api/' + pathId(poll.id), 'DELETE');
        if ($('poll-edit-id')?.value === poll.id) pollFormController?.resetToCreate();
        await load();
        status('Опрос удалён.');
      }, 'quiet danger')
    );
    card.append(cardActions);
  }
  return card;
}

function renderPolls() {
  syncPollFormState();
  syncViewControls(pollItems);
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const statusFilter = getSecondaryFilter('polls');
  const totalVotesAll = pollItems.reduce((sum, p) => sum + (Number(p.total_votes) || 0), 0);
  const activeCount = pollItems.filter(p => p.status === 'active').length;
  renderSummaryChips([
    ['Всего опросов', pollItems.length],
    ['Активных', activeCount],
    ['Всего голосов', totalVotesAll]
  ]);
  const visible = pollItems.filter(poll => {
    if (statusFilter && poll.status !== statusFilter) return false;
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
    container.replaceChildren(empty(
      query || statusFilter
        ? 'Попробуйте другой запрос или очистите фильтры.'
        : isViewer()
          ? 'Активных опросов пока нет.'
          : 'Создайте первый опрос с помощью формы выше.'
    ));
    return;
  }
  const groupBy = getGroupBy('polls');
  if (groupBy === 'status') {
    const groups = buildGroups(visible, poll => ({
      key: poll.status || 'other',
      title: poll.status === 'active' ? 'Активные опросы' : poll.status === 'closed' ? 'Закрытые опросы' : (labels[poll.status] || poll.status || 'Прочие'),
      order: poll.status === 'active' ? 0 : poll.status === 'closed' ? 1 : 2
    }));
    container.replaceChildren(...groups.map(g => createRecordGroup('polls', g.key, g.title, g.items.length, g.items.map(buildPollCard))));
    return;
  }
  container.replaceChildren(...visible.map(buildPollCard));
}

function exhibitorBookingCount(item) {
  if (typeof item.booking_count === 'number') return item.booking_count;
  if (typeof item.bookings_count === 'number') return item.bookings_count;
  const loads = exhibitorLoads.get(item.id);
  if (!loads) return null;
  return Object.values(loads).reduce((sum, n) => sum + (Number(n) || 0), 0);
}

function buildExhibitorRepsBlock(item, openPartners) {
  const wrap = el('div');
  const reps = Array.isArray(item.reps) ? item.reps : [];
  const countsBySpec = {};
  reps.forEach(rep => {
    const spec = rep.specialty || 'Другое';
    countsBySpec[spec] = (countsBySpec[spec] || 0) + 1;
  });
  wrap.append(el('div', reps.length + ' ' + pluralRu(reps.length, 'представитель', 'представителя', 'представителей')));
  const chips = el('div', undefined, 'specialty-chips');
  Object.entries(countsBySpec).forEach(([spec, count]) => chips.append(el('span', spec + ': ' + count, 'specialty-chip')));
  if (chips.childElementCount) wrap.append(chips);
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
    wrap.append(details);
  }
  return wrap;
}

function buildExhibitorTaxonomyChips(item) {
  const labelsList = [
    ...(Array.isArray(item.modalities) ? item.modalities.map(m => MODALITY_LABELS[m] || m) : []),
    ...(Array.isArray(item.therapeutic_areas) ? item.therapeutic_areas.map(t => THERAPEUTIC_AREA_LABELS[t] || t) : [])
  ].filter(Boolean);
  const unique = [...new Set(labelsList)];
  if (!unique.length) return null;
  const chips = el('div', undefined, 'specialty-chips');
  unique.forEach(text => chips.append(el('span', text, 'specialty-chip')));
  return chips;
}

function buildExhibitorsTable(items, openPartners) {
  const wrap = el('div', undefined, 'table-wrap');
  const table = el('table', undefined, 'admin-table exhibitors-table');
  const thead = el('thead');
  const headRow = el('tr');
  ['Стенд', 'Партнёр', 'Категория', 'Представители', 'Бронирования'].forEach(col => headRow.append(el('th', col)));
  thead.append(headRow);
  const tbody = el('tbody');
  items.forEach(item => {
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
    const taxChips = buildExhibitorTaxonomyChips(item);
    if (taxChips) nameTd.append(taxChips);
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
    repsTd.append(buildExhibitorRepsBlock(item, openPartners));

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
  return wrap;
}

function buildExhibitorCard(item, openPartners) {
  const card = el('article', undefined, 'record exhibitor-card');
  const body = el('div', undefined, 'record-body');
  const top = el('div', undefined, 'partner-name-row');
  top.append(el('span', '№ ' + item.booth_number, 'booth-pill'));
  if (item.tier) top.append(el('span', EXHIBITOR_TIERS[item.tier] || item.tier, 'badge tier-' + item.tier));
  top.append(el('span', EXHIBITOR_CATEGORIES[item.category] || item.category, 'badge'));
  body.append(top);
  body.append(el('h2', item.name));
  if (item.floor2_place_id) body.append(el('span', item.floor2_place_id, 'booth-place-id'));
  if (item.description) body.append(el('p', item.description, 'partner-desc'));
  const taxChips = buildExhibitorTaxonomyChips(item);
  if (taxChips) body.append(taxChips);
  if (item.website && /^https?:\/\//i.test(item.website)) {
    const link = el('a', item.website.replace(/^https?:\/\//i, ''), 'partner-link');
    link.href = item.website;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    body.append(link);
  }
  body.append(buildExhibitorRepsBlock(item, openPartners));

  const footer = el('div', undefined, 'actions');
  const count = exhibitorBookingCount(item);
  const bookingText = count === null ? 'Брони: …' : count + ' ' + pluralRu(count, 'бронь', 'брони', 'броней');
  footer.append(
    el('span', bookingText, 'badge status-info'),
    el('span', 'В избранном: ' + (Number(item.bookmark_count) || 0), 'badge')
  );
  card.append(body, footer);
  return card;
}

function classifyExhibitorGroup(item, groupBy) {
  if (groupBy === 'category') {
    const key = String(item.category || 'other');
    return {key, title: EXHIBITOR_CATEGORIES[key] || key || 'Другое', order: 0};
  }
  if (groupBy === 'tier') {
    const tierOrder = {platinum: 0, gold: 1, silver: 2, standard: 3, media: 4};
    const key = String(item.tier || 'standard').toLowerCase();
    return {key, title: EXHIBITOR_TIERS[key] || item.tier || 'Стандартный', order: tierOrder[key] ?? 9};
  }
  if (groupBy === 'booth') {
    const num = Number(item.booth_number);
    if (Number.isFinite(num) && num <= 15) return {key: '09-15', title: 'Стенды 9–15', order: 0};
    if (Number.isFinite(num) && num <= 23) return {key: '16-23', title: 'Стенды 16–23', order: 1};
    if (Number.isFinite(num)) return {key: '24-31', title: 'Стенды 24–31', order: 2};
    return {key: 'other', title: 'Прочие стенды', order: 9};
  }
  return {key: 'all', title: 'Все экспоненты', order: 0};
}

function renderExhibitors() {
  syncViewControls(exhibitorItems);
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const categoryFilter = $('exhibitor-category')?.value || '';
  const tierFilter = getSecondaryFilter('exhibitors');
  const visible = exhibitorItems.filter(item => {
    if (categoryFilter && item.category !== categoryFilter) return false;
    if (tierFilter && String(item.tier || '').toLowerCase() !== tierFilter) return false;
    if (!query) return true;
    const catLabel = EXHIBITOR_CATEGORIES[item.category] || item.category;
    const tierLabel = EXHIBITOR_TIERS[item.tier] || item.tier;
    const hay = [
      String(item.booth_number),
      'стенд ' + item.booth_number,
      '№ ' + item.booth_number,
      item.floor2_place_id,
      item.name,
      item.category,
      catLabel,
      item.tier,
      tierLabel,
      item.description,
      ...(item.modalities || []),
      ...(item.modalities || []).map(m => MODALITY_LABELS[m] || m),
      ...(item.therapeutic_areas || []),
      ...(item.therapeutic_areas || []).map(t => THERAPEUTIC_AREA_LABELS[t] || t),
      ...(item.offering_tags || []),
      ...(item.seeking_tags || []),
      ...(item.reps || []).flatMap(r => [r.name, r.title, r.specialty])
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru');
    return hay.includes(query);
  }).sort((a, b) => (Number(a.booth_number) || 999) - (Number(b.booth_number) || 999));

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
    container.replaceChildren(empty(query || categoryFilter || tierFilter ? 'По заданному фильтру стенды не найдены.' : 'Список партнёров пуст.'));
    return;
  }

  const groupBy = getGroupBy('exhibitors');
  const viewMode = getViewMode('exhibitors');
  if (groupBy !== 'none') {
    const groups = buildGroups(visible, item => classifyExhibitorGroup(item, groupBy));
    if (viewMode === 'grid') {
      container.replaceChildren(...groups.map(g =>
        createRecordGroup('exhibitors', g.key, g.title, g.items.length, g.items.map(it => buildExhibitorCard(it, openPartners)))
      ));
    } else {
      container.replaceChildren(...groups.map(g =>
        createRecordGroup('exhibitors', g.key, g.title, g.items.length, [buildExhibitorsTable(g.items, openPartners)])
      ));
    }
    return;
  }

  if (viewMode === 'grid') {
    container.replaceChildren(...visible.map(it => buildExhibitorCard(it, openPartners)));
    return;
  }
  container.replaceChildren(buildExhibitorsTable(visible, openPartners));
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

function reportTargetLabel(targetType) {
  const key = String(targetType || '').trim().toLowerCase();
  return REPORT_TARGET_LABELS[key] || AUDIT_TARGET_LABELS[key] || targetType || '';
}

function reportReasonLabel(reason) {
  const raw = String(reason || '').trim();
  if (!raw) return 'Жалоба участника';
  return REPORT_REASON_LABELS[raw.toLowerCase()] || raw;
}

function renderReports() {
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const openCount = reportItems.filter(r => r.status === 'open').length;
  renderSummaryChips([
    ['Всего жалоб', reportItems.length],
    ['Открытых', openCount],
    ['Закрытых', reportItems.length - openCount]
  ]);
  const visible = reportItems.filter(item => {
    if (!query) return true;
    const commentText = item.comment || item.details || '';
    const targetTypeText = reportTargetLabel(item.target_type);
    const reasonText = reportReasonLabel(item.reason);
    const hay = [
      item.reason,
      reasonText,
      commentText,
      item.target_type,
      targetTypeText,
      item.target_id,
      item.target_user_id,
      item.reporter_id,
      item.status,
      labels[item.status],
      item.resolution
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru');
    return hay.includes(query);
  });
  const container = $('records');
  if (!visible.length) {
    container.replaceChildren(empty(query ? 'По заданному запросу жалобы не найдены.' : 'Новых жалоб участников нет.'));
    return;
  }
  const readonly = isViewer();
  const nodes = visible.map(item => {
    const card = el('article', undefined, 'record');
    const body = el('div', undefined, 'record-body');
    const commentText = item.comment || item.details || '';
    const targetTypeText = reportTargetLabel(item.target_type);
    const title = reportReasonLabel(item.reason) + (targetTypeText ? ' · ' + targetTypeText : '');
    body.append(el('h2', title));
    const metaParts = [
      dateText(item.created_at),
      item.target_id ? 'Объект: ' + item.target_id : '',
      item.reporter_id ? 'От: ' + item.reporter_id : ''
    ].filter(Boolean);
    if (metaParts.length) body.append(el('p', metaParts.join(' · '), 'meta'));
    const statusCls = item.status === 'resolved' ? 'published' : item.status === 'open' ? 'status-warn' : '';
    body.append(el('span', labels[item.status] || item.status || 'Открыта', 'badge ' + statusCls));
    if (commentText) body.append(el('p', commentText, 'excerpt'));
    if (item.resolution) body.append(el('p', 'Решение: ' + item.resolution, 'hint'));

    const actions = el('div', undefined, 'actions');
    if (!readonly && item.status === 'open') {
      actions.append(
        button('Отметить решённой', async () => {
          const note = prompt('Комментарий к решению (необязательно):', '');
          if (note === null) return;
          await api('/admin/api/reports/' + pathId(item.id) + '/resolve', 'POST', {status: 'resolved', resolution: note});
          await load();
          status('Жалоба отмечена как решённая.');
        }, 'primary'),
        button('Отклонить', async () => {
          if (!confirm('Отклонить жалобу?')) return;
          await api('/admin/api/reports/' + pathId(item.id) + '/resolve', 'POST', {status: 'dismissed', resolution: ''});
          await load();
          status('Жалоба отклонена.');
        }, 'quiet')
      );
    }
    card.append(body);
    if (actions.childElementCount) card.append(actions);
    return card;
  });
  container.replaceChildren(...nodes);
}

async function toggleComponentFlag(key, enabled, config) {
  if (isViewer()) return null;
  const payload = config ? {enabled, config} : {enabled};
  try {
    return await v1Api('/api/v1/admin/components/' + pathId(key), 'PUT', payload);
  } catch (error) {
    if (error.sessionExpired) throw error;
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
      if (isViewer()) {
        input.checked = row.enabled;
        return;
      }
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
        if (idx >= 0) list[idx] = record;
        else list.push(record);
        sectionCache.clear();
        latestRevision = null;
        cacheChannel?.postMessage({type: 'changed'});
        stateLabel.textContent = finalEnabled ? 'Включено' : 'Отключено';
        stateLabel.classList.toggle('is-on', finalEnabled);
        updateComponentsSummary();
        status('Компонент «' + row.title + '» ' + (finalEnabled ? 'включён.' : 'отключён.'));
      } catch (error) {
        input.checked = !nextEnabled;
        if (!error?.sessionExpired) status(error.message, true);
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

function extractAuditItems(data) {
  if (Array.isArray(data)) return data;
  if (!data || typeof data !== 'object') return [];
  for (const key of ['items', 'entries', 'events', 'audit_log', 'logs']) {
    if (Array.isArray(data[key])) return data[key];
  }
  return [];
}

function auditDateText(value) {
  if (value === null || value === undefined || value === '') return '—';
  let date;
  if (typeof value === 'number' || (typeof value === 'string' && /^\d+(?:\.\d+)?$/.test(value.trim()))) {
    const num = Number(value);
    date = new Date(num < 1e12 ? num * 1000 : num);
  } else {
    date = new Date(value);
  }
  return Number.isNaN(date.getTime())
    ? String(value)
    : new Intl.DateTimeFormat('ru-RU', {dateStyle: 'medium', timeStyle: 'medium'}).format(date);
}

function auditActionLabel(actionName) {
  const raw = String(actionName || '').trim();
  if (!raw) return '—';
  const direct = AUDIT_ACTION_LABELS[raw] || AUDIT_ACTION_LABELS[raw.toLowerCase()];
  if (direct) return direct;
  const dotted = raw.toLowerCase().replace(/[:/\s]+/g, '.');
  if (AUDIT_ACTION_LABELS[dotted]) return AUDIT_ACTION_LABELS[dotted];
  const parts = dotted.split('.');
  if (parts.length === 2 && AUDIT_HTTP_VERB_LABELS[parts[0]]) {
    const target = AUDIT_TARGET_LABELS[parts[1]];
    if (target) return AUDIT_HTTP_VERB_LABELS[parts[0]] + ': ' + target.toLocaleLowerCase('ru');
  }
  return raw;
}

function normalizeAuditRow(item) {
  const rawTime = item.created_at ?? item.timestamp ?? item.ts ?? item.at ?? item.time ?? '';
  const actorId = String(item.actor_id ?? item.user_id ?? item.admin_id ?? '').trim();
  const actorName = String(item.actor_name ?? item.actor ?? item.username ?? '').trim();
  const actorRole = String(item.actor_role ?? item.role ?? '').trim().toLowerCase();
  const actionName = String(item.action ?? item.event ?? item.operation ?? '').trim();
  const targetType = String(item.target_type ?? item.object_type ?? item.entity_type ?? item.resource_type ?? '').trim();
  const targetId = String(item.target_id ?? item.object_id ?? item.entity_id ?? item.resource_id ?? item.target ?? item.object ?? '').trim();
  const targetLabel = String(item.target_label ?? item.target_name ?? '').trim();
  const rawDetails = item.details ?? item.metadata ?? item.meta ?? item.payload ?? item.changes ?? item.detail ?? '';
  let detailsObj = null;
  let detailsText = '';
  if (rawDetails && typeof rawDetails === 'object') {
    detailsObj = rawDetails;
    try { detailsText = JSON.stringify(rawDetails); } catch { detailsText = String(rawDetails); }
  } else if (typeof rawDetails === 'string' && rawDetails.trim()) {
    const trimmed = rawDetails.trim();
    if ((trimmed.startsWith('{') && trimmed.endsWith('}')) || (trimmed.startsWith('[') && trimmed.endsWith(']'))) {
      try {
        const parsed = JSON.parse(trimmed);
        if (parsed && typeof parsed === 'object') detailsObj = parsed;
      } catch {}
    }
    detailsText = trimmed;
  } else if (rawDetails !== '' && rawDetails !== null && rawDetails !== undefined) {
    detailsText = String(rawDetails);
  }
  return {rawTime, actorId, actorName, actorRole, actionName, targetType, targetId, targetLabel, detailsObj, detailsText};
}

function syncAuditActionFilter() {
  const select = $('audit-action');
  if (!select) return;
  const previous = select.value;
  const distinct = [...new Set(auditItems.map(item => String(item.action ?? item.event ?? item.operation ?? '').trim()).filter(Boolean))].sort();
  select.replaceChildren(new Option('Все действия', ''));
  distinct.forEach(actionName => {
    const label = auditActionLabel(actionName);
    const caption = label !== actionName ? label + ' (' + actionName + ')' : actionName;
    select.add(new Option(caption, actionName));
  });
  if (previous && distinct.includes(previous)) select.value = previous;
  else select.value = '';
}

function formatAuditDetailValue(val, key = '') {
  if (val === null || val === undefined) return '—';
  if (typeof val === 'boolean') return val ? 'да' : 'нет';
  if (typeof val === 'string') {
    const k = String(key || '').toLowerCase();
    const low = val.trim().toLowerCase();
    if ((k === 'status' || k === 'role' || k === 'label') && (labels[val] || labels[low])) {
      return labels[val] || labels[low];
    }
    if (k === 'target_type' && (REPORT_TARGET_LABELS[low] || AUDIT_TARGET_LABELS[low])) {
      return REPORT_TARGET_LABELS[low] || AUDIT_TARGET_LABELS[low];
    }
    if (k === 'category' && (POI_CATEGORIES[low] || EXHIBITOR_CATEGORIES[low])) {
      return POI_CATEGORIES[low] || EXHIBITOR_CATEGORIES[low];
    }
    if (k === 'kind' && (low === 'circle' || low === 'polygon')) {
      return low === 'circle' ? 'Круг' : 'Полигон';
    }
  }
  if (typeof val === 'object') {
    try { return JSON.stringify(val); } catch { return String(val); }
  }
  const text = String(val);
  return text.length > 160 ? text.slice(0, 157) + '…' : text;
}

function renderAuditLog() {
  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const actionFilter = $('audit-action')?.value || '';
  const normalized = auditItems.map(normalizeAuditRow);
  const visible = normalized.filter(row => {
    if (actionFilter && row.actionName !== actionFilter) return false;
    if (!query) return true;
    const hay = [
      auditDateText(row.rawTime),
      String(row.rawTime),
      row.actorName,
      row.actorId,
      row.actorRole,
      labels[row.actorRole],
      row.actionName,
      auditActionLabel(row.actionName),
      row.targetType,
      AUDIT_TARGET_LABELS[row.targetType.toLowerCase()],
      row.targetId,
      row.targetLabel,
      row.detailsText
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru');
    return hay.includes(query);
  });
  const uniqueActors = new Set(normalized.map(r => r.actorId || r.actorName).filter(Boolean));
  const uniqueActions = new Set(normalized.map(r => r.actionName).filter(Boolean));
  renderSummaryChips([
    ['Записей', visible.length + ' / ' + normalized.length],
    ['Исполнителей', uniqueActors.size],
    ['Типов действий', uniqueActions.size],
    ['Доступ', 'Только чтение']
  ]);
  const container = $('records');
  if (!visible.length) {
    container.replaceChildren(empty(query || actionFilter ? 'По заданному фильтру записи аудита не найдены.' : 'Записи аудита появятся здесь после выполнения административных операций.'));
    return;
  }
  const wrap = el('div', undefined, 'table-wrap');
  const table = el('table', undefined, 'admin-table audit-table');
  const thead = el('thead');
  const headRow = el('tr');
  ['Время', 'Исполнитель / Роль', 'Действие', 'Объект', 'Детали'].forEach(col => headRow.append(el('th', col)));
  thead.append(headRow);
  const tbody = el('tbody');
  visible.forEach(row => {
    const tr = el('tr');

    const timeTd = el('td', undefined, 'audit-time');
    const timeText = auditDateText(row.rawTime);
    const timeEl = el('span', timeText);
    if (row.rawTime) timeEl.title = String(row.rawTime);
    timeTd.append(timeEl);

    const actorTd = el('td', undefined, 'audit-actor');
    const primaryActor = row.actorName || row.actorId || '—';
    const actorHead = el('div', undefined, 'audit-actor-row');
    actorHead.append(el('span', primaryActor, 'audit-actor-name'));
    if (row.actorRole) {
      const roleCls = ['admin', 'organizer', 'viewer', 'system'].includes(row.actorRole) ? ' role-' + row.actorRole : '';
      actorHead.append(el('span', labels[row.actorRole] || row.actorRole, 'badge' + roleCls));
    }
    actorTd.append(actorHead);
    if (row.actorId && row.actorName && row.actorId !== row.actorName) {
      actorTd.append(el('span', row.actorId, 'audit-sub'));
    }

    const actionTd = el('td', undefined, 'audit-action-cell');
    const friendlyAction = auditActionLabel(row.actionName);
    actionTd.append(el('div', friendlyAction, 'audit-action-label'));
    if (row.actionName && friendlyAction !== row.actionName) {
      actionTd.append(el('code', row.actionName, 'audit-action-code'));
    } else if (row.actionName) {
      actionTd.firstChild.className = 'audit-action-code';
    }

    const targetTd = el('td', undefined, 'audit-target-cell');
    if (!row.targetType && !row.targetId && !row.targetLabel) {
      targetTd.append(el('span', '—', 'audit-muted'));
    } else {
      const targetRow = el('div', undefined, 'audit-target-row');
      if (row.targetType) {
        targetRow.append(el('span', AUDIT_TARGET_LABELS[row.targetType.toLowerCase()] || row.targetType, 'badge'));
      }
      if (row.targetId) {
        targetRow.append(el('code', row.targetId, 'audit-target-id'));
      }
      targetTd.append(targetRow);
      if (row.targetLabel) targetTd.append(el('div', row.targetLabel, 'audit-sub'));
    }

    const detailsTd = el('td', undefined, 'audit-details-cell');
    if (row.detailsObj && !Array.isArray(row.detailsObj) && Object.keys(row.detailsObj).length) {
      const list = el('div', undefined, 'audit-kv-list');
      Object.entries(row.detailsObj).slice(0, 12).forEach(([k, v]) => {
        const chip = el('span', undefined, 'audit-kv');
        const keyLabel = AUDIT_DETAIL_LABELS[k] || k;
        chip.append(el('strong', keyLabel + ': '), document.createTextNode(formatAuditDetailValue(v, k)));
        list.append(chip);
      });
      detailsTd.append(list);
    } else if (row.detailsText && row.detailsText !== '{}' && row.detailsText !== '[]') {
      detailsTd.append(el('span', row.detailsText.length > 260 ? row.detailsText.slice(0, 257) + '…' : row.detailsText, 'audit-detail-text'));
    } else {
      detailsTd.append(el('span', '—', 'audit-muted'));
    }

    tr.append(timeTd, actorTd, actionTd, targetTd, detailsTd);
    tbody.append(tr);
  });
  table.append(thead, tbody);
  wrap.append(table);
  container.replaceChildren(wrap);
}

async function fetchAuditLog() {
  try {
    return await v1Api('/api/v1/admin/audit-log?limit=100');
  } catch (error) {
    if (error.sessionExpired) throw error;
    if (error.status === 401 || error.status === 403) {
      let fallbackRes;
      try {
        fallbackRes = await fetch('/admin/api/audit-log?limit=100', {
          method: 'GET',
          cache: 'no-store',
          credentials: 'same-origin',
          headers: {'X-CSRF-Token': csrf}
        });
      } catch {
        throw error;
      }
      let fallbackData = null;
      try { fallbackData = await fallbackRes.json(); } catch {}
      if (fallbackRes.ok && fallbackData !== null) return fallbackData;
      if (fallbackRes.status === 401) {
        handleSessionExpired(typeof fallbackData?.detail === 'string' ? fallbackData.detail : '');
        const err = new Error($('login-error').textContent || SESSION_EXPIRED_MESSAGE);
        err.status = 401;
        err.sessionExpired = true;
        throw err;
      }
    }
    throw error;
  }
}

/* ==========================================================================
   Flexible Interactive Floor-2 Map Editor
   Primary renderer: 1:1 mv/navigator Vector Canvas2D directly from floor2.bin
   in exact north-up metric local coordinates (lx, ly) — matching Android
   MapGLView.kt & iOS IosFloor2Navigator.kt 100%.
   Graceful fallback: calibrated biotech-floor2-fused.png / meta.json grid
   ONLY if /api/v1/map/binary/floor2.bin cannot be fetched.
   ========================================================================== */

const mapEditor = (() => {
  const FUSED_REF_W = 3200;
  const FUSED_REF_H = 2240;
  const FUSED_SCALE = 5.616270;
  const FUSED_OX = 1965.0155;
  const FUSED_OY = 1610.6012;
  const FUSED_ROT_DEG = 17.60;
  const FUSED_BUILD_BOX = {x0: 1020, y0: 255, x1: 2960, y1: 1965};

  const FLAGSHIP_LABELS = new Set([
    'Зал пленарных заседаний',
    'Зал «Атом»',
    'Библиотека',
    'Вход № 1',
    'Вход № 2',
    '5. Зал «Вектор»',
    '2. Зал «Зима»',
    'Укрытие'
  ]);

  const DRAWER_TITLES = {
    closures: 'Перекрытия',
    pois: 'Точки и стенды',
    zones: 'Скрытые зоны'
  };

  let initialized = false;
  let state = null;
  let vectorGeom = null;
  let vectorReady = false;
  let vectorLoading = false;
  let vectorFailed = false;
  let image = null;
  let imageReady = false;
  let imageError = false;
  let canvas = null;
  let ctx = null;
  let viewportEl = null;
  let resizeObs = null;
  let rafId = 0;

  let mode = 'view'; // 'view' | 'closures' | 'pois' | 'zones'
  let layers = {closures: true, pois: true, zones: true};
  let searchQuery = '';
  let poiCategoryFilter = '';

  const cam = {tx: 0, ty: 0, zoom: 2.0, fitted: false, userMoved: false};
  let viewW = 800;
  let viewH = 560;

  // Pointer & gesture state
  const activePointers = new Map();
  let pinchState = null;
  let pointerAction = null; // {type: 'pan' | 'drag-poi' | 'drag-closure-center' | 'resize-closure-radius' | 'drag-poly-vertex', ...}
  let hoverLocal = null;
  let hoverCanvas = null;
  let hoverPoiId = null;
  let hoverClosureId = null;
  let hoverZoneId = null;
  let hoverHandle = null;
  let quickMenuLocal = null;
  let spacePanning = false;
  let lastClickStamp = 0;
  let lastClickPos = null;

  // Mode 1: Closure draft / selection
  let selectedClosureId = null;
  let closureKind = 'circle'; // 'circle' | 'polygon'
  let closureDraftCenter = null; // [lx, ly]
  let closureDraftRadius = 4.0;
  let closureDraftPoly = []; // [[lx, ly], ...]
  let closurePolyClosed = false;

  // Mode 2: POI selection / add / drag
  let selectedPoiId = null;
  let addingPoi = false;
  let draftNewPoiPos = null; // [lx, ly]
  let draggingPoi = null; // {poi, x, y}

  // Mode 3: Masked Zone draft / selection
  let selectedZoneId = null;
  let zoneDraftPoly = []; // [[lx, ly], ...]
  let zonePolyClosed = false;

  function isFiniteNum(v) {
    return v !== null && v !== undefined && v !== '' && typeof v !== 'boolean' && Number.isFinite(Number(v));
  }

  function round2(v) {
    return Math.round(Number(v) * 100) / 100;
  }

  function getMetaCenter() {
    const c = state?.meta?.center || state?.event_map?.coordinateFrame?.center;
    if (Array.isArray(c) && c.length >= 2 && isFiniteNum(c[0]) && isFiniteNum(c[1])) {
      return [Number(c[0]), Number(c[1])];
    }
    return [200, 110];
  }

  function getMetaGrid() {
    const g = state?.meta?.grid || state?.event_map?.coordinateFrame?.grid;
    return {
      x0: isFiniteNum(g?.x0) ? Number(g.x0) : -150,
      y1: isFiniteNum(g?.y1) ? Number(g.y1) : 480,
      res: isFiniteNum(g?.res) && Number(g.res) > 0 ? Number(g.res) : 0.3,
      cols: isFiniteNum(g?.cols) ? Number(g.cols) : 2334,
      rows: isFiniteNum(g?.rows) ? Number(g.rows) : 2467
    };
  }

  function getImageDims() {
    if (imageReady && image && image.naturalWidth > 0 && image.naturalHeight > 0) {
      return {w: image.naturalWidth, h: image.naturalHeight};
    }
    return {w: FUSED_REF_W, h: FUSED_REF_H};
  }

  function isFusedProjection() {
    const {w, h} = getImageDims();
    const g = getMetaGrid();
    if (imageReady && w === g.cols && h === g.rows) {
      return false;
    }
    const aspect = w / h;
    if (Math.abs(aspect - FUSED_REF_W / FUSED_REF_H) < 0.08) return true;
    const rotDegRaw = state?.event_map?.coordinateFrame?.pdfDisplayRotationDeg;
    return isFiniteNum(rotDegRaw);
  }

  function getDisplayRotRad() {
    const rotDegRaw = state?.event_map?.coordinateFrame?.pdfDisplayRotationDeg;
    const cwDeg = isFiniteNum(rotDegRaw) ? -Number(rotDegRaw) : FUSED_ROT_DEG;
    return (cwDeg * Math.PI) / 180;
  }

  function localToImg(lx, ly) {
    const {w, h} = getImageDims();
    if (isFusedProjection()) {
      const rad = getDisplayRotRad();
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      const rx = lx * c + ly * s;
      const ry = -lx * s + ly * c;
      const sx = w / FUSED_REF_W;
      const sy = h / FUSED_REF_H;
      return [(FUSED_OX + rx * FUSED_SCALE) * sx, (FUSED_OY - ry * FUSED_SCALE) * sy];
    }
    const [cx, cy] = getMetaCenter();
    const g = getMetaGrid();
    const px = ((lx + cx - g.x0) / g.res) * (w / g.cols);
    const py = ((g.y1 - (ly + cy)) / g.res) * (h / g.rows);
    return [px, py];
  }

  function imgToLocal(px, py) {
    const {w, h} = getImageDims();
    if (isFusedProjection()) {
      const rad = getDisplayRotRad();
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      const refX = px * (FUSED_REF_W / w);
      const refY = py * (FUSED_REF_H / h);
      const rx = (refX - FUSED_OX) / FUSED_SCALE;
      const ry = (FUSED_OY - refY) / FUSED_SCALE;
      const lx = rx * c - ry * s;
      const ly = rx * s + ry * c;
      return [lx, ly];
    }
    const [cx, cy] = getMetaCenter();
    const g = getMetaGrid();
    const gx = px * (g.cols / w);
    const gy = py * (g.rows / h);
    const lx = g.x0 + gx * g.res - cx;
    const ly = g.y1 - gy * g.res - cy;
    return [lx, ly];
  }

  function metresToImgPx(metres) {
    const {w} = getImageDims();
    if (isFusedProjection()) {
      return metres * FUSED_SCALE * (w / FUSED_REF_W);
    }
    const g = getMetaGrid();
    return (metres / g.res) * (w / g.cols);
  }

  function useVector() {
    return Boolean(vectorReady && vectorGeom);
  }

  function parseFloorBin(buf) {
    if (!(buf instanceof ArrayBuffer) || buf.byteLength < 8) {
      throw new Error('Invalid floor2.bin buffer');
    }
    const view = new DataView(buf);
    const hlen = view.getUint32(0, true);
    if (!hlen || 4 + hlen > buf.byteLength) {
      throw new Error('Invalid floor2.bin header length');
    }
    const hdrBytes = new Uint8Array(buf, 4, hlen);
    const hdrText = typeof TextDecoder === 'function'
      ? new TextDecoder('utf-8').decode(hdrBytes)
      : String.fromCharCode(...hdrBytes);
    const hdr = JSON.parse(hdrText);
    if (!Array.isArray(hdr)) {
      throw new Error('Invalid floor2.bin header JSON');
    }
    // Payload starts at 4-byte aligned boundary after [u32 hlen][UTF-8 JSON header] (matches write_floor_bin)
    const base = (4 + hlen + 3) & ~3;
    const rawLayers = {};
    for (const entry of hdr) {
      if (!entry || typeof entry.k !== 'string') continue;
      const off = base + Number(entry.off || 0);
      const len = Number(entry.len || 0);
      if (off < 0 || len < 0 || off + len > buf.byteLength) {
        throw new Error('floor2.bin layer out of bounds: ' + entry.k);
      }
      if (entry.dtype === 'float32') {
        const count = Math.floor(len / 4);
        rawLayers[entry.k] = (off % 4 === 0)
          ? new Float32Array(buf, off, count)
          : new Float32Array(buf.slice(off, off + count * 4));
      } else if (entry.dtype === 'uint32') {
        const count = Math.floor(len / 4);
        rawLayers[entry.k] = (off % 4 === 0)
          ? new Uint32Array(buf, off, count)
          : new Uint32Array(buf.slice(off, off + count * 4));
      } else if (entry.dtype === 'uint8') {
        rawLayers[entry.k] = new Uint8Array(buf, off, len);
      } else if (entry.dtype === 'uint16') {
        const count = Math.floor(len / 2);
        rawLayers[entry.k] = (off % 2 === 0)
          ? new Uint16Array(buf, off, count)
          : new Uint16Array(buf.slice(off, off + count * 2));
      }
    }

    const roomXY = rawLayers.room_xy || new Float32Array(0);
    const roomIdx = rawLayers.room_idx || new Uint32Array(0);
    const roomRGB = rawLayers.room_rgb || new Uint8Array(0);
    const wallXY = rawLayers.wall_xy || new Float32Array(0);
    const wallIdx = rawLayers.wall_idx || new Uint32Array(0);
    const doorXY = rawLayers.door_xy || new Float32Array(0);
    const stairXY = rawLayers.stair_xy || new Float32Array(0);
    const furnXY = rawLayers.furn_xy || new Float32Array(0);

    let minX = Infinity;
    let minY = Infinity;
    let maxX = -Infinity;
    let maxY = -Infinity;
    const expandBbox = arr => {
      for (let i = 0; i + 1 < arr.length; i += 2) {
        const x = arr[i];
        const y = arr[i + 1];
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
    };
    expandBbox(roomXY);
    expandBbox(wallXY);
    if (!Number.isFinite(minX)) {
      minX = -147.5;
      minY = -80.3;
      maxX = 162.4;
      maxY = 204.4;
    }

    const hasPath2D = typeof Path2D === 'function';
    const roomRuns = [];
    for (let i = 0; i + 2 < roomIdx.length; i += 3) {
      const i0 = roomIdx[i];
      const i1 = roomIdx[i + 1];
      const i2 = roomIdx[i + 2];
      if (i0 * 2 + 1 >= roomXY.length || i1 * 2 + 1 >= roomXY.length || i2 * 2 + 1 >= roomXY.length) continue;
      const cOff = i0 * 3;
      const r = cOff + 2 < roomRGB.length ? roomRGB[cOff] : 218;
      const g = cOff + 2 < roomRGB.length ? roomRGB[cOff + 1] : 238;
      const b = cOff + 2 < roomRGB.length ? roomRGB[cOff + 2] : 236;
      const color = `rgb(${r},${g},${b})`;
      let run = roomRuns[roomRuns.length - 1];
      if (!run || run.color !== color) {
        run = {color, path: hasPath2D ? new Path2D() : null, tris: []};
        roomRuns.push(run);
      }
      const x0 = roomXY[i0 * 2];
      const y0 = roomXY[i0 * 2 + 1];
      const x1 = roomXY[i1 * 2];
      const y1 = roomXY[i1 * 2 + 1];
      const x2 = roomXY[i2 * 2];
      const y2 = roomXY[i2 * 2 + 1];
      if (run.path) {
        run.path.moveTo(x0, -y0);
        run.path.lineTo(x1, -y1);
        run.path.lineTo(x2, -y2);
        run.path.closePath();
      } else {
        run.tris.push(x0, y0, x1, y1, x2, y2);
      }
    }

    let wallPath = null;
    if (hasPath2D && wallIdx.length >= 3) {
      wallPath = new Path2D();
      for (let i = 0; i + 2 < wallIdx.length; i += 3) {
        const i0 = wallIdx[i];
        const i1 = wallIdx[i + 1];
        const i2 = wallIdx[i + 2];
        if (i0 * 2 + 1 >= wallXY.length || i1 * 2 + 1 >= wallXY.length || i2 * 2 + 1 >= wallXY.length) continue;
        wallPath.moveTo(wallXY[i0 * 2], -wallXY[i0 * 2 + 1]);
        wallPath.lineTo(wallXY[i1 * 2], -wallXY[i1 * 2 + 1]);
        wallPath.lineTo(wallXY[i2 * 2], -wallXY[i2 * 2 + 1]);
        wallPath.closePath();
      }
    }

    const buildLinePath = segs => {
      if (!hasPath2D || segs.length < 4) return null;
      const p = new Path2D();
      for (let i = 0; i + 3 < segs.length; i += 4) {
        p.moveTo(segs[i], -segs[i + 1]);
        p.lineTo(segs[i + 2], -segs[i + 3]);
      }
      return p;
    };

    return {
      roomXY,
      roomIdx,
      roomRGB,
      wallXY,
      wallIdx,
      doorXY,
      stairXY,
      furnXY,
      bbox: [minX, minY, maxX, maxY],
      roomRuns,
      wallPath,
      furnPath: buildLinePath(furnXY),
      stairPath: buildLinePath(stairXY),
      doorPath: buildLinePath(doorXY)
    };
  }

  function getVectorBbox() {
    const metaBox = state?.meta?.floors?.[0]?.bbox;
    const vb = vectorGeom?.bbox;
    if (Array.isArray(vb) && vb.length === 4 && Array.isArray(metaBox) && metaBox.length === 4) {
      return [
        Math.min(Number(vb[0]), Number(metaBox[0])),
        Math.min(Number(vb[1]), Number(metaBox[1])),
        Math.max(Number(vb[2]), Number(metaBox[2])),
        Math.max(Number(vb[3]), Number(metaBox[3]))
      ];
    }
    if (Array.isArray(vb) && vb.length === 4) return vb;
    if (Array.isArray(metaBox) && metaBox.length === 4) return metaBox.map(Number);
    return [-147.5, -80.3, 162.4, 204.4];
  }

  function metresToCanvasPx(metres) {
    if (useVector()) return metres * cam.zoom;
    return metresToImgPx(metres) * cam.zoom;
  }

  function imgToCanvas(px, py) {
    return [px * cam.zoom + cam.tx, py * cam.zoom + cam.ty];
  }

  function canvasToImg(sx, sy) {
    return [(sx - cam.tx) / cam.zoom, (sy - cam.ty) / cam.zoom];
  }

  function localToCanvas(lx, ly) {
    if (useVector()) {
      return [cam.tx + lx * cam.zoom, cam.ty - ly * cam.zoom];
    }
    const [px, py] = localToImg(lx, ly);
    return imgToCanvas(px, py);
  }

  function canvasToLocal(sx, sy) {
    if (useVector()) {
      return [(sx - cam.tx) / cam.zoom, (cam.ty - sy) / cam.zoom];
    }
    const [px, py] = canvasToImg(sx, sy);
    return imgToLocal(px, py);
  }

  function poiLocalXY(poi) {
    if (isFiniteNum(poi?.x) && isFiniteNum(poi?.y)) {
      return [Number(poi.x), Number(poi.y)];
    }
    if (Array.isArray(poi?.local) && poi.local.length >= 2 && isFiniteNum(poi.local[0]) && isFiniteNum(poi.local[1])) {
      return [Number(poi.local[0]), Number(poi.local[1])];
    }
    if (Array.isArray(poi?.abs) && poi.abs.length >= 2 && isFiniteNum(poi.abs[0]) && isFiniteNum(poi.abs[1])) {
      const [cx, cy] = getMetaCenter();
      return [Number(poi.abs[0]) - cx, Number(poi.abs[1]) - cy];
    }
    return [0, 0];
  }

  function polygonCentroid(poly) {
    if (!Array.isArray(poly) || !poly.length) return [0, 0];
    let sx = 0;
    let sy = 0;
    for (const pt of poly) {
      sx += Number(pt[0]) || 0;
      sy += Number(pt[1]) || 0;
    }
    return [sx / poly.length, sy / poly.length];
  }

  function pointInPolygon(x, y, poly) {
    if (!Array.isArray(poly) || poly.length < 3) return false;
    let inside = false;
    for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
      const xi = poly[i][0];
      const yi = poly[i][1];
      const xj = poly[j][0];
      const yj = poly[j][1];
      const intersect = ((yi > y) !== (yj > y)) && (x < ((xj - xi) * (y - yi)) / ((yj - yi) || 1e-9) + xi);
      if (intersect) inside = !inside;
    }
    return inside;
  }

  function scheduleDraw() {
    if (rafId || !canvas) return;
    rafId = requestAnimationFrame(() => {
      rafId = 0;
      draw();
    });
  }

  function resizeCanvas() {
    if (!canvas || !viewportEl) return;
    const rect = viewportEl.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const prevW = viewW;
    const prevH = viewH;
    viewW = rect.width;
    viewH = rect.height;
    const dpr = Math.min(window.devicePixelRatio || 1, 2.5);
    canvas.width = Math.round(viewW * dpr);
    canvas.height = Math.round(viewH * dpr);
    if (!cam.fitted || !cam.userMoved) {
      fitView();
    } else {
      cam.tx += (viewW - prevW) * 0.5;
      cam.ty += (viewH - prevH) * 0.5;
      scheduleDraw();
    }
  }

  function fitView() {
    if (!viewW || !viewH) return;
    if (useVector()) {
      const [minX, minY, maxX, maxY] = getVectorBbox();
      const pad = 26;
      const bw = Math.max(1, maxX - minX);
      const bh = Math.max(1, maxY - minY);
      const midX = (minX + maxX) * 0.5;
      const midY = (minY + maxY) * 0.5;
      cam.zoom = Math.max(0.6, Math.min(45.0, Math.min((viewW - pad * 2) / bw, (viewH - pad * 2) / bh)));
      cam.tx = viewW * 0.5 - midX * cam.zoom;
      cam.ty = viewH * 0.5 + midY * cam.zoom;
      cam.fitted = true;
      cam.userMoved = false;
      scheduleDraw();
      return;
    }
    const {w, h} = getImageDims();
    let x0 = 0;
    let y0 = 0;
    let x1 = w;
    let y1 = h;
    if (isFusedProjection()) {
      const sx = w / FUSED_REF_W;
      const sy = h / FUSED_REF_H;
      x0 = FUSED_BUILD_BOX.x0 * sx;
      y0 = FUSED_BUILD_BOX.y0 * sy;
      x1 = FUSED_BUILD_BOX.x1 * sx;
      y1 = FUSED_BUILD_BOX.y1 * sy;
    }
    const pad = 20;
    const bw = Math.max(1, x1 - x0);
    const bh = Math.max(1, y1 - y0);
    cam.zoom = Math.min((viewW - pad * 2) / bw, (viewH - pad * 2) / bh);
    cam.tx = viewW * 0.5 - (x0 + bw * 0.5) * cam.zoom;
    cam.ty = viewH * 0.5 - (y0 + bh * 0.5) * cam.zoom;
    cam.fitted = true;
    cam.userMoved = false;
    scheduleDraw();
  }

  function zoomAt(factor, cx = viewW * 0.5, cy = viewH * 0.5) {
    const prev = cam.zoom;
    const minZ = useVector() ? 0.6 : 0.12;
    const maxZ = useVector() ? 45.0 : 6.0;
    const next = Math.max(minZ, Math.min(maxZ, prev * factor));
    const ratio = next / prev;
    cam.tx = cx - (cx - cam.tx) * ratio;
    cam.ty = cy - (cy - cam.ty) * ratio;
    cam.zoom = next;
    cam.userMoved = true;
    scheduleDraw();
  }

  function focusLocal(lx, ly, minZoom = 0.65) {
    if (useVector()) {
      const targetZoom = Math.min(45.0, Math.max(cam.zoom, Math.max(5.5, minZoom * FUSED_SCALE)));
      cam.zoom = targetZoom;
      cam.tx = viewW * 0.5 - lx * cam.zoom;
      cam.ty = viewH * 0.5 + ly * cam.zoom;
      cam.fitted = true;
      cam.userMoved = true;
      scheduleDraw();
      return;
    }
    const [px, py] = localToImg(lx, ly);
    if (cam.zoom < minZoom) cam.zoom = minZoom;
    cam.tx = viewW * 0.5 - px * cam.zoom;
    cam.ty = viewH * 0.5 - py * cam.zoom;
    cam.fitted = true;
    cam.userMoved = true;
    scheduleDraw();
  }

  function ensureVectorLoaded() {
    if (vectorReady || vectorLoading) return;
    if (vectorFailed) {
      ensureImageLoaded();
      return;
    }
    vectorLoading = true;
    const overlay = $('map-loading-overlay');
    if (overlay) overlay.hidden = false;
    fetch('/api/v1/map/binary/floor2.bin', {credentials: 'same-origin'})
      .then(res => {
        if (!res || !res.ok || typeof res.arrayBuffer !== 'function') {
          throw new Error('floor2.bin unavailable');
        }
        return res.arrayBuffer();
      })
      .then(buf => {
        vectorGeom = parseFloorBin(buf);
        vectorReady = true;
        vectorLoading = false;
        vectorFailed = false;
        if (overlay) overlay.hidden = true;
        cam.fitted = false;
        fitView();
      })
      .catch(() => {
        vectorGeom = null;
        vectorReady = false;
        vectorLoading = false;
        vectorFailed = true;
        ensureImageLoaded();
      });
  }

  function ensureImageLoaded() {
    if (useVector()) return;
    if (image && (imageReady || !imageError)) return;
    imageReady = false;
    imageError = false;
    const overlay = $('map-loading-overlay');
    if (overlay) overlay.hidden = false;
    const img = new Image();
    img.onload = () => {
      image = img;
      imageReady = true;
      imageError = false;
      if (overlay) overlay.hidden = true;
      if (!useVector()) {
        cam.fitted = false;
        fitView();
      }
    };
    img.onerror = () => {
      imageReady = false;
      imageError = true;
      if (overlay) overlay.hidden = true;
      scheduleDraw();
    };
    img.src = '/api/v1/map/image';
    image = img;
  }

  function poiPinColor(cat) {
    switch (cat) {
      case 'hall': return '#0F9D8A';
      case 'booth': return '#356AFF';
      case 'shelter': return '#7C3AED';
      case 'wc': return '#64748B';
      case 'entrance':
      case 'escalator': return '#0284C7';
      case 'registration': return '#0F9D8A';
      default: return '#0F94F3';
    }
  }

  function poiBoothNumber(poi) {
    const n = poi.hall_num ?? poi.hallNumber ?? poi.boothNumber;
    if (n !== null && n !== undefined && n !== '') return String(n);
    const m = String(poi.name || '').match(/\d+/);
    return m ? m[0] : '';
  }

  function drawVectorGeometry() {
    if (!vectorGeom) return;
    const sc = Math.max(0.1, cam.zoom);
    const useTransform = typeof ctx.scale === 'function' && Boolean(vectorGeom.wallPath || (vectorGeom.roomRuns[0]?.path));

    if (useTransform) {
      ctx.save();
      ctx.translate(cam.tx, cam.ty);
      ctx.scale(sc, sc);

      // Layer 2: Filled room_xy triangles colored by per-vertex room_rgb (exact painter's order)
      for (const run of vectorGeom.roomRuns) {
        if (!run.path) continue;
        ctx.fillStyle = run.color;
        ctx.fill(run.path);
      }

      // Layer 3: Filled wall_xy triangles in crisp architectural dark slate #334155
      if (vectorGeom.wallPath) {
        ctx.fillStyle = '#334155';
        ctx.fill(vectorGeom.wallPath);
      }

      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';

      // Layer 4: furn_xy segments (Atom 12 amphitheater tiers!) in crisp #0B7A6B / rgba(15,23,42,0.28)
      if (vectorGeom.furnPath) {
        ctx.strokeStyle = 'rgba(15, 23, 42, 0.28)';
        ctx.lineWidth = (sc > 10 ? 1.5 : 1.0) / sc;
        ctx.stroke(vectorGeom.furnPath);
      }

      // Layer 5: stair_xy segments (3 escalators!) in crisp #0284C7
      if (vectorGeom.stairPath) {
        ctx.strokeStyle = '#0284C7';
        ctx.lineWidth = (sc > 10 ? 2.2 : 1.45) / sc;
        ctx.stroke(vectorGeom.stairPath);
      }

      // Layer 6: door_xy segments (cleaned public/evacuation doors!) in crisp #0F9D8A
      if (vectorGeom.doorPath) {
        ctx.strokeStyle = '#0F9D8A';
        ctx.lineWidth = (sc > 10 ? 2.1 : 1.35) / sc;
        ctx.stroke(vectorGeom.doorPath);
      }

      ctx.restore();
      return;
    }

    // Fallback software path for environments without Path2D/ctx.scale
    for (const run of vectorGeom.roomRuns) {
      ctx.beginPath();
      for (let i = 0; i + 5 < run.tris.length; i += 6) {
        ctx.moveTo(cam.tx + run.tris[i] * sc, cam.ty - run.tris[i + 1] * sc);
        ctx.lineTo(cam.tx + run.tris[i + 2] * sc, cam.ty - run.tris[i + 3] * sc);
        ctx.lineTo(cam.tx + run.tris[i + 4] * sc, cam.ty - run.tris[i + 5] * sc);
        ctx.closePath();
      }
      ctx.fillStyle = run.color;
      ctx.fill();
    }
    const {wallXY, wallIdx, furnXY, stairXY, doorXY} = vectorGeom;
    if (wallIdx.length >= 3) {
      ctx.beginPath();
      for (let i = 0; i + 2 < wallIdx.length; i += 3) {
        const i0 = wallIdx[i] * 2;
        const i1 = wallIdx[i + 1] * 2;
        const i2 = wallIdx[i + 2] * 2;
        ctx.moveTo(cam.tx + wallXY[i0] * sc, cam.ty - wallXY[i0 + 1] * sc);
        ctx.lineTo(cam.tx + wallXY[i1] * sc, cam.ty - wallXY[i1 + 1] * sc);
        ctx.lineTo(cam.tx + wallXY[i2] * sc, cam.ty - wallXY[i2 + 1] * sc);
        ctx.closePath();
      }
      ctx.fillStyle = '#334155';
      ctx.fill();
    }
    const drawSegs = (segs, color, widthPx) => {
      if (!segs || segs.length < 4) return;
      ctx.beginPath();
      for (let i = 0; i + 3 < segs.length; i += 4) {
        ctx.moveTo(cam.tx + segs[i] * sc, cam.ty - segs[i + 1] * sc);
        ctx.lineTo(cam.tx + segs[i + 2] * sc, cam.ty - segs[i + 3] * sc);
      }
      ctx.strokeStyle = color;
      ctx.lineWidth = widthPx;
      ctx.stroke();
    };
    drawSegs(furnXY, 'rgba(15, 23, 42, 0.28)', sc > 10 ? 1.5 : 1.0);
    drawSegs(stairXY, '#0284C7', sc > 10 ? 2.2 : 1.45);
    drawSegs(doorXY, '#0F9D8A', sc > 10 ? 2.1 : 1.35);
  }

  function isPointInActiveZones(lx, ly, zones) {
    if (!layers.zones || !Array.isArray(zones) || !zones.length) return false;
    for (const z of zones) {
      if (z.active && Array.isArray(z.polygon) && z.polygon.length >= 3 && pointInPolygon(lx, ly, z.polygon)) {
        return true;
      }
    }
    return false;
  }

  function buildSyncedFloorLabels() {
    const rawLabels = state?.meta?.floors?.[0]?.labels;
    const basePlaces = state?.base_places || [];
    const overrides = state?.pois_override || [];
    const mergedPlaces = state?.merged_places || [];
    const ovByPoiId = new Map();
    overrides.forEach(ov => {
      if (ov && ov.poi_id) ovByPoiId.set(ov.poi_id, ov);
    });

    const consumedOverrideIds = new Set();
    const out = [];

    if (Array.isArray(rawLabels)) {
      for (const item of rawLabels) {
        if (!Array.isArray(item) || item.length < 3) continue;
        let lx = Number(item[0]);
        let ly = Number(item[1]);
        let text = String(item[2] || '').trim();
        let sub = String(item[3] || '').trim();
        const prio = Number(item[4] || 1);
        if (!Number.isFinite(lx) || !Number.isFinite(ly) || !text) continue;

        const isBooth = /^Стенд\s+\d+/i.test(text);
        let hidden = false;

        // Reflect live Admin POI overrides on matching base label
        for (const bp of basePlaces) {
          const ov = ovByPoiId.get(bp.id);
          if (!ov) continue;
          const [blx, bly] = poiLocalXY(bp);
          if (Math.hypot(blx - lx, bly - ly) < 0.8) {
            consumedOverrideIds.add(ov.poi_id);
            if (ov.hidden) {
              hidden = true;
            } else {
              lx = Number(ov.x);
              ly = Number(ov.y);
              if (isBooth) {
                if (ov.hall_num !== null && ov.hall_num !== undefined) text = 'Стенд ' + ov.hall_num;
                sub = ov.short_name || ov.name || sub;
              } else {
                text = ov.short_name || ov.name || text;
              }
            }
            break;
          }
        }
        if (hidden) continue;

        const flagship = prio >= 2 && FLAGSHIP_LABELS.has(text) ? 1 : 0;
        out.push({lx, ly, text, sub, prio, isBooth, flagship});
      }
    }

    // Include custom (non-base) non-hidden POIs created by admins
    for (const poi of mergedPlaces) {
      if (!poi || poi.hidden) continue;
      if (!poi.custom && !consumedOverrideIds.has(poi.id)) continue;
      if (consumedOverrideIds.has(poi.id)) continue;
      const [lx, ly] = poiLocalXY(poi);
      const isBooth = poi.category === 'booth';
      const labelTxt = poi.shortName || poi.short_name || poi.name || '';
      if (!labelTxt) continue;
      out.push({
        lx,
        ly,
        text: isBooth ? ('Стенд ' + (poiBoothNumber(poi) || '')) : labelTxt,
        sub: isBooth ? labelTxt : '',
        prio: poi.category === 'hall' ? 2 : 1,
        isBooth,
        flagship: 0
      });
    }

    out.sort((a, b) => (b.prio - a.prio) || (b.flagship - a.flagship));
    return out;
  }

  function drawVectorLabels(zones) {
    const sc = cam.zoom;
    const labels = buildSyncedFloorLabels();
    if (!labels.length) return;

    const placed = [];
    const overlaps = rect => {
      for (const r of placed) {
        if (rect.x0 < r.x1 && rect.x1 > r.x0 && rect.y0 < r.y1 && rect.y1 > r.y0) return true;
      }
      return false;
    };

    ctx.save();
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.lineJoin = 'round';

    const majorFontSize = sc < 2.5 ? 11 : sc < 5.0 ? 11.5 : 12.5;
    const minorFontSize = sc < 4.5 ? 10 : 11;

    for (const lbl of labels) {
      const isMajor = lbl.prio >= 2;
      if (isMajor && sc < 1.0) continue;
      if (!isMajor && !lbl.isBooth && sc < 2.1) continue;
      if (lbl.isBooth) {
        // When POI pills are visible, booths already show clean numbered pills at sc>=3.8;
        // render crisp exhibitor company names cleanly when zoomed in (sc>=7.5).
        if (layers.pois && sc < 7.5) continue;
        if (!layers.pois && sc < 4.2) continue;
      }
      if (isPointInActiveZones(lbl.lx, lbl.ly, zones)) continue;

      const [sx, sy] = localToCanvas(lbl.lx, lbl.ly);
      if (sx < -100 || sy < -30 || sx > viewW + 100 || sy > viewH + 30) continue;

      let displayText = lbl.text;
      if (lbl.isBooth) {
        if (layers.pois) {
          displayText = lbl.sub || lbl.text;
        } else if (sc >= 9.0 && lbl.sub) {
          displayText = `${lbl.text} · ${lbl.sub}`;
        }
      }

      const fontSize = isMajor ? majorFontSize : minorFontSize;
      ctx.font = `${isMajor ? 600 : 500} ${fontSize}px -apple-system, BlinkMacSystemFont, Roboto, "Segoe UI", Arial, sans-serif`;
      const tw = ctx.measureText(displayText).width;
      const th = fontSize + 3;
      // Offset cleanly below subtle POI anchor pin when POI layer is visible so pin NEVER obscures text!
      const yOff = layers.pois ? (lbl.isBooth ? 15 : isMajor ? 13 : 11) : 0;
      const lyScreen = sy + yOff;
      const padX = 5;
      const padY = 2;
      const rect = {
        x0: sx - tw * 0.5 - padX,
        y0: lyScreen - th * 0.5 - padY,
        x1: sx + tw * 0.5 + padX,
        y1: lyScreen + th * 0.5 + padY
      };
      if (overlaps(rect)) continue;
      placed.push(rect);

      if (typeof ctx.strokeText === 'function') {
        ctx.strokeStyle = 'rgba(255, 255, 255, 0.94)';
        ctx.lineWidth = isMajor ? 3.8 : 3.2;
        ctx.strokeText(displayText, sx, lyScreen);
      }
      ctx.fillStyle = isMajor ? '#1E293B' : '#334155';
      ctx.fillText(displayText, sx, lyScreen);
    }
    ctx.restore();
  }

  function drawVectorHud() {
    if (!useVector() || viewW < 220 || viewH < 180) return;
    const sc = cam.zoom;
    ctx.save();

    // Top-right north-up indicator matching mobile mv/navigator orientation
    const drawerOpen = Boolean($('map-inspector-drawer') && !$('map-inspector-drawer').hidden);
    const nx = drawerOpen ? Math.max(40, viewW - 384) : viewW - 26;
    const ny = 24;
    ctx.beginPath();
    ctx.arc(nx, ny, 14, 0, Math.PI * 2);
    ctx.fillStyle = 'rgba(255, 255, 255, 0.92)';
    ctx.fill();
    ctx.strokeStyle = '#CBD5E1';
    ctx.lineWidth = 1;
    ctx.stroke();
    ctx.fillStyle = '#0F9D8A';
    ctx.font = '700 10px -apple-system, Roboto, Arial, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText('N↑', nx, ny + 0.5);

    // Bottom-left metric scale bar positioned cleanly above #map-coords-readout
    const steps = [1, 2, 5, 10, 20, 25, 50, 100];
    let niceM = 50;
    for (const m of steps) {
      if (m * sc >= 46 && m * sc <= 130) {
        niceM = m;
        break;
      }
      if (m * sc < 46) niceM = m;
    }
    const barPx = Math.max(24, Math.min(140, niceM * sc));
    const bx = 20;
    const by = viewH - 52;
    ctx.beginPath();
    ctx.roundRect(bx - 6, by - 17, barPx + 12, 23, 6);
    ctx.fillStyle = 'rgba(255, 255, 255, 0.88)';
    ctx.fill();
    ctx.strokeStyle = '#CBD5E1';
    ctx.lineWidth = 1;
    ctx.stroke();

    ctx.beginPath();
    ctx.moveTo(bx, by - 4);
    ctx.lineTo(bx, by);
    ctx.lineTo(bx + barPx, by);
    ctx.lineTo(bx + barPx, by - 4);
    ctx.strokeStyle = '#334155';
    ctx.lineWidth = 1.6;
    ctx.stroke();

    ctx.fillStyle = '#334155';
    ctx.font = '600 10px -apple-system, Roboto, Arial, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'bottom';
    ctx.fillText(`${niceM} м`, bx + barPx * 0.5, by - 3);
    ctx.restore();
  }

  function drawHatchOverlay(drawPathFn, color, angle = -Math.PI / 4, step = 11) {
    ctx.save();
    drawPathFn();
    ctx.clip();
    ctx.strokeStyle = color;
    ctx.lineWidth = 2;
    const diag = Math.hypot(viewW, viewH);
    ctx.translate(viewW * 0.5, viewH * 0.5);
    ctx.rotate(angle);
    ctx.beginPath();
    for (let x = -diag; x <= diag; x += step) {
      ctx.moveTo(x, -diag);
      ctx.lineTo(x, diag);
    }
    ctx.stroke();
    ctx.restore();
  }

  function drawPillLabel(sx, sy, text, bgColor, textColor, borderColor = null) {
    ctx.save();
    ctx.font = '600 11.5px Roboto, -apple-system, Arial, sans-serif';
    const padX = 8;
    const h = 22;
    const w = Math.min(220, ctx.measureText(text).width + padX * 2);
    const x = sx - w * 0.5;
    const y = sy - h * 0.5;
    ctx.beginPath();
    ctx.roundRect(x, y, w, h, 7);
    ctx.fillStyle = bgColor;
    ctx.fill();
    if (borderColor) {
      ctx.strokeStyle = borderColor;
      ctx.lineWidth = 1;
      ctx.stroke();
    }
    ctx.fillStyle = textColor;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    let display = text;
    if (ctx.measureText(display).width > w - padX * 2) {
      while (display.length > 3 && ctx.measureText(display + '…').width > w - padX * 2) {
        display = display.slice(0, -1);
      }
      display += '…';
    }
    ctx.fillText(display, sx, sy + 0.5);
    ctx.restore();
  }

  function drawPolygonCanvas(polyLocal) {
    ctx.beginPath();
    polyLocal.forEach((pt, idx) => {
      const [sx, sy] = localToCanvas(pt[0], pt[1]);
      if (idx === 0) ctx.moveTo(sx, sy);
      else ctx.lineTo(sx, sy);
    });
    ctx.closePath();
  }

  function draw() {
    if (!ctx || !canvas) return;
    const dpr = canvas.width / Math.max(1, viewW);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const vectorMode = useVector();

    // Layer 1: Clean #F4F7F8 mv/navigator background (or fallback #F7F9FC grid when offline)
    ctx.fillStyle = vectorMode ? '#F4F7F8' : '#F7F9FC';
    ctx.fillRect(0, 0, viewW, viewH);

    if (!vectorMode && !imageReady) {
      ctx.fillStyle = '#DCE3EE';
      const step = 28;
      for (let gx = (cam.tx % step + step) % step; gx < viewW; gx += step) {
        for (let gy = (cam.ty % step + step) % step; gy < viewH; gy += step) {
          ctx.fillRect(gx, gy, 1.5, 1.5);
        }
      }
    }

    // Layers 2–6: Vector floor2.bin (exact 1:1 mv/navigator) OR graceful fallback PNG
    if (vectorMode) {
      drawVectorGeometry();
    } else if (imageReady && image) {
      ctx.save();
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(image, cam.tx, cam.ty, image.naturalWidth * cam.zoom, image.naturalHeight * cam.zoom);
      ctx.restore();
    } else if (imageError && vectorFailed) {
      drawPillLabel(viewW * 0.5, viewH * 0.5, 'Схема недоступна — работают метрические координаты', '#FFFFFF', '#4E5B6B', '#E6E9F0');
    }

    const closures = state?.closures || [];
    const pois = state?.merged_places || [];
    const zones = state?.masked_zones || [];

    // Dynamic Admin Masked Zones (#DAEEEC fill + subtle dashed #0F9D8A border in Admin)
    if (layers.zones) {
      zones.forEach(z => {
        const isSel = mode === 'zones' && z.id === selectedZoneId;
        const isHov = (mode === 'zones' || mode === 'view') && z.id === hoverZoneId;
        const poly = (isSel && !isViewer() && zoneDraftPoly.length >= 3)
          ? zoneDraftPoly
          : (Array.isArray(z.polygon) ? z.polygon : []);
        if (poly.length < 3) return;
        ctx.save();
        drawPolygonCanvas(poly);
        ctx.fillStyle = z.active ? 'rgba(218, 238, 236, 0.92)' : 'rgba(143, 157, 173, 0.24)';
        ctx.fill();
        ctx.setLineDash([7, 5]);
        ctx.lineWidth = isSel ? 2.6 : isHov ? 2.4 : 1.7;
        ctx.strokeStyle = isSel ? '#356AFF' : isHov ? '#356AFF' : z.active ? '#0F9D8A' : '#8F9DAD';
        ctx.stroke();
        ctx.setLineDash([]);
        if (isSel && isViewer()) {
          poly.forEach(pt => {
            const [vx, vy] = localToCanvas(pt[0], pt[1]);
            ctx.beginPath();
            ctx.arc(vx, vy, 4.5, 0, Math.PI * 2);
            ctx.fillStyle = '#FFFFFF';
            ctx.fill();
            ctx.strokeStyle = '#356AFF';
            ctx.lineWidth = 2;
            ctx.stroke();
          });
        }
        ctx.restore();
        const [clx, cly] = polygonCentroid(poly);
        const [cx, cy] = localToCanvas(clx, cly);
        const lbl = z.active ? z.label : z.label + ' (выкл.)';
        drawPillLabel(
          cx,
          cy,
          lbl,
          isHov ? '#252650' : 'rgba(255, 255, 255, 0.94)',
          isHov ? '#FFFFFF' : (z.active ? '#0B7A6B' : '#8F9DAD'),
          isHov ? null : (z.active ? '#9ED6CE' : '#D4DAE5')
        );
      });
    }

    // Layer 7: Crisp non-overlapping text labels directly from meta.floors[0].labels (vector mode)
    if (vectorMode) {
      drawVectorLabels(zones);
    }

    // Dynamic Admin Closures (translucent #EF4444 circle/polygon + crisp dashed border + label)
    if (layers.closures) {
      closures.forEach(c => {
        const isSel = mode === 'closures' && c.id === selectedClosureId;
        const isHov = (mode === 'closures' || mode === 'view') && c.id === hoverClosureId;
        const active = Boolean(c.active);
        const strokeMain = active ? '#EF4444' : '#8F9DAD';
        const fillCol = active ? 'rgba(239, 68, 68, 0.22)' : 'rgba(143, 157, 173, 0.22)';
        const hatchCol = active ? 'rgba(239, 68, 68, 0.24)' : 'rgba(143, 157, 173, 0.18)';

        const isLiveCircleEdit = isSel && closureKind === 'circle' && !isViewer() && Array.isArray(closureDraftCenter);
        const effX = isLiveCircleEdit ? closureDraftCenter[0] : c.x;
        const effY = isLiveCircleEdit ? closureDraftCenter[1] : c.y;
        const effR = isLiveCircleEdit && isFiniteNum(closureDraftRadius) ? Number(closureDraftRadius) : (Number(c.radius_m) || 4);

        if (c.kind === 'circle' && isFiniteNum(effX) && isFiniteNum(effY)) {
          const [sx, sy] = localToCanvas(effX, effY);
          const rPx = Math.max(10, metresToCanvasPx(effR));
          const pathFn = () => {
            ctx.beginPath();
            ctx.arc(sx, sy, rPx, 0, Math.PI * 2);
          };
          ctx.save();
          pathFn();
          ctx.fillStyle = fillCol;
          ctx.fill();
          ctx.restore();

          drawHatchOverlay(pathFn, hatchCol);

          ctx.save();
          pathFn();
          ctx.lineWidth = isSel ? 3.2 : isHov ? 2.8 : 2.2;
          ctx.strokeStyle = strokeMain;
          ctx.stroke();
          ctx.setLineDash([6, 5]);
          ctx.lineWidth = 1.6;
          ctx.strokeStyle = '#FFFFFF';
          ctx.stroke();
          ctx.setLineDash([]);
          if (isSel || isHov) {
            ctx.beginPath();
            ctx.arc(sx, sy, rPx + 4, 0, Math.PI * 2);
            ctx.strokeStyle = isSel ? '#252650' : '#356AFF';
            ctx.lineWidth = 1.8;
            ctx.stroke();
          }
          // Center stop badge (draggable when selected & non-viewer)
          const centerHot = isLiveCircleEdit && (pointerAction?.type === 'drag-closure-center' || hoverHandle?.type === 'closure-center');
          if (centerHot) {
            ctx.beginPath();
            ctx.arc(sx, sy, 13, 0, Math.PI * 2);
            ctx.fillStyle = 'rgba(53, 106, 255, 0.22)';
            ctx.fill();
          }
          ctx.beginPath();
          ctx.arc(sx, sy, centerHot ? 10 : 9, 0, Math.PI * 2);
          ctx.fillStyle = strokeMain;
          ctx.fill();
          ctx.strokeStyle = centerHot ? '#356AFF' : '#FFFFFF';
          ctx.lineWidth = centerHot ? 2.4 : 1.8;
          ctx.stroke();
          ctx.fillStyle = '#FFFFFF';
          ctx.fillRect(sx - 4.5, sy - 1.4, 9, 2.8);

          // Direct radius resize handle on right perimeter (sx + rPx, sy)
          if (isLiveCircleEdit) {
            const rimX = sx + rPx;
            const rimY = sy;
            const rimHot = pointerAction?.type === 'resize-closure-radius' || hoverHandle?.type === 'closure-radius';
            ctx.beginPath();
            ctx.setLineDash([3, 3]);
            ctx.moveTo(sx + 10, sy);
            ctx.lineTo(rimX - 7, rimY);
            ctx.strokeStyle = 'rgba(53, 106, 255, 0.65)';
            ctx.lineWidth = 1.4;
            ctx.stroke();
            ctx.setLineDash([]);
            if (rimHot) {
              ctx.beginPath();
              ctx.arc(rimX, rimY, 10.5, 0, Math.PI * 2);
              ctx.fillStyle = 'rgba(53, 106, 255, 0.22)';
              ctx.fill();
            }
            ctx.beginPath();
            ctx.arc(rimX, rimY, rimHot ? 7.5 : 6.5, 0, Math.PI * 2);
            ctx.fillStyle = '#FFFFFF';
            ctx.fill();
            ctx.strokeStyle = '#356AFF';
            ctx.lineWidth = 2.2;
            ctx.stroke();
            ctx.fillStyle = '#356AFF';
            ctx.font = '700 9px -apple-system, Roboto, Arial, sans-serif';
            ctx.textAlign = 'center';
            ctx.textBaseline = 'middle';
            ctx.fillText('↔', rimX, rimY + 0.5);
          }
          ctx.restore();

          const tag = c.title + ' · ' + effR.toFixed(1) + ' м';
          drawPillLabel(
            sx,
            sy - rPx - 14,
            tag,
            isHov ? '#252650' : (active ? 'rgba(255,255,255,0.96)' : 'rgba(244,245,247,0.94)'),
            isHov ? '#FFFFFF' : (active ? '#B91C1C' : '#64748B'),
            isHov ? null : (active ? '#FCA5A5' : '#D4DAE5')
          );
        } else if (c.kind === 'polygon' && Array.isArray(c.polygon) && c.polygon.length >= 3) {
          const poly = (isSel && closureKind === 'polygon' && !isViewer() && closureDraftPoly.length >= 3)
            ? closureDraftPoly
            : c.polygon;
          const pathFn = () => drawPolygonCanvas(poly);
          ctx.save();
          pathFn();
          ctx.fillStyle = fillCol;
          ctx.fill();
          ctx.restore();

          drawHatchOverlay(pathFn, hatchCol);

          ctx.save();
          pathFn();
          ctx.lineWidth = isSel ? 3.2 : isHov ? 2.8 : 2.2;
          ctx.strokeStyle = strokeMain;
          ctx.stroke();
          ctx.setLineDash([6, 5]);
          ctx.lineWidth = 1.6;
          ctx.strokeStyle = '#FFFFFF';
          ctx.stroke();
          ctx.setLineDash([]);
          if (isSel && isViewer()) {
            poly.forEach(pt => {
              const [vx, vy] = localToCanvas(pt[0], pt[1]);
              ctx.beginPath();
              ctx.arc(vx, vy, 4.5, 0, Math.PI * 2);
              ctx.fillStyle = '#FFFFFF';
              ctx.fill();
              ctx.strokeStyle = '#252650';
              ctx.lineWidth = 2;
              ctx.stroke();
            });
          }
          ctx.restore();

          const [clx, cly] = polygonCentroid(poly);
          const [cx, cy] = localToCanvas(clx, cly);
          drawPillLabel(
            cx,
            cy,
            c.title,
            isHov ? '#252650' : (active ? 'rgba(255,255,255,0.96)' : 'rgba(244,245,247,0.94)'),
            isHov ? '#FFFFFF' : (active ? '#B91C1C' : '#64748B'),
            isHov ? null : (active ? '#FCA5A5' : '#D4DAE5')
          );
        }
      });
    }

    // Dynamic Admin POIs & Booths — clean subtle pins / compact booth pills that NEVER hide room names!
    if (layers.pois) {
      const q = searchQuery.trim().toLocaleLowerCase('ru');
      const showBoothPills = vectorMode ? cam.zoom >= 3.8 : cam.zoom >= 0.55;
      let hoveredPoiObj = null;
      let selectedPoiObj = null;
      const searchMatches = [];

      pois.forEach(poi => {
        const isDragged = draggingPoi && draggingPoi.poi.id === poi.id;
        const [lx, ly] = isDragged ? [draggingPoi.x, draggingPoi.y] : poiLocalXY(poi);
        const [sx, sy] = localToCanvas(lx, ly);
        if (sx < -40 || sy < -40 || sx > viewW + 40 || sy > viewH + 40) return;

        const isSel = mode === 'pois' && poi.id === selectedPoiId;
        const isHov = (mode === 'pois' || mode === 'view') && poi.id === hoverPoiId;
        const matchesSearch = !q || [poi.name, poi.shortName, poi.short_name, poi.id, POI_CATEGORIES[poi.category]].filter(Boolean).join(' ').toLocaleLowerCase('ru').includes(q);
        const hiddenPoi = Boolean(poi.hidden);
        const color = poiPinColor(poi.category);
        const isActive = isSel || isDragged;

        ctx.save();
        ctx.globalAlpha = hiddenPoi ? 0.42 : matchesSearch ? 1.0 : 0.22;

        if (isActive || (q && matchesSearch)) {
          ctx.beginPath();
          ctx.arc(sx, sy, isActive ? 13 : 10, 0, Math.PI * 2);
          ctx.fillStyle = isActive ? 'rgba(53, 106, 255, 0.24)' : 'rgba(15, 157, 138, 0.20)';
          ctx.fill();
        }

        if (poi.category === 'booth' && (showBoothPills || isActive || isHov)) {
          // Crisp compact numbered booth pill (9..31) — never hides neighboring text
          const numTxt = poiBoothNumber(poi) || 'С';
          const pillW = Math.max(16, numTxt.length * 7 + 7);
          const pillH = isActive ? 17 : 14;
          ctx.beginPath();
          ctx.roundRect(sx - pillW * 0.5, sy - pillH * 0.5, pillW, pillH, 4);
          ctx.fillStyle = isActive ? '#356AFF' : '#FFFFFF';
          ctx.fill();
          if (hiddenPoi) {
            ctx.setLineDash([2.5, 2]);
            ctx.strokeStyle = '#64748B';
            ctx.lineWidth = 1.4;
          } else {
            ctx.strokeStyle = isActive ? '#252650' : isHov ? '#356AFF' : '#0F9D8A';
            ctx.lineWidth = isActive ? 2.0 : 1.4;
          }
          ctx.stroke();
          ctx.setLineDash([]);
          ctx.fillStyle = isActive ? '#FFFFFF' : '#1E293B';
          ctx.font = `700 ${isActive ? 10 : 9}px -apple-system, Roboto, Arial, sans-serif`;
          ctx.textAlign = 'center';
          ctx.textBaseline = 'middle';
          ctx.fillText(numTxt, sx, sy + 0.5);

          if (poi.overridden || poi.custom) {
            ctx.beginPath();
            ctx.arc(sx + pillW * 0.5, sy - pillH * 0.5, 3.0, 0, Math.PI * 2);
            ctx.fillStyle = '#F59E0B';
            ctx.fill();
            ctx.strokeStyle = '#FFFFFF';
            ctx.lineWidth = 1.1;
            ctx.stroke();
          }
        } else if ((poi.category === 'entrance' || poi.category === 'escalator') && !isActive) {
          // Compact mv/navigator escalator/entrance rounded square badge
          const hs = isHov ? 8 : 7;
          ctx.beginPath();
          ctx.roundRect(sx - hs, sy - hs, hs * 2, hs * 2, 4);
          ctx.fillStyle = '#0284C7';
          ctx.fill();
          ctx.strokeStyle = '#FFFFFF';
          ctx.lineWidth = 1.6;
          ctx.stroke();
          ctx.fillStyle = '#FFFFFF';
          ctx.font = '700 9.5px -apple-system, Roboto, Arial, sans-serif';
          ctx.textAlign = 'center';
          ctx.textBaseline = 'middle';
          ctx.fillText('⇅', sx, sy + 0.5);

          if (poi.overridden || poi.custom) {
            ctx.beginPath();
            ctx.arc(sx + hs, sy - hs, 3.0, 0, Math.PI * 2);
            ctx.fillStyle = '#F59E0B';
            ctx.fill();
            ctx.strokeStyle = '#FFFFFF';
            ctx.lineWidth = 1.1;
            ctx.stroke();
          }
        } else {
          // Clean subtle anchor dot (NO giant "З" circle covering room titles!)
          const radius = isActive ? 7.5 : isHov ? 6.0 : poi.category === 'booth' ? 3.5 : poi.category === 'hall' ? 4.5 : 4.0;
          ctx.beginPath();
          ctx.arc(sx, sy, radius, 0, Math.PI * 2);
          ctx.fillStyle = isActive ? '#356AFF' : color;
          ctx.fill();

          if (hiddenPoi) {
            ctx.setLineDash([2.5, 2]);
            ctx.strokeStyle = '#334155';
            ctx.lineWidth = 1.5;
          } else {
            ctx.strokeStyle = isActive ? '#252650' : '#FFFFFF';
            ctx.lineWidth = isActive ? 2.4 : 1.7;
          }
          ctx.stroke();
          ctx.setLineDash([]);

          if (isActive) {
            ctx.beginPath();
            ctx.arc(sx, sy, 2.5, 0, Math.PI * 2);
            ctx.fillStyle = '#FFFFFF';
            ctx.fill();
          }

          if (poi.overridden || poi.custom) {
            ctx.beginPath();
            ctx.arc(sx + radius * 0.85, sy - radius * 0.85, 2.8, 0, Math.PI * 2);
            ctx.fillStyle = '#F59E0B';
            ctx.fill();
            ctx.strokeStyle = '#FFFFFF';
            ctx.lineWidth = 1.1;
            ctx.stroke();
          }
        }
        ctx.restore();

        if (isHov) hoveredPoiObj = {poi, sx, sy, lx, ly};
        if (isActive) selectedPoiObj = {poi, sx, sy, lx, ly, isDragged};
        if (q && matchesSearch && !isActive && !isHov && searchMatches.length < 6) {
          searchMatches.push({poi, sx, sy});
        }
      });

      searchMatches.forEach(item => {
        drawPillLabel(item.sx, item.sy - 20, item.poi.shortName || item.poi.name, 'rgba(37, 38, 80, 0.90)', '#FFFFFF');
      });
      if (hoveredPoiObj && (!selectedPoiObj || selectedPoiObj.poi.id !== hoveredPoiObj.poi.id)) {
        const lbl = hoveredPoiObj.poi.shortName || hoveredPoiObj.poi.name;
        drawPillLabel(hoveredPoiObj.sx, hoveredPoiObj.sy - 22, lbl, '#252650', '#FFFFFF');
      }
      if (selectedPoiObj) {
        const lbl = selectedPoiObj.isDragged
          ? `${selectedPoiObj.poi.shortName || selectedPoiObj.poi.name} (${selectedPoiObj.lx.toFixed(1)}, ${selectedPoiObj.ly.toFixed(1)} м)`
          : (selectedPoiObj.poi.name + (selectedPoiObj.poi.hidden ? ' · скрыта' : ''));
        drawPillLabel(selectedPoiObj.sx, selectedPoiObj.sy - 24, lbl, '#252650', '#FFFFFF');
      }
    }

    // 5. Draft Overlays (in-progress creation)
    if (!isViewer()) {
      // 5a. Draft Circle Closure
      if (mode === 'closures' && closureKind === 'circle' && !selectedClosureId) {
        const target = closureDraftCenter || hoverLocal;
        if (target) {
          const isPlaced = Boolean(closureDraftCenter);
          const [sx, sy] = localToCanvas(target[0], target[1]);
          const rPx = Math.max(10, metresToCanvasPx(closureDraftRadius));
          ctx.save();
          ctx.beginPath();
          ctx.arc(sx, sy, rPx, 0, Math.PI * 2);
          ctx.fillStyle = isPlaced ? 'rgba(239, 68, 68, 0.25)' : 'rgba(239, 68, 68, 0.12)';
          ctx.fill();
          ctx.setLineDash([6, 4]);
          ctx.strokeStyle = '#EF4444';
          ctx.lineWidth = isPlaced ? 2.4 : 1.6;
          ctx.stroke();
          ctx.setLineDash([]);
          ctx.beginPath();
          ctx.arc(sx, sy, 4, 0, Math.PI * 2);
          ctx.fillStyle = '#EF4444';
          ctx.fill();
          ctx.restore();
          if (isPlaced) {
            drawPillLabel(sx, sy - rPx - 14, 'Новое перекрытие · R=' + closureDraftRadius.toFixed(1) + ' м', '#EF4444', '#FFFFFF');
          }
        }
      }

      // 5b. Draft / Editable Polygon Closure
      if (mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length > 0) {
        if (selectedClosureId && closurePolyClosed && layers.closures) {
          drawPolygonEditHandles(closureDraftPoly, 'closure');
        } else {
          drawDraftPolygon(closureDraftPoly, closurePolyClosed, '#EF4444', 'rgba(239, 68, 68, 0.22)');
          if (closurePolyClosed && closureDraftPoly.length >= 3) {
            drawPolygonEditHandles(closureDraftPoly, 'closure');
          }
        }
      }

      // 5c. Draft New POI
      if (mode === 'pois' && addingPoi) {
        const target = draftNewPoiPos || hoverLocal;
        if (target) {
          const [sx, sy] = localToCanvas(target[0], target[1]);
          ctx.save();
          ctx.beginPath();
          ctx.arc(sx, sy, 12, 0, Math.PI * 2);
          ctx.fillStyle = draftNewPoiPos ? '#356AFF' : 'rgba(53, 106, 255, 0.45)';
          ctx.fill();
          ctx.strokeStyle = '#FFFFFF';
          ctx.lineWidth = 2.5;
          ctx.stroke();
          ctx.fillStyle = '#FFFFFF';
          ctx.font = '700 13px Roboto, Arial, sans-serif';
          ctx.textAlign = 'center';
          ctx.textBaseline = 'middle';
          ctx.fillText('+', sx, sy + 0.5);
          ctx.restore();
          if (draftNewPoiPos) {
            drawPillLabel(sx, sy - 24, `Новая точка (${target[0].toFixed(1)}, ${target[1].toFixed(1)} м)`, '#356AFF', '#FFFFFF');
          }
        }
      }

      // 5d. Draft / Editable Masked Zone Polygon
      if (mode === 'zones' && zoneDraftPoly.length > 0) {
        if (selectedZoneId && zonePolyClosed && layers.zones) {
          drawPolygonEditHandles(zoneDraftPoly, 'zone');
        } else {
          drawDraftPolygon(zoneDraftPoly, zonePolyClosed, '#0F9D8A', 'rgba(218, 238, 236, 0.85)');
          if (zonePolyClosed && zoneDraftPoly.length >= 3) {
            drawPolygonEditHandles(zoneDraftPoly, 'zone');
          }
        }
      }
    }

    // Subtle North-up compass & metric scale bar in vector mode
    if (vectorMode) {
      drawVectorHud();
    }
  }

  function drawPolygonEditHandles(points, target) {
    if (!Array.isArray(points) || points.length < 3) return;
    ctx.save();
    // Subtle midpoint '+' insertion handles on each edge
    for (let i = 0; i < points.length; i++) {
      const a = points[i];
      const b = points[(i + 1) % points.length];
      const [ax, ay] = localToCanvas(a[0], a[1]);
      const [bx, by] = localToCanvas(b[0], b[1]);
      if (Math.hypot(bx - ax, by - ay) < 16) continue;
      const mx = (ax + bx) * 0.5;
      const my = (ay + by) * 0.5;
      const hot = hoverHandle?.type === 'poly-midpoint' && hoverHandle.target === target && hoverHandle.insertIndex === i + 1;
      ctx.beginPath();
      ctx.arc(mx, my, hot ? 5.5 : 4.5, 0, Math.PI * 2);
      ctx.fillStyle = hot ? '#BFDBFE' : '#DBEAFE';
      ctx.fill();
      ctx.strokeStyle = '#356AFF';
      ctx.lineWidth = hot ? 1.8 : 1.4;
      ctx.stroke();
      ctx.fillStyle = '#356AFF';
      ctx.font = '700 8.5px -apple-system, Roboto, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText('+', mx, my + 0.4);
    }
    // Crisp draggable vertex handles (6px white circle with #356AFF stroke)
    for (let i = 0; i < points.length; i++) {
      const [vx, vy] = localToCanvas(points[i][0], points[i][1]);
      const activeDrag = pointerAction?.type === 'drag-poly-vertex' && pointerAction.target === target && pointerAction.index === i;
      const hot = activeDrag || (hoverHandle?.type === 'poly-vertex' && hoverHandle.target === target && hoverHandle.index === i);
      if (hot) {
        ctx.beginPath();
        ctx.arc(vx, vy, 10, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(53, 106, 255, 0.22)';
        ctx.fill();
      }
      ctx.beginPath();
      ctx.arc(vx, vy, hot ? 7 : 6, 0, Math.PI * 2);
      ctx.fillStyle = '#FFFFFF';
      ctx.fill();
      ctx.strokeStyle = '#356AFF';
      ctx.lineWidth = hot ? 2.6 : 2.1;
      ctx.stroke();
    }
    ctx.restore();
  }

  function drawDraftPolygon(points, isClosed, strokeColor, fillColor) {
    ctx.save();
    ctx.beginPath();
    points.forEach((pt, idx) => {
      const [sx, sy] = localToCanvas(pt[0], pt[1]);
      if (idx === 0) ctx.moveTo(sx, sy);
      else ctx.lineTo(sx, sy);
    });
    if (isClosed && points.length >= 3) {
      ctx.closePath();
      ctx.fillStyle = fillColor;
      ctx.fill();
    } else if (hoverLocal) {
      const [hx, hy] = localToCanvas(hoverLocal[0], hoverLocal[1]);
      ctx.lineTo(hx, hy);
    }
    ctx.setLineDash([7, 5]);
    ctx.strokeStyle = strokeColor;
    ctx.lineWidth = 2.4;
    ctx.stroke();
    ctx.setLineDash([]);

    // Check snap-to-first-vertex indicator
    let snapFirst = false;
    if (!isClosed && points.length >= 3 && hoverCanvas) {
      const [fx, fy] = localToCanvas(points[0][0], points[0][1]);
      if (Math.hypot(hoverCanvas[0] - fx, hoverCanvas[1] - fy) <= 16) snapFirst = true;
    }

    points.forEach((pt, idx) => {
      const [vx, vy] = localToCanvas(pt[0], pt[1]);
      const isFirstSnap = idx === 0 && snapFirst;
      ctx.beginPath();
      ctx.arc(vx, vy, isFirstSnap ? 9 : 6, 0, Math.PI * 2);
      ctx.fillStyle = isFirstSnap ? '#0DC268' : '#FFFFFF';
      ctx.fill();
      ctx.strokeStyle = isFirstSnap ? '#FFFFFF' : strokeColor;
      ctx.lineWidth = 2;
      ctx.stroke();
      ctx.fillStyle = isFirstSnap ? '#FFFFFF' : '#252650';
      ctx.font = '700 9px Roboto, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText(String(idx + 1), vx, vy + 0.5);
    });
    ctx.restore();
  }

  /* ---- Hit-Testing ---- */

  function hitTestPoi(sx, sy) {
    if (!layers.pois) return null;
    const pois = state?.merged_places || [];
    let best = null;
    let bestD = 17;
    for (let i = pois.length - 1; i >= 0; i--) {
      const poi = pois[i];
      const [lx, ly] = poiLocalXY(poi);
      const [px, py] = localToCanvas(lx, ly);
      const d = Math.hypot(sx - px, sy - py);
      if (d <= bestD) {
        bestD = d;
        best = poi;
      }
    }
    return best;
  }

  function hitTestClosure(sx, sy) {
    if (!layers.closures) return null;
    const [lx, ly] = canvasToLocal(sx, sy);
    const closures = state?.closures || [];
    for (let i = closures.length - 1; i >= 0; i--) {
      const c = closures[i];
      if (c.kind === 'circle' && isFiniteNum(c.x) && isFiniteNum(c.y)) {
        const [cx, cy] = localToCanvas(c.x, c.y);
        const rPx = Math.max(14, metresToCanvasPx(c.radius_m || 4));
        if (Math.hypot(sx - cx, sy - cy) <= rPx + 4) return c;
      } else if (c.kind === 'polygon' && Array.isArray(c.polygon) && c.polygon.length >= 3) {
        if (pointInPolygon(lx, ly, c.polygon)) return c;
      }
    }
    return null;
  }

  function hitTestZone(sx, sy) {
    if (!layers.zones) return null;
    const [lx, ly] = canvasToLocal(sx, sy);
    const zones = state?.masked_zones || [];
    for (let i = zones.length - 1; i >= 0; i--) {
      const z = zones[i];
      if (Array.isArray(z.polygon) && z.polygon.length >= 3 && pointInPolygon(lx, ly, z.polygon)) {
        return z;
      }
    }
    return null;
  }

  function getEditableCircleClosure() {
    if (isViewer() || mode !== 'closures' || !selectedClosureId || closureKind !== 'circle') return null;
    const c = (state?.closures || []).find(item => item.id === selectedClosureId);
    const center = Array.isArray(closureDraftCenter)
      ? closureDraftCenter
      : (c && isFiniteNum(c.x) && isFiniteNum(c.y) ? [Number(c.x), Number(c.y)] : null);
    if (!center) return null;
    const radius = isFiniteNum(closureDraftRadius) ? Number(closureDraftRadius) : (Number(c?.radius_m) || 4.0);
    const [sx, sy] = localToCanvas(center[0], center[1]);
    const rPx = Math.max(10, metresToCanvasPx(radius));
    return {id: selectedClosureId, closure: c, center, radius, sx, sy, rPx, rimX: sx + rPx, rimY: sy};
  }

  function getEditablePolygon() {
    if (isViewer()) return null;
    if (mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length >= 3 && closurePolyClosed) {
      return {target: 'closure', poly: closureDraftPoly, savedId: selectedClosureId};
    }
    if (mode === 'zones' && zoneDraftPoly.length >= 3 && zonePolyClosed) {
      return {target: 'zone', poly: zoneDraftPoly, savedId: selectedZoneId};
    }
    return null;
  }

  function hitTestInteractiveHandle(sx, sy) {
    const circleInfo = getEditableCircleClosure();
    if (circleInfo) {
      if (Math.hypot(sx - circleInfo.rimX, sy - circleInfo.rimY) <= 12) {
        return {type: 'closure-radius', info: circleInfo};
      }
      if (Math.hypot(sx - circleInfo.sx, sy - circleInfo.sy) <= 14) {
        return {type: 'closure-center', info: circleInfo};
      }
    }
    const polyInfo = getEditablePolygon();
    if (polyInfo) {
      const {target, poly, savedId} = polyInfo;
      let bestV = -1;
      let bestVD = 11;
      for (let i = 0; i < poly.length; i++) {
        const [vx, vy] = localToCanvas(poly[i][0], poly[i][1]);
        const d = Math.hypot(sx - vx, sy - vy);
        if (d <= bestVD) {
          bestVD = d;
          bestV = i;
        }
      }
      if (bestV >= 0) {
        return {type: 'poly-vertex', target, poly, savedId, index: bestV};
      }
      let bestM = -1;
      let bestMD = 9;
      let bestLocal = null;
      for (let i = 0; i < poly.length; i++) {
        const a = poly[i];
        const b = poly[(i + 1) % poly.length];
        const [ax, ay] = localToCanvas(a[0], a[1]);
        const [bx, by] = localToCanvas(b[0], b[1]);
        if (Math.hypot(bx - ax, by - ay) < 16) continue;
        const mxL = (a[0] + b[0]) * 0.5;
        const myL = (a[1] + b[1]) * 0.5;
        const [mx, my] = localToCanvas(mxL, myL);
        const d = Math.hypot(sx - mx, sy - my);
        if (d <= bestMD) {
          bestMD = d;
          bestM = i + 1;
          bestLocal = [round2(mxL), round2(myL)];
        }
      }
      if (bestM >= 0) {
        return {type: 'poly-midpoint', target, poly, savedId, insertIndex: bestM, local: bestLocal};
      }
    }
    return null;
  }

  /* ---- UI Hint & Cursor Sync ---- */

  function syncCanvasHint() {
    const hint = $('map-canvas-hint');
    if (!hint) return;
    if (isViewer() || mode === 'view') {
      hint.hidden = true;
      return;
    }
    let text = '';
    if (mode === 'closures') {
      if (closureKind === 'polygon') {
        text = closurePolyClosed
          ? 'Перетаскивайте вершины, кликайте + на гранях или Alt+клик / ПКМ по вершине для удаления.'
          : 'Полигон перекрытия: клик — вершина · двойной клик или Enter — замкнуть · Ctrl+Z — шаг назад · Esc — сброс';
      } else {
        text = selectedClosureId
          ? 'Потяните центр для переноса или маркер ↔ на краю для изменения радиуса'
          : 'Клик по карте ставит круговое перекрытие (радиус регулируется слайдером справа)';
      }
    } else if (mode === 'pois') {
      text = addingPoi
        ? 'Режим добавления: кликните в любом месте схемы, чтобы поставить новую точку (Esc — отмена)'
        : 'Кликните на маркер для редактирования или перетащите его мышью прямо по схеме';
    } else if (mode === 'zones') {
      text = zonePolyClosed
        ? 'Перетаскивайте вершины, кликайте + на гранях или Alt+клик / ПКМ по вершине для удаления.'
        : 'Скрытая зона: кликайте вершины многоугольника · двойной клик или Enter — замкнуть · Ctrl+Z — шаг назад';
    }
    hint.textContent = text;
    hint.hidden = !text;
  }

  function syncCursor() {
    if (!canvas) return;
    canvas.classList.remove('is-grabbing', 'is-crosshair', 'is-pointer', 'is-move', 'is-ew-resize');
    if (pointerAction?.type === 'resize-closure-radius' || hoverHandle?.type === 'closure-radius') {
      canvas.classList.add('is-ew-resize');
      return;
    }
    if (pointerAction?.type === 'drag-closure-center' || pointerAction?.type === 'drag-poly-vertex' ||
        hoverHandle?.type === 'closure-center' || hoverHandle?.type === 'poly-vertex') {
      canvas.classList.add('is-move');
      return;
    }
    if (hoverHandle?.type === 'poly-midpoint') {
      canvas.classList.add('is-pointer');
      return;
    }
    if (pointerAction?.type === 'pan' || spacePanning) {
      canvas.classList.add('is-grabbing');
      return;
    }
    if (draggingPoi) {
      canvas.classList.add('is-grabbing');
      return;
    }
    if (mode === 'view' && (hoverPoiId || hoverClosureId || hoverZoneId)) {
      canvas.classList.add('is-pointer');
      return;
    }
    if (mode === 'pois' && hoverPoiId && !addingPoi) {
      canvas.classList.add('is-pointer');
      return;
    }
    if (mode === 'closures' && hoverClosureId && closureDraftPoly.length === 0) {
      canvas.classList.add('is-pointer');
      return;
    }
    if (mode === 'zones' && hoverZoneId && zoneDraftPoly.length === 0) {
      canvas.classList.add('is-pointer');
      return;
    }
    if (!isViewer() && mode !== 'view') {
      if ((mode === 'closures' && (!selectedClosureId || closureKind === 'polygon')) ||
          (mode === 'pois' && addingPoi) ||
          (mode === 'zones' && !selectedZoneId)) {
        canvas.classList.add('is-crosshair');
      }
    }
  }

  /* ---- Mode & Form Controllers ---- */

  function setLayersPopoverOpen(open) {
    const btn = $('map-layers-btn');
    const pop = $('map-layers-popover');
    if (!btn || !pop) return;
    const isOpen = Boolean(open);
    pop.hidden = !isOpen;
    btn.setAttribute('aria-expanded', String(isOpen));
    const dock = typeof pop.closest === 'function' ? pop.closest('.map-floating-dock') : null;
    if (dock) dock.classList.toggle('is-popover-open', isOpen);
    pop.classList.remove('is-align-left', 'is-align-right');
    if (isOpen && typeof btn.getBoundingClientRect === 'function' && typeof window !== 'undefined') {
      const btnRect = btn.getBoundingClientRect();
      if (btnRect && (btnRect.width > 0 || btnRect.right > 0)) {
        const shell = typeof pop.closest === 'function' ? pop.closest('.map-stage-canvas-shell') : null;
        const shellRect = shell && typeof shell.getBoundingClientRect === 'function' ? shell.getBoundingClientRect() : null;
        const popW = pop.offsetWidth || 232;
        const vw = window.innerWidth || 1280;
        const leftBound = Math.max(8, shellRect && shellRect.width > 0 ? shellRect.left + 8 : 8);
        const rightBound = Math.min(vw - 8, shellRect && shellRect.width > 0 ? shellRect.right - 8 : vw - 8);
        const rightOverflowLeft = Math.max(0, leftBound - (btnRect.right - popW));
        const leftOverflowRight = Math.max(0, (btnRect.left + popW) - rightBound);
        if (rightOverflowLeft > 0 && leftOverflowRight <= rightOverflowLeft) {
          pop.classList.add('is-align-left');
        } else if (leftOverflowRight > 0 && rightOverflowLeft === 0) {
          pop.classList.add('is-align-right');
        }
      }
    }
  }

  function setMode(nextMode) {
    mode = ['view', 'closures', 'pois', 'zones'].includes(nextMode) ? nextMode : 'view';
    addingPoi = false;
    draftNewPoiPos = null;
    hoverHandle = null;
    document.querySelectorAll('[data-map-mode]').forEach(btn => {
      const active = btn.dataset.mapMode === mode;
      btn.classList.toggle('selected', active);
      btn.setAttribute('aria-selected', String(active));
    });
    const drawer = $('map-inspector-drawer');
    const drawerTitle = $('map-drawer-title');
    if (drawer) drawer.hidden = mode === 'view';
    if (drawerTitle && DRAWER_TITLES[mode]) drawerTitle.textContent = DRAWER_TITLES[mode];
    if ($('map-panel-closures')) $('map-panel-closures').hidden = mode !== 'closures';
    if ($('map-panel-pois')) $('map-panel-pois').hidden = mode !== 'pois';
    if ($('map-panel-zones')) $('map-panel-zones').hidden = mode !== 'zones';
    syncPoiAddButton();
    syncCanvasHint();
    syncCursor();
    scheduleDraw();
  }

  function setClosureKind(nextKind) {
    closureKind = nextKind === 'polygon' ? 'polygon' : 'circle';
    document.querySelectorAll('[data-closure-kind]').forEach(btn => {
      btn.classList.toggle('selected', btn.dataset.closureKind === closureKind);
    });
    if ($('closure-circle-fields')) $('closure-circle-fields').hidden = closureKind !== 'circle';
    if ($('closure-polygon-fields')) $('closure-polygon-fields').hidden = closureKind !== 'polygon';
    if ($('closure-draw-guide')) {
      $('closure-draw-guide').textContent = closureKind === 'circle'
        ? 'Кликните по карте, чтобы выбрать центр перекрытия, затем настройте радиус и сохраните.'
        : 'Кликайте вершины барьера на схеме (минимум 3 точки). Двойной клик или кнопка ниже замкнут полигон.';
    }
    syncClosurePolyUI();
    syncCanvasHint();
    syncCursor();
    scheduleDraw();
  }

  function resetClosureForm() {
    selectedClosureId = null;
    closureDraftCenter = null;
    closureDraftRadius = 4.0;
    closureDraftPoly = [];
    closurePolyClosed = false;
    if ($('closure-form-heading')) $('closure-form-heading').textContent = 'Новое перекрытие';
    if ($('closure-title')) $('closure-title').value = '';
    if ($('closure-reason')) $('closure-reason').value = '';
    if ($('closure-radius')) $('closure-radius').value = '4.0';
    if ($('closure-radius-val')) $('closure-radius-val').textContent = '4.0 м';
    if ($('closure-x')) $('closure-x').value = '';
    if ($('closure-y')) $('closure-y').value = '';
    if ($('closure-active')) $('closure-active').checked = true;
    if ($('closure-delete')) $('closure-delete').hidden = true;
    if ($('closure-save')) $('closure-save').textContent = 'Сохранить перекрытие';
    if ($('closure-form-error')) $('closure-form-error').textContent = '';
    syncClosurePolyUI();
    renderClosureList();
    syncCanvasHint();
    scheduleDraw();
  }

  function editClosure(c) {
    if (mode !== 'closures') setMode('closures');
    selectedClosureId = c.id;
    setClosureKind(c.kind === 'polygon' ? 'polygon' : 'circle');
    if ($('closure-form-heading')) $('closure-form-heading').textContent = isViewer() ? 'Просмотр перекрытия' : 'Редактирование перекрытия';
    if ($('closure-title')) $('closure-title').value = c.title || '';
    if ($('closure-reason')) $('closure-reason').value = c.reason || '';
    if ($('closure-active')) $('closure-active').checked = Boolean(c.active);
    if ($('closure-form-error')) $('closure-form-error').textContent = '';
    if (c.kind === 'circle') {
      closureDraftCenter = isFiniteNum(c.x) && isFiniteNum(c.y) ? [Number(c.x), Number(c.y)] : null;
      closureDraftRadius = isFiniteNum(c.radius_m) ? Number(c.radius_m) : 4.0;
      if ($('closure-radius')) $('closure-radius').value = String(Math.max(0.5, Math.min(60, closureDraftRadius)));
      if ($('closure-radius-val')) $('closure-radius-val').textContent = closureDraftRadius.toFixed(1) + ' м';
      if ($('closure-x')) $('closure-x').value = closureDraftCenter ? String(round2(closureDraftCenter[0])) : '';
      if ($('closure-y')) $('closure-y').value = closureDraftCenter ? String(round2(closureDraftCenter[1])) : '';
      closureDraftPoly = [];
      closurePolyClosed = false;
    } else {
      closureDraftCenter = null;
      closureDraftPoly = Array.isArray(c.polygon) ? c.polygon.map(p => [Number(p[0]), Number(p[1])]) : [];
      closurePolyClosed = closureDraftPoly.length >= 3;
    }
    if ($('closure-delete')) $('closure-delete').hidden = isViewer();
    if ($('closure-save')) $('closure-save').textContent = 'Обновить перекрытие';
    syncClosurePolyUI();
    renderClosureList();
    syncCanvasHint();
    scheduleDraw();
  }

  function syncClosurePolyUI() {
    const cnt = closureDraftPoly.length;
    if ($('closure-poly-count')) {
      $('closure-poly-count').textContent = closurePolyClosed
        ? `Контур замкнут · вершин: ${cnt}`
        : `Вершин: ${cnt} (нужно минимум 3)`;
    }
    if ($('closure-poly-undo')) $('closure-poly-undo').disabled = isViewer() || cnt === 0;
    if ($('closure-poly-clear')) $('closure-poly-clear').disabled = isViewer() || cnt === 0;
    if ($('closure-poly-finish')) {
      $('closure-poly-finish').disabled = isViewer() || cnt < 3 || closurePolyClosed;
      $('closure-poly-finish').textContent = closurePolyClosed ? 'Полигон замкнут' : 'Замкнуть полигон';
    }
  }

  function syncPoiAddButton() {
    const btn = $('poi-add-btn');
    if (!btn) return;
    btn.hidden = isViewer();
    btn.textContent = addingPoi ? 'Отменить постановку' : '+ Добавить точку';
    btn.classList.toggle('primary', !addingPoi);
    btn.classList.toggle('quiet', addingPoi);
  }

  function selectPoi(poi) {
    if (poi && mode !== 'pois') setMode('pois');
    addingPoi = false;
    draftNewPoiPos = null;
    syncPoiAddButton();
    selectedPoiId = poi ? poi.id : null;
    const form = $('poi-form');
    if (!poi) {
      if (form) form.hidden = true;
      if ($('poi-form-heading')) $('poi-form-heading').textContent = 'Выберите точку на карте';
      renderPoiList();
      scheduleDraw();
      return;
    }
    const [lx, ly] = poiLocalXY(poi);
    if (form) form.hidden = false;
    if ($('poi-form-heading')) {
      $('poi-form-heading').textContent = isViewer()
        ? 'Карточка точки'
        : (poi.custom ? 'Пользовательская точка' : poi.overridden ? 'Изменённая точка' : 'Редактирование точки');
    }
    $('poi-name').value = poi.name || '';
    $('poi-short-name').value = poi.shortName || poi.short_name || '';
    const catSelect = $('poi-category');
    if ([...catSelect.options].some(o => o.value === poi.category)) catSelect.value = poi.category;
    else catSelect.value = 'service';
    const hallNum = poi.hallNumber ?? poi.hall_num ?? poi.boothNumber;
    $('poi-hall-num').value = (hallNum !== null && hallNum !== undefined && hallNum !== '') ? String(hallNum) : '';
    $('poi-partner-id').value = poi.partner_id || '';
    $('poi-description').value = poi.description || poi.subtitle || '';
    $('poi-x').value = String(round2(lx));
    $('poi-y').value = String(round2(ly));
    $('poi-hidden').checked = Boolean(poi.hidden);
    $('poi-form-error').textContent = '';
    $('poi-save').textContent = 'Сохранить точку';
    const canRevert = !isViewer() && Boolean(poi.override_id || poi.overridden || poi.custom);
    $('poi-revert').hidden = !canRevert;
    $('poi-revert').textContent = poi.custom ? 'Удалить точку' : 'Сбросить правку';
    syncPermissions();
    renderPoiList();
    syncCanvasHint();
    scheduleDraw();
  }

  function openNewPoiFormAt(lx, ly) {
    selectedPoiId = null;
    draftNewPoiPos = [round2(lx), round2(ly)];
    const form = $('poi-form');
    if (form) form.hidden = false;
    if ($('poi-form-heading')) $('poi-form-heading').textContent = 'Новая точка на карте';
    $('poi-name').value = '';
    $('poi-short-name').value = '';
    $('poi-category').value = 'service';
    $('poi-hall-num').value = '';
    $('poi-partner-id').value = '';
    $('poi-description').value = '';
    $('poi-x').value = String(draftNewPoiPos[0]);
    $('poi-y').value = String(draftNewPoiPos[1]);
    $('poi-hidden').checked = false;
    $('poi-form-error').textContent = '';
    $('poi-save').textContent = 'Создать точку';
    $('poi-revert').hidden = true;
    $('poi-name').focus();
    renderPoiList();
    scheduleDraw();
  }

  function resetZoneForm() {
    selectedZoneId = null;
    zoneDraftPoly = [];
    zonePolyClosed = false;
    if ($('zone-form-heading')) $('zone-form-heading').textContent = 'Новая скрытая зона';
    if ($('zone-label')) $('zone-label').value = '';
    if ($('zone-active')) $('zone-active').checked = true;
    if ($('zone-delete')) $('zone-delete').hidden = true;
    if ($('zone-save')) $('zone-save').textContent = 'Сохранить зону';
    if ($('zone-form-error')) $('zone-form-error').textContent = '';
    syncZonePolyUI();
    renderZoneList();
    syncCanvasHint();
    scheduleDraw();
  }

  function editZone(z) {
    if (mode !== 'zones') setMode('zones');
    selectedZoneId = z.id;
    zoneDraftPoly = Array.isArray(z.polygon) ? z.polygon.map(p => [Number(p[0]), Number(p[1])]) : [];
    zonePolyClosed = zoneDraftPoly.length >= 3;
    if ($('zone-form-heading')) $('zone-form-heading').textContent = isViewer() ? 'Просмотр скрытой зоны' : 'Редактирование скрытой зоны';
    if ($('zone-label')) $('zone-label').value = z.label || '';
    if ($('zone-active')) $('zone-active').checked = Boolean(z.active);
    if ($('zone-delete')) $('zone-delete').hidden = isViewer();
    if ($('zone-save')) $('zone-save').textContent = 'Обновить зону';
    if ($('zone-form-error')) $('zone-form-error').textContent = '';
    syncZonePolyUI();
    renderZoneList();
    syncCanvasHint();
    scheduleDraw();
  }

  function syncZonePolyUI() {
    const cnt = zoneDraftPoly.length;
    if ($('zone-poly-count')) {
      $('zone-poly-count').textContent = zonePolyClosed
        ? `Контур замкнут · вершин: ${cnt}`
        : `Вершин: ${cnt} (нужно минимум 3)`;
    }
    if ($('zone-poly-undo')) $('zone-poly-undo').disabled = isViewer() || cnt === 0;
    if ($('zone-poly-clear')) $('zone-poly-clear').disabled = isViewer() || cnt === 0;
    if ($('zone-poly-finish')) {
      $('zone-poly-finish').disabled = isViewer() || cnt < 3 || zonePolyClosed;
      $('zone-poly-finish').textContent = zonePolyClosed ? 'Контур замкнут' : 'Замкнуть контур';
    }
  }

  /* ---- Inspector List Renderers ---- */

  function renderClosureList() {
    const listEl = $('closure-list');
    if (!listEl) return;
    const q = searchQuery.trim().toLocaleLowerCase('ru');
    const items = (state?.closures || []).filter(c => {
      if (!q) return true;
      return [c.title, c.reason, c.kind].filter(Boolean).join(' ').toLocaleLowerCase('ru').includes(q);
    });
    if ($('closure-list-count')) $('closure-list-count').textContent = String(items.length);
    if (!items.length) {
      listEl.replaceChildren(el('p', q ? 'Перекрытия по запросу не найдены.' : 'Перекрытий пока нет — кликните по схеме, чтобы добавить.', 'map-empty-inline'));
      return;
    }
    const readonly = isViewer();
    listEl.replaceChildren(...items.map(c => {
      const row = el('div', undefined, 'map-item-row' + (c.id === selectedClosureId ? ' is-selected' : ''));
      const mainBtn = el('button', undefined, 'map-item-main');
      mainBtn.type = 'button';
      const dot = el('span', undefined, 'map-item-dot ' + (c.active ? 'is-active-closure' : 'is-inactive'));
      const copy = el('span', undefined, 'map-item-copy');
      copy.append(el('span', c.title, 'map-item-title'));
      const geomText = c.kind === 'circle'
        ? `Круг · R=${Number(c.radius_m || 4).toFixed(1)} м`
        : `Полигон · ${(c.polygon || []).length} верш.`;
      const metaText = [geomText, c.reason, c.active ? 'Активно' : 'Выкл.'].filter(Boolean).join(' · ');
      copy.append(el('span', metaText, 'map-item-meta'));
      mainBtn.append(dot, copy);
      mainBtn.onclick = () => {
        editClosure(c);
        if (c.kind === 'circle' && isFiniteNum(c.x) && isFiniteNum(c.y)) {
          focusLocal(c.x, c.y, 0.72);
        } else if (Array.isArray(c.polygon) && c.polygon.length) {
          const [cx, cy] = polygonCentroid(c.polygon);
          focusLocal(cx, cy, 0.72);
        }
      };

      row.append(mainBtn);
      if (!readonly) {
        const btns = el('div', undefined, 'map-item-btns');
        const toggleBtn = el('button', c.active ? 'Выкл.' : 'Вкл.', 'quiet');
        toggleBtn.type = 'button';
        toggleBtn.onclick = () => action(toggleBtn, async () => {
          await api('/admin/api/map/closures/' + pathId(c.id), 'PATCH', {active: !c.active});
          await reloadState();
          status('Перекрытие «' + c.title + '» ' + (!c.active ? 'активировано.' : 'отключено.'));
        });
        const delBtn = el('button', '×', 'quiet danger');
        delBtn.type = 'button';
        delBtn.title = 'Удалить перекрытие';
        delBtn.setAttribute('aria-label', 'Удалить перекрытие ' + c.title);
        delBtn.onclick = () => action(delBtn, async () => {
          if (!confirm('Удалить перекрытие «' + c.title + '»?')) return;
          await api('/admin/api/map/closures/' + pathId(c.id), 'DELETE');
          if (selectedClosureId === c.id) resetClosureForm();
          await reloadState();
          status('Перекрытие удалено.');
        });
        btns.append(toggleBtn, delBtn);
        row.append(btns);
      }
      return row;
    }));
  }

  function renderPoiList() {
    const listEl = $('poi-list');
    if (!listEl) return;
    const q = searchQuery.trim().toLocaleLowerCase('ru');
    const items = (state?.merged_places || []).filter(poi => {
      if (poiCategoryFilter === 'overridden' && !poi.overridden && !poi.custom) return false;
      else if (poiCategoryFilter === 'hidden' && !poi.hidden) return false;
      else if (poiCategoryFilter === 'service' && ['hall', 'booth'].includes(poi.category)) return false;
      else if (poiCategoryFilter && !['overridden', 'hidden', 'service'].includes(poiCategoryFilter) && poi.category !== poiCategoryFilter) return false;
      if (!q) return true;
      return [poi.name, poi.shortName, poi.short_name, poi.id, POI_CATEGORIES[poi.category], poi.description, poi.partner_id]
        .filter(Boolean).join(' ').toLocaleLowerCase('ru').includes(q);
    });
    if ($('poi-list-count')) $('poi-list-count').textContent = String(items.length);
    if (!items.length) {
      listEl.replaceChildren(el('p', 'Точки по выбранному фильтру не найдены.', 'map-empty-inline'));
      return;
    }
    listEl.replaceChildren(...items.map(poi => {
      const row = el('div', undefined, 'map-item-row' + (poi.id === selectedPoiId ? ' is-selected' : ''));
      const mainBtn = el('button', undefined, 'map-item-main');
      mainBtn.type = 'button';
      const dotCls = poi.hidden
        ? 'is-inactive'
        : poi.category === 'hall' ? 'is-poi-hall'
        : poi.category === 'booth' ? 'is-poi-booth'
        : poi.category === 'shelter' ? 'is-poi-shelter'
        : poi.category === 'wc' ? 'is-poi-wc'
        : 'is-poi-service';
      const dot = el('span', undefined, 'map-item-dot ' + dotCls);
      const copy = el('span', undefined, 'map-item-copy');
      copy.append(el('span', poi.name || poi.id, 'map-item-title'));
      const [lx, ly] = poiLocalXY(poi);
      const flags = [
        POI_CATEGORIES[poi.category] || poi.category,
        `${lx.toFixed(1)}, ${ly.toFixed(1)} м`,
        poi.custom ? 'Новая' : poi.overridden ? 'Изменена' : '',
        poi.hidden ? 'Скрыта' : ''
      ].filter(Boolean).join(' · ');
      copy.append(el('span', flags, 'map-item-meta'));
      mainBtn.append(dot, copy);
      mainBtn.onclick = () => {
        selectPoi(poi);
        focusLocal(lx, ly, 0.78);
      };
      row.append(mainBtn);
      return row;
    }));
  }

  function renderZoneList() {
    const listEl = $('zone-list');
    if (!listEl) return;
    const q = searchQuery.trim().toLocaleLowerCase('ru');
    const items = (state?.masked_zones || []).filter(z => {
      if (!q) return true;
      return String(z.label || '').toLocaleLowerCase('ru').includes(q);
    });
    if ($('zone-list-count')) $('zone-list-count').textContent = String(items.length);
    if (!items.length) {
      listEl.replaceChildren(el('p', q ? 'Скрытые зоны по запросу не найдены.' : 'Скрытых зон пока нет — нарисуйте полигон на схеме.', 'map-empty-inline'));
      return;
    }
    const readonly = isViewer();
    listEl.replaceChildren(...items.map(z => {
      const row = el('div', undefined, 'map-item-row' + (z.id === selectedZoneId ? ' is-selected' : ''));
      const mainBtn = el('button', undefined, 'map-item-main');
      mainBtn.type = 'button';
      const dot = el('span', undefined, 'map-item-dot ' + (z.active ? 'is-zone' : 'is-inactive'));
      const copy = el('span', undefined, 'map-item-copy');
      copy.append(el('span', z.label, 'map-item-title'));
      const metaText = `${(z.polygon || []).length} верш. · ${z.active ? 'Активна' : 'Отключена'}`;
      copy.append(el('span', metaText, 'map-item-meta'));
      mainBtn.append(dot, copy);
      mainBtn.onclick = () => {
        editZone(z);
        if (Array.isArray(z.polygon) && z.polygon.length) {
          const [cx, cy] = polygonCentroid(z.polygon);
          focusLocal(cx, cy, 0.72);
        }
      };
      row.append(mainBtn);
      if (!readonly) {
        const btns = el('div', undefined, 'map-item-btns');
        const toggleBtn = el('button', z.active ? 'Выкл.' : 'Вкл.', 'quiet');
        toggleBtn.type = 'button';
        toggleBtn.onclick = () => action(toggleBtn, async () => {
          await api('/admin/api/map/zones/' + pathId(z.id), 'PATCH', {active: !z.active});
          await reloadState();
          status('Скрытая зона «' + z.label + '» ' + (!z.active ? 'включена.' : 'отключена.'));
        });
        const delBtn = el('button', '×', 'quiet danger');
        delBtn.type = 'button';
        delBtn.title = 'Удалить скрытую зону';
        delBtn.setAttribute('aria-label', 'Удалить скрытую зону ' + z.label);
        delBtn.onclick = () => action(delBtn, async () => {
          if (!confirm('Удалить скрытую зону «' + z.label + '»?')) return;
          await api('/admin/api/map/zones/' + pathId(z.id), 'DELETE');
          if (selectedZoneId === z.id) resetZoneForm();
          await reloadState();
          status('Скрытая зона удалена.');
        });
        btns.append(toggleBtn, delBtn);
        row.append(btns);
      }
      return row;
    }));
  }

  function renderSummary() {
    if (!state) {
      renderSummaryChips([]);
      return;
    }
    const closures = state.closures || [];
    const activeClosures = closures.filter(c => c.active).length;
    const pois = state.merged_places || [];
    const overrides = (state.pois_override || []).length;
    const zones = state.masked_zones || [];
    const activeZones = zones.filter(z => z.active).length;
    const revShort = state.revision ? String(state.revision).slice(0, 8) : '—';
    renderSummaryChips([
      ['Активных перекрытий', activeClosures + ' / ' + closures.length],
      ['Точек (изменённых)', pois.length + ' (' + overrides + ')'],
      ['Скрытых зон', activeZones + ' / ' + zones.length],
      ['Ревизия карты', revShort]
    ]);
  }

  function syncPermissions() {
    const readonly = isViewer();
    if ($('map-readonly-banner')) $('map-readonly-banner').hidden = !readonly;
    if ($('map-reset-blueprint')) $('map-reset-blueprint').hidden = !isAdminRole();
    ['closure-form', 'poi-form', 'zone-form'].forEach(formId => {
      const form = $(formId);
      if (!form) return;
      form.querySelectorAll('input,textarea,select,button').forEach(ctrl => {
        if (ctrl.type === 'checkbox' || ctrl.tagName === 'SELECT' || ctrl.tagName === 'BUTTON' || ctrl.type === 'range') {
          ctrl.disabled = readonly;
        } else {
          ctrl.readOnly = readonly;
        }
      });
    });
    ['closure-new-btn', 'zone-new-btn'].forEach(id => {
      if ($(id)) $(id).hidden = readonly;
    });
    if (readonly) {
      ['closure-delete', 'zone-delete', 'poi-revert'].forEach(id => {
        if ($(id)) $(id).hidden = true;
      });
    }
    document.querySelectorAll('[data-closure-kind]').forEach(b => { b.disabled = readonly; });
    syncPoiAddButton();
    syncClosurePolyUI();
    syncZonePolyUI();
    syncCanvasHint();
  }

  /* ---- Quick Context Menu & Search Jump Dropdown ---- */

  function hideQuickMenu() {
    const menu = $('map-quick-menu');
    if (menu) menu.hidden = true;
    quickMenuLocal = null;
  }

  function openQuickMenu(sx, sy, lx, ly) {
    const menu = $('map-quick-menu');
    if (!menu || isViewer()) return;
    setLayersPopoverOpen(false);
    hideSearchResults();
    quickMenuLocal = [round2(lx), round2(ly)];
    menu.hidden = false;
    const menuW = menu.offsetWidth || 216;
    const menuH = menu.offsetHeight || 124;
    const left = Math.max(8, Math.min(Math.max(8, viewW - menuW - 8), Math.round(sx)));
    const top = Math.max(8, Math.min(Math.max(8, viewH - menuH - 8), Math.round(sy)));
    const qx = Math.max(0, Math.min(20, Math.round((left / Math.max(1, viewW)) * 20)));
    const qy = Math.max(0, Math.min(20, Math.round((top / Math.max(1, viewH)) * 20)));
    menu.setAttribute('data-qx', String(qx));
    menu.setAttribute('data-qy', String(qy));
  }

  function hideSearchResults() {
    const box = $('map-search-results');
    if (!box) return;
    box.hidden = true;
    box.replaceChildren();
  }

  function renderSearchDropdown() {
    const box = $('map-search-results');
    if (!box) return;
    const q = searchQuery.trim().toLocaleLowerCase('ru');
    if (!q || !state) {
      hideSearchResults();
      return;
    }
    const matches = [];
    for (const poi of (state.merged_places || [])) {
      const hay = [poi.name, poi.shortName, poi.short_name, poi.id, POI_CATEGORIES[poi.category], poi.description, poi.partner_id, poiBoothNumber(poi)]
        .filter(Boolean).join(' ').toLocaleLowerCase('ru');
      if (!hay.includes(q)) continue;
      const [lx, ly] = poiLocalXY(poi);
      const title = poi.name || poi.shortName || poi.id;
      const prefix = title.toLocaleLowerCase('ru').startsWith(q) ? 0 : 1;
      matches.push({kind: 'poi', obj: poi, title, meta: POI_CATEGORIES[poi.category] || 'Точка', lx, ly, rank: prefix});
    }
    for (const c of (state.closures || [])) {
      const hay = [c.title, c.reason, 'перекрытие'].filter(Boolean).join(' ').toLocaleLowerCase('ru');
      if (!hay.includes(q)) continue;
      let lx = 0;
      let ly = 0;
      if (c.kind === 'circle' && isFiniteNum(c.x) && isFiniteNum(c.y)) {
        lx = Number(c.x);
        ly = Number(c.y);
      } else if (Array.isArray(c.polygon) && c.polygon.length) {
        [lx, ly] = polygonCentroid(c.polygon);
      }
      const title = c.title || 'Перекрытие';
      const prefix = title.toLocaleLowerCase('ru').startsWith(q) ? 0 : 1;
      matches.push({kind: 'closure', obj: c, title, meta: 'Перекрытие', lx, ly, rank: prefix});
    }
    for (const z of (state.masked_zones || [])) {
      const hay = [z.label, 'скрытая зона'].filter(Boolean).join(' ').toLocaleLowerCase('ru');
      if (!hay.includes(q)) continue;
      const [lx, ly] = (Array.isArray(z.polygon) && z.polygon.length) ? polygonCentroid(z.polygon) : [0, 0];
      const title = z.label || 'Скрытая зона';
      const prefix = title.toLocaleLowerCase('ru').startsWith(q) ? 0 : 1;
      matches.push({kind: 'zone', obj: z, title, meta: 'Скрытая зона', lx, ly, rank: prefix});
    }
    matches.sort((a, b) => a.rank - b.rank || a.title.localeCompare(b.title, 'ru'));
    const top = matches.slice(0, 8);
    if (!top.length) {
      hideSearchResults();
      return;
    }
    box.replaceChildren(...top.map(item => {
      const btn = el('button', undefined, 'map-search-hit');
      btn.type = 'button';
      btn.setAttribute('role', 'option');
      btn.append(el('span', item.title), el('span', item.meta, 'map-search-hit-meta'));
      btn.addEventListener('click', () => {
        hideSearchResults();
        focusLocal(item.lx, item.ly, 0.85);
        if (item.kind === 'poi') selectPoi(item.obj);
        else if (item.kind === 'closure') editClosure(item.obj);
        else if (item.kind === 'zone') editZone(item.obj);
      });
      return btn;
    }));
    box.hidden = false;
  }

  /* ---- Pointer Events on Canvas ---- */

  function getCanvasCoords(event) {
    const rect = canvas.getBoundingClientRect();
    return [event.clientX - rect.left, event.clientY - rect.top];
  }

  function handleCanvasClick(sx, sy, isDoubleClick) {
    const [lxRaw, lyRaw] = canvasToLocal(sx, sy);
    const lx = round2(lxRaw);
    const ly = round2(lyRaw);

    if (mode === 'view') {
      const hitPoi = hitTestPoi(sx, sy);
      if (hitPoi) {
        selectPoi(hitPoi);
        return;
      }
      const hitCls = hitTestClosure(sx, sy);
      if (hitCls) {
        editClosure(hitCls);
        return;
      }
      const hitZn = hitTestZone(sx, sy);
      if (hitZn) {
        editZone(hitZn);
      }
      return;
    }

    if (mode === 'closures') {
      if (closureKind === 'polygon' && !isViewer()) {
        // If polygon is not yet started, check if clicking existing closure to edit it
        if (closureDraftPoly.length === 0) {
          const hit = hitTestClosure(sx, sy);
          if (hit) {
            editClosure(hit);
            return;
          }
        }
        if (closurePolyClosed) {
          // Starting a fresh polygon click when already closed -> start new
          const hit = hitTestClosure(sx, sy);
          if (hit) {
            editClosure(hit);
            return;
          }
          selectedClosureId = null;
          if ($('closure-form-heading')) $('closure-form-heading').textContent = 'Новое перекрытие';
          if ($('closure-delete')) $('closure-delete').hidden = true;
          if ($('closure-save')) $('closure-save').textContent = 'Сохранить перекрытие';
          if ($('closure-form-error')) $('closure-form-error').textContent = '';
          closureDraftPoly = [[lx, ly]];
          closurePolyClosed = false;
          syncClosurePolyUI();
          renderClosureList();
          syncCanvasHint();
          scheduleDraw();
          return;
        }
        if (closureDraftPoly.length >= 3) {
          const [fx, fy] = localToCanvas(closureDraftPoly[0][0], closureDraftPoly[0][1]);
          if (Math.hypot(sx - fx, sy - fy) <= 16) {
            closurePolyClosed = true;
            syncClosurePolyUI();
            syncCanvasHint();
            scheduleDraw();
            return;
          }
        }
        const prev = closureDraftPoly[closureDraftPoly.length - 1];
        if (!prev || Math.hypot(localToCanvas(prev[0], prev[1])[0] - sx, localToCanvas(prev[0], prev[1])[1] - sy) > 7) {
          closureDraftPoly.push([lx, ly]);
        }
        if (isDoubleClick && closureDraftPoly.length >= 3) {
          closurePolyClosed = true;
        }
        syncClosurePolyUI();
        syncCanvasHint();
        scheduleDraw();
        return;
      }

      // Circle closure mode or viewer inspection
      const hit = hitTestClosure(sx, sy);
      if (hit && (!closureDraftCenter || hit.id !== selectedClosureId)) {
        editClosure(hit);
        return;
      }
      if (isViewer()) return;
      closureDraftCenter = [lx, ly];
      if ($('closure-x')) $('closure-x').value = String(lx);
      if ($('closure-y')) $('closure-y').value = String(ly);
      if ($('closure-form-error')) $('closure-form-error').textContent = '';
      if (!selectedClosureId && $('closure-title') && !$('closure-title').value.trim()) {
        $('closure-title').focus();
      }
      scheduleDraw();
      return;
    }

    if (mode === 'pois') {
      if (addingPoi && !isViewer()) {
        openNewPoiFormAt(lx, ly);
        return;
      }
      const hit = hitTestPoi(sx, sy);
      if (hit) {
        selectPoi(hit);
      } else {
        selectPoi(null);
      }
      return;
    }

    if (mode === 'zones') {
      if (isViewer()) {
        const hit = hitTestZone(sx, sy);
        if (hit) editZone(hit);
        return;
      }
      if (zoneDraftPoly.length === 0) {
        const hit = hitTestZone(sx, sy);
        if (hit) {
          editZone(hit);
          return;
        }
      }
      if (zonePolyClosed) {
        const hit = hitTestZone(sx, sy);
        if (hit) {
          editZone(hit);
          return;
        }
        selectedZoneId = null;
        if ($('zone-form-heading')) $('zone-form-heading').textContent = 'Новая скрытая зона';
        if ($('zone-delete')) $('zone-delete').hidden = true;
        if ($('zone-save')) $('zone-save').textContent = 'Сохранить зону';
        zoneDraftPoly = [[lx, ly]];
        zonePolyClosed = false;
        syncZonePolyUI();
        renderZoneList();
        syncCanvasHint();
        scheduleDraw();
        return;
      }
      if (zoneDraftPoly.length >= 3) {
        const [fx, fy] = localToCanvas(zoneDraftPoly[0][0], zoneDraftPoly[0][1]);
        if (Math.hypot(sx - fx, sy - fy) <= 16) {
          zonePolyClosed = true;
          syncZonePolyUI();
          syncCanvasHint();
          scheduleDraw();
          return;
        }
      }
      const prev = zoneDraftPoly[zoneDraftPoly.length - 1];
      if (!prev || Math.hypot(localToCanvas(prev[0], prev[1])[0] - sx, localToCanvas(prev[0], prev[1])[1] - sy) > 7) {
        zoneDraftPoly.push([lx, ly]);
      }
      if (isDoubleClick && zoneDraftPoly.length >= 3) {
        zonePolyClosed = true;
      }
      syncZonePolyUI();
      syncCanvasHint();
      scheduleDraw();
    }
  }

  async function commitPoiDrag(poi, nextX, nextY) {
    const x = round2(nextX);
    const y = round2(nextY);
    try {
      await api('/admin/api/map/pois/' + pathId(poi.id), 'PATCH', {x, y});
      await reloadState();
      const updated = (state?.merged_places || []).find(p => p.id === poi.id);
      if (updated && (mode === 'pois' || selectedPoiId === poi.id)) selectPoi(updated);
      status(`Точка «${poi.name}» перемещена (${x.toFixed(1)}, ${y.toFixed(1)} м).`);
    } catch (error) {
      if (!error?.sessionExpired) status(error.message, true);
      scheduleDraw();
    }
  }

  async function commitClosureCircleUpdate(id, patch, toastMsg, rollbackFn) {
    try {
      await api('/admin/api/map/closures/' + pathId(id), 'PATCH', patch);
      await reloadState();
      const updated = (state?.closures || []).find(c => c.id === id);
      if (updated && selectedClosureId === id) editClosure(updated);
      status(toastMsg);
    } catch (error) {
      if (typeof rollbackFn === 'function') rollbackFn();
      if (!error?.sessionExpired) status(error.message, true);
      scheduleDraw();
    }
  }

  async function commitPolygonUpdate(target, id, poly, toastMsg, rollbackPoly = null) {
    const normalized = poly.map(p => [round2(p[0]), round2(p[1])]);
    const url = target === 'closure'
      ? '/admin/api/map/closures/' + pathId(id)
      : '/admin/api/map/zones/' + pathId(id);
    try {
      await api(url, 'PATCH', {polygon: normalized});
      await reloadState();
      if (target === 'closure') {
        const updated = (state?.closures || []).find(c => c.id === id);
        if (updated && selectedClosureId === id) editClosure(updated);
      } else {
        const updated = (state?.masked_zones || []).find(z => z.id === id);
        if (updated && selectedZoneId === id) editZone(updated);
      }
      status(toastMsg || (target === 'closure' ? 'Контур перекрытия обновлён.' : 'Контур скрытой зоны обновлён.'));
    } catch (error) {
      if (rollbackPoly) {
        if (target === 'closure') {
          closureDraftPoly = rollbackPoly.map(p => [p[0], p[1]]);
          closurePolyClosed = closureDraftPoly.length >= 3;
          syncClosurePolyUI();
        } else {
          zoneDraftPoly = rollbackPoly.map(p => [p[0], p[1]]);
          zonePolyClosed = zoneDraftPoly.length >= 3;
          syncZonePolyUI();
        }
      }
      if (!error?.sessionExpired) status(error.message, true);
      scheduleDraw();
    }
  }

  function removePolygonVertex(handle) {
    if (!handle || handle.type !== 'poly-vertex' || isViewer()) return false;
    if (handle.poly.length <= 3) {
      status('В полигоне должно остаться минимум 3 вершины.', true);
      return true;
    }
    const rollback = handle.poly.map(p => [p[0], p[1]]);
    handle.poly.splice(handle.index, 1);
    if (handle.target === 'closure') syncClosurePolyUI();
    else syncZonePolyUI();
    hoverHandle = null;
    syncCursor();
    scheduleDraw();
    if (handle.savedId) {
      commitPolygonUpdate(handle.target, handle.savedId, handle.poly, 'Вершина удалена.', rollback);
    } else {
      status('Вершина удалена.');
    }
    return true;
  }

  function bindCanvasEvents() {
    canvas.addEventListener('wheel', event => {
      event.preventDefault();
      hideQuickMenu();
      const [sx, sy] = getCanvasCoords(event);
      const factor = event.deltaY < 0 ? 1.15 : 1 / 1.15;
      zoomAt(factor, sx, sy);
    }, {passive: false});

    canvas.addEventListener('contextmenu', event => {
      event.preventDefault();
      if (isViewer()) return;
      const [sx, sy] = getCanvasCoords(event);
      const h = hitTestInteractiveHandle(sx, sy);
      if (h?.type === 'poly-vertex') {
        hideQuickMenu();
        removePolygonVertex(h);
        return;
      }
      const [lx, ly] = canvasToLocal(sx, sy);
      openQuickMenu(sx, sy, lx, ly);
    });

    canvas.addEventListener('pointerdown', event => {
      if (event.button !== 2) hideQuickMenu();
      canvas.setPointerCapture(event.pointerId);
      const [sx, sy] = getCanvasCoords(event);
      activePointers.set(event.pointerId, {x: sx, y: sy});

      if (activePointers.size === 2) {
        const pts = [...activePointers.values()];
        pinchState = {
          dist: Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y) || 1,
          midX: (pts[0].x + pts[1].x) * 0.5,
          midY: (pts[0].y + pts[1].y) * 0.5
        };
        pointerAction = null;
        draggingPoi = null;
        return;
      }

      const forcePan = event.button === 1 || event.button === 2 || spacePanning;
      if (!forcePan && !isViewer()) {
        const h = hitTestInteractiveHandle(sx, sy);
        if (h?.type === 'closure-radius') {
          pointerAction = {
            type: 'resize-closure-radius',
            startX: sx,
            startY: sy,
            moved: false,
            id: h.info.id,
            center: [...h.info.center],
            origRadius: h.info.radius
          };
          syncCursor();
          return;
        }
        if (h?.type === 'closure-center') {
          pointerAction = {
            type: 'drag-closure-center',
            startX: sx,
            startY: sy,
            moved: false,
            id: h.info.id,
            origCenter: [...h.info.center]
          };
          syncCursor();
          return;
        }
        if (h?.type === 'poly-vertex') {
          if (event.altKey) {
            removePolygonVertex(h);
            return;
          }
          pointerAction = {
            type: 'drag-poly-vertex',
            startX: sx,
            startY: sy,
            moved: false,
            inserted: false,
            target: h.target,
            savedId: h.savedId,
            index: h.index,
            origPoly: h.poly.map(p => [p[0], p[1]])
          };
          syncCursor();
          return;
        }
        if (h?.type === 'poly-midpoint') {
          const origPoly = h.poly.map(p => [p[0], p[1]]);
          h.poly.splice(h.insertIndex, 0, [...h.local]);
          if (h.target === 'closure') syncClosurePolyUI();
          else syncZonePolyUI();
          pointerAction = {
            type: 'drag-poly-vertex',
            startX: sx,
            startY: sy,
            moved: false,
            inserted: true,
            target: h.target,
            savedId: h.savedId,
            index: h.insertIndex,
            origPoly
          };
          syncCursor();
          scheduleDraw();
          return;
        }
      }
      if (!forcePan && (mode === 'pois' || mode === 'view') && !addingPoi && !isViewer()) {
        const hit = hitTestPoi(sx, sy);
        if (hit) {
          const [ox, oy] = poiLocalXY(hit);
          pointerAction = {type: 'drag-poi', startX: sx, startY: sy, moved: false, poi: hit, origLocalX: ox, origLocalY: oy};
          return;
        }
      }
      pointerAction = {type: 'pan', startX: sx, startY: sy, moved: false, origTx: cam.tx, origTy: cam.ty, button: event.button};
      syncCursor();
    });

    canvas.addEventListener('pointermove', event => {
      const [sx, sy] = getCanvasCoords(event);
      hoverCanvas = [sx, sy];
      hoverLocal = canvasToLocal(sx, sy);
      const coordsEl = $('map-coords-readout');
      if (coordsEl) {
        coordsEl.textContent = `X: ${hoverLocal[0].toFixed(1)} · Y: ${hoverLocal[1].toFixed(1)} м`;
      }

      if (activePointers.has(event.pointerId)) {
        activePointers.set(event.pointerId, {x: sx, y: sy});
      }

      if (activePointers.size === 2 && pinchState) {
        const pts = [...activePointers.values()];
        const dist = Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y) || 1;
        const midX = (pts[0].x + pts[1].x) * 0.5;
        const midY = (pts[0].y + pts[1].y) * 0.5;
        cam.tx += midX - pinchState.midX;
        cam.ty += midY - pinchState.midY;
        cam.userMoved = true;
        zoomAt(dist / pinchState.dist, midX, midY);
        pinchState = {dist, midX, midY};
        return;
      }

      if (pointerAction) {
        const dx = sx - pointerAction.startX;
        const dy = sy - pointerAction.startY;
        const moveThresh = pointerAction.inserted ? 2 : 5;
        if (!pointerAction.moved && Math.hypot(dx, dy) > moveThresh) {
          pointerAction.moved = true;
        }
        if (pointerAction.moved) {
          if (pointerAction.type === 'pan') {
            cam.tx = pointerAction.origTx + dx;
            cam.ty = pointerAction.origTy + dy;
            cam.userMoved = true;
            scheduleDraw();
          } else if (pointerAction.type === 'drag-poi') {
            draggingPoi = {poi: pointerAction.poi, x: round2(hoverLocal[0]), y: round2(hoverLocal[1])};
            if (selectedPoiId === pointerAction.poi.id) {
              if ($('poi-x')) $('poi-x').value = String(draggingPoi.x);
              if ($('poi-y')) $('poi-y').value = String(draggingPoi.y);
            }
            syncCursor();
            scheduleDraw();
          } else if (pointerAction.type === 'resize-closure-radius') {
            const distM = Math.hypot(hoverLocal[0] - pointerAction.center[0], hoverLocal[1] - pointerAction.center[1]);
            closureDraftRadius = Math.max(0.5, Math.min(60, Math.round(distM * 2) / 2));
            if ($('closure-radius')) $('closure-radius').value = String(closureDraftRadius);
            if ($('closure-radius-val')) $('closure-radius-val').textContent = closureDraftRadius.toFixed(1) + ' м';
            syncCursor();
            scheduleDraw();
          } else if (pointerAction.type === 'drag-closure-center') {
            closureDraftCenter = [round2(hoverLocal[0]), round2(hoverLocal[1])];
            if ($('closure-x')) $('closure-x').value = String(closureDraftCenter[0]);
            if ($('closure-y')) $('closure-y').value = String(closureDraftCenter[1]);
            syncCursor();
            scheduleDraw();
          } else if (pointerAction.type === 'drag-poly-vertex') {
            const poly = pointerAction.target === 'closure' ? closureDraftPoly : zoneDraftPoly;
            if (poly && poly[pointerAction.index]) {
              poly[pointerAction.index] = [round2(hoverLocal[0]), round2(hoverLocal[1])];
              syncCursor();
              scheduleDraw();
            }
          }
        }
        return;
      }

      // Hover hit-test
      const prevPoi = hoverPoiId;
      const prevCls = hoverClosureId;
      const prevZone = hoverZoneId;
      const prevHandleKey = hoverHandle ? `${hoverHandle.type}:${hoverHandle.target || ''}:${hoverHandle.index ?? hoverHandle.insertIndex ?? ''}` : '';
      hoverHandle = hitTestInteractiveHandle(sx, sy);
      const nextHandleKey = hoverHandle ? `${hoverHandle.type}:${hoverHandle.target || ''}:${hoverHandle.index ?? hoverHandle.insertIndex ?? ''}` : '';
      if (mode === 'view') {
        const hPoi = hitTestPoi(sx, sy);
        const hCls = hPoi ? null : hitTestClosure(sx, sy);
        const hZn = (hPoi || hCls) ? null : hitTestZone(sx, sy);
        hoverPoiId = hPoi?.id || null;
        hoverClosureId = hCls?.id || null;
        hoverZoneId = hZn?.id || null;
      } else {
        hoverPoiId = mode === 'pois' ? (hitTestPoi(sx, sy)?.id || null) : null;
        hoverClosureId = mode === 'closures' ? (hitTestClosure(sx, sy)?.id || null) : null;
        hoverZoneId = mode === 'zones' ? (hitTestZone(sx, sy)?.id || null) : null;
      }
      syncCursor();
      if (prevPoi !== hoverPoiId || prevCls !== hoverClosureId || prevZone !== hoverZoneId || prevHandleKey !== nextHandleKey ||
          (mode === 'closures' && (!selectedClosureId || closureDraftPoly.length > 0)) ||
          (mode === 'pois' && addingPoi) ||
          (mode === 'zones' && zoneDraftPoly.length > 0)) {
        scheduleDraw();
      }
    });

    const endPointer = event => {
      activePointers.delete(event.pointerId);
      if (activePointers.size < 2) pinchState = null;

      if (event.type === 'pointercancel') {
        const act = pointerAction;
        pointerAction = null;
        draggingPoi = null;
        if (act?.type === 'drag-poi' && selectedPoiId === act.poi?.id) {
          if ($('poi-x')) $('poi-x').value = String(round2(act.origLocalX));
          if ($('poi-y')) $('poi-y').value = String(round2(act.origLocalY));
        } else if (act?.type === 'resize-closure-radius') {
          closureDraftRadius = act.origRadius;
          if ($('closure-radius')) $('closure-radius').value = String(closureDraftRadius);
          if ($('closure-radius-val')) $('closure-radius-val').textContent = closureDraftRadius.toFixed(1) + ' м';
        } else if (act?.type === 'drag-closure-center') {
          closureDraftCenter = [...act.origCenter];
          if ($('closure-x')) $('closure-x').value = String(closureDraftCenter[0]);
          if ($('closure-y')) $('closure-y').value = String(closureDraftCenter[1]);
        } else if (act?.type === 'drag-poly-vertex') {
          if (act.target === 'closure') {
            closureDraftPoly = act.origPoly.map(p => [p[0], p[1]]);
            syncClosurePolyUI();
          } else {
            zoneDraftPoly = act.origPoly.map(p => [p[0], p[1]]);
            syncZonePolyUI();
          }
        }
        syncCursor();
        scheduleDraw();
        return;
      }

      if (!pointerAction) return;
      const act = pointerAction;
      pointerAction = null;

      if (act.type === 'drag-poi') {
        const dragged = draggingPoi;
        draggingPoi = null;
        if (act.moved && dragged) {
          commitPoiDrag(act.poi, dragged.x, dragged.y);
        } else {
          selectPoi(act.poi);
        }
        syncCursor();
        scheduleDraw();
        return;
      }

      if (act.type === 'resize-closure-radius') {
        if (act.moved && act.id) {
          const nextR = closureDraftRadius;
          commitClosureCircleUpdate(
            act.id,
            {radius_m: nextR},
            `Радиус перекрытия обновлён: ${nextR.toFixed(1)} м.`,
            () => {
              closureDraftRadius = act.origRadius;
              if ($('closure-radius')) $('closure-radius').value = String(closureDraftRadius);
              if ($('closure-radius-val')) $('closure-radius-val').textContent = closureDraftRadius.toFixed(1) + ' м';
            }
          );
        }
        syncCursor();
        scheduleDraw();
        return;
      }

      if (act.type === 'drag-closure-center') {
        if (act.moved && act.id && Array.isArray(closureDraftCenter)) {
          const nextCenter = [...closureDraftCenter];
          commitClosureCircleUpdate(
            act.id,
            {x: nextCenter[0], y: nextCenter[1]},
            `Центр перекрытия перенесён (${nextCenter[0].toFixed(1)}, ${nextCenter[1].toFixed(1)} м).`,
            () => {
              closureDraftCenter = [...act.origCenter];
              if ($('closure-x')) $('closure-x').value = String(closureDraftCenter[0]);
              if ($('closure-y')) $('closure-y').value = String(closureDraftCenter[1]);
            }
          );
        }
        syncCursor();
        scheduleDraw();
        return;
      }

      if (act.type === 'drag-poly-vertex') {
        if ((act.moved || act.inserted) && act.savedId) {
          const poly = act.target === 'closure' ? closureDraftPoly : zoneDraftPoly;
          commitPolygonUpdate(
            act.target,
            act.savedId,
            poly,
            act.inserted ? 'Вершина добавлена и контур обновлён.' : (act.target === 'closure' ? 'Контур перекрытия обновлён.' : 'Контур скрытой зоны обновлён.'),
            act.origPoly
          );
        }
        syncCursor();
        scheduleDraw();
        return;
      }

      if (!act.moved && act.button === 0 && !spacePanning) {
        const [sx, sy] = getCanvasCoords(event);
        const now = Date.now();
        const isDbl = Boolean(lastClickPos) && (now - lastClickStamp < 340) && Math.hypot(sx - lastClickPos[0], sy - lastClickPos[1]) < 14;
        lastClickStamp = now;
        lastClickPos = [sx, sy];
        handleCanvasClick(sx, sy, isDbl);
      }
      syncCursor();
    };

    canvas.addEventListener('pointerup', endPointer);
    canvas.addEventListener('pointercancel', endPointer);
    canvas.addEventListener('pointerleave', () => {
      hoverLocal = null;
      hoverCanvas = null;
      hoverPoiId = null;
      hoverClosureId = null;
      hoverZoneId = null;
      hoverHandle = null;
      syncCursor();
      scheduleDraw();
    });
  }

  /* ---- DOM Wiring ---- */

  function bindUiControls() {
    document.querySelectorAll('[data-map-mode]').forEach(btn => {
      btn.addEventListener('click', () => {
        const target = btn.dataset.mapMode || 'view';
        if (target !== 'view' && mode === target) {
          setMode('view');
        } else {
          setMode(target);
        }
      });
    });
    $('map-drawer-close')?.addEventListener('click', () => setMode('view'));
    $('map-layers-btn')?.addEventListener('click', event => {
      event.stopPropagation();
      const pop = $('map-layers-popover');
      if (!pop) return;
      setLayersPopoverOpen(pop.hidden);
    });
    document.addEventListener('pointerdown', event => {
      const pop = $('map-layers-popover');
      const btn = $('map-layers-btn');
      if (pop && !pop.hidden && !pop.contains(event.target) && !btn?.contains(event.target)) {
        setLayersPopoverOpen(false);
      }
      const qmenu = $('map-quick-menu');
      if (qmenu && !qmenu.hidden && !qmenu.contains(event.target)) {
        hideQuickMenu();
      }
      const sbox = $('map-search-results');
      const sinput = $('map-poi-search');
      if (sbox && !sbox.hidden && !sbox.contains(event.target) && !sinput?.contains(event.target)) {
        hideSearchResults();
      }
    });
    document.querySelectorAll('[data-quick-add]').forEach(btn => {
      btn.addEventListener('click', () => {
        if (isViewer() || !quickMenuLocal) {
          hideQuickMenu();
          return;
        }
        const pos = [...quickMenuLocal];
        const kindAdd = btn.dataset.quickAdd;
        hideQuickMenu();
        if (kindAdd === 'closure') {
          setMode('closures');
          setClosureKind('circle');
          resetClosureForm();
          closureDraftCenter = pos;
          if ($('closure-x')) $('closure-x').value = String(pos[0]);
          if ($('closure-y')) $('closure-y').value = String(pos[1]);
          if ($('closure-title')) $('closure-title').focus();
          scheduleDraw();
        } else if (kindAdd === 'poi') {
          setMode('pois');
          openNewPoiFormAt(pos[0], pos[1]);
        } else if (kindAdd === 'zone') {
          setMode('zones');
          resetZoneForm();
          zoneDraftPoly = [pos];
          zonePolyClosed = false;
          syncZonePolyUI();
          syncCanvasHint();
          scheduleDraw();
        }
      });
    });
    document.querySelectorAll('[data-closure-kind]').forEach(btn => {
      btn.addEventListener('click', () => {
        if (isViewer()) return;
        setClosureKind(btn.dataset.closureKind);
      });
    });
    document.querySelectorAll('[data-closure-preset]').forEach(btn => {
      btn.addEventListener('click', () => {
        if (isViewer()) return;
        if ($('closure-reason')) $('closure-reason').value = btn.dataset.closurePreset;
        if ($('closure-title') && !$('closure-title').value.trim()) {
          $('closure-title').value = btn.dataset.closurePreset;
        }
      });
    });
    document.querySelectorAll('[data-poi-filter]').forEach(btn => {
      btn.addEventListener('click', () => {
        poiCategoryFilter = btn.dataset.poiFilter;
        document.querySelectorAll('[data-poi-filter]').forEach(b => b.classList.toggle('selected', b === btn));
        renderPoiList();
      });
    });

    $('map-zoom-in')?.addEventListener('click', () => zoomAt(1.25));
    $('map-zoom-out')?.addEventListener('click', () => zoomAt(0.8));
    $('map-zoom-reset')?.addEventListener('click', () => fitView());
    $('map-refresh')?.addEventListener('click', () => {
      setLayersPopoverOpen(false);
      action($('map-refresh'), () => reloadState(true));
    });

    $('map-layer-closures')?.addEventListener('change', e => { layers.closures = e.target.checked; scheduleDraw(); });
    $('map-layer-pois')?.addEventListener('change', e => { layers.pois = e.target.checked; scheduleDraw(); });
    $('map-layer-zones')?.addEventListener('change', e => { layers.zones = e.target.checked; scheduleDraw(); });

    $('map-poi-search')?.addEventListener('input', e => {
      searchQuery = e.target.value || '';
      renderClosureList();
      renderPoiList();
      renderZoneList();
      renderSearchDropdown();
      scheduleDraw();
    });
    $('map-poi-search')?.addEventListener('focus', () => {
      if (searchQuery.trim()) renderSearchDropdown();
    });

    // Closure form controls
    $('closure-new-btn')?.addEventListener('click', () => resetClosureForm());
    $('closure-radius')?.addEventListener('input', e => {
      closureDraftRadius = Number(e.target.value) || 4.0;
      if ($('closure-radius-val')) $('closure-radius-val').textContent = closureDraftRadius.toFixed(1) + ' м';
      scheduleDraw();
    });
    const syncXYFromInputs = () => {
      const xv = parseFloat($('closure-x')?.value);
      const yv = parseFloat($('closure-y')?.value);
      if (Number.isFinite(xv) && Number.isFinite(yv)) {
        closureDraftCenter = [round2(xv), round2(yv)];
        scheduleDraw();
      }
    };
    $('closure-x')?.addEventListener('input', syncXYFromInputs);
    $('closure-y')?.addEventListener('input', syncXYFromInputs);

    $('closure-poly-undo')?.addEventListener('click', () => {
      if (isViewer()) return;
      closureDraftPoly.pop();
      if (closureDraftPoly.length < 3) closurePolyClosed = false;
      syncClosurePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });
    $('closure-poly-clear')?.addEventListener('click', () => {
      if (isViewer()) return;
      closureDraftPoly = [];
      closurePolyClosed = false;
      syncClosurePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });
    $('closure-poly-finish')?.addEventListener('click', () => {
      if (isViewer() || closureDraftPoly.length < 3) return;
      closurePolyClosed = true;
      syncClosurePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });

    $('closure-form')?.addEventListener('submit', async event => {
      event.preventDefault();
      if (isViewer()) return;
      const err = $('closure-form-error');
      const saveBtn = $('closure-save');
      err.textContent = '';
      const title = ($('closure-title').value || '').trim();
      const reason = ($('closure-reason').value || '').trim();
      const active = $('closure-active').checked;
      if (!title) {
        err.textContent = 'Укажите название перекрытия.';
        $('closure-title').focus();
        return;
      }
      let payload;
      if (closureKind === 'circle') {
        const xv = parseFloat($('closure-x').value);
        const yv = parseFloat($('closure-y').value);
        if (!Number.isFinite(xv) || !Number.isFinite(yv)) {
          err.textContent = 'Кликните на карте, чтобы задать центр перекрытия.';
          return;
        }
        payload = {
          title,
          reason,
          floor: 2,
          kind: 'circle',
          x: round2(xv),
          y: round2(yv),
          radius_m: isFiniteNum(closureDraftRadius) ? Number(closureDraftRadius) : (Number($('closure-radius').value) || 4.0),
          active
        };
      } else {
        if (closureDraftPoly.length < 3) {
          err.textContent = 'Поставьте минимум 3 вершины полигона на карте.';
          return;
        }
        payload = {
          title,
          reason,
          floor: 2,
          kind: 'polygon',
          polygon: closureDraftPoly.map(p => [round2(p[0]), round2(p[1])]),
          active
        };
      }
      saveBtn.disabled = true;
      try {
        if (selectedClosureId) {
          await api('/admin/api/map/closures/' + pathId(selectedClosureId), 'PATCH', payload);
          status('Перекрытие «' + title + '» обновлено.');
        } else {
          await api('/admin/api/map/closures', 'POST', payload);
          status('Перекрытие «' + title + '» добавлено на карту.');
        }
        resetClosureForm();
        await reloadState();
      } catch (error) {
        if (!error?.sessionExpired) err.textContent = error.message;
      } finally {
        saveBtn.disabled = isViewer();
      }
    });

    $('closure-delete')?.addEventListener('click', () => action($('closure-delete'), async () => {
      if (!selectedClosureId || isViewer()) return;
      if (!confirm('Удалить выбранное перекрытие?')) return;
      await api('/admin/api/map/closures/' + pathId(selectedClosureId), 'DELETE');
      resetClosureForm();
      await reloadState();
      status('Перекрытие удалено.');
    }));

    // POI form controls
    $('poi-add-btn')?.addEventListener('click', () => {
      if (isViewer()) return;
      addingPoi = !addingPoi;
      draftNewPoiPos = null;
      if (addingPoi) {
        selectedPoiId = null;
        if ($('poi-form')) $('poi-form').hidden = true;
        if ($('poi-form-heading')) $('poi-form-heading').textContent = 'Кликните по карте…';
      }
      syncPoiAddButton();
      syncCanvasHint();
      syncCursor();
      scheduleDraw();
    });

    $('poi-form')?.addEventListener('submit', async event => {
      event.preventDefault();
      if (isViewer()) return;
      const err = $('poi-form-error');
      const saveBtn = $('poi-save');
      err.textContent = '';
      const name = ($('poi-name').value || '').trim();
      const short_name = ($('poi-short-name').value || '').trim();
      const category = $('poi-category').value || 'service';
      const hallRaw = ($('poi-hall-num').value || '').trim();
      const hall_num = hallRaw === '' ? null : parseInt(hallRaw, 10);
      const partner_id = ($('poi-partner-id').value || '').trim();
      const description = ($('poi-description').value || '').trim();
      const x = parseFloat($('poi-x').value);
      const y = parseFloat($('poi-y').value);
      const hidden = $('poi-hidden').checked;
      if (!name) {
        err.textContent = 'Укажите название точки.';
        $('poi-name').focus();
        return;
      }
      if (!Number.isFinite(x) || !Number.isFinite(y)) {
        err.textContent = 'Укажите корректные метрические координаты X и Y.';
        return;
      }
      if (hallRaw !== '' && (!Number.isInteger(hall_num) || hall_num < 0 || hall_num > 9999)) {
        err.textContent = 'Номер зала/стенда должен быть целым числом от 0 до 9999.';
        return;
      }
      const payload = {
        name,
        short_name,
        category,
        hall_num,
        floor: 2,
        x: round2(x),
        y: round2(y),
        description,
        partner_id,
        hidden
      };
      saveBtn.disabled = true;
      try {
        let saved;
        if (selectedPoiId) {
          saved = await api('/admin/api/map/pois/' + pathId(selectedPoiId), 'PATCH', payload);
          status('Точка «' + name + '» сохранена.');
        } else {
          saved = await api('/admin/api/map/pois', 'POST', payload);
          addingPoi = false;
          draftNewPoiPos = null;
          syncPoiAddButton();
          status('Новая точка «' + name + '» добавлена на карту.');
        }
        await reloadState();
        const targetId = saved?.poi_id || selectedPoiId;
        const match = (state?.merged_places || []).find(p => p.id === targetId);
        selectPoi(match || null);
      } catch (error) {
        if (!error?.sessionExpired) err.textContent = error.message;
      } finally {
        saveBtn.disabled = isViewer();
      }
    });

    $('poi-revert')?.addEventListener('click', () => action($('poi-revert'), async () => {
      if (!selectedPoiId || isViewer()) return;
      const currentPoi = (state?.merged_places || []).find(p => p.id === selectedPoiId);
      if (!currentPoi) return;
      const msg = currentPoi.custom
        ? `Удалить пользовательскую точку «${currentPoi.name}»?`
        : `Сбросить правки точки «${currentPoi.name}» к базовой схеме?`;
      if (!confirm(msg)) return;
      await api('/admin/api/map/pois/' + pathId(currentPoi.override_id || currentPoi.id), 'DELETE');
      await reloadState();
      const restored = (state?.merged_places || []).find(p => p.id === currentPoi.id);
      selectPoi(restored || null);
      status(currentPoi.custom ? 'Пользовательская точка удалена.' : 'Точка возвращена к базовым параметрам.');
    }));

    // Masked zone controls
    $('zone-new-btn')?.addEventListener('click', () => resetZoneForm());
    $('zone-poly-undo')?.addEventListener('click', () => {
      if (isViewer()) return;
      zoneDraftPoly.pop();
      if (zoneDraftPoly.length < 3) zonePolyClosed = false;
      syncZonePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });
    $('zone-poly-clear')?.addEventListener('click', () => {
      if (isViewer()) return;
      zoneDraftPoly = [];
      zonePolyClosed = false;
      syncZonePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });
    $('zone-poly-finish')?.addEventListener('click', () => {
      if (isViewer() || zoneDraftPoly.length < 3) return;
      zonePolyClosed = true;
      syncZonePolyUI();
      syncCanvasHint();
      scheduleDraw();
    });

    $('zone-form')?.addEventListener('submit', async event => {
      event.preventDefault();
      if (isViewer()) return;
      const err = $('zone-form-error');
      const saveBtn = $('zone-save');
      err.textContent = '';
      const label = ($('zone-label').value || '').trim();
      const active = $('zone-active').checked;
      if (!label) {
        err.textContent = 'Укажите название скрытой зоны.';
        $('zone-label').focus();
        return;
      }
      if (zoneDraftPoly.length < 3) {
        err.textContent = 'Поставьте минимум 3 вершины многоугольника на карте.';
        return;
      }
      const payload = {
        label,
        floor: 2,
        polygon: zoneDraftPoly.map(p => [round2(p[0]), round2(p[1])]),
        active
      };
      saveBtn.disabled = true;
      try {
        if (selectedZoneId) {
          await api('/admin/api/map/zones/' + pathId(selectedZoneId), 'PATCH', payload);
          status('Скрытая зона «' + label + '» обновлена.');
        } else {
          await api('/admin/api/map/zones', 'POST', payload);
          status('Скрытая зона «' + label + '» добавлена.');
        }
        resetZoneForm();
        await reloadState();
      } catch (error) {
        if (!error?.sessionExpired) err.textContent = error.message;
      } finally {
        saveBtn.disabled = isViewer();
      }
    });

    $('zone-delete')?.addEventListener('click', () => action($('zone-delete'), async () => {
      if (!selectedZoneId || isViewer()) return;
      if (!confirm('Удалить выбранную скрытую зону?')) return;
      await api('/admin/api/map/zones/' + pathId(selectedZoneId), 'DELETE');
      resetZoneForm();
      await reloadState();
      status('Скрытая зона удалена.');
    }));

    // Admin-only full blueprint reset
    $('map-reset-blueprint')?.addEventListener('click', () => {
      setLayersPopoverOpen(false);
      action($('map-reset-blueprint'), async () => {
        if (!isAdminRole()) return;
        if (!confirm('Сбросить карту к базовой схеме? Все перекрытия, правки точек и скрытые зоны будут удалены безвозвратно.')) return;
        const res = await api('/admin/api/map/reset', 'POST');
        resetClosureForm();
        selectPoi(null);
        resetZoneForm();
        await reloadState();
        const clr = res?.cleared || {};
        status(`Карта сброшена к базовой схеме (удалено перекрытий: ${clr.closures || 0}, правок точек: ${clr.pois_override || 0}, скрытых зон: ${clr.masked_zones || 0}).`);
      });
    });

    // Keyboard shortcuts while Map tab is active
    document.addEventListener('keydown', event => {
      if (kind !== 'map') return;
      const tag = document.activeElement?.tagName;
      const typing = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
      if (event.code === 'Space' && !typing) {
        spacePanning = true;
        syncCursor();
        event.preventDefault();
        return;
      }
      if (event.key === 'Escape') {
        const qmenu = $('map-quick-menu');
        if (qmenu && !qmenu.hidden) {
          hideQuickMenu();
          return;
        }
        const sbox = $('map-search-results');
        if (sbox && !sbox.hidden) {
          hideSearchResults();
          return;
        }
        const pop = $('map-layers-popover');
        if (pop && !pop.hidden) {
          setLayersPopoverOpen(false);
          $('map-layers-btn')?.focus();
          return;
        }
        if (typing) return;
        if (!isViewer() && addingPoi) {
          addingPoi = false;
          draftNewPoiPos = null;
          syncPoiAddButton();
          syncCanvasHint();
          syncCursor();
          scheduleDraw();
        } else if (!isViewer() && mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length && !closurePolyClosed) {
          closureDraftPoly = [];
          closurePolyClosed = false;
          syncClosurePolyUI();
          syncCanvasHint();
          scheduleDraw();
        } else if (!isViewer() && mode === 'zones' && zoneDraftPoly.length && !zonePolyClosed) {
          zoneDraftPoly = [];
          zonePolyClosed = false;
          syncZonePolyUI();
          syncCanvasHint();
          scheduleDraw();
        } else if (mode !== 'view') {
          setMode('view');
        }
        return;
      }
      if (typing) return;
      if ((event.ctrlKey || event.metaKey) && !event.shiftKey && event.key.toLowerCase() === 'z' && !isViewer()) {
        if (mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length) {
          event.preventDefault();
          closureDraftPoly.pop();
          if (closureDraftPoly.length < 3) closurePolyClosed = false;
          syncClosurePolyUI();
          syncCanvasHint();
          scheduleDraw();
        } else if (mode === 'zones' && zoneDraftPoly.length) {
          event.preventDefault();
          zoneDraftPoly.pop();
          if (zoneDraftPoly.length < 3) zonePolyClosed = false;
          syncZonePolyUI();
          syncCanvasHint();
          scheduleDraw();
        }
        return;
      }
      if (!event.ctrlKey && !event.metaKey && !event.altKey) {
        if (event.key === '+' || event.key === '=') {
          event.preventDefault();
          zoomAt(1.25);
          return;
        }
        if (event.key === '-') {
          event.preventDefault();
          zoomAt(0.8);
          return;
        }
        if (event.key === '0') {
          event.preventDefault();
          fitView();
          return;
        }
      }
      if (event.key === 'Backspace' && !isViewer()) {
        if (mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length) {
          event.preventDefault();
          closureDraftPoly.pop();
          if (closureDraftPoly.length < 3) closurePolyClosed = false;
          syncClosurePolyUI();
          scheduleDraw();
        } else if (mode === 'zones' && zoneDraftPoly.length) {
          event.preventDefault();
          zoneDraftPoly.pop();
          if (zoneDraftPoly.length < 3) zonePolyClosed = false;
          syncZonePolyUI();
          scheduleDraw();
        }
      } else if (event.key === 'Enter' && !isViewer()) {
        if (mode === 'closures' && closureKind === 'polygon' && closureDraftPoly.length >= 3 && !closurePolyClosed) {
          closurePolyClosed = true;
          syncClosurePolyUI();
          syncCanvasHint();
          scheduleDraw();
        } else if (mode === 'zones' && zoneDraftPoly.length >= 3 && !zonePolyClosed) {
          zonePolyClosed = true;
          syncZonePolyUI();
          syncCanvasHint();
          scheduleDraw();
        }
      }
    });

    document.addEventListener('keyup', event => {
      if (event.code === 'Space') {
        spacePanning = false;
        syncCursor();
      }
    });
  }

  function init() {
    if (initialized) return;
    canvas = $('map-canvas');
    viewportEl = $('map-viewport');
    if (!canvas || !viewportEl) return;
    ctx = canvas.getContext('2d');
    initialized = true;
    bindCanvasEvents();
    bindUiControls();
    if (typeof ResizeObserver === 'function') {
      resizeObs = new ResizeObserver(() => resizeCanvas());
      resizeObs.observe(viewportEl);
    }
    window.addEventListener('resize', resizeCanvas);
  }

  async function fetchMapState() {
    return await api('/admin/api/map/state');
  }

  async function reloadState(announce = false) {
    if (vectorFailed) vectorFailed = false;
    const data = await fetchMapState();
    applyState(data);
    if (announce) status('Данные карты обновлены.');
    return data;
  }

  function applyState(data) {
    state = data;
    init();
    if ($('map-workspace')) $('map-workspace').hidden = false;
    if ($('records')) $('records').hidden = true;
    setMode(mode);
    ensureVectorLoaded();
    syncPermissions();
    renderSummary();
    renderClosureList();
    renderPoiList();
    renderZoneList();
    resizeCanvas();
    scheduleDraw();
  }

  function resetSession() {
    state = null;
    searchQuery = '';
    poiCategoryFilter = '';
    if ($('map-poi-search')) $('map-poi-search').value = '';
    resetClosureForm();
    selectPoi(null);
    resetZoneForm();
    setLayersPopoverOpen(false);
    hideQuickMenu();
    hideSearchResults();
    setMode('view');
    ['closure-delete', 'zone-delete', 'poi-revert', 'poi-form'].forEach(id => {
      if ($(id)) $(id).hidden = true;
    });
    addingPoi = false;
    draftNewPoiPos = null;
    draggingPoi = null;
    hoverHandle = null;
    cam.fitted = false;
    cam.userMoved = false;
  }

  return {init, fetchMapState, applyState, syncPermissions, resetSession, fitView};
})();

/* ==========================================================================
   Core Section Renderers & Loaders (Preserved 100%)
   ========================================================================== */

function classifyCoreGroup(section, item, groupBy) {
  if (section === 'sessions') {
    if (groupBy === 'date') {
      const day = String(item?.date || '').trim();
      return {key: day || '__none__', title: day ? formatRuDayHeading(day) : 'Без даты', order: day ? 0 : 1};
    }
    if (groupBy === 'room') {
      const room = String(item?.room || '').trim();
      return {key: room || '__none__', title: room || 'Зал не указан', order: room ? 0 : 1};
    }
    if (groupBy === 'track') {
      const track = sessionTrackLabel(item);
      return {key: track, title: track, order: track === 'Общая программа' ? 2 : track === 'Организационные слоты' ? 1 : 0};
    }
    if (groupBy === 'status') {
      const statusOrder = {PUBLISHED: 0, ADAPTED2027: 1, DRAFT: 2, ARCHIVE2026: 3};
      const key = String(item?.label || 'DRAFT');
      return {key, title: labels[key] || 'Не опубликовано', order: statusOrder[key] ?? 5};
    }
  }
  if (section === 'people') {
    if (groupBy === 'role_access') {
      if (item.role === 'organizer' || item.role === 'admin') {
        return {key: 'organizers', title: 'Организаторы', order: 0};
      }
      if (item.active) {
        return {key: 'attendee_active', title: 'Участники · Доступ открыт', order: 1};
      }
      return {key: 'attendee_inactive', title: 'Участники · Доступ закрыт', order: 2};
    }
    if (groupBy === 'company') {
      const company = String(item?.company || '').trim();
      return {key: company || '__none__', title: company || 'Без организации', order: company ? 0 : 1};
    }
    if (groupBy === 'directory') {
      if (item.in_directory) return {key: 'visible', title: 'В каталоге участников', order: 0};
      if (item.active) return {key: 'hidden', title: 'Скрыты до входа', order: 1};
      return {key: 'inactive', title: 'Доступ закрыт', order: 2};
    }
  }
  if (section === 'posts') {
    if (groupBy === 'chronology') {
      const day = postDayKey(item);
      return {key: day || '__none__', title: day ? formatRuDayHeading(day) : 'Без даты', order: day ? 0 : 1};
    }
    if (groupBy === 'status') {
      const statusOrder = {PUBLISHED: 0, DRAFT: 1, ARCHIVE2026: 2};
      const key = String(item?.label || 'DRAFT');
      return {key, title: labels[key] || 'Не опубликовано', order: statusOrder[key] ?? 5};
    }
    if (groupBy === 'rubric') {
      const rubric = postRubricLabel(item);
      return {key: rubric, title: rubric, order: rubric === 'Архив 2026' ? 2 : 0};
    }
  }
  if (section === 'partners') {
    if (groupBy === 'category') {
      const cat = partnerCategoryLabel(item);
      return {key: cat, title: cat, order: cat === 'Партнёры саммита' ? 1 : 0};
    }
    if (groupBy === 'booth') {
      const booth = partnerBoothLabel(item);
      return {key: booth, title: booth, order: booth === 'Без стенда' ? 1 : 0};
    }
    if (groupBy === 'status') {
      const statusOrder = {PUBLISHED: 0, DRAFT: 1, ARCHIVE2026: 2};
      const key = String(item?.label || 'DRAFT');
      return {key, title: labels[key] || 'Не опубликовано', order: statusOrder[key] ?? 5};
    }
  }
  return {key: 'all', title: 'Все записи', order: 0};
}

function positionParticipantMenu(more, menu) {
  if (!more || !menu) return;
  menu.classList.remove('is-align-right', 'is-align-left', 'is-align-center', 'is-open-up');
  if (!more.open || typeof window === 'undefined') return;
  const summary = more.querySelector?.('summary');
  if (!summary || typeof summary.getBoundingClientRect !== 'function') return;
  const rect = summary.getBoundingClientRect();
  if (!rect || (!rect.width && !rect.height && !rect.right && !rect.bottom)) return;
  const vw = window.innerWidth || 1280;
  const vh = window.innerHeight || 800;
  const menuW = menu.offsetWidth || 248;
  const menuH = menu.offsetHeight || 260;
  const pad = 12;
  const mid = (rect.left + rect.right) / 2;
  const overflow = {
    right: Math.max(0, pad - (rect.right - menuW)) + Math.max(0, rect.right - (vw - pad)),
    left: Math.max(0, pad - rect.left) + Math.max(0, (rect.left + menuW) - (vw - pad)),
    center: Math.max(0, pad - (mid - menuW / 2)) + Math.max(0, (mid + menuW / 2) - (vw - pad))
  };
  const isGrid = Boolean($('records')?.classList?.contains('view-grid'));
  const order = vw <= 1020 && !isGrid ? ['left', 'right', 'center'] : ['right', 'left', 'center'];
  let best = order[0];
  let bestOverflow = overflow[best];
  for (const cand of order) {
    if (overflow[cand] < bestOverflow) {
      best = cand;
      bestOverflow = overflow[cand];
    }
  }
  menu.classList.add('is-align-' + best);
  const topbarEl = $('topbar');
  const topbarBottom = topbarEl && typeof topbarEl.getBoundingClientRect === 'function' ? topbarEl.getBoundingClientRect().bottom : 0;
  const safeTop = topbarBottom > 0 && topbarBottom < vh * 0.5 ? Math.max(pad, topbarBottom + 8) : pad;
  const spaceBelow = vh - rect.bottom - pad;
  const spaceAbove = rect.top - safeTop;
  if (menuH > spaceBelow && spaceAbove > spaceBelow) {
    menu.classList.add('is-open-up');
  }
}

function buildCoreRecordCard(item) {
  const row = el('article', undefined, 'record');
  const text = el('div', undefined, 'record-body');
  const actions = el('div', undefined, 'actions');

  if (kind === 'recovery') {
    text.append(
      el('h2', item.surname || 'Заявка участника'),
      el('p', item.contact, 'contact'),
      el('p', dateText(item.created_at), 'meta'),
      el('span', item.status === 'pending' ? 'Ожидает помощи' : 'Заявка получена', 'badge')
    );
  } else if (feedback()) {
    text.append(el('h2', kind === 'questions' ? item.text : 'Оценка: ' + item.value + ' из 5'));
    text.append(el('p', [sessions.find(s => s.id === item.session_id)?.title || '', item.person_name, dateText(item.created_at || item.updated_at)].filter(Boolean).join(' · '), 'meta'));
    if (kind === 'questions') {
      text.append(el('span', labels[item.status] || 'Вопрос получен', 'badge'));
      text.append(questionForm(item));
    } else if (!isViewer()) {
      actions.append(button('Удалить оценку', async () => {
        if (!confirm('Удалить оценку? Участник сможет отправить новую.')) return;
        await api('/admin/api/ratings/' + pathId(item.session_id) + '/' + pathId(item.person_id), 'DELETE');
        await load();
      }, 'quiet danger'));
    }
  } else if (kind === 'people') {
    const head = el('div', undefined, 'participant-head');
    const headCopy = el('div', undefined, 'participant-head-copy');
    headCopy.append(el('h2', item.name || item.title || 'Участник'));
    const orgLine = [item.company, item.position].filter(Boolean).join(' · ');
    if (orgLine) headCopy.append(el('p', orgLine, 'meta'));
    head.append(createAvatarNode(item.avatar_url, item.name), headCopy);
    text.append(head);

    const badgeRow = el('div', undefined, 'badge-row');
    badgeRow.append(el('span', [labels[item.role] || 'Участник', item.active ? 'Доступ открыт' : 'Доступ закрыт'].join(' · '), 'badge ' + (item.active ? 'published' : '')));
    if (item.in_directory) {
      badgeRow.append(el('span', 'В каталоге', 'badge catalog-visible'));
    } else if (item.active) {
      const hiddenBadge = el('span', 'Скрыт до входа', 'badge catalog-hidden');
      hiddenBadge.title = 'Появится у участников после подтверждения email и профиля или ручной публикации';
      badgeRow.append(hiddenBadge);
    }
    text.append(badgeRow);

    if (item.recovery_email) text.append(el('p', item.recovery_email, 'contact'));
    const mailStates = {queued: 'Письмо в очереди', sending: 'Отправляется', sent: 'Принято почтовым сервером', failed: 'Ошибка отправки', unknown: 'Результат отправки неизвестен', cancelled: 'Отправка отменена'};
    if (item.mail_status) {
      text.append(el('p', (mailStates[item.mail_status.status] || item.mail_status.status) + (item.mail_status.last_error ? ' · ' + item.mail_status.last_error : ''), 'meta'));
    }
    const manageable = item.id !== 'admin' && (item.role !== 'organizer' || profile?.role === 'admin');
    if (isViewer()) {
      actions.append(button('Просмотреть', () => openEditor(item)));
    } else if (manageable) {
      actions.append(button('Изменить', () => openEditor(item)));
      const more = el('details', undefined, 'participant-actions');
      const summary = el('summary', 'Действия ⋮');
      const menu = el('div', undefined, 'participant-actions-menu');
      more.append(summary, menu);
      actions.append(more);
      menu.addEventListener('click', event => { if (typeof event.target.closest === 'function' && event.target.closest('button')) more.open = false; });
      more.addEventListener('toggle', () => {
        const rec = typeof more.closest === 'function' ? more.closest('.record') : null;
        if (more.open) {
          document.querySelectorAll('.participant-actions[open]').forEach(other => {
            if (other !== more) other.open = false;
          });
          document.querySelectorAll('.record.is-menu-open').forEach(otherRec => {
            if (otherRec !== rec) otherRec.classList.remove('is-menu-open');
          });
          if (rec) rec.classList.toggle('is-menu-open', more.open);
          positionParticipantMenu(more, menu);
        } else {
          menu.classList.remove('is-align-right', 'is-align-left', 'is-align-center', 'is-open-up');
          if (rec) rec.classList.toggle('is-menu-open', more.open);
          document.querySelectorAll('.record.is-menu-open').forEach(otherRec => {
            if (!otherRec.querySelector('.participant-actions[open]')) {
              otherRec.classList.remove('is-menu-open');
            }
          });
        }
      });
      if (item.active) {
        const nextPublish = !item.in_directory;
        menu.append(button(nextPublish ? 'Показать в каталоге' : 'Скрыть из каталога', async () => {
          await api(endpoint('people') + '/' + pathId(item.id), 'PATCH', {publish_in_directory: nextPublish});
          await load();
          status(nextPublish ? 'Участник опубликован в каталоге.' : 'Участник скрыт из каталога.');
        }));
      }
      if (item.code_available) {
        menu.append(button('Показать код', async () => {
          const ticket = generation;
          const result = await api(endpoint('people') + '/' + pathId(item.id) + '/code/view', 'POST', {});
          if (ticket === generation && csrf) oneTime(result.code);
        }));
      }
      if (item.recovery_email && item.active) {
        menu.append(button('Отправить код по email', async () => {
          let generatedCode = '';
          if (!item.code_available) {
            if (!confirm('Старый код восстановить нельзя. Создать новый и отправить участнику? Прежний код и сеансы перестанут работать.')) return;
            const result = await api(endpoint('people') + '/' + pathId(item.id) + '/code', 'POST', {});
            generatedCode = result.code || '';
            if (generatedCode && kind === 'people' && csrf) oneTime(generatedCode);
          } else if (!confirm((item.mail_status?.status === 'unknown' ? 'Результат предыдущей отправки неизвестен. Сначала проверьте получение письма. ' : '') + 'Отправить письмо с действующим кодом на ' + item.recovery_email + '?')) {
            return;
          }
          await api(endpoint('people') + '/' + pathId(item.id) + '/invitation', 'POST', {});
          if (kind === 'people' && csrf) {
            await load({keepSecret: Boolean(generatedCode)});
            if (kind === 'people' && csrf) {
              status('Письмо добавлено в очередь отправки.');
              if (generatedCode) oneTime(generatedCode);
            }
          }
        }));
      }
      menu.append(button('Новый код', async () => {
        if (!confirm('Создать новый код? Предыдущий код и все сеансы участника перестанут работать.')) return;
        const ticket = generation;
        const result = await api(endpoint('people') + '/' + pathId(item.id) + '/code', 'POST', {});
        if (ticket === generation && kind === 'people' && csrf) oneTime(result.code);
      }));
      menu.append(button(item.active ? 'Закрыть доступ' : 'Открыть доступ', async () => {
        if (!confirm(item.active ? 'Закрыть участнику доступ и завершить его сеансы?' : 'Открыть участнику доступ к событию?')) return;
        await api(endpoint('people') + '/' + pathId(item.id), 'PATCH', {active: !item.active});
        await load();
      }, item.active ? 'quiet danger' : 'quiet'));
      menu.append(button('Удалить', async () => {
        if (!confirm('Удалить участника «' + item.name + '» из списка? Код и доступ перестанут действовать.')) return;
        await api(endpoint('people') + '/' + pathId(item.id), 'DELETE');
        await load();
        status('Участник удалён.');
      }, 'quiet danger'));
    }
  } else {
    text.append(el('h2', item.title || item.name));
    const metaParts = kind === 'posts'
      ? [item.published_at ? dateText(item.published_at) : (item.date || dateText(item.created_at)), item.room].filter(Boolean)
      : [item.date, [item.start_time, item.end_time].filter(Boolean).join('–'), item.room].filter(Boolean);
    if (metaParts.length) text.append(el('p', metaParts.join(' · '), 'meta'));
    const badgeRow = el('div', undefined, 'badge-row');
    badgeRow.append(el('span', labels[item.label] || 'Не опубликовано', 'badge ' + (item.label === 'PUBLISHED' ? 'published' : '')));
    if (kind === 'sessions' && (item.track || item.track_id || item.kind === 'plenary')) {
      badgeRow.append(el('span', sessionTrackLabel(item), 'badge status-info'));
    }
    text.append(badgeRow);
    if (item.description) text.append(el('p', item.description, 'excerpt'));
    if (isViewer()) {
      actions.append(button('Просмотреть', () => openEditor(item)));
    } else {
      if (item.label !== 'ARCHIVE2026') actions.append(button('Изменить', () => openEditor(item)));
      else actions.append(button('Создать копию', () => openEditor({...item, id: null, label: 'DRAFT'})));
      const section = kind;
      actions.append(button('Удалить', async () => {
        if (!confirm('Удалить «' + item.title + '»? Действие нельзя отменить.')) return;
        await api(endpoint(section) + '/' + pathId(item.id), 'DELETE');
        await load();
      }, 'quiet danger'));
    }
  }

  row.append(text);
  if (actions.childElementCount) row.append(actions);
  return row;
}

function render() {
  if (REMOVED_SECTIONS.has(kind) || !sections[kind]) { selectSection('sessions'); return; }
  if (kind === 'polls') { renderPolls(); return; }
  if (kind === 'exhibitors') { renderExhibitors(); return; }
  if (kind === 'components') { syncViewControls(); renderComponents(); return; }
  if (kind === 'audit') { syncViewControls(); renderAuditLog(); return; }
  if (kind === 'reports') { syncViewControls(); renderReports(); return; }
  if (kind === 'map') { syncViewControls(); return; }

  syncViewControls(records);

  const query = $('search').value.trim().toLocaleLowerCase('ru');
  const dayFilter = kind === 'sessions' ? getProgramDay() : '';
  const secFilter = VIEW_CONTROLS_SECTIONS.has(kind) ? getSecondaryFilter(kind) : '';

  const visible = records.filter(item => {
    if (kind === 'sessions') {
      if (dayFilter && String(item.date || '').trim() !== dayFilter) return false;
      if (secFilter === '__none__' && String(item.room || '').trim() !== '') return false;
      else if (secFilter && secFilter !== '__none__' && String(item.room || '').trim() !== secFilter) return false;
    } else if (kind === 'people' && secFilter) {
      if (secFilter === 'in_directory' && !item.in_directory) return false;
      if (secFilter === 'hidden_directory' && !(item.active && !item.in_directory)) return false;
      if (secFilter === 'active' && !item.active) return false;
      if (secFilter === 'inactive' && item.active) return false;
      if (secFilter === 'speakers' && !isSpeakerPerson(item)) return false;
      if (secFilter === 'organizers' && !(item.role === 'organizer' || item.role === 'admin')) return false;
    } else if ((kind === 'posts' || kind === 'partners') && secFilter) {
      if (item.label !== secFilter) return false;
    }
    if (!query) return true;
    return [
      item.title,
      item.name,
      item.company,
      item.position,
      item.text,
      item.person_name,
      item.surname,
      item.contact,
      item.recovery_email,
      item.last_name,
      item.first_name,
      item.patronymic,
      item.room,
      item.date,
      kind === 'sessions' ? sessionTrackLabel(item) : '',
      kind === 'partners' ? partnerCategoryLabel(item) : '',
      sessions.find(s => s.id === item.session_id)?.title
    ].filter(Boolean).join(' ').toLocaleLowerCase('ru').includes(query);
  });

  if (kind === 'posts') visible.sort(comparePostsDesc);
  else if (kind === 'sessions') visible.sort(compareSessionsAsc);

  if (kind === 'people') {
    const inDir = records.filter(p => p.in_directory).length;
    const hiddenDir = records.filter(p => p.active && !p.in_directory).length;
    renderSummaryChips([
      ['Участников', visible.length + ' / ' + records.length],
      ['В каталоге', inDir],
      ['Скрыты до входа', hiddenDir]
    ]);
  } else if (kind === 'sessions') {
    const hallsCount = new Set(records.map(s => String(s.room || '').trim()).filter(Boolean)).size;
    renderSummaryChips([
      ['Сессий', visible.length + ' / ' + records.length],
      ['Залов', hallsCount]
    ]);
  } else if (kind === 'posts') {
    renderSummaryChips([
      ['Новостей', visible.length + ' / ' + records.length],
      ['Опубликовано', records.filter(p => p.label === 'PUBLISHED').length]
    ]);
  } else if (kind === 'partners') {
    renderSummaryChips([
      ['Партнёров', visible.length + ' / ' + records.length]
    ]);
  } else {
    renderSummaryChips([]);
  }

  const container = $('records');
  const hasActiveFilter = Boolean(query || dayFilter || secFilter);

  if (!visible.length) {
    container.replaceChildren(empty(
      hasActiveFilter
        ? 'По заданным фильтрам записи не найдены. Попробуйте изменить условия поиска.'
        : kind === 'recovery'
          ? 'Новые заявки на помощь со входом появятся здесь.'
          : feedback()
            ? 'Обращений по выбранным условиям пока нет.'
            : isViewer()
              ? 'Записи появятся здесь после добавления организатором.'
              : 'Добавьте первую запись с помощью кнопки вверху.'
    ));
    return;
  }

  const groupBy = VIEW_CONTROLS_SECTIONS.has(kind) ? getGroupBy(kind) : 'none';
  if (groupBy !== 'none') {
    const compareGroups = (a, b) => {
      if (a.order !== b.order) return a.order - b.order;
      if (kind === 'posts' && groupBy === 'chronology') return b.key.localeCompare(a.key);
      if (kind === 'sessions' && groupBy === 'date') return a.key.localeCompare(b.key);
      return a.title.localeCompare(b.title, 'ru');
    };
    const groups = buildGroups(visible, item => classifyCoreGroup(kind, item, groupBy), compareGroups);
    container.replaceChildren(...groups.map(g =>
      createRecordGroup(kind, g.key, g.title, g.items.length, g.items.map(buildCoreRecordCard))
    ));
    if (loadingSections || !$('freshness').hidden) lockRecords(true);
    return;
  }

  const existing = new Map([...container.children].filter(row => row.dataset.recordKey).map(row => [row.dataset.recordKey, row]));
  let index = 0;

  visible.forEach(item => {
    const key = kind + ':' + (item.id || [item.session_id, item.person_id].join(':'));
    const fingerprint = JSON.stringify([item, sessions.find(s => s.id === item.session_id)?.title, profile?.role]);
    const previous = existing.get(key);
    if (previous && recordFingerprints.get(previous) === fingerprint) {
      if (container.children[index] !== previous) container.insertBefore(previous, container.children[index] || null);
      index++;
      return;
    }
    const row = buildCoreRecordCard(item);
    row.dataset.recordKey = key;
    recordFingerprints.set(row, fingerprint);
    if (previous) previous.remove();
    container.insertBefore(row, container.children[index] || null);
    index++;
  });

  while (container.children.length > index) container.lastElementChild.remove();
  if (loadingSections || !$('freshness').hidden) lockRecords(true);
}

function questionForm(item) {
  const form = el('form', undefined, 'question-form');
  const label = el('label', 'Ответ участнику');
  const response = el('textarea');
  const stateLabel = el('label', 'Статус вопроса');
  const state = el('select');
  const save = el('button', 'Сохранить ответ', 'primary');
  const error = el('p', undefined, 'error');
  response.value = item.response || '';
  response.maxLength = 10000;
  label.append(response);
  ['pending', 'answered', 'hidden'].forEach(value => state.add(new Option(labels[value], value)));
  state.value = item.status;
  stateLabel.append(state);
  save.type = 'submit';
  error.setAttribute('role', 'alert');
  form.append(label, stateLabel, error, save);
  form.onsubmit = async event => {
    event.preventDefault();
    if (isViewer()) return;
    error.textContent = '';
    if (state.value === 'answered' && !response.value.trim()) {
      error.textContent = 'Добавьте ответ участнику.';
      response.focus();
      return;
    }
    save.disabled = true;
    try {
      await api('/admin/api/questions/' + pathId(item.id), 'PATCH', {status: state.value, response: response.value});
      await load();
      status('Ответ сохранён.');
    } catch (e) {
      if (!e?.sessionExpired) error.textContent = e.message;
    } finally {
      save.disabled = false;
    }
  };
  if (isViewer()) {
    response.readOnly = true;
    state.disabled = true;
    save.hidden = true;
  }
  return form;
}

function cacheKey(section = kind) {
  return JSON.stringify([section, feedbackOffset, $('feedback-session').value, $('question-status').value]);
}

function freshness(message) {
  $('freshness').textContent = message;
  $('freshness').hidden = !message;
}

function lockRecords(locked) {
  $('records').querySelectorAll('button,summary,input[role="switch"]').forEach(node => {
    if (node.tagName === 'SUMMARY') {
      node.setAttribute('aria-disabled', String(locked));
      node.classList.toggle('is-locked', locked);
    } else {
      node.disabled = locked || node.dataset.alwaysDisabled === 'true';
    }
  });
}

function syncSectionShell(section) {
  const isMap = section === 'map';
  if ($('content-area')) $('content-area').classList.toggle('is-map-mode', isMap);
  if ($('list-tools')) $('list-tools').hidden = isMap;
  if ($('map-workspace')) $('map-workspace').hidden = !isMap;
  if ($('records') && !isMap) $('records').hidden = false;
}

async function loadExtended(section, {background = false} = {}) {
  const safeSection = resolveSafeSection(section);
  if (safeSection !== section || !isExtendedSection(safeSection)) {
    kind = safeSection;
    syncActiveNav(kind);
    return load({background});
  }
  const ticket = ++generation;
  const owner = csrf;
  loadingSections++;
  if (!background) {
    hideSecret();
    status('');
  }
  syncSectionShell(section);
  $('section-title').textContent = sections[section][0];
  $('section-description').textContent = sections[section][1] || '';
  $('section-description').hidden = !sections[section][1];
  $('new').textContent = '';
  $('new').hidden = true;
  $('participant-tabs').hidden = true;
  $('mail-readiness').hidden = true;
  $('privacy-note').hidden = true;
  $('feedback-filters').hidden = true;
  $('question-status-label').hidden = true;
  $('feedback-pages').hidden = true;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = section !== 'exhibitors';
  if ($('audit-filters')) $('audit-filters').hidden = section !== 'audit';
  syncPollFormState();
  syncViewControls();

  $('search').placeholder = section === 'polls'
    ? 'Поиск по вопросу или вариантам ответа'
    : section === 'exhibitors'
      ? 'Стенд (9–31), компания, категория или представитель'
      : section === 'audit'
        ? 'Поиск по исполнителю, действию, объекту или деталям'
        : section === 'reports'
          ? 'Поиск по причине, тексту, объекту или статусу жалобы'
          : 'Поиск по названию или ключу компонента';

  if (!background && section !== 'map') {
    renderSummaryChips([]);
    $('records').replaceChildren(el('p', 'Загружаем…', 'loading'));
  }
  $('records').setAttribute('aria-busy', 'true');

  try {
    if (section === 'polls') {
      const data = await api('/admin/polls-api');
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
    } else if (section === 'reports') {
      const data = await api('/admin/api/reports?limit=100');
      if (ticket !== generation || owner !== csrf) return;
      reportItems = Array.isArray(data?.items) ? data.items : [];
      renderReports();
      freshness('');
    } else if (section === 'audit') {
      const data = await fetchAuditLog();
      if (ticket !== generation || owner !== csrf) return;
      auditItems = extractAuditItems(data);
      syncAuditActionFilter();
      renderAuditLog();
      freshness('');
    } else if (section === 'map') {
      const data = await mapEditor.fetchMapState();
      if (ticket !== generation || owner !== csrf) return;
      mapEditor.applyState(data);
      freshness('');
    }
  } catch (error) {
    if (ticket !== generation || owner !== csrf || error?.sessionExpired) return;
    if (error.authRequired) {
      renderApiAuthPrompt(
        section === 'polls'
          ? 'Доступ к опросам API v1'
          : section === 'audit'
            ? 'Доступ к журналу аудита'
            : section === 'map'
              ? 'Доступ к редактору карты площадки'
              : 'Доступ к каталогу стендов 9–31',
        isViewer()
          ? 'Данные этого раздела API v1 требуют авторизованной сессии организатора и недоступны в режиме только просмотра.'
          : 'Введите код организатора для активации API-токена текущей сессии.'
      );
      freshness('');
    } else if (background) {
      freshness('Не удалось проверить обновления.');
    } else {
      renderSummaryChips([]);
      if ($('map-workspace')) $('map-workspace').hidden = true;
      if ($('records')) $('records').hidden = false;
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

async function load({background = false, keepSecret = false} = {}) {
  if (REMOVED_SECTIONS.has(kind) || !sections[kind]) {
    kind = 'sessions';
    syncActiveNav(kind);
  }
  if (isExtendedSection(kind)) return loadExtended(kind, {background});
  const ticket = ++generation;
  const section = kind;
  const isFeedback = feedback();
  const key = cacheKey();
  const owner = csrf;
  loadingSections++;
  if (!background) {
    if (!keepSecret) hideSecret();
    status('');
  }
  syncSectionShell(section);
  $('section-title').textContent = sections[section][0];
  $('section-description').textContent = sections[section][1] || '';
  $('section-description').hidden = !sections[section][1];
  $('new').textContent = sections[section][2] || '';
  $('new').hidden = isViewer() || !sections[section][2];
  $('participant-tabs').hidden = !['people', 'recovery'].includes(section);
  document.querySelectorAll('[data-participant-tab]').forEach(tab => {
    const active = tab.dataset.participantTab === section;
    tab.classList.toggle('selected', active);
    tab.setAttribute('aria-current', active ? 'page' : 'false');
  });
  $('mail-readiness').hidden = true;
  $('privacy-note').hidden = true;
  $('feedback-filters').hidden = !isFeedback;
  $('question-status-label').hidden = section !== 'questions';
  $('feedback-pages').hidden = !isFeedback;
  if ($('exhibitor-filters')) $('exhibitor-filters').hidden = true;
  if ($('audit-filters')) $('audit-filters').hidden = true;
  if ($('poll-create-panel')) $('poll-create-panel').hidden = true;
  if ($('poll-toggle-create')) $('poll-toggle-create').hidden = true;

  const cached = sectionCache.get(key);
  const hadSectionRecords = Boolean(cached) || (background && recordsKind === section);
  if (cached) {
    records = cached.records;
    sessions = cached.sessions;
    recordsKind = section;
  } else if (!background) {
    records = [];
    recordsKind = section;
  }
  syncViewControls(records, {allowReset: hadSectionRecords});
  renderSummaryChips([]);
  $('search').placeholder = section === 'people'
    ? 'Имя, организация или email'
    : section === 'recovery'
      ? 'Фамилия или контакт'
      : 'Поиск';

  if (cached) {
    if (!background) render();
    freshness('');
    lockRecords(true);
  } else if (!background) {
    $('records').replaceChildren(el('p', 'Загружаем…', 'loading'));
  }
  lockRecords(true);
  $('records').setAttribute('aria-busy', 'true');

  const query = new URLSearchParams({limit: '50', offset: String(feedbackOffset)});
  if (isFeedback && $('feedback-session').value) query.set('session_id', $('feedback-session').value);
  if (section === 'questions' && $('question-status').value) query.set('status', $('question-status').value);
  const path = endpoint(section) + (isFeedback ? '?' + query : '');

  try {
    let result;
    let sessionList;
    for (let attempt = 0; attempt < 3; attempt++) {
      [result, sessionList] = await Promise.all([
        api(path, 'GET', undefined, true),
        isFeedback ? api('/admin/api/sessions', 'GET', undefined, true) : Promise.resolve(null)
      ]);
      if (ticket !== generation || owner !== csrf) return;
      if (!sessionList || result.revision === sessionList.revision) break;
      if (attempt === 2) throw new Error('Данные изменяются. Повторяем обновление.');
    }
    records = result.data;
    recordsKind = section;
    sessions = sessionList?.data || [];
    if (isFeedback) {
      const selected = $('feedback-session').value;
      $('feedback-session').replaceChildren(new Option('Все сессии', ''));
      sessions.forEach(item => $('feedback-session').add(new Option(item.title, item.id)));
      $('feedback-session').value = selected;
    }
    sectionCache.set(key, {records, sessions, revision: result.revision});
    if (sectionCache.size > 32) sectionCache.delete(sectionCache.keys().next().value);
    latestRevision = result.revision;
    if (!cached || JSON.stringify(cached.records) !== JSON.stringify(records) || JSON.stringify(cached.sessions) !== JSON.stringify(sessions)) {
      render();
    }
    freshness('');
    lockRecords(false);
    $('previous').disabled = feedbackOffset === 0;
    $('next').disabled = records.length < 50;
    $('page-label').textContent = 'Страница ' + (feedbackOffset / 50 + 1);
  } catch (error) {
    if (ticket !== generation || owner !== csrf) return;
    if (cached || background) {
      freshness('Показана сохранённая копия. Не удалось проверить обновления.');
      lockRecords(true);
    } else {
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

async function checkRevision() {
  if (!csrf || document.visibilityState !== 'visible' || loadingSections) return;
  if (expireIfIdle()) return;
  try {
    const owner = csrf;
    const result = await api('/admin/api/revision');
    if (owner !== csrf) return;
    if (['polls', 'exhibitors', 'map'].includes(kind)) {
      latestRevision = result.revision;
      freshness('');
      return;
    }
    if (['components', 'audit', 'reports'].includes(kind)) {
      if (latestRevision !== null && latestRevision !== result.revision) {
        latestRevision = result.revision;
        await load({background: true});
      } else {
        latestRevision = result.revision;
        freshness('');
      }
      return;
    }
    const entry = sectionCache.get(cacheKey());
    if (!entry || entry.revision !== result.revision) await load({background: true});
    else {
      freshness('');
      lockRecords(false);
      latestRevision = result.revision;
    }
  } catch {
    if (csrf) {
      freshness('Не удалось проверить обновления.');
      if (!isExtendedSection()) lockRecords(true);
    }
  }
}

function scheduleRevisionCheck() {
  clearTimeout(revisionTimer);
  if (!csrf) return;
  revisionTimer = setTimeout(async () => {
    await checkRevision();
    scheduleRevisionCheck();
  }, 3000);
}

/* ==========================================================================
   Global Event Listeners & Navigation (Preserved 100%)
   ========================================================================== */

['pointerdown', 'keydown', 'input', 'change', 'submit'].forEach(evt => {
  document.addEventListener(evt, touchActivity, {passive: true, capture: true});
});

window.addEventListener('focus', () => {
  if (!expireIfIdle()) {
    checkRevision();
    scheduleRevisionCheck();
  }
});

window.addEventListener('online', () => {
  if (!expireIfIdle()) {
    checkRevision();
    scheduleRevisionCheck();
  }
});

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') {
    if (!expireIfIdle()) {
      checkRevision();
      scheduleRevisionCheck();
    }
  } else {
    clearTimeout(revisionTimer);
  }
});

if (cacheChannel) {
  cacheChannel.onmessage = event => {
    if (event.data?.type === 'logout') signedOut();
    else if (event.data?.type === 'changed') checkRevision();
  };
}

document.addEventListener('pointerdown', event => {
  document.querySelectorAll('.participant-actions[open]').forEach(menu => {
    if (!menu.contains(event.target)) {
      menu.open = false;
      menu.closest?.('.record')?.classList.remove('is-menu-open');
    }
  });
});

document.addEventListener('keydown', event => {
  if (event.key === 'Escape') {
    document.querySelectorAll('.participant-actions[open]').forEach(menu => {
      menu.open = false;
      menu.closest?.('.record')?.classList.remove('is-menu-open');
      menu.querySelector('summary')?.focus();
    });
  }
});

window.addEventListener('resize', () => {
  document.querySelectorAll('.participant-actions[open]').forEach(more => {
    const menu = more.querySelector?.('.participant-actions-menu');
    if (menu) positionParticipantMenu(more, menu);
  });
});

document.querySelectorAll('[data-kind]').forEach(node => {
  node.onclick = () => {
    selectSection(node.dataset.kind);
  };
});

window.addEventListener('hashchange', () => {
  if (!csrf || !location.hash) return;
  const hashSec = location.hash.replace(/^#/, '').trim();
  if (REMOVED_SECTIONS.has(hashSec)) {
    if (typeof history !== 'undefined' && typeof history.replaceState === 'function') {
      try { history.replaceState(null, '', '#sessions'); } catch {}
    }
    selectSection('sessions');
  } else if (sections[hashSec] && hashSec !== kind) {
    selectSection(hashSec);
  }
});

document.querySelectorAll('[data-participant-tab]').forEach(tab => {
  tab.onclick = () => {
    kind = tab.dataset.participantTab;
    feedbackOffset = 0;
    $('search').value = '';
    hideSecret();
    load();
  };
});

$('search').oninput = render;
$('refresh').onclick = () => load();
if ($('exhibitor-category')) $('exhibitor-category').onchange = render;
if ($('audit-action')) $('audit-action').onchange = render;
$('feedback-session').onchange = $('question-status').onchange = () => {
  feedbackOffset = 0;
  load();
};
$('previous').onclick = () => {
  feedbackOffset = Math.max(0, feedbackOffset - 50);
  load();
};
$('next').onclick = () => {
  feedbackOffset += 50;
  load();
};

function initViewControls() {
  const dayTabs = $('program-day-tabs');
  if (dayTabs) {
    dayTabs.querySelectorAll('[data-day]').forEach(btn => {
      btn.addEventListener('click', () => {
        setProgramDay(btn.dataset.day || '');
        render();
      });
    });
  }
  $('group-by-select')?.addEventListener('change', event => {
    setGroupBy(event.target.value, kind);
    render();
  });
  $('secondary-filter-select')?.addEventListener('change', event => {
    setSecondaryFilter(event.target.value, kind);
    render();
  });
  const toggleWrap = $('view-mode-toggle');
  if (toggleWrap) {
    toggleWrap.querySelectorAll('[data-view-mode]').forEach(btn => {
      btn.addEventListener('click', () => {
        setViewMode(btn.dataset.viewMode || 'list', kind);
        render();
      });
    });
  }
}

/* ==========================================================================
   Poll Create / Edit Form & Record Editor Dialog
   ========================================================================== */

function initPollCreateForm() {
  const list = $('poll-options-list');
  const addBtn = $('poll-add-option');
  const form = $('poll-create-form');
  const panel = $('poll-create-panel');
  const editIdInput = $('poll-edit-id');
  const titleEl = $('poll-create-title');
  const submitBtn = $('poll-submit');
  const cancelBtn = $('poll-cancel-edit');
  const toggleBtn = $('poll-toggle-create');
  const closeBtn = $('poll-panel-close');
  if (!list || !addBtn || !form) return;
  let editingSessionId = '';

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
  const resetToCreate = () => {
    form.reset();
    editingSessionId = '';
    if (editIdInput) editIdInput.value = '';
    if (panel) panel.classList.remove('is-editing');
    if (titleEl) titleEl.textContent = 'Создать новый опрос';
    if (submitBtn) submitBtn.textContent = 'Опубликовать опрос';
    if (cancelBtn) cancelBtn.hidden = true;
    $('poll-form-error').textContent = '';
    list.replaceChildren();
    addOptionRow('');
    addOptionRow('');
    syncPollFormState();
  };
  const startEdit = poll => {
    if (!poll || isViewer()) return;
    pollPanelOpen = true;
    editingSessionId = poll.session_id || '';
    if (editIdInput) editIdInput.value = poll.id || '';
    if ($('poll-question')) $('poll-question').value = poll.question || '';
    if ($('poll-description')) $('poll-description').value = poll.description || '';
    if ($('poll-status')) $('poll-status').value = poll.status === 'closed' ? 'closed' : 'active';
    list.replaceChildren();
    const opts = Array.isArray(poll.options) ? poll.options.map(o => o.text || '').filter(Boolean) : [];
    if (opts.length >= 2) {
      opts.slice(0, 12).forEach(optText => addOptionRow(optText));
    } else {
      opts.forEach(optText => addOptionRow(optText));
      while (list.querySelectorAll('.poll-option-row').length < 2) addOptionRow('');
    }
    if (panel) panel.classList.add('is-editing');
    if (titleEl) titleEl.textContent = 'Редактировать опрос';
    if (submitBtn) submitBtn.textContent = 'Сохранить изменения';
    if (cancelBtn) cancelBtn.hidden = false;
    $('poll-form-error').textContent = '';
    syncPollFormState();
    panel?.scrollIntoView({behavior: 'smooth', block: 'nearest'});
    $('poll-question')?.focus();
  };
  const openCreate = () => {
    if (isViewer()) return;
    pollPanelOpen = true;
    resetToCreate();
    panel?.scrollIntoView({behavior: 'smooth', block: 'nearest'});
    $('poll-question')?.focus();
  };
  const closePanel = () => {
    pollPanelOpen = false;
    resetToCreate();
  };

  pollFormController = {resetToCreate, startEdit, openCreate, closePanel};

  toggleBtn?.addEventListener('click', openCreate);
  closeBtn?.addEventListener('click', closePanel);
  cancelBtn?.addEventListener('click', resetToCreate);
  addBtn.addEventListener('click', () => { if (!isViewer()) addOptionRow(''); });

  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (isViewer()) return;
    const err = $('poll-form-error');
    const submit = $('poll-submit');
    err.textContent = '';
    const editId = (editIdInput?.value || '').trim();
    const question = ($('poll-question').value || '').trim();
    const description = ($('poll-description').value || '').trim();
    const pollStatus = $('poll-status').value === 'closed' ? 'closed' : 'active';
    const rawOptions = [...list.querySelectorAll('input')].map(i => i.value.trim()).filter(Boolean);
    const seen = new Set();
    const options = [];
    rawOptions.forEach(opt => {
      const key = opt.toLocaleLowerCase('ru');
      if (!seen.has(key)) {
        seen.add(key);
        options.push(opt);
      }
    });
    if (question.length < 3) {
      err.textContent = 'Введите вопрос опроса (минимум 3 символа).';
      $('poll-question').focus();
      return;
    }
    if (options.length < 2) {
      err.textContent = 'Добавьте минимум 2 разных непустых варианта ответа.';
      return;
    }
    if (options.length > 12) {
      err.textContent = 'Допускается не более 12 вариантов ответа.';
      return;
    }
    const payload = {
      question,
      description,
      session_id: editId ? editingSessionId : '',
      status: pollStatus,
      options
    };
    submit.disabled = true;
    try {
      if (editId) {
        await api('/admin/polls-api/' + pathId(editId), 'PUT', payload);
        resetToCreate();
        await load();
        status('Опрос обновлён.');
      } else {
        await api('/admin/polls-api', 'POST', payload);
        resetToCreate();
        await load();
        status('Опрос опубликован.');
      }
    } catch (error) {
      if (!error?.sessionExpired) err.textContent = error.message;
    } finally {
      submit.disabled = isViewer();
    }
  });
  resetToCreate();
}

function field(key, title, type, max, item, required = false) {
  const label = el('label', title);
  const input = el(type === 'textarea' ? 'textarea' : 'input');
  input.name = key;
  if (type !== 'textarea') input.type = type;
  input.value = item?.[key] || '';
  if (max) input.maxLength = max;
  input.required = required;
  label.append(input);
  $('fields').append(label);
  return input;
}

function openEditor(item = null) {
  const readonly = isViewer();
  if (readonly && !item?.id) return;
  editorKind = kind;
  editing = item?.id ? item : null;
  $('fields').replaceChildren();
  $('edit-error').textContent = '';
  $('edit-title').textContent = readonly ? 'Просмотр записи' : editing ? 'Изменить запись' : sections[kind][2];

  if (kind === 'people') {
    const parts = (item?.name || '').trim().split(/\s+/);
    const last = field('last_name', 'Фамилия', 'text', 100, {last_name: item?.last_name || (parts.length > 1 ? parts[0] : '')}, true);
    const first = field('first_name', 'Имя', 'text', 100, {first_name: item?.first_name || (parts.length > 1 ? parts[1] : parts[0])}, true);
    const patronymic = field('patronymic', 'Отчество', 'text', 100, {patronymic: item?.patronymic || (parts.length > 2 ? parts.slice(2).join(' ') : '')});
    const full = field('name', 'ФИО в приложении', 'text', 160, item, true);
    const sync = () => { full.value = [last.value, first.value, patronymic.value].filter(Boolean).join(' '); };
    [last, first, patronymic].forEach(input => input.addEventListener('input', sync));
    if (!item) sync();
    field('recovery_email', 'Email участника', 'email', 254, item);
    field('company', 'Организация', 'text', 200, item);
    field('position', 'Должность', 'text', 200, item);
    field('bio', 'О себе', 'textarea', 4000, item);
    const avatar = field('avatar_url', '', 'hidden', 128, item);
    avatar.parentElement.hidden = true;
    const photoLabel = el('div', undefined, 'photo-picker');
    const photo = el('input');
    const preview = el('img');
    const choose = button(item?.avatar_url ? 'Заменить фото' : 'Загрузить фото', async () => photo.click());
    const photoStatus = el('span', item?.avatar_url ? 'Фото загружено' : 'Фото не выбрано', 'hint');
    photo.type = 'file';
    photo.accept = 'image/jpeg,image/png,image/webp';
    photo.hidden = true;
    preview.className = 'participant-photo';
    preview.alt = 'Фото участника';
    preview.hidden = !item?.avatar_url;
    preview.addEventListener('error', () => { preview.hidden = true; });
    if (item?.avatar_url) preview.src = adminAvatarUrl(item.avatar_url);
    photoLabel.append(el('span', 'Фото участника'), choose, photo, photoStatus, preview);
    $('fields').append(photoLabel);
    choose.hidden = readonly;
    photo.onchange = async () => {
      if (!photo.files[0]) return;
      const selected = photo.files[0];
      $('save').disabled = true;
      choose.disabled = true;
      $('edit-error').textContent = '';
      photoStatus.textContent = 'Обработка фото…';
      try {
        const {preparePhoto} = await import('/static/photo-upload.js');
        const compressed = await preparePhoto(selected);
        const {cropAvatar} = await import('/static/avatar-crop.js');
        const cropped = await cropAvatar(compressed, {language: 'ru'});
        if (!cropped) {
          photoStatus.textContent = avatar.value ? 'Фото загружено' : 'Фото не выбрано';
          return;
        }
        photoStatus.textContent = 'Загрузка фото…';
        const body = new FormData();
        body.append('file', cropped, 'avatar.jpg');
        const result = await api('/admin/api/participant-avatar', 'POST', body);
        avatar.value = result.avatar_url;
        preview.src = adminAvatarUrl(result.avatar_url);
        preview.hidden = false;
        choose.textContent = 'Заменить фото';
        photoStatus.textContent = 'Фото загружено';
      } catch (error) {
        if (!error?.sessionExpired) $('edit-error').textContent = error.message;
        photoStatus.textContent = avatar.value ? 'Фото загружено' : 'Фото не выбрано';
      } finally {
        $('save').disabled = false;
        choose.disabled = false;
        photo.value = '';
      }
    };
    if (!editing) {
      const key = field('registration_key', '', 'hidden', 36, {registration_key: crypto.randomUUID()});
      key.parentElement.hidden = true;
      const label = el('label', undefined, 'checkbox-field');
      const check = el('input');
      check.type = 'checkbox';
      check.name = 'send_email';
      label.append(check, document.createTextNode('Отправить письмо с кодом входа'));
      $('fields').append(label);
    }
    if (!readonly) {
      const pubLabel = el('label', undefined, 'checkbox-field');
      const pubCheck = el('input');
      pubCheck.type = 'checkbox';
      pubCheck.name = 'publish_in_directory';
      pubCheck.checked = Boolean(editing && item?.in_directory);
      pubLabel.append(pubCheck, document.createTextNode('Показать в каталоге участников сразу (согласие получено)'));
      $('fields').append(pubLabel);
    }
    if (['admin', 'viewer'].includes(profile?.role)) {
      const label = el('label', 'Доступ');
      const select = el('select');
      select.name = 'role';
      ['attendee', 'organizer'].forEach(role => select.add(new Option(labels[role], role)));
      select.value = item?.role || 'attendee';
      label.append(select);
      $('fields').append(label);
    }
  } else {
    field('title', kind === 'partners' ? 'Название организации' : 'Название', 'text', 300, item, true);
    field('description', 'Описание', 'textarea', 20000, item);
    field('date', 'Дата', 'date', 10, item);
    field('start_time', 'Время начала', 'time', 5, item);
    field('end_time', 'Время окончания', 'time', 5, item);
    field('room', 'Зал', 'text', 200, item);
    field('url', 'Ссылка', 'url', 2000, item);
    const label = el('label', 'Публикация');
    const select = el('select');
    select.name = 'label';
    const options = {DRAFT: 'Черновик', PUBLISHED: 'Опубликовано'};
    if (item?.label === 'ADAPTED2027') options.ADAPTED2027 = labels.ADAPTED2027;
    if (item?.label && !options[item.label]) options[item.label] = 'Не опубликовано (сохранить текущий статус)';
    Object.entries(options).forEach(([value, text]) => select.add(new Option(text, value)));
    select.value = item?.label || 'DRAFT';
    label.append(select);
    $('fields').append(label);
  }

  $('fields').querySelectorAll('input,textarea,select,button').forEach(control => {
    if (control.tagName === 'SELECT' || control.tagName === 'BUTTON' || ['checkbox', 'file'].includes(control.type)) {
      control.disabled = readonly;
    } else {
      control.readOnly = readonly;
    }
  });
  $('save').disabled = readonly;
  $('save').hidden = readonly;
  $('editor').showModal();
}

$('new').onclick = () => openEditor();
$('close').onclick = () => $('editor').close();
$('editor').addEventListener('close', () => {
  $('fields').replaceChildren();
  editing = null;
});

$('edit-form').onsubmit = async event => {
  event.preventDefault();
  if (isViewer()) return;
  const data = Object.fromEntries(new FormData(event.target));
  const section = editorKind;
  $('edit-error').textContent = '';
  if (data.start_time && data.end_time && data.end_time <= data.start_time) {
    $('edit-error').textContent = 'Время окончания должно быть позже времени начала.';
    return;
  }
  if (section === 'people') {
    const pubInput = event.target.querySelector('input[name="publish_in_directory"]');
    delete data.publish_in_directory;
    if (!editing) {
      data.send_email = data.send_email === 'on';
      if (pubInput?.checked) data.publish_in_directory = true;
    } else if (pubInput) {
      const wantPublish = Boolean(pubInput.checked);
      if (wantPublish !== Boolean(editing.in_directory)) {
        data.publish_in_directory = wantPublish;
      }
    }
  }
  if (data.send_email && !data.recovery_email) {
    $('edit-error').textContent = 'Укажите email для отправки письма.';
    return;
  }
  $('save').disabled = true;
  try {
    const result = await api(
      endpoint(section) + (editing ? '/' + pathId(editing.id) : ''),
      editing ? (section === 'people' ? 'PATCH' : 'PUT') : 'POST',
      data
    );
    $('editor').close();
    await load();
    status(result.mail_id ? 'Участник зарегистрирован. Письмо добавлено в очередь.' : 'Изменения сохранены.');
    if (result.code) oneTime(result.code);
  } catch (error) {
    if (!error?.sessionExpired) $('edit-error').textContent = error.message;
  } finally {
    $('save').disabled = false;
  }
};

initMssChrome();
initViewControls();
initPollCreateForm();

(async () => {
  if (csrf) {
    try {
      const data = await api('/admin/api/session');
      showWorkspace(data.profile);
      await load();
      scheduleRevisionCheck();
    } catch (error) {
      if (csrf) $('login-error').textContent = error.message;
    }
  }
})();
