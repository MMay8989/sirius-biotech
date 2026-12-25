/**
 * Sirius.Biotech 2027 — On-Device Private RecSys Engine (Pure ES6, Zero WASM/Eval)
 *
 * Implements:
 * - SBSV binary INT8 128D vector pack decoder/encoder
 * - Fast <0.1ms INT8 vector similarity (dotInt8)
 * - <1ms Rocchio real-time preference vector update
 * - 32D LocalLinUCB with <2ms Sherman-Morrison incremental inverse update
 *   strictly over local private normalized dwell/skip signals (never uploaded;
 *   wiped cleanly via clearAccount(userId))
 * - 3-Axis Biotech Compatibility Matrix (Role/Goal Supply<->Demand, Stage-Gate,
 *   Modality x Therapeutic Area with hobby noise hygiene)
 * - Harmonic mutual score with asymmetric spam veto
 * - 4 Diagnostic Hide Reasons (already_know, wrong_role_stage, no_time_today,
 *   not_my_topic) + Goldilocks XAI Scrutability + Congestion Shadow Pricing +
 *   MMR Diversity + Calibrated Abstention (Variable Slate Size)
 */

export const SBSV_MAGIC = 'SBSV';
export const DEFAULT_VECTOR_DIM = 128;
export const LINUCB_DIM = 32;
export const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000; // 7-day account-scoped TTL
const IDB_NAME = 'sbs-edge-recsys-v1';
const IDB_STORE = 'accounts';

export const SBSV_KINDS = Object.freeze({
  0: 'person_seek',
  1: 'person_offer',
  2: 'partner',
  3: 'session',
  4: 'news',
  5: 'chip',
});

const KIND_TO_CODE = Object.freeze({
  person_seek: 0,
  person_offer: 1,
  partner: 2,
  session: 3,
  news: 4,
  chip: 5,
});

export const HIDE_REASONS = Object.freeze({
  ALREADY_KNOW: 'already_know',
  WRONG_ROLE_STAGE: 'wrong_role_stage',
  NO_TIME_TODAY: 'no_time_today',
  NOT_MY_TOPIC: 'not_my_topic',
});

export const BIOTECH_ROLES = Object.freeze([
  'pharma',
  'startup',
  'investor',
  'academia',
  'early_career',
  'cro_cdmo',
]);

export const BIOTECH_STAGES = Object.freeze([
  'discovery',
  'preclinical',
  'clinical_1_2',
  'clinical_3_gmp',
]);

export const CAREER_STAGES = Object.freeze([
  'student_phd',
  'postdoc_junior',
  'senior_pi',
  'tto_transfer',
]);

export const BIOTECH_MODALITIES = Object.freeze([
  'small_molecules',
  'biologics_adc',
  'cell_gene',
  'rna_mrna',
  'ai_diagnostics',
  'gmp_cdmo',
]);

export const BIOTECH_TAS = Object.freeze([
  'oncology',
  'immunology',
  'cns',
  'rare_orphan',
  'metabolic_infectious',
  'platform_agnostic',
]);

// Non-professional hobby noise stop-list (excluded before similarity & XAI)
export const IGNORED_HOBBY_TOPICS = new Set([
  'шашки', 'шахматы', 'велопрогулки', 'выпечка', 'выпечка хлеба', 'гитара',
  'игра на гитаре', 'кошки', 'собаки', 'животные', 'настольные игры', 'хор',
  'любительский хор', 'путешествия', 'спорт', 'кулинария', 'фотография',
  'пеший туризм', 'книжный клуб', 'поэзия', 'чтение', 'литература', 'музыка',
  'animals', 'music', 'cooking', 'board_games', 'gardening', 'sports', 'chess',
  'guitar', 'travel', 'cats', 'hiking', 'baking', 'coffee',
]);

const ROLE_PATTERNS = [
  ['investor', /\b(инвест|венчур|фонд|капитал|vc|cvc|capital|ventures|fund|angel|grant)\b/i],
  ['cro_cdmo', /\b(cro|cdmo|cmo|контрактн|доклиническ.*центр|gmp.?производ|химмед|хеликон|диаэм|физлабприбор|биолабмикс|владисарт|аналитик.*услуг)\b/i],
  ['early_career', /\b(студент|аспирант|магистрант|постдок|младш|стажер|стажёр|выпускник|phd|student|postdoc|junior|intern|early_career|early career)\b/i],
  ['startup', /\b(стартап|основател|соосновател|терапьютикс|startup|founder|co-founder|therapeutics|biotech|asset_owner|spinout|спинаут)\b/i],
  ['pharma', /\b(фарма|фарм|pharma|биокад|генериум|р-фарм|астразенека|герофарм|озон фарма|bd|business development|in-licensing|скаутинг|scouting|corp_bd)\b/i],
  ['academia', /\b(институт|университет|академ|нии|ран|мгу|сириус|сколтех|лаборатори|профессор|учен|учён|academia|university|institute|scientist|pi|tto|researcher)\b/i],
];

const STAGE_SYNONYMS = [
  ['discovery', /\b(discovery|target|мишен|скрининг|ранн|hit-to-lead|фундаментал|идея)\b/i],
  ['preclinical', /\b(preclinical|ind|доклиник|доклинич|seed|посевн|glp|токсикологи|dmpk)\b/i],
  ['clinical_1_2', /\b(phase\s*i|phase\s*1|phase\s*2|phase\s*ii|фаза\s*[12]|ки\s*phase\s*i|series\s*[ab]|раунд\s*[ab]|клиническ.*1|клиническ.*2|clinical_1_2)\b/i],
  ['clinical_3_gmp', /\b(phase\s*iii|phase\s*3|фаза\s*3|коммерц|commercial|gmp|регистрац|ctd|масштабирован|поздн|late.?stage|clinical_3_gmp|серийн)\b/i],
];

const CAREER_STAGE_SYNONYMS = [
  ['student_phd', /\b(студент|аспирант|магистрант|student|phd|student_phd)\b/i],
  ['postdoc_junior', /\b(постдок|младш|выпускник|postdoc|junior|postdoc_junior)\b/i],
  ['senior_pi', /\b(ведущ|руководител|заведующ|профессор|директор|senior|pi|lead|head|senior_pi)\b/i],
  ['tto_transfer', /\b(tto|трансфер|патент|ip|коммерциализац|tto_transfer)\b/i],
];

const MODALITY_SYNONYMS = [
  ['small_molecules', /\b(small.?mol|мал.*молекул|медхими|protac|kras|киназ|синтез|скрининг|qsar|химрар)\b/i],
  ['biologics_adc', /\b(biologic|биопрепарат|антител|mab|adc|конъюгат|белк|рекомбинант|пептид|онкоантител|мабскейл)\b/i],
  ['cell_gene', /\b(cell|gene|генн|клеточн|crispr|car-?t|aav|вектор|тканев|регенератив|органоид|биоматериал)\b/i],
  ['rna_mrna', /\b(rna|mrna|мрнк|рнк|олигонуклеотид|lnp|липидн.*наночаст|наночаст|доставк|sirna)\b/i],
  ['ai_diagnostics', /\b(ai|ml|ии|диагностик|ivd|биомаркер|биоинформат|омикс|rwe|регистр|биостатист|lims|фарм-?по|фармакогенет|аннотац|моделирован)\b/i],
  ['gmp_cdmo', /\b(gmp|cdmo|cro|glp|hpapi|oeb|производств|масштабирован|формуляц|стабильност|биоаналит|lc-?ms|ctd|регулятор|холодов|контроль качеств|валидац|доклиник)\b/i],
];

const TA_SYNONYMS = [
  ['oncology', /\b(oncolog|онколог|опухол|рак|tumor|solid tumor|онкогеном|онкоантител|car-?t)\b/i],
  ['immunology', /\b(immun|иммунол|аутоиммун|воспал|i&i|вакцин)\b/i],
  ['cns', /\b(cns|цнс|нейро|neuro|альцгеймер|паркинсон|мозг)\b/i],
  ['rare_orphan', /\b(rare|orphan|орфан|редк|наследствен|моноген)\b/i],
  ['metabolic_infectious', /\b(metabol|infect|метабол|инфекц|вирусолог|антибиотик|диабет|кардио|эндокрин)\b/i],
  ['platform_agnostic', /\b(platform|платформ|agnostic|универсальн|любая нозолог|кросс-?терапевт)\b/i],
];

const GOAL_SYNONYMS = [
  ['in_licensing', /\b(in-?licens|покупк.*актив|лицензирован.*вход|поиск.*актив|скаутинг|scouting)\b/i],
  ['out_licensing', /\b(out-?licens|партн[её]рств.*фарм|лицензир.*актив|лицензирован.*ip|спинаут|tech_transfer|трансфер)\b/i],
  ['co_dev', /\b(co-?dev|со-?разработ|rd_pilot|пилот|совместн.*r&d|заказн.*r&d|research_collab)\b/i],
  ['fundraising', /\b(fundrais|привлеч.*инвестиц|поиск инвестора|посевн|seed|series|фандрайзинг)\b/i],
  ['invest_deploy', /\b(deal.?flow|инвестир|венчур.*фонд|со-?инвестиц|co_invest|рассматривает.*проект|investment_deploy)\b/i],
  ['outsource_cro_cdmo', /\b(outsource|поиск cro|поиск cdmo|подрядчик|заказать доклиник|контрактн.*производ.*поиск)\b/i],
  ['offer_cro_cdmo', /\b(offer_cro|offer_cdmo|предлагаю.*доклиник|предлагаю.*gmp|контрактн.*сервис|заказчик.*спонсор|contract_services)\b/i],
  ['hiring_offer', /\b(hiring_offer|найм|подбор|рекрут|ищу.*специалист|ищу.*команд|нужен.*специалист|ваканс)\b/i],
  ['job_seeking', /\b(job_seeking|поиск работ|стажировк|постдок|работа|карьер|internship)\b/i],
  ['mentorship_offer', /\b(mentorship_offer|наставничеств|соруководител|ментор.*готов)\b/i],
  ['mentorship_seek', /\b(mentorship_seek|ищу ментор|наставник|научн.*руководител)\b/i],
  ['networking', /\b(network|нетворкинг|обмен опытом|коллег)\b/i],
];

function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

function nowMs() {
  return typeof performance !== 'undefined' && typeof performance.now === 'function'
    ? performance.now()
    : Date.now();
}

