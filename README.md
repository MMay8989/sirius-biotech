# Sirius.Biotech

Приложение для участников саммита и веб-панель для организаторов.

## Первый релиз

- **Android и iOS** — каталог участников, программа и встречи.
- **Веб-панель** — управление участниками, программой, слотами и столами.
- **Общий API** — авторизация, данные и правила бронирования.

Первый сквозной сценарий для демо: организатор настраивает слоты и столы, один участник бронирует встречу, второй её подтверждает. Встреча появляется в расписании обоих.

## Дизайн мобильного приложения

Откройте [интерактивный HTML-прототип](docs/design/index.html) из локальной копии репозитория в браузере. Изображения и шрифт лежат рядом в папках `assets` и `fonts`. В левой панели можно выбрать экран, а вверху переключить ширину между 320 и 390 px.

## Веб-панель, API и веб-клиент

- `server/` — FastAPI, панель организатора, API, очередь писем и тесты.
- `web/` — PWA участника, в том числе навигация.
- `shared/`, `app/assets/`, `android-original/res/`, `navigator/`, `tools/` — общие ресурсы и исходники, необходимые для сборки веб-клиента.

## Локальный запуск сервера

Нужны Python 3.12+ и зависимости из `server/requirements-test.txt`. Из корня репозитория:

```sh
python3 -m venv .venv
. .venv/bin/activate
pip install -r server/requirements-test.txt
export ADMIN_CODE="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')"
export PIN_LOOKUP_SECRET="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')"
export DATABASE_PATH="$PWD/server/data/local.sqlite3"
export AVATAR_UPLOAD_DIR="$PWD/server/data/avatars"
export CHAT_IMAGE_DIR="$PWD/server/data/chat-images"
export COOKIE_SECURE=false
PYTHONPATH=server uvicorn main:app --host 127.0.0.1 --port 8080
```

Для PowerShell команды запуска из корня репозитория выглядят так.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r server/requirements-test.txt
$env:ADMIN_CODE = .\.venv\Scripts\python.exe -c "import secrets; print(secrets.token_urlsafe(32))"
$env:PIN_LOOKUP_SECRET = .\.venv\Scripts\python.exe -c "import secrets; print(secrets.token_urlsafe(32))"
$env:DATABASE_PATH = Join-Path $PWD 'server/data/local.sqlite3'
$env:AVATAR_UPLOAD_DIR = Join-Path $PWD 'server/data/avatars'
$env:CHAT_IMAGE_DIR = Join-Path $PWD 'server/data/chat-images'
$env:COOKIE_SECURE = 'false'
$env:PYTHONPATH = Join-Path $PWD 'server'
.\.venv\Scripts\python.exe -X utf8 -m uvicorn main:app --host 127.0.0.1 --port 8080
```

Панель: `http://127.0.0.1:8080/admin`. Для входа используйте значение `ADMIN_CODE`, заданное в текущем терминале. Переменные и локальная база не предназначены для публикации. Укажите постоянные секреты для повторного запуска с сохранением доступа к базе. Тесты: `PYTHONPATH=server pytest -q server/tests`.

## Подготовка демонстрации на тестовом стенде

1. Запустите сервер с отдельной SQLite-базой и локальными каталогами `AVATAR_UPLOAD_DIR` и `CHAT_IMAGE_DIR`. Оставьте SMTP выключенным. Для роли наблюдателя перед запуском задайте отдельный случайный `ADMIN_VIEWER_CODE` длиной от 16 символов. В Compose его можно задать в тестовом файле окружения.
2. Войдите через `/admin` с кодом администратора и создайте профиль с ролью «Организатор». В отдельном сеансе браузера войдите по его коду, откройте «Участники» и зарегистрируйте вымышленного участника. Сохраните выданный код для входа в приложение. Для показа отзыва и восстановления используйте «Закрыть доступ» и «Открыть доступ» в меню участника.
3. В панели организатора, в разделе «Программа» добавьте тестовую сессию. Укажите дату, время начала и окончания и место в поле «Зал». Выберите «Опубликовано», чтобы сессия появилась в приложении участника.
4. Для демонстрации встречи создайте второй тестовый профиль. Укажите интервал в «Встречи → Время для встреч» в веб-клиенте участника или через `PUT /api/v1/meeting-availability` с токеном этого участника. При назначении встречи выберите время и существующее место на карте площадки. Редактора списка столов и бронирования ресурсов по столам в панели нет. Поле «Зал» задаёт подпись в программе, а место встречи выбирается из карты.

