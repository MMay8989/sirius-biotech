# Sirius.Biotech 2027 — Unified Platform

Единое кроссплатформенное решение для саммита **Сириус.БИОТЕХ 2027** (20–22 мая 2027, Университет «Сириус»): нативное Android KMP приложение, офлайн-готовое Web PWA, защищённый FastAPI-бэкенд с админ-панелью, интерактивный OpenGL/WebGL2-навигатор 2-го этажа без служебных зон и гибридная рекомендательная ML-система.

## Структура монорепозитория

- `backend/` — Единый FastAPI + SQLite сервер (`main.py`), модули опросов/Q&A/рейтингов (`polls_router.py`), партнёров и стендов 9–31 (`partners_router.py`), ротируемого HMAC-QR и 5-мин чек-ина (`qr_router.py`), гибридного RecSys (`recsys_engine.py`, `recsys_router.py`, `embed_worker.py`), админ-панель (`static/admin.*`, включая read-only `isViewer()`), и объединённый набор тестов (`tests/`, 114 tests).
- `composeApp/` — Kotlin Multiplatform / Compose Android приложение с `AndroidKeyStore` AES-256-GCM (`SecureSessionStore.kt`), 7-дневным SQLite `ChatCache.kt`, встроенным интерактивным OpenGL ES навигатором `com.gmcnav.navi` поверх очищенного 2-го этажа (`floor2.bin` + `nav2.u16`), приватным on-device `LocalRecSysEngine.kt`, Light/Dark, RU/EN и новыми MSS-экранами.
- `pwa/` — Attendee Web PWA со строгим CSP (без inline-скриптов и WASM), нативным WebGL2-навигатором (`src/venue*.js`) поверх очищенного 2-го этажа, приватным on-device `edge-recsys.js` (`SBSV` + Rocchio + Local LinUCB) и `mss-modules.js`. Сборка: `python3 pwa/build.py`.
- `shared/` — Единая система дизайн-токенов (`design-tokens.json`), 3-осевая биотех-таксономия (`interest-taxonomy.json`), манифест (`app.json`) и компактные обученные Edge ML-артефакты (`ml/biotech_m2v_int8.bin`, `catalog_vectors.sbsv`, `taxonomy_chips_128d.bin`, `benchmark_report.json`).
- `ml-colab/` — Воспроизводимый 6-ступенчатый пайплайн обучения, MRL-128D ONNX INT8 квантизации, дистилляции Model2Vec, LightGBM LambdaRank + калибровки и 3-дневной симуляции рынка на NVIDIA A100 (`train_biotech_recsys.py`).
- `deploy/` — Production Docker Compose (`server`, `embed_worker`, `mailer`, `proxy`), Nginx с SSE и security-заголовками, консистентный бэкап SQLite (`cloud-backup.sh`) и безопасный скрипт деплоя (`deploy_yandex_vm.sh`).
- `scripts/` — Генератор дизайн-токенов Kotlin/CSS (`generate_design_tokens.py`) и детерминированный сборщик очищенной карты 2-го этажа (`build_biotech_floor2_map.py`).
- `benchmarks/` — Наборы валидации биотех-матчинга (`siriusbiotech_participants_120.jsonl`, `recommendation-profiles.json`).

## Быстрый старт

```bash
# 1. Тесты бэкенда
cd backend && pytest tests/ -q

# 2. Сборка Web PWA (выводит бандл в pwa/dist/)
python3 pwa/build.py

# 3. Сборка Android Debug APK (требуется JDK 21 и Android SDK)
./gradlew :composeApp:assembleDebug --no-daemon

# 4. Безопасный деплой на VM (с автоматическим бэкапом SQLite)
bash deploy/deploy_yandex_vm.sh --host biotech@158.160.205.107 --ssh-key /path/to/key
```

Подробная архитектура описана в [`MASTER_PLAN.md`](MASTER_PLAN.md).
