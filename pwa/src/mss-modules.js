/**
 * Sirius.Biotech 2027 — Unified MSS + Biotech UI Modules (Pure ES6, Strict CSP)
 *
 * Zero inline scripts/handlers, zero eval, zero WASM, zero inline style attributes.
 * Full event delegation, Light/Dark theme support, and RU/EN localization.
 *
 * Mountable modules (also exposed on window.SBSMssModules):
 * - mountOnboardingSheet(container, options)   : 4-step <=15s Micro-Onboarding (35% Endowed Progress, branching, max 5 Step-4 chips, Skip)
 * - mountTopMatchesDeck(container, options)    : "Лучшие 3 знакомства на сегодня" + Goldilocks XAI Scrutability + 4 actions + 4-chip "Почему нет?" + Grounded Warm-Intro Drawer
 * - mountLivePolls(container, options)         : Interactive Live Polls + live percentage bars
 * - mountSessionEngage(container, options)     : Session Q&A (anonymous, upvote, answers) + 1-5 Star Rating widget
 * - mountPartnersCatalog(container, options)   : Partners & Exhibitors Catalog (Booths 9-31) + search + categories + bookmark + "На карте" hook + 15-min booth booking modal
 * - mountQrBadgeDrawer(container, options)     : Pure Canvas ISO QR Badge (5-min rotating TTL + white quiet zone) + Contact Scan & 5-min Meeting Check-in
 * - mountAvailabilityGrid(container, options)  : 30-min Meeting Availability Grid (May 20-22, 2027)
 * - mountThemeAndLangControls(container, opts) : Light/Dark Theme Toggle + RU/EN Language Toggle
 * - mountMssHub(container, options)            : Unified tabbed/drawer host mounting all modules
 */

import {
  EdgeRecSys,
  HIDE_REASONS,
  BIOTECH_MODALITIES,
  BIOTECH_TAS,
} from './edge-recsys.js';

const THEME_KEY = 'sbs-theme';
const LANG_KEY = 'sbs-language';
const QR_TTL_SECONDS = 300; // 5-minute rotating TTL
const PENDING_INVITE_CAP = 5;

const STAR_SVG_PATH =
  'M18.4712,4.2802C19.0966,3.0176 20.9034,3.0176 21.5288,4.2802L25.6159,12.5315C25.8642,13.0329 26.3442,13.3804 26.8995,13.4608L36.0384,14.784C37.4368,14.9864 37.9952,16.6987 36.9833,17.6814L30.3703,24.1042C29.9685,24.4945 29.7851,25.0568 29.88,25.6078L31.4411,34.677C31.68,36.0646 30.2182,37.1229 28.9674,36.4677L20.7933,32.1858C20.2967,31.9256 19.7033,31.9256 19.2067,32.1858L11.0326,36.4677C9.7818,37.1229 8.32,36.0646 8.5589,34.677L10.12,25.6078C10.2149,25.0568 10.0315,24.4945 9.6297,24.1042L3.0167,17.6814C2.0048,16.6987 2.5632,14.9864 3.9616,14.784L13.1005,13.4608C13.6558,13.3804 14.1358,13.0329 14.3841,12.5315L18.4712,4.2802Z';

// ---------------------------------------------------------------------------
// Deterministic Venue / Hall / Meeting / Booth -> Floor-2 POI Resolver
// Synchronized 1:1 with assets/map/places.json & assets/map/event-map.json
// ---------------------------------------------------------------------------

function normalizeVenueQuery(value) {
  return String(value || '')
    .toLowerCase()
    .replace(/ё/g, 'е')
    .replace(/[«»"'`№]/g, ' ')
    .replace(/[.,;:()[\]{}/\\|_–—-]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export const VENUE_FLOOR2_POIS = Object.freeze([
  // Biotech 2026/2027 Halls 1-8
  { poiId: 'hall_1', label: '1. Зал «Мишень»', shortLabel: 'Зал «Мишень»', category: 'hall', hallNumber: 1, aliases: ['hall_1', 'hall-1', 'hall 1', 'зал 1', '1 зал', 'мишень', 'зал мишень', '1 зал мишень', 'mishen', 'target', 'зал технологии', 'технологии'] },
  { poiId: 'hall_2', label: '2. Зал «Зима»', shortLabel: 'Зал «Зима»', category: 'hall', hallNumber: 2, aliases: ['hall_2', 'hall-2', 'hall 2', 'зал 2', '2 зал', 'зима', 'зал зима', '2 зал зима', 'zima', 'winter', 'зал стартапы', 'стартапы'] },
  { poiId: 'hall_3', label: '3. Зал «Молекула»', shortLabel: 'Зал «Молекула»', category: 'hall', hallNumber: 3, aliases: ['hall_3', 'hall-3', 'hall 3', 'зал 3', '3 зал', 'молекула', 'зал молекула', '3 зал молекула', 'molekula', 'molecule'] },
  { poiId: 'hall_4', label: '4. Зал «Геном»', shortLabel: 'Зал «Геном»', category: 'hall', hallNumber: 4, aliases: ['hall_4', 'hall-4', 'hall 4', 'зал 4', '4 зал', 'геном', 'зал геном', '4 зал геном', 'genom', 'genome'] },
  { poiId: 'hall_5', label: '5. Зал «Вектор»', shortLabel: 'Зал «Вектор»', category: 'hall', hallNumber: 5, aliases: ['hall_5', 'hall-5', 'hall 5', 'зал 5', '5 зал', 'вектор', 'зал вектор', '5 зал вектор', 'vektor', 'vector', 'зал биотех', 'биотех'] },
  { poiId: 'hall_6', label: '6. Зал «Лиганд»', shortLabel: 'Зал «Лиганд»', category: 'hall', hallNumber: 6, aliases: ['hall_6', 'hall-6', 'hall 6', 'зал 6', '6 зал', 'лиганд', 'зал лиганд', '6 зал лиганд', 'ligand', 'зал инвестор', 'инвестор'] },
  { poiId: 'hall_7', label: '7. Зал «Динамика»', shortLabel: 'Зал «Динамика»', category: 'hall', hallNumber: 7, aliases: ['hall_7', 'hall-7', 'hall 7', 'зал 7', '7 зал', 'динамика', 'зал динамика', '7 зал динамика', 'dinamika', 'dynamics'] },
  { poiId: 'hall_8', label: '8. Комната спикеров', shortLabel: 'Комната спикеров', category: 'hall', hallNumber: 8, aliases: ['hall_8', 'hall-8', 'hall 8', 'зал 8', '8 зал', 'комната спикеров', '8 комната спикеров', 'спикерская', 'спикеры', 'speakers', 'speaker room'] },
  // Plenary, Atom, Library, Shelter
  { poiId: 'plenary', label: 'Зал пленарных заседаний', shortLabel: 'Зал пленарных заседаний', category: 'hall', aliases: ['plenary', 'plenary hall', 'зал пленарных заседаний', 'пленарный зал', 'пленарное заседание', 'пленарная сессия', 'пленарный', 'главный зал', 'main hall'] },
  { poiId: 'atom', label: 'Зал «Атом»', shortLabel: 'Зал «Атом»', category: 'hall', aliases: ['atom', 'atom hall', 'зал атом', 'атом', 'лекционный зал'] },
  { poiId: 'library', label: 'Библиотека', shortLabel: 'Библиотека', category: 'hall', aliases: ['library', 'библиотека', 'читальный зал'] },
  { poiId: 'ukrytie', label: 'Укрытие', shortLabel: 'Укрытие', category: 'shelter', aliases: ['ukrytie', 'укрытие', 'shelter', 'безопасное помещение'] },
  // Entrances, Registration & Event Service Zones
  { poiId: 'entrance_1', label: 'Вход № 1', shortLabel: 'Вход № 1', category: 'entrance', aliases: ['entrance_1', 'entrance-1', 'entrance 1', 'вход 1', 'эскалатор 1', 'главный вход'] },
  { poiId: 'entrance_2', label: 'Вход № 2', shortLabel: 'Вход № 2', category: 'entrance', aliases: ['entrance_2', 'entrance-2', 'entrance 2', 'вход 2', 'эскалатор 2', 'восточный вход'] },
  { poiId: 'kpp_1_registration', label: 'КПП 1 · Регистрация', shortLabel: 'КПП 1 · Регистрация', category: 'registration', aliases: ['kpp_1_registration', 'kpp-1-registration', 'registration', 'кпп 1', 'кпп 1 регистрация', 'кпп', 'регистрация', 'стойка регистрации', 'бейджи', 'аккредитация'] },
  { poiId: 'partnering', label: 'Партнеринг', shortLabel: 'Партнеринг', category: 'service', aliases: ['partnering', 'partner', 'partnering zone', 'партнеринг', 'зона партнеринга', 'зона партнерства', 'партнерство', 'деловые встречи', 'биржа контактов'] },
  { poiId: 'poster_session', label: 'Постерная сессия', shortLabel: 'Постерная сессия', category: 'service', aliases: ['poster_session', 'poster-session', 'poster-1', 'poster-2', 'постерная сессия', 'постерная', 'постерные доклады', 'постеры', 'стендовые доклады', 'posters'] },
  { poiId: 'consultations', label: 'Консультации по биопроцессам', shortLabel: 'Консультации по биопроцессам', category: 'service', aliases: ['consultations', 'консультации по биопроцессам', 'консультации', 'биопроцессы', 'bioprocess consultations'] },
  { poiId: 'coffee_break', label: 'Кофе-брейк', shortLabel: 'Кофе-брейк', category: 'service', aliases: ['coffee_break', 'coffee-break', 'cafe', 'кофе брейк', 'кофе', 'приветственный кофе', 'перерыв', 'обед', 'питание', 'фуршет', 'coffee', 'lunch'] },
  { poiId: 'wardrobe', label: 'Гардероб', shortLabel: 'Гардероб', category: 'service', aliases: ['wardrobe', 'гардероб', 'раздевалка'] },
  { poiId: 'info_1', label: 'Информационно-сервисный пункт (Вход № 1)', shortLabel: 'Инфопункт · Вход № 1', category: 'info', aliases: ['info_1', 'info-1', 'инфопункт вход 1', 'информационно сервисный пункт вход 1', 'место сбора на экскурсию', 'экскурсия'] },
  { poiId: 'info_2', label: 'Информационно-сервисный пункт (Библиотека)', shortLabel: 'Инфопункт · Библиотека', category: 'info', aliases: ['info_2', 'info-2', 'инфопункт библиотека', 'информационно сервисный пункт библиотека', 'стойка информации'] },
  { poiId: 'photozone_1', label: 'Фотозона (у зала «Мишень»)', shortLabel: 'Фотозона · Север', category: 'photozone', aliases: ['photozone_1', 'photozone-1', 'фотозона север', 'фотозона у зала мишень'] },
  { poiId: 'photozone_2', label: 'Фотозона (у Входа № 1)', shortLabel: 'Фотозона · Атриум', category: 'photozone', aliases: ['photozone_2', 'photozone-2', 'фотозона атриум', 'фотозона', 'photozone'] },
  { poiId: 'escalator_mini', label: 'Эскалатор (Постерная сессия)', shortLabel: 'Эскалатор · Постеры', category: 'escalator', aliases: ['escalator_mini', 'escalator-mini', 'эскалатор постеры', 'эскалатор'] },
  { poiId: 'wc_1', label: 'Туалеты (конференц-залы)', shortLabel: 'Туалеты · Залы 1–8', category: 'wc', aliases: ['wc_1', 'wc-1', 'туалеты конференц залы', 'туалеты залы 1 8'] },
  { poiId: 'wc_2', label: 'Туалеты (выставочная зона)', shortLabel: 'Туалеты · Выставка', category: 'wc', aliases: ['wc_2', 'wc-2', 'туалеты выставочная зона', 'туалеты выставка'] },
  { poiId: 'wc_3', label: 'Туалеты (зал «Атом»)', shortLabel: 'Туалеты · Атом', category: 'wc', aliases: ['wc_3', 'wc-3', 'туалеты зал атом', 'туалеты атом'] },
  // All 23 Exhibition Booths 9-31 (synchronized with places.json & PARTNERS_BOOTHS_9_31)
  { poiId: 'booth_9', label: 'Стенд 9 · ТД ХИММЕД', shortLabel: 'Стенд 9 · ТД ХИММЕД', category: 'booth', boothNumber: 9, aliases: ['booth_9', 'stand-9', 'stand 9', 'booth 9', 'стенд 9', 'тд химмед', 'химмед', 'td chimmed', 'chimmed'] },
  { poiId: 'booth_10', label: 'Стенд 10 · Eminence', shortLabel: 'Стенд 10 · Eminence', category: 'booth', boothNumber: 10, aliases: ['booth_10', 'stand-10', 'stand 10', 'booth 10', 'стенд 10', 'eminence', 'эминенс', 'епитопе', 'epitope'] },
  { poiId: 'booth_11', label: 'Стенд 11 · Компания Хеликон', shortLabel: 'Стенд 11 · Хеликон', category: 'booth', boothNumber: 11, aliases: ['booth_11', 'stand-11', 'stand 11', 'booth 11', 'стенд 11', 'компания хеликон', 'хеликон', 'helicon', 'helicon company'] },
  { poiId: 'booth_12', label: 'Стенд 12 · ДИАЭМ', shortLabel: 'Стенд 12 · ДИАЭМ', category: 'booth', boothNumber: 12, aliases: ['booth_12', 'stand-12', 'stand 12', 'booth 12', 'стенд 12', 'диаэм', 'diaem', 'dia m', 'dia-m'] },
  { poiId: 'booth_13', label: 'Стенд 13 · BioEngine', shortLabel: 'Стенд 13 · BioEngine', category: 'booth', boothNumber: 13, aliases: ['booth_13', 'stand-13', 'stand 13', 'booth 13', 'стенд 13', 'bioengine', 'биоэнджин'] },
  { poiId: 'booth_14', label: 'Стенд 14 · Озон фармацевтика / Мабскейл', shortLabel: 'Стенд 14 · Озон / Мабскейл', category: 'booth', boothNumber: 14, aliases: ['booth_14', 'stand-14', 'stand 14', 'booth 14', 'стенд 14', 'озон фармацевтика', 'мабскейл', 'озон', 'ozon', 'ozon pharma', 'mabscale'] },
  { poiId: 'booth_15', label: 'Стенд 15 · Физлабприбор', shortLabel: 'Стенд 15 · Физлабприбор', category: 'booth', boothNumber: 15, aliases: ['booth_15', 'stand-15', 'stand 15', 'booth 15', 'стенд 15', 'физлабприбор', 'физлаб', 'fizlabpribor'] },
  { poiId: 'booth_16', label: 'Стенд 16 · Лакопа', shortLabel: 'Стенд 16 · Лакопа', category: 'booth', boothNumber: 16, aliases: ['booth_16', 'stand-16', 'stand 16', 'booth 16', 'стенд 16', 'лакопа', 'lakopa', 'лакока', 'lakoka'] },
  { poiId: 'booth_17', label: 'Стенд 17 · Артбиолент', shortLabel: 'Стенд 17 · Артбиолент', category: 'booth', boothNumber: 17, aliases: ['booth_17', 'stand-17', 'stand 17', 'booth 17', 'стенд 17', 'артбиолент', 'artbiolent'] },
  { poiId: 'booth_18', label: 'Стенд 18 · АстраЗенека', shortLabel: 'Стенд 18 · АстраЗенека', category: 'booth', boothNumber: 18, aliases: ['booth_18', 'stand-18', 'stand 18', 'booth 18', 'стенд 18', 'астразенека', 'astrazeneca'] },
  { poiId: 'booth_19', label: 'Стенд 19 · Генериум', shortLabel: 'Стенд 19 · Генериум', category: 'booth', boothNumber: 19, aliases: ['booth_19', 'stand-19', 'stand 19', 'booth 19', 'стенд 19', 'генериум', 'generium'] },
  { poiId: 'booth_20', label: 'Стенд 20 · Биолайн', shortLabel: 'Стенд 20 · Биолайн', category: 'booth', boothNumber: 20, aliases: ['booth_20', 'stand-20', 'stand 20', 'booth 20', 'стенд 20', 'биолайн', 'bioline', 'биолаф', 'biolaf'] },
  { poiId: 'booth_21', label: 'Стенд 21 · НИИ ХимРар', shortLabel: 'Стенд 21 · НИИ ХимРар', category: 'booth', boothNumber: 21, aliases: ['booth_21', 'stand-21', 'stand 21', 'booth 21', 'стенд 21', 'нии химрар', 'химрар', 'chemrar', 'chemrar research institute'] },
  { poiId: 'booth_22', label: 'Стенд 22 · Биомирикс', shortLabel: 'Стенд 22 · Биомирикс', category: 'booth', boothNumber: 22, aliases: ['booth_22', 'stand-22', 'stand 22', 'booth 22', 'стенд 22', 'биомирикс', 'biomirix', 'биомикрик', 'biomikrik'] },
  { poiId: 'booth_23', label: 'Стенд 23 · Владисарт', shortLabel: 'Стенд 23 · Владисарт', category: 'booth', boothNumber: 23, aliases: ['booth_23', 'stand-23', 'stand 23', 'booth 23', 'стенд 23', 'владисарт', 'vladisart'] },
  { poiId: 'booth_24', label: 'Стенд 24 · Биолабмикс', shortLabel: 'Стенд 24 · Биолабмикс', category: 'booth', boothNumber: 24, aliases: ['booth_24', 'stand-24', 'stand 24', 'booth 24', 'стенд 24', 'биолабмикс', 'biolabmix'] },
  { poiId: 'booth_25', label: 'Стенд 25 · Компания Пущинские Лаборатории', shortLabel: 'Стенд 25 · Пущинские Лаб.', category: 'booth', boothNumber: 25, aliases: ['booth_25', 'stand-25', 'stand 25', 'booth 25', 'стенд 25', 'компания пущинские лаборатории', 'пущинские лаборатории', 'пущинские', 'pushchino laboratories', 'pushchino'] },
  { poiId: 'booth_26', label: 'Стенд 26 · АлианБио', shortLabel: 'Стенд 26 · АлианБио', category: 'booth', boothNumber: 26, aliases: ['booth_26', 'stand-26', 'stand 26', 'booth 26', 'стенд 26', 'алианбио', 'alianbio', 'алиантбио', 'aliantbio'] },
  { poiId: 'booth_27', label: 'Стенд 27 · Гринвэн', shortLabel: 'Стенд 27 · Гринвэн', category: 'booth', boothNumber: 27, aliases: ['booth_27', 'stand-27', 'stand 27', 'booth 27', 'стенд 27', 'гринвэн', 'greenvan', 'гринвиск', 'greenvisk'] },
  { poiId: 'booth_28', label: 'Стенд 28 · Техноинфо', shortLabel: 'Стенд 28 · Техноинфо', category: 'booth', boothNumber: 28, aliases: ['booth_28', 'stand-28', 'stand 28', 'booth 28', 'стенд 28', 'техноинфо', 'technoinfo'] },
  { poiId: 'booth_29', label: 'Стенд 29 · Фармсервис', shortLabel: 'Стенд 29 · Фармсервис', category: 'booth', boothNumber: 29, aliases: ['booth_29', 'stand-29', 'stand 29', 'booth 29', 'стенд 29', 'фармсервис', 'pharmservice', 'фармасирвис', 'pharmaservice'] },
  { poiId: 'booth_30', label: 'Стенд 30 · БМК Групп', shortLabel: 'Стенд 30 · БМК Групп', category: 'booth', boothNumber: 30, aliases: ['booth_30', 'stand-30', 'stand 30', 'booth 30', 'стенд 30', 'бмк групп', 'бмк', 'bmk', 'bmk group'] },
  { poiId: 'booth_31', label: 'Стенд 31 · Информац. партнер', shortLabel: 'Стенд 31 · Медиа-партнёр', category: 'booth', boothNumber: 31, aliases: ['booth_31', 'stand-31', 'stand 31', 'booth 31', 'стенд 31', 'информац партнер', 'информационный партнер', 'информ партнер', 'медиапартнер', 'media partner', 'media partner hub', 'gxp news', 'пцр новости', 'биомолекула'] },
]);

const VENUE_POI_BY_ID = new Map();
const VENUE_POI_BY_EXACT_ALIAS = new Map();
const VENUE_POI_SUBSTRING_INDEX = [];

for (const entry of VENUE_FLOOR2_POIS) {
  VENUE_POI_BY_ID.set(entry.poiId, entry);
  const allAliases = new Set([
    normalizeVenueQuery(entry.poiId),
    normalizeVenueQuery(entry.label),
    normalizeVenueQuery(entry.shortLabel),
    ...(entry.aliases || []).map(normalizeVenueQuery),
  ]);
  for (const alias of allAliases) {
    if (!alias) continue;
    if (!VENUE_POI_BY_EXACT_ALIAS.has(alias)) VENUE_POI_BY_EXACT_ALIAS.set(alias, entry);
    if (alias.length >= 3 && !/^\d+$/.test(alias)) {
      VENUE_POI_SUBSTRING_INDEX.push({ alias, entry });
    }
  }
}
// Longest aliases first so specific names always beat generic prefixes
VENUE_POI_SUBSTRING_INDEX.sort((a, b) => b.alias.length - a.alias.length);

function formatResolvedPoi(entry, matchedBy) {
  if (!entry) return null;
  return {
    poiId: entry.poiId,
    label: entry.label,
    shortLabel: entry.shortLabel,
    category: entry.category,
    floor: 2,
    boothNumber: entry.boothNumber ?? null,
    hallNumber: entry.hallNumber ?? null,
    matchedBy,
  };
}

function matchVenueTextStrict(rawText) {
  const raw = String(rawText || '').trim();
  if (!raw) return null;

  // 1. Direct canonical ID (e.g. "hall_6", "booth_18", "partnering")
  if (VENUE_POI_BY_ID.has(raw)) return formatResolvedPoi(VENUE_POI_BY_ID.get(raw), 'id');
  const normRawId = raw.toLowerCase().replace(/-/g, '_');
  if (VENUE_POI_BY_ID.has(normRawId)) return formatResolvedPoi(VENUE_POI_BY_ID.get(normRawId), 'id');

  const q = normalizeVenueQuery(raw);
  if (!q) return null;

  // 2. Explicit booth/stand number (9..31)
  const boothMatch = /(?:^|\s)(?:стенд|stand|booth)\s*(\d{1,2})(?:\s|$)/i.exec(q);
  if (boothMatch) {
    const n = Number(boothMatch[1]);
    if (n >= 9 && n <= 31 && VENUE_POI_BY_ID.has(`booth_${n}`)) {
      return formatResolvedPoi(VENUE_POI_BY_ID.get(`booth_${n}`), 'booth_number');
    }
  }
  if (/^\d{1,2}$/.test(q)) {
    const n = Number(q);
    if (n >= 9 && n <= 31 && VENUE_POI_BY_ID.has(`booth_${n}`)) {
      return formatResolvedPoi(VENUE_POI_BY_ID.get(`booth_${n}`), 'booth_number');
    }
    if (n >= 1 && n <= 8 && VENUE_POI_BY_ID.has(`hall_${n}`)) {
      return formatResolvedPoi(VENUE_POI_BY_ID.get(`hall_${n}`), 'hall_number');
    }
  }

  // 3. Explicit hall number (1..8)
  const hallMatch = /(?:^|\s)(?:зал|hall)\s*([1-8])(?:\s|$)/i.exec(q) || /^([1-8])\s+зал\b/i.exec(q);
  if (hallMatch && VENUE_POI_BY_ID.has(`hall_${hallMatch[1]}`)) {
    return formatResolvedPoi(VENUE_POI_BY_ID.get(`hall_${hallMatch[1]}`), 'hall_number');
  }

  // 4. Exact normalized alias match
  if (VENUE_POI_BY_EXACT_ALIAS.has(q)) {
    return formatResolvedPoi(VENUE_POI_BY_EXACT_ALIAS.get(q), 'exact_alias');
  }

  // 5. Longest substring alias match (with word boundaries for short tokens <= 4 chars)
  for (const { alias, entry } of VENUE_POI_SUBSTRING_INDEX) {
    if (alias.length <= 4) {
      const padded = ` ${q} `;
      if (padded.includes(` ${alias} `)) {
        return formatResolvedPoi(entry, 'token_alias');
      }
    } else if (q.includes(alias)) {
      return formatResolvedPoi(entry, 'substring_alias');
    }
  }

  // 6. Meeting table references (e.g. "Стол 7", "Столик №3", "TABLE-12") -> Partnering zone
  if (/(?:^|\s)(?:стол(?:ик)?|table)\s*\d+/i.test(q) || /\b1\s*1\b/.test(q)) {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('partnering'), 'meeting_table');
  }

  return null;
}

export function resolveVenuePoi(locationText, kind = '') {
  let primaryText = '';
  let secondaryTitle = '';
  let effectiveKind = String(kind || '').trim().toLowerCase();
  let trackHint = '';

  if (locationText && typeof locationText === 'object') {
    if (locationText.poiId && VENUE_POI_BY_ID.has(String(locationText.poiId))) {
      return formatResolvedPoi(VENUE_POI_BY_ID.get(String(locationText.poiId)), 'id');
    }
    if (locationText.boothNumber != null || locationText.booth != null) {
      const bn = Number(locationText.boothNumber ?? locationText.booth);
      if (bn >= 9 && bn <= 31 && VENUE_POI_BY_ID.has(`booth_${bn}`)) {
        return formatResolvedPoi(VENUE_POI_BY_ID.get(`booth_${bn}`), 'booth_number');
      }
    }
    primaryText = String(locationText.location || locationText.room || locationText.zoneId || locationText.name || '').trim();
    secondaryTitle = String(locationText.title || '').trim();
    if (!effectiveKind) effectiveKind = String(locationText.kind || '').trim().toLowerCase();
    trackHint = String(locationText.track_id || locationText.track || '').trim().toLowerCase();
  } else {
    primaryText = String(locationText || '').trim();
  }

  const direct = matchVenueTextStrict(primaryText);
  if (direct) return direct;

  if (secondaryTitle) {
    const titleHit = matchVenueTextStrict(secondaryTitle);
    if (titleHit) return { ...titleHit, matchedBy: 'title_keyword' };
  }

  // Deterministic kind / track fallback (synchronized with recsys_engine.resolve_room_zone)
  const k = effectiveKind;
  if (k === 'meeting' || k === '1:1' || k === 'partnering' || k === 'table' || k === 'networking') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('partnering'), 'kind_fallback');
  }
  if (k === 'plenary' || k === 'closing' || k === 'social') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('plenary'), 'kind_fallback');
  }
  if (k === 'poster' || k === 'posters') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('poster_session'), 'kind_fallback');
  }
  if (k === 'coffee' || k === 'break' || k === 'lunch' || k === 'catering') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('coffee_break'), 'kind_fallback');
  }
  if (k === 'registration') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('kpp_1_registration'), 'kind_fallback');
  }
  if (k === 'consultations') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('consultations'), 'kind_fallback');
  }

  const track = trackHint || k;
  const trackMap = {
    biotech: 'hall_5',
    delivery: 'hall_4',
    'small-molecules': 'hall_1',
    small_molecules: 'hall_1',
    partners: 'hall_6',
  };
  if (trackMap[track]) {
    return formatResolvedPoi(VENUE_POI_BY_ID.get(trackMap[track]), 'track_fallback');
  }
  if (k === 'session' || k === 'discussion' || k === 'seminar') {
    return formatResolvedPoi(VENUE_POI_BY_ID.get('hall_3'), 'session_fallback');
  }

  return null;
}

