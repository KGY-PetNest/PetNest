package ru.hukm.petnest.modules.users

import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.mindrot.jbcrypt.BCrypt
import ru.hukm.petnest.plugins.mail.Mailer
import ru.hukm.petnest.plugins.statuspages.ConflictException
import ru.hukm.petnest.plugins.statuspages.ForbiddenException
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.statuspages.UnauthorizedException
import ru.hukm.petnest.plugins.validation.PhotoCodec
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.ValidationException
import ru.hukm.petnest.plugins.validation.requireValid
import java.security.SecureRandom
import java.util.Base64

private const val MAX_ATTEMPTS = 3
private const val MAX_COLUMN_LENGTH = 255

private val WHITESPACE = Regex("\\s+")
private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
private val PHONE_REGEX = Regex("^\\+?\\d{10,15}$")
private val CODE_REGEX = Regex("^\\d{6}$")

private fun normalizeFullName(value: String): String =
    value.trim().split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")

private fun isValidFullName(value: String): Boolean {
    val normalized = normalizeFullName(value)
    val words = normalized.split(" ").filter { it.isNotEmpty() }
    return words.size in 2..3 && normalized.length <= MAX_COLUMN_LENGTH
}

private fun normalizeEmail(value: String): String = value.trim().lowercase()

private fun isValidEmail(value: String): Boolean {
    val trimmed = value.trim()
    return trimmed.length <= MAX_COLUMN_LENGTH && trimmed.matches(EMAIL_REGEX)
}

@Serializable
enum class UserRole {
    OWNER, VOLUNTEER
}

@Serializable
data class UserRegisterRequest(
    val fullName: String,
    val phone: String,
    val email: String,
    val password: String,
    val role: UserRole,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidFullName(fullName)) add("Укажите фамилию и имя (отчество по желанию)")
        if (!phone.matches(PHONE_REGEX)) add("Некорректный номер телефона")
        if (!isValidEmail(email)) add("Некорректный e-mail")
        if (password.length <= 4) add("Пароль должен быть больше 4 символов")
    }
}

@Serializable
data class UserResendRequest(
    val email: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidEmail(email)) add("Некорректный e-mail")
    }
}

@Serializable
data class UserConfirmRequest(
    val email: String,
    val code: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (email.isBlank()) add("Укажите e-mail")
        if (!code.matches(CODE_REGEX)) add("Код должен состоять из 6 цифр")
    }
}

@Serializable
data class UserLoginRequest(
    val email: String,
    val password: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidEmail(email)) add("Некорректный e-mail")
        if (password.isBlank()) add("Укажите пароль")
    }
}

@Serializable
data class UserProfileUpdateRequest(
    val fullName: String,
    val phone: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidFullName(fullName)) add("Укажите фамилию и имя (отчество по желанию)")
        if (!phone.matches(PHONE_REGEX)) add("Некорректный номер телефона")
    }
}

@Serializable
data class UserEmailChangeRequest(
    val email: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidEmail(email)) add("Некорректный e-mail")
    }
}

@Serializable
data class UserPasswordChangeRequest(
    val currentPassword: String,
    val newPassword: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (currentPassword.isBlank()) add("Укажите текущий пароль")
        if (newPassword.length <= 4) add("Пароль должен быть больше 4 символов")
    }
}

@Serializable
data class PasswordResetRequest(
    val email: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidEmail(email)) add("Некорректный e-mail")
    }
}

@Serializable
data class PasswordResetConfirmRequest(
    val email: String,
    val code: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (!isValidEmail(email)) add("Некорректный e-mail")
        if (!code.matches(CODE_REGEX)) add("Код должен состоять из 6 цифр")
    }
}

@Serializable
data class PasswordResetTokenResponse(
    val resetToken: String,
)

@Serializable
data class PasswordResetCompleteRequest(
    val resetToken: String,
    val newPassword: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (resetToken.isBlank()) add("Некорректный токен сброса")
        if (newPassword.length <= 4) add("Пароль должен быть больше 4 символов")
    }
}

@Serializable
data class AvatarUpdateRequest(
    val photo: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        if (photo.isBlank()) add("Укажите фото")
    }
}

