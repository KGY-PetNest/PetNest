# Спецификация авторизации и аккаунта PetNest

## Границы и инварианты

- Один аккаунт имеет ровно одну роль (`OWNER` или `VOLUNTEER`), задаваемую при регистрации; добавление и переключение второй роли удаляются из клиента.
- Телефон используется только как контактная информация и не участвует в подтверждении или восстановлении пароля.
- Идентификатор сессии передаётся в заголовке `X-Session-Id` и хранится на бэкенде в Redis (`session:<id>`, скользящий TTL 30 дней).

## Бэкенд (`backend/`)

### Существующие эндпоинты и исправления

- `POST /users/register` — `UserRegisterRequest.fullName` принимает `2..3` слова (`trim().split(Regex("\\s+"))`) с нормализацией пробелов, `email` нормализуется в `lowercase()`. Отправляет 6-значный код на e-mail, кладёт `PendingRegistration` в Redis (`register:<email>`, TTL 10 мин).
- `POST /users/register/resend` — принимает `{"email"}`, берёт существующий `PendingRegistration` из Redis (если истёк — `400`), обновляет 6-значный код, сбрасывает счётчик попыток и TTL 10 мин, повторно отправляет письмо, возвращает `202`.
- `POST /users/register/confirm` — проверяет 6-значный код (`MAX_ATTEMPTS = 3`), создаёт пользователя в PostgreSQL, устанавливает `UserSession` (`X-Session-Id`), возвращает `201`.
- `POST /users/login` — нормализует `email.trim().lowercase()`, проверяет BCrypt, при неверных данных возвращает `401`, иначе устанавливает `UserSession` (`X-Session-Id`), возвращает `200`.
- `GET /users/me` — требует `X-Session-Id`, возвращает `UserResponse(fullName, email, phone, role)`.

### Новые эндпоинты (`UsersEndpoint.kt`, `UserService.kt`)

- `POST /users/logout` — читает `UserSession` и вызывает `call.sessions.clear<UserSession>()` (инвалидация в Redis), возвращает `204`.
- `PATCH /users/me` — требует `X-Session-Id`, принимает `UserProfileUpdateRequest(fullName, phone)`, валидирует (`2..3` слова ФИО, телефон `^\+?\d{10,15}$`), обновляет запись в PostgreSQL, возвращает обновлённый `UserResponse` (`200`).
- `PUT /users/email` — требует `X-Session-Id`, принимает `UserEmailChangeRequest(email)`, валидирует формат, нормализует в `lowercase()`, при совпадении с другим пользователем возвращает `409 ConflictException`, обновляет `email` в PostgreSQL, возвращает обновлённый `UserResponse` (`200`).
- `POST /users/password/change` — требует `X-Session-Id`, принимает `UserPasswordChangeRequest(currentPassword, newPassword)`. Проверяет `BCrypt.checkpw(currentPassword, user.passwordHash)` — при несовпадении возвращает `403 Forbidden` (чтобы клиент отличал неверный текущий пароль от истёкшей сессии `401`). Проверяет `newPassword.length > 4` и `newPassword != currentPassword`, сохраняет новый BCrypt-хеш, возвращает `204`.
- `POST /users/password/reset/request` — принимает `PasswordResetRequest(email)`, нормализует и валидирует e-mail, ищет пользователя (`404 NotFoundException` если не найден), сохраняет `PendingPasswordReset(email, code, attempts = 0)` в Redis (`password-reset:<email>`, TTL 10 мин), отправляет письмо с 6-значным кодом, возвращает `202`.
- `POST /users/password/reset/confirm` — принимает `PasswordResetConfirmRequest(email, code)`, проверяет код в Redis (до 3 попыток), удаляет код и создаёт одноразовый токен `password-reset-token:<token>` -> `email` в Redis (TTL 15 мин), возвращает `200` с `{"resetToken": "..."}`.
- `POST /users/password/reset` — принимает `PasswordResetCompleteRequest(resetToken, newPassword)`, проверяет `newPassword.length > 4`, извлекает `email` по `resetToken` (если нет/истёк — `400`), обновляет `passwordHash` в PostgreSQL, удаляет токен из Redis, возвращает `204`.