if (typeof window !== 'undefined') {
  window.SBSResolveVenuePoi = resolveVenuePoi;
}

// ---------------------------------------------------------------------------
// Global Theme & Language State (Reactive across all mounted modules)
// ---------------------------------------------------------------------------

const langListeners = new Set();
const themeListeners = new Set();

function safeStorageGet(key, fallback = '') {
  try {
    return typeof localStorage !== 'undefined' ? (localStorage.getItem(key) || fallback) : fallback;
  } catch {
    return fallback;
  }
}

function safeStorageSet(key, value) {
  try {
    if (typeof localStorage !== 'undefined') localStorage.setItem(key, value);
  } catch { /* Private mode */ }
}

let currentLanguage = safeStorageGet(LANG_KEY, 'ru') === 'en' ? 'en' : 'ru';
let currentThemeMode = safeStorageGet(THEME_KEY, 'light');

export function getLanguage() {
  return currentLanguage;
}

export function setLanguage(lang) {
  const next = lang === 'en' ? 'en' : 'ru';
  currentLanguage = next;
  safeStorageSet(LANG_KEY, next);
  if (typeof document !== 'undefined') {
    document.documentElement.lang = next;
    document.dispatchEvent(new CustomEvent('sbs:language-change', { detail: { language: next } }));
  }
  for (const fn of langListeners) {
    try { fn(next); } catch { /* isolate */ }
  }
  return next;
}

