"""Hybrid RecSys Engine for Sirius Biotech 2027 (SBS).

Implements the WF4/WF6 architecture cleanly with Python stdlib and optional
accelerators (numpy, onnxruntime) with zero mandatory external weights:
  - 3-Axis Biotech Matching Matrix (Persona x Supply<->Demand Hard Gate,
    Development Stage Window Gate, Modality x Therapeutic Area + Asymmetric
    128D INT8 / bilingual semantic fallback)
  - Zero-Input Cold-Start Auto-Inference + Endowed Progress (35%..100%)
  - Two-Sided Calibrated Reciprocal Scoring (p_uv, p_vu) + Harmonic Mean +
    Hard Veto (p_vu < 0.25)
  - Congestion Control (Shadow Pricing lambda_v) + 5-7 Outgoing Invite Budget
  - Calibrated Abstention (variable slate, never pads weak noise) + Greedy MMR
  - 4 Diagnostic Hide Reasons (already_know, wrong_role_stage, no_time_today,
    not_my_topic)
  - Goldilocks XAI + Scrutability + Grounded Warm-Intro Icebreakers (3 tones)
  - Spatial-Fatigue & Conflict-Aware Session Recommender
  - Complementary Partner / Booth (9-31) Recommender & News Recommender
  - SBSV 128D INT8 Binary Vector Pack Builder & Parser
"""
from __future__ import annotations

from collections import OrderedDict
import hashlib
import json
import math
import os
import re
import struct
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Mapping, Sequence

try:
    import numpy as np  # type: ignore
except ImportError:  # pragma: no cover
    np = None  # type: ignore

try:
    import onnxruntime as ort  # type: ignore
except ImportError:  # pragma: no cover
    ort = None  # type: ignore

try:
    from tokenizers import Tokenizer  # type: ignore
except ImportError:  # pragma: no cover
    Tokenizer = None  # type: ignore


# ---------------------------------------------------------------------------
# Constants & Controlled Biotech Taxonomy
# ---------------------------------------------------------------------------

VECTOR_DIM = 128
SBSV_MAGIC = b"SBSV"
SBSV_VERSION = 1
SBSV_HEADER_FORMAT = "<4sHHI"
SBSV_RECORD_HEADER_FORMAT = "<BB"
FALLBACK_MODEL_VERSION = "fallback-v1"

_MODELS_DIR = Path(__file__).resolve().parent / "models"
DEFAULT_TAXONOMY_CHIPS_PATH = _MODELS_DIR / "taxonomy_chips_128d.bin"

ENTITY_TYPE_TO_CODE: dict[str, int] = {
    "person_seek": 1,
    "person_offer": 2,
    "session": 3,
    "partner": 4,
    "news": 5,
    "speaker": 6,
    "taxonomy_chip": 7,
}
CODE_TO_ENTITY_TYPE: dict[int, str] = {v: k for k, v in ENTITY_TYPE_TO_CODE.items()}

PERSONAS: tuple[str, ...] = (
    "pharma_bd",
    "biotech_startup",
    "investor_vc",
    "academia_talent",
    "cro_cdmo",
)

PERSONA_LABELS_RU: dict[str, str] = {
    "pharma_bd": "Фарма / Корпоративный BD и R&D",
    "biotech_startup": "Биотех-стартап / Разработчик актива",
    "investor_vc": "Инвестор / Венчурный фонд",
    "academia_talent": "Академия / Учёный / Карьера",
    "cro_cdmo": "Контрактные R&D и производство",
}

DEV_STAGES: tuple[str, ...] = (
    "discovery",
    "preclinical_ind",
    "phase_1_2",
    "phase_3_gmp",
)
DEV_STAGE_INDEX: dict[str, int] = {s: idx for idx, s in enumerate(DEV_STAGES)}

DEV_STAGE_LABELS_RU: dict[str, str] = {
    "discovery": "Поиск мишеней и R&D",
    "preclinical_ind": "Доклинические исследования",
    "phase_1_2": "Клинические исследования I–II фазы",
    "phase_3_gmp": "Клинические исследования III фазы и производство",
}

HIDE_REASONS: tuple[str, ...] = (
    "already_know",
    "wrong_role_stage",
    "no_time_today",
    "not_my_topic",
)

INTENT_LABELS_RU: dict[str, str] = {
    "in_licensing": "Лицензирование разработок",
    "out_licensing": "Партнёрство с фармкомпаниями",
    "deal_flow": "Инвестиции и поиск проектов",
    "fundraising": "Привлечение инвестиций",
    "co_development": "Совместная разработка",
    "pilot_partner": "Поиск пилотного решения",
    "pilot_deployment": "Пилотное внедрение продукта",
    "outsource_cro_cdmo": "Поиск подрядчиков (R&D и производство)",
    "contract_services": "Контрактные R&D и производство",
    "hiring": "Найм и стажировки",
    "mentorship_offer": "Наставничество / соруководство",
    "job_mentorship": "Работа / стажировка / менторство",
    "sponsored_research": "Заказное R&D / научные гранты",
    "ip_licensing": "Лицензирование патентов и трансфер технологий",
    "rd_collaboration": "Научная коллаборация",
}

MODALITY_LABELS_RU: dict[str, str] = {
    "small_molecules": "Малые молекулы и медхимия",
    "biologics_mab_adc": "Антитела, ADC и биопрепараты",
    "cell_gene_therapy": "Генная и клеточная терапия (CAR-T / CRISPR / AAV)",
    "rna_mrna_lnp": "мРНК, олигонуклеотиды и LNP-доставка",
    "diagnostics_ai_bio": "Диагностика, биомаркеры и AI в биотехе",
    "gmp_cdmo_analytical": "Доклиника, биоаналитика, регуляторика и производство",
}

TA_LABELS_RU: dict[str, str] = {
    "oncology": "Онкология",
    "immunology": "Иммунология и вакцины",
    "cns_neuro": "ЦНС и нейронауки",
    "rare_orphan": "Орфанные и редкие заболевания",
    "metabolic_infectious": "Метаболические и инфекционные болезни",
    "platform_agnostic": "Платформенные технологии",
}

# ---------------------------------------------------------------------------
# Taxonomy & Client-Alias Canonicalization (P0-09)
# ---------------------------------------------------------------------------

PERSONA_ALIASES: dict[str, str] = {
    "pharma_bd": "pharma_bd",
    "pharma": "pharma_bd",
    "biotech_startup": "biotech_startup",
    "startup": "biotech_startup",
    "investor_vc": "investor_vc",
    "investor": "investor_vc",
    "vc": "investor_vc",
    "academia_talent": "academia_talent",
    "academia_career": "academia_talent",
    "academia": "academia_talent",
    "early_career": "academia_talent",
    "student": "academia_talent",
    "cro_cdmo": "cro_cdmo",
    "cro": "cro_cdmo",
    "cdmo": "cro_cdmo",
}

DEV_STAGE_ALIASES: dict[str, str] = {
    "discovery": "discovery",
    "student_phd": "discovery",
    "student_phd_cand": "discovery",
    "preclinical_ind": "preclinical_ind",
    "preclinical": "preclinical_ind",
    "postdoc_junior": "preclinical_ind",
    "phase_1_2": "phase_1_2",
    "clinical_early": "phase_1_2",
    "senior_pi": "phase_1_2",
    "phase_3_gmp": "phase_3_gmp",
    "phase_3_commercial": "phase_3_gmp",
    "clinical_late": "phase_3_gmp",
    "commercial": "phase_3_gmp",
    "gmp": "phase_3_gmp",
}

MODALITY_ALIASES: dict[str, str] = {
    "small_molecules": "small_molecules",
    "small_molecule": "small_molecules",
    "biologics_mab_adc": "biologics_mab_adc",
    "biologics_adc": "biologics_mab_adc",
    "biologics": "biologics_mab_adc",
    "cell_gene_therapy": "cell_gene_therapy",
    "cell_gene": "cell_gene_therapy",
    "rna_mrna_lnp": "rna_mrna_lnp",
    "rna_lnp": "rna_mrna_lnp",
    "rna_mrna": "rna_mrna_lnp",
    "diagnostics_ai_bio": "diagnostics_ai_bio",
    "diagnostics_ai": "diagnostics_ai_bio",
    "gmp_cdmo_analytical": "gmp_cdmo_analytical",
    "gmp_cdmo": "gmp_cdmo_analytical",
    "gmp_manufacturing": "gmp_cdmo_analytical",
}

TA_ALIASES: dict[str, str] = {
    "oncology": "oncology",
    "immunology": "immunology",
    "cns_neuro": "cns_neuro",
    "cns": "cns_neuro",
    "neuro": "cns_neuro",
    "rare_orphan": "rare_orphan",
    "rare": "rare_orphan",
    "metabolic_infectious": "metabolic_infectious",
    "metabolic": "metabolic_infectious",
    "infectious": "metabolic_infectious",
    "platform_agnostic": "platform_agnostic",
    "platform": "platform_agnostic",
}

INTENT_ALIASES: dict[str, str] = {
    "in_licensing": "in_licensing",
    "out_licensing": "out_licensing",
    "deal_flow": "deal_flow",
    "fundraising": "fundraising",
    "co_development": "co_development",
    "pilot_partner": "pilot_partner",
    "pilot_deployment": "pilot_deployment",
    "outsource_cro_cdmo": "outsource_cro_cdmo",
    "contract_services": "contract_services",
    "hiring": "hiring",
    "mentorship_offer": "mentorship_offer",
    "job_mentorship": "job_mentorship",
    "sponsored_research": "sponsored_research",
    "ip_licensing": "ip_licensing",
    "rd_collaboration": "rd_collaboration",
    # Client MicroOnboardingScreen & mobile aliases
    "seek_investment": "fundraising",
    "raise_funding": "fundraising",
    "vc_funding": "fundraising",
    "provide_investment": "deal_flow",
    "provide_investment_early": "deal_flow",
    "provide_investment_late": "deal_flow",
    "seek_cro_cdmo": "outsource_cro_cdmo",
    "outsource": "outsource_cro_cdmo",
    "offer_cro_preclinical": "contract_services",
    "offer_cdmo_gmp": "contract_services",
    "offer_cro_cdmo": "contract_services",
    "tech_transfer_ip": "ip_licensing",
    "seek_job_internship": "job_mentorship",
    "seek_job": "job_mentorship",
    "job": "job_mentorship",
    "internship": "job_mentorship",
    "career": "job_mentorship",
    "offer_hiring": "hiring",
    "offer_mentorship": "mentorship_offer",
    "grants": "sponsored_research",
    "rd_grants": "sponsored_research",
    "sponsored_rd": "sponsored_research",
}

# Bidirectional intents that must be present on both seeking and offering sides
# when explicitly chosen (e.g. VC deal_flow, CRO contract_services, hiring, mentorship_offer, job_mentorship).
_DUAL_DIRECTION_INTENTS: frozenset[str] = frozenset({
    "deal_flow",
    "contract_services",
    "hiring",
    "mentorship_offer",
    "job_mentorship",
})


def canonicalize_persona(raw: Any) -> str:
    s = str(raw or "").strip().lower()
    if not s:
        return ""
    return PERSONA_ALIASES.get(s, s if s in PERSONAS else "")


def canonicalize_dev_stage(raw: Any) -> str:
    s = str(raw or "").strip().lower()
    if not s:
        return ""
    return DEV_STAGE_ALIASES.get(s, "")


def canonicalize_dev_stages(values: Sequence[Any] | None, *, limit: int = 4) -> list[str]:
    out: list[str] = []
    for raw in values or ():
        c = canonicalize_dev_stage(raw)
        if c and c not in out:
            out.append(c)
            if len(out) >= limit:
                break
    return out


def canonicalize_modality(raw: Any) -> str:
    s = str(raw or "").strip()
    if not s:
        return ""
    return MODALITY_ALIASES.get(s.lower(), s)


def canonicalize_modalities(values: Sequence[Any] | None, *, limit: int = 5) -> list[str]:
    out: list[str] = []
    for raw in values or ():
        c = canonicalize_modality(raw)
        if c and c not in out:
            out.append(c)
            if len(out) >= limit:
                break
    return out


def canonicalize_therapeutic_area(raw: Any) -> str:
    s = str(raw or "").strip()
    if not s:
        return ""
    return TA_ALIASES.get(s.lower(), s)


def canonicalize_therapeutic_areas(values: Sequence[Any] | None, *, limit: int = 5) -> list[str]:
    out: list[str] = []
    for raw in values or ():
        c = canonicalize_therapeutic_area(raw)
        if c and c not in out:
            out.append(c)
            if len(out) >= limit:
                break
    return out


def partition_modalities_and_tas(
    raw_modalities: Sequence[Any] | None,
    raw_tas: Sequence[Any] | None,
    *,
    mod_limit: int = 5,
    ta_limit: int = 5,
) -> tuple[list[str], list[str]]:
    """Canonicalize & partition modalities vs therapeutic areas (P0-09, P1-22).

    Prevents mobile clients that dump mixed topic/interest lists into `modalities`
    (e.g. `profile.modalities.ifEmpty { profile.interests }`) from polluting `modalities`
    with raw TA slugs like `'oncology'` or double-counting completion progress.
    """
    mods: list[str] = []
    tas: list[str] = []

    def _add(dst: list[str], val: str, cap: int) -> None:
        if val and val not in dst and len(dst) < cap:
            dst.append(val)

    for raw in raw_modalities or ():
        s = str(raw or "").strip()
        if not s:
            continue
        low = s.lower()
        if low in TA_ALIASES and low not in MODALITY_ALIASES:
            _add(tas, TA_ALIASES[low], ta_limit)
        else:
            _add(mods, MODALITY_ALIASES.get(low, s), mod_limit)

    for raw in raw_tas or ():
        s = str(raw or "").strip()
        if not s:
            continue
        low = s.lower()
        if low in MODALITY_ALIASES and low not in TA_ALIASES:
            _add(mods, MODALITY_ALIASES[low], mod_limit)
        else:
            _add(tas, TA_ALIASES.get(low, s), ta_limit)

    return mods[:mod_limit], tas[:ta_limit]


def canonicalize_intent(raw: Any, *, persona: str = "") -> str:
    s = str(raw or "").strip()
    if not s:
        return ""
    low = s.lower()
    if low == "mentorship":
        return "job_mentorship" if canonicalize_persona(persona) == "academia_talent" else "mentorship_offer"
    if low == "investment":
        return "deal_flow" if canonicalize_persona(persona) == "investor_vc" else "fundraising"
    if low in ("pilot", "pilots"):
        return "pilot_partner" if canonicalize_persona(persona) == "pharma_bd" else "pilot_deployment"
    return INTENT_ALIASES.get(low, s)


def canonicalize_intents(
    seeking: Sequence[Any] | None,
    offering: Sequence[Any] | None,
    *,
    persona: str = "",
    limit: int = 10,
) -> tuple[list[str], list[str]]:
    """Canonicalize seeking & offering intent lists without dropping any client IDs.

    Ensures dual-role intents like `hiring`, `mentorship_offer`, `deal_flow`,
    `contract_services`, and `job_mentorship` are routed to their canonical
    directional slot(s) even when mobile clients emit them only on one side.
    """
    p = canonicalize_persona(persona)
    canon_seek: list[str] = []
    canon_offer: list[str] = []

    def _add(dst: list[str], val: str) -> None:
        if val and val not in dst and len(dst) < limit:
            dst.append(val)

    for raw in seeking or ():
        c = canonicalize_intent(raw, persona=p)
        if not c:
            continue
        _add(canon_seek, c)
        if c in _DUAL_DIRECTION_INTENTS:
            _add(canon_offer, c)

    for raw in offering or ():
        c = canonicalize_intent(raw, persona=p)
        if not c:
            continue
        _add(canon_offer, c)
        if c in _DUAL_DIRECTION_INTENTS:
            _add(canon_seek, c)

    return canon_seek[:limit], canon_offer[:limit]


def canonicalize_scrutable_excludes(values: Sequence[Any] | None, *, persona: str = "", limit: int = 30) -> list[str]:
    p = canonicalize_persona(persona)
    out: list[str] = []
    for raw in values or ():
        s = str(raw or "").strip()
        if not s:
            continue
        low = s.lower()
        if low in MODALITY_ALIASES:
            c = MODALITY_ALIASES[low]
        elif low in TA_ALIASES:
            c = TA_ALIASES[low]
        elif low in DEV_STAGE_ALIASES:
            c = DEV_STAGE_ALIASES[low]
        elif low in INTENT_ALIASES or low in ("mentorship", "investment", "pilot", "pilots"):
            c = canonicalize_intent(low, persona=p)
        else:
            c = s
        if c and c not in out:
            out.append(c)
            if len(out) >= limit:
                break
    return out


def unpack_vector_entry(entry: Any) -> tuple[bytes, float, str] | None:
    """Unpack a stored vector tuple `(bytes, scale)` or `(bytes, scale, model_version)`."""
    if not isinstance(entry, tuple) or len(entry) not in (2, 3):
        return None
    raw_b = entry[0]
    if not isinstance(raw_b, (bytes, bytearray, memoryview)):
        return None
    vec_b = bytes(raw_b)
    if len(vec_b) != VECTOR_DIM:
        return None
    try:
        scale = float(entry[1])
    except Exception:
        return None
    if not math.isfinite(scale):
        return None
    mv = str(entry[2] or FALLBACK_MODEL_VERSION) if len(entry) == 3 else FALLBACK_MODEL_VERSION
    return vec_b, scale, mv


def same_vector_space(mv_a: str, mv_b: str) -> bool:
    """Strictly enforce identical vector space (model_version) before dot_int8 (P0-10)."""
    return bool(mv_a and mv_b and mv_a == mv_b)

# Controlled vocabulary synonym rules (RU + EN)
MODALITY_KEYWORDS: dict[str, tuple[str, ...]] = {
    "small_molecules": (
        "small molecule", "малые молекул", "малых молекул", "медхим", "медицинская хим",
        "protac", "protein degradation", "деградац", "qsar", "синтез", "пероральн",
        "таблетир", "лекарственных форм", "поиск лекарств", "drug discovery", "химия",
        "фтортиазинон", "радиофарм", "глико", "приоритизация соединен", "скрининг",
    ),
    "biologics_mab_adc": (
        "adc", "antibody", "antibodies", "mab", "mabs", "антител", "онкоантител",
        "моноклональн", "биспецифич", "конъюгат", "биопрепарат", "белковых препарат",
        "белковых форм", "стабилизац", "формуляц", "биосимиляр", "рекомбинантн",
        "биологических препарат", "протеин", "пептид", "иммунопрепарат", "биотехнолог",
    ),
    "cell_gene_therapy": (
        "gene therapy", "cell therapy", "cgt", "генная терап", "генной терап",
        "генотерап", "клеточн", "car-t", "car t", "treg", "tcr-t", "crispr",
        "редактирован", "aav", "аденоассоциир", "вирусн вектор", "вектор",
        "регенератив", "стволов", "органоид", "тканев", "биоматериал", "матрикс",
        "каркас", "втлп",
    ),
    "rna_mrna_lnp": (
        "mrna", "rna", "sirna", "мрнк", "рнк", "олигонуклеотид", "lnp",
        "липидн наночастиц", "наночастиц", "наноносител", "наномедиц", "доставк",
        "везикосом", "инкапсуляц", "транспортер", "имплант",
    ),
    "diagnostics_ai_bio": (
        "ivd", "in vitro", "диагностик", "тест-систем", "биомаркер", "маркер",
        "rwe", "регистр", "cdisc", "sdtm", "lims", "poppk", "фармакометр",
        "фармакогенет", "фармакоэконом", "влияние на бюджет", "бюджетн нагрузк",
        "heor", "budget impact", "оценк технолог", "биостатист",
        "биоинформат", "онкогеном", "геномик", "аннотац", "вариант", "мрт",
        "imaging", "визуализац", "ии", "ai", "ml", "машинн обучен", "нейросет",
        "моделирован", "лабораторн по", "фармацевтическ по", "по для оценк", "цифровизац",
        "стратификац", "протеомик", "омикс", "tidyverse", "r ",
    ),
    "gmp_cdmo_analytical": (
        "gmp", "cgmp", "gdp", "glp", "cdmo", "cro", "hpapi", "oeb", "oel",
        "lc-ms", "хроматограф", "масс-спектрометр", "биоаналит", "валидац",
        "контроль качеств", "qc", "qa", "холодов цеп", "температурн",
        "регистрац", "ctd", "досье", "регулятор", "фармаконадзор", "доклиник",
        "доклиническ", "клиническ исследован", "масштабирован", "производств",
        "контрактн", "аутсорс", "фармакопея", "очистк", "биопроцесс", "dmpk",
        "фармакокинет", "патент", "интеллектуальн собственн",
    ),
}

TA_KEYWORDS: dict[str, tuple[str, ...]] = {
    "oncology": (
        "oncology", "tumor", "tumour", "cancer", "solid tumor", "immuno-oncology",
        "онколог", "опухол", "противоопухол", "рак", "онкогеном", "онкоантител",
        "метастатич", "гематолог", "онкоисследован", "карцином", "лейкоз", "kras",
    ),
    "immunology": (
        "immunology", "autoimmune", "inflammation", "allergy", "vaccine", "i&i",
        "иммунолог", "аутоиммун", "иммунн", "воспален", "аллерг", "вакцин",
        "цитокин", "treg",
    ),
    "cns_neuro": (
        "cns", "neuro", "neurodegen", "alzheimer", "parkinson", "цнс",
        "нейро", "нервн систем", "термогенетик", "мозг", "невролог",
    ),
    "rare_orphan": (
        "orphan", "rare disease", "rare", "genetic disease", "орфан", "редк",
        "наследствен", "генетическ заболеван", "буллезн", "дети-бабочки",
    ),
    "metabolic_infectious": (
        "metabolic", "diabetes", "obesity", "infectious", "antiviral", "antibacterial",
        "метабол", "инфекц", "вирусн", "бактериал", "противогрипп", "туберкулез",
        "диабет", "эпидемиолог", "микробиолог",
    ),
    "platform_agnostic": (
        "platform", "платформ", "междисциплин", "сервис", "инфраструктур",
        "оборудован", "реагент", "досье", "lims", "cdisc", "патент", "холодов",
    ),
}

STAGE_KEYWORDS: dict[str, tuple[str, ...]] = {
    "discovery": (
        "discovery", "target id", "hit-to-lead", "pre-seed", "preseed",
        "поиск мишен", "скрининг", "ранжирован молекул", "фундаментальн",
        "идея", "лабораторн прототип", "учебн", "курсов", "диссертац",
        "магистерск", "аспирант", "студент",
    ),
    "preclinical_ind": (
        "preclinical", "pre-clinical", "ind-enabling", "ind", "seed", "посевн",
        "доклиник", "доклиническ", "органоид", "оценка кандидат", "стабильност",
        "формуляц", "аналитическ валидац", "пилот", "dmpk", "модели животных",
    ),
    "phase_1_2": (
        "phase i", "phase ii", "phase 1", "phase 2", "phase 1/2", "phase_1_2",
        "series a", "series b", "фаза 1", "фаза 2", "фаза i", "фаза ii",
        "клиническ исследован", "клиническ когорт", "клиническ отч",
        "стратификац пациент", "мрт", "выбор доз", "poppk", "cdisc", "rwe",
    ),
    "phase_3_gmp": (
        "phase iii", "phase 3", "phase_3", "commercial", "gmp", "cgmp", "gdp",
        "регистрац", "ctd", "досье", "масштабирован", "промышленн",
        "производств", "серийн", "холодов цеп", "постмаркетинг", "фаза 3",
        "фаза iii", "коммерц", "late-stage", "late stage", "поздн стад",
    ),
}

# Fine-grained bilingual biotech concepts (bridging vocabulary gap)
CONCEPT_PATTERNS: dict[str, tuple[str, ...]] = {
    "adc": ("adc", "antibody-drug conjugate", "конъюгат антител"),
    "mab": ("mab", "monoclonal", "моноклональн", "антител", "онкоантител"),
    "car_t": ("car-t", "car t", "treg", "tcr-t", "т-клеточ"),
    "crispr": ("crispr", "cas9", "редактирован геном"),
    "aav": ("aav", "аденоассоциир", "вирусн вектор"),
    "mrna": ("mrna", "мрнк", "олигонуклеотид", "рнк"),
    "lnp": ("lnp", "липидн наночастиц", "наночастиц", "везикосом"),
    "protac": ("protac", "protein degradation", "деградац белк", "kras"),
    "rwe": ("rwe", "реальн практик", "регистр"),
    "cdisc": ("cdisc", "sdtm", "стандарт клиническ данн"),
    "lims": ("lims", "прослеживаемост образц", "справочник проб"),
    "poppk": ("poppk", "model-informed", "выбор доз", "фармакометр", "популяционн фармакокинет", "auc", "концентрация-время", "расчет экспозиц", "фармакокинет"),
    "lc_ms": ("lc-ms", "хроматограф", "масс-спектрометр", "биоаналит"),
    "ivd": ("ivd", "in vitro", "тест-систем", "диагностик"),
    "biomarkers": ("биомаркер", "маркер ответ", "стратификац", "biomarker"),
    "organoids": ("органоид", "organoid", "доклиническ модел"),
    "pharmacogenetics": ("фармакогенет", "фармакогеном", "аннотац вариант", "соматическ вариант"),
    "pharmacoeconomics": ("фармакоэконом", "влияние на бюджет", "расходы на терап", "heor", "budget impact", "бюджетн нагрузк", "оценк технолог"),
    "formulation": ("формуляц", "стабильност белк", "лекарственн форм", "пероральн", "таблетир"),
    "cold_chain": ("холодов цеп", "температурн", "gdp", "регистратор"),
    "ctd_regulatory": ("ctd", "досье", "регистрац лекарств", "фармакопея", "нцэсмп"),
    "patent_ip": ("патент", "интеллектуальн собственн", "трансфер технолог"),
    "imaging_mri": ("мрт", "mri", "imaging", "визуализац", "очаг"),
    "biostatistics": ("биостатист", "tidyverse", "статистическ отч"),
    "biomaterials": ("биоматериал", "матрикс", "тканев инженер", "каркас"),
    "small_mol_chem": ("малые молекул", "малых молекул", "медхим", "приоритизац соединен", "qsar"),
    "gmp_mfg": ("gmp", "cgmp", "hpapi", "oeb", "производств", "масштабирован", "cdmo"),
    "cro_trials": ("cro", "контрактн исследован", "клиническ исследован"),
}

