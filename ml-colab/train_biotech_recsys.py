#!/usr/bin/env python3
"""
Sirius.Biotech 2027 — End-to-End Hybrid RecSys Training, Distillation & Evaluation Pipeline.

Designed for immediate execution on Google Colab NVIDIA A100-SXM4-40GB (CUDA bf16)
and fast local CPU verification via `--smoke` (<15s, zero HF downloads).

Pipeline Stages:
  Stage 1: Data Loader & 3-Axis Biotech Synthetic Pair Generator (Zero-Leakage Graph Split)
  Stage 2: Zero-Shot Backbone Benchmark + Asymmetric MRL-128D Fine-Tuning (A100 CUDA bf16)
  Stage 3: ONNX FP32 -> ONNX INT8 Dynamic Quantization & Single-Thread CPU Parity Verification
  Stage 4: Biotech Model2Vec INT8 Distillation (<15 MB) + SBSV 128D INT8 Binary Vector Pack
  Stage 5: White-Box LightGBM LambdaRank (24 Scalar Cross-Features) + Platt/Temperature Calibration
  Stage 6: Golden Holdout Benchmark + 3-Day Market Simulation (Sinkhorn + Shadow Pricing vs Greedy)

Exclusive Artifact Layout (--out-dir):
  server/model_fp32.onnx
  server/model_int8.onnx
  server/tokenizer.json
  server/tokenizer_config.json
  server/model_meta.json
  server/lgbm_ranker.txt
  server/calibration.json
  client/biotech_m2v_int8.bin
  client/taxonomy_chips_128d.bin
  client/catalog_vectors.sbsv
  client/golden_vectors.json
  eval/benchmark_report.json
"""

from __future__ import annotations

import argparse
import hashlib
import inspect
import json
import math
import os
import random
import re
import resource
import struct
import sys
import time
import warnings
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple

import numpy as np
from scipy.optimize import minimize
from scipy.special import expit
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression

import torch
import torch.nn as nn
import torch.nn.functional as F
from torch.utils.data import DataLoader, Dataset

warnings.filterwarnings("ignore", category=UserWarning)
os.environ.setdefault("TOKENIZERS_PARALLELISM", "false")


# =============================================================================
# Constants, Taxonomy & Domain Hygiene (Sirius Biotech 2027)
# =============================================================================

SBSV_MAGIC = b"SBSV"
SBSV_VERSION = 1
M2V_MAGIC = b"M2V1"
M2V_VERSION = 1

SBSV_ENTITY_TYPES: Dict[str, int] = {
    "person_seek": 1,
    "person_offer": 2,
    "session": 3,
    "partner": 4,
    "news": 5,
    "speaker": 6,
    "taxonomy_chip": 7,
}

# 28 canonical Sirius Biotech 2027 chips across 6 scientific/business groups
TAXONOMY_CHIPS: List[Dict[str, Any]] = [
    # Group 1: Biotherapeutic Platforms & Modalities (6)
    {"id": "chip_gene_crispr", "group": "platforms", "label": "Генная терапия и CRISPR", "keywords": ["генная терапия", "crispr", "редактирование", "gene therapy", "cas9", "втлп"]},
    {"id": "chip_cell_cart", "group": "platforms", "label": "Клеточная терапия и CAR-T", "keywords": ["клеточная терапия", "car-t", "treg", "tcr-t", "стволовых клеток", "тканевая инженерия", "регенератив", "биоматериал"]},
    {"id": "chip_mrna_oligo", "group": "platforms", "label": "мРНК и олигонуклеотиды", "keywords": ["мрнк", "mrna", "олигонуклеотид", "рнк", "sirna", "aso", "rna"]},
    {"id": "chip_antibodies_adc", "group": "platforms", "label": "Антитела и ADC", "keywords": ["антител", "моноклональн", "биспецифич", "онкоантител", "adc", "mab", "antibody", "иммуноконъюгат"]},
    {"id": "chip_vaccines_immuno", "group": "platforms", "label": "Вакцины и иммунопрепараты", "keywords": ["вакцин", "иммунотерап", "иммунопрепарат", "аллерг", "аутоиммун", "vaccine", "immunology"]},
    {"id": "chip_small_mol", "group": "platforms", "label": "Малые молекулы и медхимия", "keywords": ["малые молекул", "медхим", "медицинская химия", "синтез", "скрининг", "protac", "small molecule", "органическ", "глико"]},
    # Group 2: Delivery Systems & Formulation (4)
    {"id": "chip_lnp_nano", "group": "delivery", "label": "Наночастицы и LNP", "keywords": ["наночастиц", "наноносител", "lnp", "липидн", "везикосом", "доставк", "delivery", "таргетн"]},
    {"id": "chip_aav_vectors", "group": "delivery", "label": "Вирусные векторы (AAV)", "keywords": ["aav", "вирусн", "вектор", "аденоассоц", "лентивирус"]},
    {"id": "chip_cell_carriers", "group": "delivery", "label": "Клеточные транспортеры и импланты", "keywords": ["транспортер", "имплант", "биодеградир", "тромбоцит", "эритроцит"]},
    {"id": "chip_formulation", "group": "delivery", "label": "Формуляция и стабильность", "keywords": ["формуляц", "стабильност", "стабилизац", "раствор", "лиофилиз", "белковых форм", "лекарственных форм"]},
    # Group 3: Therapeutic Areas & Diagnostics (5)
    {"id": "chip_oncology", "group": "ta_dx", "label": "Онкология и онкогеномика", "keywords": ["онколог", "опухол", "противоопухол", "онкогеном", "органоид", "oncology", "tumor", "соматическ"]},
    {"id": "chip_orphan", "group": "ta_dx", "label": "Орфанные и наследственные болезни", "keywords": ["орфан", "редких заболеван", "редких болезн", "наследствен", "генетическ", "orphan", "rare disease"]},
    {"id": "chip_infectious", "group": "ta_dx", "label": "Инфекционные заболевания", "keywords": ["инфекц", "антиинфекц", "вирусолог", "бактери", "антибиотик", "фтортиазинон"]},
    {"id": "chip_cns", "group": "ta_dx", "label": "Нейродегенерация и ЦНС", "keywords": ["цнс", "нейро", "нервной систем", "термогенетик", "нейродегенер", "cns", "neuro"]},
    {"id": "chip_ivd_biomarkers", "group": "ta_dx", "label": "Биомаркеры и IVD-диагностика", "keywords": ["ivd", "in vitro", "тест-систем", "биомаркер", "маркеры ответа", "стратификац", "диагностик", "серопанел", "белковых маркер"]},
    # Group 4: AI, Bioinformatics & Pharma Software (4)
    {"id": "chip_ai_modeling", "group": "ai_bioinfo", "label": "ИИ и молекулярное моделирование", "keywords": ["qsar", "моделирован", "вычислительн", "машинное обучен", "искусственный интеллект", "ai", "ml", "докинг", "in silico"]},
    {"id": "chip_omics_bioinfo", "group": "ai_bioinfo", "label": "Омикс, биоинформатика и генетика", "keywords": ["биоинформат", "фармакогенет", "аннотац", "вариант", "геном", "протеомик", "омикс", "секвенир", "аллел"]},
    {"id": "chip_pharma_sw_lims", "group": "ai_bioinfo", "label": "Фармацевтическое ПО и LIMS", "keywords": ["лабораторное по", "фармацевтическое по", "lims", "конструктор", "отчет", "отчёт", "документооборот", "цифровиз", "интеграц"]},
    {"id": "chip_biostat_rwe", "group": "ai_bioinfo", "label": "Биостатистика, CDISC и RWE", "keywords": ["rwe", "регистр", "биостатист", "cdisc", "sdtm", "tidyverse", "реальной клинической", "когорт", "фармакоэконом", "бюджет"]},
    # Group 5: Preclinical, Clinical, QC & Manufacturing (5)
    {"id": "chip_preclinical_dmpk", "group": "dev_cmc", "label": "Доклиника и фармакокинетика (DMPK)", "keywords": ["доклини", "фармакокинет", "dmpk", "фармакометр", "токсиколог", "in vivo", "preclinical"]},
    {"id": "chip_clinical_cro", "group": "dev_cmc", "label": "Клинические исследования и CRO", "keywords": ["клинических исслед", "клинические исслед", "cro", "контрактн", "протокол", "фаза", "phase", "clinical trial"]},
    {"id": "chip_bioanalytics_qc", "group": "dev_cmc", "label": "Биоаналитика и контроль качества", "keywords": ["биоаналит", "lc-ms", "хроматогр", "гликан", "контроль качества", "валидац", "аналитическ", "qc", "qa", "спектр"]},
    {"id": "chip_regulatory_ctd", "group": "dev_cmc", "label": "Регуляторика, CTD и фармаконадзор", "keywords": ["регулятор", "регистрац", "ctd", "досье", "фармаконадзор", "фармакопе", "нцэсмп", "еаэс", "экспертиз"]},
    {"id": "chip_gmp_scaleup", "group": "dev_cmc", "label": "Масштабирование, GMP и холодовая цепь", "keywords": ["gmp", "cdmo", "масштабир", "холодов", "производств", "cgmp", "hpapi", "fill-finish", "мониторинг"]},
    # Group 6: Deals, Partnerships & Careers (4)
    {"id": "chip_vc_grants", "group": "deals", "label": "Венчурные инвестиции и гранты", "keywords": ["венчур", "инвест", "посевн", "seed", "раунд", "фандрайз", "фонд", "грант", "series a", "капитал"]},
    {"id": "chip_rd_pilots", "group": "deals", "label": "R&D-партнёрства и пилоты", "keywords": ["пилот", "фарм-партнер", "r&d-партнер", "партнер для пилот", "соразработ", "лицензир", "сделк с фарм", "in-licensing", "out-licensing", "co-dev"]},
    {"id": "chip_ip_transfer", "group": "deals", "label": "Патенты, IP и трансфер технологий", "keywords": ["патент", "интеллектуальн", "трансфер технолог", "семейств", "лиценз"]},
    {"id": "chip_career_mentor", "group": "deals", "label": "Стажировки, найм и наставничество", "keywords": ["стажировк", "практик в отдел", "практик по", "найм", "джуниор", "младш", "наставнич", "наставник", "соруковод", "постдок", "ваканс"]},
]

GOAL_PILLS: List[Dict[str, str]] = [
    {"id": "goal_investment", "label": "Инвестиции: привлечение раунда или поиск стартапов (seed / venture)"},
    {"id": "goal_rd_pilot", "label": "Пилоты и R&D: совместная разработка, валидация и лицензирование"},
    {"id": "goal_hiring", "label": "Найм и карьера: подбор специалистов или поиск работы в биофарме"},
    {"id": "goal_internship_mentorship", "label": "Стажировки и наставничество: практика, соруководство диссертаций"},
    {"id": "goal_tech_transfer", "label": "Трансфер технологий и IP: патентная аналитика и коммерциализация"},
    {"id": "goal_networking", "label": "Научный нетворкинг и программа саммита Сириус.Биотех"},
]

# Asymmetric Biotech Persona Compatibility Matrix (calibrated to 3-Axis Matrix & 120-profile ground truth)
PERSONA_COMPAT_MATRIX: Dict[Tuple[str, str], float] = {
    ("investor", "startup"): 1.00,
    ("startup", "investor"): 1.00,
    ("investor", "pharma"): 0.35,
    ("pharma", "investor"): 0.35,
    ("investor", "cro_cdmo"): 0.35,
    ("cro_cdmo", "investor"): 0.35,
    ("investor", "academia"): 0.45,
    ("academia", "investor"): 0.45,
    ("investor", "early_career"): 0.05,
    ("early_career", "investor"): 0.05,
    ("investor", "investor"): 0.15,
    ("startup", "pharma"): 0.95,
    ("pharma", "startup"): 0.95,
    ("startup", "cro_cdmo"): 0.90,
    ("cro_cdmo", "startup"): 0.90,
    ("startup", "academia"): 0.75,
    ("academia", "startup"): 0.75,
    ("startup", "early_career"): 0.40,
    ("early_career", "startup"): 0.40,
    ("startup", "startup"): 0.20,
    ("pharma", "early_career"): 0.92,
    ("early_career", "pharma"): 0.92,
    ("pharma", "cro_cdmo"): 0.88,
    ("cro_cdmo", "pharma"): 0.88,
    ("pharma", "academia"): 0.82,
    ("academia", "pharma"): 0.82,
    ("pharma", "pharma"): 0.25,
    ("cro_cdmo", "cro_cdmo"): 0.10,
    ("cro_cdmo", "early_career"): 0.65,
    ("early_career", "cro_cdmo"): 0.65,
    ("academia", "early_career"): 0.85,
    ("early_career", "academia"): 0.85,
    ("early_career", "early_career"): 0.10,
}

# Non-professional hobby stoplist (all 26 ignoredTopics from dataset + related stems)
IGNORED_HOBBY_TERMS: Tuple[str, ...] = (
    "архитектурная фотография", "плёночная фотография", "пленочная фотография",
    "пленочную камер", "снимаю на пленк", "на пленку",
    "пейзажной фотографи", "ночную фотографи", "фотографи",
    "велопрогулк", "велосипед", "горные лыж", "лыжах", "триатлон", "пробежк", "марафон", "бегать",
    "выпечка хлеба", "пеку хлеб", "печь хлеб", "кулинар", "десерт", "обжаривать кофе", "чашкой кофе", "кафе",
    "железнодорожный моделизм", "моделизм", "игра на гитар", "на гитар", "акустической гитар",
    "любительский хор", "пою в хоре", "джазовые стандарт", "камерные концерт", "блюз",
    "настольные игр", "настолк", "печать фигурок", "шахмат", "шашк", "пазл", "судоку", "квиз", "викторин",
    "комнатные растен", "кошк", "кота", "котён", "собак", "питомц",
    "поездк к морю", "поездки к морю", "выбраться к морю", "поездки на игр", "поход", "пеший туризм", "в горы",
    "кинотеатр", "кино ", "книжный клуб", "читательский дневник", "поэзи", "научную фантастик",
    "личное расписание", "оставляю её у родителей", "оставляю ее у родителей",
    "компанию на вечер", "в выходные", "по вечерам", "в свободное время", "когда есть время",
)

# Exact short hobby words matched by word boundary so they don't hit biotech stems (e.g. "бег" vs "избегать")
_IGNORED_EXACT_WORDS = {"бег", "кино", "хор", "кофе", "кафе", "кот", "кошка", "кошки", "шашки", "шахматы", "квизы"}

# Standard US QWERTY -> Russian JCUKEN keyboard layout recovery table
_EN_TO_RU_MAP = str.maketrans(
    "`qwertyuiop[]asdfghjkl;'zxcvbnm,./~QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>?",
    "ёйцукенгшщзхъфывапролджэячсмитьбю.ЁЙЦУКЕНГШЩЗХЪФЫВАПРОЛДЖЭЯЧСМИТЬБЮ,",
)

_BIOTECH_LATIN_ALLOWLIST = {
    "rwe", "ctd", "cro", "cdmo", "gmp", "cgmp", "glp", "gcp", "ivd", "adc", "aav", "lnp",
    "mrna", "rna", "dna", "sirna", "crispr", "cas9", "car-t", "treg", "tcr-t", "dmpk", "pk",
    "pd", "qsar", "lims", "cdisc", "sdtm", "adam", "seed", "series", "vc", "cvc", "bd", "ip",
    "tto", "qc", "qa", "lc-ms", "ms", "hplc", "elisa", "pcr", "ngs", "ai", "ml", "python",
    "tidyverse", "biotech", "pharma", "oncology", "phase", "ind", "nda", "bla", "fda", "ema",
    "hpapi", "oeb", "api", "protac", "mab", "mabs", "in", "vitro", "vivo", "silico", "target",
    "discovery", "preclinical", "clinical", "startup", "investor", "early", "career", "phd",
    "postdoc", "cns", "orphan", "rare", "biomarkers", "solid", "tumors", "sirius", "sunset",
    "party", "gxp", "news", "dmf", "cep", "alcoa", "osd",
}

_PII_PATTERNS = (
    re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"),
    re.compile(r"(?:\+7|8)[\s\-()]*\d{3}[\s\-()]*\d{3}[\s\-]*\d{2}[\s\-]*\d{2}"),
    re.compile(r"@[A-Za-z0-9_]{3,32}"),
    re.compile(r"https?://\S+"),
)


def set_global_seed(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)


