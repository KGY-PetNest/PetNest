# План реализации: Отзывы, жалобы и профили владельцев

1. **Backend**
   - Создать `modules/reviews/{Review,ReviewRepository,ReviewService}.kt`, эндпоинты `ReviewsEndpoint.kt` и `OwnersEndpoint.kt` (`GET /owners/{id}`, `GET /owners/{id}/reviews`).
   - Добавить `GET /volunteers/{id}/reviews` в `VolunteersEndpoint.kt` и `hasCompletedWithVolunteer` / подсчёт завершённых заявок владельца в `RequestRepository` / `ReviewService`.
   - Зарегистрировать `ReviewsTable` и `ReviewReportsTable` в `DatabasePlugin.kt` и маршруты в `RoutingPlugin.kt`.
   - Проверить `./gradlew build`.

2. **Android — TDD тесты (красные)**
   - Расширить `WireEnumTest` тестами для `ReportReason`.
   - Написать `RemoteOwnerRepositoryTest` (`loadOwner`, live-обновление текущего владельца, `upsertAll`, `reset`, 404).
   - Написать `RemoteReviewRepositoryTest` (`refreshMine`, `loadForVolunteer` + авторы, `loadForOwner`, `add` с дубликатом 409, `report`, `reset`).

3. **Android — реализация и UI**
   - Добавить `RemoteOwnerRepository` и `RemoteReviewRepository`, обновить `Models.kt`, `Repositories.kt`, `AppContainer.kt`.
   - Обновить `ReviewSheet` (`Reviews.kt`) + `FeedScreen`, `ResponsesScreen`, `VolunteerProfileScreen`, `ReviewsScreen`, `OwnerProfileScreen`, `RequestDetailsScreen`.

4. **Верификация и деплой**
   - Прогнать `testDebugUnitTest` и `assembleDebug`, проверить отсутствие комментариев, задеплоить backend на `192.168.31.82` и проверить таблицы и HTTPS-маршруты.
