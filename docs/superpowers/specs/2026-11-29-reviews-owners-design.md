# Связка отзывов, жалоб на отзывы и профилей владельцев

## Цель
Перевести отзывы (`reviews`), жалобы на отзывы и публичные профили владельцев (`owners`) на Ktor backend (`https://petnest.hukm.dev`) без использования мок-данных.

## Backend (`backend/`)
1. **Модуль отзывов (`modules/reviews/`)**
   - `ReviewsTable`: `request` (unique -> `requests.id`), `author` (-> `users.id`), `volunteer` (-> `users.id`), `rating` (1..5), `text` (10..1000), `createdAt` (`DATE`).
   - `ReviewReportsTable`: `review` (-> `reviews.id`), `reporter` (-> `users.id`), `reason` (`SPAM, RUDE, FRAUD, INAPPROPRIATE, FAKE, OTHER`), `comment` (`varchar(1000)`), `createdAt` (`BIGINT`), PK по уникальному индексу `(review_id, reporter_id)`.
   - Валидация создания отзыва (`POST /reviews`): только `OWNER`, заявка принадлежит владельцу и имеет статус `COMPLETED`, есть `chosenVolunteerId`, повторный отзыв по заявке запрещён (`409 Conflict`).
   - Выдача отзывов:
     - `GET /reviews/mine` (для авторизованного пользователя): для `OWNER` — оставленные им отзывы (для отображения «Отзыв оставлен»); для `VOLUNTEER` — отзывы о нём (включая `requestId` для `RequestDetailsScreen`).
     - `GET /volunteers/{id}/reviews`: список отзывов о волонтёре с полями автора (`authorId`, `authorName` в формате `Имя Ф.`, `authorJoinedAt`, `authorCompletedCount`).
     - `GET /owners/{id}/reviews`: список отзывов, оставленных владельцем, с полями `volunteerId`, `volunteerName`, `authorName`.
     - `POST /reviews/{id}/report`: сохранение жалобы (`OTHER` требует комментарий 10..1000 символов; жалоба на собственный отзыв запрещена `403`, повторная жалоба от того же пользователя идемпотентна `204`).
2. **Публичный профиль владельца (`GET /owners/{id}`)**
   - Возвращает публичные поля (`id`, `name`, `joinedAt`, `completedCount`, без телефона/почты) для пользователя с ролью `OWNER` (`404` для несуществующих или не-владельцев).
   - `completedCount` вычисляется по таблице `requests` (`owner_id == id && status == COMPLETED`).

## Android (`android/`)
1. **Модели и интерфейсы (`Models.kt`, `Repositories.kt`)**
   - `Review` дополняется `val volunteerName: String = ""` (для карточки отзыва на экране владельца до подгрузки профиля волонтёра).
   - `ReviewRepository`: добавить `ensureMineLoaded()`, `refreshMine()`, `loadForVolunteer(volunteerId)`, `loadForOwner(ownerId)`, `reset()`.
   - `OwnerRepository`: добавить `loadOwner(ownerId): Result<OwnerProfile>`.
2. **Репозитории (`RemoteReviewRepository`, `RemoteOwnerRepository`, `AppContainer`)**
   - `RemoteOwnerRepository`: объединяет live-профиль текущего авторизованного владельца (на базе `ProfileRepository`, `ownerRequests` и `ownerId`) + кэш загруженных публичных владельцев из `/owners/{id}` и отзывов, с `reset()` при выходе и смене роли. Без `MockData.owners`.
   - `RemoteReviewRepository`: хранит загруженные отзывы (`StateFlow<List<Review>>`), загружает `/reviews/mine`, `/volunteers/{id}/reviews`, `/owners/{id}/reviews`, отправляет `POST /reviews` и `POST /reviews/{id}/report`, синхронизирует авторов/волонтёров в `RemoteOwnerRepository` и очищается на logout. Без `MockData.reviews`.
3. **UI**
   - `ReviewSheet` (`Reviews.kt`): принимает `onSubmit: suspend (Int, String) -> Result<Unit>`, не закрывается при ошибке отправки и показывает `R.string.common_send_failed`.
   - `FeedScreen`, `ResponsesScreen`: синхронизируют `ensureMineLoaded()` (передавая `Result` из `reviews.add(...)` в `ReviewSheet`).
   - `VolunteerProfileScreen`, `ReviewsScreen`, `RequestDetailsScreen`: догружают отзывы (`loadForVolunteer` / `ensureMineLoaded`).
   - `OwnerProfileScreen`: загружает `owners.loadOwner(ownerId)` и `reviews.loadForOwner(ownerId)`, показывает индикатор загрузки во время запроса, отображает `volunteer?.let(::shortPersonName) ?: review.volunteerName.ifBlank { review.authorName }`.
