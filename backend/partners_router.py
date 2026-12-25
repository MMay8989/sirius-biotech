"""Exhibitors & Partners catalog router with Shared Booth Profile Skill-Based Round-Robin booking."""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from typing import Callable

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, ConfigDict, Field, field_validator

router = APIRouter(tags=["partners"])

COOKIE_NAME = "sbs_admin"
MSK = timezone(timedelta(hours=3))
SLOT_DURATION_MINUTES = 15
_db_fn: Callable | None = None

_CTRL_CHAR_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")

_SPECIALTY_EXACT_TOKENS: dict[str, tuple[str, ...]] = {
    "BD": ("bd", "b&d"),
    "R&D": ("r&d", "rnd", "rd", "lab"),
    "HR": ("hr", "intern", "interns"),
    "GMP": ("gmp", "glp", "qc", "qa", "cdmo", "cmo"),
}

# P2-08: Word-prefix stems (NEVER arbitrary substrings!) so e.g. 'работ' never matches
# 'наработка'/'обработка'/'отработка', 'intern' never matches 'internal', and
# 'контрактное производство' routes to GMP instead of BD.
_SPECIALTY_PREFIXES: dict[str, tuple[str, ...]] = {
    "BD": (
        "business",
        "partner",
        "licens",
        "in-licens",
        "out-licens",
        "sales",
        "commercial",
        "deal",
        "invest",
        "лицензир",
        "партнер",
        "коммерц",
        "продаж",
        "бизнес",
        "сделк",
        "инвест",
        "медиа",
        "интервью",
        "пресс",
        "поставк",
    ),
    "R&D": (
        "research",
        "science",
        "scientif",
        "preclinical",
        "clinical",
        "discovery",
        "assay",
        "bioinfo",
        "наук",
        "научн",
        "исслед",
        "доклиник",
        "клиник",
        "разработ",
        "биоаналит",
        "молекул",
        "клеточ",
        "генн",
        "мрнк",
        "рнк",
        "наработ",
        "отработ",
    ),
    "HR": (
        "career",
        "job",
        "internship",
        "vacanc",
        "hiring",
        "recruit",
        "talent",
        "карьер",
        "ваканс",
        "стажиров",
        "работ",
        "найм",
        "резюме",
        "талант",
        "рекрут",
        "трудоустройств",
    ),
    "GMP": (
        "manufactur",
        "production",
        "scale",
        "fill",
        "validat",
        "regulat",
        "quality",
        "производ",
        "фармпроизвод",
        "масштаб",
        "валидац",
        "качеств",
        "регулят",
        "стерил",
        "фильтрац",
        "оборудован",
        "биореакт",
    ),
}

# P2-09: Canonical modality alias map bridging RecSys / MicroOnboarding / Partners catalog IDs
_MODALITY_ALIAS_MAP: dict[str, str] = {
    "small_molecules": "small_molecules",
    "small_molecule": "small_molecules",
    "biologics": "biologics",
    "biologics_adc": "biologics",
    "biologics_mab_adc": "biologics",
    "cell_gene_therapy": "cell_gene_therapy",
    "cell_gene": "cell_gene_therapy",
    "rna_mrna": "rna_mrna",
    "rna_lnp": "rna_mrna",
    "rna_mrna_lnp": "rna_mrna",
    "diagnostics_ai": "diagnostics_ai",
    "diagnostics_ai_bio": "diagnostics_ai",
    "gmp_manufacturing": "gmp_manufacturing",
    "gmp_cdmo": "gmp_manufacturing",
    "gmp_cdmo_analytical": "gmp_manufacturing",
}


def _make_reps(booth_number: int, company_short: str, names: tuple[str, str, str, str, str, str]) -> list[dict]:
    """Build 6 Shared Booth Profile representatives (2 BD, 2 R&D, 2 HR) for Skill-Based Round-Robin."""
    specs = (
        ("bd-1", names[0], "Руководитель по развитию бизнеса (BD)", "BD"),
        ("bd-2", names[1], "Менеджер по партнёрингу и лицензированию (BD)", "BD"),
        ("rd-1", names[2], "Директор по научным разработкам (R&D)", "R&D"),
        ("rd-2", names[3], "Ведущий научный эксперт (R&D)", "R&D"),
        ("hr-1", names[4], "Руководитель направления HR и карьеры (HR)", "HR"),
        ("hr-2", names[5], "Менеджер по подбору и стажировкам (HR)", "HR"),
    )
    return [
        {
            "id": f"rep-{booth_number}-{suffix}",
            "name": full_name,
            "title": f"{role_title}, {company_short}",
            "specialty": specialty,
        }
        for suffix, full_name, role_title, specialty in specs
    ]