export function getTheme() {
  if (currentThemeMode === 'dark' || currentThemeMode === 'light') return currentThemeMode;
  if (typeof window !== 'undefined' && window.matchMedia) {
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  return 'light';
}

export function setTheme(mode) {
  const normalized = ['light', 'dark', 'system'].includes(mode) ? mode : 'light';
  currentThemeMode = normalized;
  safeStorageSet(THEME_KEY, normalized);
  const resolved = getTheme();
  if (typeof document !== 'undefined') {
    document.documentElement.setAttribute('data-theme', normalized === 'system' ? 'system' : resolved);
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', resolved === 'dark' ? '#0F161D' : '#eeecf3');
    document.dispatchEvent(new CustomEvent('sbs:theme-change', { detail: { mode: normalized, resolved } }));
  }
  for (const fn of themeListeners) {
    try { fn(resolved, normalized); } catch { /* isolate */ }
  }
  return resolved;
}

// Apply saved dark theme immediately on load without altering default light layout
if (typeof document !== 'undefined' && currentThemeMode === 'dark') {
  setTheme('dark');
}

function tr(ru, en, lang = currentLanguage) {
  return lang === 'en' ? en : ru;
}

// ---------------------------------------------------------------------------
// Safe DOM Builder (Zero inline handlers, Zero innerHTML, Zero inline styles)
// ---------------------------------------------------------------------------

function h(tag, attrs = null, ...children) {
  const el = document.createElement(tag);
  if (attrs) {
    for (const [k, v] of Object.entries(attrs)) {
      if (v === undefined || v === null || v === false) continue;
      if (k === 'class') {
        el.className = v;
      } else if (k === 'dataset' && typeof v === 'object') {
        for (const [dk, dv] of Object.entries(v)) {
          if (dv !== undefined && dv !== null) el.dataset[dk] = String(dv);
        }
      } else if (k === 'checked' || k === 'disabled' || k === 'hidden' || k === 'readOnly' || k === 'required') {
        el[k] = Boolean(v);
      } else if (k === 'value') {
        el.value = String(v);
      } else {
        el.setAttribute(k, v === true ? '' : String(v));
      }
    }
  }
  for (const child of children.flat(2)) {
    if (child === null || child === undefined || child === false) continue;
    el.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return el;
}

function createStarSvg() {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 40 40');
  svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS(ns, 'path');
  path.setAttribute('d', STAR_SVG_PATH);
  svg.append(path);
  return svg;
}

export function createRoutePinSvg(cls = 'mss-route-pill-icon') {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('class', cls);
  svg.setAttribute('aria-hidden', 'true');
  const p = document.createElementNS(ns, 'path');
  p.setAttribute('d', 'M6 19a3 3 0 1 0 0-6 3 3 0 0 0 0 6Zm0 0V9a4 4 0 0 1 8 0v6a4 4 0 0 0 4 4');
  p.setAttribute('fill', 'none');
  p.setAttribute('stroke', 'currentColor');
  p.setAttribute('stroke-width', '2.2');
  p.setAttribute('stroke-linecap', 'round');
  p.setAttribute('stroke-linejoin', 'round');
  const c = document.createElementNS(ns, 'circle');
  c.setAttribute('cx', '18');
  c.setAttribute('cy', '6');
  c.setAttribute('r', '2.5');
  c.setAttribute('fill', 'currentColor');
  svg.append(p, c);
  return svg;
}

function initialsOf(name) {
  const parts = String(name || '?').trim().split(/\s+/).filter(Boolean);
  if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
  return (parts[0] || '?').slice(0, 2).toUpperCase();
}

// ---------------------------------------------------------------------------
// Canonical Domain Data (4-Step Micro-Onboarding, Default Demos, Booths 9-31)
// ---------------------------------------------------------------------------

export const ONBOARDING_SCHEMA = Object.freeze({
  roles: [
    { id: 'pharma', ru: 'Pharma / Корпоративный BD', en: 'Pharma / Corporate BD' },
    { id: 'startup', ru: 'Биотех-стартап / Актив', en: 'Biotech Startup / Asset Owner' },
    { id: 'investor', ru: 'Инвестор / VC / CVC', en: 'Investor / VC / CVC' },
    { id: 'academia', ru: 'Академия / Учёный / Карьера', en: 'Academia / Scientist / Career' },
    { id: 'cro_cdmo', ru: 'CRO / CDMO / Сервис', en: 'CRO / CDMO / Service Provider' },
  ],
  goalsByRole: {
    pharma: [
      { id: 'in_licensing', ru: 'In-licensing / Покупка актива', en: 'In-licensing / Asset scouting' },
      { id: 'co_dev', ru: 'Со-разработка и R&D-пилоты', en: 'Co-development & R&D pilots' },
      { id: 'outsource_cro_cdmo', ru: 'Поиск CRO / CDMO', en: 'Find CRO / CDMO partner' },
      { id: 'hiring_offer', ru: 'Найм и менторство талантов', en: 'Hiring & R&D talent' },
    ],
    startup: [
      { id: 'out_licensing', ru: 'Out-licensing / Партнёрство', en: 'Out-licensing / Pharma partnering' },
      { id: 'fundraising', ru: 'Привлечение инвестиций', en: 'Fundraising (Seed–Series B)' },
      { id: 'outsource_cro_cdmo', ru: 'Поиск CRO / CDMO', en: 'Outsource CRO / CDMO' },
      { id: 'hiring_offer', ru: 'Найм в R&D-команду', en: 'Hiring R&D team' },
    ],
    investor: [
      { id: 'invest_deploy', ru: 'Deal flow (Seed–Series A)', en: 'Deal flow (Seed–Series A)' },
      { id: 'in_licensing', ru: 'Series B+ / Поздние активы', en: 'Series B+ / Late-stage assets' },
      { id: 'co_dev', ru: 'Со-инвестиции / Синдикаты', en: 'Co-investment / Syndicates' },
      { id: 'out_licensing', ru: 'Трансфер технологий / TTO', en: 'Tech transfer / Spinouts' },
    ],
    academia: [
      { id: 'out_licensing', ru: 'Лицензирование IP / Спинаут', en: 'IP licensing / Spinout (TTO)' },
      { id: 'co_dev', ru: 'Гранты и заказное R&D', en: 'Grants & sponsored R&D' },
      { id: 'job_seeking', ru: 'Работа / Постдок / Стажировка', en: 'Job / Postdoc / Internship' },
      { id: 'mentorship_seek', ru: 'Менторство и коллаборации', en: 'Mentorship & peer exchange' },
    ],
    cro_cdmo: [
      { id: 'offer_cro_cdmo', ru: 'Предлагаю доклинику / GLP', en: 'Offer preclinical / GLP' },
      { id: 'co_dev', ru: 'GMP-производство и масштаб', en: 'GMP manufacturing & scale-up' },
      { id: 'out_licensing', ru: 'Биоаналитика и регуляторика', en: 'Bioanalytics & regulatory' },
      { id: 'networking', ru: 'Поиск заказчиков-спонсоров', en: 'Meet biotech sponsors' },
    ],
  },
  stagesByTrack: {
    deal: [
      { id: 'discovery', ru: 'Discovery / Target ID', en: 'Discovery / Target ID' },
      { id: 'preclinical', ru: 'Доклиника / IND-enabling', en: 'Preclinical / IND-enabling' },
      { id: 'clinical_1_2', ru: 'КИ Phase I–II', en: 'Clinical Phase I–II' },
      { id: 'clinical_3_gmp', ru: 'КИ Phase III+ / Коммерция / GMP', en: 'Phase III+ / Commercial / GMP' },
    ],
    career: [
      { id: 'student_phd', ru: 'Студент / Аспирант (PhD)', en: 'Student / PhD Candidate' },
      { id: 'postdoc_junior', ru: 'Постдок / Младший специалист', en: 'Postdoc / Junior Scientist' },
      { id: 'senior_pi', ru: 'Ведущий учёный / PI', en: 'Senior Scientist / PI' },
      { id: 'tto_transfer', ru: 'TTO / Трансфер технологий', en: 'TTO / Tech Transfer' },
    ],
  },
  modalities: [
    { id: 'small_molecules', ru: 'Малые молекулы', en: 'Small Molecules' },
    { id: 'biologics_adc', ru: 'Биопрепараты (mAbs / ADC)', en: 'Biologics (mAbs / ADC)' },
    { id: 'cell_gene', ru: 'Клеточная и генная терапия', en: 'Cell & Gene Therapy' },
    { id: 'rna_mrna', ru: 'РНК / мРНК и LNP', en: 'RNA / mRNA & LNP' },
    { id: 'ai_diagnostics', ru: 'Диагностика / AI-Bio', en: 'Diagnostics / AI-Bio' },
    { id: 'gmp_cdmo', ru: 'GMP / Производство', en: 'GMP / Manufacturing' },
  ],
  therapeuticAreas: [
    { id: 'oncology', ru: 'Онкология', en: 'Oncology' },
    { id: 'immunology', ru: 'Иммунология / I&I', en: 'Immunology / I&I' },
    { id: 'cns', ru: 'ЦНС / Нейро', en: 'CNS / Neuro' },
    { id: 'rare_orphan', ru: 'Орфанные болезни', en: 'Rare / Orphan' },
    { id: 'metabolic_infectious', ru: 'Метаболика / Инфекции', en: 'Metabolic / Infectious' },
    { id: 'platform_agnostic', ru: 'Платформенный фокус', en: 'Platform-agnostic' },
  ],
});

/**
 * All 23 official Sirius.Biotech Booths 9-31 synchronized with MapVenueData.kt.
 */
export const PARTNERS_BOOTHS_9_31 = Object.freeze([
  { id: 'stand-9', booth: 9, zoneId: 'stand-9', name: 'ТД ХИММЕД', nameEn: 'TD Chimmed', category: 'lab_equip', tags: ['Лабораторное оборудование', 'Реагенты', 'GMP'], descriptionRu: 'Комплексное оснащение биофармацевтических лабораторий, химические реактивы и аналитические приборы.', descriptionEn: 'Integrated biopharma laboratory equipment, reagents and analytical instrumentation.' },
  { id: 'stand-10', booth: 10, zoneId: 'stand-10', name: 'Епитопе', nameEn: 'Epitope', category: 'reagents', tags: ['Антитела', 'Биоаналитика', 'IVD'], descriptionRu: 'Разработка и поставка рекомбинантных белков, антител и диагностических реагентов.', descriptionEn: 'Recombinant proteins, antibodies and diagnostic assay reagents.' },
  { id: 'stand-11', booth: 11, zoneId: 'stand-11', name: 'Компания Хеликон', nameEn: 'Helicon Company', category: 'lab_equip', tags: ['ПЦР / NGS', 'Молекулярная биология', 'Оборудование'], descriptionRu: 'Оборудование и расходные материалы для молекулярной и клеточной биологии, биобанкинга.', descriptionEn: 'Molecular and cell biology instruments, NGS workflows and consumables.' },
  { id: 'stand-12', booth: 12, zoneId: 'stand-12', name: 'ДИАЭМ', nameEn: 'Dia-M', category: 'lab_equip', tags: ['Биореакторы', 'Хроматография', 'QC'], descriptionRu: 'Поставка биотехнологического оборудования, хроматографических систем и микроскопии.', descriptionEn: 'Biotech lab systems, chromatography, bioreactors and microscopy.' },
  { id: 'stand-13', booth: 13, zoneId: 'stand-13', name: 'BioEngine', nameEn: 'BioEngine', category: 'reagents', tags: ['Культуральные среды', 'CHO', 'Масштабирование'], descriptionRu: 'Бессывороточные среды для культивирования клеточных линий и масштабирования биопроцессов.', descriptionEn: 'Serum-free cell culture media and upstream bioprocess optimization.' },
  { id: 'stand-14', booth: 14, zoneId: 'stand-14', name: 'Озон фармацевтика / Мабскейл', nameEn: 'Ozon Pharma / Mabscale', category: 'biopharma', tags: ['mAbs / Биосимиляры', 'GMP', 'Онкология'], descriptionRu: 'Разработка и промышленное производство моноклональных антител и инновационных биопрепаратов.', descriptionEn: 'Development and commercial GMP manufacturing of mAbs and biologics.' },
  { id: 'stand-15', booth: 15, zoneId: 'stand-15', name: 'Физлабприбор', nameEn: 'Fizlabpribor', category: 'lab_equip', tags: ['LC-MS/MS', 'ВЭЖХ', 'Биоаналитика'], descriptionRu: 'Аналитическое оборудование для ВЭЖХ, масс-спектрометрии и контроля качества субстанций.', descriptionEn: 'HPLC, mass spectrometry and pharmaceutical QC analytical instrumentation.' },
  { id: 'stand-16', booth: 16, zoneId: 'stand-16', name: 'Лакока', nameEn: 'Lakoka', category: 'reagents', tags: ['Синтез', 'Расходные материалы', 'R&D'], descriptionRu: 'Специализированные реактивы и расходные материалы для R&D и доклинических лабораторий.', descriptionEn: 'Specialty laboratory consumables and R&D biochemical reagents.' },
  { id: 'stand-17', booth: 17, zoneId: 'stand-17', name: 'Артбиолент', nameEn: 'Artbiolent', category: 'rd_cro', tags: ['Вирусные векторы', 'Клеточная терапия', 'R&D'], descriptionRu: 'Контрактная разработка лентивирусных и AAV-платформ для генной и клеточной терапии.', descriptionEn: 'Contract R&D for lentiviral and AAV platforms in cell and gene therapy.' },
  { id: 'stand-18', booth: 18, zoneId: 'stand-18', name: 'АстраЗенека', nameEn: 'AstraZeneca', category: 'biopharma', tags: ['Онкология', 'In-licensing', 'КИ Phase I–III'], descriptionRu: 'Глобальная биофармацевтическая компания: научный скаутинг, партнёрства в онкологии, I&I и орфанных болезнях.', descriptionEn: 'Global biopharma partner: R&D scouting, oncology, immunology and rare disease partnering.' },
  { id: 'stand-19', booth: 19, zoneId: 'stand-19', name: 'Генериум', nameEn: 'Generium', category: 'biopharma', tags: ['Орфанные болезни', 'Биопрепараты', 'CDMO'], descriptionRu: 'Полный цикл разработки и производства оригинальных биотехнологических и орфанных препаратов.', descriptionEn: 'Full-cycle R&D and GMP manufacturing of innovative biologics and orphan drugs.' },
  { id: 'stand-20', booth: 20, zoneId: 'stand-20', name: 'Биолаф', nameEn: 'Biolaf', category: 'reagents', tags: ['Биопроцессы', 'Ферментация', 'Реагенты'], descriptionRu: 'Решения и реагенты для апстрим/даунстрим биопроцессов и белковой очистки.', descriptionEn: 'Upstream/downstream bioprocessing reagents and purification solutions.' },
  { id: 'stand-21', booth: 21, zoneId: 'stand-21', name: 'НИИ ХимРар', nameEn: 'ChemRar Research Institute', category: 'rd_cro', tags: ['Малые молекулы', 'Доклиника GLP', 'Медхимия'], descriptionRu: 'Интегрированный центр доклинической разработки, медхимии, DMPK и контрактных исследований.', descriptionEn: 'Integrated medicinal chemistry, DMPK and GLP preclinical CRO center.' },
  { id: 'stand-22', booth: 22, zoneId: 'stand-22', name: 'Биомикрик', nameEn: 'Biomikrik', category: 'rd_cro', tags: ['Органоиды', 'Микрофлюидика', 'Скрининг'], descriptionRu: 'Органоидные и микрофлюидные тест-системы для доклинической оценки эффективности кандидатов.', descriptionEn: 'Organoid and microfluidic assay platforms for preclinical candidate testing.' },
  { id: 'stand-23', booth: 23, zoneId: 'stand-23', name: 'Владисарт', nameEn: 'Vladisart', category: 'lab_equip', tags: ['Фильтрация', 'TFF', 'GMP'], descriptionRu: 'Мембранные технологии, стерилизующая фильтрация и системы тангенциальной фильтрации (TFF).', descriptionEn: 'Membrane filtration, sterile filters and tangential flow filtration (TFF) systems.' },
  { id: 'stand-24', booth: 24, zoneId: 'stand-24', name: 'Биолабмикс', nameEn: 'Biolabmix', category: 'reagents', tags: ['мРНК / Ферменты', 'Олигонуклеотиды', 'ПЦР'], descriptionRu: 'Производство ферментов, наборов для синтеза мРНК, ПЦР и молекулярной диагностики.', descriptionEn: 'Enzymes, IVT mRNA synthesis kits, oligonucleotides and molecular biology reagents.' },
  { id: 'stand-25', booth: 25, zoneId: 'stand-25', name: 'Компания Пущинские Лаборатории', nameEn: 'Pushchino Laboratories', category: 'rd_cro', tags: ['Доклиника', 'Биоаналитика', 'Токсикология'], descriptionRu: 'Доклинические исследования, биоаналитика и разработка аналитических методик по GLP.', descriptionEn: 'GLP preclinical studies, toxicology and bioanalytical method validation.' },
  { id: 'stand-26', booth: 26, zoneId: 'stand-26', name: 'Алиантбио', nameEn: 'AliantBio', category: 'biopharma', tags: ['Биопрепараты', 'Формуляция', 'Партнёрство'], descriptionRu: 'Разработка инновационных биотехнологических субстанций и готовых лекарственных форм.', descriptionEn: 'Innovative biologic drug substances and formulation development.' },
  { id: 'stand-27', booth: 27, zoneId: 'stand-27', name: 'Гринвиск', nameEn: 'Greenvisk', category: 'reagents', tags: ['Полимеры', 'Наночастицы', 'Доставка'], descriptionRu: 'Функциональные полимеры и вспомогательные вещества для систем адресной доставки лекарств.', descriptionEn: 'Functional polymers and excipients for targeted drug delivery systems.' },
  { id: 'stand-28', booth: 28, zoneId: 'stand-28', name: 'Техноинфо', nameEn: 'Technoinfo', category: 'lab_equip', tags: ['Микроскопия', 'Спектроскопия', 'Аналитика'], descriptionRu: 'Высокоточное научно-исследовательское оборудование для структурной биологии и анализа.', descriptionEn: 'High-precision analytical and imaging instruments for life sciences.' },
  { id: 'stand-29', booth: 29, zoneId: 'stand-29', name: 'Фармасирвис', nameEn: 'Pharmaservice', category: 'rd_cro', tags: ['КИ / CRO', 'Регуляторика', 'CTD'], descriptionRu: 'Организация клинических исследований I–IV фаз, биостатистика и регистрация препаратов.', descriptionEn: 'Phase I-IV clinical trials CRO, biostatistics and CTD regulatory submissions.' },
  { id: 'stand-30', booth: 30, zoneId: 'stand-30', name: 'БМК Групп', nameEn: 'BMK Group', category: 'biopharma', tags: ['Биопроизводство', 'Инжиниринг', 'GMP'], descriptionRu: 'Инжиниринг чистых помещений, биофармацевтические линии и валидация GMP-площадок.', descriptionEn: 'Cleanroom engineering, biopharma manufacturing lines and GMP validation.' },
  { id: 'stand-31', booth: 31, zoneId: 'stand-31', name: 'Информ. партнер', nameEn: 'Media Partner Hub', category: 'media', tags: ['GxP News', 'ПЦР.Новости', 'Биомолекула'], descriptionRu: 'Объединённый медиа-стенд информационных партнёров саммита: интервью со спикерами и пресс-подходы.', descriptionEn: 'Official media partner booth (GxP News, PCR.News, Biomolecula): press interviews and coverage.' },
]);

const DEFAULT_CANDIDATES = [
  {
    id: 'demo-pharma-1',
    name: 'Елена Соколова',
    role: 'pharma',
    position: 'Директор по BD и in-licensing',
    company: 'Генериум',
    goals: ['in_licensing', 'co_dev'],
    stages: ['preclinical', 'clinical_1_2'],
    modalities: ['biologics_adc', 'rna_mrna'],
    therapeuticAreas: ['oncology', 'rare_orphan'],
    sessions: ['мРНК-платформы: от R&D к клинике'],
    slotOverlapCount: 5,
    responseRate: 0.88,
    pendingInvites: 2,
    inviteCap: 8,
  },
  {
    id: 'demo-vc-1',
    name: 'Алексей Громов',
    role: 'investor',
    position: 'Инвестиционный партнёр',
    company: 'БиоТех Капитал Венчурс',
    goals: ['invest_deploy'],
    stages: ['preclinical', 'clinical_1_2'],
    modalities: ['biologics_adc', 'cell_gene', 'ai_diagnostics'],
    therapeuticAreas: ['oncology', 'platform_agnostic'],
    sessions: ['Венчурные инвестиции в биотех 2027'],
    slotOverlapCount: 4,
    responseRate: 0.79,
    pendingInvites: 4,
    inviteCap: 8,
  },
  {
    id: 'demo-cro-1',
    name: 'Дмитрий Волков',
    role: 'cro_cdmo',
    position: 'Руководитель доклиники GLP/GMP',
    company: 'НИИ ХимРар',
    goals: ['offer_cro_cdmo'],
    stages: ['preclinical', 'clinical_1_2'],
    modalities: ['small_molecules', 'rna_mrna', 'gmp_cdmo'],
    therapeuticAreas: ['oncology', 'platform_agnostic'],
    sessions: ['мРНК-платформы: от R&D к клинике'],
    slotOverlapCount: 6,
    responseRate: 0.92,
    pendingInvites: 1,
    inviteCap: 8,
  },
  {
    id: 'demo-startup-1',
    name: 'Ксения Лебедева',
    role: 'startup',
    position: 'Сооснователь, Head of R&D',
    company: 'Антелика Терапьютикс',
    goals: ['fundraising', 'out_licensing'],
    stages: ['preclinical'],
    modalities: ['biologics_adc'],
    therapeuticAreas: ['oncology'],
    sessions: ['Онкоантитела нового поколения'],
    slotOverlapCount: 5,
    responseRate: 0.86,
    pendingInvites: 2,
    inviteCap: 8,
  },
  {
    id: 'demo-acad-1',
    name: 'Роман Ковалёв',
    role: 'academia',
    position: 'Руководитель лаборатории генной терапии',
    company: 'Университет «Сириус»',
    goals: ['co_dev', 'out_licensing', 'hiring_offer'],
    stages: ['discovery', 'preclinical'],
    modalities: ['cell_gene', 'rna_mrna'],
    therapeuticAreas: ['rare_orphan', 'cns'],
    sessions: ['мРНК-платформы: от R&D к клинике'],
    slotOverlapCount: 4,
    responseRate: 0.84,
    pendingInvites: 1,
    inviteCap: 8,
  },
];

const DEFAULT_POLLS = [
  {
    id: 'poll-plenary-modality',
    titleRu: 'Какая модальность покажет наибольший прорыв в КИ в 2027–2029?',
    titleEn: 'Which modality will deliver the biggest clinical breakthrough in 2027–2029?',
    sessionRu: 'Пленарное заседание · Зал «Атом»',
    sessionEn: 'Plenary Session · Atom Hall',
    multi: false,
    options: [
      { id: 'opt-adc', ru: 'Конъюгаты антитело-лекарство (ADC)', en: 'Antibody-Drug Conjugates (ADC)', votes: 68 },
      { id: 'opt-mrna', ru: 'мРНК и липидные наночастицы (LNP)', en: 'mRNA & Lipid Nanoparticles (LNP)', votes: 54 },
      { id: 'opt-cgt', ru: 'Клеточная и генная терапия (CAR-T / AAV)', en: 'Cell & Gene Therapy (CAR-T / AAV)', votes: 49 },
      { id: 'opt-ai', ru: 'AI-дизайн малых молекул / PROTAC', en: 'AI-designed Small Molecules / PROTAC', votes: 37 },
    ],
  },
  {
    id: 'poll-partnering-bottleneck',
    titleRu: 'Главный барьер перехода от доклиники к Phase I в РФ?',
    titleEn: 'Main bottleneck transitioning from Preclinical to Phase I?',
    sessionRu: 'Трек «Партнёрские сессии» · Зал «Лиганд»',
    sessionEn: 'Partnering Track · Ligand Hall',
    multi: false,
    options: [
      { id: 'opt-gmp', ru: 'Доступность GMP-масштабирования (CDMO)', en: 'GMP scale-up capacity (CDMO)', votes: 44 },
      { id: 'opt-vc', ru: 'Финансирование IND-enabling / Seed+', en: 'IND-enabling / Seed+ funding', votes: 52 },
      { id: 'opt-reg', ru: 'Регуляторное досье и доклинические модели', en: 'Regulatory dossier & GLP models', votes: 29 },
    ],
  },
];

// ---------------------------------------------------------------------------
// Pure JS ISO/IEC 18004 QR Code Matrix Generator (Byte Mode, ECC Level M, V1-V10)
// Zero external dependencies, zero eval, zero WASM.
// ---------------------------------------------------------------------------

const QR_VERSION_M_SPECS = [
  null,
  // [size, totalDataBytes, eccPerBlock, numBlocksGroup1, dataPerBlockG1, numBlocksGroup2, dataPerBlockG2, alignCenters]
  [21, 16, 10, 1, 16, 0, 0, []],
  [25, 28, 16, 1, 28, 0, 0, [6, 18]],
  [29, 44, 26, 1, 44, 0, 0, [6, 22]],
  [33, 64, 18, 2, 32, 0, 0, [6, 26]],
  [37, 86, 24, 2, 43, 0, 0, [6, 30]],
  [41, 108, 16, 4, 27, 0, 0, [6, 34]],
  [45, 124, 18, 4, 31, 0, 0, [6, 22, 38]],
  [49, 154, 22, 2, 38, 2, 39, [6, 24, 42]],
  [53, 182, 22, 3, 36, 2, 37, [6, 26, 46]],
  [57, 216, 26, 4, 43, 1, 44, [6, 28, 50]],
];

const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
})();

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(degree) {
  let poly = new Uint8Array([1]);
  for (let i = 0; i < degree; i++) {
    const next = new Uint8Array(poly.length + 1);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

function rsEncodeBlock(data, eccLen) {
  const gen = rsGeneratorPoly(eccLen);
  const rem = new Uint8Array(eccLen);
  for (let i = 0; i < data.length; i++) {
    const factor = data[i] ^ rem[0];
    for (let j = 0; j < eccLen - 1; j++) {
      rem[j] = rem[j + 1] ^ gfMul(gen[j + 1], factor);
    }
    rem[eccLen - 1] = gfMul(gen[eccLen], factor);
  }
  return rem;
}

function bchFormatBits(eccBits, maskPattern) {
  const data = (eccBits << 3) | maskPattern;
  let rem = data << 10;
  for (let i = 14; i >= 10; i--) {
    if ((rem >> i) & 1) rem ^= 0x537 << (i - 10);
  }
  return ((data << 10) | rem) ^ 0x5412;
}

function bchVersionBits(version) {
  let rem = version << 12;
  for (let i = 17; i >= 12; i--) {
    if ((rem >> i) & 1) rem ^= 0x1f25 << (i - 12);
  }
  return (version << 12) | rem;
}

export function generateQrMatrix(text) {
  const bytes = new TextEncoder().encode(String(text || ''));
  let version = 1;
  for (let v = 1; v <= 10; v++) {
    const cap = QR_VERSION_M_SPECS[v][1];
    const headerBytes = v >= 10 ? 3 : 2;
    if (bytes.length + headerBytes <= cap) {
      version = v;
      break;
    }
    if (v === 10) version = 10;
  }

  const spec = QR_VERSION_M_SPECS[version];
  const [size, dataCap, eccPerBlock, g1Count, g1Len, g2Count, g2Len, alignCenters] = spec;
  const maxPayload = Math.max(0, dataCap - (version >= 10 ? 3 : 2));
  const payload = bytes.length > maxPayload ? bytes.subarray(0, maxPayload) : bytes;

  // Build bit buffer: Mode 0100 (Byte), length (8 or 16 bits), payload, terminator, pad bytes
  const bits = [];
  const pushBits = (val, len) => {
    for (let i = len - 1; i >= 0; i--) bits.push((val >> i) & 1);
  };
  pushBits(0b0100, 4);
  pushBits(payload.length, version >= 10 ? 16 : 8);
  for (let i = 0; i < payload.length; i++) pushBits(payload[i], 8);
  const maxBits = dataCap * 8;
  for (let i = 0; i < 4 && bits.length < maxBits; i++) bits.push(0);
  while (bits.length % 8 !== 0) bits.push(0);

  const codewords = new Uint8Array(dataCap);
  let cwIdx = 0;
  for (let i = 0; i < bits.length; i += 8) {
    let b = 0;
    for (let j = 0; j < 8; j++) b = (b << 1) | bits[i + j];
    codewords[cwIdx++] = b;
  }
  const padBytes = [0xec, 0x11];
  for (let p = 0; cwIdx < dataCap; p++) codewords[cwIdx++] = padBytes[p & 1];

  // Split into RS blocks & interleave
  const dataBlocks = [];
  const eccBlocks = [];
  let cursor = 0;
  for (let i = 0; i < g1Count; i++) {
    const blk = codewords.subarray(cursor, cursor + g1Len);
    cursor += g1Len;
    dataBlocks.push(blk);
    eccBlocks.push(rsEncodeBlock(blk, eccPerBlock));
  }
  for (let i = 0; i < g2Count; i++) {
    const blk = codewords.subarray(cursor, cursor + g2Len);
    cursor += g2Len;
    dataBlocks.push(blk);
    eccBlocks.push(rsEncodeBlock(blk, eccPerBlock));
  }

  const stream = [];
  const maxDataBlock = Math.max(g1Len, g2Len);
  for (let i = 0; i < maxDataBlock; i++) {
    for (const blk of dataBlocks) if (i < blk.length) stream.push(blk[i]);
  }
  for (let i = 0; i < eccPerBlock; i++) {
    for (const blk of eccBlocks) stream.push(blk[i]);
  }

  // Allocate matrix & function mask
  const mod = Array.from({ length: size }, () => new Int8Array(size));
  const isFunc = Array.from({ length: size }, () => new Uint8Array(size));

  const setFunc = (r, c, dark) => {
    if (r < 0 || c < 0 || r >= size || c >= size) return;
    mod[r][c] = dark ? 1 : 0;
    isFunc[r][c] = 1;
  };

  // Finder patterns + separators
  const drawFinder = (tr0, tc0) => {
    for (let dr = -1; dr <= 7; dr++) {
      for (let dc = -1; dc <= 7; dc++) {
        const r = tr0 + dr;
        const c = tc0 + dc;
        if (r < 0 || c < 0 || r >= size || c >= size) continue;
        const inOuter = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
        const onBorder = dr === 0 || dr === 6 || dc === 0 || dc === 6;
        const inInner = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
        setFunc(r, c, inOuter && (onBorder || inInner));
      }
    }
  };
  drawFinder(0, 0);
  drawFinder(0, size - 7);
  drawFinder(size - 7, 0);

  // Timing patterns
  for (let i = 8; i < size - 8; i++) {
    setFunc(6, i, (i & 1) === 0);
    setFunc(i, 6, (i & 1) === 0);
  }

  // Alignment patterns
  for (const r of alignCenters) {
    for (const c of alignCenters) {
      if ((r === 6 && c === 6) || (r === 6 && c === size - 7) || (r === size - 7 && c === 6)) continue;
      for (let dr = -2; dr <= 2; dr++) {
        for (let dc = -2; dc <= 2; dc++) {
          const dark = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
          setFunc(r + dr, c + dc, dark);
        }
      }
    }
  }

  // Reserve format info + dark module
  for (let i = 0; i <= 8; i++) {
    if (i !== 6) {
      setFunc(8, i, false);
      setFunc(i, 8, false);
    }
  }
  for (let i = 0; i < 8; i++) setFunc(8, size - 1 - i, false);
  for (let i = 0; i < 7; i++) setFunc(size - 1 - i, 8, false);
  setFunc(size - 8, 8, true);

  // Version info for V >= 7
  if (version >= 7) {
    const vBits = bchVersionBits(version);
    for (let i = 0; i < 18; i++) {
      const bit = ((vBits >> i) & 1) === 1;
      const a = Math.floor(i / 3);
      const b = size - 11 + (i % 3);
      setFunc(a, b, bit);
      setFunc(b, a, bit);
    }
  }

  // Place data bits in upward/downward zigzag columns
  let bitIndex = 0;
  const totalStreamBits = stream.length * 8;
  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    const upward = (((size - 1 - right) >> 1) & 1) === 0;
    for (let vert = 0; vert < size; vert++) {
      const r = upward ? size - 1 - vert : vert;
      for (let j = 0; j < 2; j++) {
        const c = right - j;
        if (isFunc[r][c]) continue;
        let dark = 0;
        if (bitIndex < totalStreamBits) {
          dark = (stream[bitIndex >> 3] >> (7 - (bitIndex & 7))) & 1;
          bitIndex++;
        }
        mod[r][c] = dark;
      }
    }
  }

  // Select mask 0..7 minimizing balance + run penalty
  const maskPred = [
    (r, c) => ((r + c) & 1) === 0,
    (r) => (r & 1) === 0,
    (_, c) => c % 3 === 0,
    (r, c) => (r + c) % 3 === 0,
    (r, c) => ((Math.floor(r / 2) + Math.floor(c / 3)) & 1) === 0,
    (r, c) => ((r * c) & 1) + ((r * c) % 3) === 0,
    (r, c) => ((((r * c) & 1) + ((r * c) % 3)) & 1) === 0,
    (r, c) => ((((r + c) & 1) + ((r * c) % 3)) & 1) === 0,
  ];

  let bestMask = 0;
  let bestPenalty = Infinity;
  let bestGrid = null;

  for (let m = 0; m < 8; m++) {
    const grid = mod.map(row => new Uint8Array(row));
    const pred = maskPred[m];
    let darkCount = 0;
    for (let r = 0; r < size; r++) {
      for (let c = 0; c < size; c++) {
        if (!isFunc[r][c] && pred(r, c)) grid[r][c] ^= 1;
        if (grid[r][c]) darkCount++;
      }
    }
    // Write format info (ECC M = 0b00)
    const fBits = bchFormatBits(0b00, m);
    for (let i = 0; i <= 5; i++) grid[8][i] = (fBits >> (14 - i)) & 1;
    grid[8][7] = (fBits >> 8) & 1;
    grid[8][8] = (fBits >> 7) & 1;
    grid[7][8] = (fBits >> 6) & 1;
    for (let i = 0; i < 6; i++) grid[5 - i][8] = (fBits >> (5 - i)) & 1;
    for (let i = 0; i < 8; i++) grid[8][size - 1 - i] = (fBits >> i) & 1;
    for (let i = 0; i < 7; i++) grid[size - 7 + i][8] = (fBits >> (14 - i)) & 1;

    // Evaluate penalty (runs + 2x2 blocks + balance)
    let penalty = Math.abs(Math.floor((darkCount * 100) / (size * size) - 50)) * 2;
    for (let r = 0; r < size; r++) {
      let run = 1;
      for (let c = 1; c < size; c++) {
        if (grid[r][c] === grid[r][c - 1]) {
          run++;
          if (run === 5) penalty += 3;
          else if (run > 5) penalty += 1;
        } else run = 1;
      }
    }
    for (let c = 0; c < size; c++) {
      let run = 1;
      for (let r = 1; r < size; r++) {
        if (grid[r][c] === grid[r - 1][c]) {
          run++;
          if (run === 5) penalty += 3;
          else if (run > 5) penalty += 1;
        } else run = 1;
      }
    }
    for (let r = 0; r < size - 1; r++) {
      for (let c = 0; c < size - 1; c++) {
        const v = grid[r][c];
        if (v === grid[r][c + 1] && v === grid[r + 1][c] && v === grid[r + 1][c + 1]) penalty += 3;
      }
    }
    if (penalty < bestPenalty) {
      bestPenalty = penalty;
      bestMask = m;
      bestGrid = grid;
    }
  }

  return { size, version, mask: bestMask, grid: bestGrid };
}

export function renderQrToCanvas(canvas, text, { pixelSize = 240, quietModules = 4 } = {}) {
  const { size, grid } = generateQrMatrix(text);
  const totalModules = size + quietModules * 2;
  const scale = Math.max(2, Math.floor(pixelSize / totalModules));
  const actualPx = totalModules * scale;

  canvas.width = actualPx;
  canvas.height = actualPx;
  const ctx = canvas.getContext('2d');
  if (!ctx) return { size, actualPx };

  // Strict white quiet zone even in Dark Mode so mobile cameras always scan reliably
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, actualPx, actualPx);
  ctx.fillStyle = '#0f1719';
  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) {
      if (grid[r][c]) {
        ctx.fillRect((c + quietModules) * scale, (r + quietModules) * scale, scale, scale);
      }
    }
  }
  return { size, actualPx };
}

