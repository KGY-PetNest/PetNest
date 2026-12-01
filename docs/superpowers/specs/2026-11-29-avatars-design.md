# Связка аватаров пользователей (Android <-> Backend)

## Цель
Перенести загрузку, удаление и отображение аватаров пользователей (`Owner` и `Volunteer`) на Ktor backend с кэшированием по `avatarVersion`.

## Backend (`backend/`)
1. **Хранение (`users`)**
   - Колонки `avatar BYTEA NULL` и `avatar_version BIGINT NOT NULL DEFAULT 0` + идемпотентный `ALTER TABLE users ADD COLUMN IF NOT EXISTS` в `DatabasePlugin.kt`.
   - `PhotoCodec` в `plugins/validation/PhotoCodec.kt`: общий разбор Base64, ограничение 10 МБ и определение типа (`image/jpeg`, `image/png`, `image/webp`), переиспользуемый в `PetService` и `UserService`.
2. **DTO и эндпоинты**
   - `UserResponse`, `VolunteerResponse`, `OwnerProfileResponse` включают `hasAvatar: Boolean` и `avatarVersion: Long`.
   - `ReviewResponse` включает `authorHasAvatar` и `authorAvatarVersion`.
   - `PUT /users/me/avatar` (`{ "photo": "<base64>" }`) сохраняет аватар, инкрементирует `avatarVersion`, возвращает `UserResponse`.
   - `DELETE /users/me/avatar` очищает аватар, инкрементирует `avatarVersion`, возвращает `UserResponse`.
   - `GET /users/{id}/avatar` (требует `currentUserId()`) отдаёт бинарные байты с `Content-Type` (`404` если аватара нет).

## Android (`android/`)
1. **Auth и хранение сессии**
   - `AuthUser` и `AuthStorage`/`PrefsAuthStorage` хранят `avatarUri: String?`.
   - `RemoteAuthRepository` получает `(String) -> ByteArray?`, маппит `hasAvatar` + `avatarVersion` в `${api.baseUrl}/users/$id/avatar?v=$avatarVersion`, реализует `updateAvatar(photoUri: String?): Result<Unit>` (`PUT` для локального URI, `DELETE` для `null`).
   - `InMemoryProfileRepository.syncUser` обновляет `avatarUri` (включая сброс в `null`).
2. **Профили и списки**
   - `RemoteVolunteerRepository`, `RemoteOwnerRepository`, `RemoteReviewRepository` строят `avatarUri` по `hasAvatar`/`avatarVersion` с `api.baseUrl`.
   - `EditProfileScreen`: при изменении `avatarUri` вызывает `AppContainer.auth.updateAvatar(avatarUri)` и синхронизирует профиль с итоговым серверным `avatarUri`.
   - Отрисовка во всех экранах работает через существующий `PhotoLoader` с `LruCache` и авторизацией по `X-Session-Id`.
