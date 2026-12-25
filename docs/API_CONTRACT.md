# API-контракт Android-приложения

Приложение работает с REST/JSON API по префиксу `/api/v1` и SSE-потоком `/api/v1/events`. Референсная реализация — `backend/main.py`.

## Базовые правила

- Base URL задаётся в приложении на экране входа.
- Авторизация: `Authorization: Bearer <access_token>` (кроме `/health`, `/api/v1/config`, `/api/v1/public/bootstrap` и auth-эндпоинтов).
- Клиент отправляет `X-Device-Id` (стабильный UUID установки) и `X-Device-Name`; одинаковый `X-Device-Id` заменяет предыдущий токен этой установки.
- Ответ при неверном/отозванном токене — `401`; приложение сразу завершает сеанс и возвращает экран приветствия.
- JSON в UTF-8. Загрузка файлов — `multipart/form-data`, поля `file`.
- Идемпотентность сообщений: `client_message_id` (UUID) в теле сообщения; повтор с тем же ID не должен создавать дубль.
- Вложения: до 10 файлов, файл до 10 МиБ; изображения JPEG/PNG/WebP.

## Основные эндпоинты, используемые APK

### Здоровье и конфигурация
- `GET /health`
- `GET /api/v1/config` → `{forum_closed, maintenance}`
- `GET /api/v1/bootstrap` — сессии, посты, люди, партнёры, избранное/расписание для текущего пользователя
- `GET /api/v1/public/bootstrap` — гостевой режим без контактов

### Авторизация и профиль
- `POST /api/v1/auth/login` `{code}` — вход по коду участника
- `POST /api/v1/auth/search-email` `{email}` → `{items:[{selection_id, name, contact}]}`
- `POST /api/v1/auth/send-pin` `{selection_id}` → `{challenge_id, contact}` (+ `demo_code` только при `SBS_DEMO_MAIL=1`)
- `POST /api/v1/auth/verify-pin` `{challenge_id, code}` → `{access_token, profile}`
- `POST /api/v1/auth/password-login` `{email, password}`
- `POST /api/v1/auth/password` `{password}` — установить пароль
- `POST /api/v1/auth/password-reset/request`, `/confirm`
- `POST /api/v1/auth/recovery`
- `GET/PATCH /api/v1/me/profile`
- `POST /api/v1/profile/avatar`
- `GET /api/v1/me/sessions`, `DELETE /api/v1/me/sessions/{id}`, `POST /api/v1/me/sessions/revoke-others`
- `POST /api/v1/me/password/request-code`, `/me/password/change`
- `POST /api/v1/me/delete-request`, `/me/delete-confirm`
- `GET/POST/DELETE /api/v1/blocks...`, `GET/POST/DELETE /api/v1/me/hidden-recommendations...`
- `GET/POST/DELETE /api/v1/me/muted...` — беззвучный режим (`target_id`, `actor_id` в уведомлениях)
- `POST /api/v1/reports`

### Чаты, группы, вложения
- `GET /api/v1/chats`, `POST /api/v1/chats` `{person_id}`
- `PUT /api/v1/chats/{chat_id}/state` `{hidden, muted, last_read}`
- `GET /api/v1/chats/{chat_id}/messages?limit=100&offset=0`
- `POST /api/v1/chats/{chat_id}/messages` `{text, reply_to_id?, forwarded_from?, client_message_id?, attachment_ids?}`
- `DELETE /api/v1/chats/{chat_id}/messages/{message_id}`, `DELETE /api/v1/chats/{chat_id}/messages`
- `POST /api/v1/chats/{chat_id}/attachments`, `GET /api/v1/chats/{chat_id}/attachments/{id}`
- `POST /api/v1/chats/{chat_id}/files`, `GET /api/v1/chats/{chat_id}/files/{id}`
- `POST /api/v1/chats/{chat_id}/typing` `{typing}`
- `GET /api/v1/chats/{chat_id}/activity` → для direct `{online,last_seen,typing}`, для group `{typing_users:[{id,name}]}`
- `GET /api/v1/presence?ids=a,b`, `POST /api/v1/presence/heartbeat`
- Группы: `POST /api/v1/groups`, `GET/PATCH/DELETE /api/v1/groups/{id}`, `PATCH /api/v1/groups/{id}/permissions`, `POST /api/v1/groups/{id}/avatar`, `POST/PATCH/DELETE /api/v1/groups/{id}/members...`, `POST /api/v1/groups/{id}/leave`

### Уведомления
- `GET /api/v1/notifications` → `{items:[{id,kind,title,body,target_type,target_id,created_at,read,actor_id}], unread}`
- `POST /api/v1/notifications/read` `{ids, all}`
- `DELETE /api/v1/notifications/{id}`

### Встречи, расписание, программа
- `GET /api/v1/meeting-availability`, `PUT /api/v1/meeting-availability`
- `GET /api/v1/meeting-options?person_id=...`
- `GET/POST /api/v1/meetings`, `PATCH /api/v1/meetings/{id}` `{status, reason?}`
- `POST /api/v1/meetings/{id}/counter`
- `GET/PUT /api/v1/favorites`, `PUT /api/v1/schedule/{session_id}`

## SSE для активного приложения

`GET /api/v1/events` с `Authorization: Bearer ...` возвращает `text/event-stream`. События:

- `ready` — соединение установлено;
- `presence` — `{id, online, last_seen}`;
- `typing` — `{chat_id, person_id, typing}`;
- `message` — `{chat_id}` (клиент перезагружает сообщения/список чатов);
- `notification` — `{id}` (клиент обновляет ленту и показывает in-app баннер, если пользователь не в этом чате).

Сервер шлёт `: ping` при отсутствии событий. Пока SSE открыт, backend считает пользователя онлайн; при разрыве соединения отправляет `presence` офлайн. Приложение держит SSE только на переднем плане; в фоне/закрытом состоянии используется WorkManager-фолбэк. Для полноценного push при закрытом приложении нужен FCM (пока не подключён).

## Совместимость с внешним backend

Чтобы подключить собственный backend без переписывания Android-клиента, он должен вернуть те же пути, поля JSON, коды ошибок, multipart-загрузки, SSE-события и семантику `401`. Дополнительно нужно сохранить:

- идемпотентность сообщений по `client_message_id`;
- формат уведомлений и `actor_id` для mute;
- `online`/`last_seen`/`typing` в presence/activity;
- `demo_code` отсутствует при реальной почте;
- HTTPS для release-сборки.

Карта, рекомендации и часть бизнес-правил пока клиентские/demo и требуют отдельной адаптации при переходе на production-backend по ТЗ.