function fastTokenHash(input) {
  let h1 = 0x811c9dc5;
  let h2 = 0x9e3779b1;
  for (let i = 0; i < input.length; i++) {
    const c = input.charCodeAt(i);
    h1 = Math.imul(h1 ^ c, 0x01000193) >>> 0;
    h2 = Math.imul(h2 ^ (c + i), 0x85ebca6b) >>> 0;
  }
  return h1.toString(16).padStart(8, '0') + h2.toString(16).padStart(8, '0');
}

// ---------------------------------------------------------------------------
// 1. 4-Step <=15s Micro-Onboarding Sheet
// ---------------------------------------------------------------------------

export function mountOnboardingSheet(container, options = {}) {
  if (!container) throw new Error('mountOnboardingSheet requires a container element');
  const recsys = options.recsys || null;
  const state = {
    step: 1, // 1..4
    role: options.initial?.role || '',
    goals: new Set(options.initial?.goals || []),
    stages: new Set(options.initial?.stages || []),
    focusChips: new Set([...(options.initial?.modalities || []), ...(options.initial?.therapeuticAreas || [])]),
    endowedName: options.profile?.name || '',
    endowedOrg: options.profile?.company || options.profile?.organization || '',
    warning: '',
    completed: false,
    skipped: false,
  };

  const progressForStep = step => (step === 1 ? 35 : step === 2 ? 55 : step === 3 ? 75 : 95);

  const buildProfilePayload = () => {
    const modalities = [...state.focusChips].filter(x => BIOTECH_MODALITIES.includes(x));
    const therapeuticAreas = [...state.focusChips].filter(x => BIOTECH_TAS.includes(x));
    const isCareer = state.role === 'academia' && (state.goals.has('job_seeking') || state.goals.has('mentorship_seek'));
    return {
      role: isCareer ? 'early_career' : state.role,
      goals: [...state.goals],
      stages: [...state.stages],
      modalities,
      therapeuticAreas,
      onboardingSkipped: state.skipped,
    };
  };

  function render() {
    const lang = getLanguage();
    const pct = state.completed ? 100 : progressForStep(state.step);
    const root = h('section', { class: 'mss-module mss-onboarding', 'aria-label': tr('Быстрая настройка рекомендаций', 'Quick matching setup', lang) });

    // Top bar with Endowed Progress + Skip
    const topBar = h(
      'div',
      { class: 'mss-onboarding-head' },
      h(
        'div',
        { class: 'mss-onboarding-meta' },
        h('span', { class: 'mss-pill mss-pill-teal' }, tr(`Шаг ${state.step} из 4 · ≤15 сек`, `Step ${state.step} of 4 · ≤15s`, lang)),
        h('span', { class: 'mss-progress-label mss-tnum' }, `${pct}%`),
      ),
      h('button', { type: 'button', class: 'mss-btn-ghost mss-skip-btn', dataset: { action: 'skip' } }, tr('Пропустить', 'Skip', lang)),
    );

    const progressEl = h('progress', {
      class: 'mss-progress',
      max: 100,
      value: pct,
      'aria-label': tr('Прогресс настройки профиля', 'Profile setup progress', lang),
    });

    const endowedHint = (state.endowedName || state.endowedOrg)
      ? h(
          'p',
          { class: 'mss-endowed-note' },
          tr(
            `Профиль уже заполнен на ${pct}% из регистрации (${[state.endowedName, state.endowedOrg].filter(Boolean).join(' · ')})`,
            `Profile is already ${pct}% ready from registration (${[state.endowedName, state.endowedOrg].filter(Boolean).join(' · ')})`,
            lang,
          ),
        )
      : h(
          'p',
          { class: 'mss-endowed-note' },
          tr(`Стартовый прогресс ${pct}% — ещё пара тапов для точных 1:1 знакомств`, `${pct}% ready — a few taps unlock curated 1:1 matches`, lang),
        );

    const body = h('div', { class: 'mss-onboarding-body' });

    if (state.step === 1) {
      body.append(
        h('h3', { class: 'mss-title' }, tr('Кто вы на саммите?', 'What is your role at the summit?', lang)),
        h('p', { class: 'mss-subtitle' }, tr('Отделяет владельцев активов от сервисов и карьерного трека.', 'Separates asset owners, investors, services and career tracks.', lang)),
        h(
          'div',
          { class: 'mss-chip-grid', role: 'radiogroup' },
          ...ONBOARDING_SCHEMA.roles.map(r =>
            h('button', {
              type: 'button',
              class: 'mss-chip' + (state.role === r.id ? ' is-selected' : ''),
              role: 'radio',
              'aria-checked': String(state.role === r.id),
              dataset: { action: 'select-role', value: r.id },
            }, tr(r.ru, r.en, lang)),
          ),
        ),
      );
    } else if (state.step === 2) {
      const roleKey = state.role || 'startup';
      const goals = ONBOARDING_SCHEMA.goalsByRole[roleKey] || ONBOARDING_SCHEMA.goalsByRole.startup;
      body.append(
        h('h3', { class: 'mss-title' }, tr('Главная цель на 20–22 мая?', 'Primary goal for May 20–22?', lang)),
        h('p', { class: 'mss-subtitle' }, tr('Выберите 1–2 направления — мы подберём комплементарных собеседников.', 'Pick 1–2 goals for Supply ↔ Demand matching.', lang)),
        h(
          'div',
          { class: 'mss-chip-grid' },
          ...goals.map(g =>
            h('button', {
              type: 'button',
              class: 'mss-chip' + (state.goals.has(g.id) ? ' is-selected' : ''),
              'aria-pressed': String(state.goals.has(g.id)),
              dataset: { action: 'toggle-goal', value: g.id },
            }, tr(g.ru, g.en, lang)),
          ),
        ),
      );
    } else if (state.step === 3) {
      const isCareerTrack = state.role === 'academia' && (state.goals.has('job_seeking') || state.goals.has('mentorship_seek'));
      const stageItems = isCareerTrack ? ONBOARDING_SCHEMA.stagesByTrack.career : ONBOARDING_SCHEMA.stagesByTrack.deal;
      body.append(
        h('h3', { class: 'mss-title' }, isCareerTrack
          ? tr('Ваш карьерный уровень?', 'Your career stage?', lang)
          : tr('Окно стадии разработки?', 'Target development stage?', lang)),
        h('p', { class: 'mss-subtitle' }, tr('Жёсткий Stage-Gate отсекает нерелевантные холодные запросы.', 'Stage-Gate prevents mismatched outreach.', lang)),
        h(
          'div',
          { class: 'mss-chip-grid' },
          ...stageItems.map(s =>
            h('button', {
              type: 'button',
              class: 'mss-chip' + (state.stages.has(s.id) ? ' is-selected' : ''),
              'aria-pressed': String(state.stages.has(s.id)),
              dataset: { action: 'toggle-stage', value: s.id },
            }, tr(s.ru, s.en, lang)),
          ),
        ),
      );
    } else {
      const count = state.focusChips.size;
      body.append(
        h(
          'div',
          { class: 'mss-row-between' },
          h('h3', { class: 'mss-title' }, tr('Модальность и область', 'Modality & Therapeutic Area', lang)),
          h('span', { class: 'mss-counter mss-tnum' }, `${count} / 5`),
        ),
        h('p', { class: 'mss-subtitle' }, tr('До 5 чипов — чтобы рекомендации оставались сфокусированными.', 'Up to 5 chips keeps recommendations sharp.', lang)),
        h('div', { class: 'mss-group-label' }, tr('Модальности', 'Modalities', lang)),
        h(
          'div',
          { class: 'mss-chip-grid' },
          ...ONBOARDING_SCHEMA.modalities.map(m =>
            h('button', {
              type: 'button',
              class: 'mss-chip' + (state.focusChips.has(m.id) ? ' is-selected' : ''),
              'aria-pressed': String(state.focusChips.has(m.id)),
              disabled: !state.focusChips.has(m.id) && count >= 5,
              dataset: { action: 'toggle-focus', value: m.id },
            }, tr(m.ru, m.en, lang)),
          ),
        ),
        h('div', { class: 'mss-group-label' }, tr('Терапевтические области', 'Therapeutic Areas', lang)),
        h(
          'div',
          { class: 'mss-chip-grid' },
          ...ONBOARDING_SCHEMA.therapeuticAreas.map(ta =>
            h('button', {
              type: 'button',
              class: 'mss-chip' + (state.focusChips.has(ta.id) ? ' is-selected' : ''),
              'aria-pressed': String(state.focusChips.has(ta.id)),
              disabled: !state.focusChips.has(ta.id) && count >= 5,
              dataset: { action: 'toggle-focus', value: ta.id },
            }, tr(ta.ru, ta.en, lang)),
          ),
        ),
      );
      if (state.warning) {
        body.append(h('p', { class: 'mss-inline-warn', role: 'status' }, state.warning));
      }
    }

    const canAdvance =
      (state.step === 1 && Boolean(state.role)) ||
      (state.step === 2 && state.goals.size > 0) ||
      (state.step === 3 && state.stages.size > 0) ||
      state.step === 4;

    const footer = h(
      'div',
      { class: 'mss-onboarding-foot' },
      state.step > 1
        ? h('button', { type: 'button', class: 'mss-btn-secondary', dataset: { action: 'back' } }, tr('Назад', 'Back', lang))
        : h('span', { class: 'mss-spacer' }),
      h(
        'button',
        {
          type: 'button',
          class: 'mss-btn-primary',
          disabled: !canAdvance,
          dataset: { action: state.step < 4 ? 'next' : 'finish' },
        },
        state.step < 4 ? tr('Далее', 'Next', lang) : tr('Показать Топ-3', 'Show Top 3', lang),
      ),
    );

    root.append(topBar, progressEl, endowedHint, body, footer);
    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    const value = btn.dataset.value;
    state.warning = '';

    if (action === 'skip') {
      state.skipped = true;
      const payload = buildProfilePayload();
      // Never wipe existing bio/interests; keep profile intact and trigger cold-start
      if (recsys) recsys.setUserProfile({ ...recsys.userProfile, onboardingSkipped: true });
      if (typeof options.onSkip === 'function') options.onSkip(payload);
      return;
    }
    if (action === 'select-role' && value) {
      if (state.role !== value) {
        state.role = value;
        state.goals.clear();
        state.stages.clear();
      }
      render();
    } else if (action === 'toggle-goal' && value) {
      if (state.goals.has(value)) state.goals.delete(value);
      else if (state.goals.size < 2) state.goals.add(value);
      else {
        const first = state.goals.values().next().value;
        state.goals.delete(first);
        state.goals.add(value);
      }
      render();
    } else if (action === 'toggle-stage' && value) {
      if (state.stages.has(value)) state.stages.delete(value);
      else state.stages.add(value);
      render();
    } else if (action === 'toggle-focus' && value) {
      if (state.focusChips.has(value)) {
        state.focusChips.delete(value);
      } else if (state.focusChips.size >= 5) {
        state.warning = tr('Максимум 5 чипов — снимите один, чтобы добавить новый.', 'Maximum 5 chips — deselect one to add another.');
      } else {
        state.focusChips.add(value);
      }
      render();
    } else if (action === 'back') {
      state.step = Math.max(1, state.step - 1);
      render();
    } else if (action === 'next') {
      state.step = Math.min(4, state.step + 1);
      render();
    } else if (action === 'finish') {
      state.completed = true;
      const payload = buildProfilePayload();
      if (recsys) recsys.setUserProfile({ ...recsys.userProfile, ...payload });
      render();
      if (typeof options.onComplete === 'function') options.onComplete(payload);
    }
  }

  container.addEventListener('click', onClick);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    getState: buildProfilePayload,
    destroy() {
      container.removeEventListener('click', onClick);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 2. "Лучшие 3 знакомства на сегодня" Curated Deck + "Почему нет?" + Warm-Intro Drawer
// ---------------------------------------------------------------------------

function buildGroundedIcebreaker(userProfile, matchItem, tone = 'formal', lang = currentLanguage) {
  const cand = matchItem.candidate || {};
  const firstName = String(cand.name || '').split(/\s+/)[0] || tr('коллега', 'colleague', lang);
  const myOrg = userProfile?.company || userProfile?.organization || tr('нашей команды', 'our team', lang);
  const primaryReason = matchItem.reasons?.[0]
    ? tr(matchItem.reasons[0].ru, matchItem.reasons[0].en, lang)
    : tr('пересечение наших задач на Сириус.Биотех 2027', 'alignment of our goals at Sirius.Biotech 2027', lang);
  const sharedSession = matchItem.compat?.sharedSessions?.[0] || '';

  if (lang === 'en') {
    if (tone === 'concise') {
      return `Hi ${firstName}! Noticed our match (${primaryReason}). Could we grab a quick 15-min non-confidential intro at Sirius?`;
    }
    if (tone === 'scientific') {
      const sesPart = sharedSession ? ` We both bookmarked "${sharedSession}".` : '';
      return `Hello ${firstName}, I'm working with ${myOrg} on related biology (${primaryReason}).${sesPart} Would love a 15-min non-confidential scientific exchange over coffee.`;
    }
    return `Good afternoon, ${firstName}! I saw our complementary focus at Sirius.Biotech (${primaryReason}). I represent ${myOrg} and would welcome a 15-min non-confidential introductory slot.`;
  }

  if (tone === 'concise') {
    return `Здравствуйте, ${firstName}! Увидел пересечение (${primaryReason}). Есть 15 минут на короткое non-confidential интро на площадке?`;
  }
  if (tone === 'scientific') {
    const sesPart = sharedSession ? ` Вижу, мы оба отметили сессию «${sharedSession}».` : '';
    return `Добрый день, ${firstName}! Работаю в ${myOrg} по смежной задаче (${primaryReason}).${sesPart} Буду рад обсудить научные детали за 15 мин без NDA.`;
  }
  return `Добрый день, ${firstName}! Обратил внимание на совпадение наших задач на Сириус.Биотех (${primaryReason}). Представляю ${myOrg} — предлагаю короткий 15-минутный non-confidential слот в зоне партнёринга.`;
}

export function mountTopMatchesDeck(container, options = {}) {
  if (!container) throw new Error('mountTopMatchesDeck requires a container element');

  const userProfile = options.userProfile || {
    id: 'me',
    name: 'Участник',
    role: 'startup',
    company: 'БиоСтарт Терапьютикс',
    goals: ['fundraising', 'out_licensing', 'outsource_cro_cdmo'],
    stages: ['preclinical'],
    modalities: ['biologics_adc', 'rna_mrna'],
    therapeuticAreas: ['oncology'],
    sessions: ['мРНК-платформы: от R&D к клинике'],
  };

  const recsys = options.recsys || new EdgeRecSys({ userId: userProfile.id || 'me', userProfile });
  if (!options.recsys) recsys.setUserProfile(userProfile);

  const state = {
    candidates: Array.isArray(options.candidates) && options.candidates.length ? [...options.candidates] : [...DEFAULT_CANDIDATES],
    savedIds: new Set(options.savedIds || []),
    pendingInvites: Number(options.pendingInvites || 0),
    bookedIds: new Set(),
    introSentIds: new Set(),
    hideTarget: null,         // matchItem currently open in "Почему нет?" sheet
    introTarget: null,        // matchItem currently open in Warm-Intro drawer
    introTone: 'formal',      // 'formal' | 'concise' | 'scientific'
    introDraft: '',
    bookTarget: null,         // matchItem currently open in 15-min booking drawer
    bookSlot: '2027-05-20 11:00',
    toast: null,              // { text, undoTag? }
    lastResult: null,
  };

  function computeMatches() {
    state.lastResult = recsys.rerank(state.candidates, null, {
      topK: options.topK || 3,
      abstentionThreshold: options.abstentionThreshold ?? 0.35,
    });
    return state.lastResult;
  }

  function showToast(text, undoTag = null) {
    state.toast = { text, undoTag };
    render();
  }

  function render() {
    const lang = getLanguage();
    const res = computeMatches();
    const root = h('section', { class: 'mss-module mss-matches', 'aria-label': tr('Лучшие 3 знакомства на сегодня', 'Top 3 Matches for Today', lang) });

    // Header
    const header = h(
      'div',
      { class: 'mss-section-head' },
      h(
        'div',
        null,
        h('h3', { class: 'mss-title' }, tr('Лучшие 3 знакомства на сегодня', 'Top 3 Matches for Today', lang)),
        h('p', { class: 'mss-subtitle' }, tr('Обновляется каждые 24 ч · 3-осевой биотех-матчинг', 'Refreshes every 24h · 3-axis biotech matching', lang)),
      ),
      h(
        'div',
        { class: 'mss-head-actions' },
        h(
          'span',
          { class: 'mss-pill mss-tnum' + (state.pendingInvites >= PENDING_INVITE_CAP ? ' mss-pill-warn' : '') },
          tr(`Инвайты: ${state.pendingInvites}/${PENDING_INVITE_CAP}`, `Invites: ${state.pendingInvites}/${PENDING_INVITE_CAP}`, lang),
        ),
        options.onOpenOnboarding
          ? h('button', { type: 'button', class: 'mss-btn-ghost', dataset: { action: 'open-onboarding' } }, tr('Уточнить (15с)', 'Refine (15s)', lang))
          : null,
      ),
    );
    root.append(header);

    if (state.toast) {
      root.append(
        h(
          'div',
          { class: 'mss-inline-toast', role: 'status' },
          h('span', null, state.toast.text),
          state.toast.undoTag
            ? h('button', { type: 'button', class: 'mss-btn-link', dataset: { action: 'undo-focus', value: state.toast.undoTag } }, tr('Вернуть', 'Undo', lang))
            : null,
          h('button', { type: 'button', class: 'mss-btn-link', dataset: { action: 'dismiss-toast' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
        ),
      );
    }

    // Calibrated Abstention State (never pad with random junk)
    if (res.items.length === 0) {
      const msg = res.abstentionMessage
        ? tr(res.abstentionMessage.ru, res.abstentionMessage.en, lang)
        : tr('Сегодня нет высокоточных совпадений. Попробуйте расширить фильтры.', 'No high-confidence matches right now. Try broadening your filters.', lang);
      root.append(
        h(
          'div',
          { class: 'mss-card mss-abstention-card' },
          h('strong', null, tr('Честный перерыв в выдаче', 'Calibrated Abstention', lang)),
          h('p', { class: 'mss-subtitle' }, msg),
          h(
            'div',
            { class: 'mss-action-row' },
            options.onOpenOnboarding
              ? h('button', { type: 'button', class: 'mss-btn-primary', dataset: { action: 'open-onboarding' } }, tr('Уточнить цели', 'Refine goals', lang))
              : null,
            h('button', { type: 'button', class: 'mss-btn-secondary', dataset: { action: 'reset-filters' } }, tr('Сбросить скрытия сессии', 'Reset session hides', lang)),
          ),
        ),
      );
    } else {
      const deck = h('div', { class: 'mss-card-list' });
      for (const item of res.items) {
        const c = item.candidate;
        const isSaved = state.savedIds.has(item.id);
        const isBooked = state.bookedIds.has(item.id);
        const isIntroSent = state.introSentIds.has(item.id);

        const roleMap = {
          pharma: ['Pharma BD', 'Pharma BD'],
          startup: ['Биотех-стартап', 'Biotech Startup'],
          investor: ['Инвестор / VC', 'Investor / VC'],
          academia: ['Академия / R&D', 'Academia / R&D'],
          early_career: ['Карьера / R&D', 'Early Career'],
          cro_cdmo: ['CRO / CDMO', 'CRO / CDMO'],
        };
        const [rRu, rEn] = roleMap[item.role] || [item.role, item.role];

        // Goldilocks XAI Badges with 1-tap Scrutability [× убрать фокус]
        const xaiBox = h('div', { class: 'mss-xai-list' });
        for (const reason of (item.reasons || []).slice(0, 2)) {
          xaiBox.append(
            h(
              'span',
              { class: 'mss-xai-badge' },
              h('span', { class: 'mss-xai-text' }, tr(reason.ru, reason.en, lang)),
              reason.editableKey
                ? h(
                    'button',
                    {
                      type: 'button',
                      class: 'mss-xai-remove',
                      dataset: { action: 'remove-focus', value: reason.editableKey },
                      'aria-label': tr('Убрать фокус', 'Remove focus', lang),
                      title: tr('Убрать этот фокус из рекомендаций', 'Remove this focus from recommendations', lang),
                    },
                    tr('× убрать фокус', '× remove focus', lang),
                  )
                : null,
            ),
          );
        }

        const card = h(
          'article',
          { class: 'mss-card mss-match-card', dataset: { id: item.id } },
          h(
            'div',
            { class: 'mss-match-top' },
            h('div', { class: 'mss-avatar', 'aria-hidden': 'true' }, initialsOf(c.name)),
            h(
              'div',
              { class: 'mss-match-identity' },
              h(
                'div',
                { class: 'mss-match-name-row' },
                h('strong', { class: 'mss-card-title' }, c.name || c.fullName || item.id),
                item.tier === 'explore'
                  ? h('span', { class: 'mss-pill mss-pill-explore' }, tr('Рекомендация', 'Suggested', lang))
                  : h('span', { class: 'mss-pill mss-pill-teal' }, tr(rRu, rEn, lang)),
              ),
              h('p', { class: 'mss-meta' }, [c.position || c.positionStatus, c.company || c.organization].filter(Boolean).join(' · ')),
            ),
          ),
          xaiBox,
          h(
            'div',
            { class: 'mss-match-actions' },
            h(
              'button',
              {
                type: 'button',
                class: 'mss-btn-primary mss-btn-sm',
                disabled: isBooked || state.pendingInvites >= PENDING_INVITE_CAP,
                dataset: { action: 'open-book', id: item.id },
              },
              isBooked ? tr('Запрошено (15 мин)', 'Requested (15m)', lang) : tr('Назначить 15 мин', 'Book 15 min', lang),
            ),
            h(
              'button',
              {
                type: 'button',
                class: 'mss-btn-teal mss-btn-sm',
                disabled: isIntroSent,
                dataset: { action: 'open-intro', id: item.id },
              },
              isIntroSent ? tr('Отправлено', 'Sent', lang) : tr('Написать', 'Message', lang),
            ),
            h(
              'button',
              {
                type: 'button',
                class: 'mss-btn-secondary mss-btn-sm' + (isSaved ? ' is-selected' : ''),
                'aria-pressed': String(isSaved),
                dataset: { action: 'toggle-save', id: item.id },
              },
              isSaved ? tr('Сохранено ★', 'Saved ★', lang) : tr('Сохранить', 'Save', lang),
            ),
            h(
              'button',
              {
                type: 'button',
                class: 'mss-btn-ghost mss-btn-sm',
                dataset: { action: 'open-hide', id: item.id },
              },
              tr('Скрыть', 'Hide', lang),
            ),
          ),
        );
        deck.append(card);
      }
      root.append(deck);
    }

    // 4-chip "Почему нет?" Bottom Sheet
    if (state.hideTarget) {
      const sheet = h(
        'div',
        { class: 'mss-sheet-backdrop', role: 'dialog', 'aria-modal': 'true', 'aria-label': tr('Почему нет?', 'Why not?', lang) },
        h(
          'div',
          { class: 'mss-sheet' },
          h('div', { class: 'mss-sheet-handle', 'aria-hidden': 'true' }),
          h(
            'div',
            { class: 'mss-row-between' },
            h('h4', { class: 'mss-sheet-title' }, tr('Почему нет?', 'Why not this match?', lang)),
            h('button', { type: 'button', class: 'mss-btn-ghost', dataset: { action: 'close-modals' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
          ),
          h('p', { class: 'mss-subtitle' }, tr('Мгновенно подберём замену из резервного пула без поломки вашего профиля.', 'We will instantly replace from the reserve pool without breaking your profile.', lang)),
          h(
            'div',
            { class: 'mss-hide-chips' },
            h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'confirm-hide', value: HIDE_REASONS.ALREADY_KNOW } }, tr('Уже знакомы', 'Already know them', lang)),
            h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'confirm-hide', value: HIDE_REASONS.WRONG_ROLE_STAGE } }, tr('Не моя роль / стадия', 'Wrong role / stage', lang)),
            h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'confirm-hide', value: HIDE_REASONS.NO_TIME_TODAY } }, tr('Нет времени сегодня', 'No time today', lang)),
            h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'confirm-hide', value: HIDE_REASONS.NOT_MY_TOPIC } }, tr('Не моя тема', 'Not my topic', lang)),
          ),
        ),
      );
      root.append(sheet);
    }

    // Grounded Warm-Intro Icebreaker Drawer
    if (state.introTarget) {
      const target = state.introTarget;
      const tones = [
        { id: 'formal', ru: 'Деловой', en: 'Formal' },
        { id: 'concise', ru: 'Краткий', en: 'Concise' },
        { id: 'scientific', ru: 'Научный', en: 'Scientific' },
      ];
      const drawer = h(
        'div',
        { class: 'mss-sheet-backdrop', role: 'dialog', 'aria-modal': 'true', 'aria-label': tr('Начать диалог', 'Start conversation', lang) },
        h(
          'div',
          { class: 'mss-sheet mss-drawer' },
          h('div', { class: 'mss-sheet-handle', 'aria-hidden': 'true' }),
          h(
            'div',
            { class: 'mss-row-between' },
            h('h4', { class: 'mss-sheet-title' }, tr(`Сообщение · ${target.candidate.name}`, `Message · ${target.candidate.name}`, lang)),
            h('button', { type: 'button', class: 'mss-btn-ghost', dataset: { action: 'close-modals' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
          ),
          h(
            'div',
            { class: 'mss-badge-row' },
            h('span', { class: 'mss-pill mss-pill-safe' }, tr('Ознакомительная встреча · 15 мин', 'Intro meeting · 15 min', lang)),
          ),
          h(
            'div',
            { class: 'mss-tone-pills', role: 'tablist', 'aria-label': tr('Тон сообщения', 'Message tone', lang) },
            ...tones.map(tn =>
              h('button', {
                type: 'button',
                role: 'tab',
                'aria-selected': String(state.introTone === tn.id),
                class: 'mss-chip' + (state.introTone === tn.id ? ' is-selected' : ''),
                dataset: { action: 'select-tone', value: tn.id },
              }, tr(tn.ru, tn.en, lang)),
            ),
          ),
          h('textarea', {
            class: 'mss-textarea',
            name: 'warm-intro-draft',
            rows: 4,
            maxlength: 320,
            'aria-label': tr('Текст интро-сообщения', 'Intro message text', lang),
            value: state.introDraft,
          }),
          h(
            'div',
            { class: 'mss-row-between mss-drawer-foot' },
            h('span', { class: 'mss-meta mss-tnum' }, `${state.introDraft.length} / 320`),
            h('button', { type: 'button', class: 'mss-btn-primary', dataset: { action: 'send-intro' }, disabled: !state.introDraft.trim() }, tr('Отправить интро', 'Send intro', lang)),
          ),
        ),
      );
      root.append(drawer);
    }

    // 15-Min Meeting Quick Booking Sheet
    if (state.bookTarget) {
      const slots = ['2027-05-20 11:00', '2027-05-20 14:30', '2027-05-21 10:30', '2027-05-21 16:00', '2027-05-22 11:30'];
      const sheet = h(
        'div',
        { class: 'mss-sheet-backdrop', role: 'dialog', 'aria-modal': 'true', 'aria-label': tr('Назначить 15 мин', 'Book 15-min slot', lang) },
        h(
          'div',
          { class: 'mss-sheet' },
          h('div', { class: 'mss-sheet-handle', 'aria-hidden': 'true' }),
          h(
            'div',
            { class: 'mss-row-between' },
            h('h4', { class: 'mss-sheet-title' }, tr(`15 мин · ${state.bookTarget.candidate.name}`, `15 min · ${state.bookTarget.candidate.name}`, lang)),
            h('button', { type: 'button', class: 'mss-btn-ghost', dataset: { action: 'close-modals' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
          ),
          h('span', { class: 'mss-pill mss-pill-safe' }, tr('Ознакомительная встреча · 15 мин', 'Intro meeting · 15 min', lang)),
          h(
            'div',
            { class: 'mss-chip-grid mss-mt-12' },
            ...slots.map(sl =>
              h('button', {
                type: 'button',
                class: 'mss-chip mss-tnum' + (state.bookSlot === sl ? ' is-selected' : ''),
                dataset: { action: 'select-book-slot', value: sl },
              }, sl.replace('2027-05-', '') + tr(' мая', ' May', lang)),
            ),
          ),
          h(
            'div',
            { class: 'mss-drawer-foot mss-mt-12' },
            h('button', { type: 'button', class: 'mss-btn-primary mss-wide', dataset: { action: 'confirm-book' } }, tr('Отправить приглашение', 'Send invite', lang)),
          ),
        ),
      );
      root.append(sheet);
    }

    container.replaceChildren(root);
  }

  function findItemById(id) {
    return (state.lastResult?.items || []).find(x => x.id === id) || null;
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) {
      if (event.target.classList.contains('mss-sheet-backdrop')) {
        state.hideTarget = null;
        state.introTarget = null;
        state.bookTarget = null;
        render();
      }
      return;
    }

    const action = btn.dataset.action;
    const id = btn.dataset.id;
    const value = btn.dataset.value;

    if (action === 'open-onboarding' && typeof options.onOpenOnboarding === 'function') {
      options.onOpenOnboarding();
    } else if (action === 'dismiss-toast') {
      state.toast = null;
      render();
    } else if (action === 'remove-focus' && value) {
      recsys.removeFocusTag(value);
      showToast(tr('Фокус убран — выдача обновлена', 'Focus removed — matches refreshed'), value);
    } else if (action === 'undo-focus' && value) {
      recsys.restoreFocusTag(value);
      state.toast = null;
      render();
    } else if (action === 'toggle-save' && id) {
      const item = findItemById(id);
      if (state.savedIds.has(id)) {
        state.savedIds.delete(id);
      } else {
        state.savedIds.add(id);
        if (item) recsys.recordLocalSignal(item.candidate, { type: 'save' });
      }
      if (typeof options.onSave === 'function') options.onSave(id, state.savedIds.has(id));
      render();
    } else if (action === 'open-hide' && id) {
      state.hideTarget = findItemById(id);
      render();
    } else if (action === 'confirm-hide' && value && state.hideTarget) {
      const target = state.hideTarget;
      recsys.applyHideFeedback(target.candidate, value);
      state.hideTarget = null;
      const reasonMessages = {
        [HIDE_REASONS.ALREADY_KNOW]: tr('Добавлено в исключения — профиль не затронут', 'Added to exclusion list — preferences unchanged'),
        [HIDE_REASONS.WRONG_ROLE_STAGE]: tr('Снизили приоритет этой роли/стадии в текущей сессии', 'Lowered this role/stage priority for this session'),
        [HIDE_REASONS.NO_TIME_TODAY]: tr('Отложено на завтра без штрафа к совпадению', 'Deferred to tomorrow without penalizing preferences'),
        [HIDE_REASONS.NOT_MY_TOPIC]: tr('Скорректировали темы и подставили замену', 'Adjusted topics and replaced from reserve pool'),
      };
      if (typeof options.onHide === 'function') options.onHide(target.candidate, value);
      showToast(reasonMessages[value] || tr('Заменено из резервного пула', 'Replaced from reserve pool'));
    } else if (action === 'open-intro' && id) {
      const target = findItemById(id);
      if (!target) return;
      state.introTarget = target;
      state.introTone = 'formal';
      state.introDraft = buildGroundedIcebreaker(recsys.userProfile, target, 'formal', getLanguage());
      render();
    } else if (action === 'select-tone' && value && state.introTarget) {
      state.introTone = value;
      state.introDraft = buildGroundedIcebreaker(recsys.userProfile, state.introTarget, value, getLanguage());
      render();
    } else if (action === 'send-intro' && state.introTarget) {
      const target = state.introTarget;
      const text = state.introDraft.trim();
      if (!text) return;
      state.introSentIds.add(target.id);
      recsys.recordLocalSignal(target.candidate, { type: 'warm_intro' });
      if (typeof options.onSendIntro === 'function') options.onSendIntro(target.candidate, text, state.introTone);
      state.introTarget = null;
      showToast(tr(`Сообщение отправлено: ${target.candidate.name}`, `Message sent to ${target.candidate.name}`));
    } else if (action === 'open-book' && id) {
      state.bookTarget = findItemById(id);
      render();
    } else if (action === 'select-book-slot' && value) {
      state.bookSlot = value;
      render();
    } else if (action === 'confirm-book' && state.bookTarget) {
      const target = state.bookTarget;
      state.bookedIds.add(target.id);
      state.pendingInvites++;
      recsys.recordLocalSignal(target.candidate, { type: 'meeting_request' });
      if (typeof options.onBookMeeting === 'function') options.onBookMeeting(target.candidate, state.bookSlot);
      state.bookTarget = null;
      showToast(tr(`Приглашение на 15 мин отправлено (${state.bookSlot})`, `15-min invite sent (${state.bookSlot})`));
    } else if (action === 'close-modals') {
      state.hideTarget = null;
      state.introTarget = null;
      state.bookTarget = null;
      render();
    } else if (action === 'reset-filters') {
      recsys.feedbackState.excludedIds.clear();
      recsys.feedbackState.deferredUntil.clear();
      recsys.feedbackState.roleStagePenalties.clear();
      recsys.feedbackState.topicPenalties.clear();
      render();
    }
  }

  function onInput(event) {
    if (event.target.name === 'warm-intro-draft') {
      state.introDraft = event.target.value;
      const counter = container.querySelector('.mss-drawer-foot .mss-meta');
      if (counter) counter.textContent = `${state.introDraft.length} / 320`;
      const sendBtn = container.querySelector('button[data-action="send-intro"]');
      if (sendBtn) sendBtn.disabled = !state.introDraft.trim();
    }
  }

  container.addEventListener('click', onClick);
  container.addEventListener('input', onInput);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    setUserProfile(profile) {
      recsys.setUserProfile(profile);
      render();
    },
    setCandidates(list) {
      state.candidates = [...(list || [])];
      render();
    },
    getState: () => ({
      items: state.lastResult?.items || [],
      reserveCount: state.lastResult?.reserve?.length || 0,
      abstained: Boolean(state.lastResult?.abstained),
      savedIds: [...state.savedIds],
      pendingInvites: state.pendingInvites,
    }),
    destroy() {
      container.removeEventListener('click', onClick);
      container.removeEventListener('input', onInput);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 3. Live Polls View (Interactive voting + live percentage bars)
// ---------------------------------------------------------------------------

export function mountLivePolls(container, options = {}) {
  if (!container) throw new Error('mountLivePolls requires a container element');
  const state = {
    tab: 'available', // 'available' | 'completed'
    polls: (Array.isArray(options.polls) && options.polls.length ? options.polls : DEFAULT_POLLS).map(p => ({
      ...p,
      options: (p.options || []).map(o => ({ ...o })),
    })),
    votes: new Map(Object.entries(options.initialVotes || {})), // pollId -> Set<optionId>
    draftSelection: new Map(), // pollId -> Set<optionId>
  };

  function render() {
    const lang = getLanguage();
    const available = state.polls.filter(p => !state.votes.has(p.id));
    const completed = state.polls.filter(p => state.votes.has(p.id));
    const visible = state.tab === 'available' ? available : completed;

    const root = h('section', { class: 'mss-module mss-polls', 'aria-label': tr('Опросы и голосования', 'Live Polls', lang) });
    root.append(
      h(
        'div',
        { class: 'mss-section-head' },
        h('h3', { class: 'mss-title' }, tr('Опросы и live-голосования', 'Live Polls', lang)),
        h('span', { class: 'mss-pill mss-pill-live' }, 'LIVE'),
      ),
      h(
        'div',
        { class: 'mss-segmented', role: 'tablist' },
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'available'),
          class: 'mss-seg-btn' + (state.tab === 'available' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'available' },
        }, `${tr('Доступные', 'Available', lang)} (${available.length})`),
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'completed'),
          class: 'mss-seg-btn' + (state.tab === 'completed' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'completed' },
        }, `${tr('Пройденные', 'Completed', lang)} (${completed.length})`),
      ),
    );

    if (!visible.length) {
      root.append(
        h('p', { class: 'mss-empty' }, state.tab === 'available'
          ? tr('Вы уже ответили на все активные опросы!', 'You have voted in all live polls!', lang)
          : tr('Пройденных опросов пока нет.', 'No completed polls yet.', lang)),
      );
    } else {
      const list = h('div', { class: 'mss-card-list' });
      for (const poll of visible) {
        const votedSet = state.votes.get(poll.id);
        const draftSet = state.draftSelection.get(poll.id) || new Set();
        const totalVotes = poll.options.reduce((acc, o) => acc + (Number(o.votes) || 0), 0);

        const card = h(
          'article',
          { class: 'mss-card mss-poll-item', dataset: { id: poll.id } },
          h('p', { class: 'mss-meta' }, tr(poll.sessionRu || '', poll.sessionEn || '', lang)),
          h('h4', { class: 'mss-card-title' }, tr(poll.titleRu || poll.title, poll.titleEn || poll.title, lang)),
        );

        const optsWrap = h('div', { class: 'mss-poll-options' });
        for (const opt of poll.options) {
          const pct = totalVotes > 0 ? Math.round(((Number(opt.votes) || 0) / totalVotes) * 100) : 0;
          if (votedSet) {
            const picked = votedSet.has(opt.id);
            optsWrap.append(
              h(
                'div',
                { class: 'mss-poll-result-row' + (picked ? ' is-picked' : '') },
                h(
                  'div',
                  { class: 'mss-row-between' },
                  h('span', { class: 'mss-poll-opt-label' }, (picked ? '✓ ' : '') + tr(opt.ru || opt.label, opt.en || opt.label, lang)),
                  h('strong', { class: 'mss-tnum mss-poll-pct' }, `${pct}%`),
                ),
                h('progress', { class: 'mss-progress mss-poll-bar', max: 100, value: pct, 'aria-label': `${pct}%` }),
              ),
            );
          } else {
            const selected = draftSet.has(opt.id);
            optsWrap.append(
              h(
                'button',
                {
                  type: 'button',
                  class: 'mss-poll-choice' + (selected ? ' is-selected' : ''),
                  'aria-pressed': String(selected),
                  dataset: { action: 'pick-option', id: poll.id, value: opt.id },
                },
                h('span', { class: 'mss-poll-radio', 'aria-hidden': 'true' }, selected ? '●' : '○'),
                h('span', null, tr(opt.ru || opt.label, opt.en || opt.label, lang)),
              ),
            );
          }
        }
        card.append(optsWrap);

        if (votedSet) {
          card.append(h('p', { class: 'mss-meta mss-tnum' }, tr(`Всего голосов: ${totalVotes}`, `Total votes: ${totalVotes}`, lang)));
        } else {
          card.append(
            h(
              'button',
              {
                type: 'button',
                class: 'mss-btn-primary mss-wide mss-mt-12',
                disabled: draftSet.size === 0,
                dataset: { action: 'submit-vote', id: poll.id },
              },
              tr('Проголосовать', 'Vote', lang),
            ),
          );
        }
        list.append(card);
      }
      root.append(list);
    }

    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    const id = btn.dataset.id;
    const value = btn.dataset.value;

    if (action === 'tab' && value) {
      state.tab = value;
      render();
    } else if (action === 'pick-option' && id && value) {
      const poll = state.polls.find(p => p.id === id);
      if (!poll) return;
      const set = state.draftSelection.get(id) || new Set();
      if (poll.multi) {
        if (set.has(value)) set.delete(value);
        else set.add(value);
      } else {
        set.clear();
        set.add(value);
      }
      state.draftSelection.set(id, set);
      render();
    } else if (action === 'submit-vote' && id) {
      const poll = state.polls.find(p => p.id === id);
      const chosen = state.draftSelection.get(id);
      if (!poll || !chosen || !chosen.size) return;
      for (const opt of poll.options) {
        if (chosen.has(opt.id)) opt.votes = (Number(opt.votes) || 0) + 1;
      }
      state.votes.set(id, new Set(chosen));
      state.draftSelection.delete(id);
      state.tab = 'completed';
      if (typeof options.onVote === 'function') options.onVote(id, [...chosen]);
      render();
    }
  }

  container.addEventListener('click', onClick);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    getState: () => ({
      tab: state.tab,
      votedIds: [...state.votes.keys()],
    }),
    destroy() {
      container.removeEventListener('click', onClick);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 4. Session Q&A & 1-5 Star Rating Widget
// ---------------------------------------------------------------------------

export function mountSessionEngage(container, options = {}) {
  if (!container) throw new Error('mountSessionEngage requires a container element');
  const sessionId = String(options.sessionId || 'session-plenary-1');
  const state = {
    tab: 'qa', // 'qa' | 'rating'
    rating: Number(options.initialRating || 0),
    ratingSubmitted: Boolean(options.initialRating),
    anonymous: false,
    draftQuestion: '',
    notice: '',
    upvotedIds: new Set(),
    questions: Array.isArray(options.questions)
      ? options.questions.map(q => ({ ...q }))
      : [
          {
            id: 'q-1',
            author: 'Анна Морозова',
            anonymous: false,
            text: 'Какие критерии стабильности LNP при хранении +2…+8 °C сейчас принимает регулятор?',
            answer: 'Докладчик: подробные требования по протоколу ICH Q1A разберём в финальной части сессии.',
            upvotes: 14,
          },
          {
            id: 'q-2',
            author: '',
            anonymous: true,
            text: 'Планируется ли открытый доступ к датасету доклинической иммуногенности после публикации?',
            answer: '',
            upvotes: 9,
          },
        ],
  };

  function render() {
    const lang = getLanguage();
    const root = h('section', { class: 'mss-module mss-session-engage', 'aria-label': tr('Вопросы и оценка сессии', 'Session Q&A and Rating', lang) });

    root.append(
      h(
        'div',
        { class: 'mss-section-head' },
        h('h3', { class: 'mss-title' }, options.sessionTitle || tr('Интерактив сессии', 'Session Engagement', lang)),
      ),
      h(
        'div',
        { class: 'mss-segmented', role: 'tablist' },
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'qa'),
          class: 'mss-seg-btn' + (state.tab === 'qa' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'qa' },
        }, `${tr('Вопросы (Q&A)', 'Q&A', lang)} (${state.questions.length})`),
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'rating'),
          class: 'mss-seg-btn' + (state.tab === 'rating' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'rating' },
        }, state.ratingSubmitted ? `${tr('Оценка', 'Rating', lang)} (${state.rating}★)` : tr('Оценить 1–5 ★', 'Rate 1–5 ★', lang)),
      ),
    );

    if (state.tab === 'rating') {
      const starRow = h('div', { class: 'mss-stars', role: 'radiogroup', 'aria-label': tr('Оценка выступления от 1 до 5', 'Rate session 1 to 5', lang) });
      for (let i = 1; i <= 5; i++) {
        starRow.append(
          h(
            'button',
            {
              type: 'button',
              role: 'radio',
              'aria-checked': String(state.rating === i),
              'aria-label': `${i} / 5`,
              class: 'mss-star-btn' + (i <= state.rating ? ' is-selected' : ''),
              dataset: { action: 'set-star', value: i },
            },
            createStarSvg(),
          ),
        );
      }

      const ratingCard = h(
        'div',
        { class: 'mss-card mss-rating-card' },
        h('h4', { class: 'mss-card-title' }, tr('Оцените выступление', 'Rate this session', lang)),
        h('p', { class: 'mss-subtitle' }, tr('Помогает улучшать программу и формировать рекомендации докладов.', 'Helps improve the programme and session recommendations.', lang)),
        starRow,
        state.ratingSubmitted
          ? h('p', { class: 'mss-pill mss-pill-safe mss-tnum' }, tr(`Спасибо! Ваша оценка: ${state.rating} из 5`, `Thank you! Your rating: ${state.rating} of 5`, lang))
          : null,
        h(
          'button',
          {
            type: 'button',
            class: 'mss-btn-primary mss-wide mss-mt-12',
            disabled: state.rating < 1,
            dataset: { action: 'submit-rating' },
          },
          state.ratingSubmitted ? tr('Обновить оценку', 'Update rating', lang) : tr('Отправить оценку', 'Submit rating', lang),
        ),
      );
      root.append(ratingCard);
    } else {
      const sorted = [...state.questions].sort((a, b) => (b.upvotes || 0) - (a.upvotes || 0));
      const qaList = h('div', { class: 'mss-card-list' });
      for (const q of sorted) {
        const liked = state.upvotedIds.has(q.id);
        qaList.append(
          h(
            'article',
            { class: 'mss-card mss-qa-item' },
            h(
              'div',
              { class: 'mss-row-between' },
              h('span', { class: 'mss-meta' }, q.anonymous ? tr('Анонимно', 'Anonymous', lang) : (q.author || tr('Участник', 'Attendee', lang))),
              h(
                'button',
                {
                  type: 'button',
                  class: 'mss-upvote-btn mss-tnum' + (liked ? ' is-selected' : ''),
                  'aria-pressed': String(liked),
                  dataset: { action: 'upvote', id: q.id },
                },
                `▲ ${q.upvotes || 0}`,
              ),
            ),
            h('p', { class: 'mss-qa-text' }, q.text),
            q.answer ? h('p', { class: 'mss-qa-answer' }, q.answer) : null,
          ),
        );
      }

      const form = h(
        'form',
        { class: 'mss-card mss-qa-composer', dataset: { action: 'qa-form' } },
        h('textarea', {
          class: 'mss-textarea',
          name: 'question-input',
          rows: 2,
          maxlength: 1000,
          placeholder: tr('Задайте вопрос спикеру…', 'Ask the speaker a question…', lang),
          'aria-label': tr('Ваш вопрос спикеру', 'Your question to the speaker', lang),
          value: state.draftQuestion,
        }),
        h(
          'div',
          { class: 'mss-row-between mss-mt-8' },
          h(
            'label',
            { class: 'mss-checkbox-row' },
            h('input', { type: 'checkbox', name: 'qa-anon', checked: state.anonymous }),
            h('span', null, tr('Анонимно', 'Post anonymously', lang)),
          ),
          h(
            'button',
            { type: 'submit', class: 'mss-btn-primary mss-btn-sm', disabled: !state.draftQuestion.trim() },
            tr('Отправить', 'Send', lang),
          ),
        ),
        state.notice ? h('p', { class: 'mss-meta mss-mt-8', role: 'status' }, state.notice) : null,
      );

      root.append(qaList, form);
    }

    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    const value = btn.dataset.value;
    const id = btn.dataset.id;

    if (action === 'tab' && value) {
      state.tab = value;
      render();
    } else if (action === 'set-star' && value) {
      state.rating = Math.max(1, Math.min(5, Number(value)));
      render();
    } else if (action === 'submit-rating' && state.rating >= 1) {
      state.ratingSubmitted = true;
      if (typeof options.onRate === 'function') options.onRate(sessionId, state.rating);
      render();
    } else if (action === 'upvote' && id) {
      const q = state.questions.find(item => item.id === id);
      if (!q) return;
      if (state.upvotedIds.has(id)) {
        state.upvotedIds.delete(id);
        q.upvotes = Math.max(0, (q.upvotes || 0) - 1);
      } else {
        state.upvotedIds.add(id);
        q.upvotes = (q.upvotes || 0) + 1;
      }
      if (typeof options.onUpvote === 'function') options.onUpvote(sessionId, id, state.upvotedIds.has(id));
      render();
    }
  }

  function onInput(event) {
    if (event.target.name === 'question-input') {
      state.draftQuestion = event.target.value;
      const btn = container.querySelector('.mss-qa-composer button[type="submit"]');
      if (btn) btn.disabled = !state.draftQuestion.trim();
    }
  }

  function onChange(event) {
    if (event.target.name === 'qa-anon') {
      state.anonymous = Boolean(event.target.checked);
    }
  }

  function onSubmit(event) {
    if (!event.target.matches('form[data-action="qa-form"]')) return;
    event.preventDefault();
    const text = state.draftQuestion.trim();
    if (!text) return;
    const created = {
      id: 'q-' + Date.now(),
      author: state.anonymous ? '' : (options.authorName || tr('Вы', 'You')),
      anonymous: state.anonymous,
      text,
      answer: '',
      upvotes: 1,
    };
    state.questions.unshift(created);
    state.upvotedIds.add(created.id);
    state.draftQuestion = '';
    state.notice = tr('Вопрос отправлен модератору и добавлен в ленту.', 'Question sent for moderation and added to feed.');
    if (typeof options.onAsk === 'function') options.onAsk(sessionId, { text, anonymous: state.anonymous });
    render();
  }

  function onKeydown(event) {
    const btn = event.target.closest('button[data-action="set-star"]');
    if (!btn) return;
    let next = state.rating || 1;
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') next = Math.min(5, next + 1);
    else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') next = Math.max(1, next - 1);
    else if (event.key === 'Home') next = 1;
    else if (event.key === 'End') next = 5;
    else return;
    event.preventDefault();
    state.rating = next;
    render();
    container.querySelector(`button[data-action="set-star"][data-value="${next}"]`)?.focus();
  }

  container.addEventListener('click', onClick);
  container.addEventListener('input', onInput);
  container.addEventListener('change', onChange);
  container.addEventListener('submit', onSubmit);
  container.addEventListener('keydown', onKeydown);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    getState: () => ({
      sessionId,
      rating: state.rating,
      ratingSubmitted: state.ratingSubmitted,
      questionsCount: state.questions.length,
    }),
    destroy() {
      container.removeEventListener('click', onClick);
      container.removeEventListener('input', onInput);
      container.removeEventListener('change', onChange);
      container.removeEventListener('submit', onSubmit);
      container.removeEventListener('keydown', onKeydown);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 5. Partners / Exhibitors Catalog (Booths 9-31) + 15-min Booth Booking Modal
// ---------------------------------------------------------------------------

export function mountPartnersCatalog(container, options = {}) {
  if (!container) throw new Error('mountPartnersCatalog requires a container element');
  const categories = [
    { id: 'all', ru: 'Все (9–31)', en: 'All (9–31)' },
    { id: 'biopharma', ru: 'Биофарма', en: 'Biopharma' },
    { id: 'rd_cro', ru: 'R&D / CRO', en: 'R&D / CRO' },
    { id: 'lab_equip', ru: 'Оборудование', en: 'Lab & Equip' },
    { id: 'reagents', ru: 'Реагенты', en: 'Reagents' },
    { id: 'media', ru: 'Медиа', en: 'Media' },
    { id: 'saved', ru: 'Избранные ★', en: 'Saved ★' },
  ];

  const initialConfirmed = new Map();
  if (Array.isArray(options.bookings)) {
    for (const b of options.bookings) {
      const pid = b.partnerId || b.zoneId || (b.booth != null ? `stand-${b.booth}` : '');
      if (!pid) continue;
      const dayNum = String(b.day || '').slice(8) || '20';
      initialConfirmed.set(
        pid,
        tr(`Слот подтверждён: ${dayNum} мая · ${b.slot || '11:00'} (15 мин)`, `Booked: May ${dayNum} · ${b.slot || '11:00'} (15 min)`),
      );
    }
  }

  const state = {
    partners: Array.isArray(options.partners) && options.partners.length ? options.partners : [...PARTNERS_BOOTHS_9_31],
    query: '',
    category: 'all',
    bookmarks: new Set(options.bookmarks || []),
    bookingPartner: null,
    bookingDay: '2027-05-20',
    bookingSlot: '11:00',
    bookingTrack: 'bd', // 'bd' | 'rd' | 'gmp'
    bookingNote: '',
    confirmedBookings: initialConfirmed, // partnerId -> summary
    notice: '',
    noticeRoute: null, // { poiId, label }
  };

  function filteredPartners() {
    const q = state.query.trim().toLowerCase();
    return state.partners.filter(p => {
      if (state.category === 'saved' && !state.bookmarks.has(p.id)) return false;
      if (state.category !== 'all' && state.category !== 'saved' && p.category !== state.category) return false;
      if (!q) return true;
      const hay = [
        p.name, p.nameEn, `стенд ${p.booth}`, `booth ${p.booth}`, String(p.booth),
        p.descriptionRu, p.descriptionEn, ...(p.tags || []),
      ].join(' ').toLowerCase();
      return hay.includes(q);
    });
  }

  function render() {
    const lang = getLanguage();
    const list = filteredPartners();
    const root = h('section', { class: 'mss-module mss-partners-cat', 'aria-label': tr('Каталог партнёров и стендов', 'Partners & Exhibitors Catalog', lang) });

    root.append(
      h(
        'div',
        { class: 'mss-section-head' },
        h(
          'div',
          null,
          h('h3', { class: 'mss-title' }, tr('Партнёры и экспоненты', 'Partners & Exhibitors', lang)),
          h('p', { class: 'mss-subtitle' }, tr('Стенды №9–31 · запись на 15 мин с маршрутизацией к специалисту', 'Booths 9–31 · 15-min booth booking with specialist routing', lang)),
        ),
        h('span', { class: 'mss-pill mss-pill-teal mss-tnum' }, `${list.length} / ${state.partners.length}`),
      ),
      h(
        'div',
        { class: 'mss-search-wrap' },
        h('input', {
          type: 'search',
          name: 'partner-search',
          class: 'mss-search-input',
          placeholder: tr('Поиск компании, стенда (9–31) или темы…', 'Search company, booth (9–31) or topic…', lang),
          'aria-label': tr('Поиск по каталогу партнёров', 'Search partners catalog', lang),
          value: state.query,
        }),
      ),
      h(
        'div',
        { class: 'mss-chip-scroll', role: 'tablist' },
        ...categories.map(cat =>
          h('button', {
            type: 'button',
            role: 'tab',
            'aria-selected': String(state.category === cat.id),
            class: 'mss-chip' + (state.category === cat.id ? ' is-selected' : ''),
            dataset: { action: 'category', value: cat.id },
          }, tr(cat.ru, cat.en, lang)),
        ),
      ),
    );

    if (state.notice) {
      root.append(
        h(
          'div',
          { class: 'mss-inline-toast', role: 'status' },
          h('span', null, state.notice),
          state.noticeRoute
            ? h(
                'button',
                {
                  type: 'button',
                  class: 'mss-route-pill mss-route-pill-primary',
                  dataset: { action: 'route-notice', routePoi: state.noticeRoute.poiId, routeLabel: state.noticeRoute.label },
                },
                createRoutePinSvg(),
                h('span', null, tr('Маршрут', 'Route', lang)),
              )
            : null,
          h('button', { type: 'button', class: 'mss-btn-link', dataset: { action: 'dismiss-notice' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
        ),
      );
    }

    if (!list.length) {
      root.append(h('p', { class: 'mss-empty' }, tr('Партнёры по вашему запросу не найдены.', 'No exhibitors match your filter.', lang)));
    } else {
      const grid = h('div', { class: 'mss-card-list' });
      for (const p of list) {
        const saved = state.bookmarks.has(p.id);
        const booked = state.confirmedBookings.get(p.id);
        grid.append(
          h(
            'article',
            { class: 'mss-card mss-partner-card', dataset: { id: p.id } },
            h(
              'div',
              { class: 'mss-row-between' },
              h(
                'div',
                null,
                h('span', { class: 'mss-pill mss-pill-teal mss-tnum' }, tr(`Стенд №${p.booth}`, `Booth #${p.booth}`, lang)),
                h('h4', { class: 'mss-card-title mss-mt-6' }, lang === 'en' ? (p.nameEn || p.name) : p.name),
              ),
              h(
                'button',
                {
                  type: 'button',
                  class: 'mss-bookmark-btn' + (saved ? ' is-selected' : ''),
                  'aria-pressed': String(saved),
                  'aria-label': tr('В избранное', 'Bookmark exhibitor', lang),
                  dataset: { action: 'bookmark', id: p.id },
                },
                saved ? '★' : '☆',
              ),
            ),
            h('p', { class: 'mss-partner-desc' }, lang === 'en' ? (p.descriptionEn || p.descriptionRu) : p.descriptionRu),
            h(
              'div',
              { class: 'mss-tag-row' },
              ...(p.tags || []).map(tag => h('span', { class: 'mss-tag' }, tag)),
            ),
            booked
              ? h(
                  'div',
                  { class: 'mss-partner-booked-row mss-mt-8' },
                  h('p', { class: 'mss-pill mss-pill-safe' }, booked),
                  h(
                    'button',
                    {
                      type: 'button',
                      class: 'mss-route-pill mss-route-pill-primary',
                      dataset: {
                        action: 'route-map',
                        id: p.id,
                        routePoi: `booth_${p.booth}`,
                        routeLabel: `${tr(`Стенд №${p.booth}`, `Booth #${p.booth}`, lang)} · ${lang === 'en' ? (p.nameEn || p.name) : p.name}`,
                      },
                    },
                    createRoutePinSvg(),
                    h('span', null, tr('Маршрут на карте', 'Route on map', lang)),
                  ),
                )
              : null,
            h(
              'div',
              { class: 'mss-action-row mss-mt-10' },
              h('button', { type: 'button', class: 'mss-btn-secondary mss-btn-sm', dataset: { action: 'show-map', id: p.id } }, tr('На карте', 'On map', lang)),
              h('button', { type: 'button', class: 'mss-btn-primary mss-btn-sm', dataset: { action: 'open-booth-book', id: p.id } }, tr('Слот 15 мин', 'Book 15 min', lang)),
            ),
          ),
        );
      }
      root.append(grid);
    }

    // 15-Min Booth Booking Modal (Shared Booth Profile + Skill-Based Routing)
    if (state.bookingPartner) {
      const bp = state.bookingPartner;
      const days = [
        { id: '2027-05-20', ru: '20 мая', en: 'May 20' },
        { id: '2027-05-21', ru: '21 мая', en: 'May 21' },
        { id: '2027-05-22', ru: '22 мая', en: 'May 22' },
      ];
      const slots = ['10:00', '11:15', '12:30', '14:00', '15:30', '17:00'];
      const tracks = [
        { id: 'bd', ru: 'BD / Лицензирование', en: 'BD / Licensing' },
        { id: 'rd', ru: 'R&D / Наука', en: 'R&D / Science' },
        { id: 'gmp', ru: 'GMP / Производство', en: 'GMP / Manufacturing' },
      ];

      root.append(
        h(
          'div',
          { class: 'mss-sheet-backdrop', role: 'dialog', 'aria-modal': 'true', 'aria-label': tr('Запись на стенд', 'Booth Booking', lang) },
          h(
            'div',
            { class: 'mss-sheet' },
            h('div', { class: 'mss-sheet-handle', 'aria-hidden': 'true' }),
            h(
              'div',
              { class: 'mss-row-between' },
              h('h4', { class: 'mss-sheet-title' }, `${tr(`Стенд №${bp.booth}`, `Booth #${bp.booth}`, lang)} · ${lang === 'en' ? (bp.nameEn || bp.name) : bp.name}`),
              h('button', { type: 'button', class: 'mss-btn-ghost', dataset: { action: 'close-modal' }, 'aria-label': tr('Закрыть', 'Close', lang) }, '×'),
            ),
            h('p', { class: 'mss-subtitle' }, tr('15-минутная встреча на стенде · автоматический подбор профильного представителя.', '15-minute booth meeting · auto-routed to the matching specialist.', lang)),
            h('div', { class: 'mss-group-label' }, tr('День', 'Day', lang)),
            h(
              'div',
              { class: 'mss-chip-grid' },
              ...days.map(d =>
                h('button', {
                  type: 'button',
                  class: 'mss-chip' + (state.bookingDay === d.id ? ' is-selected' : ''),
                  dataset: { action: 'book-day', value: d.id },
                }, tr(d.ru, d.en, lang)),
              ),
            ),
            h('div', { class: 'mss-group-label' }, tr('Время (15 мин)', 'Time (15 min)', lang)),
            h(
              'div',
              { class: 'mss-chip-grid' },
              ...slots.map(sl =>
                h('button', {
                  type: 'button',
                  class: 'mss-chip mss-tnum' + (state.bookingSlot === sl ? ' is-selected' : ''),
                  dataset: { action: 'book-slot', value: sl },
                }, sl),
              ),
            ),
            h('div', { class: 'mss-group-label' }, tr('Профиль специалиста', 'Specialist track', lang)),
            h(
              'div',
              { class: 'mss-chip-grid' },
              ...tracks.map(tk =>
                h('button', {
                  type: 'button',
                  class: 'mss-chip' + (state.bookingTrack === tk.id ? ' is-selected' : ''),
                  dataset: { action: 'book-track', value: tk.id },
                }, tr(tk.ru, tk.en, lang)),
              ),
            ),
            h('textarea', {
              class: 'mss-textarea mss-mt-10',
              name: 'booth-note',
              rows: 2,
              maxlength: 240,
              placeholder: tr('Краткая non-confidential тема встречи (необязательно)', 'Short non-confidential agenda (optional)', lang),
              value: state.bookingNote,
            }),
            h(
              'button',
              { type: 'button', class: 'mss-btn-primary mss-wide mss-mt-12', dataset: { action: 'confirm-booth-book' } },
              tr('Забронировать 15 мин', 'Confirm 15-min booking', lang),
            ),
          ),
        ),
      );
    }

    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) {
      if (event.target.classList.contains('mss-sheet-backdrop')) {
        state.bookingPartner = null;
        render();
      }
      return;
    }
    const action = btn.dataset.action;
    const id = btn.dataset.id;
    const value = btn.dataset.value;

    if (action === 'category' && value) {
      state.category = value;
      render();
    } else if (action === 'dismiss-notice') {
      state.notice = '';
      state.noticeRoute = null;
      render();
    } else if (action === 'route-notice') {
      const poiId = btn.dataset.routePoi;
      const label = btn.dataset.routeLabel || '';
      if (poiId) {
        if (typeof options.onRouteToPoi === 'function') options.onRouteToPoi(poiId, label);
        else if (typeof window !== 'undefined' && typeof window.SBSRouteToPoi === 'function') {
          window.SBSRouteToPoi(poiId, label);
        }
      }
    } else if (action === 'route-map' && id) {
      const partner = state.partners.find(p => p.id === id);
      if (!partner) return;
      const resolved = resolveVenuePoi(partner, 'booth');
      const poiId = resolved?.poiId || `booth_${partner.booth}`;
      const label = `${tr(`Стенд №${partner.booth}`, `Booth #${partner.booth}`)} · ${partner.name}`;
      if (typeof options.onRouteToPoi === 'function') options.onRouteToPoi(poiId, label);
      else if (typeof window !== 'undefined' && typeof window.SBSRouteToPoi === 'function') {
        window.SBSRouteToPoi(poiId, label);
      }
    } else if (action === 'bookmark' && id) {
      if (state.bookmarks.has(id)) state.bookmarks.delete(id);
      else state.bookmarks.add(id);
      if (typeof options.onBookmark === 'function') options.onBookmark(id, state.bookmarks.has(id));
      render();
    } else if (action === 'show-map' && id) {
      const partner = state.partners.find(p => p.id === id);
      if (!partner) return;
      if (typeof document !== 'undefined') {
        document.dispatchEvent(new CustomEvent('sbs:show-on-map', { detail: { zoneId: partner.zoneId, booth: partner.booth, partner } }));
      }
      if (typeof options.onShowOnMap === 'function') options.onShowOnMap(partner);
      else {
        state.notice = tr(`Подсвечен стенд №${partner.booth} (${partner.name}) на карте площадки.`, `Highlighted Booth #${partner.booth} (${partner.nameEn || partner.name}) on venue map.`);
        render();
      }
    } else if (action === 'open-booth-book' && id) {
      state.bookingPartner = state.partners.find(p => p.id === id) || null;
      state.bookingNote = '';
      render();
    } else if (action === 'book-day' && value) {
      state.bookingDay = value;
      render();
    } else if (action === 'book-slot' && value) {
      state.bookingSlot = value;
      render();
    } else if (action === 'book-track' && value) {
      state.bookingTrack = value;
      render();
    } else if (action === 'close-modal') {
      state.bookingPartner = null;
      render();
    } else if (action === 'confirm-booth-book' && state.bookingPartner) {
      const bp = state.bookingPartner;
      const summary = tr(
        `Слот подтверждён: ${state.bookingDay.slice(8)} мая · ${state.bookingSlot} (15 мин)`,
        `Booked: May ${state.bookingDay.slice(8)} · ${state.bookingSlot} (15 min)`,
      );
      state.confirmedBookings.set(bp.id, summary);
      if (typeof options.onBookBooth === 'function') {
        options.onBookBooth({
          partner: bp,
          day: state.bookingDay,
          slot: state.bookingSlot,
          track: state.bookingTrack,
          note: state.bookingNote.trim(),
        });
      }
      state.bookingPartner = null;
      state.notice = `${bp.name}: ${summary}`;
      state.noticeRoute = {
        poiId: `booth_${bp.booth}`,
        label: `${tr(`Стенд №${bp.booth}`, `Booth #${bp.booth}`)} · ${bp.name}`,
      };
      render();
    }
  }

  function onInput(event) {
    if (event.target.name === 'partner-search') {
      state.query = event.target.value;
      const pos = event.target.selectionStart;
      render();
      const inputEl = container.querySelector('input[name="partner-search"]');
      if (inputEl) {
        inputEl.focus();
        if (typeof pos === 'number') inputEl.setSelectionRange(pos, pos);
      }
    } else if (event.target.name === 'booth-note') {
      state.bookingNote = event.target.value;
    }
  }

  container.addEventListener('click', onClick);
  container.addEventListener('input', onInput);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    getState: () => ({
      total: state.partners.length,
      bookmarks: [...state.bookmarks],
      bookings: [...state.confirmedBookings.keys()],
    }),
    destroy() {
      container.removeEventListener('click', onClick);
      container.removeEventListener('input', onInput);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 6. Personal Rotating QR Badge (Pure Canvas + 5-min TTL) & Scanner Drawer
// ---------------------------------------------------------------------------

export function mountQrBadgeDrawer(container, options = {}) {
  if (!container) throw new Error('mountQrBadgeDrawer requires a container element');
  const profile = options.profile || {
    id: 'SB-2027-042',
    name: 'Дарья Смирнова',
    company: 'Сириус Биотех',
    position: 'Head of R&D',
  };

  const state = {
    tab: 'badge', // 'badge' | 'scanner'
    nonce: 0,
    expiresAt: Date.now() + QR_TTL_SECONDS * 1000,
    payload: '',
    manualCode: '',
    scanResult: null,
    cameraActive: false,
    cameraStatus: '',
  };

  let countdownTimer = null;
  let mediaStream = null;
  let scanFrameId = null;

  function computeRotatingPayload() {
    const bucket = Math.floor(Date.now() / (QR_TTL_SECONDS * 1000));
    const sig = fastTokenHash(`${profile.id}|${bucket}|${state.nonce}|sbs2027`);
    // Compact vCard 3.0 + X-EVQR rotating token (fits cleanly in QR V5-V7)
    state.payload = [
      'BEGIN:VCARD',
      'VERSION:3.0',
      `FN:${String(profile.name || '').slice(0, 40)}`,
      `ORG:${String(profile.company || profile.organization || '').slice(0, 36)}`,
      `X-EVQR:sbs27:${profile.id}:${bucket}:${sig.slice(0, 10)}`,
      'END:VCARD',
    ].join('\n');
    state.expiresAt = (bucket + 1) * QR_TTL_SECONDS * 1000;
    return state.payload;
  }

  function stopCamera() {
    state.cameraActive = false;
    if (scanFrameId) {
      cancelAnimationFrame(scanFrameId);
      scanFrameId = null;
    }
    if (mediaStream) {
      for (const track of mediaStream.getTracks()) track.stop();
      mediaStream = null;
    }
  }

  function parseScannedCode(raw) {
    const text = String(raw || '').trim();
    if (!text) return null;

    // 5-Minute Meeting Check-in QR format: SBS-MEETING:<id>:TABLE-<N>
    const meetingMatch = /^SBS-MEETING:([^:\s]+):TABLE-(\d+)/i.exec(text);
    if (meetingMatch) {
      return {
        kind: 'meeting_checkin',
        meetingId: meetingMatch[1],
        table: Number(meetingMatch[2]),
        checkedInAt: new Date().toLocaleTimeString(getLanguage() === 'en' ? 'en-GB' : 'ru-RU', { hour: '2-digit', minute: '2-digit' }),
        raw: text,
      };
    }

    // Contact vCard 3.0 / X-EVQR format
    const fnMatch = /^FN:(.+)$/im.exec(text);
    const orgMatch = /^ORG:(.+)$/im.exec(text);
    const evqrMatch = /X-EVQR:sbs27:([^:\s]+):(\d+):([0-9a-f]+)/i.exec(text);
    if (fnMatch || evqrMatch) {
      return {
        kind: 'contact',
        personId: evqrMatch ? evqrMatch[1] : 'qr-contact',
        name: fnMatch ? fnMatch[1].trim() : (evqrMatch ? evqrMatch[1] : 'Участник'),
        company: orgMatch ? orgMatch[1].trim() : '',
        raw: text,
      };
    }

    return {
      kind: 'unknown',
      raw: text,
    };
  }

  function formatTtl(sec) {
    const s = Math.max(0, Math.floor(sec));
    const mm = String(Math.floor(s / 60)).padStart(2, '0');
    const ss = String(s % 60).padStart(2, '0');
    return `${mm}:${ss}`;
  }

  function updateCountdownDom() {
    const remaining = Math.ceil((state.expiresAt - Date.now()) / 1000);
    if (remaining <= 0) {
      computeRotatingPayload();
      render();
      return;
    }
    const label = container.querySelector('[data-role="qr-ttl-text"]');
    if (label) label.textContent = formatTtl(remaining);
    const prog = container.querySelector('[data-role="qr-ttl-bar"]');
    if (prog) prog.value = Math.max(0, Math.min(QR_TTL_SECONDS, remaining));
  }

  async function startCameraScan() {
    const lang = getLanguage();
    if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
      state.cameraStatus = tr('Камера недоступна — введите код вручную или используйте демо-скан.', 'Camera unavailable — enter code manually or try demo scan.', lang);
      render();
      return;
    }
    try {
      mediaStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
      state.cameraActive = true;
      state.cameraStatus = tr('Наведите камеру на QR-бейдж или столик встречи…', 'Point camera at QR badge or meeting table…', lang);
      render();
      const video = container.querySelector('video[data-role="qr-video"]');
      if (video) {
        video.srcObject = mediaStream;
        await video.play().catch(() => {});
      }
      if (typeof window !== 'undefined' && 'BarcodeDetector' in window) {
        const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
        const tick = async () => {
          if (!state.cameraActive || !video) return;
          try {
            const found = await detector.detect(video);
            if (found.length && found[0].rawValue) {
              handleScan(found[0].rawValue);
              return;
            }
          } catch { /* retry next frame */ }
          scanFrameId = requestAnimationFrame(tick);
        };
        scanFrameId = requestAnimationFrame(tick);
      } else {
        state.cameraStatus = tr('Камера активна. В этом браузере авто-детектор QR ограничен — можно вставить код ниже.', 'Camera active. BarcodeDetector is limited here — paste code below if needed.', lang);
        const stEl = container.querySelector('[data-role="camera-status"]');
        if (stEl) stEl.textContent = state.cameraStatus;
      }
    } catch {
      state.cameraStatus = tr('Нет доступа к камере. Проверьте разрешения браузера.', 'Camera access denied. Check browser permissions.', lang);
      render();
    }
  }

  function handleScan(raw) {
    stopCamera();
    state.scanResult = parseScannedCode(raw);
    if (state.scanResult && typeof options.onScan === 'function') {
      options.onScan(state.scanResult);
    }
    render();
  }

  function render() {
    const lang = getLanguage();
    if (!state.payload) computeRotatingPayload();
    const remainingSec = Math.max(0, Math.ceil((state.expiresAt - Date.now()) / 1000));

    const root = h('section', { class: 'mss-module mss-qr-drawer', 'aria-label': tr('QR-бейдж и сканер', 'QR Badge & Scanner', lang) });
    root.append(
      h(
        'div',
        { class: 'mss-section-head' },
        h('h3', { class: 'mss-title' }, tr('Цифровой QR-бейдж', 'Digital QR Badge', lang)),
        h('span', { class: 'mss-pill mss-pill-teal mss-tnum' }, 'vCard 3.0'),
      ),
      h(
        'div',
        { class: 'mss-segmented', role: 'tablist' },
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'badge'),
          class: 'mss-seg-btn' + (state.tab === 'badge' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'badge' },
        }, tr('Мой QR-бейдж', 'My QR Badge', lang)),
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(state.tab === 'scanner'),
          class: 'mss-seg-btn' + (state.tab === 'scanner' ? ' is-active' : ''),
          dataset: { action: 'tab', value: 'scanner' },
        }, tr('Сканер / Чек-ин', 'Scanner / Check-in', lang)),
      ),
    );

    if (state.tab === 'badge') {
      const canvas = h('canvas', { class: 'mss-qr-canvas', width: 240, height: 240, 'aria-label': tr('Персональный QR-код участника', 'Personal attendee QR code', lang) });
      const badgeCard = h(
        'div',
        { class: 'mss-card mss-qr-card' },
        // Mandatory white plate even in Dark Mode for camera scan contrast
        h('div', { class: 'mss-qr-white-plate' }, canvas),
        h('strong', { class: 'mss-card-title mss-mt-10' }, profile.name || 'Участник'),
        h('p', { class: 'mss-meta' }, [profile.position, profile.company || profile.organization].filter(Boolean).join(' · ')),
        h(
          'div',
          { class: 'mss-qr-ttl-box' },
          h(
            'div',
            { class: 'mss-row-between' },
            h('span', { class: 'mss-meta' }, tr('Ротация токена безопасности (TTL 5 мин)', 'Rotating security token (5-min TTL)', lang)),
            h('strong', { class: 'mss-tnum mss-ttl-clock', dataset: { role: 'qr-ttl-text' } }, formatTtl(remainingSec)),
          ),
          h('progress', { class: 'mss-progress mss-mt-6', max: QR_TTL_SECONDS, value: remainingSec, dataset: { role: 'qr-ttl-bar' } }),
        ),
        h(
          'div',
          { class: 'mss-action-row mss-mt-12' },
          h('button', { type: 'button', class: 'mss-btn-secondary mss-btn-sm', dataset: { action: 'rotate-qr' } }, tr('Обновить код', 'Rotate now', lang)),
          h('button', { type: 'button', class: 'mss-btn-primary mss-btn-sm', dataset: { action: 'copy-vcard' } }, tr('Копировать vCard', 'Copy vCard', lang)),
        ),
      );
      root.append(badgeCard);
      container.replaceChildren(root);
      renderQrToCanvas(canvas, state.payload, { pixelSize: 240, quietModules: 4 });
    } else {
      const scanCard = h('div', { class: 'mss-card mss-scanner-card' });
      scanCard.append(
        h('p', { class: 'mss-subtitle' }, tr('Сканируйте QR-бейдж для обмена контактами или QR-код столика в первые 5 минут встречи (защита от auto-release).', 'Scan an attendee badge to exchange contacts, or scan a meeting table QR within 5 min to prevent auto-release.', lang)),
      );

      if (state.cameraActive) {
        scanCard.append(
          h('video', { class: 'mss-qr-video', playsinline: true, muted: true, dataset: { role: 'qr-video' } }),
          h('button', { type: 'button', class: 'mss-btn-secondary mss-wide mss-mt-8', dataset: { action: 'stop-camera' } }, tr('Остановить камеру', 'Stop camera', lang)),
        );
      } else {
        scanCard.append(
          h('button', { type: 'button', class: 'mss-btn-primary mss-wide mss-mt-10', dataset: { action: 'start-camera' } }, tr('Открыть камеру сканера', 'Open scanner camera', lang)),
        );
      }

      if (state.cameraStatus) {
        scanCard.append(h('p', { class: 'mss-meta mss-mt-8', dataset: { role: 'camera-status' }, role: 'status' }, state.cameraStatus));
      }

      scanCard.append(
        h(
          'form',
          { class: 'mss-manual-scan mss-mt-12', dataset: { action: 'manual-scan' } },
          h('input', {
            type: 'text',
            name: 'qr-manual',
            class: 'mss-search-input',
            placeholder: tr('Или вставьте код (X-EVQR / SBS-MEETING:…)', 'Or paste code (X-EVQR / SBS-MEETING:…)', lang),
            value: state.manualCode,
          }),
          h('button', { type: 'submit', class: 'mss-btn-secondary mss-btn-sm' }, tr('Проверить', 'Resolve', lang)),
        ),
        h(
          'div',
          { class: 'mss-action-row mss-mt-10' },
          h('button', { type: 'button', class: 'mss-btn-ghost mss-btn-sm', dataset: { action: 'demo-contact-scan' } }, tr('Демо: контакт', 'Demo: contact', lang)),
          h('button', { type: 'button', class: 'mss-btn-ghost mss-btn-sm', dataset: { action: 'demo-checkin-scan' } }, tr('Демо: чек-ин 5 мин', 'Demo: 5-min check-in', lang)),
        ),
      );

      if (state.scanResult) {
        const sr = state.scanResult;
        if (sr.kind === 'meeting_checkin') {
          scanCard.append(
            h(
              'div',
              { class: 'mss-scan-result mss-scan-ok mss-mt-12', role: 'status' },
              h('strong', null, tr(`Чек-ин подтверждён · Стол №${sr.table}`, `Check-in confirmed · Table #${sr.table}`, lang)),
              h('p', { class: 'mss-meta' }, tr(`Встреча ${sr.meetingId} закреплена в ${sr.checkedInAt} (5-мин auto-release отключён).`, `Meeting ${sr.meetingId} locked at ${sr.checkedInAt} (5-min auto-release cancelled).`, lang)),
            ),
          );
        } else if (sr.kind === 'contact') {
          scanCard.append(
            h(
              'div',
              { class: 'mss-scan-result mss-scan-ok mss-mt-12', role: 'status' },
              h('strong', null, `${tr('Контакт считан', 'Contact scanned', lang)}: ${sr.name}`),
              sr.company ? h('p', { class: 'mss-meta' }, sr.company) : null,
            ),
          );
        } else {
          scanCard.append(
            h('div', { class: 'mss-scan-result mss-mt-12', role: 'status' }, tr('Неизвестный формат QR-кода.', 'Unrecognized QR payload.', lang)),
          );
        }
      }

      root.append(scanCard);
      container.replaceChildren(root);
    }
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    const value = btn.dataset.value;

    if (action === 'tab' && value) {
      if (value !== 'scanner') stopCamera();
      state.tab = value;
      render();
    } else if (action === 'rotate-qr') {
      state.nonce++;
      computeRotatingPayload();
      render();
    } else if (action === 'copy-vcard') {
      if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
        navigator.clipboard.writeText(state.payload).catch(() => {});
      }
      if (typeof options.onCopy === 'function') options.onCopy(state.payload);
    } else if (action === 'start-camera') {
      startCameraScan();
    } else if (action === 'stop-camera') {
      stopCamera();
      render();
    } else if (action === 'demo-contact-scan') {
      handleScan('BEGIN:VCARD\nVERSION:3.0\nFN:Елена Соколова\nORG:Генериум\nX-EVQR:sbs27:demo-pharma-1:999:a1b2c3d4e5\nEND:VCARD');
    } else if (action === 'demo-checkin-scan') {
      handleScan('SBS-MEETING:MTG-2027-014:TABLE-7');
    }
  }

  function onInput(event) {
    if (event.target.name === 'qr-manual') state.manualCode = event.target.value;
  }

  function onSubmit(event) {
    if (!event.target.matches('form[data-action="manual-scan"]')) return;
    event.preventDefault();
    if (state.manualCode.trim()) handleScan(state.manualCode.trim());
  }

  container.addEventListener('click', onClick);
  container.addEventListener('input', onInput);
  container.addEventListener('submit', onSubmit);
  langListeners.add(render);

  computeRotatingPayload();
  render();
  if (typeof setInterval !== 'undefined') {
    countdownTimer = setInterval(updateCountdownDom, 1000);
  }

  return {
    rerender: render,
    rotate() {
      state.nonce++;
      computeRotatingPayload();
      render();
    },
    getState: () => ({
      tab: state.tab,
      payload: state.payload,
      expiresAt: state.expiresAt,
      scanResult: state.scanResult,
    }),
    destroy() {
      stopCamera();
      if (countdownTimer) clearInterval(countdownTimer);
      container.removeEventListener('click', onClick);
      container.removeEventListener('input', onInput);
      container.removeEventListener('submit', onSubmit);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 7. 30-Min Meeting Availability Grid (May 20-22, 2027)
// ---------------------------------------------------------------------------

const SUMMIT_DAYS = Object.freeze([
  { iso: '2027-05-20', ru: '20 мая · Чт', en: 'May 20 · Thu' },
  { iso: '2027-05-21', ru: '21 мая · Пт', en: 'May 21 · Fri' },
  { iso: '2027-05-22', ru: '22 мая · Сб', en: 'May 22 · Sat' },
]);

function generateDaySlots() {
  const slots = [];
  for (let min = 9 * 60; min < 19 * 60; min += 30) {
    const h0 = String(Math.floor(min / 60)).padStart(2, '0');
    const m0 = String(min % 60).padStart(2, '0');
    const h1 = String(Math.floor((min + 30) / 60)).padStart(2, '0');
    const m1 = String((min + 30) % 60).padStart(2, '0');
    slots.push({ start: `${h0}:${m0}`, end: `${h1}:${m1}`, minutes: min });
  }
  return slots;
}

const DAY_SLOTS_30M = generateDaySlots();

export function slotsToApiIntervals(selectedMap, tzOffset = '+03:00') {
  const items = [];
  for (const day of SUMMIT_DAYS) {
    const set = selectedMap.get(day.iso);
    if (!set || !set.size) continue;
    const sorted = DAY_SLOTS_30M.filter(s => set.has(s.start));
    let rangeStart = null;
    let prevEnd = null;
    for (const s of sorted) {
      if (rangeStart === null) {
        rangeStart = s.start;
        prevEnd = s.end;
      } else if (s.start === prevEnd) {
        prevEnd = s.end;
      } else {
        items.push({ start: `${day.iso}T${rangeStart}:00${tzOffset}`, end: `${day.iso}T${prevEnd}:00${tzOffset}` });
        rangeStart = s.start;
        prevEnd = s.end;
      }
    }
    if (rangeStart !== null) {
      items.push({ start: `${day.iso}T${rangeStart}:00${tzOffset}`, end: `${day.iso}T${prevEnd}:00${tzOffset}` });
    }
  }
  return { items };
}

export function mountAvailabilityGrid(container, options = {}) {
  if (!container) throw new Error('mountAvailabilityGrid requires a container element');
  const state = {
    activeDay: SUMMIT_DAYS[0].iso,
    selected: new Map(SUMMIT_DAYS.map(d => [d.iso, new Set()])),
    busy: new Map(SUMMIT_DAYS.map(d => [d.iso, new Set()])),
    status: '',
  };

  // Seed initial intervals if passed (matching GET /api/v1/meeting-availability format)
  if (Array.isArray(options.initialItems)) {
    for (const item of options.initialItems) {
      const dayIso = String(item.start || '').slice(0, 10);
      const startHm = String(item.start || '').slice(11, 16);
      const endHm = String(item.end || '').slice(11, 16);
      const daySet = state.selected.get(dayIso);
      if (!daySet) continue;
      for (const s of DAY_SLOTS_30M) {
        if (s.start >= startHm && s.end <= endHm) daySet.add(s.start);
      }
    }
  } else {
    // Sensible default availability for May 20 morning & afternoon
    for (const hm of ['10:00', '10:30', '11:00', '11:30', '14:00', '14:30', '15:00', '15:30']) {
      state.selected.get('2027-05-20').add(hm);
    }
  }

  if (Array.isArray(options.busySlots)) {
    for (const b of options.busySlots) {
      const dayIso = String(b.day || b.start || '').slice(0, 10);
      const hm = String(b.time || String(b.start || '').slice(11, 16));
      state.busy.get(dayIso)?.add(hm);
    }
  }

  function render() {
    const lang = getLanguage();
    const daySelected = state.selected.get(state.activeDay);
    const dayBusy = state.busy.get(state.activeDay);
    let totalSlots = 0;
    for (const s of state.selected.values()) totalSlots += s.size;

    const root = h('section', { class: 'mss-module mss-availability', 'aria-label': tr('Сетка доступности встреч', 'Meeting Availability Grid', lang) });

    root.append(
      h(
        'div',
        { class: 'mss-section-head' },
        h(
          'div',
          null,
          h('h3', { class: 'mss-title' }, tr('Моё время для встреч', 'Meeting Availability', lang)),
          h('p', { class: 'mss-subtitle' }, tr('30-минутные слоты · 20–22 мая 2027 · МСК (UTC+3)', '30-minute slots · May 20–22, 2027 · MSK (UTC+3)', lang)),
        ),
        h('span', { class: 'mss-pill mss-pill-teal mss-tnum' }, tr(`${totalSlots} слотов`, `${totalSlots} slots`, lang)),
      ),
      h(
        'div',
        { class: 'mss-segmented', role: 'tablist' },
        ...SUMMIT_DAYS.map(d => {
          const cnt = state.selected.get(d.iso).size;
          return h('button', {
            type: 'button',
            role: 'tab',
            'aria-selected': String(state.activeDay === d.iso),
            class: 'mss-seg-btn' + (state.activeDay === d.iso ? ' is-active' : ''),
            dataset: { action: 'day', value: d.iso },
          }, `${tr(d.ru, d.en, lang)} (${cnt})`);
        }),
      ),
      h(
        'div',
        { class: 'mss-preset-row' },
        h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'preset', value: 'morning' } }, tr('Утро (09–13)', 'Morning (09–13)', lang)),
        h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'preset', value: 'afternoon' } }, tr('День (13–19)', 'Afternoon (13–19)', lang)),
        h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'preset', value: 'all' } }, tr('Весь день', 'Full day', lang)),
        h('button', { type: 'button', class: 'mss-chip', dataset: { action: 'preset', value: 'clear' } }, tr('Очистить', 'Clear', lang)),
      ),
    );

    const grid = h('div', { class: 'mss-slot-grid', role: 'group', 'aria-label': tr('Временные слоты', 'Time slots', lang) });
    for (const slot of DAY_SLOTS_30M) {
      const isBusy = dayBusy.has(slot.start);
      const isSelected = !isBusy && daySelected.has(slot.start);
      grid.append(
        h(
          'button',
          {
            type: 'button',
            class: 'mss-slot-cell mss-tnum' + (isBusy ? ' is-busy' : isSelected ? ' is-selected' : ''),
            disabled: isBusy,
            'aria-pressed': String(isSelected),
            dataset: { action: 'toggle-slot', value: slot.start },
          },
          h('strong', null, slot.start),
          h('small', null, isBusy ? tr('Занято', 'Busy', lang) : `${slot.start}–${slot.end}`),
        ),
      );
    }

    root.append(
      grid,
      h(
        'div',
        { class: 'mss-avail-foot mss-mt-12' },
        state.status ? h('p', { class: 'mss-meta', role: 'status' }, state.status) : null,
        h('button', { type: 'button', class: 'mss-btn-primary mss-wide', dataset: { action: 'save' } }, tr('Сохранить доступность', 'Save availability', lang)),
      ),
    );

    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    const value = btn.dataset.value;
    const daySet = state.selected.get(state.activeDay);
    const dayBusy = state.busy.get(state.activeDay);

    if (action === 'day' && value) {
      state.activeDay = value;
      state.status = '';
      render();
    } else if (action === 'toggle-slot' && value && !dayBusy.has(value)) {
      if (daySet.has(value)) daySet.delete(value);
      else daySet.add(value);
      state.status = '';
      render();
    } else if (action === 'preset' && value) {
      daySet.clear();
      if (value === 'morning') {
        for (const s of DAY_SLOTS_30M) if (s.minutes < 13 * 60 && !dayBusy.has(s.start)) daySet.add(s.start);
      } else if (value === 'afternoon') {
        for (const s of DAY_SLOTS_30M) if (s.minutes >= 13 * 60 && !dayBusy.has(s.start)) daySet.add(s.start);
      } else if (value === 'all') {
        for (const s of DAY_SLOTS_30M) if (!dayBusy.has(s.start)) daySet.add(s.start);
      }
      state.status = '';
      render();
    } else if (action === 'save') {
      const payload = slotsToApiIntervals(state.selected);
      state.status = tr(`Сохранено интервалов: ${payload.items.length}`, `Saved ${payload.items.length} availability intervals`);
      if (typeof options.onSave === 'function') options.onSave(payload);
      render();
    }
  }

  container.addEventListener('click', onClick);
  langListeners.add(render);
  render();

  return {
    rerender: render,
    getPayload: () => slotsToApiIntervals(state.selected),
    destroy() {
      container.removeEventListener('click', onClick);
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 8. Theme Toggle (Light/Dark) + RU/EN Language Toggle
// ---------------------------------------------------------------------------

export function mountThemeAndLangControls(container, options = {}) {
  if (!container) throw new Error('mountThemeAndLangControls requires a container element');

  function render() {
    const lang = getLanguage();
    const theme = getTheme();
    const root = h(
      'div',
      { class: 'mss-controls-bar', role: 'group', 'aria-label': tr('Тема и язык', 'Theme and language', lang) },
      h(
        'button',
        {
          type: 'button',
          class: 'mss-toggle-pill',
          'aria-pressed': String(theme === 'dark'),
          dataset: { action: 'toggle-theme' },
        },
        theme === 'dark' ? tr('☀ Светлая', '☀ Light', lang) : tr('☾ Тёмная', '☾ Dark', lang),
      ),
      h(
        'button',
        {
          type: 'button',
          class: 'mss-toggle-pill',
          'aria-label': tr('Переключить язык', 'Switch language', lang),
          dataset: { action: 'toggle-lang' },
        },
        lang === 'ru' ? 'RU → EN' : 'EN → RU',
      ),
    );
    container.replaceChildren(root);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    if (btn.dataset.action === 'toggle-theme') {
      const next = getTheme() === 'dark' ? 'light' : 'dark';
      setTheme(next);
      if (typeof options.onThemeChange === 'function') options.onThemeChange(next);
    } else if (btn.dataset.action === 'toggle-lang') {
      const next = getLanguage() === 'ru' ? 'en' : 'ru';
      setLanguage(next);
      if (typeof options.onLanguageChange === 'function') options.onLanguageChange(next);
    }
  }

  container.addEventListener('click', onClick);
  langListeners.add(render);
  themeListeners.add(render);
  render();

  return {
    rerender: render,
    destroy() {
      container.removeEventListener('click', onClick);
      langListeners.delete(render);
      themeListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 9. Contextual "Where to Next · Route" Card (Home / Hub)
// ---------------------------------------------------------------------------

export function mountNextRouteCard(container, options = {}) {
  if (!container) throw new Error('mountNextRouteCard requires a container element');
  let selectedId = null;

  const getItems = () => {
    try {
      const raw = typeof options.getSuggestions === 'function'
        ? options.getSuggestions()
        : (typeof window !== 'undefined' && typeof window.SBSGetUpcomingRouteSuggestions === 'function'
            ? window.SBSGetUpcomingRouteSuggestions()
            : []);
      return Array.isArray(raw) ? raw.filter(item => item && item.poiId) : [];
    } catch {
      return [];
    }
  };

  function kindBadge(item, lang) {
    if (item.kind === 'meeting') {
      return item.status === 'accepted'
        ? tr('Встреча 1:1 · Подтверждена', '1:1 Meeting · Confirmed', lang)
        : tr('Встреча 1:1', '1:1 Meeting', lang);
    }
    if (item.kind === 'booth') return tr('Слот на стенде · 15 мин', 'Booth Slot · 15 min', lang);
    return tr('Вы записаны · Сессия', 'Enrolled · Session', lang);
  }

  function render() {
    const lang = getLanguage();
    const items = getItems();
    if (!items.length) {
      container.replaceChildren();
      container.hidden = true;
      return;
    }
    container.hidden = false;
    let active = items.find(it => it.id === selectedId) || items[0];
    selectedId = active.id;

    const card = h(
      'section',
      {
        class: 'mss-card mss-next-route-card',
        'aria-label': tr('Куда идти дальше · Маршрут', 'Where to next · Route', lang),
      },
      h(
        'div',
        { class: 'mss-next-route-head' },
        h(
          'span',
          { class: 'mss-next-route-eyebrow' },
          createRoutePinSvg('mss-next-route-pin'),
          h('span', null, tr('Куда идти дальше · Маршрут', 'Where to next · Route', lang)),
        ),
        h(
          'span',
          { class: 'mss-pill ' + (active.kind === 'meeting' ? 'mss-pill-safe' : 'mss-pill-teal') },
          kindBadge(active, lang),
        ),
      ),
      h('h3', { class: 'mss-next-route-title' }, active.title || active.poiLabel),
      h(
        'div',
        { class: 'mss-next-route-meta' },
        active.timeLabel ? h('span', { class: 'mss-next-route-time mss-tnum' }, active.timeLabel) : null,
        h('span', { class: 'mss-next-route-zone' }, `${active.poiShortLabel || active.poiLabel} · ${tr('2 этаж', 'Floor 2', lang)}`),
      ),
    );

    if (items.length > 1) {
      const pills = h('div', { class: 'mss-chip-scroll mss-next-route-pills', role: 'tablist', 'aria-label': tr('Ближайшие события', 'Upcoming events', lang) });
      for (const item of items.slice(0, 6)) {
        const isSel = item.id === active.id;
        const shortTime = item.shortTime || (item.timeLabel ? String(item.timeLabel).split('·').pop().trim() : '');
        const label = [shortTime, item.title].filter(Boolean).join(' · ');
        pills.append(
          h(
            'button',
            {
              type: 'button',
              role: 'tab',
              'aria-selected': String(isSel),
              class: 'mss-chip mss-next-route-pill' + (isSel ? ' is-selected' : ''),
              dataset: { action: 'pick-route-item', id: item.id },
            },
            label.length > 32 ? label.slice(0, 31) + '…' : label,
          ),
        );
      }
      card.append(pills);
    }

    card.append(
      h(
        'div',
        { class: 'mss-next-route-actions' },
        h(
          'button',
          {
            type: 'button',
            class: 'mss-btn-primary mss-wide mss-next-route-cta',
            dataset: {
              action: 'plot-route',
              routePoi: active.poiId,
              routeLabel: active.title || active.poiLabel,
              routeKind: active.kind || 'session',
            },
          },
          createRoutePinSvg(),
          h('span', null, tr('Отметить маршрут на карте', 'Plot route on map', lang)),
        ),
      ),
    );

    container.replaceChildren(card);
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action]');
    if (!btn || !container.contains(btn)) return;
    const action = btn.dataset.action;
    if (action === 'pick-route-item' && btn.dataset.id) {
      selectedId = btn.dataset.id;
      render();
    } else if (action === 'plot-route' && btn.dataset.routePoi) {
      event.preventDefault();
      event.stopPropagation();
      const poiId = btn.dataset.routePoi;
      const label = btn.dataset.routeLabel || '';
      const kind = btn.dataset.routeKind || '';
      if (typeof options.onRouteToPoi === 'function') {
        options.onRouteToPoi(poiId, label, kind);
      } else if (typeof window !== 'undefined' && typeof window.SBSRouteToPoi === 'function') {
        window.SBSRouteToPoi(poiId, label);
      }
    }
  }

  const onSuggestionsChanged = () => render();
  container.addEventListener('click', onClick);
  if (typeof document !== 'undefined') {
    document.addEventListener('sbs:route-suggestions-changed', onSuggestionsChanged);
  }
  langListeners.add(render);
  render();

  return {
    rerender: render,
    destroy() {
      container.removeEventListener('click', onClick);
      if (typeof document !== 'undefined') {
        document.removeEventListener('sbs:route-suggestions-changed', onSuggestionsChanged);
      }
      langListeners.delete(render);
    },
  };
}

// ---------------------------------------------------------------------------
// 10. Unified Mountable Hub (Hosts all 7 modules cleanly with Theme/Lang bar)
// ---------------------------------------------------------------------------

export function mountMssHub(container, options = {}) {
  if (!container) throw new Error('mountMssHub requires a container element');
  const recsys = options.recsys || new EdgeRecSys({
    userId: options.profile?.id || 'me',
    userProfile: options.userProfile,
  });

  const tabs = [
    { id: 'matches', ru: 'Топ-3', en: 'Top 3' },
    { id: 'onboarding', ru: 'Онбординг', en: 'Onboarding' },
    { id: 'polls', ru: 'Опросы', en: 'Polls' },
    { id: 'session', ru: 'Q&A / ★', en: 'Q&A / ★' },
    { id: 'partners', ru: 'Партнёры', en: 'Partners' },
    { id: 'qr', ru: 'QR-бейдж', en: 'QR Badge' },
    { id: 'availability', ru: 'Слоты', en: 'Slots' },
  ];

  let activeTab = options.initialTab || 'matches';
  let activeCtrl = null;
  let controlsCtrl = null;

  function render() {
    const lang = getLanguage();
    activeCtrl?.destroy();
    controlsCtrl?.destroy();

    const controlsSlot = h('div', { class: 'mss-hub-controls' });
    const nav = h(
      'div',
      { class: 'mss-chip-scroll mss-hub-tabs', role: 'tablist' },
      ...tabs.map(tb =>
        h('button', {
          type: 'button',
          role: 'tab',
          'aria-selected': String(activeTab === tb.id),
          class: 'mss-chip' + (activeTab === tb.id ? ' is-selected' : ''),
          dataset: { action: 'hub-tab', value: tb.id },
        }, tr(tb.ru, tb.en, lang)),
      ),
    );
    const stage = h('div', { class: 'mss-hub-stage' });
    const shell = h(
      'div',
      { class: 'mss-hub' },
      h(
        'div',
        { class: 'mss-row-between mss-hub-header' },
        h('strong', { class: 'mss-hub-brand' }, tr('Сириус.Биотех 2027', 'Sirius.Biotech 2027', lang)),
        controlsSlot,
      ),
      nav,
      stage,
    );
    container.replaceChildren(shell);

    controlsCtrl = mountThemeAndLangControls(controlsSlot);

    if (activeTab === 'onboarding') {
      activeCtrl = mountOnboardingSheet(stage, {
        recsys,
        profile: options.profile,
        onComplete: () => { activeTab = 'matches'; render(); },
        onSkip: () => { activeTab = 'matches'; render(); },
      });
    } else if (activeTab === 'matches') {
      activeCtrl = mountTopMatchesDeck(stage, {
        recsys,
        userProfile: options.userProfile,
        candidates: options.candidates,
        onOpenOnboarding: () => { activeTab = 'onboarding'; render(); },
      });
    } else if (activeTab === 'polls') {
      activeCtrl = mountLivePolls(stage, options.pollsOptions);
    } else if (activeTab === 'session') {
      activeCtrl = mountSessionEngage(stage, options.sessionOptions);
    } else if (activeTab === 'partners') {
      activeCtrl = mountPartnersCatalog(stage, options.partnersOptions);
    } else if (activeTab === 'qr') {
      activeCtrl = mountQrBadgeDrawer(stage, { profile: options.profile, ...(options.qrOptions || {}) });
    } else if (activeTab === 'availability') {
      activeCtrl = mountAvailabilityGrid(stage, options.availabilityOptions);
    }
  }

  function onClick(event) {
    const btn = event.target.closest('button[data-action="hub-tab"]');
    if (!btn || !container.contains(btn)) return;
    activeTab = btn.dataset.value || 'matches';
    render();
  }

  container.addEventListener('click', onClick);
  langListeners.add(render);
  render();

  return {
    switchTab(tabId) {
      activeTab = tabId;
      render();
    },
    destroy() {
      activeCtrl?.destroy();
      controlsCtrl?.destroy();
      container.removeEventListener('click', onClick);
      langListeners.delete(render);
    },
  };
}

export const SBSMssModules = Object.freeze({
  mountOnboardingSheet,
  mountTopMatchesDeck,
  mountLivePolls,
  mountSessionEngage,
  mountPartnersCatalog,
  mountQrBadgeDrawer,
  mountAvailabilityGrid,
  mountThemeAndLangControls,
  mountNextRouteCard,
  mountMssHub,
  resolveVenuePoi,
  createRoutePinSvg,
  generateQrMatrix,
  renderQrToCanvas,
  slotsToApiIntervals,
  getTheme,
  setTheme,
  getLanguage,
  setLanguage,
  VENUE_FLOOR2_POIS,
  ONBOARDING_SCHEMA,
  PARTNERS_BOOTHS_9_31,
});

if (typeof window !== 'undefined') {
  window.SBSMssModules = SBSMssModules;
}

export default SBSMssModules;
