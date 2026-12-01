# Связка FCM push-уведомлений (Android <-> Backend)

## Цель
Подключить серверную регистрацию FCM-токенов устройств, отзыв токена при выходе и отправку data-уведомлений через FCM HTTP v1 API при новых сообщениях в чате и системных событиях передержки.

## Архитектурные решения
1. **FCM HTTP v1 на чистом JDK (`HttpClient` + `SHA256withRSA` JWT) без лишних зависимостей:**
   - В `backend/build.gradle.kts` не добавляется `firebase-admin` (чтобы не тащить тяжелые транзитивные зависимости и конфликты с Ktor 3 / Exposed).
   - Сервер читает путь к JSON сервисного аккаунта Firebase (`FIREBASE_CREDENTIALS` env или `fcm.credentialsPath` в `application.conf`), подписывает JWT через `java.security.Signature("SHA256withRSA")`, кеширует OAuth2 `access_token` в памяти до истечения срока и шлёт `POST https://fcm.googleapis.com/v1/projects/{project_id}/messages:send`.
   - Если `FIREBASE_CREDENTIALS` не задан (локально или до загрузки ключа на сервер), токен-эндпоинты и БД работают штатно, а отправка мягко пропускается без падения. При ответе FCM `UNREGISTERED` / `404` протухший токен удаляется из БД.
2. **Data-only FCM payload (совместим с `PetMessagingService`):**
   - Сервер отправляет только `data`-поля: `type = "chat_message"`, `chatId`, `role` (роль получателя `OWNER` / `VOLUNTEER`), `title` (`Имя Ф.`), `body` (текст / `"Фото"` / имя PDF / текст системного события), `android.priority = "HIGH"`.
   - За счёт data-only payload уведомление всегда проходит через `PetMessagingService.onMessageReceived` в фоне и в foreground, проверяет текущую роль и открытый чат (`AppForeground.openChatId`).
3. **Хранение токенов (`push_tokens`) и порядок отзыва при logout:**
   - Таблица `push_tokens`: `(user_id, token unique, updated_at)` в `DatabasePlugin.kt`. Один токен принадлежит только текущему вошедшему пользователю (`upsert` привязано к `token`, переназначение при смене аккаунта на одном устройстве).
   - На Android `PushRegistrar.signOut` сначала отзывает токен на сервере (`unregister(sessionId)`), а затем отзывает сессию (`revokeSession(sessionId)`), чтобы `DELETE /push/token` успевал пройти с валидным `X-Session-Id`.

## Backend (`backend/`)
1. **Модуль `modules/push/` (`PushToken.kt`, `PushRepository.kt`, `FcmClient.kt`, `PushService.kt`):**
   - `PushTokensTable` (`push_tokens`), регистрация в `DatabasePlugin.kt`.
   - `PushService.registerToken(userId, token)` и `PushService.unregister(userId, token?)`.
   - `PushService.notifyChatMessage(...)` и `PushService.notifyChatEvent(...)`: запускаются асинхронно в фоновом scope (`PushScope`) после записи в БД.
2. **Маршруты `PushEndpoint.kt` (подключены в `RoutingPlugin.kt`):**
   - `PUT /push/token` (`{ "token": "..." }`) -> `204 No Content`.
   - `DELETE /push/token?token=...` -> `204 No Content`.
3. **Триггеры отправки:**
   - `ChatService.sendMessage` -> уведомление собеседнику (`companionId`).
   - `RequestRepository` (и при ручных действиях `chooseVolunteer` / `withdraw` / `confirmCompletion`, и при ленивом `finalizeExpired`) -> уведомления участникам о системных событиях в чате.

## Android (`android/`)
1. `RemotePushRepository` (`data/repository/RemotePushRepository.kt`): реализация `PushRepository`, хранение активного токена, вызовы `PUT /push/token` и `DELETE /push/token?token=...` с поддержкой передачи `sessionId` при выходе.
2. `Repositories.kt` (`PushRepository.unregister(sessionId: String? = null)`), `PushMessaging.kt` (порядок `unregister` -> `revokeSession`, обновление чатов по входящему push в foreground), `AppContainer.kt` (замена `FakePushRepository` на `RemotePushRepository`).