## Android-приложение (`android/`)

### Модель и слой данных

- `Account` в `Models.kt` упрощается до `Account(val email: String, val role: UserRole)`.
- В `AuthRepository` удаляются `addRole`/`switchRole`; добавляются `verifySession()`, `updateProfile(fullName, phone)`, `confirmResetCode(code)`, `resendResetCode()`.
- `InMemoryProfileRepository` (или `ProfileRepository`) получает метод синхронизации данных текущего пользователя (`syncFromAccount(fullName, phone, email, role)` и `reset()` при выходе), чтобы экраны профиля, создания заявок и отзывов отображали реальные ФИО, телефон и почту вместо зашитых моков `MockData`.
- В `RemoteAuthRepository`:
  - `pending`-состояния регистрации (`email`, `role`) и сброса пароля (`email`, `resetToken`) сохраняются в `SharedPreferences` (`pet_auth`), чтобы не теряться при переключении на почтовый клиент; пароль локально не сохраняется.
  - Публичные запросы (`/register`, `/register/resend`, `/register/confirm`, `/login`, `/password/reset/*`) не отправляют старый заголовок `X-Session-Id`.
  - Реализованы все методы репозитория (`changeEmail`, `updateProfile`, `changePassword`, `requestPasswordReset`, `confirmResetCode`, `resendResetCode`, `resetPassword`, `logout`, `verifySession`).
  - `login` при `401` бросает `InvalidCredentialsException` (а не `AccountNotFoundException`); при `IOException`/5xx возвращает ошибку запроса.
  - `changePassword` при `403` бросает `WrongPasswordException`, при `401` очищает сессию.
  - `logout()` перед очисткой локальных `prefs` отправляет `POST /users/logout` (в `try/finally`), сбрасывает `current`, `settings.setSessionRole(null)` и профиль.

### Навигация и экраны

- `WelcomeScreen` + `NavGraph`: при наличии локальной сохранённой сессии на старте выполняется `AppContainer.auth.verifySession()` параллельно с заставкой; при `200` обновляется `Account` + профиль и выполняется переход в приложение; при `401` или отсутствии `sessionId` локальная сессия очищается и открывается `LoginScreen`; при сетевой ошибке с валидным локальным `sessionId` сохраняется офлайн-вход по кешированному профилю.
- `RegistrationScreen`: отображает текст ошибки сервера (`submitErrorText`) вместо общей заглушки, обновляет подсказку выбора роли (`text_3_13`).
- `EmailConfirmScreen` + `NavGraph`: после успешного подтверждения регистрации сразу завершает вход (`setSessionRole(role)`, `PushRegistrar.register`, `enterRole(role)`), без повторного экрана логина.
- `LoginScreen`: на `InvalidCredentialsException` показывает `text_2_15` («Неверный e-mail или пароль»), на сетевую/серверную ошибку — сообщение об ошибке запроса.
- `ForgotPasswordScreen` (`PasswordScreens.kt`): убирается переключатель и поле телефона, остаётся только e-mail (`text_19_2` обновляется). В `NavGraph` для `Routes.RESET_CODE` подключаются `confirmResetCode` и `resendResetCode`.
- `SettingsScreen` и `EditProfileScreen`: убираются переключатель ролей, сценарий «Стать волонтёром/владельцем» (`becomeVolunteer`); `EditProfileScreen` при сохранении вызывает `changeEmail` (если почта изменилась) и `updateProfile` (ФИО/телефон на бэкенд).

## Проверка

- Бэкенд: сборка `./gradlew build` в `backend/` (без добавления удалённых ранее тестовых зависимостей) и проверка эндпоинтов после деплоя.
- Android: локальные юнит-тесты `RemoteAuthRepository` в `android/app/src/test/` (через встроенный в JDK `HttpServer`, без лишних зависимостей) и `./gradlew testDebugUnitTest assembleDebug`.