SEED_PARTNERS: list[dict] = [
    {
        "id": "partner-booth-9",
        "name": "ТД ХИММЕД",
        "category": "reagents",
        "tier": "gold",
        "booth_number": 9,
        "floor2_place_id": "booth_9",
        "map_zone_id": "stand-9",
        "description": "Крупнейший поставщик химических реактивов, растворителей высокой чистоты, фармсубстанций и аналитического оборудования для R&D и фармацевтических лабораторий.",
        "website": "https://chimmed.ru",
        "modalities": ["small_molecules", "biologics", "gmp_manufacturing"],
        "therapeutic_areas": ["platform_agnostic", "oncology"],
        "seeking_tags": ["R&D лаборатории", "Фармпроизводители", "Центры доклиники"],
        "offering_tags": ["Реактивы для хроматографии и масс-спектрометрии", "Фармсубстанции", "Лабораторное оборудование", "Оснащение фармпроизводства"],
        "reps": _make_reps(9, "ТД ХИММЕД", (
            "Андрей Соколов", "Марина Волкова", "Дмитрий Кузнецов", "Елена Орлова", "Сергей Морозов", "Ольга Лебедева",
        )),
    },
    {
        "id": "partner-booth-10",
        "name": "Eminence",
        "category": "equipment",
        "tier": "silver",
        "booth_number": 10,
        "floor2_place_id": "booth_10",
        "map_zone_id": "stand-10",
        "description": "Технологические решения для биофармацевтических производств: биореакторы, одноразовые системы, хроматографические линии и инжиниринг чистых помещений.",
        "website": "",
        "modalities": ["biologics", "cell_gene_therapy", "gmp_manufacturing"],
        "therapeutic_areas": ["platform_agnostic"],
        "seeking_tags": ["Биофарм-производители", "Контрактные производства", "Масштабирование биопроцессов"],
        "offering_tags": ["Биореакторы", "Одноразовые системы", "Хроматография", "Чистые помещения"],
        "reps": _make_reps(10, "Eminence", (
            "Игорь Белов", "Анна Ковалёва", "Павел Смирнов", "Наталья Зимина", "Виктор Фёдоров", "Татьяна Громова",
        )),
    },
    {
        "id": "partner-booth-11",
        "name": "Компания Хеликон",
        "category": "reagents",
        "tier": "gold",
        "booth_number": 11,
        "floor2_place_id": "booth_11",
        "map_zone_id": "stand-11",
        "description": "Комплексное оснащение молекулярно-биологических, генетических и клеточных лабораторий: реагенты, платформы секвенирования и ПЦР, пластик и сервис.",
        "website": "https://helicon.ru",
        "modalities": ["cell_gene_therapy", "rna_mrna", "diagnostics_ai"],
        "therapeutic_areas": ["oncology", "rare_orphan", "platform_agnostic"],
        "seeking_tags": ["Генетические лаборатории", "Биотех-стартапы", "Научные центры"],
        "offering_tags": ["Реагенты молекулярной биологии", "Секвенирование и ПЦР", "Оборудование клеточных культур", "Сервис"],
        "reps": _make_reps(11, "Компания Хеликон", (
            "Максим Петров", "Екатерина Новикова", "Алексей Тихонов", "Юлия Романова", "Константин Егоров", "Ирина Захарова",
        )),
    },
    {
        "id": "partner-booth-12",
        "name": "ДИАЭМ",
        "category": "equipment",
        "tier": "gold",
        "booth_number": 12,
        "floor2_place_id": "booth_12",
        "map_zone_id": "stand-12",
        "description": "Поставщик научного, лабораторного и биотехнологического оборудования, реагентов и расходных материалов для биофармацевтики и лабораторий контроля качества.",
        "website": "https://dia-m.ru",
        "modalities": ["biologics", "small_molecules", "diagnostics_ai", "gmp_manufacturing"],
        "therapeutic_areas": ["platform_agnostic", "immunology"],
        "seeking_tags": ["Контроль качества", "Биотех R&D", "Университетские лаборатории"],
        "offering_tags": ["Аналитическое оборудование", "Биореакторы и шейкеры", "Расходные материалы", "Валидация оборудования"],
        "reps": _make_reps(12, "ДИАЭМ", (
            "Владимир Зайцев", "Светлана Мельникова", "Артём Киселёв", "Дарья Павлова", "Роман Васильев", "Ксения Никитина",
        )),
    },
    {
        "id": "partner-booth-13",
        "name": "BioEngine",
        "category": "biotech",
        "tier": "silver",
        "booth_number": 13,
        "floor2_place_id": "booth_13",
        "map_zone_id": "stand-13",
        "description": "Разработчик химически определённых бессывороточных питательных сред, добавок и решений для культивирования клеточных линий и производства вирусных векторов.",
        "website": "",
        "modalities": ["biologics", "cell_gene_therapy", "gmp_manufacturing"],
        "therapeutic_areas": ["oncology", "rare_orphan", "platform_agnostic"],
        "seeking_tags": ["Разработчики моноклональных антител и ADC", "Производители вирусных векторов (AAV)", "Производственные партнёры"],
        "offering_tags": ["Среды для клеточных культур", "Оптимизация процессов культивирования", "Индивидуальные среды для фармпроизводства"],
        "reps": _make_reps(13, "BioEngine", (
            "Денис Поляков", "Алиса Комарова", "Николай Виноградов", "Вера Богданова", "Григорий Макаров", "Софья Ильина",
        )),
    },
    {
        "id": "partner-booth-14",
        "name": "Озон фармацевтика / Мабскейл",
        "category": "pharma",
        "tier": "platinum",
        "booth_number": 14,
        "floor2_place_id": "booth_14",
        "map_zone_id": "stand-14",
        "description": "Фармацевтическая группа полного цикла и биотехнологическая компания «Мабскейл»: R&D, доклиника, клинические исследования и фармпроизводство моноклональных антител и биосимиляров.",
        "website": "https://ozonpharm.ru",
        "modalities": ["biologics", "small_molecules", "gmp_manufacturing"],
        "therapeutic_areas": ["oncology", "immunology", "metabolic_infectious"],
        "seeking_tags": ["Лицензирование биопрепаратов", "Совместная разработка моноклональных антител и ADC", "Доклинические разработки"],
        "offering_tags": ["Полный цикл моноклональных антител", "Фармпроизводство биосимиляров", "Клинические исследования и регистрация в РФ/ЕАЭС"],
        "reps": _make_reps(14, "Озон фармацевтика / Мабскейл", (
            "Александр Гусев", "Виктория Тимофеева", "Евгений Крылов", "Полина Фролова", "Михаил Калинин", "Надежда Антонова",
        )),
    },
    {
        "id": "partner-booth-15",
        "name": "Физлабприбор",
        "category": "equipment",
        "tier": "standard",
        "booth_number": 15,
        "floor2_place_id": "booth_15",
        "map_zone_id": "stand-15",
        "description": "Поставщик систем стерилизующей фильтрации, хроматографии, тангенциальной фильтрации и микробиологического контроля для фармацевтических площадок.",
        "website": "https://fizlabpribor.ru",
        "modalities": ["biologics", "gmp_manufacturing", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic"],
        "seeking_tags": ["Отделы микробиологии и контроля качества", "Фармацевтические производства"],
        "offering_tags": ["Стерилизующая фильтрация", "Тангенциальная мембранная фильтрация", "Микробиологический мониторинг"],
        "reps": _make_reps(15, "Физлабприбор", (
            "Олег Степанов", "Людмила Давыдова", "Илья Герасимов", "Мария Савельева", "Антон Власов", "Галина Жукова",
        )),
    },
    {
        "id": "partner-booth-16",
        "name": "Лакопа",
        "category": "equipment",
        "tier": "standard",
        "booth_number": 16,
        "floor2_place_id": "booth_16",
        "map_zone_id": "stand-16",
        "description": "Инженерные решения для стерильного розлива, первичной упаковки, укупорочных систем и квалификации фармацевтического оборудования.",
        "website": "",
        "modalities": ["gmp_manufacturing", "biologics", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic"],
        "seeking_tags": ["Производители инъекционных форм", "Фармзаводы и контрактные производства"],
        "offering_tags": ["Стерильный розлив и фасовка", "Укупорочные материалы", "Квалификация оборудования"],
        "reps": _make_reps(16, "Лакопа", (
            "Станислав Ершов", "Оксана Баранова", "Кирилл Мартынов", "Евгения Соловьёва", "Юрий Титов", "Лариса Кузьмина",
        )),
    },
    {
        "id": "partner-booth-17",
        "name": "Артбиолент",
        "category": "biotech",
        "tier": "silver",
        "booth_number": 17,
        "floor2_place_id": "booth_17",
        "map_zone_id": "stand-17",
        "description": "Биотехнологическая компания в области лентивирусных векторов, клеточной инженерии и платформенных инструментов для создания CAR-T и генной терапии.",
        "website": "",
        "modalities": ["cell_gene_therapy", "rna_mrna"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology"],
        "seeking_tags": ["Клинические центры CAR-T", "Инвестиции и совместная разработка", "Группы генной терапии"],
        "offering_tags": ["Лентивирусные векторы", "Клеточные линии", "Аналитика титра и безопасности"],
        "reps": _make_reps(17, "Артбиолент", (
            "Георгий Лазарев", "Кристина Денисова", "Тимур Воронов", "Алёна Никифорова", "Валерий Медведев", "Диана Тарасова",
        )),
    },
    {
        "id": "partner-booth-18",
        "name": "АстраЗенека",
        "category": "pharma",
        "tier": "platinum",
        "booth_number": 18,
        "floor2_place_id": "booth_18",
        "map_zone_id": "stand-18",
        "description": "Глобальная научно-ориентированная биофармацевтическая компания с фокусом на онкологию, орфанные, кардиометаболические, респираторные и иммунологические заболевания.",
        "website": "https://astrazeneca.ru",
        "modalities": ["biologics", "small_molecules", "cell_gene_therapy", "rna_mrna"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology", "metabolic_infectious"],
        "seeking_tags": ["Лицензирование инновационных разработок", "Биомаркеры и трансляционная медицина", "Клинические исследования"],
        "offering_tags": ["Глобальный партнёринг R&D", "Совместные научные программы", "Менторство стартапов", "Локализация"],
        "reps": _make_reps(18, "АстраЗенека", (
            "Елена Короткова", "Сергей Чернов", "Анна Миронова", "Алексей Кудрявцев", "Дмитрий Сидоров", "Мария Филатова",
        )),
    },
    {
        "id": "partner-booth-19",
        "name": "Генериум",
        "category": "pharma",
        "tier": "platinum",
        "booth_number": 19,
        "floor2_place_id": "booth_19",
        "map_zone_id": "stand-19",
        "description": "Лидер российской биофармацевтики: полный цикл разработки и фармпроизводства оригинальных биопрепаратов, средств для орфанных заболеваний, клеточной и генной терапии.",
        "website": "https://generium.ru",
        "modalities": ["biologics", "cell_gene_therapy", "gmp_manufacturing"],
        "therapeutic_areas": ["rare_orphan", "oncology", "immunology", "cns_neuro"],
        "seeking_tags": ["Доклинические и клинические кандидаты", "Генная и клеточная терапия", "Трансфер из вузов"],
        "offering_tags": ["Полный цикл R&D и фармпроизводства", "Доклинические и клинические исследования", "Лицензирование и совместная разработка"],
        "reps": _make_reps(19, "Генериум", (
            "Иван Попов", "Ольга Семёнова", "Никита Алексеев", "Татьяна Маслова", "Вадим Андреев", "Екатерина Беляева",
        )),
    },
    {
        "id": "partner-booth-20",
        "name": "Биолайн",
        "category": "equipment",
        "tier": "gold",
        "booth_number": 20,
        "floor2_place_id": "booth_20",
        "map_zone_id": "stand-20",
        "description": "Поставщик аналитического, клеточного и диагностического оборудования: проточная цитометрия, секвенирование, автоматизация пробоподготовки и реагентика.",
        "website": "https://bioline.ru",
        "modalities": ["diagnostics_ai", "cell_gene_therapy", "biologics"],
        "therapeutic_areas": ["oncology", "immunology", "platform_agnostic"],
        "seeking_tags": ["Иммунологические лаборатории", "Диагностические центры", "Фармацевтический R&D"],
        "offering_tags": ["Проточная цитометрия", "Секвенирование и ПЦР", "Автоматизация лабораторий", "Реагенты и сервис"],
        "reps": _make_reps(20, "Биолайн", (
            "Фёдор Козлов", "Анастасия Дмитриева", "Егор Васильев", "Валерия Карпова", "Пётр Назаров", "Жанна Абрамова",
        )),
    },
    {
        "id": "partner-booth-21",
        "name": "НИИ ХимРар",
        "category": "cro_cdmo",
        "tier": "platinum",
        "booth_number": 21,
        "floor2_place_id": "booth_21",
        "map_zone_id": "stand-21",
        "description": "Интегрированный исследовательский центр: контрактная медицинская химия, скрининг, фармакокинетика и токсикология, доклинические исследования и масштабирование технологий синтеза АФС.",
        "website": "https://chemrar.ru",
        "modalities": ["small_molecules", "biologics", "rna_mrna", "diagnostics_ai"],
        "therapeutic_areas": ["oncology", "cns_neuro", "metabolic_infectious", "immunology"],
        "seeking_tags": ["Биотех-стартапы и фармзаказчики", "Совместная разработка малых молекул", "Грантовые консорциумы"],
        "offering_tags": ["Медицинская химия и синтез", "Фармакокинетика и токсикология", "Доклинические исследования", "Масштабирование АФС"],
        "reps": _make_reps(21, "НИИ ХимРар", (
            "Роман Иващенко", "Наталья Григорьева", "Владислав Логинов", "Ирина Шевченко", "Аркадий Пономарёв", "Елена Яковлева",
        )),
    },
    {
        "id": "partner-booth-22",
        "name": "Биомирикс",
        "category": "biotech",
        "tier": "silver",
        "booth_number": 22,
        "floor2_place_id": "booth_22",
        "map_zone_id": "stand-22",
        "description": "Биотехнологический разработчик мультиомиксных платформ, биоинформатического поиска мишеней и AI-инженерии терапевтических белков и систем доставки.",
        "website": "",
        "modalities": ["diagnostics_ai", "rna_mrna", "biologics"],
        "therapeutic_areas": ["oncology", "immunology", "rare_orphan"],
        "seeking_tags": ["Фармпартнёры для валидации мишеней", "Венчурные инвесторы ранних стадий", "Клинические биобанки"],
        "offering_tags": ["Мультиомиксный поиск мишеней", "AI-дизайн антител и пептидов", "Биоинформатика"],
        "reps": _make_reps(22, "Биомирикс", (
            "Леонид Сафонов", "Вероника Ефимова", "Степан Крылов", "Александра Кулакова", "Борис Федотов", "Маргарита Колесникова",
        )),
    },
    {
        "id": "partner-booth-23",
        "name": "Владисарт",
        "category": "equipment",
        "tier": "silver",
        "booth_number": 23,
        "floor2_place_id": "booth_23",
        "map_zone_id": "stand-23",
        "description": "Российский производитель мембранных фильтров, капсул и кассет тангенциальной фильтрации для биофармацевтики, вакцинного и LNP-производства.",
        "website": "https://vladisart.ru",
        "modalities": ["gmp_manufacturing", "biologics", "rna_mrna"],
        "therapeutic_areas": ["platform_agnostic", "metabolic_infectious"],
        "seeking_tags": ["Биофармзаводы", "Производители вакцин и LNP", "Контрактные производства"],
        "offering_tags": ["Капсульные и патронные фильтры", "Кассеты тангенциальной фильтрации", "Валидация фильтрации для фармпроизводства"],
        "reps": _make_reps(23, "Владисарт", (
            "Вячеслав Сорокин", "Елена Коновалова", "Глеб Артемьев", "Нина Русакова", "Олег Быков", "Светлана Максимова",
        )),
    },
    {
        "id": "partner-booth-24",
        "name": "Биолабмикс",
        "category": "reagents",
        "tier": "gold",
        "booth_number": 24,
        "floor2_place_id": "booth_24",
        "map_zone_id": "stand-24",
        "description": "Отечественный производитель ферментов, модифицированных нуклеотидов, кэп-аналогов для синтеза мРНК, наборов для ПЦР и секвенирования, а также реагентов для редактирования генома.",
        "website": "https://biolabmix.ru",
        "modalities": ["rna_mrna", "cell_gene_therapy", "diagnostics_ai"],
        "therapeutic_areas": ["platform_agnostic", "oncology", "metabolic_infectious"],
        "seeking_tags": ["Разработчики мРНК-препаратов", "Диагностические компании", "Научные институты"],
        "offering_tags": ["Ферменты и кэпы для мРНК", "Модифицированные нуклеотиды", "Наборы для ПЦР и секвенирования", "Индивидуальный синтез ферментов"],
        "reps": _make_reps(24, "Биолабмикс", (
            "Виталий Тарасов", "Олеся Моисеева", "Сергей Корнилов", "Анна Суханова", "Дмитрий Осипов", "Екатерина Зуева",
        )),
    },
    {
        "id": "partner-booth-25",
        "name": "Компания Пущинские Лаборатории",
        "category": "cro_cdmo",
        "tier": "silver",
        "booth_number": 25,
        "floor2_place_id": "booth_25",
        "map_zone_id": "stand-25",
        "description": "Контрактные исследования и разработка биотехнологических продуктов: создание штаммов-продуцентов, биоаналитика, иммуногенность и доклинические модели.",
        "website": "",
        "modalities": ["biologics", "cell_gene_therapy", "small_molecules"],
        "therapeutic_areas": ["oncology", "immunology", "rare_orphan"],
        "seeking_tags": ["Заказчики доклиники и биоаналитики", "Стартапы на ранних и доклинических стадиях"],
        "offering_tags": ["Штаммы-продуценты", "Биоаналитика и иммуногенность", "Доклинические клеточные и животные модели"],
        "reps": _make_reps(25, "Пущинские Лаборатории", (
            "Евгений Трофимов", "Марина Гуляева", "Андрей Стрелков", "Ольга Воробьёва", "Павел Харитонов", "Юлия Климова",
        )),
    },
    {
        "id": "partner-booth-26",
        "name": "АлианБио",
        "category": "reagents",
        "tier": "standard",
        "booth_number": 26,
        "floor2_place_id": "booth_26",
        "map_zone_id": "stand-26",
        "description": "Специализированные реагенты, рекомбинантные цитокины, антитела для проточной цитометрии и питательные среды для клеточной терапии и иммунологии.",
        "website": "",
        "modalities": ["cell_gene_therapy", "biologics", "diagnostics_ai"],
        "therapeutic_areas": ["immunology", "oncology", "platform_agnostic"],
        "seeking_tags": ["Лаборатории клеточной терапии", "Иммунологические R&D-группы"],
        "offering_tags": ["Цитокины и факторы роста", "Антитела для цитометрии и ИФА", "Питательные среды"],
        "reps": _make_reps(26, "АлианБио", (
            "Игорь Нестеров", "Татьяна Фомина", "Максим Чернышёв", "Дарья Власова", "Александр Лапин", "Ксения Гаврилова",
        )),
    },
    {
        "id": "partner-booth-27",
        "name": "Гринвэн",
        "category": "equipment",
        "tier": "standard",
        "booth_number": 27,
        "floor2_place_id": "booth_27",
        "map_zone_id": "stand-27",
        "description": "Лабораторное и хроматографическое оборудование, системы очистки воды, климатические камеры стабильности и комплектация аналитических лабораторий.",
        "website": "",
        "modalities": ["small_molecules", "biologics", "gmp_manufacturing"],
        "therapeutic_areas": ["platform_agnostic"],
        "seeking_tags": ["Аналитические лаборатории ОКК", "Фармацевтические НИИ"],
        "offering_tags": ["ВЭЖХ-системы и колонки", "Системы очистки воды", "Климатические камеры стабильности"],
        "reps": _make_reps(27, "Гринвэн", (
            "Антон Бобров", "Ирина Михеева", "Денис Рогов", "Наталья Щербакова", "Роман Соболев", "Елена Панова",
        )),
    },
    {
        "id": "partner-booth-28",
        "name": "Техноинфо",
        "category": "equipment",
        "tier": "silver",
        "booth_number": 28,
        "floor2_place_id": "booth_28",
        "map_zone_id": "stand-28",
        "description": "Инженерный центр поставки, методической поддержки и сервиса масс-спектрометрического, ЯМР, хроматографического и биофизического оборудования.",
        "website": "https://technoinfo.ru",
        "modalities": ["small_molecules", "biologics", "diagnostics_ai"],
        "therapeutic_areas": ["platform_agnostic", "oncology"],
        "seeking_tags": ["Центры биоэквивалентности", "Протеомика и метаболомика", "Лаборатории контроля качества биофармы"],
        "offering_tags": ["Масс-спектрометрия и хроматография", "ЯМР и биофизика", "Методическая поддержка и валидация"],
        "reps": _make_reps(28, "Техноинфо", (
            "Кирилл Афанасьев", "Мария Селезнёва", "Владимир Ермаков", "Полина Костина", "Николай Прохоров", "Анна Куликова",
        )),
    },
    {
        "id": "partner-booth-29",
        "name": "Фармсервис",
        "category": "cro_cdmo",
        "tier": "silver",
        "booth_number": 29,
        "floor2_place_id": "booth_29",
        "map_zone_id": "stand-29",
        "description": "Регуляторное сопровождение, организация клинических исследований I–IV фаз, регистрация лекарственных средств в РФ и ЕАЭС, фармаконадзор и производственный аудит.",
        "website": "",
        "modalities": ["gmp_manufacturing", "biologics", "small_molecules"],
        "therapeutic_areas": ["oncology", "rare_orphan", "immunology", "metabolic_infectious"],
        "seeking_tags": ["Разработчики на пороге I–III фаз КИ", "Биотех-компании перед регистрацией"],
        "offering_tags": ["Регуляторный консалтинг ЕАЭС", "Контрактные клинические исследования", "Аудит фармпроизводства", "Фармаконадзор"],
        "reps": _make_reps(29, "Фармсервис", (
            "Михаил Гордеев", "Светлана Исаева", "Алексей Журавлёв", "Ольга Родионова", "Виктор Ковалёв", "Евгения Лихачёва",
        )),
    },
    {
        "id": "partner-booth-30",
        "name": "БМК Групп",
        "category": "cro_cdmo",
        "tier": "silver",
        "booth_number": 30,
        "floor2_place_id": "booth_30",
        "map_zone_id": "stand-30",
        "description": "Контрактная разработка биомедицинских клеточных продуктов (БМКП), проектирование производственных участков, валидация чистых помещений и трансфер биотехнологий.",
        "website": "",
        "modalities": ["cell_gene_therapy", "gmp_manufacturing", "biologics"],
        "therapeutic_areas": ["oncology", "rare_orphan", "cns_neuro"],
        "seeking_tags": ["Разработчики БМКП и генной терапии", "Индустриальные партнёры"],
        "offering_tags": ["Разработка БМКП", "Проектирование фармпроизводств", "Аналитический контроль качества"],
        "reps": _make_reps(30, "БМК Групп", (
            "Артём Силин", "Виктория Князева", "Илья Шаров", "Анастасия Мухина", "Сергей Калашников", "Татьяна Руднева",
        )),
    },
    {
        "id": "partner-booth-31",
        "name": "Информац. партнер",
        "category": "media",
        "tier": "media",
        "booth_number": 31,
        "floor2_place_id": "booth_31",
        "map_zone_id": "stand-31",
        "description": "Объединённый пресс-стенд официальных информационных партнёров саммита (GxP News, ПЦР.Новости, Биомолекула): интервью, репортажи и освещение сделок.",
        "website": "https://siriusbiotech.ru/#infopartners",
        "modalities": ["diagnostics_ai", "biologics", "cell_gene_therapy", "rna_mrna", "small_molecules"],
        "therapeutic_areas": ["platform_agnostic", "oncology", "rare_orphan"],
        "seeking_tags": ["Спикеры и авторы прорывных публикаций", "Анонсы партнёрств и клинических результатов"],
        "offering_tags": ["Интервью и пресс-релизы", "Обзоры саммита", "Медиаподдержка стартапов"],
        "reps": _make_reps(31, "Информац. партнер", (
            "Дмитрий Веселов", "Алина Соколова", "Павел Литвинов", "Екатерина Шаповалова", "Григорий Орлов", "Мария Калинина",
        )),
    },
]

_SCHEMA_STATEMENTS: tuple[str, ...] = (
    """CREATE TABLE IF NOT EXISTS partners (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        category TEXT NOT NULL,
        tier TEXT NOT NULL DEFAULT 'standard',
        booth_number INTEGER NOT NULL UNIQUE,
        floor2_place_id TEXT NOT NULL UNIQUE,
        map_zone_id TEXT NOT NULL DEFAULT '',
        description TEXT NOT NULL DEFAULT '',
        website TEXT NOT NULL DEFAULT '',
        modalities TEXT NOT NULL DEFAULT '[]',
        therapeutic_areas TEXT NOT NULL DEFAULT '[]',
        seeking_tags TEXT NOT NULL DEFAULT '[]',
        offering_tags TEXT NOT NULL DEFAULT '[]',
        reps TEXT NOT NULL DEFAULT '[]',
        created_at TEXT NOT NULL
    )""",
    "CREATE INDEX IF NOT EXISTS idx_partners_category ON partners(category)",
    "CREATE INDEX IF NOT EXISTS idx_partners_booth ON partners(booth_number)",
    """CREATE TABLE IF NOT EXISTS partner_bookmarks (
        partner_id TEXT NOT NULL REFERENCES partners(id) ON DELETE CASCADE,
        person_id TEXT NOT NULL,
        created_at TEXT NOT NULL,
        PRIMARY KEY (partner_id, person_id)
    )""",
    "CREATE INDEX IF NOT EXISTS idx_partner_bookmarks_person ON partner_bookmarks(person_id)",
    """CREATE TABLE IF NOT EXISTS partner_slot_bookings (
        id TEXT PRIMARY KEY,
        partner_id TEXT NOT NULL REFERENCES partners(id) ON DELETE CASCADE,
        person_id TEXT NOT NULL,
        rep_id TEXT NOT NULL,
        rep_name TEXT NOT NULL,
        rep_specialty TEXT NOT NULL,
        topic TEXT NOT NULL,
        slot_start TEXT NOT NULL,
        slot_end TEXT NOT NULL,
        duration_minutes INTEGER NOT NULL DEFAULT 15,
        notes TEXT NOT NULL DEFAULT '',
        status TEXT NOT NULL DEFAULT 'confirmed',
        created_at TEXT NOT NULL
    )""",
    "CREATE INDEX IF NOT EXISTS idx_partner_bookings_partner ON partner_slot_bookings(partner_id, rep_id, slot_start)",
    "CREATE INDEX IF NOT EXISTS idx_partner_bookings_person ON partner_slot_bookings(person_id)",
)


def _utcnow_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _norm(value: str) -> str:
    return " ".join(str(value or "").casefold().replace("ё", "е").split())


def _normalize_modality_key(raw: str) -> str:
    low = _norm(raw)
    return _MODALITY_ALIAS_MAP.get(low, low)


def resolve_topic_specialty(topic: str) -> str | None:
    """Map free-text booking topic to Shared Booth specialty using tokenized prefix scoring (P2-08)."""
    clean = _norm(topic)
    if not clean:
        return None
    tokens = re.findall(r"[a-zа-я0-9&]+", clean)
    if not tokens:
        return None
    unique_tokens = list(dict.fromkeys(tokens))
    token_set = set(unique_tokens)

    scores: dict[str, int] = {"BD": 0, "R&D": 0, "HR": 0, "GMP": 0}
    for specialty, exact_set in _SPECIALTY_EXACT_TOKENS.items():
        for tok in exact_set:
            if tok in token_set:
                scores[specialty] += 3
    for specialty, prefixes in _SPECIALTY_PREFIXES.items():
        matched_tokens: set[str] = set()
        for tok in unique_tokens:
            if any(tok.startswith(pfx) for pfx in prefixes):
                matched_tokens.add(tok)
        scores[specialty] += len(matched_tokens)

    best_spec, best_score = max(scores.items(), key=lambda kv: kv[1])
    return best_spec if best_score > 0 else None


def _host_candidates() -> list:
    candidates: list = []
    if _db_fn is not None:
        fn = _db_fn
        while hasattr(fn, "__wrapped__"):
            fn = fn.__wrapped__
        db_globals = getattr(fn, "__globals__", None)
        if isinstance(db_globals, dict):
            candidates.append(db_globals)
    for mod_name in ("main", "sbs_main", "backend.main"):
        mod = sys.modules.get(mod_name)
        if mod is not None:
            candidates.append(mod)
    return candidates


def _host_attr(name: str):
    for target in _host_candidates():
        val = target.get(name) if isinstance(target, dict) else getattr(target, name, None)
        if val is not None:
            return val
    return None


def _admin_idle_seconds() -> float:
    raw = os.environ.get("SBS_ADMIN_IDLE_SECONDS")
    if raw is not None and raw.strip() != "":
        try:
            return max(1.0, float(raw.strip()))
        except ValueError:
            return 1800.0
    return 1800.0


@contextmanager
def _default_db():
    db_path = os.getenv("DATABASE_PATH", "/data/sbs.sqlite3")
    conn = sqlite3.connect(db_path, timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _get_db():
    if _db_fn is not None:
        return _db_fn()
    for mod_name in ("main", "sbs_main"):
        mod = sys.modules.get(mod_name)
        if mod is not None and callable(getattr(mod, "db", None)):
            return mod.db()
    return _default_db()


def _create_and_seed(conn: sqlite3.Connection) -> None:
    was_in_tx = conn.in_transaction
    for stmt in _SCHEMA_STATEMENTS:
        conn.execute(stmt)
    existing = conn.execute("SELECT COUNT(*) FROM partners").fetchone()[0]
    if existing == 0:
        now = _utcnow_iso()
        for item in SEED_PARTNERS:
            conn.execute(
                "INSERT OR IGNORE INTO partners("
                "id, name, category, tier, booth_number, floor2_place_id, map_zone_id, "
                "description, website, modalities, therapeutic_areas, seeking_tags, offering_tags, reps, created_at"
                ") VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                (
                    item["id"],
                    item["name"],
                    item["category"],
                    item["tier"],
                    item["booth_number"],
                    item["floor2_place_id"],
                    item["map_zone_id"],
                    item["description"],
                    item["website"],
                    json.dumps(item["modalities"], ensure_ascii=False),
                    json.dumps(item["therapeutic_areas"], ensure_ascii=False),
                    json.dumps(item["seeking_tags"], ensure_ascii=False),
                    json.dumps(item["offering_tags"], ensure_ascii=False),
                    json.dumps(item["reps"], ensure_ascii=False),
                    now,
                ),
            )
    else:
        for item in SEED_PARTNERS:
            conn.execute(
                "UPDATE partners SET description=?, seeking_tags=?, offering_tags=?, reps=?, "
                "website=CASE WHEN website LIKE '%.example' THEN ? ELSE website END "
                "WHERE id=?",
                (
                    item["description"],
                    json.dumps(item["seeking_tags"], ensure_ascii=False),
                    json.dumps(item["offering_tags"], ensure_ascii=False),
                    json.dumps(item["reps"], ensure_ascii=False),
                    item["website"],
                    item["id"],
                ),
            )
    # P2-07: Commit implicit DML transaction opened by seed INSERT/UPDATE before subsequent BEGIN IMMEDIATE
    if not was_in_tx and conn.in_transaction:
        conn.commit()


_REQUIRED_TABLES: tuple[str, ...] = (
    "partners",
    "partner_bookmarks",
    "partner_slot_bookings",
)


def _ensure_tables(conn: sqlite3.Connection) -> None:
    placeholders = ",".join("?" for _ in _REQUIRED_TABLES)
    present = conn.execute(
        f"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN ({placeholders})",
        _REQUIRED_TABLES,
    ).fetchone()[0]
    if int(present) < len(_REQUIRED_TABLES):
        _create_and_seed(conn)


def init_tables(db_fn: Callable | sqlite3.Connection | None = None) -> None:
    """Create partners/bookmarks/bookings tables and seed all 23 official exhibitors (booths 9..31)."""
    global _db_fn
    if isinstance(db_fn, sqlite3.Connection):
        _create_and_seed(db_fn)
        return
    if db_fn is not None:
        _db_fn = db_fn
    with _get_db() as conn:
        _create_and_seed(conn)


def _row_to_profile(row: sqlite3.Row) -> dict:
    keys = set(row.keys())
    return {
        "id": row["id"],
        "name": row["name"],
        "role": row["role"],
        "bio": row["bio"] if "bio" in keys else "",
        "company": row["company"] if "company" in keys else "",
        "position": row["position"] if "position" in keys else "",
        "avatar_url": (row["avatar_url"] or "") if "avatar_url" in keys else "",
    }


def _table_exists(conn: sqlite3.Connection, table_name: str) -> bool:
    return bool(
        conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
            (table_name,),
        ).fetchone()
    )


def _column_exists(conn: sqlite3.Connection, table_name: str, col_name: str) -> bool:
    return col_name in {r["name"] for r in conn.execute(f"PRAGMA table_info({table_name})").fetchall()}


def _onboarding_gate_enabled() -> bool:
    fn = _host_attr("onboarding_gate_enabled")
    if callable(fn):
        return bool(fn())
    raw = os.environ.get("SBS_REQUIRE_VERIFIED_ONBOARDING")
    if raw is not None and raw.strip() != "":
        return raw.strip().lower() not in ("0", "false", "no", "off")
    if os.environ.get("SBS_TESTING", "0").strip() == "1":
        return False
    return True


def _raise_onboarding_required(email_verified: bool, profile_completed: bool) -> None:
    err_cls = _host_attr("OnboardingRequiredError")
    if err_cls is not None:
        raise err_cls(email_verified, profile_completed)
    raise HTTPException(status_code=403, detail="onboarding_required")


def _lookup_token_user(token: str, kind: str, *, require_onboarded: bool = False) -> tuple[dict, str]:
    if not token:
        raise HTTPException(status_code=401, detail="Authentication required")
    now = time.time()
    token_h = _digest(token)
    idle_expired = False
    with _get_db() as conn:
        has_idle = _column_exists(conn, "tokens", "last_activity_at")
        if has_idle:
            row = conn.execute(
                "SELECT p.*, t.csrf, t.last_activity_at, t.last_seen AS token_last_seen, t.created AS token_created "
                "FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1",
                (token_h, kind, now),
            ).fetchone()
        else:
            row = conn.execute(
                "SELECT p.*, t.csrf FROM tokens t JOIN people p ON p.id=t.person_id "
                "WHERE t.hash=? AND t.kind=? AND t.expires>? AND p.active=1",
                (token_h, kind, now),
            ).fetchone()
        if not row or ("deleted" in row.keys() and row["deleted"]):
            raise HTTPException(status_code=401, detail="Session expired or invalid")
        if has_idle and (kind == "web" or row["role"] in ("admin", "organizer", "viewer")):
            idle_sec = _admin_idle_seconds()
            last_act = row["last_activity_at"]
            if last_act is None:
                last_act = row["token_last_seen"] if row["token_last_seen"] is not None else (row["token_created"] or 0.0)
            if last_act and (now - float(last_act)) > idle_sec:
                conn.execute("DELETE FROM tokens WHERE hash=?", (token_h,))
                idle_expired = True
            else:
                conn.execute("UPDATE tokens SET last_activity_at=?, last_seen=? WHERE hash=?", (now, now, token_h))
        if not idle_expired and require_onboarded and _onboarding_gate_enabled() and row["role"] not in ("admin", "organizer"):
            keys = set(row.keys())
            if "email_verified" in keys and "profile_completed" in keys:
                if not row["email_verified"] or not row["profile_completed"]:
                    _raise_onboarding_required(bool(row["email_verified"]), bool(row["profile_completed"]))
    if idle_expired:
        raise HTTPException(status_code=401, detail="Session expired due to inactivity")
    return _row_to_profile(row), row["csrf"] or ""


def _lookup_api_user(request: Request, *, require_onboarded: bool = False) -> dict:
    auth = request.headers.get("authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Bearer token required")
    return _lookup_token_user(auth[7:].strip(), "api", require_onboarded=require_onboarded)[0]


def get_current_user(request: Request) -> dict:
    return _lookup_api_user(request, require_onboarded=False)


def require_onboarded_user(request: Request) -> dict:
    return _lookup_api_user(request, require_onboarded=True)


def require_admin(request: Request) -> dict:
    """Admin/organizer/viewer dependency for /admin/partners-api* (P1-15)."""
    cookie_token = request.cookies.get(COOKIE_NAME, "")
    if cookie_token:
        user, csrf = _lookup_token_user(cookie_token, "web")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        if user["role"] == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        if request.method not in ("GET", "HEAD"):
            header_csrf = request.headers.get("x-csrf-token", "")
            if not header_csrf or not hmac.compare_digest(_digest(header_csrf), csrf):
                raise HTTPException(status_code=403, detail="CSRF token required")
        return user
    auth = request.headers.get("authorization", "")
    if auth.startswith("Bearer ") and not request.url.path.startswith("/admin/"):
        user, _ = _lookup_token_user(auth[7:].strip(), "api")
        if user["role"] not in ("admin", "organizer", "viewer"):
            raise HTTPException(status_code=403, detail="Organizer access required")
        if user["role"] == "viewer" and request.method not in ("GET", "HEAD"):
            raise HTTPException(status_code=403, detail="Read-only access")
        return user
    raise HTTPException(status_code=401, detail="Admin authentication required")


def get_optional_user(request: Request) -> dict | None:
    """Optional auth for public read-only catalog (`GET /api/v1/partners*`, P1-15 & P1-36).

    - Valid Bearer token -> attendee/admin user.
    - Invalid/expired Bearer token -> 401 (never silently downgrades bad credentials).
    - Valid `sbs_admin` web cookie -> admin/organizer/viewer user.
    - No credentials at all -> None (guest read-only catalog of 23 official exhibitors).
    """
    auth = request.headers.get("authorization", "")
    if auth.startswith("Bearer "):
        return _lookup_token_user(auth[7:].strip(), "api")[0]
    cookie_token = request.cookies.get(COOKIE_NAME, "")
    if cookie_token:
        user, _ = _lookup_token_user(cookie_token, "web")
        if user["role"] in ("admin", "organizer", "viewer"):
            return user
    return None


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class PartnerSlotBookRequest(StrictModel):
    slot_start: datetime
    topic: str = Field(default="BD", min_length=1, max_length=120)
    notes: str = Field(default="", max_length=1000)

    @field_validator("slot_start")
    @classmethod
    def ensure_timezone(cls, value: datetime) -> datetime:
        return value if value.tzinfo is not None else value.replace(tzinfo=MSK)

    @field_validator("topic", "notes")
    @classmethod
    def strip_ctrl(cls, value: str) -> str:
        return _CTRL_CHAR_RE.sub("", value).strip()


def _parse_json_list(raw: str) -> list:
    try:
        parsed = json.loads(raw) if raw else []
        return parsed if isinstance(parsed, list) else []
    except Exception:
        return []


def _serialize_partner(
    row: sqlite3.Row,
    bookmarked_ids: set[str],
    bookmark_counts: dict[str, int],
) -> dict:
    pid = row["id"]
    return {
        "id": pid,
        "name": row["name"],
        "category": row["category"],
        "tier": row["tier"],
        "booth_number": int(row["booth_number"]),
        "floor2_place_id": row["floor2_place_id"],
        "map_zone_id": row["map_zone_id"],
        "description": row["description"],
        "website": row["website"],
        "modalities": _parse_json_list(row["modalities"]),
        "therapeutic_areas": _parse_json_list(row["therapeutic_areas"]),
        "seeking_tags": _parse_json_list(row["seeking_tags"]),
        "offering_tags": _parse_json_list(row["offering_tags"]),
        "reps": _parse_json_list(row["reps"]),
        "bookmarked": pid in bookmarked_ids,
        "bookmark_count": bookmark_counts.get(pid, 0),
    }


def _find_partner(conn: sqlite3.Connection, partner_ref: str) -> sqlite3.Row | None:
    return conn.execute(
        "SELECT * FROM partners WHERE id=? OR floor2_place_id=? OR map_zone_id=?",
        (partner_ref, partner_ref, partner_ref),
    ).fetchone()


def _list_partners_impl(
    *,
    q: str | None,
    category: str | None,
    modality: str | None,
    bookmarked_only: bool,
    user: dict | None,
) -> dict:
    with _get_db() as conn:
        _ensure_tables(conn)
        rows = conn.execute("SELECT * FROM partners ORDER BY booth_number ASC, id ASC").fetchall()
        bookmarked_ids: set[str] = set()
        if user is not None:
            bookmarked_ids = {
                r["partner_id"]
                for r in conn.execute(
                    "SELECT partner_id FROM partner_bookmarks WHERE person_id=?",
                    (user["id"],),
                ).fetchall()
            }
        bookmark_counts = {
            r["partner_id"]: int(r["cnt"])
            for r in conn.execute(
                "SELECT partner_id, COUNT(*) AS cnt FROM partner_bookmarks GROUP BY partner_id"
            ).fetchall()
        }

    q_norm = _norm(q) if q else ""
    cat_norm = _norm(category) if category else ""
    mod_norm = _normalize_modality_key(modality) if modality else ""

    items: list[dict] = []
    for row in rows:
        item = _serialize_partner(row, bookmarked_ids, bookmark_counts)
        if bookmarked_only and not item["bookmarked"]:
            continue
        if cat_norm and _norm(item["category"]) != cat_norm:
            continue
        if mod_norm:
            item_mods = [_normalize_modality_key(m) for m in item["modalities"]]
            raw_mods = [_norm(m) for m in item["modalities"]]
            if not any(mod_norm == m or mod_norm in r for m, r in zip(item_mods, raw_mods)):
                continue
        if q_norm:
            haystack = _norm(
                " ".join(
                    [
                        item["name"],
                        item["description"],
                        item["category"],
                        str(item["booth_number"]),
                        item["floor2_place_id"],
                        *item["modalities"],
                        *item["therapeutic_areas"],
                        *item["seeking_tags"],
                        *item["offering_tags"],
                    ]
                )
            )
            if q_norm not in haystack:
                continue
        items.append(item)

    return {"partners": items, "total": len(items)}


def _get_partner_detail_impl(partner_id: str, user: dict | None) -> dict:
    with _get_db() as conn:
        _ensure_tables(conn)
        row = _find_partner(conn, partner_id)
        if not row:
            raise HTTPException(status_code=404, detail="Partner not found")
        pid = row["id"]
        bookmarked = False
        my_bookings: list[dict] = []
        rep_loads: dict[str, int] = {}
        bm_count = int(
            conn.execute(
                "SELECT COUNT(*) FROM partner_bookmarks WHERE partner_id=?",
                (pid,),
            ).fetchone()[0]
        )
        if user is not None:
            bookmarked = bool(
                conn.execute(
                    "SELECT 1 FROM partner_bookmarks WHERE partner_id=? AND person_id=?",
                    (pid, user["id"]),
                ).fetchone()
            )
            my_bookings = [
                dict(b)
                for b in conn.execute(
                    "SELECT id, partner_id, rep_id, rep_name, rep_specialty, topic, "
                    "slot_start, slot_end, duration_minutes, notes, status, created_at "
                    "FROM partner_slot_bookings WHERE partner_id=? AND person_id=? AND status='confirmed' "
                    "ORDER BY slot_start ASC",
                    (pid, user["id"]),
                ).fetchall()
            ]
            rep_loads = {
                r["rep_id"]: int(r["cnt"])
                for r in conn.execute(
                    "SELECT rep_id, COUNT(*) AS cnt FROM partner_slot_bookings "
                    "WHERE partner_id=? AND status='confirmed' GROUP BY rep_id",
                    (pid,),
                ).fetchall()
            }
    result = _serialize_partner(row, {pid} if bookmarked else set(), {pid: bm_count})
    result["my_bookings"] = my_bookings
    result["rep_loads"] = rep_loads
    return result


@router.get("/admin/partners-api")
def admin_list_partners(
    response: Response,
    q: str | None = Query(default=None, max_length=200),
    category: str | None = Query(default=None, max_length=50),
    modality: str | None = Query(default=None, max_length=80),
    admin_user: dict = Depends(require_admin),
):
    """Read-only exhibitor catalog for Admin & Viewer web sessions (P1-15)."""
    response.headers["Cache-Control"] = "no-store"
    return _list_partners_impl(
        q=q,
        category=category,
        modality=modality,
        bookmarked_only=False,
        user=admin_user,
    )


@router.get("/admin/partners-api/{partner_id}")
def admin_get_partner(
    partner_id: str,
    response: Response,
    admin_user: dict = Depends(require_admin),
):
    """Read-only exhibitor detail & rep load for Admin & Viewer web sessions (P1-15)."""
    response.headers["Cache-Control"] = "no-store"
    return _get_partner_detail_impl(partner_id, admin_user)


@router.get("/api/v1/partners")
def list_partners(
    q: str | None = Query(default=None, max_length=200),
    category: str | None = Query(default=None, max_length=50),
    modality: str | None = Query(default=None, max_length=80),
    bookmarked_only: bool = Query(default=False),
    user: dict | None = Depends(get_optional_user),
):
    return _list_partners_impl(
        q=q,
        category=category,
        modality=modality,
        bookmarked_only=bookmarked_only,
        user=user,
    )


@router.get("/api/v1/partners/my-bookings")
def list_my_partner_bookings(
    include_cancelled: bool = Query(default=False),
    user: dict = Depends(get_current_user),
):
    """List all booth slot bookings belonging to the authenticated user (P2-09)."""
    with _get_db() as conn:
        _ensure_tables(conn)
        status_clause = "" if include_cancelled else " AND b.status = 'confirmed'"
        rows = conn.execute(
            "SELECT b.id, b.partner_id, p.name AS partner_name, p.booth_number, "
            "p.floor2_place_id, p.map_zone_id, b.rep_id, b.rep_name, b.rep_specialty, "
            "b.topic, b.slot_start, b.slot_end, b.duration_minutes, b.notes, b.status, b.created_at "
            "FROM partner_slot_bookings b "
            "JOIN partners p ON p.id = b.partner_id "
            f"WHERE b.person_id = ?{status_clause} "
            "ORDER BY b.slot_start ASC, b.created_at ASC",
            (user["id"],),
        ).fetchall()
    bookings = [dict(r) for r in rows]
    return {"bookings": bookings, "total": len(bookings)}


def _cancel_partner_booking_impl(booking_id: str, user: dict, *, partner_ref: str | None = None) -> dict:
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        booking = conn.execute(
            "SELECT * FROM partner_slot_bookings WHERE id=?",
            (booking_id,),
        ).fetchone()
        if not booking:
            raise HTTPException(status_code=404, detail="Booking not found")
        if partner_ref is not None:
            partner_row = _find_partner(conn, partner_ref)
            if not partner_row or partner_row["id"] != booking["partner_id"]:
                raise HTTPException(status_code=404, detail="Booking not found for this partner")
        if booking["person_id"] != user["id"] and user.get("role") not in ("admin", "organizer"):
            raise HTTPException(status_code=403, detail="Cannot cancel another attendee's booking")
        conn.execute(
            "UPDATE partner_slot_bookings SET status='cancelled' WHERE id=?",
            (booking_id,),
        )
    return {
        "ok": True,
        "booking_id": booking_id,
        "partner_id": booking["partner_id"],
        "status": "cancelled",
    }


@router.delete("/api/v1/partners/bookings/{booking_id}")
def cancel_partner_booking(
    booking_id: str,
    user: dict = Depends(get_current_user),
):
    """Cancel a booth slot booking and release the representative's 15-min slot (P2-09)."""
    return _cancel_partner_booking_impl(booking_id, user)


@router.delete("/api/v1/partners/{partner_id}/bookings/{booking_id}")
def cancel_partner_booking_scoped(
    partner_id: str,
    booking_id: str,
    user: dict = Depends(get_current_user),
):
    """Partner-scoped alias for cancelling a booth slot booking (P2-09)."""
    return _cancel_partner_booking_impl(booking_id, user, partner_ref=partner_id)


@router.get("/api/v1/partners/{partner_id}")
def get_partner(
    partner_id: str,
    user: dict | None = Depends(get_optional_user),
):
    return _get_partner_detail_impl(partner_id, user)


@router.post("/api/v1/partners/{partner_id}/bookmark")
def toggle_partner_bookmark(
    partner_id: str,
    user: dict = Depends(get_current_user),
):
    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        row = _find_partner(conn, partner_id)
        if not row:
            raise HTTPException(status_code=404, detail="Partner not found")
        pid = row["id"]
        existing = conn.execute(
            "SELECT 1 FROM partner_bookmarks WHERE partner_id=? AND person_id=?",
            (pid, user["id"]),
        ).fetchone()
        if existing:
            conn.execute(
                "DELETE FROM partner_bookmarks WHERE partner_id=? AND person_id=?",
                (pid, user["id"]),
            )
            bookmarked = False
        else:
            conn.execute(
                "INSERT INTO partner_bookmarks(partner_id, person_id, created_at) VALUES(?, ?, ?)",
                (pid, user["id"], _utcnow_iso()),
            )
            bookmarked = True
        count = int(
            conn.execute(
                "SELECT COUNT(*) FROM partner_bookmarks WHERE partner_id=?",
                (pid,),
            ).fetchone()[0]
        )
    return {"partner_id": pid, "bookmarked": bookmarked, "bookmark_count": count}


@router.post("/api/v1/partners/{partner_id}/book-slot", status_code=201)
def book_partner_slot(
    partner_id: str,
    data: PartnerSlotBookRequest,
    user: dict = Depends(require_onboarded_user),
):
    slot_start = data.slot_start.astimezone(MSK)
    # P2-09: Enforce 15-minute slot grid (:00, :15, :30, :45 with zero seconds/microseconds)
    if slot_start.minute not in (0, 15, 30, 45) or slot_start.second != 0 or slot_start.microsecond != 0:
        raise HTTPException(
            status_code=422,
            detail="Booking slot must align to 15-minute intervals (:00, :15, :30, :45)",
        )
    slot_end = slot_start + timedelta(minutes=SLOT_DURATION_MINUTES)
    matched_specialty = resolve_topic_specialty(data.topic)

    with _get_db() as conn:
        _ensure_tables(conn)
        conn.execute("BEGIN IMMEDIATE")
        # Validate summit date bounds and future start time.
        if _table_exists(conn, "content"):
            bounds_fn = _host_attr("meeting_date_bounds")
            if callable(bounds_fn):
                min_d, max_d = bounds_fn()
            else:
                min_d, max_d = datetime(2027, 5, 20).date(), datetime(2027, 5, 22).date()
        else:
            min_d, max_d = datetime(2027, 5, 19).date(), datetime(2027, 5, 22).date()
        if not (min_d <= slot_start.date() <= max_d):
            raise HTTPException(
                status_code=422,
                detail=f"Booking date must be within summit dates ({min_d.isoformat()}..{max_d.isoformat()})",
            )
        if slot_start.astimezone(timezone.utc) <= datetime.now(timezone.utc):
            raise HTTPException(status_code=422, detail="Booking slot must be in the future")

        row = _find_partner(conn, partner_id)
        if not row:
            raise HTTPException(status_code=404, detail="Partner not found")
        pid = row["id"]
        reps: list[dict] = _parse_json_list(row["reps"])
        if not reps:
            raise HTTPException(status_code=409, detail="No booth representatives available")

        def _parse_msk(raw_ts: str) -> datetime:
            dt = datetime.fromisoformat(raw_ts)
            return dt.replace(tzinfo=MSK) if dt.tzinfo is None else dt.astimezone(MSK)

        # Prevent same attendee from booking overlapping slots across ANY booth.
        user_bookings = conn.execute(
            "SELECT partner_id, slot_start, slot_end FROM partner_slot_bookings "
            "WHERE person_id=? AND status='confirmed'",
            (user["id"],),
        ).fetchall()
        for existing in user_bookings:
            ex_start = _parse_msk(existing["slot_start"])
            ex_end = _parse_msk(existing["slot_end"])
            if slot_start < ex_end and slot_end > ex_start:
                raise HTTPException(status_code=409, detail="You already have a booth booking during this time slot")

        # P2-09: Prevent overlapping with attendee's active 1:1 partnering meetings (30-min slots).
        if _table_exists(conn, "meetings"):
            if _column_exists(conn, "meetings", "created_at"):
                reconcile_fn = _host_attr("reconcile_meeting_statuses")
                if callable(reconcile_fn):
                    reconcile_fn(conn)
            user_meetings = conn.execute(
                "SELECT starts_at FROM meetings "
                "WHERE (owner_id=? OR person_id=?) AND status IN ('pending', 'accepted')",
                (user["id"], user["id"]),
            ).fetchall()
            for mrow in user_meetings:
                raw_m = str(mrow["starts_at"] or "").strip()
                if not raw_m:
                    continue
                try:
                    m_start = _parse_msk(raw_m)
                    m_end = m_start + timedelta(minutes=30)
                except ValueError:
                    continue
                if slot_start < m_end and slot_end > m_start:
                    raise HTTPException(
                        status_code=409,
                        detail="This booth slot overlaps with an existing 1:1 meeting",
                    )

        # Skill-based candidate filtering (fall back cleanly for legacy GMP or unmatched topics).
        exact_specialty_match = False
        if matched_specialty:
            candidates = [r for r in reps if str(r.get("specialty", "")).upper() == matched_specialty]
            exact_specialty_match = bool(candidates)
            if not candidates and matched_specialty == "GMP":
                candidates = [r for r in reps if str(r.get("specialty", "")).upper() == "R&D"]
        else:
            candidates = []
        if not candidates:
            candidates = list(reps)

        # Fetch all confirmed bookings for this booth to compute overlap & round-robin load.
        booth_bookings = conn.execute(
            "SELECT rowid, rep_id, slot_start, slot_end FROM partner_slot_bookings "
            "WHERE partner_id=? AND status='confirmed'",
            (pid,),
        ).fetchall()

        busy_rep_ids: set[str] = set()
        rep_counts: dict[str, int] = {}
        rep_last_seq: dict[str, int] = {}
        for b in booth_bookings:
            rid = b["rep_id"]
            rep_counts[rid] = rep_counts.get(rid, 0) + 1
            if int(b["rowid"]) > rep_last_seq.get(rid, 0):
                rep_last_seq[rid] = int(b["rowid"])
            b_start = _parse_msk(b["slot_start"])
            b_end = _parse_msk(b["slot_end"])
            if slot_start < b_end and slot_end > b_start:
                busy_rep_ids.add(rid)

        free_candidates = [
            (idx, rep)
            for idx, rep in enumerate(candidates)
            if rep["id"] not in busy_rep_ids
        ]
        if not free_candidates and not exact_specialty_match and matched_specialty == "GMP":
            free_candidates = [
                (idx, rep)
                for idx, rep in enumerate(reps)
                if rep["id"] not in busy_rep_ids
            ]
        if not free_candidates:
            raise HTTPException(
                status_code=409,
                detail="All representatives for this topic are booked for the requested 15-minute slot",
            )

        # Least-loaded Skill-Based Round-Robin: fewest bookings -> least recently assigned -> roster order.
        _, chosen_rep = min(
            free_candidates,
            key=lambda pair: (
                rep_counts.get(pair[1]["id"], 0),
                rep_last_seq.get(pair[1]["id"], 0),
                pair[0],
            ),
        )

        booking_id = "psb_" + secrets.token_hex(8)
        now = _utcnow_iso()
        conn.execute(
            "INSERT INTO partner_slot_bookings("
            "id, partner_id, person_id, rep_id, rep_name, rep_specialty, topic, "
            "slot_start, slot_end, duration_minutes, notes, status, created_at"
            ") VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'confirmed', ?)",
            (
                booking_id,
                pid,
                user["id"],
                chosen_rep["id"],
                chosen_rep["name"],
                chosen_rep["specialty"],
                data.topic,
                slot_start.isoformat(),
                slot_end.isoformat(),
                SLOT_DURATION_MINUTES,
                data.notes,
                now,
            ),
        )

    return {
        "id": booking_id,
        "partner_id": pid,
        "partner_name": row["name"],
        "booth_number": int(row["booth_number"]),
        "floor2_place_id": row["floor2_place_id"],
        "person_id": user["id"],
        "topic": data.topic,
        "matched_specialty": chosen_rep["specialty"],
        "assigned_rep": chosen_rep,
        "slot_start": slot_start.isoformat(),
        "slot_end": slot_end.isoformat(),
        "duration_minutes": SLOT_DURATION_MINUTES,
        "notes": data.notes,
        "status": "confirmed",
        "created_at": now,
    }