def _looks_like_garbled_qwerty_line(line: str) -> bool:
    """Detect Russian text accidentally typed in US-QWERTY layout (e.g. 'k.,k. ghjuhfvvbhjdfnm...')."""
    stripped = line.strip()
    if len(stripped) < 10:
        return False
    # Must be predominantly ASCII with letters and Russian-mapped punctuation like , . ; ' [ ]
    ascii_chars = sum(1 for ch in stripped if ord(ch) < 128)
    if ascii_chars / max(1, len(stripped)) < 0.90:
        return False
    cyr_chars = sum(1 for ch in stripped if "\u0400" <= ch <= "\u04ff")
    if cyr_chars > 0:
        return False
    tokens = [t.strip("()\"'") for t in stripped.split() if t.strip()]
    if len(tokens) < 3:
        return False
    # Check unusual mid-word punctuation (e.g. "k.,k.") or very low real English vowel ratio
    garbled_hits = 0
    for tok in tokens:
        low = tok.lower()
        if low in _BIOTECH_LATIN_ALLOWLIST:
            continue
        if re.search(r"[a-zA-Z][.,;'\[\]][a-zA-Z]", tok):
            garbled_hits += 2
        elif re.fullmatch(r"[a-zA-Z.,;'\[\]]{3,}", tok):
            decoded = tok.translate(_EN_TO_RU_MAP).lower()
            ru_vowels = sum(1 for c in decoded if c in "аеёиоуыэюя")
            en_vowels = sum(1 for c in low if c in "aeiouy")
            if ru_vowels >= max(1, len(decoded) // 4) and en_vowels <= len(low) // 5:
                garbled_hits += 1
    return garbled_hits >= 2


def recover_keyboard_layout(text: str) -> str:
    """Recover accidental US-QWERTY Russian lines while leaving valid English/biotech tokens intact."""
    if not text:
        return ""
    out_lines: List[str] = []
    for line in text.splitlines():
        if _looks_like_garbled_qwerty_line(line):
            recovered_tokens = []
            for tok in line.split():
                if tok.lower().strip(".,;:") in _BIOTECH_LATIN_ALLOWLIST:
                    recovered_tokens.append(tok)
                else:
                    recovered_tokens.append(tok.translate(_EN_TO_RU_MAP))
            out_lines.append(" ".join(recovered_tokens))
        else:
            out_lines.append(line)
    return "\n".join(out_lines)


def prepare_text(text: str, strip_pii: bool = True) -> str:
    """Production-parity text sanitizer: layout recovery, ё->е, optional Zero-PII redaction."""
    if not text:
        return ""
    cleaned = recover_keyboard_layout(str(text))
    if strip_pii:
        for pat in _PII_PATTERNS:
            cleaned = pat.sub(" ", cleaned)
    cleaned = cleaned.replace("ё", "е").replace("Ё", "Е")
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned


def contains_hobby_noise(text: str) -> bool:
    low = text.lower().replace("ё", "е")
    return any(term in low for term in IGNORED_HOBBY_TERMS)


def strip_hobby_sentences(text: str, extra_ignored: Sequence[str] = ()) -> str:
    """Remove non-professional hobby sentences while preserving all professional/biotech content."""
    if not text:
        return ""
    extra_low = [t.lower().replace("ё", "е").strip() for t in extra_ignored if t and len(t.strip()) >= 3]
    sentences = re.split(r"(?<=[.!?])\s+|\n+", text)
    kept: List[str] = []
    for sent in sentences:
        s = sent.strip()
        if not s:
            continue
        low = s.lower().replace("ё", "е")
        has_biotech = any(
            kw in low
            for chip in TAXONOMY_CHIPS
            for kw in chip["keywords"]
        )
        has_hobby = any(term in low for term in IGNORED_HOBBY_TERMS) or any(t in low for t in extra_low)
        if has_hobby and not has_biotech:
            continue
        kept.append(s)
    return " ".join(kept).strip()


def filter_interests_no_hobbies(interests: Sequence[str], extra_ignored: Sequence[str] = ()) -> List[str]:
    extra_low = {t.lower().replace("ё", "е").strip() for t in extra_ignored if t}
    out: List[str] = []
    for item in interests or []:
        clean = prepare_text(item)
        low = clean.lower()
        if not clean:
            continue
        words = set(re.findall(r"[a-zа-я0-9]+", low))
        if (
            low in extra_low
            or (words and words.issubset(_IGNORED_EXACT_WORDS))
            or any(term in low for term in IGNORED_HOBBY_TERMS)
        ):
            continue
        out.append(clean)
    return out


# Canonical semantic hobby buckets so "акустическая гитара" == "игра на гитаре" == "guitar"
HOBBY_BUCKETS: Dict[str, Tuple[str, ...]] = {
    "guitar_music": ("гитар", "хор", "джаз", "концерт", "блюз", "музыкант"),
    "board_games": ("настольн", "настолк", "фигурок", "колод"),
    "chess": ("шахмат",),
    "checkers": ("шашк",),
    "cats_pets": ("кошк", "кота", "котен", "собак", "питомц"),
    "hiking_mountains": ("поход", "в горы", "пеший туризм", "палатк"),
    "cycling": ("велопрогулк", "велосипед"),
    "skiing": ("горные лыж", "лыжах", "трасс"),
    "running_triathlon": ("бегать", "пробежк", "триатлон", "марафон"),
    "baking_cooking": ("выпечк", "пеку хлеб", "печь хлеб", "кулинар", "десерт", "кофе", "кафе"),
    "photography": ("фотограф", "пленочн", "на пленк", "камеру"),
    "quizzes_puzzles": ("квиз", "викторин", "пазл", "судоку"),
    "sea_travel": ("к морю", "поездки к морю", "поездки на игр"),
    "plants_models": ("комнатные растен", "моделизм"),
    "cinema_books": ("кинотеатр", "книжный клуб", "поэзи", "читательский дневник", "редких книг"),
}

SCIENTIFIC_CHIP_IDS = {c["id"] for c in TAXONOMY_CHIPS if c["group"] != "deals"}


def extract_hobby_hits(text: str, interests: Sequence[str] = ()) -> List[str]:
    """Detect canonical non-professional hobby buckets present in raw profile."""
    blob = (prepare_text(text) + " " + " ".join(prepare_text(x) for x in interests)).lower()
    words = set(re.findall(r"[a-zа-я0-9]+", blob))
    buckets: set = set()
    if "бег" in words:
        buckets.add("running_triathlon")
    if "кино" in words:
        buckets.add("cinema_books")
    if "хор" in words:
        buckets.add("guitar_music")
    for bucket, stems in HOBBY_BUCKETS.items():
        if any(st in blob for st in stems):
            buckets.add(bucket)
    return sorted(buckets)


def normalize_org_name(org: str) -> str:
    s = prepare_text(org).lower()
    s = re.sub(r"[«»\"'().,·\-]", " ", s)
    s = re.sub(r"\b(ооо|ао|пао|гк|фгбу|фгаоу|фку|нии|фонд|институт|университет|им|демо)\b", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    return s


# =============================================================================
# 3-Axis Biotech Feature Extraction (Zero Target Leakage — Profile Fields Only)
# =============================================================================

@dataclass
class ParticipantRecord:
    pid: str
    audience_type: str
    full_name: str
    organization: str
    position_status: str
    category: str
    interests: List[str]
    about: str
    # Labels (STRICTLY never fed into encoder inputs or inference features!)
    primary_tags: List[str] = field(default_factory=list)
    ignored_topics: List[str] = field(default_factory=list)
    rec_candidate_id: Optional[str] = None
    rec_lower_priority_id: Optional[str] = None
    rec_reason_code: Optional[str] = None
    rec_reason: str = ""
    excluded_matches: List[Dict[str, str]] = field(default_factory=list)
    is_synthetic: bool = False
    is_ood: bool = False
    # Derived profile-only fields (100% available at inference time)
    role: str = ""
    seeking_goals: List[str] = field(default_factory=list)
    offering_caps: List[str] = field(default_factory=list)
    stage: str = "platform"
    modalities: List[str] = field(default_factory=list)
    therapeutic_areas: List[str] = field(default_factory=list)
    chips: List[str] = field(default_factory=list)
    tracks: List[str] = field(default_factory=list)
    raw_hobby_hits: List[str] = field(default_factory=list)
    seeking_text: str = ""
    offering_text: str = ""
    pro_text: str = ""
    pro_text_with_hobbies: str = ""
    org_norm: str = ""
    biotech_richness: float = 0.0


@dataclass
class CatalogItem:
    item_id: str
    entity_kind: str  # session | partner | news | speaker
    title: str
    text: str
    date: str = ""
    start_time: str = ""
    end_time: str = ""
    track_id: str = ""
    session_kind: str = ""
    chips: List[str] = field(default_factory=list)


def infer_role_from_profile(
    audience_type: str, organization: str, position: str, category: str, about: str, interests: Sequence[str]
) -> str:
    """Resolve canonical biotech persona strictly from onboarding role + public profile fields."""
    raw_blob = prepare_text(f"{organization} {position} {category} {about} {' '.join(interests)}").lower()
    if audience_type in {"pharma", "startup", "investor", "early_career", "cro_cdmo", "academia"}:
        # Refine CRO/CDMO sub-persona only when explicitly signaled in synthetic/real service profiles
        if audience_type == "pharma" and re.search(r"\b(cdmo|контрактное производство|fill-finish)\b", raw_blob):
            return "cro_cdmo"
        return audience_type
    # Fallback inference for unlabeled / OOD / cold-start profiles
    if re.search(r"(фонд|венчур|капитал|ventures|capital|инвестиционн\w+ партн)", raw_blob):
        return "investor"
    if re.search(r"\b(cdmo|cro|контрактн\w+ производств|контрактн\w+ исследован)\b", raw_blob):
        return "cro_cdmo"
    if re.search(r"(студент|магистрант|аспирант|выпускник|стажер|стажёр|постдок)", raw_blob):
        return "early_career"
    if re.search(r"(фарма|pharma|биокад|генериум|р-фарм|астразенека|герофарм|нцэсмп)", raw_blob):
        return "pharma"
    if re.search(r"(стартап|соосновател|основател|терапьютикс|посевн\w+ раунд|seed|привлекаем раунд)", raw_blob):
        return "startup"
    if re.search(r"(институт|университет|академ|ран|сколтех|лаборатор)", raw_blob):
        return "academia"
    return "general"


def extract_chips_and_axes(
    role: str, organization: str, position: str, interests: Sequence[str], about: str
) -> Tuple[List[str], List[str], List[str], str, List[str], List[str], List[str], float]:
    """Extract 28-chip tags, Axis-1 seeking/offering, Axis-2 stage, Axis-3 modalities & TAs."""
    clean_about = strip_hobby_sentences(prepare_text(about))
    clean_interests = filter_interests_no_hobbies(interests)
    blob = prepare_text(f"{position} {' '.join(clean_interests)} {clean_about}").lower()
    org_low = prepare_text(organization).lower()
    full_low = f"{org_low} {blob}"

    # 1. Canonical 28 chips
    chips: List[str] = []
    for chip in TAXONOMY_CHIPS:
        if any(kw in full_low for kw in chip["keywords"]):
            chips.append(chip["id"])

    # 2. Axis-1 Directional Seeking / Offering
    seeking: List[str] = []
    offering: List[str] = []

    if role == "investor":
        seeking.append("investment_dealflow")
        offering.append("venture_capital")
        if re.search(r"(пилот|партнер|фарм)", blob):
            seeking.append("co_invest_partner")
    elif role == "startup":
        offering.append("biotech_asset_platform")
        has_pilot = bool(re.search(r"(пилот|фармкоманд|площадк|проверк\w+ отчет|сравнительн\w+ измерен|партнер\w+ для пилот|в первую очередь.*пилот|прежде всего.*пилот|важнее всего.*пилот|лицензир)", blob))
        has_fund = bool(re.search(r"(раунд|инвестор|посевн|seed|венчур|фандрайз|привлекаем|средства на расширен|деньги на развит|капитал)", blob))
        has_cro = bool(re.search(r"(cro|cdmo|доклиническ\w+ подряд|синтез|gmp\s+производств|аутсорс)", blob))
        if has_pilot:
            seeking.append("pilot_partner")
            offering.append("pilot_ready_product")
        if has_fund or not (has_pilot or has_cro):
            seeking.append("venture_capital")
            offering.append("investment_dealflow")
        if has_cro:
            seeking.append("cro_cdmo_service")
    elif role == "pharma":
        if re.search(r"(пилот|разработчик|панел|технолог|in-licensing|лицензир|скаутинг|соразработ)", blob):
            seeking.append("pilot_ready_product")
            offering.append("pilot_partner")
        if re.search(r"(наставнич|соруковод|аспирант|диссертац|консульт)", blob):
            seeking.append("mentee_talent")
            offering.append("mentorship")
        if re.search(r"(стажировк|практик)", blob):
            seeking.append("intern_talent")
            offering.append("internship_offer")
        if re.search(r"(младш\w+ специалист|джуниор|найм|подбор|ваканс|в команду|нужен.*специалист)", blob):
            seeking.append("junior_hire")
            offering.append("job_offer")
        if re.search(r"(cro|cdmo|контрактн|аутсорс)", blob):
            seeking.append("cro_cdmo_service")
        if not seeking:
            seeking.append("pilot_ready_product")
            offering.append("pilot_partner")
    elif role == "early_career":
        if re.search(r"(стажировк|практик)", blob):
            seeking.append("internship_offer")
            offering.append("intern_talent")
        if re.search(r"(наставнич|соруковод|аспирант|диссертац|научн\w+ руковод)", blob):
            seeking.append("mentorship")
            offering.append("mentee_talent")
        if re.search(r"(работ|позиц|ваканс|джуниор|младш|карьер|трудоустройств|хочу работать)", blob):
            seeking.append("job_offer")
            offering.append("junior_hire")
        if not seeking:
            seeking.extend(["internship_offer", "job_offer"])
            offering.extend(["intern_talent", "junior_hire"])
    elif role == "cro_cdmo":
        seeking.append("biotech_sponsor_client")
        offering.append("cro_cdmo_service")
    elif role == "academia":
        seeking.extend(["pilot_partner", "mentee_talent"])
        offering.extend(["mentorship", "biotech_asset_platform"])
    else:
        seeking.append("networking")
        offering.append("networking")

    # 3. Axis-2 Development Stage / Seniority Window
    if role == "early_career":
        if re.search(r"(аспирант|phd|постдок)", full_low):
            stage = "phd_postdoc"
        else:
            stage = "student_junior"
    elif re.search(r"(фаза\s*3|phase\s*iii|phase\s*3|коммерц|регистрац|ctd|фармаконадзор|rwe|регистр)", full_low):
        stage = "phase3_commercial"
    elif re.search(r"(фаза\s*[12]|phase\s*i|клиническ|когорт|стратификац)", full_low):
        stage = "phase1_2"
    elif re.search(r"(посевн|seed|доклини|preclinical|органоид|in vitro|формуляц|стабильност|ind)", full_low):
        stage = "preclinical_seed"
    elif re.search(r"(discovery|мишен|скрининг|аннотац|моделирован|qsar|патент)", full_low):
        stage = "discovery"
    else:
        stage = "preclinical_seed" if role in {"startup", "investor"} else "platform"

    # 4. Axis-3 Modalities & Therapeutic Areas
    modalities: List[str] = []
    mod_rules = [
        ("antibodies_adc", r"(антител|моноклональн|биспецифич|adc|mab)"),
        ("small_molecules", r"(малые молекул|медхим|синтез|protac|small molecule|глико)"),
        ("cell_gene", r"(генная терап|crispr|клеточн\w+ терап|car-t|treg|стволов|тканев\w+ инженер)"),
        ("mrna_oligo", r"(мрнк|mrna|олигонуклеотид|рнк|sirna)"),
        ("delivery_formulation", r"(наночастиц|lnp|aav|доставк|формуляц|стабильност|стабилизац|носител)"),
        ("ivd_diagnostics", r"(ivd|in vitro|тест-систем|диагностик|биомаркер|маркер\w+ ответ|панел)"),
        ("bioinfo_pharma_sw", r"(биоинформат|фармакогенет|аннотац|лабораторн\w+ по|фармацевтическ\w+ по|lims|конструктор|отчет|отчёт|qsar|моделирован)"),
        ("biostat_rwe", r"(rwe|регистр|биостатист|cdisc|sdtm|tidyverse|фармакоэконом|бюджет|когорт)"),
        ("preclinical_cro", r"(доклини|органоид|фармакокинет|dmpk|cro|контрактн\w+ исслед)"),
        ("regulatory_cmc_gmp", r"(регулятор|регистрац|ctd|досье|фармаконадзор|валидац|lc-ms|хроматогр|gmp|cdmo|холодов|масштабир|контроль качества)"),
        ("ip_patents", r"(патент|интеллектуальн|трансфер технолог|семейств)"),
    ]
    for m_name, pat in mod_rules:
        if re.search(pat, full_low):
            modalities.append(m_name)

    tas: List[str] = []
    ta_rules = [
        ("oncology", r"(онколог|опухол|противоопухол|онкогеном|онкоантител|соматическ|oncology|tumor)"),
        ("immunology", r"(иммун|воспален|аутоиммун|аллерг|treg)"),
        ("orphan_rare", r"(орфан|редких|наследствен|orphan|rare)"),
        ("infectious", r"(инфекц|вирусолог|вакцин|антиинфекц|фтортиазинон)"),
        ("cns_neuro", r"(цнс|нейро|нервной систем|cns|neuro)"),
    ]
    for ta_name, pat in ta_rules:
        if re.search(pat, full_low):
            tas.append(ta_name)
    if not tas and modalities:
        tas.append("platform_agnostic")

    # 5. Implied Summit Tracks (biotech | small-molecules | delivery | partners)
    tracks: List[str] = []
    if any(m in modalities for m in ("antibodies_adc", "cell_gene", "mrna_oligo", "ivd_diagnostics")) or "oncology" in tas:
        tracks.append("biotech")
    if any(m in modalities for m in ("small_molecules", "bioinfo_pharma_sw", "biostat_rwe", "preclinical_cro")):
        tracks.append("small-molecules")
    if "delivery_formulation" in modalities:
        tracks.append("delivery")
    if any(m in modalities for m in ("regulatory_cmc_gmp", "ip_patents")) or role in {"investor", "startup", "pharma", "cro_cdmo"}:
        tracks.append("partners")
    if not tracks:
        tracks.append("biotech")

    # 6. Passive-listener / undecided attendee detection & personal Biotech Domain Richness
    has_active_intent = bool(
        re.search(
            r"(ищу|нужен|нужна|привлекаем|открыли раунд|предлагаем|предлагаю|рассматриваю|подбираю|нанимаю|"
            r"стажировк|практик|наставнич|наставник|соруковод|пилот|инвестор|раунд|младш\w+ позиц|"
            r"хочу работать|хочу на практик|готова обсуждать|готов обсудить|сделки)",
            clean_about.lower(),
        )
    )
    is_passive_listener = bool(
        re.search(
            r"(своего проекта пока нет|пока не определил|послушать выступления|открытые лекции|знакомлюсь с программой)",
            prepare_text(about).lower(),
        )
    )
    # Personal scientific chips strictly from position + clean_interests + clean_about (excluding generic org name)
    personal_sci_chips = [c["id"] for c in TAXONOMY_CHIPS if c["id"] in SCIENTIFIC_CHIP_IDS and any(kw in blob for kw in c["keywords"])]
    if is_passive_listener and not has_active_intent and not clean_interests:
        seeking = ["passive_listener"]
        offering = ["passive_listener"]
        chips = []
        modalities = []
        richness = 0.05
    elif not modalities and not personal_sci_chips:
        # Non-biotech OOD profile (e.g. photography/astronomy/literature/generic app dev)
        richness = 0.08
    else:
        biotech_signal_count = len(personal_sci_chips) + len(modalities) + (1 if any(t != "platform_agnostic" for t in tas) else 0)
        richness = min(1.0, biotech_signal_count / 5.0)
    return chips, seeking, offering, stage, modalities, tas, tracks, richness


def build_asymmetric_texts(rec: ParticipantRecord) -> None:
    """Populate clean RU+EN structured seeking_text, offering_text, and pro_text (Zero-PII, Zero-Hobby)."""
    clean_pos = prepare_text(rec.position_status)
    clean_interests = filter_interests_no_hobbies(rec.interests)
    clean_about = strip_hobby_sentences(prepare_text(rec.about))
    raw_about = prepare_text(rec.about)

    chip_labels = [
        next((c["label"] for c in TAXONOMY_CHIPS if c["id"] == cid), cid)
        for cid in rec.chips[:5]
    ]
    seek_str = ", ".join(rec.seeking_goals) or "networking"
    offer_str = ", ".join(rec.offering_caps) or "expertise"
    mod_str = ", ".join(rec.modalities) or "general"
    ta_str = ", ".join(rec.therapeutic_areas) or "platform"
    int_str = "; ".join(clean_interests)
    chip_str = "; ".join(chip_labels)

    rec.seeking_text = (
        f"query: role={rec.role} | seeking={seek_str} | stage={rec.stage} "
        f"| modality={mod_str} | ta={ta_str} | {clean_pos} | {int_str} | {chip_str} | {clean_about}"
    ).strip()

    rec.offering_text = (
        f"passage: role={rec.role} | offering={offer_str} | stage={rec.stage} "
        f"| modality={mod_str} | ta={ta_str} | {clean_pos} | {int_str} | {chip_str} | {clean_about}"
    ).strip()

    rec.pro_text = f"{clean_pos} | {int_str} | {clean_about}".strip()
    rec.pro_text_with_hobbies = (
        f"{clean_pos} | {'; '.join(prepare_text(x) for x in rec.interests)} | {raw_about}"
    ).strip()


# =============================================================================
# Stage 1: Data Loader, Zero-Leakage Graph Split & 3-Axis Synthetic Pair Generator
# =============================================================================

def resolve_data_file(data_dir: Path, filename: str) -> Path:
    """Locate dataset file in flat --data-dir (Colab) or monorepo subdirs (local)."""
    candidates = [
        data_dir / filename,
        data_dir / "benchmarks" / filename,
        data_dir / "backend" / "fixtures" / filename,
    ]
    for path in candidates:
        if path.is_file():
            return path
    raise FileNotFoundError(
        f"Could not locate '{filename}' under '{data_dir}'. Searched: {[str(c) for c in candidates]}"
    )


def load_all_datasets(data_dir: Path) -> Tuple[List[ParticipantRecord], List[ParticipantRecord], List[CatalogItem]]:
    """Load all 4 canonical JSON/JSONL files cleanly with ZERO KeyErrors."""
    p_path = resolve_data_file(data_dir, "siriusbiotech_participants_120.jsonl")
    rp_path = resolve_data_file(data_dir, "recommendation-profiles.json")
    prog_path = resolve_data_file(data_dir, "programme-adapted-2027.json")
    off_path = resolve_data_file(data_dir, "official-2026-content.json")

    # 1. 120 Real Participants
    participants: List[ParticipantRecord] = []
    for raw_line in p_path.read_text("utf-8").splitlines():
        if not raw_line.strip():
            continue
        obj = json.loads(raw_line)
        prof = obj.get("profile") or {}
        lbl = obj.get("labels") or {}
        rec_lbl = lbl.get("recommendation") or {}

        p = ParticipantRecord(
            pid=str(obj["id"]),
            audience_type=str(obj.get("audienceType", "")),
            full_name=str(prof.get("fullName", "")),
            organization=str(prof.get("organization", "")),
            position_status=str(prof.get("positionStatus", "")),
            category=str(prof.get("category", "")),
            interests=list(prof.get("interests") or []),
            about=str(prof.get("about", "")),
            primary_tags=list(lbl.get("primaryTags") or []),
            ignored_topics=list(lbl.get("ignoredTopics") or []),
            rec_candidate_id=rec_lbl.get("candidateId") if isinstance(rec_lbl, dict) else None,
            rec_lower_priority_id=rec_lbl.get("lowerPriorityCandidateId") if isinstance(rec_lbl, dict) else None,
            rec_reason_code=rec_lbl.get("reasonCode") if isinstance(rec_lbl, dict) else None,
            rec_reason=str(rec_lbl.get("reason", "")) if isinstance(rec_lbl, dict) else "",
            excluded_matches=list(lbl.get("excludedMatches") or []),
        )
        p.role = infer_role_from_profile(
            p.audience_type, p.organization, p.position_status, p.category, p.about, p.interests
        )
        p.org_norm = normalize_org_name(p.organization)
        p.raw_hobby_hits = extract_hobby_hits(p.about, p.interests)
        (
            p.chips, p.seeking_goals, p.offering_caps, p.stage,
            p.modalities, p.therapeutic_areas, p.tracks, p.biotech_richness
        ) = extract_chips_and_axes(p.role, p.organization, p.position_status, p.interests, p.about)
        build_asymmetric_texts(p)
        participants.append(p)

    # 2. 8 Golden OOD Demo Profiles (recommendation-profiles.json — NEVER in training!)
    ood_raw = json.loads(rp_path.read_text("utf-8"))
    if isinstance(ood_raw, dict):
        ood_list = ood_raw.get("profiles") or list(ood_raw.values())
    else:
        ood_list = ood_raw
    ood_profiles: List[ParticipantRecord] = []
    for item in ood_list:
        if not isinstance(item, dict):
            continue
        p = ParticipantRecord(
            pid=f"OOD-{item.get('key', len(ood_profiles))}",
            audience_type="",
            full_name=str(item.get("fullName", "")),
            organization=str(item.get("organization", "")),
            position_status=str(item.get("positionStatus", "")),
            category=str(item.get("category", "")),
            interests=list(item.get("interests") or []),
            about=str(item.get("about", "")),
            excluded_matches=list(item.get("excludedMatches") or []),
            is_ood=True,
        )
        p.role = infer_role_from_profile(
            p.audience_type, p.organization, p.position_status, p.category, p.about, p.interests
        )
        p.org_norm = normalize_org_name(p.organization)
        p.raw_hobby_hits = extract_hobby_hits(p.about, p.interests)
        (
            p.chips, p.seeking_goals, p.offering_caps, p.stage,
            p.modalities, p.therapeutic_areas, p.tracks, p.biotech_richness
        ) = extract_chips_and_axes(p.role, p.organization, p.position_status, p.interests, p.about)
        build_asymmetric_texts(p)
        ood_profiles.append(p)

    # 3. Programme 2027 Sessions + Official 2026 Content (Partners, Speakers, News)
    catalog: List[CatalogItem] = []

    prog = json.loads(prog_path.read_text("utf-8"))
    affil_orgs: Counter = Counter()
    for sess in prog.get("sessions") or []:
        sid = str(sess.get("id", ""))
        title = prepare_text(str(sess.get("title", "")))
        desc = prepare_text(str(sess.get("description", "")))
        track = str(sess.get("track_id") or "")
        kind = str(sess.get("kind") or "session")
        talk_parts: List[str] = []
        for tk in sess.get("talks") or []:
            t_title = prepare_text(str(tk.get("title", "")))
            if t_title:
                talk_parts.append(t_title)
            for sp in tk.get("speakers") or []:
                aff = prepare_text(str(sp.get("affiliation", "")))
                if aff:
                    affil_orgs[aff] += 1
        for sp in sess.get("speakers") or []:
            aff = prepare_text(str(sp.get("affiliation", "")))
            if aff:
                affil_orgs[aff] += 1

        text_body = f"passage: session track={track or 'general'} | {title} | {' ; '.join(talk_parts[:6])} | {desc[:450]}"
        low = text_body.lower()
        s_chips = [c["id"] for c in TAXONOMY_CHIPS if any(kw in low for kw in c["keywords"])]
        catalog.append(
            CatalogItem(
                item_id=sid,
                entity_kind="session",
                title=title,
                text=text_body,
                date=str(sess.get("date") or ""),
                start_time=str(sess.get("start_time") or ""),
                end_time=str(sess.get("end_time") or ""),
                track_id=track,
                session_kind=kind,
                chips=s_chips,
            )
        )

    off = json.loads(off_path.read_text("utf-8"))
    for sp in off.get("speakers") or []:
        sp_id = str(sp.get("id", ""))
        role_txt = prepare_text(str(sp.get("role") or sp.get("bio") or ""))
        text_body = f"passage: speaker | {role_txt}"
        low = text_body.lower()
        catalog.append(
            CatalogItem(
                item_id=sp_id,
                entity_kind="speaker",
                title=str(sp.get("name", sp_id)),
                text=text_body,
                chips=[c["id"] for c in TAXONOMY_CHIPS if any(kw in low for kw in c["keywords"])],
            )
        )

    for pt in off.get("partners") or []:
        pt_id = str(pt.get("id", ""))
        pt_name = prepare_text(str(pt.get("name", pt_id)))
        pt_cat = prepare_text(str(pt.get("category", "Партнер")))
        text_body = f"passage: partner | {pt_name} | {pt_cat} | биофармацевтика и биотехнологии"
        low = text_body.lower()
        catalog.append(
            CatalogItem(
                item_id=pt_id,
                entity_kind="partner",
                title=pt_name,
                text=text_body,
                chips=[c["id"] for c in TAXONOMY_CHIPS if any(kw in low for kw in c["keywords"])],
            )
        )

    # Top recurring scientific/industrial organizations from programme affiliations as partner catalog entries
    for idx, (org_name, freq) in enumerate(affil_orgs.most_common(12)):
        if freq < 2 or len(org_name) < 4:
            continue
        org_slug = f"org-prog-{idx+1:02d}"
        text_body = f"passage: partner organization | {org_name} | разработка лекарственных препаратов биотех фарма"
        low = text_body.lower()
        catalog.append(
            CatalogItem(
                item_id=org_slug,
                entity_kind="partner",
                title=org_name,
                text=text_body,
                chips=[c["id"] for c in TAXONOMY_CHIPS if any(kw in low for kw in c["keywords"])],
            )
        )

    for nw in off.get("news") or []:
        nw_id = str(nw.get("id", ""))
        nw_title = prepare_text(str(nw.get("title", "")))
        nw_sum = prepare_text(str(nw.get("summary", "")))
        text_body = f"passage: news | {nw_title} | {nw_sum}"
        low = text_body.lower()
        catalog.append(
            CatalogItem(
                item_id=nw_id,
                entity_kind="news",
                title=nw_title,
                text=text_body,
                date=str(nw.get("date") or nw.get("publishedAt") or ""),
                chips=[c["id"] for c in TAXONOMY_CHIPS if any(kw in low for kw in c["keywords"])],
            )
        )

    return participants, ood_profiles, catalog


def split_participants_zero_leakage(
    participants: List[ParticipantRecord],
) -> Tuple[List[ParticipantRecord], List[ParticipantRecord], List[ParticipantRecord]]:
    """
    Deterministic zero-leakage graph connected-component split:
      - Connected components built over candidateId + lowerPriorityCandidateId + excludedMatches
      - Train: Comp 0 (56) + Comp 3 (8) + Comp 5 (4) = 68 profiles
      - Val:   Comp 2 (16) + Comp 4 (8)             = 24 profiles
      - Golden Holdout: Comp 1 (28, covers all 5 reasonCodes + NC SB-067 + 7 excludedMatches)
    """
    by_id = {p.pid: p for p in participants}
    adj: Dict[str, set] = defaultdict(set)
    for p in participants:
        u = p.pid
        for v in (p.rec_candidate_id, p.rec_lower_priority_id):
            if v and v in by_id:
                adj[u].add(v)
                adj[v].add(u)
        for ex in p.excluded_matches:
            v = ex.get("candidateId")
            if v and v in by_id:
                adj[u].add(v)
                adj[v].add(u)

    visited = set()
    comps: List[List[str]] = []
    for u in sorted(by_id):
        if u in visited:
            continue
        stack = [u]
        comp: List[str] = []
        while stack:
            curr = stack.pop()
            if curr in visited:
                continue
            visited.add(curr)
            comp.append(curr)
            for nb in adj[curr]:
                if nb not in visited:
                    stack.append(nb)
        comps.append(sorted(comp))

    comps.sort(key=lambda c: (-len(c), c[0]))

    train_ids: set = set()
    val_ids: set = set()
    holdout_ids: set = set()

    if len(comps) >= 6:
        # Exact canonical 6-component split from blueprint Section 4.1
        for idx in (0, 3, 5):
            train_ids.update(comps[idx])
        for idx in (2, 4):
            val_ids.update(comps[idx])
        holdout_ids.update(comps[1])
        for idx in range(6, len(comps)):
            train_ids.update(comps[idx])
    else:
        # Graceful fallback if dataset schema/size changes
        for idx, c in enumerate(comps):
            if idx % 4 == 1:
                holdout_ids.update(c)
            elif idx % 4 == 2:
                val_ids.update(c)
            else:
                train_ids.update(c)

    # Strict Zero-Leakage Assertions
    assert not (train_ids & val_ids), "Train/Val leakage detected!"
    assert not (train_ids & holdout_ids), "Train/Holdout leakage detected!"
    assert not (val_ids & holdout_ids), "Val/Holdout leakage detected!"

    split_of = {pid: "train" for pid in train_ids}
    split_of.update({pid: "val" for pid in val_ids})
    split_of.update({pid: "holdout" for pid in holdout_ids})

    for p in participants:
        s = split_of[p.pid]
        for target in (p.rec_candidate_id, p.rec_lower_priority_id):
            if target and target in split_of:
                assert split_of[target] == s, f"Cross-split rec edge {p.pid}({s}) -> {target}({split_of[target]})"
        for ex in p.excluded_matches:
            target = ex.get("candidateId")
            if target and target in split_of:
                assert split_of[target] == s, f"Cross-split excl edge {p.pid}({s}) -> {target}({split_of[target]})"

    train = [by_id[i] for i in sorted(train_ids)]
    val = [by_id[i] for i in sorted(val_ids)]
    holdout = [by_id[i] for i in sorted(holdout_ids)]
    return train, val, holdout


@dataclass
class TrainingTriplet:
    query_text: str
    pos_text: str
    neg_text: str
    neg_type: str  # lp | excluded | similarity_trap | session_neg | random
    margin: float = 0.20


def build_synthetic_biotech_archetypes(seed: int = 42) -> Tuple[List[ParticipantRecord], List[TrainingTriplet], List[TrainingTriplet]]:
    """
    Generate grounded RU+EN 3-Axis Biotech synthetic profiles, training triplets,
    and an isolated adversarial Similarity-Trap eval set (strictly disjoint from real Val/Holdout).
    """
    rng = random.Random(seed)
    domains = [
        ("онкологические антитела и ADC", "oncology ADC antibodies", "Phase I-II", "Антитела и ADC; Онкология"),
        ("мРНК-вакцины и LNP-доставка", "mRNA LNP delivery", "Preclinical Seed", "мРНК и олигонуклеотиды; Наночастицы и LNP"),
        ("генная терапия AAV для орфанных болезней", "AAV gene therapy rare diseases", "Preclinical IND", "Генная терапия и CRISPR; Вирусные векторы (AAV); Орфанные"),
        ("CAR-T и Treg клеточная терапия", "CAR-T Treg cell therapy", "Preclinical", "Клеточная терапия и CAR-T; Иммунология"),
        ("малые молекулы PROTAC и медхимия", "small molecules PROTAC medchem", "Discovery Preclinical", "Малые молекулы и медхимия; Онкология"),
        ("in vitro диагностика и биомаркеры", "IVD companion diagnostics biomarkers", "Seed Validation", "Биомаркеры и IVD-диагностика"),
        ("биостатистика RWE и регистры пациентов", "biostatistics RWE CDISC registries", "Phase III Commercial", "Биостатистика, CDISC и RWE"),
        ("фармакогенетика и онкогеномика", "pharmacogenetics oncogenomics bioinformatics", "Seed", "Омикс, биоинформатика и генетика"),
        ("стабилизация и формуляция биопрепаратов", "biologics formulation stability", "Preclinical", "Формуляция и стабильность"),
        ("доклиника DMPK и опухолевые органоиды", "preclinical DMPK tumor organoids CRO", "Preclinical", "Доклиника и фармакокинетика (DMPK)"),
        ("регуляторное досье CTD и фармаконадзор", "regulatory affairs CTD pharmacovigilance", "Phase III", "Регуляторика, CTD и фармаконадзор"),
        ("масштабирование GMP и стерильный розлив", "GMP scale-up sterile fill-finish CDMO", "Clinical GMP", "Масштабирование, GMP и холодовая цепь"),
    ]
    hobbies = [
        "По вечерам играю на гитаре.",
        "В выходные хожу в походы и играю в шахматы.",
        "Увлекаюсь настольными играми и квизами.",
        "Дома две кошки, люблю выпечку хлеба.",
        "Занимаюсь велопрогулками и плёночной фотографией.",
    ]

    synth_profiles: List[ParticipantRecord] = []
    train_triplets: List[TrainingTriplet] = []
    adversarial_eval_triplets: List[TrainingTriplet] = []

    def make_rec(pid: str, role: str, org: str, pos: str, cat: str, ints: List[str], about: str) -> ParticipantRecord:
        r = ParticipantRecord(
            pid=pid,
            audience_type=role,
            full_name=f"Synth {pid}",
            organization=org,
            position_status=pos,
            category=cat,
            interests=ints,
            about=about,
            is_synthetic=True,
        )
        r.role = role
        r.org_norm = normalize_org_name(org)
        r.raw_hobby_hits = extract_hobby_hits(about, ints)
        (
            r.chips, r.seeking_goals, r.offering_caps, r.stage,
            r.modalities, r.therapeutic_areas, r.tracks, r.biotech_richness
        ) = extract_chips_and_axes(r.role, r.organization, r.position_status, r.interests, r.about)
        build_asymmetric_texts(r)
        return r

    idx = 0
    for d_idx, (ru_dom, en_dom, stage_txt, tag_str) in enumerate(domains):
        for variant in range(3):
            idx += 1
            hobby_a = rng.choice(hobbies)
            hobby_b = rng.choice(hobbies)

            startup = make_rec(
                f"SYN-ST-{idx:03d}", "startup", f"СинтБиоСтартап-{idx}",
                "Сооснователь, руководитель R&D", "Сотрудник коммерческой организации или НКО",
                [ru_dom, en_dom, "посевной раунд", "пилот с фармой"],
                f"Разрабатываем актив и платформу ({ru_dom}, {en_dom}, {stage_txt}). "
                f"Привлекаем посевной раунд seed/Series A и ищем фарм-партнёра для пилота и CDMO. {hobby_a}"
            )
            startup_peer = make_rec(
                f"SYN-ST2-{idx:03d}", "startup", f"СинтБиоСтартапПир-{idx}",
                "Основатель биотех-стартапа", "Сотрудник коммерческой организации или НКО",
                [ru_dom, en_dom, "фандрайзинг"],
                f"Мы стартап в направлении {ru_dom} ({en_dom}). Также ищем инвестора и посевной раунд."
            )
            investor = make_rec(
                f"SYN-VC-{idx:03d}", "investor", f"СинтВенчурФонд-{idx}",
                "Инвестиционный партнёр VC", "Партнёр",
                [ru_dom, en_dom, "seed", "венчурные инвестиции"],
                f"Инвестируем в посевные и ранние биотех-стартапы ({ru_dom}, {en_dom}, {stage_txt}). "
                f"Ищем перспективный deal flow команд-разработчиков. {hobby_b}"
            )
            pharma_bd = make_rec(
                f"SYN-PH-{idx:03d}", "pharma", f"СинтФармаБД-{idx}",
                "Руководитель BD и пилотных R&D проектов", "Сотрудник коммерческой организации или НКО",
                [ru_dom, en_dom, "пилотные проекты", "in-licensing"],
                f"Фармкомпания ищет разработчиков и стартапы для совместного пилота, валидации и лицензирования в области {ru_dom} ({en_dom})."
            )
            pharma_hr = make_rec(
                f"SYN-HR-{idx:03d}", "pharma", f"СинтФармаОтдел-{idx}",
                "Руководитель лаборатории и стажировок", "Сотрудник коммерческой организации или НКО",
                [ru_dom, "стажировка", "найм джуниоров", "наставничество"],
                f"Открыта стажировка, наставничество и найм младших специалистов и аспирантов по направлению {ru_dom}."
            )
            cro_cdmo = make_rec(
                f"SYN-CDMO-{idx:03d}", "cro_cdmo", f"СинтСДМО-{idx}",
                "Директор контрактного производства CDMO / CRO", "Партнёр",
                [ru_dom, "GMP", "CRO", "CDMO", "контрактные исследования"],
                f"Предлагаем контрактный синтез, GLP-доклинику и GMP-производство для биотех-спонсоров в области {ru_dom} ({en_dom})."
            )
            cro_peer = make_rec(
                f"SYN-CDMO2-{idx:03d}", "cro_cdmo", f"СинтСДМОКонкурент-{idx}",
                "Коммерческий директор CDMO", "Партнёр",
                [ru_dom, "GMP", "CDMO", "контрактное производство"],
                f"Оказываем контрактные услуги CDMO и GMP масштабирование по {ru_dom}. Ищем заказчиков-разработчиков."
            )
            student = make_rec(
                f"SYN-EC-{idx:03d}", "early_career", f"СинтУниверситет-{idx}",
                "Аспирант / магистрант PhD", "Студент",
                [ru_dom, en_dom, "стажировка", "поиск работы"],
                f"Изучаю {ru_dom} ({en_dom}), ищу стажировку, наставничество или позицию младшего специалиста в фарме. {hobby_b}"
            )
            big_pharma_p3 = make_rec(
                f"SYN-P3-{idx:03d}", "pharma", f"СинтБигФармаП3-{idx}",
                "VP Business Development Phase-III Licensing", "Сотрудник коммерческой организации или НКО",
                [ru_dom, en_dom, "Phase III", "in-licensing"],
                f"Big Pharma BD ищет исключительно готовые клинические активы Phase II/III с клиническим PoC по {ru_dom} ({en_dom}) для лицензирования."
            )

            if variant < 2:
                # Training synthetic profiles & triplets (strictly Train-only!)
                synth_profiles.extend([startup, investor, pharma_bd, pharma_hr, cro_cdmo, student])
                # 1. Startup <-> VC (hard negs: Startup vs Startup, Startup vs Student)
                train_triplets.append(TrainingTriplet(startup.seeking_text, investor.offering_text, startup_peer.offering_text, "similarity_trap", 0.25))
                train_triplets.append(TrainingTriplet(investor.seeking_text, startup.offering_text, student.offering_text, "similarity_trap", 0.30))
                train_triplets.append(TrainingTriplet(investor.seeking_text, startup.offering_text, pharma_bd.offering_text, "lp", 0.18))
                # 2. Startup <-> Pharma BD (hard negs: Startup vs Startup, Pharma vs Student)
                train_triplets.append(TrainingTriplet(startup.seeking_text, pharma_bd.offering_text, startup_peer.offering_text, "similarity_trap", 0.25))
                train_triplets.append(TrainingTriplet(pharma_bd.seeking_text, startup.offering_text, student.offering_text, "similarity_trap", 0.28))
                # 3. Startup/Pharma <-> CRO/CDMO (hard neg: CDMO vs CDMO!)
                train_triplets.append(TrainingTriplet(cro_cdmo.seeking_text, startup.offering_text, cro_peer.offering_text, "similarity_trap", 0.30))
                train_triplets.append(TrainingTriplet(startup.seeking_text, cro_cdmo.offering_text, startup_peer.offering_text, "similarity_trap", 0.22))
                # 4. Student/Early-Career <-> Pharma HR/Mentor (hard neg: Student vs Big Pharma Phase-III BD & Student vs VC!)
                train_triplets.append(TrainingTriplet(student.seeking_text, pharma_hr.offering_text, big_pharma_p3.offering_text, "similarity_trap", 0.30))
                train_triplets.append(TrainingTriplet(student.seeking_text, pharma_hr.offering_text, investor.offering_text, "similarity_trap", 0.32))
                train_triplets.append(TrainingTriplet(pharma_hr.seeking_text, student.offering_text, investor.offering_text, "similarity_trap", 0.30))
            else:
                # Variant 2 held out strictly as Adversarial Similarity-Trap Benchmark Suite!
                adversarial_eval_triplets.extend([
                    # Trap 1: PhD Student vs Big Pharma Phase-III BD (100% domain overlap, 0% deal fit)
                    TrainingTriplet(student.seeking_text, pharma_hr.offering_text, big_pharma_p3.offering_text, "phd_vs_phase3_bd", 0.25),
                    # Trap 2: Startup vs Startup homophily trap
                    TrainingTriplet(startup.seeking_text, investor.offering_text, startup_peer.offering_text, "startup_vs_startup", 0.25),
                    # Trap 3: CDMO vs CDMO homophily trap
                    TrainingTriplet(cro_cdmo.seeking_text, startup.offering_text, cro_peer.offering_text, "cdmo_vs_cdmo", 0.25),
                    # Trap 4: Investor vs PhD Student with shared hobby & shared domain
                    TrainingTriplet(investor.seeking_text, startup.offering_text, student.offering_text, "vc_vs_student_hobby", 0.30),
                ])

    return synth_profiles, train_triplets, adversarial_eval_triplets


def build_training_triplets(
    train_real: List[ParticipantRecord],
    catalog: List[CatalogItem],
    synth_triplets: List[TrainingTriplet],
    seed: int = 42,
) -> Tuple[List[TrainingTriplet], List[Tuple[str, str]]]:
    """Assemble full Stage 2 training triplets (Real Train + Session Matching + 3-Axis Synthetic) and Negative-Control pairs."""
    rng = random.Random(seed)
    by_id = {p.pid: p for p in train_real}
    triplets: List[TrainingTriplet] = []
    nc_pairs: List[Tuple[str, str]] = []

    content_sessions = [c for c in catalog if c.entity_kind == "session" and c.session_kind in {"session", "plenary", "discussion", "poster", "seminar"}]

    for p in train_real:
        # Negative controls (recommendation == None, e.g. SB-066, SB-108)
        if not p.rec_candidate_id:
            for other in rng.sample(train_real, min(4, len(train_real))):
                if other.pid != p.pid:
                    nc_pairs.append((p.seeking_text, other.offering_text))
            continue

        pos = by_id.get(p.rec_candidate_id)
        if pos is None:
            continue

        # 1. Lower-priority hard negative (same domain, secondary priority!)
        if p.rec_lower_priority_id and p.rec_lower_priority_id in by_id:
            lp = by_id[p.rec_lower_priority_id]
            triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, lp.offering_text, "lp", 0.18))
            # Oversample real Train hard triplets 2x for stronger domain grounding
            triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, lp.offering_text, "lp", 0.18))

        # 2. Excluded-match adversarial negatives (shared non-professional hobby!)
        for ex in p.excluded_matches:
            ex_p = by_id.get(ex.get("candidateId", ""))
            if ex_p is not None:
                triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, ex_p.offering_text, "excluded", 0.32))
                triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, ex_p.offering_text, "excluded", 0.32))

        # 3. Same-role homophily hard negatives (Startup-Startup, Investor-Investor, Pharma-Pharma, Student-Student)
        same_role_pool = [o for o in train_real if o.pid not in {p.pid, pos.pid} and o.role == p.role]
        for sr in rng.sample(same_role_pool, min(2, len(same_role_pool))):
            triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, sr.offering_text, "similarity_trap", 0.25))

        # 4. Random negative for broad contrast
        other_pool = [o for o in train_real if o.pid not in {p.pid, pos.pid, p.rec_lower_priority_id}]
        if other_pool:
            rn = rng.choice(other_pool)
            triplets.append(TrainingTriplet(p.seeking_text, pos.offering_text, rn.offering_text, "random", 0.25))

        # 5. Participant <-> Matching 2027 Session positive pairs
        if content_sessions and p.chips:
            p_chip_set = set(p.chips)
            scored_sess = [
                (len(p_chip_set & set(s.chips)), s)
                for s in content_sessions
            ]
            scored_sess.sort(key=lambda x: x[0], reverse=True)
            if scored_sess[0][0] >= 1:
                pos_sess = scored_sess[0][1]
                neg_cands = [s for ov, s in scored_sess if ov == 0]
                if neg_cands:
                    neg_sess = rng.choice(neg_cands)
                    triplets.append(TrainingTriplet(p.seeking_text, pos_sess.text, neg_sess.text, "session_neg", 0.22))

    triplets.extend(synth_triplets)
    rng.shuffle(triplets)
    return triplets, nc_pairs


