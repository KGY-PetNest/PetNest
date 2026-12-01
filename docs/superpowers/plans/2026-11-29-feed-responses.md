# План реализации: Лента волонтёра, отклики, выбор и завершение

1. **Backend — БД, роли и пользователи**
   - Добавить `created_at` в `UsersTable`/`User`/`UserRepository`, вернуть `id` и `createdAt` в `UserResponse`.
   - Добавить `requireRole(UserRole)` и `requireVolunteerUserId()` в `SessionHelper.kt`.
   - Зарегистрировать новые таблицы и идемпотентные миграции (`users`, `requests`) в `DatabasePlugin.kt`.

2. **Backend — модуль volunteers и расширение requests/feed**
   - Создать `modules/volunteers/{Volunteer,VolunteerRepository,VolunteerService}.kt` и `VolunteersEndpoint.kt`.
   - Добавить `RequestResponsesTable` и поля выбора/завершения в `RequestsTable`/`Request`.
   - Обновить `RequestRepository` и `RequestService` (маскировка адресов/телефона в ленте, сброс откликов при смене условий, ленивое 72ч-автозавершение, выбор, отклик/отмена/отказ, избранное, завершение).
   - Добавить маршруты в `RequestsEndpoint.kt`, создать `FeedEndpoint.kt` и подключить оба роута в `RoutingPlugin.kt`.
   - Проверить сборку backend: `./gradlew build`.

3. **Android — TDD тесты (красные)**
   - Расширить `WireEnumTest` (проверка `HomeConditionType` и `AcceptedPet`).
   - Написать `RemoteVolunteerRepositoryTest` (`refreshMe`, `update`, `loadVolunteer`, `reset`, ошибки 400/404).
   - Расширить `RemoteRequestRepositoryTest` (тесты `/feed`, `respond`, `cancelResponse`, `withdraw`, `loadResponses`, `chooseVolunteer`, `confirmCompletion` для обеих ролей, `toggleFavorite` с откатом, маскировка `RequestClosedException`).

4. **Android — репозитории, DI и экраны**
   - Обновить `AuthStorage`, `AuthUser`, `RemoteAuthRepository`, `InMemoryProfileRepository` (`id`, `joinedAt`).
   - Добавить `RemoteVolunteerRepository` и перевести `RemoteRequestRepository` полностью на серверное API (удалить зависимость от `InMemoryRequestRepository`).
   - Обновить `AppContainer`, `Repositories.kt`, `InMemoryRepositories.kt`, `NavGraph`, `BottomNavGraph`, `EditProfileScreen`, `VolunteerFeedScreen`, `RequestDetailsScreen`, `ResponsesScreen`, `VolunteerProfileScreen`, `FeedScreen`, `ChatInfoScreen`.

5. **Верификация и деплой**
   - Запустить Android `testDebugUnitTest` и `assembleDebug`, проверить отсутствие комментариев, задеплоить обновлённый backend на `192.168.31.82` и проверить БД + HTTPS-эндпоинты.
