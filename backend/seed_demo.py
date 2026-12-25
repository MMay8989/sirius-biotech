#!/usr/bin/env python3
"""Seed local demo data for Sirius.Biotech 2027 prototype.

The script is idempotent for profiles and content and preserves user-created
messages/meetings after the first seed. It uses the same credential hashing as
the FastAPI app, so the printed access codes work with /api/v1/auth/login.
"""
from __future__ import annotations

import json
import os
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA_DIR = ROOT / ".data"
DATA_DIR.mkdir(parents=True, exist_ok=True)

os.environ.setdefault("DATABASE_PATH", str(DATA_DIR / "sbs.sqlite3"))
os.environ.setdefault("ADMIN_CODE", "sirius-demo-admin-2027-local")
os.environ.setdefault("PIN_LOOKUP_SECRET", "sirius-demo-pin-secret-2027-local")
os.environ.setdefault("COOKIE_SECURE", "false")
os.environ.setdefault("AVATAR_UPLOAD_DIR", str(DATA_DIR / "uploads"))
os.environ.setdefault("CHAT_IMAGE_DIR", str(DATA_DIR / "chat-images"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from fastapi.testclient import TestClient  # noqa: E402

import main  # noqa: E402

PEOPLE = [
    {
        "id": "anna-petrova",
        "name": "Анна Петрова",
        "first_name": "Анна",
        "last_name": "Петрова",
        "patronymic": "Сергеевна",
        "code": "111111",
        "company": "Биотех Лаб",
        "position": "Руководитель направления",
        "bio": "Развиваю партнёрства и помогаю биотех-командам находить точки роста. Буду рада знакомству на Саммите.",
        "role": "attendee",
        "recovery_email": "anna@example.com",
    },
    {
        "id": "mark-levin",
        "name": "Марк Левин",
        "first_name": "Марк",
        "last_name": "Левин",
        "patronymic": "Александрович",
        "code": "222222",
        "company": "Unicorn",
        "position": "Инвестор",
        "bio": "Инвестирую в доклинические и клинические биотех-проекты. Ищу команды с сильной научной базой.",
        "role": "attendee",
        "recovery_email": "mark@example.com",
    },
    {
        "id": "dmitry-volkov",
        "name": "Дмитрий Волков",
        "first_name": "Дмитрий",
        "last_name": "Волков",
        "patronymic": "Олегович",
        "code": "333333",
        "company": "BioNova",
        "position": "CEO",
        "bio": "Запускаю платформы генной терапии и выстраиваю партнёрства с университетами и клиниками.",
        "role": "attendee",
        "recovery_email": "dmitry@example.com",
    },
    {
        "id": "maria-kim",
        "name": "Мария Ким",
        "first_name": "Мария",
        "last_name": "Ким",
        "patronymic": "",
        "code": "777777",
        "company": "Сириус",
        "position": "Учёный",
        "bio": "Исследую CRISPR и клеточные модели. Ищу партнёров для совместных научных проектов и доклинических исследований.",
        "role": "attendee",
        "recovery_email": "maria@example.com",
    },
    {
        "id": "elena-sokolova",
        "name": "Елена Соколова",
        "first_name": "Елена",
        "last_name": "Соколова",
        "patronymic": "Игоревна",
        "code": "444444",
        "company": "Институт биомедицины",
        "position": "Научный сотрудник",
        "bio": "Исследую клеточные технологии и редкие наследственные заболевания. Открыта к коллаборациям.",
        "role": "attendee",
        "recovery_email": "elena@example.com",
    },
    {
        "id": "igor-smirnov",
        "name": "Игорь Смирнов",
        "first_name": "Игорь",
        "last_name": "Смирнов",
        "patronymic": "Андреевич",
        "code": "555555",
        "company": "BioStart",
        "position": "Основатель",
        "bio": "Строю стартап на стыке биоинформатики и поиска лекарств. Интересуюсь питчем и менторством.",
        "role": "attendee",
        "recovery_email": "igor@example.com",
    },
    {
        "id": "olga-kuznetsova",
        "name": "Ольга Кузнецова",
        "first_name": "Ольга",
        "last_name": "Кузнецова",
        "patronymic": "Викторовна",
        "code": "666666",
        "company": "Клинический центр",
        "position": "Врач-исследователь",
        "bio": "Соединяю клиническую практику и исследования. Ищу проекты для совместных клинических программ.",
        "role": "attendee",
        "recovery_email": "olga@example.com",
    },
]

PROFILE_DETAILS = {
    "anna-petrova": {
        "phone": "+7 (999) 123-45-67",
        "category": "Сотрудник коммерческой организации или НКО",
        "interests": ["Партнёрство", "Генная терапия", "Онкология"],
    },
    "mark-levin": {
        "phone": "+7 (999) 201-17-01",
        "category": "Партнёр",
        "interests": ["Инвестиции", "Биотех", "Генная терапия", "Онкология"],
    },
    "dmitry-volkov": {
        "phone": "+7 (999) 302-28-02",
        "category": "Сотрудник коммерческой организации или НКО",
        "interests": ["Стартап", "мРНК", "Доклиника", "Разработка препаратов"],
    },
    "maria-kim": {
        "phone": "+7 (999) 403-39-03",
        "category": "Сотрудник научно-образовательной организации",
        "interests": ["CRISPR", "Клеточные модели", "Научные исследования", "Доклиника"],
    },
    "elena-sokolova": {
        "phone": "+7 (999) 504-40-04",
        "category": "Сотрудник научно-образовательной организации",
        "interests": ["Клеточные технологии", "Онкология", "Генная терапия", "Науки о жизни"],
    },
    "igor-smirnov": {
        "phone": "+7 (999) 605-51-05",
        "category": "Сотрудник коммерческой организации или НКО",
        "interests": ["Стартап", "Биоинформатика", "Поиск лекарств"],
    },
    "olga-kuznetsova": {
        "phone": "+7 (999) 706-62-06",
        "category": "Сотрудник коммерческой организации или НКО",
        "interests": ["Клинические исследования", "Онкология", "Терапия"],
    },
}

POSTS = [
    {
        "id": "news-2027-01-registration",
        "title": "Сириус.Биотех 2027: регистрация открыта",
        "category": "Новости форума",
        "date": "18 декабря 2026",
        "summary": "Саммит пройдёт 17–21 мая на федеральной территории «Сириус».",
        "body": "В программе — генная терапия, онкология, биоаналитика, партнёрство и встречи с экспертами. Регистрация участников уже открыта.",
        "tag": "Регистрация",
        "image_url": "",
    },
    {
        "id": "news-2027-02-gene-therapy",
        "title": "Генная терапия: пять трендов 2027",
        "category": "Мир биотехнологий",
        "date": "15 декабря 2026",
        "summary": "От персонализированных клеточных препаратов до доступности терапии — пять направлений, которые будут определять отрасль в 2027 году.",
        "body": "Генная терапия перестаёт быть экспериментом и всё чаще доходит до клиники. Ключевым вопросом остаётся не только научная гипотеза, но и производство, логистика и доступ пациента к терапии.\n\nНа Сириус.Биотех 2027 этой теме будут посвящены отдельные сессии и партнёрские встречи.",
        "tag": "Генная терапия",
        "image_url": "",
    },
    {
        "id": "news-2027-03-university-lab",
        "title": "Новая лаборатория клеточных моделей",
        "category": "Университет «Сириус»",
        "date": "11 декабря 2026",
        "summary": "Площадка объединит исследователей, врачей и инженеров для работы над клеточными продуктами и биомедицинскими проектами.",
        "body": "Лаборатория клеточных моделей станет частью научно-технологической инфраструктуры Университета «Сириус».\n\nНа её базе планируются совместные проекты с индустриальными партнёрами и образовательные программы для молодых исследователей.",
        "tag": "Наука",
        "image_url": "",
    },
]

SESSIONS = [
    {
        "id": "s-2027-01",
        "title": "Открытие Саммита и пленарная сессия",
        "date": "2027-05-17",
        "start_time": "09:30",
        "end_time": "11:00",
        "room": "Главный зал",
        "category": "Пленарная сессия",
        "kind": "plenary",
        "speakers": ["Елена Соколова", "Игорь Смирнов"],
        "description": "Ключевые вызовы и точки роста российской биофармацевтики. Открытие Саммита и разговор о том, куда движется отрасль в 2027 году.",
    },
    {
        "id": "s-2027-02",
        "title": "Партнёрство в генной терапии",
        "date": "2027-05-17",
        "start_time": "12:00",
        "end_time": "13:00",
        "room": "Зал «Биотех»",
        "category": "Научная программа",
        "kind": "science",
        "speakers": ["Марк Левин", "Дмитрий Волков"],
        "description": "Как выстраивать партнёрства между научными командами, инвесторами и клиниками при разработке препаратов генной терапии.",
    },
    {
        "id": "s-2027-03",
        "title": "CAR-T: от лаборатории к пациенту",
        "date": "2027-05-17",
        "start_time": "14:00",
        "end_time": "15:30",
        "room": "Зал «Геном»",
        "category": "Научная программа",
        "kind": "science",
        "speakers": ["Дмитрий Волков", "Ольга Кузнецова"],
        "description": "Практический разбор пути клеточного препарата: научная гипотеза, производство, клинические исследования и работа с пациентами.",
    },
    {
        "id": "s-2027-04",
        "title": "Биофармацевтика 2030",
        "date": "2027-05-18",
        "start_time": "10:00",
        "end_time": "11:30",
        "room": "Главный зал",
        "category": "Пленарная сессия",
        "kind": "plenary",
        "speakers": ["Марк Левин", "Игорь Смирнов"],
        "description": "Сценарии развития отрасли: технологии, инвестиции и новые рынки.",
    },
    {
        "id": "s-2027-05",
        "title": "Инвестиции в биотех",
        "date": "2027-05-18",
        "start_time": "13:00",
        "end_time": "14:00",
        "room": "Зал «Инвестор»",
        "category": "Бизнес-программа",
        "kind": "business",
        "speakers": ["Марк Левин"],
        "description": "Что инвесторы смотрят в биотех-проектах и как научной команде подготовить разговор с фондом.",
    },
    {
        "id": "s-2027-06",
        "title": "Регуляторика и клинические исследования",
        "date": "2027-05-19",
        "start_time": "10:00",
        "end_time": "11:30",
        "room": "Зал «Биотех»",
        "category": "Научная программа",
        "kind": "science",
        "speakers": ["Ольга Кузнецова"],
        "description": "Требования к доклиническим и клиническим исследованиям, типовые ошибки и практические рекомендации.",
    },
    {
        "id": "s-2027-07",
        "title": "Генная терапия редких заболеваний",
        "date": "2027-05-19",
        "start_time": "14:00",
        "end_time": "15:30",
        "room": "Зал «Геном»",
        "category": "Научная программа",
        "kind": "science",
        "speakers": ["Елена Соколова", "Дмитрий Волков"],
        "description": "Клинические случаи, ограничения и перспективы терапии орфанных заболеваний.",
    },
    {
        "id": "s-2027-08",
        "title": "Искусственный интеллект в разработке лекарств",
        "date": "2027-05-20",
        "start_time": "10:00",
        "end_time": "11:30",
        "room": "Зал «Технологии»",
        "category": "Технологическая программа",
        "kind": "tech",
        "speakers": ["Игорь Смирнов"],
        "description": "Где ИИ уже помогает искать молекулы и анализировать данные, а где остаётся инструментом для рутины.",
    },
    {
        "id": "s-2027-09",
        "title": "Партнёринг: практикум",
        "date": "2027-05-20",
        "start_time": "13:00",
        "end_time": "14:30",
        "room": "Зона партнёринга",
        "category": "Практика",
        "kind": "workshop",
        "speakers": ["Анна Петрова"],
        "description": "Как за 30 минут понять, совпадают ли интересы, и договориться о следующем шаге.",
    },
    {
        "id": "s-2027-10",
        "title": "Молодые учёные: стартапы",
        "date": "2027-05-21",
        "start_time": "10:00",
        "end_time": "11:30",
        "room": "Зал «Стартапы»",
        "category": "Бизнес-программа",
        "kind": "business",
        "speakers": ["Игорь Смирнов", "Елена Соколова"],
        "description": "Питчи молодых команд и разбор того, как превратить исследование в продукт.",
    },
    {
        "id": "s-2027-11",
        "title": "Закрытие Саммита",
        "date": "2027-05-21",
        "start_time": "12:00",
        "end_time": "13:00",
        "room": "Главный зал",
        "category": "Пленарная сессия",
        "kind": "plenary",
        "speakers": ["Анна Петрова"],
        "description": "Итоги недели, ключевые договорённости и планы на 2028 год.",
    },
]

CHATS = [
    {
        "id": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "other": "mark-levin",
        "messages": [
            ("mark-levin", "Анна, добрый день! Увидел ваш профиль — вы работаете с биотех-командами?"),
            ("anna-petrova", "Добрый день, Марк! Да, помогаю командам находить партнёров и инвесторов."),
            ("mark-levin", "Отлично. Буду рад встретиться 17 мая и обсудить генную терапию."),
        ],
    },
    {
        "id": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        "other": "dmitry-volkov",
        "messages": [
            ("dmitry-volkov", "Коллеги, привет! Кто идёт на пленарную сессию в понедельник?"),
            ("dmitry-volkov", "Анна, сможем пересечься после открытия?"),
        ],
    },
    {
        "id": "cccccccccccccccccccccccccccccccc",
        "other": "elena-sokolova",
        "messages": [
            ("elena-sokolova", "Здравствуйте! Хотела бы обсудить совместную заявку на грант."),
            ("anna-petrova", "Здравствуйте, Елена! С удовольствием. Давайте выберем время в расписании."),
        ],
    },
    {
        "id": "dddddddddddddddddddddddddddddddd",
        "other": "maria-kim",
        "messages": [
            ("maria-kim", "Здравствуйте! Если нужно, могу показать данные по CRISPR и клеточным моделям."),
        ],
    },
]

GROUPS = [
    {
        "id": "grp_biotec_partners",
        "title": "Биотех-партнёры",
        "description": "Закрытая группа для обсуждения партнёрств, научных задач и встреч на саммите.",
        "owner": "anna-petrova",
        "members": [
            ("mark-levin", "admin"),
            ("maria-kim", "member"),
            ("dmitry-volkov", "member"),
            ("elena-sokolova", "member"),
        ],
        "messages": [
            ("mark-levin", "Коллеги, предлагаю собрать короткий список тем для встречи в среду."),
            ("anna-petrova", "Да, добавлю вопросы по CAR-T и доклинике."),
            ("maria-kim", "Я смогу подключиться после 15:00."),
        ],
    },
]


MEETINGS = [
    {
        "id": "meeting-in-mark-001",
        "owner_id": "mark-levin",
        "person_id": "anna-petrova",
        "starts_at": "2027-05-17T12:00:00+03:00",
        "location": "зона партнёринга, стол 5",
        "title": "Партнёрство в генной терапии",
        "status": "pending",
        "message": "Предлагаю обсудить совместную программу по CAR-T и возможное инвестирование.",
    },
    {
        "id": "meeting-in-dmitry-001",
        "owner_id": "dmitry-volkov",
        "person_id": "anna-petrova",
        "starts_at": "2027-05-18T14:00:00+03:00",
        "location": "зона партнёринга, стол 8",
        "title": "Обсудить совместную программу по CAR-T",
        "status": "pending",
        "message": "Хочу обсудить совместную программу и клинические данные по CAR-T.",
    },
    {
        "id": "meeting-acc-elena-001",
        "owner_id": "elena-sokolova",
        "person_id": "anna-petrova",
        "starts_at": "2027-05-17T15:00:00+03:00",
        "location": "Стол 3, партнёринг",
        "title": "Грантовая заявка: клеточные технологии",
        "status": "accepted",
        "message": "Обсудим заявку и клеточные технологии для доклинических исследований.",
    },
    {
        "id": "meeting-out-igor-001",
        "owner_id": "anna-petrova",
        "person_id": "igor-smirnov",
        "starts_at": "2027-05-18T12:00:00+03:00",
        "location": "зона партнёринга, стол 12",
        "title": "Биоинформатика и поиск лекарств",
        "status": "pending",
        "message": "Предлагаю обсудить биоинформатику и поиск лекарств.",
    },
    {
        "id": "meeting-hist-declined-001",
        "owner_id": "olga-kuznetsova",
        "person_id": "anna-petrova",
        "starts_at": "2027-05-19T11:00:00+03:00",
        "location": "зона партнёринга, стол 4",
        "title": "Клинические исследования и терапия",
        "status": "declined",
        "reason": "Не смогу присутствовать: пересечение с сессией",
        "message": "Предлагаю обсудить клинические исследования и терапию.",
    },
    {
        "id": "meeting-hist-cancelled-001",
        "owner_id": "anna-petrova",
        "person_id": "elena-sokolova",
        "starts_at": "2027-05-20T11:00:00+03:00",
        "location": "зона партнёринга, стол 7",
        "title": "Совместная образовательная программа",
        "status": "cancelled",
        "reason": "Перенесли обсуждение на следующий день",
        "message": "Перенесли обсуждение на следующий день.",
    },
]

FAVORITE_SESSIONS = ["s-2027-02", "s-2027-03", "s-2027-08"]


def main_seed() -> None:
    # Triggers lifespan: schema, migrations and fixture import.
    with TestClient(main.app) as client:
        assert client.get("/health").json() == {"status": "ok"}

    with main.db() as c:
        for person in PEOPLE:
            details = PROFILE_DETAILS.get(person["id"], {"phone": "", "category": "", "interests": []})
            c.execute(
                """INSERT INTO people(id,name,role,bio,company,position,avatar_url,code_hash,code_key,
                                        active,last_name,recovery_email,first_name,patronymic,deleted,
                                        phone,category,interests,access_code_cipher)
                   VALUES(?,?,?,?,?,?,?,?,?,1,?,?,?,?,0,?,?,?,?)
                   ON CONFLICT(id) DO UPDATE SET
                     name=excluded.name, role=excluded.role, bio=excluded.bio,
                     company=excluded.company, position=excluded.position,
                     code_hash=excluded.code_hash, code_key=excluded.code_key,
                     access_code_cipher=excluded.access_code_cipher,
                     active=1, last_name=excluded.last_name,
                     recovery_email=excluded.recovery_email,
                     first_name=excluded.first_name, patronymic=excluded.patronymic,
                     deleted=0, phone=excluded.phone, category=excluded.category,
                     interests=excluded.interests""",
                (
                    person["id"], person["name"], person["role"], person["bio"],
                    person["company"], person["position"], "",
                    main.password_hash(person["code"]), main.credential_key(person["code"]),
                    person["last_name"], person["recovery_email"],
                    person["first_name"], person["patronymic"],
                    details["phone"], details["category"],
                    json.dumps(details["interests"], ensure_ascii=False),
                    main.mail.seal(person["code"]),
                ),
            )

        for stale_post_id in (
            "news-2027-registration",
            "news-2027-gene-therapy",
            "news-2027-university-lab",
            "news-2027-partnering",
        ):
            c.execute("DELETE FROM content WHERE kind='posts' AND id=?", (stale_post_id,))

        for post in POSTS:
            record = {**post, "label": "PUBLISHED", "year": 2027}
            c.execute(
                "INSERT INTO content(kind,id,data) VALUES('posts',?,?) "
                "ON CONFLICT(kind,id) DO UPDATE SET data=excluded.data",
                (record["id"], json.dumps(record, ensure_ascii=False)),
            )

        for session in SESSIONS:
            record = {
                **session,
                "label": "PUBLISHED",
                "year": 2027,
                "display_year": 2027,
                "speaker": ", ".join(session["speakers"]),
            }
            c.execute(
                "INSERT INTO content(kind,id,data) VALUES('sessions',?,?) "
                "ON CONFLICT(kind,id) DO UPDATE SET data=excluded.data",
                (record["id"], json.dumps(record, ensure_ascii=False)),
            )

        # Direct chats (sorted pair a,b to respect UNIQUE(a,b), as the API does).
        now_msk = datetime.now(timezone(timedelta(hours=3)))
        for chat_index, chat_seed in enumerate(CHATS):
            other = chat_seed["other"]
            a, b = sorted(("anna-petrova", other))
            c.execute(
                "INSERT OR IGNORE INTO chats(id,a,b) VALUES(?,?,?)",
                (chat_seed["id"], a, b),
            )
            existing = c.execute(
                "SELECT COUNT(*) AS n FROM messages WHERE chat_id=?",
                (chat_seed["id"],),
            ).fetchone()["n"]
            if existing == 0:
                messages = chat_seed["messages"]
                for idx, (sender, text) in enumerate(messages):
                    minutes_ago = chat_index * 17 + (len(messages) - 1 - idx) * 5
                    created_at = (now_msk - timedelta(minutes=minutes_ago)).isoformat()
                    c.execute(
                        "INSERT INTO messages(chat_id,sender_id,text,created_at) VALUES(?,?,?,?)",
                        (
                            chat_seed["id"],
                            sender,
                            text,
                            created_at,
                        ),
                    )
            for participant in (a, b):
                c.execute(
                    "INSERT OR IGNORE INTO chat_states(chat_id,person_id,hidden,muted,last_read) "
                    "VALUES(?,?,0,0,0)",
                    (chat_seed["id"], participant),
                )

        for group_index, group_seed in enumerate(GROUPS):
            group_id = group_seed["id"]
            c.execute(
                "INSERT OR IGNORE INTO groups(id,title,description,owner_id,avatar_url,created_at) VALUES(?,?,?,?,'',?)",
                (group_id, group_seed["title"], group_seed["description"], group_seed["owner"], now_msk.isoformat()),
            )
            c.execute(
                "INSERT OR IGNORE INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
                (group_id, group_seed["owner"], "owner", now_msk.isoformat()),
            )
            for member_id, role in group_seed["members"]:
                c.execute(
                    "INSERT OR IGNORE INTO group_members(group_id,person_id,role,joined_at,last_read,cleared_before) VALUES(?,?,?,?,0,0)",
                    (group_id, member_id, role, now_msk.isoformat()),
                )
            existing_group_messages = c.execute(
                "SELECT COUNT(*) AS n FROM group_messages WHERE group_id=?", (group_id,)
            ).fetchone()["n"]
            if existing_group_messages == 0:
                messages = group_seed["messages"]
                last_id = 0
                for idx, (sender, text) in enumerate(messages):
                    minutes_ago = 14 + group_index * 17 + (len(messages) - 1 - idx) * 5
                    created_at = (now_msk - timedelta(minutes=minutes_ago)).isoformat()
                    cursor = c.execute(
                        "INSERT INTO group_messages(group_id,sender_id,text,created_at) VALUES(?,?,?,?)",
                        (group_id, sender, text, created_at),
                    )
                    last_id = cursor.lastrowid
                for row in c.execute(
                    "SELECT person_id, role FROM group_members WHERE group_id=?", (group_id,)
                ).fetchall():
                    if row["person_id"] != group_seed["owner"]:
                        c.execute(
                            "UPDATE group_members SET last_read=? WHERE group_id=? AND person_id=?",
                            (last_id, group_id, row["person_id"]),
                        )

        for meeting in MEETINGS:
            c.execute(
                "INSERT OR IGNORE INTO meetings(id,owner_id,person_id,starts_at,location,title,status,reason,message) "
                "VALUES(?,?,?,?,?,?,?,?,?)",
                (
                    meeting["id"], meeting["owner_id"], meeting["person_id"],
                    meeting["starts_at"], meeting["location"], meeting["title"],
                    meeting["status"], meeting.get("reason", ""), meeting.get("message", ""),
                ),
            )

        for session_id in FAVORITE_SESSIONS:
            c.execute(
                "INSERT OR IGNORE INTO favorites(person_id,kind,item_id) VALUES('anna-petrova','sessions',?)",
                (session_id,),
            )

    print("Demo data ready.")
    print("Login codes (temporary demo access-code tab):")
    for person in PEOPLE:
        print(f"  {person['code']}  {person['name']}  ({person['company']})")
    print("Seed test data does not use real personal data.")


if __name__ == "__main__":
    main_seed()
