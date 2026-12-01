package com.example.pet.data.repository

import com.example.pet.data.Account
import com.example.pet.data.UserRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.ByteString
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

class RemoteAuthRepository(
    private val storage: AuthStorage,
    private val baseUrl: String = BASE_URL,
    private val onUserChanged: (AuthUser?) -> Unit = {},
    private val photoBytesReader: (String) -> ByteArray? = { null }
) : AuthRepository {

    private val api = ApiClient(baseUrl)
    private val current = MutableStateFlow(restore())
    override val account: StateFlow<Account?> = current.asStateFlow()

    val cachedUser: AuthUser?
        get() {
            val email = storage.email ?: return null
            val role = storage.role ?: return null
            val fullName = storage.fullName ?: return null
            val phone = storage.phone ?: return null
            val joinedAt = storage.joinedAt?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            return AuthUser(
                fullName = fullName,
                email = email,
                phone = phone,
                role = role,
                id = storage.userId.orEmpty(),
                joinedAt = joinedAt,
                avatarUri = storage.avatarUri
            )
        }

    override suspend fun register(
        name: String,
        phone: String,
        email: String,
        password: String,
        role: UserRole
    ): Result<Unit> = runNetworkCall {
        val key = normalize(email)
        val body = JSONObject()
            .put("fullName", name)
            .put("phone", phone)
            .put("email", key)
            .put("password", password)
            .put("role", role.name.uppercase(Locale.ROOT))
        val response = api.send("POST", "/users/register", body, session = null)
        when (response.code) {
            202 -> {
                storage.pendingRegisterEmail = key
                storage.pendingRegisterRole = role
            }
            409 -> throw AccountExistsException()
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun resendCode(): Result<Unit> = runNetworkCall {
        val email = storage.pendingRegisterEmail
            ?: throw UnsupportedOperationException("Нет ожидающей регистрации")
        val response = api.send("POST", "/users/register/resend", JSONObject().put("email", email), session = null)
        if (response.code !in 200..299) {
            throw Exception(api.errorText(response))
        }
    }

    override suspend fun confirmCode(code: String): Result<UserRole> = runNetworkCall {
        val email = storage.pendingRegisterEmail
            ?: throw UnsupportedOperationException("Нет ожидающей регистрации")
        val pendingRole = storage.pendingRegisterRole
        val response = api.send(
            "POST",
            "/users/register/confirm",
            JSONObject().put("email", email).put("code", code),
            session = null
        )
        if (response.code != 201) {
            if (response.code == 409) throw AccountExistsException()
            throw Exception(api.errorText(response))
        }
        val session = response.sessionId ?: throw Exception("Сервер не вернул сессию")
        storage.pendingRegisterEmail = null
        storage.pendingRegisterRole = null
        val user = if (response.body.isNotBlank()) {
            parseUser(response.body)
        } else {
            try {
                fetchMe(session)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AuthUser("", email, "", pendingRole ?: UserRole.Owner)
            }
        }
        saveSessionUser(session, user)
        user.role
    }

    override suspend fun login(email: String, password: String): Result<UserRole> = runNetworkCall {
        val key = normalize(email)
        val response = api.send(
            "POST",
            "/users/login",
            JSONObject().put("email", key).put("password", password),
            session = null
        )
        when (response.code) {
            200 -> Unit
            401 -> throw InvalidCredentialsException()
            else -> throw Exception(api.errorText(response))
        }
        val session = response.sessionId ?: throw Exception("Сервер не вернул сессию")
        val user = fetchMe(session)
        saveSessionUser(session, user)
        user.role
    }

    override suspend fun verifySession(): SessionCheckResult {
        val session = storage.sessionId
        if (session == null) {
            clearLocal()
            return SessionCheckResult.Invalid
        }
        return try {
            val response = api.send("GET", "/users/me", body = null, session = session)
            when (response.code) {
                200 -> {
                    val user = parseUser(response.body)
                    saveSessionUser(session, user)
                    SessionCheckResult.Valid(user)
                }
                401 -> {
                    clearLocal()
                    SessionCheckResult.Invalid
                }
                else -> if (current.value != null) SessionCheckResult.Offline else SessionCheckResult.Invalid
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (current.value != null) SessionCheckResult.Offline else SessionCheckResult.Invalid
        }
    }

    override suspend fun updateProfile(fullName: String, phone: String): Result<Unit> = runNetworkCall {
        val session = requireSession()
        val response = api.send(
            "PATCH",
            "/users/me",
            JSONObject().put("fullName", fullName).put("phone", phone),
            session = session
        )
        when (response.code) {
            200 -> saveSessionUser(session, parseUser(response.body))
            401 -> {
                clearLocal()
                throw Exception(api.errorText(response))
            }
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun updateAvatar(photoUri: String?): Result<Unit> = runNetworkCall {
        if (photoUri != null && (photoUri.startsWith("http://") || photoUri.startsWith("https://"))) {
            return@runNetworkCall
        }
        val session = requireSession()
        val response = if (photoUri == null) {
            api.send("DELETE", "/users/me/avatar", session = session)
        } else {
            val bytes = photoBytesReader(photoUri)
                ?: throw IllegalStateException("Не удалось прочитать выбранное фото")
            val body = JSONObject().put("photo", ByteString.of(*bytes).base64())
            api.send("PUT", "/users/me/avatar", body, session = session)
        }
        when (response.code) {
            200 -> saveSessionUser(session, parseUser(response.body))
            401 -> {
                clearLocal()
                throw Exception(api.errorText(response))
            }
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun changeEmail(email: String): Result<Unit> = runNetworkCall {
        val session = requireSession()
        val key = normalize(email)
        val response = api.send("PUT", "/users/email", JSONObject().put("email", key), session = session)
        when (response.code) {
            200 -> saveSessionUser(session, parseUser(response.body))
            409 -> throw AccountExistsException()
            401 -> {
                clearLocal()
                throw Exception(api.errorText(response))
            }
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> = runNetworkCall {
        val session = requireSession()
        val response = api.send(
            "POST",
            "/users/password/change",
            JSONObject().put("currentPassword", currentPassword).put("newPassword", newPassword),
            session = session
        )
        when (response.code) {
            204, 200 -> Unit
            403 -> throw WrongPasswordException()
            401 -> {
                clearLocal()
                throw Exception(api.errorText(response))
            }
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun requestPasswordReset(email: String): Result<Unit> = runNetworkCall {
        val key = normalize(email)
        val response = api.send(
            "POST",
            "/users/password/reset/request",
            JSONObject().put("email", key),
            session = null
        )
        when (response.code) {
            202, 200 -> {
                storage.pendingResetEmail = key
                storage.pendingResetToken = null
            }
            404 -> throw AccountNotFoundException()
            else -> throw Exception(api.errorText(response))
        }
    }

    override suspend fun resendResetCode(): Result<Unit> {
        val email = storage.pendingResetEmail
            ?: return Result.failure(UnsupportedOperationException("Нет активного сброса пароля"))
        return requestPasswordReset(email)
    }

    override suspend fun confirmResetCode(code: String): Result<Unit> = runNetworkCall {
        val email = storage.pendingResetEmail
            ?: throw UnsupportedOperationException("Нет активного сброса пароля")
        val response = api.send(
            "POST",
            "/users/password/reset/confirm",
            JSONObject().put("email", email).put("code", code),
            session = null
        )
        if (response.code != 200) throw Exception(api.errorText(response))
        val token = JSONObject(response.body).getString("resetToken")
        storage.pendingResetToken = token
    }

    override suspend fun resetPassword(newPassword: String): Result<Unit> = runNetworkCall {
        val token = storage.pendingResetToken
            ?: throw UnsupportedOperationException("Сначала подтвердите код сброса")
        val response = api.send(
            "POST",
            "/users/password/reset",
            JSONObject().put("resetToken", token).put("newPassword", newPassword),
            session = null
        )
        if (response.code !in 200..299) throw Exception(api.errorText(response))
        storage.pendingResetToken = null
        storage.pendingResetEmail = null
    }

    override fun signOutLocally(): String? {
        val session = storage.sessionId
        clearLocal()
        return session
    }

    override suspend fun revokeSession(sessionId: String) {
        try {
            api.send("POST", "/users/logout", JSONObject(), session = sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    override suspend fun logout() {
        val session = signOutLocally() ?: return
        revokeSession(session)
    }

    private fun restore(): Account? {
        if (storage.sessionId == null) return null
        val email = storage.email ?: return null
        val role = storage.role ?: return null
        return Account(email, role)
    }

    private fun requireSession(): String =
        storage.sessionId ?: throw IllegalStateException("Требуется авторизация")

    private suspend fun fetchMe(session: String): AuthUser {
        val response = api.send("GET", "/users/me", body = null, session = session)
        if (response.code != 200) throw Exception(api.errorText(response))
        return parseUser(response.body)
    }

    private fun parseUser(body: String): AuthUser {
        val json = JSONObject(body)
        val serverRole = json.getString("role")
        val role = UserRole.entries.first { it.name.equals(serverRole, ignoreCase = true) }
        val id = json.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
        val joinedAt = json.optStringOrEmpty("createdAt")
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val hasAvatar = id.isNotBlank() && json.optBoolean("hasAvatar", false)
        val avatarVersion = json.optLong("avatarVersion", if (hasAvatar) 1L else 0L)
        val avatarUri = if (hasAvatar) "${api.baseUrl}/users/$id/avatar?v=$avatarVersion" else null
        return AuthUser(
            fullName = json.getString("fullName"),
            email = normalize(json.getString("email")),
            phone = json.getString("phone"),
            role = role,
            id = id,
            joinedAt = joinedAt,
            avatarUri = avatarUri
        )
    }

    private fun saveSessionUser(session: String, user: AuthUser) {
        storage.sessionId = session
        storage.email = user.email
        storage.role = user.role
        storage.fullName = user.fullName
        storage.phone = user.phone
        storage.userId = user.id.ifBlank { null }
        storage.joinedAt = user.joinedAt?.toString()
        storage.avatarUri = user.avatarUri
        current.value = Account(user.email, user.role)
        onUserChanged(user)
    }

    private fun clearLocal() {
        storage.clearSession()
        current.value = null
        onUserChanged(null)
    }

    private fun normalize(email: String) = email.trim().lowercase(Locale.ROOT)

    companion object {
        const val BASE_URL = "https://petnest.hukm.dev"
    }
}
