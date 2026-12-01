# Связка ленты волонтёра, откликов, выбора и завершения передержки

## Цель
Подключить к Ktor backend все ключевые сценарии взаимодействия владельца и волонтёра: анкету волонтёра (`/volunteers`), ленту заявок волонтёра (`/feed`), отклики/отмену отклика/отказ, выбор волонтёра владельцем, избранное, сброс откликов при смене условий и обоюдное подтверждение завершения передержки.

## Backend (`backend/`)
1. **Идентификаторы пользователей и роли (`users`, `sessions`)**
   - `UsersTable`: добавить колонку `created_at DATE NOT NULL DEFAULT CURRENT_DATE` (идемпотентный `ALTER TABLE users ADD COLUMN IF NOT EXISTS` в `DatabasePlugin.kt`).
   - `UserResponse` дополняется полями `id: Long` и `createdAt: LocalDate`.
   - `SessionHelper`: `ApplicationCall.requireRole(role: UserRole)` + `requireOwnerUserId()` и `requireVolunteerUserId()` (`403` при несовпадении роли).
2. **Анкеты волонтёров (`modules/volunteers/`)**
   - Таблицы: `volunteer_profiles` (`user_id` PK -> `users.id`, `experience`, `about`, `home_conditions_other`, `accepted_pets_other`), `volunteer_home_conditions`, `volunteer_accepted_pets`, `volunteer_formats`.
   - Эндпоинты: `GET /volunteers/me`, `PUT /volunteers/me` (`VOLUNTEER`), `GET /volunteers/{id}` (любой авторизованный пользователь; телефон возвращается только самому волонтёру либо владельцу, у которого этот волонтёр выбран на активной/завершённой заявке).
   - `completedCount` считается по таблице `requests` (`chosen_volunteer_id == userId && status == COMPLETED`).
3. **Отклики, выбор и завершение (`requests`, `feed`)**
   - `RequestsTable` (плюс `ALTER TABLE`): `chosen_volunteer_id` (`NULL`), `owner_confirmed_completion` (`FALSE`), `volunteer_confirmed_completion` (`FALSE`), `completion_started_at` (`BIGINT NULL`).
   - Новая таблица `request_responses` (`request_id`, `volunteer_id`, `favorite`, `created_at`; PK `(request_id, volunteer_id)`).
   - Ленивое автозавершение через 72 часа после первого подтверждения завершения одной из сторон.
   - `RequestService.update`: при смене `petId`, `start`, `end` или `format` удаляет все строки `request_responses` для заявки.
   - `RequestResponse`: для владельца возвращает `responderIds`, `favoriteIds`, `chosenVolunteerId`, `chosenVolunteerName`, флаги подтверждения; для волонтёра до выбора маскирует `address` (до улицы/города без номеров), очищает `addressDetails` и `ownerPhone`.
   - Эндпоинты владельца (`/requests`):
     - `GET /requests/{id}/responses` -> `List<VolunteerResponse>`
     - `PUT /requests/{id}/chosen-volunteer` (`volunteerId: Long?`) -> выбор/снятие выбора (`OPEN` <-> `VOLUNTEER_CHOSEN`, запрет выбора нового после `start`, запрет при подтверждённом завершении -> `409 REQUEST_CLOSED`)
     - `POST /requests/{id}/complete` -> отметка завершения владельцем (при согласии обеих сторон статус -> `COMPLETED`)
     - `PUT/DELETE /requests/{id}/favorites/{volunteerId}` -> избранное
   - Эндпоинты волонтёра (`/feed`):
     - `GET /feed` -> `{ requests, respondedIds }` (все открытые будущие/текущие заявки + заявки, на которые волонтёр откликнулся или выбран)
     - `POST/DELETE /feed/{id}/respond` -> отклик / отмена отклика (`409 REQUEST_CLOSED` если заявка закрыта/выбран другой или волонтёр уже выбран)
     - `POST /feed/{id}/withdraw` -> отказ выбранного волонтёра (`OPEN`, очищает `chosenVolunteerId` и удаляет отклик)
     - `POST /feed/{id}/complete` -> отметка завершения волонтёром (при согласии обеих сторон статус -> `COMPLETED`)

## Android (`android/`)
1. **Сессия и реальные ID**
   - `AuthUser` и `AuthStorage` хранят `id: String` и `joinedAt: LocalDate?`, синхронизируемые в `ProfileRepository`, `VolunteerRepository` (`currentVolunteerId`) и `OwnerRepository` (`currentOwnerId`).
   - Экраны `BottomNavGraph`, `EditProfileScreen`, `VolunteerFeedScreen`, `RequestDetailsScreen`, `ChatInfoScreen` используют `AppContainer.volunteers.currentVolunteerId` вместо `MockData.CURRENT_VOLUNTEER_ID`.
2. **Репозитории**
   - `RemoteVolunteerRepository`: `GET/PUT /volunteers/me`, `GET /volunteers/{id}`, `upsertAll` для кэша откликнувшихся волонтёров, без мок-данных.
   - `RemoteRequestRepository` полностью берёт на себя `ownerRequests`, `feed`, `respondedIds`, `responses`, `favorites` и все действия владельца и волонтёра (без делегата `InMemoryRequestRepository`), с маппингом `409 REQUEST_CLOSED` -> `RequestClosedException`.
3. **UI и синхронизация**
   - `VolunteerFeedScreen`, `RequestDetailsScreen`, `ResponsesScreen`, `VolunteerProfileScreen`, `FeedScreen` загружают актуальные данные с сервера при открытии и показывают индикатор загрузки вместо ложного «Не найдено» во время первого запроса.
   - `VolunteerProfileScreen` и `EditProfileScreen` поддерживают пустую начальную анкету нового волонтёра и корректно сохраняют анкету на сервер.