### Сквозная проверка в Chromium

После сборки `web/dist` установите Playwright в то же виртуальное окружение, в котором установлены зависимости сервера. В первом терминале запустите локальный стенд.

```sh
python -m pip install playwright
python -m playwright install chromium
export SBS_TEST_STAND="$(mktemp -d)" SBS_TEST_PORT=3000
printf '%s\n' "$SBS_TEST_STAND"
PYTHONPATH=server:server/tests python -m uvicorn browser_stand:app --host 127.0.0.1 --port "$SBS_TEST_PORT"
```

Во втором терминале задайте `SBS_TEST_STAND` по пути, напечатанному при запуске, и выполните `SBS_TEST_PORT=3000 python server/tests/browser_admission.py`. Каждый прогон начинайте с новой тестовой базы. Сценарий сам создаёт вымышленные профили, проверяет режимы онлайн и офлайн и сохраняет снимки в каталоге стенда. При использовании установленного Chromium передайте путь к нему в `SBS_CHROMIUM`.

## Сборка веб-клиента

Установите зависимости Python из `server/requirements-test.txt`, Java и Kotlin 1.9.24. Компилятор и его зависимости должны находиться в Gradle cache (`~/.gradle/caches/modules-2/files-2.1`), либо укажите этот каталог в переменной `SBS_KOTLIN_CACHE`. Запустите `python -X utf8 scripts/build_web.py`. Готовый веб-клиент появится в `web/dist/`; для совместной проверки с API используйте описанный выше локальный стенд.

Данные в `server/fixtures/` — архивные и адаптированные материалы программы, которые не являются утверждённой программой 2027 года. Не публикуйте реальные коды доступа, базы, файлы окружения или фотографии участников. Сторонние ресурсы сохраняют собственные условия использования.

## Как работаем

1. Создаём задачу в Issues. Указываем ответственного, ожидаемый результат и критерии приёмки.
2. Создаём отдельную ветку от `main` и связываем pull request с задачей.
3. Описываем в pull request, что изменилось и как это проверить. Сливаем изменения после ревью.

Обсуждения ведём в Telegram, созвоны проводим в Яндекс Телемосте.


## Android-приложение (KMP + Compose) и локальный backend

В ветке `Android_App` добавлены исходники нового Android-приложения и расширенный demo-backend. Готовый APK опубликован в [GitHub Releases](https://github.com/MMay8989/sirius-biotech/releases/tag/android-test-v0.1):

- APK: [скачать из GitHub Releases](https://github.com/MMay8989/sirius-biotech/releases/download/android-test-v0.1/sirius-biotech-2027-stage0-debug.apk) (`sirius-biotech-2027-stage0-debug.apk`, SHA-256 `6639cd24088dc13a25a680903df085728e925079d9977ccd2615517364a78d7e`)
- инструкция для тестирования: [`docs/ANDROID_APP.md`](docs/ANDROID_APP.md)
- запуск и подключение локального backend (эмулятор, USB, Wi‑Fi, SMTP): [`docs/LOCAL_BACKEND.md`](docs/LOCAL_BACKEND.md)
- контракт API: [`docs/API_CONTRACT.md`](docs/API_CONTRACT.md)

Быстрый запуск:

```bash
./scripts/run_backend.sh
curl http://127.0.0.1:8080/health
adb install -r sirius-biotech-2027-stage0-debug.apk
```