object UserService {
    private val random = SecureRandom()

    private fun generateCode(): String = (random.nextInt(900_000) + 100_000).toString()

    private fun generateToken(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    suspend fun register(dto: UserRegisterRequest) {
        val email = normalizeEmail(dto.email)

        if (UserRepository.existsByEmail(email)) {
            throw ConflictException("Пользователь с таким e-mail уже существует")
        }

        val passwordHash = BCrypt.hashpw(dto.password, BCrypt.gensalt())
        val code = generateCode()
        PendingRegistrationRepository.save(
            PendingRegistration(
                fullName = normalizeFullName(dto.fullName),
                phone = dto.phone,
                email = email,
                passwordHash = passwordHash,
                role = dto.role,
                code = code,
            )
        )
        Mailer.send(
            to = email,
            subject = "Код подтверждения PetNest",
            text = "Ваш код подтверждения: $code\n\nКод действует 10 минут. Если вы не регистрировались в PetNest, просто проигнорируйте это письмо.",
        )
    }

    suspend fun resendRegistration(dto: UserResendRequest) {
        val email = normalizeEmail(dto.email)
        val pending = PendingRegistrationRepository.find(email)
            ?: throw ValidationException(listOf("Код истёк, зарегистрируйтесь заново"))
        val code = generateCode()
        PendingRegistrationRepository.save(pending.copy(code = code, attempts = 0))
        Mailer.send(
            to = email,
            subject = "Код подтверждения PetNest",
            text = "Ваш код подтверждения: $code\n\nКод действует 10 минут. Если вы не регистрировались в PetNest, просто проигнорируйте это письмо.",
        )
    }

    suspend fun login(dto: UserLoginRequest): User {
        val email = normalizeEmail(dto.email)
        val user = UserRepository.findByEmail(email)
            ?: throw UnauthorizedException("Неверный e-mail или пароль")
        if (!BCrypt.checkpw(dto.password, user.passwordHash)) {
            throw UnauthorizedException("Неверный e-mail или пароль")
        }
        return user
    }

    suspend fun confirm(dto: UserConfirmRequest): User {
        val email = normalizeEmail(dto.email)
        val pending = PendingRegistrationRepository.find(email)
            ?: throw ValidationException(listOf("Код истёк, зарегистрируйтесь заново"))

        if (pending.code != dto.code) {
            val attempts = pending.attempts + 1
            if (attempts >= MAX_ATTEMPTS) {
                PendingRegistrationRepository.delete(email)
                throw ValidationException(listOf("Слишком много попыток, пройдите процесс регистрации заново"))
            }
            PendingRegistrationRepository.update(pending.copy(attempts = attempts))
            throw ValidationException(listOf("Неверный код"))
        }

        PendingRegistrationRepository.delete(email)
        if (UserRepository.existsByEmail(email)) {
            throw ConflictException("Пользователь с таким e-mail уже существует")
        }
        return try {
            UserRepository.create(pending.fullName, pending.phone, pending.email, pending.passwordHash, pending.role)
        } catch (e: ExposedSQLException) {
            if (e.sqlState == "23505") throw ConflictException("Пользователь с таким e-mail уже существует")
            throw e
        }
    }

    suspend fun me(userId: Long): UserResponse =
        UserRepository.findById(userId)?.toResponse()
            ?: throw UnauthorizedException("Требуется авторизация")

    suspend fun updateProfile(userId: Long, dto: UserProfileUpdateRequest): UserResponse {
        val user = UserRepository.findById(userId)
            ?: throw UnauthorizedException("Требуется авторизация")
        val normalizedName = normalizeFullName(dto.fullName)
        UserRepository.updateProfile(user, normalizedName, dto.phone)
        return user.toResponse()
    }

    suspend fun updateAvatar(userId: Long, dto: AvatarUpdateRequest): UserResponse {
        val user = UserRepository.findById(userId)
            ?: throw UnauthorizedException("Требуется авторизация")
        val bytes = PhotoCodec.decodeBase64(dto.photo)
        UserRepository.updateAvatar(user, bytes)
        return user.toResponse()
    }

    suspend fun clearAvatar(userId: Long): UserResponse {
        val user = UserRepository.findById(userId)
            ?: throw UnauthorizedException("Требуется авторизация")
        UserRepository.clearAvatar(user)
        return user.toResponse()
    }

    suspend fun getAvatar(userId: Long): Pair<ByteArray, String> {
        val user = UserRepository.findById(userId) ?: throw NotFoundException("Аватар не найден")
        val bytes = user.avatar ?: throw NotFoundException("Аватар не найден")
        val contentType = PhotoCodec.detectContentType(bytes) ?: throw NotFoundException("Аватар не найден")
        return bytes to contentType
    }

    suspend fun changeEmail(userId: Long, dto: UserEmailChangeRequest): UserResponse {
        val user = UserRepository.findById(userId)
            ?: throw UnauthorizedException("Требуется авторизация")
        val email = normalizeEmail(dto.email)
        if (email != user.email) {
            if (UserRepository.existsByEmail(email)) {
                throw ConflictException("Этот e-mail уже занят другим аккаунтом")
            }
            try {
                UserRepository.updateEmail(user, email)
            } catch (e: ExposedSQLException) {
                if (e.sqlState == "23505") throw ConflictException("Этот e-mail уже занят другим аккаунтом")
                throw e
            }
        }
        return user.toResponse()
    }

    suspend fun changePassword(userId: Long, dto: UserPasswordChangeRequest) {
        val user = UserRepository.findById(userId)
            ?: throw UnauthorizedException("Требуется авторизация")
        if (!BCrypt.checkpw(dto.currentPassword, user.passwordHash)) {
            throw ForbiddenException("Неверный текущий пароль")
        }
        if (dto.newPassword == dto.currentPassword) {
            throw ValidationException(listOf("Новый пароль совпадает с текущим"))
        }
        UserRepository.updatePassword(user, BCrypt.hashpw(dto.newPassword, BCrypt.gensalt()))
    }

    suspend fun requestPasswordReset(dto: PasswordResetRequest) {
        val email = normalizeEmail(dto.email)
        UserRepository.findByEmail(email)
            ?: throw NotFoundException("Аккаунт с таким e-mail не найден")
        val code = generateCode()
        PendingPasswordResetRepository.save(PendingPasswordReset(email = email, code = code))
        Mailer.send(
            to = email,
            subject = "Сброс пароля PetNest",
            text = "Ваш код для сброса пароля: $code\n\nКод действует 10 минут. Если вы не запрашивали сброс пароля, просто проигнорируйте это письмо.",
        )
    }

    suspend fun confirmPasswordReset(dto: PasswordResetConfirmRequest): PasswordResetTokenResponse {
        val email = normalizeEmail(dto.email)
        val pending = PendingPasswordResetRepository.find(email)
            ?: throw ValidationException(listOf("Код истёк, запросите новый"))

        if (pending.code != dto.code) {
            val attempts = pending.attempts + 1
            if (attempts >= MAX_ATTEMPTS) {
                PendingPasswordResetRepository.delete(email)
                throw ValidationException(listOf("Слишком много попыток, запросите код заново"))
            }
            PendingPasswordResetRepository.update(pending.copy(attempts = attempts))
            throw ValidationException(listOf("Неверный код"))
        }

        PendingPasswordResetRepository.delete(email)
        val token = generateToken()
        PendingPasswordResetRepository.saveToken(token, email)
        return PasswordResetTokenResponse(token)
    }

    suspend fun resetPassword(dto: PasswordResetCompleteRequest) {
        val email = PendingPasswordResetRepository.findEmailByToken(dto.resetToken)
            ?: throw ValidationException(listOf("Сессия сброса пароля истекла, запросите код заново"))
        val user = UserRepository.findByEmail(email)
            ?: throw NotFoundException("Пользователь не найден")
        UserRepository.updatePassword(user, BCrypt.hashpw(dto.newPassword, BCrypt.gensalt()))
        PendingPasswordResetRepository.deleteToken(dto.resetToken)
    }
}
