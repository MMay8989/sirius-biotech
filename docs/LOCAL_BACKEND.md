# Локальный backend для тестирования Android-приложения

## 1. Что понадобится

- WSL2 (Ubuntu) или Linux с Python 3.12+; для сборки APK — JDK 21 и Android SDK.
- `uv` (используется `scripts/run_backend.sh`, если окружение ещё не создано).
- Android-эмулятор или телефон с отладочной сборкой APK.
- Для реальной почты — SMTP-доступ тестового ящика.

Все локальные данные лежат в `.data/` и не должны коммититься: база, загрузки, `smtp.env`.

## 2. Запуск backend

Из корня репозитория:

```bash
./scripts/run_backend.sh
```

Скрипт:

- создаёт `backend/.venv`, если его нет;
- создаёт и заполняет `.data/sbs.sqlite3`, если базы ещё нет;
- запускает FastAPI на `0.0.0.0:8080`.

Проверка:

```bash
curl http://127.0.0.1:8080/health
# {"status":"ok"}
```

Локальные значения по умолчанию (можно переопределить переменными окружения или `.data/smtp.env`):

- `ADMIN_CODE=sirius-demo-admin-2027-local` — вход в `/admin`;
- `PIN_LOOKUP_SECRET=sirius-demo-pin-secret-2027-local`;
- `SBS_DEMO_MAIL=1` — demo-режим почты;
- `DATABASE_PATH=.data/sbs.sqlite3`.

Для реального тестового стенда задайте собственные `ADMIN_CODE` и `PIN_LOOKUP_SECRET`.

## 3. Админ-панель

Откройте `http://127.0.0.1:8080/admin` и введите код организатора. В локальном запуске это `sirius-demo-admin-2027-local`.

В разделе «Участники» можно:

- создать участника и задать **Email для входа по коду**;
- посмотреть/скопировать код доступа;
- отправить письмо с кодом;
- изменить данные, закрыть/открыть доступ, удалить участника.

Email уникален среди активных участников. Для входа по почте в приложении используется вкладка **«По коду»**: введите email → получите 6-значный код → подтвердите.

## 4. Демо-аккаунты

| Код | Участник |
|---|---|
| `111111` | Анна Петрова |
| `222222` | Марк Левин |
| `333333` | Дмитрий Волков |
| `444444` | Елена Соколова |
| `555555` | Игорь Смирнов |
| `666666` | Ольга Кузнецова |
| `777777` | Мария Ким |

В приложении их можно вводить на вкладке **«Код участника»**. Для проверки входа по email можно изменить email участника в админке на свой тестовый ящик.

## 5. Почта

### Demo-режим (без SMTP)

По умолчанию `SBS_DEMO_MAIL=1`: письма не уходят, код возвращается в ответе API как `demo_code`. Это только для локальной разработки.

### Реальный SMTP

Создайте `.data/smtp.env` (файл игнорируется git):

```env
SBS_DEMO_MAIL=0
SBS_SMTP_HOST=smtp.yandex.ru
SBS_SMTP_PORT=465
SBS_SMTP_SECURITY=ssl
SBS_SMTP_USER='your-test-mailbox@yandex.ru'
SBS_SMTP_PASSWORD='app-password-here'
SBS_SMTP_FROM='your-test-mailbox@yandex.ru'
```

Запустите backend и отдельный worker для приглашений из админки:

```bash
./scripts/run_backend.sh
./scripts/run_mail_worker.sh
```

Коды входа, сброса пароля и удаления аккаунта отправляются синхронно из backend; письма-приглашения — через `mail_worker.py` и таблицу `mail_outbox`. В локальной админке статус письма виден в карточке участника.

Пароли и сервисные JSON не коммитьте. Не используйте production-ящик для публичных демо.

## 6. Подключение APK к backend

APK скачайте из GitHub Releases: https://github.com/MMay8989/sirius-biotech/releases/tag/android-test-v0.1 (прямая ссылка: https://github.com/MMay8989/sirius-biotech/releases/download/android-test-v0.1/sirius-biotech-2027-stage0-debug.apk). На экране входа нажмите **«Сервер: …»** и укажите адрес.

### Android-эмулятор

По умолчанию используется `http://10.0.2.2:8080`.

### Телефон по USB

```bash
adb reverse tcp:8080 tcp:8080
```

В приложении укажите `http://127.0.0.1:8080`. Для второго телефона выполните `adb reverse` для его serial:

```bash
adb -s <serial> reverse tcp:8080 tcp:8080
```

### Телефон по Wi‑Fi

Backend в WSL слушает `0.0.0.0:8080`, но для доступа с других устройств LAN нужен проброс порта Windows → WSL и разрешение брандмауэра. Запустите **PowerShell от имени администратора**:

```powershell
cd D:\Projects\Sirius_Biotech_Sammit_2027
powershell -ExecutionPolicy Bypass -File .\scripts\enable_wifi_backend.ps1
```

Скрипт создаёт portproxy и правило брандмауэра для профиля Any, затем печатает адрес вида `http://<Wi-Fi IP компьютера>:8080`. Проверьте с телефона:

```text
http://<Wi-Fi IP компьютера>:8080/health
```

Затем укажите этот адрес в приложении. Телефон и компьютер должны быть в одной Wi‑Fi-сети. IP WSL может измениться после перезапуска — запустите скрипт повторно. Удалить правило:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\enable_wifi_backend.ps1 -Remove
```

## 7. Проверка API вручную

```bash
# вход по коду участника
curl -sS -X POST http://127.0.0.1:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -H 'X-Device-Id: test-device' \
  -d '{"code":"111111"}'

# health
curl -sS http://127.0.0.1:8080/health
```

## 8. Тесты backend

```bash
cd backend
PYTHONPATH=. .venv/bin/pytest -q
```

Ожидается `89 passed`.

## 9. Частые проблемы

| Проблема | Решение |
|---|---|
| `health` не открывается на компьютере | Проверьте, что backend запущен; порт 8080 не занят другим процессом |
| Телефон по Wi‑Fi не открывает `health` | Запустите `enable_wifi_backend.ps1` от администратора; проверьте, что сеть не Public-only/изолирована; проверьте Wi‑Fi IP через `ipconfig` |
| После перезапуска WSL пропал Wi‑Fi-доступ | IP WSL изменился — перезапустите `enable_wifi_backend.ps1` |
| В приложении «Не удалось подключиться» | Проверьте выбранный адрес сервера и `adb reverse`/Wi‑Fi; на эмуляторе должен быть `10.0.2.2:8080` |
| Письмо не приходит | Проверьте `.data/smtp.env`, `SBS_DEMO_MAIL=0`, запущен ли `mail_worker.py`, статус письма в админке |
| После выхода/смены устройства сессия пропала | Это нормально: токен отозван или заменён новым входом с того же устройства |
| Нужен внешний backend | См. `docs/API_CONTRACT.md`: backend должен реализовать совместимый `/api/v1` и SSE `/api/v1/events` |

## 10. Безопасность

- Не коммитьте `.data/`, `.data/smtp.env`, `Token for git.txt`, service-account JSON и APK-ключи.
- В публичном стенде задайте собственные `ADMIN_CODE` и `PIN_LOOKUP_SECRET`.
- `SBS_DEMO_MAIL=1` и возврат `demo_code` запрещены в продакшене.
- Для публичного доступа нужен HTTPS reverse proxy; debug APK разрешает cleartext HTTP только для локального теста.
- Для фоновых push при закрытом приложении нужен FCM или другой push-провайдер; текущий WorkManager-фолбэк имеет задержку до 15 минут.