# Non-professional hobbies/noise to strip BEFORE embedding & matching
IGNORED_TOPIC_PATTERNS: tuple[str, ...] = (
    r"кошк\w*", r"кот\b", r"настол\w*\s+игр\w*", r"настолк\w*", r"поход\w*",
    r"игр\w*\s+на\s+гитар\w*", r"акустическ\w*\s+гитар\w*", r"гитар\w*",
    r"любительск\w*\s+хор\w*", r"пою\s+в\s+хор\w*", r"шашк\w*", r"шахмат\w*",
    r"велопрогулк\w*", r"велосипед\w*", r"квиз\w*", r"горн\w*\s+лыж\w*",
    r"лыж\w*", r"выпечк\w*\s+хлеб\w*", r"хлеб\w*", r"комнатн\w*\s+растени\w*",
    r"поездк\w*\s+к\s+мор\w*", r"триатлон\w*", r"плен\w*\s+фотограф\w*",
    r"архитектурн\w*\s+фотограф\w*", r"пейзажн\w*\s+фотограф\w*",
    r"железнодорожн\w*\s+моделизм\w*", r"печат\w*\s+фигурок\w*", r"пазл\w*",
    r"кинотеатр\w*", r"судоку", r"десерт\w*", r"обжарива\w*\s+кофе",
    r"кулинар\w*", r"блюз\w*", r"джазов\w*", r"камерн\w*\s+концерт\w*",
    r"песни\s+на\s+гитар\w*", r"хожу\s+в\s+горы", r"в\s+свободное\s+время[^.!\n]*",
    r"по\s+выходным[^.!\n]*", r"по\s+вечерам[^.!\n]*", r"в\s+выходные[^.!\n]*",
    r"у\s+меня\s+есть\s+кошк[^.!\n]*", r"увлекаюсь\s+(?:настол|шахмат|фотограф|бег)[^.!\n]*",
    r"нравятся\s+настольн[^.!\n]*", r"вожу\s+с\s+собой\s+колод[^.!\n]*",
    r"кататься\s+на\s+велосипед[^.!\n]*", r"собираюсь\s+на\s+велопрогулк[^.!\n]*",
    r"хорошего\s+кафе[^.!\n]*",
    r"бегаю\s+по\s+утрам[^.!\n]*",
)
_IGNORED_RE = re.compile("|".join(IGNORED_TOPIC_PATTERNS), re.IGNORECASE)

# PII patterns scrubbed prior to vectorization
_PII_PATTERNS = (
    re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"),
    re.compile(r"(?:\+7|8|(?:\+\d{1,3}))[\s\-().]*\d[\d\s\-().]{7,16}\d"),
    re.compile(r"@[A-Za-z0-9_]{3,}"),
    re.compile(r"https?://\S+"),
)

# US QWERTY -> Russian JCUKEN recovery map (handles profiles like `nika`)
_US_TO_RU = str.maketrans(
    "qwertyuiop[]asdfghjkl;'zxcvbnm,./`QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>?~",
    "йцукенгшщзхъфывапролджэячсмитьбю.ёЙЦУКЕНГШЩЗХЪФЫВАПРОЛДЖЭЯЧСМИТЬБЮ,Ё",
)
_RU_STOPWORDS = frozenset({
    "и", "в", "во", "на", "с", "со", "по", "для", "от", "до", "из", "к", "ко",
    "о", "об", "у", "за", "при", "как", "что", "это", "или", "но", "не", "ни",
    "мы", "вы", "я", "он", "она", "они", "наш", "ваш", "мой", "свой", "также",
    "есть", "быть", "буду", "хочу", "ищу", "ищем", "могу", "готов", "готова",
    "the", "and", "for", "with", "from", "that", "this", "are", "our", "we",
    "you", "of", "to", "in", "on", "at", "by", "as", "an", "a", "is",
})

# Creepy / tracking phrases strictly banned from XAI & icebreakers
BANNED_CREEPY_PHRASES: tuple[str, ...] = (
    "задержали взгляд",
    "секунд",
    "dwell",
    "отследили",
    "следим",
    "смотрели профиль",
    "смотрела стенд",
    "таймер",
    "прокрутк",
    "время просмотра",
    "наблюдали",
    "tracked",
    "watched your",
    "stared",
)


# ---------------------------------------------------------------------------
# Venue Hall Geometry & Canonical Exhibitor Booths 9-31 (Sirius MapVenueData)
# ---------------------------------------------------------------------------

# Normalized (x, y) coordinates derived from MapVenueData.kt (Sirius University)
VENUE_ZONE_COORDS: dict[str, tuple[float, float]] = {
    "hall-1": (0.286, 0.270),      # Мишень / Технологии
    "hall-2": (0.268, 0.865),      # Зима / Стартапы
    "hall-3": (0.398, 0.214),      # Молекула
    "hall-4": (0.410, 0.177),      # Геном
    "hall-5": (0.493, 0.277),      # Вектор / Биотех
    "hall-6": (0.337, 0.140),      # Лиганд / Инвестор
    "hall-7": (0.308, 0.207),      # Динамика
    "hall-8": (0.355, 0.087),      # Комната спикеров
    "plenary": (0.621, 0.384),     # Зал пленарных заседаний
    "atom": (0.923, 0.599),        # Зал «Атом»
    "partner": (0.673, 0.460),     # Партнёрство / Партнеринг
    "cafe": (0.317, 0.804),        # Кофе-брейк
    "poster-1": (0.373, 0.365),    # Постерная сессия A
    "poster-2": (0.431, 0.398),    # Постерная сессия B
    "registration": (0.514, 0.928),
}

ROOM_ALIASES_TO_ZONE: dict[str, str] = {
    "мишень": "hall-1", "технологии": "hall-1", "зал 1": "hall-1",
    "зима": "hall-2", "стартапы": "hall-2", "зал 2": "hall-2",
    "молекула": "hall-3", "зал 3": "hall-3",
    "геном": "hall-4", "зал 4": "hall-4",
    "вектор": "hall-5", "биотех": "hall-5", "зал 5": "hall-5",
    "лиганд": "hall-6", "инвестор": "hall-6", "зал 6": "hall-6",
    "динамика": "hall-7", "зал 7": "hall-7",
    "комната спикеров": "hall-8", "спикерская": "hall-8",
    "пленарн": "plenary", "главн": "plenary",
    "атом": "atom",
    "партнер": "partner", "партнёр": "partner",
    "кофе": "cafe",
    "постер": "poster-1",
}

