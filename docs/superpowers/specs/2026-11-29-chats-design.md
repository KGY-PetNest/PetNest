# Связка чатов и вложений (Android <-> Backend)

## Цель
Перевести переписки, системные события по заявке, блокировки, жалобы, счётчики непрочитанных и загрузку/просмотр вложений (фото и PDF до 20 МБ) с `InMemoryChatRepository` на Ktor backend с сохранением в PostgreSQL и мгновенной доставкой при активном приложении.

## Архитектурные решения
1. **Единый чат на пару `(requestId, volunteerId)`:**
   - В БД хранится одна запись чата на заявку и откликнувшегося/выбранного волонтёра (`uniqueIndex(request_id, volunteer_id)`).
   - Состояния блокировки (`owner_blocked`, `volunteer_blocked`), мягкого удаления/очистки истории (`owner_hidden`, `owner_cleared_after_msg_id`, `volunteer_hidden`, `volunteer_cleared_after_msg_id`) и отметки прочтения (`owner_last_read_msg_id`, `volunteer_last_read_msg_id`) ведутся независимо для каждой стороны.
2. **Realtime через in-process event bus + long-polling (`GET /chats/events`):**
   - `ChatEventBus` хранит монотонный токен (`<bootId>:<seq>`) на пользователя.
   - При любой мутации чата (сообщение, прочтение, блок/разблок, системное событие) пушатся ID затронутых пользователей.
   - `GET /chats/events?afterToken=...&waitMs=10000` сразу отвечает `{ "token": "...", "changed": true }` если у пользователя уже есть более свежий `seq` или сменился `bootId`, иначе ждёт до 10 с (ниже `15s` `readTimeout` клиента `ApiClient`) и отвечает через обычный JSON без WebSocket/SSE-настройки nginx.
3. **Вложения через `multipart/form-data` и PostgreSQL `BYTEA`:**
   - Фото (`image/jpeg`, `image/png`, `image/webp`) и `PDF` (`application/pdf`, заголовок `%PDF`) до 20 МБ отправляются бинарным `multipart/form-data` в `POST /chats/{id}/messages` (без раздувания Base64) и сохраняются в `chat_attachments` (внутри тома `postgres-data`).
   - В `nginx` на сервере выставляется `client_max_body_size 30m` для поддержки 20 МБ вложений и фото.
   - На Android удалённые вложения (и фото, и PDF) кешируются по URL с заголовком `X-Session-Id` в `cacheDir/chat_cache/` через `AttachmentLoader`.

## Backend (`backend/`)
1. **Модуль `modules/chats/` (`Chat.kt`, `ChatRepository.kt`, `ChatService.kt`) и `DatabasePlugin.kt`:**
   - Таблицы `chats`, `chat_messages`, `chat_attachments`, `chat_reports` + `ChatEvent`, `AttachmentKind`.
   - `PhotoCodec` расширен общим декодером/проверкой вложений `AttachmentCodec` (или методами для 20 МБ фото + PDF).
   - Интеграция с `requests`:
     - `RequestService.chooseVolunteer` -> события `CHOICE_CANCELLED` прежнему волонтёру (если был выбран и чат есть) и `VOLUNTEER_CHOSEN` новому (создаёт/раскрывает чат при необходимости).
     - `RequestService.withdraw` -> событие `VOLUNTEER_WITHDREW`.
     - `RequestRepository.confirmCompletion` / `finalizeExpired` -> событие `COMPLETED` при переходе в `COMPLETED` (`appendEventTx` в транзакции + `ChatEventBus.publish` после коммита).
     - `RequestService.delete` -> каскадное удаление `chat_reports`, `chat_attachments`, `chat_messages`, `chats` по `requestId`.
2. **Маршруты `ChatsEndpoint.kt` (все требуют `currentUserId()` и участие в чате):**
   - `GET /chats` — список нескрытых чатов пользователя с последним видимым сообщением, `unreadCount`, статусами `blocked`/`blockedByCompanion`, `companionPhone` (если выбран) и данными питомца/заявки.
   - `POST /chats` (`{ requestId, volunteerId }`) — открыть/создать чат (проверяя, что вызывающий — владелец заявки или сам `volunteerId`, участвующий в откликах/выборе).
   - `GET /chats/{id}/messages?afterId=0` — сообщения чата новее `clearedAfterMsgId` (и `afterId`), с вычисленным `status` (`SENT` / `READ`) и метаданными вложения.
   - `POST /chats/{id}/messages` — `multipart/form-data` (`text`, `file`, `kind`, `width`, `height`), проверка прав записи и отсутствия блокировок (`403`), возврат `201 Created`.
   - `GET /chats/{id}/attachments/{attachmentId}` — отдача байтов вложения с `Content-Type` и `Cache-Control`.
   - `POST /chats/{id}/read` — обновление `lastReadMsgId`, уведомление обоих участников.
   - `POST /chats/{id}/block` и `DELETE /chats/{id}/block` — блокировка/разблокировка собеседника текущей стороной.
   - `POST /chats/{id}/report` — сохранение жалобы (`reason`, `comment`) в `chat_reports`.
   - `DELETE /chats/{id}` — скрытие чата и установка `clearedAfterMsgId` только для вызывающей стороны.
   - `GET /chats/events` — long-poll сигнала обновлений.

## Android (`android/`)
1. **Модели и сеть:**
   - В `Models.kt`: `Chat` получает `blockedByCompanion: Boolean = false` и `companionPhone: String = ""`.
   - В `ApiClient.kt`: `sendMultipart(...)` и потоковый `downloadToFile(url, target, includeSession)`.
   - `AttachmentLoader.kt`: потоковое скачивание и файловый кэш `chat_cache/` для `http(s)` вложений (используется и в `ChatAttachments.kt`, и в `AttachmentViewerScreen.kt`, очищается при выходе).
   - `RemoteChatRepository`: реализация `ChatRepository` (плюс `ensureMessagesLoaded`, `refresh`, `startSync`, `reset`), оптимистичные `Sending`/`Failed` сообщения с `resend`, дедупликация, генерация `incoming` для `ChatNotifier` только на действительно новые чужие сообщения после первичной синхронизации.
2. **Экраны и DI:**
   - `AppContainer`: замена `InMemoryChatRepository` на `RemoteChatRepository`, настройка `AttachmentLoader`, старт/стоп цикла синхронизации по сессии (с паузой при `AppForeground.visible == false`).
   - `ConversationScreen`: загрузка истории (`ensureMessagesLoaded`), корректный баннер при `blockedByCompanion` (без кнопки саморазблокировки), проброс `companionPhone` в `ChatInfoScreen`.
