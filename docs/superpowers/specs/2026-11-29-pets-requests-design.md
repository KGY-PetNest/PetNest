# Связка питомцев и заявок владельца (Android <-> Backend)

## Цель
Подключить CRUD питомцев (`/pets`) и заявок владельца (`/requests`), включая загрузку, отображение с кэшированием и удаление фото питомца, к backend Ktor (`https://petnest.hukm.dev`). Роль-специфичные отклики, лента волонтёра, выбор волонтёра и чаты остаются на следующем этапе.

## Backend (`backend/`)
1. **Роль и авторизация**
   - Хелпер `ApplicationCall.requireOwnerUserId()`: проверяет активную сессию, наличие пользователя в БД (`401`) и `role == UserRole.OWNER` (`403`).
   - Все маршруты `/pets` и `/requests` (кроме `GET /pets/{id}/photo`, где достаточно авторизованной сессии + владения питомцем или наличия заявки по нему) требуют `requireOwnerUserId()`.
2. **Питомцы и фото (`pets` table)**
   - Колонки `photo_version` (`BIGINT DEFAULT 0`) и `deleted` (`BOOLEAN DEFAULT FALSE`), добавляются идемпотентным `ALTER TABLE pets ADD COLUMN IF NOT EXISTS` в `configureDatabase()`.
   - Возраст питомца `0..99` (согласовано с Android: `0` = меньше года).
   - `PetCreateRequest` получает `removePhoto: Boolean = false`. При обновлении: новое `photo` перезаписывает байты и инкрементирует `photoVersion`; `removePhoto = true` очищает `photo` и инкрементирует `photoVersion`; `photo == null && !removePhoto` сохраняет текущее фото без изменений.
   - `PetResponse` и `PetDetailResponse` включают `hasPhoto: Boolean` и `photoVersion: Long`.
   - Новый эндпоинт `GET /pets/{id}/photo` отдаёт бинарный образ (`JPEG`/`PNG`/`WebP`) с `Content-Type`.
   - `DELETE /pets/{id}` проверяет активные заявки (`status != COMPLETED`) -> `409 Conflict` с `code = "PET_IN_USE"`. Если у питомца есть только завершённые заявки — выставляет `deleted = true`, иначе удаляет строку физически.
3. **Заявки владельца (`/requests`)**
   - Коды конфликтов в `ConflictException(message, code: String? = null)` сериализуются в `ErrorResponse(errors, code)`:
     - `PET_IN_USE` при удалении питомца с активной заявкой;
     - `REQUEST_OVERLAP` при пересечении дат;
     - `REQUEST_CLOSED` при попытке изменить/удалить заявку со статусом `!= OPEN`.
   - `RequestRepository.hasDateOverlap` проверяет пересечение дат только в рамках того же `petId` и всех незавершённых заявок (`status != COMPLETED`), согласованно с Android.
   - `RequestService.update` и `RequestService.delete` разрешены только при `status == OPEN`.
   - `RequestResponse` дополняется полями `petAnimal`, `petAge`, `petTraits`, `petTraitsOther`, `petFeatures`, `photoVersion`, `ownerName`, `ownerPhone`.

## Android (`android/`)
1. **Сетевой слой и кэш фото**
   - Выносим общую HTTP-логику в `ApiClient` (OkHttp, `X-Session-Id`, разбор `{errors, code}`). `RemoteAuthRepository`, `RemotePetRepository`, `RemoteRequestRepository` используют его.
   - `WireJson`: конвертация `PetKind`, `PetTrait`, `CareFormat`, `RequestStatus` между `CamelCase` и `UPPER_SNAKE_CASE`.
   - `PhotoLoader` + обновление `rememberPhoto(photoUri)` в `Cards.kt`: `http(s)://` загружаются через `OkHttpClient` с `X-Session-Id` (только для `baseUrl`) и кэшируются в памяти (`LruCache`), ключ включает `?v=<photoVersion>`. Локальные `file://`/`content://` читаются через `ContentResolver`. При logout кэш очищается.
2. **Репозитории и состояние**
   - `PetRepository.save(pet): Result<Pet>` возвращает сохранённого питомца с серверным `id` и актуальным `photoUri`, добавлен `suspend fun refresh(): Result<Unit>`.
   - `RemotePetRepository` загружает/сохраняет/удаляет питомцев по `/pets`, кодирует только новые локальные фото (`file://`/`content://`) в Base64, сохраняет неизменённые серверные фото (`removePhoto = false, photo = null`), очищает фото при `photoUri == null` (`removePhoto = true`), маппит `409` (`PET_IN_USE`) в `PetInUseException`, уведомляет `RemoteRequestRepository.syncPet(pet)`.
   - `RemoteRequestRepository` реализует `ownerRequests`, `save`, `delete`, `refreshOwner` через `/requests` (маппинг `REQUEST_OVERLAP` -> `RequestOverlapException`, `REQUEST_CLOSED` -> `RequestClosedException`), а волонтёрскую часть (`feed`, `responses`, `respond`, и т.д.) временно делегирует `InMemoryRequestRepository`. `ownerRequests` начинается с пустого списка без моков.
   - `AppContainer` синхронизирует загрузку и сброс `RemotePetRepository`, `RemoteRequestRepository` и `PhotoLoader` при входе, `verifySession()`, смене профиля и выходе.
3. **UI**
   - `PetProfileScreen`: передаёт `existing?.id.orEmpty()` (без клиентского UUID), проверяет возраст `0..99`, показывает ошибки сохранения (`saveErrorText`) и блокировку удаления с активной заявкой (`PetInUseException`), передаёт реальный серверный `saved.id` в `onSave`.
   - `CreateRequestScreen`: передаёт `existing?.id.orEmpty()`, показывает серверную ошибку при сбое сохранения.
   - `FeedScreen` / `ProfileScreen`: при первом открытии с пустым/ошибочным состоянием при наличии сессии инициируют безопасный фоновый `refresh()`, если начальная синхронизация ещё не выполнена.
