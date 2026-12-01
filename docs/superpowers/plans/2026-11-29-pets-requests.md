# План реализации: Питомцы и заявки владельца

1. **Backend — инфраструктура ошибок и ролей**
   - Добавить опциональный `code: String? = null` в `ConflictException` и `@Serializable ErrorResponse(errors, code)` в `StatusPagesPlugin.kt`.
   - Добавить `ApplicationCall.requireOwnerUserId()` в `SessionHelper.kt`.
   - Добавить колонки `photo_version` и `deleted` в `PetsTable` + `ALTER TABLE pets ADD COLUMN IF NOT EXISTS` в `DatabasePlugin.kt`.

2. **Backend — питомцы и заявки**
   - Обновить `PetRepository`: фильтрация `deleted eq false` для списка/активного поиска, `findByIds`, `traitsOf(ids)`, `updatePhoto` / `clearPhoto` с инкрементом `photoVersion`, `softDelete`.
   - Обновить `PetService` (`age in 0..99`, `removePhoto`, `photoVersion`, проверка активных заявок при `delete` -> `ConflictException("...", "PET_IN_USE")`, выдача фото для `GET /pets/{id}/photo`) и `PetsEndpoint` (`requireOwnerUserId()`, `GET /pets/{id}/photo`).
   - Обновить `RequestRepository.hasDateOverlap` (учёт `petId` и `status neq COMPLETED`) и добавить `hasActiveForPet` / `hasAnyForPet`.
   - Обновить `RequestService` (`OPEN`-проверка для `update`/`delete` с кодом `REQUEST_CLOSED`, `REQUEST_OVERLAP`, расширенный `RequestResponse`, пакетная загрузка питомцев/черт/владельца) и `RequestsEndpoint` (`requireOwnerUserId()`).
   - Проверить сборку backend: `./gradlew build`.

3. **Android — TDD тесты (сначала красные)**
   - `WireEnumTest`: обратимый маппинг всех значений `PetKind`, `PetTrait`, `CareFormat`, `RequestStatus`.
   - `RemotePetRepositoryTest` (`HttpServer`): `refresh`, `create` с локальным фото -> серверный `id` и `?v=1`, `update` без смены фото (`removePhoto=false, photo=null`) vs с удалением фото (`removePhoto=true`), `409 PET_IN_USE` -> `PetInUseException`, ошибка 400/403.
   - `RemoteRequestRepositoryTest` (`HttpServer`): `refreshOwner` (разбор расширенного `RequestResponse`), `create`/`update`, `409 REQUEST_OVERLAP` -> `RequestOverlapException`, `409 REQUEST_CLOSED` -> `RequestClosedException`, `delete` + `409 REQUEST_CLOSED`.

4. **Android — сетевой слой, кэш фото и UI**
   - Вынести `ApiClient` (и перевести `RemoteAuthRepository` на него без поломки существующих тестов).
   - Реализовать `WireJson`, `PhotoLoader` (`LruCache` + OkHttp + auth), `RemotePetRepository`, `RemoteRequestRepository`.
   - Обновить `Repositories.kt`, `InMemoryRepositories.kt`, `AppContainer.kt`, `Cards.kt` (`rememberPhoto`), `PetProfileScreen.kt`, `CreateRequestScreen.kt`, `ProfileScreen.kt`, `FeedScreen.kt`.

5. **Верификация**
   - Запустить Android `testDebugUnitTest` и `assembleDebug`, проверить отсутствие комментариев в изменённых `.kt` файлах.