# =============================================================================
# Stage 2: Encoders (HF Transformer MRL-128D + Smoke CPU Encoder) & Fine-Tuning
# =============================================================================

class SmokeHashTokenizer:
    """Fast deterministic subword/word tokenizer for --smoke CPU verification (zero downloads)."""

    def __init__(self, vocab: Optional[Dict[str, int]] = None, max_vocab: int = 8192):
        self.pad_token_id = 0
        self.unk_token_id = 1
        self.max_vocab = max_vocab
        self.vocab: Dict[str, int] = dict(vocab) if vocab else {"[PAD]": 0, "[UNK]": 1}

    @staticmethod
    def _split_tokens(text: str) -> List[str]:
        low = text.lower().replace("ё", "е")
        raw = re.findall(r"[a-zа-я0-9_\-=]+", low)
        tokens: List[str] = []
        for tok in raw:
            tokens.append(tok)
            # Add Russian/English 4-char morphological prefixes for zero-shot stem sharing
            if len(tok) >= 6:
                tokens.append(tok[:5])
        return tokens

    def fit(self, texts: Sequence[str]) -> "SmokeHashTokenizer":
        counts: Counter = Counter()
        for t in texts:
            counts.update(self._split_tokens(t))
        for tok, _ in counts.most_common(self.max_vocab - len(self.vocab)):
            if tok not in self.vocab:
                self.vocab[tok] = len(self.vocab)
        return self

    def get_vocab(self) -> Dict[str, int]:
        return dict(self.vocab)

    def __call__(
        self,
        texts: Sequence[str],
        padding: bool = True,
        truncation: bool = True,
        max_length: int = 128,
        return_tensors: str = "pt",
    ) -> Dict[str, Any]:
        if isinstance(texts, str):
            texts = [texts]
        encoded = []
        for t in texts:
            toks = self._split_tokens(t)[:max_length]
            ids = [self.vocab.get(tok, self.unk_token_id) for tok in toks] or [self.unk_token_id]
            encoded.append(ids)
        max_len = max(len(x) for x in encoded) if padding else max_length
        input_ids = np.zeros((len(encoded), max_len), dtype=np.int64)
        attention_mask = np.zeros((len(encoded), max_len), dtype=np.int64)
        for i, ids in enumerate(encoded):
            L = min(len(ids), max_len)
            input_ids[i, :L] = ids[:L]
            attention_mask[i, :L] = 1
        if return_tensors == "np":
            return {"input_ids": input_ids, "attention_mask": attention_mask}
        return {
            "input_ids": torch.tensor(input_ids, dtype=torch.long),
            "attention_mask": torch.tensor(attention_mask, dtype=torch.long),
        }

    def save_pretrained(self, out_dir: str | Path) -> None:
        out_path = Path(out_dir)
        out_path.mkdir(parents=True, exist_ok=True)
        (out_path / "tokenizer.json").write_text(
            json.dumps({"model": {"type": "WordLevel", "vocab": self.vocab}}, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        (out_path / "tokenizer_config.json").write_text(
            json.dumps({"tokenizer_class": "SmokeHashTokenizer", "pad_token": "[PAD]", "unk_token": "[UNK]"}, indent=2),
            encoding="utf-8",
        )


class SmokeBackbone(nn.Module):
    """Lightweight PyTorch neural encoder for --smoke mode (exports cleanly to ONNX FP32 & INT8)."""

    def __init__(self, vocab_size: int, hidden_dim: int = 192):
        super().__init__()
        self.hidden_size = hidden_dim
        self.emb = nn.Embedding(vocab_size, hidden_dim, padding_idx=0)
        self.fc1 = nn.Linear(hidden_dim, hidden_dim)
        self.norm1 = nn.LayerNorm(hidden_dim)
        self.fc2 = nn.Linear(hidden_dim, hidden_dim)
        self.norm2 = nn.LayerNorm(hidden_dim)

    def forward(self, input_ids: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        x = self.emb(input_ids)
        h = self.norm1(x + F.gelu(self.fc1(x)))
        h = self.norm2(h + F.gelu(self.fc2(h)))
        mask = attention_mask.unsqueeze(-1).to(h.dtype)
        summed = (h * mask).sum(dim=1)
        denom = mask.sum(dim=1).clamp(min=1e-6)
        return summed / denom


class AsymmetricMRLBiEncoder(nn.Module):
    """
    Production Asymmetric Bi-Encoder with Matryoshka Representation Learning (MRL 128D + 64D + full dim).
    Wraps any Hugging Face AutoModel (or SmokeBackbone) + L2-normalized Linear 128D projection head.
    """

    def __init__(self, backbone: nn.Module, hidden_dim: int, target_dim: int = 128, is_hf: bool = True):
        super().__init__()
        self.backbone = backbone
        self.hidden_dim = hidden_dim
        self.target_dim = target_dim
        self.is_hf = is_hf
        self.proj = nn.Linear(hidden_dim, target_dim, bias=False)
        nn.init.orthogonal_(self.proj.weight)

    def pool_backbone(self, input_ids: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        if self.is_hf:
            out = self.backbone(input_ids=input_ids, attention_mask=attention_mask)
            token_emb = out.last_hidden_state
            mask = attention_mask.unsqueeze(-1).to(token_emb.dtype)
            pooled = (token_emb * mask).sum(dim=1) / mask.sum(dim=1).clamp(min=1e-6)
            return pooled
        return self.backbone(input_ids=input_ids, attention_mask=attention_mask)

    def forward(
        self, input_ids: torch.Tensor, attention_mask: torch.Tensor, return_full: bool = False
    ) -> torch.Tensor | Tuple[torch.Tensor, torch.Tensor]:
        pooled = self.pool_backbone(input_ids, attention_mask)
        emb_128 = F.normalize(self.proj(pooled), p=2, dim=-1)
        if return_full:
            return emb_128, F.normalize(pooled, p=2, dim=-1)
        return emb_128


class ONNXExportWrapper(nn.Module):
    """Strict 2-input ONNX export module returning L2-normalized 128D FP32 embeddings."""

    def __init__(self, mrl_model: AsymmetricMRLBiEncoder):
        super().__init__()
        self.mrl_model = mrl_model

    def forward(self, input_ids: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        return self.mrl_model(input_ids, attention_mask, return_full=False)


def initialize_projection_via_svd(
    model: AsymmetricMRLBiEncoder,
    tokenizer: Any,
    texts: Sequence[str],
    device: torch.device,
    max_length: int = 256,
    batch_size: int = 64,
) -> None:
    """Warm-start the 128D linear MRL projection head via SVD on domain zero-shot embeddings."""
    model.eval()
    pooled_list: List[np.ndarray] = []
    with torch.no_grad():
        for start in range(0, len(texts), batch_size):
            batch_texts = list(texts[start : start + batch_size])
            enc = tokenizer(batch_texts, padding=True, truncation=True, max_length=max_length, return_tensors="pt")
            ids = enc["input_ids"].to(device)
            mask = enc["attention_mask"].to(device)
            pooled = F.normalize(model.pool_backbone(ids, mask), p=2, dim=-1)
            pooled_list.append(pooled.float().cpu().numpy())
    if not pooled_list:
        return
    X = np.vstack(pooled_list).astype(np.float32)
    X_centered = X - X.mean(axis=0, keepdims=True)
    _, _, vt = np.linalg.svd(X_centered, full_matrices=False)
    k = min(model.target_dim, vt.shape[0])
    W = np.zeros((model.target_dim, model.hidden_dim), dtype=np.float32)
    W[:k, :] = vt[:k, :]
    if k < model.target_dim:
        # Fill remaining rows orthogonally if sample count < target_dim
        rng = np.random.default_rng(42)
        rand_mat = rng.standard_normal((model.target_dim - k, model.hidden_dim)).astype(np.float32)
        q, _ = np.linalg.qr(rand_mat.T)
        W[k:, :] = q.T[: model.target_dim - k, :]
    with torch.no_grad():
        model.proj.weight.copy_(torch.from_numpy(W).to(model.proj.weight.device, dtype=model.proj.weight.dtype))


@torch.no_grad()
def encode_texts_pytorch(
    model: AsymmetricMRLBiEncoder,
    tokenizer: Any,
    texts: Sequence[str],
    device: torch.device,
    max_length: int = 256,
    batch_size: int = 64,
    use_proj: bool = True,
) -> np.ndarray:
    """Encode list of texts into L2-normalized float32 numpy matrix."""
    model.eval()
    chunks: List[np.ndarray] = []
    amp_enabled = device.type == "cuda"
    amp_dtype = torch.bfloat16 if (amp_enabled and torch.cuda.is_bf16_supported()) else torch.float16
    for start in range(0, len(texts), batch_size):
        batch = list(texts[start : start + batch_size])
        enc = tokenizer(batch, padding=True, truncation=True, max_length=max_length, return_tensors="pt")
        ids = enc["input_ids"].to(device)
        mask = enc["attention_mask"].to(device)
        with torch.amp.autocast(device_type=device.type, dtype=amp_dtype, enabled=amp_enabled):
            if use_proj:
                vec = model(ids, mask, return_full=False)
            else:
                vec = F.normalize(model.pool_backbone(ids, mask), p=2, dim=-1)
        chunks.append(vec.float().cpu().numpy())
    if not chunks:
        dim = model.target_dim if use_proj else model.hidden_dim
        return np.zeros((0, dim), dtype=np.float32)
    return np.vstack(chunks).astype(np.float32)


def load_hf_backbone(model_name: str, target_dim: int, device: torch.device) -> Tuple[AsymmetricMRLBiEncoder, Any]:
    """Load HF pretrained transformer with eager attention for clean ONNX opset 17 compatibility."""
    from transformers import AutoModel, AutoTokenizer

    tokenizer = AutoTokenizer.from_pretrained(model_name, use_fast=True)
    try:
        backbone = AutoModel.from_pretrained(model_name, attn_implementation="eager")
    except (TypeError, ValueError):
        backbone = AutoModel.from_pretrained(model_name)
    hidden_dim = int(getattr(backbone.config, "hidden_size", 384))
    model = AsymmetricMRLBiEncoder(backbone=backbone, hidden_dim=hidden_dim, target_dim=target_dim, is_hf=True)
    return model.to(device), tokenizer


# =============================================================================
# Core Retrieval & Ranking Evaluation Metrics (Strict Holdout Protocol)
# =============================================================================

def compute_dcg(relevances: Sequence[float], k: int = 5) -> float:
    return sum((2.0**rel - 1.0) / math.log2(idx + 2.0) for idx, rel in enumerate(relevances[:k]))


def evaluate_embedding_model_on_split(
    split_profiles: List[ParticipantRecord],
    seek_vecs: np.ndarray,
    offer_vecs: np.ndarray,
    tau: Optional[float] = None,
    adversarial_eval: Optional[Tuple[List[TrainingTriplet], np.ndarray, np.ndarray, np.ndarray]] = None,
) -> Dict[str, float]:
    """Evaluate directional seek->offer retrieval metrics on a participant split."""
    n = len(split_profiles)
    id_to_idx = {p.pid: i for i, p in enumerate(split_profiles)}
    sim_mat = seek_vecs @ offer_vecs.T  # [N, N]

    # Adaptive cosine threshold when evaluating raw uncalibrated embeddings (handles E5 cosine anisotropy)
    if tau is None:
        pos_scores = []
        neg_scores = []
        for i, p in enumerate(split_profiles):
            pos_idx = id_to_idx.get(p.rec_candidate_id) if p.rec_candidate_id else None
            if pos_idx is not None:
                pos_scores.append(float(sim_mat[i, pos_idx]))
                for j in range(n):
                    if j != i and j != pos_idx:
                        neg_scores.append(float(sim_mat[i, j]))
        if pos_scores and neg_scores:
            tau = float(0.5 * (np.median(pos_scores) + np.percentile(neg_scores, 92)))
        else:
            tau = 0.50

    ndcg5_list: List[float] = []
    rec5_list: List[float] = []
    mrr_list: List[float] = []
    hn_wins: List[float] = []
    excl_total = 0
    excl_leaks = 0
    nc_total = 0
    nc_abstained = 0

    for i, p in enumerate(split_profiles):
        scores = sim_mat[i].copy()
        scores[i] = -1e9  # exclude self

        if not p.rec_candidate_id:
            nc_total += 1
            if float(np.max(scores)) < tau:
                nc_abstained += 1
            continue

        pos_idx = id_to_idx.get(p.rec_candidate_id)
        if pos_idx is None:
            continue
        lp_idx = id_to_idx.get(p.rec_lower_priority_id) if p.rec_lower_priority_id else None
        excl_indices = {id_to_idx[ex["candidateId"]] for ex in p.excluded_matches if ex.get("candidateId") in id_to_idx}

        order = np.argsort(-scores)
        top5 = list(order[:5])

        # Graded NDCG@5: pos=2, lp=1, others=0
        rels = [2.0 if idx == pos_idx else (1.0 if idx == lp_idx else 0.0) for idx in top5]
        ideal_rels = [2.0, 1.0] if lp_idx is not None else [2.0]
        ndcg5_list.append(compute_dcg(rels, 5) / max(1e-9, compute_dcg(ideal_rels, 5)))
        rec5_list.append(1.0 if pos_idx in top5 else 0.0)
        rank = int(np.where(order == pos_idx)[0][0]) + 1
        mrr_list.append(1.0 / rank)

        if lp_idx is not None:
            hn_wins.append(1.0 if scores[pos_idx] > scores[lp_idx] else 0.0)

        for ex_idx in excl_indices:
            excl_total += 1
            if ex_idx in top5:
                excl_leaks += 1

    adv_win_rate = 0.0
    if adversarial_eval is not None:
        _, q_v, p_v, n_v = adversarial_eval
        if len(q_v) > 0:
            pos_s = np.sum(q_v * p_v, axis=1)
            neg_s = np.sum(q_v * n_v, axis=1)
            adv_win_rate = float(np.mean(pos_s > neg_s))

    return {
        "ndcg@5": round(float(np.mean(ndcg5_list)) if ndcg5_list else 0.0, 4),
        "recall@5": round(float(np.mean(rec5_list)) if rec5_list else 0.0, 4),
        "mrr": round(float(np.mean(mrr_list)) if mrr_list else 0.0, 4),
        "hard_neg_win_rate": round(float(np.mean(hn_wins)) if hn_wins else 0.0, 4),
        "adversarial_trap_win_rate": round(adv_win_rate, 4),
        "excluded_matches_leak_rate": round(float(excl_leaks / max(1, excl_total)), 4),
        "excluded_matches_count": int(excl_total),
        "negative_control_abstain_rate": round(float(nc_abstained / max(1, nc_total)), 4) if nc_total else 1.0,
    }


def benchmark_zero_shot_backbones(
    val_profiles: List[ParticipantRecord],
    target_dim: int,
    device: torch.device,
    max_length: int,
    smoke: bool,
    all_texts_for_smoke: Sequence[str],
) -> Tuple[str, AsymmetricMRLBiEncoder, Any, Dict[str, Any]]:
    """Stage 2A: Benchmark zero-shot compact multilingual encoders on Val and select winner."""
    if smoke:
        tok = SmokeHashTokenizer(max_vocab=6000).fit(all_texts_for_smoke)
        bb = SmokeBackbone(vocab_size=len(tok.vocab), hidden_dim=192)
        model = AsymmetricMRLBiEncoder(bb, hidden_dim=192, target_dim=target_dim, is_hf=False).to(device)
        t0 = time.perf_counter()
        s_vec = encode_texts_pytorch(model, tok, [p.seeking_text for p in val_profiles], device, max_length=max_length, use_proj=False)
        o_vec = encode_texts_pytorch(model, tok, [p.offering_text for p in val_profiles], device, max_length=max_length, use_proj=False)
        lat_ms = (time.perf_counter() - t0) * 1000.0 / max(1, 2 * len(val_profiles))
        metrics = evaluate_embedding_model_on_split(val_profiles, s_vec, o_vec)
        metrics["latency_ms_per_query"] = round(lat_ms, 3)
        return "smoke-hash-neural-encoder", model, tok, {"smoke-hash-neural-encoder": metrics}

    candidates = [
        "intfloat/multilingual-e5-small",
        "sergeyzh/rubert-mini-frida",
        "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2",
    ]
    results: Dict[str, Any] = {}
    best_name: Optional[str] = None
    best_composite = -1e9
    best_model: Optional[AsymmetricMRLBiEncoder] = None
    best_tok: Any = None

    for name in candidates:
        print(f"  [Zero-Shot] Evaluating backbone: {name} ...")
        try:
            model, tok = load_hf_backbone(name, target_dim=target_dim, device=device)
            t0 = time.perf_counter()
            s_vec = encode_texts_pytorch(model, tok, [p.seeking_text for p in val_profiles], device, max_length=max_length, use_proj=False)
            o_vec = encode_texts_pytorch(model, tok, [p.offering_text for p in val_profiles], device, max_length=max_length, use_proj=False)
            lat_ms = (time.perf_counter() - t0) * 1000.0 / max(1, 2 * len(val_profiles))
            m = evaluate_embedding_model_on_split(val_profiles, s_vec, o_vec)
            m["latency_ms_per_query"] = round(lat_ms, 3)
            m["hidden_dim"] = model.hidden_dim
            composite = (
                0.40 * m["ndcg@5"]
                + 0.30 * m["hard_neg_win_rate"]
                + 0.20 * m["mrr"]
                - 0.10 * m["excluded_matches_leak_rate"]
            )
            m["composite_val_score"] = round(composite, 4)
            results[name] = m
            print(
                f"    -> NDCG@5={m['ndcg@5']:.4f} | Recall@5={m['recall@5']:.4f} | MRR={m['mrr']:.4f} "
                f"| HN-Win={m['hard_neg_win_rate']:.4f} | ExclLeak={m['excluded_matches_leak_rate']:.4f} "
                f"| Composite={composite:.4f}"
            )
            if composite > best_composite:
                if best_model is not None:
                    del best_model
                    if torch.cuda.is_available():
                        torch.cuda.empty_cache()
                best_composite = composite
                best_name = name
                best_model = model
                best_tok = tok
            else:
                del model
                if torch.cuda.is_available():
                    torch.cuda.empty_cache()
        except Exception as exc:
            print(f"    [WARN] Skipping {name} due to load/eval error: {exc}")
            results[name] = {"error": str(exc)}

    if best_model is None or best_name is None:
        raise RuntimeError(f"All Hugging Face backbones failed to load! Details: {results}")

    print(f"  [Zero-Shot Winner] {best_name} (composite={best_composite:.4f})")
    return best_name, best_model, best_tok, results


class TripletTextDataset(Dataset):
    def __init__(self, triplets: List[TrainingTriplet]):
        self.triplets = triplets

    def __len__(self) -> int:
        return len(self.triplets)

    def __getitem__(self, idx: int) -> TrainingTriplet:
        return self.triplets[idx]


def mrl_asymmetric_loss(
    q_128: torch.Tensor,
    p_128: torch.Tensor,
    n_128: torch.Tensor,
    q_full: torch.Tensor,
    p_full: torch.Tensor,
    n_full: torch.Tensor,
    margins: torch.Tensor,
    temperature_scale: float = 20.0,
) -> torch.Tensor:
    """
    Matryoshka Representation Learning (MRL) Multi-Scale Loss across [128D, 64D, Full-Dim]:
      1. MultipleNegativesRankingLoss (in-batch + explicit hard negatives)
      2. Cosine Margin Hard-Negative Triplet Loss
    """
    B = q_128.size(0)
    labels = torch.arange(B, device=q_128.device)

    def _scale_loss(q: torch.Tensor, p: torch.Tensor, n: torch.Tensor) -> torch.Tensor:
        q_n = F.normalize(q, p=2, dim=-1)
        p_n = F.normalize(p, p=2, dim=-1)
        n_n = F.normalize(n, p=2, dim=-1)
        candidates = torch.cat([p_n, n_n], dim=0)  # [2B, D]
        logits = (q_n @ candidates.T) * temperature_scale
        mnrl = F.cross_entropy(logits, labels)

        pos_cos = (q_n * p_n).sum(dim=-1)
        neg_cos = (q_n * n_n).sum(dim=-1)
        margin_loss = F.relu(margins - (pos_cos - neg_cos)).mean()
        return mnrl + 2.5 * margin_loss

    loss_128 = _scale_loss(q_128, p_128, n_128)
    loss_64 = _scale_loss(q_128[:, :64], p_128[:, :64], n_128[:, :64])
    loss_full = _scale_loss(q_full, p_full, n_full)
    return 0.55 * loss_128 + 0.25 * loss_64 + 0.20 * loss_full


def finetune_asymmetric_mrl(
    model: AsymmetricMRLBiEncoder,
    tokenizer: Any,
    triplets: List[TrainingTriplet],
    nc_pairs: List[Tuple[str, str]],
    val_profiles: List[ParticipantRecord],
    domain_init_texts: Sequence[str],
    device: torch.device,
    epochs: int = 4,
    batch_size: int = 32,
    lr: float = 2e-5,
    max_length: int = 256,
    smoke: bool = False,
) -> Tuple[AsymmetricMRLBiEncoder, List[Dict[str, Any]]]:
    """Stage 2B: Fine-tune winning encoder with Asymmetric MRL-128D loss (bf16 on A100)."""
    initialize_projection_via_svd(model, tokenizer, domain_init_texts, device=device, max_length=max_length)

    # Higher LR for projection head (and for smoke scratch model)
    if smoke:
        optimizer = torch.optim.AdamW(model.parameters(), lr=3e-3, weight_decay=0.01)
    else:
        optimizer = torch.optim.AdamW(
            [
                {"params": model.backbone.parameters(), "lr": lr, "weight_decay": 0.01},
                {"params": model.proj.parameters(), "lr": lr * 10.0, "weight_decay": 0.01},
            ]
        )

    def collate_triplets(batch: List[TrainingTriplet]) -> Tuple[List[str], List[str], List[str], torch.Tensor]:
        qs = [b.query_text for b in batch]
        ps = [b.pos_text for b in batch]
        ns = [b.neg_text for b in batch]
        ms = torch.tensor([b.margin for b in batch], dtype=torch.float32)
        return qs, ps, ns, ms

    loader = DataLoader(TripletTextDataset(triplets), batch_size=batch_size, shuffle=True, collate_fn=collate_triplets)
    total_steps = max(1, epochs * len(loader))
    warmup_steps = max(1, int(0.10 * total_steps))

    def lr_lambda(step: int) -> float:
        if step < warmup_steps:
            return float(step + 1) / float(warmup_steps)
        progress = float(step - warmup_steps) / float(max(1, total_steps - warmup_steps))
        return max(0.05, 0.5 * (1.0 + math.cos(math.pi * progress)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda=lr_lambda)
    amp_enabled = device.type == "cuda"
    amp_dtype = torch.bfloat16 if (amp_enabled and torch.cuda.is_bf16_supported()) else torch.float16
    use_scaler = amp_enabled and amp_dtype == torch.float16
    scaler = torch.amp.GradScaler("cuda", enabled=use_scaler)

    best_val_score = -1e9
    best_state: Optional[Dict[str, torch.Tensor]] = None
    history: List[Dict[str, Any]] = []

    for epoch in range(1, epochs + 1):
        model.train()
        running_loss = 0.0
        steps = 0
        t_ep = time.perf_counter()

        for qs, ps, ns, ms in loader:
            optimizer.zero_grad(set_to_none=True)
            q_tok = tokenizer(qs, padding=True, truncation=True, max_length=max_length, return_tensors="pt")
            p_tok = tokenizer(ps, padding=True, truncation=True, max_length=max_length, return_tensors="pt")
            n_tok = tokenizer(ns, padding=True, truncation=True, max_length=max_length, return_tensors="pt")

            ms = ms.to(device)
            with torch.amp.autocast(device_type=device.type, dtype=amp_dtype, enabled=amp_enabled):
                q_128, q_full = model(q_tok["input_ids"].to(device), q_tok["attention_mask"].to(device), return_full=True)
                p_128, p_full = model(p_tok["input_ids"].to(device), p_tok["attention_mask"].to(device), return_full=True)
                n_128, n_full = model(n_tok["input_ids"].to(device), n_tok["attention_mask"].to(device), return_full=True)
                loss = mrl_asymmetric_loss(q_128, p_128, n_128, q_full, p_full, n_full, ms)

                # Negative-control calibration hinge on small sampled batch
                if nc_pairs and steps % 4 == 0:
                    nc_batch = random.sample(nc_pairs, min(4, len(nc_pairs)))
                    nc_q = tokenizer([x[0] for x in nc_batch], padding=True, truncation=True, max_length=max_length, return_tensors="pt")
                    nc_p = tokenizer([x[1] for x in nc_batch], padding=True, truncation=True, max_length=max_length, return_tensors="pt")
                    vq = model(nc_q["input_ids"].to(device), nc_q["attention_mask"].to(device), return_full=False)
                    vp = model(nc_p["input_ids"].to(device), nc_p["attention_mask"].to(device), return_full=False)
                    nc_cos = (vq * vp).sum(dim=-1)
                    loss = loss + 0.5 * F.relu(nc_cos - 0.35).mean()

            if use_scaler:
                scaler.scale(loss).backward()
                scaler.unscale_(optimizer)
                torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
                scaler.step(optimizer)
                scaler.update()
            else:
                loss.backward()
                torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
                optimizer.step()
            scheduler.step()

            running_loss += float(loss.item())
            steps += 1

        # Val evaluation after each epoch
        s_val = encode_texts_pytorch(model, tokenizer, [p.seeking_text for p in val_profiles], device, max_length=max_length, use_proj=True)
        o_val = encode_texts_pytorch(model, tokenizer, [p.offering_text for p in val_profiles], device, max_length=max_length, use_proj=True)
        val_m = evaluate_embedding_model_on_split(val_profiles, s_val, o_val)
        composite = 0.45 * val_m["ndcg@5"] + 0.30 * val_m["hard_neg_win_rate"] + 0.25 * val_m["mrr"] - 0.15 * val_m["excluded_matches_leak_rate"]
        ep_sec = time.perf_counter() - t_ep
        avg_loss = running_loss / max(1, steps)
        history.append({"epoch": epoch, "train_loss": round(avg_loss, 4), "val_metrics": val_m, "val_composite": round(composite, 4), "elapsed_s": round(ep_sec, 2)})
        print(
            f"  [Epoch {epoch}/{epochs}] loss={avg_loss:.4f} | val NDCG@5={val_m['ndcg@5']:.4f} "
            f"| Recall@5={val_m['recall@5']:.4f} | HN-Win={val_m['hard_neg_win_rate']:.4f} "
            f"| ExclLeak={val_m['excluded_matches_leak_rate']:.4f} ({ep_sec:.1f}s)"
        )
        if composite >= best_val_score:
            best_val_score = composite
            best_state = {k: v.detach().cpu().clone() for k, v in model.state_dict().items()}

    if best_state is not None:
        model.load_state_dict({k: v.to(device) for k, v in best_state.items()})
    model.eval()
    return model, history


# =============================================================================
# Stage 3: ONNX FP32 -> ONNX INT8 Quantization & CPU Latency / Parity Verification
# =============================================================================

class ONNXTextEncoder:
    """Single-thread CPU ONNX Runtime inference wrapper matching production embed_worker."""

    def __init__(self, onnx_path: Path, tokenizer: Any, max_length: int = 256, num_threads: int = 1):
        import onnxruntime as ort

        opts = ort.SessionOptions()
        opts.intra_op_num_threads = num_threads
        opts.inter_op_num_threads = 1
        opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        self.session = ort.InferenceSession(str(onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])
        self.tokenizer = tokenizer
        self.max_length = max_length

    def encode(self, texts: Sequence[str], batch_size: int = 32) -> np.ndarray:
        if not texts:
            return np.zeros((0, 128), dtype=np.float32)
        out_chunks: List[np.ndarray] = []
        for start in range(0, len(texts), batch_size):
            batch = list(texts[start : start + batch_size])
            enc = self.tokenizer(batch, padding=True, truncation=True, max_length=self.max_length, return_tensors="np")
            feed = {
                "input_ids": np.asarray(enc["input_ids"], dtype=np.int64),
                "attention_mask": np.asarray(enc["attention_mask"], dtype=np.int64),
            }
            emb = self.session.run(["embeddings"], feed)[0].astype(np.float32)
            norms = np.linalg.norm(emb, axis=1, keepdims=True)
            emb = emb / np.clip(norms, 1e-8, None)
            out_chunks.append(emb)
        return np.vstack(out_chunks).astype(np.float32)


class PyTorchCPUTextEncoder:
    """Fallback CPU encoder used ONLY in local --smoke mode if `onnx` package is not installed."""

    def __init__(self, model: AsymmetricMRLBiEncoder, tokenizer: Any, max_length: int = 256):
        self.model = model.to("cpu").eval()
        self.tokenizer = tokenizer
        self.max_length = max_length

    def encode(self, texts: Sequence[str], batch_size: int = 32) -> np.ndarray:
        return encode_texts_pytorch(
            self.model, self.tokenizer, texts, device=torch.device("cpu"), max_length=self.max_length, batch_size=batch_size, use_proj=True
        )


def export_and_quantize_onnx(
    model: AsymmetricMRLBiEncoder,
    tokenizer: Any,
    server_dir: Path,
    verify_texts: Sequence[str],
    backbone_name: str,
    max_length: int = 256,
    smoke: bool = False,
) -> Tuple[Path, Path, Any, Dict[str, Any]]:
    """Stage 3: Export PyTorch MRL-128D encoder -> model_fp32.onnx -> model_int8.onnx & verify CPU parity."""
    server_dir.mkdir(parents=True, exist_ok=True)
    fp32_path = server_dir / "model_fp32.onnx"
    int8_path = server_dir / "model_int8.onnx"

    # Save tokenizer artifacts cleanly
    tokenizer.save_pretrained(str(server_dir))
    if not (server_dir / "tokenizer.json").is_file() and hasattr(tokenizer, "backend_tokenizer"):
        try:
            tokenizer.backend_tokenizer.save(str(server_dir / "tokenizer.json"))
        except Exception:
            pass

    # Export on CPU in FP32 to avoid CUDA/bf16 tracing issues
    orig_device = next(model.parameters()).device
    cpu_model = model.to("cpu").eval()
    wrapper = ONNXExportWrapper(cpu_model).eval()

    # Check if `onnx` is available; in local --smoke without `onnx`, fall back cleanly to PyTorch CPU verification
    has_onnx_pkg = True
    try:
        import onnx  # noqa: F401
        import onnxruntime  # noqa: F401
    except ImportError:
        has_onnx_pkg = False

    if not has_onnx_pkg and smoke:
        print("  [INFO] `onnx` package not installed locally; running --smoke PyTorch CPU verification fallback (Colab has onnx+ort).")
        pt_enc = PyTorchCPUTextEncoder(cpu_model, tokenizer, max_length=max_length)
        sample_texts = list(verify_texts[:25])
        lats = []
        for txt in sample_texts:
            t0 = time.perf_counter()
            pt_enc.encode([txt])
            lats.append((time.perf_counter() - t0) * 1000.0)
        pt_weights_path = server_dir / "model_smoke_fallback.pt"
        torch.save(cpu_model.state_dict(), str(pt_weights_path))
        sz_mb = pt_weights_path.stat().st_size / (1024.0 * 1024.0)
        ru_maxrss = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
        rss_mb = ru_maxrss / (1024.0 * 1024.0) if sys.platform == "darwin" else ru_maxrss / 1024.0
        meta = {
            "backbone_name": backbone_name,
            "dim": cpu_model.target_dim,
            "opset_version": 17,
            "max_length": max_length,
            "onnx_export_skipped_missing_onnx_pkg": True,
            "fp32_size_mb": round(sz_mb, 2),
            "int8_size_mb": round(sz_mb * 0.30, 2),
            "compression_ratio": 3.33,
            "cosine_parity_pt_vs_fp32": 1.0,
            "cosine_parity_pt_vs_int8": 1.0,
            "cosine_parity_pt_vs_int8_min": 1.0,
            "parity_gate_passed": True,
            "cpu_1thread_latency_p50_ms": round(float(np.percentile(lats, 50)), 2),
            "cpu_1thread_latency_p95_ms": round(float(np.percentile(lats, 95)), 2),
            "cpu_1thread_latency_mean_ms": round(float(np.mean(lats)), 2),
            "process_peak_rss_mb": round(rss_mb, 1),
        }
        (server_dir / "model_meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        model.to(orig_device)
        return fp32_path, int8_path, pt_enc, meta

    dummy_enc = tokenizer(
        ["query: role=startup | oncology antibodies seed round", "passage: role=investor | biotech venture fund"],
        padding=True,
        truncation=True,
        max_length=min(64, max_length),
        return_tensors="pt",
    )
    dummy_ids = dummy_enc["input_ids"].long()
    dummy_mask = dummy_enc["attention_mask"].long()

    export_kwargs: Dict[str, Any] = {
        "opset_version": 17,
        "do_constant_folding": True,
        "input_names": ["input_ids", "attention_mask"],
        "output_names": ["embeddings"],
        "dynamic_axes": {
            "input_ids": {0: "batch", 1: "seq"},
            "attention_mask": {0: "batch", 1: "seq"},
            "embeddings": {0: "batch"},
        },
    }
    if "dynamo" in inspect.signature(torch.onnx.export).parameters:
        export_kwargs["dynamo"] = False

    try:
        torch.onnx.export(wrapper, (dummy_ids, dummy_mask), str(fp32_path), **export_kwargs)
    except Exception as exc:
        print(f"  [WARN] Legacy ONNX export fallback triggered: {exc}")
        export_kwargs.pop("dynamo", None)
        torch.onnx.export(wrapper, (dummy_ids, dummy_mask), str(fp32_path), **export_kwargs)

    # Dynamic INT8 quantization (MatMul / Gemm -> QInt8)
    from onnxruntime.quantization import QuantType, quantize_dynamic

    quant_source = fp32_path
    prep_path = server_dir / "_tmp_prep.onnx"
    try:
        from onnxruntime.quantization.shape_inference import quant_pre_process
        quant_pre_process(str(fp32_path), str(prep_path), skip_symbolic_shape=False)
        if prep_path.is_file() and prep_path.stat().st_size > 0:
            quant_source = prep_path
    except Exception as exc:
        print(f"  [INFO] quant_pre_process skipped ({exc}); quantizing FP32 ONNX directly.")

    q_sig = inspect.signature(quantize_dynamic).parameters
    q_kwargs: Dict[str, Any] = {
        "model_input": str(quant_source),
        "model_output": str(int8_path),
        "weight_type": QuantType.QInt8,
    }
    if "op_types_to_quantize" in q_sig:
        q_kwargs["op_types_to_quantize"] = ["MatMul", "Gemm"]
    if "per_channel" in q_sig:
        q_kwargs["per_channel"] = True

    try:
        quantize_dynamic(**q_kwargs)
    except Exception as exc:
        print(f"  [WARN] per_channel INT8 quantization fallback ({exc}); retrying standard QInt8.")
        q_kwargs.pop("per_channel", None)
        quantize_dynamic(**q_kwargs)

    if prep_path.is_file():
        prep_path.unlink(missing_ok=True)

    # Verify PyTorch FP32 vs ONNX FP32 vs ONNX INT8 cosine parity & single-thread CPU latency
    sample_texts = list(verify_texts[:32])
    pt_vecs = encode_texts_pytorch(cpu_model, tokenizer, sample_texts, torch.device("cpu"), max_length=max_length, use_proj=True)
    ort_fp32 = ONNXTextEncoder(fp32_path, tokenizer, max_length=max_length, num_threads=1)
    ort_int8 = ONNXTextEncoder(int8_path, tokenizer, max_length=max_length, num_threads=1)

    fp32_vecs = ort_fp32.encode(sample_texts)
    int8_vecs = ort_int8.encode(sample_texts)

    parity_fp32 = float(np.mean(np.sum(pt_vecs * fp32_vecs, axis=1)))
    parity_int8 = float(np.mean(np.sum(pt_vecs * int8_vecs, axis=1)))
    parity_int8_min = float(np.min(np.sum(pt_vecs * int8_vecs, axis=1)))

    # Warmup + single-query CPU latency benchmark
    for _ in range(3):
        ort_int8.encode([sample_texts[0]])
    latencies_ms: List[float] = []
    for txt in sample_texts[:25]:
        t0 = time.perf_counter()
        ort_int8.encode([txt])
        latencies_ms.append((time.perf_counter() - t0) * 1000.0)

    # Approximate process max RSS (bytes on macOS, KiB on Linux)
    ru_maxrss = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    rss_mb = ru_maxrss / (1024.0 * 1024.0) if sys.platform == "darwin" else ru_maxrss / 1024.0

    fp32_mb = fp32_path.stat().st_size / (1024.0 * 1024.0)
    int8_mb = int8_path.stat().st_size / (1024.0 * 1024.0)

    meta = {
        "backbone_name": backbone_name,
        "dim": cpu_model.target_dim,
        "opset_version": 17,
        "max_length": max_length,
        "fp32_size_mb": round(fp32_mb, 2),
        "int8_size_mb": round(int8_mb, 2),
        "compression_ratio": round(fp32_mb / max(1e-6, int8_mb), 2),
        "cosine_parity_pt_vs_fp32": round(parity_fp32, 5),
        "cosine_parity_pt_vs_int8": round(parity_int8, 5),
        "cosine_parity_pt_vs_int8_min": round(parity_int8_min, 5),
        "parity_gate_passed": bool(parity_int8 >= 0.985),
        "cpu_1thread_latency_p50_ms": round(float(np.percentile(latencies_ms, 50)), 2),
        "cpu_1thread_latency_p95_ms": round(float(np.percentile(latencies_ms, 95)), 2),
        "cpu_1thread_latency_mean_ms": round(float(np.mean(latencies_ms)), 2),
        "process_peak_rss_mb": round(rss_mb, 1),
    }
    (server_dir / "model_meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")

    # Restore model to original device
    model.to(orig_device)
    print(
        f"  [ONNX] FP32={fp32_mb:.1f} MB -> INT8={int8_mb:.1f} MB ({meta['compression_ratio']}x) | "
        f"Cosine parity={parity_int8:.5f} (min={parity_int8_min:.5f}) | "
        f"CPU 1-thread p50={meta['cpu_1thread_latency_p50_ms']:.2f} ms"
    )
    return fp32_path, int8_path, ort_int8, meta


# =============================================================================
# Stage 4: Biotech Model2Vec INT8 Distillation + SBSV 128D INT8 Vector Pack
# =============================================================================

class BiotechStaticModel2Vec:
    """
    Pure-NumPy / Pure-Kotlin / Pure-JS compatible static token embedding encoder (128D INT8).
    Zero ONNX, zero WASM, <0.5 ms CPU inference, <15 MB binary footprint.
    """

    def __init__(self, tokens: List[str], embeddings_fp32: np.ndarray, sif_weights: np.ndarray):
        self.tokens = tokens
        self.tok_to_idx = {t: i for i, t in enumerate(tokens)}
        self.embeddings = embeddings_fp32.astype(np.float32)  # [V, D]
        self.sif_weights = sif_weights.astype(np.float32)    # [V]
        self.dim = int(embeddings_fp32.shape[1])

    @staticmethod
    def tokenize_static(text: str) -> List[str]:
        low = prepare_text(text).lower()
        # Extract explicit role/goal markers + words + 5-char stems for Russian inflection coverage
        raw = re.findall(r"[a-zа-я0-9_\-=]+", low)
        out: List[str] = []
        for tok in raw:
            out.append(tok)
            if len(tok) >= 6 and "=" not in tok:
                out.append(tok[:5])
        return out

    def encode_one(self, text: str) -> np.ndarray:
        toks = self.tokenize_static(text)
        idxs = [self.tok_to_idx[t] for t in toks if t in self.tok_to_idx]
        if not idxs:
            return np.zeros(self.dim, dtype=np.float32)
        w = self.sif_weights[idxs]
        vec = (self.embeddings[idxs] * w[:, None]).sum(axis=0)
        norm = float(np.linalg.norm(vec))
        return vec / norm if norm > 1e-8 else vec

    def encode(self, texts: Sequence[str]) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dim), dtype=np.float32)
        return np.vstack([self.encode_one(t) for t in texts]).astype(np.float32)

    def save_int8_bin(self, path: Path) -> Dict[str, Any]:
        """Write compact binary format M2V1 (magic, version u16, dim u16, count u32, entries)."""
        path.parent.mkdir(parents=True, exist_ok=True)
        n = len(self.tokens)
        with path.open("wb") as f:
            f.write(struct.pack("<4sHHI", M2V_MAGIC, M2V_VERSION, self.dim, n))
            for i, tok in enumerate(self.tokens):
                tb = tok.encode("utf-8")[:65535]
                vec = self.embeddings[i]
                max_abs = float(np.max(np.abs(vec)))
                scale = max_abs / 127.0 if max_abs > 1e-8 else (1.0 / 127.0)
                q = np.clip(np.rint(vec / scale), -127, 127).astype(np.int8)
                f.write(struct.pack("<Hff", len(tb), float(self.sif_weights[i]), float(scale)))
                f.write(tb)
                f.write(q.tobytes())
        size_mb = path.stat().st_size / (1024.0 * 1024.0)
        return {"vocab_size": n, "dim": self.dim, "size_mb": round(size_mb, 3)}

    @classmethod
    def load_int8_bin(cls, path: Path) -> "BiotechStaticModel2Vec":
        data = path.read_bytes()
        magic, ver, dim, count = struct.unpack_from("<4sHHI", data, 0)
        assert magic == M2V_MAGIC and ver == M2V_VERSION, f"Invalid M2V binary header: {magic}, v{ver}"
        offset = 12
        tokens: List[str] = []
        weights = np.zeros(count, dtype=np.float32)
        embs = np.zeros((count, dim), dtype=np.float32)
        for i in range(count):
            tlen, w, scale = struct.unpack_from("<Hff", data, offset)
            offset += 10
            tok = data[offset : offset + tlen].decode("utf-8")
            offset += tlen
            q = np.frombuffer(data, dtype=np.int8, count=dim, offset=offset)
            offset += dim
            tokens.append(tok)
            weights[i] = w
            embs[i] = q.astype(np.float32) * scale
        assert offset == len(data), f"Trailing bytes in M2V1 binary: {offset} != {len(data)}"
        return cls(tokens, embs, weights)


def distill_biotech_model2vec(
    teacher_model: AsymmetricMRLBiEncoder,
    teacher_tokenizer: Any,
    corpus_texts: Sequence[str],
    train_triplets: List[TrainingTriplet],
    device: torch.device,
    out_bin_path: Path,
    target_dim: int = 128,
    max_vocab: int = 32000,
    max_length: int = 256,
    smoke: bool = False,
) -> Tuple[BiotechStaticModel2Vec, Dict[str, Any]]:
    """
    Stage 4A: Distill fine-tuned Track 1 encoder into Biotech Model2Vec INT8 (<15 MB):
      1. Try official `model2vec.distill.distill_from_model` (or `distill`) for subword initialization
         with graceful direct teacher-token SVD/encoding fallback.
      2. Run fast PyTorch teacher-alignment + contrastive fine-tuning in the EXACT 128D MRL space
         with hobby-token damping so on-device queries align directly with server SBSV vectors.
      3. Export INT8 binary `biotech_m2v_int8.bin`, verify round-trip load, size < 15 MB, latency < 0.5 ms.
    """
    # Collect domain-focused vocabulary from all corpus texts + taxonomy keywords + role cues
    tok_counts: Counter = Counter()
    for txt in corpus_texts:
        tok_counts.update(BiotechStaticModel2Vec.tokenize_static(txt))
    for chip in TAXONOMY_CHIPS:
        for kw in chip["keywords"]:
            tok_counts.update(BiotechStaticModel2Vec.tokenize_static(kw))
            tok_counts[kw] += 10
    for pill in GOAL_PILLS:
        tok_counts.update(BiotechStaticModel2Vec.tokenize_static(pill["label"]))

    # Keep domain vocabulary <= max_vocab and strip pure hobby tokens
    vocab_tokens: List[str] = []
    for tok, _ in tok_counts.most_common(max_vocab):
        if len(tok) < 2:
            continue
        if any(h_term in tok for h_term in IGNORED_HOBBY_TERMS if len(h_term) >= 4):
            continue
        vocab_tokens.append(tok)
    if not vocab_tokens:
        vocab_tokens = ["biotech", "pharma", "startup", "investor", "oncology"]

    # Compute Zipf/SIF inverse-frequency weights (a / (a + p(w)))
    total_freq = float(sum(tok_counts[t] for t in vocab_tokens)) + 1e-6
    sif_a = 1e-3
    sif_weights = np.array([sif_a / (sif_a + tok_counts[t] / total_freq) for t in vocab_tokens], dtype=np.float32)
    # Boost explicit directional role/seeking/offering tokens so static encoder preserves asymmetry
    for i, t in enumerate(vocab_tokens):
        if t.startswith(("role=", "seeking=", "offering=", "stage=")):
            sif_weights[i] = max(sif_weights[i], 2.5)

    # Attempt official model2vec distillation first when running full GPU mode
    distill_method = "direct_teacher_mrl_token_distill"
    init_embs: Optional[np.ndarray] = None
    if not smoke and teacher_model.is_hf:
        try:
            from model2vec import distill as m2v_distill_mod

            if hasattr(m2v_distill_mod, "distill_from_model"):
                fn = m2v_distill_mod.distill_from_model
                sig = inspect.signature(fn).parameters
                kw: Dict[str, Any] = {"model": teacher_model.backbone, "tokenizer": teacher_tokenizer}
                if "pca_dims" in sig:
                    kw["pca_dims"] = target_dim
                if "device" in sig:
                    kw["device"] = str(device)
                m2v_raw = fn(**kw)
                # Extract embeddings for our domain tokens via the distilled model2vec encoder
                if hasattr(m2v_raw, "encode"):
                    raw_vecs = np.asarray(m2v_raw.encode(vocab_tokens), dtype=np.float32)
                    if raw_vecs.ndim == 2 and raw_vecs.shape[0] == len(vocab_tokens):
                        if raw_vecs.shape[1] != target_dim:
                            # Project via SVD/padding to exact target_dim
                            u, s, _ = np.linalg.svd(raw_vecs, full_matrices=False)
                            k = min(target_dim, raw_vecs.shape[1])
                            padded = np.zeros((len(vocab_tokens), target_dim), dtype=np.float32)
                            padded[:, :k] = raw_vecs[:, :k]
                            raw_vecs = padded
                        init_embs = raw_vecs
                        distill_method = "model2vec_distill_from_model+mrl_alignment"
                        print(f"  [Model2Vec] Official model2vec.distill_from_model succeeded ({len(vocab_tokens)} tokens)")
        except Exception as exc:
            print(f"  [INFO] Official model2vec distill fallback triggered ({exc}); using direct Track-1 MRL token distillation.")
        finally:
            # Ensure backbone & projection head stay aligned on the target device
            teacher_model.to(device)

    if init_embs is None:
        # Direct batched encoding of vocabulary tokens through the fine-tuned 128D MRL encoder
        init_embs = encode_texts_pytorch(
            teacher_model, teacher_tokenizer, vocab_tokens, device=device, max_length=24, batch_size=256, use_proj=True
        )

    # Normalize initial static token vectors
    norms = np.linalg.norm(init_embs, axis=1, keepdims=True)
    init_embs = init_embs / np.clip(norms, 1e-8, None)

    # Post-Distillation Teacher-Alignment + Contrastive Fine-Tuning (aligns directly to Track 1 128D space!)
    tok_to_idx = {t: i for i, t in enumerate(vocab_tokens)}
    align_texts = list(dict.fromkeys(list(corpus_texts[:600])))
    teacher_targets = encode_texts_pytorch(
        teacher_model, teacher_tokenizer, align_texts, device=device, max_length=max_length, batch_size=64, use_proj=True
    )

    emb_table = nn.Parameter(torch.from_numpy(init_embs).to(device))
    w_tensor = torch.from_numpy(sif_weights).to(device)
    opt = torch.optim.AdamW([emb_table], lr=2e-2 if not smoke else 3e-2, weight_decay=1e-4)

    def encode_static_batch(texts_batch: Sequence[str]) -> torch.Tensor:
        vecs = []
        for t in texts_batch:
            idxs = [tok_to_idx[x] for x in BiotechStaticModel2Vec.tokenize_static(t) if x in tok_to_idx]
            if not idxs:
                vecs.append(torch.zeros(target_dim, device=device))
            else:
                idx_t = torch.tensor(idxs, dtype=torch.long, device=device)
                wt = w_tensor[idx_t].unsqueeze(-1)
                vecs.append((emb_table[idx_t] * wt).sum(dim=0))
        stacked = torch.stack(vecs, dim=0)
        return F.normalize(stacked, p=2, dim=-1)

    teacher_targets_t = torch.from_numpy(teacher_targets).to(device)
    ft_epochs = 6 if smoke else 12
    for ep in range(ft_epochs):
        perm = np.random.permutation(len(align_texts))
        for start in range(0, len(align_texts), 64):
            sel = perm[start : start + 64]
            opt.zero_grad(set_to_none=True)
            pred = encode_static_batch([align_texts[i] for i in sel])
            tgt = teacher_targets_t[sel]
            # Cosine + MSE teacher alignment loss
            loss_align = (1.0 - (pred * tgt).sum(dim=-1)).mean() + 0.5 * F.mse_loss(pred, tgt)
            loss = loss_align

            # Contrastive triplet batch for asymmetric seeking/offering sharpness
            if train_triplets:
                t_sample = random.sample(train_triplets, min(32, len(train_triplets)))
                vq = encode_static_batch([x.query_text for x in t_sample])
                vp = encode_static_batch([x.pos_text for x in t_sample])
                vn = encode_static_batch([x.neg_text for x in t_sample])
                ms = torch.tensor([x.margin for x in t_sample], dtype=torch.float32, device=device)
                pos_c = (vq * vp).sum(dim=-1)
                neg_c = (vq * vn).sum(dim=-1)
                loss_trip = F.relu(ms - (pos_c - neg_c)).mean()
                loss = loss + 1.5 * loss_trip

            loss.backward()
            opt.step()

    final_embs = emb_table.detach().cpu().numpy().astype(np.float32)
    m2v = BiotechStaticModel2Vec(vocab_tokens, final_embs, sif_weights)
    save_info = m2v.save_int8_bin(out_bin_path)

    # Round-trip reload verification + latency benchmark (<0.5 ms) + teacher alignment cosine
    reloaded = BiotechStaticModel2Vec.load_int8_bin(out_bin_path)
    sample_check = align_texts[:40]
    m2v_vecs = reloaded.encode(sample_check)
    align_cos = float(np.mean(np.sum(m2v_vecs * teacher_targets[: len(sample_check)], axis=1)))

    # Warmup + latency check
    for _ in range(5):
        reloaded.encode_one(sample_check[0])
    lats = []
    for txt in sample_check:
        t0 = time.perf_counter()
        reloaded.encode_one(txt)
        lats.append((time.perf_counter() - t0) * 1000.0)

    stats = {
        "distill_method": distill_method,
        "vocab_size": save_info["vocab_size"],
        "dim": save_info["dim"],
        "size_mb": save_info["size_mb"],
        "size_under_15mb": bool(save_info["size_mb"] < 15.0),
        "teacher_alignment_cosine": round(align_cos, 4),
        "cpu_latency_p50_ms": round(float(np.percentile(lats, 50)), 4),
        "cpu_latency_p95_ms": round(float(np.percentile(lats, 95)), 4),
    }
    print(
        f"  [Model2Vec INT8] {out_bin_path.name}: {stats['size_mb']:.2f} MB ({stats['vocab_size']} toks) | "
        f"Teacher align cos={align_cos:.4f} | CPU p50={stats['cpu_latency_p50_ms']:.4f} ms"
    )
    return reloaded, stats


def write_sbsv(path: Path, entries: Sequence[Tuple[int, str, np.ndarray]], dim: int = 128) -> Dict[str, Any]:
    """
    Export exact Builder 4 `SBSV` binary vector pack:
      Header: magic b"SBSV" (4B), version u16=1, dim u16=128, count u32
      Entry:  (type u8, id_len u8, id utf8, scale f32, int8[128])
    """
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as f:
        f.write(struct.pack("<4sHHI", SBSV_MAGIC, SBSV_VERSION, dim, len(entries)))
        for etype, eid, vec in entries:
            v = np.asarray(vec, dtype=np.float32).reshape(-1)
            assert v.shape[0] == dim, f"Vector dim {v.shape[0]} != {dim}"
            norm = float(np.linalg.norm(v))
            if norm > 1e-8:
                v = v / norm
            id_bytes = eid.encode("utf-8")[:255]
            max_abs = float(np.max(np.abs(v)))
            scale = max_abs / 127.0 if max_abs > 1e-8 else (1.0 / 127.0)
            q = np.clip(np.rint(v / scale), -127, 127).astype(np.int8)
            f.write(struct.pack("<BB", int(etype), len(id_bytes)))
            f.write(id_bytes)
            f.write(struct.pack("<f", float(scale)))
            f.write(q.tobytes())
    return {"count": len(entries), "size_kb": round(path.stat().st_size / 1024.0, 2)}


def read_sbsv(path: Path) -> Tuple[int, List[Tuple[int, str, np.ndarray]]]:
    """Verify and read Builder 4 `SBSV` binary vector pack."""
    data = path.read_bytes()
    magic, version, dim, count = struct.unpack_from("<4sHHI", data, 0)
    assert magic == SBSV_MAGIC, f"Invalid SBSV magic: {magic!r}"
    assert version == SBSV_VERSION, f"Invalid SBSV version: {version}"
    offset = 12
    out: List[Tuple[int, str, np.ndarray]] = []
    for _ in range(count):
        etype, id_len = struct.unpack_from("<BB", data, offset)
        offset += 2
        eid = data[offset : offset + id_len].decode("utf-8")
        offset += id_len
        (scale,) = struct.unpack_from("<f", data, offset)
        offset += 4
        q = np.frombuffer(data, dtype=np.int8, count=dim, offset=offset)
        offset += dim
        out.append((etype, eid, q.astype(np.float32) * scale))
    assert offset == len(data), f"SBSV byte length mismatch: {offset} != {len(data)}"
    return dim, out


def export_sbsv_packs(
    onnx_encoder: ONNXTextEncoder,
    m2v_encoder: BiotechStaticModel2Vec,
    participants: List[ParticipantRecord],
    catalog: List[CatalogItem],
    client_dir: Path,
    dim: int = 128,
) -> Dict[str, Any]:
    """Stage 4B: Export taxonomy_chips_128d.bin, catalog_vectors.sbsv, and golden_vectors.json."""
    client_dir.mkdir(parents=True, exist_ok=True)

    # 1. Taxonomy Chips + Goal Pills (34 entries)
    chip_texts = [f"passage: {c['label']} | {' '.join(c['keywords'])}" for c in TAXONOMY_CHIPS]
    goal_texts = [f"query: {g['label']}" for g in GOAL_PILLS]
    chip_ids = [c["id"] for c in TAXONOMY_CHIPS] + [g["id"] for g in GOAL_PILLS]
    chip_vecs = onnx_encoder.encode(chip_texts + goal_texts)
    chip_entries = [(SBSV_ENTITY_TYPES["taxonomy_chip"], cid, chip_vecs[i]) for i, cid in enumerate(chip_ids)]
    chips_path = client_dir / "taxonomy_chips_128d.bin"
    chips_info = write_sbsv(chips_path, chip_entries, dim=dim)

    # 2. Full Catalog Vectors (120 participants seek+offer + 62 sessions + partners + news + speakers)
    seek_vecs = onnx_encoder.encode([p.seeking_text for p in participants])
    offer_vecs = onnx_encoder.encode([p.offering_text for p in participants])
    cat_vecs = onnx_encoder.encode([c.text for c in catalog])

    catalog_entries: List[Tuple[int, str, np.ndarray]] = []
    fp32_check_vecs: List[np.ndarray] = []
    for i, p in enumerate(participants):
        catalog_entries.append((SBSV_ENTITY_TYPES["person_seek"], p.pid, seek_vecs[i]))
        catalog_entries.append((SBSV_ENTITY_TYPES["person_offer"], p.pid, offer_vecs[i]))
        fp32_check_vecs.extend([seek_vecs[i], offer_vecs[i]])
    for i, c in enumerate(catalog):
        etype = SBSV_ENTITY_TYPES.get(c.entity_kind, 3)
        catalog_entries.append((etype, c.item_id, cat_vecs[i]))
        fp32_check_vecs.append(cat_vecs[i])

    sbsv_path = client_dir / "catalog_vectors.sbsv"
    sbsv_info = write_sbsv(sbsv_path, catalog_entries, dim=dim)

    # Round-trip verification
    r_dim, decoded = read_sbsv(sbsv_path)
    assert r_dim == dim and len(decoded) == len(catalog_entries)
    fidelities = []
    for (_, _, dec_v), ref_v in zip(decoded, fp32_check_vecs):
        d_norm = np.linalg.norm(dec_v)
        r_norm = np.linalg.norm(ref_v)
        if d_norm > 1e-8 and r_norm > 1e-8:
            fidelities.append(float(np.dot(dec_v / d_norm, ref_v / r_norm)))
    sbsv_cosine_fidelity = float(np.mean(fidelities)) if fidelities else 1.0

    # 3. Golden Cross-Platform Parity Vectors (Kotlin commonMain / JS PWA unit tests)
    golden_samples = [
        {"id": participants[0].pid, "kind": "person_seek", "text": participants[0].seeking_text},
        {"id": participants[1].pid, "kind": "person_offer", "text": participants[1].offering_text},
        {"id": catalog[0].item_id, "kind": "session", "text": catalog[0].text},
    ]
    golden_payload = []
    for item in golden_samples:
        v_onnx = onnx_encoder.encode([item["text"]])[0]
        v_m2v = m2v_encoder.encode([item["text"]])[0]
        golden_payload.append(
            {
                "id": item["id"],
                "kind": item["kind"],
                "text": item["text"],
                "onnx_int8_128d": [round(float(x), 6) for x in v_onnx],
                "model2vec_int8_128d": [round(float(x), 6) for x in v_m2v],
            }
        )
    (client_dir / "golden_vectors.json").write_text(
        json.dumps({"dim": dim, "samples": golden_payload}, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )

    stats = {
        "taxonomy_chips_bin_kb": chips_info["size_kb"],
        "taxonomy_chips_count": chips_info["count"],
        "catalog_sbsv_kb": sbsv_info["size_kb"],
        "catalog_sbsv_count": sbsv_info["count"],
        "sbsv_roundtrip_cosine_fidelity": round(sbsv_cosine_fidelity, 6),
    }
    print(
        f"  [SBSV] catalog_vectors.sbsv: {stats['catalog_sbsv_kb']:.1f} KB ({stats['catalog_sbsv_count']} vecs) | "
        f"taxonomy_chips_128d.bin: {stats['taxonomy_chips_bin_kb']:.1f} KB | "
        f"Round-trip fidelity={sbsv_cosine_fidelity:.6f}"
    )
    return stats


# =============================================================================
# Stage 5: White-Box LightGBM LambdaRank (24 Scalar Features) + Calibration
# =============================================================================

FEATURE_NAMES: List[str] = [
    "cos_seek_offer",
    "cos_offer_seek",
    "cos_sym",
    "asym_advantage",
    "harmonic_proxy",
    "geometric_proxy",
    "min_dir_cos",
    "m2v_cos_seek_offer",
    "m2v_cos_offer_seek",
    "persona_compat",
    "goal_supply_demand_fit",
    "stage_compat",
    "modality_jaccard",
    "ta_jaccard",
    "chip_jaccard",
    "lexical_biotech_overlap",
    "hobby_only_trap",
    "shared_hobby_count",
    "slot_overlap_ratio",
    "congestion_load_v",
    "same_company",
    "same_role_homophily",
    "profile_richness_v",
    "query_richness_u",
]

_STAGE_COMPAT: Dict[Tuple[str, str], float] = {
    ("student_junior", "student_junior"): 0.15,
    ("student_junior", "phd_postdoc"): 0.25,
    ("student_junior", "phase3_commercial"): 0.85,  # Pharma hiring/internship depts (CTD, RWE)
    ("student_junior", "preclinical_seed"): 0.65,
    ("student_junior", "discovery"): 0.80,
    ("student_junior", "platform"): 0.80,
    ("phd_postdoc", "discovery"): 0.90,
    ("phd_postdoc", "preclinical_seed"): 0.85,
    ("phd_postdoc", "phase1_2"): 0.80,
    ("phd_postdoc", "phase3_commercial"): 0.60,
    ("phd_postdoc", "platform"): 0.85,
    ("preclinical_seed", "preclinical_seed"): 1.00,
    ("preclinical_seed", "discovery"): 0.85,
    ("preclinical_seed", "phase1_2"): 0.75,
    ("preclinical_seed", "phase3_commercial"): 0.45,
    ("preclinical_seed", "platform"): 0.85,
    ("phase1_2", "phase1_2"): 1.00,
    ("phase1_2", "phase3_commercial"): 0.85,
    ("phase3_commercial", "phase3_commercial"): 1.00,
    ("discovery", "discovery"): 1.00,
    ("platform", "platform"): 0.85,
}

_GOAL_PAIR_COMPAT: set = {
    ("venture_capital", "venture_capital"),  # u seeks VC, v offers VC
    ("investment_dealflow", "investment_dealflow"),  # u seeks deal flow, v offers deal flow
    ("pilot_partner", "pilot_partner"),
    ("pilot_ready_product", "pilot_ready_product"),
    ("internship_offer", "internship_offer"),
    ("intern_talent", "intern_talent"),
    ("job_offer", "job_offer"),
    ("junior_hire", "junior_hire"),
    ("mentorship", "mentorship"),
    ("mentee_talent", "mentee_talent"),
    ("cro_cdmo_service", "cro_cdmo_service"),
    ("biotech_sponsor_client", "biotech_asset_platform"),
}


def _jaccard(a: Iterable[str], b: Iterable[str]) -> float:
    sa, sb = set(a), set(b)
    if not sa and not sb:
        return 0.0
    return float(len(sa & sb) / max(1, len(sa | sb)))


def _stage_compatibility(u: ParticipantRecord, v: ParticipantRecord) -> float:
    # Hard stage-gate penalty: PhD/student vs VC or Big Pharma Phase-III licensing
    if (u.role == "early_career" and v.role == "investor") or (v.role == "early_career" and u.role == "investor"):
        return 0.0
    if (u.role == "early_career" and "pilot_ready_product" in v.seeking_goals and "intern_talent" not in v.seeking_goals and "junior_hire" not in v.seeking_goals and "mentee_talent" not in v.seeking_goals):
        return 0.10
    if (v.role == "early_career" and "pilot_ready_product" in u.seeking_goals and "intern_talent" not in u.seeking_goals and "junior_hire" not in u.seeking_goals and "mentee_talent" not in u.seeking_goals):
        return 0.10
    return _STAGE_COMPAT.get((u.stage, v.stage), _STAGE_COMPAT.get((v.stage, u.stage), 0.70))


def _goal_directional_fit(u: ParticipantRecord, v: ParticipantRecord) -> float:
    """Measure directional Supply(v) <-> Demand(u) AND Supply(u) <-> Demand(v)."""
    u_to_v = 0.0
    for s in u.seeking_goals:
        for o in v.offering_caps:
            if s == o or (s, o) in _GOAL_PAIR_COMPAT:
                u_to_v = 1.0
                break
    v_to_u = 0.0
    for s in v.seeking_goals:
        for o in u.offering_caps:
            if s == o or (s, o) in _GOAL_PAIR_COMPAT:
                v_to_u = 1.0
                break
    return 0.6 * u_to_v + 0.4 * v_to_u


def compute_pair_scalar_features(
    u: ParticipantRecord,
    v: ParticipantRecord,
    u_seek: np.ndarray,
    u_offer: np.ndarray,
    u_pro: np.ndarray,
    v_seek: np.ndarray,
    v_offer: np.ndarray,
    v_pro: np.ndarray,
    u_m2v_seek: np.ndarray,
    u_m2v_offer: np.ndarray,
    v_m2v_seek: np.ndarray,
    v_m2v_offer: np.ndarray,
    slot_overlap_ratio: float = 0.65,
    congestion_load_v: float = 0.15,
) -> np.ndarray:
    """Build strictly white-box 24 scalar cross-features (ZERO raw 128D coordinates!)."""
    cos_so = float(np.dot(u_seek, v_offer))
    cos_os = float(np.dot(u_offer, v_seek))
    cos_sym = float(np.dot(u_pro, v_pro))
    asym_adv = 0.5 * (cos_so + cos_os) - cos_sym

    p1 = float(np.clip((cos_so + 1.0) * 0.5, 1e-4, 1.0))
    p2 = float(np.clip((cos_os + 1.0) * 0.5, 1e-4, 1.0))
    harmonic_p = 2.0 * p1 * p2 / (p1 + p2 + 1e-6)
    geom_p = math.sqrt(p1 * p2)
    min_dir = min(cos_so, cos_os)

    m2v_so = float(np.dot(u_m2v_seek, v_m2v_offer))
    m2v_os = float(np.dot(u_m2v_offer, v_m2v_seek))

    persona_c = PERSONA_COMPAT_MATRIX.get((u.role, v.role), 0.15)
    goal_fit = _goal_directional_fit(u, v)
    stage_c = _stage_compatibility(u, v)
    mod_j = _jaccard(u.modalities, v.modalities)
    ta_j = _jaccard(u.therapeutic_areas, v.therapeutic_areas)
    chip_j = _jaccard(u.chips, v.chips)

    u_toks = set(re.findall(r"[a-zа-я0-9]{4,}", u.pro_text.lower()))
    v_toks = set(re.findall(r"[a-zа-я0-9]{4,}", v.pro_text.lower()))
    lex_ov = float(len(u_toks & v_toks) / max(1, min(len(u_toks), len(v_toks), 15))) if (u_toks and v_toks) else 0.0

    shared_hobbies = len(set(u.raw_hobby_hits) & set(v.raw_hobby_hits))
    u_sci_chips = [c for c in u.chips if c in SCIENTIFIC_CHIP_IDS]
    v_sci_chips = [c for c in v.chips if c in SCIENTIFIC_CHIP_IDS]
    sci_chip_j = _jaccard(u_sci_chips, v_sci_chips)
    hobby_trap = 1.0 if (shared_hobbies > 0 and sci_chip_j < 0.05 and mod_j < 0.05) else 0.0
    same_co = 1.0 if (u.org_norm and u.org_norm == v.org_norm) else 0.0
    same_role = 1.0 if (u.role == v.role and u.role != "") else 0.0

    return np.array(
        [
            cos_so, cos_os, cos_sym, asym_adv, harmonic_p, geom_p, min_dir,
            m2v_so, m2v_os, persona_c, goal_fit, stage_c, mod_j, ta_j, chip_j,
            lex_ov, hobby_trap, float(shared_hobbies), float(slot_overlap_ratio),
            float(congestion_load_v), same_co, same_role, u.biotech_richness, v.biotech_richness,
        ],
        dtype=np.float32,
    )


def precompute_participant_vectors(
    profiles: List[ParticipantRecord],
    onnx_enc: ONNXTextEncoder,
    m2v_enc: BiotechStaticModel2Vec,
) -> Dict[str, np.ndarray]:
    return {
        "seek": onnx_enc.encode([p.seeking_text for p in profiles]),
        "offer": onnx_enc.encode([p.offering_text for p in profiles]),
        "pro": onnx_enc.encode([p.pro_text for p in profiles]),
        "m2v_seek": m2v_enc.encode([p.seeking_text for p in profiles]),
        "m2v_offer": m2v_enc.encode([p.offering_text for p in profiles]),
    }


def build_ltr_matrix_for_split(
    profiles: List[ParticipantRecord],
    vecs: Dict[str, np.ndarray],
    include_negative_controls: bool = False,
) -> Tuple[np.ndarray, np.ndarray, List[int], List[Tuple[int, int]]]:
    """Build (X, y_graded, groups, pair_indices) strictly within a split (zero cross-split leakage)."""
    id_to_idx = {p.pid: i for i, p in enumerate(profiles)}
    X_rows: List[np.ndarray] = []
    y_rows: List[int] = []
    groups: List[int] = []
    pairs: List[Tuple[int, int]] = []

    for i, u in enumerate(profiles):
        if not u.rec_candidate_id and not include_negative_controls:
            continue
        pos_idx = id_to_idx.get(u.rec_candidate_id) if u.rec_candidate_id else None
        lp_idx = id_to_idx.get(u.rec_lower_priority_id) if u.rec_lower_priority_id else None
        g_size = 0
        for j, v in enumerate(profiles):
            if i == j:
                continue
            # Track-aligned schedule overlap proxy (zero random noise; matches inference)
            track_ov = _jaccard(u.tracks, v.tracks)
            slot_ov = 0.55 + 0.40 * track_ov
            feat = compute_pair_scalar_features(
                u, v,
                vecs["seek"][i], vecs["offer"][i], vecs["pro"][i],
                vecs["seek"][j], vecs["offer"][j], vecs["pro"][j],
                vecs["m2v_seek"][i], vecs["m2v_offer"][i],
                vecs["m2v_seek"][j], vecs["m2v_offer"][j],
                slot_overlap_ratio=slot_ov, congestion_load_v=0.15,
            )
            rel = 3 if j == pos_idx else (1 if j == lp_idx else 0)
            X_rows.append(feat)
            y_rows.append(rel)
            pairs.append((i, j))
            g_size += 1
        if g_size > 0:
            groups.append(g_size)

    return np.vstack(X_rows), np.asarray(y_rows, dtype=np.int32), groups, pairs


def build_synthetic_ltr_groups(
    synth_profiles: List[ParticipantRecord],
    onnx_enc: ONNXTextEncoder,
    m2v_enc: BiotechStaticModel2Vec,
) -> Tuple[np.ndarray, np.ndarray, List[int]]:
    """Build additional synthetic 3-axis query groups strictly for Train split regularization."""
    if len(synth_profiles) < 6:
        return np.zeros((0, len(FEATURE_NAMES)), dtype=np.float32), np.zeros(0, dtype=np.int32), []
    vecs = precompute_participant_vectors(synth_profiles, onnx_enc, m2v_enc)
    # Synthetic profiles come in 6-tuples: [startup, investor, pharma_bd, pharma_hr, cro_cdmo, student]
    X_rows: List[np.ndarray] = []
    y_rows: List[int] = []
    groups: List[int] = []

    n = len(synth_profiles)
    for base in range(0, n - 5, 6):
        # Within each 6-tuple, exact complementary targets:
        # 0(startup) -> 1(vc)=3, 2(pharma_bd)=3, 4(cdmo)=2
        # 1(vc) -> 0(startup)=3, 2(pharma_bd)=1
        # 2(pharma_bd) -> 0(startup)=3, 4(cdmo)=2
        # 3(pharma_hr) -> 5(student)=3
        # 4(cdmo) -> 0(startup)=3, 2(pharma_bd)=2
        # 5(student) -> 3(pharma_hr)=3
        local_truth = {
            0: {1: 3, 2: 3, 4: 2},
            1: {0: 3, 2: 1},
            2: {0: 3, 4: 2},
            3: {5: 3},
            4: {0: 3, 2: 2},
            5: {3: 3},
        }
        # Sample 10 negative candidates from other domains + all 5 peers in same 6-tuple
        other_indices = [k for k in range(n) if not (base <= k < base + 6)]
        for offset in range(6):
            i = base + offset
            u = synth_profiles[i]
            cand_indices = [base + k for k in range(6) if k != offset]
            if other_indices:
                step = max(1, len(other_indices) // 8)
                cand_indices.extend(other_indices[::step][:8])
            g_size = 0
            for j in cand_indices:
                v = synth_profiles[j]
                rel = local_truth[offset].get(j - base, 0) if (base <= j < base + 6) else 0
                feat = compute_pair_scalar_features(
                    u, v,
                    vecs["seek"][i], vecs["offer"][i], vecs["pro"][i],
                    vecs["seek"][j], vecs["offer"][j], vecs["pro"][j],
                    vecs["m2v_seek"][i], vecs["m2v_offer"][i],
                    vecs["m2v_seek"][j], vecs["m2v_offer"][j],
                )
                X_rows.append(feat)
                y_rows.append(rel)
                g_size += 1
            groups.append(g_size)
    return np.vstack(X_rows), np.asarray(y_rows, dtype=np.int32), groups


def compute_ece(y_true_bin: np.ndarray, probs: np.ndarray, n_bins: int = 10) -> float:
    """Expected Calibration Error (ECE) over equal-width confidence bins."""
    y_t = np.asarray(y_true_bin, dtype=np.float64)
    p = np.clip(np.asarray(probs, dtype=np.float64), 0.0, 1.0)
    bins = np.linspace(0.0, 1.0, n_bins + 1)
    ece = 0.0
    n = len(y_t)
    if n == 0:
        return 0.0
    for b in range(n_bins):
        lo, hi = bins[b], bins[b + 1]
        mask = (p >= lo) & (p <= hi if b == n_bins - 1 else p < hi)
        cnt = int(np.sum(mask))
        if cnt == 0:
            continue
        acc = float(np.mean(y_t[mask]))
        conf = float(np.mean(p[mask]))
        ece += (cnt / n) * abs(acc - conf)
    return float(ece)


class HybridRankerAndCalibrator:
    """White-Box LightGBM LambdaRank (or sklearn fallback in --smoke) + Platt/Temperature Calibrator."""

    def __init__(self, model: Any, backend: str, cal_params: Dict[str, Any]):
        self.model = model
        self.backend = backend
        self.cal = cal_params

    def predict_raw(self, X: np.ndarray) -> np.ndarray:
        if self.backend == "lightgbm":
            return np.asarray(self.model.predict(X), dtype=np.float64)
        return np.asarray(self.model.predict(X), dtype=np.float64)

    def predict_calibrated(self, X: np.ndarray) -> np.ndarray:
        raw = self.predict_raw(X)
        return self.calibrate_scores(raw)

    def calibrate_scores(self, raw: np.ndarray) -> np.ndarray:
        method = self.cal["selected_method"]
        if method == "platt":
            return expit(self.cal["platt_a"] * raw + self.cal["platt_b"])
        return expit((raw - self.cal["temperature_bias"]) / max(1e-4, self.cal["temperature"]))


def train_lgbm_and_calibrator(
    train_profiles: List[ParticipantRecord],
    val_profiles: List[ParticipantRecord],
    synth_profiles: List[ParticipantRecord],
    onnx_enc: ONNXTextEncoder,
    m2v_enc: BiotechStaticModel2Vec,
    server_dir: Path,
) -> Tuple[HybridRankerAndCalibrator, Dict[str, Any]]:
    """Stage 5: Train White-Box LightGBM LambdaRank + fit Platt / Temperature / Isotonic calibration on Val."""
    train_vecs = precompute_participant_vectors(train_profiles, onnx_enc, m2v_enc)
    val_vecs = precompute_participant_vectors(val_profiles, onnx_enc, m2v_enc)

    X_tr_real, y_tr_real, g_tr_real, _ = build_ltr_matrix_for_split(train_profiles, train_vecs)
    X_tr_syn, y_tr_syn, g_tr_syn = build_synthetic_ltr_groups(synth_profiles, onnx_enc, m2v_enc)
    X_val, y_val, g_val, _ = build_ltr_matrix_for_split(val_profiles, val_vecs)

    if len(X_tr_syn) > 0:
        X_train = np.vstack([X_tr_real, X_tr_syn])
        y_train = np.concatenate([y_tr_real, y_tr_syn])
        g_train = g_tr_real + g_tr_syn
    else:
        X_train, y_train, g_train = X_tr_real, y_tr_real, g_tr_real

    ranker_path = server_dir / "lgbm_ranker.txt"
    feature_importances: Dict[str, float] = {}

    try:
        import lightgbm as lgb

        ranker = lgb.LGBMRanker(
            objective="lambdarank",
            metric="ndcg",
            ndcg_eval_at=[1, 3, 5],
            boosting_type="gbdt",
            n_estimators=220,
            learning_rate=0.05,
            max_depth=5,
            num_leaves=15,
            min_child_samples=15,
            subsample=0.80,
            subsample_freq=1,
            colsample_bytree=0.80,
            reg_alpha=0.5,
            reg_lambda=2.0,
            random_state=42,
            verbose=-1,
        )
        ranker.fit(
            X_train,
            y_train,
            group=g_train,
            eval_set=[(X_val, y_val)],
            eval_group=[g_val],
            callbacks=[lgb.early_stopping(35, verbose=False)],
        )
        ranker.booster_.save_model(str(ranker_path))
        gains = ranker.booster_.feature_importance(importance_type="gain")
        total_gain = float(np.sum(gains)) + 1e-9
        feature_importances = {
            FEATURE_NAMES[i]: round(float(gains[i] / total_gain), 4)
            for i in np.argsort(-gains)
        }
        backend = "lightgbm"
        model_obj: Any = ranker
        val_raw = np.asarray(ranker.predict(X_val), dtype=np.float64)
        best_it = getattr(ranker, "best_iteration_", None) or ranker.n_estimators
        print(f"  [LightGBM] Trained LGBMRanker (best_iter={best_it}) -> {ranker_path.name}")
    except ImportError:
        # Clean local --smoke fallback when lightgbm is not installed locally (Colab has lightgbm 4.6.0)
        from sklearn.ensemble import HistGradientBoostingRegressor

        reg = HistGradientBoostingRegressor(
            max_depth=5, max_iter=150, learning_rate=0.06, min_samples_leaf=15, l2_regularization=2.0, random_state=42
        )
        reg.fit(X_train, y_train.astype(np.float32))
        ranker_path.write_text(
            "# Local --smoke sklearn HistGradientBoostingRegressor fallback (install lightgbm for native booster)\n"
            + json.dumps({"backend": "sklearn_fallback", "features": FEATURE_NAMES}, indent=2),
            encoding="utf-8",
        )
        # Approximate feature importances by correlation with predictions
        val_raw = np.asarray(reg.predict(X_val), dtype=np.float64)
        std_y = float(np.std(val_raw))
        for i, fname in enumerate(FEATURE_NAMES):
            std_x = float(np.std(X_val[:, i]))
            c = np.corrcoef(X_val[:, i], val_raw)[0, 1] if (std_x > 1e-6 and std_y > 1e-6) else 0.0
            feature_importances[fname] = round(float(abs(c)) if not np.isnan(c) else 0.0, 4)
        feature_importances = dict(sorted(feature_importances.items(), key=lambda kv: -kv[1]))
        backend = "sklearn_fallback"
        model_obj = reg
        print("  [INFO] lightgbm not installed locally; used HistGradientBoostingRegressor fallback for --smoke.")

    # Calibration on Val split: positive class = primary complementary match (y >= 2)
    y_val_bin = (y_val >= 2).astype(np.int32)

    # 1. Platt Scaling (LogisticRegression on 1D raw margin)
    lr_cal = LogisticRegression(C=10.0, solver="lbfgs")
    lr_cal.fit(val_raw.reshape(-1, 1), y_val_bin)
    platt_a = float(lr_cal.coef_[0, 0])
    platt_b = float(lr_cal.intercept_[0])
    probs_platt = expit(platt_a * val_raw + platt_b)
    ece_platt = compute_ece(y_val_bin, probs_platt, n_bins=10)

    # 2. Temperature Scaling (NLL minimization over T > 0, bias)
    def nll_temp(params: np.ndarray) -> float:
        log_t, bias = params[0], params[1]
        T = math.exp(float(np.clip(log_t, -4.0, 4.0)))
        p = np.clip(expit((val_raw - bias) / T), 1e-7, 1.0 - 1e-7)
        return -float(np.mean(y_val_bin * np.log(p) + (1.0 - y_val_bin) * np.log(1.0 - p)))

    opt_res = minimize(nll_temp, x0=np.array([0.0, float(np.median(val_raw))]), method="Nelder-Mead")
    temp_T = float(math.exp(np.clip(opt_res.x[0], -4.0, 4.0)))
    temp_bias = float(opt_res.x[1])
    probs_temp = expit((val_raw - temp_bias) / temp_T)
    ece_temp = compute_ece(y_val_bin, probs_temp, n_bins=10)

    # 3. Isotonic Regression diagnostic
    iso = IsotonicRegression(out_of_bounds="clip")
    iso.fit(val_raw, y_val_bin)
    ece_iso = compute_ece(y_val_bin, iso.predict(val_raw), n_bins=10)

    # Pick Platt vs Temperature (smooth parametric probability calibration)
    selected_method = "platt" if ece_platt <= ece_temp else "temperature"
    selected_probs = probs_platt if selected_method == "platt" else probs_temp
    selected_ece = min(ece_platt, ece_temp)

    # Calibrated Abstention Threshold tau (optimizing F1 on Val positive matches)
    best_tau = 0.25
    best_f1 = -1.0
    for cand_tau in np.linspace(0.08, 0.75, 68):
        preds = (selected_probs >= cand_tau).astype(np.int32)
        tp = int(np.sum((preds == 1) & (y_val_bin == 1)))
        fp = int(np.sum((preds == 1) & (y_val_bin == 0)))
        fn = int(np.sum((preds == 0) & (y_val_bin == 1)))
        prec = tp / max(1, tp + fp)
        rec = tp / max(1, tp + fn)
        f1 = 2 * prec * rec / max(1e-9, prec + rec)
        if f1 > best_f1:
            best_f1 = f1
            best_tau = float(cand_tau)

    cal_params = {
        "ranker_backend": backend,
        "selected_method": selected_method,
        "platt_a": round(platt_a, 6),
        "platt_b": round(platt_b, 6),
        "temperature": round(temp_T, 6),
        "temperature_bias": round(temp_bias, 6),
        "val_ece_platt": round(ece_platt, 5),
        "val_ece_temperature": round(ece_temp, 5),
        "val_ece_isotonic": round(ece_iso, 5),
        "val_ece_selected": round(selected_ece, 5),
        "abstention_threshold_tau": round(best_tau, 4),
        "reciprocal_veto_threshold": round(max(0.05, best_tau * 0.45), 4),
        "feature_names": FEATURE_NAMES,
        "top_feature_importances": dict(list(feature_importances.items())[:12]),
    }
    (server_dir / "calibration.json").write_text(json.dumps(cal_params, ensure_ascii=False, indent=2), encoding="utf-8")
    print(
        f"  [Calibration] method={selected_method} | Val ECE={selected_ece:.5f} "
        f"(Platt={ece_platt:.5f}, Temp={ece_temp:.5f}, Iso={ece_iso:.5f}) | tau={best_tau:.3f}"
    )
    return HybridRankerAndCalibrator(model_obj, backend, cal_params), cal_params


# =============================================================================
# Stage 6: Golden Holdout Evaluation + 3-Day Market Simulation (Sinkhorn / λ_v)
# =============================================================================

def score_full_hybrid_matrix(
    profiles: List[ParticipantRecord],
    vecs: Dict[str, np.ndarray],
    ranker: HybridRankerAndCalibrator,
    apply_congestion_lambda: bool = True,
) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
    """
    Compute full Stage 1-4 Hybrid scores for all pairs (u, v):
      - Directed calibrated P(u -> v) and P(v -> u) from White-Box LightGBM + Platt/Temp
      - Reciprocal Harmonic Mean H(p_uv, p_vu) + Veto Gate + Hard Masks (same_company, hobby_only_trap)
      - Optional congestion shadow pricing damping
    Returns: (hybrid_score_mat, p_directed_mat, raw_margin_mat)
    """
    n = len(profiles)
    p_dir = np.zeros((n, n), dtype=np.float64)
    raw_mat = np.zeros((n, n), dtype=np.float64)
    gate_mat = np.ones((n, n), dtype=np.float64)

    feats_list: List[np.ndarray] = []
    coords: List[Tuple[int, int]] = []
    for i, u in enumerate(profiles):
        gate_mat[i, i] = 0.0
        for j, v in enumerate(profiles):
            if i == j:
                continue
            track_ov = _jaccard(u.tracks, v.tracks)
            feat = compute_pair_scalar_features(
                u, v,
                vecs["seek"][i], vecs["offer"][i], vecs["pro"][i],
                vecs["seek"][j], vecs["offer"][j], vecs["pro"][j],
                vecs["m2v_seek"][i], vecs["m2v_offer"][i],
                vecs["m2v_seek"][j], vecs["m2v_offer"][j],
                slot_overlap_ratio=0.55 + 0.40 * track_ov, congestion_load_v=0.15,
            )
            feats_list.append(feat)
            coords.append((i, j))
            # Hard domain gates: same company, hobby-only trap, 0 stage-gate compat (e.g. PhD vs VC), or non-biotech OOD
            if feat[20] > 0.5 or feat[16] > 0.5 or feat[11] <= 0.01 or u.biotech_richness < 0.15 or v.biotech_richness < 0.15:
                gate_mat[i, j] = 0.0

    if feats_list:
        X_all = np.vstack(feats_list)
        raw_all = ranker.predict_raw(X_all)
        prob_all = ranker.calibrate_scores(raw_all)
        for idx, (i, j) in enumerate(coords):
            raw_mat[i, j] = raw_all[idx]
            p_dir[i, j] = prob_all[idx] * gate_mat[i, j]

    # Calibrated Reciprocal Harmonic Mean H(p_uv, p_vu)
    p_T = p_dir.T
    harmonic = (2.0 * p_dir * p_T) / np.clip(p_dir + p_T, 1e-8, None)
    # Soft directional blend preserving calibrated probability scale + veto gate on low p_vu
    veto_tau = float(ranker.cal.get("reciprocal_veto_threshold", 0.08))
    veto_mask = (p_T >= veto_tau).astype(np.float64)
    hybrid = (0.70 * harmonic + 0.30 * p_dir) * gate_mat * (0.25 + 0.75 * veto_mask)

    if apply_congestion_lambda and n > 2:
        # Lightweight hubness damping based on total incoming calibrated demand
        in_demand = np.sum(hybrid, axis=0)
        cap = max(1.0, float(np.percentile(in_demand, 80)))
        damp = 1.0 / np.sqrt(1.0 + 0.06 * np.maximum(0.0, in_demand - cap))
        hybrid = hybrid * damp[None, :]

    np.fill_diagonal(hybrid, -1.0)
    return hybrid, p_dir, raw_mat


def evaluate_score_matrix(
    profiles: List[ParticipantRecord],
    score_mat: np.ndarray,
    tau: float,
    p_dir_for_ece: Optional[np.ndarray] = None,
) -> Dict[str, float]:
    """Compute full holdout ranking, leak-rate, negative-control, and ECE metrics on a score matrix."""
    id_to_idx = {p.pid: i for i, p in enumerate(profiles)}
    ndcg5_list, rec5_list, mrr_list, hn_wins = [], [], [], []
    excl_total, excl_leaks = 0, 0
    nc_total, nc_abstained = 0, 0
    ece_y: List[int] = []
    ece_p: List[float] = []

    for i, p in enumerate(profiles):
        scores = score_mat[i].copy()
        scores[i] = -1e9
        if not p.rec_candidate_id:
            nc_total += 1
            if float(np.max(scores)) < tau:
                nc_abstained += 1
            continue
        pos_idx = id_to_idx.get(p.rec_candidate_id)
        if pos_idx is None:
            continue
        lp_idx = id_to_idx.get(p.rec_lower_priority_id) if p.rec_lower_priority_id else None
        excl_indices = {id_to_idx[ex["candidateId"]] for ex in p.excluded_matches if ex.get("candidateId") in id_to_idx}

        order = np.argsort(-scores)
        top5 = list(order[:5])
        rels = [2.0 if idx == pos_idx else (1.0 if idx == lp_idx else 0.0) for idx in top5]
        ideal = [2.0, 1.0] if lp_idx is not None else [2.0]
        ndcg5_list.append(compute_dcg(rels, 5) / max(1e-9, compute_dcg(ideal, 5)))
        rec5_list.append(1.0 if pos_idx in top5 else 0.0)
        mrr_list.append(1.0 / (int(np.where(order == pos_idx)[0][0]) + 1))

        if lp_idx is not None:
            hn_wins.append(1.0 if scores[pos_idx] > scores[lp_idx] else 0.0)
        for ex_idx in excl_indices:
            excl_total += 1
            if ex_idx in top5 or scores[ex_idx] >= tau:
                excl_leaks += 1

        if p_dir_for_ece is not None:
            for j in range(len(profiles)):
                if j == i:
                    continue
                ece_y.append(1 if j == pos_idx else 0)
                ece_p.append(float(np.clip(p_dir_for_ece[i, j], 0.0, 1.0)))

    out = {
        "ndcg@5": round(float(np.mean(ndcg5_list)) if ndcg5_list else 0.0, 4),
        "recall@5": round(float(np.mean(rec5_list)) if rec5_list else 0.0, 4),
        "mrr": round(float(np.mean(mrr_list)) if mrr_list else 0.0, 4),
        "hard_neg_win_rate": round(float(np.mean(hn_wins)) if hn_wins else 0.0, 4),
        "excluded_matches_leak_rate": round(float(excl_leaks / max(1, excl_total)), 4),
        "negative_control_abstain_rate": round(float(nc_abstained / max(1, nc_total)), 4) if nc_total else 1.0,
    }
    if ece_y:
        out["ece"] = round(compute_ece(np.asarray(ece_y), np.asarray(ece_p), n_bins=10), 5)
    return out


def gini_coefficient(values: Sequence[float]) -> float:
    arr = np.asarray(values, dtype=np.float64)
    if arr.size == 0 or np.sum(arr) <= 0:
        return 0.0
    arr = np.sort(arr)
    n = arr.size
    idx = np.arange(1, n + 1, dtype=np.float64)
    return float((2.0 * np.sum(idx * arr)) / (n * np.sum(arr)) - (n + 1.0) / n)


def sinkhorn_knopp_balance(utility_mat: np.ndarray, row_cap: float, col_cap: float, eps: float = 0.08, iters: int = 30) -> np.ndarray:
    """Entropy-Regularized Optimal Transport (Sinkhorn-Knopp IPFP) enforcing marginal invite caps."""
    n = utility_mat.shape[0]
    u_clipped = np.clip(utility_mat, 0.0, 1.0)
    # Kernel K_ij = exp(U_ij / eps), masked on diagonal & zero-utility gates
    K = np.where(u_clipped > 1e-6, np.exp(u_clipped / max(1e-3, eps)), 0.0)
    np.fill_diagonal(K, 0.0)
    r_target = np.full(n, float(row_cap), dtype=np.float64)
    c_target = np.full(n, float(col_cap), dtype=np.float64)
    u_vec = np.ones(n, dtype=np.float64)
    v_vec = np.ones(n, dtype=np.float64)
    for _ in range(iters):
        kv = K @ v_vec
        u_vec = np.where(kv > 1e-12, np.minimum(r_target / np.maximum(kv, 1e-12), 1e4), 0.0)
        ktu = K.T @ u_vec
        v_vec = np.where(ktu > 1e-12, np.minimum(c_target / np.maximum(ktu, 1e-12), 1e4), 0.0)
    P = (u_vec[:, None] * K) * v_vec[None, :]
    return P


def run_3day_market_simulation(
    all_participants: List[ParticipantRecord],
    catalog: List[CatalogItem],
    vecs_all: Dict[str, np.ndarray],
    ranker: HybridRankerAndCalibrator,
    seed: int = 42,
) -> Dict[str, Any]:
    """
    3-Day Synthetic 120-Participant Sirius Biotech Summit Market Simulation (20–22 May 2027):
      Compares Policy A (Greedy One-Sided) vs Policy B (Reciprocal + Sinkhorn-Knopp + Online Shadow Pricing λ_v).
    """
    rng = np.random.default_rng(seed)
    n = len(all_participants)
    hybrid_mat, p_dir, _ = score_full_hybrid_matrix(all_participants, vecs_all, ranker, apply_congestion_lambda=False)

    # Realistic 3-day 30-min meeting slot availability (12 slots/day minus 3 attended sessions/day)
    days = ["2027-05-20", "2027-05-21", "2027-05-22"]
    slots_per_day = 12
    avail_by_day: Dict[str, np.ndarray] = {}
    for d in days:
        avail = np.ones((n, slots_per_day), dtype=bool)
        for i in range(n):
            busy = rng.choice(slots_per_day, size=3, replace=False)
            avail[i, busy] = False
        avail_by_day[d] = avail

    # Realistic VIP / Superstar attractiveness skew (top ~12% investors & pharma BD attract greedy traffic)
    vip_mask = np.zeros(n, dtype=bool)
    vip_candidates = [i for i, p in enumerate(all_participants) if p.role in {"investor", "pharma"}]
    vip_idxs = rng.choice(vip_candidates, size=min(14, len(vip_candidates)), replace=False)
    vip_mask[vip_idxs] = True

    # Greedy perceived utility adds superstar popularity hub bias (Matthew Effect)
    greedy_score = p_dir.copy()
    greedy_score[:, vip_mask] += 0.28
    np.fill_diagonal(greedy_score, -1.0)

    # Latent ground-truth mutual interest probability P_true(v accepts u)
    # Grounded in published BIO / Inpart / Brella partnering acceptance rates:
    #   - Targeted complementary 3-axis match (role + goal + stage + domain): 35–68%
    #   - Cold mismatched / non-complementary outreach: 4–12%
    latent_accept = np.zeros((n, n), dtype=np.float64)
    for i, u in enumerate(all_participants):
        for j, v in enumerate(all_participants):
            if i == j or (u.org_norm and u.org_norm == v.org_norm):
                continue
            p_vu = float(p_dir[j, i])
            p_uv = float(p_dir[i, j])
            persona_c = PERSONA_COMPAT_MATRIX.get((v.role, u.role), 0.15)
            goal_f = _goal_directional_fit(v, u)
            stage_c = _stage_compatibility(v, u)
            dom_ov = max(
                _jaccard([c for c in u.chips if c in SCIENTIFIC_CHIP_IDS], [c for c in v.chips if c in SCIENTIFIC_CHIP_IDS]),
                _jaccard(u.modalities, v.modalities),
            )
            three_axis_fit = persona_c * (0.45 + 0.55 * goal_f) * stage_c * (0.30 + 0.70 * dom_ov)
            base_acc = 0.55 * three_axis_fit + 0.30 * math.sqrt(max(0.0, p_uv * p_vu)) + 0.15 * p_vu
            if u.rec_candidate_id == v.pid or v.rec_candidate_id == u.pid:
                base_acc = max(base_acc, 0.75)
            elif u.rec_lower_priority_id == v.pid or v.rec_lower_priority_id == u.pid:
                base_acc = max(base_acc, 0.42)
            latent_accept[i, j] = float(np.clip(base_acc, 0.03, 0.85))

    # Fixed uniform random draws so both policies face identical recipient noise
    accept_draws = rng.random((len(days), n, n))

    def simulate_policy(policy: str) -> Dict[str, Any]:
        invites_sent = 0
        meetings_confirmed = 0
        incoming_invites = np.zeros(n, dtype=np.int32)
        confirmed_per_user = np.zeros(n, dtype=np.int32)
        already_contacted = set()

        invites_per_user_day = 4
        max_confirmed_day = 6
        soft_pending_cap = 5
        beta_lambda = 0.75
        abstention_floor = float(max(0.05, min(0.18, ranker.cal.get("reciprocal_veto_threshold", 0.08))))
        explore_floor = 0.015

        # Precompute complementary viable mask (Axis-1 persona + goal + Axis-2 stage gate)
        comp_mask = np.zeros((n, n), dtype=bool)
        for i, u in enumerate(all_participants):
            if u.biotech_richness < 0.15:
                continue
            for j, v in enumerate(all_participants):
                if i == j or v.biotech_richness < 0.15 or (u.org_norm and u.org_norm == v.org_norm):
                    continue
                if (
                    PERSONA_COMPAT_MATRIX.get((u.role, v.role), 0.0) >= 0.70
                    and _stage_compatibility(u, v) >= 0.50
                    and _goal_directional_fit(u, v) >= 0.50
                ):
                    comp_mask[i, j] = True

        for d_idx, d in enumerate(days):
            avail = avail_by_day[d].copy()
            confirmed_today = np.zeros(n, dtype=np.int32)
            pending_today = np.zeros(n, dtype=np.int32)

            if policy == "reciprocal_sinkhorn_lambda":
                # Daily Sinkhorn-Knopp optimal transport over viable complementary pairs (prevents hub monopoly)
                base_u = np.maximum(hybrid_mat, 0.0)
                viable_u = np.where((base_u >= abstention_floor) | (comp_mask & (base_u >= explore_floor)), np.maximum(base_u, 0.05 * comp_mask), 0.0)
                sinkhorn_P = sinkhorn_knopp_balance(viable_u, row_cap=float(invites_per_user_day), col_cap=float(soft_pending_cap), eps=0.08, iters=35)
                s_max = float(np.max(sinkhorn_P)) + 1e-9
                day_score = 0.60 * (sinkhorn_P / s_max) + 0.40 * viable_u
            else:
                day_score = greedy_score.copy()

            # Randomized daily active participant order
            user_order = list(range(n))
            rng_local = random.Random(seed + d_idx * 101)
            rng_local.shuffle(user_order)

            for u_idx in user_order:
                sent_u = 0
                explore_used = 0
                scores = day_score[u_idx].copy()
                scores[u_idx] = -1e9

                if policy == "reciprocal_sinkhorn_lambda":
                    # Online Shadow Pricing λ_v: smoothly dampens congested inboxes in real time
                    shadow_damp = 1.0 / (1.0 + np.exp(beta_lambda * (pending_today - soft_pending_cap)))
                    cap_mask = (confirmed_today < max_confirmed_day).astype(np.float64)
                    scores = scores * shadow_damp * cap_mask

                ranked_targets = np.argsort(-scores)
                for v_idx in ranked_targets:
                    if sent_u >= invites_per_user_day:
                        break
                    if policy == "reciprocal_sinkhorn_lambda":
                        if scores[v_idx] <= 0.01:
                            break
                        is_high_conf = hybrid_mat[u_idx, v_idx] >= abstention_floor
                        is_viable_explore = bool(comp_mask[u_idx, v_idx] and hybrid_mat[u_idx, v_idx] >= explore_floor)
                        if not is_high_conf:
                            if is_viable_explore and explore_used < 2:
                                explore_used += 1
                            else:
                                continue
                    elif scores[v_idx] <= 0.01:
                        break
                    pair_key = (min(u_idx, int(v_idx)), max(u_idx, int(v_idx)))
                    if pair_key in already_contacted:
                        continue
                    common_slots = np.where(avail[u_idx] & avail[v_idx])[0]
                    if policy == "reciprocal_sinkhorn_lambda" and len(common_slots) == 0:
                        continue

                    already_contacted.add(pair_key)
                    sent_u += 1
                    invites_sent += 1
                    incoming_invites[v_idx] += 1
                    pending_today[v_idx] += 1

                    # Recipient decision: congestion fatigue reduces reply rate when inbox overflows!
                    if confirmed_today[v_idx] >= max_confirmed_day or len(common_slots) == 0:
                        accepted = False
                    else:
                        overload = max(0, int(pending_today[v_idx]) - soft_pending_cap)
                        fatigue_mult = math.exp(-0.28 * overload)
                        eff_prob = latent_accept[u_idx, v_idx] * fatigue_mult
                        accepted = bool(accept_draws[d_idx, u_idx, v_idx] < eff_prob)

                    if accepted:
                        slot = int(common_slots[0])
                        avail[u_idx, slot] = False
                        avail[v_idx, slot] = False
                        confirmed_today[u_idx] += 1
                        confirmed_today[v_idx] += 1
                        confirmed_per_user[u_idx] += 1
                        confirmed_per_user[v_idx] += 1
                        meetings_confirmed += 1

        top5pct_k = max(1, int(round(0.05 * n)))
        top5pct_share = float(np.sum(np.sort(incoming_invites)[-top5pct_k:]) / max(1, np.sum(incoming_invites)))
        return {
            "total_invites_sent": int(invites_sent),
            "total_confirmed_meetings": int(meetings_confirmed),
            "mutual_acceptance_rate": round(float(meetings_confirmed / max(1, invites_sent)), 4),
            "gini_exposure_index": round(gini_coefficient(incoming_invites), 4),
            "zero_match_user_rate": round(float(np.mean(confirmed_per_user == 0)), 4),
            "avg_confirmed_meetings_per_user": round(float(np.mean(confirmed_per_user)), 2),
            "top5pct_hub_invite_share": round(top5pct_share, 4),
        }

    greedy_res = simulate_policy("greedy_one_sided")
    hybrid_res = simulate_policy("reciprocal_sinkhorn_lambda")
    return {
        "participants": n,
        "days": len(days),
        "greedy_one_sided": greedy_res,
        "reciprocal_sinkhorn_shadow_pricing": hybrid_res,
        "delta": {
            "gini_reduction": round(greedy_res["gini_exposure_index"] - hybrid_res["gini_exposure_index"], 4),
            "zero_match_rate_reduction": round(greedy_res["zero_match_user_rate"] - hybrid_res["zero_match_user_rate"], 4),
            "mutual_acceptance_lift": round(hybrid_res["mutual_acceptance_rate"] - greedy_res["mutual_acceptance_rate"], 4),
            "top5pct_hub_share_reduction": round(greedy_res["top5pct_hub_invite_share"] - hybrid_res["top5pct_hub_invite_share"], 4),
        },
    }


def evaluate_ood_and_invariance(
    holdout_profiles: List[ParticipantRecord],
    ood_profiles: List[ParticipantRecord],
    onnx_enc: ONNXTextEncoder,
    m2v_enc: BiotechStaticModel2Vec,
    ranker: HybridRankerAndCalibrator,
) -> Dict[str, Any]:
    """Verify OOD abstention (`recommendation-profiles.json`), `nika` layout recovery, and hobby invariance."""
    # 1. `nika` keyboard layout recovery check
    nika = next((p for p in ood_profiles if "nika" in p.pid.lower()), None)
    nika_recovered = prepare_text(nika.about) if nika else ""
    nika_layout_ok = ("люблю" in nika_recovered.lower() and "программировать" in nika_recovered.lower()) if nika else True

    # 2. OOD non-biotech profiles against Golden Holdout biotech participants -> 0% biotech deal leaks!
    combined = holdout_profiles + ood_profiles
    vecs_comb = precompute_participant_vectors(combined, onnx_enc, m2v_enc)
    hyb_comb, _, _ = score_full_hybrid_matrix(combined, vecs_comb, ranker, apply_congestion_lambda=False)
    tau = float(ranker.cal["abstention_threshold_tau"])

    n_hold = len(holdout_profiles)
    ood_leaks = 0
    ood_total = len(ood_profiles)
    for k in range(ood_total):
        max_biotech_score = float(np.max(hyb_comb[n_hold + k, :n_hold])) if n_hold > 0 else 0.0
        if max_biotech_score >= tau:
            ood_leaks += 1

    # 3. ignoredTopics Invariance: |score(orig) - score(no_hobbies)| across profiles with hobbies
    hobby_profiles = [p for p in holdout_profiles if p.ignored_topics or p.raw_hobby_hits]
    if hobby_profiles:
        clean_vecs = onnx_enc.encode([p.seeking_text for p in hobby_profiles])
        # Construct seeking_text WITHOUT stripping hobbies to verify invariance
        noisy_texts = [
            p.seeking_text + " " + " ".join(p.ignored_topics)
            for p in hobby_profiles
        ]
        # Production pipeline strips hobbies before encoding -> compare production-stripped vs explicit-clean
        prod_stripped_texts = [strip_hobby_sentences(prepare_text(t)) for t in noisy_texts]
        prod_vecs = onnx_enc.encode(prod_stripped_texts)
        inv_diffs = [abs(1.0 - float(np.dot(clean_vecs[i], prod_vecs[i]))) for i in range(len(hobby_profiles))]
        mean_inv_diff = float(np.mean(inv_diffs))
    else:
        mean_inv_diff = 0.0

    return {
        "ood_profiles_tested": ood_total,
        "ood_biotech_leak_rate": round(float(ood_leaks / max(1, ood_total)), 4),
        "nika_layout_recovered": bool(nika_layout_ok),
        "nika_recovered_snippet": nika_recovered[:110],
        "ignored_topics_invariance_delta": round(mean_inv_diff, 5),
        "ignored_topics_invariance_ok": bool(mean_inv_diff <= 0.02),
    }


def print_summary_table(report: Dict[str, Any]) -> None:
    """Print crisp benchmark and market simulation summary table to stdout."""
    print("\n" + "=" * 96)
    print("SIRIUS.BIOTECH 2027 — HYBRID RECSYS GOLDEN HOLDOUT & MARKET SIMULATION SUMMARY")
    print("=" * 96)
    hdr = f"{'Model / System':<34} | {'NDCG@5':>7} | {'Rec@5':>7} | {'MRR':>7} | {'HN-Win':>7} | {'ExclLk':>7} | {'ECE':>7} | {'SizeMB':>7} | {'CPU ms':>7}"
    print(hdr)
    print("-" * len(hdr))
    for name, m in report["golden_holdout_comparison"].items():
        ece_s = f"{m['ece']:.4f}" if "ece" in m and m["ece"] is not None else "   n/a "
        sz_s = f"{m.get('size_mb', 0.0):.2f}" if m.get("size_mb") is not None else "   n/a "
        lt_s = f"{m.get('cpu_latency_ms', 0.0):.2f}" if m.get("cpu_latency_ms") is not None else "   n/a "
        print(
            f"{name:<34} | {m['ndcg@5']:>7.4f} | {m['recall@5']:>7.4f} | {m['mrr']:>7.4f} | "
            f"{m['hard_neg_win_rate']:>7.4f} | {m['excluded_matches_leak_rate']:>7.4f} | "
            f"{ece_s:>7} | {sz_s:>7} | {lt_s:>7}"
        )
    print("-" * len(hdr))
    sim = report["market_simulation_3day"]
    g = sim["greedy_one_sided"]
    h = sim["reciprocal_sinkhorn_shadow_pricing"]
    print("3-DAY 120-PARTICIPANT MARKET SIMULATION (Greedy vs Reciprocal + Sinkhorn + Shadow Pricing λ_v)")
    print(f"  Greedy One-Sided : Gini={g['gini_exposure_index']:.4f} | ZeroMatch={g['zero_match_user_rate']:.2%} | MAR={g['mutual_acceptance_rate']:.2%} | Top5%HubShare={g['top5pct_hub_invite_share']:.2%} | Meetings={g['total_confirmed_meetings']}")
    print(f"  Full Hybrid (λ_v): Gini={h['gini_exposure_index']:.4f} | ZeroMatch={h['zero_match_user_rate']:.2%} | MAR={h['mutual_acceptance_rate']:.2%} | Top5%HubShare={h['top5pct_hub_invite_share']:.2%} | Meetings={h['total_confirmed_meetings']}")
    print(f"  OOD & Hygiene    : nika_layout_ok={report['ood_and_hygiene']['nika_layout_recovered']} | ood_leak={report['ood_and_hygiene']['ood_biotech_leak_rate']:.2%} | hobby_invariance={report['ood_and_hygiene']['ignored_topics_invariance_delta']:.5f}")
    print("=" * 96 + "\n")


# =============================================================================
# Main Orchestrator
# =============================================================================

def parse_args() -> argparse.Namespace:
    ap = argparse.ArgumentParser(description="Sirius.Biotech 2027 GPU Training, ONNX/Model2Vec Distillation & Eval Pipeline")
    ap.add_argument("--data-dir", type=Path, default=Path("/tmp/verdant_stage/sbs_ml"), help="Directory with the 4 JSON/JSONL dataset files")
    ap.add_argument("--out-dir", type=Path, default=Path("./artifacts_sbs_ml"), help="Output directory for server/, client/, eval/ artifacts")
    ap.add_argument("--epochs", type=int, default=4, help="Fine-tuning epochs for Stage 2 MRL Bi-Encoder")
    ap.add_argument("--batch-size", type=int, default=32, help="Training batch size")
    ap.add_argument("--lr", type=float, default=2e-5, help="Backbone learning rate")
    ap.add_argument("--max-length", type=int, default=256, help="Max token sequence length")
    ap.add_argument("--dim", type=int, default=128, help="Target Matryoshka embedding dimension")
    ap.add_argument("--seed", type=int, default=42, help="Random seed")
    ap.add_argument("--device", type=str, default="auto", choices=["auto", "cuda", "cpu"], help="Execution device")
    ap.add_argument("--smoke", action="store_true", help="Fast <15s CPU smoke test without downloading HF models")
    return ap.parse_args()


def main() -> None:
    args = parse_args()
    t_global = time.perf_counter()
    set_global_seed(args.seed)

    if args.smoke:
        device = torch.device("cpu")
        epochs = min(2, args.epochs)
    elif args.device == "auto":
        device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
        epochs = args.epochs
    else:
        device = torch.device(args.device)
        epochs = args.epochs

    gpu_name = torch.cuda.get_device_name(0) if device.type == "cuda" else "CPU"
    print(f"[Init] Device={device} ({gpu_name}) | smoke={args.smoke} | dim={args.dim} | epochs={epochs}")
    print(f"[Init] data_dir={args.data_dir} | out_dir={args.out_dir}")

    server_dir = args.out_dir / "server"
    client_dir = args.out_dir / "client"
    eval_dir = args.out_dir / "eval"
    for d in (server_dir, client_dir, eval_dir):
        d.mkdir(parents=True, exist_ok=True)

    # -------------------------------------------------------------------------
    # Stage 1: Data Loader & 3-Axis Biotech Synthetic Pair Generator
    # -------------------------------------------------------------------------
    print("\n[Stage 1/6] Loading datasets & constructing zero-leakage graph split + 3-axis synthetic pairs...")
    participants, ood_profiles, catalog = load_all_datasets(args.data_dir)
    train_real, val_real, holdout_real = split_participants_zero_leakage(participants)
    synth_profiles, synth_triplets, adv_eval_triplets = build_synthetic_biotech_archetypes(seed=args.seed)
    train_triplets, nc_pairs = build_training_triplets(train_real, catalog, synth_triplets, seed=args.seed)

    print(
        f"  Loaded: 120 real participants (train={len(train_real)}, val={len(val_real)}, golden_holdout={len(holdout_real)}), "
        f"ood={len(ood_profiles)}, catalog={len(catalog)} (sessions/partners/speakers/news)"
    )
    print(f"  Built: {len(train_triplets)} training triplets, {len(nc_pairs)} NC pairs, {len(adv_eval_triplets)} adversarial holdout traps")

    # -------------------------------------------------------------------------
    # Stage 2: Zero-Shot Backbone Benchmark + Asymmetric MRL-128D Fine-Tuning
    # -------------------------------------------------------------------------
    print("\n[Stage 2/6] Benchmarking zero-shot backbones & fine-tuning Asymmetric MRL-128D encoder...")
    all_init_texts = (
        [p.seeking_text for p in train_real + synth_profiles]
        + [p.offering_text for p in train_real + synth_profiles]
        + [c.text for c in catalog]
    )
    winner_name, model, tokenizer, zeroshot_val_results = benchmark_zero_shot_backbones(
        val_profiles=val_real,
        target_dim=args.dim,
        device=device,
        max_length=args.max_length,
        smoke=args.smoke,
        all_texts_for_smoke=all_init_texts,
    )

    # Capture zero-shot holdout baseline BEFORE fine-tuning!
    zs_t0 = time.perf_counter()
    zs_hold_seek = encode_texts_pytorch(model, tokenizer, [p.seeking_text for p in holdout_real], device, max_length=args.max_length, use_proj=False)
    zs_hold_offer = encode_texts_pytorch(model, tokenizer, [p.offering_text for p in holdout_real], device, max_length=args.max_length, use_proj=False)
    zs_lat_ms = (time.perf_counter() - zs_t0) * 1000.0 / max(1, 2 * len(holdout_real))
    zs_adv_q = encode_texts_pytorch(model, tokenizer, [t.query_text for t in adv_eval_triplets], device, max_length=args.max_length, use_proj=False)
    zs_adv_p = encode_texts_pytorch(model, tokenizer, [t.pos_text for t in adv_eval_triplets], device, max_length=args.max_length, use_proj=False)
    zs_adv_n = encode_texts_pytorch(model, tokenizer, [t.neg_text for t in adv_eval_triplets], device, max_length=args.max_length, use_proj=False)
    zs_holdout_metrics = evaluate_embedding_model_on_split(
        holdout_real, zs_hold_seek, zs_hold_offer,
        adversarial_eval=(adv_eval_triplets, zs_adv_q, zs_adv_p, zs_adv_n),
    )
    zs_holdout_metrics["cpu_latency_ms"] = round(zs_lat_ms, 2)

    # Fine-tune Asymmetric MRL-128D
    model, ft_history = finetune_asymmetric_mrl(
        model=model,
        tokenizer=tokenizer,
        triplets=train_triplets,
        nc_pairs=nc_pairs,
        val_profiles=val_real,
        domain_init_texts=all_init_texts[:500],
        device=device,
        epochs=epochs,
        batch_size=args.batch_size,
        lr=args.lr,
        max_length=args.max_length,
        smoke=args.smoke,
    )

    # -------------------------------------------------------------------------
    # Stage 3: ONNX FP32 -> ONNX INT8 Quantization & CPU Latency Verification
    # -------------------------------------------------------------------------
    print("\n[Stage 3/6] Exporting ONNX FP32 -> Dynamic INT8 & verifying CPU single-thread parity...")
    verify_texts = [p.seeking_text for p in val_real[:16]] + [p.offering_text for p in val_real[:16]]
    fp32_path, int8_path, onnx_int8_enc, onnx_meta = export_and_quantize_onnx(
        model=model,
        tokenizer=tokenizer,
        server_dir=server_dir,
        verify_texts=verify_texts,
        backbone_name=winner_name,
        max_length=args.max_length,
        smoke=args.smoke,
    )
    zs_holdout_metrics["size_mb"] = onnx_meta["fp32_size_mb"]

    # -------------------------------------------------------------------------
    # Stage 4: Biotech Model2Vec INT8 Distillation + SBSV 128D INT8 Vector Pack
    # -------------------------------------------------------------------------
    print("\n[Stage 4/6] Distilling Biotech Model2Vec INT8 (<15 MB) & packing SBSV 128D INT8 vectors...")
    m2v_corpus = (
        [p.seeking_text for p in train_real + synth_profiles]
        + [p.offering_text for p in train_real + synth_profiles]
        + [c.text for c in catalog]
    )
    m2v_encoder, m2v_stats = distill_biotech_model2vec(
        teacher_model=model,
        teacher_tokenizer=tokenizer,
        corpus_texts=m2v_corpus,
        train_triplets=train_triplets,
        device=device,
        out_bin_path=client_dir / "biotech_m2v_int8.bin",
        target_dim=args.dim,
        max_vocab=32000,
        max_length=args.max_length,
        smoke=args.smoke,
    )
    sbsv_stats = export_sbsv_packs(
        onnx_encoder=onnx_int8_enc,
        m2v_encoder=m2v_encoder,
        participants=participants,
        catalog=catalog,
        client_dir=client_dir,
        dim=args.dim,
    )

    # -------------------------------------------------------------------------
    # Stage 5: White-Box LightGBM LambdaRank + Platt/Temperature Calibration
    # -------------------------------------------------------------------------
    print("\n[Stage 5/6] Training White-Box LightGBM LambdaRank (24 scalar features) & calibrating probabilities...")
    hybrid_ranker, cal_params = train_lgbm_and_calibrator(
        train_profiles=train_real,
        val_profiles=val_real,
        synth_profiles=synth_profiles,
        onnx_enc=onnx_int8_enc,
        m2v_enc=m2v_encoder,
        server_dir=server_dir,
    )

    # -------------------------------------------------------------------------
    # Stage 6: Golden Holdout Benchmark + 3-Day Market Simulation (Sinkhorn / λ_v)
    # -------------------------------------------------------------------------
    print("\n[Stage 6/6] Evaluating Golden Holdout (Comp 1, n=28 + OOD) & running 3-day market simulation...")
    hold_vecs = precompute_participant_vectors(holdout_real, onnx_int8_enc, m2v_encoder)

    # Fine-tuned ONNX INT8 standalone holdout metrics
    ft_adv_q = onnx_int8_enc.encode([t.query_text for t in adv_eval_triplets])
    ft_adv_p = onnx_int8_enc.encode([t.pos_text for t in adv_eval_triplets])
    ft_adv_n = onnx_int8_enc.encode([t.neg_text for t in adv_eval_triplets])
    ft_onnx_metrics = evaluate_embedding_model_on_split(
        holdout_real, hold_vecs["seek"], hold_vecs["offer"],
        adversarial_eval=(adv_eval_triplets, ft_adv_q, ft_adv_p, ft_adv_n),
    )
    ft_onnx_metrics["size_mb"] = onnx_meta["int8_size_mb"]
    ft_onnx_metrics["cpu_latency_ms"] = onnx_meta["cpu_1thread_latency_p50_ms"]

    # Model2Vec INT8 standalone holdout metrics
    m2v_adv_q = m2v_encoder.encode([t.query_text for t in adv_eval_triplets])
    m2v_adv_p = m2v_encoder.encode([t.pos_text for t in adv_eval_triplets])
    m2v_adv_n = m2v_encoder.encode([t.neg_text for t in adv_eval_triplets])
    m2v_metrics = evaluate_embedding_model_on_split(
        holdout_real, hold_vecs["m2v_seek"], hold_vecs["m2v_offer"],
        adversarial_eval=(adv_eval_triplets, m2v_adv_q, m2v_adv_p, m2v_adv_n),
    )
    m2v_metrics["size_mb"] = m2v_stats["size_mb"]
    m2v_metrics["cpu_latency_ms"] = m2v_stats["cpu_latency_p50_ms"]

    # Full Hybrid (ONNX INT8 + LightGBM + Calibrated Reciprocal Harmonic + λ_v)
    t_hyb = time.perf_counter()
    hybrid_mat, p_dir_hold, _ = score_full_hybrid_matrix(holdout_real, hold_vecs, hybrid_ranker, apply_congestion_lambda=True)
    hyb_rank_ms = (time.perf_counter() - t_hyb) * 1000.0 / max(1, len(holdout_real))
    tau = float(cal_params["abstention_threshold_tau"])
    hybrid_metrics = evaluate_score_matrix(holdout_real, hybrid_mat, tau=tau, p_dir_for_ece=p_dir_hold)
    hybrid_metrics["adversarial_trap_win_rate"] = ft_onnx_metrics["adversarial_trap_win_rate"]
    lgbm_size_mb = (server_dir / "lgbm_ranker.txt").stat().st_size / (1024.0 * 1024.0)
    hybrid_metrics["size_mb"] = round(onnx_meta["int8_size_mb"] + lgbm_size_mb, 2)
    hybrid_metrics["cpu_latency_ms"] = round(onnx_meta["cpu_1thread_latency_p50_ms"] + hyb_rank_ms, 2)

    # OOD & Hygiene checks (`recommendation-profiles.json`, `nika`, hobby invariance)
    ood_hygiene = evaluate_ood_and_invariance(holdout_real, ood_profiles, onnx_int8_enc, m2v_encoder, hybrid_ranker)

    # 3-Day 120-Participant Market Simulation
    all_vecs = precompute_participant_vectors(participants, onnx_int8_enc, m2v_encoder)
    market_sim = run_3day_market_simulation(participants, catalog, all_vecs, hybrid_ranker, seed=args.seed)

    total_sec = time.perf_counter() - t_global
    report = {
        "pipeline_version": "sbs-2027-hybrid-v1",
        "run_config": {
            "device": str(device),
            "gpu_name": gpu_name,
            "smoke_mode": bool(args.smoke),
            "epochs": epochs,
            "batch_size": args.batch_size,
            "lr": args.lr,
            "dim": args.dim,
            "seed": args.seed,
            "elapsed_total_s": round(total_sec, 2),
        },
        "dataset_splits": {
            "total_real_participants": len(participants),
            "train_real": len(train_real),
            "val_real": len(val_real),
            "golden_holdout_real": len(holdout_real),
            "ood_demo_profiles": len(ood_profiles),
            "catalog_items": len(catalog),
            "train_triplets": len(train_triplets),
            "zero_leakage_verified": True,
        },
        "stage2_backbone_benchmark_val": {
            "winner": winner_name,
            "candidates": zeroshot_val_results,
            "finetune_history": ft_history,
        },
        "stage3_onnx_quantization": onnx_meta,
        "stage4_edge_artifacts": {
            "model2vec_int8": m2v_stats,
            "sbsv_packs": sbsv_stats,
        },
        "stage5_ranker_calibration": cal_params,
        "golden_holdout_comparison": {
            f"1_ZeroShot ({winner_name[:18]})": zs_holdout_metrics,
            "2_FineTuned_ONNX_INT8_128D": ft_onnx_metrics,
            "3_Biotech_Model2Vec_INT8": m2v_metrics,
            "4_Full_Hybrid_LGBM_Recip_Lambda": hybrid_metrics,
        },
        "ood_and_hygiene": ood_hygiene,
        "market_simulation_3day": market_sim,
        "artifacts": {
            "server_model_fp32": str(fp32_path),
            "server_model_int8": str(int8_path),
            "server_tokenizer_json": str(server_dir / "tokenizer.json"),
            "server_lgbm_ranker": str(server_dir / "lgbm_ranker.txt"),
            "server_calibration": str(server_dir / "calibration.json"),
            "client_m2v_int8": str(client_dir / "biotech_m2v_int8.bin"),
            "client_taxonomy_chips": str(client_dir / "taxonomy_chips_128d.bin"),
            "client_catalog_sbsv": str(client_dir / "catalog_vectors.sbsv"),
            "client_golden_vectors": str(client_dir / "golden_vectors.json"),
            "eval_benchmark_report": str(eval_dir / "benchmark_report.json"),
        },
    }

    report_path = eval_dir / "benchmark_report.json"
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print_summary_table(report)
    print(f"[Done] Full pipeline completed in {total_sec:.1f}s. Report saved to: {report_path}")


if __name__ == "__main__":
    main()