function normalizeStr(value) {
  return String(value || '')
    .toLowerCase()
    .replace(/ё/g, 'е')
    .replace(/[«»"'`]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function normalizeCompany(value) {
  return normalizeStr(value)
    .replace(/\b(ооо|ао|пао|зао|фгбу|гбуз|нко|нии|фку|тд|компания|группа компаний|гк|llc|inc|ltd|corp|gmbh|аг)\b/g, ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function collectProfileText(profile) {
  if (!profile || typeof profile !== 'object') return '';
  const parts = [
    profile.role,
    profile.audienceType,
    profile.category,
    profile.company,
    profile.organization,
    profile.position,
    profile.positionStatus,
    profile.bio,
    profile.about,
    profile.goalText,
    ...(Array.isArray(profile.goals) ? profile.goals : []),
    ...(Array.isArray(profile.seeking) ? profile.seeking : []),
    ...(Array.isArray(profile.offering) ? profile.offering : []),
    ...(Array.isArray(profile.interests) ? profile.interests : []),
    ...(Array.isArray(profile.primaryTags) ? profile.primaryTags : []),
    ...(Array.isArray(profile.modalities) ? profile.modalities : []),
    ...(Array.isArray(profile.therapeuticAreas) ? profile.therapeuticAreas : []),
    ...(Array.isArray(profile.stages) ? profile.stages : []),
    profile.stage,
  ];
  return parts.filter(Boolean).join(' ');
}

function filterHobbyTokens(items) {
  if (!Array.isArray(items)) return [];
  return items.filter(item => {
    const clean = normalizeStr(item);
    if (!clean) return false;
    if (IGNORED_HOBBY_TOPICS.has(clean)) return false;
    for (const hobby of IGNORED_HOBBY_TOPICS) {
      if (hobby.length >= 4 && clean === hobby) return false;
    }
    return true;
  });
}

function matchTaxonomy(rawList, fallbackText, table, allowedCanonical) {
  const result = new Set();
  const allowedSet = new Set(allowedCanonical);
  if (Array.isArray(rawList)) {
    for (const item of rawList) {
      const clean = normalizeStr(item);
      if (IGNORED_HOBBY_TOPICS.has(clean)) continue;
      if (allowedSet.has(clean)) {
        result.add(clean);
      } else {
        for (const [code, rx] of table) {
          if (rx.test(clean)) result.add(code);
        }
      }
    }
  }
  if (!result.size && fallbackText) {
    const cleanText = normalizeStr(fallbackText);
    for (const [code, rx] of table) {
      if (rx.test(cleanText)) result.add(code);
    }
  }
  return [...result];
}

export function normalizeBiotechProfile(rawProfile) {
  const p = rawProfile || {};
  const cleanInterests = filterHobbyTokens([
    ...(Array.isArray(p.interests) ? p.interests : []),
    ...(Array.isArray(p.primaryTags) ? p.primaryTags : []),
  ]);
  const fullText = collectProfileText({ ...p, interests: cleanInterests });

  // 1. Canonical Role
  let role = '';
  const explicitRole = normalizeStr(p.role || p.audienceType || '');
  if (BIOTECH_ROLES.includes(explicitRole)) {
    role = explicitRole;
  } else {
    const roleProbe = [
      p.role, p.audienceType, p.position, p.positionStatus,
      p.company, p.organization, p.category,
    ].filter(Boolean).join(' ');
    for (const [code, rx] of ROLE_PATTERNS) {
      if (rx.test(roleProbe)) {
        role = code;
        break;
      }
    }
    if (!role) {
      for (const [code, rx] of ROLE_PATTERNS) {
        if (rx.test(fullText)) {
          role = code;
          break;
        }
      }
    }
    if (!role) role = 'academia';
  }

  // 2. Goals (directional Supply / Demand)
  const rawGoals = [
    ...(Array.isArray(p.goals) ? p.goals : []),
    ...(Array.isArray(p.seeking) ? p.seeking : []),
    ...(Array.isArray(p.offering) ? p.offering : []),
  ];
  const explicitGoals = new Set();
  for (const g of rawGoals) {
    const clean = normalizeStr(g);
    if (!clean) continue;
    // Direct canonical code check
    if (GOAL_SYNONYMS.some(([code]) => code === clean)) {
      explicitGoals.add(clean);
    } else if (clean === 'investment') {
      explicitGoals.add(role === 'investor' ? 'invest_deploy' : 'fundraising');
    } else if (clean === 'rd_pilot') {
      explicitGoals.add('co_dev');
    } else if (clean === 'hiring') {
      explicitGoals.add(role === 'early_career' ? 'job_seeking' : 'hiring_offer');
    } else if (clean === 'internship_mentorship') {
      explicitGoals.add(role === 'early_career' ? 'job_seeking' : 'mentorship_offer');
      if (role === 'early_career') explicitGoals.add('mentorship_seek');
    } else if (clean === 'tech_transfer') {
      explicitGoals.add('out_licensing');
    } else {
      for (const [code, rx] of GOAL_SYNONYMS) {
        if (rx.test(clean)) explicitGoals.add(code);
      }
    }
  }
  if (!explicitGoals.size) {
    // Infer directional goals from text + role priors
    const cleanText = normalizeStr(fullText);
    for (const [code, rx] of GOAL_SYNONYMS) {
      if (rx.test(cleanText)) explicitGoals.add(code);
    }
  }
  if (!explicitGoals.size) {
    if (role === 'investor') explicitGoals.add('invest_deploy');
    else if (role === 'startup') { explicitGoals.add('fundraising'); explicitGoals.add('out_licensing'); }
    else if (role === 'pharma') { explicitGoals.add('in_licensing'); explicitGoals.add('co_dev'); }
    else if (role === 'cro_cdmo') explicitGoals.add('offer_cro_cdmo');
    else if (role === 'early_career') { explicitGoals.add('job_seeking'); explicitGoals.add('mentorship_seek'); }
    else { explicitGoals.add('co_dev'); explicitGoals.add('out_licensing'); }
  }

  // Split into explicit Supply (what I offer) and Demand (what I seek)
  const supply = new Set(Array.isArray(p.supply) ? p.supply.map(normalizeStr) : []);
  const demand = new Set(Array.isArray(p.demand) ? p.demand.map(normalizeStr) : []);
  for (const g of explicitGoals) {
    switch (g) {
      case 'in_licensing':
        demand.add('asset'); supply.add('licensing_deal'); break;
      case 'out_licensing':
        supply.add('asset'); demand.add('licensing_deal'); break;
      case 'co_dev':
        supply.add('rd_collab'); demand.add('rd_collab'); break;
      case 'fundraising':
        supply.add('equity_asset'); demand.add('capital'); break;
      case 'invest_deploy':
        supply.add('capital'); demand.add('equity_asset'); break;
      case 'outsource_cro_cdmo':
        demand.add('contract_service'); supply.add('sponsor_budget'); break;
      case 'offer_cro_cdmo':
        supply.add('contract_service'); demand.add('sponsor_budget'); break;
      case 'hiring_offer':
        supply.add('job_role'); demand.add('talent'); break;
      case 'job_seeking':
        supply.add('talent'); demand.add('job_role'); break;
      case 'mentorship_offer':
        supply.add('mentorship'); demand.add('mentee'); break;
      case 'mentorship_seek':
        supply.add('mentee'); demand.add('mentorship'); break;
      case 'networking':
        supply.add('peer_exchange'); demand.add('peer_exchange'); break;
      default:
        break;
    }
  }

  // 3. Development Stage Window / Career Seniority
  const rawStages = [
    ...(Array.isArray(p.stages) ? p.stages : []),
    ...(p.stage ? [p.stage] : []),
  ];
  const stages = matchTaxonomy(rawStages, fullText, STAGE_SYNONYMS, BIOTECH_STAGES);
  const careerStages = matchTaxonomy(rawStages, fullText, CAREER_STAGE_SYNONYMS, CAREER_STAGES);

  // 4. Modalities & Therapeutic Areas (hobby-filtered)
  const modalities = matchTaxonomy(
    [...(Array.isArray(p.modalities) ? p.modalities : []), ...cleanInterests],
    fullText,
    MODALITY_SYNONYMS,
    BIOTECH_MODALITIES,
  );
  const therapeuticAreas = matchTaxonomy(
    [...(Array.isArray(p.therapeuticAreas) ? p.therapeuticAreas : []), ...cleanInterests],
    fullText,
    TA_SYNONYMS,
    BIOTECH_TAS,
  );

  const removedFocus = new Set(
    Array.isArray(p.removedFocusTags) ? p.removedFocusTags.map(normalizeStr) : [],
  );
  const filteredModalities = modalities.filter(m => !removedFocus.has(m));
  const filteredTas = therapeuticAreas.filter(t => !removedFocus.has(t));

  return {
    id: String(p.id || p.key || ''),
    name: String(p.name || p.fullName || ''),
    role,
    isServiceProvider: role === 'cro_cdmo' || Boolean(p.isServiceProvider),
    companyNorm: normalizeCompany(p.company || p.organization || ''),
    goals: [...explicitGoals],
    supply,
    demand,
    stages,
    careerStages,
    modalities: filteredModalities,
    therapeuticAreas: filteredTas,
    cleanInterests: cleanInterests.filter(i => !removedFocus.has(normalizeStr(i))),
    sessions: new Set(Array.isArray(p.sessions) ? p.sessions.map(String) : []),
    removedFocus,
  };
}

/**
 * Decode an SBSV binary INT8 vector pack into Int8Array maps.
 *
 * Binary layout (little-endian):
 *   Header (22 bytes):
 *     [0..3]   magic "SBSV"
 *     [4]      version (u8)
 *     [5]      dim (u8, typically 128)
 *     [6..9]   model_rev_hash (u32)
 *     [10..17] revision (u64)
 *     [18..21] count (u32)
 *   Record (repeated count times):
 *     kind (u8) | id_len (u8) | id (utf8[id_len]) | flags (u8: bit0=is_seek, bit1=deleted)
 *     | scale (f32) | vec (int8[dim])
 */
export function parseSbsvPack(arrayBuffer) {
  if (!arrayBuffer) throw new Error('SBSV pack buffer is required');
  let buffer;
  let baseOffset = 0;
  let byteLength = 0;

  if (arrayBuffer instanceof ArrayBuffer) {
    buffer = arrayBuffer;
    byteLength = arrayBuffer.byteLength;
  } else if (ArrayBuffer.isView(arrayBuffer)) {
    buffer = arrayBuffer.buffer;
    baseOffset = arrayBuffer.byteOffset;
    byteLength = arrayBuffer.byteLength;
  } else {
    throw new TypeError('parseSbsvPack expects an ArrayBuffer or TypedArray view');
  }

  if (byteLength < 22) {
    throw new RangeError(`SBSV buffer too short (${byteLength} bytes, minimum 22)`);
  }

  const view = new DataView(buffer, baseOffset, byteLength);
  const m0 = view.getUint8(0);
  const m1 = view.getUint8(1);
  const m2 = view.getUint8(2);
  const m3 = view.getUint8(3);
  if (m0 !== 0x53 || m1 !== 0x42 || m2 !== 0x53 || m3 !== 0x56) {
    throw new Error('Invalid SBSV magic header');
  }

  const version = view.getUint8(4);
  if (version !== 1) {
    throw new Error(`Unsupported SBSV version: ${version}`);
  }

  const dim = view.getUint8(5);
  if (dim === 0) {
    throw new Error('Invalid SBSV vector dimension: 0');
  }

  const modelRevHash = view.getUint32(6, true);
  const revLo = view.getUint32(10, true);
  const revHi = view.getUint32(14, true);
  const revision = revLo + revHi * 4294967296;
  const count = view.getUint32(18, true);

  const decoder = new TextDecoder('utf-8');
  const bytes = new Uint8Array(buffer, baseOffset, byteLength);

  const vectors = new Map();
  const seekVectors = new Map();
  const offerVectors = new Map();
  const scales = new Map();
  const deletedIds = new Set();
  const entries = new Map();

  let offset = 22;
  for (let i = 0; i < count; i++) {
    if (offset + 2 > byteLength) {
      throw new RangeError(`Truncated SBSV record header at index ${i}`);
    }
    const kindCode = view.getUint8(offset++);
    const idLen = view.getUint8(offset++);
    if (offset + idLen + 5 + dim > byteLength) {
      throw new RangeError(`Truncated SBSV record payload at index ${i}`);
    }
    const id = decoder.decode(bytes.subarray(offset, offset + idLen));
    offset += idLen;

    const flags = view.getUint8(offset++);
    const isSeek = (flags & 1) !== 0 || kindCode === 0;
    const deleted = (flags & 2) !== 0;

    const rawScale = view.getFloat32(offset, true);
    offset += 4;
    const scale = Number.isFinite(rawScale) && rawScale > 0 ? rawScale : 1 / 127;

    // Copy vector bytes into an independent Int8Array slice
    const vec = new Int8Array(dim);
    for (let d = 0; d < dim; d++) {
      const u = bytes[offset + d];
      vec[d] = u > 127 ? u - 256 : u;
    }
    offset += dim;

    const kind = SBSV_KINDS[kindCode] || 'unknown';
    const compositeKey = `${kind}:${id}`;

    if (deleted) {
      deletedIds.add(id);
      vectors.delete(id);
      seekVectors.delete(id);
      offerVectors.delete(id);
      entries.delete(compositeKey);
      continue;
    }

    const record = { kind, kindCode, id, flags, isSeek, deleted: false, scale, vec };
    entries.set(compositeKey, record);
    scales.set(compositeKey, scale);
    scales.set(id, scale);

    if (kind === 'person_seek' || (kind === 'unknown' && isSeek)) {
      seekVectors.set(id, vec);
      if (!vectors.has(id)) vectors.set(id, vec);
    } else if (kind === 'person_offer') {
      offerVectors.set(id, vec);
      vectors.set(id, vec);
    } else {
      vectors.set(id, vec);
    }
  }

  return {
    magic: SBSV_MAGIC,
    version,
    dim,
    modelRevHash,
    revision,
    count,
    vectors,
    seekVectors,
    offerVectors,
    scales,
    deletedIds,
    entries,
  };
}

/**
 * Encode records into a valid SBSV binary pack (used for offline caching & tests).
 */
export function encodeSbsvPack({
  dim = DEFAULT_VECTOR_DIM,
  modelRevHash = 1,
  revision = 1,
  records = [],
} = {}) {
  const encoder = new TextEncoder();
  const prepared = records.map(rec => {
    const idBytes = encoder.encode(String(rec.id || ''));
    if (idBytes.length > 255) throw new RangeError('SBSV entity id exceeds 255 UTF-8 bytes');
    const kindCode = typeof rec.kindCode === 'number'
      ? rec.kindCode
      : (KIND_TO_CODE[rec.kind] ?? 1);
    const flags = (rec.isSeek || kindCode === 0 ? 1 : 0) | (rec.deleted ? 2 : 0);
    const scale = Number.isFinite(rec.scale) && rec.scale > 0 ? rec.scale : 1 / 127;
    const vec = rec.vec instanceof Int8Array ? rec.vec : new Int8Array(rec.vec || dim);
    if (vec.length !== dim) throw new RangeError(`Expected vector dim ${dim}, got ${vec.length}`);
    return { kindCode, idBytes, flags, scale, vec };
  });

  let totalBytes = 22;
  for (const r of prepared) totalBytes += 2 + r.idBytes.length + 1 + 4 + dim;

  const buffer = new ArrayBuffer(totalBytes);
  const view = new DataView(buffer);
  const bytes = new Uint8Array(buffer);

  bytes[0] = 0x53; bytes[1] = 0x42; bytes[2] = 0x53; bytes[3] = 0x56; // "SBSV"
  view.setUint8(4, 1);
  view.setUint8(5, dim);
  view.setUint32(6, modelRevHash >>> 0, true);
  view.setUint32(10, revision >>> 0, true);
  view.setUint32(14, Math.floor(revision / 4294967296) >>> 0, true);
  view.setUint32(18, prepared.length >>> 0, true);

  let offset = 22;
  for (const r of prepared) {
    view.setUint8(offset++, r.kindCode);
    view.setUint8(offset++, r.idBytes.length);
    bytes.set(r.idBytes, offset);
    offset += r.idBytes.length;
    view.setUint8(offset++, r.flags);
    view.setFloat32(offset, r.scale, true);
    offset += 4;
    for (let d = 0; d < dim; d++) {
      bytes[offset + d] = r.vec[d] & 0xff;
    }
    offset += dim;
  }
  return buffer;
}

/**
 * Fast <0.1ms INT8 vector similarity.
 * - When scaleA & scaleB are provided, returns exact dequantized dot product.
 * - Otherwise computes normalized cosine similarity in [-1, 1] in a single unrolled pass.
 */
export function dotInt8(a, b, scaleA, scaleB) {
  if (!a || !b) return 0;
  const len = Math.min(a.length, b.length);
  if (len === 0) return 0;

  let dot = 0;
  let normA = 0;
  let normB = 0;
  const unrolled = len & ~3;
  let i = 0;

  if (scaleA !== undefined && scaleB !== undefined) {
    for (; i < unrolled; i += 4) {
      dot += a[i] * b[i] + a[i + 1] * b[i + 1] + a[i + 2] * b[i + 2] + a[i + 3] * b[i + 3];
    }
    for (; i < len; i++) dot += a[i] * b[i];
    return clamp(dot * scaleA * scaleB, -1, 1);
  }

  for (; i < unrolled; i += 4) {
    const a0 = a[i], b0 = b[i];
    const a1 = a[i + 1], b1 = b[i + 1];
    const a2 = a[i + 2], b2 = b[i + 2];
    const a3 = a[i + 3], b3 = b[i + 3];
    dot += a0 * b0 + a1 * b1 + a2 * b2 + a3 * b3;
    normA += a0 * a0 + a1 * a1 + a2 * a2 + a3 * a3;
    normB += b0 * b0 + b1 * b1 + b2 * b2 + b3 * b3;
  }
  for (; i < len; i++) {
    const ai = a[i], bi = b[i];
    dot += ai * bi;
    normA += ai * ai;
    normB += bi * bi;
  }
  if (normA === 0 || normB === 0) return 0;
  return clamp(dot / Math.sqrt(normA * normB), -1, 1);
}

export function cosineInt8(a, b) {
  return dotInt8(a, b);
}

export function quantizeFloatToInt8(floatVec) {
  const dim = floatVec.length;
  const out = new Int8Array(dim);
  let normSq = 0;
  for (let i = 0; i < dim; i++) normSq += floatVec[i] * floatVec[i];
  const norm = Math.sqrt(normSq);
  if (norm < 1e-12) return { vec: out, scale: 1 / 127 };
  let maxAbs = 0;
  for (let i = 0; i < dim; i++) {
    const v = Math.abs(floatVec[i] / norm);
    if (v > maxAbs) maxAbs = v;
  }
  const scale = maxAbs > 0 ? maxAbs / 127 : 1 / 127;
  const invScale = 1 / scale;
  for (let i = 0; i < dim; i++) {
    out[i] = clamp(Math.round((floatVec[i] / norm) * invScale), -127, 127);
  }
  return { vec: out, scale };
}

/**
 * Harmonic mutual score aggregator with optional asymmetric spam veto threshold.
 * For (0.95, 0.05) with vetoThreshold=0 => 0.095; with vetoThreshold=0.18 => 0.
 */
export function harmonicMutual(pUv, pVu, vetoThreshold = 0) {
  const a = clamp(Number(pUv) || 0, 0, 1);
  const b = clamp(Number(pVu) || 0, 0, 1);
  if (a <= 0 || b <= 0) return 0;
  if (vetoThreshold > 0 && b < vetoThreshold) return 0;
  return (2 * a * b) / (a + b);
}

/**
 * 3-Axis Biotech Compatibility Matrix:
 *   Axis 1: Directional Supply <-> Demand Deal/Goal Gate + Asset-vs-Service Separation
 *   Axis 2: Development Stage-Gate Window / Career Seniority
 *   Axis 3: Modality x Therapeutic Area (+ GMP/CDMO attributes, hobby-filtered)
 */
export function biotechCompatMatrix(profileA, profileB) {
  const a = normalizeBiotechProfile(profileA);
  const b = normalizeBiotechProfile(profileB);

  const sameCompany = Boolean(a.companyNorm && b.companyNorm && a.companyNorm === b.companyNorm);
  const reasons = [];

  // --- Axis 1: Directional Deal / Goal + Hard Role-Pair Gating ---
  const aToBMatches = [];
  const bToAMatches = [];
  for (const item of a.demand) {
    if (b.supply.has(item)) aToBMatches.push(item);
  }
  for (const item of b.demand) {
    if (a.supply.has(item)) bToAMatches.push(item);
  }

  let axis1Forward = aToBMatches.length > 0 ? clamp(0.68 + 0.16 * aToBMatches.length, 0, 1) : 0.12;
  let axis1Reverse = bToAMatches.length > 0 ? clamp(0.68 + 0.16 * bToAMatches.length, 0, 1) : 0.12;
  let passedHardGate = true;
  let gateReason = null;

  const isCareerTrack = (a.role === 'early_career' || b.role === 'early_career');
  if (isCareerTrack) {
    const seeker = a.role === 'early_career' ? a : b;
    const other = a.role === 'early_career' ? b : a;
    const otherHiresOrMentors =
      other.supply.has('job_role') ||
      other.supply.has('mentorship') ||
      other.goals.includes('hiring_offer') ||
      other.goals.includes('mentorship_offer');
    const bothEarly = a.role === 'early_career' && b.role === 'early_career';
    if (!bothEarly && !otherHiresOrMentors) {
      // Prevent PhD student <-> Big Pharma BD (Phase III in-licensing) or VC deal-flow
      passedHardGate = false;
      gateReason = 'early_career_role_mismatch';
      axis1Forward = 0;
      axis1Reverse = 0;
    } else if (otherHiresOrMentors) {
      axis1Forward = 0.92;
      axis1Reverse = 0.88;
      reasons.push({
        type: 'complement',
        tag: 'hiring_mentorship',
        editableKey: 'hiring',
        ru: seeker === a
          ? 'Ищете карьеру / менторство → Открыт к найму и наставничеству'
          : 'Ищете таланты / стажёров → Профильный кандидат в вашем направлении',
        en: seeker === a
          ? 'Seeking career / mentorship → Open to hiring & mentoring'
          : 'Seeking R&D talent → Relevant early-career candidate',
      });
    } else if (bothEarly) {
      axis1Forward = 0.45;
      axis1Reverse = 0.45;
    }
  }

  // Asset-vs-Service & Homophily Traps
  if (passedHardGate) {
    if (a.isServiceProvider && b.isServiceProvider) {
      passedHardGate = false;
      gateReason = 'cro_cdmo_homophily';
      axis1Forward = 0.05;
      axis1Reverse = 0.05;
    } else if (
      a.role === 'startup' && b.role === 'startup' &&
      !a.goals.includes('co_dev') && !b.goals.includes('co_dev')
    ) {
      // Both only seeking money/out-licensing -> homophily penalty
      axis1Forward = Math.min(axis1Forward, 0.22);
      axis1Reverse = Math.min(axis1Reverse, 0.22);
      if (aToBMatches.length === 0 && bToAMatches.length === 0) {
        passedHardGate = false;
        gateReason = 'startup_fundraising_homophily';
      }
    } else if (
      a.role === 'investor' && b.role === 'investor' &&
      !a.goals.includes('networking') && !b.goals.includes('networking')
    ) {
      axis1Forward = Math.min(axis1Forward, 0.48);
      axis1Reverse = Math.min(axis1Reverse, 0.48);
    }
  }

  // High-value complementary pairs XAI attribution
  if (passedHardGate && !reasons.length) {
    if (
      (a.demand.has('capital') && b.supply.has('capital')) ||
      (a.supply.has('capital') && b.demand.has('capital'))
    ) {
      axis1Forward = Math.max(axis1Forward, 0.94);
      axis1Reverse = Math.max(axis1Reverse, 0.92);
      reasons.push({
        type: 'complement',
        tag: 'investment',
        editableKey: 'investment',
        ru: a.demand.has('capital')
          ? 'Привлекаете инвестиции → Инвестирует в профильные биотех-проекты'
          : 'Ищете deal flow → Стартап привлекает профильный раунд',
        en: a.demand.has('capital')
          ? 'Fundraising → Active biotech investor in your stage'
          : 'Seeking deal flow → Biotech startup raising relevant round',
      });
    } else if (
      (a.demand.has('asset') && b.supply.has('asset')) ||
      (a.supply.has('asset') && b.demand.has('asset'))
    ) {
      axis1Forward = Math.max(axis1Forward, 0.95);
      axis1Reverse = Math.max(axis1Reverse, 0.93);
      reasons.push({
        type: 'complement',
        tag: 'licensing',
        editableKey: 'out_licensing',
        ru: a.demand.has('asset')
          ? 'Ищете in-licensing активы → Предлагает профильный актив к партнёрству'
          : 'Ищете фарм-партнёра / out-licensing → Скаутинг активов в фарме',
        en: a.demand.has('asset')
          ? 'In-licensing mandate → Offers matching preclinical/clinical asset'
          : 'Out-licensing / partnering → Pharma BD scouting assets',
      });
    } else if (
      (a.demand.has('contract_service') && b.supply.has('contract_service')) ||
      (a.supply.has('contract_service') && b.demand.has('contract_service'))
    ) {
      axis1Forward = Math.max(axis1Forward, 0.92);
      axis1Reverse = Math.max(axis1Reverse, 0.90);
      reasons.push({
        type: 'complement',
        tag: 'cro_cdmo',
        editableKey: 'cro_cdmo',
        ru: a.demand.has('contract_service')
          ? 'Ищете CRO/CDMO подрядчика → Профильная GLP/GMP площадка'
          : 'Предлагаете CRO/CDMO сервис → Ищет подрядчика на разработку/масштаб',
        en: a.demand.has('contract_service')
          ? 'Seeking CRO/CDMO partner → Qualified GLP/GMP service provider'
          : 'Offering CRO/CDMO services → Sponsor seeking contract support',
      });
    } else if (a.demand.has('rd_collab') && b.supply.has('rd_collab')) {
      axis1Forward = Math.max(axis1Forward, 0.84);
      axis1Reverse = Math.max(axis1Reverse, 0.84);
      reasons.push({
        type: 'complement',
        tag: 'rd_pilot',
        editableKey: 'co_dev',
        ru: 'Оба открыты к R&D-пилотам и совместной разработке',
        en: 'Mutual interest in R&D pilots and co-development',
      });
    }
  }

  // --- Axis 2: Development Stage-Gate Window ---
  let axis2StageGate = 0.72; // Neutral prior when stage is unspecified on one side
  if (a.stages.length > 0 && b.stages.length > 0 && !isCareerTrack) {
    let minDist = 99;
    let sharedStage = null;
    for (const sa of a.stages) {
      const ia = BIOTECH_STAGES.indexOf(sa);
      for (const sb of b.stages) {
        const ib = BIOTECH_STAGES.indexOf(sb);
        const dist = Math.abs(ia - ib);
        if (dist < minDist) {
          minDist = dist;
          if (dist === 0) sharedStage = sa;
        }
      }
    }
    if (minDist === 0) {
      axis2StageGate = 1.0;
      if (sharedStage) {
        const stageLabels = {
          discovery: ['Discovery / Target ID', 'Discovery / Target ID'],
          preclinical: ['Доклиника / IND-enabling', 'Preclinical / IND-enabling'],
          clinical_1_2: ['КИ Phase I–II', 'Clinical Phase I–II'],
          clinical_3_gmp: ['КИ Phase III+ / GMP', 'Phase III+ / Commercial GMP'],
        };
        const [ruStage, enStage] = stageLabels[sharedStage] || [sharedStage, sharedStage];
        reasons.push({
          type: 'stage',
          tag: sharedStage,
          editableKey: sharedStage,
          ru: `Совпадение стадии: ${ruStage}`,
          en: `Stage alignment: ${enStage}`,
        });
      }
    } else if (minDist === 1) {
      axis2StageGate = 0.58;
    } else if (minDist === 2) {
      axis2StageGate = 0.16;
      // Strict stage-gate cut for deal-focused pairs (Pharma BD / Investor vs Startup)
      const isDealPair =
        (a.role === 'investor' || a.role === 'pharma' || b.role === 'investor' || b.role === 'pharma') &&
        (a.role === 'startup' || b.role === 'startup');
      if (isDealPair) {
        passedHardGate = false;
        gateReason = 'stage_gate_mismatch';
      }
    } else {
      axis2StageGate = 0.0;
      passedHardGate = false;
      gateReason = 'stage_gate_mismatch';
    }
  }

  // --- Axis 3: Modality x Therapeutic Area (Hobby-Filtered) ---
  const modIntersection = a.modalities.filter(m => b.modalities.includes(m));
  const modUnion = new Set([...a.modalities, ...b.modalities]).size;
  const modScore = modUnion > 0
    ? modIntersection.length / Math.min(a.modalities.length || 1, b.modalities.length || 1)
    : 0.45;

  const taIntersection = a.therapeuticAreas.filter(t => b.therapeuticAreas.includes(t));
  const hasAgnostic = a.therapeuticAreas.includes('platform_agnostic') || b.therapeuticAreas.includes('platform_agnostic');
  let taScore = 0.45;
  if (a.therapeuticAreas.length && b.therapeuticAreas.length) {
    if (taIntersection.length > 0) {
      taScore = clamp(taIntersection.length / Math.min(a.therapeuticAreas.length, b.therapeuticAreas.length), 0, 1);
    } else if (hasAgnostic) {
      taScore = 0.72;
    } else {
      taScore = 0.10;
    }
  }

  // Clean interest token overlap (exact after hobby filtering)
  const intSetB = new Set(b.cleanInterests.map(normalizeStr));
  const sharedInterests = a.cleanInterests.filter(x => intSetB.has(normalizeStr(x)));
  const interestBonus = sharedInterests.length > 0 ? Math.min(0.18, 0.09 * sharedInterests.length) : 0;

  const axis3Domain = clamp(0.55 * modScore + 0.45 * taScore + interestBonus, 0, 1);

  const modalityLabels = {
    small_molecules: ['Малые молекулы', 'Small Molecules'],
    biologics_adc: ['Биопрепараты (mAbs/ADC)', 'Biologics (mAbs/ADC)'],
    cell_gene: ['Клеточная и генная терапия', 'Cell & Gene Therapy'],
    rna_mrna: ['РНК / мРНК и LNP', 'RNA / mRNA & LNP'],
    ai_diagnostics: ['AI-Bio и диагностика', 'AI-Bio & Diagnostics'],
    gmp_cdmo: ['GMP / Производство', 'GMP / CDMO'],
  };
  const taLabels = {
    oncology: ['Онкология', 'Oncology'],
    immunology: ['Иммунология / I&I', 'Immunology / I&I'],
    cns: ['ЦНС / Нейро', 'CNS / Neuro'],
    rare_orphan: ['Орфанные болезни', 'Rare / Orphan'],
    metabolic_infectious: ['Метаболика и инфекции', 'Metabolic & Infectious'],
    platform_agnostic: ['Платформенный фокус', 'Platform-agnostic'],
  };

  if (modIntersection.length > 0) {
    const code = modIntersection[0];
    const [ruM, enM] = modalityLabels[code] || [code, code];
    reasons.push({
      type: 'modality',
      tag: code,
      editableKey: code,
      ru: `Модальность: ${ruM}`,
      en: `Modality: ${enM}`,
    });
  }
  if (taIntersection.length > 0 && taIntersection[0] !== 'platform_agnostic') {
    const code = taIntersection[0];
    const [ruT, enT] = taLabels[code] || [code, code];
    reasons.push({
      type: 'ta',
      tag: code,
      editableKey: code,
      ru: `Область: ${ruT}`,
      en: `Therapeutic Area: ${enT}`,
    });
  }

  // Shared sessions (non-creepy Goldilocks social proof)
  const sharedSessions = [];
  for (const sid of a.sessions) {
    if (b.sessions.has(sid)) sharedSessions.push(sid);
  }
  if (sharedSessions.length > 0) {
    reasons.push({
      type: 'session',
      tag: sharedSessions[0],
      editableKey: null,
      ru: `Оба отметили сессию «${sharedSessions[0]}»`,
      en: `Both bookmarked session "${sharedSessions[0]}"`,
    });
  }

  // Combine 3 axes into directional probabilities P(A -> B) and P(B -> A)
  let pUv = 0;
  let pVu = 0;
  if (passedHardGate) {
    const sessionBoost = sharedSessions.length > 0 ? 0.06 : 0;
    const companyFactor = sameCompany ? 0.15 : 1.0;
    pUv = clamp((0.46 * axis1Forward + 0.24 * axis2StageGate + 0.30 * axis3Domain + sessionBoost) * companyFactor, 0, 1);
    pVu = clamp((0.46 * axis1Reverse + 0.24 * axis2StageGate + 0.30 * axis3Domain + sessionBoost) * companyFactor, 0, 1);
  }

  const score = passedHardGate ? harmonicMutual(pUv, pVu, 0) : 0;

  return {
    score,
    pUv,
    pVu,
    passedHardGate,
    gateReason,
    axis1DealGoal: (axis1Forward + axis1Reverse) * 0.5,
    axis2StageGate,
    axis3Domain,
    sharedModalities: modIntersection,
    sharedTas: taIntersection,
    sharedSessions,
    matchedReasons: reasons.slice(0, 3),
    sameCompany,
    normalizedA: a,
    normalizedB: b,
  };
}

/**
 * Deterministic 128D INT8 profile encoder fallback (used offline before SBSV arrives).
 */
export function encodeProfileToInt8(profile, mode = 'offer', dim = DEFAULT_VECTOR_DIM) {
  const n = normalizeBiotechProfile(profile);
  const f = new Float32Array(dim);
  const tokens = [
    `role:${n.role}`,
    ...n.stages.map(s => `stage:${s}`),
    ...n.modalities.map(m => `mod:${m}`),
    ...n.therapeuticAreas.map(t => `ta:${t}`),
    ...n.cleanInterests.map(i => `int:${normalizeStr(i)}`),
  ];
  // Asymmetric seek vs offer channels so dot(seek_A, offer_B) captures complementarity
  if (mode === 'seek') {
    for (const d of n.demand) tokens.push(`intent:${d}`);
  } else {
    for (const s of n.supply) tokens.push(`intent:${s}`);
  }

  for (const tok of tokens) {
    // Dual FNV-1a signed feature hashing into 128D
    let h1 = 2166136261 >>> 0;
    let h2 = 374761393 >>> 0;
    for (let i = 0; i < tok.length; i++) {
      const c = tok.charCodeAt(i);
      h1 = Math.imul(h1 ^ c, 16777619) >>> 0;
      h2 = Math.imul(h2 ^ (c + 31), 2246822519) >>> 0;
    }
    const weight = tok.startsWith('intent:') ? 1.8 : tok.startsWith('mod:') ? 1.4 : tok.startsWith('ta:') ? 1.3 : 1.0;
    const idx1 = h1 % dim;
    const idx2 = h2 % dim;
    f[idx1] += (h1 & 1 ? 1 : -1) * weight;
    f[idx2] += (h2 & 1 ? 1 : -1) * (weight * 0.7);
  }
  return quantizeFloatToInt8(f);
}

/**
 * 32D LocalLinUCB — Strictly on-device contextual bandit using Sherman-Morrison
 * rank-1 inverse updates (<2ms, zero server upload of dwell/skip signals).
 */
export class LocalLinUCB {
  constructor({ dim = LINUCB_DIM, alpha = 0.35, ridge = 1.0, userId = 'anonymous' } = {}) {
    this.dim = dim;
    this.alpha = alpha;
    this.ridge = ridge;
    this.userId = String(userId || 'anonymous');
    this.AInv = new Float64Array(dim * dim);
    this.b = new Float64Array(dim);
    this.theta = new Float64Array(dim);
    this.updates = 0;
    this.exposures = new Map(); // Item Exposure (IE) local counts
    this.pageViews = new Map(); // Item Page-View (IPV) local counts
    this._resetMatrices();
  }

  _resetMatrices() {
    const d = this.dim;
    this.AInv.fill(0);
    this.b.fill(0);
    this.theta.fill(0);
    const invRidge = 1 / Math.max(this.ridge, 1e-6);
    for (let i = 0; i < d; i++) {
      this.AInv[i * d + i] = invRidge;
    }
    this.updates = 0;
    this.exposures.clear();
    this.pageViews.clear();
  }

  /**
   * Compute LinUCB score: theta^T x + alpha * sqrt(x^T A^-1 x)
   */
  score(x) {
    const d = this.dim;
    let exploit = 0;
    let quad = 0;
    for (let i = 0; i < d; i++) {
      const xi = x[i] || 0;
      exploit += this.theta[i] * xi;
      if (xi === 0) continue;
      const row = i * d;
      let rowDot = 0;
      for (let j = 0; j < d; j++) {
        rowDot += this.AInv[row + j] * (x[j] || 0);
      }
      quad += xi * rowDot;
    }
    const bonus = this.alpha * Math.sqrt(Math.max(0, quad));
    return {
      score: exploit + bonus,
      exploit,
      exploreBonus: bonus,
    };
  }

  /**
   * Sherman-Morrison O(d^2) rank-1 incremental inverse update (<0.1ms for d=32).
   * A_new = A + x x^T => A_new^-1 = A^-1 - (A^-1 x)(A^-1 x)^T / (1 + x^T A^-1 x)
   */
  update(x, reward) {
    const t0 = nowMs();
    const d = this.dim;
    const r = clamp(Number(reward) || 0, -1, 1);

    // 1. u = A^-1 * x
    const u = new Float64Array(d);
    let denom = 1.0;
    for (let i = 0; i < d; i++) {
      const row = i * d;
      let sum = 0;
      for (let j = 0; j < d; j++) {
        sum += this.AInv[row + j] * (x[j] || 0);
      }
      u[i] = sum;
      denom += (x[i] || 0) * sum;
    }

    if (denom > 1e-9) {
      const invDenom = 1.0 / denom;
      // 2. A^-1 <- A^-1 - (u * u^T) / denom
      for (let i = 0; i < d; i++) {
        const ui = u[i] * invDenom;
        const row = i * d;
        for (let j = 0; j < d; j++) {
          this.AInv[row + j] -= ui * u[j];
        }
      }
    }

    // 3. b <- b + r * x
    for (let i = 0; i < d; i++) {
      this.b[i] += r * (x[i] || 0);
    }

    // 4. theta <- A^-1 * b
    for (let i = 0; i < d; i++) {
      const row = i * d;
      let sum = 0;
      for (let j = 0; j < d; j++) {
        sum += this.AInv[row + j] * this.b[j];
      }
      this.theta[i] = sum;
    }

    this.updates++;
    return {
      updates: this.updates,
      reward: r,
      elapsedMs: nowMs() - t0,
    };
  }

  /**
   * Convert private on-device dwell & skip telemetry into normalized reward.
   * Raw dwell is normalized by card textLength and interaction depth (scroll/expand)
   * to avoid idle-tab inflation. Never transmitted to the server.
   */
  recordPrivateSignal(candidateId, x, signal = {}) {
    const id = String(candidateId || '');
    const type = signal.type || 'dwell';
    let reward = 0;

    if (type === 'exposure') {
      this.exposures.set(id, (this.exposures.get(id) || 0) + 1);
      return { updates: this.updates, reward: 0, elapsedMs: 0 };
    }

    if (type === 'skip' || type === 'pogo_stick') {
      reward = -0.35;
    } else if (type === 'dwell') {
      this.pageViews.set(id, (this.pageViews.get(id) || 0) + 1);
      const dwellMs = Math.max(0, Number(signal.dwellMs) || 0);
      const textLength = Math.max(40, Number(signal.textLength) || 160);
      const msPerChar = dwellMs / textLength;
      if (dwellMs < 1200 && !signal.expanded) {
        reward = -0.28; // Quick bounce / pogo-sticking
      } else {
        // Cap effective dwell at 15s to prevent idle screen skew
        const effectiveMs = Math.min(dwellMs, 15000);
        const normDwell = clamp((effectiveMs / (textLength * 35)), 0, 1);
        const expandBonus = signal.expanded ? 0.22 : 0;
        const scrollBonus = signal.scrolled ? 0.10 : 0;
        reward = msPerChar >= 15 ? clamp(0.18 + 0.42 * normDwell + expandBonus + scrollBonus, 0.1, 0.72) : 0.05;
      }
    } else if (type === 'save' || type === 'bookmark') {
      reward = 0.85;
    } else if (type === 'warm_intro' || type === 'meeting_request') {
      reward = 1.0;
    } else if (type === 'hide') {
      const reason = signal.reason || HIDE_REASONS.NOT_MY_TOPIC;
      if (reason === HIDE_REASONS.ALREADY_KNOW || reason === HIDE_REASONS.NO_TIME_TODAY) {
        return { updates: this.updates, reward: 0, elapsedMs: 0 };
      }
      reward = reason === HIDE_REASONS.WRONG_ROLE_STAGE ? -0.55 : -0.78;
    }

    return this.update(x, reward);
  }

  toJSON() {
    return {
      version: 1,
      dim: this.dim,
      alpha: this.alpha,
      ridge: this.ridge,
      userId: this.userId,
      updates: this.updates,
      savedAt: Date.now(),
      AInv: Array.from(this.AInv),
      b: Array.from(this.b),
      theta: Array.from(this.theta),
      exposures: Array.from(this.exposures.entries()),
      pageViews: Array.from(this.pageViews.entries()),
    };
  }

  loadJSON(data) {
    if (!data || data.dim !== this.dim) return false;
    if (data.savedAt && Date.now() - data.savedAt > CACHE_TTL_MS) {
      this._resetMatrices();
      return false;
    }
    if (Array.isArray(data.AInv) && data.AInv.length === this.dim * this.dim) {
      this.AInv.set(data.AInv);
    }
    if (Array.isArray(data.b) && data.b.length === this.dim) {
      this.b.set(data.b);
    }
    if (Array.isArray(data.theta) && data.theta.length === this.dim) {
      this.theta.set(data.theta);
    }
    this.updates = Number(data.updates) || 0;
    this.exposures = new Map(Array.isArray(data.exposures) ? data.exposures : []);
    this.pageViews = new Map(Array.isArray(data.pageViews) ? data.pageViews : []);
    return true;
  }

  reset() {
    this._resetMatrices();
  }
}

function openPrivateDb() {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  return new Promise(resolve => {
    try {
      const req = indexedDB.open(IDB_NAME, 1);
      req.onupgradeneeded = () => {
        if (!req.result.objectStoreNames.contains(IDB_STORE)) {
          req.result.createObjectStore(IDB_STORE);
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

function storageKeyFor(userId) {
  return `sbs-edge-private-v1:${String(userId || 'anonymous')}`;
}

/**
 * Extract 32D context feature vector for LocalLinUCB from (user, candidate, compat, context).
 */
export function buildLinUcbFeatures(userNorm, candNorm, compat, {
  vecSimForward = 0,
  vecSimReverse = 0,
  eventDay = 1,
  timeOfDay = 0.5,
  slotOverlapRatio = 0.5,
  responseRate = 0.7,
} = {}) {
  const x = new Float64Array(LINUCB_DIM);
  // [0..5] Candidate role one-hot
  const roleIdx = BIOTECH_ROLES.indexOf(candNorm.role);
  if (roleIdx >= 0) x[roleIdx] = 1;
  // [6..9] Candidate stage multi-hot
  for (const s of candNorm.stages) {
    const idx = BIOTECH_STAGES.indexOf(s);
    if (idx >= 0) x[6 + idx] = 1;
  }
  // [10..15] Candidate modalities
  for (const m of candNorm.modalities) {
    const idx = BIOTECH_MODALITIES.indexOf(m);
    if (idx >= 0) x[10 + idx] = 1;
  }
  // [16..21] Candidate therapeutic areas
  for (const ta of candNorm.therapeuticAreas) {
    const idx = BIOTECH_TAS.indexOf(ta);
    if (idx >= 0) x[16 + idx] = 1;
  }
  // [22..31] Cross-interaction & market/context features
  x[22] = clamp(compat.axis1DealGoal, 0, 1);
  x[23] = clamp(compat.axis2StageGate, 0, 1);
  x[24] = clamp(compat.axis3Domain, 0, 1);
  x[25] = clamp((vecSimForward + 1) * 0.5, 0, 1);
  x[26] = clamp((vecSimReverse + 1) * 0.5, 0, 1);
  x[27] = clamp(compat.sharedSessions.length > 0 ? 1 : 0, 0, 1);
  x[28] = clamp(slotOverlapRatio, 0, 1);
  x[29] = clamp(responseRate, 0, 1);
  x[30] = clamp((Number(eventDay) || 1) / 3, 0, 1);
  x[31] = clamp(Number(timeOfDay) || 0.5, 0, 1);

  // L2-normalize feature vector for bounded UCB confidence ellipsoids
  let normSq = 0;
  for (let i = 0; i < LINUCB_DIM; i++) normSq += x[i] * x[i];
  const norm = Math.sqrt(normSq);
  if (norm > 1e-9) {
    for (let i = 0; i < LINUCB_DIM; i++) x[i] /= norm;
  }
  return x;
}

/**
 * Primary On-Device Private RecSys Engine.
 */
export class EdgeRecSys {
  constructor(options = {}) {
    this.userId = String(options.userId || 'anonymous');
    this.dim = options.dim || DEFAULT_VECTOR_DIM;
    this.userProfile = options.userProfile || {};
    this.vectors = new Map();
    this.seekVectors = new Map();
    this.offerVectors = new Map();
    this.scales = new Map();
    this.packMeta = { version: 1, dim: this.dim, modelRevHash: 0, revision: 0 };

    this.userVectorInt8 = new Int8Array(this.dim);
    this.userVectorFloat = new Float32Array(this.dim);
    this.userVectorScale = 1 / 127;

    this.linUcb = new LocalLinUCB({
      dim: LINUCB_DIM,
      alpha: options.linUcbAlpha ?? 0.35,
      ridge: options.linUcbRidge ?? 1.0,
      userId: this.userId,
    });

    // Session & feedback state (strictly local until explicit user actions)
    this.feedbackState = this._createEmptyFeedbackState();
    this._memoryStore = new Map();

    if (options.userProfile) {
      this.setUserProfile(options.userProfile);
    }
  }

  _createEmptyFeedbackState() {
    return {
      excludedIds: new Set(),        // already_know + explicit permanent hides
      deferredUntil: new Map(),      // no_time_today -> timestamp ms
      roleStagePenalties: new Map(), // "role|stage" -> multiplier in (0, 1]
      topicPenalties: new Map(),     // modality/ta code -> multiplier in (0, 1]
      removedFocusTags: new Set(),   // XAI scrutability removals
      savedIds: new Set(),
      impressions: new Map(),        // candidateId -> count
      posHistory: [],
      negHistory: [],
    };
  }

  setUserProfile(profile) {
    this.userProfile = { ...(profile || {}) };
    const encoded = encodeProfileToInt8(this.userProfile, 'seek', this.dim);
    this.userVectorInt8 = encoded.vec;
    this.userVectorScale = encoded.scale;
    for (let i = 0; i < this.dim; i++) {
      this.userVectorFloat[i] = encoded.vec[i] * encoded.scale;
    }
    return this;
  }

  parseSbsvPack(arrayBuffer) {
    return parseSbsvPack(arrayBuffer);
  }

  loadSbsvPack(arrayBuffer) {
    const pack = parseSbsvPack(arrayBuffer);
    this.dim = pack.dim;
    this.packMeta = {
      version: pack.version,
      dim: pack.dim,
      modelRevHash: pack.modelRevHash,
      revision: pack.revision,
    };
    for (const delId of pack.deletedIds) {
      this.vectors.delete(delId);
      this.seekVectors.delete(delId);
      this.offerVectors.delete(delId);
    }
    for (const [id, vec] of pack.vectors) this.vectors.set(id, vec);
    for (const [id, vec] of pack.seekVectors) this.seekVectors.set(id, vec);
    for (const [id, vec] of pack.offerVectors) this.offerVectors.set(id, vec);
    for (const [k, sc] of pack.scales) this.scales.set(k, sc);

    // Sync user's seek vector if present in pack
    if (this.userId && this.seekVectors.has(this.userId)) {
      const sv = this.seekVectors.get(this.userId);
      const sc = this.scales.get(`person_seek:${this.userId}`) || 1 / 127;
      this.userVectorInt8 = new Int8Array(sv);
      this.userVectorScale = sc;
      this.userVectorFloat = new Float32Array(this.dim);
      for (let i = 0; i < this.dim; i++) this.userVectorFloat[i] = sv[i] * sc;
    }
    return pack;
  }

  dotInt8(a, b, scaleA, scaleB) {
    return dotInt8(a, b, scaleA, scaleB);
  }

  biotechCompatMatrix(profileA, profileB) {
    return biotechCompatMatrix(profileA, profileB);
  }

  harmonicMutual(pUv, pVu, vetoThreshold = 0) {
    return harmonicMutual(pUv, pVu, vetoThreshold);
  }

  _resolveVector(idOrVec) {
    if (idOrVec instanceof Int8Array || idOrVec instanceof Float32Array) {
      return idOrVec;
    }
    const id = String(idOrVec);
    return this.offerVectors.get(id) || this.vectors.get(id) || this.seekVectors.get(id) || null;
  }

  /**
   * Real-time Rocchio profile vector update (<1ms):
   *   v' = norm(alpha * v_u + (beta / |P|) * sum(e_p) - (gamma / |N|) * sum(e_n))
   */
  rocchioUpdate(posIds = [], negIds = [], options = {}) {
    const t0 = nowMs();
    const alpha = options.alpha ?? 0.75;
    const beta = options.beta ?? 0.25;
    const gamma = options.gamma ?? 0.30;
    const dim = this.dim;

    const acc = new Float32Array(dim);
    const base = options.baseVector || this.userVectorFloat;
    const baseIsInt8 = base instanceof Int8Array;
    const baseScale = baseIsInt8 ? 1 / 127 : 1;

    for (let i = 0; i < dim; i++) {
      acc[i] = alpha * (base[i] || 0) * baseScale;
    }

    const posVecs = [];
    for (const item of posIds || []) {
      const v = this._resolveVector(item);
      if (v && v.length >= dim) posVecs.push(v);
    }
    if (posVecs.length > 0) {
      const w = beta / posVecs.length;
      for (const v of posVecs) {
        const sc = v instanceof Int8Array ? 1 / 127 : 1;
        for (let i = 0; i < dim; i++) acc[i] += w * v[i] * sc;
      }
    }

    const negVecs = [];
    for (const item of negIds || []) {
      const v = this._resolveVector(item);
      if (v && v.length >= dim) negVecs.push(v);
    }
    if (negVecs.length > 0) {
      const w = gamma / negVecs.length;
      for (const v of negVecs) {
        const sc = v instanceof Int8Array ? 1 / 127 : 1;
        for (let i = 0; i < dim; i++) acc[i] -= w * v[i] * sc;
      }
    }

    let normSq = 0;
    for (let i = 0; i < dim; i++) normSq += acc[i] * acc[i];
    const norm = Math.sqrt(normSq);
    if (norm > 1e-12) {
      const inv = 1 / norm;
      for (let i = 0; i < dim; i++) acc[i] *= inv;
    }

    const { vec, scale } = quantizeFloatToInt8(acc);
    this.userVectorFloat = acc;
    this.userVectorInt8 = vec;
    this.userVectorScale = scale;

    return {
      vector: vec,
      floatVector: acc,
      scale,
      posUsed: posVecs.length,
      negUsed: negVecs.length,
      elapsedMs: nowMs() - t0,
    };
  }

  /**
   * Apply one of the 4 diagnostic hide reasons cleanly to local feedbackState + Rocchio + LinUCB.
   */
  applyHideFeedback(candidate, reason, { now = Date.now(), deferMs = 18 * 60 * 60 * 1000 } = {}) {
    if (!candidate) return this.feedbackState;
    const id = String(candidate.id || candidate.key || '');
    const norm = normalizeBiotechProfile(candidate);

    if (reason === HIDE_REASONS.ALREADY_KNOW) {
      // Exclusion graph only — ZERO penalty on topic, role, or stage!
      this.feedbackState.excludedIds.add(id);
    } else if (reason === HIDE_REASONS.WRONG_ROLE_STAGE) {
      this.feedbackState.excludedIds.add(id);
      const stages = norm.stages.length ? norm.stages : ['any'];
      for (const st of stages) {
        const key = `${norm.role}|${st}`;
        const prev = this.feedbackState.roleStagePenalties.get(key) ?? 1.0;
        this.feedbackState.roleStagePenalties.set(key, Math.max(0.15, prev * 0.45));
      }
      const roleKey = `${norm.role}|*`;
      const prevRole = this.feedbackState.roleStagePenalties.get(roleKey) ?? 1.0;
      this.feedbackState.roleStagePenalties.set(roleKey, Math.max(0.25, prevRole * 0.65));
    } else if (reason === HIDE_REASONS.NO_TIME_TODAY) {
      // Temporal cooldown only — does NOT corrupt preference model
      this.feedbackState.deferredUntil.set(id, now + deferMs);
    } else if (reason === HIDE_REASONS.NOT_MY_TOPIC) {
      this.feedbackState.excludedIds.add(id);
      for (const m of norm.modalities) {
        const prev = this.feedbackState.topicPenalties.get(m) ?? 1.0;
        this.feedbackState.topicPenalties.set(m, Math.max(0.20, prev * 0.50));
      }
      for (const ta of norm.therapeuticAreas) {
        if (ta === 'platform_agnostic') continue;
        const prev = this.feedbackState.topicPenalties.get(ta) ?? 1.0;
        this.feedbackState.topicPenalties.set(ta, Math.max(0.25, prev * 0.55));
      }
      const vec = this._resolveVector(id) || encodeProfileToInt8(candidate, 'offer', this.dim).vec;
      this.feedbackState.negHistory.push(id);
      this.rocchioUpdate([], [vec], { alpha: 0.82, gamma: 0.28 });
    }

    // Also update local LinUCB strictly on device (already_know & no_time_today are no-ops inside LinUCB)
    const compat = biotechCompatMatrix(this.userProfile, candidate);
    const x = buildLinUcbFeatures(compat.normalizedA, compat.normalizedB, compat);
    this.linUcb.recordPrivateSignal(id, x, { type: 'hide', reason });

    return this.feedbackState;
  }

  /**
   * Goldilocks XAI Scrutability: user taps "[x убрать фокус]" on a specific reason tag.
   */
  removeFocusTag(tag) {
    const clean = normalizeStr(tag);
    if (!clean) return;
    this.feedbackState.removedFocusTags.add(clean);
    const prev = Array.isArray(this.userProfile.removedFocusTags) ? this.userProfile.removedFocusTags : [];
    if (!prev.includes(clean)) {
      this.userProfile.removedFocusTags = [...prev, clean];
    }
    this.feedbackState.topicPenalties.set(clean, 0.25);
    this.setUserProfile(this.userProfile);
  }

  /**
   * Restore a removed focus tag (Undo scrutability action).
   */
  restoreFocusTag(tag) {
    const clean = normalizeStr(tag);
    if (!clean) return;
    this.feedbackState.removedFocusTags.delete(clean);
    this.feedbackState.topicPenalties.delete(clean);
    if (Array.isArray(this.userProfile.removedFocusTags)) {
      this.userProfile.removedFocusTags = this.userProfile.removedFocusTags.filter(t => normalizeStr(t) !== clean);
    }
    this.setUserProfile(this.userProfile);
  }

  /**
   * Record strictly local dwell / skip / save / warm_intro signal into LocalLinUCB + Rocchio.
   */
  recordLocalSignal(candidate, signal = {}) {
    if (!candidate) return null;
    const id = String(candidate.id || candidate.key || '');
    const compat = biotechCompatMatrix(this.userProfile, candidate);
    const x = buildLinUcbFeatures(compat.normalizedA, compat.normalizedB, compat);
    const result = this.linUcb.recordPrivateSignal(id, x, signal);

    if (signal.type === 'save' || signal.type === 'warm_intro' || signal.type === 'meeting_request') {
      this.feedbackState.savedIds.add(id);
      this.feedbackState.posHistory.push(id);
      const vec = this._resolveVector(id) || encodeProfileToInt8(candidate, 'offer', this.dim).vec;
      this.rocchioUpdate([vec], []);
    } else if (signal.type === 'skip' || signal.type === 'pogo_stick') {
      const vec = this._resolveVector(id) || encodeProfileToInt8(candidate, 'offer', this.dim).vec;
      this.rocchioUpdate([], [vec], { alpha: 0.90, gamma: 0.12 });
    }
    return result;
  }

  /**
   * Full On-Device Re-ranking Pipeline:
   * - 3-Axis Biotech Compatibility + Hard Gate
   * - 4 Diagnostic Hide Reasons (already_know, wrong_role_stage, no_time_today, not_my_topic)
   * - Asymmetric INT8 Vector Similarity + LocalLinUCB contextual bandit
   * - Congestion Control Shadow Pricing (lambda_v / pending cap damper)
   * - Impression Discounting
   * - Temperature-Calibrated Mutual Probability + Calibrated Abstention (Variable Slate Size)
   * - Greedy MMR Diversity (prevents "3 clones on one screen")
   */
  rerank(candidates = [], feedbackState = null, options = {}) {
    const t0 = nowMs();
    const state = this._mergeFeedbackState(feedbackState);
    const now = options.now ?? Date.now();
    const topK = options.topK ?? 3;
    const mmrLambda = options.mmrLambda ?? 0.72;
    const vetoThreshold = options.vetoThreshold ?? 0.18;
    const abstentionThreshold = options.abstentionThreshold ?? 0.35;
    const exploreFloor = options.exploreFloor ?? 0.22;
    const allowExploreSlot = options.allowExploreSlot !== false;
    const temperature = options.temperature ?? 1.05;
    const eventDay = options.eventDay ?? 1;
    const timeOfDay = options.timeOfDay ?? 0.5;
    const userProfile = options.userProfile || this.userProfile;

    const effectiveUserProfile = {
      ...userProfile,
      removedFocusTags: [
        ...(Array.isArray(userProfile.removedFocusTags) ? userProfile.removedFocusTags : []),
        ...state.removedFocusTags,
      ],
    };

    const userNorm = normalizeBiotechProfile(effectiveUserProfile);
    const userSeekVec = this._hasNonZero(this.userVectorInt8)
      ? this.userVectorInt8
      : encodeProfileToInt8(effectiveUserProfile, 'seek', this.dim).vec;
    const userOfferVec = this.offerVectors.get(this.userId)
      || encodeProfileToInt8(effectiveUserProfile, 'offer', this.dim).vec;

    const scoredPool = [];
    let passedGateCount = 0;

    for (const cand of candidates) {
      if (!cand) continue;
      const cid = String(cand.id || cand.key || '');
      if (!cid || cid === this.userId) continue;

      // 1. Hard Exclusions: already_know, permanent hide, explicit blocks
      if (state.excludedIds.has(cid)) continue;

      // 2. Temporal cooldown: no_time_today
      const deferUntil = state.deferredUntil.get(cid);
      if (deferUntil && deferUntil > now) continue;

      // 3. Slot overlap hygiene (if explicitly reported as 0)
      if (cand.slotOverlapCount === 0) continue;

      // 4. 3-Axis Biotech Compatibility Matrix + Hard Gate
      const compat = biotechCompatMatrix(effectiveUserProfile, cand);
      if (!compat.passedHardGate) continue;
      if (compat.sameCompany && !options.allowSameCompany) continue;
      passedGateCount++;

      // 5. Asymmetric INT8 vector similarity
      const candOfferVec = this.offerVectors.get(cid)
        || this.vectors.get(cid)
        || encodeProfileToInt8(cand, 'offer', this.dim).vec;
      const candSeekVec = this.seekVectors.get(cid)
        || encodeProfileToInt8(cand, 'seek', this.dim).vec;

      const simForward = dotInt8(userSeekVec, candOfferVec);
      const simReverse = dotInt8(candSeekVec, userOfferVec);
      const simForward01 = (simForward + 1) * 0.5;
      const simReverse01 = (simReverse + 1) * 0.5;

      // Blend structural 3-axis probabilities with semantic vector probabilities
      const blendedUv = clamp(0.72 * compat.pUv + 0.28 * simForward01, 0, 1);
      const blendedVu = clamp(0.72 * compat.pVu + 0.28 * simReverse01, 0, 1);

      // 6. Harmonic mutual score with asymmetric spam veto
      let mutual = harmonicMutual(blendedUv, blendedVu, vetoThreshold);
      if (mutual <= 0) continue;

      // 7. Diagnostic session penalties (wrong_role_stage & not_my_topic)
      const candNorm = compat.normalizedB;
      let roleStageMult = state.roleStagePenalties.get(`${candNorm.role}|*`) ?? 1.0;
      for (const st of candNorm.stages) {
        const m = state.roleStagePenalties.get(`${candNorm.role}|${st}`);
        if (m !== undefined) roleStageMult = Math.min(roleStageMult, m);
      }

      let topicMult = 1.0;
      for (const m of candNorm.modalities) {
        const tm = state.topicPenalties.get(m);
        if (tm !== undefined) topicMult = Math.min(topicMult, tm);
      }
      for (const ta of candNorm.therapeuticAreas) {
        const tm = state.topicPenalties.get(ta);
        if (tm !== undefined) topicMult = Math.min(topicMult, tm);
      }

      // 8. LocalLinUCB contextual bandit adjustment (strictly on-device)
      const slotOverlapRatio = cand.slotOverlapCount != null
        ? clamp(cand.slotOverlapCount / 6, 0, 1)
        : 0.6;
      const responseRate = cand.responseRate != null ? clamp(cand.responseRate, 0, 1) : 0.75;
      const linFeatures = buildLinUcbFeatures(userNorm, candNorm, compat, {
        vecSimForward: simForward,
        vecSimReverse: simReverse,
        eventDay,
        timeOfDay,
        slotOverlapRatio,
        responseRate,
      });
      const bandit = this.linUcb.score(linFeatures);
      // Bounded bandit modulation so LinUCB sharpens ranking without breaking 3-axis gating
      const banditDelta = clamp(bandit.score * 0.14, -0.18, 0.18);

      // 9. Congestion Control (Shadow Pricing lambda_v + sigmoid pending cap damper)
      let congestionFactor = 1.0;
      const shadowPrice = Number(cand.shadowPrice ?? cand.lambdaV ?? 0);
      const pending = Number(cand.pendingInvites ?? 0);
      const cap = Number(cand.inviteCap ?? 8);
      if (pending > cap) {
        congestionFactor *= 1 / (1 + Math.exp(0.9 * (pending - cap)));
      }
      const shadowPenalty = shadowPrice > 0 ? shadowPrice * clamp(cand.load ?? 0.5, 0, 1) : 0;

      // 10. Impression Discounting (LinkedIn PYMK anti-repetition fatigue)
      const impressions = (state.impressions.get(cid) || 0) + (this.linUcb.exposures.get(cid) || 0);
      const impressionFactor = 1 / (1 + 0.14 * impressions);

      // 11. Temperature-calibrated mutual probability
      const rawScore = clamp(
        (mutual * roleStageMult * topicMult + banditDelta - shadowPenalty) * congestionFactor * impressionFactor,
        0,
        1,
      );
      // Temperature calibration around logit center 0.5
      const clipped = clamp(rawScore, 0.001, 0.999);
      const logit = Math.log(clipped / (1 - clipped));
      const calibratedMutual = 1 / (1 + Math.exp(-(logit / temperature)));

      scoredPool.push({
        candidate: cand,
        id: cid,
        score: calibratedMutual,
        rawMutual: mutual,
        pUv: blendedUv,
        pVu: blendedVu,
        compat,
        bandit,
        vec: candOfferVec,
        role: candNorm.role,
        companyNorm: candNorm.companyNorm,
        modalities: candNorm.modalities,
        reasons: compat.matchedReasons,
        tier: calibratedMutual >= abstentionThreshold ? 'confident' : 'explore',
      });
    }

    // Separate confident pool vs exploratory candidates (Calibrated Abstention)
    const confidentPool = scoredPool
      .filter(item => item.score >= abstentionThreshold)
      .sort((a, b) => b.score - a.score);
    const explorePool = scoredPool
      .filter(item => item.score < abstentionThreshold && item.score >= exploreFloor)
      .sort((a, b) => b.score - a.score);

    // Greedy MMR Diversity selection over confident candidates
    const selected = this._mmrSelect(confidentPool, topK, mmrLambda);
    const selectedIds = new Set(selected.map(x => x.id));

    // Variable Slate Size + at most 1 explicitly labeled Exploratory/Serendipity slot
    let exploreAdded = 0;
    if (allowExploreSlot && selected.length < topK && explorePool.length > 0) {
      const bestExplore = this._mmrSelect(
        [...selected, ...explorePool].filter(x => !selectedIds.has(x.id)),
        1,
        mmrLambda,
        selected,
      );
      if (bestExplore.length > 0) {
        bestExplore[0].tier = 'explore';
        selected.push(bestExplore[0]);
        selectedIds.add(bestExplore[0].id);
        exploreAdded = 1;
      }
    }

    const reserve = [
      ...confidentPool.filter(x => !selectedIds.has(x.id)),
      ...explorePool.filter(x => !selectedIds.has(x.id)),
    ];

    const abstained = confidentPool.length === 0;
    const abstentionMessage = abstained
      ? {
          ru: 'Сегодня мало точных совпадений — расширьте свободные слоты или уточните цели.',
          en: 'Few high-confidence matches right now — broaden your available slots or refine your goals.',
        }
      : null;

    return {
      items: selected,
      reserve,
      abstained,
      abstentionReason: abstained ? 'below_calibrated_threshold' : null,
      abstentionMessage,
      stats: {
        totalCandidates: candidates.length,
        passedGate: passedGateCount,
        confidentCount: confidentPool.length,
        exploreCount: exploreAdded,
        abstentionThreshold,
        elapsedMs: nowMs() - t0,
      },
    };
  }

  _mmrSelect(pool, k, lambda, seedSelected = []) {
    if (!pool.length || k <= 0) return [];
    const chosen = [...seedSelected];
    const newlyChosen = [];
    const remaining = [...pool];

    while (newlyChosen.length < k && remaining.length > 0) {
      let bestIdx = 0;
      let bestMmr = -Infinity;

      for (let i = 0; i < remaining.length; i++) {
        const item = remaining[i];
        let maxSim = 0;
        for (const picked of chosen) {
          const sim = this._candidateSimilarity(item, picked);
          if (sim > maxSim) maxSim = sim;
        }
        const mmr = lambda * item.score - (1 - lambda) * maxSim;
        if (mmr > bestMmr) {
          bestMmr = mmr;
          bestIdx = i;
        }
      }

      const [winner] = remaining.splice(bestIdx, 1);
      chosen.push(winner);
      newlyChosen.push(winner);
    }
    return newlyChosen;
  }

  _candidateSimilarity(a, b) {
    const vecSim = Math.max(0, dotInt8(a.vec, b.vec));
    const sameRole = a.role === b.role ? 0.35 : 0;
    const sameOrg = a.companyNorm && a.companyNorm === b.companyNorm ? 0.55 : 0;
    const modOverlap = a.modalities.length && b.modalities.length
      ? a.modalities.filter(m => b.modalities.includes(m)).length /
        Math.max(a.modalities.length, b.modalities.length)
      : 0;
    return clamp(0.40 * vecSim + 0.25 * modOverlap + sameRole + sameOrg, 0, 1);
  }

  _hasNonZero(arr) {
    if (!arr) return false;
    for (let i = 0; i < arr.length; i++) if (arr[i] !== 0) return true;
    return false;
  }

  _mergeFeedbackState(external) {
    if (!external) return this.feedbackState;
    const merged = this._createEmptyFeedbackState();
    for (const id of this.feedbackState.excludedIds) merged.excludedIds.add(String(id));
    for (const id of external.excludedIds || external.hiddenIds || []) merged.excludedIds.add(String(id));

    for (const [k, v] of this.feedbackState.deferredUntil) merged.deferredUntil.set(k, v);
    if (external.deferredUntil instanceof Map) {
      for (const [k, v] of external.deferredUntil) merged.deferredUntil.set(String(k), Number(v));
    } else if (external.deferredUntil && typeof external.deferredUntil === 'object') {
      for (const [k, v] of Object.entries(external.deferredUntil)) merged.deferredUntil.set(String(k), Number(v));
    }

    for (const [k, v] of this.feedbackState.roleStagePenalties) merged.roleStagePenalties.set(k, v);
    if (external.roleStagePenalties instanceof Map) {
      for (const [k, v] of external.roleStagePenalties) merged.roleStagePenalties.set(k, Number(v));
    } else if (external.roleStagePenalties && typeof external.roleStagePenalties === 'object') {
      for (const [k, v] of Object.entries(external.roleStagePenalties)) merged.roleStagePenalties.set(k, Number(v));
    }

    for (const [k, v] of this.feedbackState.topicPenalties) merged.topicPenalties.set(k, v);
    if (external.topicPenalties instanceof Map) {
      for (const [k, v] of external.topicPenalties) merged.topicPenalties.set(k, Number(v));
    } else if (external.topicPenalties && typeof external.topicPenalties === 'object') {
      for (const [k, v] of Object.entries(external.topicPenalties)) merged.topicPenalties.set(k, Number(v));
    }

    for (const tag of this.feedbackState.removedFocusTags) merged.removedFocusTags.add(tag);
    for (const tag of external.removedFocusTags || []) merged.removedFocusTags.add(normalizeStr(tag));

    for (const [k, v] of this.feedbackState.impressions) merged.impressions.set(k, v);
    if (external.impressions instanceof Map) {
      for (const [k, v] of external.impressions) merged.impressions.set(String(k), Number(v));
    } else if (external.impressions && typeof external.impressions === 'object') {
      for (const [k, v] of Object.entries(external.impressions)) merged.impressions.set(String(k), Number(v));
    }

    // Also allow passing structured hideHistory: [{ id, candidate, reason, at }]
    if (Array.isArray(external.hideHistory)) {
      for (const h of external.hideHistory) {
        const id = String(h.id || h.candidate?.id || '');
        if (!id) continue;
        if (h.reason === HIDE_REASONS.ALREADY_KNOW) {
          merged.excludedIds.add(id);
        } else if (h.reason === HIDE_REASONS.NO_TIME_TODAY) {
          merged.deferredUntil.set(id, (h.at || Date.now()) + (h.deferMs || 18 * 60 * 60 * 1000));
        } else if (h.reason === HIDE_REASONS.WRONG_ROLE_STAGE) {
          merged.excludedIds.add(id);
          if (h.candidate) {
            const norm = normalizeBiotechProfile(h.candidate);
            merged.roleStagePenalties.set(`${norm.role}|*`, 0.45);
          }
        } else if (h.reason === HIDE_REASONS.NOT_MY_TOPIC) {
          merged.excludedIds.add(id);
          if (h.candidate) {
            const norm = normalizeBiotechProfile(h.candidate);
            for (const m of norm.modalities) merged.topicPenalties.set(m, 0.45);
          }
        }
      }
    }

    return merged;
  }

  /**
   * Privacy-safe export for server sync: strips ALL raw dwell, skip, LinUCB matrices,
   * and local exposure logs. Only includes explicit user actions.
   */
  exportServerSafePayload() {
    return {
      userId: this.userId,
      savedIds: [...this.feedbackState.savedIds],
      removedFocusTags: [...this.feedbackState.removedFocusTags],
    };
  }

  /**
   * Persist account-scoped local bandit + feedback state strictly on-device (7-day TTL).
   */
  async persistAccount(userId = this.userId) {
    const uid = String(userId || this.userId || 'anonymous');
    const key = storageKeyFor(uid);
    const snapshot = {
      savedAt: Date.now(),
      userId: uid,
      linUcb: this.linUcb.toJSON(),
      feedback: {
        excludedIds: [...this.feedbackState.excludedIds],
        deferredUntil: [...this.feedbackState.deferredUntil.entries()],
        roleStagePenalties: [...this.feedbackState.roleStagePenalties.entries()],
        topicPenalties: [...this.feedbackState.topicPenalties.entries()],
        removedFocusTags: [...this.feedbackState.removedFocusTags],
        savedIds: [...this.feedbackState.savedIds],
        impressions: [...this.feedbackState.impressions.entries()],
      },
    };
    this._memoryStore.set(key, snapshot);

    try {
      if (typeof localStorage !== 'undefined') {
        localStorage.setItem(key, JSON.stringify(snapshot));
      }
    } catch { /* Private browsing / storage quota */ }

    const db = await openPrivateDb();
    if (db) {
      try {
        await new Promise((resolve, reject) => {
          const tx = db.transaction(IDB_STORE, 'readwrite');
          tx.objectStore(IDB_STORE).put(snapshot, key);
          tx.oncomplete = resolve;
          tx.onerror = () => reject(tx.error);
        });
      } catch { /* Non-fatal */ } finally {
        db.close();
      }
    }
    return true;
  }

  /**
   * Restore account-scoped local state (respecting 7-day TTL).
   */
  async restoreAccount(userId = this.userId) {
    const uid = String(userId || this.userId || 'anonymous');
    this.userId = uid;
    this.linUcb.userId = uid;
    const key = storageKeyFor(uid);
    let snapshot = null;

    const db = await openPrivateDb();
    if (db) {
      try {
        snapshot = await new Promise(resolve => {
          const tx = db.transaction(IDB_STORE, 'readonly');
          const req = tx.objectStore(IDB_STORE).get(key);
          req.onsuccess = () => resolve(req.result || null);
          req.onerror = () => resolve(null);
        });
      } catch { snapshot = null; } finally {
        db.close();
      }
    }

    if (!snapshot) {
      try {
        if (typeof localStorage !== 'undefined') {
          const raw = localStorage.getItem(key);
          if (raw) snapshot = JSON.parse(raw);
        }
      } catch { snapshot = null; }
    }
    if (!snapshot) snapshot = this._memoryStore.get(key) || null;

    if (!snapshot || (snapshot.savedAt && Date.now() - snapshot.savedAt > CACHE_TTL_MS)) {
      await this.clearAccount(uid);
      return false;
    }

    if (snapshot.linUcb) this.linUcb.loadJSON(snapshot.linUcb);
    if (snapshot.feedback) {
      const fb = snapshot.feedback;
      this.feedbackState = this._createEmptyFeedbackState();
      for (const id of fb.excludedIds || []) this.feedbackState.excludedIds.add(id);
      for (const [k, v] of fb.deferredUntil || []) this.feedbackState.deferredUntil.set(k, v);
      for (const [k, v] of fb.roleStagePenalties || []) this.feedbackState.roleStagePenalties.set(k, v);
      for (const [k, v] of fb.topicPenalties || []) this.feedbackState.topicPenalties.set(k, v);
      for (const t of fb.removedFocusTags || []) this.feedbackState.removedFocusTags.add(t);
      for (const id of fb.savedIds || []) this.feedbackState.savedIds.add(id);
      for (const [k, v] of fb.impressions || []) this.feedbackState.impressions.set(k, v);
    }
    return true;
  }

  /**
   * Cleanly wipe ALL private on-device signals, LinUCB matrices, Rocchio vectors,
   * and account-scoped storage for userId (must be called on logout / 401).
   */
  async clearAccount(userId = this.userId) {
    const uid = String(userId || this.userId || 'anonymous');
    const key = storageKeyFor(uid);
    this._memoryStore.delete(key);

    if (uid === this.userId) {
      this.linUcb.reset();
      this.feedbackState = this._createEmptyFeedbackState();
      this.userVectorInt8.fill(0);
      this.userVectorFloat.fill(0);
      this.userVectorScale = 1 / 127;
    }

    try {
      if (typeof localStorage !== 'undefined') {
        localStorage.removeItem(key);
      }
    } catch { /* Non-fatal */ }

    const db = await openPrivateDb();
    if (db) {
      try {
        await new Promise(resolve => {
          const tx = db.transaction(IDB_STORE, 'readwrite');
          tx.objectStore(IDB_STORE).delete(key);
          tx.oncomplete = resolve;
          tx.onerror = resolve;
        });
      } catch { /* Non-fatal */ } finally {
        db.close();
      }
    }
    return true;
  }
}

export const SBSEdgeRecSys = Object.freeze({
  EdgeRecSys,
  LocalLinUCB,
  parseSbsvPack,
  encodeSbsvPack,
  dotInt8,
  cosineInt8,
  quantizeFloatToInt8,
  biotechCompatMatrix,
  normalizeBiotechProfile,
  encodeProfileToInt8,
  buildLinUcbFeatures,
  harmonicMutual,
  HIDE_REASONS,
  BIOTECH_ROLES,
  BIOTECH_STAGES,
  CAREER_STAGES,
  BIOTECH_MODALITIES,
  BIOTECH_TAS,
  IGNORED_HOBBY_TOPICS,
  create(options) {
    return new EdgeRecSys(options);
  },
});

if (typeof window !== 'undefined') {
  window.SBSEdgeRecSys = SBSEdgeRecSys;
}

export default EdgeRecSys;