# Canonical 23 Exhibitor Booths 9..31 synced 1:1 with partners_router.SEED_PARTNERS
CANONICAL_BOOTHS: tuple[dict[str, Any], ...] = (
    {
        "id": "partner-booth-9", "booth_number": 9, "floor2_place_id": "booth_9", "map_zone_id": "stand-9",
        "name": "ТД ХИММЕД", "org_type": "cro_cdmo",
        "description": "Крупнейший поставщик химических реактивов, растворителей высокой чистоты, фармсубстанций и аналитического оборудования для R&D и фармацевтических лабораторий.",
        "modalities": ["small_molecules", "biologics_mab_adc", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["platform_agnostic", "oncology"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo", "pilot_partner"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-10", "booth_number": 10, "floor2_place_id": "booth_10", "map_zone_id": "stand-10",
        "name": "Eminence", "org_type": "cro_cdmo",
        "description": "Технологические решения для биофармацевтических производств: биореакторы, одноразовые системы, хроматографические линии и инжиниринг чистых помещений.",
        "modalities": ["biologics_mab_adc", "cell_gene_therapy", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo", "pilot_partner"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-11", "booth_number": 11, "floor2_place_id": "booth_11", "map_zone_id": "stand-11",
        "name": "Компания Хеликон", "org_type": "cro_cdmo",
        "description": "Комплексное оснащение молекулярно-биологических, генетических и клеточных лабораторий: реагенты, платформы секвенирования и ПЦР, пластик и сервис.",
        "modalities": ["cell_gene_therapy", "rna_mrna_lnp", "diagnostics_ai_bio"],
        "therapeutic_areas": ["oncology", "rare_orphan", "platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo", "rd_collaboration"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_1_2"],
    },
    {
        "id": "partner-booth-12", "booth_number": 12, "floor2_place_id": "booth_12", "map_zone_id": "stand-12",
        "name": "ДИАЭМ", "org_type": "cro_cdmo",
        "description": "Поставщик научного, лабораторного и биотехнологического оборудования, реагентов и расходных материалов для биофармацевтики и лабораторий контроля качества.",
        "modalities": ["biologics_mab_adc", "small_molecules", "diagnostics_ai_bio", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["platform_agnostic", "immunology"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-13", "booth_number": 13, "floor2_place_id": "booth_13", "map_zone_id": "stand-13",
        "name": "BioEngine", "org_type": "biotech_startup",
        "description": "Разработчик химически определённых бессывороточных питательных сред, добавок и решений для культивирования клеточных линий и производства вирусных векторов.",
        "modalities": ["biologics_mab_adc", "cell_gene_therapy", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["oncology", "rare_orphan", "platform_agnostic"],
        "offering_intents": ["contract_services", "co_development"],
        "seeking_intents": ["outsource_cro_cdmo", "pilot_partner"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-14", "booth_number": 14, "floor2_place_id": "booth_14", "map_zone_id": "stand-14",
        "name": "Озон фармацевтика / Мабскейл", "org_type": "pharma_bd",
        "description": "Фармацевтическая группа полного цикла и биотехнологическая компания «Мабскейл»: R&D, доклиника, клинические исследования и фармпроизводство моноклональных антител и биосимиляров.",
        "modalities": ["biologics_mab_adc", "small_molecules", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["oncology", "immunology", "metabolic_infectious"],
        "offering_intents": ["in_licensing", "co_development", "hiring", "contract_services"],
        "seeking_intents": ["out_licensing", "pilot_deployment", "job_mentorship"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-15", "booth_number": 15, "floor2_place_id": "booth_15", "map_zone_id": "stand-15",
        "name": "Физлабприбор", "org_type": "cro_cdmo",
        "description": "Поставщик систем стерилизующей фильтрации, хроматографии, тангенциальной фильтрации и микробиологического контроля для фармацевтических площадок.",
        "modalities": ["biologics_mab_adc", "gmp_cdmo_analytical", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-16", "booth_number": 16, "floor2_place_id": "booth_16", "map_zone_id": "stand-16",
        "name": "Лакопа", "org_type": "cro_cdmo",
        "description": "Инженерные решения для стерильного розлива, первичной упаковки, укупорочных систем и квалификации фармацевтического оборудования.",
        "modalities": ["gmp_cdmo_analytical", "biologics_mab_adc", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-17", "booth_number": 17, "floor2_place_id": "booth_17", "map_zone_id": "stand-17",
        "name": "Артбиолент", "org_type": "biotech_startup",
        "description": "Биотехнологическая компания в области лентивирусных векторов, клеточной инженерии и платформенных инструментов для создания CAR-T и генной терапии.",
        "modalities": ["cell_gene_therapy", "rna_mrna_lnp"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology"],
        "offering_intents": ["out_licensing", "co_development", "contract_services"],
        "seeking_intents": ["in_licensing", "deal_flow", "pilot_partner"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_1_2"],
    },
    {
        "id": "partner-booth-18", "booth_number": 18, "floor2_place_id": "booth_18", "map_zone_id": "stand-18",
        "name": "АстраЗенека", "org_type": "pharma_bd",
        "description": "Глобальная научно-ориентированная биофармацевтическая компания с фокусом на онкологию, орфанные, кардиометаболические, респираторные и иммунологические заболевания.",
        "modalities": ["biologics_mab_adc", "small_molecules", "cell_gene_therapy", "rna_mrna_lnp"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology", "metabolic_infectious"],
        "offering_intents": ["in_licensing", "co_development", "pilot_partner", "hiring", "mentorship_offer"],
        "seeking_intents": ["out_licensing", "pilot_deployment", "ip_licensing", "job_mentorship"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-19", "booth_number": 19, "floor2_place_id": "booth_19", "map_zone_id": "stand-19",
        "name": "Генериум", "org_type": "pharma_bd",
        "description": "Лидер российской биофармацевтики: полный цикл разработки и фармпроизводства оригинальных биопрепаратов, средств для орфанных заболеваний, клеточной и генной терапии.",
        "modalities": ["biologics_mab_adc", "cell_gene_therapy", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["rare_orphan", "oncology", "immunology", "cns_neuro"],
        "offering_intents": ["in_licensing", "co_development", "pilot_partner", "hiring", "mentorship_offer", "sponsored_research"],
        "seeking_intents": ["out_licensing", "pilot_deployment", "ip_licensing", "job_mentorship"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-20", "booth_number": 20, "floor2_place_id": "booth_20", "map_zone_id": "stand-20",
        "name": "Биолайн", "org_type": "cro_cdmo",
        "description": "Поставщик аналитического, клеточного и диагностического оборудования: проточная цитометрия, секвенирование, автоматизация пробоподготовки и реагентика.",
        "modalities": ["diagnostics_ai_bio", "cell_gene_therapy", "biologics_mab_adc"],
        "therapeutic_areas": ["oncology", "immunology", "platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["discovery", "preclinical_ind"],
    },
    {
        "id": "partner-booth-21", "booth_number": 21, "floor2_place_id": "booth_21", "map_zone_id": "stand-21",
        "name": "НИИ ХимРар", "org_type": "cro_cdmo",
        "description": "Интегрированный исследовательский центр: контрактная медицинская химия, скрининг, фармакокинетика и токсикология, доклинические исследования и масштабирование технологий синтеза АФС.",
        "modalities": ["small_molecules", "biologics_mab_adc", "rna_mrna_lnp", "diagnostics_ai_bio"],
        "therapeutic_areas": ["oncology", "cns_neuro", "metabolic_infectious", "immunology"],
        "offering_intents": ["contract_services", "co_development", "in_licensing", "hiring"],
        "seeking_intents": ["outsource_cro_cdmo", "out_licensing", "rd_collaboration"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_1_2"],
    },
    {
        "id": "partner-booth-22", "booth_number": 22, "floor2_place_id": "booth_22", "map_zone_id": "stand-22",
        "name": "Биомирикс", "org_type": "biotech_startup",
        "description": "Биотехнологический разработчик мультиомиксных платформ, биоинформатического поиска мишеней и AI-инженерии терапевтических белков и систем доставки.",
        "modalities": ["diagnostics_ai_bio", "rna_mrna_lnp", "biologics_mab_adc"],
        "therapeutic_areas": ["oncology", "immunology", "rare_orphan"],
        "offering_intents": ["contract_services", "pilot_deployment", "out_licensing"],
        "seeking_intents": ["pilot_partner", "deal_flow", "outsource_cro_cdmo"],
        "dev_stages": ["discovery", "preclinical_ind"],
    },
    {
        "id": "partner-booth-23", "booth_number": 23, "floor2_place_id": "booth_23", "map_zone_id": "stand-23",
        "name": "Владисарт", "org_type": "cro_cdmo",
        "description": "Российский производитель мембранных фильтров, капсул и кассет тангенциальной фильтрации для биофармацевтики, вакцинного и LNP-производства.",
        "modalities": ["gmp_cdmo_analytical", "biologics_mab_adc", "rna_mrna_lnp"],
        "therapeutic_areas": ["platform_agnostic", "metabolic_infectious"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-24", "booth_number": 24, "floor2_place_id": "booth_24", "map_zone_id": "stand-24",
        "name": "Биолабмикс", "org_type": "cro_cdmo",
        "description": "Отечественный производитель ферментов, модифицированных нуклеотидов, кэп-аналогов для синтеза мРНК, наборов для ПЦР и секвенирования, а также реагентов для редактирования генома.",
        "modalities": ["rna_mrna_lnp", "cell_gene_therapy", "diagnostics_ai_bio"],
        "therapeutic_areas": ["platform_agnostic", "oncology", "metabolic_infectious"],
        "offering_intents": ["contract_services", "co_development", "hiring"],
        "seeking_intents": ["outsource_cro_cdmo", "pilot_partner", "rd_collaboration"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_1_2"],
    },
    {
        "id": "partner-booth-25", "booth_number": 25, "floor2_place_id": "booth_25", "map_zone_id": "stand-25",
        "name": "Компания Пущинские Лаборатории", "org_type": "cro_cdmo",
        "description": "Контрактные исследования и разработка биотехнологических продуктов: создание штаммов-продуцентов, биоаналитика, иммуногенность и доклинические модели.",
        "modalities": ["biologics_mab_adc", "cell_gene_therapy", "small_molecules"],
        "therapeutic_areas": ["oncology", "immunology", "rare_orphan"],
        "offering_intents": ["contract_services", "hiring"],
        "seeking_intents": ["outsource_cro_cdmo", "job_mentorship"],
        "dev_stages": ["preclinical_ind", "phase_1_2"],
    },
    {
        "id": "partner-booth-26", "booth_number": 26, "floor2_place_id": "booth_26", "map_zone_id": "stand-26",
        "name": "АлианБио", "org_type": "cro_cdmo",
        "description": "Специализированные реагенты, рекомбинантные цитокины, антитела для проточной цитометрии и питательные среды для клеточной терапии и иммунологии.",
        "modalities": ["cell_gene_therapy", "biologics_mab_adc", "diagnostics_ai_bio"],
        "therapeutic_areas": ["immunology", "oncology", "platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-27", "booth_number": 27, "floor2_place_id": "booth_27", "map_zone_id": "stand-27",
        "name": "Гринвэн", "org_type": "cro_cdmo",
        "description": "Лабораторное и хроматографическое оборудование, системы очистки воды, климатические камеры стабильности и комплектация аналитических лабораторий.",
        "modalities": ["small_molecules", "biologics_mab_adc", "gmp_cdmo_analytical"],
        "therapeutic_areas": ["platform_agnostic"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-28", "booth_number": 28, "floor2_place_id": "booth_28", "map_zone_id": "stand-28",
        "name": "Техноинфо", "org_type": "cro_cdmo",
        "description": "Инженерный центр поставки, методической поддержки и сервиса масс-спектрометрического, ЯМР, хроматографического и биофизического оборудования.",
        "modalities": ["small_molecules", "biologics_mab_adc", "diagnostics_ai_bio"],
        "therapeutic_areas": ["platform_agnostic", "oncology"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo", "rd_collaboration"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-29", "booth_number": 29, "floor2_place_id": "booth_29", "map_zone_id": "stand-29",
        "name": "Фармсервис", "org_type": "cro_cdmo",
        "description": "Регуляторное сопровождение, организация клинических исследований I–IV фаз, регистрация лекарственных средств в РФ и ЕАЭС, фармаконадзор и производственный аудит.",
        "modalities": ["gmp_cdmo_analytical", "biologics_mab_adc", "small_molecules"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology", "metabolic_infectious"],
        "offering_intents": ["contract_services", "hiring"],
        "seeking_intents": ["outsource_cro_cdmo", "pilot_partner"],
        "dev_stages": ["phase_1_2", "phase_3_gmp"],
    },
    {
        "id": "partner-booth-30", "booth_number": 30, "floor2_place_id": "booth_30", "map_zone_id": "stand-30",
        "name": "БМК Групп", "org_type": "cro_cdmo",
        "description": "Контрактная разработка биомедицинских клеточных продуктов (БМКП), проектирование производственных участков, валидация чистых помещений и трансфер биотехнологий.",
        "modalities": ["cell_gene_therapy", "gmp_cdmo_analytical", "biologics_mab_adc"],
        "therapeutic_areas": ["oncology", "rare_orphan", "cns_neuro"],
        "offering_intents": ["contract_services"],
        "seeking_intents": ["outsource_cro_cdmo"],
        "dev_stages": ["phase_3_gmp"],
    },
    {
        "id": "partner-booth-31", "booth_number": 31, "floor2_place_id": "booth_31", "map_zone_id": "stand-31",
        "name": "Информац. партнер", "org_type": "media",
        "description": "Объединённый пресс-стенд официальных информационных партнёров саммита (GxP News, ПЦР.Новости, Биомолекула): интервью, репортажи и освещение сделок.",
        "modalities": ["diagnostics_ai_bio", "biologics_mab_adc", "cell_gene_therapy", "rna_mrna_lnp", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic", "oncology", "rare_orphan"],
        "offering_intents": ["rd_collaboration", "mentorship_offer"],
        "seeking_intents": ["rd_collaboration", "job_mentorship"],
        "dev_stages": ["discovery", "preclinical_ind", "phase_1_2", "phase_3_gmp"],
    },
)


# ---------------------------------------------------------------------------
# Text Normalization, Layout Recovery, Zero-PII & Hobby Scrubbing
# ---------------------------------------------------------------------------

_EN_COMMON_WORDS_RE = re.compile(
    r"\b(?:the|and|for|with|from|that|this|are|our|have|has|was|were|into|about|"
    r"working|developing|research|researching|screening|studies|disease|therapies|"
    r"therapy|vaccines|delivery|small|molecules|inhibitors|pathways|constructs|"
    r"contact|completed|biotech|founder|scientist|clinical|preclinical|oncology|"
    r"immunology|genomics|diagnostics|protein|antibodies|medicine|medical|patient|"
    r"patients|platform|discovery|development|drug|drugs|cell|cells|gene)\b",
    re.IGNORECASE,
)
_EN_CONTRACTION_RE = re.compile(r"[A-Za-z]'[A-Za-z]{1,2}\b")
_EN_ABBREV_RE = re.compile(r"\b(?:e\.g\.|i\.e\.|ph\.d\.|m\.d\.|dr\.|st\.|mr\.|mrs\.|vs\.|etc\.)", re.IGNORECASE)


def _maybe_fix_qwerty_line(line: str) -> str:
    """Recover Russian text typed on US QWERTY layout (e.g. `k.,k. ghjuhfvv...`)."""
    stripped = line.strip()
    if not stripped:
        return ""
    latin_letters = sum(1 for ch in stripped if "a" <= ch.lower() <= "z")
    cyrillic_letters = sum(1 for ch in stripped if "а" <= ch.lower() <= "я" or ch.lower() == "ё")
    if cyrillic_letters > 0 or latin_letters < 10:
        return stripped
    # Guard against corrupting genuine English biotech prose:
    # Russian-on-QWERTY has very low Latin vowel ratio (~10%) and few/no English words.
    en_vowels = sum(1 for ch in stripped.lower() if ch in "aeiouy")
    en_vowel_ratio = en_vowels / max(1, latin_letters)
    en_word_hits = len(_EN_COMMON_WORDS_RE.findall(stripped))
    if en_vowel_ratio >= 0.24 or en_word_hits >= 2:
        return stripped
    # Exclude normal English contractions (We're, Alzheimer's) and abbreviations (e.g., Ph.D.)
    punct_probe = _EN_ABBREV_RE.sub(" ", _EN_CONTRACTION_RE.sub(" ", stripped))
    punct_in_word = len(re.findall(r"[A-Za-z][.,;'\[\]][A-Za-z]|[.,;'\[\]][A-Za-z]{2,}", punct_probe))
    consonant_clusters = len(re.findall(r"[bcdfghjklmnpqrstvwxz]{4,}", punct_probe.lower()))
    if punct_in_word >= 1 or consonant_clusters >= 2:
        converted = stripped.translate(_US_TO_RU)
        vowels_ru = sum(1 for ch in converted.lower() if ch in "аеёиоуыэюя")
        if vowels_ru >= max(2, int(latin_letters * 0.22)):
            return converted
    return stripped


def scrub_pii(text: str) -> str:
    """Remove emails, phones, handles, and URLs before embedding/logging (preserving line breaks)."""
    if not text:
        return ""
    out_lines: list[str] = []
    for raw_line in str(text).splitlines():
        cleaned = raw_line
        for pat in _PII_PATTERNS:
            cleaned = pat.sub(" ", cleaned)
        out_lines.append(cleaned)
    return "\n".join(out_lines)


def strip_ignored_topics(text: str) -> str:
    """Remove non-professional hobby noise so it never affects matching or XAI."""
    if not text:
        return ""
    return _IGNORED_RE.sub(" ", text)


def prepare_text(text: str, *, strip_hobbies: bool = True, remove_pii: bool = True) -> str:
    """Normalize bilingual RU/EN text with Zero-PII first, then layout recovery, ё->е, optional hobby scrubbing."""
    if not text:
        return ""
    raw = scrub_pii(str(text)) if remove_pii else str(text)
    lines = [_maybe_fix_qwerty_line(ln) for ln in raw.splitlines()]
    joined = " ".join(ln for ln in lines if ln)
    if remove_pii:
        joined = scrub_pii(joined)
    joined = joined.replace("ё", "е").replace("Ё", "Е")
    if strip_hobbies:
        joined = strip_ignored_topics(joined)
    return " ".join(joined.split())


def norm_company(company: str) -> str:
    """Normalize organization name for same-company deduplication."""
    if not company:
        return ""
    s = company.casefold().replace("ё", "е")
    s = re.sub(r"[«»\"'`]", " ", s)
    s = re.sub(r"\b(?:ооо|ао|пао|зао|гк|фгбу|фгаоу|фгбоу|нии|нко|inc|llc|ltd|corp|gmbh|демо)\b", " ", s)
    s = re.sub(r"[^a-zа-я0-9]+", " ", s).strip()
    return s


# ---------------------------------------------------------------------------
# Controlled Vocabulary Extraction & Deterministic 128D INT8 Vectors
# ---------------------------------------------------------------------------

_SHORT_KW_REGEX_CACHE: dict[str, re.Pattern[str]] = {}


def _keyword_in_text(kw: str, low_text: str) -> bool:
    """Match short acronyms/tokens (<=3 chars) on word boundaries to avoid substring false positives."""
    stripped = kw.strip()
    if not stripped:
        return False
    if len(stripped) <= 3:
        pat = _SHORT_KW_REGEX_CACHE.get(stripped)
        if pat is None:
            pat = re.compile(rf"(?<![a-zа-я0-9]){re.escape(stripped)}(?![a-zа-я0-9])")
            _SHORT_KW_REGEX_CACHE[stripped] = pat
        return pat.search(low_text) is not None
    return kw in low_text


def extract_modalities(text: str, limit: int = 5) -> list[str]:
    low = " " + prepare_text(text).casefold() + " "
    scored: list[tuple[int, str]] = []
    for mod, kws in MODALITY_KEYWORDS.items():
        hits = sum(1 for kw in kws if _keyword_in_text(kw, low))
        if hits > 0:
            scored.append((hits, mod))
    scored.sort(key=lambda x: (-x[0], x[1]))
    return [mod for _, mod in scored[:limit]]


def extract_therapeutic_areas(text: str, limit: int = 5) -> list[str]:
    low = " " + prepare_text(text).casefold() + " "
    scored: list[tuple[int, str]] = []
    for ta, kws in TA_KEYWORDS.items():
        hits = sum(1 for kw in kws if _keyword_in_text(kw, low))
        if hits > 0:
            scored.append((hits, ta))
    scored.sort(key=lambda x: (-x[0], x[1]))
    return [ta for _, ta in scored[:limit]]


def extract_dev_stages(text: str) -> list[str]:
    low = " " + prepare_text(text).casefold() + " "
    found: list[str] = []
    for stage in DEV_STAGES:
        if any(_keyword_in_text(kw, low) for kw in STAGE_KEYWORDS[stage]):
            found.append(stage)
    return found


def extract_concepts(text: str) -> list[str]:
    low = " " + prepare_text(text).casefold() + " "
    found: list[str] = []
    for concept, kws in CONCEPT_PATTERNS.items():
        if any(_keyword_in_text(kw, low) for kw in kws):
            found.append(concept)
    return found


def _hash_feature(feature: str) -> tuple[int, float]:
    """Deterministic signed feature projection into [0, VECTOR_DIM)."""
    digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
    val = int.from_bytes(digest, "little")
    idx = val % VECTOR_DIM
    sign = 1.0 if ((val >> 16) & 1) == 0 else -1.0
    return idx, sign


def encode_text_128d(
    text: str,
    *,
    prefix: str = "",
    extra_tags: Sequence[str] | None = None,
    strip_hobbies: bool = True,
) -> list[float]:
    """Deterministic bilingual char/word n-gram + biotech concept 128D L2 vector.

    Works with zero external model weights and aligns synonyms across RU & EN
    by projecting canonical modalities, TAs, and fine-grained biotech concepts
    with higher weight alongside lexical word/char features.
    """
    clean = prepare_text(text, strip_hobbies=strip_hobbies, remove_pii=True)
    low = clean.casefold()
    vec = [0.0] * VECTOR_DIM

    def add_feat(key: str, weight: float) -> None:
        # Spread each feature across 2 independent hashes to reduce collisions
        idx1, s1 = _hash_feature("a:" + key)
        idx2, s2 = _hash_feature("b:" + key)
        vec[idx1] += s1 * weight
        vec[idx2] += s2 * (weight * 0.7)

    # 1. Canonical biotech concepts & taxonomy (bridges RU/EN vocabulary gap)
    for mod in extract_modalities(clean, limit=6):
        add_feat("mod:" + mod, 2.4)
    for ta in extract_therapeutic_areas(clean, limit=6):
        add_feat("ta:" + ta, 2.0)
    for concept in extract_concepts(clean):
        add_feat("cpt:" + concept, 2.8)
    for stage in extract_dev_stages(clean):
        add_feat("stg:" + stage, 1.4)

    if extra_tags:
        for tag in extra_tags:
            t = str(tag).strip().casefold()
            if t:
                add_feat("tag:" + t, 2.2)

    if prefix:
        add_feat("pfx:" + prefix.casefold(), 0.35)

    # 2. Word tokens (lemmatized stem prefixes) + word bigrams
    tokens = [
        tok for tok in re.findall(r"[a-zа-я0-9][a-zа-я0-9\-/+]{1,}", low)
        if tok not in _RU_STOPWORDS and len(tok) >= 2
    ]
    for tok in tokens:
        stem = tok[:6] if len(tok) > 6 else tok
        add_feat("w:" + stem, 1.0)
        # Character 3-grams and 4-grams capture morphology and bilingual roots
        if len(tok) >= 4:
            padded = f"<{tok}>"
            for i in range(len(padded) - 2):
                add_feat("c3:" + padded[i:i + 3], 0.35)
            for i in range(len(padded) - 3):
                add_feat("c4:" + padded[i:i + 4], 0.45)

    for i in range(len(tokens) - 1):
        add_feat(f"bg:{tokens[i][:5]}_{tokens[i + 1][:5]}", 0.8)

    norm = math.sqrt(sum(v * v for v in vec))
    if norm <= 1e-12:
        return [0.0] * VECTOR_DIM
    return [v / norm for v in vec]


def quantize_int8(vec_f32: Sequence[float]) -> tuple[bytes, float]:
    """Quantize a 128D float vector to symmetric INT8 + float32 scale."""
    if len(vec_f32) != VECTOR_DIM:
        raise ValueError(f"Expected {VECTOR_DIM}D vector, got {len(vec_f32)}")
    max_abs = max((abs(float(x)) for x in vec_f32), default=0.0)
    if max_abs <= 1e-12:
        return bytes(VECTOR_DIM), 1.0 / 127.0
    scale = max_abs / 127.0
    inv = 1.0 / scale
    q = [max(-127, min(127, int(round(float(x) * inv)))) for x in vec_f32]
    return struct.pack(f"<{VECTOR_DIM}b", *q), float(scale)


def dequantize_int8(vec_bytes: bytes, scale: float) -> list[float]:
    """Dequantize 128B signed INT8 buffer back to float list."""
    if len(vec_bytes) != VECTOR_DIM:
        raise ValueError(f"Expected {VECTOR_DIM} bytes, got {len(vec_bytes)}")
    vals = struct.unpack(f"<{VECTOR_DIM}b", vec_bytes)
    s = float(scale)
    return [v * s for v in vals]


def cosine_f32(a: Sequence[float], b: Sequence[float]) -> float:
    """Cosine similarity in [-1, 1] (returns 0.0 safely for zero or non-finite inputs)."""
    if not a or not b or len(a) != len(b):
        return 0.0
    if np is not None:
        va = np.asarray(a, dtype=np.float32)
        vb = np.asarray(b, dtype=np.float32)
        if not (np.all(np.isfinite(va)) and np.all(np.isfinite(vb))):
            return 0.0
        na = float(np.linalg.norm(va))
        nb = float(np.linalg.norm(vb))
        if not math.isfinite(na) or not math.isfinite(nb) or na <= 1e-12 or nb <= 1e-12:
            return 0.0
        res = float(np.dot(va, vb) / (na * nb))
        return res if math.isfinite(res) else 0.0
    fa = [float(x) for x in a]
    fb = [float(y) for y in b]
    if not (all(math.isfinite(x) for x in fa) and all(math.isfinite(y) for y in fb)):
        return 0.0
    dot = sum(x * y for x, y in zip(fa, fb))
    na = math.sqrt(sum(x * x for x in fa))
    nb = math.sqrt(sum(y * y for y in fb))
    if not math.isfinite(na) or not math.isfinite(nb) or na <= 1e-12 or nb <= 1e-12:
        return 0.0
    res = dot / (na * nb)
    return res if math.isfinite(res) else 0.0


def dot_int8(a_bytes: bytes, a_scale: float, b_bytes: bytes, b_scale: float) -> float:
    """Fast INT8 dot product matching on-device Kotlin/JS arithmetic."""
    if len(a_bytes) != VECTOR_DIM or len(b_bytes) != VECTOR_DIM:
        return 0.0
    sa, sb = float(a_scale), float(b_scale)
    if not (math.isfinite(sa) and math.isfinite(sb)):
        return 0.0
    qa = struct.unpack(f"<{VECTOR_DIM}b", a_bytes)
    qb = struct.unpack(f"<{VECTOR_DIM}b", b_bytes)
    acc = sum(x * y for x, y in zip(qa, qb))
    res = float(acc) * sa * sb
    return res if math.isfinite(res) else 0.0


# ---------------------------------------------------------------------------
# SBSV 128D INT8 Binary Vector Pack Builder & Parser
# ---------------------------------------------------------------------------

def build_sbsv_pack(records: Sequence[Mapping[str, Any]]) -> bytes:
    """Build compact SBSV binary pack for instant <2ms on-device dot-product.

    Format (little-endian):
      Header (12 bytes):
        magic   : 4s  = b"SBSV"
        version : u16 = 1
        dim     : u16 = 128
        count   : u32 = len(valid_records)
      Per record:
        entity_type   : u8  (1=person_seek, 2=person_offer, 3=session, 4=partner, 5=news)
        entity_id_len : u8
        entity_id     : utf8 bytes
        scale         : f32
        vec           : int8[128]
    """
    chunks: list[bytes] = []
    valid_count = 0
    for rec in records:
        raw_type = rec.get("entity_type", "person_offer")
        if isinstance(raw_type, int):
            type_code = raw_type
        else:
            type_code = ENTITY_TYPE_TO_CODE.get(str(raw_type), 0)
        if type_code <= 0 or type_code > 255:
            continue
        eid_bytes = str(rec.get("entity_id", "")).encode("utf-8")[:255]
        if not eid_bytes:
            continue
        if "vec_int8" in rec and rec["vec_int8"] is not None:
            vec_bytes = bytes(rec["vec_int8"])
            scale = float(rec.get("scale", 1.0 / 127.0))
            if len(vec_bytes) != VECTOR_DIM or not math.isfinite(scale):
                continue
        elif "vec_f32" in rec and rec["vec_f32"] is not None:
            vec_bytes, scale = quantize_int8(rec["vec_f32"])
        else:
            continue
        chunks.append(struct.pack(SBSV_RECORD_HEADER_FORMAT, type_code, len(eid_bytes)))
        chunks.append(eid_bytes)
        chunks.append(struct.pack("<f", scale))
        chunks.append(vec_bytes)
        valid_count += 1

    header = struct.pack(SBSV_HEADER_FORMAT, SBSV_MAGIC, SBSV_VERSION, VECTOR_DIM, valid_count)
    return header + b"".join(chunks)


def parse_sbsv_pack(blob: bytes) -> dict[str, Any]:
    """Decode an SBSV binary vector pack back into header + records."""
    if len(blob) < 12:
        raise ValueError("SBSV payload too short")
    magic, version, dim, count = struct.unpack_from(SBSV_HEADER_FORMAT, blob, 0)
    if magic != SBSV_MAGIC:
        raise ValueError(f"Invalid SBSV magic: {magic!r}")
    if version != SBSV_VERSION:
        raise ValueError(f"Unsupported SBSV version: {version}")
    if dim != VECTOR_DIM:
        raise ValueError(f"Unsupported SBSV dim: {dim}")
    offset = 12
    records: list[dict[str, Any]] = []
    for _ in range(count):
        if offset + 2 > len(blob):
            raise ValueError("Truncated SBSV record header")
        type_code, id_len = struct.unpack_from(SBSV_RECORD_HEADER_FORMAT, blob, offset)
        offset += 2
        if offset + id_len + 4 + dim > len(blob):
            raise ValueError("Truncated SBSV record payload")
        eid = blob[offset:offset + id_len].decode("utf-8")
        offset += id_len
        (scale,) = struct.unpack_from("<f", blob, offset)
        if not math.isfinite(scale):
            raise ValueError("Non-finite scale in SBSV record")
        offset += 4
        vec_int8 = blob[offset:offset + dim]
        offset += dim
        records.append({
            "entity_type_code": type_code,
            "entity_type": CODE_TO_ENTITY_TYPE.get(type_code, f"type_{type_code}"),
            "entity_id": eid,
            "scale": float(scale),
            "vec_int8": vec_int8,
        })
    if offset != len(blob):
        raise ValueError("Trailing bytes in SBSV payload")
    return {
        "magic": magic,
        "version": version,
        "dim": dim,
        "count": count,
        "records": records,
    }


# ---------------------------------------------------------------------------
# Zero-Input Cold-Start Auto-Inference & Endowed Progress (35%..100%)
# ---------------------------------------------------------------------------

def _email_domain_persona_hint(email: str) -> str:
    if not email or "@" not in email:
        return ""
    domain = email.split("@", 1)[1].strip().lower()
    if any(k in domain for k in ("ventures", "capital", "fund", ".vc", "invest")):
        return "investor_vc"
    if any(k in domain for k in ("cro", "cdmo", "lab", "himrar", "biolab", "helicon")):
        return "cro_cdmo"
    if any(k in domain for k in ("pharma", "biocad", "generium", "astrazeneca", "r-pharm", "geropharm")):
        return "pharma_bd"
    if any(k in domain for k in (".edu", ".ac.", "msu", "sirius", "skoltech", "ras.ru", "uni", "inst")):
        return "academia_talent"
    if any(k in domain for k in ("bio", "therapeutics", "tx", "med", "onc")):
        return "biotech_startup"
    return ""


# ---------------------------------------------------------------------------
# Zero-Shot Semantic Prototype Classification (taxonomy_chips_128d.bin)
# ---------------------------------------------------------------------------

# Mapping of all 28 A100-encoded `chip_*` prototypes -> canonical RecSys axes
TAXONOMY_CHIP_TO_PROFILE: dict[str, dict[str, str]] = {
    # Group 1: Biotherapeutic Platforms & Modalities (6)
    "chip_gene_crispr": {"modality": "cell_gene_therapy", "stage": "discovery"},
    "chip_cell_cart": {"modality": "cell_gene_therapy"},
    "chip_mrna_oligo": {"modality": "rna_mrna_lnp"},
    "chip_antibodies_adc": {"modality": "biologics_mab_adc"},
    "chip_vaccines_immuno": {"modality": "biologics_mab_adc", "ta": "immunology"},
    "chip_small_mol": {"modality": "small_molecules", "stage": "discovery"},
    # Group 2: Delivery Systems & Formulation (4)
    "chip_lnp_nano": {"modality": "rna_mrna_lnp"},
    "chip_aav_vectors": {"modality": "cell_gene_therapy"},
    "chip_cell_carriers": {"modality": "rna_mrna_lnp"},
    "chip_formulation": {"modality": "biologics_mab_adc", "stage": "preclinical_ind"},
    # Group 3: Therapeutic Areas & Diagnostics (5)
    "chip_oncology": {"ta": "oncology"},
    "chip_orphan": {"ta": "rare_orphan"},
    "chip_infectious": {"ta": "metabolic_infectious"},
    "chip_cns": {"ta": "cns_neuro"},
    "chip_ivd_biomarkers": {"modality": "diagnostics_ai_bio"},
    # Group 4: AI, Bioinformatics & Pharma Software (4)
    "chip_ai_modeling": {"modality": "diagnostics_ai_bio"},
    "chip_omics_bioinfo": {"modality": "diagnostics_ai_bio"},
    "chip_pharma_sw_lims": {"modality": "diagnostics_ai_bio"},
    "chip_biostat_rwe": {"modality": "diagnostics_ai_bio", "stage": "phase_1_2"},
    # Group 5: Preclinical, Clinical, QC & Manufacturing (5)
    "chip_preclinical_dmpk": {"modality": "gmp_cdmo_analytical", "stage": "preclinical_ind"},
    "chip_clinical_cro": {"modality": "gmp_cdmo_analytical", "stage": "phase_1_2"},
    "chip_bioanalytics_qc": {"modality": "gmp_cdmo_analytical"},
    "chip_regulatory_ctd": {"modality": "gmp_cdmo_analytical", "stage": "phase_3_gmp"},
    "chip_gmp_scaleup": {"modality": "gmp_cdmo_analytical", "stage": "phase_3_gmp"},
    # Group 6: Deals, Partnerships & Careers (4)
    "chip_vc_grants": {"intent_group": "investment", "persona_hint": "investor_vc"},
    "chip_rd_pilots": {"intent_group": "rd_pilot"},
    "chip_ip_transfer": {"intent_group": "tech_transfer"},
    "chip_career_mentor": {"intent_group": "internship_mentorship", "persona_hint": "academia_talent"},
}

TAXONOMY_GOAL_TO_INTENT_GROUP: dict[str, str] = {
    "goal_investment": "investment",
    "goal_rd_pilot": "rd_pilot",
    "goal_hiring": "hiring",
    "goal_internship_mentorship": "internship_mentorship",
    "goal_tech_transfer": "tech_transfer",
    "goal_networking": "networking",
}

_CRO_CMC_CHIPS: frozenset[str] = frozenset({
    "chip_preclinical_dmpk",
    "chip_clinical_cro",
    "chip_bioanalytics_qc",
    "chip_regulatory_ctd",
    "chip_gmp_scaleup",
})

_TAXONOMY_PROTOTYPES_CACHE: dict[tuple[str, int, int], dict[str, Any]] = {}
_SEMANTIC_ENCODER_CACHE: dict[tuple[str, str, int, int], Any] = {}
_EMBED_TEXT_CACHE: OrderedDict[tuple[str, str, bool], list[float] | None] = OrderedDict()
_EMBED_TEXT_CACHE_MAX = 512


def tokenize_m2v_text(clean_text: str, vocab: Mapping[str, Any]) -> list[str]:
    """Shared punctuation-free bilingual tokenizer + stemmer for Model2Vec (P1-20, P2-11)."""
    low = (clean_text or "").casefold()
    raw_tokens = re.findall(r"[a-zа-я0-9_\-=]+", low)
    toks: list[str] = []
    for tok in raw_tokens:
        toks.append(tok)
        if "-" in tok:
            for part in tok.split("-"):
                if len(part) >= 3:
                    toks.append(part)
        if len(tok) >= 6 and "=" not in tok:
            stem5 = tok[:5]
            toks.append(stem5)
            if tok not in vocab and stem5 not in vocab:
                toks.append(tok[:4])
    return toks


def _default_model_dir() -> Path:
    env_dir = os.environ.get("RECSYS_MODEL_DIR", "").strip()
    return Path(env_dir) if env_dir else _MODELS_DIR


def clear_semantic_caches() -> None:
    """Clear lazily loaded taxonomy prototype and semantic encoder caches."""
    _TAXONOMY_PROTOTYPES_CACHE.clear()
    _SEMANTIC_ENCODER_CACHE.clear()
    _EMBED_TEXT_CACHE.clear()


def _l2_normalize_vec(vec: Sequence[float]) -> list[float]:
    if len(vec) != VECTOR_DIM:
        return []
    try:
        vals = [float(x) for x in vec]
    except Exception:
        return []
    if not all(math.isfinite(v) for v in vals):
        return []
    norm = math.sqrt(sum(v * v for v in vals))
    if not math.isfinite(norm) or norm <= 1e-12:
        return []
    inv = 1.0 / norm
    return [v * inv for v in vals]


def _coerce_vec_f32(vec: Sequence[float] | tuple[bytes, float] | None) -> list[float]:
    """Accept a 128D float sequence or (vec_int8, scale) tuple and return unit 128D float list."""
    if vec is None:
        return []
    if (
        isinstance(vec, tuple)
        and len(vec) == 2
        and isinstance(vec[0], (bytes, bytearray, memoryview))
    ):
        try:
            scale_val = float(vec[1])
            if not math.isfinite(scale_val):
                return []
            vec = dequantize_int8(bytes(vec[0]), scale_val)
        except Exception:
            return []
    if np is not None and isinstance(vec, np.ndarray):
        arr = vec.reshape(-1)
        if arr.shape[0] != VECTOR_DIM or not np.all(np.isfinite(arr)):
            return []
        norm = float(np.linalg.norm(arr))
        if not math.isfinite(norm) or norm <= 1e-12:
            return []
        return [float(x) for x in (arr / norm).tolist()]
    if not isinstance(vec, Sequence) or isinstance(vec, (str, bytes, bytearray)):
        return []
    return _l2_normalize_vec(vec)


def _build_prototype_group(ids: list[str], vecs: list[list[float]]) -> dict[str, Any]:
    if not ids:
        return {
            "ids": [],
            "vecs": [],
            "mean": [],
            "centered": [],
            "mat": None,
            "mat_centered": None,
            "mean_np": None,
        }
    n = float(len(vecs))
    mean = [sum(v[d] for v in vecs) / n for d in range(VECTOR_DIM)]
    centered: list[list[float]] = []
    for v in vecs:
        diff = [v[d] - mean[d] for d in range(VECTOR_DIM)]
        dn = math.sqrt(sum(x * x for x in diff))
        centered.append([x / dn for x in diff] if dn > 1e-12 else [0.0] * VECTOR_DIM)

    mat = None
    mat_centered = None
    mean_np = None
    if np is not None:
        mat = np.asarray(vecs, dtype=np.float32)
        mat_centered = np.asarray(centered, dtype=np.float32)
        mean_np = np.asarray(mean, dtype=np.float32)

    return {
        "ids": ids,
        "vecs": vecs,
        "mean": mean,
        "centered": centered,
        "mat": mat,
        "mat_centered": mat_centered,
        "mean_np": mean_np,
    }


def load_taxonomy_chip_prototypes(path: str | Path | None = None) -> dict[str, Any] | None:
    """Lazily load and cache 34 A100-encoded 128D INT8 taxonomy prototypes (`taxonomy_chips_128d.bin`).

    Gracefully returns `None` (no-op) if the binary file is absent or unreadable.
    """
    target = Path(path) if path is not None else (_default_model_dir() / "taxonomy_chips_128d.bin")
    try:
        st = target.stat()
    except OSError:
        return None

    cache_key = (str(target.resolve()), st.st_mtime_ns, st.st_size)
    cached = _TAXONOMY_PROTOTYPES_CACHE.get(cache_key)
    if cached is not None:
        return cached

    try:
        parsed = parse_sbsv_pack(target.read_bytes())
    except Exception:
        return None

    chip_ids: list[str] = []
    chip_vecs: list[list[float]] = []
    goal_ids: list[str] = []
    goal_vecs: list[list[float]] = []
    vectors_by_id: dict[str, list[float]] = {}

    for rec in parsed.get("records") or []:
        eid = str(rec.get("entity_id") or "").strip()
        if not eid:
            continue
        try:
            vf = _l2_normalize_vec(dequantize_int8(rec["vec_int8"], rec["scale"]))
        except Exception:
            continue
        if not vf:
            continue
        vectors_by_id[eid] = vf
        if eid.startswith("goal_"):
            goal_ids.append(eid)
            goal_vecs.append(vf)
        else:
            chip_ids.append(eid)
            chip_vecs.append(vf)

    if not vectors_by_id:
        return None

    bundle = {
        "path": str(target.resolve()),
        "count": len(vectors_by_id),
        "chip_ids": chip_ids,
        "goal_ids": goal_ids,
        "vectors_by_id": vectors_by_id,
        "chips_group": _build_prototype_group(chip_ids, chip_vecs),
        "goals_group": _build_prototype_group(goal_ids, goal_vecs),
    }
    _TAXONOMY_PROTOTYPES_CACHE[cache_key] = bundle
    return bundle


def _load_onnx_semantic_encoder(model_dir: Path) -> Any | None:
    if ort is None or Tokenizer is None or np is None:
        return None
    onnx_path = model_dir / "model_int8.onnx"
    tok_path = model_dir / "tokenizer.json"
    try:
        st_m = onnx_path.stat()
        st_t = tok_path.stat()
    except OSError:
        return None

    key = ("onnx", str(onnx_path.resolve()), st_m.st_mtime_ns ^ st_t.st_mtime_ns, st_m.st_size + st_t.st_size)
    if key in _SEMANTIC_ENCODER_CACHE:
        return _SEMANTIC_ENCODER_CACHE[key]

    try:
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = 1
        opts.inter_op_num_threads = 1
        opts.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        opts.enable_mem_pattern = True
        opts.enable_cpu_mem_arena = True
        session = ort.InferenceSession(
            str(onnx_path),
            sess_options=opts,
            providers=["CPUExecutionProvider"],
        )
        tokenizer = Tokenizer.from_file(str(tok_path))
        tokenizer.no_padding()
        tokenizer.enable_truncation(max_length=256)
        input_names = {inp.name for inp in session.get_inputs()}
        encoder = ("onnx", session, tokenizer, input_names)
        _SEMANTIC_ENCODER_CACHE[key] = encoder
        return encoder
    except Exception:
        return None


def _load_m2v_semantic_encoder(model_dir: Path) -> Any | None:
    m2v_path = model_dir / "biotech_m2v_int8.bin"
    try:
        st = m2v_path.stat()
    except OSError:
        return None

    key = ("m2v", str(m2v_path.resolve()), st.st_mtime_ns, st.st_size)
    if key in _SEMANTIC_ENCODER_CACHE:
        return _SEMANTIC_ENCODER_CACHE[key]

    try:
        raw = m2v_path.read_bytes()
        if len(raw) < 12 or raw[:4] != b"M2V1":
            return None
        # Detect 12-byte v1 header (<4sHHI + per-token <Hff) vs legacy 10-byte header (<4sHI + <Hf)
        ver_or_dim, dim_v1, count_v1 = struct.unpack_from("<HHI", raw, 4)
        vocab: dict[str, tuple[float, list[float]]] = {}
        if ver_or_dim == 1 and dim_v1 == VECTOR_DIM and count_v1 > 0:
            offset = 12
            for _ in range(count_v1):
                if offset + 10 > len(raw):
                    break
                tlen, sif_w, scale = struct.unpack_from("<Hff", raw, offset)
                offset += 10
                tok = raw[offset:offset + tlen].decode("utf-8", errors="ignore")
                offset += tlen
                if offset + dim_v1 > len(raw):
                    break
                q = struct.unpack_from(f"<{dim_v1}b", raw, offset)
                offset += dim_v1
                if tok:
                    vocab[tok] = (float(sif_w), [v * float(scale) for v in q])
        else:
            dim_v0, count_v0 = struct.unpack_from("<HI", raw, 4)
            if dim_v0 != VECTOR_DIM or count_v0 <= 0:
                return None
            offset = 10
            for _ in range(count_v0):
                if offset + 2 > len(raw):
                    break
                (tlen,) = struct.unpack_from("<H", raw, offset)
                offset += 2
                tok = raw[offset:offset + tlen].decode("utf-8", errors="ignore")
                offset += tlen
                if offset + 4 + dim_v0 > len(raw):
                    break
                (scale,) = struct.unpack_from("<f", raw, offset)
                offset += 4
                q = struct.unpack_from(f"<{dim_v0}b", raw, offset)
                offset += dim_v0
                if tok:
                    vocab[tok] = (1.0, [v * float(scale) for v in q])
        if not vocab:
            return None
        encoder = ("m2v", vocab)
        _SEMANTIC_ENCODER_CACHE[key] = encoder
        return encoder
    except Exception:
        return None


def embed_text_128d(
    text: str,
    *,
    prefix: str = "passage",
    model_dir: str | Path | None = None,
    allow_onnx: bool | None = None,
) -> list[float] | None:
    """Encode text into the fine-tuned A100 128D semantic space.

    In web-server processes (`allow_onnx` omitted/False and `RECSYS_ALLOW_WEB_ONNX!=1`),
    uses ONLY the lightweight (~0.5 MB) Model2Vec INT8 encoder + bounded LRU cache
    to prevent synchronously loading 118 MB `model_int8.onnx` into a 512 MiB container (P1-20).
    Returns an L2-normalized 128D float list aligned with `taxonomy_chips_128d.bin`,
    or `None` gracefully when neither semantic model artifact is present.
    """
    clean = prepare_text(text, strip_hobbies=True, remove_pii=True)
    if not clean or not re.search(r"[A-Za-zА-Яа-яЁё]{2,}", clean):
        return None
    if prefix and not clean.lower().startswith(("query:", "passage:")):
        model_input = f"{prefix}: {clean}"
    else:
        model_input = clean

    use_onnx = (
        bool(allow_onnx)
        if allow_onnx is not None
        else os.environ.get("RECSYS_ALLOW_WEB_ONNX", "0").strip().lower() in ("1", "true", "yes", "on")
    )
    mdir = Path(model_dir) if model_dir is not None else _default_model_dir()
    mdir_key = str(mdir.resolve()) if mdir.exists() else str(mdir)
    cache_key = (mdir_key, model_input, use_onnx)
    if cache_key in _EMBED_TEXT_CACHE:
        _EMBED_TEXT_CACHE.move_to_end(cache_key)
        cached_vec = _EMBED_TEXT_CACHE[cache_key]
        return list(cached_vec) if cached_vec is not None else None

    result: list[float] | None = None
    if use_onnx:
        onnx_enc = _load_onnx_semantic_encoder(mdir)
        if onnx_enc is not None:
            _, session, tokenizer, input_names = onnx_enc
            try:
                enc = tokenizer.encode(model_input)
                input_ids = np.asarray([enc.ids], dtype=np.int64)
                attention_mask = np.asarray([enc.attention_mask], dtype=np.int64)
                feeds: dict[str, Any] = {}
                if "input_ids" in input_names:
                    feeds["input_ids"] = input_ids
                if "attention_mask" in input_names:
                    feeds["attention_mask"] = attention_mask
                if "token_type_ids" in input_names:
                    feeds["token_type_ids"] = np.zeros_like(input_ids, dtype=np.int64)
                arr = np.asarray(session.run(None, feeds)[0], dtype=np.float32)
                if arr.ndim == 3:
                    mask = attention_mask[..., None].astype(np.float32)
                    arr = (arr * mask).sum(axis=1) / np.maximum(mask.sum(axis=1), 1e-6)
                row = arr[0]
                if row.shape[0] >= VECTOR_DIM:
                    sub = row[:VECTOR_DIM]
                else:
                    sub = np.pad(row, (0, VECTOR_DIM - row.shape[0]))
                norm = float(np.linalg.norm(sub))
                if norm > 1e-12:
                    result = [float(x) for x in (sub / norm).tolist()]
            except Exception:
                result = None

    if result is None:
        m2v_enc = _load_m2v_semantic_encoder(mdir)
        if m2v_enc is not None:
            _, vocab = m2v_enc
            toks = tokenize_m2v_text(clean, vocab)
            acc = [0.0] * VECTOR_DIM
            hits = 0
            for tok in toks:
                entry = vocab.get(tok)
                if entry is None:
                    continue
                sif_w, qvec = entry
                for i in range(VECTOR_DIM):
                    acc[i] += sif_w * qvec[i]
                hits += 1
            if hits > 0:
                norm = math.sqrt(sum(v * v for v in acc))
                if norm > 1e-12:
                    result = [v / norm for v in acc]

    if len(_EMBED_TEXT_CACHE) >= _EMBED_TEXT_CACHE_MAX:
        _EMBED_TEXT_CACHE.popitem(last=False)
    _EMBED_TEXT_CACHE[cache_key] = list(result) if result is not None else None
    return result


def _score_prototype_group(
    v_unit: list[float],
    group: Mapping[str, Any],
    *,
    top_k: int,
    min_cos: float,
    min_cent: float = 0.05,
    rel_cent_ratio: float = 0.45,
) -> list[tuple[str, float, float, float]]:
    """Score unit 128D vector against a prototype group using raw-cos gating + centered-cos ranking."""
    ids: list[str] = group["ids"]
    if not ids or top_k <= 0:
        return []

    if np is not None and group["mat"] is not None:
        v_np = np.asarray(v_unit, dtype=np.float32)
        raw_sims = (group["mat"] @ v_np).tolist()
        vc = v_np - group["mean_np"]
        vc_norm = float(np.linalg.norm(vc))
        if vc_norm > 1e-6:
            cent_sims = (group["mat_centered"] @ (vc / vc_norm)).tolist()
            has_center_signal = True
        else:
            cent_sims = [0.0] * len(ids)
            has_center_signal = False
    else:
        vecs: list[list[float]] = group["vecs"]
        mean: list[float] = group["mean"]
        centered: list[list[float]] = group["centered"]
        raw_sims = [sum(a * b for a, b in zip(v_unit, pv)) for pv in vecs]
        vc_list = [v_unit[d] - mean[d] for d in range(VECTOR_DIM)]
        vc_norm = math.sqrt(sum(x * x for x in vc_list))
        if vc_norm > 1e-6:
            vc_unit = [x / vc_norm for x in vc_list]
            cent_sims = [sum(a * b for a, b in zip(vc_unit, cv)) for cv in centered]
            has_center_signal = True
        else:
            cent_sims = [0.0] * len(ids)
            has_center_signal = False

    passing: list[tuple[str, float, float, float]] = []
    for pid, rc, cc in zip(ids, raw_sims, cent_sims):
        raw_c = float(rc)
        cent_c = float(cc)
        if not (math.isfinite(raw_c) and math.isfinite(cent_c)):
            continue
        if raw_c < min_cos:
            continue
        # Centered cosine removes embedding-cone hubness while raw_cos breaks ties
        rank_score = cent_c if has_center_signal else raw_c
        passing.append((pid, raw_c, cent_c, rank_score))

    if not passing:
        return []

    passing.sort(key=lambda x: (-x[3], -x[1], x[0]))
    if has_center_signal:
        top_cent = passing[0][2]
        if top_cent < min_cent:
            return []
        cutoff = max(min_cent, top_cent * rel_cent_ratio)
        filtered = [row for row in passing if row[2] >= cutoff]
        return filtered[:top_k]
    return passing[:1]


def _map_intent_groups_for_persona(
    intent_groups: Sequence[str],
    persona: str,
) -> tuple[list[str], list[str]]:
    """Map high-level semantic goal groups to directional (seeking, offering) intents."""
    seeking: list[str] = []
    offering: list[str] = []

    def _add(lst: list[str], item: str) -> None:
        if item and item not in lst:
            lst.append(item)

    p = persona or "biotech_startup"
    for grp in intent_groups:
        if grp == "investment":
            if p == "investor_vc":
                _add(seeking, "deal_flow")
                _add(offering, "deal_flow")
            elif p == "pharma_bd":
                _add(seeking, "in_licensing")
                _add(offering, "in_licensing")
            elif p == "academia_talent":
                _add(seeking, "sponsored_research")
                _add(offering, "ip_licensing")
            else:
                _add(seeking, "fundraising")
                _add(offering, "out_licensing")
        elif grp == "rd_pilot":
            if p == "pharma_bd":
                for it in ("in_licensing", "pilot_partner", "co_development"):
                    _add(seeking, it)
                    _add(offering, it)
            elif p == "cro_cdmo":
                _add(seeking, "contract_services")
                _add(offering, "contract_services")
            elif p == "academia_talent":
                _add(seeking, "rd_collaboration")
                _add(offering, "rd_collaboration")
            elif p == "investor_vc":
                _add(seeking, "deal_flow")
                _add(offering, "deal_flow")
            else:
                _add(seeking, "out_licensing")
                _add(seeking, "pilot_deployment")
                _add(offering, "out_licensing")
                _add(offering, "pilot_deployment")
        elif grp == "hiring":
            if p == "academia_talent":
                _add(seeking, "job_mentorship")
                _add(offering, "job_mentorship")
            else:
                _add(seeking, "hiring")
                _add(offering, "hiring")
        elif grp == "internship_mentorship":
            if p == "academia_talent":
                _add(seeking, "job_mentorship")
                _add(offering, "job_mentorship")
            else:
                _add(seeking, "mentorship_offer")
                _add(offering, "mentorship_offer")
        elif grp == "tech_transfer":
            if p == "pharma_bd":
                _add(seeking, "in_licensing")
                _add(offering, "in_licensing")
            elif p == "investor_vc":
                _add(seeking, "deal_flow")
                _add(offering, "deal_flow")
            elif p == "academia_talent":
                _add(seeking, "ip_licensing")
                _add(seeking, "rd_collaboration")
                _add(offering, "ip_licensing")
                _add(offering, "rd_collaboration")
            else:
                _add(seeking, "ip_licensing")
                _add(seeking, "out_licensing")
                _add(offering, "ip_licensing")
                _add(offering, "out_licensing")

    return seeking, offering


def infer_semantic_chips_from_vector(
    vec_f32: Sequence[float] | tuple[bytes, float] | None,
    top_k: int = 4,
    min_cos: float = 0.22,
    *,
    prototypes_path: str | Path | None = None,
    persona: str = "",
) -> dict[str, Any]:
    """Zero-Shot Semantic Prototype Classification against `taxonomy_chips_128d.bin`.

    Matches a 128D semantic vector against the 28 `chip_*` and 6 `goal_*` A100
    prototypes using raw cosine gating (`cos >= min_cos`) with hubness-corrected
    centered-cosine ranking, returning matched chip/goal IDs and mapped canonical
    `modalities`, `therapeutic_areas`, `dev_stages`, directional intents, and
    optional `persona_hint`. Gracefully no-ops if prototypes are absent.
    """
    empty: dict[str, Any] = {
        "chips": [],
        "goals": [],
        "chip_ids": [],
        "goal_ids": [],
        "modalities": [],
        "therapeutic_areas": [],
        "dev_stages": [],
        "intent_groups": [],
        "seeking_intents": [],
        "offering_intents": [],
        "persona_hint": "",
        "source": "none",
    }
    v_unit = _coerce_vec_f32(vec_f32)
    if not v_unit:
        return empty
    bundle = load_taxonomy_chip_prototypes(prototypes_path)
    if bundle is None:
        return empty

    k = max(0, int(top_k))
    selected_chips = _score_prototype_group(
        v_unit,
        bundle["chips_group"],
        top_k=k,
        min_cos=float(min_cos),
        min_cent=0.05,
        rel_cent_ratio=0.45,
    )
    selected_goals = _score_prototype_group(
        v_unit,
        bundle["goals_group"],
        top_k=min(2, k),
        min_cos=float(min_cos),
        min_cent=0.08,
        rel_cent_ratio=0.50,
    )

    if not selected_chips and not selected_goals:
        return empty

    modalities: list[str] = []
    therapeutic_areas: list[str] = []
    dev_stages: list[str] = []
    intent_groups: list[str] = []

    def _add_unique(lst: list[str], val: str) -> None:
        if val and val not in lst:
            lst.append(val)

    for idx, (cid, _, cc, _) in enumerate(selected_chips):
        mapping = TAXONOMY_CHIP_TO_PROFILE.get(cid) or {}
        if "modality" in mapping:
            _add_unique(modalities, mapping["modality"])
        if "ta" in mapping:
            _add_unique(therapeutic_areas, mapping["ta"])
        if "stage" in mapping:
            _add_unique(dev_stages, mapping["stage"])
        if "intent_group" in mapping and (idx == 0 or cc >= 0.18):
            _add_unique(intent_groups, mapping["intent_group"])

    for gid, _, _, _ in selected_goals:
        grp = TAXONOMY_GOAL_TO_INTENT_GROUP.get(gid, "")
        if grp:
            _add_unique(intent_groups, grp)

    # Infer weak persona hint when prototypes strongly point to a specific role
    persona_hint = ""
    top_chip_id = selected_chips[0][0] if selected_chips else ""
    top_chip_cent = selected_chips[0][2] if selected_chips else 0.0
    top2_chip_ids = {cid for cid, *_ in selected_chips[:2]}
    top_goal_id = selected_goals[0][0] if selected_goals else ""
    top_goal_cent = selected_goals[0][2] if selected_goals else 0.0
    cmc_hits = sum(1 for cid, _, _, _ in selected_chips[:3] if cid in _CRO_CMC_CHIPS)

    if (top_chip_id == "chip_career_mentor" and top_chip_cent >= 0.14) or (
        top_goal_id == "goal_internship_mentorship" and top_goal_cent >= 0.16
    ):
        persona_hint = "academia_talent"
    elif (
        "chip_vc_grants" in top2_chip_ids
        and top_goal_id == "goal_investment"
        and top_goal_cent >= 0.16
    ):
        persona_hint = "investor_vc"
    elif cmc_hits >= 2 or (top_chip_id in _CRO_CMC_CHIPS and top_chip_cent >= 0.20):
        persona_hint = "cro_cdmo"

    effective_persona = persona or persona_hint or "biotech_startup"
    specific_groups = [g for g in intent_groups if g != "networking"]
    sem_seeking, sem_offering = _map_intent_groups_for_persona(specific_groups, effective_persona)

    return {
        "chips": [
            {"id": cid, "cos": round(rc, 4), "centered_cos": round(cc, 4), "score": round(rs, 4)}
            for cid, rc, cc, rs in selected_chips
        ],
        "goals": [
            {"id": gid, "cos": round(rc, 4), "centered_cos": round(cc, 4), "score": round(rs, 4)}
            for gid, rc, cc, rs in selected_goals
        ],
        "chip_ids": [cid for cid, *_ in selected_chips],
        "goal_ids": [gid for gid, *_ in selected_goals],
        "modalities": modalities[:5],
        "therapeutic_areas": therapeutic_areas[:5],
        "dev_stages": dev_stages[:2],
        "intent_groups": intent_groups,
        "seeking_intents": sem_seeking,
        "offering_intents": sem_offering,
        "persona_hint": persona_hint,
        "source": "taxonomy_chips_128d",
    }


def _parse_interests_field(raw: Any) -> list[str]:
    if isinstance(raw, (list, tuple, set)):
        return [x.strip() for x in raw if isinstance(x, str) and x.strip()]
    if isinstance(raw, str):
        s = raw.strip()
        if not s:
            return []
        # Detect JSON containers or JSON scalar literals so malformed JSON never splits into bogus items
        if s[0] in "[{]}" or s.lower() in ("null", "true", "false") or re.fullmatch(r"-?\d+(?:\.\d+)?", s):
            try:
                parsed = json.loads(s)
            except Exception:
                return []
            if isinstance(parsed, list):
                return [x.strip() for x in parsed if isinstance(x, str) and x.strip()]
            return []
        try:
            parsed = json.loads(s)
            if isinstance(parsed, list):
                return [x.strip() for x in parsed if isinstance(x, str) and x.strip()]
            if isinstance(parsed, str) and parsed.strip():
                return [parsed.strip()]
            return []
        except Exception:
            if any(ch in s for ch in "[]{}"):
                return []
            return [x.strip() for x in s.split(",") if x.strip()]
    return []


def compute_endowed_progress(
    user: Mapping[str, Any],
    explicit_profile: Mapping[str, Any] | None = None,
) -> int:
    """Compute interest-aware Endowed Progress percentage in [35, 100].

    Base 35% is granted immediately from summit registration (Endowed Progress
    Effect, Nunes & Dreze 2006) to prevent Blank Page Panic.

    Explicitly accounts for user interests (`user.interests`) AND selected
    RecSys preferences (`modalities`, `therapeutic_areas`, `seeking_intents`,
    `offering_intents`):
      - Base registration endowment:           35%
      - Company or position filled:           +10%
      - Bio (>= 15 chars):                    +10%
      - Explicit persona:                      +5%
      - Explicit dev_stages:                   +5%
      - Free-form/tag `user.interests`:       +10%
      - Selected `seeking_intents`:            +5%
      - Selected `offering_intents`:           +5%
      - Selected `modalities`:                 +8%
      - Selected `therapeutic_areas`:          +7%
                                     Total =  100%

    Without interests filled, completion stays strictly below 100%, and filling
    interests visibly raises the completion percentage.
    """
    pct = 35  # Base endowed progress from registration
    company = str(user.get("company") or user.get("organization") or "").strip()
    position = str(user.get("position") or user.get("positionStatus") or "").strip()
    bio = str(user.get("bio") or user.get("about") or "").strip()
    interests = _parse_interests_field(user.get("interests"))

    if company or position:
        pct += 10
    if len(bio) >= 15:
        pct += 10

    # Extract explicit structured selections (supports both explicit_profile dict and inline explicit user fields)
    exp_src: Mapping[str, Any] | None = explicit_profile
    if exp_src is None:
        if user.get("_resolved") is True:
            stored_exp = user.get("_explicit_fields")
            exp_src = stored_exp if isinstance(stored_exp, Mapping) and stored_exp else None
        elif not bool(user.get("auto_inferred", False)):
            exp_src = user

    persona_sel = ""
    dev_stages_sel: list[str] = []
    seeking_sel: list[str] = []
    offering_sel: list[str] = []
    modalities_sel: list[str] = []
    tas_sel: list[str] = []

    if exp_src:
        raw_p = canonicalize_persona(exp_src.get("persona"))
        if raw_p in PERSONAS:
            persona_sel = raw_p
        dev_stages_sel = canonicalize_dev_stages(_parse_interests_field(exp_src.get("dev_stages")))
        dir_intents = exp_src.get("directional_intents")
        if isinstance(dir_intents, Mapping):
            raw_seeking = _parse_interests_field(dir_intents.get("seeking"))
            raw_offering = _parse_interests_field(dir_intents.get("offering"))
        else:
            raw_seeking = _parse_interests_field(exp_src.get("seeking_intents"))
            raw_offering = _parse_interests_field(exp_src.get("offering_intents"))
        seeking_sel, offering_sel = canonicalize_intents(raw_seeking, raw_offering, persona=persona_sel)
        modalities_sel, tas_sel = partition_modalities_and_tas(
            _parse_interests_field(exp_src.get("modalities")),
            _parse_interests_field(exp_src.get("therapeutic_areas")),
        )

    if persona_sel:
        pct += 5
    if dev_stages_sel:
        pct += 5

    # Explicit user interests & structured preference chips (35% total weight)
    if interests:
        pct += 10
    if seeking_sel:
        pct += 5
    if offering_sel:
        pct += 5
    if modalities_sel:
        pct += 8
    if tas_sel:
        pct += 7

    # Hard guardrails: without interests filled, completion MUST stay strictly below 100%
    if not (interests or modalities_sel or tas_sel or seeking_sel or offering_sel):
        pct = min(pct, 65)
    elif not interests:
        pct = min(pct, 90)
    elif not (modalities_sel or tas_sel):
        pct = min(pct, 85)
    elif not (seeking_sel or offering_sel):
        pct = min(pct, 90)

    return max(35, min(100, pct))


def infer_profile_from_metadata(
    user: Mapping[str, Any],
    *,
    semantic_vector: Sequence[float] | tuple[bytes, float] | None = None,
    model_dir: str | Path | None = None,
    prototypes_path: str | Path | None = None,
    allow_semantic_fallback: bool = True,
) -> dict[str, Any]:
    """Zero-Input Cold-Start Auto-Inference from registration metadata.

    Infers persona, directional_intents (seeking/offering), dev_stages,
    modalities, therapeutic_areas, and Endowed Progress (>=35%) even when the
    user skips onboarding completely. When keyword rules return empty/default
    fallback values and a semantic vector is available (stored ONNX vector or
    `embed_text_128d`), falls back cleanly to Zero-Shot Semantic Prototype
    Classification via `taxonomy_chips_128d.bin`.
    """
    company = str(user.get("company") or user.get("organization") or "").strip()
    position = str(user.get("position") or user.get("positionStatus") or "").strip()
    role = str(user.get("role") or "").strip()
    category = str(user.get("category") or "").strip()
    bio = str(user.get("bio") or user.get("about") or "").strip()
    email = str(user.get("recovery_email") or user.get("email") or "").strip()
    interests = _parse_interests_field(user.get("interests"))
    audience_hint = str(user.get("audienceType") or "").strip().lower()

    clean_bio = prepare_text(bio, strip_hobbies=True, remove_pii=True)
    clean_company = prepare_text(company, strip_hobbies=False, remove_pii=True)
    clean_position = prepare_text(position, strip_hobbies=False, remove_pii=True)
    clean_interests = [prepare_text(i, strip_hobbies=True, remove_pii=True) for i in interests]
    clean_interests = [i for i in clean_interests if i]

    meaningful_text = " ".join(filter(None, [clean_company, clean_position, category, " ".join(clean_interests), clean_bio])).strip()
    all_text = " ".join(filter(None, [clean_company, clean_position, category, role, " ".join(clean_interests), clean_bio]))
    low_company = clean_company.casefold()
    low_pos = clean_position.casefold()
    low_cat = category.casefold()
    low_all = all_text.casefold()

    # 1. Infer Persona (ordered priority rules)
    persona = ""
    persona_matched = True
    if audience_hint in ("investor", "vc", "investor_vc"):
        persona = "investor_vc"
    elif audience_hint in ("startup", "biotech_startup"):
        persona = "biotech_startup"
    elif audience_hint in ("pharma", "pharma_bd"):
        persona = "pharma_bd"
    elif audience_hint in ("early_career", "academia", "academia_talent"):
        persona = "academia_talent"
    elif audience_hint in ("cro", "cdmo", "cro_cdmo"):
        persona = "cro_cdmo"

    if not persona:
        # Investor / VC
        if (
            any(k in low_company for k in ("фонд", "венчур", "капитал", "ventures", "capital", "vc", "инвест"))
            or any(k in low_pos for k in ("инвестор", "управляющий партнер", "инвестиционный партнер", "венчурный партнер", "vc", "cvc", "инвестиц"))
        ):
            persona = "investor_vc"
        # Student / Early-Career / Academia
        elif (
            "студент" in low_cat
            or any(k in low_pos for k in ("студент", "магистрант", "аспирант", "phd", "postdoc", "постдок", "стажер", "ученый", "научный сотрудник", "преподаватель", "профессор", "лаборант"))
            or ("научно-образовательн" in low_cat and not any(k in low_pos for k in ("основатель", "сооснователь", "ceo")))
        ):
            persona = "academia_talent"
        # CRO / CDMO / Service Provider
        elif (
            any(k in low_company for k in ("cro", "cdmo", "химрар", "хеликон", "химмед", "диаэм", "биолабмикс", "владисарт", "пущинские", "фармасирвис", "техноинфо", "физлаб", "бмк групп"))
            or any(k in low_pos for k in ("cdmo", "cro", "контрактн", "аналитического оборудования"))
            or (any(k in low_all for k in ("предлагаем контрактн", "контрактное производств", "glp/gmp услуг", "предоставляем cro")) and "ищем инвестора" not in low_all)
        ):
            persona = "cro_cdmo"
        # Pharma BD / Corporate R&D
        elif (
            any(k in low_company for k in ("фарма", "фарм", "pharma", "биокад", "генериум", "астразенека", "р-фарм", "герофарм", "озон фарм", "big pharma"))
            or any(k in low_pos for k in ("bd", "business development", "скаутинг", "лицензир", "in-licensing", "регистрац", "фармаконадзор", "клинических исследован", "руководитель исследований"))
        ):
            persona = "pharma_bd"
        # Biotech Startup / Asset Owner
        elif (
            any(k in low_pos for k in ("основатель", "сооснователь", "founder", "co-founder", "ceo", "cto", "cso", "руководитель стартапа", "руководитель разработки"))
            or any(k in low_company for k in ("терапьютикс", "therapeutics", "биотех", "biotech", "biostart", "bionova", "серопанель", "морфоспектр", "онковариант", "протоформа", "дозомера", "медвоксель"))
            or any(k in low_all for k in ("привлекаем раунд", "посевной раунд", "ищем инвестора", "seed", "стартап", "out-licensing"))
        ):
            persona = "biotech_startup"
        # Academia by institution name fallback (RU + EN universities & research institutes)
        elif any(
            k in low_company
            for k in (
                "институт", "университет", "сириус", "сколтех", "мгу", "ран", "нии", "фгбу",
                "клинический центр", "школа", "university", "institute", "institutet",
                "college", "academy", "medical school", "school of medicine",
            )
        ):
            persona = "academia_talent"
        else:
            email_hint = _email_domain_persona_hint(email)
            if email_hint:
                persona = email_hint
            else:
                persona = "biotech_startup"
                persona_matched = False

    # 2. Infer Directional Intents (Seeking <-> Offering)
    seeking: list[str] = []
    offering: list[str] = []

    def add_unique(lst: list[str], item: str) -> None:
        if item and item not in lst:
            lst.append(item)

    # Explicit signal detection from bio/interests/position
    if any(k in low_all for k in ("ищу работ", "первую индустриальную работу", "ищу практик", "ищу стажировк", "хочу на практик", "ищу наставник", "нужен наставник", "постдок", "postdoc", "job", "mentorship", "менторств")):
        if persona == "academia_talent" or any(k in low_all for k in ("ищу работ", "ищу стажировк", "ищу практик", "ищу наставник", "нужен наставник", "хочу на практик", "поиск стажировк", "поиск работ")):
            add_unique(seeking, "job_mentorship")
            add_unique(offering, "job_mentorship")

    if any(k in low_all for k in ("подбор джуниор", "нужен младший", "ищем младш", "ищем аналитика", "стажировк", "предлагаю практик", "найм", "hiring", "ищу в команду")) and persona != "academia_talent":
        add_unique(offering, "hiring")
        add_unique(seeking, "hiring")
    if any(k in low_all for k in ("соруководител", "наставничеств", "курировать работу", "готов обсуждать аспирант", "готова обсуждать аспирант")) and not any(k in low_all for k in ("ищу наставник", "нужен наставник", "наставник для магистерской")):
        add_unique(offering, "mentorship_offer")
        add_unique(seeking, "mentorship_offer")

    if any(k in low_all for k in ("привлекаем", "посевной раунд", "посевное финансирование", "ищем инвестора", "поиск инвестора", "венчурный раунд", "открыли раунд", "собираем seed", "ищем средства", "фандрайзинг", "fundraising", "seed-раунд")):
        add_unique(seeking, "fundraising")
        add_unique(offering, "out_licensing")
    if any(k in low_all for k in ("инвестирую", "рассматриваю посевн", "ищу проекты на стадии", "deal flow", "венчурные инвестиц", "фонд рассматривает", "посевные команды", "инвестиции в по", "инвестиции в диагностич")):
        add_unique(seeking, "deal_flow")
        add_unique(offering, "deal_flow")

    if any(k in low_all for k in ("in-licensing", "ин-лиценз", "скаутинг", "покупка актива", "ищу актив", "clinical asset")):
        add_unique(seeking, "in_licensing")
        add_unique(offering, "in_licensing")
    if any(k in low_all for k in ("out-licensing", "лицензирование актива", "сделки с фармой", "партнерство с фарм", "разрабатываем противоопухол", "разрабатываем платформ", "запускаю платформ")):
        add_unique(seeking, "out_licensing")
        add_unique(offering, "out_licensing")

    if any(k in low_all for k in ("ищу разработчика для пилот", "ищу поставщика для пилот", "пилотной проверк", "для совместного пилота")):
        add_unique(seeking, "pilot_partner")
        add_unique(offering, "pilot_partner")
    if any(k in low_all for k in ("найти партнера для пилот", "ищем площадку для пилот", "пилотную лаборатор", "новые пилоты")):
        add_unique(seeking, "pilot_deployment")
        add_unique(offering, "pilot_deployment")

    if any(k in low_all for k in ("ищем cro", "ищем cdmo", "нужен подрядчик", "аутсорс доклиник", "outsource", "планируем доклинику")):
        add_unique(seeking, "outsource_cro_cdmo")
    if any(k in low_all for k in ("предлагаем оценку", "контрактные исследован", "контрактное производств", "glp/gmp", "cdmo услуг", "cro услуг")):
        add_unique(offering, "contract_services")

    kw_intents_matched = bool(seeking or offering)

    # 3. Keyword Extraction for Stages, Modalities, TAs & Concepts
    dev_stages = extract_dev_stages(all_text)
    modalities = extract_modalities(all_text, limit=5)
    therapeutic_areas = extract_therapeutic_areas(all_text, limit=5)
    concepts = extract_concepts(all_text)

    # 4. Zero-Shot Semantic Prototype Fallback (`taxonomy_chips_128d.bin`)
    # Triggered cleanly whenever keyword extraction returned empty/default fallback
    # values and a semantic vector is available (stored ONNX vector or `embed_text_128d`).
    provided_vec = semantic_vector
    if provided_vec is None:
        provided_vec = user.get("semantic_vector") or user.get("onnx_vector")

    needs_semantic = (
        not modalities
        or not therapeutic_areas
        or not kw_intents_matched
        or not persona_matched
    )
    semantic_chips: list[str] = []
    semantic_goals: list[str] = []
    semantic_fallback_used = False

    if allow_semantic_fallback and needs_semantic and (
        provided_vec is not None or (len(meaningful_text) >= 6 and re.search(r"[A-Za-zА-Яа-яЁё]{2,}", meaningful_text))
    ):
        sem_vec = provided_vec
        if sem_vec is None:
            sem_vec = embed_text_128d(meaningful_text, prefix="passage", model_dir=model_dir)
        if sem_vec is not None:
            sem_res = infer_semantic_chips_from_vector(
                sem_vec,
                top_k=4,
                min_cos=0.22,
                prototypes_path=prototypes_path,
                persona=persona if persona_matched else "",
            )
            if sem_res["source"] != "none":
                semantic_chips = list(sem_res["chip_ids"])
                semantic_goals = list(sem_res["goal_ids"])

                if not persona_matched and sem_res["persona_hint"]:
                    persona = sem_res["persona_hint"]
                    semantic_fallback_used = True

                if not modalities and sem_res["modalities"]:
                    modalities = list(sem_res["modalities"])[:5]
                    semantic_fallback_used = True

                if not therapeutic_areas and sem_res["therapeutic_areas"]:
                    therapeutic_areas = list(sem_res["therapeutic_areas"])[:5]
                    semantic_fallback_used = True

                if not dev_stages and sem_res["dev_stages"]:
                    dev_stages = list(sem_res["dev_stages"])
                    semantic_fallback_used = True

                if not kw_intents_matched and sem_res["intent_groups"]:
                    specific_groups = [g for g in sem_res["intent_groups"] if g != "networking"]
                    if specific_groups:
                        sem_seek, sem_off = _map_intent_groups_for_persona(specific_groups, persona)
                        if sem_seek:
                            seeking = sem_seek
                            semantic_fallback_used = True
                        if sem_off:
                            offering = sem_off
                            semantic_fallback_used = True

    # 5. Apply persona defaults for any axes still empty after keyword + semantic extraction
    if not seeking:
        if persona == "pharma_bd":
            seeking = ["in_licensing", "pilot_partner", "co_development"]
        elif persona == "biotech_startup":
            seeking = ["out_licensing", "fundraising"]
        elif persona == "investor_vc":
            seeking = ["deal_flow"]
        elif persona == "academia_talent":
            if any(k in low_all for k in ("студент", "магистрант", "аспирант", "phd", "postdoc", "стажер")):
                seeking = ["job_mentorship"]
            else:
                seeking = ["rd_collaboration", "ip_licensing"]
        elif persona == "cro_cdmo":
            seeking = ["contract_services"]

    if not offering:
        if persona == "pharma_bd":
            offering = ["in_licensing", "pilot_partner", "co_development"]
        elif persona == "biotech_startup":
            offering = ["out_licensing", "pilot_deployment"]
        elif persona == "investor_vc":
            offering = ["deal_flow"]
        elif persona == "academia_talent":
            if "job_mentorship" in seeking:
                offering = ["job_mentorship"]
            else:
                offering = ["rd_collaboration", "ip_licensing", "mentorship_offer"]
        elif persona == "cro_cdmo":
            offering = ["contract_services"]

    if not dev_stages:
        if persona == "academia_talent":
            dev_stages = ["discovery"]
        elif persona == "biotech_startup":
            dev_stages = ["preclinical_ind"]
        elif persona == "investor_vc":
            dev_stages = ["preclinical_ind", "phase_1_2"]
        elif persona == "pharma_bd":
            dev_stages = ["phase_1_2", "phase_3_gmp"]
        elif persona == "cro_cdmo":
            dev_stages = ["preclinical_ind", "phase_1_2", "phase_3_gmp"]

    if not modalities:
        if persona == "cro_cdmo":
            modalities = ["gmp_cdmo_analytical"]
        elif persona == "investor_vc":
            modalities = ["biologics_mab_adc", "diagnostics_ai_bio"]
        elif persona == "pharma_bd":
            modalities = ["biologics_mab_adc", "small_molecules"]
    if not therapeutic_areas and modalities:
        therapeutic_areas = ["platform_agnostic"]

    progress = compute_endowed_progress(user)

    return {
        "persona": persona,
        "seeking_intents": seeking,
        "offering_intents": offering,
        "directional_intents": {
            "seeking": list(seeking),
            "offering": list(offering),
        },
        "dev_stages": dev_stages,
        "modalities": modalities[:5],
        "therapeutic_areas": therapeutic_areas[:5],
        "concepts": concepts,
        "semantic_chips": semantic_chips,
        "semantic_goals": semantic_goals,
        "semantic_fallback_used": semantic_fallback_used,
        "email_domain_hint": _email_domain_persona_hint(email),
        "endowed_progress_pct": progress,
        "auto_inferred": True,
        "confidence": 0.65 if semantic_fallback_used else 0.55,
    }


def resolve_profile(
    user: Mapping[str, Any],
    explicit_profile: Mapping[str, Any] | None = None,
    *,
    semantic_vector: Sequence[float] | tuple[bytes, float] | None = None,
    model_dir: str | Path | None = None,
    prototypes_path: str | Path | None = None,
) -> dict[str, Any]:
    """Merge raw user dict with explicit recsys profile + cold-start auto-inference."""
    if isinstance(explicit_profile, Mapping) and explicit_profile.get("_resolved") is True:
        return dict(explicit_profile)
    exp = dict(explicit_profile or {})

    # Also allow inline explicit fields directly on `user` (for unit tests)
    for field in (
        "persona", "seeking_intents", "offering_intents", "directional_intents",
        "dev_stages", "modalities", "therapeutic_areas", "skip_onboarding",
        "scrutable_excludes",
    ):
        if field not in exp and field in user and user[field] is not None:
            exp[field] = user[field]

    # Parse JSON strings safely if loaded directly from SQLite row
    def _as_list(val: Any) -> list[str]:
        return _parse_interests_field(val)

    dir_intents = exp.get("directional_intents")
    if isinstance(dir_intents, Mapping):
        raw_exp_seeking = _as_list(dir_intents.get("seeking"))
        raw_exp_offering = _as_list(dir_intents.get("offering"))
    else:
        raw_exp_seeking = _as_list(exp.get("seeking_intents"))
        raw_exp_offering = _as_list(exp.get("offering_intents"))

    exp_persona = canonicalize_persona(exp.get("persona"))
    exp_stages = canonicalize_dev_stages(_as_list(exp.get("dev_stages")), limit=4)
    exp_mods, exp_tas = partition_modalities_and_tas(
        _as_list(exp.get("modalities")),
        _as_list(exp.get("therapeutic_areas")),
        mod_limit=5,
        ta_limit=5,
    )

    eff_sem_vec = semantic_vector
    if eff_sem_vec is None:
        eff_sem_vec = exp.get("semantic_vector") or exp.get("onnx_vector")

    exp_seeking, exp_offering = canonicalize_intents(
        raw_exp_seeking, raw_exp_offering, persona=exp_persona, limit=10,
    )

    fully_explicit = bool(
        exp_persona in PERSONAS
        and (exp_seeking or exp_offering)
        and exp_stages
        and exp_mods
        and exp_tas
    )
    inferred = infer_profile_from_metadata(
        user,
        semantic_vector=eff_sem_vec,
        model_dir=model_dir,
        prototypes_path=prototypes_path,
        allow_semantic_fallback=(not fully_explicit or eff_sem_vec is not None),
    )

    persona = exp_persona if exp_persona in PERSONAS else inferred["persona"]
    # Re-canonicalize intents with resolved persona so persona-sensitive aliases
    # (e.g. "mentorship" for academia_talent vs pharma_bd) always map accurately.
    if raw_exp_seeking or raw_exp_offering:
        exp_seeking, exp_offering = canonicalize_intents(
            raw_exp_seeking, raw_exp_offering, persona=persona, limit=10,
        )
    seeking = exp_seeking or inferred["seeking_intents"]
    offering = exp_offering or inferred["offering_intents"]
    dev_stages = exp_stages or inferred["dev_stages"]
    modalities = exp_mods or inferred["modalities"]
    therapeutic_areas = exp_tas or inferred["therapeutic_areas"]
    scrutable_excludes = set(canonicalize_scrutable_excludes(_as_list(exp.get("scrutable_excludes")), persona=persona))

    # Apply 1-tap scrutability removals cleanly
    if scrutable_excludes:
        modalities = [m for m in modalities if m not in scrutable_excludes]
        therapeutic_areas = [t for t in therapeutic_areas if t not in scrutable_excludes]
        dev_stages = [s for s in dev_stages if s not in scrutable_excludes]
        seeking = [i for i in seeking if i not in scrutable_excludes] or seeking

    has_explicit = bool(
        exp.get("persona") or exp_seeking or exp_offering
        or exp.get("dev_stages") or exp.get("modalities") or exp.get("therapeutic_areas")
    )
    skip_onboarding = bool(exp.get("skip_onboarding", False))
    endowed_pct = compute_endowed_progress(user, exp if has_explicit else None)

    return {
        "id": str(user.get("id") or ""),
        "name": str(user.get("name") or user.get("fullName") or ""),
        "company": str(user.get("company") or user.get("organization") or ""),
        "position": str(user.get("position") or user.get("positionStatus") or ""),
        "bio": str(user.get("bio") or user.get("about") or ""),
        "category": str(user.get("category") or ""),
        "interests": _parse_interests_field(user.get("interests")),
        "persona": persona,
        "seeking_intents": seeking,
        "offering_intents": offering,
        "directional_intents": {"seeking": list(seeking), "offering": list(offering)},
        "dev_stages": dev_stages,
        "modalities": modalities[:5],
        "therapeutic_areas": therapeutic_areas[:5],
        "concepts": inferred["concepts"],
        "semantic_chips": inferred.get("semantic_chips", []),
        "semantic_goals": inferred.get("semantic_goals", []),
        "semantic_fallback_used": bool(inferred.get("semantic_fallback_used", False)),
        "skip_onboarding": skip_onboarding,
        "scrutable_excludes": sorted(scrutable_excludes),
        "auto_inferred": not has_explicit,
        "endowed_progress_pct": endowed_pct,
        "inferred_defaults": inferred,
        "_explicit_fields": dict(exp) if has_explicit else {},
        "_resolved": True,
    }


def build_canonical_texts(resolved: Mapping[str, Any]) -> tuple[str, str]:
    """Build Zero-PII canonical asymmetric (seeking_text, offering_text) strings."""
    persona = resolved.get("persona", "")
    seeking = " ".join(resolved.get("seeking_intents", []))
    offering = " ".join(resolved.get("offering_intents", []))
    stages = " ".join(resolved.get("dev_stages", []))
    mods = " ".join(resolved.get("modalities", []))
    tas = " ".join(resolved.get("therapeutic_areas", []))
    pos = prepare_text(str(resolved.get("position") or ""), strip_hobbies=True, remove_pii=True)
    bio = prepare_text(str(resolved.get("bio") or ""), strip_hobbies=True, remove_pii=True)
    interests = " ".join(
        prepare_text(i, strip_hobbies=True, remove_pii=True)
        for i in resolved.get("interests", [])
    )
    shared = f"{stages} {mods} {tas} {pos} {interests} {bio}".strip()
    seek_text = f"query: persona:{persona} seeking:{seeking} {shared}".strip()
    offer_text = f"passage: persona:{persona} offering:{offering} {shared}".strip()
    return seek_text, offer_text


# ---------------------------------------------------------------------------
# 3-Axis Biotech Matching Matrix + Two-Sided Reciprocal Scoring + Veto
# ---------------------------------------------------------------------------

# Complementary Directional Intent Compatibility Table: (seeking_u, offering_v) -> weight
DIRECTIONAL_COMPAT: dict[tuple[str, str], float] = {
    # Licensing / Pharma <-> Biotech
    ("in_licensing", "out_licensing"): 1.00,
    ("out_licensing", "in_licensing"): 1.00,
    ("in_licensing", "ip_licensing"): 0.88,
    ("ip_licensing", "in_licensing"): 0.88,
    ("in_licensing", "pilot_deployment"): 0.78,
    ("pilot_deployment", "in_licensing"): 0.78,
    # Venture Capital <-> Startup Fundraising
    ("deal_flow", "fundraising"): 1.00,
    ("fundraising", "deal_flow"): 1.00,
    ("deal_flow", "out_licensing"): 0.92,
    ("out_licensing", "deal_flow"): 0.85,
    ("deal_flow", "pilot_deployment"): 0.82,
    ("deal_flow", "ip_licensing"): 0.72,
    ("ip_licensing", "deal_flow"): 0.72,
    # Pilots & Co-development
    ("pilot_partner", "pilot_deployment"): 1.00,
    ("pilot_deployment", "pilot_partner"): 1.00,
    ("pilot_partner", "out_licensing"): 0.85,
    ("out_licensing", "pilot_partner"): 0.85,
    ("co_development", "out_licensing"): 0.90,
    ("out_licensing", "co_development"): 0.90,
    ("co_development", "co_development"): 0.78,
    ("co_development", "ip_licensing"): 0.82,
    ("ip_licensing", "co_development"): 0.82,
    ("co_development", "rd_collaboration"): 0.78,
    ("rd_collaboration", "co_development"): 0.78,
    # CRO / CDMO Services
    ("outsource_cro_cdmo", "contract_services"): 0.96,
    ("contract_services", "outsource_cro_cdmo"): 0.96,
    ("contract_services", "out_licensing"): 0.68,
    ("out_licensing", "contract_services"): 0.62,
    ("contract_services", "pilot_partner"): 0.70,
    ("pilot_partner", "contract_services"): 0.72,
    # Talent / Hiring / Mentorship
    ("job_mentorship", "hiring"): 0.96,
    ("hiring", "job_mentorship"): 0.96,
    ("job_mentorship", "mentorship_offer"): 0.95,
    ("mentorship_offer", "job_mentorship"): 0.95,
    # Research Collaboration / Grants
    ("sponsored_research", "ip_licensing"): 0.90,
    ("ip_licensing", "sponsored_research"): 0.90,
    ("sponsored_research", "rd_collaboration"): 0.88,
    ("rd_collaboration", "sponsored_research"): 0.88,
    ("rd_collaboration", "rd_collaboration"): 0.72,
    ("rd_collaboration", "pilot_partner"): 0.70,
    ("pilot_partner", "rd_collaboration"): 0.70,
}

# Persona pair structural prior (used with directional intents + homophily penalties)
PERSONA_PAIR_PRIOR: dict[tuple[str, str], float] = {
    ("biotech_startup", "pharma_bd"): 0.98,
    ("pharma_bd", "biotech_startup"): 0.98,
    ("biotech_startup", "investor_vc"): 1.00,
    ("investor_vc", "biotech_startup"): 1.00,
    ("biotech_startup", "cro_cdmo"): 0.82,
    ("cro_cdmo", "biotech_startup"): 0.82,
    ("pharma_bd", "cro_cdmo"): 0.86,
    ("cro_cdmo", "pharma_bd"): 0.86,
    ("pharma_bd", "investor_vc"): 0.45,
    ("investor_vc", "pharma_bd"): 0.45,
    ("academia_talent", "pharma_bd"): 0.82,
    ("pharma_bd", "academia_talent"): 0.82,
    ("academia_talent", "biotech_startup"): 0.72,
    ("biotech_startup", "academia_talent"): 0.72,
    ("academia_talent", "cro_cdmo"): 0.70,
    ("cro_cdmo", "academia_talent"): 0.70,
    ("academia_talent", "investor_vc"): 0.38,
    ("investor_vc", "academia_talent"): 0.38,
    # Same-persona homophily penalties
    ("biotech_startup", "biotech_startup"): 0.18,
    ("cro_cdmo", "cro_cdmo"): 0.12,
    ("investor_vc", "investor_vc"): 0.22,
    ("pharma_bd", "pharma_bd"): 0.28,
    ("academia_talent", "academia_talent"): 0.48,
}


def _is_pure_job_mentorship(prof: Mapping[str, Any]) -> bool:
    seeking = set(prof.get("seeking_intents") or [])
    return bool(seeking) and seeking.issubset({"job_mentorship"})


def _has_commercial_deal_seeking(prof: Mapping[str, Any], target_intents: set[str]) -> bool:
    seeking = set(prof.get("seeking_intents") or [])
    return bool(seeking & target_intents)


def compute_axis1_directional(prof_a: Mapping[str, Any], prof_b: Mapping[str, Any]) -> tuple[float, float, str]:
    """Axis 1: Persona x Directional Supply<->Demand Hard Gate.

    Returns (score_a_to_b, score_b_to_a, reason_code).
    Kills the Similarity Trap:
      - academia_talent seeking job_mentorship vs pharma_bd seeking in_licensing
        (without hiring/mentorship_offer) -> (0.0, 0.0, "axis1_hard_gate")
      - academia_talent seeking job_mentorship vs investor_vc seeking deal_flow
        -> (0.0, 0.0, "axis1_hard_gate")
      - biotech_startup vs biotech_startup (same seeking) -> strong homophily penalty
      - cro_cdmo vs cro_cdmo -> strong homophily penalty
    """
    pa = str(prof_a.get("persona") or "")
    pb = str(prof_b.get("persona") or "")
    seek_a = set(prof_a.get("seeking_intents") or [])
    offer_a = set(prof_a.get("offering_intents") or [])
    seek_b = set(prof_b.get("seeking_intents") or [])
    offer_b = set(prof_b.get("offering_intents") or [])

    # Hard Gate 1: academia_talent seeking job_mentorship vs pharma_bd (in_licensing) or investor_vc (deal_flow)
    for talent_p, other_p, talent_seek, other_seek, other_offer in (
        (pa, pb, seek_a, seek_b, offer_b),
        (pb, pa, seek_b, seek_a, offer_a),
    ):
        if talent_p == "academia_talent" and "job_mentorship" in talent_seek:
            has_talent_commercial = bool(talent_seek & {"out_licensing", "fundraising", "pilot_deployment", "ip_licensing"})
            if other_p == "investor_vc" and "deal_flow" in other_seek and not (other_offer & {"hiring", "mentorship_offer"}):
                if not has_talent_commercial:
                    return 0.0, 0.0, "axis1_hard_gate"
            if other_p == "pharma_bd" and "in_licensing" in other_seek and not (other_offer & {"hiring", "mentorship_offer"}):
                if not has_talent_commercial:
                    return 0.0, 0.0, "axis1_hard_gate"

    # Hard Gate 2: pure job_mentorship vs pure job_mentorship (two students seeking mentorship)
    if pa == "academia_talent" and pb == "academia_talent":
        if _is_pure_job_mentorship(prof_a) and _is_pure_job_mentorship(prof_b):
            return 0.10, 0.10, "homophily_penalty"

    # Strong Homophily Penalties for same-side competition
    if pa == "cro_cdmo" and pb == "cro_cdmo":
        return 0.10, 0.10, "homophily_penalty"

    if pa == "biotech_startup" and pb == "biotech_startup":
        # Same seeking (e.g., both fundraising or both out_licensing) -> strong penalty
        same_competitive = bool((seek_a & seek_b) & {"fundraising", "out_licensing", "pilot_deployment"})
        if same_competitive and not ("co_development" in seek_a and "co_development" in seek_b):
            return 0.15, 0.15, "homophily_penalty"

    if pa == "investor_vc" and pb == "investor_vc":
        return 0.20, 0.20, "homophily_penalty"

    if pa == "pharma_bd" and pb == "pharma_bd":
        same_pharma = bool((seek_a & seek_b) & {"in_licensing", "hiring", "pilot_partner", "mentorship_offer"})
        if same_pharma and not ("co_development" in seek_a and "co_development" in seek_b):
            return 0.18, 0.18, "homophily_penalty"

    # Directional Supply <-> Demand scoring
    # Mirror symmetric deal-side roles so explicit single-field profiles still match cleanly,
    # without ever auto-adding hiring or mentorship_offer (preserving Hard Gate 1).
    _DEAL_MIRROR = {
        "fundraising", "deal_flow", "in_licensing", "out_licensing",
        "pilot_partner", "pilot_deployment", "outsource_cro_cdmo",
        "contract_services", "co_development", "rd_collaboration",
        "ip_licensing", "sponsored_research", "job_mentorship",
    }
    eff_offer_a = set(offer_a) | (seek_a & _DEAL_MIRROR)
    eff_offer_b = set(offer_b) | (seek_b & _DEAL_MIRROR)

    def best_dir(s_set: set[str], o_set: set[str]) -> tuple[float, tuple[str, str] | None]:
        best = 0.0
        pair: tuple[str, str] | None = None
        for s in s_set:
            for o in o_set:
                w = DIRECTIONAL_COMPAT.get((s, o), 0.0)
                if w > best:
                    best = w
                    pair = (s, o)
        return best, pair

    raw_ab, pair_ab = best_dir(seek_a, eff_offer_b)
    raw_ba, pair_ba = best_dir(seek_b, eff_offer_a)

    prior_ab = PERSONA_PAIR_PRIOR.get((pa, pb), 0.35)
    prior_ba = PERSONA_PAIR_PRIOR.get((pb, pa), 0.35)

    # If neither side has any directional match, check if hard-incompatible
    if raw_ab == 0.0 and raw_ba == 0.0:
        if pa == pb:
            return 0.15, 0.15, "homophily_penalty"
        return round(0.18 * prior_ab, 4), round(0.18 * prior_ba, 4), "weak_intent_overlap"

    score_ab = 0.72 * raw_ab + 0.28 * prior_ab if raw_ab > 0 else 0.22 * prior_ab
    score_ba = 0.72 * raw_ba + 0.28 * prior_ba if raw_ba > 0 else 0.22 * prior_ba

    # Determine canonical reason code
    best_pair = pair_ab or pair_ba
    reason_code = "complementary_match"
    if best_pair:
        s, o = best_pair
        if "deal_flow" in (s, o) or "fundraising" in (s, o):
            reason_code = "investment_fit"
        elif "in_licensing" in (s, o) or "out_licensing" in (s, o):
            reason_code = "licensing_fit"
        elif "pilot_partner" in (s, o) or "pilot_deployment" in (s, o):
            reason_code = "pilot_fit"
        elif "contract_services" in (s, o) or "outsource_cro_cdmo" in (s, o):
            reason_code = "service_fit"
        elif "hiring" in (s, o):
            reason_code = "hiring_fit"
        elif "mentorship_offer" in (s, o):
            reason_code = "mentorship_fit"
        elif "rd_collaboration" in (s, o) or "sponsored_research" in (s, o) or "ip_licensing" in (s, o):
            reason_code = "rd_collab_fit"

    return min(1.0, score_ab), min(1.0, score_ba), reason_code


def compute_axis2_stage(stages_a: Sequence[str], stages_b: Sequence[str]) -> tuple[float, list[str]]:
    """Axis 2: Development Stage Window Gate.

    Exact overlap = 1.0, adjacent = 0.55, distant = 0.08.
    """
    valid_a = [s for s in stages_a if s in DEV_STAGE_INDEX]
    valid_b = [s for s in stages_b if s in DEV_STAGE_INDEX]
    if not valid_a or not valid_b:
        return 0.55, []
    exact = [s for s in valid_a if s in valid_b]
    if exact:
        return 1.0, exact
    min_dist = min(abs(DEV_STAGE_INDEX[a] - DEV_STAGE_INDEX[b]) for a in valid_a for b in valid_b)
    if min_dist == 1:
        return 0.55, []
    return 0.08, []


def _weighted_jaccard(set_a: set[str], set_b: set[str], weights: Mapping[str, float] | None = None) -> float:
    if not set_a or not set_b:
        return 0.0
    union = set_a | set_b
    inter = set_a & set_b
    if not weights:
        return len(inter) / len(union)
    num = sum(max(0.05, float(weights.get(x, 1.0))) for x in inter)
    den = sum(max(0.05, float(weights.get(x, 1.0))) for x in union)
    return num / den if den > 1e-9 else 0.0


def _sigmoid(x: float) -> float:
    x = max(-30.0, min(30.0, x))
    return 1.0 / (1.0 + math.exp(-x))


def compute_biotech_compatibility(
    user_a: Mapping[str, Any],
    user_b: Mapping[str, Any],
    *,
    profile_a: Mapping[str, Any] | None = None,
    profile_b: Mapping[str, Any] | None = None,
    vectors: Mapping[tuple[str, str], tuple[bytes, float]] | None = None,
    feedback_adj_a: Mapping[str, Any] | None = None,
    shared_sessions_count: int = 0,
    slot_overlap_score: float | None = None,
    allow_same_company: bool = False,
) -> dict[str, Any]:
    """Full 3-Axis Biotech Compatibility + Calibrated Reciprocal Scoring + Hard Veto.

    Computes calibrated p_uv = P(u -> v) and p_vu = P(v -> u), harmonic mutual
    score H = 2*p_uv*p_vu / (p_uv + p_vu + 1e-9), and enforces Hard Veto when
    p_vu < 0.25 or Axis 1 gate == 0.0.
    """
    pa = resolve_profile(
        user_a,
        profile_a,
        semantic_vector=_stored_semantic_vector_for_person(vectors, str(user_a.get("id") or "")),
    )
    pb = resolve_profile(
        user_b,
        profile_b,
        semantic_vector=_stored_semantic_vector_for_person(vectors, str(user_b.get("id") or "")),
    )

    # Same-company check
    comp_a = norm_company(pa["company"])
    comp_b = norm_company(pb["company"])
    same_company = bool(comp_a and comp_b and comp_a == comp_b)
    if same_company and not allow_same_company:
        return {
            "compatible": False,
            "vetoed": True,
            "veto_reason": "same_company",
            "p_uv": 0.0,
            "p_vu": 0.0,
            "harmonic_score": 0.0,
            "mutual_score": 0.0,
            "axis1_score": 0.0,
            "axis1_uv": 0.0,
            "axis1_vu": 0.0,
            "axis2_stage_score": 0.0,
            "axis3_domain_score": 0.0,
            "semantic_uv": 0.0,
            "semantic_vu": 0.0,
            "matched_modalities": [],
            "matched_tas": [],
            "matched_concepts": [],
            "matched_stages": [],
            "reason_code": "same_company",
        }

    # --- Axis 1: Persona x Directional Supply<->Demand Hard Gate ---
    axis1_uv, axis1_vu, reason_code = compute_axis1_directional(pa, pb)
    axis1_combined = (2.0 * axis1_uv * axis1_vu) / (axis1_uv + axis1_vu + 1e-9) if (axis1_uv > 0 and axis1_vu > 0) else 0.0

    # --- Axis 2: Development Stage Window Gate ---
    axis2_stage, matched_stages = compute_axis2_stage(pa["dev_stages"], pb["dev_stages"])
    # For hiring/mentorship matches, stage difference is softened (senior mentor <-> junior mentee)
    is_talent_match = reason_code in ("hiring_fit", "mentorship_fit")
    effective_stage = max(axis2_stage, 0.75) if is_talent_match else axis2_stage

    # --- Axis 3: Modality x Therapeutic Area + Asymmetric Semantic Similarity ---
    mods_a, mods_b = set(pa["modalities"]), set(pb["modalities"])
    tas_a, tas_b = set(pa["therapeutic_areas"]), set(pb["therapeutic_areas"])
    cpts_a, cpts_b = set(pa["concepts"]), set(pb["concepts"])

    matched_modalities = sorted(mods_a & mods_b)
    matched_tas = sorted(tas_a & tas_b)
    matched_concepts = sorted(cpts_a & cpts_b)

    # Apply feedback topic weights / dampening from user A's session feedback
    topic_weights: dict[str, float] = {}
    role_stage_penalty = 0.0
    topic_penalty = 0.0
    cold_dampening = 1.0
    if feedback_adj_a:
        penalties_topic = feedback_adj_a.get("topic_penalties") or {}
        boosts_topic = feedback_adj_a.get("topic_boosts") or {}
        for k, v in penalties_topic.items():
            topic_weights[k] = max(0.1, 1.0 - float(v))
        for k, v in boosts_topic.items():
            topic_weights[k] = min(1.5, topic_weights.get(k, 1.0) + float(v))

        # Direct penalty when target matches downweighted topics (`not_my_topic`)
        target_topics = mods_b | tas_b
        if target_topics and penalties_topic:
            hit_pens = [float(penalties_topic[t]) for t in target_topics if t in penalties_topic]
            if hit_pens:
                topic_penalty = min(0.65, sum(hit_pens) / max(1, len(hit_pens)))

        # Role + Stage penalty (`wrong_role_stage`)
        rs_pens = feedback_adj_a.get("role_stage_penalties") or {}
        target_rs_keys = [(pb["persona"], st) for st in (pb["dev_stages"] or ["any"])]
        rs_hits = [float(rs_pens[k]) for k in target_rs_keys if k in rs_pens]
        if rs_hits:
            role_stage_penalty = min(0.70, max(rs_hits))

        cold_dampening = float(feedback_adj_a.get("cold_start_dampening", 1.0))

    mod_jacc = _weighted_jaccard(mods_a, mods_b, topic_weights)
    ta_jacc = _weighted_jaccard(tas_a, tas_b, topic_weights)
    if ta_jacc == 0.0 and ("platform_agnostic" in tas_a or "platform_agnostic" in tas_b):
        ta_jacc = 0.25 if mod_jacc > 0.0 else 0.05
    cpt_jacc = _weighted_jaccard(cpts_a, cpts_b)

    # Weight fine-grained biotech concepts strongly when both sides declare specific concepts
    if cpts_a and cpts_b:
        vocab_score = 0.34 * mod_jacc + 0.24 * ta_jacc + 0.42 * cpt_jacc
    else:
        vocab_score = 0.56 * mod_jacc + 0.34 * ta_jacc + 0.10 * cpt_jacc
    if not mods_a and not tas_a and not cpts_a:
        vocab_score = 0.30 * cold_dampening

    # Asymmetric semantic similarity cos(seeking_u, offering_v) & cos(seeking_v, offering_u)
    # P0-10: NEVER compute dot_int8 across different model_version vector spaces!
    uid_a, uid_b = pa["id"], pb["id"]
    vec_sa = unpack_vector_entry(vectors.get(("person_seek", uid_a))) if vectors else None
    vec_ob = unpack_vector_entry(vectors.get(("person_offer", uid_b))) if vectors else None
    vec_sb = unpack_vector_entry(vectors.get(("person_seek", uid_b))) if vectors else None
    vec_oa = unpack_vector_entry(vectors.get(("person_offer", uid_a))) if vectors else None

    fallback_a_texts: tuple[str, str] | None = None
    fallback_b_texts: tuple[str, str] | None = None

    if vec_sa is not None and vec_ob is not None and same_vector_space(vec_sa[2], vec_ob[2]):
        raw_uv = dot_int8(vec_sa[0], vec_sa[1], vec_ob[0], vec_ob[1])
    elif vectors and ("person_seek", uid_a) in vectors and ("person_offer", uid_b) in vectors and (vec_sa is None or vec_ob is None):
        # Corrupted/non-finite stored vectors in caller map -> 0.0 safely
        raw_uv = 0.0
    else:
        fallback_a_texts = build_canonical_texts(pa)
        fallback_b_texts = build_canonical_texts(pb)
        va_seek = encode_text_128d(fallback_a_texts[0], prefix="seek", extra_tags=pa["modalities"] + pa["therapeutic_areas"])
        vb_offer = encode_text_128d(fallback_b_texts[1], prefix="offer", extra_tags=pb["modalities"] + pb["therapeutic_areas"])
        raw_uv = cosine_f32(va_seek, vb_offer)

    if vec_sb is not None and vec_oa is not None and same_vector_space(vec_sb[2], vec_oa[2]):
        raw_vu = dot_int8(vec_sb[0], vec_sb[1], vec_oa[0], vec_oa[1])
    elif vectors and ("person_seek", uid_b) in vectors and ("person_offer", uid_a) in vectors and (vec_sb is None or vec_oa is None):
        raw_vu = 0.0
    else:
        if fallback_a_texts is None:
            fallback_a_texts = build_canonical_texts(pa)
        if fallback_b_texts is None:
            fallback_b_texts = build_canonical_texts(pb)
        vb_seek = encode_text_128d(fallback_b_texts[0], prefix="seek", extra_tags=pb["modalities"] + pb["therapeutic_areas"])
        va_offer = encode_text_128d(fallback_a_texts[1], prefix="offer", extra_tags=pa["modalities"] + pa["therapeutic_areas"])
        raw_vu = cosine_f32(vb_seek, va_offer)

    sem_uv = max(0.0, min(1.0, raw_uv)) if math.isfinite(raw_uv) else 0.0
    sem_vu = max(0.0, min(1.0, raw_vu)) if math.isfinite(raw_vu) else 0.0

    domain_uv = min(1.0, 0.62 * vocab_score + 0.38 * sem_uv)
    domain_vu = min(1.0, 0.62 * vocab_score + 0.38 * sem_vu)
    # Apply `not_my_topic` dampening on u->v side
    if topic_penalty > 0.0:
        domain_uv = max(0.0, domain_uv * (1.0 - topic_penalty))

    axis3_combined = 0.5 * (domain_uv + domain_vu)

    # Optional contextual bonuses (shared sessions, slot overlap)
    context_bonus = 0.0
    if shared_sessions_count > 0:
        context_bonus += min(0.08, 0.04 * shared_sessions_count)
    if slot_overlap_score is not None:
        context_bonus += 0.06 * (slot_overlap_score - 0.5)

    # --- Calibrated Platt/Temperature Sigmoid into [0, 1] ---
    def calibrate_prob(axis1_dir: float, stage_val: float, domain_val: float, rs_pen: float) -> float:
        if axis1_dir <= 0.01:
            return 0.0
        # 3-Axis multiplicative gating: Axis 1 (role/intent) x Axis 2 (stage) x Axis 3 (science/domain)
        stage_factor = 0.25 + 0.75 * stage_val
        domain_factor = 0.16 + 0.84 * math.sqrt(max(0.0, min(1.0, domain_val)))
        raw = (0.38 * axis1_dir + 0.22 * stage_val + 0.40 * domain_val + context_bonus) * stage_factor * domain_factor
        if rs_pen > 0.0:
            raw *= max(0.15, 1.0 - rs_pen)
        # Platt / temperature calibration (center=0.34, T=0.13) multiplied by hard-gate envelope
        prob = _sigmoid((raw - 0.34) / 0.13)
        # Envelope ensures homophily (axis1 <= 0.20), distant stage (0.08), or unrelated science cannot inflate
        gate_cap = min(1.0, axis1_dir * 1.15) * (0.35 + 0.65 * stage_val) * (0.28 + 0.72 * math.sqrt(max(0.0, domain_val)))
        return round(max(0.0, min(0.99, prob * gate_cap)), 4)

    p_uv = calibrate_prob(axis1_uv, effective_stage, domain_uv, role_stage_penalty)
    p_vu = calibrate_prob(axis1_vu, effective_stage, domain_vu, 0.0)

    # Hard Veto checks
    if axis1_uv <= 0.01 or axis1_vu <= 0.01:
        return {
            "compatible": False,
            "vetoed": True,
            "veto_reason": "axis1_hard_gate",
            "p_uv": 0.0,
            "p_vu": 0.0,
            "harmonic_score": 0.0,
            "mutual_score": 0.0,
            "axis1_score": 0.0,
            "axis1_uv": round(axis1_uv, 4),
            "axis1_vu": round(axis1_vu, 4),
            "axis2_stage_score": round(axis2_stage, 4),
            "axis3_domain_score": round(axis3_combined, 4),
            "semantic_uv": round(sem_uv, 4),
            "semantic_vu": round(sem_vu, 4),
            "matched_modalities": matched_modalities,
            "matched_tas": matched_tas,
            "matched_concepts": matched_concepts,
            "matched_stages": matched_stages,
            "reason_code": reason_code,
        }

    harmonic = (2.0 * p_uv * p_vu) / (p_uv + p_vu + 1e-9)

    # Hard Veto: reject candidate if receiving side probability p_vu < 0.25
    vetoed = p_vu < 0.25
    veto_reason = "low_reciprocal_interest" if vetoed else ""
    mutual_score = 0.0 if vetoed else round(harmonic, 4)

    return {
        "compatible": not vetoed and mutual_score > 0.0,
        "vetoed": vetoed,
        "veto_reason": veto_reason,
        "p_uv": round(p_uv, 4),
        "p_vu": round(p_vu, 4),
        "harmonic_score": round(harmonic, 4),
        "mutual_score": mutual_score,
        "axis1_score": round(axis1_combined, 4),
        "axis1_uv": round(axis1_uv, 4),
        "axis1_vu": round(axis1_vu, 4),
        "axis2_stage_score": round(axis2_stage, 4),
        "axis3_domain_score": round(axis3_combined, 4),
        "semantic_uv": round(sem_uv, 4),
        "semantic_vu": round(sem_vu, 4),
        "matched_modalities": matched_modalities,
        "matched_tas": matched_tas,
        "matched_concepts": matched_concepts,
        "matched_stages": matched_stages,
        "reason_code": reason_code,
    }


# ---------------------------------------------------------------------------
# Congestion Control (Shadow Pricing lambda_v) & Outgoing Invite Budget
# ---------------------------------------------------------------------------

def apply_congestion_control(
    harmonic_score: float,
    pending_in_v: int,
    *,
    cap_v: int = 6,
    beta: float = 0.65,
) -> dict[str, float]:
    """Shadow Pricing congestion damper: H / (1 + exp(beta * (pending_in_v - cap_v))).

    Overloaded VIPs/VCs (pending_in_v > cap_v) automatically throttle down so
    available long-tail experts surface without public rejections.
    """
    exponent = max(-30.0, min(30.0, float(beta) * (float(pending_in_v) - float(cap_v))))
    dampener = 1.0 / (1.0 + math.exp(exponent))
    adjusted = max(0.0, float(harmonic_score) * dampener)
    shadow_lambda = round(1.0 - dampener, 4)
    return {
        "adjusted_score": round(adjusted, 4),
        "congestion_factor": round(dampener, 4),
        "shadow_price_lambda": shadow_lambda,
        "pending_in_v": int(pending_in_v),
        "cap_v": int(cap_v),
    }


def check_outgoing_budget(
    pending_out_count: int,
    *,
    limit: int = 6,
    min_limit: int = 5,
    max_limit: int = 7,
) -> dict[str, Any]:
    """Enforce 5-7 pending outgoing invite limit (cost-aware signaling)."""
    clamped_limit = max(min_limit, min(max_limit, int(limit)))
    pending = max(0, int(pending_out_count))
    remaining = max(0, clamped_limit - pending)
    allowed = pending < clamped_limit
    return {
        "pending_outgoing": pending,
        "limit": clamped_limit,
        "remaining": remaining,
        "allowed": allowed,
        "message": (
            f"Доступно ещё {remaining} из {clamped_limit} активных приглашений"
            if allowed
            else f"Достигнут лимит {clamped_limit} активных исходящих приглашений — дождитесь ответа или освободите слот"
        ),
    }


# ---------------------------------------------------------------------------
# 4 Diagnostic Hide Reasons & Session Feedback Adaptation
# ---------------------------------------------------------------------------

def compute_feedback_adjustments(
    feedback_rows: Sequence[Mapping[str, Any]],
    profiles_by_id: Mapping[str, Mapping[str, Any]],
    *,
    now_ts: float | None = None,
) -> dict[str, Any]:
    """Derive exact per-user exclusions & weight adjustments from feedback history.

    4 diagnostic hide reasons:
      - already_know     : exclude target forever; ZERO penalty to topics/roles/stages
      - wrong_role_stage : exclude target; penalize (target_persona, target_stage) pair
      - no_time_today    : 24h cooldown without penalizing compatibility/topics/roles
      - not_my_topic     : exclude target; downweight modalities/TAs + accelerate cold-start dampening
    """
    now = float(now_ts if now_ts is not None else time.time())
    permanent_excludes: set[str] = set()
    cooldown_excludes: set[str] = set()
    role_stage_penalties: dict[tuple[str, str], float] = {}
    topic_penalties: dict[str, float] = {}
    topic_boosts: dict[str, float] = {}
    cold_start_dampening = 1.0
    not_my_topic_count = 0

    for row in feedback_rows:
        target_kind = str(row.get("target_kind") or "person").lower()
        if target_kind != "person":
            continue
        target_id = str(row.get("target_id") or "")
        action = str(row.get("action") or "").lower()
        reason = str(row.get("reason") or "").lower()
        created_at = float(row.get("created_at") or now)
        age_sec = max(0.0, now - created_at)
        target_prof = profiles_by_id.get(target_id)

        if action == "hide":
            if reason == "already_know":
                permanent_excludes.add(target_id)
                # Explicitly ZERO penalty to topics, roles, or stages!
            elif reason == "no_time_today":
                if age_sec < 86400.0:
                    cooldown_excludes.add(target_id)
                # Explicitly ZERO penalty to compatibility!
            elif reason == "wrong_role_stage":
                permanent_excludes.add(target_id)
                if target_prof:
                    t_persona = str(target_prof.get("persona") or "")
                    t_stages = list(target_prof.get("dev_stages") or ["any"])
                    for st in t_stages:
                        key = (t_persona, st)
                        role_stage_penalties[key] = min(0.75, role_stage_penalties.get(key, 0.0) + 0.42)
            elif reason == "not_my_topic":
                permanent_excludes.add(target_id)
                not_my_topic_count += 1
                if target_prof:
                    for tag in list(target_prof.get("modalities") or []) + list(target_prof.get("therapeutic_areas") or []):
                        topic_penalties[tag] = min(0.80, topic_penalties.get(tag, 0.0) + 0.45)
            else:
                permanent_excludes.add(target_id)

        elif action in ("save", "like", "meeting_pulse"):
            # Positive implicit/explicit reinforcement
            meta = row.get("meta")
            if isinstance(meta, str):
                try:
                    meta = json.loads(meta)
                except Exception:
                    meta = {}
            is_negative_pulse = isinstance(meta, Mapping) and meta.get("useful") is False
            if not is_negative_pulse and target_prof:
                for tag in list(target_prof.get("modalities") or []) + list(target_prof.get("therapeutic_areas") or []):
                    topic_boosts[tag] = min(0.45, topic_boosts.get(tag, 0.0) + 0.12)
        elif action == "view":
            dwell_ms = int(row.get("dwell_ms") or 0)
            if dwell_ms >= 3500 and target_prof:
                # Quiet internal boost only — NEVER exposed in XAI or icebreakers
                for tag in list(target_prof.get("modalities") or []):
                    topic_boosts[tag] = min(0.30, topic_boosts.get(tag, 0.0) + 0.05)

    if not_my_topic_count > 0:
        # Accelerate cold-start dampening on stated priors
        cold_start_dampening = max(0.35, 1.0 - 0.25 * not_my_topic_count)

    return {
        "permanent_excludes": permanent_excludes,
        "cooldown_excludes": cooldown_excludes,
        "all_excludes": permanent_excludes | cooldown_excludes,
        "role_stage_penalties": role_stage_penalties,
        "topic_penalties": topic_penalties,
        "topic_boosts": topic_boosts,
        "cold_start_dampening": round(cold_start_dampening, 4),
    }


# ---------------------------------------------------------------------------
# Goldilocks XAI + Scrutability + Grounded Warm-Intro Icebreakers
# ---------------------------------------------------------------------------

def _has_creepy_phrase(text: str) -> bool:
    low = (text or "").casefold()
    return any(banned in low for banned in BANNED_CREEPY_PHRASES)


def _sanitize_no_creepy_text(text: str) -> str:
    out = str(text or "")
    for banned in BANNED_CREEPY_PHRASES:
        if banned in out.casefold():
            out = re.sub(re.escape(banned), "", out, flags=re.IGNORECASE)
    return " ".join(out.split())


def _assert_no_creepy_text(text: str) -> str:
    low = text.casefold()
    for banned in BANNED_CREEPY_PHRASES:
        if banned in low:
            raise AssertionError(f"Creepy tracking phrase leaked into user text: {banned!r}")
    return text


def build_xai_explanation(
    prof_u: Mapping[str, Any],
    prof_v: Mapping[str, Any],
    compat: Mapping[str, Any],
    *,
    shared_sessions: Sequence[Mapping[str, Any]] | None = None,
    kind: str = "mutual",
) -> dict[str, Any]:
    """Generate 1-2 Goldilocks verifiable badges + 1-tap scrutable tags (zero creepiness)."""
    badges: list[str] = []
    reason_code = str(compat.get("reason_code") or "")

    # Badge 1: Complementary Supply <-> Demand + Stage
    stage_labels = [DEV_STAGE_LABELS_RU.get(canonicalize_dev_stage(s) or s, s) for s in compat.get("matched_stages") or []]
    stage_suffix = f" ({stage_labels[0]})" if stage_labels else ""
    mod_labels = [
        MODALITY_LABELS_RU.get(canonicalize_modality(m), TA_LABELS_RU.get(canonicalize_therapeutic_area(m), m))
        for m in compat.get("matched_modalities") or []
    ]
    ta_labels = [
        TA_LABELS_RU.get(canonicalize_therapeutic_area(t), MODALITY_LABELS_RU.get(canonicalize_modality(t), t))
        for t in compat.get("matched_tas") or []
        if canonicalize_therapeutic_area(t) != "platform_agnostic"
    ]

    if kind == "explore":
        badges.append("Новый ракурс: смежное направление для расширения круга")
    elif reason_code == "investment_fit":
        badges.append(f"Взаимный интерес по инвестициям: проект ↔ фонд{stage_suffix}")
    elif reason_code == "licensing_fit":
        badges.append(f"Комплементарные цели: разработка ↔ фарм-партнёрство и лицензирование{stage_suffix}")
    elif reason_code == "pilot_fit":
        badges.append(f"Совпадение по пилотному внедрению и R&D{stage_suffix}")
    elif reason_code == "service_fit":
        badges.append(f"Комплементарный запрос: R&D ↔ контрактные исследования и производство{stage_suffix}")
    elif reason_code == "hiring_fit":
        badges.append("Взаимное совпадение: открытый подбор / стажировка ↔ ваш профиль")
    elif reason_code == "mentorship_fit":
        badges.append("Экспертное наставничество по вашему научному направлению")
    else:
        p_label = PERSONA_LABELS_RU.get(str(prof_v.get("persona") or ""), "Биотех-партнёр")
        badges.append(f"Взаимное совпадение целей: {p_label}{stage_suffix}")

    # Badge 2: Shared Domain / Shared Session (strictly 1-2 badges total!)
    safe_sess_title = ""
    if shared_sessions:
        raw_title = str(shared_sessions[0].get("title") or "").strip()
        if raw_title and not _has_creepy_phrase(raw_title):
            safe_sess_title = raw_title
    if safe_sess_title:
        short = safe_sess_title if len(safe_sess_title) <= 68 else safe_sess_title[:65].rstrip() + "…"
        badges.append(f"Общая сессия в программе: «{short}»")
    elif mod_labels or ta_labels:
        parts = (ta_labels[:1] + mod_labels[:1])[:2]
        badges.append("Общий научный фокус: " + " · ".join(parts))

    badges = [_sanitize_no_creepy_text(b) for b in badges[:2]]

    # 1-tap Scrutable Tags (editable / removable by the user)
    scrutable_tags: list[dict[str, Any]] = []
    for m in (compat.get("matched_modalities") or prof_v.get("modalities") or [])[:2]:
        cm = canonicalize_modality(m)
        lbl = MODALITY_LABELS_RU.get(cm, TA_LABELS_RU.get(canonicalize_therapeutic_area(m), m))
        scrutable_tags.append({
            "tag_type": "modality",
            "value": cm,
            "label": _sanitize_no_creepy_text(lbl),
            "removable": True,
        })
    for t in (compat.get("matched_tas") or prof_v.get("therapeutic_areas") or [])[:2]:
        ct = canonicalize_therapeutic_area(t)
        if ct == "platform_agnostic":
            continue
        lbl = TA_LABELS_RU.get(ct, MODALITY_LABELS_RU.get(canonicalize_modality(t), t))
        scrutable_tags.append({
            "tag_type": "therapeutic_area",
            "value": ct,
            "label": _sanitize_no_creepy_text(lbl),
            "removable": True,
        })
    for s in (compat.get("matched_stages") or prof_v.get("dev_stages") or [])[:1]:
        cs = canonicalize_dev_stage(s) or s
        lbl = DEV_STAGE_LABELS_RU.get(cs, s)
        scrutable_tags.append({
            "tag_type": "dev_stage",
            "value": cs,
            "label": _sanitize_no_creepy_text(lbl),
            "removable": True,
        })

    scrutability_tag = _sanitize_no_creepy_text(str(scrutable_tags[0]["label"])) if scrutable_tags else ""

    return {
        "xai_badges": badges,
        "scrutable_tags": scrutable_tags,
        "scrutability_tag": scrutability_tag,
    }


def generate_icebreakers(
    user_a: Mapping[str, Any],
    user_b: Mapping[str, Any],
    *,
    profile_a: Mapping[str, Any] | None = None,
    profile_b: Mapping[str, Any] | None = None,
    shared_sessions: Sequence[Mapping[str, Any]] | None = None,
    compat: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    """Generate 3 grounded editable warm-intro drafts (business, brief, scientific).

    Every draft references only verifiable profile/session facts, includes the
    non-confidential triage frame (pre-CDA), and contains zero creepy tracking text.
    """
    pa = resolve_profile(user_a, profile_a)
    pb = resolve_profile(user_b, profile_b)
    comp = compat or compute_biotech_compatibility(
        user_a, user_b, profile_a=pa, profile_b=pb, allow_same_company=True,
    )

    first_name = (pb["name"].split()[0] if pb["name"].strip() else "коллега")
    if _has_creepy_phrase(first_name):
        first_name = "коллега"
    my_company = pa["company"] or "нашей команде"
    if _has_creepy_phrase(my_company):
        my_company = "нашей команде"
    their_company = pb["company"] or "вашей организации"
    if _has_creepy_phrase(their_company):
        their_company = "вашей организации"

    mod_list = [MODALITY_LABELS_RU.get(m, m) for m in (comp.get("matched_modalities") or pb["modalities"])[:1]]
    ta_list = [TA_LABELS_RU.get(t, t) for t in (comp.get("matched_tas") or pb["therapeutic_areas"])[:1] if t != "platform_agnostic"]
    stage_list = [DEV_STAGE_LABELS_RU.get(s, s) for s in (comp.get("matched_stages") or pb["dev_stages"])[:1]]

    topic_phrase = " / ".join(filter(None, ta_list + mod_list)) or "биофармацевтическим разработкам"
    stage_phrase = f" на стадии {stage_list[0]}" if stage_list else ""
    shared_session_title = ""
    if shared_sessions:
        raw_st = str(shared_sessions[0].get("title") or "").strip()
        if raw_st and not _has_creepy_phrase(raw_st):
            shared_session_title = raw_st

    reason_code = str(comp.get("reason_code") or "")
    shared_facts: list[str] = []
    if mod_list:
        shared_facts.append(f"Модальность: {mod_list[0]}")
    if ta_list:
        shared_facts.append(f"Направление: {ta_list[0]}")
    if stage_list:
        shared_facts.append(f"Стадия: {stage_list[0]}")
    if shared_session_title:
        shared_facts.append(f"Общая сессия: «{shared_session_title}»")
    reason_labels_ru = {
        "investment_fit": "Инвестиции",
        "licensing_fit": "Лицензирование и партнёрство",
        "pilot_fit": "Пилотное внедрение",
        "service_fit": "Контрактные R&D и производство",
        "hiring_fit": "Найм и стажировки",
        "mentorship_fit": "Наставничество",
    }
    if reason_code in reason_labels_ru:
        shared_facts.append(f"Взаимный формат: {reason_labels_ru[reason_code]}")

    session_hook = (
        f" после сессии «{shared_session_title[:50]}»"
        if shared_session_title
        else " в зоне партнёринга"
    )

    if reason_code == "investment_fit":
        business = (
            f"Добрый день, {first_name}! В {my_company} мы фокусируемся на {topic_phrase}{stage_phrase}. "
            f"Будем рады короткому 15-минутному ознакомительному разговору без раскрытия конфиденциальных данных{session_hook}, чтобы сверить взаимный интерес с {their_company}."
        )
        brief = (
            f"Здравствуйте, {first_name}! У нас совпадает фокус по {topic_phrase}{stage_phrase}. "
            f"Есть ли 15 мин для ознакомительного разговора на открытых данных{session_hook}?"
        )
        scientific = (
            f"Добрый день, {first_name}! Работаем над проектом по направлению {topic_phrase}{stage_phrase}. "
            f"Готовы кратко обсудить научное обоснование и этапы валидации на 15-минутной ознакомительной встрече{session_hook}."
        )
    elif reason_code in ("licensing_fit", "pilot_fit"):
        business = (
            f"Добрый день, {first_name}! Вижу совпадение задач {my_company} и {their_company} по {topic_phrase}{stage_phrase}. "
            f"Предлагаю 15-минутную ознакомительную встречу без раскрытия конфиденциальных данных{session_hook} для обсуждения партнёрства или пилота."
        )
        brief = (
            f"Здравствуйте, {first_name}! Совпадаем по {topic_phrase}{stage_phrase}. "
            f"Удобно встретиться на 15 мин для открытого знакомства{session_hook}?"
        )
        scientific = (
            f"Добрый день, {first_name}! В {my_company} развиваем направление {topic_phrase}{stage_phrase}. "
            f"Буду рад(а) обменяться открытыми данными по дизайну исследований на короткой встрече{session_hook}."
        )
    elif reason_code == "service_fit":
        business = (
            f"Добрый день, {first_name}! У нас есть пересечение по {topic_phrase}{stage_phrase} между {my_company} и {their_company}. "
            f"Давайте сверим возможности и сроки на 15-минутной ознакомительной встрече{session_hook}?"
        )
        brief = (
            f"Здравствуйте, {first_name}! Интересует ваша экспертиза по {topic_phrase}. "
            f"Найдётся 15 мин для короткого знакомства на открытых данных{session_hook}?"
        )
        scientific = (
            f"Добрый день, {first_name}! Хотели бы обсудить технические и методические параметры по {topic_phrase}{stage_phrase}. "
            f"Буду признателен(на) за 15-минутный ознакомительный разговор{session_hook}."
        )
    elif reason_code in ("hiring_fit", "mentorship_fit"):
        business = (
            f"Добрый день, {first_name}! Мой фокус — {topic_phrase}. "
            f"Буду рад(а) короткому 15-минутному разговору{session_hook} об открытых задачах и возможностях сотрудничества в {their_company}."
        )
        brief = (
            f"Здравствуйте, {first_name}! Занимаюсь темой {topic_phrase}. "
            f"Можно пообщаться 15 мин{session_hook} о стажировке или наставничестве?"
        )
        scientific = (
            f"Добрый день, {first_name}! Работаю над задачами в области {topic_phrase}. "
            f"Очень интересен опыт {their_company} — буду рад(а) обсудить методические вопросы за 15 мин{session_hook}."
        )
    else:
        business = (
            f"Добрый день, {first_name}! У нас общее направление — {topic_phrase}{stage_phrase}. "
            f"Предлагаю 15-минутную ознакомительную встречу без раскрытия конфиденциальных данных{session_hook}, чтобы обсудить точки пересечения {my_company} и {their_company}."
        )
        brief = (
            f"Здравствуйте, {first_name}! Увидел(а) совпадение по {topic_phrase}. "
            f"Давайте познакомимся на 15 мин{session_hook}?"
        )
        scientific = (
            f"Добрый день, {first_name}! В {my_company} занимаемся направлением {topic_phrase}. "
            f"Буду рад(а) обсудить научные подходы и обменяться опытом за 15 мин{session_hook}."
        )

    drafts = {
        "business": _sanitize_no_creepy_text(business),
        "brief": _sanitize_no_creepy_text(brief),
        "scientific": _sanitize_no_creepy_text(scientific),
    }

    return {
        "target_id": pb["id"],
        "target_name": pb["name"],
        "target_company": pb["company"],
        "non_confidential_frame": True,
        "non_confidential_label": "15 мин · Ознакомительная встреча (без конфиденциальных данных)",
        "shared_facts": [_sanitize_no_creepy_text(f) for f in shared_facts],
        "drafts": drafts,
    }


# ---------------------------------------------------------------------------
# Calibrated Abstention + Greedy MMR People Recommender
# ---------------------------------------------------------------------------

def _candidate_similarity(cand_a: Mapping[str, Any], cand_b: Mapping[str, Any]) -> float:
    """Pairwise similarity between two candidate profiles for MMR diversity."""
    pa = cand_a["resolved"]
    pb = cand_b["resolved"]
    same_persona = 1.0 if pa["persona"] == pb["persona"] else 0.0
    mod_sim = _weighted_jaccard(set(pa["modalities"]), set(pb["modalities"]))
    ta_sim = _weighted_jaccard(set(pa["therapeutic_areas"]), set(pb["therapeutic_areas"]))
    same_comp = 1.0 if (norm_company(pa["company"]) and norm_company(pa["company"]) == norm_company(pb["company"])) else 0.0
    return 0.35 * same_persona + 0.35 * mod_sim + 0.20 * ta_sim + 0.10 * same_comp


def mmr_select(
    scored_candidates: Sequence[dict[str, Any]],
    *,
    limit: int = 3,
    mmr_lambda: float = 0.75,
) -> list[dict[str, Any]]:
    """Greedy Maximal Marginal Relevance ensuring persona & modality diversity."""
    remaining = list(scored_candidates)
    selected: list[dict[str, Any]] = []
    while remaining and len(selected) < limit:
        if not selected:
            best_idx = max(range(len(remaining)), key=lambda i: (remaining[i]["score"], remaining[i]["id"]))
        else:
            def mmr_obj(idx: int) -> tuple[float, float, str]:
                cand = remaining[idx]
                max_sim = max(_candidate_similarity(cand, s) for s in selected)
                val = mmr_lambda * cand["score"] - (1.0 - mmr_lambda) * max_sim
                return (val, cand["score"], cand["id"])
            best_idx = max(range(len(remaining)), key=mmr_obj)
        selected.append(remaining.pop(best_idx))
    return selected


def _stored_semantic_vector_for_person(
    vectors: Mapping[tuple[str, str], Any] | None,
    person_id: str,
) -> tuple[bytes, float] | None:
    """Return a precomputed non-fallback (ONNX/M2V) semantic vector for zero-shot chip classification."""
    if not vectors or not person_id:
        return None
    for etype in ("person_offer", "person_seek"):
        unpacked = unpack_vector_entry(vectors.get((etype, person_id)))
        if unpacked is not None and unpacked[2] != FALLBACK_MODEL_VERSION:
            return (unpacked[0], unpacked[1])
    return None


def recommend_people(
    viewer: Mapping[str, Any],
    candidates: Sequence[Mapping[str, Any]],
    *,
    viewer_profile: Mapping[str, Any] | None = None,
    candidate_profiles: Mapping[str, Mapping[str, Any]] | None = None,
    feedback_rows: Sequence[Mapping[str, Any]] | None = None,
    pending_in_counts: Mapping[str, int] | None = None,
    pending_out_count: int = 0,
    blocked_ids: set[str] | None = None,
    exclude_ids: set[str] | None = None,
    shared_sessions_by_target: Mapping[str, Sequence[Mapping[str, Any]]] | None = None,
    vectors: Mapping[tuple[str, str], Any] | None = None,
    limit: int = 3,
    tau: float = 0.32,
    include_explore: bool = True,
    include_icebreakers: bool = False,
    mmr_lambda: float = 0.75,
    cap_v: int = 6,
    beta: float = 0.65,
    now_ts: float | None = None,
) -> dict[str, Any]:
    """Top-K Mutual Matches with Veto, Congestion Control, Calibrated Abstention & MMR."""
    limit = max(1, min(5, int(limit)))
    viewer_id = str(viewer.get("id") or "")
    resolved_viewer = resolve_profile(
        viewer,
        viewer_profile,
        semantic_vector=_stored_semantic_vector_for_person(vectors, viewer_id),
    )

    cand_profiles_map = candidate_profiles or {}
    resolved_by_id: dict[str, dict[str, Any]] = {}
    for c in candidates:
        cid = str(c.get("id") or "")
        if cid:
            resolved_by_id[cid] = resolve_profile(
                c,
                cand_profiles_map.get(cid),
                semantic_vector=_stored_semantic_vector_for_person(vectors, cid),
            )

    # Build/reuse local 128D INT8 vector map ONCE per call while strictly preserving model_version (P0-10)
    vec_cache: dict[tuple[str, str], tuple[bytes, float, str]] = {}
    for k, v in (vectors or {}).items():
        unpacked = unpack_vector_entry(v)
        if unpacked is not None:
            vec_cache[k] = unpacked

    def _ensure_person_vecs(rp: Mapping[str, Any]) -> None:
        pid = rp["id"]
        if not pid:
            return
        if ("person_seek", pid) in vec_cache and ("person_offer", pid) in vec_cache:
            return
        seek_t, offer_t = build_canonical_texts(rp)
        tags = rp["modalities"] + rp["therapeutic_areas"]
        if ("person_seek", pid) not in vec_cache:
            vb, sc = quantize_int8(encode_text_128d(seek_t, prefix="seek", extra_tags=tags))
            vec_cache[("person_seek", pid)] = (vb, sc, FALLBACK_MODEL_VERSION)
        if ("person_offer", pid) not in vec_cache:
            vb, sc = quantize_int8(encode_text_128d(offer_t, prefix="offer", extra_tags=tags))
            vec_cache[("person_offer", pid)] = (vb, sc, FALLBACK_MODEL_VERSION)

    _ensure_person_vecs(resolved_viewer)

    feedback_adj = compute_feedback_adjustments(
        feedback_rows or [],
        resolved_by_id,
        now_ts=now_ts,
    )
    blocked = set(blocked_ids or set())
    extra_excludes = set(exclude_ids or set())
    all_excluded = blocked | extra_excludes | feedback_adj["all_excludes"] | {viewer_id, "admin", "admin_viewer"}

    strong_pool: list[dict[str, Any]] = []
    explore_pool: list[dict[str, Any]] = []
    rejected_count = 0

    for cand in candidates:
        cid = str(cand.get("id") or "")
        if not cid or cid in all_excluded:
            continue
        if cand.get("active") in (0, False) or cand.get("deleted") in (1, True):
            continue
        if str(cand.get("role") or "").strip().lower() in ("admin", "viewer"):
            continue
        if not str(cand.get("name") or cand.get("fullName") or "").strip():
            continue
        resolved_c = resolved_by_id[cid]
        _ensure_person_vecs(resolved_c)
        shared_sess = list((shared_sessions_by_target or {}).get(cid) or [])

        compat = compute_biotech_compatibility(
            viewer,
            cand,
            profile_a=resolved_viewer,
            profile_b=resolved_c,
            vectors=vec_cache,
            feedback_adj_a=feedback_adj,
            shared_sessions_count=len(shared_sess),
        )
        if compat["vetoed"] or not compat["compatible"]:
            rejected_count += 1
            continue

        pending_v = int((pending_in_counts or {}).get(cid, 0))
        cong = apply_congestion_control(
            compat["harmonic_score"],
            pending_v,
            cap_v=cap_v,
            beta=beta,
        )
        final_score = cong["adjusted_score"]

        entry = {
            "id": cid,
            "raw": cand,
            "resolved": resolved_c,
            "compat": compat,
            "congestion": cong,
            "shared_sessions": shared_sess,
            "score": final_score,
        }

        if final_score >= tau:
            strong_pool.append(entry)
        elif (
            include_explore
            and compat["axis1_score"] >= 0.35
            and compat["p_vu"] >= 0.28
            and final_score >= max(0.18, tau * 0.58)
        ):
            explore_pool.append(entry)
        else:
            rejected_count += 1

    # Greedy MMR over strong matches
    selected_entries = mmr_select(strong_pool, limit=limit, mmr_lambda=mmr_lambda)
    slate_kinds = ["mutual"] * len(selected_entries)

    # Optional 1 explicitly tagged Explore card if strong matches < limit
    if include_explore and len(selected_entries) < limit and explore_pool:
        explore_pool.sort(key=lambda e: (-e["score"], e["id"]))
        best_explore = explore_pool[0]
        selected_entries.append(best_explore)
        slate_kinds.append("explore")

    # Format final cards with Goldilocks XAI (+ optional Grounded Icebreakers when opted in)
    items: list[dict[str, Any]] = []
    for entry, kind in zip(selected_entries, slate_kinds):
        cand = entry["raw"]
        rc = entry["resolved"]
        compat = entry["compat"]
        cong = entry["congestion"]
        shared_sess = entry["shared_sessions"]
        xai = build_xai_explanation(resolved_viewer, rc, compat, shared_sessions=shared_sess, kind=kind)
        ice = (
            generate_icebreakers(
                viewer, cand, profile_a=resolved_viewer, profile_b=rc,
                shared_sessions=shared_sess, compat=compat,
            )
            if include_icebreakers
            else None
        )
        items.append({
            "id": entry["id"],
            "name": rc["name"],
            "company": rc["company"],
            "position": rc["position"],
            "bio": rc["bio"],
            "avatar_url": str(cand.get("avatar_url") or ""),
            "persona": rc["persona"],
            "persona_label": PERSONA_LABELS_RU.get(rc["persona"], rc["persona"]),
            "kind": kind,
            "score": entry["score"],
            "harmonic_score": compat["harmonic_score"],
            "p_uv": compat["p_uv"],
            "p_vu": compat["p_vu"],
            "axis1_score": compat["axis1_score"],
            "axis2_stage_score": compat["axis2_stage_score"],
            "axis3_domain_score": compat["axis3_domain_score"],
            "congestion_factor": cong["congestion_factor"],
            "shadow_price_lambda": cong["shadow_price_lambda"],
            "pending_in_v": cong["pending_in_v"],
            "reason_code": compat["reason_code"],
            "matched_modalities": compat["matched_modalities"],
            "matched_tas": compat["matched_tas"],
            "matched_stages": compat["matched_stages"],
            "xai_badges": xai["xai_badges"],
            "scrutable_tags": xai["scrutable_tags"],
            "scrutability_tag": xai["scrutability_tag"],
            "icebreakers": ice,
            "non_confidential_frame": True,
        })

    strong_count = sum(1 for k in slate_kinds if k == "mutual")
    abstained = strong_count < limit
    abstention_reason = ""
    if len(items) == 0:
        abstention_reason = (
            "Сейчас нет кандидатов, проходящих калиброванный порог взаимной совместимости "
            f"(τ={tau:.2f}). Мы не разбавляем выдачу случайными профилями — уточните стадию, "
            "направления или расширьте свободные слоты."
        )
    elif abstained:
        abstention_reason = (
            f"Показано {strong_count} сильных взаимных совпадений вместо {limit}: "
            "остальные профили не прошли порог взаимной релевантности."
        )

    return {
        "items": items,
        "count": len(items),
        "strong_count": strong_count,
        "limit": limit,
        "tau": tau,
        "abstained": abstained,
        "abstention_reason": abstention_reason,
        "outgoing_budget": check_outgoing_budget(pending_out_count),
        "profile_progress_pct": resolved_viewer["endowed_progress_pct"],
        "auto_inferred": resolved_viewer["auto_inferred"],
        "rejected_count": rejected_count,
    }


# ---------------------------------------------------------------------------
# Spatial-Fatigue & Conflict-Aware Session Recommender
# ---------------------------------------------------------------------------

def resolve_room_zone(room: str | None, kind: str = "", track_id: str = "") -> str:
    clean = (room or "").casefold().replace("ё", "е").replace("«", "").replace("»", "").strip()
    if clean:
        for needle, zone_id in ROOM_ALIASES_TO_ZONE.items():
            if needle in clean:
                return zone_id
    low_kind = (kind or "").lower()
    if low_kind in ("plenary", "closing", "social"):
        return "plenary"
    if low_kind in ("break", "lunch", "coffee"):
        return "cafe"
    if low_kind == "registration":
        return "registration"
    track = (track_id or "").lower()
    return {
        "biotech": "hall-5",
        "delivery": "hall-4",
        "small-molecules": "hall-1",
        "partners": "hall-6",
    }.get(track, "hall-3")


def walking_minutes_between(zone_a: str, zone_b: str) -> float:
    """Estimated walking time in minutes on Sirius University venue map."""
    if not zone_a or not zone_b or zone_a == zone_b:
        return 0.5
    ca = VENUE_ZONE_COORDS.get(zone_a)
    cb = VENUE_ZONE_COORDS.get(zone_b)
    if not ca or not cb:
        return 3.0
    dist = math.hypot(ca[0] - cb[0], ca[1] - cb[1])
    # Map width ~220m, walking speed ~55 m/min -> dist=1.0 ~ 5.5 min + 1 min buffer
    return round(1.0 + dist * 6.5, 1)


def _parse_session_window(sess: Mapping[str, Any]) -> tuple[datetime | None, datetime | None]:
    date_str = str(sess.get("date") or "").strip()
    start_str = str(sess.get("start_time") or "").strip()
    end_str = str(sess.get("end_time") or "").strip()
    if not date_str or not start_str:
        return None, None
    try:
        start_dt = datetime.fromisoformat(f"{date_str}T{start_str}:00+03:00")
        if end_str:
            end_dt = datetime.fromisoformat(f"{date_str}T{end_str}:00+03:00")
        else:
            end_dt = start_dt.replace(hour=min(23, start_dt.hour + 1))
        return start_dt, end_dt
    except Exception:
        return None, None


def _entity_semantic_similarity(
    *,
    viewer_id: str,
    entity_type: str,
    entity_id: str,
    entity_text: str,
    user_fallback_vec: Sequence[float],
    user_fallback_q: tuple[bytes, float],
    vectors: Mapping[tuple[str, str], Any] | None,
    entity_extra_tags: Sequence[str] | None = None,
) -> float:
    """Compute entity semantic similarity strictly within a single vector space (P0-10)."""
    ent_vec = unpack_vector_entry(vectors.get((entity_type, entity_id))) if vectors else None
    if ent_vec is not None:
        ev_b, ev_s, ev_mv = ent_vec
        # First try viewer's stored vector in the EXACT same model_version space
        for viewer_etype in ("person_seek", "person_offer"):
            u_stored = unpack_vector_entry(vectors.get((viewer_etype, viewer_id))) if vectors else None
            if u_stored is not None and same_vector_space(u_stored[2], ev_mv):
                raw = dot_int8(u_stored[0], u_stored[1], ev_b, ev_s)
                return max(0.0, min(1.0, raw)) if math.isfinite(raw) else 0.0
        # If the entity vector is in fallback-v1 space, dot with fallback-v1 user vector
        if ev_mv == FALLBACK_MODEL_VERSION:
            raw = dot_int8(user_fallback_q[0], user_fallback_q[1], ev_b, ev_s)
            return max(0.0, min(1.0, raw)) if math.isfinite(raw) else 0.0
        # Mismatched non-fallback space (e.g. entity is onnx-int8, viewer not embedded in onnx-int8):
        # NEVER dot across orthogonal spaces — compute clean fallback-v1 cosine on both sides!
    e_vec = encode_text_128d(entity_text, extra_tags=entity_extra_tags)
    raw = cosine_f32(user_fallback_vec, e_vec)
    return max(0.0, min(1.0, raw)) if math.isfinite(raw) else 0.0


def recommend_sessions(
    viewer: Mapping[str, Any],
    sessions: Sequence[Mapping[str, Any]],
    *,
    viewer_profile: Mapping[str, Any] | None = None,
    meetings: Sequence[Mapping[str, Any]] | None = None,
    favorite_session_ids: set[str] | None = None,
    schedule_overrides: Mapping[str, int] | None = None,
    vectors: Mapping[tuple[str, str], Any] | None = None,
    date_filter: str | None = None,
    limit: int = 10,
    fatigue_mode: bool = True,
) -> dict[str, Any]:
    """Spatial-Fatigue & Time-Conflict-Aware Session Recommender."""
    viewer_id = str(viewer.get("id") or "")
    resolved = resolve_profile(
        viewer,
        viewer_profile,
        semantic_vector=_stored_semantic_vector_for_person(vectors, viewer_id),
    )
    seek_txt, offer_txt = build_canonical_texts(resolved)
    user_vec = encode_text_128d(
        seek_txt + " " + offer_txt,
        extra_tags=resolved["modalities"] + resolved["therapeutic_areas"],
    )
    user_vec_q = quantize_int8(user_vec)
    fav_ids = set(favorite_session_ids or set())
    overrides = dict(schedule_overrides or {})

    # Parse active meeting windows for hard time-conflict detection
    meeting_windows: list[tuple[datetime, datetime, str]] = []
    for mtg in meetings or []:
        if str(mtg.get("status") or "") not in ("pending", "accepted"):
            continue
        raw_start = str(mtg.get("starts_at") or "")
        if not raw_start:
            continue
        try:
            st = datetime.fromisoformat(raw_start)
            en = datetime.fromtimestamp(st.timestamp() + 1800, tz=st.tzinfo or timezone.utc)
            meeting_windows.append((st, en, str(mtg.get("title") or "Встреча")))
        except Exception:
            continue

    # Identify already locked/scheduled sessions to check overlap and compute fatigue
    locked_windows: list[tuple[str, datetime, datetime, str]] = []
    for s in sessions:
        sid = str(s.get("id") or "")
        if overrides.get(sid) == 1 or (sid in fav_ids and overrides.get(sid) != 0):
            st, en = _parse_session_window(s)
            if st and en:
                locked_windows.append((sid, st, en, resolve_room_zone(s.get("room"), str(s.get("kind") or ""), str(s.get("track_id") or ""))))
    locked_windows.sort(key=lambda x: x[1])

    # Compute baseline cumulative fatigue F_t from scheduled sessions
    # F_t = gamma * F_{t-1} + duration_hr + w1 * walk_min/15 - w2 * break_hr
    gamma, w1, w2, beta_f = 0.72, 0.35, 0.55, 0.14
    fatigue_by_date: dict[str, float] = {}
    last_end_by_date: dict[str, tuple[datetime, str]] = {}
    for _, st, en, zone in locked_windows:
        dkey = st.date().isoformat()
        f_prev = fatigue_by_date.get(dkey, 0.0)
        dur_hr = max(0.25, (en.timestamp() - st.timestamp()) / 3600.0)
        walk_min = 0.0
        break_hr = 0.0
        if dkey in last_end_by_date:
            prev_en, prev_zone = last_end_by_date[dkey]
            walk_min = walking_minutes_between(prev_zone, zone)
            break_hr = max(0.0, (st.timestamp() - prev_en.timestamp()) / 3600.0)
        f_cur = max(0.0, gamma * f_prev + dur_hr + w1 * (walk_min / 15.0) - w2 * break_hr)
        fatigue_by_date[dkey] = f_cur
        last_end_by_date[dkey] = (en, zone)

    persona_track_prior: dict[str, dict[str, float]] = {
        "pharma_bd": {"partners": 0.90, "biotech": 0.80, "small-molecules": 0.75, "delivery": 0.70},
        "biotech_startup": {"partners": 0.85, "biotech": 0.90, "delivery": 0.80, "small-molecules": 0.80},
        "investor_vc": {"partners": 0.95, "biotech": 0.78, "delivery": 0.72, "small-molecules": 0.70},
        "academia_talent": {"biotech": 0.88, "delivery": 0.88, "small-molecules": 0.88, "partners": 0.65},
        "cro_cdmo": {"small-molecules": 0.85, "partners": 0.88, "biotech": 0.78, "delivery": 0.75},
    }

    scored: list[dict[str, Any]] = []
    for s in sessions:
        sid = str(s.get("id") or "")
        if not sid:
            continue
        kind = str(s.get("kind") or "session").lower()
        if kind in ("registration", "break", "lunch", "coffee", "closing"):
            continue
        if overrides.get(sid) == 0:
            continue  # Explicitly excluded by user
        s_date = str(s.get("date") or "")
        if date_filter and s_date != date_filter:
            continue

        talks_text = " ".join(str(t.get("title") or "") for t in (s.get("talks") or []) if isinstance(t, Mapping))
        speakers_text = " ".join(
            f"{sp.get('name', '')} {sp.get('affiliation', '')}"
            for sp in (s.get("speakers") or []) if isinstance(sp, Mapping)
        )
        full_text = f"{s.get('title', '')} {s.get('description', '')} {talks_text} {speakers_text}"
        s_mods = set(extract_modalities(full_text, limit=5))
        s_tas = set(extract_therapeutic_areas(full_text, limit=5))
        s_cpts = set(extract_concepts(full_text))

        # Domain + semantic fit
        mod_j = _weighted_jaccard(set(resolved["modalities"]), s_mods)
        ta_j = _weighted_jaccard(set(resolved["therapeutic_areas"]), s_tas)
        cpt_j = _weighted_jaccard(set(resolved["concepts"]), s_cpts)

        sem = _entity_semantic_similarity(
            viewer_id=viewer_id,
            entity_type="session",
            entity_id=sid,
            entity_text=full_text,
            user_fallback_vec=user_vec,
            user_fallback_q=user_vec_q,
            vectors=vectors,
        )

        domain_sim = 0.45 * mod_j + 0.25 * ta_j + 0.15 * cpt_j + 0.15 * sem
        track_id = str(s.get("track_id") or "")
        track_fit = persona_track_prior.get(resolved["persona"], {}).get(track_id, 0.72)
        if kind == "plenary":
            track_fit = max(track_fit, 0.85)
        fav_boost = 0.12 if sid in fav_ids else 0.0

        base_utility = 0.65 * domain_sim + 0.25 * track_fit + fav_boost + 0.10 * sem

        # Spatial walking & time-conflict calculation
        st, en = _parse_session_window(s)
        zone = resolve_room_zone(s.get("room"), kind, track_id)
        meeting_conflict = False
        schedule_conflict = False
        walk_min = 1.5
        spatial_penalty = 0.0

        if st and en:
            for mst, men, _ in meeting_windows:
                if st < men and en > mst:
                    meeting_conflict = True
                    break
            nearest_gap_min = 999.0
            nearest_zone = ""
            for lsid, lst, len_, lzone in locked_windows:
                if lsid == sid:
                    continue
                if st < len_ and en > lst:
                    schedule_conflict = True
                elif lst.date() == st.date():
                    gap_min = abs(st.timestamp() - len_.timestamp()) / 60.0 if st >= len_ else abs(lst.timestamp() - en.timestamp()) / 60.0
                    if gap_min < nearest_gap_min:
                        nearest_gap_min = gap_min
                        nearest_zone = lzone
            if nearest_zone:
                walk_min = walking_minutes_between(nearest_zone, zone)
                if nearest_gap_min < max(walk_min, 5.0):
                    # Exponential transit rush penalty
                    spatial_penalty = min(0.25, 0.06 * math.exp(min(2.5, walk_min / max(1.0, nearest_gap_min))))

        conflict_penalty = (0.70 if meeting_conflict else 0.0) + (0.45 if schedule_conflict else 0.0)

        # Cumulative Fatigue Adjustment
        f_val = fatigue_by_date.get(s_date, 0.0)
        is_heavy_tech = kind == "session" and track_id in ("biotech", "small-molecules", "delivery")
        fatigue_mult = 1.0
        if fatigue_mode and f_val > 1.2 and is_heavy_tech:
            fatigue_mult = max(0.55, 1.0 - beta_f * (f_val - 1.0))
        elif fatigue_mode and f_val > 1.8 and kind in ("discussion", "social", "plenary"):
            # Slightly prefer lighter / discussion sessions when fatigue is high
            base_utility += 0.06

        final_score = max(0.0, base_utility * fatigue_mult - conflict_penalty - spatial_penalty)

        reasons: list[str] = []
        matched_m = sorted(set(resolved["modalities"]) & s_mods)
        if matched_m:
            reasons.append("Тема: " + MODALITY_LABELS_RU.get(matched_m[0], matched_m[0]))
        if not meeting_conflict and not schedule_conflict:
            reasons.append("Без пересечений с вашим расписанием и встречами")
        elif meeting_conflict:
            reasons.append("Пересекается с вашей запланированной встречей")
        if walk_min <= 3.0:
            reasons.append(f"Рядом ({walk_min:.0f} мин пешком)")

        scored.append({
            "id": sid,
            "title": str(s.get("title") or ""),
            "date": s_date,
            "start_time": str(s.get("start_time") or ""),
            "end_time": str(s.get("end_time") or ""),
            "room": str(s.get("room") or ""),
            "zone_id": zone,
            "track_id": track_id,
            "kind": kind,
            "score": round(final_score, 4),
            "base_utility": round(base_utility, 4),
            "has_meeting_conflict": meeting_conflict,
            "has_schedule_conflict": schedule_conflict,
            "walking_minutes": walk_min,
            "fatigue_index": round(f_val, 3),
            "fatigue_level": "high" if f_val >= 2.2 else ("medium" if f_val >= 1.2 else "low"),
            "reasons": reasons[:2],
        })

    # MMR diversification across tracks (avoid >2 same track back-to-back)
    scored.sort(key=lambda x: (-x["score"], x["date"], x["start_time"], x["id"]))
    selected: list[dict[str, Any]] = []
    pool = list(scored[:max(limit * 4, 30)])
    while pool and len(selected) < limit:
        best_i = 0
        best_val = -1e9
        for i, cand in enumerate(pool):
            same_track_recent = sum(1 for s in selected[-2:] if s["track_id"] and s["track_id"] == cand["track_id"])
            div_pen = 0.14 * same_track_recent
            val = 0.82 * cand["score"] - div_pen
            if val > best_val:
                best_val = val
                best_i = i
        selected.append(pool.pop(best_i))

    avg_fatigue = round(sum(fatigue_by_date.values()) / max(1, len(fatigue_by_date)), 3) if fatigue_by_date else 0.0
    return {
        "items": selected,
        "count": len(selected),
        "fatigue_summary": {
            "average_fatigue": avg_fatigue,
            "by_date": {k: round(v, 3) for k, v in fatigue_by_date.items()},
            "fatigue_mode": fatigue_mode,
        },
    }


# ---------------------------------------------------------------------------
# Partner / Booth (9-31) Recommender
# ---------------------------------------------------------------------------

_PARTNER_CAT_TO_ORG_TYPE: dict[str, str] = {
    "pharma": "pharma_bd",
    "biotech": "biotech_startup",
    "cro_cdmo": "cro_cdmo",
    "equipment": "cro_cdmo",
    "reagents": "cro_cdmo",
    "media": "media",
    "investor": "investor_vc",
}


def get_all_partners(db_partners: Sequence[Mapping[str, Any]] | None = None) -> list[dict[str, Any]]:
    """Return authoritative booths 9-31 + DB partners (`partners` table primary, `CANONICAL_BOOTHS` fallback) (P1-21)."""
    canonical_by_booth = {int(b["booth_number"]): dict(b) for b in CANONICAL_BOOTHS if b.get("booth_number") is not None}
    items: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    seen_booths: set[int] = set()
    seen_names: set[str] = set()

    # 1. Prefer authoritative DB partner rows (especially from `partners` table with booth_number 9..31)
    for p in db_partners or ():
        pid = str(p.get("id") or "").strip()
        name = str(p.get("name") or p.get("title") or "").strip()
        booth_raw = p.get("booth_number")
        booth_num = int(booth_raw) if isinstance(booth_raw, (int, float)) and not isinstance(booth_raw, bool) else None
        if not pid or pid in seen_ids:
            continue
        if booth_num is not None and booth_num in seen_booths:
            continue
        norm_name = norm_company(name)
        if booth_num is None and norm_name and norm_name in seen_names:
            continue

        base = canonical_by_booth.get(booth_num, {}) if booth_num is not None else {}
        desc = str(p.get("description") or base.get("description") or "")
        full = f"{name} {desc}"

        raw_cat = str(p.get("category") or "").strip().lower()
        org_type = str(p.get("org_type") or "").strip()
        if not org_type:
            if raw_cat in _PARTNER_CAT_TO_ORG_TYPE:
                org_type = _PARTNER_CAT_TO_ORG_TYPE[raw_cat]
            elif base.get("org_type"):
                org_type = str(base["org_type"])
            elif any(k in full.casefold() for k in ("информац", "новост", "news", "биомолекула", "пцр")):
                org_type = "media"
            else:
                org_type = "pharma_bd"

        raw_mods = _parse_interests_field(p.get("modalities")) if p.get("modalities") is not None else []
        mods = canonicalize_modalities(raw_mods, limit=5) or list(base.get("modalities") or []) or extract_modalities(full, limit=4) or ["diagnostics_ai_bio"]
        raw_tas = _parse_interests_field(p.get("therapeutic_areas")) if p.get("therapeutic_areas") is not None else []
        tas = canonicalize_therapeutic_areas(raw_tas, limit=5) or list(base.get("therapeutic_areas") or []) or extract_therapeutic_areas(full, limit=4) or ["platform_agnostic"]

        offering_intents = _parse_interests_field(p.get("offering_intents")) or list(base.get("offering_intents") or []) or (
            ["rd_collaboration"] if org_type == "media" else (["contract_services"] if org_type == "cro_cdmo" else ["in_licensing", "co_development"])
        )
        seeking_intents = _parse_interests_field(p.get("seeking_intents")) or list(base.get("seeking_intents") or []) or (
            ["rd_collaboration"] if org_type == "media" else ["outsource_cro_cdmo"]
        )
        dev_stages = canonicalize_dev_stages(_parse_interests_field(p.get("dev_stages"))) or list(base.get("dev_stages") or []) or extract_dev_stages(full) or ["preclinical_ind", "phase_1_2"]

        items.append({
            "id": pid,
            "booth_number": booth_num,
            "floor2_place_id": str(p.get("floor2_place_id") or base.get("floor2_place_id") or ""),
            "map_zone_id": str(p.get("map_zone_id") or base.get("map_zone_id") or ""),
            "name": name or str(base.get("name") or pid),
            "org_type": org_type,
            "description": desc,
            "url": str(p.get("website") or p.get("url") or p.get("source_url") or ""),
            "image_url": str(p.get("image_url") or ""),
            "modalities": mods,
            "therapeutic_areas": tas,
            "offering_intents": offering_intents,
            "seeking_intents": seeking_intents,
            "dev_stages": dev_stages,
        })
        seen_ids.add(pid)
        if booth_num is not None:
            seen_booths.add(booth_num)
        if norm_name:
            seen_names.add(norm_name)

    # 2. Backfill any missing official booths 9-31 from synced CANONICAL_BOOTHS
    for b in CANONICAL_BOOTHS:
        bnum = b.get("booth_number")
        if b["id"] in seen_ids or (bnum is not None and int(bnum) in seen_booths):
            continue
        items.append(dict(b))
        seen_ids.add(b["id"])
        if bnum is not None:
            seen_booths.add(int(bnum))

    return items


def recommend_partners(
    viewer: Mapping[str, Any],
    db_partners: Sequence[Mapping[str, Any]] | None = None,
    *,
    viewer_profile: Mapping[str, Any] | None = None,
    vectors: Mapping[tuple[str, str], Any] | None = None,
    limit: int = 10,
) -> dict[str, Any]:
    """Complementary Exhibitor / Booth (9-31) Recommender."""
    viewer_id = str(viewer.get("id") or "")
    resolved = resolve_profile(
        viewer,
        viewer_profile,
        semantic_vector=_stored_semantic_vector_for_person(vectors, viewer_id),
    )
    partners = get_all_partners(db_partners)
    seek_txt, _ = build_canonical_texts(resolved)
    user_vec = encode_text_128d(seek_txt, extra_tags=resolved["modalities"] + resolved["therapeutic_areas"])
    user_vec_q = quantize_int8(user_vec)

    u_persona = resolved["persona"]
    u_seeking = set(resolved["seeking_intents"])
    u_mods = set(resolved["modalities"])
    u_tas = set(resolved["therapeutic_areas"])

    persona_org_fit: dict[tuple[str, str], float] = {
        ("biotech_startup", "pharma_bd"): 0.96,
        ("biotech_startup", "cro_cdmo"): 0.84,
        ("biotech_startup", "biotech_startup"): 0.40,
        ("biotech_startup", "media"): 0.35,
        ("pharma_bd", "cro_cdmo"): 0.92,
        ("pharma_bd", "biotech_startup"): 0.94,
        ("pharma_bd", "pharma_bd"): 0.45,
        ("pharma_bd", "media"): 0.32,
        ("investor_vc", "biotech_startup"): 0.96,
        ("investor_vc", "pharma_bd"): 0.72,
        ("investor_vc", "cro_cdmo"): 0.50,
        ("investor_vc", "media"): 0.30,
        ("academia_talent", "pharma_bd"): 0.92,
        ("academia_talent", "cro_cdmo"): 0.82,
        ("academia_talent", "biotech_startup"): 0.78,
        ("academia_talent", "media"): 0.52,
        ("cro_cdmo", "pharma_bd"): 0.92,
        ("cro_cdmo", "biotech_startup"): 0.90,
        ("cro_cdmo", "cro_cdmo"): 0.18,
        ("cro_cdmo", "media"): 0.30,
    }

    scored: list[dict[str, Any]] = []
    for p in partners:
        pid = p["id"]
        p_type = p.get("org_type", "cro_cdmo")
        role_fit = persona_org_fit.get((u_persona, p_type), 0.50)

        # Boost when partner's offerings directly match user's directional seeking
        p_off = set(p.get("offering_intents") or [])
        dir_bonus = 0.0
        for s in u_seeking:
            for o in p_off:
                w = DIRECTIONAL_COMPAT.get((s, o), 0.0)
                if w > dir_bonus:
                    dir_bonus = w
        if dir_bonus > 0:
            role_fit = 0.55 * role_fit + 0.45 * dir_bonus

        p_mods = set(p.get("modalities") or [])
        p_tas = set(p.get("therapeutic_areas") or [])
        mod_j = _weighted_jaccard(u_mods, p_mods)
        ta_j = _weighted_jaccard(u_tas, p_tas)
        if ta_j == 0.0 and ("platform_agnostic" in u_tas or "platform_agnostic" in p_tas):
            ta_j = 0.40

        stage_s, _ = compute_axis2_stage(resolved["dev_stages"], p.get("dev_stages") or [])

        sem = _entity_semantic_similarity(
            viewer_id=viewer_id,
            entity_type="partner",
            entity_id=pid,
            entity_text=f"{p['name']} {p.get('description', '')}",
            user_fallback_vec=user_vec,
            user_fallback_q=user_vec_q,
            vectors=vectors,
            entity_extra_tags=list(p_mods) + list(p_tas),
        )

        score = 0.42 * role_fit + 0.28 * (0.65 * mod_j + 0.35 * ta_j) + 0.15 * stage_s + 0.15 * sem
        booth = p.get("booth_number")
        reasons: list[str] = []
        p_type_label = PERSONA_LABELS_RU.get(p_type, "Медиа" if p_type == "media" else p_type)
        if booth is not None:
            reasons.append(f"Стенд №{booth} · {p_type_label}")
        else:
            reasons.append(f"Партнёр саммита · {p_type_label}")
        matched_m = sorted(u_mods & p_mods)
        if matched_m:
            reasons.append("Профиль: " + MODALITY_LABELS_RU.get(matched_m[0], matched_m[0]))

        scored.append({
            "id": pid,
            "name": p["name"],
            "org_type": p_type,
            "booth_number": booth,
            "map_zone_id": p.get("map_zone_id") or "",
            "description": p.get("description") or "",
            "modalities": sorted(p_mods),
            "therapeutic_areas": sorted(p_tas),
            "score": round(score, 4),
            "reasons": reasons[:2],
        })

    # MMR diversity across org_type and modalities
    scored.sort(key=lambda x: (-x["score"], x["id"]))
    selected: list[dict[str, Any]] = []
    pool = list(scored)
    while pool and len(selected) < limit:
        best_i = 0
        best_val = -1e9
        for i, cand in enumerate(pool):
            if not selected:
                val = cand["score"]
            else:
                max_sim = max(
                    0.45 * (1.0 if cand["org_type"] == s["org_type"] else 0.0)
                    + 0.55 * _weighted_jaccard(set(cand["modalities"]), set(s["modalities"]))
                    for s in selected
                )
                val = 0.78 * cand["score"] - 0.22 * max_sim
            if val > best_val:
                best_val = val
                best_i = i
        selected.append(pool.pop(best_i))

    return {
        "items": selected,
        "count": len(selected),
    }


# ---------------------------------------------------------------------------
# Personalized News Recommender (Freshness-Banded)
# ---------------------------------------------------------------------------

def recommend_news(
    viewer: Mapping[str, Any],
    posts: Sequence[Mapping[str, Any]],
    *,
    viewer_profile: Mapping[str, Any] | None = None,
    favorite_post_ids: set[str] | None = None,
    vectors: Mapping[tuple[str, str], Any] | None = None,
    limit: int = 10,
    band_width: float = 0.02,
) -> dict[str, Any]:
    """Freshness-banded personalized news feed."""
    viewer_id = str(viewer.get("id") or "")
    resolved = resolve_profile(
        viewer,
        viewer_profile,
        semantic_vector=_stored_semantic_vector_for_person(vectors, viewer_id),
    )
    seek_txt, offer_txt = build_canonical_texts(resolved)
    user_vec = encode_text_128d(
        seek_txt + " " + offer_txt,
        extra_tags=resolved["modalities"] + resolved["therapeutic_areas"],
    )
    user_vec_q = quantize_int8(user_vec)
    fav_ids = set(favorite_post_ids or set())
    u_mods = set(resolved["modalities"])
    u_tas = set(resolved["therapeutic_areas"])

    scored: list[dict[str, Any]] = []
    for post in posts:
        pid = str(post.get("id") or "")
        if not pid:
            continue
        title = str(post.get("title") or "")
        desc = str(post.get("description") or post.get("summary") or "")
        full = f"{title} {desc}"

        p_mods = set(extract_modalities(full, limit=4))
        p_tas = set(extract_therapeutic_areas(full, limit=4))
        mod_j = _weighted_jaccard(u_mods, p_mods)
        ta_j = _weighted_jaccard(u_tas, p_tas)

        sem = _entity_semantic_similarity(
            viewer_id=viewer_id,
            entity_type="news",
            entity_id=pid,
            entity_text=full,
            user_fallback_vec=user_vec,
            user_fallback_q=user_vec_q,
            vectors=vectors,
        )

        # Career/education boost for academia_talent
        persona_boost = 0.0
        low = full.casefold()
        if resolved["persona"] == "academia_talent" and any(k in low for k in ("магистер", "обучен", "студент", "университет", "молод")):
            persona_boost = 0.14
        elif resolved["persona"] in ("pharma_bd", "biotech_startup", "investor_vc") and any(k in low for k in ("коммерциализац", "фарм", "инновацион", "разработк")):
            persona_boost = 0.10

        fav_boost = 0.10 if pid in fav_ids else 0.0
        score = min(1.0, 0.50 * sem + 0.30 * (0.6 * mod_j + 0.4 * ta_j) + persona_boost + fav_boost)

        date_key = str(post.get("publishedAt") or post.get("date") or post.get("year") or "")
        matched_m = sorted(u_mods & p_mods)
        reason = (
            f"По теме: {MODALITY_LABELS_RU.get(matched_m[0], matched_m[0])}"
            if matched_m
            else "Актуальная новость саммита Сириус.Биотех"
        )
        scored.append({
            "id": pid,
            "title": title,
            "description": desc,
            "date": date_key,
            "image_url": str(post.get("image_url") or ""),
            "source_url": str(post.get("source_url") or post.get("url") or ""),
            "score": round(score, 4),
            "band": int(score / max(1e-6, band_width)),
            "reason": reason,
        })

    # Freshness-banded ordering: higher relevance band first; freshest first within band
    scored.sort(key=lambda x: (-x["band"], x["date"] == "", -x["score"]), reverse=False)
    # Within same band, sort descending by date then score
    bands: dict[int, list[dict[str, Any]]] = {}
    for item in scored:
        bands.setdefault(item["band"], []).append(item)
    ordered: list[dict[str, Any]] = []
    for b in sorted(bands.keys(), reverse=True):
        group = bands[b]
        group.sort(key=lambda x: (x["date"], x["score"], x["id"]), reverse=True)
        ordered.extend(group)

    trimmed = ordered[:limit]
    for item in trimmed:
        item.pop("band", None)

    return {
        "items": trimmed,
        "count": len(trimmed),
    }
